"""Release verification with live banks, a durable switch, Kafka and PostgreSQL."""
import concurrent.futures as futures
import hashlib
import json
import os
import random
import statistics
import subprocess
import time
import urllib.error
import urllib.request
import uuid
from datetime import datetime, timezone
from pathlib import Path
from campaign import BankGate


def run(lab, pg):
    seeds = int(os.environ.get("CLEARLINE_SEEDS","20"))
    random_runs = int(os.environ.get("CLEARLINE_RANDOM_RUNS","1000"))
    if min(seeds,random_runs)<1:
        raise ValueError("Positive campaign sizes required")
    lab.ENV["CLIENT_RATE_PER_SECOND"]="10000"
    lab.ENV["PAYMENT_DEADLINE_SECONDS"]="6"
    lab.JVM.append("-XX:TieredStopAtLevel=1")
    lab.JVM.append("-XX:ActiveProcessorCount=3")
    run_id=uuid.uuid4().hex
    output=lab.LOCAL/"evidence"/run_id
    output.mkdir(parents=True)
    report={"run":run_id,"start":datetime.now(timezone.utc).isoformat(),"seedCount":seeds,"scenarios":[]}
    print("Evidence "+str(output),flush=True)
    def checkpoint(name,**measurements):
        report["scenarios"].append({"scenario":name,**measurements})
        (output/"results.json").write_text(json.dumps(report,indent=2))
        print("PASS "+name+" "+json.dumps(measurements),flush=True)

    with BankGate(lab.PORT["alpha"]) as alpha, BankGate(lab.PORT["beta"]) as beta:
        routes={"ALPHA_URL":alpha.url,"BETA_URL":beta.url}
        for name in lab.SERVICE_MODULES:
            lab.start_service(name,routes if name=="switch" else {})
        # Account identifiers and idempotency keys are fresh on each execution.
        payer=lab.request("alpha","/internal/v1/accounts",{"amountMinor":500000000})["id"]
        payee=lab.request("beta","/internal/v1/accounts",{"amountMinor":5000})["id"]
        def body(seed,case,recipient=payee):
            rng=random.Random(seed)
            return {"clientReference":f"{run_id}-{case}-{seed}","payer":{"bank":"ALPHA","accountId":payer},
                    "payee":{"bank":"BETA","accountId":recipient},"currency":"USD","amountMinor":rng.randint(1,1000)}
        def submit(b):
            key=hashlib.sha256(b["clientReference"].encode()).hexdigest()
            return lab.request("switch","/v1/payments",b,key,True,0)["paymentId"]
        def status(i):
            return lab.request("switch","/v1/payments/"+i,signed=True)["status"]
        def submit_set(case,count=seeds):
            with futures.ThreadPoolExecutor(max_workers=16) as pool:
                return list(pool.map(submit,[body(i,case) for i in range(count)]))
        def finish(ids,allowed=("COMPLETED",)):
            pending=set(ids)
            until=time.monotonic()+240
            while pending and time.monotonic()<until:
                for i in list(pending):
                    state=status(i)
                    if state in allowed: pending.remove(i)
                    elif state!="PROCESSING": raise RuntimeError(f"{i} ended in {state}; expected {allowed}")
                if pending: time.sleep(0.15)
            lab.require(not pending,"Payment deadline exceeded in campaign")
        def checked(case,allowed=("COMPLETED",)):
            ids=submit_set(case);finish(ids,allowed);checkpoint(case,payments=len(ids));return ids
        def stop(name, graceful=False):
            owned=next(item for item in lab.PROCESSES if item[0]==name)
            proc=owned[1]
            if name=="postgres":
                lab.run([pg[0]/"pg_ctl.exe","-D",pg[1],"stop","-m","fast","-t","45"])
            elif graceful and name=="kafka": proc.stdin.close()
            else: proc.kill()
            proc.wait(timeout=60);lab.PROCESSES.remove(owned)
        checked("baseline")
        beta.delay=0.15
        checked("slow-bank")
        beta.delay=0
        alpha.arm("debit","before",seeds)
        checked("lost-requests",("COMPLETED","FAILED"))
        beta.arm("credit","after",seeds)
        checked("lost-acknowledgements")
        alpha.arm("debit","reset",seeds)
        checked("connection-resets",("COMPLETED","FAILED"))
        alpha.arm("debit","pause")
        ids=submit_set("switch-crash")
        lab.require(alpha.committed.wait(20),"No committed debit observed before switch crash")
        stop("switch");alpha.release.set();lab.start_service("switch",routes)
        finish(ids);checkpoint("switch-crash",payments=len(ids))
        stop("kafka",True)
        checked("kafka-outage")
        lab.kafka()
        ids=submit_set("database-restart")
        stop("postgres");lab.postgres();finish(ids);checkpoint("database-restart",payments=len(ids))
        beta.arm("*","before",100000)
        ids=submit_set("long-bank-outage")
        finish(ids,("UNDER_REVIEW",))
        beta.arm("*","before",0)
        for i in ids:
            lab.request("switch","/admin/v1/payments/"+i+"/retry-now",{"reason":"Bank recovered after qualification outage"})
        finish(ids,("COMPLETED","REVERSED"));checkpoint("long-bank-outage",payments=len(ids),manualReviews=len(ids))
        with futures.ThreadPoolExecutor(max_workers=32) as pool:
            duplicate=list(pool.map(submit,[body(i%seeds,"duplicates") for i in range(1000)]))
        lab.require(len(set(duplicate))==min(seeds,1000),"Duplicate created another payment")
        finish(set(duplicate));checkpoint("duplicate-storm",requests=1000,unique=len(set(duplicate)))
        replay=subprocess.run(lab.JVM+[str(lab.ROOT/"scripts/ConcurrentReplay.java"),lab.url("switch"),payer,payee],env=lab.ENV,cwd=lab.ROOT,capture_output=True,text=True)
        lab.require(replay.returncode==0, "Simultaneous replay failed: "+replay.stderr[-4000:])
        replay_id=str(uuid.UUID(replay.stdout.strip()))
        finish([replay_id])
        checkpoint("simultaneous-replay",released=1000,unique=1,payment=replay_id)
        checked("hot-accounts")
        alpha.arm("debit","reset",seeds);beta.arm("credit","after",seeds);beta.delay=.05
        checked("combined-faults",("COMPLETED","FAILED","REVERSED"))
        beta.delay=0;alpha.arm("*","before",0);beta.arm("*","before",0)
        # Each seed chooses a funded transfer or a reversal and optionally duplicates its input.
        def randomized(seed):
            rng=random.Random(seed)
            missing=rng.randrange(5)==0
            recipient=str(uuid.uuid5(uuid.NAMESPACE_URL,"clearline-missing-"+str(seed))) if missing else payee
            b=body(seed,"random",recipient)
            i=submit(b)
            if rng.randrange(3)==0: lab.require(submit(b)==i,"Seed replay mismatch "+str(seed))
            return seed,i,"REVERSED" if missing else "COMPLETED"
        for lo in range(0,random_runs,100):
            with futures.ThreadPoolExecutor(max_workers=12) as pool:
                group=list(pool.map(randomized,range(lo,min(random_runs,lo+100))))
            for expected in ("REVERSED","COMPLETED"):
                finish([i for _,i,state in group if state==expected],(expected,))
            with (output/"seeds.jsonl").open("a") as stream:
                for seed,i,state in group: stream.write(json.dumps({"seed":seed,"payment":i,"outcome":state})+"\n")
        checkpoint("randomized-end-to-end",runs=random_runs)
        from datetime import date
        day=datetime.now(timezone.utc).date().isoformat()
        result=lab.request("recon","/admin/v1/recon/run?date="+day,{})
        repeat=lab.request("recon","/admin/v1/recon/run?date="+day,{})
        lab.require(result==repeat and not result["breaks"],"Settlement produced breaks or changed on rerun: "+str(result)[:500])
        lab.require(sum(result["netMinor"].values())==0,"Nonzero final settlement")
        checkpoint("daily-settlement",positions=result["netMinor"],breaks=0)
        # Exercise missing credentials, read-only and write roles against protected APIs.
        def role_test(role,method,expected):
            headers={"Authorization":"Bearer "+lab.operator_token(role)} if role else {}
            target="/admin/v1/recon/positions?date="+day if method=="GET" else "/admin/v1/recon/run?date="+day
            req=urllib.request.Request(lab.url("recon")+target,headers=headers,method=method)
            try:
                with urllib.request.urlopen(req,timeout=10) as resp: code=resp.status
            except urllib.error.HTTPError as exc: code=exc.code
            lab.require(code==expected,f"{role} {method}: {code}")
        role_test(None,"GET",401);role_test("AUDITOR","POST",403);role_test("AUDITOR","GET",200);role_test("OPS","POST",200)
        checkpoint("operator-authorization")
        from urllib.request import Request, urlopen
        previous={row["id"] for row in lab.request("notifier","/admin/v1/dead-letters")}
        probe=lab.run(lab.java_tool(str(lab.ROOT/"scripts/DeadLetterProbe.java")),capture_output=True,text=True)
        corrected=json.loads(probe.stdout.strip())
        def pending_letter():
            return next((row for row in lab.request("notifier","/admin/v1/dead-letters")
                         if row["id"] not in previous and row["reason"]=="INVALID_EVENT"),None)
        lab.wait(pending_letter,45,"invalid event quarantine")
        letter=pending_letter()["id"]
        for _ in range(2):
            request=Request(lab.url("notifier")+"/admin/v1/dead-letters/"+letter+"/replay",
                            data=json.dumps(corrected).encode(),headers={"Content-Type":"application/json",
                            "Authorization":"Bearer "+lab.operator_token()})
            with urlopen(request,timeout=15) as reply: lab.require(reply.status==200,"Replay failed")
        lab.require(any(r["id"]==letter and r["replayed_at"] for r in lab.request("notifier","/admin/v1/dead-letters")),"Replay missing audit")
        # The preceding burst can leave thousands of acknowledged payments queued in the outbox.
        lab.demo(notification_timeout=180)
        lab.request("switch","/admin/v1/audit")
        lab.request("switch","/admin/v1/payments")
        lab.request("recon","/admin/v1/recon/breaks?date="+day)
        checkpoint("dead-letter-replay",corrected=1,repeat=1)
        from benchmarks import measure
        report["benchmarks"]=measure(lab,body,submit,status,output)
        lab.run(lab.java_tool(str(lab.ROOT/"scripts/DatabaseSetup.java"),"audit"))
        audit=lab.java_tool(str(lab.ROOT/"scripts/FullAudit.java"))
        for attempt in range(24):
            result=lab.run(audit,capture_output=True,text=True) if attempt==23 else subprocess.run(
                audit,capture_output=True,text=True,cwd=lab.ROOT,env=lab.ENV)
            if result.returncode==0: break
            time.sleep(2)
        (output/"audit.txt").write_text(result.stdout)
        checkpoint("cross-database-invariants",evidence=result.stdout.strip())
        if lab.ENV.get("CLEARLINE_COVERAGE")=="1":
            from coverage_report import collect
            collect(lab,output)
        report["finished"]=datetime.now(timezone.utc).isoformat()
        (output/"results.json").write_text(json.dumps(report,indent=2))
