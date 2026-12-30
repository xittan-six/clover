package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** A trail on the floor to the wither door or the blood door, from when its key is picked up until it is opened. */
public final class KeyTrail {
    private KeyTrail() { }

    private static final Pattern PICKED = Pattern.compile("^(?:(?:\\[[^]]+] )?\\w{1,16} has obtained|A) (Wither|Blood) Key(?:!| was picked up!)$|^RIGHT CLICK on (?:a|the) (WITHER|BLOOD) door to open it\\. .+", Pattern.CASE_INSENSITIVE),
            OPENED = Pattern.compile("^(?:\\[[^]]+] )?\\w{1,16} opened a WITHER door!$"), BOSS = Pattern.compile("^\\[BOSS] (?!The Watcher)[^:]+: .+");
    private static final int EVERY = 4;
    /** One key can be told of in two lines. */
    private static final long SAME_MS = 3000;

    private static boolean enabled = true, arrows = true, marker = true, through = true;
    private static double width = 40, length = 48;

    private static final class Key {
        final String name;
        final Block block;
        final byte onMap;
        final DungeonTrail trail = new DungeonTrail();
        int colour, held;
        long pickedAt;
        /** The middle of its door, or null while none can be reached. */
        Vec3 door;

        Key(String name, Block block, byte onMap, int colour) {
            this.name = name;
            this.block = block;
            this.onMap = onMap;
            this.colour = colour;
        }

        void lose() {
            door = null;
            trail.lose();
        }
    }

    private static final Key WITHER = new Key("Wither Door", Blocks.COAL_BLOCK, DungeonMap.BLACK, 0xFFB48CFF), BLOOD = new Key("Blood Door", Blocks.DYED_TERRACOTTA.red(), DungeonMap.RED, 0xFFFF4B4B);
    private static final List<Key> KEYS = List.of(WITHER, BLOOD);

    private static Object world;
    private static int ticks;

    public static Module module() {
        return new Module("dungeon.keyTrail", "Key Trail", "Leads you to the wither or blood door once its key is picked up.", "Dungeons",
                () -> enabled, v -> { enabled = v; KEYS.forEach(Key::lose); }, List.of(
                new Setting.Color("Wither colour", "The trail to a wither door.", () -> WITHER.colour, v -> WITHER.colour = v),
                new Setting.Color("Blood colour", "The trail to the blood door.", () -> BLOOD.colour, v -> BLOOD.colour = v),
                new Setting.Slider("Trail width", "How wide the trail is.", 10, 100, 5, () -> width, v -> width = v, "%"),
                new Setting.Slider("Trail length", "How many blocks ahead it shows.", 16, 96, 4, () -> length, v -> length = v, "m"),
                new Setting.Toggle("Moving arrows", "Arrows that run along the trail.", () -> arrows, v -> arrows = v),
                new Setting.Toggle("Marker", "A beam and a name at the door.", () -> marker, v -> marker = v),
                new Setting.Toggle("Marker through walls", "See the marker from anywhere.", () -> through, v -> through = v),
                new Setting.Note("How it works", () -> "It starts when anyone in your party picks up a key, and ends when the door is opened. The way is read from your dungeon map, so the door has to be on there first.")));
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientTickEvents.END_CLIENT_TICK.register(KeyTrail::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    private static void chat(String line) {
        var m = PICKED.matcher(line);
        long now = System.currentTimeMillis();
        if (m.matches()) {
            Key k = (m.group(1) == null ? m.group(2) : m.group(1)).equalsIgnoreCase("Blood") ? BLOOD : WITHER;
            if (now - k.pickedAt > SAME_MS) k.held++;
            k.pickedAt = now;
        } else if (OPENED.matcher(line).matches()) {
            WITHER.held = Math.max(0, WITHER.held - 1);
            WITHER.lose();
        } else if (line.equals("The BLOOD DOOR has been opened!")) {
            // It is behind all the others.
            for (Key k : KEYS) drop(k);
        } else if (BOSS.matcher(line).matches()) KEYS.forEach(KeyTrail::drop);
    }

    private static void drop(Key k) {
        k.held = 0;
        k.pickedAt = 0;
        k.lose();
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            KEYS.forEach(KeyTrail::drop);
        }
        if (!enabled || mc.level == null || mc.player == null || !SkyBlock.here()) return;
        for (Key k : KEYS) k.trail.think();
        if (++ticks % EVERY != 0 || !DungeonMap.inside()) return;
        // Also without a key, so that it is known by then where the rooms are.
        DungeonGrid grid = DungeonMap.grid(mc);
        if (grid == null) return;
        Vec3 me = mc.player.position();
        for (Key k : KEYS) {
            if (k.held == 0 || k == BLOOD && BloodLine.leads(me)) k.lose();
            else lead(mc, grid, k, me);
        }
    }

    private static void lead(Minecraft mc, DungeonGrid grid, Key k, Vec3 me) {
        DungeonGrid.Way all = grid.around(grid.cellAt(me.x, me.z));
        // In a doorway or a wall you are in no room of the map: what is there stays until you are through.
        if (all.doors().isEmpty()) return;
        List<DungeonGrid.Door> open = all.doors().stream().filter(d -> !shut(mc, grid, d, WITHER) && !shut(mc, grid, d, BLOOD)).toList();
        Set<Integer> reached = new HashSet<>(Set.of(0));
        for (boolean more = true; more; ) {
            more = false;
            for (DungeonGrid.Door d : open) if (reached.contains(d.a()) != reached.contains(d.b())) more |= reached.add(d.a()) | reached.add(d.b());
        }
        DungeonGrid.Door best = null;
        for (DungeonGrid.Door d : all.doors()) {
            if (!shut(mc, grid, d, k) || !reached.contains(d.a()) && !reached.contains(d.b())) continue;
            if (best == null || DungeonWalk.middle(d).distanceTo(me) < DungeonWalk.middle(best).distanceTo(me)) best = d;
        }
        if (best == null) {
            k.lose();
            return;
        }
        int near = reached.contains(best.a()) ? best.a() : best.b();
        k.door = DungeonWalk.middle(best);
        k.trail.lead(mc, grid, () -> new DungeonGrid.Way(all.rooms(), open, near), before(grid, all, near, k.door), length);
    }

    /** On the floor in front of the door, on the side you come from. */
    private static Vec3 before(DungeonGrid grid, DungeonGrid.Way all, int room, Vec3 door) {
        for (int[] to : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
            if (all.rooms().get(room).contains(grid.cellAt(door.x + to[0] * 16, door.z + to[1] * 16)) && !grid.cellAt(door.x + to[0] * 16, door.z + to[1] * 16).equals(grid.cellAt(door.x - to[0] * 16, door.z - to[1] * 16)))
                return door.add(to[0] * 2, 0, to[1] * 2);
        return door;
    }

    /** By the world where it is loaded, as the map can be late, and by the map where it isn't. */
    private static boolean shut(Minecraft mc, DungeonGrid grid, DungeonGrid.Door d, Key k) {
        if (!mc.level.hasChunk(d.x() >> 4, d.z() >> 4)) return grid.colour(d) == k.onMap;
        BlockState at = mc.level.getBlockState(new BlockPos(d.x(), DungeonGrid.DOOR_Y, d.z()));
        return at.is(k.block) || !at.isAir() && grid.colour(d) == k.onMap;
    }

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.level == null || mc.level != world || mc.player == null) return;
        for (Key k : KEYS) if (k.held > 0 && k.door != null) k.trail.draw(mc, Setting.Color.live(k.colour), width, arrows, marker, k.name, k.door, through);
    }
}
