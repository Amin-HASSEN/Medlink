FROM maven:3.9.11-eclipse-temurin-17-alpine AS build
WORKDIR /workspace
COPY pom.xml .
COPY platform-core/pom.xml platform-core/pom.xml
COPY auth-service/pom.xml auth-service/pom.xml
COPY appointment-service/pom.xml appointment-service/pom.xml
COPY record-service/pom.xml record-service/pom.xml
COPY notification-service/pom.xml notification-service/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY platform-core/src platform-core/src
COPY notification-service/src notification-service/src
RUN --mount=type=cache,id=medilink-maven,target=/root/.m2,sharing=locked mvn -B -ntp -pl notification-service -am -DskipTests package

FROM eclipse-temurin:17-jre-alpine
RUN addgroup -g 10001 medilink && adduser -u 10001 -S -G medilink medilink && mkdir -p /var/lib/medilink && chown medilink:medilink /var/lib/medilink
WORKDIR /app
COPY --from=build /workspace/notification-service/target/application.jar /app/application.jar
USER 10001
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/application.jar"]
