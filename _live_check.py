import time, json
from playwright.sync_api import sync_playwright
URL="https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/"
with sync_playwright() as p:
    b=p.chromium.launch(args=["--disable-gpu","--disable-dev-shm-usage"])
    ctx=b.new_context(viewport={"width":420,"height":900},service_workers="block")
    page=ctx.new_page(); errs=[]
    page.on("pageerror",lambda e: errs.append(str(e)))
    page.goto(URL+"#/home",wait_until="domcontentloaded")
    page.wait_for_timeout(5000)
    info=page.evaluate("() => ({ version: document.querySelector('#view') ? '' : '', connect: !!window.Connect, card: !!document.querySelector('#connect-card'), title: document.title })")
    print("HOME", info)
    for artist in ["아일릿","아이유","아야츠노 유니"]:
        page.evaluate("(a) => location.hash = '#/artist/' + encodeURIComponent(a)", artist)
        page.wait_for_timeout(9000)
        got=page.evaluate("""() => ({
          rows: document.querySelectorAll('#asongs .trow').length,
          titles: [...document.querySelectorAll('#asongs .trow .tt')].slice(0,5).map((e)=>e.textContent),
          sub: (document.querySelector('#artist-sub')||{}).textContent||'',
        })""")
        print("ARTIST", artist, json.dumps(got, ensure_ascii=False))
        page.screenshot(path=f"/workspace/work/velomusic-web/screenshots/live-120-artist-{'illit' if artist=='아일릿' else ('iu' if artist=='아이유' else 'yuni')}.png")
    page.evaluate("() => location.hash='#/settings'"); page.wait_for_timeout(1500)
    ver=page.evaluate("() => [...document.querySelectorAll('.kv')].map((k)=>k.innerText.replace(/\\n/g,' ')).filter((t)=>t.includes('버전')||t.includes('Connect')).slice(0,4)")
    print("SETTINGS", json.dumps(ver, ensure_ascii=False))
    print("ERRORS", errs[:6])
    b.close()
