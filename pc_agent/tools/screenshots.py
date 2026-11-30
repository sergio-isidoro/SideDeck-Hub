"""Takes the README screenshots (docs/screenshots) in demo mode: simulated sensors, sample data,
an isolated settings folder, nothing of this PC's real configuration.

    .venv\\Scripts\\python pc_agent\\tools\\screenshots.py

Needs Microsoft Edge (for the web dashboard captures) and websocket-client.
"""
import base64
import getpass
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import urllib.request

import psutil
import websocket

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
AGENT = os.path.join(ROOT, "pc_agent")
OUT = os.path.join(ROOT, "docs", "screenshots")
PY = os.path.join(ROOT, ".venv", "Scripts", "pythonw.exe")
EDGE = r"C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe"
# a fresh Edge profile signs in to the Windows user's Microsoft account by itself and starts syncing:
# InPrivate (and sync and implicit sign-in off) keeps these throwaway browsers out of any account
EDGE_ARGS = ["--inprivate", "--no-first-run", "--no-default-browser-check", "--disable-sync",
             "--disable-features=msImplicitSignin,msEdgeImplicitSignIn,EdgeIdentityImplicitSignIn"]
INST, DBG, WEB, EDBG = "_shots", 9345, 47850, 9371
# this PC's name and the Windows user never show: on every page (and in the editor's frames) they become "My PC" and "user"
MASKS = [(re.escape(socket.gethostname()), "My PC"), (r"\b" + re.escape(getpass.getuser()) + r"\b", "user")]
MASK = """(() => { const rs = %s.map(([p, s]) => [new RegExp(p, 'gi'), s]);
  const sub = v => rs.reduce((a, [r, s]) => a.replace(r, s), v);
  const fix = n => {
    if (n.nodeType === 3) { const v = sub(n.data); if (v !== n.data) n.data = v; return; }
    if (n.nodeType !== 1) return;
    if (n.tagName === 'INPUT' || n.tagName === 'TEXTAREA') { const v = sub(n.value); if (v !== n.value) n.value = v; }
    if (n.title) n.title = sub(n.title);
    if (n.tagName === 'IFRAME') { try { n.contentDocument && fix(n.contentDocument.body); } catch (e) {} }
    n.childNodes.forEach(fix); };
  fix(document.body); document.title = sub(document.title); })()""" % json.dumps(MASKS)
MODES =[{"id": "m-geral", "name": "General"}, {"id": "m-gaming", "name": "Gaming"}, {"id": "m-stream", "name": "Streaming"}]


class Cdp:
    def __init__(self, port):
        for _ in range(60):
            try:
                page = next(t for t in json.load(urllib.request.urlopen(f"http://127.0.0.1:{port}/json")) if t["type"] == "page")
                break
            except Exception:  # noqa: BLE001
                time.sleep(1)
        self.ws = websocket.create_connection(page["webSocketDebuggerUrl"], suppress_origin=True)
        self.n = 0
        self.before = ""                                  # script run right before each capture

    def call(self, method, params=None):
        self.n += 1
        self.ws.send(json.dumps({"id": self.n, "method": method, "params": params or {}}))
        while True:
            r = json.loads(self.ws.recv())
            if r.get("id") == self.n:
                return r.get("result", {})

    def js(self, expr):
        r = self.call("Runtime.evaluate", {"expression": expr, "awaitPromise": True, "returnByValue": True})
        if "exceptionDetails" in r:
            raise RuntimeError(r["exceptionDetails"].get("exception", {}).get("description") or r["exceptionDetails"])
        return r.get("result", {}).get("value")

    def wait(self, expr, timeout=30):
        end = time.time() + timeout
        while time.time() < end:
            try:
                if self.js(expr):
                    return True
            except RuntimeError:
                pass
            time.sleep(0.5)
        raise TimeoutError(expr)

    def shot(self, name, wait=1.0):
        time.sleep(wait)
        if self.before:
            self.js(self.before); time.sleep(0.4)
        self.js(MASK)
        data = base64.b64decode(self.call("Page.captureScreenshot", {"format": "png"})["data"])
        # (written beside, then put in place; again a moment later if another program holds the picture)
        dest = os.path.join(OUT, name)
        for i in range(10):
            try:
                with open(dest + ".tmp", "wb") as f:
                    f.write(data)
                os.replace(dest + ".tmp", dest)
                break
            except OSError:
                if i == 9:
                    raise
                time.sleep(0.5)
        print("saved", name)


