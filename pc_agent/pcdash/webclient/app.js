/* SideDeck Hub web client: the Android app's dashboard in a browser (PC, tablet or phone).
   Speaks the same protocol (PROTOCOL.md) over a WebSocket served by the agent at /ws. */
'use strict';

const $ = id => document.getElementById(id);
// drawn inside the PC's dashboard editor: no connection and nothing saved; the editor feeds it
const EMBED = !!window.PCDASH_EMBED;
const store = {
  get(k, d) { if (EMBED) return d; try { const v = localStorage.getItem('pcd.' + k); return v == null ? d : JSON.parse(v); } catch { return d; } },
  set(k, v) { if (EMBED) return; try { localStorage.setItem('pcd.' + k, JSON.stringify(v)); } catch { /* private mode */ } },
  del(k) { try { localStorage.removeItem('pcd.' + k); } catch { /* ignore */ } },
};

/* ---------------------------------------------------------------- state */
const DEFAULT_SETTINGS = { lang: '', theme: 'dark', interval: 1000, cols: 0, rows: 0, fit: true, scroll: 'continuous', scrollDir: 'v', keyframeCheck: true, awake: true, zoom: 100, haptics: true, notify: true, alerts: true };
const S = {
  settings: (s => Object.assign(s, { cols: Math.min(10, +s.cols || 0), rows: Math.min(10, +s.rows || 0) }))(Object.assign({}, DEFAULT_SETTINGS, store.get('settings', {}))),
  modes: migrateModes(store.get('modes', null)),          // [{id,name,widgets}]
  active: store.get('active', null),
  deviceId: store.get('device', null),
  token: store.get('token', null),
  ws: null, connected: false, auth: null, authMsg: '', host: null,
  catalog: new Map(), catalogVersion: 0,
  actions: new Map(), profile: null, procs: null, info: {},
  layout: store.get('layout', null), layoutList: null,   // the layout shared on the PC that these modes follow
  ids: [], values: [], hist: new Map(), lastN: -1,
  rtt: null, frames: [], bytes: [], since: null,
  editing: false, retry: 0, retryTimer: null, denied: false,
};
if (!S.deviceId) { S.deviceId = uid(); store.set('device', S.deviceId); }
const HIST_MS = 2 * 3600 * 1000 + 60000;   // the longest chart window (2 h), with the PC's history

function lang() { return pickLang(S.settings.lang || navigator.language); }
function locale() { return { pt: 'pt-PT', en: 'en-GB', es: 'es-ES', fr: 'fr-FR', de: 'de-DE', it: 'it-IT' }[lang()]; }
function saveModes() { store.set('modes', S.modes); store.set('active', S.active); pushLayout(); }
/* layouts shared on the PC: every change goes to the PC, which passes it on live to the other devices using it */
let layoutTimer = null, applyingLayout = false;
function pushLayout() {
  if (!S.layout || applyingLayout) return;
  clearTimeout(layoutTimer);
  layoutTimer = setTimeout(() => send({ type: 'layout_save', id: S.layout.id, name: S.layout.name, modes: S.modes }), 600);
}
function applyLayout(m) {
  applyingLayout = true;
  S.modes = m.modes && m.modes.length ? migrateModes(m.modes) : S.modes;
  if (!S.modes.some(x => x.id === S.active)) S.active = S.modes[0] && S.modes[0].id;
  S.layout = { id: m.id, name: m.name }; store.set('layout', S.layout);
  saveModes(); applyingLayout = false;
  renderModes(); render(); sendModes();
}
function activeMode() { return (S.modes || []).find(m => m.id === S.active) || (S.modes || [])[0]; }

/* ---------------------------------------------------------------- context given to widgets */
const ctx = {
  get catalog() { return S.catalog; }, get catalogVersion() { return S.catalogVersion; },
  get procs() { return S.procs; }, get locale() { return locale(); },
  now: Date.now(),
  val(id) { const i = idx.get(id); return i == null ? null : S.values[i]; },
  info(id) { return S.catalog.get(id); },
  hist(id) { return S.hist.get(id) || []; },
  data(key) { return S.info[key] || null; },
  save() { saveModes(); },
  action(id) { return S.actions.get(id); },
  run: runAction,
  get stats() {
    const now = Date.now(), fr = S.frames.filter(t => now - t < 5000), by = S.bytes.filter(b => now - b[0] < 5000);
    return { host: S.host && S.host.host, agent: S.host && S.host.agent, rtt: S.rtt, fps: fr.length / 5, bps: by.reduce((a, b) => a + b[1], 0) / 5,
             subscribed: S.ids.length, catalog: S.catalog.size, since: S.since };
  },
};
let idx = new Map();

/* ---------------------------------------------------------------- connection */
function deviceName() {
  const ua = navigator.userAgent;
  const br = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Firefox\//.test(ua) ? 'Firefox' : /Chrome\//.test(ua) ? 'Chrome' : /Safari\//.test(ua) ? 'Safari' : 'Browser';
  const os = /iPad|Macintosh.*Mobile|Macintosh.*Touch/.test(ua) || (/Macintosh/.test(ua) && navigator.maxTouchPoints > 1) ? 'iPad'
    : /iPhone/.test(ua) ? 'iPhone' : /Android/.test(ua) ? (/Mobile/.test(ua) ? 'Android' : 'Android tablet')
    : /Windows/.test(ua) ? 'Windows' : /Mac OS X/.test(ua) ? 'Mac' : /Linux/.test(ua) ? 'Linux' : '';
  return `${br}${os ? ' · ' + os : ''} (web)`;
}

function connect() {
  clearTimeout(S.retryTimer);
  if (S.ws && S.ws.readyState <= 1) return;
  S.denied = false;
  setConn('wait', 'c.connecting');
  const ws = new WebSocket(`${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`);
  S.ws = ws;
  ws.onopen = () => {
    S.connected = true; S.lastN = -1; S.since = Date.now(); S.retry = 0;
    subKey = ''; S.ids = []; idx = new Map();   // a new connection needs a new subscribe
    send({ type: 'hello', proto: 2, app: 'web-1.1.3', device: deviceName(), device_id: S.deviceId,
           features: ['compact', 'delta', 'actions', 'auth', 'token', 'profiles', 'modes', 'info', 'notify', 'ask', 'history', 'layouts', 'dash', 'view'], token: S.token || undefined, lang: lang() });
  };
  ws.onmessage = ev => { S.bytes.push([Date.now(), ev.data.length]); let m; try { m = JSON.parse(ev.data); } catch { return; } handle(m); };
  ws.onclose = () => {
    if (S.ws !== ws) return;
    S.connected = false; S.ws = null; S.since = null;
    if (S.denied) return;
    if (document.hidden) { setConn('wait', 'c.connecting'); return; }   // reconnects when shown
    const delay = [1000, 2000, 3000, 5000, 10000, 15000][Math.min(S.retry++, 5)];
    setConn('err', 'c.retry', { s: Math.round(delay / 1000) });
    S.retryTimer = setTimeout(connect, delay);
  };
  ws.onerror = () => {};
}
function send(m) { if (S.ws && S.ws.readyState === 1) S.ws.send(JSON.stringify(m)); }

let connState = ['wait', 'c.connecting', null];
function setConn(kind, key, vars) {
  connState = [kind, key, vars];
  $('connDot').className = 'dot ' + kind;
  $('connText').textContent = T(key, vars);
  document.title = (S.host ? S.host.host + ' · ' : '') + 'SideDeck Hub';
}

function handle(m) {
  switch (m.type) {
    case 'auth':
      S.auth = m.state; S.authMsg = m.msg || '';
      if (m.token) { S.token = m.token; store.set('token', m.token); }
      if (m.state === 'approved') { hideOverlay(); sendModes(); sendScreen(); if (S.layout) send({ type: 'layout_load', id: S.layout.id }); }
      else if (m.state === 'denied') { S.denied = true; showDenied(); }
      else showPending();
      break;
    case 'hello':
      S.host = m; $('hostName').textContent = m.host || 'SideDeck Hub';
      setConn('ok', 'c.connected'); break;
    case 'catalog':
      S.catalog = new Map(m.sensors.map(s => [s.id, s])); S.catalogVersion++;
      // first time: the modes are made from the sensors, after approval, so tell the PC about them now
      if (!S.modes || !S.modes.length) { S.modes = defaultModes(S.catalog); S.active = S.modes[0].id; saveModes(); renderModes(); sendModes(); }
      render(); break;
    case 'actions':
      S.actions = new Map(m.list.map(a => [a.id, a])); S.catalogVersion++; render(); break;
    case 'subscribed':
      S.ids = m.ids; idx = new Map(m.ids.map((id, i) => [id, i])); S.values = new Array(m.ids.length).fill(null);
      // the PC keeps 2 h of history: fill the charts with what came before this connection
      { const want = m.ids.filter(id => !(S.hist.get(id) || []).length || S.hist.get(id)[0][0] > Date.now() - 60000);
        if (want.length) send({ type: 'history', ids: want }); }
      break;
    case 'history':
      for (const [id, pts] of Object.entries(m.series || {})) {
        const a = S.hist.get(id) || [], first = a.length ? a[0][0] : Infinity;
        S.hist.set(id, pts.filter(p => p[0] < first - 1000).concat(a));
      }
      dirty = true; break;
    case 'layout': if (S.layout && m.id === S.layout.id) applyLayout(m); break;
    // the PC's dashboard editor: it reads this dashboard and sends one back (PROTOCOL.md section 13)
    case 'dash_get': send({ type: 'dash', modes: S.modes, active: S.active, screen: screenInfo() }); break;
    case 'dash_set':
      if (Array.isArray(m.modes) && m.modes.length) {
        if (dlg.open) dlg.close();
        setEditing(false);
        S.modes = migrateModes(m.modes);
        S.active = S.modes.some(x => x.id === m.active) ? m.active : (S.modes.some(x => x.id === S.active) ? S.active : S.modes[0].id);
        saveModes(); renderModes(); render(); sendModes();
        toast(T('w.dash_from_pc'));
        send({ type: 'dash_ok' });
      }
      break;
    // the scrolling chosen in the PC's editor (continuous / by page, vertical / horizontal)
    case 'view': {
      const scroll = m.scroll === 'pages' ? 'pages' : 'continuous', dir = m.dir === 'h' ? 'h' : 'v';
      // the grid of each rotation, when the PC sends one: it wins over Settings until they change
      const n = v => Math.max(0, Math.min(10, Math.round(+v || 0)));
      const grid = m.grid && typeof m.grid === 'object' ? Object.fromEntries(['portrait', 'landscape'].filter(o => m.grid[o])
        .map(o => [o, { cols: n(m.grid[o].cols), rows: n(m.grid[o].rows) }])) : null;
      const newGrid = grid && Object.keys(grid).length ? Object.assign({}, S.settings.grid, grid) : S.settings.grid;
      const look = {};
      if ([80, 90, 100, 110, 125, 150].includes(+m.zoom)) look.zoom = +m.zoom;
      if (+m.interval >= 100 && +m.interval <= 5000) look.interval = Math.round(+m.interval);
      if (m.theme === 'dark' || m.theme === 'light') look.theme = m.theme;
      const lookChanged = Object.keys(look).some(k => S.settings[k] !== look[k]);
      if (lookChanged || S.settings.scroll !== scroll || S.settings.scrollDir !== dir || JSON.stringify(newGrid) !== JSON.stringify(S.settings.grid)) {
        Object.assign(S.settings, look);
        S.settings.scroll = scroll; S.settings.scrollDir = dir; if (newGrid) S.settings.grid = newGrid;
        store.set('settings', S.settings); applySettings(); subKey = ''; render();
        if (dlg.open && $('sScroll')) settingsDialog();     // the settings dialog shows the new choice
      }
      sendScreen();
      break;
    }
    case 'layout_saved': S.layout = { id: m.id, name: m.name }; store.set('layout', S.layout); paintLayouts(); break;
    case 'layouts': S.layoutList = m.list; paintLayouts(); break;
    case 'k':
      S.values = m.v.slice(); frame(m); break;
    case 'd':
      if (S.lastN >= 0 && m.n !== S.lastN + 1) send({ type: 'key' });
      for (let i = 0; i + 1 < m.c.length; i += 2) S.values[m.c[i]] = m.c[i + 1];
      frame(m); break;
    case 'data':   // v1 format, only if the PC doesn't speak compact
      for (const [id, v] of Object.entries(m.v)) { const i = idx.get(id); if (i != null) S.values[i] = v; }
      frame({ n: m.seq, t: m.t }); break;
    case 'pong': S.rtt = Date.now() - m.c; break;
    case 'procs': S.procs = m; break;
    case 'profile': S.profile = m.id ? m : null; renderProfile(); break;
    case 'info': if (m.data == null) delete S.info[m.key]; else S.info[m.key] = m.data; dirty = true; break;
    case 'notify':
      if (S.settings.notify) { toast(m.text ? `${m.title}: ${m.text}` : m.title, m.level === 'crit' || m.level === 'warn'); buzz(m.level === 'crit' ? [200, 100, 200] : 40); systemNotify(m.title, m.text); }
      break;
    case 'ask': askDialog(m); break;
    case 'ask_done': if (openAsk && openAsk.id === m.id) { openAsk = null; if (dlg.open) dlg.close(); } break;
    case 'set_mode':
      if ((S.modes || []).some(x => x.id === m.id)) { S.active = m.id; saveModes(); renderModes(); render(); sendModes(); }
      break;
    case 'action_result': {
      const b = pendingAct.get(m.req); pendingAct.delete(m.req);
      if (b) b.classList.remove('busy');
      if (!m.ok || !silentAct.has(m.req)) toast(m.msg || (m.ok ? 'OK' : T('a.failed')), !m.ok);
      silentAct.delete(m.req); break;
    }
  }
}

function frame(m) {
  S.lastN = m.n;
  const now = Date.now();
  S.frames.push(now); while (S.frames.length && now - S.frames[0] > 5000) S.frames.shift();
  while (S.bytes.length && now - S.bytes[0][0] > 5000) S.bytes.shift();
  // every frame adds the current value of every subscribed sensor to the history (PROTOCOL.md §3)
  S.ids.forEach((id, i) => {
    let a = S.hist.get(id); if (!a) S.hist.set(id, a = []);
    a.push([now, S.values[i]]);
    while (a.length && now - a[0][0] > HIST_MS) a.shift();
  });
  dirty = true;
}

