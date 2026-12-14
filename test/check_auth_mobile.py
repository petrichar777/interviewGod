"""Check auth pages on mobile viewports."""
from playwright.sync_api import sync_playwright
import os

OUTPUT = "E:/项目/面试准备网站/docs/screenshots"
os.makedirs(OUTPUT, exist_ok=True)

BASE = "http://localhost:5173"

pages_to_check = [
    ("/login", "LoginPage"),
    ("/register", "RegisterPage"),
    ("/forgot-password", "ForgotPasswordPage"),
]

viewports = [
    ("iPhone SE", 375, 667),
    ("iPhone 12 Pro", 390, 844),
]

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)

    for path, name in pages_to_check:
        for vp_name, vp_w, vp_h in viewports:
            ctx = browser.new_context(
                viewport={"width": vp_w, "height": vp_h},
                device_scale_factor=2,
            )
            page = ctx.new_page()
            page.goto(f"{BASE}{path}")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(500)  # let animations finish

            fname = f"{name}_{vp_name.replace(' ', '_')}.png"
            filepath = os.path.join(OUTPUT, fname)
            page.screenshot(path=filepath, full_page=True)
            print(f"Saved: {filepath}")

            # Also check for horizontal overflow
            overflow = page.evaluate("""() => {
                const doc = document.documentElement;
                const body = document.body;
                return {
                    scrollWidth: doc.scrollWidth,
                    clientWidth: doc.clientWidth,
                    bodyScrollWidth: body.scrollWidth,
                    bodyClientWidth: body.clientWidth,
                    hasOverflow: doc.scrollWidth > doc.clientWidth,
                };
            }""")
            if overflow["hasOverflow"]:
                print(f"  WARNING: Horizontal overflow detected! scrollWidth={overflow['scrollWidth']} > clientWidth={overflow['clientWidth']}")
            else:
                print(f"  OK: No horizontal overflow (scrollWidth={overflow['scrollWidth']}, clientWidth={overflow['clientWidth']})")

            ctx.close()

    browser.close()

print("\nDone. Screenshots in:", OUTPUT)
