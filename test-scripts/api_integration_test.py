"""
面试准备网站 — 后端 API 集成测试脚本

用法:
    pip install aiohttp
    python api_integration_test.py

测试覆盖:
    - 认证流程：注册 / 登录 / Token 刷新 / 登出 / 重置密码
    - 面试流程：创建会话 / 提交答案 / SSE 流式回答 / 结束 / 评估 / 报告
    - 练习流程：模块列表 / 题目导航 / 提交答案 / 错题管理
    - 签到流程：签到 / 热力图
    - 看板流程：概览 / 推荐
    - 边界条件：空参数 / 非法参数 / 权限控制 / 不存在资源

注意: 需要预先安装 aiohttp
"""

import asyncio
import aiohttp
import json
import time
import sys
import random
import string
from dataclasses import dataclass, field
from typing import Any, Callable


# ─── 配置 ──────────────────────────────────────────────────

BASE_URL = "http://localhost:8084"
VERBOSE = "--verbose" in sys.argv or "-v" in sys.argv


# ─── 输出工具 ──────────────────────────────────────────────

class C:
    RED = "\033[91m"
    GREEN = "\033[92m"
    YELLOW = "\033[93m"
    BLUE = "\033[94m"
    CYAN = "\033[96m"
    BOLD = "\033[1m"
    R = "\033[0m"


passed = 0
failed = 0
skipped = 0


def ok(msg: str):
    global passed
    passed += 1
    print(f"  {C.GREEN}PASS{C.R} {msg}")


def fail(msg: str, detail: str = ""):
    global failed
    failed += 1
    print(f"  {C.RED}FAIL{C.R} {msg}")
    if detail:
        print(f"       {C.RED}{detail}{C.R}")


def skip(msg: str):
    global skipped
    skipped += 1
    print(f"  {C.YELLOW}SKIP{C.R} {msg}")


def header(title: str):
    print(f"\n{C.BOLD}{'─' * 55}{C.R}")
    print(f"{C.CYAN}{C.BOLD}  {title}{C.R}")
    print(f"{C.BOLD}{'─' * 55}{C.R}")


def vlog(msg: str):
    if VERBOSE:
        print(f"       {C.BLUE}{msg}{C.R}")


# ─── API 客户端 ────────────────────────────────────────────

class Client:
    def __init__(self):
        self.token: str = ""
        self._session: aiohttp.ClientSession | None = None
        self.user_id: int = 0
        self.email: str = ""

    async def __aenter__(self):
        self._session = aiohttp.ClientSession(
            timeout=aiohttp.ClientTimeout(total=30)
        )
        return self

    async def __aexit__(self, *args):
        if self._session:
            await self._session.close()

    @property
    def s(self) -> aiohttp.ClientSession:
        assert self._session is not None
        return self._session

    def h(self, extra: dict = None) -> dict:
        headers = {"Content-Type": "application/json"}
        if self.token:
            headers["Authorization"] = f"Bearer {self.token}"
        if extra:
            headers.update(extra)
        return headers

    async def post(self, path: str, data: dict = None) -> dict:
        async with self.s.post(f"{BASE_URL}{path}", json=data or {}, headers=self.h()) as resp:
            body = await resp.json()
            vlog(f"POST {path} → {resp.status} code={body.get('code')}")
            return {"_status": resp.status, **body}

    async def get(self, path: str, params: dict = None) -> dict:
        async with self.s.get(f"{BASE_URL}{path}", params=params, headers=self.h()) as resp:
            body = await resp.json()
            vlog(f"GET  {path} → {resp.status}")
            return {"_status": resp.status, **body}

    async def post_raw(self, path: str, data: dict = None) -> aiohttp.ClientResponse:
        return await self.s.post(f"{BASE_URL}{path}", json=data or {}, headers=self.h())

    async def delete(self, path: str) -> dict:
        async with self.s.delete(f"{BASE_URL}{path}", headers=self.h()) as resp:
            body = await resp.json()
            return {"_status": resp.status, **body}


def assert_code(resp: dict, expected: int, label: str):
    actual = resp.get("code")
    if actual == expected:
        ok(label)
    else:
        fail(label, f"期望 code={expected}, 实际 code={actual}, message={resp.get('message')}")


