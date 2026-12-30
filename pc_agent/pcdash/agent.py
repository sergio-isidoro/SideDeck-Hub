"""Wires everything together: sensors, phone allowlist, actions and transports."""
import logging

from .actions.engine import ActionEngine
from .collector import Collector
from .devices import DeviceRegistry
from .hub import Hub, HubProvider
from .modes import ModeRules
from .profiles import ProfileWatcher
from .server import AgentServer

log = logging.getLogger(__name__)


class Agent:
    def __init__(self, config, on_change=None):
        self.config = config
        self.on_change = on_change or (lambda: None)
        self.collector = Collector(config["top_processes"])
        self.registry = DeviceRegistry(config, self._changed)
        self.actions = ActionEngine(config, self._actions_changed, on_delete=self._macro_deleted)
        self.server = AgentServer(config, self.collector, self.registry, self.actions, self._changed)
        self.collector.on_catalog.append(self.server.broadcast_catalog)
        self.profiles = ProfileWatcher(config, self.actions, self.server.set_profile)
        self.server.profile_for = self.profiles.current
        self.mode_rules = ModeRules(config, self.server)
        self._setup_integrations()

    def _setup_integrations(self):
        """Now playing, weather, calendar, Home Assistant, OBS, AI usage, local API, updates."""
        from . import web
        from .integrations.api import Api, new_token
        self.hub = Hub()
        self.collector.add_provider(HubProvider(self.hub))
        self.server.attach_hub(self.hub)
        from .layouts import Layouts
        self.server.layouts = Layouts(self.server)
        self.collector.history_on = bool(self.config["history"])
        from .alerts import AlertWatcher
        self.alerts = AlertWatcher(self.config, self.collector, self.hub, self.actions)
        self.actions.hub = self.hub
        if not self.config["api_token"]:
            self.config["api_token"] = new_token()
            self.config.save()
        self.api = Api(self.config, self.hub)
        web.api_handler = self.api.handle
        self.on_update = None                 # set by the desktop app: a newer version was found
        self.workers = []
        import os
        if os.environ.get("PCDASH_DEMO"):            # sample data instead of the real sources
            import threading
            from .sensors.demo import run_demo_info
            self._demo_stop = threading.Event()
            run_demo_info(self.hub, self._demo_stop)
            return
        for mod, cls in (("media", "MediaWorker"), ("weather", "WeatherWorker"), ("calendar_ics", "CalendarWorker"),
                         ("homeassistant", "HomeAssistantWorker"), ("obs", "ObsWorker"),
                         ("ai_usage", "AiUsageWorker"), ("updates", "UpdateWorker"), ("steam", "SteamWorker"),
                         ("pcinfo", "ClipboardWorker"), ("pcinfo", "RecentWorker"), ("pcinfo", "DesktopWorker"),
                         ("football", "FootballWorker"),
                         ("extra_widgets", "MixerWorker"), ("extra_widgets", "DevWorker"),
                         ("extra_widgets", "NotesWorker"), ("extra_widgets", "FeedWorker"),
                         ("extra_widgets", "TickerWorker")):
            try:
                module = __import__(f"pcdash.integrations.{mod}", fromlist=[cls])
                kw = {"on_new": lambda latest: self.on_update and self.on_update(latest)} if mod == "updates" else {}
                self.workers.append(getattr(module, cls)(self.config, self.hub, **kw))
            except Exception as e:  # noqa: BLE001 - e.g. the Windows media packages are missing
                log.warning("Integration %s unavailable: %s", mod, e)
        self.actions.workers = self.workers

    def integrations_changed(self):
        """Settings saved: restart the local API and refresh every source now."""
        self.api.stop()
        self.api.start()
        for w in self.workers:
            w.wake()

    def _changed(self):
        self.on_change()

    def _actions_changed(self):
        self.server.broadcast_actions()
        self.profiles.refresh()  # a profile may list a macro that was renamed
        self.on_change()

    def _macro_deleted(self, macro_id):
        self.profiles.drop_action(macro_id)

    def start(self):
        self.server.start()
        self.profiles.start()
        self.mode_rules.start()
        self.api.start()
        self.alerts.start()
        for w in self.workers:
            w.start()

    def stop(self):
        if getattr(self, "_demo_stop", None):
            self._demo_stop.set()
        for w in self.workers:
            w.stop()
        self.api.stop()
        self.alerts.stop()
        self.mode_rules.stop()
        self.profiles.stop()
        self.server.stop()
        self.collector.stop()
