package com.clover.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.Arrays;

/**
 * The ornament each theme wears: an emblem in its own metal and stones, and the scrollwork that
 * runs from it along a panel's top edge.
 *
 * Everything here is drawn from curves in the palette's colours rather than from pictures, so it
 * is smooth at any GUI scale and a player's own theme recolours it without new art.
 */
final class Crest {

    /** The emblem's radius on a panel's edge, and on a readout too narrow for scrollwork. */
    private static final float SIZE = 11, SMALL = 5.5f;
    /** How far the scrollwork reaches from the middle, and the narrowest edge that gets it. */
    private static final float SCROLL = 74;
    private static final int WIDE = 220;

    private final Mesh mesh = new Mesh();
    private final float cx, cy, r;
    private final int metal, metalDark, stone, stoneDark, light, dark;

    private Crest(Palette p, float cx, float cy, float r) {
        this(cx, cy, r, p.crownColor(), p.accentColor(), p.accent2Color(), p.textColor(), p.ground());
    }

    private Crest(float cx, float cy, float r, int metal, int stone, int stone2, int light, int ground) {
        this.cx = cx;
        this.cy = cy;
        this.r = r;
        this.metal = metal;
        this.metalDark = Draw.lerp(metal, ground, .45f);
        this.stone = stone;
        this.stoneDark = Draw.lerp(stone2, ground, .25f);
        this.light = light;
        this.dark = ground;
    }

    /** Everything an ornament's look depends on. */
    private record Key(int part, Palette.Motif motif, float cx, float cy, float r, int metal, int stone, int stoneDark, int light, int dark, float opacity, float pixel) { }
    private static final int EMBLEM = 0, LEAVES = 1, EDGE = 2, LOZENGE = 3;
    /** The ornaments stand still, and there are thousands of corners in one, so each is made once and drawn again. */
    private static final java.util.Map<Key, Mesh> KEPT = new java.util.HashMap<>();

    private void show(GuiGraphicsExtractor g, int part, Palette.Motif motif, Runnable make) {
        Key key = new Key(part, motif, cx, cy, r, metal, stone, stoneDark, light, dark, Draw.opacity(), Mesh.pixel());
        Mesh m = KEPT.get(key);
        if (m == null) {
            // A theme that is changing, or a window that is moved, asks for a new one every frame.
            if (KEPT.size() >= 48) KEPT.clear();
            make.run();
            KEPT.put(key, m = mesh.keep());
        }
        m.submit(g);
    }

    // ── what the rest of the menu asks for ────────────────────────────────────

    /** A palette's emblem about a point. */
    static void emblem(GuiGraphicsExtractor g, Palette p, float cx, float cy, float r) {
        Crest c = new Crest(p, cx, cy, r);
        c.show(g, EMBLEM, p.motif(), () -> c.draw(p.motif()));
    }

    /** The four leaf clover as the theme in use would make it. */
    static void clover(GuiGraphicsExtractor g, float cx, float cy, float r) {
        Crest c = new Crest(cx, cy, r, Theme.crown(), Theme.accent(), Theme.accent2(), Theme.text(), Theme.bg());
        c.show(g, LEAVES, Theme.motif(), () -> c.leaves(Theme.motif()));
    }

    static void lozenge(GuiGraphicsExtractor g, float cx, float cy, float r, int colour) {
        Crest c = new Crest(cx, cy, r, colour, colour, colour, colour, colour);
        c.show(g, LOZENGE, null, () -> c.fill(c.path().at(0, -1).to(1, 0).to(0, 1).to(-1, 0), colour, colour));
    }

    /** The top edge of a panel: the emblem in the middle, scrolls either side, and a double rule fading to the corners. */
    static void edge(GuiGraphicsExtractor g, int left, int right, int y) {
        if (right - left < 20) return;
        Palette p = Theme.palette();
        float mid = (left + right) / 2f, line = y + .5f;
        boolean wide = right - left >= WIDE;
        int trim = Theme.crown();
        int inner = Math.round(wide ? SCROLL : SMALL + 4), lx = Math.round(mid) - inner, rx = Math.round(mid) + inner;
        if (lx > left) {
            Draw.gradient(g, left, y, lx - left, 1, 0, Draw.alpha(trim, 0f), Draw.alpha(trim, .85f), false);
            Draw.gradient(g, rx, y, right - rx, 1, 0, Draw.alpha(trim, .85f), Draw.alpha(trim, 0f), false);
        }
        if (wide) {
            int half = (lx - left) * 3 / 5;
            Draw.gradient(g, lx - half, y + 3, half - 6, 1, 0, Draw.alpha(trim, 0f), Draw.alpha(trim, .38f), false);
            Draw.gradient(g, rx + 6, y + 3, half - 6, 1, 0, Draw.alpha(trim, .38f), Draw.alpha(trim, 0f), false);
        }
        gleam(g, left, lx, rx, right, y);
        // The live tokens, so the crest changes colour with everything else when the theme does.
        Crest c = new Crest(mid, line, wide ? SIZE : SMALL, trim, Theme.accent(), Theme.accent2(), Theme.text(), Theme.bg());
        if (wide) {
            Mesh.light(g, mid, line, SIZE * 2.1f, Draw.alpha(Theme.accent(), .20f));
        }
        c.show(g, EDGE, p.motif(), () -> {
            if (wide) c.scrolls(p.motif());
            c.draw(p.motif());
        });
        if (!wide) return;
        Crest glint = new Crest(mid, line, SIZE, trim, Theme.accent(), Theme.accent2(), Theme.text(), Theme.bg());
        glint.sparkle();
        glint.mesh.submit(g);
    }

    private static double seconds() { return System.nanoTime() / 1e9; }

    /** Light that runs out from the emblem along both rules every few seconds. */
    private static void gleam(GuiGraphicsExtractor g, int left, int lx, int rx, int right, int y) {
        if (!Theme.decorative() || lx - left < 40) return;
        double phase = seconds() / 7 % 1 * 2.4;
        if (phase > 1) return;
        int span = right - rx, w = 34, at = (int) Math.round(phase * (span + w)) - w;
        int from = Math.max(0, at), to = Math.min(span, at + w);
        if (to - from < 2) return;
        int c = Draw.alpha(Theme.text(), .75f * (float) (1 - phase));
        Draw.gradient(g, rx + from, y, to - from, 1, 0, Draw.alpha(c, 0f), c, false);
        Draw.gradient(g, lx - to, y, to - from, 1, 0, c, Draw.alpha(c, 0f), false);
    }

