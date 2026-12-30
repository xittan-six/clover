package com.clover.dungeon;

import com.clover.dungeon.DungeonGrid.Cell;
import com.clover.dungeon.DungeonGrid.Door;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.PriorityQueue;
import java.util.stream.IntStream;

/**
 * Finds the shortest way on foot through the rooms on the map, whichever of them it takes. A search is spread over ticks, so it never holds
 * up a frame. Where the world isn't loaded yet, the rest goes from door to door.
 */
final class DungeonWalk {
    private static final float NONE = Float.NaN, SLAB = .57f, CLIMB = 1.26f;
    private static final int DROP = 8, MOST = 80_000, NEAR = 3, AHEAD = 48;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private record Node(float f, long at) { }

    private final ClientLevel level;
    private final DungeonGrid grid;
    private final DungeonGrid.Way way;
    private final Vec3 from, goal;
    /** Which room a cell is in, how far it is at least from each door, and which door comes after it, or -1 for none. */
    private final int[] rooms = new int[WIDE * WIDE];
    private static final int WIDE = 32, OFF = 8;
    /** The doors of each room. */
    private final int[][] doorsOf;
    private final double[] rest;
    private final int[] after;
    /** Doorways count as open: one that is still shut opens on the way. */
    private final LongOpenHashSet doorways = new LongOpenHashSet();

