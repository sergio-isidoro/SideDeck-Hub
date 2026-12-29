"""Generates a fast, polished 1080p demo video (MP4) and animated preview (GIF)
for SideDeck Hub using the screenshots in docs/screenshots/.

    .venv\\Scripts\\python pc_agent\\tools\\make_demo_video.py --ffmpeg <path-to-ffmpeg>

Outputs:
    docs/video/sidedeck_hub_demo.mp4
    docs/video/demo-preview.gif
"""
import argparse
import math
import os
import shutil
import subprocess
import sys
import time

from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
SHOTS = os.path.join(ROOT, "docs", "screenshots")
OUT_DIR = os.path.join(ROOT, "docs", "video")
MP4_OUT = os.path.join(OUT_DIR, "sidedeck_hub_demo.mp4")
GIF_OUT = os.path.join(OUT_DIR, "demo-preview.gif")

W, H = 1920, 1080
FPS = 30
TRANS_S = 0.35

# Color palette (matches SideDeck Hub dark UI)
BG_HEX = (9, 13, 20)
BLUE = (79, 140, 255)
GREEN = (34, 197, 94)
PURPLE = (167, 139, 250)
ORANGE = (249, 115, 22)
CYAN = (34, 211, 238)
AMBER = (245, 158, 11)
TEXT = (241, 245, 249)
MUTED = (148, 163, 184)
SURFACE = (18, 24, 36)
BORDER = (51, 65, 85)

FONT_DIR = r"C:\Windows\Fonts"


def _font(name, size):
    path = os.path.join(FONT_DIR, name)
    if not os.path.exists(path):
        path = os.path.join(FONT_DIR, "arial.ttf")
    return ImageFont.truetype(path, size)


F_HERO = _font("segoeuib.ttf", 78)
F_TITLE = _font("segoeuib.ttf", 46)
F_SUB = _font("segoeui.ttf", 26)
F_BADGE = _font("consolab.ttf", 18)
F_CHIP = _font("segoeuib.ttf", 19)
F_TINY = _font("segoeuib.ttf", 16)
F_URL = _font("consolab.ttf", 28)
F_OUTRO_SUB = _font("segoeui.ttf", 30)


def ease_out_cubic(t):
    t = max(0.0, min(1.0, t))
    return 1.0 - (1.0 - t) ** 3


def ease_in_out(t):
    t = max(0.0, min(1.0, t))
    return t * t * (3.0 - 2.0 * t)


def make_glow(diameter, color, peak_alpha=68):
    """Pre-renders a soft radial glow RGBA sprite."""
    s = Image.new("RGBA", (diameter, diameter), (0, 0, 0, 0))
    d = ImageDraw.Draw(s)
    r = diameter // 2
    steps = 36
    for i in range(steps, 0, -1):
        frac = i / steps
        a = int(peak_alpha * (1.0 - frac) ** 2.2)
        if a <= 0:
            continue
        rad = int(r * frac)
        d.ellipse((r - rad, r - rad, r + rad, r + rad), fill=(*color, a))
    return s


