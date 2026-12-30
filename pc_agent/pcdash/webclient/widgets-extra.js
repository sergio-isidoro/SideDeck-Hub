/* More widgets: now playing, weather, calendar, AI usage, pomodoro, checklist and stack.
   The data blocks (media, weather, calendar, ai) come from the PC as {"type":"info"} messages:
   ctx.data(key) gives the latest one. */
'use strict';

/* weather icons: generated (the same in the APP, WeatherIcons.kt): [kind f|s, path, colour, [scale, dx, dy]] */
const WXI = {"clear":[["f","M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z","#FBBF24",null],["s","M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55","#FBBF24",null]],"clear_n":[["f","M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z","#FCD34D",null]],"mostly_clear":[["f","M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z","#FBBF24",null],["s","M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55","#FBBF24",null],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.55,10.4,9.6]]],"mostly_clear_n":[["f","M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z","#FCD34D",null],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.55,10.4,9.6]]],"partly":[["f","M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z","#FBBF24",[0.62,0.6,0.4]],["s","M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55","#FBBF24",[0.62,0.6,0.4]],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.85,3.6,3.4]]],"partly_n":[["f","M20.5 14.2A8.5 8.5 0 1 1 9.8 3.5a6.8 6.8 0 0 0 10.7 10.7z","#FCD34D",[0.62,0.6,0.4]],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.85,3.6,3.4]]],"cloudy":[["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#94A3B8",[0.7,7.4,0.6]],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.86,0.6,3.2]]],"fog":[["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#CBD5E1",[0.8,2.4,-1.4]],["s","M4 17.5h16M6 20.6h12","#94A3B8",null]],"drizzle":[["f","M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z","#FBBF24",[0.55,0.4,0.2]],["s","M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55","#FBBF24",[0.55,0.4,0.2]],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.8,4.2,1.2]],["s","M10 18.4l-.8 2.2M14 18.4l-.8 2.2M18 18.4l-.8 2.2","#60A5FA",null]],"rain":[["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.9,1.2,-2.2]],["s","M8.2 17.6l-1.1 3.2M12.2 17.6l-1.1 3.2M16.2 17.6l-1.1 3.2","#60A5FA",null]],"snow":[["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.9,1.2,-2.2]],["f","M7.1 19.3a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0zM11.1 21a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0zM15.1 19.3a1.1 1.1 0 1 0 2.2 0a1.1 1.1 0 1 0 -2.2 0z","#BAE6FD",null]],"storm":[["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#94A3B8",[0.9,1.2,-2.2]],["f","M12.6 13.6l-3.1 4.9h2.6l-1.5 4 4.6 -6h-2.7l1.7 -2.9z","#FBBF24",null]],"drop":[["f","M12 3.2c3.2 4.2 5.8 7.3 5.8 10.4a5.8 5.8 0 0 1 -11.6 0c0 -3.1 2.6 -6.2 5.8 -10.4z","#60A5FA",null]],"wind":[["s","M3 9h10.5a2.6 2.6 0 1 0 -2.6 -2.6M3 13h15a2.6 2.6 0 1 1 -2.6 2.6M3 17h7","#94A3B8",null]],"showers":[["f","M7.8 12a4.2 4.2 0 1 0 8.4 0a4.2 4.2 0 1 0 -8.4 0z","#FBBF24",[0.55,0.4,0.2]],["s","M12 2.6v2.2M12 19.2v2.2M5.35 5.35l1.55 1.55M17.1 17.1l1.55 1.55M2.6 12h2.2M19.2 12h2.2M5.35 18.65l1.55 -1.55M17.1 6.9l1.55 -1.55","#FBBF24",[0.55,0.4,0.2]],["f","M6.2 19h11.3a4 4 0 0 0 .4 -7.98a6 6 0 0 0 -11.6 -1.1a4.5 4.5 0 0 0 -.1 9.08z","#E2E8F0",[0.8,4.2,1.2]],["s","M10 18.4l-.8 2.2M14 18.4l-.8 2.2M18 18.4l-.8 2.2","#60A5FA",null]]};
function wxSvg(key) {
  const els = (WXI[key] || WXI.cloudy).map(([k, d, c, g]) => {
    const p = k === 'f' ? `<path d="${d}" fill="${c}"/>` : `<path d="${d}" fill="none" stroke="${c}" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>`;
    return g ? `<g transform="translate(${g[1]} ${g[2]}) scale(${g[0]})">${p}</g>` : p;
  }).join('');
  return `<svg class="wxi" viewBox="0 0 24 24" aria-hidden="true">${els}</svg>`;
}
const WMO = [[[0], 'clear'], [[1], 'mostly_clear'], [[2], 'partly'], [[3], 'cloudy'], [[45, 48], 'fog'],
  [[51, 53, 55, 56, 57], 'drizzle'], [[61, 63, 65, 66, 67], 'rain'], [[71, 73, 75, 77, 85, 86], 'snow'], [[80, 81, 82], 'showers'], [[95, 96, 99], 'storm']];
/** a WMO weather code: its label and its icon (svg), by day or by night (the moon for clear skies) */
function wmo(code, day = true) {
  const r = WMO.find(x => x[0].includes(+code)) || WMO[3];
  const key = !day && WXI[r[1] + '_n'] ? r[1] + '_n' : !day && r[1] === 'drizzle' || !day && r[1] === 'showers' ? 'rain' : r[1];
  return { label: T('wx.' + r[1]), icon: wxSvg(key) };
}
const mmss = s => { s = Math.max(0, Math.round(s)); return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; };
function bigNum(n) {
  if (n == null) return '—';
  return n >= 1e9 ? (n / 1e9).toFixed(2) + 'B' : n >= 1e6 ? (n / 1e6).toFixed(n >= 1e7 ? 1 : 2) + 'M' : n >= 1e4 ? (n / 1e3).toFixed(0) + 'k' : String(Math.round(n));
}
function dayLabel(d, locale) {
  const today = new Date(); today.setHours(0, 0, 0, 0);
  const x = new Date(d); x.setHours(0, 0, 0, 0);
  const diff = Math.round((x - today) / 86400000);
  if (diff === 0) return T('w.today');
  if (diff === 1) return T('w.tomorrow');
  return x.toLocaleDateString(locale, { weekday: 'long', day: 'numeric', month: 'short' });
}

Object.assign(TYPES, {
  NOWPLAYING: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="np"><img class="art" alt=""><div class="np-t"><b class="tt"></b><span class="sub ar"></span><span class="sub ap"></span></div></div>
      <div class="np-prog"><div class="bar"><i></i></div><div class="np-time"><span class="p"></span><span class="d"></span></div></div>
      <div class="media np-btns"></div>`;
    const art = body.querySelector('.art'), tt = body.querySelector('.tt'), ar = body.querySelector('.ar'), ap = body.querySelector('.ap');
    const prog = body.querySelector('.np-prog'), bar = body.querySelector('.np-prog i'), pt = body.querySelector('.p'), dt = body.querySelector('.d');
    const btnBox = body.querySelector('.np-btns'), ids = ['media.prev', 'media.play_pause', 'media.next'];
    // no cover (none sent, or one that doesn't load): no empty frame where it would be
    let key = null, artSrc;
    art.addEventListener('error', () => { art.hidden = true; });
    return c => {
      const k = ids.map(id => (c.action(id) ? 1 : 0)).join('');
      if (k !== key) { key = k; btnBox.innerHTML = ''; ids.forEach(id => btnBox.appendChild(actionButton(c.action(id), c, id === 'media.play_pause' ? 'main' : ''))); }
      const m = c.data('media'), game = c.data('game');
      if (!m && game) {          // a Steam game and no music: show the game
        tt.textContent = '🎮 ' + game.name; ar.textContent = T('w.game', { t: dur((Date.now() - game.since) / 1000) }); ap.textContent = 'Steam';
        art.hidden = true; prog.hidden = true; return '';
      }
      if (!m) { tt.textContent = T('w.nothing'); ar.textContent = ''; ap.textContent = ''; art.hidden = true; prog.hidden = true; return ''; }
      tt.textContent = m.title; ar.textContent = m.artist || m.album || ''; ap.textContent = m.app || '';
      if (m.art !== artSrc) { artSrc = m.art; if (m.art) art.src = m.art; else art.removeAttribute('src'); }
      if (!m.art) art.hidden = true; else if (art.hidden && (!art.complete || art.naturalWidth)) art.hidden = false;
      prog.hidden = !m.duration;
      if (m.duration) {
        const pos = Math.min(m.duration, (m.position || 0) + (m.playing ? (Date.now() - m.t) / 1000 : 0));
        bar.style.width = (100 * pos / m.duration) + '%'; pt.textContent = mmss(pos); dt.textContent = mmss(m.duration);
      }
      body.classList.toggle('paused', !m.playing);
      return '';
    };
  } },

  WEATHER: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="wx"><span class="wx-e"></span><div><div class="wx-t num"></div><div class="sub wx-l"></div></div></div>
      <div class="sub wx-x"></div><div class="wx-days"></div>`;
    const e = body.querySelector('.wx-e'), tmp = body.querySelector('.wx-t'), lab = body.querySelector('.wx-l'), x = body.querySelector('.wx-x'), days = body.querySelector('.wx-days');
    let stamp = null;
    return c => {
      const d = c.data('weather');
      if (!d) { e.innerHTML = wxSvg('partly'); tmp.textContent = '—'; lab.textContent = T('w.wx_setup'); x.textContent = ''; days.innerHTML = ''; return ''; }
      if (d.t === stamp) return '';
      stamp = d.t;
      const now = wmo(d.code, d.day);
      e.innerHTML = now.icon; tmp.textContent = `${Math.round(d.temp)}${d.unit}`;
      lab.textContent = `${now.label} · ${d.place}`;
      x.innerHTML = `${esc(T('w.feels'))} ${Math.round(d.feels)}° · ${wxSvg('drop')} ${d.humidity}% · ${wxSvg('wind')} ${Math.round(d.wind)} ${esc(d.wind_unit)}`;
      const n = w.cols >= 2 ? 5 : 3;
      days.innerHTML = (d.daily || []).slice(0, n).map((day, i) => {
        const dd = new Date(day.date + 'T12:00');
        const name = i === 0 ? T('w.today') : dd.toLocaleDateString(c.locale, { weekday: 'short' });
        // a day: its name, its icon, highest and lowest on one line, and the chance of rain (the first to leave)
        return `<div class="wx-d"><span class="sub">${esc(name)}</span><span class="wx-de">${wmo(day.code).icon}</span>
          <span class="wx-mm"><b>${Math.round(day.max)}°</b> <span class="sub">${Math.round(day.min)}°</span></span>${day.rain ? `<span class="sub wx-r">${day.rain}%</span>` : ''}</div>`;
      }).join('');
      days.hidden = w.rows < 2 && w.cols < 2;
      return '';
    };
  } },

  CALENDAR: { needs: null, build(w, body, ctx) {
    body.innerHTML = '<div class="rows cal"></div>';
    const box = body.firstChild; let stamp = null, minute = -1;
    return c => {
      const d = c.data('calendar'), m = new Date().getMinutes();
      if (d && d.t === stamp && m === minute) return '';
      stamp = d && d.t; minute = m;
      if (!d) { box.innerHTML = `<div class="sub">${T('w.cal_setup')}</div>`; return ''; }
      const now = Date.now();
      const evs = d.events.filter(ev => new Date(ev.end).getTime() > now).slice(0, 12);
      if (!evs.length) { box.innerHTML = `<div class="sub">${T('w.no_events')}</div>`; return ''; }
      let html = '', last = '';
      for (const ev of evs) {
        const s = new Date(ev.start), label = dayLabel(s, c.locale);
        if (label !== last) { html += `<div class="cal-day">${esc(label)}</div>`; last = label; }
        // (one line each: a long title ends in "…" rather than taking two or three lines of a narrow card)
        const on = s.getTime() <= now;
        const time = ev.allDay ? T('w.all_day') : s.toLocaleTimeString(c.locale, { hour: '2-digit', minute: '2-digit' });
        html += `<div class="r cal-ev${on ? ' on' : ''}"><span class="v small cal-time">${esc(time)}</span><span class="n">${esc(ev.title)}${ev.location ? ` <span class="dim">· ${esc(ev.location)}</span>` : ''}</span></div>`;
      }
      box.innerHTML = html;
      return '';
    };
  } },

  AI: { needs: null, build(w, body, ctx) {
    body.innerHTML = '<div class="rows ai"></div>';
    const box = body.firstChild;
    return c => {
      const d = c.data('ai');
      if (!d) { box.innerHTML = `<div class="sub">${T('w.ai_none')}</div>`; return ''; }
      const now = Date.now(), cl = d.claude;
      let html = '';
      if (cl) {
        const b = cl.block;
        if (b) {
          const pct = Math.min(100, 100 * (now - b.start) / (b.end - b.start));
          html += `<div class="r"><b>Claude Code</b><span class="v">${bigNum(b.tokens)} <span class="dim small">tokens</span></span></div>
            <div class="bar" title="${esc(T('w.ai_block'))}"><i style="width:${pct}%"></i></div>
            <div class="r small"><span class="n dim">${T('w.ai_reset', { t: dur((b.end - now) / 1000) })}</span><span class="v dim">${bigNum(cl.burn)}/min</span></div>`;
        } else {
          html += `<div class="r"><b>Claude Code</b><span class="v dim">${T('w.ai_idle')}</span></div>`;
        }
        for (const s of (cl.sessions || []).slice(0, Math.max(1, w.rows * 2 - 1))) {
          const st = s.working ? 'ok' : s.active ? 'wait' : '';
          html += `<div class="r small ai-s"><span class="dot ${st}"></span><span class="n">${esc(s.project)}${s.title ? ` <span class="dim">· ${esc(s.title)}</span>` : ''}</span>
            <span class="v dim">${s.tokens ? bigNum(s.tokens) : dur((now - s.last) / 1000)}</span></div>`;
        }
      }
      const cx = d.codex;
      if (cx) {
        for (const [k, name] of [['primary', T('w.codex_5h')], ['secondary', T('w.codex_week')]]) {
          if (!cx[k]) continue;
          html += `<div class="r small"><span class="n">Codex · ${name}</span><span class="v">${Math.round(cx[k].used)}%</span></div><div class="bar"><i style="width:${Math.min(100, cx[k].used)}%"></i></div>`;
        }
      }
      box.innerHTML = html || `<div class="sub">${T('w.ai_none')}</div>`;
      return '';
    };
  } },

  POMODORO: { needs: null, build(w, body, ctx) {
    w.pomo = w.pomo || { phase: 'work', end: null, left: (w.work || 25) * 60, done: 0 };
    body.classList.add('center');
    body.innerHTML = `<div class="sub pomo-l"></div><div class="big num pomo-t"></div><div class="media pomo-b">
      <button class="act main" type="button" data-p="go"></button><button class="act" type="button" data-p="reset">${icon('refresh')}</button>
      <button class="act" type="button" data-p="skip">${icon('skip_next')}</button></div>`;
    const lab = body.querySelector('.pomo-l'), tm = body.querySelector('.pomo-t'), go = body.querySelector('[data-p=go]');
    const P = w.pomo, len = ph => (ph === 'work' ? (w.work || 25) : (P.done % 4 === 0 && P.done ? (w.long || 15) : (w.brk || 5))) * 60;
    const left = () => (P.end ? (P.end - Date.now()) / 1000 : P.left);
    const next = () => { if (P.phase === 'work') P.done++; P.phase = P.phase === 'work' ? 'break' : 'work'; P.left = len(P.phase); P.end = null; ctx.save(); };
    body.querySelector('.pomo-b').addEventListener('click', e => {
      const b = e.target.closest('button'); if (!b || S.editing) return;
      buzz(12);
      if (b.dataset.p === 'go') { if (P.end) { P.left = left(); P.end = null; } else P.end = Date.now() + P.left * 1000; }
      else if (b.dataset.p === 'reset') { P.end = null; P.left = len(P.phase); }
      else next();
      ctx.save();
    });
    return c => {
      let s = left();
      if (P.end && s <= 0) {
        const msg = P.phase === 'work' ? T('w.pomo_break') : T('w.pomo_work');
        next(); P.end = Date.now() + P.left * 1000; ctx.save();
        buzz([200, 100, 200]); toast(msg); systemNotify('SideDeck Hub', msg);
        s = left();
      }
      tm.textContent = mmss(s);
      lab.textContent = `${P.phase === 'work' ? T('w.pomo_focus') : T('w.pomo_rest')} · ${P.done} 🍅`;
      go.innerHTML = icon(P.end ? 'pause' : 'play');
      body.classList.toggle('running', !!P.end);
      return '';
    };
  } },

  /* a note: lines added here on the device, as the checklist's tasks but without the box; × deletes one */
  EMPTY: { needs: null, build(w, body, ctx) {
    if (!Array.isArray(w.items)) w.items = [];
    if (!w.items.length && w.text) w.items = String(w.text).split('\n').map(x => x.trim()).filter(Boolean).map(x => ({ id: uid(), text: x }));
    body.innerHTML = `<div class="rows chk-list note-list"></div><form class="chk-add"><input type="text" maxlength="200" placeholder="${esc(T('w.note_add'))}"></form>`;
    const list = body.querySelector('.note-list'), form2 = body.querySelector('.chk-add'), input = form2.querySelector('input');
    const draw = () => {
      list.innerHTML = w.items.length ? '' : `<div class="sub">${T('w.note_empty')}</div>`;
      w.items.forEach(it => {
        const r = h(`<div class="r chk-it note-it"><i class="note-b"></i><span></span><button type="button" class="x" aria-label="×">×</button></div>`);
        r.querySelector('span').textContent = it.text;
        r.querySelector('.x').addEventListener('click', () => { w.items = w.items.filter(x => x !== it); w.text = null; ctx.save(); draw(); });
        list.appendChild(r);
      });
    };
    form2.addEventListener('submit', e => {
      e.preventDefault(); const text = input.value.trim(); if (!text) return;
      w.items.push({ id: uid(), text }); w.text = null; input.value = ''; ctx.save(); draw();
    });
    draw();
    return () => '';
  } },

  CHECKLIST: { needs: null, build(w, body, ctx) {
    w.items = w.items || [];
    body.innerHTML = `<div class="rows chk-list"></div><form class="chk-add"><input type="text" maxlength="120" placeholder="${esc(T('w.chk_add'))}"></form>`;
    const list = body.querySelector('.chk-list'), form2 = body.querySelector('.chk-add'), input = form2.querySelector('input');
    const draw = () => {
      list.innerHTML = w.items.length ? '' : `<div class="sub">${T('w.chk_empty')}</div>`;
      w.items.forEach(it => {
        const r = h(`<div class="r chk-it${it.done ? ' done' : ''}"><label><input type="checkbox" ${it.done ? 'checked' : ''}><span></span></label><button type="button" class="x" aria-label="×">×</button></div>`);
        r.querySelector('span').textContent = it.text;
        r.querySelector('input').addEventListener('change', e => { it.done = e.target.checked; ctx.save(); draw(); buzz(8); });
        r.querySelector('.x').addEventListener('click', () => { w.items = w.items.filter(x => x !== it); ctx.save(); draw(); });
        list.appendChild(r);
      });
    };
    form2.addEventListener('submit', e => {
      e.preventDefault(); const text = input.value.trim(); if (!text) return;
      w.items.push({ id: uid(), text, done: false }); input.value = ''; ctx.save(); draw();
    });
    draw();
    return () => '';
  } },

  /* reminders, added here on the device (+, or a tap on the card): date and time, description, advance notice.
     The next ones first, each with its countdown: yellow from its notice, red when due, grey once past; a tap on
     one edits or deletes it. At the notice and at the date the device shows a window and a notification. */
  REMINDER: { needs: null, build(w, body, ctx) {
    remMigrate(w);
    body.innerHTML = `<div class="rows rm-list"></div><button type="button" class="rm-add">${icon('plus')}<span>${esc(T('w.rem_add'))}</span></button>`;
    const list = body.querySelector('.rm-list'), add = body.querySelector('.rm-add');
    let sig = '';
    const draw = now => {
      const items = w.rems.slice().sort((x, y) => (remAt(x) || 9e15) - (remAt(y) || 9e15));
      const st = items.map(r => remState(r, now));
      // the past ones after the others
      const order = items.map((r, i) => [r, st[i]]).sort((x, y) => (x[1] === 'past') - (y[1] === 'past'));
      const s2 = JSON.stringify(order.map(([r, k]) => [r.id, r.text, r.at, k, remAt(r) ? remLeft(remAt(r) - now) : ''])) + lang();
      if (s2 === sig) return st;
      sig = s2;
      list.innerHTML = order.length ? '' : `<div class="sub">${esc(T('w.rem_empty'))}</div>`;
      for (const [r, k] of order) {
        const at = remAt(r);
        const row = h(`<div class="r rm-it" data-st="${k}"><span class="rm-n"></span><span class="rm-c num" data-st="${k}"></span></div>`);
        row.querySelector('.rm-n').textContent = r.text || (at ? remDate(at, ctx.locale) : T('w.rem_none'));
        row.querySelector('.rm-c').textContent = at ? remLeft(at - now) : '—';
        row.title = at ? remDate(at, ctx.locale) : '';
        row.addEventListener('click', e => { e.stopPropagation(); remEdit(w, r, ctx, () => { sig = ''; draw(Date.now()); }); });
        list.appendChild(row);
      }
      return st;
    };
    const open = e => { if (e) e.stopPropagation(); if (S.editing || EMBED) return; remEdit(w, null, ctx, () => { sig = ''; draw(Date.now()); }); };
    add.addEventListener('click', open);
    list.addEventListener('click', e => { if (e.target === list) open(e); });
    return c => {
      const st = draw(c.now);
      return st.includes('due') ? 'crit' : st.includes('soon') ? 'warn' : '';
    };
  } },

  /* pictures (or animated GIFs) from the PC, one after the other: every few seconds, with a fade or a slide;
     filling the card (cover), whole (contain) or stretched. A tap pauses or plays (the GIFs too). */
  IMAGE: { needs: null, build(w, body, ctx) {
    const g = Object.assign({ ids: [], every: 5, fit: 'cover', fx: 'fade', play: true, gif: true }, w.img || {});
    body.innerHTML = '<div class="img"><div class="img-pause"></div></div>';
    const box = body.firstChild, pz = box.firstChild;
    pz.innerHTML = icon('pause');
    if (!g.ids.length) { box.insertAdjacentHTML('afterbegin', `<div class="img-none">${icon('image')}<span class="sub">${esc(T('w.img_none'))}</span></div>`); return () => ''; }
    box.dataset.ifit = g.fit; box.dataset.fx = g.fx;   // (not data-fit: fitWidget uses that name)
    const ims = g.ids.map((id, i) => { const im = document.createElement('img'); im.alt = ''; im.decoding = 'async'; im.src = mediaUrl(id); im.className = i ? '' : 'on'; box.insertBefore(im, pz); return im; });
    let cur = 0, last = Date.now(), paused = !g.play, snap = null;
    // a GIF stops when paused (or when its animation is off): its frame of now, drawn over it
    const freeze = on => {
      if (snap) { snap.remove(); snap = null; }
      if (!on) return;
      const im = ims[cur]; if (!im.naturalWidth) return;
      snap = document.createElement('canvas'); snap.className = 'img-snap'; snap.width = im.naturalWidth; snap.height = im.naturalHeight;
      try { snap.getContext('2d').drawImage(im, 0, 0); } catch { snap = null; return; }
      snap.dataset.ifit = g.fit; box.insertBefore(snap, pz);
    };
    const show = i => {
      const prev = cur; cur = (i + ims.length) % ims.length; last = Date.now();
      if (prev === cur) return;
      ims[prev].className = 'out'; ims[cur].className = 'on';
      // back to its place out of sight with no transition (else it would cross the card again on its way back)
      setTimeout(() => { const p = ims[prev]; if (p.className !== 'out') return; p.style.transition = 'none'; p.className = ''; void p.offsetWidth; p.style.transition = ''; }, 700);
      freeze(paused || !g.gif);
    };
    ims[0].addEventListener('load', () => freeze(paused || !g.gif), { once: true });
    box.addEventListener('click', e => {
      if (S.editing || EMBED) return;
      e.stopPropagation(); paused = !paused; box.classList.toggle('paused', paused); last = Date.now(); freeze(paused || !g.gif);
    });
    box.classList.toggle('paused', paused);
    return c => {
      if (!paused && ims.length > 1 && c.now - last >= Math.max(2, g.every) * 1000) show(cur + 1);
      return '';
    };
  } },
  /* football (Settings > Data > Football on the PC: the league and the team): tabs for the team's game (live, with
     its goals), today's games, the table and the next games with the form; at least 3 x 3 */
  FOOTBALL: { needs: null, build(w, body, ctx) {
    const g = Object.assign({ tabs: FB_TABS.slice(), tab: 'game' }, w.fb || {});
    const tabs = FB_TABS.filter(t => g.tabs.includes(t)); if (!tabs.length) tabs.push('game');
    let tab = fbTabGet(w.id) || (tabs.includes(g.tab) ? g.tab : tabs[0]); if (!tabs.includes(tab)) tab = tabs[0];
    body.innerHTML = `<div class="fb"><div class="fb-tabs">${tabs.map(t => `<button type="button" data-t="${t}">${esc(T('w.fb_' + t))}</button>`).join('')}</div><div class="fb-body"></div></div>`;
    const tb = body.querySelector('.fb-tabs'), fb = body.querySelector('.fb-body'); let key = '';
    tb.addEventListener('click', e => { const b = e.target.closest('button'); if (!b || S.editing) return; e.stopPropagation(); tab = b.dataset.t; fbTabSet(w.id, tab); key = ''; });
    return c => {
      const d = c.data('football'), k = tab + (d ? JSON.stringify(d) : '-') + Math.floor(Date.now() / 30000);
      tb.querySelectorAll('button').forEach(b => b.classList.toggle('on', b.dataset.t === tab));
      if (k === key) return d && d.game && d.game.state === 'in' && fbMine(d, d.game) ? '' : '';
      key = k;
      if (!d) { fb.innerHTML = `<div class="sub fb-empty">${icon('ball')}<span>${esc(T('w.fb_setup'))}</span></div>`; return ''; }
      fb.innerHTML = (d.stale ? `<div class="fb-stale">⚠ ${esc(T('w.fb_stale'))}</div>` : '') + (tab === 'game' ? fbGame(d, c) : tab === 'today' ? fbToday(d, c) : tab === 'table' ? fbTable(d) : fbNext(d, c))
        + (d.src ? `<div class="fb-src">${esc(T('w.fb_src', { s: d.src }))}</div>` : '');   // (the data's source, as its terms ask)
      return '';
    };
  } },

  /* Windows: the next program (Alt+Tab) and the virtual desktops (before / after, which one of how many) */
  SWITCHER: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="swt"><button type="button" class="act main swt-app" data-a="sys.next_app">${icon('layers')}<span></span></button>
      <div class="swt-d"><button type="button" class="act swt-b" data-a="sys.desktop_prev">${icon('chev_left')}</button>
      <div class="swt-l"><b class="num swt-n"></b><span class="sub swt-t"></span></div>
      <button type="button" class="act swt-b" data-a="sys.desktop_next">${icon('chev_right')}</button></div></div>`;
    const app = body.querySelector('.swt-app span'), n = body.querySelector('.swt-n'), tl = body.querySelector('.swt-t');
    const bs = [...body.querySelectorAll('.swt-b')];
    body.querySelector('.swt').addEventListener('click', e => {
      const b = e.target.closest('[data-a]'); if (!b || b.disabled || S.editing || EMBED) return;
      e.stopPropagation(); const a = ctx.action(b.dataset.a); if (a) ctx.run(a);
    });
    return c => {
      const a = c.action('sys.next_app'); app.textContent = a ? a.name : T('w.sw_app');
      const d = c.data('desktops'), cnt = d ? d.count : 0, cur = d ? d.current : 0;
      n.textContent = d ? `${cur} / ${cnt}` : '';
      tl.textContent = !d ? T('w.sw_desk') : cnt < 2 ? T('w.sw_one') : T('w.sw_desk');
      bs.forEach((b, i) => { b.disabled = !c.action(b.dataset.a) || (d && cnt < 2) || (d && (i ? cur >= cnt : cur <= 1)); });
      return '';
    };
  } },

  /* the month: its days in a grid (today in the widget's colour, a dot on days with calendar events); ‹ › go to the
     months before and after, a tap on the month's name comes back to this one */
  MONTH: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="mo"><div class="mo-h"><button type="button" class="mo-nav" data-m="-1">‹</button><b class="mo-t"></b>
      <button type="button" class="mo-nav" data-m="1">›</button></div><div class="mo-g"></div></div>`;
    const tt = body.querySelector('.mo-t'), grid = body.querySelector('.mo-g');
    let off = 0, key = '';
    body.querySelector('.mo-h').addEventListener('click', e => {
      if (S.editing || EMBED) return;
      const b = e.target.closest('.mo-nav'); off = b ? off + +b.dataset.m : 0; key = ''; e.stopPropagation();
    });
    return c => {
      const now = new Date(), cal = c.data('calendar');
      const k = `${off}|${now.toDateString()}|${cal ? cal.t : ''}|${c.locale}`;
      if (k === key) return '';
      key = k;
      const first = new Date(now.getFullYear(), now.getMonth() + off, 1);
      const sunday = /^en-US|^en$|^pt-BR|^ja|^ko|^zh/.test(c.locale || '');     // weeks start on Sunday there
      const lead = (first.getDay() + (sunday ? 0 : 6)) % 7;
      const days = new Date(first.getFullYear(), first.getMonth() + 1, 0).getDate();
      const evDays = new Set();
      ((cal && cal.events) || []).forEach(ev => { const d = new Date(ev.start); if (d.getMonth() === first.getMonth() && d.getFullYear() === first.getFullYear()) evDays.add(d.getDate()); });
      const name = first.toLocaleDateString(c.locale, { month: 'long', year: first.getFullYear() === now.getFullYear() ? undefined : 'numeric' });
      tt.textContent = name.charAt(0).toUpperCase() + name.slice(1);
      const wd = Array.from({ length: 7 }, (_, i) => new Date(2024, 0, (sunday ? 7 : 1) + i).toLocaleDateString(c.locale, { weekday: 'narrow' }));
      const weeks = Math.ceil((lead + days) / 7);
      let html = wd.map(x => `<span class="mo-wd">${esc(x)}</span>`).join('');
      for (let i = 0; i < weeks * 7; i++) {
        const d = i - lead + 1, inM = d >= 1 && d <= days;
        const date = new Date(first.getFullYear(), first.getMonth(), d);
        const today = date.toDateString() === now.toDateString();
        html += `<span class="mo-d${inM ? '' : ' out'}${today ? ' today' : ''}${inM && evDays.has(d) ? ' ev' : ''}"><i>${date.getDate()}</i></span>`;
      }
      grid.style.gridTemplateRows = `auto repeat(${weeks}, 1fr)`;
      grid.innerHTML = html;
      return '';
    };
  } },

  /* a timer counting down from its minutes (−/+ change them while stopped), or a stopwatch counting up; at zero the
     card turns red for a moment, with a vibration, a sound and a notification */
  TIMER: { needs: null, build(w, body, ctx) {
    const T0 = Object.assign({ mode: 'down', min: 5 }, w.tmr || {});
    w.tmr = T0;
    const P = T0.run || (T0.run = { end: null, left: T0.min * 60, since: null, acc: 0 });
    const down = T0.mode !== 'up';
    body.classList.add('center');
    body.innerHTML = `<div class="sub pomo-l"></div><div class="big num pomo-t"></div><div class="media pomo-b">
      ${down ? `<button class="act" type="button" data-p="-">${icon('minus')}</button>` : ''}
      <button class="act main" type="button" data-p="go"></button><button class="act" type="button" data-p="reset">${icon('refresh')}</button>
      ${down ? `<button class="act" type="button" data-p="+">${icon('plus')}</button>` : ''}</div>`;
    const lab = body.querySelector('.pomo-l'), tm = body.querySelector('.pomo-t'), go = body.querySelector('[data-p=go]');
    const left = () => (P.end ? (P.end - Date.now()) / 1000 : P.left);
    const upNow = () => P.acc + (P.since ? (Date.now() - P.since) / 1000 : 0);
    let doneAt = 0;
    body.querySelector('.pomo-b').addEventListener('click', e => {
      const b = e.target.closest('button'); if (!b || S.editing || EMBED) return;
      e.stopPropagation(); buzz(12);
      const p = b.dataset.p;
      if (down) {
        if (p === 'go') { if (P.end) { P.left = Math.max(0, left()); P.end = null; } else { if (P.left <= 0) P.left = T0.min * 60; P.end = Date.now() + P.left * 1000; } }
        else if (p === 'reset') { P.end = null; P.left = T0.min * 60; doneAt = 0; }
        else if (!P.end) { T0.min = Math.max(1, Math.min(600, T0.min + (p === '+' ? 1 : -1))); P.left = T0.min * 60; }
      } else {
        if (p === 'go') { if (P.since) { P.acc = upNow(); P.since = null; } else P.since = Date.now(); }
        else { P.since = null; P.acc = 0; }
      }
      ctx.save();
    });
    const fmtT = s => { s = Math.max(0, Math.round(s)); const h = Math.floor(s / 3600); return h ? `${h}:${String(Math.floor(s / 60) % 60).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}` : mmss(s); };
    return c => {
      let s, run;
      if (down) {
        s = left(); run = !!P.end;
        if (P.end && s <= 0) {
          P.end = null; P.left = 0; s = 0; run = false; ctx.save(); doneAt = Date.now();
          const msg = T('w.tmr_done', { n: T0.min });
          buzz([300, 120, 300, 120, 300]); toast(msg); systemNotify('SideDeck Hub', msg); tmrBeep();
        }
      } else { s = upNow(); run = !!P.since; }
      tm.textContent = fmtT(s);
      lab.textContent = down ? T('w.tmr_down', { n: T0.min }) : T('w.tmr_up');
      go.innerHTML = icon(run ? 'pause' : 'play');
      body.classList.toggle('running', run);
      body.querySelectorAll('[data-p="-"],[data-p="+"]').forEach(b => { b.disabled = run; });
      return doneAt && Date.now() - doneAt < 15000 ? 'crit' : '';
    };
  } },

  /* the media playing on the PC and the ones played before it (Windows gives no "next up"), with the media keys */
  QUEUE: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="q-now"><img class="art" alt=""><div class="np-t"><span class="q-k sub"></span><b class="tt"></b><span class="sub ar"></span></div></div>
      <div class="rows q-list"></div><div class="media q-btns"></div>`;
    const art = body.querySelector('.art'), tt = body.querySelector('.tt'), ar = body.querySelector('.ar'), qk = body.querySelector('.q-k');
    const list = body.querySelector('.q-list'), btnBox = body.querySelector('.q-btns'), ids = ['media.prev', 'media.play_pause', 'media.next'];
    let key = null, lk = null, artSrc;
    art.addEventListener('error', () => { art.hidden = true; });
    return c => {
      const k = ids.map(id => (c.action(id) ? 1 : 0)).join('');
      if (k !== key) { key = k; btnBox.innerHTML = ''; ids.forEach(id => btnBox.appendChild(actionButton(c.action(id), c, id === 'media.play_pause' ? 'main' : ''))); }
      const m = c.data('media'), q = c.data('queue');
      qk.textContent = m ? (m.playing ? T('w.q_now') : T('w.q_paused')) + (m.app ? ` · ${m.app}` : '') : '';
      tt.textContent = m ? m.title : T('w.nothing'); ar.textContent = m ? m.artist || m.album || '' : '';
      if (m && m.art !== artSrc) { artSrc = m.art; if (m.art) art.src = m.art; else art.removeAttribute('src'); }
      art.hidden = !(m && m.art);
      const items = (q && q.items) || [];
      const l2 = JSON.stringify(items);
      if (l2 !== lk) {
        lk = l2;
        list.innerHTML = (items.length ? `<div class="cal-day">${esc(T('w.q_before'))}</div>` : '') + items.map(x =>
          `<div class="r q-it"><span class="q-ic">${icon('music')}</span><span class="n">${esc(x.title)}${x.artist ? ` <span class="dim">· ${esc(x.artist)}</span>` : ''}</span></div>`).join('');
      }
      body.classList.toggle('paused', !(m && m.playing));
      return '';
    };
  } },

  /* the texts last copied on the PC (with Settings > Data > Share the PC's clipboard): a tap copies one here;
     "Send to the PC" puts a text from this device on the PC's clipboard */
  CLIPBOARD: { needs: null, build(w, body, ctx) {
    body.innerHTML = `<div class="rows clip-list"></div><button type="button" class="clip-send">${icon('upload')}<span>${esc(T('w.clip_send'))}</span></button>`;
    const list = body.querySelector('.clip-list'); let lk = null;
    body.querySelector('.clip-send').addEventListener('click', e => { e.stopPropagation(); if (!S.editing && !EMBED) clipSend(); });
    list.addEventListener('click', e => {
      const r = e.target.closest('.clip-it'); if (!r || S.editing || EMBED) return;
      e.stopPropagation(); const d = ctx.data('clip'); const it = d && d.items.find(x => x.id === r.dataset.id);
      if (it) clipCopy(it.text);
    });
    return c => {
      const d = c.data('clip'), k = d ? JSON.stringify(d.items) : 'off';
      if (k === lk) return '';
      lk = k;
      if (!d) { list.innerHTML = `<div class="sub">${esc(T('w.clip_off'))}</div>`; return ''; }
      list.innerHTML = d.items.length ? d.items.map(x => `<div class="r clip-it" data-id="${esc(x.id)}"><span class="n">${esc(x.text.replace(/\s+/g, ' '))}</span><span class="clip-c">${icon('copy')}</span></div>`).join('')
        : `<div class="sub">${esc(T('w.clip_empty'))}</div>`;
      return '';
    };
  } },

  /* the PC's folders (Quick access), recent files and programs: a tap opens one on the PC */
  RECENT: { needs: null, build(w, body, ctx) {
    const show = (w.rec && w.rec.show) || 'all';
    body.innerHTML = `<div class="rows rc-list"></div>`;
    const list = body.firstChild; let lk = null;
    list.addEventListener('click', e => {
      const r = e.target.closest('[data-id]'); if (!r || S.editing || EMBED) return;
      e.stopPropagation(); buzz(12); runAction({ id: 'pc.open_recent' }, r.dataset.id);
    });
    const KI = { folder: 'folder', image: 'image', video: 'videocam', music: 'music', doc: 'file', code: 'code', archive: 'archive', file: 'file' };
    return c => {
      const d = c.data('recent'), k = d ? JSON.stringify(d) + show : 'off';
      if (k === lk) return '';
      lk = k;
      if (!d) { list.innerHTML = `<div class="sub">${esc(T('w.rc_off'))}</div>`; return ''; }
      const apps = show === 'all' || show === 'apps' ? d.apps || [] : [];
      const places = show === 'all' || show === 'folders' ? (d.folders || []).concat(d.files || []) : show === 'files' ? d.files || [] : [];
      let html = '';
      if (apps.length) html += `<div class="rc-apps">${apps.map(a => `<button type="button" class="rc-app" data-id="${esc(a.id)}" title="${esc(a.name)}">
        ${a.icon ? `<img alt="" src="data:image/png;base64,${a.icon}">` : `<span class="rc-ai">${icon('apps')}</span>`}<span>${esc(a.name)}</span></button>`).join('')}</div>`;
      html += places.map(x => `<div class="r rc-it" data-id="${esc(x.id)}"><span class="rc-ic k-${esc(x.kind)}">${icon(KI[x.kind] || 'file')}</span><span class="n">${esc(x.name)}${x.where ? ` <span class="dim">· ${esc(x.where)}</span>` : ''}</span></div>`).join('');
      list.innerHTML = html || `<div class="sub">${esc(T(show === 'files' && d.files && !d.files.length ? 'w.rc_nofiles' : 'w.rc_empty'))}</div>`;
      return '';
    };
  } },
});

/* ---------------------------------------------------------------- football helpers */
const FB_TABS = ['game', 'today', 'table', 'next'];
function fbTabGet(id) { try { return (JSON.parse(localStorage.getItem('pcdash.fbtab') || '{}'))[id]; } catch { return null; } }
function fbTabSet(id, t) { try { const o = JSON.parse(localStorage.getItem('pcdash.fbtab') || '{}'); o[id] = t; localStorage.setItem('pcdash.fbtab', JSON.stringify(o)); } catch { /* private */ } }
const fbMine = (d, e) => d.team && e && (e.home.id === d.team.id || e.away.id === d.team.id);
function fbCrest(t) { return t.logo ? `<img class="fb-cr" alt="" src="${t.logo}">` : `<span class="fb-cr fb-ab">${esc((t.abbr || '?').slice(0, 3))}</span>`; }
function fbWhen(e, loc, long) {
  const dt = new Date(e.date); if (isNaN(dt)) return '';
  const time = dt.toLocaleTimeString(loc, { hour: '2-digit', minute: '2-digit' });
  const today = new Date(); const same = dt.toDateString() === today.toDateString();
  return same ? time : dt.toLocaleDateString(loc, long ? { weekday: 'short', day: 'numeric', month: 'short' } : { day: '2-digit', month: '2-digit' }) + ' · ' + time;
}
function fbState(e, loc) {
  if (e.state === 'in') return `<span class="fb-live">● ${esc(e.clock || T('w.fb_live'))}</span>`;
  if (e.state === 'post') return `<span class="fb-ft">${esc(T('w.fb_ft'))}</span>`;
  return `<span class="fb-pre">${esc(fbWhen(e, loc, true))}</span>`;
}
function fbGame(d, c) {
  const e = d.game;
  if (!d.team) return `<div class="sub fb-empty">${icon('ball')}<span>${esc(T('w.fb_noteam'))}</span></div>`;
  if (!e) return `<div class="sub fb-empty">${icon('ball')}<span>${esc(T('w.fb_nogame'))}</span></div>`;
  const sc = e.state === 'pre' ? '<span class="fb-vs">vs</span>' : `${esc(e.home.score ?? 0)}<i>-</i>${esc(e.away.score ?? 0)}`;
  const goals = side => e.goals.filter(x => x.team === side).map(x => `<div>${esc(x.player)} <b>${esc(x.min)}</b>${x.pen ? ' (P)' : ''}${x.og ? ' (AG)' : ''}</div>`).join('');
  return `<div class="fb-g${e.state === 'in' ? ' live' : ''}"><div class="sub fb-comp">${esc(e.comp || d.league.name)}</div>
    <div class="fb-row"><div class="fb-t">${fbCrest(e.home)}<b>${esc(e.home.name)}</b></div><div class="fb-sc num">${sc}</div><div class="fb-t">${fbCrest(e.away)}<b>${esc(e.away.name)}</b></div></div>
    <div class="fb-st">${fbState(e, c.locale)}</div>
    ${e.goals.length ? `<div class="fb-goals"><div>${goals('home')}</div><div>${goals('away')}</div></div>` : ''}</div>`;
}
function fbLine(e, d, c) {
  const st = e.state === 'in' ? `<span class="fb-live">● ${esc(e.clock)}</span>` : e.state === 'post' ? `<span class="fb-ft">${esc(T('w.fb_ft'))}</span>`
    : `<span class="fb-pre">${esc(new Date(e.date).toLocaleTimeString(c.locale, { hour: '2-digit', minute: '2-digit' }))}</span>`;
  const sc = e.state === 'pre' ? '–' : `${esc(e.home.score ?? 0)}-${esc(e.away.score ?? 0)}`;
  return `<div class="r fb-l${fbMine(d, e) ? ' me' : ''}"><span class="fb-s">${st}</span><span class="n fb-h">${esc(e.home.name)}</span><b class="num fb-x">${sc}</b><span class="n fb-a">${esc(e.away.name)}</span></div>`;
}
function fbToday(d, c) {
  const order = { in: 0, pre: 1, post: 2 };
  const evs = (d.today || []).slice().sort((a, b) => order[a.state] - order[b.state] || new Date(a.date) - new Date(b.date));
  if (!evs.length) return `<div class="sub fb-empty">${esc(T('w.fb_notoday'))}</div>`;
  return `<div class="rows fb-list">${evs.map(e => fbLine(e, d, c)).join('')}</div>`;
}
function fbTable(d) {
  if (!d.table || !d.table.length) return `<div class="sub fb-empty">${esc(T('w.fb_notable'))}</div>`;
  let grp = null;
  return `<div class="fb-tbl"><div class="fb-tr fb-th"><span>#</span><span class="n">${esc(T('w.fb_team'))}</span><span>${esc(T('w.fb_p'))}</span><span>${esc(T('w.fb_gd'))}</span><span>${esc(T('w.fb_pts'))}</span></div>
    <div class="fb-tb">${d.table.map(r => (r.group && r.group !== grp ? `<div class="cal-day">${esc(grp = r.group)}</div>` : '') +
      `<div class="fb-tr${d.team && r.id === d.team.id ? ' me' : ''}"><span>${r.rank}</span><span class="n">${esc(r.name)}</span><span>${r.p}</span><span>${r.gd > 0 ? '+' : ''}${r.gd}</span><b>${r.pts}</b></div>`).join('')}</div></div>`;
}
function fbNext(d, c) {
  if (!d.team) return `<div class="sub fb-empty">${icon('ball')}<span>${esc(T('w.fb_noteam'))}</span></div>`;
  const form = (d.last || []).map(e => {
    const home = e.home.id === d.team.id, a = +(home ? e.home.score : e.away.score), b = +(home ? e.away.score : e.home.score);
    const r = a > b ? 'w' : a < b ? 'l' : 'd';
    return `<i class="fb-f r-${r}" title="${esc(e.home.abbr + ' ' + e.home.score + '-' + e.away.score + ' ' + e.away.abbr)}">${esc(T('w.fb_' + r))}</i>`;
  }).join('');
  const rows = (d.next || []).map(e => {
    const home = e.home.id === d.team.id, o = home ? e.away : e.home;
    return `<div class="r fb-l"><span class="fb-s fb-pre">${esc(fbWhen(e, c.locale))}</span><span class="n">${esc(o.name)} <span class="dim">(${esc(T(home ? 'w.fb_home' : 'w.fb_away'))})</span></span><span class="dim fb-c">${esc(e.comp || '')}</span></div>`;
  }).join('');
  return `${form ? `<div class="fb-form"><span class="sub">${esc(T('w.fb_form'))}</span>${form}</div>` : ''}<div class="rows fb-list">${rows || `<div class="sub">${esc(T('w.fb_nonext'))}</div>`}</div>`;
}
/** a short sound when a timer ends */
function tmrBeep() {
  try {
    const a = new (window.AudioContext || window.webkitAudioContext)(), t = a.currentTime;
    [0, 0.28, 0.56].forEach(d => { const o = a.createOscillator(), g = a.createGain(); o.frequency.value = 880; o.connect(g); g.connect(a.destination);
      g.gain.setValueAtTime(0.0001, t + d); g.gain.exponentialRampToValueAtTime(0.25, t + d + 0.02); g.gain.exponentialRampToValueAtTime(0.0001, t + d + 0.22);
      o.start(t + d); o.stop(t + d + 0.25); });
  } catch { /* no sound */ }
}
/** copies a text of the PC's clipboard to this device's */
function clipCopy(text) {
  const ok = () => toast(T('w.clip_copied'));
  if (navigator.clipboard && window.isSecureContext) { navigator.clipboard.writeText(text).then(ok, () => clipCopyOld(text) && ok()); return; }
  if (clipCopyOld(text)) ok(); else toast(T('w.clip_fail'), true);
}
function clipCopyOld(text) {
  const ta = document.createElement('textarea'); ta.value = text; ta.style.cssText = 'position:fixed;opacity:0;top:0;left:0';
  document.body.appendChild(ta); ta.select(); let ok = false; try { ok = document.execCommand('copy'); } catch { /* no */ }
  ta.remove(); return ok;
}
/** a text from this device to the PC's clipboard: typed or pasted in a small window */
function clipSend() {
  openDialog(T('w.clip_send'), `<label class="f"><span>${T('w.clip_text')}</span><textarea id="fClip" rows="5" maxlength="20000" style="resize:vertical"></textarea></label>`,
    [{ label: T('b.cancel') }, { label: T('w.clip_go'), cls: 'primary', click: () => {
      const v = form.querySelector('#fClip').value; if (!v) return false;
      runAction({ id: 'pc.clip_set' }, v);
    } }]);
  const ta = form.querySelector('#fClip');
  if (navigator.clipboard && navigator.clipboard.readText && window.isSecureContext) navigator.clipboard.readText().then(t => { if (t && !ta.value) ta.value = t; }, () => {});
  setTimeout(() => ta.focus(), 50);
}
const _CFG_ON = (c, k, def = true) => c && c[k] != null && c[k] !== '' ? c[k] !== '0' && c[k] !== 'false' : def;
const _EMB = () => typeof window !== 'undefined' && !!window.PCDASH_EMBED;
const _SAMPLE_MIXER = { master: { vol: 68, muted: false }, sessions: [
  { name: 'Spotify', vol: 72, muted: false }, { name: 'Discord', vol: 85, muted: false }, { name: 'Chrome', vol: 50, muted: true }] };
const _SAMPLE_OBS = { connected: true, recording: true, recTime: '00:14:32', streaming: true, streamTime: '01:08:15',
  scene: 'Gaming', scenes: ['Starting Soon', 'Gaming', 'Just Chatting'], inputs: [{ name: 'Mic/Aux', muted: false }, { name: 'Desktop', muted: false }] };
const _SAMPLE_HA = { entities: [
  { id: 'light.office', name: 'Office Light', state: 'on', on: true, unit: '', domain: 'light', brightness: 80 },
  { id: 'switch.desk', name: 'Desk Lamp', state: 'off', on: false, unit: '', domain: 'switch' },
  { id: 'sensor.temp', name: 'Office Temp', state: '22.4', on: null, unit: '°C', domain: 'sensor' }] };
const _SAMPLE_DEV = {
  repos: [{ name: 'SideDeck', path: '', branch: 'main', dirty: 2, ok: true }],
  ports: [{ port: 3000, label: 'Web', up: true, url: 'http://localhost:3000' }, { port: 8080, label: 'API', up: false, url: 'http://localhost:8080' }],
  docker: [{ name: 'redis', state: 'running', status: 'Up 3h' }] };
const _SAMPLE_NOTES = { file: 'notes.md', text: '- Review PR #12\n- Test new widgets\n- Tag release' };
const _SAMPLE_FEED = { items: [
  { title: 'SideDeck Hub adds 12 new widgets', source: 'GitHub', link: '', date: 'Today' },
  { title: 'PresentMon 2.6 improves 1% lows', source: 'Intel', link: '', date: 'Yesterday' }] };
const _SAMPLE_TICKER = { items: [
  { symbol: 'BTC', label: 'BTC/USD', price: 94250, change: 2.45, currency: 'USD' },
  { symbol: 'ETH', label: 'ETH/USD', price: 3480.5, change: -0.82, currency: 'USD' },
  { symbol: 'EUR/USD', label: 'EUR/USD', price: 1.0842, change: null, currency: 'USD' }] };
const _DEF_ZONES = 'Lisbon=Europe/Lisbon,New York=America/New_York,Tokyo=Asia/Tokyo';
const _PWR_MAP = {
  lock: ['sys.lock', 'lock', 'Lock'], monitor: ['sys.monitor_off', 'monitor_off', 'Screen'],
  sleep: ['sys.sleep', 'bedtime', 'Sleep'], signout: ['sys.signout', 'logout', 'Sign out'],
  restart: ['sys.restart', 'restart', 'Restart'], shutdown: ['sys.shutdown', 'power', 'Shut down'],
};

Object.assign(TYPES, {
  MIXER: { needs: null, build(w, body, ctx) {
    const cfg = w.cfg || {};
    const maxApps = Math.max(1, Math.min(12, +(cfg.maxApps || 4)));
    const showMaster = _CFG_ON(cfg, 'showMaster', true);
    const flt = String(cfg.filter || '').trim().toLowerCase();
    let lastSig = '';
    const el = h('<div class="mx-w"></div>'); body.appendChild(el);
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-mute]'); if (!b) return;
      const name = b.dataset.mute;
      if (name === '__master__') runAction({ id: 'volume.mute' });
      else runAction({ id: 'pc.mixer_mute' }, name);
    });
    let dragT = 0;
    el.addEventListener('input', e => {
      const inp = e.target.closest('input[data-app]'); if (!inp) return;
      const val = Math.round(+inp.value);
      const pv = inp.parentElement.querySelector('.mx-p'); if (pv) pv.textContent = val + '%';
      const now = Date.now(); if (now - dragT < 120) return; dragT = now;
      if (inp.dataset.app === '__master__') runAction({ id: 'volume.set' }, val, true);
      else runAction({ id: 'pc.mixer_vol' }, inp.dataset.app + '|' + val, true);
    });
    el.addEventListener('change', e => {
      const inp = e.target.closest('input[data-app]'); if (!inp) return;
      const val = Math.round(+inp.value);
      if (inp.dataset.app === '__master__') runAction({ id: 'volume.set' }, val, true);
      else runAction({ id: 'pc.mixer_vol' }, inp.dataset.app + '|' + val, true);
    });
    return c => {
      if (el.querySelector('input:active')) return;
      const d = c.data('mixer') || (_EMB() ? _SAMPLE_MIXER : null);
      if (!d) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.no_data'))}</div>`; } return ''; }
      let rows = [];
      if (showMaster && d.master) rows.push({ key: '__master__', name: T('w.mx_master'), vol: d.master.vol || 0, muted: !!d.master.muted, master: true });
      const apps = (d.sessions || []).filter(s => !flt || s.name.toLowerCase().includes(flt)).slice(0, maxApps);
      for (const s of apps) rows.push({ key: s.name, name: s.name, vol: s.vol || 0, muted: !!s.muted });
      const sig = JSON.stringify(rows);
      if (sig === lastSig) return '';
      lastSig = sig;
      el.innerHTML = rows.length ? rows.map(r => `<div class="mx-r${r.master ? ' master' : ''}${r.muted ? ' muted' : ''}">
        <button type="button" class="mx-m" data-mute="${esc(r.key)}" title="${esc(r.name)}">${icon(r.muted ? 'volume_off' : 'volume_up')}</button>
        <div class="mx-b"><div class="mx-h"><span class="mx-n">${esc(r.name)}</span><span class="mx-p">${r.vol}%</span></div>
        <input type="range" min="0" max="100" value="${r.vol}" data-app="${esc(r.key)}"></div></div>`).join('')
        : `<div class="sub">${esc(T('w.no_data'))}</div>`;
      return '';
    };
  } },

  FPS: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const target = Math.max(15, Math.min(500, +(cfg.targetFps || 60)));
    const showGraph = _CFG_ON(cfg, 'showGraph', true);
    const showGame = _CFG_ON(cfg, 'showGame', true);
    body.innerHTML = `<div class="fps-w">
      <div class="fps-top"><div class="fps-big"><span class="fps-v">—</span><small>FPS</small></div>
      <div class="fps-m"><span class="fps-low">1% —</span><span class="fps-ft">— ms</span></div></div>
      ${showGame ? '<div class="fps-g sub"></div>' : ''}
      ${showGraph ? '<svg class="fps-sp" viewBox="0 0 120 32" preserveAspectRatio="none"><polyline fill="none" stroke="var(--acc)" stroke-width="2" points=""/></svg>' : ''}
    </div>`;
    const vEl = body.querySelector('.fps-v'), lowEl = body.querySelector('.fps-low'), ftEl = body.querySelector('.fps-ft');
    const gEl = body.querySelector('.fps-g'), spEl = body.querySelector('.fps-sp polyline');
    return c => {
      const fps = c.val('fps.fps') ?? (_EMB() ? 144 : null);
      const low = c.val('fps.low1') ?? (_EMB() ? 96 : null);
      const ft = c.val('fps.frametime') ?? (_EMB() ? 6.9 : null);
      vEl.textContent = fps == null ? '—' : Math.round(fps);
      vEl.style.color = fps == null ? '' : fps >= target ? 'var(--ok,#22c55e)' : fps >= target * 0.7 ? 'var(--warn,#eab308)' : 'var(--crit,#ef4444)';
      lowEl.textContent = `1% ${low == null ? '—' : Math.round(low)}`;
      ftEl.textContent = `${ft == null ? '—' : ft.toFixed(1)} ms`;
      if (gEl) { const gm = c.data('game'); gEl.textContent = gm && gm.name ? gm.name : (_EMB() ? 'Cyberpunk 2077' : T('w.fps_idle')); }
      if (spEl) {
        const hist = (c.hist('fps.frametime', 60) || []).map(p => p[1]).filter(x => typeof x === 'number' && Number.isFinite(x));
        const pts = hist.length >= 2 ? hist : (_EMB() ? [7.1, 6.8, 7.4, 6.5, 6.9, 8.2, 6.6, 6.9] : []);
        if (pts.length >= 2) {
          const mx = Math.max(16.7, ...pts) * 1.1;
          spEl.setAttribute('points', pts.map((v, i) => `${(i / (pts.length - 1) * 120).toFixed(1)},${(30 - Math.min(28, v / mx * 28)).toFixed(1)}`).join(' '));
        } else spEl.setAttribute('points', '');
      }
      return '';
    };
  } },

  OBS: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const showScenes = _CFG_ON(cfg, 'showScenes', true);
    const showAudio = _CFG_ON(cfg, 'showAudio', true);
    const showReplay = _CFG_ON(cfg, 'showReplay', true);
    let lastSig = '';
    const el = h('<div class="obs-w"></div>'); body.appendChild(el);
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-obs]'); if (!b) return;
      runAction({ id: 'pc.obs_cmd' }, b.dataset.obs);
    });
    return c => {
      const d = c.data('obs') || (_EMB() ? _SAMPLE_OBS : null);
      if (!d) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.obs_off'))}</div>`; } return ''; }
      const sig = JSON.stringify([d, showScenes, showAudio, showReplay]);
      if (sig === lastSig) return ''; lastSig = sig;
      let html = `<div class="obs-top">
        <button type="button" class="obs-btn${d.streaming ? ' live' : ''}" data-obs="stream">${d.streaming ? '● LIVE' : 'LIVE'}${d.streaming && d.streamTime ? ` <small>${esc(d.streamTime)}</small>` : ''}</button>
        <button type="button" class="obs-btn${d.recording ? ' rec' : ''}" data-obs="record">${d.recording ? '● REC' : 'REC'}${d.recording && d.recTime ? ` <small>${esc(d.recTime)}</small>` : ''}</button>
        ${showReplay ? `<button type="button" class="obs-btn" data-obs="replay">Replay</button>` : ''}
      </div>`;
      if (showScenes && (d.scenes || []).length) {
        html += `<div class="obs-sc">${d.scenes.slice(0, 8).map(s => `<button type="button" class="${s === d.scene ? 'on' : ''}" data-obs="${esc('scene|' + s)}">${esc(s)}</button>`).join('')}</div>`;
      }
      if (showAudio && (d.inputs || []).length) {
        html += `<div class="obs-aud">${d.inputs.slice(0, 6).map(a => `<button type="button" class="${a.muted ? 'muted' : ''}" data-obs="${esc('mute|' + a.name)}">${icon(a.muted ? 'mic_off' : 'volume_up')}<span>${esc(a.name)}</span></button>`).join('')}</div>`;
      }
      el.innerHTML = html; return '';
    };
  } },

  BATTERIES: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const lowPct = Math.max(5, Math.min(50, +(cfg.lowPct || 20)));
    const showPc = _CFG_ON(cfg, 'showPc', true);
    const showBt = _CFG_ON(cfg, 'showBt', true);
    let lastSig = '';
    const el = h('<div class="bat-w rows"></div>'); body.appendChild(el);
    return c => {
      const items = [];
      if (showPc) {
        const pc = c.val('bat.level');
        if (pc != null) items.push({ name: 'PC', pct: Math.round(pc), plugged: (c.val('bat.plugged') || 0) > 0.5 });
      }
      if (showBt) {
        for (const [id, s] of c.catalog.entries()) {
          if (!/^bt\..+\.battery$/.test(id)) continue;
          const v = c.val(id); if (v != null) items.push({ name: s.name || id, pct: Math.round(v), plugged: false });
        }
      }
      if (!items.length && _EMB()) {
        items.push({ name: 'PC', pct: 78, plugged: true }, { name: 'MX Master 3S', pct: 64, plugged: false }, { name: 'G Pro X', pct: 18, plugged: false });
      }
      const sig = JSON.stringify(items); if (sig === lastSig) return ''; lastSig = sig;
      el.innerHTML = items.length ? items.map(it => {
        const cls = it.pct <= lowPct && !it.plugged ? ' low' : it.plugged ? ' chg' : '';
        return `<div class="bat-r${cls}"><div class="bat-h"><span class="n">${esc(it.name)}${it.plugged ? ' ⚡' : ''}</span><b>${it.pct}%</b></div>
          <div class="bat-bar"><i style="width:${Math.max(0, Math.min(100, it.pct))}%"></i></div></div>`;
      }).join('') : `<div class="sub">${esc(T('w.no_data'))}</div>`;
      return '';
    };
  } },

  PRIVACY: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const onAirLabel = String(cfg.onAirLabel || 'ON AIR');
    const showMicBtn = _CFG_ON(cfg, 'showMicBtn', true);
    const showLock = _CFG_ON(cfg, 'showLock', true);
    body.innerHTML = `<div class="prv-w">
      <div class="prv-badge"><i class="prv-dot"></i><b class="prv-txt"></b></div>
      <div class="prv-chips"><span class="prv-cam"></span><span class="prv-mic"></span>${showLock ? '<span class="prv-lck"></span>' : ''}</div>
      ${showMicBtn ? `<button type="button" class="prv-b"></button>` : ''}
    </div>`;
    const badge = body.querySelector('.prv-badge'), txt = body.querySelector('.prv-txt');
    const camEl = body.querySelector('.prv-cam'), micEl = body.querySelector('.prv-mic');
    const lckEl = body.querySelector('.prv-lck'), btn = body.querySelector('.prv-b');
    if (btn) btn.addEventListener('click', () => runAction({ id: 'mic.mute' }));
    return c => {
      const cam = (c.val('privacy.camera') ?? (_EMB() ? 1 : 0)) > 0.5;
      const mic = (c.val('privacy.mic') ?? (_EMB() ? 1 : 0)) > 0.5;
      const muted = (c.val('audio.mic_mute') ?? 0) > 0.5;
      const locked = (c.val('session.locked') ?? 0) > 0.5;
      const active = cam || mic;
      badge.className = 'prv-badge' + (active ? ' on' : '');
      txt.textContent = active ? onAirLabel : T('w.prv_idle');
      camEl.className = 'prv-c' + (cam ? ' on' : ''); camEl.innerHTML = icon('camera') + ' CAM';
      micEl.className = 'prv-c' + (mic ? ' on' : ''); micEl.innerHTML = icon(muted ? 'mic_off' : 'mic') + ' MIC';
      if (lckEl) { lckEl.className = 'prv-c' + (locked ? ' on' : ''); lckEl.innerHTML = icon('lock'); }
      if (btn) { btn.className = 'prv-b' + (muted ? ' muted' : ''); btn.innerHTML = `${icon(muted ? 'mic_off' : 'mic')}<span>${esc(T(muted ? 'w.prv_unmute' : 'w.prv_mute'))}</span>`; }
      return '';
    };
  } },

  HA: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const cols = Math.max(1, Math.min(4, +(cfg.cols || 2)));
    const showSensors = _CFG_ON(cfg, 'showSensors', true);
    const wanted = new Set(String(cfg.entities || '').split(/[\n,]+/).map(x => x.trim()).filter(Boolean));
    let lastSig = '';
    const el = h(`<div class="ha-w" style="grid-template-columns:repeat(${cols},minmax(0,1fr))"></div>`); body.appendChild(el);
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-ha]'); if (!b) return;
      runAction({ id: 'pc.ha_toggle' }, b.dataset.ha);
    });
    return c => {
      const d = c.data('ha') || (_EMB() ? _SAMPLE_HA : null);
      if (!d || !(d.entities || []).length) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.ha_off'))}</div>`; } return ''; }
      const list = d.entities.filter(e => (!wanted.size || wanted.has(e.id)) && (showSensors || e.on != null));
      const sig = JSON.stringify(list); if (sig === lastSig) return ''; lastSig = sig;
      el.innerHTML = list.map(e => {
        const isToggle = e.on != null;
        const valTxt = isToggle ? (e.on ? (e.brightness != null ? `${e.brightness}%` : 'ON') : 'OFF') : `${e.state}${e.unit ? ' ' + e.unit : ''}`;
        return isToggle
          ? `<button type="button" class="ha-t${e.on ? ' on' : ''}" data-ha="${esc(e.id)}"><span class="ha-n">${esc(e.name)}</span><b>${esc(valTxt)}</b></button>`
          : `<div class="ha-t sen"><span class="ha-n">${esc(e.name)}</span><b>${esc(valTxt)}</b></div>`;
      }).join('');
      return '';
    };
  } },

  DEV: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const showRepos = _CFG_ON(cfg, 'showRepos', true);
    const showPorts = _CFG_ON(cfg, 'showPorts', true);
    const showDocker = _CFG_ON(cfg, 'showDocker', true);
    let lastSig = '';
    const el = h('<div class="dev-w rows"></div>'); body.appendChild(el);
    el.addEventListener('click', e => {
      const pu = e.target.closest('button[data-url]'); if (pu && pu.dataset.url) { runAction({ id: 'pc.open_url' }, pu.dataset.url); return; }
      const pp = e.target.closest('button[data-path]'); if (pp && pp.dataset.path) runAction({ id: 'pc.open_path' }, pp.dataset.path);
    });
    return c => {
      const d = c.data('dev') || (_EMB() ? _SAMPLE_DEV : null);
      if (!d) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.dev_off'))}</div>`; } return ''; }
      const sig = JSON.stringify([d, showRepos, showPorts, showDocker]); if (sig === lastSig) return ''; lastSig = sig;
      let html = '';
      if (showRepos) for (const r of d.repos || []) {
        html += `<button type="button" class="dev-r" data-path="${esc(r.path || '')}"><i class="dot ${r.ok ? (r.dirty ? 'warn' : 'ok') : 'err'}"></i><span class="n">${esc(r.name)}</span><span class="dim">${esc(r.branch || '—')}${r.dirty ? ` · *${r.dirty}` : ''}</span></button>`;
      }
      if (showPorts) for (const p of d.ports || []) {
        html += `<button type="button" class="dev-r" data-url="${esc(p.url || '')}"><i class="dot ${p.up ? 'ok' : 'off'}"></i><span class="n">${esc(p.label)}</span><span class="dim">:${p.port}</span></button>`;
      }
      if (showDocker) for (const dk of d.docker || []) {
        html += `<div class="dev-r"><i class="dot ${dk.state === 'running' ? 'ok' : 'off'}"></i><span class="n">${esc(dk.name)}</span><span class="dim">${esc(dk.state)}</span></div>`;
      }
      el.innerHTML = html || `<div class="sub">${esc(T('w.no_data'))}</div>`; return '';
    };
  } },

  NOTES: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const fs = { sm: '11.5px', md: '13px', lg: '15px' }[cfg.fontSize] || '13px';
    const editable = _CFG_ON(cfg, 'editable', true);
    const maxLines = Math.max(2, Math.min(40, +(cfg.maxLines || 12)));
    body.innerHTML = `<div class="nt-w"><div class="nt-tx" style="font-size:${fs};-webkit-line-clamp:${maxLines}"></div>
      <div class="nt-ft"><span class="nt-fn dim"></span>${editable ? `<button type="button" class="nt-ed">${icon('edit')}</button>` : ''}</div></div>`;
    const tx = body.querySelector('.nt-tx'), fn = body.querySelector('.nt-fn'), ed = body.querySelector('.nt-ed');
    let lastText = '';
    if (ed) ed.addEventListener('click', () => {
      openDialog(T('t.NOTES'), `<textarea id="fNoteTxt" rows="8" style="width:100%;resize:vertical">${esc(lastText)}</textarea>`,
        [{ label: T('b.cancel') }, { label: T('b.save'), cls: 'primary', click: () => {
          runAction({ id: 'pc.notes_save' }, form.querySelector('#fNoteTxt').value);
        } }]);
    });
    return c => {
      const d = c.data('notes') || (_EMB() ? _SAMPLE_NOTES : null);
      if (!d) { tx.textContent = T('w.no_data'); fn.textContent = ''; return ''; }
      lastText = d.text || '';
      tx.textContent = lastText || T('w.note_empty');
      fn.textContent = d.file || 'notes.md';
      return '';
    };
  } },

  WORLDCLOCK: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const zonesRaw = String(cfg.zones || _DEF_ZONES);
    const zones = zonesRaw.split(',').map(p => p.trim()).filter(Boolean).map(p => {
      const [lbl, tz] = p.includes('=') ? p.split('=').map(x => x.trim()) : [p.split('/').pop().replace(/_/g, ' '), p];
      return { label: lbl, tz };
    }).slice(0, 6);
    const f24 = _CFG_ON(cfg, 'format24', true);
    const showDate = _CFG_ON(cfg, 'showDate', true);
    const el = h('<div class="wc-w"></div>'); body.appendChild(el);
    return c => {
      const now = new Date(c.now || Date.now());
      el.innerHTML = zones.map(z => {
        let tm = '—', dt = '';
        try {
          tm = new Intl.DateTimeFormat(c.locale || 'en', { timeZone: z.tz, hour: '2-digit', minute: '2-digit', hour12: !f24 }).format(now);
          if (showDate) dt = new Intl.DateTimeFormat(c.locale || 'en', { timeZone: z.tz, weekday: 'short', day: 'numeric', month: 'short' }).format(now);
        } catch { tm = 'TZ?'; }
        return `<div class="wc-c"><span class="wc-l">${esc(z.label)}</span><b>${esc(tm)}</b>${dt ? `<small>${esc(dt)}</small>` : ''}</div>`;
      }).join('');
      return '';
    };
  } },

  FEED: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const maxItems = Math.max(1, Math.min(20, +(cfg.maxItems || 6)));
    const rotateSec = Math.max(0, Math.min(120, +(cfg.rotateSec || 0)));
    const srcFlt = String(cfg.sourceFilter || '').trim().toLowerCase();
    let lastSig = '', rotIdx = 0, lastRot = 0;
    const el = h('<div class="fd-w rows"></div>'); body.appendChild(el);
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-link]'); if (b && b.dataset.link) runAction({ id: 'pc.open_url' }, b.dataset.link);
    });
    return c => {
      const d = c.data('feed') || (_EMB() ? _SAMPLE_FEED : null);
      if (!d || !(d.items || []).length) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.fd_off'))}</div>`; } return ''; }
      const list = d.items.filter(it => !srcFlt || (it.source || '').toLowerCase().includes(srcFlt)).slice(0, maxItems);
      if (!list.length) { el.innerHTML = `<div class="sub">${esc(T('w.no_data'))}</div>`; return ''; }
      if (rotateSec > 0) {
        const now = c.now || Date.now();
        if (now - lastRot >= rotateSec * 1000) { lastRot = now; rotIdx = (rotIdx + 1) % list.length; }
        const it = list[rotIdx % list.length];
        const sig = 'rot|' + rotIdx + '|' + it.title; if (sig === lastSig) return ''; lastSig = sig;
        el.innerHTML = `<button type="button" class="fd-r big" data-link="${esc(it.link || '')}"><b>${esc(it.title)}</b><small>${esc(it.source || '')}${it.date ? ' · ' + esc(it.date) : ''}</small></button>`;
        return '';
      }
      const sig = JSON.stringify(list); if (sig === lastSig) return ''; lastSig = sig;
      el.innerHTML = list.map(it => `<button type="button" class="fd-r" data-link="${esc(it.link || '')}"><span class="n">${esc(it.title)}</span><small>${esc(it.source || '')}</small></button>`).join('');
      return '';
    };
  } },

  TICKER: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const syms = new Set(String(cfg.symbols || '').split(/[\n,]+/).map(x => x.trim().toUpperCase()).filter(Boolean));
    const compact = _CFG_ON(cfg, 'compact', false);
    const showChange = _CFG_ON(cfg, 'showChange', true);
    let lastSig = '';
    const el = h(`<div class="tk-w${compact ? ' cmp' : ''}"></div>`); body.appendChild(el);
    return c => {
      const d = c.data('ticker') || (_EMB() ? _SAMPLE_TICKER : null);
      if (!d || !(d.items || []).length) { if (lastSig !== 'none') { lastSig = 'none'; el.innerHTML = `<div class="sub">${esc(T('w.tk_off'))}</div>`; } return ''; }
      const list = d.items.filter(it => !syms.size || syms.has(String(it.symbol || '').toUpperCase()));
      const sig = JSON.stringify(list); if (sig === lastSig) return ''; lastSig = sig;
      el.innerHTML = list.map(it => {
        const p = it.price >= 1000 ? it.price.toLocaleString(c.locale || 'en', { maximumFractionDigits: 0 })
          : it.price >= 10 ? it.price.toFixed(2) : it.price.toFixed(4);
        const ch = it.change;
        const chCls = ch == null ? '' : ch >= 0 ? ' up' : ' dn';
        return `<div class="tk-r"><span class="tk-s">${esc(it.label || it.symbol)}</span><b>${esc(p)}</b>${showChange && ch != null ? `<small class="${chCls}">${ch >= 0 ? '+' : ''}${ch.toFixed(2)}%</small>` : ''}</div>`;
      }).join('');
      return '';
    };
  } },

  POWER: { needs: null, build(w, body) {
    const cfg = w.cfg || {};
    const cols = Math.max(1, Math.min(4, +(cfg.cols || 2)));
    const confirmAll = _CFG_ON(cfg, 'confirmAll', false);
    const keys = String(cfg.buttons || 'lock,monitor,sleep,restart').split(',').map(x => x.trim()).filter(k => _PWR_MAP[k]);
    const el = h(`<div class="pw-w" style="grid-template-columns:repeat(${cols},minmax(0,1fr))"></div>`);
    el.innerHTML = keys.map(k => {
      const [id, ico, lbl] = _PWR_MAP[k];
      return `<button type="button" class="pw-b" data-pw="${k}" data-id="${id}">${icon(ico)}<span>${esc(lbl)}</span></button>`;
    }).join('');
    el.addEventListener('click', e => {
      const b = e.target.closest('button[data-id]'); if (!b) return;
      const k = b.dataset.pw, id = b.dataset.id;
      const needConfirm = confirmAll || ['sleep', 'signout', 'restart', 'shutdown'].includes(k);
      runAction({ id, name: _PWR_MAP[k][2], confirm: needConfirm });
    });
    body.appendChild(el);
    return () => '';
  } },
});

