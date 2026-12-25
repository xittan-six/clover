package com.clover.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The menu's sounds, one set per theme.
 *
 * Every theme answers four moments in its own voice: the menu opening, something switched
 * on, something switched off, and the theme itself being picked. All of them are vanilla
 * sounds re-pitched, so nothing new ships with the mod and they sit in the game's own mix.
 * Each moment is one or two layered cues; on is pitched up and off down, so the two read
 * apart by ear before you look.
 *
 * Sounds are named through suppliers, not stored: touching {@link SoundEvents} before the
 * registries are up crashes the client, and this class is loaded with the config.
 */
public final class UiSounds {

    private UiSounds() {
    }

    /** One sound: what, at what pitch, at what share of the menu volume. */
    private record Cue(Supplier<SoundEvent> sound, float pitch, float volume) {
    }

    /** A theme's four moments. */
    private record Set(Cue[] open, Cue[] on, Cue[] off, Cue[] select) {
    }

    private static Cue c(Supplier<SoundEvent> sound, float pitch, float volume) {
        return new Cue(sound, pitch, volume);
    }

    private static Cue[] of(Cue... cues) {
        return cues;
    }

    /** By palette name, so a theme without an entry falls back to plain clicks rather than silence. */
    private static final Map<String, Set> SETS = new HashMap<>();

