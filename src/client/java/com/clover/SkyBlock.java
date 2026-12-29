package com.clover;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.world.scores.DisplaySlot;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerScoreEntry;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the sidebar and the tab list say, read four times a second and shared by every feature.
 *
 * On Hypixel the sidebar's title is SKYBLOCK, the place is the line after its icon, U+E067 or in
 * the Rift U+E020, which used to be "⏣" and "ф", and the tab list's widgets are a heading followed by lines that start with a space.
 */
public final class SkyBlock {
    private SkyBlock() { }

    private static final Pattern PLACE = Pattern.compile("[⏣ф\uE067\uE020]\\s*(.+)$");
    private static final Pattern AREA = Pattern.compile("^Area: (.+)$");
    /** What kind of profile is being played. All but the first are cut off from other players' trades. */
    public enum Mode {
        NORMAL("Normal", ""), IRONMAN("Ironman", "♲"), STRANDED("Stranded", "☀"), BINGO("Bingo", "Ⓑ");

        public final String label, sign;

        Mode(String label, String sign) {
            this.label = label;
            this.sign = sign;
        }

        static Mode signed(String text) {
            for (Mode m : values()) if (m != NORMAL && text.contains(m.sign)) return m;
            return NORMAL;
        }
    }

    private static final long EVERY_MS = 250;

    private static boolean here;
    private static List<String> sidebar = List.of(), sidebarColoured = List.of(), tab = List.of(), tabColoured = List.of();
    private static String place = "", area = "";
    /** Kept between worlds, as the sidebar takes a moment to come back. */
    private static Mode mode = Mode.NORMAL;
    private static Object level;
    private static long readAt;

    public static void init() {
        ClientTickEvents.START_CLIENT_TICK.register(SkyBlock::tick);
    }

