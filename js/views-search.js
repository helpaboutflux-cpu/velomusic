/* 검색 — 음악 · 유튜브 · 아티스트 · 가사. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const MOODS = [
    { q: 'K-POP 인기', label: 'K-POP 인기', sub: '지금 가장 많이 듣는 곡' },
    { q: '감성 발라드', label: '감성 집중', sub: '조용히 감정을 데우는 음악' },
    { q: '포커스 로파이', label: '포커스 모드', sub: '집중할 때 듣는 음악' },
    { q: '새벽 드라이브', label: '새벽의 온도', sub: '밤에 어울리는 플레이리스트' },
    { q: '인디 어쿠스틱', label: '어쿠스틱', sub: '기타 한 대의 온도' },
    { q: '힙합 플레이리스트', label: '힙합', sub: '비트 위의 리듬' },
  ];

  const recentKey = 'velomusic.searches';
  const getRecent = () => { try { return JSON.parse(localStorage.getItem(recentKey) || '[]'); } catch { return []; } };
  const pushRecent = (q) => {
    const list = getRecent().filter((x) => x !== q); list.unshift(q);
    try { localStorage.setItem(recentKey, JSON.stringify(list.slice(0, 8))); } catch {}
  };

  Views.search = async function (el, params) {
    const tab = params.tab || 'music';
    const q = params.q || '';
    el.innerHTML = `<div class="page">
      <h1 class="h1">검색</h1>
      <div class="searchbar mt16" role="search">
        ${window.Icon('search')}
        <input id="q" type="search" enterkeyhint="search" autocomplete="off" placeholder="아티스트, 노래, 앨범, 영상 검색" value="${U.attr(q)}" aria-label="검색어">
        <button class="clear ${q ? '' : 'hidden'}" data-act="clear-q" aria-label="지우기">${window.Icon('close')}</button>
      </div>
      <div class="segment mt12" role="tablist">
        ${[['music', '음악'], ['youtube', '유튜브'], ['artist', '아티스트'], ['lyrics', '가사']].map(([k, l]) => `<button class="pill ${tab === k ? 'on' : ''}" data-act="search-tab" data-tab="${k}">${l}</button>`).join('')}
      </div>
      <div id="sres" class="mt16"></div>
    </div>`;

    const input = el.querySelector('#q');
    const res = el.querySelector('#sres');
    const state = { tab, q, seq: 0 };

    async function run() {
      const query = state.q.trim();
      const mine = ++state.seq;
      if (!query) { renderIdle(); return; }
      res.innerHTML = UI.loading(state.tab === 'youtube' ? '유튜브에서 찾는 중' : '찾는 중');
      try {
        if (state.tab === 'music') {
          const [songs, artists, albums] = await Promise.all([
            API.itunes.search(query, { limit: 30 }),
            API.itunes.search(query, { entity: 'album', limit: 8 }).catch(() => []),
            API.itunes.artist({ term: query }).catch(() => []),
          ]);
          if (mine !== state.seq) return;
          renderMusic(songs, artists, albums);
        } else if (state.tab === 'artist') {
          const [arts, songs] = await Promise.all([
            API.itunes.artist({ term: query }).catch(() => []),
            API.itunes.search(query, { limit: 12 }).catch(() => []),
          ]);
          if (mine !== state.seq) return;
          renderArtists(arts, songs);
        } else if (state.tab === 'youtube') {
          const [videos, raw] = await Promise.all([
            API.ytSearch(query, 'videos'),
            API.piped.searchRaw(query, 'channels').catch(() => null),
          ]);
          if (mine !== state.seq) return;
          renderYouTube(videos, query, raw);
        } else if (state.tab === 'lyrics') {
          const list = await API.lyricsByQuery(query);
          if (mine !== state.seq) return;
          renderLyrics(list, query);
        }
      } catch (e) {
        if (mine !== state.seq) return;
        res.innerHTML = UI.empty('search', '검색하지 못했습니다', U.netErr(e), { act: 'search-retry', label: '다시 시도' });
      }
      pushRecent(query);
    }

    function renderIdle() {
      const rec = getRecent();
      res.innerHTML = `
        ${rec.length ? `<div class="chips">${rec.map((r) => `<button class="pill" data-act="search-now" data-q="${U.attr(r)}">${U.esc(r)}</button>`).join('')}</div>` : ''}
        <section class="sec"><div class="sec-head"><h2 class="h2">둘러보기 &amp; 분위기</h2></div>
          <div class="grid">${MOODS.map((m) => `<button class="qcard" data-act="search-now" data-q="${U.attr(m.q)}">
            <div class="mood-art">${window.Icon('waveform', 24)}</div>
            <div><div class="q-title">${m.label}</div><div class="q-sub">${m.sub}</div></div></button>`).join('')}</div>
        </section>
        <section class="sec"><div class="sec-head"><h2 class="h2">인기 검색어</h2></div>
          <div class="chips">${['아이유', 'NewJeans', '임영웅', 'aespa', '잔나비', 'AKMU', 'BTS', '데이식스'].map((t, i) => `<button class="pill" data-act="search-now" data-q="${U.attr(t)}"><b style="color:var(--muted-2);font-weight:700">${i + 1}</b> ${t}</button>`).join('')}</div>
        </section>`;
    }

    function renderMusic(songs, albums, artists) {
      if (!songs.length && !albums.length) { res.innerHTML = UI.empty('search', '음악을 찾지 못했습니다', '다른 검색어로 시도해 보세요.'); return; }
      res.innerHTML = `
        ${songs.length ? `<div class="rows" id="songs">${songs.slice(0, 20).map((t) => UI.row(t)).join('')}</div>` : ''}
        ${albums.length ? UI.section('앨범', null, `<div class="shelf">${albums.map((a) => `<button class="card" data-act="album" data-id="${U.attr(a.id)}">${UI.art(a.thumbnail)}<div class="c-title">${U.esc(a.title)}</div><div class="c-sub">${U.esc(a.artist)}</div></button>`).join('')}</div>`) : ''}
        ${artists.length ? UI.section('아티스트', null, `<div class="shelf">${artists.slice(0, 8).map((a) => UI.artistCard({ name: a.name, subtitle: a.genre || '아티스트', thumb: null })).join('')}</div>`) : ''}`;
    }

    function renderArtists(arts, songs) {
      if (!arts.length && !songs.length) { res.innerHTML = UI.empty('user', '아티스트를 찾지 못했습니다', '다른 이름으로 찾아보세요.'); return; }
      res.innerHTML = `${arts.length ? UI.section('아티스트', null, `<div class="grid">${arts.map((a) => UI.artistCard({ name: a.name, subtitle: a.genre || '아티스트' })).join('')}</div>`) : ''}
        ${songs.length ? UI.section('이 아티스트의 곡', null, `<div class="rows">${songs.slice(0, 12).map((t) => UI.row(t)).join('')}</div>`) : ''}`;
    }

    function renderYouTube(videos, query, raw) {
      const chans = raw && raw.items ? raw.items.filter((x) => x.type === 'channel').map((c) => ({ name: c.name, url: c.url, thumb: c.thumbnail, subs: c.subscribers })) : [];
      if (!videos.length && !chans.length) {
        res.innerHTML = `<div class="empty"><div class="eicon">${window.Icon('youtube')}</div><b>유튜브 결과를 가져오지 못했습니다</b><p>이 브라우저에서 유튜브 플레이어가 차단되었을 수 있습니다. 대신 유튜브 검색 재생으로 바로 들을 수 있습니다.</p>
          <button class="btn ghost sm" data-act="yt-search-play" data-q="${U.attr(query)}">유튜브 검색으로 재생</button></div>`;
        return;
      }
      res.innerHTML = `${chans.length ? UI.section('채널', null, `<div class="shelf">${chans.slice(0, 8).map((c) => `<button class="card artist" data-act="channel" data-name="${U.attr(c.name)}" data-url="${U.attr(c.url)}">${UI.art(c.thumb, { cls: 'round' })}<div class="c-title">${U.esc(c.name)}</div><div class="c-sub">채널</div></button>`).join('')}</div>`) : ''}
        ${videos.length ? `<div class="grid mt16">${videos.map((v) => `<button class="card" data-act="video" data-vid="${U.attr(v.videoId || v.id)}" data-tk="${UI.reg(v)}">
        <div class="art" style="aspect-ratio:16/9"><img src="${U.attr(v.thumbnail)}" alt="" loading="lazy"></div>
        <div class="c-title">${U.esc(v.title)}</div><div class="c-sub">${U.esc(v.artist)}</div></button>`).join('')}</div>
        <button class="btn ghost sm mt16" data-act="yt-search-play" data-q="${U.attr(query)}">검색 결과를 대기열로 재생</button>` : ''}`;
    }

    function renderLyrics(list, query) {
      if (!list.length) { res.innerHTML = UI.empty('lyrics', '가사로 찾지 못했습니다', '기억나는 한 줄을 그대로 넣어 보세요.'); return; }
      res.innerHTML = `<div class="rows">${list.map((r) => `<div class="row" data-act="lyrics-hit" data-title="${U.attr(r.title)}" data-artist="${U.attr(r.artist)}" data-dur="${r.duration || 0}">
        <div class="ract" style="opacity:.9">${window.Icon(r.synced ? 'lyrics' : 'music')}</div>
        <div class="rmain"><div class="rtitle">${U.esc(r.title)}</div><div class="rsub">${U.esc(r.artist)}${r.album ? ' · ' + U.esc(r.album) : ''}</div></div>
        <span class="rtime">${r.synced ? '싱크' : '가사'}</span></div>`).join('')}</div>`;
    }

    input.addEventListener('input', () => {
      state.q = input.value;
      el.querySelector('[data-act="clear-q"]').classList.toggle('hidden', !input.value);
    });
    input.addEventListener('keydown', (e) => {
      if (e.key === 'Enter') { e.preventDefault(); run(); history.replaceState(null, '', `#/search?q=${encodeURIComponent(state.q)}&tab=${state.tab}`); }
    });
    el._search = { run, state };
    if (q) run(); else renderIdle();
    if (!q) setTimeout(() => { if (!input.value && window.innerWidth > 760) input.focus(); }, 120);
  };

  Views.setSearchTab = (el, tab) => {
    const s = el._search; if (!s) return;
    s.state.tab = tab;
    el.querySelectorAll('[data-act="search-tab"]').forEach((b) => b.classList.toggle('on', b.dataset.tab === tab));
    if (s.state.q.trim()) s.run(); else el.querySelector('#sres').innerHTML = '';
    history.replaceState(null, '', `#/search?q=${encodeURIComponent(s.state.q)}&tab=${tab}`);
  };
})();
