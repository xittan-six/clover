package com.clover.custom;

import com.clover.Text;
import com.google.common.collect.MapMaker;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * What a look is when it travels, and the looks of the players around you.
 *
 * Only how things are drawn is sent: colours, trims, runes, a skin's texture code, a repaint, and
 * your nickname unless you turned that off. The names you type for items are not. A nickname
 * that is the name of someone around you is not shown, so nobody can pass as them that way.
 *
 * Everything that arrives was written by a stranger. A look is rebuilt field by field from
 * values that are checked here, and anything unexpected is left out rather than drawn.
 */
final class SharedLooks {

    /** As many items as one player's looks may hold; the server refuses anything longer than its own limit. */
    static final int MAX_ITEMS = 64;

    private SharedLooks() {
    }

    /** One item as its owner styled it, and how to know it when we see it. */
    private record Worn(String uuid, String id, String item, String name, Customize.Style style) {
    }

    private static final class Player {
        final List<Worn> items = new ArrayList<>();
        final List<String> paints = new ArrayList<>();
        /** By the item's data, which survives the copy the renderer draws, like Customize.KEYS. */
        final Map<Object, Customize.Style> found = new MapMaker().weakKeys().makeMap();
        Nick.Look name;
        String called = "";
    }

    private static final Map<UUID, Player> PLAYERS = new HashMap<>();
    private static final Map<String, Nick.Look> NAMES = new HashMap<>();
    private static final Customize.Style NONE = new Customize.Style();

    static boolean isEmpty() {
        return PLAYERS.isEmpty() || !Share.receiving();
    }

    /** How a name on screen is drawn, by the lowercase name, or null. */
    static Nick.Look name(String lower) {
        return NAMES.get(lower);
    }

    static boolean anyNames() {
        return !NAMES.isEmpty() && Share.receiving();
    }

    private static int lengths;

    /** One bit for each length one of the names has. */
    static int lengths() { return lengths; }

    private static void measure() {
        lengths = 0;
        for (String n : NAMES.keySet()) lengths |= 1 << Math.min(31, n.length());
    }

    static void clear() {
        for (UUID id : List.copyOf(PLAYERS.keySet())) forget(id);
    }

    static void forget(UUID id) {
        Player was = PLAYERS.remove(id);
        if (was == null) return;
        was.paints.forEach(Paint::drop);
        if (was.name != null) {
            NAMES.remove(was.called);
            measure();
            Nick.changed();
        }
    }

    // ── finding the look for an item ─────────────────────────────────────────

