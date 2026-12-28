package com.clover.custom;

import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.PowerParticleOption;
import net.minecraft.core.particles.SpellParticleOption;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;

import java.util.function.IntFunction;

/**
 * What each rune looks like. Every effect is written once against {@link Out}, so the world and
 * the customizer's preview play the same one.
 *
 * Followed from how the wikis describe the runes. They have nothing on Lavatears, Grand Freezing,
 * Harmony, Heartsplosion, Spellbound or Blazing Sun, so those go by the rune's own tooltip, and
 * nothing on what a level changes, so here a higher level is a fuller effect.
 */
final class RuneFx {

    /** A particle of the game's own, and how the preview draws and moves it. */
    enum Bit {
        LAVA_DRIP(c -> ParticleTypes.DRIPPING_LAVA, "drip_hang", 0xFFFF7A1A, .02f, 26, .13f),
        LAVA_FALL(c -> ParticleTypes.FALLING_LAVA, "drip_fall", 0xFFFF7A1A, .05f, 20, .13f),
        WATER_FALL(c -> ParticleTypes.FALLING_WATER, "drip_fall", 0xFF4A78FF, .05f, 20, .13f),
        SPLASH(c -> ParticleTypes.SPLASH, "splash_1", 0xFF6FA0FF, .05f, 14, .12f),
        FLAME(c -> ParticleTypes.FLAME, "flame", -1, 0, 16, .16f),
        SMALL_FLAME(c -> ParticleTypes.SMALL_FLAME, "flame", -1, 0, 14, .09f),
        SMOKE(c -> ParticleTypes.SMOKE, "generic_5", 0xFF686868, -.004f, 18, .13f),
        LARGE_SMOKE(c -> ParticleTypes.LARGE_SMOKE, "generic_6", 0xFF5C5C5C, -.004f, 22, .24f),
        CLOUD(c -> ParticleTypes.CLOUD, "generic_7", 0xFFF2F2F2, 0, 18, .22f),
        WITCH(c -> ParticleTypes.WITCH, "spell_3", 0xFFB04CE0, -.004f, 16, .14f),
        HAPPY(c -> ParticleTypes.HAPPY_VILLAGER, "glint", 0xFF4BE04B, 0, 22, .15f),
        SPARK(c -> ParticleTypes.FIREWORK, "spark_4", -1, .004f, 26, .12f),
        CRIT(c -> ParticleTypes.CRIT, "critical_hit", 0xFFFFE9A8, .02f, 12, .14f),
        ENCHANT(c -> ParticleTypes.ENCHANT, "sga_a", 0xFFD9C8FF, 0, 28, .12f),
        VOID(c -> ParticleTypes.MYCELIUM, "generic_0", 0xFF7D6C8C, .01f, 30, .06f),
        PORTAL(c -> ParticleTypes.PORTAL, "generic_3", 0xFF9A3BE0, 0, 28, .1f),
        HEART(c -> ParticleTypes.HEART, "heart", -1, -.002f, 18, .2f),
        NOTE(c -> ParticleTypes.NOTE, "note", -1, -.002f, 14, .2f),
        SLIME(c -> ParticleTypes.ITEM_SLIME, "generic_7", 0xFF6FD25A, .04f, 18, .12f),
        SNOW(c -> ParticleTypes.ITEM_SNOWBALL, "generic_6", 0xFFFFFFFF, .04f, 18, .12f),
        FLAKE(c -> ParticleTypes.SNOWFLAKE, "generic_4", 0xFFE4F4FF, .004f, 26, .12f),
        SOUL(c -> ParticleTypes.SOUL, "soul_3", -1, -.003f, 22, .22f),
        OMEN(c -> ParticleTypes.TRIAL_OMEN, "trial_omen", -1, -.003f, 18, .2f),
        CHERRY(c -> ParticleTypes.CHERRY_LEAVES, "cherry_1", -1, .003f, 50, .13f),
        /** The ones below take the colour they are asked for. */
        DUST(c -> new DustParticleOptions(c & 0xFFFFFF, 1f), "generic_5", 0, 0, 16, .12f),
        SWIRL(c -> SpellParticleOption.create(ParticleTypes.EFFECT, c & 0xFFFFFF, 1f), "effect_3", 0, -.004f, 16, .14f),
        INSTANT(c -> SpellParticleOption.create(ParticleTypes.INSTANT_EFFECT, c & 0xFFFFFF, 1f), "spell_4", 0, -.004f, 14, .15f),
        LEAF(c -> ColorParticleOption.create(ParticleTypes.TINTED_LEAVES, 0xFF000000 | c), "leaf_1", 0, .003f, 50, .13f);

        final IntFunction<ParticleOptions> made;
        /** For the preview: the picture, its colour (0 for the colour asked for, -1 for as it is), fall per tick, ticks, size in blocks. */
        final String sprite;
        final int tint;
        final float fall, size;
        final int life;

        Bit(IntFunction<ParticleOptions> made, String sprite, int tint, float fall, int life, float size) {
            this.made = made;
            this.sprite = sprite;
            this.tint = tint;
            this.fall = fall;
            this.life = life;
            this.size = size;
        }

        /** Flies in to where it is put from as far off as its speed says, the way the game does these two. */
        boolean homing() {
            return this == ENCHANT || this == PORTAL;
        }
    }

    /** Where an effect goes: the world, or the preview. */
    interface Out {
        /** How full the effects are, from the setting and the rune's level. */
        float amount();

        RandomSource random();

        void bit(Bit b, int colour, double x, double y, double z, double vx, double vy, double vz);

        /** One dot of a shape. It keeps the speed it is given and does not fall. */
        void dot(int colour, float size, int life, double x, double y, double z, double vx, double vy, double vz);

        /** The same dot, but one that is thrown and falls. */
        void drop(int colour, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz);

        /** A whole item or block picture, "item/gold_ingot". */
        void picture(String texture, float size, int life, float fall, double x, double y, double z, double vx, double vy, double vz);

        void sound(String id, float volume, float pitch);

        void lightning(double x, double y, double z);
    }

