/* 유튜브 — 홈 · 구독 · 쇼츠, 그리고 영상 화면. (Piped: 키 없이 실제 유튜브 데이터) */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const cache = new Map();
  async function search(q, filter) {
    const key = filter + '|' + q;
    if (cache.has(key)) return cache.get(key);
    const list = await API.ytSearch(q, filter);
    if (list.length) cache.set(key, list);
    return list;
  }

  function vcard(v) {
    return `<button class="card" data-act="video" data-vid="${U.attr(v.videoId || v.id)}" data-tk="${UI.reg(v)}">
      <div class="art" style="aspect-ratio:16/9;border-radius:16px"><img src="${U.attr(v.thumbnail)}" alt="" loading="lazy" onerror="__artFail(this)">${v.duration > 0 ? `<span class="badge">${U.time(v.duration)}</span>` : ''}</div>
      <div class="c-title">${U.esc(v.title)}</div><div class="c-sub">${U.esc(v.artist)}${v.views ? ' · ' + shortViews(v.views) : ''}</div></button>`;
  }

  function shortViews(n) {
    if (n >= 1e8) return (n / 1e8).toFixed(1) + '억회';
    if (n >= 1e4) return Math.round(n / 1e4) + '만회';
    return U.num(n) + '회';
  }

  const HOME = [
    { title: '지금 인기 있는 영상', kind: 'trend' },
    { title: 'K-POP 뮤직비디오', q: 'K-POP 뮤직비디오', filter: 'music_videos' },
    { title: '라이브 & 무대', q: '라이브 무대', filter: 'videos' },
    { title: '쇼츠에서 뜬 영상', q: 'shorts', filter: 'videos', shorts: true },
  ];

  Views.youtube = async function (el, params) {
    const tab = params.tab || 'home';
    el.innerHTML = `<div class="page">
      <div style="display:flex;align-items:flex-end;justify-content:space-between;gap:12px">
        <h1 class="h1">유튜브</h1>
        <button class="icon-btn" data-act="go" data-to="#/search?tab=youtube" aria-label="유튜브 검색">${window.Icon('search')}</button>
      </div>
      <div class="segment mt16">
        ${[['home', '홈'], ['subs', '구독'], ['shorts', '쇼츠']].map(([k, l]) => `<button class="pill ${tab === k ? 'on' : ''}" data-act="yt-tab" data-tab="${k}">${l}</button>`).join('')}
      </div>
      <div id="yt-body" class="mt16"></div>
    </div>`;
    const body = el.querySelector('#yt-body');

    if (tab === 'home') {
      body.innerHTML = HOME.map((s) => `<section class="sec"><div class="sec-head"><h2 class="h2">${s.title}</h2></div>
        <div class="grid">${Array.from({ length: 4 }).map(() => `<div class="card"><div class="skel" style="aspect-ratio:16/9"></div><div class="skel" style="height:12px;width:80%;margin-top:8px"></div></div>`).join('')}</div></section>`).join('');
      for (let i = 0; i < HOME.length; i++) {
        if (!body.isConnected) return;
        const s = HOME[i];
        const list = s.kind === 'trend' ? await API.piped.trending('KR') : await search(s.q, s.filter);
        const sec = body.children[i]; if (!sec) continue;
        let items = list;
        if (s.shorts) items = list.filter((v) => v.duration && v.duration <= 95);
        if (!items.length) { sec.remove(); continue; }
        sec.innerHTML = `<div class="sec-head"><h2 class="h2">${s.title}</h2>${s.q ? `<button class="linkbtn" data-act="yt-more" data-name="${U.attr(s.q)}">더 보기 ${window.Icon('chevron')}</button>` : ''}</div>
          <div class="grid">${items.slice(0, 8).map(vcard).join('')}</div>`;
      }
      if (!body.children.length) body.innerHTML = UI.empty('youtube', '유튜브를 불러오지 못했습니다', '유튜브 검색 서버에 연결하지 못했습니다. 잠시 뒤 다시 열어 주세요.');
    }

    if (tab === 'subs') {
      const chans = window.Store.state.channels;
      body.innerHTML = `<div style="display:flex;gap:8px;margin-bottom:16px"><button class="btn ghost sm" data-act="add-channel">${window.Icon('plus')}채널 추가</button></div>
        ${chans.length ? `<div class="shelf">${chans.map((c) => `<button class="card artist" data-act="channel" data-name="${U.attr(c.name)}" data-url="${U.attr(c.url || '')}">
          ${UI.art(c.thumbnail, { cls: 'round' })}<div class="c-title">${U.esc(c.name)}</div><div class="c-sub">채널</div></button>`).join('')}</div>
          <div id="sub-feed" class="mt20"></div>`
          : UI.empty('youtube', '구독 채널이 없습니다', '채널 이름으로 찾아 더하면 그 채널의 새 영상이 여기에 모입니다.', { act: 'add-channel', label: '채널 추가' })}
        <div class="section-note">웹에서는 유튜브 계정 로그인 없이 이 앱에 더한 채널의 영상을 보여 줍니다. 안드로이드 앱의 유튜브 계정 구독은 웹으로 넘어오지 않습니다.</div>`;

      if (chans.length) {
        const feed = body.querySelector('#sub-feed');
        const lists = [];
        for (const c of chans.slice(0, 6)) {
          const d = await API.piped.channel(c.url || c.name);
          if (!d) continue;
          if (!c.thumbnail && d.avatar) { c.thumbnail = d.avatar; }
          d.videos.slice(0, 3).forEach((v) => lists.push({ ...v, artist: d.name || v.artist }));
        }
        lists.sort((a, b) => (b.uploaded || '').localeCompare(a.uploaded || ''));
        if (feed && feed.isConnected) feed.innerHTML = lists.length ? UI.section('새 영상', null, `<div class="grid">${lists.slice(0, 12).map(vcard).join('')}</div>`) : '';
      }
    }

    if (tab === 'shorts') {
      const chips = ['춤', '요리', '운동', '브이로그', '반려동물', 'ASMR', '축구', '게임'];
      body.innerHTML = `<div class="searchbar" style="margin-bottom:12px">${window.Icon('search')}<input id="sq" type="search" placeholder="쇼츠로 볼 영상 검색" aria-label="쇼츠 검색"></div>
        <div class="chips">${chips.map((c) => `<button class="pill" data-act="shorts-search" data-q="${c}">${c}</button>`).join('')}</div>
        <div class="section-note">웹에서는 유튜브 쇼츠 피드를 직접 받을 수 없어, 검색한 영상을 세로 화면으로 이어 봅니다.</div>
        <div id="sf" class="shorts-feed mt16"></div>`;
      const sq = body.querySelector('#sq');
      const feed = body.querySelector('#sf');
      const run = async (q) => {
        if (!q) return;
        feed.innerHTML = UI.loading('영상을 찾는 중');
        const list = await search(q, 'videos');
        if (!feed.isConnected) return;
        if (!list.length) { feed.innerHTML = UI.empty('shorts', '영상을 찾지 못했습니다', '다른 검색어로 시도해 보세요.'); return; }
        feed.innerHTML = list.slice(0, 8).map((v, i) => `<div class="short" data-i="${i}">
          <div class="short-cover">${window.Icon('playCircle', 46)}</div>
          <div class="sinfo"><b>${U.esc(v.title)}</b><div style="opacity:.7;font-size:12px;margin-top:3px">${U.esc(v.artist)}</div>
          <button class="btn sm" style="margin-top:10px;background:#fff;color:#0a0a0e" data-act="video" data-vid="${U.attr(v.videoId)}" data-tk="${UI.reg(v)}">재생</button></div>
        </div>`).join('');
        const io = new IntersectionObserver((entries) => {
          entries.forEach((en) => {
            if (!en.isIntersecting) return;
            const box = en.target; const v = list[Number(box.dataset.i)]; if (!v || box.querySelector('iframe')) return;
            const f = document.createElement('iframe');
            f.src = `https://www.youtube.com/embed/${v.videoId}?playsinline=1&modestbranding=1&rel=0&autoplay=0`;
            f.allow = 'autoplay; encrypted-media; picture-in-picture'; f.allowFullscreen = true; f.title = v.title;
            box.insertBefore(f, box.firstChild);
          });
        }, { threshold: 0.55 });
        feed.querySelectorAll('.short').forEach((s) => io.observe(s));
      };
      sq.addEventListener('keydown', (e) => { if (e.key === 'Enter') run(sq.value.trim()); });
      el._shortsSearch = run;
    }
  };

  Views.ytMore = async function (el, q) {
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}유튜브</button>
      <h1 class="h1 mt12" style="font-size:28px">${U.esc(q)}</h1><div id="ym" class="mt16">${UI.loading('유튜브에서 찾는 중')}</div></div>`;
    const list = await search(q, 'videos');
    const box = el.querySelector('#ym'); if (!box) return;
    box.innerHTML = list.length ? `<div class="grid">${list.map(vcard).join('')}</div>` : UI.empty('youtube', '영상을 찾지 못했습니다', '다른 검색어로 시도해 보세요.');
  };

  Views.video = async function (el, id) {
    const known = window.Store.state.recent.find((t) => t.id === id || t.videoId === id);
    let meta = known || null;
    if (!meta) { const m = await API.oembed(id); meta = m ? { id, title: m.title, artist: m.author, thumbnail: m.thumbnail } : { id, title: 'YouTube', artist: '' }; }
    el.innerHTML = `<div class="page">
      <button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}뒤로</button>
      <div id="vhost" class="yt-frame mt16" style="border-radius:18px;overflow:hidden"></div>
      <h1 class="h2 mt16">${U.esc(meta.title)}</h1>
      <div class="sub mt8">${U.esc(meta.artist || 'YouTube')}</div>
      <div style="display:flex;gap:8px;margin-top:14px;flex-wrap:wrap">
        <button class="btn sm" data-act="yt-play-audio" data-vid="${U.attr(id)}" data-title="${U.attr(meta.title)}" data-artist="${U.attr(meta.artist || '')}">소리로만 듣기</button>
        <a class="btn ghost sm" href="https://www.youtube.com/watch?v=${U.attr(id)}" target="_blank" rel="noopener">유튜브에서 열기 ${window.Icon('external')}</a>
      </div>
      <div id="vrel" class="mt20"></div>
    </div>`;
    const track = { ...meta, id, videoId: id, kind: 'VIDEO' };
    Player.queue = [track]; Player.index = 0; Player.mode = 'video'; Player.duration = track.duration || 0; Player.position = 0;
    window.Store.pushRecent(track);
    window.Store.beginEvent(track, 'youtube');
    const host = el.querySelector('#vhost');
    await Player.attachVideo(host);
    try {
      Player.ytVideo.loadVideoById({ videoId: id, startSeconds: 0 });
      Player.ytVideo.playVideo && Player.ytVideo.playVideo();
      Player.playing = true;
    } catch {}
    (async () => {
      const list = await API.piped.search(meta.title, 'videos', 8);
      const box = el.querySelector('#vrel'); if (!box || !box.isConnected) return;
      const items = (list || []).filter((v) => v.videoId !== id).slice(0, 8);
      if (items.length) box.innerHTML = UI.section('비슷한 영상', null, `<div class="grid">${items.map(vcard).join('')}</div>`);
    })();
  };

  Views.channel = async function (el, name, url) {
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}구독</button>
      <h1 class="h1 mt12" style="font-size:30px">${U.esc(name)}</h1>
      <div id="ch" class="mt16">${UI.loading('채널 영상을 찾는 중')}</div></div>`;
    const d = await API.piped.channel(url || name);
    const box = el.querySelector('#ch'); if (!box) return;
    if (!d) { box.innerHTML = UI.empty('youtube', '채널을 불러오지 못했습니다', '채널 주소를 확인하거나 잠시 뒤 다시 시도해 주세요.'); return; }
    const followed = window.Store.state.channels.some((c) => c.name === d.name || c.url === url);
    box.innerHTML = `<div style="display:flex;align-items:center;gap:14px">${UI.art(d.avatar, { cls: 'round', style: 'width:72px;height:72px;border-radius:50%' })}
      <div style="min-width:0"><div class="h3">${U.esc(d.name)}</div><div class="tiny mt8">${U.esc((d.description || '').slice(0, 90))}</div></div></div>
      <div style="display:flex;gap:8px;margin-top:14px"><button class="btn sm ${followed ? 'ghost' : ''}" data-act="follow-channel" data-name="${U.attr(d.name)}" data-url="${U.attr(url || '')}" data-avatar="${U.attr(d.avatar || '')}">${followed ? '구독 중' : '구독'}</button></div>
      <div class="mt20">${d.videos.length ? `<div class="grid">${d.videos.map(vcard).join('')}</div>` : UI.empty('youtube', '영상이 없습니다', '')}</div>`;
  };
})();
