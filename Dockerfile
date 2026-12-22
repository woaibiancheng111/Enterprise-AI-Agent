FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY src/main/java/ src/main/java/
COPY src/main/resources/application.yml src/main/resources/application-demo.yml src/main/resources/schema.sql src/main/resources/demo-data.sql src/main/resources/
COPY src/main/resources/documents/*.md src/main/resources/documents/
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    mvn -B -Daether.connector.connectTimeout=10000 -Daether.connector.requestTimeout=30000 -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre
WORKDIR /app
ENV SERVER_PORT=8123 \
    SPRING_PROFILES_ACTIVE=docker \
    KNOWLEDGE_BASE_PATH=/app/data/documents
RUN groupadd --gid 10001 agent && useradd --uid 10001 --gid 10001 --create-home --shell /usr/sbin/nologin agent \
    && mkdir -p /app/data/documents /app/inbox && chown -R agent:agent /app
ENV HOME=/home/agent
COPY --from=build /workspace/target/enterprise-ai-agent-*.jar /app/app.jar
USER 10001:10001
EXPOSE 8123
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=12 \
    CMD curl -fsS http://127.0.0.1:8123/api/enterprise/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
