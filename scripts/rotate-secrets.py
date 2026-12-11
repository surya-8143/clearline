"""Rotate application keys in the default local profile after stopping the local stack."""
from pathlib import Path
import json
import os
import secrets
import socket
import local

for port in local.PORT.values():
    with socket.socket() as probe:
        probe.setsockopt(socket.SOL_SOCKET,socket.SO_EXCLUSIVEADDRUSE,1)
        probe.bind(("127.0.0.1",port))
path=local.DATA/"credentials.json"
record=json.loads(path.read_text())
for key in ("CLIENT_SECRET","ADMIN_JWT_KEY","SERVICE_TOKEN"): record[key]=secrets.token_hex(32)
temporary=path.with_name("rotate-"+secrets.token_hex(8)+".tmp")
with temporary.open("x") as stream:
    json.dump(record,stream)
    stream.flush()
    os.fsync(stream.fileno())
temporary.replace(path)
print("Rotated the client, operator and internal service keys.")
