/* ==========================================================================
   VeloMusic — landing page behaviour
   ========================================================================== */
(function () {
  'use strict';

  const $ = (s, r) => (r || document).querySelector(s);
  const $$ = (s, r) => Array.from((r || document).querySelectorAll(s));
  const clamp = (v, a, b) => Math.min(b, Math.max(a, v));
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  const fine = window.matchMedia('(hover:hover) and (pointer:fine)').matches;

  document.documentElement.classList.add('js');

  /* ---------------------------------------------------------------- hero */
  const hero = $('.hero');

  // split the headline into characters for a staggered rise
  (function splitHero() {
    $$('.ht-in').forEach((line) => {
      const frag = document.createDocumentFragment();
      const walk = (node, out) => {
        node.childNodes.forEach((n) => {
          if (n.nodeType === 3) {
            Array.from(n.textContent).forEach((c) => {
              const s = document.createElement('span');
              s.className = 'ch';
              s.textContent = c === ' ' ? '\u00a0' : c;
              out.appendChild(s);
            });
          } else if (n.nodeType === 1) {
            const clone = n.cloneNode(false);
            walk(n, clone);
            out.appendChild(clone);
          }
        });
      };
      walk(line, frag);
      line.replaceChildren(frag);
      $$('.ch', line).forEach((ch, i) => {
        ch.style.transitionDelay = (0.34 + i * 0.021).toFixed(3) + 's';
      });
    });
  })();

  requestAnimationFrame(() => {
    setTimeout(() => {
      hero.classList.add('is-in');
      hero.classList.add('in');
    }, 80);
  });

  // hero glow follows the pointer
  const glow = $('#heroGlow');
  if (glow && fine && !reduce) {
    hero.addEventListener('pointermove', (e) => {
      const r = hero.getBoundingClientRect();
      glow.style.setProperty('--gx', ((e.clientX - r.left) / r.width) * 100 + '%');
      glow.style.setProperty('--gy', ((e.clientY - r.top) / r.height) * 100 + '%');
    });
  }

  // 3D tilt on the hero stage
  const stage = $('[data-tilt]');
  if (stage && fine && !reduce) {
    let raf = 0, tx = 0, ty = 0, cx = 0, cy = 0, active = false;
    const loop = () => {
      cx += (tx - cx) * 0.08;
      cy += (ty - cy) * 0.08;
      stage.style.transform = 'rotateX(' + cy.toFixed(2) + 'deg) rotateY(' + cx.toFixed(2) + 'deg)';
      if (Math.abs(tx - cx) > 0.01 || Math.abs(ty - cy) > 0.01) raf = requestAnimationFrame(loop);
      else { raf = 0; if (!active) stage.style.transform = ''; }
    };
    hero.addEventListener('pointermove', (e) => {
      active = true;
      const r = stage.getBoundingClientRect();
      tx = ((e.clientX - r.left) / r.width - 0.5) * 9;
      ty = -((e.clientY - r.top) / r.height - 0.5) * 7;
      if (!raf) raf = requestAnimationFrame(loop);
    });
    hero.addEventListener('pointerleave', () => { active = false; tx = 0; ty = 0; if (!raf) raf = requestAnimationFrame(loop); });
  }

  /* --------------------------------------------------------- scroll spine */
  const nav = $('#nav');
  const progress = $('#progress');
  const toTop = $('#toTop');
  const word = $('.stage-word');
  let lastY = window.scrollY;
  let ticking = false;

  function onScroll() {
    const y = window.scrollY;
    const h = document.documentElement.scrollHeight - window.innerHeight;
    progress.style.transform = 'scaleX(' + (h > 0 ? clamp(y / h, 0, 1) : 0) + ')';

    nav.classList.toggle('is-scrolled', y > 24);
    if (!nav.classList.contains('is-open')) {
      if (y > 620 && y > lastY + 4) nav.classList.add('is-hidden');
      else if (y < lastY - 4 || y < 300) nav.classList.remove('is-hidden');
    }
    toTop.classList.toggle('is-on', y > window.innerHeight * 0.9);

    if (word && y < window.innerHeight * 1.2) {
      word.style.setProperty('--py', (y * 0.08).toFixed(1) + 'px');
      word.style.setProperty('--rot', (y * 0.012).toFixed(2) + 'deg');
    }
    lastY = y;
    ticking = false;
  }
  window.addEventListener('scroll', () => {
    if (!ticking) { ticking = true; requestAnimationFrame(onScroll); }
  }, { passive: true });
  onScroll();

  /* --------------------------------------------------------------- reveals */
  const revealEls = $$('.r');
  // stagger siblings inside a group
  $$('.hero-copy, .sec-head, .wide-grid, .dl-grid, .install, .chips').forEach((group) => {
    $$(':scope > .r', group).forEach((el, i) => {
      if (!el.style.getPropertyValue('--d')) el.style.setProperty('--d', (i * 0.07).toFixed(2) + 's');
    });
  });

  if ('IntersectionObserver' in window && !reduce) {
    const io = new IntersectionObserver((entries) => {
      entries.forEach((en) => {
        if (en.isIntersecting) {
          en.target.classList.add('in');
          io.unobserve(en.target);
        }
      });
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.12 });
    revealEls.forEach((el) => io.observe(el));
  } else {
    revealEls.forEach((el) => el.classList.add('in'));
  }

  // hairline in the section label grows when its header appears
  $$('.sec-label').forEach((el) => {
    if ('IntersectionObserver' in window && !reduce) {
      const o = new IntersectionObserver((es) => es.forEach((e) => { if (e.isIntersecting) { el.classList.add('in'); o.disconnect(); } }), { threshold: 0.6 });
      o.observe(el);
    } else el.classList.add('in');
  });

  /* ---------------------------------------------------------------- mobile nav */
  const toggle = $('#navToggle');
  const mobile = $('#navMobile');
  toggle.addEventListener('click', () => {
    const open = toggle.getAttribute('aria-expanded') === 'true';
    toggle.setAttribute('aria-expanded', String(!open));
    toggle.setAttribute('aria-label', open ? '메뉴 열기' : '메뉴 닫기');
    mobile.hidden = open;
    nav.classList.toggle('is-open', !open);
    nav.classList.remove('is-hidden');
  });
  $$('#navMobile a').forEach((a) => a.addEventListener('click', () => {
    mobile.hidden = true;
    toggle.setAttribute('aria-expanded', 'false');
    nav.classList.remove('is-open');
  }));

  /* ------------------------------------------------------- search mock (01) */
  const RESULTS = {
    music: [
      { c: 'c1', t: '새벽의 온도', s: 'EMMA · 새벽의 온도', d: '3:56' },
      { c: 'c2', t: 'Sunset Drive', s: 'EMMA · Sunset Drive', d: '2:48' },
      { c: 'c3', t: 'City Lights', s: 'NOAH · Night Walks', d: '3:21' }
    ],
    video: [
      { c: 'c1', t: '새벽의 온도 (Official Video)', s: 'EMMA', d: '3:58', b: 'MV' },
      { c: 'c3', t: '새벽의 온도 — 라이브 세션', s: 'EMMA', d: '4:12', b: 'LIVE' },
      { c: 'c2', t: 'Sunset Drive (Lyric Video)', s: 'EMMA', d: '2:52' }
    ],
    shorts: [
      { c: 'c1', t: '새벽의 온도 #shorts', s: 'EMMA', d: '0:28', b: 'SHORTS', v: true },
      { c: 'c2', t: 'Sunset Drive #shorts', s: 'EMMA', d: '0:19', b: 'SHORTS', v: true },
      { c: 'c4', t: 'City Lights #shorts', s: 'NOAH', d: '0:34', b: 'SHORTS', v: true }
    ],
    channel: [
      { c: 'round', t: 'EMMA', s: '아티스트 채널', d: '', r: true },
      { c: 'round', t: 'NOAH', s: '아티스트 채널', d: '', r: true },
      { c: 'round', t: 'VeloMusic Radio', s: '재생목록', d: '', r: true }
    ]
  };

  const results = $('#mockResults');
  const tabs = $('#mockTabs');

  function renderResults(key) {
    if (!results) return;
    results.innerHTML = '';
    (RESULTS[key] || []).forEach((row, i) => {
      const li = document.createElement('li');
      li.className = 'mock-row swap';
      li.style.animationDelay = (i * 55) + 'ms';
      const cover = document.createElement('span');
      cover.className = 'mock-cover ' + row.c + (row.v ? ' vert' : '');
      cover.textContent = row.r ? row.t.slice(0, 1) : '';
      const text = document.createElement('span');
      text.innerHTML = '<span class="mock-t"></span><span class="mock-s"></span>';
      text.firstChild.textContent = row.t;
      text.lastChild.textContent = row.s;
      const right = document.createElement('span');
      right.className = 'mock-r';
      right.innerHTML = (row.d ? '<span class="mock-dur">' + row.d + '</span>' : '') +
        '<span class="mock-play"><svg class="ico" aria-hidden="true"><use href="#i-' + (row.r ? 'arrow' : 'play') + '"/></svg></span>';
      li.append(cover, text, right);
      results.appendChild(li);
    });
  }
  if (tabs) {
    renderResults('music');
    tabs.addEventListener('click', (e) => {
      const btn = e.target.closest('button[data-tab]');
      if (!btn) return;
      $$('button', tabs).forEach((b) => b.setAttribute('aria-selected', String(b === btn)));
      renderResults(btn.dataset.tab);
    });
  }

  // query typing loop
  (function typeLoop() {
    const el = $('#mockQuery');
    if (!el || reduce) return;
    const words = ['새벽의 온도', 'Sunset Drive', 'City Lights'];
    let wi = 0, ci = 0, deleting = false, paused = 0, visible = false;
    const io = 'IntersectionObserver' in window
      ? new IntersectionObserver((es) => es.forEach((e) => { visible = e.isIntersecting; }), { threshold: 0.3 })
      : null;
    if (io) io.observe($('#features'));
    else visible = true;

    (function step() {
      if (!visible) { setTimeout(step, 700); return; }
      const target = words[wi];
      if (!deleting) {
        ci++;
        el.textContent = target.slice(0, ci);
        if (ci === target.length) { deleting = true; paused = 22; }
      } else if (paused > 0) {
        paused--;
      } else {
        ci--;
        el.textContent = target.slice(0, ci);
        if (ci === 0) { deleting = false; wi = (wi + 1) % words.length; paused = 6; }
      }
      setTimeout(step, paused > 0 ? 110 : deleting ? 46 : 105);
    })();
  })();

  /* ------------------------------------------------------- lyrics mock (02) */
  const LYRICS = [
    { en: 'City lights fade', ko: '도시의 불빛이 희미해지고' },
    { en: 'The sky turns violet', ko: '하늘은 보랏빛으로 물들어' },
    { en: "You and I, we're still here", ko: '너와 나, 우리는 여전히 여기 있어' },
    { en: 'Riding through the night', ko: '밤을 가르며 달려가' },
    { en: 'Nothing else matters', ko: '다른 건 아무것도 중요하지 않아' },
    { en: 'Just the sound of our hearts', ko: '우리 마음의 소리만이 들려' }
  ];

  const lyBody = $('#lyBody');
  const lyPlay = $('#lyPlay');
  const lyBar = $('#lyBar');
  const lyTr = $('#lyTr');
  let lyTime = 0, lyLast = 0, lyRaf = 0, lyPlaying = false, lyTotal = 0;
  const lyLines = [];
  const lyWords = [];

  if (lyBody) {
    const stack = document.createElement('div');
    stack.className = 'ly-stack';
    let t = 600;
    LYRICS.forEach((line, li) => {
      const el = document.createElement('div');
      el.className = 'ly-line';
      const en = document.createElement('p');
      en.className = 'ly-en';
      const words = line.en.split(' ');
      const gap = 2400 / Math.max(words.length, 1);
      words.forEach((w, wi) => {
        const s = document.createElement('span');
        s.className = 'w';
        s.textContent = w;
        const start = t + wi * gap;
        s.dataset.t = start;
        lyWords.push(s);
        en.appendChild(s);
        if (wi < words.length - 1) en.appendChild(document.createTextNode(' '));
      });
      const ko = document.createElement('p');
      ko.className = 'ly-ko';
      ko.textContent = line.ko;
      el.append(en, ko);
      stack.appendChild(el);
      lyLines.push(el);
      t += 2600;
    });
    lyBody.appendChild(stack);
    lyTotal = t + 600;

    const activeIndex = () => {
      let idx = 0;
      lyLines.forEach((line, i) => {
        if (lyTime >= Number(line.querySelector('.w').dataset.t)) idx = i;
      });
      return idx;
    };

    function draw() {
      lyWords.forEach((w) => {
        const on = lyTime >= Number(w.dataset.t);
        if (on !== w.classList.contains('on')) w.classList.toggle('on', on);
      });
      const ai = activeIndex();
      lyLines.forEach((line, i) => line.classList.toggle('is-active', i === ai));
      const line = lyLines[ai];
      if (line) {
        const target = line.offsetTop - (lyBody.clientHeight - line.offsetHeight) / 2;
        stack.style.transform = 'translateY(' + (-Math.max(0, target)).toFixed(1) + 'px)';
      }
      lyBar.style.width = clamp((lyTime / lyTotal) * 100, 0, 100) + '%';
    }

    function frame(now) {
      if (!lyPlaying) return;
      if (!lyLast) lyLast = now;
      lyTime += now - lyLast;
      lyLast = now;
      if (lyTime > lyTotal) {
        lyTime = 0;
        lyWords.forEach((w) => w.classList.remove('on'));
      }
      draw();
      lyRaf = requestAnimationFrame(frame);
    }

    function play() {
      lyPlaying = true;
      lyLast = 0;
      lyPlay.setAttribute('aria-pressed', 'true');
      lyPlay.setAttribute('aria-label', '가사 미리보기 일시정지');
      lyRaf = requestAnimationFrame(frame);
    }
    function pause() {
      lyPlaying = false;
      cancelAnimationFrame(lyRaf);
      lyPlay.setAttribute('aria-pressed', 'false');
      lyPlay.setAttribute('aria-label', '가사 미리보기 재생');
    }

    lyPlay.addEventListener('click', () => (lyPlaying ? pause() : play()));

    lyTr.addEventListener('click', () => {
      const on = lyTr.getAttribute('aria-pressed') === 'true';
      lyTr.setAttribute('aria-pressed', String(!on));
      lyTr.textContent = on ? '번역 OFF' : '번역 ON';
      lyBody.classList.toggle('no-tr', on);
    });

    // start when the panel is in view; pause when it leaves
    if ('IntersectionObserver' in window && !reduce) {
      const o = new IntersectionObserver((entries) => {
        entries.forEach((e) => {
          if (e.isIntersecting && e.intersectionRatio > 0.45) { if (!lyPlaying) play(); }
          else if (lyPlaying) pause();
        });
      }, { threshold: [0, 0.45, 0.9] });
      o.observe(lyBody.closest('.mock-lyrics'));
    } else {
      draw();
    }

    // keep the active line centred after reflow
    let rt;
    window.addEventListener('resize', () => {
      clearTimeout(rt);
      rt = setTimeout(draw, 180);
    });
  }

  /* --------------------------------------------------------- sync mock (03) */
  (function syncDemo() {
    const list = $('.sync-list');
    if (!list) return;
    const items = $$('li', list);
    let i = 0, timer = 0;
    function tick() {
      items.forEach((li, k) => li.classList.toggle('on', k <= i));
      i++;
      if (i > items.length) i = 0;
    }
    function start() {
      if (timer) return;
      tick();
      timer = setInterval(tick, 900);
    }
    if ('IntersectionObserver' in window && !reduce) {
      const o = new IntersectionObserver((es) => es.forEach((e) => {
        if (e.isIntersecting) start();
        else if (timer) { clearInterval(timer); timer = 0; }
      }), { threshold: 0.4 });
      o.observe(list);
    } else {
      items.forEach((li) => li.classList.add('on'));
    }
  })();

  /* ----------------------------------------------------------- eq mock (04) */
  (function eq() {
    const root = $('#eqMock');
    if (!root) return;
    const bands = $$('.eq-band', root);
    const readout = $('#eqReadout');
    const presets = $$('#eqPresets button');
    const wave = $('#eqWave');
    const values = bands.map(() => 0);
    let presetName = '기본';

    const gainOf = (band) => Number(band.dataset.gain || 0);

    function paint(band, gain, animate) {
      const g = clamp(Math.round(gain), -12, 12);
      band.dataset.gain = String(g);
      const p = ((12 - g) / 24) * 100;
      band.style.setProperty('--p', p.toFixed(2));
      $('.eq-val', band).textContent = (g > 0 ? '+' : '') + g;
      const track = $('.eq-track', band);
      track.setAttribute('aria-valuenow', String(g));
      if (!animate) track.querySelector('i').style.transition = 'none';
      else track.querySelector('i').style.transition = '';
      values[bands.indexOf(band)] = g;
      drawWave();
    }

    function drawWave() {
      if (!wave) return;
      const pts = [];
      const n = 46;
      for (let i = 0; i <= n; i++) {
        const x = (i / n) * 300;
        const bandIdx = Math.min(4, Math.floor((i / n) * 4.999));
        const g = values[bandIdx] || 0;
        const amp = clamp(9 + g * 0.85, 2, 20);
        const y = 23 - Math.sin((i / n) * Math.PI * 6.2) * amp * (0.55 + 0.45 * Math.sin((i / n) * Math.PI));
        pts.push(x.toFixed(1) + ',' + y.toFixed(1));
      }
      wave.setAttribute('points', pts.join(' '));
    }

    function readoutText() {
      const peak = values.reduce((a, b) => (Math.abs(b) > Math.abs(a) ? b : a), 0);
      readout.textContent = presetName + ' · ' + (peak === 0 ? '0 dB' : (peak > 0 ? '+' : '') + peak + ' dB');
    }

    bands.forEach((band) => {
      const track = $('.eq-track', band);
      const set = (clientY) => {
        const r = track.getBoundingClientRect();
        const ratio = clamp((clientY - r.top) / r.height, 0, 1);
        const g = 12 - ratio * 24;
        paint(band, g, false);
        presetName = '사용자 정의';
        presets.forEach((b) => b.classList.remove('is-on'));
        readoutText();
      };
      let dragging = false;
      track.addEventListener('pointerdown', (e) => {
        dragging = true;
        band.classList.add('is-drag');
        track.setPointerCapture(e.pointerId);
        set(e.clientY);
      });
      track.addEventListener('pointermove', (e) => { if (dragging) set(e.clientY); });
      const end = () => { dragging = false; band.classList.remove('is-drag'); $('.eq-track i', band).style.transition = ''; };
      track.addEventListener('pointerup', end);
      track.addEventListener('pointercancel', end);
      track.addEventListener('keydown', (e) => {
        let d = 0;
        if (e.key === 'ArrowUp') d = 1;
        else if (e.key === 'ArrowDown') d = -1;
        else if (e.key === 'Home') { paint(band, 0, true); return; }
        else return;
        e.preventDefault();
        paint(band, gainOf(band) + d, true);
        presetName = '사용자 정의';
        presets.forEach((b) => b.classList.remove('is-on'));
        readoutText();
      });
      paint(band, 0, true);
    });

    presets.forEach((btn) => {
      btn.addEventListener('click', () => {
        const [g, name] = [btn.dataset.preset.split(',').slice(0, 5), btn.dataset.preset.split(',')[5]];
        presets.forEach((b) => b.classList.toggle('is-on', b === btn));
        bands.forEach((band, i) => paint(band, Number(g[i]), true));
        presetName = name;
        readoutText();
      });
    });

    readoutText();
  })();

  /* ------------------------------------------------------------- rail (02) */
  const rail = $('#rail');
  if (rail) {
    const bar = $('#railBar');
    const prev = $('#railPrev');
    const next = $('#railNext');
    const step = () => {
      const item = $('.rail-item', rail);
      return item ? item.getBoundingClientRect().width + 26 : 300;
    };
    const update = () => {
      const max = rail.scrollWidth - rail.clientWidth;
      const ratio = max > 0 ? rail.scrollLeft / max : 0;
      const w = rail.clientWidth / rail.scrollWidth;
      bar.style.width = (w * 100).toFixed(2) + '%';
      bar.style.transform = 'translateX(' + (ratio * (100 / w - 100)).toFixed(2) + '%)';
    };
    rail.addEventListener('scroll', update, { passive: true });
    window.addEventListener('resize', update);
    update();
    prev.addEventListener('click', () => rail.scrollBy({ left: -step(), behavior: 'smooth' }));
    next.addEventListener('click', () => rail.scrollBy({ left: step(), behavior: 'smooth' }));
    rail.addEventListener('keydown', (e) => {
      if (e.key === 'ArrowRight') { e.preventDefault(); rail.scrollBy({ left: step(), behavior: 'smooth' }); }
      if (e.key === 'ArrowLeft') { e.preventDefault(); rail.scrollBy({ left: -step(), behavior: 'smooth' }); }
    });

    // drag to scroll
    if (fine) {
      let down = false, sx = 0, sl = 0, moved = 0;
      rail.addEventListener('pointerdown', (e) => {
        down = true; moved = 0; sx = e.clientX; sl = rail.scrollLeft;
        rail.classList.add('is-drag');
      });
      rail.addEventListener('pointermove', (e) => {
        if (!down) return;
        const dx = e.clientX - sx;
        moved = Math.abs(dx);
        rail.scrollLeft = sl - dx;
      });
      const up = () => { down = false; rail.classList.remove('is-drag'); };
      rail.addEventListener('pointerup', up);
      rail.addEventListener('pointerleave', up);
      rail.addEventListener('pointercancel', up);
      rail.addEventListener('click', (e) => { if (moved > 6) e.preventDefault(); }, true);
    }
  }

  /* ------------------------------------------------------- changelog (03) */
  const RELEASES = [
    {
      v: 'v2.14.5', date: '2026.12.12', time: '14:20', new: true,
      title: '프레임에서 한 일을 걷어낸 버전 · 재생 중에도 화면이 쉰다',
      tags: ['performance', 'stability'],
      bullets: [
        '재생 위치를 화면 본문이 composition에서 읽고 있었습니다. 노래가 재생되는 동안 플레이어·영상·가사 화면이 초당 60~120회 다시 그려졌고, 메인스레드가 한 프레임도 쉬지 못해 모든 터치가 늦게 답했습니다. 이제 위치는 Playhead 객체로 내려가고, 탐색 바는 자기 draw 단계에서, 시간 숫자는 1초 경계에서만 읽습니다.',
        '가사 활성 줄은 초당 1,800개의 글자 스팬을 새로 만들고 있었습니다. 활성 줄만, 33ms 단위로 다시 만들어 색이 흐르는 모양은 그대로 두고 비용만 줄였습니다.',
        '플레이어 배경(64dp·48dp)과 Loop 페이지(60dp·48dp)의 전체 화면 블러를 GPU가 다시 굽고 있었습니다. 곡이 바뀔 때 한 번 구운 그림을 확대해 그리도록 바꿔, 블러 패스가 프레임에서 사라졌습니다. 움직임(드리프트·호흡)은 그대로입니다.',
        '홈을 그릴 때 차트 캐시 파일을 6번 읽고 파싱했고, 재생 10초마다 라이브러리 전체를 다시 썼습니다. 캐시는 IO 레인+메모리로, 저장 주기는 30초로 옮겼고, 뒤에 있는 탭은 더 이상 라이브러리를 따라가지 않습니다.',
        '앱 전용 베이스라인 프로파일을 넣었습니다. 설치·업데이트 직후 앱의 클래스 383개·메서드 119개가 미리 컴파일된 상태로 시작합니다. 캔버스 영상은 기본으로 꺼졌고(설정에서 켜기), 이미지 페이드는 220ms에서 90ms로 짧아졌습니다.'
      ]
    },
    {
      v: 'v2.14.4', date: '2026.12.11', time: '22:20', new: false,
      title: '첫 화면이 먼저 · 검색은 한국 곡부터 · 라이브가 아닌 음원으로',
      tags: ['performance', 'appearance', 'stability'],
      bullets: [
        '앱을 켤 때 커튼이 로고의 시계(0.50x에서 1.16초)가 아니라 페이지가 준비된 순간(240ms)에 걷힙니다. 로고의 water flow는 그대로 그 위로 날아가 착지하고, 캐시된 홈은 학습 맵 파싱을 기다리지 않고 첫 코루틴에서 바로 올라갑니다.',
        '"곡 2개"의 원인은 같은 제목을 한 곡으로 접던 규칙이었습니다. 이제 제목+아티스트로 접고, YouTube Music 카탈로그(gl=KR)에서 이름이 정확한 곡이 목록 맨 앞에 옵니다 - rebels는 이세계아이돌 REBELS부터.',
        '체포하겠어가 라이브로 불러오던 문제: 공식 음원(Topic·카탈로그·Official Audio·유통사)을 공식 MV·아티스트 채널보다 먼저 고르고, 업로더의 원래 제목을 남겨 기억된 잘못된 매칭도 한 번 비우고 다시 정합니다. 하루하루 같은 곡은 태그·앨범명·가나로 일본어 번안을 걸러냅니다.',
        '상태바 아래에 뜨던 상단 바를 완전히 제거했고, 뒤에 있는 검색 탭이 키보드를 쥐지 않습니다. 플레이어 배경 블러는 프레임마다 다시 돌지 않도록 단계적으로 움직이며, 추천에서는 설정 스위치로 반주(Inst.)를 뺄 수 있습니다.'
      ]
    },
    {
      v: 'v2.14.3', date: '2026.12.11', time: '20:05', new: false,
      title: '상단 밴드가 페이지의 것 · 홈 맨 위에서 Velo Connect 카드가 잘리지 않음',
      tags: ['appearance', 'stability'],
      bullets: [
        '상단 블러 밴드의 세기가 앱 전체가 공유하는 숫자 하나였습니다. 탭 위에 열린 페이지가 마지막에 쓴 스크롤 값이 앞 페이지에 그대로 그려질 수 있어, 이제 페이지는 자기 이름으로만 읽기를 내놓고 셸이 앞에 둔 페이지의 읽기만 그립니다.',
        '밴드가 "목록이 조금이라도 움직였나"로 판정되던 것을 페이지 자신의 머리 행 기준으로 바꿨습니다. 홈은 [로고] Home 행이 화면에 있는 동안 세기가 0이라, 그 위에 있는 Velo Connect 카드의 윗부분이 밴드에 잘리지 않습니다.',
        '머리 행이 위로 사라진 뒤 44dp 동안 밴드가 부드럽게 차오르고, 블러·틴트·작은 제목이 모두 같은 세기로 함께 페이드 인합니다.'
      ]
    },
    {
      v: 'v2.14.2', date: '2026.12.11', time: '19:14', new: false,
      title: '탭을 버리지 않음 · 홈 첫 프레임 경량화',
      tags: ['performance', 'stability'],
      bullets: [
        '탭을 바꿀 때마다 홈을 처음부터 다시 그리던 AnimatedContent를 없애고, 한 번 연 탭은 컴포지션·스크롤·배너 상태를 유지한 채 앞에 있는 탭만 배치·드로우합니다.',
        '셸이 라이브러리 전체를 구독하던 것을 태블릿 레일과 블러 밴드 제목으로 분리하고, 홈은 배너+첫 선반만 첫 프레임에 그린 뒤 나머지 섹션을 다음 3프레임에 나눠 마운트합니다.',
        '나 -> 홈 전환이 여전히 느리다는 제보로 들어간 점검에서, 일시정지 이퀄라이저·커버 이미지 요청·홈 캐시 파일 쓰기·뒤 탭의 블러/백 제스처 간섭까지 함께 고쳤습니다.'
      ]
    },
    {
      v: 'v2.14.1', date: '2026.12.11', time: '16:40', new: false,
      title: '실시간 유리 블러 복구 · 처음 로딩 단축',
      tags: ['appearance', 'performance'],
      bullets: [
        '글래스 바의 실시간 후면 블러(Haze/RenderEffect)를 다시 기본으로 켰습니다. 2.14.0의 성능 수정(배너 settledPage, 재생 위치 재합성 제거, 정적 색장, 통계 백그라운드)은 그대로입니다. 설정 → 테마 및 화면 → 실시간 유리 블러로 끌 수 있습니다.',
        '처음 로딩이 느렸던 원인을 찾았습니다. 홈의 첫 네트워크 요청이 시작 로고의 착지 뒤에 있어서, 인트로(기본 0.50x, 약 1.62초)가 끝난 다음에야 요청이 나가고 있었습니다. 이제 앱이 뜨는 순간 요청이 시작해 인트로가 그 시간을 덮습니다.',
        '첫 화면을 막던 메인 스레드 파일 읽기를 옮겼습니다: library.json(재생 기록 최대 2000건), 재생 로그, 제목/공식음원 JSON, 홈 캐시. 읽기 전에 들어온 변경도 잃지 않습니다.',
        '빠른 시작에서는 홈을 로고가 머무는 동안 미리 조립해, 커튼이 걷힐 때 이미 차 있는 페이지가 보입니다.'
      ]
    },
    {
      v: 'v2.14.0', date: '2026.12.11', time: '10:05', new: false,
      title: '실시간 블러 기본 OFF · 배너·재생 중 버벅임 · 검색 누락 수정',
      tags: ['performance', 'search', 'stability'],
      bullets: [
        '글래스 바의 실시간 후면 블러(Haze/RenderEffect)를 기본으로 끄고 같은 모양의 프로스트 그라데이션으로 그립니다. 설정 → 테마 및 화면 → 실시간 유리 블러로 다시 켤 수 있습니다.',
        '배너가 손으로 넘길 때도 30초 자동 넘김 때도 홈 전체를 매 프레임 다시 그리지 않습니다(settledPage). 카드 배지 블러와 배너 뒤 매 프레임 76dp 블러도 정적 처리로 바꿨습니다.',
        '재생 위치가 1초마다 갱신돼도 셸과 목록 화면이 다시 그려지지 않도록, 화면이 구독하는 값을 곡·재생 여부로 좁혔습니다.',
        '음악 검색이 iTunes 스토어와 유튜브 뮤직 카탈로그를 동시에 물어, 스토어에 없던 곡(rebels → 이세계아이돌 REBELS, eldon의 Monster)이 결과에 나옵니다.',
        '유튜브 검색 결과의 공식 음원 게이트를 부정 게이트(무대·직캠·커버·반주·리액션만 제외)로 바꿔 정상 곡이 빠지지 않습니다.',
        '반주 마커의 단어 mr을 빼서 Mr. Brightside·Mr. Chu처럼 호칭 Mr.로 시작하는 곡이 검색에서 사라지지 않습니다.'
      ]
    },
    {
      v: 'v2.13.0', date: '2026.12.10', time: '17:20', new: false,
      title: 'Loop의 진짜 MV · 나 탭·탭 전환·재생/일시정지 느려짐 수정',
      tags: ['feature', 'stability', 'performance'],
      bullets: [
        'Loop가 정지 커버(공식 오디오·Topic 채널)인 곡에서 그 곡의 공식 뮤직비디오를 찾아 재생합니다. 무대·직캠·커버·리믹스·가사 영상과 다른 가수는 걸러 내고, 없으면 원래 음원으로 안전하게 남습니다.',
        '찾은 영상은 곡별로 기억해(없음도 3일) 스와이프마다 다시 검색하지 않고, 다음 2곡을 미리 해석해 넘길 때 끊김 없이 영상이 뜹니다.',
        '나 탭의 청취 통계(기록 925건)와 이번 달 요약을 메인 스레드에서 계산하던 것을 백그라운드와 캐시로 옮겼습니다.',
        '일시정지 앞의 480ms 볼륨 페이드를 없애고, 누른 프레임에 상태를 먼저 바꿔 재생/일시정지가 즉시 반응합니다.',
        '4초마다 대기열 전체를 파일로 쓰던 세션 저장과 10초마다의 기록 저장을 IO로 옮기고, 라이브러리 파일 잠금을 상태 잠금과 분리했습니다.',
        '스크롤마다 앱 전체를 재합성하던 상단 블러를 띠 안으로 옮기고, 글래스 블러·그레인을 가볍게 했으며 저메모리 기기에서는 반투명 프로스트로 그립니다.'
      ]
    },
    {
      v: 'v2.12.0', date: '2026.12.10', time: '12:40', new: false,
      title: '플레이리스트 더보기 · TOP 차트 복구 · 90년대 차트 · Moment CD 선반 · 한 줄 일기',
      tags: ['feature', 'design', 'library'],
      bullets: [
        '플레이리스트 오른쪽 위가 더보기가 되어 편집과 세부 정보(저장 일시·곡 수·길이·출처)를 담고, 선택은 아이콘 6개와 전체 선택/해제로 바뀌었습니다.',
        '홈의 TOP 100 차트가 다시 자리를 잡고, 저장한 차트는 저장 시각을 제목 밑에 작게 보여 주며 지금 차트로 갱신할 수 있습니다.',
        '과거 연도별 차트가 1990년까지 열리고, 10년대 → 연도 두 줄로 고릅니다.',
        'Moment Shelf가 CD판(중앙 홀·링·케이스)과 유리 선반으로 바뀌었습니다. 항목을 누르면 CD가 뽑히듯 나오고, 그 자리에서 한 줄 일기를 쓰고 고치고 지울 수 있습니다.',
        '월 칩 대신 기간·종류·아티스트·순서·일기 쓴 항목만을 고르는 필터 시트가 열립니다.',
        '태블릿의 2열 배너도 설정한 시간마다 저절로 넘어갑니다.'
      ]
    },
    {
      v: 'v2.11.0', date: '2026.12.10', time: '10:30', new: false,
      title: '추천 · 30곡 대기열 · Canvas · 튜토리얼 · 홈 새로 들어보기',
      tags: ['feature', 'design', 'stability'],
      bullets: [
        '빠르게 선택이 최근 들은 곡·좋아요한 곡·새 곡을 번갈아 섞고, 전체 보기에서 30곡까지 보여 줍니다.',
        '추천이 완청률·조기 스킵·최근 청취·감쇠를 반영합니다. 계속 넘긴 곡은 순위에서 내려갑니다.',
        '대기열이 항상 30곡을 유지하고, 다음 곡들을 백그라운드에서 미리 불러옵니다. 한 곡만 틀어도 대기열이 바로 채워집니다.',
        'Canvas가 배경이 아니라 커버 이미지 안을 꽉 채워 재생되고, 영상 화질 설정을 그대로 따릅니다.',
        '튜토리얼이 옆으로 넘어가고, 배터리 최적화 해제 페이지가 들어갔습니다.',
        '홈에 새로 들어보기(한 번도 듣지 않은 곡)가 생기고, 배너가 30초마다 자동으로 넘어갑니다(설정에서 끄기·시간 조절).'
      ]
    },
    {
      v: 'v1.6.3', date: '2026.12.06', time: '01:14',
      title: '보관함 개편 · 가사 · 추천 · 재생 안정화',
      tags: ['feature', 'lyrics', 'stability'],
      bullets: [
        '보관함을 전체 · 음악 · 유튜브 세 갈래로 나누고, 유튜브의 ‘나중에 볼 동영상’까지 계정에서 계속 맞춰 둡니다.',
        '재생 시작 직후 가끔 앱이 닫히던 원인(미디어 세션에 실리던 6MB 커버)을 고쳤습니다.',
        'KuGou 가사가 실제로 동작하고, krc 음절 타이밍까지 단어별로 사용합니다. 한글 가사가 음차보다 먼저입니다.',
        '자동 재생이 지금 곡의 관련 곡으로만 이어지고, 플레이리스트 커버는 곡 네 개의 2x2 조합으로 그립니다.'
      ]
    },
    {
      v: 'v1.6.2', date: '2026.12.05', time: '23:58',
      title: '403 복구 · 한국어 제목 · 가사 제공처',
      tags: ['stability', 'lyrics'],
      bullets: [
        '스트림이 403·410을 돌려주면 그 클라이언트를 즉시 버리고 다음 클라이언트로 넘어갑니다. 막힌 클라이언트는 15분 뒤로 미룹니다.',
        '미국 스토어에서 영어로 받은 제목을 트랙 ID로 한국 스토어에 다시 조회해 ‘내꺼 하는 법 / 아야츠노 유니’처럼 바꿉니다.',
        '가사 정보(i) 패널이 소스 목록이 되었습니다. Apple Music 가사를 추가하고, 소스별 단어별·줄별 상태를 표시합니다.'
      ]
    },
    {
      v: 'v1.6.1', date: '2026.12.05', time: '23:04',
      title: '스트림 재생 불가 긴급 수정',
      tags: ['stability'],
      bullets: [
        '홈 진입 프리페치가 곡 스트림 요청을 몰리게 해 유튜브가 거절하던 문제를 고쳤습니다. 요청 간 최소 400ms 간격을 둡니다.',
        '유튜브의 거절 응답을 구분해 한 번만 재시도하고, 45초 동안 요청을 아껴 안내 문구를 보여 줍니다.',
        '유튜브가 아직 스트림을 주는 visionOS 클라이언트를 폴백에 추가했습니다.'
      ]
    },
    {
      v: 'v1.6.0', date: '2026.12.05', time: '22:04',
      title: '전면 개편 — 더보기 시트 · 홈 · 통계',
      tags: ['feature', 'design', 'lyrics'],
      bullets: [
        '플레이어의 더보기가 블러 바텀 시트 하나로 정리되었습니다. 반복·셔플·저장·영상 보기가 한 자리에.',
        '가사 줄 간격을 54dp로 넓히고, 아직 시작하지 않은 단어는 흐린 색으로 고정해 박자에 맞춰 켭니다.',
        '홈에 히어로 믹스 캐러셀과 동그란 자주 듣는 아티스트, TOP 100 두 줄 차트를 넣었습니다.'
      ]
    },
    {
      v: 'v1.5.1', date: '2026.12.05', time: '20:19',
      title: '실행 크래시 긴급 수정',
      tags: ['stability'],
      bullets: [
        '화면 전체를 블러 소스로 감싸 자기 자신을 참조하던 구조가 첫 프레임에서 종료를 일으켰습니다.',
        '블러 소스를 스크롤 본문으로 한정하고, 커버의 재생 버튼을 소스 바깥으로 옮겼습니다. 블러는 그대로 동작합니다.',
        '저장소 초기화를 모두 감싸 설정을 읽지 못해도 라이트 테마로 시작합니다.'
      ]
    },
    {
      v: 'v1.5.0', date: '2026.12.05', time: '19:47',
      title: 'LK 계정 동기화 · 나 탭 · 청취 통계',
      tags: ['feature', 'design'],
      bullets: [
        'LK ID로 로그인하면 청취 기록·재생목록·좋아요·취향 프로필이 계정 한 행에 저장되고 기기끼리 맞춰집니다.',
        '하단 바가 홈·검색·보관함·유튜브·나 다섯 아이콘으로 바뀌고, 나 탭에 이번 달과 누적 통계, story형 Recap이 들어갔습니다.',
        '화면의 상자 그림자를 모두 걷어내고 헤어라인과 블러만 남겼습니다.'
      ]
    },
    {
      v: 'v1.4.1', date: '2026.12.05', time: '18:25',
      title: '실기기 버그 9종 수정',
      tags: ['stability', 'design'],
      bullets: [
        '태블릿에서 사이드바가 가로 공간을 다 차지해 본문이 0dp로 밀리던 흰 화면을 고쳤습니다.',
        '모든 곡의 가사가 늦게 뜨던 조회 구조를 두 DB 동시 조회로 바꿨습니다. 먼저 답한 쪽을 바로 보여 줍니다.',
        '직캠·라이브·음악방송 업로드를 원곡 후보에서 강하게 감점하고, 화면·소리가 분리된 영상도 병합해 재생합니다.'
      ]
    },
    {
      v: 'v1.4.0', date: '2026.12.05', time: '15:05',
      title: '3번 클린 매거진 디자인 전면 적용',
      tags: ['design', 'feature'],
      bullets: [
        '라이트가 기본이 되고, 다크 모드도 같은 레이아웃·여백·타이포를 유지합니다. 홈·검색·보관함·유튜브·설정을 다시 그렸습니다.',
        '태블릿 600dp 이상에서 사이드바 레일과 하단 통합 플레이어 바, 좌우 2단 플레이어를 씁니다.',
        '가사 스크롤을 프레임 보간으로 바꿔 줄 전환의 버벅임을 없앴습니다.'
      ]
    },
    {
      v: 'v1.3.1', date: '2026.12.05', time: '13:55',
      title: '가사 · 재생 안정성 · 플레이어 정리',
      tags: ['stability', 'lyrics', 'design'],
      bullets: [
        '음원 DB 검색 결과를 재생할 때 앱이 닫히던 문제를 고쳤습니다. 재생기 명령을 모두 감싸 불일치가 앱을 닫지 않습니다.',
        'iTunes 곡 → 유튜브 매칭을 웹 검색 1회로 먼저 시도하고, 다음 곡의 스트림과 앞부분을 미리 받아 둡니다.',
        '설정에 기기 이퀄라이저(프리셋 7종, 5밴드)와 베이스 부스트를 넣었습니다.'
      ]
    },
    {
      v: 'v1.3.0', date: '2026.12.05', time: '11:47',
      title: '검색 방식 선택 · 가사 번역 · 청취 통계',
      tags: ['feature', 'design', 'lyrics'],
      bullets: [
        '음원 DB(iTunes + 유튜브 매칭) · 유튜브 본체 · 유튜브 뮤직 중에서 음악 검색 방식을 고릅니다.',
        '줄 단위 한국어 번역을 무료 번역으로 붙이고 ON/OFF와 기기 캐시를 지원합니다.',
        '실제 재생 시간만 누적하는 청취 통계와 story형 Recap, 구독 채널·쇼츠가 들어왔습니다.'
      ]
    },
    {
      v: 'v1.2.0', date: '2026.12.04', time: '18:36',
      title: '새 아이콘 · 유튜브 로그인 · 채널 · 쇼츠',
      tags: ['feature', 'design'],
      bullets: [
        '크림 배경에 다크·보라 세 개 바를 얹은 새 아이콘과 어댑티브·모노크롬 레이어를 만들었습니다.',
        '유튜브 검색에 전체·영상·쇼츠·채널·재생목록 필터와 채널 페이지를 넣었습니다.',
        'MP3·MP4를 기기에 실제 파일로 저장하고, 새 버전 알림과 재생 기록 관리를 붙였습니다.'
      ]
    },
    {
      v: 'v1.1.3', date: '2026.12.04', time: '17:30',
      title: '전용 설정 화면 · 다크 모드',
      tags: ['design', 'feature'],
      bullets: [
        '홈·보관함의 톱니 버튼으로 여는 설정 화면을 만들고, 다크·라이트·시스템을 3단 세그먼트로 고릅니다.',
        '고화질 커버를 maxresdefault까지 올리고, 커버 한 장이 화면 전체 블러가 되도록 플레이어를 다시 만들었습니다.',
        '가사를 못 찾던 문제를 넓힌 길이 허용 범위와 제목 유사도로 고쳤습니다.'
      ]
    },
    {
      v: 'v1.1.2', date: '2026.12.04', time: '16:44',
      title: '하단 바 블러가 실제로 보이게',
      tags: ['design'],
      bullets: [
        '거의 불투명하던 유리 채움의 알파를 낮춰 뒤의 흐림이 실제로 비치게 했습니다.',
        '테마에 맞춰 다크는 흰빛, 라이트는 어두운 림의 테두리를 씁니다.',
        '스크롤 여백의 투명 픽셀이 블러를 약화시키지 않도록 캔버스 색을 함께 깔았습니다.'
      ]
    },
    {
      v: 'v1.1.1', date: '2026.12.04', time: '16:13',
      title: '실제 백드롭 블러 · 가사 싱크',
      tags: ['design', 'lyrics'],
      bullets: [
        '하단 캡슐 바·미니 플레이어·플레이어 버튼이 뒤 콘텐츠를 실제로 흐리게 만듭니다(API 31+).',
        '가사 싱크를 60fps로 보간하고, LRC 2·3자리 소수와 다중 타임스탬프, offset 태그를 처리합니다.',
        '재생 캐시(512MB)와 다음 곡 프리페치, 인앱 업데이트를 붙였습니다.'
      ]
    },
    {
      v: 'v1.1.0', tag: false, date: '2026.12.04', time: '09:37',
      title: '애플 뮤직 스타일 음악 UI로 전면 개편',
      tags: ['design'],
      bullets: [
        '순수 블랙 캔버스 위 반투명 글래스 서피스, 플로팅 캡슐 탭 바와 미니 플레이어로 다시 그렸습니다.',
        '앨범아트에서 지배색을 뽑아 플레이어·가사·대기열 배경을 부드럽게 바꿉니다.',
        '미니 플레이어에서 풀스크린으로 스프링 확장, 아래로 드래그해 닫는 제스처를 넣었습니다.'
      ]
    },
    {
      v: 'v1.0.1', tag: false, date: '2026.12.04', time: '08:54',
      title: '재생이 안 되던 문제 수정',
      tags: ['stability'],
      bullets: [
        '클라이언트별로 맞는 User-Agent와 헤더를 보내고, Android VR 클라이언트를 최우선으로 두었습니다.',
        '서명만 있는 스트림을 재생 가능으로 오판하지 않고, 403이 나면 다른 클라이언트로 다시 시도합니다.',
        '재생 오류 메시지가 즉시 지워지던 상태 갱신 순서를 고쳤습니다.'
      ]
    },
    {
      v: 'v1.0.0', tag: false, date: '2026.12.04', time: '01:18',
      title: '첫 배포',
      tags: ['feature'],
      bullets: [
        '유튜브 오디오·영상 재생, 유튜브 뮤직 차트와 검색, 백그라운드 재생과 PIP를 담았습니다.',
        'LRCLIB와 유튜브 자막에서 단어 타임스탬프를 읽어 단어별로 흐르는 가사를 만들었습니다.',
        '보관함·오프라인 저장·라이브 통합 테스트 15/15까지 갖춘 첫 서명 APK였습니다.'
      ]
    }
  ];

  const timeline = $('#timeline');
  const chips = $('#chips');
  const FILTERS = { all: '전체', feature: '기능', design: '디자인', stability: '안정화', lyrics: '가사' };

  if (timeline) {
    const frag = document.createDocumentFragment();
    RELEASES.forEach((rel) => {
      const li = document.createElement('li');
      li.className = 'rel';
      li.dataset.tags = rel.tags.join(' ');
      const left = document.createElement('div');
      left.className = 'rel-left';
      left.innerHTML =
        '<div class="rel-v">' + rel.v + (rel.new ? ' <span class="tag is-new">최신</span>' : '') + '</div>' +
        '<div class="rel-meta"><span>' + rel.date + '</span><span>' + rel.time + '</span></div>';
      const body = document.createElement('div');
      body.className = 'rel-body';
      body.innerHTML = '<div class="rel-head"><h4></h4></div>';
      body.querySelector('h4').textContent = rel.title;
      const ul = document.createElement('ul');
      ul.className = 'rel-bullets';
      rel.bullets.forEach((b) => {
        const item = document.createElement('li');
        item.textContent = b;
        ul.appendChild(item);
      });
      const a = document.createElement('a');
      a.className = 'rel-link';
      a.href = rel.tag === false
        ? 'https://github.com/helpaboutflux-cpu/velomusic/releases'
        : 'https://github.com/helpaboutflux-cpu/velomusic/releases/tag/' + rel.v;
      a.target = '_blank';
      a.rel = 'noopener';
      a.innerHTML = (rel.tag === false ? '릴리스 목록' : '릴리스 노트') + ' <svg class="ico" aria-hidden="true"><use href="#i-arrow"/></svg>';
      body.append(ul, a);
      li.append(left, body);
      frag.appendChild(li);
    });
    timeline.appendChild(frag);

    // counts on the filter chips
    if (chips) {
      $$('.chip', chips).forEach((chip) => {
        const f = chip.dataset.filter;
        const n = f === 'all' ? RELEASES.length : RELEASES.filter((r) => r.tags.includes(f)).length;
        chip.querySelector('em').textContent = String(n);
      });

      chips.addEventListener('click', (e) => {
        const btn = e.target.closest('.chip');
        if (!btn) return;
        const f = btn.dataset.filter;
        $$('.chip', chips).forEach((c) => c.classList.toggle('is-on', c === btn));

        const items = $$('.rel', timeline);
        const first = new Map();
        items.forEach((el) => {
          if (!el.classList.contains('is-hidden')) first.set(el, el.getBoundingClientRect().top);
        });

        items.forEach((el) => {
          const show = f === 'all' || el.dataset.tags.split(' ').includes(f);
          el.classList.toggle('is-hidden', !show);
        });

        if (!reduce) {
          items.forEach((el) => {
            if (el.classList.contains('is-hidden')) return;
            const from = first.get(el);
            if (from == null) {
              el.animate(
                [{ opacity: 0, transform: 'translateY(10px)' }, { opacity: 1, transform: 'none' }],
                { duration: 420, easing: 'cubic-bezier(.16,1,.3,1)' }
              );
              return;
            }
            const to = el.getBoundingClientRect().top;
            const dy = from - to;
            if (Math.abs(dy) > 1) {
              el.animate(
                [{ transform: 'translateY(' + dy + 'px)' }, { transform: 'none' }],
                { duration: 520, easing: 'cubic-bezier(.16,1,.3,1)' }
              );
            }
          });
        }
      });
    }
  }
})();
