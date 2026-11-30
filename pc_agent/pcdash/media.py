"""Pictures for the IMAGE widget, kept on this PC (CONFIG_DIR/media) and sent to the devices that show them.

A widget lists media ids ("3f9c0a1b2c3d4e5f.jpg"): the name is the start of the file's SHA-256, so the same
picture added twice is one file, and an id says nothing about where it came from. Pictures are made smaller
(at most MAX_SIDE px, JPEG, or PNG when they have transparency); an animated GIF or WebP stays as it is, up to
MAX_ANIM bytes. Browsers get them at /media/<id> (web.py); the app asks with {"type":"media","id"} and gets
them in pieces (server.py)."""
import hashlib
import io
import logging
import os
import re

from .config import CONFIG_DIR

log = logging.getLogger(__name__)

MEDIA_DIR = os.path.join(CONFIG_DIR, "media")
MAX_SIDE = 1600
MAX_ANIM = 8 * 1024 * 1024
MAX_FILE = 40 * 1024 * 1024          # a file larger than this isn't even read
ID_RE = re.compile(r"^[0-9a-f]{16}\.(jpg|png|gif|webp)$")
MIME = {"jpg": "image/jpeg", "png": "image/png", "gif": "image/gif", "webp": "image/webp"}
CHUNK = 32 * 1024                    # raw bytes per piece sent to the app (base64: about 43 KB a message)


def valid(media_id):
    return bool(media_id) and bool(ID_RE.match(str(media_id)))


def path_of(media_id):
    return os.path.join(MEDIA_DIR, media_id) if valid(media_id) else None


def read(media_id):
    """(bytes, mime) of a picture, or None"""
    p = path_of(media_id)
    if not p or not os.path.isfile(p):
        return None
    with open(p, "rb") as f:
        return f.read(), MIME[media_id.rsplit(".", 1)[1]]


def _store(data, ext):
    os.makedirs(MEDIA_DIR, exist_ok=True)
    media_id = hashlib.sha256(data).hexdigest()[:16] + "." + ext
    p = os.path.join(MEDIA_DIR, media_id)
    if not os.path.exists(p):
        with open(p + ".tmp", "wb") as f:
            f.write(data)
        os.replace(p + ".tmp", p)
    return media_id


def add_file(path):
    """Adds a picture from a file. Returns {"id", "w", "h", "anim", "size"}; raises ValueError with a reason."""
    from PIL import Image, ImageOps
    if os.path.getsize(path) > MAX_FILE:
        raise ValueError("too_big")
    with open(path, "rb") as f:
        raw = f.read()
    try:
        im = Image.open(io.BytesIO(raw))
        im.load()
    except Exception as e:  # noqa: BLE001
        raise ValueError("not_image") from e
    fmt = (im.format or "").upper()
    animated = bool(getattr(im, "is_animated", False)) and fmt in ("GIF", "WEBP")
    if animated:
        if len(raw) > MAX_ANIM:
            raise ValueError("anim_too_big")
        media_id = _store(raw, "gif" if fmt == "GIF" else "webp")
        return {"id": media_id, "w": im.width, "h": im.height, "anim": True, "size": len(raw)}
    im = ImageOps.exif_transpose(im)
    alpha = im.mode in ("RGBA", "LA") or (im.mode == "P" and "transparency" in im.info)
    im = im.convert("RGBA" if alpha else "RGB")
    im.thumbnail((MAX_SIDE, MAX_SIDE), Image.LANCZOS)
    out = io.BytesIO()
    if alpha:
        im.save(out, "PNG", optimize=True)
        ext = "png"
    else:
        im.save(out, "JPEG", quality=86, optimize=True, progressive=True)
        ext = "jpg"
    data = out.getvalue()
    media_id = _store(data, ext)
    return {"id": media_id, "w": im.width, "h": im.height, "anim": False, "size": len(data)}


def data_url(media_id):
    import base64
    got = read(media_id)
    if not got:
        return None
    data, mime = got
    return f"data:{mime};base64," + base64.b64encode(data).decode()


def chunks(media_id):
    """The pieces of a picture for the app: [{"type":"media","id","mime","i","n","data"}], or one with "error"."""
    import base64
    got = read(media_id)
    if not got:
        return [{"type": "media", "id": str(media_id)[:40], "error": "not_found"}]
    data, mime = got
    n = max(1, (len(data) + CHUNK - 1) // CHUNK)
    return [{"type": "media", "id": media_id, "mime": mime, "i": i, "n": n, "size": len(data),
             "data": base64.b64encode(data[i * CHUNK:(i + 1) * CHUNK]).decode()} for i in range(n)]
