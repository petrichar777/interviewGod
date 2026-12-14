"""Detailed mobile layout analysis for auth pages."""
from playwright.sync_api import sync_playwright

BASE = "http://localhost:5173"
VIEWPORTS = [
    ("Galaxy Fold", 280, 653),
    ("iPhone SE", 375, 667),
    ("iPhone 12", 390, 844),
    ("iPad Mini", 768, 1024),
]

pages = [
    ("/login", "Login"),
    ("/register", "Register"),
    ("/forgot-password", "ForgotPassword"),
]

with sync_playwright() as p:
    browser = p.chromium.launch(headless=True)

    for path, name in pages:
        print(f"\n{'='*50}")
        print(f"  {name} Page")
        print(f"{'='*50}")

        for vp_name, vp_w, vp_h in VIEWPORTS:
            ctx = browser.new_context(viewport={"width": vp_w, "height": vp_h})
            page = ctx.new_page()
            page.goto(f"{BASE}{path}")
            page.wait_for_load_state("networkidle")
            page.wait_for_timeout(300)

            issues = []

            # Check horizontal overflow
            overflow = page.evaluate("""() => ({
                sw: document.documentElement.scrollWidth,
                cw: document.documentElement.clientWidth,
                overflow: document.documentElement.scrollWidth > document.documentElement.clientWidth + 1
            })""")

            # Check all elements for overflow
            elements_check = page.evaluate("""() => {
                const all = document.querySelectorAll('*');
                const results = [];
                for (const el of all) {
                    const rect = el.getBoundingClientRect();
                    const vw = window.innerWidth;
                    if (rect.right > vw + 5) {
                        results.push({
                            tag: el.tagName,
                            class: (el.className || '').toString().slice(0, 80),
                            right: rect.right,
                            vw: vw,
                            exceed: rect.right - vw,
                            text: (el.textContent || '').slice(0, 40)
                        });
                    }
                }
                return results.slice(0, 10);
            }""")

            # Check verify code row specifically on forgot-password
            if name == "ForgotPassword":
                verify_row = page.evaluate("""() => {
                    const input = document.querySelector('#verify');
                    const btn = document.querySelector('button[type=button]');
                    if (!input || !btn) return null;
                    const iRect = input.getBoundingClientRect();
                    const bRect = btn.getBoundingClientRect();
                    const container = input.parentElement;
                    const cRect = container.getBoundingClientRect();
                    return {
                        containerWidth: cRect.width,
                        inputWidth: iRect.width,
                        buttonWidth: bRect.width,
                        gap: iRect.right < bRect.left ? bRect.left - iRect.right : 'overlap',
                        buttonText: btn.textContent.trim(),
                        inputVisible: iRect.width > 50,
                        buttonVisible: bRect.width > 50,
                    };
                }""")
                if verify_row:
                    if verify_row["inputWidth"] < 100:
                        issues.append(f"Verify input too narrow: {verify_row['inputWidth']:.0f}px")
                    if not verify_row["inputVisible"]:
                        issues.append("Verify input might be hidden")
                    print(f"  [{vp_name:15s}] verify row: input={verify_row['inputWidth']:.0f}px btn={verify_row['buttonWidth']:.0f}px container={verify_row['containerWidth']:.0f}px gap={verify_row['gap']}")

            # Check labels/inputs readability
            form_el = page.evaluate("""() => {
                const inputs = document.querySelectorAll('input');
                const result = [];
                for (const inp of inputs) {
                    const rect = inp.getBoundingClientRect();
                    result.push({
                        width: rect.width,
                        placeholder: inp.placeholder || '',
                    });
                }
                return result;
            }""")

            if overflow["overflow"]:
                issues.append(f"Horizontal overflow: scrollW={overflow['sw']} > clientW={overflow['cw']}")
            if elements_check:
                for el in elements_check[:3]:
                    issues.append(f"Element '{el['tag']}.{el['class'][:40]}' overflows by {el['exceed']:.0f}px (right={el['right']:.0f} > vw={el['vw']})")

            if issues:
                print(f"  [{vp_name:15s}] {len(issues)} issues:")
                for iss in issues:
                    print(f"    - {iss}")
            else:
                print(f"  [{vp_name:15s}] OK (scrollW={overflow['sw']}, clientW={overflow['cw']})")

            # Form element widths
            for fe in form_el:
                print(f"            input[{fe['placeholder'][:25]:25s}] width={fe['width']:.0f}px")

            ctx.close()

    browser.close()
print("\nDone.")
