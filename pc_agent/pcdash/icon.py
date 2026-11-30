"""Tray / window icon drawn at runtime, colored by connection state."""
from PIL import Image, ImageDraw

COLORS = {
    "connected": (34, 197, 94),
    "listening": (59, 130, 246),
    "starting": (156, 163, 175),
    "stopped": (156, 163, 175),
    "error": (239, 68, 68),
}


def make_icon(state="listening", size=64):
    accent = COLORS.get(state, COLORS["stopped"])
    img = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    s = size / 64
    d.rounded_rectangle([2 * s, 2 * s, 62 * s, 62 * s], radius=12 * s, fill=(24, 27, 34, 255))
    bars = [(12, 34), (26, 20), (40, 28)]
    for x, top in bars:
        d.rounded_rectangle([x * s, top * s, (x + 10) * s, 52 * s], radius=3 * s, fill=accent + (255,))
    d.ellipse([46 * s, 6 * s, 58 * s, 18 * s], fill=accent + (255,))
    return img


def save_ico(path):
    make_icon("listening", 256).save(path, sizes=[(16, 16), (24, 24), (32, 32), (48, 48), (64, 64), (256, 256)])
