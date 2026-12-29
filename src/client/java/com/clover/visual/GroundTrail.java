package com.clover.visual;

import com.clover.ui.Draw;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** A ribbon on the floor along a way, with arrows running down it, and the marker at its end. The Rift's guide and the Blood Room's trail use it. */
public final class GroundTrail {
    private static final int POINTS = 40;
    private static final double STEP = .5, ABOVE = .04, ARROWS = 3, ARROW = .45;
    /** Text further than this is drawn this far away instead, in the same direction. */
    private static final double FAR = 48;
    /** Right under the beam it would cross the whole screen. */
    private static final double UNDER = 5, BEAM = 14;

    /** The line's own points, on the floor, and how far each is from its end. */
    private List<Vec3> trail = List.of();
    private double[] left = {};

    public void clear() { trail = List.of(); }

    /** Puts the first stretch of the way on the floor under it. */
    public void lay(Minecraft mc, List<Vec3> way, double length) {
        List<Vec3> out = new ArrayList<>();
        double walked = 0, carry = STEP;
        for (int i = 1; i < way.size() && walked < length; i++) {
            Vec3 a = way.get(i - 1), b = way.get(i);
            double d = a.distanceTo(b);
            for (; carry <= d && walked + carry <= length; carry += STEP) out.add(floor(mc, a.lerp(b, carry / d)));
            carry -= d;
            walked += d;
        }
        // From the far end, so the arrows keep their pace as you walk and the near end moves.
        double[] from = new double[out.size()];
        double whole = 0;
        for (int i = 1; i < way.size(); i++) whole += way.get(i - 1).distanceTo(way.get(i));
        for (int i = 0; i < from.length; i++) from[i] = whole - (i + 1) * STEP;
        trail = out;
        left = from;
    }

    private static Vec3 floor(Minecraft mc, Vec3 p) {
        HitResult hit = mc.level.clip(new ClipContext(p.add(0, 1.1, 0), p.add(0, -2.5, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.ANY, mc.player));
        return hit.getType() == HitResult.Type.MISS ? p.add(0, ABOVE, 0) : hit.getLocation().add(0, ABOVE, 0);
    }

    public void draw(int c, double width, boolean arrows) {
        if (trail.size() < 2) return;
        List<Vec3> t = trail;
        double[] l = left;
        double half = width / 200;
        float time = (System.currentTimeMillis() % 100_000) / 1000f;
        Gizmos.addGizmo((GizmoPrimitives out, float alpha) -> {
            int n = t.size();
            Vec3[] side = new Vec3[n];
            Vec3 last = new Vec3(1, 0, 0);
            for (int i = 0; i < n; i++) {
                Vec3 way = t.get(Math.min(n - 1, i + 1)).subtract(t.get(Math.max(0, i - 1)));
                double flat = Math.hypot(way.x, way.z);
                // Straight up or down has no sideways; keep the last one.
                if (flat > .05) last = new Vec3(-way.z / flat, 0, way.x / flat);
                side[i] = last.scale(half);
            }
            for (int i = 1; i < n; i++) {
                Vec3 a = t.get(i - 1), b = t.get(i);
                float fade = fade(i, n);
                out.addQuad(a.add(side[i - 1]), a.subtract(side[i - 1]), b.subtract(side[i]), b.add(side[i]), Draw.alpha(c, .5f * fade));
                out.addLine(a.add(side[i - 1]), b.add(side[i]), Draw.alpha(c, .95f * fade), 2);
                out.addLine(a.subtract(side[i - 1]), b.subtract(side[i]), Draw.alpha(c, .95f * fade), 2);
            }
            if (!arrows) return;
            int light = Draw.lerp(c, 0xFFFFFFFF, .75f);
            for (int i = 1; i < n - 1; i++) {
                // An arrow sits wherever the distance left passes a multiple of the gap, which slides forward with time.
                double a = (l[i] + time * 2.5) / ARROWS, b = (l[i + 1] + time * 2.5) / ARROWS;
                if (Math.floor(a) == Math.floor(b)) continue;
                double at = (a - Math.floor(a)) / (a - b);
                Vec3 tip = t.get(i).lerp(t.get(i + 1), at).add(0, .02, 0), way = t.get(i + 1).subtract(t.get(i)).normalize().scale(ARROW);
                Vec3 wing = side[i].scale(.8);
                int shade = Draw.alpha(light, .95f * fade(i, n));
                out.addLine(tip, tip.subtract(way).add(wing), shade, 3);
                out.addLine(tip, tip.subtract(way).subtract(wing), shade, 3);
            }
        });
    }

    /** In from your feet and out at the far end. */
    private static float fade(int i, int n) {
        return Math.min(1, i / 4f) * Math.min(1, (n - i) / Math.min(n, 16f));
    }

    /** A ring on the floor, a beam that thins out upwards, and a name that stays readable from afar. */
    public static void stop(Vec3 at, Vec3 eye, int c, String name, String detail, boolean top) {
        double far = at.distanceTo(eye), pulse = .75 + .12 * Math.sin(System.currentTimeMillis() / 300.0);
        float solid = (c >>> 24) / 255f;
        var mark = Gizmos.addGizmo((GizmoPrimitives out, float alpha) -> {
            Vec3 floor = at.add(0, ABOVE, 0);
            Vec3[] ring = new Vec3[POINTS + 1];
            for (int i = 0; i <= POINTS; i++) {
                double turn = Math.PI * 2 * (i % POINTS) / POINTS;
                ring[i] = floor.add(Math.cos(turn) * pulse, 0, Math.sin(turn) * pulse);
            }
            out.addTriangleFan(ring, Draw.alpha(c, .25f * solid));
            for (int i = 0; i < POINTS; i++) out.addLine(ring[i], ring[i + 1], c, 3);
            // The beam starts over your head, not across the thing you came for.
            if (Math.hypot(at.x - eye.x, at.z - eye.z) > UNDER) for (int i = 0; i < 8; i++)
                out.addLine(at.add(0, 3 + BEAM * i / 8, 0), at.add(0, 3 + BEAM * (i + 1) / 8, 0), Draw.alpha(c, solid * (1 - i / 8f) * .8f), 4);
        });
        Vec3 text = at.add(0, 2.5, 0);
        if (far > FAR) text = eye.add(text.subtract(eye).normalize().scale(FAR));
        float scale = (float) Math.max(.5, Math.min(far, FAR) * .035);
        var label = Gizmos.billboardText(detail.isEmpty() ? name : name + "  " + detail, text, TextGizmo.Style.forColorAndCentered(Draw.alpha(0xFFFFFFFF, solid)).withScale(scale));
        if (!top) return;
        mark.setAlwaysOnTop();
        label.setAlwaysOnTop();
    }
}
