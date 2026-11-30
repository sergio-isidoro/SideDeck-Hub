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
        raise RuntimeError("Home Assistant: falta o endereço nas definições")
    return base + path


def _headers(config):
    return {"Authorization": "Bearer " + (config["ha_token"] or "").strip()}


def call_service(config, service, entity=None, extra=None):
    """`light.toggle`, entity `light.office` -> POST /api/services/light/toggle."""
    domain, _, name = service.partition(".")
    if not domain or not name:
        raise ValueError("serviço inválido: use domínio.serviço, por exemplo light.toggle")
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

    def tick(self):
        wanted = set(self._entities())
        for ent in wanted:
            st = http_json(_url(self.config, f"/api/states/{ent}"), headers=_headers(self.config))
            state = str(st.get("state", ""))
            attrs = st.get("attributes") or {}
            try:
                value, unit = float(state), attrs.get("unit_of_measurement") or ""
            except ValueError:
                if state.lower() not in ON_STATES:
                    continue                      # text states (a song title...) are not numbers
                value, unit = ON_STATES[state.lower()], "bool"
            self.hub.set_value("ha." + ent, value, attrs.get("friendly_name") or ent, unit, "Home", "Home Assistant")
        for sid in [s for s in list(self.hub.sensors) if s.startswith("ha.") and s[3:] not in wanted]:
            self.hub.remove(sid)

    def failed(self, error):
        log.info("Home Assistant indisponível: %s", error)


def parse_step(arg):
    """'light.toggle light.office {"brightness": 120}' -> (service, entity, extra)"""
    service, _, rest = arg.strip().partition(" ")
    if not service:
        raise ValueError("falta o serviço")
    rest = rest.strip()
    entity = None
    if rest and not rest.startswith("{"):
        entity, _, rest = rest.partition(" ")
        rest = rest.strip()
    extra = None
    if rest:
        extra = json.loads(rest)
        if not isinstance(extra, dict):
            raise ValueError("os dados extra têm de ser um objeto JSON")
    return service, entity, extra
