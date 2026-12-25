package com.clover.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.Properties;

/**
 * Where the menu panel sits and how big it is, and the dragging that changes both.
 *
 * The rectangle is static and shared: the browser, a module's settings page and anything
 * else drawn as "the panel" read the same four numbers, so moving the menu on one page
 * does not snap it back when you open the next. Until the player drags or resizes
 * something it is unset and every getter falls through to {@link Theme}'s centred
 * default, which keeps a fresh install - and a window that is resized afterwards - exactly
 * as it was before this existed.
 *
 * Every getter clamps against the screen it is asked about. A rectangle saved on a big
 * monitor and loaded on a laptop, or a GUI scale raised after the fact, can therefore
 * never leave the panel off-screen or the header out of reach.
 *
 * Each screen owns one instance for the part that is per-gesture (what is being dragged,
 * where it was grabbed, how lit the grip is); the rectangle itself is not per-instance.
 */
public final class MenuFrame {

    /** Smallest the panel may be made. Below this the sidebar footer and the rows stop fitting. */
    public static final int MIN_W = 480, MIN_H = 300;

    /** Game left showing on every side, so the panel can always be grabbed and never sits flush. */
    private static final int EDGE = 4;

    private static final int LEFT = 1, RIGHT = 2, TOP = 4, BOTTOM = 8, MOVE = 16;

    /** Grab band: this far outside the border, and a sliver inside it so a missed pixel still lands. */
    private static final int OUT = 6, IN = 2;
    /** Corners take a bigger box than edges, inwards too: that is where the grip is drawn. */
    private static final int CORNER_W = 16, CORNER_H = 12;
    /** Height of the strip along the top that moves the panel, for callers that do not say otherwise. */
    public static final int HEADER_GRAB = 29;

    private static boolean custom;
    private static int cx, cy, cw, ch;

    // ── the rectangle ─────────────────────────────────────────────────────────

    public static int minW(int screenW) { return Math.min(MIN_W, Math.max(120, screenW - EDGE * 2)); }
    public static int minH(int screenH) { return Math.min(MIN_H, Math.max(100, screenH - EDGE * 2)); }
    public static int maxW(int screenW) { return Math.max(minW(screenW), screenW - EDGE * 2); }
    public static int maxH(int screenH) { return Math.max(minH(screenH), screenH - EDGE * 2); }

    public static int w(int screenW) { return custom ? clamp(cw, minW(screenW), maxW(screenW)) : Theme.panelW(screenW); }
    public static int h(int screenH) { return custom ? clamp(ch, minH(screenH), maxH(screenH)) : Theme.panelH(screenH); }
    public static int x(int screenW) { return custom ? clamp(cx, EDGE, screenW - w(screenW) - EDGE) : Theme.panelX(screenW); }
    public static int y(int screenH) { return custom ? clamp(cy, EDGE, screenH - h(screenH) - EDGE) : Theme.panelY(screenH); }

    /** Back to the centred default, for good: the next save drops the stored rectangle. */
    public static void reset() { custom = false; }

    public static boolean isCustom() { return custom; }

    /** Not Math.clamp, which throws when the bounds cross - and on a tiny window they can. */
    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    // ── saved with the rest of the config ─────────────────────────────────────

    public static void load(Properties p) {
        custom = false;
        String v = p.getProperty("menuFrame");
        if (v == null) return;
        String[] s = v.split(",");
        if (s.length != 4) return;
        try {
            int x = Integer.parseInt(s[0].trim()), y = Integer.parseInt(s[1].trim());
            int w = Integer.parseInt(s[2].trim()), h = Integer.parseInt(s[3].trim());
            // A hand-edited or corrupt value falls back to the default rather than a sliver.
            if (w < 200 || h < 150 || w > 10000 || h > 10000) return;
            cx = x; cy = y; cw = w; ch = h;
            custom = true;
        } catch (NumberFormatException keepDefault) { }
    }

    public static void save(Properties p) {
        if (custom) p.setProperty("menuFrame", cx + "," + cy + "," + cw + "," + ch);
    }

    // ── one gesture ───────────────────────────────────────────────────────────

    private int mode;
    private int startMx, startMy, startX, startY, startW, startH;
    private final Anim glow = new Anim(), grip = new Anim();

    public boolean active() { return mode != 0; }

    /** Which edges the point is on, as a mask; the corners are bigger than the edges. */
    private static int edgesAt(int mx, int my, int px, int py, int pw, int ph) {
        if (mx < px - OUT || mx >= px + pw + OUT || my < py - OUT || my >= py + ph + OUT) return 0;
        int e = 0;
        if (mx < px + IN) e |= LEFT;
        if (mx >= px + pw - IN) e |= RIGHT;
        if (my < py + IN) e |= TOP;
        if (my >= py + ph - IN) e |= BOTTOM;
        boolean cl = mx < px + CORNER_W, cr = mx >= px + pw - CORNER_W;
        boolean ct = my < py + CORNER_H, cb = my >= py + ph - CORNER_H;
        if (cl && ct) e |= LEFT | TOP;
        if (cr && ct) e |= RIGHT | TOP;
        if (cl && cb) e |= LEFT | BOTTOM;
        if (cr && cb) e |= RIGHT | BOTTOM;
        return e;
    }

