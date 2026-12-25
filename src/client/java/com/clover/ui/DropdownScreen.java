package com.clover.ui;

import com.mojang.blaze3d.platform.InputConstants;
import com.clover.hud.HudPlacementScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The other menu style: every category as a short column you can drag, the way the old
 * 1.8 clients laid theirs out. A click flips a module, a right-click opens its settings
 * under it, a middle-click binds it. Nothing here has its own idea of a setting - the
 * rows are the same {@link Setting}s the pages draw, so both menus always agree.
 *
 * There are no switches drawn. A module that is on is filled in the accent and one that is
 * off is not, which is the whole point of the style: forty modules read at a glance. Inside
 * an open module, a setting that is on is accent text with a bar beside it.
 *
 * Like the pages, nothing is a widget. {@link #layout()} places every row again for each
 * frame and each click, so dragging, scrolling, filtering and opening a module can never
 * leave a hit box behind where a row used to be.
 */
public final class DropdownScreen extends Screen {
    /** In place of the one every Screen is given. */
    private final net.minecraft.client.gui.Font font = com.clover.ui.CloverFont.get();
    /**
     * The first cut used 104-wide columns, 12-high modules and 11-high settings with every
     * line centred, and an open module was a wall of blue: a slider's fill looked exactly
     * like a toggle that was on, and labels ran into "...". Settings now read like a list -
     * label on the left, value on the right - with a track under each slider, and get the
     * room for it.
     */
    private static final int W = 124, HEAD = 18, ROW = 14, SROW = 14, SLIDER = 22, GAP = 6, MARGIN = 10, STRIP = 3,
            PAD = 8, TOP = 30, SEARCH_W = 180;
    /**
     * The column style keeps its shape - solid headers, modules filled when on - but wears
     * the palette like every other screen. Re-read from the theme at the start of each frame,
     * so a theme change cross-fades here too.
     */
    private int HEADER, HEADER2, BODY, ON, ON_HOT, EDGE, HOT, TEXT, ON_TEXT, SUB, DIM, WHITE, TRACK;
    private final Chrome.Transition transition = new Chrome.Transition();
    private boolean closeScheduled;
    private static final int R = Theme.RADIUS_SM;

    private void colours() {
        BODY = Draw.alpha(Theme.surface(), Math.max(.9f, Theme.panelOpacity()));
        SUB = Draw.lerp(Theme.bg(), Theme.input(), .5f);
        HEADER = Draw.lerp(Theme.raised(), Theme.accent(), .42f);
        HEADER2 = Draw.lerp(Theme.raised(), Theme.accent2(), .30f);
        ON = Theme.accent();
        ON_HOT = Draw.lerp(Theme.accent(), Theme.accent2(), .35f);
        EDGE = Draw.lerp(Theme.surface(), Theme.accent(), .55f);
        HOT = Theme.hover();
        TEXT = Theme.text();
        ON_TEXT = Theme.onAccent();
        DIM = Theme.muted();
        WHITE = Theme.text();
        TRACK = Theme.line();
    }
    private static final String MENU = "Menu";

    /** Kept for the session, so the columns are where you left them next time you open it. */
    private static final Map<String, int[]> placed = new HashMap<>();
    private static final List<String> order = new ArrayList<>();
    private static final Set<String> collapsed = new HashSet<>();
    private static final Set<String> open = new HashSet<>();
    private static String query = "";
    /**
     * Per opening, not kept for the session. Kept, a scroll from a tall open module stayed
     * after the module closed, and dragged columns rode it off the top with their headers
     * out of reach (Fear, 2026-11-28: "my shits all out of screen ... cant drag em back").
     */
    private int scroll;

    private final ModuleRegistry registry;
    private final List<Hit> hits = new ArrayList<>();
    private final Map<String, int[]> panelBox = new LinkedHashMap<>();
    private String dragging, pressed;
    private int grabX, grabY;
    private double pressX, pressY;
    private Hit sliding;
    private String binding;
    private int contentBottom;

    /** One clickable thing this frame. Later hits sit on top of earlier ones. */
    private record Hit(int x, int y, int w, int h, String panel, Runnable left, Runnable right, Runnable middle,
                       Setting.Slider slider, String tip) {
        boolean at(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private record Panel(String title, List<Module> modules) { }

    public DropdownScreen(ModuleRegistry registry) {
        super(Component.literal("Clover"));
        this.registry = registry;
    }

    @Override
    public void tick() {
        super.tick();
        // Changing the style on the Appearance page lands you in the other menu at once.
        if (!Theme.dropdown() && minecraft != null) minecraft.gui.setScreen(new CloverScreen("Clover", registry));
    }

    // ── what is shown ─────────────────────────────────────────────────────────

    private List<Panel> panels() {
        List<Panel> out = new ArrayList<>();
        for (String category : registry.categories()) {
            List<Module> mods = new ArrayList<>();
            registry.grouped(category, query).values().forEach(mods::addAll);
            if (!mods.isEmpty()) out.add(new Panel(category, mods));
        }
        // The menu's own doors, as one more column, so the board needs no bar of its own.
        if (query.isBlank()) out.add(new Panel(MENU, List.of(
                Module.group("@menu.hud", "Edit HUD", "Move and resize your readouts.", MENU, List.of()),
                Module.group("@menu.chatdrag", "Drag HUD in chat", "Open chat and drag a readout where it is.", MENU, List.of()),
                Module.group("@menu.appearance", "Appearance", "Theme and menu style.", MENU, List.of()),
                Module.group("@menu.reset", "Reset layout", "Put every column back and close everything.", MENU, List.of()))));
        for (Panel p : out) if (!order.contains(p.title())) order.add(p.title());
        out.sort((a, b) -> Integer.compare(order.indexOf(a.title()), order.indexOf(b.title())));
        return out;
    }

    // ── layout, recomputed for every frame and every click ────────────────────

    /**
     * Columns you have not dragged flow left to right and wrap, and each one in the second
     * row sits under whatever is above it right now. The first version gave the second row
     * a fixed height, and opening a module ran its settings straight into the column below.
     * A dragged column stays exactly where it was dropped.
     */
    private void layout() {
        hits.clear();
        panelBox.clear();
        contentBottom = 0;
        List<Panel> panels = panels();
        List<Panel> natural = new ArrayList<>(panels);
        List<String> cats = registry.categories();
        natural.sort((a, b) -> Integer.compare(rank(cats, a.title()), rank(cats, b.title())));
        int cols = Math.max(1, (width - MARGIN * 2 + GAP) / (W + GAP));
        int[] colBottom = new int[cols];
        java.util.Arrays.fill(colBottom, TOP);
        // Which stack a column belongs to is decided from module counts alone, never from
        // what is open or folded right now, and a dragged column keeps its slot. Both used
        // to feed in: opening a module made its stack the tallest, so a wrapped column
        // jumped to another stack, and pinning one by clicking its header shifted every
        // column after it along by one. That was the "click one and another moves under it".
        int[] slotRows = new int[cols];
        Map<String, List<Hit>> own = new HashMap<>();
        int auto = 0;
        for (Panel p : natural) {
            String title = p.title();
            int col;
            if (auto < cols) {
                col = auto;
            } else {
                col = 0;
                for (int c = 1; c < cols; c++) if (slotRows[c] < slotRows[col]) col = c;
            }
            auto++;
            slotRows[col] += p.modules().size() + 2;
            int x, y;
            int[] at = placed.get(title);
            if (at != null) {
                // A column dropped on a bigger window or GUI scale stays reachable on this one.
                at[0] = Math.max(0, Math.min(width - W, at[0]));
                at[1] = Math.max(TOP, Math.min(Math.max(TOP, height - HEAD), at[1]));
                x = at[0];
                y = at[1] - scroll;
                col = -1;
            } else {
                x = MARGIN + col * (W + GAP);
                y = colBottom[col] - scroll;
            }
            List<Hit> mine = new ArrayList<>();
            List<Hit> before = new ArrayList<>(hits);
            hits.clear();
            hits.add(new Hit(x, y, W, HEAD, title, () -> press(title), () -> flip(collapsed, title), null, null,
                    "Drag to move. Right-click to fold."));
            int ry = y + HEAD;
            if (!collapsed.contains(title)) for (Module m : p.modules()) ry = moduleRows(title, m, x, ry);
            mine.addAll(hits);
            hits.clear();
            hits.addAll(before);
            own.put(title, mine);
            panelBox.put(title, new int[]{x, y, W, ry - y});
            if (col >= 0) colBottom[col] = ry + scroll + 2 + GAP * 2;
            contentBottom = Math.max(contentBottom, ry + scroll);
        }
        // Closing a module shrinks the board; a scroll past its new end hid everything.
        int max = Math.max(0, contentBottom - (height - 30));
        if (scroll > max) {
            scroll = max;
            layout();
            return;
        }
        // Hits go in drawing order, so the column on top answers the click.
        for (Panel p : panels) hits.addAll(own.get(p.title()));
    }

    private static int rank(List<String> cats, String title) {
        int i = cats.indexOf(title);
        return i < 0 ? Integer.MAX_VALUE : i;   // the Menu column goes last
    }

    private int moduleRows(String panel, Module m, int x, int y) {
        Runnable openIt = m.hasSettings() ? () -> flip(open, m.id()) : null;
        Runnable left = m.togglable() ? () -> { m.toggle(); UiSounds.toggled(m.isEnabled()); } : openIt;
        if (m.id().equals("@menu.hud")) left = HudPlacementScreen::open;
        // The pages menu has this as a switch beside Edit HUD; the dropdown had no way to it.
        if (m.id().equals("@menu.reset")) left = this::resetLayout;
        if (m.id().equals("@menu.chatdrag"))
            left = () -> {
                com.clover.hud.ChatHudDrag.enabled(!com.clover.hud.ChatHudDrag.enabled());
                UiSounds.toggled(com.clover.hud.ChatHudDrag.enabled());
            };
        if (m.id().equals("@menu.appearance"))
            left = () -> minecraft.gui.setScreen(new SettingsScreen(this, "Clover", CloverScreen.appearance(false)));
        Runnable middle = m.togglable() ? () -> binding = Keybinds.moduleId(m) : null;
        hits.add(new Hit(x, y, W, ROW, panel, left, openIt, middle, null, m.description()));
        y += ROW;
        if (!open.contains(m.id())) return y;
        boolean more = false;
        for (Setting s : m.settings()) {
            int h = rowHeight(s);
            if (s instanceof Setting.Section) {
                // Not clickable; it only takes its room.
            } else if (s instanceof Setting.Toggle t) {
                hits.add(new Hit(x, y, W, h, panel, () -> { t.set().accept(!t.get().getAsBoolean()); UiSounds.toggled(t.get().getAsBoolean()); }, null, null, null, t.description()));
            } else if (s instanceof Setting.Slider sl) {
                hits.add(new Hit(x, y, W, h, panel, null, null, null, sl, sl.description()));
            } else if (s instanceof Setting.Choice c) {
                hits.add(new Hit(x, y, W, h, panel, () -> c.next(1), () -> c.next(-1), null, null, c.description()));
            } else if (s instanceof Setting.Action a) {
                hits.add(new Hit(x, y, W, h, panel, a.run(), null, null, null, a.description()));
            } else if (s instanceof Setting.KeyAction k) {
                hits.add(new Hit(x, y, W, h, panel, k.run(), null, () -> binding = k.id(), null,
                        k.description() + " Middle-click to bind."));
            } else {
                // Colours, text, keybind lists and notes need room a column does not have.
                // They are not dropped: one row hands the module to its full page.
                more = true;
                continue;
            }
            y += h;
        }
        if (more) {
            hits.add(new Hit(x, y, W, SROW, panel, () -> minecraft.gui.setScreen(new SettingsScreen(this, "Clover", m)),
                    null, null, null, "Colours, text and the rest of this module's settings."));
            y += SROW;
        }
        return y + 4;
    }

    /** One place for row heights, so the hit boxes and the drawing can never drift apart. */
    private static int rowHeight(Setting s) {
        return s instanceof Setting.Slider ? SLIDER : SROW;
    }

    /**
     * A press on a header only arms a drag. It used to pin the column at once, so a plain
     * click took it out of the flow and the columns after it closed up around it.
     */
    private void press(String title) {
        pressed = title;
        pressX = lastX;
        pressY = lastY;
        front(title);
    }

    private void resetLayout() {
        placed.clear();
        collapsed.clear();
        open.clear();
        order.clear();
        scroll = 0;
    }

    private void grab(String title) {
        dragging = title;
        int[] box = panelBox.get(title);
        // The first drag takes the column out of the flow at the place it was showing.
        int[] at = placed.computeIfAbsent(title, t -> new int[]{box[0], box[1] + scroll});
        grabX = (int) lastX - at[0];
        grabY = (int) lastY - (at[1] - scroll);
        front(title);
    }

    private static void front(String title) {
        order.remove(title);
        order.add(title);
    }

    private static void flip(Set<String> set, String id) {
        if (!set.remove(id)) set.add(id);
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private double lastX, lastY;

    /**
     * No blur and no dimming: the columns sit straight on the game, as in the original.
     * They are opaque, so nothing behind needs dulling for them to read.
     */
    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
    }

    private final Map<String, Anim> rowAnims = new HashMap<>();
    private final Draw.Caret caret = new Draw.Caret();

    private Anim rowAnim(String key) {
        return rowAnims.computeIfAbsent(key, k -> new Anim());
    }

    /** A row's animation keyed by the module or setting itself: nothing is built per frame to look it up. */
    private final Map<Object, Anim[]> slots = new java.util.IdentityHashMap<>();

    private Anim slot(Object key, int i) {
        Anim[] a = slots.computeIfAbsent(key, k -> new Anim[2]);
        if (a[i] == null) a[i] = new Anim();
        return a[i];
    }

    @Override
    public void onClose() {
        if (!transition.closing()) UiSounds.close();
        if (transition.close()) {
            binding = null;
            dragging = null;
            sliding = null;
            return;
        }
        finishClose();
    }

    private void finishClose() {
        if (closeScheduled) return;
        closeScheduled = true;
        super.onClose();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        if (transition.done() && !closeScheduled && minecraft != null) minecraft.execute(this::finishClose);
        colours();
        lastX = mouseX;
        lastY = mouseY;
        layout();
        Hit hover = transition.closing() ? null : top(mouseX, mouseY);
        transition.begin(g, width / 2f, height / 2f);
        try {
            for (Panel p : panels()) {
                g.nextStratum();   // columns rarely overlap; one stratum each keeps the cost linear
                drawPanel(g, p, hover);
            }
            g.nextStratum();
            // Typing anywhere searches; the field is always there above the columns.
            int sx = (width - SEARCH_W) / 2;
            float typed = rowAnim("search").to(query.isEmpty() ? 0f : 1f, Theme.EASE_FAST);
            Draw.shadow(g, sx, 6, SEARCH_W, 18, Theme.RADIUS, .5f);
            Chrome.search(g, font, sx, 6, SEARCH_W, 18, query, "Type to search...", typed, 0f, caret, !query.isEmpty());
            if (binding != null) {
                String shown = "Press a key to bind. Esc clears it.";
                int w = font.width(shown) + 16;
                int bx = (width - w) / 2, by = height - 24;
                Draw.shadow(g, bx, by, w, 16, Theme.RADIUS_SM, .7f);
                Draw.gradient(g, bx, by, w, 16, Theme.RADIUS_SM, Theme.accent(), Theme.accent2(), false);
                Draw.textCentered(g, font, shown, width / 2, by + 4, Theme.onAccent());
            } else if (hover != null && !hover.tip().isEmpty()) {
                // A description only for the row under the cursor, small and out of the way.
                String tip = Draw.fit(font, hover.tip(), width - 40);
                int w = font.width(tip) + 14, bx = (width - w) / 2, by = height - 19;
                Draw.box(g, bx, by, w, 14, Theme.RADIUS_SM, Draw.alpha(Theme.surface(), .9f), Theme.border());
                Draw.textCentered(g, font, tip, width / 2, by + 3, DIM);
            }
        } finally {
            transition.end(g);
        }
    }

    private void drawPanel(GuiGraphicsExtractor g, Panel p, Hit hover) {
        int[] box = panelBox.get(p.title());
        if (box == null) return;
        int x = box[0], y = box[1], h = box[3];
        boolean folded = collapsed.contains(p.title());
        int total = folded ? HEAD + STRIP : h + STRIP;
        boolean lifted = p.title().equals(dragging);
        Draw.shadow(g, x, y, W, total, R, lifted ? 1.4f : .8f);
        Draw.roundedRect(g, x, y, W, total, R, BODY);
        Draw.gradient(g, x, y, W, HEAD, R, HEADER, HEADER2, false);
        Draw.gradient(g, x, y + HEAD - R, W, R, 0, HEADER, HEADER2, false);
        Draw.rect(g, x + R, y + 1, W - R * 2, 1, Draw.alpha(Theme.text(), .14f));
        Draw.textCentered(g, font, Draw.fitBold(font, p.title(), W - 16), x + W / 2, y + 5, WHITE);
        if (folded) {
            Draw.roundedRect(g, x + 1, y + HEAD, W - 2, STRIP, 1, EDGE);
            Draw.roundedRing(g, x, y, W, total, R, Theme.border());
            return;
        }
        int ry = y + HEAD;
        for (Module m : p.modules()) {
            boolean on = m.id().equals("@menu.chatdrag") ? com.clover.hud.ChatHudDrag.enabled()
                    : m.togglable() && m.isEnabled();
            boolean hot = hover != null && hover.y() == ry && hover.x() == x && hover.slider() == null;
            // Fill and wash glide, so switching a module reads as a change, not a flicker.
            float fo = slot(m, 0).to(on ? 1f : 0f, Theme.EASE_FAST);
            float fh = slot(m, 1).to(hot ? 1f : 0f, Theme.EASE_FAST);
            if (fh > .01f) Draw.rect(g, x + 1, ry, W - 2, ROW, Draw.alpha(HOT, fh));
            if (fo > .01f) Draw.rect(g, x + 1, ry, Math.max(1, Math.round((W - 2) * Math.min(1f, fo * 1.15f))), ROW,
                    Draw.alpha(Draw.lerp(ON, ON_HOT, fh), fo));
            int colour = !m.implemented() ? DIM : Draw.lerp(TEXT, ON_TEXT, fo);
            String name = binding != null && binding.equals(Keybinds.moduleId(m)) ? "..." : m.title();
            // Room is kept on both sides for the arrow, so the name stays truly centred.
            Draw.textCentered(g, font, Draw.fit(font, name, W - 30), x + W / 2, ry + 3, colour);
            if (m.hasSettings() && !m.id().startsWith("@menu.")) {
                // Right-click opening the settings was invisible; the arrow says there is more.
                MenuIcons.arrow(g, x + W - 14, ry + 1, open.contains(m.id()) ? MenuIcons.Arrow.DOWN : MenuIcons.Arrow.RIGHT,
                        Draw.lerp(DIM, ON_TEXT, fo));
            }
            ry += ROW;
            if (open.contains(m.id())) ry = drawSettings(g, m, x, ry, hover);
        }
        Draw.gradient(g, x + 1, y + h, W - 2, STRIP, 1, EDGE, Draw.lerp(Theme.surface(), Theme.accent2(), .45f), false);
        Draw.roundedRing(g, x, y, W, total, R, lifted ? Theme.borderHot() : Theme.border());
    }

    private int drawSettings(GuiGraphicsExtractor g, Module m, int x, int y, Hit hover) {
        int start = y;
        int left = x + PAD, right = x + W - PAD;
        // Laid out first and painted after: the block's height is only known once its rows are.
        List<Runnable> rows = new ArrayList<>();
        boolean more = false;
        for (Setting s : m.settings()) {
            final int ry = y;
            boolean hot = hover != null && hover.y() == ry && hover.x() == x;
            if (s instanceof Setting.Section sec) {
                rows.add(() -> {
                    String t = Draw.fit(font, sec.label(), W - PAD * 2);
                    Draw.text(g, font, t, left, ry + 4, DIM);
                    int after = left + font.width(t) + 4;
                    if (after < right) Draw.rect(g, after, ry + 8, right - after, 1, TRACK);
                });
            } else if (s instanceof Setting.Toggle t) {
                // A tick box rather than a filled row: filled rows are how modules show on,
                // and a block of them under a module read as more modules.
                rows.add(() -> {
                    boolean on = t.get().getAsBoolean();
                    float f = slot(t, 0).to(on ? 1f : 0f, Theme.EASE_FAST);
                    if (hot) Draw.roundedRect(g, x + 3, ry, W - 6, SROW, 2, HOT);
                    Draw.text(g, font, Draw.fit(font, t.label(), W - PAD * 2 - 14), left, ry + 3, Draw.lerp(DIM, WHITE, .55f + .45f * f));
                    Draw.roundedRect(g, right - 9, ry + 2, 9, 9, 2, Theme.input());
                    Draw.roundedRing(g, right - 9, ry + 2, 9, 9, 2, Draw.lerp(Theme.borderHot(), ON, f));
                    if (f > .01f) Draw.gradient(g, right - 9, ry + 2, 9, 9, 2, Draw.alpha(ON, f), Draw.alpha(ON_HOT, f), true);
                    if (f > .5f) Draw.check(g, right - 8, ry + 3, Draw.alpha(ON_TEXT, f));
                });
            } else if (s instanceof Setting.Slider sl) {
                rows.add(() -> {
                    boolean live = hot || sliding != null && sliding.slider() == sl;
                    if (live) Draw.roundedRect(g, x + 3, ry, W - 6, SLIDER, 2, HOT);
                    labelValue(g, sl.label(), sl.display(), left, right, ry + 3, TEXT, Theme.accent());
                    // Its own track and knob, so it can never be mistaken for a toggle that is on.
                    int track = right - left, at = left + (int) Math.round(track * sl.fraction());
                    Draw.roundedRect(g, left, ry + 15, track, 3, 1, TRACK);
                    if (at > left) Draw.gradient(g, left, ry + 15, at - left, 3, 1, ON, ON_HOT, false);
                    int k = live ? 7 : 6;
                    Draw.roundedRect(g, Math.min(right - k, Math.max(left, at - k / 2)), ry + 16 - k / 2, k, k, k / 2, WHITE);
                });
            } else if (s instanceof Setting.Choice c) {
                rows.add(() -> {
                    if (hot) Draw.roundedRect(g, x + 3, ry, W - 6, SROW, 2, HOT);
                    labelValue(g, c.label(), c.get().get(), left, right, ry + 3, TEXT, Theme.accent());
                });
            } else if (s instanceof Setting.Action a) {
                rows.add(() -> {
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    Draw.text(g, font, Draw.fit(font, a.label(), W - PAD * 2), left, ry + 3, hot ? WHITE : TEXT);
                });
            } else if (s instanceof Setting.KeyAction k) {
                rows.add(() -> {
                    if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                    String key = binding != null && binding.equals(k.id()) ? "..." : label(Keybinds.get(k.id()));
                    labelValue(g, k.label(), key, left, right, ry + 3, TEXT, DIM);
                });
            } else {
                more = true;
                continue;
            }
            y += rowHeight(s);
        }
        if (more) {
            final int ry = y;
            boolean hot = hover != null && hover.y() == ry && hover.x() == x;
            rows.add(() -> {
                if (hot) Draw.rect(g, x + 3, ry, W - 6, SROW, HOT);
                Draw.text(g, font, "All settings", left, ry + 3, hot ? WHITE : DIM);
                MenuIcons.arrow(g, right - 10, ry + 1, MenuIcons.Arrow.RIGHT, hot ? WHITE : DIM);
            });
            y += SROW;
        }
        Draw.rect(g, x + 1, start, W - 2, y - start + 4, SUB);
        // The open module's colour down the left edge ties its rows to it, so the module
        // below does not look like one more setting.
        Draw.gradient(g, x + 1, start, 2, y - start + 4, 0, ON, ON_HOT, true);
        rows.forEach(Runnable::run);
        return y + 4;
    }

    /** Label left, value right; the label gives way first, since the value is what changes. */
    private void labelValue(GuiGraphicsExtractor g, String label, String value, int left, int right, int y,
                            int labelColour, int valueColour) {
        String v = Draw.fit(font, value, (right - left) / 2);
        int room = right - left - font.width(v) - 6;
        Draw.text(g, font, Draw.fit(font, label, room), left, y, labelColour);
        Draw.textRight(g, font, v, right, y, valueColour);
    }

    private static String label(int key) {
        return key == Keybinds.NONE ? "None" : Keybinds.label(key);
    }

    // ── input ─────────────────────────────────────────────────────────────────

    private Hit top(double mx, double my) {
        for (int i = hits.size() - 1; i >= 0; i--) if (hits.get(i).at(mx, my)) return hits.get(i);
        return null;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (transition.closing()) return true;
        lastX = event.x();
        lastY = event.y();
        layout();
        if (binding != null) {
            // A mouse button is a key like any other, so binding one is allowed.
            Keybinds.set(binding, Keybinds.mouse(event.button()));
            binding = null;
            return true;
        }
        Hit hit = top(event.x(), event.y());
        if (hit == null) return super.mouseClicked(event, doubleClick);
        front(hit.panel());
        if (hit.slider() != null && event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            sliding = hit;
            slide(event.x());
            return true;
        }
        Runnable action = switch (event.button()) {
            case InputConstants.MOUSE_BUTTON_LEFT -> hit.left();
            case InputConstants.MOUSE_BUTTON_RIGHT -> hit.right();
            case InputConstants.MOUSE_BUTTON_MIDDLE -> hit.middle();
            default -> null;
        };
        if (action != null) action.run();
        return true;
    }

    private void slide(double mx) {
        Setting.Slider s = sliding.slider();
        double f = Math.max(0, Math.min(1, (mx - sliding.x() - PAD) / (double) (W - PAD * 2)));
        s.set().accept(s.clamp(s.min() + f * (s.max() - s.min())));
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (sliding != null) {
            slide(event.x());
            return true;
        }
        if (dragging == null && pressed != null && Math.hypot(event.x() - pressX, event.y() - pressY) >= 3) {
            lastX = pressX;
            lastY = pressY;
            grab(pressed);
            pressed = null;
        }
        if (dragging != null) {
            int[] at = placed.get(dragging);
            // Kept on screen by its header, so a column can never be dropped out of reach.
            at[0] = Math.max(0, Math.min(width - W, (int) event.x() - grabX));
            at[1] = Math.max(TOP - scroll, Math.min(height - HEAD - scroll, (int) event.y() - grabY)) + scroll;
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = null;
        pressed = null;
        sliding = null;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        // The whole board scrolls, not a column: with tall open modules something can run
        // past the bottom, and scrolling the board keeps every column's top where it was.
        int max = Math.max(0, contentBottom - (height - 30));
        scroll = Math.max(0, Math.min(max, scroll - (int) (scrollY * 20)));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (binding != null) return true;
        if (event.isAllowedChatCharacter() && query.length() < 60) {
            query += event.codepointAsString();
            registry.invalidateSearch();
            return true;
        }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (transition.closing()) return true;
        if (binding != null) {
            if (event.key() == InputConstants.KEY_ESCAPE) Keybinds.clear(binding); else Keybinds.set(binding, event.key());
            binding = null;
            return true;
        }
        if (event.key() == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
            query = query.substring(0, query.length() - 1);
            registry.invalidateSearch();
            return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE && !query.isEmpty()) {
            query = "";
            registry.invalidateSearch();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** A GIF dragged in from the computer goes on the screen. */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) { com.clover.hud.Gifs.add(files, null); }
}
