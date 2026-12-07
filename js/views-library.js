/* 보관함 — 전체 · 음악 · 유튜브, 좋아요 · 최근 기록 · 재생목록, 플레이리스트 상세. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const isVideo = (t) => t.kind === 'VIDEO' || t.kind === 'SHORT';

  function libTop(tab, active) {
    return `<div class="lib-top">
      <div class="segment">
        ${[['all', '전체'], ['music', '음악'], ['video', '유튜브']].map(([k, l]) => `<button class="pill ${active === k ? 'on' : ''}" data-act="library-tab" data-tab="${k}">${l}</button>`).join('')}
      </div>
      <div style="display:flex;gap:2px">
        <button class="icon-btn" data-act="go" data-to="#/search" aria-label="보관함 검색">${window.Icon('search')}</button>
        <button class="icon-btn" data-act="lib-menu" aria-label="더보기">${window.Icon('dots')}</button>
      </div>
    </div>`;
  }

  Views.library = async function (el, params) {
    const tab = params.tab || 'all';
    const st = window.Store.state;
    const stats = window.Store.stats();
    const likes = st.favorites.filter((t) => tab === 'video' ? isVideo(t) : tab === 'music' ? !isVideo(t) : true);
    const recents = st.recent.filter((t) => tab === 'video' ? isVideo(t) : tab === 'music' ? !isVideo(t) : true);
    const playlists = st.playlists;

    el.innerHTML = `<div class="page">
      <h1 class="h1" style="margin-bottom:20px">보관함</h1>
      ${libTop(tab, tab)}

      ${playlists.length ? `<section class="sec" style="margin-top:22px">
        <div class="sec-head"><h2 class="h2">내 플레이리스트</h2><button class="linkbtn" data-act="go" data-to="#/playlists">모두 보기 ${window.Icon('chevron')}</button></div>
        <div class="grid">${playlists.slice(0, 4).map((p) => UI.tile(p)).join('')}</div>
      </section>` : `<section class="sec" style="margin-top:22px"><div class="sec-head"><h2 class="h2">내 플레이리스트</h2><button class="linkbtn" data-act="new-playlist">새로 만들기 ${window.Icon('plus')}</button></div>${UI.empty('list', '아직 재생목록이 없습니다', '곡을 모아 나만의 재생목록을 만들어 보세요.', { act: 'new-playlist', label: '재생목록 만들기' })}</section>`}

      <section class="sec">
        <div class="sec-head"><h2 class="h2">좋아요</h2><button class="linkbtn" data-act="go" data-to="#/liked">모두 보기 ${window.Icon('chevron')}</button></div>
        ${likes.length ? `<div class="rows">${likes.slice(0, 5).map((t) => UI.row(t)).join('')}</div>` : UI.empty('heart', tab === 'video' ? '좋아요한 영상이 없습니다' : '좋아요한 음악이 없습니다', '플레이어에서 하트를 누르면 여기에 모입니다.')}
      </section>

      <section class="sec">
        <div class="sec-head"><h2 class="h2">최근 기록</h2><button class="linkbtn" data-act="go" data-to="#/recent">모두 보기 ${window.Icon('chevron')}</button></div>
        ${recents.length ? `<div class="rows">${recents.slice(0, 5).map((t) => UI.row(t)).join('')}</div>`
          : (tab === 'video' ? UI.empty('youtube', '최근 본 동영상이 없습니다', '유튜브 탭에서 영상이나 쇼츠를 열어 보세요.') : UI.empty('clock', '최근 들은 음악이 없습니다', '홈이나 검색에서 곡을 재생해 보세요.'))}
      </section>

      ${tab !== 'video' ? `<section class="sec">
        <button class="moment" data-act="go" data-to="#/stats" style="width:100%;text-align:left;display:block">
          <div class="mwash" style="background:${(likes[0] && likes[0].thumbnail) ? `url('${U.attr(likes[0].thumbnail)}') center/cover` : 'linear-gradient(135deg,#e2e2e7,#f2f2f5)'}"></div>
          <div class="eyebrow">나의 청취 통계 &amp; RECAP</div>
          <h2 class="h2 mt8" style="font-size:24px">${U.num(Math.round(stats.totalMs / 60000))}분을 들었습니다</h2>
          <div class="stat-grid mt16">
            <div class="stat" style="background:transparent;padding:0"><b>${U.num(stats.count)}</b><span>재생</span></div>
            <div class="stat" style="background:transparent;padding:0"><b>${U.num(stats.distinct)}</b><span>고유 곡</span></div>
            <div class="stat" style="background:transparent;padding:0"><b>${stats.streak}일</b><span>연속</span></div>
          </div>
          <span class="linkbtn mt16" style="display:inline-flex">Recap 보기 ${window.Icon('chevron')}</span>
        </button>
      </section>` : ''}
    </div>`;
  };

  Views.playlists = async function (el) {
    const list = window.Store.state.playlists;
    el.innerHTML = `<div class="page">
      <div class="lib-top"><div class="segment"><button class="pill on">재생목록</button></div>
        <div style="display:flex;gap:8px;align-items:center"><button class="btn sm" data-act="new-playlist">${window.Icon('plus', 16)}새 플레이리스트</button></div></div>
      <h1 class="h1">내 재생목록</h1>
      <div class="mt20">${list.length ? `<div class="grid">${list.map((p) => UI.tile(p)).join('')}</div>` : UI.empty('list', '아직 재생목록이 없습니다', '곡을 모아 나만의 재생목록을 만들어 보세요.', { act: 'new-playlist', label: '재생목록 만들기' })}</div>
    </div>`;
  };

  function tableRows(list, opts) {
    const o = opts || {};
    return `<div class="track-table">
      <div class="thead"><span>#</span><span>제목</span><span class="album">앨범</span><span class="dur">시간</span><span></span></div>
      ${list.map((t, i) => `<div class="trow" data-act="play" data-tk="${UI.reg(t, { list, index: i, playlistId: o.playlistId })}" ${o.drag ? `draggable="true" data-i="${i}"` : ''}>
        <span class="num">${o.drag ? `<span class="grip" data-act="grip">${window.Icon('drag', 14)}</span><b>${i + 1}</b>` : `<b>${i + 1}</b>`}</span>
        <span class="cell">${UI.art(t.thumbnail)}<span style="min-width:0"><span class="tt">${U.esc(t.title)}</span><span class="ta">${U.esc(t.artist)}</span></span></span>
        <span class="album">${U.esc(t.album || '')}</span>
        <span class="dur">${t.duration ? U.time(t.duration) : ''}</span>
        <button class="dots icon-btn" data-act="menu" data-tk="${UI.reg(t, { playlistId: o.playlistId, list, index: i })}" aria-label="더보기">${window.Icon('dots', 18)}</button>
      </div>`).join('')}</div>`;
  }
  Views.tableRows = tableRows;

  Views.liked = async function (el) {
    const list = window.Store.state.favorites;
    el.innerHTML = `<div class="page has-wash">
      <div class="pl-wash">${(list.slice(0, 4).map((t) => t.thumbnail).concat([null, null, null, null]).slice(0, 4)).map((c, i) => `<i style="left:${i * 24 - 6}%;background:${c ? `url('${U.attr(c)}') center/cover` : 'linear-gradient(135deg,#d5d5dc,#eeeef1)'}"></i>`).join('')}</div>
      <div class="pl-hero"><div class="blurband"></div>
        <div class="pl-in"><div class="cover4" style="display:block">${list[0] && list[0].thumbnail ? `<img src="${U.attr(list[0].thumbnail)}" alt="">` : `<span style="display:grid;place-items:center;height:100%;color:var(--muted-2)">${window.Icon('heart', 46)}</span>`}</div>
          <div class="pl-info"><div class="label">PLAYLIST</div><h1>좋아요 표시한 곡</h1>
            <div class="desc">마음에 든 곡을 모아 둡니다. 폰과 LK 계정으로 함께 이어집니다.</div>
            <div class="meta"><span class="avatar">V</span><span>VeloMusic</span><span>·</span><span>${list.length}곡</span></div>
            <div class="actions"><button class="btn" data-act="play-all" data-which="liked" ${list.length ? '' : 'disabled'}>${window.Icon('play', 17)}재생</button>
              <button class="btn line" data-act="shuffle-liked" ${list.length ? '' : 'disabled'}>${window.Icon('shuffle', 17)}셔플</button></div></div></div></div>
      ${list.length ? `<div class="mt20">${tableRows(list)}</div>` : UI.empty('heart', '좋아요한 곡이 없습니다', '플레이어에서 하트를 누르면 여기에 모입니다.', { act: 'go', label: '음악 찾기', q: '#/search' })}
    </div>`;
  };

  Views.recent = async function (el) {
    const list = window.Store.state.recent;
    el.innerHTML = `<div class="page">
      <div class="lib-top"><div><h1 class="h1">최근 기록</h1><div class="sub mt8">${list.length}건 · 음악과 동영상</div></div>
        ${list.length ? `<button class="btn ghost sm" data-act="clear-recent">전체 지우기</button>` : ''}</div>
      ${list.length ? `<div class="mt12">${tableRows(list)}</div>` : UI.empty('clock', '최근 기록이 없습니다', '무엇을 들었는지 여기에 남습니다.')}
    </div>`;
  };

  Views.playlist = async function (el, id) {
    const p = window.Store.playlistById(id);
    if (!p) { el.innerHTML = `<div class="page">${UI.empty('list', '재생목록을 찾을 수 없습니다', '삭제되었거나 주소가 잘못되었습니다.', { act: 'back', label: '뒤로' })}</div>`; return; }
    const covers = p.cover ? [p.cover] : p.tracks.map((t) => t.thumbnail).filter(Boolean).slice(0, 4);
    // A cover that fails to load leaves the plain tile behind, not a broken-image icon.
    const hideIfBroken = p.cover ? ' onerror="this.style.visibility=&#39;hidden&#39;"' : '';
    const dur = p.tracks.reduce((s, t) => s + (t.duration || 0), 0);
    el._playlistId = p.id;
    el.innerHTML = `<div class="page has-wash">
      <div class="pl-wash">${(covers.length ? covers : [null]).map((c, i) => `<i style="left:${i * 24 - 6}%;background:${c ? `url('${U.attr(c)}') center/cover` : 'linear-gradient(135deg,#d5d5dc,#eeeef1)'}"></i>`).join('')}</div>
      ${libTop('all', 'all')}
      <div class="pl-hero">
        <div class="blurband"></div>
        <div class="pl-in">
          <div class="cover4 ${covers.length ? '' : 'empty'}"${p.cover ? ' style="display:block"' : ''}>${covers.length ? covers.map((c) => `<img src="${U.attr(c)}" alt=""${hideIfBroken}>`).join('') : `<span style="display:grid;place-items:center;height:100%;grid-column:span 2;grid-row:span 2;color:var(--muted-2)">${window.Icon('list', 40)}</span>`}</div>
          <div class="pl-info">
            <div class="label">PLAYLIST</div>
            <h1>${U.esc(p.name)}</h1>
            <div class="desc">내가 모은 ${p.tracks.length}곡${p.sourceId ? ' · 유튜브에서 가져온 재생목록입니다' : ''}</div>
            <div class="meta"><span class="avatar">V</span><span>VeloMusic</span><span>·</span><span>${p.tracks.length}곡${dur ? ' · ' + U.duration(dur) : ''}</span></div>
            <div class="actions">
              <button class="btn" data-act="play-playlist" data-id="${U.attr(p.id)}" ${p.tracks.length ? '' : 'disabled'}>${window.Icon('play', 17)}재생</button>
              <button class="btn line" data-act="shuffle-playlist" data-id="${U.attr(p.id)}" ${p.tracks.length ? '' : 'disabled'}>${window.Icon('shuffle', 17)}셔플</button>
              <button class="btn line" data-act="playlist-rename" data-id="${U.attr(p.id)}">편집</button>
              <button class="round" data-act="playlist-menu" data-id="${U.attr(p.id)}" aria-label="더보기">${window.Icon('dots', 20)}</button>
            </div>
          </div>
        </div>
      </div>
      ${p.tracks.length ? `<div id="pl-rows">${tableRows(p.tracks, { drag: true, playlistId: p.id })}</div>`
        : UI.empty('plus', '곡이 없습니다', '검색에서 곡을 찾아 이 재생목록에 담아 보세요.', { act: 'go', label: '음악 찾기', q: '#/search' })}
    </div>`;
    const rows = el.querySelector('#pl-rows');
    if (rows) window.bindDrag(rows, (from, to) => {
      window.Store.mutate((st) => {
        const pl = st.playlists.find((x) => x.id === p.id); if (!pl) return;
        const [it] = pl.tracks.splice(from, 1); pl.tracks.splice(to, 0, it); pl.updatedAt = Date.now();
      });
      Views.playlist(el, p.id);
    });
  };

  // drag & drop reorder (mouse + touch)
  function bindDrag(container, onDrop) {
    if (!container) return;
    let from = -1;
    container.querySelectorAll('[draggable="true"]').forEach((row) => {
      row.addEventListener('dragstart', (e) => { from = Number(row.dataset.i); row.classList.add('dragging'); e.dataTransfer.effectAllowed = 'move'; });
      row.addEventListener('dragend', () => { row.classList.remove('dragging'); container.querySelectorAll('.drag-over').forEach((x) => x.classList.remove('drag-over')); });
      row.addEventListener('dragover', (e) => { e.preventDefault(); row.classList.add('drag-over'); });
      row.addEventListener('dragleave', () => row.classList.remove('drag-over'));
      row.addEventListener('drop', (e) => { e.preventDefault(); const to = Number(row.dataset.i); if (from >= 0 && from !== to) onDrop(from, to); from = -1; });
    });
    let dragEl = null, startIdx = -1;
    container.addEventListener('pointerdown', (e) => {
      const grip = e.target.closest('[data-act="grip"]'); if (!grip) return;
      dragEl = grip.closest('.trow'); startIdx = Number(dragEl.dataset.i);
      dragEl.classList.add('dragging');
      const move = (ev) => {
        const rows = Array.from(container.querySelectorAll('.trow'));
        rows.forEach((r) => r.classList.remove('drag-over'));
        const target = rows.find((r) => { const b = r.getBoundingClientRect(); return ev.clientY >= b.top && ev.clientY <= b.bottom; });
        if (target) target.classList.add('drag-over');
      };
      const up = (ev) => {
        document.removeEventListener('pointermove', move);
        document.removeEventListener('pointerup', up);
        const rows = Array.from(container.querySelectorAll('.trow'));
        const target = rows.find((r) => { const b = r.getBoundingClientRect(); return ev.clientY >= b.top && ev.clientY <= b.bottom; });
        rows.forEach((r) => r.classList.remove('drag-over'));
        dragEl && dragEl.classList.remove('dragging');
        if (target && startIdx >= 0 && Number(target.dataset.i) !== startIdx) onDrop(startIdx, Number(target.dataset.i));
      };
      document.addEventListener('pointermove', move, { passive: true });
      document.addEventListener('pointerup', up);
    });
  }
  window.bindDrag = bindDrag;
})();