    private static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null || !Servers.active()) {
            if (level != null) clear();
            return;
        }
        long now = System.currentTimeMillis();
        if (level == mc.level && now - readAt < EVERY_MS && now >= readAt) return;
        // A new world keeps nothing of the last one.
        if (level != mc.level) clear();
        level = mc.level;
        readAt = now;
        Scoreboard board = mc.level.getScoreboard();
        Objective objective = board.getDisplayObjective(DisplaySlot.SIDEBAR);
        String title = objective == null ? "" : Text.plain(objective.getDisplayName()).toUpperCase(Locale.ROOT);
        here = title.contains("SKYBLOCK");
        if (!here) {
            sidebar = sidebarColoured = tab = tabColoured = List.of();
            place = area = "";
            return;
        }
        List<String> lines = new ArrayList<>();
        board.listPlayerScores(objective).stream().filter(e -> !e.isHidden())
                .sorted(Comparator.comparingInt(PlayerScoreEntry::value).reversed())
                .forEach(e -> lines.add(line(board, e)));
        sidebarColoured = List.copyOf(lines);
        sidebar = lines.stream().map(l -> Text.strip(l).trim()).toList();
        readTab(mc);
        readMode(title);
        place = "";
        for (String line : sidebar) {
            Matcher m = PLACE.matcher(line);
            if (m.find()) place = m.group(1).trim();
        }
        area = "";
        for (String line : tab) {
            Matcher m = AREA.matcher(line.trim());
            if (m.matches()) { area = m.group(1).trim(); break; }
        }
    }

    /**
     * Hypixel writes a line as a team's prefix and suffix round an unprintable name, and other
     * servers write it as the name itself.
     */
    private static String line(Scoreboard board, PlayerScoreEntry entry) {
        PlayerTeam team = board.getPlayersTeam(entry.owner());
        String text = team == null ? "" : Text.legacy(Component.empty().append(team.getPlayerPrefix()).append(team.getPlayerSuffix()));
        return Text.strip(text).isBlank() ? Text.legacy(entry.ownerName()) : text;
    }

    /**
     * Hypixel puts the profile's sign after the sidebar's title, as in "SKYBLOCK ♲", and after its name
     * on the tab list. It used to be a line of its own, "♲ Ironman". The sun alone says nothing, as it is
     * also beside the time of day.
     */
    private static void readMode(String title) {
        Mode seen = Mode.signed(title);
        boolean named = false;
        for (String line : tab) if (line.trim().startsWith("Profile:")) {
            named = true;
            if (seen == Mode.NORMAL) seen = Mode.signed(line);
        }
        for (String line : sidebar) for (Mode m : Mode.values())
            if (seen == Mode.NORMAL && m != Mode.NORMAL && line.equals(m.sign + " " + m.label)) seen = m;
        // On someone else's island the title says GUEST in place of your sign.
        if (seen == Mode.NORMAL && !named && title.contains("GUEST")) return;
        mode = seen;
    }

    private static void readTab(Minecraft mc) {
        if (mc.getConnection() == null) { tab = tabColoured = List.of(); return; }
        List<PlayerInfo> infos = new ArrayList<>(mc.getConnection().getListedOnlinePlayers());
        // The order the game draws them in: Hypixel names its entries "!A-a", "!A-b" and so on.
        infos.sort(Comparator.comparingInt((PlayerInfo i) -> -i.getTabListOrder())
                .thenComparing(i -> i.getTeam() == null ? "" : i.getTeam().getName())
                .thenComparing(i -> i.getProfile().name(), String.CASE_INSENSITIVE_ORDER));
        List<String> plain = new ArrayList<>(), coloured = new ArrayList<>();
        for (PlayerInfo info : infos) {
            Component name = info.getTabListDisplayName();
            if (name == null) continue;
            String text = Text.legacy(name);
            coloured.add(text);
            // Untrimmed: the space in front is what says a line belongs to the heading above it.
            plain.add(Text.strip(text));
        }
        tab = List.copyOf(plain);
        tabColoured = List.copyOf(coloured);
    }

    private static void clear() {
        here = false;
        sidebar = sidebarColoured = tab = tabColoured = List.of();
        place = area = "";
        level = null;
        readAt = 0;
    }

    // ── asking ────────────────────────────────────────────────────────────────

    /** In SkyBlock, rather than a lobby or another game. */
    public static boolean here() { return here; }
    public static List<String> sidebar() { return sidebar; }
    /** The same lines with their colours as section codes. */
    public static List<String> sidebarColoured() { return sidebarColoured; }
    public static List<String> tab() { return tab; }
    public static List<String> tabColoured() { return tabColoured; }
    /** The small place on the sidebar: "Village", "Royal Mines". Empty when unknown. */
    public static String place() { return place; }
    /** The kind of profile being played, or last played when that can't be seen. */
    public static Mode mode() { return mode; }
    /** The island on the tab list: "The End", "Dwarven Mines". Empty when unknown or turned off. */
    public static String area() { return area; }

    public static boolean sidebarHas(String text) {
        for (String line : sidebar) if (line.contains(text)) return true;
        return false;
    }

    private static final List<String> END = List.of("The End", "Dragon's Nest", "Void Sepulture", "Void Slate", "Zealot Bruiser Hideout");
    public static boolean end() { return here && (area.equals("The End") || END.contains(place)); }

    private static final List<String> MINES = List.of("Dwarven Mines", "Crystal Hollows", "Mineshaft", "Glacite Tunnels");
    public static boolean mines() {
        return here && (MINES.contains(area) || MINES.contains(place) || tab.stream().anyMatch(l -> l.startsWith("Commissions:")));
    }

    /** The lines under a tab list heading, trimmed: everything after it that starts with a space. */
    public static List<String> widget(String heading) {
        for (int i = 0; i < tab.size(); i++) {
            if (!tab.get(i).startsWith(heading)) continue;
            List<String> out = new ArrayList<>();
            for (int j = i + 1; j < tab.size() && tab.get(j).startsWith(" ") && !tab.get(j).isBlank(); j++) out.add(tab.get(j).trim());
            return out;
        }
        return List.of();
    }
}
