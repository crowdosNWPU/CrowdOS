# Multi-stage Dockerfile for CrowdOS 2.0 Runnable Server
# Build and run from repository root:
#   docker build -t crowdos-server:1.0.4 .
#   docker run --rm -p 8080:8080 -v "$(pwd)/crowdos-runtime-data:/app/data" crowdos-server:1.0.4

FROM maven:3.9.9-eclipse-temurin-8 AS builder

WORKDIR /build

# Copy reactor POMs first for cleaner Docker layer caching
COPY pom.xml ./
COPY kernel/pom.xml kernel/pom.xml
COPY DataService/pom.xml DataService/pom.xml
COPY ALGO/pom.xml ALGO/pom.xml
COPY SimulationSystem/pom.xml SimulationSystem/pom.xml
COPY crowdos-spring-boot-starter/pom.xml crowdos-spring-boot-starter/pom.xml
COPY crowdos-cli/pom.xml crowdos-cli/pom.xml
COPY crowdos-server/pom.xml crowdos-server/pom.xml

# Copy source trees for crowdos-server and its upstream modules
COPY kernel/src kernel/src
COPY DataService/src DataService/src
COPY ALGO/src ALGO/src
COPY SimulationSystem/src SimulationSystem/src
COPY crowdos-spring-boot-starter/src crowdos-spring-boot-starter/src
COPY crowdos-server/src crowdos-server/src

RUN mvn -B -DskipTests package -pl crowdos-server -am

FROM eclipse-temurin:8-jre-alpine AS runtime

LABEL org.opencontainers.image.title="CrowdOS 2.0 Live Server" \
      org.opencontainers.image.description="NWPU CrowdOS 2.0 runnable crowdsensing server with hybrid human/virtual simulation, 11-algorithm benchmark lab, and web consoles" \
      org.opencontainers.image.version="1.0.4" \
      org.opencontainers.image.licenses="Apache-2.0"

WORKDIR /app
RUN mkdir -p /app/data

COPY --from=builder /build/crowdos-server/target/crowdos-server-1.0.4.jar /app/crowdos-server.jar

ENV SERVER_PORT=8080 \
    CROWDOS_STORAGE_TYPE=JSON \
    CROWDOS_STORAGE_DIR=/app/data \
    CROWDOS_SERVER_MEMO_FILE=/app/data/agent-memo.json \
    JAVA_OPTS=""

VOLUME ["/app/data"]
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=25s --retries=3 \
    CMD wget -q -O /dev/null "http://localhost:${SERVER_PORT}/api/v1/system/health" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/crowdos-server.jar --server.port=${SERVER_PORT} --crowdos.storage-type=${CROWDOS_STORAGE_TYPE} --crowdos.storage-dir=${CROWDOS_STORAGE_DIR} --crowdos.server.memo-file=${CROWDOS_SERVER_MEMO_FILE} \"$@\"", "--"]
