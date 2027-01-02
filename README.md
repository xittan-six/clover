# Clover

A Hypixel Skyblock client mod for Minecraft 26.3 on Fabric, built from Goopendium. It shows
information and changes how things look: mining, pet and armor readouts, ability
cooldowns, storage previews, Ender Node glow, a guide through the whole Rift, an item customizer, alerts and visual options. It has no gameplay
automation other than Auto Sell, which is off by default, and shows no mobs, players or items through walls, except the tickets of the Dwarven Mines raffle, the marker of the Blood Room and the rooms on the Dungeon Map you haven't found, which each have a switch. It has nothing tied to dragsim.co.

What Hypixel writes in chat, menus and the tab list was taken from public sources, so a
readout can go quiet if Hypixel rewords something.

## Requirements
Minecraft 26.3, Fabric Loader 0.20.1+, Fabric API 0.170.0+ and Java 25.

## Controls
- Right Shift opens the menu (rebindable in Controls)
- `/clover` opens it too
- `/ask` answers questions about SkyBlock, such as `/ask how to get Glacial Scythe the fastest way`, and `/ask wiki Kuudra` reads a wiki page
- `/talismans` opens the Talisman Guide
- `/clover recipes` opens the recipe browser; set a Recipe key in its settings to open it over any item
- With `/loadouts` open, your hotbar keys put on the first nine loadouts of the page
- With Toggle Sprint on (under Movement), you sprint whenever you walk. Tap the game's sprint key, or a key of its own, to switch that off and on; holding the sprint key always sprints

## Your data
Settings are kept in `config/clover.properties`. The Profile page counts play time from the
day Clover is installed, in `config/clover-stats.properties`. Slot
locks are in `config/clover/`, remembered storage pages in `config/clover-storage-<profile>.nbt`.
Rift guide progress is in
`config/clover-rift-<profile>.json`. Your customized items, dyes and name colours are in
`config/clover/`. None of it leaves your computer, apart from the looks described below.

## The customizer
Hold an item and type `/customize`, or set the Customize item key in Controls and press it over any slot.
It restyles armor, weapons, heads, block textures and the colours of your name, on your screen. The Runes tab
puts any SkyBlock rune on an item and plays it there; Clover draws runes itself, so Hypixel is never told.
Copy look and Paste look (Ctrl+C and Ctrl+V) put the look you made for one item on another.
Picture, in the Texture view, turns a PNG, JPG or GIF you pick, drop or paste into a 16x16 texture. One that is 16x16 already is used as it is. The buttons under the texture rotate and flip it.

Other players with Clover can see your items, runes and name colours, and you see theirs. For that Clover sends
your looks to its own server (the `server` folder), signed with the key Mojang gives your game, and asks
the server about the players near you by their account id. Your nickname is
sent too, unless you turn that off under Visual, Name Colours, where you can also hide other players'
nicknames. The names you type for items and your block swaps are never sent. Two switches under Visual,
Item Customizer turn all sending and seeing off. Turning sending off also removes your looks from the server.

## Ask Clover
Type `/ask` and a question, or set an Ask key. It answers how to get an item and the fastest and cheapest way, what
something costs, what a mob drops, where an NPC is, and how many crops, coins and collection farming makes in an hour.
Nicknames and small typos are fine. Your farming fortune is read from the Stats widget in the tab list, or type it:
"carrots an hour with 1500 fortune". Ask about rare drops too, such as "how rare is a judgement core with 200 magic find"
or "rare drops from floor 7". Anything it doesn't know, it offers to look up on the wiki in your browser.

