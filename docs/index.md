---
title: Clearline
---

# Clearline payments simulator

Clearline routes fictional USD payments between two independent bank ledgers. The Windows release runs offline. The demo follows a successful payment, a decline, and a compensating reversal through the switch, both banks and the Kafka notifier.

[Download a release](https://github.com/surya-8143/clearline/releases) · [Run the project](https://github.com/surya-8143/clearline#readme) · [Watch the walkthrough](demo.mp4)

| Explore | What you can verify |
| --- | --- |
| [Architecture](architecture.md) | How the bank, switch and notifier recover after a lost reply |
| [Verification report](status.md) | Tests, fault campaigns, authorization, coverage and settlement evidence |
| [Performance measurements](benchmarks/summary.md) | Offered load, completed payments and latency percentiles |
| [Operating procedures](runbooks/operations.md) | How to investigate a delayed payment, reconcile a day and inspect dead letters |
| [Security](security.md) | Credential boundaries and documented authorization rules |
| [Costs](costs.md) | Requirements for the free local and public hosting routes |
