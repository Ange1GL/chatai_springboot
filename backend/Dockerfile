# syntax=docker/dockerfile:1
# Multi-stage build: JDK 25 builds the jar, a JRE 25 runs it as a non-root user.
# The tests run in CI (./mvnw verify); this image only packages, so it needs no Docker daemon for Testcontainers.

# ---- build ----------------------------------------------------------------------------------------------------------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# the wrapper loses its executable bit when the repo is checked out from Windows
RUN chmod +x mvnw
# dependencies first: this layer is cached until the pom changes
RUN ./mvnw -B -q dependency:go-offline
COPY src/ src/
RUN ./mvnw -B -q -DskipTests package \
 && java -Djarmode=tools -jar target/chatbotai-*.jar extract --layers --destination /build/layers

# ---- run ------------------------------------------------------------------------------------------------------------
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
USER app

ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080

# Liveness for plain Docker. In ECS/ALB use the same path in the task's health check. No secrets in this image: everything
# (DB_URL, JWT_ACCESS_SECRET, WHATSAPP_VERIFY_TOKEN, WHATSAPP_APP_SECRET, SYSTEM_USER_EMPLOYEE_META, WHATSAPP_PHONE_NUMBER_ID, DEEPSEEK_API_KEY...) is injected at run time.
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health/liveness HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q 'UP' <&3"]

ENTRYPOINT ["java", "-jar", "chatbotai-0.0.1-SNAPSHOT.jar"]
