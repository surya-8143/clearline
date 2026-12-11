"""Use the authenticated operator APIs of a running local Clearline instance."""
import argparse
from datetime import date, datetime, timezone
import json
from pathlib import Path
import uuid
import urllib.error
import urllib.request
from urllib.parse import urlencode
import local


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--role", choices=["OPS", "AUDITOR"], default="AUDITOR")
    actions = parser.add_subparsers(dest="action", required=True)
    actions.add_parser("parked")
    actions.add_parser("audit")
    actions.add_parser("dead-letters")
    retry = actions.add_parser("retry")
    retry.add_argument("id", type=uuid.UUID)
    retry.add_argument("reason")
    replay = actions.add_parser("replay")
    replay.add_argument("id", type=uuid.UUID)
    replay.add_argument("event", type=Path)
    for name in ("settle", "positions", "breaks"):
        sub = actions.add_parser(name)
        sub.add_argument("--date", type=date.fromisoformat, default=datetime.now(timezone.utc).date())
        if name == "settle":
            sub.add_argument("--repair", action="store_true")
    args = parser.parse_args()
    path = "/admin/v1/"
    service = "switch"
    data = None
    if args.action in ("parked", "audit", "retry"):
        path += {"parked": "payments", "audit": "audit", "retry": f"payments/{getattr(args,'id','')}/retry-now"}[args.action]
        if args.action == "retry":
            data = json.dumps({"reason": args.reason}).encode()
    elif args.action in ("dead-letters", "replay"):
        service = "notifier"
        path += "dead-letters"
        if args.action == "replay":
            path += f"/{args.id}/replay"
            data = args.event.read_bytes()
    else:
        service = "recon"
        params = {"date": args.date.isoformat()}
        endpoint = args.action
        if args.action == "settle":
            endpoint = "run"
            params["repair"] = str(args.repair).lower()
            data = b"{}"
        path += "recon/" + endpoint + "?" + urlencode(params)
    credentials = json.loads((local.DATA / "credentials.json").read_text())
    local.ENV["ADMIN_JWT_KEY"] = credentials["ADMIN_JWT_KEY"]
    req = urllib.request.Request(local.url(service) + path, data=data, headers={
        "Authorization": "Bearer " + local.operator_token(args.role), "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=120) as response:
            result = response.read()
            print(json.dumps(json.loads(result), indent=2) if result else f"HTTP {response.status}")
    except urllib.error.HTTPError as exc:
        parser.exit(1, f"HTTP {exc.code} {exc.reason}\n")


if __name__ == "__main__":
    main()
