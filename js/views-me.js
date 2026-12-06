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
        <div class="sec-head"><h2 class="h2">${monthName(now)} 기록<small>이번 달에 실제로 남은 기록</small></h2><button class="linkbtn" data-act="go" data-to="#/recap">Recap ${window.Icon('chevron')}</button></div>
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
        <div class="sec-head"><h2 class="h2">Moment</h2><button class="linkbtn" data-act="go" data-to="#/moment">오늘의 순간 ${window.Icon('chevron')}</button></div>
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
          <button class="row" data-act="go" data-to="#/settings"><span class="ract" style="opacity:1">${window.Icon('trash')}</span><span class="rmain"><span class="rtitle">데이터 관리</span><span class="rsub">재생 기록·좋아요 지우기</span></span><span class="rtime">${window.Icon('chevron')}</span></button>
        </div>
      </section>

      <section class="sec">
        <div class="sec-head"><h2 class="h2">앱 정보</h2></div>
        <div class="kv"><span>버전</span><b>VeloMusic Web 1.0.0</b></div>
        <div class="kv"><span>재생 엔진</span><b>유튜브 IFrame · 직접 스트림</b></div>
        <div class="kv"><span>계정</span><b>LK ID (soft-hub)</b></div>
        <div class="kv"><span>안드로이드 앱</span><b>v1.6.3과 같은 기록 형식</b></div>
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
    return ({ home: '홈', search: '검색', top100: 'TOP 100', queue: '대기열', youtube: '유튜브', playlist: '재생목록', library: '보관함', radio: '자동 추천', recap: 'Recap', other: '기타' })[k] || '기타';
  }

  Views.recap = async function (el) {
    const st = window.Store.state;
    const now = new Date();
    const events = st.playEvents.filter((e) => inMonth(e.startedAt, now));
    const stats = window.Store.stats();
    const ms = events.reduce((s, e) => s + (e.listenedMs || 0), 0);
    const tracks = new Set(events.map((e) => e.trackId || e.title)).size;
    const likes = Object.entries(st.likedTimes || {}).filter(([, at]) => inMonth(at, now)).length;
    const topArtist = stats.topArtists[0];
    const topTrack = stats.topTracks[0];
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
      <h1 class="h1 mt12">Recap</h1>
      <div class="moment mt20" style="padding:26px">
        <div class="mwash" style="background:${topTrack && topTrack.thumb ? `url('${U.attr(topTrack.thumb)}') center/cover` : U.wash('recap')}"></div>
        <div class="eyebrow">${monthName(now)}</div>
        <h2 class="h2 mt8" style="font-size:26px">${events.length ? `${U.num(Math.round(ms / 60000))}분, ${tracks}곡` : '이번 달은 아직 조용합니다'}</h2>
        <div class="sub mt8">${events.length ? `가장 많이 들은 아티스트 ${U.esc(topArtist ? topArtist[0] : '—')}` : '한 곡만 들어도 여기에 남습니다'}</div>
        <div class="list">
          ${topArtist ? `<div class="mi">${window.Icon('user', 16)} ${U.esc(topArtist[0])} · ${U.num(Math.round(topArtist[1] / 60000))}분</div>` : ''}
          ${topTrack ? `<div class="mi">${window.Icon('music', 16)} ${U.esc(topTrack.title)} · ${topTrack.count}회</div>` : ''}
          <div class="mi">${window.Icon('heart', 16)} 좋아요 ${likes}곡</div>
          <div class="mi">${window.Icon('clock', 16)} 연속 ${stats.streak}일</div>
        </div>
      </div>
      <div style="display:flex;gap:8px;margin-top:16px">
        <button class="btn ghost sm" data-act="recap-play">이번 달 다시 듣기</button>
        <button class="btn ghost sm" data-act="recap-copy">텍스트 복사</button>
      </div>
    </div>`;
  };

  Views.moment = async function (el) {
    const st = window.Store.state;
    const today = new Date().toDateString();
    const evs = st.playEvents.filter((e) => new Date(e.startedAt).toDateString() === today);
    const tracks = [];
    const seen = new Set();
    evs.forEach((e) => { if (!seen.has(e.title)) { seen.add(e.title); tracks.push(e); } });
    const ms = evs.reduce((s, e) => s + (e.listenedMs || 0), 0);
    el.innerHTML = `<div class="page"><button class="linkbtn" data-act="back">${window.Icon('arrowLeft')}나</button>
      <h1 class="h1 mt12">Moment</h1><div class="sub mt8">오늘 하루의 기록</div>
      <div class="moment mt20" style="padding:26px">
        <div class="mwash" style="background:${tracks[0] && tracks[0].thumbnail ? `url('${U.attr(tracks[0].thumbnail)}') center/cover` : U.wash('moment')}"></div>
        <div class="eyebrow">${new Date().getMonth() + 1}월 ${new Date().getDate()}일 · ${U.greeting()}</div>
        <h2 class="h2 mt8" style="font-size:26px">${evs.length ? `${tracks.length}곡, ${U.num(Math.round(ms / 60000))}분` : '아직 오늘의 소리가 없습니다'}</h2>
        <div class="list">${tracks.slice(0, 6).map((e) => `<div class="mi">${UI.art(e.thumbnail, { style: 'width:34px;height:34px' })}<div style="min-width:0"><b style="display:block;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">${U.esc(e.title)}</b><span class="tiny">${U.esc(e.artist)}</span></div></div>`).join('')}</div>
      </div>
      ${evs.length ? `<div style="display:flex;gap:8px;margin-top:16px"><button class="btn sm" data-act="moment-share">공유하기</button><button class="btn ghost sm" data-act="moment-copy">텍스트 복사</button></div>` : ''}
    </div>`;
    el._moment = { evs, tracks, ms };
  };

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
          ${toggleRow('자동 재생', '대기열이 끝나면 지금 곡과 비슷한 곡을 이어서 틉니다', 'autoplay', s.autoplay)}
          ${toggleRow('미리듣기 폴백', '유튜브에서 재생할 수 없을 때 30초 미리듣기로 재생합니다', 'previewFallback', s.previewFallback)}
          ${toggleRow('직접 스트림(실험)', '유튜브 대신 워커가 받은 전체 음원을 그대로 재생합니다. 유튜브가 데이터센터 접속을 막는 동안에는 자동으로 유튜브 재생으로 돌아갑니다', 'directStream', s.directStream)}
          ${toggleRow('가사 번역', '가사를 한국어로 함께 보여 줍니다', 'translate', s.translate)}
          ${toggleRow('단어별 가사', '줄 안에서 단어가 시간에 맞춰 채워집니다', 'wordLyrics', s.wordLyrics)}
          <div class="kv"><span>가사 싱크 보정</span><b><button class="pill" data-act="lyric-offset-reset">곡별 보정 초기화</button></b></div>
        </div>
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
        <div class="kv"><span>버전</span><b>1.0.0 (web)</b></div>
        <div class="kv"><span>음원</span><b>iTunes 검색 · 유튜브 재생</b></div>
        <div class="kv"><span>가사</span><b>LRCLIB · lyrics.ovh · NetEase</b></div>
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
})();
