package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which room is where in this dungeon. A dungeon is at most 6 by 6 cells and always starts at the same block. Every room is
 * built the same each time, so the blocks in the middle of a cell say which it is, as soon as the game has loaded them.
 * What has been found and cleared comes from the dungeon's own map.
 */
final class DungeonRooms {
    private DungeonRooms() { }

    static final int SIDE = 6;
    /** How many cells the first one is from the middle of the world. */
    private static final int FIRST = -6;
    private static final int EVERY = 5, SEEK_EVERY = 20;
    /** A column with nothing in it. */
    private static final int EMPTY = -318865360;
    private static final Pattern SECRETS = Pattern.compile("(\\d+)/(\\d+) Secrets"), BOSS = Pattern.compile("^\\[BOSS] (?!The Watcher)[^:]+: .+");

    enum Type {
        ENTRANCE(30), NORMAL(63), RARE(63), PUZZLE(66), TRAP(62), CHAMPION(74), FAIRY(82), BLOOD(18), UNKNOWN(85);

        final byte onMap;
        Type(int onMap) { this.onMap = (byte) onMap; }

        static Type of(int colour) {
            for (Type t : values()) if (t.onMap == colour) return t;
            return UNKNOWN;
        }
    }

    enum Mark { NONE, CLEARED, DONE, FAILED }
    enum Gate { OPEN, WITHER, BLOOD, ENTRANCE }

    record Info(String name, Type type, int cells, int secrets, int crypts) { }

    static final class Room {
        final List<int[]> cells = new ArrayList<>();
        Info info;
        Type type = Type.UNKNOWN;
        Mark mark = Mark.NONE;
        /** Whether the dungeon's map shows it, or you have been in it. */
        boolean seen;

        boolean has(int x, int z) {
            for (int[] c : cells) if (c[0] == x && c[1] == z) return true;
            return false;
        }

        String name() { return info != null ? info.name : ""; }
        int secrets() { return info == null ? 0 : info.secrets; }
    }

    /** Between a cell and the one right of it, or below it. */
    record Door(int x, int z, boolean right, Gate gate, Room a, Room b) { }

    record Layout(List<Room> rooms, List<Door> doors) {
        Room at(int x, int z) {
            for (Room r : rooms) for (int[] c : r.cells) if (c[0] == x && c[1] == z) return r;
            return null;
        }
    }

    private static final class Known {
        static final Map<Integer, Info> CORES = new HashMap<>();
        static {
            try (var in = new BufferedReader(new InputStreamReader(DungeonRooms.class.getResourceAsStream("/assets/clover_dungeon/rooms.txt"), StandardCharsets.UTF_8))) {
                for (String line; (line = in.readLine()) != null; ) {
                    if (line.startsWith("#")) continue;
                    String[] p = line.split("\\|");
                    Info info = new Info(p[0], Type.valueOf(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]));
                    for (String core : p[5].split(",")) CORES.put(Integer.parseInt(core), info);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    static Info named(String name) {
        return Known.CORES.values().stream().filter(i -> i.name.equals(name)).findFirst().orElseThrow();
    }

    private static Object world;
    private static int ticks;
    private static boolean inside, boss;
    /** What the middle of each cell is, 0 while it isn't loaded. */
    private static final int[] CORES = new int[SIDE * SIDE];
    private static final boolean[] BEEN = new boolean[SIDE * SIDE];
    /** What was in each doorway when it was first seen, right ones and then lower ones. */
    private static final Gate[] GATES = new Gate[SIDE * SIDE * 2], SHUT = new Gate[SIDE * SIDE * 2];
    private static final Map<String, Integer> FOUND = new HashMap<>();
    private static Layout layout = new Layout(List.of(), List.of());

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(DungeonRooms::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> heard(message.getString(), overlay));
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> heard(message.getString(), overlay));
    }

    static boolean inside() { return inside; }
    static boolean boss() { return boss; }
    static Layout layout() { return layout; }
    /** How many of its secrets are found, as far as you were told, or -1. */
    static int found(Room r) { return r.info == null ? -1 : r.mark == Mark.DONE ? r.info.secrets : FOUND.getOrDefault(r.info.name, -1); }

    /** The cell a block is in, which can be outside of the dungeon. */
    static int cell(double at) { return DungeonGrid.world(at) - FIRST; }
    static Room room(double x, double z) { return layout.at(cell(x), cell(z)); }

    private static DungeonGrid ahead;
    private static Layout aheadOf;

