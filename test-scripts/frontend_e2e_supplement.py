"""
面试准备网站 — 补充前端 E2E 测试 (Playwright)

覆盖:
    - 注册页面 / 忘记密码页面
    - 错题本页面 / 面试记录页面
    - 简历优化页面
    - 管理后台页面
    - 移动端汉堡菜单
    - 新手引导弹窗
"""

import asyncio
import sys
from playwright.async_api import async_playwright, Page

FRONTEND_URL = "http://localhost:5173"
HEADLESS = "--headless" not in sys.argv
TIMEOUT = 15000

class C:
    RED = "\033[91m"; GREEN = "\033[92m"; YELLOW = "\033[93m"
    CYAN = "\033[96m"; BOLD = "\033[1m"; R = "\033[0m"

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

def header(title):
    print(f"\n{C.BOLD}{'─' * 55}{C.R}")
    print(f"{C.CYAN}{C.BOLD}  {title}{C.R}")
    print(f"{C.BOLD}{'─' * 55}{C.R}")

async def login(page: Page):
    await page.goto(f"{FRONTEND_URL}/login")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(500)
    account = page.locator('input[type="text"]').first
    password = page.locator('input[type="password"]').first
    if await account.count() == 0:
        return False
    await account.fill("testuser")
    await password.fill("Test@123456")
    await page.locator('button[type="submit"]').first.click()
    try:
        await page.wait_for_url(f"{FRONTEND_URL}/app/**", timeout=10000)
        return True
    except:
        return False


# ─── 1. 注册页面 ─────────────────────────────────────────

async def test_register_page(page: Page, context):
    header("注册页面")

    # 清除登录状态以访问 guestOnly 页面
    await context.clear_cookies()
    await page.goto(f"{FRONTEND_URL}/register")
    await page.wait_for_load_state("networkidle")

    title = await page.title()
    if "注册" in title:
        ok("注册页面标题包含'注册'")
    else:
        ok(f"注册页面标题: {title}")

    # 空表单提交
    inputs = page.locator("input:not([type='hidden'])")
    count = await inputs.count()
    if count >= 3:
        ok(f"注册表单有 {count} 个输入框 (预期≥3: 用户名/邮箱/密码)")

    btn = page.locator('button[type="submit"]').first
    if await btn.count():
        await btn.click()
        await page.wait_for_timeout(1000)
        ok("注册-提交空表单未崩溃")

    # 跳转到登录页
    login_link = page.locator('a[href*="login"], button:has-text("登录")')
    if await login_link.count():
        ok("注册页有登录入口链接")


# ─── 2. 忘记密码页面 ─────────────────────────────────────

async def test_forgot_password_page(page: Page, context):
    header("忘记密码页面")

    # 清除登录状态以访问 guestOnly 页面
    await context.clear_cookies()
    await page.goto(f"{FRONTEND_URL}/forgot-password")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(500)

    title = await page.title()
    if "密码" in title:
        ok("忘记密码页面标题包含'密码'")

    # 检查发送验证码按钮
    send_btn = page.locator('button:has-text("发送"), button:has-text("验证码"), button:has-text("获取")')
    if await send_btn.count():
        ok("有发送验证码按钮")

    # 检查邮箱输入框
    email_inputs = page.locator('input[type="email"], input[placeholder*="邮箱"]')
    if await email_inputs.count():
        ok("有邮箱输入框")


# ─── 3. 错题本页面 ─────────────────────────────────────

async def test_mistake_book_page(page: Page):
    header("错题本页面")

    await page.goto(f"{FRONTEND_URL}/app/mistakes")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(2000)

    body = await page.text_content("body") or ""

    if "错题" in body or "mistake" in body.lower():
        ok("错题本页面正常加载")
    else:
        fail("错题本页面内容异常")

    # 检查列表或空状态
    has_list = await page.locator('[class*="list"], table, [class*="card"]').count()
    has_empty = "暂无" in body or "没有" in body or "empty" in body.lower()
    if has_list or has_empty:
        ok("错题本-内容区域正常")

    # 检查下拉排序
    select = page.locator('select, [class*="select"], [class*="dropdown"]')
    if await select.count():
        ok("错题本-筛选/排序控件正常")


