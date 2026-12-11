# How a Clearline payment moves

A client signs a request for an amount in USD cents. The switch commits the request before contacting either bank. The client can disconnect and retrieve the same payment later. An accepted request can still be declined or reversed.

```mermaid
flowchart LR
  Client -->|Signed HTTP| Switch
  Switch -->|Debit or reverse| Alpha
  Switch -->|Credit| Beta
  Switch -->|Committed status events| Kafka
  Kafka --> Notifier
  Recon -->|Switch statement| Switch
  Recon -->|Bank statements| Alpha
  Recon --> Beta
```

| Architectural decision | Implementation and consequence |
| --- | --- |
| 1. Give each participant its own data | Two bank processes run the same JAR with separate database owners. Switch, notifier and reconciliation also have independent databases. The local demo shares one PostgreSQL server, so a server outage affects all five. |
| 2. Use integer minor units | Amounts stay in cents from the signed request to the journal. Daily net positions use arbitrary-precision integers. The API accepts USD. |
| 3. Treat request identity as durable | The switch stores the client, key, client reference and hash of the exact body. A unique constraint arbitrates simultaneous creates. A replay can show a newer status while retaining the original payment ID. |
| 4. Keep the posting atomic | A bank commits the attempt outcome, two opposite journal postings and both balances together. A deferred constraint rejects an incomplete entry. Append-only triggers protect the committed history. |
| 5. Separate commitment from acknowledgement | On repeated uncertain replies the switch asks the bank to resolve the original leg. If it never committed, the bank records a fence that a late delivery must respect. |
| 6. Recover using a lease | Workers claim due rows in bounded batches with SKIP LOCKED. The lease value guards the subsequent update. Retrying a bank operation after a switch crash uses the same payment and leg. |
| 7. Record compensation explicitly | A reversal is a new journal entry. The original debit remains available for audit. An unknown credit outcome goes through resolution before a refund is possible. |
| 8. Commit the event with the transition | Each history row is the outbox record. The relay waits for Kafka acknowledgement and then marks publication. A crash between the two can publish twice. The notifier tracks sequence and event identity. |
| 9. Compare independent statements | Reconciliation reads the switch and both banks through HTTP. It differentiates missing, unexpected, orphaned, amount/account, timing and stuck cases. The qualification auditor independently reads the databases over JDBC. |
| 10. Persist the trace context | The accepted payment stores trace context for later worker, outbox, notification and reconciliation spans. Payment IDs belong in traces. Metrics use bounded labels. |

## Three outcomes to follow in the demo

| Customer-visible outcome | Switch path after receipt | What the bank journals contain |
| --- | --- | --- |
| Completed | Debit pending, credit pending, completed | One payer debit and one payee credit |
| Failed for insufficient funds | Debit pending, declined | No payment posting |
| Reversed for a missing recipient | Debit pending, credit pending, reversal pending, reversed | One payer debit and its opposite reversal |

The native runner binds the services to loopback. Role-scoped operator requests access separate endpoints. A deployment across machines would require transport encryption, independent failure domains, managed keys, tested backups, capacity planning and independent security review.
