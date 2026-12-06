import json, time, re
from playwright.sync_api import sync_playwright

LIVE = "https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/?v=130#/home"
SHOTS = "/workspace/work/velomusic-web/screenshots"
errs = []

with sync_playwright() as p:
    b = p.chromium.launch(args=["--disable-gpu", "--disable-dev-shm-usage", "--autoplay-policy=no-user-gesture-required"])
    ctx = b.new_context(viewport={"width": 1280, "height": 900}, service_workers="block")
    pg = ctx.new_page()
    pg.on("pageerror", lambda e: errs.append("PAGE " + str(e)))
    pg.on("console", lambda m: errs.append("CONSOLE " + m.text) if m.type == "error" and "Failed to load resource" not in m.text else None)
    pg.goto(LIVE, wait_until="domcontentloaded")
    pg.wait_for_timeout(5000)
    print("TITLE", pg.title())
    print("BOOT", pg.evaluate("() => ({ app: !document.getElementById('app').hidden, ver: document.scripts[document.scripts.length-1].src, tip: !!document.querySelector('.adblock-wrap') })"))
    pg.screenshot(path=f"{SHOTS}/live-130-tip.png")
    if pg.evaluate("() => !!document.querySelector('.adblock-wrap')"):
        pg.click(".adblock [data-abok]")
        pg.wait_for_timeout(300)
    print("FLAG", pg.evaluate("() => localStorage.getItem('velomusic.adblockTip.v1')"))

    pg.evaluate("""() => {
      window.__t = 20; window.__state = 1;
      const t = { id:'itunes:1440857781', videoId:'V6WWJNpIJN4', title:'좋은 날', artist:'IU',
                  album:'REAL', thumbnail:null, duration:235, kind:'MUSIC', match:'좋은 날 IU' };
      Player.play(t, { queue:[t], index:0, source:'search' });
      location.hash = '#/player';
    }""")
    got = None
    for i in range(18):
        pg.wait_for_timeout(1000)
        got = pg.evaluate("""() => {
          const lines=[...document.querySelectorAll('#lyrics .lyr-line')];
          const words=[...document.querySelectorAll('#lyrics .w[data-wt]')];
          return { lines: lines.length, words: words.length,
                   src: (document.querySelector('#psrc')||{}).innerText.replace(/\\s+/g,' ').trim(),
                   first: lines.slice(0,2).map(l=>l.innerText), err: Player.error||null };
        }""")
        if got["words"]:
            break
    print("LIVE LYRICS", got)
    pg.screenshot(path=f"{SHOTS}/live-130-lyrics.png")
    assert got["lines"] >= 10, got
    assert got["words"] >= 20, got
    assert "단어별" in got["src"], got["src"]

    print("SOURCES", pg.evaluate("() => API.lyricSources(Player.current()).map(s=>({n:s.name,st:s.state}))"))
    # tap a line -> seek target recorded
    pg.evaluate("() => { window.__seeks=[]; const o=Player.seek.bind(Player); Player.seek=(s)=>{window.__seeks.push(s); return o(s);}; }")
    idx = pg.evaluate("() => { const ls=[...document.querySelectorAll('#lyrics .lyr-line')]; const i=ls.findIndex(l=>Number(l.dataset.t)>=30); if(i<0) return -1; ls[i].click(); return i; }")
    pg.wait_for_timeout(500)
    print("TAP", idx, pg.evaluate("() => window.__seeks"))
    assert idx >= 0 and pg.evaluate("() => window.__seeks.length > 0")
    assert abs(pg.evaluate("() => window.__seeks[0]") - 30) < 2

    # artist page: official shelf only
    pg.evaluate("() => { location.hash = '#/artist/ILLIT'; }")
    pg.wait_for_timeout(7000)
    art = pg.evaluate("""() => ({ titles:[...document.querySelectorAll('#asongs .tt')].map(x=>x.textContent),
                               videos: !!document.querySelector('#avideos'), n: document.querySelectorAll('#asongs .trow').length,
                               sub: (document.querySelector('#artist-sub')||{}).textContent })""")
    print("ARTIST", json.dumps(art, ensure_ascii=False))
    assert art["n"] >= 8, art
    assert not art["videos"], art
    joined = " | ".join(art["titles"])
    assert not re.search(r"cover|MV|challenge|Sped Up|직캠|라이브", joined, re.I), joined
    pg.screenshot(path=f"{SHOTS}/live-130-artist.png")

    print("ERRS", errs)
    assert not errs, errs
    b.close()
print("LIVE OK")
