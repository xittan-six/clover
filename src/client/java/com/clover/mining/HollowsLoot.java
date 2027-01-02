package com.clover.mining;

import com.clover.Text;
import com.clover.ask.Facts;
import com.clover.ask.Market;
import com.clover.craft.Recipes;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The rewards the Crystal Hollows list in chat between two bars, and what they are worth. */
final class HollowsLoot {
    private HollowsLoot() { }

    /** A chest you picked open, one that stood in a structure, and the bundle for five crystals. */
    enum From { LOCKED, LOOT, NUCLEUS }

    static final String POWDER = "Gemstone Powder";
    /** What an amount of something that has no id is kept under. */
    private static final String NO_ID = "?";

    record Haul(From from, Map<String, Long> loot, long powder) { }

    private static final Pattern BAR = Pattern.compile("^▬{20,}$"), TIMES = Pattern.compile("^(.+?) x([\\d,]+)$"), BARE = Pattern.compile("^(.+?) ([\\d,]+)$"),
            BOOK = Pattern.compile("^(?:Enchanted Book )?\\(?(Fortune|Lapidary) (IV|I)\\)?$");
    /** What can't be crafted, and so isn't among the recipes. */
    private static final Map<String, String> IDS = Map.ofEntries(Map.entry("Pickonimbus 2000", "PICKONIMBUS"), Map.entry("Wishing Compass", "WISHING_COMPASS"), Map.entry("Bob-omb", "BOB_OMB"),
            Map.entry("Dwarven O's Gemstone Grahams", "DWARVEN_OS_GEMSTONE_GRAHAMS"), Map.entry("Jaderald", "JADERALD"), Map.entry("Oil Barrel", "OIL_BARREL"), Map.entry("Precious Pearl", "PRECIOUS_PEARL"),
            Map.entry("Prehistoric Egg", "PREHISTORIC_EGG"), Map.entry("Quick Claw", "PET_ITEM_QUICK_CLAW"), Map.entry("Recall Potion", "RECALL_POTION"), Map.entry("Treasurite", "TREASURITE"),
            Map.entry("Helix Fossil", "HELIX"), Map.entry("Claw Fossil", "CLAW_FOSSIL"), Map.entry("Jungle Heart", "JUNGLE_HEART"), Map.entry("Ascension Rope", "ASCENSION_ROPE"), Map.entry("Yoggie", "YOGGIE"),
            Map.entry("Sludge Juice", "SLUDGE_JUICE"), Map.entry("Jungle Key", "JUNGLE_KEY"), Map.entry("Goblin Egg", "GOBLIN_EGG"), Map.entry("Green Goblin Egg", "GOBLIN_EGG_GREEN"), Map.entry("Yellow Goblin Egg", "GOBLIN_EGG_YELLOW"),
            Map.entry("Red Goblin Egg", "GOBLIN_EGG_RED"), Map.entry("Blue Goblin Egg", "GOBLIN_EGG_BLUE"), Map.entry("Electron Transmitter", "ELECTRON_TRANSMITTER"), Map.entry("FTX 3070", "FTX_3070"),
            Map.entry("Robotron Reflector", "ROBOTRON_REFLECTOR"), Map.entry("Superlite Motor", "SUPERLITE_MOTOR"), Map.entry("Control Switch", "CONTROL_SWITCH"), Map.entry("Synthetic Heart", "SYNTHETIC_HEART"));
    private static final List<Consumer<Haul>> LISTENERS = new ArrayList<>();

    private static From from;
    private static Map<String, Long> loot;
    private static long powder, at;

    static void onHaul(Consumer<Haul> listener) { LISTENERS.add(listener); }

    static void init() {
        hear(HollowsLoot::read);
        // The closing bar can be hidden by another mod.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> { if (from != null && System.currentTimeMillis() - at > 1000) done(); });
    }

