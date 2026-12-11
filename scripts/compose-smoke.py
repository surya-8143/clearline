import uuid
import local
from pathlib import Path
settings=dict(line.split("=",1) for line in (local.ROOT/".local/compose/.env").read_text().splitlines())
local.ENV.update(settings)
a=local.request("alpha","/internal/v1/accounts",{"amountMinor":100})["id"]
b=local.request("beta","/internal/v1/accounts",{"amountMinor":10})["id"]
p=local.request("switch","/v1/payments",{"clientReference":str(uuid.uuid4()),"payer":{"bank":"ALPHA","accountId":a},
  "payee":{"bank":"BETA","accountId":b},"amountMinor":25,"currency":"USD"},str(uuid.uuid4()),True)
local.wait(lambda: local.request("switch","/v1/payments/"+p["paymentId"],signed=True)["status"]=="COMPLETED",60,"payment")
local.require(local.request("recon","/admin/v1/recon/payments/"+p["paymentId"],{})["outcome"]=="MATCH","Reconciliation mismatch")
local.wait(lambda: len(local.request("notifier","/internal/v1/notifications/"+p["paymentId"]))==4,60,"notifications")
