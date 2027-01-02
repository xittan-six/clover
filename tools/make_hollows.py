"""Draws the five crystals and the arrow for the Crystal Hollows map: flat colours and straight edges.

Needs: pip install pillow
Run:   python tools/make_hollows.py src/main/resources/assets/clover/textures/gui/hollows
"""
import sys

from PIL import Image, ImageDraw

CELL, BIG = 64, 1024
EDGE = "#140e1f"

# Outline, light side and dark side, on a 100 by 100 grid.
ICONS = [
    ([(50, 8), (82, 28), (82, 72), (50, 92), (18, 72), (18, 28)], "#c77bff", "#8a35cf"),  # amethyst
    ([(32, 10), (68, 10), (90, 50), (68, 90), (32, 90), (10, 50)], "#5cf09c", "#22a862"),  # jade
    ([(50, 6), (80, 50), (80, 90), (20, 90), (20, 50)], "#ffb64d", "#dd7a14"),  # amber
    ([(50, 6), (94, 50), (50, 94), (6, 50)], "#6fc0ff", "#2577dd"),  # sapphire
    ([(14, 14), (86, 14), (86, 86), (14, 86)], "#ffe45c", "#d9a916"),  # topaz
    ([(50, 6), (86, 92), (50, 72), (14, 92)], "#ffffff", "#cfc6e2"),  # you
]


def icon(points, light, dark):
    i = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    k = BIG / 100
    p = [(x * k, y * k) for x, y in points]
    d = ImageDraw.Draw(i)
    d.polygon(p, fill=light)
    half = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    ImageDraw.Draw(half).polygon(p, fill=dark)
    i.paste(half.crop((BIG // 2, 0, BIG, BIG)), (BIG // 2, 0))
    d.line(p + [p[0], p[1]], fill=EDGE, width=int(7 * k), joint="curve")
    return i.resize((CELL, CELL), Image.LANCZOS)


atlas = Image.new("RGBA", (CELL * 4, CELL * 2), (0, 0, 0, 0))
for n, parts in enumerate(ICONS):
    atlas.paste(icon(*parts), (n % 4 * CELL, n // 4 * CELL))
atlas.save(sys.argv[1] + "/icons.png", optimize=True)
