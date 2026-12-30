package com.clover.ui;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;

import java.util.Arrays;

/**
 * Curved shapes {@link ShapeRenderState} has no kind for: a pool of light, a slice of a ring,
 * a smooth line and the area under it. Each is a list of coloured quads sent as one element,
 * with edges that fade over a screen pixel so they are smooth at any GUI scale.
 */
final class Mesh {
    private float[] xy = new float[256];
    private int[] colours = new int[128];
    private int vertices;
    private float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE;

    private record State(Matrix3x2fc pose, float[] xy, int[] colours, ScreenRectangle scissorArea,
                         ScreenRectangle bounds) implements GuiElementRenderState {
        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI; }
        @Override public TextureSetup textureSetup() { return TextureSetup.noTexture(); }
        @Override public void buildVertices(VertexConsumer out) {
            for (int i = 0; i < colours.length; i++)
                out.addVertexWith2DPose(pose, xy[i * 2], xy[i * 2 + 1]).setColor(colours[i]);
        }
    }

    private void vertex(float x, float y, int colour) {
        if (vertices == colours.length) {
            colours = Arrays.copyOf(colours, vertices * 2);
            xy = Arrays.copyOf(xy, vertices * 4);
        }
        xy[vertices * 2] = x;
        xy[vertices * 2 + 1] = y;
        colours[vertices++] = colour;
        minX = Math.min(minX, x); minY = Math.min(minY, y);
        maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
    }

    /** Four corners in order round the quad, either way: the pipeline culls back faces, so they are turned to face it. */
    void quad(float ax, float ay, int ac, float bx, float by, int bc,
                      float cx, float cy, int cc, float dx, float dy, int dc) {
        float area = (cx - ax) * (dy - by) - (cy - ay) * (dx - bx);
        if (area > 0) {
            vertex(dx, dy, dc); vertex(cx, cy, cc); vertex(bx, by, bc); vertex(ax, ay, ac);
        } else {
            vertex(ax, ay, ac); vertex(bx, by, bc); vertex(cx, cy, cc); vertex(dx, dy, dc);
        }
    }

    /** Done with adding to it: cut to size, so that it can be drawn again and again without a copy. */
    Mesh keep() {
        xy = Arrays.copyOf(xy, vertices * 2);
        colours = Arrays.copyOf(colours, vertices);
        kept = true;
        return this;
    }

    private boolean kept;

    void submit(GuiGraphicsExtractor g) {
        if (vertices == 0) return;
        Matrix3x2f pose = new Matrix3x2f(g.pose());
        ScreenRectangle scissor = g.scissorStack.peek();
        int x = (int) Math.floor(minX), y = (int) Math.floor(minY);
        ScreenRectangle bounds = new ScreenRectangle(x, y, (int) Math.ceil(maxX) - x, (int) Math.ceil(maxY) - y).transformMaxBounds(pose);
        if (scissor != null) bounds = bounds.intersection(scissor);
        if (bounds == null) return;
        g.guiRenderState.addGuiElement(new State(pose, kept ? xy : Arrays.copyOf(xy, vertices * 2), kept ? colours : Arrays.copyOf(colours, vertices), scissor, bounds));
    }

    static int clear(int colour) { return colour & 0x00FFFFFF; }

    static float pixel() { return 1f / Math.max(1, CloverFont.guiScale()); }

    /** A soft round light, {@code colour} in the middle and nothing at {@code r}. */
    static void light(GuiGraphicsExtractor g, float cx, float cy, float r, int colour) {
        colour = Draw.faded(colour);
        if (colour >>> 24 == 0) return;
        Mesh m = new Mesh();
        int n = 32, mid = Draw.alpha(colour, (colour >>> 24) / 255f * .34f);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n, b = Math.PI * 2 * (i + 1) / n;
            float ax = (float) Math.cos(a) * r, ay = (float) Math.sin(a) * r, bx = (float) Math.cos(b) * r, by = (float) Math.sin(b) * r;
            m.quad(cx, cy, colour, cx + ax * .5f, cy + ay * .5f, mid, cx + bx * .5f, cy + by * .5f, mid, cx, cy, colour);
            m.quad(cx + ax * .5f, cy + ay * .5f, mid, cx + ax, cy + ay, clear(colour),
                    cx + bx, cy + by, clear(colour), cx + bx * .5f, cy + by * .5f, mid);
        }
        m.submit(g);
    }

    /** Four heart-shaped leaves about a point, {@code r} from the middle to a leaf's tip. */
    static void leaves(GuiGraphicsExtractor g, float cx, float cy, float r, int colour) {
        Mesh m = new Mesh();
        float lobe = r * .28f, out = r * .72f, side = r * .23f;
        for (int q = 0; q < 4; q++) {
            float dx = q % 2 == 0 ? -.7071f : .7071f, dy = q < 2 ? -.7071f : .7071f, px = -dy, py = dx;
            float tipX = cx + dx * r * .10f, tipY = cy + dy * r * .10f;
            float lx = cx + dx * out + px * side, ly = cy + dy * out + py * side, rx = cx + dx * out - px * side, ry = cy + dy * out - py * side;
            m.disc(lx, ly, lobe, colour);
            m.disc(rx, ry, lobe, colour);
            // The body, from the point at the middle out to the widest part of both lobes.
            float wide = side + lobe * .86f, at = out - lobe * .5f;
            m.quad(tipX, tipY, colour, cx + dx * at + px * wide, cy + dy * at + py * wide, colour,
                    cx + dx * out, cy + dy * out, colour, cx + dx * at - px * wide, cy + dy * at - py * wide, colour);
        }
        m.submit(g);
    }

    private void disc(float cx, float cy, float r, int colour) {
        float f = Math.min(pixel(), r), in = r - f / 2, edge = r + f / 2;
        for (int i = 0; i < 12; i++) {
            double a = Math.PI * 2 * i / 12, b = Math.PI * 2 * (i + 1) / 12;
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b);
            quad(cx, cy, colour, cx + ca * in, cy + sa * in, colour, cx + cb * in, cy + sb * in, colour, cx, cy, colour);
            quad(cx + ca * in, cy + sa * in, colour, cx + ca * edge, cy + sa * edge, clear(colour),
                    cx + cb * edge, cy + sb * edge, clear(colour), cx + cb * in, cy + sb * in, colour);
        }
    }

    /** Part of a ring between two radii. Angles in turns, clockwise from the top. */
    static void slice(GuiGraphicsExtractor g, float cx, float cy, float inner, float outer, float from, float to, int colour) {
        colour = Draw.faded(colour);
        if (colour >>> 24 == 0 || to <= from) return;
        Mesh m = new Mesh();
        float f = pixel();
        float[] radii = {inner - f / 2, inner + f / 2, outer - f / 2, outer + f / 2};
        int[] tone = {clear(colour), colour, colour, clear(colour)};
        int n = Math.max(2, Math.round((to - from) * 96));
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * (from + (to - from) * i / n - .25), b = Math.PI * 2 * (from + (to - from) * (i + 1) / n - .25);
            float ca = (float) Math.cos(a), sa = (float) Math.sin(a), cb = (float) Math.cos(b), sb = (float) Math.sin(b);
            for (int k = 0; k < 3; k++)
                m.quad(cx + ca * radii[k], cy + sa * radii[k], tone[k], cx + ca * radii[k + 1], cy + sa * radii[k + 1], tone[k + 1],
                        cx + cb * radii[k + 1], cy + sb * radii[k + 1], tone[k + 1], cx + cb * radii[k], cy + sb * radii[k], tone[k]);
        }
        m.submit(g);
    }

    /** A line through the points, {@code width} thick with soft edges. */
    static void line(GuiGraphicsExtractor g, float[] xs, float[] ys, float width, int colour) {
        colour = Draw.faded(colour);
        if (colour >>> 24 == 0 || xs.length < 2) return;
        Mesh m = new Mesh();
        float f = pixel(), half = width / 2;
        float[] offsets = {-half - f, -half, half, half + f};
        int[] tone = {clear(colour), colour, colour, clear(colour)};
        float[] nx = new float[xs.length], ny = new float[xs.length];
        for (int i = 0; i < xs.length; i++) {
            int a = Math.max(0, i - 1), b = Math.min(xs.length - 1, i + 1);
            float dx = xs[b] - xs[a], dy = ys[b] - ys[a], len = Math.max(.0001f, (float) Math.hypot(dx, dy));
            nx[i] = -dy / len;
            ny[i] = dx / len;
        }
        for (int i = 0; i + 1 < xs.length; i++) for (int k = 0; k < 3; k++)
            m.quad(xs[i] + nx[i] * offsets[k], ys[i] + ny[i] * offsets[k], tone[k],
                    xs[i] + nx[i] * offsets[k + 1], ys[i] + ny[i] * offsets[k + 1], tone[k + 1],
                    xs[i + 1] + nx[i + 1] * offsets[k + 1], ys[i + 1] + ny[i + 1] * offsets[k + 1], tone[k + 1],
                    xs[i + 1] + nx[i + 1] * offsets[k], ys[i + 1] + ny[i + 1] * offsets[k], tone[k]);
        m.submit(g);
    }

    /** The space between a line and {@code base}, running from one colour at the line to another at the base. */
    static void area(GuiGraphicsExtractor g, float[] xs, float[] ys, float base, int top, int foot) {
        top = Draw.faded(top);
        foot = Draw.faded(foot);
        Mesh m = new Mesh();
        for (int i = 0; i + 1 < xs.length; i++)
            m.quad(xs[i], ys[i], top, xs[i], base, foot, xs[i + 1], base, foot, xs[i + 1], ys[i + 1], top);
        m.submit(g);
    }
}