    /**
     * Someone wearing a rune, this tick. {@code yaw} is their body's and {@code head} their head's,
     * {@code path} how far they have walked, and {@code home} whether they are on the island
     * their rune does something special on.
     */
    record Body(double x, double y, double z, double vx, double vy, double vz, float yaw, float head,
                double height, long t, double path, boolean home) {
        double walked() {
            return Math.sqrt(vx * vx + vz * vz);
        }
    }

    private static final int[] RAINBOW = {0xFF4B4B, 0xFF9A2E, 0xFFE93B, 0x55E04B, 0x3BA8FF, 0x7A55FF, 0xE255FF};

    private RuneFx() {
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** About this many, by the amount: 0.4 is one four times in ten. */
    private static int n(Out o, double want) {
        double v = want * o.amount();
        int whole = (int) v;
        return o.random().nextDouble() < v - whole ? whole + 1 : whole;
    }

    private static double spread(Out o, double by) {
        return (o.random().nextDouble() * 2 - 1) * by;
    }

    private static int rainbow(double at) {
        return Mth.hsvToRgb((float) (at - Math.floor(at)), .75f, 1f) & 0xFFFFFF;
    }

    /** A dot placed from the wearer: across to their right, up from their feet, and forward. */
    private static void on(Out o, Body b, float yaw, double right, double up, double ahead, int colour, float size) {
        double a = Math.toRadians(yaw), sin = Math.sin(a), cos = Math.cos(a);
        // Two ticks between drawings and three to live, so a shape never blinks and leaves no tail.
        o.dot(colour, size, 3, b.x - cos * right - sin * ahead, b.y + up, b.z - sin * right + cos * ahead, b.vx, b.vy, b.vz);
    }

    private static void line(Out o, Body b, double x0, double y0, double x1, double y1, double ahead0, double ahead1, int colour, float size) {
        int steps = Math.max(1, (int) Math.ceil(Math.hypot(x1 - x0, y1 - y0) / (size * .7)));
        for (int i = 0; i <= steps; i++) {
            double k = i / (double) steps;
            on(o, b, b.head, x0 + (x1 - x0) * k, y0 + (y1 - y0) * k, ahead0 + (ahead1 - ahead0) * k, colour, size);
        }
    }

    /** The SkyBlock season it is now: 0 spring, 1 summer, 2 autumn, 3 winter. */
    static int season(long now) {
        long into = Math.floorMod(now / 1000 - 1560275700L, 446400L);
        return (int) (into / 37200 / 3);
    }

    // ── worn ─────────────────────────────────────────────────────────────────

    static void worn(Runes.Rune r, Body b, Out o) {
        switch (r.fit()) {
            case BOOTS -> boots(r, b, o);
            case CHEST -> chest(r, b, o);
            case HELMET -> helmet(r, b, o);
            default -> { }
        }
    }

    private static void boots(Runes.Rune r, Body b, Out o) {
        long t = b.t;
        if (r.id().equals("DARKNESS_WITHIN")) {
            for (int i = n(o, 1.6); i > 0; i--)
                o.bit(Bit.SMOKE, 0, b.x + spread(o, .35), b.y + .1 + o.random().nextDouble() * .25, b.z + spread(o, .35), 0, .005, 0);
            return;
        }
        if (r.id().equals("COUTURE")) {
            // A spiral once in a while, climbing you as it turns.
            long at = t % 70;
            if (at < 18) for (int i = 0; i < 2; i++) {
                double k = (at + i * .5) / 18, a = k * Math.PI * 4;
                o.bit(Bit.FLAME, 0, b.x + Math.cos(a) * .6, b.y + k * 1.6, b.z + Math.sin(a) * .6, b.vx, .005, b.vz);
                if (n(o, .8) > 0) o.bit(Bit.CRIT, 0, b.x - Math.cos(a) * .6, b.y + k * 1.6, b.z - Math.sin(a) * .6, b.vx, .02, b.vz);
            }
            return;
        }
        double d = b.walked();
        if (d < .02 || d > 8) return;
        // Across the way you are going, for the trails that have two sides or a wave.
        double sx = -b.vz / d, sz = b.vx / d;
        int steps = Math.max(1, Math.min(10, (int) Math.ceil(d / .22)));
        for (int s = 0; s < steps; s++) {
            double k = s / (double) steps, x = b.x - b.vx * k, y = b.y + .08 - b.vy * k, z = b.z - b.vz * k;
            double path = b.path - d * k;
            double rx = x + spread(o, .22), rz = z + spread(o, .22);
            switch (r.id()) {
                case "HOT" -> { if (n(o, .55) > 0) o.bit(Bit.LAVA_DRIP, 0, rx, y + .15, rz, 0, 0, 0); }
                case "ZAP" -> { for (int i = n(o, 1.3); i > 0; i--) o.bit(Bit.DUST, 0xFFE83B, x + spread(o, .25), y + o.random().nextDouble() * .2, z + spread(o, .25), 0, 0, 0); }
                case "REDSTONE" -> { for (int i = n(o, 1.3); i > 0; i--) o.bit(Bit.DUST, 0xFF1A0A, x + spread(o, .25), y + o.random().nextDouble() * .2, z + spread(o, .25), 0, 0, 0); }
                case "SPARKLING" -> { if (n(o, .8) > 0) o.bit(Bit.SPARK, 0, rx, y, rz, spread(o, .015), .02, spread(o, .015)); }
                case "CLOUDS" -> { if (n(o, .9) > 0) o.bit(Bit.CLOUD, 0, rx, y, rz, 0, .005, 0); }
                case "RAINBOW" -> { for (int i = n(o, 1.2); i > 0; i--) o.bit(Bit.SWIRL, rainbow(path * .35), x + spread(o, .22), y, z + spread(o, .22), 0, .01, 0); }
                case "SNAKE", "ENDERSNAKE" -> {
                    // Straight strokes from side to side, not a wave: a zigzag.
                    double w = Math.abs((path * .9) % 2 - 1) * 2 - 1;
                    boolean green = r.id().equals("SNAKE");
                    for (int i = Math.max(1, n(o, 1)); i > 0; i--)
                        o.bit(green ? Bit.HAPPY : Bit.WITCH, 0, x + sx * w * .55, y + .05, z + sz * w * .55, 0, 0, 0);
                }
                case "TIDAL" -> {
                    double w = Math.sin(path * 2.4) * .5;
                    for (int i = Math.max(1, n(o, 2)); i > 0; i--)
                        o.bit(Bit.DUST, i % 2 == 0 ? 0x3F8CFF : 0x9FD8FF, x + sx * w, y + spread(o, .03), z + sz * w, 0, 0, 0);
                    if (n(o, .7) > 0) o.bit(Bit.SPLASH, 0, x + sx * w, y + .1, z + sz * w, 0, .08, 0);
                }
                case "FLOWER_CARPET" -> {
                    for (int e = -1; e <= 1; e += 2) o.bit(Bit.HAPPY, 0, x + sx * .55 * e, y, z + sz * .55 * e, 0, 0, 0);
                    if (n(o, 1) > 0) {
                        double w = spread(o, .42);
                        o.dot(new int[]{0xFF6FA8, 0xFFD84B, 0xB57BFF, 0xFFFFFF, 0xFF6B4B}[o.random().nextInt(5)], .1f, 26, x + sx * w, y, z + sz * w, 0, 0, 0);
                    }
                }
                case "GOLDEN_CARPET" -> {
                    for (int e = -1; e <= 1; e += 2) o.bit(Bit.SMALL_FLAME, 0, x + sx * .55 * e, y, z + sz * .55 * e, 0, .003, 0);
                    for (int i = n(o, 1.6); i > 0; i--) {
                        double w = spread(o, .42);
                        o.dot(i % 2 == 0 ? 0xFFC928 : 0xFFE98A, .09f, 24, x + sx * w, y, z + sz * w, 0, 0, 0);
                    }
                }
                case "RAINBOW_CARPET" -> {
                    for (int e = -1; e <= 1; e += 2) o.dot(0xFFFFFF, .1f, 26, x + sx * .55 * e, y, z + sz * .55 * e, 0, 0, 0);
                    for (int i = 0; i < 7; i++) {
                        double w = -.42 + i * .14;
                        o.dot(RAINBOW[i], .1f, 24, x + sx * w, y, z + sz * w, 0, 0, 0);
                    }
                }
                case "ICE_SKATES" -> {
                    for (int e = -1; e <= 1; e += 2) o.dot(0xBFE6FF, .07f, 26, x + sx * .14 * e, y - .04, z + sz * .14 * e, 0, 0, 0);
                    if (n(o, .6) > 0) o.bit(Bit.SPARK, 0, rx, y, rz, spread(o, .02), .02, spread(o, .02));
                    if (n(o, .5) > 0) o.picture("block/packed_ice", .09f, 16, .04f, rx, y + .05, rz, spread(o, .05), .12, spread(o, .05));
                }
                case "FLOWING_FALL" -> {
                    // A whole flower every so often: five petals round a yellow middle.
                    if (Math.floor(path / .75) != Math.floor((path - d / steps) / .75)) {
                        double side = (Math.floor(path / .75) % 2 == 0 ? 1 : -1) * .3, cx = x + sx * side, cz = z + sz * side;
                        int petal = new int[]{0xFF8A3B, 0xE2473B, 0xFFC04B, 0xC96BFF}[o.random().nextInt(4)];
                        double turn = o.random().nextDouble() * 6;
                        for (int p = 0; p < 5; p++) for (double q = .09; q < .2; q += .08)
                            o.dot(petal, .1f, 44, cx + Math.cos(turn + p * 1.2566) * q, y, cz + Math.sin(turn + p * 1.2566) * q, 0, 0, 0);
                        o.dot(0xFFE65A, .09f, 44, cx, y + .02, cz, 0, 0, 0);
                    }
                }
                default -> { }
            }
        }
    }

    private static void chest(Runes.Rune r, Body b, Out o) {
        long t = b.t;
        boolean shape = t % 2 == 0;
        double h = b.height;
        switch (r.id()) {
            case "ENCHANT" -> {
                for (int i = n(o, 1.8); i > 0; i--) {
                    double a = o.random().nextDouble() * Math.PI * 2;
                    o.bit(Bit.ENCHANT, 0, b.x, b.y + h * .65, b.z, Math.cos(a) * 1.7, spread(o, .7), Math.sin(a) * 1.7);
                }
            }
            case "GRAND_SEARING" -> spiral(b, o, Bit.FLAME, Bit.SMOKE);
            case "GRAND_FREEZING" -> spiral(b, o, Bit.FLAKE, Bit.CLOUD);
            case "GRAND_GARDENING" -> {
                if (!shape) break;
                int waves = b.home ? 3 : 2;
                for (int w = 0; w < waves; w++) for (int i = 0; i < 14; i++) {
                    double a = t * .11 + w * Math.PI * 2 / waves + i * .13;
                    o.dot(i < 5 ? 0x2E8B34 : i < 10 ? 0x55CC44 : 0xA6F06A, .06f + i * .004f, 3, b.x + Math.cos(a) * .85,
                            b.y + h * .45 + Math.sin(a * 3 + w * 2) * .35, b.z + Math.sin(a) * .85, b.vx, b.vy, b.vz);
                }
                if (b.home && n(o, .3) > 0) o.bit(Bit.HAPPY, 0, b.x + spread(o, .9), b.y + o.random().nextDouble() * h, b.z + spread(o, .9), 0, 0, 0);
            }
            case "GRAND_LEAFING" -> {
                if (shape) for (int i = 0; i < 6; i++) {
                    double a = t * .09 + i * Math.PI / 3;
                    o.picture(i % 2 == 0 ? "block/peony_top" : "block/rose_bush_top", .17f, 3, 0,
                            b.x + Math.cos(a) * .8, b.y + .22, b.z + Math.sin(a) * .8, b.vx, b.vy, b.vz);
                }
                if (n(o, .5) > 0) {
                    double a = o.random().nextDouble() * 6.283;
                    o.bit(Bit.CRIT, 0, b.x + Math.cos(a) * .8, b.y + .15, b.z + Math.sin(a) * .8, 0, .05, 0);
                }
                if (b.home && n(o, .5) > 0) o.bit(Bit.CHERRY, 0, b.x + spread(o, 1.4), b.y + h + .9, b.z + spread(o, 1.4), 0, 0, 0);
            }
            case "BLOOMING" -> {
                if (!shape) break;
                String[] kinds = {"poppy", "dandelion", "blue_orchid", "allium", "pink_tulip", "oxeye_daisy", "orange_tulip", "cornflower"};
                for (int i = 0; i < kinds.length; i++) {
                    double a = -t * .06 + i * Math.PI * 2 / kinds.length;
                    o.picture("block/" + kinds[i], .19f, 3, 0, b.x + Math.cos(a) * .95, b.y + h * .5 + Math.sin(t * .09 + i * 1.6) * .22,
                            b.z + Math.sin(a) * .95, b.vx, b.vy, b.vz);
                }
            }
            case "HARMONY" -> {
                // A stave winding round you with the notes riding it.
                if (shape) for (int i = 0; i < 40; i++) {
                    double a = t * .05 + i * Math.PI / 20;
                    o.dot(rainbow(i / 40.0), .045f, 3, b.x + Math.cos(a) * .9, b.y + h * .5 + Math.sin(a * 2) * .22, b.z + Math.sin(a) * .9, b.vx, b.vy, b.vz);
                }
                if (t % Math.max(2, Math.round(5 / Math.max(.2f, o.amount()))) == 0) {
                    double a = o.random().nextDouble() * 6.283;
                    o.bit(Bit.NOTE, 0, b.x + Math.cos(a) * .9, b.y + h * .6 + Math.sin(a * 2) * .22, b.z + Math.sin(a) * .9, o.random().nextInt(25) / 24.0, 0, 0);
                }
            }
            case "ORNAMENTAL" -> {
                int[] colours = {0xE23B3B, 0x3BC24B, 0xFFC928, 0x3B8CFF, 0xF2F2F2, 0xC45CFF};
                if (shape) for (int i = 0; i < 12; i++) {
                    double a = t * .05 + i * Math.PI / 6, y = b.y + h * (.25 + (i % 3) * .25) + Math.sin(t * .08 + i) * .05;
                    double x = b.x + Math.cos(a) * .85, z = b.z + Math.sin(a) * .85;
                    o.dot(colours[i % 6], .17f, 3, x, y, z, b.vx, b.vy, b.vz);
                    o.dot(0xE8D9A0, .05f, 3, x, y + .12, z, b.vx, b.vy, b.vz);
                }
                if (n(o, .09) > 0) o.bit(Bit.HEART, 0, b.x + spread(o, .3), b.y + h + .35, b.z + spread(o, .3), 0, 0, 0);
            }
            case "PEAFOWL" -> { if (shape) tail(b, o, true); }
            case "TURKEY" -> { if (shape) tail(b, o, false); }
            case "PRANCING_PUMPKIN" -> {
                if (shape) for (int i = 0; i < 5; i++) {
                    double a = t * .12 + i * Math.PI * 2 / 5;
                    o.picture(i % 2 == 0 ? "block/carved_pumpkin" : "block/jack_o_lantern", .15f, 3, 0, b.x + Math.cos(a) * .95,
                            b.y + h * .35 + Math.abs(Math.sin(t * .16 + i * 1.3)) * .45, b.z + Math.sin(a) * .95, b.vx, b.vy, b.vz);
                }
                if (n(o, .4) > 0) o.bit(Bit.DUST, 0xFF8A1A, b.x + spread(o, .9), b.y + h * .3, b.z + spread(o, .9), 0, 0, 0);
            }
            case "PRIMAL_FEAR" -> {
                for (int i = n(o, 1.5); i > 0; i--) {
                    double a = o.random().nextDouble() * 6.283;
                    o.bit(i % 2 == 0 ? Bit.WITCH : Bit.INSTANT, 0x4A1A6B, b.x + Math.cos(a) * .7, b.y + o.random().nextDouble() * h, b.z + Math.sin(a) * .7, 0, .01, 0);
                }
            }
            case "SNOWRIDER" -> {
                if (!shape) break;
                double turn = t * .06;
                for (int arm = 0; arm < 6; arm++) {
                    double a = turn + arm * Math.PI / 3, c = Math.cos(a), s = Math.sin(a);
                    for (int i = 0; i < 13; i++) flake(o, b, c * i * .09, s * i * .09, i > 10);
                    for (int side = -1; side <= 1; side += 2) for (int j = 1; j <= 3; j++) for (double from = .5; from < 1; from += .32) {
                        double q = a + side * Math.PI / 4;
                        if (from > .7 && j == 3) continue;
                        flake(o, b, c * from + Math.cos(q) * j * .1, s * from + Math.sin(q) * j * .1, j == 3);
                    }
                }
            }
            case "SUNNY_SPIRAL" -> {
                if (!shape) break;
                // Three arms winding outwards, a small diamond on each step.
                for (int arm = 0; arm < 3; arm++) for (int i = 0; i < 5; i++) {
                    double out = (i + (t % 20) / 20.0) / 5, a = t * .08 + arm * Math.PI * 2 / 3 + out * 2.2, rad = .5 + out * .9;
                    double x = b.x + Math.cos(a) * rad, y = b.y + h * .5 + Math.sin(t * .07 + arm + i) * .12, z = b.z + Math.sin(a) * rad;
                    int colour = out < .5 ? 0xFFD23B : 0xFF8A1F;
                    float size = .09f * (float) (1 - out * .5);
                    double q = size * .95;
                    o.dot(colour, size, 3, x, y + q, z, b.vx, b.vy, b.vz);
                    o.dot(colour, size, 3, x, y - q, z, b.vx, b.vy, b.vz);
                    o.dot(colour, size, 3, x - Math.sin(a) * q, y, z + Math.cos(a) * q, b.vx, b.vy, b.vz);
                    o.dot(colour, size, 3, x + Math.sin(a) * q, y, z - Math.cos(a) * q, b.vx, b.vy, b.vz);
                }
            }
            case "SUPER_PUMPKIN" -> {
                if (!shape) break;
                double mid = h * .5, rx = .82, ry = .68;
                for (int rib = 0; rib < 12; rib++) for (int i = 1; i < 12; i++) {
                    double a = rib * Math.PI / 6 + Math.PI / 12, u = i * Math.PI / 12;
                    double rad = Math.sin(u) * rx * (rib % 2 == 0 ? 1 : .93);
                    on(o, b, b.yaw, Math.sin(a) * rad, mid + Math.cos(u) * ry, Math.cos(a) * rad, rib % 2 == 0 ? 0xFF8A1A : 0xD96A0C, .11f);
                }
                // The stalk, then the face: two eyes and a grin.
                for (int i = 0; i < 3; i++) on(o, b, b.yaw, i * .03, mid + ry + i * .07, 0, 0x4E8A2B, .1f);
                for (int side = -1; side <= 1; side += 2) for (int i = 0; i < 6; i++) {
                    int row = i < 3 ? 0 : i < 5 ? 1 : 2;
                    double x = side * .3 + (i < 3 ? i - 1 : i < 5 ? i - 3.5 : 0) * .08;
                    face(o, b, x, mid + .16 + row * .08, rx, ry, mid);
                }
                for (int i = -5; i <= 5; i++) {
                    face(o, b, i * .08, mid - .22 + i * i * .006, rx, ry, mid);
                    if (i % 2 != 0) face(o, b, i * .08, mid - .29 + i * i * .006, rx, ry, mid);
                }
            }
            default -> { }
        }
    }

    private static void flake(Out o, Body b, double x, double z, boolean tip) {
        o.dot(tip ? 0x8FD0FF : 0xF4FBFF, .05f, 3, b.x + x, b.y + .06, b.z + z, b.vx, b.vy, b.vz);
    }

    private static void face(Out o, Body b, double x, double y, double rx, double ry, double mid) {
        double up = (y - mid) / ry, rad = Math.sqrt(Math.max(0, 1 - up * up)) * rx;
        on(o, b, b.yaw, x, y, Math.sqrt(Math.max(0, rad * rad - x * x)) + .05, 0xFFE45A, .09f);
    }

    private static void spiral(Body b, Out o, Bit main, Bit extra) {
        int arms = b.home ? 3 : 2;
        double top = b.height * (b.home ? .85 : .5);
        for (int arm = 0; arm < arms; arm++) {
            double k = (b.t % 24) / 24.0, a = b.t * .35 + arm * Math.PI * 2 / arms;
            if (arm < 2 || n(o, 1) > 0) o.bit(main, 0, b.x + Math.cos(a) * .65, b.y + .1 + k * top, b.z + Math.sin(a) * .65, b.vx, 0, b.vz);
        }
        if (n(o, b.home ? 1 : .3) > 0) o.bit(extra, 0, b.x + spread(o, .5), b.y + .1 + o.random().nextDouble() * top, b.z + spread(o, .5), 0, .01, 0);
    }

    /** A fan of feathers from the small of the back, swaying a little. */
    private static void tail(Body b, Out o, boolean peacock) {
        int feathers = peacock ? 13 : 11, dots = peacock ? 9 : 7;
        double length = peacock ? 1.35 : .95, sway = Math.sin(b.t * .05) * .05;
        for (int f = 0; f < feathers; f++) {
            double a = (f / (double) (feathers - 1) - .5) * Math.PI * (peacock ? 1.0 : .92) + sway;
            for (int i = 1; i <= dots; i++) {
                double k = i / (double) dots, out = k * length;
                int colour;
                float size = .07f + (float) k * .05f;
                if (peacock) {
                    colour = i == dots ? 0x2FE0C8 : i == dots - 1 ? 0x1B2FA8 : i == dots - 2 ? 0x35D07F : f % 2 == 0 ? 0x2368E0 : 0x1A8FD8;
                    if (i >= dots - 2) size = .12f;
                } else {
                    colour = i == dots ? 0xFFE0A0 : i == dots - 1 ? 0xF08A24 : i == dots - 2 ? 0xC4551A : f % 2 == 0 ? 0x7A4522 : 0x5E3319;
                    size += .02f;
                }
                on(o, b, b.yaw, Math.sin(a) * out, b.height * .42 + Math.cos(a) * out, -.3 - k * .3, colour, size);
            }
        }
    }

    private static void helmet(Runes.Rune r, Body b, Out o) {
        long t = b.t;
        double top = b.height + .06;
        boolean shape = t % 2 == 0;
        switch (r.id()) {
            case "ANTLERS" -> {
                if (!shape) break;
                for (int s = -1; s <= 1; s += 2) {
                    line(o, b, s * .16, top - .02, s * .42, top + .24, 0, -.02, 0x6B4423, .075f);
                    line(o, b, s * .42, top + .24, s * .5, top + .62, -.02, -.04, 0x7D5230, .07f);
                    line(o, b, s * .3, top + .13, s * .28, top + .36, 0, .06, 0x8A5E3A, .06f);
                    line(o, b, s * .45, top + .34, s * .66, top + .46, -.02, .04, 0x8A5E3A, .06f);
                    line(o, b, s * .48, top + .5, s * .34, top + .66, -.04, 0, 0x9C7048, .055f);
                }
            }
            case "CROWNED" -> {
                if (!shape) break;
                int around = 40;
                for (int i = 0; i < around; i++) {
                    double a = i * Math.PI * 2 / around, x = Math.sin(a) * .33, z = Math.cos(a) * .33;
                    int point = i % 4;
                    double tall = point == 0 ? .22 : point == 2 ? .05 : .11;
                    for (double y = 0; y <= tall; y += .055) on(o, b, b.head, x, top + y, z, y == 0 ? 0xE0A010 : 0xFFD23B, .04f);
                    if (point == 0) on(o, b, b.head, x * 1.03, top + .27, z * 1.03, i % 8 == 0 ? 0xE22B2B : 0x2F6BFF, .055f);
                    if (point == 2) on(o, b, b.head, x * 1.12, top + .03, z * 1.12, i % 8 == 2 ? 0x2F6BFF : 0xE22B2B, .045f);
                }
            }
            case "SMITTEN" -> {
                if (!shape) break;
                // Two quick beats, then a rest.
                double beat = (t % 24) / 24.0, big = 1 + .14 * (Math.exp(-Math.pow((beat - .12) * 14, 2)) + .7 * Math.exp(-Math.pow((beat - .34) * 14, 2)));
                for (int i = 0; i < 40; i++) {
                    double a = i * Math.PI / 20, s = Math.sin(a);
                    double x = 16 * s * s * s, y = 13 * Math.cos(a) - 5 * Math.cos(2 * a) - 2 * Math.cos(3 * a) - Math.cos(4 * a);
                    on(o, b, b.head, x * .021 * big, top + .55 + y * .021 * big, 0, 0xFF2B3E, .06f);
                }
            }
            case "SPELLBOUND" -> {
                if (shape) for (int i = 0; i < 28; i++) {
                    double a = t * .07 + i * Math.PI / 14, wave = .5 + .5 * Math.sin(a * 3 - t * .1);
                    int colour = wave > .66 ? 0xE9C8FF : wave > .33 ? 0xB46BFF : 0x7A3BE0;
                    o.dot(colour, .065f + (float) wave * .025f, 3, b.x + Math.cos(a) * .42, b.y + top + .22 + Math.sin(a * 2) * .015, b.z + Math.sin(a) * .42, b.vx, b.vy, b.vz);
                }
                if (n(o, .8) > 0) {
                    double a = o.random().nextDouble() * 6.283;
                    o.bit(Bit.ENCHANT, 0, b.x + Math.cos(a) * .42, b.y + top + .25, b.z + Math.sin(a) * .42, Math.cos(a) * .6, .5, Math.sin(a) * .6);
                }
            }
            case "BLAZING_SUN" -> {
                double mid = top + .62;
                if (shape) {
                    for (int ring = 0; ring < 4; ring++) for (int i = 0; i < Math.max(1, ring * 6); i++) {
                        double a = i * Math.PI * 2 / Math.max(1, ring * 6);
                        on(o, b, b.head, Math.cos(a) * ring * .075, mid + Math.sin(a) * ring * .075, 0, ring < 2 ? 0xFFF3A0 : ring == 2 ? 0xFFD23B : 0xFFA51F, .09f);
                    }
                    for (int ray = 0; ray < 8; ray++) {
                        double a = t * .04 + ray * Math.PI / 4, reach = (ray % 2 == 0 ? .5 : .42) + Math.sin(t * .15 + ray) * .03;
                        for (double q = .31; q < reach; q += .055)
                            on(o, b, b.head, Math.cos(a) * q, mid + Math.sin(a) * q, 0, q < .4 ? 0xFFA51F : 0xFF6A14, .08f - (float) (q - .3) * .12f);
                    }
                }
                if (n(o, .35) > 0) o.bit(Bit.SMALL_FLAME, 0, b.x + spread(o, .3), b.y + mid + spread(o, .3), b.z + spread(o, .3), b.vx, .01, b.vz);
            }
            case "RAINY_DAY" -> {
                double at = top + .72;
                if (shape) for (int i = 0; i < 22; i++) {
                    double a = i * 2.39996, q = Math.sqrt(i / 22.0);
                    int gray = i % 3 == 0 ? 0x8C939C : i % 3 == 1 ? 0xA9B0B8 : 0x777E88;
                    on(o, b, b.head, Math.cos(a) * q * .52, at + (1 - q) * .14 + (i % 2) * .05, Math.sin(a) * q * .34, gray, .26f);
                }
                for (int i = n(o, 1.6); i > 0; i--)
                    o.bit(Bit.WATER_FALL, 0, b.x + spread(o, .45), b.y + at - .12, b.z + spread(o, .32), 0, 0, 0);
                if (t % 90 < 4 && shape) {
                    double x = 0, y = at - .1;
                    for (int i = 0; i < 4; i++) {
                        double nx = (i % 2 == 0 ? .11 : -.07), ny = y - .11;
                        line(o, b, x, y, nx, ny, .3, .3, 0xFFF27A, .055f);
                        x = nx;
                        y = ny;
                    }
                }
            }
            default -> { }
        }
    }

    // ── kills ────────────────────────────────────────────────────────────────

    /**
     * One tick of what plays where a mob died. Coordinates are its feet; {@code tx, ty, tz} is
     * whoever killed it, now. False once it is over.
     */
    static boolean kill(Runes.Rune r, int age, double x, double y, double z, double width, double height,
                        double tx, double ty, double tz, Out o) {
        double w = Math.max(.3, Math.min(1.5, width * .5)), h = Math.max(.6, Math.min(4, height)), mid = y + h * .55;
        switch (r.id()) {
            case "BLOOD_2" -> {
                for (int i = n(o, 40); i > 0; i--)
                    o.drop(new int[]{0xA80C0C, 0x7C0808, 0xC91616}[i % 3], .03f + o.random().nextFloat() * .05f, 14 + o.random().nextInt(14), .045f,
                            x + spread(o, w * .5), mid + spread(o, h * .25), z + spread(o, w * .5), spread(o, .16), .05 + o.random().nextDouble() * .2, spread(o, .16));
                return false;
            }
            case "SNOW" -> {
                for (int i = n(o, 34); i > 0; i--)
                    o.bit(i % 4 == 0 ? Bit.FLAKE : Bit.SNOW, 0, x + spread(o, w * .7), mid + spread(o, h * .3), z + spread(o, w * .7), spread(o, .15), .1 + spread(o, .1), spread(o, .15));
                return false;
            }
            case "JERRY" -> {
                for (int i = n(o, 14); i > 0; i--)
                    o.picture("item/villager_spawn_egg", .13f, 22 + o.random().nextInt(10), .045f, x, mid, z, spread(o, .17), .12 + o.random().nextDouble() * .2, spread(o, .17));
                return false;
            }
            case "HEARTS" -> {
                for (int i = n(o, 12); i > 0; i--)
                    o.bit(Bit.HEART, 0, x + spread(o, w + .3), y + o.random().nextDouble() * (h + .3), z + spread(o, w + .3), 0, 0, 0);
                return false;
            }
            case "ZOMBIE_SLAYER" -> {
                for (int i = n(o, 16); i > 0; i--)
                    o.bit(Bit.VOID, 0, x + spread(o, w + .4), y + o.random().nextDouble() * h, z + spread(o, w + .4), spread(o, .05), .02, spread(o, .05));
                for (int i = n(o, 5); i > 0; i--)
                    o.dot(i % 2 == 0 ? 0x1B1024 : 0x3A2A48, .09f, 18, x + spread(o, w), y + o.random().nextDouble() * h, z + spread(o, w), spread(o, .03), .02, spread(o, .03));
                return age < 7;
            }
            case "SPIRIT" -> {
                double up = age * .17, a = age * .7;
                for (int i = n(o, 3); i > 0; i--)
                    o.bit(Bit.ENCHANT, 0, x + spread(o, .25), y + .3 + up, z + spread(o, .25), spread(o, .3), -.5, spread(o, .3));
                for (int i = 0; i < 2; i++)
                    o.bit(Bit.SWIRL, 0x4BE6F2, x + Math.cos(a + i * Math.PI) * .25, y + .5 + up, z + Math.sin(a + i * Math.PI) * .25, 0, .03, 0);
                return age < 16;
            }
            case "MUSIC" -> {
                if (age % 3 != 0) return true;
                int step = new int[]{0, 4, 7, 12}[age / 3 % 4];
                for (int i = Math.max(1, n(o, 2)); i > 0; i--)
                    o.bit(Bit.NOTE, 0, x + spread(o, w + .2), y + h * .7 + spread(o, .4), z + spread(o, w + .2), step / 24.0 + i * .2, 0, 0);
                o.sound("block.note_block.pling", .7f, (float) Math.pow(2, (step - 6) / 12.0));
                return age < 9;
            }
            case "SOULTWIST" -> {
                double k = age / 14.0, a = age * .9;
                double px = x + (tx - x) * k, py = mid + (ty + 1 - mid) * k + Math.sin(k * Math.PI) * .5, pz = z + (tz - z) * k;
                for (int i = 0; i < 2; i++) {
                    double q = a + i * Math.PI, c = Math.cos(q) * .3;
                    o.bit(Bit.WITCH, 0, px + c, py + Math.sin(q) * .3, pz + c, 0, 0, 0);
                }
                for (int i = n(o, 2); i > 0; i--) o.bit(Bit.SMOKE, 0, px + spread(o, .12), py + spread(o, .12), pz + spread(o, .12), 0, 0, 0);
                return age < 14;
            }
            case "LIGHTNING" -> {
                // "Chance to strike": the higher the level, the likelier, and always at III.
                if (o.random().nextFloat() < o.amount() + .01f) o.lightning(x, y, z);
                return false;
            }
            case "BARK_TUNES", "MEOW_MUSIC" -> {
                boolean cat = r.id().equals("MEOW_MUSIC");
                if (age == 0) o.sound(cat ? "entity.cat.ambient" : "entity.wolf.growl", 1f, 1f);
                if (age == 5 && !cat) o.sound("entity.wolf.ambient", 1f, 1.1f);
                if (age % 3 == 0) o.bit(Bit.NOTE, 0, x + spread(o, w), y + h + .2, z + spread(o, w), o.random().nextInt(25) / 24.0, 0, 0);
                return age < 6;
            }
            case "EXPLOSIFALL" -> {
                int[][] seasons = {{0xFF9FCB, 0xFFC8E0, 0x9BE07A}, {0x4BC24B, 0xFFE04B, 0x8FE65A}, {0xF08A24, 0xD9421E, 0xFFC04B}, {0xE8F6FF, 0xA8DCFF, 0xFFFFFF}};
                int[] c = seasons[season(System.currentTimeMillis())];
                for (int i = n(o, 46); i > 0; i--) {
                    double a = o.random().nextDouble() * 6.283, out = o.random().nextDouble() * (w + .8);
                    if (i % 2 == 0) o.bit(Bit.LEAF, c[i % 3], x + Math.cos(a) * out, y + h * .4 + o.random().nextDouble() * h * .8, z + Math.sin(a) * out, 0, 0, 0);
                    else o.dot(c[(i / 2) % 3], .1f, 16 + o.random().nextInt(12), x, mid, z, Math.cos(a) * .09, spread(o, .09) + .03, Math.sin(a) * .09);
                }
                return false;
            }
            case "HEARTSPLOSION" -> {
                // A heart that swells out of the mob, facing you, then a shower of small ones.
                double dx = tx - x, dz = tz - z, d = Math.max(.01, Math.hypot(dx, dz)), sx = -dz / d, sz = dx / d;
                if (age == 0) {
                    for (int i = 0; i < 46; i++) {
                        double a = i * Math.PI / 23, s = Math.sin(a);
                        double hx = 16 * s * s * s / 17, hy = (13 * Math.cos(a) - 5 * Math.cos(2 * a) - 2 * Math.cos(3 * a) - Math.cos(4 * a)) / 17;
                        for (int ring = 0; ring < 2; ring++) {
                            double v = ring == 0 ? .085 : .055;
                            o.dot(ring == 0 ? 0xFF2B4B : 0xFF8FB4, .12f, 14, x + sx * hx * .15, mid + .2 + hy * .15, z + sz * hx * .15, sx * hx * v, hy * v, sz * hx * v);
                        }
                    }
                    o.sound("entity.player.levelup", .4f, 1.7f);
                }
                if (age > 5) for (int i = n(o, 2.5); i > 0; i--)
                    o.bit(Bit.HEART, 0, x + spread(o, w + .7), mid + spread(o, .8), z + spread(o, w + .7), 0, 0, 0);
                return age < 10;
            }
            default -> {
                return false;
            }
        }
    }

    // ── arrows ───────────────────────────────────────────────────────────────

    /** One tick of an arrow's trail, from where it was to where it is. */
    static void arrow(Runes.Rune r, int age, double x0, double y0, double z0, double x1, double y1, double z1, Out o) {
        double dx = x1 - x0, dy = y1 - y0, dz = z1 - z0, d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < .01) return;
        int steps = Math.max(1, Math.min(14, (int) Math.ceil(d / .3)));
        // Two directions across the arrow's flight, for what winds around it.
        double flat = Math.max(1e-4, Math.sqrt(dx * dx + dz * dz)), sx = -dz / flat, sz = dx / flat;
        double ux = -dx / flat * (dy / d), uy = flat / d, uz = -dz / flat * (dy / d);
        for (int s = 0; s < steps; s++) {
            double k = s / (double) steps, x = x0 + dx * k, y = y0 + dy * k, z = z0 + dz * k, a = (age * steps + s) * .75;
            double wx = Math.cos(a) * .24, wy = Math.sin(a) * .24;
            switch (r.id()) {
                case "GEM" -> { if (n(o, .8) > 0) o.bit(Bit.HAPPY, 0, x, y, z, 0, 0, 0); }
                case "LAVA" -> { if (n(o, .7) > 0) o.bit(Bit.LAVA_DRIP, 0, x, y, z, 0, 0, 0); }
                case "SLIMY" -> { if (n(o, .9) > 0) o.bit(Bit.SLIME, 0, x, y, z, 0, 0, 0); }
                case "SMOKEY" -> { if (n(o, 1) > 0) o.bit(s % 3 == 0 ? Bit.LARGE_SMOKE : Bit.SMOKE, 0, x, y, z, 0, 0, 0); }
                case "MAGIC" -> { for (int i = n(o, 1.2); i > 0; i--) o.bit(Bit.WITCH, 0, x + spread(o, .06), y + spread(o, .06), z + spread(o, .06), 0, 0, 0); }
                case "ICE" -> {
                    if (n(o, .9) > 0) o.bit(Bit.CLOUD, 0, x, y, z, spread(o, .05), spread(o, .05), spread(o, .05));
                    if (n(o, .4) > 0) o.bit(Bit.FLAKE, 0, x, y, z, spread(o, .03), 0, spread(o, .03));
                }
                case "WHITE_SPIRAL", "FIRE_SPIRAL" -> {
                    Bit bit = r.id().equals("WHITE_SPIRAL") ? Bit.SPARK : Bit.SMALL_FLAME;
                    o.bit(bit, 0, x + sx * wx + ux * wy, y + uy * wy, z + sz * wx + uz * wy, 0, 0, 0);
                    if (n(o, .6) > 0) o.bit(bit, 0, x - sx * wx - ux * wy, y - uy * wy, z - sz * wx - uz * wy, 0, 0, 0);
                }
                case "BITE" -> {
                    if (n(o, .9) > 0) o.bit(Bit.HAPPY, 0, x + sx * .22, y, z + sz * .22, 0, 0, 0);
                    if (n(o, .9) > 0) o.bit(Bit.LAVA_DRIP, 0, x - sx * .22, y, z - sz * .22, 0, 0, 0);
                }
                case "DRAGON" -> { if (n(o, 1.1) > 0) o.bit(s % 2 == 0 ? Bit.SMOKE : Bit.WITCH, 0, x, y, z, 0, 0, 0); }
                case "GOLDEN" -> {
                    if (n(o, 1) > 0) o.bit(Bit.DUST, s % 2 == 0 ? 0xFFD23B : 0xFFEB8A, x, y, z, 0, 0, 0);
                    if (n(o, .22) > 0) {
                        String[] gold = {"item/gold_ingot", "item/golden_carrot", "item/golden_apple", "item/gold_nugget", "block/gold_block"};
                        o.picture(gold[o.random().nextInt(gold.length)], .13f, 26, .035f, x, y, z, spread(o, .04), .03, spread(o, .04));
                    }
                }
                case "LAVATEARS" -> {
                    if (n(o, .8) > 0) o.bit(Bit.SMALL_FLAME, 0, x, y, z, 0, 0, 0);
                    if (n(o, .7) > 0) o.bit(Bit.LAVA_FALL, 0, x + spread(o, .1), y, z + spread(o, .1), 0, 0, 0);
                }
                case "WAKE" -> {
                    for (int i = n(o, 1.5); i > 0; i--) o.bit(Bit.SPLASH, 0, x, y, z, spread(o, .12), .08 + spread(o, .05), spread(o, .12));
                    if (n(o, .5) > 0) o.bit(Bit.WATER_FALL, 0, x + spread(o, .1), y, z + spread(o, .1), 0, 0, 0);
                }
                default -> { }
            }
        }
    }

