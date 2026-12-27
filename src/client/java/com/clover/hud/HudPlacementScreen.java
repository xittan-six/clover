package com.clover.hud;

import com.mojang.blaze3d.platform.InputConstants;
import com.clover.ui.Anim;
import com.clover.ui.Chrome;
import com.clover.ui.Draw;
import com.clover.ui.Theme;
import com.clover.ui.UiSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Edit HUD: place, size and style every HUD readout, all on one screen.
 *
 * One screen rather than one per module, because position is a relationship: you cannot
 * tell whether the slayer tracker is in the right place without seeing where the dragon
 * timer already is. Every element is drawn with SAMPLE data, so a readout that only appears
 * during a fight can still be placed while standing in the hub.
 *
 * Click an element to select it: a card beside it holds its scale, exact position, anchor,
 * style and buttons. Shift-click gathers several into a group that moves and aligns together.
 * Arrows nudge, Ctrl+Z and Ctrl+Y undo and redo, the list on the left finds anything (hidden
 * ones too), and the toolbar holds the grid, filters, chat dragging and saved layouts.
 */
public final class HudPlacementScreen extends Screen {
    /** In place of the one every Screen is given. */
    private final net.minecraft.client.gui.Font font = com.clover.ui.CloverFont.get();

    private final Screen parent;

    /**
     * What was really on screen when this opened. Drawing every readout's sample at once
     * piled a dozen of them on each other, so by default only these are shown; Show all
     * brings the rest back for placing something that only appears in a fight.
     */
    private final Set<String> live = new HashSet<>();
    private static boolean showAll;
    /** Grid spacing in GUI pixels, 0 for none. Kept for the session. */
    private static int grid;
    private static boolean listOpen;

    /** Where each shown element is this frame, {x, y, w, h}, in draw order. */
    private final Map<String, int[]> bounds = new LinkedHashMap<>();
    private final LinkedHashSet<String> selected = new LinkedHashSet<>();
    /** The element the card is for: the last one picked. */
    private String primary;

    // ── dragging ──
    private String dragging;
    private int grabX, grabY;
    private double pressX, pressY;
    private boolean dragMoved, pressShift;
    private final Map<String, int[]> dragStart = new HashMap<>();
    private int snapX = Integer.MIN_VALUE, snapY = Integer.MIN_VALUE;
    private List<int[]> spacing = List.of();

    // ── undo ──
    private final Deque<HudLayout.Snapshot> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    /** The layout when the current gesture began; pushed to undo when it ends, if anything changed. */
    private HudLayout.Snapshot before;
    private long lastNudge, lastScroll;
    private static final int UNDO_MAX = 100;

    // ── motion ──
    private final long openedAt = System.nanoTime();
    private final Map<String, Long> dropped = new HashMap<>();
    private final Map<String, Anim> lifts = new HashMap<>(), hovers = new HashMap<>();
    private final Anim listAnim = new Anim();

    // ── controls, rebuilt each frame ──
    private record Hit(String key, int x, int y, int w, int h, IntConsumer click) { }
    private final List<Hit> hits = new ArrayList<>();
    private double pressMx, pressMy;
    private DoubleConsumer sliding;
    private int slideX, slideW;
    /** The element being resized, by its corner (0) or its left (-1) or right (1) side, and where it was. */
    private String resizing;
    private int side;
    private int[] resizeFrom;
    /** The GIF whose Remove was pressed once, and when: a second press does it. */
    private String removing;
    private long removingAt;

    // ── typing: the X and Y boxes, and a new preset's name ──
    private String field;
    private String fieldText = "";

    private boolean presetMenu;
    private String toast = "";
    private long toastAt;
    private int listScroll, listMax;
    private int[] listBox = new int[4];

    private static final int SNAP = 5, GAP = 4, BAR_H = 22, LIST_W = 150, CARD_W = 156, ROW = 14;
    private static final List<String> CATEGORIES = List.of("General", "GIFs", "Other");

    public HudPlacementScreen(Screen parent) {
        super(Component.literal("Edit HUD"));
        this.parent = parent;
        for (String id : HudLayout.ids()) if (HudLayout.liveWithin(id, 3000)) live.add(id);
        listAnim.set(listOpen ? 1f : 0f);
    }

