FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN --mount=type=cache,id=matharena-m2,target=/root/.m2 mvn -B -ntp test-compile
COPY src src
COPY --from=probe PerfProbe.java src/main/java/cn/matharena/bank/
RUN --mount=type=cache,id=matharena-m2,target=/root/.m2 mvn -B -ntp verify

FROM eclipse-temurin:17-jre-alpine
WORKDIR /opt/app
COPY --from=build /build/target/matharena.jar app.jar
USER 10001:10001
ENTRYPOINT ["java","-jar","app.jar"]
