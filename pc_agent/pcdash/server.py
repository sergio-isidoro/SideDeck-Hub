"""Transports (Bluetooth RFCOMM + SDP, Bluetooth incoming COM port, the web dashboard over Wi-Fi)
and the per-phone protocol session. See PROTOCOL.md."""
import ctypes
import itertools
import json
import logging
import platform
import re
import socket
import threading
import time

from .bt_sdp import SdpRecord, radio_state
from .collector import clamp_interval
from .config import APP_VERSION, MIN_APP_VERSION, PROTOCOL_VERSION, SERVICE_UUID, display_host
from .i18n import phone_language, t
from . import web

log = logging.getLogger(__name__)

_ids = itertools.count(1)
FEATURES = ["compact", "delta", "actions", "auth", "token", "profiles", "modes", "info", "notify", "ask", "history",
            "layouts", "dash", "view"]
SOL_RFCOMM, SO_BTH_ENCRYPT = 0x03, 0x00000002
SLEEP_GAP_S = 20   # a 2 s timer that took longer than this means the PC was asleep
BT_REFRESH_S = 120  # no phone on Bluetooth: open the service again this often (a dead radio stack gives no sign)


def _is_admin():
    try:
        return bool(ctypes.windll.shell32.IsUserAnAdmin())
    except OSError:
        return False


def _ver_tuple(v):
    nums = [int(x) for x in re.findall(r"\d+", str(v or ""))[:4]]
    if not nums:
        return (0, 0, 0)
    while len(nums) < 3:
        nums.append(0)
    return tuple(nums)


def _check_compat(app_version, min_pc_version, pc_version=APP_VERSION, min_app_version=MIN_APP_VERSION):
    """Returns 'update_app', 'update_pc', or '' based on exchanged min versions."""
    app_v = str(app_version or "").strip()
    min_pc = str(min_pc_version or "").strip()
    if app_v and min_app_version and _ver_tuple(app_v) < _ver_tuple(min_app_version):
        return "update_app"
    if min_pc and _ver_tuple(pc_version) < _ver_tuple(min_pc):
        return "update_pc"
    return ""


def _round(v):
    if isinstance(v, float):
        if v != v:  # NaN
            return None
        return round(v, 2) if abs(v) < 1e6 else int(v)
    return v


def _dumps(msg):
    return (json.dumps(msg, separators=(",", ":"), ensure_ascii=False) + "\n").encode("utf-8")


# ---------------------------------------------------------------- transports
class SocketTransport:
    def __init__(self, sock):
        self.sock = sock
        self.sock.settimeout(1.0)

    def send(self, data):
        self.sock.sendall(data)

    def recv(self):
        try:
            data = self.sock.recv(4096)
        except socket.timeout:
            return b""
        if not data:
            raise ConnectionError("connection closed")
        return data

    def close(self):
        try:
            self.sock.close()
        except OSError:
            pass


class SerialTransport:
    def __init__(self, ser):
        self.ser = ser

    def send(self, data):
        self.ser.write(data)

    def recv(self):
        return self.ser.read(self.ser.in_waiting or 1)

    def close(self):
        try:
            self.ser.close()
        except Exception:  # noqa: BLE001
            pass


