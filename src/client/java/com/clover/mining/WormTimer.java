package com.clover.mining;

import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.TrackerHud;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

/** Tells you that a worm is coming, and when the next one can. */
public final class WormTimer {
    private WormTimer() { }

    private static final String ID = "mining.worms";
    private static final long COOLDOWN = 30_000, LINGER = 10_000;

    private static boolean enabled = true, alert = true, timer = true;
    private static long at;

    public static Module module() {
        return new Module(ID, "Worm Timer", "Warns you of a worm or Scatha, and counts down to when the next one can come.", "Mining", () -> enabled, v -> enabled = v, List.of(
                new Setting.Toggle("Worm alert", "A title and a sound when one is coming.", () -> alert, v -> alert = v),
                new Setting.Toggle("Cooldown", "The 30 seconds in which no other one comes.", () -> timer, v -> timer = v),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Worm Timer", .68f, .6f, () -> enabled && timer && HollowsPlaces.here() && System.currentTimeMillis() - at < COOLDOWN + LINGER, WormTimer::draw);
        HollowsLoot.hear(line -> {
            if (!enabled || !line.trim().equals("You hear the sound of something approaching...")) return;
            at = System.currentTimeMillis();
            if (alert) Alerts.show("Worm!", "Something is coming through your tunnel", 0xFFFF9A4A);
        });
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        long left = at + COOLDOWN - System.currentTimeMillis();
        boolean made = sample && left < -LINGER;
        return TrackerHud.draw(g, font, x, y, "Next worm", made ? "18s" : left > 0 ? left / 1000 + 1 + "s" : "Ready", made || left > 0 ? Theme.text() : Theme.pos(), List.of(), made ? .4f : Math.clamp(1 - left / (float) COOLDOWN, 0, 1));
    }
}
