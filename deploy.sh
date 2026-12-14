#!/bin/bash
# ============================================================
# 零停机部署脚本
# 用法:
#   后端: ./deploy.sh backend /path/to/new.jar
#   前端: ./deploy.sh frontend /path/to/dist
# ============================================================
set -euo pipefail

TYPE="${1:-}"
ARTIFACT="${2:-}"

if [ -z "$TYPE" ] || [ -z "$ARTIFACT" ]; then
    echo "用法:"
    echo "  后端: ./deploy.sh backend /path/to/new.jar"
    echo "  前端: ./deploy.sh frontend /path/to/dist"
    exit 1
fi

# ============================================================
# 配置区（根据服务器实际情况修改）
# ============================================================
NGINX_CONF="/www/server/panel/vhost/nginx/api.augensternchat.cn.conf"
FRONTEND_BASE="/www/wwwroot/augensternchat.cn"
BACKEND_DIR="/www/server/java"
LOG_DIR="/www/logs"
BASE_PORT=8084
STANDBY_PORT=8085
HEALTH_URL="http://127.0.0.1"
MAX_WAIT=60

# ============================================================
# 后端零停机部署
# ============================================================
deploy_backend() {
    local JAR="$1"
    local JAR_NAME="interview-master-$(date +%Y%m%d-%H%M%S).jar"

    if [ ! -f "$JAR" ]; then
        echo "[错误] JAR 文件不存在: $JAR"
        exit 1
    fi

    # 1. 找出当前运行端口
    CURRENT_PORT=$(ss -tlnp 2>/dev/null | grep -oP "127\.0\.0\.1:\K(808[45])" | head -1 || echo "")
    if [ -z "$CURRENT_PORT" ]; then
        CURRENT_PORT=$(ss -tlnp 2>/dev/null | grep -oP "0\.0\.0\.0:\K(808[45])" | head -1 || echo "")
    fi

    if [ "$CURRENT_PORT" = "$BASE_PORT" ]; then
        TARGET_PORT=$STANDBY_PORT
    else
        TARGET_PORT=$BASE_PORT
    fi

    echo "============================================"
    echo "当前运行端口: ${CURRENT_PORT:-无}"
    echo "部署目标端口: $TARGET_PORT"
    echo "============================================"

    # 2. 复制 JAR 到部署目录
    cp "$JAR" "${BACKEND_DIR}/${JAR_NAME}"
    echo "[1/5] JAR 已复制到 ${BACKEND_DIR}/${JAR_NAME}"

    # 3. 启动新实例到空闲端口
    nohup java -jar "${BACKEND_DIR}/${JAR_NAME}" \
        --server.port=$TARGET_PORT \
        --spring.profiles.active=production \
        > "${LOG_DIR}/interview-master-${TARGET_PORT}.log" 2>&1 &
    NEW_PID=$!
    echo "[2/5] 新实例已启动 (PID: $NEW_PID, 端口: $TARGET_PORT)"

    # 4. 等待健康检查通过
    echo "[3/5] 等待新实例就绪..."
    WAITED=0
    while [ $WAITED -lt $MAX_WAIT ]; do
        HTTP_CODE=$(curl -s -o /dev/null -w "%{http_code}" "${HEALTH_URL}:${TARGET_PORT}/api/health" 2>/dev/null || echo "000")
        if [ "$HTTP_CODE" = "200" ]; then
            echo "      新实例健康检查通过 (耗时 ${WAITED}s)"
            break
        fi
        sleep 2
        WAITED=$((WAITED + 2))
    done

    if [ "$HTTP_CODE" != "200" ]; then
        echo "[错误] 新实例健康检查失败 (HTTP $HTTP_CODE)，终止部署"
        kill -15 $NEW_PID 2>/dev/null || true
        exit 1
    fi

    # 5. 切换 Nginx upstream
    if [ -f "$NGINX_CONF" ]; then
        sed -i "s/127.0.0.1:${CURRENT_PORT:-8084}/127.0.0.1:${TARGET_PORT}/g" "$NGINX_CONF"
        nginx -s reload
    else
        # 如果 Nginx 配置路径不对，尝试标准路径
        sed -i "s/127.0.0.1:${CURRENT_PORT:-8084}/127.0.0.1:${TARGET_PORT}/g" /www/server/nginx/conf/nginx.conf 2>/dev/null || true
        nginx -s reload 2>/dev/null || echo "[警告] Nginx reload 失败，请手动切换"
    fi
    echo "[4/5] Nginx upstream 已切换到端口 $TARGET_PORT"

    # 6. 优雅关停旧实例
    if [ -n "${CURRENT_PORT:-}" ]; then
        OLD_PID=$(lsof -ti:$CURRENT_PORT 2>/dev/null || echo "")
        if [ -n "$OLD_PID" ]; then
            echo "[5/5] 优雅关停旧实例 (PID: $OLD_PID, 端口: $CURRENT_PORT)..."
            kill -15 $OLD_PID
            # 等待最多 30 秒让旧进程处理完遗留请求
            for i in $(seq 1 15); do
                if ! kill -0 $OLD_PID 2>/dev/null; then
                    echo "      旧实例已安全退出"
                    break
                fi
                sleep 2
            done
            # 如果还没退，强制 kill
            if kill -0 $OLD_PID 2>/dev/null; then
                echo "      旧实例未响应，强制终止"
                kill -9 $OLD_PID 2>/dev/null || true
            fi
        fi
    else
        echo "[5/5] 无旧实例需要关停"
    fi

    # 7. 清理旧 JAR（保留最近 3 个）
    ls -t "${BACKEND_DIR}"/interview-master-*.jar 2>/dev/null | tail -n +4 | xargs rm -f 2>/dev/null || true

    echo "============================================"
    echo "部署完成！当前运行端口: $TARGET_PORT"
    echo "============================================"
}

