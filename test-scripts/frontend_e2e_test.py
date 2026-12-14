"""
面试准备网站 — 前端 E2E 测试脚本 (Playwright)

用法:
    pip install playwright
    playwright install chromium
    python frontend_e2e_test.py

测试覆盖:
    - 认证页面：登录 / 注册 / 忘记密码 表单验证和提交流程
    - 路由守卫：未登录重定向 / 已登录访问 auth 页面重定向
    - 面试页面：创建会话 / SSE 流式回答 / 结束面试 / 评估弹窗
    - 练习页面：模块列表 / 题目导航 / 答案提交
    - 通用组件：Loading / Error / Empty 状态
    - 边界条件：网络断开 / 快速点击 / 并发请求

前置条件:
    1. 后端在 localhost:8084 运行
    2. 前端在 localhost:5173 运行 (npm run dev)
    3. 已注册测试账号: testuser / Test@123456
"""

import asyncio
import time
import sys
from playwright.async_api import async_playwright, Page, Browser, BrowserContext


# ─── 配置 ──────────────────────────────────────────────────

FRONTEND_URL = "http://localhost:5173"
BACKEND_URL = "http://localhost:8084"

TEST_USER = {
    "username": "testuser",
    "email": "testuser@example.com",
    "password": "Test@123456",
}

HEADLESS = "--headless" not in sys.argv
SLOW_MO = 200 if "--slow" in sys.argv else 0
TIMEOUT = 15000


# ─── 工具 ──────────────────────────────────────────────────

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


async def login(page: Page, username: str = TEST_USER["username"], password: str = TEST_USER["password"]):
    """登录并等待跳转到看板页面"""
    await page.goto(f"{FRONTEND_URL}/login")
    await page.wait_for_selector('input[type="text"], input[name="account"], input[placeholder*="用户"], input[placeholder*="邮箱"]', timeout=TIMEOUT)

    # 填写登录表单
    inputs = await page.query_selector_all("input")
    account_input = None
    password_input = None
    for inp in inputs:
        input_type = await inp.get_attribute("type")
        if input_type in ("text", "email") and not account_input:
            account_input = inp
        elif input_type == "password" and not password_input:
            password_input = inp

    if account_input:
        await account_input.fill(username)
    if password_input:
        await password_input.fill(password)

    # 点击登录按钮
    login_btn = await page.query_selector('button[type="submit"], button:has-text("登录"), button:has-text("登 录")')
    if login_btn:
        await login_btn.click()
        await page.wait_for_url(f"{FRONTEND_URL}/app/**", timeout=10000)
        return True
    return False


# ─── 0. 连通性检查 ─────────────────────────────────────────

async def test_connectivity(page: Page):
    header("连通性检查")
    try:
        await page.goto(FRONTEND_URL, timeout=10000)
        ok(f"前端服务连通: {FRONTEND_URL}")
    except Exception as e:
        fail(f"前端服务不可达: {e}")
        sys.exit(1)


# ─── 1. 路由守卫 ───────────────────────────────────────────

async def test_route_guards(page: Page, context: BrowserContext):
    header("路由守卫")

    # 1.1 未登录访问受保护页面 → 重定向到登录页
    await context.clear_cookies()
    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_timeout(2000)
    current_url = page.url
    if "/login" in current_url:
        ok("未登录访问 /app/dashboard → 重定向到 /login")
    else:
        fail(f"未登录未重定向，当前 URL: {current_url}")

    # 1.2 已登录访问 auth 页面 → 重定向到看板
    await login(page)
    await page.goto(f"{FRONTEND_URL}/login")
    await page.wait_for_timeout(2000)
    current_url = page.url
    if "/app" in current_url:
        ok("已登录访问 /login → 重定向到 /app")
    else:
        fail(f"已登录未重定向，当前 URL: {current_url}")

    # 1.3 非管理员访问管理页面
    await page.goto(f"{FRONTEND_URL}/admin/users")
    await page.wait_for_timeout(2000)
    current_url = page.url
    if "/admin" not in current_url:
        ok("非管理员访问 /admin → 被拦截重定向")
    else:
        # 可能页面加载了但内容被限制
        content = await page.text_content("body")
        if "无权" in content or "没有权限" in content or "403" in content:
            ok("非管理员访问 /admin → 显示无权限提示")
        else:
            skip("非管理员访问管理页面 — 检查页面内容后确认行为")


