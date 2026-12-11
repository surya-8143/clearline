# Authentication and access

| Surface | Required credential | Authority |
| --- | --- | --- |
| Health | Loopback access | Read readiness |
| Public payments | HMAC for demo-psp, fresh timestamp and exact body hash | Create or read a payment for the client |
| Bank and service APIs, Prometheus scrape | Generated internal service token | Simulator operations inside the local stack |
| Operator GET routes | Signed access token with OPS or AUDITOR | Read audits, breaks, positions and parked payments |
| Operator POST routes | Signed access token with OPS | Reconcile, retry a nonterminal payment, or replay a corrected event |

The public API accepts up to 65,536 body bytes, defaults to 250 authenticated requests per second for the single demo client and caps a payment at one billion minor units. HMAC verification compares bytes in constant time. A client retries with the same key and body. Reusing the key with a changed body returns 422. The database enforces separate identities for all five application databases.

The Windows launcher creates local secrets in its ignored data directory. The operator token issued by the demo expires in five minutes. Its issuer is `clearline-local` and audience is `clearline-admin`. For an external OIDC provider set `ADMIN_ISSUER` and `ADMIN_JWKS_URI` to its issuer and trusted JWKS endpoint, configure a `roles` string-array claim, and issue access tokens for the same audience. The default local demo uses the locally signed JWT option in the plan.

Stop the local stack, run `python scripts/rotate-secrets.py`, then start it again to rotate the client, operator and service keys. Existing database passwords and balances are preserved. Protect the checkout's data directory with the operating system account permissions.

Manual review resumes only at the previously recorded debit or credit resolution state. Operators cannot mark a payment completed. The mutation and its audit record commit together. Daily settlement records its actor, and dead-letter replay records its operator. Simulated accounts contain invented values only.

## OWASP API Security Top 10 (2023) in this simulator

| Risk | Control or remaining boundary |
| --- | --- |
| Broken object-level authorization | One configured payment client owns the public payment namespace. Additional clients would require ownership checks on reads. Internal journal routes require a service credential. |
| Broken authentication | Public requests carry a timestamp and HMAC. Operator tokens require the expected issuer, audience and expiry. |
| Broken object property-level authorization | Request DTOs limit accepted fields. Clients cannot assign payment status, postings or balances through the public API. |
| Unrestricted resource consumption | The public API limits body size, amount and request rate. Worker batches and synchronous waits are bounded. |
| Broken function-level authorization | The service and operator credentials have distinct routes. Read-only operators cannot invoke write actions. |
| Unrestricted access to sensitive business flows | Durable keys and unique client references protect payment creation. Rate limiting applies to the demo client. The simulator has no production fraud decisioning. |
| Server-side request forgery | Bank destinations come from configured service URLs. A payment supplies a bank identifier and an account ID. |
| Security misconfiguration | The native stack uses loopback listeners and generated credentials. Exposing services outside the machine requires a separate deployment review. |
| Improper inventory management | Versioned OpenAPI files describe public, operator and service endpoints. The access test enumerates them in both banks and the other services. |
| Unsafe consumption of APIs | Bank replies drive explicit saga transitions. The notification consumer validates event type, version and fields and quarantines invalid records. |

Run the access matrix with `.\Run-Clearline.ps1 -Mode access`. The release stores the identity category, route, method and status for each check. [Verification results](evidence/access.json)
