package com.clover.craft;

import com.clover.Text;
import com.clover.custom.HypixelPack;
import com.clover.custom.Looks;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * SkyBlock's crafting and forge recipes, from clover_recipes/recipes.json in the jar.
 * Read the first time something asks, because most sessions never do.
 */
public final class Recipes {
    private Recipes() { }

    /** What a recipe that costs coins calls them. */
    public static final String COINS = "SKYBLOCK_COIN";

    /** One item: its id, its name in its rarity's colour, that name bare, and what it takes to craft it. */
    public record Entry(String id, String name, String plain, String needs, List<String> look) { }

    public record Part(String id, int amount) { }

    /** {@code seconds} is 0 at a crafting table. There {@code slots} has nine places, and null is an empty one. */
    public record Recipe(String result, int count, int seconds, List<Part> slots) {
        public boolean forge() { return seconds > 0; }

        /** Every material once, with how many it takes to craft this so many times. */
        public Map<String, Long> materials(int times) {
            Map<String, Long> out = new LinkedHashMap<>();
            for (Part p : slots) if (p != null) out.merge(p.id(), (long) p.amount() * times, Long::sum);
            return out;
        }
    }

    private static final Map<String, Entry> ITEMS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<String, List<Recipe>> BY_RESULT = new HashMap<>();
    private static final Map<String, String> BY_NAME = new HashMap<>();
    /** Everything with a recipe, by name. */
    private static List<Entry> craftable;
    private static final Map<String, ItemStack> STACKS = new HashMap<>();
    private static long builtAt;

    public static Entry item(String id) {
        load();
        return ITEMS.get(id);
    }

    /** Never null: an id nobody has heard of stands for itself. */
    public static Entry known(String id) {
        Entry e = item(id);
        return e != null ? e : new Entry(id, "§f" + id, id, "", List.of("barrier"));
    }

    public static List<Recipe> of(String id) {
        load();
        return BY_RESULT.getOrDefault(id, List.of());
    }

    public static List<Entry> craftable() {
        load();
        return craftable;
    }

    /** The id of the item with this name, however it is coloured or decorated, or null. */
    public static String named(String name) {
        load();
        return BY_NAME.get(bare(name));
    }

    /** Hypixel puts symbols in front of some names, and not the same ones everywhere. */
    private static String bare(String name) {
        return Text.strip(name).transform(Recipes::plainLetters).trim().toLowerCase(Locale.ROOT);
    }

    /** What matches every word of the search, those starting with it first. */
    public static List<Entry> search(List<Entry> in, String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return in;
        String[] words = q.split("\\s+");
        List<Entry> first = new ArrayList<>(), rest = new ArrayList<>();
        next:
        for (Entry e : in) {
            String name = e.plain().toLowerCase(Locale.ROOT);
            for (String word : words) if (!name.contains(word)) continue next;
            (name.startsWith(q) ? first : rest).add(e);
        }
        first.addAll(rest);
        return first;
    }

