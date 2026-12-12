FROM eclipse-temurin:25-jre-noble@sha256:22979b66470fe2b26bfe2716793388ddcc131cc6965772f1d0383c8154138fdd
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get -y --no-install-recommends upgrade && rm -rf /var/lib/apt/lists/*
LABEL org.opencontainers.image.source="https://github.com/surya-8143/clearline"
ARG MODULE
COPY ${MODULE}/target/${MODULE}-1.0.1.jar /app/service.jar
USER 65532:65532
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC"
ENTRYPOINT ["java","-jar","/app/service.jar"]
