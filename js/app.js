/* Shell, router, global actions and boot. */
(function () {
  const U = window.U;

  // ---------- settings ----------
  const SK = 'velomusic.settings.v1';
  const DEFAULTS = { theme: 'light', autoplay: true, previewFallback: true, translate: false, wordLyrics: true, directStream: false, volume: 78, connect: true, connectHome: true };
  const Settings = {
    data: { ...DEFAULTS },
    get() { return this.data; },
    load() { try { const raw = localStorage.getItem(SK); if (raw) this.data = { ...DEFAULTS, ...JSON.parse(raw) }; } catch {} return this.data; },
    set(patch) {
      this.data = { ...this.data, ...patch };
      try { localStorage.setItem(SK, JSON.stringify(this.data)); } catch {}
      if (patch.theme) U.applyTheme(this.data.theme);
      return this.data;
    },
  };
  window.Settings = Settings;

  const App = { route: { name: 'home', params: {} } };
  window.App = App;

  const TABS = [
    ['home', '홈', 'home'], ['search', '검색', 'search'], ['library', '보관함', 'library'],
    ['youtube', '유튜브', 'youtube'], ['me', '나', 'me'],
  ];

  // ---------- shell ----------
  function renderRail() {
    const rail = document.getElementById('rail');
    const st = window.Store.state;
    const active = App.route.name;
    const cover = st.favorites.find((t) => t.thumbnail);
    const firstPl = (p) => { const t = (p.tracks || []).find((x) => x.thumbnail); return t ? t.thumbnail : null; };
    const thumb4 = (p) => {
      const imgs = (p.tracks || []).filter((t) => t.thumbnail).slice(0, 4);
      if (!imgs.length) return `<span class="thumb dark">${window.Icon('list', 17)}</span>`;
      if (imgs.length === 1) return `<span class="thumb one"><img src="${U.attr(imgs[0].thumbnail)}" alt=""></span>`;
      return `<span class="thumb">${imgs.map((t) => `<img src="${U.attr(t.thumbnail)}" alt="">`).join('')}</span>`;
    };
    rail.innerHTML = `
      <a class="brand" href="#/home"><img class="brand-icon" src="assets/app-icon.svg" alt="" width="40" height="40"><span>VeloMusic</span></a>
      <nav>${TABS.map(([k, l, ic]) => `<a href="#/${k}" class="${active === k ? 'on' : ''}">${window.Icon(ic)}${l}</a>`).join('')}</nav>
      <div class="rail-sec">내 플레이리스트</div>
      <div class="rail-list">
        <a href="#/liked"><span class="thumb dark">${window.Icon('heart', 17)}</span><span class="rail-name">좋아요 표시한 곡</span></a>
        <a href="#/mix"><span class="thumb one"><img src="assets/hero-mix.jpg" alt=""></span><span class="rail-name">오늘의 나만의 믹스</span></a>
        ${st.playlists.slice(0, 8).map((p) => `<a href="#/playlist/${U.attr(p.id)}">${thumb4(p)}<span class="rail-name">${U.esc(p.name)}</span></a>`).join('')}
      </div>
      <div class="rail-foot"><button class="sheet-item" data-act="new-playlist" style="padding:10px 8px;font-size:14px;color:var(--muted)">${window.Icon('plus', 17)}새 플레이리스트</button></div>`;
  }

  function renderTabs() {
    const bar = document.getElementById('tabbar');
    const active = App.route.name;
    bar.innerHTML = TABS.map(([k, l, ic]) => `<a href="#/${k}" class="${active === k ? 'on' : ''}">${window.Icon(ic)}<span>${l}</span></a>`).join('');
  }

  let miniSig = '';
  function renderMini() {
    const box = document.getElementById('mini');
    const t = Player.current();
    const Cx = window.Connect;
    // No song of this browser's own, but another device is playing: the bar becomes the
    // other device's bar (Velo Connect), so the remote is reachable from any screen.
    const remote = !t && Cx && Cx.barVisible && Cx.barVisible();
    if (!t && !remote) {
      if (!box.hidden) { box.hidden = true; box.innerHTML = ''; }
      box.classList.remove('remote');
      miniSig = '';
      return;
    }
    if (remote) {
      const sig = 'r|' + Cx.barSig();
      if (sig !== miniSig) {
        miniSig = sig;
        box.hidden = false;
        box.classList.add('remote');
        box.innerHTML = Cx.barHtml();
      }
      return;
    }
    const sig = [t.id, Player.playing ? 1 : 0, t.title, Player.mode, window.Store.isLiked(t.id) ? 1 : 0, Player.ad ? 1 : 0, Player.hold ? 1 : 0].join('|');
    if (sig !== miniSig) {
      miniSig = sig;
      box.hidden = false;
      box.classList.remove('remote');
      const liked = window.Store.isLiked(t.id);
      box.innerHTML = `
        <button data-act="open-player" aria-label="플레이어 열기" style="display:contents">
          ${t.thumbnail ? `<img class="mcover" src="${U.attr(t.thumbnail)}" alt="">` : `<span class="mcover art fallback">${window.Icon('music')}</span>`}
        </button>
        <button class="mmain" data-act="open-player"><span class="mtitle">${U.esc(t.title)}</span><span class="martist">${Player.hold || Player.ad ? '로딩 중…' : U.esc(t.artist || 'VeloMusic')}</span></button>
        <button class="mbtn" data-act="like-current" aria-label="좋아요" style="color:${liked ? 'var(--ink)' : 'var(--muted)'}">${window.Icon(liked ? 'heartFill' : 'heart', 20)}</button>
        <div class="mdesk">
          <div class="mcontrols">
            <button class="mbtn ${Player.shuffle ? 'on' : ''}" data-act="shuffle-mini" aria-label="셔플" style="color:${Player.shuffle ? 'var(--ink)' : 'var(--muted)'}">${window.Icon('shuffle', 19)}</button>
            <button class="mbtn" data-act="prev" aria-label="이전 곡">${window.Icon('prev', 20)}</button>
            <button class="mbtn play" data-act="toggle" aria-label="${Player.playing ? '일시정지' : '재생'}">${window.Icon(Player.playing ? 'pause' : 'play', 22)}</button>
            <button class="mbtn" data-act="next" aria-label="다음 곡">${window.Icon('next', 20)}</button>
            <button class="mbtn ${Player.repeat !== 'off' ? 'on' : ''}" data-act="repeat-mini" aria-label="반복" style="color:${Player.repeat !== 'off' ? 'var(--ink)' : 'var(--muted)'}">${window.Icon(Player.repeat === 'one' ? 'repeatOne' : 'repeat', 19)}</button>
          </div>
          <div class="mseek">
            <span class="mtime" id="mc">${U.time(Player.position)}</span>
            <input type="range" min="0" max="1000" value="0" data-mseek aria-label="재생 위치">
            <span class="mtime" id="md">${U.time(Player.duration || t.duration || 0)}</span>
          </div>
          <div class="mvol">
            <button class="mbtn" data-act="mute" aria-label="볼륨" style="width:32px;height:32px">${window.Icon(Player.muted ? 'volumeOff' : 'volume', 19)}</button>
            <input type="range" min="0" max="100" value="${Player.volume}" data-mvol aria-label="볼륨">
          </div>
          <button class="mbtn mqueue" data-act="open-queue" aria-label="대기열">${window.Icon('queue', 20)}</button>
        </div>
        <button class="mbtn mmob" data-act="toggle" aria-label="${Player.playing ? '일시정지' : '재생'}" style="width:40px;height:40px">${window.Icon(Player.playing ? 'pause' : 'play', 22)}</button>
        <button class="mbtn mmob" data-act="next" aria-label="다음 곡">${window.Icon('next', 20)}</button>
        <div class="mprogress"><i id="mp"></i></div>`;
      const seek = box.querySelector('[data-mseek]');
      if (seek) {
        seek.value = Player.duration ? Math.round(Player.position / Player.duration * 1000) : 0;
        seek.addEventListener('input', () => { const tm = box.querySelector('#mc'); if (tm && Player.duration) tm.textContent = U.time(seek.value / 1000 * Player.duration); });
        seek.addEventListener('change', () => { if (Player.duration) Player.seek(seek.value / 1000 * Player.duration); });
      }
      const vol = box.querySelector('[data-mvol]');
      if (vol) vol.addEventListener('input', () => Player.setVolume(vol.value));
    }
    const mp = box.querySelector('#mp');
    if (mp) mp.style.width = (Player.duration ? U.clamp(Player.position / Player.duration, 0, 1) * 100 : 0) + '%';
    const sk = box.querySelector('[data-mseek]');
    if (sk && document.activeElement !== sk && Player.duration) sk.value = Math.round(Player.position / Player.duration * 1000);
    const mc = box.querySelector('#mc'), md = box.querySelector('#md');
    if (mc) mc.textContent = U.time(Player.position);
    if (md) md.textContent = U.time(Player.duration || (t.duration || 0));
    // Its innerHTML was rebuilt above only when something changed: the Velo Connect chip
    // goes back on the right end either way (it is a no-op when it is already there).
    if (Cx && Cx.decorateMini) Cx.decorateMini(box);
  }

  App.renderMini = renderMini;
  App.renderShell = () => { renderRail(); renderTabs(); renderMini(); };

  // ---------- router ----------
  function parseHash() {
    const raw = (location.hash || '#/home').slice(1);
    const [path, qs] = raw.split('?');
    const params = U.fromQuery(qs || '');
    const parts = path.split('/').filter(Boolean);
    const name = parts[0] || 'home';
    if (name === 'artist' || name === 'channel') params.name = decodeURIComponent(parts.slice(1).join('/'));
    if (name === 'playlist') params.id = parts[1];
    if (name === 'album') params.id = parts[1];
    if (name === 'video') params.id = parts[1];
    if (name === 'search') { params.q = params.q || ''; params.tab = params.tab || 'music'; }
    return { name, params };
  }

  App.go = (hash) => { if (location.hash === hash) App.render(); else location.hash = hash; };
  App.refresh = () => App.render();

  const VIEWS = () => ({
    home: (el) => window.Views.home(el),
    mix: (el) => window.Views.mix(el),
    search: (el, p) => window.Views.search(el, p),
    library: (el, p) => window.Views.library(el, p),
    youtube: (el, p) => window.Views.youtube(el, p),
    me: (el) => window.Views.me(el),
    player: (el) => window.Views.player(el),
    lyrics: (el) => window.Views.player(el, { tab: 'lyrics' }),
    queue: (el) => window.Views.queue(el),
    import: (el, p) => window.Views.import(el, p),
    login: (el, p) => window.Views.login(el, p),
    settings: (el) => window.Views.settings(el),
    stats: (el) => window.Views.stats(el),
    recap: (el) => window.Views.recap(el),
    moment: (el) => window.Views.moment(el),
    artist: (el, p) => window.Views.artist(el, p.name),
    album: (el, p) => window.Views.album(el, p.id),
    collection: (el, p) => window.Views.collection(el, p),
    top100: (el) => window.Views.top100(el),
    playlists: (el) => window.Views.playlists(el),
    playlist: (el, p) => window.Views.playlist(el, p.id),
    liked: (el) => window.Views.liked(el),
    recent: (el) => window.Views.recent(el),
    video: (el, p) => window.Views.video(el, p.id),
    channel: (el, p) => window.Views.channel(el, p.name || p.q || '', p.url || ''),
    ytmore: (el, p) => window.Views.ytMore(el, p.q || ''),
  });

  App.render = async () => {
    App.route = parseHash();
    if (window.Connect) window.Connect.closePanel();
    const view = document.getElementById('view');
    if (view && view._momentStop) { try { view._momentStop(); } catch {} view._momentStop = null; }
    const fn = VIEWS()[App.route.name] || VIEWS().home;
    document.documentElement.setAttribute('data-route', App.route.name);
    document.body.classList.toggle('in-player', App.route.name === 'player' || App.route.name === 'lyrics');
    renderRail(); renderTabs();
    window.scrollTo({ top: 0 });
    view.innerHTML = '';
    try { await fn(view, App.route.params); }
    catch (e) {
      console.error(e);
      view.innerHTML = `<div class="page">${UI.empty('music', '화면을 여는 중 문제가 생겼습니다', U.netErr(e))}</div>`;
    }
    renderMini();
  };

  window.addEventListener('hashchange', () => App.render());

  // ---------- play helpers ----------
  function sourceForRoute() {
    return ({ home: 'home', search: 'search', library: 'library', youtube: 'youtube', playlist: 'playlist', top100: 'top100', artist: 'search', album: 'search', liked: 'library', recent: 'library', collection: 'radio' })[App.route.name] || 'other';
  }
  function playFromKey(key, opts) {
    const ctx = UI.tracks.get(key);
    if (!ctx || !ctx.track) return;
    const track = ctx.track;
    if (ctx.list && ctx.list.length) {
      const i = ctx.index != null ? ctx.index : Math.max(0, ctx.list.findIndex((t) => t.id === track.id));
      Player.play(track, { queue: ctx.list, index: i, source: opts && opts.source || sourceForRoute() });
    } else {
      Player.play(track, { source: opts && opts.source || sourceForRoute() });
    }
    if (!['player', 'lyrics'].includes(App.route.name)) App.go('#/player');
  }
  App.playFromKey = playFromKey;

  function currentListOf(el) {
    return (el && (el._list || el._reco)) || null;
  }

  // ---------- global actions ----------
  document.addEventListener('click', async (e) => {
    const a = e.target.closest('[data-act]');
    if (!a) return;
    const act = a.dataset.act;
    const view = document.getElementById('view');
    const tk = a.dataset.tk;

    // let anchors with real hrefs work
    if (act === 'toggle' && a.dataset.key) {
      e.preventDefault();
      const key = a.dataset.key;
      const cur = Settings.get()[key];
      Settings.set({ [key]: !cur });
      if (window.Connect && (key === 'connect' || key === 'connectHome')) window.Connect.applySettings();
      App.render();
      return;
    }
    if (act === 'go') { e.preventDefault(); App.go(a.dataset.to); return; }
    if (act === 'back') { e.preventDefault(); if (history.length > 1) history.back(); else App.go('#/home'); return; }

    switch (act) {
      case 'play': e.preventDefault(); playFromKey(tk); return;
      case 'like': {
        e.stopPropagation(); e.preventDefault();
        const t = UI.get(tk); if (!t) return;
        const on = window.Store.toggleLike(t); U.toast(on ? '좋아요에 담았습니다' : '좋아요에서 뺐습니다');
        const wasRow = a.closest('.row');
        if (wasRow) a.innerHTML = window.Icon(window.Store.isLiked(t.id) ? 'heartFill' : 'heart');
        if (App.route.name === 'liked') App.render();
        return;
      }
      case 'menu': {
        e.stopPropagation(); e.preventDefault();
        const ctx = UI.tracks.get(tk); if (ctx) UI.trackMenu(ctx.track, ctx);
        return;
      }
      case 'open-player': App.go('#/player'); return;
      case 'close-player': case 'close-lyrics': {
        if (location.hash === '#/player' || location.hash === '#/lyrics') {
          if (history.length > 1) history.back(); else App.go('#/home');
        } else App.go('#/home');
        return;
      }
      case 'toggle': Player.toggle(); return;
      case 'next': Player.next(false); return;
      case 'prev': Player.prev(); return;
      case 'seek': Player.seek(Number(a.dataset.v)); return;
      case 'shuffle': Player.shuffle = !Player.shuffle; Player.queue && App.render(); return;
      case 'repeat': Player.repeat = Player.repeat === 'off' ? 'all' : Player.repeat === 'all' ? 'one' : 'off'; U.toast(Player.repeat === 'off' ? '반복 꺼짐' : Player.repeat === 'one' ? '한 곡 반복' : '전체 반복'); App.render(); return;
      case 'mute': Player.toggleMute(); return;
      case 'like-current': { const t = Player.current(); if (t) { const on = window.Store.toggleLike(t); U.toast(on ? '좋아요에 담았습니다' : '좋아요에서 뺐습니다'); App.render(); } return; }
      case 'player-menu': case 'player-more': { const t = Player.current(); if (t) UI.trackMenu(t, { source: Player.source }); return; }
      case 'home-mix': window.Views.buildHomeMix(false); return;
      case 'home-mix-shuffle': window.Views.buildHomeMix(true); return;
      case 'mix-play': { const l = view._list || []; if (l.length) Player.play(l[0], { queue: l, index: 0, source: 'home' }); return; }
      case 'mix-shuffle': { const l = view._list || []; if (l.length) { Player.shuffle = true; Player.play(l[0], { queue: l, index: Math.floor(Math.random() * l.length), source: 'home' }); } return; }
      case 'player-tab': window.Views.setPanel(view, a.dataset.tab); return;
      case 'fullscreen': {
        if (!document.fullscreenElement) document.documentElement.requestFullscreen && document.documentElement.requestFullscreen();
        else document.exitFullscreen && document.exitFullscreen();
        return;
      }
      case 'close-moment': { const v = document.getElementById('view'); if (v && v._momentStop) { v._momentStop(); v._momentStop = null; } if (history.length > 1) history.back(); else App.go('#/me'); return; }
      case 'open-queue': App.go('#/queue'); return;
      // ---- Velo Connect: keys pressed for the device that owns the sound ----
      case 'connect-chip': window.Connect && window.Connect.openPanel(); return;
      case 'connect-open': window.Connect && window.Connect.openPanel(true); return;
      case 'connect-close': window.Connect && window.Connect.closePanel(); return;
      case 'connect-settings': window.Connect && window.Connect.closePanel(); App.go('#/settings'); return;
      case 'connect-toggle': window.Connect && window.Connect.toggle(); return;
      case 'connect-next': window.Connect && window.Connect.next(); return;
      case 'connect-prev': window.Connect && window.Connect.prev(); return;
      case 'connect-queue': {
        if (!window.Connect) return;
        if (!window.Connect.ui.panelOpen) window.Connect.openPanel(true, { queue: true });
        else window.Connect.toggleQueue();
        return;
      }
      case 'connect-jump': window.Connect && window.Connect.jump(Number(a.dataset.i)); return;
      case 'close-queue': { if (history.length > 1) history.back(); else App.go('#/home'); return; }
      case 'shuffle-mini': Player.shuffle = !Player.shuffle; U.toast(Player.shuffle ? '셔플을 켰습니다' : '셔플을 껐습니다'); renderMini(); return;
      case 'repeat-mini': Player.repeat = Player.repeat === 'off' ? 'all' : Player.repeat === 'all' ? 'one' : 'off'; U.toast(Player.repeat === 'off' ? '반복 꺼짐' : Player.repeat === 'one' ? '한 곡 반복' : '전체 반복'); renderMini(); return;
      case 'play-related': {
        const list = view._related || [];
        const id = a.dataset.id;
        const i = list.findIndex((x) => x.id === id);
        if (i >= 0) Player.play(list[i], { queue: list, index: i, source: 'radio' });
        return;
      }
      case 'lib-menu': {
        U.sheet({
          title: '보관함',
          body: `<div class="sheet-list">
            <button class="sheet-item" data-lm="new">${window.Icon('plus')}새 플레이리스트</button>
            <button class="sheet-item" data-lm="recent">${window.Icon('clock')}재생 기록 지우기</button>
            <button class="sheet-item danger" data-lm="all">${window.Icon('trash')}보관함 전체 초기화</button></div>`,
          onMount: (body, close) => body.addEventListener('click', (ev) => {
            const b = ev.target.closest('[data-lm]'); if (!b) return; close();
            if (b.dataset.lm === 'new') UI.textPrompt('새 재생목록', '', (name) => { window.Store.createPlaylist(name); App.render(); });
            if (b.dataset.lm === 'recent') UI.confirm('재생 기록 지우기', '이 기기의 최근 기록을 비웁니다.', '지우기', () => { window.Store.mutate((st) => { st.recent = []; }); App.render(); });
            if (b.dataset.lm === 'all') UI.confirm('보관함 전체 초기화', '재생목록과 기록, 좋아요를 모두 지웁니다.', '모두 지우기', () => { window.Store.wipe(true); App.render(); });
          }),
        });
        return;
      }
      case 'artist': App.go('#/artist/' + encodeURIComponent(a.dataset.name || '')); return;
      case 'follow-artist': { const on = window.Store.toggleFollow(a.dataset.name); U.toast(on ? '팔로우했습니다' : '팔로우를 해제했습니다'); App.render(); return; }
      case 'artist-play': {
        const list = view._list || [];
        const name = a.dataset.name;
        if (!list.length) { U.toast('재생할 곡이 없습니다'); return; }
        Player.play(list[0], { queue: list, index: 0, source: 'search' });
        return;
      }
      case 'album': App.go('#/album/' + a.dataset.id); return;
      case 'album-play': { const list = view._list || []; if (list.length) Player.play(list[0], { queue: list, index: 0, source: 'search' }); return; }
      case 'album-add': { const list = view._list || []; if (list.length) UI.addToPlaylist(null, list); return; }
      case 'video': {
        const t = UI.get(tk);
        if (t) { window.Store.pushRecent(t); }
        App.go('#/video/' + a.dataset.vid);
        return;
      }
      case 'yt-play-audio': {
        const id = a.dataset.vid;
        const t = { id, videoId: id, title: a.closest('.page').querySelector('h1')?.textContent || 'YouTube', artist: '', kind: 'VIDEO', thumbnail: API.thumbHQ(id), duration: 0 };
        Player.play(t, { queue: [t], index: 0, source: 'youtube' });
        U.toast('소리로 재생합니다');
        return;
      }
      case 'yt-related': {
        Player.searchVideos('비슷한 영상').then((list) => {
          const box = document.querySelector('#vrel'); if (!box) return;
          box.innerHTML = list.length ? UI.section('비슷한 영상', null, `<div class="grid">${list.slice(0, 8).map((v) => `<button class="card" data-act="video" data-vid="${U.attr(v.videoId)}" data-tk="${UI.reg(v)}"><div class="art" style="aspect-ratio:16/9"><img src="${U.attr(v.thumbnail)}" alt=""></div><div class="c-title">${U.esc(v.title)}</div><div class="c-sub">${U.esc(v.artist)}</div></button>`).join('')}</div>`) : '';
        });
        return;
      }
      case 'playlist': App.go('#/playlist/' + a.dataset.id); return;
      case 'play-playlist': { const p = window.Store.playlistById(a.dataset.id); if (p && p.tracks.length) Player.play(p.tracks[0], { queue: p.tracks, index: 0, source: 'playlist' }); return; }
      case 'shuffle-playlist': { const p = window.Store.playlistById(a.dataset.id); if (p && p.tracks.length) { Player.shuffle = true; Player.play(p.tracks[0], { queue: p.tracks, index: Math.floor(Math.random() * p.tracks.length), source: 'playlist' }); } return; }
      case 'playlist-menu': {
        const p = window.Store.playlistById(a.dataset.id); if (!p) return;
        U.sheet({
          title: p.name, sub: `${p.tracks.length}곡`,
          body: `<div class="sheet-list">
            <button class="sheet-item" data-pm="rename">${window.Icon('settings')}이름 바꾸기</button>
            <button class="sheet-item" data-pm="add">${window.Icon('plus')}지금 곡 담기</button>
            <button class="sheet-item" data-pm="queue">${window.Icon('queue')}대기열에 넣기</button>
            <button class="sheet-item danger" data-pm="delete">${window.Icon('trash')}재생목록 삭제</button></div>`,
          onMount: (body, close) => body.addEventListener('click', (ev) => {
            const b = ev.target.closest('[data-pm]'); if (!b) return; close();
            const m = b.dataset.pm;
            if (m === 'rename') UI.textPrompt('이름 바꾸기', p.name, (name) => { window.Store.mutate((st) => { const x = st.playlists.find((y) => y.id === p.id); if (x) { x.name = name; x.updatedAt = Date.now(); } }); App.render(); });
            if (m === 'add') { const cur = Player.current(); if (cur) { window.Store.addToPlaylist(p.id, [cur]); U.toast('담았습니다'); } else U.toast('재생 중인 곡이 없습니다'); }
            if (m === 'queue') { if (p.tracks.length) { Player.enqueue(p.tracks, true); U.toast('대기열 다음으로 넣었습니다'); } }
            if (m === 'delete') UI.confirm('재생목록 삭제', `‘${p.name}’을 지웁니다. 되돌릴 수 없습니다.`, '삭제', () => {
              window.Store.mutate((st) => { st.playlists = st.playlists.filter((x) => x.id !== p.id); });
              App.go('#/library');
            });
          }),
        });
        return;
      }
      case 'playlist-rename': {
        const p = window.Store.playlistById(a.dataset.id); if (!p) return;
        UI.textPrompt('이름 바꾸기', p.name, (name) => { window.Store.mutate((st) => { const x = st.playlists.find((y) => y.id === p.id); if (x) { x.name = name; x.updatedAt = Date.now(); } }); App.render(); });
        return;
      }
      case 'new-playlist': UI.textPrompt('새 재생목록', '', (name) => { const p = window.Store.createPlaylist(name); U.toast('재생목록을 만들었습니다'); App.go('#/playlist/' + p.id); }); return;
      case 'library-tab': App.go(`#/library?tab=${a.dataset.tab}`); return;
      case 'search-tab': window.Views.setSearchTab(view, a.dataset.tab); return;
      case 'search-now': { const q = a.dataset.q; const inp = view.querySelector('#q'); if (inp) { inp.value = q; inp.dispatchEvent(new Event('input')); } const s = view._search; if (s) { s.state.q = q; s.run(); history.replaceState(null, '', `#/search?q=${encodeURIComponent(q)}&tab=${s.state.tab}`); } const sb = view.querySelector('.chips'); if (sb && sb !== a.parentNode) sb.remove(); return; }
      case 'clear-q': { const inp = view.querySelector('#q'); inp.value = ''; inp.dispatchEvent(new Event('input')); if (view._search) view._search.run(); return; }
      case 'search-retry': { const s = view._search; if (s) s.run(); return; }
      case 'lyrics-hit': {
        const t = { id: 'lyric-' + a.dataset.title, title: a.dataset.title, artist: a.dataset.artist, duration: Number(a.dataset.dur) || 0, kind: 'MUSIC', match: `${a.dataset.title} ${a.dataset.artist}` };
        Player.play(t, { queue: [t], index: 0, source: 'search' });
        setTimeout(() => App.go('#/lyrics'), 120);
        return;
      }
      case 'yt-tab': App.go(`#/youtube?tab=${a.dataset.tab}`); return;
      case 'yt-more': App.go(`#/ytmore?q=${encodeURIComponent(a.dataset.name || '')}`); return;
      case 'channel': App.go('#/channel/' + encodeURIComponent(a.dataset.name || '') + (a.dataset.url ? '?url=' + encodeURIComponent(a.dataset.url) : '')); return;
      case 'add-channel': UI.textPrompt('채널 추가', '', async (name) => {
        U.toast('채널을 찾는 중…');
        const raw = await API.piped.searchRaw(name, 'channels');
        const items = raw && raw.items ? raw.items.filter((x) => x.type === 'channel') : [];
        if (!items.length) { U.toast('채널을 찾지 못했습니다'); return; }
        U.sheet({
          title: '채널 선택', sub: '구독할 채널을 고르세요',
          body: `<div class="sheet-list">${items.slice(0, 8).map((c, i) => `<button class="sheet-item" data-ch="${i}">${UI.art(c.thumbnail, { cls: 'round', style: 'width:36px;height:36px;border-radius:50%' })}<span style="flex:1;min-width:0"><b style="display:block;font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${U.esc(c.name)}</b><small>${c.subscribers ? U.num(c.subscribers) + '명' : '채널'}</small></span></button>`).join('')}</div>`,
          onMount: (body, close) => body.addEventListener('click', (ev) => {
            const bt = ev.target.closest('[data-ch]'); if (!bt) return;
            const c = items[Number(bt.dataset.ch)]; close();
            const ch = { name: c.name || name, url: c.url || '', thumbnail: c.thumbnail || null, addedAt: Date.now() };
            if (!window.Store.state.channels.some((x) => x.url && x.url === ch.url)) window.Store.toggleChannel(ch);
            U.toast(`‘${ch.name}’ 채널을 더했습니다`); App.go('#/youtube?tab=subs');
          }),
        });
      }, { label: '채널 이름', placeholder: '예: 채널 이름' }); return;
      case 'shorts-search': {
        const q = a.dataset.q || '';
        const inp = view.querySelector('#sq'); if (inp) { inp.value = q; }
        if (view._shortsSearch) view._shortsSearch(q);
        const sb = document.createElement('div'); // clear chips highlight not needed
        return;
      }
      case 'yt-search-play': {
        const q = a.dataset.q;
        Player.play({ id: 'search-' + U.uid(6), title: q, artist: '유튜브 검색', kind: 'VIDEO', match: q }, { replace: true, source: 'youtube' });
        App.go('#/player');
        return;
      }
      case 'set-theme': Settings.set({ theme: a.dataset.v }); App.render(); return;
      case 'sync-now': U.toast('동기화하는 중…'); await window.Sync.syncNow(); U.toast(window.Sync.state().error || '동기화했습니다'); App.render(); return;
      case 'sign-out': window.Sync.signOut(); U.toast('로그아웃했습니다'); App.render(); return;
      case 'google-login': window.Sync.google(); return;
      case 'login-mode': App.go('#/login?mode=' + a.dataset.mode); return;
      case 'send-code': if (view._sendCode) view._sendCode(); return;
      case 'wipe-history': UI.confirm('재생 기록·좋아요 지우기', '이 기기의 기록과 좋아요를 지우고, LK 계정의 사본도 비웁니다.', '지우기', () => { window.Store.wipe(false); U.toast('지웠습니다'); App.render(); }); return;
      case 'wipe-all': UI.confirm('보관함 전체 초기화', '재생목록과 기록, 좋아요를 모두 지웁니다. 되돌릴 수 없습니다.', '모두 지우기', () => { window.Store.wipe(true); U.toast('보관함을 비웠습니다'); App.render(); }); return;
      case 'clear-recent': UI.confirm('최근 기록 지우기', '이 기기의 최근 기록을 비웁니다.', '지우기', () => { window.Store.mutate((st) => { st.recent = []; }); App.render(); }); return;
      case 'forget-recent': { e.stopPropagation(); const t = UI.get(tk); if (t) { window.Store.mutate((st) => { st.recent = st.recent.filter((x) => x.id !== t.id); }); App.render(); } return; }
      case 'clear-queue': Player.queue = []; Player.index = -1; Player.stop(); App.render(); return;
      case 'play-queue': Player.playIndex(Number(a.dataset.i)); return;
      case 'queue-remove': Player.removeAt(Number(a.dataset.i)); App.render(); return;
      case 'play-all': {
        const which = a.dataset.which;
        const list = which === 'liked' ? window.Store.state.favorites : (view._list || []);
        if (list.length) Player.play(list[0], { queue: list, index: 0, source: 'library' });
        return;
      }
      case 'shuffle-liked': { const list = window.Store.state.favorites; if (list.length) { Player.shuffle = true; Player.play(list[0], { queue: list, index: Math.floor(Math.random() * list.length), source: 'library' }); } return; }
      case 'top100-play': { const list = view._list || []; if (list.length) Player.play(list[0], { queue: list, index: 0, source: 'top100' }); return; }
      case 'recap-play': {
        const now = new Date(); const evs = window.Store.state.playEvents.filter((ev) => { const d = new Date(ev.startedAt); return d.getMonth() === now.getMonth() && d.getFullYear() === now.getFullYear(); });
        const seen = new Set(); const list = [];
        evs.forEach((ev) => { if (!seen.has(ev.title)) { seen.add(ev.title); list.push({ id: ev.trackId || ev.title, title: ev.title, artist: ev.artist, thumbnail: ev.thumbnail, duration: Math.round((ev.durationMs || 0) / 1000), kind: 'MUSIC', match: `${ev.title} ${ev.artist}` }); } });
        if (list.length) Player.play(list[0], { queue: list.slice(0, 30), index: 0, source: 'recap' }); else U.toast('이번 달 기록이 없습니다');
        return;
      }
      case 'recap-copy': { const s = window.Store.stats(); const txt = `VeloMusic Moment · ${new Date().getMonth() + 1}월\n${Math.round(s.totalMs / 60000)}분 · ${s.count}회 재생 · ${s.distinct}곡\n가장 많이 들은 아티스트 ${s.topArtists[0] ? s.topArtists[0][0] : '—'}`; U.copy(txt).then((ok) => U.toast(ok ? '복사했습니다' : '복사하지 못했습니다')); return; }
      case 'moment-copy': {
        const m = view._moment; if (!m) return;
        const txt = `VeloMusic Moment · ${new Date().getMonth() + 1}월 ${new Date().getDate()}일\n${m.tracks.slice(0, 5).map((t, i) => `${i + 1}. ${t.title} — ${t.artist}`).join('\n')}`;
        U.copy(txt).then((ok) => U.toast(ok ? '복사했습니다' : '복사하지 못했습니다')); return;
      }
      case 'moment-share': {
        const m = view._moment; if (!m) return;
        const txt = `VeloMusic Moment · ${m.tracks.length}곡, ${Math.round(m.ms / 60000)}분\n${m.tracks.slice(0, 3).map((t) => t.title).join(' · ')}`;
        if (navigator.share) { try { await navigator.share({ title: 'VeloMusic Moment', text: txt }); } catch {} } else U.copy(txt).then(() => U.toast('텍스트를 복사했습니다'));
        return;
      }
      case 'ly-mode': window.Views.lyMode(view, a.dataset.v); return;
      case 'ly-tr': window.Views.lyTranslate(view); return;
      case 'ly-source': window.Views.lySource(view); return;
      case 'ly-reload': window.Views.lyReload(view); return;
      case 'ly-offset': window.Views.lyOffset(view); return;
      case 'adblock-tip': showAdBlockTip(true); return;
      case 'lyrics-more': { const t = Player.current(); if (t) UI.trackMenu(t, { source: Player.source }); return; }
      case 'lyric-offset-reset': window.Store.mutate((st) => { st.lyricOffsets = {}; }); U.toast('곡별 가사 보정을 초기화했습니다'); return;
      default: break;
    }

  });

  // keyboard: space toggles playback when not typing
  document.addEventListener('keydown', (e) => {
    const tag = (e.target.tagName || '').toLowerCase();
    if (tag === 'input' || tag === 'textarea' || e.target.isContentEditable) return;
    if (e.code === 'Space') { e.preventDefault(); Player.toggle(); }
    if (e.code === 'ArrowRight' && e.shiftKey) Player.next(false);
    if (e.code === 'ArrowLeft' && e.shiftKey) Player.prev();
  });

  // ---------- first-run tip: an ad blocker (or Brave) ----------
  // The web player runs inside YouTube's frame, so a pre-roll is the video's own ad and
  // the page cannot remove it. A blocker in the browser can. Shown once, on the first
  // visit, and never again unless it is asked for from settings.
  const AD_TIP_KEY = 'velomusic.adblockTip.v1';
  function showAdBlockTip(force) {
    if (!force) { try { if (localStorage.getItem(AD_TIP_KEY)) return; } catch {} }
    const layers = document.getElementById('layers');
    if (!layers || layers.querySelector('.adblock-wrap')) return;
    const wrap = document.createElement('div');
    wrap.className = 'adblock-wrap';
    wrap.innerHTML = `
      <div class="adblock-scrim" data-abclose></div>
      <div class="adblock" role="dialog" aria-modal="true" aria-labelledby="ab-title">
        <div class="ab-mark">${window.Icon('eye', 24)}</div>
        <h3 id="ab-title">광고 없이 듣는 것을 권합니다</h3>
        <p>VeloMusic 웹은 유튜브 재생을 쓰기 때문에 곡 앞에 광고가 나올 수 있습니다. 브라우저에 광고 차단 확장 프로그램을 설치하거나 <b>Brave</b> 브라우저로 열면 광고가 재생되지 않고 곡도 더 빨리 시작합니다.</p>
        <p class="ab-sub">컴퓨터: uBlock Origin 같은 확장 프로그램 · 휴대폰: Brave 브라우저</p>
        <div class="ab-keys">
          <button class="btn ghost" data-abclose>닫기</button>
          <button class="btn" data-abok>확인</button>
        </div>
      </div>`;
    const close = () => {
      wrap.remove();
      document.removeEventListener('keydown', onKey);
      try { localStorage.setItem(AD_TIP_KEY, '1'); } catch {}
    };
    const onKey = (e) => { if (e.key === 'Escape') close(); };
    wrap.addEventListener('click', (e) => { if (e.target.closest('[data-abclose],[data-abok]')) close(); });
    document.addEventListener('keydown', onKey);
    layers.appendChild(wrap);
    const ok = wrap.querySelector('[data-abok]');
    if (ok) setTimeout(() => { try { ok.focus(); } catch {} }, 60);
  }
  App.showAdBlockTip = showAdBlockTip;

  // ---------- boot ----------
  async function boot() {
    Settings.load();
    U.applyTheme(Settings.data.theme);
    window.Store.load();

    // theme follows the system when set to 'system'
    window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
      if (Settings.data.theme === 'system') U.applyTheme('system');
    });

    await Player.init().catch(() => {});
    Player.setVolume(Settings.data.volume || 78);
    Player.restore();

    // keep the shell in step with playback
    Player.on(() => { renderMini(); if (App.route.name === 'player' || App.route.name === 'lyrics') {/* views update themselves */} });
    window.Store.subscribe(() => { if (['library', 'home', 'me', 'playlists', 'liked', 'recent'].includes(App.route.name)) {/* avoid re-render storms */} });

    document.getElementById('app').hidden = false;
    document.getElementById('boot').hidden = true;

    await App.render();
    setTimeout(() => showAdBlockTip(false), 1400);
    window.Sync.init().catch((e) => console.warn('sync init', e));
    if (window.Connect) window.Connect.init();

    // Rows saved before the Korean lookup existed get their Korean names back here:
    // a few at a time, in the background, redrawing only screens that show names.
    const koRefresh = U.debounce(() => {
      if (['library', 'liked', 'recent', 'playlists', 'playlist', 'home', 'me', 'stats'].includes(App.route.name)) {
        App.renderShell(); App.render();
      }
    }, 2000);
    const startKo = () => { if (window.Store.backfillKorean) window.Store.backfillKorean({ onProgress: () => koRefresh() }).catch(() => {}); };
    setTimeout(startKo, 4000);
    window.addEventListener('velo:library-merged', () => setTimeout(startKo, 2500));

    // The account row can arrive after the first paint; redraw once the merge
    // actually changed something (likes, playlists, followed artists).
    window.addEventListener('velo:library-merged', U.debounce(() => { App.renderShell(); App.render(); }, 120));

    // service worker (offline shell)
    if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch(() => {});

    document.addEventListener('visibilitychange', () => { if (document.visibilityState === 'hidden') window.Store.persist(); });
  }

  boot();
})();
