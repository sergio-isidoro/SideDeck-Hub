"""Home Assistant: entity states as sensors (ha.<entity_id>), and services called from macros
(`ha light.toggle light.office`). Uses the REST API with a long-lived access token
(Home Assistant: your profile > Security > Long-lived access tokens)."""
import json
import logging

from . import Worker, http_json

log = logging.getLogger(__name__)
ON_STATES = {"on": 1, "off": 0, "open": 1, "closed": 0, "home": 1, "not_home": 0, "playing": 1, "paused": 0,
             "idle": 0, "locked": 1, "unlocked": 0, "true": 1, "false": 0, "detected": 1, "clear": 0}


def _url(config, path):
    base = (config["ha_url"] or "").strip().rstrip("/")
    if not base:
        raise RuntimeError("Home Assistant: missing URL in settings")
    return base + path


def _headers(config):
    return {"Authorization": "Bearer " + (config["ha_token"] or "").strip()}


def call_service(config, service, entity=None, extra=None):
    """`light.toggle`, entity `light.office` -> POST /api/services/light/toggle."""
    domain, _, name = service.partition(".")
    if not domain or not name:
        raise ValueError("invalid service: use domain.service, e.g. light.toggle")
    body = dict(extra or {})
    if entity:
        body["entity_id"] = entity
    http_json(_url(config, f"/api/services/{domain}/{name}"), data=body, headers=_headers(config), method="POST")


class HomeAssistantWorker(Worker):
    name = "homeassistant"
    period = 10.0

    def _entities(self):
        return [e.strip() for e in (self.config["ha_entities"] or []) if e.strip()]

    def enabled(self):
        return bool((self.config["ha_url"] or "").strip() and (self.config["ha_token"] or "").strip()
                    and self._entities())

    def idle(self):
        self.hub.remove("ha.")
        self.hub.set_info("ha", None)

    def tick(self):
        ordered = self._entities()
        wanted = set(ordered)
        summaries = []
        errors = []
        for ent in ordered:
            try:
                st = http_json(_url(self.config, f"/api/states/{ent}"), headers=_headers(self.config))
            except Exception as e:  # noqa: BLE001
                errors.append(f"{ent}: {e}")
                log.warning("Home Assistant entity %s failed: %s", ent, e)
                continue
            state = str(st.get("state", ""))
            attrs = st.get("attributes") or {}
            domain = ent.split(".", 1)[0].lower() if "." in ent else ""
            name = str(attrs.get("friendly_name") or ent)
            unit = str(attrs.get("unit_of_measurement") or "")
            bright = None
            raw_b = attrs.get("brightness")
            if isinstance(raw_b, (int, float)):
                bright = max(0, min(100, int(round(float(raw_b) / 255.0 * 100))))
            on_val = ON_STATES.get(state.lower())
            summaries.append({
                "id": ent,
                "name": name,
                "state": state,
                "on": bool(on_val) if on_val is not None else None,
                "unit": unit,
                "domain": domain,
                "brightness": bright,
            })
            try:
                value, s_unit = float(state), unit
            except ValueError:
                if on_val is None:
                    continue                      # text states stay in hub.info["ha"] only
                value, s_unit = on_val, "bool"
            self.hub.set_value("ha." + ent, value, name, s_unit, "Home", "Home Assistant")
        for sid in [s for s in list(self.hub.sensors) if s.startswith("ha.") and s[3:] not in wanted]:
            self.hub.remove(sid)
        self.hub.set_info("ha", {"entities": summaries} if summaries else None)
        if not summaries and errors:
            raise RuntimeError("; ".join(errors[:2]))

    def failed(self, error):
        log.info("Home Assistant unavailable: %s", error)


def parse_step(arg):
    """'light.toggle light.office {"brightness": 120}' -> (service, entity, extra)"""
    service, _, rest = arg.strip().partition(" ")
    if not service:
        raise ValueError("missing service")
    rest = rest.strip()
    entity = None
    if rest and not rest.startswith("{"):
        entity, _, rest = rest.partition(" ")
        rest = rest.strip()
    extra = None
    if rest:
        extra = json.loads(rest)
        if not isinstance(extra, dict):
            raise ValueError("extra data must be a JSON object")
    return service, entity, extra
