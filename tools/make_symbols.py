"""Draws Clover's SkyBlock symbols and writes them as a font.

Hypixel writes its icons as private characters (U+E001 and up) that only its own resource pack
has pictures for. These are Clover's own drawings of them, on a 24 by 24 grid, y down.
Needs: pip install fonttools shapely
Run:   python3 tools/make_symbols.py src/main/resources/assets/clover/font/symbols.ttf
"""
import math
import sys

from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
from shapely import affinity
from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

W = 2.3  # the usual line


def P(*xy): return Polygon(list(zip(xy[::2], xy[1::2])))
def L(*xy, w=W): return LineString(list(zip(xy[::2], xy[1::2]))).buffer(w / 2, quad_segs=6)
def C(x, y, r): return Point(x, y).buffer(r, quad_segs=10)
def R(x, y, r, w=W): return C(x, y, r).difference(C(x, y, r - w))
def B(x, y, w, h, r=0): return box(x + r, y + r, x + w - r, y + h - r).buffer(r, quad_segs=6) if r else box(x, y, x + w, y + h)
def U(*s): return unary_union(s)
def rot(s, a, x=12, y=12): return affinity.rotate(s, a, origin=(x, y))
def size(s, k, x=12, y=12): return affinity.scale(s, k, k, origin=(x, y))
def move(s, x, y): return affinity.translate(s, x, y)
def flip(s, x=12): return affinity.scale(s, -1, 1, origin=(x, 0))
def around(s, n): return U(*[rot(s, i * 360 / n) for i in range(n)])
def arc(x, y, r, a, b, w=W):
    n = 24
    return LineString([(x + r * math.cos(math.radians(a + (b - a) * i / n)), y + r * math.sin(math.radians(a + (b - a) * i / n))) for i in range(n + 1)]).buffer(w / 2, quad_segs=6)
def curve(*pts, n=14):
    """A closed shape: points, with (cx, cy, x, y) for a bend and (ax, ay, bx, by, x, y) for a longer one."""
    out = [pts[0]]
    for p in pts[1:]:
        x0, y0 = out[-1]
        for i in range(1, n + 1):
            t = i / n
            if len(p) == 2:
                out.append(p)
                break
            if len(p) == 4:
                out.append(((1 - t) ** 2 * x0 + 2 * t * (1 - t) * p[0] + t * t * p[2], (1 - t) ** 2 * y0 + 2 * t * (1 - t) * p[1] + t * t * p[3]))
            else:
                out.append(tuple((1 - t) ** 3 * s + 3 * t * (1 - t) ** 2 * p[k] + 3 * t * t * (1 - t) * p[2 + k] + t ** 3 * p[4 + k] for k, s in enumerate((x0, y0))))
    return Polygon(out).buffer(0)
def star(n, r, q, x=12, y=12, a=-90):
    return Polygon([(x + (r if i % 2 == 0 else q) * math.cos(math.radians(a + i * 180 / n)), y + (r if i % 2 == 0 else q) * math.sin(math.radians(a + i * 180 / n))) for i in range(2 * n)])


