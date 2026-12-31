package com.clover.qol;

import com.clover.CloverClient;
import com.clover.hud.Hud;
import com.clover.hud.Readout;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/**
 * Sprints whenever you walk, until it is switched off. It stands in for holding the sprint key
 * and nothing more: you still walk yourself, and hunger or a wall stops you as always.
 */
public final class ToggleSprint {
    private ToggleSprint() { }

    private static final String ID = "qol.toggleSprint";
    private static boolean enabled, show = true;
    /** On from the start, so switching the feature on is enough to sprint. */
    private static boolean sprinting = true;
    /** A sprint key that is let go within this many ticks was tapped. Any longer and it was held, as without the feature. */
    private static final int TAP = 8;
    /** A held key repeats, and only its first press counts. */
    private static boolean held;
    private static int pressedAt;

    public static Module module() {
        return new Module(ID, "Toggle Sprint", "Sprints whenever you walk. Tap your sprint key to stop, and again to go on.", "Movement",
                () -> enabled, v -> { enabled = v; sprinting = true; }, List.of(
                new Setting.KeyAction(ID + ".switch", "Sprint switch key", "A key of its own to switch sprinting on and off. Tapping your sprint key works too.", "Switch", ToggleSprint::press),
                new Setting.Toggle("Show on screen", "A small readout says if sprinting is on.", () -> show, v -> show = v),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Toggle Sprint", .01f, .97f, () -> enabled && show, ToggleSprint::draw);
    }

    /** Every key and button the game hears while no screen is open, from SprintPressMixin. */
    public static void key(InputConstants.Key key, boolean down) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || !mc.options.keySprint.matches(key)) return;
        if (down && !held) pressedAt = mc.player.tickCount;
        boolean tapped = held && !down && mc.player.tickCount - pressedAt < TAP;
        held = down;
        if (tapped) turn();
    }

    /** The feature's own key. It also turns the feature on, so it is never a key that does nothing. */
    private static void press() {
        if (enabled) turn();
        else CloverClient.registry().all().stream().filter(m -> m.id().equals(ID)).findFirst().ifPresent(Module::toggle);
    }

    private static void turn() {
        sprinting = !sprinting;
        Minecraft mc = Minecraft.getInstance();
        // The game would keep going until you stop walking.
        if (!sprinting && mc.player != null) mc.player.setSprinting(false);
    }

    /** A screen opened or the window lost focus, so the key's release may never be heard. */
    public static void released() {
        held = false;
    }

    /** Whether the sprint key counts as held. With the game's own toggle option, down can mean it was pressed long ago. */
    public static boolean holding(boolean down) {
        return enabled ? sprinting || held || down && !Minecraft.getInstance().options.toggleSprint().get() : down;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        String state = sprinting ? "On" : "Off";
        int w = Readout.width(font, "Sprint", "Off");
        if (g != null) Readout.draw(g, font, x, y, w, "Sprint", state, sprinting, -1);
        return new int[]{w, Readout.height(false)};
    }
}
