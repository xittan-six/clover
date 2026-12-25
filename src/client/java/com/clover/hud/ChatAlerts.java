package com.clover.hud;

import com.clover.CloverClient;
import com.clover.Config;
import com.clover.Text;
import com.clover.ui.Setting;
import com.clover.ui.TextSettingScreen;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * The player's own alerts: words to watch for in chat, and what to show when they turn up.
 *
 * They are rows on the Alerts page, or made from chat itself with /clover alert. These work on
 * every server, because the player chose the words.
 */
public final class ChatAlerts {
    private ChatAlerts() { }

    private static final int MOST = 30, WORDS = 80, SHOWN = 40;
    private static final int GREEN = 0xFF8CF0AE;
    /** The same words again within this long is one alert, not two. */
    private static final long AGAIN_MS = 1500;
    private static final String KEY = "alert.";

    private static final class Watch {
        String words, shown = "";
        int colour = GREEN;
        boolean players = true;
        long at;

        Watch(String words) { this.words = words; }
    }

    private static final List<Watch> watches = new ArrayList<>();
    /** Live: the settings page reads this list, so a new alert's rows show at once. */
    private static final List<Setting> settings = new ArrayList<>();
    private static List<Setting> above = List.of(), below = List.of();

    /** The Alerts page, with these between the two halves of its own settings. */
    static List<Setting> settings(List<Setting> before, List<Setting> after) {
        above = before;
        below = after;
        rows();
        return settings;
    }

    private static void rows() {
        settings.clear();
        settings.addAll(above);
        settings.add(new Setting.Section("Your own alerts", "Words you want to be told about."));
        settings.add(new Setting.Note("Watch chat for anything", () -> "Add a word or a sentence, and it shows big on screen whenever chat says it. "
                + "You can also type /clover alert and then the words, in chat."));
        settings.add(new Setting.Action("New alert", watches.size() >= MOST ? "That is as many as there can be." : "Type the words to watch for.", "New", ChatAlerts::create));
        for (int i = 0; i < watches.size(); i++) {
            Watch w = watches.get(i);
            String name = "Alert " + (i + 1);
            settings.add(new Setting.Section(name, w.words));
            settings.add(new Setting.Text(name + " words", "What chat has to say. Big or small letters don't matter.", WORDS,
                    () -> w.words, v -> {
                        // Reading the config sets it to what it already is, in the middle of going through these rows.
                        if (v.equals(w.words)) return;
                        w.words = v;
                        changed();
                    }, v -> !v.isBlank()));
            settings.add(new Setting.Text(name + " shows", "The big text. Leave it empty to show the words themselves.", SHOWN,
                    () -> w.shown, v -> w.shown = v, v -> true));
            settings.add(new Setting.Color(name + " colour", "", () -> w.colour, v -> w.colour = v));
            settings.add(new Setting.Toggle(name + " from players", "Also when another player says it, not only the server.", () -> w.players, v -> w.players = v));
            settings.add(new Setting.Action("Remove " + name.toLowerCase(Locale.ROOT), "", "Remove", () -> {
                watches.remove(w);
                changed();
            }));
        }
        settings.addAll(below);
    }

    private static void changed() {
        rows();
        Config.save(CloverClient.registry());
    }

    private static void create() {
        if (watches.size() >= MOST) return;
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new TextSettingScreen(mc.gui.screen(), new Setting.Text("New alert", "Which words should Clover watch for in chat?", WORDS,
                () -> "", ChatAlerts::add, v -> !v.isBlank())));
    }

    /** Adds one, and says what came of it. */
    public static String add(String words) {
        words = Text.strip(words).trim();
        if (words.isEmpty()) return "Type the words to watch for after /clover alert.";
        if (words.length() > WORDS) return "That is too long. Use up to " + WORDS + " letters.";
        for (Watch w : watches) if (w.words.equalsIgnoreCase(words)) return "You already have an alert for \"" + words + "\".";
        if (watches.size() >= MOST) return "You have " + MOST + " alerts, which is as many as there can be.";
        watches.add(new Watch(words));
        Alerts.enable();
        changed();
        return "Clover will alert you when chat says \"" + words + "\". Change or remove it on the Alerts page.";
    }

    static void init() {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) heard(message, ""); });
        ClientReceiveMessageEvents.CHAT.register((message, signed, sender, type, time) -> heard(message, sender == null ? "" : sender.name()));
    }

    /** {@code from} is who said it when the game knows; Hypixel sends players' chat as plain lines. */
    private static void heard(Component message, String from) {
        if (!Alerts.enabled() || watches.isEmpty()) return;
        String line = Text.plain(message), low = line.toLowerCase(Locale.ROOT);
        if (from.isEmpty()) from = Text.speaker(line);
        Minecraft mc = Minecraft.getInstance();
        // Saying it yourself is not news.
        if (mc.player != null && from.equals(mc.player.getGameProfile().name())) return;
        long now = System.currentTimeMillis();
        for (Watch w : watches) {
            if (!from.isEmpty() && !w.players || !low.contains(w.words.toLowerCase(Locale.ROOT))) continue;
            if (now - w.at < AGAIN_MS) return;
            w.at = now;
            Alerts.show(w.shown.isBlank() ? w.words : w.shown, line.length() > 90 ? line.substring(0, 89) + "…" : line, Setting.Color.live(w.colour));
            return;
        }
    }

    // -- saving ------------------------------------------------------------------------

    /** Only the words: the rest are settings on the page, saved with every other. */
    public static void save(Properties p) {
        for (int i = 0; i < watches.size(); i++) p.setProperty(KEY + (i + 1), watches.get(i).words);
    }

    /** Before the settings themselves are read, which are only read for rows that exist. */
    public static void load(Properties p) {
        watches.clear();
        for (int i = 1; i <= MOST; i++) {
            String words = p.getProperty(KEY + i, "").trim();
            if (!words.isEmpty() && words.length() <= WORDS) watches.add(new Watch(words));
        }
        rows();
    }
}
