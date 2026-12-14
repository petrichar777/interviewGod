# 测试脚本使用说明

## 文件清单

| 文件 | 类型 | 说明 |
|------|------|------|
| `TEST_REPORT.md` | 测试报告 | **综合测试总结报告（测试结果 + 问题汇总）** |
| `BUG_ANALYSIS_REPORT.md` | 分析报告 | Bug / 并发 / 性能问题完整分析 |
| `sql_performance_analysis.sql` | SQL 脚本 | 索引检查、执行计划分析、优化建议 |
| `concurrency_test.py` | Python 测试 | 后端并发安全测试（8 个场景） |
| `api_integration_test.py` | Python 测试 | 后端 API 集成测试（9 个模块） |
| `frontend_e2e_test.py` | Python 测试 | 前端 Playwright E2E 测试（10 个场景） |

## 快速开始

### 1. 后端并发测试

```bash
pip install aiohttp
python test-scripts/concurrency_test.py
```

**测试场景:**
- 并发提交同一轮次答案 → 验证 turn-lock
- 并发结束面试 → 验证 finish-lock
- 每日面试限制 → 验证 Lua 原子操作
- 并发提交练习答案 → 验证 Redis/MySQL 一致性
- 并发签到 → 验证 SETBIT 原子性
- 并发获取评估 → 验证 eval-lock
- 轻量压力测试

### 2. 后端 API 集成测试

```bash
pip install aiohttp
python test-scripts/api_integration_test.py       # 正常模式
python test-scripts/api_integration_test.py -v    # 详细日志
```

**测试模块:**
- 认证流程（注册/登录/登出/权限）
- 面试流程（综合+算法模式）
- 练习流程（模块列表/题目导航/提交）
- 错题本流程
- 签到流程
- 看板流程
- 权限控制（未登录/非管理员）
- 边界条件

### 3. 前端 E2E 测试

```bash
pip install playwright
playwright install chromium
python test-scripts/frontend_e2e_test.py           # 有头模式
python test-scripts/frontend_e2e_test.py --headless # 无头模式
python test-scripts/frontend_e2e_test.py --slow     # 慢速模式
```

### 4. SQL 分析

```bash
mysql -h 106.53.9.56 -u <user> -p interviewmaster < test-scripts/sql_performance_analysis.sql
```

## 前置条件

1. 后端运行在 `localhost:8084`（`cd Backend && mvn spring-boot:run`）
2. 前端运行在 `localhost:5173`（`cd Front && npm run dev`）
3. Python 3.10+，安装对应依赖
4. 已注册测试账号（默认: testuser / Test@123456）

## 发现的关键问题

详见 `BUG_ANALYSIS_REPORT.md`，最重要的三个问题：

1. **P0** `streamAnswer()` 异常时锁未释放 → 轮次卡死 30s
2. **P0** `syncFinishedSessionToDatabase()` difficulty 硬编码错误 → 报告筛选错误
3. **P0** API Key / 密码硬编码 → 密钥泄露
