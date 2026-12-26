package com.clover.rift;

import com.clover.ui.Draw;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoPrimitives;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * The line on the ground to where the step in hand is, and the marker at its end.
 *
 * The line lies on the floor and is hidden by whatever is in front of it. Only the marker can show
 * through walls, and that can be turned off.
 */
final class RiftTrail {
    private RiftTrail() { }

    private static final int EVERY = 4, POINTS = 40;
    private static final double STEP = .5, ABOVE = .04, ARROWS = 3, ARROW = .45;
    /** Text further than this is drawn this far away instead, in the same direction. */
    private static final double FAR = 48;
    /** Right under the beam it would cross the whole screen. */
    private static final double UNDER = 5;
    private static final double BEAM = 14, OTHERS = 48;
    /** How near a course you have to be for it to take over from the line, and how much of it shows. */
    private static final double COURSE = 14, LOST = 14;
    private static final int AHEAD = 6, RACE_AHEAD = 12;
    /** How much shorter the way from /warp rift must be to be worth mentioning. */
    private static final double WARP_SAVES = 60;

    private static boolean line = true, arrows = true, marker = true, through = true;
    private static int colour = 0xFFB16CFF;
    private static double width = 40, length = 48;

    private static RiftPaths paths;
    private static RiftPaths.Route route;
    /** The line's own points, on the floor, and how far each is from its end. */
    private static List<Vec3> trail = List.of();
    private static double[] left = {};
    private static int ticks, courseAt = -1;
    private static RiftStep courseOf;

    static List<Setting> settings() {
        return List.of(
                new Setting.Section("Line on the ground", "Follows the paths to your next stop."),
                new Setting.Toggle("Ground line", "Show the way there on the floor.", () -> line, v -> line = v),
                new Setting.Color("Line colour", "The line and its marker.", () -> colour, v -> colour = v),
                new Setting.Slider("Line width", "How wide the line is.", 10, 100, 5, () -> width, v -> width = v, "%"),
                new Setting.Slider("Line length", "How many blocks ahead it shows.", 16, 96, 4, () -> length, v -> length = v, "m"),
                new Setting.Toggle("Moving arrows", "Arrows that run along the line.", () -> arrows, v -> arrows = v),
                new Setting.Section("Marker"),
                new Setting.Toggle("Destination marker", "A beam and a name at your next stop.", () -> marker, v -> marker = v),
                new Setting.Toggle("Marker through walls", "See the marker from anywhere.", () -> through, v -> through = v));
    }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RiftTrail::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    static int colour() { return Setting.Color.live(colour); }

    /** The way last found, unless the step it was for has made room for another since. */
    private static RiftPaths.Route route() { return route != null && RiftGuide.targets().contains(route.goal()) ? route : null; }

    /** Blocks to walk, or -1 when no way is known. */
    static double distance() { return route() == null ? -1 : route.length(); }

    /** What the line leads to: the place's name, or that a portal comes first. */
    static String label() {
        RiftStep s = RiftGuide.current();
        if (route() == null || s == null) return "";
        for (RiftStep.Place p : s.at()) if (p.pos().equals(route.goal())) return p.label();
        return s.course().equals("buttons") ? "Button" : s.title();
    }

