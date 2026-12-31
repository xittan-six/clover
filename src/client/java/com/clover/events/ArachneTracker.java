package com.clover.events;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ask.Facts;
import com.clover.ask.Market;
import com.clover.craft.Materials;
import com.clover.craft.Recipes;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.TrackerHud;
import com.clover.storage.SnapshotStore;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What fighting Arachne earns: her loot and her Keepers', less the Callings and Crystals you place.
 *
 * Loot is what turns up in your inventory or your sacks while you are in her part of the Spider's Den, and
 * only the things she, her brood or a Keeper drops. What a menu puts in your inventory isn't loot.
 */
public final class ArachneTracker {
    private ArachneTracker() { }

    private static final String ID = "hud.arachne", CALLING = "ARACHNE_KEEPER_FRAGMENT", CRYSTAL = "ARACHNE_CRYSTAL", ESSENCE = "ESSENCE_SPIDER", SHARD = "ATTRIBUTE_SHARD_SPIDER_ESSENCE;1", PET = "TARANTULA;";
    private static final Set<String> BOSS = Set.of("SOUL_STRING", "DARK_QUEENS_SOUL_DROP", SHARD, "ENCHANTED_STRING", "STRING", "ENCHANTED_SPIDER_EYE", "SPIDER_EYE", "ARACHNE_FRAGMENT",
            "LUXURIOUS_SPOOL", "ARACHNE_FANG", "ARACK", "ARACHNE_HELMET", "ARACHNE_CHESTPLATE", "ARACHNE_LEGGINGS", "ARACHNE_BOOTS"),
            KEEPER = Set.of(CALLING, "ARACHNE_GLOVES", "ARACHNE_BELT", "ARACHNE_NECKLACE", "ARACHNE_CLOAK");
    /** What Shaggy takes for a Crystal, which can't be bought from anyone else. */
    private static final Map<String, Integer> CRYSTAL_COST = Map.of("ARACHNE_FRAGMENT", 2, "ENCHANTED_SPIDER_EYE", 16, "ENCHANTED_STRING", 16);

    private static final Pattern PLACED = Pattern.compile("^\\W*You placed an? Arachne(?:'s)? (Calling|Crystal)!.*"), ANYONE = Pattern.compile("^\\W*.{1,40} placed an? Arachne(?:'s)? (Calling|Crystal)!.*"),
            DAMAGE = Pattern.compile("^Your Damage: ([\\d,.]+).*"), MOVED = Pattern.compile("^Moved ([\\d,]+) (.+) from your Sacks to your inventory\\.$"),
            CAUGHT = Pattern.compile("^(?:CHARM|CAPTURE|FLOOR DROP|LOOT SHARE|SHARD)!? .*?(?:x?(\\d+)x? )?Arachne Shards?\\b.*|^You caught (?:an?|x(\\d+)) Arachne Shards?!.*");
    private static final String NOW = "Sell now", OFFER = "Sell offer", RUN = "This session", EVER = "All time", LAIR = "By Arachne", DEN = "In the Spider's Den";
    private static final long LINGER = 35_000, IDLE = 120_000, UNDO = 3_000, FORGET = 60_000, SAVE_EVERY = 30_000;

    private static boolean enabled = true, keepers = true, costs = true, rates = true;
    private static String sell = NOW, span = RUN, where = LAIR;
    private static double most = 8;

    /** What was earned over some time. */
    static final class Tally {
        int kills, big, callings, crystals;
        long ms;
        final Map<String, Long> loot = new TreeMap<>();

        void add(String id, long n) { if (loot.merge(id, n, Long::sum) <= 0) loot.remove(id); }
        boolean empty() { return kills == 0 && callings == 0 && crystals == 0 && loot.isEmpty(); }
    }

    private static Tally session = new Tally(), ever = new Tally();
    private static String loaded;
    private static boolean dirty;
    private static long savedAt;

    /** An amount of an item that counts for nothing if it shows up again before {@code until}. */
    private record Owed(long n, long until) { }