    /** The look its owner gave this item, or null. */
    static Customize.Style style(UUID owner, ItemStack stack) {
        if (isEmpty()) return null;
        Player player = PLAYERS.get(owner);
        if (player == null || player.items.isEmpty()) return null;
        Object data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) return match(player, stack);
        Customize.Style s = player.found.get(data);
        if (s == null) {
            s = match(player, stack);
            player.found.put(data, s == null ? NONE : s);
        }
        return s == NONE ? null : s;
    }

    /**
     * The server says which exact item it is when it sends the item's own number. It does not
     * promise to for what other players hold, so with no number the kind of item is matched, and
     * with nothing but a plain item, the name it shows and at last a single worn piece of that kind.
     */
    private static Customize.Style match(Player player, ItemStack stack) {
        String key = Customize.key(stack);
        if (key == null) return null;
        String uuid = key.startsWith("uuid:") ? key.substring(5) : "";
        String id = Customize.skyBlockId(stack);
        String item = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        if (!uuid.isEmpty()) {
            for (Worn w : player.items) if (w.uuid.equals(uuid)) return w.style;
            for (Worn w : player.items) if (w.uuid.isEmpty() && !id.isEmpty() && w.id.equals(id)) return w.style;
            return null;
        }
        if (!id.isEmpty()) {
            for (Worn w : player.items) if (w.id.equals(id)) return w.style;
            return null;
        }
        String name = Text.plain(stack.getHoverName());
        for (Worn w : player.items) if (w.item.equals(item) && w.name.equals(name)) return w.style;
        if (Customize.slot(stack) == null) return null;
        Customize.Style only = null;
        for (Worn w : player.items) {
            if (!w.item.equals(item)) continue;
            if (only != null) return null;
            only = w.style;
        }
        return only;
    }

    // ── writing yours ────────────────────────────────────────────────────────

    /** Your looks as they are sent, or an empty object when there is nothing to show. */
    static JsonObject write() {
        JsonObject root = new JsonObject();
        JsonObject name = Nick.shared();
        if (name != null) root.add("name", name);
        JsonArray items = new JsonArray();
        if (Customize.enabled()) for (Map.Entry<String, Customize.Style> e : Customize.styles().entrySet()) {
            if (items.size() >= MAX_ITEMS) break;
            JsonObject o = write(e.getValue());
            if (o == null || e.getValue().madeItem == null) continue;
            if (e.getKey().startsWith("uuid:")) o.addProperty("uuid", e.getKey().substring(5));
            if (e.getValue().madeId != null && !e.getValue().madeId.isEmpty()) o.addProperty("id", e.getValue().madeId);
            o.addProperty("item", e.getValue().madeItem);
            if (e.getValue().madeName != null) o.addProperty("name", cut(e.getValue().madeName, 64));
            items.add(o);
        }
        if (!items.isEmpty()) root.add("items", items);
        return root;
    }

    private static JsonObject write(Customize.Style s) {
        JsonObject o = new JsonObject();
        if (s.dyeFlow() != null) o.add("dye_flow", s.dyeFlow().write());
        else if (s.dye != null) o.addProperty("dye", s.dye);
        if (s.glint != Customize.Glint.DEFAULT) o.addProperty("glint", s.glint.name());
        if (s.glintFlow() != null) o.add("glint_flow", s.glintFlow().write());
        else if (s.glintColour != null) o.addProperty("glint_colour", s.glintColour);
        if (s.look != null) {
            JsonObject look = new JsonObject();
            if (s.look.base() != null) look.addProperty("base", s.look.base());
            if (s.look.model() != null) look.addProperty("model", s.look.model());
            String skin = SkullAnims.hash(s.look.skin());
            if (skin != null && !skin.isEmpty()) look.addProperty("skin", skin);
            if (s.look.colour() != null) look.addProperty("colour", s.look.colour());
            o.add("look", look);
        }
        if (s.trimmed()) {
            o.addProperty("trim_pattern", s.trimPattern);
            o.addProperty("trim_material", s.trimMaterial);
        }
        if (s.rune != null) {
            o.addProperty("rune", s.rune);
            o.addProperty("rune_level", s.runeLevel);
        }
        Paint.Packed paint = s.paint == null ? null : Paint.pack(s.paint);
        if (paint != null && paint.png().length <= 6 << 10) {
            JsonObject p = new JsonObject();
            p.addProperty("png", Base64.getEncoder().encodeToString(paint.png()));
            p.addProperty("h", paint.h());
            p.addProperty("ticks", paint.ticks());
            o.add("paint", p);
        }
        return o.isEmpty() ? null : o;
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    // ── reading theirs ───────────────────────────────────────────────────────

    /** Takes in a player's looks in place of any we had. On the game's thread. */
    static void put(UUID id, String called, JsonObject root) {
        forget(id);
        Player player = new Player();
        try {
            if (root.has("name")) player.name = Nick.Look.read(root.getAsJsonObject("name"));
        } catch (RuntimeException ignored) {
        }
        if (root.has("items") && root.get("items").isJsonArray()) for (JsonElement e : root.getAsJsonArray("items")) {
            if (player.items.size() >= MAX_ITEMS) break;
            try {
                JsonObject o = e.getAsJsonObject();
                Customize.Style style = read(o, "shared:" + id + ":" + player.items.size(), player);
                if (!style.empty()) player.items.add(new Worn(str(o, "uuid"), str(o, "id"), str(o, "item"), str(o, "name"), style));
            } catch (RuntimeException ignored) {
                // One unreadable item costs that item, not the rest.
            }
        }
        if (player.items.isEmpty() && player.name == null) return;
        player.called = called.toLowerCase(Locale.ROOT);
        PLAYERS.put(id, player);
        if (player.name != null) {
            NAMES.put(player.called, player.name);
            measure();
            Nick.changed();
        }
    }

    private static Customize.Style read(JsonObject o, String key, Player player) {
        Customize.Style s = new Customize.Style();
        if (o.has("dye_flow")) s.sharedDye = Flow.read(o.getAsJsonObject("dye_flow"));
        else if (o.has("dye")) s.dye = o.get("dye").getAsInt();
        if (o.has("glint")) s.glint = Customize.Glint.valueOf(o.get("glint").getAsString());
        if (o.has("glint_flow")) s.sharedGlint = Flow.read(o.getAsJsonObject("glint_flow"));
        else if (o.has("glint_colour")) s.glintColour = o.get("glint_colour").getAsInt();
        if (o.has("look")) s.look = look(key, o.getAsJsonObject("look"));
        String pattern = str(o, "trim_pattern"), material = str(o, "trim_material");
        if (Identifier.tryParse(pattern) != null && Identifier.tryParse(material) != null && !pattern.isEmpty() && !material.isEmpty()) {
            s.trimPattern = pattern;
            s.trimMaterial = material;
        }
        // Only a rune on the list; what it looks like is never sent.
        if (Runes.get(str(o, "rune")) != null) {
            s.rune = str(o, "rune");
            s.runeLevel = o.has("rune_level") ? Runes.clamp(o.get("rune_level").getAsInt()) : 3;
        }
        if (o.has("paint")) {
            JsonObject p = o.getAsJsonObject("paint");
            try {
                Paint.Image img = Paint.decode(Base64.getDecoder().decode(p.get("png").getAsString()),
                        p.get("h").getAsInt(), p.get("ticks").getAsInt());
                if (img != null) {
                    Paint.show(key, img);
                    player.paints.add(key);
                    s.paint = key;
                }
            } catch (Exception ignored) {
            }
        }
        return s;
    }

    /** Head bases and leather are all a look ever swaps an item for, and models are the game's own. */
    private static final Set<String> BASES = new HashSet<>(List.of("minecraft:player_head", "minecraft:leather_helmet",
            "minecraft:leather_chestplate", "minecraft:leather_leggings", "minecraft:leather_boots"));

    private static Looks.Look look(String key, JsonObject o) {
        String base = str(o, "base"), model = str(o, "model"), skin = str(o, "skin");
        if (!BASES.contains(base)) base = null;
        Identifier known = Identifier.tryParse(model);
        if (model.isEmpty() || known == null || !BuiltInRegistries.ITEM.containsKey(known)) model = null;
        // Only the texture's code travels; the address it is fetched from is always Mojang's.
        String texture = skin.matches("[0-9a-f]{32,80}") ? SkullAnims.texture(skin) : null;
        if (base == null && model == null && texture == null) return null;
        return new Looks.Look(key, "", Looks.Source.OFFICIAL, base, model, texture,
                o.has("colour") ? o.get("colour").getAsInt() : null);
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? cut(o.get(k).getAsString(), 128) : "";
    }
}
