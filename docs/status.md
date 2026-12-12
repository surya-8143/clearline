# Clearline 1.0.0 local verification

This release runs two simulated banks, a payment switch, a Kafka notifier and reconciliation on the Windows host. It includes deterministic fault injection, an operator CLI, dated settlement reports, dashboards, a portable binary distribution and container packaging.

| Check | Observed result |
| --- | --- |
| Authorization | 90 checks passed across 34 documented service routes and the health and metrics endpoints on five processes. [Route-by-route results](evidence/access.json) |
| Packaging | The extracted Windows release completed all three demo transfers and shut down successfully. Both Compose configurations validated and the Testcontainers suite compiled. Running that suite requires a Docker engine. |
| Unit build | 25 tests passed, including a state-machine model over 1,000 seeded sequences and seven settlement matcher cases. The local Maven build also passed Spotless. |
| Mutation testing | PIT killed 20 of 20 mutations in the switch saga. The mutation report covered 18 of 19 lines in the mutated class. |
| Coverage and replay | The instrumented campaign exercised 483 of 519 application lines (93.1%), 60 of 62 domain lines (96.8%) and 74 of 79 domain branches (93.7%). It quarantined an invalid Kafka event, replayed a corrected event twice, and audited 1,544 payments and 6,465 notifications. [Coverage](evidence/coverage.json) · [Instrumented campaign](evidence/instrumented-campaign.json) |
| Concurrent idempotency | 1,000 virtual threads released together using one key and one payload returned one payment ID. The separate mixed-key storm submitted another 1,000 requests. |
| Fault recovery | The test killed the switch after a bank commit, dropped requests and replies, restarted PostgreSQL, stopped Kafka, and resumed 20 payments from manual review after a bank outage. |
| Randomized transfers | 1,000 seeded end-to-end transfers exercised funded and missing-recipient paths, with selected replays. They ran alongside 20-payment scenario batches. These batches share the injected disruption within each scenario. |
| Ledger and event audit | The December 11 run checked 1,541 payments and 6,453 notifications across independent databases. Neither bank had an unbalanced entry, balance drift or pending attempt at the end. |
| Settlement | Zero breaks on repeated daily reconciliation. The banks' net positions were +527,263 and −527,263 USD cents. |
| Sustained throughput | A five-minute k6 run completed all 2,400 scheduled payments at eight per second, p95 198 ms and p99 250 ms. The independent audit passed after warm-up and measurement. |
| Observability | All five Prometheus scrape targets were healthy, all four Grafana dashboards loaded and one payment trace included the switch, both banks, notifier and reconciliation. The four alert rules passed their promtool fixtures. |
| Security scans | Initial scanning found three high-severity results in compression libraries. The release pins lz4-java 1.11.4 and snappy-java 1.1.10.9. The aggregate Java SBOM scan and OS-package scans of four Linux image archives each reported zero high or critical findings with the cached vulnerability database. |

[Campaign and rate sweep](evidence/qualification.json) · [Telemetry evidence](evidence/telemetry.json) · [Trivy scan scope and dates](evidence/security-scan.json) · [Benchmark report](benchmarks/summary.md) · [Recorded walkthrough](demo.mp4)

## Scope of the evidence

The recovery tests accelerate the default fifteen-minute review deadline to six seconds. The workload uses a shared Windows host and a single broker. Tests against this topology do not establish a multi-node availability or real-money security guarantee. The nightly workflow reruns the campaign when installed in a GitHub repository.

## Docker and hosted verification after 1.0.0

The Linux runner passed the real PostgreSQL Testcontainers test, built and started the five Compose services, and ran the payment smoke test. CodeQL completed on the same commit. The Windows runner passed the qualification and authorization campaigns. [Linux and CodeQL run](https://github.com/surya-8143/clearline/actions/runs/48788794436) · [Windows qualification run](https://github.com/surya-8143/clearline/actions/runs/48788796854)

The local Docker fault test submitted 120 transfers across a broker outage and a forced switch restart. Each transfer reached completion with a distinct ID, and both final account balances matched. The independent audit of the retained Docker databases covered 241 payments and 964 notifications.

The v1.0.0 release scan stopped on four high-severity findings in the Linux runtime. Version 1.0.1 switches the images to an Ubuntu Noble Java 25 runtime and installs current distribution patches during the build. The release workflow scans the service images and the bundled Java dependency inventory before publishing checksummed downloads. [Original scan](https://github.com/surya-8143/clearline/actions/runs/48789090756) · [Tagged release runs](https://github.com/surya-8143/clearline/actions/workflows/release.yml) · [Downloads](https://github.com/surya-8143/clearline/releases)

## Published v1.0.1

The tagged commit passed the Linux Testcontainers, Docker recovery, mutation, secret-scanning and CodeQL checks. Trivy reported zero high or critical findings in the four service images. The Windows qualification independently audited 1,544 payments and 6,465 notifications, passed 90 authorization checks, and covered 480 of 519 application lines. [Linux verification and CodeQL](https://github.com/surya-8143/clearline/actions/runs/48948166755) · [Windows qualification](https://github.com/surya-8143/clearline/actions/runs/48948198860)

The release job exercised the offline ZIP from a clean Windows directory, checked all six payloads, scanned the Java SBOM and pushed the four images. The public release contains the Windows ZIP, four Linux image archives, the SBOM and a SHA-256 manifest. [Tagged workflow](https://github.com/surya-8143/clearline/actions/runs/48948710958) · [v1.0.1 downloads and notes](https://github.com/surya-8143/clearline/releases/tag/v1.0.1)
