"""Makes clover_ask/museum.json, what the Museum takes, from a NotEnoughUpdates-REPO snapshot.

    python3 -I tools/skyblock_skins/museum.py <snapshot>

Special Items are left out: they give no SkyBlock XP and only 48 fit.
"""
import json, sys
from pathlib import Path

snapshot = Path(sys.argv[1])
m = json.loads((snapshot / "constants/museum.json").read_text())
called = {v: k for k, v in m["set_exceptions"].items()}


def title(id):
    name = called.get(id, id)
    words = " ".join(w if w in ("XII", "XIII") else w.capitalize() for w in name.split("_")).replace(" Of ", " of ").replace(" The ", " the ")
    pieces = m["sets_to_items"][id]
    if any(w in name for w in ("ARMOR", "SUIT", "OUTFIT", "TUXEDO", "EQUIPMENT")):
        return words
    worn = any(p.endswith(("_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS")) or p.startswith(("HELMET", "BOOTS")) for p in pieces)
    return words + (" Armor" if worn else " Equipment")


out = {}
for category, ids in m["items"].items():
    if category == "special":
        continue
    for id in ids:
        o = {"in": category, "xp": m["itemToXp"].get(id, 0)}
        if id in m["children"]:
            o["below"] = m["children"][id]
        if id in m["sets_to_items"]:
            o |= {"name": title(id), "icon": m["armor_to_id"][id], "set": m["sets_to_items"][id]}
        out[id] = o
Path("src/main/resources/assets/clover_ask/museum.json").write_text(json.dumps({"items": out, "same": m["mapped_ids"]}, separators=(",", ":")).replace('},"', '},\n"') + "\n")
print(len(out), [o["name"] for o in out.values() if "set" in o])
