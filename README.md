# Clearline

A Java 25 payments simulator that moves fictional USD balances between two independent bank databases. The Windows demo submits signed HTTP requests, checks both bank ledgers, and waits for a Kafka consumer to see the complete payment history.

## Run on Windows x64

Open PowerShell in `D:\JAVA\clearline`. Python 3.11.4 or newer, Windows tar and curl, and internet for the initial downloads are required. The setup downloads a portable Java 25 JDK, Maven, PostgreSQL and Kafka. The first build may take several minutes.

```powershell
.\Start-Clearline.ps1
```

The demo seeds two new accounts and exercises three transfers. A successful payment moves 1,250 cents. An unfunded debit is declined. A credit sent to a missing account causes the debit to be reversed. Each request is replayed using its original idempotency key, then retried with a conflicting amount. The demo compares the switch, both banks and the notifier and ends with a direct SQL audit. It exits with a failure code if a check fails and stops the processes it started.

```powershell
.\Start-Clearline.ps1 -Mode serve
```

Serve mode leaves the stack running until Ctrl+C. The switch listens at `http://127.0.0.1:18080`. Bank Alpha, bank Beta, recon and notifier use ports 18081–18084 respectively. PostgreSQL uses 15432 and Kafka uses 19092–19093. The launcher refuses to start if these ports are occupied.

All downloads, database files, Kafka logs, local demo credentials and process logs go into the ignored `.local\` directory beneath this checkout. Each Maven module writes its build products to its own `target\` directory. Repeated runs preserve the database and seed fresh accounts. The Java services and infrastructure bind to loopback.

## Architecture

| Module | Responsibility |
| --- | --- |
| `bank` | One Spring Boot application runs twice. Each bank owns a separate PostgreSQL database. A bank commits the account balances, immutable double-entry journal and idempotent transfer outcome together. |
| `switch` | Authenticates requests, deduplicates by client and key, leases due work from PostgreSQL and calls banks over HTTP. Each status change appends a history row that also serves as a transactional outbox. |
| `notifier` | Consumes Kafka events and stores notifications with a unique event ID and payment sequence. |
| `recon` | Checks one terminal payment against the entries reported by both banks, including the account and amount. Stores the reconciliation result in its own database. |
| `common` | Shared HTTP service-token authentication and internal HTTP client configuration. |
| `local-infra` | Resolves the broker and portable database for the local Windows launcher. |

There is one supported public client, `demo-psp`. Create a payment with `POST /v1/payments` and read it with `GET /v1/payments/{id}`. The signing example in `scripts/local.py` uses the method, request target, ISO timestamp and SHA-256 body hash. Reusing a key with different bytes returns HTTP 422. A duplicate client reference with a new key returns HTTP 409. The banks, reconciliation and notifier require a generated service token.

The [switch API](docs/api/openapi-switch.json) and [bank API](docs/api/openapi-bank.json) are OpenAPI 3.1 documents covering the implemented payment and ledger endpoints.

If an HTTP reply is lost, the switch retries the same bank operation. After repeated failures it asks the bank for a fenced outcome. The bank either reports the committed result or records a permanent void marker that prevents late execution. A credit of unknown outcome cannot trigger a refund. Unresolved outcomes reach manual review at the deadline. A reversal remains pending until the bank confirms it. Expired worker leases allow recovery after a switch restart.

## Verification

```powershell
.\mvnw.ps1 -B -ntp verify
python .\scripts\local.py demo
```

The second command requires the local dependencies prepared by the start script. The unit tests exercise the saga transition table. The demo checks actual HTTP requests, balances, replay, payload conflicts, journal conservation, reconciliation and Kafka delivery. Progress and the remaining work are recorded in [the implementation status](docs/status.md).

To exercise process recovery and concurrent retries against the real services, run:

```powershell
.\Start-Clearline.ps1 -Mode check
```

This mode runs loopback-only test proxies in front of the banks. It kills its own switch process after the payer bank commits a debit, restarts the switch against the original database, and checks that recovery produces a single debit and credit. It also tests a lost credit acknowledgement, a missing credit followed by a late delivery, and 1,000 duplicate submissions with up to 24 requests in flight. Each scenario checks the switch history, notifier and both banks. The final SQL audit verifies account balances against the append-only journal.
