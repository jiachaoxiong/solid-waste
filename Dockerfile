# ============================================================
# 京津冀典型固废综合管理系统 —— 多阶段构建
#
# 构建：docker build -t solid-waste:1.0.0 .
# 运行（prod profile 强制要求注入全部连接信息，见 application-prod.yml）：
#   docker run -d -p 8080:8080 \
#     -e DB_URL='jdbc:mysql://mysql:3306/solid_waste?useUnicode=true&characterEncoding=utf-8&serverTimezone=Asia/Shanghai&useSSL=false' \
#     -e DB_USERNAME=root -e DB_PASSWORD=*** \
#     -e REDIS_HOST=redis -e REDIS_PORT=6379 -e REDIS_PASSWORD=*** \
#     -e REDIS_STACK_HOST=redis-stack -e REDIS_STACK_PORT=6379 \
#     -e JWT_SECRET=*** -e DEEPSEEK_API_KEY=*** -e QWEN_API_KEY=*** \
#     solid-waste:1.0.0
# ============================================================

# ========== 构建阶段 ==========
FROM maven:3.9-eclipse-temurin-21 AS builder

WORKDIR /build

# 先只复制各模块 POM，利用 Docker 层缓存预下载依赖：
# 源码改动时这一层仍可复用，避免每次重新下载全部依赖
COPY pom.xml .
COPY solid-waste-common/pom.xml      solid-waste-common/
COPY solid-waste-auth/pom.xml        solid-waste-auth/
COPY solid-waste-enterprise/pom.xml  solid-waste-enterprise/
COPY solid-waste-waste/pom.xml       solid-waste-waste/
COPY solid-waste-disposal/pom.xml    solid-waste-disposal/
COPY solid-waste-transport/pom.xml   solid-waste-transport/
COPY solid-waste-statistics/pom.xml  solid-waste-statistics/
COPY solid-waste-ai/pom.xml          solid-waste-ai/
COPY solid-waste-server/pom.xml      solid-waste-server/
RUN mvn -B -ntp -DskipTests dependency:go-offline

# 再复制源码并打包（repackage 会产出可执行 fat jar）
COPY . .
RUN mvn -B -ntp -DskipTests clean package

# ========== 运行阶段 ==========
FROM eclipse-temurin:21-jre

# 健康检查需要 curl
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

# 以非 root 用户运行，降低容器逃逸风险
RUN groupadd -r app && useradd -r -g app -d /app app

WORKDIR /app
COPY --from=builder /build/solid-waste-server/target/solid-waste-server-1.0.0.jar app.jar
RUN chown -R app:app /app
USER app

EXPOSE 8080

# 依赖 Actuator 健康端点（见 application.yml 的 management 配置与 SecurityWhitelist 放行）
# ★ 用 liveness 而非聚合 health：liveness 只看进程自身状态，MySQL / Redis 抖动不会
#   让 Docker 判定容器不健康并重启它（那会把可自愈的依赖故障放大成重启风暴）。
#   依赖是否可用由编排层的 readiness 探针（/actuator/health/readiness）负责摘流量。
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/actuator/health/liveness || exit 1

# 生产 profile：不提供任何连接信息默认值，缺少必需环境变量会启动失败（刻意设计）
ENV SPRING_PROFILES_ACTIVE=prod

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
