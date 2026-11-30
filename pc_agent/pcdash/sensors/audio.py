"""Playback volume / mute, microphone mute, and live output / microphone levels."""
import time

from ..actions import audio
from .base import Provider, Sensor


class AudioProvider(Provider):
    name = "audio"

    def __init__(self):
        audio.com_init()
        self._cache = {}
        self._cache_t = 0.0
        self._meters, self._meters_t = {}, -1e9

    def sensors(self):
        return [
            Sensor("audio.volume", "s.volume", "%", "System", "g.audio", 0, 100),
            Sensor("audio.mute", "s.muted", "bool", "System", "g.audio", 0, 1),
            Sensor("audio.mic_mute", "s.mic_muted", "bool", "System", "g.audio", 0, 1),
            Sensor("audio.peak", "s.peak", "%", "System", "g.audio", 0, 100),
            # Windows only measures a microphone while some app is recording from it
            Sensor("audio.mic_level", "s.mic_level", "%", "System", "g.audio", 0, 100),
        ]

    def _meter_objects(self):
        """Peak meters of the default devices, re-fetched every 5 s in case the default changes."""
        now = time.monotonic()
        if now - self._meters_t > 5.0:
            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import AudioUtilities, IAudioMeterInformation
            meters = {}
            for key, get in (("audio.peak", AudioUtilities.GetSpeakers),
                             ("audio.mic_level", AudioUtilities.GetMicrophone)):
                try:
                    dev = get()
                    raw = getattr(dev, "_dev", dev)
                    iface = raw.Activate(IAudioMeterInformation._iid_, CLSCTX_ALL, None)
                    meters[key] = iface.QueryInterface(IAudioMeterInformation)
                except Exception:  # noqa: BLE001 - no such device
                    pass
            self._meters, self._meters_t = meters, now
        return self._meters

    def _mic_muted(self):
        from pycaw.pycaw import AudioUtilities
        mic = AudioUtilities.GetMicrophone()
        if mic is None:
            return None
        ev = getattr(mic, "EndpointVolume", None)
        return None if ev is None else bool(ev.GetMute())

    def read(self, ids):
        audio.com_init()  # sampler thread
        now = time.monotonic()
        if now - self._cache_t > 0.25:  # COM calls are cheap but no need for every 100 ms frame
            vol, mute = audio.get_volume()
            out = {}
            if vol is not None:
                out["audio.volume"] = float(vol)
                out["audio.mute"] = 1.0 if mute else 0.0
            if "audio.mic_mute" in ids:
                try:
                    m = self._mic_muted()
                    if m is not None:
                        out["audio.mic_mute"] = 1.0 if m else 0.0
                except Exception:  # noqa: BLE001
                    pass
            self._cache, self._cache_t = out, now
        out = {k: v for k, v in self._cache.items() if k in ids}
        if "audio.peak" in ids or "audio.mic_level" in ids:
            for key, meter in self._meter_objects().items():
                if key in ids:
                    try:
                        out[key] = round(meter.GetPeakValue() * 100.0, 1)
                    except Exception:  # noqa: BLE001
                        self._meters_t = -1e9
        return out
