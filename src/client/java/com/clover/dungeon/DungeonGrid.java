package com.clover.dungeon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The dungeon map read as a grid of cells, and where those are in the world. A cell is {@code size} pixels wide with 4
 * between, and 32 blocks in the world. A room can be more than one cell, and then there is no gap between them.
 *
 * @param offX where the first column starts on the map
 * @param dx how many cells the world's grid is ahead of the map's
 */
record DungeonGrid(byte[] colours, int offX, int offZ, int size, int dx, int dz) {
    static final int ROOM = 32;
    /** Where you stand in a doorway; every door of a dungeon is at the same height. */
    static final int DOOR_Y = 69;

    record Cell(int x, int z) { }
    /** The middle of a doorway, in world blocks, and the two rooms it is between. */
    record Door(int x, int z, int a, int b) {
        boolean of(int room) { return a == room || b == room; }
    }
    /** The rooms, each as its cells, the doors between them, and which room is the one to get to. */
    record Way(List<Set<Cell>> rooms, List<Door> doors, int goal) { }

    static int world(double at) { return Math.floorDiv((int) Math.floor(at) + 8, ROOM); }

    Cell cellAt(double x, double z) { return new Cell(world(x) - dx, world(z) - dz); }
    int cornerX(Cell c) { return (c.x + dx) * ROOM - 8; }
    int cornerZ(Cell c) { return (c.z + dz) * ROOM - 8; }

    int colour(Cell c, int right, int down) {
        int x = offX + c.x * (size + 4) + right, z = offZ + c.z * (size + 4) + down;
        return x < 0 || z < 0 || x > 127 || z > 127 ? 0 : colours[x + z * 128];
    }

    /** The check or cross on a room: 34 white, 30 green, 18 red, or 0. It isn't on the same pixel for every room, so from the middle down. */
    int mark(Cell c) {
        int room = colour(c, 0, 0);
        for (int down = size / 2; down < size - 2; down++) {
            int at = colour(c, size / 2, down);
            if (at != room && (at == 34 || at == 30 || at == 18)) return at;
        }
        return 0;
    }

    private boolean room(Cell c) { return c.x >= 0 && c.z >= 0 && colour(c, 0, 0) != 0; }

    /** Whether two cells side by side are one room, or have a door between them. */
    boolean joined(Cell a, Cell b, boolean whole) {
        if (!room(a) || !room(b)) return false;
        Cell first = a.x < b.x || a.z < b.z ? a : b;
        int along = whole ? 0 : size / 2;
        return a.z == b.z ? colour(first, size + 1, along) != 0 : colour(first, along, size + 1) != 0;
    }

    private List<Cell> beside(Cell c, boolean whole) {
        List<Cell> out = new ArrayList<>();
        for (Cell n : List.of(new Cell(c.x + 1, c.z), new Cell(c.x - 1, c.z), new Cell(c.x, c.z + 1), new Cell(c.x, c.z - 1))) if (joined(c, n, whole)) out.add(n);
        return out;
    }

    private Set<Cell> whole(Cell c) {
        Set<Cell> out = new HashSet<>(Set.of(c));
        ArrayDeque<Cell> next = new ArrayDeque<>(out);
        while (!next.isEmpty()) for (Cell n : beside(next.poll(), true)) if (out.add(n)) next.add(n);
        return out;
    }

    /** What the map shows in a doorway. */
    int colour(Door d) {
        Cell c = cellAt(d.x, d.z);
        boolean right = Math.floorMod(d.x + 8, ROOM) == ROOM - 1;
        return right ? colour(c, size + 1, size / 2) : colour(c, size / 2, size + 1);
    }

    /** Every room that can be reached from here, or null while the map shows no way to the other cell. */
    Way way(Cell from, Cell to) {
        Way all = around(from);
        for (int i = 0; i < all.rooms.size(); i++) if (all.rooms.get(i).contains(to)) return new Way(all.rooms, all.doors, i);
        return null;
    }

    /** Every room that hangs together with this one, which is the first of them. */
    Way around(Cell from) {
        List<Set<Cell>> rooms = new ArrayList<>(List.of(whole(from)));
        List<Door> doors = new ArrayList<>();
        for (int i = 0; i < rooms.size(); i++) for (Cell a : rooms.get(i)) for (Cell b : beside(a, false)) {
            if (rooms.get(i).contains(b)) continue;
            int other = 0;
            while (other < rooms.size() && !rooms.get(other).contains(b)) other++;
            if (other == rooms.size()) rooms.add(whole(b));
            // From the other side it has been seen already.
            if (other < i) continue;
            int x = Math.min(cornerX(a), cornerX(b)), z = Math.min(cornerZ(a), cornerZ(b));
            doors.add(a.z == b.z ? new Door(x + 31, z + 15, i, other) : new Door(x + 15, z + 31, i, other));
        }
        return new Way(rooms, doors, 0);
    }
}