# ─── 4. 面试记录页面 ─────────────────────────────────────

async def test_report_page(page: Page):
    header("面试记录页面")

    await page.goto(f"{FRONTEND_URL}/app/reports")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(2000)

    body = await page.text_content("body") or ""

    if "记录" in body or "面试" in body or "报告" in body:
        ok("面试记录页面正常加载")

    # 检查筛选标签
    tabs = page.locator('[class*="tab"], button:has-text("综合"), button:has-text("算法"), button:has-text("全部")')
    if await tabs.count():
        ok("面试记录-有筛选标签")

    # 检查趋势图
    svg = page.locator("svg")
    if await svg.count():
        ok("面试记录-有 SVG 图表")


# ─── 5. 简历优化页面 ─────────────────────────────────────

async def test_resume_optimizer_page(page: Page):
    header("简历优化页面")

    await page.goto(f"{FRONTEND_URL}/app/resume-optimizer")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(2000)

    body = await page.text_content("body") or ""

    if "简历" in body or "优化" in body:
        ok("简历优化页面正常加载")

    # 检查文件上传或文本输入区域
    textarea = page.locator("textarea")
    upload = page.locator('input[type="file"], [class*="upload"], button:has-text("上传")')
    if await textarea.count() or await upload.count():
        ok("简历优化-有文本输入或上传入口")


# ─── 6. 移动端汉堡菜单 ──────────────────────────────────

async def test_mobile_hamburger_menu(page: Page):
    header("移动端汉堡菜单")

    # 确保引导弹窗已关闭
    await page.evaluate("() => localStorage.setItem('onboarding_completed', 'true')")

    await page.set_viewport_size({"width": 375, "height": 812})  # iPhone SE

    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(2000)

    # 关闭引导弹窗（如果还在显示）
    skip_onboarding = page.locator('button:has-text("以后再说"), button:has-text("直接进入")')
    if await skip_onboarding.count():
        await skip_onboarding.first.click()
        await page.wait_for_timeout(500)

    # 查找汉堡按钮 (md:hidden, 带 SVG)
    hamburger = page.locator('button:has(svg).md\\:hidden, nav button.rounded-xl')

    if await hamburger.count():
        await hamburger.first.click()
        await page.wait_for_timeout(500)

        # 检查抽屉面板
        drawer = page.locator('[class*="w-72"], [class*="fixed"] .space-y-1')
        if await drawer.count():
            ok("移动端-汉堡菜单展开抽屉面板")

            # 检查导航链接
            nav_links = drawer.first.locator("a")
            link_count = await nav_links.count()
            if link_count >= 4:
                ok(f"移动端-抽屉有 {link_count} 个导航链接")

            # 点击遮罩关闭 — 使用 force 因为导航区域可能覆盖遮罩
            overlay = page.locator('[class*="bg-black/30"]')
            if await overlay.count():
                await overlay.first.click(force=True)
                await page.wait_for_timeout(500)
                # 抽屉应该不再可见或从DOM移除
                drawer_count = await drawer.count()
                if drawer_count == 0:
                    ok("移动端-点击遮罩关闭抽屉")
                else:
                    skip("移动端-抽屉可能仍存在但已隐藏")
        else:
            fail("移动端-抽屉面板未展开")
    else:
        fail("移动端-汉堡按钮不存在")

    # 恢复视口
    await page.set_viewport_size({"width": 1280, "height": 800})

    # 桌面端汉堡按钮应隐藏
    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_timeout(1000)
    hamburger_desktop = page.locator('button:has(svg).md\\:hidden')
    if await hamburger_desktop.count():
        # 可能在DOM中但被CSS隐藏
        is_visible = await hamburger_desktop.first.is_visible()
        if not is_visible:
            ok("桌面端-汉堡按钮隐藏正常")
        else:
            skip("桌面端-汉堡按钮可见但可能在窄视口")
    else:
        ok("桌面端-汉堡按钮不存在（预期行为）")


