package com.clover.mining;

import com.clover.Text;
import com.clover.craft.Materials;
import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.TrackerHud;
import com.clover.mining.HollowsLoot.From;
import com.clover.mining.HollowsPlaces.Crystal;
import com.clover.mining.HollowsPlaces.Known;
import com.clover.mining.HollowsPlaces.Place;
import com.clover.mining.HollowsPlaces.Spot;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The five crystals: which you have, and what each one still takes. */
public final class CrystalTracker {
    private CrystalTracker() { }

    private static final String ID = "mining.crystals";
    private static final Pattern PLACED = Pattern.compile("^✦ You placed the (\\w+) Crystal!$"), FOUND = Pattern.compile("^\\W*(\\w+) Crystal\\b.*"),
            RETURNED = Pattern.compile("^\\[NPC] Keeper of \\w+: Excellent! You have returned the (Scavenged .+?) to it'?s .*"),
            PART = Pattern.compile("^\\[NPC] Professor Robot: Thanks for bringing me the (.+?)!.*");
    /** What the robot needs, and what the HUD calls it. */
    private static final Map<String, String> PARTS = new LinkedHashMap<>();
    /** What the Keepers want back, and who wants it. */
    private static final Map<String, String> TOOLS = new LinkedHashMap<>();
    private static final List<String> EGGS = List.of("GOBLIN_EGG", "GOBLIN_EGG_GREEN", "GOBLIN_EGG_YELLOW", "GOBLIN_EGG_RED", "GOBLIN_EGG_BLUE");
    private static final String KEY = "JUNGLE_KEY", APPARATUS = "PRECURSOR_APPARATUS";

    static {
        PARTS.put("ELECTRON_TRANSMITTER", "Electron Transmitter");
        PARTS.put("FTX_3070", "FTX 3070");
        PARTS.put("ROBOTRON_REFLECTOR", "Robotron Reflector");
        PARTS.put("SUPERLITE_MOTOR", "Superlite Motor");
        PARTS.put("CONTROL_SWITCH", "Control Switch");
        PARTS.put("SYNTHETIC_HEART", "Synthetic Heart");
        TOOLS.put("Scavenged Lapis Sword", "Lapis Sword");
        TOOLS.put("Scavenged Golden Hammer", "Golden Hammer");
        TOOLS.put("Scavenged Diamond Axe", "Diamond Axe");
        TOOLS.put("Scavenged Emerald Hammer", "Emerald Hammer");
    }

    private static final long SCENT = 20 * 60_000, KEPT = 3_000;
    private static final int GREY = 0xFF9A93AC, CARRIED = 0xFFFFD45A;

    private static boolean enabled = true, next = true, hide, far = true, warn = true;

    private static final Set<String> parts = new LinkedHashSet<>(), tools = new LinkedHashSet<>();
    private static boolean temple, robot, divan;
    private static long scentUntil, foundAt;
    private static boolean warned;