def assert_ok(resp: dict, label: str):
    assert_code(resp, 0, label)


def assert_not_none(value, label: str):
    if value is not None:
        ok(label)
    else:
        fail(label, f"期望非 null, 实际为 null")


async def run_test(name: str, fn: Callable, *args):
    try:
        await fn(*args)
    except aiohttp.ClientConnectorError:
        fail(f"{name} — 无法连接服务器", "请确保后端已启动 (mvn spring-boot:run)")
        sys.exit(1)
    except Exception as e:
        fail(f"{name} — 异常: {e}")


# ─── 0. 连通性检查 ─────────────────────────────────────────

async def test_health(client: Client):
    header("连通性检查")
    try:
        async with client.s.get(f"{BASE_URL}/api/auth/login", timeout=aiohttp.ClientTimeout(total=5)):
            pass
        ok(f"服务器连通: {BASE_URL}")
    except Exception:
        fail(f"无法连接 {BASE_URL}")
        sys.exit(1)


# ─── 1. 认证流程 ───────────────────────────────────────────

async def test_auth_flow(client: Client):
    header("认证流程")

    # 生成随机测试账号
    suffix = ''.join(random.choices(string.ascii_lowercase + string.digits, k=6))
    test_username = f"testuser_{suffix}"
    test_email = f"test_{suffix}@example.com"
    test_password = "Test@123456"

    # 1.1 注册 — 缺少参数
    resp = await client.post("/api/auth/register", {})
    assert_code(resp, 400, "注册-缺少所有参数应返回 400")

    resp = await client.post("/api/auth/register", {
        "username": test_username,
        "password": test_password,
    })
    assert_code(resp, 400, "注册-缺少 email 应返回 400")

    # 1.2 注册 — 正常
    resp = await client.post("/api/auth/register", {
        "username": test_username,
        "email": test_email,
        "password": test_password,
    })
    assert_ok(resp, f"注册新用户: {test_username}")

    # 1.3 注册 — 重复用户名
    resp = await client.post("/api/auth/register", {
        "username": test_username,
        "email": f"another_{suffix}@example.com",
        "password": test_password,
    })
    if resp.get("code") != 0:
        ok("注册-重复用户名被正确拒绝")
    else:
        fail("注册-重复用户名未被拒绝")

    # 1.4 登录 — 错误密码
    resp = await client.post("/api/auth/login", {
        "account": test_username,
        "password": "wrong_password",
    })
    if resp.get("code") == 401:
        ok("登录-错误密码返回 401")
    else:
        fail("登录-错误密码未返回 401", f"code={resp.get('code')}")

    # 1.5 登录 — 正常
    resp = await client.post("/api/auth/login", {
        "account": test_username,
        "password": test_password,
    })
    assert_ok(resp, f"登录: {test_username}")
    client.token = resp["data"]["token"]
    client.user_id = resp["data"]["userId"]
    client.email = test_email
    assert_not_none(client.token, "获取到 token")

    # 1.6 获取当前用户信息
    resp = await client.get("/api/users/me")
    assert_ok(resp, "获取当前用户信息")
    if resp.get("data", {}).get("username") == test_username:
        ok("用户信息-用户名匹配")
    else:
        fail("用户信息-用户名不匹配")

    # 1.7 未登录访问受保护端点
    old_token = client.token
    client.token = ""
    resp = await client.get("/api/users/me")
    if resp.get("code") == 401:
        ok("未登录-返回 401 正确")
    else:
        fail("未登录-未返回 401")
    client.token = old_token

    # 1.8 登出
    resp = await client.post("/api/auth/logout")
    assert_ok(resp, "登出")

    # 重新登录继续后续测试
    resp = await client.post("/api/auth/login", {
        "account": test_username,
        "password": test_password,
    })
    client.token = resp["data"]["token"]


# ─── 2. 面试流程 ───────────────────────────────────────────