    /** A four-pointed glint on the emblem's shoulder that comes and goes. */
    private void sparkle() {
        if (!Theme.decorative()) return;
        double phase = seconds() / 3.5 % 1;
        if (phase > .4) return;
        float a = (float) Math.sin(phase / .4 * Math.PI);
        star(-.55f, -.6f, .42f * a, Draw.alpha(light, a));
    }

    // ── scrollwork ────────────────────────────────────────────────────────────

    /** Both sides, mirrored. Measured in GUI units from the middle of the emblem. */
    private void scrolls(Palette.Motif motif) {
        for (int side = -1; side <= 1; side += 2) switch (motif) {
            case GEM, SNOWFLAKE, SUN, MOON -> deco(side);
            case SHELL, FLAME, OPAL -> tide(side);
            default -> vine(side, motif == Palette.Motif.CROWN);
        }
    }

    private Path scroll(int side) { return new Path(side / r, 1 / r, 0); }

    /** Acanthus: a long S with two curls off it, leaves between them. */
    private void vine(int side, boolean plain) {
        stroke(scroll(side).at(14, 0).curve(24, -7.5f, 36, -7, 45, -1).curve(52, 3.6f, 60, 3.4f, SCROLL, 0), 1.3f, .8f, metalDark, metal);
        stroke(scroll(side).at(20, -3.2f).curve(28, 3, 37, 9.5f, 43, 7).curve(47, 5, 44.5f, 1.8f, 41.6f, 3.4f).curve(40, 4.6f, 41.6f, 6, 42.6f, 5.2f), 1.1f, .6f, metalDark, metal);
        stroke(scroll(side).at(46, -.4f).curve(52, -7.5f, 60, -9, 63, -5.6f).curve(64.6f, -3, 61, -1.8f, 60, -4).curve(59.8f, -5.2f, 61.2f, -5.4f, 61.5f, -4.6f), 1f, .6f, metalDark, metal);
        int leaf = plain ? metal : stone, root = plain ? metalDark : stoneDark;
        leaf(side, 26, -5.6f, -38, 7.5f, root, leaf);
        leaf(side, 31, 4.6f, 62, 6f, root, leaf);
        leaf(side, 38, -5, -28, 7f, root, leaf);
        leaf(side, 53, 3, 40, 5.5f, root, leaf);
        dot(side, 17.5f, 5.2f, 1.2f, metal);
        gemstone(side, SCROLL, 0, 2.6f);
    }

    private void leaf(int side, float x, float y, float degrees, float length, int root, int tip) {
        double a = Math.toRadians(degrees);
        float ux = (float) Math.cos(a), uy = (float) Math.sin(a), wide = length * .30f;
        Path p = scroll(side).at(x, y)
                .curve(x + ux * length * .3f + uy * wide, y + uy * length * .3f - ux * wide, x + ux * length * .7f + uy * wide, y + uy * length * .7f - ux * wide, x + ux * length, y + uy * length)
                .curve(x + ux * length * .7f - uy * wide, y + uy * length * .7f + ux * wide, x + ux * length * .3f - uy * wide, y + uy * length * .3f + ux * wide, x, y);
        fill(p, root, tip, side * ux, uy);
    }

    /** Straight and stepped: rules, chevrons and cut stones. */
    private void deco(int side) {
        stroke(scroll(side).at(15, 0).to(SCROLL, 0), 1.2f, 1f, metalDark, metal);
        stroke(scroll(side).at(17, -4).to(38, -4).to(43, 0), 1f, .9f, metal, metalDark);
        stroke(scroll(side).at(17, 4).to(38, 4).to(43, 0), 1f, .9f, metal, metalDark);
        stroke(scroll(side).at(18.5f, -7.2f).to(28, -7.2f).to(31.5f, -4), .9f, .7f, metal, metalDark);
        stroke(scroll(side).at(18.5f, 7.2f).to(28, 7.2f).to(31.5f, 4), .9f, .7f, metal, metalDark);
        stroke(scroll(side).at(50, 0).to(54, -3.6f).to(66, -3.6f).to(70, 0), .9f, .7f, metal, metalDark);
        stroke(scroll(side).at(50, 0).to(54, 3.6f).to(66, 3.6f).to(70, 0), .9f, .7f, metal, metalDark);
        gemstone(side, 46.5f, 0, 3.6f);
        gemstone(side, 60, 0, 2.4f);
        gemstone(side, 24, 0, 2);
        gemstone(side, SCROLL, 0, 2.6f);
    }

    /** Long swells that fold over at the crest, with pearls in the hollows. */
    private void tide(int side) {
        stroke(scroll(side).at(14, 1).curve(22, 8, 32, 6, 37, 0).curve(41, -5.4f, 48, -7, 50.5f, -3.4f).curve(52, -.8f, 48.4f, .6f, 47.2f, -1.8f), 1.3f, .7f, metalDark, metal);
        stroke(scroll(side).at(14, -2).curve(20, -9, 29, -8.4f, 31, -4.4f).curve(32, -2, 28.8f, -.8f, 27.8f, -3), 1.2f, .7f, metalDark, metal);
        stroke(scroll(side).at(36, 2).curve(44, 7, 52, 5, 57, 1).curve(61, -2.6f, 67, -2.6f, SCROLL, 0), 1.2f, .8f, metalDark, metal);
        pearl(side, 29.8f, -3.2f, 1.5f);
        pearl(side, 49, -2.6f, 1.7f);
        pearl(side, 42, 0, 1.2f);
        pearl(side, 59, -4.4f, 1.1f);
        gemstone(side, SCROLL, 0, 2.6f);
    }

    private void gemstone(int side, float x, float y, float size) {
        fill(scroll(side).at(x, y - size).to(x + size, y).to(x, y + size).to(x - size, y), metal, metalDark, 0, 1);
        float in = size * .58f;
        fill(scroll(side).at(x, y - in).to(x + in, y).to(x, y + in).to(x - in, y), stone, stoneDark, 0, 1);
    }

    private void dot(int side, float x, float y, float size, int colour) { disc(side * x / r, y / r, size / r, size / r, colour, colour); }

    private void pearl(int side, float x, float y, float size) { pearl(side * x / r, y / r, size / r); }

    // ── the emblems, in units of their own radius ─────────────────────────────

    private void draw(Palette.Motif motif) {
        switch (motif) {
            case CLOVER -> clover();
            case ROSE -> rose();
            case GEM -> gem();
            case FLAME -> flame();
            case MOON -> moon();
            case CROWN -> crown();
            case SHELL -> shell();
            case LAUREL -> laurel();
            case SNOWFLAKE -> snowflake();
            case SUN -> sun();
            case SAKURA -> sakura();
            case OPAL -> opal();
        }
    }

