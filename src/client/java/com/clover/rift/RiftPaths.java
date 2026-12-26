package com.clover.rift;

import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.BiPredicate;

/**
 * The ways you can walk in the Rift: points on the ground and which lead to which.
 *
 * The points are SkyHanni's (see UPSTREAM-CREDITS.md). Each line of paths.txt is one, "x y z" and
 * then the points it leads to by line number, with "!" in front of a portal or pad.
 */
final class RiftPaths {
    private static final double PORTAL_COST = 5, UNREACHABLE = Double.MAX_VALUE;
    /** How far you may be from a point to join the way there, and how many are considered. */
    private static final double JOIN = 40;
    private static final int CANDIDATES = 10;
    /** What a wall in between, or a block of climbing, costs when choosing where to join. */
    private static final double WALL = 25, CLIMB = 2;

    private record Edge(int to, double cost, boolean portal) { }

    /** Where to walk, how far it is in all, and whether it ends at a portal instead of the place itself. */
    record Route(List<Vec3> points, double length, boolean portal, Vec3 goal) { }

    private final List<Vec3> points = new ArrayList<>();
    private final List<List<Edge>> out = new ArrayList<>(), in = new ArrayList<>();

    /** From every point to the nearest of the places last asked for. */
    private List<Vec3> targets = List.of();
    private double[] cost = {};
    private int[] next = {}, toward = {};

    RiftPaths() {
        List<String[]> rows = new ArrayList<>();
        try (InputStream file = RiftPaths.class.getResourceAsStream("/assets/clover/rift/paths.txt")) {
            if (file == null) throw new IOException("missing");
            BufferedReader reader = new BufferedReader(new InputStreamReader(file, StandardCharsets.UTF_8));
            for (String line; (line = reader.readLine()) != null; ) if (!line.isBlank()) rows.add(line.split(" "));
        } catch (IOException e) {
            throw new IllegalStateException("Clover's Rift paths are broken", e);
        }
        for (String[] row : rows) {
            points.add(RiftStep.centred(Double.parseDouble(row[0]), Double.parseDouble(row[1]), Double.parseDouble(row[2])));
            out.add(new ArrayList<>());
            in.add(new ArrayList<>());
        }
        for (int i = 0; i < rows.size(); i++) for (int j = 3; j < rows.get(i).length; j++) {
            String word = rows.get(i)[j];
            boolean portal = word.startsWith("!");
            int to = Integer.parseInt(portal ? word.substring(1) : word);
            double cost = portal ? PORTAL_COST : points.get(i).distanceTo(points.get(to));
            out.get(i).add(new Edge(to, cost, portal));
            in.get(to).add(new Edge(i, cost, portal));
        }
    }

    int size() { return points.size(); }

    private int nearest(Vec3 at) {
        int best = 0;
        for (int i = 1; i < points.size(); i++) if (points.get(i).distanceToSqr(at) < points.get(best).distanceToSqr(at)) best = i;
        return best;
    }

    /** Walks backwards from the places, so one pass answers from anywhere. */
    private void aim(List<Vec3> places) {
        if (places.equals(targets)) return;
        targets = List.copyOf(places);
        int n = points.size();
        cost = new double[n];
        next = new int[n];
        toward = new int[n];
        Arrays.fill(cost, UNREACHABLE);
        Arrays.fill(next, -1);
        record Visit(int point, double cost) { }
        PriorityQueue<Visit> queue = new PriorityQueue<>(Comparator.comparingDouble(Visit::cost));
        for (int t = 0; t < places.size(); t++) {
            int end = nearest(places.get(t));
            double d = points.get(end).distanceTo(places.get(t));
            if (d >= cost[end]) continue;
            cost[end] = d;
            toward[end] = t;
            queue.add(new Visit(end, d));
        }
        while (!queue.isEmpty()) {
            Visit v = queue.poll();
            if (v.cost > cost[v.point]) continue;
            for (Edge e : in.get(v.point)) {
                double c = v.cost + e.cost;
                if (c >= cost[e.to]) continue;
                cost[e.to] = c;
                next[e.to] = v.point;
                toward[e.to] = toward[v.point];
                queue.add(new Visit(e.to, c));
            }
        }
    }

    /** The shortest way to whichever place is nearest on foot, or null when none leads there from here. */
    Route route(Vec3 from, List<Vec3> places, BiPredicate<Vec3, Vec3> clear) {
        if (places.isEmpty()) return null;
        aim(places);
        int straight = -1;
        for (int t = 0; t < places.size(); t++) {
            double d = from.distanceTo(places.get(t));
            if (d < 12 && (straight < 0 || d < from.distanceTo(places.get(straight))) && clear.test(from, places.get(t))) straight = t;
        }
        if (straight >= 0) return new Route(List.of(from, places.get(straight)), from.distanceTo(places.get(straight)), false, places.get(straight));

        List<Integer> near = new ArrayList<>();
        for (int i = 0; i < points.size(); i++) if (cost[i] != UNREACHABLE && points.get(i).distanceToSqr(from) < JOIN * JOIN) near.add(i);
        near.sort(Comparator.comparingDouble(i -> points.get(i).distanceToSqr(from)));
        int start = -1;
        double best = UNREACHABLE;
        for (int i : near.subList(0, Math.min(CANDIDATES, near.size()))) {
            Vec3 p = points.get(i);
            double c = cost[i] + from.distanceTo(p) + Math.abs(from.y - p.y) * CLIMB + (clear.test(from, p) ? 0 : WALL);
            if (c < best) { best = c; start = i; }
        }
        if (start < 0) return null;

        List<Vec3> way = new ArrayList<>(List.of(from));
        boolean portal = false;
        int at = start;
        while (true) {
            way.add(points.get(at));
            int to = next[at];
            if (to < 0) break;
            portal = leapt(at, to);
            if (portal) break;
            at = to;
        }
        if (!portal) way.add(places.get(toward[start]));
        return new Route(List.copyOf(way), cost[start] + from.distanceTo(points.get(start)), portal, places.get(toward[start]));
    }

    /** How far it is on foot from where /warp rift leaves you. */
    double fromSpawn(List<Vec3> places) {
        aim(places);
        return cost[0];
    }

    private boolean leapt(int from, int to) {
        for (Edge e : out.get(from)) if (e.to == to) return e.portal;
        return false;
    }
}
