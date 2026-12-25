# syntax=docker/dockerfile:1
FROM maven:3.10.2-eclipse-temurin-27-alpine AS build
WORKDIR /build
COPY pom.xml .
COPY src src
# Formatting, tests and static analysis run in CI; the image build only packages. Dependencies live
# in a build cache, so they are downloaded once rather than for every change.
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package -DskipTests -Dspotless.check.skip=true -Dspotbugs.skip=true -Djacoco.skip=true \
 && java -Djarmode=tools -jar target/iam.jar extract --layers --launcher --destination layers

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S -g 10001 iam && adduser -S -u 10001 -G iam iam
WORKDIR /app
# Ordered from least to most frequently changed, so a code change ships only the last layer.
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
USER 10001:10001
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
# 8080 serves the API. 9090 serves health and metrics and must stay on a private network.
EXPOSE 8080 9090
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=6 \
  CMD wget -qO /dev/null "http://127.0.0.1:${MANAGEMENT_PORT:-9090}/actuator/health/readiness" || exit 1
# exec makes the JVM process 1, so it receives SIGTERM and shuts down gracefully.
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS org.springframework.boot.loader.launch.JarLauncher"]
