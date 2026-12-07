#!/usr/bin/env python3
# screens.py by poligle
#
# Renders of NIHIL for Wear OS for its README and its page: the watch face as
# tools/watchface.py draws it, and the home and the deck with the app's own
# proportions (ui/AppList.kt, ui/DeckView.kt) and fonts.
#
#   python3 tools/screens.py OUTDIR
#
# Needs Pillow.

import math
import os
import re
import sys

from PIL import Image, ImageDraw, ImageFont

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import watchface  # noqa: E402

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONTS = os.path.join(ROOT, "app", "src", "main", "assets", "fonts")
S = 600
DP = 225   # the watch the renders stand for, in dp


def tokens():
    """The app's own colours, from ui/Nihil.kt."""
    path = os.path.join(ROOT, "app", "src", "main", "java", "com", "nihilshell", "wear", "ui", "Nihil.kt")
    with open(path) as file:
        return {name: "#" + value for name, value in re.findall(r"const val (\w+) = 0xFF([0-9A-F]{6})", file.read())}


COLOURS = tokens()
VOID, SURFACE, LINE, OFF, MUTED, DIM, INK = (COLOURS[name] for name in ("VOID", "SURFACE", "LINE", "OFF", "MUTED", "DIM", "INK"))


def font(name, size):
    return ImageFont.truetype(os.path.join(FONTS, name), round(size))


def round_mask(img):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).ellipse((0, 0, img.width - 1, img.height - 1), fill=255)
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def dot(draw, x, y, r, colour):
    draw.ellipse((x - r, y - r, x + r, y + r), fill=colour)


def shade(distance):
    """A row's grey by its distance from the middle, as Fit.shade: ink, dim, muted, then faint."""
    steps = [INK, DIM, MUTED, COLOURS["FAINT"]]
    d = max(0.0, min(3.0, distance))
    at = min(2, int(d))
    a, b = (int(steps[at + k][1:], 16) for k in (0, 1))
    return tuple(round(((a >> shift) & 255) + (((b >> shift) & 255) - ((a >> shift) & 255)) * (d - at)) for shift in (16, 8, 0))


def edge(i):
    angle = -math.pi / 2 + 2 * math.pi * i / 60
    return S / 2 + (S / 2 - S * 0.03) * math.cos(angle), S / 2 + (S / 2 - S * 0.03) * math.sin(angle)


def home():
    img = Image.new("RGB", (S, S), VOID)
    draw = ImageDraw.Draw(img)
    clock = font("Doto-Bold.ttf", S * 0.068)
    draw.text((S / 2, S * 0.14), "10:08", font=clock, fill=DIM, anchor="ms")
    entries = [("nihil", "Deck", DIM), ("Alarm", None, None), ("Calendar", None, None), ("Settings", None, None), ("Timer", None, None)]
    middle, row = S / 2 + S * 0.05, max(S * 0.15, S * 48 / DP)
    for i, (title, note, led) in enumerate(entries):
        y = middle + i * row
        if y - S * 0.06 < S * 0.17 or y > S + row:
            continue
        distance = abs(y - middle) / row
        near = max(0.0, min(1.0, 1 - distance))
        face = font("SpaceGrotesk-Medium.ttf" if near > 0.5 else "SpaceGrotesk-Regular.ttf", S * (0.0625 + 0.0155 * near))
        width = draw.textlength(title, font=face)
        space = S * 0.05 if led else 0
        left = S / 2 - (width + space) / 2
        if led:
            dot(draw, left + S * 0.012, y - face.size * 0.32, S * 0.012, led)
        draw.text((left + space, y), title, font=face, fill=shade(distance), anchor="ls")
        if note and near > 0.5:
            draw.text((S / 2, y + S * 0.052 * 1.3), note, font=font("SpaceMono-Regular.ttf", S * 0.052), fill=MUTED, anchor="ms")
    for i in range(11, 19):
        dot(draw, *edge(i), S * 0.0075, INK if i == 11 else OFF)
    return img


