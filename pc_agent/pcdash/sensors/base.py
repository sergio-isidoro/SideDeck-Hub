from dataclasses import dataclass
from typing import Any, Dict, Iterable, List, Optional


@dataclass
class Sensor:
    id: str
    name: Any          # text, a key of i18n.STR, or a function of the language (see i18n.text)
    unit: str          # %, °C, MHz, W, V, RPM, B, B/s, MB, GB, Mbps, s, "" ...
    cat: str           # CPU, RAM, GPU, Disk, Network, Board, System
    group: Any         # hardware / device name shown as a sub-header in the app (same forms as name)
    min: Optional[float] = None
    max: Optional[float] = None

    def to_dict(self, lang=None):
        """The sensor as sent to phones and the desktop UI, with names in `lang` (None = the PC's)."""
        from ..i18n import text
        d = {"id": self.id, "name": text(self.name, lang), "unit": self.unit, "cat": self.cat,
             "group": text(self.group, lang), "min": self.min, "max": self.max}
        return {k: v for k, v in d.items() if v is not None}


class Provider:
    """A source of sensors. read() is only ever called from the sampler thread.

    A provider whose sensors can change while running (drives plugged in later)
    also has refresh(): called every few seconds from another thread, it returns
    True when sensors() changed."""

    name = "provider"

    def sensors(self) -> List[Sensor]:
        raise NotImplementedError

    def read(self, ids: Iterable[str]) -> Dict[str, float]:
        raise NotImplementedError

    def close(self):
        pass
