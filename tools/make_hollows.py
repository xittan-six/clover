"""Paints the Crystal Hollows map: the caves, the same caves as Magma Fields, its frame and its icons.

Everything is made up from noise and polygons. The rock, trees and crystals only show which zone is which;
they are not where anything is in the game.
Needs: pip install numpy scipy pillow
Run:   python3 tools/make_hollows.py src/main/resources/assets/clover/textures/gui/hollows
"""
import json
import math
import os
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFilter
from scipy.ndimage import gaussian_filter, map_coordinates
from scipy.spatial import cKDTree

OUT = sys.argv[1]
SIZES = (384, 768)
N = 1536
rng = np.random.default_rng(1407)
yy, xx = np.mgrid[0:N, 0:N].astype(np.float32) / N


def noise(cells, seed):
    r = np.random.default_rng(seed).random((cells + 3, cells + 3))
    return map_coordinates(r, [yy * cells + 1, xx * cells + 1], order=3, mode="nearest").astype(np.float32)


def fbm(cells, octaves, seed, fall=.5):
    out, amp, total = 0, 1, 0
    for o in range(octaves):
        out = out + amp * noise(cells * 2 ** o, seed + o)
        total += amp
        amp *= fall
    return out / total


def cells(count, seed, warp=0.0):
    """Distance to the nearest and second nearest of some points, and which one it is."""
    pts = np.random.default_rng(seed).random((count, 2))
    px, py = xx, yy
    if warp:
        px, py = xx + warp * (noise(14, seed + 1) - .5), yy + warp * (noise(14, seed + 2) - .5)
    d, i = cKDTree(pts).query(np.stack([px, py], -1).reshape(-1, 2), k=2, workers=-1)
    return d[:, 0].reshape(N, N).astype(np.float32), d[:, 1].reshape(N, N).astype(np.float32), i[:, 0].reshape(N, N)


def step(a, b, v):
    t = np.clip((v - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def rgb(h): return np.array([int(h[i:i + 2], 16) for i in (0, 2, 4)], np.float32) / 255


def ramp(v, *stops):
    at = [s[0] for s in stops]
    return np.stack([np.interp(v, at, [rgb(s[1])[c] for s in stops]) for c in range(3)], -1).astype(np.float32)


def shade(height, strength):
    """Light from the top left over a height field."""
    gy, gx = np.gradient(height * strength)
    nz = 1 / np.sqrt(gx * gx + gy * gy + 1)
    return np.clip((gx * .55 + gy * .65 + .75) * nz / .75, .25, 1.9)[..., None]


def over(base, colour, a): return base * (1 - a[..., None]) + colour * a[..., None]


def image(a): return Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8), "RGB")


def array(i): return np.asarray(i.convert("RGB"), np.float32) / 255


# -- the ground of each zone ---------------------------------------------------------------

rough = fbm(7, 7, 10)
fine = fbm(40, 5, 40)
ridges = 1 - np.abs(fbm(6, 6, 70) * 2 - 1)


def jungle():
    h = rough * 90
    out = ramp(rough, (.25, "0c2a1c"), (.5, "1c5233"), (.75, "3d7a3f")) * shade(h, 3)
    # Three layers of leaves, the small ones on top.
    for count, seed, size, dark, light in ((900, 101, .034, "10391f", "2f7d3d"), (1700, 111, .024, "17502a", "4ba04a"), (2400, 121, .016, "246c34", "7cc45c")):
        d, _, i = cells(count, seed, .02)
        r = np.random.default_rng(seed).random(count)
        keep = (r[i] < .55) & True
        dome = np.clip(1 - (d / (size * (.55 + .45 * r[i]))) ** 2, 0, 1)
        bump = np.sqrt(dome) * 16 + fine * 9
        leaf = ramp(r[i] * .9 + fine * .5, (0, dark), (1, light)) * shade(bump, 1.1)
        shadow = np.roll(gaussian_filter((dome > 0) * keep * 1.0, 6), (9, 7), (0, 1))
        out *= (1 - .5 * shadow)[..., None]
        out = over(out, leaf, step(0, .12, dome) * keep)
    return out