    static {
        SETS.put("Slime", new Set(
                of(c(() -> SoundEvents.SLIME_BLOCK_PLACE, 1.0f, .7f), c(() -> SoundEvents.SLIME_SQUISH_SMALL, 1.2f, .4f)),
                of(c(() -> SoundEvents.SLIME_SQUISH_SMALL, 1.45f, .6f)),
                of(c(() -> SoundEvents.SLIME_SQUISH_SMALL, .8f, .55f)),
                of(c(() -> SoundEvents.SLIME_JUMP_SMALL, 1.0f, .7f), c(() -> SoundEvents.SLIME_BLOCK_BREAK, 1.25f, .45f))));
        SETS.put("Bubblegum", new Set(
                of(c(() -> SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 1.1f, .8f), c(() -> SoundEvents.HONEY_BLOCK_SLIDE, 1.6f, .3f)),
                of(c(() -> SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 1.7f, .8f)),
                of(c(() -> SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, .9f, .75f)),
                of(c(() -> SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, 1.4f, .85f), c(() -> SoundEvents.NOTE_BLOCK_BIT.value(), 1.6f, .3f))));
        SETS.put("Blue Crystal", new Set(
                of(c(() -> SoundEvents.AMETHYST_BLOCK_RESONATE, 1.25f, .5f), c(() -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.4f, .6f)),
                of(c(() -> SoundEvents.AMETHYST_BLOCK_HIT, 1.6f, .7f)),
                of(c(() -> SoundEvents.AMETHYST_BLOCK_HIT, .95f, .65f)),
                of(c(() -> SoundEvents.AMETHYST_CLUSTER_PLACE, 1.2f, .7f), c(() -> SoundEvents.AMETHYST_BLOCK_CHIME, 1.5f, .7f))));
        SETS.put("Red Lava", new Set(
                of(c(() -> SoundEvents.BUCKET_EMPTY_LAVA, 1.05f, .55f), c(() -> SoundEvents.LAVA_POP, 1.0f, .5f)),
                of(c(() -> SoundEvents.LAVA_POP, 1.3f, .7f)),
                of(c(() -> SoundEvents.FIRE_EXTINGUISH, 1.7f, .25f)),
                of(c(() -> SoundEvents.FIRECHARGE_USE, 1.15f, .4f), c(() -> SoundEvents.LAVA_POP, .9f, .6f))));
        SETS.put("Purple Void", new Set(
                of(c(() -> SoundEvents.ENDER_CHEST_OPEN, 1.25f, .45f), c(() -> SoundEvents.END_PORTAL_FRAME_FILL, 1.1f, .4f)),
                of(c(() -> SoundEvents.CHORUS_FRUIT_TELEPORT, 1.6f, .35f)),
                of(c(() -> SoundEvents.CHORUS_FRUIT_TELEPORT, .8f, .35f)),
                of(c(() -> SoundEvents.ENDERMAN_TELEPORT, 1.25f, .4f), c(() -> SoundEvents.END_PORTAL_FRAME_FILL, .9f, .5f))));
        SETS.put("Gold Royal", new Set(
                of(c(() -> SoundEvents.ARMOR_EQUIP_GOLD.value(), 1.1f, .6f), c(() -> SoundEvents.NOTE_BLOCK_BELL.value(), 1.0f, .3f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_BELL.value(), 1.5f, .4f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_BELL.value(), 1.0f, .35f)),
                of(c(() -> SoundEvents.BELL_BLOCK, 1.35f, .35f), c(() -> SoundEvents.EXPERIENCE_ORB_PICKUP, 1.2f, .35f))));
        SETS.put("Ocean", new Set(
                of(c(() -> SoundEvents.BOAT_PADDLE_WATER, 1.0f, .6f), c(() -> SoundEvents.BUBBLE_COLUMN_BUBBLE_POP, .8f, .4f)),
                of(c(() -> SoundEvents.BUCKET_FILL, 1.4f, .5f)),
                of(c(() -> SoundEvents.BUCKET_EMPTY, 1.15f, .5f)),
                of(c(() -> SoundEvents.GENERIC_SPLASH, 1.3f, .35f), c(() -> SoundEvents.DOLPHIN_PLAY, 1.2f, .35f))));
        SETS.put("Forest", new Set(
                of(c(() -> SoundEvents.AZALEA_LEAVES_BREAK, 1.0f, .65f), c(() -> SoundEvents.WOOD_PLACE, 1.3f, .3f)),
                of(c(() -> SoundEvents.MOSS_PLACE, 1.35f, .7f)),
                of(c(() -> SoundEvents.MOSS_BREAK, .9f, .65f)),
                of(c(() -> SoundEvents.AZALEA_LEAVES_PLACE, 1.05f, .7f), c(() -> SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES, 1.2f, .45f))));
        SETS.put("Snow", new Set(
                of(c(() -> SoundEvents.POWDER_SNOW_PLACE, 1.0f, .65f), c(() -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.9f, .2f)),
                of(c(() -> SoundEvents.SNOW_PLACE, 1.45f, .7f)),
                of(c(() -> SoundEvents.SNOW_BREAK, 1.0f, .65f)),
                of(c(() -> SoundEvents.POWDER_SNOW_BREAK, 1.2f, .7f), c(() -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.7f, .3f))));
        // A gentle chord: flute and harp a fifth apart (2^(7/12) ~ 1.498).
        SETS.put("Sunset", new Set(
                of(c(() -> SoundEvents.NOTE_BLOCK_FLUTE.value(), .8f, .35f), c(() -> SoundEvents.NOTE_BLOCK_HARP.value(), 1.2f, .3f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_HARP.value(), 1.5f, .4f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_HARP.value(), 1.0f, .35f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_FLUTE.value(), 1.0f, .4f), c(() -> SoundEvents.NOTE_BLOCK_HARP.value(), 1.498f, .35f))));
        SETS.put("Cherry Blossom", new Set(
                of(c(() -> SoundEvents.CHERRY_LEAVES_PLACE, 1.0f, .65f), c(() -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.5f, .2f)),
                of(c(() -> SoundEvents.CHERRY_LEAVES_HIT, 1.4f, .7f)),
                of(c(() -> SoundEvents.CHERRY_LEAVES_BREAK, 1.0f, .55f)),
                of(c(() -> SoundEvents.CHERRY_LEAVES_PLACE, 1.2f, .7f), c(() -> SoundEvents.NOTE_BLOCK_CHIME.value(), 1.5f, .3f))));
        SETS.put("Candy", new Set(
                of(c(() -> SoundEvents.NOTE_BLOCK_XYLOPHONE.value(), 1.2f, .35f), c(() -> SoundEvents.NOTE_BLOCK_BIT.value(), 1.6f, .2f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_XYLOPHONE.value(), 1.6f, .4f)),
                of(c(() -> SoundEvents.NOTE_BLOCK_XYLOPHONE.value(), 1.2f, .35f)),
                of(c(() -> SoundEvents.GENERIC_EAT.value(), 1.35f, .35f), c(() -> SoundEvents.NOTE_BLOCK_BIT.value(), 1.8f, .3f))));
    }

    private static final Set FALLBACK = new Set(
            of(c(() -> SoundEvents.UI_BUTTON_CLICK.value(), 1.0f, .4f)),
            of(c(() -> SoundEvents.UI_BUTTON_CLICK.value(), 1.3f, .4f)),
            of(c(() -> SoundEvents.UI_BUTTON_CLICK.value(), .9f, .4f)),
            of(c(() -> SoundEvents.UI_BUTTON_CLICK.value(), 1.1f, .5f)));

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
    public static void open() {
        play(set(Theme.palette()).open());
    }

    /** Something in the menu was switched; {@code on} is its new state. */
    public static void toggled(boolean on) {
        Set s = set(Theme.palette());
        play(on ? s.on() : s.off());
    }

    /** A theme was picked: it introduces itself. */
    public static void selected(Palette p) {
        play(set(p).select());
    }

    private static Set set(Palette p) {
        return SETS.getOrDefault(p.name(), FALLBACK);
    }

    private static void play(Cue[] cues) {
        if (volume <= 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getSoundManager() == null) return;
        float level = volume / 100f;
        for (Cue cue : cues) {
            mc.getSoundManager().play(SimpleSoundInstance.forUI(cue.sound().get(), cue.pitch(), cue.volume() * level));
        }
    }
}
