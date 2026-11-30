"""Allowlist of phones. Unknown phones wait until the user approves them on the PC."""
import hashlib
import hmac
import logging
import secrets
import threading
import time

log = logging.getLogger(__name__)


def _hash(token):
    return hashlib.sha256(str(token).encode("utf-8")).hexdigest()


class DeviceRegistry:
    def __init__(self, config, on_change=None):
        self.config = config
        self.on_change = on_change
        self._lock = threading.Lock()
        self.pending = {}   # device_id -> {"name", "transport", "peer", "since", "event", "decision"}

    def _devices(self):
        return self.config["devices"] or {}

    def status(self, device_id):
        d = self._devices().get(device_id)
        if d is None:
            return None
        return "approved" if d.get("approved") else "denied"

    def _gone(self):
        return self.config["removed_devices"] or {}

    def was_removed(self, device_id, token):
        """A phone removed on the PC, still trying with the access code it had: it is refused (not asked
        about again) until it is paired again (QR code) or comes back without that code."""
        stored = self._gone().get(device_id)
        return bool(stored and token) and hmac.compare_digest(stored, _hash(token))

    def old_token(self, device_id, token):
        """An access code this phone had before it was paired again: a connection left over from then."""
        olds = self._devices().get(device_id, {}).get("old_tokens") or []
        return bool(token) and any(hmac.compare_digest(o, _hash(token)) for o in olds)

    def token_ok(self, device_id, token):
        """None if the phone never received an access token (older app),
        otherwise whether `token` is the one it was given."""
        stored = self._devices().get(device_id, {}).get("token")
        if not stored:
            return None
        return bool(token) and hmac.compare_digest(stored, _hash(token))

    def issue_token(self, device_id):
        """A new secret for the phone to send in every hello. Only its hash is kept."""
        token = secrets.token_urlsafe(24)
        devs = dict(self._devices())
        d = dict(devs.get(device_id, {}))
        if d.get("token"):          # the one before: a connection still using it is left over, not a stranger
            d["old_tokens"] = ([d["token"]] + list(d.get("old_tokens") or []))[:3]
        devs[device_id] = dict(d, token=_hash(token))
        self.config["devices"] = devs
        self.config.save()
        return token

    def set_modes(self, device_id, modes, active):
        """Remembers a phone's app modes, so rules can be edited while it is offline."""
        devs = dict(self._devices())
        d = devs.get(device_id)
        if d is None or (d.get("modes") == modes and d.get("mode") == active):
            return
        devs[device_id] = dict(d, modes=modes, mode=active)
        self.config["devices"] = devs
        self.config.save()

    def touch(self, device_id, name, transport):
        devs = dict(self._devices())
        d = dict(devs.get(device_id, {}))
        d.update(name=name, transport=transport, last_seen=int(time.time()))
        d.setdefault("first_seen", int(time.time()))
        devs[device_id] = d
        self.config["devices"] = devs
        self.config.save()

    def wait_for_decision(self, device_id, name, transport, peer, timeout=120, alive=lambda: True,
                          reapproval=False, announce=None):
        """Blocks the calling session thread until the user decides (or timeout).
        Returns True if approved. With `reapproval` (an approved phone sent a wrong access
        code) refusing only rejects this connection: the real phone stays allowed."""
        with self._lock:
            p = self.pending.get(device_id)
            if p is None:
                p = self.pending[device_id] = {"name": name, "transport": transport, "peer": peer,
                                               "since": time.time(), "event": threading.Event(),
                                               "decision": None, "reapproval": reapproval, "waiters": 0}
            # a page reloaded while waiting: the old and the new connection share this request
            p["waiters"] = p.get("waiters", 0) + 1
        log.info("Novo telemóvel à espera de aprovação: %s (%s)", name, transport)
        if announce:
            announce()  # only now, so a decision can't arrive before the request is registered
        self._notify()
        end = time.monotonic() + timeout
        while time.monotonic() < end and alive():
            if p["event"].wait(0.5):
                break
        with self._lock:
            p["waiters"] -= 1
            if self.pending.get(device_id) is p and p["decision"] is None and p["waiters"] <= 0:
                del self.pending[device_id]
        self._notify()
        return bool(p["decision"])

    def decide(self, device_id, approve):
        with self._lock:
            p = self.pending.pop(device_id, None)
        devs = dict(self._devices())
        d = dict(devs.get(device_id, {}))
        if p:
            d.setdefault("name", p["name"])
            d.setdefault("transport", p["transport"])
            d.setdefault("first_seen", int(time.time()))
        if approve or not (p and p.get("reapproval")):
            d["approved"] = bool(approve)
        if approve and device_id in self._gone():
            # paired again: no longer a removed phone; the code it had then is an old one (a connection
            # still using it is left over from before, not a stranger to approve)
            d["old_tokens"] = ([self._gone()[device_id]] + list(d.get("old_tokens") or []))[:3]
            self.config["removed_devices"] = {k: v for k, v in self._gone().items() if k != device_id}
        devs[device_id] = d
        self.config["devices"] = devs
        self.config.save()
        if p:
            p["decision"] = bool(approve)
            p["event"].set()
        log.info("Telemóvel %s: %s", d.get("name", device_id), "aprovado" if approve else "recusado")
        self._notify()

    def remove(self, device_id):
        """Forgets the phone: its name, approval, access code, modes and screen. Its app, still trying
        with the old access code, is refused instead of showing up again as a new phone; pairing it
        again (QR code, or the app without that code) works as for a new phone."""
        with self._lock:
            p = self.pending.pop(device_id, None)
        devs = dict(self._devices())
        d = devs.pop(device_id, None) or {}
        self.config["devices"] = devs
        gone = dict(self._gone())
        gone.pop(device_id, None)
        if d.get("token"):
            gone[device_id] = d["token"]
        self.config["removed_devices"] = dict(list(gone.items())[-50:])
        self.config.save()
        if p:                       # a connection waiting for approval: refused
            p["decision"] = False
            p["event"].set()
        log.info("Telemóvel removido: %s", d.get("name", device_id))
        self._notify()

    def pending_list(self):
        with self._lock:
            return [{"id": k, "name": v["name"], "transport": v["transport"], "since": v["since"],
                     "reapproval": v.get("reapproval", False)}
                    for k, v in self.pending.items()]

    def _notify(self):
        if self.on_change:
            try:
                self.on_change()
            except Exception:  # noqa: BLE001
                pass
