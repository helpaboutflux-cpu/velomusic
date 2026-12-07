/* Inline SVG icon set (stroke 1.8, 24 grid) — no emoji, no external assets. */
(function () {
  const P = {
    home: '<path d="M3.6 10.6 12 4l8.4 6.6V19a1.4 1.4 0 0 1-1.4 1.4h-4.2v-5.6H9.2v5.6H5A1.4 1.4 0 0 1 3.6 19z"/>',
    search: '<circle cx="10.8" cy="10.8" r="6.3"/><path d="m15.4 15.4 4.4 4.4"/>',
    library: '<path d="M4.5 4.8v14.4M9 4.8v14.4"/><rect x="12.6" y="4.8" width="7" height="14.4" rx="1.6"/>',
    youtube: '<rect x="2.8" y="6" width="18.4" height="12" rx="3.4"/><path d="M10.4 9.6v4.8l4.2-2.4z" fill="currentColor" stroke="none"/>',
    me: '<circle cx="12" cy="8.4" r="3.6"/><path d="M4.8 20c.8-3.6 3.7-5.6 7.2-5.6s6.4 2 7.2 5.6"/>',
    play: '<path d="M7.4 4.8 19 12 7.4 19.2z" fill="currentColor" stroke="none"/>',
    pause: '<rect x="6.6" y="5" width="3.9" height="14" rx="1.2" fill="currentColor" stroke="none"/><rect x="13.5" y="5" width="3.9" height="14" rx="1.2" fill="currentColor" stroke="none"/>',
    next: '<path d="M6 5.6 15 12 6 18.4z" fill="currentColor" stroke="none"/><rect x="16.6" y="5" width="2.6" height="14" rx="1.2" fill="currentColor" stroke="none"/>',
    prev: '<path d="M18 5.6 9 12l9 6.4z" fill="currentColor" stroke="none"/><rect x="4.8" y="5" width="2.6" height="14" rx="1.2" fill="currentColor" stroke="none"/>',
    heart: '<path d="M12 20s-7.4-4.5-7.4-9.6A4.1 4.1 0 0 1 12 7.6a4.1 4.1 0 0 1 7.4 2.8C19.4 15.5 12 20 12 20z"/>',
    heartFill: '<path d="M12 20s-7.4-4.5-7.4-9.6A4.1 4.1 0 0 1 12 7.6a4.1 4.1 0 0 1 7.4 2.8C19.4 15.5 12 20 12 20z" fill="currentColor"/>',
    dots: '<circle cx="5.5" cy="12" r="1.5" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.5" fill="currentColor" stroke="none"/><circle cx="18.5" cy="12" r="1.5" fill="currentColor" stroke="none"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    close: '<path d="m6 6 12 12M18 6 6 18"/>',
    chevron: '<path d="m9 5 7 7-7 7"/>',
    chevronDown: '<path d="m5 9 7 7 7-7"/>',
    arrowLeft: '<path d="M20 12H4m0 0 6-6m-6 6 6 6"/>',
    queue: '<path d="M4 7h11M4 12h11M4 17h7"/><path d="M17.2 17.4a2.4 2.4 0 1 0 2.4-2.4V6.4l-4 1"/>',
    lyrics: '<path d="M4.5 5.5h15v11h-8l-4.5 3.4v-3.4h-2.5z"/><path d="M8.5 9.4h7M8.5 12.6h4.5"/>',
    shuffle: '<path d="M4 7h3.2c1.3 0 2.4.7 3.1 1.8l3.4 5.4c.7 1.1 1.8 1.8 3.1 1.8H20"/><path d="m17.4 13.4 2.6 2.6-2.6 2.6"/><path d="M4 17h3.2c1.3 0 2.4-.7 3.1-1.8"/><path d="M13.7 9.8c.7-1.1 1.8-1.8 3.1-1.8H20"/><path d="m17.4 5.4 2.6 2.6-2.6 2.6"/>',
    repeat: '<path d="M4 9.5A4.5 4.5 0 0 1 8.5 5h9.2m0 0-3-3m3 3-3 3"/><path d="M20 14.5A4.5 4.5 0 0 1 15.5 19H6.3m0 0 3 3m-3-3 3-3"/>',
    repeatOne: '<path d="M4 9.5A4.5 4.5 0 0 1 8.5 5h9.2m0 0-3-3m3 3-3 3"/><path d="M20 14.5A4.5 4.5 0 0 1 15.5 19H6.3m0 0 3 3m-3-3 3-3"/><path d="M11.4 10.2h1.2v4.2" stroke-width="1.6"/>',
    volume: '<path d="M4 9.5h3.2L12 5.6v12.8L7.2 14.5H4z"/><path d="M15.6 9a4.2 4.2 0 0 1 0 6"/><path d="M18 6.6a7.6 7.6 0 0 1 0 10.8"/>',
    volumeOff: '<path d="M4 9.5h3.2L12 5.6v12.8L7.2 14.5H4z"/><path d="m16 9.5 5 5m0-5-5 5"/>',
    settings: '<circle cx="12" cy="12" r="3.2"/><path d="M19.3 14.4a1.6 1.6 0 0 0 .3 1.8l.1.1a1.9 1.9 0 1 1-2.7 2.7l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5v.2a1.9 1.9 0 1 1-3.8 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a1.9 1.9 0 1 1-2.7-2.7l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H4a1.9 1.9 0 1 1 0-3.8h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a1.9 1.9 0 1 1 2.7-2.7l.1.1a1.6 1.6 0 0 0 1.8.3H10a1.6 1.6 0 0 0 1-1.5V4a1.9 1.9 0 1 1 3.8 0v.1a1.6 1.6 0 0 0 1 1.5 1.6 1.6 0 0 0 1.8-.3l.1-.1a1.9 1.9 0 1 1 2.7 2.7l-.1.1a1.6 1.6 0 0 0-.3 1.8V10a1.6 1.6 0 0 0 1.5 1h.2a1.9 1.9 0 1 1 0 3.8h-.2a1.6 1.6 0 0 0-1.5 1z"/>',
    trash: '<path d="M4.5 7h15M9.5 7V4.8h5V7M6.6 7l.9 12.2h9l.9-12.2"/>',
    check: '<path d="m5 12.5 4.4 4.4L19 6.6"/>',
    download: '<path d="M12 4v10m0 0 4-4m-4 4-4-4"/><path d="M5 17.5V20h14v-2.5"/>',
    drag: '<circle cx="9" cy="6" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="6" r="1.3" fill="currentColor" stroke="none"/><circle cx="9" cy="12" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="12" r="1.3" fill="currentColor" stroke="none"/><circle cx="9" cy="18" r="1.3" fill="currentColor" stroke="none"/><circle cx="15" cy="18" r="1.3" fill="currentColor" stroke="none"/>',
    music: '<path d="M9 18.2a2.7 2.7 0 1 0 2.7-2.7V5.4l8-1.6v9.6"/><path d="M19.7 13.4a2.7 2.7 0 1 0 0 5.4 2.7 2.7 0 0 0 0-5.4z"/>',
    video: '<rect x="3" y="6" width="13" height="12" rx="2.6"/><path d="m16 10.6 4.6-2.6v8l-4.6-2.6z"/>',
    shorts: '<rect x="7" y="3" width="10" height="18" rx="4"/><path d="m10.6 9 4 3-4 3z"/>',
    clock: '<circle cx="12" cy="12" r="8"/><path d="M12 7.6V12l3 1.8"/>',
    sparkles: '<path d="M12 3.6 13.6 8l4.4 1.6-4.4 1.6L12 15.6 10.4 11.2 6 9.6 10.4 8z"/><path d="M18.5 15.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z"/>',
    user: '<circle cx="12" cy="8" r="3.4"/><path d="M5.2 19.6c.7-3.4 3.4-5.2 6.8-5.2s6.1 1.8 6.8 5.2"/>',
    logout: '<path d="M14 5.5H6.5v13H14"/><path d="M11 12h9m0 0-3.2-3.2M20 12l-3.2 3.2"/>',
    sync: '<path d="M19.4 9.2A7.8 7.8 0 0 0 5.4 8M4.6 14.8A7.8 7.8 0 0 0 18.6 16"/><path d="M19.6 4.6v4.6h-4.6M4.4 19.4v-4.6h4.6"/>',
    globe: '<circle cx="12" cy="12" r="8"/><path d="M4.4 12h15.2M12 4a13 13 0 0 1 0 16 13 13 0 0 1 0-16z"/>',
    image: '<rect x="3.5" y="4.5" width="17" height="15" rx="2.6"/><circle cx="9" cy="9.6" r="1.6"/><path d="m4.4 16.8 4.6-4.4 3.6 3.4 2.6-2.4 4.4 4"/>',
    list: '<path d="M8 6h12M8 12h12M8 18h12"/><circle cx="4.2" cy="6" r="1.1" fill="currentColor" stroke="none"/><circle cx="4.2" cy="12" r="1.1" fill="currentColor" stroke="none"/><circle cx="4.2" cy="18" r="1.1" fill="currentColor" stroke="none"/>',
    playCircle: '<circle cx="12" cy="12" r="8.4"/><path d="m10.2 8.8 5 3.2-5 3.2z" fill="currentColor" stroke="none"/>',
    more: '<path d="M4 9h16M4 15h16"/>',
    share: '<path d="M12 4v11"/><path d="m8 7.6 4-3.6 4 3.6"/><path d="M6 12v7h12v-7"/>',
    mic: '<rect x="9" y="4" width="6" height="11" rx="3"/><path d="M6 11.6a6 6 0 0 0 12 0M12 17.6V20"/>',
    filter: '<path d="M4 6h16M7 12h10M10 18h4"/>',
    external: '<path d="M14 4h6v6"/><path d="m20 4-9 9"/><path d="M18 14v5.4H4.6V6H10"/>',
    eye: '<path d="M2.8 12S6 6.4 12 6.4 21.2 12 21.2 12 18 17.6 12 17.6 2.8 12 2.8 12z"/><circle cx="12" cy="12" r="2.8"/>',
    waveform: '<path d="M3 10v4M6.5 7.5v9M10 4.5v15M13.5 8.5v7M17 6v12M20.5 9.5v5"/>',
    devices: '<rect x="2.8" y="4.8" width="12.6" height="9" rx="1.7"/><path d="M2.8 17.2h12.6"/><rect x="17.2" y="8.2" width="4" height="10.6" rx="1.3"/><path d="M18.6 16.6h1.2"/>',
  };
  window.Icon = function (name, size) {
    const p = P[name] || P.music;
    const s = size || 24;
    return `<svg viewBox="0 0 24 24" width="${s}" height="${s}" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${p}</svg>`;
  };
  window.BrandMark = function (size) {
    const s = size || 26;
    return `<svg viewBox="0 0 32 32" width="${s}" height="${s}" aria-hidden="true"><rect width="32" height="32" rx="9" fill="currentColor"/><path d="M10 8 L24 16 L10 24 Z" fill="var(--bg)"/><path d="M14 8v8" stroke="var(--bg)" stroke-width="1.6"/></svg>`;
  };
})();
