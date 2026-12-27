package com.clover.craft;

import com.clover.SkyBlock;
import com.clover.hud.Hud;
import com.clover.hud.Toast;
import com.clover.hud.TrackerHud;
import com.clover.ui.Draw;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.RecipeScreen;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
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
import java.util.Map;

/** The recipes you starred, on your screen, with how much of each material you have. */
public final class RecipeHud {
    private RecipeHud() { }

    private static final String ID = "inventory.recipes", KEY = ID + ".open";
    private static final int ROW = 11, HEAD = 18, GAP = 5, MOST = 5_000;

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
    private static boolean enabled = true, missing, loaded;
    private static double most = 5;

    public static Module module() {
        return new Module(ID, "Recipes", "Look up any recipe, and star items to see what you still need.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.KeyAction(KEY, "Recipe key", "Opens the browser, or the recipe of the item under your mouse.", "Open", RecipeHud::open),
                new Setting.Note("How to use it", () -> "Type /clover recipes or press your recipe key. Click the star on an item to put its materials on your screen. "
                        + "Open each of your sacks once, so Clover knows what is in them. After that it follows the [Sacks] lines in chat, so leave those on in Hypixel's settings."),
                new Setting.Toggle("Only what's missing", "Leave out materials you have enough of.", () -> missing, v -> missing = v),
                new Setting.Slider("Items on screen", "How many starred items show at once.", 1, 10, 1, () -> most, v -> most = v, ""),
                Hud.position()));
    }

    public static void init() {
        Materials.init();
        Hud.add(ID, "Recipes", .01f, .35f, () -> enabled && SkyBlock.here() && !favorites().isEmpty(), RecipeHud::draw);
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

    private record Line(String label, String value, int colour) { }
    private record Block(String id, String title, String state, boolean ready, List<Line> lines) {
        int height() { return HEAD + lines.size() * ROW; }
    }

    public static String number(long n) {
        return n >= 1_000_000 ? Hud.compact(n) : String.format(Locale.ROOT, "%,d", n);
    }

    private static List<Block> blocks(boolean sample) {
        List<Block> out = new ArrayList<>();
        for (Favorite f : favorites()) {
            if (out.size() >= most) break;
            Recipes.Recipe r = f.recipe();
            if (r == null) continue;
            List<Line> lines = new ArrayList<>();
            int all = 0, done = 0;
            for (Map.Entry<String, Long> e : r.materials(f.times).entrySet()) {
                long have = Materials.have(e.getKey());
                boolean enough = have >= e.getValue();
                all++;
                if (enough) done++;
                if (!enough || !missing) lines.add(new Line(Recipes.known(e.getKey()).name(), number(have) + "/" + number(e.getValue()),
                        enough ? Theme.pos() : have > 0 ? Theme.text() : TrackerHud.labelColour()));
            }
            String title = Recipes.known(f.id).name() + (f.times > 1 ? " §7x" + number(f.times) : "");
            out.add(new Block(f.id, title, done == all ? "Ready" : done + "/" + all, done == all, lines));
        }
        if (out.isEmpty() && sample) out.add(new Block("ASPECT_OF_THE_END", "§9Aspect of the End", "1/2", false, List.of(
                new Line("§aEnchanted Eye of Ender", "12/32", Theme.text()), new Line("§aEnchanted Diamond", "3/1", Theme.pos()))));
        return out;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<Block> blocks = blocks(sample);
        int w = 120, h = -GAP;
        for (Block b : blocks) {
            w = Math.max(w, 20 + font.width(b.title()) + 12 + font.width(b.state()) + 2);
            for (Line l : b.lines()) w = Math.max(w, 4 + font.width(l.label()) + 14 + font.width(l.value()) + 2);
            h += b.height() + GAP;
        }
        h = Math.max(h, HEAD);
        if (g == null) return new int[]{w, h};
        int by = y;
        for (Block b : blocks) {
            g.item(Recipes.stack(b.id()), x, by);
            Draw.text(g, font, b.title(), x + 20, by + 5, Theme.text());
            Draw.textRight(g, font, b.state(), x + w - 2, by + 5, b.ready() ? Theme.pos() : TrackerHud.labelColour());
            int ly = by + HEAD + 1;
            for (Line l : b.lines()) {
                Draw.text(g, font, l.label(), x + 4, ly, Theme.text());
                Draw.textRight(g, font, l.value(), x + w - 2, ly, l.colour());
                ly += ROW;
            }
            by += b.height() + GAP;
        }
        return new int[]{w, h};
    }
}
