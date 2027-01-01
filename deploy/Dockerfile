FROM eclipse-temurin:25-jre-noble@sha256:e1f573688f5faf6da5726c0edc3a52bfd8b160f512532ba3aa5a37a79d5c9ffb
RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get -y --no-install-recommends upgrade && rm -rf /var/lib/apt/lists/*
LABEL org.opencontainers.image.source="https://github.com/surya-8143/clearline"
ARG MODULE
COPY ${MODULE}/target/${MODULE}-1.0.1.jar /app/service.jar
USER 65532:65532
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC"
ENTRYPOINT ["java","-jar","/app/service.jar"]
