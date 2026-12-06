/**
 * VeloMusic proxy — one Cloudflare Worker for the VeloMusic web app.
 *
 * Why it exists: the browser cannot read Melon (CORS), YouTube's InnerTube
 * player (no CORS, IP-bound stream URLs) or most lyric sources directly, and
 * the public CORS relays those paths used are unreliable. This Worker does the
 * server-side work on the free plan (100k requests/day) and answers with CORS:
 *
 *   GET /health
 *   GET /chart/kr?limit=100          Korean chart (Melon → Genie → Apple KR), with artwork
 *   GET /yt/search?q=&limit=         InnerTube search → playable videos
 *   GET /yt/match?title=&artist=&duration=   best video for a catalogue track
 *   GET /yt/stream?id=               audio stream metadata (debug / diagnostics)
 *   GET /yt/audio?id=&itag=140       full-length audio relay, Range-aware
 *   GET /lyrics/lrclib/search?q=
 *   GET /lyrics/lrclib/get?track_name=&artist_name=&album_name=&duration=
 *   GET /lyrics/netease?q=&title=&artist=&duration=   exact-song pick, lrc + yrc + tlyric
 *   GET /lyrics/ovh?title=&artist=
 *   GET /lyrics/kugou?q=&title=&artist=&duration=     KRC (syllable timing) + LRC, decoded
 *   GET /lyrics/apple?s=&a=          Apple Music TTML through the public Better Lyrics cache
 *   GET /proxy?url=                  allow-listed CORS relay (lyrics + iTunes)
 *
 * Audio is relayed by the same invocation that resolves the googlevideo URL:
 * the stream URL is signed for the resolving IP, so the fetch has to happen
 * here, not in the browser.
 */

const VERSION = '1.3.0';

const CORS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Methods': 'GET,HEAD,POST,OPTIONS',
  'Access-Control-Allow-Headers': 'Range,Content-Type,Accept,Origin',
  'Access-Control-Expose-Headers': 'Content-Length,Content-Range,Accept-Ranges,Content-Type,X-Velo-Source',
  'Access-Control-Max-Age': '86400',
};

const UA_DESKTOP =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';
const UA_VR = 'com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12; en_US)';

const json = (data, status = 200, extra = {}) =>
  new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json; charset=utf-8', 'Cache-Control': 'no-store', ...CORS, ...extra },
  });

const bad = (message, status = 400) => json({ ok: false, error: message }, status);

function cacheGet(key, maxAgeMs) {
  try {
    const raw = localStorageLike.get(key);
    if (!raw) return null;
    const { at, data, ttl } = raw;
    if (Date.now() - at > Math.min(maxAgeMs, ttl || maxAgeMs)) return null;
    return data;
  } catch {
    return null;
  }
}
// Isolate-local cache (no KV needed for the free plan).
const localStorageLike = new Map();
function memSet(key, data, ttlMs) {
  localStorageLike.set(key, { at: Date.now(), data, ttl: ttlMs || 0 });
  if (localStorageLike.size > 300) localStorageLike.delete(localStorageLike.keys().next().value);
}

function text(node) {
  if (!node) return '';
  if (typeof node === 'string') return node;
  if (node.simpleText) return node.simpleText;
  if (Array.isArray(node.runs)) return node.runs.map((r) => r.text || '').join('');
  if (node.title) return text(node.title);
  return '';
}

