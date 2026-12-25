package com.clover.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The menu's sounds, each theme on its own instrument.
 *
 * A theme answers five moments: the menu opening and closing, something switched on or off, and
 * the theme itself being picked. On goes up and off comes down in all of them, so the two read
 * apart by ear before you look. The recordings were made for Clover by {@code tools/make_sounds.py},
 * at one loudness so changing theme never jumps in volume.
 */
public final class UiSounds {

    private UiSounds() {
    }

    /** A theme's instrument: the folder its five sounds are in, and what the player calls it. */
    public enum Voice {
        CLOVER("Kalimba"), ROSE("Music box"), GEM("Crystal"), FLAME("Fire"), MOON("Night air"), CROWN("Gold bells"),
        SHELL("Water"), LAUREL("Wood and flute"), SNOWFLAKE("Ice"), SUN("Electric piano"), SAKURA("Koto"), OPAL("Vibraphone");

        private final String label;
        Voice(String label) { this.label = label; }
        public String label() { return label; }

        /** The one a theme with this emblem has unless the player picks another. */
        static Voice of(Palette.Motif emblem) { return valueOf(emblem.name()); }

        static Voice named(String label) {
            for (Voice v : values()) if (v.label.equals(label)) return v;
            return null;
        }

        static List<String> labels() { return Arrays.stream(values()).map(Voice::label).toList(); }
    }

    // ── the volume setting ────────────────────────────────────────────────────

    /** The menu's own sound level, 0 to 100; 0 is off. Saved with the config. */
    private static int volume = 70;

    public static int volume() {
        return volume;
    }

    public static void volume(int percent) {
        volume = Math.max(0, Math.min(100, percent));
    }

    // ── the moments ───────────────────────────────────────────────────────────

    /** The menu has been pulled up, in the current theme's voice. */
    public static void open() { play(Theme.palette(), "open"); }

    /** The menu is on its way out. */
    public static void close() { play(Theme.palette(), "close"); }

    /** Something in the menu was switched; {@code on} is its new state. */
    public static void toggled(boolean on) { play(Theme.palette(), on ? "on" : "off"); }

    /** A theme was picked: it introduces itself. */
    public static void selected(Palette p) { play(p, "select"); }

    private static void play(Palette p, String moment) {
        if (volume <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) return;
        String voice = ThemeProfiles.voice(p).name().toLowerCase(Locale.ROOT);
        SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("clover", "menu." + voice + "." + moment));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(sound, 1f, volume / 100f));
    }
}
