package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.Text;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Where things are in this lobby's Crystal Hollows.
 *
 * Only the zones and the Nucleus are the same everywhere. Hypixel places every structure anew for each
 * lobby, so a place is only known once the sidebar says you are in it, you can see who lives there,
 * or someone writes its coordinates in chat. Nothing is looked for through walls.
 */
public final class HollowsPlaces {
    private HollowsPlaces() { }

    /** The Crystal Hollows are 202 to 823 both ways, with the Nucleus in the middle. Magma Fields is everything below 64. */
    static final int LOW = 202, HIGH = 823, MIDDLE = 513, MAGMA = 64, FLOOR = 31, TOP = 188;

    /** In the order of their icons. {@code zone} is what the sidebar calls it, {@code words} what players do. */
    enum Place {
        TEMPLE("Jungle Temple", "Temple", 0xFFD08BFF, "Jungle Temple", "temple|amethyst"),
        DIVAN("Mines of Divan", "Divan", 0xFF6FF0A4, "Mines of Divan", "divans?|mines|jade"),
        QUEEN("Goblin Queen's Den", "Queen", 0xFFFFB050, "Goblin Queen", "queen'?s?|den|amber"),
        CITY("Lost Precursor City", "City", 0xFF7CC4FF, "Lost Precursor City", "city|lpc|precursor|sapphire"),
        KHAZAD("Khazad-dûm", "Bal", 0xFFFFE25A, "Khazad", "khazad\\S*|bal|topaz"),
        GROTTO("Fairy Grotto", "Grotto", 0xFFFF8CCB, "Fairy Grotto", "fairy|grotto|jasper"),
        DRAGON("Dragon's Lair", "Dragon", 0xFFFFC93A, null, "dragon'?s?|gdrag|lair"),
        CORLEONE("Boss Corleone", "Corleone", 0xFFE0E4F0, null, "corleone|corle"),
        KING("King Yolkar", "King", 0xFFFFD45A, null, "king|yolkar"),
        ODAWA("Odawa", "Odawa", 0xFF9BE070, null, "odawa|village"),
        GUARDIAN("Key Guardian", "Key", 0xFFFFCF4A, null, "guardian|key");

        final String title, brief, zone;
        final int colour;
        final Pattern words;

        Place(String title, String brief, int colour, String zone, String words) {
            this.title = title;
            this.brief = brief;
            this.colour = colour;
            this.zone = zone;
            this.words = Pattern.compile("(?<![\\w'])(?:" + words + ")(?!\\w)", Pattern.CASE_INSENSITIVE);
        }

        /** The five that hold a crystal, each always there. */
        boolean crystal() { return ordinal() < 5; }
        int most() { return this == GROTTO ? 3 : 1; }
    }

    /** How it is known, the surest last. */
    enum Known { CHAT, SEEN, INSIDE, MARKED }

    static final class Spot {
        double x, y, z;
        Known how;
        private double x0, y0, z0, x1, y1, z1;

        Spot(double x, double y, double z, Known how) { put(x, y, z, how); }

        void put(double x, double y, double z, Known how) {
            this.x = x0 = x1 = x;
            this.y = y0 = y1 = y;
            this.z = z0 = z1 = z;
            this.how = how;
        }

        /** The middle of everywhere you have been in it, which gets better the more of it you walk. */
        void widen(double px, double py, double pz) {
            x0 = Math.min(x0, px); x1 = Math.max(x1, px);
            y0 = Math.min(y0, py); y1 = Math.max(y1, py);
            z0 = Math.min(z0, pz); z1 = Math.max(z1, pz);
            x = (x0 + x1) / 2;
            y = (y0 + y1) / 2;
            z = (z0 + z1) / 2;
        }

        double away(double px, double pz) { return Math.hypot(px - x, pz - z); }
    }

    /** Points each way where it is kept how well you have looked there. */
    static final int POINTS = 32;
    private static final double CLEAR = 20, EDGE = 44;
    /** Two grottos closer than this are one. */
    private static final double APART = 70;

