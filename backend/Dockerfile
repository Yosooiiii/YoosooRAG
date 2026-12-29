# ==================== Stage 1: Maven Build (Aliyun Mirror) ====================
FROM maven:3.9.9-eclipse-temurin-21 AS builder

WORKDIR /build

ENV MAVEN_OPTS="-Xmx640m -XX:+UseSerialGC"

# Configure Aliyun Maven mirror inline for fast, reliable builds in China
RUN mkdir -p /root/.m2 && cat <<'EOF' > /root/.m2/settings.xml
<settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"
          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0 https://maven.apache.org/xsd/settings-1.0.0.xsd">
  <mirrors>
    <mirror>
      <id>aliyunmaven</id>
      <mirrorOf>central</mirrorOf>
      <name>Aliyun Central Mirror</name>
      <url>https://maven.aliyun.com/repository/central</url>
    </mirror>
    <mirror>
      <id>aliyun-public</id>
      <mirrorOf>public</mirrorOf>
      <name>Aliyun Public Mirror</name>
      <url>https://maven.aliyun.com/repository/public</url>
    </mirror>
  </mirrors>
</settings>
EOF

# Cache dependency layer separately from source code
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline || true

COPY src ./src
RUN mvn -B clean package -DskipTests

# ==================== Stage 2: Minimal Alpine JRE Runtime ====================
FROM eclipse-temurin:21-jre-alpine AS runtime

WORKDIR /app

RUN sed -i 's/dl-cdn.alpinelinux.org/mirrors.aliyun.com/g' /etc/apk/repositories \
    && apk add --no-cache tzdata curl poppler-utils tesseract-ocr tesseract-ocr-data-chi_sim tesseract-ocr-data-eng \
    && cp /usr/share/zoneinfo/Asia/Shanghai /etc/localtime \
    && echo "Asia/Shanghai" > /etc/timezone \
    && addgroup -S yosoo \
    && adduser -S yosoo -G yosoo

COPY --from=builder /build/target/*.jar /app/app.jar
RUN mkdir -p /app/uploads && chown -R yosoo:yosoo /app && chmod -R a+rX /app

USER yosoo

# Supports both standard 8080 (ECS/Docker) and 7860 (Hugging Face Spaces via SERVER_PORT=7860)
ENV TZ=Asia/Shanghai \
    SERVER_PORT=8080 \
    JAVA_OPTS="-Xms128m -Xmx384m -XX:+UseSerialGC -XX:MaxMetaspaceSize=160m -XX:ReservedCodeCacheSize=64m -XX:MaxDirectMemorySize=64m -Djava.security.egd=file:/dev/./urandom"

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS "http://127.0.0.1:${SERVER_PORT}/api/health" || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -Dserver.port=${SERVER_PORT} -jar /app/app.jar"]
