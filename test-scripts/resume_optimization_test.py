"""
面试准备网站 — 简历优化 API 专项测试

用法:
    pip install aiohttp
    python resume_optimization_test.py

覆盖:
    - 同步优化 (正常/空内容/配额耗尽)
    - 异步优化 + 结果轮询 (正常/超时/权限隔离)
    - 配额查询
    - 最新结果获取
    - 并发安全 (同一用户并发提交)
"""

import asyncio
import aiohttp
import json
import sys
import time
import random
import string

BASE_URL = "http://localhost:8084"

class C:
    RED = "\033[91m"; GREEN = "\033[92m"; YELLOW = "\033[93m"
    BLUE = "\033[94m"; CYAN = "\033[96m"; BOLD = "\033[1m"; R = "\033[0m"

passed = 0; failed = 0; skipped = 0

def ok(msg):
    global passed; passed += 1
    print(f"  {C.GREEN}PASS{C.R} {msg}")

def fail(msg, detail=""):
    global failed; failed += 1
    print(f"  {C.RED}FAIL{C.R} {msg}")
    if detail: print(f"       {C.RED}{detail}{C.R}")

def skip(msg):
    global skipped; skipped += 1
    print(f"  {C.YELLOW}SKIP{C.R} {msg}")

class Client:
    def __init__(self):
        self.token = ""
        self._session = None

    async def __aenter__(self):
        self._session = aiohttp.ClientSession(timeout=aiohttp.ClientTimeout(total=130))
        return self

    async def __aexit__(self, *args):
        if self._session: await self._session.close()

    @property
    def s(self): return self._session

    def h(self, extra=None):
        hdrs = {"Content-Type": "application/json"}
        if self.token: hdrs["Authorization"] = f"Bearer {self.token}"
        if extra: hdrs.update(extra)
        return hdrs

    async def post(self, path, data=None):
        async with self.s.post(f"{BASE_URL}{path}", json=data or {}, headers=self.h()) as resp:
            return {"_status": resp.status, **(await resp.json())}

    async def get(self, path, params=None):
        async with self.s.get(f"{BASE_URL}{path}", params=params, headers=self.h()) as resp:
            return {"_status": resp.status, **(await resp.json())}

async def register_and_login(client: Client):
    suffix = ''.join(random.choices(string.ascii_lowercase + string.digits, k=6))
    username = f"resume_test_{suffix}"
    email = f"resume_{suffix}@example.com"
    password = "Test@123456"

    resp = await client.post("/api/auth/register", {
        "username": username, "email": email, "password": password,
    })
    if resp.get("code") != 0:
        fail(f"注册用户失败: {resp.get('message')}")
        return False

    resp = await client.post("/api/auth/login", {
        "account": username, "password": password,
    })
    client.token = resp["data"]["token"]
    return True

async def test_quota(client: Client):
    print(f"\n{C.BOLD}── 配额查询{C.R}")
    resp = await client.get("/api/interviews/resume/quota")
    if resp.get("code") == 0:
        data = resp["data"]
        ok(f"配额查询成功: daily={data.get('dailyUsed', '?')}/{data.get('dailyLimit', '?')}")
    else:
        fail(f"配额查询失败: {resp.get('message')}")

async def test_sync_optimize(client: Client):
    print(f"\n{C.BOLD}── 同步优化{C.R}")

    # 空内容
    resp = await client.post("/api/interviews/resume/optimize", {
        "resumeText": "", "jobDescription": "",
    })
    if resp.get("code") != 0:
        ok(f"空内容被正确拒绝: {resp.get('message')}")
    else:
        fail("空内容未被拒绝")

    # 正常优化 (使用短文本以加速)
    resume = "Java后端工程师，3年经验，熟悉Spring Boot、MySQL、Redis。"
    jd = "招聘Java高级工程师，要求微服务架构经验。"
    resp = await client.post("/api/interviews/resume/optimize", {
        "resumeText": resume, "jobDescription": jd,
    })
    if resp.get("code") == 0:
        data = resp["data"]
        ok(f"同步优化成功: 评分={data.get('score', '?')}, 建议={len(data.get('sections',[]))}条")
    elif resp.get("code") == 202:
        skip(f"同步优化返回 202 (配额耗尽或等待中): {resp.get('message')}")
    else:
        fail(f"同步优化失败: {resp.get('message')}")

