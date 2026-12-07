"""Run the Windows portfolio stack entirely inside this checkout."""
import argparse
import base64
import contextlib
import hashlib
import hmac
import io
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.request
import uuid
import zipfile
from datetime import datetime, timezone

ROOT = Path(__file__).resolve().parents[1]
LOCAL = ROOT / ".local"
LIB = LOCAL / "infra"
DATA = LOCAL / "data"
LOG = LOCAL / "logs"
DATABASES = ("bank_alpha", "bank_beta", "switch_db", "notifier_db", "recon_db")
PORT = {"pg":15432, "broker":19092, "controller":19093, "switch":18080, "alpha":18081,
        "beta":18082, "recon":18083, "notifier":18084}
PROCESSES = []
ENV = os.environ.copy()
JVM = []


def initialize():
    for path in (DATA, LOG, LOCAL / "tmp", LOCAL / "home"):
        path.mkdir(parents=True, exist_ok=True)
    jdks = [p.parent.parent for p in (LOCAL / "tools").glob("*/bin/javac.exe")]
    if not jdks:
        raise RuntimeError("Install the project-local Java 25 toolchain with scripts/bootstrap.ps1.")
    jdk = next((p for p in jdks if p.name.startswith("jdk-")), jdks[0])
    tmp = str(LOCAL / "tmp")
    ENV.update(TEMP=tmp, TMP=tmp, JAVA_HOME=str(jdk))
    JVM.extend([str(jdk / "bin/java.exe"), "-XX:-UsePerfData", "-XX:+UseSerialGC", "-Xms32m", "-Xmx192m",
                "-Djava.io.tmpdir="+tmp, "-Duser.home="+str(LOCAL / "home")])
    if not list(LIB.glob("kafka_2.13-*.jar")):
        raise RuntimeError("Run the Maven infrastructure dependency command in the README.")
    secret_file = DATA / "credentials.json"
    if not secret_file.exists():
        keys = ["PGPASSWORD", "SERVICE_TOKEN", "CLIENT_SECRET"] + ["PASSWORD_"+db for db in DATABASES]
        with secret_file.open("x", encoding="utf-8") as stream:
            json.dump({key: secrets.token_hex(32) for key in keys}, stream)
    ENV.update(json.loads(secret_file.read_text()))
    ENV.update(PGPORT=str(PORT["pg"]), KAFKA_ADDRESS=f"127.0.0.1:{PORT['broker']}",
               ALPHA_URL=url("alpha"), BETA_URL=url("beta"), SWITCH_URL=url("switch"))


def url(service):
    return f"http://127.0.0.1:{PORT[service]}"


def run(command, **kwargs):
    return subprocess.run(command, cwd=ROOT, env=ENV, check=True, **kwargs)


