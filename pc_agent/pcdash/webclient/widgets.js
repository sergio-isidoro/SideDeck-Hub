/* Widgets of the web client: the same types as the Android app.
   Each type gives build(w, body, ctx) -> update(ctx), called a few times per second. */
'use strict';

const COLORS = 8;
const css = name => getComputedStyle(document.documentElement).getPropertyValue(name).trim();
/* ---------------------------------------------------------------- the colours of a widget
   0-7 the palette, 8 black, 9 white, 10-14 five custom colours kept with the dashboard (mode.palette, the same in every
   mode): changing one changes every widget that uses it (the PC's editor and the app read the same numbers) */
const PAL_FIXED = { 8: '#000000', 9: '#ffffff' };
function palNow() {
  const ms = (typeof S !== 'undefined' && S.modes) || [], a = typeof activeMode === 'function' ? activeMode() : null;
  const m = a && a.palette && a.palette.some(Boolean) ? a : ms.find(x => x.palette && x.palette.some(Boolean));
  return (m && m.palette) || [];
}
function colorOf(i) {
  i = +i || 0;
  if (i >= 10 && i < 15) return palNow()[i - 10] || css('--c0');
  if (PAL_FIXED[i]) return PAL_FIXED[i];
  return css('--c' + (((i % COLORS) + COLORS) % COLORS));
}
/** the colours of a multi-sensor widget's sensors (BAR, CHART), w.sensorColors = {sensorId: colour index}: a dot for each
 *  sensor, a tap opens the colours under it ("Auto" = the widget's own; an empty custom colour is made in its small window)
 *  o: {name(id), auto(i), color(c), pal(), pencil, plus, autoTxt, eqTxt, change(), setPal(k, hex)} */
function sensorColorsUi(box, w, o) {
  let open = null;
  const chev = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M6 9l6 6 6-6"/></svg>';
  const paint = () => {
    const sc = w.sensorColors || {};
    box.innerHTML = (w.sensors || []).map((id, i) => {
      const c = sc[id], col = c != null ? o.color(c) : o.auto(i), sub = o.sub ? o.sub(id) : '';
      return `<div class="sc-item${open === i ? ' open' : ''}" style="--sc:${col}">
        <button type="button" class="sc-row" data-i="${i}">
          <svg class="sc-line" viewBox="0 0 40 16"><path d="M2 12 L10 8 L17 10 L25 4 L32 7 L38 3"/></svg>
          <span class="sc-n">${esc(o.name(id))}${sub ? `<small>${esc(sub)}</small>` : ''}</span>
          <span class="sc-chip"><i></i>${c == null ? `<em>${esc(o.autoTxt)}</em>` : ''}${chev}</span>
        </button>`
        + (open === i ? `<div class="sc-pop"><div class="swatches sc-sw"><button type="button" data-auto="1" class="sc-auto${c == null ? ' on' : ''}" style="--a:${o.auto(i)}" title="${esc(o.autoTxt)}">A</button><span class="sw-sep"></span>${swatchesHtml(c == null ? -1 : c, o.pal(), o.pencil, o.plus)}</div><div class="sc-eq"></div></div>` : '')
        + '</div>';
    }).join('');
  };
  box.onclick = e => {
    const d = e.target.closest('.sc-row');
    if (d) { open = open === +d.dataset.i ? null : +d.dataset.i; paint(); return; }
    const b = e.target.closest('.sc-sw button'); if (!b || open == null) return;
    const id = w.sensors[open];
    const set = v => {
      const sc = Object.assign({}, w.sensorColors || {});
      if (v == null) delete sc[id]; else sc[id] = v;
      Object.keys(sc).forEach(k => { if (!w.sensors.includes(k)) delete sc[k]; });
      if (Object.keys(sc).length) w.sensorColors = sc; else delete w.sensorColors;
      open = null; paint(); o.change();
    };
    if (b.dataset.auto) return set(null);
    if (b.dataset.c != null) return set(+b.dataset.c);
    const k = +b.dataset.slot;
    if (o.pal()[k]) return set(10 + k);
    paletteEq(box.querySelector('.sc-eq'), null, o.eqTxt, hex => {
      if (hex) { o.setPal(k, hex); set(10 + k); } else box.querySelector('.sc-eq').innerHTML = '';
    });
  };
  paint();
}