def deck(level=40, playing=True, caffeine=True, night=False):
    img = Image.new("RGB", (S, S), VOID)
    draw = ImageDraw.Draw(img)
    cx = cy = S / 2
    radius = S / 2 - S * 0.03
    lit = round(level * 60 / 100)
    for i in range(60):
        angle = -math.pi / 2 + 2 * math.pi * i / 60
        dot(draw, cx + radius * math.cos(angle), cy + radius * math.sin(angle), S * 0.0075, INK if i < lit else OFF)
    artist_line = cy - S * 0.1
    title_line = min(cy - S * 0.165, artist_line - S * 0.052 * 1.05 - S * 0.064 * 0.25)
    name_line = min(cy - S * 0.3, title_line - S * 0.064 - S * 0.0625 * 0.3)
    name = font("SpaceGrotesk-Regular.ttf", S * 0.0625)
    width = draw.textlength("nihil", font=name)
    left = cx - (width + S * 0.045) / 2
    dot(draw, left + S * 0.012, name_line - S * 0.0625 * 0.32, S * 0.012, INK)
    draw.text((left + S * 0.045, name_line), "nihil", font=name, fill=DIM, anchor="ls")
    draw.text((cx, title_line), "Track title", font=font("SpaceGrotesk-Medium.ttf", S * 0.064), fill=INK, anchor="ms")
    draw.text((cx, artist_line), "Artist", font=font("SpaceMono-Regular.ttf", S * 0.052), fill=MUTED, anchor="ms")

    def key(x, y, r, lit=False):
        draw.ellipse((x - r, y - r, x + r, y + r), fill=INK if lit else SURFACE, outline=INK if lit else LINE, width=max(1, round(S * 0.006)))

    for x, r in ((cx - S * 0.2, S * 0.062), (cx, S * 0.085), (cx + S * 0.2, S * 0.062)):
        key(x, cy + S * 0.03, r)
    y = cy + S * 0.03
    s = S * 0.085 * 0.36
    if playing:
        draw.rectangle((cx - s * 0.85, y - s, cx - s * 0.25, y + s), fill=INK)
        draw.rectangle((cx + s * 0.25, y - s, cx + s * 0.85, y + s), fill=INK)
    else:
        draw.polygon([(cx - s * 0.7, y - s), (cx + s, y), (cx - s * 0.7, y + s)], fill=INK)
    s = S * 0.062 * 0.36
    for x, sign in ((cx - S * 0.2, -1), (cx + S * 0.2, 1)):
        bar = sorted((x + sign * s * 0.7, x + sign * s))
        draw.rectangle((bar[0], y - s * 0.8, bar[1], y + s * 0.8), fill=INK)
        draw.polygon([(x - sign * s * 0.8, y - s * 0.8), (x + sign * s * 0.55, y), (x - sign * s * 0.8, y + s * 0.8)], fill=INK)
    digits, unit = font("Doto-Bold.ttf", S * 0.07), font("SpaceMono-Regular.ttf", S * 0.052)
    number, percent = str(level), "%"
    left = cx - (draw.textlength(number, font=digits) + draw.textlength(percent, font=unit)) / 2
    draw.text((left, cy + S * 0.2), number, font=digits, fill=INK, anchor="ls")
    draw.text((left + draw.textlength(number, font=digits), cy + S * 0.2), percent, font=unit, fill=MUTED, anchor="ls")
    y = cy + S * 0.32
    r = S * 0.068
    for x, which in ((cx - S * 0.2, "caffeine"), (cx, "night"), (cx + S * 0.2, "lock")):
        lit = {"caffeine": caffeine, "night": night}.get(which, False)
        key(x, y, r, lit)
        g = r * 0.5
        ink, ground = (VOID, INK) if lit else (INK, SURFACE)
        if which == "caffeine":
            draw.rounded_rectangle((x - g * 0.8, y - g * 0.55, x + g * 0.35, y + g * 0.75), radius=g * 0.2, fill=ink)
            draw.arc((x + g * 0.05, y - g * 0.3, x + g * 0.85, y + g * 0.4), -90, 90, fill=ink, width=max(2, round(g * 0.22)))
        elif which == "night":
            dot(draw, x, y, g * 0.8, ink)
            dot(draw, x + g * 0.38, y - g * 0.3, g * 0.66, ground)
        else:
            draw.rounded_rectangle((x - g * 0.7, y - g * 0.1, x + g * 0.7, y + g * 0.85), radius=g * 0.15, fill=INK)
            draw.arc((x - g * 0.45, y - g * 0.75, x + g * 0.45, y + g * 0.35), 180, 360, fill=INK, width=max(2, round(g * 0.22)))
    return img


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "docs", "screens")
    os.makedirs(out, exist_ok=True)
    face = watchface.preview(scale=2).resize((S, S), Image.LANCZOS)
    for name, img in (("face", face), ("home", home()), ("deck", deck())):
        round_mask(img).save(os.path.join(out, name + ".png"), optimize=True)
    print("screens written to", out)


if __name__ == "__main__":
    main()
