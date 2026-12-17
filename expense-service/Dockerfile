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
COPY expense-service/src expense-service/src

RUN mvn -B -pl expense-service -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S appgroup && adduser -S appuser -G appgroup
COPY --from=builder /workspace/expense-service/target/expense-service-*.jar app.jar
RUN chown -R appuser:appgroup /app
USER appuser

EXPOSE 8082 9092
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