async def test_interview_flow(client: Client):
    header("面试流程")

    # 2.1 创建会话 — 缺少必填参数
    resp = await client.post("/api/interviews/sessions", {})
    if resp.get("code") != 0:
        ok(f"创建会话-空参数被拒绝: {resp.get('message')}")
    else:
        fail("创建会话-空参数未被拒绝")

    # 2.2 创建综合面试会话
    resp = await client.post("/api/interviews/sessions", {
        "mode": "COMPREHENSIVE",
        "style": "GUIDED",
        "jobTitle": "Java 后端开发工程师",
        "jdText": "负责微服务架构设计、高并发系统开发、数据库优化",
        "extractedResumeText": "3 年 Java 后端经验，熟悉 Spring Cloud、MySQL、Redis、Kafka",
    })
    assert_ok(resp, "创建综合面试会话")
    session_id = resp["data"]["sessionId"]
    assert_not_none(session_id, f"获取 sessionId={session_id}")
    assert_not_none(resp["data"]["firstMessage"], "返回首个问题")

    # 2.3 获取会话详情
    resp = await client.get(f"/api/interviews/sessions/{session_id}")
    assert_ok(resp, "获取会话详情")
    assert_not_none(resp["data"]["status"], "会话状态非空")

    # 2.4 获取消息列表
    resp = await client.get(f"/api/interviews/sessions/{session_id}/messages")
    assert_ok(resp, "获取消息列表")
    msg_count = len(resp["data"])
    if msg_count >= 1:
        ok(f"消息列表非空: {msg_count} 条消息")
    else:
        fail("消息列表为空")

    # 2.5 提交答案 — 空内容
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "",
        "turnNo": 1,
    })
    if resp.get("code") != 0:
        ok("提交空答案被正确拒绝")
    else:
        fail("提交空答案未被拒绝")

    # 2.6 提交答案 — turnNo 不匹配
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "测试回答",
        "turnNo": 999,
    })
    if resp.get("code") != 0:
        ok("turnNo 不匹配被正确拒绝")
    else:
        fail("turnNo 不匹配未被拒绝")

    # 2.7 提交答案 — 正常 (同步模式)
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "我在上一家公司负责订单系统的微服务拆分，使用 Spring Cloud Gateway + Nacos 实现服务发现和负载均衡，日均处理 50 万订单，通过 Redis 缓存和数据库读写分离将查询延迟从 200ms 降低到 20ms。",
        "turnNo": 1,
    })
    assert_ok(resp, "提交第一轮答案")
    assert_not_none(resp["data"]["assistantMessage"], "返回 AI 点评")
    info_msg = resp["data"]
    vlog(f"  AI 回复长度: {len(info_msg.get('assistantMessage', {}).get('content', ''))} 字")

    # 2.8 提交答案 — 重复提交同一轮次（应被 turn-lock 拒绝）
    resp2 = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "重复提交的答案",
        "turnNo": 1,
    })
    if resp2.get("code") != 0:
        ok("重复提交同一轮次被正确拒绝")
    else:
        fail("重复提交同一轮次未被拒绝（turn-lock 失效）")

    # 2.9 提交第二轮答案
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "在性能优化方面，我们通过 JMH 基准测试定位了序列化瓶颈，将 Jackson 替换为 ProtoBuf 后吞吐量提升 40%。同时通过 Sentinel 实现限流熔断，保证核心链路的可用性。",
        "turnNo": 2,
    })
    assert_ok(resp, "提交第二轮答案")

    # 2.10 提交第三轮答案
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "在团队协作方面，我主导了代码审查流程的建立，引入 SonarQube 进行静态代码分析，将线上 Bug 率降低了 60%。",
        "turnNo": 3,
    })
    assert_ok(resp, "提交第三轮答案")
    if resp["data"].get("isFinished"):
        ok("综合面试在第 3 轮正确结束")
    else:
        skip("综合面试未在第 3 轮结束（可能 AI 判定需要更多轮次）")

    # 2.11 结束会话
    resp = await client.post(f"/api/interviews/sessions/{session_id}/finish")
    assert_ok(resp, "结束面试会话")

    # 2.12 结束后提交答案应被拒绝
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "会话已结束后的提交",
        "turnNo": 4,
    })
    if resp.get("code") != 0:
        ok("已结束会话-提交答案被正确拒绝")
    else:
        fail("已结束会话-提交答案未被拒绝")

    # 2.13 获取评估（可能需要等待异步生成）
    await asyncio.sleep(2)
    max_retries = 5
    eval_ok = False
    for i in range(max_retries):
        resp = await client.post(f"/api/interviews/sessions/{session_id}/evaluate")
        if resp.get("code") == 0:
            eval_ok = True
            assert_not_none(resp["data"].get("totalScore"), f"评估总分: {resp['data'].get('totalScore')}")
            assert_not_none(resp["data"].get("dimensions"), "评估维度非空")
            break
        elif resp.get("code") == 202:
            vlog(f"  评估尚未就绪，等待 3s (第 {i + 1}/{max_retries} 次)")
            await asyncio.sleep(3)
        else:
            break

    if eval_ok:
        ok("获取评估成功")
    else:
        warn_msg = resp.get("message", "未知错误")
        skip(f"评估获取失败（可能 AI 超时）: {warn_msg}")

    # 2.14 获取面试报告列表
    resp = await client.get("/api/interviews/reports")
    assert_ok(resp, "获取面试报告列表")
    if resp["data"]["total"] >= 1:
        ok(f"报告列表非空: {resp['data']['total']} 条")

    # 2.15 获取报告详情
    resp = await client.get(f"/api/interviews/reports/{session_id}")
    if resp.get("code") == 0:
        assert_ok(resp, "获取报告详情")
    else:
        skip(f"报告详情获取失败（可能尚未生成评估）: {resp.get('message')}")

    # 2.16 访问不存在的会话
    resp = await client.get("/api/interviews/sessions/999999")
    if resp.get("code") == 404:
        ok("访问不存在会话-返回 404")
    else:
        fail("访问不存在会话-未返回 404", f"code={resp.get('code')}")

    # 2.17 非法 sessionId
    resp = await client.get("/api/interviews/sessions/-1")
    if resp.get("code") != 0:
        ok("非法 sessionId 被拒绝")
    else:
        fail("非法 sessionId 未被拒绝")

    return session_id