def rock(stops, seed, strata, strength=7):
    wob = fbm(5, 6, seed)
    h = rough * 60 + ridges * 40 + fine * 14
    out = ramp(wob * .7 + fine * .3, *stops) * shade(h, strength * .42)
    bands = np.sin((wob * 2.2 + yy * .6 + xx * .25) * strata)
    return out * (1 + .07 * bands)[..., None]


def cracks(count, seed, width):
    a, b, _ = cells(count, seed, .05)
    return 1 - step(0, width, b - a)


def mithril():
    out = rock(((.25, "16303b"), (.5, "2b5664"), (.75, "5a8d95")), 200, 30)
    vein = step(.93, .99, 1 - np.abs(fbm(5, 5, 230) * 2 - 1))
    out = over(out, rgb("8fe8e0"), vein * .6)
    return out * (1 - .4 * cracks(160, 240, .006))[..., None]


def goblin():
    out = rock(((.25, "3a1f10"), (.5, "74421d"), (.75, "b87a36")), 300, 44)
    d, _, i = cells(420, 310)
    r = np.random.default_rng(310).random(420)
    stone = np.clip(1 - (d / .013) ** 2, 0, 1) * (r[i] < .4)
    out = over(out, ramp(r[i], (0, "6d4a2c"), (.4, "a07a4c")) * shade(np.sqrt(stone) * 14 + fine * 6, 1.1), step(0, .2, stone))
    return out * (1 - .45 * cracks(120, 340, .005))[..., None]


def precursor():
    out = rock(((.25, "1c2230"), (.5, "3c485c"), (.75, "76869c")), 400, 18, 5)
    # Worn stone tiles, in rows that are shifted by half.
    t = .026
    row = np.floor(yy / t)
    px = (xx / (t * 2) + (row % 2) * .5) % 1
    py = (yy / t) % 1
    edge = np.minimum(np.minimum(px, 1 - px) * 2, np.minimum(py, 1 - py))
    which = (np.floor(xx / (t * 2) + (row % 2) * .5) * 73 + row * 151).astype(int) % 997
    tone = np.random.default_rng(5).random(997)[which]
    kept = step(.36, .46, fbm(7, 4, 430) + .12 * (tone - .5))
    tile = ramp(tone * .6 + fine * .4, (0, "3a475c"), (1, "7f92aa")) * shade(np.minimum(edge, .16) * 60 + fine * 10, 1.0)
    tile *= (.45 + .55 * step(.0, .1, edge))[..., None]
    return over(out, tile, kept * .9)


# -- crystals ------------------------------------------------------------------------------

GEMS = {"amethyst": ("4a1178", "a63df0", "efc4ff"), "jade": ("0a5a34", "2fd47a", "d2ffe0"), "amber": ("8a3c04", "ff9a1f", "ffe9b0"),
        "sapphire": ("0d3f8f", "2f9dff", "cdeeff"), "topaz": ("94680a", "ffd92e", "fffbd0"), "ruby": ("7a0a1c", "f2354f", "ffc9cf")}


def hexed(c, a=255): return tuple(int(v * 255) for v in rgb(c)) + (a,)


def mix(a, b, t): return tuple(int(v * 255) for v in rgb(a) + (rgb(b) - rgb(a)) * t) + (255,)


def shard(d, x, y, length, width, angle, gem, k=1.0):
    """One crystal, seen from above and a little to the side, growing from x, y."""
    dark, mid, light = GEMS[gem]
    ax, ay = math.cos(angle), math.sin(angle)
    nx, ny = -ay, ax

    def at(along, side): return x + ax * length * along + nx * width * side, y + ay * length * along + ny * width * side
    lit = nx * -.6 + ny * -.8 > 0
    left, right = (light, dark) if not lit else (dark, light)
    body = [at(0, -.42), at(.72, -.5), at(1, .06), at(.72, .5), at(0, .42)]
    d.polygon(body, fill=hexed(mid))
    d.polygon([at(0, -.42), at(.72, -.5), at(.76, -.14), at(0, -.12)], fill=mix(mid, left, .7))
    d.polygon([at(0, .2), at(.74, .22), at(.72, .5), at(0, .42)], fill=mix(mid, right, .7))
    d.polygon([at(.72, -.5), at(1, .06), at(.76, -.14)], fill=mix(mid, light, .9))
    d.polygon([at(.74, .22), at(1, .06), at(.72, .5)], fill=hexed(mid))
    d.line([at(.03, -.12), at(.76, -.14), at(1, .06)], fill=mix(mid, "ffffff", .75), width=max(1, int(width * .06 * k)))


