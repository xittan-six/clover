package com.clover.custom;

import com.clover.Servers;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.google.common.collect.MapMaker;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.equipment.Equippable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-item cosmetics only this client sees: a name, a leather colour, the enchant glint
 * and its colour, and which item it looks like. Animated colours live in Dyes and items
 * point at them.
 *
 * Nothing here touches the real stack. The server's item is what inventories, prices and
 * every parser in the mod read; a styled copy is swapped in only where an item is drawn
 * (see ItemCustomizeMixin), and the name only where a name is shown (getStyledHoverName,
 * which is the tooltip's first line and the hotbar popup, never getHoverName, which half
 * the mod matches drop names against).
 *
 * Edits are keyed by Hypixel's per-item uuid, so recolouring one Sorrow chestplate leaves
 * your other one alone. An item without one (materials, vanilla blocks) falls back to its
 * SkyBlock id, so it applies to every copy; the screen says which it is.
 *
 * Only your own items take these. What another player holds or wears takes that player's
 * looks (see SharedLooks), or nothing.
 */
public final class Customize {

    public static final String ID = "item_customize";
    /**
     * In the game's Controls, not Clover's menu, so it can be any key or mouse button
     * and sits with the binds people already know. Unbound by default: every free key is
     * someone's, and this one is only wanted by people who go looking for it.
     */
    private static final KeyMapping KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.clover.customize", InputConstants.Type.KEYBOARD, InputConstants.UNKNOWN.getValue(),
            com.clover.CloverClient.KEYS));

    /** Glint: leave the server's choice, force it on, or force it off. */
    public enum Glint { DEFAULT, ON, OFF }

    /**
     * One item's edits. Every field null (or DEFAULT) means "as the server sent it".
     * Colours are 0xFFRRGGBB, or {@link Setting.Color#CHROMA} for the moving rainbow.
     */
    public static final class Style {
        public String name;
        public Integer dye;
        public Glint glint = Glint.DEFAULT;
        public Integer glintColour;
        /**
         * A saved dye (see Dyes) for the leather and the glint; when set and still in the
         * library it wins over the single colour above. Set one, clear the other.
         */
        public String dyeId, glintId;
        /** What the item looks like instead (see Looks), or null for its own look. */
        public Looks.Look look;
        /** An armour trim, both ids or neither, e.g. "minecraft:silence" and "minecraft:amethyst". */
        public String trimPattern, trimMaterial;
        /** A repainted texture (see Paint), by file name, or null. */
        public String paint;
        /** A SkyBlock rune (see Runes) by Hypixel's id, or null, and its level from 1 to 3. */
        public String rune;
        public int runeLevel = 3;
        /** What the edits were made on, so another player's Clover can tell which of your items they are for. */
        String madeId, madeItem, madeName;
        /** On another player's look only: the colours themselves, since their dye library is not here. */
        Flow sharedDye, sharedGlint;

        public boolean trimmed() {
            return trimPattern != null && trimMaterial != null;
        }

        public Flow dyeFlow() {
            return sharedDye != null ? sharedDye : Dyes.flow(dyeId);
        }

        public Flow glintFlow() {
            return sharedGlint != null ? sharedGlint : Dyes.flow(glintId);
        }

        boolean empty() {
            return (name == null || name.isBlank()) && !dyed() && glint == Glint.DEFAULT
                    && !glintTinted() && look == null && !trimmed() && paint == null && rune == null;
        }

        /** Puts a colour or a saved dye (or neither) on the glint or the leather. */
        void colour(boolean onGlint, Integer colour, String id) {
            if (!onGlint) {
                dye = colour;
                dyeId = id;
                return;
            }
            glintColour = colour;
            glintId = id;
            if ((colour != null || id != null) && glint == Glint.OFF) glint = Glint.DEFAULT;
        }

        boolean dyed() {
            return dye != null || dyeFlow() != null;
        }

        boolean glintTinted() {
            return glintColour != null || glintFlow() != null;
        }

        int dyeAt(long now, float height) {
            Flow f = dyeFlow();
            return f != null ? f.at(now, height) : 0xFF000000 | Setting.Color.live(dye);
        }

        int glintAt(long now) {
            Flow f = glintFlow();
            return f != null ? f.at(now, 0) : 0xFF000000 | Setting.Color.live(glintColour);
        }

        boolean moving() {
            Flow d = dyeFlow(), g = glintFlow();
            if (look != null && look.skin() != null && SkullAnims.animated(look.skin())) return true;
            return d != null && d.moving() || g != null && g.moving()
                    || d == null && Integer.valueOf(Setting.Color.CHROMA).equals(dye)
                    || g == null && Integer.valueOf(Setting.Color.CHROMA).equals(glintColour);
        }
    }

    private static boolean enabled = true;
    private static final Map<String, Style> STYLES = new LinkedHashMap<>();
    private static boolean loaded;

    /** Bumped on every edit, so cached copies know to rebuild. */
    private static int version;

    private Customize() {
    }

    // ── module ───────────────────────────────────────────────────────────────

    public static Module module() {
        load();
        return new Module(ID, "Item Customizer",
                "Restyle your items and blocks" + (Share.server.isEmpty() ? ", just for you." : ", and show your looks to other Clover players."), "Visual",
                () -> enabled, v -> { enabled = v; save(); },
                settings());
    }

    /** The sharing switches only show in a build that has a server to share through. */
    private static List<Setting> settings() {
        List<Setting> out = new java.util.ArrayList<>();
        out.add(new Setting.Action("Customize an item", "Opens the item in your hand. Type /customize, or set a key in Controls to use it over any slot.",
                "Open", Customize::openHeld));
        if (!Share.server.isEmpty()) {
            out.add(new Setting.Toggle("Show others your looks", "Players with Clover see your items and name colours. Your custom names stay private.",
                    Share::sending, Share::sending));
            out.add(new Setting.Toggle("See other players' looks", "Shows the looks that other Clover players made.",
                    Share::receiving, Share::receiving));
        }
        out.add(new Setting.Toggle("Show runes", "The effects of runes you put on in the customizer, and of other Clover players' runes.",
                () -> RuneWorld.show, v -> RuneWorld.show = v));
        out.add(new Setting.Toggle("Minecraft particles", "Makes every rune out of the game's own particles, more like Hypixel's, instead of Clover's dots and pictures. The Runes tab has a button for it too.",
                () -> RuneWorld.plain, v -> RuneWorld.plain = v));
        out.add(new Setting.Slider("Rune amount", "How many particles runes make.", 25, 150, 5, () -> RuneWorld.amount, v -> RuneWorld.amount = v, "%"));
        out.add(new Setting.Toggle("Rune sounds", "The notes, barks and meows some weapon runes make.",
                () -> RuneWorld.sounds, v -> RuneWorld.sounds = v));
        out.add(new Setting.Choice("Own runes in first person", "Which of your own runes play in first person. Off keeps them for third person.",
                List.of(RuneWorld.NONE, RuneWorld.HELD, RuneWorld.ALL), () -> RuneWorld.firstPerson, v -> RuneWorld.firstPerson = v));
        out.add(new Setting.Note("Sharing", Share::status));
        return out;
    }

    static boolean enabled() {
        return enabled;
    }

    public static boolean on() {
        return enabled && Servers.active();
    }

    public static void init() {
        load();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> GlintTint.trim());
        ClientTickEvents.END_CLIENT_TICK.register(mc -> BlockSwaps.tick());
        SkullAnims.load();
        Share.init();
        RuneWorld.init();
        // In the world the key styles the held item.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (KEY.consumeClick()) if (on() && mc.gui.screen() == null && mc.player != null) openHeld();
        });
        // Over a slot it styles that item, so armour you wear or anything in a chest needs
        // no trip to your hand. A KeyMapping's click counter is dead while a screen is open,
        // so screens check the raw event against it. The press is swallowed when it opens
        // the customizer: a mouse bind must not also pick the item up, nor a key bound to
        // something the inventory listens for (E, Q) also close it or drop the item.
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) ->
                    !(KEY.matches(event) && openHovered(mc, container)));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) ->
                    !(KEY.matchesMouse(event) && openHovered(mc, container)));
        });
        net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
                dispatcher.register(net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal("customize").executes(c -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.schedule(Customize::openHeld);
                    return 1;
                })));
    }

    private static boolean openHovered(Minecraft mc, AbstractContainerScreen<?> container) {
        if (!on()) return false;
        Slot slot = container.hoveredSlot;
        if (slot == null || slot.getItem().isEmpty()) return false;
        ItemStack item = slot.getItem();
        mc.schedule(() -> mc.gui.setScreen(new CustomizeScreen(container, item)));
        return true;
    }

    public static void openHeld() {
        Minecraft mc = Minecraft.getInstance();
        ItemStack held = mc.player == null ? ItemStack.EMPTY : mc.player.getMainHandItem();
        mc.gui.setScreen(new CustomizeScreen(mc.gui.screen(), held));
    }

    // ── keys ─────────────────────────────────────────────────────────────────

    private record Keyed(Identifier item, String key, String shared, boolean unique, String id) {
    }

    /**
     * By the custom data object, compared by identity: the renderer draws a fresh copy of
     * each worn stack every frame, and those copies share this object, so a map by stack
     * would decode the whole payload again per piece per frame.
     */
    private static final Map<CustomData, Keyed> KEYS = new MapMaker().weakKeys().makeMap();
    private static final Map<Identifier, Keyed> PLAIN = new HashMap<>();

    /** What this stack's edits are saved under, or null for an empty stack. */
    public static String key(ItemStack stack) {
        Keyed k = keyed(stack);
        return k == null ? null : k.key();
    }

    /** True when the key is this one item rather than every copy of it. */
    public static boolean unique(ItemStack stack) {
        Keyed k = keyed(stack);
        return k != null && k.unique();
    }

    private static Keyed keyed(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (data == null) return PLAIN.computeIfAbsent(item, i -> new Keyed(i, "item:" + i, null, false, ""));
        Keyed k = KEYS.get(data);
        if (k != null && k.item().equals(item)) return k;
        CompoundTag tag = data.copyTag();
        if (tag.contains(PREVIEW_TAG)) {
            k = new Keyed(item, PREVIEW_KEY + tag.getStringOr(PREVIEW_TAG, ""), null, true, "");
            KEYS.put(data, k);
            return k;
        }
        // Hypixel puts these at the root of the custom data; saved or exported items nest them.
        CompoundTag info = tag.contains("id") || tag.contains("uuid") ? tag : tag.getCompoundOrEmpty("ExtraAttributes");
        String id = info.getStringOr("id", "");
        // Every pet has the id PET, so which pet it is tells them apart: "PET:WOLF".
        if (id.equals("PET")) id = "PET:" + petType(info);
        String shared = id.isEmpty() ? "item:" + item : "id:" + id;
        String uuid = info.getStringOr("uuid", "");
        k = uuid.isEmpty() ? new Keyed(item, shared, null, false, id) : new Keyed(item, "uuid:" + uuid, shared, true, id);
        KEYS.put(data, k);
        return k;
    }

    private static final java.util.regex.Pattern PET_TYPE = java.util.regex.Pattern.compile("\"type\"\\s*:\\s*\"(\\w+)\"");

    /** What kind of pet it is, which Hypixel sends as a piece of JSON inside the item's data. */
    private static String petType(CompoundTag info) {
        var m = PET_TYPE.matcher(info.getStringOr("petInfo", ""));
        return m.find() ? m.group(1) : info.getCompoundOrEmpty("petInfo").getStringOr("type", "");
    }

    /** Hypixel's id for a stack ("HYPERION", or "PET:WOLF" for a pet), or "" for anything that is not a SkyBlock item. */
    public static String skyBlockId(ItemStack stack) {
        Keyed k = keyed(stack);
        return k == null ? "" : k.id();
    }

    // ── dye preview ──────────────────────────────────────────────────────────

    /**
     * The figure on the Dyes tab tries dyes on before they are applied. It wears copies of
     * your armour carrying this tag, styled from {@link #TRYING} instead of the saved edits,
     * so they go through the same render hooks as real armour (the flow up the body included)
     * without ever being written to disk.
     */
    private static final String PREVIEW_TAG = "clover_preview", PREVIEW_KEY = "preview:";
    private static final Map<String, Style> TRYING = new HashMap<>();
    private static final Map<String, TryOn> TRIED = new HashMap<>();

    private record TryOn(ItemStack base, int version, String dyeId, boolean glint, ItemStack piece) {
    }

    /** This piece as it would look with the dye on its leather or its glint. One per place on the body. */
    static ItemStack tryOn(ItemStack base, String place, String dyeId, boolean glint) {
        TryOn was = TRIED.get(place);
        if (was != null && was.version() == version && was.glint() == glint && was.dyeId().equals(dyeId)
                && ItemStack.matches(was.base(), base)) return was.piece();
        Style from = style(base), s = new Style();
        if (from != null) {
            s.dye = from.dye;
            s.dyeId = from.dyeId;
            s.glint = from.glint;
            s.glintColour = from.glintColour;
            s.glintId = from.glintId;
            s.look = from.look;
            s.trimPattern = from.trimPattern;
            s.trimMaterial = from.trimMaterial;
        }
        s.colour(glint, null, dyeId);
        ItemStack piece = base.copy();
        CompoundTag tag = base.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putString(PREVIEW_TAG, place);
        piece.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        TRYING.put(PREVIEW_KEY + place, s);
        TRIED.put(place, new TryOn(base.copy(), version, dyeId, glint, piece));
        return piece;
    }

    static void stopTrying() {
        TRYING.clear();
        TRIED.clear();
    }

    // ── edits ────────────────────────────────────────────────────────────────

    /** The edits for this stack, or null when it has none. */
    public static Style style(ItemStack stack) {
        if (STYLES.isEmpty() && TRYING.isEmpty()) return null;
        Keyed k = keyed(stack);
        if (k == null) return null;
        if (k.key().startsWith(PREVIEW_KEY)) return TRYING.get(k.key());
        Style s = STYLES.get(k.key());
        // Edits made on a copy without a uuid cover every copy until one is edited itself.
        return s != null || k.shared() == null ? s : STYLES.get(k.shared());
    }

    /** The edits for this stack, created empty if it had none, for the screen to write into. */
    public static Style edit(ItemStack stack) {
        Keyed k = keyed(stack);
        if (k == null) return new Style();
        Style s = STYLES.get(k.key());
        if (s != null) return s;
        // An every-copy edit becomes this one item's the first time it is edited again.
        Style shared = k.shared() == null ? null : STYLES.remove(k.shared());
        s = shared == null ? new Style() : shared;
        s.madeId = k.id();
        s.madeItem = k.item().toString();
        s.madeName = Text.plain(stack.getHoverName());
        STYLES.put(k.key(), s);
        return s;
    }

    public static int version() {
        return version;
    }

    /** Call after changing a Style from {@link #edit}: drops the cached copies, saves on close. */
    public static void changed() {
        version++;
        STYLES.values().removeIf(Style::empty);
        Share.changed();
    }

    /** A dye left the library: every item wearing it goes back to its own colour. */
    static void forget(String dyeId) {
        for (Style s : STYLES.values()) {
            if (dyeId.equals(s.dyeId)) s.dyeId = null;
            if (dyeId.equals(s.glintId)) s.glintId = null;
        }
        changed();
    }

    /** How many saved items wear this dye, on the leather or the glint. */
    public static int uses(String dyeId) {
        int n = 0;
        for (Style s : STYLES.values()) if (dyeId.equals(s.dyeId) || dyeId.equals(s.glintId)) n++;
        return n;
    }

    public static void reset(ItemStack stack) {
        Keyed k = keyed(stack);
        if (k != null) {
            STYLES.remove(k.key());
            if (k.shared() != null) STYLES.remove(k.shared());
        }
        version++;
        Share.changed();
    }

    public static boolean dyeable(ItemStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.has(DataComponents.DYED_COLOR)) return true;
        // 26.1 has no "dyeable" tag any more; the leather pieces and wolf armour are the
        // items whose models take a dye tint.
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return path.startsWith("leather_") || path.equals("wolf_armor") || leatherFor(stack) != null;
    }

    /**
     * The leather piece that stands in for armour of another material once it is dyed, or
     * null when there is none (a head, an elytra). Only leather has a layer that takes a
     * colour, so a dyed diamond chestplate is drawn as a leather one.
     */
    private static Item leatherFor(ItemStack stack) {
        EquipmentSlot slot = slot(stack);
        if (slot == null) return null;
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        return switch (slot) {
            case HEAD -> path.endsWith("_helmet") ? Items.LEATHER_HELMET : null;
            case CHEST -> path.endsWith("_chestplate") ? Items.LEATHER_CHESTPLATE : null;
            case LEGS -> path.endsWith("_leggings") ? Items.LEATHER_LEGGINGS : null;
            case FEET -> path.endsWith("_boots") ? Items.LEATHER_BOOTS : null;
            default -> null;
        };
    }

    /** The stack in leather if it is made of something that can't show a colour. */
    private static ItemStack inLeather(ItemStack stack) {
        Item leather = leatherFor(stack);
        if (leather == null || leather == stack.getItem()) return stack;
        ItemStack out = stack.transmuteCopy(leather);
        out.set(DataComponents.ITEM_MODEL, leather.components().get(DataComponents.ITEM_MODEL));
        out.set(DataComponents.EQUIPPABLE, leather.components().get(DataComponents.EQUIPPABLE));
        return out;
    }

    // ── styled copies, for drawing ───────────────────────────────────────────

    /** What of the stack decides its copy; a change in any of it makes a new one. */
    private record Look(Object item, Object dye, Object model, Object foil, int damage, int version, long frame, boolean painted, Style style) {
        static Look of(ItemStack s, long frame, Style style) {
            return new Look(s.getItem(), s.get(DataComponents.DYED_COLOR), s.get(DataComponents.ITEM_MODEL),
                    s.get(DataComponents.ENCHANTMENT_GLINT_OVERRIDE), s.getDamageValue(), Customize.version, frame, !Paint.unpainted, style);
        }
    }

    private record Styled(Look look, ItemStack copy) {
    }

    /** Keyed by the custom data object when there is one, for the reason KEYS is. */
    private static final Map<Object, Styled> STYLED = new MapMaker().weakKeys().makeMap();

    private record Colours(int glint, int worn, Flow flow, String paint, boolean dyed, boolean look) {
    }

    /** The colours of each styled copy, read back by the glint and armour hooks. */
    private static final Map<ItemStack, Colours> COLOURS = new MapMaker().weakKeys().makeMap();

    /**
     * The stack to draw in place of this one. The same object when it has no edits, which
     * is nearly every stack, so the hook costs a map miss.
     */
    public static ItemStack forRender(ItemStack stack, Entity owner) {
        if (bypass || stack == null || stack.isEmpty()) return stack;
        boolean theirs = theirs(owner);
        if (theirs ? SharedLooks.isEmpty() : STYLES.isEmpty() && TRYING.isEmpty()) return stack;
        // The screen's own preview shows the edits even with the module off or off-server:
        // you are looking at what it will look like, not at what is live.
        boolean editing = Minecraft.getInstance().gui.screen() instanceof CustomizeScreen;
        if (!editing && !on()) return stack;
        Style s = theirs ? SharedLooks.style(owner.getUUID(), stack) : style(stack);
        if (s == null) return stack;
        return styled(stack, s);
    }

    /** Whether what this entity holds and wears belongs to another player. */
    private static boolean theirs(Entity owner) {
        return owner instanceof Player && owner != Minecraft.getInstance().player;
    }

    /**
     * Set while the screen draws the untouched item for "hold to compare". Safe as a plain
     * flag because a GUI item resolves its model at the g.item call, on this thread, not
     * later when the batch is drawn.
     */
    public static boolean bypass;

    private static ItemStack styled(ItemStack stack, Style s) {
        long now = System.currentTimeMillis();
        // A moving item rebuilds its copy every 44 ms rather than every frame: smooth to the
        // eye, and bounded. Worn armour blends per frame on top of that (FlowPaint).
        Look look = Look.of(stack, s.moving() ? now / 44 : 0, s);
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        Object by = data != null ? data : stack;
        Styled c = STYLED.get(by);
        if (c != null && c.look().equals(look)) return c.copy();
        ItemStack copy = stack.copy();
        // The look goes on first, so a dye goes over it: a SkyBlock leather piece in your colour.
        if (s.look != null) copy = Looks.apply(copy, s.look);
        boolean dyed = s.dyed() && dyeable(copy);
        if (dyed) {
            copy = inLeather(copy);
            // Texture packs pick a SkyBlock item's icon by its id, and theirs would hide the colour.
            copy.remove(DataComponents.CUSTOM_DATA);
        }
        if (s.trimmed()) trim(copy, s);
        if (dyed) copy.set(DataComponents.DYED_COLOR, new DyedItemColor(s.dyeAt(now, middle(stack)) & 0xFFFFFF));
        if (s.glint == Glint.ON || (s.glint == Glint.DEFAULT && s.glintTinted()))
            copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        else if (s.glint == Glint.OFF) copy.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, false);
        // 0 is "no tint" to the glint hooks, so a live colour always carries its alpha.
        int glint = !s.glintTinted() || s.glint == Glint.OFF ? 0 : s.glintAt(now);
        int worn = glint != 0 ? glint : s.glint == Glint.ON ? VANILLA_GLINT : 0;
        Flow df = s.dyeFlow();
        Flow flow = dyed && df != null && df.spread != 0 ? df : null;
        COLOURS.put(copy, new Colours(glint, worn, flow, s.paint != null && !Paint.unpainted ? s.paint : null, dyed, s.look != null));
        STYLED.put(by, new Styled(look, copy));
        return copy;
    }

    /**
     * Trims are registry entries the server sends; an id this world does not have (or no
     * world yet) leaves the piece untrimmed rather than failing the draw.
     */
    private static void trim(ItemStack copy, Style s) {
        var level = Minecraft.getInstance().level;
        if (level == null || slot(copy) == null) return;
        try {
            var patterns = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_PATTERN);
            var materials = level.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.TRIM_MATERIAL);
            var p = patterns.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.TRIM_PATTERN, Identifier.parse(s.trimPattern)));
            var m = materials.get(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.TRIM_MATERIAL, Identifier.parse(s.trimMaterial)));
            if (p.isPresent() && m.isPresent())
                copy.set(DataComponents.TRIM, new net.minecraft.world.item.equipment.trim.ArmorTrim(m.get(), p.get()));
        } catch (RuntimeException ignored) {
        }
    }

    /** Vanilla's glint, as the one flat colour that looks like it. */
    static final int VANILLA_GLINT = 0xFF8F5CE6;

    /** Where on the body the middle of a piece sits, 0 soles to 1 crown: its icon's colour in a spread. */
    static float middle(ItemStack stack) {
        EquipmentSlot slot = slot(stack);
        if (slot == null) return .5f;
        return switch (slot) {
            case FEET -> .1f;
            case LEGS -> .28f;
            case CHEST -> .57f;
            case HEAD -> .87f;
            default -> .5f;
        };
    }

    /** Dyeable as it is drawn: a SkyBlock leather look makes any item take a dye. */
    public static boolean dyeableAsStyled(ItemStack stack) {
        Style s = style(stack);
        return dyeable(s == null || s.look == null ? stack : Looks.apply(stack.copy(), s.look));
    }

    /** The armour slot this item is worn in, or null. */
    static EquipmentSlot slot(ItemStack stack) {
        Equippable e = stack.get(DataComponents.EQUIPPABLE);
        return e == null || !e.slot().isArmor() ? null : e.slot();
    }

    /**
     * The player head to wear in place of this helmet when its look is a head, or null.
     * Skulls go through here too: the head layer reads a skull's skin straight off the
     * worn stack, so a SkyBlock helmet with another head as its look would otherwise keep its own.
     */
    public static ItemStack wornHead(ItemStack stack, Entity owner) {
        if (stack == null || stack.isEmpty()) return null;
        Style s = theirs(owner) ? SharedLooks.style(owner.getUUID(), stack) : style(stack);
        if (s == null || s.look == null || s.look.skin() == null) return null;
        ItemStack shown = forRender(stack, owner);
        return shown == stack ? null : shown;
    }

    /** The glint colour for a stack that came out of {@link #forRender}, or 0. */
    public static int glintOf(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? 0 : c.glint();
    }

    /** The glint colour to draw a worn copy with, or 0 for vanilla's. */
    public static int wornGlintOf(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? 0 : c.worn();
    }

    /** The flow to spread up a worn copy, or null when it is one colour all over. */
    public static Flow wornFlow(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? null : c.flow();
    }

    /** Whether a stack that came out of {@link #forRender} carries a dye of yours. */
    public static boolean dyed(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c != null && c.dyed();
    }

    /** Whether this stack came out of {@link #forRender} with something of yours on it. */
    static boolean drawn(ItemStack stack) {
        return stack != null && COLOURS.containsKey(stack);
    }

    /** Whether it is dyed or looks like something else, so a texture pack's own armour would hide that. */
    static boolean restyled(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c != null && (c.dyed() || c.look());
    }

    /** The repaint to draw a stack that came out of {@link #forRender} with, or null. */
    public static String paintOf(ItemStack drawn) {
        Colours c = drawn == null || COLOURS.isEmpty() ? null : COLOURS.get(drawn);
        return c == null ? null : c.paint();
    }

    /** Every item you have styled, by the key it is saved under. */
    static Map<String, Style> styles() {
        return STYLES;
    }

    /** The custom name, or null to keep the server's. */
    public static Component name(ItemStack stack) {
        if (!on()) return null;
        Style s = style(stack);
        return s == null || s.name == null || s.name.isBlank() ? null : FormatCodes.parse(s.name);
    }

    /** The hue a chroma value is at right now, the same clock the item copies use. */
    public static int chromaNow() {
        return 0xFF000000 | (Mth.hsvToRgb((System.currentTimeMillis() % 4000) / 4000f, 0.8f, 1f) & 0xFFFFFF);
    }

    // ── disk ─────────────────────────────────────────────────────────────────

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("customize.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        Path f = file();
        if (!Files.exists(f)) {
            Dyes.seed();
            return;
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            enabled = !root.has("enabled") || root.get("enabled").getAsBoolean();
            Dyes.read(root);
            BlockSwaps.read(root);
            if (root.has("items")) for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Style s = new Style();
                if (o.has("name")) s.name = o.get("name").getAsString();
                if (o.has("dye")) s.dye = o.get("dye").getAsInt();
                if (o.has("glint")) try { s.glint = Glint.valueOf(o.get("glint").getAsString()); } catch (IllegalArgumentException ignored) { }
                if (o.has("glint_colour")) s.glintColour = o.get("glint_colour").getAsInt();
                if (o.has("dye_id")) s.dyeId = o.get("dye_id").getAsString();
                if (o.has("glint_id")) s.glintId = o.get("glint_id").getAsString();
                if (o.has("made_id")) s.madeId = o.get("made_id").getAsString();
                if (o.has("made_item")) s.madeItem = o.get("made_item").getAsString();
                if (o.has("made_name")) s.madeName = o.get("made_name").getAsString();
                if (o.has("paint")) s.paint = o.get("paint").getAsString();
                if (o.has("trim_pattern") && o.has("trim_material")) {
                    s.trimPattern = o.get("trim_pattern").getAsString();
                    s.trimMaterial = o.get("trim_material").getAsString();
                }
                if (o.has("rune") && Runes.get(o.get("rune").getAsString()) != null) {
                    s.rune = o.get("rune").getAsString();
                    s.runeLevel = o.has("rune_level") ? Runes.clamp(o.get("rune_level").getAsInt()) : 3;
                }
                if (o.has("look")) s.look = Looks.Look.read(o.getAsJsonObject("look"));
                if (!s.empty()) STYLES.put(e.getKey(), s);
            }
        } catch (Exception e) {
            // A hand-edited file that no longer parses should cost its edits, not the game.
            System.err.println("[Clover] customize.json unreadable: " + e);
        }
        version++;
    }

    public static void save() {
        JsonObject root = new JsonObject();
        root.addProperty("enabled", enabled);
        JsonObject items = new JsonObject();
        for (Map.Entry<String, Style> e : STYLES.entrySet()) {
            Style s = e.getValue();
            if (s.empty()) continue;
            JsonObject o = new JsonObject();
            if (s.name != null && !s.name.isBlank()) o.addProperty("name", s.name);
            if (s.dye != null) o.addProperty("dye", s.dye);
            if (s.glint != Glint.DEFAULT) o.addProperty("glint", s.glint.name());
            if (s.glintColour != null) o.addProperty("glint_colour", s.glintColour);
            if (s.dyeId != null) o.addProperty("dye_id", s.dyeId);
            if (s.glintId != null) o.addProperty("glint_id", s.glintId);
            if (s.look != null) o.add("look", s.look.write());
            if (s.paint != null) o.addProperty("paint", s.paint);
            if (s.rune != null) {
                o.addProperty("rune", s.rune);
                o.addProperty("rune_level", s.runeLevel);
            }
            if (s.trimmed()) {
                o.addProperty("trim_pattern", s.trimPattern);
                o.addProperty("trim_material", s.trimMaterial);
            }
            if (s.madeId != null) o.addProperty("made_id", s.madeId);
            if (s.madeItem != null) o.addProperty("made_item", s.madeItem);
            if (s.madeName != null) o.addProperty("made_name", s.madeName);
            items.add(e.getKey(), o);
        }
        root.add("items", items);
        Dyes.write(root);
        BlockSwaps.write(root);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(root));
        } catch (Exception e) {
            System.err.println("[Clover] customize.json not saved: " + e);
        }
    }
}
