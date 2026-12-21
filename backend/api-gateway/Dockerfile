# Java 게이트웨이(원본). 빌드 컨텍스트는 저장소 루트다:
#   docker build -f backend/api-gateway/Dockerfile .
FROM gradle:8.11.1-jdk17 AS build
WORKDIR /src
COPY backend/ .
RUN gradle :api-gateway:bootJar --no-daemon -q && cp api-gateway/build/libs/*.jar /app.jar

FROM eclipse-temurin:17-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/*
COPY --from=build /app.jar /app/app.jar
EXPOSE 18080
ENTRYPOINT ["java", "-XX:+UseSerialGC", "-Xmx256m", "-jar", "/app/app.jar"]