/* ---------------------------------------------------------------- subscription */
let subKey = '';
function subscribe() {
  const mode = activeMode();
  if (!mode || S.auth !== 'approved' || !S.catalog.size) return;
  const ids = new Set(); let procs = false;
  for (const w of mode.widgets) { widgetSensors(w, ctx).forEach(id => ids.add(id)); if (TYPES[w.type] && TYPES[w.type].procs) procs = true; }
  for (const id of S.previewIds || []) ids.add(id);
  for (const id of (S.profile && S.profile.actions) || []) { const a = S.actions.get(id); if (a && a.state) ids.add(a.state); }
  const list = [...ids].filter(id => S.catalog.has(id));
  S.wantIds = list; S.wantProcs = procs;
  const key = list.join(',') + '|' + S.settings.interval + '|' + procs;
  if (key === subKey && S.ids.length) return;
  subKey = key;
  send({ type: 'subscribe', ids: list, interval: S.settings.interval, procs });
}

function sendModes() {
  if (S.auth !== 'approved' || !S.modes) return;
  send({ type: 'modes', list: S.modes.map(m => ({ id: m.id, name: m.name })), active: activeMode() && activeMode().id });
}

/* ---------------------------------------------------------------- actions */
let reqN = 1;
const pendingAct = new Map(), silentAct = new Set();
function runAction(a, value, silent) {
  if (S.editing || !a) return;
  const go = () => {
    const req = reqN++;
    if (!silent) buzz(12);
    const m = { type: 'action', id: a.id, req };
    if (value !== undefined) m.value = value;
    if (silent) silentAct.add(req);
    send(m);
  };
  if (a.confirm) confirmDlg(T('a.confirm', { name: a.name }), go); else go();
}

/* ---------------------------------------------------------------- rendering */
let updaters = [], dirty = true;
/** columns and rows per screen of a rotation (0 = automatic): the ones the PC's editor set, else Settings */
function gridOf(land) {
  const g = S.settings.grid && S.settings.grid[land ? 'landscape' : 'portrait'];
  return g ? { cols: g.cols || 0, rows: g.rows || 0 } : { cols: S.settings.cols || 0, rows: S.settings.rows || 0 };
}
const isLand = () => innerWidth > innerHeight;
/** the rotation whose places the widgets take: the device's, or the editor frame's (embedded) */
function orientNow() { return EMBED && embedOrient ? embedOrient : isLand() ? 'landscape' : 'portrait'; }
function columns() {
  const w = window.innerWidth, c = gridOf(isLand()).cols;
  if (c) return c;
  return w < 420 ? 2 : w < 700 ? 3 : w < 1000 ? 4 : w < 1400 ? 5 : w < 1900 ? 6 : 8;
}
function applyLayoutVars() {
  const n = columns();
  document.documentElement.style.setProperty('--cols', n);
  fitGrid();
  return n;
}
/* Fit to the screen: the row height is a share of the visible height (and the column width a share
   of the width), so the screen shows whole rows: no widget is cut at the bottom edge. The number
   of rows per screen is the one closest to the usual row height of this screen size; a widget is
   never taller than the screen. */
/* Where each widget goes, in cells. A widget moved by hand (in the PC's editor, or in edit mode here)
   keeps its place in each rotation: pos.portrait / pos.landscape = {x, y}, 0-based column and row, and
   spaces may stay empty. The others go in the first free place from the top left (like CSS grid
   dense), below the placed ones when the mode has any. With pages of `pr` rows a widget never crosses
   into the next page. Returns [{x, y, w, h}] in the widgets' order.
   (The same code is in the PC's editor, webui/index.html: keep the two the same.) */
function layoutGrid(widgets, cols, pr, maxH, orient) {
  const used = [], out = new Array(widgets.length), cap = Math.min(maxH || 99, pr || 99);
  const fits = (x, y, w, h) => {
    if (pr && (y % pr) + h > pr) return false;
    for (let r = y; r < y + h; r++) for (let c = x; c < x + w; c++) if (used[r] && used[r][c]) return false;
    return true;
  };
  const take = (x, y, w, h) => { for (let r = y; r < y + h; r++) for (let c = x; c < x + w; c++) (used[r] = used[r] || [])[c] = true; };
  const size = wd => [Math.min(cols, wd.cols || 1), Math.min(cap, wd.rows || 1)];
  let below = 0;
  widgets.forEach((wd, i) => {
    const p = wd.pos && wd.pos[orient]; if (!p) return;
    const [w, h] = size(wd);
    const x = Math.max(0, Math.min(cols - w, p.x | 0));
    let y = Math.max(0, p.y | 0);
    if (pr && (y % pr) + h > pr) y = (Math.floor(y / pr) + 1) * pr;   // it would cross into the next page: at its top
    if (!fits(x, y, w, h)) return;                                     // in the way of another one: it goes below
    take(x, y, w, h); out[i] = { x, y, w, h }; below = Math.max(below, y + h);
  });
  widgets.forEach((wd, i) => {
    if (out[i]) return;
    const [w, h] = size(wd);
    for (let y = below, done = false; !done; y++)
      for (let x = 0; x + w <= cols && !done; x++)
        if (fits(x, y, w, h)) { take(x, y, w, h); out[i] = { x, y, w, h }; done = true; }
  });
  return out;
}
/** the places after moving widget i to cell (x, y): it takes that place, and a widget in the way moves
    down in its column to the next free place (and so on below it); the others stay where they are */
function layoutDrop(widgets, i, x, y, cols, pr, maxH, orient) {
  const L = layoutGrid(widgets, cols, pr, maxH, orient).map((p, j) => {
    const q = widgets[j].pos && widgets[j].pos[orient];
    return q ? { x: Math.max(0, Math.min(cols - p.w, q.x | 0)), y: Math.max(0, q.y | 0), w: p.w, h: p.h } : p;
  });
  const me = L[i], used = [], out = new Array(widgets.length);
  const fits = (x, y, w, h) => {
    if (pr && (y % pr) + h > pr) return false;
    for (let r = y; r < y + h; r++) for (let c = x; c < x + w; c++) if (used[r] && used[r][c]) return false;
    return true;
  };
  const take = (x, y, w, h) => { for (let r = y; r < y + h; r++) for (let c = x; c < x + w; c++) (used[r] = used[r] || [])[c] = true; };
  x = Math.max(0, Math.min(cols - me.w, x)); y = Math.max(0, y);
  if (pr && (y % pr) + me.h > pr) y = Math.floor(y / pr) * pr + pr - me.h;
  take(x, y, me.w, me.h); out[i] = { x, y, w: me.w, h: me.h };
  L.map((p, j) => [p, j]).filter(([, j]) => j !== i).sort((a, b) => a[0].y - b[0].y || a[0].x - b[0].x).forEach(([p, j]) => {
    let yy = p.y; while (!fits(p.x, yy, p.w, p.h)) yy++;
    take(p.x, yy, p.w, p.h); out[j] = { x: p.x, y: yy, w: p.w, h: p.h };
  });
  return out;
}
/** every widget keeps the place it has now in this rotation */
function layoutKeep(widgets, L, orient) {
  widgets.forEach((wd, i) => { if (L[i]) wd.pos = Object.assign({}, wd.pos, { [orient]: { x: L[i].x, y: L[i].y } }); });
}
/** where widgets land: [{top, end}] in rows (a widget at most `maxRows` tall) */
function gridPlace(widgets, cols, maxRows, orient) {
  return layoutGrid(widgets, cols, 0, maxRows, orient || (isLand() ? 'landscape' : 'portrait')).map(p => ({ top: p.y, end: p.y + p.h }));
}
/** Fit to the screen: how many rows a screen of height h shows, and their height. The rows share the
    height (as the columns share the width), so the screen shows whole rows; of the counts near the
    usual row height `base`, the one where no widget crosses the bottom of a screen wins. */
function fitChoose(h, base, gap, cols, widgets, orient) {
  const n0 = Math.max(1, Math.round((h + gap) / (base + gap)));
  let best = null;
  for (let n = Math.max(1, n0 - 2); n <= n0 + 2; n++) {
    const row = (h - (n - 1) * gap) / n;
    if (n !== n0 && (row < Math.max(56, base * 0.72) || row > base * 1.45)) continue;
    let cuts = 0;
    for (const p of gridPlace(widgets || [], cols, n, orient)) if (Math.floor(p.top / n) !== Math.floor((p.end - 1) / n)) cuts++;
    const score = cuts * 1000 + Math.abs(row - base) / base * 100;
    if (!best || score < best.score) best = { n, row: Math.max(40, Math.floor(row * 100) / 100), score, cuts };
  }
  return best;
}
/** a set number of rows per screen (Settings > Rows): they share the height h */
const rowsSet = (h, gap, n) => ({ n, row: Math.max(24, Math.floor((h - (n - 1) * gap) / n * 100) / 100), cuts: 0 });
let fitN = 0, fitBase = 0, fitH = 0, fitProbe = null, embedRows = 0, embedPg = { rows: 0, dir: 'v' }, embedOrient = '';
/** the visible height of the page, in CSS px: the small viewport height (with the phone browser's
    address bar shown), so scrolling, which hides the bar, doesn't change the size of the widgets */
function viewH() {
  if (!fitProbe) {
    fitProbe = document.createElement('div');
    fitProbe.style.cssText = 'position:fixed;left:0;top:0;width:0;visibility:hidden;pointer-events:none;height:100vh;height:100svh';
    document.body.appendChild(fitProbe);
  }
  let hgt = fitProbe.offsetHeight || innerHeight;
  // a browser without svh (Chrome before 108) gives 100vh: the height with the address bar hidden, so
  // the last row would be under the bar. The smallest height seen in this rotation stands in for it
  // (a much smaller one is the keyboard, not the bar)
  if (!HAS_SVH) {
    const o = innerWidth > innerHeight ? 'l' : 'p';
    if (innerHeight > hgt * 0.6) minIH[o] = Math.min(minIH[o] || Infinity, innerHeight);
    if (minIH[o]) hgt = Math.min(hgt, minIH[o]);
  }
  return hgt / zoomOf();   // the page zoom makes each CSS px bigger
}
const HAS_SVH = !!(window.CSS && CSS.supports && CSS.supports('height', '100svh')), minIH = {};
/** the space kept free at the top of the page: the bar while editing, otherwise a small margin (the
    bar floats over the dashboard and hides 5 s after the last touch, so the widgets get the height) */
function topSpace() { return S.editing ? ($('top').offsetHeight || 0) : 10; }
function fitGrid() {
  const g = $('grid');
  const setRows = gridOf(isLand()).rows;
  if (!S.settings.fit && !setRows) { g.style.removeProperty('--row'); fitN = 0; return 0; }
  const rs = getComputedStyle(document.documentElement);
  const base = parseFloat(rs.getPropertyValue('--row')) || 150, gap = parseFloat(rs.getPropertyValue('--gap')) || 14;
  const pb = parseFloat(getComputedStyle(document.body).paddingBottom) || gap;
  const m = activeMode();
  fitH = viewH() - topSpace() - pb; fitBase = base;
  const f = setRows ? rowsSet(fitH, gap, setRows) : fitChoose(fitH, base, gap, columns(), m ? m.widgets : [], orientNow());
  g.style.setProperty('--row', f.row + 'px');
  return fitN = f.n;
}

