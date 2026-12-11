"""Provision and run loopback-only telemetry from public upstream Windows distributions."""
import json
import os
from pathlib import Path
import urllib.request


def start(lab):
    root=lab.ROOT/"deploy/observability"
    home=lab.LOCAL/"monitoring"
    for directory in (home, home/"grafana-data", home/"plugins"):
        directory.mkdir(parents=True, exist_ok=True)
    def exe(folder,name):
        paths=list((lab.LOCAL/"tools"/folder).rglob(name+".exe"))
        if not paths: raise RuntimeError(f"Install the optional {folder} tools with scripts/monitoring-tools.ps1")
        return paths[0]
    password_file=home/"grafana-password"
    if not password_file.exists():
        import secrets
        with password_file.open("x") as f: f.write(secrets.token_urlsafe(32))
    grafana=exe("grafana","grafana")
    prom=exe("prometheus","prometheus")
    jaeger=exe("jaeger","jaeger")
    credentials=home/"service-token"
    credentials.write_text(lab.ENV["SERVICE_TOKEN"])
    jobs=[{"job_name":name,"metrics_path":"/actuator/prometheus","http_headers":{"X-Service-Token":{"files":[credentials.as_posix()]}},
           "static_configs":[{"targets":[f"127.0.0.1:{lab.PORT[name]}"]}]} for name in lab.SERVICE_MODULES]
    config={"global":{"scrape_interval":"3s","evaluation_interval":"5s"},"rule_files":[(root/"rules.yml").as_posix()],"scrape_configs":jobs}
    (home/"prometheus.yml").write_text(json.dumps(config))
    provision=home/"provisioning"
    for name in ("datasources","dashboards","alerting","plugins"): (provision/name).mkdir(parents=True,exist_ok=True)
    (provision/"datasources"/"local.yaml").write_text(json.dumps({"apiVersion":1,"datasources":[
        {"name":"Clearline metrics","uid":"clearline-prom","type":"prometheus","access":"proxy","url":"http://127.0.0.1:19090","isDefault":True},
        {"name":"Clearline traces","uid":"clearline-traces","type":"jaeger","access":"proxy","url":"http://127.0.0.1:16686"}]}))
    (provision/"dashboards"/"local.yaml").write_text(json.dumps({"apiVersion":1,"providers":[{"name":"Clearline",
         "folder":"Clearline","type":"file","options":{"path":(root/"dashboards").as_posix()}}]}))
    lab.start("jaeger",[jaeger,"--config",root/"jaeger.yaml"])
    lab.start("prometheus",[prom,"--config.file="+str(home/"prometheus.yml"),"--web.listen-address=127.0.0.1:19090",
                            "--storage.tsdb.path="+str(home/"metrics"),"--storage.tsdb.retention.time=2d"])
    # A local viewer can read dashboards. Editing requires the generated administrator password.
    lab.start("grafana",[grafana,"server","--homepath",grafana.parents[1]],{
        "GF_PATHS_DATA":str(home/"grafana-data"),"GF_PATHS_LOGS":str(lab.LOG),"GF_PATHS_PLUGINS":str(home/"plugins"),
        "GF_PATHS_PROVISIONING":str(provision),"GF_SERVER_HTTP_ADDR":"127.0.0.1","GF_SERVER_HTTP_PORT":"13000",
        "GF_AUTH_ANONYMOUS_ENABLED":"true","GF_AUTH_ANONYMOUS_ORG_ROLE":"Viewer",
        "GF_SECURITY_ADMIN_PASSWORD":password_file.read_text(),"GF_ANALYTICS_REPORTING_ENABLED":"false",
        "GF_PLUGINS_PREINSTALL_DISABLED":"true","GF_ANALYTICS_CHECK_FOR_UPDATES":"false"})
    for port in (19090,13000,16686,4318): lab.wait(lambda: lab.tcp(port),120,str(port))
    lab.ENV["CLEARLINE_TRACING"]="1"
    print("Grafana http://127.0.0.1:13000  Jaeger http://127.0.0.1:16686  Prometheus http://127.0.0.1:19090",flush=True)
