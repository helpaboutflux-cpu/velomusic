/* #/import — a playlist Cream ai Hub sent as a link (`#/import?d=v1.…&from=cream-ai-hub`).
   The payload is decoded, every song is looked up in the catalog this app already uses
   (iTunes, then YouTube), and the result is saved as an ordinary library playlist. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const MAX_NAME = 200, MAX_DESC = 600, MAX_TRACKS = 30;
  const LANES = 3;      // song lookups in flight at once
  const GAP = 120;      // ms between two starts, so the storefronts stay friendly

  const ERRORS = {
    'no-payload': ['플레이리스트 정보가 없습니다', 'Cream ai Hub의 플레이리스트에서 ‘VeloMusic으로 보내기’를 다시 눌러 주세요.'],
    version: ['읽을 수 없는 링크입니다', 'VeloMusic이 아는 규격(v1)의 링크가 아닙니다. 보낸 쪽에서 다시 보내 주세요.'],
    source: ['Cream ai Hub가 보낸 링크가 아닙니다', '보낸 곳이 cream-ai-hub인 링크만 받습니다.'],
    decode: ['링크가 손상되었습니다', '주소가 잘리지 않았는지 확인하고 다시 보내 주세요.'],
    empty: ['빈 플레이리스트입니다', '곡이 하나도 없어 담을 것이 없습니다.'],
  };

  // ---------- payload: `v1.` + URL-safe base64 (no padding) over UTF-8 JSON ----------
  const pad64 = (s) => s + '='.repeat((4 - (s.length % 4)) % 4);

  function decode(raw) {
    if (!raw) return { error: 'no-payload' };
    const text = String(raw).trim();
    if (!/^v1\./.test(text)) return { error: 'version' };
    let o = null;
    try {
      const b64 = pad64(text.slice(3).replace(/-/g, '+').replace(/_/g, '/'));
      const bin = atob(b64);
      const bytes = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
      o = JSON.parse(new TextDecoder('utf-8').decode(bytes));
    } catch (e) { return { error: 'decode' }; }
    if (!o || o.v !== 1) return { error: 'version' };
    if (o.src !== 'cream-ai-hub') return { error: 'source' };

    const name = String(o.n || '').trim().slice(0, MAX_NAME) || 'Cream 플레이리스트';
    const description = String(o.d || '').trim().slice(0, MAX_DESC);
    const cover = typeof o.c === 'string' && /^https:\/\//i.test(o.c) ? o.c : null;
    const tracks = (Array.isArray(o.t) ? o.t : [])
      .filter((r) => Array.isArray(r) && String(r[0] || '').trim())
      .slice(0, MAX_TRACKS)
      .map((r) => ({
        title: String(r[0]).trim(),
        artist: String(r[1] || '').trim(),
        sec: Math.max(0, Math.round(Number(r[2]) || 0)),
      }));
    if (!tracks.length) return { error: 'empty' };
    return { name, description, cover, tracks };
  }

  // ---------- matching one song ----------
  const norm = (s) => String(s || '').toLowerCase()
    .replace(/\((?:[^)]*)\)|\[[^\]]*\]/g, ' ')
    .replace(/\b(feat\.?|ft\.?|with)\b.*$/, ' ')
    .replace(/[^0-9a-z가-힣]+/g, '');
  const bare = (s) => String(s || '').toLowerCase()
    .replace(/\s*-\s*topic$/, '')
    .replace(/[^0-9a-z가-힣]+/g, '');
  const titleOk = (a, b) => {
    const x = norm(a), y = norm(b);
    if (!x || !y) return false;
    return x === y || (y.length >= 2 && x.includes(y)) || (x.length >= 2 && y.includes(x));
  };
  const artistOk = (a, b) => {
    const x = bare(a), y = bare(b);
    return !!x && !!y && (x === y || x.includes(y) || y.includes(x));
  };
  const near = (a, b, tol) => !!a && !!b && Math.abs(a - b) <= tol;

  // The same recording: the song is there and either the artist or the length agrees.
  // A row whose title was translated still counts when artist and length agree.
  function pickItunes(list, want) {
    let best = null, bestScore = -1;
    list.forEach((x, i) => {
      if (!x || !x.id) return;
      const title = titleOk(x.title, want.title);
      const art = artistOk(x.artist, want.artist);
      const dur = want.sec > 0 && near(x.duration, want.sec, 8);
      const ok = (title && (art || dur || !want.sec)) || (!title && art && near(x.duration, want.sec, 5));
      if (!ok) return;
      let s = 0;
      if (norm(x.title) === norm(want.title)) s += 6; else if (title) s += 3;
      if (art) s += 4;
      if (want.sec > 0 && x.duration) { const d = Math.abs(x.duration - want.sec); s += d <= 3 ? 4 : d <= 8 ? 2 : -2; }
      if (s > bestScore) { bestScore = s; best = { t: x, i }; }
    });
    return best && best.t;
  }

  function pickVideo(list, want) {
    const hasArtist = (v) => { const y = bare(want.artist); return !!y && bare(v.title + ' ' + (v.artist || '')).includes(y); };
    return list.find((v) => v && (v.videoId || v.id)
      && titleOk(v.title, want.title)
      && (hasArtist(v) || near(v.duration, want.sec, 10) || !want.sec)) || null;
  }

  async function findOne(want) {
    const q = `${want.title} ${want.artist}`.trim();
    const hunt = (async () => {
      try {
        const list = await API.itunes.search(q, { limit: 6 });
        const hit = pickItunes(list || [], want);
        if (hit) {
          return {
            id: hit.id, title: want.title, artist: want.artist || hit.artist, album: hit.album || null,
            thumbnail: hit.thumbnail || null, duration: hit.duration || want.sec,
            kind: 'MUSIC', match: hit.match || q, itunesId: hit.itunesId || null, preview: hit.preview || null,
          };
        }
      } catch (e) { /* the video shelf below is the second chance */ }
      try {
        const list = await API.piped.search(q, 'videos', 5);
        const v = pickVideo(list || [], want);
        if (v) {
          const id = v.videoId || v.id;
          return {
            id, videoId: id, title: want.title, artist: want.artist || v.artist || 'YouTube', album: null,
            thumbnail: v.thumbnail || (API.thumbHQ ? API.thumbHQ(id) : null),
            duration: Number(v.duration) || want.sec || 0, kind: 'MUSIC', match: q,
          };
        }
      } catch (e) { /* counted as a miss */ }
      return null;
    })();
    // A shelf that hangs (a dead YouTube instance, a storefront busy) must not hold the
    // whole import: one song is dropped after a few seconds and the rest keep going.
    const hit = await Promise.race([hunt, U.wait(6500).then(() => null)]);
    return hit || null;
  }

  // ---------- screens ----------
  function notice(title, sub, extra) {
    return `<div class="page">
      <div class="lib-top"><button class="icon-btn" data-act="back" aria-label="뒤로">${window.Icon('arrowLeft')}</button></div>
      <div class="empty"><div class="eicon">${window.Icon('download')}</div>
        <b>${U.esc(title)}</b><p>${U.esc(sub)}</p>
        <button class="btn ghost sm" data-act="go" data-to="#/home">홈으로</button></div>
      ${extra || ''}
    </div>`;
  }

  function coverHtml(p) {
    const src = p.cover || null;
    if (src) return `<div class="art"><img src="${U.attr(src)}" alt="" loading="lazy" onerror="__artFail(this)"></div>`;
    return `<div class="art fallback">${window.Icon('list', 34)}</div>`;
  }

  function pageHtml(p) {
    return `<div class="page">
      <div class="lib-top" style="align-items:center;justify-content:flex-start;gap:10px">
        <button class="icon-btn" data-act="back" aria-label="뒤로">${window.Icon('arrowLeft')}</button>
        <span class="eyebrow">CREAM AI HUB &rarr; VELOMUSIC</span>
      </div>
      <div class="imp-head">
        ${coverHtml(p)}
        <div class="imp-in">
          <div class="eyebrow">받은 플레이리스트</div>
          <h1 class="h1 mt8">${U.esc(p.name)}</h1>
          ${p.description ? `<div class="sub mt8">${U.esc(p.description)}</div>` : ''}
          <div class="imp-meta">
            <span class="avatar">C</span><span>Cream ai Hub</span><span aria-hidden="true">·</span><span id="imp-meta">${p.tracks.length}곡</span>
          </div>
        </div>
      </div>
      <div id="imp-prog" class="mt20">
        <div class="bar"><span class="bname">곡을 찾는 중</span><span class="btrack"><i style="width:0%"></i></span><span class="bval">0/${p.tracks.length}</span></div>
      </div>
      <div id="imp-list" class="mt12"></div>
    </div>`;
  }

  function doneHtml(id, name, total, kept, missing) {
    return `<div class="eyebrow">담기 완료</div>
      <h2 class="h2 mt8">‘${U.esc(name)}’ · ${total}곡 중 ${kept}곡</h2>
      <div class="chips mt16">
        <button class="btn" data-import-play data-id="${U.attr(id)}">${window.Icon('play', 17)}전체 재생</button>
        <button class="btn line" data-act="go" data-to="#/playlist/${U.attr(id)}">보관함에서 보기</button>
      </div>
      ${missing ? `<div class="section-note">${missing}곡은 VeloMusic 카탈로그에서 찾지 못해 건너뛰었습니다.</div>` : ''}`;
  }

  function dupHtml(id, name) {
    return `<div class="eyebrow">이미 담겨 있습니다</div>
      <h2 class="h2 mt8">‘${U.esc(name)}’은 보관함에 이미 있습니다</h2>
      <div class="section-note">같은 이름과 같은 곡 목록이라 새로 만들지 않았습니다.</div>
      <div class="chips mt16">
        <button class="btn" data-act="go" data-to="#/playlist/${U.attr(id)}">보관함에서 보기</button>
      </div>`;
  }

  function noneHtml() {
    return `<div class="eyebrow">찾지 못했습니다</div>
      <h2 class="h2 mt8">곡을 하나도 찾지 못했습니다</h2>
      <div class="section-note">VeloMusic 검색이 응답하지 않았거나 곡 이름이 달랐을 수 있습니다. 저장하지 않았습니다.</div>
      <div class="chips mt16"><button class="btn line" data-import-retry>다시 시도</button></div>`;
  }

  // ---------- view ----------
  Views.import = async function (el, params) {
    const p = decode(params && params.d);
    if (p.error) {
      const [title, sub] = ERRORS[p.error] || ERRORS.decode;
      el.innerHTML = notice(title, sub);
      return;
    }

    el.innerHTML = pageHtml(p);
    const $ = (sel) => el.querySelector(sel);
    const total = p.tracks.length;
    let busy = false;

    const alive = () => !!$('#imp-prog') && document.body.contains(el) && App.route.name === 'import';

    function wire(node, id) {
      if (!node) return;
      node.addEventListener('click', (e) => {
        if (e.target.closest('[data-import-play]')) {
          const pl = window.Store.playlistById(id);
          if (!pl || !pl.tracks.length) { U.toast('재생할 곡이 없습니다'); return; }
          Player.play(pl.tracks[0], { queue: pl.tracks, index: 0, source: 'playlist' });
          App.go('#/player');
          return;
        }
        if (e.target.closest('[data-import-retry]')) run();
      });
    }

    const hashTo = (h) => { try { history.replaceState(null, '', h); } catch (e) { /* older browsers */ } };

    // A playlist with the same name and the same songs is not made twice.
    const sameSongs = (list, found) => {
      const key = (t) => norm(t.title) + '·' + norm(t.artist);
      const a = new Set(list.map(key)), b = new Set(found.map(key));
      if (a.size !== b.size) return false;
      return found.every((t) => a.has(key(t)));
    };

    async function run() {
      if (busy) return;
      busy = true;
      const prog = $('#imp-prog'), listBox = $('#imp-list'), meta = $('#imp-meta');
      if (listBox) listBox.innerHTML = '';
      if (prog) {
        prog.innerHTML = `<div class="bar"><span class="bname">곡을 찾는 중</span><span class="btrack"><i style="width:0%"></i></span><span class="bval">0/${total}</span></div>`;
      }

      const out = new Array(total).fill(null);
      let next = 0, done = 0;

      const paint = () => {
        if (!alive()) return;
        const bar = prog && prog.querySelector('.btrack i');
        const val = prog && prog.querySelector('.bval');
        if (bar) bar.style.width = Math.round(done / total * 100) + '%';
        if (val) val.textContent = `${done}/${total}`;
        if (meta) meta.textContent = `${total}곡 · ${out.filter(Boolean).length}곡 담김`;
      };

      const lane = async () => {
        for (;;) {
          const i = next++;
          if (i >= total) return;
          const t = p.tracks[i];
          let hit = null;
          try { hit = await findOne(t); } catch (e) { hit = null; }
          out[i] = hit;
          done++;
          if (hit && alive() && listBox) listBox.insertAdjacentHTML('beforeend', UI.row(hit));
          paint();
          await U.wait(GAP);
        }
      };
      await Promise.all(Array.from({ length: Math.min(LANES, total) }, lane));

      // one song can answer twice (a remaster and the single); keep it once
      const seen = new Set();
      const found = out.filter((t) => t && t.id && !seen.has(t.id) && seen.add(t.id));
      const missed = total - found.length;

      if (!alive()) {
        // The screen left while we were working: still keep what was found.
        if (found.length) save(found, missed);
        busy = false;
        return;
      }
      paint();

      if (!found.length) {
        if (prog) { prog.innerHTML = noneHtml(); wire(prog, null); }
        if (listBox) listBox.innerHTML = '';
        busy = false;
        return;
      }

      const dup = window.Store.state.playlists.find((pl) => pl.name.trim() === p.name && sameSongs(pl.tracks, found));
      if (dup) {
        if (prog) prog.innerHTML = dupHtml(dup.id, p.name);
        hashTo('#/playlist/' + dup.id);
        busy = false;
        return;
      }

      const pl = save(found, missed);
      if (prog) { prog.innerHTML = doneHtml(pl.id, p.name, total, found.length, missed); wire(prog, pl.id); }
      if (meta) meta.textContent = `${total}곡 · ${found.length}곡 담김`;
      // A reload of this address opens the playlist instead of importing again.
      hashTo('#/playlist/' + pl.id);
      busy = false;
    }

    function save(found, missed) {
      const pl = window.Store.createPlaylist(p.name, found);
      if (p.cover) {
        window.Store.mutate((st) => {
          const x = st.playlists.find((y) => y.id === pl.id);
          if (x) x.cover = p.cover;
        });
      }
      if (missed > 0) U.toast(`${found.length}곡을 담았습니다 · ${missed}곡은 찾지 못했습니다`);
      else U.toast(`${found.length}곡을 담았습니다`);
      return pl;
    }

    await run();
  };
})();
