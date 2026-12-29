"""Makes clover_ask/talismans.json: every accessory, which of them replace each other, and how to get
those no recipe, shop or drop list covers.  Run: python3 -I talismans.py <NEU snapshot>

{"families": [[entry, ...], ...]}, lowest tier first, with entry =
{"id", "rarity", "power", "use"?: what it takes to use, "same"?: [ids that count as the same one],
 "hours"?: a rough time to earn it yourself, "how"?: [steps]}
"""
import json, re, sys
from pathlib import Path

neu = Path(sys.argv[1])
here = Path(__file__).resolve().parents[2] / 'src/main/resources/assets/clover_ask'
misc = json.loads((neu / 'constants/misc.json').read_text('utf8'))
src = json.loads((here / 'sources.json').read_text('utf8'))
POWER = dict(COMMON=3, UNCOMMON=5, RARE=8, EPIC=12, LEGENDARY=16, MYTHIC=22)
# Admin items, ones that only work in the Rift, ones no longer given out, and broken forms of another one.
SKIP = set(misc['ignored_talisman']) | {'PERSONAL_COMPACTOR_4000', 'PERSONAL_COMPACTOR_5000', 'PERSONAL_COMPACTOR_6000',
        'PERSONAL_COMPACTOR_7000', 'BROKEN_PIGGY_BANK', 'CRACKED_PIGGY_BANK'}

RACE = "The course is easier with speed and a Grappling Hook. Try each race slowly once to learn the way."
CHOC = "Chocolate builds up on its own in the Chocolate Factory (/cf), so keep upgrading your rabbits."
DARK = "Bid for it in the Dark Auction, which Sirius holds in the Wilderness every three SkyBlock days at midnight."
SHEN = "Be one of the highest bidders in Shen's Auction when it ends. Ironman profiles have an auction of their own."
RIFT = "Enter the Rift through the Wizard Tower in the Hub."
VISIT = "Visitors come to your Garden. The mayor in office can be one of them, and accepting each different mayor's offer once counts."
CORPSE = "Find and loot frozen corpses in Glacite Mineshafts."
CENTURY = "Only during the Raffle of the Century, a rare event."
KUUDRA = "Kuudra is fought in the Crimson Isle, from Kuudra's skull."