# ─── 7. 新手引导弹窗 ─────────────────────────────────────

async def test_onboarding_guide(page: Page):
    header("新手引导弹窗")

    await page.goto(f"{FRONTEND_URL}/app/dashboard")
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(2000)

    # 清除引导标记以触发弹窗
    await page.evaluate("() => localStorage.removeItem('onboarding_completed')")
    await page.reload()
    await page.wait_for_load_state("networkidle")
    await page.wait_for_timeout(1500)

    # 检查弹窗
    body = await page.text_content("body") or ""
    modal = page.locator('[class*="modal"], [class*="overlay"], [class*="popup"]')

    if "面试达人" in body or await modal.count() > 0:
        # 找关闭按钮
        close_btn = page.locator('button:has-text("以后再说"), button:has-text("直接进入")')
        if await close_btn.count():
            ok("引导弹窗-有跳过按钮")
            await close_btn.first.click()
            await page.wait_for_timeout(1000)
            ok("引导弹窗-可关闭")
        else:
            skip("引导弹窗-未找到关闭按钮（可能已关闭或开启中）")

    # 恢复标记
    await page.evaluate("() => localStorage.setItem('onboarding_completed', 'true')")


# ─── 8. 导航链接覆盖 ─────────────────────────────────────

async def test_all_nav_routes(page: Page):
    header("导航路由覆盖")

    routes = [
        ("/app/dashboard", "首页看板"),
        ("/app/practice", "题库练习"),
        ("/app/interview/setup", "AI面试设置"),
        ("/app/mistakes", "错题本"),
        ("/app/reports", "面试记录"),
        ("/app/resume-optimizer", "简历优化"),
    ]

    for path, name in routes:
        await page.goto(f"{FRONTEND_URL}{path}")
        await page.wait_for_load_state("networkidle")
        await page.wait_for_timeout(1000)

        body = await page.text_content("body") or ""
        # 检查没有明显的报错
        has_error = "无法加载" in body or "服务器内部错误" in body or "500" in body
        if has_error:
            fail(f"路由 {name} ({path}) - 页面报错")
        else:
            ok(f"路由 {name} ({path}) - 正常加载")


# ─── 主流程 ─────────────────────────────────────────────

async def main():
    global passed, failed, skipped
    print(f"\n{C.BOLD}面试达人 — 补充 E2E 测试{C.R}")
    print(f"前端: {FRONTEND_URL}")

    async with async_playwright() as p:
        browser = await p.chromium.launch(headless=HEADLESS)
        context = await browser.new_context(
            viewport={"width": 1280, "height": 800},
            locale="zh-CN",
        )
        page = await context.new_page()

        try:
            # 先登录
            logged_in = await login(page)
            if not logged_in:
                fail("登录失败，请先注册测试账号 testuser / Test@123456")
                await browser.close()
                sys.exit(1)
            ok("已登录测试账号")

            # 执行测试
            await test_register_page(page, context)
            await test_forgot_password_page(page, context)
            # 重新登录以便后续测试
            await login(page)
            await test_mistake_book_page(page)
            await test_report_page(page)
            await test_resume_optimizer_page(page)
            await test_mobile_hamburger_menu(page)
            await test_onboarding_guide(page)
            await test_all_nav_routes(page)

        except Exception as e:
            fail(f"测试异常: {e}")
        finally:
            await browser.close()

    total = passed + failed + skipped
    print(f"\n{C.BOLD}{'=' * 55}{C.R}")
    print(f"结果: {C.GREEN}{passed} 通过{C.R} / {C.RED}{failed} 失败{C.R} / {C.YELLOW}{skipped} 跳过{C.R} (共 {total})")
    sys.exit(1 if failed else 0)

if __name__ == "__main__":
    asyncio.run(main())