    /** The rooms and doors that are known from your map and from what has loaded around you, as a grid of its own, or null without any. */
    static DungeonGrid ahead() {
        Layout l = layout;
        if (l != aheadOf) {
            aheadOf = l;
            int size = 16, step = size + 4;
            byte[] c = new byte[128 * 128];
            for (Room r : l.rooms) for (int[] at : r.cells) {
                boolean right = r.has(at[0] + 1, at[1]), below = r.has(at[0], at[1] + 1);
                for (int x = 0; x < (right ? step : size); x++) for (int z = 0; z < size; z++) c[at[0] * step + x + (at[1] * step + z) * 128] = Type.NORMAL.onMap;
                if (below) for (int x = 0; x < size; x++) for (int z = size; z < step; z++) c[at[0] * step + x + (at[1] * step + z) * 128] = Type.NORMAL.onMap;
            }
            for (Door d : l.doors) for (int i = 0; i < 4; i++) for (int j = size / 2 - 2; j <= size / 2 + 2; j++) {
                byte of = d.gate == Gate.WITHER ? DungeonMap.BLACK : d.gate == Gate.BLOOD ? DungeonMap.RED : Type.NORMAL.onMap;
                c[d.x * step + (d.right ? size + i : j) + (d.z * step + (d.right ? j : size + i)) * 128] = of;
            }
            ahead = l.rooms.isEmpty() ? null : new DungeonGrid(c, 0, 0, size, FIRST, FIRST);
        }
        return ahead;
    }

    private static void heard(String message, boolean overlay) {
        if (!inside) return;
        String line = Text.strip(message).trim();
        if (!overlay) {
            if (BOSS.matcher(line).matches()) boss = true;
            return;
        }
        Matcher m = SECRETS.matcher(line);
        var me = Minecraft.getInstance().player;
        if (me == null || !m.find()) return;
        Room r = room(me.getX(), me.getZ());
        // Right after a doorway it can still be the last room's.
        if (r != null && r.info != null && r.info.secrets == Integer.parseInt(m.group(2))) FOUND.merge(r.info.name, Integer.parseInt(m.group(1)), Math::max);
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            inside = boss = false;
            Arrays.fill(CORES, 0);
            Arrays.fill(BEEN, false);
            Arrays.fill(GATES, null);
            Arrays.fill(SHUT, null);
            FOUND.clear();
            layout = new Layout(List.of(), List.of());
        }
        if (++ticks % EVERY != 0) return;
        inside = mc.level != null && mc.player != null && SkyBlock.here() && DungeonMap.inside();
        if (!inside || boss) return;
        if (ticks % SEEK_EVERY == 0) for (int i = 0; i < CORES.length; i++) seek(mc, i % SIDE, i / SIDE);
        int x = cell(mc.player.getX()), z = cell(mc.player.getZ());
        if (x >= 0 && z >= 0 && x < SIDE && z < SIDE) BEEN[x + z * SIDE] = true;
        layout = build(DungeonMap.grid(mc));
    }

    // -- the world --------------------------------------------------------------------------

    private static int corner(int cell) { return (cell + FIRST) * DungeonGrid.ROOM - 8; }

    private static void seek(Minecraft mc, int x, int z) {
        int i = x + z * SIDE, wx = corner(x) + 15, wz = corner(z) + 15;
        // One that isn't known is looked at again: a room can be put there after its chunk has come.
        if (!Known.CORES.containsKey(CORES[i]) && mc.level.hasChunk(wx >> 4, wz >> 4)) CORES[i] = core(mc.level.getChunk(wx >> 4, wz >> 4), wx, wz);
        if (x < SIDE - 1) gate(mc, i, wx + 16, wz);
        if (z < SIDE - 1) gate(mc, i + SIDE * SIDE, wx, wz + 16);
    }

    private static void gate(Minecraft mc, int i, int x, int z) {
        if (!mc.level.hasChunk(x >> 4, z >> 4)) return;
        BlockState at = mc.level.getBlockState(new BlockPos(x, DungeonGrid.DOOR_Y, z));
        Gate g = at.is(Blocks.COAL_BLOCK) ? Gate.WITHER : at.is(Blocks.DYED_TERRACOTTA.red()) ? Gate.BLOOD : at.is(Blocks.INFESTED_CHISELED_STONE_BRICKS) || at.is(Blocks.INFESTED_STONE_BRICKS) ? Gate.ENTRANCE : at.isAir() ? Gate.OPEN : null;
        // Rooms stand apart, so there is only a floor between them where there is a door.
        if (g == null || mc.level.getBlockState(new BlockPos(x, DungeonGrid.DOOR_Y - 1, z)).isAir()) return;
        GATES[i] = g;
        if (g != Gate.OPEN) SHUT[i] = g;
    }

