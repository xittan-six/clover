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
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A trail on the floor to the Blood Room, once the run is worth the score you want.
 */
public final class BloodLine {
    private BloodLine() { }

    private static final Pattern FLOOR = Pattern.compile("The Catacombs \\(([EFM]\\d?)\\)"), CLEARED = Pattern.compile("Cleared: (\\d+)%(?: \\((\\d+)\\))?"),
            ELAPSED = Pattern.compile("Time Elapsed: (?:(\\d+)h ?)?(?:(\\d+)m ?)?(?:(\\d+)s)?"), ROOMS = Pattern.compile("Completed Rooms: (\\d+)"),
            SECRETS = Pattern.compile("Secrets Found: ([\\d.]+)%"), CRYPTS = Pattern.compile("Crypts: (\\d+)"), DEATHS = Pattern.compile("Team Deaths: (\\d+)"),
            PUZZLE = Pattern.compile("^ .+: \\[[✖✦]].*"), BOSS = Pattern.compile("^\\[BOSS] (?!The Watcher)[^:]+: .+");
    /** How many of its secrets a floor wants, in percent, and how many seconds it gives. */
    private static final Map<String, int[]> FLOORS = Map.ofEntries(Map.entry("F1", new int[]{30, 600}), Map.entry("F2", new int[]{40, 600}), Map.entry("F3", new int[]{50, 600}),
            Map.entry("F4", new int[]{60, 720}), Map.entry("F5", new int[]{70, 600}), Map.entry("F6", new int[]{85, 720}), Map.entry("F7", new int[]{100, 840}),
            Map.entry("M1", new int[]{100, 480}), Map.entry("M2", new int[]{100, 480}), Map.entry("M3", new int[]{100, 480}), Map.entry("M4", new int[]{100, 480}),
            Map.entry("M5", new int[]{100, 480}), Map.entry("M6", new int[]{100, 600}), Map.entry("M7", new int[]{100, 840}));
    private static final int EVERY = 4;
    private static boolean enabled = true, arrows = true, marker = true, through = true;
    private static double wanted = 300, width = 40, length = 48;
    private static int colour = 0xFFFF4B4B;

    private static Object world;
    private static int score;
    /** Reached once is reached: the numbers behind it can dip for a moment when a room is finished. */
    private static boolean reached, boss;
    private static long bloodDone;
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
                new Setting.Note("How it works", () -> "The score counts the Blood Room and the boss as done, as they still are to come. The way is read from your dungeon map, so the Blood Room has to be on there first. "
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
        else if (line.equals("[BOSS] The Watcher: You have proven yourself. You may pass.")) bloodDone = System.currentTimeMillis();
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            room = null;
            lose();
            score = 0;
            reached = boss = false;
            bloodDone = 0;
        }
        if (!enabled || boss || mc.level == null || mc.player == null || !SkyBlock.here()) return;
        TRAIL.think();
        if (++ticks % EVERY != 0) return;
        score = score();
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

    // -- the score --------------------------------------------------------------------------

    private static double number(Iterable<String> lines, Pattern p, double or) {
        for (String l : lines) {
            Matcher m = p.matcher(l);
            if (m.find()) return Double.parseDouble(m.group(1));
        }
        return or;
    }

    /**
     * What the run is worth with the Blood Room and the boss done, or 0 outside one. The sidebar has a score too, which
     * knows about everything but counts those two as missing; the better of both is taken, as this one can't
     * see a mimic or the mayor's bonus.
     */
    private static int score() {
        int[] needs = null;
        double percent = 0, seconds = 0;
        int told = 0;
        for (String l : SkyBlock.sidebar()) {
            Matcher floor = FLOOR.matcher(l), cleared = CLEARED.matcher(l), time = ELAPSED.matcher(l);
            if (floor.find()) needs = FLOORS.get(floor.group(1));
            if (cleared.find()) {
                percent = Integer.parseInt(cleared.group(1));
                if (cleared.group(2) != null) told = Integer.parseInt(cleared.group(2));
            }
            if (time.find()) for (int i = 1; i <= 3; i++) seconds = seconds * 60 + (time.group(i) == null ? 0 : Integer.parseInt(time.group(i)));
        }
        List<String> tab = SkyBlock.tab();
        double rooms = number(tab, ROOMS, 0);
        // The Entrance can't be worth 300.
        if (needs == null || percent == 0 || rooms == 0) return 0;
        double total = Math.round(rooms * 100 / percent);
        // A little after the Watcher says so, when the tab list counts it as well.
        int coming = bloodDone != 0 && System.currentTimeMillis() - bloodDone > 5500 ? 1 : 2;
        double now = Math.min(1, rooms / total), then = Math.min(1, (rooms + coming) / total);
        int penalty = 2 * (int) number(tab, DEATHS, 0) + 10 * (int) tab.stream().filter(l -> PUZZLE.matcher(l).matches()).count();
        int skill = 20 + Math.clamp((int) (80 * then) - penalty, 0, 80);
        int explore = (int) (60 * then) + (int) (40 * Math.min(1, number(tab, SECRETS, 0) / needs[0]));
        int mine = skill + explore + speed(seconds, needs[1]) + (int) Math.min(5, number(tab, CRYPTS, 0));
        int gain = (int) (80 * then) - (int) (80 * now) + (int) (60 * then) - (int) (60 * now);
        return Math.max(mine, told == 0 ? 0 : told + gain);
    }

    /** 100 in time, and less and less taken off the longer it goes over. */
    private static int speed(double seconds, int limit) {
        double over = (seconds - limit) * 100 / limit;
        if (over <= 0) return 100;
        double off = over < 20 ? over / 2 : over < 40 ? 10 + (over - 20) / 4 : over < 50 ? 15 + (over - 40) / 5 : over < 60 ? 17 + (over - 50) / 6 : 18 + 2 / 3.0 + (over - 60) / 7;
        return Math.clamp(100 - (int) off, 0, 100);
    }

    // -- drawing ----------------------------------------------------------------------------

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != world || mc.player == null || !shows(mc.player.position())) return;
        TRAIL.draw(mc, Setting.Color.live(colour), width, arrows, marker, "Blood Room", room, through);
    }
}
