package com.clover.mining;

import com.clover.Text;
import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.TrackerHud;
import com.clover.mining.HollowsLoot.Book;
import com.clover.mining.HollowsLoot.From;
import com.clover.mining.HollowsLoot.Haul;
import com.clover.mining.HollowsLoot.Tally;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the treasure chests you dig up, shows where to look to pick their lock, and adds up the powder in them.
 *
 * It only shows. You still have to turn to the lock yourself.
 */
public final class PowderChests {
    private PowderChests() { }

    private static final String ID = "mining.powderChests", RUN = "This session", EVER = "All time", BUSY = "While you find chests", HOLLOWS = "In the Crystal Hollows";
    private static final Pattern TIMES = Pattern.compile("^Quickly aim at the particles on the chest (\\d+) times in a row to unlock it\\.$");
    /** A chest is gone a minute after you dig it up. */
    private static final long LASTS = 60_000, CLOSE = 1_500, IDLE = 120_000, LINGER = 300_000, DOUBLE = 15 * 60_000;
    private static final double NEAR = 12;
    private static final int LATE = 0xFFFF6B5E, READY = 0xFF7CFFA0;

    private static boolean enabled = true, glow = true, aim = true, clock = true, alert = true, rates = true, loose = true;
    private static int colour = 0xFFFFC94A;
    private static String span = RUN, where = BUSY;
    private static double most = 2;

    private static final class Chest {
        final long at = System.currentTimeMillis();
        int done;
        Vec3 lock;
        long lockAt;
    }

    private static final Map<BlockPos, Chest> chests = new HashMap<>();
    /** Chests that appeared, until chat says whether one is yours. */
    private static final Map<BlockPos, Long> fresh = new HashMap<>();
    private static final Book book = new Book("powder-chests");
    private static Object world;
    private static int owed, needed;
    private static long owedAt, busyAt, tickedAt, doubleUntil;

