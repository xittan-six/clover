package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.mining.HollowsPlaces.Crystal;
import com.clover.mining.HollowsPlaces.Known;
import com.clover.mining.HollowsPlaces.Lobby;
import com.clover.mining.HollowsPlaces.Place;
import com.clover.mining.HollowsPlaces.Spot;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;

/** The Crystal Hollows as a plain map in flat colours, with the places you know of in this lobby. The icons are made by tools/make_hollows.py. */
public final class HollowsMap {
    private HollowsMap() { }

    static final int ARROW = 5;
    private static final String ID = "mining.hollowsMap";
    private static final Identifier ICONS = Identifier.fromNamespaceAndPath("clover", "textures/gui/hollows/icons.png");
    private static final int CELL = 64, HEAD = 8, TOP = 17, FOOT = 36;
    private static final List<String> NAMES = List.of("All", "Crystal places", "Off"), YOU = List.of("Arrow", "Head", "Off");

    private static boolean enabled = true, top = true, foot = true, zones = true, heard = true, magma = true;
    private static double dark = 25, strength = 100, markers = 100, panel = 75;
    private static String names = NAMES.get(0), you = YOU.get(0);

    public static Module module() {
        return new Module(ID, "Crystal Hollows Map", "A map of the Crystal Hollows that fills with the places you find.", "Mining", () -> enabled, v -> enabled = v, List.of(
                Hud.position(),
                new Setting.Section("Places", "What is marked on the map."),
                new Setting.Choice("Place names", "Which places have their name under them.", NAMES, () -> names, v -> names = v),
                new Setting.Toggle("Places from chat", "Marks a place, with a ?, when someone writes its name and coordinates.", () -> heard, v -> heard = HollowsPlaces.chat = v),
                new Setting.Slider("Marker size", "How large the markers are, and you.", 60, 180, 10, () -> markers, v -> markers = v, "%"),
                new Setting.Choice("You", "How you are shown.", YOU, () -> you, v -> you = v),
                new Setting.Section("Look"),
                new Setting.Toggle("Top line", "Where you are and your coordinates.", () -> top, v -> top = v),
                new Setting.Toggle("Crystal row", "The five crystal places below the map, and how far they are.", () -> foot, v -> foot = v),
                new Setting.Toggle("Zone names", "The name of each zone on the map.", () -> zones, v -> zones = v),
                new Setting.Toggle("Magma Fields map", "Changes to a map of lava while you are in Magma Fields.", () -> magma, v -> magma = v),
                new Setting.Slider("Darken where you haven't been", "How much darker the parts are that you haven't been to in this lobby.", 0, 85, 5, () -> dark, v -> dark = v, "%"),
                new Setting.Slider("Map strength", "How much of the game the map covers.", 20, 100, 5, () -> strength, v -> strength = v, "%"),
                new Setting.Slider("Background strength", "The panel behind the map.", 0, 100, 5, () -> panel, v -> panel = v, "%"),
                new Setting.Note("How places get on the map", () -> "The five zones and the Nucleus are always in the same spot. Hypixel puts every other place somewhere new in each lobby, so nobody can know them before they are found. "
                        + "Clover marks one when you walk in, when you see who lives there, or when someone writes it in chat, such as \"divan 620 110 330\". It is a guess until you have walked through it. "
                        + "/clover hollows mark and a name marks where you stand, and /clover hollows forget takes one off. Hypixel doesn't say maps like this are allowed, and its rules count minimaps as an advantage, so it is up to you.")));
    }

    public static void init() {
        HollowsPlaces.init();
        HollowsLoot.init();
        Hud.add(ID, "Crystal Hollows Map", .01f, .25f, () -> enabled && HollowsPlaces.here(), HollowsMap::draw);
    }

    /** "/clover hollows mark Fairy Grotto" and "/clover hollows forget all". */
    public static LiteralArgumentBuilder<FabricClientCommandSource> command() {
        return ClientCommands.literal("hollows").then(place("mark", false, HollowsPlaces::mark)).then(place("forget", true, HollowsPlaces::forget));
    }

