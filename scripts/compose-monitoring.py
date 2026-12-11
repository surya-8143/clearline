"""Generate container monitoring configuration using the existing private Compose credentials."""
import json
from pathlib import Path
import secrets

root = Path(__file__).resolve().parents[1]
folder = root / ".local/compose"
keys = dict(line.split("=",1) for line in (folder/".env").read_text().splitlines() if line)
mon = folder/"monitoring"
mon.mkdir(exist_ok=True)
(mon/"service-token").write_text(keys["SERVICE_TOKEN"])
pw = folder/"grafana-password"
if not pw.exists():
    with pw.open("x") as stream: stream.write(secrets.token_hex(32))
(mon/"jaeger.yml").write_text((root/"deploy/observability/jaeger.yaml").read_text().replace("127.0.0.1:", "0.0.0.0:"))
jobs = [{"job_name": name,"metrics_path":"/actuator/prometheus",
         "http_headers":{"X-Service-Token":{"files":["/etc/clearline/service-token"]}},
         "static_configs":[{"targets":[name+":8080"]}]} for name in ("alpha","beta","switch","recon","notifier")]
(mon/"prometheus.yml").write_text(json.dumps({"global":{"scrape_interval":"3s","evaluation_interval":"5s"},
     "rule_files":["/etc/clearline-rules.yml"],"scrape_configs":jobs},indent=2))
provision = folder/"provisioning"
for section in ("datasources","dashboards","alerting","plugins"):
    (provision/section).mkdir(parents=True,exist_ok=True)
(provision/"datasources/local.yml").write_text(json.dumps({"apiVersion":1,"datasources":[
    {"name":"Clearline metrics","uid":"clearline-prom","type":"prometheus","access":"proxy","url":"http://prometheus:9090","isDefault":True},
    {"name":"Clearline traces","uid":"clearline-traces","type":"jaeger","access":"proxy","url":"http://jaeger:16686"}]}))
(provision/"dashboards/local.yml").write_text(json.dumps({"apiVersion":1,"providers":[{"name":"Clearline","folder":"Clearline",
    "type":"file","options":{"path":"/var/lib/clearline/dashboards"}}]}))