// another mode starts at its top, not at the scroll position of the previous one
let shownMode = null;
if ('scrollRestoration' in history) history.scrollRestoration = 'manual';   // a reload also starts at the top
function render() {
  fitTop();
  const n = applyLayoutVars();
  lastCols = n; lastFit = fitN;
  const shown = activeMode() && activeMode().id;
  const changed = shown !== shownMode;
  if (changed) { if (shownMode !== null) window.scrollTo(0, 0); shownMode = shown; }
  const grid = $('grid'); grid.innerHTML = ''; updaters = [];
  if (changed) grid.scrollLeft = 0;
  grid.classList.toggle('editing', S.editing);
  document.body.classList.toggle('editing', S.editing);
  const mode = activeMode();
  $('empty').hidden = true;
  if (!mode) return;
  // by page, or sideways: the widgets go into pages of one screen each, none split between two
  // (edit mode always shows one continuous grid, to move widgets freely)
  // (in the PC's editor, the device's own way: embedSet)
  const dirH = EMBED ? embedPg.dir === 'h' : S.settings.scrollDir === 'h';
  const paged = !S.editing && (EMBED ? !!embedPg.rows : (S.settings.scroll === 'pages' || dirH));
  const pr = paged ? (EMBED ? embedPg.rows : pageRows()) : 0, pages = [];
  const capRows = EMBED ? embedRows : pr || fitN;
  const L = layoutGrid(mode.widgets, n, pr, capRows, orientNow()), where = paged ? L.map(p => Math.floor(p.y / pr)) : null;
  const snap = paged && !EMBED && S.settings.scroll === 'pages';
  grid.classList.toggle('paged', paged); grid.classList.toggle('h', paged && dirH); grid.classList.toggle('v', paged && !dirH);
  grid.classList.toggle('snap', snap);
  document.documentElement.classList.toggle('snap-v', snap && !dirH);
  if (paged) {
    grid.style.setProperty('--pr', pr);
    for (let p = 0, last = Math.max(0, ...where, 0); p <= last; p++) { const pg = document.createElement('div'); pg.className = 'gpage'; grid.appendChild(pg); pages.push(pg); }
  }
  mode.widgets.forEach((w, i) => {
    const t = TYPES[w.type] || TYPES.EMPTY;
    const el = h(`<section class="w" data-i="${i}"><div class="wh"><span class="wi"></span><span class="t"></span></div><div class="wb"></div>
      <div class="wedit"><button type="button" data-a="left">${icon('skip_previous')}</button><button type="button" data-a="right">${icon('skip_next')}</button>
      <button type="button" data-a="edit">${icon('edit')}</button><button type="button" data-a="del">${icon('trash')}</button></div></section>`);
    const at = L[i];
    el.style.gridColumn = `${at.x + 1} / span ${at.w}`;
    el.style.gridRow = `${(paged ? at.y % pr : at.y) + 1} / span ${at.h}`;
    setAcc(el, colorOf(w.color || 0));
    el.querySelector('.t').textContent = widgetTitle(w);
    el.querySelector('.wi').innerHTML = icon(widgetIcon(w));
    el.dataset.type = w.type;
    if (w.type === 'IMAGE' && !w.title) el.querySelector('.wh').remove();
    const upd = t.build(w, el.querySelector('.wb'), ctx);
    updaters.push([el, upd]);
    el.querySelectorAll('.wedit button').forEach(b => b.addEventListener('click', e => { e.stopPropagation(); editAction(b.dataset.a, i); }));
    if (S.editing) dragSetup(el);
    (paged ? pages[where[i]] : grid).appendChild(el);
  });
  if (S.editing) {
    const add = h(`<button class="add" type="button">${icon('plus')}<span>${T('e.add')}</span></button>`);
    add.style.gridColumn = `1 / span ${Math.min(n, 2)}`;
    add.style.gridRow = `${L.reduce((a, p) => Math.max(a, p.y + p.h), 0) + 1} / span 1`;
    add.addEventListener('click', () => widgetDialog(null));
    grid.appendChild(add);
  } else if (!mode.widgets.length) {
    $('empty').hidden = false; $('empty').textContent = T('e.empty');
  }
  dirty = true;
  subscribe();
  tick();
  paintDots();
  clearTimeout(screenT); screenT = setTimeout(sendScreen, 400);
}
/** rows in one screen: the fitted ones, or as many whole rows as fit */
function pageRows() {
  if (fitN) return fitN;
  const rs = getComputedStyle(document.documentElement);
  const row = parseFloat(rs.getPropertyValue('--row')) || 150, gap = parseFloat(rs.getPropertyValue('--gap')) || 14;
  const pb = parseFloat(getComputedStyle(document.body).paddingBottom) || gap;
  return Math.max(1, Math.floor((viewH() - topSpace() - pb + gap) / (row + gap)));
}
/* page dots: where you are, and a tap goes to that page */
function curPage() {
  const g = $('grid'), pgs = [...g.querySelectorAll('.gpage')];
  if (!pgs.length) return 0;
  const gr = g.getBoundingClientRect(), top = topSpace();
  const d = pg => { const r = pg.getBoundingClientRect(); return g.classList.contains('h') ? Math.abs(r.left - gr.left) : Math.abs(r.top - top); };
  return pgs.reduce((best, pg, k) => d(pg) < d(pgs[best]) ? k : best, 0);
}
function paintDots() {
  let d = $('pdots');
  if (!d) {
    d = document.createElement('div'); d.id = 'pdots'; document.body.appendChild(d);
    d.addEventListener('click', e => {
      const b = e.target.closest('button'); if (!b) return;
      const pg = $('grid').querySelectorAll('.gpage')[+b.dataset.k];
      if (pg) pg.scrollIntoView({ behavior: 'smooth', block: 'start', inline: 'start' });
    });
  }
  const n = $('grid').classList.contains('paged') ? $('grid').querySelectorAll('.gpage').length : 0;
  d.hidden = n < 2;
  if (n < 2) return;
  if (d.childElementCount !== n) d.innerHTML = Array.from({ length: n }, (_, k) => `<button type="button" data-k="${k}" aria-label="${k + 1}"></button>`).join('');
  const k = curPage();
  if (k !== d._k) { d._k = k; showDots(); }
  [...d.children].forEach((b, j) => b.classList.toggle('on', j === k));
}
let dotsT = null;
function showDots() {
  const d = $('pdots'); if (!d) return;
  d.classList.add('show'); clearTimeout(dotsT);
  dotsT = setTimeout(() => d.classList.remove('show'), 5000);
}
let dotsRaf = 0;
const dotsSoon = () => { cancelAnimationFrame(dotsRaf); dotsRaf = requestAnimationFrame(() => { paintDots(); showDots(); }); };
window.addEventListener('scroll', dotsSoon, { passive: true });
$('grid').addEventListener('scroll', dotsSoon, { passive: true });
// sideways with a mouse wheel: the wheel turns the pages (or scrolls them, when continuous)
let wheelAt = 0;
$('grid').addEventListener('wheel', e => {
  const g = $('grid');
  if (!g.classList.contains('h') || Math.abs(e.deltaX) > Math.abs(e.deltaY)) return;
  e.preventDefault();
  if (!g.classList.contains('snap')) { g.scrollBy({ left: e.deltaY }); return; }
  if (Date.now() - wheelAt < 450) return;
  wheelAt = Date.now();
  const pgs = g.querySelectorAll('.gpage'), k = Math.max(0, Math.min(pgs.length - 1, curPage() + Math.sign(e.deltaY)));
  pgs[k].scrollIntoView({ behavior: 'smooth', block: 'nearest', inline: 'start' });
}, { passive: false });
function widgetTitle(w) {
  if (w.title) return w.title;
  if (w.sensors && w.sensors.length) { const s = S.catalog.get(w.sensors[0]); if (s) return s.name; }
  if (w.actions && w.actions.length === 1) { const a = S.actions.get(w.actions[0]); if (a) return a.name; }
  return T('t.' + w.type);
}