HAND = {
    'SAFETY_BADGE': (.05, "Reach SkyBlock Level 10.", "Finish the Account Security quest in the Community Center in the Hub."),
    'ARCHAEOLOGIST_COMPASS': (.05, "Talk to the Archaeologist in the Spider's Den to start the Relics quest.", "If you had already started it, buy it from Rusty in the Gold Mine for 20,000 coins."),
    'KING_TALISMAN': (1.2, "Talk to the king in the Royal Palace in the Dwarven Mines.", "The king changes every SkyBlock day, which is 20 minutes. Talk to all seven.", "It shows up in your inventory after the seventh."),
    'JAKE_PLUSHIE': (6, "Unlock the Garden, and accept what Beth asks for each time she visits, three times.", "She sends you to 175, 42, -470 in the Glowing Mushroom Cave. Break the block there to find the lab.", "Tell Beth on her next visit, then confront Jake."),
    'JACOBUS_REGISTER': (2, "Buy 10 Accessory Bag slots from Jacobus in the Hub. They come to 3,350,000 coins, and you want the slots anyway."),
    'BOOK_OF_PROGRESSION': (6, "Reach SkyBlock Level 25.", "It gets better on its own: uncommon at level 100, rare at 200, epic at 300, legendary at 400 and mythic at 500."),
    'BEASTSLAYERS_CODEX': (30, "Reach Bestiary Milestone 50, then talk to Bramass Beastslayer.", "Milestones come from kills of every kind of mob, so a few of each goes further than many of one. See /bestiary.", "It goes up a rarity every 50 milestones, up to mythic at 300."),
    'CAT_TALISMAN': (.8, "Talk to Guildford in the Dungeon Hub, and finish one of the races 4/4. Each go has a shorter time limit.", RACE),
    'LYNX_TALISMAN': (1.8, "Finish two of the Dungeon Hub races 4/4.", RACE),
    'CHEETAH_TALISMAN': (3.5, "Finish three of the Dungeon Hub races 4/4.", RACE),
    'WOLF_PAW': (.4, "Finish the Woods Race in The Park in 32 seconds or less, then talk to Gustave.", "Speed gear makes this easier."),
    'PIGS_FOOT': (.6, "Beat Guber's End Race in The End in 48 seconds or less.", "Speed gear helps a lot."),
    'FROZEN_CHICKEN': (.8, "Talk to Gulliver in Jerry's Workshop, and run the Chicken Race up to its third Cluckpoint.", "Only while Jerry's Workshop is open, late in each SkyBlock year."),
    'MELODY_HAIR': (3, "Talk to Melody in the Savanna Woodland in The Park, and play her Harp.", "Finish every main song up to La Vie en Rose with at least 90%.", "Then talk to Melody again."),
    'CAMPFIRE_TALISMAN_1': (.2, "Talk to Ryan at the campfire in The Park, and survive the first Trial of Fire."),
    'CAMPFIRE_TALISMAN_4': (1, "Reach Trial of Fire V at the campfire in The Park.", "It takes about 512 Dark Oak Logs in all, which the Lumber Merchant sells too."),
    'CAMPFIRE_TALISMAN_8': (3, "Reach Trial of Fire IX.", "It takes about 1,064 Spruce Logs, and more healing to stay alive."),
    'CAMPFIRE_TALISMAN_13': (9, "Reach Trial of Fire XIV.", "It takes 10,240 Acacia Logs and 64 Enchanted Acacia Logs."),
    'CAMPFIRE_TALISMAN_21': (60, "Reach Trial of Fire XXII.", "It takes about 240,000 Jungle Logs and 1,500 Enchanted Jungle Logs, so keep Jungle Minions on it."),
    'WEDDING_RING_0': (.4, "Start the Romero and Juliette quest with Romero, and bring what he asks for: the Poorly Wrapped Rock."),
    'WEDDING_RING_2': (1.5, "Carry on Romero's quest: the Rose Bouquet, then the Fake Emerald Altar."),
    'WEDDING_RING_4': (4, "Carry on Romero's quest: the Mushroom & Warts Stew, then the Chunk of the Moon."),
    'WEDDING_RING_7': (10, "Carry on Romero's quest: the Secret Gift for Juliette, the Solved Rubix Prism, then the Poem of True Love."),
    'WEDDING_RING_9': (25, "Finish Romero's quest: the Flower Maelstrom, then the Very Official Yellow Rock of Love."),
    'VOTER_BADGE': (8, "Accept the offer of one mayor who visits your Garden.", VISIT),
    'VOTER_BADGE_VIP': (40, "Accept the offers of 3 different mayors who visit your Garden.", VISIT),
    'VOTER_BADGE_ELITE': (90, "Accept the offers of 5 different mayors who visit your Garden.", VISIT),
    'VOTER_BADGE_SUPREME': (200, "Accept the offers of 8 different mayors who visit your Garden.", VISIT),
    'BIOANALYSIS_TALISMAN': (6, "Reach Crop Analyzer Milestone I in the Greenhouse in your Garden."),
    'BIOANALYSIS_RING': (30, "Reach Crop Analyzer Milestone IV."),
    'BIOANALYSIS_ARTIFACT': (80, "Reach Crop Analyzer Milestone VI."),
    'ORGAN_DONOR_TALISMAN': (6, "Reach Corpse Milestone I.", CORPSE),
    'ORGAN_DONOR_RING': (30, "Reach Corpse Milestone IV.", CORPSE),
    'ORGAN_DONOR_ARTIFACT': (90, "Reach Corpse Milestone VII.", CORPSE),
    'BIG_BRAIN_TALISMAN': (6, RIFT, "Finish the fifth puzzle of the Mirrorverse, with its optional part.", "Take it out of the Rift with a Rift Transfer."),
    'MINIATURIZED_TUBULATOR': (7, RIFT, "Finish the seventh puzzle of the Mirrorverse without using checkpoints.", "Take it out of the Rift with a Rift Transfer."),
    'TEST_BUCKET_PLEASE_IGNORE': (7, RIFT, "Finish the fourth puzzle of the Mirrorverse on hard mode."),
    'TINY_DANCER': (6, RIFT, "Finish the whole dance in the sixth puzzle of the Mirrorverse.", "Take it out of the Rift with a Rift Transfer."),
    'IQ_POINT': (6, RIFT, "Win Ubik Von Neumann's box game by guessing right.", "Take it out of the Rift with a Rift Transfer."),
    'RIFT_PRISM': (80, RIFT, "Be one of the top 25 bidders in Damia's auction there."),
    'ARTIFACT_OF_CONTROL': (300, RIFT, "Be one of the top 10 bidders in Damia's auction there."),
    'NIBBLE_CHOCOLATE_STICK': (40, "Buy it in the Chocolate Shop for 250,000,000 chocolate.", CHOC),
    'SMOOTH_CHOCOLATE_BAR': (100, "Upgrade it in the Chocolate Shop for 1,000,000,000 chocolate.", CHOC),
    'RICH_CHOCOLATE_CHUNK': (200, "Upgrade it in the Chocolate Shop for 2,000,000,000 chocolate, from Chocolate Factory III.", CHOC),
    'GANACHE_CHOCOLATE_SLAB': (320, "Upgrade it in the Chocolate Shop for 3,000,000,000 chocolate.", CHOC),
    'PRESTIGE_CHOCOLATE_REALM': (500, "Upgrade it in the Chocolate Shop for 4,500,000,000 chocolate.", CHOC),
    'TREASURE_TALISMAN': (25, "Open secret chests in the Catacombs, Floor IV or higher. It's a rare find."),
    'RUNEBOOK': (12, "Kill Runic mobs, the ones with a rune sign by their name. Each has a 0.1% chance, and Magic Find doesn't help.", "It goes up a rarity as its count of Runic kills gains a digit."),
    'SURVIVOR_CUBE': (45, "Reach Spider Slayer VII, then claim it from Maddox the Slayer."),
    'BUCKET_OF_DYE': (400, "Give any dye you found to Vincent. Dyes from Fire Sales don't count."),
    'JERRY_TALISMAN_GREEN': (8, "Open Green Jerry Boxes, about 6.5% each.", "Jerry Boxes come from the Hidden Jerrys that turn up while Jerry is mayor."),
    'BAT_PERSON_TALISMAN': (30, "Open Trick or Treat Chests during the Spooky Festival, about 1% each."),
    'GLACIAL_TALISMAN': (3, "Break Frozen Treasures in the Glacial Cave in Jerry's Workshop, about 0.4% each.", "Only while Jerry's Workshop is open."),
    'BURNING_KUUDRA_CORE': (900, "Open the paid chest after beating Burning Tier Kuudra, 0.0265% each.", KUUDRA),
    'KUUDRA_FOLLOWER_RELIC': (60, "Get the Kuudra Follower Artifact first.", "Then wear the Kuudra Follower gear and show it to the Kuudra Gatekeeper in the Crimson Isle."),
    'POWDER_OF_THE_PEOPLE': (900, "Join a Powder of the Many with a Divan's Powder Coating in an anvil."),
    'NETHER_ARTIFACT': (12, DARK, "Bids start at 10,000,000 coins, and it's there about one time in three."),
    'WITHER_ARTIFACT': (12, DARK, "Bids start at 10,000,000 coins, and it's there about one time in three."),
    'HOCUS_POCUS_CIPHER': (12, DARK, "Bids start at 10,000,000 coins, and it's there about one time in three."),
    'MAGIC_8_BALL': (14, DARK), 'ENDER_ARTIFACT': (14, DARK),
    'HEGEMONY_ARTIFACT': (110, DARK, "Bids start at 100,000,000 coins. It counts twice, so it's worth 32."),
    'SHENS_REGALIA': (400, SHEN, "You need Museum Milestone 10 to bid."), 'FOUR_LEAF_CLOVER': (500, SHEN),
    'PANDORAS_BOX': (300, SHEN, "Finish its challenges to raise it: uncommon at 3, rare at 5, epic at 7, legendary at 9 and mythic at all 20."),
    'CENTURY_TALISMAN': (1000, CENTURY, "Reach Milestone IV."), 'CENTURY_RING': (1100, CENTURY), 'CENTURY_ARTIFACT': (1200, CENTURY),
    'POTATO_TALISMAN': (700, "Kill Shiny Pigs, about 1 in 2,071. Only during the Year of the Pig."),
    'POTATO_RING': (900, "Craft it from the talisman."), 'BLOOD_GOD_CREST': (600, "Kill Shiny Pigs, about 1 in 1,040. Only during the Year of the Pig."),
    'DANTE_TALISMAN': (None, "It's no longer given out, so it can only be bought from other players."),
    'DANTE_RING': (700, "Buy it in the Pig Shop for 1,000,000 coins and 128 Shiny Shards. Only during the Year of the Pig."),
    'BITS_TALISMAN': (40, "Buy it from Elizabeth in the Hub for 15,000 Bits.", "Bits come from a Booster Cookie while you play."),
    'ABICASE_SUMSUNG_1': (15, "Buy an Abicase from Elizabeth in the Hub with Bits, which come from a Booster Cookie while you play.", "Only one counts, and it adds 1 more power for every 2 contacts on your Abiphone."),
    'KUUDRA_FOLLOWER_ARTIFACT': (70, "Buy it from Drakuu in the Crimson Isle for 100,000,000 coins, 1,024 Enchanted Mycelium, 1,024 Enchanted Red Sand and 64 Kuudra Teeth."),
    'INFINIPOT': (25, "Buy it from Malik in the Dungeon Hub for 5,000 Wither Essence."),
    'TRAPPER_CREST': (3.5, "Buy it from Talbot on The Farming Islands for 340 Pelts.", "Pelts come from hunting the animals Trevor the Trapper sends you after, a few each time."),
    'CARNIVAL_MASK_BAG': (2, "Buy it from Doug at the Carnival in the Hub for 250 Carnival Tokens.", "The Carnival is only there while a mayor holds it."),
    'JUNGLE_AMULET': (3, "Buy it from Odawa in the Jungle in the Crystal Hollows for 500 Sludge Juice and 4 Jungle Hearts.", "Sludge Juice drops from Sludges there."),
    'GENERAL_MEDALLION': (.5, "Buy it from Zodd for 1,000,000 coins."),
    'SEAL_TALISMAN': (6, "Buy it from Lukas the Aquarist in the Hub for 128 Fishy Treats.", "Fishy Treats come from the Fishing Festival."),
    'SEAL_RING': (18, "Buy it from Lukas the Aquarist for 256 Fishy Treats and the talisman."),
    'CHUMMING_TALISMAN': (6, "Buy it from Moby for 32 Full Chum Buckets.", "Place Chum Buckets while you fish to fill them."),
    'PESTHUNTER_BADGE': (3, "Kill 25 Pests in your Garden, and spend them at Pesthunter Phillip.", "Farm any crop to make them appear, and suck them up with a vacuum."),
    'PESTHUNTER_RING': (7, "Spend 50 more Pests at Pesthunter Phillip in your Garden."),
    'PESTHUNTER_ARTIFACT': (14, "Spend 100 more Pests at Pesthunter Phillip in your Garden."),
    'PESTHUNTER_RELIC': (28, "Spend 200 more Pests at Pesthunter Phillip in your Garden."),
    'COPPER_TALISMAN': (15, "Buy it in SkyMart, on your Garden's Desk, for 5,000 Copper.", "Copper comes from serving visitors."),
    'COPPER_RING': (75, "Upgrade it in SkyMart for 20,000 Copper."),
    'COPPER_ARTIFACT': (220, "Upgrade it in SkyMart for 50,000 Copper."),
    'ANITA_TALISMAN': (3, "Take part in Jacob's Farming Contests.", "Buy it from Anita in the Hub for 2 bronze medals and 32 Jacob's Tickets."),
    'ANITA_RING': (9, "Buy it from Anita for 2 silver medals, 64 Jacob's Tickets and the talisman."),
    'ANITA_ARTIFACT': (20, "Buy it from Anita for 2 gold medals, 100 Jacob's Tickets and the ring."),
    'WITCH_TALISMAN': (3, "Buy it from Agnes in the Hub for 32 Festering Flies."),
    'WITCH_RING': (10, "Buy it from Agnes in the Hub for 64 Void Ooze, 64 Frog Legs and the talisman."),
    'WITCH_ARTIFACT': (22, "Buy it from Agnes in the Hub for 64 each of Smoldering Embers, Spell Soot and Gelatinous Gloop, and the ring."),
    'MOONGLADE_TALISMAN': (5, "Win Agatha's Contests on Galatea by chopping trees, and spend 30 Agatha's Coupons."),
    'MOONGLADE_RING': (10, "Spend 30 more Agatha's Coupons on Galatea."), 'MOONGLADE_ARTIFACT': (15, "Spend 30 more Agatha's Coupons on Galatea."),
    'TORRHUS_TALISMAN': (6, "Buy it from Miria in Torrhus Canyon for 30 Miria's Coupons."),
    'TORRHUS_RING': (12, "Spend 30 more coupons at Miria."), 'TORRHUS_ARTIFACT': (18, "Spend 30 more coupons at Miria."),
    'JUNK_TALISMAN': (2, "Fish in the Backwater Bayou for 32 Rusty Coins, and trade them to Junker Joel."),
    'JUNK_RING': (4, "Trade Junker Joel 4 Busted Belt Buckles and the talisman."), 'JUNK_ARTIFACT': (8, "Trade Junker Joel an Old Leather Boot and the ring."),
    'WHITE_GIFT_TALISMAN': (1, "Buy it from Einary in Jerry's Workshop for 20 North Stars.", "North Stars come from giving and opening gifts. Only while the Workshop is open."),
    'GREEN_GIFT_TALISMAN': (3, "Upgrade it at Einary for 40 North Stars."), 'BLUE_GIFT_TALISMAN': (6, "Upgrade it at Einary for 60 North Stars."),
    'PURPLE_GIFT_TALISMAN': (12, "Upgrade it at Einary for 100 North Stars."), 'GOLD_GIFT_TALISMAN': (60, "Upgrade it at Einary for 200 North Stars and a Golden Gift."),
    'CANDY_TALISMAN': (.3, "Kill mobs during the Spooky Festival for candy.", "Buy it from the Fear Mongerer in the Hub for 16 Green Candy."),
    'CANDY_RING': (1, "Bring the Fear Mongerer 64 Green Candy and the talisman."), 'CANDY_ARTIFACT': (2.5, "Bring the Fear Mongerer 32 Purple Candy and the ring."),
    'CANDY_RELIC': (45, "Bring the Fear Mongerer 1,024 Purple Candy and the artifact."),
    'INTIMIDATION_RING': (1.5, "Bring the Fear Mongerer 100 Green Candy and the talisman, during the Spooky Festival."), 'INTIMIDATION_ARTIFACT': (6, "Bring the Fear Mongerer 100 Purple Candy and the ring."),
    'BAT_RING': (2, "Bring the Fear Mongerer 64 Green Candy and the talisman, during the Spooky Festival."), 'BAT_ARTIFACT': (5, "Bring the Fear Mongerer 64 Purple Candy and the ring."),
    'GREAT_SPOOK_TALISMAN': (4, "Buy it from the Tyashoi Alchemist in the Hub for 5 Fairy Wings.", "Only during the Great Spook."),
    'GREAT_SPOOK_RING': (8, "Bring the Tyashoi Alchemist 2 Free Spiders and the talisman, during the Great Spook."),
    'GREAT_SPOOK_ARTIFACT': (14, "Bring the Tyashoi Alchemist the parts of a burger and the ring, during the Great Spook."),
    'BINGO_TALISMAN': (8, "Play Bingo, the first days of each month, and buy it from the Bingo NPC in the Hub for 100 Bingo Points."),
    'BINGO_RING': (20, "Upgrade it at the Bingo NPC for 150 Bingo Points."), 'BINGO_ARTIFACT': (32, "Upgrade it at the Bingo NPC for 150 Bingo Points."), 'BINGO_RELIC': (50, "Upgrade it at the Bingo NPC for 200 Bingo Points."),
    'FRESHLY_BAKED_TALISMAN': (1, "Buy it from Feast Baker Scott in the Hub for 25 Kernels.", "Only during the Harvest Feast."),
    'FRESHLY_BAKED_RING': (5, "Upgrade it at Feast Baker Scott for 100 Kernels."), 'FRESHLY_BAKED_ARTIFACT': (16, "Upgrade it at Feast Baker Scott for 250 Kernels."),
    'FRESHLY_BAKED_RELIC': (40, "Upgrade it at Feast Baker Scott for 500 Kernels."), 'FRESHLY_BAKED_HEIRLOOM': (90, "Upgrade it at Feast Baker Scott for 1,000 Kernels."),
}

