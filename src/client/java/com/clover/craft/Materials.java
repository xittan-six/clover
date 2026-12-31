package com.clover.craft;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.custom.Customize;
import com.clover.storage.SnapshotStore;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How much of each material you have: what you carry, what is in your sacks and the coins in your purse.
 *
 * Hypixel only says what a sack holds while its menu is open, so that is remembered, for each profile,
 * and kept up to date from the "[Sacks] +64 items" lines in chat, whose hover text names every item.
 */
public final class Materials {
    private Materials() { }

    private static final Pattern SACK = Pattern.compile("^.* Sack$");
    private static final Pattern STORED = Pattern.compile("^(?:Stored: ?)?([\\d.,]+[kKmMbB]?)/[\\d.,]+[kKmMbB]?$");
    private static final Pattern GEM_NAME = Pattern.compile("(?:(?:Rough|Flawed|Fine) )?(\\w+) Gemstones?$");
    private static final Pattern GEM_LINE = Pattern.compile("^(Rough|Flawed|Fine|Amount): ([\\d.,]+[kKmMbB]?)(?: \\(.*\\))?$");
    private static final Pattern FILTER = Pattern.compile("^▶ (Rough|Flawed|Fine)$");
    private static final Pattern CHANGE = Pattern.compile("([+-][\\d,]+) (.+?) \\(([^()]+)\\)\\s*$", Pattern.MULTILINE);
    private static final Pattern WITHIN = Pattern.compile("\\(Last (\\d+)s\\.?\\)");
    private static final Pattern PURSE = Pattern.compile("^(?:Purse|Piggy): ([\\d,.]+)");
    private static final Pattern PET = Pattern.compile("\"type\"\\s*:\\s*\"(\\w+)\".*\"tier\"\\s*:\\s*\"(\\w+)\"");
    private static final List<String> TIERS = List.of("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC");
    private static final long COUNT_EVERY_MS = 250, SAVE_EVERY_MS = 30_000;

    private static Map<String, Long> carried = Map.of();
    private static long countedAt;

    private static final Map<String, Long> SACKS = new HashMap<>();
    /** When each count was last read from the sack itself. */
    private static final Map<String, Long> READ = new HashMap<>();
    private static String loaded;
    private static boolean dirty;
    private static long savedAt;

    /** Told of everything the sacks say went in or out, and since when. */
    public interface SackNews { void changed(String id, long by, long since); }

    private static final List<SackNews> NEWS = new ArrayList<>();

    public static void onSacks(SackNews listener) { NEWS.add(listener); }

    // ── asking ───────────────────────────────────────────────────────────────

    public static long have(String id) { return carried(id) + sacked(id); }

    /** In your inventory, or in your purse for coins. */
    public static long carried(String id) {
        long now = System.currentTimeMillis();
        if (now - countedAt >= COUNT_EVERY_MS || now < countedAt) {
            countedAt = now;
            carried = count();
        }
        return carried.getOrDefault(id, 0L);
    }

    public static long sacked(String id) {
        load();
        return SACKS.getOrDefault(id, 0L);
    }

    /** Whether any sack has been opened yet, without which there is nothing to say about them. */
    public static boolean sacksSeen() {
        load();
        return !SACKS.isEmpty();
    }

    public static boolean ready(Recipes.Recipe recipe, int times) {
        for (Map.Entry<String, Long> e : recipe.materials(times).entrySet()) if (have(e.getKey()) < e.getValue()) return false;
        return true;
    }

