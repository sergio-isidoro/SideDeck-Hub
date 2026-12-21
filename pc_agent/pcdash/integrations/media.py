"""Now playing: title, artist, album, cover, position and play state of the media that
Windows shows in its volume flyout (Spotify, browsers, the Media Player...), read from
the system media sessions (Windows.Media.Control). Sent as the "media" info block."""
import asyncio
import base64
import io
import logging
import time

from . import Worker

log = logging.getLogger(__name__)
ART_PX = 160


def _app_name(aumid):
    """'Spotify.exe' or 'SpotifyAB.SpotifyMusic_zpdnekdrzrea0!Spotify' -> 'Spotify'."""
    name = (aumid or "").split("!")[-1]
    name = name.rsplit("\\", 1)[-1]
    if name.lower().endswith(".exe"):
        name = name[:-4]
    if "." in name and "_" not in name:
        name = name.split(".")[-1]
    return name[:40]


class MediaWorker(Worker):
    name = "media"
    period = 1.0

    def __init__(self, config, hub):
        super().__init__(config, hub)
        self._loop = None
        self._manager = None
        self._art_key = None
        self._art = None
        self._art_try = 0

    def enabled(self):
        return bool(self.config["media_info"])

    def setup(self):
        self._loop = asyncio.new_event_loop()

    def teardown(self):
        if self._loop:
            self._loop.close()

    def idle(self):
        self.hub.set_info("media", None)

    def failed(self, error):
        self._manager = None

    def tick(self):
        data = self._loop.run_until_complete(self._read())
        self.hub.set_info("media", data)
        self._remember(data)

    def _remember(self, data):
        """The tracks played before this one (Windows' media sessions give no "next up"): the "queue" block."""
        hist = getattr(self, "_hist", None)
        if hist is None:
            hist = self._hist = []
        cur = (data["title"], data["artist"], data["app"]) if data else None
        if cur == getattr(self, "_cur", None):
            return
        prev, self._cur = getattr(self, "_cur", None), cur
        if prev:
            hist[:] = [{"title": prev[0], "artist": prev[1], "app": prev[2], "t": int(time.time() * 1000)}] +                 [x for x in hist if (x["title"], x["artist"]) not in (prev[:2], cur[:2] if cur else None)]
            del hist[10:]
        self.hub.set_info("queue", {"items": list(hist)})

    async def _read(self):
        from winrt.windows.media.control import \
            GlobalSystemMediaTransportControlsSessionManager as Manager
        if self._manager is None:
            self._manager = await Manager.request_async()
        session = self._manager.get_current_session()
        if session is None:
            return None
        props = await session.try_get_media_properties_async()
        info = session.get_playback_info()
        timeline = session.get_timeline_properties()
        status = int(info.playback_status) if info else 0      # 4 playing, 5 paused
        title = props.title or ""
        if not title:
            return None
        art_key = (title, props.artist, props.album_title)
        if art_key != self._art_key:
            self._art_key, self._art, self._art_try = art_key, None, 0
        # players often give the cover a moment after the title: try again a few times
        if self._art is None and self._art_try < 10 and (self._art_try < 3 or int(time.time()) % 5 == 0):
            self._art_try += 1
            self._art = await self._thumbnail(props.thumbnail)
        position = duration = None
        if timeline is not None:
            duration = timeline.end_time.total_seconds() if timeline.end_time else None
            position = timeline.position.total_seconds() if timeline.position else None
            # the position is only updated now and then: add the time since it was
            if position is not None and status == 4 and timeline.last_updated_time:
                try:
                    age = time.time() - timeline.last_updated_time.timestamp()
                    if 0 < age < 3600:
                        position += age
                except (OSError, ValueError, OverflowError):
                    pass
            if duration is not None and duration <= 0:
                duration = position = None
            elif duration is not None and position is not None:
                position = max(0.0, min(position, duration))
        return {"title": title[:200], "artist": (props.artist or "")[:200], "album": (props.album_title or "")[:200],
                "app": _app_name(session.source_app_user_model_id), "playing": status == 4,
                "position": round(position, 1) if position is not None else None,
                "duration": round(duration, 1) if duration is not None else None,
                "art": self._art, "t": int(time.time() * 1000)}

    async def _thumbnail(self, ref):
        """The cover as a small JPEG data URI, or None."""
        if ref is None:
            return None
        try:
            from PIL import Image
            from winrt.windows.storage.streams import Buffer, InputStreamOptions
            stream = await ref.open_read_async()
            size = int(stream.size)
            if not size or size > 8_000_000:
                return None
            buf = Buffer(size)
            got = await stream.read_async(buf, size, InputStreamOptions.READ_AHEAD)
            from winrt.windows.storage.streams import DataReader
            reader = DataReader.from_buffer(got)
            data = bytearray(got.length)
            reader.read_bytes(data)
            data = bytes(data)
            im = Image.open(io.BytesIO(data)).convert("RGB")
            im.thumbnail((ART_PX, ART_PX))
            out = io.BytesIO()
            im.save(out, "JPEG", quality=80)
            return "data:image/jpeg;base64," + base64.b64encode(out.getvalue()).decode()
        except Exception as e:  # noqa: BLE001
            log.debug("media: unreadable cover art: %s", e)
            return None
