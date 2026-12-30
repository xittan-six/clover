package com.clover.ui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

/**
 * The mod's shapes, each submitted as one GUI element instead of a fill per strip.
 *
 * A shape may carry a second colour and a direction, which turns it into a gradient: the
 * colour of every vertex is worked out from where it sits, so a rounded card can run from
 * one tint at the top to another at the foot with true curved corners and no extra draws.
 */
record ShapeRenderState(Kind kind, Matrix3x2fc pose, int x, int y, int w, int h, int radius,
                        int corners, int colour, int colour2, int grad,
                        ScreenRectangle scissorArea, ScreenRectangle bounds)
        implements GuiElementRenderState {
    enum Kind { ROUNDED, RING, FRAME, CORNERS, BADGE, SLOT }

    /** Gradient directions. */
    static final int FLAT = 0, VERTICAL = 1, HORIZONTAL = 2, DIAGONAL = 3;

    static void submit(GuiGraphicsExtractor g, Kind kind, int x, int y, int w, int h,
                       int radius, int corners, int colour) {
        submit(g, kind, x, y, w, h, radius, corners, colour, colour, FLAT);
    }

    static void submit(GuiGraphicsExtractor g, Kind kind, int x, int y, int w, int h,
                       int radius, int corners, int colour, int colour2, int grad) {
        colour = Draw.faded(colour);
        colour2 = grad == FLAT ? colour : Draw.faded(colour2);
        if (w <= 0 || h <= 0 || (colour >>> 24 == 0 && colour2 >>> 24 == 0)) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        ScreenRectangle scissor = g.scissorStack.peek();
        ScreenRectangle bounds = new ScreenRectangle(x, y, w, h).transformMaxBounds(pose);
        if (scissor != null) bounds = bounds.intersection(scissor);
        if (bounds == null) return;
        // Conservative whole-shape bounds preserve painter order, including the
        // empty middle of rings. The vertices/alpha and vanilla GUI pipeline are unchanged.
        g.guiRenderState.addGuiElement(new ShapeRenderState(kind, pose, x, y, w, h,
                radius, corners, colour, colour2, grad, scissor, bounds));
    }

    @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }
    @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }

    @Override public void buildVertices(VertexConsumer out) {
        switch (kind) {
            case ROUNDED -> {
                // Body as three rectangles, corners as true quarter circles with a one-pixel
                // fade on the rim, so a curve is smooth at any GUI scale.
                int r = radius;
                rect(out, x + r, y, w - 2 * r, h);
                rect(out, x, y + r, r, h - 2 * r);
                rect(out, x + w - r, y + r, r, h - 2 * r);
                corner(out, x + r, y + r, r, Math.PI, (corners & 1) != 0, x, y);
                corner(out, x + w - r, y + r, r, Math.PI * 1.5, (corners & 2) != 0, x + w - r, y);
                corner(out, x + r, y + h - r, r, Math.PI * .5, (corners & 4) != 0, x, y + h - r);
                corner(out, x + w - r, y + h - r, r, 0, (corners & 8) != 0, x + w - r, y + h - r);
            }
            case RING -> {
                int r = radius;
                rect(out, x + r, y, w - 2 * r, 1);
                rect(out, x + r, y + h - 1, w - 2 * r, 1);
                rect(out, x, y + r, 1, h - 2 * r);
                rect(out, x + w - 1, y + r, 1, h - 2 * r);
                arc(out, x + r, y + r, r, Math.PI);
                arc(out, x + w - r, y + r, r, Math.PI * 1.5);
                arc(out, x + r, y + h - r, r, Math.PI * .5);
                arc(out, x + w - r, y + h - r, r, 0);
            }
            case FRAME -> {
                rect(out, x + 1, y, w - 2, 1);
                rect(out, x + 1, y + h - 1, w - 2, 1);
                rect(out, x, y + 1, 1, h - 2);
                rect(out, x + w - 1, y + 1, 1, h - 2);
            }
            case CORNERS -> {
                rect(out, x + 1, y, radius, 1);
                rect(out, x, y + 1, 1, radius);
                rect(out, x + w - 1 - radius, y, radius, 1);
                rect(out, x + w - 1, y + 1, 1, radius);
                rect(out, x + 1, y + h - 1, radius, 1);
                rect(out, x, y + h - 1 - radius, 1, radius);
                rect(out, x + w - 1 - radius, y + h - 1, radius, 1);
                rect(out, x + w - 1, y + h - 1 - radius, 1, radius);
            }
            case SLOT -> {
                // A tint that comes up over an item's slot, and a line under it with softer tips.
                int tint = Draw.alpha(colour, (colour >>> 24) / 255f * .45f), tip = Draw.alpha(colour, (colour >>> 24) / 255f * .4f);
                quad(out, x, y, colour & 0xFFFFFF, x, y + 12, tint, x + 18, y + 12, tint, x + 18, y, colour & 0xFFFFFF);
                rect(out, x + 1, y + 12, 16, 1);
                quad(out, x, y + 12, tip, x, y + 13, tip, x + 1, y + 13, tip, x + 1, y + 12, tip);
                quad(out, x + 17, y + 12, tip, x + 17, y + 13, tip, x + 18, y + 13, tip, x + 18, y + 12, tip);
            }
            case BADGE -> {
                rect(out, x + 4, y, w - 8, 2);
                rect(out, x + 2, y + 2, w - 4, 2);
                rect(out, x, y + 4, w, h - 8);
                rect(out, x + 2, y + h - 4, w - 4, 2);
                rect(out, x + 4, y + h - 2, w - 8, 2);
            }
        }
    }

    /** The colour at a point: flat, or the gradient's blend for where the point sits. */
    private int col(float px, float py) {
        if (grad == FLAT) return colour;
        float t = grad == DIAGONAL ? ((px - x) / Math.max(1f, w) + (py - y) / Math.max(1f, h)) / 2 : grad == VERTICAL ? (py - y) / Math.max(1f, h) : (px - x) / Math.max(1f, w);
        return Draw.lerp(colour, colour2, t);
    }

    /** One screen pixel in GUI units, so the soft rim is a pixel wide at any GUI scale. */
    private float pixel() {
        // No game (the geometry checks run without one): treat it as GUI scale 2, the common case.
        var mc = net.minecraft.client.Minecraft.getInstance();
        int scale = mc == null || mc.getWindow() == null ? 2 : Math.max(1, (int) mc.getWindow().getGuiScale());
        return 1f / scale;
    }

    /** Cosine and sine of each step of a circle, by how many steps a quarter has: every rounded box needs them every frame. */
    private static final float[][] TURNS = new float[49][];

    private static float[] turns(int n) {
        float[] t = TURNS[n];
        if (t != null) return t;
        t = new float[(n * 4 + n + 1) * 2];
        for (int i = 0; i < t.length / 2; i++) {
            double a = Math.PI / 2 * i / n;
            t[i * 2] = (float) Math.cos(a);
            t[i * 2 + 1] = (float) Math.sin(a);
        }
        return TURNS[n] = t;
    }

    private int segments(int r) {
        return Math.max(4, Math.min(48, Math.round(r * 2f / pixel() * .35f)));
    }

    /**
     * A filled quarter circle around (cx, cy), starting at angle a0 and turning a quarter.
     * Solid to a pixel short of the radius, then fading to clear over the last pixel. A
     * corner that is not rounded (a clipped card's cut edge) is a plain square.
     */
    private void corner(VertexConsumer out, int cx, int cy, int r, double a0, boolean round, int sqx, int sqy) {
        if (r <= 0) return;
        if (!round) {
            rect(out, sqx, sqy, r, r);
            return;
        }
        float f = Math.min(pixel(), r), inner = r - f;
        int n = segments(r), from = (int) Math.round(a0 / (Math.PI / 2)) * n;
        float[] turn = turns(n);
        int centre = col(cx, cy);
        for (int i = 0; i < n; i++) {
            int at = (from + i) * 2;
            float c0 = turn[at], s0 = turn[at + 1], c1 = turn[at + 2], s1 = turn[at + 3];
            float ax = cx + c0 * inner, ay = cy + s0 * inner, bx = cx + c1 * inner, by = cy + s1 * inner;
            float oax = cx + c0 * r, oay = cy + s0 * r, obx = cx + c1 * r, oby = cy + s1 * r;
            int ca = col(ax, ay), cb = col(bx, by);
            // The solid wedges, two to a quad: it is split from its first corner, the centre.
            if (i % 2 == 0) {
                float ex = bx, ey = by;
                int ce = cb;
                if (i + 1 < n) {
                    ex = cx + turn[at + 4] * inner;
                    ey = cy + turn[at + 5] * inner;
                    ce = col(ex, ey);
                }
                vertex(out, cx, cy, centre);
                vertex(out, ex, ey, ce);
                vertex(out, bx, by, cb);
                vertex(out, ax, ay, ca);
            }
            // The rim: full colour inside, clear outside.
            quad(out, ax, ay, ca, oax, oay, col(oax, oay) & 0x00FFFFFF,
                    obx, oby, col(obx, oby) & 0x00FFFFFF, bx, by, cb);
        }
    }

    /** A ring's quarter: a one-unit band at the radius, its soft edges half outside it so it is as strong as the sides. */
    private void arc(VertexConsumer out, int cx, int cy, int r, double a0) {
        if (r <= 0) return;
        float f = Math.min(pixel(), .5f);
        float outer = r, inner = Math.max(0, r - 1);
        int n = segments(r), from = (int) Math.round(a0 / (Math.PI / 2)) * n;
        float[] turn = turns(n);
        float[] radii = {Math.max(0, inner - f / 2), inner + f / 2, outer - f / 2, outer + f / 2};
        for (int i = 0; i < n; i++) {
            int at = (from + i) * 2;
            float c0 = turn[at], s0 = turn[at + 1], c1 = turn[at + 2], s1 = turn[at + 3];
            for (int k = 0; k < 3; k++) {
                float ax = cx + c0 * radii[k], ay = cy + s0 * radii[k];
                float bx = cx + c0 * radii[k + 1], by = cy + s0 * radii[k + 1];
                float qx = cx + c1 * radii[k + 1], qy = cy + s1 * radii[k + 1];
                float dx = cx + c1 * radii[k], dy = cy + s1 * radii[k];
                quad(out, ax, ay, edge(k, inner, ax, ay), bx, by, edge(k + 1, inner, bx, by),
                        qx, qy, edge(k + 1, inner, qx, qy), dx, dy, edge(k, inner, dx, dy));
            }
        }
    }

    /** The ring band's colour at step k: clear at its two edges, solid between. */
    private int edge(int k, float inner, float px, float py) {
        int c = col(px, py);
        boolean clear = k == 3 || (k == 0 && inner != 0);
        return clear ? c & 0x00FFFFFF : c;
    }

    /**
     * A quad turned the same way round as rect()'s. The GUI pipeline culls back faces, so a
     * curve piece wound the other way is silently not drawn.
     */
    private void quad(VertexConsumer out, float ax, float ay, int ac, float bx, float by, int bc,
                      float qx, float qy, int qc, float dx, float dy, int dc) {
        float cross = (bx - ax) * (qy - ay) - (by - ay) * (qx - ax);
        if (cross == 0) cross = (qx - ax) * (dy - ay) - (qy - ay) * (dx - ax);
        if (cross > 0) {
            vertex(out, dx, dy, dc);
            vertex(out, qx, qy, qc);
            vertex(out, bx, by, bc);
            vertex(out, ax, ay, ac);
        } else {
            vertex(out, ax, ay, ac);
            vertex(out, bx, by, bc);
            vertex(out, qx, qy, qc);
            vertex(out, dx, dy, dc);
        }
    }

    private void vertex(VertexConsumer out, float px, float py, int c) {
        out.addVertexWith2DPose(pose, px, py).setColor(c);
    }

    private void rect(VertexConsumer out, int left, int top, int width, int height) {
        if (width <= 0 || height <= 0) return;
        // Match ColoredRectangleRenderState's winding and ARGB conversion exactly.
        out.addVertexWith2DPose(pose, left, top).setColor(col(left, top));
        out.addVertexWith2DPose(pose, left, top + height).setColor(col(left, top + height));
        out.addVertexWith2DPose(pose, left + width, top + height).setColor(col(left + width, top + height));
        out.addVertexWith2DPose(pose, left + width, top).setColor(col(left + width, top));
    }
}
