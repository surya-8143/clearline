"""Validate local references and path parameters in the published API documents."""
import json
import re
from pathlib import Path
from urllib.parse import unquote

root = Path(__file__).resolve().parents[1]
folder = root / "docs/api"


def references(value, file):
    if isinstance(value, list):
        for item in value:
            references(item, file)
    if isinstance(value, dict):
        for key, item in value.items():
            if key == "$ref":
                name, _, pointer = item.partition("#")
                target = file.parent / name if name else file
                doc = json.loads(target.read_text(encoding="utf-8"))
                for field in pointer.lstrip("/").split("/") if pointer else ():
                    doc = doc[field.replace("~1", "/").replace("~0", "~")]
            else:
                references(item, file)


for file in folder.glob("*.json"):
    doc = json.loads(file.read_text(encoding="utf-8"))
    references(doc, file)
    for path, methods in doc.get("paths", {}).items():
        for method, operation in methods.items():
            if method == "parameters": continue
            params = methods.get("parameters", []) + operation.get("parameters", [])
            params = [doc["components"]["parameters"][x["$ref"].split("/")[-1]] if "$ref" in x else x for x in params]
            actual = {x["name"] for x in params if x.get("in") == "path" and x.get("required")}
            if actual != set(re.findall(r"{(\w+)}", path)):
                raise ValueError(f"{file.name} {method} {path} has incorrect path parameters")

for file in [root / "README.md", *(root / "docs").rglob("*.md")]:
    for dest in re.findall(r"\[[^\]]*\]\(([^() ]+)\)", file.read_text(encoding="utf-8")):
        if dest.startswith(("#", "http://", "https://")): continue
        target = file.parent / unquote(dest.split("#")[0])
        if not target.is_file(): raise FileNotFoundError(f"{file.relative_to(root)} links to {dest}")
print("API references, path parameters and documentation links passed.")
