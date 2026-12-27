package com.clover.qol;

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
 * The game's own sprint key, pressed once instead of held. It stands in for holding the key
 * and nothing more: you still walk yourself, and hunger or a wall stops you as always.
 */
public final class ToggleSprint {
    private ToggleSprint() { }

    private static final String ID = "qol.toggleSprint";
    private static boolean enabled, show = true;
    /** On from the start, so switching the feature on is enough to sprint. */
    private static boolean sprinting = true;
    /** A held key repeats, and only its first press counts. */
    private static boolean held;

    public static Module module() {
        return new Module(ID, "Toggle Sprint", "Press your sprint key once to keep sprinting, and again to stop.", "General",
                () -> enabled, v -> { enabled = v; sprinting = true; }, List.of(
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
        if (down && !held) {
            sprinting = !sprinting;
            // The game would keep going until you stop walking.
            if (!sprinting) mc.player.setSprinting(false);
        }
        held = down;
    }

    /** A screen opened or the window lost focus, so the key's release may never be heard. */
    public static void released() {
        held = false;
    }

    /** Whether the sprint key counts as held. */
    public static boolean holding(boolean real) {
        return enabled ? sprinting : real;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        String state = sprinting ? "On" : "Off";
        int w = Readout.width(font, "Sprint", "Off");
        if (g != null) Readout.draw(g, font, x, y, w, "Sprint", state, sprinting, -1);
        return new int[]{w, Readout.height(false)};
    }
}
