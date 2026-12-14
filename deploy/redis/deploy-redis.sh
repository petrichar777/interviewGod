#!/bin/bash
# ============================================================
# Redis 加固部署脚本 — Interview Master 面试准备网站
# ============================================================
# 用途：在服务器上一键完成 redis.conf 落地 + systemd 托管 + 自检
#
# 用法：
#   bash deploy-redis.sh
#
# 幂等：可重复执行，已配置项会跳过
#
# 【安全提示】本脚本会把强密码写入 /etc/redis/redis.conf（600 权限，仅 redis 用户可读）
# ============================================================
set -euo pipefail

REDIS_USER="redis"
REDIS_CONF="/etc/redis/redis.conf"
REDIS_UNIT="/etc/systemd/system/redis.service"
REDIS_DATA="/var/lib/redis"
REDIS_LOG="/var/log/redis"
REDIS_BIN="/usr/bin/redis-server"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SRC_CONF="${SCRIPT_DIR}/redis.conf"
SRC_UNIT="${SCRIPT_DIR}/redis.service"

REDIS_PASSWORD="TK4XETrxL80XvyxIj0yFVS4UhrcE6tzBpTD7-L3t"

echo "============================================"
echo "Redis 加固部署 — Interview Master"
echo "============================================"

# ---------- 0. 前置检查 ----------
if ! command -v "$REDIS_BIN" > /dev/null 2>&1; then
    echo "[错误] 未找到 $REDIS_BIN，请先安装 Redis："
    echo "       yum install redis  或  apt install redis-server"
    exit 1
fi
echo "[0/6] 检查 Redis 版本：$("$REDIS_BIN" --version)"

# 读取版本号，用于判断 appenddirname 等指令的支持情况
REDIS_VER=$("$REDIS_BIN" --version | grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | head -1)
REDIS_MAJOR=$(echo "$REDIS_VER" | cut -d. -f1)
REDIS_MINOR=$(echo "$REDIS_VER" | cut -d. -f2)
echo "      版本号：$REDIS_VER"

if [ "$REDIS_MAJOR" -lt 7 ] 2>/dev/null; then
    echo "[警告] 检测到 Redis $REDIS_VER，低于 7.0。"
    echo "       配置中的 appenddirname 指令需要 7.0+，请改用 Redis 7+ 或移除该行。"
fi

# ---------- 1. 创建用户与目录 ----------
echo "[1/6] 准备用户与目录..."
if ! id -u "$REDIS_USER" > /dev/null 2>&1; then
    useradd --system --no-create-home --shell /usr/sbin/nologin "$REDIS_USER"
    echo "      已创建系统用户 $REDIS_USER"
else
    echo "      用户 $REDIS_USER 已存在"
fi

mkdir -p /etc/redis "$REDIS_DATA" "$REDIS_LOG"
chown -R "$REDIS_USER:$REDIS_USER" /etc/redis "$REDIS_DATA" "$REDIS_LOG"

# ---------- 2. 落地配置文件 ----------
echo "[2/6] 部署配置文件..."
if [ -f "$REDIS_CONF" ]; then
    BACKUP="${REDIS_CONF}.bak.$(date +%Y%m%d%H%M%S)"
    cp -a "$REDIS_CONF" "$BACKUP"
    echo "      已备份原配置到 $BACKUP"
fi
cp "$SRC_CONF" "$REDIS_CONF"

# 确保密码与脚本内一致（防止手改过源文件导致不一致）
if ! grep -q "^requirepass ${REDIS_PASSWORD}$" "$REDIS_CONF"; then
    echo "      修正 requirepass 为脚本内强密钥..."
    sed -i "s|^requirepass .*|requirepass ${REDIS_PASSWORD}|" "$REDIS_CONF"
fi

chown "$REDIS_USER:$REDIS_USER" "$REDIS_CONF"
chmod 600 "$REDIS_CONF"
echo "      已安装 $REDIS_CONF (600, ${REDIS_USER}:${REDIS_USER})"

