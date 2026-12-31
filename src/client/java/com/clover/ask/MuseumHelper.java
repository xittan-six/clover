package com.clover.ask;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.Config;
import com.clover.CloverClient;
import com.clover.craft.Materials;
import com.clover.craft.Recipes;
import com.clover.storage.SnapshotStore;
import com.clover.ui.Anim;
import com.clover.ui.Chrome;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.TalismanScreen;
import com.clover.ui.Theme;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.cursor.CursorTypes;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * The Museum helper: on the right of the Museum's menus, what is still missing with the easiest first,
 * and what of it can be crafted right now, which a small box on top of the menu brings up.
 *
 * What is donated is read from the category pages, where a grey dye is something missing and a lime dye
 * something donated but not on show, and is remembered for each profile. Only what a page has shown to be
 * missing is listed. What the Museum takes is in clover_ask/museum.json, without the Special Items.
 */
public final class MuseumHelper {
    private MuseumHelper() { }

    private static final String ID = "tools.museum", OWN = "Your Museum", OTHERS = "'s Museum", PAGE = "Museum ➜";
    private static final int PAD = 7, ROW = 22, HEAD = 40, WIDE = 210, LEAST = 110, TOP = 28, BOX_H = 14;
    private static final float LEAST_ZOOM = .65f;

    /** {@code below} is the one this counts for too, and {@code set} the pieces when it is given as a whole. */
    private record Kept(String id, String in, int xp, String below, String name, String icon, List<String> set) {
        List<String> pieces() { return set.isEmpty() ? List.of(id) : set; }
        String called() { return name.isEmpty() ? Recipes.known(id).plain() : name; }
    }

    /** One line of the list. {@code open} is what a click asks about or crafts. */
    record Line(String id, String icon, String name, int xp, String price, String brief, double hours, String open) { }

    private static boolean enabled = true, box = true;

    private static Map<String, Kept> kept;
    /** Every name and piece, and what it is a part of. */
    private static final Map<String, String> NAMES = new HashMap<>(), PART_OF = new HashMap<>(), SAME = new HashMap<>();
    /** What each one is given along with. */
    private static final Map<String, List<String>> ABOVE = new HashMap<>();
    /** What the menus said: true when donated, false when missing. */
    private static final Map<String, Boolean> SEEN = new TreeMap<>();
    private static String loaded;
    /** Inside someone else's Museum, whose pages look the same. */
    private static boolean visiting;
    private static CompletableFuture<Void> warm;