    /** Every line of chat while in the Hollows, also those another mod hides, as they still happened. */
    static void hear(Consumer<String> to) {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay && HollowsPlaces.here()) Text.plain(message).lines().forEach(to); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay && HollowsPlaces.here()) Text.plain(message).lines().forEach(to); });
    }

    private static void read(String line) {
        line = line.trim();
        From starts = switch (line) {
            case "CHEST LOCKPICKED" -> From.LOCKED;
            case "LOOT CHEST COLLECTED" -> From.LOOT;
            case "CRYSTAL NUCLEUS LOOT BUNDLE" -> From.NUCLEUS;
            default -> null;
        };
        if (starts != null) {
            done();
            from = starts;
            loot = new TreeMap<>();
            powder = 0;
            at = System.currentTimeMillis();
        } else if (from == null || line.isEmpty() || line.equals("REWARDS")) return;
        else if (BAR.matcher(line).matches()) done();
        else if (!Text.player(line)) reward(line);
    }

    private static void done() {
        if (from == null) return;
        Haul haul = new Haul(from, loot, powder);
        from = null;
        LISTENERS.forEach(l -> l.accept(haul));
    }

    private static void reward(String line) {
        String name = line;
        long n = 1;
        Matcher m = TIMES.matcher(line);
        // "Pickonimbus 2000" ends in a number that is part of its name.
        if (m.matches() || !IDS.containsKey(line) && Recipes.named(line) == null && (m = BARE.matcher(line)).matches()) {
            name = m.group(1);
            n = Long.parseLong(m.group(2).replace(",", ""));
        }
        if (name.endsWith(POWDER)) powder += n;
        else loot.merge(id(name), n, Long::sum);
    }

    static String id(String name) {
        Matcher m = BOOK.matcher(name);
        if (m.matches()) return "ENCHANTMENT_" + m.group(1).toUpperCase(Locale.ROOT) + (m.group(2).equals("I") ? "_1" : "_4");
        String id = IDS.containsKey(name) ? IDS.get(name) : Recipes.named(name);
        if (id == null && name.endsWith(" Essence")) id = "ESSENCE_" + name.substring(0, name.length() - 8).toUpperCase(Locale.ROOT);
        return id == null ? NO_ID + name : id;
    }

    static String name(String id) {
        if (id.startsWith(NO_ID)) return id.substring(1);
        if (id.startsWith("ESSENCE_")) return title(id.substring(8)) + " Essence";
        if (id.startsWith("ENCHANTMENT_")) return title(id.substring(12, id.length() - 2)) + (id.endsWith("1") ? " I" : " IV");
        for (Map.Entry<String, String> e : IDS.entrySet()) if (e.getValue().equals(id)) return e.getKey();
        return Recipes.known(id).plain();
    }

    private static String title(String s) { return s.charAt(0) + s.substring(1).toLowerCase(Locale.ROOT); }

    /** Coins for one, or 0 when there is no price. {@code offer} waits for a buyer, and for a seller when buying. */
    static double worth(String id, boolean buying, boolean offer) {
        Facts facts = Market.NOW;
        double npc = facts.npc(id);
        if (facts.alone()) return npc;
        Facts.Bazaar b = facts.bazaar(id);
        if (b != null) return buying != offer ? b.buy() : b.sell();
        return Math.max(npc, Market.all().getOrDefault(id, 0.0));
    }

    /** What was gained over some time. */
    static final class Tally {
        int n;
        long ms, powder;
        final Map<String, Long> loot = new TreeMap<>(), spent = new TreeMap<>();

        boolean empty() { return n == 0 && loot.isEmpty() && spent.isEmpty() && powder == 0; }

        void add(Tally o) {
            n += o.n;
            ms += o.ms;
            powder += o.powder;
            o.loot.forEach((id, k) -> loot.merge(id, k, Long::sum));
            o.spent.forEach((id, k) -> spent.merge(id, k, Long::sum));
        }

        void add(Haul haul) {
            n++;
            powder += haul.powder;
            haul.loot.forEach((id, k) -> loot.merge(id, k, Long::sum));
        }

        double brought(boolean offer) { return sum(loot, false, offer); }
        double cost(boolean offer) { return sum(spent, true, offer); }

        private static double sum(Map<String, Long> of, boolean buying, boolean offer) {
            double sum = 0;
            for (Map.Entry<String, Long> e : of.entrySet()) sum += worth(e.getKey(), buying, offer) * e.getValue();
            return sum;
        }

        JsonObject write() {
            JsonObject o = new JsonObject(), l = new JsonObject(), s = new JsonObject();
            o.addProperty("n", n);
            o.addProperty("ms", ms);
            o.addProperty("powder", powder);
            loot.forEach(l::addProperty);
            spent.forEach(s::addProperty);
            o.add("loot", l);
            o.add("spent", s);
            return o;
        }

        static Tally read(JsonObject o) {
            Tally t = new Tally();
            t.n = o.get("n").getAsInt();
            t.ms = o.get("ms").getAsLong();
            t.powder = o.get("powder").getAsLong();
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("loot").entrySet()) t.loot.put(e.getKey(), e.getValue().getAsLong());
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("spent").entrySet()) t.spent.put(e.getKey(), e.getValue().getAsLong());
            return t;
        }
    }

    // -- on the screen ---------------------------------------------------------------------

    static String coins(double n) { return Math.abs(n) < 1 ? "0" : (n < 0 ? "-" : "") + Hud.compact(Math.abs(n)); }

    /** A line for each of the most valuable kinds, and one for the rest. */
    static void rows(List<HudCard.Row> rows, Tally t, int most, boolean offer) {
        Map<String, Double> values = new TreeMap<>();
        t.loot.forEach((id, n) -> values.put(id, worth(id, false, offer) * n));
        List<String> ids = new ArrayList<>(values.keySet());
        ids.sort(Comparator.comparingDouble((String id) -> -values.get(id)).thenComparing(HollowsLoot::name));
        // One line for the rest would take the place of the only one left out.
        int shown = ids.size() <= most + 1 && most > 0 ? ids.size() : most;
        double rest = 0;
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            if (i >= shown) rest += values.get(id);
            else rows.add(new HudCard.Row(name(id).replace(" Gemstone", ""), String.format(Locale.ROOT, "%,d", t.loot.get(id)) + " §8· " + (values.get(id) > 0 ? coins(values.get(id)) : "no price")));
        }
        if (shown < ids.size()) rows.add(new HudCard.Row(shown == 0 ? "Items" : "Other loot", ids.size() - shown + " §8· " + coins(rest)));
    }

    // -- keeping it ------------------------------------------------------------------------

    private static Path file(String what, String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(what + (profile.isEmpty() ? "" : "-" + profile) + ".json");
    }

    static JsonObject load(String what, String profile) {
        try {
            if (Files.exists(file(what, profile))) return JsonParser.parseString(Files.readString(file(what, profile))).getAsJsonObject();
        } catch (Exception e) {
            System.err.println("[Clover] " + what + " unreadable: " + e);
        }
        return new JsonObject();
    }

    static void save(String what, String profile, JsonObject o) {
        try {
            Files.createDirectories(file(what, profile).getParent());
            Files.writeString(file(what, profile), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] " + what + " not saved: " + e);
        }
    }

    /** What a session and a profile add up to, as each profile has a count of its own. */
    static final class Book {
        private final String what;
        private String loaded;
        private boolean dirty;
        private long savedAt;
        Tally session = new Tally(), ever = new Tally(), run = new Tally();

        Book(String what) { this.what = what; }

        void changed() { dirty = true; }

        void load() {
            String profile = com.clover.storage.SnapshotStore.profile();
            if (profile.equals(loaded)) return;
            // The tab list names the profile a moment after joining, and what came in before that is this profile's.
            boolean first = loaded == null || loaded.isEmpty();
            if (!first) {
                save();
                session = new Tally();
                run = new Tally();
            }
            loaded = profile;
            ever = new Tally();
            if (!profile.isEmpty()) try {
                JsonObject o = HollowsLoot.load(what, profile);
                if (o.has("ever")) ever = Tally.read(o.getAsJsonObject("ever"));
                if (o.has("run")) run.add(Tally.read(o.getAsJsonObject("run")));
            } catch (RuntimeException e) {
                System.err.println("[Clover] " + what + " unreadable: " + e);
            }
            if (first && !session.empty()) {
                ever.add(session);
                dirty = true;
            }
        }

        void tick() {
            if (dirty && System.currentTimeMillis() - savedAt > 30_000) save();
        }

        void save() {
            if (!dirty || loaded == null || loaded.isEmpty()) return;
            dirty = false;
            savedAt = System.currentTimeMillis();
            JsonObject o = new JsonObject();
            o.add("ever", ever.write());
            o.add("run", run.write());
            HollowsLoot.save(what, loaded, o);
        }

        void clear() {
            load();
            session = new Tally();
            ever = new Tally();
            run = new Tally();
            dirty = true;
            save();
        }
    }
}
