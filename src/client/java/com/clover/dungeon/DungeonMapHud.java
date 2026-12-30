package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.dungeon.DungeonRooms.Door;
import com.clover.dungeon.DungeonRooms.Gate;
import com.clover.dungeon.DungeonRooms.Info;
import com.clover.dungeon.DungeonRooms.Layout;
import com.clover.dungeon.DungeonRooms.Mark;
import com.clover.dungeon.DungeonRooms.Room;
import com.clover.dungeon.DungeonRooms.Type;
import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.level.saveddata.maps.MapDecoration;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The dungeon as a map on your screen, every part of which can be changed or left out. */
public final class DungeonMapHud {
    private DungeonMapHud() { }

    private static final String ID = "dungeon.map";
    private static final Pattern FLOOR = Pattern.compile("The Catacombs \\(([EFM]\\d?)\\)"),
            FOUND = Pattern.compile("Secrets Found: (\\d+)$"), CRYPTS = Pattern.compile("Crypts: (\\d+)"), DEATHS = Pattern.compile("Team Deaths: (\\d+)"),
            MATE = Pattern.compile("^\\[\\d+] (?:\\[[^]]+] )?(\\w{2,16}) .*\\((\\w+)[^)]*\\)$");
    private static final Identifier ARROW = Identifier.withDefaultNamespace("textures/map/decorations/player.png");
    private static final int GAP = 5, PAD = 7, HEAD = 9;
    private static final List<String> NAMES = List.of("Every room", "Rooms you found", "Off"), SECRETS = List.of("Found and total", "Total", "Off"),
            MARKS = List.of("Colour of the name", "Tick in the corner", "Both", "Off"), YOU = List.of("Head", "Arrow", "Off"), MATES = List.of("Head", "Dot", "Off"),
            TAGS = List.of("Always", "With a leap in hand", "Off");

    private static boolean enabled = true, unfound = true, inBoss = false, fit = true;
    private static boolean title = false, floor = false, score = true, secretCount = true, cryptCount = true, deathCount = true;
    private static boolean background = true, border = true, grid = false, doors = true, turn = false, ownTag = true;
    private static double backdrop = 65, unfoundDark = 45, round = 3, textSize = 100, gap = 100, headSize = 100;
    private static String names = NAMES.get(0), secrets = SECRETS.get(0), marks = MARKS.get(0), you = YOU.get(0), mates = MATES.get(0), tags = TAGS.get(0);
    private static int backColour = 0xFF14100F, borderColour = 0xFF6E6664, nameColour = 0xFFFFFFFF, clearedColour = 0xFFFFE27A, doneColour = 0xFF7DF08C, failedColour = 0xFFFF7070, statColour = 0xFFD9A3E8;
    private static int doorColour = 0xFF5A3316, witherColour = 0xFF101010, bloodDoorColour = 0xFFE02020;
    private static final Map<Type, Integer> COLOURS = new EnumMap<>(Map.of(Type.ENTRANCE, 0xFF148500, Type.NORMAL, 0xFF6B3A11, Type.RARE, 0xFFB8862B, Type.PUZZLE, 0xFF750085,
            Type.TRAP, 0xFFD87F33, Type.CHAMPION, 0xFFFEDF00, Type.FAIRY, 0xFFE000FF, Type.BLOOD, 0xFFE51414, Type.UNKNOWN, 0xFF4A4A4A));

    private static Setting colour(String label, String description, Type t) {
        return new Setting.Color(label, description, () -> COLOURS.get(t), v -> COLOURS.put(t, v));
    }

