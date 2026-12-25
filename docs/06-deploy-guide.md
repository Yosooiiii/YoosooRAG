# 06 - 生产部署全攻略（阿里云 2C2G 与零成本云 PaaS 双轨方案 · V4）

本文档提供两套经过实测调优的完整上线方案，你可以根据预算和访问网络环境自由选择：

* **方案 A — 阿里云 2C2G Ubuntu ECS 单机全栈部署**：国内访问延迟极低（20~50ms）、可控性强、数据完全私有，适合企业演示、毕业设计答辩与轻量级生产落地。
* **方案 B — 零成本免费云 PaaS 组合部署（Vercel + Neon + Hugging Face Spaces）**：0 元/月永久运行，后端独享 16GB 内存，适合个人开源作品集长期在线展示。

> [!CAUTION]
> **生产上线前必做安全清单**：
> 1. **严禁**将真实 `.env`、大模型 `API_KEY`、数据库密码、服务器公网 IP 或私钥提交到任何 Git 仓库。
> 2. **务必轮换全部默认凭证**：使用 `openssl rand -base64 48` 重新生成 `JWT_SECRET`、`POSTGRES_PASSWORD`，替换真实的 `AI_API_KEY`。
> 3. **务必修改或禁用演示账号密码**：`sql/init.sql` 中的 `admin/manager/finance/employee` 默认密码 `123456` 仅用于本地体验，上线后请第一时间在系统后台修改强密码。
> 4. **建议生产关闭 Swagger/Actuator 公网暴露**：仅在 Nginx 内网放行或通过环境变量关闭文档入口。

---

## 方案 A：阿里云 2C2G Ubuntu ECS 生产部署（推荐国内访问）

### 1. 2C2G 内存精算与稳定性设计

在仅有 **2 vCPU / 2 GB RAM** 的云主机上运行「Spring Boot 3 (JDK 21 Virtual Threads) + Flowable 7 + PostgreSQL 16 + Nginx」全栈，如果不做内存限制极易触发 Linux OOM Killer。`docker-compose.prod.yml` 已提前完成精细配额：

| 容器服务 | 镜像底座 | 内存上限 (`mem_limit`) | 关键调优参数 |
| :--- | :--- | :---: | :--- |
| **`postgres`** | `pgvector/pgvector:pg16` | **350 MB** | `shared_buffers=128MB`、`max_connections=50`、`work_mem=4MB` |
| **`backend`** | `eclipse-temurin:21-jre-alpine` | **900 MB** | `-Xms256m -Xmx640m -XX:+UseG1GC -XX:MaxMetaspaceSize=192m`，`DB_POOL_MAX=12`，优雅停机 `20s` |
| **`frontend`** | `nginx:1.27-alpine` | **128 MB** | 静态资源 Gzip + `/api/` 关闭缓冲直透 SSE |
| **合计容器配额** | — | **1,378 MB** | 为 Linux 内核、Docker Daemon 与 SSH 预留约 **650 MB** 缓冲 |

### 2. 第一步：配置 2GB Swap 虚拟内存（2C2G 必做！）

在服务器本地执行 `docker compose build`（Maven 编译 + Vite 打包）时，瞬时内存峰值可能突破 2GB。开启 2GB Swap 可彻底避免编译阶段被系统强杀：

```bash
# 1. 创建 2GB Swap 文件
sudo fallocate -l 2G /swapfile
sudo chmod 600 /swapfile
sudo mkswap /swapfile
sudo swapon /swapfile

# 2. 写入开机自动挂载
echo '/swapfile none swap sw 0 0' | sudo tee -a /etc/fstab

# 3. 调整内核 Swap 倾向（仅在物理内存吃紧时使用，避免影响响应速度）
sudo sysctl vm.swappiness=20
echo 'vm.swappiness=20' | sudo tee -a /etc/sysctl.conf

# 4. 验证生效
free -h
```

### 3. 第二步：安装 Docker Engine 与国内镜像加速

```bash
# 安装基础依赖与 Docker 官方包（Ubuntu 22.04 / 24.04）
sudo apt-get update
sudo apt-get install -y ca-certificates curl gnupg git

sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://mirrors.aliyun.com/docker-ce/linux/ubuntu/gpg | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg

echo \
  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] https://mirrors.aliyun.com/docker-ce/linux/ubuntu \
  $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | \
  sudo tee /etc/apt/sources.list.d/docker.list > /dev/null

sudo apt-get update
sudo apt-get install -y docker-ce docker-ce-cli containerd.io docker-compose-plugin

# 配置 Docker 镜像源与日志轮转
sudo mkdir -p /etc/docker
sudo tee /etc/docker/daemon.json <<'EOF'
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io",
    "https://mirror.ccs.tencentyun.com"
  ],
  "log-driver": "json-file",
  "log-opts": {
    "max-size": "10m",
    "max-file": "3"
  }
}
EOF

sudo systemctl daemon-reload
sudo systemctl enable --now docker
```

