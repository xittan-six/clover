package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A trail on the floor to the Blood Room, once the run is worth the score you want.
 */
public final class BloodLine {
    private BloodLine() { }

    private static final Pattern BOSS = Pattern.compile("^\\[BOSS] (?!The Watcher)[^:]+: .+");
    private static final int EVERY = 4;
    private static boolean enabled = true, arrows = true, marker = true, through = true;
    private static double wanted = 300, width = 40, length = 48;
    private static int colour = 0xFFFF4B4B;

    private static Object world;
    private static int score;
    /** Reached once is reached: the numbers behind it can dip for a moment when a room is finished. */
    private static boolean reached, boss;
    private static DungeonGrid.Cell blood;
    private static Vec3 room;
    private static int ticks;
    private static final DungeonTrail TRAIL = new DungeonTrail();

    public static Module module() {
        return new Module("dungeon.bloodLine", "Blood Room Trail", "Leads you to the Blood Room once your score is 300.", "Dungeons",
                () -> enabled, v -> { enabled = v; lose(); }, List.of(
                new Setting.Slider("Score", "The trail shows from this score on.", 250, 305, 5, () -> wanted, v -> { wanted = v; reached = false; }, ""),
                new Setting.Color("Colour", "The trail and its marker.", () -> colour, v -> colour = v),
                new Setting.Slider("Trail width", "How wide the trail is.", 10, 100, 5, () -> width, v -> width = v, "%"),
                new Setting.Slider("Trail length", "How many blocks ahead it shows.", 16, 96, 4, () -> length, v -> length = v, "m"),
                new Setting.Toggle("Moving arrows", "Arrows that run along the trail.", () -> arrows, v -> arrows = v),
                new Setting.Toggle("Marker", "A beam and a name at the Blood Room.", () -> marker, v -> marker = v),
                new Setting.Toggle("Marker through walls", "See the marker from anywhere.", () -> through, v -> through = v),
                new Setting.Note("Score now", () -> score == 0 ? "You aren't in a dungeon run." : "About " + score + (room == null ? ". The Blood Room isn't on your map yet." : ".")),
                new Setting.Note("How it works", () -> "The score is Clover's own sum, see Dungeon Score. The way is read from your dungeon map, so the Blood Room has to be on there first. "
                        + "The trail goes away in the room and once the boss starts.")));
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientTickEvents.END_CLIENT_TICK.register(BloodLine::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> draw());
    }

    private static void chat(String line) {
        if (BOSS.matcher(line).matches()) boss = true;
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            room = null;
            lose();
            score = 0;
            reached = boss = false;
        }
        if (!enabled || boss || mc.level == null || mc.player == null || !SkyBlock.here()) return;
        boolean now = TRAIL.think();
        if (++ticks % EVERY != 0 && !now) return;
        score = DungeonScore.total();
        if (score >= wanted) reached = true;
        DungeonGrid grid = score > 0 || reached ? DungeonMap.grid(mc) : null;
        DungeonGrid.Cell found = grid == null ? null : DungeonMap.blood(grid);
        if (found != null) {
            blood = found;
            room = new Vec3(grid.cornerX(blood) + 15.5, DungeonGrid.DOOR_Y, grid.cornerZ(blood) + 15.5);
        }
        Vec3 me = mc.player.position();
        if (!shows(me)) lose();
        else if (found != null) TRAIL.lead(mc, grid, () -> grid.way(grid.cellAt(me.x, me.z), blood), room, length);
    }

    private static void lose() { TRAIL.lose(); }

    /** Whether it already leads to the Blood Room. */
    static boolean leads(Vec3 me) { return shows(me); }

    private static boolean shows(Vec3 me) {
        return enabled && reached && !boss && room != null && !(Math.abs(me.x - room.x) < 15 && Math.abs(me.z - room.z) < 15);
    }

    // -- drawing ----------------------------------------------------------------------------

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != world || mc.player == null || !shows(mc.player.position())) return;
        TRAIL.draw(mc, Setting.Color.live(colour), width, arrows, marker, "Blood Room", room, through);
    }
}
