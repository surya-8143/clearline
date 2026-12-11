"""Measure end-to-end completion latency including queueing on a scheduled arrival stream."""
import concurrent.futures
import json
import math
import os
import time


def measure(lab,body,submit,status,output):
    results=[]
    count=int(os.environ.get("CLEARLINE_BENCH_SAMPLES","60"))
    if count<10: raise ValueError("At least 10 samples are required")
    for rate in (2,5,10,20,40):
        started=time.monotonic()
        def run(i):
            target=started+i/rate
            time.sleep(max(0,target-time.monotonic()))
            payment=submit(body(i,"load-"+str(rate)))
            cutoff=time.monotonic()+90
            while time.monotonic()<cutoff:
                s=status(payment)
                if s=="COMPLETED": return 1000*(time.monotonic()-target)
                if s!="PROCESSING": raise RuntimeError("Benchmark payment ended "+s)
                time.sleep(.04)
            raise RuntimeError("Benchmark payment exceeded deadline")
        with concurrent.futures.ThreadPoolExecutor(max_workers=48) as pool:
            times=sorted(pool.map(run,range(count)))
        row={"offered_per_s":rate,"completed":count,"completed_per_s":round(count/(time.monotonic()-started),2),
             "p95_ms":round(times[math.ceil(.95*count)-1],1),"p99_ms":round(times[math.ceil(.99*count)-1],1),
             "within_5s":sum(t<=5000 for t in times)}
        results.append(row);print("Benchmark "+json.dumps(row),flush=True)
    (output/"benchmarks.json").write_text(json.dumps(results,indent=2))
    return results
