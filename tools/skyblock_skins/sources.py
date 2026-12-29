#!/usr/bin/env python3
"""Lists where SkyBlock's items come from other than crafting: shops, drops, trades and Kat's upgrades.

    python3 tools/skyblock_skins/sources.py <NotEnoughUpdates-REPO snapshot>

Run recipes.py first: "items" only holds what recipes.json does not. An item there is written the same way.
  shops   item -> [who, how many, [what it costs], area]
  drops   item -> [mob, how many, chance as text or "", area, level]
  trades  item -> [what it costs]
  kat     pet  -> [coins, seconds, the pet before, [what else it takes]]
  people  name -> [area, x, y, z]
  pets    items that are pets, whose id ends in the rarity
  soul    items that can't be sold to other players
  wiki    item -> its page, where that is not its name
"""
import json
import re
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))
from recipes import describe  # noqa: E402

ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets"
OUT = ASSETS / "clover_ask/sources.json"
PEOPLE = re.compile(r"_(NPC|MONSTER|SC|BOSS|MINIBOSS|ANIMAL|MAYOR|MYTHOLOGICAL)$")


def plain(text):
    return re.sub("§.", "", text or "").strip()


def part(text):
    """An item with how many: "ICE:32" is 32 ice, and an id alone is one."""
    m = re.fullmatch(r"(.+):([\d.]+)", text)
    return (m[1], max(1, int(float(m[2])))) if m else (text, 1)


def whole(text):
    id, n = part(text)
    return id if n == 1 else f"{id}:{n}"


def main(snapshot):
    items = {f.stem: json.loads(f.read_text("utf8")) for f in Path(snapshot, "items").glob("*.json")}
    areas = json.loads(Path(snapshot, "constants/islands.json").read_text("utf8"))["area_names"]
    areas |= {"mining_1": "Gold Mine", "foraging_2": "Galatea", "dungeon": "The Catacombs", "dynamic": ""}
    have = json.loads((ASSETS / "clover_recipes/recipes.json").read_text("utf8"))["items"]
    # Bazaar ids that differ from the ids here: enchanted books and shards.
    stocks = {e["id"]: e["stock"] for e in json.loads(Path(snapshot, "constants/bazaarstocks.json").read_text("utf8"))}
    shops, drops, trades, kat, people, wiki, soul, pets, bazaar = {}, {}, {}, {}, {}, {}, [], [], {}
    named = {}
    for key, item in sorted(items.items()):
        area = areas.get(item.get("island"), "")
        name = re.sub(r" \([^)]*\)$", "", plain(item["displayname"]))
        if PEOPLE.search(key) or item.get("x") is not None:
            if item.get("x") is not None:
                people.setdefault(name, [area, item["x"], item["y"], item["z"]])
        else:
            if "[Lvl" in item["displayname"] and re.search(r";[0-5]$", key):
                pets.append(key)
            if key not in have:
                named[key] = describe(key, item)
            if "soulbound" in plain(" ".join(item["lore"])).lower():
                soul.append(key)
            page = next((u.split("/w/", 1)[1] for u in item.get("info", []) if "/w/" in u), None)
            if page and page.replace("_", " ") != plain(item["displayname"]):
                wiki[key] = page
            if stocks.get(key, key) != key:
                bazaar[key] = stocks[key]
        for r in item.get("recipes") or []:
            kind = r.get("type")
            if kind == "npc_shop":
                id, n = part(r["result"])
                shops.setdefault(id, []).append([name, n, [whole(c) for c in r["cost"]], area])
            elif kind == "trade":
                id, n = part(r["result"])
                trades.setdefault(id, []).append([whole(r["cost"]), n])
            elif kind == "katgrade":
                kat[r["output"]] = [r["coins"], r["time"], r["input"], [whole(i) for i in r.get("items", [])]]
            elif kind == "drops":
                mob, where = plain(r["name"]), areas.get(r.get("panorama"), "")
                for d in r["drops"]:
                    d = d if isinstance(d, dict) else {"id": d}
                    id, n = part(d["id"])
                    entry = [mob, n, str(d.get("chance") or ""), where, r.get("level") or 0]
                    if entry not in drops.setdefault(id, []):
                        drops[id].append(entry)
    dump = lambda v: json.dumps(v, ensure_ascii=False, separators=(",", ":"))
    OUT.parent.mkdir(parents=True, exist_ok=True)
    # What the RNG meter asks for before it hands the drop over: Slayer XP, or Dungeon Score.
    bosses = dict(zip("1234567", ("Bonzo", "Scarf", "The Professor", "Thorn", "Livid", "Sadan", "Necron")))
    score = json.loads(Path(snapshot, "constants/rngscore.json").read_text("utf8"))
    rng = {}
    for boss, table in score["slayer"].items():
        for i, n in table.items(): rng.setdefault(i, []).append([boss, n])
    for floor, table in score["catacombs"].items():
        for i, n in table.items(): rng.setdefault(i, []).append([bosses[floor[1]] + (" (Master Mode)" if floor[0] == "M" else ""), n])
    parts = dict(items=named, shops=shops, drops=drops, trades=trades, kat=kat, people=people, wiki=wiki, bazaar=bazaar, rng=rng)
    OUT.write_text('{\n"_source":"NotEnoughUpdates/NotEnoughUpdates-REPO, made by tools/skyblock_skins/sources.py",\n'
                   '"_license":"MIT License, Copyright (c) NotEnoughUpdates contributors",\n"soul":' + dump(soul) + ',\n"pets":' + dump(pets) + ",\n"
                   + ",\n".join(f'"{k}":{{\n' + ",\n".join(dump(a) + ":" + dump(b) for a, b in v.items()) + "\n}" for k, v in parts.items()) + "\n}\n", "utf8")
    print({k: len(v) for k, v in parts.items()}, "soul", len(soul), "pets", len(pets), OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main(sys.argv[1])