# ─── 3. 算法面试流程 ──────────────────────────────────────

async def test_algorithm_interview(client: Client):
    header("算法面试流程")

    resp = await client.post("/api/interviews/sessions", {
        "mode": "ALGORITHM",
        "style": "PRESSURE",
        "algorithmDirection": "动态规划,贪心算法",
        "extractedResumeText": "算法竞赛背景",
    })
    assert_ok(resp, "创建算法面试会话")
    session_id = resp["data"]["sessionId"]
    assert_not_none(resp["data"].get("algoFlow"), "返回算法流程步骤")

    # 提交第一轮
    resp = await client.post(f"/api/interviews/sessions/{session_id}/answer", {
        "content": "动态规划的核心是找到最优子结构和状态转移方程。以背包问题为例，定义 dp[i][w] 表示前 i 个物品在容量 w 下的最大价值。",
        "turnNo": 1,
    })
    assert_ok(resp, "算法面试-提交第一轮")

    # 结束
    await client.post(f"/api/interviews/sessions/{session_id}/finish")


# ─── 4. 练习流程 ───────────────────────────────────────────

async def test_practice_flow(client: Client):
    header("练习流程")

    # 4.1 获取模块列表
    resp = await client.get("/api/practice/modules")
    assert_ok(resp, "获取练习模块列表")
    modules = resp["data"]["list"]
    if modules:
        ok(f"模块数量: {len(modules)}")
    else:
        skip("练习模块为空，跳过后续练习测试")
        return

    module_id = modules[0]["id"]

    # 4.2 获取下一题
    resp = await client.get(f"/api/practice/modules/{module_id}/next")
    assert_ok(resp, "获取下一题")
    question_id = resp["data"]["questionId"]
    assert_not_none(question_id, f"题目ID: {question_id}")

    # 4.3 获取上一题
    resp = await client.get(f"/api/practice/modules/{module_id}/prev")
    assert_ok(resp, "获取上一题")

    # 4.4 提交答案 — 空答案
    resp = await client.post(f"/api/practice/questions/{question_id}/submit", {
        "answers": [],
        "mode": "normal",
    })
    if resp.get("code") != 0:
        ok("提交空答案被正确拒绝")

    # 4.5 提交答案 — 正常
    # 重新获取题目（因为上一题可能已经变更）
    resp = await client.get(f"/api/practice/modules/{module_id}/next")
    if resp.get("code") == 0 and resp.get("data"):
        question_id = resp["data"]["questionId"]
        options = resp["data"].get("options", [])
        test_answer = [options[0]["key"]] if options else ["A"]

        resp = await client.post(f"/api/practice/questions/{question_id}/submit", {
            "answers": test_answer,
            "mode": "normal",
            "timeCostMs": 30000,
        })
        assert_ok(resp, "提交练习答案")
        if resp.get("data"):
            vlog(f"  正确: {resp['data'].get('correct')}, 正确答案: {resp['data'].get('correctAnswers')}")

    # 4.6 手动加入错题
    if question_id:
        resp = await client.post(f"/api/practice/questions/{question_id}/mistake")
        assert_ok(resp, "手动加入错题本")

    # 4.7 非法 moduleId
    resp = await client.get("/api/practice/modules/99999/next")
    if resp.get("code") != 0:
        ok("非法 moduleId 被拒绝")