> [!TIP]
> `backend/Dockerfile` 已内置阿里云 Maven 镜像（`maven.aliyun.com`），`frontend/Dockerfile` 已内置淘宝 npmmirror（`registry.npmmirror.com`），在国内 ECS 上无需任何代理即可快速完成镜像构建。

### 4. 第三步：拉取代码并配置生产 `.env` 与持久化卷

```bash
mkdir -p /opt/yosoo && cd /opt/yosoo
git clone <你的Git仓库地址> YosooProject
cd YosooProject

cp .env.example .env
chmod 600 .env
vim .env
```

参考以下生产环境配置修改 `.env`（**务必替换所有占位密钥**）：

```env
# ==================== PostgreSQL 数据库凭证 ====================
POSTGRES_DB=yosoo_rag
POSTGRES_USER=yosoo
POSTGRES_PASSWORD=请替换为高强度随机密码_例如用openssl生成
# 2C2G 环境建议设置 10~15（默认 15，远低于 PostgreSQL max_connections=50）
DB_POOL_MAX=12

# ==================== JWT 签名密钥（至少 32 位随机字符） ====================
# 可使用 `openssl rand -base64 48` 生成
JWT_SECRET=请替换为至少32位以上的随机高强度密钥

# ==================== V4 文件存储持久化目录 ====================
# 配合 Docker 卷挂载，确保容器重建后「存储与文件中心」已上传文件不丢失
STORAGE_LOCAL_DIR=/data/uploads

# ==================== 大模型配置（推荐 DeepSeek 开箱即用） ====================
AI_MOCK_ENABLED=false
AI_BASE_URL=https://api.deepseek.com
AI_API_KEY=sk-请替换为你的真实API_Key
AI_CHAT_MODEL=deepseek-chat

# DeepSeek 仅提供 Chat API，保持 none 即可自动启用 BM25 + 中文 Bigram 混合检索引擎；
# 如需启用 PgVector 语义向量检索，可切换支持 Embedding 的网关并改为 openai
AI_EMBEDDING_PROVIDER=none
AI_EMBEDDING_MODEL=BAAI/bge-m3
AI_EMBEDDING_DIMENSIONS=1024
```

#### V4 生产部署关键增强配置（建议通过 `docker-compose.override.yml` 覆盖）

为避免容器重建丢失上传文件，并确保优雅停机与连接池参数生效，可在服务器同目录新增 `docker-compose.override.yml`：

```yaml
services:
  backend:
    stop_grace_period: 30s
    environment:
      DB_POOL_MAX: ${DB_POOL_MAX:-12}
      STORAGE_LOCAL_DIR: ${STORAGE_LOCAL_DIR:-/data/uploads}
    volumes:
      - yosoo_uploads:/data/uploads

volumes:
  yosoo_uploads:
```

> [!NOTE]
> **优雅停机 (`Graceful Shutdown`) 协同说明**：
> `application.yml` 已配置 `server.shutdown: graceful` 与 `spring.lifecycle.timeout-per-shutdown-phase: 20s`，且三大隔离线程池均配置了 `waitForTasksToCompleteOnShutdown(true)` + `awaitTerminationSeconds(15)`。将容器 `stop_grace_period` 设为 `30s`（大于 20s）可确保 `docker compose down` / 重启发布时，正在传输的 SSE 问答、AI 预审与异步审计日志全部落盘后再退出进程，避免 `SIGKILL` 截断数据。

### 5. 第四步：一键构建启动与健康检查

```bash
# 首次构建约需 2~4 分钟（后续改代码会复用 Maven/npm 缓存层，大幅提速）
docker compose -f docker-compose.prod.yml -f docker-compose.override.yml up -d --build

# 查看容器运行状态与健康检查（等待 postgres 和 backend 均变为 healthy）
docker compose -f docker-compose.prod.yml ps

# 查看后端启动日志（确认 Flowable 4 套流程部署成功，日志含 [traceId]）
docker compose -f docker-compose.prod.yml logs -f backend

# 验证公网入口反代与后端探针
curl -s http://127.0.0.1/api/health
# 期望输出: {"code":200,"message":"ok","data":{"status":"UP","service":"yosoo-rag-backend","aiMockMode":false},...}
```

### 6. 第五步：阿里云安全组与防火墙配置

在 **阿里云控制台 -> ECS -> 安全组 -> 入方向规则** 与系统防火墙中遵循最小暴露原则：

