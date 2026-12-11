"""Deterministic failure scenarios against the local bank and switch processes."""
import concurrent.futures
import contextlib
import http.client
import threading
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class BankGate:
    """Forward only transfer calls to one fixed local bank and inject a bounded test fault."""

    def __init__(self, upstream_port):
        self.port = upstream_port
        self.lock = threading.Lock()
        self.committed = threading.Event()
        self.release = threading.Event()
        self.operation = None
        self.mode = None
        self.remaining = 0
        self.delay = 0

    def arm(self, operation, mode, count=1):
        with self.lock:
            self.operation, self.mode, self.remaining = operation, mode, count
            self.committed.clear()
            self.release.clear()

    def take(self, path):
        with self.lock:
            if self.remaining and (self.operation=="*" or path.endswith("/"+self.operation)):
                self.remaining -= 1
                return self.mode
        return None

    def __enter__(self):
        gate = self

        class Handler(BaseHTTPRequestHandler):
            def read_body(self):
                if self.headers.get("Transfer-Encoding","").lower() != "chunked":
                    size = int(self.headers.get("Content-Length","0"))
                    if not 0 <= size <= 65536:
                        raise ValueError("Invalid test request length")
                    return self.rfile.read(size)
                body = bytearray()
                while True:
                    line = self.rfile.readline(128)
                    count = int(line.split(b";",1)[0].strip(),16)
                    if count < 0 or len(body)+count > 65536:
                        raise ValueError("Invalid chunk size")
                    if not count:
                        return bytes(body)
                    body.extend(self.rfile.read(count))
                    if self.rfile.read(2) != b"\r\n":
                        raise ValueError("Malformed chunk")

            def do_POST(self):
                if not self.path.startswith("/internal/v1/transfers/"):
                    self.send_error(404)
                    return
                try:
                    body = self.read_body()
                except ValueError:
                    self.send_error(400)
                    return
                mode = gate.take(self.path)
                if gate.delay:
                    __import__("time").sleep(gate.delay)
                if mode == "reset":
                    self.close_connection = True
                    return
                if mode == "before":
                    self.send_error(503)
                    return
                upstream = http.client.HTTPConnection("127.0.0.1", gate.port, timeout=4)
                try:
                    upstream.request("POST", self.path, body=body, headers={
                        "Content-Type":"application/json", "X-Service-Token":self.headers["X-Service-Token"]})
                    response = upstream.getresponse()
                    payload = response.read()
                    code = response.status
                finally:
                    upstream.close()
                if mode and code == 200:
                    gate.committed.set()
                    if mode == "pause":
                        gate.release.wait(15)
                    with contextlib.suppress(BrokenPipeError, ConnectionResetError, ConnectionAbortedError):
                        self.send_error(503)
                    return
                self.send_response(code)
                self.send_header("Content-Type","application/json")
                self.send_header("Content-Length",str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)

            def log_message(self, *args):
                pass

        self.server = ThreadingHTTPServer(("127.0.0.1",0),Handler)
        self.thread = threading.Thread(target=self.server.serve_forever,daemon=True)
        self.thread.start()
        self.url = "http://127.0.0.1:"+str(self.server.server_port)
        return self

    def __exit__(self, *args):
        self.release.set()
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()


def run(lab):
    with BankGate(lab.PORT["alpha"]) as alpha, BankGate(lab.PORT["beta"]) as beta:
        routes = {"ALPHA_URL":alpha.url, "BETA_URL":beta.url}
        for name in lab.SERVICE_MODULES:
            lab.start_service(name,routes if name == "switch" else None)
        lab.demo()
        payer = lab.request("alpha","/internal/v1/accounts",{"amountMinor":10000})["id"]
        payee = lab.request("beta","/internal/v1/accounts",{"amountMinor":500})["id"]

        def command():
            return {"clientReference":str(uuid.uuid4()),"payer":{"bank":"ALPHA","accountId":payer},
                    "payee":{"bank":"BETA","accountId":payee},"amountMinor":100,"currency":"USD"}

        def submit(body,key):
            return lab.request("switch","/v1/payments",body,key,True,wait_seconds=0)["paymentId"]

        def inspect(payment_id, expected):
            path = "/v1/payments/"+payment_id
            lab.wait(lambda: lab.request("switch",path,signed=True)["status"] == expected[-1],
                     45,"terminal outcome "+expected[-1])
            history = [x["to"] for x in lab.request("switch",path,signed=True)["timeline"]]
            lab.require(history == expected,"Unexpected timeline: "+str(history))
            lab.wait(lambda: [n["status"] for n in lab.request("notifier","/internal/v1/notifications/"+payment_id)]
                     == history, 45, "complete event history")
            report = lab.request("recon","/admin/v1/recon/payments/"+payment_id,{})
            lab.require(report["outcome"] == "MATCH","Reconciliation failed: "+str(report))

        accepted = ["RECEIVED","DEBIT_PENDING","CREDIT_PENDING"]
        alpha.arm("debit","pause")
        payment_id = submit(command(),str(uuid.uuid4()))
        lab.require(alpha.committed.wait(10),"The payer bank did not acknowledge the committed debit")
        # Only terminate the switch subprocess that this campaign started.
        owned = next(item for item in lab.PROCESSES if item[0] == "switch")
        owned[1].kill()
        owned[1].wait(timeout=15)
        lab.PROCESSES.remove(owned)
        alpha.release.set()
        lab.start_service("switch",routes)
        inspect(payment_id,accepted+["COMPLETED"])
        print("PASS: switch killed after a committed debit; restart completed one transfer.",flush=True)

        beta.arm("credit","after",3)
        payment_id = submit(command(),str(uuid.uuid4()))
        inspect(payment_id,accepted+["CREDIT_UNKNOWN","COMPLETED"])
        print("PASS: lost credit acknowledgements resolved to the already applied credit.",flush=True)

        beta.arm("credit","before",3)
        payment_id = submit(command(),str(uuid.uuid4()))
        inspect(payment_id,accepted+["CREDIT_UNKNOWN","REVERSAL_PENDING","REVERSED"])
        reply = lab.request("beta","/internal/v1/transfers/"+payment_id+"/credit",
                            {"accountId":payee,"amountMinor":100,"currency":"USD"})
        lab.require(reply["status"]=="VOIDED","A late credit crossed its fence")
        print("PASS: missing credit was fenced, the debit was reversed, and a late credit was refused.",flush=True)

        body, key = command(), str(uuid.uuid4())
        with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
            ids = set(pool.map(lambda _: submit(body,key),range(1000)))
        lab.require(len(ids)==1,"Concurrent requests created multiple payments")
        inspect(ids.pop(),accepted+["COMPLETED"])
        for bank,account,amount in (("alpha",payer,9700),("beta",payee,800)):
            actual = lab.request(bank,"/internal/v1/accounts/"+account)["balanceMinor"]
            lab.require(amount==actual,f"Unexpected {bank} balance {actual}")
        lab.run(lab.java_tool(str(lab.ROOT/"scripts/DatabaseSetup.java"),"audit"))
        print("PASS: 1,000 submissions at up to 24 in flight created one payment. Final balances: 9700 and 800 cents.",flush=True)