def cluster(draw, x, y, size, gem, r, count=5):
    """Shards fanned out from one foot, the short ones at the sides in front of the tall ones in the middle."""
    lean = sorted(np.linspace(-1, 1, count), key=abs)
    for t in lean:
        L = size * (1.5 - .8 * abs(t)) * r.uniform(.8, 1)
        shard(draw, x + t * size * .3, y + size * (.45 + .1 * abs(t)), L, size * r.uniform(.36, .46), -math.pi / 2 + t * 1.05 + r.uniform(-.1, .1), gem)


def crystals(base, spots, glow=.5):
    top = Image.new("RGBA", (N * 2, N * 2), (0, 0, 0, 0))
    d = ImageDraw.Draw(top)
    r = np.random.default_rng(77)
    light = np.zeros((N, N, 3), np.float32)
    for x, y, size, gem in spots:
        cluster(d, x * N * 2, y * N * 2, size * N * 2, gem, r)
        fall = np.exp(-(((xx - x) ** 2 + (yy - y) ** 2) / (size * 1.5) ** 2))
        light += fall[..., None] * rgb(GEMS[gem][1]) * glow
    top = top.resize((N, N), Image.LANCZOS)
    a = np.asarray(top, np.float32) / 255
    shadow = np.roll(gaussian_filter(a[..., 3], 7), (10, 7), (0, 1))
    base = base * (1 - .6 * shadow)[..., None]
    base = base + light * (.25 + .75 * base)
    return over(base, a[..., :3], a[..., 3])


def scatter(x0, y0, gem, count, seed, small=(.012, .026)):
    """Spots in a quarter of the map, away from its edges, the Nucleus and each other."""
    r, out = np.random.default_rng(seed), []
    while len(out) < count:
        x, y = x0 + r.uniform(.035, .465), y0 + r.uniform(.035, .465)
        s = r.uniform(*small)
        if math.hypot(x - .5, y - .5) < .16 or any(math.hypot(x - a, y - b) < (s + t) * 1.25 for a, b, t, _ in out): continue
        out.append((x, y, s, gem))
    return out


# -- put together --------------------------------------------------------------------------

def finish(img, tint):
    edge = np.minimum(np.minimum(xx, 1 - xx), np.minimum(yy, 1 - yy))
    img = img * (.42 + .58 * step(0, .09, edge))[..., None]
    lum = img.mean(-1, keepdims=True)
    return np.clip((lum + (img - lum) * 1.12) * tint, 0, 1) ** .94


def nucleus(img, lava=False):
    dist = np.hypot(xx - .5, yy - .5)
    ang = np.arctan2(yy - .5, xx - .5)
    hexa = dist * np.cos((ang + math.pi / 10) % (math.tau / 10) - math.pi / 10)
    # The pit it stands in, then a floor of plates with a lit rim.
    img = img * (1 - .75 * np.exp(-np.clip(dist - .096, 0, 1) * 34) * (dist > .09))[..., None]
    plate = ramp(fine * .6 + rough * .4, (.2, "2a1740"), (.8, "6b3f9c") if not lava else (.8, "7a3a3a"))
    rings = np.abs((hexa * 42) % 1 - .5) * 2
    spokes = np.abs(((ang / math.tau * 10) % 1) - .5) * 2
    plate = plate * (1 - .5 * step(.86, 1, rings) * (dist > .03))[..., None] * (1 - .4 * step(.965, 1, spokes) * (dist > .03))[..., None]
    img = over(img, plate, 1 - step(.0955, .0975, hexa))
    rim = np.exp(-((hexa - .0945) / .0024) ** 2)
    img = img + rim[..., None] * rgb("e8a8ff") * .95
    img = img + (np.exp(-(dist / .05) ** 2) * .55 + np.exp(-(dist / .13) ** 2) * .28)[..., None] * rgb("c04cff")
    return img


