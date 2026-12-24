# Multi-stage Dockerfile for CrowdOS 1.3.0 (JDK 17 + Spring Boot 3.3 + Vue 3 SPA)
# Build and run from repository root:
#   docker build -t crowdos/crowdos-server:1.3.0 .
#   docker run --rm -p 8080:8080 -v "$(pwd)/crowdos-runtime-data:/app/data" crowdos/crowdos-server:1.3.0

# Stage 1: Build Vue 3 / TypeScript SPA
FROM node:20-alpine AS web-builder

WORKDIR /build/crowdos-web
COPY crowdos-web/package.json crowdos-web/package-lock.json ./
RUN npm ci
COPY crowdos-web/ ./
RUN mkdir -p /build/crowdos-server/src/main/resources/static && npm run build

# Stage 2: Build JDK 17 Maven Fat JAR bundling the compiled Vue 3 SPA
FROM maven:3.9.9-eclipse-temurin-17 AS java-builder

WORKDIR /build

COPY pom.xml ./
COPY kernel/pom.xml kernel/pom.xml
COPY DataService/pom.xml DataService/pom.xml
COPY ALGO/pom.xml ALGO/pom.xml
COPY SimulationSystem/pom.xml SimulationSystem/pom.xml
COPY crowdos-spring-boot-starter/pom.xml crowdos-spring-boot-starter/pom.xml
COPY crowdos-cli/pom.xml crowdos-cli/pom.xml
COPY crowdos-server/pom.xml crowdos-server/pom.xml

COPY kernel/src kernel/src
COPY DataService/src DataService/src
COPY ALGO/src ALGO/src
COPY SimulationSystem/src SimulationSystem/src
COPY crowdos-spring-boot-starter/src crowdos-spring-boot-starter/src
COPY crowdos-server/src crowdos-server/src
COPY --from=web-builder /build/crowdos-server/src/main/resources/static crowdos-server/src/main/resources/static

RUN mvn -B -DskipTests package -pl crowdos-server -am

# Stage 3: Minimal non-root JDK 17 JRE runtime
FROM eclipse-temurin:17-jre-alpine AS runtime

LABEL org.opencontainers.image.title="CrowdOS 1.3 Practical Field Collection & Crowdsensing Platform" \
      org.opencontainers.image.description="Self-hosted open-source physical-world crowdsourcing, field verification, and MCS scheduling engine" \
      org.opencontainers.image.version="1.3.0" \
      org.opencontainers.image.licenses="Apache-2.0"

RUN addgroup -S crowdos && adduser -S crowdos -G crowdos \
    && mkdir -p /app/data \
    && chown -R crowdos:crowdos /app

WORKDIR /app
COPY --from=java-builder --chown=crowdos:crowdos /build/crowdos-server/target/crowdos-server-1.3.0.jar /app/crowdos-server.jar

ENV SERVER_PORT=8080 \
    CROWDOS_STORAGE_TYPE=H2 \
    CROWDOS_STORAGE_DIR=/app/data \
    CROWDOS_SERVER_MEMO_FILE=/app/data/agent-memo.json \
    CROWDOS_AUTH_ENABLED=false \
    CROWDOS_RESEARCH_ENABLED=true \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

USER crowdos
VOLUME ["/app/data"]
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${SERVER_PORT}/api/v1/system/health" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/crowdos-server.jar --server.port=${SERVER_PORT} --crowdos.storage-type=${CROWDOS_STORAGE_TYPE} --crowdos.storage-dir=${CROWDOS_STORAGE_DIR} --crowdos.server.memo-file=${CROWDOS_SERVER_MEMO_FILE} \"$@\"", "--"]
