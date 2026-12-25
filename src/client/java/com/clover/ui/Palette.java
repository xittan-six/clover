package com.clover.ui;

import java.util.List;
import java.util.Map;

/**
 * A named colour scheme, and the maths that turns seven colours into a full UI.
 *
 * Ported from the desk dashboard's theme picker so the mod and the website can wear
 * the same palette and actually match. A palette lists only the colours that carry
 * MEANING - accent is a forecast or a selection, pos is realised money or a healthy
 * state, neg needs looking at, obs is a measurement - plus text at three weights.
 *
 * Every surface is DERIVED, never listed. Each level is a target contrast ratio
 * against the background, blended along the palette's own muted tint, so a new
 * palette keeps its hue, gets the same depth as every other one, and needs no
 * hand-tuning. Copying literal surface colours from another product is what made
 * the dashboard look flat before it worked this way: at 1.04 contrast the fill is
 * invisible and the 1px border ends up doing all the work.
 */
public record Palette(String name,
                      int bg, int accent, int text, int muted, int dim,
                      int pos, int neg, int obs, boolean light,
                      int accent2, int crown, Motif motif, String tagline) {

    /** The emblem a palette wears: set on the top edge of its panels and in their glass, drawn by {@link Crest}. */
    public enum Motif {
        CLOVER("Clover"), ROSE("Rose"), GEM("Gem"), FLAME("Flame"), MOON("Moon"), CROWN("Crown"),
        SHELL("Shell"), LAUREL("Laurel"), SNOWFLAKE("Snowflake"), SUN("Sun"), SAKURA("Sakura"), OPAL("Opal");

        private final String label;
        Motif(String label) { this.label = label; }
        public String label() { return label; }

        public static Motif named(String label) {
            for (Motif m : values()) if (m.label.equals(label)) return m;
            return null;
        }
    }

    // ── the palettes ──────────────────────────────────────────────────────────
    // Jewel tones on a deep ground, each with a metal for its trim. Saturation is held back
    // everywhere but the accent, so the accent and the metal are what the eye goes to.

    /** Deep green ground, a bright leaf accent, and pale gold trim. */
    public static final Palette CLOVER = new Palette("Clover",
            0x1D4A30, 0x74CE62, 0xEDF7EF, 0xA9C4B2, 0x6F8C7A,
            0x7BD35A, 0xE07058, 0x75C9B3, false,
            0x3F9A45, 0xE0D79C, Motif.CLOVER, "Leaf green, pale gold");

    /** Mulberry ground, an orchid rose accent and rose-gold trim. */
    public static final Palette ROSE_QUARTZ = new Palette("Rose Quartz",
            0x331D35, 0xE293C4, 0xFBF0F7, 0xCDAFC6, 0x87697F,
            0x86D6A4, 0xF2706E, 0x9CC4F0, false,
            0x9A5CB0, 0xF0C4AE, Motif.ROSE, "Orchid, rose gold");

    /** Midnight blue ground, a cut-sapphire accent and silver trim. */
    public static final Palette SAPPHIRE = new Palette("Sapphire",
            0x0F2047, 0x6FA9F5, 0xEBF2FF, 0xA3B8DC, 0x60759B,
            0x74D6B0, 0xF0788A, 0xB9A8F5, false,
            0x3A5FCB, 0xDCE6F5, Motif.GEM, "Midnight blue, silver");

    /** Dark garnet ground, an ember red accent and antique gold trim. */
    public static final Palette EMBER = new Palette("Ember",
            0x381114, 0xE0604A, 0xFCEEE8, 0xD2A69B, 0x8D645C,
            0x8FCB7A, 0xFF8098, 0xF0B878, false,
            0xA3263A, 0xE9BC70, Motif.FLAME, "Garnet, antique gold");

    /** Indigo ground, an amethyst accent and moonlit lilac trim. */
    public static final Palette AMETHYST = new Palette("Amethyst",
            0x20123F, 0xAE8DF0, 0xF3EEFD, 0xB9ABDA, 0x75689B,
            0x7FD6B4, 0xF2738F, 0x8FC2F5, false,
            0x6B48C4, 0xE6DCF8, Motif.MOON, "Indigo night, moonlight");

    /** Onyx ground, a brushed gold accent and champagne trim. */
    public static final Palette ROYAL_GOLD = new Palette("Royal Gold",
            0x1D1B24, 0xDDB65A, 0xFBF5E7, 0xC7BB9F, 0x827962,
            0x8FCF86, 0xEE7466, 0x96BEEB, false,
            0xA0752A, 0xF6E7BD, Motif.CROWN, "Onyx, brushed gold");

    /** Deep teal ground, a sea-glass accent and pearl trim. */
    public static final Palette PEARL_TIDE = new Palette("Pearl Tide",
            0x0A2F36, 0x5FCBC3, 0xEBF9F6, 0x9DC4C2, 0x5D8686,
            0x8BD894, 0xF27C70, 0xF0C88C, false,
            0x2A7FA6, 0xF3E9D6, Motif.SHELL, "Deep teal, pearl");

    /** Dark olive ground, a sage accent and bronze trim: drier and warmer than Clover's green. */
    public static final Palette EVERGREEN = new Palette("Evergreen",
            0x20291A, 0xA6BF72, 0xF3F6E8, 0xB6BFA0, 0x767F63,
            0x93CF78, 0xE5785E, 0x92C0DC, false,
            0x5F8244, 0xD0A266, Motif.LAUREL, "Olive and sage, bronze");

    /** Slate ground, a frost accent and white-gold trim. */
    public static final Palette WINTER_SILVER = new Palette("Winter Silver",
            0x1F2530, 0xC2D5EC, 0xF6F9FD, 0xB2BDCC, 0x707B8C,
            0x8AD4A8, 0xF28080, 0xF0CC90, false,
            0x8299BD, 0xFFFFFF, Motif.SNOWFLAKE, "Slate and frost, silver");

    /** Plum ground, an apricot accent running into rose, and warm gold trim. */
    public static final Palette DUSK = new Palette("Dusk",
            0x2E1A38, 0xEDA56C, 0xFDF2EA, 0xD8B1B6, 0x92707F,
            0x94D190, 0xF27080, 0xA6C0F2, false,
            0xB84F7E, 0xF5D690, Motif.SUN, "Warm plum, gold");

    /** Cherry-wood ground, a pale blossom accent and ivory-gold trim. */
    public static final Palette SAKURA = new Palette("Sakura",
            0x321F21, 0xF4BCC8, 0xFDF4F5, 0xD4B3B8, 0x8B6D71,
            0x98D3A0, 0xEE7272, 0xA6C6EA, false,
            0xC9728C, 0xEBD7A6, Motif.SAKURA, "Cherry wood, blossom");

    /** Dark cocoa ground, an opal-mint accent running into soft rose, and cream trim. */
    public static final Palette OPAL_MINT = new Palette("Opal Mint",
            0x2C201D, 0x8EDCC3, 0xFBF6F0, 0xCDBBAE, 0x877569,
            0x9CD88C, 0xF07670, 0x9FC8F0, false,
            0xDB8FB6, 0xF5E6CB, Motif.OPAL, "Soft mint, cream");

    public static final List<Palette> ALL = List.of(
            CLOVER, ROSE_QUARTZ, SAPPHIRE, EMBER, AMETHYST, ROYAL_GOLD,
            PEARL_TIDE, EVERGREEN, WINTER_SILVER, DUSK, SAKURA, OPAL_MINT);

    /** What these were called before 0.4.0, so a saved choice still finds its theme. */
    private static final Map<String, Palette> FORMER = Map.ofEntries(
            Map.entry("Bubblegum", ROSE_QUARTZ), Map.entry("Blue Crystal", SAPPHIRE), Map.entry("Red Lava", EMBER),
            Map.entry("Purple Void", AMETHYST), Map.entry("Gold Royal", ROYAL_GOLD), Map.entry("Ocean", PEARL_TIDE),
            Map.entry("Forest", EVERGREEN), Map.entry("Snow", WINTER_SILVER), Map.entry("Sunset", DUSK),
            Map.entry("Cherry Blossom", SAKURA), Map.entry("Candy", OPAL_MINT));

    /** The built-in theme of this name, past or present, or null. */
    public static Palette builtIn(String name) {
        for (Palette p : ALL) if (p.name.equals(name)) return p;
        return name == null ? null : FORMER.get(name);
    }

    /**
     * A palette from the five colours a player picks. The quieter text is mixed from the text and
     * the ground, and text or accents too close to the ground to read are lightened until they do.
     */
    static Palette custom(String name, Palette base, int bg, int accent, int accent2, int crown, int text, Motif motif) {
        int ground = mix(bg & 0xFFFFFF, 0x000000, .60f);
        int t = readable(text, ground, 7f);
        return new Palette(name, bg & 0xFFFFFF, readable(accent, ground, 3f), t,
                readable(mix(t, bg & 0xFFFFFF, .34f), ground, 4.5f), readable(mix(t, bg & 0xFFFFFF, .62f), ground, 2.6f),
                base.pos, base.neg, base.obs, false,
                readable(accent2, ground, 1.8f), readable(crown, ground, 3f), motif, "Your theme");
    }

    private static int readable(int colour, int ground, float wanted) {
        int c = colour & 0xFFFFFF;
        for (int i = 0; i < 20 && contrast(c, ground) < wanted; i++) c = mix(c, 0xFFFFFF, .12f);
        return c;
    }

    // ── the surface ladder ────────────────────────────────────────────────────

    /**
     * The ground everything sits on.
     *
     * Driven toward near-black first so panels have somewhere to sit ABOVE. A light
     * palette inverts: darkening its panels would drop the muted text drawn for them
     * to unreadable, so its page greys down and its panels climb toward white, which
     * is the direction those text colours were chosen against.
     */
    public int ground() {
        return 0xFF000000 | mix(bg, light ? 0xFFFFFF : 0x000000, light ? 0.10f : 0.60f);
    }

    private int tint() {
        return light ? 0xFFFFFF : muted;
    }

    public int input()   { return step(1.06f); }   // fields read recessed
    public int hair()    { return step(1.18f); }   // row dividers
    public int surface() { return step(1.32f); }   // panels, sidebar
    public int line()    { return step(1.62f); }   // borders
    public int raised()  { return step(1.80f); }   // cards inside panels
    public int hover()   { return step(2.05f); }   // a card under the cursor

    /** Solve for the blend that hits a contrast ratio against the ground. */
    private int step(float target) {
        int base = ground() & 0xFFFFFF;
        int hue = tint();
        float lo = 0f, hi = 1f;
        for (int i = 0; i < 20; i++) {
            float m = (lo + hi) / 2f;
            if (contrast(base, mix(base, hue, m)) < target) lo = m; else hi = m;
        }
        return 0xFF000000 | mix(base, hue, (lo + hi) / 2f);
    }

    // ── colour maths ──────────────────────────────────────────────────────────

    private static int mix(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + ((((b >> 16) & 0xFF)) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + ((((b >> 8) & 0xFF)) - ((a >> 8) & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (r << 16) | (g << 8) | bl;
    }

    private static float toLinear(int c) {
        float v = c / 255f;
        return v <= 0.04045f ? v / 12.92f : (float) Math.pow((v + 0.055f) / 1.055f, 2.4);
    }

    private static float luminance(int rgb) {
        return 0.2126f * toLinear((rgb >> 16) & 0xFF)
                + 0.7152f * toLinear((rgb >> 8) & 0xFF)
                + 0.0722f * toLinear(rgb & 0xFF);
    }

    private static float contrast(int a, int b) {
        float x = luminance(a), y = luminance(b);
        return (Math.max(x, y) + 0.05f) / (Math.min(x, y) + 0.05f);
    }

    // ── opaque accessors, so callers never deal with the missing alpha ────────

    public int accentColor() { return 0xFF000000 | accent; }
    public int accent2Color() { return 0xFF000000 | accent2; }
    public int crownColor()  { return 0xFF000000 | crown; }
    public int textColor()   { return 0xFF000000 | text; }
    public int mutedColor()  { return 0xFF000000 | muted; }
    public int dimColor()    { return 0xFF000000 | dim; }
    public int posColor()    { return 0xFF000000 | pos; }
    public int negColor()    { return 0xFF000000 | neg; }
    public int obsColor()    { return 0xFF000000 | obs; }
}
