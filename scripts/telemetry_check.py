import json
import time
import urllib.request
from pathlib import Path


def get(url):
    with urllib.request.urlopen(url,timeout=8) as response: return json.load(response)


def verify(lab):
    payment=lab.demo()
    day=__import__("datetime").datetime.now(__import__("datetime").timezone.utc).date().isoformat()
    lab.request("recon","/admin/v1/recon/run?date="+day,{})
    titles={}
    for uid in ("payments","banks","events","runtime"):
        dash=get("http://127.0.0.1:13000/api/dashboards/uid/clearline-"+uid)["dashboard"]
        titles[uid]=dash["title"]
    def healthy():
        targets=get("http://127.0.0.1:19090/api/v1/targets")["data"]["activeTargets"]
        return len(targets)==5 and all(t["health"]=="up" for t in targets)
    lab.wait(healthy,90,"all five Prometheus targets")
    wanted={"clearline-"+name for name in lab.SERVICE_MODULES}
    parent=lab.request("switch","/internal/v1/payments/"+payment)["traceparent"]
    trace_id=parent.split("-")[1]
    def complete_trace():
        with urllib.request.urlopen("http://127.0.0.1:16686/api/v3/traces/"+trace_id,timeout=10) as response:
            chunks=[json.loads(line) for line in response if line.strip()]
        services=set()
        for chunk in chunks:
            for group in chunk.get("result",chunk).get("resourceSpans",[]):
                for attr in group["resource"].get("attributes",[]):
                    if attr["key"]=="service.name": services.add(attr["value"]["stringValue"])
        return wanted<=services
    lab.wait(complete_trace,120,"one payment trace containing all five application processes")
    evidence={"dashboards":titles,"healthyTargets":5,"traceID":trace_id,"services":sorted(wanted)}
    (lab.LOG/"telemetry.json").write_text(json.dumps(evidence,indent=2))
    print(json.dumps(evidence),flush=True)
