"""Comprehensive mobile overflow check for ALL pages (with auth)."""
from playwright.sync_api import sync_playwright

BASE = "http://localhost:5173"
TEST_USER = {"account": "loadtest", "password": "test123456"}

AUTH_PAGES = [
    ("/login", "Login"),
    ("/register", "Register"),
    ("/forgot-password", "ForgotPassword"),
]

APP_PAGES = [
    ("/app/dashboard", "Dashboard"),
    ("/app/practice", "PracticeList"),
    ("/app/interview", "InterviewSetup"),
    ("/app/mistakes", "MistakeBook"),
    ("/app/resume-optimizer", "ResumeOptimizer"),
]

VIEWPORTS = [
    ("Galaxy Fold", 280, 653),
    ("iPhone SE", 375, 667),
    ("iPhone 12", 390, 844),
]

def check_overflows(page, page_name):
    """Check a page for overflow issues."""
    overflow_info = page.evaluate("""() => {
        const bad = [];
        const interactive = document.querySelectorAll('input, button, a, select, textarea, [role="button"]');
        for (const el of interactive) {
            const r = el.getBoundingClientRect();
            if (r.right > window.innerWidth + 5) {
                bad.push({
                    tag: el.tagName,
                    text: (el.textContent || el.placeholder || '').trim().slice(0, 30),
                    right: Math.round(r.right),
                    vw: window.innerWidth,
                    exceed: Math.round(r.right - window.innerWidth),
                });
            }
        }
        const h_scroll = {
            sw: document.documentElement.scrollWidth,
            cw: document.documentElement.clientWidth,
            overflow: document.documentElement.scrollWidth > document.documentElement.clientWidth + 3,
        };
        return { bad, h_scroll };
    }""")
    return overflow_info

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)
    total_issues = 0

    # Part 1: Auth pages (no login needed)
    print("═" * 55)
    print("  AUTH PAGES (no auth required)")
    print("═" * 55)
    for path, name in AUTH_PAGES:
        for vp_name, vp_w, vp_h in VIEWPORTS:
            ctx = browser.new_context(viewport={"width": vp_w, "height": vp_h})
            page = ctx.new_page()
            page.goto(f"{BASE}{path}")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(300)

            info = check_overflows(page, name)
            if info["bad"]:
                total_issues += len(info["bad"])
                print(f"  [{vp_name:15s}] {name:20s} {len(info['bad'])} overflow:")
                for el in info["bad"]:
                    print(f"    - {el['tag']} [{el['text'][:25]}] +{el['exceed']}px")
            elif info["h_scroll"]["overflow"]:
                total_issues += 1
                print(f"  [{vp_name:15s}] {name:20s} Body scroll overflow")
            else:
                print(f"  [{vp_name:15s}] {name:20s} OK")
            ctx.close()

    # Part 2: App pages (need login)
    print(f"\n{'═'*55}")
    print("  APP PAGES (login required)")
    print("═" * 55)

    # First login to get storage state
    login_ctx = browser.new_context(viewport={"width": 1280, "height": 800})
    login_page = login_ctx.new_page()
    login_page.goto(f"{BASE}/login")
    login_page.wait_for_load_state("networkidle")
    login_page.fill('input[type="text"]', TEST_USER["account"])
    login_page.fill('input[type="password"]', TEST_USER["password"])
    login_page.click('button[type="submit"]')
    login_page.wait_for_url("**/app/dashboard", timeout=10000)
    storage_state = login_ctx.storage_state()
    login_ctx.close()
    print("  Login successful, checking app pages...\n")

    for path, name in APP_PAGES:
        for vp_name, vp_w, vp_h in VIEWPORTS:
            ctx = browser.new_context(
                viewport={"width": vp_w, "height": vp_h},
                storage_state=storage_state,
            )
            page = ctx.new_page()
            page.goto(f"{BASE}{path}")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(500)

            info = check_overflows(page, name)
            if info["bad"]:
                total_issues += len(info["bad"])
                print(f"  [{vp_name:15s}] {name:20s} {len(info['bad'])} overflow:")
                for el in info["bad"]:
                    print(f"    - {el['tag']} [{el['text'][:25]}] +{el['exceed']}px")
            elif info["h_scroll"]["overflow"]:
                total_issues += 1
                print(f"  [{vp_name:15s}] {name:20s} Body scroll overflow")
            else:
                print(f"  [{vp_name:15s}] {name:20s} OK")
            ctx.close()

    browser.close()

print(f"\n{'═'*55}")
if total_issues == 0:
    print("  RESULT: All pages pass mobile check!")
else:
    print(f"  RESULT: {total_issues} mobile issue(s) found.")
print("═" * 55)
