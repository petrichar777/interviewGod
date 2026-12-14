# Redis 加固部署指南 — Interview Master 面试准备网站

> 目标机器：106.53.9.56（后端与 Redis 同机）
> 创建日期：2026-12-06
> 关联事件：2026-11-04 Redis 收到外部 SHUTDOWN 指令停止运行，且 6379 长期对公网开放、密码为弱口令 `wang123456`

---

## 一、事故回顾（为什么必须加固）

| 时间 | 事件 |
|---|---|
| 03 Nov 12:04 / 16:08、04 Nov 08:55 / 09:57 | 多个境外 IP 对 6379 发送 HTTP 文本（跨协议脚本探测） |
| **04 Nov 10:29:05** | **收到显式 SHUTDOWN 指令，Redis 优雅退出后再未启动** |
| 11-04 → 12-06 | Redis 静默停摆约一个月；后端改连本机 Redis 顶替 |

根因判定（对照 Redis 7.4.0 源码）：
- `User requested shutdown...` → `server.c:4328 prepareForShutdown()`
- 日志中**没有** `Received SIGTERM scheduling shutdown...` 前置行 → 说明是**通过协议进来的 SHUTDOWN 命令**，不是 `systemctl stop` / `kill`
- 跨协议告警（`networking.c:3708 securityWarningCommand()`）只是连接被拒，**与停服无因果关系**

---

## 二、本次加固做了什么

| 项 | 改前 | 改后 |
|---|---|---|
| 监听地址 | `0.0.0.0`（公网可达） | `127.0.0.1`（仅本机） |
| 认证 | `wang123456`（弱口令） | 40 位随机强密钥 |
| 进程托管 | 无（挂了就是挂了） | systemd `Restart=always` |
| 持久化 | 未知 | AOF everysec + RDB 三档快照 |
| 内存策略 | 未知 | `noeviction`（不静默丢数据） |

---

## 三、强密钥

```
TK4XETrxL80XvyxIj0yFVS4UhrcE6tzBpTD7-L3t
```

40 位 URL-safe 随机字符（`secrets.token_urlsafe(30)`），无 YAML/Shell 特殊字符。
**该值同时写入以下三处，必须保持一致**：

| 位置 | 键 |
|---|---|
| `deploy/redis/redis.conf` | `requirepass` |
| `Backend/src/main/resources/application-production.yml` | `spring.data.redis.password` 的默认值 |
| `deploy/redis/deploy-redis.sh` | `REDIS_PASSWORD` 变量（用于自检） |

---

## 四、部署步骤

### 4.1 上传文件

```bash
# 本地执行
scp deploy/redis/redis.conf      root@106.53.9.56:/tmp/
scp deploy/redis/redis.service   root@106.53.9.56:/tmp/
scp deploy/redis/deploy-redis.sh root@106.53.9.56:/tmp/
```

### 4.2 一键执行

```bash
ssh root@106.53.9.56
cd /tmp && bash deploy-redis.sh
```

脚本会依次完成：检查版本 → 建用户目录 → 落地配置（自动备份旧文件）→ **校验配置语法** → 停旧实例 → 装 systemd unit → 启动 → 自检。

### 4.3 手动步骤（不想用脚本时）

```bash
sudo mkdir -p /etc/redis /var/lib/redis /var/log/redis
sudo cp /tmp/redis.conf /etc/redis/redis.conf
sudo chown -R redis:redis /etc/redis /var/lib/redis /var/log/redis
sudo chmod 600 /etc/redis/redis.conf
sudo cp /tmp/redis.service /etc/systemd/system/redis.service
sudo systemctl daemon-reload
sudo systemctl enable --now redis
```

---

## 五、验证清单

```bash
# 1. 服务状态
systemctl status redis --no-pager

# 2. 认证可用（用环境变量传密码，避免 ps 泄露）
export REDISCLI_AUTH=$(grep '^requirepass' /etc/redis/redis.conf | awk '{print $2}')
redis-cli ping                    # 期望 PONG

# 3. 已绑定回环地址
redis-cli config get bind         # 期望 127.0.0.1

# 4. 外部无法连入（在另一台机器执行）
nc -vz 106.53.9.56 6379           # 期望 timeout / refused

# 5. 重启策略生效（模拟异常退出）
systemctl kill -s SIGKILL redis
sleep 8 && systemctl is-active redis   # 期望 active
```

**注意**：修改 `requirepass` 后，服务器上所有旧客户端都会认证失败，需同步更新连接串。

---

## 六、后端配置同步（关键，别漏）

`deploy.sh` **不复制配置文件** —— 服务器上的 `application-production.yml` 是独立副本，必须手动同步：

```bash
scp Backend/src/main/resources/application-production.yml root@106.53.9.56:/www/server/java/
# 然后重启后端
cd /www/server/java && <按现有方式重启>
```

改完后，生产环境连接串为：

```yaml
spring:
  data:
    redis:
      host: ${REDIS_HOST:127.0.0.1}
      password: ${REDIS_PASSWORD:TK4XETrxL80XvyxIj0yFVS4UhrcE6tzBpTD7-L3t}
      port: 6379
```

优先读环境变量 `REDIS_PASSWORD`，未设置时用默认值。

---

## 七、遗留风险（本次未处理，需你决定）

| # | 问题 | 位置 | 建议 |
|---|---|---|---|
| 1 | MySQL 密码明文 | `application.yml` / `application-production.yml` | 改环境变量注入 |
| 2 | 邮箱授权码明文 | 同上 | 同上 |
| 3 | DeepSeek / 智谱 API Key 明文 | 同上 | 同上 |
| 4 | 旧密码 `wang123456` 残留在历史文档 | `docs/测试文档/`、`test-scripts/`、`Backend/备份/` | 历史报告保留原样即可，但**不要**再把 `Backend/备份/` 当作配置源使用 |
| 5 | 项目**没有 .git** | 仓库根目录 | 改错无法回滚，建议尽快 `git init` + 远程备份 |
| 6 | 3306 端口对公网开放 | 云安全组 | 收窄到白名单 IP |
| 7 | 宝塔面板自身可能有 Redis 插件在管 6379 | 宝塔面板 | 加固后确认面板插件未占用同一端口 |

---

## 八、附：本次改动的文件

```
deploy/redis/redis.conf          新增  生产配置
deploy/redis/redis.service       新增  systemd unit
deploy/redis/deploy-redis.sh     新增  一键部署 + 自检脚本
Backend/src/main/resources/application.yml            修改  注释更新 + timeout
Backend/src/main/resources/application-production.yml 修改  换用强密钥
Backend/src/main/resources/*.bak-20261206-redispass   新增  改前备份
```