    public static Module module() {
        return new Module(ID, "Dungeon Map", "The whole dungeon with every room's name, before the run has started.", "Dungeons", () -> enabled, v -> enabled = v, List.of(
                Hud.position(),
                new Setting.Toggle("Rooms you haven't found", "Shows the dungeon as soon as it has loaded. Off shows only what is on your own map.", () -> unfound, v -> unfound = v),
                new Setting.Slider("Darken unfound rooms", "How much darker a room is until someone finds it.", 0, 80, 5, () -> unfoundDark, v -> unfoundDark = v, "%"),
                new Setting.Toggle("Fit to the dungeon", "No empty space around a small dungeon.", () -> fit, v -> fit = v),
                new Setting.Toggle("Show in the boss fight", "Keeps the map up once the boss starts.", () -> inBoss, v -> inBoss = v),
                new Setting.Section("Top and bottom", "The lines above and below the map."),
                new Setting.Toggle("Title", "\"Dungeon Map\" above the map.", () -> title, v -> title = v),
                new Setting.Toggle("Floor", "Which floor you are on, above the map.", () -> floor, v -> floor = v),
                new Setting.Toggle("Score", "What the run is worth, added up by Clover.", () -> score, v -> score = v),
                new Setting.Toggle("Secrets", "How many are found, of all in the rooms that are known.", () -> secretCount, v -> secretCount = v),
                new Setting.Toggle("Crypts", "How many are open.", () -> cryptCount, v -> cryptCount = v),
                new Setting.Toggle("Deaths", "How often someone died.", () -> deathCount, v -> deathCount = v),
                new Setting.Color("Number colour", "The numbers below the map.", () -> statColour, v -> statColour = v),
                new Setting.Section("Rooms", "What is written on a room, and how it looks."),
                new Setting.Choice("Room names", "Which rooms have their name on them.", NAMES, () -> names, v -> names = v),
                new Setting.Choice("Room secrets", "The number under the name.", SECRETS, () -> secrets, v -> secrets = v),
                new Setting.Choice("Cleared rooms", "How a room shows that it is cleared, or done with all its secrets.", MARKS, () -> marks, v -> marks = v),
                new Setting.Slider("Text size", "The largest a name gets. It is made smaller where it doesn't fit.", 40, 200, 10, () -> textSize, v -> textSize = v, "%"),
                new Setting.Slider("Rounded corners", "How round the rooms are.", 0, 10, 1, () -> round, v -> round = v, ""),
                new Setting.Slider("Space between rooms", "How far the rooms are apart.", 40, 200, 20, () -> gap, v -> gap = v, "%"),
                new Setting.Toggle("Doors", "The ways between rooms.", () -> doors, v -> doors = v),
                new Setting.Section("Players"),
                new Setting.Choice("You", "How you are shown.", YOU, () -> you, v -> you = v),
                new Setting.Choice("Teammates", "How your teammates are shown.", MATES, () -> mates, v -> mates = v),
                new Setting.Choice("Player names", "When a name is under a player.", TAGS, () -> tags, v -> tags = v),
                new Setting.Toggle("Your own name", "Also puts your name under you.", () -> ownTag, v -> ownTag = v),
                new Setting.Toggle("Heads turn", "Heads point where the player looks.", () -> turn, v -> turn = v),
                new Setting.Slider("Player size", "How large heads and arrows are.", 50, 200, 10, () -> headSize, v -> headSize = v, "%"),
                new Setting.Section("Background"),
                new Setting.Toggle("Background", "The panel behind the map.", () -> background, v -> background = v),
                new Setting.Slider("Background strength", "How much of the game it covers.", 5, 100, 5, () -> backdrop, v -> backdrop = v, "%"),
                new Setting.Color("Background colour", "The panel behind the map.", () -> backColour, v -> backColour = v),
                new Setting.Toggle("Border", "The line around the map.", () -> border, v -> border = v),
                new Setting.Color("Border colour", "The line around the map.", () -> borderColour, v -> borderColour = v),
                new Setting.Toggle("Grid", "Thin lines between the cells.", () -> grid, v -> grid = v),
                new Setting.Section("Text colours"),
                new Setting.Color("Name colour", "Rooms that aren't cleared.", () -> nameColour, v -> nameColour = v),
                new Setting.Color("Cleared colour", "Rooms that are cleared, with secrets left.", () -> clearedColour, v -> clearedColour = v),
                new Setting.Color("Done colour", "Rooms with nothing left.", () -> doneColour, v -> doneColour = v),
                new Setting.Color("Failed colour", "Failed puzzles.", () -> failedColour, v -> failedColour = v),
                new Setting.Section("Room colours"),
                colour("Normal rooms", "Most rooms.", Type.NORMAL), colour("Rare rooms", "Rooms that don't come often.", Type.RARE), colour("Puzzles", "Puzzle rooms.", Type.PUZZLE),
                colour("Trap", "The trap room.", Type.TRAP), colour("Miniboss", "The champion's room.", Type.CHAMPION), colour("Fairy Room", "The fairy's room.", Type.FAIRY),
                colour("Blood Room", "The Watcher's room.", Type.BLOOD), colour("Entrance", "Where you start.", Type.ENTRANCE), colour("Unknown rooms", "Rooms that can't be told yet.", Type.UNKNOWN),
                new Setting.Section("Door colours"),
                new Setting.Color("Doors colour", "Open ways and normal doors.", () -> doorColour, v -> doorColour = v),
                new Setting.Color("Wither doors", "Wither doors that are shut.", () -> witherColour, v -> witherColour = v),
                new Setting.Color("Blood door", "The door of the Blood Room.", () -> bloodDoorColour, v -> bloodDoorColour = v),
                new Setting.Note("How it works", () -> "Each room is recognised by its blocks once your game has loaded them, so far rooms can fill in while you walk. "
                        + "Showing rooms before they are found is something Hypixel may not allow. Turn off \"Rooms you haven't found\" to stay with what your own map shows.")));
    }