    private static Map<String, Long> count() {
        Map<String, Long> out = new HashMap<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return out;
        Inventory inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) add(out, inventory.getItem(i));
        // What is on the mouse is still yours.
        add(out, mc.player.containerMenu.getCarried());
        for (String line : SkyBlock.sidebar()) {
            Matcher m = PURSE.matcher(line.trim());
            if (m.find()) out.put(Recipes.COINS, amount(m.group(1)));
        }
        return out;
    }

    private static void add(Map<String, Long> to, ItemStack stack) {
        String id = id(stack);
        if (!id.isEmpty()) to.merge(id, (long) stack.getCount(), Long::sum);
    }

    /** The id the recipes use, which says more than Hypixel's own for pets, books, shards and runes. */
    public static String id(ItemStack stack) {
        String id = Customize.skyBlockId(stack);
        if (id.isEmpty()) return "";
        // Wood and dyes: LOG:1 is written LOG-1.
        if (!id.startsWith("PET:") && !id.equals("ENCHANTED_BOOK") && !id.equals("ATTRIBUTE_SHARD") && !id.endsWith("RUNE")) return id.replace(':', '-');
        CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
        if (id.startsWith("PET:")) {
            Matcher m = PET.matcher(tag.getStringOr("petInfo", ""));
            return m.find() ? m.group(1) + ";" + TIERS.indexOf(m.group(2)) : id;
        }
        boolean book = id.equals("ENCHANTED_BOOK"), shard = id.equals("ATTRIBUTE_SHARD");
        CompoundTag inside = tag.getCompoundOrEmpty(book ? "enchantments" : shard ? "attributes" : "runes");
        // A book with several enchantments is no recipe's book.
        if (inside.size() != 1) return id;
        String key = inside.keySet().iterator().next(), name = key.toUpperCase(Locale.ROOT);
        return (book ? name : shard ? "ATTRIBUTE_SHARD_" + name : name + "_RUNE") + ";" + inside.getIntOr(key, 0);
    }

    // ── sacks ────────────────────────────────────────────────────────────────

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player != null && mc.player.tickCount % 5 == 0 && SkyBlock.here() && mc.gui.screen() instanceof AbstractContainerScreen<?> s
                    && SACK.matcher(Text.plain(s.getTitle())).matches()) {
                List<ItemStack> stacks = new ArrayList<>();
                for (Slot slot : s.getMenu().slots) if (!(slot.container instanceof Inventory)) stacks.add(slot.getItem());
                read(stacks);
            }
            if (dirty && System.currentTimeMillis() - savedAt > SAVE_EVERY_MS) save();
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(message); });
        // Other mods can hide the line, but it still happened.
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(message); });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> { if (dirty) save(); });
    }

    /** The items of an open sack. */
    static void read(List<ItemStack> stacks) {
        load();
        String filter = "";
        for (ItemStack stack : stacks) for (String line : lore(stack)) {
            Matcher m = FILTER.matcher(line);
            if (m.matches()) filter = m.group(1);
        }
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            String name = Text.plain(stack.getHoverName());
            Matcher gem = GEM_NAME.matcher(name);
            boolean gems = gem.find();
            for (String line : lore(stack)) {
                Matcher m = GEM_LINE.matcher(line);
                if (gems && m.matches()) {
                    String quality = m.group(1).equals("Amount") ? filter : m.group(1);
                    if (!quality.isEmpty()) seen((quality + "_" + gem.group(1) + "_GEM").toUpperCase(Locale.ROOT), amount(m.group(2)));
                    continue;
                }
                m = STORED.matcher(line);
                if (gems || !m.matches()) continue;
                String id = id(stack);
                if (Recipes.item(id) == null) {
                    String named = Recipes.named(name);
                    if (named != null) id = named;
                }
                if (!id.isEmpty()) seen(id, amount(m.group(1)));
                break;
            }
        }
    }

    private static List<String> lore(ItemStack stack) {
        var lore = stack.isEmpty() ? null : stack.get(DataComponents.LORE);
        return lore == null ? List.of() : lore.lines().stream().map(Text::plain).toList();
    }

    private static void seen(String id, long amount) {
        READ.put(id, System.currentTimeMillis());
        put(id, amount);
    }

    private static void put(String id, long amount) {
        Long was = SACKS.put(id, Math.max(0, amount));
        if (was == null || was != amount) dirty = true;
    }

    /** "[Sacks] +128 items, -3 items. (Last 30s.)" */
    static void chat(Component message) {
        String text = Text.plain(message);
        if (!text.startsWith("[Sacks]") || !SkyBlock.here()) return;
        load();
        Matcher within = WITHIN.matcher(text);
        long since = System.currentTimeMillis() - (within.find() ? Integer.parseInt(within.group(1)) : 0) * 1000L;
        // Each half of the line repeats its hover text on every piece it is made of.
        Set<String> lists = new LinkedHashSet<>();
        hovers(message, lists);
        for (String list : lists) {
            Matcher m = CHANGE.matcher(list);
            while (m.find()) {
                String id = Recipes.named(m.group(2));
                // The sack was open during those seconds, so what was read there already has this in it.
                if (id == null || READ.getOrDefault(id, 0L) >= since) continue;
                long by = Long.parseLong(m.group(1).replace(",", "").replace("+", ""));
                put(id, SACKS.getOrDefault(id, 0L) + by);
                for (SackNews n : NEWS) n.changed(id, by, since);
            }
        }
    }

    private static void hovers(Component part, Set<String> into) {
        if (part.getStyle().getHoverEvent() instanceof HoverEvent.ShowText show) {
            String text = Text.strip(show.value().getString());
            if (text.startsWith("Added") || text.startsWith("Removed")) into.add(text);
        }
        for (Component child : part.getSiblings()) hovers(child, into);
    }

    /** "28,183", "60.5k" */
    static long amount(String text) {
        String t = text.replace(",", "").toLowerCase(Locale.ROOT);
        long unit = t.endsWith("k") ? 1_000 : t.endsWith("m") ? 1_000_000 : t.endsWith("b") ? 1_000_000_000 : 1;
        try {
            return (long) Math.floor(Double.parseDouble(unit == 1 ? t : t.substring(0, t.length() - 1)) * unit + 1e-6);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ── keeping them ─────────────────────────────────────────────────────────

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "sacks.json" : "sacks-" + profile + ".json");
    }

    /** Each profile has sacks of its own. */
    private static void load() {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        if (dirty) save();
        loaded = profile;
        SACKS.clear();
        READ.clear();
        try {
            if (!Files.exists(file(profile))) return;
            for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file(profile))).getAsJsonObject().entrySet())
                SACKS.put(e.getKey(), e.getValue().getAsLong());
        } catch (Exception e) {
            System.err.println("[Clover] sacks unreadable: " + e);
        }
    }

    private static void save() {
        dirty = false;
        savedAt = System.currentTimeMillis();
        if (loaded == null) return;
        JsonObject o = new JsonObject();
        SACKS.forEach(o::addProperty);
        try {
            Files.createDirectories(file(loaded).getParent());
            Files.writeString(file(loaded), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] sacks not saved: " + e);
        }
    }
}
