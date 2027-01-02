package com.clover.mining;

import com.clover.Text;
import com.clover.craft.Materials;
import com.clover.hud.Hud;
import com.clover.hud.TrackerHud;
import com.clover.mining.HollowsPlaces.Crystal;
import com.clover.mining.HollowsPlaces.Known;
import com.clover.mining.HollowsPlaces.Place;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Works out where the Metal Detector and the Wishing Compass point, from what they already tell you. */
public final class HollowsFinders {
    private HollowsFinders() { }

    private static final String DETECTOR = "mining.metalDetector";
    private static final int GOLD = 0xFFFFD24A;

    private static boolean detector = true, mark = true, pointer = true, compass = true;

    public static Module detector() {
        return new Module(DETECTOR, "Metal Detector Helper", "Works out which spot in the Mines of Divan the treasure is at.", "Mining", () -> detector, v -> { detector = v; left = List.of(); }, List.of(
                new Setting.Toggle("Mark the treasure", "A box where it is, or on each spot it can be at once there are few. Blocks in front still hide it.", () -> mark, v -> mark = v),
                new Setting.Toggle("Arrow", "An arrow that points at it from where you look.", () -> pointer, v -> pointer = v),
                new Setting.Note("How to use it", () -> "Hold the Metal Detector and stand still for a second, then do that again somewhere else until one spot is left. It has to have seen one of the four Keepers in this lobby, as their place tells it where the mine is. "
                        + "It works this out from the distance Hypixel shows you, but Hypixel may not allow help like this, so it is up to you."),
                Hud.position()));
    }

    public static Module compass() {
        return new Module("mining.wishingCompass", "Wishing Compass Helper", "Works out what place two Wishing Compasses point at, and puts it on the map.", "Mining", () -> compass, v -> { compass = v; first = null; using = null; }, List.of(
                new Setting.Note("How to use it", () -> "Use a Wishing Compass, walk at least 30 blocks to the side of where its line went, and use another in the same zone. Where the two lines cross goes on the Crystal Hollows Map. "
                        + "It works this out from the particles you see too, but Hypixel may not allow help like this, so it is up to you.")));
    }