    public static Module module() {
        return new Module(ID, "Crystal Tracker", "The five crystals, and what to do next for each.", "Mining", () -> enabled, v -> enabled = v, List.of(
                new Setting.Toggle("What to do next", "A line below each crystal with what it still takes, like the robot parts you are missing.", () -> next, v -> next = v),
                new Setting.Toggle("How far", "The distance to where the crystal is, once that place is on the map.", () -> far, v -> far = v),
                new Setting.Toggle("Hide placed crystals", "Only shows the ones you still need.", () -> hide, v -> hide = v),
                new Setting.Toggle("King's Scent alert", "Tells you when King Yolkar's stench has a minute left, and when it is gone.", () -> warn, v -> warn = v),
                new Setting.Note("If a crystal says ?", () -> "Hypixel puts your crystals on the tab list. If they aren't there, type /tablist and turn on the Crystals widget for the Crystal Hollows. Without it Clover only knows what chat said since you started the game."),
                new Setting.Note("What it follows", () -> "It counts the key, eggs and parts you carry or have in your sacks, and what the Keepers, King Yolkar, Professor Robot and the Door Guardian say when you give them something."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Crystal Tracker", .375f, .1f, () -> enabled && HollowsPlaces.here(), CrystalTracker::draw);
        HollowsLoot.hear(line -> chat(line.trim()));
        HollowsLoot.onHaul(h -> {
            if (h.from() != From.NUCLEUS) return;
            for (int i = 0; i < 5; i++) HollowsPlaces.heard(Place.values()[i], Crystal.MISSING);
        });
        ClientTickEvents.END_CLIENT_TICK.register(CrystalTracker::tick);
    }

    // -- what you gave to whom -------------------------------------------------------------

    /** What you carried a moment ago, to tell which egg or part is gone. */
    private record Held(long at, Map<String, Long> of) { }

    private static final Deque<Held> before = new ArrayDeque<>();
    /** Something was given, and what it was shows once it has left your inventory. */
    private record Given(long at, List<String> any, String otherwise) { }

    private static final List<Given> given = new ArrayList<>();

    private static Map<String, Long> carried(Minecraft mc) {
        Map<String, Long> out = new HashMap<>();
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            var s = mc.player.getInventory().getItem(i);
            if (s.isEmpty()) continue;
            String id = Materials.id(s);
            if (EGGS.contains(id) || PARTS.containsKey(id)) out.merge(id, (long) s.getCount(), Long::sum);
        }
        return out;
    }

    private static void tick(Minecraft mc) {
        if (!HollowsPlaces.here() || mc.player == null) {
            before.clear();
            given.clear();
            return;
        }
        long now = System.currentTimeMillis();
        if (mc.player.tickCount % 4 == 0) {
            Map<String, Long> has = carried(mc);
            before.addLast(new Held(now, has));
            while (now - before.getFirst().at > KEPT) before.removeFirst();
            given.removeIf(g -> {
                if (now - g.at < 700) return false;
                String gone = g.otherwise;
                for (String id : g.any) if (before.stream().anyMatch(h -> h.of.getOrDefault(id, 0L) > has.getOrDefault(id, 0L))) gone = id;
                if (gone != null) NucleusProfit.spent(gone);
                return true;
            });
        }
        if (scentUntil > 0) {
            boolean wet = mc.player.isInWater();
            if (wet || now > scentUntil) {
                scentUntil = 0;
                if (enabled && warn && needed(Place.QUEEN)) Alerts.show("King's Scent is gone", wet ? "Water washed it off" : "Bring King Yolkar another egg", 0xFFFF6B5E);
            } else if (!warned && scentUntil - now < 60_000) {
                warned = true;
                if (enabled && warn && needed(Place.QUEEN)) Alerts.show("King's Scent", "One minute left", Place.QUEEN.colour);
            }
        }
        // Found, so what it took is done with.
        if (!needed(Place.TEMPLE)) temple = false;
        if (!needed(Place.CITY)) { robot = false; parts.clear(); }
        if (!needed(Place.DIVAN)) { divan = false; tools.clear(); }
    }

    static boolean scented() { return scentUntil > System.currentTimeMillis(); }

    private static boolean needed(Place p) {
        Crystal c = HollowsPlaces.crystal(p);
        return c != Crystal.FOUND && c != Crystal.PLACED;
    }

    private static void chat(String line) {
        long now = System.currentTimeMillis();
        Matcher m = PLACED.matcher(line);
        if (m.matches()) {
            Place p = HollowsPlaces.gem(m.group(1));
            if (p != null) HollowsPlaces.heard(p, Crystal.PLACED);
            return;
        }
        if (Text.player(line) && !line.startsWith("[NPC] ")) return;
        if (line.contains("CRYSTAL FOUND")) foundAt = now;
        else if (now - foundAt < 1000 && (m = FOUND.matcher(line)).matches()) {
            Place p = HollowsPlaces.gem(m.group(1));
            if (p != null) HollowsPlaces.heard(p, Crystal.FOUND);
        } else if (line.startsWith("[NPC] Kalhuiki Door Guardian: A Jungle Key!")) {
            temple = true;
            NucleusProfit.spent(KEY);
        } else if (line.startsWith("[NPC] King Yolkar: ")) {
            if (line.contains("These eggs will help me stomach my pain")) given.add(new Given(now, EGGS, EGGS.getFirst()));
            else if (line.contains("I'm covering you in my foul stench")) {
                scentUntil = now + SCENT;
                warned = false;
            }
        } else if (line.startsWith("[NPC] Professor Robot: ")) {
            if ((m = PART.matcher(line)).matches()) {
                for (Map.Entry<String, String> e : PARTS.entrySet()) if (e.getValue().equals(m.group(1)) && parts.add(e.getKey())) NucleusProfit.spent(e.getKey());
            } else if (line.contains("This will work just fine")) {
                NucleusProfit.spent(APPARATUS);
                robot = true;
            } else if (line.contains("You've brought me all of the components")) {
                // He doesn't name the last one.
                List<String> left = PARTS.keySet().stream().filter(id -> !parts.contains(id)).toList();
                given.add(new Given(now, left, left.size() == 1 ? left.getFirst() : null));
                parts.addAll(PARTS.keySet());
                robot = true;
            }
        } else if (line.startsWith("[NPC] Keeper of ")) {
            if ((m = RETURNED.matcher(line)).matches()) tools.add(m.group(1));
            if (line.contains("You found all of the items!")) divan = true;
        }
    }

    // -- what each one takes ---------------------------------------------------------------

    private static boolean have(String id) { return Materials.have(id) > 0; }

    private static boolean holding(String name) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return false;
        for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
            var s = mc.player.getInventory().getItem(i);
            if (!s.isEmpty() && Text.plain(s.getHoverName()).contains(name)) return true;
        }
        return false;
    }