    private void clover() {
        stroke(path().at(.02f, .1f).curve(.06f, .5f, .16f, .85f, .42f, 1.12f), .13f * r, .07f * r, metalDark, metal);
        for (int i = 0; i < 4; i++) {
            float a = 45 + i * 90;
            Path heart = turned(a).at(.05f, 0).curve(.16f, .30f, .44f, .60f, .76f, .50f).curve(1.06f, .40f, 1.04f, .10f, .86f, 0)
                    .curve(1.04f, -.10f, 1.06f, -.40f, .76f, -.50f).curve(.44f, -.60f, .16f, -.30f, .05f, 0);
            petal(heart, a, stoneDark, stone);
            stroke(turned(a).at(.12f, 0).to(.66f, 0), .05f * r, .02f * r, Draw.alpha(light, .7f), Draw.alpha(light, .1f));
            stroke(turned(a).at(.34f, 0).curve(.46f, .06f, .56f, .16f, .62f, .28f), .035f * r, .02f * r, Draw.alpha(light, .45f), Draw.alpha(light, .05f));
            stroke(turned(a).at(.34f, 0).curve(.46f, -.06f, .56f, -.16f, .62f, -.28f), .035f * r, .02f * r, Draw.alpha(light, .45f), Draw.alpha(light, .05f));
        }
        disc(0, 0, .12f, .12f, metal, metalDark);
    }

    private void rose() {
        for (int i = 0; i < 5; i++) leafAt(i * 72 + 54, .62f, 1.14f, .15f, stoneDark, metalDark);
        ring(5, 18, 1f, stoneDark, Draw.lerp(stone, stoneDark, .15f));
        ring(5, 54, .76f, stoneDark, stone);
        ring(4, 20, .54f, stoneDark, Draw.lerp(stone, light, .25f));
        ring(3, 50, .34f, stoneDark, Draw.lerp(stone, light, .45f));
        stroke(path().at(-.02f, .02f).curve(.10f, -.08f, .16f, .08f, .02f, .12f).curve(-.16f, .14f, -.18f, -.12f, .02f, -.17f), .05f * r, .03f * r, metalDark, metal);
    }

    /** A round of broad, overlapping petals. */
    private void ring(int n, float from, float size, int root, int tip) {
        for (int i = 0; i < n; i++) {
            float a = from + i * 360f / n, s = size;
            petal(turned(a).at(.05f * s, 0).curve(.2f * s, .56f * s, .66f * s, .74f * s, .9f * s, .40f * s).curve(1.02f * s, .2f * s, 1.02f * s, -.2f * s, .9f * s, -.40f * s)
                    .curve(.66f * s, -.74f * s, .2f * s, -.56f * s, .05f * s, 0), a, root, tip);
        }
    }

    private void leafAt(float a, float from, float to, float wide, int root, int tip) {
        float mid = (from + to) / 2;
        petal(turned(a).at(from, 0).curve(from + .1f, wide, mid + .1f, wide, to, 0).curve(mid + .1f, -wide, from + .1f, -wide, from, 0), a, root, tip);
    }

    private void gem() {
        for (int i = 0; i < 4; i++) leafAt(i * 90, .7f, 1.22f, .12f, metalDark, metal);
        int n = 8;
        fill(polygon(n, 1f, 22.5f), metal, metalDark, .6f, .8f);
        fill(polygon(n, .88f, 22.5f), dark, dark);
        for (int i = 0; i < n; i++) {
            float a = 22.5f + i * 45, b = a + 45;
            // Each facet by how far it faces the light, up and to the left.
            float lit = (float) (.5 + .5 * Math.cos(Math.toRadians((a + b) / 2 + 125)));
            int c = Draw.lerp(stoneDark, Draw.lerp(stone, light, .45f), lit);
            fill(path().at(cos(a) * .84f, sin(a) * .84f).to(cos(b) * .84f, sin(b) * .84f).to(cos(b) * .5f, sin(b) * .5f).to(cos(a) * .5f, sin(a) * .5f),
                    c, Draw.lerp(c, stone, .3f));
        }
        fill(polygon(n, .48f, 22.5f), Draw.lerp(stone, light, .55f), stone, .6f, .8f);
        fill(path().at(-.32f, -.28f).to(-.02f, -.36f).to(-.26f, .10f), Draw.alpha(light, .75f), Draw.alpha(light, .15f), .4f, 1);
    }

    private Path polygon(int n, float size, float turn) {
        Path p = path();
        for (int i = 0; i < n; i++) p.to(cos(turn + i * 360f / n) * size, sin(turn + i * 360f / n) * size);
        return p;
    }

    private void flame() {
        tongue(1f, 0, metalDark, metal);
        tongue(.86f, .06f, stoneDark, stone);
        tongue(.56f, .32f, stone, metal);
        tongue(.28f, .56f, metal, light);
    }

    private void tongue(float s, float down, int foot, int tip) {
        Path p = new Path(s / 1f, s, 0, 0, down).at(0, 1).curve(-.62f, 1, -.88f, .52f, -.66f, .06f).curve(-.56f, -.14f, -.50f, -.26f, -.52f, -.46f)
                .curve(-.34f, -.36f, -.24f, -.22f, -.20f, -.10f).curve(-.06f, -.38f, .02f, -.74f, -.08f, -1.12f)
                .curve(.32f, -.84f, .46f, -.44f, .42f, -.10f).curve(.50f, -.18f, .54f, -.28f, .54f, -.38f)
                .curve(.82f, .02f, .86f, .40f, .68f, .68f).curve(.54f, .90f, .30f, 1, 0, 1);
        fill(p, tip, foot, 0, 1, 0, .45f);
    }

    private void moon() {
        stroke(circle(1.06f, 1.06f), .035f * r, .035f * r, Draw.alpha(metal, .65f), Draw.alpha(metalDark, .65f));
        for (int i = 0; i < 4; i++) disc(cos(i * 90) * 1.06f, sin(i * 90) * 1.06f, .07f, .07f, metal, metal);
        crescent(.92f, 0, 0, .74f, .34f, -.10f, metal, metalDark);
        crescent(.80f, -.02f, .01f, .72f, .27f, -.07f, Draw.lerp(stone, light, .3f), stoneDark);
        star(.34f, -.10f, .46f, metal);
        star(.34f, -.10f, .24f, light);
        star(.02f, .42f, .17f, Draw.lerp(stone, light, .4f));
    }