HEART = curve((12, 21.5), (3, 15, 1.5, 11.5, 1.5, 8), (1.5, 4.5, 4, 2.5, 6.8, 2.5), (9.2, 2.5, 11, 3.8, 12, 5.8), (13, 3.8, 14.8, 2.5, 17.2, 2.5), (20, 2.5, 22.5, 4.5, 22.5, 8), (22.5, 11.5, 21, 15, 12, 21.5))
SHIELD = curve((12, 1.5), (16, 4.3, 21, 4.5), (21.5, 16, 12, 22.5), (2.5, 16, 3, 4.5), (8, 4.3, 12, 1.5))
DROP = curve((12, 1.5), (19.5, 10.5, 19.5, 15), (19.5, 19.5, 16, 22.5, 12, 22.5), (8, 22.5, 4.5, 19.5, 4.5, 15), (4.5, 10.5, 12, 1.5))
FLAME = curve((12.5, 1), (13, 6, 19.5, 8.5, 19.5, 15), (19.5, 19.5, 16, 23, 12, 23), (8, 23, 4.5, 19.5, 4.5, 15), (4.5, 11.5, 6.5, 9.5, 7.2, 7), (9.5, 8, 9.8, 10.5), (12.5, 7, 12.5, 1))
PLUS = U(B(10.2, 5, 3.6, 14), B(5, 10.2, 14, 3.6))
SWORD = U(P(12, .5, 14.6, 4, 14.6, 15, 9.4, 15, 9.4, 4), B(5.5, 15, 13, 2.7, .8), B(10.6, 17, 2.8, 5), C(12, 22, 1.9))
LEAF = curve((3, 21), (1.5, 9, 9, 2.5, 21.5, 2.5), (22, 15, 15, 22.5, 6, 18.8), (3, 21))
PICK = U(rot(U(B(10.7, 5, 2.6, 18, 1)), 45), rot(curve((1.5, 9), (5, 2.2, 12, 2.2), (19, 2.2, 22.5, 9), (17, 6.2, 12, 6.2), (7, 6.2, 1.5, 9)), 45))
HOOK = U(R(13, 3.6, 2.6, 1.8), L(13, 6, 13, 16), arc(8.6, 16, 4.4, 0, 180), P(1.8, 17, 4.2, 10.5, 8, 16.5))
FISH = U(curve((1, 12), (8, 3, 17, 11), (22.5, 5.5), (21, 12, 22.5, 18.5), (17, 13), (8, 21, 1, 12))).difference(C(6.3, 10.8, 1.3))
PAW = U(curve((12, 11), (16, 11, 19, 16, 18.5, 19), (18, 22.5, 14.5, 21, 12, 21), (9.5, 21, 6, 22.5, 5.5, 19), (5, 16, 8, 11, 12, 11)), affinity.scale(C(8.6, 5.2, 2.7), 1, 1.35), affinity.scale(C(15.4, 5.2, 2.7), 1, 1.35), affinity.scale(C(3.6, 10.8, 2.4), 1, 1.3), affinity.scale(C(20.4, 10.8, 2.4), 1, 1.3))
BUG = U(affinity.scale(C(12, 14, 5.6), 1, 1.45), C(12, 5.2, 3.2), *[s for k in (0, 1) for s in [flip(L(12, 14, 21.5, 14, w=1.9)) if k else L(12, 14, 21.5, 14, w=1.9), flip(L(14, 11, 20.5, 6.5, w=1.9)) if k else L(14, 11, 20.5, 6.5, w=1.9), flip(L(14, 17, 20.5, 21.5, w=1.9)) if k else L(14, 17, 20.5, 21.5, w=1.9)]]).difference(U(B(11.2, 9.5, 1.6, 13)))
GEM = P(6, 3, 18, 3, 23, 9.5, 12, 22.5, 1, 9.5).difference(U(L(2.5, 9.7, 21.5, 9.7, w=1.4), L(8, 9.7, 12, 21, w=1.2), L(16, 9.7, 12, 21, w=1.2)))
FLAKE = around(U(L(12, 12, 12, 1.8, w=2), L(12, 6.2, 8.8, 3.6, w=1.7), L(12, 6.2, 15.2, 3.6, w=1.7)), 6)
FLOWER = U(around(affinity.scale(C(12, 5.6, 4), .95, 1.1), 6)).difference(R(12, 12, 4.4, 1.5))
SPARK = curve((12, .8), (13.3, 10.7, 23.2, 12), (13.3, 13.3, 12, 23.2), (10.7, 13.3, .8, 12), (10.7, 10.7, 12, .8))
TREE = U(P(12, .8, 18.5, 9, 15.5, 9, 21.5, 17.5, 2.5, 17.5, 8.5, 9, 5.5, 9), B(10.3, 17, 3.4, 6))
SKULL = U(C(12, 10, 9), B(7, 15, 10, 7, 1.2)).difference(U(C(8.4, 10.5, 2.5), C(15.6, 10.5, 2.5), P(12, 13, 13.6, 16, 10.4, 16), B(9.4, 18.6, 1.3, 4), B(13.3, 18.6, 1.3, 4)))
HEX = Polygon([(12 + 11 * math.cos(math.radians(a)), 12 + 11 * math.sin(math.radians(a))) for a in range(30, 390, 60)])
SHOOT = P(12, 1, 18.5, 8.5, 5.5, 8.5)
EYE = curve((.8, 12), (12, -2, 23.2, 12), (12, 26, .8, 12))
BOLT = P(14.5, .8, 4, 13.5, 11, 13.5, 8.8, 23.2, 20, 9.7, 13, 9.7)