    static String step(Place p, Crystal c) {
        if (c == Crystal.PLACED) return "";
        if (c == Crystal.FOUND) return "Place it in the Nucleus";
        return switch (p) {
            case TEMPLE -> temple ? "The temple is open, take the crystal" : have(KEY) ? "Give your key to the Door Guardian" : "Get a Jungle Key";
            case DIVAN -> {
                if (divan) yield "The crystal is out, take it";
                List<String> left = TOOLS.keySet().stream().filter(t -> !tools.contains(t)).toList();
                List<String> mine = left.stream().filter(CrystalTracker::holding).toList();
                if (!mine.isEmpty()) yield "Return the " + TOOLS.get(mine.getFirst());
                yield tools.isEmpty() ? "Find the 4 tools in the mine" : "Find the " + names(left.stream().map(TOOLS::get).toList());
            }
            case QUEEN -> scentUntil > 0 ? "King's Scent for " + Hud.time(scentUntil - System.currentTimeMillis()) : EGGS.stream().anyMatch(CrystalTracker::have) ? "Give King Yolkar a Goblin Egg" : "Get a Goblin Egg";
            case CITY -> {
                if (robot) yield "The robot is open, take the crystal";
                if (have(APPARATUS)) yield "Give the robot your Apparatus";
                List<String> left = PARTS.keySet().stream().filter(id -> !parts.contains(id) && !have(id)).map(PARTS::get).toList();
                yield left.isEmpty() ? "Give Professor Robot the parts" : left.size() == 6 ? "Get the 6 robot parts" : left.size() > 2 ? 6 - left.size() + " of 6 robot parts" : "Needs " + names(left);
            }
            default -> "Beat Bal in Khazad-dûm";
        };
    }

    private static String names(List<String> of) { return of.size() > 2 ? of.size() + " more tools" : String.join(" and ", of); }

    // -- on the screen ---------------------------------------------------------------------

    private record Line(Place p, Crystal c, String state, int colour, String step) { }

    private static List<Line> lines;
    private static long linesAt;

    private static List<Line> lines(boolean made) {
        List<Line> out = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 5; i++) {
            Place p = Place.values()[i];
            Crystal c = made ? List.of(Crystal.PLACED, Crystal.FOUND, Crystal.MISSING, Crystal.MISSING, Crystal.MISSING).get(i) : HollowsPlaces.crystal(p);
            if (hide && c == Crystal.PLACED) continue;
            String state = c == Crystal.PLACED ? "Placed" : c == Crystal.FOUND ? "Carried" : c == Crystal.MISSING ? "Missing" : "?";
            int colour = c == Crystal.PLACED ? Theme.pos() : c == Crystal.FOUND ? CARRIED : GREY;
            List<Spot> at = HollowsPlaces.lobby().of(p);
            if (far && !made && !at.isEmpty() && mc.player != null && c != Crystal.PLACED && c != Crystal.FOUND) {
                state = Math.round(at.getFirst().away(mc.player.getX(), mc.player.getZ())) + "m" + (at.getFirst().how == Known.CHAT ? "?" : "");
                colour = Theme.text();
            }
            out.add(new Line(p, c, state, colour, !next ? "" : made ? List.of("", "Place it in the Nucleus", "King's Scent for 14m 20s", "Needs Control Switch and FTX 3070", "Beat Bal in Khazad-dûm").get(i) : step(p, c)));
        }
        return out;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean made = sample && !HollowsPlaces.here();
        long now = System.currentTimeMillis();
        List<Line> of = lines;
        if (made) of = lines(true);
        else if (of == null || now - linesAt > 250 || now < linesAt) {
            linesAt = now;
            of = lines = lines(false);
        }
        int have = 0;
        for (int i = 0; i < 5; i++) if (made ? i < 1 : HollowsPlaces.crystal(Place.values()[i]) == Crystal.PLACED) have++;
        int pad = TrackerHud.PAD, left = 18, w = 130, h = pad * 2 + TrackerHud.HEADER_H;
        for (Line l : of) {
            w = Math.max(w, pad * 2 + left + Math.max(font.width(HollowsPlaces.gem(l.p)) + 12 + font.width(l.state), font.width(l.step)));
            h += l.step.isEmpty() ? 14 : 23;
        }
        if (g == null) return new int[]{w, h};
        Draw.text(g, font, "Crystals", x + pad, y + pad, Theme.accent());
        Draw.textRight(g, font, have + "/5 placed", x + w - pad, y + pad, have == 5 ? Theme.pos() : TrackerHud.labelColour());
        int ry = y + pad + TrackerHud.HEADER_H;
        for (Line l : of) {
            boolean two = !l.step.isEmpty();
            HollowsMap.icon(g, l.p.ordinal(), x + pad + 7, ry + (two ? 9.5f : 5), 15, 0, l.c == Crystal.PLACED || l.c == Crystal.FOUND ? 1 : .6f);
            Draw.text(g, font, HollowsPlaces.gem(l.p), x + pad + left, ry, l.p.colour);
            Draw.textRight(g, font, l.state, x + w - pad, ry, l.colour);
            if (two) Draw.text(g, font, l.step, x + pad + left, ry + 10, TrackerHud.labelColour());
            ry += two ? 23 : 14;
        }
        return new int[]{w, h};
    }
}