items = {}
for f in sorted((neu / 'items').glob('*.json')):
    d = json.loads(f.read_text('utf8'))
    lore = [re.sub('§.', '', x) for x in d['lore']]
    m = re.search(r'\b(COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC) (DUNGEON )?(ACCESSORY)\b', ' '.join(lore[-6:]))
    if m and f.stem not in SKIP and not f.stem.startswith('SOUL_CAMPFIRE'): items[f.stem] = (lore, m[1])

up = {k: [x for x in v if x in items] for k, v in misc['talisman_upgrades'].items() if k in items}
later = {x for v in up.values() for x in v}
cases = [k for k in items if k.startswith('ABICASE')]
families = [[k] + up[k] for k in up if k not in later]
families += [['FISH_AFFINITY_TALISMAN', 'FISH_AFFINITY_RING', 'FISH_AFFINITY_ARTIFACT', 'FISH_AFFINITY_RELIC', 'FISH_AFFINITY_HEIRLOOM'], ['ABICASE_SUMSUNG_1']]
for f in families:
    if f[0] == 'POWDER_OF_ONE' and 'POWDER_OF_THE_PEOPLE' not in f: f.append('POWDER_OF_THE_PEOPLE')
known = {x for f in families for x in f} | set(cases)
families += [[k] for k in items if k not in known]