def map_image():
    sharp = .006
    wx, wy = xx + (noise(30, 900) - .5) * .012, yy + (noise(30, 910) - .5) * .012
    east, south = step(.5 - sharp, .5 + sharp, wx)[..., None], step(.5 - sharp, .5 + sharp, wy)[..., None]
    img = (jungle() * (1 - east) + mithril() * east) * (1 - south) + (goblin() * (1 - east) + precursor() * east) * south
    line = np.maximum(np.exp(-((wx - .5) / .0026) ** 2), np.exp(-((wy - .5) / .0026) ** 2))
    img = img * (1 - .55 * np.maximum(np.exp(-((wx - .5) / .010) ** 2), np.exp(-((wy - .5) / .010) ** 2)))[..., None]
    img = img + line[..., None] * rgb("d9a6ff") * .55
    spots = scatter(0, 0, "amethyst", 13, 1) + scatter(.5, 0, "jade", 15, 2) + scatter(0, .5, "amber", 15, 3) + scatter(.5, .5, "sapphire", 15, 4)
    spots += [(x, y, s * .6, "ruby") for x0, y0, k in ((0, 0, 5), (.5, 0, 6), (0, .5, 7), (.5, .5, 8)) for x, y, s, _ in scatter(x0, y0, "ruby", 2, k)]
    img = crystals(img, spots)
    img = nucleus(img)
    five = ("amethyst", "jade", "sapphire", "topaz", "amber")
    img = crystals(img, [(.5 + .062 * math.cos(-math.pi * .75 + i * math.tau / 5), .5 + .062 * math.sin(-math.pi * .75 + i * math.tau / 5), .019, g) for i, g in enumerate(five)], .35)
    return finish(img, 1.06)


def magma_image():
    base = rock(((.25, "140d0f"), (.5, "2c1c1d"), (.75, "54383a")), 500, 24)
    pool = step(.60, .64, fbm(5, 5, 520))
    a, b, _ = cells(230, 530, .06)
    crack = np.exp(-((b - a) / .0035) ** 2) * step(.3, .6, fbm(4, 3, 550))
    heat = np.clip(pool + crack, 0, 1)
    lava = ramp(fbm(18, 5, 560) * .75 + .25 * ridges, (.3, "7d1206"), (.5, "d6420a"), (.68, "ff8a1c"), (.88, "ffd061"))
    crust = 1 - step(.0, .012, b - a)
    lava = lava * (1 - .45 * crust * pool)[..., None]
    shore = np.clip(gaussian_filter(pool, 9) - pool, 0, 1)
    img = base * (1 - .5 * shore)[..., None]
    img = over(img, lava, heat)
    img = img + gaussian_filter(heat, 26)[..., None] * rgb("ff5a14") * .5
    spots = [s for q, k in (((0, 0), 11), ((.5, 0), 12), ((0, .5), 13), ((.5, .5), 14)) for s in scatter(*q, "topaz", 8, k, (.014, .026))]
    img = crystals(img, spots, .4)
    line = np.maximum(np.exp(-((xx - .5) / .0016) ** 2), np.exp(-((yy - .5) / .0016) ** 2))
    img = img * (1 - .3 * line)[..., None] + line[..., None] * rgb("ffb070") * .28
    # Down here there is no Nucleus, only the rock under it.
    dist = np.hypot(xx - .5, yy - .5)
    img = img + np.exp(-((dist - .095) / .002) ** 2)[..., None] * rgb("ffb070") * .4
    return finish(img, 1.0)