| 端口 | 协议 | 策略 | 说明 |
| :---: | :---: | :--- | :--- |
| **80** | TCP | 放行 (`0.0.0.0/0`) | HTTP 访问与 Let's Encrypt 证书校验 |
| **443** | TCP | 放行 (`0.0.0.0/0`) | HTTPS 加密访问 |
| **22** | TCP | 建议仅放行本机固定 IP | SSH 远程管理 |
| **5432 / 8080** | TCP | **禁止对外放行** | `docker-compose.prod.yml` 已将其限制在 Docker 内网 `yosoo-net`，杜绝裸奔风险 |

```bash
# Ubuntu UFW 防火墙加固示例
sudo ufw allow 22/tcp
sudo ufw allow 80/tcp
sudo ufw allow 443/tcp
sudo ufw enable
```

### 7. 第六步：绑定域名与 Certbot 免费 HTTPS

当域名已通过 DNS A 记录解析到你的 ECS 公网 IP 后：

```bash
# 1. 在宿主机安装 Certbot
sudo apt-get install -y certbot

# 2. 临时停止前端容器释放 80 端口，申请免费 TLS 证书
docker compose -f docker-compose.prod.yml stop frontend
sudo certbot certonly --standalone -d rag.yourdomain.com --email you@yourdomain.com --agree-tos --non-interactive
```

创建 `deploy/nginx-ssl.conf`（在现有 `deploy/nginx.conf` 基础上追加 80 强制跳转 443 与 SSL 证书路径）：

```nginx
server {
    listen 80;
    server_name rag.yourdomain.com;
    return 301 https://$host$request_uri;
}

server {
    listen 443 ssl http2;
    server_name rag.yourdomain.com;

    ssl_certificate     /etc/letsencrypt/live/rag.yourdomain.com/fullchain.pem;
    ssl_certificate_key /etc/letsencrypt/live/rag.yourdomain.com/privkey.pem;
    ssl_protocols       TLSv1.2 TLSv1.3;
    ssl_ciphers         HIGH:!aNULL:!MD5;

    root /usr/share/nginx/html;
    index index.html;
    client_max_body_size 30m;

    location /assets/ {
        expires 30d;
        add_header Cache-Control "public, immutable";
        try_files $uri =404;
    }

    location /api/ {
        proxy_pass http://backend:8080/api/;
        proxy_http_version 1.1;
        proxy_set_header Host $host;
        proxy_set_header X-Real-IP $remote_addr;
        proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header Connection '';
        proxy_buffering off;
        proxy_cache off;
        chunked_transfer_encoding on;
        proxy_read_timeout 300s;
        add_header X-Accel-Buffering no;
    }

    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

取消 `docker-compose.prod.yml` 中 `frontend` 服务的证书挂载注释并重启：
```bash
docker compose -f docker-compose.prod.yml up -d frontend
```

配置定时自动续签证书（每月执行一次）：
```bash
sudo crontab -e
# 添加以下行：每月 1 号凌晨 3 点续签并重载 Nginx
0 3 1 * * certbot renew --pre-hook "docker stop yosoo-frontend-prod" --post-hook "docker start yosoo-frontend-prod" --quiet
```

### 8. 日常运维、备份与密钥轮换

```bash
# 查看实时资源占用（验证 2C2G 内存健康，也可直接在前端 /monitor/server 查看）
docker stats --no-stream

# 备份 PostgreSQL 数据与上传文件（建议配合 crontab 每日凌晨执行）
docker exec yosoo-postgres-prod pg_dump -U yosoo yosoo_rag | gzip > /opt/yosoo/backup_$(date +%F).sql.gz
docker run --rm -v yosoo_uploads:/data:ro -v /opt/yosoo:/backup alpine tar czf /backup/uploads_$(date +%F).tar.gz -C /data .

# 更新代码后平滑重新发布（触发优雅停机）
git pull && docker compose -f docker-compose.prod.yml -f docker-compose.override.yml up -d --build
```

> [!WARNING]
> **密钥轮换提示**：若更换 `.env` 中的 `JWT_SECRET`，所有历史签发的 JWT 将立即失效，在线用户需重新登录；若更换 `POSTGRES_PASSWORD`，须同步在 PostgreSQL 中执行 `ALTER USER` 后再重启后端容器。

---

## 方案 B：零成本云 PaaS 组合部署（Vercel + Neon + Hugging Face Spaces）

如果你暂时没有购买云服务器，可以将三层架构分别部署在业界最稳定的免费云托管平台上，实现 **0 元/月永久在线**：

```mermaid
flowchart LR
    U["用户浏览器"] -->|HTTPS| VC["Vercel (免费)\nVue 3 静态托管 + /api 代理"]
    VC -->|HTTPS / SSE| HF["Hugging Face Spaces (免费)\nDocker 2vCPU / 16GB RAM\nSpring Boot 后端 :7860"]
    HF -->|JDBC over TLS| NEON[("Neon Serverless Postgres (免费)\nPostgreSQL 16 + pgvector")]
    HF -->|OpenAI SDK| DS["DeepSeek API"]