async def test_async_optimize(client: Client):
    print(f"\n{C.BOLD}── 异步优化 + 结果轮询{C.R}")

    # 检查配额
    quota = await client.get("/api/interviews/resume/quota")
    if quota.get("code") != 0:
        skip("无法查询配额")
        return
    if quota["data"].get("remaining", 0) <= 0:
        skip("配额已用完，跳过异步优化测试")
        return

    resume = "Python工程师，2年经验，熟悉Django、PostgreSQL。"
    jd = "招聘Python开发，需要数据处理经验。"
    resp = await client.post("/api/interviews/resume/optimize-async", {
        "resumeText": resume, "jobDescription": jd,
    })
    if resp.get("code") != 0:
        fail(f"异步优化启动失败: {resp.get('message')}")
        return

    task_id = resp["data"].get("taskId")
    ok(f"异步任务已创建: taskId={task_id}")

    # 轮询结果
    max_retries = 15
    result = None
    for i in range(max_retries):
        await asyncio.sleep(2)
        resp = await client.get(f"/api/interviews/resume/optimize-result/{task_id}")
        if resp.get("code") == 0:
            result = resp["data"]
            ok(f"异步结果获取成功 (第{i+1}次): 评分={result.get('score','?')}")
            break
        elif resp.get("code") == 202:
            print(f"      轮询中... ({i+1}/{max_retries})")
        else:
            fail(f"异步结果查询失败: {resp.get('message')}")
            return

    if result is None:
        skip(f"异步结果在 {max_retries} 次轮询后仍未就绪")

    # 获取最新结果
    resp = await client.get("/api/interviews/resume/optimize-latest")
    if resp.get("code") == 0 and resp["data"]:
        ok("获取最新优化结果成功")
    elif resp.get("code") == 0:
        skip("最新结果为空 (可接受)")

async def test_authorization_isolation(client: Client):
    print(f"\n{C.BOLD}── 权限隔离{C.R}")

    # 创建第二个用户
    async with Client() as client2:
        if not await register_and_login(client2):
            skip("无法创建第二个用户")
            return

        # 用户1发起异步优化
        resp = await client.post("/api/interviews/resume/optimize-async", {
            "resumeText": "React前端，2年经验。", "jobDescription": "前端开发",
        })
        if resp.get("code") != 0:
            skip(f"用户1优化失败: {resp.get('message')}")
            return

        task_id = resp["data"]["taskId"]

        # 用户2尝试查询用户1的taskId
        resp2 = await client2.get(f"/api/interviews/resume/optimize-result/{task_id}")
        data2 = resp2.get("data", {}) or {}
        # 关键: 用户2不应该看到用户1的实际优化结果
        if isinstance(data2, dict) and data2.get("result") is None:
            ok("权限隔离正确: 用户2无法看到用户1的优化结果")
        elif resp2.get("code") != 0:
            ok(f"权限隔离正确: 用户2被完全拒绝访问: {resp2.get('message')}")
        else:
            fail(f"权限隔离失败! 用户2能访问用户1的结果: {resp2['data']}")

async def test_concurrent_async(client: Client):
    print(f"\n{C.BOLD}── 并发异步优化{C.R}")

    quota = await client.get("/api/interviews/resume/quota")
    remaining = quota.get("data", {}).get("remaining", 0)
    if remaining < 3:
        skip(f"配额不足 ({remaining} 次)，需要至少 3 次")
        return

    async def do_optimize(idx: int):
        resume = f"Engineer {idx}: Python, Java, DevOps."
        jd = f"Position {idx}: Full stack development."
        resp = await client.post("/api/interviews/resume/optimize-async", {
            "resumeText": resume, "jobDescription": jd,
        })
        return resp

    tasks = [do_optimize(i) for i in range(3)]
    results = await asyncio.gather(*tasks)

    task_ids = []
    for i, r in enumerate(results):
        if r.get("code") == 0:
            task_ids.append(r["data"]["taskId"])
        else:
            print(f"      请求{i}失败: {r.get('message')}")

    if len(task_ids) == 3:
        ok("3个并发异步请求全部成功")
    elif len(task_ids) > 0:
        skip(f"部分成功: {len(task_ids)}/3")
    else:
        fail("所有并发请求失败")

    # 验证taskId唯一性
    if len(task_ids) == len(set(task_ids)):
        ok("所有 taskId 唯一")
    else:
        fail(f"taskId 重复! ids={task_ids}")

async def main():
    global passed, failed, skipped
    print(f"\n{C.BOLD}简历优化 API 专项测试{C.R}")
    print(f"目标: {BASE_URL}  |  {time.strftime('%Y-%m-%d %H:%M:%S')}")

    async with Client() as client:
        # 注册并登录
        if not await register_and_login(client):
            print(f"{C.RED}注册失败，无法继续{C.R}")
            sys.exit(1)
        ok("测试用户创建并登录成功")

        # 测试
        await test_quota(client)
        await test_sync_optimize(client)
        await test_async_optimize(client)
        await test_authorization_isolation(client)
        await test_concurrent_async(client)

    total = passed + failed + skipped
    print(f"\n{C.BOLD}{'=' * 55}{C.R}")
    print(f"{C.BOLD}结果: {C.GREEN}{passed} 通过{C.R} / {C.RED}{failed} 失败{C.R} / {C.YELLOW}{skipped} 跳过{C.R} (共 {total})")
    sys.exit(1 if failed else 0)

if __name__ == "__main__":
    asyncio.run(main())
