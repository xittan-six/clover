package com.clover.ask;

import com.clover.craft.Recipes;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Where items come from other than crafting, from clover_ask/sources.json in the jar.
 * Read the first time a question is asked.
 */
final class Sources {

    record Shop(String who, int count, List<Recipes.Part> cost, String area) { }

    /** {@code chance} as the game's players write it, "0.075%", or "" when it isn't known. */
    record Drop(String mob, int count, String chance, String area, int level) {
        int seconds() {
            int s = Sources.seconds(mob);
            // Between a dungeon's doors, and with the rooms it isn't in.
            return area.equals("The Catacombs") ? Math.max(45, s) : s;
        }

        /** From 0 to 1, or 0 for one that isn't a plain percentage. */
        double odds() {
            try {
                return chance.endsWith("%") ? Math.min(1, Double.parseDouble(chance.substring(0, chance.length() - 1).replace(",", "")) / 100) : 0;
            } catch (NumberFormatException e) {
                return 0;
            }
        }
    }

    /** The ones that take a boat, an event or a boss fight to meet. The rest are about ten seconds each. */
    private static final String SEA = "Nurse Shark|Blue Shark|Tiger Shark|Sea .*|Squid|Agarimoo|Catfish|Carrot King|Water Hydra|Rider of the Deep|Guardian Defender|Deep Sea Protector|Chillblade|Chillshot|Hydrospear|Oasis .*|Frozen Steve|Frosty|Grinch|Nutcracker|"
            + "Snapping Turtle|Dumpster Diver|Trash Gobbler|Bayou .*|Banshee|Magma Slug|Moogma|Lava Leech|Pyroclastic Worm|Fire Eel|Taurus|Flaming Worm|Water Worm|Poisoned Water Worm|Trick or Treater|Tadgang|Ent|Wetwing|Wet Wing|Phantom Spirit|Scarecrow|Werewolf",
            RARE = "Great White Shark|The Loch Emperor|Yeti|Reindrake|Nightmare|Grim Reaper|Phantom Fisher|Thunder|Lord Jawbus|Kuudra.*|Titanoboa|Wiki Tiki|Alligator|Ragnarok|Plhlegblast|Abyssal Miner|Zombie Miner|Goldolot|Blue Ringed Octopus|Headless Horseman|Vanquisher|"
            + ".*Minos Inquisitor|.*King Minos|.*Manticore|.*Sphinx|Millennia-Aged Blaze|Broodmother|Ashfang|Bladesoul|Barbarian Duke X|Mage Outlaw|Magma Boss|Queen Ant|Bat Piñata|Giant Isopod";

    /** Roughly how long one takes to find and kill, only to tell a quick way from a slow one. */
    private static int seconds(String mob) { return SECONDS.computeIfAbsent(mob, Sources::guess); }

    /** Asked for thousands of times when drops are put in order, for the same few hundred names. */
    private static final Map<String, Integer> SECONDS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.regex.Pattern BOSSES = java.util.regex.Pattern.compile("Bonzo|Scarf|The Professor|Thorn|Livid|Sadan|Necron"),
            SLAYERS = java.util.regex.Pattern.compile("(Revenant Horror|Tarantula Broodfather|Sven Packmaster|Voidgloom Seraph|Inferno Demonlord|Riftstalker Bloodfiend) .*"),
            SELDOM = java.util.regex.Pattern.compile(RARE + "|Arachne"), MINUTE = java.util.regex.Pattern.compile(SEA + "|Bat|(Blessed|Stalwart|Venerable|Exalted|Empyrean) .*");

    private static int guess(String mob) {
        if (mob.contains("Master Mode")) return 900;
        if (BOSSES.matcher(mob).matches()) return 420;
        if (SLAYERS.matcher(mob).matches()) return 100;
        // A dragon is one of seven by chance, and the Superior one far less often than the others.
        if (mob.endsWith(" Ender Dragon")) return mob.startsWith("Superior") ? 36_000 : 5400;
        if (SELDOM.matcher(mob).matches()) return 600;
        if (mob.equals("Arachne's Keeper") || mob.endsWith(" Gift")) return 120;
        if (MINUTE.matcher(mob).matches()) return 60;
        return 10;
    }