/* the types offered in the editor, by group (DECK stays only for the PC profile bar: a mode uses buttons) */
const TYPE_GROUPS = [
  ['g.sensors', ['VALUE', 'GAUGE', 'BAR', 'CHART', 'HARDWARE', 'NETWORK', 'STORAGE', 'PROCESSES', 'FPS', 'BATTERIES']],
  ['g.control', ['BUTTON', 'SLIDER', 'MEDIA', 'NOWPLAYING', 'MIXER', 'OBS', 'HA', 'POWER']],
  ['g.info', ['CLOCK', 'WORLDCLOCK', 'MONTH', 'WEATHER', 'CALENDAR', 'FOOTBALL', 'AI', 'STATUS', 'FEED', 'TICKER']],
  ['g.tools', ['POMODORO', 'TIMER', 'CHECKLIST', 'REMINDER', 'NOTES', 'IMAGE', 'EMPTY']],
  ['g.pc', ['SWITCHER', 'RECENT', 'CLIPBOARD', 'QUEUE', 'PRIVACY', 'DEV']],
];
TYPE_ORDER.splice(0, TYPE_ORDER.length, ...TYPE_GROUPS.flatMap(g => g[1]));

const TYPE_ICON = { PROCESSES: 'apps', BUTTON: 'bolt', SLIDER: 'tune', MEDIA: 'music', NOWPLAYING: 'headset', CLOCK: 'schedule',
  HARDWARE: 'cpu', NETWORK: 'wifi', STORAGE: 'save', STATUS: 'sensors', EMPTY: 'note', WEATHER: 'cloud', CALENDAR: 'calendar',
  AI: 'code', POMODORO: 'timer', CHECKLIST: 'bookmark', REMINDER: 'bell', IMAGE: 'image', DECK: 'apps',
  MONTH: 'calendar', TIMER: 'hourglass', QUEUE: 'queue', CLIPBOARD: 'clipboard', RECENT: 'history', SWITCHER: 'layers', FOOTBALL: 'ball',
  MIXER: 'volume_up', FPS: 'game', OBS: 'videocam', BATTERIES: 'bolt', PRIVACY: 'shield', HA: 'home',
  DEV: 'terminal', NOTES: 'note', WORLDCLOCK: 'schedule', FEED: 'web', TICKER: 'chart', POWER: 'power' };