def fake_phone():
    """A phone that reports three modes, over the web transport."""
    ws = websocket.create_connection(f"ws://127.0.0.1:{WEB}/ws", suppress_origin=True)
    send = lambda m: ws.send(json.dumps(m))

    def reader():
        while True:
            try:
                m = json.loads(ws.recv())
            except Exception:  # noqa: BLE001
                return
            if m.get("type") == "set_mode":
                send({"type": "modes", "list": MODES, "active": m["id"]})
            elif m.get("type") == "auth" and m.get("state") == "approved":
                send({"type": "subscribe", "ids": ["cpu.load", "ram.load", "gpu0.load"], "interval": 500})
                send({"type": "modes", "list": MODES, "active": "m-geral"})
    threading.Thread(target=reader, daemon=True).start()
    send({"type": "hello", "proto": 2, "device": "Pixel 8", "device_id": "demo-phone", "app": "1.0.0",
          "features": ["compact", "actions", "auth", "token", "profiles", "modes", "info", "notify", "ask"]})
    threading.Thread(target=lambda: [send({"type": "ping", "c": int(time.time() * 1000)}) or time.sleep(2)
                                     for _ in iter(int, 1)], daemon=True).start()
    return ws


def main():
    os.makedirs(OUT, exist_ok=True)
    iso = tempfile.mkdtemp(prefix="pcdash-shots-")
    os.makedirs(os.path.join(iso, "SideDeckHub"))
    with open(os.path.join(iso, "SideDeckHub", "config.json"), "w") as f:
        json.dump({"bt_enabled": False, "web_enabled": True, "web_port": WEB, "web_host": "127.0.0.1",
                   "api_port": WEB + 1, "run_as_admin": False, "autostart": False, "language": "en",
                   "update_check": False, "require_approval": True}, f)
    env = dict(os.environ, APPDATA=iso, PCDASH_INSTANCE=INST, PCDASH_DEBUG_PORT=str(DBG), PCDASH_NO_SUPERVISOR="1",
               PCDASH_DEMO="1")
    subprocess.Popen([PY, os.path.join(AGENT, "run_agent.pyw"), "--no-elevate"], env=env)
    prof = tempfile.mkdtemp(prefix="pcdash-edge-")
    try:
        pc = Cdp(DBG)
        pc.wait("typeof S !== 'undefined' && !!S.ready", 60)
        pc.call("Emulation.setDeviceMetricsOverride", {"width": 1280, "height": 1000, "deviceScaleFactor": 1, "mobile": False})
        phone = fake_phone()
        time.sleep(1.5)
        pc.js("api('state').then(s => Promise.all(s.pending.map(p => api('approve', p.id, true))))")
        # sample macros, profiles, rules and alerts
        pc.js("""api('save_macro', {name:'Open Notepad', group:'Apps', icon:'edit', mode:'direct', target:'C:\\\\Windows\\\\notepad.exe'})""")
        pc.js("""api('save_macro', {name:'Game scene', group:'Streaming', icon:'videocam', mode:'steps',
              script:'obs scene Game\\nwait 300\\naction media.play_pause\\nnotify Live | Game scene on'})""")
        pc.js("""api('save_macro', {name:'Desk lamp', group:'Home', icon:'lightbulb', mode:'steps', script:'ha light.toggle light.desk'})""")
        acts = pc.js("api('actions').then(a => a.actions.map(x => x.id))") or []
        pick = [a for a in acts if a.startswith("m_")][:2] + [a for a in acts if a.startswith("media.")][:2]
        pc.js(f"api('save_profile', {{name:'Chrome', apps:['chrome.exe'], actions:{json.dumps(pick)}, foreground:true}})")
        pc.js(f"api('save_profile', {{name:'OBS', apps:['obs64.exe'], actions:{json.dumps(pick[:2])}, foreground:false}})")
        pc.js("api('save_rule', {app:'cod.exe', device_id:'demo-phone', mode:'m-gaming', mode_name:'Gaming', enabled:true})")
        pc.js("api('save_rule', {app:'obs64.exe', devices:[], mode:'m-stream', mode_name:'Streaming', enabled:true, foreground:false})")
        pc.js(f"""api('save_alerts', [{{name:'GPU too hot', sensor:'gpu0.temp', op:'>', value:85, for_s:10, level:'crit', notify:true, macro:'', enabled:true}},
              {{name:'Battery low', sensor:'bat.level', op:'<', value:20, for_s:0, level:'warn', notify:true, macro:'', enabled:true}}])""")
        token = pc.js("api('api_info').then(a => a.token)")      # before the demo token below replaces it
        # the web card as it looks open to the network (this capture's server only listens on this PC)
        pc.js("""(() => { const fake = {state:'listening', enabled:true, lan:true, https:false, fingerprint:'',
            urls:['http://sidedeck.local/','http://192.168.1.74:47801/'], detail:''};
          const _api = api; api = async (fn, ...a) => { const r = await _api(fn, ...a);
            if (fn === 'state' && r) r.web = Object.assign({}, r.web, fake);
            if (fn === 'web_firewall') return {state:'allowed', public:false, rule:true, admin:true};
            if (fn === 'settings' && r) Object.assign(r.values, {web_port:47801, web_host:'0.0.0.0', weather_place:'Lisbon', football_league:'por.1', football_team:'', football_source:'auto',
              calendar_urls:['https://calendar.google.com/calendar/ical/…/basic.ics']});
            if (fn === 'api_info' && r) r.token = 'Xq7…demo-token…3Lk';
            if (fn === 'about' && r) r.data_dir = 'C:\\\\Users\\\\user\\\\AppData\\\\Roaming\\\\SideDeckHub';
            return r; };
          webKey = ''; FW = null; })()""")
        time.sleep(4)
        pc.js("skipInstall(); go('overview')"); pc.shot("pc-overview.png", 3)
        pc.js("go('devices')"); pc.shot("pc-devices.png", 1)
        pc.js("go('modes')"); pc.shot("pc-modes.png")
        pc.js("go('actions')"); pc.shot("pc-actions.png")
        pc.js("editMacro(ACT.actions.find(a => a.name==='Game scene').id)"); pc.shot("pc-macro-editor.png", 1)
        pc.js("hide('macroModal')")
        pc.js("editProfile(PROF.profiles[0].id)"); pc.shot("pc-profile-editor.png", 1)
        pc.js("hide('profModal')")
        pc.js("go('sensors'); $('senQ').value='GPU'; renderSensors()"); pc.shot("pc-sensors.png", 2)
        pc.js("go('settings'); setTab('general')"); time.sleep(2.5)
        pc.shot("pc-settings.png", 0.5)
        pc.js("setTab('conn'); document.querySelector('[data-k=web_enabled]').closest('.card').scrollIntoView({block:'start'})")
        pc.shot("pc-settings-web.png", 1.5)
        pc.js("setTab('data'); $('main').scrollTop = 0")
        pc.shot("pc-settings-integrations.png", 1.5)
        pc.js("setTab('general')")
        # the alerts are on the Modes/Profiles/Alerts page, under the profiles
        pc.js("go('modes'); setTimeout(() => $('alertList').closest('.card').previousElementSibling.scrollIntoView({block:'start'}), 900)")
        pc.shot("pc-alerts.png", 2)
        pc.js("go('settings')")
        pc.js("pairStart()"); pc.shot("pc-pair.png", 1.5)
        pc.js("pairStop()")
        pc.js("go('about'); $('main').scrollTop = 0"); pc.shot("pc-about.png", 2.5)

        # ---------- web dashboard in a headless Edge
        subprocess.Popen([EDGE, "--headless=new", *EDGE_ARGS, f"--remote-debugging-port={EDBG}", f"--user-data-dir={prof}",
                          "--no-first-run", "--lang=en-US", "--hide-scrollbars", "about:blank"])
        wb = Cdp(EDBG)
        wb.before = "typeof showBar === 'function' && S.auth === 'approved' && showBar()"   # the top bar hides after 5 s

        def device(w, h):
            wb.call("Emulation.setDeviceMetricsOverride", {"width": w, "height": h, "deviceScaleFactor": 2, "mobile": True})
            wb.call("Emulation.setTouchEmulationEnabled", {"enabled": True, "maxTouchPoints": 5})
        device(1180, 820)          # (most pictures in landscape: a tablet, or a phone turned sideways)
        wb.call("Emulation.setUserAgentOverride", {"userAgent": "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                                                                "(KHTML, like Gecko) Chrome/140.0 Mobile Safari/537.36"})
        wb.call("Page.enable")
        wb.call("Page.navigate", {"url": f"http://127.0.0.1:{WEB}/"})
        time.sleep(3)
        wb.shot("web-approval.png", 0.5)
        pc.js("api('state').then(s => Promise.all(s.pending.map(p => api('approve', p.id, true))))")
        wb.wait("typeof S !== 'undefined' && S.auth === 'approved' && S.catalog.size > 0")
        time.sleep(4)
        tpl = lambda key, name: wb.js(f"""(() => {{ const t = modeTemplates(S.catalog).find(x => x.key === '{key}');
            const m = {{ id: uid(), name: '{name}', widgets: t.widgets() }}; S.modes.push(m); saveModes(); renderModes(); return m.id; }})()""")
        desk, ai = tpl("desk", "Desk"), tpl("ai", "AI")
        wb.js(f"""(() => {{ const m = S.modes.find(x => x.id === '{desk}'); const c = m.widgets.find(w => w.type === 'CHECKLIST');
            c.items = [{{id:'1', text:'Review the pull request', done:true}}, {{id:'2', text:'Test Wi-Fi pairing', done:false}}, {{id:'3', text:'Update the screenshots', done:false}}];
            saveModes(); }})()""")
        time.sleep(25)                                   # history and live data for the charts
        # a phone upright (the one portrait picture of the web dashboard), then sideways
        device(390, 844); wb.js("window.dispatchEvent(new Event('resize'))"); time.sleep(1.5)
        wb.shot("web-phone.png", 0)
        device(844, 390); wb.js("window.dispatchEvent(new Event('resize'))"); time.sleep(1.5)
        bar = wb.before
        wb.before = "document.documentElement.classList.add('barhide'); scrollTo(0, 0)"   # sideways: the whole widgets
        wb.js("document.querySelectorAll('#modes button')[2].click()"); wb.shot("web-phone-control.png", 1.5)
        wb.js(f"S.active = '{desk}'; renderModes(); render()"); wb.shot("web-phone-desk.png", 2)
        wb.before = bar; wb.js("document.documentElement.classList.remove('barhide')")
        device(1180, 820); wb.js("window.dispatchEvent(new Event('resize'))"); time.sleep(1.5)
        wb.js("S.active = S.modes[0].id; renderModes(); render()")
        wb.js("document.getElementById('btnSettings').click()"); wb.shot("web-settings.png", 1.5)
        wb.js("dlg.close()")
        wb.js("setEditing(true)"); wb.shot("web-edit.png", 1)
        wb.js("widgetDialog(null)"); wb.shot("web-gallery.png", 2)
        wb.js("document.querySelector('#fGal .tg[data-k=CHART]').click()")
        wb.js("document.querySelector('#fCols').value='2'; document.querySelector('#fRows').value='2'; document.querySelector('#fRows').dispatchEvent(new Event('change', {bubbles:true}))")
        wb.shot("web-widget-preview.png", 2)
        wb.js("dlg.close(); setEditing(false)")
        # the PC's dashboard editor, on this phone's screen
        # a wider window, so the editor's frames and the widget gallery have room
        pc.call("Emulation.setDeviceMetricsOverride", {"width": 1600, "height": 1000, "deviceScaleFactor": 1, "mobile": False})
        pc.js("go('editor')"); time.sleep(3)
        pc.js("ED && (edSetView('both'), ED.sel = 1, edRender())"); pc.shot("pc-editor.png", 3.5)
        pc.js("document.querySelector('.ed-galw').scrollIntoView({block: 'start'})"); pc.shot("pc-editor-gallery.png", 2.5)
        pc.js("$('main').scrollTop = 0")
        # a Claude Code permission prompt, through the local API
        tok = token
        threading.Thread(target=lambda: urllib.request.urlopen(urllib.request.Request(
            f"http://127.0.0.1:{WEB + 1}/api/claude/permission",
            data=json.dumps({"tool_name": "Bash", "tool_input": {"command": "npm run build", "description": "Build the web app"},
                             "cwd": "C:/work/sidedeck-hub"}).encode(), headers={"Authorization": "Bearer " + tok}), timeout=90),
                         daemon=True).start()
        wb.shot("web-ask.png", 2.5)
        wb.js("if (openAsk) { send({type:'answer', id: openAsk.id, option:'allow'}); openAsk = null; dlg.close(); }")
        device(1180, 820)
        wb.js("window.dispatchEvent(new Event('resize'))")
        wb.before = "document.documentElement.classList.add('barhide')"   # the whole widgets, as after 5 s
        wb.js("S.active = S.modes[0].id; renderModes(); render()"); wb.shot("web-tablet.png", 3)
        wb.js(f"S.active = '{ai}'; renderModes(); render()"); wb.shot("web-tablet-ai.png", 2.5)
        wb.js(f"S.active = '{desk}'; renderModes(); render()"); wb.shot("web-tablet-desk.png", 2.5)
        # the newer widgets: football, the month, a timer, windows and desktops, the PC's recent items and clipboard
        tools = wb.js("""(() => { const m = { id: uid(), name: 'This PC', widgets: [
            W('FOOTBALL', { cols: 3, rows: 3, color: 6, fb: { tabs: ['game', 'today', 'table', 'next'], tab: 'game' } }),
            W('MONTH', { cols: 2, rows: 2, color: 5 }), W('TIMER', { cols: 2, rows: 1, color: 3, tmr: { mode: 'down', min: 25 } }),
            W('SWITCHER', { cols: 2, rows: 1, color: 2 }), W('RECENT', { cols: 3, rows: 2, color: 0, rec: { show: 'all' } }),
            W('CLIPBOARD', { cols: 2, rows: 2, color: 4 })] }; S.modes.push(m); saveModes(); renderModes(); return m.id; })()""")
        wb.js("try { localStorage.removeItem('pcdash.fbtab'); } catch (e) {}")
        device(1180, 1180); wb.js("window.dispatchEvent(new Event('resize'))")      # (taller: the whole mode in sight)
        wb.js(f"S.active = '{tools}'; renderModes(); render()"); wb.shot("web-tablet-pc.png", 3)
        phone.close()
    finally:
        for p in psutil.process_iter(["name", "cmdline"]):
            try:
                if p.environ().get("PCDASH_INSTANCE") == INST or (
                        p.info["name"] == "msedge.exe" and any(prof in c for c in (p.info["cmdline"] or []))):
                    p.kill()
            except psutil.Error:
                pass
        time.sleep(1)
        shutil.rmtree(iso, ignore_errors=True)
        shutil.rmtree(prof, ignore_errors=True)


if __name__ == "__main__":
    sys.exit(main())
