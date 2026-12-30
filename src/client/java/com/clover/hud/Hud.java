package com.clover.hud;

import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/** Puts a movable readout on screen, shown only while its feature says so. */
public final class Hud {
    private Hud() { }

    public static void add(String id, String title, float x, float y, BooleanSupplier shown, HudLayout.Renderer renderer) {
        HudLayout.register(id, title, x, y, renderer);
        // Not addLast: the game draws its last element after a screen has darkened what is behind it.
        HudElementRegistry.attachElementBefore(VanillaHudElements.PLAYER_LIST, Identifier.fromNamespaceAndPath("clover", id.toLowerCase(Locale.ROOT).replace('.', '_')), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null && mc.level != null && !mc.gui.hud.isHidden() && shown.getAsBoolean())
                HudLayout.draw(id, g, mc.font, false);
        });
    }

    public static Setting position() {
        return new Setting.Action("Position", "Drag this readout where you want it.", "Move", HudPlacementScreen::open);
    }

    /** 45s, 3m 07s, 1h 05m. */
    public static String time(long ms) {
        long s = Math.max(0, ms / 1000);
        if (s < 60) return s + "s";
        return s < 3600 ? s / 60 + "m " + String.format(Locale.ROOT, "%02ds", s % 60)
                : s / 3600 + "h " + String.format(Locale.ROOT, "%02dm", s / 60 % 60);
    }

    private static final java.util.regex.Pattern ZEROS = java.util.regex.Pattern.compile("\\.?0+$");

    /** 950, 12.4k, 3.1m, 1.25b. */
    public static String compact(double n) {
        if (Math.abs(n) < 1_000) return String.format(Locale.ROOT, "%,.0f", n);
        String[] units = {"k", "m", "b", "t"};
        int unit = -1;
        while (Math.abs(n) >= 1_000 && unit < units.length - 1) {
            n /= 1_000;
            unit++;
        }
        String text = String.format(Locale.ROOT, unit >= 2 ? "%.2f" : "%.1f", n);
        return ZEROS.matcher(text).replaceAll("") + units[unit];
    }
}
