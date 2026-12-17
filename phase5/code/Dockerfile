# 编译阶段：使用评测机离线提供的 Maven/JDK 21 基础镜像，仅调用 javac，无第三方依赖。
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY src /build/src
RUN mkdir -p /build/classes \
    && find /build/src -name '*.java' > /build/sources.txt \
    && javac -encoding UTF-8 -d /build/classes @/build/sources.txt

# 运行阶段：使用评测机离线提供的 JRE 21 基础镜像。
FROM eclipse-temurin:21-jre
WORKDIR /app
ENV DATA_DIR=/data \
    PORT=8080
COPY --from=build /build/classes /app/classes
RUN mkdir -p /data && chmod 1777 /data

VOLUME ["/data"]
EXPOSE 8080

CMD ["java", "-Xms16m", "-Xmx128m", "-XX:MaxMetaspaceSize=64m", \
     "-XX:ReservedCodeCacheSize=32m", "-XX:ActiveProcessorCount=1", \
     "-XX:+UseSerialGC", "-Xss256k", "-cp", "/app/classes", "lab5.Main"]