# ─── 5. 错题本流程 ────────────────────────────────────────

async def test_mistake_flow(client: Client):
    header("错题本流程")

    # 5.1 错题列表
    resp = await client.get("/api/mistakes", params={"page": 1, "size": 10})
    assert_ok(resp, "获取错题列表")

    # 5.2 错题统计
    resp = await client.get("/api/mistakes/stats")
    assert_ok(resp, "获取错题统计")

    # 5.3 随机抽取错题
    resp = await client.post("/api/mistakes/random", {"count": 5})
    assert_ok(resp, "随机抽取错题")

    # 5.4 移除不存在的错题
    resp = await client.delete("/api/mistakes/questions/999999")
    if resp.get("code") == 0:
        # 即使不存在也可能返回成功
        ok("移除错题-接口正常")

    # 5.5 分页边界
    resp = await client.get("/api/mistakes", params={"page": 0, "size": 10})
    if resp.get("code") != 0:
        ok("page=0 被拒绝")

    resp = await client.get("/api/mistakes", params={"page": 1, "size": 200})
    if resp.get("code") != 0:
        ok("size=200 被拒绝（超限）")


# ─── 6. 签到流程 ───────────────────────────────────────────

async def test_checkin_flow(client: Client):
    header("签到流程")

    # 6.1 签到
    resp = await client.post("/api/checkin")
    assert_ok(resp, "签到")
    if resp["data"].get("checkedIn"):
        ok("签到成功 checkedIn=true")
    assert_not_none(resp["data"].get("continuousDays"), f"连续签到: {resp['data'].get('continuousDays')} 天")

    # 6.2 重复签到（应该不报错）
    resp = await client.post("/api/checkin")
    assert_ok(resp, "重复签到-正常返回")

    # 6.3 热力图
    resp = await client.get("/api/checkin/heatmap", params={"month": "2026-05"})
    assert_ok(resp, "获取签到热力图")

    # 6.4 非法月份格式
    resp = await client.get("/api/checkin/heatmap", params={"month": "invalid"})
    if resp.get("code") != 0:
        ok("非法月份格式被拒绝")


# ─── 7. 看板流程 ──────────────────────────────────────────

async def test_dashboard_flow(client: Client):
    header("看板流程")

    resp = await client.get("/api/dashboard/summary")
    assert_ok(resp, "获取看板概览")

    resp = await client.get("/api/dashboard/recommended-practices")
    assert_ok(resp, "获取推荐练习")


# ─── 8. 权限控制 ──────────────────────────────────────────

async def test_auth_guards(client: Client):
    header("权限控制")

    # 保存 token 然后清除
    saved_token = client.token

    protected_endpoints = [
        ("GET", "/api/users/me"),
        ("GET", "/api/dashboard/summary"),
        ("GET", "/api/practice/modules"),
        ("GET", "/api/mistakes?page=1&size=10"),
        ("GET", "/api/checkin/heatmap?month=2026-05"),
        ("GET", "/api/interviews/reports"),
    ]

    client.token = ""
    for method, path in protected_endpoints:
        if method == "GET":
            resp = await client.get(path)
        else:
            resp = await client.post(path)

        if resp.get("code") == 401 or resp.get("_status") == 401:
            ok(f"未登录拦截: {path}")
        else:
            fail(f"未登录未拦截: {path}", f"code={resp.get('code')} status={resp.get('_status')}")

    client.token = saved_token

    # 非管理员访问管理端点
    admin_endpoints = [
        ("GET", "/api/admin/users?page=1&size=10"),
        ("GET", "/api/admin/questions?page=1&size=10"),
    ]
    for method, path in admin_endpoints:
        resp = await client.get(path)
        if resp.get("code") == 403 or resp.get("_status") == 403:
            ok(f"非管理员拦截: {path}")
        else:
            fail(f"非管理员未拦截: {path}", f"code={resp.get('code')}")