def frame_image():
    """Dark metal round the map, with a gem in each corner and the middle of each side."""
    S = N
    w = .020
    edge = np.minimum(np.minimum(xx, 1 - xx), np.minimum(yy, 1 - yy))
    r = .045
    qx, qy = np.abs(xx - .5) - (.5 - r), np.abs(yy - .5) - (.5 - r)
    sd = np.hypot(np.maximum(qx, 0), np.maximum(qy, 0)) + np.minimum(np.maximum(qx, qy), 0) - r  # < 0 inside
    px = 1.3 / S
    outside = 1 - step(-px, px, sd)
    ring = outside * step(-w - px, -w + px, sd)
    prof = np.clip((-sd) / w, 0, 1)
    height = np.clip(np.sin(prof * math.pi), 0, 1) ** .6 * 26 + fine * 3
    metal = ramp(prof * .5 + fine * .5, (.1, "3b3350"), (.5, "6d6090"), (.9, "a99bd0")) * shade(height, 1.1) * .82
    metal += np.exp(-((prof - .5) / .1) ** 2)[..., None] * rgb("e9c0ff") * .35
    inner = np.exp(-np.clip(-sd - w, 0, 1) / .010) * .55 * (sd < -w)
    a = np.maximum(ring, inner * outside)
    img = np.where((ring > .5)[..., None], metal, 0)
    top = Image.fromarray((np.clip(np.dstack([img, a]), 0, 1) * 255).astype(np.uint8), "RGBA").resize((S * 2, S * 2), Image.BICUBIC)
    lay = Image.new("RGBA", top.size, (0, 0, 0, 0))
    d = ImageDraw.Draw(lay)
    T = S * 2

    def gem(x, y, s, g):
        dark, mid, light = GEMS[g]
        x, y, s = x * T, y * T, s * T
        d.polygon([(x, y - s * 1.35), (x + s * 1.35, y), (x, y + s * 1.35), (x - s * 1.35, y)], fill=hexed("1b1428"))
        d.polygon([(x, y - s * 1.2), (x + s * 1.2, y), (x, y + s * 1.2), (x - s * 1.2, y)], fill=hexed("b9a8e0"))
        d.polygon([(x, y - s), (x + s, y), (x, y + s), (x - s, y)], fill=hexed(mid))
        d.polygon([(x, y - s), (x, y), (x - s, y)], fill=hexed(light))
        d.polygon([(x + s, y), (x, y), (x, y + s)], fill=hexed(dark))
        d.polygon([(x, y - s * .45), (x + s * .45, y), (x, y + s * .45), (x - s * .45, y)], fill=hexed(mid))
        d.polygon([(x, y - s * .45), (x, y), (x - s * .45, y)], fill=hexed("ffffff"))
    m = w * .95
    for x, y, g in ((m, m, "amethyst"), (1 - m, m, "jade"), (m, 1 - m, "amber"), (1 - m, 1 - m, "sapphire")): gem(x, y, .0165, g)
    return Image.alpha_composite(top, lay)


# -- icons ---------------------------------------------------------------------------------

CELL, BIG = 64, 1024


def icon(draw):
    """Drawn on a 100 by 100 grid, given a dark outline and a soft shadow."""
    i = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    d = ImageDraw.Draw(i)
    k = BIG / 100

    class Pen:
        def poly(self, c, *p, a=255): d.polygon([(p[j] * k, p[j + 1] * k) for j in range(0, len(p), 2)], fill=hexed(c, a))
        def disc(self, c, x, y, r, ry=None, a=255): ry = ry or r; d.ellipse([(x - r) * k, (y - ry) * k, (x + r) * k, (y + ry) * k], fill=hexed(c, a))
        def line(self, c, w, *p): d.line([(p[j] * k, p[j + 1] * k) for j in range(0, len(p), 2)], fill=hexed(c), width=int(w * k), joint="curve")
        def rect(self, c, x, y, w, h, r=0): d.rounded_rectangle([x * k, y * k, (x + w) * k, (y + h) * k], r * k, fill=hexed(c))
        def ring(self, c, x, y, r, w): d.ellipse([(x - r) * k, (y - r) * k, (x + r) * k, (y + r) * k], outline=hexed(c), width=int(w * k))
    draw(Pen())
    a = i.getchannel("A")
    fat = a.resize((256, 256), Image.LANCZOS).filter(ImageFilter.MaxFilter(13)).filter(ImageFilter.GaussianBlur(2)).resize((BIG, BIG), Image.BICUBIC).point(lambda v: min(255, max(0, (v - 90) * 4)))
    out = Image.new("RGBA", (BIG, BIG), (0, 0, 0, 0))
    soft = fat.filter(ImageFilter.GaussianBlur(28)).point(lambda v: int(v * .55))
    out.paste(Image.new("RGBA", (BIG, BIG), (0, 0, 0, 255)), (0, 14), soft)
    line = Image.new("RGBA", (BIG, BIG), hexed("150d20"))
    line.putalpha(fat)
    return Image.alpha_composite(Image.alpha_composite(out, line), i).resize((CELL, CELL), Image.LANCZOS)


