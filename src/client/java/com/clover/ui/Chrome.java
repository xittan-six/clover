package com.clover.ui;

import net.minecraft.resources.Identifier;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The parts every Clover screen is built from, drawn one way.
 *
 * Each screen used to paint its own panel, scrim, title and search box, and each had
 * drifted: different radii, a border here and none there, a scrim at .30 on one page and
 * .78 on the next. These are the shared versions. Every colour comes from {@link Theme},
 * so a palette change restyles all of them together, and the palette's {@link
 * Palette.Motif} is drawn here so it appears on every panel without a screen asking.
 */
public final class Chrome {

    private Chrome() {
    }

    // ── opening and closing ───────────────────────────────────────────────────

    /**
     * A screen's entrance and exit: a short rise and settle from 96.5% scale with a fade,
     * and a quicker, quieter fade on the way out. Drives {@link Draw#opacity} for the length
     * of the screen's render, so every shape, label and icon fades together.
     */
    public static final class Transition {
        private long openedAt;
        private long closingAt = -1;
        private float shownFade = 1f;
        private float prevOpacity;
        private boolean prevFlat, pushed;

        /** {@code animate} false starts settled: moving between pages of one menu should not re-enter. */
        public Transition(boolean animate) {
            openedAt = animate ? System.nanoTime() : System.nanoTime() - 10_000_000_000L;
        }

        public Transition() {
            this(true);
        }

        /** Run the entrance again, for a screen that is shown anew. */
        public void restart() {
            openedAt = System.nanoTime();
            closingAt = -1;
        }

        public float value() {
            float open = Anim.outQuint(Anim.since(openedAt, Theme.OPEN_MS));
            if (closingAt < 0) return open;
            return Math.min(open, 1f - Anim.outCubic(Anim.since(closingAt, Theme.CLOSE_MS)));
        }

        public boolean closing() {
            return closingAt >= 0;
        }

        /** Start leaving. True if this call started it, so the caller defers the real close. */
        public boolean close() {
            if (closingAt >= 0) return false;
            if (Theme.motionScale() <= 0f) return false;
            closingAt = System.nanoTime();
            return true;
        }

        /** Whether the exit has finished and the screen can go. */
        public boolean done() {
            return closingAt >= 0 && Anim.since(closingAt, Theme.CLOSE_MS) >= 1f;
        }

        /** Begin drawing: scale about the panel's centre, fade, flat text. Pair with {@link #end}. */
        public void begin(GuiGraphicsExtractor g, float cx, float cy) {
            float v = value();
            shownFade = v;
            prevOpacity = Draw.opacity(v);
            prevFlat = Draw.flat(true);
            pushed = v < .999f;
            if (pushed) {
                float s = .965f + .035f * v;
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(cx, cy + (1f - v) * (closing() ? 3f : 6f));
                pose.scale(s, s);
                pose.translate(-cx, -cy);
            }
        }

        public void end(GuiGraphicsExtractor g) {
            if (pushed) g.pose().popMatrix();
            pushed = false;
            Draw.opacity(prevOpacity);
            Draw.flat(prevFlat);
        }

        /** The fade being drawn this frame, for the parts drawn outside begin/end (the scrim). */
        public float fade() {
            return shownFade;
        }
    }

    // ── the ground ────────────────────────────────────────────────────────────

    /**
     * The wash over the game. Darker at the top and foot than the middle, so the panel sits
     * in a pool of light rather than on a flat grey sheet. {@code amount} fades it in.
     */
    public static void backdrop(GuiGraphicsExtractor g, int w, int h, float amount) {
        if (amount <= .01f) return;
        float old = Draw.opacity(1f);
        int scrim = Theme.scrim();
        float a = ((scrim >>> 24) / 255f) * amount;
        int c = scrim | 0xFF000000;
        int band = Math.max(1, h / 3);
        Draw.gradient(g, 0, 0, w, band, 0, Draw.alpha(c, a * .55f), Draw.alpha(c, a * .30f), true);
        Draw.rect(g, 0, band, w, h - band * 2, Draw.alpha(c, a * .30f));
        Draw.gradient(g, 0, h - band, w, band, 0, Draw.alpha(c, a * .30f), Draw.alpha(c, a * .60f), true);
        Draw.opacity(old);
    }

