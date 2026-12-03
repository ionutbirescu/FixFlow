# mcp-server. Build from the repo root, which has the parent pom.xml and contracts/:
#   docker build -f mcp-server/Dockerfile .
# Compose does this for the mcp-server service.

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
# Only mcp-server and what it depends on (contracts)
COPY contracts/src contracts/src
COPY mcp-server/src mcp-server/src
# The cache keeps downloaded dependencies between builds; the tests run in CI, not here
RUN --mount=type=cache,target=/root/.m2 \
    ./mvnw -B -ntp -pl mcp-server -am package -DskipTests \
 && cp mcp-server/target/mcp-server-*.jar /build/app.jar

FROM eclipse-temurin:21-jre
RUN groupadd --system --gid 10002 mcp \
 && useradd --system --uid 10002 --gid mcp --no-create-home mcp
WORKDIR /app
COPY --from=build /build/app.jar app.jar
USER mcp
EXPOSE 8090
# Plain bash, so the check doesn't depend on curl or wget being in the base image
HEALTHCHECK --interval=10s --timeout=5s --start-period=40s --retries=6 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8090 && printf 'GET /actuator/health HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
