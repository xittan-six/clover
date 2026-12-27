#!/usr/bin/env python3
"""Lists every SkyBlock crafting and forge recipe, with the items in them.

    python3 tools/skyblock_skins/recipes.py <NotEnoughUpdates-REPO snapshot>

An item is [name, item it is drawn as, then what else its look needs]: "m:" one of Hypixel's
models, "s:" the code of a head's skin, "c:" a leather colour, "g" a glint, "r:" what it takes to craft it.
A recipe is [result, how many, seconds in the forge or 0, its slots]. A crafting recipe has nine slots.
"""
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from before_pack import COLOURS, modern, skin  # noqa: E402

OUT = Path(__file__).resolve().parents[2] / "src/main/resources/assets/clover_recipes/recipes.json"
ROMAN = ["", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"]
GRID = [r + c for r in "ABC" for c in "123"]
MORE = {
    "wood": "oak_planks", "tallgrass": "short_grass", "brick_block": "bricks", "nether_brick": "nether_bricks",
    "netherbrick": "nether_brick", "netherrack": "netherrack", "slime": "slime_block", "snow_layer": "snow", "snow": "snow_block",
    "stonebrick": "stone_bricks", "quartz_ore": "nether_quartz_ore", "lit_pumpkin": "jack_o_lantern", "mob_spawner": "spawner",
    "golden_rail": "powered_rail", "grass": "grass_block", "hardened_clay": "terracotta", "trapdoor": "oak_trapdoor",
    "fence": "oak_fence", "fence_gate": "oak_fence_gate", "wooden_door": "oak_door", "wooden_slab": "oak_slab", "stone_slab": "smooth_stone_slab",
    "wooden_pressure_plate": "oak_pressure_plate", "sign": "oak_sign", "boat": "oak_boat", "bed": "red_bed", "melon_block": "melon", "stone_slab2": "red_sandstone_slab",
    "carrot_on_a_stick": "carrot_on_a_stick", "record_13": "music_disc_13", "end_bricks": "end_stone_bricks", "spawn_egg": "pig_spawn_egg",
    "monster_egg": "infested_stone", "log2": "acacia_log", "leaves2": "acacia_leaves", "stained_hardened_clay": "white_terracotta",
    "magma": "magma_block", "fireworks": "firework_rocket", "chicken_spawn_egg": "chicken_spawn_egg", "flower_pot": "flower_pot",
    "end_portal_frame": "end_portal_frame", "piston_extension": "piston", "red_mushroom_block": "red_mushroom_block",
}
# Banners and dyes count their colours from the other end.
DYED = COLOURS[::-1]
STONES = ["stone", "granite", "polished_granite", "diorite", "polished_diorite", "andesite", "polished_andesite"]
GROUND = {"sand": ["sand", "red_sand"], "dirt": ["dirt", "coarse_dirt", "podzol"], "stone": STONES,
          "log2": ["acacia_log", "dark_oak_log"], "leaves2": ["acacia_leaves", "dark_oak_leaves"],
          "coal": ["coal", "charcoal"], "golden_apple": ["golden_apple", "enchanted_golden_apple"], "sponge": ["sponge", "wet_sponge"],
          "quartz_block": ["quartz_block", "chiseled_quartz_block", "quartz_pillar"], "tallgrass": ["dead_bush", "short_grass", "fern"]}


def look(item, damage):
    name = item.removeprefix("minecraft:")
    if name == "banner":
        return DYED[damage % 16] + "_banner"
    if name in GROUND:
        return GROUND[name][damage % len(GROUND[name])]
    if name in ("planks", "sapling", "log", "leaves") and damage % 8 > 3 and name in ("planks", "sapling"):
        return ("acacia_" if damage % 8 == 4 else "dark_oak_") + name
    if name in MORE:
        return MORE[name]
    try:
        return modern(item, damage)
    except IndexError:
        return modern(item, 0)


def describe(key, item):
    nbt = item.get("nbttag", "")
    base = look(item["itemid"], item.get("damage", 0))
    name = re.sub(r"§7\[Lvl \{LVL}] |\[Lvl \{LVL}] ", "", item["displayname"])
    # Every book has the same name, and its id says which enchantment is in it.
    if name.endswith("Enchanted Book") and ";" in key:
        what, level = key.split(";")
        name = f"{name[:2]}{what.replace('_', ' ').title()} {ROMAN[int(level)]} Book"
    out = [name, base]
    m = re.search(r'ItemModel:"hypixel_skyblock:([^"]+)"', nbt)
    if m:
        out.append("m:" + m[1])
    if base == "player_head" and (s := skin(nbt)):
        out.append("s:" + s)
    m = re.search(r"display:\{.*?color:(\d+)", nbt)
    if m and base.startswith("leather_"):
        out.append("c:" + m[1])
    if "ench:[" in nbt:
        out.append("g")
    if item.get("crafttext"):
        out.append("r:" + re.sub(r"^Requires:? *", "", re.sub("§.", "", item["crafttext"])))
    return out


def main(snapshot):
    items = {f.stem: json.loads(f.read_text("utf8")) for f in Path(snapshot, "items").glob("*.json")}
    recipes, seen = [], set()

    def add(out, count, seconds, slots):
        slots = [re.sub(r":1$", "", re.sub(r"\.0$", "", s)) for s in slots]
        entry = [out, int(count), int(seconds), slots]
        if out in items and any(slots) and json.dumps(entry) not in seen:
            seen.add(json.dumps(entry))
            recipes.append(entry)

    for key, item in sorted(items.items()):
        found = ([item["recipe"]] if item.get("recipe") else []) + item.get("recipes", [])
        for r in found:
            kind = r.get("type", "crafting")
            if kind == "crafting":
                add(r.get("overrideOutputId") or key, r.get("count", 1), 0, [r.get(s, "") for s in GRID])
            elif kind == "forge":
                add(r.get("overrideOutputId") or key, r.get("count", 1), max(1, r.get("duration", 1)), r["inputs"])
    used = {r[0] for r in recipes} | {s.rsplit(":", 1)[0] if re.search(r":[\d.]+$", s) else s for r in recipes for s in r[3] if s}
    missing = sorted(u for u in used if u not in items)
    named = {k: describe(k, items[k]) for k in sorted(used) if k in items}
    dump = lambda v: json.dumps(v, ensure_ascii=False, separators=(",", ":"))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text('{\n"_source":"NotEnoughUpdates/NotEnoughUpdates-REPO items/, made by tools/skyblock_skins/recipes.py",\n'
                   '"_license":"MIT License, Copyright (c) NotEnoughUpdates contributors",\n"items":{\n'
                   + ",\n".join(dump(k) + ":" + dump(v) for k, v in named.items())
                   + '\n},\n"recipes":[\n' + ",\n".join(map(dump, recipes)) + "\n]}\n", "utf8")
    print(len(recipes), "recipes,", sum(r[2] > 0 for r in recipes), "in the forge,", len(named), "items, unknown:", missing)


if __name__ == "__main__":
    main(sys.argv[1])
