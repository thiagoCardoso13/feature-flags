"""Records docs/demo.gif from the running dashboard: raise a rollout and save it.

Start the stack first (docker compose --profile app up), then:
    pip install playwright pillow && playwright install chromium
    python scripts/make_demo_gif.py [url]
"""
import io
import sys

from PIL import Image
from playwright.sync_api import sync_playwright

URL = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
frames, durations = [], []

with sync_playwright() as p:
    browser = p.chromium.launch()
    page = browser.new_page(viewport={"width": 1000, "height": 640}, color_scheme="dark")
    page.goto(URL)
    page.get_by_role("button", name="new-checkout").click()
    page.get_by_role("img", name="sample users").wait_for()

    def shot(ms):
        page.evaluate("window.scrollTo(0, 0)")
        frames.append(Image.open(io.BytesIO(page.screenshot())).convert("RGB"))
        durations.append(ms)

    slider = page.get_by_role("slider")
    start = int(slider.input_value())
    shot(1500)
    for percent in range(start + 5, 81, 5):
        slider.fill(str(percent))
        shot(180)
    shot(1500)
    page.get_by_role("button", name="Save").click()
    page.get_by_text("on save").wait_for(state="detached")
    page.wait_for_timeout(300)
    shot(1800)
    page.get_by_role("checkbox").uncheck()
    shot(1500)
    page.get_by_role("button", name="Save").click()
    page.get_by_role("button", name="new-checkout off").wait_for()
    shot(2500)
    browser.close()

frames[0].save("docs/demo.gif", save_all=True, append_images=frames[1:], duration=durations, loop=0, optimize=True)
print(len(frames), "frames")
