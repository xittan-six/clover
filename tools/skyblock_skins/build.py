"""Makes clover_skins/skyblock_skins.json: every SkyBlock item, backpack, power orb, minion and pet skin,
and the ids of the items each one goes on.

    python3 tools/skyblock_skins/build.py <NotEnoughUpdates-REPO folder> <meowdding skulls.json>

A skin's own description says what it applies to, in words. They are turned into item ids here, and
anything that can't be is an error, so a skin never quietly ends up on nothing. Pets are "PET:<type>",
since every pet has the id PET, and minions are "MINION", since a minion skin goes on any of them.
"""
import json
import pathlib
import re
import sys

OUT = pathlib.Path(__file__).parents[2] / "src/main/resources/assets/clover_skins/skyblock_skins.json"

BACKPACKS = ["SMALL_BACKPACK", "MEDIUM_BACKPACK", "LARGE_BACKPACK", "GREATER_BACKPACK", "JUMBO_BACKPACK"]
KUUDRA_TIERS = ["", "HOT_", "BURNING_", "FIERY_", "INFERNAL_"]
# Wordings that name a group rather than an item.
GROUPS = {
    "Backpacks": BACKPACKS,
    "Perfect Helmets": [f"PERFECT_HELMET_{i}" for i in range(1, 14)],
    "any tier of Perfect Helmet": [f"PERFECT_HELMET_{i}" for i in range(1, 14)],
    "any type of Dragon Helmet": [f"{d}_DRAGON_HELMET" for d in
                                  ("SUPERIOR", "STRONG", "WISE", "YOUNG", "OLD", "PROTECTOR", "UNSTABLE", "HOLY")],
    "all tiers of the Helianthus Helmet upgrade line":
        ["MELON_HELMET", "CROPIE_HELMET", "SQUASH_HELMET", "FERMENTO_HELMET", "HELIANTHUS_HELMET"],
}
# In the animated heads but without an item file of their own.
EXTRA = {"GEMSTONE_GAUNTLET_GOLDEN": ("Golden Gemstone Gauntlet Skin", ["GEMSTONE_GAUNTLET"])}
CARRIED = re.compile(r"BACKPACK|_ORB$|UMBERELLA|GAUNTLET|^PET:|^MINION$")


def plain(text):
    return re.sub("§.", "", text)


def key(name):
    """Names compared without the star glyph dungeon items carry, which is not in every font."""
    return re.sub(r"[^\w' ]", "", name).strip()


def main(repo, skulls):
    items = {}
    for file in sorted(pathlib.Path(repo, "items").glob("*.json")):
        item = json.loads(file.read_text())
        items[item["internalname"]] = item
    names = {}
    for id_, item in items.items():
        names.setdefault(key(plain(item["displayname"])), []).append(id_)
    pets = {}
    for id_, item in items.items():
        if "[Lvl" in item["displayname"] and ";" in id_:
            pets[plain(item["displayname"]).split("] ")[1].strip()] = id_.split(";")[0]

    def resolve(text):
        if text in GROUPS:
            return GROUPS[text]
        out = []
        tiers = text.startswith("any tier of ")
        for name in re.split(r", and |, | and ", text.removeprefix("any tier of ")):
            found = [i for i in names.get(key(name), []) if ";" not in i]
            if not found:
                raise SystemExit(f"nothing is called {name!r}")
            for id_ in found:
                out += [t + id_ for t in KUUDRA_TIERS] if tiers else [id_]
        missing = [i for i in out if i not in items]
        if missing:
            raise SystemExit(f"not items: {missing}")
        return list(dict.fromkeys(out))

    skins = []
    for id_, item in items.items():
        lore = " ".join(plain(line) for line in item.get("lore", []))
        texture = re.search(r'Value:\\?"([A-Za-z0-9+/=]+)', item["nbttag"])
        if id_.endswith("_PERSONALITY"):
            on = ["MINION"]
        elif id_.startswith("PET_SKIN_"):
            kinds = re.search(r"applied to (.*?) ?(?:pets?)?\.", lore).group(1)
            on = ["PET:" + pets[k] for k in re.split(r", and |, | and ", kinds)]
        else:
            said = re.search(r"[Ss]kin can (?:only )?be applied to (.*?)(?:\.(?: |$)|  )", lore)
            if not said:
                continue
            on = resolve(said.group(1))
        if not texture:
            raise SystemExit(f"{id_} has no texture")
        skins.append({"id": id_, "name": plain(item["displayname"]), "texture": texture.group(1), "items": on})
    animated = json.loads(pathlib.Path(skulls).read_text())
    for id_, (name, on) in EXTRA.items():
        skins.append({"id": id_, "name": name, "texture": animated[id_]["textures"][0].split(":")[-1], "items": on})
    for skin in skins:
        skin["worn"] = not all(CARRIED.search(i) for i in skin["items"])
    skins.sort(key=lambda s: (s["name"], s["id"]))
    OUT.write_text(json.dumps({
        "_source": "NotEnoughUpdates/NotEnoughUpdates-REPO items/, made by tools/skyblock_skins/build.py",
        "_license": "MIT License, Copyright (c) NotEnoughUpdates contributors",
        "skins": skins}, separators=(",", ":"), ensure_ascii=False))
    print(len(skins), "skins")


main(*sys.argv[1:])