out = []
for f in families:
    row = []
    for k in f:
        lore, rarity = items[k]
        # Of many levels of one rarity, the first is the one that adds power.
        if ('CAMPFIRE' in k or 'WEDDING' in k) and row and row[-1]['rarity'] == rarity.lower():
            row[-1].setdefault('same', []).append(k)
            continue
        p = next((int(m[1]) for x in lore if (m := re.match(r'Accessory Power: \+(\d+)', x))), POWER[rarity])
        e = dict(id=k, rarity=rarity.lower(), power=p)
        use = next((m[1] for x in lore if (m := re.search(r'Requires ((?:\w+ )?Slayer \d+|The Catacombs[^.]*|Heart of the Mountain[^.]*)\.', x))), None)
        if use: e['use'] = use
        if k in HAND:
            hours, *how = HAND[k]
            if hours is not None: e['hours'] = hours
            e['how'] = how
        row.append(e)
    if row[0]['id'] == 'ABICASE_SUMSUNG_1': row[0]['same'] = [c for c in cases if c != 'ABICASE_SUMSUNG_1']
    row.sort(key=lambda e: e['power'])
    out.append(row)
(here / 'talismans.json').write_text(json.dumps(dict(families=out), ensure_ascii=False, separators=(',', ':')), 'utf8')
ids = [e['id'] for f in out for e in f]
print(len(out), 'families', len(ids), 'accessories')
assert len(ids) == len(set(ids))
print('hand-written for nothing:', [k for k in HAND if k not in ids])
rec = {r[0] for r in json.loads((here.parent / 'clover_recipes/recipes.json').read_text('utf8'))['recipes']}
print('no way known:', [k for k in ids if k not in HAND and k not in rec and k not in src['shops'] and k not in src['drops']])
print('uses:', sorted({e['use'] for f in out for e in f if 'use' in e}))
print('odd shops:', [k for k in ids if k not in HAND and k in src['shops'] and k not in rec and any('COIN' not in c for c in src['shops'][k][0][2])])
