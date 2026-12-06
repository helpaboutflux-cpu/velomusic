/* The playback engine: YouTube IFrame (always playable) with a direct-stream option, queue, listens, media session. */
(function () {
  const U = window.U;
  const LS_Q = 'velomusic.queue.v1';

  const P = {
    queue: [],
    index: -1,
    playing: false,
    position: 0,
    duration: 0,
    volume: 78,
    muted: false,
    repeat: 'off', // off | all | one
    shuffle: false,
    source: 'other',
    ready: false,
    buffering: false,
    error: null,
    ytAudio: null,
    ytVideo: null,
    videoHost: null,
    currentEvent: null,
    playedMs: 0,
    lastTick: 0,
    listeners: new Set(),
    audioEl: null,
    mode: 'audio', // audio | video
    directUrl: null,
    _fillTick: 0,
    _searchFallbackDone: false,
    // Pre-mute hold: true from the moment a video is asked for until the frame proves
    // the song itself is on. The UI says "로딩 중…" and nothing can be heard meanwhile.
    hold: false,
    holdId: '',
    holdAt: 0,
  };

  const emit = () => { P.listeners.forEach((fn) => { try { fn(P); } catch (e) { console.warn(e); } }); };
  P.on = (fn) => { P.listeners.add(fn); return () => P.listeners.delete(fn); };

  const settings = () => (window.Settings ? window.Settings.get() : { autoplay: true });

  // ---------- YouTube API ----------
  let ytReadyResolve;
  const ytReady = new Promise((res) => { ytReadyResolve = res; });
  P.ytReady = ytReady;

  (function loadYT() {
    if (window.YT && window.YT.Player) { ytReadyResolve(); return; }
    const prev = window.onYouTubeIframeAPIReady;
    window.onYouTubeIframeAPIReady = function () { if (prev) prev(); ytReadyResolve(); };
    const s = document.createElement('script');
    s.src = 'https://www.youtube.com/iframe_api';
    s.async = true;
    s.onerror = () => { console.warn('YouTube IFrame API failed to load'); };
    document.head.appendChild(s);
  })();

  function makePlayer(host, opts) {
    const p = new window.YT.Player(host, {
      width: '100%', height: '100%',
      playerVars: Object.assign({
        autoplay: 0, controls: 0, disablekb: 1, fs: 0, modestbranding: 1, rel: 0, playsinline: 1,
        iv_load_policy: 3, origin: location.origin,
      }, opts || {}),
      events: {
        onReady: () => { P.ready = true; emit(); },
        onStateChange: (e) => onState(e.target, e.data),
        onError: (e) => onError(e.target, e.data),
      },
    });
    // Without this the cross-origin player frame has no autoplay permission, so
    // a tap outside it (our own play button) cannot start sound on mobile.
    try {
      const f = p.getIframe && p.getIframe();
      if (f) f.setAttribute('allow', 'autoplay; encrypted-media; fullscreen; picture-in-picture');
    } catch {}
    return p;
  }

  // ---------- audio unlock (mobile autoplay policy) ----------
  let silenceUrl = null;
  function silentUrl() {
    if (silenceUrl) return silenceUrl;
    try {
      const rate = 8000, n = rate;
      const buf = new ArrayBuffer(44 + n), v = new DataView(buf);
      const w = (o, s) => { for (let i = 0; i < s.length; i++) v.setUint8(o + i, s.charCodeAt(i)); };
      w(0, 'RIFF'); v.setUint32(4, 36 + n, true); w(8, 'WAVEfmt '); v.setUint32(16, 16, true);
      v.setUint16(20, 1, true); v.setUint16(22, 1, true); v.setUint32(24, rate, true); v.setUint32(28, rate, true);
      v.setUint16(32, 1, true); v.setUint16(34, 8, true); w(36, 'data'); v.setUint32(40, n, true);
      for (let i = 0; i < n; i++) v.setUint8(44 + i, 128);
      silenceUrl = URL.createObjectURL(new Blob([buf], { type: 'audio/wav' }));
    } catch { silenceUrl = null; }
    return silenceUrl;
  }
  function ensureAudioEl() {
    if (P.audioEl) return P.audioEl;
    const a = document.createElement('audio');
    a.id = 'velo-audio';
    a.preload = 'auto';
    a.setAttribute('playsinline', '');
    a.addEventListener('timeupdate', () => { if (P.mode === 'direct') { P.position = a.currentTime; emit(); } });
    a.addEventListener('ended', () => { flushListen(true, false); P.playing = false; P.next(true); });
    a.addEventListener('error', () => {
      if (P.mode !== 'direct') return;
      const cur = currentTrack();
      const id = cur && (cur.videoId || (isPlayableId(cur.id) ? cur.id : null));
      P.mode = 'audio'; P.playing = false; emit();
      if (id && P.ytAudio) { U.toast('직접 스트림 대신 유튜브로 재생합니다'); playYouTube(id, P.position || 0); }
      else if (cur && cur.preview) playDirect(cur.preview, 0, true);
    });
    document.body.appendChild(a);
    P.audioEl = a;
    return a;
  }
  function unlockAudio() {
    try {
      const a = ensureAudioEl();
      if (a.dataset.unlocked === '1' && !a.paused) return;
      a.dataset.unlocked = '1';
      const u = silentUrl();
      if (!u) return;
      a.loop = true; a.volume = 0; a.src = u;
      const pr = a.play();
      if (pr && pr.catch) pr.catch(() => {});
    } catch {}
  }

  P.init = async () => {
    await ytReady;
    if (P.ytAudio) return;
    const stage = document.getElementById('stage');
    stage.innerHTML = '<div id="yt-audio-host"></div>';
    P.ytAudio = makePlayer('yt-audio-host', {});
    try { P.ytAudio.setVolume(P.volume); } catch {}
  };

  function onState(player, data) {
    const isAudio = player === P.ytAudio;
    if (data === 1) {
      P.playing = true;
      // While the hold runs this may still be the ad: keep the loading state, do not
      // count listening time, and let holdCheck decide when the song itself began.
      if (P.hold) { P.buffering = true; P.lastTick = performance.now(); emit(); return; }
      P.buffering = false;
      if (!P.currentEvent || P.currentEvent.trackId !== currentTrack()?.id) startListen();
      P.lastTick = performance.now();
      if (isAudio && P.mode === 'audio') P.position = safe(() => player.getCurrentTime());
      emit(); updateMediaSession();
      // A search-based playback tells us the real video id — remember it on the track.
      const track = currentTrack();
      if (track && !isPlayableId(track.id)) {
        try {
          const vd = player.getVideoData && player.getVideoData();
          if (vd && vd.video_id && vd.video_id.length === 11) {
            track.videoId = vd.video_id;
            if (vd.title) track.ytTitle = vd.title;
            saveQueue();
          }
        } catch {}
      }
    } else if (data === 2) {
      flushListen(false, false);
      P.playing = false; emit(); updateMediaSession();
    } else if (data === 0) {
      // an ad finishing also reports ENDED before the real video starts
      if (AD.active || P.hold) return;
      flushListen(true, false);
      P.playing = false; P.position = P.duration;
      emit();
      P.next(true);
    } else if (data === 3) {
      P.buffering = true; emit();
    } else if (data === 5) {
      P.buffering = true; P.position = 0; emit();
    } else if (data === -1) {
      emit();
    }
  }

  function onError(player, code) {
    console.warn('YouTube player error', code);
    fallbackPreview(code === 101 || code === 150 ? '유튜브가 이 영상의 외부 재생을 막았습니다' : '유튜브에서 재생하지 못했습니다');
  }

  function fallbackPreview(why) {
    const track = currentTrack();
    if (!track) return;
    if (window.Settings.get().previewFallback !== false && track.preview) {
      U.toast(why + ' · 30초 미리듣기로 재생합니다');
      playDirect(track.preview, 0, true);
      P.mode = 'direct';
      return;
    }
    P.error = why + (track.preview ? '' : ' · 미리듣기 음원도 없습니다');
    P.playing = false; P.buffering = false;
    emit();
  }

  const safe = (fn) => { try { const v = fn(); return Number(v) || 0; } catch { return 0; } };
  function isPlayableId(id) { return !!id && /^[A-Za-z0-9_-]{11}$/.test(id) && !String(id).startsWith('itunes') && !String(id).startsWith('chart'); }

  // ---------- YouTube ads ----------
  // A pre/mid-roll ad runs inside the same iframe as a clip of its own: the
  // player reports the ad's length as getDuration(), the ad's clock as
  // getCurrentTime(), and (usually) a foreign or empty video id in
  // getVideoData(). While that runs we mute, hold our own progress still and
  // tell the UI the track is still being prepared.
  const AD = { active: false, since: 0, hits: 0, maxMs: 180000 };
  P.adActive = () => AD.active;
  P.adSince = () => AD.since;

  // ---------- pre-mute hold ----------
  // Waiting for an ad to be *detected* means its first moments play at full volume.
  // So every load starts muted instead: the iframe is muted before loadVideoById, the
  // UI shows "로딩 중…", and the unmute happens only once the frame reports the song we
  // asked for — the same video id and not a shorter clip than the song. A 5/15/30s
  // pre-roll therefore never leaks, and BUFFERING/UNSTARTED while the ad hands over to
  // the song keeps the hold (and the quiet) in place.
  const HOLD_MAX_MS = 45000;

  /** The song's own length, when the row carries one worth comparing against. */
  const songLength = (track) => Number((track && (track.durationSec || track.duration)) || 0);

  P.holdActive = () => !!P.hold;
  P.holding = () => !!P.hold || AD.active;

  function startHold(id) {
    P.hold = true;
    P.holdId = id || '';
    P.holdAt = Date.now();
    P.ad = true;
    AD.active = false; AD.hits = 0;
    P.buffering = true;
    const pl = P.mode === 'video' && P.ytVideo ? P.ytVideo : P.ytAudio;
    try { if (pl) pl.mute(); } catch {}
    emit();
  }

  /** Drops the hold's flags without touching the volume (the sound is elsewhere now). */
  function clearHold() {
    if (P.hold || AD.active) { P.hold = false; P.holdId = ''; P.holdAt = 0; P.ad = false; }
    AD.active = false; AD.hits = 0;
  }

  function endHold(pl) {
    if (!P.hold) return;
    P.hold = false; P.holdId = ''; P.holdAt = 0;
    AD.active = false; AD.hits = 0;
    P.ad = false; P.buffering = false;
    const target = pl || (P.mode === 'video' && P.ytVideo ? P.ytVideo : P.ytAudio);
    try { if (target) target.setVolume(P.volume); } catch {}
    try { if (target) (P.muted || P.volume === 0 ? target.mute() : target.unMute()); } catch {}
    P.lastTick = performance.now();
    emit();
  }
  P.releaseHold = () => endHold(null);

  /**
   * Is the frame on the song we asked for, or still on its ad?
   * Runs on every tick while the hold is on: the same video id, a length that is not
   * shorter than the song, and a clock that has actually started.
   */
  function holdCheck(pl) {
    if (!pl || !P.hold) return;
    const cur = currentTrack();
    const want = P.holdId;
    let state = 0, vd = null, d = 0, t = 0;
    try { state = pl.getPlayerState(); } catch {}
    try { vd = pl.getVideoData ? pl.getVideoData() : null; } catch {}
    try { d = Number(pl.getDuration()) || 0; } catch {}
    try { t = Number(pl.getCurrentTime()) || 0; } catch {}
    const got = vd && vd.video_id;
    const expected = songLength(cur);
    const knowLength = expected > 45;                    // long enough to tell a song from an ad
    const foreign = !!want && !!got && got !== want;     // the ad runs as its own video
    const blank = state === 1 && !!want && !got;         // ads blank the id while playing
    const shortAd = knowLength && d > 0 && d < expected - 4;
    if (foreign || blank || shortAd) {                   // still the ad: stay quiet
      P.buffering = true;
      try { pl.mute(); } catch {}
      P.lastTick = performance.now();
      emit();
      return;
    }
    if (state === 1 && t > 0.2) endHold(pl);
  }

  /** Why the frame does not look like the song: 'id' | 'dur' | 'blank' | null. */
  function adSignal(pl, cur) {
    if (!pl || !cur) return null;
    let state = 0;
    try { state = pl.getPlayerState(); } catch { return null; }
    if (state !== 1 && state !== 3) return null;
    let vd = null, d = 0;
    try { vd = pl.getVideoData ? pl.getVideoData() : null; } catch {}
    try { d = Number(pl.getDuration()) || 0; } catch {}
    const want = cur.videoId || (isPlayableId(cur.id) ? cur.id : '');
    const got = vd && vd.video_id;
    // 1) the iframe runs a different video than the one we asked for — an ad, at once
    if (want && got && got !== want) return 'id';
    // 2) a clip shorter than the song where we expect a long track — an ad, at once
    const expected = songLength(cur);
    if (d > 0 && expected > 90 && d < expected - 4) return 'dur';
    // 3) the id goes blank while something is playing (ads do this too, but some
    //    videos report the same for a moment, so this one waits for a second tick)
    if (state === 1 && vd && vd.video_id === '' && want) return 'blank';
    return null;
  }

  function beginAd(pl) {
    AD.active = true; AD.since = Date.now(); AD.hits = 0;
    P.ad = true;
    // the tick already read the ad's length as the duration — put the track's back
    const cur = currentTrack();
    if (cur && cur.duration) P.duration = cur.duration;
    try { pl.mute(); } catch {}
    P.playing = true; P.buffering = true;
    emit();
  }

  function endAd(pl, why) {
    if (!AD.active) return;
    AD.active = false; P.ad = false; AD.hits = 0;
    const target = pl || (P.mode === 'video' && P.ytVideo ? P.ytVideo : P.ytAudio);
    try { if (target) target.setVolume(P.volume); } catch {}
    try { if (target) (P.muted || P.volume === 0 ? target.mute() : target.unMute()); } catch {}
    P.buffering = false;
    P.lastTick = performance.now();
    emit();
  }
  // a tap on play/mute must never leave the player stuck on an ad's mute
  P.releaseAd = () => { if (AD.active) endAd(null, 'user'); };
  P.resetAd = () => { AD.active = false; AD.hits = 0; P.ad = false; };

  P.current = () => currentTrack();
  function currentTrack() { return P.queue[P.index] || null; }

  // ---------- direct stream (Worker relay); YouTube's IFrame is the guaranteed one ----------
  P.playDirect = playDirect;
  function playDirect(url, startAt, fromFallback) {
    const a = ensureAudioEl();
    P.directUrl = url;
    P.mode = 'direct';
    // The sound is on the audio element now: the iframe's hold no longer applies.
    clearHold();
    P.buffering = false; P.ad = false;
    if (P.ytAudio) { try { P.ytAudio.pauseVideo(); } catch {} }
    a.loop = false;
    a.volume = P.volume / 100;
    a.src = url;
    const at = Number(startAt) || 0;
    if (at > 0) { a.addEventListener('loadedmetadata', () => { try { a.currentTime = at; } catch {} }, { once: true }); }
    a.play().then(() => {
      P.playing = true; P.error = null; P.buffering = false;
      if (!P.currentEvent) startListen();
      emit(); updateMediaSession();
    }).catch(() => {
      if (!fromFallback) { U.toast('브라우저가 재생을 막았습니다. 한 번 더 눌러 주세요'); }
      P.mode = 'audio'; emit();
    });
  }

  // ---------- queue ----------
  // The saved copy is the window around the current song, so a queue that keeps
  // growing (a radio that never ends) still reopens where the listener left it.
  function saveQueue() {
    try {
      const base = Math.max(0, P.index - 5);
      const win = P.queue.slice(base, base + 120);
      localStorage.setItem(LS_Q, JSON.stringify({
        queue: win.map((t) => ({ ...t })),
        start: base, index: P.index - base, repeat: P.repeat, shuffle: P.shuffle, position: P.position,
      }));
    } catch {}
  }
  P.restore = () => {
    try {
      const raw = localStorage.getItem(LS_Q); if (!raw) return;
      const o = JSON.parse(raw);
      if (o.queue && o.queue.length) {
        P.queue = o.queue;
        // the saved copy is the window itself, so its index counts inside it
        P.index = U.clamp(o.index || 0, 0, o.queue.length - 1);
        P.repeat = o.repeat || 'off'; P.shuffle = !!o.shuffle;
        P.duration = (P.queue[P.index] && P.queue[P.index].duration) || 0;
        P.position = 0;
        emit();
      }
    } catch {}
  };

  P.setQueue = (tracks, startIndex, source) => {
    P.queue = tracks.slice();
    P.index = U.clamp(startIndex || 0, 0, Math.max(0, tracks.length - 1));
    P.source = source || P.source || 'other';
    saveQueue(); emit();
  };

  P.enqueue = (tracks, next) => {
    if (!tracks || !tracks.length) return;
    if (next) P.queue.splice(P.index + 1, 0, ...tracks);
    else P.queue.push(...tracks);
    saveQueue(); emit();
  };

  // ---------- the queue keeps itself full ----------
  // "대기열을 추천 음악으로 채워" — a song picked from a list is a station, not a
  // single play: the rows behind it are filled with the songs API.related finds for
  // it (same artist → genre → mixes → chart), and a playlist/mix that is about to run
  // out has related rows appended behind its last song so playback never stops at a
  // list's edge. Backing tracks and hour-long compilations are dropped, and nothing
  // already in the queue is added twice.
  const FILL = { busy: null };
  const FILL_JUNK = /(inst\.?(\s|$)|instrumental|\bmr\b|off\s*vocal|karaoke|노래방|반주|무반주|\d+\s*시간|\d+\s*hour|playlist|플레이리스트|모음|full album|compilation|sped up|nightcore)/i;
  // YouTube titles come dressed up: "𝐏𝐥𝐚𝐲𝐥𝐢𝐬𝐭 🎧 …" is a playlist in mathematical bold,
  // which a plain regex never sees. NFKC turns those letters back into ASCII first.
  const normTxt = (s) => { const v = String(s == null ? '' : s); try { return v.normalize('NFKC'); } catch { return v; } };
  const titleKey = (t) => normTxt(t.title).toLowerCase()
    .replace(/\((?:[^)]*)\)|\[[^\]]*\]/g, ' ').replace(/\b(feat\.?|ft\.?)\b.*$/, ' ')
    .replace(/[^0-9a-z가-힣]+/g, '');
  const fillKey = (t) => titleKey(t) + '|' + normTxt(t.artist).toLowerCase()
    .replace(/\s*-\s*topic$/, '').replace(/\bvevo\b/g, '').replace(/[^0-9a-z가-힣]+/g, '');
  const aheadCount = () => Math.max(0, P.queue.length - P.index - 1);
  const fillOn = () => !window.Settings || window.Settings.get().autoplay !== false;
  P.filling = () => !!FILL.busy;

  // keep a long radio from growing without bound: drop rows the listener already passed
  function trimQueue() {
    const MAXQ = 220;
    if (P.queue.length <= MAXQ) return;
    const drop = Math.min(Math.max(0, P.index - 20), P.queue.length - MAXQ);
    if (drop <= 0) return;
    P.queue.splice(0, drop);
    P.index -= drop;
  }

  async function fillOnce(seed) {
    const cur = currentTrack();
    const curKey = cur ? titleKey(cur) : '';
    const take = (list) => {
      const keys = new Set(P.queue.map(fillKey));
      const ids = new Set(P.queue.map((t) => t.id));
      const fresh = [];
      (list || []).forEach((t) => {
        if (!t || !t.title || !t.id) return;
        const title = normTxt(t.title);
        if (FILL_JUNK.test(title)) return;                      // backing track / hour-long mix
        if ((Number(t.duration) || 0) > 900) return;             // a compilation, not a song
        const tk = titleKey(t);
        // the same song again as a lyric/cover video of what is playing now
        if (curKey.length >= 5 && tk.includes(curKey) && tk.length - curKey.length <= 12) return;
        const k = fillKey(t);
        if (!k || keys.has(k) || ids.has(t.id)) return;
        keys.add(k); ids.add(t.id); fresh.push(t);
      });
      return fresh;
    };
    let fresh = take(await API.related(seed, { limit: 26 }).catch(() => []));
    // the same artist's shelf can run dry; the song playing now, then the chart,
    // always have something left so the queue never ends at a wall
    if (!fresh.length) {
      if (cur && (!seed || fillKey(cur) !== fillKey(seed))) fresh = take(await API.related(cur, { limit: 26 }).catch(() => []));
    }
    if (!fresh.length) {
      let chart = [];
      try { chart = await API.krChart(); } catch {}
      if (!chart || !chart.length) { try { chart = await API.itunes.chart(40); } catch {} }
      fresh = take(chart).slice(0, 10);
    }
    if (!fresh.length) return 0;
    P.queue.push(...fresh);
    trimQueue(); saveQueue(); emit();
    return fresh.length;
  }

  P.autofill = (opts) => {
    const o = opts || {};
    const goal = o.goal == null ? 18 : o.goal;          // rows to keep behind this song
    const floor = o.floor == null ? 5 : o.floor;        // top up once this few remain
    if (!P.queue.length || !fillOn()) return Promise.resolve(0);
    if (!o.force && aheadCount() > floor) return Promise.resolve(0);
    if (aheadCount() >= goal) return Promise.resolve(0);
    // A fill is already running: run once more after it rather than handing back
    // its promise, so a caller waiting on us knows the queue has been topped up.
    if (FILL.busy) {
      if (o._chain) return FILL.busy;
      return FILL.busy.then(() => P.autofill(Object.assign({}, o, { _chain: true })));
    }
    FILL.busy = (async () => {
      let added = 0;
      const rounds = o.rounds == null ? 3 : o.rounds;
      let seed = o.seed || P.queue[P.queue.length - 1] || currentTrack();
      for (let r = 0; r < rounds && aheadCount() < goal; r++) {
        const n = await fillOnce(seed);
        added += n;
        if (!n) break;                       // this seed has nothing new left to offer
        seed = P.queue[P.queue.length - 1];  // continue from the newest row
        if (aheadCount() >= goal) break;
        await U.wait(150);
      }
      return added;
    })().catch(() => 0).finally(() => { FILL.busy = null; });
    return FILL.busy;
  };

  P.play = async (track, opts) => {
    const o = opts || {};
    if (!track) return;
    unlockAudio();
    P.error = null; P._searchFallbackDone = false; P.buffering = true;
    if (o.queue && o.queue.length) {
      P.queue = o.queue.slice();
      P.index = Math.max(0, o.index == null ? P.queue.findIndex((t) => t.id === track.id) : o.index);
      P.source = o.source || P.source || 'other';
    } else if (!P.queue.length || o.replace) {
      P.queue = [track]; P.index = 0; P.source = o.source || P.source || 'other';
    } else {
      const i = P.queue.findIndex((t) => sameTrack(t, track));
      if (i >= 0) P.index = i; else { P.queue.splice(P.index + 1, 0, track); P.index += 1; }
      if (o.source) P.source = o.source;
    }
    const cur = currentTrack();
    P.duration = cur.duration || 0; P.position = 0;
    P.mode = 'audio'; P.directUrl = null;
    P._authChecked = false;
    P.resetAd();
    saveQueue();
    if (!P.ytAudio) await P.init();

    try {
      window.Store.pushRecent(cur);
      startListen();
    } catch (e) { console.warn(e); }

    emit();
    updateMediaSession();
    // A single song starts a station; a playlist only needs rows once its end gets
    // close (checked again on every track change).
    P.autofill(P.queue.length <= 1 ? { force: true, goal: 18, floor: 5 } : {});
    await resolveAndPlay(cur, o.start || 0);
  };

  async function resolveAndPlay(cur, startAt) {
    if (!cur) return;
    await API.enrichTrack(cur).catch(() => cur);
    P.buffering = true;
    P.status = cur.match && !cur.videoId ? '음원 찾는 중' : '';
    emit();
    let id = cur.videoId || (isPlayableId(cur.id) ? cur.id : null);
    if (!id) {
      let v = await API.matchVideo(cur).catch(() => null);
      // One more try behind a fresh shelf before giving up on the song: a single
      // dropped search used to end as "이 곡의 음원을 찾지 못했습니다".
      if (!v) { await U.wait(420); v = await API.matchVideo(cur, { fresh: true }).catch(() => null); }
      if (v) {
        id = v.videoId || v.id;
        cur.videoId = id;
        if (!cur.duration && v.duration) cur.duration = v.duration;
        cur.ytTitle = v.title;
        saveQueue();
      }
    }
    P.status = '';
    if (id) { await playById(id, startAt); return; }
    if (cur.preview) { U.toast('음원을 찾지 못해 30초 미리듣기로 재생합니다'); playDirect(cur.preview, startAt, true); return; }
    P.error = '이 곡의 음원을 찾지 못했습니다';
    clearHold();
    P.playing = false; P.buffering = false; emit();
  }


  async function playById(id, startAt) {
    const cur = currentTrack();
    if (!cur) return;
    // 1) Worker relay: full-length audio in an <audio> element when YouTube
    //    lets the Worker fetch the stream (it gates some networks).
    if (window.Settings.get().directStream !== false) {
      const ok = await API.canStreamDirect(id).catch(() => false);
      if (ok) { playDirect(API.audioUrl(id), startAt, false); return; }
    }
    // 2) YouTube IFrame — full-length playback on a normal home network.
    playYouTube(id, startAt);
  }

  function playYouTube(id, startAt) {
    if (!P.ytAudio) return;
    P.resetAd();
    // Muted before the load, not after the ad is noticed: the pre-roll's first moments
    // are the ones that used to leak.
    startHold(id);
    try {
      P.ytAudio.loadVideoById({ videoId: id, startSeconds: startAt || 0 });
      try {
        P.ytAudio.setVolume(P.volume);
        // The hold owns the mute until holdCheck releases it: an unmute here would put
        // the pre-roll back at full volume.
        if (P.hold) P.ytAudio.mute();
        else if (P.muted || P.volume === 0) P.ytAudio.mute(); else P.ytAudio.unMute();
      } catch {}
      P.mode = 'audio'; P.directUrl = null;
      P.playing = true; P.buffering = true;
      try { P.ytAudio.playVideo(); } catch {}
      if (P.audioEl && !P.audioEl.paused) { try { P.audioEl.pause(); P.audioEl.loop = true; } catch {} }
      emit();
    } catch (e) {
      const cur = currentTrack();
      clearHold();
      if (cur && cur.preview) playDirect(cur.preview, 0, true);
      else { P.buffering = false; emit(); }
    }
  }
  P.playYouTube = playYouTube;

  P.playSearch = (query) => {
    const cur = currentTrack();
    API.matchVideo(cur || { title: query, artist: '' }).then((v) => {
      if (v) { cur.videoId = v.videoId; playById(v.videoId, 0); }
      else { clearHold(); P.error = '음원을 찾지 못했습니다'; P.playing = false; emit(); }
    });
  };
  function sameTrack(a, b) { return a && b && (a.id === b.id || (a.title === b.title && a.artist === b.artist)); }


  P.playFallbackPreview = (track) => {
    if (track && track.preview) playDirect(track.preview, 0, true);
    else { P.error = '재생할 수 없는 곡입니다'; P.playing = false; emit(); }
  };

  P.toggle = () => {
    if (!currentTrack()) return;
    if (P.mode === 'direct' && P.audioEl) {
      if (P.audioEl.paused) { P.audioEl.play(); P.playing = true; startListen(); } else { P.audioEl.pause(); P.playing = false; flushListen(false, false); }
      emit(); return;
    }
    const pl = P.mode === 'video' && P.ytVideo ? P.ytVideo : P.ytAudio;
    if (!pl) return;
    try {
      if (P.playing) pl.pauseVideo(); else { pl.playVideo(); P.lastTick = performance.now(); }
    } catch {}
  };

  P.next = (auto) => {
    if (!P.queue.length) return;
    if (auto && P.repeat === 'one') { P.seek(0); P.toggle(); P.toggle(); return; }
    markSkip();
    if (P.shuffle) {
      let i = P.index;
      if (P.queue.length > 1) while (i === P.index) i = Math.floor(Math.random() * P.queue.length);
      P.playIndex(i);
      return;
    }
    if (P.index < P.queue.length - 1) { P.playIndex(P.index + 1); return; }
    if (P.repeat === 'all') { P.playIndex(0); return; }
    if (auto) {
      // The last row ended: top the queue up from the song that just finished and
      // keep going rather than stopping dead.
      if (window.Settings.get().autoplay !== false) {
        P.autofill({ force: true, goal: 10 }).then(() => {
          if (P.index < P.queue.length - 1) P.playIndex(P.index + 1);
          else { P.playing = false; emit(); }
        });
      } else { P.playing = false; emit(); }
    }
  };

  P.prev = () => {
    if (P.position > 3.2) { P.seek(0); return; }
    if (P.index > 0) P.playIndex(P.index - 1);
    else P.seek(0);
  };

  P.playIndex = (i) => {
    if (i < 0 || i >= P.queue.length) return;
    P.index = i;
    P.play(P.queue[i], { queue: P.queue, index: i });
  };

  P.seek = (sec) => {
    const cur = currentTrack(); if (!cur) return;
    P.position = Math.max(0, sec);
    if (P.mode === 'direct' && P.audioEl) { P.audioEl.currentTime = P.position; return; }
    const pl = P.mode === 'video' && P.ytVideo ? P.ytVideo : P.ytAudio;
    try { pl.seekTo(P.position, true); } catch {}
    emit();
  };

  P.removeAt = (i) => {
    if (i < 0 || i >= P.queue.length) return;
    P.queue.splice(i, 1);
    if (i < P.index) P.index--;
    else if (i === P.index) { if (P.index >= P.queue.length) P.index = Math.max(0, P.queue.length - 1); if (P.queue.length) P.playIndex(P.index); else { P.stop(); } }
    saveQueue(); emit();
  };

  P.move = (from, to) => {
    if (from === to || from < 0 || from >= P.queue.length) return;
    const cur = currentTrack();
    const [it] = P.queue.splice(from, 1);
    P.queue.splice(U.clamp(to, 0, P.queue.length), 0, it);
    P.index = P.queue.findIndex((t) => sameTrack(t, cur));
    saveQueue(); emit();
  };

  P.stop = () => {
    try { P.ytAudio && P.ytAudio.stopVideo(); } catch {}
    try { P.ytVideo && P.ytVideo.stopVideo(); } catch {}
    P.playing = false; emit();
  };

  P.setVolume = (v) => {
    P.volume = U.clamp(Math.round(v), 0, 100);
    P.muted = P.volume === 0;
    try { P.ytAudio && P.ytAudio.setVolume(P.volume); } catch {}
    try { P.ytVideo && P.ytVideo.setVolume(P.volume); } catch {}
    if (P.audioEl) P.audioEl.volume = P.volume / 100;
    // an ad (or the pre-mute hold) keeps its own mute until it ends
    if (AD.active || P.hold) { try { P.ytAudio && P.ytAudio.mute(); } catch {} try { P.ytVideo && P.ytVideo.mute(); } catch {} }
    if (window.Settings) window.Settings.set({ volume: P.volume });
    emit();
  };

  P.toggleMute = () => {
    if (AD.active) endAd(null, 'user');
    P.muted = !P.muted;
    // A tap during the hold only remembers the wish: the ad stays quiet, and the
    // volume the listener chose is what plays once the song starts.
    if (P.hold) { emit(); return; }
    try { P.ytAudio && (P.muted ? P.ytAudio.mute() : P.ytAudio.unMute()); } catch {}
    try { P.ytVideo && (P.muted ? P.ytVideo.mute() : P.ytVideo.unMute()); } catch {}
    if (P.audioEl) P.audioEl.muted = P.muted;
    emit();
  };

  // ---------- video host ----------
  P.attachVideo = async (host) => {
    await ytReady;
    P.videoHost = host;
    P.mode = 'video';
    clearHold();
    try { P.ytVideo && P.ytVideo.destroy(); } catch {}
    P.ytVideo = null;
    host.innerHTML = '';
    const div = document.createElement('div');
    div.style.cssText = 'width:100%;height:100%';
    host.appendChild(div);
    P.ytVideo = makePlayer(div, { controls: 0 });
    await new Promise((res) => {
      let n = 0;
      const t = setInterval(() => {
        n++;
        try { if (P.ytVideo && P.ytVideo.setVolume) { clearInterval(t); res(); } } catch {}
        if (n > 60) { clearInterval(t); res(); }
      }, 120);
    });
    const cur = currentTrack();
    try { P.ytAudio && P.ytAudio.pauseVideo(); } catch {}
    if (cur) {
      const id = cur.videoId || (isPlayableId(cur.id) ? cur.id : null);
      try {
        if (id) { startHold(id); P.ytVideo.loadVideoById({ videoId: id, startSeconds: P.position || 0 }); }
        else P.ytVideo.loadPlaylist({ listType: 'search', list: cur.match || `${cur.title} ${cur.artist}`, index: 0 });
        P.ytVideo.setVolume(P.volume);
      } catch {}
    }
    emit();
  };
  P.detachVideo = () => {
    P.videoHost = null; P.mode = 'audio';
    try { P.ytVideo && P.ytVideo.pauseVideo(); } catch {}
    const cur = currentTrack();
    if (cur && P.ytAudio && P.playing) {
      try {
        const id = cur.videoId || (isPlayableId(cur.id) ? cur.id : null);
        if (id) P.ytAudio.loadVideoById({ videoId: id, startSeconds: P.position });
        else P.ytAudio.loadPlaylist({ listType: 'search', list: cur.match || `${cur.title} ${cur.artist}`, index: 0 });
      } catch {}
    }
  };

  // ---------- listens ----------
  function startListen() {
    const cur = currentTrack(); if (!cur) return;
    try {
      const dur = (P.duration || cur.duration || 0) * 1000;
      P.currentEvent = window.Store.beginEvent(cur, P.source, dur);
      P.playedMs = 0; P.lastTick = performance.now();
    } catch (e) { console.warn(e); }
  }

  function flushListen(completed, skipped) {
    const e = P.currentEvent;
    if (!e) return;
    try {
      if (P.mode === 'direct' && P.audioEl) P.playedMs = Math.round(P.audioEl.currentTime * 1000);
      window.Store.updateEvent(e, { listenedMs: Math.max(e.listenedMs || 0, Math.round(P.playedMs)) });
      window.Store.finishEvent(e, completed, skipped);
    } catch {}
    if (completed || skipped) P.currentEvent = null;
  }
  function markSkip() {
    const e = P.currentEvent;
    if (!e) return;
    const dur = (P.duration || 0) * 1000;
    const ratio = dur ? P.playedMs / dur : 0;
    flushListen(false, ratio < 0.8 || P.playedMs < 20000);
    P.currentEvent = null;
  }

  // every 250ms: position, listen time, media session position
  setInterval(() => {
    const cur = currentTrack(); if (!cur) return;
    let pl = null;
    if (P.mode === 'audio' && P.ytAudio) pl = P.ytAudio;
    if (P.mode === 'video' && P.ytVideo) pl = P.ytVideo;
    if (pl) {
      // YouTube answers some networks with an auth wall instead of an error event.
      if (!P._authChecked && pl === P.ytAudio) {
        try {
          const vd = pl.getVideoData && pl.getVideoData();
          if (vd && vd.errorCode === 'auth') { P._authChecked = true; fallbackPreview('유튜브가 이 네트워크에서 재생을 확인하지 못했습니다'); return; }
        } catch {}
      }
      const t = safe(() => pl.getCurrentTime()), d = safe(() => pl.getDuration());
      // An ad shares the iframe but has its own clock and length: keep our
      // progress, duration and listening time off it, and stay muted until the
      // real video starts.
      if (P.hold) {
        // Muted since before the load: nothing is heard until the song is on.
        if (Date.now() - P.holdAt > HOLD_MAX_MS) endHold(pl);
        else holdCheck(pl);
      } else {
        const adNow = adSignal(pl, cur);
        if (AD.active) {
          let running = false;
          try { const s = pl.getPlayerState(); running = s === 1 || s === 3; } catch {}
          if (Date.now() - AD.since > AD.maxMs) endAd(pl, 'guard');
          else if (running && !adNow) endAd(pl, 'done');
        } else if (adNow) {
          // A foreign id or a clip shorter than the song mutes on the first tick; the
          // blank id needs two in a row, because a just-loaded video reports it briefly.
          AD.hits += 1;
          if (AD.hits >= (adNow === 'blank' ? 2 : 1)) beginAd(pl);
        } else { AD.hits = 0; }
      }

      // No stall timeout here: a pre-roll ad keeps the clock at 0 for a while and
      // is not a failure. Network walls surface through the player's error events.
      P._stall = 0;
      if (!AD.active && !P.hold) {
        P._lastPos = t;
        if (d) P.duration = d;
        if (P.playing) {
          const now = performance.now();
          if (P.lastTick) P.playedMs += Math.min(now - P.lastTick, 1500);
          P.lastTick = now;
          P.position = t;
          if (P.currentEvent && P.playedMs - (P.currentEvent.listenedMs || 0) > 5000) {
            window.Store.updateEvent(P.currentEvent, { listenedMs: Math.round(P.playedMs) }, true);
          }
        } else { P.lastTick = 0; }
      } else { P.lastTick = performance.now(); }
      emit();
      updateMediaSession();
    }
    // every ~10s of playback: if the rows behind have dwindled (a skip, a removal),
    // top them up before they run out
    if (P.playing && ++P._fillTick % 40 === 0) P.autofill({});
  }, 250);

  // ---------- media session ----------
  function updateMediaSession() {
    if (!('mediaSession' in navigator)) return;
    const t = currentTrack(); if (!t) return;
    try {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: t.title || '', artist: t.artist || '', album: t.album || 'VeloMusic',
        artwork: t.thumbnail ? [{ src: t.thumbnail, sizes: '512x512', type: 'image/jpeg' }] : [],
      });
      navigator.mediaSession.playbackState = P.playing ? 'playing' : 'paused';
      if (P.duration) navigator.mediaSession.setPositionState({ duration: P.duration, position: Math.min(P.position, P.duration), playbackRate: 1 });
    } catch {}
  }
  if ('mediaSession' in navigator) {
    try {
      navigator.mediaSession.setActionHandler('play', () => P.toggle());
      navigator.mediaSession.setActionHandler('pause', () => P.toggle());
      navigator.mediaSession.setActionHandler('nexttrack', () => P.next(false));
      navigator.mediaSession.setActionHandler('previoustrack', () => P.prev());
      navigator.mediaSession.setActionHandler('seekto', (d) => P.seek(d.seekTime));
      navigator.mediaSession.setActionHandler('seekbackward', () => P.seek(Math.max(0, P.position - 10)));
      navigator.mediaSession.setActionHandler('seekforward', () => P.seek(Math.min(P.duration, P.position + 10)));
    } catch {}
  }

  // ---------- YouTube search (Piped metadata, no API key) ----------
  P.searchVideos = async (query, filter) => {
    const list = await API.ytSearch(query, filter || 'videos');
    return list;
  };
  P.probeIds = async (query, limit) => (await API.ytSearch(query, 'music_songs')).map((v) => v.id).slice(0, limit || 24);
  window.Player = P;
})();
