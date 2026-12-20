# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS builder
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

FROM eclipse-temurin:25-jre-alpine@sha256:69c2a26e9894016e274c880fa542956d005b3755f84db765145185e87405bd89
WORKDIR /app
RUN apk upgrade --no-cache && addgroup -S appgroup && adduser -S appuser -G appgroup
COPY --from=builder /workspace/expense-service/target/expense-service-*.jar app.jar
RUN chown -R appuser:appgroup /app
USER appuser

EXPOSE 8082 9092
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