    /** A number for the blocks from the roof down to the bottom. Chests and planks are left out, as those can be opened or broken. */
    static int core(LevelChunk chunk, int x, int z) {
        StringBuilder out = new StringBuilder(1024);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean roof = false;
        int bedrock = 0;
        for (int y = 140; y >= 12; y--) {
            BlockState s = chunk.getBlockState(at.set(x, y, z));
            Block b = s.getBlock();
            if (!roof) {
                if (s.isAir() || b == Blocks.GOLD_BLOCK) {
                    out.append('0');
                    continue;
                }
                roof = true;
            }
            if (s.isAir() && bedrock >= 2 && y < 69) {
                out.repeat('0', y - 11);
                break;
            }
            if (b == Blocks.BEDROCK) bedrock++;
            else {
                bedrock = 0;
                if (b == Blocks.OAK_PLANKS || b == Blocks.TRAPPED_CHEST || b == Blocks.CHEST) continue;
            }
            out.append(b);
        }
        return out.toString().hashCode();
    }

    // -- putting it together ----------------------------------------------------------------

    private static Layout build(DungeonGrid map) {
        Room[] of = new Room[SIDE * SIDE];
        Map<Info, Room> known = new HashMap<>();
        DungeonGrid.Cell[] on = new DungeonGrid.Cell[SIDE * SIDE];
        for (int i = 0; i < of.length; i++) {
            Info info = CORES[i] == EMPTY ? null : Known.CORES.get(CORES[i]);
            if (map != null) on[i] = new DungeonGrid.Cell(i % SIDE + FIRST - map.dx(), i / SIDE + FIRST - map.dz());
            int colour = on[i] == null ? 0 : map.colour(on[i], 0, 0);
            // Every room is in a dungeon once, so the same name is the same room.
            if (info != null) of[i] = known.computeIfAbsent(info, k -> new Room());
            else if (colour != 0) of[i] = new Room();
            else continue;
            of[i].cells.add(new int[]{i % SIDE, i / SIDE});
            if (info != null) {
                of[i].info = info;
                of[i].type = info.type;
            } else of[i].type = Type.of(colour);
        }
        // Parts the game hasn't loaded, by the map: no gap between them there.
        if (map != null) for (boolean more = true; more; ) {
            more = false;
            for (int i = 0; i < of.length; i++) for (int next : new int[]{i % SIDE < SIDE - 1 ? i + 1 : -1, i + SIDE < of.length ? i + SIDE : -1}) {
                if (next < 0 || of[i] == null || of[next] == null || of[i] == of[next] || !map.joined(on[i], on[next], true)) continue;
                Room keep = of[i].info != null ? of[i] : of[next], gone = keep == of[i] ? of[next] : of[i];
                if (gone.info != null) continue;
                keep.cells.addAll(gone.cells);
                for (int j = 0; j < of.length; j++) if (of[j] == gone) of[j] = keep;
                more = true;
            }
        }
        List<Room> rooms = new ArrayList<>();
        for (int i = 0; i < of.length; i++) {
            Room r = of[i];
            if (r == null) continue;
            if (!rooms.contains(r)) rooms.add(r);
            r.seen |= BEEN[i];
            int colour = on[i] == null ? 0 : map.colour(on[i], 0, 0);
            if (colour == 0 || colour == Type.UNKNOWN.onMap) continue;
            r.seen = true;
            int middle = map.colour(on[i], map.size() / 2, map.size() / 2);
            if (middle == 34) r.mark = Mark.CLEARED;
            else if (middle == 30 && r.type != Type.ENTRANCE) r.mark = Mark.DONE;
            else if (middle == 18 && r.type != Type.BLOOD) r.mark = Mark.FAILED;
        }
        List<Door> doors = new ArrayList<>();
        for (int i = 0; i < of.length; i++) for (int way = 0; way < 2; way++) {
            boolean right = way == 0;
            if (right ? i % SIDE == SIDE - 1 : i + SIDE >= of.length) continue;
            int next = right ? i + 1 : i + SIDE, k = i + way * SIDE * SIDE;
            if (of[i] == null || of[next] == null || of[i] == of[next]) continue;
            Gate g = GATES[k];
            if (map != null && map.joined(on[i], on[next], false) && !map.joined(on[i], on[next], true)) {
                int colour = right ? map.colour(on[i], map.size() + 1, map.size() / 2) : map.colour(on[i], map.size() / 2, map.size() + 1);
                if (g == null) g = colour == DungeonMap.BLACK ? Gate.WITHER : colour == DungeonMap.RED ? Gate.BLOOD : Gate.OPEN;
            }
            // What it was before it was opened is still worth seeing for the Blood Room, whose door is red for good.
            if (g != null) doors.add(new Door(i % SIDE, i / SIDE, right, g == Gate.OPEN && SHUT[k] == Gate.BLOOD ? Gate.BLOOD : g, of[i], of[next]));
        }
        return new Layout(rooms, doors);
    }
}
