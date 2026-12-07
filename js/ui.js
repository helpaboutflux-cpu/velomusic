/* Shared building blocks: artwork, rows, cards, playlist tiles, context sheets. */
(function () {
  const U = window.U;
  const UI = { tracks: new Map(), _n: 0 };

  UI.reg = (track, extra) => {
    const k = 't' + (++UI._n);
    UI.tracks.set(k, Object.assign({ track }, extra || {}));
    if (UI.tracks.size > 900) { const first = UI.tracks.keys().next().value; UI.tracks.delete(first); }
    return k;
  };
  UI.get = (k) => (UI.tracks.get(k) || {}).track;

  window.__artFail = (img) => {
    const box = img.parentNode; if (!box) return;
    box.classList.add('fallback'); box.innerHTML = window.Icon('music');
  };
  // A 1000px frame is not stored for every video: step down instead of showing a
  // broken box, and only then fall back to the note icon.
  window.__imgFallback = (img) => {
    const cur = img.getAttribute('src') || '';
    if (/maxresdefault/.test(cur)) { img.src = cur.replace('maxresdefault', 'hqdefault'); return; }
    if (/hqdefault/.test(cur)) { img.src = cur.replace('hqdefault', 'mqdefault'); return; }
    window.__artFail(img);
  };
  UI.art = (src, opts) => {
    const o = opts || {};
    const cls = 'art' + (o.cls ? ' ' + o.cls : '');
    const style = o.style ? ` style="${o.style}"` : '';
    if (!src) return `<div class="${cls} fallback"${style}>${window.Icon('music')}</div>`;
    return `<div class="${cls}"${style}><img src="${U.attr(src)}" alt="" loading="lazy" decoding="async" onerror="__artFail(this)"></div>`;
  };

  UI.eq = () => '<span class="eq" aria-hidden="true"><i></i><i></i><i></i><i></i></span>';

  UI.isCurrent = (t) => {
    const cur = window.Player && Player.current();
    return cur && t && (cur.id === t.id || (cur.title === t.title && cur.artist === t.artist));
  };

  UI.row = (t, opts) => {
    const o = opts || {};
    const k = UI.reg(t, { playlistId: o.playlistId });
    const cur = UI.isCurrent(t);
    const sub = [t.artist, t.album].filter(Boolean).join(' · ');
    return `<div class="row ${cur ? 'playing' : ''}" data-tk="${k}" data-act="play" role="button" tabindex="0" ${o.draggable ? 'draggable="true"' : ''}>
      ${o.index != null ? `<span class="idx">${o.index}</span>` : ''}
      ${o.grip ? `<span class="grip" data-act="grip">${window.Icon('drag')}</span>` : ''}
      ${UI.art(t.thumbnail)}
      <div class="rmain"><div class="rtitle">${U.esc(t.title)}</div><div class="rsub">${U.esc(sub || 'VeloMusic')}</div></div>
      ${t.duration ? `<span class="rtime">${U.time(t.duration)}</span>` : ''}
      <div class="ract">
        <button class="icon-btn" data-act="like" data-tk="${k}" aria-label="${window.Store.isLiked(t.id) ? '좋아요 취소' : '좋아요'}">${window.Icon(window.Store.isLiked(t.id) ? 'heartFill' : 'heart')}</button>
        <button class="icon-btn" data-act="menu" data-tk="${k}" aria-label="더보기">${window.Icon('dots')}</button>
      </div>
    </div>`;
  };

  UI.card = (t, opts) => {
    const o = opts || {};
    const k = UI.reg(t);
    return `<button class="card" data-act="play" data-tk="${k}">
      ${UI.art(t.thumbnail, { cls: o.round ? 'round' : '' })}
      <div class="c-title">${U.esc(t.title)}</div>
      <div class="c-sub">${U.esc(o.sub || t.artist || '')}</div>
    </button>`;
  };

  UI.artistCard = (a) => {
    const k = UI.reg({ id: 'artist:' + a.name, title: a.name, artist: a.subtitle || '', thumbnail: a.thumb, kind: 'MUSIC' });
    return `<button class="card artist" data-act="artist" data-name="${U.attr(a.name)}">
      ${UI.art(a.thumb, { cls: 'round' })}
      <div class="c-title">${U.esc(a.name)}</div>
      <div class="c-sub">${U.esc(a.subtitle || '아티스트')}</div>
    </button>`;
  };

  UI.cover4 = (playlist, size) => {
    const style = size ? `width:${size}px;height:${size}px` : '';
    // A playlist can carry its own cover (one received from Cream ai Hub does): it wins
    // over the four thumbnails, which are only a stand-in for a cover.
    if (playlist.cover) return `<div class="cover4" style="${style}"><img src="${U.attr(playlist.cover)}" alt="" style="grid-column:span 2;grid-row:span 2" loading="lazy" onerror="this.style.visibility='hidden'"></div>`;
    const tracks = (playlist.tracks || []).slice(0, 4);
    const imgs = [];
    for (let i = 0; i < 4; i++) {
      if (i < tracks.length) imgs.push(`<img src="${U.attr(tracks[i].thumbnail || '')}" alt="" loading="lazy" onerror="this.style.display='none'">`);
    }
    return `<div class="cover4" style="${style}">${imgs.join('') || `<span style="grid-column:span 2;grid-row:span 2;display:grid;place-items:center;color:var(--muted-2)">${window.Icon('list')}</span>`}</div>`;
  };

  UI.tile = (p) => {
    const first = (p.tracks || []).find((t) => t.thumbnail);
    return `<button class="ptile" data-act="playlist" data-id="${U.attr(p.id)}">
      <span class="wash" style="background-image:url('${U.attr((first && first.thumbnail) || p.cover || '')}')"></span>
      ${UI.cover4(p)}
      <span class="p-main"><span class="p-title">${U.esc(p.name)}</span><span class="p-sub">${(p.tracks || []).length}곡</span></span>
    </button>`;
  };

  UI.section = (title, link, body, note) => {
    return `<section class="sec">
      <div class="sec-head"><h2 class="h2">${U.esc(title)}${note ? `<small>${U.esc(note)}</small>` : ''}</h2>
      ${link ? `<button class="linkbtn" data-act="${link.act}" ${link.id ? `data-id="${U.attr(link.id)}"` : ''} ${link.name ? `data-name="${U.attr(link.name)}"` : ''}>${U.esc(link.label)} ${window.Icon('chevron')}</button>` : ''}</div>
      ${body}
    </section>`;
  };

  UI.empty = (icon, title, sub, action) => `<div class="empty"><div class="eicon">${window.Icon(icon || 'music')}</div><b>${U.esc(title)}</b>${sub ? `<p>${U.esc(sub)}</p>` : ''}${action ? `<button class="btn ghost sm" data-act="${action.act}" ${action.q ? `data-q="${U.attr(action.q)}"` : ''}>${U.esc(action.label)}</button>` : ''}</div>`;

  UI.loading = (label) => `<div class="loading-line"><span class="spinner"></span>${U.esc(label || '불러오는 중')}</div>`;

  UI.skeletonRows = (n) => Array.from({ length: n || 4 }).map(() => `<div class="row"><div class="skel" style="width:52px;height:52px;border-radius:12px"></div><div style="flex:1;display:flex;flex-direction:column;gap:7px"><div class="skel" style="height:12px;width:56%"></div><div class="skel" style="height:10px;width:34%"></div></div></div>`).join('');

  // ---------- sheets ----------
  UI.trackMenu = (track, ctx) => {
    const liked = window.Store.isLiked(track.id);
    const isPlaylistCtx = ctx && ctx.playlistId;
    U.sheet({
      title: track.title,
      sub: U.esc(track.artist || ''),
      body: `<div class="sheet-list">
        <button class="sheet-item" data-m="play">${window.Icon('play')}지금 재생</button>
        <button class="sheet-item" data-m="next">${window.Icon('list')}다음에 재생</button>
        <button class="sheet-item" data-m="like">${window.Icon(liked ? 'heartFill' : 'heart')}${liked ? '좋아요 취소' : '좋아요'}</button>
        <button class="sheet-item" data-m="add">${window.Icon('plus')}재생목록에 추가</button>
        <button class="sheet-item" data-m="queue">${window.Icon('queue')}대기열 보기</button>
        ${track.artist ? `<button class="sheet-item" data-m="artist">${window.Icon('user')}아티스트 · ${U.esc(track.artist)}</button>` : ''}
        <button class="sheet-item" data-m="lyrics">${window.Icon('lyrics')}가사</button>
        ${isPlaylistCtx ? `<button class="sheet-item danger" data-m="remove">${window.Icon('trash')}이 재생목록에서 삭제</button>` : ''}
      </div>`,
      onMount: (body, close) => {
        body.addEventListener('click', (e) => {
          const b = e.target.closest('[data-m]'); if (!b) return;
          const m = b.dataset.m; close();
          if (m === 'play') Player.play(track, { source: ctx && ctx.source });
          if (m === 'next') { Player.enqueue([track], true); U.toast('다음 곡으로 추가했습니다'); }
          if (m === 'like') { const on = window.Store.toggleLike(track); U.toast(on ? '좋아요에 담았습니다' : '좋아요에서 뺐습니다'); }
          if (m === 'add') UI.addToPlaylist(track);
          if (m === 'queue') { window.App.go('#/queue'); }
          if (m === 'artist') window.App.go('#/artist/' + encodeURIComponent(track.artist));
          if (m === 'lyrics') { Player.play(track, { source: ctx && ctx.source }); setTimeout(() => window.App.go('#/lyrics'), 60); }
          if (m === 'remove' && ctx.playlistId) {
            window.Store.mutate((st) => { const p = st.playlists.find((x) => x.id === ctx.playlistId); if (p) { p.tracks = p.tracks.filter((t) => t.id !== track.id); p.updatedAt = Date.now(); } });
            U.toast('재생목록에서 삭제했습니다');
            window.App.refresh();
          }
        });
      },
    });
  };

  UI.addToPlaylist = (track, many) => {
    const tracks = many || [track];
    const list = window.Store.state.playlists;
    const rows = list.length
      ? list.map((p) => `<button class="sheet-item" data-p="${U.attr(p.id)}">${UI.cover4(p, 34)}<span style="flex:1;min-width:0"><b style="display:block;font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${U.esc(p.name)}</b><small>${p.tracks.length}곡</small></span></button>`).join('')
      : `<div class="section-note">재생목록이 아직 없습니다. 새로 만들면 바로 담깁니다.</div>`;
    U.sheet({
      title: tracks.length > 1 ? `${tracks.length}곡 담기` : '재생목록에 추가',
      body: `<div class="sheet-list">${rows}<div class="sheet-sep"></div>
        <button class="sheet-item" data-new="1">${window.Icon('plus')}새 재생목록 만들기</button></div>`,
      onMount: (body, close) => {
        body.addEventListener('click', (e) => {
          const p = e.target.closest('[data-p]');
          if (p) { const n = window.Store.addToPlaylist(p.dataset.p, tracks); U.toast(n ? `${n}곡을 담았습니다` : '이미 담긴 곡입니다'); close(); return; }
          if (e.target.closest('[data-new]')) {
            close();
            UI.textPrompt('새 재생목록', '', (name) => {
              if (!name) return;
              const pl = window.Store.createPlaylist(name, tracks);
              U.toast(`‘${pl.name}’에 ${tracks.length}곡을 담았습니다`);
              window.App.refresh();
            });
          }
        });
      },
    });
  };

  UI.textPrompt = (title, value, cb, opts) => {
    const o = opts || {};
    U.sheet({
      title,
      body: `<div class="field"><label>${U.esc(o.label || '이름')}</label><input id="ui-prompt" type="text" value="${U.attr(value || '')}" placeholder="${U.attr(o.placeholder || '')}" maxlength="60"></div>
        <div style="display:flex;gap:8px;margin-top:14px"><button class="btn" style="flex:1" data-ok>${U.esc(o.ok || '저장')}</button><button class="btn ghost" data-close>취소</button></div>`,
      onMount: (body) => {
        const input = U.$('#ui-prompt', body);
        input.focus(); input.select();
        const submit = () => { const v = input.value.trim(); if (!v) { input.focus(); return; } cb(v); document.querySelector('.sheet-wrap') && document.querySelector('.sheet-scrim').click(); };
        U.$('[data-ok]', body).addEventListener('click', submit);
        input.addEventListener('keydown', (e) => { if (e.key === 'Enter') submit(); });
      },
    });
  };

  UI.confirm = (title, sub, okLabel, cb) => {
    U.sheet({
      title, sub: sub ? U.esc(sub) : '',
      body: `<div style="display:flex;gap:8px;margin-top:16px"><button class="btn" style="flex:1;background:var(--danger)" data-ok>${U.esc(okLabel || '확인')}</button><button class="btn ghost" data-close>취소</button></div>`,
      onMount: (body) => { U.$('[data-ok]', body).addEventListener('click', () => { document.querySelector('.sheet-scrim').click(); cb(); }); },
    });
  };

  UI.playlistPickerToAdd = UI.addToPlaylist;

  window.UI = UI;
})();
