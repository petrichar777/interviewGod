# API 并发性能测试报告

> 测试日期: 2026-06-01  
> 测试环境: 本地开发机 (Spring Boot 3.3.5, Tomcat默认线程池, HikariCP 默认10连接, 远程MySQL+Redis)  
> 测试工具: Node.js 自定义压测脚本 (`test/api-concurrency.mjs`, `test/api-benchmark.mjs`)  

---

## 1. 测试概览

对全部 8 个模块 34 个 API 端点进行了以下测试：

| 测试类型 | 说明 | 结果 |
|---------|------|------|
| 冒烟测试 | 20 个功能用例，验证所有核心接口可用性 | 16通过 / 0失败 / 4跳过 |
| 响应速度基准 | 单请求延迟测量，标记慢查询 | 平均 418ms，发现 5 个 >500ms 接口 |
| 并发压力测试 | 10/30/60 并发，7 种场景 | 60并发读全通过，写接口 38.3% 失败 |

---

## 2. 并发压力测试详细结果

### 2.1 读接口 — 全部稳定

| 场景 | 10并发 P95 | 30并发 P95 | 60并发 P95 | 退化(10→60) | 60并发成功率 |
|------|-----------|-----------|-----------|-------------|-------------|
| Dashboard 概览 | 278ms | 467ms | 798ms | 2.87x | 100% |
| 题库模块列表 | 220ms | 535ms | 1010ms | 4.59x | 100% |
| 用户信息 | 136ms | 367ms | 731ms | 5.38x | 100% |
| 错题列表 | 86ms | 166ms | 274ms | 3.19x | 100% |
| 面试报告列表 | 90ms | 281ms | 483ms | 5.37x | 100% |
| 混合读场景 | 215ms | 455ms | 660ms | 3.07x | 100% |

**结论**: 读接口在 60 并发下零错误，表现稳定。延迟上升主要是 HikariCP 连接池排队等待(默认10连接)，属于预期内的线性退化。

### 2.2 写接口 — 签到严重瓶颈

| 场景 | 10并发 P95 | 30并发 P95 | 60并发 P95 | 60并发成功率 |
|------|-----------|-----------|-----------|-------------|
| **签到 POST /checkin** | 915ms | **2628ms** | **12893ms** | **61.7%** |

**60 并发下 23 个请求返回 HTTP 500**，后端日志显示两类错误：

#### 错误 1: HikariCP 连接池耗尽 (主要)

```
HikariPool-1 - Connection is not available, request timed out after 5005ms
(total=10, active=10, idle=0, waiting=0)
```

**根因**: HikariCP 默认 `maximumPoolSize=10`，60 个并发签到请求同时需要数据库连接，10 个拿到连接的请求正常执行，其余 50 个等待超时(5s)后抛异常。

#### 错误 2: Redis 连接超时 (次要)

```
RedisConnectionFailureException: Unable to connect to Redis
connection timed out after 10000 ms: /106.53.9.56:6379
```

**根因**: 签到服务采用 Redis BITMAP + MySQL 双写模式。高并发下远程 Redis 连接数暴增，Lettuce 客户端默认连接池不足以应对，部分连接超时。

### 2.3 单请求慢查询

| 接口 | 响应时间 | 慢的原因分析 |
|------|---------|-------------|
| 签到 POST /checkin | 947.6ms | Redis BITMAP操作 + MySQL INSERT + 连续签到天数计算 |
| 练习模块列表 | 617.1ms | 16个模块的题目数量统计(每个模块一个 COUNT 查询) |
| Dashboard 概览 | 601.4ms | 聚合多个统计源(签到/错题/面试次数/练习进度) |
| 错题统计 | 567.6ms | Redis Set 操作 + MySQL 后备查询 |
| 登录 | 513.8ms | BCrypt 密码验证(CPU密集) + Sa-Token 会话创建 |

---

## 3. 瓶颈根因分析

```
┌─────────────────────────────────────────────────────────┐
│                    签到请求流程                           │
│                                                         │
│  60个并发请求 ──► Tomcat(200线程) ──► CheckinService     │
│                                          │              │
│                    ┌─────────────────────┼──────┐       │
│                    ▼                     ▼      ▼       │
│              Redis BITMAP           MySQL INSERT        │
│              SETBIT + BITFIELD      (获取连接)           │
│                    │                     │              │
│                    ▼                     ▼              │
│           远程Redis超时           HikariCP仅10连接       │
│           (网络延迟+连接数限制)     50个请求排队超时       │
│                    │                     │              │
│                    └──────┬──────────────┘              │
│                           ▼                             │
│                      HTTP 500                           │
└─────────────────────────────────────────────────────────┘
```

---

## 4. 优化建议 (按优先级)

### P0 — 签到接口高并发崩溃

| 方案 | 改动量 | 效果 |
|------|-------|------|
| HikariCP `maximumPoolSize` 从 10 → 30 | 1行配置 | 支撑 30+ 并发签到 |
| 签到改为先写 Redis 后异步落库 MySQL | ~50行 | 消除数据库连接竞争 |
| Lettuce 连接池配置 `max-active=20` | 3行配置 | 缓解 Redis 超时 |
| 签到增加本地缓存(当天已签到标记) | ~20行 | 重复签到直接返回,跳过DB |

### P1 — 单请求慢查询

| 接口 | 优化方案 |
|------|---------|
| 练习模块列表 | 一次性查询所有模块的题目数量(JOIN + GROUP BY)，替代 N+1 查询 |
| Dashboard 概览 | 聚合数据加 Redis 缓存(30s TTL)，避免每次实时计算 |
| 错题统计 | 优先读 Redis，MySQL 查询加索引 |
| 登录 | 已正常(BCrypt 本身耗时)，可考虑加验证码限流 |

### P2 — 连接池配置

当前 application.yml 缺少以下配置，建议补充:

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 30       # 默认10 → 30
      minimum-idle: 5             # 默认10 → 5, 减少空闲连接
  data:
    redis:
      lettuce:
        pool:
          max-active: 20          # 最大活跃连接
          max-idle: 10            # 最大空闲连接
          min-idle: 5             # 最小空闲连接
          max-wait: 3000ms        # 获取连接最大等待时间
```

---

## 5. 测试脚本使用说明

```bash
# 冒烟测试 (每次部署前运行)
node test/api-smoke.mjs
node test/api-smoke.mjs --verbose     # 显示详细请求/响应

# 响应速度基准测试
node test/api-benchmark.mjs
node test/api-benchmark.mjs --rounds 3          # 3轮取平均
node test/api-benchmark.mjs --endpoint /api/dashboard/summary  # 单接口

# 并发压力测试
node test/api-concurrency.mjs --quick           # 快速 (5, 20)
node test/api-concurrency.mjs --level 10,30,60  # 自定义并发级别
node test/api-concurrency.mjs --endpoint /api/dashboard/summary  # 单接口

# 自定义测试用户
TEST_ACCOUNT=mytest TEST_PASSWORD=mypass node test/api-smoke.mjs
BASE_URL=http://prod-server:8080 node test/api-benchmark.mjs
```