    private static synchronized void load() {
        if (craftable != null) return;
        List<Entry> list = new ArrayList<>();
        try (var in = Recipes.class.getResourceAsStream("/assets/clover_recipes/recipes.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            ITEMS.put(COINS, new Entry(COINS, "§6Coins", "Coins", "", List.of("gold_nugget")));
            read(root.getAsJsonObject("items"));
            for (JsonElement e : root.getAsJsonArray("recipes")) {
                JsonArray a = e.getAsJsonArray();
                List<Part> slots = new ArrayList<>();
                for (JsonElement slot : a.get(3).getAsJsonArray()) slots.add(part(slot.getAsString()));
                Recipe r = new Recipe(a.get(0).getAsString(), a.get(1).getAsInt(), a.get(2).getAsInt(), java.util.Collections.unmodifiableList(slots));
                BY_RESULT.computeIfAbsent(r.result(), k -> new ArrayList<>()).add(r);
                // Two items can share a name. The one that things are made from is the one that sacks hold.
                for (Part p : slots) if (p != null && ITEMS.containsKey(p.id())) BY_NAME.putIfAbsent(bare(ITEMS.get(p.id()).name()), p.id());
            }
            for (Entry e : ITEMS.values()) BY_NAME.putIfAbsent(bare(e.name()), e.id());
            for (String id : BY_RESULT.keySet()) list.add(ITEMS.get(id));
            list.sort(Comparator.comparing((Entry e) -> sortKey(e.plain())).thenComparing(Entry::id));
        } catch (Exception e) {
            System.err.println("[Clover] recipes.json unreadable: " + e);
        }
        craftable = List.copyOf(list);
    }

    private static void read(JsonObject items) {
        for (Map.Entry<String, JsonElement> e : items.entrySet()) {
            JsonArray a = e.getValue().getAsJsonArray();
            List<String> look = new ArrayList<>();
            String needs = "";
            for (int i = 1; i < a.size(); i++) {
                String part = a.get(i).getAsString();
                if (part.startsWith("r:")) needs = part.substring(2);
                // Some lists still call music discs by the name they had before Minecraft 1.13.
                else look.add(look.isEmpty() && part.startsWith("record_") ? "music_disc_" + part.substring(7) : part);
            }
            String name = a.get(0).getAsString();
            ITEMS.putIfAbsent(e.getKey(), new Entry(e.getKey(), name, bareCase(name), needs, List.copyOf(look)));
        }
    }

    /** Items that are in no recipe, which only the answers to questions need. */
    public static synchronized void learn(JsonObject items) {
        load();
        read(items);
    }

    /** Every item known so far. */
    public static List<Entry> all() {
        load();
        return List.copyOf(ITEMS.values());
    }

    private static String plainLetters(String s) {
        int i = 0;
        while (i < s.length() && s.charAt(i) >= 0x20 && s.charAt(i) <= 0x7E) i++;
        if (i == s.length()) return s;
        StringBuilder b = new StringBuilder(s.length()).append(s, 0, i);
        for (; i < s.length(); i++) if (s.charAt(i) >= 0x20 && s.charAt(i) <= 0x7E) b.append(s.charAt(i));
        return b.toString();
    }

    private static String bareCase(String name) {
        return Text.strip(name).transform(Recipes::plainLetters).trim();
    }

    /** Minions and enchantments end in a Roman number, which the alphabet puts IX before V. */
    private static String sortKey(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        int space = lower.lastIndexOf(' ');
        int n = space < 0 ? 0 : roman(lower.substring(space + 1));
        return n == 0 ? lower : lower.substring(0, space + 1) + String.format(Locale.ROOT, "%03d", n);
    }

    private static int roman(String s) {
        for (int i = 0; i < s.length(); i++) if ("ivx".indexOf(s.charAt(i)) < 0) return 0;
        int total = 0, last = 0;
        for (int i = s.length() - 1; i >= 0; i--) {
            int v = switch (s.charAt(i)) { case 'i' -> 1; case 'v' -> 5; default -> 10; };
            total += v < last ? -v : v;
            last = v;
        }
        return total;
    }

    private static Part part(String text) {
        if (text.isEmpty()) return null;
        int colon = text.lastIndexOf(':');
        return colon < 0 ? new Part(text, 1) : new Part(text.substring(0, colon), Integer.parseInt(text.substring(colon + 1)));
    }

    // ── pictures ─────────────────────────────────────────────────────────────

    /** A stack that looks like the item. It has the item's id, so texture packs for SkyBlock know it too. */
    public static ItemStack stack(String id) {
        // The look depends on which packs are loaded, and Hypixel's comes and goes with the server.
        long now = System.currentTimeMillis();
        if (now - builtAt > 10_000) {
            builtAt = now;
            STACKS.clear();
        }
        return STACKS.computeIfAbsent(id, k -> build(known(k)));
    }

    private static ItemStack build(Entry e) {
        var item = BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(e.look().getFirst()));
        ItemStack stack = new ItemStack(item == Items.AIR ? Items.PAPER : item);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", e.id());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(e.name()));
        for (String part : e.look()) {
            if (part.equals("g")) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
            else if (part.startsWith("s:")) stack.set(DataComponents.PROFILE, Looks.head(part.substring(2)));
            else if (part.startsWith("c:")) stack.set(DataComponents.DYED_COLOR, new DyedItemColor(Integer.parseInt(part.substring(2))));
            else if (part.startsWith("m:")) {
                Identifier model = Identifier.fromNamespaceAndPath("hypixel_skyblock", part.substring(2));
                if (Minecraft.getInstance().getResourceManager().getResource(model.withPath(p -> "items/" + p + ".json")).isPresent())
                    stack.set(DataComponents.ITEM_MODEL, model);
                else {
                    // Hypixel's pack is only there while you are on Hypixel.
                    ItemStack old = HypixelPack.plain(stack);
                    if (old != null) stack = old;
                }
            }
        }
        return stack;
    }
}