const CAT_ICON = { CPU: 'cpu', GPU: 'gpu', RAM: 'memory', Network: 'web', Disk: 'save', Board: 'cpu', System: 'bolt',
  Weather: 'cloud', AI: 'code', Home: 'home', Custom: 'tune' };
/** the icon in a widget's header: from its first sensor (temperature, CPU, GPU...), its action, or its type */
function widgetIcon(w) {
  const s = (w.sensors || []).length && typeof S !== 'undefined' ? S.catalog.get(w.sensors[0]) : null;
  if (s) return s.unit === '°C' ? 'temp' : s.unit === 'FPS' ? 'game' : CAT_ICON[s.cat] || 'sensors';
  const a = (w.actions || []).length && typeof S !== 'undefined' ? S.actions.get(w.actions[0]) : null;
  if (a && w.type === 'BUTTON' && !a.image) return a.icon || 'bolt';
  if (w.type === 'SLIDER' && a && /volume/.test(a.id)) return 'volume_up';
  return TYPE_ICON[w.type] || 'bolt';
}

/* modes saved by older versions may have Stream Deck widgets: each of their actions becomes a button */
function migrateModes(modes) {
  if (!Array.isArray(modes)) return modes;
  for (const m of modes) {
    if (!Array.isArray(m.widgets) || !m.widgets.some(w => w.type === 'DECK' || w.type === 'STACK')) continue;
    // (a deck: a button per action; a stack, no longer a widget: its widgets, each one on its own)
    m.widgets = m.widgets.flatMap(w => w.type === 'DECK'
      ? (w.actions || []).map((id, i) => W('BUTTON', { actions: [id], color: w.color || 0, cols: 1, rows: 1 }))
      : w.type === 'STACK' ? (w.children || []).filter(k => k && k.type && k.type !== 'STACK' && k.type !== 'DECK').map(k => W(k.type, Object.assign({}, k, { id: uid(), pos: undefined })))
      : [w]);
  }
  return modes;
}