    record Trade(Recipes.Part cost, int count) { }

    record Kat(long coins, long seconds, String from, List<Recipes.Part> items) { }

    record Person(String name, String area, int x, int y, int z) { }

    /** What {@code mob}'s RNG meter asks for before it hands the drop over. */
    record Meter(String mob, long needs) { }

    record Loot(String id, int count, String chance) { }

    static final class Mob {
        final String name;
        String area = "";
        int level;
        final List<Loot> loot = new ArrayList<>();

        Mob(String name) { this.name = name; }
    }

    private static boolean loaded;
    private static final Map<String, List<Shop>> SHOPS = new HashMap<>();
    private static final Map<String, List<Drop>> DROPS = new HashMap<>();
    private static final Map<String, List<Trade>> TRADES = new HashMap<>();
    private static final Map<String, List<Meter>> METERS = new HashMap<>();
    private static final Map<String, Kat> KAT = new HashMap<>();
    private static final Map<String, String> WIKI = new HashMap<>(), BAZAAR = new HashMap<>();
    private static final Set<String> SOUL = new HashSet<>(), PETS = new HashSet<>();
    static final Map<String, Person> PEOPLE = new LinkedHashMap<>();
    static final Map<String, Mob> MOBS = new LinkedHashMap<>();

    /** For what no shop sells and no mob drops: things that are mined, grown or found. */
    private static final Map<String, String> FOUND = new HashMap<>();

