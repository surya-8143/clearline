"""Check each documented trust boundary against the running local release."""
import json
import re
from datetime import datetime, timezone
from urllib.error import HTTPError
from urllib.parse import urlsplit
from urllib.request import Request, urlopen
from uuid import uuid4


def verify(lab):
    services = {18080:"switch",18081:"alpha",18082:"beta",18083:"recon",18084:"notifier"}
    date = datetime.now(timezone.utc).date().isoformat()
    fixture = str(uuid4())
    results = []
    def check(service, route, method, identity, expected):
        headers = {"Content-Type":"application/json","Idempotency-Key":fixture}
        if identity == "internal": headers["X-Service-Token"] = lab.ENV["SERVICE_TOKEN"]
        if identity == "AUDITOR": headers["Authorization"] = "Bearer " + lab.operator_token("AUDITOR")
        if identity == "OPS": headers["Authorization"] = "Bearer " + lab.operator_token("OPS")
        data = b"{}" if method == "POST" else None
        req = Request(lab.url(service)+route, data=data, method=method, headers=headers)
        try:
            with urlopen(req, timeout=10) as response: status = response.status
        except HTTPError as error: status = error.code
        if status not in expected: raise RuntimeError(f"{service} {method} {route} {identity} returned {status}, expected {expected}")
        results.append({"service":service,"route":re.sub(fixture,"{id}",route),"method":method,"identity":identity,"status":status})

    seen=set()
    for file in sorted((lab.ROOT/"docs/api").glob("openapi-*.json")):
        doc = json.loads(file.read_text())
        for path, methods in doc["paths"].items():
            for method, spec in methods.items():
                if method not in {"get","post"}: continue
                for endpoint in spec.get("servers",doc.get("servers",[])):
                    service=services[urlsplit(endpoint["url"]).port]
                    if (service,path,method) in seen: continue
                    seen.add((service,path,method))
                    route=re.sub(r"{(?:id|ref)}",fixture,path).replace("{leg}","DEBIT")
                    if "date" in {p.get("name") for p in spec.get("parameters",[])}: route+="?date="+date
                    check(service,route,method.upper(),"anonymous",{401})
                    if path.startswith("/admin/"):
                        check(service,route,method.upper(),"internal",{401})
                        check(service,route,method.upper(),"AUDITOR",{403} if method=="post" else {200,404})
                    elif path.startswith("/internal/"):
                        check(service,route,method.upper(),"OPS",{401})
    for service in lab.SERVICE_MODULES:
        check(service,"/actuator/health","GET","anonymous",{200})
        check(service,"/actuator/prometheus","GET","anonymous",{401})
        check(service,"/actuator/prometheus","GET","internal",{200})
    (lab.LOG/"access.json").write_text(json.dumps({"routes":len(seen),"checks":results},indent=2))
    print(f"Verified {len(results)} authorization checks across {len(seen)} documented service routes and five actuator pairs.",flush=True)
