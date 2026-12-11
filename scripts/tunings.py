"""Compare one control with five controlled changes, reusing the same database and host."""
import json
import os
import platform
import statistics
import subprocess
import uuid


def run(lab):
    lab.JVM.extend(["-XX:TieredStopAtLevel=1","-XX:ActiveProcessorCount=3"])
    lab.ENV["CLIENT_RATE_PER_SECOND"]="10000"
    for name in lab.SERVICE_MODULES: lab.start_service(name)
    payer=lab.request("alpha","/internal/v1/accounts",{"amountMinor":200000000})["id"]
    payee=lab.request("beta","/internal/v1/accounts",{"amountMinor":100})["id"]
    exe=next((lab.LOCAL/"tools/k6").rglob("k6.exe"),None)
    if exe is None: raise RuntimeError('Install k6 with scripts/monitoring-tools.ps1')
    output=lab.LOCAL/"evidence"/("performance-"+uuid.uuid4().hex[:8])
    output.mkdir(parents=True)
    report={"platform":platform.platform(),"processor":platform.processor(),"available_cpu_count":os.cpu_count(),"experiments":[]}
    def restart(name,config):
        owned=next(item for item in lab.PROCESSES if item[0]==name)
        owned[1].terminate();owned[1].wait(timeout=30);lab.PROCESSES.remove(owned)
        lab.start_service(name,config)
    def measure(label,duration):
        path=output/(label+".json")
        env={**lab.ENV,"RUN":uuid.uuid4().hex,"PAYER":payer,"PAYEE":payee,"RATE":"8","DURATION":duration,"BASE_URL":lab.url("switch")}
        with (output/(label+".log")).open("w") as log:
            proc=subprocess.run([exe,"run","--quiet","--summary-trend-stats","avg,p(95),p(99)","--summary-export",path,lab.ROOT/"load/payments.js"],
                env=env,cwd=lab.ROOT,stdout=log,stderr=subprocess.STDOUT)
        if not path.exists(): raise RuntimeError("k6 failed: "+str(log.name))
        metrics=json.loads(path.read_text(encoding="utf-8-sig"))["metrics"]
        def values(m): return metrics[m].get("values",metrics[m])
        duration_ms=values("payment_complete_ms")
        result={"name":label,"duration":duration,"offered_per_s":8,"requests":values("http_reqs")["count"],
                "completed_fraction":values("payments_completed").get("value",values("payments_completed").get("rate")),
                "p95_ms":duration_ms["p(95)"],"p99_ms":duration_ms["p(99)"],"passed":proc.returncode==0}
        print("K6 "+str(result),flush=True)
        return result
    measure("warmup","60s")
    report["sustained"]=measure("steady-state","5m")
    experiments=[("control","switch",{}),("single-worker","switch",{"WORKER_BATCH_SIZE":"1"}),
                 ("small-pool","switch",{"SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE":"2"}),
                 ("platform-threads","switch",{"SPRING_THREADS_VIRTUAL_ENABLED":"false"}),
                 ("slow-poll","switch",{"WORKER_POLL_MS":"50"}),
                 ("sharded-clearing","bank",{"CLEARING_SHARDS":"16"})]
    (output/"summary.json").write_text(json.dumps(report,indent=2))
    if os.environ.get("CLEARLINE_BASELINE_ONLY")=="1": experiments=[]
    for label,name,settings in experiments:
        if name=="bank":
            restart("switch",{})
            for bank in ("alpha","beta"): restart(bank,settings)
        else: restart(name,settings)
        runs=[measure(label+"-"+str(i),"15s") for i in range(3)]
        report["experiments"].append({"setting":label,"overrides":settings,"runs":runs,"median_p99_ms":statistics.median(x["p99_ms"] for x in runs)})
        (output/"summary.json").write_text(json.dumps(report,indent=2))
        lab.run(lab.java_tool(str(lab.ROOT/"scripts/DatabaseSetup.java"),"audit"))
    lab.run(lab.java_tool(str(lab.ROOT/"scripts/FullAudit.java")))
    if not report["sustained"]["passed"]: raise RuntimeError("Sustained benchmark missed a k6 threshold; see "+str(output))
