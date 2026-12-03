# S2 read server. Build from the repo root, which has the parent pom.xml, contracts/ and ai-agent/:
#   docker build -f s2-read/Dockerfile .
# Compose does this for the s2-read service.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /build
# The Maven wrapper and every module's pom.xml (the parent lists all modules)
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
COPY contracts/pom.xml contracts/
COPY ai-agent/pom.xml ai-agent/
COPY s1-write/pom.xml s1-write/
COPY s2-read/pom.xml s2-read/
COPY mcp-server/pom.xml mcp-server/
# Only S2 and what it depends on (contracts and ai-agent)
COPY contracts/src contracts/src
COPY ai-agent/src ai-agent/src
COPY s2-read/src s2-read/src
# The cache keeps downloaded dependencies between builds; the tests run in CI, not here
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -ntp -pl s2-read -am package -DskipTests \
 && cp s2-read/target/s2-read-*.jar /build/app.jar

FROM eclipse-temurin:21-jre
# A fixed, non-root user. S2 reads the images S1 writes on the shared volume, so run it with the same UID.
RUN groupadd --system --gid 10001 fixflow \
 && useradd --system --uid 10001 --gid fixflow --no-create-home fixflow \
 && mkdir -p /data/images \
 && chown fixflow:fixflow /data/images
# A new images-data volume copies this directory, so it starts out owned by fixflow
VOLUME /data/images
WORKDIR /app
COPY --from=build /build/app.jar app.jar
USER fixflow
EXPOSE 8082
# Plain bash, so the check doesn't depend on curl or wget being in the base image
HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8082 && printf 'GET /actuator/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