    /**
     * A left press. True when it started a move or a resize (or reset the frame), in which
     * case the caller must not treat it as a click on anything underneath.
     *
     * @param headerH how tall the strip along the top that moves the panel is, measured from
     *                {@code py}; 0 leaves only the edges live. The caller shortens it to
     *                keep a control that lives in the header clickable.
     */
    public boolean press(int mx, int my, boolean doubleClick, int screenW, int screenH, int headerH) {
        int px = x(screenW), py = y(screenH), pw = w(screenW), ph = h(screenH);
        int edges = edgesAt(mx, my, px, py, pw, ph);
        boolean header = edges == 0 && headerH > 0 && mx >= px && mx < px + pw && my >= py && my < py + headerH;
        if (edges == 0 && !header) return false;
        // Double-click the header, or the corner grip, to put it back.
        if (doubleClick && (header || edges == (RIGHT | BOTTOM))) {
            reset();
            mode = 0;
            return true;
        }
        mode = edges != 0 ? edges : MOVE;
        startMx = mx; startMy = my;
        startX = px; startY = py; startW = pw; startH = ph;
        return true;
    }

    /** True while a gesture is running, so the caller can swallow the drag. */
    public boolean drag(int mx, int my, int screenW, int screenH) {
        if (mode == 0) return false;
        int dx = mx - startMx, dy = my - startMy;
        // A click with no travel must not freeze a centred default into a pinned rectangle.
        if (!custom && dx == 0 && dy == 0) return true;
        if (mode == MOVE) {
            cx = clamp(startX + dx, EDGE, screenW - startW - EDGE);
            cy = clamp(startY + dy, EDGE, screenH - startH - EDGE);
            cw = startW; ch = startH;
        } else {
            int minW = minW(screenW), minH = minH(screenH);
            int l = startX, t = startY, r = startX + startW, b = startY + startH;
            // The moving edge is held between the screen and the opposite edge less the minimum,
            // so the far side never moves while the near one is dragged.
            if ((mode & LEFT) != 0) l = clamp(startX + dx, EDGE, r - minW);
            if ((mode & RIGHT) != 0) r = clamp(startX + startW + dx, l + minW, screenW - EDGE);
            if ((mode & TOP) != 0) t = clamp(startY + dy, EDGE, b - minH);
            if ((mode & BOTTOM) != 0) b = clamp(startY + startH + dy, t + minH, screenH - EDGE);
            cx = l; cy = t; cw = r - l; ch = b - t;
        }
        custom = true;
        return true;
    }

    public boolean release() {
        boolean was = mode != 0;
        mode = 0;
        return was;
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    /**
     * The grip in the bottom-right corner, and the edge the cursor is on.
     *
     * Goo, not chrome: six round drops in a triangle that sit dim until you reach for them
     * and then fill with the palette's accent, and a slim bar of the same accent on the edge
     * about to move. Drawn on its own stratum so it lands above the list and the scrollbar.
     */
    public void draw(GuiGraphicsExtractor g, Font font, int screenW, int screenH, int mx, int my) {
        int px = x(screenW), py = y(screenH), pw = w(screenW), ph = h(screenH);
        int hot = mode != 0 ? mode : edgesAt(mx, my, px, py, pw, ph);
        boolean corner = (hot & (RIGHT | BOTTOM)) == (RIGHT | BOTTOM);
        float a = glow.to(hot != 0 ? 1f : 0f, Theme.EASE_FAST);
        float gr = grip.to(corner ? 1f : 0f, Theme.EASE_FAST);
        int accent = Theme.accent();

        g.nextStratum();

        if (mode == MOVE) {
            // Carrying the whole panel: the border lights rather than any one edge.
            Draw.roundedRing(g, px - 1, py - 1, pw + 2, ph + 2, Theme.RADIUS_LG + 1,
                    Draw.alpha(accent, .75f * a));
        } else if (a > .01f) {
            int r = Theme.RADIUS_LG;
            int bar = Draw.alpha(accent, .85f * a);
            if ((hot & LEFT) != 0) Draw.roundedRect(g, px - 4, py + r, 3, ph - r * 2, 1, bar);
            if ((hot & RIGHT) != 0) Draw.roundedRect(g, px + pw + 1, py + r, 3, ph - r * 2, 1, bar);
            if ((hot & TOP) != 0) Draw.roundedRect(g, px + r, py - 4, pw - r * 2, 3, 1, bar);
            if ((hot & BOTTOM) != 0) Draw.roundedRect(g, px + r, py + ph + 1, pw - r * 2, 3, 1, bar);
        }

        // Six drops, nearest the corner brightest. Offsets are from the corner inwards and
        // chosen to stay inside the panel's 14-unit rounded corner.
        int right = px + pw, bottom = py + ph;
        int base = Draw.lerp(Theme.dim(), accent, gr);
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 3 - row; col++) {
                int dx = 6 + col * 4, dy = 6 + row * 4;
                float fade = 1f - (col + row) * .22f;
                Draw.roundedRect(g, right - dx - 2, bottom - dy - 2, 2, 2, 1,
                        Draw.alpha(base, (.55f + .45f * gr) * fade));
            }
        }

        if (mode == 0 && corner && font != null) {
            g.setTooltipForNextFrame(font, Component.literal("Drag to resize - double-click to reset"), mx, my);
        }
    }
}
