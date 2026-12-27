#!/usr/bin/env python3
"""Lists what SkyBlock's items looked like before Hypixel gave them models of its own.

    python3 tools/skyblock_skins/before_pack.py <NotEnoughUpdates-REPO snapshot> ...

Give it unpacked copies of the repository from different dates, oldest first, ending with today's.
An item is listed when today's copy has one of Hypixel's models and an earlier one does not.
A head is written as the code of its skin, anything else as the item it used to be drawn as.
"""
import base64
import json
import re
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "src/main/resources/assets/clover_skins/before_pack.json"
HYPIXEL = 'ItemModel:"hypixel'

# The names items had in 1.8, which is how the repository writes them.
RENAMED = {
    "web": "cobweb", "deadbush": "dead_bush", "firework_charge": "firework_star", "yellow_flower": "dandelion",
    "wooden_button": "oak_button", "speckled_melon": "glistering_melon_slice", "melon": "melon_slice",
    "reeds": "sugar_cane", "waterlily": "lily_pad", "noteblock": "note_block", "snow_layer": "snow",
}
COLOURS = ["white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray", "light_gray", "cyan",
           "purple", "blue", "brown", "green", "red", "black"]
DYES = ["ink_sac", "red_dye", "green_dye", "cocoa_beans", "lapis_lazuli", "purple_dye", "cyan_dye", "light_gray_dye",
        "gray_dye", "pink_dye", "lime_dye", "yellow_dye", "light_blue_dye", "magenta_dye", "orange_dye", "bone_meal"]
FLOWERS = ["poppy", "blue_orchid", "allium", "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy"]
TALL = ["sunflower", "lilac", "tall_grass", "large_fern", "rose_bush", "peony"]
WOODS = ["oak", "spruce", "birch", "jungle"]
SKULLS = ["skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head"]
FISH = ["cod", "salmon", "tropical_fish", "pufferfish"]
PRISMARINE = ["prismarine", "prismarine_bricks", "dark_prismarine"]


def modern(item, damage):
    name = item.removeprefix("minecraft:")
    lists = {"dye": DYES, "red_flower": FLOWERS, "double_plant": TALL, "skull": SKULLS, "prismarine": PRISMARINE,
             "fish": FISH, "cooked_fish": ["cooked_cod", "cooked_salmon"]}
    if name in lists:
        return lists[name][damage]
    if name in ("leaves", "log", "planks", "sapling"):
        return f"{WOODS[damage % 4]}_{name}"
    if name in ("wool", "stained_glass", "stained_glass_pane", "carpet"):
        return f"{COLOURS[damage]}_{name}"
    return RENAMED.get(name, name)


def skin(nbt):
    m = re.search(r'textures:\[(?:0:)?\{[^}]*Value:"([^"]+)"', nbt)
    if not m:
        return None
    text = base64.b64decode(m[1] + "=" * (-len(m[1]) % 4)).decode("utf8", "replace")
    m = re.search(r"/texture/([0-9a-f]{32,})", text)
    return m[1] if m else None


def main(snapshots):
    before, now = {}, {}
    for folder in snapshots:
        now = {f.stem: json.loads(f.read_text("utf8")) for f in Path(folder, "items").glob("*.json")}
        before.update({k: o for k, o in now.items() if HYPIXEL not in o.get("nbttag", "")})
    out = {}
    for key, item in sorted(now.items()):
        old = before.get(key)
        if HYPIXEL not in item.get("nbttag", "") or not old:
            continue
        look = modern(old["itemid"], old.get("damage", 0))
        if look == "player_head":
            look = skin(old["nbttag"])
        if not look or look == "paper" and "paper" in item["itemid"]:
            continue
        out[key] = look
    lines = ",\n".join(f"{json.dumps(k)}:{json.dumps(v)}" for k, v in out.items())
    OUT.write_text('{\n"_source":"NotEnoughUpdates/NotEnoughUpdates-REPO items/, made by tools/skyblock_skins/before_pack.py",\n'
                   '"_license":"MIT License, Copyright (c) NotEnoughUpdates contributors",\n"items":{\n' + lines + "\n}}\n", "utf8")
    print(len(out), "items,", sum(len(v) >= 32 for v in out.values()), "heads")


if __name__ == "__main__":
    main(sys.argv[1:])