    static final class Lobby {
        final Map<Place, List<Spot>> spots = new EnumMap<>(Place.class);
        /** For the caves and for Magma Fields: 1 where you haven't been, down to 0 where you have. */
        final float[][] unseen = new float[2][POINTS * POINTS];
        int looked;

        Lobby() { for (float[] f : unseen) Arrays.fill(f, 1); }

        List<Spot> of(Place p) { return spots.getOrDefault(p, List.of()); }

        void found(Place p, double x, double y, double z, Known how) {
            List<Spot> all = spots.computeIfAbsent(p, k -> new ArrayList<>());
            Spot same = null;
            for (Spot s : all) if (p.most() == 1 || s.away(x, z) < APART) same = s;
            if (same != null) {
                // What is already known isn't moved by something no better, so nobody can shift it in chat.
                if (how == Known.INSIDE && same.how == Known.INSIDE) same.widen(x, y, z);
                else if (how.ordinal() > same.how.ordinal() || how == Known.MARKED) same.put(x, y, z, how);
                return;
            }
            if (all.size() >= p.most()) {
                // All three grottos are known, so one that was only heard of was wrong.
                if (how == Known.CHAT || !all.removeIf(s -> s.how == Known.CHAT)) return;
            }
            all.add(new Spot(x, y, z, how));
        }

        private void look(double x, double y, double z) {
            float[] f = unseen[y < MAGMA ? 1 : 0];
            double step = (HIGH - LOW) / (POINTS - 1.0);
            for (int i = 0; i < f.length; i++) {
                double d = Math.hypot(LOW + i % POINTS * step - x, LOW + i / POINTS * step - z);
                float v = (float) Math.clamp((d - CLEAR) / (EDGE - CLEAR), 0, 1);
                if (v < f[i] - .02f) {
                    f[i] = v;
                    looked++;
                }
            }
        }
    }

    private static final Pattern SERVER = Pattern.compile("(?:^|\\s)(m(?:ini|ega)?\\d+[A-Za-z]*)$"),
            SPOT = Pattern.compile("(?<![\\d.-])(?:x:? ?)?(\\d{3})(?:\\.\\d+)?[, /]+(?:y:? ?)?(\\d{2,3})(?:\\.\\d+)?[, /]+(?:z:? ?)?(\\d{3})(?![\\d])", Pattern.CASE_INSENSITIVE),
            BAL = Pattern.compile("^(?:\\[Lv\\d+] )?Bal(?: .*)?$"), SPEAKER = Pattern.compile("^\\[NPC] ([^:]+): .*");
    private static final int KEPT = 8, LOOK_EVERY = 10;

    /** Lobbies of this session by their name, so going back to one finds it as you left it. */
    private static final Map<String, Lobby> LOBBIES = new LinkedHashMap<>();
    private static Lobby lobby = new Lobby();
    private static Object world;
    private static String server = "";
    private static boolean here;
    private static int until, settle;
    private static Vec3 last;
    private static String named = "";
    static boolean chat = true;