    public static void init() {
        DungeonRooms.init();
        Hud.add(ID, "Dungeon Map", .01f, .02f, () -> enabled && DungeonRooms.inside() && (inBoss || !DungeonRooms.boss()) && !DungeonRooms.layout().rooms().isEmpty(), DungeonMapHud::draw);
    }

    // -- what is on it ----------------------------------------------------------------------

    /** Someone on the map, in cells from its corner. */
    private record Dot(String name, double x, double z, float yaw, PlayerSkin skin, boolean me) { }

    private static String find(List<String> lines, Pattern p, String or) {
        for (String l : lines) {
            Matcher m = p.matcher(l);
            if (m.find()) return m.group(1);
        }
        return or;
    }

    private static double cells(double block) { return (block + 200) / DungeonGrid.ROOM; }

    private static final Map<String, PlayerSkin> SKINS = new HashMap<>();
    private static Object skinsOf;

    private static List<Dot> players(Minecraft mc) {
        if (skinsOf != mc.level) {
            skinsOf = mc.level;
            SKINS.clear();
        }
        List<Dot> out = new ArrayList<>();
        float part = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        String mine = mc.player.getGameProfile().name();
        if (!mates.equals("Off")) {
            // The map has a mark for everyone alive but you, in the order of the tab list.
            List<MapDecoration> marks = DungeonMap.others(mc);
            DungeonGrid map = DungeonMap.grid(mc);
            int next = 0;
            for (String line : SkyBlock.tab()) {
                Matcher m = MATE.matcher(line.trim());
                if (!m.matches() || m.group(1).equals(mine) || m.group(2).equals("DEAD") || m.group(2).equals("EMPTY")) continue;
                String name = m.group(1);
                MapDecoration at = next < marks.size() ? marks.get(next) : null;
                next++;
                Player p = null;
                for (Player q : mc.level.players()) if (q.getGameProfile().name().equals(name)) p = q;
                if (p != null) {
                    SKINS.put(name, p instanceof net.minecraft.client.player.AbstractClientPlayer c ? c.getSkin() : null);
                    var v = p.getPosition(part);
                    out.add(new Dot(name, cells(v.x), cells(v.z), p.getYRot(part), SKINS.get(name), false));
                } else if (at != null && map != null) {
                    double step = map.size() + 4;
                    if (!SKINS.containsKey(name) && mc.getConnection() != null) {
                        var info = mc.getConnection().getPlayerInfo(name);
                        if (info != null) SKINS.put(name, info.getSkin());
                    }
                    out.add(new Dot(name, (at.x() / 2.0 + 64 - map.offX()) / step + map.dx() + 6, (at.y() / 2.0 + 64 - map.offZ()) / step + map.dz() + 6, at.rot() * 22.5f, SKINS.get(name), false));
                }
            }
        }
        if (!you.equals("Off")) {
            var v = mc.player.getPosition(part);
            out.add(new Dot(mine, cells(v.x), cells(v.z), mc.player.getYRot(part), mc.player.getSkin(), true));
        }
        return out;
    }