def cut(gem, *o):
    """A faceted stone: its outline as points round the middle, with a smaller copy as the table."""
    dark, mid, light = GEMS[gem]
    pts = [(o[j], o[j + 1]) for j in range(0, len(o), 2)]
    cx, cy = sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts)
    small = [(cx + (x - cx) * .52, cy + (y - cy) * .52) for x, y in pts]

    def draw(p):
        for j in range(len(pts)):
            q = (j + 1) % len(pts)
            mx, my = (pts[j][0] + pts[q][0]) / 2 - cx, (pts[j][1] + pts[q][1]) / 2 - cy
            lit = (-mx * .55 - my * .83) / math.hypot(mx, my)
            a, b = (rgb(mid), rgb(light)) if lit > 0 else (rgb(mid), rgb(dark))
            c = a + (b - a) * min(1, abs(lit) * 1.05)
            c = "%02x%02x%02x" % tuple(int(v * 255) for v in c)
            p.poly(c, *pts[j], *pts[q], *small[q], *small[j])
        p.poly(mid, *[v for s in small for v in s])
        p.poly("%02x%02x%02x" % mix(mid, light, .6)[:3], *small[0], *small[1], cx, cy, *small[-1])
        p.poly("ffffff", cx - 9, cy - 13, cx + 2, cy - 15, cx - 8, cy - 2)
    return draw


def grotto(p):
    for s in (-1, 1):
        p.poly("e4489b", 50, 46, 50 + s * 12, 22, 50 + s * 36, 16, 50 + s * 42, 30, 50 + s * 34, 50, 50 + s * 8, 56)
        p.poly("ff8ccb", 50, 46, 50 + s * 15, 27, 50 + s * 33, 22, 50 + s * 36, 32, 50 + s * 29, 44)
        p.poly("c02f82", 50, 54, 50 + s * 30, 55, 50 + s * 34, 70, 50 + s * 22, 84, 50 + s * 8, 72)
        p.poly("ff6bb8", 50, 57, 50 + s * 25, 60, 50 + s * 26, 70, 50 + s * 18, 77)
        p.disc("fff0fa", 50 + s * 27, 31, 4)
        p.line("5a1440", 3, 50, 34, 50 + s * 9, 16)
    p.disc("5a1440", 50, 54, 5, 24)
    p.disc("9c3b78", 48.5, 50, 2, 16)


def dragon(p):
    p.poly("c97a08", 22, 30, 12, 8, 36, 22); p.poly("c97a08", 78, 30, 88, 8, 64, 22)
    p.poly("ffdd66", 22, 30, 15, 13, 30, 24); p.poly("ffdd66", 78, 30, 85, 13, 70, 24)
    p.poly("e89a12", 24, 28, 50, 16, 76, 28, 80, 48, 66, 64, 62, 86, 38, 86, 34, 64, 20, 48)
    p.poly("ffc93a", 30, 31, 50, 22, 50, 82, 41, 82, 38, 62, 26, 47)
    p.poly("fff0a8", 36, 32, 50, 26, 50, 48, 42, 46)
    p.poly("4a1206", 28, 44, 44, 50, 40, 57, 30, 54); p.poly("4a1206", 72, 44, 56, 50, 60, 57, 70, 54)
    p.poly("ff4a2a", 33, 48, 41, 51, 38, 55); p.poly("ff4a2a", 67, 48, 59, 51, 62, 55)
    p.disc("7a3a04", 45, 76, 2.5, 3.5); p.disc("7a3a04", 55, 76, 2.5, 3.5)


def corleone(p):
    p.disc("e8b88c", 50, 60, 25, 27)
    p.poly("f6cda4", 32, 50, 50, 50, 50, 80, 36, 72)
    p.disc("20242e", 50, 42, 42, 9); p.poly("2f3644", 27, 40, 31, 15, 44, 19, 56, 19, 69, 15, 73, 40)
    p.poly("46506a", 31, 32, 33, 17, 44, 21, 46, 32); p.poly("c22b3a", 27, 40, 28, 32, 72, 32, 73, 40)
    p.disc("1b1b22", 40, 58, 3.4, 4); p.disc("1b1b22", 60, 58, 3.4, 4)
    p.poly("2a1a12", 32, 74, 48, 67, 52, 67, 68, 74, 54, 76, 50, 73, 46, 76)


