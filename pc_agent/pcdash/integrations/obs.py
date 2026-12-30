"""OBS Studio over obs-websocket 5 (OBS 28+: Tools > WebSocket Server Settings).

Macro steps:  obs scene <name> | obs record | obs stream | obs mute <audio source> | obs replay
Sensors (while OBS answers): obs.recording, obs.streaming (on/off)."""
import base64
import hashlib
import json
import logging
import threading
import uuid

from . import Worker

log = logging.getLogger(__name__)


class ObsClient:
    def __init__(self, url, password):
        self.url, self.password = url, password
        self.ws = None
        self._lock = threading.Lock()

    def connect(self):
        import websocket
        ws = websocket.create_connection(self.url, timeout=3, suppress_origin=True)
        hello = json.loads(ws.recv())
        auth = (hello.get("d") or {}).get("authentication")
        ident = {"rpcVersion": 1, "eventSubscriptions": 0}
        if auth:
            if not self.password:
                ws.close()
                raise RuntimeError("OBS requires a password: set it in settings")
            secret = base64.b64encode(hashlib.sha256((self.password + auth["salt"]).encode()).digest()).decode()
            ident["authentication"] = base64.b64encode(
                hashlib.sha256((secret + auth["challenge"]).encode()).digest()).decode()
        ws.send(json.dumps({"op": 1, "d": ident}))
        res = json.loads(ws.recv())
        if res.get("op") != 2:
            ws.close()
            raise RuntimeError("OBS rejected the connection (wrong password?)")
        self.ws = ws

    def request(self, kind, data=None):
        with self._lock:
            for attempt in (0, 1):
                try:
                    if self.ws is None:
                        self.connect()
                    rid = uuid.uuid4().hex[:8]
                    self.ws.send(json.dumps({"op": 6, "d": {"requestType": kind, "requestId": rid,
                                                            "requestData": data or {}}}))
                    while True:
                        msg = json.loads(self.ws.recv())
                        if msg.get("op") == 7 and msg["d"].get("requestId") == rid:
                            st = msg["d"].get("requestStatus") or {}
                            if not st.get("result"):
                                raise RuntimeError(f"OBS: {st.get('comment') or st.get('code')}")
                            return msg["d"].get("responseData") or {}
                except (OSError, ConnectionError, ValueError) as e:
                    self.close()
                    if attempt:
                        raise RuntimeError(f"OBS unavailable: {e}") from e

    def close(self):
        if self.ws is not None:
            try:
                self.ws.close()
            except Exception:  # noqa: BLE001
                pass
            self.ws = None


_client = None


def client(config):
    global _client
    url = (config["obs_url"] or "ws://127.0.0.1:4455").strip()
    pw = config["obs_password"] or ""
    if _client is None or _client.url != url or _client.password != pw:
        if _client:
            _client.close()
        _client = ObsClient(url, pw)
    return _client


def run_step(config, arg):
    cmd, _, rest = arg.strip().partition(" ")
    cmd, rest = cmd.lower(), rest.strip()
    c = client(config)
    if cmd == "scene":
        c.request("SetCurrentProgramScene", {"sceneName": rest})
    elif cmd == "record":
        c.request("ToggleRecord")
    elif cmd == "stream":
        c.request("ToggleStream")
    elif cmd == "replay":
        c.request("SaveReplayBuffer")
    elif cmd == "mute":
        c.request("ToggleInputMute", {"inputName": rest})
    else:
        raise ValueError(f"unknown OBS command: {cmd}")


def validate_step(arg):
    cmd, _, rest = arg.strip().partition(" ")
    cmd = cmd.lower()
    if cmd not in ("scene", "record", "stream", "replay", "mute"):
        raise ValueError(f"unknown OBS command: {cmd or '—'} (scene, record, stream, replay, mute)")
    if cmd in ("scene", "mute") and not rest.strip():
        raise ValueError(f"obs {cmd} requires a name")


class ObsWorker(Worker):
    """Recording/streaming state as sensors, only while OBS is configured and answering."""
    name = "obs"
    period = 3.0

    def enabled(self):
        return bool(self.config["obs_enabled"])

    def idle(self):
        self.hub.remove("obs.")
        self.hub.set_info("obs", None)

    def tick(self):
        self.period = 3.0
        c = client(self.config)
        rec_st = c.request("GetRecordStatus")
        stream_st = c.request("GetStreamStatus")
        rec = bool(rec_st.get("outputActive"))
        stream = bool(stream_st.get("outputActive"))
        self.hub.set_value("obs.recording", 1 if rec else 0, "o.recording", "bool", "System", "OBS")
        self.hub.set_value("obs.streaming", 1 if stream else 0, "o.streaming", "bool", "System", "OBS")

        scene = ""
        scenes = []
        try:
            sl = c.request("GetSceneList")
            scene = str(sl.get("currentProgramSceneName") or "")
            scenes = [str(s.get("sceneName") or "") for s in (sl.get("scenes") or []) if s.get("sceneName")][:12]
        except Exception:  # noqa: BLE001
            pass

        inputs = []
        try:
            il = c.request("GetInputList")
            for inp in (il.get("inputs") or []):
                name = str(inp.get("inputName") or "")
                kind = str(inp.get("inputKind") or "").lower()
                if not name:
                    continue
                if kind and not any(k in kind for k in ("audio", "wasapi", "mic", "capture", "media")):
                    continue
                try:
                    m = c.request("GetInputMute", {"inputName": name})
                    inputs.append({"name": name, "muted": bool(m.get("inputMuted"))})
                except Exception:  # noqa: BLE001
                    continue
                if len(inputs) >= 8:
                    break
        except Exception:  # noqa: BLE001
            pass

        self.hub.set_info("obs", {
            "connected": True,
            "recording": rec,
            "recTime": str(rec_st.get("outputTimecode") or "").split(".")[0],
            "streaming": stream,
            "streamTime": str(stream_st.get("outputTimecode") or "").split(".")[0],
            "scene": scene,
            "scenes": scenes,
            "inputs": inputs,
        })

    def failed(self, error):
        self.hub.remove("obs.")
        self.hub.set_info("obs", None)
        self.period = 15.0      # OBS closed: ask less often