    /** Whether /warp rift is the better way, or the only one. */
    static boolean warp() {
        if (paths == null || RiftGuide.targets().isEmpty() || !RiftGuide.here()) return false;
        return route() == null || route.length() > paths.fromSpawn(RiftGuide.targets()) + WARP_SAVES;
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || !RiftGuide.enabled || !RiftGuide.here() || RiftGuide.current() == null) {
            route = null;
            trail = List.of();
            return;
        }
        if (++ticks % EVERY != 0) return;
        if (paths == null) paths = new RiftPaths();
        Vec3 me = mc.player.position();
        route = paths.route(me, RiftGuide.targets(), (a, b) -> clear(mc, a, b));
        follow(me, RiftGuide.current());
        lay(mc);
    }

    private static boolean clear(Minecraft mc, Vec3 a, Vec3 b) {
        return mc.level.clip(new ClipContext(a.add(0, 1.2, 0), b.add(0, 1.2, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
    }

    /** Puts the first stretch of the way on the floor under it. */
    private static void lay(Minecraft mc) {
        if (route == null || !line) { trail = List.of(); return; }
        List<Vec3> out = new ArrayList<>(), way = route.points();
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

    /** Where you are on a course. A maze folds back on itself, so it moves on in order rather than to the nearest point. */
    private static void follow(Vec3 me, RiftStep s) {
        List<Vec3> course = RiftGuide.course(s);
        if (course.isEmpty() || s.course().equals("buttons")) { courseAt = -1; return; }
        if (courseOf != s) courseAt = -1;
        courseOf = s;
        if (courseAt >= 0 && course.get(courseAt).distanceTo(me) > LOST) courseAt = -1;
        if (courseAt < 0) {
            double best = COURSE;
            // The race ends where it starts, and arriving there means the start.
            int until = s.course().equals("race") ? course.size() - 5 : course.size();
            for (int i = 0; i < until; i++) if (course.get(i).distanceTo(me) < best) {
                best = course.get(i).distanceTo(me);
                courseAt = i;
            }
            return;
        }
        for (int i = Math.min(courseAt + 4, course.size() - 1); i > courseAt; i--) {
            Vec3 p = course.get(i);
            if (Math.hypot(p.x - me.x, p.z - me.z) < 1.6 && Math.abs(p.y - me.y) < 4) { courseAt = i; return; }
        }
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        RiftStep s = RiftGuide.current();
        if (mc.player == null || s == null || !RiftGuide.enabled || !RiftGuide.here()) return;
        int c = colour();
        Vec3 eye = mc.player.getEyePosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        List<Vec3> course = RiftGuide.course(s);
        if (s.course().equals("buttons")) {
            for (Vec3 b : course) if (!RiftGuide.pressed().contains(b) && b.distanceToSqr(eye) < OTHERS * OTHERS) box(b, c, .25f);
        } else if (courseAt >= 0 && courseOf == s && courseAt < course.size()) course(course, c, s.course().equals("race"));
        if (line && courseAt < 0 && route() != null && trail.size() > 1) ribbon(c);
        if (marker) markers(s, eye, c);
    }

    private static void ribbon(int c) {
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

    private static void course(List<Vec3> course, int c, boolean race) {
        int end = Math.min(course.size() - 1, courseAt + (race ? RACE_AHEAD : AHEAD));
        for (int i = courseAt; i < end; i++) {
            float fade = 1 - (i - courseAt) / (float) (race ? RACE_AHEAD : AHEAD) * .7f;
            // Block corners in, block tops out: the line runs just over what you stand on.
            double up = race ? .5 : 1.1;
            Gizmos.line(course.get(i).add(0, up, 0), course.get(i + 1).add(0, up, 0), Draw.alpha(c, fade), race ? 6 : 3);
            if (!race) box(course.get(i + 1), i == courseAt ? 0xFF55FF55 : c, .35f * fade);
        }
    }

    /** Outlines the block a point is in. */
    private static void box(Vec3 at, int c, float fill) {
        Vec3 low = new Vec3(Math.floor(at.x), Math.floor(at.y), Math.floor(at.z));
        Gizmos.cuboid(new AABB(low, low.add(1, 1, 1)).inflate(.01), GizmoStyle.strokeAndFill(c, 2, Draw.alpha(c, fill)));
    }

    private static void markers(RiftStep s, Vec3 eye, int c) {
        Vec3 aim = null;
        if (route() != null && !s.course().equals("buttons")) {
            aim = route.portal() ? route.points().getLast() : route.goal();
            stop(aim, eye, c, route.portal() ? "Step in for " + label() : label(), Math.max(1, Math.round(route.length())) + "m", through);
        }
        for (int i = 0; i < s.at().size(); i++) {
            RiftStep.Place p = s.at().get(i);
            if (p.pos().equals(aim) || !RiftGuide.targets().contains(p.pos()) || p.pos().distanceToSqr(eye) > OTHERS * OTHERS) continue;
            stop(p.pos(), eye, Draw.alpha(c, .6f), p.label(), "", false);
        }
    }

    /** A ring on the floor, a beam that thins out upwards, and a name that stays readable from afar. */
    private static void stop(Vec3 at, Vec3 eye, int c, String name, String detail, boolean top) {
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