    /**
     * Open it over whatever is showing, and return there on escape: you press Move on a
     * settings page, drag, press escape, and you are back on the page you left.
     */
    public static void open() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new HudPlacementScreen(mc.gui.screen()));
    }

    /** With nothing up (the hub, between fights) there is nothing to filter to. */
    private boolean everything() {
        return showAll || live.isEmpty();
    }

    private List<String> shown() {
        List<String> ids = new ArrayList<>();
        for (String id : HudLayout.ids()) {
            if (HudLayout.renderer(id) == null) continue;
            if (everything() || live.contains(id) || selected.contains(id)) ids.add(id);
        }
        return ids;
    }

    // ══ drawing ══════════════════════════════════════════════════════════════

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partialTick) {
        super.extractRenderState(g, mx, my, partialTick);
        Chrome.backdrop(g, width, height, .55f);
        hits.clear();
        drawGrid(g);

        bounds.clear();
        List<String> ids = shown();
        String hover = null;
        for (String id : ids) {
            int[] size = HudLayout.size(id, font);
            int w = size[0], h = size[1];
            int x = HudLayout.x(id, w, width), y = HudLayout.y(id, h, height);
            bounds.put(id, new int[]{x, y, w, h});
            if (mx >= x && mx < x + w && my >= y && my < y + h) hover = id;
        }
        int order = 0;
        for (String id : ids) drawElement(g, id, order++, id.equals(hover) || id.equals(dragging));

        if (dragging != null && dragMoved) {
            int guide = Draw.alpha(Theme.accent(), 0.6f);
            if (snapX != Integer.MIN_VALUE) g.fill(snapX, 0, snapX + 1, height, guide);
            if (snapY != Integer.MIN_VALUE) g.fill(0, snapY, width, snapY + 1, guide);
            for (int[] s : spacing) drawSpacing(g, s);
            drawDistances(g, bounds.get(dragging));
        }

        drawList(g, mx, my);
        if (primary != null && bounds.containsKey(primary) && !(dragging != null && dragMoved)) {
            if (selected.size() > 1) drawGroupCard(g, mx, my);
            else drawCard(g, mx, my);
        }
        drawToolbar(g, mx, my);
        if (presetMenu) drawPresetMenu(g, mx, my);
        if (boxMenu) drawBoxMenu(g, mx, my);
        drawToast(g);
    }

    private float motion() { return Theme.motionScale(); }

    private void drawGrid(GuiGraphicsExtractor g) {
        if (grid <= 0) return;
        int faint = Draw.alpha(Theme.accent(), .05f), strong = Draw.alpha(Theme.accent(), .11f);
        for (int x = 0; x < width; x += grid) g.fill(x, 0, x + 1, height, x % (grid * 4) == 0 ? strong : faint);
        for (int y = 0; y < height; y += grid) g.fill(0, y, width, y + 1, y % (grid * 4) == 0 ? strong : faint);
    }

    /**
     * One element in its card. It pops in when the editor opens (one after another), lifts
     * with a shadow while dragged, and settles with a small bounce when dropped. With
     * animations off it simply sits there.
     */
    private void drawElement(GuiGraphicsExtractor g, String id, int order, boolean hot) {
        int[] b = bounds.get(id);
        int x = b[0], y = b[1], w = b[2], h = b[3];
        boolean sel = selected.contains(id), hidden = HudLayout.hidden(id);
        float m = motion(), scale = 1f, appear = 1f;
        float lift = lifts.computeIfAbsent(id, k -> new Anim()).to(id.equals(dragging) && dragMoved ? 1f : 0f, Theme.EASE_FAST);
        if (m > 0) {
            float t = (System.nanoTime() - openedAt) / 1e6f - order * 25f * m;
            appear = Mth.clamp(t / (260f * m), 0f, 1f);
            scale = .88f + .12f * Anim.outBack(appear);
            appear = Anim.outCubic(appear);
            scale *= 1f + .04f * lift;
            Long at = dropped.get(id);
            if (at != null) {
                float e = (System.nanoTime() - at) / 1e6f / (340f * m);
                if (e >= 1f) dropped.remove(id);
                else scale *= 1f + .05f * (1f - e) * Mth.cos(e * Mth.PI * 3f);
            }
        }
        var pose = g.pose();
        pose.pushMatrix();
        float cx = x + w / 2f, cy = y + h / 2f;
        pose.translate(cx, cy);
        pose.scale(scale, scale);
        pose.translate(-cx, -cy);
        float old = Draw.opacity(appear * (hidden ? .45f : 1f));
        if (lift > .01f) Draw.shadow(g, x - 3, y - 3 + Math.round(2 * lift), w + 6, h + 6, Theme.RADIUS_SM, lift);
        Draw.roundedRect(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Draw.alpha(Theme.bg(), sel ? .5f : .3f));
        Draw.roundedRing(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM,
                Draw.alpha(Theme.accent(), sel ? .95f : hot ? .7f : .28f));
        if (sel || hot) Draw.glow(g, x - 3, y - 3, w + 6, h + 6, Theme.RADIUS_SM, Theme.accent(), sel ? .8f : .5f);
        HudLayout.draw(id, g, font, true);
        boolean handles = sel || hot || id.equals(resizing);
        if (HudLayout.sideways(id) && handles) {
            // The sides to pull, for more or fewer columns.
            int tall = Math.min(18, h), top = y + (h - tall) / 2;
            for (int bar : new int[]{x - 5, x + w + 1}) {
                Draw.roundedRect(g, bar, top, 4, tall, 2, Theme.text());
                Draw.roundedRing(g, bar, top, 4, tall, 2, Theme.accent());
            }
        }
        if (corner(id) && handles) {
            // The corner to pull.
            Draw.roundedRect(g, x + w - 3, y + h - 3, 8, 8, 2, Theme.text());
            Draw.roundedRing(g, x + w - 3, y + h - 3, 8, 8, 2, Theme.accent());
        }
        Draw.opacity(old * appear);
        if (hidden) Chrome.pill(g, font, "Hidden", x + w - Chrome.pillWidth(font, "Hidden"), y - 14, Theme.muted(), Theme.raised());
        else if (hot && !sel) Draw.text(g, font, HudLayout.label(id), x, y - 12, Draw.alpha(Theme.text(), .85f));
        Draw.opacity(old);
        pose.popMatrix();
    }

    /** Whether it has a corner to pull for its size. */
    private static boolean corner(String id) { return Gifs.is(id) || HudLayout.sideways(id); }

    /** An equal-spacing mark: a line across the gap with ticks at the ends and its size. */
    private void drawSpacing(GuiGraphicsExtractor g, int[] s) {
        int c = Draw.alpha(Theme.accent2(), .9f);
        boolean horizontal = s[1] == s[3];
        if (horizontal) {
            g.fill(s[0], s[1], s[2], s[1] + 1, c);
            g.fill(s[0], s[1] - 2, s[0] + 1, s[1] + 3, c);
            g.fill(s[2] - 1, s[1] - 2, s[2], s[1] + 3, c);
            Draw.textCentered(g, font, String.valueOf(Math.abs(s[2] - s[0])), (s[0] + s[2]) / 2, s[1] - 10, c);
        } else {
            g.fill(s[0], s[1], s[0] + 1, s[3], c);
            g.fill(s[0] - 2, s[1], s[0] + 3, s[1] + 1, c);
            g.fill(s[0] - 2, s[3] - 1, s[0] + 3, s[3], c);
            Draw.text(g, font, String.valueOf(Math.abs(s[3] - s[1])), s[0] + 4, (s[1] + s[3]) / 2 - 4, c);
        }
    }

    /** While dragging: how far the element is from the nearest side and the nearest top or bottom. */
    private void drawDistances(GuiGraphicsExtractor g, int[] b) {
        if (b == null) return;
        int x = b[0], y = b[1], w = b[2], h = b[3];
        int left = x, right = width - x - w, top = y, bottom = height - y - h;
        int c = Draw.alpha(Theme.text(), .5f);
        int midY = y + h / 2, midX = x + w / 2;
        if (left <= right) dashed(g, 0, midY, x, midY, c); else dashed(g, x + w, midY, width, midY, c);
        if (top <= bottom) dashed(g, midX, 0, midX, y, c); else dashed(g, midX, y + h, midX, height, c);
        String hx = (left <= right ? left : right) + "px", hy = (top <= bottom ? top : bottom) + "px";
        int lx = left <= right ? x / 2 : x + w + right / 2, ly = top <= bottom ? y / 2 : y + h + bottom / 2;
        Chrome.pill(g, font, hx, lx - Chrome.pillWidth(font, hx) / 2, midY - 14, Theme.text(), Theme.raised());
        Chrome.pill(g, font, hy, midX + 4, ly - 5, Theme.text(), Theme.raised());
    }

    private static void dashed(GuiGraphicsExtractor g, int x1, int y1, int x2, int y2, int c) {
        if (y1 == y2) for (int x = Math.min(x1, x2); x < Math.max(x1, x2); x += 4) g.fill(x, y1, Math.min(x + 2, Math.max(x1, x2)), y1 + 1, c);
        else for (int y = Math.min(y1, y2); y < Math.max(y1, y2); y += 4) g.fill(x1, y, x1 + 1, Math.min(y + 2, Math.max(y1, y2)), c);
    }

    // ── the side list ──

    private void drawList(GuiGraphicsExtractor g, int mx, int my) {
        float t = listAnim.to(listOpen ? 1f : 0f, Theme.EASE_SLOW);
        if (t < .01f) { listBox = new int[4]; return; }
        float e = Anim.outCubic(t);
        int x = Math.round(-LIST_W + (LIST_W + 6) * e), y = 6, h = height - BAR_H - 46;
        listBox = new int[]{x, y, LIST_W, h};
        Chrome.panel(g, x, y, LIST_W, h);
        // The panel itself catches clicks first, so its rows (added after) sit on top of it.
        hits.add(new Hit("list", x, y, LIST_W, h, b -> { }));
        Draw.textBold(g, font, "Elements", x + 8, y + 8, Theme.text());
        Draw.textRight(g, font, HudLayout.ids().size() + "", x + LIST_W - 8, y + 8, Theme.muted());
        int top = y + 22, bottom = y + h - 6;
        g.enableScissor(x, top, x + LIST_W, bottom);
        int ry = top - listScroll;
        for (String cat : CATEGORIES) {
            List<String> ids = HudLayout.ids().stream().filter(id -> HudLayout.renderer(id) != null && HudLayout.category(id).equals(cat)).toList();
            if (ids.isEmpty()) continue;
            Chrome.sectionLabel(g, font, cat.toUpperCase(java.util.Locale.ROOT), x + 8, ry + 2);
            ry += 13;
            for (String id : ids) {
                boolean visible = ry + ROW > top && ry < bottom;
                boolean hidden = HudLayout.hidden(id), sel = selected.contains(id);
                boolean rowHot = visible && mx >= x + 4 && mx < x + LIST_W - 4 && my >= ry && my < ry + ROW && my >= top && my < bottom;
                if (sel) Draw.roundedRect(g, x + 4, ry, LIST_W - 8, ROW, 3, Draw.alpha(Theme.accent(), .18f));
                else if (rowHot) Draw.roundedRect(g, x + 4, ry, LIST_W - 8, ROW, 3, Draw.alpha(Theme.hover(), .6f));
                int eyeColour = hidden ? Theme.dim() : Theme.accent();
                eye(g, x + 8, ry + 3, !hidden, eyeColour);
                String name = Draw.fit(font, HudLayout.label(id), LIST_W - 40);
                Draw.text(g, font, name, x + 24, ry + 3, sel ? Theme.accent() : hidden ? Theme.dim() : Theme.text());
                if (live.contains(id)) Draw.rect(g, x + LIST_W - 12, ry + 5, 3, 3, Theme.pos());
                if (visible) {
                    int rowY = Math.max(ry, top), rowH = Math.min(ry + ROW, bottom) - rowY;
                    final String target = id;
                    hits.add(new Hit("eye:" + id, x + 4, rowY, 16, rowH, b -> change(() -> HudLayout.hidden(target, !HudLayout.hidden(target)))));
                    hits.add(new Hit("row:" + id, x + 20, rowY, LIST_W - 24, rowH, b -> pickFromList(target)));
                }
                ry += ROW;
            }
            ry += 4;
        }
        g.disableScissor();
        listMax = Math.max(0, ry + listScroll - bottom);
        listScroll = Math.min(listScroll, listMax);
    }

    private void pickFromList(String id) {
        boolean shift = hasShift();
        if (shift) toggleSelect(id);
        else { selected.clear(); selected.add(id); primary = id; }
        UiSounds.toggled(true);
    }

    private static void eye(GuiGraphicsExtractor g, int x, int y, boolean open, int c) {
        Draw.roundedRing(g, x, y + 1, 10, 6, 3, c);
        if (open) Draw.rect(g, x + 4, y + 3, 2, 2, c);
        else for (int i = 0; i < 10; i++) Draw.rect(g, x + i, y + i * 8 / 10, 1, 1, c);
    }

    // ── the card for one element ──

    private void drawCard(GuiGraphicsExtractor g, int mx, int my) {
        String id = primary;
        int[] b = bounds.get(id);
        int w = CARD_W, h = 22 + ROW * 7 + 2 * 18 + 14 + (Gifs.is(id) ? 18 : 0) + (HudLayout.sideways(id) ? ROW : 0);
        int[] at = cardPlace(b, w, h);
        int x = at[0], y = at[1];
        Chrome.panel(g, x, y, w, h);
        hits.add(new Hit("card", x, y, w, h, k -> { }));
        int ix = x + 8, iw = w - 16, ry = y + 7;
        Draw.textBold(g, font, Draw.fitBold(font, HudLayout.label(id), iw - 40), ix, ry, Theme.text());
        Draw.textRight(g, font, Math.round(HudLayout.scale(id) * 100) + "%", x + w - 8, ry, Theme.accent());
        ry += 15;

        label(g, "Scale", ix, ry);
        float sf = (HudLayout.scale(id) - HudLayout.minScale(id)) / (HudLayout.maxScale(id) - HudLayout.minScale(id));
        slider(g, "scale", ix + 46, ry + 1, iw - 46, sf, f -> HudLayout.setScale(id, HudLayout.minScale(id) + (float) f * (HudLayout.maxScale(id) - HudLayout.minScale(id))));
        ry += ROW;

        if (HudLayout.sideways(id)) {
            int widest = HudLayout.widest(id), across = Math.min(HudLayout.columns(id), widest);
            label(g, "Columns", ix, ry);
            slider(g, "columns", ix + 46, ry + 1, iw - 46 - 16, widest == 1 ? 0 : (across - 1) / (float) (widest - 1),
                    f -> HudLayout.columns(id, 1 + (int) Math.round(f * (widest - 1))));
            Draw.textRight(g, font, String.valueOf(across), x + w - 8, ry, Theme.muted());
            ry += ROW;
        }

        label(g, "X", ix, ry);
        field(g, "x", ix + 12, ry - 1, 42, String.valueOf(b[0]));
        label(g, "Y", ix + 62, ry);
        field(g, "y", ix + 74, ry - 1, 42, String.valueOf(b[1]));
        ry += ROW;

        label(g, "Anchor", ix, ry);
        int anchor = HudLayout.anchor(id);
        button(g, "anchor", ix + 46, ry - 2, iw - 46 - 42, 12, HudLayout.ANCHORS.get(anchor) + "  \u25b8", anchor > 0, true, mx, my,
                k -> change(() -> HudLayout.setAnchor(id, Math.floorMod(anchor + (k == InputConstants.MOUSE_BUTTON_RIGHT ? -1 : 1), HudLayout.ANCHORS.size()), b[2], b[3], width, height)));
        button(g, "nearest", x + w - 8 - 40, ry - 2, 40, 12, "Near", false, true, mx, my,
                k -> change(() -> HudLayout.setAnchor(id, HudLayout.nearestAnchor(b[0], b[1], b[2], b[3], width, height), b[2], b[3], width, height)));
        ry += ROW;

        HudLayout.Style st = HudLayout.style(id);
        label(g, "Backing", ix, ry);
        button(g, "bg", ix + 46, ry - 2, iw - 46, 12, HudLayout.BACKGROUNDS.get(st.background()) + "  \u25b8", st.background() > 0, true, mx, my,
                k -> change(() -> HudLayout.style(id, new HudLayout.Style(Math.floorMod(st.background() + (k == InputConstants.MOUSE_BUTTON_RIGHT ? -1 : 1), 3), st.opacity(), st.shadow()))));
        ry += ROW;

        label(g, "Opacity", ix, ry);
        slider(g, "opacity", ix + 46, ry + 1, iw - 46 - 26, (st.opacity() - .2f) / .8f,
                f -> { HudLayout.Style now = HudLayout.style(id); HudLayout.style(id, new HudLayout.Style(now.background(), .2f + .8f * (float) f, now.shadow())); });
        Draw.textRight(g, font, Math.round(st.opacity() * 100) + "%", x + w - 8, ry, Theme.muted());
        ry += ROW;

        label(g, "Text shadow", ix, ry);
        toggle(g, "shadow", x + w - 8 - 18, ry, st.shadow(), mx, my,
                () -> change(() -> HudLayout.style(id, new HudLayout.Style(st.background(), st.opacity(), !st.shadow()))));
        ry += ROW + 4;

        int bw = (iw - 4) / 2;
        button(g, "centreH", ix, ry, bw, 15, "Centre \u2194", false, true, mx, my, k -> change(() -> HudLayout.setPixels(id, (width - b[2]) / 2, b[1], b[2], b[3], width, height)));
        button(g, "centreV", ix + bw + 4, ry, bw, 15, "Centre \u2195", false, true, mx, my, k -> change(() -> HudLayout.setPixels(id, b[0], (height - b[3]) / 2, b[2], b[3], width, height)));
        ry += 18;
        boolean hidden = HudLayout.hidden(id);
        button(g, "hide", ix, ry, bw, 15, hidden ? "Show" : "Hide", hidden, true, mx, my, k -> change(() -> HudLayout.hidden(id, !hidden)));
        button(g, "reset", ix + bw + 4, ry, bw, 15, "Reset", false, true, mx, my, k -> change(() -> HudLayout.reset(id)));
        if (!Gifs.is(id)) return;
        ry += 18;
        boolean sure = id.equals(removing) && System.currentTimeMillis() - removingAt < 3000;
        button(g, "remove", ix, ry, iw, 15, sure ? "Click again to remove" : "Remove GIF", sure, true, mx, my, k -> {
            if (sure) {
                selected.remove(id);
                primary = null;
                say("Removed " + HudLayout.label(id));
                Gifs.remove(id);
            } else {
                removing = id;
                removingAt = System.currentTimeMillis();
            }
        });
    }

    /** From the picker or dropped on the window: selected, ready to move. */
    private void added(Gifs.Added gif) {
        say(gif.message());
        if (gif.id() == null) return;
        live.add(gif.id());
        selected.clear();
        selected.add(gif.id());
        primary = gif.id();
    }

    @Override
    public void onFilesDrop(List<java.nio.file.Path> files) {
        Gifs.add(files, this::added);
    }

    /** The card for several elements at once: line them up, spread them out, hide or reset. */
    private void drawGroupCard(GuiGraphicsExtractor g, int mx, int my) {
        int[] gb = groupBounds();
        int w = CARD_W, h = 22 + 5 * 18 + 6;
        int[] at = cardPlace(gb, w, h);
        int x = at[0], y = at[1];
        Chrome.panel(g, x, y, w, h);
        hits.add(new Hit("card", x, y, w, h, k -> { }));
        int ix = x + 8, iw = w - 16, ry = y + 7;
        Draw.textBold(g, font, selected.size() + " selected", ix, ry, Theme.text());
        Draw.textRight(g, font, "Shift-click to add", x + w - 8, ry, Theme.muted());
        ry += 15;
        int bw = (iw - 4) / 2;
        button(g, "alignL", ix, ry, bw, 15, "Align left", false, true, mx, my, k -> change(() -> align(0)));
        button(g, "alignR", ix + bw + 4, ry, bw, 15, "Align right", false, true, mx, my, k -> change(() -> align(1)));
        ry += 18;
        button(g, "alignT", ix, ry, bw, 15, "Align top", false, true, mx, my, k -> change(() -> align(2)));
        button(g, "alignB", ix + bw + 4, ry, bw, 15, "Align bottom", false, true, mx, my, k -> change(() -> align(3)));
        ry += 18;
        button(g, "stack", ix, ry, bw, 15, "Stack evenly", false, true, mx, my, k -> change(() -> distribute(1)));
        button(g, "spread", ix + bw + 4, ry, bw, 15, "Spread evenly", false, true, mx, my, k -> change(() -> distribute(0)));
        ry += 18;
        boolean allHidden = selected.stream().allMatch(HudLayout::hidden);
        button(g, "hideAll", ix, ry, bw, 15, allHidden ? "Show all" : "Hide all", allHidden, true, mx, my,
                k -> change(() -> selected.forEach(id -> HudLayout.hidden(id, !allHidden))));
        button(g, "resetAll", ix + bw + 4, ry, bw, 15, "Reset all", false, true, mx, my, k -> change(() -> selected.forEach(HudLayout::reset)));
        ry += 18;
        button(g, "deselect", ix, ry, iw, 15, "Clear selection", false, true, mx, my, k -> { selected.clear(); primary = null; });
    }

    /** Beside the element, on whichever side has room, kept clear of the toolbar and the list. */
    private int[] cardPlace(int[] b, int w, int h) {
        int minX = listBox[2] > 0 ? listBox[0] + listBox[2] + 6 : 6;
        int x = b[0] + b[2] + 10;
        if (x + w > width - 6) x = b[0] - w - 10;
        if (x < minX) x = Math.min(width - w - 6, Math.max(minX, b[0]));
        int y = Mth.clamp(b[1], 6, Math.max(6, height - BAR_H - 40 - h));
        return new int[]{x, y};
    }

    private void label(GuiGraphicsExtractor g, String s, int x, int y) {
        Draw.text(g, font, s, x, y + 1, Theme.muted());
    }

    // ── the toolbar ──

    private void drawToolbar(GuiGraphicsExtractor g, int mx, int my) {
        String grids = grid == 0 ? "Grid: Off" : "Grid: " + grid + "px";
        String showing = live.isEmpty() ? "Showing: All" : showAll ? "Showing: All" : "Showing: On screen (" + live.size() + ")";
        String chat = "Chat drag: " + (ChatHudDrag.enabled() ? "On" : "Off");
        String layout = "Layout: " + (HudLayout.preset().isEmpty() ? "Unsaved" : HudLayout.preset()) + "  \u25be";
        String boxes = "Boxes" + (HudLayout.boxOutline || HudLayout.boxBackground || HudLayout.boxMotif ? ": On" : "") + "  \u25be";
        String[] labels = {"\u2630  Elements", grids, showing, chat, boxes, layout, "Undo", "Redo", "+ GIF"};
        int pad = 14, gap = 4, total = 0;
        int[] ws = new int[labels.length];
        for (int pass = 0; pass < 2; pass++) {
            total = -gap;
            for (int i = 0; i < labels.length; i++) { ws[i] = font.width(labels[i]) + pad; total += ws[i] + gap; }
            if (total + 12 <= width - 8) break;
            // A narrow window or a big GUI scale: the same buttons, in short words.
            labels = new String[]{"\u2630", grid == 0 ? "Grid" : grid + "px", live.isEmpty() || showAll ? "All" : "Live",
                    "Chat " + (ChatHudDrag.enabled() ? "On" : "Off"), "Boxes \u25be",
                    Draw.fit(font, HudLayout.preset().isEmpty() ? "Layout" : HudLayout.preset(), 60) + " \u25be", "\u21b6", "\u21b7", "+ GIF"};
            pad = 10;
        }
        int x = (width - total) / 2 - 6, y = height - BAR_H - 8;
        Chrome.panel(g, x, y, total + 12, BAR_H, Theme.RADIUS, Theme.panel());
        hits.add(new Hit("bar", x, y, total + 12, BAR_H, k -> { }));
        int bx = x + 6, by = y + 4, bh = BAR_H - 8;
        bx = barButton(g, 0, labels, ws, bx, by, bh, listOpen, true, mx, my, k -> { listOpen = !listOpen; UiSounds.toggled(listOpen); });
        bx = barButton(g, 1, labels, ws, bx, by, bh, grid > 0, true, mx, my, k -> {
            grid = switch (grid) { case 0 -> 4; case 4 -> 8; case 8 -> 16; default -> 0; };
            UiSounds.toggled(grid > 0);
        });
        bx = barButton(g, 2, labels, ws, bx, by, bh, !live.isEmpty() && !showAll, !live.isEmpty(), mx, my, k -> { showAll = !showAll; UiSounds.toggled(showAll); });
        bx = barButton(g, 3, labels, ws, bx, by, bh, ChatHudDrag.enabled(), true, mx, my, k -> {
            ChatHudDrag.enabled(!ChatHudDrag.enabled());
            UiSounds.toggled(ChatHudDrag.enabled());
        });
        bx = barButton(g, 4, labels, ws, bx, by, bh, boxMenu, true, mx, my, k -> { boxMenu = !boxMenu; presetMenu = false; });
        boxAnchorX = bx - ws[4] - gap;
        bx = barButton(g, 5, labels, ws, bx, by, bh, presetMenu, true, mx, my, k -> { presetMenu = !presetMenu; boxMenu = false; field = null; });
        presetAnchorX = bx - ws[5] - gap;
        bx = barButton(g, 6, labels, ws, bx, by, bh, false, !undo.isEmpty(), mx, my, k -> undo());
        bx = barButton(g, 7, labels, ws, bx, by, bh, false, !redo.isEmpty(), mx, my, k -> redo());
        barButton(g, 8, labels, ws, bx, by, bh, false, true, mx, my, k -> Gifs.choose(this::added));

        String hint = "Click to select  \u00b7  Shift-click to group  \u00b7  Drag to move, Shift skips snapping  \u00b7  Arrows nudge, Shift for 10  \u00b7  Scroll to resize  \u00b7  Ctrl+Z / Ctrl+Y  \u00b7  Esc when done";
        Draw.textCentered(g, font, Draw.fit(font, hint, width - 20), width / 2, y - 12, Draw.alpha(Theme.muted(), .9f));
    }

    private int presetAnchorX, boxAnchorX;
    private boolean boxMenu;

    /**
     * Boxes for every readout at once: an outline around each, and a dark box behind each
     * with its own opacity. An element given its own backing in its card keeps that instead.
     */
    private void drawBoxMenu(GuiGraphicsExtractor g, int mx, int my) {
        int w = 170, h = 8 + 14 + 14 + 14 + 16 + 14;
        int x = Mth.clamp(boxAnchorX, 6, width - w - 6), y = height - BAR_H - 12 - h;
        Chrome.panel(g, x, y, w, h);
        hits.add(new Hit("menu", x, y, w, h, k -> { }));
        int ix = x + 8, ry = y + 7;
        Draw.textBold(g, font, "Boxes on every readout", ix, ry, Theme.text());
        ry += 14;
        label(g, "Outline", ix, ry);
        toggle(g, "boxOutline", x + w - 8 - 18, ry, HudLayout.boxOutline, mx, my, () -> HudLayout.boxOutline = !HudLayout.boxOutline);
        ry += 14;
        label(g, "Background", ix, ry);
        toggle(g, "boxBackground", x + w - 8 - 18, ry, HudLayout.boxBackground, mx, my, () -> HudLayout.boxBackground = !HudLayout.boxBackground);
        ry += 14;
        label(g, "Theme effect", ix, ry);
        toggle(g, "boxMotif", x + w - 8 - 18, ry, HudLayout.boxMotif, mx, my, () -> HudLayout.boxMotif = !HudLayout.boxMotif);
        ry += 16;
        float old = Draw.opacity(Draw.opacity() * (HudLayout.boxBackground ? 1f : .45f));
        label(g, "Opacity", ix, ry);
        slider(g, "boxOpacity", ix + 52, ry + 1, w - 16 - 52 - 30, (HudLayout.boxOpacity - .05f) / .95f,
                f -> HudLayout.boxOpacity(.05f + .95f * (float) f));
        Draw.textRight(g, font, Math.round(HudLayout.boxOpacity * 100) + "%", x + w - 8, ry, Theme.muted());
        Draw.opacity(old);
    }

    private int barButton(GuiGraphicsExtractor g, int i, String[] labels, int[] ws, int x, int y, int h, boolean on, boolean enabled,
                          int mx, int my, IntConsumer click) {
        button(g, "bar" + i, x, y, ws[i], h, labels[i], on, enabled, mx, my, click);
        return x + ws[i] + 4;
    }

    // ── the presets menu ──

    private void drawPresetMenu(GuiGraphicsExtractor g, int mx, int my) {
        List<String> names = HudLayout.presets();
        String current = HudLayout.preset();
        List<String[]> items = new ArrayList<>();   // {key, label}
        for (String n : names) items.add(new String[]{"load:" + n, (n.equals(current) ? "\u2713 " : "   ") + n});
        if (names.isEmpty()) items.add(new String[]{"none", "No saved layouts yet"});
        items.add(new String[]{"-", ""});
        items.add(new String[]{"new", "Save as new\u2026"});
        if (!current.isEmpty()) {
            items.add(new String[]{"save", "Save changes to \"" + current + "\""});
            items.add(new String[]{"delete", "Delete \"" + current + "\""});
        }
        items.add(new String[]{"-", ""});
        items.add(new String[]{"copy", "Copy layout to clipboard"});
        items.add(new String[]{"paste", "Paste layout from clipboard"});
        int w = 0;
        for (String[] it : items) w = Math.max(w, font.width(it[1]));
        w = Math.max(150, w + 20);
        int h = 8;
        for (String[] it : items) h += it[0].equals("-") ? 5 : it[0].equals("new") && "preset".equals(field) ? 16 : 13;
        int x = Mth.clamp(presetAnchorX, 6, width - w - 6), y = height - BAR_H - 12 - h;
        Chrome.panel(g, x, y, w, h);
        hits.add(new Hit("menu", x, y, w, h, k -> { }));
        int ry = y + 4;
        for (String[] it : items) {
            if (it[0].equals("-")) { Draw.rect(g, x + 8, ry + 2, w - 16, 1, Theme.border()); ry += 5; continue; }
            if (it[0].equals("new") && "preset".equals(field)) {
                field(g, "preset", x + 6, ry + 1, w - 12, "");
                ry += 16;
                continue;
            }
            boolean enabled = !it[0].equals("none");
            boolean hot = enabled && mx >= x + 4 && mx < x + w - 4 && my >= ry && my < ry + 13;
            if (hot) Draw.roundedRect(g, x + 4, ry, w - 8, 13, 3, Draw.alpha(Theme.hover(), .7f));
            int colour = !enabled ? Theme.dim() : it[0].equals("delete") ? Theme.neg() : hot ? Theme.text() : Theme.muted();
            Draw.text(g, font, it[1], x + 10, ry + 3, colour);
            String key = it[0];
            if (enabled) hits.add(new Hit("menu:" + key, x + 4, ry, w - 8, 13, k -> presetAction(key)));
            ry += 13;
        }
    }

    private void presetAction(String key) {
        if (key.startsWith("load:")) {
            String name = key.substring(5);
            HudLayout.Snapshot was = HudLayout.capture();
            if (HudLayout.loadPreset(name)) { pushUndo(was); say("Loaded \"" + name + "\""); }
            presetMenu = false;
            UiSounds.toggled(true);
            return;
        }
        switch (key) {
            case "new" -> { field = "preset"; fieldText = ""; }
            case "save" -> { HudLayout.savePreset(HudLayout.preset()); say("Saved \"" + HudLayout.preset() + "\""); presetMenu = false; }
            case "delete" -> { String n = HudLayout.preset(); HudLayout.deletePreset(n); say("Deleted \"" + n + "\""); }
            case "copy" -> {
                minecraft.keyboardHandler.setClipboard(HudLayout.share(HudLayout.capture()));
                say("Layout copied: paste it to a friend");
                presetMenu = false;
            }
            case "paste" -> {
                HudLayout.Snapshot s = HudLayout.unshare(minecraft.keyboardHandler.getClipboard());
                if (s == null) say("The clipboard doesn't hold a Clover layout");
                else { change(() -> HudLayout.apply(s)); say("Layout pasted"); presetMenu = false; }
            }
            default -> { }
        }
        UiSounds.toggled(true);
    }

    private void say(String s) {
        toast = s;
        toastAt = System.currentTimeMillis();
    }

    private void drawToast(GuiGraphicsExtractor g) {
        long age = System.currentTimeMillis() - toastAt;
        if (toast.isEmpty() || age > 2_200) return;
        float a = age < 150 ? age / 150f : age > 1_800 ? 1f - (age - 1_800) / 400f : 1f;
        float old = Draw.opacity(a);
        int w = font.width(toast) + 16;
        Chrome.panel(g, (width - w) / 2, 8, w, 18, Theme.RADIUS, Theme.panel());
        Draw.textCentered(g, font, toast, width / 2, 13, Theme.text());
        Draw.opacity(old);
    }

    // ── small controls ──

    private void button(GuiGraphicsExtractor g, String key, int x, int y, int w, int h, String label, boolean on, boolean enabled,
                        int mx, int my, IntConsumer click) {
        Anim a = hovers.computeIfAbsent(key, k -> new Anim());
        boolean hot = enabled && mx >= x && mx < x + w && my >= y && my < y + h;
        a.to(hot ? 1f : 0f, Theme.EASE_FAST);
        float old = Draw.opacity(Draw.opacity() * (enabled ? 1f : .4f));
        Chrome.button(g, font, a, x, y, w, h, label, on);
        Draw.opacity(old);
        if (enabled) hits.add(new Hit(key, x, y, w, h, click));
    }

    private void slider(GuiGraphicsExtractor g, String key, int x, int y, int w, float frac, DoubleConsumer set) {
        frac = Mth.clamp(frac, 0f, 1f);
        Draw.roundedRect(g, x, y + 3, w, 3, 1, Theme.line());
        Draw.roundedRect(g, x, y + 3, Math.max(1, Math.round(w * frac)), 3, 1, Theme.accent());
        int kx = x + Math.round((w - 7) * frac);
        Draw.roundedRect(g, kx, y, 7, 9, 3, Theme.text());
        Draw.roundedRing(g, kx, y, 7, 9, 3, Theme.accent());
        hits.add(new Hit(key, x - 3, y - 2, w + 6, 13, k -> {
            begin();
            sliding = set;
            slideX = x; slideW = w;
            set.accept(Mth.clamp((pressMx - x) / w, 0, 1));
        }));
    }

    private void toggle(GuiGraphicsExtractor g, String key, int x, int y, boolean on, int mx, int my, Runnable flip) {
        Anim a = hovers.computeIfAbsent(key, k -> new Anim());
        float t = a.to(on ? 1f : 0f, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, 18, 9, 4, Draw.lerp(Theme.line(), Theme.accent(), t));
        Draw.roundedRect(g, x + 1 + Math.round(9 * t), y + 1, 7, 7, 3, Theme.text());
        hits.add(new Hit(key, x - 2, y - 2, 22, 13, k -> { flip.run(); UiSounds.toggled(!on); }));
    }

    private void field(GuiGraphicsExtractor g, String key, int x, int y, int w, String value) {
        boolean focused = key.equals(field);
        Draw.roundedRect(g, x, y, w, 12, 3, Theme.input());
        Draw.roundedRing(g, x, y, w, 12, 3, focused ? Theme.accent() : Theme.border());
        String shown = focused ? fieldText + ((System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "") : value;
        if (focused && fieldText.isEmpty() && key.equals("preset")) Draw.text(g, font, "Name, then Enter", x + 4, y + 2, Theme.dim());
        Draw.text(g, font, Draw.fit(font, shown, w - 6), x + 4, y + 2, focused ? Theme.text() : Theme.muted());
        hits.add(new Hit("field:" + key, x, y, w, 12, k -> {
            if (!key.equals(field)) { field = key; fieldText = key.equals("preset") ? "" : value; }
        }));
    }

    // ══ editing ══════════════════════════════════════════════════════════════

    /** Start a gesture: remember the layout, so its end can be undone in one step. */
    private void begin() {
        before = HudLayout.capture();
    }

    /** End a gesture: if the layout changed, its start goes on the undo stack. */
    private void commit() {
        if (before == null) return;
        if (!HudLayout.encode(before).equals(HudLayout.encode(HudLayout.capture()))) pushUndo(before);
        before = null;
    }

    private void change(Runnable r) {
        begin();
        r.run();
        commit();
    }

    private void pushUndo(HudLayout.Snapshot s) {
        undo.push(s);
        while (undo.size() > UNDO_MAX) undo.removeLast();
        redo.clear();
    }

    private void undo() {
        if (undo.isEmpty()) return;
        redo.push(HudLayout.capture());
        HudLayout.apply(undo.pop());
        say("Undone");
        UiSounds.toggled(false);
    }

    private void redo() {
        if (redo.isEmpty()) return;
        undo.push(HudLayout.capture());
        HudLayout.apply(redo.pop());
        say("Redone");
        UiSounds.toggled(true);
    }

    private void toggleSelect(String id) {
        if (selected.remove(id)) {
            if (id.equals(primary)) primary = selected.isEmpty() ? null : selected.getLast();
        } else {
            selected.add(id);
            primary = id;
        }
    }

    private int[] groupBounds() {
        int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
        for (String id : selected) {
            int[] b = bounds.get(id);
            if (b == null) continue;
            x0 = Math.min(x0, b[0]); y0 = Math.min(y0, b[1]);
            x1 = Math.max(x1, b[0] + b[2]); y1 = Math.max(y1, b[1] + b[3]);
        }
        if (x0 == Integer.MAX_VALUE) return new int[]{width / 2, height / 2, 1, 1};
        return new int[]{x0, y0, x1 - x0, y1 - y0};
    }

    private void place(String id, int x, int y) {
        int[] b = bounds.get(id);
        if (b == null) return;
        x = Mth.clamp(x, 0, Math.max(0, width - b[2]));
        y = Mth.clamp(y, 0, Math.max(0, height - b[3]));
        HudLayout.setPixels(id, x, y, b[2], b[3], width, height);
        b[0] = x; b[1] = y;
    }

    /** 0 left edges, 1 right edges, 2 tops, 3 bottoms, all to the group's outermost. */
    private void align(int side) {
        int[] gb = groupBounds();
        for (String id : selected) {
            int[] b = bounds.get(id);
            if (b == null) continue;
            switch (side) {
                case 0 -> place(id, gb[0], b[1]);
                case 1 -> place(id, gb[0] + gb[2] - b[2], b[1]);
                case 2 -> place(id, b[0], gb[1]);
                default -> place(id, b[0], gb[1] + gb[3] - b[3]);
            }
        }
    }

    /**
     * Equal gaps: 1 stacks them top to bottom, 0 spreads them left to right. The first and last
     * stay where they are and the rest share the space between; if they don't fit, they sit
     * the usual small gap apart from the first.
     */
    private void distribute(int axis) {
        List<String> ids = new ArrayList<>(selected.stream().filter(bounds::containsKey).toList());
        if (ids.size() < 2) return;
        int a = axis == 1 ? 1 : 0;
        ids.sort((p, q) -> Integer.compare(bounds.get(p)[a], bounds.get(q)[a]));
        int start = bounds.get(ids.getFirst())[a];
        int[] last = bounds.get(ids.getLast());
        int end = last[a] + last[a + 2];
        int sizes = 0;
        for (String id : ids) sizes += bounds.get(id)[a + 2];
        int gap = ids.size() > 1 ? (end - start - sizes) / (ids.size() - 1) : GAP;
        if (gap < GAP) gap = GAP;
        int pos = start;
        for (String id : ids) {
            int[] b = bounds.get(id);
            if (a == 1) place(id, b[0], pos); else place(id, pos, b[1]);
            pos += b[a + 2] + gap;
        }
    }

    private void nudge(int dx, int dy) {
        if (selected.isEmpty()) return;
        long now = System.currentTimeMillis();
        if (now - lastNudge > 700) pushUndo(HudLayout.capture());
        lastNudge = now;
        for (String id : selected) {
            int[] b = bounds.get(id);
            if (b != null) place(id, b[0] + dx, b[1] + dy);
        }
    }

    private void commitField() {
        if (field == null) return;
        String key = field, text = fieldText.trim();
        field = null;
        if (key.equals("preset")) {
            String name = HudLayout.presetName(text);
            if (!name.isEmpty()) { HudLayout.savePreset(name); say("Saved \"" + name + "\""); presetMenu = false; }
            return;
        }
        if (primary == null || !bounds.containsKey(primary) || text.isEmpty()) return;
        try {
            int v = Integer.parseInt(text);
            int[] b = bounds.get(primary);
            change(() -> place(primary, key.equals("x") ? v : b[0], key.equals("y") ? v : b[1]));
        } catch (NumberFormatException ignored) {
            // Not a number: the box goes back to showing where it is.
        }
    }

    private boolean hasShift() {
        return Minecraft.getInstance().hasShiftDown();
    }

    // ══ input ════════════════════════════════════════════════════════════════

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        double mx = event.x(), my = event.y();
        pressMx = mx; pressMy = my;
        Hit hit = null;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (mx >= h.x() && mx < h.x() + h.w() && my >= h.y() && my < h.y() + h.h()) { hit = h; break; }
        }
        // Typing ends with any click that is not on the box being typed in.
        if (field != null && (hit == null || !hit.key().equals("field:" + field))) commitField();
        if (presetMenu && (hit == null || !(hit.key().startsWith("menu") || hit.key().equals("bar5") || hit.key().startsWith("field:")))) presetMenu = false;
        if (boxMenu && (hit == null || !(hit.key().startsWith("menu") || hit.key().startsWith("box") || hit.key().equals("bar4")))) boxMenu = false;
        if (hit != null) {
            hit.click().accept(event.button());
            return true;
        }

        List<Map.Entry<String, int[]>> order = new ArrayList<>(bounds.entrySet());
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) for (int i = order.size() - 1; i >= 0; i--) {
            String id = order.get(i).getKey();
            int[] b = order.get(i).getValue();
            if (corner(id) && Math.abs(mx - b[0] - b[2] - 1) <= 5 && Math.abs(my - b[1] - b[3] - 1) <= 5) side = 0;
            else if (HudLayout.sideways(id) && my >= b[1] && my < b[1] + b[3] && mx >= b[0] - 6 && mx < b[0]) side = -1;
            else if (HudLayout.sideways(id) && my >= b[1] && my < b[1] + b[3] && mx >= b[0] + b[2] && mx < b[0] + b[2] + 6) side = 1;
            else continue;
            resizeFrom = b.clone();
            selected.clear();
            selected.add(id);
            primary = id;
            resizing = id;
            begin();
            return true;
        }
        for (int i = order.size() - 1; i >= 0; i--) {
            String id = order.get(i).getKey();
            int[] b = order.get(i).getValue();
            if (mx < b[0] || mx >= b[0] + b[2] || my < b[1] || my >= b[1] + b[3]) continue;
            if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) {
                change(() -> HudLayout.reset(id));
                UiSounds.toggled(false);
                return true;
            }
            if (event.hasShiftDown()) {
                toggleSelect(id);
                if (!selected.contains(id)) return true;
            } else if (!selected.contains(id)) {
                selected.clear();
                selected.add(id);
                primary = id;
            } else {
                primary = id;
            }
            dragging = id;
            grabX = (int) mx - b[0];
            grabY = (int) my - b[1];
            pressX = mx; pressY = my;
            pressShift = event.hasShiftDown();
            dragMoved = false;
            dragStart.clear();
            for (String s : selected) {
                int[] sb = bounds.get(s);
                if (sb != null) dragStart.put(s, sb.clone());
            }
            begin();
            return true;
        }
        // Empty space: let go of the selection.
        if (!event.hasShiftDown()) { selected.clear(); primary = null; }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (sliding != null) {
            sliding.accept(Mth.clamp((event.x() - slideX) / slideW, 0, 1));
            return true;
        }
        if (resizing != null) {
            int[] b = bounds.get(resizing);
            HudLayout.Renderer r = HudLayout.renderer(resizing);
            if (b == null || r == null) return true;
            if (side != 0) {
                pullSide(event.x());
                return true;
            }
            // The size whose corner is nearest the mouse. The top left stays where it is.
            int[] full = r.draw(null, font, 0, 0, true);
            double s = ((event.x() - b[0]) * full[0] + (event.y() - b[1]) * full[1]) / ((double) full[0] * full[0] + (double) full[1] * full[1]);
            HudLayout.setScale(resizing, (float) s);
            int[] size = HudLayout.size(resizing, font);
            HudLayout.setPixels(resizing, b[0], b[1], size[0], size[1], width, height);
            return true;
        }
        if (dragging == null) return super.mouseDragged(event, dx, dy);
        int[] start = dragStart.get(dragging);
        if (start == null) return true;
        if (!dragMoved) {
            if (Math.hypot(event.x() - pressX, event.y() - pressY) < 2) return true;
            dragMoved = true;
            UiSounds.toggled(true);
        }
        int px = (int) event.x() - grabX, py = (int) event.y() - grabY;
        Snap s;
        if (event.hasShiftDown()) s = new Snap(px, py, Integer.MIN_VALUE, Integer.MIN_VALUE, List.of());
        else {
            Map<String, int[]> others = new LinkedHashMap<>();
            bounds.forEach((id, b) -> { if (!selected.contains(id)) others.put(id, b); });
            s = snapFull(px, py, start[2], start[3], others, width, height, grid);
        }
        snapX = s.guideX(); snapY = s.guideY(); spacing = s.marks();
        // The whole group moves by the grabbed element's move, each kept on screen.
        int mvx = s.x() - start[0], mvy = s.y() - start[1];
        for (Map.Entry<String, int[]> e : dragStart.entrySet()) {
            int[] b0 = e.getValue();
            place(e.getKey(), b0[0] + mvx, b0[1] + mvy);
        }
        return true;
    }

    /** As many columns as bring the pulled side nearest the mouse. The other side stays where it is. */
    private void pullSide(double mx) {
        int[] from = resizeFrom;
        double want = side > 0 ? mx - from[0] : from[0] + from[2] - mx;
        int room = side > 0 ? width - from[0] : from[0] + from[2];
        int best = 1, widest = HudLayout.widest(resizing);
        double off = Double.MAX_VALUE;
        for (int n = 1; n <= widest; n++) {
            HudLayout.columns(resizing, n);
            int w = HudLayout.size(resizing, font)[0];
            if (n > 1 && w > room) break;
            if (Math.abs(w - want) < off) { off = Math.abs(w - want); best = n; }
        }
        HudLayout.columns(resizing, best);
        int[] size = HudLayout.size(resizing, font);
        HudLayout.setPixels(resizing, side > 0 ? from[0] : Math.max(0, from[0] + from[2] - size[0]), from[1], size[0], size[1], width, height);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (sliding != null) {
            sliding = null;
            commit();
            return true;
        }
        if (resizing != null) {
            resizing = null;
            commit();
            return true;
        }
        if (dragging != null) {
            if (dragMoved) {
                long now = System.nanoTime();
                for (String id : dragStart.keySet()) dropped.put(id, now);
                UiSounds.toggled(false);
                commit();
            } else {
                before = null;
                // A plain click on one of a group, without moving: just that one.
                if (!pressShift && selected.size() > 1) { selected.clear(); selected.add(dragging); primary = dragging; }
            }
            dragging = null;
            dragMoved = false;
            snapX = snapY = Integer.MIN_VALUE;
            spacing = List.of();
        }
        return super.mouseReleased(event);
    }

    /** The wheel: over the list it scrolls; over an element, a tenth bigger or smaller a notch. */
    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (listBox[2] > 0 && mx >= listBox[0] && mx < listBox[0] + listBox[2] && my >= listBox[1] && my < listBox[1] + listBox[3]) {
            listScroll = Mth.clamp(listScroll - (int) Math.round(dy * 14), 0, listMax);
            return true;
        }
        // Over the card, the toolbar or a menu, the wheel does nothing to what is behind them.
        for (Hit h : hits) if (mx >= h.x() && mx < h.x() + h.w() && my >= h.y() && my < h.y() + h.h()) return true;
        List<Map.Entry<String, int[]>> order = new ArrayList<>(bounds.entrySet());
        for (int i = order.size() - 1; i >= 0; i--) {
            int[] b = order.get(i).getValue();
            if (mx < b[0] || mx >= b[0] + b[2] || my < b[1] || my >= b[1] + b[3]) continue;
            String id = order.get(i).getKey();
            long now = System.currentTimeMillis();
            if (now - lastScroll > 700) pushUndo(HudLayout.capture());
            lastScroll = now;
            // Over a selected group, the whole group grows or shrinks together.
            Set<String> targets = selected.contains(id) ? selected : Set.of(id);
            for (String t : targets) HudLayout.setScale(t, HudLayout.scale(t) + (dy > 0 ? 0.1f : -0.1f));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (field == null) return super.charTyped(event);
        String s = event.codepointAsString();
        if (field.equals("preset")) {
            if (fieldText.length() < 24 && (s.equals(" ") || !HudLayout.presetName(s).isEmpty())) fieldText += s;
        } else if (s.matches("[0-9-]") && fieldText.length() < 5) fieldText += s;
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        int key = event.key();
        if (field != null) {
            switch (key) {
                case InputConstants.KEY_ESCAPE -> field = null;                                   // escape: leave the box, keep the old value
                case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> commitField();                             // enter
                case InputConstants.KEY_BACKSPACE -> { if (!fieldText.isEmpty()) fieldText = fieldText.substring(0, fieldText.length() - 1); }
                default -> { }
            }
            return true;
        }
        boolean ctrl = event.hasControlDown(), shift = event.hasShiftDown();
        if (key == InputConstants.KEY_ESCAPE) {                                                   // escape: the menu first, then back
            if (presetMenu) { presetMenu = false; return true; }
            if (boxMenu) { boxMenu = false; return true; }
            minecraft.gui.setScreen(parent);
            return true;
        }
        if (ctrl && key == InputConstants.KEY_Z) { if (shift) redo(); else undo(); return true; }        // Z
        if (ctrl && key == InputConstants.KEY_Y) { redo(); return true; }                                // Y
        if (ctrl && key == InputConstants.KEY_A) {                                                       // A: everything shown
            selected.clear();
            selected.addAll(bounds.keySet());
            primary = selected.isEmpty() ? null : selected.getLast();
            return true;
        }
        int step = shift ? 10 : 1;
        switch (key) {
            case InputConstants.KEY_RIGHT -> { nudge(step, 0); return true; }
            case InputConstants.KEY_LEFT -> { nudge(-step, 0); return true; }
            case InputConstants.KEY_DOWN -> { nudge(0, step); return true; }
            case InputConstants.KEY_UP -> { nudge(0, -step); return true; }
            default -> { }
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    // ══ snapping ═════════════════════════════════════════════════════════════

    /** A snapped position, the guide lines to draw (MIN_VALUE for none) and equal-spacing marks {x1, y1, x2, y2}. */
    record Snap(int x, int y, int guideX, int guideY, List<int[]> marks) { }

    /** A place an edge could snap to: {@code line} is where my edge at {@code mine} would sit. */
    private record Cand(int line, int mine, boolean guide, List<int[]> marks) { }

    /**
     * Snap, kept for dragging from chat: the screen's centre lines and every other readout's
     * edges, centre and flush sides.
     *
     * @return {x, y, guide x, guide y}, a guide being MIN_VALUE when that axis did not snap
     */
    static int[] snap(String dragging, int px, int py, int w, int h, Map<String, int[]> others, int width, int height) {
        Map<String, int[]> rest = new LinkedHashMap<>(others);
        rest.remove(dragging);
        Snap s = snapFull(px, py, w, h, rest, width, height, 0);
        return new int[]{s.x(), s.y(), s.guideX(), s.guideY()};
    }

    /**
     * Snap a box at (px, py), w by h: to the screen's centre lines; to every other element's
     * edges and centre, or flush beside it; to the same gap as two other elements already
     * have between them (equal spacing); and, on an axis nothing caught, to the grid.
     */
    static Snap snapFull(int px, int py, int w, int h, Map<String, int[]> others, int width, int height, int grid) {
        List<int[]> rest = new ArrayList<>(others.values());
        int[] me = {px, py, w, h};
        Cand bx = best(0, me, rest, width, height), by = best(1, me, rest, width, height);
        int gx = Integer.MIN_VALUE, gy = Integer.MIN_VALUE;
        List<int[]> marks = new ArrayList<>();
        if (bx != null) { px = bx.line() - bx.mine(); if (bx.guide()) gx = bx.line(); marks.addAll(bx.marks()); }
        else if (grid > 0) px = Math.round(px / (float) grid) * grid;
        if (by != null) { py = by.line() - by.mine(); if (by.guide()) gy = by.line(); marks.addAll(by.marks()); }
        else if (grid > 0) py = Math.round(py / (float) grid) * grid;
        return new Snap(px, py, gx, gy, marks);
    }

    /** The nearest snap on one axis (0 across, 1 down) within SNAP pixels, or null. */
    private static Cand best(int a, int[] me, List<int[]> rest, int width, int height) {
        int pos = me[a], len = me[a + 2];
        List<Cand> cands = new ArrayList<>();
        cands.add(new Cand((a == 0 ? width : height) / 2, len / 2, true, List.of()));
        for (int[] o : rest) {
            for (int line : new int[]{o[a], o[a] + o[a + 2], o[a] + o[a + 2] / 2})
                for (int mine : new int[]{0, len, len / 2}) cands.add(new Cand(line, mine, true, List.of()));
            cands.add(new Cand(o[a] + o[a + 2] + GAP, 0, true, List.of()));    // flush after it
            cands.add(new Cand(o[a] - GAP, len, true, List.of()));             // flush before it
        }
        spacingCands(a, me, rest, cands);
        Cand best = null;
        int bestD = SNAP + 1;
        for (Cand c : cands) {
            int d = Math.abs(pos + c.mine() - c.line());
            if (d < bestD) { bestD = d; best = c; }
        }
        return best;
    }

    /**
     * Equal spacing on one axis: among the elements that line up with mine across the other
     * axis, every gap two of them already have is offered on either side of each, and the
     * exact middle between two with room for me.
     */
    private static void spacingCands(int a, int[] me, List<int[]> rest, List<Cand> out) {
        int b = 1 - a;
        List<int[]> row = new ArrayList<>();
        for (int[] o : rest) if (overlap(o[b], o[b + 2], me[b], me[b + 2])) row.add(o);
        if (row.size() < 1) return;
        // Gaps that already exist between pairs lined up with each other.
        // One example per gap size: the same gap twice offers nothing new, and checking every
        // pair against every pair on each mouse move was the slow part.
        Map<Integer, int[]> bySize = new LinkedHashMap<>();   // gap -> {gap, from, to, cross}
        for (int[] p : row) for (int[] q : row) {
            if (p == q || !overlap(p[b], p[b + 2], q[b], q[b + 2])) continue;
            int gap = q[a] - (p[a] + p[a + 2]);
            if (gap <= 0 || gap > 160) continue;
            int cross = (Math.max(p[b], q[b]) + Math.min(p[b] + p[b + 2], q[b] + q[b + 2])) / 2;
            bySize.putIfAbsent(gap, new int[]{gap, p[a] + p[a + 2], q[a], cross});
        }
        List<int[]> gaps = new ArrayList<>(bySize.values());
        int myCross = me[b] + me[b + 2] / 2;
        for (int[] n : row) {
            int cross = (Math.max(n[b], me[b]) + Math.min(n[b] + n[b + 2], me[b] + me[b + 2])) / 2;
            for (int[] gp : gaps) {
                int after = n[a] + n[a + 2] + gp[0];
                out.add(new Cand(after, 0, false, List.of(mark(a, n[a] + n[a + 2], after, cross), mark(a, gp[1], gp[2], gp[3]))));
                int beforeEdge = n[a] - gp[0];
                out.add(new Cand(beforeEdge, me[a + 2], false, List.of(mark(a, beforeEdge, n[a], cross), mark(a, gp[1], gp[2], gp[3]))));
            }
        }
        // Centred between two with room.
        for (int[] p : row) for (int[] q : row) {
            int lo = p[a] + p[a + 2], hi = q[a];
            if (p == q || hi - lo <= me[a + 2]) continue;
            int at = (lo + hi - me[a + 2]) / 2;
            out.add(new Cand(at, 0, false, List.of(mark(a, lo, at, myCross), mark(a, at + me[a + 2], hi, myCross))));
        }
    }

    private static boolean overlap(int s1, int l1, int s2, int l2) {
        return s1 < s2 + l2 && s2 < s1 + l1;
    }

    /** A spacing mark from {@code from} to {@code to} along axis a, at {@code cross} on the other. */
    private static int[] mark(int a, int from, int to, int cross) {
        return a == 0 ? new int[]{from, cross, to, cross} : new int[]{cross, from, cross, to};
    }
}