/* ---------------------------------------------------------------- reminders (the REMINDER widget) */
/** a reminder's moment (ms), or null: rem.at is a local date and time, "2026-12-05T14:00" */
function remAt(r) { const t = r && r.at ? new Date(r.at).getTime() : NaN; return Number.isFinite(t) ? t : null; }
/** 'soon' from the advance notice until it is due, 'due' for the hour after it, 'past' then, else '' */
function remState(r, now) {
  const at = remAt(r); if (!at) return '';
  if (now >= at) return now - at < 3600e3 ? 'due' : 'past';
  return r.before && now >= at - r.before * 60e3 ? 'soon' : '';
}
function remDate(at, locale) {
  try { return new Date(at).toLocaleString(locale, { weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' }); }
  catch { return new Date(at).toLocaleString(); }
}
/** "in 3 d 4 h", "in 25 min", "now", "2 h ago" */
function remLeft(ms) {
  const a = Math.abs(ms), m = Math.round(a / 60e3);
  if (m < 1) return T('w.rem_now');
  const d = Math.floor(m / 1440), hh = Math.floor((m % 1440) / 60), mm = m % 60;
  const t = d ? `${d} ${T('w.rem_d')}${hh ? ` ${hh} h` : ''}` : hh ? `${hh} h${mm && hh < 10 ? ` ${mm} min` : ''}` : `${mm} min`;
  return T(ms >= 0 ? 'w.rem_in' : 'w.rem_ago', { t });
}
/** an older reminder widget (one reminder, w.rem): its reminder in the list */
function remMigrate(w) {
  if (!Array.isArray(w.rems)) w.rems = [];
  if (w.rem && w.rem.at && !w.rems.some(r => r.at === w.rem.at && r.text === w.rem.text)) w.rems.push(Object.assign({ id: uid() }, w.rem));
  delete w.rem;
}
/** the window to add a reminder (r null) or to change or delete one */
function remEdit(w, r, ctx, done) {
  const cur = r || (() => { const d = new Date(Date.now() + 864e5); d.setHours(9, 0, 0, 0); return { at: localIso(d), text: '', before: 1440 }; })();
  const f = openDialog(T(r ? 'w.rem_edit' : 'w.rem_new'), `
    <label class="f"><span>${T('e.rem_at')}</span><input type="datetime-local" id="fRemAt" value="${esc(cur.at || '')}"></label>
    <label class="f"><span>${T('e.rem_text')}</span><input type="text" id="fRemText" maxlength="200" value="${esc(cur.text || '')}" placeholder="${esc(T('w.rem_sample'))}"></label>
    <label class="f"><span>${T('e.rem_before')}</span><select id="fRemBefore">${REM_BEFORE.map(m => `<option value="${m}" ${(cur.before || 0) === m ? 'selected' : ''}>${esc(remBeforeLabel(m))}</option>`).join('')}</select></label>
    <div class="sub">${T('e.rem_hint')}</div>`,
    [{ label: T('b.cancel') },
     ...(r ? [{ label: T('b.delete'), cls: 'danger', click: () => { w.rems = w.rems.filter(x => x !== r); ctx.save(); done(); } }] : []),
     { label: T('b.save'), cls: 'primary', click: () => {
        const at = form.querySelector('#fRemAt').value;
        if (!at) { toast(T('w.rem_need_date'), true); return false; }
        const v = { at, text: form.querySelector('#fRemText').value.trim(), before: +form.querySelector('#fRemBefore').value || 0 };
        if (r) Object.assign(r, v); else w.rems.push(Object.assign({ id: uid() }, v));
        ctx.save(); done();
        if ('Notification' in window && Notification.permission === 'default') Notification.requestPermission().catch(() => {});
      } }]);
  return f;
}
/** the fired notices, remembered on this device (two months) */
function remFired(fn) {
  let fired = {}; try { fired = JSON.parse(localStorage.getItem('pcdash.rem') || '{}'); } catch { /* none */ }
  const changed = fn(fired);
  if (changed) {
    const now = Date.now();
    for (const k of Object.keys(fired)) if (now - fired[k] > 60 * 864e5) delete fired[k];
    try { localStorage.setItem('pcdash.rem', JSON.stringify(fired)); } catch { /* private window */ }
  }
}
/** a notice before (as chosen) and one when it is due: once each, for every reminder of every mode */
function remindersTick(modes, now, notify) {
  remFired(fired => {
    let changed = false;
    for (const m of modes || []) for (const w of m.widgets || []) {
      if (w.type !== 'REMINDER') continue;
      const list = (w.rems || []).concat(w.rem && w.rem.at ? [w.rem] : []);
      for (const r of list) {
        const at = remAt(r); if (!at) continue;
        const key = `${w.id}|${r.id || ''}|${r.at}`, title = w.title || T('t.REMINDER');
        const info = due => ({ text: r.text || '', date: remDate(at), left: remLeft(at - now), due });
        if (now >= at && now - at < 6 * 3600e3 && !fired[key + '|due']) { fired[key + '|due'] = now; changed = true; notify(title, (r.text || '').trim() || remDate(at), info(true)); }
        else if (r.before && now < at && now >= at - r.before * 60e3 && !fired[key + '|pre']) {
          fired[key + '|pre'] = now; changed = true; notify(title, `${remLeft(at - now)} · ${r.text || remDate(at)}`, info(false));
        }
      }
    }
    return changed;
  });
}
/** the calendar's events: a notice the minutes before each one that the PC sets (Settings › Data), once each */
function calendarTick(cal, now, notify) {
  if (!cal || !cal.notice || !Array.isArray(cal.events)) return;
  remFired(fired => {
    let changed = false;
    for (const ev of cal.events) {
      if (ev.allDay) continue;
      const at = new Date(ev.start).getTime(); if (!Number.isFinite(at)) continue;
      const key = `cal|${ev.title}|${ev.start}`;
      if (now < at && now >= at - cal.notice * 60e3 && !fired[key]) {
        fired[key] = now; changed = true;
        notify(ev.title || T('t.CALENDAR'), `${remLeft(at - now)}${ev.location ? ' · ' + ev.location : ''}`,
               { text: ev.location || '', date: remDate(at), left: remLeft(at - now), due: false, cal: true });
      }
    }
    return changed;
  });
}
/* the pictures of the IMAGE widget: from the PC (/media/<id>), or in the PC's editor, handed to the page */
function mediaUrl(id) { return (typeof window !== 'undefined' && window.MEDIA && window.MEDIA[id]) || 'media/' + encodeURIComponent(id); }

/* layout templates for a new mode */
function modeTemplates(catalog) {
  const base = defaultModes(catalog);
  const fresh = list => list.map(w => Object.assign(JSON.parse(JSON.stringify(w)), { id: uid() }));
  const f = finder(catalog);
  return [
    { key: 'empty', widgets: () => [] },
    { key: 'general', widgets: () => fresh(base[0] ? base[0].widgets : []) },
    { key: 'gaming', widgets: () => fresh(base[1] ? base[1].widgets : []) },
    { key: 'control', widgets: () => fresh(base[2] ? base[2].widgets : []) },
    { key: 'media', widgets: () => [W('NOWPLAYING', { cols: 2, rows: 2, color: 4 }), W('SLIDER', { actions: ['volume.set'], title: 'Volume', cols: 2, color: 1 }), W('CLOCK', { cols: 2, color: 0 })] },
    { key: 'desk', widgets: () => [W('CLOCK', { cols: 2, color: 4 }), W('WEATHER', { cols: 2, rows: 2, color: 5 }), W('CALENDAR', { cols: 2, rows: 2, color: 1 }),
      W('POMODORO', { cols: 2, color: 3 }), W('CHECKLIST', { cols: 2, rows: 2, color: 2 }), W('NOWPLAYING', { cols: 2, color: 4 })] },
    { key: 'ai', widgets: () => [W('AI', { cols: 2, rows: 3, color: 6 }), W('CLOCK', { cols: 2, color: 4 }),
      f.cpuLoad && W('CHART', { sensors: [f.cpuLoad, f.ram].filter(Boolean), cols: 2, rows: 2, color: 0, title: T('d.load') }), W('POMODORO', { cols: 2, color: 3 })].filter(Boolean) },
  ];
}
