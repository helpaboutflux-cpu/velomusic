/* 플레이어(2단: 커버·컨트롤 / 가사·관련 음악), 대기열, 아티스트·앨범·모음. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const LY = { trackId: null, data: null, mode: 'auto', provider: 'auto', tr: null, loading: false, active: -1, offset: 0, seq: 0 };
  let unsub = null;
  let panel = 'lyrics';

  function paintInfo(el) {
    const t = Player.current(); if (!t) return;
    const liked = window.Store.isLiked(t.id);
    const bg = el.querySelector('.pbg');
    if (bg) bg.style.backgroundImage = t.thumbnail ? `url('${U.attr(t.thumbnail)}')` : 'none';
    const cover = el.querySelector('#pcover-img');
    if (cover) {
      if (t.thumbnail) { cover.innerHTML = `<img src="${U.attr(t.thumbnail)}" alt="">`; }
      else cover.innerHTML = `<div style="width:100%;height:100%;display:grid;place-items:center">${window.Icon('music', 56)}</div>`;
    }
    const title = el.querySelector('.ptitle'); if (title) title.textContent = t.title;
    const artist = el.querySelector('.partist'); if (artist) artist.textContent = [t.artist, t.album].filter(Boolean).join(' · ');
    const heart = el.querySelector('.heart');
    if (heart) { heart.classList.toggle('on', liked); heart.innerHTML = window.Icon(liked ? 'heartFill' : 'heart'); }
    const pp = el.querySelector('[data-act="toggle"]'); if (pp) pp.innerHTML = window.Icon(Player.playing ? 'pause' : 'play', 26);
  }

  Views.player = async function (el, params) {
    const t = Player.current();
    if (!t) { el.innerHTML = `<div class="player"><div class="pshell"><div class="ptop"><div class="brandline">VeloMusic <small>WEB</small></div><button class="icon-btn" data-act="close-player" style="color:#fff">${window.Icon('chevronDown')}</button></div><div class="pbody">${UI.empty('playCircle', '재생할 곡이 없습니다', '검색이나 홈에서 곡을 골라 주세요.', { act: 'go', label: '음악 찾기', q: '#/search' })}</div></div></div>`; return; }
    if (params && params.tab === 'related') panel = 'related';
    el.innerHTML = `<div class="player">
      <div class="pbg" style="${t.thumbnail ? `background-image:url('${U.attr(t.thumbnail)}')` : ''}"></div>
      <div class="pveil"></div>
      <div class="pshell">
        <div class="ptop">
          <button class="brandline" data-act="close-player" style="color:#fff;background:none">VeloMusic <small>WEB</small></button>
          <div class="ptabs">
            <button class="${panel === 'lyrics' ? 'on' : ''}" data-act="player-tab" data-tab="lyrics">${window.Icon('lyrics', 16)}가사</button>
            <button class="${panel === 'queue' ? 'on' : ''}" data-act="player-tab" data-tab="queue">${window.Icon('queue', 16)}대기열</button>
            <button class="${panel === 'related' ? 'on' : ''}" data-act="player-tab" data-tab="related">${window.Icon('music', 16)}관련 음악</button>
          </div>
          <div style="display:flex;gap:4px">
            <button class="icon-btn" data-act="fullscreen" aria-label="전체 화면" style="color:#fff;width:36px;height:36px">${window.Icon('external', 18)}</button>
            <button class="icon-btn" data-act="close-player" aria-label="닫기" style="color:#fff">${window.Icon('chevronDown')}</button>
          </div>
        </div>
        <div class="pbody">
          <div class="pleft">
            <div class="pcover" id="pcover-img"></div>
            <div class="pmeta">
              <div style="min-width:0;flex:1"><h1 class="ptitle">${U.esc(t.title)}</h1><div class="partist">${U.esc(t.artist || '')}</div></div>
              <button class="heart ${window.Store.isLiked(t.id) ? 'on' : ''}" data-act="like-current" aria-label="좋아요">${window.Icon('heart')}</button>
            </div>
            <div class="seek" id="pseek" role="slider" aria-label="재생 위치" tabindex="0">
              <div class="track"><div class="fill" id="pfill"></div><div class="knob" id="pknob"></div></div>
            </div>
            <div style="display:flex;justify-content:space-between;font-size:11.5px;color:rgba(255,255,255,.55);font-variant-numeric:tabular-nums;margin-top:4px"><span id="pcur">0:00</span><span id="pdur">${U.time(Player.duration || t.duration || 0)}</span></div>
            <div class="pstatus" id="pstatus" hidden><span class="dot"></span><span id="pstatus-t"></span></div>
            <div class="pcontrols">
              <button class="sm ${Player.shuffle ? 'on' : ''}" data-act="shuffle" aria-label="셔플">${window.Icon('shuffle')}</button>
              <button data-act="prev" aria-label="이전 곡">${window.Icon('prev')}</button>
              <button class="pp" data-act="toggle" aria-label="${Player.playing ? '일시정지' : '재생'}">${window.Icon(Player.playing ? 'pause' : 'play', 26)}</button>
              <button data-act="next" aria-label="다음 곡">${window.Icon('next')}</button>
              <button class="sm ${Player.repeat !== 'off' ? 'on' : ''}" data-act="repeat" aria-label="반복">${window.Icon(Player.repeat === 'one' ? 'repeatOne' : 'repeat')}</button>
            </div>
            <div class="psrc"><button class="pill" id="psrc" data-act="ly-source">가사 출처 <b style="margin-left:2px">${LY.data ? U.esc(LY.data.source) : '찾는 중'}</b></button></div>
            <div class="pvol">
              <button class="icon-btn" data-act="mute" style="color:#fff;width:34px;height:34px">${window.Icon(Player.muted ? 'volumeOff' : 'volume', 19)}</button>
              <input type="range" min="0" max="100" value="${Player.volume}" data-act="volume" aria-label="볼륨">
            </div>
          </div>
          <div class="pright">
            <div class="lyr-tools" id="lyr-tools"></div>
            <div class="lyrics-wrap"><div class="lyrics" id="lyrics" aria-live="polite"></div></div>
            <div class="lyr-more">스크롤하여 더 보기</div>
          </div>
        </div>
      </div>
    </div>`;

    paintInfo(el);
    setupSeek(el);
    el.querySelector('[data-act="volume"]')?.addEventListener('input', (e) => Player.setVolume(e.target.value));

    if (LY.trackId !== t.id) { LY.trackId = t.id; LY.data = null; LY.tr = null; LY.active = -1; LY.mode = window.Settings.get().wordLyrics === false ? 'line' : 'auto'; }
    LY.offset = Number(window.Store.state.lyricOffsets[t.id] || 0);
    el._ly = LY;

    renderPanel(el, t, panel);
    if (params && params.tab === 'lyrics' && window.innerWidth < 1024) setTimeout(() => el.querySelector('.pright')?.scrollIntoView({ behavior: 'smooth', block: 'start' }), 300);

    el._curId = t.id;
    if (unsub) unsub();
    unsub = Player.on(() => {
      if (!el.isConnected) { if (unsub) { unsub(); unsub = null; } return; }
      const nowT = Player.current();
      // a track picked from the queue/related rows: repaint the whole player
      if (nowT && el._curId && el._curId !== nowT.id) { App.render(); return; }
      updateProgress(el);
      if (panel === 'lyrics') tickLyrics(el);
      if (panel === 'queue') refreshQueuePanel(el);
    });
  };

  function setupSeek(el) {
    const seek = el.querySelector('#pseek'); if (!seek) return;
    let dragging = false;
    const ratioFrom = (e) => { const r = seek.getBoundingClientRect(); return U.clamp((e.clientX - r.left) / r.width, 0, 1); };
    const preview = (r) => {
      const d = Player.duration || 0;
      const fill = el.querySelector('#pfill'), knob = el.querySelector('#pknob'), cur = el.querySelector('#pcur');
      if (fill) fill.style.width = (r * 100) + '%';
      if (knob) knob.style.left = (r * 100) + '%';
      if (cur) cur.textContent = U.time(r * d);
    };
    seek.addEventListener('pointerdown', (e) => { dragging = true; seek.setPointerCapture(e.pointerId); preview(ratioFrom(e)); });
    seek.addEventListener('pointermove', (e) => { if (dragging) preview(ratioFrom(e)); });
    seek.addEventListener('pointerup', (e) => { if (!dragging) return; dragging = false; Player.seek(ratioFrom(e) * (Player.duration || 0)); });
    el._seekDragging = () => dragging;
  }

  function updateProgress(el) {
    const t = Player.current(); if (!t) return;
    const d = Player.duration || t.duration || 0;
    const ad = !!(Player.adActive && Player.adActive()) || !!Player.hold;
    if (!el._seekDragging || !el._seekDragging()) {
      const r = ad ? 0 : (d ? U.clamp(Player.position / d, 0, 1) : 0);
      const fill = el.querySelector('#pfill'), knob = el.querySelector('#pknob');
      if (fill) fill.style.width = (r * 100) + '%';
      if (knob) knob.style.left = (r * 100) + '%';
      const cur = el.querySelector('#pcur'); if (cur) cur.textContent = U.time(ad ? 0 : Player.position);
    }
    const seek = el.querySelector('#pseek'); if (seek) seek.classList.toggle('ad', ad);
    const status = el.querySelector('#pstatus');
    if (status) {
      const label = status.querySelector('#pstatus-t');
      const txt = ad ? '로딩 중…' : (Player.buffering && !Player.position ? '곡 준비 중…' : '');
      if (label) label.textContent = txt;
      status.hidden = !txt;
    }
    const dur = el.querySelector('#pdur'); if (dur) dur.textContent = U.time(d);
    const pp = el.querySelector('[data-act="toggle"]'); if (pp) pp.innerHTML = window.Icon(Player.playing ? 'pause' : 'play', 26);
    const heart = el.querySelector('.heart');
    if (heart) { const on = window.Store.isLiked(t.id); heart.classList.toggle('on', on); heart.innerHTML = window.Icon(on ? 'heartFill' : 'heart'); }
    const src = el.querySelector('#psrc');
    if (src) src.innerHTML = `가사 출처 <b style="margin-left:2px">${LY.data ? U.esc(LY.data.source) : LY.loading ? '찾는 중' : '없음'}</b>`;
  }

  async function renderPanel(el, t, which) {
    panel = which;
    el.querySelectorAll('[data-act="player-tab"]').forEach((b) => b.classList.toggle('on', b.dataset.tab === which));
    if (which === 'queue') {
      const box = el.querySelector('#lyrics'); const tools = el.querySelector('#lyr-tools');
      if (tools) tools.innerHTML = '';
      if (box) box.classList.add('related-list');
      paintQueuePanel(el);
      return;
    }
    if (which === 'related') {
      const box = el.querySelector('#lyrics'); const tools = el.querySelector('#lyr-tools');
      if (tools) tools.innerHTML = '';
      if (box) box.innerHTML = `<div class="lyr-empty">비슷한 곡을 찾는 중</div>`;
      const list = await API.related(t, { limit: 24 });
      if (!box || !box.isConnected) return;
      box.classList.add('related-list');
      box.innerHTML = list.length
        ? `<div class="rel-head">이 곡과 함께 들을 만한 ${list.length}곡</div>` + list.map((x) => `<button class="row rel-row" data-act="play-related" data-id="${U.attr(x.id)}">${UI.art(x.thumbnail)}<div class="rmain"><div class="rtitle">${U.esc(x.title)}</div><div class="rsub">${U.esc(x.artist)}</div></div><span class="rtime">${x.duration ? U.time(x.duration) : ''}</span></button>`).join('')
        : `<div class="lyr-empty">비슷한 곡을 찾지 못했습니다</div>`;
      el._related = list;
      return;
    }
    renderTools(el, t);
    if (!LY.data) loadLyrics(el, t, false);
    else { renderLyrics(el); if (window.Settings.get().translate) translateLyrics(el, t); tickLyrics(el); }
  }
  Views.setPanel = (el, which) => { const t = Player.current(); if (t) renderPanel(el, t, which); };
  Views.renderPanel = renderPanel;

  // queue panel inside the full player: tap any row to jump to it
  function paintQueuePanel(el) {
    const box = el.querySelector('#lyrics'); if (!box) return;
    const q = Player.queue || [];
    if (!q.length) { box.innerHTML = `<div class="lyr-empty">대기열이 비어 있습니다</div>`; return; }
    const upNext = Math.max(0, q.length - Player.index - 1);
    box.innerHTML = `<div class="rel-head">대기열 ${q.length}곡 · 다음 ${upNext}곡</div>` + q.map((t, i) => `
      <button class="row rel-row qp-row ${i === Player.index ? 'on' : ''}" data-act="play-queue" data-i="${i}">
        ${UI.art(t.thumbnail)}
        <div class="rmain"><div class="rtitle">${i === Player.index ? `<span class="qnow">${window.Icon(Player.playing ? 'pause' : 'play', 12)}</span>` : `<span class="qidx">${i + 1}</span>`}${U.esc(t.title)}</div><div class="rsub">${U.esc(t.artist || '')}</div></div>
        <span class="rtime">${t.duration ? U.time(t.duration) : ''}</span>
      </button>`).join('')
      + `<div class="lyr-empty tiny qp-fill" style="display:${Player.filling && Player.filling() ? '' : 'none'}">이 곡과 어울리는 추천을 뒤에 채우는 중…</div>`;
  }
  function refreshQueuePanel(el) {
    if (panel !== 'queue') return;
    const box = el.querySelector('#lyrics'); if (!box) return;
    const rows = box.querySelectorAll('.qp-row');
    if (rows.length !== (Player.queue || []).length) { paintQueuePanel(el); return; }
    rows.forEach((r, i) => {
      r.classList.toggle('on', i === Player.index);
      const title = r.querySelector('.rtitle');
      const t = Player.queue[i];
      if (!title || !t) return;
      const mark = i === Player.index ? `<span class="qnow">${window.Icon(Player.playing ? 'pause' : 'play', 12)}</span>` : `<span class="qidx">${i + 1}</span>`;
      const want = `${mark}<span class="qtx">${U.esc(t.title)}</span>`;
      if (title.dataset.sig !== want) { title.dataset.sig = want; title.innerHTML = want; }
    });
    const head = box.querySelector('.rel-head');
    if (head) head.textContent = `대기열 ${Player.queue.length}곡 · 다음 ${Math.max(0, Player.queue.length - Player.index - 1)}곡`;
    const note = box.querySelector('.qp-fill');
    if (note) note.style.display = Player.filling && Player.filling() ? '' : 'none';
  }
  Views.paintQueuePanel = paintQueuePanel;

  function renderTools(el, t) {
    const box = el.querySelector('#lyr-tools'); if (!box) return;
    const d = LY.data;
    const wordOk = d && d.lines && d.lines.some((l) => l.words);
    box.innerHTML = `
      <button class="pill ${LY.mode !== 'line' ? 'on' : ''}" data-act="ly-mode" data-v="auto">${wordOk ? '단어별' : '자동'}</button>
      <button class="pill ${LY.mode === 'line' ? 'on' : ''}" data-act="ly-mode" data-v="line">줄별</button>
      <button class="pill ${window.Settings.get().translate ? 'on' : ''}" data-act="ly-tr">번역 ${window.Settings.get().translate ? 'ON' : 'OFF'}</button>
      <button class="pill" data-act="ly-reload">다시 찾기</button>
      ${LY.offset ? `<button class="pill" data-act="ly-offset">${(LY.offset / 1000).toFixed(1)}초</button>` : ''}`;
  }

  async function loadLyrics(el, t, fresh) {
    const box = el.querySelector('#lyrics'); if (!box) return;
    if (LY.loading) return;
    const seq = ++LY.seq;
    LY.loading = true;
    box.innerHTML = `<div class="lyr-empty"><span class="spinner" style="margin:0 auto 12px"></span>가사를 찾는 중</div>`;
    let data = null;
    try {
      if (LY.provider === 'auto' || !LY.provider) data = await API.findLyrics(t, { force: fresh });
      else data = await loadFromProvider(t, LY.provider);
    } catch (e) { data = null; }
    LY.loading = false;
    if (seq !== LY.seq || !box.isConnected) return;
    LY.data = data;
    if (!data || !data.lines || !data.lines.length) {
      box.innerHTML = `<div class="lyr-empty">가사를 찾지 못했습니다.<br>가사가 없는 곡이거나 이 네트워크에서 제공처가 막혀 있을 수 있습니다.<br><button class="btn ghost sm" style="margin:14px auto 0;color:#111;background:#fff;border:0" data-act="ly-reload">다시 찾기</button><br><button class="linkbtn" style="color:rgba(255,255,255,.6);margin-top:10px" data-act="ly-source">다른 제공처 선택</button></div>`;
      renderTools(el, t); updateProgress(el);
      return;
    }
    renderLyrics(el);
    renderTools(el, t);
    if (window.Settings.get().translate) translateLyrics(el, t);
    LY.active = -1; tickLyrics(el);
    updateProgress(el);
  }

  async function loadFromProvider(t, name) {
    const title = t.title.replace(/\s*\(.*?(feat|with|ft)\..*?\)/i, '').trim();
    const artist = (t.artist || '').split(/,|&|feat\./i)[0].trim();
    if (name === 'LRCLIB') {
      const r = await API.lyrics.lrclibGet(title, artist, t.album, t.duration);
      if (r && (r.syncedLyrics || r.plainLyrics)) return { source: 'LRCLIB', synced: !!r.syncedLyrics, lines: r.syncedLyrics ? API.parseLrc(r.syncedLyrics) : r.plainLyrics.split(/\r?\n/).filter(Boolean).map((text) => ({ t: null, text })) };
    }
    if (name === 'lyrics.ovh') {
      const txt = await API.lyrics.ovh(title, artist);
      if (txt) return { source: 'lyrics.ovh', synced: false, lines: txt.split(/\r?\n/).map((x) => x.trim()).filter(Boolean).map((text) => ({ t: null, text })) };
    }
    if (name === 'NetEase') {
      const r = await API.lyrics.netease(`${title} ${artist}`, t);
      if (r) return { source: 'NetEase', synced: true, lines: r.lines };
    }
    return null;
  }

  function renderLyrics(el) {
    const box = el.querySelector('#lyrics'); if (!box || !LY.data) return;
    const lines = LY.data.lines;
    const synced = lines.some((l) => l.t != null);
    box.innerHTML = lines.map((l, i) => `<div class="lyr-line ${synced ? '' : 'plain'}" data-i="${i}" data-t="${l.t != null ? l.t : ''}">${wordsHtml(l)}</div>`).join('') + (!synced ? `<div class="lyr-empty tiny">시간 정보가 없는 가사입니다 · ${U.esc(LY.data.source)}</div>` : '');
  }

  function wordsHtml(l) {
    if (!l.words || l.words.length < 2) return `<span class="w" style="background-size:100% 100%">${U.esc(l.text)}</span>`;
    return l.words.map((w) => `<span class="w" data-wt="${w.t}">${U.esc(w.w)}</span>`).join('');
  }

  async function translateLyrics(el, t) {
    if (LY.tr || !LY.data) return;
    const lines = LY.data.lines;
    try {
      const out = await API.translateLines(lines, 'ko');
      if (!out) { U.toast('번역을 불러오지 못했습니다 · 잠시 뒤 다시 시도해 주세요'); return; }
      LY.tr = out;
      el.querySelectorAll('.lyr-line').forEach((node, i) => {
        if (!out[i] || !out[i].trim()) return;
        if (node.querySelector('.tr')) return;
        const s = document.createElement('span'); s.className = 'tr'; s.textContent = out[i];
        node.appendChild(s);
      });
    } catch {}
  }

  function tickLyrics(el) {
    const box = el.querySelector('#lyrics'); if (!box || !LY.data) return;
    const lines = LY.data.lines; if (!lines) return;
    const pos = Player.position + (LY.offset || 0) / 1000;
    const nodes = box.querySelectorAll('.lyr-line');
    let idx = -1;
    for (let i = 0; i < lines.length; i++) {
      const t0 = lines[i].t; if (t0 == null) continue;
      if (t0 <= pos + 0.12) idx = i; else break;
    }
    if (idx !== LY.active) {
      LY.active = idx;
      nodes.forEach((n, i) => n.classList.toggle('on', i === idx));
      if (idx >= 0 && nodes[idx]) scrollToLine(box, nodes[idx]);
    }
    if (idx >= 0 && lines[idx].words && LY.mode !== 'line') {
      const node = nodes[idx];
      const next = lines[idx + 1] && lines[idx + 1].t != null ? lines[idx + 1].t : pos + 4;
      const ws = node.querySelectorAll('.w');
      ws.forEach((wEl, wi) => {
        const wt = Number(wEl.dataset.wt);
        const wEnd = wi + 1 < ws.length ? Number(ws[wi + 1].dataset.wt) : next;
        const p = U.clamp((pos - wt) / Math.max(0.001, wEnd - wt), 0, 1);
        wEl.style.setProperty('--p', (p * 100) + '%');
        wEl.classList.toggle('done', p >= 1);
      });
    } else if (idx >= 0) {
      const node = nodes[idx];
      const start = lines[idx].t != null ? lines[idx].t : pos;
      const end = lines[idx + 1] && lines[idx + 1].t != null ? lines[idx + 1].t : start + 4;
      const p = U.clamp((pos - start) / Math.max(0.4, end - start), 0, 1);
      const lineMode = LY.mode === 'line';
      node.querySelectorAll('.w').forEach((wEl) => {
        // line mode: the whole line lights at once
        const on = lineMode ? true : p >= 0.985;
        wEl.style.setProperty('--p', (lineMode ? 100 : p * 100) + '%');
        wEl.classList.toggle('done', on);
      });
    }
  }

  let scrollRaf = null;
  function scrollToLine(box, node) {
    const target = node.offsetTop - box.clientHeight * 0.4 + node.clientHeight / 2;
    cancelAnimationFrame(scrollRaf);
    const step = () => {
      const diff = target - box.scrollTop;
      if (Math.abs(diff) < 1.2) { box.scrollTop = target; return; }
      box.scrollTop += diff * 0.16;
      scrollRaf = requestAnimationFrame(step);
    };
    step();
  }

  // lyric tools
  Views.lyMode = (el, v) => {
    const t = Player.current(); if (!t) return;
    LY.mode = v; LY.active = -1;
    renderLyrics(el); renderTools(el, t); tickLyrics(el);
    if (window.Settings.get().translate) translateLyrics(el, t);
  };
  Views.lyTranslate = (el, force) => {
    const t = Player.current(); if (!t) return;
    const on = force != null ? force : !window.Settings.get().translate;
    window.Settings.set({ translate: on });
    if (on) translateLyrics(el, t); else el.querySelectorAll('.lyr-line .tr').forEach((n) => n.remove());
    renderTools(el, t);
    U.toast(on ? '가사 번역을 켰습니다' : '가사 번역을 껐습니다');
  };
  Views.lySource = (el) => {
    const t = Player.current(); if (!t) return;
    const cur = LY.provider || 'auto';
    const rows = [['auto', '자동', 'LRCLIB → 다른 출처 순서'], ['LRCLIB', 'LRCLIB', '싱크 가사 1순위'], ['lyrics.ovh', 'lyrics.ovh', '줄만 있는 가사'], ['NetEase', 'NetEase', '싱크 가사 · 네트워크에 따라 막힘']];
    U.sheet({
      title: '가사 제공처', sub: '지금 곡의 가사를 어디서 가져올지 고릅니다',
      body: `<div class="sheet-list">${rows.map(([k, l, d]) => `<button class="sheet-item" data-src="${k}">${window.Icon(k === cur ? 'check' : 'lyrics')}<span style="flex:1"><b style="display:block;font-size:14px">${l}</b><small style="color:var(--muted-2);font-weight:500">${d}</small></span></button>`).join('')}</div>`,
      onMount: (body, close) => body.addEventListener('click', (ev) => {
        const b = ev.target.closest('[data-src]'); if (!b) return;
        LY.provider = b.dataset.src; LY.data = null; LY.tr = null; close();
        loadLyrics(el, t, true);
      }),
    });
  };
  Views.lyReload = (el) => { const t = Player.current(); if (t) { LY.data = null; LY.tr = null; loadLyrics(el, t, true); } };
  Views.lyOffset = (el) => {
    const t = Player.current(); if (!t) return;
    U.sheet({
      title: '가사 싱크', sub: '이 곡에만 적용되고 저장됩니다',
      body: `<div style="display:flex;gap:8px;margin-top:8px"><button class="btn ghost" style="flex:1" data-off="-500">-0.5초</button><button class="btn ghost" style="flex:1" data-off="-200">-0.2초</button><button class="btn ghost" style="flex:1" data-off="200">+0.2초</button><button class="btn ghost" style="flex:1" data-off="500">+0.5초</button></div>
        <button class="btn line" style="width:100%;margin-top:10px" data-off="reset">0으로 되돌리기</button>`,
      onMount: (body, close) => body.addEventListener('click', (ev) => {
        const b = ev.target.closest('[data-off]'); if (!b) return;
        if (b.dataset.off === 'reset') window.Store.setLyricOffset(t.id, 0);
        else window.Store.setLyricOffset(t.id, Number(window.Store.state.lyricOffsets[t.id] || 0) + Number(b.dataset.off));
        LY.offset = Number(window.Store.state.lyricOffsets[t.id] || 0);
        close(); renderTools(el, t); U.toast('가사 싱크를 맞췄습니다');
      }),
    });
  };

  // ============ queue ============
  Views.queue = async function (el) {
    const q = Player.queue;
    const autoplay = !window.Settings || window.Settings.get().autoplay !== false;
    el.innerHTML = `<div class="page">
      <div class="lib-top"><div><h1 class="h1">대기열</h1><div class="sub mt8">${q.length}곡 · 손잡이를 끌어 순서를 바꿉니다${autoplay ? ' · 추천 곡이 자동으로 이어집니다' : ''}</div></div>
        <div style="display:flex;gap:8px"><button class="btn ghost sm" data-act="clear-queue" ${q.length ? '' : 'disabled'}>비우기</button><button class="btn sm" data-act="close-queue">닫기</button></div></div>
      <div class="qsheet mt12" id="qlist">
        ${q.length ? q.map((t, i) => `<div class="qrow ${i === Player.index ? 'now' : ''}" data-i="${i}" draggable="true">
          <span class="grip" data-act="grip">${window.Icon('drag')}</span>
          ${UI.art(t.thumbnail)}
          <span class="qt" data-act="play-queue" data-i="${i}"><b>${U.esc(t.title)}</b><span>${U.esc(t.artist)}</span></span>
          <button class="icon-btn" data-act="queue-remove" data-i="${i}" aria-label="빼기" style="width:30px;height:30px">${window.Icon('close', 16)}</button>
        </div>`).join('') : UI.empty('queue', '대기열이 비어 있습니다', '곡을 재생하면 다음 곡들이 여기에 쌓입니다.')}
      </div></div>`;
    window.bindDrag(el.querySelector('#qlist'), (from, to) => { Player.move(from, to); Views.queue(el); });
  };

  // ============ artist / album / collection ============
  // What this account already has of one artist: likes, recents, playlists, history.
  // Shown first so an artist page is never empty while the catalogues are answering.
  function localArtistRows(names) {
    const st = window.Store.state;
    const ok = (a) => API.artistMatches(a, names);
    const out = [], seen = new Set();
    const add = (t) => {
      if (!t || !t.title || !ok(t.artist)) return;
      const id = t.id || t.trackId || t.title;
      if (seen.has(id)) return;
      seen.add(id);
      out.push(Object.assign({}, t, { id }));
    };
    st.favorites.forEach(add);
    st.recent.forEach(add);
    st.playlists.forEach((p) => (p.tracks || []).forEach(add));
    st.playEvents.forEach((e) => add({
      id: e.trackId, title: e.title, artist: e.artist, thumbnail: e.thumbnail,
      duration: Math.round((e.durationMs || 0) / 1000) || 0, kind: 'MUSIC', match: `${e.title} ${e.artist}`,
    }));
    return out;
  }

  Views.artist = async function (el, name) {
    const names = API.artistNames(name);
    const followed = window.Store.isFollowing(name);
    const alias = names.slice(1).join(' · ');
    el.innerHTML = `<div class="page">
      <div style="display:flex;align-items:flex-end;gap:20px;margin-top:6px">
        <div class="art round artist-photo" id="artist-photo" style="width:104px;height:104px;border-radius:50%">${window.Icon('music', 34)}</div>
        <div style="min-width:0"><h1 class="h1">${U.esc(name)}</h1><div class="sub mt8" id="artist-sub">아티스트${alias ? ' · ' + U.esc(alias) : ''}</div></div>
      </div>
      <div style="display:flex;gap:8px;margin-top:18px"><button class="btn sm ${followed ? 'ghost' : ''}" data-act="follow-artist" data-name="${U.attr(name)}">${followed ? '팔로잉' : '팔로우'}</button>
      <button class="btn ghost sm" data-act="artist-play" data-name="${U.attr(name)}">전체 재생</button></div>
      <div id="asongs" class="mt20">${UI.skeletonRows(6)}</div>
      <div id="avideos"></div>
    </div>`;

    const box = el.querySelector('#asongs');
    const sub = el.querySelector('#artist-sub');
    let shown = [];
    const paint = (list, note) => {
      if (!box || !box.isConnected) return;
      shown = list;
      el._list = list;
      if (sub) sub.textContent = `아티스트${alias ? ' · ' + alias : ''}${list.length ? ' · ' + list.length + '곡' : ''}`;
      box.innerHTML = list.length
        ? (note ? `<div class="sub" style="margin-bottom:10px">${U.esc(note)}</div>` : '') + Views.tableRows(list)
        : '';
    };

    let local = [];
    try {
      local = localArtistRows(names);
      if (local.length) paint(local, `보관함의 ${local.length}곡`);
      const note = (n) => (local.length ? `보관함 ${local.length}곡 포함 · ${n}곡` : '');
      const res = await API.artistSongs(name, { limit: 40 }, (part) => {
        const merged = API.artistMerge(part, local, 60, names);
        if (merged.length) paint(merged, note(merged.length));
      });
      const list = API.artistMerge(res.tracks, local, 60, names);
      if (list.length) paint(list, note(list.length));
      else if (box) box.innerHTML = UI.empty('music', '곡을 찾지 못했습니다', `${names.join(' · ')} 이름으로 찾아봤지만 곡이 나오지 않습니다.`, { act: 'go', label: '직접 검색', q: '#/search?q=' + encodeURIComponent(name) });

      // real profile image: official art first, the artist's own cover art as fallback
      const photo = el.querySelector('#artist-photo');
      API.artistImage(name, list.length ? list : local).then((url) => {
        if (!url || !photo || !photo.isConnected) return;
        photo.classList.remove('fallback');
        photo.innerHTML = `<img src="${U.attr(url)}" alt="" loading="lazy" decoding="async">`;
      }).catch(() => {});
    } catch (e) {
      if (!shown.length && box) box.innerHTML = UI.empty('music', '곡을 불러오지 못했습니다', U.netErr(e));
    }

    (async () => {
      try {
        const vids = await API.ytSearch(names[0] + ' 뮤직비디오', 'videos');
        const vbox = el.querySelector('#avideos'); if (!vbox || !vids || !vids.length) return;
        vbox.innerHTML = UI.section('영상', null, `<div class="grid">${vids.slice(0, 6).map((v) => `<button class="card" data-act="video" data-vid="${U.attr(v.videoId || v.id)}" data-tk="${UI.reg(v)}"><div class="art" style="aspect-ratio:16/9"><img src="${U.attr(v.thumbnail)}" alt="" loading="lazy"></div><div class="c-title">${U.esc(v.title)}</div><div class="c-sub">${U.esc(v.artist)}</div></button>`).join('')}</div>`);
      } catch {}
    })();
  };


  Views.album = async function (el, id) {
    el.innerHTML = `<div class="page"><div id="al" class="mt12">${UI.skeletonRows(6)}</div></div>`;
    try {
      const list = await API.itunes.lookup(id, 'song');
      const songs = list.filter((t) => t.title);
      const box = el.querySelector('#al'); if (!box) return;
      if (!songs.length) { box.innerHTML = UI.empty('music', '앨범을 불러오지 못했습니다', '잠시 뒤 다시 시도해 주세요.'); return; }
      const first = songs[0];
      el._list = songs;
      box.innerHTML = `<div class="pl-hero"><div class="blurband"><i style="left:0;background:url('${U.attr(first.thumbnail)}') center/cover"></i><i style="right:0;background:url('${U.attr(first.thumbnail)}') center/cover"></i></div>
        <div class="pl-in"><div class="cover4" style="display:block">${first.thumbnail ? `<img src="${U.attr(first.thumbnail)}" alt="">` : ''}</div>
        <div class="pl-info"><div class="label">ALBUM</div><h1>${U.esc(first.album || '')}</h1>
          <div class="meta"><span class="avatar">V</span><span>${U.esc(first.artist)}</span><span>·</span><span>${songs.length}곡</span></div>
          <div class="actions"><button class="btn" data-act="album-play">${window.Icon('play', 17)}재생</button><button class="btn line" data-act="album-add">재생목록에 추가</button></div></div></div></div>
        <div class="mt20">${Views.tableRows(songs)}</div>`;
    } catch (e) { const box = el.querySelector('#al'); if (box) box.innerHTML = UI.empty('music', '앨범을 불러오지 못했습니다', U.netErr(e)); }
  };

  Views.collection = async function (el, params) {
    el.innerHTML = `<div class="page"><h1 class="h1">추천</h1><div id="col" class="mt16">${UI.skeletonRows(6)}</div></div>`;
    const stats = window.Store.stats();
    const artist = stats.topArtists[0] ? stats.topArtists[0][0] : (window.Store.state.favorites[0] && window.Store.state.favorites[0].artist);
    try {
      let list = [];
      if (artist) list = await API.itunes.search(artist, { limit: 40 });
      if (list.length < 10) list = list.concat(await API.itunes.chart(40));
      const liked = new Set(window.Store.state.favorites.map((f) => f.id));
      list = list.filter((t, i, arr) => arr.findIndex((x) => x.id === t.id) === i && !liked.has(t.id)).slice(0, 40);
      const box = el.querySelector('#col'); if (!box) return;
      el._list = list;
      box.innerHTML = list.length ? `<div class="sub" style="margin-bottom:12px">${artist ? U.esc(artist) + ' 주변으로' : '지금 많이 듣는 곡'}</div>${Views.tableRows(list)}` : UI.empty('music', '추천할 곡이 없습니다', '먼저 몇 곡을 들어 보세요.');
    } catch (e) { const box = el.querySelector('#col'); if (box) box.innerHTML = UI.empty('music', '추천을 불러오지 못했습니다', U.netErr(e)); }
  };
})();