    public static Module module() {
        return new Module(ID, "Powder Chest Helper", "Lights up the chests you dig up, shows where their lock is and counts your powder.", "Mining", () -> enabled, v -> { enabled = v; chests.clear(); }, List.of(
                new Setting.Section("Chests", "The treasure chests you find while you mine."),
                new Setting.Toggle("Light up chests", "An outline around each chest you dug up. Blocks in front still hide it.", () -> glow, v -> glow = v),
                new Setting.Color("Chest colour", "It turns red when the chest is about to go.", () -> colour, v -> colour = v),
                new Setting.Toggle("Show the lock", "A mark where you have to look, which turns green once you look at it.", () -> aim, v -> aim = v),
                new Setting.Toggle("Time left", "How long until the chest is gone, and how much of the lock is done.", () -> clock, v -> clock = v),
                new Setting.Toggle("Chest alert", "A title and a sound when you dig one up.", () -> alert, v -> alert = v),
                new Setting.Section("Powder", "The readout that adds up what you got."),
                new Setting.Choice("Count", "What the readout adds up.", List.of(RUN, EVER), () -> span, v -> span = v),
                new Setting.Toggle("Structure chests too", "Also counts the chests that stand in the temple, the city and other places.", () -> loose, v -> loose = v),
                new Setting.Toggle("Averages", "Powder per chest and per hour.", () -> rates, v -> rates = v),
                new Setting.Slider("Items", "How many kinds of loot get a line. The rest are added up in one.", 0, 15, 1, () -> most, v -> most = v, ""),
                new Setting.Choice("Show it", "When the readout is on your screen.", List.of(BUSY, HOLLOWS), () -> where, v -> where = v),
                new Setting.Action("New session", "Starts this session's count over.", "Start", () -> book.session = new Tally()),
                new Setting.Action("Clear all time", "Forgets everything counted on this profile, this session too.", "Clear", book::clear),
                new Setting.Note("How it counts", () -> "The loot is what chat lists when you open a chest. Time counts until two minutes after the last chest. Clover only shows where the lock is, and never turns your view for you."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Powder Chests", .7f, .1f, () -> enabled && HollowsPlaces.here() && (where.equals(HOLLOWS) || System.currentTimeMillis() - busyAt < LINGER), PowderChests::draw);
        HollowsLoot.hear(PowderChests::chat);
        HollowsLoot.onHaul(PowderChests::opened);
        ClientTickEvents.END_CLIENT_TICK.register(PowderChests::tick);
        LevelRenderEvents.BEFORE_GIZMOS.register(ctx -> world());
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> book.save());
    }

    private static boolean on() { return enabled && HollowsPlaces.here(); }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis(), passed = Math.clamp(now - tickedAt, 0, 1000);
        tickedAt = now;
        if (mc.level != world) {
            world = mc.level;
            chests.clear();
            fresh.clear();
            owed = 0;
            doubleUntil = 0;
        }
        book.tick();
        if (!on() || mc.level == null) {
            chests.clear();
            return;
        }
        book.load();
        if (now - busyAt < IDLE) {
            book.session.ms += passed;
            book.ever.ms += passed;
            book.changed();
        }
        fresh.values().removeIf(at -> now - at > CLOSE);
        if (now - owedAt > CLOSE) owed = 0;
        chests.entrySet().removeIf(e -> now - e.getValue().at > LASTS || mc.level.isLoaded(e.getKey()) && !mc.level.getBlockState(e.getKey()).is(Blocks.CHEST));
    }

    // -- finding them ----------------------------------------------------------------------

    /** Every block the server changes, from ServerBlocksMixin. */
    public static void block(BlockPos pos, BlockState state) {
        if (!on() || !state.is(Blocks.CHEST) || chests.containsKey(pos)) return;
        fresh.put(pos.immutable(), System.currentTimeMillis());
        claim();
    }

    private static void chat(String said) {
        String line = said.trim();
        if (!enabled) return;
        long now = System.currentTimeMillis();
        Matcher m;
        if (line.equals("You uncovered a treasure chest!")) {
            busyAt = owedAt = now;
            owed++;
            if (alert) Alerts.show("Treasure chest!", "You have a minute to open it", colour);
            claim();
        } else if ((m = TIMES.matcher(line)).matches()) needed = Integer.parseInt(m.group(1));
        else if (line.equals("2X POWDER STARTED!")) doubleUntil = now + DOUBLE;
        else if (line.equals("2X POWDER ENDED!")) doubleUntil = 0;
    }

    /** The chest and the line about it arrive in either order, and the nearest new one is yours. */
    private static void claim() {
        Minecraft mc = Minecraft.getInstance();
        while (owed > 0 && mc.player != null) {
            BlockPos best = null;
            double near = NEAR * NEAR;
            for (BlockPos p : fresh.keySet()) {
                double d = mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p));
                if (d < near) {
                    near = d;
                    best = p;
                }
            }
            if (best == null) return;
            fresh.remove(best);
            chests.put(best, new Chest());
            owed--;
        }
    }

    // -- the lock --------------------------------------------------------------------------

    /** Every particle the server sends, from ServerParticlesMixin. */
    public static void particle(ParticleType<?> type, double x, double y, double z) {
        if (type != ParticleTypes.CRIT || chests.isEmpty()) return;
        Vec3 at = new Vec3(x, y, z);
        for (Map.Entry<BlockPos, Chest> e : chests.entrySet()) if (new AABB(e.getKey()).inflate(.35).contains(at)) {
            e.getValue().lock = at;
            e.getValue().lockAt = System.currentTimeMillis();
        }
    }

    /** Every sound the server sends, from ServerBlocksMixin. Each part of a lock has one, and so does failing. */
    public static void sound(SoundEvent sound, float pitch) {
        if (chests.isEmpty()) return;
        boolean good = same(sound, SoundEvents.EXPERIENCE_ORB_PICKUP) && pitch == 1;
        if (!good && !same(sound, SoundEvents.VILLAGER_NO)) return;
        Chest c = working();
        if (c == null) return;
        c.done = good ? c.done + 1 : 0;
        // The next part is somewhere else.
        if (good) c.lock = null;
    }

    /** By name, as a server can send a sound as its own. */
    private static boolean same(SoundEvent a, SoundEvent b) { return a.location().equals(b.location()); }

    /** The chest whose lock showed last, as only one can be picked at a time. */
    private static Chest working() {
        Chest best = null;
        for (Chest c : chests.values()) if (System.currentTimeMillis() - c.lockAt < 10_000 && (best == null || c.lockAt > best.lockAt)) best = c;
        return best;
    }

    private static void opened(Haul haul) {
        if (!enabled || haul.from() == From.NUCLEUS || haul.from() == From.LOOT && !loose) return;
        book.load();
        busyAt = System.currentTimeMillis();
        book.session.add(haul);
        book.ever.add(haul);
        book.changed();
        if (haul.from() != From.LOCKED) return;
        Chest was = working();
        Minecraft mc = Minecraft.getInstance();
        if (was != null) chests.values().remove(was);
        else if (mc.player != null) chests.keySet().stream().min(java.util.Comparator.comparingDouble(p -> mc.player.getEyePosition().distanceToSqr(Vec3.atCenterOf(p)))).ifPresent(chests::remove);
    }

    // -- in the world ----------------------------------------------------------------------

    private static void world() {
        Minecraft mc = Minecraft.getInstance();
        if (!on() || chests.isEmpty() || mc.level != world || mc.player == null) return;
        long now = System.currentTimeMillis();
        float pulse = .75f + .25f * (float) Math.sin(now / 230.0);
        float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 eye = mc.player.getEyePosition(part), look = mc.player.getViewVector(part);
        for (Map.Entry<BlockPos, Chest> e : chests.entrySet()) {
            BlockPos p = e.getKey();
            Chest chest = e.getValue();
            long left = Math.max(0, LASTS - (now - chest.at));
            int c = Draw.lerp(LATE, Setting.Color.live(colour), Math.clamp((left - 8_000) / 12_000f, 0, 1));
            AABB box = new AABB(p.getX() + .06, p.getY(), p.getZ() + .06, p.getX() + .94, p.getY() + .88, p.getZ() + .94);
            if (glow) {
                Gizmos.cuboid(box.inflate(.005), GizmoStyle.strokeAndFill(c, 3f, Draw.alpha(c, .22f * pulse)));
                Gizmos.cuboid(box.inflate(.06), GizmoStyle.fill(Draw.alpha(c, .1f * pulse)));
            }
            if (clock) {
                Vec3 top = new Vec3(p.getX() + .5, p.getY() + 1.15, p.getZ() + .5);
                Gizmos.billboardText(left / 1000 + 1 + "s" + (chest.done > 0 ? "  " + chest.done + (needed > 0 ? "/" + needed : "") : ""), top, TextGizmo.Style.forColorAndCentered(0xFF000000 | c).withScale(.4f));
            }
            if (!aim || chest.lock == null || now - chest.lockAt > 3_000) continue;
            Vec3 lock = outside(box, chest.lock);
            boolean on = off(eye, look, lock) < .09;
            int ring = on ? READY : 0xFFFFFFFF;
            double r = .045 + .015 * pulse;
            Gizmos.cuboid(new AABB(lock, lock).inflate(r), GizmoStyle.fill(ring));
            Gizmos.cuboid(new AABB(lock, lock).inflate(on ? .1 : .1 + .06 * (1 - now % 700 / 700.0)), GizmoStyle.stroke(ring, 2.5f));
        }
    }

    /** The same spot, but never inside the chest, where it couldn't be seen. */
    static Vec3 outside(AABB box, Vec3 v) {
        if (!box.contains(v)) return v;
        double[] gaps = {v.x - box.minX, box.maxX - v.x, v.z - box.minZ, box.maxZ - v.z, box.maxY - v.y};
        int best = 0;
        for (int i = 1; i < 5; i++) if (gaps[i] < gaps[best]) best = i;
        return switch (best) {
            case 0 -> new Vec3(box.minX - .02, v.y, v.z);
            case 1 -> new Vec3(box.maxX + .02, v.y, v.z);
            case 2 -> new Vec3(v.x, v.y, box.minZ - .02);
            case 3 -> new Vec3(v.x, v.y, box.maxZ + .02);
            default -> new Vec3(v.x, box.maxY + .02, v.z);
        };
    }

    /** How far from your crosshair a point is, in blocks at its own distance. */
    private static double off(Vec3 eye, Vec3 look, Vec3 at) {
        Vec3 to = at.subtract(eye);
        double along = to.dot(look);
        return along <= 0 ? Double.MAX_VALUE : to.subtract(look.scale(along)).length();
    }

    // -- on the screen ---------------------------------------------------------------------

    private static List<HudCard.Row> rows;
    private static long rowsAt;
    private static String rowsOf = "";

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean all = span.equals(EVER);
        Tally t = all ? book.ever : book.session;
        String title = all ? "Powder chests, all time" : "Powder chests";
        if (sample && t.n == 0) return TrackerHud.draw(g, font, x, y, title, "148.2k", Theme.obs(), List.of(new HudCard.Row("Chests", "52"), new HudCard.Row("Per chest", "2.8k"), new HudCard.Row("Per hour", "431k"),
                new HudCard.Row("Flawed Ruby", "96 §8· 420k"), new HudCard.Row("Other loot", "14 §8· 1.1m"), new HudCard.Row("2x Powder", "9m 20s", Theme.pos())), -1f);
        long now = System.currentTimeMillis();
        String of = span + (int) most + rates;
        if (rows == null || now - rowsAt >= 500 || now < rowsAt || !of.equals(rowsOf)) {
            rowsAt = now;
            rowsOf = of;
            rows = new ArrayList<>();
            rows.add(new HudCard.Row("Chests", String.format(Locale.ROOT, "%,d", t.n)));
            if (rates && t.n > 0) rows.add(new HudCard.Row("Per chest", Hud.compact((double) t.powder / t.n)));
            // A minute in, a single chest would still make it a huge number.
            if (rates && t.ms >= 3 * 60_000) rows.add(new HudCard.Row("Per hour", Hud.compact(t.powder * 3_600_000.0 / t.ms)));
            HollowsLoot.rows(rows, t, (int) most, false);
            rows.add(new HudCard.Row("Time", Hud.time(t.ms)));
            if (doubleUntil > now) rows.add(new HudCard.Row("2x Powder", Hud.time(doubleUntil - now), Theme.pos()));
            if (!chests.isEmpty()) {
                long first = chests.values().stream().mapToLong(c -> c.at).min().orElse(now), left = Math.max(0, LASTS - (now - first)) / 1000 + 1;
                rows.add(new HudCard.Row(chests.size() == 1 ? "Unopened chest" : chests.size() + " unopened", left + "s", left <= 15 ? Theme.neg() : Theme.text()));
            }
        }
        return TrackerHud.draw(g, font, x, y, title, Hud.compact(t.powder), Theme.obs(), rows, -1f);
    }
}