    /** Dropped, so picking it up again is no loot; moved by a menu, so the sacks' line about it isn't either; and placed, so its going is no drop. */
    private static final Map<String, Owed> dropped = new HashMap<>(), stowed = new HashMap<>(), placed = new HashMap<>();
    /** The last gains, to take back when chat says after the fact where they came from. */
    private record Gain(String id, long n, long at) { }

    private static final List<Gain> recent = new ArrayList<>();
    private static Map<String, Long> held;
    private static Object level;
    private static boolean menu, greater;
    private static long nearAt, busyAt, tickedAt, downAt, shutAt;

    public static Module module() {
        return new Module(ID, "Arachne Profit", "What you earn from Arachne and her Keepers, less what you place to summon her.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Choice("Count", "What the readout adds up.", List.of(RUN, EVER), () -> span, v -> { span = v; view = null; }),
                new Setting.Choice("Bazaar prices", "What selling right now brings, or what an offer does. Callings are priced to match.", List.of(NOW, OFFER), () -> sell, v -> { sell = v; view = null; }),
                new Setting.Toggle("Take off summons", "Counts the Callings and Crystals you place as a cost.", () -> costs, v -> { costs = v; view = null; }),
                new Setting.Toggle("Keepers too", "Also counts the Callings and gear that Arachne's Keepers drop.", () -> keepers, v -> keepers = v),
                new Setting.Toggle("Averages", "Profit per kill and per hour.", () -> rates, v -> { rates = v; view = null; }),
                new Setting.Slider("Items", "How many kinds of loot get a line. The rest are added up in one.", 1, 20, 1, () -> most, v -> { most = v; view = null; }, ""),
                new Setting.Choice("Show it", "Where the readout is on your screen.", List.of(LAIR, DEN), () -> where, v -> where = v),
                new Setting.Action("New session", "Starts this session's count over.", "Start", () -> { session = new Tally(); view = null; }),
                new Setting.Action("Clear all time", "Forgets everything counted on this profile, this session too.", "Clear", ArachneTracker::clear),
                new Setting.Note("How it counts", () -> "Loot counts when it reaches your inventory or sacks while you are in Arachne's Burrow or Sanctuary. Prices come from the Bazaar and the cheapest auctions, "
                        + "without the tax, and on Ironman from what an NPC pays. Spider Essence isn't seen being picked up, so each kill adds the 8 or 30 the wiki says it gives."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Arachne Profit", .01f, .3f, () -> enabled && SkyBlock.here() && (near() || !where.equals(LAIR) && SkyBlock.area().equals("Spider's Den")), ArachneTracker::draw);
        ClientTickEvents.END_CLIENT_TICK.register(ArachneTracker::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        // Other mods can hide a line, but it still happened.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        Materials.onSacks(ArachneTracker::sacked);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
    }

    private static boolean there() { return SkyBlock.here() && SkyBlock.place().startsWith("Arachne's "); }

    /** There, or gone so shortly that the sacks still have to say what they took in. */
    private static boolean near() { return there() || System.currentTimeMillis() - nearAt < LINGER; }

    // -- what comes in ---------------------------------------------------------------------

    private static boolean counts(String id) { return BOSS.contains(id) || id.startsWith(PET) || keepers && KEEPER.contains(id); }

    private static boolean known(String id) { return BOSS.contains(id) || KEEPER.contains(id) || id.startsWith(PET) || id.equals(CRYSTAL); }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis(), passed = Math.clamp(now - tickedAt, 0, 1000);
        tickedAt = now;
        if (dirty && now - savedAt > SAVE_EVERY) save();
        if (!enabled || mc.player == null || mc.level == null || !SkyBlock.here()) {
            held = null;
            return;
        }
        if (level != mc.level) {
            // The inventory comes in a moment after the world does.
            level = mc.level;
            held = null;
            dropped.clear();
            placed.clear();
        }
        if (there()) {
            if (now - nearAt > LINGER) held = null;
            nearAt = now;
            if (now - busyAt < IDLE) {
                session.ms += passed;
                ever.ms += passed;
                dirty = true;
            }
        } else if (!near()) {
            held = null;
            return;
        }
        load();
        if (mc.player.tickCount < 40 || mc.player.tickCount % 4 != 0) return;
        boolean open = mc.player.containerMenu != mc.player.inventoryMenu;
        if (open) menu = true;
        else if (menu && shutAt == 0) shutAt = now;
        // What the last click did can arrive after the menu has gone.
        if (open || menu && now - shutAt < 500) {
            if (open) shutAt = 0;
            return;
        }
        Map<String, Long> has = count(mc);
        boolean first = held == null;
        Map<String, Long> had = first ? has : held;
        held = has;
        if (menu) {
            menu = false;
            shutAt = 0;
            had.forEach((id, n) -> { if (has.getOrDefault(id, 0L) < n) owe(stowed, id, n - has.getOrDefault(id, 0L)); });
            return;
        }
        if (first) return;
        for (Map.Entry<String, Long> e : has.entrySet()) {
            long more = e.getValue() - had.getOrDefault(e.getKey(), 0L);
            if (more > 0) gain(e.getKey(), more - pay(dropped, e.getKey(), more));
        }
        for (Map.Entry<String, Long> e : had.entrySet()) {
            long less = e.getValue() - has.getOrDefault(e.getKey(), 0L);
            if (less > 0) owe(dropped, e.getKey(), less - pay(placed, e.getKey(), less));
        }
    }

    private static Map<String, Long> count(Minecraft mc) {
        Map<String, Long> out = new HashMap<>();
        Inventory inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) add(out, inventory.getItem(i));
        add(out, mc.player.inventoryMenu.getCarried());
        // The crafting squares: laying something there is not dropping it.
        for (int i = 1; i <= 4; i++) add(out, mc.player.inventoryMenu.getSlot(i).getItem());
        return out;
    }

    private static void add(Map<String, Long> to, ItemStack stack) {
        if (stack.isEmpty()) return;
        String id = Materials.id(stack);
        if (known(id)) to.merge(id, (long) stack.getCount(), Long::sum);
    }

    private static void owe(Map<String, Owed> to, String id, long n) {
        if (n <= 0) return;
        long now = System.currentTimeMillis();
        Owed was = to.get(id);
        to.put(id, new Owed(n + (was == null || was.until < now ? 0 : was.n), now + FORGET));
    }

    /** Takes up to {@code n} off what is owed, and says how much that was. */
    private static long pay(Map<String, Owed> from, String id, long n) {
        Owed o = from.get(id);
        if (o == null || o.until < System.currentTimeMillis()) return 0;
        long paid = Math.min(n, o.n);
        if (paid == o.n) from.remove(id); else from.put(id, new Owed(o.n - paid, o.until));
        return paid;
    }

    private static void gain(String id, long n) {
        if (n <= 0 || !counts(id)) return;
        long now = System.currentTimeMillis();
        busyAt = now;
        recent.removeIf(g -> now - g.at > UNDO);
        recent.add(new Gain(id, n, now));
        both(id, n);
    }

    private static void both(String id, long n) {
        load();
        session.add(id, n);
        ever.add(id, n);
        changed();
    }

    private static void changed() {
        dirty = true;
        view = null;
    }

    /** From the "[Sacks] +64 items (Last 30s.)" lines. */
    private static void sacked(String id, long n, long since) {
        if (!enabled || n <= 0 || !near()) return;
        n -= pay(stowed, id, n);
        n -= pay(dropped, id, n);
        gain(id, n);
    }

    private static void chat(String line) {
        if (!enabled || !SkyBlock.here() || !near()) return;
        long now = System.currentTimeMillis();
        Matcher m = PLACED.matcher(line);
        if (m.matches()) {
            load();
            boolean crystal = m.group(1).equals("Crystal");
            String id = crystal ? CRYSTAL : CALLING;
            // Its going may have been seen before the game said why.
            if (pay(dropped, id, 1) == 0) owe(placed, id, 1);
            greater = crystal;
            busyAt = now;
            for (Tally t : List.of(session, ever)) if (crystal) t.crystals++; else t.callings++;
            changed();
            return;
        }
        m = ANYONE.matcher(line);
        if (m.matches() && !Text.player(line)) greater = m.group(1).equals("Crystal");
        else if (line.startsWith("[BOSS] Arachne: ")) {
            busyAt = now;
            if (line.endsWith("A befitting welcome!")) greater = false;
            else if (line.endsWith("With your sacrifice.")) greater = true;
        } else if (line.equals("ARACHNE DOWN!")) {
            if (now - downAt > 5000) killed(1);
            downAt = now;
            busyAt = now;
        } else if ((m = DAMAGE.matcher(line)).matches()) {
            // Watching someone else's fight.
            if (now - downAt < UNDO && m.group(1).equals("0")) killed(-1);
        } else if ((m = MOVED.matcher(line)).matches()) {
            String id = Recipes.named(m.group(2));
            if (id != null) excuse(id, Long.parseLong(m.group(1).replace(",", "")));
        } else if (!Text.player(line) && (m = CAUGHT.matcher(line)).matches()) {
            String n = m.group(1) != null ? m.group(1) : m.group(2);
            gain(SHARD, n == null ? 1 : Long.parseLong(n));
        }
    }

    private static void killed(int by) {
        load();
        for (Tally t : List.of(session, ever)) {
            t.kills += by;
            if (greater) t.big += by;
        }
        both(ESSENCE, by * (greater ? 30L : 8L));
    }

    /** {@code n} of it came out of your own sacks. */
    private static void excuse(String id, long n) {
        long now = System.currentTimeMillis();
        for (int i = recent.size() - 1; i >= 0 && n > 0; i--) {
            Gain g = recent.get(i);
            if (!g.id.equals(id) || now - g.at > UNDO) continue;
            long back = Math.min(n, g.n);
            recent.set(i, new Gain(id, g.n - back, g.at));
            both(id, -back);
            n -= back;
        }
        owe(dropped, id, n);
    }

    // -- what it is worth ------------------------------------------------------------------

    /** Coins for one, or 0 when there is no price. */
    private static double worth(String id, boolean buying) {
        Facts facts = Market.NOW;
        double npc = facts.npc(id);
        if (facts.alone()) return npc;
        Facts.Bazaar b = facts.bazaar(id);
        if (b != null) return buying == sell.equals(NOW) ? b.buy() : b.sell();
        return Math.max(npc, Market.all().getOrDefault(id, 0.0));
    }

    private static double cost(Tally t) {
        double crystal = 0;
        if (t.crystals > 0) for (Map.Entry<String, Integer> e : CRYSTAL_COST.entrySet()) crystal += worth(e.getKey(), true) * e.getValue();
        return t.crystals * crystal + (t.callings > 0 ? t.callings * worth(CALLING, true) : 0);
    }

    static double profit(Tally t) {
        double sum = costs ? -cost(t) : 0;
        for (Map.Entry<String, Long> e : t.loot.entrySet()) sum += worth(e.getKey(), false) * e.getValue();
        return sum;
    }

    // -- on the screen ---------------------------------------------------------------------

    private record View(List<HudCard.Row> rows, double profit, long at) { }

    private static View view;

    private static String coins(double n) { return Math.abs(n) < 1 ? "0" : (n < 0 ? "-" : "") + Hud.compact(Math.abs(n)); }

    private static View view(Tally t) {
        List<HudCard.Row> rows = new ArrayList<>();
        Map<String, Double> values = new LinkedHashMap<>();
        for (Map.Entry<String, Long> e : t.loot.entrySet()) values.put(e.getKey(), worth(e.getKey(), false) * e.getValue());
        List<String> ids = new ArrayList<>(values.keySet());
        ids.sort(Comparator.comparingDouble((String id) -> -values.get(id)).thenComparing(id -> Recipes.known(id).plain()));
        // One line for the rest would take the place of the only one left out.
        int shown = ids.size() <= most + 1 ? ids.size() : (int) most;
        double rest = 0;
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            if (i >= shown) rest += values.get(id);
            else rows.add(new HudCard.Row(name(id), String.format(java.util.Locale.ROOT, "%,d", t.loot.get(id)) + " §8· " + (values.get(id) > 0 ? coins(values.get(id)) : "no price")));
        }
        if (shown < ids.size()) rows.add(new HudCard.Row("Other loot", ids.size() - shown + " §8· " + coins(rest)));
        if (costs && t.callings + t.crystals > 0) rows.add(new HudCard.Row("Summons", t.callings + t.crystals + " §8· " + coins(-cost(t)), Theme.neg()));
        double profit = profit(t);
        rows.add(new HudCard.Row("Kills", t.big == 0 || t.big == t.kills ? String.valueOf(t.kills) : t.kills + ", " + t.big + " greater"));
        if (rates && t.kills > 0) rows.add(new HudCard.Row("Per kill", coins(profit / t.kills)));
        // A minute in, a single drop would still make it millions.
        if (rates && t.ms >= 5 * 60_000) rows.add(new HudCard.Row("Per hour", coins(profit * 3_600_000 / t.ms)));
        rows.add(new HudCard.Row("Time", Hud.time(t.ms)));
        return new View(rows, profit, System.currentTimeMillis());
    }