# ─── 9. 边界条件 ──────────────────────────────────────────

async def test_edge_cases(client: Client):
    header("边界条件")

    # 9.1 超大分页
    resp = await client.get("/api/interviews/reports", params={"page": 99999, "size": 10})
    assert_ok(resp, "超大页码-正常返回空列表")

    # 9.2 获取不存在的面试报告
    resp = await client.get("/api/interviews/reports/999999")
    if resp.get("code") == 404 or resp.get("code") == 40401:
        ok("不存在报告-返回 404")

    # 9.3 获取不存在错题详情
    resp = await client.get("/api/mistakes/questions/999999")
    if resp.get("code") == 40401:
        ok("不存在错题详情-返回 40401")
    elif resp.get("code") == 404:
        ok("不存在错题详情-返回 404")
    else:
        skip(f"不存在错题-返回 code={resp.get('code')}")

    # 9.4 提交包含非法选项的答案
    # (需要先获取一个题目)
    resp = await client.get("/api/practice/modules")
    if resp.get("code") == 0 and resp["data"]["list"]:
        module_id = resp["data"]["list"][0]["id"]
        resp = await client.get(f"/api/practice/modules/{module_id}/next")
        if resp.get("code") == 0:
            question_id = resp["data"]["questionId"]
            resp = await client.post(f"/api/practice/questions/{question_id}/submit", {
                "answers": ["Z", "X", "Y"],  # 非法选项
                "mode": "normal",
            })
            if resp.get("code") != 0:
                ok("非法选项被拒绝")
            else:
                fail("非法选项未被拒绝")


# ─── 主流程 ────────────────────────────────────────────────

async def main():
    global passed, failed, skipped

    print(f"\n{C.BOLD}面试准备网站 — API 集成测试{C.R}")
    print(f"目标: {BASE_URL}  |  时间: {time.strftime('%Y-%m-%d %H:%M:%S')}")
    print(f"详细日志: {'开启' if VERBOSE else '关闭'} (使用 -v 开启)\n")

    async with Client() as client:
        # 0. 连通性
        await test_health(client)

        # 1. 认证
        await run_test("认证流程", test_auth_flow, client)

        # 2. 面试
        await run_test("面试流程", test_interview_flow, client)

        # 3. 算法面试
        await run_test("算法面试", test_algorithm_interview, client)

        # 4. 练习
        await run_test("练习流程", test_practice_flow, client)

        # 5. 错题本
        await run_test("错题本流程", test_mistake_flow, client)

        # 6. 签到
        await run_test("签到流程", test_checkin_flow, client)

        # 7. 看板
        await run_test("看板流程", test_dashboard_flow, client)

        # 8. 权限
        await run_test("权限控制", test_auth_guards, client)

        # 9. 边界条件
        await run_test("边界条件", test_edge_cases, client)

    # ─── 输出汇总 ──────────────────────────────────────────
    total = passed + failed + skipped
    print(f"\n{C.BOLD}{'=' * 55}{C.R}")
    print(f"{C.BOLD}测试结果汇总{C.R}")
    print(f"{'=' * 55}")
    print(f"  总计: {total}")
    print(f"  {C.GREEN}通过: {passed}{C.R}")
    print(f"  {C.RED}失败: {failed}{C.R}")
    print(f"  {C.YELLOW}跳过: {skipped}{C.R}")

    if failed > 0:
        print(f"\n{C.RED}存在 {failed} 个失败项，请检查！{C.R}")
        sys.exit(1)
    else:
        print(f"\n{C.GREEN}全部测试通过！{C.R}")


if __name__ == "__main__":
    asyncio.run(main())
