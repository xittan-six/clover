package com.clover.rift;

import com.clover.ui.Draw;
import com.clover.ui.Setting;
import com.clover.visual.GroundTrail;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * The line on the ground to where the step in hand is, and the marker at its end.
 *
 * The line lies on the floor and is hidden by whatever is in front of it. Only the marker can show
 * through walls, and that can be turned off.
 */
final class RiftTrail {
    private RiftTrail() { }

    private static final int EVERY = 4;
    private static final double OTHERS = 48;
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
    private static final GroundTrail TRAIL = new GroundTrail();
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
            TRAIL.clear();
            return;
        }
        if (++ticks % EVERY != 0) return;
        if (paths == null) paths = new RiftPaths();
        Vec3 me = mc.player.position();
        route = paths.route(me, RiftGuide.targets(), (a, b) -> clear(mc, a, b));
        follow(me, RiftGuide.current());
        if (route == null || !line) TRAIL.clear();
        else TRAIL.lay(mc, route.points(), length);
    }

    private static boolean clear(Minecraft mc, Vec3 a, Vec3 b) {
        return mc.level.clip(new ClipContext(a.add(0, 1.2, 0), b.add(0, 1.2, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mc.player)).getType() == HitResult.Type.MISS;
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
        if (line && courseAt < 0 && route() != null) TRAIL.draw(c, width, arrows);
        if (marker) markers(s, eye, c);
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
            GroundTrail.stop(aim, eye, c, route.portal() ? "Step in for " + label() : label(), Math.max(1, Math.round(route.length())) + "m", through);
        }
        for (int i = 0; i < s.at().size(); i++) {
            RiftStep.Place p = s.at().get(i);
            if (p.pos().equals(aim) || !RiftGuide.targets().contains(p.pos()) || p.pos().distanceToSqr(eye) > OTHERS * OTHERS) continue;
            GroundTrail.stop(p.pos(), eye, Draw.alpha(c, .6f), p.label(), "", false);
        }
    }
}
