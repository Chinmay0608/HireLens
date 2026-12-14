# Stage 1: Build Spring Boot JAR with Maven Wrapper on JDK 21
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

COPY mvnw ./
COPY .mvn ./.mvn
COPY pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

COPY src ./src
RUN ./mvnw -B package -DskipTests

# Stage 2: Minimal Java 21 JRE runtime with non-root user
FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system hirelens \
    && useradd --system --gid hirelens --no-create-home hirelens

COPY --from=build /workspace/target/hirelens-backend-*.jar /app/app.jar
RUN chown hirelens:hirelens /app/app.jar

USER hirelens
EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=35s --retries=3 \
  CMD curl -fsS http://localhost:8080/api/v1/health/ready || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-Djava.security.egd=file:/dev/./urandom", "-Dpdfbox.fontcache=/tmp", "-jar", "/app/app.jar"]
