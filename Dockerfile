FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml ./
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2/repository,sharing=locked \
    mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre
WORKDIR /app
ENV SERVER_PORT=8123 \
    SPRING_PROFILES_ACTIVE=docker \
    KNOWLEDGE_BASE_PATH=/app/data/documents
RUN mkdir -p /app/data/documents /app/data/chat-memory
COPY --from=build /workspace/target/enterprise-ai-agent-*.jar /app/app.jar
EXPOSE 8123
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=12 \
    CMD curl -fsS http://127.0.0.1:8123/api/enterprise/health || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