function clean(s) {
  return String(s || '')
    .replace(/<[^>]*>/g, '')
    .replace(/&amp;/g, '&')
    .replace(/&#39;|&apos;/g, "'")
    .replace(/&quot;/g, '"')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&nbsp;/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function parseClock(s) {
  const m = /(\d+):(\d{2})(?::(\d{2}))?/.exec(String(s || ''));
  if (!m) return 0;
  return m[3] ? Number(m[1]) * 3600 + Number(m[2]) * 60 + Number(m[3]) : Number(m[1]) * 60 + Number(m[2]);
}

/* ------------------------------------------------------------------ chart */

function parseMelon(html) {
  const out = [];
  const seen = new Set();
  const blocks = String(html).split(/<tr[^>]*id="lst(?:50|100)"[^>]*>/).slice(1);
  for (const raw of blocks) {
    const chunk = raw.split('</tr>')[0];
    const songId = (/%22?<input[^>]*value="(\d+)"/.exec(chunk) || [])[1] || (/(\d{6,})/.exec(chunk) || [])[1];
    const rankM = /<span class="rank\s*"[^>]*>\s*(\d+)/.exec(chunk) || /<span class="rank">\s*<span[^>]*>\s*(\d+)/.exec(chunk);
    const titleM = /class="ellipsis rank01"[\s\S]*?<a[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const artistM = /class="ellipsis rank02"[\s\S]*?<a[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const albumM = /class="ellipsis rank03"[\s\S]*?<a[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const imgM = /<img[^>]*src="(https:\/\/cdnimg[^"]+)"/.exec(chunk);
    if (!titleM) continue;
    const title = clean(titleM[1]);
    const artist = clean(artistM ? artistM[1] : '');
    const rank = rankM ? Number(rankM[1]) : out.length + 1;
    if (!title || seen.has(title + '|' + artist)) continue;
    seen.add(title + '|' + artist);
    out.push({
      rank,
      songId: songId || null,
      title,
      artist,
      album: albumM ? clean(albumM[1]) : null,
      thumbnail: imgM ? imgM[1].replace(/\/melon\/resize\/\d+\/quality\/\d+\/optimize$/, '/melon/resize/500/quality/90/optimize') : null,
    });
  }
  return out.sort((a, b) => a.rank - b.rank);
}

function parseGenie(html) {
  const out = [];
  const seen = new Set();
  const blocks = String(html).split(/<tr[^>]*>/).slice(1);
  for (const raw of blocks) {
    const chunk = raw.split('</tr>')[0];
    const play = /fnPlaySong\('(\d+)','(\d+)'/.exec(chunk);
    if (!play) continue;
    const titleM = /class="title ellipsis"[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const artistM = /class="artist ellipsis"[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const albumM = /class="albumtitle ellipsis"[^>]*>([\s\S]*?)<\/a>/.exec(chunk);
    const imgM = /<img[^>]*src="(\/\/image\.genie[^"]+)"/.exec(chunk);
    const title = clean(titleM ? titleM[1] : '');
    const artist = clean(artistM ? artistM[1] : '');
    if (!title || seen.has(title + '|' + artist)) continue;
    seen.add(title + '|' + artist);
    out.push({
      rank: Number(play[2]) || out.length + 1,
      songId: play[1],
      title,
      artist,
      album: albumM ? clean(albumM[1]) : null,
      thumbnail: imgM ? 'https:' + imgM[1] : null,
    });
  }
  return out.sort((a, b) => a.rank - b.rank);
}

function appleEntries(feed) {
  const list = (feed && feed.entry) || [];
  return list.map((e, i) => {
    const imgs = e['im:image'] || [];
    const img = imgs.length ? imgs[imgs.length - 1].label : null;
    return {
      rank: i + 1,
      songId: null,
      title: clean((e['im:name'] || {}).label || ''),
      artist: clean((e['im:artist'] || {}).label || ''),
      album: clean(((e['im:collection'] || {})['im:name'] || {}).label || '') || null,
      thumbnail: img ? img.replace(/\/\d+x\d+(bb)?\.(jpg|png)/, '/500x500bb.$2') : null,
    };
  }).filter((x) => x.title);
}

async function chartKR(url) {
  const limit = Math.min(Number(url.searchParams.get('limit')) || 100, 100);
  const cached = cacheGet('chart:kr', 20 * 60e3);
  if (cached) return json({ ok: true, cached: true, ...cached });

  let source = null;
  let label = null;
  let list = [];

  // 1) Melon realtime chart — the chart Korean listeners actually see.
  try {
    const r = await fetch('https://www.melon.com/chart/index.htm', {
      headers: {
        'User-Agent': UA_DESKTOP,
        'Accept': 'text/html,application/xhtml+xml',
        'Accept-Language': 'ko-KR,ko;q=0.9,en;q=0.6',
        'Referer': 'https://www.melon.com/chart/index.htm',
      },
    });
    if (r.ok) list = parseMelon(await r.text());
    if (list.length) {
      source = 'melon';
      label = '멜론 실시간 차트';
    }
  } catch {}

  // 2) Genie top 200 when Melon answers with a block page.
  if (!list.length) {
    try {
      const r = await fetch('https://www.genie.co.kr/chart/top200', {
        headers: { 'User-Agent': UA_DESKTOP, 'Accept-Language': 'ko-KR,ko;q=0.9', 'Referer': 'https://www.genie.co.kr/chart/top200' },
      });
      if (r.ok) list = parseGenie(await r.text());
      if (list.length) {
        source = 'genie';
        label = '지니 차트';
      }
    } catch {}
  }

  // 3) Apple Music Korea — honestly labelled, and only if it actually has entries.
  if (!list.length) {
    try {
      const r = await fetch('https://itunes.apple.com/kr/rss/topsongs/limit=100/json', {
        headers: { 'User-Agent': UA_DESKTOP },
      });
      if (r.ok) list = appleEntries(await r.json());
      if (list.length) {
        source = 'apple-kr';
        label = 'Apple Music 한국 차트';
      }
    } catch {}
  }

  if (!list.length) return bad('한국 차트를 가져오지 못했습니다', 502);

  const payload = {
    source,
    label,
    updated: new Date().toISOString(),
    list: list.slice(0, limit).map((x) => ({
      rank: x.rank,
      id: `${source}:${x.songId || x.title + '|' + x.artist}`,
      title: x.title,
      artist: x.artist,
      album: x.album,
      thumbnail: x.thumbnail,
    })),
  };
  memSet('chart:kr', payload);
  return json({ ok: true, ...payload });
}

/* ------------------------------------------------------- InnerTube (YouTube) */

const CLIENTS = {
  vr: {
    client: {
      clientName: 'ANDROID_VR',
      clientVersion: '1.60.19',
      deviceMake: 'Oculus',
      deviceModel: 'Quest 3',
      androidSdkVersion: 32,
      osName: 'Android',
      osVersion: '12',
      hl: 'ko',
      gl: 'KR',
    },
    ua: UA_VR,
  },
  ios: {
    client: {
      clientName: 'IOS',
      clientVersion: '19.45.4',
      deviceMake: 'Apple',
      deviceModel: 'iPhone16,2',
      osName: 'iPhone',
      osVersion: '18.1.0.22B83',
      hl: 'ko',
      gl: 'KR',
    },
    ua: 'com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)',
  },
  android: {
    client: {
      clientName: 'ANDROID',
      clientVersion: '19.44.38',
      androidSdkVersion: 30,
      osName: 'Android',
      osVersion: '11',
      hl: 'ko',
      gl: 'KR',
    },
    ua: 'com.google.android.youtube/19.44.38 (Linux; U; Android 11) gzip',
  },
  tv: {
    client: {
      clientName: 'TVHTML5_SIMPLY_EMBEDDED_PLAYER',
      clientVersion: '2.0',
      hl: 'ko',
      gl: 'KR',
    },
    ua: 'Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version',
    extra: { thirdParty: { embedUrl: 'https://www.youtube.com/' } },
  },
  webe: {
    client: { clientName: 'WEB_EMBEDDED_PLAYER', clientVersion: '1.20250101.00.00', hl: 'ko', gl: 'KR' },
    ua: UA_DESKTOP,
    extra: { thirdParty: { embedUrl: 'https://www.youtube.com/' } },
  },
  web: {
    client: { clientName: 'WEB', clientVersion: '2.20250101.00.00', hl: 'ko', gl: 'KR' },
    ua: UA_DESKTOP,
  },
  web_remix: {
    client: { clientName: 'WEB_REMIX', clientVersion: '1.20250101.01.00', hl: 'ko', gl: 'KR' },
    ua: UA_DESKTOP,
  },
  mweb: {
    client: { clientName: 'MWEB', clientVersion: '2.20250101.00.00', hl: 'ko', gl: 'KR' },
    ua: 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1',
  },
  tvfull: {
    client: { clientName: 'TVHTML5', clientVersion: '7.20250101.10.00', hl: 'ko', gl: 'KR' },
    ua: 'Mozilla/5.0 (ChromiumStylePlatform) Cobalt/25.lts.30.1033623-gold (unlike Gecko) v8/8.8.278.8-jit gles Starboard/17',
    extra: { thirdParty: { embedUrl: 'https://www.youtube.com/' } },
  },
};

async function innerTube(endpoint, payload, clientName) {
  const c = CLIENTS[clientName || 'vr'] || CLIENTS.vr;
  const body = {
    context: { client: c.client },
    ...(c.extra || {}),
    ...payload,
  };
  const r = await fetch(`https://www.youtube.com/youtubei/v1/${endpoint}?prettyPrint=false`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'User-Agent': c.ua,
      'X-Goog-Api-Format-Version': '2',
      'Origin': 'https://www.youtube.com',
    },
    body: JSON.stringify(body),
  });
  if (!r.ok) throw new Error(`InnerTube ${endpoint} HTTP ${r.status}`);
  return r.json();
}

function collectVideos(node, out = []) {
  if (!node || typeof node !== 'object') return out;
  if (Array.isArray(node)) {
    for (const v of node) collectVideos(v, out);
    return out;
  }
  const keys = ['videoRenderer', 'compactVideoRenderer', 'playlistVideoRenderer', 'gridVideoRenderer', 'reelItemRenderer'];
  for (const k of keys) {
    const v = node[k];
    if (v && (v.videoId || (v.navigationEndpoint || {}).watchEndpoint)) out.push(v);
  }
  for (const k in node) {
    if (keys.includes(k)) continue;
    collectVideos(node[k], out);
  }
  return out;
}

function videoShape(v) {
  const id = v.videoId || ((v.navigationEndpoint || {}).watchEndpoint || {}).videoId;
  if (!id) return null;
  const title = clean(text(v.title)) || clean(v.headline ? text(v.headline) : '');
  const byline =
    clean(text(v.longBylineText)) ||
    clean(text(v.shortBylineText)) ||
    clean(text(v.ownerText)) ||
    clean(text(v.channelName)) ||
    'YouTube';
  const thumbs = ((v.thumbnail || {}).thumbnails || []).map((t) => t.url);
  const thumb = thumbs.length ? thumbs[thumbs.length - 1] : `https://i.ytimg.com/vi/${id}/hqdefault.jpg`;
  return {
    id,
    videoId: id,
    title: title || 'YouTube',
    artist: byline,
    thumbnail: thumb.replace(/^http:/, 'https:'),
    duration: parseClock(text(v.lengthText)),
    views: clean(text(v.viewCountText)),
    published: clean(text(v.publishedTimeText)),
  };
}

async function ytSearch(url) {
  const q = (url.searchParams.get('q') || '').trim();
  if (!q) return bad('q가 필요합니다');
  const limit = Math.min(Number(url.searchParams.get('limit')) || 30, 50);
  const fresh = url.searchParams.get('fresh') === '1';
  try {
    const items = await searchVideos(q, limit, { fresh });
    return json({ ok: true, items, count: items.length });
  } catch (e) {
    // An empty answer is not an answer: the client is told, so it can ask again
    // instead of drawing "no results" over a source that was briefly down.
    return json({ ok: false, items: [], error: String((e && e.message) || e) }, 200);
  }
}

const BAD =
  /(\bmr\b|inst\.?|instrumental|노래방|반주|karaoke|cover|커버|nightcore|slowed|reverb|1\s*시간|1\s*hour|playlist|모음|full album|sped up|8d)/i;

function scoreVideo(wantTitle, wantArtist, wantDuration, v) {
  const title = (v.title || '').toLowerCase();
  const want = (wantTitle || '').toLowerCase();
  const artist = (wantArtist || '').toLowerCase();
  let s = 0;
  if (want && title.includes(want)) s += 6;
  else {
    const words = want.split(/\s+/).filter((w) => w.length > 1);
    const hit = words.filter((w) => title.includes(w)).length;
    s += words.length ? (hit / words.length) * 4 : 0;
  }
  if (artist && (title.includes(artist) || (v.artist || '').toLowerCase().includes(artist))) s += 4;
  if (artist && (v.artist || '').toLowerCase().includes(artist.split(' ')[0])) s += 2;
  if (wantDuration && v.duration) {
    const d = Math.abs(v.duration - wantDuration);
    if (d <= 3) s += 4;
    else if (d <= 8) s += 1;
    else if (d > 45) s -= 3;
  }
  if (/- topic$/i.test((v.artist || '').trim())) s += 2.5; // art track: audio only, no ad break in the embed
  if (/- topic|vevo|official audio|official video|뮤직비디오|m\/v/i.test(v.title + ' ' + v.artist)) s += 1.5;
  if (BAD.test(v.title || '')) s -= 6;
  return s;
}

const SEARCH_CLIENTS = ['vr', 'web', 'android', 'mweb'];

/**
 * One search, asked through the clients in turn. YouTube answers an empty shelf to one
 * client while another client has the whole catalogue, which is why a song was
 * intermittently "not found" until a reload. Only a non-empty answer is cached.
 */
async function searchVideos(q, limit, opts) {
  const key = 'search:' + q.toLowerCase() + ':' + limit;
  if (!(opts && opts.fresh)) {
    const cached = cacheGet(key, 15 * 60e3);
    if (cached) return cached;
  }
  let items = [];
  let lastError = null;
  for (const client of SEARCH_CLIENTS.slice(0, 3)) {
    let data;
    try {
      data = await innerTube('search', { query: q }, client);
    } catch (e) {
      lastError = e;
      continue;
    }
    const seen = new Set();
    items = collectVideos(data)
      .map(videoShape)
      .filter((v) => v && v.id && !seen.has(v.id) && seen.add(v.id))
      .slice(0, limit);
    if (items.length) break;
  }
  if (!items.length) {
    if (lastError) throw lastError;
    return items;
  }
  memSet(key, items);
  return items;
}

function stripTitle(s) {
  return String(s || '')
    .replace(/\(.*?(feat|with|ft)\..*?\)/gi, '')
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\([^)]*(official|audio|video|mv|m\/v|lyrics|가사|inst)[^)]*\)/gi, '')
    .replace(/\s+/g, ' ')
    .trim();
}

