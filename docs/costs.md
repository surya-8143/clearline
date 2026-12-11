# Can Clearline run for free?

Yes. On an existing Windows x64 computer with enough disk space, a supported Python installation and electricity, the local simulator has **zero required software subscription or service fees**. The binary release runs offline after extraction. A source build and installation of optional monitoring tools require internet downloads. All payment amounts are fictional.

| Part of the plan | Route used here | Cost boundary |
| --- | --- | --- |
| Java and build | Eclipse Temurin, Maven and Spring Boot | Locally installed open-source tooling. The release includes its Java runtime. [Temurin](https://adoptium.net/about/) · [Maven](https://maven.apache.org/) |
| Data and messaging | Local PostgreSQL, Flyway migrations and Apache Kafka | The five databases and the broker use the existing machine. [PostgreSQL licence](https://www.postgresql.org/about/licence/) · [Apache Kafka](https://kafka.apache.org/) |
| Load, metrics and traces | Local k6, Grafana OSS, Prometheus, OpenTelemetry and Jaeger | Optional native downloads. The setup uses local storage and a local collector. [Grafana OSS](https://grafana.com/oss/) · [Prometheus](https://prometheus.io/) |
| Quality checks | Local JUnit, JaCoCo, PIT, Gitleaks, Trivy and CycloneDX | Local runs use the computer's CPU and disk. Trivy needs vulnerability data for an up-to-date scan. [Trivy](https://trivy.dev/) · [JaCoCo](https://www.jacoco.org/jacoco/) |
| Containers | The Windows demo runs native services. Optional Compose runs require an engine. | Docker Desktop is free for personal use, education, qualifying small businesses and non-commercial open-source projects. Other organizational use can require a paid subscription. [Docker Desktop licensing](https://docs.docker.com/subscription/desktop-license/) |
| Hosted CI and packages | Optional GitHub Actions workflows and registry publishing | Standard hosted runners for public repositories have a free route. Private usage, storage, larger runners and organization policies can change the bill. Package storage and transfer have their own terms. [GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions) · [Packages billing](https://docs.github.com/en/billing/concepts/product-billing/github-packages) |
| Hosted security checks | Optional CodeQL workflow | Code scanning is available for public repositories. Private organization repositories can require an eligible security plan. [GitHub code scanning](https://docs.github.com/en/code-security/concepts/code-scanning/code-scanning) |

Using a paid cloud VM, managed database, public domain or real payment provider would introduce separate costs. None is required to build, demonstrate or test the delivered Windows simulator. Existing hardware, internet and electricity still have ordinary costs.