    /** What is left of one disc once another has been laid over it. */
    private void crescent(float big, float bx, float by, float small, float sx, float sy, int from, int to) {
        double dx = sx - bx, dy = sy - by, d = Math.hypot(dx, dy), toward = Math.atan2(dy, dx);
        double outer = Math.acos((d * d + big * big - small * small) / (2 * d * big));
        double inner = Math.acos((d * d + small * small - big * big) / (2 * d * small));
        int n = 28;
        float[] ox = new float[n + 1], oy = new float[n + 1], ix = new float[n + 1], iy = new float[n + 1];
        for (int i = 0; i <= n; i++) {
            double a = toward + outer + (Math.PI * 2 - outer * 2) * i / n, b = toward + inner + (Math.PI * 2 - inner * 2) * i / n;
            ox[i] = cx + r * (float) (bx + Math.cos(a) * big);
            oy[i] = cy + r * (float) (by + Math.sin(a) * big);
            ix[i] = cx + r * (float) (sx + Math.cos(b) * small);
            iy[i] = cy + r * (float) (sy + Math.sin(b) * small);
        }
        for (int i = 0; i < n; i++) {
            int c = Draw.faded(Draw.lerp(from, to, (float) i / n)), e = Draw.faded(Draw.lerp(from, to, (float) (i + 1) / n));
            mesh.quad(ox[i], oy[i], c, ix[i], iy[i], c, ix[i + 1], iy[i + 1], e, ox[i + 1], oy[i + 1], e);
        }
        // The soft edge both arcs need.
        line(ox, oy, Mesh.pixel(), Mesh.pixel(), from, to);
        line(ix, iy, Mesh.pixel(), Mesh.pixel(), from, to);
    }

    private void crown() {
        int gold = Draw.lerp(stone, metal, .55f), shade = Draw.lerp(stoneDark, stone, .35f);
        float[] tilt = {-34, 34, -17, 17, 0}, reach = {.96f, .96f, 1.08f, 1.08f, 1.28f}, at = {-.56f, .56f, -.30f, .30f, 0};
        for (int i = 0; i < 5; i++) {
            float a = tilt[i] - 90, w = .20f;
            Path p = new Path(1, 1, a, at[i], .45f).at(0, -w).curve(.3f, -w * 1.25f, .6f, -w * .5f, reach[i], 0).curve(.6f, w * .5f, .3f, w * 1.25f, 0, w);
            fill(p, shade, gold, cos(a), sin(a));
            float tx = at[i] + cos(a) * reach[i], ty = .45f + sin(a) * reach[i];
            pearlOr(i == 4 ? stone : metal, tx, ty, i == 4 ? .13f : .09f);
        }
        fill(path().at(-.80f, .34f).curve(-.4f, .46f, .4f, .46f, .80f, .34f).to(.74f, .82f).curve(.4f, .94f, -.4f, .94f, -.74f, .82f), metal, shade, 0, 1);
        stroke(path().at(-.76f, .46f).curve(-.4f, .57f, .4f, .57f, .76f, .46f), .04f * r, .04f * r, metalDark, metalDark);
        stroke(path().at(-.73f, .72f).curve(-.4f, .84f, .4f, .84f, .73f, .72f), .04f * r, .04f * r, metalDark, metalDark);
        for (int i = -1; i <= 1; i++) {
            float x = i * .42f, y = i == 0 ? .69f : .665f, s = i == 0 ? .15f : .11f;
            fill(path().at(x, y - s).to(x + s, y).to(x, y + s).to(x - s, y), Draw.lerp(stone, light, .35f), stoneDark, 0, 1);
        }
    }

    private void pearlOr(int colour, float x, float y, float size) {
        disc(x, y, size, size, Draw.lerp(colour, light, .5f), colour);
    }

    private void shell() {
        int n = 7;
        // Outside in, so each rib tucks under the next and the middle one lies on top.
        int[] order = {0, 6, 1, 5, 2, 4, 3};
        for (int i : order) {
            float a = -90 + (i - 3) * 23, size = 1.62f - Math.abs(i - 3) * .10f;
            Path p = new Path(1, 1, a, 0, .72f).at(0, 0).curve(.5f, .10f, 1.0f, .28f, size - .16f, .26f).curve(size + .04f, .20f, size + .04f, -.20f, size - .16f, -.26f).curve(1.0f, -.28f, .5f, -.10f, 0, 0);
            petal(p, a, stoneDark, Draw.lerp(stone, metal, .45f));
            stroke(new Path(1, 1, a, 0, .72f).at(.3f, 0).to(size - .2f, 0), .03f * r, .05f * r, Draw.alpha(light, .1f), Draw.alpha(light, .7f));
        }
        fill(path().at(-.46f, .64f).curve(-.2f, .5f, .2f, .5f, .46f, .64f).curve(.34f, .92f, -.34f, .92f, -.46f, .64f), metal, metalDark, 0, 1);
        pearl(0, .66f, .21f);
    }

    private void laurel() {
        for (int side = -1; side <= 1; side += 2) {
            Path stem = new Path(side, 1, 0).at(0, .98f).curve(.62f, .92f, 1.0f, .42f, .84f, -.30f).curve(.78f, -.55f, .66f, -.72f, .52f, -.86f);
            stroke(stem, .07f * r, .03f * r, metalDark, metal);
            for (int i = 0; i < 6; i++) {
                float t = 78 - i * 25, x = cos(t) * .88f, y = sin(t) * .92f + .04f, size = .50f - i * .03f;
                for (int k = 0; k < 2; k++) {
                    float a = t - 90 + (k == 0 ? 34 : -38), w = size * .30f;
                    Path p = new Path(side, 1, 0).at(x, y)
                            .curve(x + cos(a) * size * .3f + sin(a) * w, y + sin(a) * size * .3f - cos(a) * w, x + cos(a) * size * .8f + sin(a) * w, y + sin(a) * size * .8f - cos(a) * w, x + cos(a) * size, y + sin(a) * size)
                            .curve(x + cos(a) * size * .8f - sin(a) * w, y + sin(a) * size * .8f + cos(a) * w, x + cos(a) * size * .3f - sin(a) * w, y + sin(a) * size * .3f + cos(a) * w, x, y);
                    fill(p, stoneDark, k == 0 ? stone : Draw.lerp(stone, stoneDark, .35f), side * cos(a), sin(a));
                }
            }
        }
        star(0, -.04f, .50f, metal);
        star(0, -.04f, .24f, light);
        disc(0, .98f, .13f, .13f, metal, metalDark);
    }

    private void snowflake() {
        for (int i = 0; i < 6; i++) {
            float a = 30 + i * 60;
            stroke(turned(a).at(.1f, 0).to(1.06f, 0), .11f * r, .07f * r, stone, metal);
            stroke(turned(a).at(.80f, .24f).to(.60f, 0).to(.80f, -.24f), .07f * r, .07f * r, metal, metal);
            stroke(turned(a).at(.52f, .20f).to(.36f, 0).to(.52f, -.20f), .06f * r, .06f * r, stone, stone);
            fill(turned(a).at(1.18f, 0).to(1.06f, .09f).to(.92f, 0).to(1.06f, -.09f), light, metal);
            fill(turned(a + 30).at(.44f, 0).to(.28f, .07f).to(.12f, 0).to(.28f, -.07f), stone, stoneDark);
        }
        fill(polygon(6, .21f, 0), light, stone, .6f, .8f);
    }