def start(name, command, extra=None):
    excluded = {"PGPASSWORD", "CLIENT_SECRET", "SERVICE_TOKEN", *("PASSWORD_"+db for db in DATABASES)}
    child_env = {key: value for key, value in ENV.items() if key not in excluded}
    if name not in ("kafka", "postgres"):
        child_env["SERVICE_TOKEN"] = ENV["SERVICE_TOKEN"]
    if name == "switch":
        child_env["CLIENT_SECRET"] = ENV["CLIENT_SECRET"]
    log = open(LOG / (name+".log"), "wb")
    try:
        proc = subprocess.Popen(command, cwd=ROOT, env={**child_env, **(extra or {})}, stdout=log,
                                stdin=subprocess.PIPE if name == "kafka" else subprocess.DEVNULL,
                                stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
    finally:
        log.close()
    PROCESSES.append((name, proc))
    return proc


def wait(check, seconds, description):
    limit = time.monotonic()+seconds
    while time.monotonic() < limit:
        for name, proc in PROCESSES:
            if proc.poll() is not None:
                raise RuntimeError(f"{name} exited ({proc.returncode}). Inspect {LOG / (name+'.log')}")
        try:
            if check():
                return
        except (OSError, ValueError):
            pass
        time.sleep(0.25)
    raise RuntimeError("Timed out waiting for "+description)


def tcp(port):
    with socket.create_connection(("127.0.0.1", port), timeout=1):
        return True


def java_tool(main, *args):
    return JVM + ["-cp", str(LIB / "*"), main, *map(str,args)]


def postgres():
    pack = next(LIB.glob("embedded-postgres-binaries-windows-amd64-*.jar"))
    folder = LOCAL / "tools" / pack.stem
    if not (folder / "bin/postgres.exe").is_file():
        with zipfile.ZipFile(pack) as jar:
            archive = next(n for n in jar.namelist() if n.endswith(".txz") or n.endswith(".tar.xz"))
            with tarfile.open(fileobj=io.BytesIO(jar.read(archive))) as tar:
                tar.extractall(folder, filter="data")
    bin_dir = folder / "bin"
    env_path = str(bin_dir)+os.pathsep+str(folder / "lib")+os.pathsep+ENV["PATH"]
    ENV["PATH"] = env_path
    cluster = DATA / "postgres"
    if not (cluster / "PG_VERSION").is_file():
        pwfile = LOCAL / "tmp/init-password"
        pwfile.write_text(ENV["PGPASSWORD"], encoding="ascii")
        try:
            run([bin_dir/"initdb.exe", "-D", cluster, "-U", "postgres", "--pwfile="+str(pwfile),
                 "--auth=scram-sha-256", "--encoding=UTF8", "--locale=C"])
        finally:
            pwfile.unlink(missing_ok=True)
    start("postgres", [bin_dir/"postgres.exe","-D",cluster,"-h","127.0.0.1","-p",str(PORT["pg"])])
    wait(lambda: tcp(PORT["pg"]), 45, "PostgreSQL")
    run(java_tool(str(ROOT/"scripts/DatabaseSetup.java")))
    return bin_dir, cluster


def kafka():
    config = DATA / "broker.properties"
    values = {"process.roles":"broker,controller","node.id":1,"controller.listener.names":"CONTROLLER",
              "controller.quorum.bootstrap.servers":f"127.0.0.1:{PORT['controller']}",
              "listeners":f"PLAINTEXT://127.0.0.1:{PORT['broker']},CONTROLLER://127.0.0.1:{PORT['controller']}",
              "advertised.listeners":f"PLAINTEXT://127.0.0.1:{PORT['broker']}",
              "listener.security.protocol.map":"CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT",
              "inter.broker.listener.name":"PLAINTEXT","log.dirs":(DATA/"kafka").as_posix(),
              "offsets.topic.replication.factor":1,"transaction.state.log.replication.factor":1,
              "transaction.state.log.min.isr":1,"group.initial.rebalance.delay.ms":0,
              "offsets.topic.num.partitions":3,"log.cleaner.dedupe.buffer.size":16777216}
    config.write_text("".join(f"{key}={value}\n" for key,value in values.items()), encoding="ascii")
    if not (DATA / "kafka/meta.properties").exists():
        cluster_id = base64.urlsafe_b64encode(uuid.uuid4().bytes).decode().rstrip("=")
        run(java_tool("kafka.tools.StorageTool", "format","--standalone","-t",cluster_id,"-c",config))
    start("kafka", JVM+["-Xmx384m","-cp",str(LIB/"*"),str(ROOT/"scripts/LocalBroker.java"),str(config)])
    wait(lambda: tcp(PORT["broker"]),60,"Kafka")


SERVICE_MODULES = {
    "alpha": ("bank", "bank_alpha"), "beta": ("bank", "bank_beta"), "switch": ("switch", "switch_db"),
    "notifier": ("notifier", "notifier_db"), "recon": ("recon", "recon_db"),
}


def start_service(name, overrides=None):
    module, db = SERVICE_MODULES[name]
    jar = next((ROOT/module/"target").glob(module+"-*.jar"))
    settings = {"SERVICE_PORT":str(PORT[name]), "DATABASE_URL":f"jdbc:postgresql://127.0.0.1:{PORT['pg']}/{db}",
                "DATABASE_USER":db+"_app", "DATABASE_PASSWORD":ENV["PASSWORD_"+db]}
    proc = start(name, JVM+["-jar",str(jar)], {**settings, **(overrides or {})})
    wait(lambda: request(name,"/actuator/health")["status"]=="UP",90,name)
    return proc


def request(service,path,data=None,key=None,signed=False,wait_seconds=5):
    headers={"Content-Type":"application/json"}
    raw=json.dumps(data,separators=(",",":")).encode() if data is not None else None
    if signed:
        issued=datetime.now(timezone.utc).isoformat().replace("+00:00","Z")
        fields=("POST" if raw is not None else "GET",path,issued,hashlib.sha256(raw or b"").hexdigest())
        digest=hmac.digest(ENV["CLIENT_SECRET"].encode(),"\n".join(fields).encode(),"sha256")
        headers.update({"X-Client-Id":"demo-psp","X-Timestamp":issued,"X-Signature":base64.b64encode(digest).decode()})
        if key: headers.update({"Idempotency-Key":key,"Prefer":f"wait={wait_seconds}"})
    elif path.startswith(("/internal/","/admin/")):
        headers["X-Service-Token"]=ENV["SERVICE_TOKEN"]
    req=urllib.request.Request(url(service)+path,raw,headers)
    with urllib.request.urlopen(req,timeout=9) as response:
        return json.load(response)


def require(condition,message):
    if not condition:
        raise RuntimeError(message)


def demo():
    payer=request("alpha","/internal/v1/accounts",{"amountMinor":10000})["id"]
    payee=request("beta","/internal/v1/accounts",{"amountMinor":500})["id"]
    def payment(amount,recipient,expected):
        key=str(uuid.uuid4())
        body={"clientReference":str(uuid.uuid4()),"payer":{"bank":"ALPHA","accountId":payer},
              "payee":{"bank":"BETA","accountId":recipient},"amountMinor":amount,"currency":"USD"}
        view=request("switch","/v1/payments",body,key,True)
        path="/v1/payments/"+view["paymentId"]
        wait(lambda: request("switch",path,signed=True)["status"]==expected,30,"payment "+expected)
        replay=request("switch","/v1/payments",body,key,True)
        require(replay["paymentId"]==view["paymentId"],"Replay created a different payment")
        conflict={**body,"amountMinor":amount+1}
        try:
            request("switch","/v1/payments",conflict,key,True)
        except urllib.error.HTTPError as error:
            require(error.code==422,"Unexpected conflict status")
        else:
            raise RuntimeError("Conflicting replay accepted")
        result=request("recon","/admin/v1/recon/payments/"+view["paymentId"],{})
        require(result["outcome"]=="MATCH","Unmatched bank records: "+str(result))
        states=[r["to"] for r in replay["timeline"]]
        wait(lambda: [r["status"] for r in request("notifier","/internal/v1/notifications/"+view["paymentId"])]==states,
             45,"Kafka notification history")
        print(f"{view['paymentId']}  {' -> '.join(states)}  MATCH",flush=True)
    payment(1250,payee,"COMPLETED")
    payment(20000,payee,"FAILED")
    payment(250,str(uuid.uuid4()),"REVERSED")
    for bank,account,balance in (("alpha",payer,8750),("beta",payee,1750)):
        actual=request(bank,"/internal/v1/accounts/"+account)["balanceMinor"]
        require(actual==balance,f"{bank} expected {balance}, got {actual}")
    run(java_tool(str(ROOT/"scripts/DatabaseSetup.java"),"audit"))
    print("PASS: balances, duplicate submissions, payload conflicts, reversals, reconciliation and event delivery.",flush=True)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action",choices=["demo","serve","check"])
    args=parser.parse_args()
    initialize()
    pg=None
    try:
        for port in PORT.values():
            with socket.socket() as probe:
                probe.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
                probe.bind(("127.0.0.1",port))
        pg=postgres()
        kafka()
        if args.action=="check":
            import campaign
            campaign.run(sys.modules[__name__])
            return
        for name in SERVICE_MODULES:
            start_service(name)
        if args.action=="demo":
            demo()
        else:
            print("Clearline is running at "+url("switch")+". Ctrl+C stops this stack.",flush=True)
            while True:
                time.sleep(1)
                for name,proc in PROCESSES:
                    if proc.poll() is not None: raise RuntimeError(name+" exited")
    finally:
        for name,proc in reversed(PROCESSES):
            if proc.poll() is None:
                if name=="kafka":
                    proc.stdin.close()
                    with contextlib.suppress(subprocess.TimeoutExpired):
                        proc.wait(timeout=30)
                if name=="postgres" and pg and (pg[0]/"pg_ctl.exe").exists():
                    with contextlib.suppress(subprocess.SubprocessError):
                        run([pg[0]/"pg_ctl.exe","-D",pg[1],"stop","-m","fast","-t","30"],timeout=35)
                if proc.poll() is None: proc.terminate()
                proc.wait(timeout=15)


if __name__=="__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
