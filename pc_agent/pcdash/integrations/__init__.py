"""Optional sources of data and actions: now playing, weather, calendar, Home Assistant,
OBS, AI usage, the local API and the update check. Each runs in its own thread and
writes to the hub (hub.py); none of them is needed for the rest of the agent."""
import logging
import threading

log = logging.getLogger(__name__)


class Worker:
    """A thread that calls tick() every `period` seconds until stopped."""
    name = "worker"
    period = 10.0

    def __init__(self, config, hub):
        self.config = config
        self.hub = hub
        self._stop = threading.Event()
        self._wake = threading.Event()
        self._thread = None

    def enabled(self):
        return True

    def start(self):
        self._stop.clear()
        self._thread = threading.Thread(target=self._run, name=self.name, daemon=True)
        self._thread.start()

    def stop(self):
        self._stop.set()
        self._wake.set()

    def wake(self):
        """Settings changed: run tick() now."""
        self._wake.set()

    def _run(self):
        self.setup()
        while not self._stop.is_set():
            if self.enabled():
                try:
                    self.tick()
                except Exception as e:  # noqa: BLE001
                    log.debug("%s: %s", self.name, e, exc_info=True)
                    self.failed(e)
            else:
                self.idle()
            self._wake.wait(self.period)
            self._wake.clear()
        self.teardown()

    def setup(self):
        pass

    def tick(self):
        pass

    def idle(self):
        pass

    def failed(self, error):
        pass

    def teardown(self):
        pass


USER_AGENT = "SideDeck-Hub"


def http_with_headers(url, data=None, headers=None, method=None, timeout=10):
    """(status, body bytes, lowercase response headers dict) of an HTTP request.
    `data` may be bytes, str or a dict (sent as JSON)."""
    import json
    import urllib.error
    import urllib.request
    hdrs = {"User-Agent": USER_AGENT}
    if isinstance(data, (dict, list)):
        data = json.dumps(data).encode()
        hdrs["Content-Type"] = "application/json"
    elif isinstance(data, str):
        data = data.encode()
    hdrs.update(headers or {})
    req = urllib.request.Request(url, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read(4_000_000), {k.lower(): v for k, v in r.headers.items()}
    except urllib.error.HTTPError as e:
        return e.code, e.read(100_000), {k.lower(): v for k, v in (e.headers.items() if e.headers else ())}


def http(url, data=None, headers=None, method=None, timeout=10):
    """(status, body bytes) of an HTTP request. `data` may be bytes, str or a dict (sent as JSON)."""
    status, body, _ = http_with_headers(url, data=data, headers=headers, method=method, timeout=timeout)
    return status, body


def http_json(url, **kw):
    import json
    status, body = http(url, **kw)
    if status >= 400:
        raise OSError(f"HTTP {status}: {body[:200]!r}")
    return json.loads(body.decode("utf-8") or "null")
