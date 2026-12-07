/* 나 — LK 계정, 통계, 이번 달, Moment, 설정. */
(function () {
  const U = window.U;
  const Views = window.Views = window.Views || {};

  const monthName = (d) => `${d.getFullYear()}년 ${d.getMonth() + 1}월`;
  const inMonth = (ms, d) => { const x = new Date(ms); return x.getFullYear() === d.getFullYear() && x.getMonth() === d.getMonth(); };

  function accountCard() {
    const s = window.Sync.state();
    if (!s.signedIn) {
      return `<section class="sec" style="margin-top:22px">
        <div class="ptile" style="padding:18px;display:block;cursor:default">
          <div style="display:flex;align-items:center;gap:12px">
            <span class="avatar">${window.Icon('user', 18)}</span>
            <div style="flex:1"><div class="p-title">LK 계정</div><div class="p-sub">기록·재생목록·좋아요를 기기와 함께 저장합니다</div></div>
          </div>
          <div style="display:flex;gap:8px;margin-top:14px"><button class="btn sm" data-act="go" data-to="#/login">로그인</button>
          <button class="btn ghost sm" data-act="go" data-to="#/login?mode=code">메일 코드로 로그인</button></div>
        </div></section>`;
    }
    return `<section class="sec" style="margin-top:22px">
      <div class="ptile" style="padding:18px;display:block;cursor:default">
        <div style="display:flex;align-items:center;gap:12px">
          <span class="avatar">${U.esc((s.name || 'L')[0].toUpperCase())}</span>
          <div style="flex:1;min-width:0"><div class="p-title">${U.esc(s.name || 'LK 계정')}</div><div class="p-sub" style="white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${U.esc(s.email || '')}</div></div>
          <span class="badge-line">${window.Icon('check', 12)}연결됨</span>
        </div>
        <div class="kv" style="margin-top:6px"><span>동기화 상태</span><b>${s.syncing ? '맞추는 중…' : s.lastAt ? `마지막 ${U.ago(s.lastAt)} · 기록 ${U.num(s.remoteEvents)}건` : '아직 동기화하지 않았습니다'}</b></div>
        ${s.error ? `<div class="tiny" style="color:var(--danger);margin-top:6px">${U.esc(s.error)}</div>` : ''}
        <div style="display:flex;gap:8px;margin-top:12px"><button class="btn ghost sm" data-act="sync-now">${window.Icon('sync')}지금 동기화</button>
        <button class="btn ghost sm" data-act="sign-out">${window.Icon('logout')}로그아웃</button></div>
      </div></section>`;
  }

  Views.me = async function (el) {
    const st = window.Store.state;
    const stats = window.Store.stats();
    const now = new Date();
    const monthEvents = st.playEvents.filter((e) => inMonth(e.startedAt, now));
    const monthMs = monthEvents.reduce((s, e) => s + (e.listenedMs || 0), 0);
    const monthTracks = new Set(monthEvents.map((e) => e.trackId || e.title)).size;
    const monthLikes = Object.entries(st.likedTimes || {}).filter(([, at]) => inMonth(at, now)).length;
    const last = st.playEvents[0];
    const top = stats.topArtists.slice(0, 3);

    el.innerHTML = `<div class="page">
      <h1 class="h1">나</h1>
      <div class="sub mt8">${window.Sync.state().signedIn ? U.esc(window.Sync.name()) + '의 기록' : '이 기기에 쌓인 나의 기록'}</div>
      ${accountCard()}

      <section class="sec">
        <div class="sec-head"><h2 class="h2">${monthName(now)} 기록<small>이번 달에 실제로 남은 기록</small></h2><button class="linkbtn" data-act="go" data-to="#/moment">Moment ${window.Icon('chevron')}</button></div>
        <div class="stat-grid">
          <div class="stat"><b>${U.num(Math.round(monthMs / 60000))}<small style="font-size:12px;font-weight:700">분</small></b><span>누적 시간</span></div>
          <div class="stat"><b>${U.num(monthEvents.length)}</b><span>재생</span></div>
          <div class="stat"><b>${U.num(monthTracks)}</b><span>들은 곡</span></div>
        </div>
        <div class="kv"><span>좋아요</span><b>${monthLikes}곡</b></div>
        <div class="kv"><span>연속 청취</span><b>${stats.streak}일</b></div>
        <div class="kv"><span>마지막 곡</span><b style="max-width:60%;text-align:right;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${last ? U.esc(last.title) : '—'}</b></div>
      </section>

      ${stats.count ? `<section class="sec">
        <div class="sec-head"><h2 class="h2">자주 듣는 아티스트</h2><button class="linkbtn" data-act="go" data-to="#/stats">상세 통계 ${window.Icon('chevron')}</button></div>
        <div class="shelf">${top.map(([name, ms]) => `<button class="card artist" data-act="artist" data-name="${U.attr(name)}">${UI.art(null, { cls: 'round' })}<div class="c-title">${U.esc(name)}</div><div class="c-sub">${U.num(Math.round(ms / 60000))}분</div></button>`).join('')}</div>
      </section>` : ''}

      <section class="sec">
        <div class="sec-head"><h2 class="h2">Moment</h2><button class="linkbtn" data-act="go" data-to="#/moment">이번 달의 순간 ${window.Icon('chevron')}</button></div>
        <button class="moment" data-act="go" data-to="#/moment" style="width:100%;text-align:left;display:block;min-height:150px">
          <div class="mwash" style="background:${(st.recent[0] && st.recent[0].thumbnail) ? `url('${U.attr(st.recent[0].thumbnail)}') center/cover` : U.wash('moment')}"></div>
          <div class="eyebrow">오늘의 기록</div>
          <h2 class="h2 mt8" style="font-size:22px">${st.recent[0] ? U.esc(st.recent[0].title) : '오늘은 아직 조용합니다'}</h2>
          <div class="sub mt8">${st.recent[0] ? U.esc(st.recent[0].artist) : '곡을 들으면 오늘의 순간이 쌓입니다'}</div>
        </button>
      </section>

      <section class="sec">
        <div class="sec-head"><h2 class="h2">설정</h2><button class="linkbtn" data-act="go" data-to="#/settings">모든 설정 ${window.Icon('chevron')}</button></div>
        <div class="rows">
          <button class="row" data-act="go" data-to="#/settings"><span class="ract" style="opacity:1">${window.Icon('settings')}</span><span class="rmain"><span class="rtitle">테마 및 화면</span><span class="rsub">라이트 · 다크 · 시스템</span></span><span class="rtime">${window.Icon('chevron')}</span></button>
          <button class="row" data-act="go" data-to="#/settings"><span class="ract" style="opacity:1">${window.Icon('waveform')}</span><span class="rmain"><span class="rtitle">재생 및 가사</span><span class="rsub">자동 재생 · 단어별 가사 · 번역</span></span><span class="rtime">${window.Icon('chevron')}</span></button>
          <button class="row" data-act="go" data-to="#/settings"><span class="ract" style="opacity:1">${window.Icon('sync')}</span><span class="rmain"><span class="rtitle">Velo Connect</span><span class="rsub">다른 기기 재생 · 미니 플레이어 ${window.Settings.get().connect !== false ? '켜짐' : '꺼짐'}</span></span><span class="rtime">${window.Icon('chevron')}</span></button>
          <button class="row" data-act="go" data-to="#/settings"><span class="ract" style="opacity:1">${window.Icon('trash')}</span><span class="rmain"><span class="rtitle">데이터 관리</span><span class="rsub">재생 기록·좋아요 지우기</span></span><span class="rtime">${window.Icon('chevron')}</span></button>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head"><h2 class="h2">앱 정보</h2></div>
        <div class="kv"><span>버전</span><b>VeloMusic Web 1.3.0</b></div>
        <div class="kv"><span>재생 엔진</span><b>유튜브 IFrame · 직접 스트림</b></div>
        <div class="kv"><span>계정</span><b>LK ID (soft-hub)</b></div>
        <div class="kv"><span>Velo Connect</span><b>v1.8.0 규격 · 기기 간 원격 재생</b></div>
        <div class="kv"><span>안드로이드 앱</span><b>v1.7.3과 같은 기록 형식</b></div>
        <div class="section-note">재생 기록·좋아요·재생목록은 이 브라우저와 LK 계정에 저장됩니다. 로그인하지 않으면 이 브라우저에만 남습니다.</div>
      </section>
    </div>`;
  };

  Views.login = async function (el, params) {
    const mode = params.mode || 'password';
    const s = window.Sync.state();
    el.innerHTML = `<div class="page">
      <button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
      <h1 class="h1 mt12">LK 계정</h1>
      <div class="sub mt8">소프트허브 LK ID와 같은 계정입니다. 폰에서 듣던 좋아요·재생목록·기록이 그대로 이어집니다.</div>
      ${s.signedIn ? `<div class="ptile mt20" style="padding:18px;display:block;cursor:default">
          <div class="p-title">${U.esc(s.name || 'LK 계정')}</div><div class="p-sub">${U.esc(s.email || '')}</div>
          <div style="display:flex;gap:8px;margin-top:14px"><button class="btn ghost sm" data-act="sync-now">지금 동기화</button><button class="btn ghost sm" data-act="sign-out">로그아웃</button></div></div>`
      : `<div class="tabs-inline mt20">
          <button class="${mode === 'password' ? 'on' : ''}" data-act="login-mode" data-mode="password">비밀번호</button>
          <button class="${mode === 'code' ? 'on' : ''}" data-act="login-mode" data-mode="code">메일 코드</button>
        </div>
        <form id="lf" class="mt8" autocomplete="on">
          <div class="field"><label>이메일</label><input name="email" type="email" inputmode="email" autocomplete="username" placeholder="name@example.com" required></div>
          ${mode === 'password' ? `<div class="field"><label>비밀번호</label><input name="password" type="password" autocomplete="current-password" placeholder="비밀번호" required></div>
            <button class="btn" style="width:100%" type="submit">로그인</button>`
          : `<div class="field"><label>인증 코드</label><div style="display:flex;gap:8px"><input name="code" inputmode="numeric" maxlength="8" placeholder="6자리 코드" style="flex:1"><button class="btn ghost" type="button" data-act="send-code" style="flex:none;height:48px">코드 받기</button></div>
              <div class="hint">LK ID로 가입된 이메일로 6자리 코드가 갑니다. 코드 메일이 오지 않으면 비밀번호 로그인을 이용해 주세요.</div></div>
            <button class="btn" style="width:100%" type="submit">코드로 로그인</button>`}
        </form>
        <div style="display:flex;align-items:center;gap:10px;margin:18px 0"><span style="flex:1;height:1px;background:var(--line)"></span><span class="tiny">또는</span><span style="flex:1;height:1px;background:var(--line)"></span></div>
        <button class="btn ghost" style="width:100%" data-act="google-login">${window.Icon('globe')}Google로 계속하기</button>
        <div class="section-note">Google 로그인은 LK 계정 페이지로 이동했다가 돌아옵니다. Supabase에 이 주소가 허용되어 있지 않으면 비밀번호 로그인을 써 주세요.</div>`}
      <div id="login-msg" class="tiny mt16" role="status"></div>
    </div>`;

    const form = el.querySelector('#lf');
    const msg = el.querySelector('#login-msg');
    const setMsg = (t, bad) => { if (msg) { msg.textContent = t; msg.style.color = bad ? 'var(--danger)' : 'var(--muted)'; } };
    el._login = { mode };
    if (!form) return;
    form.addEventListener('submit', async (e) => {
      e.preventDefault();
      const email = form.email.value.trim();
      const pw = mode === 'password' ? form.password.value : '';
      const code = mode === 'code' ? form.code.value : '';
      const btn = form.querySelector('button[type="submit"]');
      btn.disabled = true; setMsg(mode === 'code' ? '코드를 확인하는 중…' : '로그인하는 중…');
      try {
        if (mode === 'password') await window.Sync.signIn(email, pw);
        else await window.Sync.verifyCode(email, code);
        U.toast('LK 계정으로 로그인했습니다');
        window.App.go('#/me');
      } catch (err) {
        setMsg(U.netErr(err), true);
      } finally { btn.disabled = false; }
    });
    el._sendCode = async () => {
      const email = form.email.value.trim();
      if (!email.includes('@')) { setMsg('이메일을 확인해 주세요', true); return; }
      setMsg('코드를 보내는 중…');
      try { await window.Sync.sendCode(email, false); setMsg('코드를 보냈습니다. 메일함을 확인해 주세요.'); }
      catch (e) { setMsg(U.netErr(e), true); }
    };
  };

  Views.stats = async function (el) {
    const stats = window.Store.stats();
    const maxA = stats.topArtists[0] ? stats.topArtists[0][1] : 1;
    const maxT = stats.topTracks[0] ? stats.topTracks[0].ms : 1;
    const maxG = stats.topGenres[0] ? stats.topGenres[0][1] : 1;
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
      <h1 class="h1 mt12">통계</h1><div class="sub mt8">이 기기에서 실제로 들은 기록</div>
      ${stats.count ? `
      <div class="stat-grid mt20">
        <div class="stat"><b>${U.num(Math.round(stats.totalMs / 60000))}</b><span>누적 분</span></div>
        <div class="stat"><b>${U.num(stats.count)}</b><span>재생</span></div>
        <div class="stat"><b>${U.num(stats.distinct)}</b><span>고유 곡</span></div>
      </div>
      <div class="stat-grid mt12">
        <div class="stat"><b>${stats.completed}</b><span>끝까지</span></div>
        <div class="stat"><b>${stats.skipped}</b><span>건너뜀</span></div>
        <div class="stat"><b>${stats.streak}일</b><span>연속</span></div>
      </div>
      ${UI.section('아티스트', null, `<div class="bars">${stats.topArtists.slice(0, 8).map(([n, ms]) => `<div class="bar"><span class="bname">${U.esc(n)}</span><span class="btrack"><i style="width:${Math.max(4, Math.round(ms / maxA * 100))}%"></i></span><span class="bval">${U.num(Math.round(ms / 60000))}분</span></div>`).join('')}</div>`)}
      ${UI.section('곡', null, `<div class="bars">${stats.topTracks.slice(0, 8).map((t) => `<div class="bar"><span class="bname" title="${U.attr(t.title)}">${U.esc(t.title)}</span><span class="btrack"><i style="width:${Math.max(4, Math.round(t.ms / maxT * 100))}%"></i></span><span class="bval">${t.count}회</span></div>`).join('')}</div>`)}
      ${UI.section('장르', null, `<div class="bars">${stats.topGenres.slice(0, 6).map(([g, ms]) => `<div class="bar"><span class="bname">${U.esc(g)}</span><span class="btrack"><i style="width:${Math.max(4, Math.round(ms / maxG * 100))}%"></i></span><span class="bval">${U.num(Math.round(ms / 60000))}분</span></div>`).join('')}</div>`)}
      ${UI.section('들어온 문', null, `<div class="chips">${Object.entries(stats.srcCount).sort((a, b) => b[1] - a[1]).map(([k, v]) => `<span class="pill" style="background:var(--card)">${U.esc(sourceLabel(k))} ${v}</span>`).join('')}</div>`)}
      ` : UI.empty('waveform', '아직 통계가 없습니다', '곡을 들으면 여기에 실제 기록이 쌓입니다.')}
    </div>`;
  };

  function sourceLabel(k) {
    return ({ home: '홈', search: '검색', top100: 'TOP 100', queue: '대기열', youtube: '유튜브', playlist: '재생목록', library: '보관함', radio: '자동 추천', recap: 'Moment', other: '기타' })[k] || '기타';
  }

  // ============ Moment: this month as a story ============
  function monthEvents(now) {
    return window.Store.state.playEvents.filter((e) => inMonth(e.startedAt, now));
  }

  function buildMoment(now) {
    const st = window.Store.state;
    const evs = monthEvents(now);
    const trackMs = {}, artistMs = {}, genreMs = {}, hours = new Array(24).fill(0);
    let total = 0;
    evs.forEach((e) => {
      const ms = e.listenedMs || 0;
      total += ms;
      if (ms <= 0) return;
      const k = e.trackId || e.title;
      if (!trackMs[k]) trackMs[k] = { id: e.trackId, title: e.title, artist: e.artist, thumb: e.thumbnail, ms: 0, count: 0 };
      trackMs[k].ms += ms; trackMs[k].count += 1;
      if (e.artist) artistMs[e.artist] = (artistMs[e.artist] || 0) + ms;
      const g = window.Store.genreOf(e.title, e.artist, e.album);
      genreMs[g] = (genreMs[g] || 0) + ms;
      const h = new Date(e.startedAt).getHours();
      if (h >= 0 && h < 24) hours[h] += ms;
    });
    const tracks = Object.values(trackMs).sort((a, b) => b.ms - a.ms);
    const artists = Object.entries(artistMs).sort((a, b) => b[1] - a[1]);
    const genres = Object.entries(genreMs).sort((a, b) => b[1] - a[1]);
    const first = evs.slice().sort((a, b) => new Date(a.startedAt || 0) - new Date(b.startedAt || 0))[0] || null;
    const peak = hours.indexOf(Math.max(...hours));
    return { evs, total, count: evs.length, tracks, artists, genres, hours, peak: hours.some((v) => v > 0) ? peak : -1, first };
  }

  const min = (ms) => Math.max(0, Math.round((ms || 0) / 60000));

  function momentCards(now, m) {
    const month = now.getMonth() + 1;
    const top = m.tracks[0] || null;
    const topArtist = m.artists[0] ? { name: m.artists[0][0], ms: m.artists[0][1] } : null;
    const covers = m.evs.filter((e) => e.thumbnail).map((e) => e.thumbnail);
    const cards = [];
    cards.push({
      kind: 'total', label: '이달의 총 감상 시간',
      title: m.evs.length ? `${Math.floor(m.total / 3600000)}시간 ${Math.round((m.total % 3600000) / 60000)}분` : '이번 달은 아직 조용합니다',
      sub: m.evs.length ? `${U.num(m.count)}회 재생 · ${U.num(new Set(m.evs.map((e) => e.trackId || e.title)).size)}곡` : '한 곡만 들어도 여기에 남습니다',
      cover: (top && top.thumb) || covers[0] || null,
    });
    if (top) cards.push({
      kind: 'track', label: '이달의 가장 많이 들은 순간',
      title: top.title, sub: top.artist, meta: `${U.num(top.count)}회 재생 · ${min(top.ms)}분`,
      cover: top.thumb, track: { title: top.title, artist: top.artist },
    });
    if (topArtist) cards.push({
      kind: 'artist', label: '이달의 최애 아티스트',
      title: topArtist.name, sub: `이번 달 ${U.num(min(topArtist.ms))}분 함께`,
      meta: `${m.artists.filter(([n]) => n === topArtist.name).length ? '1위' : ''}`,
      cover: (top && top.artist === topArtist.name && top.thumb) || covers[0] || null,
      photo: null, initial: String(topArtist.name || '?').trim().charAt(0) || 'V',
      track: { title: (top && top.title) || '', artist: topArtist.name },
    });
    if (m.first) cards.push({
      kind: 'first', label: '이달의 첫 만남',
      title: m.first.title, sub: m.first.artist,
      meta: `${month}월 ${new Date(m.first.startedAt).getDate()}일`,
      cover: m.first.thumbnail, track: { title: m.first.title, artist: m.first.artist },
      small: '이 곡으로 이번 달이 시작됐습니다',
    });
    if (m.genres.length) cards.push({
      kind: 'genre', label: '이달의 취향',
      title: m.genres[0][0], sub: '가장 오래 머문 장르',
      bars: m.genres.slice(0, 4).map(([g, ms]) => ({ name: g, v: ms / (m.genres[0][1] || 1) })),
      cover: covers[1] || covers[0] || null,
    });
    if (m.peak >= 0) {
      const hh = m.peak;
      cards.push({
        kind: 'time', label: '이달에 가장 많이 들은 시간',
        title: `${hh < 12 ? '오전' : '오후'} ${hh % 12 === 0 ? 12 : hh % 12}시`,
        sub: m.hours[hh] ? `그 시간에 ${U.num(min(m.hours[hh]))}분` : '',
        hours: m.hours, cover: covers[2] || covers[0] || null,
      });
    }
    cards.push({
      kind: 'summary', label: `${month}월의 요약`,
      title: 'Moment',
      rows: [
        ['총 감상 시간', `${Math.floor(m.total / 3600000)}시간 ${Math.round((m.total % 3600000) / 60000)}분`],
        ['재생', `${U.num(m.count)}회`],
        ['가장 많이 들은 곡', top ? top.title : '—'],
        ['최애 아티스트', topArtist ? topArtist.name : '—'],
        ['좋아요', `${Object.entries(window.Store.state.likedTimes || {}).filter(([, at]) => inMonth(at, now)).length}곡`],
      ],
      cover: covers[0] || null,
    });
    return cards;
  }

  Views.moment = async function (el) {
    const now = new Date();
    const m = buildMoment(now);
    if (!m.evs.length) {
      el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
        <h1 class="h1 mt12">Moment</h1><div class="sub mt8">이번 달 기록</div>
        <div class="empty mt28"><div class="eicon">${window.Icon('clock')}</div><b>이번 달은 아직 조용합니다</b><p>한 곡만 들어도 이곳에 이번 달의 순간이 쌓입니다.</p>
        <button class="btn sm mt12" data-act="go" data-to="#/search">음악 찾기</button></div></div>`;
      return;
    }
    const cards = momentCards(now, m);
    const monthTitle = `${now.getFullYear()}년 ${now.getMonth() + 1}월`;

    const cardHtml = (c, i) => {
      let cover;
      if (c.kind === 'artist') {
        // the artist card leads with a round portrait: the artist's own artwork at full
        // size when it arrives, the month's cover until then (a 100px source in a 280px
        // circle is what made it look soft before)
        const art = c.photo || c.cover;
        cover = `<div class="st-cover round${art ? '' : ' plain'}" id="st-cover-artist">${art
          ? `<img src="${U.attr(API.hiRes(art))}" alt="" onerror="__imgFallback(this)">`
          : `<span class="st-ini">${U.esc(c.initial || 'V')}</span>`}</div>`;
      } else if (c.cover) {
        cover = `<div class="st-cover"><img src="${U.attr(API.hiRes(c.cover))}" alt="" onerror="__imgFallback(this)"></div>`;
      } else {
        cover = `<div class="st-cover plain">${window.Icon('music', 54)}</div>`;
      }
      let body = '';
      if (c.kind === 'genre') {
        body = `<div class="st-bars">${c.bars.map((b) => `<div class="st-bar"><span>${U.esc(b.name)}</span><i><b style="width:${Math.max(6, Math.round(b.v * 100))}%"></b></i></div>`).join('')}</div>`;
      } else if (c.kind === 'time') {
        const max = Math.max(...c.hours, 1);
        body = `<div class="st-hours">${c.hours.map((v, h) => `<i style="height:${Math.max(4, Math.round(v / max * 100))}%" class="${h === m.peak ? 'on' : ''}"></i>`).join('')}</div>`;
      } else if (c.kind === 'summary') {
        body = `<div class="st-rows">${c.rows.map(([k, v]) => `<div class="kv"><span>${U.esc(k)}</span><b>${U.esc(v)}</b></div>`).join('')}</div>
          <div class="st-actions"><button class="st-btn" data-act="moment-share">${window.Icon('external', 17)}공유하기</button><button class="st-btn ghost" data-act="moment-copy">${window.Icon('share', 17)}텍스트 복사</button></div>`;
      }
      return `<section class="st-card ${i === 0 ? 'on' : ''}" data-i="${i}">
        <div class="st-pill">${window.Icon('sparkles', 15)}${U.esc(c.label)}</div>
        ${cover}
        <h1 class="st-title">${U.esc(c.title)}</h1>
        ${c.sub ? `<div class="st-sub">${U.esc(c.sub)}</div>` : ''}
        ${c.meta ? `<div class="st-meta">${U.esc(c.meta)}</div>` : ''}
        ${body}
      </section>`;
    };

    el.innerHTML = `<div class="story" id="story">
      <div class="st-bg" id="st-bg" style="${cards[0].cover ? `background-image:url('${U.attr(API.hiResSoft(cards[0].cover))}')` : ''}"></div>
      <div class="st-veil"></div>
      <div class="st-shell">
        <div class="st-top">
          <div class="st-progress">${cards.map((_, i) => `<i class="${i === 0 ? 'on' : ''}"><b></b></i>`).join('')}</div>
          <div class="st-head"><span>${monthTitle} · Moment</span><button class="icon-btn" data-act="close-moment" aria-label="닫기">${window.Icon('close', 22)}</button></div>
        </div>
        <div class="st-stage" id="st-stage">${cards.map(cardHtml).join('')}</div>
        <div class="st-foot"><button class="linkbtn" data-act="close-moment" style="color:rgba(255,255,255,.7)">${window.Icon('chevronDown', 16)} 닫기</button><span>위로 스와이프하여 다음 보기</span></div>
      </div>
    </div>`;

    wireMoment(el, cards);

    // the artist portrait arrives after the story is on screen; swap it in when it does
    const artistCard = cards.find((c) => c.kind === 'artist');
    if (artistCard && artistCard.title) {
      const monthCovers = m.tracks.slice(0, 8)
        .map((t) => ({ artist: t.artist, title: t.title, thumbnail: t.thumb }))
        .filter((t) => t.thumbnail);
      API.artistImage(artistCard.title, monthCovers, { size: 1000 }).then((url) => {
        if (!url) return;
        artistCard.photo = url;
        artistCard.cover = url;
        const node = el.querySelector('#st-cover-artist');
        if (!node || !node.isConnected) return;
        node.classList.remove('plain');
        node.innerHTML = `<img src="${U.attr(url)}" alt="" onerror="__imgFallback(this)">`;
      }).catch(() => {});
    }
  };

  function wireMoment(el, cards) {
    const stage = el.querySelector('#st-stage');
    const bg = el.querySelector('#st-bg');
    const bars = Array.from(el.querySelectorAll('.st-progress i'));
    const nodes = Array.from(el.querySelectorAll('.st-card'));
    const audio = new Audio();
    audio.loop = true; audio.volume = 0.5; audio.preload = 'auto';
    let idx = -1, timer = null, touchY = 0, dead = false;
    const previewCache = {};

    async function previewFor(card) {
      if (!card || !card.track || !card.track.title) return null;
      const key = card.track.title + '|' + card.track.artist;
      if (key in previewCache) return previewCache[key];
      previewCache[key] = null;
      try {
        const hit = await API.itunes.search(`${card.track.title} ${card.track.artist}`.trim(), { limit: 3 });
        const best = (hit || []).find((t) => t.preview && t.title) || null;
        previewCache[key] = best ? best.preview : null;
      } catch {}
      return previewCache[key];
    }

    function music(card) {
      previewFor(card).then((src) => {
        if (dead) return;
        if (!src) return;               // keep the previous bed playing
        if (audio.src === src && !audio.paused) return;
        audio.src = src;
        audio.play().catch(() => {});
      });
    }

    function show(i) {
      if (dead) return;
      const n = cards.length;
      const next = (i + n) % n;
      if (next === idx) return;
      idx = next;
      nodes.forEach((n2, k) => n2.classList.toggle('on', k === idx));
      bars.forEach((b, k) => { b.classList.toggle('on', k === idx); b.classList.toggle('done', k < idx); b.querySelector('b').style.animationDuration = ''; });
      const c = cards[idx];
      if (c.cover) bg.style.backgroundImage = `url('${U.attr(API.hiResSoft(c.cover))}')`;
      const cur = bars[idx].querySelector('b');
      cur.style.transition = 'none'; cur.style.width = '0';
      // restart the bar animation
      requestAnimationFrame(() => { cur.style.transition = ''; cur.style.width = ''; });
      bars[idx].classList.add('on');
      music(c);
      clearTimeout(timer);
      timer = setTimeout(() => show(idx + 1), 7000);
    }

    function step(d) { show(idx + d); }
    el._momentStop = () => { dead = true; clearTimeout(timer); try { audio.pause(); } catch {} };
    function close() { el._momentStop(); if (location.hash.startsWith('#/moment')) (history.length > 1 ? history.back() : App.go('#/me')); }

    const onKey = (e) => {
      if (dead || !el.isConnected) return;
      if (e.code === 'ArrowRight') step(1);
      if (e.code === 'ArrowLeft') step(-1);
      if (e.code === 'Escape') close();
    };
    window.addEventListener('keydown', onKey);
    stage.addEventListener('click', (e) => {
      if (e.target.closest('[data-act]')) return;
      const box = stage.getBoundingClientRect();
      const x = e.clientX - box.left;
      step(x < box.width * 0.3 ? -1 : 1);
    });
    stage.addEventListener('touchstart', (e) => { touchY = e.touches[0].clientY; }, { passive: true });
    stage.addEventListener('touchend', (e) => {
      const dy = touchY - e.changedTouches[0].clientY;
      if (Math.abs(dy) < 40) return;
      step(dy > 0 ? 1 : -1);
    }, { passive: true });
    el.addEventListener('velo:close-moment', close);
    setTimeout(() => el.querySelector('[data-act="close-moment"]'), 0);
    show(0);
  }

  Views.settings = async function (el) {
    const s = window.Settings.get();
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
      <h1 class="h1 mt12">설정</h1>

      <section class="sec" id="theme"><div class="sec-head"><h2 class="h2">테마 및 화면</h2></div>
        <div class="tabs-inline">${[['light', '라이트'], ['dark', '다크'], ['system', '시스템']].map(([k, l]) => `<button class="${s.theme === k ? 'on' : ''}" data-act="set-theme" data-v="${k}">${l}</button>`).join('')}</div>
        <div class="section-note">라이트는 순수 화이트 바탕에 #F5F5F7 카드, 다크는 딥 블랙과 차콜 카드입니다.</div>
      </section>

      <section class="sec" id="play"><div class="sec-head"><h2 class="h2">재생</h2></div>
        <div class="rows">
          ${toggleRow('자동 재생', '단골을 눌러도 추천 곡이 대기열을 채우고, 재생목록·믹스가 끝나면 이어서 틉니다', 'autoplay', s.autoplay)}
          ${toggleRow('미리듣기 폴백', '유튜브에서 재생할 수 없을 때 30초 미리듣기로 재생합니다', 'previewFallback', s.previewFallback)}
          ${toggleRow('직접 스트림(실험)', '유튜브 대신 워커가 받은 전체 음원을 그대로 재생합니다. 유튜브가 데이터센터 접속을 막는 동안에는 자동으로 유튜브 재생으로 돌아갑니다', 'directStream', s.directStream)}
          ${toggleRow('가사 번역', '가사를 한국어로 함께 보여 줍니다', 'translate', s.translate)}
          ${toggleRow('단어별 가사', '줄 안에서 단어가 시간에 맞춰 채워집니다', 'wordLyrics', s.wordLyrics)}
          <div class="kv"><span>가사 싱크 보정</span><b><button class="pill" data-act="lyric-offset-reset">곡별 보정 초기화</button></b></div>
          <div class="kv"><span>광고 차단 안내</span><b><button class="pill" data-act="adblock-tip">다시 보기</button></b></div>
        </div>
      </section>

      <section class="sec" id="connect"><div class="sec-head"><h2 class="h2">Velo Connect</h2></div>
        <div class="rows">
          ${toggleRow('Velo Connect', '같은 LK 계정의 폰·태블릿과 재생을 서로 보고 조종합니다', 'connect', s.connect)}
          ${toggleRow('미니 플레이어 표시', '다른 기기에서 재생 중일 때 하단 미니 플레이어 오른쪽에 Velo Connect를 붙입니다', 'connectHome', s.connectHome)}
        </div>
        ${connectStatus()}
      </section>

      <section class="sec" id="data"><div class="sec-head"><h2 class="h2">데이터 관리</h2></div>
        <div class="rows">
          <button class="row" data-act="wipe-history"><span class="ract" style="opacity:1">${window.Icon('clock')}</span><span class="rmain"><span class="rtitle">재생 기록·좋아요 지우기</span><span class="rsub">이 기기에서 지우고 LK 계정의 사본도 비웁니다</span></span></button>
          <button class="row" data-act="wipe-all"><span class="ract" style="opacity:1;color:var(--danger)">${window.Icon('trash')}</span><span class="rmain"><span class="rtitle" style="color:var(--danger)">보관함 전체 초기화</span><span class="rsub">재생목록까지 모두 지웁니다</span></span></button>
        </div>
        <div class="section-note">지운 내용은 되돌릴 수 없습니다. LK 계정에 연결되어 있으면 계정의 사본도 함께 비웁니다.</div>
      </section>

      <section class="sec"><div class="sec-head"><h2 class="h2">계정</h2></div>
        ${window.Sync.state().signedIn ? `<div class="kv"><span>${U.esc(window.Sync.state().email || '')}</span><b>연결됨</b></div><button class="btn ghost sm mt12" data-act="sign-out">로그아웃</button>`
        : `<button class="btn ghost sm" data-act="go" data-to="#/login">LK 계정 로그인</button>`}
      </section>

      <section class="sec"><div class="sec-head"><h2 class="h2">앱 정보</h2></div>
        <div class="kv"><span>버전</span><b>1.4.0 (web)</b></div>
        <div class="kv"><span>음원</span><b>iTunes 검색 · 유튜브 재생</b></div>
        <div class="kv"><span>가사</span><b>KuGou · Apple Music · NetEase · LRCLIB · lyrics.ovh</b></div>
        <div class="kv"><span>저작권</span><b>개인용</b></div>
        <div class="section-note">이 앱은 개인용입니다. 음원은 유튜브에서 재생하며, 곡 정보와 커버는 iTunes Search API에서 가져옵니다.</div>
      </section>
    </div>`;
  };

  function toggleRow(title, sub, key, on) {
    return `<div class="row" data-act="toggle" data-key="${key}" style="cursor:pointer"><span class="rmain"><span class="rtitle">${title}</span><span class="rsub">${sub}</span></span>
      <span class="switch ${on ? 'on' : ''}" style="width:46px;height:28px;border-radius:999px;background:${on ? 'var(--ink)' : 'var(--inset)'};position:relative;flex:none;transition:background .2s"><i style="position:absolute;top:3px;left:${on ? '21px' : '3px'};width:22px;height:22px;border-radius:50%;background:${on ? 'var(--bg)' : 'var(--muted-2)'};transition:left .2s"></i></span></div>`;
  }
  Views.toggleRow = toggleRow;

  // What Velo Connect is doing right now, under its two switches.
  function connectStatus() {
    const cy = window.Connect;
    const s = window.Sync ? window.Sync.state() : { signedIn: false };
    if (!cy) return '';
    const peer = cy.peer;
    const self = cy.self;
    return `<div class="kv"><span>이 기기</span><b>${U.esc(cy.deviceName())}${self ? ` · ${self.playing ? '재생 중' : '일시정지'}` : ' · 대기'}</b></div>
      <div class="kv"><span>다른 기기</span><b>${peer ? U.esc(peer.device || '다른 기기') + (peer.playing ? ' · 재생 중' : ' · 일시정지') : '없음'}</b></div>
      <div class="section-note">${s.signedIn
        ? '폰이나 태블릿에서 재생을 시작하면 하단 미니 플레이어 오른쪽에 Velo Connect가 붙고, 누르면 열리는 패널에서 재생·일시정지·이전·다음 곡과 재생 대기열을 바로 다룰 수 있습니다. 이 브라우저가 아무것도 트지 않을 때는 미니 플레이어 자체가 그 기기의 재생 바가 됩니다. 이 브라우저에서 트는 곡도 다른 기기에 보입니다.'
        : 'Velo Connect는 LK 계정으로 로그인해야 동작합니다. 계정 화면에서 로그인하면 폰·태블릿과 이어집니다.'}</div>`;
  }
})();
  Views.recap = window.Views.moment;
