FROM maven:3.9.9-eclipse-temurin-17 AS dependencies
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp -DskipTests package

FROM dependencies AS build
COPY src ./src
RUN mvn -B -ntp package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
COPY --from=build /app/target/bridge360.jar .
USER 10001:10001
EXPOSE 8086
HEALTHCHECK --interval=5s --timeout=4s --start-period=30s --retries=10 \
    CMD wget -q -O /dev/null http://127.0.0.1:8086/health || exit 1
ENTRYPOINT ["java", "-jar", "bridge360.jar"]
