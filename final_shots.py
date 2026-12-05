import sys, json, traceback
from playwright.sync_api import sync_playwright

BASE = sys.argv[1]
OUT = sys.argv[2]
MODE = sys.argv[3] if len(sys.argv) > 3 else "desk"
ARGS = ["--no-sandbox", "--disable-gpu", "--disable-dev-shm-usage", "--mute-audio", "--no-zygote", "--single-process",
        "--autoplay-policy=no-user-gesture-required", "--renderer-process-limit=1", "--disable-background-networking",
        "--disable-sync", "--no-first-run", "--disable-extensions"]
EXE = "/workspace/.cache/ms-playwright/chromium_headless_shell-1255/chrome-headless-shell-linux64/chrome-headless-shell"
res = {"errors": [], "steps": {}}

SEED = """async () => {
  const c = await API.itunes.search('아이유', {limit: 10}).catch(()=>[]);
  const chart = await API.itunes.chart(10).catch(()=>[]);
  const pool = (c.length ? c : chart);
  Store.mutate((st) => {
    st.favorites = pool.slice(0, 7);
    st.likedTimes = {}; pool.slice(0,7).forEach(t => st.likedTimes[t.id] = Date.now() - 3600e3);
    st.playlists = [
      {id:'pl1', name:'기분 좋은 하루의 시작', createdAt:Date.now()-86400e3, updatedAt:Date.now(), tracks:pool.slice(0,4)},
      {id:'pl2', name:'새벽 드라이브', createdAt:Date.now()-86400e3, updatedAt:Date.now(), tracks:pool.slice(3,7)},
      {id:'pl3', name:'집중할 때', createdAt:Date.now()-86400e3, updatedAt:Date.now(), tracks:pool.slice(1,5)},
      {id:'pl4', name:'주말 아침', createdAt:Date.now()-86400e3, updatedAt:Date.now(), tracks:pool.slice(5,9)},
    ];
    st.recent = pool.slice(0, 8);
    const now = Date.now();
    st.playEvents = pool.slice(0,8).map((t,i) => ({id:'ev'+i, trackId:t.id, title:t.title, artist:t.artist, thumbnail:t.thumbnail, album:t.album, startedAt: now-(i+1)*3600e3, listenedMs:(t.duration||200)*800, durationMs:(t.duration||200)*1000, source:['home','search','playlist','top100'][i%4], completed: i%3!==0, skipped:false}));
  });
  return Store.state.favorites.length;
}"""

def save():
    json.dump(res, open(OUT + "_r.json", "w"), ensure_ascii=False, indent=1)

with sync_playwright() as p:
    b = p.chromium.launch(executable_path=EXE, args=ARGS)
    try:
        if MODE == "desk":
            ctx = b.new_context(viewport={"width": 1440, "height": 940}, locale="ko-KR")
            pg = ctx.new_page()
            pg.on("pageerror", lambda e: res["errors"].append("PE " + str(e)[:180]))
            pg.on("response", lambda r: res["errors"].append(f"{r.status} {r.url[:90]}") if r.status >= 500 else None)
            pg.goto(BASE, wait_until="load", timeout=60000); pg.wait_for_timeout(2500)
            res["steps"]["seeded"] = pg.evaluate(SEED)
            pg.wait_for_timeout(700); pg.reload(wait_until="load"); pg.wait_for_timeout(6500)
            pg.screenshot(path=OUT + "_home.png")
            pg.mouse.wheel(0, 900); pg.wait_for_timeout(1200)
            pg.screenshot(path=OUT + "_home2.png")
            pg.evaluate("()=>window.scrollTo(0,0)")
            pg.goto(BASE + "#/library"); pg.wait_for_timeout(2500)
            pg.screenshot(path=OUT + "_library.png")
            pg.goto(BASE + "#/playlist/pl1"); pg.wait_for_timeout(2500)
            pg.screenshot(path=OUT + "_playlist.png")
            res["steps"]["table"] = pg.evaluate("()=>{const r=document.querySelector('.trow');return r?r.innerText.replace(/\\n/g,' | ').slice(0,80):null}")
            # player with English song + translation
            pg.evaluate("""async()=>{const l=await API.itunes.search('APT ROSÉ',{limit:4}); Settings.set({translate:true}); Player.play(l[0],{queue:l,index:0,source:'search'}); App.go('#/player');}""")
            pg.wait_for_timeout(13000)
            res["steps"]["player"] = pg.evaluate("()=>({lines:document.querySelectorAll('.lyr-line').length, tr:document.querySelectorAll('.lyr-line .tr').length, playing:Player.playing, mode:Player.mode, pos:Math.round(Player.position)})")
            pg.screenshot(path=OUT + "_player.png")
            pg.evaluate("()=>{const a=document.querySelector('.lyr-line.on'); if(a) a.scrollIntoView({block:'center'});}")
            pg.wait_for_timeout(900); pg.screenshot(path=OUT + "_lyrics.png")
            pg.goto(BASE + "#/youtube"); pg.wait_for_timeout(11000); pg.screenshot(path=OUT + "_youtube.png")
            pg.goto(BASE + "#/search"); pg.wait_for_timeout(1200)
            pg.fill("#q", "아이유"); pg.press("#q", "Enter"); pg.wait_for_timeout(6000)
            pg.screenshot(path=OUT + "_search.png")
            pg.goto(BASE + "#/me"); pg.wait_for_timeout(1800); pg.screenshot(path=OUT + "_me.png")
            res["steps"]["overflow"] = pg.evaluate("()=>({sw:document.documentElement.scrollWidth,cw:document.documentElement.clientWidth})")
            save(); ctx.close()
        else:
            m = b.new_context(viewport={"width": 390, "height": 844}, locale="ko-KR", is_mobile=True, has_touch=True, device_scale_factor=2)
            mp = m.new_page()
            mp.on("pageerror", lambda e: res["errors"].append("MPE " + str(e)[:180]))
            mp.goto(BASE, wait_until="load", timeout=60000); mp.wait_for_timeout(2200)
            mp.evaluate(SEED); mp.wait_for_timeout(700)
            mp.reload(wait_until="load"); mp.wait_for_timeout(5500)
            mp.screenshot(path=OUT + "_m_home.png")
            mp.goto(BASE + "#/library"); mp.wait_for_timeout(2200); mp.screenshot(path=OUT + "_m_library.png")
            mp.goto(BASE + "#/playlist/pl1"); mp.wait_for_timeout(2200); mp.screenshot(path=OUT + "_m_playlist.png")
            mp.goto(BASE + "#/home"); mp.wait_for_timeout(1200)
            mp.evaluate("""async()=>{const l=await API.itunes.search('APT ROSÉ',{limit:4}); Settings.set({translate:true}); Player.play(l[0],{queue:l,index:0,source:'search'}); App.go('#/player');}""")
            mp.wait_for_timeout(12000); mp.screenshot(path=OUT + "_m_player.png")
            mp.evaluate("()=>{const a=document.querySelector('.lyr-line.on'); if(a) a.scrollIntoView({block:'center'});}")
            mp.wait_for_timeout(800); mp.screenshot(path=OUT + "_m_lyrics.png")
            res["steps"]["m_overflow"] = mp.evaluate("()=>({sw:document.documentElement.scrollWidth,cw:document.documentElement.clientWidth})")
            res["steps"]["m_tab"] = mp.evaluate("()=>getComputedStyle(document.getElementById('tabbar')).display")
            save()
    except Exception:
        res["fatal"] = traceback.format_exc()[-900:]
        save(); print(traceback.format_exc()[-600:])
    b.close()
print(json.dumps(res, ensure_ascii=False)[:1200])
