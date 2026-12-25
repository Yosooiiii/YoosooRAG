#!/usr/bin/env bash
set -euo pipefail

echo "=================================================="
echo "  YoosooRAG V6 - 阿里云低配服务器（1G/2G 内存）一键部署脚本"
echo "=================================================="

# 1. 开启 2GB Swap（1G 内存运行/构建必需）
if ! swapon --show | grep -q "/swapfile"; then
  echo "[1/4] 正在创建 2GB Swap 交换分区..."
  fallocate -l 2G /swapfile || dd if=/dev/zero of=/swapfile bs=1M count=2048
  chmod 600 /swapfile
  mkswap /swapfile
  swapon /swapfile
  grep -q "/swapfile" /etc/fstab || echo "/swapfile none swap sw 0 0" >> /etc/fstab
  sysctl -w vm.swappiness=20 >/dev/null 2>&1 || true
else
  echo "[1/4] Swap 已存在，跳过。"
fi

# 2. 安装 Docker & 配置国内镜像加速
if ! command -v docker >/dev/null 2>&1; then
  echo "[2/4] 正在安装 Docker..."
  curl -fsSL https://get.docker.com | sh -s -- --mirror Aliyun
  systemctl enable --now docker
else
  echo "[2/4] Docker 已安装：$(docker --version)"
fi

mkdir -p /etc/docker
if [ ! -f /etc/docker/daemon.json ]; then
  cat <<'EOF' > /etc/docker/daemon.json
{
  "registry-mirrors": [
    "https://docker.m.daocloud.io",
    "https://docker.1ms.run",
    "https://docker.xuanyuan.me"
  ]
}
EOF
  systemctl daemon-reload
  systemctl restart docker
fi

# 3. 检查 .env
if [ ! -f .env ]; then
  echo "[3/4] 未检测到 .env，正在自动生成强密码模板..."
  RAND_DB_PASS=$(openssl rand -hex 12)
  RAND_JWT=$(openssl rand -hex 24)
  read -r -p "请输入你的 DeepSeek API Key (sk-...): " USER_AI_KEY
  cat <<EOF > .env
POSTGRES_DB=yosoo_rag
POSTGRES_USER=yosoo
POSTGRES_PASSWORD=${RAND_DB_PASS}
JWT_SECRET=${RAND_JWT}
DB_POOL_MAX=6

AI_MOCK_ENABLED=false
AI_BASE_URL=https://api.deepseek.com
AI_API_KEY=${USER_AI_KEY}
AI_CHAT_MODEL=deepseek-chat
AI_EMBEDDING_PROVIDER=none
AI_EMBEDDING_MODEL=BAAI/bge-m3
AI_EMBEDDING_DIMENSIONS=1024
EOF
  chmod 600 .env
  echo "已生成 .env（已自动随机生成高强度数据库密码与 JWT_SECRET）。"
else
  echo "[3/4] 已检测到现有 .env，直接使用。"
fi

# 4. 串行构建并启动容器栈（2C2G 避免前后端并发编译导致内存溢出）
echo "[4/4] 正在串行构建 Frontend + Backend 并启动容器栈..."
docker compose -f docker-compose.prod.yml build frontend
docker compose -f docker-compose.prod.yml build backend
docker compose -f docker-compose.prod.yml up -d

echo ""
echo "部署指令已执行完成！正在查看容器状态："
docker compose -f docker-compose.prod.yml ps
echo ""
echo "常用排查命令："
echo "  查看后端日志: docker compose -f docker-compose.prod.yml logs -f backend"
echo "  查看健康状态: curl -s http://127.0.0.1/api/health"