    static Lobby lobby() { return lobby; }
    static boolean here() { return here; }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(HollowsPlaces::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !here) return;
            String line = Text.plain(message);
            Minecraft mc = Minecraft.getInstance();
            Matcher npc = SPEAKER.matcher(line);
            if (npc.matches() && mc.player != null) {
                // Whoever talks to you is next to you.
                Place p = lives(npc.group(1));
                if (p != null) lobby.found(p, mc.player.getX(), mc.player.getY(), mc.player.getZ(), Known.SEEN);
            } else if (chat && Text.player(line)) read(line.substring(line.indexOf(": ") + 2));
        });
    }

    static boolean inside(double x, double y, double z) {
        return x >= LOW && x <= HIGH && z >= LOW && z <= HIGH && y >= FLOOR && y <= TOP;
    }

    /** The zone a point is in, which is the same in every lobby. */
    static String zone(double x, double y, double z) {
        if (y < MAGMA) return "Magma Fields";
        if (Math.abs(x - MIDDLE) < 50 && Math.abs(z - MIDDLE) < 50) return "Crystal Nucleus";
        return z < MIDDLE ? x < MIDDLE ? "Jungle" : "Mithril Deposits" : x < MIDDLE ? "Goblin Holdout" : "Precursor Remnants";
    }

    /** Who stands at which place. Pets have the same names as some, but with "'s" before them. */
    static Place lives(String name) {
        if (name.contains("'s ")) return null;
        return switch (name) {
            case "King Yolkar" -> Place.KING;
            case "Odawa" -> Place.ODAWA;
            case "Professor Robot" -> Place.CITY;
            case "Kalhuiki Door Guardian" -> Place.TEMPLE;
            case "Golden Dragon" -> Place.DRAGON;
            default -> name.startsWith("Keeper of ") ? Place.DIVAN
                    : name.contains("Boss Corleone") ? Place.CORLEONE
                    : name.contains("Key Guardian") ? Place.GUARDIAN
                    : name.contains("Butterfly") ? Place.GROTTO
                    : BAL.matcher(name).matches() ? Place.KHAZAD : null;
        };
    }

    /** The place some words are about: the last one they name, or the first. */
    private static Place called(String words, boolean last) {
        Place best = null;
        int at = -1;
        for (Place p : Place.values()) {
            Matcher m = p.words.matcher(words);
            while (m.find()) if (at < 0 || last == m.start() > at) {
                at = m.start();
                best = p;
            }
        }
        return best;
    }

    /** Coordinates with a place's name before them, or after them when the line starts with coordinates. */
    static void read(String said) {
        List<int[]> spots = new ArrayList<>();
        Matcher m = SPOT.matcher(said);
        while (m.find()) spots.add(new int[]{m.start(), m.end(), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3))});
        if (spots.isEmpty()) return;
        boolean before = called(said.substring(0, spots.getFirst()[0]), true) != null;
        for (int i = 0; i < spots.size(); i++) {
            int[] s = spots.get(i);
            String words = before ? said.substring(i == 0 ? 0 : spots.get(i - 1)[1], s[0]) : said.substring(s[1], i + 1 < spots.size() ? spots.get(i + 1)[0] : said.length());
            // Whichever name is nearest to the coordinates.
            Place p = called(words, before);
            if (p != null && inside(s[2], s[3], s[4])) lobby.found(p, s[2] + .5, s[3], s[4] + .5, Known.CHAT);
        }
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            server = "";
            lobby = new Lobby();
            here = false;
            last = null;
        }
        if (mc.level == null || mc.player == null || !SkyBlock.here()) {
            here = false;
            return;
        }
        Vec3 me = mc.player.position();
        here = SkyBlock.area().equals("Crystal Hollows") || SkyBlock.area().isEmpty() && named(SkyBlock.place());
        if (!here) return;
        if (server.isEmpty()) name();
        // The sidebar and a warp don't arrive together, so a place only counts once both have been still for a moment.
        if (last == null || last.distanceToSqr(me) > 64 || !SkyBlock.place().equals(named)) settle = 30;
        last = me;
        named = SkyBlock.place();
        if (settle > 0) settle--;
        if (--until > 0) return;
        until = LOOK_EVERY;
        if (!inside(me.x, me.y, me.z)) return;
        lobby.look(me.x, me.y, me.z);
        if (settle == 0) for (Place p : Place.values())
            if (p.zone != null && SkyBlock.place().startsWith(p.zone)) lobby.found(p, me.x, me.y, me.z, Known.INSIDE);
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e == mc.player || e.getCustomName() == null) continue;
            Place p = lives(Text.plain(e.getCustomName()));
            if (p == null || !inside(e.getX(), e.getY(), e.getZ())) continue;
            boolean known = false;
            for (Spot s : lobby.of(p)) known |= s.how != Known.CHAT && (p.most() == 1 || s.away(e.getX(), e.getZ()) < APART);
            if (!known && mc.player.hasLineOfSight(e)) lobby.found(p, e.getX(), e.getY(), e.getZ(), Known.SEEN);
        }
    }

    private static final List<String> ZONES = List.of("Crystal Hollows", "Crystal Nucleus", "Jungle", "Mithril Deposits", "Goblin Holdout", "Precursor Remnants", "Magma Fields");

    /** For when the tab list doesn't name the island. */
    private static boolean named(String place) {
        if (ZONES.contains(place)) return true;
        for (Place p : Place.values()) if (p.zone != null && !place.isEmpty() && place.startsWith(p.zone)) return true;
        return false;
    }

    /** The lobby's name is at the end of the sidebar's first line, after the date, or on the tab list. */
    private static void name() {
        String found = "";
        List<String> lines = SkyBlock.sidebar();
        if (!lines.isEmpty()) {
            Matcher m = SERVER.matcher(lines.getFirst());
            if (m.find()) found = m.group(1);
        }
        for (String line : SkyBlock.tab()) if (found.isEmpty() && line.trim().startsWith("Server: ")) found = line.trim().substring(8);
        if (found.isEmpty()) return;
        // "m12AB" on the sidebar is "mini12AB" on the tab list.
        server = found.replaceFirst("^(?:mini|mega)", "m");
        Lobby was = LOBBIES.remove(server);
        if (was != null) lobby = was;
        LOBBIES.put(server, lobby);
        if (LOBBIES.size() > KEPT) LOBBIES.remove(LOBBIES.keySet().iterator().next());
    }

    // -- the five crystals ------------------------------------------------------------------

    enum Crystal { UNKNOWN, MISSING, FOUND, PLACED }

    private static List<String> readFrom;
    private static final Map<Place, Crystal> CRYSTALS = new HashMap<>();
    private static final List<String> GEMS = List.of("Amethyst", "Jade", "Amber", "Sapphire", "Topaz");

    /** What chat said about each crystal, for while the widget is off. */
    private static final Map<Place, Crystal> HEARD = new EnumMap<>(Place.class);

    static void heard(Place p, Crystal c) { HEARD.put(p, c); }

    /** The place whose crystal has this name, as in "Amber Crystal". */
    static Place gem(String name) {
        for (int i = 0; i < GEMS.size(); i++) if (name.startsWith(GEMS.get(i))) return Place.values()[i];
        return null;
    }

    static String gem(Place p) { return GEMS.get(p.ordinal()); }

    /** What the tab list's Crystals widget says, if it is on, or else what chat did. */
    static Crystal crystal(Place p) {
        if (readFrom != SkyBlock.tab()) {
            readFrom = SkyBlock.tab();
            CRYSTALS.clear();
            for (String line : SkyBlock.widget("Crystals:")) for (int i = 0; i < GEMS.size(); i++)
                if (line.startsWith(GEMS.get(i) + ":")) CRYSTALS.put(Place.values()[i], line.contains("Not Found") ? Crystal.MISSING
                        : line.contains("Not Placed") || line.contains("Found") ? Crystal.FOUND : line.contains("Placed") ? Crystal.PLACED : Crystal.UNKNOWN);
        }
        return CRYSTALS.getOrDefault(p, HEARD.getOrDefault(p, Crystal.UNKNOWN));
    }

    // -- by hand ----------------------------------------------------------------------------

    static String mark(String name) {
        Minecraft mc = Minecraft.getInstance();
        Place p = titled(name);
        if (p == null) return "There is no place called " + name + ".";
        if (!here || mc.player == null) return "You can only mark places in the Crystal Hollows.";
        lobby.found(p, mc.player.getX(), mc.player.getY(), mc.player.getZ(), Known.MARKED);
        return p.title + " is marked where you stand.";
    }

    static String forget(String name) {
        if (name.equalsIgnoreCase("all")) {
            lobby.spots.clear();
            return "Every place is off the map. Ones you can see come back.";
        }
        Place p = titled(name);
        if (p == null) return "There is no place called " + name + ".";
        return lobby.spots.remove(p) != null ? p.title + " is off the map." : p.title + " isn't on the map.";
    }

    private static Place titled(String name) {
        for (Place p : Place.values()) if (p.title.equalsIgnoreCase(name.trim())) return p;
        return called(name, true);
    }
}
