# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace

COPY pom.xml ./
COPY eureka-service/pom.xml eureka-service/pom.xml
COPY api-gateway/pom.xml api-gateway/pom.xml
COPY profile-service/pom.xml profile-service/pom.xml
COPY expense-service/pom.xml expense-service/pom.xml
COPY grpc-contracts/pom.xml grpc-contracts/pom.xml
COPY grpc-contracts/src grpc-contracts/src
COPY profile-service/src profile-service/src

RUN mvn -B -pl profile-service -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
COPY --from=builder /workspace/profile-service/target/profile-service-*.jar app.jar
RUN chown -R appuser:appgroup /app
USER appuser

EXPOSE 8081 9091
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