ICONS = {
    'attack_speed': (0xE001, U(rot(SWORD, 42), rot(SWORD, -42))),
    'ability_damage': (0xE002, star(8, 11.5, 6.3).difference(C(12, 12, 2.9))),
    'intelligence': (0xE003, rot(U(P(8.7, 17.6, 15.3, 17.6, 12, 23.8), B(8.7, 5, 6.6, 11.3), B(8.7, .4, 6.6, 3.3, .8)), 45)),
    'mana_regen': (0xE004, DROP.difference(move(size(PLUS, .62), 0, 3))),
    'breaking_power': (0xE005, rot(U(B(4, 1.5, 16, 8, 1.2), B(10.5, 9, 3, 14.5, 1)), 38)),
    'cold_resistance': (0xE006, FLAKE),
    'crit_damage': (0xE007, SKULL),
    'defense': (0xE008, SHIELD),
    'double_hook': (0xE009, U(move(size(HOOK, .82), -4.2, -2), move(size(HOOK, .82), 6.6, 2))),
    'fear': (0xE00A, curve((3.5, 22.5), (3.5, 10), (3.5, 4.5, 7.5, 1.5, 12, 1.5), (16.5, 1.5, 20.5, 4.5, 20.5, 10), (20.5, 22.5), (17.6, 19.4), (14.8, 22.5), (12, 19.4), (9.2, 22.5), (6.4, 19.4), (3.5, 22.5)).difference(U(affinity.scale(C(8.5, 10, 2), 1, 1.3), affinity.scale(C(15.5, 10, 2), 1, 1.3)))),
    'ferocity': (0xE00B, U(*[move(curve((8, 1.5), (7, 13, -1, 22.5), (4.5, 12, 8, 1.5)), 1.5 + 6.6 * i, 0) for i in range(3)]).buffer(.45)),
    'fishing_speed': (0xE00C, HOOK),
    'strength': (0xE00D, rot(U(B(6, 10.6, 12, 2.8), B(4, 5, 4, 14, 1.2), B(16, 5, 4, 14, 1.2), B(.6, 8, 2.6, 8, .9), B(20.8, 8, 2.6, 8, .9)), -35)),
    'gemstone_spread': (0xE00F, U(move(size(P(6, 3, 18, 3, 23, 9.5, 12, 22.5, 1, 9.5), .5), 0, -6), move(size(P(6, 3, 18, 3, 23, 9.5, 12, 22.5, 1, 9.5), .5), -6, 6), move(size(P(6, 3, 18, 3, 23, 9.5, 12, 22.5, 1, 9.5), .5), 6, 6))),
    'health': (0xE010, HEART),
    'health_regen': (0xE011, HEART.difference(move(size(PLUS, .62), 0, -.8))),
    'heat_resistance': (0xE012, FLAME.difference(curve((12.3, 12), (15.8, 15.5, 15.8, 17.7), (15.8, 20.8, 12, 20.8), (8.2, 20.8, 8.2, 17.7), (8.2, 15.5, 12.3, 12)))),
    'pet_growth': (0xE013, PAW),
    'mending': (0xE014, U(B(8.2, 1.5, 7.6, 21, 1.4), B(1.5, 8.2, 21, 7.6, 1.4))),
    'mining_speed': (0xE015, PICK),
    'mining_spread': (0xE016, U(B(8.6, 8.6, 6.8, 6.8, .8), around(move(size(SHOOT, .72, 12, 1), 0, -.4), 4))),
    'overflow_mana': (0xE017, U(move(size(DROP, .66), -5, 3.2), move(size(DROP, .66), 5.6, -3.2)).buffer(0)),
    'pest_old': (0xE018, BUG),
    'bonus_pest_chance': (0xE019, U(move(size(BUG, .78), -2.6, 2.6), move(size(PLUS, .62), 7.6, -7.4))),
    'magic_find': (0xE01A, star(5, 12, 5.2, 12, 13)),
    'pressure_resistance': (0xE01B, U(B(1.5, 10.6, 21, 2.8, 1.2), rot(SHOOT, 180, 12, 4.7), move(SHOOT, 0, 14.5))),
    'pristine': (0xE01C, SPARK.difference(size(SPARK, .42))),
    'respiration': (0xE01D, U(R(8.5, 15, 7.3), R(17.8, 7, 4.8, 2), C(19, 17.5, 2.2))),
    'rift_damage': (0xE01E, BOLT),
    'hearts': (0xE01F, U(move(size(HEART, .62), -4.4, 3.6).difference(move(size(HEART, .62), 4.4, -3.6).buffer(1.3)), move(size(HEART, .62), 4.4, -3.6))),
    'rift': (0xE020, U(affinity.scale(R(12, 12, 7.6, 2.5), 1.32, .9), B(10.7, .8, 2.6, 22.4, 1))),
    'sea_creature_chance': (0xE021, FISH),
    'speed': (0xE022, U(P(1.5, 2.5, 6.5, 2.5, 13, 12, 6.5, 21.5, 1.5, 21.5, 8, 12), move(P(1.5, 2.5, 6.5, 2.5, 13, 12, 6.5, 21.5, 1.5, 21.5, 8, 12), 9.5, 0))),
    'sweep': (0xE023, rot(U(B(10.6, 1, 2.8, 22.4, 1.1), curve((13, 2.8), (17, 4.2, 21.5, 1.5), (24, 8, 21.5, 14), (17, 11, 13, 12), (13, 2.8))), 35)),
    'swing_range': (0xE024, U(arc(12, 18, 13.2 - 2.5, 200, 330), C(12, 18, 3.2), move(rot(size(SHOOT, .7, 12, 4), 118, 12, 4), 9.8, 8.6))),
    'treasure_chance': (0xE025, U(curve((1.5, 10), (1.5, 3.5, 7, 3.5), (17, 3.5), (22.5, 3.5, 22.5, 10)), B(1.5, 11.6, 21, 9.4, 1)).difference(B(9.6, 9, 4.8, 6.6, .6)).union(B(10.9, 10.2, 2.2, 4))),
    'true_defense': (0xE027, SHIELD.difference(star(5, 6.6, 2.8, 12, 12))),
    'vitality': (0xE028, HEART.difference(L(0, 11.5, 7.5, 11.5, 10, 7.5, 13.4, 15, 15.4, 11.5, 24, 11.5, w=1.7))),
    'trophy_chance': (0xE02A, U(curve((6, 1.8), (18, 1.8), (18.3, 13, 12, 15), (5.7, 13, 6, 1.8)), arc(6, 6.2, 3.7, 90, 270, 1.9), arc(18, 6.2, 3.7, -90, 90, 1.9), B(10.7, 14, 2.6, 5), B(6.6, 18.6, 10.8, 3.6, .9))),
    'overbloom': (0xE02B, FLOWER),
    'crit_chance': (0xE02C, U(R(12, 12, 8.6), C(12, 12, 2.4), around(B(10.9, .4, 2.2, 6.2, .8), 4))),
    'pull': (0xE02D, rot(U(arc(12, 10.5, 7.2, 0, -180, 4.6), B(2.5, 10.5, 4.6, 6), B(16.9, 10.5, 4.6, 6), B(2.5, 18, 4.6, 3.6), B(16.9, 18, 4.6, 3.6)), 180)),
    'timber': (0xE02E, U(move(rot(size(TREE, .84), 52), 1.4, -.6), L(1.5, 22, 22.5, 22, w=2))),
    'damage': (0xE050, rot(SWORD, 42)),
    'farming_fortune': (0xE051, U(L(12, 23, 12, 7, w=1.9), affinity.scale(C(12, 4, 2.5), 1, 1.5), *[f(move(rot(affinity.scale(C(12, 12, 2.3), 1, 1.75), 38), 4.6, y - 12)) for y in (9.2, 14, 18.8) for f in (lambda s: s, flip)])),
    'mining_fortune': (0xE053, GEM),
    'foraging_fortune': (0xE054, U(LEAF.difference(L(6, 18.5, 16.5, 7.5, w=1.6)), L(1.8, 22.6, 5.4, 19, w=2))),
    'hunting_fortune': (0xE05B, U(rot(U(arc(12, 12, 9.6, 180, 360, 2.4), L(2.4, 12, 21.6, 12, w=1.3), L(12, 21, 12, 3, w=1.9)), 45), rot(move(size(SHOOT, .62, 12, 1), 0, -1.4), 45))),
    'area': (0xE067, U(HEX.difference(size(HEX, .76)), R(12, 12, 4.9, 2.2))),
    'airborne': (0xE070, curve((1, 3.5), (5, 10, 22, 3, 23, 17), (19.5, 15.2, 17, 16), (18, 18, 18, 20.5), (14.5, 17.8, 11.8, 17.6), (12.4, 19.4, 12, 21.4), (3.5, 18, 1, 3.5))),
    'animal': (0xE071, U(curve((3.4, 1.8), (6, 2.8, 8.4, 5), (12, 4, 15.6, 5), (18, 2.8, 20.6, 1.8), (22.5, 9, 21, 14), (18, 22, 12, 22.3), (6, 22, 3, 14), (1.5, 9, 3.4, 1.8))).difference(U(C(8.3, 12, 1.7), C(15.7, 12, 1.7), P(10, 16, 14, 16, 12, 18.6)))),
    'aquatic': (0xE072, U(*[LineString([(1.8 + i * .85, y + 1.9 * math.sin(i / 24 * 4 * math.pi)) for i in range(25)]).buffer(1.35) for y in (5.4, 12, 18.6)])),
    'arcane': (0xE073, U(P(12, .8, 21.7, 17.6, 2.3, 17.6), P(12, 23.2, 21.7, 6.4, 2.3, 6.4)).difference(C(12, 12, 3))),
    'arthropod': (0xE074, U(C(12, 15.2, 5), C(12, 8.2, 3.3), *[f(L(*q, w=1.7)) for q in ((13, 9, 17.5, 6, 18.5, 1.5), (14, 11, 20, 9.5, 23, 5.5), (15, 13.5, 20.5, 14.5, 22.8, 19), (14.5, 16, 18.4, 18.5, 18.8, 23)) for f in (lambda s: s, flip)])),
    'construct': (0xE075, U(R(12, 12, 8.3, 4.6), around(B(9.9, .8, 4.2, 5, .6), 8))),
    'cubic': (0xE076, HEX.difference(U(L(12, 12, 12, 24, w=1.6), L(12, 12, 1.6, 6, w=1.6), L(12, 12, 22.4, 6, w=1.6)))),
    'elusive': (0xE077, U(EYE.difference(size(EYE, .72)), C(12, 12, 3.2)).difference(L(3, 21.5, 21, 2.5, w=4.6)).union(L(4, 20.4, 20, 3.6, w=2))),
    'ender': (0xE078, C(12, 12, 11).difference(affinity.scale(size(EYE, .84), 1, .92)).union(affinity.scale(C(12, 12, 2.3), 1, 1.75))),
    'frozen': (0xE079, U(P(12, .8, 17.2, 8, 14.6, 23.2, 9.4, 23.2, 6.8, 8), P(4.4, 8, 7.4, 13, 8.2, 23.2, 3.4, 23.2, 1.6, 13), P(19.6, 8, 22.4, 13, 20.6, 23.2, 15.8, 23.2, 16.6, 13)).difference(L(12, 5, 12, 17, w=1.3))),
    'glacial': (0xE07A, P(9.5, 2.5, 14.3, 11, 16.5, 7.8, 23.4, 21.5, .6, 21.5).difference(P(5.9, 11.8, 8.3, 10.3, 9.8, 12.8, 11.6, 10.4, 13.5, 12.6, 14.6, 13.8, 12.2, 14.4, 9.8, 16.6, 7.8, 13.6, 4.4, 15.2))),
    'humanoid': (0xE07B, U(C(12, 6.2, 5), curve((2.5, 22.5), (2.5, 13, 12, 13), (21.5, 13, 21.5, 22.5)))),
    'infernal': (0xE07C, U(curve((2, 1.5), (3, 6.4, 7.4, 6.2), (12, 4.6, 16.6, 6.2), (21, 6.4, 22, 1.5), (24, 9, 20.4, 11.4), (20, 19, 12, 22.8), (4, 19, 3.6, 11.4), (0, 9, 2, 1.5))).difference(U(P(6.6, 11, 10.8, 13.4, 7.6, 14.6), P(17.4, 11, 13.2, 13.4, 16.4, 14.6), L(9.4, 18, 14.6, 18, w=1.4)))),
    'magmatic': (0xE07D, U(P(8, 10.5, 16, 10.5, 23.2, 22.5, .8, 22.5).difference(curve((10, 10), (14, 10), (14.6, 14.6, 12.8, 14.6), (12.4, 18, 11, 18), (9.8, 18, 10, 10))), L(12, 8, 12, 2.2, w=2.2), L(7.8, 7.8, 5.4, 3.8, w=2.2), L(16.2, 7.8, 18.6, 3.8, w=2.2))),
    'mythological': (0xE07E, U(P(12, .8, 22.8, 6.6, 22.8, 8.4, 1.2, 8.4, 1.2, 6.6), B(3.4, 9.8, 3.2, 8.4), B(10.4, 9.8, 3.2, 8.4), B(17.4, 9.8, 3.2, 8.4), B(1.2, 19.6, 21.6, 3.2))),
    'pest': (0xE07F, BUG),
    'shielded': (0xE080, SHIELD.difference(size(SHIELD, .74)).union(size(PLUS, .66))),
    'skeletal': (0xE081, rot(U(B(10.2, 4, 3.6, 16), C(9.4, 3.6, 3), C(14.6, 3.6, 3), C(9.4, 20.4, 3), C(14.6, 20.4, 3)), 45)),
    'spooky': (0xE082, U(affinity.scale(C(12, 13.8, 8.6), 1.28, 1), B(10.8, 1.4, 2.8, 5, .8)).difference(U(P(5.2, 13, 7.6, 8.8, 10, 13), P(14, 13, 16.4, 8.8, 18.8, 13), P(5, 15.8, 8, 17, 10, 15.8, 12, 17.2, 14, 15.8, 16, 17, 19, 15.8, 15.6, 20, 8.4, 20)))),
    'subterranean': (0xE083, rot(U(B(7.6, .8, 8.8, 2.8, 1), B(10.7, 2, 2.6, 11), curve((6.8, 12), (17.2, 12), (18, 19.5, 12, 23.4), (6, 19.5, 6.8, 12))), 38)),
    'undead': (0xE084, U(curve((4.6, 20), (4.6, 9), (4.6, 1.4, 12, 1.4), (19.4, 1.4, 19.4, 9), (19.4, 20)), B(1.6, 20, 20.8, 2.8, .9)).difference(U(B(10.9, 5.4, 2.2, 10.4), B(7.9, 8, 8.2, 2.2)))),
    'wither': (0xE085, U(B(7.2, 1.2, 9.6, 9.6, .8), B(.6, 7.4, 5.4, 5.8, .6), B(18, 7.4, 5.4, 5.8, .6), B(2, 14.2, 20, 2.6), B(10.6, 10, 2.8, 13.2), B(6.4, 18.4, 11.2, 2.2)).difference(U(B(8.8, 4.6, 2.2, 2.2), B(13, 4.6, 2.2, 2.2), B(9.4, 8.2, 5.2, 1.1)))),
    'woodland': (0xE086, TREE),
    'critter': (0xE087, U(*[f(s) for s in (curve((12.6, 11), (13.5, 2, 22.8, 2.4), (23.6, 11.5, 12.6, 12.4)), curve((12.6, 13), (21, 13, 20.4, 18.4), (18.6, 23.4, 12.6, 15.6))) for f in (lambda s: s, flip)], B(11.1, 6, 1.8, 14, .8), L(12, 6.4, 14.6, 2, w=1.2), L(12, 6.4, 9.4, 2, w=1.2))),
    'timid': (0xE088, U(C(12, 16, 7.2), rot(affinity.scale(C(8.4, 6.2, 2.5), 1, 2.35), -8, 8.4, 8), rot(affinity.scale(C(15.6, 6.2, 2.5), 1, 2.35), 8, 15.6, 8)).difference(U(C(9.2, 15, 1.4), C(14.8, 15, 1.4), P(10.6, 18, 13.4, 18, 12, 19.8)))),
    'sun': (0x2600, U(C(12, 12, 5.2), around(B(10.9, .8, 2.2, 4.4, .8), 8))),
    'moon': (0x263D, C(11, 12, 10.6).difference(C(16.4, 9, 9))),
    'four_star': (0x2726, SPARK),
    'clover': (0x2618, U(*[rot(move(size(HEART, .5, 12, 21.5), 0, -9.4), a, 12, 12) for a in (0, 118, -118)], L(12, 12, 14.6, 23, w=2))),
    'ironman': (0x2672, U(*[rot(U(arc(12, 12, 8.8, -150, -58, 2.5), move(rot(size(SHOOT, .66, 12, 5), 122, 12, 5), 5.6, .2)), a) for a in (0, 120, 240)])),
}