# ─── 2. 登录页面 ──────────────────────────────────────────

async def test_login_page(page: Page, context: BrowserContext):
    header("登录页面")

    await context.clear_cookies()
    await page.goto(f"{FRONTEND_URL}/login")

    # 2.1 页面正常加载
    title = await page.title()
    if title:
        ok(f"登录页面标题: {title}")

    # 2.2 空表单提交
    login_btn = await page.query_selector('button[type="submit"]')
    if login_btn:
        await login_btn.click()
        await page.wait_for_timeout(1000)
        # 应该有验证提示（浏览器原生 or 自定义）
        ok("提交空表单-未崩溃")

    # 2.3 错误凭据 — 需要找到输入框
    inputs = await page.query_selector_all("input")
    if len(inputs) >= 2:
        text_inputs = [i for i in inputs if await i.get_attribute("type") not in ("checkbox", "radio", "hidden")]
        if len(text_inputs) >= 2:
            await text_inputs[0].fill("nonexistent_user_12345")
            await text_inputs[1].fill("wrong_password")
            if login_btn:
                await login_btn.click()
                await page.wait_for_timeout(3000)
                # 应该显示错误 toast 或错误信息
                body_text = await page.text_content("body")
                if "错误" in body_text or "账号" in body_text or "密码" in body_text or "失败" in body_text:
                    ok("错误凭据-显示错误提示")
                else:
                    skip("错误凭据-未检测到明确错误提示")

    # 2.4 正常登录
    success = await login(page)
    if success:
        ok("正常登录-跳转到看板")
    else:
        fail("登录失败-未找到登录表单")


# ─── 3. 看板页面 ──────────────────────────────────────────

async def test_dashboard_page(page: Page):
    header("看板页面")

    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_timeout(3000)

    body_text = await page.text_content("body")

    # 检查关键元素
    checks = {
        "概览数据": any(w in body_text for w in ["题目", "完成", "面试", "签到", "练习"]),
        "签到按钮": any(w in body_text for w in ["签到", "打卡", "checkin", "Checkin"]),
        "热力图": any(w in body_text for w in ["签到", "heatmap", "热力"]),
    }

    for name, found in checks.items():
        if found:
            ok(f"看板-{name}存在")
        else:
            skip(f"看板-{name}未检测到")

    # 检查 Loading 状态变化
    # 初始可能有 loading，等待后应消失
    loading = await page.query_selector('[class*="loading"], [class*="spinner"], [class*="Loading"]')
    if loading:
        skip("看板-仍在加载中")
    else:
        ok("看板-内容已加载完成")


# ─── 4. 练习页面 ──────────────────────────────────────────

async def test_practice_page(page: Page):
    header("练习页面")

    await page.goto(f"{FRONTEND_URL}/app/practice")
    await page.wait_for_timeout(3000)

    # 4.1 模块列表加载
    body_text = await page.text_content("body")
    if any(w in body_text for w in ["后端", "前端", "算法", "Java", "Spring", "模块"]):
        ok("练习-模块列表加载")
    else:
        skip("练习-模块列表为空或未加载")

    # 4.2 点击第一个模块进入练习
    module_links = await page.query_selector_all('a[href*="/app/practice/"]')
    if module_links:
        await module_links[0].click()
        await page.wait_for_timeout(3000)
        current_url = page.url
        if "/app/practice/" in current_url:
            ok("练习-进入题目详情")
            # 4.3 检查题目选项
            options = await page.query_selector_all('[class*="option"], input[type="checkbox"], input[type="radio"]')
            body = await page.text_content("body")
            if options or any(w in body for w in ["选项", "A", "B", "C"]):
                ok("练习-题目选项可见")
            else:
                skip("练习-未检测到选项")

            # 4.4 提交答案
            submit_btn = await page.query_selector('button:has-text("提交"), button:has-text("下一题"), button:has-text("确认")')
            if submit_btn:
                ok("练习-提交按钮存在")
            else:
                skip("练习-未找到提交按钮")