    private final Long2FloatOpenHashMap heights = new Long2FloatOpenHashMap(), tops = new Long2FloatOpenHashMap(), cost = new Long2FloatOpenHashMap();
    private final Long2LongOpenHashMap came = new Long2LongOpenHashMap();
    private final LongOpenHashSet done = new LongOpenHashSet();
    private final PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Float.compare(a.f, b.f));
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
    private long best = Long.MIN_VALUE;
    private double bestLeft = Double.MAX_VALUE;
    private List<Vec3> found;

    DungeonWalk(ClientLevel level, DungeonGrid grid, DungeonGrid.Way way, Vec3 from, Vec3 goal) {
        this.level = level;
        this.grid = grid;
        this.way = way;
        this.from = from;
        this.goal = goal;
        Arrays.fill(rooms, -1);
        for (int i = way.rooms().size() - 1; i >= 0; i--) for (Cell c : way.rooms().get(i)) {
            int at = index(c.x(), c.z());
            if (at >= 0) rooms[at] = i;
        }
        List<Door> doors = way.doors();
        doorsOf = new int[way.rooms().size()][];
        for (int r = 0; r < doorsOf.length; r++) {
            int room = r;
            doorsOf[r] = IntStream.range(0, doors.size()).filter(i -> doors.get(i).of(room)).toArray();
        }
        rest = new double[doors.size()];
        after = new int[doors.size()];
        for (int i = 0; i < rest.length; i++) {
            rest[i] = doors.get(i).of(way.goal()) ? flat(middle(doors.get(i)), goal) : Double.MAX_VALUE;
            after[i] = -1;
        }
        // Straight from door to door is never longer than the walk, so no shorter way is ruled out by it.
        for (boolean shorter = true; shorter; ) {
            shorter = false;
            for (int i = 0; i < rest.length; i++) for (int j = 0; j < rest.length; j++) {
                Door a = doors.get(i), b = doors.get(j);
                if (i == j || rest[j] == Double.MAX_VALUE || !b.of(a.a()) && !b.of(a.b())) continue;
                double d = flat(middle(a), middle(b)) + rest[j];
                if (d >= rest[i] - 1e-6) continue;
                rest[i] = d;
                after[i] = j;
                shorter = true;
            }
        }
        for (Door d : way.doors()) for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) for (int y = 0; y < 3; y++)
            doorways.add(BlockPos.asLong(d.x() + x, DungeonGrid.DOOR_Y + y, d.z() + z));
        start(from);
    }

    private static int index(int x, int z) { return x < -OFF || z < -OFF || x >= WIDE - OFF || z >= WIDE - OFF ? -1 : x + OFF + (z + OFF) * WIDE; }

    /** Which room a block is in, or -1. */
    private int room(double x, double z) {
        int at = index(DungeonGrid.world(x) - grid.dx(), DungeonGrid.world(z) - grid.dz());
        return at < 0 ? -1 : rooms[at];
    }

    static Vec3 middle(Door d) { return new Vec3(d.x() + .5, DungeonGrid.DOOR_Y, d.z() + .5); }
    private static double flat(Vec3 a, Vec3 b) { return Math.hypot(a.x - b.x, a.z - b.z); }

    /** On the floor under you, or beside you when you hang over an edge. */
    private void start(Vec3 from) {
        int x = (int) Math.floor(from.x), y = (int) Math.floor(from.y + .1), z = (int) Math.floor(from.z);
        for (int reach = 0; reach <= 1; reach++) for (int i = -reach; i <= reach; i++) for (int j = -reach; j <= reach; j++)
            for (int down = -1; down <= 12; down++) if (!Float.isNaN(height(x + i, y - down, z + j))) {
                long s = BlockPos.asLong(x + i, y - down, z + j);
                cost.put(s, 0);
                open.add(new Node((float) left(s), s));
                return;
            }
    }

    /** Goes on for this long. True once there is an answer. */
    boolean go(long nanos) {
        if (found != null) return true;
        long until = System.nanoTime() + nanos;
        for (int n = 0; !open.isEmpty(); n++) {
            if ((n & 31) == 31 && System.nanoTime() > until) return false;
            Node node = open.poll();
            if (!done.add(node.at)) continue;
            double left = left(node.at);
            if (left < bestLeft) {
                bestLeft = left;
                best = node.at;
            }
            if (left < NEAR || done.size() > MOST) break;
            spread(node.at);
        }
        found = finish();
        return true;
    }

    List<Vec3> found() { return found; }

    /** How far it still is, through the doors that are left. */
    private double left(long p) {
        int x = BlockPos.getX(p), z = BlockPos.getZ(p);
        int room = room(x, z);
        if (room < 0) return Double.MAX_VALUE;
        double least = room == way.goal() ? Math.hypot(x + .5 - goal.x, z + .5 - goal.z) : Double.MAX_VALUE;
        for (int i : doorsOf[room]) {
            Door d = way.doors().get(i);
            least = Math.min(least, Math.hypot(x - d.x(), z - d.z()) + rest[i]);
        }
        return least;
    }

    /** The door to take from here, or -1 in the last room. */
    private int door(double x, double z) {
        int room = room(x, z);
        int best = -1;
        if (room < 0 || room == way.goal()) return best;
        for (int i = 0; i < rest.length; i++) {
            Door d = way.doors().get(i);
            if (d.of(room) && (best < 0 || Math.hypot(x - d.x(), z - d.z()) + rest[i] < Math.hypot(x - way.doors().get(best).x(), z - way.doors().get(best).z()) + rest[best])) best = i;
        }
        return best;
    }

    private void spread(long p) {
        int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
        float here = height(x, y, z), g = cost.get(p);
        for (int[] s : SIDES) {
            int nx = x + s[0], nz = z + s[1], ny = y;
            boolean slanted = s[0] != 0 && s[1] != 0;
            if (room(nx, nz) < 0) continue;
            if (slanted) {
                // Never across a corner, only over floor that goes on beside it.
                if (Float.isNaN(height(nx, y, nz)) || Float.isNaN(height(nx, y, z)) || Float.isNaN(height(x, y, nz))) continue;
            } else if (Float.isNaN(height(nx, y, nz))) {
                float up = height(nx, y + 1, nz);
                if (!Float.isNaN(up) && up - here <= CLIMB && top(x, y + 2, z) == 0) ny = y + 1;
                else {
                    if (top(nx, y, nz) != 0 || top(nx, y + 1, nz) != 0) continue;
                    do ny--; while (ny > y - DROP && Float.isNaN(height(nx, ny, nz)) && top(nx, ny, nz) == 0);
                    if (Float.isNaN(height(nx, ny, nz))) continue;
                }
            }
            float to = height(nx, ny, nz);
            if (to - here > CLIMB) continue;
            float c = g + (slanted ? 1.414f : 1) + Math.max(0, to - here) * .5f + Math.max(0, here - to) * .3f;
            // A little off the walls and edges, where there is room.
            for (int i = 0; i < 4; i++) if (Float.isNaN(height(nx + SIDES[i][0], ny, nz + SIDES[i][1]))) { c += .35f; break; }
            long q = BlockPos.asLong(nx, ny, nz);
            if (done.contains(q) || cost.containsKey(q) && cost.get(q) <= c) continue;
            cost.put(q, c);
            came.put(q, p);
            open.add(new Node(c + (float) left(q), q));
        }
    }

    // -- the floor ------------------------------------------------------------------------------

    /** How high you stand with your feet in this block, or NaN where you can't. */
    private float height(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        if (heights.containsKey(key)) return heights.get(key);
        float h = look(x, y, z);
        heights.put(key, h);
        return h;
    }

    private float look(int x, int y, int z) {
        if (!level.hasChunk(x >> 4, z >> 4)) return NONE;
        float in = top(x, y, z);
        if (in > SLAB || top(x, y + 1, z) != 0) return NONE;
        if (level.getFluidState(at.set(x, y, z)).is(FluidTags.LAVA)) return NONE;
        if (in > 0) return y + in;
        float under = top(x, y - 1, z);
        // A fence is too high to stand on, and on a slab your feet are in the block below.
        return under <= SLAB || under > 1 ? NONE : y - 1 + under;
    }

    /** How much of this block is in the way, from its foot up. */
    private float top(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        if (doorways.contains(key)) return 0;
        if (tops.containsKey(key)) return tops.get(key);
        BlockState s = level.getBlockState(at.set(x, y, z));
        VoxelShape shape = s.isAir() ? null : s.getCollisionShape(level, at);
        float t = shape == null || shape.isEmpty() ? 0 : (float) shape.max(Direction.Axis.Y);
        tops.put(key, t);
        return t;
    }

    // -- the answer -----------------------------------------------------------------------------

    private List<Vec3> finish() {
        List<Vec3> out = new ArrayList<>();
        if (best != Long.MIN_VALUE) {
            List<Long> steps = new ArrayList<>(List.of(best));
            while (came.containsKey((long) steps.getLast())) steps.add(came.get((long) steps.getLast()));
            steps = steps.reversed();
            for (int i = 0; i < steps.size(); ) {
                out.add(stand(steps.get(i)));
                if (i == steps.size() - 1) break;
                int next = i + 1;
                for (int j = Math.min(steps.size() - 1, i + AHEAD); j > next; j--) if (straight(steps.get(i), steps.get(j))) next = j;
                i = next;
            }
        }
        // Not all the way: from door to door for the rest.
        if (bestLeft >= NEAR) {
            Vec3 end = out.isEmpty() ? from : out.getLast();
            for (int i = door(end.x, end.z); i >= 0; i = after[i]) out.add(middle(way.doors().get(i)));
            out.add(goal);
        }
        return out;
    }

    private Vec3 stand(long p) {
        return new Vec3(BlockPos.getX(p) + .5, height(BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p)), BlockPos.getZ(p) + .5);
    }

    /** Whether it is level floor all the way from one to the other, wide enough to walk. */
    private boolean straight(long a, long b) {
        int y = BlockPos.getY(a);
        if (BlockPos.getY(b) != y) return false;
        double ax = BlockPos.getX(a) + .5, az = BlockPos.getZ(a) + .5, x = BlockPos.getX(b) + .5 - ax, z = BlockPos.getZ(b) + .5 - az, d = Math.hypot(x, z);
        for (double s = 0; s <= d; s += .4) for (int side = -1; side <= 1; side += 2) {
            double px = ax + x * s / d - z / d * .45 * side, pz = az + z * s / d + x / d * .45 * side;
            if (Float.isNaN(height((int) Math.floor(px), y, (int) Math.floor(pz)))) return false;
        }
        return true;
    }
}