/** a sensor's own colour (w.sensorColors), or null */
function sensorColorOf(w, id) { const c = w.sensorColors && w.sensorColors[id]; return c != null ? colorOf(c) : null; }
/** the colour of a chart's n-th series: the widget's, then the palette's next ones */
function seriesColor(c, n) { c = +c || 0; return !n ? colorOf(c) : colorOf(c < COLORS ? c + n : n - 1); }
function hexHsl(hex) {
  const m = /^#?([0-9a-f]{6})$/i.exec(hex || ''); if (!m) return [210, 80, 55];
  const v = parseInt(m[1], 16), r = (v >> 16 & 255) / 255, g = (v >> 8 & 255) / 255, b = (v & 255) / 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2, d = mx - mn;
  let h = 0, s = 0;
  if (d) { s = d / (1 - Math.abs(2 * l - 1)); h = mx === r ? ((g - b) / d) % 6 : mx === g ? (b - r) / d + 2 : (r - g) / d + 4; h = (h * 60 + 360) % 360; }
  return [Math.round(h), Math.round(s * 100), Math.round(l * 100)];
}
function hslHex(h, s, l) {
  s /= 100; l /= 100; const k = n => (n + h / 30) % 12, a = s * Math.min(l, 1 - l);
  const f = n => Math.round(255 * (l - a * Math.max(-1, Math.min(k(n) - 3, 9 - k(n), 1))));
  return '#' + [f(0), f(8), f(4)].map(x => x.toString(16).padStart(2, '0')).join('');
}
/** the swatches: the 8 colours, black, white, and the 5 custom ones (empty: a + to make one; made: a pencil, to use or change it) */
function swatchesHtml(cur, pal, pencil, plus) {
  const b = (i, bg, cls = '', inner = '') => `<button type="button" data-c="${i}" class="${cls}${i === cur ? ' on' : ''}" style="background:${bg}">${inner}</button>`;
  return Array.from({ length: 8 }, (_, i) => b(i, `var(--c${i})`)).join('') + b(8, '#000', 'sw-fix') + b(9, '#fff', 'sw-fix')
    + '<span class="sw-sep"></span>' + Array.from({ length: 5 }, (_, k) => pal[k]
      ? `<button type="button" data-slot="${k}" class="sw-cust${10 + k === cur ? ' on' : ''}" style="background:${pal[k]}" title="${esc(pal[k])}">${pencil}</button>`
      : `<button type="button" data-slot="${k}" class="sw-add">${plus}</button>`).join('');
}
/** the small window with the colour's sliders (hue, saturation, light) and its code; ok(hex) or ok(null) to remove it */
function paletteEq(box, hex, txt, ok) {
  let [h, s, l] = hexHsl(hex || '#3b82f6');
  box.innerHTML = `<div class="pal-eq"><div class="pal-top"><i class="pal-prev"></i><input type="text" class="pal-hex" maxlength="7" spellcheck="false"></div>
    ${['h', 's', 'l'].map(k => `<label class="pal-row"><span>${esc(txt[k])}</span><input type="range" class="pal-${k}" min="0" max="${k === 'h' ? 360 : 100}"></label>`).join('')}
    <div class="pal-btns">${hex ? `<button type="button" class="btn sm danger pal-del">${esc(txt.del)}</button>` : ''}<span style="flex:1"></span>
    <button type="button" class="btn sm pal-no">${esc(txt.cancel)}</button><button type="button" class="btn sm primary pal-ok">${esc(txt.use)}</button></div></div>`;
  const q = c => box.querySelector(c), hx = q('.pal-hex');
  const paint = () => {
    const c = hslHex(h, s, l); q('.pal-prev').style.background = c; if (document.activeElement !== hx) hx.value = c;
    q('.pal-h').value = h; q('.pal-s').value = s; q('.pal-l').value = l;
    q('.pal-s').style.background = `linear-gradient(90deg,${hslHex(h, 0, l)},${hslHex(h, 100, l)})`;
    q('.pal-l').style.background = `linear-gradient(90deg,#000,${hslHex(h, s, 50)},#fff)`;
  };
  q('.pal-h').addEventListener('input', e => { h = +e.target.value; paint(); });
  q('.pal-s').addEventListener('input', e => { s = +e.target.value; paint(); });
  q('.pal-l').addEventListener('input', e => { l = +e.target.value; paint(); });
  hx.addEventListener('input', () => { if (/^#?[0-9a-f]{6}$/i.test(hx.value)) { [h, s, l] = hexHsl(hx.value); paint(); } });
  q('.pal-ok').addEventListener('click', () => ok(hslHex(h, s, l)));
  if (q('.pal-del')) q('.pal-del').addEventListener('click', () => ok(null));
  q('.pal-no').addEventListener('click', () => ok(undefined));
  paint();
}

const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
const icon = (name, cls = 'i') => `<svg class="${cls}" viewBox="0 0 24 24">${ICONS[name] || ICONS.bolt}</svg>`;
const h = (html) => { const t = document.createElement('template'); t.innerHTML = html.trim(); return t.content.firstElementChild; };

/* ---------------------------------------------------------------- the same look in every browser
   app.css uses no color-mix(), container queries or :has(): older browsers (Chrome before 111, as on
   some phones) skip those rules, and drew no clock time, no bars and cut texts, unlike the PC's editor.
   A widget's color: --acc, its r,g,b (for its transparent shades, rgba(var(--acc-rgb), a)), and its
   mixes with the theme's line and text colors (borders, the clock), worked out here. */
const THEME_RGB = { dark: { line: [38, 43, 56], text: [232, 235, 242] }, light: { line: [221, 226, 234], text: [20, 24, 33] } };
function rgbOf(c) {
  c = String(c || '').trim();
  let m = /^#([0-9a-f]{3})$/i.exec(c);
  if (m) return [...m[1]].map(x => parseInt(x + x, 16));
  m = /^#([0-9a-f]{6})/i.exec(c);
  if (m) return [0, 2, 4].map(k => parseInt(m[1].slice(k, k + 2), 16));
  m = /^rgba?\(([^)]+)\)/i.exec(c);
  return m ? m[1].split(/[\s,/]+/).slice(0, 3).map(Number) : null;
}
const mixRgb = (a, b, p) => `rgb(${a.map((v, k) => +(v * p + b[k] * (1 - p)).toFixed(1)).join(',')})`;
function setAcc(el, color) {
  el.style.setProperty('--acc', color);
  // black or white: the header icon gets an outline where it would vanish (black on dark, white on light)
  const ink = color === '#000000' ? 'k' : color === '#ffffff' ? 'w' : null;
  if (ink) el.dataset.ink = ink; else delete el.dataset.ink;
  const c = rgbOf(color); if (!c) return;
  const t = THEME_RGB[document.documentElement.dataset.theme === 'light' ? 'light' : 'dark'];
  el.style.setProperty('--acc-rgb', c.join(','));
  el.style.setProperty('--acc-l16', mixRgb(c, t.line, .16));
  el.style.setProperty('--acc-l40', mixRgb(c, t.line, .4));
  el.style.setProperty('--acc-l75', mixRgb(c, t.line, .75));
  el.style.setProperty('--acc-t60', mixRgb(t.text, c, .6));
}
/** after the theme changes: the mixes again */
function accAgain() { document.querySelectorAll('[style*="--acc:"]').forEach(el => setAcc(el, el.style.getPropertyValue('--acc').trim())); }
/* Each widget adapts to its own size: its content box sets --cw and --ch (the numbers grow with it)
   and the classes cq-h (at most 170 px high), cq-w (at most 200 px wide) and cq-xs (at most 88 px
   high), which app.css uses to hide or shrink parts. The PC's editor runs this same code. */
function cqSet(el, w, hgt) {
  el.style.setProperty('--cw', Math.round(w * 100) / 100 + 'px'); el.style.setProperty('--ch', Math.round(hgt * 100) / 100 + 'px');
  el.classList.toggle('cq-h', hgt <= 170); el.classList.toggle('cq-w', w <= 200); el.classList.toggle('cq-xs', hgt <= 88);
  // low and wide (a button puts its name beside its icon), and wide but not tall (a weather card has its days beside)
  el.classList.toggle('cq-lw', hgt <= 88 && w >= 2.2 * hgt); el.classList.toggle('cq-wide', w >= 440 && hgt <= 240);
  // a small card draws its header and content smaller, as a whole (zoom, app.css): from 120 × 64 px down to 55 %
  const k = Math.max(0.55, Math.min(1, w / 120, hgt / 64));
  el.style.setProperty('--k', Math.round(k * 1000) / 1000);
}
/* a very low card (a row of a few dozen px): its padding is also at most 22 % of its height, else the padding
   alone would fill it and nothing would show (the APP does the same) */
function cqPad(el) {
  const H = el.offsetHeight, Wd = el.offsetWidth; if (!H || !Wd) return;
  const p = Math.min(parseFloat(css('--pad')) || 15, Wd * 0.09), ph = H * 0.22;
  const want = ph < p ? Math.max(2, ph).toFixed(2) + 'px' : '';
  if (el.style.padding !== want) el.style.padding = want;
}
const cqRO = typeof ResizeObserver === 'function' ? new ResizeObserver(es => {
  for (const e of es) { cqPad(e.target); cqSet(e.target, e.contentRect.width, e.contentRect.height); e.target._fitSig = ''; fitWidget(e.target); }
}) : null;

/* Whole parts only: in a card too small for everything, a list shows the lines that fit whole, and the
   parts that still don't fit are left out in this order (per type), never cut in half or drawn over
   each other. Runs when a card changes size or its lists are rebuilt, in the PC's editor too. */
const FIT_LISTS = '.rows, .procs tbody, .legend';
const FIT_DROP = {
  VALUE: ['.sub', '.wh'], CLOCK: ['.sub', '.wh'], GAUGE: ['.wh'], SLIDER: ['.wh'], BAR: ['.wh'], CHART: ['.wh', '.legend'],
  MEDIA: ['input[type=range]', '.wh'], NOWPLAYING: ['.np-prog', '.np-t .ap', '.wh', '.np-t .ar', '.np .art'],
  POMODORO: ['.pomo-l', '.wh', '.pomo-b'], WEATHER: ['.wx-x', '*.wx-r', '.wx-days', '.wx-l', '.wh'], CHECKLIST: ['.chk-add', '.wh'],
  REMINDER: ['.rm-add', '.wh'], IMAGE: [], EMPTY: ['.chk-add', '.wh'],
  MONTH: ['.wh', '.mo-h'], TIMER: ['.pomo-l', '.wh', '.pomo-b'], QUEUE: ['.q-btns', '.wh', '.q-now .art', '.q-k'],
  CLIPBOARD: ['.clip-send', '.wh'], RECENT: ['.wh'], SWITCHER: ['.swt-t', '.wh'], FOOTBALL: ['.wh'],
  MIXER: ['.wh'], FPS: ['.fps-g', '.wh'], OBS: ['.obs-aud', '.wh'], BATTERIES: ['.wh'], PRIVACY: ['.prv-b', '.wh'],
  HA: ['.wh'], DEV: ['.wh'], NOTES: ['.nt-ft', '.wh'], WORLDCLOCK: ['.wh'], FEED: ['.wh'], TICKER: ['.wh'], POWER: ['.wh'],
};
function fitBottom(el, w) {
  // measured inside the card's body, whose zoom (--k) the list shares: each box's visible height scaled
  // as the browser draws it (its drawn height over its own), so it works with or without zoom
  const body = w.querySelector(':scope > .wb');
  let b = Infinity;
  for (let a = el; a; a = a.parentElement) {
    const cs = getComputedStyle(a);
    if (a === body || cs.overflowY !== 'visible') {
      const r = a.getBoundingClientRect(), z = a.offsetHeight ? r.height / a.offsetHeight : 1;
      b = Math.min(b, r.top + (a.clientTop + a.clientHeight) * z);
    }
    if (a === body || a === w) break;
  }
  return b;
}
function fitWidget(w) {
  const body = w.querySelector(':scope > .wb');
  if (!body || !w.isConnected || w.classList.contains('ph')) return;
  const own = e => e.closest('.w') === w;
  const lists = [...w.querySelectorAll(FIT_LISTS)].filter(own);
  // nothing changed since last time (size, lists rebuilt): nothing to do
  const sig = `${w.style.getPropertyValue('--cw')}|${w.style.getPropertyValue('--ch')}|${lists.map(l => l.children.length).join(',')}`;
  if (w._fitSig === sig && lists.every(l => !l.lastElementChild || l.lastElementChild._fit)) return;
  w._fitSig = sig;
  w.querySelectorAll('[data-fit]').forEach(e => { if (own(e)) { e.style.display = ''; delete e.dataset.fit; } });
  w.querySelectorAll('.procs[data-narrow]').forEach(p => { if (own(p)) delete p.dataset.narrow; });
  w.classList.remove('g-float');
  const hide = e => { e.dataset.fit = '1'; e.style.display = 'none'; };
  const lines = () => {
    let empty = false;
    for (const l of lists) {
      for (const it of l.children) if (it.dataset.fit) { it.style.display = ''; delete it.dataset.fit; }
      if (!l.getClientRects().length) continue;
      const end = fitBottom(l, w) + 0.5;
      let cut = false, shown = 0;
      for (const it of l.children) {
        it._fit = true;
        if (cut) { hide(it); continue; }
        const r = it.getBoundingClientRect();
        if (!r.height && !r.width) continue;
        if (r.bottom > end) { cut = true; hide(it); } else shown++;
      }
      // a calendar's day label with none of its events under it: left out too
      if (l.classList.contains('cal')) {
        const vis = [...l.children].filter(it => !it.dataset.fit && it.getClientRects().length);
        const lastIt = vis[vis.length - 1];
        if (lastIt && lastIt.classList.contains('cal-day') && vis.length > 1) { hide(lastIt); shown--; }
      }
      if (!shown && l.children.length && !l.classList.contains('legend')) empty = true;
    }
    return empty;
  };
  let empty = lines();
  // the top processes: a second table (by memory) with fewer than two lines that fit is left out whole
  for (const pm of w.querySelectorAll('.procs .pm')) {
    if (!own(pm) || !pm.getClientRects().length) continue;
    const seen = [...pm.querySelectorAll('tr')].filter(tr => tr.querySelector('td') && !tr.dataset.fit && tr.getClientRects().length).length;
    if (seen < 2) { hide(pm); empty = lines(); }
  }
  const drops = FIT_DROP[w.dataset.type] || ['.wh'];
  // a chart or a gauge needs some room: else the header, then the legend (a chart's), make way for it
  // (a chart one row high keeps a line of legend: 26 px of chart is enough there)
  const gfx = body.querySelector(':scope > canvas.chart, :scope > svg.gauge');
  const small = () => gfx && gfx.getBoundingClientRect().height < (gfx.tagName === 'svg' ? 44 : w.classList.contains('cq-xs') ? 26 : 36);
  // a gauge in a low, wide card: the header sits in the empty corner beside the dial, which gets the whole height
  const wh = w.querySelector(':scope > .wh');
  if (w.dataset.type === 'GAUGE' && wh && wh.getClientRects().length && w.classList.contains('cq-h')) {
    const cw = parseFloat(w.style.getPropertyValue('--cw')) || 0, ch = parseFloat(w.style.getPropertyValue('--ch')) || 0;
    const k0 = parseFloat(w.style.getPropertyValue('--k')) || 1;
    const t = wh.querySelector('.t'), wi = wh.querySelector('.wi');
    const headW = ((wi ? wi.offsetWidth + 9 : 0) + (t ? t.scrollWidth : 0)) * k0;
    const dialW = Math.min(cw, ch * 120 / 84);
    if ((cw - dialW) / 2 >= headW + 6) w.classList.add('g-float');
  }
  // the card's bottom padding may take a little of the content (as the design always had), in the body's own px
  const k = parseFloat(w.style.getPropertyValue('--k')) || 1, slack = parseFloat(getComputedStyle(w).paddingBottom) * 0.8 / k;
  for (const sel of drops) {
    if (!(empty || small() || body.scrollHeight > body.clientHeight + slack + 1)) break;
    // ("*" first: every one of them, as the rain line of each forecast day)
    const all = sel[0] === '*', els = [...w.querySelectorAll(all ? sel.slice(1) : sel)].filter(e => own(e) && !e.dataset.fit && e.getClientRects().length);
    if (!els.length) continue;
    (all ? els : els.slice(0, 1)).forEach(hide); empty = lines();
  }
  // too narrow: the optional parts of a line leave first (a bar, a temperature, a dim note), then the
  // last days of a forecast, a table's last column and its second table
  for (const r of w.querySelectorAll('.r')) {
    if (!own(r) || !r.getClientRects().length) continue;
    for (const sel of ['.bar', '.t', '.dim']) {
      if (r.scrollWidth <= r.clientWidth + 1) break;
      const e = r.querySelector(':scope > ' + sel); if (e && !e.dataset.fit) hide(e);
    }
  }
  for (const d of w.querySelectorAll('.wx-days')) {
    if (!own(d) || !d.getClientRects().length) continue;
    const kids = [...d.children].filter(k => !k.dataset.fit);
    while (kids.length > 1 && kids.some(k => k.scrollWidth > k.clientWidth + 1)) hide(kids.pop());
  }
  // buttons in a row (media, pomodoro): the others leave from the end, the main one stays; a forecast's icon
  for (const m of w.querySelectorAll('.media')) {
    if (!own(m) || !m.getClientRects().length) continue;
    const kids = [...m.children].filter(k => !k.classList.contains('main') && !k.dataset.fit);
    // (a centred row is as wide as its buttons: then the box holding it is the limit)
    const room = () => Math.min(m.clientWidth, m.parentElement ? m.parentElement.clientWidth : Infinity);
    while (kids.length && m.scrollWidth > room() + 1) hide(kids.pop());
  }
  for (const x of w.querySelectorAll('.wx')) {
    if (!own(x) || !x.getClientRects().length) continue;
    const e = x.querySelector('.wx-e'); if (e && x.scrollWidth > x.clientWidth + 1) hide(e);
  }
  for (const p of w.querySelectorAll('.procs')) {
    if (!own(p) || !p.getClientRects().length) continue;
    if (p.scrollWidth > p.clientWidth + 1) p.dataset.narrow = '1';
    if (p.scrollWidth > p.clientWidth + 1) p.dataset.narrow = '2';
  }
  // a button label: the whole lines it has room for (at most two, "…" at the end; the button's padding may take
  // them), none when not even one fits; beside the icon (a low, wide button) it has the button's height
  w.querySelectorAll('.act > span').forEach(s => {
    if (!own(s)) return;
    s.style.webkitLineClamp = ''; s.style.flexShrink = '';
    if (!s.getClientRects().length) return;
    const b = s.parentElement, cs = getComputedStyle(b), ic = b.querySelector(':scope > svg, :scope > img');
    const lh = parseFloat(getComputedStyle(s).lineHeight) || 8;
    const room = cs.flexDirection === 'row' ? b.clientHeight : b.clientHeight - (ic ? ic.getBoundingClientRect().height / ((b.getBoundingClientRect().height / b.offsetHeight) || 1) : 0) - (parseFloat(cs.rowGap) || 0);
    const n = Math.min(2, Math.floor((room + 1) / lh));
    if (n < 1) hide(s); else { s.style.webkitLineClamp = String(n); s.style.flexShrink = '0'; }
  });
}
function fitAll() { document.querySelectorAll('.w').forEach(fitWidget); }
const cqWatch = el => { if (cqRO) cqRO.observe(el); };
new MutationObserver(ms => {
  for (const m of ms) for (const n of m.addedNodes) {
    if (n.nodeType !== 1) continue;
    if (n.classList.contains('w')) cqWatch(n);
    n.querySelectorAll('.w').forEach(cqWatch);
  }
}).observe(document.documentElement, { childList: true, subtree: true });

/* ---------------------------------------------------------------- numbers */
function human(v, base = 1024, units = ['B','KB','MB','GB','TB','PB']) {
  let i = 0, x = Math.abs(v);
  while (x >= base && i < units.length - 1) { x /= base; i++; }
  const n = v < 0 ? -x : x;
  return [n >= 100 || i === 0 ? n.toFixed(0) : n.toFixed(1), units[i]];
}
/** -> [number text, unit text] */
function fmtParts(v, unit) {
  if (v === null || v === undefined || Number.isNaN(v)) return ['—', ''];
  switch (unit) {
    case 'B': return human(v);
    case 'B/s': { const [n, u] = human(v); return [n, u + '/s']; }
    case 'MB': return human(v * 1048576);
    case 'GB': return human(v * 1073741824);
    case 'bool': return [v ? T('on') : T('off'), ''];
    case 's': return [dur(v), ''];
    case '%': case '°C': case 'W': case 'FPS': case 'ms':
      return [Math.abs(v) >= 100 ? v.toFixed(0) : v.toFixed(1), unit];
    case 'MHz': return v >= 1000 ? [(v / 1000).toFixed(2), 'GHz'] : [v.toFixed(0), 'MHz'];
    case 'RPM': case 'Hz': case 'dBm': case 'mWh': return [v.toFixed(0), unit];
    case 'V': case 'A': return [v.toFixed(3), unit];
    default: {
      const n = Math.abs(v) >= 1000 ? v.toFixed(0) : Math.abs(v) >= 10 ? v.toFixed(1) : v.toFixed(2);
      return [n, unit || ''];
    }
  }
}
const fmt = (v, unit) => { const [n, u] = fmtParts(v, unit); return u ? `${n} ${u}` : n; };
function dur(s) {
  s = Math.max(0, Math.round(s));
  const d = Math.floor(s / 86400), hh = Math.floor(s % 86400 / 3600), m = Math.floor(s % 3600 / 60);
  return d ? `${d}d ${hh}h` : hh ? `${hh}h ${m}m` : `${m}m ${s % 60}s`;
}
/** 0..1 for a sensor value, using its range or the widget's max */
function frac(v, info, w) {
  if (v == null) return 0;
  const unitMax = { '%': 100, '°C': 100, 'FPS': 240, 'ms': 200 };
  const max = w.customMax || (info && info.max != null ? info.max : info ? unitMax[info.unit] ?? null : null);
  const min = info && info.min != null ? info.min : 0;
  if (max == null || max <= min) return 0;
  return Math.max(0, Math.min(1, (v - min) / (max - min)));
}
function level(w, v) {
  const a = w.alert || {};
  if (!a.enabled || v == null) return '';
  const hit = t => t != null && t !== '' && (a.below ? v <= t : v >= t);
  return hit(a.crit) ? 'crit' : hit(a.warn) ? 'warn' : '';
}

/* ---------------------------------------------------------------- finding sensors (as the app does) */
function rankGpuGroups(all) {
  const groups = [];
  const byGroup = new Map();
  for (const s of all) {
    if (s.cat !== 'GPU') continue;
    const g = s.group || '';
    if (!byGroup.has(g)) {
      byGroup.set(g, []);
      groups.push(g);
    }
    byGroup.get(g).push(s);
  }
  const scored = groups.map((g, idx) => {
    const items = byGroup.get(g);
    const gl = g.toLowerCase();
    const isIgpuName = /uhd|iris|vega|radeon\(tm\)\s+graphics/.test(gl);
    let score = 0;
    if (/nvidia|geforce|quadro|rtx|gtx|radeon\s+rx|\barc\b/.test(gl)) score += 4;
    if (items.some(s => s.name === 'GPU Memory Used')) score += 2;
    if (items.some(s => s.unit === 'W') && !isIgpuName) score += 1;
    if (isIgpuName && score === 0) score -= 1;
    return { g, items, score, idx };
  });
  scored.sort((a, b) => (b.score - a.score) || (a.idx - b.idx));
  return scored;
}

function finder(catalog) {
  const all = [...catalog.values()];
  const gpus = rankGpuGroups(all);
  const primary = gpus[0] ? gpus[0].items : [];
  const secondary = gpus[1] ? gpus[1].items : [];
  const findIn = (list, p) => (list.find(p) || {}).id;
  const find = p => findIn(all, p);
  const pickGpuLoad = list =>
    findIn(list, s => s.unit === '%' && s.name === 'GPU Core') ||
    findIn(list, s => s.unit === '%' && s.name === 'D3D 3D') ||
    findIn(list, s => s.unit === '%' && !/fan|control|memory/i.test(s.name));
  const pickGpuTemp = list =>
    findIn(list, s => s.unit === '°C' && s.name === 'GPU Core') ||
    findIn(list, s => s.unit === '°C' && !/hot\s*spot|memory/i.test(s.name)) ||
    findIn(list, s => s.unit === '°C');
  const pickVram = list =>
    findIn(list, s => s.name === 'GPU Memory Used') ||
    findIn(list, s => /Dedicated Memory Used/i.test(s.name)) ||
    findIn(list, s => (s.unit === 'MB' || s.unit === 'B') && /memory.*used/i.test(s.name));
  const gpuSensors = all.filter(s => s.cat === 'GPU');
  return {
    all,
    cpuLoad: find(s => s.id === 'cpu.load'),
    cpuTemp: find(s => s.cat === 'CPU' && s.unit === '°C' && /package|tctl/i.test(s.name)) ||
             find(s => s.cat === 'CPU' && s.unit === '°C' && /tdie|average/i.test(s.name)) ||
             find(s => s.cat === 'CPU' && s.unit === '°C'),
    cpuPower: find(s => s.cat === 'CPU' && s.unit === 'W' && /package|cores/i.test(s.name)) ||
              find(s => s.cat === 'CPU' && s.unit === 'W'),
    ram: find(s => s.id === 'ram.load'),
    ramUsed: find(s => s.id === 'ram.used'),
    gpuLoad: pickGpuLoad(primary) || pickGpuLoad(gpuSensors),
    gpuTemp: pickGpuTemp(primary) || pickGpuTemp(gpuSensors),
    gpuPower: findIn(primary, s => s.unit === 'W') || findIn(gpuSensors, s => s.unit === 'W'),
    vram: pickVram(primary) || pickVram(gpuSensors),
    igpuLoad: secondary.length
      ? (findIn(secondary, s => s.unit === '%' && s.name === 'D3D 3D') ||
         findIn(secondary, s => s.unit === '%' && s.name === 'GPU Core') ||
         findIn(secondary, s => s.unit === '%'))
      : undefined,
    igpuMem: secondary.length
      ? findIn(secondary, s => /Shared Memory Used/i.test(s.name))
      : undefined,
    net: all.filter(s => s.cat === 'Network' && /\.(down|up)$/.test(s.id)).map(s => s.id),
    diskBusy: all.filter(s => /^disk\..*\.busy$/.test(s.id)).map(s => s.id),
    volumes: all.filter(s => /^vol\.[^.]+\.load$/.test(s.id)).map(s => s.id)
      .sort((a, b) => (a === 'vol.c.load' ? -1 : b === 'vol.c.load' ? 1 : a.localeCompare(b))),
    wifi: find(s => /\.signal$/.test(s.id)),
    battery: find(s => s.id === 'bat.level'),
    fps: find(s => s.id === 'fps.fps'),
    pingNet: find(s => s.id === 'ping.internet'),
  };
}
/** main network card: the one with the most traffic */
function mainNic(ctx) {
  const nics = new Set([...ctx.catalog.keys()].filter(id => /^net\..+\.down$/.test(id)).map(id => id.slice(0, -5)));
  let best = null, bestV = -1;
  for (const n of nics) { const v = (ctx.val(n + '.down') || 0) + (ctx.val(n + '.up') || 0); if (v > bestV) { best = n; bestV = v; } }
  return best;
}

/* ---------------------------------------------------------------- default modes (as the app's DefaultLayout) */
const uid = () => (crypto.randomUUID ? crypto.randomUUID() : 'x' + Math.random().toString(36).slice(2) + Date.now().toString(36));
function W(type, o = {}) {
  return Object.assign({ id: uid(), type, sensors: [], actions: [], title: null, cols: 1, rows: 1, windowSec: 60, color: 0,
                         alert: { enabled: false, warn: null, crit: null, below: false }, customMax: null }, o);
}
function defaultModes(catalog) {
  const f = finder(catalog);
  const al = (warn, crit, below = false) => ({ enabled: true, warn, crit, below });
  const nn = a => a.filter(Boolean);
  const geral = nn([
    W('CLOCK', { cols: 2, color: 4 }),
    W('HARDWARE', { cols: 2, color: 0 }),
    W('NETWORK', { cols: 2, color: 5 }),
    f.cpuLoad && W('CHART', { sensors: nn([f.cpuLoad, f.gpuLoad, f.igpuLoad !== f.gpuLoad && f.igpuLoad]), title: T('d.load'), cols: 2, rows: 2, color: 0 }),
    // CPU/GPU/RAM load and temperatures are already in HARDWARE: no gauges repeating them here
    f.vram && W('BAR', { sensors: [f.vram], title: 'VRAM', cols: 2, color: 2 }),
    f.ramUsed && W('VALUE', { sensors: [f.ramUsed], color: 1 }),
    f.net.length && W('CHART', { sensors: f.net.slice(0, 4), title: T('d.traffic'), cols: 2, rows: 2, color: 5 }),
    f.diskBusy.length && W('CHART', { sensors: f.diskBusy.slice(0, 4), title: T('d.disks'), cols: 2, color: 6 }),
    W('STORAGE', { cols: 2, color: 6 }),
    f.wifi && W('VALUE', { sensors: [f.wifi], color: 5 }),
    f.battery && W('VALUE', { sensors: [f.battery], color: 7, alert: al(25, 10, true) }),
    W('PROCESSES', { title: T('d.top'), cols: 2, rows: 2 }),
  ]);
  const gaming = nn([
    f.gpuLoad && W('GAUGE', { sensors: [f.gpuLoad], title: 'GPU', color: 2 }),
    f.gpuTemp && W('GAUGE', { sensors: [f.gpuTemp], title: 'GPU °C', color: 3, alert: al(80, 87) }),
    f.cpuLoad && W('GAUGE', { sensors: [f.cpuLoad], title: 'CPU', color: 0 }),
    f.cpuTemp && W('GAUGE', { sensors: [f.cpuTemp], title: 'CPU °C', color: 3, alert: al(85, 95) }),
    f.fps && W('VALUE', { sensors: [f.fps], title: 'FPS', color: 4 }),
    f.gpuLoad && W('CHART', { sensors: nn([f.gpuLoad, f.cpuLoad]), title: 'GPU / CPU', cols: 2, rows: 2, windowSec: 120, color: 2 }),
    (f.gpuPower || f.cpuPower) && W('CHART', { sensors: nn([f.gpuPower, f.cpuPower]), title: T('d.power'), cols: 2, rows: 2, color: 7 }),
    (f.vram || f.ram) && W('BAR', { sensors: nn([f.vram, f.ram]), title: 'VRAM · RAM', cols: 2, color: 1 }),
  ]);
  const control = [
    W('MEDIA', { title: 'Media', cols: 2, color: 2 }),
    ...['sys.lock', 'sys.monitor_off', 'sys.screenshot', 'sys.task_manager', 'mic.mute', 'sys.show_desktop', 'sys.sleep', 'sys.shutdown']
      .map((id, i) => W('BUTTON', { actions: [id], color: [2, 5, 4, 0, 6, 7, 5, 3][i] })),
    // the MEDIA widget already has the volume slider
  ];
  return [
    { id: uid(), name: T('m.general'), widgets: geral },
    { id: uid(), name: 'Gaming', widgets: gaming },
    { id: uid(), name: T('m.control'), widgets: control },
  ];
}

/* ---------------------------------------------------------------- chart drawing */
function drawChart(canvas, series, windowSec, now) {
  const dpr = window.devicePixelRatio || 1;
  const w = canvas.clientWidth, hgt = canvas.clientHeight;
  if (!w || !hgt) return;
  if (canvas.width !== Math.round(w * dpr) || canvas.height !== Math.round(hgt * dpr)) {
    canvas.width = Math.round(w * dpr); canvas.height = Math.round(hgt * dpr);
  }
  const g = canvas.getContext('2d');
  g.setTransform(dpr, 0, 0, dpr, 0, 0);
  g.clearRect(0, 0, w, hgt);
  const t0 = now - windowSec * 1000;
  // shared scale per unit: series with the same unit share one axis, like the app
  let max = 0, min = 0, pct = series.every(s => s.info && s.info.unit === '%');
  for (const s of series) for (const p of s.pts) if (p[0] >= t0 && p[1] != null) { if (p[1] > max) max = p[1]; if (p[1] < min) min = p[1]; }
  if (pct) max = Math.max(100, max);
  else max = max <= 0 ? 1 : max * 1.15;
  const line = css('--line');
  g.strokeStyle = line; g.lineWidth = 1; g.setLineDash([3, 4]);
  for (const f of [0.25, 0.5, 0.75]) { const y = Math.round(hgt * f) + .5; g.beginPath(); g.moveTo(0, y); g.lineTo(w, y); g.stroke(); }
  g.setLineDash([]);
  const X = t => (t - t0) / (windowSec * 1000) * w;
  const Y = v => hgt - 2 - (v - min) / (max - min || 1) * (hgt - 4);
  series.forEach((s, k) => {
    let pts = s.pts.filter(p => p[0] >= t0 - 2000 && p[1] != null);
    if (pts.length > w * 1.5) {      // long windows (up to 2 h): one point per pixel, keeping the peaks
      const out = []; let px = -1;
      for (const p of pts) { const x = Math.floor(X(p[0])); if (x !== px) { out.push(p); px = x; } else if (p[1] > out[out.length - 1][1]) out[out.length - 1] = p; }
      pts = out;
    }
    if (pts.length < 2) return;
    g.beginPath();
    pts.forEach((p, i) => (i ? g.lineTo(X(p[0]), Y(p[1])) : g.moveTo(X(p[0]), Y(p[1]))));
    g.strokeStyle = s.color; g.lineWidth = 2; g.lineJoin = 'round'; g.stroke();
    if (k === 0) {   // light fill under the first series
      g.lineTo(X(pts[pts.length - 1][0]), hgt); g.lineTo(X(pts[0][0]), hgt); g.closePath();
      const grad = g.createLinearGradient(0, 0, 0, hgt);
      grad.addColorStop(0, s.color + '55'); grad.addColorStop(1, s.color + '00');
      g.fillStyle = grad; g.fill();
    }
  });
  g.fillStyle = css('--dim'); g.font = '11px system-ui'; g.textAlign = 'right';
  g.fillText(windowSec < 600 ? `${windowSec}s` : windowSec < 3600 ? `${windowSec / 60} min` : `${windowSec / 3600} h`, w - 2, hgt - 4);
}

/* ---------------------------------------------------------------- gauge */
function gaugeSvg() {
  const gid = 'g' + Math.random().toString(36).slice(2, 8);
  return h(`<svg class="gauge" viewBox="0 0 120 84"><defs><linearGradient id="${gid}" x1="0" x2="1" y1="0" y2="0">
      <stop offset="0" stop-color="var(--acc)" stop-opacity=".55"/><stop offset="1" stop-color="var(--acc)"/></linearGradient></defs>
    <path d="M14 74 A50 50 0 1 1 106 74" fill="none" stroke="var(--track)" stroke-width="10" stroke-linecap="round"/>
    <path class="arc" d="M14 74 A50 50 0 1 1 106 74" fill="none" stroke="url(#${gid})" stroke-width="10" stroke-linecap="round" pathLength="100" stroke-dasharray="0 100"/>
    <text class="gv" x="60" y="58" text-anchor="middle" font-size="22">—</text><text class="gu" x="60" y="76" text-anchor="middle" font-size="11" fill="var(--muted)" style="fill:var(--muted);font-weight:600"></text></svg>`);
}

/* ---------------------------------------------------------------- action buttons */
function actionButton(a, ctx, extraClass = '') {
  const b = h(`<button class="act ${extraClass}" type="button" title="${esc(a ? a.name : '')}">${a && a.image
    ? `<img alt="" src="data:image/png;base64,${a.image}">` : icon(a ? a.icon : 'bolt')}<span>${esc(a ? a.name : '?')}</span></button>`);
  if (a) b.addEventListener('click', () => ctx.run(a));
  return b;
}
function actionState(a, ctx) { return a && a.state ? ctx.val(a.state) : null; }

/* ---------------------------------------------------------------- types */
const TYPES = {
  VALUE: { needs: 'sensors', max: 1, build(w, body, ctx) {
    body.classList.add('center');
    body.innerHTML = `<div class="big"><span class="n">—</span><span class="unit"></span></div><div class="sub"></div>`;
    const n = body.querySelector('.n'), u = body.querySelector('.unit'), sub = body.querySelector('.sub');
    return c => {
      const id = w.sensors[0], v = c.val(id), info = c.info(id);
      const [a, b] = fmtParts(v, info && info.unit); n.textContent = a; u.textContent = b;
      sub.textContent = info ? (w.title ? info.name : info.group) : '';
      return level(w, v);
    };
  } },
  GAUGE: { needs: 'sensors', max: 1, build(w, body, ctx) {
    const svg = gaugeSvg(); body.appendChild(svg);
    const arc = svg.querySelector('.arc'), gv = svg.querySelector('.gv'), gu = svg.querySelector('.gu');
    return c => {
      const id = w.sensors[0], v = c.val(id), info = c.info(id);
      arc.setAttribute('stroke-dasharray', `${(frac(v, info, w) * 100).toFixed(1)} 100`);
      arc.style.opacity = v == null || frac(v, info, w) === 0 ? 0 : 1;
      const [a, b] = fmtParts(v, info && info.unit); gv.textContent = a; gu.textContent = b;
      return level(w, v);
    };
  } },
  BAR: { needs: 'sensors', max: 4, build(w, body, ctx) {
    body.innerHTML = `<div class="rows"></div>`;
    const rows = body.firstChild;
    const items = w.sensors.map(id => {
      const r = h(`<div class="col"><div class="r"><span class="n small"></span><span class="v small"></span></div><div class="bar"><i></i></div></div>`);
      const own = sensorColorOf(w, id); if (own) setAcc(r, own);       // (its own colour, chosen for this sensor)
      rows.appendChild(r); return { id, n: r.querySelector('.n'), v: r.querySelector('.v'), bar: r.querySelector('i') };
    });
    return c => {
      let lv = '';
      for (const it of items) {
        const v = c.val(it.id), info = c.info(it.id);
        it.n.textContent = info ? info.name : it.id; it.v.textContent = fmt(v, info && info.unit);
        it.bar.style.width = (frac(v, info, w) * 100).toFixed(1) + '%';
        lv = lv || level(w, v);
      }
      return lv;
    };
  } },
  CHART: { needs: 'sensors', max: 6, build(w, body, ctx) {
    body.innerHTML = `<canvas class="chart"></canvas><div class="legend"></div>`;
    const cv = body.querySelector('canvas'), lg = body.querySelector('.legend');
    const cols = w.sensors.map((id, i) => sensorColorOf(w, id) || seriesColor(w.color, i));
    lg.innerHTML = w.sensors.map((id, i) => `<span><i style="background:${cols[i]}"></i><b class="ln"></b> <span class="lv num"></span></span>`).join('');
    const lbl = [...lg.querySelectorAll('.ln')], lvs = [...lg.querySelectorAll('.lv')];
    // each value keeps the width of its highest value (seen, or the sensor's top): the items never jump lines
    const hiSeen = w.sensors.map(() => null), hiText = w.sensors.map(() => '');
    return c => {
      const series = w.sensors.map((id, i) => ({ pts: c.hist(id), color: cols[i], info: c.info(id) }));
      drawChart(cv, series, w.windowSec || 60, c.now);
      const names = w.sensors.map(id => { const info = c.info(id); return info ? info.name : id; });
      w.sensors.forEach((id, i) => {
        const info = c.info(id);
        // the same name twice (Download of two network cards): add the group
        lbl[i].textContent = names.indexOf(names[i]) !== names.lastIndexOf(names[i]) && info ? `${info.group} · ${names[i]}` : names[i];
        const v = c.val(id);
        if (hiSeen[i] == null) { const pts = c.hist(id); if (pts.length) hiSeen[i] = pts.reduce((a, p) => (p[1] != null && p[1] > a ? p[1] : a), -Infinity); }
        hiSeen[i] = Math.max(hiSeen[i] ?? -Infinity, v ?? -Infinity, info && info.max != null ? info.max : -Infinity);
        const ht = Number.isFinite(hiSeen[i]) ? fmt(hiSeen[i], info && info.unit) : '';
        if (ht.length > hiText[i].length) {
          hiText[i] = ht; lvs[i].style.minWidth = ''; lvs[i].textContent = ht;
          lvs[i].style.minWidth = lvs[i].offsetWidth + 'px';
        }
        lvs[i].textContent = fmt(v, info && info.unit);
      });
      return level(w, c.val(w.sensors[0]));
    };
  } },
  PROCESSES: { needs: null, procs: true, build(w, body, ctx) {
    body.innerHTML = `<div class="procs"><table class="pc"></table><table class="pm"></table></div>`;
    const pc = body.querySelector('.pc'), pm = body.querySelector('.pm');
    const rows = (list, key, unit) => `<tr><th>${key}</th><th class="v">CPU</th><th class="v">RAM</th></tr>` + (list || []).map(p =>
      `<tr><td class="n">${esc(p.name)}</td><td class="v">${(p.cpu || 0).toFixed(1)}%</td><td class="v">${fmt(p.mem, 'B')}</td></tr>`).join('');
    let last = null;
    return c => {
      if (c.procs === last) return '';
      last = c.procs;
      pc.innerHTML = rows(c.procs && c.procs.cpu, T('p.cpu'));
      pm.innerHTML = w.rows > 1 || w.cols > 2 ? rows(c.procs && c.procs.mem, T('p.mem')) : '';
      return '';
    };
  } },
  BUTTON: { needs: 'actions', max: 1, build(w, body, ctx) {
    body.innerHTML = '<div class="deck single" style="--dc:1"></div>';
    const deck = body.firstChild; let key = null, btn = null;
    return c => {
      const a = c.action(w.actions[0]); const k = a ? a.id + a.name + a.icon : '';
      if (k !== key) { key = k; deck.innerHTML = ''; btn = actionButton(a, c); deck.appendChild(btn); }
      const s = actionState(a, c); if (btn) btn.classList.toggle('on', !!s);
      return '';
    };
  } },
  DECK: { needs: 'actions', max: 24, build(w, body, ctx) {
    body.innerHTML = '<div class="deck"></div>';
    const deck = body.firstChild; let key = null, btns = [];
    return c => {
      const list = w.actions.map(id => c.action(id)).filter(Boolean);
      const k = list.map(a => a.id + a.name + a.icon + (a.image ? 1 : 0)).join('|');
      if (k !== key) {
        key = k; deck.innerHTML = '';
        const n = Math.max(1, list.length), cols = Math.min(n, Math.max(2, Math.round(Math.sqrt(n * w.cols / w.rows * 1.6))));
        deck.style.setProperty('--dc', cols);
        btns = list.map(a => { const b = actionButton(a, c); deck.appendChild(b); return [a, b]; });
        if (!list.length) deck.innerHTML = `<div class="sub">${T('w.no_actions')}</div>`;
      }
      for (const [a, b] of btns) b.classList.toggle('on', !!actionState(a, c));
      return '';
    };
  } },
  SLIDER: { needs: 'actions', max: 1, filter: a => !!a.param, build(w, body, ctx) {
    body.classList.add('center');
    body.innerHTML = `<div class="big num"><span class="n">—</span><span class="unit"></span></div><input type="range">`;
    const n = body.querySelector('.n'), u = body.querySelector('.unit'), r = body.querySelector('input');
    let dragging = false, sendT = 0, pending = null;
    const send = (a, v) => { const now = Date.now(); if (now - sendT > 120) { sendT = now; ctx.run(a, v, true); } else { clearTimeout(pending); pending = setTimeout(() => ctx.run(a, v, true), 130); } };
    r.addEventListener('pointerdown', () => { dragging = true; });
    r.addEventListener('pointerup', () => { dragging = false; });
    r.addEventListener('change', () => { dragging = false; });
    r.addEventListener('input', () => { const a = ctx.action(w.actions[0]); if (a) { n.textContent = r.value; send(a, Number(r.value)); } });
    return c => {
      const a = c.action(w.actions[0]);
      if (!a || !a.param) { n.textContent = '—'; r.disabled = true; return ''; }
      r.disabled = false; r.min = a.param.min; r.max = a.param.max; r.step = a.param.step || 1; u.textContent = a.param.unit || '';
      const s = actionState(a, c);
      if (!dragging && s != null) { r.value = s; n.textContent = Math.round(s); }
      return '';
    };
  } },
  MEDIA: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="media"></div><input type="range" min="0" max="100" step="1">`;
    const m = body.querySelector('.media'), r = body.querySelector('input');
    const ids = ['media.prev', 'media.play_pause', 'media.next', 'volume.mute'];
    let key = null, btns = [], dragging = false;
    r.addEventListener('pointerdown', () => { dragging = true; });
    r.addEventListener('pointerup', () => { dragging = false; });
    r.addEventListener('input', () => { const a = ctx.action('volume.set'); if (a) ctx.run(a, Number(r.value), true); });
    return c => {
      const k = ids.map(id => (c.action(id) ? 1 : 0)).join('');
      if (k !== key) {
        key = k; m.innerHTML = '';
        btns = ids.map(id => { const a = c.action(id); const b = actionButton(a, c, id === 'media.play_pause' ? 'main' : ''); m.appendChild(b); return [a, b]; });
      }
      for (const [a, b] of btns) if (a && a.id === 'volume.mute') b.classList.toggle('on', !!actionState(a, c));
      const v = c.val('audio.volume'); if (!dragging && v != null) r.value = v;
      r.hidden = !c.action('volume.set');
      return '';
    };
  } },
  CLOCK: { needs: null, build(w, body, ctx) {
    body.classList.add('center');
    body.innerHTML = `<div class="big num"></div><div class="sub"></div>`;
    const t = body.firstChild, d = body.lastChild;
    return c => {
      const now = new Date();
      t.textContent = now.toLocaleTimeString(c.locale, { hour: '2-digit', minute: '2-digit', second: w.cols > 1 ? '2-digit' : undefined });
      d.textContent = now.toLocaleDateString(c.locale, { weekday: 'long', day: 'numeric', month: 'long' });
      return '';
    };
  } },
  HARDWARE: { needs: null, build(w, body, ctx) {
    body.innerHTML = '<div class="rows hw"></div>';
    const rows = body.firstChild; let f = null, key = null, items = [];
    return c => {
      if (c.catalogVersion !== key) {
        key = c.catalogVersion; f = finder(c.catalog); rows.innerHTML = '';
        const defs = [['CPU', f.cpuLoad, f.cpuTemp], ['GPU', f.gpuLoad, f.gpuTemp], ['RAM', f.ram, null]].filter(d => d[1]);
        items = defs.map(([name, load, temp]) => {
          const r = h(`<div class="r"><b style="width:40px;flex:none">${name}</b><div class="bar" style="flex:1"><i></i></div><span class="v small dim t"></span><span class="v l" style="min-width:52px;text-align:right"></span></div>`);
          rows.appendChild(r); return { load, temp, l: r.querySelector('.l'), t: r.querySelector('.t'), bar: r.querySelector('i') };
        });
      }
      for (const it of items) {
        const v = c.val(it.load); it.l.textContent = fmt(v, '%'); it.bar.style.width = Math.min(100, v || 0) + '%';
        it.t.textContent = it.temp ? fmt(c.val(it.temp), '°C') : '';
      }
      return '';
    };
  } },
  NETWORK: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="rows">
      <div class="r"><span class="n">↓ ${T('n.down')}</span><b class="v d">—</b></div>
      <div class="r"><span class="n">↑ ${T('n.up')}</span><b class="v u">—</b></div>
      <div class="r"><span class="n">${T('n.ping')}</span><span class="v p">—</span></div></div>`;
    const d = body.querySelector('.d'), u = body.querySelector('.u'), p = body.querySelector('.p');
    return c => {
      const n = mainNic(c);
      d.textContent = n ? fmt(c.val(n + '.down'), 'B/s') : '—';
      u.textContent = n ? fmt(c.val(n + '.up'), 'B/s') : '—';
      p.textContent = fmt(c.val('ping.internet'), 'ms');
      const info = n && c.info(n + '.down'); body.title = info ? info.group : '';
      return '';
    };
  } },
  STORAGE: { needs: null, build(w, body, ctx) {
    body.innerHTML = '<div class="rows"></div>';
    const rows = body.firstChild; let key = null, items = [];
    return c => {
      if (c.catalogVersion !== key) {
        key = c.catalogVersion; rows.innerHTML = '';
        items = finder(c.catalog).volumes.map(id => {
          const base = id.slice(0, -5), info = c.info(id);
          const r = h(`<div class="col"><div class="r"><span class="n">${icon('save')} ${esc(info ? info.group : base)}</span><span class="v small"></span></div><div class="bar"><i></i></div></div>`);
          r.querySelector('svg').style.cssText = 'width:15px;height:15px;vertical-align:-3px;color:var(--acc)';
          rows.appendChild(r); return { id, base, v: r.querySelector('.v'), bar: r.querySelector('i') };
        });
        if (!items.length) rows.innerHTML = `<div class="sub">${T('w.no_volumes')}</div>`;
      }
      let lv = '';
      for (const it of items) {
        const load = c.val(it.id), used = c.val(it.base + '.used'), total = c.val(it.base + '.total');
        it.v.textContent = used != null && total ? `${fmt(used, 'B')} / ${fmt(total, 'B')} · ${fmt(load, '%')}` : fmt(load, '%');
        it.bar.style.width = Math.min(100, load || 0) + '%';
        it.bar.style.background = load >= 95 ? 'var(--crit)' : load >= 85 ? 'var(--warn)' : '';
      }
      return lv;
    };
  } },
  STATUS: { needs: null, build(w, body, ctx) {
    body.innerHTML = '<div class="rows stat"></div>';
    const rows = body.firstChild;
    return c => {
      const s = c.stats;
      const line = (k, v) => `<div class="r"><span class="n muted">${k}</span><span class="v">${esc(v)}</span></div>`;
      rows.innerHTML = line(T('s.pc'), s.host || '—') + line(T('s.agent'), s.agent || '—') + line(T('s.latency'), s.rtt != null ? `${Math.round(s.rtt)} ms` : '—')
        + line(T('s.frames'), `${s.fps.toFixed(1)}/s`) + line(T('s.sensors'), `${s.subscribed} / ${s.catalog}`)
        + line(T('s.data'), fmt(s.bps, 'B/s')) + line(T('s.since'), s.since ? dur((Date.now() - s.since) / 1000) : '—');
      // whole lines only: the ones that don't fit in the card are left out, never cut in half
      const end = rows.getBoundingClientRect().top + rows.clientHeight + 1;
      let cut = false;
      for (const r of rows.children) if (cut || (cut = r.getBoundingClientRect().bottom > end)) r.style.display = 'none';
      return '';
    };
  } },
};
const TYPE_ORDER = ['VALUE', 'GAUGE', 'BAR', 'CHART', 'PROCESSES', 'BUTTON', 'DECK', 'SLIDER', 'MEDIA', 'CLOCK', 'HARDWARE', 'NETWORK', 'STORAGE', 'STATUS', 'EMPTY'];

