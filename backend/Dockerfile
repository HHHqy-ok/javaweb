# 面鉴 MockLens 后端镜像：多阶段构建，产出仅含 JRE 与 jar 的最小运行镜像。
# 业务技术栈不变——容器里跑的就是 mvn package 出来的 Spring Boot jar（前端 dist 已同源打包进去）。
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
# 先下依赖再拷源码：源码不变时这层走缓存，二次构建快很多
RUN mvn -q dependency:go-offline
COPY src ./src
RUN mvn -q package -DskipTests

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /src/target/mocklens-server.jar app.jar
# H2 文件库目录（默认 profile）；MySQL 模式下此目录仅存本地日志
VOLUME ["/app/data"]
EXPOSE 8080
HEALTHCHECK --interval=15s --timeout=5s --start-period=40s \
  CMD curl -sf http://localhost:8080/actuator/health || wget -qO- http://localhost:8080/actuator/health || exit 1
ENTRYPOINT ["java", "-jar", "app.jar"]