def crown(p):
    p.poly("d98a0c", 14, 30, 32, 48, 50, 18, 68, 48, 86, 30, 78, 80, 22, 80)
    p.poly("ffc83a", 18, 36, 33, 54, 50, 25, 50, 70, 25, 70); p.poly("fff0a8", 20, 42, 32, 56, 31, 66, 25, 66)
    p.rect("a85f06", 21, 70, 58, 12, 3); p.rect("ffdb70", 23, 71, 54, 4, 2)
    for x, y, c in ((14, 28, "ff5a5a"), (50, 16, "6fe08a"), (86, 28, "5ab4ff")): p.disc(c, x, y, 6.5); p.disc("ffffff", x - 2, y - 2, 2)
    p.disc("e02b4a", 50, 57, 7, 8); p.disc("ffb0bc", 48, 54, 2.4)


def hut(p):
    p.rect("8a5a30", 24, 48, 52, 36, 2); p.rect("b27a44", 24, 48, 22, 36, 2)
    for x in (33, 55, 66): p.line("6b4220", 2.5, x, 50, x, 84)
    p.poly("3a1e0c", 42, 84, 42, 64, 50, 57, 58, 64, 58, 84)
    p.poly("2f7d34", 50, 10, 92, 54, 74, 58, 62, 53, 50, 59, 38, 53, 26, 58, 8, 54)
    p.poly("63bb4c", 50, 10, 50, 53, 38, 48, 27, 53, 13, 51); p.poly("a8e878", 50, 15, 44, 34, 28, 43)


def key(p):
    p.line("b9780a", 13, 50, 46, 50, 90); p.line("ffcf4a", 7, 48, 46, 48, 89)
    p.rect("b9780a", 50, 70, 22, 9, 2); p.rect("ffcf4a", 50, 70, 20, 5, 2); p.rect("b9780a", 50, 83, 17, 8, 2); p.rect("ffcf4a", 50, 83, 15, 4, 2)
    p.ring("b9780a", 50, 29, 23, 11); p.ring("ffcf4a", 49, 28, 20, 6)
    p.poly("a63df0", 50, 20, 58, 29, 50, 39, 42, 29); p.poly("efc4ff", 50, 20, 50, 29, 42, 29)


def arrow(p):
    p.poly("ffffff", 50, 8, 82, 86, 50, 70, 18, 86)
    p.poly("c9b8ea", 50, 8, 82, 86, 50, 70)


def unknown(p):
    p.disc("5a4a78", 50, 50, 30); p.disc("8a78ac", 46, 46, 22); p.disc("cfc2ea", 42, 41, 9)


ICONS = [cut("amethyst", 50, 6, 78, 24, 86, 56, 66, 90, 34, 90, 14, 56, 22, 24),
         cut("jade", 30, 12, 70, 12, 90, 50, 70, 88, 30, 88, 10, 50),
         cut("amber", 50, 5, 76, 42, 82, 66, 68, 88, 50, 94, 32, 88, 18, 66, 24, 42),
         cut("sapphire", 50, 8, 92, 50, 50, 92, 8, 50),
         cut("topaz", 26, 10, 74, 10, 88, 26, 88, 74, 74, 90, 26, 90, 12, 74, 12, 26),
         grotto, dragon, corleone, crown, hut, key, arrow]


def main():
    os.makedirs(OUT, exist_ok=True)

    def save(img, name):
        img.save(f"{OUT}/{name}.png", optimize=True)
        with open(f"{OUT}/{name}.png.mcmeta", "w") as f: json.dump({"texture": {"blur": True, "clamp": True}}, f)
    for name, img in (("map", image(map_image())), ("magma", image(magma_image())), ("frame", frame_image())):
        if name != "frame":
            # Nothing may show past the frame's round corners.
            r = .045
            sd = np.hypot(np.maximum(np.abs(xx - .5) - (.5 - r), 0), np.maximum(np.abs(yy - .5) - (.5 - r), 0)) - r
            img = img.convert("RGBA")
            img.putalpha(Image.fromarray(((sd < -.004) * 255).astype(np.uint8)))
        for s in SIZES: save(img.resize((s, s), Image.LANCZOS), f"{name}_{s}")
    atlas = Image.new("RGBA", (CELL * 4, CELL * 3), (0, 0, 0, 0))
    for i, d in enumerate(ICONS): atlas.paste(icon(d), (i % 4 * CELL, i // 4 * CELL))
    save(atlas, "icons")


main()