def make_base_bg():
    """Subtle dark canvas with faint dot grid."""
    bg = Image.new("RGBA", (W, H), (*BG_HEX, 255))
    d = ImageDraw.Draw(bg)
    step = 48
    dot_col = (148, 163, 184, 18)
    for y in range(step // 2, H, step):
        for x in range(step // 2, W, step):
            d.ellipse((x - 1, y - 1, x + 1, y + 1), fill=dot_col)
    return bg


BASE_BG = make_base_bg()
GLOW_CACHE = {
    "blue": make_glow(920, BLUE, 54),
    "green": make_glow(860, GREEN, 46),
    "purple": make_glow(880, PURPLE, 50),
    "orange": make_glow(820, ORANGE, 44),
    "cyan": make_glow(840, CYAN, 44),
    "amber": make_glow(880, AMBER, 44),
}


def load_shot(filename, crop=None):
    im = Image.open(os.path.join(SHOTS, filename)).convert("RGBA")
    if crop is not None:
        im = im.crop(crop)
    return im


def fit_size(src_w, src_h, max_w, max_h):
    scale = min(max_w / src_w, max_h / src_h)
    return int(round(src_w * scale)), int(round(src_h * scale))


def make_device_card(
    im,
    max_w,
    max_h,
    *,
    kind="window",
    radius=22,
    border_color=(71, 85, 105, 185),
    shadow_pad=40,
    shadow_alpha=135,
    accent=None,
    label=None,
):
    """Wraps a screenshot inside a sleek rounded mockup with soft drop shadow."""
    bezel = 12 if kind == "phone" else 0
    chrome_top = 0
    if kind == "phone":
        chrome_top = 0
    elif kind == "browser":
        chrome_top = 34

    inner_max_w = max_w - bezel * 2
    inner_max_h = max_h - bezel * 2 - chrome_top
    sw, sh = fit_size(im.width, im.height, inner_max_w, inner_max_h)
    shot = im.resize((sw, sh), Image.Resampling.LANCZOS)

    cw = sw + bezel * 2
    ch = sh + bezel * 2 + chrome_top
    total_w = cw + shadow_pad * 2
    total_h = ch + shadow_pad * 2

    canvas = Image.new("RGBA", (total_w, total_h), (0, 0, 0, 0))

    # Drop shadow
    sh_layer = Image.new("RGBA", (total_w, total_h), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sh_layer)
    sd.rounded_rectangle(
        (shadow_pad, shadow_pad + 14, shadow_pad + cw, shadow_pad + ch + 14),
        radius=radius + bezel // 2,
        fill=(0, 0, 0, shadow_alpha),
    )
    sh_layer = sh_layer.filter(ImageFilter.GaussianBlur(22))
    canvas.alpha_composite(sh_layer)

    # Outer accent rim glow if requested
    if accent is not None:
        rim = Image.new("RGBA", (total_w, total_h), (0, 0, 0, 0))
        rd = ImageDraw.Draw(rim)
        rd.rounded_rectangle(
            (shadow_pad - 2, shadow_pad - 2, shadow_pad + cw + 2, shadow_pad + ch + 2),
            radius=radius + bezel // 2 + 2,
            outline=(*accent, 90),
            width=4,
        )
        rim = rim.filter(ImageFilter.GaussianBlur(8))
        canvas.alpha_composite(rim)

    # Body frame
    body = ImageDraw.Draw(canvas)
    frame_fill = (10, 12, 18, 255) if kind == "phone" else (14, 19, 28, 255)
    body.rounded_rectangle(
        (shadow_pad, shadow_pad, shadow_pad + cw, shadow_pad + ch),
        radius=radius + bezel // 2,
        fill=frame_fill,
        outline=border_color,
        width=2,
    )

    # Browser chrome bar
    if kind == "browser":
        bx, by = shadow_pad + 14, shadow_pad + 17
        for i, col in enumerate(((239, 68, 68, 210), (245, 158, 11, 210), (34, 197, 94, 210))):
            body.ellipse((bx + i * 18, by - 5, bx + i * 18 + 10, by + 5), fill=col)
        bar_x0 = shadow_pad + 82
        bar_x1 = shadow_pad + cw - 18
        body.rounded_rectangle(
            (bar_x0, shadow_pad + 7, bar_x1, shadow_pad + 27),
            radius=8,
            fill=(24, 32, 48, 255),
            outline=(51, 65, 85, 120),
            width=1,
        )
        if label:
            body.text((bar_x0 + 12, shadow_pad + 8), label, font=F_TINY, fill=(148, 163, 184, 220))

    # Rounded mask for screenshot
    mask = Image.new("L", (sw, sh), 0)
    md = ImageDraw.Draw(mask)
    inner_r = max(6, radius - 4) if kind in ("phone", "card") else radius
    md.rounded_rectangle((0, 0, sw - 1, sh - 1), radius=inner_r, fill=255)
    px = shadow_pad + bezel
    py = shadow_pad + bezel + chrome_top
    if kind == "browser":
        # Flatten top corners to meet chrome bar cleanly
        md.rectangle((0, 0, sw - 1, inner_r), fill=255)
    canvas.paste(shot, (px, py), mask)

    # Subtle inner border highlight over screenshot
    body.rounded_rectangle(
        (shadow_pad, shadow_pad, shadow_pad + cw, shadow_pad + ch),
        radius=radius + bezel // 2,
        outline=border_color,
        width=2,
    )

    # Subtle camera dot on left bezel for landscape phone mockup
    if kind == "phone":
        cx = shadow_pad + bezel // 2
        cy = shadow_pad + ch // 2
        body.ellipse((cx - 3, cy - 3, cx + 3, cy + 3), fill=(30, 41, 59, 255))

    return canvas


def paste_centered(dst, sprite, cx, cy, scale=1.0, alpha=1.0):
    """Composites an RGBA sprite centered at (cx, cy) with optional uniform scale and alpha."""
    if alpha <= 0.005:
        return
    src = sprite
    if abs(scale - 1.0) > 0.003:
        nw = max(1, int(round(sprite.width * scale)))
        nh = max(1, int(round(sprite.height * scale)))
        src = sprite.resize((nw, nh), Image.Resampling.BILINEAR)
    if alpha < 0.995:
        r, g, b, a = src.split()
        a = a.point(lambda p: int(p * alpha))
        src = Image.merge("RGBA", (r, g, b, a))
    x = int(round(cx - src.width / 2))
    y = int(round(cy - src.height / 2))
    dst.alpha_composite(src, (x, y))


def draw_header(layer, badge_text, badge_color, title, chips):
    """Renders crisp header badge, headline, and feature chips onto an RGBA layer."""
    df = ImageDraw.Draw(layer)
    x = 84
    y = 44

    # Badge pill
    bb = df.textbbox((0, 0), badge_text, font=F_BADGE)
    bw = (bb[2] - bb[0]) + 44
    bh = 34
    df.rounded_rectangle(
        (x, y, x + bw, y + bh),
        radius=17,
        fill=(*badge_color, 34),
        outline=(*badge_color, 185),
        width=2,
    )
    df.ellipse((x + 13, y + 13, x + 21, y + 21), fill=(*badge_color, 255))
    df.text((x + 30, y + 7), badge_text, font=F_BADGE, fill=(*badge_color, 255))

    # Headline
    df.text((x, y + 44), title, font=F_TITLE, fill=(*TEXT, 255))

    # Chips row
    cx = x
    cy = y + 108
    for chip in chips:
        cb = df.textbbox((0, 0), chip, font=F_CHIP)
        cw = (cb[2] - cb[0]) + 28
        ch = 34
        df.rounded_rectangle(
            (cx, cy, cx + cw, cy + ch),
            radius=17,
            fill=(24, 32, 48, 225),
            outline=(71, 85, 105, 150),
            width=1,
        )
        df.text((cx + 14, cy + 4), chip, font=F_CHIP, fill=(226, 232, 240, 255))
        cx += cw + 12


def make_header_sprite(badge_text, badge_color, title, chips):
    s = Image.new("RGBA", (W, 220), (0, 0, 0, 0))
    draw_header(s, badge_text, badge_color, title, chips)
    return s


def make_brand_icon(size=108):
    """SideDeck Hub bar-chart icon matching the desktop app logo."""
    s = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(s)
    r = size // 4
    d.rounded_rectangle((0, 0, size - 1, size - 1), radius=r, fill=(37, 99, 235, 255))
    # Subtle inner highlight
    d.rounded_rectangle((2, 2, size - 3, size - 3), radius=r - 2, outline=(147, 197, 253, 110), width=2)
    bw = int(size * 0.12)
    gap = int(size * 0.10)
    total_bw = bw * 3 + gap * 2
    x0 = (size - total_bw) // 2
    base_y = int(size * 0.76)
    heights = [0.24, 0.50, 0.36]
    for i, hf in enumerate(heights):
        bx = x0 + i * (bw + gap)
        bh = int(size * hf)
        d.rounded_rectangle((bx, base_y - bh, bx + bw, base_y), radius=bw // 2, fill=(255, 255, 255, 255))
    return s


def make_bg_frame(glow_specs, drift):
    bg = BASE_BG.copy()
    for name, gx, gy, phase in glow_specs:
        ox = int(math.sin(drift * 0.7 + phase) * 32)
        oy = int(math.cos(drift * 0.55 + phase) * 20)
        g = GLOW_CACHE[name]
        bg.alpha_composite(g, (gx - g.width // 2 + ox, gy - g.height // 2 + oy))
    return bg


def draw_progress_bar(canvas, progress, color=BLUE):
    """Thin glowing bottom progress bar."""
    d = ImageDraw.Draw(canvas)
    bh = 6
    y0 = H - bh
    d.rectangle((0, y0, W, H), fill=(30, 41, 59, 170))
    pw = max(0, int(round(W * max(0.0, min(1.0, progress)))))
    if pw > 0:
        d.rectangle((0, y0, pw, H), fill=(*color, 255))
        head_x = max(0, pw - 10)
        d.rectangle((head_x, y0, pw, H), fill=(255, 255, 255, 220))


def build_assets():
    """Pre-renders all device mockups and headers once."""
    print("Preparing mockups and headers...")
    a = {}

    # Headers
    a["h_sensors"] = make_header_sprite(
        "ANDROID APP",
        GREEN,
        "Real-Time Telemetry & Live FPS",
        ["CPU & GPU Temps", "Clocks & Power", "233 FPS (PresentMon)", "Auto-Hiding Top Bar"],
    )
    a["h_control"] = make_header_sprite(
        "CONTROL & MACROS",
        PURPLE,
        "One-Tap Stream Deck Control",
        ["Media & Volume", "Hotkeys & PowerShell", "OBS & Home Assistant"],
    )
    a["h_editor"] = make_header_sprite(
        "PC AGENT",
        BLUE,
        "Visual Drag-and-Drop Dashboard Editor",
        ["Portrait & Landscape Preview", "Custom Colors", "Instant Sync"],
    )
    a["h_auto"] = make_header_sprite(
        "AUTOMATION",
        ORANGE,
        "Auto-Switch Modes, App Profiles & Alerts",
        ["Game Launch Rules", "Per-App Profiles", "Temperature Alerts"],
    )
    a["h_web"] = make_header_sprite(
        "WEB DASHBOARD",
        CYAN,
        "Any Browser on Your LAN — Zero Install",
        ["Enabled by Default", "Instant Wi-Fi QR Pairing", "Tablets, iOS & Desktops"],
    )
    a["h_ai"] = make_header_sprite(
        "INTEGRATIONS & WIDGETS",
        AMBER,
        "Claude Code, Codex & Daily Tools",
        ["Remote Allow/Deny Prompts", "Clipboard & Recent Files", "Calendar, Timer & Football"],
    )

    # Mockups: Hero
    a["hero_pc"] = make_device_card(load_shot("pc-overview.png"), 820, 590, kind="window", radius=18, accent=BLUE)
    a["hero_phone"] = make_device_card(load_shot("app-dashboard.png"), 790, 400, kind="phone", radius=26, accent=GREEN)

    # Mockups: Scene 2 (Android sensors)
    a["app_dash"] = make_device_card(load_shot("app-dashboard.png"), 1580, 740, kind="phone", radius=32, accent=BLUE)
    a["app_game"] = make_device_card(load_shot("app-gaming.png"), 1580, 740, kind="phone", radius=32, accent=GREEN)
    a["app_modes"] = make_device_card(load_shot("app-modes.png"), 1580, 740, kind="phone", radius=32, accent=CYAN)

    # Mockups: Scene 3 (Control & Macros)
    a["ctrl_phone"] = make_device_card(load_shot("app-control.png"), 980, 460, kind="phone", radius=28, accent=PURPLE)
    a["ctrl_pc"] = make_device_card(load_shot("pc-actions.png"), 830, 670, kind="window", radius=18, accent=BLUE)

    # Mockups: Scene 4 (Editor)
    a["pc_editor"] = make_device_card(load_shot("pc-editor.png"), 1480, 780, kind="window", radius=18, accent=BLUE)
    a["pc_gallery"] = make_device_card(load_shot("pc-editor-gallery.png"), 1480, 780, kind="window", radius=18, accent=PURPLE)

    # Mockups: Scene 5 (Automation)
    a["pc_modes"] = make_device_card(load_shot("pc-modes.png"), 1260, 920, kind="window", radius=18, accent=ORANGE)

    # Mockups: Scene 6 (Web & QR)
    a["web_tablet"] = make_device_card(
        load_shot("web-tablet.png"), 1260, 780, kind="browser", radius=16, accent=CYAN, label="http://sidedeck.local"
    )
    # Tightly crop centered QR pairing modal from pc-pair.png (1280x1000)
    a["pc_pair"] = make_device_card(
        load_shot("pc-pair.png", crop=(405, 252, 875, 748)),
        480,
        520,
        kind="card",
        radius=22,
        accent=GREEN,
    )

    # Mockups: Scene 7 (AI & Productivity)
    a["web_ask"] = make_device_card(
        load_shot("web-ask.png"), 1040, 680, kind="browser", radius=16, accent=AMBER, label="http://sidedeck.local · Claude Code"
    )
    a["web_ai"] = make_device_card(
        load_shot("web-tablet-ai.png"), 760, 520, kind="browser", radius=16, accent=PURPLE, label="AI coding mode"
    )
    a["web_pc"] = make_device_card(
        load_shot("web-tablet-pc.png"), 760, 520, kind="browser", radius=16, accent=GREEN, label="Widgets & Tools"
    )

    # Hero text overlay sprite
    hero_txt = Image.new("RGBA", (W, 310), (0, 0, 0, 0))
    hd = ImageDraw.Draw(hero_txt)
    badge = "v1.1.1  ·  OPEN-SOURCE  ·  100% LOCAL"
    bb = hd.textbbox((0, 0), badge, font=F_BADGE)
    bw = (bb[2] - bb[0]) + 44
    bx = (W - bw) // 2
    by = 34
    hd.rounded_rectangle((bx, by, bx + bw, by + 34), radius=17, fill=(*BLUE, 38), outline=(*BLUE, 195), width=2)
    hd.ellipse((bx + 14, by + 13, bx + 22, by + 21), fill=(*GREEN, 255))
    hd.text((bx + 30, by + 7), badge, font=F_BADGE, fill=(191, 219, 254, 255))

    icon = make_brand_icon(74)
    tb = hd.textbbox((0, 0), "SideDeck Hub", font=F_HERO)
    tw = tb[2] - tb[0]
    row_w = 74 + 22 + tw
    rx = (W - row_w) // 2
    hero_txt.alpha_composite(icon, (rx, 92))
    hd.text((rx + 96, 82), "SideDeck Hub", font=F_HERO, fill=(*TEXT, 255))

    sub = "Turn your Android phone or any browser into a live Windows PC monitor & Stream Deck"
    sb = hd.textbbox((0, 0), sub, font=F_SUB)
    hd.text(((W - (sb[2] - sb[0])) // 2, 188), sub, font=F_SUB, fill=(203, 213, 225, 255))
    a["hero_txt"] = hero_txt

    # Outro card sprite
    outro = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    od = ImageDraw.Draw(outro)
    card_w, card_h = 1180, 620
    cx0, cy0 = (W - card_w) // 2, (H - card_h) // 2
    # Shadow
    osh = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    osd = ImageDraw.Draw(osh)
    osd.rounded_rectangle((cx0, cy0 + 18, cx0 + card_w, cy0 + card_h + 18), radius=34, fill=(0, 0, 0, 145))
    osh = osh.filter(ImageFilter.GaussianBlur(28))
    outro.alpha_composite(osh)

    od.rounded_rectangle(
        (cx0, cy0, cx0 + card_w, cy0 + card_h),
        radius=34,
        fill=(15, 21, 33, 238),
        outline=(79, 140, 255, 130),
        width=2,
    )
    big_icon = make_brand_icon(118)
    outro.alpha_composite(big_icon, ((W - 118) // 2, cy0 + 62))

    bt = "SideDeck Hub"
    btb = od.textbbox((0, 0), bt, font=F_HERO)
    od.text(((W - (btb[2] - btb[0])) // 2, cy0 + 196), bt, font=F_HERO, fill=(*TEXT, 255))

    osub = "Free  ·  MIT Open-Source  ·  No Cloud  ·  No Account"
    osb = od.textbbox((0, 0), osub, font=F_OUTRO_SUB)
    od.text(((W - (osb[2] - osb[0])) // 2, cy0 + 300), osub, font=F_OUTRO_SUB, fill=(203, 213, 225, 255))

    pills = ["Windows .exe", "Android .apk", "Web Dashboard", "6 Languages", "Self-Updater"]
    pill_colors = [BLUE, GREEN, CYAN, PURPLE, ORANGE]
    widths = []
    for p in pills:
        pb = od.textbbox((0, 0), p, font=F_CHIP)
        widths.append((pb[2] - pb[0]) + 36)
    total_pw = sum(widths) + 14 * (len(pills) - 1)
    px = (W - total_pw) // 2
    py = cy0 + 382
    for p, pw, col in zip(pills, widths, pill_colors):
        od.rounded_rectangle((px, py, px + pw, py + 44), radius=22, fill=(*col, 32), outline=(*col, 175), width=2)
        pb = od.textbbox((0, 0), p, font=F_CHIP)
        od.text((px + (pw - (pb[2] - pb[0])) // 2, py + 8), p, font=F_CHIP, fill=(241, 245, 249, 255))
        px += pw + 14

    url = "github.com/sergio-isidoro/SideDeck-Hub"
    ub = od.textbbox((0, 0), url, font=F_URL)
    uw = (ub[2] - ub[0]) + 54
    ux = (W - uw) // 2
    uy = cy0 + 482
    od.rounded_rectangle((ux, uy, ux + uw, uy + 58), radius=29, fill=(37, 99, 235, 245))
    od.text((ux + 27, uy + 14), url, font=F_URL, fill=(255, 255, 255, 255))
    a["outro"] = outro

    return a


# ------------------------------------------------------------------ Scenes

def render_scene_hero(a, t, dur, gtime):
    img = make_bg_frame([("blue", 480, 320, 0.0), ("green", 1480, 740, 1.2), ("purple", 980, 140, 2.4)], gtime)
    e = ease_out_cubic(min(1.0, t / 0.7))
    e2 = ease_out_cubic(min(1.0, max(0.0, (t - 0.12) / 0.75)))
    drift = t / max(dur, 0.01)

    # PC Overview (left)
    paste_centered(img, a["hero_pc"], 490 - int((1 - e) * 55), 638 + int((1 - e) * 26), scale=0.97 + 0.03 * drift, alpha=e)
    # Android App (right)
    paste_centered(img, a["hero_phone"], 1445 + int((1 - e2) * 55), 638 + int((1 - e2) * 32), scale=0.97 + 0.03 * drift, alpha=e2)

    # Animated connection link drawn ON TOP between PC Agent and Android App
    if t > 0.25:
        conn_a = ease_out_cubic(min(1.0, (t - 0.25) / 0.45))
        ov = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        d = ImageDraw.Draw(ov)
        p0 = (915, 638)
        p1 = (1035, 638)
        d.line([p0, p1], fill=(*CYAN, int(200 * conn_a)), width=4)
        # Endpoint dots
        d.ellipse((p0[0] - 5, p0[1] - 5, p0[0] + 5, p0[1] + 5), fill=(*BLUE, int(240 * conn_a)))
        d.ellipse((p1[0] - 5, p1[1] - 5, p1[0] + 5, p1[1] + 5), fill=(*GREEN, int(240 * conn_a)))
        # Moving pulse dot
        pulse = (t * 1.35) % 1.0
        dot_x = int(p0[0] + (p1[0] - p0[0]) * pulse)
        d.ellipse((dot_x - 7, 631, dot_x + 7, 645), fill=(255, 255, 255, int(245 * conn_a)))
        badge = "Wi-Fi · BT"
        bb = d.textbbox((0, 0), badge, font=F_TINY)
        bw = (bb[2] - bb[0]) + 24
        bx = 975 - bw // 2
        d.rounded_rectangle(
            (bx, 592, bx + bw, 622),
            radius=15,
            fill=(14, 22, 36, int(245 * conn_a)),
            outline=(*CYAN, int(210 * conn_a)),
            width=2,
        )
        d.text((bx + 12, 597), badge, font=F_TINY, fill=(*CYAN, int(255 * conn_a)))
        img.alpha_composite(ov)

    # Hero title top
    paste_centered(img, a["hero_txt"], W // 2, 160 - int((1 - e) * 24), scale=1.0, alpha=e)
    return img


def render_scene_sensors(a, t, dur, gtime):
    img = make_bg_frame([("green", 1420, 620, 0.5), ("blue", 420, 580, 2.0)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_sensors"], (0, int((1 - eh) * -18)))

    # Transition smoothly: app_dash (0.0-1.25) -> app_game (1.15-2.55) -> app_modes (2.45-3.5)
    drift = t / max(dur, 0.01)
    scale = 0.96 + 0.045 * drift
    cy = 635

    def seg_alpha(start, end):
        fi = 0.25
        fo = 0.28
        a_in = 1.0 if start == 0 else ease_in_out((t - start) / fi)
        a_out = 1.0 if end >= dur else 1.0 - ease_in_out((t - (end - fo)) / fo)
        return max(0.0, min(1.0, min(a_in, a_out)))

    paste_centered(img, a["app_dash"], W // 2, cy, scale=scale, alpha=seg_alpha(0.0, 1.35))
    paste_centered(img, a["app_game"], W // 2, cy, scale=scale, alpha=seg_alpha(1.07, 2.55))
    paste_centered(img, a["app_modes"], W // 2, cy, scale=scale, alpha=seg_alpha(2.27, dur + 0.1))
    return img


def render_scene_control(a, t, dur, gtime):
    img = make_bg_frame([("purple", 520, 640, 0.8), ("blue", 1420, 560, 2.3)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_control"], (0, int((1 - eh) * -18)))

    e1 = ease_out_cubic(min(1.0, t / 0.55))
    e2 = ease_out_cubic(min(1.0, max(0.0, (t - 0.14) / 0.6)))
    drift = t / max(dur, 0.01)

    paste_centered(img, a["ctrl_pc"], 1405 + int((1 - e2) * 55), 620, scale=0.98 + 0.025 * drift, alpha=e2)
    paste_centered(img, a["ctrl_phone"], 555 - int((1 - e1) * 55), 630, scale=0.98 + 0.03 * drift, alpha=e1)
    return img


def render_scene_editor(a, t, dur, gtime):
    img = make_bg_frame([("blue", 960, 560, 1.0), ("purple", 1500, 360, 2.5)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_editor"], (0, int((1 - eh) * -18)))

    drift = t / max(dur, 0.01)
    scale = 0.96 + 0.04 * drift
    cy = 626
    swap = ease_in_out((t - 1.75) / 0.38)
    paste_centered(img, a["pc_editor"], W // 2, cy, scale=scale, alpha=1.0 - swap)
    paste_centered(img, a["pc_gallery"], W // 2, cy, scale=scale, alpha=swap)
    return img


def render_scene_auto(a, t, dur, gtime):
    img = make_bg_frame([("orange", 1360, 620, 0.2), ("blue", 520, 520, 1.9)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_auto"], (0, int((1 - eh) * -18)))

    e = ease_out_cubic(min(1.0, t / 0.55))
    drift = ease_in_out(t / max(dur, 0.01))
    # Gentle vertical pan so rules, app profiles, and alerts are all spotlighted
    cy = 668 - int(drift * 88)
    paste_centered(img, a["pc_modes"], W // 2, cy + int((1 - e) * 30), scale=0.97 + 0.045 * drift, alpha=e)
    return img


def render_scene_web(a, t, dur, gtime):
    img = make_bg_frame([("cyan", 620, 620, 1.4), ("green", 1480, 600, 0.4)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_web"], (0, int((1 - eh) * -18)))

    e1 = ease_out_cubic(min(1.0, t / 0.55))
    e2 = ease_out_cubic(min(1.0, max(0.0, (t - 0.18) / 0.55)))
    drift = t / max(dur, 0.01)

    paste_centered(img, a["web_tablet"], 740 - int((1 - e1) * 50), 628, scale=0.97 + 0.03 * drift, alpha=e1)
    paste_centered(img, a["pc_pair"], 1530 + int((1 - e2) * 50), 628 + int((1 - e2) * 28), scale=0.98 + 0.03 * drift, alpha=e2)
    return img


def render_scene_ai(a, t, dur, gtime):
    img = make_bg_frame([("amber", 620, 560, 0.7), ("purple", 1420, 420, 1.8), ("green", 1420, 820, 3.0)], gtime)
    eh = ease_out_cubic(min(1.0, t / 0.45))
    img.alpha_composite(a["h_ai"], (0, int((1 - eh) * -18)))

    e1 = ease_out_cubic(min(1.0, t / 0.5))
    e2 = ease_out_cubic(min(1.0, max(0.0, (t - 0.12) / 0.5)))
    e3 = ease_out_cubic(min(1.0, max(0.0, (t - 0.24) / 0.5)))
    drift = t / max(dur, 0.01)

    paste_centered(img, a["web_ask"], 585 - int((1 - e1) * 50), 620, scale=0.96 + 0.03 * drift, alpha=e1)
    paste_centered(img, a["web_ai"], 1465 + int((1 - e2) * 50), 400, scale=0.77 + 0.025 * drift, alpha=e2)
    paste_centered(img, a["web_pc"], 1465 + int((1 - e3) * 50), 825, scale=0.77 + 0.025 * drift, alpha=e3)
    return img


def render_scene_outro(a, t, dur, gtime):
    img = make_bg_frame([("blue", 540, 360, 0.0), ("purple", 1360, 720, 1.5), ("green", 960, 200, 2.8)], gtime)
    e = ease_out_cubic(min(1.0, t / 0.6))
    paste_centered(img, a["outro"], W // 2, H // 2 + int((1 - e) * 28), scale=0.96 + 0.04 * e, alpha=e)
    return img


SCENES = [
    ("hero", 3.0, BLUE, render_scene_hero),
    ("sensors", 3.5, GREEN, render_scene_sensors),
    ("control", 3.0, PURPLE, render_scene_control),
    ("editor", 3.5, BLUE, render_scene_editor),
    ("auto", 3.0, ORANGE, render_scene_auto),
    ("web", 3.0, CYAN, render_scene_web),
    ("ai", 3.0, AMBER, render_scene_ai),
    ("outro", 2.5, BLUE, render_scene_outro),
]


def encode_mp4(ffmpeg, assets, preview_dir=None, crf=21):
    os.makedirs(OUT_DIR, exist_ok=True)
    total_dur = sum(s[1] for s in SCENES)
    total_frames = int(round(total_dur * FPS))
    starts = []
    acc = 0.0
    for _, dur, _, _ in SCENES:
        starts.append(acc)
        acc += dur

    preview_targets = {
        "hero": 1.6,
        "web": 1.5,
        "ai": 1.4,
        "outro": 1.4,
    }
    saved_previews = set()

    cmd = [
        ffmpeg, "-y",
        "-f", "rawvideo",
        "-vcodec", "rawvideo",
        "-pix_fmt", "rgb24",
        "-s", f"{W}x{H}",
        "-r", str(FPS),
        "-i", "-",
        "-an",
        "-c:v", "libx264",
        "-preset", "medium",
        "-crf", str(crf),
        "-pix_fmt", "yuv420p",
        "-movflags", "+faststart",
        MP4_OUT,
    ]
    print(f"Encoding MP4 ({total_dur:.1f}s, {total_frames} frames @ {FPS}fps, CRF {crf})...")
    t0 = time.time()
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
    try:
        for fi in range(total_frames):
            gt = fi / FPS
            # Find active scene
            idx = 0
            for i in range(len(SCENES)):
                if gt >= starts[i]:
                    idx = i
            name, dur, bar_col, fn = SCENES[idx]
            lt = gt - starts[idx]
            frame = fn(assets, lt, dur, gt)

            # Cross-fade from previous scene
            if idx > 0 and lt < TRANS_S:
                prev_name, prev_dur, _, prev_fn = SCENES[idx - 1]
                prev_frame = prev_fn(assets, prev_dur, prev_dur, gt)
                alpha = ease_in_out(lt / TRANS_S)
                frame = Image.blend(prev_frame, frame, alpha)

            draw_progress_bar(frame, gt / max(total_dur - 1 / FPS, 1.0), color=bar_col)

            if preview_dir and name in preview_targets and name not in saved_previews and lt >= preview_targets[name]:
                os.makedirs(preview_dir, exist_ok=True)
                frame.convert("RGB").save(os.path.join(preview_dir, f"preview_{name}.png"))
                saved_previews.add(name)

            proc.stdin.write(frame.convert("RGB").tobytes())
            if fi > 0 and fi % 150 == 0:
                print(f"  {fi}/{total_frames} frames ({time.time() - t0:.1f}s)")
    finally:
        if proc.stdin:
            proc.stdin.close()
    err = proc.stderr.read().decode("utf-8", "ignore")
    rc = proc.wait()
    if rc != 0:
        raise RuntimeError(f"ffmpeg MP4 failed ({rc}):\n{err[-1500:]}")
    size_mb = os.path.getsize(MP4_OUT) / (1024 * 1024)
    print(f"MP4 ready: {MP4_OUT} ({size_mb:.2f} MB in {time.time() - t0:.1f}s)")
    return size_mb, total_dur


def encode_gif(ffmpeg, width=800, fps=12, max_colors=192):
    filt = (
        f"fps={fps},scale={width}:-1:flags=lanczos,"
        f"split[s0][s1];"
        f"[s0]palettegen=max_colors={max_colors}:stats_mode=diff[p];"
        f"[s1][p]paletteuse=dither=sierra2_4a:diff_mode=rectangle"
    )
    cmd = [ffmpeg, "-y", "-i", MP4_OUT, "-vf", filt, "-loop", "0", GIF_OUT]
    print(f"Encoding GIF ({width}px @ {fps}fps, {max_colors} colors)...")
    t0 = time.time()
    r = subprocess.run(cmd, capture_output=True)
    if r.returncode != 0:
        raise RuntimeError(f"ffmpeg GIF failed ({r.returncode}):\n{r.stderr.decode('utf-8', 'ignore')[-1500:]}")
    size_mb = os.path.getsize(GIF_OUT) / (1024 * 1024)
    print(f"GIF ready: {GIF_OUT} ({size_mb:.2f} MB in {time.time() - t0:.1f}s)")
    return size_mb


def find_ffmpeg(explicit=None):
    if explicit and os.path.isfile(explicit):
        return explicit
    found = shutil.which("ffmpeg")
    if found:
        return found
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except ImportError:
        raise SystemExit("ffmpeg not found. Pass --ffmpeg <path> or install imageio-ffmpeg.")


def main():
    ap = argparse.ArgumentParser(description="Build SideDeck Hub demo MP4 and GIF.")
    ap.add_argument("--ffmpeg", help="Path to ffmpeg executable.")
    ap.add_argument("--previews", help="Optional folder to dump 4 preview PNG frames.")
    ap.add_argument("--crf", type=int, default=21, help="H.264 CRF quality (default 21).")
    args = ap.parse_args()

    ffmpeg = find_ffmpeg(args.ffmpeg)
    assets = build_assets()

    mp4_mb, dur = encode_mp4(ffmpeg, assets, preview_dir=args.previews, crf=args.crf)
    if mp4_mb > 8.0 and args.crf < 23:
        print(f"MP4 is {mp4_mb:.2f} MB (> 8 MB); re-encoding at CRF 23...")
        mp4_mb, dur = encode_mp4(ffmpeg, assets, preview_dir=None, crf=23)

    gif_mb = encode_gif(ffmpeg, width=800, fps=12, max_colors=192)
    if gif_mb > 9.5:
        print(f"GIF is {gif_mb:.2f} MB (> 9.5 MB); retrying at 720px @ 10fps...")
        gif_mb = encode_gif(ffmpeg, width=720, fps=10, max_colors=160)
    if gif_mb > 9.5:
        print(f"GIF is {gif_mb:.2f} MB (> 9.5 MB); retrying at 640px @ 8fps...")
        gif_mb = encode_gif(ffmpeg, width=640, fps=8, max_colors=128)

    print(f"\nDONE! Duration: {dur:.1f}s | MP4: {mp4_mb:.2f} MB | GIF: {gif_mb:.2f} MB")


if __name__ == "__main__":
    main()
