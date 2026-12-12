# Clearline

[![Build and CodeQL](https://github.com/surya-8143/clearline/actions/workflows/verify.yml/badge.svg?branch=main)](https://github.com/surya-8143/clearline/actions/workflows/verify.yml) [![Windows qualification](https://github.com/surya-8143/clearline/actions/workflows/nightly.yml/badge.svg?branch=main)](https://github.com/surya-8143/clearline/actions/workflows/nightly.yml) [![Tagged release](https://github.com/surya-8143/clearline/actions/workflows/release.yml/badge.svg)](https://github.com/surya-8143/clearline/actions/workflows/release.yml)

Clearline is a Java 25 simulator for payments between two banks. Send a signed payment request and follow the debit, credit, notification and settlement across five services. A missing recipient causes a compensating journal entry. A lost bank reply exercises recovery without moving the same money twice.

[Watch the 65-second walkthrough](docs/demo.mp4) to follow three observed payment histories and the final ledger check.

[Release downloads](https://github.com/surya-8143/clearline/releases) · [Hosted build and CodeQL](https://github.com/surya-8143/clearline/actions/workflows/verify.yml) · [Windows qualification](https://github.com/surya-8143/clearline/actions/workflows/nightly.yml) · [Project site](https://surya-8143.github.io/clearline/)

## Run the Windows release

Extract the Windows x64 ZIP into a folder on D:. Open PowerShell in that folder and run the following command. The release includes Java, PostgreSQL, Kafka and the built services. Windows tar and Python 3.11.4 or newer are required. The default demo runs offline, verifies three payments and stops its processes.

```powershell
.\Run-Clearline.ps1
```

From the source checkout, use `.\Start-Clearline.ps1` for the first build. This downloads the toolchain and Maven dependencies under the checkout. Subsequent runs can use the binary launcher. Both paths keep local state under `.local\`. The native stack runs on the existing Windows machine without a cloud account, real bank credentials or a paid software subscription.

| Launcher mode | What it does |
| --- | --- |
| `demo` | Checks a completed transfer, a decline, a reversal, replay protection, both bank balances and Kafka notifications. |
| `serve` | Starts the APIs and leaves them available until Ctrl+C. |
| `check` | Exercises recovery after a process crash, lost acknowledgements and late credit delivery. |
| `access` | Tests the documented API routes with anonymous, service and operator identities and checks the five health and metrics endpoints. |
| `qualify` | Runs the fault campaign, concurrent submissions, seeded payments, daily settlement and a cross-database audit. |
| `benchmark` | Runs k6 with a warm-up, a five-minute baseline and five tuning changes against a control. |
| `observe` / `observe-check` | Starts Grafana, Prometheus and Jaeger. The check also exercises a payment and verifies telemetry. |

For the optional monitoring and benchmark modes, run `.\scripts\monitoring-tools.ps1` once. Select a mode with `.\Run-Clearline.ps1 -Mode serve`. Use different `CLEARLINE_DATA_FOLDER`, `CLEARLINE_LOG_FOLDER` and `CLEARLINE_PORT_OFFSET` values to isolate independent runs. Monitoring reserves additional fixed loopback ports.

## Try the operator interface

With the stack in serve mode, run these commands in a second PowerShell window. The first command calculates today's UTC settlement. The others read the stored positions and parked payments. Local operator credentials are generated at first start.

```powershell
python scripts/ops.py --role OPS settle
python scripts/ops.py positions
python scripts/ops.py parked
```

The default loopback ports are 18080 for the switch, 18081 and 18082 for the banks, 18083 for reconciliation, and 18084 for notifications. Database and broker ports are 15432 and 19092. Logs, credentials and persistent state stay under `.local\`. Each demo seeds fresh accounts. Stop a serving stack with Ctrl+C before starting another on the same ports.

## Evidence and design

The release campaign independently checked 1,541 payments and 6,453 Kafka notifications against the bank journals. Daily settlement reported zero breaks. The five-minute baseline completed 2,400 scheduled payments at eight per second with a p99 of 250 ms. [Qualification evidence](docs/evidence/qualification.json) · [Performance report](docs/benchmarks/summary.md) · [Release verification](docs/status.md)

- [Architecture and transaction decisions](docs/architecture.md)
- [Public payments API](docs/api/openapi-switch.json), [bank API](docs/api/openapi-bank.json), [operator and internal APIs](docs/api/openapi-operations.json), [Kafka event schema](docs/api/payment-event.schema.json)
- [Security and credentials](docs/security.md), [operating procedures](docs/runbooks/operations.md), [service objectives](docs/runbooks/slo.md)
- [Costs and free local options](docs/costs.md), [FAQ](docs/FAQ.md)
- [Case study on lost bank replies](docs/case-study.md), [interview notes and measured results](docs/interview.md)

The release uses fictional USD balances, one demo payment client, two banks and a single broker. Each service owns its database on the same local PostgreSQL instance. Linux users with Java 25, Maven, Python 3 and Docker Compose can run `bash demo.sh` to exercise the stack through a switch crash and broker outage and audit its ledgers.

For a tagged Linux release, download the four image archives and the checksum manifest. Verify each archive against its entry in `SHA256SUMS.txt`, then run `docker load -i <archive>` for each one. From a checkout of the same tag, run `python scripts/compose-env.py`, then `docker compose --env-file .local/compose/.env -f deploy/compose.yml up -d --no-build`. PostgreSQL and Kafka images are pulled on first use. Run `python scripts/compose-smoke.py` to exercise a transfer and confirm its notification.