    // -- a dungeon to place it with ---------------------------------------------------------

    private static final class Sample {
        static final Layout LAYOUT;
        static {
            List<Room> r = new ArrayList<>();
            r.add(room("Fairy", null, Mark.DONE, true, 0, 0));
            r.add(room("Atlas", null, Mark.CLEARED, true, 1, 0, 2, 0));
            r.add(room("Three Weirdos", null, Mark.NONE, false, 3, 0));
            r.add(room("Diagonal", null, Mark.DONE, true, 0, 1, 0, 2, 0, 3));
            r.add(room("Grand Library", null, Mark.NONE, true, 1, 1, 1, 2));
            r.add(room("Basement", null, Mark.NONE, false, 2, 1));
            r.add(room("Scaffolding", null, Mark.NONE, false, 3, 1));
            r.add(room("Dino Site", null, Mark.NONE, false, 2, 2, 3, 2, 3, 3));
            r.add(room("Entrance", Type.ENTRANCE, Mark.NONE, true, 1, 3));
            r.add(room("Default", null, Mark.CLEARED, true, 2, 3));
            List<Door> d = new ArrayList<>();
            int[][] ways = {{0, 0, 1}, {0, 0, 0}, {3, 0, 0}, {1, 0, 0}, {1, 2, 1}, {2, 1, 0}, {1, 2, 0}, {1, 3, 1}, {2, 0, 0}};
            Layout l = new Layout(r, d);
            for (int[] w : ways) d.add(new Door(w[0], w[1], w[2] == 1, w[0] == 1 && w[1] == 0 ? Gate.WITHER : Gate.OPEN, l.at(w[0], w[1]), l.at(w[0] + w[2], w[1] + 1 - w[2])));
            LAYOUT = l;
        }

        private static Room room(String name, Type type, Mark mark, boolean seen, int... cells) {
            Room r = new Room();
            r.info = type != null ? new Info(name, type, 1, 0, 0) : DungeonRooms.named(name);
            r.type = r.info.type();
            r.mark = mark;
            r.seen = seen;
            for (int i = 0; i < cells.length; i += 2) r.cells.add(new int[]{cells[i], cells[i + 1]});
            return r;
        }
    }

    // -- drawing ----------------------------------------------------------------------------

    /** Screen pixels to a unit, with the size from Edit HUD. */
    private static float pixels() { return CloverFont.guiScale() * HudLayout.scale(ID); }

    /** Larger on a small GUI scale, where letters this size would have too few pixels to read. */
    private static int cell() { return CloverFont.guiScale() <= 2 ? 40 : 28; }

    private static int gap() { return (int) Math.max(1, Math.round(GAP * gap / 100)); }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        Minecraft mc = Minecraft.getInstance();
        Layout all = sample && DungeonRooms.layout().rooms().isEmpty() ? Sample.LAYOUT : DungeonRooms.layout();
        boolean made = all == Sample.LAYOUT;
        int left = 0, top = 0, right = DungeonRooms.SIDE - 1, bottom = right;
        if (fit) {
            left = top = DungeonRooms.SIDE;
            right = bottom = -1;
            for (Room r : all.rooms()) if (unfound || r.seen) for (int[] c : r.cells) {
                left = Math.min(left, c[0]);
                top = Math.min(top, c[1]);
                right = Math.max(right, c[0]);
                bottom = Math.max(bottom, c[1]);
            }
            if (right < 0) left = top = right = bottom = 0;
        }
        int step = cell() + gap(), w = (right - left + 1) * step - gap() + PAD * 2, h = (bottom - top + 1) * step - gap() + PAD * 2;
        List<String[]> stats = stats(made, all);
        boolean head = title || floor;
        // Room for the numbers, however small the dungeon is.
        int whole = Math.max(w, Math.max(stats.size() * 38, head ? 96 : 0)), up = head ? 20 : 0, down = stats.isEmpty() ? 0 : 24;
        int[] size = {whole, up + h + down};
        if (g == null) return size;