    public static Module module() {
        return new Module(ID, "Museum Helper", "What your Museum is missing, the easiest first, and what you can craft for it.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Toggle("Craft box", "A small box on top of the menu that lists what you can craft.", () -> box, v -> box = v),
                new Setting.Slider("Size", "How big the text and items in it are.", 60, 160, 5, () -> size, v -> size = v, "%"),
                new Setting.Action("Put it back", "To its own place and size on the right of the menu. A double-click on its title does the same.", "Reset", () -> frame = null),
                new Setting.Note("Move and resize it", () -> "In the Museum, drag it by its title to move it, and drag an edge or a corner to resize it. It stays where you put it."),
                new Setting.Note("How to use it", () -> "Open your Museum. The list is on the right of the menu. Open every page of each category once so Clover learns what is missing, "
                        + "and it remembers that for each profile. Click an item to see how to get it."),
                new Setting.Note("What you can craft", () -> "Items you have all the parts for, on you or in your sacks. Open your sacks once so Clover knows what's in them. "
                        + "Click one to open Hypixel's own recipe menu for it, where you can press Supercraft."),
                new Setting.Note("Left out", () -> "Special Items aren't listed, because they give no SkyBlock XP and the Museum only has room for some of them.")));
    }

    // ── what the Museum takes ────────────────────────────────────────────────

    private static synchronized Map<String, Kept> kept() {
        if (kept != null) return kept;
        Sources.load();
        Map<String, Kept> all = new LinkedHashMap<>();
        try (var in = MuseumHelper.class.getResourceAsStream("/assets/clover_ask/museum.json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("items").entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                List<String> set = new ArrayList<>();
                if (o.has("set")) for (JsonElement p : o.getAsJsonArray("set")) set.add(p.getAsString());
                Kept k = new Kept(e.getKey(), o.get("in").getAsString(), o.get("xp").getAsInt(), text(o, "below"), text(o, "name"), o.has("icon") ? text(o, "icon") : e.getKey(), List.copyOf(set));
                all.put(k.id(), k);
                for (String p : k.pieces()) PART_OF.put(p, k.id());
                if (!k.below().isEmpty()) ABOVE.computeIfAbsent(k.below(), b -> new ArrayList<>()).add(k.id());
            }
            for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("same").entrySet()) SAME.put(e.getKey(), e.getValue().getAsString());
        } catch (Exception e) {
            System.err.println("[Clover] museum.json unreadable: " + e);
        }
        // Whole names first, so that "Divan Equipment" isn't taken for Divan's Armor.
        for (Kept k : all.values()) {
            NAMES.put(plain(k.called()), k.id());
            if (!k.set().isEmpty()) NAMES.putIfAbsent(plain(k.id()), k.id());
        }
        for (Kept k : all.values()) if (!k.set().isEmpty()) {
            NAMES.putIfAbsent(bare(k.called()), k.id());
            NAMES.putIfAbsent(bare(k.id()), k.id());
        }
        return kept = all;
    }

    private static String text(JsonObject o, String key) { return o.has(key) ? o.get(key).getAsString() : ""; }

    private static String plain(String name) { return name.toLowerCase(Locale.ROOT).replace("'s", "").replaceAll("[^a-z0-9]", ""); }

    private static String bare(String name) { return plain(name).replaceAll("(armor|equipment|set)$", ""); }

    /** Which entry a menu's item stands for, or null. */
    private static String entry(ItemStack stack) {
        kept();
        String id = Materials.id(stack);
        id = SAME.getOrDefault(id, id);
        if (PART_OF.containsKey(id)) return PART_OF.get(id);
        String name = Text.plain(stack.getHoverName()).trim(), found = NAMES.get(plain(name));
        return found != null ? found : NAMES.get(bare(name));
    }

    // ── what you have given ──────────────────────────────────────────────────

    private static String title(AbstractContainerScreen<?> s) { return Text.plain(s.getTitle()).trim(); }

    private static boolean museum(AbstractContainerScreen<?> s) {
        String t = title(s);
        return enabled && SkyBlock.here() && (t.contains(OWN) || t.contains(PAGE) && !visiting);
    }

    /** The category a page is of, or "" on the first menu and any page that isn't of one. */
    private static String category(AbstractContainerScreen<?> s) {
        String t = title(s);
        int at = t.indexOf(PAGE);
        if (at < 0) return "";
        String name = t.substring(at + PAGE.length()).trim().toLowerCase(Locale.ROOT);
        for (Kept k : kept().values()) if (name.startsWith(k.in())) return k.in();
        return "";
    }

    private static void read(AbstractContainerScreen<?> s) {
        if (!title(s).contains(PAGE)) return;
        load();
        boolean changed = false;
        for (Slot slot : s.getMenu().slots) {
            if (slot.container instanceof Inventory || !slot.hasItem()) continue;
            int column = slot.getContainerSlot() % 9;
            if (slot.getContainerSlot() < 9 || slot.getContainerSlot() > 44 || column == 0 || column == 8) continue;
            ItemStack stack = slot.getItem();
            String id = entry(stack);
            if (id == null) continue;
            boolean given = !stack.is(Items.DYE.pick(DyeColor.GRAY));
            Boolean was = SEEN.put(id, given);
            changed |= was == null || was != given;
        }
        if (!changed) return;
        save();
        redo();
    }

    /** Donated, missing, or null when no page has said. */
    private static Boolean given(String id) {
        Boolean seen = SEEN.get(id);
        if (seen != null) return seen;
        // Something better of the same kind counts for this one.
        for (String up : ABOVE.getOrDefault(id, List.of())) if (Boolean.TRUE.equals(given(up))) return true;
        return null;
    }

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "museum.json" : "museum-" + profile + ".json");
    }

    private static void load() {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        loaded = profile;
        SEEN.clear();
        redo();
        try {
            if (Files.exists(file(profile))) for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file(profile))).getAsJsonObject().entrySet()) SEEN.put(e.getKey(), e.getValue().getAsBoolean());
        } catch (Exception e) {
            System.err.println("[Clover] museum unreadable: " + e);
        }
    }

    private static void save() {
        JsonObject o = new JsonObject();
        SEEN.forEach(o::addProperty);
        try {
            Files.createDirectories(file(loaded).getParent());
            Files.writeString(file(loaded), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] could not save the museum: " + e);
        }
    }

    // ── what is easiest ──────────────────────────────────────────────────────

    private static Talismans.Finder finder;
    private static SkyBlock.Mode finderFor;
    private static int finderNews = -1;
    /** What each piece takes, worked out a few at a time. */
    private static Map<String, Talismans.Step> steps = new HashMap<>(), next = steps;
    private static List<Line> missing = List.of(), craft = List.of();
    private static int unseen, given, all;
    private static boolean busy;
    private static String listedFor;
    private static long listedAt;

    private static void redo() { listedAt = 0; }

    /** A few milliseconds a tick, so that opening the menu doesn't stop the game. */
    private static void work(String in) {
        SkyBlock.Mode mode = SkyBlock.mode();
        Market.all();
        if (finder == null || finderFor != mode || finderNews != Market.news()) {
            // With new prices the old order stays up until the new one is whole.
            next = new HashMap<>();
            if (finderFor != mode) steps = next;
            finder = new Talismans.Finder(mode);
            finderFor = mode;
            finderNews = Market.news();
        }
        long until = System.nanoTime() + 4_000_000;
        busy = false;
        for (Kept k : kept().values()) if (Boolean.FALSE.equals(given(k.id()))) for (String p : k.pieces()) if (!next.containsKey(p)) {
            if (System.nanoTime() > until) {
                busy = true;
                break;
            }
            next.put(p, finder.step(p, k.xp()));
        }
        if (!busy) steps = next;
        long now = System.currentTimeMillis();
        if (in.equals(listedFor) && now - listedAt < 1000) return;
        listedFor = in;
        listedAt = now;
        list(in);
    }

    private static void list(String in) {
        List<Line> out = new ArrayList<>(), can = new ArrayList<>();
        unseen = given = all = 0;
        for (Kept k : kept().values()) {
            if (!in.isEmpty() && !k.in().equals(in)) continue;
            all++;
            Boolean has = given(k.id());
            if (has == null) unseen++;
            else if (has) given++;
            else {
                Line line = line(k);
                if (line != null) out.add(line);
                craftable(k, can);
            }
        }
        out.sort(Comparator.comparingDouble(Line::hours).thenComparing(l -> -l.xp()).thenComparing(Line::name));
        can.sort(Comparator.comparingInt((Line l) -> -l.xp()).thenComparing(Line::name));
        missing = out;
        craft = can;
    }

    private static Line line(Kept k) {
        double hours = 0, coins = 0;
        int here = 0;
        boolean paid = true;
        Talismans.Step hardest = null;
        for (String p : k.pieces()) {
            if (Materials.carried(p) > 0) {
                here++;
                continue;
            }
            Talismans.Step s = steps.getOrDefault(p, next.get(p));
            if (s == null) return null;
            hours += s.hours();
            coins += s.coins();
            paid &= s.coins() >= 1;
            if (hardest == null || s.hours() > hardest.hours()) hardest = s;
        }
        if (hardest == null) return new Line(k.id(), k.icon(), k.called(), k.xp(), "You have it", "Ready to donate", 0, k.pieces().getFirst());
        String price = !hardest.known() ? "Hard to say" : paid ? Ask.coins(coins) + " coins"
                : new Talismans.Step(k.id(), "", 0, 0, 0, hours, null, false, null, hardest.way()).price();
        String how = finder.brief(hardest);
        if (!k.set().isEmpty()) how = (here > 0 ? here + " of " + k.set().size() + " pieces here" : k.set().size() + " pieces") + ". " + how;
        return new Line(k.id(), k.icon(), k.called(), k.xp(), price, how, hours, hardest.id());
    }

    private static void craftable(Kept k, List<Line> to) {
        for (String p : k.pieces()) {
            if (Materials.carried(p) > 0) continue;
            for (Recipes.Recipe r : Recipes.of(p)) {
                // The Forge has no Supercraft.
                if (r.forge() || !Materials.ready(r, 1)) continue;
                Recipes.Entry e = Recipes.known(p);
                String what = k.set().isEmpty() ? "You have the parts" : "For the " + k.called();
                to.add(new Line(k.id(), p, e.plain(), k.xp(), e.needs().isEmpty() ? "" : "Needs " + e.needs(), what, 0, p));
                break;
            }
        }
    }

    // ── on the menu ──────────────────────────────────────────────────────────

    private static int x, y, w, h, scroll, bx, by, bw;
    private static float zoom = 1f;
    private static boolean room, crafting, pressed;
    private static double size = 100;

    /**
     * Where the player put it: how far along the free room of the screen, so that it stays in its corner in
     * another window, and its size before {@code zoom}. Null leaves it beside the menu.
     */
    private record Frame(float across, float down, int w, int h, float zoom) { }

    private static Frame frame;
    private static final int LEFT = 1, RIGHT = 2, ABOVE_IT = 4, BELOW = 8, MOVE = 16;
    /** How far from an edge a drag still takes it, how much of a corner does, and the strip that moves it. */
    private static final int OUT = 3, IN = 2, CORNER = 9, STRIP = 20, EDGE = 2;
    private static final int LEAST_W = 140, LEAST_H = HEAD + 2 * ROW + PAD + 12;
    private static final long TWICE_MS = 300;
    /** What is being dragged, from where, and the panel as it was then. */
    private static int mode, startX, startY, startW, startH;
    private static double grabX, grabY;
    private static boolean dragged;
    private static long titleAt;
    /** The menu it was last drawn on. */
    private static AbstractContainerScreen<?> on;
    private static final Anim edgeHot = new Anim();
    private static final Anim barHot = new Anim(), boxHot = new Anim(), easyTab = new Anim(), craftTab = new Anim();
    private static final Chrome.Tip tip = new Chrome.Tip();

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!enabled || mc.player == null || !SkyBlock.here() || !(mc.gui.screen() instanceof AbstractContainerScreen<?> s)) return;
            String t = title(s);
            if (t.contains(OWN)) visiting = false;
            else if (t.endsWith(OTHERS)) visiting = true;
            if (!museum(s)) return;
            if (warm == null) warm = CompletableFuture.runAsync(() -> { Talismans.warm(); kept(); });
            if (!warm.isDone()) return;
            load();
            if (mc.player.tickCount % 4 == 0) read(s);
            work(category(s));
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            on = null;
            mode = 0;
            if (!(screen instanceof AbstractContainerScreen<?> s) || !title(s).contains("Museum")) return;
            pressed = false;
            ScreenEvents.afterExtract(screen).register((x, g, mx, my, delta) -> {
                on = place(s) ? s : null;
                if (on != null) draw(s, g, mx, my);
            });
            ScreenEvents.remove(screen).register(x -> {
                if (mode != 0 && dragged) Config.save(CloverClient.registry());
                mode = 0;
                on = null;
            });
            ScreenMouseEvents.allowMouseClick(screen).register((x, click) -> {
                boolean left = click.button() == InputConstants.MOUSE_BUTTON_LEFT;
                pressed = place(s) && (overBox(click.x(), click.y()) || over(click.x(), click.y()) || left && grip(click.x(), click.y()) != 0);
                if (!pressed) return true;
                if (left && !grab(click.x(), click.y())) click(mc, click.x(), click.y());
                return false;
            });
            ScreenMouseEvents.allowMouseDrag(screen).register((x, click, dx, dy) -> {
                if (mode != 0) drag(s, click.x(), click.y());
                return !pressed;
            });
            // A release outside the menu would drop what is on the mouse.
            ScreenMouseEvents.allowMouseRelease(screen).register((x, click) -> {
                boolean ours = pressed;
                pressed = false;
                if (mode != 0 && dragged) Config.save(CloverClient.registry());
                mode = 0;
                return !ours;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((x, mx, my, sx, sy) -> {
                if (!place(s) || !over(mx, my)) return true;
                scroll = Math.clamp(scroll - (int) Math.round(sy * ROW * 2), 0, maxScroll());
                return false;
            });
        });
    }

    // ── moving and resizing ──────────────────────────────────────────────────

    public static void load(Properties p) {
        frame = null;
        String[] v = p.getProperty("museumFrame", "").split(",");
        if (v.length != 5) return;
        try {
            Frame f = new Frame(Float.parseFloat(v[0]), Float.parseFloat(v[1]), Integer.parseInt(v[2]), Integer.parseInt(v[3]), Float.parseFloat(v[4]));
            // Written so that a NaN from a file edited by hand is turned away too.
            if (f.across >= 0 && f.across <= 1 && f.down >= 0 && f.down <= 1 && f.w >= LEAST_W && f.w < 10_000 && f.h >= LEAST_H && f.h < 10_000 && f.zoom >= LEAST_ZOOM && f.zoom <= 1) frame = f;
        } catch (NumberFormatException keepDefault) { }
    }

    public static void save(Properties p) {
        if (frame != null) p.setProperty("museumFrame", frame.across + "," + frame.down + "," + frame.w + "," + frame.h + "," + frame.zoom);
    }

    /** Whether it lies over the menu there, so that the slot under it isn't pointed at. */
    public static boolean covers(Object screen, double mx, double my) { return on == screen && on != null && over(mx, my); }

    private static int width() { return Math.round(w * zoom); }

    private static int height() { return Math.round(h * zoom); }

    /** The edges a press there would drag, MOVE on the title, or 0. */
    private static int grip(double mx, double my) {
        int right = x + width(), bottom = y + height();
        if (mx < x - OUT || mx >= right + OUT || my < y - OUT || my >= bottom + OUT) return 0;
        boolean l = mx < x + CORNER, r = mx >= right - CORNER, t = my < y + CORNER, b = my >= bottom - CORNER;
        if ((l || r) && (t || b)) return (l ? LEFT : RIGHT) | (t ? ABOVE_IT : BELOW);
        int edges = (mx < x + IN ? LEFT : 0) | (mx >= right - IN ? RIGHT : 0) | (my < y + IN ? ABOVE_IT : 0) | (my >= bottom - IN ? BELOW : 0);
        return edges != 0 ? edges : my < y + STRIP * zoom ? MOVE : 0;
    }

    private static boolean grab(double mx, double my) {
        int what = grip(mx, my);
        if (what == 0) return false;
        long now = System.currentTimeMillis();
        if (what == MOVE && now - titleAt < TWICE_MS) {
            titleAt = 0;
            frame = null;
            Config.save(CloverClient.registry());
            return true;
        }
        titleAt = what == MOVE ? now : 0;
        mode = what;
        dragged = false;
        startX = x;
        startY = y;
        startW = width();
        startH = height();
        grabX = mx;
        grabY = my;
        return true;
    }

    private static int within(double v, int least, int most) { return (int) Math.round(Math.max(least, Math.min(most, v))); }

    private static void drag(AbstractContainerScreen<?> s, double mx, double my) {
        double dx = mx - grabX, dy = my - grabY;
        // A shaky click must not pin it where it stands.
        if (!dragged && Math.abs(dx) < 2 && Math.abs(dy) < 2) return;
        dragged = true;
        titleAt = 0;
        int l = startX, t = startY, r = l + startW, b = t + startH, leastW = Math.round(LEAST_W * zoom), leastH = Math.round(LEAST_H * zoom);
        if (mode == MOVE) {
            l = within(l + dx, EDGE, s.width - EDGE - startW);
            t = within(t + dy, EDGE, s.height - EDGE - startH);
            r = l + startW;
            b = t + startH;
        } else {
            // The far side stays where it is.
            if ((mode & LEFT) != 0) l = within(l + dx, EDGE, r - leastW);
            if ((mode & RIGHT) != 0) r = within(r + dx, l + leastW, s.width - EDGE);
            if ((mode & ABOVE_IT) != 0) t = within(t + dy, EDGE, b - leastH);
            if ((mode & BELOW) != 0) b = within(b + dy, t + leastH, s.height - EDGE);
        }
        float base = (float) (zoom / (size / 100));
        int nw = mode == MOVE ? w : Math.max(LEAST_W, Math.round((r - l) / zoom)), nh = mode == MOVE ? h : Math.max(LEAST_H, Math.round((b - t) / zoom));
        if ((mode & LEFT) != 0) l = r - Math.round(nw * zoom);
        if ((mode & ABOVE_IT) != 0) t = b - Math.round(nh * zoom);
        frame = new Frame(share(l, s.width - Math.round(nw * zoom)), share(t, s.height - Math.round(nh * zoom)), nw, nh, Math.clamp(base, LEAST_ZOOM, 1f));
    }

    /** How far along its free room it is, so that against an edge is against it in any window. */
    private static float share(int at, int free) { return free <= 2 * EDGE ? 0 : Math.clamp((at - EDGE) / (float) (free - 2 * EDGE), 0f, 1f); }

    private static void click(Minecraft mc, double mx, double my) {
        if (overBox(mx, my)) {
            show(!crafting);
            return;
        }
        int tab = tab(mx, my);
        if (tab >= 0) {
            show(tab == 1);
            return;
        }
        Line l = at(mx, my);
        if (l == null) return;
        if (!crafting) mc.schedule(() -> AskClover.open("how to get " + Recipes.known(l.open()).plain()));
        // Hypixel's own menu for the recipe, with Supercraft in it.
        else if (mc.getConnection() != null) mc.getConnection().sendCommand("viewrecipe " + l.open());
    }

    private static void show(boolean craft) {
        if (crafting != craft) scroll = 0;
        crafting = craft;
    }

    private static List<Line> shown() { return crafting ? craft : missing; }

    private static int bottom() { return h - PAD - (unseen > 0 ? 12 : 0); }

    private static int maxScroll() { return Math.max(0, shown().size() * ROW - (bottom() - HEAD)); }

    private static boolean place(AbstractContainerScreen<?> s) {
        if (!museum(s) || warm == null || !warm.isDone() || finder == null) return false;
        int right = s.leftPos + s.imageWidth, space = s.width - right - 12;
        float big = (float) size / 100;
        room = frame != null || space >= LEAST;
        if (frame != null) {
            zoom = frame.zoom * big;
            w = Math.min(frame.w, (int) ((s.width - 2 * EDGE) / zoom));
            h = Math.min(frame.h, (int) ((s.height - 2 * EDGE) / zoom));
            x = EDGE + Math.round(frame.across * Math.max(0, s.width - 2 * EDGE - width()));
            y = EDGE + Math.round(frame.down * Math.max(0, s.height - 2 * EDGE - height()));
            scroll = Math.clamp(scroll, 0, maxScroll());
        } else if (room) {
            zoom = Math.clamp(space / (float) WIDE, LEAST_ZOOM, 1f) * big;
            w = Math.min(WIDE, (int) (space / zoom));
            x = right + 6;
            h = Math.min((int) ((s.height - TOP - TOP) / zoom), HEAD + 10 * ROW + PAD);
            y = Math.clamp(s.topPos, TOP, Math.max(TOP, s.height - TOP - Math.round(h * zoom)));
            scroll = Math.clamp(scroll, 0, maxScroll());
        }
        bw = CloverFont.get().width(label()) + 16;
        bx = s.leftPos + (s.imageWidth - bw) / 2;
        by = s.topPos - BOX_H - 4;
        return room;
    }

    private static String label() { return crafting ? "Show what's missing" : craft.isEmpty() ? "Nothing to craft yet" : craft.size() == 1 ? "1 item you can craft" : craft.size() + " items you can craft"; }

    private static boolean overBox(double mx, double my) { return box && by >= 2 && !over(mx, my) && Chrome.contains(bx, by, bw, BOX_H, mx, my); }

    private static boolean over(double mx, double my) { return Chrome.contains(x, y, width(), height(), mx, my); }

    private static int tab(double mx, double my) {
        double lx = (mx - x) / zoom, ly = (my - y) / zoom;
        if (ly < 21 || ly >= 35 || lx < PAD || lx >= w - PAD) return -1;
        return lx < w / 2.0 ? 0 : 1;
    }

    private static Line at(double mx, double my) {
        double ly = (my - y) / zoom;
        if (!over(mx, my) || ly < HEAD || ly >= bottom()) return null;
        int i = (int) (ly - HEAD + scroll) / ROW;
        return i < shown().size() ? shown().get(i) : null;
    }

    private static void draw(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my) {
        Font font = CloverFont.get();
        int grip = mode != 0 ? mode : grip(mx, my);
        Line hot = grip != 0 ? null : at(mx, my);
        List<Line> list = shown();
        g.nextStratum();
        if (box && by >= 2) {
            boxHot.to(overBox(mx, my) ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, boxHot, bx, by, bw, BOX_H, label(), !craft.isEmpty() || crafting);
        }
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(zoom, zoom);
        Chrome.panel(g, 0, 0, w, h, Theme.RADIUS, Draw.alpha(Theme.surface(), .94f));
        String title = "Museum Helper", count = given + " of " + all + " donated";
        Draw.textBold(g, font, title, PAD + 1, 9, Theme.text());
        if (Draw.boldWidth(font, title) + font.width(count) + PAD * 3 < w) Draw.textRight(g, font, count, w - PAD - 1, 9, Theme.dim());
        int half = (w - 2 * PAD - 4) / 2, tab = grip != 0 ? -1 : tab(mx, my);
        easyTab.to(tab == 0 ? 1 : 0, Theme.EASE_FAST);
        craftTab.to(tab == 1 ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, easyTab, PAD, 21, half, 14, "Easiest", !crafting);
        Chrome.button(g, font, craftTab, PAD + half + 4, 21, half, 14, "Can craft", crafting);
        int max = maxScroll(), bottom = bottom(), wide = w - 2 * PAD - (max > 0 ? 5 : 0);
        if (list.isEmpty()) {
            String say = crafting ? "You don't have all the parts for anything that's missing. Open your sacks once so Clover knows what's in them."
                    : busy ? "Working out what's easiest…" : unseen > 0 ? "Open every page of each category once, and what's missing shows up here." : "You've donated everything here!";
            int ty = HEAD + 6;
            for (var line : font.split(Component.literal(say), w - 2 * PAD - 6)) {
                g.text(font, line, PAD + 3, ty, Theme.muted());
                ty += 11;
            }
        }
        g.enableScissor(0, HEAD, w, bottom);
        for (int i = 0; i < list.size(); i++) {
            int ry = HEAD - scroll + i * ROW;
            if (ry + ROW <= HEAD || ry >= bottom) continue;
            Line l = list.get(i);
            Draw.roundedRect(g, PAD, ry, wide, ROW - 2, Theme.RADIUS_SM, l == hot ? Theme.cardHot() : Theme.card());
            g.item(Recipes.stack(l.icon()), PAD + 2, ry + 2);
            String xp = "+" + l.xp() + " XP";
            int xw = font.width(xp);
            Draw.text(g, font, Draw.fit(font, l.name(), wide - 32 - xw), PAD + 22, ry + 2, TalismanScreen.colour(l.icon()));
            Draw.textRight(g, font, xp, PAD + wide - 5, ry + 2, Theme.accent());
            Draw.text(g, font, Draw.fit(font, sub(l), wide - 28), PAD + 22, ry + 11, l.hours() == 0 && !crafting ? Theme.pos() : Theme.dim());
        }
        g.disableScissor();
        if (unseen > 0 && !list.isEmpty()) Draw.text(g, font, Draw.fit(font, unseen + " not checked yet. Open the other pages.", w - 2 * PAD), PAD + 1, h - PAD - 9, Theme.dim());
        if (max > 0) Draw.scrollbar(g, w - PAD - 2, HEAD, bottom - HEAD, max, scroll, barHot.to(hot != null ? 1 : 0, Theme.EASE_FAST));
        grips(g, grip);
        g.pose().popMatrix();
        if (mode == 0 && grip == MOVE) tip.offer("move", "Drag to move it. Double-click to put it back.");
        else if (hot != null) tip.offer(hot.open() + crafting, crafting ? join(hot) + ". Click to open its recipe and Supercraft it." : join(hot) + ". Click for how to get it.");
        tip.draw(g, font, mx, my, s.width, s.height);
    }

    /** The edge about to move, a ring while all of it does, and three drops in the corner that say it can. */
    private static void grips(GuiGraphicsExtractor g, int grip) {
        boolean edges = grip != 0 && grip != MOVE;
        float lit = edgeHot.to(edges || mode != 0 ? 1 : 0, Theme.EASE_FAST);
        int accent = Theme.accent(), bar = Draw.alpha(accent, .85f * lit), r = Theme.RADIUS;
        if (mode == MOVE) Draw.roundedRing(g, -1, -1, w + 2, h + 2, r + 1, Draw.alpha(accent, .75f * lit));
        else if (edges) {
            if ((grip & LEFT) != 0) Draw.roundedRect(g, -3, r, 2, h - 2 * r, 1, bar);
            if ((grip & RIGHT) != 0) Draw.roundedRect(g, w + 1, r, 2, h - 2 * r, 1, bar);
            if ((grip & ABOVE_IT) != 0) Draw.roundedRect(g, r, -3, w - 2 * r, 2, 1, bar);
            if ((grip & BELOW) != 0) Draw.roundedRect(g, r, h + 1, w - 2 * r, 2, 1, bar);
        }
        int drop = Draw.lerp(Theme.dim(), accent, lit);
        Draw.roundedRect(g, w - 5, h - 5, 2, 2, 1, drop);
        Draw.roundedRect(g, w - 9, h - 5, 2, 2, 1, Draw.alpha(drop, .6f));
        Draw.roundedRect(g, w - 5, h - 9, 2, 2, 1, Draw.alpha(drop, .6f));
        if (grip == MOVE) g.requestCursor(CursorTypes.RESIZE_ALL);
        else if (edges) g.requestCursor((grip & (LEFT | RIGHT)) == 0 ? CursorTypes.RESIZE_NS : (grip & (ABOVE_IT | BELOW)) == 0 ? CursorTypes.RESIZE_EW : CursorTypes.RESIZE_ALL);
    }

    private static String join(Line l) { return l.price().isEmpty() ? l.brief() : l.price() + ". " + l.brief(); }

    private static String sub(Line l) {
        String b = l.brief();
        return l.price().isEmpty() ? b : l.price() + ", " + Character.toLowerCase(b.charAt(0)) + b.substring(1);
    }
}