    private static LiteralArgumentBuilder<FabricClientCommandSource> place(String verb, boolean all, UnaryOperator<String> run) {
        List<String> known = new ArrayList<>(Arrays.stream(Place.values()).map(p -> p.title).toList());
        if (all) known.add("all");
        return ClientCommands.literal(verb).then(ClientCommands.argument("place", StringArgumentType.greedyString())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(known, b)).executes(c -> {
                    c.getSource().sendFeedback(Component.literal(run.apply(StringArgumentType.getString(c, "place"))));
                    return 1;
                }));
    }

    // -- a lobby to place it with -----------------------------------------------------------

    private static Lobby sample;

    private static Lobby sample() {
        if (sample == null) {
            sample = new Lobby();
            sample.found(Place.TEMPLE, 330, 100, 300, Known.INSIDE);
            sample.found(Place.DIVAN, 680, 110, 340, Known.INSIDE);
            sample.found(Place.QUEEN, 300, 130, 690, Known.CHAT);
            sample.found(Place.KHAZAD, 590, 45, 620, Known.SEEN);
            sample.found(Place.GROTTO, 760, 90, 560, Known.INSIDE);
            sample.found(Place.KING, 400, 120, 600, Known.SEEN);
            Arrays.fill(sample.unseen[0], 0);
        }
        return sample;
    }

    // -- drawing ----------------------------------------------------------------------------

    /** Jungle, Mithril Deposits, Goblin Holdout and Precursor Remnants, as they lie. */
    private static final int[] GROUND = {0xFF2F6A2B, 0xFF1E5B5E, 0xFF9A5A1C, 0xFF3A5480};
    private static final int NUCLEUS = 0xFF9A45C8, LAVA = 0xFF9C3410, HEART = 0xFFD9661A, EDGE = 0xFF140E1F, PANEL = 0xFF1B1428, RIM = 0xFF5B4880;

    /** Blocks to a place on the map that lines up with the screen's own units. */
    private static int line(double block, int side) { return (int) Math.round((block - HollowsPlaces.LOW) / (HollowsPlaces.HIGH + 1 - HollowsPlaces.LOW) * side); }

    private static void ground(GuiGraphicsExtractor g, int x, int y, int side, float deep, float alpha) {
        int half = line(HollowsPlaces.MIDDLE, side), from = line(465, side), to = line(562, side);
        for (int i = 0; i < 4; i++) {
            int left = i % 2 == 0 ? 0 : half, up = i < 2 ? 0 : half;
            Draw.rect(g, x + left, y + up, i % 2 == 0 ? half : side - half, i < 2 ? half : side - half, Draw.alpha(Draw.lerp(GROUND[i], LAVA, deep), alpha));
        }
        if (deep < 1) {
            int c = Draw.alpha(EDGE, alpha * (1 - deep));
            Draw.rect(g, x + half, y, 1, side, c);
            Draw.rect(g, x, y + half, side, 1, c);
        }
        Draw.rect(g, x + from - 1, y + from - 1, to - from + 2, to - from + 2, Draw.alpha(EDGE, alpha));
        Draw.rect(g, x + from, y + from, to - from, to - from, Draw.alpha(Draw.lerp(NUCLEUS, HEART, deep), alpha));
    }

    private static float pixels() { return CloverFont.guiScale() * HudLayout.scale(ID); }

    /** Larger on a small GUI scale, where it would have too few pixels. */
    private static int side() { return CloverFont.guiScale() <= 2 ? 200 : 150; }

    private static float below;
    private static long drawnAt;

    /** How far the map has changed over to Magma Fields. It takes a moment, and doesn't flicker on the edge. */
    private static float below(double y) {
        long now = System.currentTimeMillis();
        float by = Math.min(100, now - drawnAt) / 400f;
        drawnAt = now;
        boolean down = magma && y < (below > .5f ? HollowsPlaces.MAGMA + 1 : HollowsPlaces.MAGMA - 1);
        return below = Math.clamp(below + (down ? by : -by), 0, 1);
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        int side = side(), up = top ? TOP : 4, w = side + 8, h = up + side + (foot ? FOOT : 4);
        int[] size = {w, h};
        if (g == null) return size;
        Minecraft mc = Minecraft.getInstance();
        boolean made = sample && !HollowsPlaces.here();
        Lobby lobby = made ? sample() : HollowsPlaces.lobby();
        var at = mc.player == null ? null : mc.player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        double px = made || at == null ? 560 : at.x, py = made || at == null ? 100 : at.y, pz = made || at == null ? 430 : at.z;
        font = CloverFont.get();

        if (panel > 0) {
            Draw.rect(g, x, y, w, h, Draw.alpha(PANEL, (float) panel / 100));
            Draw.frame(g, x, y, w, h, Draw.alpha(RIM, (float) panel / 100));
        }
        if (top) header(g, font, made, x + 7, y, w - 14, px, py, pz);

        int mx = x + 4, my = y + up;
        float deep = below(py), full = (float) strength / 100;
        ground(g, mx, my, side, deep, full);
        if (dark > 0) fog(g, lobby, deep > .5f ? 1 : 0, mx, my, side);
        Draw.frame(g, mx, my, side, side, EDGE);
        if (zones && deep < 1) zoneNames(g, mx, my, side, 1 - deep);
        places(g, lobby, mx, my, side);
        if (!you.equals("Off")) you(g, mc, made, spot(px, mx, side), spot(pz, my, side));
        if (foot) crystals(g, font, lobby, made, mx, my + side + 3, side, px, py, pz);
        return size;
    }

    private static float spot(double block, int from, int side) {
        double t = (block - HollowsPlaces.LOW) / (HollowsPlaces.HIGH + 1 - HollowsPlaces.LOW);
        return from + (float) (Math.clamp(t, .03, .97) * side);
    }

    private static void header(GuiGraphicsExtractor g, Font font, boolean made, int x, int y, int w, double px, double py, double pz) {
        String on = made ? "Crystal Nucleus" : SkyBlock.place().isEmpty() ? HollowsPlaces.zone(px, py, pz) : SkyBlock.place();
        String where = (int) Math.floor(px) + " " + (int) Math.floor(py) + " " + (int) Math.floor(pz);
        int c = switch (HollowsPlaces.zone(px, py, pz)) {
            case "Jungle" -> 0xFFC98BFF;
            case "Mithril Deposits" -> 0xFF6FF0A4;
            case "Goblin Holdout" -> 0xFFFFB050;
            case "Precursor Remnants" -> 0xFF7CC4FF;
            case "Magma Fields" -> 0xFFFF9A4A;
            default -> 0xFFF0A8FF;
        };
        for (Place p : Place.values()) if (p.title.equals(on)) c = p.colour;
        float wide = wide(where, .8f);
        Draw.textBold(g, font, Draw.fitBold(font, on, (int) (w - wide - 4)), x, y + 5, c);
        words(g, where, x + w - wide / 2, y + 5.8f, .8f, 0xFFB9ADCF, true);
    }

    /** Squares over where you haven't been, drawn as one strip for each run of them. */
    private static void fog(GuiGraphicsExtractor g, Lobby lobby, int level, int x, int y, int side) {
        int n = HollowsPlaces.POINTS, c = Draw.alpha(0xFF08050E, (float) dark / 100);
        float[] unseen = lobby.unseen[level];
        for (int row = 0; row < n; row++) for (int col = 0; col < n; col++) {
            int from = col;
            while (col < n && unseen[row * n + col] > .5f) col++;
            int left = from * side / n, up = row * side / n;
            if (col > from) Draw.rect(g, x + left, y + up, col * side / n - left, (row + 1) * side / n - up, c);
        }
    }

    /** Words at whole screen pixels, with their middle at cx and the top at y. */
    private static void words(GuiGraphicsExtractor g, String s, float cx, float y, float size, int colour, boolean shadow) {
        float scale = pixels();
        int px = cut(size);
        Font f = CloverFont.at(px);
        float k = px / scale;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(Math.round((cx - f.width(s) * k / 2) * scale) / scale, Math.round(y * scale) / scale);
        pose.scale(k, k);
        g.text(f, Draw.ordered(s), 0, 0, Draw.faded(colour), shadow);
        pose.popMatrix();
    }

    /** At least two pixels to a unit, as nobody can read one. */
    private static int cut(float size) { return Math.max(2, Math.round(pixels() * size)); }

    private static float wide(String s, float size) {
        int px = cut(size);
        return CloverFont.at(px).width(s) * px / pixels();
    }

    private static final String[] ZONES = {"Jungle", "Mithril Deposits", "Goblin Holdout", "Precursor Remnants"};

    private static Box zone(String name, int i, int x, int y, int side) {
        float w = wide(name, .7f), h = 9 * cut(.7f) / pixels();
        return new Box(x + side * (i % 2 == 0 ? .265f : .735f) - w / 2, i < 2 ? y + side * .045f : y + side * .96f - h, w, h);
    }

    private static void zoneNames(GuiGraphicsExtractor g, int x, int y, int side, float alpha) {
        int[] c = {0xFFE9CCFF, 0xFFC4FFDC, 0xFFFFDFB0, 0xFFCBE6FF};
        String[] s = ZONES;
        for (int i = 0; i < 4; i++) {
            Box b = zone(s[i], i, x, y, side);
            words(g, s[i], b.x + b.w / 2, b.y, .7f, Draw.alpha(c[i], .85f * alpha), true);
        }
    }

    static void icon(GuiGraphicsExtractor g, int index, float cx, float cy, float size, float turn, float alpha) {
        int c = Draw.faded(Draw.alpha(0xFFFFFFFF, alpha));
        if (c >>> 24 == 0) return;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        if (turn != 0) pose.rotate((float) Math.toRadians(turn));
        pose.scale(size / 16, size / 16);
        g.blit(RenderPipelines.GUI_TEXTURED, ICONS, -8, -8, index % 4 * CELL, index / 4 * CELL, 16, 16, CELL, CELL, CELL * 4, CELL * 2, c);
        pose.popMatrix();
    }

    private record Box(float x, float y, float w, float h) {
        boolean hits(Box o) { return x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h; }
    }

    private static void places(GuiGraphicsExtractor g, Lobby lobby, int x, int y, int side) {
        float k = (float) markers / 100, text = .7f;
        List<Box> taken = new ArrayList<>();
        if (zones && below < 1) for (int i = 0; i < 4; i++) taken.add(zone(ZONES[i], i, x, y, side));
        // Every icon is down before any name, so that a name only has to keep clear of what is there.
        for (Place p : Place.values()) for (Spot s : lobby.of(p)) {
            float r = (p.crystal() ? 13 : 8) * k, cx = spot(s.x, x, side), cy = spot(s.z, y, side);
            taken.add(new Box(cx - r * .4f, cy - r * .4f, r * .8f, r * .8f));
        }
        for (int big = 0; big < 2; big++) for (Place p : Place.values()) if (p.crystal() == (big == 1)) for (Spot s : lobby.of(p))
            marker(g, p, spot(s.x, x, side), spot(s.z, y, side), k, s.how == Known.CHAT ? .8f : 1);
        if (names.equals(NAMES.get(2))) return;
        for (Place p : Place.values()) for (Spot s : lobby.of(p)) {
            if (!p.crystal() && names.equals(NAMES.get(1))) continue;
            String name = p.brief + (s.how == Known.CHAT ? "?" : "");
            float cx = spot(s.x, x, side), cy = spot(s.z, y, side), r = (p.crystal() ? 13 : 8) * k / 2, w = wide(name, text) + 4, h = 9 * cut(text) / pixels() + 1.5f;
            float[][] tries = {{cx - w / 2, cy + r}, {cx - w / 2, cy - r - h}, {cx + r, cy - h / 2}, {cx - r - w, cy - h / 2}};
            for (float[] t : tries) {
                Box b = new Box(Math.clamp(t[0], x + 4, x + side - 4 - w), t[1], w, h);
                if (b.y < y + 4 || b.y + h > y + side - 4 || taken.stream().anyMatch(b::hits)) continue;
                taken.add(b);
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(b.x, b.y);
                pose.scale(.25f, .25f);
                Draw.rect(g, 0, 0, Math.round(w * 4), Math.round(h * 4), Draw.alpha(0xFF0E0918, .78f));
                pose.popMatrix();
                words(g, name, b.x + w / 2, b.y + 1.1f, text, p.colour, false);
                break;
            }
        }
    }

    /** A crystal's place has its gem, and every other one a square in its colour. */
    private static void marker(GuiGraphicsExtractor g, Place p, float cx, float cy, float k, float alpha) {
        if (p.crystal()) {
            icon(g, p.ordinal(), cx, cy, 13 * k, 0, alpha);
            return;
        }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.scale(k / 2, k / 2);
        Draw.rect(g, -7, -7, 14, 14, Draw.alpha(EDGE, alpha));
        Draw.rect(g, -5, -5, 10, 10, Draw.alpha(p.colour, alpha));
        pose.popMatrix();
    }

    private static void you(GuiGraphicsExtractor g, Minecraft mc, boolean made, float x, float y) {
        if (mc.player == null) return;
        float k = (float) markers / 100, yaw = made ? 160 : mc.player.getYRot(mc.getDeltaTracker().getGameTimeDeltaPartialTick(true));
        if (you.equals("Arrow")) {
            icon(g, ARROW, x, y, 13 * k, yaw + 180, 1);
            return;
        }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(k, k);
        Draw.rect(g, -HEAD / 2 - 1, -HEAD / 2 - 1, HEAD + 2, HEAD + 2, 0xFFFFFFFF);
        PlayerFaceExtractor.extractRenderState(g, mc.player.getSkin(), -HEAD / 2, -HEAD / 2, HEAD, Draw.faded(0xFFFFFFFF));
        pose.popMatrix();
    }

    private static void crystals(GuiGraphicsExtractor g, Font font, Lobby lobby, boolean made, int x, int y, int side, double px, double py, double pz) {
        for (int i = 0; i < 5; i++) {
            Place p = Place.values()[i];
            Spot s = lobby.of(p).isEmpty() ? null : lobby.of(p).getFirst();
            float cx = x + side * (i + .5f) / 5;
            icon(g, i, cx, y + 6, 13, 0, s == null ? .38f : 1);
            Crystal c = made ? i == 0 ? Crystal.PLACED : Crystal.UNKNOWN : HollowsPlaces.crystal(p);
            if (c == Crystal.PLACED || c == Crystal.FOUND) {
                // A filled square once it is in the Nucleus, an open one while you still carry it.
                int bx = Math.round(cx) + 3, by = y - 1;
                Draw.rect(g, bx, by, 9, 9, c == Crystal.PLACED ? 0xFF2E9E55 : EDGE);
                Draw.frame(g, bx, by, 9, 9, c == Crystal.PLACED ? 0xFFB6FFD0 : 0xFFFFD45A);
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(bx + 2, by + 2);
                pose.scale(.72f, .72f);
                Draw.check(g, 0, 0, c == Crystal.PLACED ? 0xFFFFFFFF : 0xFFFFD45A);
                pose.popMatrix();
            }
            words(g, p.brief, cx, y + 13, .8f, s == null ? 0xFF8A80A0 : p.colour, true);
            if (s == null) {
                words(g, "?", cx, y + 22f, .8f, 0xFF8A80A0, true);
                continue;
            }
            String far = (int) Math.round(s.away(px, pz)) + "m" + (s.how == Known.CHAT ? "?" : "");
            double rise = s.y - py;
            boolean tilt = Math.abs(rise) > 15;
            words(g, far, cx - (tilt ? 3 : 0), y + 22f, .8f, 0xFFEDE6FA, true);
            if (tilt) {
                var pose = g.pose();
                pose.pushMatrix();
                pose.translate(cx - 3 + wide(far, .8f) / 2 + 1, y + 24);
                Draw.chevron(g, 3, 1, 0xFFFFD45A, rise > 0 ? 1 : 0);
                pose.popMatrix();
            }
        }
    }
}
