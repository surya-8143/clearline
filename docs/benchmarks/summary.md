# Local performance measurements

These measurements come from a Windows x64 host reporting 12 logical processors, with a local Java 25 JVM for each participant, PostgreSQL 18 and Kafka 4.4. Each generated transfer debits and credits the same pair of accounts. The k6 load generator runs on the same machine and signs requests using a freshly generated local client key.

## Sustained workload

The December 11 release run completed **2,400 of 2,400 scheduled transfers in five minutes**, with zero dropped arrivals. It sustained **8.00 payments/s**, with **p95 of 198 ms** and **p99 of 250 ms**. All k6 thresholds passed. The subsequent audit checked all 2,881 payments from warm-up and measurement, and all 11,524 notifications. This is one measured operating point. The host also ran other local verification work during part of the run. [Release run](../evidence/sustained.json) Â· [Raw k6 metrics](../evidence/k6-baseline.json)

A 30-second switch JFR profile collected during this workload recorded 664 execution samples, 24 CPU-load observations and six garbage collections. The raw recording stays in the private evidence directory. [JFR event counts](../evidence/jfr-summary.txt)

The first five-minute run offered eight payments per second after a one-minute warm-up. All 2,397 submitted transfers completed. Their p95 was 480 ms and p99 was 816 ms. The generator dropped four scheduled starts, so this run failed the zero-dropped-arrivals gate. The release workload preallocates 48 virtual users to avoid allocating extra users during a burst. [Original measurements](../evidence/tuning.json)

## Tuning comparisons

![Measured throughput against the scheduled rate and completion latency across six tuning configurations](measurements.png)

The dots on the right show median p99 across three runs. The horizontal lines span the lowest and highest observed p99.

Each row summarizes three 15-second runs at eight scheduled payments per second. The median is computed from each run's end-to-end p99. All 18 short runs passed their k6 gates. These short samples do not establish peak throughput. The single-worker and sharded results are too close to the control to support a tuning change on that evidence alone. Raising the poll interval showed the clearest latency cost. [Experiment settings and individual runs](../evidence/tuning.json)

| Single change | Median p99 |
| --- | ---: |
| Control | 171 ms |
| One worker slot | 167 ms |
| Pool capped at two connections | 170 ms |
| Platform threads | 170 ms |
| Poll every 50 ms | 272 ms |
| Sixteen clearing shards | 165 ms |

The tuning campaign ended with 5,050 payments and 20,200 notifications checked against both bank journals. Tracing and load generation can affect other runs on a shared host. The five-rate qualification sweep is recorded separately with per-rate completion counts, observed throughput, and latency percentiles. [Qualification sweep](../evidence/qualification.json)