```

### 第一步：在 Neon 创建免费 PostgreSQL 16 + pgvector 数据库

1. 注册并登录 [Neon Console](https://console.neon.tech)，新建项目（Region 选择离目标用户较近的区域如 `Singapore`）。
2. 打开 Neon **SQL Editor**，将本仓库 [sql/init.sql](../sql/init.sql) 的全部内容粘贴执行，初始化 `vector` 扩展、23 张业务表及演示数据。
3. 在 Neon Dashboard 获取连接参数：`Host`、`Database`、`User` 与 `Password`。

### 第二步：在 Hugging Face Spaces 部署 Spring Boot 后端（16GB 免费内存）

`backend/Dockerfile` 已原生支持 `${SERVER_PORT}` 环境变量，零修改适配 Hugging Face Spaces 的 `7860` 默认端口。

1. 登录 [Hugging Face Spaces](https://huggingface.co/spaces)，点击 **Create new Space**：
   * **SDK**：选择 **Docker** -> **Blank**
   * **Hardware**：选择 **CPU basic (2 vCPU · 16 GB RAM · Free)**
2. 在 Space 根目录的 `README.md` YAML Frontmatter 中声明端口：
   ```yaml
   ---
   title: YoosooRAG Backend
   sdk: docker
   app_port: 7860
   ---
   ```
3. 将本仓库 `backend/` 目录下的 `Dockerfile`、`pom.xml`、`src/` 推送到该 Space 仓库根目录。
4. 在 Space **Settings -> Variables and secrets** 中添加环境变量：

| 类型 | Key | Value 示例 |
| :--- | :--- | :--- |
| Variable | `SERVER_PORT` | `7860` |
| Variable | `SPRING_PROFILES_ACTIVE` | `prod` |
| Variable | `DB_HOST` | `ep-xxx.ap-southeast-1.aws.neon.tech` |
| Variable | `DB_PORT` | `5432` |
| Variable | `DB_POOL_MAX` | `8`（Serverless Postgres 建议适度调小连接池） |
| Variable | `POSTGRES_DB` | `neondb?sslmode=require`（Neon 强制 TLS） |
| Variable | `POSTGRES_USER` | 你的 Neon 用户名 |
| Secret | `POSTGRES_PASSWORD` | 你的 Neon 密码 |
| Secret | `JWT_SECRET` | 至少 32 位随机密钥 |
| Variable | `STORAGE_LOCAL_DIR` | `/tmp/yosoo-uploads`（或配置对象存储） |
| Variable | `AI_MOCK_ENABLED` | `false` |
| Variable | `AI_BASE_URL` | `https://api.deepseek.com` |
| Secret | `AI_API_KEY` | 你的大模型 API Key |
| Variable | `AI_CHAT_MODEL` | `deepseek-chat` |
| Variable | `AI_EMBEDDING_PROVIDER` | `none` |

5. 构建完成后，访问 `https://<你的用户名>-<space名称>.hf.space/api/health` 验证返回 `UP`。

### 第三步：在 Vercel 部署 Vue 3 前端

1. 在 `frontend/` 目录新增 `vercel.json`（配置 API 反向代理至 HF Space 与 SPA 路由回退）：
   ```json
   {
     "rewrites": [
       {
         "source": "/api/:path*",
         "destination": "https://<你的用户名>-<space名称>.hf.space/api/:path*"
       },
       {
         "source": "/(.*)",
         "destination": "/index.html"
       }
     ]
   }
   ```
2. 登录 [Vercel](https://vercel.com) 导入 Git 仓库：`Root Directory` 设为 `frontend`，`Framework Preset` 选 `Vite`，点击 **Deploy** 即可上线。

---

## 方案 A vs 方案 B 选型对比

| 评估维度 | 方案 A：阿里云 2C2G ECS | 方案 B：Vercel + Neon + HF Spaces |
| :--- | :--- | :--- |
| **月度成本** | 轻量/ECS 约 99 元/年 | **0 元/月** |
| **国内访问延迟** | 极快（20~50ms） | 依赖跨境网络 |
| **冷启动休眠** | 7×24 小时常驻，零冷启动 | HF Spaces 免费版 48 小时无访问会休眠（首次唤醒约 20s） |
| **SSE 流式稳定性** | Nginx 原生直透，毫秒级逐字渲染 | Vercel Rewrite 对超长 SSE 连接存在超时限制（建议直连 HF 域名） |
| **文件持久化与合规性** | 私有库 + 挂载卷持久化，适合企业内网/答辩 | 临时磁盘不适合长期存附件，仅适合开源演示与非敏感测试数据 |
