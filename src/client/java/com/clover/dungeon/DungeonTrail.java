package com.clover.dungeon;

import com.clover.visual.GroundTrail;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Leads you through the rooms on the map to one spot, along the shortest way on foot. */
final class DungeonTrail {
    /** Off the trail by this much, or after this long, the way is looked for again. */
    private static final double LOST = 5;
    private static final long AGAIN_MS = 2500, SLICE = 2_000_000, HURRY = 8_000_000;

    private DungeonWalk search;
    private Vec3 goal;
    private List<Vec3> way = List.of();
    private long searchedAt;
    private double far;
    private final GroundTrail trail = new GroundTrail();

    void lose() {
        search = null;
        goal = null;
        way = List.of();
        searchedAt = 0;
        trail.clear();
    }

    /** Every tick: goes on with a search, faster while there is nothing to show yet. True once it has an answer. */
    boolean think() {
        if (search == null || !search.go(way.isEmpty() ? HURRY : SLICE)) return false;
        way = search.found();
        search = null;
        return true;
    }

    /** Whether it is still without a way. */
    boolean empty() { return way.isEmpty(); }

    /** Keeps to the way last found while you are on it, and looks for a new one when you aren't. */
    void lead(Minecraft mc, DungeonGrid grid, Supplier<DungeonGrid.Way> rooms, Vec3 to, double length) {
        if (!to.equals(goal)) {
            lose();
            goal = to;
        }
        Vec3 me = mc.player.position();
        long now = System.currentTimeMillis();
        int next = 0;
        double near = Double.MAX_VALUE;
        Vec3 on = null;
        for (int i = 1; i < way.size(); i++) {
            Vec3 a = way.get(i - 1), b = way.get(i), along = b.subtract(a);
            Vec3 p = a.add(along.scale(Math.clamp(me.subtract(a).dot(along) / Math.max(1e-6, along.lengthSqr()), 0, 1)));
            double d = p.distanceTo(me);
            if (d < near) {
                near = d;
                next = i;
                on = p;
            }
        }
        if (search == null && (near > LOST || now - searchedAt > AGAIN_MS) && now - searchedAt > 300) {
            DungeonGrid.Way in = rooms.get();
            searchedAt = now;
            // A doorway or a wall is in no room of the map: the old way does until you are through.
            if (in != null) {
                search = new DungeonWalk(mc.level, grid, in, me, to);
                // A short way is often found at once, and then there is nothing to wait for.
                if (way.isEmpty() && think()) {
                    lead(mc, grid, rooms, to, length);
                    return;
                }
            }
        }
        if (on == null || near > LOST * 3) {
            trail.clear();
            far = me.distanceTo(to);
            return;
        }
        List<Vec3> rest = new ArrayList<>(way.subList(next, way.size()));
        rest.addFirst(on);
        far = near;
        for (int i = 1; i < rest.size(); i++) far += rest.get(i - 1).distanceTo(rest.get(i));
        trail.lay(mc, rest, length);
    }

    void draw(Minecraft mc, int colour, double width, boolean arrows, boolean marker, String name, Vec3 at, boolean through) {
        trail.draw(colour, width, arrows);
        if (marker) GroundTrail.stop(at, mc.player.getEyePosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)), colour, name, Math.max(1, Math.round(far)) + "m", through);
    }
}
