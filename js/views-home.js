/* 홈 — 오늘의 나만의 믹스 히어로, 자주 듣는 아티스트, 최근 재생, TOP 100. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const chartCache = { at: 0, list: [] };
  function chartLabel() { return API.chartLabel ? API.chartLabel() : '한국 TOP 100'; }

  async function top100() {
    if (chartCache.list.length && Date.now() - chartCache.at < 3 * 3600e3) return chartCache.list;
    try {
      const list = await API.krChart();
      if (list && list.length) {
        chartCache.list = list; chartCache.at = Date.now();
        try { sessionStorage.setItem('velo.chart', JSON.stringify({ at: chartCache.at, list: list.slice(0, 100) })); } catch {}
      }
      return list || [];
    } catch {
      try { const raw = JSON.parse(sessionStorage.getItem('velo.chart') || 'null'); if (raw) return raw.list; } catch {}
      return [];
    }
  }

  function artistCells(list) {
    return `<div class="artist-strip">${list.map((a, i) => `<button class="artist-cell" data-act="artist" data-name="${U.attr(a.name)}">
      ${UI.art(a.thumb, { cls: 'round', style: 'width:100%;aspect-ratio:1' })}
      <span class="an">${U.esc(a.name)}</span>${a.subtitle ? `<span class="as">${U.esc(a.subtitle)}</span>` : ''}
    </button>`).join('')}</div>`;
  }

  function topGrid(list) {
    return `<div class="top-grid">${list.map((t, i) => `<div class="top-item" data-act="play" data-tk="${UI.reg(t, { list, index: i })}" role="button" tabindex="0">
      <span class="rank">${i + 1}</span>
      ${UI.art(t.thumbnail)}
      <span class="tmain"><span class="tt">${U.esc(t.title)}</span><span class="ta">${U.esc(t.artist)}</span></span>
      <button class="tbtn" data-act="play" data-tk="${UI.reg(t, { list, index: i })}" aria-label="재생">${window.Icon('playCircle', 19)}</button>
      <button class="tbtn" data-act="menu" data-tk="${UI.reg(t, { list, index: i })}" aria-label="더보기">${window.Icon('dots', 18)}</button>
    </div>`).join('')}</div>`;
  }

  async function fillArtistThumbs(el) {
    const cells = Array.from(el.querySelectorAll('.artist-cell')).slice(0, 8);
    for (const cell of cells) {
      if (!cell.isConnected) return;
      const art = cell.querySelector('.art');
      if (!art || !art.classList.contains('fallback')) continue;
      const name = cell.dataset.name;
      try {
        const raw = await API.piped.searchRaw(name, 'channels');
        const ch = raw && raw.items && raw.items.find((x) => x.type === 'channel');
        if (ch && ch.thumbnail) { art.classList.remove('fallback'); art.innerHTML = `<img src="${U.attr(ch.thumbnail)}" alt="">`; }
      } catch {}
    }
  }

  Views.home = async function (el) {
    const st = window.Store.state;
    const stats = window.Store.stats();
    const artists = window.Store.artistCount();
    const recents = st.recent.slice(0, 12);
    const likes = st.favorites.slice(0, 12);

    const artistList = artists.slice(0, 8).map((a) => ({ name: a.name, thumb: a.thumb, subtitle: '' }));

    el.innerHTML = `<div class="page">
      <section class="hero">
        <img class="hero-img" src="assets/hero-mix.jpg" alt="">
        <h1>오늘의 나만의 믹스</h1>
        <div class="sub">VeloMusic이 당신의 취향을 분석하여<br>매일 새로운 믹스를 제공합니다.</div>
        <div class="actions">
          <button class="btn" data-act="home-mix">${window.Icon('play', 17)}재생하기</button>
          <button class="btn line" data-act="home-mix-shuffle">${window.Icon('shuffle', 17)}믹스 다시 듣기</button>
        </div>
      </section>

      ${artistList.length ? `<section class="sec" id="artists-sec">
        <div class="sec-head"><h2 class="h2">자주 듣는 아티스트</h2><button class="linkbtn" data-act="go" data-to="#/artists">더 보기 ${window.Icon('chevron')}</button></div>
        ${artistCells(artistList)}
      </section>` : ''}

      ${recents.length ? `<section class="sec">
        <div class="sec-head"><h2 class="h2">최근 재생</h2><button class="linkbtn" data-act="go" data-to="#/recent">더 보기 ${window.Icon('chevron')}</button></div>
        <div class="shelf">${recents.map((t) => UI.card(t)).join('')}</div>
      </section>` : ''}

      <section class="sec" id="chart-sec">
        <div class="sec-head"><h2 class="h2">TOP 100</h2><button class="linkbtn" data-act="go" data-to="#/top100">더 보기 ${window.Icon('chevron')}</button></div>
        <div id="home-chart">${Array.from({ length: 8 }).map(() => `<div class="top-item"><span class="skel" style="width:22px;height:14px"></span><span class="skel" style="width:50px;height:50px"></span><span style="flex:1"><span class="skel" style="display:block;height:12px;width:50%"></span><span class="skel" style="display:block;height:10px;width:30%;margin-top:7px"></span></span></div>`).join('')}</div>
      </section>

      <div id="home-reco"></div>
    </div>`;

    fillArtistThumbs(el);

    (async () => {
      const box = el.querySelector('#home-chart'); if (!box) return;
      const list = await top100();
      if (!box.isConnected) return;
      if (!list.length) {
        box.innerHTML = UI.empty('waveform', '차트를 불러오지 못했습니다', '네트워크가 되면 다시 시도합니다.');
        return;
      }
      box.outerHTML = `<div id="home-chart">${topGrid(list.slice(0, 8))}</div>`;
      const head = el.querySelector('#chart-sec .sec-head .h2');
      if (head) head.innerHTML = `TOP 100 <small style="font-size:11px;font-weight:600;color:var(--muted-2)">${chartLabel()}</small>`;
      if (!artistList.length) {
        const names = [];
        list.forEach((t) => { if (t.artist && !names.some((n) => n.name === t.artist)) names.push({ name: t.artist, thumb: null, subtitle: '' }); });
        const sec = document.createElement('section');
        sec.className = 'sec'; sec.id = 'artists-sec';
        sec.innerHTML = `<div class="sec-head"><h2 class="h2">지금 인기 있는 아티스트</h2><button class="linkbtn" data-act="go" data-to="#/artists">더 보기 ${window.Icon('chevron')}</button></div>${artistCells(names.slice(0, 8))}`;
        el.querySelector('.page').insertBefore(sec, el.querySelector('#chart-sec'));
        fillArtistThumbs(el);
      }
    })();

    (async () => {
      const box = el.querySelector('#home-reco'); if (!box) return;
      const seed = artists[0] && artists[0].name;
      const seedLike = likes[0];
      let list = [];
      try {
        if (seed) list = await API.itunes.search(seed, { limit: 18 });
        if (list.length < 6 && seedLike) list = list.concat(await API.itunes.search(seedLike.artist, { limit: 18 }));
        if (!list.length) list = (await top100()).slice(0, 12);
      } catch { list = chartCache.list.slice(0, 12); }
      const liked = new Set(st.favorites.map((f) => f.id));
      list = list.filter((t) => !liked.has(t.id)).slice(0, 12);
      if (!list.length || !box.isConnected) { if (box) box.innerHTML = ''; return; }
      box.innerHTML = UI.section(seedLike ? '좋아하는 곡과 비슷한 추천' : '이런 음악은 어떠세요', { act: 'go', label: '더 보기', id: '#/collection?type=reco' }, `<div class="shelf">${list.map((t) => UI.card(t)).join('')}</div>`, seed ? `${seed} 주변으로` : '');
    })();

    // Velo Connect sits above everything else when another device is playing.
    if (window.Connect) window.Connect.mount(el);
  };

  // The hero mix: real history first, then the listened artists, then the chart.
  Views.homeMixList = async function () {
    const st = window.Store.state;
    const artists = window.Store.artistCount().slice(0, 3);
    const stats = window.Store.stats();
    const known = new Map();
    const add = (t) => { if (t && t.title && !known.has(t.id)) known.set(t.id, t); };
    stats.topTracks.slice(0, 8).forEach((r) => {
      const src = st.favorites.find((f) => f.id === r.id) || st.playEvents.find((e) => e.trackId === r.id);
      if (src) add({ id: r.id || src.trackId, title: r.title, artist: r.artist, thumbnail: r.thumb || src.thumbnail, duration: Math.round((r.ms || 0) / 1000), kind: 'MUSIC', match: `${r.title} ${r.artist}`, preview: src.preview || null });
    });
    st.favorites.slice(0, 4).forEach(add);
    for (const a of artists) {
      if (known.size >= 18) break;
      try { (await API.itunes.search(a.name, { limit: 8 })).forEach(add); } catch {}
    }
    if (known.size < 8) { try { (await top100()).slice(0, 20).forEach(add); } catch {} }
    return Array.from(known.values()).slice(0, 24);
  };

  Views.buildHomeMix = async function (shuffle) {
    const list = await Views.homeMixList();
    if (!list.length) { U.toast('아직 믹스를 만들 기록이 없습니다'); return; }
    const start = shuffle ? Math.floor(Math.random() * list.length) : 0;
    Player.play(list[start], { queue: list, index: start, source: 'home' });
    U.toast(shuffle ? '믹스를 다시 섞었습니다' : '오늘의 믹스를 시작합니다');
  };

  Views.mix = async function (el) {
    el.innerHTML = `<div class="page">
      <div class="pl-hero"><div class="blurband"><i style="left:-6%;background:url('assets/hero-mix.jpg') center/cover"></i><i style="right:-10%;background:url('assets/hero-mix.jpg') center/cover"></i></div>
        <div class="pl-in"><div class="cover4" style="display:block"><img src="assets/hero-mix.jpg" alt="" style="width:100%;height:100%;object-fit:cover"></div>
          <div class="pl-info"><div class="label">MIX FOR YOU</div><h1>오늘의 나만의 믹스</h1>
            <div class="desc">VeloMusic이 이 기기의 청취 기록과 좋아요를 모아 매일 새로 고릅니다.</div>
            <div class="meta"><span class="avatar">V</span><span>VeloMusic</span><span>·</span><span id="mixn">—</span></div>
            <div class="actions"><button class="btn" data-act="mix-play">${window.Icon('play', 17)}재생</button>
              <button class="btn line" data-act="mix-shuffle">${window.Icon('shuffle', 17)}셔플</button></div></div></div></div>
      <div id="mixlist" class="mt20">${UI.loading('믹스를 만드는 중')}</div></div>`;
    const list = await Views.homeMixList();
    const box = el.querySelector('#mixlist'); if (!box) return;
    el._list = list;
    const n = el.querySelector('#mixn'); if (n) n.textContent = `${list.length}곡`;
    box.innerHTML = list.length ? `<div class="track-table">
      <div class="thead"><span>#</span><span>제목</span><span class="dur">시간</span></div>
      ${list.map((t, i) => `<div class="trow" data-act="play" data-tk="${UI.reg(t, { list, index: i })}"><span class="num">${i + 1}</span>
        <span class="cell">${UI.art(t.thumbnail)}<span style="min-width:0"><span class="tt">${U.esc(t.title)}</span><span class="ta">${U.esc(t.artist)}</span></span></span>
        <span class="dur">${t.duration ? U.time(t.duration) : ''}</span>
        <button class="dots icon-btn" data-act="menu" data-tk="${UI.reg(t, { list, index: i })}">${window.Icon('dots', 18)}</button></div>`).join('')}</div>`
      : UI.empty('music', '아직 믹스를 만들 기록이 없습니다', '곡을 몇 번 들으면 나만의 믹스가 만들어집니다.', { act: 'go', label: '음악 찾기', q: '#/search' });
  };

  Views.top100 = async function (el) {
    el.innerHTML = `<div class="page"><h1 class="h1">TOP 100</h1><div class="sub mt8" id="t100sub">${chartLabel()} · 1위부터 100위까지</div>
      <div class="segment mt16"><button class="pill" data-act="top100-play">전체 재생</button></div>
      <div id="t100" class="mt16">${UI.skeletonRows(8)}</div></div>`;
    const list = await top100();
    const box = el.querySelector('#t100'); if (!box) return;
    if (!list.length) { box.innerHTML = UI.empty('waveform', '차트를 불러오지 못했습니다', '잠시 뒤 다시 열어 주세요.'); return; }
    const sub = el.querySelector('#t100sub'); if (sub) sub.textContent = `${chartLabel()} · 1위부터 ${list.length}위까지`;
    el._list = list;
    box.innerHTML = `<div class="track-table">
      <div class="thead"><span>#</span><span>제목</span><span class="album">앨범</span><span class="dur">시간</span><span></span></div>
      ${list.map((t, i) => `<div class="trow" data-act="play" data-tk="${UI.reg(t, { list, index: i })}"><span class="num">${i + 1}</span>
        <span class="cell">${UI.art(t.thumbnail)}<span style="min-width:0"><span class="tt">${U.esc(t.title)}</span><span class="ta">${U.esc(t.artist)}</span></span></span>
        <span class="album">${U.esc(t.album || '')}</span>
        <span class="dur">${t.duration ? U.time(t.duration) : ''}</span>
        <button class="dots icon-btn" data-act="menu" data-tk="${UI.reg(t, { list, index: i })}">${window.Icon('dots', 18)}</button></div>`).join('')}</div>`;
  };

  Views.artists = async function (el) {
    const artists = window.Store.artistCount();
    const follows = window.Store.state.followedArtists;
    el.innerHTML = `<div class="page"><h1 class="h1">아티스트</h1>
      ${follows.length ? UI.section('팔로잉', null, `<div class="chips">${follows.map((n) => `<button class="pill" data-act="artist" data-name="${U.attr(n)}">${U.esc(n)}</button>`).join('')}</div>`) : ''}
      ${artists.length ? UI.section('자주 듣는 아티스트', null, `<div class="grid">${artists.slice(0, 40).map((a) => `<button class="card artist" data-act="artist" data-name="${U.attr(a.name)}">${UI.art(a.thumb, { cls: 'round' })}<div class="c-title">${U.esc(a.name)}</div><div class="c-sub">재생 ${a.count}회</div></button>`).join('')}</div>`) : UI.empty('user', '아직 아티스트 기록이 없습니다', '곡을 재생하면 여기에 쌓입니다.')}
    </div>`;
  };
})();
