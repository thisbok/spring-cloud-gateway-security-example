# api-key-service. 빌드 컨텍스트는 저장소 루트다:
#   docker build -f backend/exec-services/api-key-service/Dockerfile .
FROM gradle:8.11.1-jdk17 AS build
WORKDIR /src
COPY backend/ .
RUN gradle :exec-services:api-key-service:bootJar --no-daemon -q && cp exec-services/api-key-service/build/libs/*.jar /app.jar

FROM eclipse-temurin:17-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /app.jar /app/app.jar
EXPOSE 18081
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-Xmx256m", "-jar", "/app/app.jar"]
