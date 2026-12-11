# Payment service objectives

With healthy banks, the objective is for 99% of accepted payments to reach a terminal status within five seconds. The five-minute k6 baseline uses scheduled arrivals and signed, synchronous-wait requests. Its gates also require at least 99% completed responses and zero dropped arrivals. A run that misses a scheduled arrival counts as a failed baseline even when every submitted transfer succeeds.

During an outage the recovery objective is a terminal status or manual review within fifteen minutes. Debit and credit resolution consult the persisted deadline. A reversal awaiting bank confirmation remains pending until the bank can confirm it. Operators should investigate this case using the payment timeline, the original attempt and both journals.

The qualification profile accelerates the deadline to six seconds. This exercises the review and recovery paths. Measure wall-clock outage duration separately before making an availability commitment.

| Alert | First check | Operating procedure |
| --- | --- | --- |
| PaymentStuck | Oldest unsettled payment and last bank outcome | [Investigate a stuck payment](operations.md) |
| OutboxDelayed | Oldest event without a publication acknowledgement | [Restore event delivery](operations.md) |
| IncidentNeedsOperator | Review queue, daily breaks and dead letters | [Investigate and reconcile](operations.md) |
| PaymentLatency | Completion histogram and request arrival rate | [Isolate the slow participant](operations.md) |
