package com.clover.craft;

import com.clover.SkyBlock;
import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.hud.Toast;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.RecipeScreen;
import com.clover.ui.Setting;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The recipes you starred, on your screen: the total of what they take, with how much you have. */
public final class RecipeHud {
    private RecipeHud() { }

    private static final String ID = "inventory.recipes", KEY = ID + ".open";
    private static final int BETWEEN = 14, MOST = 5_000;

    /** One starred item: which of its recipes, and how many times to craft it. */
    public static final class Favorite {
        public final String id;
        public int recipe, times = 1;

        Favorite(String id) { this.id = id; }

        public Recipes.Recipe recipe() {
            List<Recipes.Recipe> all = Recipes.of(id);
            return all.isEmpty() ? null : all.get(Math.clamp(recipe, 0, all.size() - 1));
        }

        public void times(int n) { times = Math.clamp(n, 1, MOST); }
    }

    private static final List<Favorite> FAVORITES = new ArrayList<>();
    private static boolean enabled = true, onScreen = true, totals = true, enchanted, missing, loaded;

    public static Module module() {
        return new Module(ID, "Recipes", "Look up any recipe, and star items to see the total of everything they take.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.KeyAction(KEY, "Recipe key", "Opens the browser, or the recipe of the item under your mouse.", "Open", RecipeHud::open),
                new Setting.Note("How to use it", () -> "Type /clover recipes or press your recipe key. Star one or more items to put the total of what they take on your screen, like the iron for all the Enchanted Iron. "
                        + "Open each of your sacks once, so Clover knows what is in them. After that it follows the [Sacks] lines in chat, so leave those on in Hypixel's settings. "
                        + "In Edit HUD, pull the list's side to lay it out sideways, or its corner to change its size."),
                new Setting.Toggle("Total items", "Adds up everything your starred items take, down to what you collect. Off lists each item's own materials.",
                        () -> totals, v -> { totals = v; Totals.changed(); }),
                new Setting.Toggle("Enchanted forms", "Total items stops at enchanted items, like 160 Enchanted Iron rather than 25,600 iron. The Enchanted button in the recipe browser is the same switch.",
                        () -> enchanted, RecipeHud::enchanted),
                new Setting.Toggle("Show on your screen", "Keeps the list on your HUD.", () -> onScreen, v -> onScreen = v),
                new Setting.Toggle("Show in your inventory", "Shows the list beside your inventory. Click a material to open its recipe.",
                        () -> RecipePanel.enabled, v -> RecipePanel.enabled = v),
                new Setting.Toggle("Only what's missing", "Leave out materials you have enough of.", () -> missing, v -> { missing = v; Totals.changed(); }),
                Hud.position()));
    }

    static boolean enabled() { return enabled; }

    static boolean totals() { return totals; }

    public static boolean enchanted() { return enchanted; }

    public static void enchanted(boolean on) {
        enchanted = on;
        Totals.changed();
    }

    static boolean onlyMissing() { return missing; }

    public static void init() {
        Materials.init();
        RecipePanel.init();
        Hud.add(ID, "Recipes", .01f, .35f, () -> enabled && onScreen && SkyBlock.here() && !favorites().isEmpty() && !RecipePanel.showing(), RecipeHud::draw);
        HudLayout.sideways(ID, () -> shown(true).lines().size());
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> !pressed(mc, container, event.key()));
            ScreenMouseEvents.allowMouseClick(screen).register((s, event) -> !pressed(mc, container, Keybinds.mouse(event.button())));
        });
    }

    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.gui.setScreen(new RecipeScreen(mc.gui.screen(), null));
    }

    private static boolean pressed(Minecraft mc, AbstractContainerScreen<?> screen, int key) {
        if (!enabled || key == Keybinds.NONE || key != Keybinds.get(KEY)) return false;
        Slot slot = screen.hoveredSlot;
        if (slot == null || !slot.hasItem()) return false;
        String id = Materials.id(slot.getItem());
        if (Recipes.of(id).isEmpty()) {
            Toast.warn("No recipe", slot.getItem().getHoverName().getString());
            return true;
        }
        mc.schedule(() -> mc.gui.setScreen(new RecipeScreen(screen, id)));
        return true;
    }

    // ── favorites ────────────────────────────────────────────────────────────

    public static List<Favorite> favorites() {
        load();
        return FAVORITES;
    }

    public static Favorite favorite(String id) {
        for (Favorite f : favorites()) if (f.id.equals(id)) return f;
        return null;
    }

    public static void star(String id, int recipe, int times) {
        Favorite f = favorite(id);
        if (f != null) FAVORITES.remove(f);
        else {
            FAVORITES.add(f = new Favorite(id));
            f.recipe = recipe;
            f.times(times);
        }
        save();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("recipes.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            for (JsonElement e : JsonParser.parseString(Files.readString(file())).getAsJsonArray()) {
                JsonObject o = e.getAsJsonObject();
                Favorite f = new Favorite(o.get("id").getAsString());
                f.recipe = o.get("recipe").getAsInt();
                f.times(o.get("times").getAsInt());
                // An item can lose its recipe in an update.
                if (f.recipe() != null) FAVORITES.add(f);
            }
        } catch (Exception e) {
            System.err.println("[Clover] starred recipes unreadable: " + e);
        }
    }

    public static void save() {
        Totals.changed();
        JsonArray list = new JsonArray();
        for (Favorite f : FAVORITES) {
            JsonObject o = new JsonObject();
            o.addProperty("id", f.id);
            o.addProperty("recipe", f.recipe);
            o.addProperty("times", f.times);
            list.add(o);
        }
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), list.toString());
        } catch (Exception e) {
            System.err.println("[Clover] starred recipes not saved: " + e);
        }
    }

    // ── the readout ──────────────────────────────────────────────────────────

    public static String number(long n) {
        return n >= 1_000_000 ? Hud.compact(n) : String.format(Locale.ROOT, "%,d", n);
    }

    private static final Totals.Count SAMPLE = new Totals.Count(List.of(new Totals.Item("ASPECT_OF_THE_END", "§9Aspect of the End")), List.of(
            new Totals.Line("ENDER_PEARL", "Ender Pearl", "1,240/10,240", 9_000, true), new Totals.Line("DIAMOND", "Diamond", "160/160", 0, true)));

    private static Totals.Count shown(boolean sample) {
        Totals.Count c = Totals.count();
        return sample && c.items().isEmpty() ? SAMPLE : c;
    }

    /** What the list is for, and under it a box with the totals, in as many columns as Edit HUD asks for. */
    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        Totals.Count c = shown(sample);
        List<Totals.Line> lines = c.lines();
        int cell = 110;
        for (Totals.Line l : lines) cell = Math.max(cell, Totals.width(font, l));
        cell = Math.max(cell, Totals.headWidth(font, c.items()) - 2 * Totals.PAD);

        // Never past the screen: a list too long for one column takes more, and what still does not fit is counted.
        var window = Minecraft.getInstance().getWindow();
        float scale = HudLayout.scale(ID);
        int most = Math.max(1, ((int) (window.getGuiScaledWidth() / scale) - 2 * Totals.PAD + BETWEEN) / (cell + BETWEEN));
        int wanted = Math.clamp(HudLayout.columns(ID), 1, lines.size());
        int columns = Math.min(wanted, most), head, deep, room;
        while (true) {
            head = Totals.headHeight(c.items(), wide(columns, cell));
            room = Math.max(1, ((int) (window.getGuiScaledHeight() / scale) - head - Totals.LABEL - 2 * Totals.PAD) / Totals.ROW);
            deep = Math.ceilDiv(lines.size(), columns);
            if (deep <= room || columns >= most) break;
            columns++;
        }
        deep = Math.min(deep, room);
        // Four rows over three columns only fill two of them.
        columns = Math.min(columns, Math.ceilDiv(lines.size(), deep));
        int w = wide(columns, cell), box = Totals.LABEL + deep * Totals.ROW + 2 * Totals.PAD - 2;
        if (g == null) return new int[]{w, head + box};

        Totals.head(g, font, c.items(), x, y, w);
        Totals.box(g, font, x, y + head, w, box);
        int fit = columns * deep, left = lines.size() - fit;
        for (int i = 0; i < Math.min(fit, lines.size()); i++) {
            Totals.Line l = left > 0 && i == fit - 1 ? new Totals.Line(null, "and " + (left + 1) + " more", "", 1, false) : lines.get(i);
            Totals.row(g, font, l, x + Totals.PAD + i / deep * (cell + BETWEEN), y + head + Totals.PAD + Totals.LABEL + i % deep * Totals.ROW, cell);
        }
        return new int[]{w, head + box};
    }

    private static int wide(int columns, int cell) { return columns * (cell + BETWEEN) - BETWEEN + 2 * Totals.PAD; }
}
