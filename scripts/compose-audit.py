"""Run the independent release auditors against the private Compose PostgreSQL network."""
import os
from pathlib import Path
import shutil
import subprocess
import time
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
FOLDER = ROOT / ".local/compose"
COMPOSE = ["docker","compose","--env-file",str(FOLDER/".env"),"-f",str(ROOT/"deploy/compose.yml")]


def main():
    settings = dict(line.split("=",1) for line in (FOLDER/".env").read_text().splitlines())
    folder = FOLDER/"audit"
    folder.mkdir(exist_ok=True)
    service = subprocess.check_output(COMPOSE+["ps","-q","alpha"],text=True).strip()
    database = subprocess.check_output(COMPOSE+["ps","-q","postgres"],text=True).strip()
    if not service or not database: raise RuntimeError("Start the Compose stack before auditing")
    image = subprocess.check_output(["docker","inspect","--format","{{.Image}}",service],text=True).strip()
    import xml.etree.ElementTree as ET
    version = ET.parse(ROOT/"pom.xml").findtext("{http://maven.apache.org/POM/4.0.0}version")
    with ZipFile(ROOT/"bank/target"/f"bank-{version}.jar") as jar:
        driver, = [name for name in jar.namelist() if name.startswith("BOOT-INF/lib/postgresql-") and name.endswith(".jar")]
        (folder/"postgresql.jar").write_bytes(jar.read(driver))
    javac = next((ROOT/".local/tools").glob("jdk-*/bin/javac.exe"),None) if os.name=="nt" else None
    javac = javac or shutil.which("javac")
    if not javac: raise RuntimeError("Java 25 javac is required")
    subprocess.run([javac,"--release","25","-d",folder,ROOT/"scripts/DatabaseSetup.java",ROOT/"scripts/FullAudit.java"],check=True)
    command = ["docker","run","--rm","--network","container:"+database,"--mount",f"type=bind,src={folder},dst=/audit,readonly",
               "-e","PGPASSWORD","-e","PGPORT=5432","--entrypoint","java",image,"-Duser.timezone=UTC","-cp","/audit:/audit/postgresql.jar"]
    env = {**os.environ,"PGPASSWORD":settings["PGPASSWORD"]}
    subprocess.run(command+["DatabaseSetup","audit"],env=env,check=True)
    end = time.monotonic()+120
    while True:
        res = subprocess.run(command+["FullAudit"],env=env,capture_output=True,text=True)
        if not res.returncode:
            print(res.stdout.strip()); return
        if time.monotonic()>=end: raise RuntimeError(res.stderr)
        time.sleep(2)


if __name__=="__main__":
    main()