    static {
        String treasure = "Frozen Treasure in the Glacial Cave, Jerry's Workshop";
        FOUND.put("GLACIAL_FRAGMENT", treasure + ", 6.52% each, so about 15 treasures for one. Only while the Workshop is open.");
        FOUND.put("GLACIAL_TALISMAN", treasure + ", 0.36% each. Only while the Workshop is open.");
        FOUND.put("ICE", "Mine ice, such as in Jerry's Workshop, or use an Ice Minion.");
        FOUND.put("REFINED_MINERAL", "Mine ores on a public island during a Mining Fiesta. A better pickaxe finds more.");
        FOUND.put("VISITORS_GRATITUDE", "Charm a Garden visitor with a Full Carrot-Colored Vinyl Set, and they bring one on their next visit.");
        FOUND.put("LUSH_BERBERIS", "Put a Berberis Fuel Injector in a farming minion.");
        FOUND.put("KUUDRA_TENTACLE", "Open Kuudra's Paid Chest, about 9% to 18% each.");
        FOUND.put("RITUAL_RESIDUE", "Sacrifice Dragon Armor or an Aspect of the Dragons at the Draconic Altar in The End, about 11% each.");
        FOUND.put("CANE_KNOT", "Farm sugar cane during the Harvest Feast, about 1 in 18,000 crops.");
        FOUND.put("STOCK_OF_STONKS", "Bid in the Stonks Auction in the Hub.");
        FOUND.put("GRIFFIN_FEATHER", "Dig up Griffin Burrows while Diana is mayor.");
        FOUND.put("HARD_STONE", "Mine Hard Stone in the Crystal Hollows.");
        FOUND.put("TITANIUM_ORE", "Mine Titanium in the Dwarven Mines.");
        for (String s : List.of("GLACITE", "UMBER", "TUNGSTEN"))
            FOUND.put(s, "Mine it in the Glacite Tunnels.");
        for (String s : List.of("AMBER", "AMETHYST", "JADE", "SAPPHIRE", "RUBY", "TOPAZ"))
            FOUND.put("ROUGH_" + s + "_GEM", "Mine gemstones in the Crystal Hollows.");
        for (String s : List.of("AQUAMARINE", "CITRINE", "ONYX", "PERIDOT"))
            FOUND.put("ROUGH_" + s + "_GEM", "Mine gemstones in the Glacite Tunnels.");
        FOUND.put("CROPIE", "Farm wheat, carrots and potatoes in Tater Armor, up to 0.03% a crop with all four pieces. Or 12% from any crop in the Greenhouse.");
        FOUND.put("SQUASH", "Farm pumpkins, melons and cocoa beans in Cropie Armor, up to 0.01% a crop with all four pieces. Or 4% from any crop in the Greenhouse.");
        FOUND.put("FERMENTO", "Farm sugar cane, cactus, mushrooms and nether wart in Squash Armor, up to 0.005% a crop with all four pieces. Or 2% from any crop in the Greenhouse.");
        FOUND.put("HELIANTHUS", "Farm wild roses, sunflowers and moonflowers in Fermento Armor, up to 0.002% a crop with all four pieces. Or 0.8% from any crop in the Greenhouse.");
        FOUND.put("BONZO_FRAGMENT", "Beat Bonzo on Floor 1 of the Catacombs.");
        FOUND.put("SCARF_FRAGMENT", "Beat Scarf on Floor 2 of the Catacombs.");
        FOUND.put("THORN_FRAGMENT", "Beat Thorn on Floor 4 of the Catacombs.");
        FOUND.put("LIVID_FRAGMENT", "Beat Livid on Floor 5 of the Catacombs.");
        for (String s : List.of("BIGFOOT", "BOULDER", "DIAMOND", "LASER"))
            FOUND.put("GIANT_FRAGMENT_" + s, "Beat Sadan's giants on Floor 6 of the Catacombs.");
        FOUND.put("BOOSTER_COOKIE", "Buy it with gems in the Community Shop.");
        FOUND.put("SEEDS", "Drops from wheat.");
        FOUND.put("NETHERRACK", "Mine it on the Crimson Isle.");
        FOUND.put("DIRT", "Dig it up on your island or in the Garden.");
        FOUND.put("SNOW_BALL", "Dig snow in Jerry's Workshop, or use a Snow Minion.");
        for (Farming.Crop c : Farming.CROPS) FOUND.put(c.id(), "Farm it in the Garden, or on The Farming Islands for the common crops.");
        FOUND.put("COBBLESTONE", "Mine stone, or use a Cobblestone Minion.");
        FOUND.put("COAL", "Mine coal ore in the Gold Mine or Deep Caverns.");
        FOUND.put("IRON_INGOT", "Mine iron ore in the Gold Mine or Deep Caverns.");
        FOUND.put("GOLD_INGOT", "Mine gold ore in the Gold Mine or Deep Caverns.");
        for (String s : List.of("DIAMOND", "REDSTONE", "EMERALD", "INK_SACK-4", "OBSIDIAN"))
            FOUND.put(s, "Mine it in the Deep Caverns.");
        FOUND.put("MITHRIL_ORE", "Mine Mithril in the Dwarven Mines.");
        FOUND.put("ENDER_STONE", "Mine End Stone in The End.");
        for (String s : List.of("LOG", "LOG-1", "LOG-2", "LOG-3", "LOG_2", "LOG_2-1"))
            FOUND.put(s, "Chop trees in The Park.");
    }

    private Sources() {
    }

