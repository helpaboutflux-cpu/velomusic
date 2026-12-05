/* Small helpers shared by every view. */
(function () {
  const U = {};
  U.$ = (s, r) => (r || document).querySelector(s);
  U.$$ = (s, r) => Array.from((r || document).querySelectorAll(s));
  U.el = (tag, cls, html) => { const n = document.createElement(tag); if (cls) n.className = cls; if (html != null) n.innerHTML = html; return n; };
  U.esc = (s) => String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  U.attr = (s) => U.esc(s).replace(/`/g, '&#96;');
  U.uid = (n) => { const a = new Uint8Array(8); crypto.getRandomValues(a); return Array.from(a).map((x) => x.toString(16).padStart(2, '0')).join('').slice(0, n || 12); };
  U.wait = (ms) => new Promise((r) => setTimeout(r, ms));
  U.debounce = (fn, ms) => { let t; return function (...a) { clearTimeout(t); t = setTimeout(() => fn.apply(this, a), ms); }; };
  U.throttle = (fn, ms) => { let last = 0, t; return function (...a) { const now = Date.now(); if (now - last >= ms) { last = now; fn.apply(this, a); } else { clearTimeout(t); t = setTimeout(() => { last = Date.now(); fn.apply(this, a); }, ms - (now - last)); } }; };
  U.clamp = (v, a, b) => Math.max(a, Math.min(b, v));
  U.time = (sec) => { sec = Math.max(0, Math.floor(Number(sec) || 0)); const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60; return h ? `${h}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}` : m + ':' + String(s).padStart(2, '0'); };
  U.duration = (sec) => { sec = Math.max(0, Math.floor(Number(sec) || 0)); const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60), s = sec % 60; return h ? `${h}시간 ${m}분` : `${m}분 ${String(s).padStart(2, '0')}초`; };
  U.ago = (ms) => {
    if (!ms) return '아직';
    const d = Date.now() - ms;
    if (d < 60e3) return '방금';
    if (d < 3600e3) return Math.floor(d / 60e3) + '분 전';
    if (d < 86400e3) return Math.floor(d / 3600e3) + '시간 전';
    const dt = new Date(ms);
    return `${dt.getMonth() + 1}월 ${dt.getDate()}일 ${String(dt.getHours()).padStart(2, '0')}:${String(dt.getMinutes()).padStart(2, '0')}`;
  };
  U.dateKo = (ms) => { const d = new Date(ms); return `${d.getFullYear()}.${String(d.getMonth() + 1).padStart(2, '0')}.${String(d.getDate()).padStart(2, '0')}`; };
  U.num = (n) => Number(n || 0).toLocaleString('ko-KR');
  U.greeting = () => { const h = new Date().getHours(); if (h < 5) return '늦은 밤'; if (h < 11) return '좋은 아침'; if (h < 17) return '좋은 오후'; if (h < 21) return '좋은 저녁'; return '편안한 밤'; };
  U.hsla = (h, s, l, a) => `hsla(${h},${s}%,${l}%,${a == null ? 1 : a})`;

  // A stable pastel wash from any string — used when artwork is missing.
  U.hueOf = (str) => { let h = 0; const s = String(str || 'v'); for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) % 360; return h; };
  U.wash = (str, a) => { const h = U.hueOf(str); return `linear-gradient(135deg, ${U.hsla(h, 34, 82, a || .9)}, ${U.hsla((h + 40) % 360, 44, 72, a || .9)})`; };

  U.qs = (obj) => Object.entries(obj || {}).filter(([, v]) => v != null && v !== '').map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(v)).join('&');
  U.fromQuery = (str) => { const o = {}; new URLSearchParams(str || '').forEach((v, k) => { o[k] = v; }); return o; };

  // ---- toast ----
  let toastT;
  U.toast = (msg, ms) => {
    let n = document.getElementById('toast');
    if (!n) { n = document.createElement('div'); n.id = 'toast'; n.className = 'toast'; document.body.appendChild(n); }
    n.textContent = msg;
    requestAnimationFrame(() => n.classList.add('on'));
    clearTimeout(toastT);
    toastT = setTimeout(() => n.classList.remove('on'), ms || 2200);
  };

  // ---- sheet ----
  U.sheet = (opts) => {
    const layers = document.getElementById('layers');
    const wrap = U.el('div', 'sheet-wrap');
    wrap.innerHTML = `<div class="sheet-scrim" data-close></div>
      <div class="sheet" role="dialog" aria-modal="true" aria-label="${U.attr(opts.title || '메뉴')}">
        <div class="grab"></div>${opts.title ? `<h3>${U.esc(opts.title)}</h3>` : ''}${opts.sub ? `<div class="sheet-sub">${opts.sub}</div>` : ''}
        <div class="sheet-body"></div></div>`;
    const body = U.$('.sheet-body', wrap);
    if (typeof opts.body === 'string') body.innerHTML = opts.body; else if (opts.body) body.appendChild(opts.body);
    const close = () => { wrap.remove(); document.removeEventListener('keydown', onKey); if (opts.onClose) opts.onClose(); };
    const onKey = (e) => { if (e.key === 'Escape') close(); };
    document.addEventListener('keydown', onKey);
    wrap.addEventListener('click', (e) => { if (e.target.closest('[data-close]')) close(); });
    layers.appendChild(wrap);
    if (opts.onMount) opts.onMount(body, close);
    return { close, el: wrap, body };
  };

  // ---- theme ----
  U.applyTheme = (mode) => {
    const mql = window.matchMedia('(prefers-color-scheme: dark)');
    const resolve = () => (mode === 'system' ? (mql.matches ? 'dark' : 'light') : (mode || 'light'));
    document.documentElement.setAttribute('data-theme', resolve());
    const meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', resolve() === 'dark' ? '#0a0a0e' : '#ffffff');
    return resolve();
  };

  U.copy = async (text) => {
    try { await navigator.clipboard.writeText(text); return true; } catch { return false; }
  };

  // friendly error text for network failures
  U.netErr = (e) => {
    const m = String(e && e.message || e || '');
    if (/Failed to fetch|NetworkError|Load failed|network/i.test(m)) return '네트워크에 연결하지 못했습니다';
    return m || '알 수 없는 오류';
  };

  U.withTimeout = (p, ms, label) => Promise.race([
    p,
    new Promise((_, rej) => setTimeout(() => rej(new Error((label || '요청') + ' 시간 초과')), ms)),
  ]);

  window.U = U;
})();