# ---------------------------------------------------------------- session
class ClientSession:
    """One phone. The session stays silent until the phone's `hello`, then checks
    the allowlist, greets, and streams the subscribed sensors."""

    def __init__(self, server, transport, peer, kind):
        self.server = server
        self.collector = server.collector
        self.t = transport
        self.kind = kind                    # "bt" | "com" | "web"
        self.key = f"client{next(_ids)}"
        self.peer = peer
        self.device = peer
        self.device_id = None
        self.connected_at = time.time()
        self.proto = 1
        self.app_version = ""
        self.min_pc_version = ""
        self.compat_warning = ""
        self.features = set()
        self.state = "hello"                # hello | pending | approved | denied
        self.interval_ms = 1000
        self.ids = frozenset()
        self.order = []                     # compact mode: index -> sensor id
        self.want_procs = False
        self.frames = 0
        self.bytes_sent = 0
        self.rtt_ms = None
        self.modes = []                     # app modes reported by the phone: [{"id", "name"}]
        self.active_mode = None
        self.layout_id = None           # shared layout this device uses (layouts.py)
        self.screen = None              # {"w", "h", "cols", "row", "gap", ...}: the device's dashboard area ("dash")
        self._dash = None               # last {"type":"dash"} the device sent
        self._dash_ev = threading.Event()
        self._dash_ok = threading.Event()
        self.lang = None                    # the phone's language (hello "lang"); None = the PC's
        self._requested = []                # ids of the last subscribe, as the phone sent them
        self.alive = True
        self._send_lock = threading.Lock()
        self._state_lock = threading.RLock()   # subscription vs. frame building
        self._need_key = True
        self._last_vals = None
        self._last_rx = time.monotonic()
        self._buf = b""

    @property
    def compact(self):
        return "compact" in self.features

    # ---- io
    def send(self, msg):
        data = _dumps(msg)
        with self._send_lock:
            self.t.send(data)
        self.bytes_sent += len(data)

    def _greet(self):
        self.send({"type": "hello", "proto": PROTOCOL_VERSION, "agent": APP_VERSION,
                   "min_app_version": MIN_APP_VERSION,
                   "host": display_host(), "os": platform.platform(terse=True),
                   "admin": _is_admin(), "notes": self.collector.notes, "transport": self.kind,
                   "features": sorted(self.features), "t": int(time.time() * 1000)})
        self.send_catalog()
        if "actions" in self.features:
            self.send_actions()
        if "profiles" in self.features and self.server.profile_for:
            self.last_profile = self.server.profile_for(self.device_id)
            self.send(self.last_profile)
        hub = self.server.hub
        if hub and "info" in self.features:
            for m in hub.info_messages():
                self.send(m)
        if hub and "ask" in self.features:
            for m in hub.open_asks():
                self.send(m)

    def send_catalog(self):
        self.send({"type": "catalog", "sensors": [s.to_dict(self.lang) for s in self.collector.catalog]})

    def send_actions(self):
        self.send({"type": "actions", "list": self.server.actions.list(self.lang)})

    def catalog_changed(self):
        """Sensors appeared or went away: send the new catalog, and subscribe again so a
        sensor the phone already asked for (a USB stick plugged back in) starts streaming."""
        self.send_catalog()
        if self._requested:
            self._subscribe({"ids": self._requested, "interval": self.interval_ms, "procs": self.want_procs})

    def set_language(self, code):
        self.lang = phone_language(code)
        self.send_catalog()
        if "actions" in self.features:
            self.send_actions()

    # ---- reader thread
    def _reader(self):
        try:
            while self.alive:
                data = self.t.recv()
                if not data:
                    continue
                self._buf += data
                while b"\n" in self._buf:
                    line, self._buf = self._buf.split(b"\n", 1)
                    if line.strip():
                        self._handle(line.strip())
                if len(self._buf) > 65536:
                    self._buf = b""
        except Exception as e:  # noqa: BLE001
            log.info("%s: read loop ended (%s)", self.device, e)
        finally:
            self.alive = False

    def _handle(self, line):
        try:
            msg = json.loads(line.decode("utf-8"))
        except ValueError:
            return
        self._last_rx = time.monotonic()
        kind = msg.get("type")
        if kind == "ping":
            pong = {"type": "pong", "t": int(time.time() * 1000)}
            if "c" in msg:
                pong["c"] = msg["c"]
            if "rtt" in msg:
                self.rtt_ms = msg.get("rtt")
            self.send(pong)
        elif kind == "hello":
            threading.Thread(target=self._on_hello, args=(msg,), name=f"{self.key}-auth", daemon=True).start()
        elif kind == "bye":
            self.alive = False
        elif self.state != "approved":
            return
        elif kind == "subscribe":
            self._subscribe(msg)
        elif kind == "key":
            self._need_key = True
        elif kind == "get_catalog":
            self.send_catalog()
        elif kind == "get_actions":
            self.send_actions()
        elif kind == "lang":
            self.set_language(msg.get("lang"))
        elif kind == "action":
            self._action(msg)
        elif kind == "modes":
            self._modes(msg)
        elif kind == "screen":
            self._set_screen(msg)
        elif kind == "dash":
            # a device may describe its screen as it is now with its dashboard (rotation, scrolling)
            if isinstance(msg.get("screen"), dict):
                self._set_screen(msg["screen"])
            self._dash = msg
            self._dash_ev.set()
        elif kind == "dash_ok":
            self._dash_ok.set()
        elif kind == "history":
            ids = [i for i in (msg.get("ids") or []) if isinstance(i, str)][:200]
            self.send({"type": "history", "series": self.collector.history(ids, int(msg.get("since") or 0)),
                       "step": 5000})
        elif str(kind).startswith("layout") and self.server.layouts:
            self.server.layouts.handle(self, msg)
        elif kind == "media":
            # a picture of the IMAGE widget, in pieces (media.py); in its own thread, so reading goes on
            threading.Thread(target=self._send_media, args=(str(msg.get("id") or ""),), daemon=True).start()
        elif kind == "answer" and self.server.hub:
            self.server.hub.answer(str(msg.get("id")), str(msg.get("option")))
        self.server.notify()

    def _on_hello(self, msg):
        self.device = msg.get("device") or self.device
        self.proto = int(msg.get("proto") or 1)
        self.app_version = str(msg.get("app") or "").strip()
        self.min_pc_version = str(msg.get("min_pc_version") or "").strip()
        self.compat_warning = _check_compat(self.app_version, self.min_pc_version)
        if self.compat_warning:
            log.warning("%s: version compatibility warning (%s; app=%s min_pc=%s)",
                        self.device, self.compat_warning, self.app_version or "?", self.min_pc_version or "?")
        self.features = set(msg.get("features") or []) & set(FEATURES)
        self.lang = phone_language(msg.get("lang"))
        # v1 apps have no device_id: identify them by the Bluetooth address / port
        self.device_id = msg.get("device_id") or f"{self.kind}:{self.peer}"
        reg = self.server.registry
        status = reg.status(self.device_id)
        token = msg.get("token")
        reapproval = status == "approved" and reg.token_ok(self.device_id, token) is False
        stale = reapproval and reg.old_token(self.device_id, token) and not msg.get("pair")
        if stale:
            # a connection of this app from before it was paired again (it has the new code): not a stranger
            log.info("%s: connection with an old access code rejected", self.device)
            self._refuse("p.stale")
            return
        if reapproval:
            # someone else using this phone's id, or the app lost its token: ask again
            log.warning("%s: invalid access code, approval required again", self.device)
            status = None
        # browsers come from the network: they always need approval on the PC
        pair = msg.get("pair")
        if pair and status != "approved" and self.server.pairing_ok(str(pair)):
            # the app scanned the pairing QR code shown on the PC: that is the approval. Its other
            # connections (the usual one, still trying with an old access code and maybe waiting for
            # approval after the device was removed) must not be approved with it: each would get its
            # own access code and the one this connection gets would stop working
            log.info("%s: paired with the PC code", self.device)
            for other in list(self.server.sessions):
                if other is not self and other.device_id == self.device_id:
                    other.alive = False
            reg.decide(self.device_id, True)
            status = "approved"
        if status is None and reg.was_removed(self.device_id, token):
            # removed on the PC: refused until it is paired again, not shown as a new phone
            log.info("%s: removed on PC, rejected until paired again", self.device)
            self._refuse("p.removed")
            return
        if status is None and not self.server.config["require_approval"] and self.kind != "web":
            reg.decide(self.device_id, True)
            status = "approved"
        if status is None:
            self.state = "pending"
            self.server.notify()
            approved = reg.wait_for_decision(
                self.device_id, self.device, self.kind, self.peer, alive=lambda: self.alive, reapproval=reapproval,
                announce=lambda: self.send({"type": "auth", "state": "pending",
                                            "msg": t("p.pending", self.lang)}))
            status = "approved" if approved else "denied"
            if not self.alive:
                return          # closed while waiting (or replaced by a pairing): no answer, no access code
        if status != "approved":
            self.state = "denied"
            try:
                self.send({"type": "auth", "state": "denied", "msg": t("p.denied", self.lang)})
            except OSError:
                pass
            log.info("%s rejected", self.device)
            self.alive = False
            return
        reg.touch(self.device_id, self.device, self.kind)
        self.state = "approved"
        log.info("Phone connected: %s via %s (app %s, proto %d)", self.device, self.kind.upper(),
                 msg.get("app"), self.proto)
        reply = {"type": "auth", "state": "approved"}
        if "token" in self.features and not reg.token_ok(self.device_id, token):
            reply["token"] = reg.issue_token(self.device_id)
        self.send(reply)
        self._greet()
        self.server.notify()

    def _send_media(self, media_id):
        from . import media
        if self.state != "approved":
            return
        try:
            for m in media.chunks(media_id):
                if not self.alive:
                    return
                self.send(m)
        except OSError:
            pass

    def _refuse(self, key):
        self.state = "denied"
        try:
            self.send({"type": "auth", "state": "denied", "msg": t(key, self.lang)})
        except OSError:
            pass
        self.alive = False

    def _subscribe(self, msg):
        with self._state_lock:
            self.interval_ms = clamp_interval(msg.get("interval", 1000))
            self.want_procs = bool(msg.get("procs"))
            ids = self.collector.subscribe(self.key, msg.get("ids") or [], self.interval_ms, self.want_procs)
            requested = msg.get("ids") or []
            self._requested = list(requested)
            if requested == ["*"] or requested == "*":
                requested = [s.id for s in self.collector.catalog]
            self.order = [i for i in dict.fromkeys(requested) if i in ids]
            self.ids = frozenset(self.order)
            self._need_key = True
            if self.compact:
                self.send({"type": "subscribed", "ids": self.order, "interval": self.interval_ms})
        log.info("%s: %d sensors every %d ms", self.device, len(self.ids), self.interval_ms)

    def _modes(self, msg):
        modes = [{"id": str(m["id"]), "name": str(m.get("name") or m["id"])}
                 for m in msg.get("list") or [] if isinstance(m, dict) and m.get("id")]
        active = msg.get("active")
        if modes != self.modes or active != self.active_mode:
            self.modes, self.active_mode = modes, str(active) if active else None
            self.server.registry.set_modes(self.device_id, self.modes, self.active_mode)
            self.server.modes_changed()

    def _action(self, msg):
        req = msg.get("req")
        aid = str(msg.get("id", ""))

        def done(ok, text):
            if self.alive:
                try:
                    self.send({"type": "action_result", "req": req, "id": aid, "ok": ok, "msg": text})
                except OSError:
                    pass
        self.server.actions.run_async(aid, msg.get("value"), done)

    # ---- frames
    def _frame(self, seq, t, values):
        with self._state_lock:
            if not self.compact:
                v = {k: _round(x) for k, x in values.items() if k in self.ids}
                return {"type": "data", "seq": seq, "t": int(t * 1000), "v": v} if v else None
            vals = [_round(values.get(i)) for i in self.order]
            now = time.monotonic()
            delta_ok = "delta" in self.features and self._last_vals is not None and len(self._last_vals) == len(vals)
            if self._need_key or not delta_ok or now - self._last_key >= self.server.config["keyframe_s"]:
                self._need_key = False
                self._last_key = now
                self._last_vals = vals
                return {"type": "k", "n": self.frames, "t": int(t * 1000), "v": vals}
            changes = []
            for i, (a, b) in enumerate(zip(vals, self._last_vals)):
                if a != b:
                    changes += [i, a]
            self._last_vals = vals
            return {"type": "d", "n": self.frames, "t": int(t * 1000), "c": changes}

    # ---- writer loop (runs in the session thread)
    def run(self):
        threading.Thread(target=self._reader, name=f"{self.key}-rx", daemon=True).start()
        timeout = self.server.config["client_timeout_s"]
        last_seq, last_top, last_sent = -1, -1, 0.0
        self._last_key = 0.0
        try:
            while self.alive and not self.server.stopping:
                idle = time.monotonic() - self._last_rx
                if idle > timeout and self.state != "pending":
                    if self.kind == "com":
                        # the COM port stays open: forget this phone and wait for a new hello
                        if self.state == "approved":
                            log.info("%s: no response, waiting for reconnection", self.device)
                        self._reset_com()
                        continue
                    log.info("%s: no response for %ds, disconnecting", self.device, timeout)
                    break
                seq, t, values = self.collector.wait_snapshot(last_seq, 0.5)
                if seq == last_seq:
                    continue
                last_seq = seq
                if self.state != "approved" or not self.ids:
                    continue
                now = time.monotonic()
                if now - last_sent < self.interval_ms / 1000.0 * 0.9:
                    continue
                frame = self._frame(seq, t, values)
                if frame is None:
                    continue
                last_sent = now
                self.send(frame)
                self.frames += 1
                if self.want_procs and self.collector.top_seq != last_top:
                    last_top = self.collector.top_seq
                    by_cpu, by_mem = self.collector.top
                    self.send({"type": "procs", "cpu": by_cpu, "mem": by_mem})
        except Exception as e:  # noqa: BLE001
            log.info("%s: connection closed (%s)", self.device, e)
        finally:
            self.alive = False
            self.collector.unsubscribe(self.key)
            self.t.close()

    def _reset_com(self):
        self.collector.unsubscribe(self.key)
        self.state, self.ids, self.order, self.device = "hello", frozenset(), [], self.peer
        self.features, self._last_vals = set(), None
        self._last_rx = time.monotonic()
        self.server.notify()

    # ---- the PC's dashboard editor ("dash" feature, PROTOCOL.md section 13)
    def request_dash(self, timeout=5.0):
        """Asks the device for its modes with every widget; None if it doesn't answer."""
        self._dash_ev.clear()
        self.send({"type": "dash_get"})
        return self._dash if self._dash_ev.wait(timeout) else None

    SCREEN_KEYS = ("w", "h", "bar", "cols", "row", "gap", "pad", "dpr", "orientation", "platform", "alt", "fit", "base", "rows",
                   "fixed", "scroll", "dir", "grid", "zoom", "interval", "theme")

    def _set_screen(self, msg):
        self.screen = {k: msg.get(k) for k in self.SCREEN_KEYS if msg.get(k) is not None}

    @staticmethod
    def clean_grid(grid):
        """{"portrait": {"cols", "rows"}, "landscape": {...}}: 0 (automatic) to 10 each; anything else is dropped."""
        out = {}
        for o in ("portrait", "landscape"):
            g = grid.get(o) if isinstance(grid, dict) else None
            if isinstance(g, dict):
                out[o] = {k: max(0, min(10, int(g.get(k) or 0))) for k in ("cols", "rows")}
        return out or None

    ZOOMS = (80, 90, 100, 110, 125, 150)

    def push_view(self, view):
        """How the device shows its dashboard, chosen in the PC's editor (feature "view"): scrolling, the
        grid (columns and rows per screen in each rotation), text size, update interval and theme.
        The device uses them and sends `screen` again."""
        view = view if isinstance(view, dict) else {}
        msg = {"type": "view", "scroll": "pages" if view.get("scroll") == "pages" else "continuous",
               "dir": "h" if view.get("dir") == "h" else "v"}
        grid = self.clean_grid(view.get("grid"))
        if grid:
            msg["grid"] = grid
        try:
            z = int(view.get("zoom") or 0)
            if z in self.ZOOMS:
                msg["zoom"] = z
            iv = int(view.get("interval") or 0)
            if 250 <= iv <= 5000:
                msg["interval"] = iv
        except (TypeError, ValueError):
            pass
        if view.get("theme") in ("dark", "light"):
            msg["theme"] = view["theme"]
        self.send(msg)

    def push_dash(self, modes, active=None, timeout=5.0):
        """Sends a dashboard made in the editor; True when the device confirms it applied it."""
        self._dash_ok.clear()
        msg = {"type": "dash_set", "modes": modes}
        if active:
            msg["active"] = active
        self.send(msg)
        return self._dash_ok.wait(timeout)

    def info(self):
        return {"key": self.key, "device": self.device, "device_id": self.device_id, "transport": self.kind,
                "state": self.state, "since": self.connected_at, "interval": self.interval_ms,
                "sensors": len(self.ids), "frames": self.frames, "bytes": self.bytes_sent,
                "proto": self.proto, "compact": self.compact, "rtt": self.rtt_ms,
                "app_version": self.app_version, "compat_warning": self.compat_warning,
                "modes": self.modes, "mode": self.active_mode, "screen": self.screen, "dash": "dash" in self.features}