function tick() {
  ctx.now = Date.now();
  for (const [el, upd] of updaters) {
    let lv = '';
    try { lv = upd(ctx) || ''; } catch (e) { console.error(e); }
    el.classList.toggle('warn', lv === 'warn'); el.classList.toggle('crit', lv === 'crit');
  }
  profileTick();
  paintRanges();
  fitAll();                                        // whole lines and parts only (widgets.js)
  dirty = false;
}
setInterval(() => { if (dirty || updaters.length) tick(); }, 250);
/* reminders: a notice before and one when due, on this device (a message here, and a system notification) */
if (!EMBED) setInterval(() => { if (S.settings.alerts === false) return; const now = Date.now(), show = (title, text, info) => {
  remWindow(title, info);
  try {
    if ('Notification' in window && Notification.permission === 'granted') new Notification(title, { body: text, icon: 'icon-192.png', tag: 'pcdash-rem' });
  } catch { /* not allowed here */ }
}; remindersTick(S.modes, now, show); calendarTick(S.info.calendar, now, show); }, 20000);
/* a reminder that fired: a window in the middle with "Confirm"; several wait their turn (and the one after a dialog closes) */
const remQueue = [];
let remHooked = false;
function remWindow(title, info) {
  // (a dialog already open, as the settings: the reminder waits until it closes)
  if (!remHooked) { remHooked = true; dlg.addEventListener('close', () => { if (remQueue.length) setTimeout(() => { if (!dlg.open) remNext(); }, 300); }); }
  remQueue.push({ title, info });
  if (remQueue.length === 1 && !dlg.open) remNext();
}
function remNext() {
  const r = remQueue[0]; if (!r) return;
  const i = r.info || {};
  const tone = i.due ? 'crit' : 'warn';
  openDialog('', `<div class="rm-dlg ${tone}${i.cal ? ' cal' : ''}"><div class="rm-bell">${icon(i.cal ? 'calendar' : 'bell')}</div><b class="rm-dt">${esc(r.title)}</b>
      ${i.text ? `<div class="rm-dx">${esc(i.text)}</div>` : ''}<div class="sub">${esc(i.date || '')}</div><div class="rm-c num" data-st="${i.due ? 'due' : 'soon'}">${esc(i.left || '')}</div></div>`,
    [{ label: T('w.rem_ok'), cls: 'primary', click: () => { setTimeout(() => { remQueue.shift(); remNext(); }, 0); } }]);
}
const REM_BEFORE = [0, 15, 60, 180, 1440, 2880, 10080];
function remBeforeLabel(m) {
  if (!m) return T('e.rem_b0');
  return m < 60 ? T('e.rem_bm', { n: m }) : m < 1440 ? T('e.rem_bh', { n: m / 60 }) : m < 10080 ? T('e.rem_bd', { n: m / 1440 }) : T('e.rem_bw', { n: m / 10080 });
}
/** a date as datetime-local wants it, in local time: "2026-12-05T10:00" */
function localIso(d) { const p = n => String(n).padStart(2, '0'); return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`; }
setInterval(() => { if (S.ws && S.ws.readyState === 1) send({ type: 'ping', c: Date.now(), rtt: S.rtt != null ? Math.round(S.rtt) : undefined }); }, 2000);

/* sliders: the filled part of the track follows the value (Chrome/Safari draw it with --p) */
function paintRanges() {
  document.querySelectorAll('input[type=range]').forEach(r => {
    const p = ((r.value - (r.min || 0)) / ((r.max || 100) - (r.min || 0) || 1) * 100).toFixed(1) + '%';
    if (r.style.getPropertyValue('--p') !== p) r.style.setProperty('--p', p);
  });
}
document.addEventListener('input', e => { if (e.target.type === 'range') paintRanges(); }, true);

/* the dashboard area, for the PC's editor: its size, the number of columns and the row height */
function screenInfo() {
  const grid = $('grid'), cs = getComputedStyle(grid);
  const land = innerWidth > innerHeight;
  // the other rotation, with the same rules as app.css and columns(): how the grid would be turned
  const other = gridSpec(innerHeight, innerWidth);
  const gap = Math.round(parseFloat(cs.columnGap) || 14);
  // fitted: h is the height the rows share plus one gap (the space under the last row)
  // (sideways pages: the grid's padding is outside the widgets' width)
  return { w: Math.round(grid.clientWidth - (parseFloat(cs.paddingLeft) || 0) - (parseFloat(cs.paddingRight) || 0)), h: Math.round(fitN ? fitH + gap : window.innerHeight - topSpace()),
           cols: columns(), row: Math.round(parseFloat(cs.gridAutoRows) || 150), gap,
           fit: !!fitN, base: fitN ? Math.round(fitBase) : undefined, rows: fitN || undefined, fixed: gridOf(land).rows ? true : undefined, grid: { portrait: gridOf(false), landscape: gridOf(true) },
           scroll: S.settings.scroll === 'pages' ? 'pages' : 'continuous', dir: S.settings.scrollDir === 'h' ? 'h' : 'v',
           zoom: S.settings.zoom || 100, interval: S.settings.interval, theme: S.settings.theme === 'light' ? 'light' : 'dark',
           dpr: window.devicePixelRatio || 1, orientation: land ? 'landscape' : 'portrait', platform: 'web',
           alt: Object.assign(other, { orientation: land ? 'portrait' : 'landscape' }) };
}
/** grid of a viewport of vw × vh CSS px: columns, row height, gap, and the area the widgets get */
function gridSpec(vw, vh) {
  const set = gridOf(vw > vh);
  const cols = set.cols || (vw < 420 ? 2 : vw < 700 ? 3 : vw < 1000 ? 4 : vw < 1400 ? 5 : vw < 1900 ? 6 : 8);
  const row = vw > vh && vh <= 500 ? 112 : vw <= 600 ? 128 : vw >= 2000 ? 200 : vw >= 1400 ? 170 : 150;
  const gap = 14, top = vw <= 600 ? 106 : vw > vh && vh <= 500 ? 46 : 58;
  const o = { w: Math.round(vw - 2 * gap), h: Math.round(vh - top), cols, row, gap };
  if (S.settings.fit || set.rows) {
    const m = activeMode(), f = set.rows ? rowsSet(o.h - gap, gap, set.rows) : fitChoose(o.h - gap, row, gap, cols, m ? m.widgets : [], vw > vh ? 'landscape' : 'portrait');
    Object.assign(o, { row: Math.round(f.row), rows: f.n, base: row, fit: true });
  }
  return o;
}
let lastScreen = '', screenT = null;
function sendScreen() {
  if (S.auth !== 'approved') return;
  const s = screenInfo(), key = JSON.stringify(s);
  if (key !== lastScreen) { lastScreen = key; send(Object.assign({ type: 'screen' }, s)); }
}
window.addEventListener('resize', () => { clearTimeout(screenT); screenT = setTimeout(sendScreen, 400); });

function renderModes() {
  const nav = $('modes'); nav.innerHTML = '';
  (S.modes || []).forEach(m => {
    const b = h(`<button class="chip" type="button"></button>`);
    b.textContent = m.name; b.classList.toggle('on', activeMode() && m.id === activeMode().id);
    b.addEventListener('click', () => { if (S.editing && m.id === S.active) { modeDialog(m); return; } S.active = m.id; saveModes(); renderModes(); render(); sendModes(); });
    nav.appendChild(b);
  });
  if (S.editing) {
    const add = h(`<button class="chip" type="button">+ ${T('m.new')}</button>`);
    add.addEventListener('click', () => modeDialog(null));
    nav.appendChild(add);
  }
}

/* PC profile: the actions for the app in front of the PC, above the dashboard */
let profUpd = null;
function renderProfile() {
  const bar = $('profileBar');
  if (!S.profile || !S.profile.actions || !S.profile.actions.length) { bar.hidden = true; profUpd = null; subscribe(); return; }
  bar.hidden = false;
  bar.innerHTML = `<div class="ph">${icon('apps')}<span></span></div><div class="wb"></div>`;
  bar.querySelector('.ph span').textContent = `${S.profile.name} · ${S.profile.app || ''}`;
  setAcc(bar, colorOf(2));
  const w = { type: 'DECK', actions: S.profile.actions, cols: columns(), rows: 1 };
  const body = bar.querySelector('.wb'); body.style.height = 'calc(var(--row) * .75)';
  profUpd = TYPES.DECK.build(w, body, ctx);
  subscribe();
}
function profileTick() { if (profUpd) profUpd(ctx); }

/* ---------------------------------------------------------------- overlays, toast, dialogs */
function showOverlay(html) { $('overlayCard').innerHTML = html; $('overlay').hidden = false; }
function hideOverlay() { $('overlay').hidden = true; }
function showPending() {
  showOverlay(`<div class="spinner"></div><h2>${T('o.pending')}</h2><p class="muted">${esc(T('o.pending_hint'))}</p><p class="small dim">${esc(deviceName())}</p>`);
  setConn('wait', 'c.pending');
}
function showDenied() {
  showOverlay(`<h2>${T('o.denied')}</h2><p class="muted">${T('o.denied_hint')}</p><button class="btn primary" type="button" id="btnRetry">${T('o.retry')}</button>`);
  $('btnRetry').addEventListener('click', () => { hideOverlay(); connect(); });
  setConn('err', 'o.denied');
}
let toastT = null;
function toast(text, err) {
  const t = $('toast'); t.textContent = text; t.className = 'toast' + (err ? ' err' : ''); t.hidden = false;
  clearTimeout(toastT); toastT = setTimeout(() => { t.hidden = true; }, 2600);
}

const dlg = $('dlg'), form = $('dlgForm');
dlg.addEventListener('close', () => { if (S.previewIds && S.previewIds.length) { S.previewIds = []; subscribe(); } });
// Enter in a field: the main button, never a plain close without saving
form.addEventListener('submit', e => { e.preventDefault(); const p = form.querySelector('.df .primary'); if (p) p.click(); });
function openDialog(title, bodyHtml, buttons) {
  // iPhone/iPad open a <select>'s picker as soon as it gets focus, and showModal() focuses the first
  // field: open the dialog without its fields, add them right after, and ignore taps for a moment
  // (the tap that opened the dialog must not land on the field now under the finger)
  form.innerHTML = `<div class="dh" tabindex="-1" autofocus></div><div class="db"></div><div class="df"></div>`;
  form.querySelector('.dh').textContent = title;
  const foot = form.querySelector('.df');
  for (const b of buttons) {
    const el = h(`<button class="btn ${b.cls || ''}" type="button"></button>`); el.textContent = b.label;
    el.addEventListener('click', () => { if (b.click && b.click() === false) return; dlg.close(); });
    foot.appendChild(el);
  }
  if (!dlg.open) dlg.showModal();
  form.querySelector('.dh').focus({ preventScroll: true });
  const db = form.querySelector('.db');
  db.innerHTML = bodyHtml;
  db.style.pointerEvents = 'none';
  setTimeout(() => { db.style.pointerEvents = ''; }, 400);
  return form;
}
function confirmDlg(text, ok) {
  openDialog(T('a.confirm_title'), `<p>${esc(text)}</p>`, [{ label: T('b.cancel') }, { label: T('b.ok'), cls: 'primary danger', click: ok }]);
}

/* ---------------------------------------------------------------- edit mode */
function setEditing(on) {
  S.editing = on; $('btnEdit').classList.toggle('on', on);
  document.documentElement.classList.toggle('editing-bar', on);
  fitTop(); showBar();
  renderModes(); render();
}
function editAction(a, i) {
  const mode = activeMode(), list = mode.widgets;
  const o = orientNow(), n = columns();
  if ((a === 'left' || a === 'right') && list.some(w => w.pos && w.pos[o])) {   // placed by hand: one cell to the side
    const p = layoutGrid(list, n, 0, fitN, o)[i];
    layoutKeep(list, layoutDrop(list, i, p.x + (a === 'left' ? -1 : 1), p.y, n, 0, fitN, o), o);
  } else if (a === 'left' && i > 0) [list[i - 1], list[i]] = [list[i], list[i - 1]];
  else if (a === 'right' && i < list.length - 1) [list[i + 1], list[i]] = [list[i], list[i + 1]];
  else if (a === 'edit') return widgetDialog(list[i]);
  else if (a === 'del') return confirmDlg(T('e.delete_q'), () => { list.splice(i, 1); saveModes(); render(); });
  saveModes(); render();
}
/* Moving a widget in edit mode, with the mouse or a finger: a copy follows the pointer and the grid
   shows at once the cell where it would land, empty or not (a widget in the way moves down); letting
   go keeps those places, Esc puts it back. Mouse: press and move. Touch: hold a moment, then move (a quick swipe
   still scrolls the page). */
const HOLD_MS = 280;
let drag = null;
function zoomOf() { return S.settings.zoom && S.settings.zoom !== 100 ? S.settings.zoom / 100 : 1; }
function dragSetup(el) {
  el.addEventListener('pointerdown', e => {
    if (e.pointerType !== 'mouse' || e.button !== 0 || e.target.closest('.wedit') || drag) return;
    const x0 = e.clientX, y0 = e.clientY;
    const off = () => { removeEventListener('pointermove', move); removeEventListener('pointerup', off); };
    const move = m => {
      if (Math.hypot(m.clientX - x0, m.clientY - y0) < 6) return;
      off(); dragStart(el, x0, y0, true); dragMove(m.clientX, m.clientY);
    };
    addEventListener('pointermove', move); addEventListener('pointerup', off);
  });
  // touch: HTML drag and drop doesn't work with fingers; the widget's own touch events drive it
  // (it stays in the page, hidden, while a placeholder takes its place)
  let timer = null, x0 = 0, y0 = 0;
  const stop = () => { clearTimeout(timer); timer = null; };
  el.addEventListener('touchstart', e => {
    if (e.touches.length !== 1 || e.target.closest('.wedit') || drag) return;
    x0 = e.touches[0].clientX; y0 = e.touches[0].clientY;
    timer = setTimeout(() => { timer = null; dragStart(el, x0, y0, false); buzz(25); }, HOLD_MS);
  }, { passive: true });
  el.addEventListener('touchmove', e => {
    const t = e.touches[0];
    if (!drag || drag.el !== el) {   // moved before the hold: it's a scroll, not a drag
      if (timer && Math.hypot(t.clientX - x0, t.clientY - y0) > 10) stop();
      return;
    }
    e.preventDefault();
    dragMove(t.clientX, t.clientY);
  }, { passive: false });
  el.addEventListener('touchend', () => { stop(); if (drag && drag.el === el) dragEnd(true); });
  el.addEventListener('touchcancel', () => { stop(); if (drag && drag.el === el) dragEnd(false); });
  el.addEventListener('contextmenu', e => e.preventDefault());   // a long press must not open the menu
}
function dragStart(el, x, y, mouse) {
  const z = zoomOf(), r = el.getBoundingClientRect();
  // the copy under the pointer (charts are canvases: copy their pixels too)
  const ghost = el.cloneNode(true);
  ghost.classList.add('ghost'); ghost.removeAttribute('data-i');
  const src = el.querySelectorAll('canvas');
  ghost.querySelectorAll('canvas').forEach((c, k) => { try { c.getContext('2d').drawImage(src[k], 0, 0); } catch { /* empty */ } });
  Object.assign(ghost.style, { left: r.left / z + 'px', top: r.top / z + 'px', width: r.width / z + 'px', height: r.height / z + 'px' });
  document.body.appendChild(ghost);
  // where it will land: a placeholder of the same size, in its place for now
  const ph = document.createElement('div');
  ph.className = 'w ph';
  ph.style.gridColumn = el.style.gridColumn; ph.style.gridRow = el.style.gridRow;
  setAcc(ph, el.style.getPropertyValue('--acc').trim());
  el.after(ph); el.classList.add('drag-src');
  drag = { el, ghost, ph, mouse, x0: x, y0: y, x, y, gx: x - r.left, gy: y - r.top, i: +el.dataset.i, L: null, raf: 0 };
  document.body.classList.add('dragging');
  addEventListener('keydown', dragKey);
  if (mouse) {
    drag.mm = e => dragMove(e.clientX, e.clientY);
    drag.mu = () => dragEnd(true);
    drag.mc = () => dragEnd(false);
    addEventListener('pointermove', drag.mm); addEventListener('pointerup', drag.mu); addEventListener('pointercancel', drag.mc);
  }
  // near the top or bottom edge the page scrolls by itself
  const loop = () => {
    if (!drag) return;
    const top = ($('top').offsetHeight || 0) * z + 30, bottom = innerHeight - 60, y = drag.y;
    const v = y < top ? -(top - y) / 4 : y > bottom ? (y - bottom) / 4 : 0;
    if (v) { const before = scrollY; scrollBy(0, v); if (scrollY !== before) dragMove(drag.x, drag.y); }
    drag.raf = requestAnimationFrame(loop);
  };
  drag.raf = requestAnimationFrame(loop);
}
function dragMove(x, y) {
  const d = drag; if (!d) return;
  d.x = x; d.y = y;
  const z = zoomOf();
  d.ghost.style.transform = `translate(${(x - d.x0) / z}px, ${(y - d.y0) / z}px) rotate(1deg) scale(1.03)`;
  // the cell under the widget's top left corner (where it was grabbed), rounded to the nearest one
  const g = $('grid'), gr = g.getBoundingClientRect(), cs = getComputedStyle(g), n = columns();
  const gap = parseFloat(cs.columnGap) || 14, row = parseFloat(cs.gridAutoRows) || 150;
  const inner = gr.width / z - (parseFloat(cs.paddingLeft) || 0) - (parseFloat(cs.paddingRight) || 0);
  const cw = (inner - gap * (n - 1)) / n;
  const px = (x - d.gx - gr.left) / z - (parseFloat(cs.paddingLeft) || 0), py = (y - d.gy - gr.top) / z - (parseFloat(cs.paddingTop) || 0);
  const cx = Math.round(px / (cw + gap)), cy = Math.round(py / (row + gap));
  if (d.cell && d.cell[0] === cx && d.cell[1] === cy) return;
  d.cell = [cx, cy];
  const ws = activeMode().widgets, o = orientNow();
  d.L = layoutDrop(ws, d.i, cx, cy, n, 0, fitN, o);
  // shown at once, changed only on drop: the placeholder where it lands, the others where they'd go
  const put = (e, p) => { e.style.gridColumn = `${p.x + 1} / span ${p.w}`; e.style.gridRow = `${p.y + 1} / span ${p.h}`; };
  g.querySelectorAll(':scope > .w[data-i]').forEach(e => { if (e !== d.el) put(e, d.L[+e.dataset.i]); });
  put(d.ph, d.L[d.i]);
  const add = g.querySelector(':scope > .add');
  if (add) add.style.gridRow = `${d.L.reduce((a, p) => Math.max(a, p.y + p.h), 0) + 1} / span 1`;
}
function dragKey(e) { if (e.key === 'Escape' && drag) { e.preventDefault(); dragEnd(false); } }
function dragEnd(keep) {
  const d = drag; if (!d) return;
  drag = null;
  cancelAnimationFrame(d.raf);
  d.ghost.remove();
  document.body.classList.remove('dragging');
  removeEventListener('keydown', dragKey);
  if (d.mouse) { removeEventListener('pointermove', d.mm); removeEventListener('pointerup', d.mu); removeEventListener('pointercancel', d.mc); }
  if (keep && d.L) { layoutKeep(activeMode().widgets, d.L, orientNow()); saveModes(); }
  render();
}

function sensorPicker(selected, max) {
  const groups = new Map();
  for (const s of S.catalog.values()) { const g = `${s.cat} · ${s.group}`; if (!groups.has(g)) groups.set(g, []); groups.get(g).push(s); }
  let html = `<input type="search" class="flt" placeholder="${T('e.search')}"><div class="pick">`;
  for (const [g, list] of groups) {
    html += `<div class="g">${esc(g)}</div>` + list.map(s => `<label data-q="${esc((s.name + ' ' + s.group + ' ' + s.id).toLowerCase())}">
      <input type="${max === 1 ? 'radio' : 'checkbox'}" name="sens" value="${esc(s.id)}" ${selected.includes(s.id) ? 'checked' : ''}>
      <span>${esc(s.name)}</span><span class="val" data-id="${esc(s.id)}">${esc(fmt(ctx.val(s.id), s.unit))}</span></label>`).join('');
  }
  return html + '</div>';
}
function actionPicker(selected, max, filter) {
  const list = [...S.actions.values()].filter(a => !filter || filter(a));
  const groups = new Map(); for (const a of list) { if (!groups.has(a.group)) groups.set(a.group, []); groups.get(a.group).push(a); }
  let html = `<div class="pick">`;
  for (const [g, l] of groups) html += `<div class="g">${esc(g)}</div>` + l.map(a => `<label>
    <input type="${max === 1 ? 'radio' : 'checkbox'}" name="act" value="${esc(a.id)}" ${selected.includes(a.id) ? 'checked' : ''}>
    ${icon(a.icon)}<span>${esc(a.name)}</span></label>`).join('');
  return html + (list.length ? '' : `<p class="muted" style="padding:10px">${T('w.no_actions')}</p>`) + '</div>';
}

/* the widget types as small live previews, to pick from */
function sampleWidget(type) {
  const f = finder(S.catalog), acts = [...S.actions.values()];
  const o = { cols: 1, rows: 1, color: TYPE_ORDER.indexOf(type) % COLORS };
  if (type === 'VALUE') o.sensors = [f.cpuTemp || f.cpuLoad].filter(Boolean);
  if (type === 'GAUGE') o.sensors = [f.cpuLoad].filter(Boolean);
  if (type === 'BAR') o.sensors = [f.ram, f.cpuLoad].filter(Boolean);
  if (type === 'CHART') o.sensors = [f.cpuLoad, f.gpuLoad].filter(Boolean);
  if (type === 'BUTTON') o.actions = acts.slice(0, 1).map(a => a.id);
  if (type === 'SLIDER') o.actions = S.actions.has('volume.set') ? ['volume.set'] : [];
  if (type === 'EMPTY') o.items = [{ id: 'a', text: T('w.note_s1') }, { id: 'b', text: T('w.note_s2') }];
  if (type === 'CHECKLIST') o.items = [{ id: 'a', text: '✓ …', done: true }, { id: 'b', text: '…', done: false }];
  if (type === 'REMINDER') { const d = new Date(Date.now() + 3 * 864e5); d.setHours(10, 0, 0, 0);
    o.rems = [{ id: 'r', at: localIso(d), text: T('w.rem_sample'), before: 1440 }]; o.cols = 2; }
  if (type === 'TIMER') o.tmr = { mode: 'down', min: 5 };
  if (type === 'RECENT') { o.rec = { show: 'all' }; o.cols = 2; o.rows = 2; }
  if (type === 'MONTH' || type === 'CLIPBOARD') { o.cols = 2; o.rows = 2; }
  if (type === 'FOOTBALL') { o.cols = 3; o.rows = 3; o.fb = { tabs: ['game', 'today', 'table', 'next'], tab: 'game' }; }
  const defCfg = {
    MIXER: [{ maxApps: '4', showMaster: '1', filter: '' }, 2, 2],
    FPS: [{ targetFps: '60', showGraph: '1', showGame: '1' }, 2, 1],
    OBS: [{ showScenes: '1', showAudio: '1', showReplay: '1' }, 2, 2],
    BATTERIES: [{ lowPct: '20', showPc: '1', showBt: '1' }, 2, 1],
    PRIVACY: [{ onAirLabel: 'ON AIR', showMicBtn: '1', showLock: '1' }, 2, 1],
    HA: [{ entities: '', cols: '2', showSensors: '1' }, 2, 2],
    DEV: [{ showRepos: '1', showPorts: '1', showDocker: '1' }, 2, 2],
    NOTES: [{ fontSize: 'md', editable: '1', maxLines: '12' }, 2, 2],
    WORLDCLOCK: [{ zones: 'Lisbon=Europe/Lisbon,New York=America/New_York,Tokyo=Asia/Tokyo', format24: '1', showDate: '1' }, 2, 1],
    FEED: [{ maxItems: '6', rotateSec: '0', sourceFilter: '' }, 2, 2],
    TICKER: [{ symbols: '', compact: '0', showChange: '1' }, 2, 1],
    POWER: [{ buttons: 'lock,monitor,sleep,restart', confirmAll: '0', cols: '2' }, 2, 1],
  }[type];
  if (defCfg) { o.cfg = Object.assign({}, defCfg[0]); o.cols = defCfg[1]; o.rows = defCfg[2]; }
  return W(type, o);
}
let galTimer = null;
function buildGallery(box, current, pick) {
  if (!box) return;
  clearInterval(galTimer);
  const ups = [];
  for (const [group, keys] of TYPE_GROUPS) {
   box.appendChild(h(`<div class="tgh">${esc(T(group))}</div>`));
   for (const k of keys) {
    const b = h(`<button type="button" class="tg${k === current ? ' on' : ''}" data-k="${k}"><section class="w tprev" data-type="${k}"><div class="wh"><span class="wi"></span><span class="t"></span></div><div class="wb"></div></section><span class="tl"></span></button>`);
    const sw = sampleWidget(k), sec = b.querySelector('section');
    setAcc(sec, colorOf(sw.color));
    b.querySelector('.t').textContent = widgetTitle(sw); b.querySelector('.tl').textContent = T('t.' + k);
    b.querySelector('.wi').innerHTML = icon(widgetIcon(sw));
    try { ups.push(TYPES[k].build(sw, b.querySelector('.wb'), ctx)); } catch (e) { console.error(k, e); }
    b.addEventListener('click', () => pick(k));
    box.appendChild(b);
   }
  }
  const run = () => { if (!document.body.contains(box)) { clearInterval(galTimer); return; } ctx.now = Date.now(); ups.forEach(u => { try { u(ctx); } catch { /* preview only */ } }); };
  run(); galTimer = setInterval(run, 1000);
  const on = box.querySelector('.tg.on'); if (on) setTimeout(() => on.scrollIntoView({ block: 'nearest' }), 0);
}
/* the same widget (type, sensors and actions) already in this mode */
function duplicate(w) {
  const key = x => JSON.stringify([x.type, [...(x.sensors || [])].sort(), [...(x.actions || [])].sort()]);
  return activeMode().widgets.some(x => key(x) === key(w));
}

function widgetDialog(orig) {
  const w = orig ? JSON.parse(JSON.stringify(orig)) : W('VALUE', { cols: 1, rows: 1, color: (activeMode().widgets.length) % COLORS });
  // step 1: pick the type in the gallery; step 2: the widget, big and live, above its settings
  let step = orig ? 2 : 1, prevTimer = null, prevT = null;
  const pickType = k => {
    const s = sampleWidget(k), t = TYPES[k];
    if (k !== w.type) {
      if (t.needs === 'sensors') w.sensors = (w.sensors && w.sensors.length ? w.sensors : s.sensors).slice(0, t.max);
      if (t.needs === 'actions') w.actions = (t.filter ? s.actions : (w.actions && w.actions.length ? w.actions : s.actions)).slice(0, t.max);
      if (k === 'EMPTY' && !w.text) w.text = '';
      if (k === 'REMINDER' && !w.rems) w.rems = [];
      if (k === 'EMPTY' && !w.items) w.items = [];
      if (k === 'IMAGE' && !w.img) w.img = { ids: [], every: 5, fit: 'cover', fx: 'fade', play: true, gif: true };
      if (k === 'TIMER' && !w.tmr) w.tmr = { mode: 'down', min: 5 };
      if (k === 'RECENT' && !w.rec) w.rec = { show: 'all' };
      if (k === 'FOOTBALL') { w.fb = w.fb || { tabs: ['game', 'today', 'table', 'next'], tab: 'game' }; w.cols = Math.max(3, w.cols || 1); w.rows = Math.max(3, w.rows || 1); }
      if (s.cfg && !w.cfg) w.cfg = Object.assign({}, s.cfg);
    }
    w.type = k; step = 2; draw();
  };
  const draw = () => {
    clearInterval(prevTimer);
    if (step === 1) {
      const f1 = openDialog(T('e.pick_type_title'), `<div class="tgal tgal-big" id="fGal"></div>`, [{ label: T('b.cancel') }]);
      buildGallery(f1.querySelector('#fGal'), orig ? w.type : null, pickType);
      return;
    }
    const t = TYPES[w.type];
    const sizes = (k, max) => Array.from({ length: max }, (_, i) => `<option ${w[k] === i + 1 ? 'selected' : ''}>${i + 1}</option>`).join('');
    let body = `<div class="wprev-head"><button type="button" class="btn" id="fBack">${icon('skip_previous')}<span>${T('e.types')}</span></button>
        <b>${esc(T('t.' + w.type))}</b></div><div class="wprev" id="fPrev"></div>
      <label class="f"><span>${T('e.title')}</span><input type="text" id="fTitle" maxlength="40" placeholder="${esc(T('e.auto'))}"></label>
      <div class="f2"><label class="f"><span>${T('e.width')}</span><select id="fCols">${sizes('cols', 10)}</select></label>
      <label class="f"><span>${T('e.height')}</span><select id="fRows">${sizes('rows', 10)}</select></label></div>
      <div class="f"><span>${T('e.color')}</span><div class="swatches">${swatchesHtml(w.color || 0, palNow(), icon('pencil'), icon('plus'))}</div><div class="pal-box"></div></div>`;
    if (t.needs === 'sensors') body += `<div class="f"><span>${T('e.sensors')} ${t.max > 1 ? `(≤ ${t.max})` : ''}</span>${sensorPicker(w.sensors, t.max)}</div>`;
    if (w.type === 'BAR' || w.type === 'CHART') body += `<div class="f"><span>${T('e.sens_colors')}</span><div class="sc-box"></div></div>`;
    if (t.needs === 'actions') body += `<div class="f"><span>${T('e.actions')}</span>${actionPicker(w.actions, t.max, t.filter)}</div>`;
    if (w.type === 'CHART') body += `<label class="f"><span>${T('e.window')}</span><select id="fWin">${[30, 60, 120, 300, 600, 1800, 3600, 7200].map(s =>
      `<option value="${s}" ${w.windowSec === s ? 'selected' : ''}>${s < 600 ? s + ' s' : s < 3600 ? s / 60 + ' min' : s / 3600 + ' h'}</option>`).join('')}</select></label>`;
    if (['VALUE', 'GAUGE', 'BAR', 'CHART'].includes(w.type)) body += `
      <label class="check"><input type="checkbox" id="fAl" ${w.alert.enabled ? 'checked' : ''}> ${T('e.alert')}</label>
      <div class="f2"><label class="f"><span>${T('e.warn')}</span><input type="number" step="any" id="fWarn"></label>
      <label class="f"><span>${T('e.crit')}</span><input type="number" step="any" id="fCrit"></label></div>
      <label class="check"><input type="checkbox" id="fBelow" ${w.alert.below ? 'checked' : ''}> ${T('e.below')}</label>
      <label class="f"><span>${T('e.max')}</span><input type="number" step="any" id="fMax" placeholder="${esc(T('e.auto'))}"></label>`;
    if (w.type === 'EMPTY') body += `<div class="sub">${T('e.note_here')}</div>`;
    if (w.type === 'REMINDER') body += `<div class="sub">${T('e.rem_here')}</div>`;
    if (w.type === 'TIMER') {
      const g = Object.assign({ mode: 'down', min: 5 }, w.tmr || {});
      body += `<div class="f2"><label class="f"><span>${T('e.tmr_mode')}</span><select id="fTmrMode"><option value="down" ${g.mode !== 'up' ? 'selected' : ''}>${T('e.tmr_down')}</option><option value="up" ${g.mode === 'up' ? 'selected' : ''}>${T('e.tmr_up')}</option></select></label>
        <label class="f"><span>${T('e.tmr_min')}</span><input type="number" id="fTmrMin" min="1" max="600" value="${g.min}"></label></div>`;
    }
    if (w.type === 'RECENT') {
      const g = Object.assign({ show: 'all' }, w.rec || {});
      body += `<label class="f"><span>${T('e.rc_show')}</span><select id="fRcShow">${[['all', T('e.rc_all')], ['folders', T('e.rc_folders')], ['apps', T('e.rc_apps')], ['files', T('e.rc_files')]].map(([v, l]) =>
        `<option value="${v}" ${g.show === v ? 'selected' : ''}>${esc(l)}</option>`).join('')}</select></label><div class="sub">${T('e.rc_hint')}</div>`;
    }
    if (w.type === 'CLIPBOARD') body += `<div class="sub">${T('e.clip_hint')}</div>`;
    if (w.type === 'FOOTBALL') {
      const g = Object.assign({ tabs: ['game', 'today', 'table', 'next'], tab: 'game' }, w.fb || {});
      body += `<div class="f"><span>${T('e.fb_tabs')}</span><div class="fb-chk">${['game', 'today', 'table', 'next'].map(t =>
        `<label class="check"><input type="checkbox" name="fbTab" value="${t}" ${g.tabs.includes(t) ? 'checked' : ''}> ${T('w.fb_' + t)}</label>`).join('')}</div></div>
        <label class="f"><span>${T('e.fb_first')}</span><select id="fFbTab">${['game', 'today', 'table', 'next'].map(t => `<option value="${t}" ${g.tab === t ? 'selected' : ''}>${T('w.fb_' + t)}</option>`).join('')}</select></label>
        <div class="sub">${T('e.fb_hint')}</div>`;
    }
    if (w.type === 'IMAGE') {
      const g = Object.assign({ ids: [], every: 5, fit: 'cover', fx: 'fade', play: true, gif: true }, w.img || {});
      const opt = (id, list, cur) => `<select id="${id}">${list.map(([v, l]) => `<option value="${v}" ${String(cur) === String(v) ? 'selected' : ''}>${esc(l)}</option>`).join('')}</select>`;
      body += `<div class="sub">${T(g.ids.length ? 'e.img_count' : 'e.img_pc', { n: g.ids.length })}</div>
        <div class="f2"><label class="f"><span>${T('e.img_fit')}</span>${opt('fImgFit', [['cover', T('e.img_cover')], ['contain', T('e.img_contain')], ['fill', T('e.img_fill')]], g.fit)}</label>
        <label class="f"><span>${T('e.img_fx')}</span>${opt('fImgFx', [['fade', T('e.img_fade')], ['slide', T('e.img_slide')], ['up', T('e.img_up')], ['zoom', T('e.img_zoom')], ['none', T('e.img_cut')]], g.fx)}</label></div>
        <label class="f"><span>${T('e.img_every')}</span>${opt('fImgEvery', [2, 3, 5, 8, 10, 15, 30, 60].map(x => [x, x + ' s']), g.every)}</label>
        <label class="check"><input type="checkbox" id="fImgPlay" ${g.play ? 'checked' : ''}> ${T('e.img_play')}</label>
        <label class="check"><input type="checkbox" id="fImgGif" ${g.gif ? 'checked' : ''}> ${T('e.img_gif')}</label>`;
    }
    if (w.type === 'POMODORO') body += `<div class="f2"><label class="f"><span>${T('e.pomo_work')}</span><input type="number" id="fWork" min="1" max="120" value="${w.work || 25}"></label>
      <label class="f"><span>${T('e.pomo_break')}</span><input type="number" id="fBrk" min="1" max="60" value="${w.brk || 5}"></label></div>`;
    const cfg = w.cfg || {};
    const cInp = (k, lbl, val, ph = '') => `<label class="f"><span>${esc(lbl)}</span><input type="text" data-cfg="${k}" value="${esc(val ?? '')}" placeholder="${esc(ph)}"></label>`;
    const cChk = (k, lbl, def = true) => { const on = cfg[k] == null || cfg[k] === '' ? def : cfg[k] !== '0' && cfg[k] !== 'false'; return `<label class="check"><input type="checkbox" data-cfg-chk="${k}" ${on ? 'checked' : ''}> ${esc(lbl)}</label>`; };
    if (w.type === 'MIXER') body += cInp('maxApps', 'Max apps', cfg.maxApps || '4') + cInp('filter', 'Filter', cfg.filter || '', 'Spotify') + cChk('showMaster', 'Master volume', true);
    if (w.type === 'FPS') body += cInp('targetFps', 'Target FPS', cfg.targetFps || '60') + cChk('showGraph', 'Frame-time graph', true) + cChk('showGame', 'Game name', true);
    if (w.type === 'OBS') body += cChk('showScenes', 'Scenes', true) + cChk('showAudio', 'Audio inputs', true) + cChk('showReplay', 'Replay button', true);
    if (w.type === 'BATTERIES') body += cInp('lowPct', 'Low %', cfg.lowPct || '20') + cChk('showPc', 'PC battery', true) + cChk('showBt', 'Bluetooth devices', true);
    if (w.type === 'PRIVACY') body += cInp('onAirLabel', 'Active label', cfg.onAirLabel || 'ON AIR') + cChk('showMicBtn', 'Mic mute button', true) + cChk('showLock', 'Lock badge', true);
    if (w.type === 'HA') body += cInp('entities', 'Entities', cfg.entities || '', 'light.office,switch.desk') + cInp('cols', 'Columns', cfg.cols || '2') + cChk('showSensors', 'Show sensors', true);
    if (w.type === 'DEV') body += cChk('showRepos', 'Git repos', true) + cChk('showPorts', 'Local ports', true) + cChk('showDocker', 'Docker containers', true);
    if (w.type === 'NOTES') body += `<label class="f"><span>Font size</span><select data-cfg="fontSize">${['sm','md','lg'].map(x => `<option value="${x}" ${(cfg.fontSize||'md')===x?'selected':''}>${x.toUpperCase()}</option>`).join('')}</select></label>` + cInp('maxLines', 'Max lines', cfg.maxLines || '12') + cChk('editable', 'Editable on device', true);
    if (w.type === 'WORLDCLOCK') body += cInp('zones', 'Zones (Label=TZ,...)', cfg.zones || 'Lisbon=Europe/Lisbon,New York=America/New_York,Tokyo=Asia/Tokyo') + cChk('format24', '24-hour', true) + cChk('showDate', 'Show date', true);
    if (w.type === 'FEED') body += cInp('maxItems', 'Max items', cfg.maxItems || '6') + cInp('rotateSec', 'Rotate (s, 0=list)', cfg.rotateSec || '0') + cInp('sourceFilter', 'Source filter', cfg.sourceFilter || '');
    if (w.type === 'TICKER') body += cInp('symbols', 'Symbols filter', cfg.symbols || '', 'BTC,ETH,EUR/USD') + cChk('compact', 'Compact layout', false) + cChk('showChange', '24h change', true);
    if (w.type === 'POWER') body += cInp('buttons', 'Buttons (lock,monitor,sleep,signout,restart,shutdown)', cfg.buttons || 'lock,monitor,sleep,restart') + cInp('cols', 'Columns', cfg.cols || '2') + cChk('confirmAll', 'Confirm all actions', false);
    const f = openDialog(orig ? T('e.edit') : T('e.add'), body, [
      { label: T('b.cancel') },
      { label: T('b.save'), cls: 'primary', click: () => { collect(); if (!valid()) return false; if (!orig && duplicate(w) && !confirm(T('e.dup_q'))) return false; save(); } },
    ]);
    f.querySelector('#fTitle').value = w.title || '';
    const setv = (id, v) => { const el = f.querySelector(id); if (el) el.value = v == null ? '' : v; };
    setv('#fWarn', w.alert.warn); setv('#fCrit', w.alert.crit); setv('#fMax', w.customMax); setv('#fText', w.text);
    // the colours: one of the fixed ones at once; a custom one (+, or the pencil) in its small window
    const swBox = f.querySelector('.swatches'), palBox = f.querySelector('.pal-box');
    const swPaint = () => { swBox.innerHTML = swatchesHtml(w.color || 0, palNow(), icon('pencil'), icon('plus')); };
    swBox.addEventListener('click', e => {
      const b = e.target.closest('button'); if (!b) return;
      if (b.dataset.c != null) { w.color = +b.dataset.c; palBox.innerHTML = ''; swPaint(); preview(); return; }
      const k = +b.dataset.slot;
      paletteEq(palBox, palNow()[k], { h: T('e.pal_h'), s: T('e.pal_s'), l: T('e.pal_l'), use: T('e.pal_use'), del: T('e.pal_del'), cancel: T('b.cancel') }, hex => {
        palBox.innerHTML = '';
        if (hex === undefined) return;
        S.modes.forEach(m => { const p = (m.palette || []).slice(0, 5); while (p.length < 5) p.push(null); p[k] = hex; m.palette = p; });
        if (hex) w.color = 10 + k;
        else { if (w.color === 10 + k) w.color = 0; S.modes.forEach(m => m.widgets.forEach(x => { if (x.color === 10 + k) x.color = 0; })); }
        saveModes(); swPaint(); preview(); render();
      });
    });
    f.querySelector('#fBack').addEventListener('click', () => { collect(); step = 1; draw(); });
    // every change shows at once in the preview
    const later = () => { clearTimeout(prevT); prevT = setTimeout(() => { collect(); preview(); }, 120); };
    f.addEventListener('input', later); f.addEventListener('change', later);
    setTimeout(preview, 0);
    const flt = f.querySelector('.flt');
    if (flt) flt.addEventListener('input', () => {
      const q = flt.value.toLowerCase();
      let head = null, any = false;
      const close = () => { if (head) head.hidden = !any; };
      for (const el of f.querySelectorAll('.pick > *')) {
        if (el.classList.contains('g')) { close(); head = el; any = false; continue; }
        el.hidden = !!q && !el.dataset.q.includes(q); any = any || !el.hidden;
      }
      close();
    });
    const t2 = TYPES[w.type];
    if (t2.max > 1) f.querySelectorAll('input[name=sens],input[name=act]').forEach(cb => cb.addEventListener('change', () => {
      const on = f.querySelectorAll(`input[name=${cb.name}]:checked`); if (on.length > t2.max) cb.checked = false; }));
    // the colour of each sensor (bar, chart): follows the sensors ticked above
    const scBox = f.querySelector('.sc-box');
    if (scBox) {
      const scPaint = () => {
        w.sensors = [...f.querySelectorAll('input[name=sens]:checked')].map(x => x.value);
        sensorColorsUi(scBox, w, {
          name: id => (S.catalog.get(id) || {}).name || id, sub: id => { const x = S.catalog.get(id); return x ? [x.group, x.unit].filter(Boolean).join(' · ') : ''; }, color: c => colorOf(c), pal: palNow, pencil: icon('pencil'), plus: icon('plus'),
          auto: i => (w.type === 'CHART' ? seriesColor(w.color, i) : colorOf(w.color || 0)), autoTxt: T('e.auto'),
          eqTxt: { h: T('e.pal_h'), s: T('e.pal_s'), l: T('e.pal_l'), use: T('e.pal_use'), del: T('e.pal_del'), cancel: T('b.cancel') },
          setPal: (k, hex) => { S.modes.forEach(m => { const p = (m.palette || []).slice(0, 5); while (p.length < 5) p.push(null); p[k] = hex; m.palette = p; }); saveModes(); },
          change: () => preview(),
        });
      };
      f.querySelectorAll('input[name=sens]').forEach(cb => cb.addEventListener('change', () => setTimeout(scPaint)));
      scPaint();
    }
  };
  const num = id => { const el = form.querySelector(id); if (!el || el.value === '') return null; const v = parseFloat(el.value); return Number.isFinite(v) ? v : null; };
  /* the widget at its real size on this screen (scaled down to fit), with live data */
  function preview() {
    const box = form.querySelector('#fPrev'); if (!box) return;
    clearInterval(prevTimer);
    const grid = $('grid'), n = columns(), cs = getComputedStyle(grid);
    const gap = parseFloat(cs.columnGap) || 14, rowH = parseFloat(cs.gridAutoRows) || 150;
    const cellW = ((grid.clientWidth || window.innerWidth - 32) - gap * (n - 1)) / n;
    const cols = Math.min(n, w.cols || 1), rows = w.rows || 1;
    const W0 = cols * cellW + (cols - 1) * gap, H0 = rows * rowH + (rows - 1) * gap;
    const scale = Math.min(1, (box.clientWidth || 300) / W0, 280 / H0);
    box.style.height = Math.round(H0 * scale) + 'px';
    const copy = JSON.parse(JSON.stringify(w));
    const el = h(`<section class="w" data-type="${copy.type}"><div class="wh"><span class="wi"></span><span class="t"></span></div><div class="wb"></div></section>`);
    el.style.cssText = `position:absolute;left:50%;top:0;width:${W0}px;height:${H0}px;margin-left:${-W0 / 2}px;transform:scale(${scale});transform-origin:top center`;
    setAcc(el, colorOf(copy.color || 0));
    el.querySelector('.t').textContent = widgetTitle(copy); el.querySelector('.wi').innerHTML = icon(widgetIcon(copy));
    if (copy.type === 'IMAGE' && !copy.title) el.querySelector('.wh').remove();
    box.innerHTML = ''; box.appendChild(el);
    let upd = () => '';
    try { upd = TYPES[copy.type].build(copy, el.querySelector('.wb'), ctx); } catch (e) { console.error(e); }
    S.previewIds = [...widgetSensors(copy, ctx)]; subscribe();      // the preview's sensors stream too
    const run = () => { if (!document.body.contains(el)) { clearInterval(prevTimer); return; } try { upd(ctx); } catch { /* preview */ } paintRanges(); fitWidget(el); };
    run(); prevTimer = setInterval(run, 1000);
  }
  function collect() {
    const f = form;
    if (!f.querySelector('#fTitle')) return;            // the gallery step has no fields
    w.title = (f.querySelector('#fTitle').value || '').trim() || null;
    w.cols = +f.querySelector('#fCols').value; w.rows = +f.querySelector('#fRows').value;
    const sens = [...f.querySelectorAll('input[name=sens]:checked')].map(x => x.value);
    const acts = [...f.querySelectorAll('input[name=act]:checked')].map(x => x.value);
    if (f.querySelector('input[name=sens]')) w.sensors = sens;
    if (f.querySelector('input[name=act]')) w.actions = acts;
    const win = f.querySelector('#fWin'); if (win) w.windowSec = +win.value;
    const al = f.querySelector('#fAl');
    if (al) { w.alert = { enabled: al.checked, warn: num('#fWarn'), crit: num('#fCrit'), below: f.querySelector('#fBelow').checked }; w.customMax = num('#fMax'); }
    const tx = f.querySelector('#fText'); if (tx) w.text = tx.value;
    const wk = f.querySelector('#fWork'); if (wk) { w.work = Math.max(1, +wk.value || 25); w.brk = Math.max(1, +f.querySelector('#fBrk').value || 5); w.pomo = null; }
    const tmm = f.querySelector('#fTmrMode');
    if (tmm) { const mode = tmm.value, min = Math.max(1, Math.min(600, +f.querySelector('#fTmrMin').value || 5)), o = w.tmr || {};
      w.tmr = { mode, min, run: o.mode === mode && o.min === min ? o.run : undefined }; }
    const rcs = f.querySelector('#fRcShow'); if (rcs) w.rec = { show: rcs.value };
    const fbt = f.querySelector('#fFbTab');
    if (fbt) { const tabs = [...f.querySelectorAll('input[name=fbTab]:checked')].map(x => x.value); w.fb = { tabs: tabs.length ? tabs : ['game'], tab: fbt.value };
      w.cols = Math.max(3, w.cols); w.rows = Math.max(3, w.rows); }
    const ifit = f.querySelector('#fImgFit');
    if (ifit) w.img = Object.assign({ ids: [] }, w.img || {}, { fit: ifit.value, fx: f.querySelector('#fImgFx').value, every: +f.querySelector('#fImgEvery').value,
                                                                play: f.querySelector('#fImgPlay').checked, gif: f.querySelector('#fImgGif').checked });
    const cfgEls = f.querySelectorAll('[data-cfg],[data-cfg-chk]');
    if (cfgEls.length) {
      w.cfg = Object.assign({}, w.cfg || {});
      f.querySelectorAll('[data-cfg]').forEach(el => { w.cfg[el.dataset.cfg] = el.value; });
      f.querySelectorAll('[data-cfg-chk]').forEach(el => { w.cfg[el.dataset.cfgChk] = el.checked ? '1' : '0'; });
    }
  }
  function valid() {
    const t = TYPES[w.type];
    if (t.needs === 'sensors' && !w.sensors.length) { toast(T('e.need_sensor'), true); return false; }
    if (t.needs === 'actions' && !w.actions.length) { toast(T('e.need_action'), true); return false; }
    return true;
  }
  function save() {
    const t = TYPES[w.type];
    if (t.needs !== 'sensors') w.sensors = [];
    if (t.needs !== 'actions' && w.type !== 'MEDIA') w.actions = [];
    const list = activeMode().widgets;
    if (orig) list[list.indexOf(orig)] = w; else list.push(w);
    saveModes(); render();
  }
  draw();
}

function modeDialog(m) {
  const tpls = m ? [] : modeTemplates(S.catalog);
  const f = openDialog(m ? T('m.edit') : T('m.new'), `<label class="f"><span>${T('m.name')}</span><input type="text" id="fName" maxlength="30"></label>
    ${m ? '' : `<label class="f"><span>${T('m.template')}</span><select id="fTpl">${tpls.map(x => `<option value="${x.key}">${T('tpl.' + x.key)}</option>`).join('')}</select></label>`}
    ${m ? `<div class="row"><button class="btn" type="button" id="mDup">${T('m.dup')}</button> <button class="btn danger" type="button" id="mDel">${T('m.delete')}</button></div>` : ''}`,
  [{ label: T('b.cancel') }, { label: T('b.save'), cls: 'primary', click: () => {
    const name = form.querySelector('#fName').value.trim(); if (!name) return false;
    if (m) m.name = name;
    else {
      const tpl = tpls.find(x => x.key === form.querySelector('#fTpl').value) || tpls[0];
      const n = { id: uid(), name, widgets: tpl ? tpl.widgets() : [] }; S.modes.push(n); S.active = n.id;
    }
    saveModes(); renderModes(); render(); sendModes();
  } }]);
  f.querySelector('#fName').value = m ? m.name : '';
  if (m) {
    f.querySelector('#mDup').addEventListener('click', () => {
      const c = JSON.parse(JSON.stringify(m)); c.id = uid(); c.name = m.name + ' 2'; c.widgets.forEach(w => { w.id = uid(); });
      S.modes.push(c); S.active = c.id; dlg.close(); saveModes(); renderModes(); render(); sendModes();
    });
    f.querySelector('#mDel').addEventListener('click', () => {
      if (S.modes.length < 2) { toast(T('m.last'), true); return; }
      dlg.close();
      confirmDlg(T('m.delete_q', { name: m.name }), () => {
        S.modes = S.modes.filter(x => x !== m); S.active = S.modes[0].id; saveModes(); renderModes(); render(); sendModes();
      });
    });
  }
  setTimeout(() => f.querySelector('#fName').focus(), 50);
}

function paintLayouts() {
  const box = document.getElementById('sLayouts'); if (!box) return;
  const list = S.layoutList || [];
  const cur = S.layout && (list.find(x => x.id === S.layout.id) || S.layout);
  box.innerHTML = `<div class="small muted st-l">${cur ? T('st.layout_on', { name: esc(cur.name) }) : T('st.layout_off')}</div>
    <div class="row" style="display:flex;gap:8px;flex-wrap:wrap;align-items:center">
      <select id="sLayoutSel" style="flex:1;min-width:140px">${list.length ? list.map(x => `<option value="${esc(x.id)}" ${cur && cur.id === x.id ? 'selected' : ''}>${esc(x.name)} · ${esc(x.by || '')}</option>`).join('') : `<option value="">${esc(T('st.layout_none'))}</option>`}</select>
      <button class="btn" type="button" id="sLayoutUse" ${list.length ? '' : 'disabled'}>${T('st.layout_use')}</button>
      ${cur ? `<button class="btn" type="button" id="sLayoutOff">${T('st.layout_unlink')}</button>` : ''}</div>
    <div class="row" style="display:flex;gap:8px;flex-wrap:wrap"><input type="text" id="sLayoutName" maxlength="40" style="flex:1;min-width:140px" placeholder="${esc(T('st.layout_name'))}">
      <button class="btn" type="button" id="sLayoutSave">${icon('upload')}${T('st.layout_save')}</button></div>
    <div class="small dim">${T('st.layout_hint')}</div>`;
  box.querySelector('#sLayoutUse').addEventListener('click', () => {
    const id = box.querySelector('#sLayoutSel').value; if (!id) return;
    const it = list.find(x => x.id === id);
    confirmDlg(T('st.layout_use_q', { name: it ? it.name : id }), () => { S.layout = { id, name: it ? it.name : '' }; store.set('layout', S.layout); send({ type: 'layout_load', id }); });
  });
  const off = box.querySelector('#sLayoutOff');
  if (off) off.addEventListener('click', () => { S.layout = null; store.del('layout'); send({ type: 'layout_unlink' }); paintLayouts(); });
  box.querySelector('#sLayoutSave').addEventListener('click', () => {
    const name = box.querySelector('#sLayoutName').value.trim() || (S.host && S.host.host) || 'Layout';
    send({ type: 'layout_save', name, modes: S.modes }); toast(T('st.layout_saved', { name }));
    setTimeout(() => send({ type: 'layouts_get' }), 400);
  });
}

/* Settings: grouped in cards, and every change applies at once (no Save button). */
function settingsDialog() {
  const s = S.settings;
  const opt = (v, cur, label) => `<option value="${v}" ${String(v) === String(cur) ? 'selected' : ''}>${label}</option>`;
  const sec = (ic, title, body) => `<div class="st-h">${icon(ic)}<span>${title}</span></div><section class="st-sec">${body}</section>`;
  const sw = (id, on, title, desc) => `<label class="st-row"><span class="st-l"><b>${title}</b>${desc ? `<small${id === 'sAwake' ? ' id="sAwakeState"' : ''}>${desc}</small>` : ''}</span>
      <span class="sw"><input type="checkbox" id="${id}" ${on ? 'checked' : ''}><i></i></span></label>`;
  const awakeDesc = () => s.awake ? esc(wakeText()) + (!window.isSecureContext ? ' ' + T('st.awake_https') : '') : '';
  const inst = installState();
  const f = openDialog(T('st.title'), `<div class="st">
    ${sec('brush', T('st.s_look'), `
      <div class="st-row"><span class="st-l"><b>${T('st.lang')}</b></span>
        <select id="sLang">${opt('', s.lang, T('st.auto'))}${Object.entries(LANG_NAMES).map(([k, n]) => opt(k, s.lang, n)).join('')}</select></div>
      <div class="st-row"><span class="st-l"><b>${T('st.from_pc')}</b>
        <small>${T('st.theme')}: ${T('st.' + (s.theme === 'light' ? 'light' : 'dark'))} · ${T('st.zoom')}: ${s.zoom || 100}% · ${T('st.interval')} ${s.interval < 1000 ? s.interval + ' ms' : s.interval / 1000 + ' s'}</small>
        <small class="dim">${T('st.from_pc_d')}</small></span></div>`)}
    ${sec('grid', T('st.s_dash'), `
      <div class="st-row"><span class="st-l"><b>${T('st.cols')}</b></span>
        <select id="sCols">${opt(0, s.cols, T('st.auto') + ` (${(() => { const c = s.cols; s.cols = 0; const n = columns(); s.cols = c; return n; })()})`)}${[1, 2, 3, 4, 5, 6, 7, 8, 9, 10].map(v => opt(v, s.cols, v)).join('')}</select></div>
      <div class="st-row"><span class="st-l"><b>${T('st.rows')}</b><small>${T('st.rows_d')}</small></span>
        <select id="sRows">${opt(0, s.rows, T('st.auto'))}${[1, 2, 3, 4, 5, 6, 7, 8, 9, 10].map(v => opt(v, s.rows, v)).join('')}</select></div>
      ${sw('sFit', s.fit, T('st.fit'), T('st.fit_d'))}
      <div class="st-row col st-dir"><span class="st-l"><b>${T('st.scroll')}</b><small>${T('st.scroll_d')}</small></span>
        <div class="seg st-seg" id="sScroll">${[['continuous', 'st.scroll_cont'], ['pages', 'st.scroll_page']].map(([k, l]) => `<button type="button" data-v="${k}" class="${s.scroll === k ? 'on' : ''}">${T(l)}</button>`).join('')}</div>
        <div class="seg st-seg" id="sDir">${[['v', 'st.dir_v', 'arrows_v'], ['h', 'st.dir_h', 'arrows_h']].map(([k, l, ic]) => `<button type="button" data-v="${k}" class="${s.scrollDir === k ? 'on' : ''}">${icon(ic)}${T(l)}</button>`).join('')}</div></div>
`)}
    ${sec('smartphone', T('st.s_behave'), `
      ${sw('sAwake', s.awake, T('st.awake'), awakeDesc())}
      ${sw('sHaptics', s.haptics, T('st.haptics'), T('st.haptics_d'))}
      ${sw('sNotify', s.notify, T('st.notify'), T('st.notify_d'))}
      ${sw('sAlerts', s.alerts !== false, T('st.alerts'), T('st.alerts_d'))}`)}
    ${sec('layers', T('st.layout'), `<div class="st-row col" id="sLayouts"></div>`)}
    ${sec('download', T('st.s_data'), `
      <div class="st-row"><span class="st-l"><b>${T('st.app')}</b>${inst ? `<small>${esc(inst)}</small>` : ''}</span>
        ${installEvt ? `<button class="btn primary" type="button" id="sInstall">${icon('download')}${T('st.install')}</button>` : ''}</div>
      <div class="st-row col"><span class="st-l"><b>${T('st.backup')}</b></span>
        <div class="st-btns"><button class="btn" type="button" id="sExp">${icon('download')}${T('st.export')}</button>
        <button class="btn" type="button" id="sImp">${icon('upload')}${T('st.import')}</button>
        <button class="btn danger" type="button" id="sReset">${icon('refresh')}${T('st.reset')}</button></div>
        <input type="file" id="sFile" accept="application/json,.json" hidden></div>
      <div class="st-row"><span class="st-l"><b>${T('st.device')}</b><small>${esc(deviceName())} · ${esc(S.deviceId.slice(0, 8))}</small></span>
        <button class="btn danger" type="button" id="sForget">${T('st.forget')}</button></div>`)}
    <p class="st-foot">${T('st.autosave')}<br>SideDeck Hub web${S.host ? ` · ${esc(S.host.host)} · agent ${esc(S.host.agent)}` : ''}</p></div>`,
  [{ label: T('b.close'), cls: 'primary' }]);
  // every change applies and is saved at once
  const commit = () => {
    const before = JSON.stringify(s), oldLang = s.lang;
    s.lang = f.querySelector('#sLang').value; s.cols = +f.querySelector('#sCols').value;
    s.rows = +f.querySelector('#sRows').value;
    if (s.grid && (s.cols !== JSON.parse(before).cols || s.rows !== JSON.parse(before).rows)) delete s.grid;
    s.scroll = f.querySelector('#sScroll .on').dataset.v; s.scrollDir = f.querySelector('#sDir .on').dataset.v;
    s.awake = f.querySelector('#sAwake').checked; s.haptics = f.querySelector('#sHaptics').checked;
    s.notify = f.querySelector('#sNotify').checked; s.alerts = f.querySelector('#sAlerts').checked; s.fit = f.querySelector('#sFit').checked;
    if (before === JSON.stringify(s)) return;
    if (s.notify && 'Notification' in window && Notification.permission === 'default') Notification.requestPermission().catch(() => {});
    store.set('settings', s); applySettings();
    subKey = ''; render();
    if (s.lang !== oldLang) { send({ type: 'lang', lang: lang() }); settingsDialog(); return; }   // the dialog in the new language
    const st = f.querySelector('#sAwakeState'); if (st) st.innerHTML = awakeDesc();
    if (s.haptics) buzz(15);
  };
  // a set number of rows always fills the screen: "fit" has nothing to choose then
  const fitOff = () => { const c = f.querySelector('#sFit'); c.disabled = !!s.rows; c.closest('.st-row').style.opacity = s.rows ? .5 : ''; };
  fitOff();
  f.querySelectorAll('.db select, .db input[type=checkbox]').forEach(el => el.addEventListener('change', () => { commit(); fitOff(); }));
  for (const id of ['#sScroll', '#sDir'])
    f.querySelectorAll(id + ' button').forEach(b => b.addEventListener('click', () => {
      f.querySelectorAll(id + ' button').forEach(x => x.classList.toggle('on', x === b)); commit();
    }));
  const ins = f.querySelector('#sInstall');
  if (ins) ins.addEventListener('click', async () => {
    const e = installEvt; installEvt = null; dlg.close();
    try { e.prompt(); await e.userChoice; } catch { /* dismissed */ }
  });
  f.querySelector('#sExp').addEventListener('click', () => {
    const blob = new Blob([JSON.stringify({ version: 1, app: 'pcdash-web', exportedAt: Date.now(), settings: S.settings, modes: S.modes, active: S.active }, null, 2)], { type: 'application/json' });
    const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = 'pcdash-web.json'; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 2000);
  });
  f.querySelector('#sImp').addEventListener('click', () => f.querySelector('#sFile').click());
  f.querySelector('#sFile').addEventListener('change', async e => {
    e.stopPropagation();
    try {
      const d = JSON.parse(await e.target.files[0].text());
      if (!Array.isArray(d.modes) || !d.modes.length) throw new Error();
      S.modes = migrateModes(d.modes.map(m => ({ id: m.id || uid(), name: String(m.name || 'Mode'), widgets: m.widgets || [], palette: Array.isArray(m.palette) ? m.palette.slice(0, 5) : undefined })))
        .map(m => Object.assign(m, { widgets: m.widgets.map(w => W(TYPES[w.type] ? w.type : 'EMPTY', w)) }));
      S.active = d.active && S.modes.some(m => m.id === d.active) ? d.active : S.modes[0].id;
      if (d.settings) Object.assign(S.settings, d.settings, { lang: S.settings.lang });
      else if (d.view && typeof d.view === 'object') {
        const v = d.view;
        if (v.scroll === 'pages' || v.scroll === 'continuous') S.settings.scroll = v.scroll;
        if (v.dir === 'h' || v.dir === 'v') S.settings.scrollDir = v.dir;
        if (v.grid && typeof v.grid === 'object') {
          const n = x => Math.max(0, Math.min(10, Math.round(+x || 0)));
          const g = Object.fromEntries(['portrait', 'landscape'].filter(o => v.grid[o] && typeof v.grid[o] === 'object')
            .map(o => [o, { cols: n(v.grid[o].cols), rows: n(v.grid[o].rows) }]));
          if (Object.keys(g).length) S.settings.grid = Object.assign({}, S.settings.grid, g);
        }
        if ([80, 90, 100, 110, 125, 150].includes(+v.zoom)) S.settings.zoom = +v.zoom;
        if ([250, 500, 1000, 2000, 5000].includes(+v.interval)) S.settings.interval = +v.interval;
        if (v.theme === 'dark' || v.theme === 'light') S.settings.theme = v.theme;
      }
      store.set('settings', S.settings); saveModes(); applySettings(); subKey = ''; dlg.close(); renderModes(); render(); sendModes(); sendScreen(); toast(T('st.imported'));
    } catch { toast(T('st.bad_file'), true); }
  });
  f.querySelector('#sReset').addEventListener('click', () => { dlg.close(); confirmDlg(T('st.reset_q'), () => {
    S.modes = defaultModes(S.catalog); S.active = S.modes[0].id; saveModes(); renderModes(); render(); sendModes(); }); });
  paintLayouts(); send({ type: 'layouts_get' });
  f.querySelector('#sForget').addEventListener('click', () => { dlg.close(); confirmDlg(T('st.forget_q'), () => {
    store.del('token'); S.token = null; S.deviceId = uid(); store.set('device', S.deviceId); if (S.ws) S.ws.close(); }); });
}

function applySettings() {
  if (S.settings.theme !== 'light') S.settings.theme = 'dark';
  document.documentElement.dataset.theme = S.settings.theme;
  accAgain();                                      // the widget colors' mixes, for this theme
  document.documentElement.style.zoom = S.settings.zoom && S.settings.zoom !== 100 ? S.settings.zoom / 100 : '';
  document.documentElement.style.setProperty('--zf', (S.settings.zoom || 100) / 100);   // the page zoom also enlarges vh/vw
  if (S.settings.awake) requestWake(); else releaseWake();
  document.documentElement.lang = lang();
  setLang(lang());
  document.querySelectorAll('[data-tt]').forEach(el => { el.title = T(el.dataset.tt); el.setAttribute('aria-label', el.title); });
  const meta = document.querySelector('meta[name=theme-color]'); if (meta) meta.content = css('--bg');
  setConn(...connState);
  renderProfile();
}

/* ---------------------------------------------------------------- start */
$('btnEdit').innerHTML = icon('edit'); $('btnFull').innerHTML = icon('fullscreen'); $('btnSettings').innerHTML = icon('settings');
$('btnEdit').addEventListener('click', () => setEditing(!S.editing));
$('btnSettings').addEventListener('click', settingsDialog);
$('btnFull').addEventListener('click', () => {
  const d = document;
  if (d.fullscreenElement || d.webkitFullscreenElement) (d.exitFullscreen || d.webkitExitFullscreen).call(d);
  else { const r = d.documentElement; (r.requestFullscreen || r.webkitRequestFullscreen || (() => {})).call(r); }
});
// the bar is fixed: keep the page below it as tall as the bar is (it wraps on narrow screens)
function fitTop() { document.body.style.setProperty('--top-h', topSpace() + 'px'); }
/* the bar hides 5 s after the last touch; a tap at the top of the screen (or on the space between
   widgets), the mouse at the top edge or a key shows it again. While editing it stays. */
let barT = null;
function showBar() {
  document.documentElement.classList.remove('barhide');
  clearTimeout(barT);
  if (!S.editing && !EMBED) barT = setTimeout(() => { if (!S.editing && !(dlg && dlg.open)) document.documentElement.classList.add('barhide'); else showBar(); }, 5000);
}
document.addEventListener('pointerdown', e => {
  const top = $('top');
  if (e.target.closest && (e.target.closest('#top') || !e.target.closest('.w') || e.clientY < top.offsetHeight + 16)) showBar();
}, true);
document.addEventListener('mousemove', e => { if (e.clientY < 24) showBar(); }, { passive: true });
document.addEventListener('keydown', showBar);
if (!EMBED) showBar();
new ResizeObserver(fitTop).observe($('top'));
window.addEventListener('resize', fitTop);
// entering/leaving full screen: measure the bar again, and nudge iOS to place fixed elements again
for (const ev of ['fullscreenchange', 'webkitfullscreenchange'])
  document.addEventListener(ev, () => { fitTop(); setTimeout(() => { fitTop(); window.scrollTo(0, window.scrollY); }, 300); });
let lastCols = 0, lastFit = 0;
function relayout() {
  if (drag) return;
  const before = fitN, n = applyLayoutVars();
  if (n !== lastCols || fitN !== before || fitN !== lastFit) { lastCols = n; lastFit = fitN; render(); }
}
window.addEventListener('resize', relayout);
new ResizeObserver(() => relayout()).observe($('top'));
// a hidden tab gets its timers slowed down, misses pings and the PC drops it every few seconds:
// close the connection after 30 s hidden and connect again when the page is shown
let hideTimer = null;
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') {
    clearTimeout(hideTimer);
    if (!S.ws && !S.denied) { S.retry = 0; connect(); }
    requestWake();
  } else {
    clearTimeout(hideTimer);
    hideTimer = setTimeout(() => {
      if (!document.hidden || !S.ws) return;
      const ws = S.ws; S.ws = null; S.connected = false; S.since = null;
      clearTimeout(S.retryTimer); ws.close(); setConn('wait', 'c.connecting');
    }, 30000);
  }
});
// keep the screen on while the dashboard is shown: the Screen Wake Lock API (https or localhost), or
// else a tiny silent video playing in a loop, which browsers also keep the screen on for. Both need
// the page in front, and the video needs a touch first: every touch tries again until one holds.
const AWAKE_MP4 = 'AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAXBbW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAfQAAAPoAAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAwAAAlt0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAPoAAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAEAAAABAAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAD6AAAAAAAABAAAAAAHTbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAABAAAAAgABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABfm1pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAAT5zdGJsAAAAunN0c2QAAAAAAAAAAQAAAKphdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAEAAQABIAAAASAAAAAAAAAABFExhdmM2My4xLjEwMiBsaWJ4MjY0AAAAAAAAAAAAAAAAGP//AAAAMGF2Y0MBQsAe/+EAF2dCwB7ZBCbARAAAAwAEAAADAAg8WLkgAQAGaMuAZRMgAAAAEHBhc3AAAAABAAAAAQAAABRidHJ0AAAAAAAACnQAAAAAAAAAGHN0dHMAAAAAAAAAAQAAAAIAAEAAAAAAFHN0c3MAAAAAAAAAAQAAAAEAAAAcc3RzYwAAAAAAAAABAAAAAQAAAAEAAAABAAAAHHN0c3oAAAAAAAAAAAAAAAIAAAKSAAAACwAAABhzdGNvAAAAAAAAAAIAAAYEAAAItgAAApF0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAACAAAAAAAAPoAAAAAAAAAAAAAAAAEBAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAD6AAAAEAAABAAAAAAIJbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAAAfQAAAQoBVxAAAAAAALWhkbHIAAAAAAAAAAHNvdW4AAAAAAAAAAAAAAABTb3VuZEhhbmRsZXIAAAABtG1pbmYAAAAQc21oZAAAAAAAAAAAAAAAJGRpbmYAAAAcZHJlZgAAAAAAAAABAAAADHVybCAAAAABAAABeHN0YmwAAAB+c3RzZAAAAAAAAAABAAAAbm1wNGEAAAAAAAAAAQAAAAAAAAAAAAEAEAAAAAAfQAAAAAAANmVzZHMAAAAAA4CAgCUAAgAEgICAF0AVAAAAAAAfQAAAATgFgICABRWIVuUABoCAgAECAAAAFGJ0cnQAAAAAAAAfQAAAATgAAAAgc3R0cwAAAAAAAAACAAAAEAAABAAAAAABAAACgAAAAChzdHNjAAAAAAAAAAIAAAABAAAAAQAAAAEAAAACAAAACAAAAAEAAABYc3RzegAAAAAAAAAAAAAAEQAAABMAAAAEAAAABAAAAAQAAAAEAAAABAAAAAQAAAAEAAAABAAAAAQAAAAEAAAABAAAAAQAAAAEAAAABAAAAAQAAAAEAAAAHHN0Y28AAAAAAAAAAwAABfEAAAiWAAAIwQAAABpzZ3BkAQAAAHJvbGwAAAACAAAAAf//AAAAHHNiZ3AAAAAAcm9sbAAAAAEAAAARAAAAAQAAAGF1ZHRhAAAAWW1ldGEAAAAAAAAAIWhkbHIAAAAAAAAAAG1kaXJhcHBsAAAAAAAAAAAAAAAALGlsc3QAAAAkqXRvbwAAABxkYXRhAAAAAQAAAABMYXZmNjMuMS4xMDIAAAAIZnJlZQAAAvhtZGF03ABMYXZjNjMuMS4xMDIAAjBADgAAAnIGBf//btxF6b3m2Ui3lizYINkj7u94MjY0IC0gY29yZSAxNjUgcjMyMjMgMDQ4MGNiMCAtIEguMjY0L01QRUctNCBBVkMgY29kZWMgLSBDb3B5bGVmdCAyMDAzLTIwMjUgLSBodHRwOi8vd3d3LnZpZGVvbGFuLm9yZy94MjY0Lmh0bWwgLSBvcHRpb25zOiBjYWJhYz0wIHJlZj0zIGRlYmxvY2s9MTotMzotMyBhbmFseXNlPTB4MToweDExMSBtZT1oZXggc3VibWU9NyBwc3k9MSBwc3lfcmQ9Mi4wMDowLjcwIG1peGVkX3JlZj0xIG1lX3JhbmdlPTE2IGNocm9tYV9tZT0xIHRyZWxsaXM9MSA4eDhkY3Q9MCBjcW09MCBkZWFkem9uZT0yMSwxMSBmYXN0X3Bza2lwPTEgY2hyb21hX3FwX29mZnNldD0tNCB0aHJlYWRzPTIgbG9va2FoZWFkX3RocmVhZHM9MSBzbGljZWRfdGhyZWFkcz0wIG5yPTAgZGVjaW1hdGU9MSBpbnRlcmxhY2VkPTAgYmx1cmF5X2NvbXBhdD0wIGNvbnN0cmFpbmVkX2ludHJhPTAgYmZyYW1lcz0wIHdlaWdodHA9MCBrZXlpbnQ9MjUwIGtleWludF9taW49MSBzY2VuZWN1dD00MCBpbnRyYV9yZWZyZXNoPTAgcmNfbG9va2FoZWFkPTQwIHJjPWNyZiBtYnRyZWU9MSBjcmY9NTEuMCBxY29tcD0wLjYwIHFwbWluPTAgcXBtYXg9NjkgcXBzdGVwPTQgaXBfcmF0aW89MS40MCBhcT0xOjEuMjAAgAAAABhliIQGc5yYoAAh5ycnJ1111111111114ABGCAHARggBwEYIAcBGCAHARggBwEYIAcBGCAHARggBwAAAAdBmjgMZzhGARggBwEYIAcBGCAHARggBwEYIAcBGCAHARggBwEYIAc=';
var wake = null, wakeVideo = null, wakeBusy = false;
async function requestWake() {
  if (!S.settings.awake || document.hidden || wakeBusy) return;
  if (wake) return;
  if ('wakeLock' in navigator && window.isSecureContext) {
    wakeBusy = true;
    try {
      wake = await navigator.wakeLock.request('screen');
      wake.addEventListener('release', () => { wake = null; paintWake(); });
      if (wakeVideo) wakeVideo.pause();
      paintWake();
      return;
    } catch { /* refused (no touch yet, or an iPhone home-screen app before iOS 18.4): the video */ }
    finally { wakeBusy = false; }
  }
  startWakeVideo();
}
function startWakeVideo() {
  if (!wakeVideo) {
    const bin = atob(AWAKE_MP4), buf = new Uint8Array(bin.length);
    for (let i = 0; i < bin.length; i++) buf[i] = bin.charCodeAt(i);
    wakeVideo = document.createElement('video');
    wakeVideo.setAttribute('playsinline', ''); wakeVideo.setAttribute('aria-hidden', 'true');
    wakeVideo.playsInline = true;
    wakeVideo.src = URL.createObjectURL(new Blob([buf], { type: 'video/mp4' }));
    // Safari ignores looping videos (and muted ones) for keeping the screen on, and Chrome only
    // counts videos that are on screen: not muted (its sound track is silent), the whole page in
    // size but invisible behind it, and jumping back before the end instead of `loop`
    wakeVideo.style.cssText = 'position:fixed;inset:0;width:100%;height:100%;object-fit:cover;opacity:.01;'
      + 'pointer-events:none;z-index:-1';
    wakeVideo.addEventListener('timeupdate', () => { if (wakeVideo.currentTime > 1) wakeVideo.currentTime = Math.random() * 0.5; });
    wakeVideo.addEventListener('ended', () => { wakeVideo.currentTime = 0; wakeVideo.play().catch(() => {}); });
    wakeVideo.addEventListener('playing', paintWake); wakeVideo.addEventListener('pause', paintWake);
    document.body.appendChild(wakeVideo);
  }
  if (wakeVideo.paused) wakeVideo.play().catch(() => { /* waits for the next touch */ });
}
function releaseWake() {
  if (wake) { wake.release().catch(() => {}); wake = null; }
  if (wakeVideo) wakeVideo.pause();
}
function wakeHeld() { return !!wake || !!(wakeVideo && !wakeVideo.paused); }
// the state, in the settings dialog
function wakeText() {
  if (!S.settings.awake) return '';
  return T(wake ? 'st.awake_lock' : wakeVideo && !wakeVideo.paused ? 'st.awake_video' : 'st.awake_wait');
}
function paintWake() { const el = document.getElementById('sAwakeState'); if (el) el.textContent = wakeText(); }
// arrow keys switch modes (a keyboard, or a remote that sends arrows)
document.addEventListener('keydown', e => {
  if (dlg.open || S.editing || !S.modes || S.modes.length < 2 || e.altKey || e.ctrlKey || e.metaKey) return;
  if (/^(INPUT|TEXTAREA|SELECT)$/.test((document.activeElement || {}).tagName || '')) return;
  const step = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : 0;
  if (!step) return;
  const i = S.modes.indexOf(activeMode());
  S.active = S.modes[(i + step + S.modes.length) % S.modes.length].id;
  saveModes(); renderModes(); render(); sendModes();
});
for (const ev of ['click', 'touchend', 'keydown'])
  document.addEventListener(ev, () => { if (S.settings.awake && !wakeHeld()) requestWake(); }, { capture: true, passive: true });

/* messages and questions from the PC (local API, macros, Claude Code permissions) */
function systemNotify(title, text) {
  try {
    if (!S.settings.notify || !('Notification' in window) || Notification.permission !== 'granted' || !document.hidden) return;
    new Notification(title, { body: text || '', icon: 'icon-192.png', tag: 'pcdash' });
  } catch { /* not allowed here */ }
}
let openAsk = null;
function askDialog(m) {
  openAsk = m;
  const until = Date.now() + (m.timeout || 60) * 1000;
  const f = openDialog(m.title, `<p style="white-space:pre-wrap;word-break:break-word;margin:0" class="mono small"></p><p class="small dim" id="askLeft"></p>`,
    (m.options || []).map(o => ({ label: o.label, cls: o.style === 'primary' ? 'primary' : o.style === 'danger' ? 'danger' : '',
      click: () => { send({ type: 'answer', id: m.id, option: o.id }); openAsk = null; } })));
  f.querySelector('p').textContent = m.text || '';
  const left = f.querySelector('#askLeft');
  const t = setInterval(() => {
    if (openAsk !== m) { clearInterval(t); return; }
    const s = Math.round((until - Date.now()) / 1000);
    if (s <= 0) { clearInterval(t); openAsk = null; if (dlg.open) dlg.close(); return; }
    left.textContent = T('w.ask_left', { s });
  }, 500);
  buzz([120, 80, 120]); systemNotify(m.title, m.text);
}

function buzz(ms) { if (S.settings.haptics && navigator.vibrate) navigator.vibrate(ms); }

/* installable app: needs https (or localhost); the browser then offers "Install" */
var installEvt = null;
window.addEventListener('beforeinstallprompt', e => { e.preventDefault(); installEvt = e; });
window.addEventListener('appinstalled', () => { installEvt = null; toast(T('st.installed')); });
function installState() {
  if (matchMedia('(display-mode: standalone), (display-mode: fullscreen)').matches || navigator.standalone) return T('st.app_installed');
  if (!window.isSecureContext) return T('st.app_https');
  if (/iphone|ipad|ipod/i.test(navigator.userAgent) || (/macintosh/i.test(navigator.userAgent) && navigator.maxTouchPoints > 1)) return T('st.app_ios');
  return installEvt ? '' : T('st.app_menu');
}
if (!EMBED && 'serviceWorker' in navigator && window.isSecureContext) navigator.serviceWorker.register('sw.js').catch(() => {});

/* Embedded in the PC's dashboard editor: the editor sets the widgets and the grid of the device it
   shows (embedSet) and sends the PC's data (embedData); embedGhost draws the widget being moved. */
function embedInit() {
  document.documentElement.classList.add('embed');
  Object.assign(S.settings, { awake: false, haptics: false, notify: false, fit: false, rows: 0, zoom: 100 });
  S.auth = 'approved';
  let ghost = null;
  window.embedSet = st => {
    if (st.catalog) { S.catalog = new Map(st.catalog.map(s => [s.id, s])); S.catalogVersion++; }
    if (st.actions) { S.actions = new Map(st.actions.map(a => [a.id, a])); S.catalogVersion++; }
    Object.assign(S.settings, { cols: st.cols || 2, lang: st.lang || '', theme: st.theme || 'dark' });
    setLang(lang());
    document.documentElement.dataset.theme = S.settings.theme;
    const r = document.documentElement.style;
    r.setProperty('--row', st.row + 'px'); r.setProperty('--gap', st.gap + 'px');
    embedRows = st.maxRows || 0; embedOrient = st.orient || '';
    // by page or sideways: pages of `pages` rows; sideways ones side by side, each `pw` px wide
    embedPg = { rows: st.pages || 0, dir: st.dir === 'h' ? 'h' : 'v' };
    if (st.pw) r.setProperty('--pw', st.pw + 'px');
    if (st.media) window.MEDIA = Object.assign(window.MEDIA || {}, st.media);    // (IMAGE: the pictures, as data urls)
    S.modes = [{ id: 'ed', name: '', widgets: st.widgets || [], palette: st.palette || [] }]; S.active = 'ed';
    render();
    $('grid').querySelectorAll('.w').forEach(el => el.classList.toggle('ph', +el.dataset.i === st.ph));
    return { ids: S.wantIds || [], procs: !!S.wantProcs, height: $('grid').offsetHeight };
  };
  window.embedData = d => {
    // (the diagnostics widget: the PC and agent, the editor's own round trip, since it opened)
    if (d.host) S.host = d.host;
    if (d.rtt != null) S.rtt = d.rtt;
    if (!S.since) S.since = Date.now();
    if (d.history) handle({ type: 'history', series: d.history });
    (d.info || []).forEach(m => handle(m));
    if (d.procs) S.procs = d.procs;
    const ids = Object.keys(d.values || {});
    S.ids = ids; idx = new Map(ids.map((id, i) => [id, i])); S.values = ids.map(id => d.values[id]);
    frame({ n: S.lastN + 1 });
  };
  window.embedGhost = (k, dx, dy) => {
    window.embedGhostEnd();
    const el = $('grid').querySelector(`.w[data-i="${k}"]`); if (!el) return false;
    ghost = el.cloneNode(true);
    const src = el.querySelectorAll('canvas');
    ghost.querySelectorAll('canvas').forEach((c, j) => { try { c.getContext('2d').drawImage(src[j], 0, 0); } catch { /* empty */ } });
    ghost.classList.add('ghost'); ghost.classList.remove('ph');
    Object.assign(ghost.style, { left: '0px', top: '0px', width: el.offsetWidth + 'px', height: el.offsetHeight + 'px' });
    ghost.dataset.dx = dx; ghost.dataset.dy = dy;
    document.body.appendChild(ghost);
    return true;
  };
  window.embedGhostMove = (x, y) => { if (ghost) ghost.style.transform = `translate(${x - ghost.dataset.dx}px, ${y - ghost.dataset.dy}px) rotate(1deg) scale(1.03)`; };
  window.embedGhostEnd = () => { if (ghost) ghost.remove(); ghost = null; };
}

if (EMBED) embedInit();
applySettings();
lastCols = columns();
if (!EMBED) {
  renderModes();
  render();
  connect();
  requestWake();
}