/** the sensors a widget needs from the PC */
function widgetSensors(w, ctx) {
  const out = new Set(w.sensors || []);
  const f = () => finder(ctx.catalog);
  switch (w.type) {
    case 'HARDWARE': { const x = f(); [x.cpuLoad, x.cpuTemp, x.gpuLoad, x.gpuTemp, x.ram].forEach(id => id && out.add(id)); break; }
    case 'NETWORK': for (const id of ctx.catalog.keys()) if (/^net\..+\.(down|up)$/.test(id)) out.add(id); out.add('ping.internet'); break;
    case 'STORAGE': for (const id of f().volumes) { const b = id.slice(0, -5); out.add(id); out.add(b + '.used'); out.add(b + '.total'); } break;
    case 'MEDIA': out.add('audio.volume'); out.add('audio.mute'); break;
    case 'FPS': ['fps.fps', 'fps.low1', 'fps.frametime'].forEach(id => out.add(id)); break;
    case 'BATTERIES':
      ['bat.level', 'bat.plugged', 'bat.time'].forEach(id => out.add(id));
      for (const id of ctx.catalog.keys()) if (/^bt\..+\.battery$/.test(id)) out.add(id);
      break;
    case 'PRIVACY': ['privacy.camera', 'privacy.mic', 'audio.mic_mute', 'session.locked'].forEach(id => out.add(id)); break;
  }
  for (const id of w.actions || []) { const a = ctx.action(id); if (a && a.state) out.add(a.state); }
  return out;
}