async function ytMatch(url) {
  const title = stripTitle(url.searchParams.get('title') || '');
  const artist = (url.searchParams.get('artist') || '').split(/,|&|feat\./i)[0].trim();
  const duration = Number(url.searchParams.get('duration')) || 0;
  const fresh = url.searchParams.get('fresh') === '1';
  if (!title && !artist) return bad('title 또는 artist가 필요합니다');
  const key = `match:${title}|${artist}|${duration}`;
  if (!fresh) {
    const cached = cacheGet(key, 6 * 3600e3);
    if (cached) return json({ ok: true, cached: true, ...cached });
  }

  const queries = [
    `${title} ${artist}`.trim(),
    `${title} ${artist} official`.trim(),
    `${title} ${artist} topic`.trim(),
    title,
  ].filter(Boolean);
  let best = null;
  let bestScore = -1;
  // Two passes: the second asks again (fresh, another client order) when the first
  // pass found nothing worth playing. A song is not "missing" because one shelf was.
  for (let pass = 0; pass < 2 && bestScore < 10; pass++) {
    for (const q of queries) {
      let list = [];
      try {
        list = await searchVideos(q, 24, { fresh: pass > 0 });
      } catch {
        continue;
      }
      for (const v of list) {
        const sc = scoreVideo(title, artist, duration, v);
        if (sc > bestScore) {
          bestScore = sc;
          best = v;
        }
      }
      if (best && bestScore >= 10) break;
    }
  }
  if (!best || bestScore < 3) {
    // A miss is remembered briefly, not for six hours: a broken client is not a
    // song that does not exist.
    const out = { match: null, score: bestScore };
    memSet(key, out, 10 * 60e3);
    return json({ ok: true, ...out }, 200);
  }
  const out = { match: best, score: Math.round(bestScore * 10) / 10 };
  memSet(key, out);
  return json({ ok: true, ...out });
}

