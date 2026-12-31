package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.saveddata.maps.MapDecoration;
import net.minecraft.world.level.saveddata.maps.MapDecorationTypes;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the dungeon's own map, so only what is on there is used. A dungeon is a grid of rooms 32 blocks apart, and so is
 * the map in pixels: knowing one room on both, the entrance or the one you are in, gives all the others.
 */
final class DungeonMap {
    private DungeonMap() { }

    /** The map's colours for the entrance, the Blood Room with its door, and a wither door. */
    static final byte GREEN = 30, RED = 18, BLACK = 119;

    private static Object world;
    private static long readAt;
    private static MapId map, last;
    /** What was on the map of the run before. The game takes it along, and every run's map has the same number. */
    private static byte[] old;
    /** The entrance's place on the map the votes are for, and the cell of the world it is in. */
    private static int[] entrance;
    private static DungeonGrid.Cell mort;
    /** How far the world's grid is from the map's, by how often it was seen. */
    private static final Map<Long, Integer> VOTES = new HashMap<>();
    private static DungeonGrid grid;

    static boolean inside() { return SkyBlock.sidebar().stream().anyMatch(l -> l.contains("The Catacombs (")); }

    /** Forgets the last world. Looked at every tick, as only a map that hasn't been drawn on yet can be told to be the old one. */
    static void enter(Minecraft mc) {
        if (mc.level == world) return;
        world = mc.level;
        MapItemSavedData before = last == null || mc.level == null ? null : MapItem.getSavedData(last, mc.level);
        old = before == null ? null : before.colors.clone();
        map = null;
        grid = null;
        entrance = null;
        mort = null;
        readAt = -1;
        VOTES.clear();
    }

    /** The rooms as the map shows them now, or null until it is known where they are. Read once a tick, whoever asks. */
    static DungeonGrid grid(Minecraft mc) {
        enter(mc);
        if (mc.level != null && mc.player != null && readAt != mc.level.getGameTime()) {
            readAt = mc.level.getGameTime();
            read(mc);
        }
        return grid;
    }

    private static void read(Minecraft mc) {
        ItemStack held = mc.player.getInventory().getItem(8);
        if (held.is(Items.FILLED_MAP) && held.has(DataComponents.MAP_ID)) map = last = held.get(DataComponents.MAP_ID);
        MapItemSavedData data = map == null ? null : MapItem.getSavedData(map, mc.level);
        if (data == null || old != null && Arrays.equals(old, data.colors)) return;
        old = null;
        int[] in = corner(data.colors, GREEN, 0, 0, 1);
        if (in == null) return;
        int size = in[2], step = size + 4;
        if (!Arrays.equals(in, entrance)) {
            entrance = in;
            VOTES.clear();
        }
        // Mort stands in the entrance and never leaves it, so he settles it.
        if (mort == null) for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ArmorStand && e.hasCustomName() && Text.plain(e.getCustomName()).trim().equals("Mort")) mort = new DungeonGrid.Cell(DungeonGrid.world(e.getX()), DungeonGrid.world(e.getZ()));
        if (mort != null) {
            grid = new DungeonGrid(data.colors.clone(), in[0] % step, in[1] % step, size, mort.x() - in[0] / step, mort.z() - in[1] / step);
            return;
        }
        for (MapDecoration d : data.getDecorations()) {
            if (!d.type().value().equals(MapDecorationTypes.FRAME.value())) continue;
            // Your own arrow trails behind you, so only from well inside a room.
            double x = mc.player.getX() + 8, z = mc.player.getZ() + 8;
            if (Math.abs(x - Math.floor(x / DungeonGrid.ROOM) * DungeonGrid.ROOM - 16) > 9 || Math.abs(z - Math.floor(z / DungeonGrid.ROOM) * DungeonGrid.ROOM - 16) > 9) continue;
            int px = d.x() / 2 + 64 - in[0] % step + 2, pz = d.y() / 2 + 64 - in[1] % step + 2;
            vote(DungeonGrid.world(mc.player.getX()) - Math.floorDiv(px, step), DungeonGrid.world(mc.player.getZ()) - Math.floorDiv(pz, step));
        }
        var best = VOTES.entrySet().stream().max(Map.Entry.comparingByValue()).orElse(null);
        if (best == null || best.getValue() < 6) return;
        // A copy, because the map is drawn on while the dungeon is explored.
        grid = new DungeonGrid(data.colors.clone(), in[0] % step, in[1] % step, size, (int) (best.getKey() >> 32), best.getKey().intValue());
    }

    /** The Blood Room, once it is on the map. */
    static DungeonGrid.Cell blood(DungeonGrid g) {
        int step = g.size() + 4;
        int[] in = corner(g.colours(), RED, g.offX(), g.offZ(), step);
        return in == null || in[2] != g.size() ? null : new DungeonGrid.Cell(in[0] / step, in[1] / step);
    }

    /** The marks of everyone but you. */
    static List<MapDecoration> others(Minecraft mc) {
        MapItemSavedData data = map == null || grid == null || mc.level == null ? null : MapItem.getSavedData(map, mc.level);
        List<MapDecoration> out = new ArrayList<>();
        if (data != null) for (MapDecoration d : data.getDecorations()) if (!d.type().value().equals(MapDecorationTypes.FRAME.value())) out.add(d);
        return out;
    }

    private static void vote(int dx, int dz) { VOTES.merge((long) dx << 32 | dz & 0xffffffffL, 1, Integer::sum); }

    /** A room of this colour: its corner on the map and its size. A check or a cross is the same colour, but far smaller. */
    private static int[] corner(byte[] colours, byte of, int fromX, int fromZ, int step) {
        for (int z = fromZ; z < 128; z += step) for (int x = fromX; x < 128; x += step) {
            int size = 0, deep = 0;
            while (x + size < 128 && colours[x + size + z * 128] == of) size++;
            if (size < 12) continue;
            while (z + deep < 128 && colours[x + (z + deep) * 128] == of) deep++;
            if (deep == size) return new int[]{x, z, size};
        }
        return null;
    }
}
