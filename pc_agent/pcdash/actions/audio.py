"""Master volume via Core Audio (pycaw). Each thread must call com_init() once."""
import logging
import threading

log = logging.getLogger(__name__)
_tls = threading.local()


def com_init():
    if getattr(_tls, "com", False):
        return
    import comtypes
    comtypes.CoInitialize()
    _tls.com = True


def _endpoint():
    from pycaw.pycaw import AudioUtilities
    com_init()
    return AudioUtilities.GetSpeakers().EndpointVolume


def get_volume():
    """(percent, muted) of the default playback device, or (None, None)."""
    try:
        ev = _endpoint()
        return round(ev.GetMasterVolumeLevelScalar() * 100), bool(ev.GetMute())
    except Exception as e:  # noqa: BLE001 - no audio device, COM errors
        log.debug("volume: %s", e)
        return None, None


def set_volume(percent):
    ev = _endpoint()
    ev.SetMasterVolumeLevelScalar(max(0.0, min(1.0, float(percent) / 100.0)), None)
    if percent > 0 and ev.GetMute():
        ev.SetMute(0, None)


def set_mute(muted=None):
    """muted=None toggles."""
    ev = _endpoint()
    if muted is None:
        muted = not ev.GetMute()
    ev.SetMute(1 if muted else 0, None)
    return muted