Answers about items, prices and farming are worked out inside the game. The words of your question go to the [Hypixel SkyBlock Wiki](https://hypixelskyblock.minecraft.wiki/) to find the page that answers it, unless you turn Wiki answers off, and what it says is shown with credit (CC BY-NC-SA 3.0). None of it is copied into Clover. Prices are looked up only when you ask:
Bazaar and NPC prices from Hypixel, and auction prices from [SkyCofl](https://sky.coflnet.com), which is sent the ids of the items.
Where items come from is taken from the [NotEnoughUpdates item list](https://github.com/NotEnoughUpdates/NotEnoughUpdates-REPO) (MIT).

## Talismans and the Museum
`/talismans` lists every accessory by how easy it is to get, with the steps, for normal and Ironman profiles. The easiest
ones you're missing also show beside your Accessory Bag. Open each page of the bag once so Clover knows what you have.

On the right of the Museum's menus, Clover lists what isn't donated yet, the easiest first. It learns that from the pages
you open. The box on top of the menu lists what you have all the parts for, and a click opens Hypixel's own recipe menu.
Drag the list by its title to move it, or by an edge or corner to resize it. Double-click the title to put it back.
How long things take is a rough guess, there to put the quick ones first. What you own and donated stays in `config/clover/`.

## Messages
Type `/messages` to add friends who have Clover and text them, with pictures and GIFs. New ones pop up at the bottom right.
They go through Clover's own server, never Hypixel's chat, and are deleted there once they arrive or after a week. They are
not end-to-end encrypted. Only friends, where both said yes, can write to each other.
New group asks friends into a group of up to 16. Whoever made it can rename it and remove players, and nobody is in it before they say yes.

## Auto Sell
Point at an item in any menu and press K to put it on your sell list. While `/trades` or `/boostercookiemenu` is open, Clover sells
what is on the list and blocks your clicks on everything else. It never opens a menu. **Hypixel does not allow mods that click for you
and can ban an account for it**, so it is off until you turn it on. Turn off "Sell for me" to only light the items up.

## Dwarven Mines
The Puzzler Solver lights up the block the Puzzler in the Dwarven Mines wants you to mine.

Raffle tickets on the ground light up during the raffle, through walls and whatever is in front. Seeing things through
walls can be against Hypixel's rules, so use that at your own risk, or turn off Through walls under Mining, Raffle Tickets.

The Dwarven King timer shows who is king and who is next. The king changes every 20 minutes. Clover works out who it
is from the SkyBlock date, and goes by what the game shows if that is ever someone else.

## Crystal Hollows Map
A plain map of the Crystal Hollows with the five zones, the Nucleus and you, which turns red in Magma Fields.
Hypixel puts every other place somewhere new in each lobby. Clover marks one when the sidebar says you are in it, when you can see
who lives there, or when someone writes its name and coordinates in chat, which has a ? until you get there. Nothing is looked for through walls.
Parts you haven't been to are darker. Going back to a lobby brings its map back until you close the game.
`/clover hollows mark Fairy Grotto` marks where you stand and `/clover hollows forget Fairy Grotto` takes it off.
The gem icons are made by `tools/make_hollows.py`.

## Crystal Hollows helpers
Each one is its own feature under Mining, and they only show things. None of them clicks, turns or moves for you.

- **Powder Chest Helper** outlines the chests you dig up with the time they have left, marks where the lock is, and counts chests, powder and loot.
- **Crystal Tracker** lists the five crystals and what each still takes. It reads the Crystals widget on the tab list, so turn that on in /tablist.
- **Nucleus Profit** adds up each loot bundle, less the key, egg and robot parts you hand in, for this session or all time.
- **Metal Detector Helper** works out where the treasure in the Mines of Divan is from the distance in the action bar.
- **Wishing Compass Helper** puts the place where two compasses' lines cross on the map.
- **Worm Timer** warns you of a worm or Scatha and counts down its 30 second cooldown.

Hypixel's rules name minimaps and distance displays as an unfair advantage, and disallow what they don't name. The map, the lock mark,
the Metal Detector and the Wishing Compass helpers may not be allowed, so use them at your own risk. Each can be turned off.

## Recipes
Every crafting and forge recipe, with a search. Star items to keep their materials on your screen, with how
much of each you carry and have in your sacks. Hypixel only shows what a sack holds when you open it, so open
each one once. After that Clover follows the [Sacks] lines in chat. The counts stay in `config/clover/`.

The list is one total for everything you starred, down to what you collect, less what you already have made.
It shows beside your inventory too. The Enchanted button in the browser stops at enchanted items instead, like
160 Enchanted Iron rather than 25,600 iron. In Edit HUD, pull the side of the recipe list to lay it out sideways, or its corner to resize it.

## Party Health
In a dungeon, each teammate gets a row with their health, and it turns red with a warning when they are low.
It reads the health Hypixel already puts on the sidebar. Hypixel doesn't say what a teammate's full health is,
so a bar is full at the most they had this run. You can move it and lay it out sideways in Edit HUD.

## Dungeon Map
Draws every room with its name as soon as the dungeon has loaded, before the run starts. Dungeons > Dungeon Map sets which parts
you see and how they look. It shows rooms you haven't found yet, which Hypixel may not allow; "Rooms you haven't found" turns that off.
Room names come from [Odin](https://github.com/odtheking/Odin).

## Key Trail
When your party picks up a Wither Key or the Blood Key, a trail on the floor leads you to its door, and Key Popup shows big text.
The trail can lead to a door your own map doesn't show yet, which Hypixel may not allow; "Doors not on your map yet" turns that off.

## Dungeon Score
Clover adds up the score from the run: rooms, puzzles, deaths, secrets, time, crypts, the Mimic, the Prince, bats and the mayor.
The Blood Room and the boss count as done, as they still are to come. The readout shows each part and is off by default.

## Arachne Profit
In Arachne's Burrow and Sanctuary, adds up what she and her Keepers drop and takes off the Callings and Crystals you place.
Prices are looked up while the readout shows: the Bazaar's from Hypixel and the cheapest auctions' from SkyCofl. Spider Essence is counted as the 8 or 30 a kill gives.
The all-time count stays in `config/clover/`.

## Dark Auction Timer
Counts down to the next Dark Auction, every hour at 55 minutes past, and warns you 5 minutes before it and when it opens.

## Text
The Text tab changes the font, size, colour, shadow and see-through setting of 18 areas of the screen, each on its own: chat, the
scoreboard, titles, tooltips, menus, Clover's windows and more. HUD also lets you pick one readout and give it its own look.

## Blood Room Trail
Once your Dungeon Score is 300, a trail on the floor leads you to the Blood Room,
through the doors and round what is in the way. Clover reads the rooms from your dungeon map, so the Blood Room has to be on there first.
Its marker shows through walls, which can be against Hypixel's rules, so use that at your own risk, or turn off Marker through walls.
The score is Clover's own sum and can be a few points off.

## Hypixel Pack Off
A switch under Visual that hides Hypixel's own texture pack. The pack still loads, underneath the game's
textures and your own packs, and items get back the look they had before it. Items that came out after the
pack never had another look, so those keep it.

## Updates
When the game starts, and every 15 minutes while it runs, Clover asks GitHub whether this repository
has a newer release. If it does, Clover downloads the jar, checks it against GitHub's checksum, tells
you a restart will install it, and swaps it in after you close the game. Nothing about you is sent.
Turn it off under General, Updates.

To release: raise `mod_version` in `gradle.properties`, write `RELEASE_NOTES.md`, then run the Release
workflow from the Actions tab. By hand, a release needs the tag `v<version>` and the jar
`clover-<version>.jar` attached. The repository is
`github_repository` in `gradle.properties`.

## Adding a feature
Return a `Module` from the feature, add it in `CloverClient.registry()` and place it in
`FeatureCatalog.publicLayout`. For something on the HUD, call `Hud.add`;
`visual/ArmorHud` is a short, complete example. The logo is `Chrome.mascot`.

## Build
Run `./gradlew build` with JDK 25. The jar is written to `build/libs/`.
`./gradlew runClient -PmenuPreview` starts the game with the menu open.

See `LICENSE` and `UPSTREAM-CREDITS.md` for licensing.
