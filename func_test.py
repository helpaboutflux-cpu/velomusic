import json, sys, traceback
from playwright.sync_api import sync_playwright

BASE = sys.argv[1]
OUT = sys.argv[2]
ARGS = ["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--mute-audio", "--no-zygote", "--single-process",
        "--autoplay-policy=no-user-gesture-required", "--renderer-process-limit=1", "--disable-background-networking", "--no-first-run"]
EXE = "/workspace/.cache/ms-playwright/chromium_headless_shell-1255/chrome-headless-shell-linux64/chrome-headless-shell"
r = {"steps": {}, "errors": []}

def save(): json.dump(r, open(OUT + "_r.json", "w"), ensure_ascii=False, indent=1)

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=EXE, args=ARGS)
    ctx = b.new_context(viewport={"width": 1280, "height": 900}, locale="ko-KR")
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: r["errors"].append(str(e)[:200]))
    try:
        pg.goto(BASE, wait_until="load", timeout=60000); pg.wait_for_timeout(7000)
        r["steps"]["chart"] = pg.evaluate("()=>({label:API.chartLabel(), cards:document.querySelectorAll('.top-item').length})")

        # like the first chart item via its menu-less heart: open menu then like
        pg.evaluate("()=>{const b=document.querySelector('.top-item'); b.querySelectorAll('.tbtn')[1].click();}")
        pg.wait_for_timeout(600)
        pg.click("[data-m='like']"); pg.wait_for_timeout(900)
        r["steps"]["likes"] = pg.evaluate("()=>Store.state.favorites.length")

        # create a playlist from the sidebar
        pg.click("[data-act='new-playlist']"); pg.wait_for_timeout(700)
        pg.fill("#ui-prompt", "테스트 재생목록"); pg.click("[data-ok]"); pg.wait_for_timeout(1500)
        r["steps"]["playlist_route"] = pg.evaluate("()=>({hash:location.hash, name:(Store.state.playlists[0]||{}).name, h1:(document.querySelector('.pl-info h1')||{}).textContent})")
        pg.screenshot(path=OUT + "_newplaylist.png")

        # add current playing (none) -> play a chart track then add via menu
        pg.goto(BASE + "#/top100"); pg.wait_for_timeout(1200)
        pg.evaluate("()=>{const t=Store.state.favorites[0]||null; if(t) Player.play(t,{queue:[t],index:0,source:'top100'});}")
        pg.wait_for_timeout(1500)

        # search tabs
        pg.goto(BASE + "#/search"); pg.wait_for_timeout(800)
        pg.fill("#q", "아이유"); pg.press("#q", "Enter"); pg.wait_for_timeout(5000)
        r["steps"]["search_rows"] = pg.locator("#sres .row").count()
        pg.click("[data-act='search-tab'][data-tab='youtube']"); pg.wait_for_timeout(8000)
        r["steps"]["yt_results"] = pg.locator("#sres .card").count()
        pg.screenshot(path=OUT + "_search_yt.png")
        pg.click("[data-act='search-tab'][data-tab='lyrics']"); pg.wait_for_timeout(6000)
        r["steps"]["lyrics_hits"] = pg.locator("#sres .row").count()
        pg.click("[data-act='search-tab'][data-tab='artist']"); pg.wait_for_timeout(5000)
        r["steps"]["artist_cards"] = pg.locator("#sres .card").count()

        # queue
        pg.goto(BASE + "#/queue"); pg.wait_for_timeout(900)
        r["steps"]["queue_rows"] = pg.locator(".qrow").count()
        pg.evaluate("()=>{Player.enqueue(Store.state.recent.slice(0,3).length?Store.state.recent.slice(0,3):[],false)}")
        pg.wait_for_timeout(500)
        r["steps"]["queue_after"] = pg.evaluate("()=>Player.queue.length")

        # settings toggles + theme
        pg.goto(BASE + "#/settings"); pg.wait_for_timeout(800)
        pg.click("[data-act='set-theme'][data-v='dark']"); pg.wait_for_timeout(900)
        r["steps"]["theme"] = pg.evaluate("()=>document.documentElement.getAttribute('data-theme')")
        pg.screenshot(path=OUT + "_settings_dark.png")
        pg.click("[data-act='set-theme'][data-v='light']"); pg.wait_for_timeout(600)

        # login form validation
        pg.goto(BASE + "#/login"); pg.wait_for_timeout(800)
        pg.fill("input[name='email']", "hello@example.com")
        pg.fill("input[name='password']", "wrongpass")
        pg.click("button[type='submit']"); pg.wait_for_timeout(4500)
        r["steps"]["login_msg"] = pg.inner_text("#login-msg") if pg.locator("#login-msg").count() else ""
        pg.screenshot(path=OUT + "_login_err.png")

        # library tab filtering
        pg.goto(BASE + "#/library?tab=music"); pg.wait_for_timeout(1200)
        r["steps"]["lib_music_sections"] = pg.evaluate("()=>[...document.querySelectorAll('.sec-head .h2')].map(x=>x.textContent.trim()).slice(0,4)")
        r["steps"]["errors_so_far"] = len(r["errors"])
        save()
    except Exception:
        r["fatal"] = traceback.format_exc()[-900:]
        save(); print(traceback.format_exc()[-700:])
    b.close()
print(json.dumps(r, ensure_ascii=False)[:1600])