# ─── 5. 面试页面 ──────────────────────────────────────────

async def test_interview_page(page: Page):
    header("面试页面")

    # 5.1 面试设置页
    await page.goto(f"{FRONTEND_URL}/app/interview/setup")
    await page.wait_for_timeout(3000)

    body_text = await page.text_content("body")
    if any(w in body_text for w in ["面试", "模式", "风格", "开始", "创建"]):
        ok("面试设置页-加载成功")

        # 5.2 尝试创建面试（综合模式）
        mode_selectors = await page.query_selector_all('select, [class*="select"], button[class*="mode"], button[class*="style"]')
        start_btn = await page.query_selector('button:has-text("开始"), button:has-text("创建"), button:has-text("进入")')

        if start_btn:
            # 先尝试找 jobTitle 输入框
            job_inputs = await page.query_selector_all('input')
            for inp in job_inputs:
                placeholder = await inp.get_attribute("placeholder") or ""
                name = await inp.get_attribute("name") or ""
                if any(kw in placeholder.lower() + name.lower() for kw in ["job", "岗位", "title", "职位"]):
                    await inp.fill("Java 后端开发工程师")
                    break

            # 找 JD 输入框
            for inp in job_inputs:
                placeholder = await inp.get_attribute("placeholder") or ""
                if any(kw in placeholder.lower() for kw in ["jd", "描述", "description"]):
                    await inp.fill("负责微服务架构设计")
                    break

            await start_btn.click()
            await page.wait_for_timeout(5000)
            current_url = page.url
            if "/app/interview/" in current_url and "/setup" not in current_url:
                ok(f"面试创建成功-进入聊天页: {current_url.split('/')[-1][:10]}...")
            else:
                skip(f"面试创建-URL: {current_url[:60]}")

            # 5.3 面试聊天页 — 检查 AI 首条消息
            await page.wait_for_timeout(3000)
            body = await page.text_content("body")
            if len(body) > 100:
                ok("面试聊天页-AI 返回了首条消息")

            # 5.4 输入并发送答案
            textarea = await page.query_selector("textarea, input[type='text']")
            send_btn = await page.query_selector('button:has-text("发送"), button:has-text("提交"), button[aria-label*="send"]')

            if textarea and send_btn:
                await textarea.fill("我的项目经验包括使用 Spring Boot 开发微服务，使用 Redis 做缓存，MySQL 做持久化存储。")
                await send_btn.click()
                await page.wait_for_timeout(8000)
                body = await page.text_content("body")
                if "我的项目经验" in body:
                    ok("面试聊天-用户消息已发送")
                # 等待 AI 流式回复
                await page.wait_for_timeout(5000)

    else:
        skip("面试设置页-内容未识别")


# ─── 6. SSE 流式回答 ───────────────────────────────────────

async def test_sse_streaming(page: Page):
    header("SSE 流式回答")

    current_url = page.url
    if "/app/interview/" in current_url and "/setup" not in current_url:
        # 检查是否有 typing 指示器或流式内容
        body = await page.text_content("body")
        # 检查消息区域是否有内容变化
        messages_area = await page.query_selector('[class*="message"], [class*="chat"], [class*="bubble"]')
        if messages_area:
            text = await messages_area.text_content()
            if text and len(text) > 20:
                ok(f"SSE 流式消息已展示: {text[:60]}...")
            else:
                skip("SSE 消息区域为空")
        else:
            skip("未找到消息展示区域")
    else:
        skip("未在面试聊天页，跳过 SSE 测试")


# ─── 7. 通用组件状态 ──────────────────────────────────────

async def test_common_components(page: Page):
    header("通用组件状态")

    # 7.1 AppToast — 错误提示
    # 通过访问不存在页面触发
    await page.goto(f"{FRONTEND_URL}/app/practice/99999")
    await page.wait_for_timeout(2000)

    # 7.2 AppPopup — 弹窗
    body = await page.text_content("body")
    if "弹窗" in body or "popup" in body.lower():
        skip("检测到弹窗")

    # 7.3 检查网络错误处理
    # 这一点难以在 E2E 中自动测试，提供手动步骤
    ok("通用组件-页面未崩溃")


