/* The listener's library: likes, playlists, plays, taste — persisted locally and merged with LK. */
(function () {
  const U = window.U;
  const LS_KEY = 'velomusic.library.v1';
  const MAX_EVENTS = 3000;

  const DEFAULT = () => ({
    favorites: [],
    playlists: [],
    recent: [],
    downloads: [],
    lyricOffsets: {},
    likedTimes: {},
    playEvents: [],
    hiddenLikes: [],
    followedArtists: [],
    channels: [], // YouTube channels followed in the web app
  });

  const S = {
    state: DEFAULT(),
    listeners: new Set(),
    saveTimer: null,
    applying: false,
  };

  const now = () => Date.now();
  const norm = (s) => String(s || '').trim().toLowerCase().replace(/\s+/g, ' ');

  // ---------- model helpers ----------
  S.trackJson = (t) => {
    const o = { id: t.id, title: t.title, artist: t.artist, duration: Math.round(t.duration || 0), kind: t.kind || 'MUSIC', explicit: !!t.explicit };
    if (t.album) o.album = t.album;
    if (t.thumbnail) o.thumbnail = t.thumbnail;
    if (t.match) o.match = t.match;
    if (t.alias) o.alias = t.alias;
    return o;
  };
  S.trackFrom = (o) => ({
    id: String(o.id || ''),
    title: String(o.title || ''),
    artist: String(o.artist || ''),
    album: o.album || null,
    thumbnail: o.thumbnail || o.thumb || null,
    duration: Number(o.duration || o.dur || 0),
    kind: o.kind || 'MUSIC',
    explicit: !!o.explicit,
    match: o.match || null,
    alias: o.alias || null,
  });
  S.eventJson = (e) => {
    const o = { id: e.id, trackId: e.trackId, title: e.title, artist: e.artist, at: e.startedAt, ms: e.listenedMs, src: e.source, dur: e.durationMs || 0 };
    if (e.thumbnail) o.thumb = e.thumbnail;
    if (e.album) o.album = e.album;
    if (e.completed) o.done = true;
    if (e.skipped) o.skip = true;
    return o;
  };
  S.eventFrom = (o) => ({
    id: o.id || U.uid(12),
    trackId: o.trackId || '',
    title: o.title || '',
    artist: o.artist || '',
    thumbnail: o.thumb || null,
    album: o.album || null,
    startedAt: Number(o.at || 0),
    listenedMs: Number(o.ms || 0),
    durationMs: Number(o.dur || 0),
    source: o.src || 'other',
    completed: !!o.done,
    skipped: !!o.skip,
  });
  S.playlistJson = (p) => {
    const o = { id: p.id, name: p.name, createdAt: p.createdAt, updatedAt: p.updatedAt, tracks: (p.tracks || []).map(S.trackJson) };
    if (p.sourceId) o.sourceId = p.sourceId;
    if (p.cover) o.cover = p.cover;
    return o;
  };
  S.playlistFrom = (o) => ({
    id: o.id || U.uid(10),
    name: o.name || '재생목록',
    createdAt: Number(o.createdAt || 0),
    updatedAt: Number(o.updatedAt || o.createdAt || 0),
    sourceId: o.sourceId || null,
    cover: o.cover || null,
    tracks: (o.tracks || []).map(S.trackFrom),
  });

  // ---------- persistence ----------
  S.load = () => {
    try {
      const raw = localStorage.getItem(LS_KEY);
      if (!raw) return;
      const o = JSON.parse(raw);
      S.state = Object.assign(DEFAULT(), {
        favorites: (o.favorites || []).map(S.trackFrom),
        playlists: (o.playlists || []).map(S.playlistFrom),
        recent: (o.recent || []).map(S.trackFrom),
        downloads: o.downloads || [],
        lyricOffsets: o.lyricOffsets || {},
        likedTimes: o.likedTimes || {},
        playEvents: (o.playEvents || []).map(S.eventFrom),
        hiddenLikes: o.hiddenLikes || [],
        followedArtists: o.followedArtists || [],
        channels: o.channels || [],
      });
    } catch (e) { console.warn('library read failed', e); }
  };
  S.persist = () => {
    try {
      const o = {
        v: 1,
        favorites: S.state.favorites.map(S.trackJson),
        playlists: S.state.playlists.map(S.playlistJson),
        recent: S.state.recent.map(S.trackJson),
        downloads: S.state.downloads,
        lyricOffsets: S.state.lyricOffsets,
        likedTimes: S.state.likedTimes,
        playEvents: S.state.playEvents.map(S.eventJson),
        hiddenLikes: S.state.hiddenLikes,
        followedArtists: S.state.followedArtists,
        channels: S.state.channels,
      };
      localStorage.setItem(LS_KEY, JSON.stringify(o));
    } catch (e) { console.warn('library write failed', e); }
  };
  S.save = U.debounce(() => S.persist(), 350);
  S.subscribe = (fn) => { S.listeners.add(fn); return () => S.listeners.delete(fn); };
  S.emit = () => { S.listeners.forEach((fn) => { try { fn(S.state); } catch (e) { console.warn(e); } }); };
  S.mutate = (fn) => {
    fn(S.state);
    S.save();
    S.emit();
    if (!S.applying) window.Sync && window.Sync.schedule();
  };

  // ---------- likes ----------
  S.isLiked = (id) => S.state.favorites.some((t) => t.id === id);
  S.toggleLike = (track) => {
    const i = S.state.favorites.findIndex((t) => t.id === track.id);
    if (i >= 0) {
      S.mutate((st) => {
        st.favorites.splice(i, 1);
        if (!st.hiddenLikes.includes(track.id)) st.hiddenLikes.push(track.id);
      });
      return false;
    }
    S.mutate((st) => {
      st.hiddenLikes = st.hiddenLikes.filter((x) => x !== track.id);
      st.favorites.unshift({ ...track, match: track.match || null });
      st.likedTimes[track.id] = now();
    });
    return true;
  };

  // ---------- recent ----------
  S.pushRecent = (track) => {
    S.mutate((st) => {
      st.recent = [track, ...st.recent.filter((t) => t.id === track.id ? false : !(t.title === track.title && t.artist === track.artist))].slice(0, 200);
    });
  };

  // ---------- play events ----------
  S.beginEvent = (track, source, durationMs) => {
    const e = {
      id: U.uid(12), trackId: track.id, title: track.title, artist: track.artist,
      thumbnail: track.thumbnail || null, album: track.album || null,
      startedAt: now(), listenedMs: 0, durationMs: Math.round(durationMs || (track.duration || 0) * 1000),
      source: source || 'other', completed: false, skipped: false,
    };
    S.mutate((st) => { st.playEvents.unshift(e); st.playEvents = st.playEvents.slice(0, MAX_EVENTS); });
    return e;
  };
  S.updateEvent = (e, patch, silent) => {
    if (!e) return;
    Object.assign(e, patch);
    if (silent) { S.save(); return; }
    S.mutate(() => {});
  };
  S.finishEvent = (e, completed, skipped) => {
    if (!e) return;
    const patch = {};
    if (completed) patch.completed = true;
    if (skipped && !completed) patch.skipped = true;
    S.updateEvent(e, patch);
  };

  // ---------- playlists ----------
  S.createPlaylist = (name, tracks) => {
    const p = { id: U.uid(10), name: name || '새 재생목록', createdAt: now(), updatedAt: now(), tracks: tracks || [], cover: null, sourceId: null };
    S.mutate((st) => { st.playlists.unshift(p); });
    return p;
  };
  S.playlistById = (id) => S.state.playlists.find((p) => p.id === id);
  S.addToPlaylist = (pid, tracks) => {
    let added = 0;
    S.mutate((st) => {
      const p = st.playlists.find((x) => x.id === pid); if (!p) return;
      const seen = new Set(p.tracks.map((t) => t.id));
      tracks.forEach((t) => { if (t.id && !seen.has(t.id)) { p.tracks.push(t); seen.add(t.id); added++; } });
      p.updatedAt = now();
    });
    return added;
  };
  S.toggleChannel = (ch) => {
    const i = S.state.channels.findIndex((c) => c.url === ch.url || c.name === ch.name);
    S.mutate((st) => {
      if (i >= 0) st.channels.splice(i, 1);
      else st.channels.unshift({ name: ch.name, url: ch.url || '', thumbnail: ch.thumbnail || null, addedAt: now() });
    });
    return i < 0;
  };
  S.isFollowing = (name) => S.state.followedArtists.some((a) => norm(a) === norm(name));
  S.toggleFollow = (name) => {
    const clean = String(name || '').trim(); if (!clean) return false;
    const had = S.isFollowing(clean);
    S.mutate((st) => {
      if (had) st.followedArtists = st.followedArtists.filter((a) => norm(a) !== norm(clean));
      else st.followedArtists = [clean, ...st.followedArtists];
    });
    return !had;
  };

  S.setLyricOffset = (id, ms) => { S.mutate((st) => { st.lyricOffsets[id] = Math.round(ms); }); };

  // ---------- Korean names for rows that were saved in English ----------
  // A row stored before the Korean lookup existed — a chart row, a like synced from
  // the phone, an old history line — keeps the English title it came with. Walk the
  // library a few rows at a time, ask the Korean storefront, and swap the name in
  // place. Slow on purpose: it runs in the background and never blocks a screen.
  const needsKo = (t) => t && t.title && !/[가-힣]/.test(String(t.title) + ' ' + String(t.artist || '').replace(/\s*-\s*topic$/i, ''));
  const koCopies = (id) => {
    const out = [];
    if (!id) return out;
    S.state.favorites.forEach((t) => { if (t.id === id) out.push(t); });
    S.state.recent.forEach((t) => { if (t.id === id) out.push(t); });
    S.state.playlists.forEach((p) => (p.tracks || []).forEach((t) => { if (t.id === id) out.push(t); }));
    (S.state.playEvents || []).forEach((e) => { if (e.trackId === id) out.push(e); });
    return out;
  };
  S.koCandidates = () => {
    const seen = new Set(), out = [];
    const take = (t) => {
      if (!t || !t.id || seen.has(t.id)) return;
      seen.add(t.id);
      if (!needsKo(t)) return;
      out.push(t);
    };
    S.state.favorites.forEach(take);
    S.state.playlists.forEach((p) => (p.tracks || []).forEach(take));
    S.state.recent.forEach(take);
    // history lines are their own copies: queue one per song that is not already looked up
    (S.state.playEvents || []).forEach((e) => {
      const id = e.trackId;
      if (!id || seen.has(id) || !needsKo(e)) return;
      seen.add(id);
      out.push(e);
    });
    return out;
  };

  S.backfillKorean = (opts) => {
    const o = opts || {};
    if (S._koRun) return S._koRun;
    const pool = S.koCandidates();
    if (!pool.length) return Promise.resolve(0);
    const limit = Math.min(pool.length, o.limit == null ? 80 : o.limit);
    const batch = 4;
    let changed = 0, done = 0;
    S._koRun = (async () => {
      for (let i = 0; i < limit; i += batch) {
        const chunk = pool.slice(i, i + batch);
        if (!chunk.length) break;
        const snap = chunk.map((t) => t.title + '\u0001' + t.artist);
        try { await API.localize(chunk, chunk.length, {}); } catch {}
        chunk.forEach((t, k) => {
          done++;
          if (snap[k] === t.title + '\u0001' + t.artist) return;
          changed++;
          // the same song can sit in a playlist, in recent and in the history
          koCopies(t.id).forEach((c) => { if (c !== t) { c.title = t.title; c.artist = t.artist; } });
        });
        if (changed && o.onProgress) { try { o.onProgress(changed, done); } catch {} }
        if (i + batch < limit) await U.wait(o.gap == null ? 800 : o.gap);
      }
      if (changed) {
        S.persist();
        S.emit();
        if (window.Sync && window.Sync.session) window.Sync.schedule();
      }
      return changed;
    })().finally(() => { S._koRun = null; });
    return S._koRun;
  };

  S.wipe = (all) => {
    S.mutate((st) => {
      st.playEvents = [];
      st.recent = [];
      st.downloads = [];
      if (all) { st.favorites = []; st.playlists = []; st.likedTimes = {}; st.hiddenLikes = []; st.followedArtists = []; }
      else { st.hiddenLikes = st.favorites.map((f) => f.id).concat(st.hiddenLikes); st.favorites = []; st.likedTimes = {}; }
    });
    if (window.Sync) window.Sync.afterWipe();
  };

  // ---------- taste ----------
  S.taste = () => {
    const st = S.state;
    const arts = {}, tracks = {}, albums = {}, hours = new Array(24).fill(0), weekdays = new Array(7).fill(0), sources = {};
    let plays = 0, completed = 0, skipped = 0, totalMs = 0;
    const newest = st.playEvents[0] ? st.playEvents[0].startedAt : 0;
    st.playEvents.forEach((e) => {
      if (!(e.listenedMs > 0)) return;
      const ageDays = (now() - e.startedAt) / 86400e3;
      const recency = ageDays <= 7 ? 1.25 : ageDays <= 30 ? 1 : 0.7;
      const base = (e.listenedMs / 60000) * recency * (e.completed ? 1.15 : 1) * (e.skipped ? 0.65 : 1);
      arts[norm(e.artist)] = (arts[norm(e.artist)] || 0) + base;
      tracks[e.trackId || norm(e.title)] = (tracks[e.trackId || norm(e.title)] || 0) + base;
      if (e.album) albums[norm(e.album)] = (albums[norm(e.album)] || 0) + base * 0.3;
      const d = new Date(e.startedAt);
      hours[d.getHours()] += base;
      weekdays[(d.getDay() + 6) % 7] += base;
      sources[e.source] = (sources[e.source] || 0) + 1;
      plays++; totalMs += e.listenedMs;
      if (e.completed) completed++;
      if (e.skipped) skipped++;
    });
    return { updatedAt: newest, artists: arts, tracks, albums, hours, weekdays, plays, completed, skipped, totalMs, sources };
  };

  // ---------- listening stats ----------
  S.stats = () => {
    const evs = S.state.playEvents;
    const artistMs = {}, trackMs = {}, genreMs = {}, srcCount = {};
    let total = 0, count = 0, completed = 0, skipped = 0;
    evs.forEach((e) => {
      const ms = e.listenedMs || 0;
      total += ms; count++;
      if (ms > 0) {
        artistMs[e.artist] = (artistMs[e.artist] || 0) + ms;
        const k = e.trackId || e.title;
        if (!trackMs[k]) trackMs[k] = { ms: 0, title: e.title, artist: e.artist, id: e.trackId, thumb: e.thumbnail, count: 0 };
        trackMs[k].ms += ms; trackMs[k].count++;
        const g = S.genreOf(e.title, e.artist, e.album);
        genreMs[g] = (genreMs[g] || 0) + ms;
      }
      srcCount[e.source] = (srcCount[e.source] || 0) + 1;
      if (e.completed) completed++;
      if (e.skipped) skipped++;
    });
    const distinct = new Set(evs.map((e) => e.trackId || e.title)).size;
    const topArtists = Object.entries(artistMs).sort((a, b) => b[1] - a[1]);
    const topTracks = Object.values(trackMs).sort((a, b) => b.ms - a.ms);
    const topGenres = Object.entries(genreMs).sort((a, b) => b[1] - a[1]);
    // streak of consecutive days with a listen
    const days = new Set(evs.map((e) => new Date(e.startedAt).toDateString()));
    let streak = 0; const d = new Date();
    while (days.has(d.toDateString())) { streak++; d.setDate(d.getDate() - 1); }
    return { totalMs: total, count, distinct, completed, skipped, topArtists, topTracks, topGenres, srcCount, streak };
  };

  const GENRE_RULES = [
    ['발라드', ['발라드', 'ballad', '이별']], ['K-Pop', ['k-pop', 'kpop', '아이돌', 'idol']],
    ['힙합', ['힙합', 'hip-hop', 'hiphop', 'rap', '랩', 'feat.']], ['R&B', ['r&b', 'rnb', '알앤비', 'neo soul']],
    ['록', ['록', 'rock', '메탈', 'metal']], ['인디', ['인디', 'indie', 'folk', '포크']],
    ['재즈', ['재즈', 'jazz', 'bossa']], ['클래식', ['클래식', 'classic', '교향', 'sonata', 'nocturne']],
    ['일렉트로닉', ['일렉', 'electronic', 'edm', 'house', 'synth', 'lo-fi', 'lofi']],
    ['OST', ['ost', '사운드트랙', 'original soundtrack']], ['트로트', ['트로트', 'trot']], ['댄스', ['댄스', 'dance', 'club']],
  ];
  S.genreOf = (title, artist, album) => {
    const hay = [title, artist, album].filter(Boolean).join(' ').toLowerCase();
    const hit = GENRE_RULES.find(([, words]) => words.some((w) => hay.includes(w)));
    return hit ? hit[0] : '기타';
  };

  S.artistCount = () => {
    const m = new Map();
    S.state.playEvents.forEach((e) => {
      if (!e.artist) return;
      const cur = m.get(e.artist) || { name: e.artist, count: 0, thumb: e.thumbnail, ms: 0 };
      cur.count++; cur.ms += e.listenedMs || 0;
      if (!cur.thumb && e.thumbnail) cur.thumb = e.thumbnail;
      m.set(e.artist, cur);
    });
    return Array.from(m.values()).sort((a, b) => b.ms - a.ms || b.count - a.count);
  };

  // ---------- merge (mirror of Android SyncMerge) ----------
  S.toPayload = (device) => {
    const st = S.state;
    const taste = S.taste();
    return {
      v: 1, savedAt: now(), device: device || 'Web',
      favorites: st.favorites.map(S.trackJson),
      hiddenLikes: st.hiddenLikes.slice(),
      followedArtists: st.followedArtists.slice(),
      likedTimes: { ...st.likedTimes },
      playlists: st.playlists.map(S.playlistJson),
      events: st.playEvents.map(S.eventJson),
      taste: {
        v: 1, updatedAt: taste.updatedAt, artists: taste.artists, tracks: taste.tracks, albums: taste.albums,
        hours: taste.hours, weekdays: taste.weekdays, completed: taste.completed, skipped: taste.skipped,
        plays: taste.plays, totalMs: taste.totalMs, sources: taste.sources,
      },
    };
  };

  S.mergeInto = (local, remote) => {
    if (!remote) return local;
    const localHidden = new Set(local.hiddenLikes || []);
    const favorites = (local.favorites || []).slice();
    const known = new Set(favorites.map((t) => t.id));
    (remote.favorites || []).forEach((raw) => {
      const t = S.trackFrom(raw);
      if (t.id && !localHidden.has(t.id) && !known.has(t.id)) { favorites.push(t); known.add(t.id); }
    });
    const hidden = new Set(localHidden);
    (remote.hiddenLikes || []).forEach((id) => { if (id) hidden.add(String(id)); });
    const playlists = S.mergePlaylists(local.playlists || [], (remote.playlists || []).map(S.playlistFrom));
    const events = S.mergeEvents(local.playEvents || [], (remote.events || []).map(S.eventFrom));
    const likedTimes = { ...(local.likedTimes || {}) };
    Object.entries(remote.likedTimes || {}).forEach(([k, v]) => {
      if (!(v > 0)) return;
      likedTimes[k] = likedTimes[k] > 0 ? Math.min(likedTimes[k], v) : v;
    });
    const followed = new Set((local.followedArtists || []).map(norm));
    const artists = (local.followedArtists || []).slice();
    (remote.followedArtists || []).forEach((a) => { const n = String(a || '').trim(); if (n && !followed.has(norm(n))) { followed.add(norm(n)); artists.push(n); } });
    return {
      ...local,
      favorites: favorites.filter((t) => !hidden.has(t.id)),
      hiddenLikes: Array.from(hidden),
      playlists, playEvents: events, likedTimes, followedArtists: artists,
    };
  };

  S.mergePlaylists = (local, remote) => {
    if (!remote.length) return local;
    const map = new Map();
    local.forEach((p) => map.set(p.id, p));
    remote.forEach((o) => {
      if (!o.id) return;
      const mine = map.get(o.id);
      if (!mine) { map.set(o.id, o); return; }
      const rows = mine.tracks.slice();
      const seen = new Set(rows.map((t) => t.id));
      o.tracks.forEach((t) => { if (t.id && !seen.has(t.id)) { rows.push(t); seen.add(t.id); } });
      const newer = (o.updatedAt || 0) > (mine.updatedAt || 0) ? o : mine;
      map.set(o.id, {
        ...mine, name: newer.name, tracks: rows,
        createdAt: Math.min(mine.createdAt || 0, o.createdAt || 0) || mine.createdAt,
        sourceId: mine.sourceId || o.sourceId || null,
        updatedAt: Math.max(mine.updatedAt || 0, o.updatedAt || 0),
      });
    });
    return Array.from(map.values());
  };

  S.mergeEvents = (local, remote) => {
    if (!remote.length) return local;
    const map = new Map();
    local.forEach((e) => map.set(e.id, e));
    remote.forEach((o) => {
      if (!o.id) return;
      const mine = map.get(o.id);
      if (!mine) { map.set(o.id, o); return; }
      const keep = (o.listenedMs || 0) > (mine.listenedMs || 0) ? o : mine;
      const completed = mine.completed || o.completed;
      const skipped = (mine.skipped || o.skipped) && !completed;
      map.set(o.id, { ...keep, durationMs: Math.max(mine.durationMs || 0, o.durationMs || 0), completed, skipped, thumbnail: keep.thumbnail || mine.thumbnail || o.thumbnail, album: keep.album || mine.album || o.album });
    });
    return Array.from(map.values()).sort((a, b) => b.startedAt - a.startedAt).slice(0, MAX_EVENTS);
  };

  S.applyRemote = (remote) => {
    if (!remote) return false;
    S.applying = true;
    try {
      const merged = S.mergeInto(S.state, remote);
      S.state = merged;
      S.persist();
      S.emit();
    } finally { S.applying = false; }
    return true;
  };

  S.replaceAll = (st) => { S.state = st; S.persist(); S.emit(); };

  window.Store = S;
})();