        int back = Draw.alpha(Setting.Color.live(backColour), (float) backdrop / 100);
        if (background) Draw.roundedRect(g, x, y, whole, size[1], 5, back);
        font = CloverFont.get();
        if (head) header(g, font, made, x + PAD, y);
        int mx = x + (whole - w) / 2, my = y + up;
        if (border) Draw.roundedRing(g, x + 1, my + 1, whole - 2, h - 2, 5, Draw.alpha(Setting.Color.live(borderColour), .8f));
        int ox = mx + PAD, oy = my + PAD;
        if (grid) {
            int line = Draw.alpha(0xFFFFFFFF, .06f);
            for (int i = left + 1; i <= right; i++) Draw.rect(g, ox + (i - left) * step - gap() / 2 - 1, my + 3, 1, h - 6, line);
            for (int i = top + 1; i <= bottom; i++) Draw.rect(g, x + 3, oy + (i - top) * step - gap() / 2 - 1, whole - 6, 1, line);
        }
        if (doors) for (Door d : all.doors()) if (unfound || d.a().seen || d.b().seen) door(g, d, ox + (d.x() - left) * step, oy + (d.z() - top) * step);
        for (Room r : all.rooms()) if (unfound || r.seen) shape(g, r, ox - left * step, oy - top * step, step);
        for (Room r : all.rooms()) if (unfound || r.seen) label(g, r, ox - left * step, oy - top * step, step);

