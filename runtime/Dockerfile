# --- build ---
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# --- run: JRE only, non-root ---
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 bot
WORKDIR /app
COPY --from=build /src/target/bot-runtime-1.0.0.jar app.jar
USER bot
EXPOSE 8080
# Health: the orchestrator probes /actuator/health/liveness and /readiness (enabled in application.yml)
# Container-aware heap sizing; small heap keeps a 1 GB Fargate task comfortable
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseG1GC"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
