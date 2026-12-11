"""Merge exercise of live services with unit tests and enforce the plan's coverage targets."""
import json
import xml.etree.ElementTree as ET


def collect(lab, output):
    cli = next((lab.LOCAL / "tools").glob("org.jacoco.cli-*-nodeps.jar"))
    folder = output / "coverage"
    folder.mkdir(exist_ok=True)
    cmd = lab.JVM + ["-jar", str(cli)]
    for service in lab.SERVICE_MODULES:
        lab.run(cmd + ["dump", "--address", "127.0.0.1", "--port", str(lab.PORT[service] + 3000),
                       "--destfile", str(folder / (service + ".exec"))])
    modules = ("bank", "common", "switch", "notifier", "recon")
    report = cmd + ["report", *map(str, folder.glob("*.exec"))]
    for module in modules:
        target = lab.ROOT / module / "target"
        if (target / "jacoco.exec").exists():
            report.append(str(target / "jacoco.exec"))
        report.extend(["--classfiles", str(target / "classes"), "--sourcefiles", str(lab.ROOT / module / "src/main/java")])
    xml = folder / "coverage.xml"
    lab.run(report + ["--xml", str(xml), "--html", str(folder / "html")])
    root = ET.parse(xml).getroot()
    def counts(nodes, kind):
        counters = [n.find(f"counter[@type='{kind}']") for n in nodes]
        covered = sum(int(c.get("covered")) for c in counters if c is not None)
        missed = sum(int(c.get("missed")) for c in counters if c is not None)
        return {"covered": covered, "total": covered + missed, "fraction": covered / (covered + missed)}
    domain = [c for c in root.findall("package/class") if c.get("name").rsplit("/",1)[-1].split("$")[0] in {"Saga", "Matcher"}]
    results = {"overallLine": counts([root], "LINE"), "domainLine": counts(domain,"LINE"), "domainBranch": counts(domain,"BRANCH")}
    (folder/"summary.json").write_text(json.dumps(results,indent=2))
    print("JaCoCo " + json.dumps(results),flush=True)
    for k,target in (("overallLine",.80),("domainLine",.90),("domainBranch",.80)):
        lab.require(results[k]["fraction"] >= target, f"{k} below {target:.0%}; inspect {folder}")
