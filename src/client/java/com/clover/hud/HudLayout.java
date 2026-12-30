package com.clover.hud;

import com.clover.ui.Draw;
import com.clover.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

/**
 * Where each HUD readout sits, and how to draw a sample of it.
 *
 * Replaces the four-corner Anchor choice every readout used to carry. Corners were fine
 * with one element and wrong with three: two things anchored to the same corner had to
 * know about each other to avoid overlapping, which is exactly the coupling a layout
 * system exists to remove.
 *
 * Positions are stored as a FRACTION of the screen, not pixels. A HUD placed at the
 * right-hand edge on a 1080p window should still be at the right-hand edge in a small
 * window or at a different GUI scale, and pixels do not survive either.
 *
 * Every element also registers how to draw a sample of itself. The placement screen uses
 * that rather than inventing its own preview, so what you drag is drawn by the same code
 * that draws it in game - a separate "preview" would drift from the real thing, and you
 * would be positioning something that no longer matches.
 */
public final class HudLayout {

    private HudLayout() {
    }

    /** Draws the element at a position and returns {width, height} actually used. */
    public interface Renderer {
        int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample);
    }

    private record Element(String id, String label, float defX, float defY, Renderer renderer) {
    }

    private static final Map<String, Element> ELEMENTS = new LinkedHashMap<>();
    private static final Map<String, float[]> POS = new LinkedHashMap<>();
    /** Size per element, 1 being drawn as designed; the wheel over one in the placement screen. */
    private static final Map<String, Float> SCALE = new LinkedHashMap<>();
    /** Where each element was last drawn, {x, y, w, h}, for anything that wants to be clicked. */
    private static final Map<String, int[]> BOUNDS = new LinkedHashMap<>();
    private static final Map<String, Screen> BOUNDS_SCREEN = new LinkedHashMap<>();
    /** When each element last drew for real, so Edit HUD can show only what is up right now. */
    private static final Map<String, Long> LIVE = new java.util.HashMap<>();
    /**
     * Each readout's size as its last real draw returned it. A readout used to be built twice
     * a frame: once with no graphics only to learn its size for placement, then again to draw.
     * Its size changes only when its text does, so last frame's size places it; a change shows
     * up one frame later, which is too short to see. A readout with no size yet, or one that
     * was empty, is still measured first, so nothing appears in the wrong place.
     */
    private static final Map<String, int[]> SIZES = new java.util.HashMap<>();

    /** Whether the element drew live (not as a sample) within the last {@code ms}. */
    public static boolean liveWithin(String id, long ms) {
        Long t = LIVE.get(id);
        return t != null && System.currentTimeMillis() - t < ms;
    }

    /** Whether the tab list is up. Asked the way the game does, so both change on the same frame. */
    static boolean tabList() {
        var mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.player == null || mc.level == null || !mc.options.keyPlayerList.isDown()) return false;
        return !mc.isLocalServer() || mc.player.connection.getListedOnlinePlayers().size() > 1
                || mc.level.getScoreboard().getDisplayObjective(net.minecraft.world.scores.DisplaySlot.LIST) != null;
    }

    /**
     * Every HUD box drawn for real on the current screen within the last {@code ms}, as
     * {x, y, w, h} copies: for the screen pets, which like to pick fights with them.
     */
    public static List<int[]> liveBoxes(long ms) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        long now = System.currentTimeMillis();
        List<int[]> out = new ArrayList<>();
        for (Map.Entry<String, int[]> e : BOUNDS.entrySet()) {
            if (BOUNDS_SCREEN.get(e.getKey()) != mc.gui.screen()) continue;
            Long t = LIVE.get(e.getKey());
            int[] b = e.getValue();
            if (t == null || now - t > ms || b[2] <= 0 || b[3] <= 0) continue;
            out.add(b.clone());
        }
        return out;
    }
    public static int[] bounds(String id) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        // Opening chat must not reuse hit boxes drawn in the world or another menu.
        // The next HUD frame records its actual screen before any control is clickable.
        if (BOUNDS_SCREEN.get(id) != mc.gui.screen()) return null;
        return BOUNDS.get(id);
    }

    /** Ordinary chat and inventories expose a cursor for the HUD's small controls. */
    public static boolean interactiveScreen(Screen screen) {
        return screen instanceof AbstractContainerScreen<?> || screen instanceof ChatScreen;
    }
    public static final float MIN_SCALE = 0.5f, MAX_SCALE = 2f;

    public static float scale(String id) {
        return SCALE.getOrDefault(id, 1f);
    }

    /** A GIF can be anything from an icon to most of the screen; a readout has to stay readable. */
    public static float minScale(String id) { return Gifs.is(id) ? .1f : MIN_SCALE; }
    public static float maxScale(String id) { return Gifs.is(id) ? 6f : MAX_SCALE; }

    public static void setScale(String id, float s) {
        float steps = Gifs.is(id) ? 100f : 10f;
        s = Math.round(Math.max(minScale(id), Math.min(maxScale(id), s)) * steps) / steps;
        if (Math.abs(s - 1f) < 0.005f) SCALE.remove(id);
        else SCALE.put(id, s);
    }

    /**
     * Draw an element where it lives, at its size.
     *
     * The one place every readout goes through, so scale and side are decided once:
     * measured first (a null target draws nothing), placed by its scaled size, then
     * drawn under a transform so the element itself never knows it is not 1:1. Before
     * the draw, {@link Readout#mirror} is set for whichever half of the screen the
     * element sits in, so its accent tick lands on the outside edge.
     */
    public static void draw(String id, GuiGraphicsExtractor g, Font font, boolean sample) {
        // Hidden from Edit HUD: never drawn in game, still placeable in the editor. And the tab
        // list has the screen to itself. Open screens need nothing here: they are drawn after
        // the HUD, so it is always behind them.
        if (!sample && (HIDDEN.contains(id) || tabList())) { BOUNDS.remove(id); BOUNDS_SCREEN.remove(id); return; }
        Element e = ELEMENTS.get(id);
        if (e == null) return;
        var mc = net.minecraft.client.Minecraft.getInstance();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        float s = scale(id);
        int[] size = sample ? null : SIZES.get(id);
        if (size == null || size[0] <= 0 || size[1] <= 0) size = e.renderer().draw(null, font, 0, 0, sample);
        int w = Math.round(size[0] * s), h = Math.round(size[1] * s);
        int x = x(id, w, sw), y = y(id, h, sh);
        if (!sample && mc.gui.screen() instanceof AbstractContainerScreen<?> container
                && x < container.leftPos + container.imageWidth && x + w > container.leftPos
                && y < container.topPos + container.imageHeight && y + h > container.topPos) {
            BOUNDS.remove(id);
            BOUNDS_SCREEN.remove(id);
            return;
        }
        Readout.mirror = x + w / 2 > sw / 2;
        int[] bounds = BOUNDS.get(id);
        if (bounds == null) BOUNDS.put(id, new int[]{x, y, w, h});
        else { bounds[0] = x; bounds[1] = y; bounds[2] = w; bounds[3] = h; }
        BOUNDS_SCREEN.put(id, mc.gui.screen());
        if (!sample) LIVE.put(id, System.currentTimeMillis());
        // The element's own style from Edit HUD: a backing behind it, its opacity and whether
        // its text has a shadow. Opacity and shadow go through Draw's own switches, which every
        // readout's text and boxes already pass through.
        Style st = style(id);
        // The boxes for every readout at once, from Edit HUD's Boxes menu: a dark box behind
        // each one at its own opacity, and an outline around it. They sit outside the
        // element's own opacity, so a faded readout keeps a box you can still see.
        if (boxBackground && st.background() == 0)
            Draw.roundedRect(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(0xFF000000, boxOpacity));
        if (boxOutline) Draw.roundedRing(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .75f));
        float oldOpacity = Draw.opacity(Draw.opacity() * st.opacity());
        boolean oldFlat = Draw.flat(st.shadow() ? Draw.flat() : true);
        int[] drawn;
        com.clover.ui.TextAreas.push(id.equals("hud.scoreboard") ? com.clover.ui.TextAreas.Area.SCOREBOARD : com.clover.ui.TextAreas.Area.HUD, id);
        try {
            if (st.background() == 1) Draw.roundedRect(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(0xFF000000, .55f));
            else if (st.background() == 2) {
                Draw.roundedRect(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(Theme.bg(), .78f));
                Draw.gradient(g, x - 3, y - 3, w + 6, Math.min(h + 6, 16), Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .10f), Draw.alpha(Theme.accent(), 0f), true);
                Draw.roundedRing(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .45f));
            }
            if (Math.abs(s - 1f) < 0.005f) {
                // As designed: drawn straight at its place, the way every readout always was.
                drawn = e.renderer().draw(g, font, x, y, sample);
            } else {
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate((float) x, (float) y);
                pose.scale(s, s);
                drawn = e.renderer().draw(g, font, 0, 0, sample);
                pose.popMatrix();
            }
        } finally {
            com.clover.ui.TextAreas.pop();
            Draw.opacity(oldOpacity);
            Draw.flat(oldFlat);
        }
        // The theme's effect from the top of the menus (goo drips, snow, vines, the sunset...)
        // along the top edge of every readout, drawn over it.
        if (boxMotif) com.clover.ui.Chrome.motif(g, x - 3, y - 3, w + 6, Theme.RADIUS_SM);
        if (!sample && drawn != null) SIZES.put(id, drawn);
        Readout.mirror = false;
    }

    /** Scaled size of an element, for hit-testing in the placement screen. */
    public static int[] size(String id, Font font) {
        Element e = ELEMENTS.get(id);
        if (e == null) return new int[]{8, 8};
        float s = scale(id);
        com.clover.ui.TextAreas.push(id.equals("hud.scoreboard") ? com.clover.ui.TextAreas.Area.SCOREBOARD : com.clover.ui.TextAreas.Area.HUD, id);
        int[] size;
        try {
            size = e.renderer().draw(null, font, 0, 0, true);
        } finally {
            com.clover.ui.TextAreas.pop();
        }
        return new int[]{Math.max(8, Math.round(size[0] * s)), Math.max(8, Math.round(size[1] * s))};
    }

    /**
     * @param defX 0 is the left edge, 1 the right; the element's own width is kept on
     *             screen when it is resolved, so 1 means "flush right" rather than
     *             "starting off the edge".
     */
    public static void register(String id, String label, float defX, float defY, Renderer r) {
        ELEMENTS.put(id, new Element(id, label, defX, defY, r));
    }

    /** For an element that can come and go: forgets it and everything set for it. */
    public static void unregister(String id) {
        ELEMENTS.remove(id);
        reset(id);
        BOUNDS.remove(id);
        BOUNDS_SCREEN.remove(id);
        LIVE.remove(id);
        SIZES.remove(id);
    }

    /** GIFs first, as they are drawn under the readouts: a big one must not take a readout's clicks. */
    public static List<String> ids() {
        List<String> ids = new ArrayList<>(ELEMENTS.keySet());
        ids.sort(java.util.Comparator.comparing(id -> !Gifs.is(id)));
        return ids;
    }

    public static String label(String id) {
        Element e = ELEMENTS.get(id);
        return e == null ? id : e.label();
    }

    public static Renderer renderer(String id) {
        Element e = ELEMENTS.get(id);
        return e == null ? null : e.renderer();
    }

    // ── position ──────────────────────────────────────────────────────────────

    private static float[] fractions(String id) {
        float[] f = POS.get(id);
        if (f != null) return f;
        Element e = ELEMENTS.get(id);
        return e == null ? new float[]{0, 0} : new float[]{e.defX(), e.defY()};
    }

    /**
     * Top-left corner in pixels, clamped so the element cannot be dragged off screen.
     *
     * The clamp is applied on resolve rather than on drag: a window resize can strand an
     * element outside the viewport without anyone touching it, and a readout you cannot
     * see is indistinguishable from a broken one.
     */
    public static int x(String id, int w, int sw) {
        float[] a = ANCHOR.get(id);
        int px = a != null ? Math.round(ANCHOR_POINTS[(int) a[0]][0] * Math.max(0, sw - w) + a[1])
                : Math.round(fractions(id)[0] * Math.max(0, sw - w));
        return Math.max(0, Math.min(Math.max(0, sw - w), px));
    }

    public static int y(String id, int h, int sh) {
        float[] a = ANCHOR.get(id);
        int py = a != null ? Math.round(ANCHOR_POINTS[(int) a[0]][1] * Math.max(0, sh - h) + a[2])
                : Math.round(fractions(id)[1] * Math.max(0, sh - h));
        return Math.max(0, Math.min(Math.max(0, sh - h), py));
    }

    public static void setPixels(String id, int px, int py, int w, int h, int sw, int sh) {
        float fx = sw - w <= 0 ? 0 : px / (float) (sw - w);
        float fy = sh - h <= 0 ? 0 : py / (float) (sh - h);
        POS.put(id, new float[]{clamp01(fx), clamp01(fy)});
        // Pinned to a corner or edge: keep the distance from that point, in GUI pixels.
        float[] a = ANCHOR.get(id);
        if (a != null) {
            a[1] = px - ANCHOR_POINTS[(int) a[0]][0] * Math.max(0, sw - w);
            a[2] = py - ANCHOR_POINTS[(int) a[0]][1] * Math.max(0, sh - h);
        }
    }

    public static void reset(String id) {
        POS.remove(id);
        SCALE.remove(id);
        ANCHOR.remove(id);
        STYLE.remove(id);
        COLUMNS.remove(id);
        HIDDEN.remove(id);
    }

    // ── anchors ───────────────────────────────────────────────────────────────

    /**
     * What an element is pinned to. Auto is the old behaviour, a fraction of the screen, which
     * drifts when the window changes shape; the rest keep a fixed distance in GUI pixels from a
     * corner, an edge's middle or the centre, so a readout tucked into a corner stays tucked.
     */
    public static final List<String> ANCHORS = List.of("Auto", "Top left", "Top", "Top right", "Left", "Centre",
            "Right", "Bottom left", "Bottom", "Bottom right");
    private static final float[][] ANCHOR_POINTS = {{0, 0}, {0, 0}, {.5f, 0}, {1, 0}, {0, .5f}, {.5f, .5f},
            {1, .5f}, {0, 1}, {.5f, 1}, {1, 1}};
    /** {anchor index, offset x, offset y} for pinned elements. */
    private static final Map<String, float[]> ANCHOR = new LinkedHashMap<>();

    public static int anchor(String id) {
        float[] a = ANCHOR.get(id);
        return a == null ? 0 : (int) a[0];
    }

    /** Pin to an anchor without moving: the offset is worked out from where it is now. */
    public static void setAnchor(String id, int index, int w, int h, int sw, int sh) {
        int px = x(id, w, sw), py = y(id, h, sh);
        if (index <= 0) ANCHOR.remove(id);
        else ANCHOR.put(id, new float[]{index, 0, 0});
        setPixels(id, px, py, w, h, sw, sh);
    }

    /** The anchor nearest to where an element sits, for "pin to nearest". */
    public static int nearestAnchor(int x, int y, int w, int h, int sw, int sh) {
        int col = x + w / 2 < sw / 3 ? 0 : x + w / 2 > sw * 2 / 3 ? 2 : 1;
        int row = y + h / 2 < sh / 3 ? 0 : y + h / 2 > sh * 2 / 3 ? 2 : 1;
        return 1 + row * 3 + col;
    }

    // ── boxes for every readout ───────────────────────────────────────────────

    /** An outline around every HUD readout. */
    public static boolean boxOutline;
    /** The theme's effect from the top of the menus, along the top of every HUD readout. */
    public static boolean boxMotif;
    /** A dark box behind every HUD readout that has no backing of its own. */
    public static boolean boxBackground;
    /** How dark that box is, 0.05 to 1. */
    public static float boxOpacity = .5f;

    public static void boxOpacity(float v) {
        boxOpacity = Math.round(Math.max(.05f, Math.min(1f, v)) * 20) / 20f;
    }

    // ── hidden and style ──────────────────────────────────────────────────────

    private static final java.util.Set<String> HIDDEN = new java.util.LinkedHashSet<>();

    public static boolean hidden(String id) { return HIDDEN.contains(id); }

    public static void hidden(String id, boolean hide) {
        if (hide) HIDDEN.add(id);
        else HIDDEN.remove(id);
    }

    /** background: 0 as designed, 1 dark, 2 a themed card. opacity 0.2 to 1. */
    public record Style(int background, float opacity, boolean shadow) { }

    public static final Style PLAIN = new Style(0, 1f, true);
    public static final List<String> BACKGROUNDS = List.of("None", "Dark", "Themed");
    private static final Map<String, Style> STYLE = new LinkedHashMap<>();

    public static Style style(String id) { return STYLE.getOrDefault(id, PLAIN); }

    public static void style(String id, Style s) {
        s = new Style(Math.max(0, Math.min(2, s.background())), Math.round(Math.max(.2f, Math.min(1f, s.opacity())) * 20) / 20f, s.shadow());
        if (s.equals(PLAIN)) STYLE.remove(id);
        else STYLE.put(id, s);
    }

    // ── columns ───────────────────────────────────────────────────────────────

    /** The most columns each readout that can be laid out sideways has a use for right now. */
    private static final Map<String, java.util.function.IntSupplier> WIDEST = new java.util.HashMap<>();
    private static final Map<String, Integer> COLUMNS = new LinkedHashMap<>();
    private static final int MOST_COLUMNS = 99;

    /** Lets Edit HUD lay an element out sideways; it reads {@link #columns} when it draws. */
    public static void sideways(String id, java.util.function.IntSupplier widest) { WIDEST.put(id, widest); }

    public static boolean sideways(String id) { return WIDEST.containsKey(id); }

    public static int widest(String id) {
        var widest = WIDEST.get(id);
        return widest == null ? 1 : Math.max(1, widest.getAsInt());
    }

    /** How many columns were asked for, 1 being one list down. There may be fewer to show. */
    public static int columns(String id) { return COLUMNS.getOrDefault(id, 1); }

    public static void columns(String id, int n) {
        if (n <= 1) COLUMNS.remove(id);
        else COLUMNS.put(id, Math.min(n, MOST_COLUMNS));
    }

    // ── categories, for the editor's list ─────────────────────────────────────

    /** Which part of the menu an element belongs to, by its id. */
    public static String category(String id) {
        String head = id.contains(".") ? id.substring(0, id.indexOf('.')) : id;
        return switch (head) {
            case "hud" -> "General";
            case "gif" -> "GIFs";
            default -> "Other";
        };
    }

    // ── snapshots: undo, presets, sharing ─────────────────────────────────────

    /** Everything about the layout at one moment, deep-copied so later changes don't touch it. */
    public record Snapshot(Map<String, float[]> pos, Map<String, Float> scale, Map<String, float[]> anchor,
                           java.util.Set<String> hidden, Map<String, Style> style, Map<String, Integer> columns) { }

    public static Snapshot capture() {
        Map<String, float[]> pos = new LinkedHashMap<>(), anchor = new LinkedHashMap<>();
        POS.forEach((k, v) -> pos.put(k, v.clone()));
        ANCHOR.forEach((k, v) -> anchor.put(k, v.clone()));
        return new Snapshot(pos, new LinkedHashMap<>(SCALE), anchor, new java.util.LinkedHashSet<>(HIDDEN), new LinkedHashMap<>(STYLE),
                new LinkedHashMap<>(COLUMNS));
    }

    public static void apply(Snapshot s) {
        POS.clear(); ANCHOR.clear(); SCALE.clear(); HIDDEN.clear(); STYLE.clear(); COLUMNS.clear();
        s.pos().forEach((k, v) -> POS.put(k, v.clone()));
        s.anchor().forEach((k, v) -> ANCHOR.put(k, v.clone()));
        SCALE.putAll(s.scale());
        HIDDEN.addAll(s.hidden());
        STYLE.putAll(s.style());
        COLUMNS.putAll(s.columns());
    }

    private static final String HEADER = "CLOVERHUD1", SHARE_PREFIX = "cloverhud:";

    /** The layout as text: one line per element that differs from its default. */
    public static String encode(Snapshot s) {
        StringBuilder b = new StringBuilder(HEADER);
        java.util.Set<String> ids = new java.util.LinkedHashSet<>();
        ids.addAll(s.pos().keySet()); ids.addAll(s.scale().keySet()); ids.addAll(s.anchor().keySet());
        ids.addAll(s.hidden()); ids.addAll(s.style().keySet()); ids.addAll(s.columns().keySet());
        for (String id : ids) {
            float[] p = s.pos().get(id), a = s.anchor().get(id);
            Style st = s.style().getOrDefault(id, PLAIN);
            b.append('\n').append(id)
                    .append('\t').append(p == null ? "" : p[0]).append('\t').append(p == null ? "" : p[1])
                    .append('\t').append(s.scale().getOrDefault(id, 1f))
                    .append('\t').append(a == null ? 0 : (int) a[0]).append('\t').append(a == null ? 0 : a[1]).append('\t').append(a == null ? 0 : a[2])
                    .append('\t').append(s.hidden().contains(id))
                    .append('\t').append(st.background()).append('\t').append(st.opacity()).append('\t').append(st.shadow());
            // Last and only when set, so a layout without it still reads the same in older versions.
            if (s.columns().containsKey(id)) b.append('\t').append(s.columns().get(id));
        }
        return b.toString();
    }

    /** Read a layout written by {@link #encode}; null if it is not one. */
    public static Snapshot decode(String text) {
        if (text == null || !text.startsWith(HEADER)) return null;
        Map<String, float[]> pos = new LinkedHashMap<>(), anchor = new LinkedHashMap<>();
        Map<String, Float> scale = new LinkedHashMap<>();
        java.util.Set<String> hidden = new java.util.LinkedHashSet<>();
        Map<String, Style> style = new LinkedHashMap<>();
        Map<String, Integer> columns = new LinkedHashMap<>();
        try {
            for (String line : text.split("\n")) {
                String[] f = line.split("\t", -1);
                if (f.length < 11 || f[0].isBlank()) continue;
                String id = f[0];
                if (!f[1].isEmpty() && !f[2].isEmpty()) pos.put(id, new float[]{clamp01(Float.parseFloat(f[1])), clamp01(Float.parseFloat(f[2]))});
                float sc = Math.max(minScale(id), Math.min(maxScale(id), Float.parseFloat(f[3])));
                if (Math.abs(sc - 1f) > .005f) scale.put(id, sc);
                int ai = Integer.parseInt(f[4]);
                if (ai > 0 && ai < ANCHOR_POINTS.length) anchor.put(id, new float[]{ai, Float.parseFloat(f[5]), Float.parseFloat(f[6])});
                if (Boolean.parseBoolean(f[7])) hidden.add(id);
                Style st = new Style(Integer.parseInt(f[8]), Float.parseFloat(f[9]), Boolean.parseBoolean(f[10]));
                if (!st.equals(PLAIN)) style.put(id, st);
                int across = f.length > 11 ? Integer.parseInt(f[11].trim()) : 1;
                if (across > 1) columns.put(id, Math.min(across, MOST_COLUMNS));
            }
        } catch (RuntimeException bad) {
            return null;
        }
        return new Snapshot(pos, scale, anchor, hidden, style, columns);
    }

    /** For the clipboard: the layout in one line that survives being pasted into chat. */
    public static String share(Snapshot s) {
        return SHARE_PREFIX + java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(encode(s).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static Snapshot unshare(String text) {
        if (text == null) return null;
        text = text.trim();
        if (text.startsWith(HEADER)) return decode(text);
        if (!text.startsWith(SHARE_PREFIX)) return null;
        try {
            return decode(new String(java.util.Base64.getUrlDecoder().decode(text.substring(SHARE_PREFIX.length())),
                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (IllegalArgumentException bad) {
            return null;
        }
    }

    // ── presets ───────────────────────────────────────────────────────────────

    /** Saved layouts by name, in the order they were made. */
    private static final Map<String, String> PRESETS = new LinkedHashMap<>();
    private static String preset = "";

    public static List<String> presets() { return new ArrayList<>(PRESETS.keySet()); }
    public static String preset() { return preset; }

    /** A preset name, tidied: letters, digits, spaces and a few marks, 24 at most. */
    public static String presetName(String raw) {
        String n = raw == null ? "" : raw.replaceAll("[^A-Za-z0-9 _+\\-]", "").trim();
        return n.length() > 24 ? n.substring(0, 24).trim() : n;
    }

    public static void savePreset(String name) {
        name = presetName(name);
        if (name.isEmpty()) return;
        PRESETS.put(name, encode(capture()));
        preset = name;
    }

    public static boolean loadPreset(String name) {
        Snapshot s = decode(PRESETS.get(name));
        if (s == null) return false;
        apply(s);
        preset = name;
        return true;
    }

    public static void deletePreset(String name) {
        PRESETS.remove(name);
        if (name.equals(preset)) preset = "";
    }

    // ── persistence, driven by Config ─────────────────────────────────────────

    public static float[] saved(String id) {
        return POS.get(id);
    }

    public static void restore(String id, float fx, float fy) {
        POS.put(id, new float[]{clamp01(fx), clamp01(fy)});
    }

    public static Map<String, Float> scales() {
        return Map.copyOf(SCALE);
    }

    /** Anchors, hidden elements, styles and presets. Positions and scales stay in Config. */
    public static void saveExtras(java.util.Properties p) {
        ANCHOR.forEach((id, a) -> p.setProperty("hud." + id + ".anchor", (int) a[0] + "," + a[1] + "," + a[2]));
        HIDDEN.forEach(id -> p.setProperty("hud." + id + ".hidden", "true"));
        STYLE.forEach((id, s) -> p.setProperty("hud." + id + ".style", s.background() + "," + s.opacity() + "," + s.shadow()));
        COLUMNS.forEach((id, n) -> p.setProperty("hud." + id + ".columns", n.toString()));
        int i = 0;
        for (Map.Entry<String, String> e : PRESETS.entrySet()) {
            p.setProperty("hudPreset." + i + ".name", e.getKey());
            p.setProperty("hudPreset." + i + ".data", share(decode(e.getValue())));
            i++;
        }
        p.setProperty("hudPresetCurrent", preset);
        p.setProperty("hudBoxOutline", Boolean.toString(boxOutline));
        p.setProperty("hudBoxBackground", Boolean.toString(boxBackground));
        p.setProperty("hudBoxMotif", Boolean.toString(boxMotif));
        p.setProperty("hudBoxOpacity", Float.toString(boxOpacity));
    }

    public static void loadExtras(java.util.Properties p) {
        for (String id : ids()) {
            try {
                String a = p.getProperty("hud." + id + ".anchor");
                if (a != null) {
                    String[] f = a.split(",");
                    int ai = Integer.parseInt(f[0].trim());
                    if (ai > 0 && ai < ANCHOR_POINTS.length) ANCHOR.put(id, new float[]{ai, Float.parseFloat(f[1]), Float.parseFloat(f[2])});
                }
                if ("true".equals(p.getProperty("hud." + id + ".hidden"))) HIDDEN.add(id);
                String across = p.getProperty("hud." + id + ".columns");
                if (across != null) columns(id, Integer.parseInt(across.trim()));
                String s = p.getProperty("hud." + id + ".style");
                if (s != null) {
                    String[] f = s.split(",");
                    style(id, new Style(Integer.parseInt(f[0].trim()), Float.parseFloat(f[1]), Boolean.parseBoolean(f[2].trim())));
                }
            } catch (RuntimeException ignored) {
                // Hand-edited or from an older build: the default stands.
            }
        }
        for (int i = 0; ; i++) {
            String name = p.getProperty("hudPreset." + i + ".name");
            if (name == null) break;
            Snapshot s = unshare(p.getProperty("hudPreset." + i + ".data"));
            if (s != null && !presetName(name).isEmpty()) PRESETS.put(presetName(name), encode(s));
        }
        boxOutline = "true".equals(p.getProperty("hudBoxOutline"));
        boxBackground = "true".equals(p.getProperty("hudBoxBackground"));
        boxMotif = "true".equals(p.getProperty("hudBoxMotif"));
        try {
            boxOpacity(Float.parseFloat(p.getProperty("hudBoxOpacity", "0.5")));
        } catch (NumberFormatException ignored) {
            boxOpacity = .5f;
        }
        preset = p.getProperty("hudPresetCurrent", "");
        if (!PRESETS.containsKey(preset)) preset = "";
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