    private void sun() {
        for (int i = 0; i < 16; i++) {
            boolean big = i % 2 == 0;
            float a = i * 22.5f - 90, to = big ? 1.20f : .92f, w = big ? .12f : .08f;
            if (big) petal(turned(a).at(.5f, -w).curve(.7f, -w * .9f, .9f, -w * .2f, to, 0).curve(.9f, w * .2f, .7f, w * .9f, .5f, w), a, metalDark, metal);
            else petal(turned(a).at(.5f, -w).to(to, 0).to(.5f, w), a, stoneDark, stone);
        }
        disc(0, 0, .60f, .60f, metal, metalDark);
        disc(0, 0, .52f, .52f, stoneDark, stoneDark);
        disc(0, 0, .48f, .48f, Draw.lerp(stone, light, .45f), Draw.lerp(stone, stoneDark, .35f));
        stroke(circle(.32f, .32f), .035f * r, .035f * r, Draw.alpha(light, .7f), Draw.alpha(light, .1f));
    }

    private void sakura() {
        for (int i = 0; i < 5; i++) leafAt(i * 72 - 54, .5f, 1.0f, .11f, metalDark, metal);
        for (int i = 0; i < 5; i++) {
            float a = i * 72 - 90;
            petal(turned(a).at(.06f, 0).curve(.22f, .34f, .62f, .56f, .92f, .34f).curve(1.04f, .24f, 1.08f, .16f, 1.08f, .12f).to(.92f, 0)
                    .to(1.08f, -.12f).curve(1.08f, -.16f, 1.04f, -.24f, .92f, -.34f).curve(.62f, -.56f, .22f, -.34f, .06f, 0), a, stoneDark, Draw.lerp(stone, light, .2f));
        }
        for (int i = 0; i < 10; i++) {
            float a = i * 36 - 90, to = i % 2 == 0 ? .50f : .36f;
            stroke(turned(a).at(.06f, 0).to(to, 0), .03f * r, .03f * r, metalDark, metal);
            disc(cos(a) * to, sin(a) * to, .055f, .055f, metal, metal);
        }
        disc(0, 0, .12f, .12f, metal, metalDark);
    }

    private void opal() {
        for (int i = 0; i < 16; i++) pearl(cos(i * 22.5f) * .90f, sin(i * 22.5f) * 1.06f, i % 4 == 0 ? .14f : .10f);
        disc(0, 0, .74f, .90f, metal, metalDark);
        disc(0, 0, .65f, .81f, stoneDark, dark);
        disc(0, 0, .62f, .78f, Draw.lerp(stone, light, .35f), stoneDark);
        // The fire in it: ribbons of the second colour and of light.
        fill(path().at(-.44f, .22f).curve(-.2f, -.12f, .1f, .26f, .46f, -.14f).curve(.36f, .30f, -.06f, .10f, -.44f, .22f), Draw.alpha(stone, .9f), Draw.alpha(light, .55f), 1, 0);
        fill(path().at(-.36f, .46f).curve(-.1f, .2f, .16f, .52f, .40f, .20f).curve(.24f, .60f, -.06f, .46f, -.36f, .46f), Draw.alpha(metal, .65f), Draw.alpha(stone, .4f), 1, 0);
        fill(path().at(-.38f, -.30f).curve(-.32f, -.56f, -.06f, -.68f, .14f, -.62f).curve(-.06f, -.52f, -.26f, -.42f, -.38f, -.30f), Draw.alpha(light, .85f), Draw.alpha(light, .25f), .5f, 1);
    }

    private void pearl(float x, float y, float size) {
        disc(x, y, size, size, light, metalDark);
        disc(x - size * .28f, y - size * .3f, size * .36f, size * .36f, light, light);
    }

    /** Four points, drawn in at the waist. */
    private void star(float x, float y, float size, int colour) {
        if (size < .02f) return;
        float w = size * .16f;
        fill(new Path(1, 1, 0, x, y).at(0, -size).to(w, -w).to(size, 0).to(w, w).to(0, size).to(-w, w).to(-size, 0).to(-w, -w), colour, colour, 0, 1, x, y);
    }

    // ── the clovers: one four leaf shape, made of what each theme is made of ──

    private void leaves(Palette.Motif motif) {
        if (motif == Palette.Motif.FLAME) stem(stoneDark, metal);
        else stem(metalDark, metal);
        switch (motif) {
            case CLOVER -> clover();
            case ROSE -> roseClover();
            case GEM -> gemClover();
            case FLAME -> flameClover();
            case MOON -> moonClover();
            case CROWN -> goldClover();
            case SHELL -> shellClover();
            case LAUREL -> laurelClover();
            case SNOWFLAKE -> iceClover();
            case SUN -> sunClover();
            case SAKURA -> sakuraClover();
            case OPAL -> opalClover();
        }
    }

    private void stem(int from, int to) {
        stroke(path().at(.02f, .1f).curve(.06f, .5f, .16f, .85f, .46f, 1.14f), .15f * r, .08f * r, from, to);
    }

    private static float leafAngle(int i) { return 45 + i * 90; }

    /** One heart-shaped leaf, its point at the middle, grown or shrunk about a spot near its own centre. */
    private Path heart(float a, float size) {
        float o = .56f * (1 - size), s = size;
        return turned(a).at(o + .05f * s, 0).curve(o + .16f * s, .30f * s, o + .44f * s, .62f * s, o + .76f * s, .52f * s).curve(o + 1.08f * s, .42f * s, o + 1.06f * s, .10f * s, o + .88f * s, 0)
                .curve(o + 1.06f * s, -.10f * s, o + 1.08f * s, -.42f * s, o + .76f * s, -.52f * s).curve(o + .44f * s, -.62f * s, o + .16f * s, -.30f * s, o + .05f * s, 0);
    }

    /** A leaf with a rim: the whole heart in one colour and a smaller one inside it. */
    private void rimmed(float a, int rim, int rimTip, int root, int tip) {
        fill(heart(a, 1), rim, rimTip, cos(a), sin(a));
        fill(heart(a, .87f), root, tip, cos(a), sin(a));
    }

    private void vein(float a, float x0, float y0, float x1, float y1, float width, int from, int to) {
        stroke(turned(a).at(x0, y0).to(x1, y1), width * r, width * .6f * r, from, to);
    }

