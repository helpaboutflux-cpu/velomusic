/* Velo Connect — the account's other devices, playing.
 *
 * The same two rows the Android app keeps in the LK store (`user_sync_data` of the
 * soft-hub Supabase project):
 *
 *   velomusic:now:<device>   what that device is playing (v2, with the queue rows)
 *   velomusic:cmd:<device>   the last key pressed for that device
 *
 * Each device writes only its own keys, so two devices never overwrite one another's
 * state, and the phone reads the web's row exactly as it reads the tablet's.
 *
 * 1.4.0 — the card no longer takes the top of the home screen. The bottom mini player
 * carries a small chip on its right: a dot that pulses while the other device plays and
 * the device's name. Pressing it opens a panel above the bar with the cover, title,
 * artist, position, previous / play·pause / next and the queue; nothing the old card did
 * is gone, it just lives in the panel. When this browser has no song of its own the bar
 * itself becomes the other device's bar, so the remote is still reachable from anywhere.
 */
(function () {
  const U = window.U;
  const PROJECT = 'https://dgqagaiaykmrmmyxqtol.supabase.co';
  const ANON = 'sb_publishable_RJ0U_IQwByuK-3Sqa9j0uQ_l_7AmZEY';
  const NOW_PREFIX = 'velomusic:now:';
  const CMD_PREFIX = 'velomusic:cmd:';
  const LS_DEVICE = 'velomusic.connect.device';

  const LIVE_MS = 3 * 60e3;      // a device silent for 3 minutes is not "now playing"
  const CMD_MS = 90e3;           // a key older than this is stale and never carried out
  const POLL_MS = 9000;
  const PUBLISH_MS = 12000;      // keep the row warm even while nothing changes
  const PUBLISH_MIN_MS = 2500;   // never write on every player event
  const MAX_ROWS = 60;           // the same cut the app makes

  const C = {
    peer: null,        // the other device that is playing, newest first
    peers: [],
    self: null,        // a small summary of what this browser last published
    sending: null,
    lastPublish: 0,
    lastCmdId: null,
    published: [],     // the rows of the last published queue, for a jump aimed at us
    ui: { queueOpen: false, panelOpen: false },
    listeners: new Set(),
  };

  let loop = null;
  let busy = false;
  let dirty = false;
  let dirtyTimer = null;
  let lastSig = '';
  let lastChipSig = '';
  let remoteMode = null;   // whether the bottom bar is the other device's bar

  const cfg = () => (window.Settings ? window.Settings.get() : {});
  const enabled = () => cfg().connect !== false;
  const signedIn = () => !!(window.Sync && window.Sync.session);

  C.on = (fn) => { C.listeners.add(fn); return () => C.listeners.delete(fn); };
  function emit() { C.listeners.forEach((fn) => { try { fn(C); } catch (e) { console.warn(e); } }); paint(); }

  // ---------- this device ----------
  const randomId = () => {
    try { return (crypto.randomUUID ? crypto.randomUUID() : String(Math.random())).replace(/-/g, '').slice(0, 8); }
    catch { return String(Math.random()).slice(2, 10); }
  };

  C.deviceId = () => {
    try {
      const known = localStorage.getItem(LS_DEVICE);
      // The app reads the key as `velomusic:now:<device>` and shows the row it finds;
      // the `web-` prefix is what tells the phone at a glance that this row is a browser.
      if (known) {
        if (/^web/i.test(known)) return known;
        const next = 'web-' + known.replace(/^-?/, '');
        localStorage.setItem(LS_DEVICE, next);
        return next;
      }
      const fresh = 'web-' + randomId().slice(0, 6);
      localStorage.setItem(LS_DEVICE, fresh);
      return fresh;
    } catch { return 'web-000001'; }
  };

  const platform = () => {
    const ua = navigator.userAgent || '';
    if (/Android/i.test(ua)) return 'Android';
    if (/iPhone|iPad|iPod/i.test(ua)) return 'iPhone';
    if (/Windows/i.test(ua)) return 'Windows';
    if (/Macintosh|Mac OS X/i.test(ua)) return 'Mac';
    if (/CrOS/i.test(ua)) return 'ChromeOS';
    if (/Linux/i.test(ua)) return 'Linux';
    return '브라우저';
  };

  C.deviceName = () => `웹 · ${platform()}`;

  // ---------- REST (the LK store, one row per key) ----------
  async function restGet(query) {
    const t = await window.Sync.token().catch(() => null);
    if (!t) return null;
    const r = await fetch(`${PROJECT}/rest/v1/user_sync_data?${query}`, {
      headers: { apikey: ANON, Authorization: 'Bearer ' + t, Accept: 'application/json' },
    });
    if (!r.ok) throw new Error('row ' + r.status);
    return r.json();
  }

  async function rowValue(query) {
    const rows = await restGet(query);
    return (Array.isArray(rows) && rows[0] && rows[0].value) || null;
  }

  async function putRow(key, value) {
    const t = await window.Sync.token().catch(() => null);
    if (!t) return false;
    const session = window.Sync.session || {};
    const row = { user_id: session.user_id || '', key, value };
    const r = await fetch(`${PROJECT}/rest/v1/user_sync_data?on_conflict=user_id,key`, {
      method: 'POST',
      headers: {
        apikey: ANON,
        Authorization: 'Bearer ' + t,
        'Content-Type': 'application/json',
        Prefer: 'resolution=merge-duplicates,return=minimal',
      },
      body: JSON.stringify([row]),
    });
    return r.ok;
  }

  // ---------- what this browser is playing ----------
  /**
   * The account's snapshot of this device, in the exact shape the Android app writes
   * (v1.8.0): the queue from its first row, `queueIndex` as the row this device is on,
   * `queue` as its length. The phone reads web's row with the same code it reads a
   * tablet's, so the whole queue and the current row are the same there.
   */
  function snapshot() {
    const P = window.Player;
    if (!P) return null;
    const cur = P.current && P.current();
    if (!cur) return null;
    const queue = Array.isArray(P.queue) ? P.queue : [];
    const rows = [];
    for (let i = 0; i < queue.length && rows.length < MAX_ROWS; i++) {
      const t = queue[i];
      if (!t || !t.id) continue;
      rows.push({
        id: t.id,
        title: t.title || '',
        artist: t.artist || '',
        thumbnail: t.thumbnail || null,
        dur: Math.round(Number(t.duration) || 0),
      });
    }
    return {
      v: 2,
      deviceId: C.deviceId(),
      device: C.deviceName(),
      trackId: cur.id || '',
      title: cur.title || '',
      artist: cur.artist || '',
      thumbnail: cur.thumbnail || null,
      playing: !!P.playing,
      pos: Math.round((Number(P.position) || 0) * 1000),
      queue: queue.length || rows.length,
      queueIndex: P.index >= 0 ? P.index : 0,
      queueList: rows,
      at: Date.now(),
    };
  }

  async function publish(force) {
    if (!enabled() || !signedIn()) return false;
    const snap = snapshot();
    if (!snap) return false;
    C.self = { title: snap.title, artist: snap.artist, playing: snap.playing, queue: snap.queueList.length, at: snap.at };
    const now = Date.now();
    const due = now - C.lastPublish >= PUBLISH_MS;
    const changed = dirty && now - C.lastPublish >= PUBLISH_MIN_MS;
    if (!force && !due && !changed) { paint(); return false; }
    dirty = false;
    C.lastPublish = now;
    C.published = snap.queueList.map((r) => r.id);
    return putRow(NOW_PREFIX + snap.deviceId, snap).catch(() => false);
  }

  // ---------- the other devices ----------
  async function readPeers() {
    const query = `select=key,value&key=like.${encodeURIComponent(NOW_PREFIX)}*`;
    const rows = await restGet(query);
    const mine = C.deviceId();
    const now = Date.now();
    const list = (rows || [])
      .map((r) => (r && r.value) || null)
      .filter((v) => v && v.deviceId && v.deviceId !== mine)
      .filter((v) => Number(v.at) > 0 && now - Number(v.at) <= LIVE_MS)
      .sort((a, b) => Number(b.at) - Number(a.at));
    return list;
  }

  async function readCommand() {
    const value = await rowValue(`select=key,value&key=eq.${encodeURIComponent(CMD_PREFIX + C.deviceId())}`);
    if (!value) return;
    const id = String(value.id || '');
    const action = String(value.action || '');
    if (!id || !action || id === C.lastCmdId) return;
    if (String(value.from || '') === C.deviceId()) return;
    const at = Number(value.at || 0);
    if (!at || Date.now() - at > CMD_MS) return;
    C.lastCmdId = id;
    apply(action, Number(value.index), String(value.trackId || ''));
    putRow(CMD_PREFIX + C.deviceId(), { id, action: '', from: C.deviceId(), at }).catch(() => {});
    publish(true).catch(() => {});
  }

  /** A row of this device's published queue: go there. */
  function jumpToPublished(index, trackId) {
    const P = window.Player;
    if (!P) return;
    const queue = P.queue || [];
    // The row's own id first: a queue that moved on between the two polls still lands
    // on the song the other device pointed at, not on whatever now sits at that index.
    let i = trackId ? queue.findIndex((t) => t && t.id === trackId) : -1;
    if (i < 0 && index >= 0) {
      const id = C.published[index];
      if (id) i = queue.findIndex((t) => t && t.id === id);
    }
    if (i < 0 && index >= 0 && index < queue.length) i = index;
    if (i < 0) return;
    if (i === P.index) P.seek(0);
    else P.playIndex(i);
    if (!P.playing) { try { P.toggle(); } catch {} }
  }

  function apply(action, index, trackId) {
    const P = window.Player;
    if (!P) return;
    switch (action) {
      case 'toggle': P.toggle(); break;
      case 'play':
        if (P.playing) break;
        // A browser that was restarted holds a queue but no sound: a "play" from the
        // phone starts the row it was left on.
        if (!P.current() && P.queue && P.queue.length) P.playIndex(Math.max(0, Math.min(P.index, P.queue.length - 1)));
        else P.toggle();
        break;
      case 'pause': if (P.playing) P.toggle(); break;
      case 'next': P.next(false); break;
      case 'previous': P.prev(); break;
      case 'jump': jumpToPublished(index, trackId); break;
      default: break;
    }
  }

  async function send(action, index, trackId) {
    const peer = C.peer;
    if (!peer || !action) return false;
    C.sending = action;
    emit();
    const cmd = { id: randomId(), action, from: C.deviceId(), at: Date.now() };
    if (index != null && index >= 0) cmd.index = index;
    if (trackId) cmd.trackId = trackId;
    const ok = await putRow(CMD_PREFIX + peer.deviceId, cmd).catch(() => false);
    if (C.sending === action) { C.sending = null; emit(); }
    if (!ok) U.toast('다른 기기에 신호를 보내지 못했습니다');
    return ok;
  }
  C.toggle = () => send('toggle');
  C.next = () => send('next');
  C.prev = () => send('previous');
  C.jump = (i) => {
    const rows = (C.peer && Array.isArray(C.peer.queueList)) ? C.peer.queueList : [];
    const row = rows[Number(i)] || null;
    return send('jump', Number(i), row ? row.id : '');
  };
  C.toggleQueue = (open) => {
    C.ui.queueOpen = open == null ? !C.ui.queueOpen : !!open;
    lastSig = '';
    paint(true);
  };

  // ---------- the loop ----------
  const sigOf = (p) => (p
    ? [p.deviceId, p.device, p.title, p.artist, p.thumbnail, p.playing ? 1 : 0, p.queueIndex, (p.queueList || []).length].join('|')
    : '');

  async function tick() {
    if (busy) return;
    if (!enabled() || !signedIn()) {
      if (C.peer || C.peers.length) { C.peer = null; C.peers = []; lastSig = ''; emit(); }
      return;
    }
    busy = true;
    try {
      await readCommand().catch(() => {});
      const peers = await readPeers();
      const next = peers[0] || null;
      const changed = sigOf(next) !== sigOf(C.peer);
      C.peers = peers;
      C.peer = next;
      if (changed) { lastSig = ''; emit(); } else paint();
      await publish(false).catch(() => {});
    } catch (e) {
      // A poll that fails keeps the last card on screen; the next pass tries again.
      C.error = e && e.message ? e.message : String(e);
    } finally { busy = false; }
  }

  C.start = () => {
    if (loop) return;
    loop = setInterval(() => { tick(); }, POLL_MS);
    tick();
  };
  C.stop = () => { clearInterval(loop); loop = null; };

  C.init = () => {
    C.ui.queueOpen = false;
    C.ui.panelOpen = false;
    if (window.Player && window.Player.on) {
      window.Player.on(() => {
        if (!loop) return;
        dirty = true;
        clearTimeout(dirtyTimer);
        dirtyTimer = setTimeout(() => { if (!busy) publish(false).catch(() => {}); }, 1200);
      });
    }
    C.start();
    // The panel's bar and clock are drawn every second from the last published position,
    // so they move smoothly even though the row itself is written every 12 seconds.
    setInterval(() => { if (C.peer && C.visible()) paint(); }, 1000);
    document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && C.ui.panelOpen) C.openPanel(false); });
    window.addEventListener('resize', () => { if (C.ui.panelOpen) place(); });
  };

  /** Settings changed: start or stop quietly, and redraw the bar at once. */
  C.applySettings = () => {
    if (!enabled()) { C.peer = null; C.peers = []; lastSig = ''; }
    else tick();
    emit();
  };

  // ---------- where it shows ----------
  /** Another device is live and the account asked for the bar to show it. */
  C.visible = () => !!C.peer && enabled() && cfg().connectHome !== false;
  /** The small chip on the right of the mini bar, next to this browser's own song. */
  C.chipVisible = () => C.visible() && !!window.Player.current();
  /** No song of this browser's own: the bar itself is the other device's. */
  C.barVisible = () => C.visible() && !window.Player.current();

  const seconds = (ms) => Math.round((Number(ms) || 0) / 1000);
  // The row publishes every 12 seconds; between two publishes the other device's bar
  // should still move. Only a healthy gap is extrapolated, never a stale row.
  const livePos = (p) => {
    const base = Number(p && p.pos) || 0;
    if (!p || !p.playing) return base;
    const gap = Date.now() - Number(p.at || 0);
    return base + (gap > 0 && gap < 90e3 ? gap : 0);
  };
  const currentRow = (p) => {
    const rows = (p && Array.isArray(p.queueList)) ? p.queueList : [];
    const i = Number(p && p.queueIndex);
    return (i >= 0 && rows[i]) ? rows[i] : (rows[0] || null);
  };
  const positionPct = (p) => {
    const row = currentRow(p);
    const dur = row ? Number(row.dur) || 0 : 0;
    if (dur <= 0) return -1;
    return Math.max(0, Math.min(100, (livePos(p) / 1000) / dur * 100));
  };

  C.barSig = () => {
    const p = C.peer;
    return p ? [p.deviceId, p.device, p.title, p.artist, p.thumbnail, p.playing ? 1 : 0, p.queueIndex, (p.queueList || []).length].join('|') : '';
  };

  /**
   * The other device's bar, used when this browser is not playing anything itself: the
   * mini player keeps its place at the bottom and shows what the phone or tablet is on.
   */
  C.barHtml = () => {
    const p = C.peer;
    if (!p) return '';
    const pct = Math.max(0, positionPct(p));
    const rows = Array.isArray(p.queueList) ? p.queueList : [];
    return `
      <button data-act="connect-open" aria-label="Velo Connect" style="display:contents">
        ${p.thumbnail
          ? `<img class="mcover" src="${U.attr(p.thumbnail)}" alt="" onerror="__artFail(this)">`
          : `<span class="mcover art fallback">${window.Icon('music')}</span>`}
      </button>
      <button class="mmain" data-act="connect-open">
        <span class="mtitle">${U.esc(p.title || '재생 중인 곡')}</span>
        <span class="martist"><span class="mc-live-dot${p.playing ? ' on' : ''}"></span><span class="rv-label">Velo Connect · </span>${U.esc(p.device || '다른 기기')}<span class="rv-state"> · ${p.playing ? '재생 중' : '일시정지'}</span></span>
      </button>
      <button class="mbtn" data-act="connect-prev" aria-label="이전 곡">${window.Icon('prev', 20)}</button>
      <button class="mbtn play" data-act="connect-toggle" aria-label="${p.playing ? '일시정지' : '재생'}">${window.Icon(p.playing ? 'pause' : 'play', 22)}</button>
      <button class="mbtn" data-act="connect-next" aria-label="다음 곡">${window.Icon('next', 20)}</button>
      <button class="mbtn mqueue" data-act="connect-queue" aria-label="재생 대기열 (${Number(p.queue) || rows.length}곡)">${window.Icon('queue', 20)}</button>
      <div class="mprogress"><i style="width:${pct.toFixed(1)}%"></i></div>`;
  };

  // ---------- the chip on the mini player ----------
  function syncChip(force) {
    const bar = document.getElementById('mini');
    if (!bar) return;
    let chip = bar.querySelector('.mcbtn');
    if (!C.chipVisible()) {
      if (chip) chip.remove();
      lastChipSig = '';
      return;
    }
    if (!chip) {
      chip = document.createElement('button');
      chip.type = 'button';
      chip.className = 'mcbtn';
      chip.dataset.act = 'connect-chip';
      chip.innerHTML = `<span class="mc-glyph">${window.Icon('devices', 15)}</span><span class="mc-name"></span><span class="mc-dot"></span>`;
      bar.appendChild(chip);
      lastChipSig = '';
    }
    const p = C.peer;
    const sig = `${p.device || ''}|${p.playing ? 1 : 0}|${C.ui.panelOpen ? 1 : 0}`;
    if (!force && sig === lastChipSig) return;
    lastChipSig = sig;
    chip.classList.toggle('live', !!p.playing);
    chip.setAttribute('aria-expanded', C.ui.panelOpen ? 'true' : 'false');
    chip.setAttribute('aria-label', `Velo Connect — ${p.device || '다른 기기'} ${p.playing ? '재생 중' : '일시정지'}`);
    chip.title = `Velo Connect · ${p.device || '다른 기기'}`;
    const name = chip.querySelector('.mc-name');
    if (name) name.textContent = p.device || '다른 기기';
  }

  // ---------- the panel above the bar ----------
  function panelEl() {
    let wrap = document.getElementById('connect-panel');
    if (wrap) return wrap;
    wrap = document.createElement('div');
    wrap.id = 'connect-panel';
    wrap.className = 'cp-wrap';
    wrap.hidden = true;
    wrap.innerHTML = `<div class="cp-scrim" data-act="connect-close" aria-hidden="true"></div>
      <div class="cp-card connect live" role="dialog" aria-label="Velo Connect"><div class="cp-in"></div></div>`;
    const layers = document.getElementById('layers') || document.body;
    layers.appendChild(wrap);
    return wrap;
  }

  function place() {
    const wrap = panelEl();
    const card = wrap.querySelector('.cp-card');
    const bar = document.getElementById('mini');
    if (!bar || !card) return;
    const r = bar.getBoundingClientRect();
    const chip = bar.querySelector('.mcbtn') || bar.querySelector('.mqueue');
    const cr = chip && chip.getBoundingClientRect ? chip.getBoundingClientRect() : r;
    const bottom = Math.max(12, Math.round(window.innerHeight - r.top + 10));
    card.style.bottom = bottom + 'px';
    card.style.maxHeight = `calc(${Math.max(220, Math.round(window.innerHeight - bottom - 16))}px)`;
    if (window.innerWidth >= 1024) {
      card.style.left = 'auto';
      card.style.right = Math.max(12, Math.round(window.innerWidth - Math.max(cr.right, r.right - 22))) + 'px';
      card.style.width = '356px';
    } else {
      card.style.right = '10px';
      card.style.left = '10px';
      card.style.width = 'auto';
    }
  }

  C.panelHtml = () => {
    const p = C.peer;
    if (!p) return '';
    const rows = Array.isArray(p.queueList) ? p.queueList : [];
    const open = !!C.ui.queueOpen && rows.length > 0;
    const row = currentRow(p);
    const dur = row ? Number(row.dur) || 0 : 0;
    const pct = positionPct(p);
    const count = Number(p.queue) || rows.length;
    const cur = Number(p.queueIndex);
    return `
      <div class="cp-head">
        <span class="cc-mark"><i></i>Velo Connect</span>
        <span class="cp-dev">${U.esc(p.device || '다른 기기')} · ${p.playing ? '재생 중' : '일시정지'}</span>
        <button class="cp-x" data-act="connect-settings" aria-label="Velo Connect 설정">${window.Icon('settings', 16)}</button>
        <button class="cp-x" data-act="connect-close" aria-label="닫기">${window.Icon('close', 17)}</button>
      </div>
      <div class="cp-body">
        <div class="cc-art">${p.thumbnail
          ? `<img src="${U.attr(p.thumbnail)}" alt="" loading="lazy" onerror="__artFail(this)">`
          : window.Icon('music', 22)}</div>
        <div class="cp-meta">
          <div class="cp-title">${U.esc(p.title || '재생 중인 곡')}</div>
          <div class="cp-sub">${U.esc(p.artist || '')}</div>
          <div class="cp-time">${U.time(seconds(livePos(p)))}${dur ? ' / ' + U.time(dur) : ''}</div>
        </div>
      </div>
      <div class="cp-line"><i style="width:${pct >= 0 ? pct.toFixed(1) : 0}%"></i></div>
      <div class="cp-keys">
        <button class="cc-key" data-act="connect-prev" aria-label="이전 곡">${window.Icon('prev', 18)}</button>
        <button class="cc-key main" data-act="connect-toggle" aria-label="${p.playing ? '일시정지' : '재생'}">${window.Icon(p.playing ? 'pause' : 'play', 20)}</button>
        <button class="cc-key" data-act="connect-next" aria-label="다음 곡">${window.Icon('next', 18)}</button>
      </div>
      ${rows.length ? `<button class="cc-fold" data-act="connect-queue" aria-expanded="${open ? 'true' : 'false'}">
        <span class="cc-fold-l">${window.Icon('queue', 15)}재생 대기열</span>
        <span class="cc-fold-r">${count}곡<span class="cc-caret">${window.Icon('chevronDown', 15)}</span></span>
      </button>
      <div class="cc-list"${open ? '' : ' hidden'}>${rows.map((r, i) => `
        <button class="cc-row${i === cur ? ' on' : ''}" data-act="connect-jump" data-i="${i}">
          <span class="cc-n">${i === cur ? window.Icon('play', 11) : i + 1}</span>
          ${UI.art(r.thumbnail, { style: 'width:34px;height:34px;border-radius:7px' })}
          <span class="cc-rt"><b>${U.esc(r.title || '')}</b><span>${U.esc(r.artist || '')}</span></span>
          ${Number(r.dur) ? `<span class="cc-d">${U.time(Number(r.dur))}</span>` : ''}
        </button>`).join('')}</div>`
        : (count ? `<div class="cc-note">대기열 ${count}곡 · 이 기기는 목록을 함께 보내지 않았습니다</div>` : '')}
    `;
  };

  function paintPanel(force) {
    const wrap = document.getElementById('connect-panel');
    if (!wrap || wrap.hidden) return;
    const card = wrap.querySelector('.cp-card');
    const box = wrap.querySelector('.cp-in');
    if (!card || !box) return;
    const p = C.peer;
    if (!p) { C.openPanel(false); return; }
    const sig = JSON.stringify([sigOf(p), C.ui.queueOpen, C.sending]);
    if (force || sig !== lastSig) {
      box.innerHTML = C.panelHtml();
      lastSig = sig;
    }
    card.classList.toggle('live', !!p.playing);
    const bar = box.querySelector('.cp-line i');
    const pct = positionPct(p);
    if (bar) bar.style.width = (pct >= 0 ? pct : 0).toFixed(1) + '%';
    const time = box.querySelector('.cp-time');
    if (time) {
      const row = currentRow(p);
      const dur = row ? Number(row.dur) || 0 : 0;
      time.textContent = `${U.time(seconds(livePos(p)))}${dur ? ' / ' + U.time(dur) : ''}`;
    }
  }

  C.openPanel = (open, opts) => {
    const next = open == null ? !C.ui.panelOpen : !!open;
    if (next && !C.visible()) return;
    if (next && opts && opts.queue) C.ui.queueOpen = true;
    if (!next) C.ui.queueOpen = false;
    C.ui.panelOpen = next;
    const wrap = panelEl();
    if (!next) {
      wrap.hidden = true;
      lastSig = '';
      lastChipSig = '';
      syncChip(true);
      return;
    }
    if (!C.ui.queueOpen) C.ui.queueOpen = false;
    wrap.hidden = false;
    place();
    lastSig = '';
    paintPanel(true);
    lastChipSig = '';
    syncChip(true);
  };
  C.closePanel = () => C.openPanel(false);

  // ---------- paint ----------
  function paint(force) {
    if (!C.visible() && C.ui.panelOpen) C.openPanel(false);
    const remote = C.barVisible();
    if (remote !== remoteMode) {
      remoteMode = remote;
      if (window.App && window.App.renderMini) window.App.renderMini();
      if (C.ui.panelOpen) place();
    } else if (remote && window.App && window.App.renderMini) {
      // the bar's text follows the other device: title, artist, play state
      window.App.renderMini();
    }
    if (remote) {
      if (C.ui.panelOpen) paintPanel(force);
      return;
    }
    syncChip(force);
    if (C.ui.panelOpen) paintPanel(force);
  }

  /** The bar was just (re)built by the shell: put the chip back at its right end. */
  C.decorateMini = (box) => {
    if (box) box.classList.remove('remote');
    syncChip(true);
  };

  // Kept for older callers: the card now lives in the mini player, not on the page.
  C.mount = () => {};

  window.Connect = C;
})();
