FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml .
RUN --mount=type=cache,id=matharena-m2,target=/root/.m2 mvn -B -ntp test-compile
COPY src src
RUN --mount=type=cache,id=matharena-m2,target=/root/.m2 mvn -B -ntp verify

# 保留 JDK 17 构建和字节码目标，运行时避开旧版 HotSpot 的 NMethodSweeper 崩溃路径。
FROM eclipse-temurin:21-jre
WORKDIR /opt/app
COPY --from=build /build/target/matharena.jar app.jar
USER 10001:10001
ENTRYPOINT ["java","-jar","app.jar"]