/* ---------------------------------------------------------------- streams */

const audioCache = new Map();

async function playerData(id, force, clientName) {
  const key = id + ':' + (clientName || 'vr');
  const hit = audioCache.get(key);
  if (!force && hit && Date.now() - hit.at < 20 * 60e3) return hit.data;
  const data = await innerTube(
    'player',
    {
      videoId: id,
      contentCheckOk: true,
      racyCheckOk: true,
    },
    clientName,
  );
  const status = (data.playabilityStatus || {}).status;
  const out = {
    status,
    reason: (data.playabilityStatus || {}).reason || '',
    title: ((data.videoDetails || {}).title) || '',
    author: ((data.videoDetails || {}).author) || '',
    duration: Number((data.videoDetails || {}).lengthSeconds) || 0,
    formats: ((data.streamingData || {}).adaptiveFormats || [])
      .filter((f) => /^audio\//.test(f.mimeType || '') && f.url)
      .map((f) => ({
        itag: f.itag,
        mime: f.mimeType,
        bitrate: f.bitrate || 0,
        contentLength: Number(f.contentLength) || 0,
        quality: f.audioQuality || '',
        url: f.url,
      })),
  };
  audioCache.set(key, { at: Date.now(), data: out });
  if (audioCache.size > 120) audioCache.delete(audioCache.keys().next().value);
  return out;
}

function pickFormat(formats, itag) {
  if (!formats.length) return null;
  if (itag) {
    const exact = formats.find((f) => String(f.itag) === String(itag));
    if (exact) return exact;
  }
  // Prefer AAC 128k (140) so every browser can decode it, then opus, then the rest.
  return (
    formats.find((f) => f.itag === 140) ||
    formats.find((f) => f.itag === 251) ||
    formats.slice().sort((a, b) => b.bitrate - a.bitrate)[0]
  );
}

async function ytAudio(request, url) {
  const id = url.searchParams.get('id') || '';
  if (!/^[A-Za-z0-9_-]{11}$/.test(id)) return bad('id가 올바르지 않습니다');
  const itag = url.searchParams.get('itag') || '';
  const range = request.headers.get('Range') || '';

  for (let attempt = 0; attempt < 2; attempt++) {
    let info;
    try {
      info = await playerData(id, attempt > 0);
    } catch (e) {
      return bad('player 요청 실패: ' + e.message, 502);
    }
    if (info.status !== 'OK') return json({ ok: false, error: info.reason || info.status || '재생할 수 없음' }, 403);
    const fmt = pickFormat(info.formats, itag);
    if (!fmt) return bad('오디오 스트림이 없습니다', 404);

    const headers = new Headers({ 'User-Agent': UA_VR, 'Accept': '*/*', 'Origin': 'https://www.youtube.com' });
    if (range) headers.set('Range', range);
    let r;
    try {
      r = await fetch(fmt.url, { headers });
    } catch (e) {
      if (attempt === 0) continue;
      return bad('스트림 연결 실패: ' + e.message, 502);
    }
    if (r.status === 403 || r.status === 410 || r.status === 401) {
      audioCache.delete(id);
      if (attempt === 0) continue;
      return bad('YouTube가 스트림을 거절했습니다(' + r.status + ')', 502);
    }
    if (!r.ok && r.status !== 206) {
      return bad('스트림 응답 ' + r.status, 502);
    }
    const out = new Headers(CORS);
    out.set('Content-Type', fmt.mime.split(';')[0] || 'audio/mp4');
    out.set('Accept-Ranges', 'bytes');
    out.set('Cache-Control', 'private, max-age=3600');
    out.set('X-Velo-Source', `youtube-${fmt.itag}`);
    for (const h of ['content-length', 'content-range', 'etag', 'last-modified']) {
      const v = r.headers.get(h);
      if (v) out.set(h, v);
    }
    if (!range) out.set('Content-Length', String(r.headers.get('content-length') || fmt.contentLength || ''));
    const status = r.status === 206 ? 206 : 200;
    if (request.method === 'HEAD') return new Response(null, { status, headers: out });
    return new Response(r.body, { status, headers: out });
  }
  return bad('스트림을 열지 못했습니다', 502);
}

async function ytStreamMeta(url) {
  const id = url.searchParams.get('id') || '';
  if (!/^[A-Za-z0-9_-]{11}$/.test(id)) return bad('id가 올바르지 않습니다');
  const client = url.searchParams.get('client') || 'vr';
  let info;
  try {
    info = await playerData(id, false, client);
  } catch (e) {
    return bad('player 요청 실패: ' + e.message, 502);
  }
  return json({
    ok: info.status === 'OK',
    status: info.status,
    reason: info.reason,
    title: info.title,
    author: info.author,
    duration: info.duration,
    formats: info.formats.map((f) => ({ itag: f.itag, mime: f.mime, bitrate: f.bitrate, contentLength: f.contentLength })),
    audio: `/yt/audio?id=${id}`,
  });
}

async function ytRelated(url) {
  const title = url.searchParams.get('title') || '';
  const artist = url.searchParams.get('artist') || '';
  const q = (title + ' ' + artist).trim() || url.searchParams.get('q') || '';
  if (!q) return bad('q가 필요합니다');
  const list = await searchVideos(q, 12);
  return json({ ok: true, items: list.slice(0, 10) });
}

/* ----------------------------------------------------------------- lyrics */

const LYRIC_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

/* One song name, compared the way the app compares it: letters and digits only. */
function normSong(s) {
  return String(s || '')
    .normalize('NFKC')
    .toLowerCase()
    .replace(/[^0-9a-z가-힣]+/g, '');
}

const SONG_JUNK = /(inst\.?|instrumental|karaoke|노래방|반주|remix|sped up|slowed|nightcore|reverb|cover|커버|live\b|라이브|伴奏|翻自|piano|피아노)/i;

/**
 * The record that is actually playing, out of a search answer. A same-named cover,
 * remix, live take or instrumental is not it, and its timing belongs to another
 * recording — which is exactly what put the words out of step on the web.
 */
function pickSong(songs, title, wantSec, artist) {
  const want = normSong(title);
  const who = normSong(artist);
  const rows = [];
  (songs || []).forEach((s, i) => {
    const got = normSong(s.name || s.songname || s.title);
    let m = 0;
    if (!want || !got) m = 4;
    else if (got === want) m = 10;
    else if (got.startsWith(want) || want.startsWith(got)) m = 7;
    else if (got.includes(want) || want.includes(got)) m = 5;
    if (m <= 0) return;
    const name = s.name || s.songname || s.title || '';
    if (SONG_JUNK.test(name)) m -= 5;
    // The artist is what tells the song from a same-named cover. NetEase's search
    // answers "Magnetic" by an unknown singer before ILLIT's own release; without
    // this the panel showed another recording's words.
    const by = (s.artists || s.ar || []).map((a) => a && a.name).filter(Boolean).join(', ') || s.singername || s.singer || s.artist || '';
    const gotWho = normSong(by);
    if (who && gotWho) {
      if (gotWho === who) m += 10;
      else if (gotWho.includes(who) || who.includes(gotWho)) m += 6;
      else m -= 4;
    }
    const d = Number(s.duration) || 0;                 // milliseconds here
    const drift = wantSec > 0 && d > 0 ? Math.abs(d / 1000 - wantSec) : 0;
    if (wantSec > 0 && d > 0 && drift > 35) m -= 7;
    rows.push({ s, i, m, drift });
  });
  rows.sort((a, b) => b.m - a.m || a.drift - b.drift || a.i - b.i);
  if (rows.length) return rows[0].s;
  // A free-text search with no title of its own may still answer the right song.
  return want ? null : ((songs || [])[0] || null);
}

async function lyricFetch(url, headers, ms) {
  const r = await fetch(url, {
    headers: { 'User-Agent': LYRIC_UA, Accept: 'application/json', ...(headers || {}) },
    signal: AbortSignal.timeout(ms || 8000),
  });
  if (!r.ok) return { status: r.status, data: null };
  const data = await r.json().catch(() => null);
  return { status: r.status, data };
}

const KRC_KEY = [0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47, 0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69];

function base64Bytes(text) {
  const bin = atob(String(text || ''));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

/**
 * KuGou's `krc` file: the four ASCII letters `krc1`, then a zlib stream XOR-ed with a
 * fixed 16-byte key. The bytes have to be handled here — the browser cannot read the
 * lyric host at all (its CORS header names only `acsing.kugou.com`).
 */
async function decodeKrc(bytes) {
  if (!bytes || bytes.length < 12) return null;
  if (String.fromCharCode(bytes[0], bytes[1], bytes[2], bytes[3]) !== 'krc1') return null;
  const body = new Uint8Array(bytes.length - 4);
  for (let i = 4; i < bytes.length; i++) body[i - 4] = bytes[i] ^ KRC_KEY[(i - 4) % KRC_KEY.length];
  try {
    const stream = new Blob([body]).stream().pipeThrough(new DecompressionStream('deflate'));
    return await new Response(stream).text();
  } catch {
    return null;
  }
}

function countKrcWords(text) {
  let n = 0;
  for (const line of String(text || '').split('\n')) {
    if (!/^\[\d+,\d+]/.test(line)) continue;
    if ((line.match(/<\d+,\d+,\d+>/g) || []).length >= 2) n++;
  }
  return n;
}

const LYR = {
  async lrclibSearch(q, limit) {
    const r = await fetch('https://lrclib.net/api/search?' + new URLSearchParams({ q, limit: String(limit || 8) }), {
      headers: { 'User-Agent': 'VeloMusic/1.3 (https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/)' },
    });
    if (!r.ok) return null;
    return r.json();
  },
  async lrclibGet(p) {
    const qs = new URLSearchParams();
    for (const [k, v] of Object.entries(p)) if (v) qs.set(k, v);
    const r = await fetch('https://lrclib.net/api/get?' + qs, {
      headers: { 'User-Agent': 'VeloMusic/1.3 (https://helpaboutflux-cpu.github.io/cream-ai-hub-android/velomusic-web/)' },
    });
    if (!r.ok) return null;
    return r.json();
  },

  /**
   * NetEase: the search answer is filtered to the recording that is playing (title and
   * length), then the lyric endpoint is read with `yv=-1` so it carries the `yrc` block
   * of real word timestamps when the song has one. The old route took `songs[0]`, which
   * for "IU 좋은 날" was the Japanese version — words in the wrong language on top of
   * the wrong timing.
   */
  async netease(params) {
    const title = params.title || '';
    const artist = params.artist || '';
    const q = params.q || [title, artist].filter(Boolean).join(' ') || title;
    if (!q) return null;
    const queries = [...new Set([q, [title, artist].filter(Boolean).join(' '), title].filter(Boolean))].slice(0, 2);
    let song = null;
    const pooled = [];
    const seen = new Set();
    for (const query of queries) {
      const search = await lyricFetch(
        'https://music.163.com/api/search/get?' + new URLSearchParams({ s: query, type: '1', limit: '12', offset: '0', e_r: 'true' }),
        { Referer: 'https://music.163.com/' }
      );
      for (const s of (search.data && search.data.result && search.data.result.songs) || []) {
        if (!s || !s.id || seen.has(s.id)) continue;
        seen.add(s.id);
        pooled.push(s);
      }
    }
    song = pickSong(pooled, title, Number(params.duration) || 0, artist);
    if (!song) return null;
    const lyr = await lyricFetch(
      `https://music.163.com/api/song/lyric?os=pc&id=${song.id}&lv=-1&kv=-1&tv=-1&yv=-1`,
      { Referer: 'https://music.163.com/' }
    );
    const ld = lyr.data || {};
    const artists = (song.artists || song.ar || []).map((a) => a && a.name).filter(Boolean);
    const out = {
      id: song.id,
      name: song.name || '',
      artist: (artists.length ? artists : [(song.artist || '')]).filter(Boolean).join(', '),
      duration: Number(song.duration) || Number(song.dt) || 0,
      lrc: (ld.lrc && ld.lrc.lyric) || '',
      yrc: (ld.yrc && ld.yrc.lyric) || '',
      tlyric: (ld.tlyric && ld.tlyric.lyric) || '',
      klyric: (ld.klyric && ld.klyric.lyric) || '',
    };
    if (!out.lrc && !out.yrc && !out.klyric) return null;
    return out;
  },

  /**
   * KuGou: search → lyric candidates (`krcs`) → download. The KRC file carries a
   * timestamp per syllable, which is the word-level lyrics the Android app shows. The
   * LRC file of the same candidate is kept as the line-level fallback.
   */
  async kugou(params) {
    const title = params.title || '';
    const artist = params.artist || '';
    const wantSec = Number(params.duration) || 0;
    const queries = [];
    const add = (v) => { const s = String(v || '').trim(); if (s && !queries.includes(s)) queries.push(s); };
    add(params.q);
    add([title, artist].filter(Boolean).join(' '));
    add(title);
    let lineOnly = null;
    for (const query of queries.slice(0, 2)) {
      const search = await lyricFetch(
        'https://mobileservice.kugou.com/api/v3/search/song?' + new URLSearchParams({ format: 'json', keyword: query, page: '1', pagesize: '8' }),
        { Referer: 'https://www.kugou.com/' }
      );
      const info = (search.data && search.data.data && search.data.data.info) || [];
      for (const song of info.slice(0, 4)) {
        if (!song || !song.hash || String(song.hash).length < 8) continue;
        const dur = Number(song.duration) || 0;
        if (wantSec > 0 && dur > 0 && Math.abs(dur - wantSec) > 45) continue;
        const cands = await lyricFetch(
          'https://krcs.kugou.com/search?' + new URLSearchParams({
            ver: '1', man: 'yes', client: 'mobi', keyword: query,
            duration: String(wantSec > 0 ? wantSec : dur), hash: song.hash,
          })
        );
        const list = (cands.data && cands.data.candidates) || [];
        const hit = pickSong(list.map((c) => ({ ...c, name: c.song, duration: c.duration })), title || song.songname, wantSec, artist || song.singername);
        if (!hit || !hit.id || !hit.accesskey) continue;
        const official = Number(hit.krctype) >= 1 && Number(hit.krctype) <= 2;
        const dl = (fmt) => lyricFetch(
          'https://lyrics.kugou.com/download?' + new URLSearchParams({
            ver: '1', client: 'pc', id: String(hit.id), accesskey: hit.accesskey, fmt, charset: 'utf8',
          })
        );
        const krcDl = await dl('krc');
        const content = krcDl.data && krcDl.data.content ? base64Bytes(krcDl.data.content) : null;
        const krcText = await decodeKrc(content);
        const meta = {
          song: hit.song || song.songname || '',
          artist: hit.singer || song.singername || '',
          duration: Number(hit.duration) || dur * 1000,
          official,
        };
        if (krcText && countKrcWords(krcText) >= 2) {
          return { ...meta, format: 'krc', krc: krcText };
        }
        if (!lineOnly) {
          const lrcDl = await dl('lrc');
          const raw = lrcDl.data && lrcDl.data.content ? atob(lrcDl.data.content) : '';
          const text = raw ? new TextDecoder('utf-8').decode(Uint8Array.from(raw, (ch) => ch.charCodeAt(0))) : '';
          if (text && /\[\d+:\d+/.test(text)) lineOnly = { ...meta, format: 'lrc', lrc: text };
        }
      }
    }
    return lineOnly;
  },

  /** Apple Music's syllable-level TTML, when the public service has the song cached. */
  async apple(s, a) {
    if (!s || !a) return { needsKey: false, ttml: '' };
    for (const path of ['/getLyrics', '/ttml/getLyrics']) {
      const r = await fetch(`https://lyrics-api.boidu.dev${path}?` + new URLSearchParams({ s, a }), {
        headers: { 'User-Agent': LYRIC_UA, Accept: 'application/json' },
        signal: AbortSignal.timeout(7000),
      });
      if (r.status === 401) return { needsKey: true, ttml: '' };
      if (!r.ok) continue;
      const d = await r.json().catch(() => null);
      const ttml = (d && (d.ttml || (typeof d.lyrics === 'string' && d.lyrics.includes('<p') ? d.lyrics : ''))) || '';
      if (ttml) return { needsKey: false, ttml };
    }
    return { needsKey: false, ttml: '' };
  },

  async ovh(title, artist) {
    const r = await fetch(`https://api.lyrics.ovh/v1/${encodeURIComponent(artist)}/${encodeURIComponent(title)}`);
    if (!r.ok) return null;
    const d = await r.json();
    return d && d.lyrics ? d.lyrics : null;
  },
};

const LYRIC_CACHE_MS = 6 * 3600e3;

async function lyrics(path, url) {
  const p = url.searchParams;
  if (path === 'lrclib/search') return json({ ok: true, list: (await LYR.lrclibSearch(p.get('q') || '', Number(p.get('limit')) || 8)) || [] });
  if (path === 'lrclib/get') {
    const d = await LYR.lrclibGet({
      track_name: p.get('track_name'),
      artist_name: p.get('artist_name'),
      album_name: p.get('album_name'),
      duration: p.get('duration'),
    });
    return json({ ok: !!d, data: d || null });
  }
  const params = {
    q: p.get('q') || '',
    title: p.get('title') || '',
    artist: p.get('artist') || '',
    duration: p.get('duration') || '',
  };
  // Every lyric answer is cached by the request it came from: the panel asks again on a
  // retry, and the same question is not sent upstream twice within six hours.
  const key = path + '|' + JSON.stringify(params);
  const hit = cacheGet('lyrics:' + key, LYRIC_CACHE_MS);
  if (hit && !p.get('fresh')) return json({ ok: true, cached: true, data: hit });
  let data = null;
  if (path === 'netease') data = await LYR.netease(params);
  else if (path === 'kugou') data = await LYR.kugou(params);
  else if (path === 'apple') data = await LYR.apple(p.get('s') || params.title, p.get('a') || params.artist);
  else if (path === 'ovh') data = await LYR.ovh(params.title, params.artist);
  else return bad('알 수 없는 가사 경로', 404);
  if (data) memSet('lyrics:' + key, data);
  return json({ ok: true, data: data || null });
}

/* ----------------------------------------------------------------- proxy */

const ALLOW = [
  'lrclib.net',
  'music.163.com',
  'mobileservice.kugou.com',
  'krcs.kugou.com',
  'lyrics.kugou.com',
  'api.lyrics.ovh',
  'lyrics-api.boidu.dev',
  'itunes.apple.com',
  'suggestqueries.google.com',
  'www.youtube.com',
];

async function relay(url) {
  const target = url.searchParams.get('url');
  if (!target) return bad('url이 필요합니다');
  let u;
  try {
    u = new URL(target);
  } catch {
    return bad('url 형식이 올바르지 않습니다');
  }
  if (!ALLOW.includes(u.hostname)) return bad('허용되지 않은 호스트: ' + u.hostname, 403);
  const r = await fetch(u.toString(), { headers: { 'User-Agent': UA_DESKTOP, 'Accept': '*/*' } });
  const out = new Headers(CORS);
  out.set('Content-Type', r.headers.get('content-type') || 'application/octet-stream');
  out.set('Cache-Control', 'public, max-age=600');
  const body = await r.arrayBuffer();
  return new Response(body, { status: r.status, headers: out });
}

/* --------------------------------------------------------------- router */

export default {
  async fetch(request) {
    const url = new URL(request.url);
    const path = url.pathname.replace(/\/+$/, '') || '/';
    if (request.method === 'OPTIONS') return new Response(null, { status: 204, headers: CORS });

    try {
      if (path === '/' || path === '/health') {
        return json({ ok: true, service: 'velomusic-proxy', version: VERSION, time: new Date().toISOString() });
      }
      if (path === '/chart/kr') return await chartKR(url);
      if (path === '/yt/search') return await ytSearch(url);
      if (path === '/yt/match') return await ytMatch(url);
      if (path === '/yt/related') return await ytRelated(url);
      if (path === '/yt/stream') return await ytStreamMeta(url);
      if (path === '/yt/audio') return await ytAudio(request, url);
      if (path.startsWith('/lyrics/')) return await lyrics(path.slice('/lyrics/'.length), url);
      if (path === '/proxy') return await relay(url);
      return bad('not found', 404);
    } catch (e) {
      return json({ ok: false, error: String((e && e.message) || e) }, 502);
    }
  },
};
