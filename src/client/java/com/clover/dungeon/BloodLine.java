package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.visual.GroundTrail;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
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
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A trail on the floor to the Blood Room, once the run is worth the score you want.
 *
 * Where the room is and which rooms lead to it comes from the dungeon's own map, so only what is on there is used. A dungeon is
 * a grid of rooms 32 blocks apart, and so is the map in pixels: knowing one room on both, the entrance or the one you
 * are in, gives all the others.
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
    /** The map's colours for the entrance and the Blood Room. */
    private static final byte GREEN = 30, RED = 18;
    private static final int EVERY = 4;
    /** Off the trail by this much, or after this long, the way is looked for again. */
    private static final double LOST = 5;
    private static final long AGAIN_MS = 2500, SLICE = 2_000_000;

    private static boolean enabled = true, arrows = true, marker = true, through = true;
    private static double wanted = 300, width = 40, length = 48;
    private static int colour = 0xFFFF4B4B;

    private static Object world;
    private static MapId map;
    private static int score;
    /** Reached once is reached: the numbers behind it can dip for a moment when a room is finished. */
    private static boolean reached, boss;
    private static long bloodDone;
    /** How far the world's grid is from the map's, by how often it was seen. */
    private static final Map<Long, Integer> VOTES = new HashMap<>();
    private static DungeonGrid grid;
    private static DungeonGrid.Cell blood;
    private static Vec3 room;
    private static DungeonWalk search;
    private static List<Vec3> way = List.of();
    private static long searchedAt;
    private static int ticks;
    private static double far;
    private static final GroundTrail TRAIL = new GroundTrail();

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
            map = null;
            grid = null;
            room = null;
            lose();
            score = 0;
            reached = boss = false;
            bloodDone = 0;
            VOTES.clear();
        }
        if (!enabled || boss || mc.level == null || mc.player == null || !SkyBlock.here()) return;
        if (search != null && search.go(SLICE)) {
            way = search.found();
            search = null;
        }
        if (++ticks % EVERY != 0) return;
        score = score();
        if (score >= wanted) reached = true;
        if (score > 0) find(mc);
        if (shows(mc.player.position())) lead(mc);
        else lose();
    }

    private static void lose() {
        search = null;
        way = List.of();
        TRAIL.clear();
    }

    private static boolean shows(Vec3 me) {
        return enabled && reached && !boss && room != null && !(Math.abs(me.x - room.x) < 15 && Math.abs(me.z - room.z) < 15);
    }

    // -- the way ----------------------------------------------------------------------------

    /** Keeps to the way last found while you are on it, and looks for a new one when you aren't. */
    private static void lead(Minecraft mc) {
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
            DungeonGrid.Way rooms = grid.way(grid.cellAt(me.x, me.z), blood);
            searchedAt = now;
            // A doorway or a wall is in no room of the map: the old way does until you are through.
            if (rooms != null) search = new DungeonWalk(mc.level, grid, rooms, me, room);
        }
        if (on == null || near > LOST * 3) {
            TRAIL.clear();
            far = me.distanceTo(room);
            return;
        }
        List<Vec3> rest = new ArrayList<>(way.subList(next, way.size()));
        rest.addFirst(on);
        far = near;
        for (int i = 1; i < rest.size(); i++) far += rest.get(i - 1).distanceTo(rest.get(i));
        TRAIL.lay(mc, rest, length);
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

    // -- the room ---------------------------------------------------------------------------

    private static void find(Minecraft mc) {
        ItemStack held = mc.player.getInventory().getItem(8);
        if (held.is(Items.FILLED_MAP) && held.has(DataComponents.MAP_ID)) map = held.get(DataComponents.MAP_ID);
        MapItemSavedData data = map == null ? null : MapItem.getSavedData(map, mc.level);
        if (data == null) return;
        int[] in = corner(data.colors, GREEN, 0, 0, 1);
        if (in == null) return;
        int size = in[2], step = size + 4;
        // Mort stands in the entrance and never leaves it, so he settles it.
        for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof ArmorStand && e.hasCustomName() && Text.plain(e.getCustomName()).trim().equals("Mort")) vote(DungeonGrid.world(e.getX()) - in[0] / step, DungeonGrid.world(e.getZ()) - in[1] / step, 1000);
        for (MapDecoration d : data.getDecorations()) {
            if (!d.type().value().equals(MapDecorationTypes.FRAME.value())) continue;
            // Your own arrow trails behind you, so only from well inside a room.
            double x = mc.player.getX() + 8, z = mc.player.getZ() + 8;
            if (Math.abs(x - Math.floor(x / DungeonGrid.ROOM) * DungeonGrid.ROOM - 16) > 9 || Math.abs(z - Math.floor(z / DungeonGrid.ROOM) * DungeonGrid.ROOM - 16) > 9) continue;
            int px = d.x() / 2 + 64 - in[0] % step + 2, pz = d.y() / 2 + 64 - in[1] % step + 2;
            vote(DungeonGrid.world(mc.player.getX()) - Math.floorDiv(px, step), DungeonGrid.world(mc.player.getZ()) - Math.floorDiv(pz, step), 1);
        }
        var best = VOTES.entrySet().stream().max(Map.Entry.comparingByValue()).orElse(null);
        if (best == null || best.getValue() < 6) return;
        int[] blooded = corner(data.colors, RED, in[0] % step, in[1] % step, step);
        if (blooded == null || blooded[2] != size) return;
        // A copy, because the map is drawn on while the dungeon is explored.
        grid = new DungeonGrid(data.colors.clone(), in[0] % step, in[1] % step, size, (int) (best.getKey() >> 32), best.getKey().intValue());
        blood = new DungeonGrid.Cell(blooded[0] / step, blooded[1] / step);
        room = new Vec3(grid.cornerX(blood) + 15.5, DungeonGrid.DOOR_Y, grid.cornerZ(blood) + 15.5);
    }

    private static void vote(int dx, int dz, int by) { VOTES.merge((long) dx << 32 | dz & 0xffffffffL, by, Integer::sum); }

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

    // -- drawing ----------------------------------------------------------------------------

    private static void draw() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.level != world || mc.player == null || !shows(mc.player.position())) return;
        int c = Setting.Color.live(colour);
        TRAIL.draw(c, width, arrows);
        if (marker) GroundTrail.stop(room, mc.player.getEyePosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true)), c, "Blood Room", Math.max(1, Math.round(far)) + "m", through);
    }
}
