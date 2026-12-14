from playwright.sync_api import sync_playwright
import time
import os
import random

output_dir = r"e:\项目\面试准备网站\docs\screenshots"
os.makedirs(output_dir, exist_ok=True)

def save_screenshot(page, name):
    path = os.path.join(output_dir, f"{name}.png")
    page.screenshot(path=path, full_page=True)
    print(f"截图已保存: {path}")
    return path

with sync_playwright() as p:
    browser = p.chromium.launch(headless=False, args=['--start-maximized'])
    context = browser.new_context(viewport={'width': 1920, 'height': 1080})
    page = context.new_page()
    
    # 1. 访问登录页面
    print("\n=== 1. 访问登录页面 ===")
    page.goto('http://localhost:5173')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(1000)
    save_screenshot(page, "01_login_page")
    
    # 2. 尝试注册新用户
    print("\n=== 2. 前往注册页面 ===")
    page.goto('http://localhost:5173/register')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(1000)
    save_screenshot(page, "02_register_page")
    
    # 填写注册表单
    print("\n=== 3. 填写注册表单 ===")
    page.fill('#username', f'testuser{random.randint(1000,9999)}')
    page.fill('#email', f'test{random.randint(1000,9999)}@example.com')
    page.fill('#password', 'password123')
    save_screenshot(page, "03_register_filled")
    
    # 点击注册
    print("\n=== 4. 点击注册 ===")
    page.click('button[type="submit"]')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "04_after_register")
    print(f"当前URL: {page.url}")
    
    # 5. 仪表盘体验
    print("\n=== 5. 仪表盘体验 ===")
    page.goto('http://localhost:5173/app/dashboard')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "05_dashboard")
    
    # 6. 练习页面
    print("\n=== 6. 练习页面 ===")
    page.goto('http://localhost:5173/app/practice')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "06_practice")
    
    # 7. 错题本
    print("\n=== 7. 错题本 ===")
    page.goto('http://localhost:5173/app/mistakes')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "07_mistakes")
    
    # 8. 签到
    print("\n=== 8. 签到页面 ===")
    page.goto('http://localhost:5173/app/checkin')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "08_checkin")
    
    # 9. 面试创建
    print("\n=== 9. 面试创建页面 ===")
    page.goto('http://localhost:5173/app/interview/create')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "09_interview_create")
    
    # 10. 管理后台
    print("\n=== 10. 管理后台 ===")
    page.goto('http://localhost:5173/admin')
    page.wait_for_load_state('networkidle')
    page.wait_for_timeout(2000)
    save_screenshot(page, "10_admin")
    
    print("\n=== 测试完成 ===")
    browser.close()