    // ── axes and farming tools ───────────────────────────────────────────────

    /** Where a log or a crop was broken; the middle of the block. */
    static void block(Runes.Rune r, double x, double y, double z, Out o) {
        switch (r.id()) {
            case "AXE_FADING_WHITE" -> fade(o, x, y, z, 0xFFFFFF, 0xDDE3E8);
            case "AXE_FADING_GREEN" -> fade(o, x, y, z, 0x5BE04B, 0x2E9E3A);
            case "AXE_FADING_BLUE" -> fade(o, x, y, z, 0x4BA3FF, 0x2B5BE0);
            case "AXE_RAINBOW" -> {
                double from = o.random().nextDouble();
                for (int i = n(o, 20); i > 0; i--) puff(o, x, y, z, rainbow(from + i / 20.0));
            }
            case "AXE_SHATTER" -> {
                String[] bark = {"block/oak_log", "block/spruce_log", "block/dark_oak_log"};
                for (int i = n(o, 24); i > 0; i--)
                    o.picture(bark[i % 3], .05f + o.random().nextFloat() * .06f, 18 + o.random().nextInt(14), .045f, x + spread(o, .3), y + spread(o, .3), z + spread(o, .3),
                            spread(o, .22), .06 + o.random().nextDouble() * .2, spread(o, .22));
            }
            case "AXE_SOUL_SLICE" -> {
                for (int i = n(o, 5); i > 0; i--) o.bit(Bit.SOUL, 0, x + spread(o, .5), y + spread(o, .4), z + spread(o, .5), spread(o, .02), .04, spread(o, .02));
                for (int i = n(o, 4); i > 0; i--) o.bit(Bit.OMEN, 0, x + spread(o, .5), y + spread(o, .4), z + spread(o, .5), spread(o, .02), .02, spread(o, .02));
            }
            case "FIERY_BURST" -> {
                for (int i = n(o, 7); i > 0; i--) o.bit(i % 3 == 0 ? Bit.FLAME : Bit.SMALL_FLAME, 0, x + spread(o, .35), y + spread(o, .35), z + spread(o, .35), spread(o, .035), .03, spread(o, .035));
                if (n(o, .7) > 0) o.bit(Bit.SMOKE, 0, x, y + .3, z, 0, .02, 0);
            }
            default -> { }
        }
    }

    private static void fade(Out o, double x, double y, double z, int light, int dark) {
        for (int i = n(o, 16); i > 0; i--) puff(o, x, y, z, i % 2 == 0 ? light : dark);
    }

    private static void puff(Out o, double x, double y, double z, int colour) {
        o.dot(colour, .1f + o.random().nextFloat() * .08f, 14 + o.random().nextInt(12), x + spread(o, .5), y + spread(o, .5), z + spread(o, .5), spread(o, .015), .025, spread(o, .015));
    }
}