        List<Dot> dots = made ? you.equals("Off") || mc.player == null ? List.of() : List.of(new Dot(mc.player.getGameProfile().name(), 1.5, 3.4, 180, mc.player.getSkin(), true)) : mc.player == null ? List.of() : players(mc);
        double each = (double) step;
        for (Dot d : dots) {
            double px = (d.x - left) * each, pz = (d.z - top) * each;
            // Someone in a part that isn't shown would stand outside of the map.
            if (px < -PAD || pz < -PAD || px > w - PAD || pz > h - PAD) continue;
            player(g, d, (float) (ox + px), (float) (oy + pz));
        }
        if (!stats.isEmpty()) footer(g, font, stats, x, y + up + h, whole);
        return size;
    }

    private static void header(GuiGraphicsExtractor g, Font font, boolean made, int x, int y) {
        if (floor) {
            String on = made ? "F1" : find(SkyBlock.sidebar(), FLOOR, "?");
            int w = font.width(on) + 8;
            Draw.roundedRect(g, x, y + 4, w, 13, 3, Draw.alpha(0xFFFFFFFF, .12f));
            Draw.text(g, font, on, x + 4, y + 7, Setting.Color.live(statColour));
            x += w + 5;
        }
        if (title) Draw.textBold(g, font, "Dungeon Map", x, y + 7, 0xFFFFFFFF);
    }

    /** What each number is called, and what it is. */
    private static List<String[]> stats(boolean made, Layout all) {
        String chosen = score + "|" + secretCount + "|" + cryptCount + "|" + deathCount + "|" + unfound + "|" + DungeonScore.total();
        if (made || SkyBlock.tab() != statsOf || all != statsIn || !chosen.equals(statsFor)) {
            statsOf = made ? null : SkyBlock.tab();
            statsIn = all;
            statsFor = chosen;
            stats = count(made, all);
        }
        return stats;
    }

    private static List<String[]> stats = List.of();
    private static List<String> statsOf;
    private static Layout statsIn;
    private static String statsFor = "";

    private static List<String[]> count(boolean made, Layout all) {
        List<String[]> out = new ArrayList<>();
        List<String> tab = SkyBlock.tab();
        if (score) out.add(new String[]{"Score", made ? "120" : String.valueOf(DungeonScore.total())});
        if (secretCount) {
            int total = 0;
            for (Room r : all.rooms()) if (unfound || r.seen) total += r.secrets();
            out.add(new String[]{"Secrets", (made ? "8" : find(tab, FOUND, "0")) + (unfound ? "/" + total : "")});
        }
        if (cryptCount) out.add(new String[]{"Crypts", made ? "2" : find(tab, CRYPTS, "0")});
        if (deathCount) out.add(new String[]{"Deaths", made ? "0" : find(tab, DEATHS, "0")});
        return out;
    }

    private static void footer(GuiGraphicsExtractor g, Font font, List<String[]> stats, int x, int y, int w) {
        int n = stats.size();
        for (int i = 0; i < n; i++) {
            int cx = x + w * (2 * i + 1) / (2 * n);
            Draw.textCentered(g, font, stats.get(i)[0], cx, y + 2, 0xFF9A928F);
            Draw.textCentered(g, font, stats.get(i)[1], cx, y + 12, Setting.Color.live(statColour));
        }
    }

    private static int shade(Room r, int colour) { return r.seen ? colour : Draw.lerp(colour, 0xFF000000, (float) unfoundDark / 100); }

    private static void door(GuiGraphicsExtractor g, Door d, int x, int y) {
        int wide = 9, off = (cell() - wide) / 2, gap = gap();
        int c = Setting.Color.live(d.gate() == Gate.WITHER ? witherColour : d.gate() == Gate.BLOOD ? bloodDoorColour : d.gate() == Gate.ENTRANCE ? COLOURS.get(Type.ENTRANCE) : doorColour);
        // Fades into the dark together with the rooms it is between, but a shut door stays easy to see.
        if (d.gate() == Gate.OPEN && !d.a().seen && !d.b().seen) c = shade(d.a(), c);
        if (d.right()) Draw.rect(g, x + cell(), y + off, gap, wide, c);
        else Draw.rect(g, x + off, y + cell(), wide, gap, c);
        if (d.gate() != Gate.WITHER) return;
        int rim = Draw.alpha(0xFFFFFFFF, .35f);
        if (d.right()) {
            Draw.rect(g, x + cell(), y + off - 1, gap, 1, rim);
            Draw.rect(g, x + cell(), y + off + wide, gap, 1, rim);
        } else {
            Draw.rect(g, x + off - 1, y + cell(), 1, gap, rim);
            Draw.rect(g, x + off + wide, y + cell(), 1, gap, rim);
        }
    }

    private static boolean has(Room r, int x, int z) {
        for (int[] c : r.cells) if (c[0] == x && c[1] == z) return true;
        return false;
    }

    /** Cell by cell with the gaps between, so that nothing is drawn twice and see-through styles stay even. */
    private static void shape(GuiGraphicsExtractor g, Room r, int ox, int oy, int step) {
        int c = shade(r, Setting.Color.live(COLOURS.get(r.type))), gap = step - cell();
        for (int[] at : r.cells) {
            int cx = at[0], cz = at[1], x = ox + cx * step, y = oy + cz * step;
            boolean e = has(r, cx + 1, cz), s = has(r, cx, cz + 1), w = has(r, cx - 1, cz), n = has(r, cx, cz - 1);
            Draw.roundedRect(g, x, y, cell(), cell(), (int) round, c, !w && !n, !e && !n, !w && !s, !e && !s);
            if (e) Draw.rect(g, x + cell(), y, gap, cell(), c);
            if (s) Draw.rect(g, x, y + cell(), cell(), gap, c);
            if (e && s && has(r, cx + 1, cz + 1)) Draw.rect(g, x + cell(), y + cell(), gap, gap, c);
        }
    }

    /** The largest upright box in a room: all of it, or the longer arm of one with a corner. {x, y, w, h} in cells. */
    private static int[] box(Room r) {
        int x0 = 9, z0 = 9, x1 = -1, z1 = -1;
        for (int[] c : r.cells) {
            x0 = Math.min(x0, c[0]);
            z0 = Math.min(z0, c[1]);
            x1 = Math.max(x1, c[0]);
            z1 = Math.max(z1, c[1]);
        }
        int w = x1 - x0 + 1, h = z1 - z0 + 1;
        if (w * h == r.cells.size()) return new int[]{x0, z0, w, h};
        // Names are wide, so the row with the most cells.
        int[] best = {r.cells.get(0)[0], r.cells.get(0)[1], 1, 1};
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
            int n = 0;
            while (has(r, x + n, z)) n++;
            if (n > best[2]) best = new int[]{x, z, n, 1};
        }
        return best;
    }

    private static void label(GuiGraphicsExtractor g, Room r, int ox, int oy, int step) {
        boolean dyed = marks.equals(MARKS.get(0)) || marks.equals(MARKS.get(2)), ticked = marks.equals(MARKS.get(1)) || marks.equals(MARKS.get(2));
        int[] b = box(r);
        int x = ox + b[0] * step, y = oy + b[1] * step, w = b[2] * step - (step - cell()), h = b[3] * step - (step - cell());
        int marked = r.mark == Mark.DONE ? doneColour : r.mark == Mark.CLEARED ? clearedColour : r.mark == Mark.FAILED ? failedColour : nameColour;
        String name = names.equals(NAMES.get(2)) || names.equals(NAMES.get(1)) && !r.seen ? "" : r.name();
        String under = "";
        if (r.secrets() > 0 && !secrets.equals(SECRETS.get(2)) && !(names.equals(NAMES.get(1)) && !r.seen)) {
            int found = DungeonRooms.found(r);
            under = secrets.equals(SECRETS.get(1)) || found < 0 ? "" + r.secrets() : found + "/" + r.secrets();
        }
        if (r.info == null && r.type == Type.UNKNOWN) name = "?";
        if (ticked && r.mark != Mark.NONE) {
            int c = Setting.Color.live(marked);
            if (r.mark == Mark.FAILED) Draw.cross(g, x + w - 5, y + 5, c);
            else Draw.check(g, x + w - 9, y + 3, c);
        }
        if (name.isEmpty() && under.isEmpty()) return;
        write(g, name, under, x, y, w, h, Setting.Color.live(dyed ? marked : nameColour), r.seen);
    }

    private record Lines(List<net.minecraft.util.FormattedCharSequence> lines, float[] widths, int pixels) {
        static Lines of(List<String> lines, Font f, int pixels) {
            float[] widths = new float[lines.size()];
            for (int i = 0; i < widths.length; i++) widths[i] = f.width(lines.get(i));
            return new Lines(lines.stream().map(Draw::ordered).toList(), widths, pixels);
        }
    }
    private record Fit(String letters, String name, String under, int w, int h, int most, int gap, float pixels) { }
    private static final Map<Fit, Lines> FITTED = new HashMap<>();

    /** Words over as many lines as makes them largest. Letters are only smooth at whole screen pixels, so only those sizes are used. */
    private static Lines fitted(String name, String under, int w, int h, int most) {
        Fit key = new Fit(com.clover.ui.TextAreas.key(CloverFont.get()), name, under, w, h, most, gap(), pixels());
        Lines l = FITTED.get(key);
        if (l == null) {
            if (FITTED.size() > 400) FITTED.clear();
            FITTED.put(key, l = fit(name, under, w, h, most));
        }
        return l;
    }

    private static Lines fit(String name, String under, int w, int h, int most) {
        float scale = pixels();
        // Below half of the game's size nobody can read it: then it may stand over the edge a little.
        int least = Math.min(most, Math.max(2, Math.round(scale / 2))), over = Math.max(2, gap() * 2 - 2);
        String[] words = name.isEmpty() ? new String[0] : name.split(" ");
        for (int px = most; ; px--) {
            Font f = CloverFont.at(px);
            int room = (int) ((w + over) * scale / px), deep = (int) ((h - 1) * scale / px);
            List<String> lines = new ArrayList<>();
            boolean fits = true;
            for (String word : words) {
                String last = lines.isEmpty() ? null : lines.getLast();
                if (last != null && f.width(last + " " + word) <= room) lines.set(lines.size() - 1, last + " " + word);
                else lines.add(word);
                fits &= f.width(word) <= room;
            }
            if (!under.isEmpty()) lines.add(under);
            if (px <= least || fits && lines.size() * 9 <= deep) {
                if (!fits) lines.replaceAll(l -> Draw.fit(f, l, room));
                return Lines.of(lines, f, px);
            }
        }
    }

    private static void write(GuiGraphicsExtractor g, String name, String under, int x, int y, int w, int h, int colour, boolean seen) {
        float scale = pixels();
        Lines l = fitted(name, under, w, h, Math.max(1, (int) Math.round(scale * textSize / 100)));
        float s = l.pixels / scale;
        Font f = CloverFont.at(l.pixels);
        var pose = g.pose();
        for (int i = 0; i < l.lines.size(); i++) {
            float tx = x + w / 2f - l.widths[i] * s / 2, ty = y + h / 2f + (i - l.lines.size() / 2f) * 9 * s + s;
            pose.pushMatrix();
            pose.translate(Math.round(tx * scale) / scale, Math.round(ty * scale) / scale);
            pose.scale(s, s);
            g.text(f, l.lines.get(i), 0, 0, Draw.faded(Draw.alpha(colour, seen ? 1f : .8f)), true);
            pose.popMatrix();
        }
    }

    private static void player(GuiGraphicsExtractor g, Dot d, float x, float y) {
        var pose = g.pose();
        float s = (float) headSize / 100;
        String as = d.me ? you : mates;
        boolean head = as.equals("Head") && d.skin != null;
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(s, s);
        pose.pushMatrix();
        if (head) {
            if (turn) pose.rotate((float) Math.toRadians(d.yaw + 180));
            Draw.rect(g, -HEAD / 2 - 1, -HEAD / 2 - 1, HEAD + 1, HEAD + 1, d.me ? 0xFFFFFFFF : 0xFF101010);
            PlayerFaceExtractor.extractRenderState(g, d.skin, -HEAD / 2, -HEAD / 2, HEAD - 1, Draw.faded(0xFFFFFFFF));
        } else if (as.equals("Arrow")) {
            pose.rotate((float) Math.toRadians(d.yaw + 180));
            g.blit(RenderPipelines.GUI_TEXTURED, ARROW, -5, -5, 0f, 0f, 10, 10, 8, 8, 8, 8, Draw.faded(0xFFFFFFFF));
        } else {
            Draw.roundedRect(g, -4, -4, 8, 8, 4, 0xFF101010);
            Draw.roundedRect(g, -3, -3, 6, 6, 3, d.me ? 0xFFFFFFFF : Theme.accent());
        }
        pose.popMatrix();
        Minecraft mc = Minecraft.getInstance();
        boolean leap = mc.player != null && Text.plain(mc.player.getMainHandItem().getHoverName()).contains("Leap");
        if ((!d.me || ownTag) && (tags.equals(TAGS.get(0)) || tags.equals(TAGS.get(1)) && leap)) {
            float scale = pixels();
            int px = Math.max(1, Math.round(scale * .7f));
            float small = px / scale / s;
            Font f = CloverFont.at(px);
            pose.translate(0, 6);
            pose.scale(small, small);
            int w = f.width(d.name);
            Draw.roundedRect(g, -w / 2 - 3, 0, w + 6, 11, 3, Draw.alpha(0xFF000000, .8f));
            g.text(f, d.name, -w / 2, 2, Draw.faded(0xFFFFFFFF), false);
        }
        pose.popMatrix();
    }
}
