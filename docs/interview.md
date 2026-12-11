# Portfolio notes

Use these statements only to describe work you can explain and reproduce. The implementation was developed with Codex assistance. The recorded numbers apply to this local simulator.

- Implemented signed, idempotent payments across two independent bank ledgers. A barrier test released 1,000 submissions against one key and produced one payment ID.
- Implemented bank-side fencing and explicit reversals. A direct cross-database audit matched 1,541 payments and 6,453 notifications after a release fault campaign.
- Built daily settlement, protected operator retries and event replay. The campaign returned zero settlement breaks and opposite net bank positions.
- Measured 2,400 completed transfers over five minutes at eight per second, with p95 of 198 ms and p99 of 250 ms. All 20 PIT mutations of the switch saga were killed.

[Release verification](status.md) · [Benchmark evidence](benchmarks/summary.md)

## Two-minute walkthrough

Start with the two demo balances and the signed request. Explain what the payer bank can know after its transaction commits and what the switch can know when a response disappears. Draw the two possible outcomes of resolving the credit. Show the separate reversal posting and the void marker that stops late delivery. Open the release audit, point out the concurrent replay result and the balanced positions, then show the five-minute run and its dropped-arrival gate. Close with the operating assumptions of a local single-host simulator.

## Interview prompts

| Question | Answer to demonstrate |
| --- | --- |
| Why two banks? | Each bank can independently report a committed monetary outcome. |
| Why a saga? | The participants expose independent HTTP operations and use separate databases. |
| What defines a request replay? | The same client, key and signed request bytes. |
| What if the request changes? | The stored hash detects the conflict and the public API returns 422. |
| Why use cents? | Integer units preserve exact arithmetic throughout transfer and reconciliation. |
| What protects balances? | The bank commits both postings, account updates and the attempt outcome together. |
| How is a late delivery fenced? | A bank can reserve a leg with a void marker before a delayed request acts. |
| When is a reversal justified? | The payer debit is confirmed and the payee credit is known to have failed or been fenced. |
| What if the reversal response disappears? | The switch retries the same reversal identity until the bank confirms it. |
| What if a worker dies? | Another worker can claim the expired lease and consult the bank under the original identity. |
| Why use a transactional outbox? | The payment and its event become durable in the same database transaction. |
| What if Kafka acknowledges twice? | Event identity and payment sequence protect the notifier projection. |
| What happens during a broker outage? | The payment can progress while unpublished events accumulate for later delivery. |
| How are bad events handled? | The notifier stores their broker coordinates and supports audited replay of a corrected event. |
| How is settlement checked? | Compare the switch export with the banks' UTC-dated clearing entries and compute net positions. |
| What can an operator do? | An OPS token can retry an eligible payment with a reason. AUDITOR permits reads. |
| How did you test concurrent acceptance? | Release 1,000 virtual threads against one key and independently check the resulting postings. |
| Why inspect both p99 and dropped arrivals? | p99 covers submitted requests. Dropped starts can conceal load that never reached the switch. |
| Did sharding help? | At the measured rate, median p99 moved from 171 to 165 ms. This small sample does not establish a capacity increase. |
| What are the deployment limits? | One local broker and PostgreSQL instance, fictional USD balances and a single demo client. |