    static synchronized void load() {
        if (loaded) return;
        loaded = true;
        try (var in = Sources.class.getResourceAsStream("/assets/clover_ask/sources.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            Recipes.learn(root.getAsJsonObject("items"));
            for (JsonElement e : root.getAsJsonArray("soul")) SOUL.add(e.getAsString());
            for (JsonElement e : root.getAsJsonArray("pets")) PETS.add(e.getAsString());
            root.getAsJsonObject("wiki").entrySet().forEach(e -> WIKI.put(e.getKey(), e.getValue().getAsString()));
            root.getAsJsonObject("bazaar").entrySet().forEach(e -> BAZAAR.put(e.getKey(), e.getValue().getAsString()));
            each(root, "shops", (id, a) -> SHOPS.computeIfAbsent(id, k -> new ArrayList<>())
                    .add(new Shop(a.get(0).getAsString(), a.get(1).getAsInt(), parts(a.get(2).getAsJsonArray()), a.get(3).getAsString())));
            each(root, "drops", (id, a) -> {
                Drop d = new Drop(a.get(0).getAsString(), a.get(1).getAsInt(), a.get(2).getAsString(), a.get(3).getAsString(), a.get(4).getAsInt());
                DROPS.computeIfAbsent(id, k -> new ArrayList<>()).add(d);
                Mob mob = MOBS.computeIfAbsent(d.mob(), Mob::new);
                if (mob.area.isEmpty()) mob.area = d.area();
                mob.level = Math.max(mob.level, d.level());
                mob.loot.add(new Loot(id, d.count(), d.chance()));
            });
            each(root, "trades", (id, a) -> TRADES.computeIfAbsent(id, k -> new ArrayList<>()).add(new Trade(part(a.get(0).getAsString()), a.get(1).getAsInt())));
            each(root, "rng", (id, a) -> METERS.computeIfAbsent(id, k -> new ArrayList<>()).add(new Meter(a.get(0).getAsString(), a.get(1).getAsLong())));
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("kat").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                KAT.put(e.getKey(), new Kat(a.get(0).getAsLong(), a.get(1).getAsLong(), a.get(2).getAsString(), parts(a.get(3).getAsJsonArray())));
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("people").entrySet()) {
                JsonArray a = e.getValue().getAsJsonArray();
                PEOPLE.put(e.getKey(), new Person(e.getKey(), a.get(0).getAsString(), a.get(1).getAsInt(), a.get(2).getAsInt(), a.get(3).getAsInt()));
            }
        } catch (Exception e) {
            System.err.println("[Clover] sources.json unreadable: " + e);
        }
    }

    private interface Each { void take(String id, JsonArray entry); }

    private static void each(JsonObject root, String what, Each run) {
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject(what).entrySet())
            for (JsonElement one : e.getValue().getAsJsonArray()) run.take(e.getKey(), one.getAsJsonArray());
    }

    private static List<Recipes.Part> parts(JsonArray a) {
        List<Recipes.Part> out = new ArrayList<>();
        for (JsonElement e : a) out.add(part(e.getAsString()));
        return out;
    }

    private static Recipes.Part part(String text) {
        int colon = text.lastIndexOf(':');
        return colon < 0 ? new Recipes.Part(text, 1) : new Recipes.Part(text.substring(0, colon), Integer.parseInt(text.substring(colon + 1)));
    }

    static List<Shop> shops(String id) { return SHOPS.getOrDefault(id, List.of()); }

    /** The quickest to get it from first. */
    static List<Drop> drops(String id) {
        return DROPS.getOrDefault(id, List.of()).stream().sorted((a, b) -> Double.compare(b.odds() * b.count() / b.seconds(), a.odds() * a.count() / a.seconds())).toList();
    }

    static List<Trade> trades(String id) { return TRADES.getOrDefault(id, List.of()); }

    static List<Meter> meters(String id) { return METERS.getOrDefault(id, List.of()); }

    static Kat kat(String id) { return KAT.get(id); }

    static String found(String id) { return FOUND.get(id); }

    static boolean pet(String id) { return PETS.contains(id); }

    static boolean soulbound(String id) { return SOUL.contains(id); }

    /** The id Hypixel's Bazaar and item list use, which write "INK_SACK:3" and name books their own way. */
    static String market(String id) {
        String known = BAZAAR.get(id);
        return known != null ? known : id.replaceFirst("-(\\d+)$", ":$1");
    }

    /** Its page on the wiki. */
    static String wiki(String id) {
        String page = WIKI.get(id);
        return Ask.WIKI + "w/" + (page != null ? page : Ask.encode(Recipes.known(id).plain().replace(' ', '_')));
    }

    static boolean anywhere(String id) {
        return !Recipes.of(id).isEmpty() || SHOPS.containsKey(id) || DROPS.containsKey(id) || TRADES.containsKey(id) || KAT.containsKey(id) || FOUND.containsKey(id);
    }
}
