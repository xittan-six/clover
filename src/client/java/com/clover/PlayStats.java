package com.clover;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * How long you have played, by day and by place, for the Profile page.
 *
 * Counted here from the moment Clover is installed: the game keeps no such history, so
 * there is nothing older to show. Kept in its own file on this computer and sent nowhere.
 */
public final class PlayStats {
    private PlayStats() { }

    public static final String SKYBLOCK = "SkyBlock", HYPIXEL = "Hypixel", SERVERS = "Other servers", SINGLEPLAYER = "Singleplayer";
    public static final java.util.List<String> PLACES = java.util.List.of(SKYBLOCK, HYPIXEL, SERVERS, SINGLEPLAYER);

    /** Away for less than this is the same session: moving between lobbies drops the world for a moment. */
    private static final long SAME_SESSION_NS = 60_000_000_000L, SAVE_EVERY_NS = 120_000_000_000L;

    private static final TreeMap<Long, Double> days = new TreeMap<>();
    private static final Map<String, Double> places = new LinkedHashMap<>();
    private static int sessions;

    private static long lastTick, lastPlayed, lastSave;
    private static boolean played, dirty;
    private static String place;
    private static int placeAge;

    public static void init() {
        load();
        lastTick = lastSave = System.nanoTime();
        ClientTickEvents.END_CLIENT_TICK.register(PlayStats::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
    }

    private static void tick(Minecraft mc) {
        long now = System.nanoTime();
        // Capped, so a frozen game or a computer waking from sleep is not hours of play.
        double seconds = Math.min(1, (now - lastTick) / 1e9);
        lastTick = now;
        if (mc.level == null || mc.player == null) {
            if (place != null) {
                place = null;
                save();
            }
            return;
        }
        if (place == null || ++placeAge >= 20) {
            place = where(mc);
            placeAge = 0;
        }
        if (mc.isPaused()) return;
        if (!played || now - lastPlayed > SAME_SESSION_NS) sessions++;
        played = true;
        lastPlayed = now;
        days.merge(LocalDate.now().toEpochDay(), seconds, Double::sum);
        places.merge(place, seconds, Double::sum);
        dirty = true;
        if (now - lastSave > SAVE_EVERY_NS) save();
    }

    private static String where(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        if (mc.hasSingleplayerServer() || server == null) return SINGLEPLAYER;
        String host = server.ip.toLowerCase(Locale.ROOT).split(":")[0];
        if (!host.equals("hypixel.net") && !host.endsWith(".hypixel.net")) return SERVERS;
        // SkyBlock names itself at the top of its sidebar, sometimes with a co-op or guest tag after.
        Objective sidebar = mc.level.getScoreboard().getDisplayObjective(DisplaySlot.SIDEBAR);
        String title = sidebar == null ? "" : sidebar.getDisplayName().getString().replaceAll("§.", "").toUpperCase(Locale.ROOT);
        return title.contains("SKYBLOCK") ? SKYBLOCK : HYPIXEL;
    }

    // ── reading ───────────────────────────────────────────────────────────────

    /** Where you are now, or null outside a world. */
    public static String place() { return place; }
    public static int sessions() { return sessions; }
    public static double total() { return places.values().stream().mapToDouble(Double::doubleValue).sum(); }
    public static double today() { return on(LocalDate.now()); }
    public static double on(LocalDate day) { return days.getOrDefault(day.toEpochDay(), 0.0); }
    public static double in(String name) { return places.getOrDefault(name, 0.0); }

    /** Days in a row with some play. Today not being played yet does not break it. */
    public static int streak() {
        LocalDate day = LocalDate.now();
        if (on(day) <= 0) day = day.minusDays(1);
        int n = 0;
        while (on(day) > 0) {
            n++;
            day = day.minusDays(1);
        }
        return n;
    }

    /** The two largest units: 1d 19h, 8h 17m, 10m, 45s. */
    public static String time(double seconds) {
        long s = (long) seconds, m = s / 60, h = m / 60, d = h / 24;
        if (d > 0) return d + "d " + h % 24 + "h";
        if (h > 0) return h + "h " + m % 60 + "m";
        return m > 0 ? m + "m" : s + "s";
    }

    // ── the file ──────────────────────────────────────────────────────────────

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("clover-stats.properties"); }

    private static void load() {
        if (!Files.exists(file())) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file())) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("[Clover] could not read play time, starting again: " + e);
            return;
        }
        for (String key : p.stringPropertyNames()) try {
            double value = Double.parseDouble(p.getProperty(key));
            if (!Double.isFinite(value) || value < 0) continue;
            if (key.equals("sessions")) sessions = (int) value;
            else if (key.startsWith("day.")) days.put(LocalDate.parse(key.substring(4)).toEpochDay(), value);
            else if (key.startsWith("place.") && PLACES.contains(key.substring(6))) places.put(key.substring(6), value);
        } catch (NumberFormatException | java.time.DateTimeException ignored) {
            // Hand-edited: that line is dropped and the rest stands.
        }
    }

    private static void save() {
        lastSave = System.nanoTime();
        if (!dirty) return;
        Properties p = new Properties();
        p.setProperty("sessions", Integer.toString(sessions));
        days.forEach((day, s) -> p.setProperty("day." + LocalDate.ofEpochDay(day), String.format(Locale.ROOT, "%.1f", s)));
        places.forEach((name, s) -> p.setProperty("place." + name, String.format(Locale.ROOT, "%.1f", s)));
        try {
            // Written beside and moved over, so a crash half way cannot lose the history.
            Path part = file().resolveSibling("clover-stats.properties.part");
            Files.createDirectories(part.getParent());
            try (OutputStream out = Files.newOutputStream(part)) {
                p.store(out, "Clover play time, in seconds");
            }
            Files.move(part, file(), StandardCopyOption.REPLACE_EXISTING);
            dirty = false;
        } catch (IOException e) {
            System.err.println("[Clover] could not save play time: " + e);
        }
    }
}
