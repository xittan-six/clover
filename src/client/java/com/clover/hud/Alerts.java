package com.clover.hud;

import com.clover.Servers;
import com.clover.Text;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.regex.Pattern;

/** The big mid-screen alerts, and the settings every one of them shares. */
public final class Alerts {
    private Alerts() { }

    private static final int YELLOW = 0xFFE6C27F;
    private static final Pattern STASH = Pattern.compile("(?i)(?:added to your (?:item|material) stash|stashed away)");
    private static final long STASH_EVERY_MS = 30_000;

    private static boolean enabled = true, fullInventory = true, stash = true, sound = true;
    private static double seconds = 2.5;
    private static boolean wasFull = true;
    private static long stashAt;

    public static Module module() {
        return new Module("alerts", "Alerts", "Big text when something needs you, or for words you pick.", "Chat & Alerts",
                () -> enabled, v -> enabled = v, ChatAlerts.settings(List.of(
                new Setting.Section("What to call"),
                new Setting.Toggle("Full inventory", "The moment the last slot fills.", () -> fullInventory, v -> fullInventory = v),
                new Setting.Toggle("Stash", "Items went to your stash.", () -> stash, v -> stash = v)), List.of(
                new Setting.Section("How they look"),
                new Setting.Slider("Size", "Text size.", 40, 130, 5, Alert::scale, Alert::setScale, "%"),
                new Setting.Slider("Opacity", "How solid the text is.", 20, 100, 4, Alert::opacity, Alert::setOpacity, "%"),
                new Setting.Slider("Time on screen", "How long an alert stays up.", 1, 8, 0.5, () -> seconds, v -> seconds = v, "s"),
                new Setting.Toggle("Play a sound", "Ping when an alert fires.", () -> sound, v -> sound = v),
                new Setting.Action("Test alert", "Close the menu and show one.", "Test", () -> {
                    Minecraft.getInstance().gui.setScreen(null);
                    fire("INVENTORY FULL", "this is a test", YELLOW);
                }))));
    }

    static boolean enabled() { return enabled; }
    static void enable() { enabled = true; }

    public static void init() {
        ChatAlerts.init();
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !enabled || !stash || !Servers.active()) return;
            String line = Text.plain(message);
            long now = System.currentTimeMillis();
            if (Text.player(line) || now - stashAt < STASH_EVERY_MS || !STASH.matcher(line).find()) return;
            stashAt = now;
            fire("STASH", "items were stashed away", YELLOW);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null) {
                // Joining with a full bag is not news.
                wasFull = true;
                return;
            }
            boolean full = true;
            for (ItemStack s : mc.player.getInventory().getNonEquipmentItems()) if (s.isEmpty()) { full = false; break; }
            if (full && !wasFull && enabled && fullInventory && Servers.active())
                fire("INVENTORY FULL", "no room for the next drop", YELLOW);
            wasFull = full;
        });
    }

    private static void fire(String title, String detail, int colour) {
        Alert.show(title, detail, colour, 1f, seconds);
        if (sound) play(SoundEvents.NOTE_BLOCK_PLING.value(), 1.6f);
    }

    static void play(SoundEvent event, float pitch) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.player.playSound(event, 1f, pitch);
    }

    /** For the features with news of their own. */
    public static void show(String title, String detail, int colour) {
        fire(title, detail, colour);
    }
}