    /** Petals folded over each other in every leaf, and a small rose at the heart. */
    private void roseClover() {
        leaf(1, 6.2f, 11.2f, -30, 4.6f, stoneDark, stone);
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            petal(heart(a, 1), a, stoneDark, stone);
            fill(heart(a, .84f), stoneDark, Draw.lerp(stone, stoneDark, .35f), cos(a), sin(a));
            fill(heart(a, .76f), stoneDark, Draw.lerp(stone, light, .25f), cos(a), sin(a));
            fill(heart(a, .52f), stoneDark, Draw.lerp(stone, stoneDark, .15f), cos(a), sin(a));
            fill(heart(a, .44f), stone, Draw.lerp(stone, light, .55f), cos(a), sin(a));
        }
        for (int k = 0; k < 3; k++) for (int i = 0; i < 5; i++) {
            float a = i * 72 + k * 36, s = .34f - k * .1f;
            petal(turned(a).at(0, 0).curve(.1f * s, .7f * s, .9f * s, .7f * s, s, 0).curve(.9f * s, -.7f * s, .1f * s, -.7f * s, 0, 0), a, stoneDark, Draw.lerp(stone, metal, .2f + k * .3f));
        }
    }

    /** Leaves cut like stones, each facet catching the light by the way it faces, set in metal. */
    private void gemClover() {
        float[][] p = {{.10f, 0}, {.40f, .42f}, {.74f, .47f}, {.98f, .26f}, {.86f, 0}};
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            Path edge = turned(a).at(.03f, 0).to(.37f, .49f).to(.76f, .55f).to(1.07f, .29f).to(.92f, 0).to(1.07f, -.29f).to(.76f, -.55f).to(.37f, -.49f);
            fill(edge, metal, metalDark, .6f, .8f);
            for (int side = -1; side <= 1; side += 2) for (int k = 0; k < p.length; k++) {
                float[] u = p[k], v = p[(k + 1) % p.length];
                double way = Math.toRadians(a) + Math.atan2(side * ((u[1] + v[1]) / 2 - .22f), (u[0] + v[0]) / 2 - .62f);
                float lit = (float) (.5 + .5 * Math.cos(way + Math.toRadians(125)));
                int c = Draw.lerp(stoneDark, Draw.lerp(stone, light, .5f), lit);
                fill(turned(a).at(.64f, side * .21f).to(u[0], side * u[1]).to(v[0], side * v[1]), c, Draw.lerp(c, stone, .25f));
            }
            star(cos(a - 18) * .74f, sin(a - 18) * .74f, .13f, Draw.alpha(light, .9f));
        }
        fill(polygon(8, .21f, 22.5f), metal, metalDark, .6f, .8f);
        fill(polygon(8, .15f, 22.5f), light, stone, .6f, .8f);
    }

    /** Leaves of fire: licking at the edge, hottest at the middle. */
    private void flameClover() {
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            // Five tongues that lean the same way round, longest in the middle, growing out of the leaf.
            for (int k : new int[]{-2, 2, -1, 1, 0}) {
                float at = a + k * 15, reach = 1.30f - Math.abs(k) * .11f;
                fill(turned(at).at(.5f, -.24f).curve(.85f, -.26f, 1.02f, -.10f, reach, .13f).curve(1.0f, .12f, .92f, .24f, .5f, .24f), stoneDark, Draw.lerp(stone, metal, .45f), cos(at), sin(at));
            }
        }
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            fill(heart(a, .94f), stoneDark, stone, cos(a), sin(a));
            fill(heart(a, .72f), stone, Draw.lerp(stone, metal, .75f), cos(a), sin(a));
            fill(heart(a, .44f), metal, light, cos(a), sin(a));
        }
        disc(0, 0, .16f, .16f, light, metal);
    }

    /** Leaves of night sky, rimmed in moonlight, with stars in them and a crescent at the heart. */
    private void moonClover() {
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, metalDark, metal, dark, stoneDark);
            fill(heart(a, .60f), Draw.alpha(stone, .15f), Draw.alpha(stone, .75f), cos(a), sin(a));
            star(cos(a + 15) * .80f, sin(a + 15) * .80f, .20f, light);
            star(cos(a - 19) * .66f, sin(a - 19) * .66f, .12f, metal);
            disc(cos(a - 8) * .95f, sin(a - 8) * .95f, .03f, .03f, light, light);
            disc(cos(a + 4) * .46f, sin(a + 4) * .46f, .025f, .025f, light, light);
        }
        disc(0, 0, .27f, .27f, dark, dark);
        crescent(.24f, 0, 0, .19f, .09f, -.03f, light, metal);
    }

    /** Beaten gold, engraved, with a jewel set in every leaf. */
    private void goldClover() {
        int gold = Draw.lerp(stone, metal, .55f), shade = Draw.lerp(stoneDark, stone, .30f);
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            fill(heart(a, 1), metal, shade, .6f, .8f);
            fill(heart(a, .86f), shade, stoneDark, .6f, .8f);
            fill(heart(a, .78f), gold, stone, .6f, .8f);
            for (int side = -1; side <= 1; side += 2)
                stroke(turned(a).at(.26f, 0).curve(.36f, side * .24f, .56f, side * .40f, .72f, side * .30f).curve(.84f, side * .20f, .74f, side * .08f, .66f, side * .16f), .05f * r, .03f * r, shade, stoneDark);
            float x = cos(a) * .52f, y = sin(a) * .52f;
            for (int k = 0; k < 2; k++) {
                float s = k == 0 ? .16f : .11f;
                fill(path().at(x, y - s).to(x + s, y).to(x, y + s).to(x - s, y), k == 0 ? metal : light, k == 0 ? shade : stoneDark, 0, 1);
            }
        }
        disc(0, 0, .19f, .19f, metal, shade);
        disc(0, 0, .12f, .12f, light, stone);
    }

    /** Leaves fluted like scallops, with pearls between them. */
    private void shellClover() {
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, metalDark, metal, stoneDark, Draw.lerp(stone, light, .25f));
            for (int k = -3; k <= 3; k++) {
                float t = k * 9.5f, to = .90f - Math.abs(Math.abs(k) - 1.6f) * .07f;
                stroke(turned(a + t).at(.20f, 0).to(to, 0), .03f * r, .055f * r, Draw.alpha(k % 2 == 0 ? stoneDark : light, .25f), Draw.alpha(k % 2 == 0 ? stoneDark : light, .75f));
            }
            if (i != 0) pearl(cos(a - 45) * .86f, sin(a - 45) * .86f, .11f);
        }
        pearl(cos(0) * .86f, 0, .11f);
        pearl(0, 0, .22f);
    }

    /** Broad veined leaves edged in bronze, with sprigs of laurel between them. */
    private void laurelClover() {
        for (int i = 0; i < 4; i++) if (i != 1) for (int k = -1; k <= 1; k++)
            leafAt(i * 90 + k * 17, .5f, k == 0 ? 1.16f : 1.0f, .12f, stoneDark, k == 0 ? metal : metalDark);
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, metalDark, metal, stoneDark, stone);
            vein(a, .1f, 0, .80f, 0, .06f, metal, Draw.alpha(metal, .5f));
            for (int k = 0; k < 4; k++) for (int side = -1; side <= 1; side += 2)
                vein(a, .22f + k * .14f, 0, .42f + k * .15f, side * (.20f + k * .055f), .035f, Draw.alpha(light, .7f), Draw.alpha(light, .15f));
        }
        disc(0, 0, .13f, .13f, metal, metalDark);
    }

    /** Clear ice: pale at the rim, frost branching through it, a crystal between each pair of leaves. */
    private void iceClover() {
        for (int i = 0; i < 4; i++) {
            float a = i * 90;
            if (i != 1) fill(turned(a).at(1.12f, 0).to(.80f, .10f).to(.45f, 0).to(.80f, -.10f), stone, light, cos(a), sin(a));
        }
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, stone, light, stoneDark, Draw.lerp(stone, stoneDark, .35f));
            vein(a, .1f, 0, .84f, 0, .055f, light, light);
            for (int k = 0; k < 3; k++) for (int side = -1; side <= 1; side += 2)
                vein(a, .30f + k * .17f, 0, .46f + k * .17f, side * (.24f - k * .03f), .045f, light, Draw.alpha(light, .7f));
        }
        fill(polygon(6, .20f, 0), light, stone, .6f, .8f);
    }

    /** Evening sky in the leaves, rays between them, and the sun at the middle. */
    private void sunClover() {
        for (int i = 0; i < 4; i++) for (int k = -1; k <= 1; k++) {
            float a = i * 90 + k * 13;
            if (i == 1 && k != 0) continue;
            petal(turned(a).at(.3f, -.07f).to(k == 0 ? 1.20f : .98f, 0).to(.3f, .07f), a, metalDark, metal);
        }
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, metalDark, metal, stone, stoneDark);
            for (int k = 0; k < 3; k++) stroke(turned(a).at(.46f + k * .13f, -.26f - k * .03f).curve(.56f + k * .13f, -.1f, .56f + k * .13f, .1f, .46f + k * .13f, .26f + k * .03f), .035f * r, .035f * r,
                    Draw.alpha(metal, .75f - k * .2f), Draw.alpha(metal, .75f - k * .2f));
        }
        disc(0, 0, .30f, .30f, metal, metalDark);
        disc(0, 0, .24f, .24f, Draw.lerp(metal, light, .6f), stone);
    }

    /** Four blossom petals, blushing toward the middle, with gold stamens. */
    private void sakuraClover() {
        for (int i = 0; i < 4; i++) if (i != 1) leafAt(i * 90, .45f, 1.0f, .10f, metalDark, metal);
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            petal(heart(a, 1), a, stoneDark, Draw.lerp(stone, light, .35f));
            for (int k = -2; k <= 2; k++) stroke(turned(a + k * 11).at(.25f, 0).to(.78f - Math.abs(k) * .04f, 0), .03f * r, .02f * r, Draw.alpha(stoneDark, .7f), Draw.alpha(stone, .1f));
        }
        for (int i = 0; i < 12; i++) {
            float a = i * 30 + 15, to = i % 2 == 0 ? .40f : .29f;
            stroke(turned(a).at(.06f, 0).to(to, 0), .03f * r, .03f * r, metal, metal);
            disc(cos(a) * to, sin(a) * to, .05f, .05f, metal, metal);
        }
        disc(0, 0, .11f, .11f, light, metal);
    }

    /** Milky stones with ribbons of colour moving through them, in a beaded setting. */
    private void opalClover() {
        for (int i = 0; i < 4; i++) {
            float a = leafAngle(i);
            rimmed(a, metalDark, metal, Draw.lerp(stoneDark, stone, .3f), Draw.lerp(stone, light, .3f));
            for (int side = -1; side <= 1; side += 2)
                fill(turned(a).at(.30f, side * .06f).curve(.50f, side * .10f, .56f, side * .34f, .84f, side * .28f).curve(.66f, side * .20f, .62f, side * .04f, .30f, side * .06f),
                        Draw.alpha(side < 0 ? Theme.accent2() : light, .85f), Draw.alpha(side < 0 ? stone : metal, .35f), cos(a), sin(a));
            fill(turned(a).at(.62f, -.36f).curve(.78f, -.42f, .92f, -.36f, .92f, -.22f).curve(.86f, -.30f, .76f, -.34f, .62f, -.36f), Draw.alpha(light, .9f), Draw.alpha(light, .5f));
            if (i != 1) pearl(cos(i * 90) * .80f, sin(i * 90) * .80f, .10f);
        }
        pearl(0, 0, .20f);
    }

    // ── curves ────────────────────────────────────────────────────────────────

    private static float cos(float degrees) { return (float) Math.cos(Math.toRadians(degrees)); }
    private static float sin(float degrees) { return (float) Math.sin(Math.toRadians(degrees)); }

    private Path path() { return new Path(1, 1, 0); }
    private Path turned(float degrees) { return new Path(1, 1, degrees); }

    private Path circle(float w, float h) {
        Path p = path();
        for (int i = 0; i <= 40; i++) p.to(cos(i * 9) * w, sin(i * 9) * h);
        return p;
    }

    /** Points along straight and curved runs, placed on screen as they are added. */
    private final class Path {
        private final float sx, sy, c, s, ox, oy;
        private float[] xs = new float[48], ys = new float[48];
        private int n;
        private float px, py;

        Path(float sx, float sy, float degrees) { this(sx, sy, degrees, 0, 0); }

        Path(float sx, float sy, float degrees, float ox, float oy) {
            this.sx = sx;
            this.sy = sy;
            this.ox = ox;
            this.oy = oy;
            c = cos(degrees);
            s = sin(degrees);
        }

        Path at(float x, float y) { return to(x, y); }

        Path to(float x, float y) {
            if (n == xs.length) {
                xs = Arrays.copyOf(xs, n * 2);
                ys = Arrays.copyOf(ys, n * 2);
            }
            px = x;
            py = y;
            float ax = x * sx, ay = y * sy;
            xs[n] = cx + (ox + ax * c - ay * s) * r;
            ys[n++] = cy + (oy + ax * s + ay * c) * r;
            return this;
        }

        Path curve(float ax, float ay, float bx, float by, float x, float y) {
            float x0 = px, y0 = py;
            int steps = r > 30 ? 16 : 9;
            for (int i = 1; i <= steps; i++) {
                float t = (float) i / steps, u = 1 - t;
                to(u * u * u * x0 + 3 * u * u * t * ax + 3 * u * t * t * bx + t * t * t * x,
                        u * u * u * y0 + 3 * u * u * t * ay + 3 * u * t * t * by + t * t * t * y);
            }
            return this;
        }
    }

    /** A petal shaded from root to tip, with a dark line round it so overlapping ones stay apart. */
    private void petal(Path p, float degrees, int root, int tip) {
        fill(p, root, tip, cos(degrees), sin(degrees));
        if (r > 7) stroke(p, .035f * r, .035f * r, Draw.alpha(dark, .55f), Draw.alpha(dark, .55f));
    }

    private void fill(Path p, int from, int to) { fill(p, from, to, .5f, .85f); }

    private void fill(Path p, int from, int to, float gx, float gy) {
        float mx = 0, my = 0;
        int n = closed(p);
        for (int i = 0; i < n; i++) { mx += p.xs[i]; my += p.ys[i]; }
        fan(p, n, mx / n, my / n, from, to, gx, gy);
    }

    /** {@code hx, hy} is a point every corner can be seen from, in emblem units, for shapes whose middle is not one. */
    private void fill(Path p, int from, int to, float gx, float gy, float hx, float hy) {
        fan(p, closed(p), cx + hx * r, cy + hy * r, from, to, gx, gy);
    }

    /** The number of points without a last one that only repeats the first. */
    private static int closed(Path p) {
        int n = p.n;
        return n > 1 && Math.hypot(p.xs[n - 1] - p.xs[0], p.ys[n - 1] - p.ys[0]) < .001 ? n - 1 : n;
    }

    /** Fills a shape from a point inside it, shading along {@code (gx, gy)}, with an edge that fades over a pixel. */
    private void fan(Path p, int n, float mx, float my, int from, int to, float gx, float gy) {
        if (n < 3) return;
        float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE, area = 0;
        for (int i = 0; i < n; i++) {
            float d = p.xs[i] * gx + p.ys[i] * gy;
            lo = Math.min(lo, d);
            hi = Math.max(hi, d);
            int j = (i + 1) % n;
            area += p.xs[i] * p.ys[j] - p.xs[j] * p.ys[i];
        }
        float span = Math.max(.0001f, hi - lo), half = Mesh.pixel() / 2 * (area > 0 ? 1 : -1);
        int middle = Draw.faded(Draw.lerp(from, to, clamp((mx * gx + my * gy - lo) / span)));
        float[] ix = new float[n], iy = new float[n], ox = new float[n], oy = new float[n];
        int[] tone = new int[n];
        for (int i = 0; i < n; i++) {
            int a = (i + n - 1) % n, b = (i + 1) % n;
            float dx = p.xs[b] - p.xs[a], dy = p.ys[b] - p.ys[a], len = Math.max(.0001f, (float) Math.hypot(dx, dy));
            float nx = dy / len * half, ny = -dx / len * half;
            ix[i] = p.xs[i] - nx;
            iy[i] = p.ys[i] - ny;
            ox[i] = p.xs[i] + nx;
            oy[i] = p.ys[i] + ny;
            tone[i] = Draw.faded(Draw.lerp(from, to, clamp((p.xs[i] * gx + p.ys[i] * gy - lo) / span)));
        }
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            mesh.quad(mx, my, middle, ix[i], iy[i], tone[i], ix[j], iy[j], tone[j], mx, my, middle);
            mesh.quad(ix[i], iy[i], tone[i], ox[i], oy[i], Mesh.clear(tone[i]), ox[j], oy[j], Mesh.clear(tone[j]), ix[j], iy[j], tone[j]);
        }
    }

    private void disc(float x, float y, float w, float h, int from, int to) {
        Path p = new Path(1, 1, 0, x, y);
        int n = Math.max(w, h) * r > 4 ? 32 : 14;
        for (int i = 0; i < n; i++) p.to(cos(i * 360f / n) * w, sin(i * 360f / n) * h);
        fill(p, from, to, .6f, .8f);
    }

    /** A line along the path, thinning from one width to the other, in GUI units. */
    private void stroke(Path p, float from, float to, int first, int last) {
        line(Arrays.copyOf(p.xs, p.n), Arrays.copyOf(p.ys, p.n), from, to, first, last);
    }

    private void line(float[] xs, float[] ys, float from, float to, int first, int last) {
        int n = xs.length;
        float f = Mesh.pixel();
        float[] nx = new float[n], ny = new float[n];
        for (int i = 0; i < n; i++) {
            int a = Math.max(0, i - 1), b = Math.min(n - 1, i + 1);
            float dx = xs[b] - xs[a], dy = ys[b] - ys[a], len = Math.max(.0001f, (float) Math.hypot(dx, dy));
            nx[i] = -dy / len;
            ny[i] = dx / len;
        }
        for (int i = 0; i + 1 < n; i++) {
            float t = (float) i / (n - 1), u = (float) (i + 1) / (n - 1);
            int c = Draw.faded(Draw.lerp(first, last, t)), d = Draw.faded(Draw.lerp(first, last, u));
            float wc = (from + (to - from) * t) / 2, wd = (from + (to - from) * u) / 2;
            // Thinner than a pixel is drawn a pixel wide and fainter, or it breaks up.
            if (wc < f / 2) { c = Draw.alpha(c, (c >>> 24) / 255f * wc / (f / 2)); wc = f / 2; }
            if (wd < f / 2) { d = Draw.alpha(d, (d >>> 24) / 255f * wd / (f / 2)); wd = f / 2; }
            float[] p = {-wc - f / 2, -wc + f / 2, wc - f / 2, wc + f / 2}, q = {-wd - f / 2, -wd + f / 2, wd - f / 2, wd + f / 2};
            int[] tc = {Mesh.clear(c), c, c, Mesh.clear(c)}, td = {Mesh.clear(d), d, d, Mesh.clear(d)};
            for (int k = 0; k < 3; k++)
                mesh.quad(xs[i] + nx[i] * p[k], ys[i] + ny[i] * p[k], tc[k], xs[i] + nx[i] * p[k + 1], ys[i] + ny[i] * p[k + 1], tc[k + 1],
                        xs[i + 1] + nx[i + 1] * q[k + 1], ys[i + 1] + ny[i + 1] * q[k + 1], td[k + 1], xs[i + 1] + nx[i + 1] * q[k], ys[i + 1] + ny[i + 1] * q[k], td[k]);
        }
    }

    private static float clamp(float v) { return Math.max(0, Math.min(1, v)); }
}
