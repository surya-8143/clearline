"""Submit a one-minute workload through a switch restart and a Kafka outage."""
import concurrent.futures
import subprocess
import time
import urllib.error
import uuid
import local


def main():
    settings_file=local.ROOT/".local/compose/.env"
    local.ENV.update(dict(line.split("=",1) for line in settings_file.read_text().splitlines()))
    cmd=["docker","compose","--env-file",str(settings_file),"-f",str(local.ROOT/"deploy/compose.yml")]
    payer=local.request("alpha","/internal/v1/accounts",{"amountMinor":10000})["id"]
    payee=local.request("beta","/internal/v1/accounts",{"amountMinor":10})["id"]
    def submit():
        key=str(uuid.uuid4())
        body={"clientReference":key,"payer":{"bank":"ALPHA","accountId":payer},
              "payee":{"bank":"BETA","accountId":payee},"amountMinor":1,"currency":"USD"}
        until=time.monotonic()+100
        while True:
            try: return local.request("switch","/v1/payments",body,key,True,0)["paymentId"]
            except (OSError,urllib.error.URLError):
                if time.monotonic()>=until: raise
                time.sleep(.5)
    def disrupt():
        time.sleep(8)
        subprocess.run(cmd+["stop","kafka"],check=True)
        try:
            time.sleep(4)
            subprocess.run(cmd+["kill","-s","SIGKILL","switch"],check=True)
        finally:
            subprocess.run(cmd+["start","kafka","switch"],check=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        fault=pool.submit(disrupt)
        jobs=[]
        start=time.monotonic()
        for i in range(120):
            time.sleep(max(0,start+i/2-time.monotonic()))
            jobs.append(pool.submit(submit))
        fault.result()
        ids={j.result() for j in jobs}
    local.require(len(ids)==120,"Expected 120 unique payment IDs")
    for i in ids:
        local.wait(lambda: local.request("switch","/v1/payments/"+i,signed=True)["status"]=="COMPLETED",90,"terminal payment")
    for bank,account,expected in (("alpha",payer,9880),("beta",payee,130)):
        local.require(local.request(bank,"/internal/v1/accounts/"+account)["balanceMinor"]==expected,"Balance mismatch in "+bank)
    print("PASS: 120 transfers across a switch restart and Kafka outage, with both ending balances verified.",flush=True)


if __name__=="__main__":
    main()
