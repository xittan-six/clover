package com.clover.dungeon;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
    /** The middle of a doorway, in world blocks. */
    record Door(int x, int z) { }
    /** The rooms to go through, each as its cells, and the door out of each but the last. */
    record Way(List<Set<Cell>> rooms, List<Door> doors) { }

    static int world(double at) { return Math.floorDiv((int) Math.floor(at) + 8, ROOM); }

    Cell cellAt(double x, double z) { return new Cell(world(x) - dx, world(z) - dz); }
    int cornerX(Cell c) { return (c.x + dx) * ROOM - 8; }
    int cornerZ(Cell c) { return (c.z + dz) * ROOM - 8; }

    private int colour(Cell c, int right, int down) {
        int x = offX + c.x * (size + 4) + right, z = offZ + c.z * (size + 4) + down;
        return x < 0 || z < 0 || x > 127 || z > 127 ? 0 : colours[x + z * 128];
    }

    private boolean room(Cell c) { return c.x >= 0 && c.z >= 0 && colour(c, 0, 0) != 0; }

    /** Whether two cells side by side are one room, or have a door between them. */
    private boolean joined(Cell a, Cell b, boolean whole) {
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

    /** Through as few cells as it takes, or null while the map doesn't show a way. */
    Way way(Cell from, Cell to) {
        Map<Cell, Cell> came = new HashMap<>();
        came.put(from, from);
        ArrayDeque<Cell> next = new ArrayDeque<>(List.of(from));
        while (!next.isEmpty() && !came.containsKey(to)) {
            Cell c = next.poll();
            for (Cell n : beside(c, false)) if (came.putIfAbsent(n, c) == null) next.add(n);
        }
        if (!came.containsKey(to)) return null;
        List<Cell> cells = new ArrayList<>(List.of(to));
        while (!cells.getFirst().equals(from)) cells.addFirst(came.get(cells.getFirst()));
        List<Set<Cell>> rooms = new ArrayList<>(List.of(whole(from)));
        List<Door> doors = new ArrayList<>();
        for (int i = 1; i < cells.size(); i++) {
            Cell a = cells.get(i - 1), b = cells.get(i);
            if (rooms.getLast().contains(b)) continue;
            int x = Math.min(cornerX(a), cornerX(b)), z = Math.min(cornerZ(a), cornerZ(b));
            doors.add(a.z == b.z ? new Door(x + 31, z + 15) : new Door(x + 15, z + 31));
            rooms.add(whole(b));
        }
        return new Way(rooms, doors);
    }
}