# ---------- 3. 校验配置语法 ----------
echo "[3/6] 校验配置语法..."
# Redis 遇到非法指令会在解析配置阶段直接报错退出（config.c: "Bad directive or wrong number of arguments"）。
# 因此用「临时端口启动一次」来抓语法错误：正常配置能起来（随后被我们停掉），
# 非法配置则会在启动日志里留下 Bad directive。
CHECK_PORT=16399
CHECK_LOG=$(mktemp)
timeout 5 "$REDIS_BIN" "$REDIS_CONF" --port "$CHECK_PORT" --daemonize no > "$CHECK_LOG" 2>&1 || true

if grep -qiE "bad directive|wrong number of arguments|unknown directive|invalid value|not a valid" "$CHECK_LOG"; then
    echo "[错误] 配置语法有误，请修正后重试："
    grep -iE "bad directive|wrong number of arguments|unknown directive|invalid value|not a valid" "$CHECK_LOG" | head -5
    rm -f "$CHECK_LOG"
    exit 1
fi
rm -f "$CHECK_LOG"
echo "      配置语法检查通过"

# ---------- 4. 停止旧实例 ----------
echo "[4/6] 停止旧实例..."
if systemctl list-unit-files 2>/dev/null | grep -q "^redis.service"; then
    systemctl stop redis 2>/dev/null || true
fi
# 兼容宝塔面板 / 源码编译的旧式管理
# 注意：用 REDISCLI_AUTH 环境变量传密码，而不是 redis-cli -a，
# 因为 -a 会把密码暴露在 ps 输出里（同一主机其他用户可见）。
if command -v redis-cli > /dev/null 2>&1; then
    REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli shutdown nosave 2>/dev/null || true
fi
# 兜底：按进程名清理残留
pkill -f "redis-server.*redis.conf" 2>/dev/null || true
sleep 2
echo "      已停止"

# ---------- 5. 安装 systemd unit ----------
echo "[5/6] 安装 systemd unit..."
cp "$SRC_UNIT" "$REDIS_UNIT"
systemctl daemon-reload
systemctl enable redis
systemctl restart redis
sleep 2
echo "      已 enable + restart"

# ---------- 6. 自检 ----------
echo "[6/6] 自检..."
echo "--------------------------------------------"
systemctl status redis --no-pager -l 2>/dev/null | head -12
echo "--------------------------------------------"

if systemctl is-active --quiet redis; then
    echo "[通过] Redis 服务处于 active 状态"
else
    echo "[失败] Redis 未启动，日志如下："
    journalctl -u redis -n 30 --no-pager
    exit 1
fi

if REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli ping 2>/dev/null | grep -q PONG; then
    echo "[通过] 密码认证成功 (PING -> PONG)"
else
    echo "[失败] 密码认证失败"
    exit 1
fi

if REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli config get bind 2>/dev/null | grep -q "127.0.0.1"; then
    echo "[通过] 已绑定回环地址，不再对公网暴露"
else
    echo "[警告] bind 未生效为 127.0.0.1，请手动检查"
fi

# 确认外部无法连入
if command -v ss > /dev/null 2>&1; then
    LISTEN=$(ss -ltnp 2>/dev/null | grep ':6379' || true)
    echo "      监听状态：${LISTEN:-未发现 6379 监听}"
fi

echo "============================================"
echo "部署完成"
echo "============================================"
echo "密码       : 已写入 $REDIS_CONF (600 权限)，此处不再回显明文"
echo "连接方式   : export REDISCLI_AUTH=\$(grep '^requirepass' $REDIS_CONF | awk '{print \$2}')"
echo "           : redis-cli ping"
echo "查看日志   : journalctl -u redis -f"
echo "           : tail -f ${REDIS_LOG}/redis-server.log"
echo ""
echo "【下一步】后端连接串已更新（application-production.yml），"
echo "         请把该文件同步到服务器 jar 同级目录，然后重启后端："
echo "           scp application-production.yml root@106.53.9.56:/www/server/java/"
echo "============================================"