# ============================================================
# 前端零停机部署
# ============================================================
deploy_frontend() {
    local DIST="$1"

    if [ ! -d "$DIST" ]; then
        echo "[错误] dist 目录不存在: $DIST"
        exit 1
    fi

    # 生成版本标识
    VERSION=$(date +%Y%m%d-%H%M%S)
    DEPLOY_DIR="${FRONTEND_BASE}_${VERSION}"

    echo "============================================"
    echo "前端部署版本: $VERSION"
    echo "============================================"

    # 1. 生成 version.json
    cat > "${DIST}/version.json" << EOF
{"version":"${VERSION}","deployTime":"$(date -Iseconds)"}
EOF
    echo "[1/3] version.json 已生成"

    # 2. 复制到新目录
    cp -r "$DIST" "$DEPLOY_DIR"
    echo "[2/3] 文件已复制到 $DEPLOY_DIR"

    # 3. 原子切换软链接（ln -snf 是原子操作）
    if [ -L "$FRONTEND_BASE" ] || [ ! -e "$FRONTEND_BASE" ]; then
        ln -snf "$DEPLOY_DIR" "$FRONTEND_BASE"
    else
        # 如果当前是实体目录，先备份再建软链
        mv "$FRONTEND_BASE" "${FRONTEND_BASE}_backup_${VERSION}"
        ln -snf "$DEPLOY_DIR" "$FRONTEND_BASE"
    fi
    echo "[3/3] 软链接已切换"

    # 4. 清理旧版本（保留最近 3 个）
    ls -dt "${FRONTEND_BASE}_"* 2>/dev/null | tail -n +4 | xargs rm -rf 2>/dev/null || true

    echo "============================================"
    echo "前端部署完成！当前版本: $VERSION"
    echo "用户将在 3 分钟内收到更新提醒"
    echo "============================================"
}

# ============================================================
# 入口
# ============================================================
case "$TYPE" in
    backend)
        deploy_backend "$ARTIFACT"
        ;;
    frontend)
        deploy_frontend "$ARTIFACT"
        ;;
    *)
        echo "未知类型: $TYPE (应为 backend 或 frontend)"
        exit 1
        ;;
esac
