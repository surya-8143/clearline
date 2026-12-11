"""Create private, checkout-local Compose settings. Reuse the same file on restarts."""
import secrets
from pathlib import Path

root=Path(__file__).resolve().parents[1]
folder=root/".local/compose"
folder.mkdir(exist_ok=True,parents=True)
path=folder/".env"
if not path.exists():
    keys=["PGPASSWORD","SERVICE_TOKEN","CLIENT_SECRET","ADMIN_JWT_KEY",
          "ALPHA_PASSWORD","BETA_PASSWORD","SWITCH_PASSWORD","RECON_PASSWORD","NOTIFIER_PASSWORD"]
    with path.open("x") as out:
        for key in keys: out.write(f"{key}={secrets.token_hex(32)}\n")
print(path)