    private static String name(String id) { return id.startsWith(PET) ? "Tarantula Pet" : id.equals(ESSENCE) ? "Spider Essence" : Recipes.known(id).plain(); }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        Tally t = span.equals(EVER) ? ever : session;
        String title = span.equals(EVER) ? "Arachne, all time" : "Arachne";
        if (sample && t.empty()) {
            return TrackerHud.draw(g, font, x, y, title, "+412k", Theme.pos(), List.of(new HudCard.Row("Soul String", "18 §8· 310k"), new HudCard.Row("Arachne Fragment", "3 §8· 140k"),
                    new HudCard.Row("Summons", "12 §8· -38k", Theme.neg()), new HudCard.Row("Kills", "3"), new HudCard.Row("Per kill", "137.3k"), new HudCard.Row("Time", "9m 12s")), -1f);
        }
        long now = System.currentTimeMillis();
        View v = view;
        if (v == null || now - v.at >= 1000 || now < v.at) view = v = view(t);
        return TrackerHud.draw(g, font, x, y, title, (v.profit >= 1 ? "+" : "") + coins(v.profit), v.profit >= 1 ? Theme.pos() : v.profit <= -1 ? Theme.neg() : Theme.muted(), v.rows, -1f);
    }

    // -- keeping it ------------------------------------------------------------------------

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "arachne.json" : "arachne-" + profile + ".json");
    }

    private static void clear() {
        load();
        session = new Tally();
        ever = new Tally();
        changed();
        save();
    }

    /** Each profile has a count of its own. */
    private static void load() {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        // The tab list names the profile a moment after joining, and what came in before that is this profile's.
        boolean first = loaded == null || loaded.isEmpty();
        if (!first) {
            save();
            session = new Tally();
        }
        Tally before = first ? session : new Tally();
        loaded = profile;
        ever = new Tally();
        view = null;
        try {
            if (Files.exists(file(profile))) {
                JsonObject o = JsonParser.parseString(Files.readString(file(profile))).getAsJsonObject();
                Tally t = new Tally();
                t.kills = o.get("kills").getAsInt();
                t.big = o.get("greater").getAsInt();
                t.callings = o.get("callings").getAsInt();
                t.crystals = o.get("crystals").getAsInt();
                t.ms = o.get("ms").getAsLong();
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("loot").entrySet()) t.loot.put(e.getKey(), e.getValue().getAsLong());
                ever = t;
            }
        } catch (Exception e) {
            System.err.println("[Clover] arachne's count unreadable: " + e);
        }
        if (before.empty()) return;
        ever.kills += before.kills;
        ever.big += before.big;
        ever.callings += before.callings;
        ever.crystals += before.crystals;
        ever.ms += before.ms;
        before.loot.forEach(ever::add);
        dirty = true;
    }

    private static void save() {
        if (!dirty || loaded == null) return;
        dirty = false;
        savedAt = System.currentTimeMillis();
        JsonObject o = new JsonObject(), loot = new JsonObject();
        o.addProperty("kills", ever.kills);
        o.addProperty("greater", ever.big);
        o.addProperty("callings", ever.callings);
        o.addProperty("crystals", ever.crystals);
        o.addProperty("ms", ever.ms);
        ever.loot.forEach(loot::addProperty);
        o.add("loot", loot);
        try {
            Files.createDirectories(file(loaded).getParent());
            Files.writeString(file(loaded), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] arachne's count not saved: " + e);
        }
    }
}
