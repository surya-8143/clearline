# Operating Clearline

| Alert | What to inspect | Recovery and verification |
| --- | --- | --- |
| OutboxDelayed | Kafka readiness and the oldest unpublished payment event | Restore the broker, watch the backlog return to zero and compare the notifier timeline to the switch history. |
| PaymentStuck | Bank readiness, retry schedule and payment timeline | Restore the bank. For a parked payment, issue an audited retry with an OPS token. Check the final bank legs before closing the incident. |
| IncidentNeedsOperator | Manual-review queue, open reconciliation breaks and dead letters | Inspect the payment's journal entries and event sequence. Replay a corrected event only after validating its ID and sequence. Rerun daily settlement for the affected UTC date. |
| PaymentLatency | Completion histogram, Hikari pool waiters, HTTP latencies and backlog | Reduce offered load, isolate the slow bank or database, and rerun the same arrival-rate test before changing settings. |

The target is 99% of payments terminal within five seconds with healthy banks. Track the durable completion outcome separately from HTTP acceptance. An elevated technical failure rate or growing outstanding work can invalidate an otherwise fast HTTP benchmark.

Run daily settlement with `POST /admin/v1/recon/run?date=YYYY-MM-DD`. Query `GET /admin/v1/recon/breaks?date=YYYY-MM-DD` and `GET /admin/v1/recon/positions?date=YYYY-MM-DD`. The repair flag defaults to false on a manual run. For eligible missing legs the service checks the unfenced bank attempt and reuses the original transaction reference. A later comparison confirms the repair. Each run writes the report in the configured report directory.