# The plain symbols Hypixel used before, and still does in places. Not the rift's ф, which is also a letter.
SAME = {0x23E3: 'area', 0x2764: 'health', 0x2748: 'defense', 0x270E: 'intelligence', 0x2620: 'crit_damage', 0x2694: 'attack_speed',
        0x272F: 'magic_find', 0x2727: 'pristine', 0x2E15: 'mining_speed', 0x2623: 'crit_chance', 0x2741: 'overbloom', 0x2AFD: 'ferocity', 0x267B: 'ironman'}

UNIT, TOP, SIDE = 34, 775, 40  # font units to a grid square, where the grid's top is, and air each side


def build(path):
    glyphs, metrics, cmap = {'.notdef': TTGlyphPen(None).glyph()}, {'.notdef': (0, 0)}, {}
    for name, (code, shape) in ICONS.items():
        shape = shape.simplify(.03)
        x0, _, x1, _ = shape.bounds
        pen = TTGlyphPen(None)
        for poly in getattr(shape, 'geoms', [shape]):
            if poly.is_empty or poly.area < .15:
                continue
            poly = orient(poly, 1)  # turned over by the flip below, to run the way fonts want
            for ring in (poly.exterior, *poly.interiors):
                pts = [(round((x - x0) * UNIT + SIDE), round(TOP - y * UNIT)) for x, y in list(ring.coords)[:-1]]
                pen.moveTo(pts[0])
                for p in pts[1:]:
                    pen.lineTo(p)
                pen.closePath()
        glyphs[name] = pen.glyph()
        metrics[name] = (round((x1 - x0) * UNIT + SIDE * 2), SIDE)
        cmap[code] = name
    cmap.update(SAME)
    fb = FontBuilder(1000, isTTF=True)
    fb.setupGlyphOrder(list(glyphs))
    fb.setupCharacterMap(cmap)
    fb.setupGlyf(glyphs)
    fb.setupHorizontalMetrics(metrics)
    # The same as Figtree's, so both sit on one line.
    fb.setupHorizontalHeader(ascent=950, descent=-250)
    fb.setupNameTable({'familyName': 'Clover Symbols', 'styleName': 'Regular'})
    fb.setupOS2(sTypoAscender=950, sTypoDescender=-250, usWinAscent=950, usWinDescent=250)
    fb.setupPost()
    fb.save(path)


if __name__ == '__main__':
    build(sys.argv[1])