    /** A floating pane of glass: see the general form below. */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        panel(g, x, y, w, h, Theme.RADIUS_LG, Theme.panel());
    }

    /**
     * A pane of glass over the blurred game: a tint that deepens away from the light, a sheen
     * across the top, two faint inner rims where thick glass would bend what is behind it, and
     * an edge that is bright where the light lands (top left) and catches the theme's colour
     * where it leaves (bottom right).
     */
    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, int fill) {
        Draw.shadow(g, x, y, w, h, radius, 1f);
        float solid = (fill >>> 24) / 255f;
        Draw.diagonal(g, ShapeRenderState.Kind.ROUNDED, x, y, w, h, radius,
                Draw.alpha(Draw.lerp(fill, Theme.accent2() | 0xFF000000, .16f), solid), fill);
        Draw.gradient(g, x, y, w, Math.min(h, 64), radius, Draw.alpha(Theme.text(), .055f), Draw.alpha(Theme.text(), 0f), true);
        rim(g, x, y, w, h, radius, 1f);
        if (w > radius * 2 && h > radius * 2) {
            Draw.roundedRing(g, x + 1, y + 1, w - 2, h - 2, radius - 1, Draw.alpha(Theme.text(), .05f));
            // A fine rule of the theme's trim set just inside the edge, like gilding on a frame.
            Draw.diagonal(g, ShapeRenderState.Kind.RING, x + 3, y + 3, w - 6, h - 6, radius - 3,
                    Draw.alpha(Theme.crown(), .34f), Draw.alpha(Theme.crown(), .10f));
        }
    }

    /** The lit edge of a pane, {@code amount} strong. */
    private static void rim(GuiGraphicsExtractor g, int x, int y, int w, int h, int radius, float amount) {
        Draw.roundedRing(g, x, y, w, h, radius, Draw.alpha(Theme.line(), .55f * amount));
        Draw.diagonal(g, ShapeRenderState.Kind.RING, x, y, w, h, radius, Draw.alpha(Theme.text(), .42f * amount), Draw.alpha(Theme.text(), 0f));
        Draw.diagonal(g, ShapeRenderState.Kind.RING, x, y, w, h, radius, Draw.alpha(Theme.accent(), 0f), Draw.alpha(Theme.accent(), .38f * amount));
    }

    /** The soft light a pane catches under the cursor. Drawn over the pane and under what is on it. */
    public static void cursorLight(GuiGraphicsExtractor g, int x, int y, int w, int h, int mx, int my) {
        if (!Theme.cursorLight() || !contains(x - 60, y - 60, w + 120, h + 120, mx, my)) return;
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        try { Mesh.light(g, mx, my, 110, Draw.alpha(Draw.lerp(Theme.accent(), Theme.text(), .4f), .13f)); }
        finally { g.disableScissor(); }
    }

    /** The theme's crest, large and faint in a pane's bottom corner, like a watermark in the glass. */
    public static void watermark(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        int size = Math.min(150, h / 2);
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        float before = Draw.opacity(Draw.opacity() * .07f);
        try { Crest.emblem(g, Theme.palette(), x + w - size * .28f, y + h - size * .26f, size / 2f); }
        finally {
            Draw.opacity(before);
            g.disableScissor();
        }
    }

    /** A card inside a panel: a thinner, denser pane with no shadow of its own. */
    public static void card(GuiGraphicsExtractor g, int x, int y, int w, int h, float hover) {
        Draw.diagonal(g, ShapeRenderState.Kind.ROUNDED, x, y, w, h, Theme.RADIUS,
                Draw.lerp(Theme.card(), Theme.cardHot(), hover), Draw.lerp(Draw.alpha(Theme.raised(), .28f), Theme.card(), hover));
        Draw.roundedRing(g, x, y, w, h, Theme.RADIUS, Draw.lerp(Draw.alpha(Theme.line(), .5f), Theme.borderHot(), hover * .5f));
        Draw.diagonal(g, ShapeRenderState.Kind.RING, x, y, w, h, Theme.RADIUS,
                Draw.alpha(Theme.text(), .16f + .16f * hover), Draw.alpha(Theme.text(), 0f));
        if (hover > .01f) Draw.diagonal(g, ShapeRenderState.Kind.RING, x, y, w, h, Theme.RADIUS,
                Draw.alpha(Theme.accent(), 0f), Draw.alpha(Theme.accent(), .5f * hover));
    }

    // ── the palette's own ornament ────────────────────────────────────────────

    /** The theme's crest and scrollwork along a panel's top edge: see {@link Crest}. */
    public static void motif(GuiGraphicsExtractor g, int x, int y, int w, int radius) {
        Crest.edge(g, x + radius + 4, x + w - radius - 4, y);
    }

    /** A small cut stone in the theme's trim, for the start of a rule. */
    static void lozenge(GuiGraphicsExtractor g, float cx, float cy, float r, int colour) {
        Crest.lozenge(g, cx, cy, r, colour);
    }

    private static final int[] CLOVER_SIZES = {24, 48, 72, 96, 120};
    private static final Identifier[] CLOVERS = java.util.Arrays.stream(CLOVER_SIZES)
            .mapToObj(n -> Identifier.fromNamespaceAndPath("clover", "textures/gui/mascot/clover_" + n + ".png")).toArray(Identifier[]::new);

    /**
     * The four leaf clover, 24 x 24. Clover's own theme wears the painted one, from the five textures here;
     * every other theme makes it out of its own material: see {@link Crest}.
     */
    public static void mascot(GuiGraphicsExtractor g, int x, int y) {
        if (Theme.palette() == Palette.CLOVER) clover(g, x, y - 4, 24, 0xFFFFFFFF);
        else Crest.clover(g, x + 12, y + 7, 11.4f);
    }

    /** At {@code size} GUI units, from the smallest texture that covers it: a big one shrunk far looks rough. */
    private static void clover(GuiGraphicsExtractor g, int x, int y, int size, int tint) {
        int color = Draw.faded(tint), wanted = size * CloverFont.guiScale(), i = 0;
        if (color >>> 24 == 0) return;
        while (i < CLOVERS.length - 1 && CLOVER_SIZES[i] < wanted) i++;
        int n = CLOVER_SIZES[i];
        g.blit(RenderPipelines.GUI_TEXTURED, CLOVERS[i], x, y, 0f, 0f, size, size, n, n, n, n, color);
    }

    // ── text pieces ───────────────────────────────────────────────────────────

    /** A small capitalised label over a group in a sidebar. */
    public static void sectionLabel(GuiGraphicsExtractor g, Font font, String text, int x, int y) {
        Draw.leaf(g, x + 3, y + 3, 7, Draw.alpha(Theme.accent(), .85f));
        Draw.text(g, font, text, x + 10, y, Theme.label());
    }

    /**
     * A group heading in a list: bold title, a count in a pill, and a hairline running to
     * the right edge, so the eye can follow a section boundary across a grid of cards.
     */
    public static void heading(GuiGraphicsExtractor g, Font font, String title, int count, int x, int y, int w) {
        Draw.textBold(g, font, title, x, y, Theme.text());
        int after = x + Draw.boldWidth(font, title) + 6;
        if (count >= 0) after += pill(g, font, Integer.toString(count), after, y - 2, Theme.muted(), Draw.alpha(Theme.hover(), .7f)) + 6;
        rule(g, after, y + 4, x + w - after);
    }

    /** The hairline after a heading: a small stone in the theme's trim, then a line that fades away. */
    static void rule(GuiGraphicsExtractor g, int x, int y, int w) {
        if (w < 14) return;
        lozenge(g, x + 2.5f, y + .5f, 2.5f, Draw.alpha(Theme.crown(), .9f));
        Draw.gradient(g, x + 8, y, w - 8, 1, 0, Draw.alpha(Theme.crown(), .45f), Draw.alpha(Theme.muted(), .06f), false);
    }

    /** Small text in a rounded pill. Returns the pill's width. */
    public static int pill(GuiGraphicsExtractor g, Font font, String text, int x, int y, int fg, int bg) {
        int w = font.width(text) + 8;
        Draw.roundedRect(g, x, y, w, 12, 4, bg);
        Draw.text(g, font, text, x + 4, y + 2, fg);
        return w;
    }

    public static int pillWidth(Font font, String text) {
        return font.width(text) + 8;
    }

    // ── controls ──────────────────────────────────────────────────────────────

    /**
     * A search field: recessed, a rim that lights to the accent with text in it and a halo
     * while focused, a magnifier, the query or a placeholder, a caret and a clear cross.
     */
    public static void search(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String query,
                              String placeholder, float focus, float hover, Draw.Caret caret, boolean caretOn) {
        boolean typed = !query.isEmpty();
        Draw.glow(g, x, y, w, h, Theme.RADIUS, Theme.accent(), focus * (typed ? 1f : .55f));
        Draw.roundedRect(g, x, y, w, h, Theme.RADIUS, Draw.lerp(Theme.input(), Theme.raised(), .25f * hover));
        Draw.roundedRing(g, x, y, w, h, Theme.RADIUS, Draw.lerp(Draw.lerp(Theme.border(), Theme.borderHot(), hover),
                Theme.accent(), typed ? .85f : .45f * focus));
        int ty = y + (h - 8) / 2;
        MenuIcons.search(g, x + 6, y + (h - 12) / 2, typed ? Theme.accent() : Draw.lerp(Theme.dim(), Theme.muted(), hover));
        int textX = x + 22, room = w - 22 - (typed ? 16 : 6);
        String shown = typed ? query : placeholder;
        int start = 0;
        if (typed) while (start < shown.length() && font.width(shown.substring(start)) > room) start++;
        String visible = typed ? shown.substring(start) : Draw.fit(font, shown, room);
        Draw.text(g, font, visible, textX, ty, typed ? Theme.text() : Theme.dim());
        if (caretOn && caret != null && caret.on(query, query.length())) {
            int cx = textX + (typed ? font.width(visible) + 1 : 0);
            Draw.rect(g, cx, ty - 1, 1, 10, Theme.accent());
        }
        if (typed) Draw.cross(g, x + w - 9, y + h / 2, Theme.muted());
    }

    /**
     * A button. {@code primary} fills it with the accent gradient and letters it in the
     * ground; otherwise it is a raised neutral with a rim. The label does not scale with the
     * press (bitmap text blurs), it nudges down a unit instead.
     */
    public static void button(GuiGraphicsExtractor g, Font font, Anim hover, int x, int y, int w, int h,
                              String label, boolean primary) {
        float a = hover.value();
        if (primary) {
            Btn.draw(g, hover, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .0f), Draw.alpha(Theme.accent(), 0f),
                    Theme.accent(), 1f);
            Draw.gradient(g, x, y, w, h, Theme.RADIUS_SM, Draw.lerp(Theme.accent(), Theme.text(), .12f * a),
                    Draw.lerp(Theme.accent2(), Theme.text(), .12f * a), false);
            Draw.rect(g, x + Theme.RADIUS_SM, y + 1, w - Theme.RADIUS_SM * 2, 1, Draw.alpha(Theme.text(), .25f));
            Draw.textCentered(g, font, Draw.fit(font, label, w - 10), x + w / 2, y + (h - 8) / 2 + Btn.nudge(a), Theme.onAccent());
        } else {
            Btn.draw(g, hover, x, y, w, h, Theme.RADIUS_SM, Theme.raised(), Theme.hover(), Theme.accent(), .5f);
            Draw.roundedRing(g, x, y, w, h, Theme.RADIUS_SM, Draw.lerp(Theme.border(), Theme.borderHot(), a));
            Draw.textCentered(g, font, Draw.fit(font, label, w - 10), x + w / 2, y + (h - 8) / 2 + Btn.nudge(a),
                    Draw.lerp(Theme.muted(), Theme.text(), a));
        }
    }

    /** An icon in a small rounded tile: lit with the accent when {@code on}, quiet when not. */
    public static void iconTile(GuiGraphicsExtractor g, int icon, int x, int y, int size, float on, float hover) {
        int rest = Draw.lerp(Theme.input(), Theme.hover(), hover * .6f);
        Draw.roundedRect(g, x, y, size, size, Theme.RADIUS_SM, rest);
        if (on > .01f) Draw.gradient(g, x, y, size, size, Theme.RADIUS_SM,
                Draw.alpha(Theme.accent(), .9f * on), Draw.alpha(Theme.accent2(), .9f * on), true);
        int ic = Draw.lerp(Draw.lerp(Theme.muted(), Theme.text(), hover), Theme.onAccent(), on);
        MenuIcons.icon(g, icon, x + (size - 12) / 2, y + (size - 12) / 2, ic);
    }

    // ── tooltips ──────────────────────────────────────────────────────────────

    /**
     * A themed tooltip. Vanilla's wears its own purple frame whatever the palette, so the
     * menu's hints are drawn here instead: offered by whatever is hovered during the frame,
     * shown after a short dwell so sweeping the cursor across a grid does not strobe them,
     * and faded in. One per screen; nothing is allocated until a different text is offered.
     */
    public static final class Tip {
        private static final long DWELL_MS = 450;
        private Object key;
        private String text = "";
        private Object offered;
        private String offeredText;
        private long since;
        private final Anim fade = new Anim(0f);
        private java.util.List<String> lines = java.util.List.of();
        private int linesWidth = -1;
        private String linesText;

        /** Called during render by whatever is under the cursor. {@code key} identifies it. */
        public void offer(Object key, String text) {
            if (text == null || text.isBlank()) return;
            offered = key;
            offeredText = text;
        }

        /** Draw the hint offered this frame, once it has been hovered for the dwell; call last, after everything it covers. */
        public void draw(GuiGraphicsExtractor g, Font font, int mx, int my, int screenW, int screenH) {
            long now = System.currentTimeMillis();
            if (offered == null) {
                key = null;
            } else if (!offered.equals(key)) {
                key = offered;
                since = now;
            }
            if (offered != null) text = offeredText;
            boolean show = key != null && now - since >= DWELL_MS;
            float a = fade.to(show ? 1f : 0f, show ? 18f : 30f);
            offered = null;
            if (a < .02f || text.isEmpty()) return;
            int maxW = Math.min(220, screenW - 16);
            if (!text.equals(linesText) || linesWidth != maxW) {
                lines = Draw.wrap(font, text, maxW - 12, 6);
                linesText = text;
                linesWidth = maxW;
            }
            int w = 0;
            for (String l : lines) w = Math.max(w, font.width(l));
            w += 12;
            int h = lines.size() * 10 + 8;
            int x = Math.min(mx + 10, screenW - w - 4), y = my + 14;
            if (y + h > screenH - 4) y = my - h - 6;
            g.nextStratum();
            float old = Draw.opacity(Draw.opacity() * a);
            Draw.shadow(g, x, y, w, h, Theme.RADIUS_SM, .8f);
            Draw.box(g, x, y, w, h, Theme.RADIUS_SM, Draw.lerp(Theme.surface(), Theme.bg(), .2f), Theme.borderHot());
            Draw.rect(g, x + 1, y + 3, 1, h - 6, Theme.accent());
            int ly = y + 5;
            for (String l : lines) {
                Draw.text(g, font, l, x + 6, ly, Theme.text());
                ly += 10;
            }
            Draw.opacity(old);
        }
    }

    public static boolean contains(int x, int y, int w, int h, double px, double py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
