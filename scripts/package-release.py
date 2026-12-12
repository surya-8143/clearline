"""Assemble an offline Windows distribution from the verified local build."""
import hashlib
import json
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path
from zipfile import ZIP_STORED, ZipFile

ROOT = Path(__file__).resolve().parents[1]
NS = {"m": "http://maven.apache.org/POM/4.0.0"}
VERSION = ET.parse(ROOT / "pom.xml").findtext("m:version", namespaces=NS)
DEST = ROOT / "release" / f"v{VERSION}"
MODULES = ("bank", "switch", "notifier", "recon")


def checksum(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def write_release_sbom(infra):
    aggregate = ROOT / "target/classes/META-INF/sbom/application.cdx.json"
    bom = json.loads(aggregate.read_text(encoding="utf-8"))
    components = bom["components"]
    names = {c["name"] for c in components if c.get("group") == "dev.clearline"}
    if not set((*MODULES, "common", "local-infra")) <= names:
        raise ValueError("Rebuild the complete Maven reactor in online mode to generate the release SBOM.")
    listed = {f"{c['name']}-{c['version']}.jar" for c in components}
    bundled = {p.name for p in infra}
    boot = next(c for c in components if c.get("group") == "org.springframework.boot" and c["name"] == "spring-boot")
    tools_name = "spring-boot-jarmode-tools"
    tools_file = f"{tools_name}-{boot['version']}.jar"
    tools_ref = f"pkg:maven/org.springframework.boot/{tools_name}@{boot['version']}?type=jar"
    dependencies = {d["ref"]: d for d in bom["dependencies"]}
    for module in MODULES:
        jar = ROOT / module / "target" / f"{module}-{VERSION}.jar"
        with ZipFile(jar) as app:
            libs = {Path(n).name for n in app.namelist() if n.startswith("BOOT-INF/lib/") and n.endswith(".jar")}
            bundled.update(libs)
            if tools_file in libs:
                if tools_file not in listed:
                    digest = hashlib.sha256(app.read("BOOT-INF/lib/" + tools_file)).hexdigest()
                    components.append({"type":"library", "group":"org.springframework.boot", "name":tools_name,
                                       "version":boot["version"], "purl":tools_ref, "bom-ref":tools_ref,
                                       "hashes":[{"alg":"SHA-256","content":digest}]})
                    listed.add(tools_file)
                    bom["dependencies"].append({"ref":tools_ref,"dependsOn":[]})
                parent = next(c for c in components if c.get("group") == "dev.clearline" and c["name"] == module)
                children = dependencies[parent["bom-ref"]]["dependsOn"]
                if tools_ref not in children:
                    children.append(tools_ref)
    if bundled - listed:
        raise ValueError("Bundled JARs missing from the SBOM: " + ", ".join(sorted(bundled - listed)))
    output = DEST / "sbom.cdx.json"
    output.write_text(json.dumps(bom, indent=2) + "\n", encoding="utf-8", newline="\n")
    return output


def main():
    DEST.mkdir(parents=True, exist_ok=True)
    name = f"Clearline-{VERSION}-windows-x64.zip"
    path = DEST / name
    pending = path.with_suffix(".partial")
    source = subprocess.check_output(["git", "ls-files", "-z"], cwd=ROOT).decode().split("\0")
    files = [(ROOT / p, p) for p in source if p and (ROOT / p).is_file()]
    jdk = ROOT / ".local/tools/jdk.zip"
    files.append((jdk, ".local/tools/jdk.zip"))
    infra_dir = f".local/infra-{VERSION}"
    infra = sorted((ROOT / infra_dir).glob("*.jar"))
    for pattern in ("embedded-postgres-binaries-windows-amd64-", "kafka_2.13-", "postgresql-"):
        if not any(p.name.startswith(pattern) for p in infra):
            raise FileNotFoundError(pattern)
    files.extend((p, f"{infra_dir}/{p.name}") for p in infra)
    for module in MODULES:
        jar = f"{module}/target/{module}-{VERSION}.jar"
        files.append((ROOT / jar, jar))
    sbom = write_release_sbom(infra)
    files.append((sbom, "sbom.cdx.json"))
    with ZipFile(pending, "w", ZIP_STORED) as archive:
        for file, member in files:
            archive.write(file, member)
        archive.writestr(".local/tools/jdk.sha256", checksum(jdk) + "\n")
    with ZipFile(pending) as archive:
        if bad := archive.testzip():
            raise ValueError("Archive verification failed for " + bad)
    pending.replace(path)
    artifacts = [path, sbom, *sorted((DEST / "images").glob("*.tar"))]
    with (DEST / "SHA256SUMS.txt").open("w", encoding="ascii", newline="\n") as sums:
        for artifact in artifacts:
            sums.write(f"{checksum(artifact)}  {artifact.relative_to(DEST).as_posix()}\n")
    print(f"Verified {path} ({path.stat().st_size:,} bytes)")


if __name__ == "__main__":
    main()