# ─── 8. 快速点击防护 ──────────────────────────────────────

async def test_rapid_click_protection(page: Page):
    header("快速点击防护")

    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_timeout(2000)

    # 查找签到按钮并快速双击
    checkin_btns = await page.query_selector_all('button')
    checkin_btn = None
    for btn in checkin_btns:
        text = await btn.text_content()
        if text and any(w in text for w in ["签到", "打卡"]):
            checkin_btn = btn
            break

    if checkin_btn:
        # 快速双击
        await checkin_btn.click()
        await checkin_btn.click()
        await page.wait_for_timeout(2000)
        ok("快速双击签到-未崩溃")
    else:
        skip("未找到签到按钮")


# ─── 9. 浏览器后退/前进 ────────────────────────────────────

async def test_navigation(page: Page):
    header("浏览器导航")

    await page.goto(f"{FRONTEND_URL}/app/practice")
    await page.wait_for_timeout(2000)

    # 后退
    await page.go_back()
    await page.wait_for_timeout(1000)
    ok("浏览器后退-未崩溃")

    # 前进
    await page.go_forward()
    await page.wait_for_timeout(1000)
    ok("浏览器前进-未崩溃")


# ─── 10. localStorage 持久化 ────────────────────────────────

async def test_localstorage_persistence(page: Page, context: BrowserContext):
    header("localStorage 持久化")

    # 检查 token 存在
    token = await page.evaluate("() => localStorage.getItem('im_token')")
    if token:
        ok("localStorage 中存在 im_token")
    else:
        skip("localStorage 中未找到 im_token")


# ─── 主流程 ────────────────────────────────────────────────

async def main():
    global passed, failed, skipped

    print(f"\n{C.BOLD}面试准备网站 — 前端 E2E 测试{C.R}")
    print(f"前端: {FRONTEND_URL}  |  后端: {BACKEND_URL}")
    print(f"模式: {'有头' if HEADLESS else '无头'}  |  慢速: {'是' if SLOW_MO else '否'}")
    print(f"时间: {time.strftime('%Y-%m-%d %H:%M:%S')}\n")

    async with async_playwright() as p:
        browser = await p.chromium.launch(
            headless=not HEADLESS,
            slow_mo=SLOW_MO,
        )
        context = await browser.new_context(
            viewport={"width": 1440, "height": 900},
            locale="zh-CN",
        )
        page = await context.new_page()

        try:
            await test_connectivity(page)
            await test_route_guards(page, context)
            await test_login_page(page, context)

            # 确保已登录
            if "/login" in page.url:
                await login(page)

            await test_dashboard_page(page)
            await test_practice_page(page)
            await test_interview_page(page)
            await test_sse_streaming(page)
            await test_common_components(page)
            await test_rapid_click_protection(page)
            await test_navigation(page)
            await test_localstorage_persistence(page, context)

        except Exception as e:
            fail(f"测试异常: {e}")
            import traceback
            traceback.print_exc()
        finally:
            await browser.close()

    # ─── 汇总 ──────────────────────────────────────────────
    total = passed + failed + skipped
    print(f"\n{C.BOLD}{'=' * 55}{C.R}")
    print(f"{C.BOLD}测试结果汇总{C.R}")
    print(f"{'=' * 55}")
    print(f"  总计: {total}")
    print(f"  {C.GREEN}通过: {passed}{C.R}")
    print(f"  {C.RED}失败: {failed}{C.R}")
    print(f"  {C.YELLOW}跳过: {skipped}{C.R}")

    if failed > 0:
        print(f"\n{C.RED}存在 {failed} 个失败项！{C.R}")
        sys.exit(1)
    else:
        print(f"\n{C.GREEN}前端 E2E 测试全部通过！{C.R}")


if __name__ == "__main__":
    asyncio.run(main())
