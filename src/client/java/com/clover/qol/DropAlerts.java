package com.clover.qol;

import com.clover.Servers;
import com.clover.Text;
import com.clover.hud.Alert;
import com.clover.hud.Toast;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A popup, and a big alert for the best ones, when Hypixel announces a rare drop of yours in chat. */
public final class DropAlerts {
    private DropAlerts() { }

    /** "VERY RARE DROP! (Null Atom) (+210% ✯ Magic Find)", with U+E01A for the star nowadays; the item is not always in brackets. */
    private static final Pattern DROP = Pattern.compile("^(RARE|VERY RARE|CRAZY RARE|INSANE|PET) DROP! +(.+?)(?: \\(\\+([\\d,]+)%? ?[✯\uE01A] ?Magic Find!?\\))?$");
    static final List<String> TIERS = List.of("Rare", "Very rare", "Crazy rare", "Insane");

    /** {@code tier} is 0 for RARE up to 3 for INSANE; a pet counts as crazy rare. */
    record Drop(int tier, String item, String find) { }

    private static boolean enabled = true, big = true, sound = true;
    private static String from = "Rare", bigFrom = "Crazy rare";

    public static Module module() {
        return new Module("chat.drops", "Drop Alerts", "Popups for your rare drops.", "Chat & Alerts",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Choice("Popup from", "The lowest drop that shows a popup.", TIERS, () -> from, v -> from = v),
                new Setting.Toggle("Big text", "Also show the best drops mid-screen.", () -> big, v -> big = v),
                new Setting.Choice("Big text from", "The lowest drop that shows mid-screen.", TIERS, () -> bigFrom, v -> bigFrom = v),
                new Setting.Toggle("Drop sound", "A level-up chime with the big text.", () -> sound, v -> sound = v)));
    }

    public static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !enabled || !Servers.active()) return;
            Drop drop = parse(Text.plain(message));
            if (drop == null || drop.tier() < TIERS.indexOf(from)) return;
            int colour = colour(message, drop.item());
            Toast.drop(drop.item(), drop.find() == null ? TIERS.get(drop.tier()) + " drop" : "+" + drop.find() + "% Magic Find", colour);
            if (!big || drop.tier() < TIERS.indexOf(bigFrom)) return;
            Alert.show(drop.item(), TIERS.get(drop.tier()).toLowerCase(java.util.Locale.ROOT) + " drop", colour, 1f, 3);
            Minecraft mc = Minecraft.getInstance();
            if (sound && mc.player != null) mc.player.playSound(SoundEvents.PLAYER_LEVELUP, .8f, 1.3f);
        });
    }

    static Drop parse(String line) {
        Matcher m = DROP.matcher(line);
        if (!m.matches()) return null;
        String item = m.group(2).trim();
        if (item.startsWith("(") && item.endsWith(")")) item = item.substring(1, item.length() - 1).trim();
        if (item.isEmpty()) return null;
        int tier = switch (m.group(1)) { case "RARE" -> 0; case "VERY RARE" -> 1; case "INSANE" -> 3; default -> 2; };
        return new Drop(tier, item, m.group(3));
    }

    /** The colour the item is written in, or white. */
    private static int colour(Component message, String item) {
        return Text.colourOf(Text.legacy(message), item);
    }
}