    public static void init() {
        Hud.add(DETECTOR, "Metal Detector", .5f, .6f, () -> detector && HollowsPlaces.here() && System.currentTimeMillis() - heardAt < 3_000, HollowsFinders::draw);
        HollowsLoot.hear(line -> {
            line = line.trim();
            if (line.startsWith("You found ") && inMines()) left = List.of();
            if (line.equals("The Wishing Compass can't seem to locate anything!")) using = null;
        });
        ClientTickEvents.END_CLIENT_TICK.register(HollowsFinders::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> world());
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (Materials.id(player.getItemInHand(hand)).equals("WISHING_COMPASS")) used();
            return InteractionResult.PASS;
        });
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (Materials.id(player.getItemInHand(hand)).equals("WISHING_COMPASS")) used();
            return InteractionResult.PASS;
        });
    }

    private static Object world;

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            middle = null;
            left = List.of();
            using = first = null;
        }
        if (using != null && System.currentTimeMillis() - using.lastAt > 800) traced();
    }

    private static void tell(String what) {
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withStyle(ChatFormatting.GREEN).append(Component.literal(what).withStyle(ChatFormatting.GRAY))));
    }

    // -- the metal detector ----------------------------------------------------------------

    private static final Pattern TREASURE = Pattern.compile("TREASURE: (\\d+(?:\\.\\d+)?)m"), KEEPER = Pattern.compile("^Keeper of (Diamond|Lapis|Emerald|Gold)$");
    /** From each Keeper to the middle of the mine. */
    private static final Map<String, BlockPos> KEEPERS = Map.of("Diamond", new BlockPos(33, 0, 3), "Lapis", new BlockPos(-33, 0, -3), "Emerald", new BlockPos(-3, 0, 33), "Gold", new BlockPos(3, 0, -33));
    /** The spots a treasure can be at, from the middle. The same in every lobby, as the mine is always built alike. */
    private static final int[][] SPOTS = {{-38, -22, 26}, {38, -22, -26}, {-40, -22, 18}, {-41, -20, 22}, {-5, -21, 16}, {40, -22, -30}, {-42, -20, -28}, {-43, -22, -40}, {42, -19, -41}, {43, -21, -16}, {-1, -22, -20},
            {6, -21, 28}, {7, -21, 11}, {7, -21, 22}, {-12, -21, -44}, {12, -22, 31}, {12, -22, -22}, {12, -21, 7}, {12, -21, -43}, {-14, -21, 43}, {-14, -21, 22}, {-17, -21, 20}, {-20, -22, 0}, {1, -21, 20}, {19, -22, 29},
            {20, -22, 0}, {20, -21, -26}, {-23, -22, 40}, {22, -21, -14}, {-24, -22, 12}, {23, -22, 26}, {23, -22, -39}, {24, -22, 27}, {25, -22, 17}, {29, -21, -44}, {-31, -21, -12}, {-31, -21, -40}, {30, -21, -25},
            {-32, -21, -40}, {-36, -20, 42}, {-37, -21, -14}, {-37, -21, -22}};
    private static final double SLACK = .25;

    private static BlockPos middle;
    private static List<BlockPos> left = List.of();
    private static boolean lost;
    private static double metres;
    private static Vec3 stood;
    private static long heardAt;

    private static boolean inMines() { return com.clover.SkyBlock.place().startsWith("Mines of Divan"); }

    /** What the action bar says, from OverlayMessageMixin. */
    public static void actionBar(String text) {
        Minecraft mc = Minecraft.getInstance();
        if (!detector || !HollowsPlaces.here() || mc.player == null) return;
        Matcher m = TREASURE.matcher(Text.strip(text));
        if (!m.find()) return;
        double now = Double.parseDouble(m.group(1));
        Vec3 at = mc.player.position();
        heardAt = System.currentTimeMillis();
        if (middle == null) keepers(mc);
        // The distance is for where you were a moment ago, so it only counts once you stand still.
        if (middle != null && now == metres && at.equals(stood)) narrow(at, now);
        metres = now;
        stood = at;
    }

    private static void keepers(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e.getCustomName() == null) continue;
            Matcher m = KEEPER.matcher(Text.plain(e.getCustomName()).trim());
            if (m.matches()) {
                middle = e.blockPosition().offset(KEEPERS.get(m.group(1)));
                return;
            }
        }
    }

    private static void narrow(Vec3 at, double metres) {
        List<BlockPos> fits = left.stream().filter(p -> fits(p, at, metres)).toList();
        if (fits.isEmpty()) {
            // A new treasure, or the first.
            fits = new ArrayList<>();
            for (int[] s : SPOTS) if (fits(middle.offset(s[0], s[1], s[2]), at, metres)) fits.add(middle.offset(s[0], s[1], s[2]));
        }
        lost = fits.isEmpty();
        left = fits;
    }

    /** Hypixel measures from your feet to the corner above the chest. */
    private static boolean fits(BlockPos p, Vec3 at, double metres) { return Math.abs(at.distanceTo(new Vec3(p.getX(), p.getY() + 1, p.getZ())) - metres) < SLACK; }

    private static void world() {
        if (!detector || !mark || left.isEmpty() || left.size() > 5 || !HollowsPlaces.here()) return;
        boolean sure = left.size() == 1;
        float pulse = .75f + .25f * (float) Math.sin(System.currentTimeMillis() / 230.0);
        int c = sure ? GOLD : 0xFFE8E2F4;
        for (BlockPos p : left) {
            Gizmos.cuboid(new AABB(p).inflate(.01), GizmoStyle.strokeAndFill(c, 3f, Draw.alpha(c, (sure ? .3f : .12f) * pulse)));
            // So it can be seen from across the heaps of scrap.
            Gizmos.line(new Vec3(p.getX() + .5, p.getY() + 1, p.getZ() + .5), new Vec3(p.getX() + .5, p.getY() + 26, p.getZ() + .5), Draw.alpha(c, sure ? .8f : .4f), 4f);
            Gizmos.billboardText(sure ? "Treasure" : "Maybe", Vec3.atCenterOf(p).add(0, 1.1, 0), TextGizmo.Style.forColorAndCentered(0xFFFFFFFF).withScale(.45f));
        }
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        Minecraft mc = Minecraft.getInstance();
        boolean made = sample && System.currentTimeMillis() - heardAt >= 3_000;
        boolean sure = made || left.size() == 1;
        String title = made || sure ? "Treasure" : middle == null ? "Find a Keeper first" : left.isEmpty() ? lost ? "Not a known spot" : "Stand still" : left.size() + " spots left";
        String detail = made ? "24m, 3 down" : sure ? Math.round(metres) + "m" + rise(mc) : middle == null ? "Their place tells where the mine is" : left.isEmpty() ? Math.round(metres) + "m away" : "Stand still somewhere else";
        boolean arrow = pointer && sure;
        int from = arrow ? 24 : 0, w = from + Math.max(font.width(title), font.width(detail)) + 4, h = 24;
        if (g == null) return new int[]{w, h};
        if (arrow) {
            float turn = 30;
            if (!made && mc.player != null) {
                BlockPos p = left.getFirst();
                float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
                Vec3 me = mc.player.getPosition(part);
                turn = (float) Math.toDegrees(Math.atan2(-(p.getX() + .5 - me.x), p.getZ() + .5 - me.z)) - mc.player.getViewYRot(part);
            }
            HollowsMap.icon(g, HollowsMap.ARROW, x + 11, y + 12, 20, turn, 1);
        }
        Draw.text(g, font, title, x + from + 2, y + 3, sure ? GOLD : Theme.accent());
        Draw.text(g, font, detail, x + from + 2, y + 14, sure ? Theme.text() : TrackerHud.labelColour());
        return new int[]{w, h};
    }

    private static String rise(Minecraft mc) {
        if (mc.player == null || left.isEmpty()) return "";
        long up = Math.round(left.getFirst().getY() + 1 - mc.player.getY());
        return up == 0 ? "" : ", " + Math.abs(up) + (up > 0 ? " up" : " down");
    }

    // -- the Wishing Compass ---------------------------------------------------------------

    /** One compass's line of particles: where it was used, and the first and last of them. */
    private static final class Trace {
        final Vec3 eye;
        final String zone;
        final long at = System.currentTimeMillis();
        long lastAt = at + 2_000;
        Vec3 start, end;
        int n;

        Trace(Vec3 eye) {
            this.eye = eye;
            zone = HollowsPlaces.zone(eye.x, eye.y, eye.z);
        }

        Vec3 way() { return end.subtract(start).normalize(); }
    }

    private static Trace using, first;
    private static final double STEP = 1.2, FROM_YOU = 4, CROSSES = 8;

    private static void used() {
        Minecraft mc = Minecraft.getInstance();
        // One press can count as using it on a block and in the air.
        if (!compass || !HollowsPlaces.here() || mc.player == null || using != null && System.currentTimeMillis() - using.at < 500) return;
        using = new Trace(mc.player.getEyePosition());
    }

    /** Every particle the server sends, from ServerParticlesMixin. */
    public static void particle(ParticleType<?> type, double x, double y, double z) {
        Trace t = using;
        if (t == null || type != ParticleTypes.HAPPY_VILLAGER) return;
        Vec3 at = new Vec3(x, y, z);
        if (at.distanceTo(t.end == null ? t.eye : t.end) > (t.end == null ? FROM_YOU : STEP)) return;
        if (t.start == null) t.start = at;
        t.end = at;
        t.n++;
        t.lastAt = System.currentTimeMillis();
    }

    private static void traced() {
        Trace t = using;
        using = null;
        // Nothing came of it, or too little to tell where it goes.
        if (t.n < 5 || t.start.distanceTo(t.end) < 2) return;
        if (first == null || !first.zone.equals(t.zone)) {
            first = t;
            tell("Got the first line. Use another Wishing Compass in the " + t.zone + ", at least 30 blocks to the side.");
            return;
        }
        Vec3 at = cross(first.start, first.way(), t.start, t.way());
        if (at == null || !HollowsPlaces.inside(at.x, at.y, at.z)) {
            first = t;
            tell("Those two lines don't cross well. Use another one further to the side.");
            return;
        }
        first = null;
        Place p = target(t.zone);
        String where = Math.round(at.x) + " " + Math.round(at.y) + " " + Math.round(at.z);
        if (p != null) HollowsPlaces.lobby().found(p, at.x, at.y, at.z, Known.SEEN);
        tell(p == null ? "The compasses point at " + where + "." : p.title + " is at " + where + ", and is on your map.");
    }

    /** Where two lines come nearest to each other, if that is near enough and ahead on both. */
    static Vec3 cross(Vec3 a, Vec3 u, Vec3 b, Vec3 v) {
        Vec3 w = a.subtract(b);
        double uv = u.dot(v), bottom = 1 - uv * uv;
        // Under about five degrees apart, a small error moves the crossing a long way.
        if (bottom < .0076) return null;
        double s = (uv * v.dot(w) - u.dot(w)) / bottom, t = (v.dot(w) - uv * u.dot(w)) / bottom;
        Vec3 one = a.add(u.scale(s)), two = b.add(v.scale(t));
        return s < 0 || t < 0 || one.distanceTo(two) > CROSSES ? null : one.add(two).scale(.5);
    }

    /** What a compass looks for in each zone, or null when it isn't sure. */
    private static Place target(String zone) {
        Place p = switch (zone) {
            case "Jungle" -> Materials.carried("JUNGLE_KEY") > 0 ? Place.TEMPLE : Place.ODAWA;
            case "Mithril Deposits" -> Place.DIVAN;
            case "Goblin Holdout" -> CrystalTracker.scented() ? Place.QUEEN : Place.KING;
            case "Precursor Remnants" -> Place.CITY;
            case "Magma Fields" -> Place.KHAZAD;
            default -> null;
        };
        if (p == null) return null;
        Crystal c = HollowsPlaces.crystal(p == Place.ODAWA ? Place.TEMPLE : p == Place.KING ? Place.QUEEN : p);
        return c == Crystal.FOUND || c == Crystal.PLACED ? null : p;
    }
}
