# Questions about the simulator

**Why simulate banks?** Real transfers involve contracts, credentials, certification and real-money risk. Simulated participants let the tests deliberately lose replies and stop processes while the engineer can inspect every journal.

**Why use a saga?** The banks expose independent HTTP operations and commit in their own databases. A saga records what is known and can retry or compensate one leg at a time.

**What if credit succeeds but its response is lost?** Resolution asks the bank for the outcome of that specific transaction and leg. A confirmed credit completes the payment. A recorded fence prevents a late credit from succeeding after a refund.

**Can the same message appear twice?** Yes. A relay can stop between broker acknowledgement and marking its outbox row. The notifier's event identity and monotonic sequence protect its projection when a message is delivered again.

**What if an operator retries a completed payment?** The switch returns a conflict. For manual review it retrieves the previous uncertain state, resumes the corresponding bank resolution and records the actor and reason.

**Does the benchmark establish maximum throughput?** Each reported result applies to its offered rate, hardware, durations and acceptance gates. The short sweep, sustained run and tuning comparisons answer different questions.

**What changes for a production payment rail?** At minimum, independent key custody, participant onboarding, multiple failure domains, disaster recovery, audited operating procedures, fraud controls and external certification. The demonstration operates on fictional USD balances.
