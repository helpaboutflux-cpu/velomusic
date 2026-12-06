/* Catalogue, lyrics, translation and YouTube metadata. Everything here is CORS-safe or degrades quietly. */
(function () {
  const U = window.U;
  const API = {};

  // VeloMusic proxy Worker (Cloudflare, free plan). Chart, YouTube search/matching,
  // full-audio relay and lyric CORS live there because the browser cannot reach them.
  API.proxyBase = 'https://velomusic-proxy.helpaboutflux.workers.dev';
  API.audioUrl = (id, itag) => `${API.proxyBase}/yt/audio?id=${encodeURIComponent(id)}${itag ? '&itag=' + itag : ''}`;

  const j = async (url, opts, ms) => {
    const ctrl = new AbortController();
    const t = setTimeout(() => ctrl.abort(), ms || 12000);
    try {
      const r = await fetch(url, Object.assign({ signal: ctrl.signal, referrerPolicy: 'no-referrer' }, opts || {}));
      if (!r.ok) throw new Error('HTTP ' + r.status);
      return await r.json();
    } finally { clearTimeout(t); }
  };

  const big = (u) => (u || '').replace(/\/\d+x\d+(bb)?\.(jpg|png)/, '/600x600bb.$2').replace('/100x100bb', '/600x600bb');

  // iTunes hands out 60/100px artwork for a song, but the same image exists at the
  // same path in any size: asking for the big one is free and keeps a 340px Moment
  // card (2x on a phone) from being a blur. YouTube thumbnails get their largest
  // frame too, with an onerror step-down in the views.
  API.hiRes = (url, size) => {
    if (!url) return url;
    const px = size || 1000;
    let out = String(url);
    out = out.replace(/\/\d+x\d+([a-z]{0,2})?(?:-\d+)?\.(jpe?g|png|webp)(\?.*)?$/i, `/${px}x${px}bb.$2$3`);
    if (/i\.ytimg\.com/.test(out)) out = out.replace(/\/(mqdefault|hqdefault|sddefault|hq720|default)\.jpg/i, '/maxresdefault.jpg');
    return out;
  };
  // background-image cannot fall back, so only upgrade the storefront's own artwork
  API.hiResSoft = (url, size) => {
    if (!url) return url;
    const px = size || 1000;
    const out = String(url);
    if (!/mzstatic\.com|\/\d+x\d+([a-z]{0,2})?(?:-\d+)?\.(jpe?g|png|webp)(\?.*)?$/i.test(out)) return out;
    return out.replace(/\/\d+x\d+([a-z]{0,2})?(?:-\d+)?\.(jpe?g|png|webp)(\?.*)?$/i, `/${px}x${px}bb.$2$3`);
  };

  // ================= iTunes =================
  API.itunes = {
    async search(term, opts) {
      const o = Object.assign({ country: 'KR', media: 'music', entity: 'song', limit: 25, lang: 'ko_kr' }, opts || {});
      const stores = o.country === 'KR' ? ['KR', 'JP', 'US'] : [o.country];
      for (const country of stores) {
        try {
          const data = await j('https://itunes.apple.com/search?' + U.qs({ term, country, media: o.media, entity: o.entity, limit: o.limit, lang: o.lang }));
          const list = (data.results || []).map(API.itunes.toTrack).filter((t) => t && t.title);
          if (list.length) return list;
        } catch (e) { /* next storefront */ }
      }
      return [];
    },
    toTrack(r) {
      if (!r || !r.trackId) return null;
      return {
        id: 'itunes:' + r.trackId,
        title: r.trackName || r.collectionName || '',
        artist: r.artistName || '',
        album: r.collectionName || null,
        thumbnail: big(r.artworkUrl100 || r.artworkUrl60),
        duration: Math.round((r.trackTimeMillis || 0) / 1000),
        kind: 'MUSIC',
        explicit: /explicit/i.test(r.trackExplicitness || ''),
        match: `${r.trackName || ''} ${r.artistName || ''}`.trim(),
        alias: null,
        preview: r.previewUrl || null,
        itunesId: r.trackId,
        genre: r.primaryGenreName || '',
        collectionId: r.collectionId || null,
      };
    },
    async chart(limit, store) {
      const stores = store ? [store] : ['kr', 'jp', 'us'];
      let entries = [], country = 'kr';
      for (const c of stores) {
        try {
          const data = await j(`https://itunes.apple.com/${c}/rss/topsongs/limit=${limit || 100}/json`, null, 15000);
          const e = (data.feed && data.feed.entry) || [];
          if (e.length) { entries = e; country = c; break; }
        } catch (err) { /* next storefront */ }
      }
      API.chartStore = country;
      return entries.map((e, i) => {
        const name = (e['im:name'] || {}).label || '';
        const artist = (e['im:artist'] || {}).label || '';
        const imgs = e['im:image'] || [];
        const img = imgs.length ? imgs[imgs.length - 1].label : null;
        const id = ((e.id || {}).attributes || {})['im:id'] || ('chart-' + i);
        return {
          id: 'chart-' + id, title: name, artist, album: (e['im:collection'] && e['im:collection']['im:name'] && e['im:collection']['im:name'].label) || null,
          thumbnail: big(img), duration: 0, kind: 'MUSIC', explicit: false, match: `${name} ${artist}`.trim(), rank: i + 1,
        };
      }).filter((t) => t.title);
    },
    async lookup(collectionId, entity) {
      const data = await j('https://itunes.apple.com/lookup?' + U.qs({ id: collectionId, entity: entity || 'song', country: 'KR', limit: 200 }));
      return (data.results || []).map(API.itunes.toTrack).filter(Boolean);
    },
    async artist(term) {
      const o = Object.assign({ country: 'KR', media: 'music', entity: 'musicArtist', limit: 12, lang: 'ko_kr' }, term || {});
      const data = await j('https://itunes.apple.com/search?' + U.qs({ term: o.term, country: o.country, media: o.media, entity: 'musicArtist', limit: o.limit }));
      return (data.results || []).map((r) => ({ id: r.artistId, name: r.artistName, genre: r.primaryGenreName, url: r.artistLinkUrl }));
    },
    /** Every song of one artist id: the discography, not a term match. */
    async byArtist(artistId, limit) {
      if (!artistId) return [];
      const data = await j('https://itunes.apple.com/lookup?' + U.qs({ id: artistId, entity: 'song', country: 'KR', limit: limit || 200 }), null, 15000);
      return (data.results || []).map(API.itunes.toTrack).filter((t) => t && t.title);
    },
  };


  // ================= artist catalogue =================
  // One artist, one page — whatever spelling the app knows for the name and whichever
  // catalogue answers. The storefront carries clean titles and durations but rate-limits
  // a busy browser (a 403 with no results), so YouTube's art-track shelf ("<name> topic")
  // is asked in parallel: its rows are plain song titles and its channel is named after
  // the artist. Korean and English spellings of one artist are searched together — from
  // the small table below, which covers the names the app actually meets — so '아일릿'
  // and 'ILLIT' are the same artist page.
  const ARTIST_ALIAS_GROUPS = [
    ['아일릿', 'ILLIT'], ['아이유', 'IU'], ['방탄소년단', 'BTS'], ['뉴진스', 'NewJeans', 'New Jeans'],
    ['르세라핌', 'LE SSERAFIM', 'Le Sserafim'], ['에스파', 'aespa'], ['트와이스', 'TWICE'],
    ['블랙핑크', 'BLACKPINK'], ['세븐틴', 'SEVENTEEN'], ['스트레이 키즈', 'Stray Kids'],
    ['엔하이픈', 'ENHYPEN'], ['있지', 'ITZY'], ['엔시티 드림', 'NCT DREAM'], ['엔시티', 'NCT'],
    ['엑소', 'EXO'], ['샤이니', 'SHINee'], ['소녀시대', 'Girls Generation', "Girls' Generation"],
    ['레드벨벳', 'Red Velvet'], ['마마무', 'MAMAMOO'], ['여자친구', 'GFRIEND'],
    ['오마이걸', 'OH MY GIRL'], ['러블리즈', 'Lovelyz'], ['프로미스나인', 'fromis_9'],
    ['몬스타엑스', 'MONSTA X'], ['갓세븐', 'GOT7'], ['아이즈원', 'IZ*ONE'], ['케이플러', 'Kep1er'],
    ['아이브', 'IVE'], ['엔믹스', 'NMIXX'], ['베이비몬스터', 'BABYMONSTER'], ['투어스', 'TWS'],
    ['보이넥스트도어', 'BOYNEXTDOOR'], ['라이즈', 'RIIZE'], ['제로베이스원', 'ZEROBASEONE'],
    ['키스오브라이프', 'KISS OF LIFE'], ['임영웅', 'Lim Young Woong'], ['태연', 'TAEYEON', 'Taeyeon'],
    ['백현', 'BAEKHYUN'], ['지코', 'ZICO'], ['악뮤', 'AKMU'], ['볼빨간사춘기', 'Bolbbalgan4', 'Bol4'],
    ['멜로망스', 'MeloMance'], ['자우림', 'Jaurim'], ['윤하', 'YOUNHA', 'Younha'],
    ['성시경', 'Sung Si Kyung'], ['크러쉬', 'Crush'], ['헤이즈', 'HEIZE'], ['비비', 'BIBI'],
    ['이무진', 'Lee Mujin'], ['잔나비', 'JANNABI'], ['십센치', '10CM'], ['새소년', 'SE SO NEON'],
    ['아야츠노 유니', 'Ayatsuno Yuni', '아야츠노유니'],
  ];

  const artNorm = (s) => {
    let v = String(s == null ? '' : s);
    try { v = v.normalize('NFKC'); } catch {}
    return v.toLowerCase().replace(/\s*-\s*topic\s*$/, '').replace(/[^0-9a-z가-힣]+/g, '');
  };
  API.artistNorm = artNorm;

  /** Every spelling of this artist the app will search for, the given one first. */
  API.artistNames = (name) => {
    const out = [];
    const add = (v) => {
      const s = String(v == null ? '' : v).trim();
      if (!s) return;
      if (out.some((x) => artNorm(x) === artNorm(s))) return;
      out.push(s);
    };
    add(name);
    const key = artNorm(name);
    if (key) {
      ARTIST_ALIAS_GROUPS.forEach((group) => {
        if (group.some((n) => artNorm(n) === key)) group.forEach(add);
      });
    }
    return out;
  };

  const artistRowKey = (t) => artNorm(t && t.title) + '|' + artNorm(String((t && t.artist) || '').split(/,|&|feat\./i)[0]);
  API.artistTrackKey = artistRowKey;

  /** Does a row's artist (a channel, a credit) belong to one of these spellings? */
  const artistMatches = (value, names) => {
    const v = artNorm(String(value || '').split(/,|&|feat\./i)[0]);
    if (!v) return false;
    return names.some((n) => {
      const k = artNorm(n);
      if (!k) return false;
      if (v === k) return true;
      if (k.length >= 2 && v.includes(k)) return true;
      return k.length > 2 && v.length >= 2 && k.includes(v);
    });
  };
  API.artistMatches = artistMatches;

  /** Two source lists as one, the first source's row winning for the same song. */
  function artistMerge(primary, secondary, limit, names) {
    const out = [], seen = new Set();
    // Every spelling of this artist folds to one token, so the storefront's 'ILLIT'
    // and YouTube's '아일릿' are the same artist when the same song comes from both.
    const who = (t) => (names && names.length && artistMatches(t.artist, names)
      ? '~'
      : artNorm(String((t && t.artist) || '').split(/,|&|feat\./i)[0]));
    const push = (t) => {
      if (!t || !t.title || !t.id) return;
      const k = artNorm(t.title) + '|' + who(t);
      if (seen.has('i:' + t.id) || seen.has('k:' + k)) return;
      seen.add('i:' + t.id);
      seen.add('k:' + k);
      out.push(t);
    };
    (primary || []).forEach(push);
    (secondary || []).forEach(push);
    return out.slice(0, limit || 60);
  }
  API.artistMerge = artistMerge;

  /** "ILLIT (아일릿) 'Magnetic' Official MV" → "Magnetic". */
  function cleanArtistTitle(raw, names) {
    let s = String(raw || '');
    try { s = s.normalize('NFKC'); } catch {}
    s = s.replace(/\[[^\]]*\]/g, ' ');
    s = s.replace(/\([^)]*(?:official|\bmv\b|m\/v|가사|lyrics?|4k|live|audio)[^)]*\)/gi, ' ');
    s = s.replace(/\b(?:official\s*(?:mv|m\/v|music video|video|audio|performance|live|lyric(?:s)? video)|m\/v|mv|music video|뮤직비디오|lyric(?:s)? video|lyrics?|audio|가사|직캠|교차편집)\b/gi, ' ');
    s = s.replace(/\b(?:4k|8k|uhd|hd|1080p|2160p)\b/gi, ' ');
    (names || []).forEach((n) => {
      const esc = String(n).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
      if (!esc) return;
      s = s.replace(new RegExp('^' + esc + '\\s*(\\([^)]*\\))?\\s*[-–:|]*\\s*', 'i'), '');
    });
    s = s.replace(/\s*[|｜]\s*.*$/, ' ');
    s = s.replace(/\s{2,}/g, ' ').replace(/^[\s'"“”‘’]+|[\s'"“”‘’]+$/g, '');
    return s.trim();
  }
  API.cleanArtistTitle = cleanArtistTitle;

  async function artistFromStore(names, limit) {
    const out = [];
    for (const term of names) {
      if (out.length >= limit) break;
      try {
        const found = await API.itunes.artist({ term });
        const best = found.find((a) => artNorm(a.name) === artNorm(term))
          || found.find((a) => artistMatches(a.name, names))
          || null;
        if (best && best.id) {
          const rows = await API.itunes.byArtist(best.id, 200);
          rows.filter((t) => artistMatches(t.artist, names)).forEach((t) => out.push(t));
        }
      } catch { /* the storefront may be rate-limiting */ }
      if (out.length < 5) {
        try {
          const rows = await API.itunes.search(term, { limit: 50 });
          rows.filter((t) => artistMatches(t.artist, names)).forEach((t) => out.push(t));
        } catch {}
      }
    }
    return artistMerge(out, [], limit, names);
  }

  /** A take that is not the song itself: a backing track, a sped-up edit, a cover. */
  const ARTIST_JUNK = /(^|[\s([\-])(inst\.?|instrumental|sped up|speed up|nightcore|slowed|reverb|karaoke|노래방|반주|\bmr\b)(?=[\s)\]\-]|$)/i;

  async function artistFromYouTube(names, display, limit) {
    const own = [], other = [];
    const add = (list, strict) => (list || []).forEach((v) => {
      const id = v && (v.videoId || v.id);
      if (!id) return;
      const dur = Number(v.duration) || 0;
      if (dur > 900) return;                                  // a playlist, not a song
      const channel = v.artist || '';
      const raw = String(v.title || '');
      const ownChannel = artistMatches(channel, names);
      if (strict && !(ownChannel || names.some((n) => artNorm(raw).includes(artNorm(n))))) return;
      const title = cleanArtistTitle(raw, names);
      if (!title || ARTIST_JUNK.test(title)) return;
      const row = {
        id, videoId: id, title, artist: display, thumbnail: v.thumbnail || API.thumbHQ(id),
        duration: dur, kind: 'MUSIC', album: null, match: `${title} ${display}`.trim(), preview: null,
      };
      // the artist's own channel first; a cover channel's clip stays, but behind
      (ownChannel ? own : other).push(row);
    });
    for (const term of names) {
      if (own.length + other.length >= limit) break;
      // art tracks: the cleanest song shelf YouTube has (title = the song alone)
      try { add(await API.ytSearch(term + ' topic', 'music_songs'), true); } catch {}
      if (own.length < 6) { try { add(await API.ytSearch(term + ' songs', 'music_songs'), true); } catch {} }
      if (own.length < 4) { try { add(await API.ytSearch(term, 'music_songs'), true); } catch {} }
    }
    return artistMerge(own, other, limit, names);
  }

  /**
   * The songs an artist page shows: the storefront and YouTube in parallel, merged by
   * song, each half reported as it lands so the page fills while the slower one runs.
   */
  API.artistSongs = async (name, opts, onPart) => {
    const names = API.artistNames(name);
    const limit = Math.max(8, Math.min(80, (opts && opts.limit) || 40));
    const display = names[0] || String(name || '');
    const got = { store: [], tube: [] };
    let done = false;
    const report = () => {
      if (done) return;
      try { if (onPart) onPart(artistMerge(got.store, got.tube, limit, names), got); } catch {}
    };
    const run = async (key, fn) => { try { got[key] = await fn(); } catch {} report(); };
    await Promise.all([
      run('store', () => artistFromStore(names, limit)),
      run('tube', () => artistFromYouTube(names, display, limit)),
    ]);
    done = true;
    return { tracks: artistMerge(got.store, got.tube, limit, names), aliases: names };
  };

  API.enrichTrack = async (t) => {
    if (!t) return t;
    if (t.preview && t.duration && t.album) return t;
    const m = /^(?:chart-|itunes:?)(\d+)$/.exec(String(t.id || ''));
    if (m) {
      try {
        const d = await j('https://itunes.apple.com/lookup?id=' + m[1] + '&entity=song');
        const r = (d.results || [])[0];
        if (r) {
          t.preview = t.preview || r.previewUrl || null;
          t.duration = t.duration || Math.round((r.trackTimeMillis || 0) / 1000);
          t.album = t.album || r.collectionName || null;
          t.thumbnail = t.thumbnail || big(r.artworkUrl100);
          t.title = t.title || r.trackName || '';
          t.artist = t.artist || r.artistName || '';
        }
      } catch {}
    }
    // Chart tracks (Melon/Genie ids) carry no preview: ask the catalogue so a
    // blocked YouTube still falls back to a 30s preview instead of silence.
    if (!t.preview && t.title) {
      try {
        const list = await API.itunes.search(`${t.title} ${t.artist || ''}`.trim(), { limit: 5 });
        const want = String(t.title).toLowerCase();
        const hit = list.find((x) => x.title && x.title.toLowerCase().includes(want.slice(0, 8))) || list[0];
        if (hit) {
          t.preview = hit.preview || null;
          if (!t.duration) t.duration = hit.duration || 0;
          if (!t.album) t.album = hit.album || null;
          if (!t.thumbnail) t.thumbnail = hit.thumbnail || null;
          t.itunesId = hit.itunesId || null;
        }
      } catch {}
    }
    return t;
  };

  // ================= Lyrics =================
  const lrcTime = (s) => {
    const m = /^\[(\d+):(\d+(?:[.:]\d+)?)\]/.exec(s);
    if (!m) return null;
    return parseInt(m[1], 10) * 60 + parseFloat(m[2].replace(':', '.'));
  };

  API.parseLrc = (text) => {
    if (!text) return [];
    const out = [];
    String(text).split(/\r?\n/).forEach((raw) => {
      const stamps = raw.match(/\[(\d+):(\d+(?:[.:]\d+)?)\]/g);
      if (!stamps) return;
      const textPart = raw.replace(/\[[^\]]*\]/g, '').trim();
      if (!textPart) return;
      stamps.forEach((st) => {
        const m = /\[(\d+):(\d+(?:[.:]\d+)?)\]/.exec(st);
        const t = parseInt(m[1], 10) * 60 + parseFloat(m[2].replace(':', '.'));
        out.push({ t, text: textPart, words: API.parseInlineWords(textPart) });
      });
    });
    return out.sort((a, b) => a.t - b.t);
  };

  // enhanced LRC / krc style <mm:ss.xx>word
  API.parseInlineWords = (line) => {
    const re = /<(\d+):(\d+(?:\.\d+)?)>([^<]*)/g;
    const words = []; let m;
    while ((m = re.exec(line))) {
      const t = parseInt(m[1], 10) * 60 + parseFloat(m[2]);
      const w = m[3];
      if (w) words.push({ t, w });
    }
    return words.length > 1 ? words : null;
  };

  // NetEase YRC: "[lineStart,dur](wordStart,dur,0)단어(…)" — real word timestamps
  API.parseYrc = (text) => {
    const out = [];
    String(text || '').split(/\r?\n/).forEach((raw) => {
      const line = raw.trim();
      const head = /^\[(\d+),(\d+)\](.*)$/.exec(line);
      if (!head) return;
      const start = Number(head[1]) / 1000;
      const body = head[3];
      const words = [];
      const re = /\((\d+),(\d+),\d+\)([^()]*)/g;
      let m;
      while ((m = re.exec(body))) {
        const t = Number(m[1]) / 1000;
        const w = m[3];
        if (w) words.push({ t, w });
      }
      const text = (words.length ? words.map((x) => x.w).join('') : body).trim();
      if (!text) return;
      out.push({ t: start, text, words: words.length > 1 ? words : null });
    });
    return out.sort((a, b) => a.t - b.t);
  };

  API.lyrics = {
    async lrclibSearch(q, limit) {
      const data = await j('https://lrclib.net/api/search?' + U.qs({ q, limit: limit || 8 }), null, 12000);
      return Array.isArray(data) ? data : [];
    },
    async lrclibGet(title, artist, album, duration) {
      const url = 'https://lrclib.net/api/get?' + U.qs({ track_name: title, artist_name: artist, album_name: album || undefined, duration: duration ? Math.round(duration) : undefined });
      try { return await j(url, null, 12000); } catch { return null; }
    },
    async ovh(title, artist) {
      const data = await j(`https://api.lyrics.ovh/v1/${encodeURIComponent(artist)}/${encodeURIComponent(title)}`, null, 12000);
      return data && data.lyrics ? data.lyrics : null;
    },
    async netease(q, track) {
      const out = await API.proxyJson(API.proxyBase + '/lyrics/netease?' + U.qs({ q }));
      const song = out && out.data;
      const raw = song && song.lrc;
      if (!raw) return null;
      const lines = API.parseLrc(raw);
      return lines.length ? { lines, source: 'NetEase' } : null;
    },
    async kugou(q) {
      const out = await API.proxy('https://mobileservice.kugou.com/api/v3/search/song?' + U.qs({ format: 'json', keyword: q, page: 1, pagesize: 3 }), 'json');
      const info = out && out.data && out.data.info && out.data.info[0];
      if (!info) return null;
      return null; // krc needs binary decode; handled as unavailable rather than shown wrong
    },
    // Word-by-word lyrics: the Worker resolves the NetEase song id, then its own
    // allow-listed relay fetches the same lyric endpoint with yv=-1, which carries
    // the yrc block (word timestamps) when the song has one.
    async neteaseWord(q) {
      try {
        const base = await API.proxyJson(API.proxyBase + '/lyrics/netease?' + U.qs({ q }));
        const id = base && base.data && base.data.id;
        if (!id) return null;
        const target = `https://music.163.com/api/song/lyric?id=${id}&lv=-1&kv=-1&tv=-1&yv=-1`;
        const d = await API.proxyJson(API.proxyBase + '/proxy?' + U.qs({ url: target }));
        const yrc = d && d.yrc && d.yrc.lyric;
        if (!yrc) return null;
        const lines = API.parseYrc(yrc);
        if (!lines.some((l) => l.words)) return null;
        return { lines, source: 'NetEase', words: true };
      } catch { return null; }
    },
  };

  // A tiny proxy chain for the sources that send no CORS header. If none answers, the source is skipped.
  const PROXIES = [
    (u) => 'https://api.allorigins.win/raw?url=' + encodeURIComponent(u),
    (u) => 'https://api.codetabs.com/v1/proxy?quest=' + encodeURIComponent(u),
    (u) => 'https://corsproxy.io/?url=' + encodeURIComponent(u),
  ];
  API.proxy = async (url, kind) => {
    for (const p of PROXIES) {
      try {
        const r = await U.withTimeout(fetch(p(url), { referrerPolicy: 'no-referrer' }), 7000, '프록시');
        if (!r.ok) continue;
        const text = await r.text();
        if (!text || text.length < 2) continue;
        if (kind === 'json') { try { return JSON.parse(text); } catch { continue; } }
        return text;
      } catch { }
    }
    return null;
  };
  API.proxyJson = async (url, ms) => {
    try { return await j(url, null, ms || 12000); } catch { return null; }
  };

  /** Pick the best lyric set for a track. Fast synced sources first, then a short race for the rest. */
  const lyricCache = new Map();
  const cap = (p, ms, fallback) => Promise.race([p, new Promise((r) => setTimeout(() => r(fallback), ms))]);
  API.findLyrics = async (track, opts) => {
    const force = opts && opts.force;
    const key = `${track.title}|${track.artist}|${track.duration || ''}`;
    if (!force && lyricCache.has(key)) return lyricCache.get(key);
    const title = track.title.replace(/\s*\(.*?(feat|with|ft)\..*?\)/i, '').trim();
    const artist = (track.artist || '').split(/,|&|feat\./i)[0].trim();
    const dur = track.duration || 0;

    const shape = (r, source) => {
      if (!r) return null;
      if (r.syncedLyrics) return { source, synced: true, lines: API.parseLrc(r.syncedLyrics) };
      if (r.plainLyrics) return { source, synced: false, lines: String(r.plainLyrics).split(/\r?\n/).filter(Boolean).map((text) => ({ t: null, text })) };
      return null;
    };

    // 1) LRCLIB exact + search together (both answer in well under a second normally)
    let found = null;
    const [exact, list] = await Promise.all([
      cap(API.lyrics.lrclibGet(title, artist, track.album, dur).catch(() => null), 7000, null),
      cap(API.lyrics.lrclibSearch(`${title} ${artist}`, 10).catch(() => []), 7000, []),
    ]);
    const exactShape = shape(exact, 'LRCLIB');
    const scored = (list || []).map((r) => {
      let sc = 0;
      if ((r.syncedLyrics || '').trim()) sc += 3;
      if ((r.trackName || '').toLowerCase() === title.toLowerCase()) sc += 3;
      if (artist && (r.artistName || '').toLowerCase().includes(artist.toLowerCase().split(' ')[0])) sc += 2;
      if (dur && r.duration && Math.abs(r.duration - dur) <= 4) sc += 2;
      return { r, sc };
    }).sort((a, b) => b.sc - a.sc);
    const searchShape = scored[0] ? shape(scored[0].r, 'LRCLIB') : null;
    if (exactShape && exactShape.synced) found = exactShape;
    else if (searchShape && searchShape.synced) found = searchShape;
    else found = exactShape || searchShape;

    // 2) nothing synced yet: give NetEase and lyrics.ovh a short race
    if (!found || !found.synced) {
      const [ne, ovh] = await Promise.all([
        cap(API.lyrics.netease(`${title} ${artist}`, track).catch(() => null), 4500, null),
        cap(API.lyrics.ovh(title, artist).catch(() => null), 5000, null),
      ]);
      const neShape = ne && ne.lines && ne.lines.length ? { source: 'NetEase', synced: true, lines: ne.lines } : null;
      const ovhShape = ovh ? { source: 'lyrics.ovh', synced: false, lines: String(ovh).split(/\r?\n/).map((x) => x.trim()).filter(Boolean).map((text) => ({ t: null, text })) } : null;
      if (neShape) found = neShape;
      else if (!found && ovhShape) found = ovhShape;
    }
    // 3) real word timestamps (NetEase yrc) so the sweep follows the singer
    const wantWords = !(window.Settings && window.Settings.get().wordLyrics === false);
    if (wantWords && (!found || !found.lines.some((l) => l.words))) {
      const w = await cap(API.lyrics.neteaseWord(`${title} ${artist}`.trim()).catch(() => null), 6500, null);
      if (w && w.lines && w.lines.some((l) => l.words)) found = { source: w.source, synced: true, lines: w.lines, wordSynced: true };
    }
    lyricCache.set(key, found);
    return found;
  };

  API.lyricsByQuery = async (q) => {
    const list = await API.lyrics.lrclibSearch(q, 12);
    return list.map((r) => ({
      id: r.id, title: r.trackName, artist: r.artistName, album: r.albumName,
      duration: r.duration, synced: !!r.syncedLyrics,
    }));
  };

  // ================= translate =================
  const trCache = new Map();
  const splitToLines = (joined, n) => {
    const parts = String(joined || '').split(/\n+/).map((x) => x.trim()).filter(Boolean);
    if (n === 1) return [(parts.join(' ') || String(joined || '')).trim()];
    if (parts.length === n) return parts;
    return null;
  };

  const gtxOne = async (text, tl, useProxy) => {
    const url = 'https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=' + tl + '&dt=t&q=' + encodeURIComponent(text);
    let data = null;
    if (useProxy) data = await API.proxy(url, 'json');
    else data = await U.withTimeout(j(url, null, 9000), 9500, '번역');
    if (Array.isArray(data) && Array.isArray(data[0])) return data[0].map((p) => p[0] || '').join('');
    return null;
  };

  const guessLang = (s) => {
    const t = String(s || '');
    if (/[가-힣]/.test(t)) return 'ko';
    if (/[\u3040-\u30ff]/.test(t)) return 'ja';
    if (/[\u0400-\u04ff]/.test(t)) return 'ru';
    if (/[\u4e00-\u9fff]/.test(t)) return 'zh-CN';
    return 'en';
  };

  async function translateBlock(texts, tl) {
    const joined = texts.join('\n');
    const src = guessLang(joined);
    if (src === tl) return texts.map(() => '');
    const n = texts.length;

    const google = async () => {
      try {
        const r = await gtxOne(joined, tl, false);
        const parts = r ? splitToLines(r, n) : null;
        return parts && parts.some(Boolean) ? parts : null;
      } catch { return null; }
    };
    const myMemory = async () => {
      try {
        const q = joined.slice(0, 460);
        const r = await j(`https://api.mymemory.translated.net/get?q=${encodeURIComponent(q)}&langpair=${encodeURIComponent(src)}|${tl}`, null, 8000);
        const tr = (r && r.responseData && r.responseData.translatedText) || '';
        if (tr && !/INVALID SOURCE LANGUAGE|MYMEMORY WARNING|QUERY LENGTH LIMIT/i.test(tr)) {
          return splitToLines(tr, n) || (n === 1 ? [tr.trim()] : null);
        }
      } catch {}
      return null;
    };
    // both answer about as fast; take whichever comes back usable first
    const [g, m] = await Promise.all([google(), myMemory()]);
    if (g) return g;
    if (m) return m;
    // last resort: Google through a CORS relay
    try {
      const r = await gtxOne(joined, tl, true);
      const parts = r ? splitToLines(r, n) : null;
      if (parts && parts.some(Boolean)) return parts;
    } catch {}
    return null;
  }

  API.translateLines = async (lines, target) => {
    const tl = target || 'ko';
    const texts = lines.map((l) => String(l.text || '').trim());
    const key = tl + '|' + texts.join('\n');
    if (trCache.has(key)) return trCache.get(key);
    const out = new Array(texts.length).fill('');
    const idxs = texts.map((t, i) => (t ? i : -1)).filter((i) => i >= 0);
    const blocks = [];
    for (let s = 0; s < idxs.length; s += 4) blocks.push(idxs.slice(s, s + 4));

    let b = 0;
    const run = async () => {
      while (b < blocks.length) {
        const chunk = blocks[b++];
        let parts = await translateBlock(chunk.map((i) => texts[i]), tl);
        if (!parts) {
          parts = new Array(chunk.length).fill('');
          for (let k = 0; k < chunk.length; k++) {
            const one = await translateBlock([texts[chunk[k]]], tl);
            parts[k] = (one && one[0]) || '';
          }
        }
        chunk.forEach((i, k) => { out[i] = parts[k] || ''; });
      }
    };
    await Promise.all([run(), run(), run(), run()]);
    if (!out.some(Boolean)) return null;
    trCache.set(key, out);
    return out;
  };

  // ================= YouTube metadata =================
  const oeCache = new Map();
  API.oembed = async (id) => {
    if (!id) return null;
    if (oeCache.has(id)) return oeCache.get(id);
    try {
      const data = await j(`https://www.youtube.com/oembed?url=${encodeURIComponent('https://www.youtube.com/watch?v=' + id)}&format=json`, null, 8000);
      const meta = { id, title: data.title || '', author: data.author_name || '', authorUrl: data.author_url || '', thumbnail: `https://i.ytimg.com/vi/${id}/mqdefault.jpg` };
      oeCache.set(id, meta);
      return meta;
    } catch { return null; }
  };

  // Search suggestions (JSONP, so no CORS problem at all).
  API.suggest = (q) => new Promise((resolve) => {
    if (!q) return resolve([]);
    const cb = 'veloSug' + U.uid(6);
    const s = document.createElement('script');
    let done = false;
    const cleanup = () => { try { delete window[cb]; } catch {} s.remove(); };
    const timer = setTimeout(() => { if (!done) { done = true; cleanup(); resolve([]); } }, 3500);
    window[cb] = (data) => {
      done = true; clearTimeout(timer);
      const list = (data && data[1]) || [];
      cleanup();
      resolve(list.map((x) => (Array.isArray(x) ? x[0] : x)).filter(Boolean).slice(0, 8));
    };
    s.src = `https://suggestqueries.google.com/complete/search?client=youtube&ds=yt&hl=ko&q=${encodeURIComponent(q)}&callback=${cb}`;
    s.onerror = () => { if (!done) { done = true; clearTimeout(timer); cleanup(); resolve([]); } };
    document.head.appendChild(s);
  });

  API.thumb = (id) => `https://i.ytimg.com/vi/${id}/mqdefault.jpg`;
  API.thumbHQ = (id) => `https://i.ytimg.com/vi/${id}/hqdefault.jpg`;


  // Related tracks for continuous listening (catalogue based — no YouTube key needed).
  // Same artist first, then the same genre, then the song's YouTube mixes, then the
  // chart — enough rows to fill the player's related panel (20+).
  const REL_JUNK = /(inst\.?(\s|$)|instrumental|\bmr\b|off\s*vocal|karaoke|노래방|반주|무반주|\d+\s*시간|플레이리스트|playlist)/i;
  const relTitle = (t) => String(t.title || '').normalize('NFKC').toLowerCase()
    .replace(/\((?:[^)]*)\)|\[[^\]]*\]/g, ' ')
    .replace(/\b(feat\.?|ft\.?)\b.*$/, ' ')
    .replace(/[^0-9a-z가-힣]+/g, '');
  const relArtist = (t) => String(t.artist || '').toLowerCase()
    .replace(/\s*-\s*topic$/, '').replace(/\bvevo\b/g, '').replace(/[^0-9a-z가-힣]+/g, '');

  API.related = async (track, opts) => {
    if (!track) return [];
    const limit = Math.max(6, Math.min(30, (opts && opts.limit) || 24));
    const artist = String(track.artist || '').split(/,|&|feat\./i)[0].replace(/\s*-\s*topic$/i, '').trim();
    const seenTitle = new Set([relTitle(track)]);
    const seenKey = new Set();
    const out = [];
    const add = (t, cap) => {
      if (!t || !t.title || out.length >= (cap == null ? limit : Math.min(limit, cap))) return;
      const title = String(t.title).normalize ? String(t.title).normalize('NFKC') : String(t.title);
      if (REL_JUNK.test(title)) return;
      if ((Number(t.duration) || 0) > 1200) return;   // a two-hour mix is not "related"
      const ti = relTitle(t);
      if (!ti || seenTitle.has(ti)) return;
      const key = ti + '|' + relArtist(t);
      if (seenKey.has(key) || t.id === track.id) return;
      seenKey.add(key); seenTitle.add(ti); out.push(t);
    };

    // pull every source once, then fill by quota so the panel mixes artists
    const sameP = artist ? API.itunes.search(artist, { limit: 30 }).catch(() => []) : Promise.resolve([]);
    const same = await sameP;
    const genre = track.genre || (same[0] && same[0].genre) || '';
    const [genreList, ytList] = await Promise.all([
      genre && !/^(music|음악)$/i.test(genre) ? API.itunes.search(genre, { limit: 25 }).catch(() => []) : Promise.resolve([]),
      // a queue refill has to land in a couple of seconds; the YouTube shelf is a
      // bonus next to the artist/genre rows, never a reason to wait on a timeout
      (artist ? cap(API.piped.search(`${artist} 플레이리스트 추천`, 'videos', 15), 6000, []) : Promise.resolve([])).catch(() => []),
    ]);

    same.forEach((t) => add(t, 10));                       // the artist's own songs first
    genreList.forEach((t) => add(t, 18));                  // same genre, other artists
    (ytList || []).forEach((t) => add(t, 24));
    if (out.length < Math.min(15, limit)) {
      // still short: the chart is the last shelf, but a stalled chart call must not
      // hold a queue refill hostage
      try { (await cap(API.krChart(), 6000, [])).forEach((t) => add(t, limit)); } catch {}
      if (out.length < limit) { try { (await cap(API.itunes.chart(40), 6000, [])).forEach((t) => add(t, limit)); } catch {} }
    }
    return out.slice(0, limit);
  };

  // Artist portrait: no public artist-image API is readable from the browser (Deezer
  // blocks CORS, the Worker only returns videos), so the artist's own cover art is
  // the picture. Cached per name in localStorage.
  const ART_KEY = 'velomusic.artistimg.v1';
  const readArt = () => { try { return JSON.parse(localStorage.getItem(ART_KEY) || '{}'); } catch { return {}; } };
  API.artistImage = async (name, tracks, opts) => {
    const key = String(name || '').trim();
    if (!key) return null;
    const size = (opts && opts.size) || 1000;
    const cache = readArt();
    if (cache[key]) return API.hiRes(cache[key], size);
    const norm = (s) => String(s || '').toLowerCase().replace(/[^0-9a-z가-힣]+/g, '');
    const given = Array.isArray(tracks) && tracks.length > 0;
    let list = Array.isArray(tracks) ? tracks : [];
    if (!list.length) { try { list = await API.itunes.search(key, { limit: 20 }); } catch { list = []; } }
    const own = list.filter((t) => t && t.thumbnail);
    const exact = own.find((t) => { const a = norm(t.artist), n = norm(key); return a && n && (a.includes(n) || n.includes(a)); });
    // a caller's own list never lends another artist's cover to this portrait
    const url = ((exact || (given ? null : own[0])) || {}).thumbnail || null;
    if (url) { cache[key] = url; try { localStorage.setItem(ART_KEY, JSON.stringify(cache)); } catch {} }
    return url ? API.hiRes(url, size) : null;
  };



  // ---------- Korean TOP 100 (Melon chart, through the VeloMusic proxy Worker) ----------
  const KR_KEY = 'velomusic.krchart.v2';
  const hashId = (str) => { let h = 5381; for (let i = 0; i < str.length; i++) h = ((h * 33) ^ str.charCodeAt(i)) >>> 0; return h.toString(36); };

  API.krChart = async (force) => {
    try {
      const cached = JSON.parse(localStorage.getItem(KR_KEY) || 'null');
      if (!force && cached && cached.list && cached.list.length && Date.now() - cached.at < 2 * 3600e3) {
        API.chartSource = cached.source || 'melon';
        API.chartLabelText = cached.label || null;
        return cached.list;
      }
    } catch {}

    let list = [];
    // 1) Worker → Melon (Genie / Apple KR behind it). Korean chart first, honestly labelled.
    try {
      const d = await j(API.proxyBase + '/chart/kr?limit=100', null, 25000);
      if (d && Array.isArray(d.list) && d.list.length) {
        list = d.list.map((x) => ({
          id: 'chart-' + (String(x.id || '').replace(/^[a-z-]+:/, '') || hashId(x.title + '|' + x.artist)),
          title: x.title, artist: x.artist, album: x.album || null,
          thumbnail: x.thumbnail || null, duration: 0, kind: 'MUSIC',
          match: `${x.title} ${x.artist}`.trim(), rank: x.rank,
          chartId: x.id || null,
        })).filter((t) => t.title);
        API.chartSource = d.source || 'melon';
        API.chartLabelText = d.label || null;
      }
    } catch {}
    // 2) iTunes Korean RSS straight from the browser (empty in many storefronts now)
    if (!list.length) {
      try {
        const d = await j('https://itunes.apple.com/kr/rss/topsongs/limit=100/json', null, 12000);
        const entries = (d.feed && d.feed.entry) || [];
        if (entries.length) {
          list = entries.map((e, i) => {
            const name = (e['im:name'] || {}).label || '';
            const artist = (e['im:artist'] || {}).label || '';
            const imgs = e['im:image'] || [];
            const img = imgs.length ? imgs[imgs.length - 1].label : null;
            return { id: 'chart-' + (((e.id || {}).attributes || {})['im:id'] || i), title: name, artist, album: null, thumbnail: big(img), duration: 0, kind: 'MUSIC', match: `${name} ${artist}`.trim(), rank: i + 1 };
          }).filter((t) => t.title);
          API.chartSource = 'kr';
          API.chartLabelText = 'Apple Music 한국 차트';
        }
      } catch {}
    }
    if (list.length) {
      try { localStorage.setItem(KR_KEY, JSON.stringify({ at: Date.now(), source: API.chartSource || 'melon', label: API.chartLabelText || null, list: list.slice(0, 100) })); } catch {}
    }
    return list;
  };

  API.chartLabel = () => {
    const s = API.chartSource;
    if (s === 'melon') return '멜론 실시간 차트';
    if (s === 'genie') return '지니 차트';
    if (s === 'apple-kr' || s === 'kr') return 'Apple Music 한국 차트';
    if (s === 'jp') return 'Apple Music 일본 차트';
    if (s === 'us') return 'Apple Music 미국 차트';
    return API.chartLabelText || '한국 TOP 100';
  };
  // Melon rows, kept for pages cached before the Worker existed.
  API.parseMelon = (text) => {
    const out = [];
    String(text || '').split(/\r?\n/).forEach((line) => {
      if (!/^\|\s*\|\s*\d+\s*위\s*\|/.test(line)) return;
      const parts = line.split(' | ');
      if (parts.length < 6) return;
      const rank = parseInt((parts[1] || '').replace(/[^\d]/g, ''), 10);
      const img = (parts[3] || '').match(/\((https:\/\/cdnimg[^)\s]+)\)/);
      const cell = (parts[5] || '').replace(/\s+/g, ' ').trim();
      const m = /^(.*?)\s*\[([^\]]+)\]/.exec(cell);
      const title = (m ? m[1] : cell).trim();
      const artist = (m ? m[2] : '').split(',').map((x) => x.trim()).filter(Boolean).join(', ');
      if (!title || !artist) return;
      out.push({ id: 'chart-' + hashId(title + '|' + artist), title, artist, album: null, thumbnail: img ? img[1] : null, duration: 0, kind: 'MUSIC', match: `${title} ${artist}`, rank });
    });
    return out.sort((a, b) => a.rank - b.rank);
  };

  // ================= Piped (YouTube metadata + optional audio streams) =================
  const PIPED_BASES = [
    'https://pipedapi.ducks.party',
    'https://pipedapi.kavin.rocks',
    'https://pipedapi.adminforge.de',
    'https://pipedapi.leptons.xyz',
    'https://pipedapi.orangenet.cc',
    'https://pipedapi.reallyaweso.me',
    'https://pipedapi.astartes.nl',
    'https://piped-api.lunar.icu',
  ];
  const PIPED_KEY = 'velomusic.piped.base';

  const Piped = {
    base: null,
    checkedAt: 0,
    busy: null,
    async ensure(force) {
      if (!force && Piped.base && Date.now() - Piped.checkedAt < 10 * 60e3) return Piped.base;
      if (Piped.busy) return Piped.busy;
      Piped.busy = (async () => {
        let list = PIPED_BASES.slice();
        try { const saved = localStorage.getItem(PIPED_KEY); if (saved) list = [saved].concat(list.filter((x) => x !== saved)); } catch {}
        for (const b of list) {
          try {
            const ctrl = new AbortController();
            const t = setTimeout(() => ctrl.abort(), 4500);
            const r = await fetch(b + '/search?q=music&filter=videos', { signal: ctrl.signal, referrerPolicy: 'no-referrer' });
            clearTimeout(t);
            if (!r.ok) continue;
            const d = await r.json();
            if (d && Array.isArray(d.items)) {
              Piped.base = b; Piped.checkedAt = Date.now();
              try { localStorage.setItem(PIPED_KEY, b); } catch {}
              return b;
            }
          } catch (e) { /* next instance */ }
        }
        Piped.base = null;
        throw new Error('유튜브 검색 서버에 연결하지 못했습니다');
      })().finally(() => { Piped.busy = null; });
      return Piped.busy;
    },
    async get(path, ms) {
      const base = await Piped.ensure();
      const ctrl = new AbortController();
      const t = setTimeout(() => ctrl.abort(), ms || 9000);
      try {
        const r = await fetch(base + path, { signal: ctrl.signal, referrerPolicy: 'no-referrer' });
        if (r.status >= 500) { Piped.checkedAt = 0; throw new Error('인스턴스 오류 ' + r.status); }
        if (!r.ok) throw new Error('HTTP ' + r.status);
        return await r.json();
      } finally { clearTimeout(t); }
    },
  };

  const vidOf = (u) => {
    const m = /(?:[?&]v=|youtu\.be\/|\/shorts\/)([A-Za-z0-9_-]{11})/.exec(String(u || ''));
    return m ? m[1] : (String(u || '').length === 11 ? u : '');
  };
  const cleanThumb = (u) => u ? String(u).replace(/&rs=[^&]*/, '').replace(/\?host=[^&]*&?/, '?') : null;

  function pipedTrack(x) {
    const id = vidOf(x.url) || vidOf(x.videoId) || '';
    if (!id) return null;
    return {
      id, videoId: id, title: x.title || 'YouTube', artist: x.uploaderName || x.uploader || 'YouTube',
      thumbnail: x.thumbnail || API.thumbHQ(id), duration: Number(x.duration) || 0, kind: 'VIDEO',
      album: null, match: null, views: x.views, uploaded: x.uploadedDate || null,
      channelUrl: x.uploaderUrl || '', type: x.type,
    };
  }

  API.piped = {
    ensure: Piped.ensure,
    async search(q, filter, limit) {
      // Worker first (InnerTube from Cloudflare); Piped instances as a long shot.
      try {
        const d = await j(API.proxyBase + '/yt/search?' + U.qs({ q, limit: limit || 30 }), null, 15000);
        const list = ((d && d.items) || []).map((x) => ({
          id: x.videoId || x.id, videoId: x.videoId || x.id, title: x.title, artist: x.artist,
          thumbnail: x.thumbnail, duration: x.duration || 0, kind: 'VIDEO', album: null, match: null,
          views: x.views, uploaded: x.published || null,
        }));
        if (list.length) {
          const out = list.slice(0, limit || 30);
          API.localize(out, 8).catch(() => {});
          return out;
        }
      } catch {}
      try {
        const d = await Piped.get('/search?q=' + encodeURIComponent(q) + '&filter=' + (filter || 'videos'));
        const items = (d.items || []);
        const tracks = items.map(pipedTrack).filter(Boolean);
        return tracks.slice(0, limit || 30);
      } catch (e) { return []; }
    },
    async searchRaw(q, filter) {
      try { return await Piped.get('/search?q=' + encodeURIComponent(q) + '&filter=' + (filter || 'all')); }
      catch { return null; }
    },
    async trending(region) {
      try {
        const d = await Piped.get('/trending?region=' + (region || 'KR'));
        return (Array.isArray(d) ? d : []).map(pipedTrack).filter(Boolean);
      } catch { return []; }
    },
    async channel(idOrUrl) {
      try {
        const m = /(?:channel\/)([A-Za-z0-9_-]{10,})/.exec(String(idOrUrl || ''));
        const id = m ? m[1] : String(idOrUrl || '').trim();
        const path = '/channel/' + encodeURIComponent(id);
        const d = await Piped.get(path, 12000);
        const videos = (d.relatedStreams || d.videos || []).map(pipedTrack).filter(Boolean);
        return { name: d.name || '', avatar: d.avatarUrl || null, banner: d.bannerUrl || null, description: d.description || '', videos };
      } catch { return null; }
    },
    async streams(id) {
      try {
        const d = await Piped.get('/streams/' + id, 10000);
        const audio = (d.audioStreams || []).filter((a) => a && a.url).map((a) => ({ url: a.url, mime: a.mimeType || '', bitrate: a.bitrate || 0 }));
        audio.sort((a, b) => (b.bitrate || 0) - (a.bitrate || 0));
        return { audio, video: (d.videoStreams || []), title: d.title, uploader: d.uploader, duration: d.duration };
      } catch { return null; }
    },
    async suggestions(q) {
      try {
        const d = await Piped.get('/suggestions?query=' + encodeURIComponent(q), 5000);
        return Array.isArray(d) ? d.slice(0, 8) : [];
      } catch { return []; }
    },
  };

  // ---------- song -> YouTube video matching ----------
  const matchCache = new Map();
  const BAD = /(\bmr\b|inst\.?|instrumental|노래방|반주|karaoke|cover|커버|nightcore|slowed|reverb|1\s*시간|1\s*hour|playlist|모음|full album|sped up|8d)/i;
  function scoreVideo(track, v) {
    const title = (v.title || '').toLowerCase();
    const want = (track.title || '').toLowerCase();
    const artist = (track.artist || '').toLowerCase();
    let s = 0;
    if (title.includes(want)) s += 6;
    else {
      const words = want.split(/\s+/).filter((w) => w.length > 1);
      const hit = words.filter((w) => title.includes(w)).length;
      s += words.length ? (hit / words.length) * 4 : 0;
    }
    if (artist && (title.includes(artist) || (v.artist || '').toLowerCase().includes(artist))) s += 4;
    if (v.artist && artist && v.artist.toLowerCase().includes(artist.split(' ')[0])) s += 2;
    if (track.duration && v.duration) {
      const d = Math.abs(v.duration - track.duration);
      if (d <= 3) s += 4; else if (d <= 8) s += 1; else if (d > 45) s -= 3;
    }
    if (/- topic|vevo|official audio|official video|뮤직비디오|m\/v/i.test(v.title + ' ' + v.artist)) s += 1.5;
    if (BAD.test(v.title || '')) s -= 6;
    return s;
  }

  API.matchVideo = async (track) => {
    if (!track) return null;
    const key = `${track.title}|${track.artist}|${track.duration || ''}`;
    if (matchCache.has(key)) return matchCache.get(key);
    // 1) Worker: one request, server-side scoring, art tracks preferred.
    try {
      const d = await j(API.proxyBase + '/yt/match?' + U.qs({
        title: track.title || '', artist: track.artist || '', duration: track.duration || 0,
      }), null, 12000);
      if (d && d.match) {
        const m = d.match;
        const out = { id: m.videoId || m.id, videoId: m.videoId || m.id, title: m.title, artist: m.artist, thumbnail: m.thumbnail, duration: m.duration || 0, kind: 'VIDEO', album: null, match: null };
        matchCache.set(key, out);
        return out;
      }
      if (d && d.ok) { matchCache.set(key, null); return null; }
    } catch {}
    // 2) Piped instances, then client-side scoring (legacy path).
    const queries = [`${track.title} ${track.artist}`, `${track.title} ${track.artist} official`, track.alias ? `${track.alias} ${track.artist}` : null, `${track.title}`].filter(Boolean);
    const filters = ['music_songs', 'videos'];
    let best = null, bestScore = -1;
    for (const q of queries.slice(0, 2)) {
      for (const f of filters) {
        const list = await API.piped.search(q, f, 12);
        list.forEach((v) => { const sc = scoreVideo(track, v); if (sc > bestScore) { bestScore = sc; best = v; } });
        if (best && bestScore >= 10) break;
      }
      if (best && bestScore >= 10) break;
    }
    if (best && bestScore >= 3) { matchCache.set(key, best); return best; }
    matchCache.set(key, null);
    return null;
  };

  // YouTube search used by the 유튜브 tab and the search page.
  // ---------- Korean metadata ----------
  // YouTube/InnerTube answers in English on this network. When a row has no Hangul,
  // ask the Korean iTunes storefront for the same title+artist and keep the Korean
  // name it gives back (the same pair the app matches by). Cached per video.
  const KO_KEY = 'velomusic.ko.v1';
  let koCache = (() => { try { return JSON.parse(localStorage.getItem(KO_KEY) || '{}'); } catch { return {}; } })();
  const saveKo = U.debounce(() => { try { localStorage.setItem(KO_KEY, JSON.stringify(koCache)); } catch {} }, 800);
  const hasHangul = (s) => /[가-힣]/.test(String(s || ''));
  const koNorm = (s) => String(s || '').toLowerCase()
    .replace(/\((?:[^)]*)\)|\[[^\]]*\]/g, ' ').replace(/\b(feat\.?|ft\.?)\b.*$/, ' ')
    .replace(/[^0-9a-z가-힣]+/g, '');
  // The Korean storefront row has to be the same recording. With a length on both
  // sides that is enough (the Korean release often carries a translated title); with
  // no length at all (a saved chart row) the first relevant hit for "title artist"
  // is taken, which is how a row gets its Korean name back.
  const koArtist = (s) => String(s || '').toLowerCase().replace(/\s*-\s*topic$/, '').replace(/[^0-9a-z가-힣]+/g, '');
  const artistLikely = (a, b) => { const x = koArtist(a), y = koArtist(b); return !!x && !!y && (x === y || x.includes(y) || y.includes(x)); };
  const sameSong = (pick, t, rank) => {
    const a = koNorm(pick && pick.title), b = koNorm(t && t.title);
    if (!a || !b) return false;
    const titleOk = a === b || (b.length >= 4 && a.includes(b)) || (a.length >= 4 && b.includes(a));
    const pd = Number(pick.duration) || 0, td = Number(t.duration) || 0;
    if (pd && td) {
      const gap = Math.abs(pd - td);
      if (gap > 8) return false;
      return titleOk || gap <= 3 || artistLikely(pick.artist, t.artist);
    }
    return titleOk || rank === 0;
  };
  const koId = (t) => String(t.videoId || t.id || '') + '|' + String(t.title || '');

  API.localize = async (tracks, max, opts) => {
    if (!Array.isArray(tracks) || !tracks.length) return tracks;
    const o = opts || {};
    const n = Math.min(tracks.length, max || 8);
    const todo = [];
    for (let i = 0; i < n; i++) {
      const t = tracks[i];
      if (!t || !t.title) continue;
      if (hasHangul(t.title) && hasHangul(t.artist)) continue;
      const k = koId(t);
      const hit = koCache[k];
      if (hit === false) continue;
      if (hit) { if (hit.title) t.title = hit.title; if (hit.artist) t.artist = hit.artist; continue; }
      todo.push(t);
    }
    if (!todo.length) return tracks;
    let i = 0;
    const run = async () => {
      while (i < todo.length) {
        const t = todo[i++];
        const q = [t.title, t.artist].filter(Boolean).join(' ');
        try {
          const hits = await cap(API.itunes.search(q, { limit: 5, country: 'KR', lang: 'ko_kr' }).catch(() => []), 5000, []);
          const pick = (hits || []).slice(0, 3).find((x, rank) => (hasHangul(x.title) || hasHangul(x.artist)) && sameSong(x, t, rank));
          if (pick) {
            const patch = {};
            if (hasHangul(pick.title)) patch.title = pick.title;
            if (hasHangul(pick.artist) && !hasHangul(t.artist)) patch.artist = pick.artist;
            if (!t.duration && pick.duration && t.durationMs == null) patch.duration = pick.duration;
            koCache[koId(t)] = Object.keys(patch).length ? patch : false;
            Object.assign(t, patch);
          } else koCache[koId(t)] = false;
          if (o.onResult) { try { o.onResult(t, koCache[koId(t)]); } catch {} }
        } catch { /* a dropped request is not an answer: leave it uncached and try later */ }
      }
    };
    await Promise.all(Array.from({ length: Math.min(4, todo.length) }, run));
    saveKo();
    return tracks;
  };

  API.ytSearch = async (q, filter) => API.piped.search(q, filter || 'videos', 30);

  // Is the Worker able to relay a full audio stream for this video right now?
  // YouTube gates playback by network, so ask once and remember the answer briefly.
  const streamVerdict = { at: 0, ok: false, id: null };
  API.canStreamDirect = async (videoId) => {
    if (!videoId || !API.proxyBase) return false;
    if (Date.now() - streamVerdict.at < 20 * 60e3 && (streamVerdict.ok === false || streamVerdict.id === videoId)) return streamVerdict.ok;
    try {
      const d = await j(API.proxyBase + '/yt/stream?id=' + encodeURIComponent(videoId), null, 9000);
      streamVerdict.at = Date.now();
      streamVerdict.ok = !!(d && d.ok && (d.formats || []).length);
      streamVerdict.id = videoId;
      return streamVerdict.ok;
    } catch {
      streamVerdict.at = Date.now(); streamVerdict.ok = false; streamVerdict.id = videoId;
      return false;
    }
  };

  window.API = API;
})();