# ---------------------------------------------------------------- server
class AgentServer:
    def __init__(self, config, collector, registry, actions, on_change=None):
        self.config = config
        self.collector = collector
        self.registry = registry
        self.actions = actions
        self.on_change = on_change
        self.sessions = []
        self.bt = {"state": "stopped", "detail": ""}
        self.web = {"state": "stopped", "detail": ""}
        self.stopping = False
        self.profile_for = None         # device id -> "profile" message (profiles.ProfileWatcher.current)
        self.on_modes = None            # called when a phone's modes or active mode change
        self._threads = []
        self._closers = []
        self._bt_rebind = threading.Event()   # set after sleep: open the Bluetooth service again
        self._bt_bound_at = 0.0               # when the Bluetooth service was last opened
        self._https = None                    # web TLS context (see _https_info)
        self.hub = None                       # hub.Hub: info blocks, notifications, questions
        self.layouts = None                   # layouts.Layouts: dashboards shared between devices
        self.pairing = None                   # {"code", "until"}: pairing the app over Wi-Fi with a QR code
        self.web_ports = []                   # ports the web server listens on (main one first, then 80/443)
        self._mdns = None                     # mdns.Announcer for <name>.local

    def notify(self):
        if self.on_change:
            try:
                self.on_change()
            except Exception:  # noqa: BLE001
                pass

    def _set(self, which, state, detail=""):
        """`detail` may be a function, so the text follows the interface language."""
        which.update(state=state, detail=detail)
        name = "Bluetooth" if which is self.bt else "Web"
        log.info("%s: %s %s", name, state, detail() if callable(detail) else detail)
        self.notify()

    @staticmethod
    def status(which):
        d = which.get("detail")
        return dict(which, detail=d() if callable(d) else d)

    def start(self):
        self.stopping = False
        self._closers = []
        targets = []
        if self.config["bt_enabled"]:
            targets.append(self._run_com if self.config["transport"] == "com" else self._run_rfcomm)
        else:
            self._set(self.bt, "disabled")
        if self.config["web_enabled"]:
            targets.append(self._run_web)
        else:
            self._set(self.web, "disabled")
        if self.config["bt_enabled"]:
            targets.append(self._watch_sleep)
        self._threads = [threading.Thread(target=t, daemon=True, name=t.__name__) for t in targets]
        for t in self._threads:
            t.start()

    def stop(self):
        self.stopping = True
        for s in list(self.sessions):
            s.alive = False
            s.t.close()
        for close in self._closers:
            try:
                close()
            except Exception:  # noqa: BLE001
                pass
        for t in self._threads:
            t.join(3)
        self.bt.update(state="stopped", detail="")
        self.web.update(state="stopped", detail="")
        self.web_ports = []
        self._mdns = None
        self.notify()

    def restart(self):
        self.stop()
        self.start()

    def broadcast_catalog(self):
        for s in list(self.sessions):
            if s.state == "approved":
                try:
                    s.catalog_changed()
                except OSError:
                    pass

    def language_changed(self):
        """The PC's language changed: phones that didn't send their own get new names."""
        for s in list(self.sessions):
            if s.state == "approved" and s.lang is None:
                try:
                    s.set_language(None)
                except OSError:
                    pass

    def broadcast_actions(self):
        for s in list(self.sessions):
            if s.state == "approved" and "actions" in s.features:
                try:
                    s.send_actions()
                except OSError:
                    pass

    def mode_sessions(self):
        return [s for s in list(self.sessions) if s.state == "approved" and "modes" in s.features and s.modes]

    def set_mode(self, session, mode_id):
        """Asks the phone to switch its app to another mode; the phone confirms with `modes`."""
        try:
            session.send({"type": "set_mode", "id": mode_id})
        except OSError:
            return False
        session.active_mode = mode_id
        self.modes_changed()
        return True

    def modes_changed(self):
        if self.on_modes:
            try:
                self.on_modes()
            except Exception:  # noqa: BLE001
                pass
        self.notify()

    def set_profile(self, _msg=None):
        """Profiles changed (another app in front...): each phone gets its own, when it changed."""
        for s in list(self.sessions):
            if s.state == "approved" and "profiles" in s.features and self.profile_for:
                msg = self.profile_for(s.device_id)
                if msg != getattr(s, "last_profile", None):
                    s.last_profile = msg
                    try:
                        s.send(msg)
                    except OSError:
                        pass
        self.notify()

    def _spawn(self, transport, peer, kind):
        sess = ClientSession(self, transport, peer, kind)
        self.sessions.append(sess)
        self.notify()

        def runner():
            try:
                sess.run()
            finally:
                if sess in self.sessions:
                    self.sessions.remove(sess)
                if sess.modes:
                    self.modes_changed()
                self.notify()
        t = threading.Thread(target=runner, name=sess.key, daemon=True)
        t.start()
        return t

    def _wait(self, seconds):
        for _ in range(int(seconds * 10)):
            if self.stopping:
                return False
            time.sleep(0.1)
        return True

    def _watch_sleep(self):
        """Windows can restart the Bluetooth radio (sleep, Modern Standby, turning it off and on,
        a driver reset): the listening socket stays open but phones can no longer reach the
        service, and only reopening the program helped. The service is opened again when:
        - this thread notices it was frozen (the PC slept);
        - the radio comes back, or changes (another address, connectable again);
        - no phone is connected over Bluetooth for BT_REFRESH_S, as a safety net."""
        last = time.monotonic()
        radio = radio_state()
        while self._wait(2):
            now = time.monotonic()
            if now - last > SLEEP_GAP_S:
                log.info("Resumed after %ds sleep: reopening Bluetooth", now - last)
                self._bt_rebind.set()
            last = now
            try:
                cur = radio_state()
            except OSError:
                cur = radio
            if cur != radio:
                log.info("Bluetooth radio: %s", "off" if cur is None else
                         f"{cur[0]:012X} {'connectable' if cur[1] else 'not connectable'}")
                if cur is not None and (radio is None or cur[0] != radio[0] or (cur[1] and not radio[1])):
                    log.info("Bluetooth radio returned or changed: reopening service")
                    self._bt_rebind.set()
                radio = cur
            if (self.config["transport"] != "com" and self.bt["state"] == "listening"
                    and now - self._bt_bound_at > BT_REFRESH_S
                    and not any(s.kind == "bt" and s.alive for s in list(self.sessions))):
                log.debug("Bluetooth idle (no phones): refreshing service")
                self._bt_bound_at = now
                self._bt_rebind.set()

    def _accept_loop(self, srv, kind, status):
        while not self.stopping:
            if kind == "bt" and self._bt_rebind.is_set():
                self._bt_rebind.clear()
                return
            try:
                conn, addr = srv.accept()
            except socket.timeout:
                continue
            except OSError as e:
                if not self.stopping:
                    self._set(status, "error", f"accept failed: {e}")
                return
            log.info("%s connection from %s", kind.upper(), addr[0])
            if kind == "bt":
                # the same phone again: its old link is dead even if the timeout hasn't noticed yet
                for old in [x for x in list(self.sessions) if x.kind == "bt" and x.peer == addr[0] and x.alive]:
                    log.info("%s reconnected: closing previous connection", old.device)
                    old.alive = False
                    old.t.close()
            self._spawn(SocketTransport(conn), addr[0], kind)

    # ---- Bluetooth RFCOMM + SDP
    def _run_rfcomm(self):
        while not self.stopping:
            sdp = None
            try:
                srv = socket.socket(socket.AF_BLUETOOTH, socket.SOCK_STREAM, socket.BTPROTO_RFCOMM)
                self._closers.append(srv.close)
                if self.config["bt_secure"]:
                    # only paired phones can connect, and the link is encrypted
                    srv.setsockopt(SOL_RFCOMM, SO_BTH_ENCRYPT, 1)
                srv.bind(("00:00:00:00:00:00", -1))   # -1 = any free channel
                srv.listen(4)
                srv.settimeout(1.0)
                addr, channel = srv.getsockname()
                sdp = SdpRecord(self.config["service_name"], SERVICE_UUID, addr, channel)
                sdp.register()
                self._closers.append(sdp.unregister)
                self._bt_bound_at = time.monotonic()
                self._set(self.bt, "listening", lambda: t("c.bt", addr=addr, ch=channel)
                          + (t("c.paired") if self.config["bt_secure"] else ""))
            except OSError as e:
                self._set(self.bt, "error", lambda e=e: t("c.bt_off", e=e))
                try:
                    srv.close()
                except (OSError, UnboundLocalError):
                    pass
                if not self._wait(5):
                    return
                continue
            self._accept_loop(srv, "bt", self.bt)
            for close in (sdp.unregister if sdp else None, srv.close):
                if close in self._closers:
                    self._closers.remove(close)
                try:
                    close and close()
                except OSError:
                    pass

    # ---- Bluetooth incoming COM port (SPP)
    def _run_com(self):
        import serial
        port = self.config["com_port"]
        while not self.stopping:
            if not port:
                self._set(self.bt, "error", lambda: t("c.no_com"))
                return
            try:
                ser = serial.Serial(port, 115200, timeout=0.5, write_timeout=2)
                self._closers.append(ser.close)
            except Exception as e:  # noqa: BLE001
                self._set(self.bt, "error", f"{port}: {e}")
                if not self._wait(3):
                    return
                continue
            self._set(self.bt, "listening", lambda: t("c.port", port=port))
            t = self._spawn(SerialTransport(ser), port, "com")
            while t.is_alive() and not self.stopping:
                t.join(0.5)
            self._wait(1)


    # ---- hub: info blocks, notifications and questions for the phones
    def attach_hub(self, hub):
        self.hub = hub
        hub.listeners.append(self._hub_send)
        hub.can_ask = lambda: any(s.state == "approved" and "ask" in s.features for s in list(self.sessions))

    def _hub_send(self, msg, feature):
        for s in list(self.sessions):
            if s.state == "approved" and feature in s.features:
                try:
                    s.send(msg)
                except OSError:
                    pass

    # ---- pairing the app over Wi-Fi: a one-time code in a QR code shown on the PC
    PAIR_S = 300

    def start_pairing(self):
        import secrets
        self.pairing = {"code": f"{secrets.randbelow(1_000_000):06d}", "until": time.time() + self.PAIR_S}
        return self.pairing

    def stop_pairing(self):
        self.pairing = None

    def pairing_ok(self, code):
        import hmac
        p = self.pairing
        if not p or time.time() > p["until"] or not hmac.compare_digest(code, p["code"]):
            return False
        self.pairing = None          # one phone per code
        self.notify()
        return True

    # ---- Web browsers: HTTP + WebSocket on the local network
    def web_urls(self):
        """Addresses to open on another device. Always http://: with HTTPS on, that page explains the
        certificate and moves to https:// by itself once the device trusts it."""
        port = self.config["web_port"]
        if self.config["web_host"].startswith("127."):
            return [f"http://localhost:{port}/"]
        urls = []
        name = self.web_name()
        if name:
            urls.append(f"http://{name}.local/" if 80 in self.web_ports else f"http://{name}.local:{port}/")
        urls += [f"http://{ip}:{port}/" for ip in web.local_addresses()[:1]]   # the default-route address
        return urls or [f"http://localhost:{port}/"]

    def web_name(self):
        """The .local name announced on the network (without .local), or ""."""
        return self._mdns.name if self._mdns else ""

    def _web_names(self):
        name = self.web_name()
        return [name + ".local"] if name else []      # the authority only allows *.local names

    def _start_mdns(self, ips):
        from . import mdns
        if self._mdns:
            self._mdns.stop()
            self._mdns = None
        name = mdns.clean_name(self.config["web_name"])
        if not name or self.config["web_host"].startswith("127.") or not ips:
            return
        port = 80 if 80 in self.web_ports else self.config["web_port"]
        a = mdns.Announcer(name, port, ips[:1])     # the default-route address: not VPN/VM adapters
        a.start()
        self._mdns = a
        self._closers.append(a.stop)

    def _https_port(self):
        """Port for https:// links from the standard http port 80 (443 when it could be opened)."""
        return 443 if 443 in self.web_ports else self.config["web_port"]

    def _https_info(self, force=False):
        """The TLS settings for web.handle_connection, or None when HTTPS is off.
        Made again when this PC's addresses change (the certificate lists them)."""
        if not self.config["web_https"]:
            self._https = None
            return None
        ips = web.local_addresses()
        names = self._web_names()
        if force or self._https is None or self._https.get("ips") != ips or self._https.get("names") != names:
            from . import webcert
            ctx = webcert.ssl_context(ips, names)
            self._https = {"ctx": ctx, "ips": ips, "names": names, "fingerprint": webcert.fingerprint(),
                           "der": webcert.ca_der(), "port": self._https_port()}
        return self._https

    def _listen(self, port):
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        try:
            srv.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            srv.bind((self.config["web_host"], port))
            srv.listen(16)
            srv.settimeout(1.0)
        except OSError:
            srv.close()
            raise
        self._closers.append(srv.close)
        return srv

    def _std_ports(self):
        """Also listen on the standard ports, so links need no ':port' (http://sidedeck.local).
        Optional: a port another program uses is just skipped."""
        out = []
        if self.config["web_host"].startswith("127.") or not self.config["web_std_ports"]:
            return out
        for p in ((80, 443) if self.config["web_https"] else (80,)):
            if p == self.config["web_port"]:
                continue
            try:
                out.append((p, self._listen(p)))
            except OSError as e:
                log.info("Web: port %s unavailable (%s): keeping port %s only", p, e, self.config["web_port"])
        return out

    def _run_web(self):
        port = self.config["web_port"]
        while not self.stopping:
            extra = []
            try:
                srv = self._listen(port)
                extra = self._std_ports()
                self.web_ports = [port] + [p for p, _ in extra]
                ips = web.local_addresses()
                self._start_mdns(ips)
                self._https_info(force=True)
                for _, s in extra:
                    threading.Thread(target=self._web_accept, args=(s, False), daemon=True, name="web-std").start()
                self._set(self.web, "listening", lambda: " · ".join(self.web_urls()))
            except Exception as e:  # noqa: BLE001 - OSError, or the certificate could not be made
                for s in [locals().get("srv")] + [s for _, s in extra]:
                    if s:
                        s.close()
                self._set(self.web, "error", lambda e=e: t("c.port", port=port) + f": {e}")
                if not self._wait(5):
                    return
                continue
            self._web_accept(srv, True, ips)
            for _, s in extra:
                s.close()
            if self._mdns:
                self._mdns.stop()
                self._mdns = None

    def _web_accept(self, srv, main, ips=None):
        checked = time.monotonic()
        while not self.stopping:
            try:
                conn, addr = srv.accept()
            except socket.timeout:
                if main and time.monotonic() - checked > 30:      # new Wi-Fi address: new name record + certificate
                    checked = time.monotonic()
                    try:
                        now = web.local_addresses()
                        if now != ips:
                            ips = now
                            self._start_mdns(ips)
                        self._https_info()
                    except Exception as e:  # noqa: BLE001
                        log.warning("Web: address/certificate not renewed: %s", e)
                continue
            except OSError as e:
                if main and not self.stopping:
                    self._set(self.web, "error", f"accept failed: {e}")
                break
            threading.Thread(target=self._web_conn, args=(conn, addr), daemon=True, name="web-http").start()
        srv.close()

    def _web_conn(self, conn, addr):
        def on_ws(transport, a):
            log.info("WEB connection from %s", a[0])
            self._spawn(transport, a[0], "web")
        web.handle_connection(conn, addr, on_ws, self._https)   # closes the socket unless handed over


def list_com_ports():
    try:
        from serial.tools import list_ports
        return [(p.device, p.description) for p in list_ports.comports()]
    except Exception:  # noqa: BLE001
        return []
