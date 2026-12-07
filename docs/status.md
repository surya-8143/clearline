# Implementation status

This is the first runnable implementation milestone. The services use Spring Boot, PostgreSQL 18, Flyway and Apache Kafka. The Windows launcher uses local processes so project dependencies, state and logs reside under the checkout without a Docker image store.

## Implemented

- Separate bank processes, database owners and bank journals. Seeding has an offsetting mint posting. A deferred database constraint checks each entry at commit.
- Signed public create and status endpoints, idempotency conflicts, retry scheduling, expiring work leases, fenced resolution, compensating reversals and persisted payment histories.
- An asynchronous outbox publisher and a consumer with a uniqueness constraint on processed events.
- On-demand, per-payment reconciliation across both bank APIs and an independent SQL check of balances against postings.
- A repeatable demo for completed, declined and reversed transfers, and OpenAPI contracts for the switch and bank HTTP endpoints.
- A local recovery check that injects lost replies, restarts the switch after a bank commit, tests late delivery after fencing, and sends 1,000 duplicate requests.
- Sixteen transition-table cases plus a model test over 1,000 seeded sequences of delivery and acknowledgement failures.

## Verification on 7 December 2026

The Windows x64 run used Temurin 25.0.5.1, Spring Boot 4.2.0, PostgreSQL 18.7 and Kafka 4.4.0. Maven reported 17 passing tests. The 1,000 seeded model sequences ran in memory as part of those tests.

| Live check | Observed result |
| --- | --- |
| Completed payment, insufficient funds, missing recipient | The switch reported completion, decline and reversal respectively. Each history matched the Kafka notifications and both banks' journals. |
| Switch killed after the payer bank committed the debit | The restarted switch recovered the payment from PostgreSQL and completed it with one debit and one credit. |
| Three credit acknowledgements lost | The bank returned its committed credit during resolution. The payment completed. |
| Three credit requests lost before reaching the bank | Resolution recorded a void marker. The switch reversed the debit, and the bank refused a late credit. |
| 1,000 duplicate submissions with up to 24 in flight | All returned one payment ID. The final test account balances were 9,700 and 800 cents, as expected. |
| Independent SQL audit of both bank databases | Zero unbalanced journal entries, zero discrepancies between postings and stored balances, and zero pending bank attempts. |

The full-stack randomized campaign, 1,000 simultaneous requests, and throughput measurements remain separate roadmap checks.

## Remaining portfolio milestones

The roadmap still calls for remaining API and event contracts, Compose and Testcontainers coverage, daily settlement files and batch reconciliation, audited operator tools, OIDC roles, key rotation and rate limits, observability dashboards, the full randomized fault campaign, load benchmarks, CI release gates, and documentation of measured results. Manual-review payments are currently parked for inspection. Phase 11 extensions are outside this milestone.

The simulator uses fictional balances, a single USD currency, local credentials, internal service tokens and a single broker. The current worker processes one step at a time. Public throughput, resilience and coverage targets require measured runs before they can be claimed.
