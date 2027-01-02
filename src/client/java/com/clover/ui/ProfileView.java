package com.clover.ui;

import com.clover.PlayStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.resources.DefaultPlayerSkin;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The page the menu opens on: who you are, how much you have played, what is new, and how
 * Clover is set up. Every number is counted by {@link PlayStats} or read from the menu.
 */
final class ProfileView {
    enum Go { NONE, FEATURES, KEYBINDS, APPEARANCE, HUD }

    private static final int GAP = 6, PAD = 10, HERO_H = 50, TILE_H = 46, CHART_H = 136, FOOT_H = 132, ROW = 19;
    /** Narrower than this and the paired cards stack. */
    private static final int WIDE = 400;
    private static final int DAYS = 30;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH);

    private record Release(String version, String title, List<String> notes) { }
    private static final List<Release> RELEASES = List.of(
            new Release("v0.27.0", "Crystal Hollows", List.of(
                    "A map of the Crystal Hollows that fills with the places you find",
                    "Powder Chest Helper outlines the chests you dig up, marks their lock and counts your powder",
                    "Crystal Tracker shows the five crystals and what to do next for each",
                    "Nucleus Profit adds up your runs, less the key, egg and parts you hand in",
                    "Helpers for the Metal Detector and Wishing Compass, and a Worm Timer",
                    "They are all under Mining. Hypixel may not allow the map, the lock mark or the two finders",
                    "Toggle Sprint no longer says it is on while you move at walking speed")),
            new Release("v0.25.2", "A better Toggle Sprint", List.of(
                    "Toggle Sprint has its own place in the menu, under Movement, and can have a key of its own",
                    "Holding your sprint key always sprints. Only a quick tap switches it on or off")),
            new Release("v0.25.1", "Dungeon map fix", List.of(
                    "The dungeon map finds and marks rooms again in every run. After your first run it could still go by the map of the run before",
                    "Check marks are read wherever Hypixel puts them on a room")),
            new Release("v0.25.0", "Arachne profit and a movable Museum list", List.of(
                    "Arachne Profit adds up her loot and her Keepers', less the Callings and Crystals you place",
                    "It shows your profit per kill and per hour, for this session or for all time",
                    "Drag the Museum list by its title to put it anywhere on your screen",
                    "Drag an edge or a corner to resize it, and change the size of its text with Size",
                    "Double-click its title to put it back")),
            new Release("v0.24.0", "Dark Auction timer and a faster Clover", List.of(
                    "A timer for the next Dark Auction, with a warning 5 minutes before it and one when it opens",
                    "Dungeon score is now added up from the run itself: rooms, puzzles, deaths, secrets, time, crypts, the Mimic and more",
                    "Turn on Dungeon Score to see each part of it on your screen",
                    "Big text pops up when someone picks up a Wither Key or the Blood Key",
                    "The trail to a wither or blood door shows up right away, also before the door is on your map",
                    "Clover is lighter: less work for menus, the scoreboard, readouts and rarity colours, and much less when the game starts")),
            new Release("v0.23.0", "A dungeon map, and text your way", List.of(
                    "A dungeon map with every room's name, drawn as soon as the dungeon has loaded",
                    "Show or hide each part of it, and set its size, colours and names, under Dungeons, Dungeon Map",
                    "Pick up a Wither Key or the Blood Key and a trail on the floor leads you to its door",
                    "Text has its own tab: font, size, colour and more for chat, the scoreboard, tooltips, menus and 14 other areas",
                    "Every readout on your screen can have a look of its own too",
                    "/ask has a compact window you can drag, and keep small with the Compact button",
                    "Party Health starts at the top right now, so the map has the top left")),
            new Release("v0.22.1", "Your own 16x16 textures", List.of(
                    "A picture that is 16x16 already goes on an item exactly as it is, background, colours and all",
                    "So does one that was only made bigger")),
            new Release("v0.22.0", "Loadout keys", List.of(
                    "With /loadouts open, your hotbar keys put on the first nine loadouts of the page",
                    "They are the hotbar keys you set in Controls, and each loadout shows its key",
                    "Turn it off under Inventory, Loadout Keys")),
            new Release("v0.21.1", "Rotate, flip and room to read", List.of(
                    "Rotate and flip an item's texture in the customizer, under Texture",
                    "What's new scrolls, so every note shows in full",
                    "Scroll along the versions, or use the arrows, to read back to the very first one",
                    "The Rift tab has a rift of its own")),
            new Release("v0.21.0", "Messages, groups and the Blood Room", List.of(
                    "Type /messages to text friends who have Clover, alone or in groups of up to 16",
                    "New messages, pictures and GIFs pop up at the bottom right",
                    "Send a picture or GIF from a file, by dropping or pasting it, or with a link to a GIF",
                    "Only friends and players in your groups can write to you, and you can block anyone",
                    "A trail takes the shortest walk to the Blood Room once your dungeon score is 300",
                    "The block the Puzzler wants you to mine lights up in the Dwarven Mines",
                    "Auto Sell sells your list while /trades or /boostercookiemenu is open. It is off by default, because Hypixel can ban for it",
                    "Copy look and Paste look put one item's look on another in the customizer",
                    "Turn any picture into a 16x16 texture for an item",
                    "Ask answers from the SkyBlock wiki too, and /ask wiki Kuudra reads a page in the game")),
            new Release("v0.20.6", "Runes in first person", List.of(
                    "Your own runes no longer play in first person, only in third person",
                    "Own runes in first person, in the Customizer settings, brings them back")),
            new Release("v0.20.5", "Equipment in the Armor Display", List.of(
                    "Your necklace, cloak, belt and gloves show with your armor",
                    "Open Stats & Equipment once and Clover remembers them for that profile")),
            new Release("v0.20.4", "Talismans, Museum and Dwarven Mines", List.of(
                    "Type /talismans for the easiest ones to get, or open your Accessory Bag",
                    "The Museum menu lists what you're missing and what you can craft",
                    "Raffle tickets light up in the Dwarven Mines, and a timer shows the king",
                    "Ask Clover about drop chances, like how rare is a Judgement Core",
                    "Ironman, Stranded and Bingo profiles get answers without the Bazaar and Auction House",
                    "They list everything left to gather and where it comes from")),
            new Release("v0.20.3", "Page names and Minecraft particles", List.of(
                    "Rename ender chest pages and backpacks in the Storage Screen: click the pencil by a page's name",
                    "A button on the Runes tab makes every rune out of Minecraft's own particles")),
            new Release("v0.20.2", "Rune Apply button", List.of(
                    "Click a rune to try it, then press Apply to put it on",
                    "The rune an item has is marked On in the list")),
            new Release("v0.20.1", "Rune fixes", List.of(
                    "Runes show even when the game's Particles setting is Minimal or Decreased",
                    "Weapon runes play for ability kills on mobs that vanish as they die")),
            new Release("v0.20.0", "Ask Clover", List.of(
                    "Type /ask and a question, like how to get Glacial Scythe the fastest way",
                    "Ask what farming a crop makes in an hour with your own farming fortune")),
            new Release("v0.19.0", "Runes", List.of(
                    "Every SkyBlock rune in the customizer, on a new Runes tab with a live preview",
                    "Other Clover players see the runes on your armor and arrows")),
            new Release("v0.18.0", "Party health", List.of(
                    "Your dungeon teammates' health on your screen, under Dungeons",
                    "A warning when a teammate gets low")),
            new Release("v0.17.2", "Enchanted forms", List.of(
                    "The Enchanted button in the recipe browser shows the enchanted items a recipe takes",
                    "Your total items list follows the same button")),
            new Release("v0.17.1", "Total items", List.of(
                    "Starred recipes show one total of everything to collect, on screen and in your inventory",
                    "In Edit HUD, pull the recipe list's side to lay it out sideways, or its corner to resize it")),
            new Release("v0.17.0", "Recipes and Toggle Sprint", List.of(
                    "Look up any recipe with /clover recipes, and star items to see what you still need on screen",
                    "Armor Hex Codes: the color code of leather armor, right below its name",
                    "Toggle Sprint, under General: press your sprint key once to keep sprinting")),
            new Release("v0.16.0", "Nicknames and the Hypixel pack", List.of(
                    "Clover players see each other's nicknames, not only the colours",
                    "Hypixel Pack Off, under Visual, hides Hypixel's own texture pack")),
            new Release("v0.15.0", "Dyes for each piece", List.of(
                    "Pick a dye for each armor piece, or all of them, and press Apply",
                    "Dyes work on any armor, not only leather, and show over texture packs")),
            new Release("v0.14.1", "Shared looks", List.of(
                    "Other players with Clover see your items and name gradient, and you see theirs",
                    "Turn either off under Visual, Item Customizer")),
            new Release("v0.14.0", "The customizer", List.of(
                    "Restyle any item: colours, gradient dyes, glint, trims, skins and painted textures",
                    "A moving gradient for your name in chat, tab and over your head",
                    "Every Hypixel skin, listed on the item it was made for")),
            new Release("v0.13.0", "Rift helpers", List.of(
                    "Every step says the fastest way to do it, on screen and in chat",
                    "Boxes around the mobs and NPCs a step needs, while you can see them",
                    "A page for all 52 Enigma Souls, with every move for each")),
            new Release("v0.12.0", "The Rift", List.of(
                    "A step by step guide through the whole Rift, in its own tab",
                    "A line on the ground leads to every step",
                    "Steps tick themselves off as you play")),
            new Release("v0.11.1", "Etherwarp", List.of(
                    "Etherwarp Outline shows on Hypixel's Aspect of the Void and Aspect of the End",
                    "It also works with the Etherwarp Conduit, without sneaking")),
            new Release("v0.11.0", "Restart to update", List.of(
                    "Clover looks for new versions while you play",
                    "It tells you when a restart will install one")),
            new Release("v0.10.0", "Updates", List.of(
                    "Clover updates itself from GitHub when you close the game",
                    "Find it under General")),
            new Release("v0.9.1", "The End", List.of(
                    "Ender Node Glow has its own section, The End",
                    "The glow is gone the moment a node is mined")),
            new Release("v0.9.0", "Storage screen", List.of(
                    "Every ender chest page and backpack on one screen, with a search",
                    "The beach ball circle only shows while a ball is in the air")),
            new Release("v0.8.0", "Beach Ball Helper", List.of(
                    "A circle on the ground where a beach ball will land, seen through players",
                    "Find it under Year of the Seal")),
            new Release("v0.7.2", "Symbols", List.of(
                    "Clover's own drawings of SkyBlock's symbols, over 60 of them",
                    "Places and Magic Find are read again after Hypixel changed its symbols")),
            new Release("v0.7.1", "Out of the way", List.of(
                    "The HUD hides while the tab list is open and stays behind other screens")),
            new Release("v0.7.0", "Your own alerts", List.of(
                    "Pick words in chat to be alerted about",
                    "Storage pages are found by their place in the menu",
                    "Typing works again in the menu's search",
                    "A square style for rarity outlines")),
            new Release("v0.6.4", "Moving scoreboard", List.of(
                    "Put your own picture or GIF on the scoreboard")),
            new Release("v0.6.3", "In the corner", List.of(
                    "The calculator button sits at the bottom left of the screen")),
            new Release("v0.6.2", "Times", List.of(
                    "Type x to multiply in the calculator")),
            new Release("v0.6.1", "Clean slate", List.of(
                    "Press C to clear the calculator")),
            new Release("v0.6.0", "Do the math", List.of(
                    "A scientific calculator in your inventory")),
            new Release("v0.5.3", "In your colors", List.of(
                    "Keybind profile buttons wear your theme's colors",
                    "Control-click a chat message to copy it")),
            new Release("v0.5.2", "Small boxes", List.of(
                    "Keybind profile buttons can be one-letter boxes")),
            new Release("v0.5.1", "Keybind profiles", List.of(
                    "Switch, rename and add sets of keys from your inventory")),
            new Release("v0.5.0", "Make it yours", List.of(
                    "Custom Scoreboard: colors, title, size and lines",
                    "Custom Inventory: your picture or GIF, and slot backings")),
            new Release("v0.4.1", "In tune", List.of(
                    "Every theme has its own clover",
                    "Every theme plays its own instrument")),
            new Release("v0.4.0", "Crests", List.of(
                    "Every theme redrawn, each with its own emblem",
                    "Make, name and save your own themes")),
            new Release("v0.3.3", "Your own node glow", List.of(
                    "Style, size, outline, pulse and range for Ender Node Glow")),
            new Release("v0.3.2", "New Ender Node block", List.of(
                    "Ender Node Glow knows the new purple block")),
            new Release("v0.3.1", "Ender Node glow", List.of(
                    "Ender Nodes glow in The End",
                    "Slayer, End and dungeon features removed")),
            new Release("v0.3.0", "Hypixel helpers", List.of(
                    "Mining, pet, armor and cooldown readouts",
                    "Drop alerts, chat copy and command binds",
                    "Storage preview and search, slot locks, camera and visual options")),
            new Release("v0.2.1", "Feature boxes", List.of(
                    "Features are boxes with descriptions")),
            new Release("v0.2.0", "The glass update", List.of(
                    "Forest-green liquid glass panels",
                    "Profile page with your play time",
                    "Keybind editor with a keyboard and mouse",
                    "A settings page for every feature",
                    "New sliders and advanced settings")),
            new Release("v0.1.0", "First sprout", List.of(
                    "The Clover menu, themes and search",
                    "Ping / TPS readout and Screen GIFs",
                    "HUD editor")));

    private final ModuleRegistry registry;
    private final Anim[] tiles = new Anim[5], rows = new Anim[4], chips = new Anim[RELEASES.size()];
    /** The notes card's version tags, and the lines under them. */
    private static final int CHIP_Y = 23, CHIP_H = 15, BODY_Y = 60, BODY_H = FOOT_H - BODY_Y - 7, LINE = 11, NOTE_GAP = 3;
    private int release;
    /** Where the notes and the row of versions are going; the anims chase them. */
    private int noteScroll, noteMax, chipScroll;
    private final Anim noteAnim = new Anim(), chipAnim = new Anim(), noteBar = new Anim(0), newer = new Anim(0), older = new Anim(0);
    /** Units below the thumb's top where a drag took hold, or -1. */
    private int noteGrab = -1;
    private long wheelAt;
    private long shownAt = System.nanoTime();

    ProfileView(ModuleRegistry registry) {
        this.registry = registry;
        for (Anim[] group : new Anim[][]{tiles, rows, chips}) for (int i = 0; i < group.length; i++) group[i] = new Anim(0);
    }

    /** Draw the charts in again. */
    void restart() { shownAt = System.nanoTime(); }

    private static boolean wide(int w) { return w >= WIDE; }
    private static int left(int w) { return wide(w) ? Math.round((w - GAP) * .59f) : w; }

    static int height(int w) {
        int pairs = CHART_H + GAP + FOOT_H;
        return HERO_H + GAP + TILE_H + GAP + (wide(w) ? pairs : pairs * 2 + GAP);
    }

    private static int chartY(int y) { return y + HERO_H + GAP + TILE_H + GAP; }
    private static int mixX(int x, int w) { return wide(w) ? x + left(w) + GAP : x; }
    private static int mixY(int y, int w) { return wide(w) ? chartY(y) : chartY(y) + CHART_H + GAP; }
    private static int notesY(int y, int w) { return mixY(y, w) + CHART_H + GAP; }
    private static int setupY(int y, int w) { return wide(w) ? notesY(y, w) : notesY(y, w) + FOOT_H + GAP; }
    private static int sideW(int w) { return wide(w) ? w - left(w) - GAP : w; }

    void draw(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my, Chrome.Tip tip) {
        hero(g, font, x, y, w);
        numbers(g, font, x, y + HERO_H + GAP, w, mx, my);
        g.nextStratum();
        activity(g, font, x, chartY(y), left(w), mx, my, tip);
        g.nextStratum();
        mix(g, font, mixX(x, w), mixY(y, w), sideW(w));
        g.nextStratum();
        notes(g, font, x, notesY(y, w), left(w), mx, my);
        g.nextStratum();
        setup(g, font, mixX(x, w), setupY(y, w), sideW(w), mx, my);
    }

    private static void title(GuiGraphicsExtractor g, Font font, String title, String sub, int x, int y, int w) {
        Draw.textBold(g, font, title, x + PAD, y + 9, Theme.text());
        Draw.text(g, font, Draw.fit(font, sub, w - PAD * 2), x + PAD, y + 20, Theme.muted());
    }

    private void hero(GuiGraphicsExtractor g, Font font, int x, int y, int w) {
        Minecraft mc = Minecraft.getInstance();
        Chrome.card(g, x, y, w, HERO_H, 0);
        Draw.gradient(g, x, y, w, HERO_H, Theme.RADIUS, Draw.alpha(Theme.accent(), .16f), Draw.alpha(Theme.accent(), 0f), false);
        int face = 30, fx = x + PAD, fy = y + (HERO_H - face) / 2;
        Draw.roundedRect(g, fx - 2, fy - 2, face + 4, face + 4, 5, Draw.alpha(Theme.accent(), .5f));
        var skin = mc.player != null ? mc.player.getSkin() : DefaultPlayerSkin.get(mc.getGameProfile());
        PlayerFaceExtractor.extractRenderState(g, skin, fx, fy, face, Draw.faded(0xFFFFFFFF));

        String place = PlayStats.place(), where = place == null ? "Main menu" : place;
        int rightW = Math.max(Draw.boldWidth(font, where), font.width("Playing now"));
        int tx = fx + face + 10, room = x + w - PAD - rightW - 14 - tx;
        String hello = "Welcome back, " + mc.getUser().getName();
        if (Draw.title(null, font, hello, 0, 0, 0) > room) hello = mc.getUser().getName();
        Draw.title(g, font, Draw.fitBold(font, hello, Math.round(room / Draw.displayScale())), tx, y + 10, Theme.text());
        double today = PlayStats.today();
        Draw.text(g, font, Draw.fit(font, today < 60 ? "Good luck out there today." : "You've played for " + PlayStats.time(today) + " today.", room),
                tx, y + 29, Theme.muted());
        int rx = x + w - PAD;
        Draw.textRight(g, font, place == null ? "You're in" : "Playing now", rx, y + 14, Theme.label());
        Draw.textBold(g, font, where, rx - Draw.boldWidth(font, where), y + 26, Theme.accent());
    }

    private void numbers(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my) {
        int on = 0, all = 0;
        for (List<Module> group : registry.grouped(null, "").values()) for (Module m : group) if (m.togglable()) {
            all++;
            if (m.isEnabled()) on++;
        }
        int streak = PlayStats.streak();
        String[] names = {"Play time", "Today", "Sessions", "Streak", "Features"};
        String[] values = {PlayStats.time(PlayStats.total()), PlayStats.time(PlayStats.today()), Integer.toString(PlayStats.sessions()),
                streak + (streak == 1 ? " day" : " days"), on + " of " + all};
        int[] icons = {MenuIcons.CLOCK, MenuIcons.CALENDAR, MenuIcons.PLAY, MenuIcons.FLAME, MenuIcons.CLOVER};
        for (int i = 0; i < 5; i++) {
            int tx = tileX(x, w, i), tw = tileX(x, w, i + 1) - GAP - tx;
            float h = tiles[i].to(Chrome.contains(tx, y, tw, TILE_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
            g.nextStratum();
            Chrome.card(g, tx, y, tw, TILE_H, h);
            int tint = Theme.tint(i);
            // On a small menu the name matters more than its picture.
            boolean pictured = tw >= 78;
            if (pictured) {
                Draw.roundedRect(g, tx + 8, y + 7, 16, 16, Theme.RADIUS_SM, Draw.alpha(tint, .14f + .1f * h));
                MenuIcons.icon(g, icons[i], tx + 10, y + 9, tint);
            }
            Draw.text(g, font, Draw.fit(font, names[i], tw - (pictured ? 32 : 10)), tx + (pictured ? 29 : 8), y + 11, pictured ? Theme.muted() : tint);
            Draw.title(g, font, Draw.fitBold(font, values[i], Math.round((tw - 14) / Draw.displayScale())), tx + 8, y + 28, Theme.text());
        }
    }

    private static int tileX(int x, int w, int i) { return x + Math.round((w + GAP) * i / 5f); }

    /** Play time for the last thirty days, as a smooth line that never dips below what was played. */
    private void activity(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my, Chrome.Tip tip) {
        Chrome.card(g, x, y, w, CHART_H, 0);
        title(g, font, "Activity", "Play time over the last 30 days", x, y, w);
        LocalDate first = LocalDate.now().minusDays(DAYS - 1);
        double[] hours = new double[DAYS];
        double most = 0;
        for (int i = 0; i < DAYS; i++) most = Math.max(most, hours[i] = PlayStats.on(first.plusDays(i)) / 3600);
        int top = 1;
        while (top < most) top = top < 2 ? 2 : top < 4 ? 4 : top + 4;
        int cx = x + PAD + 20, cw = w - PAD * 2 - 24, cy = y + 42, ch = CHART_H - 42 - 24, base = cy + ch;
        for (int i = 0; i <= 2; i++) {
            int ly = base - ch * i / 2;
            Draw.rect(g, cx, ly, cw, 1, Draw.alpha(Theme.line(), i == 0 ? .9f : .45f));
            String label = i == 0 ? "0" : top == 1 && i == 1 ? "30m" : top * i / 2 + "h";
            Draw.textRight(g, font, label, cx - 5, ly - 4, Theme.dim());
        }
        float grow = Anim.outCubic(Anim.since(shownAt, 200));
        int steps = Math.max(DAYS, cw / 2);
        float[] xs = new float[steps + 1], ys = new float[steps + 1];
        for (int i = 0; i <= steps; i++) {
            float at = (float) i / steps * (DAYS - 1);
            int day = Math.min(DAYS - 2, (int) at);
            // Eased between days rather than splined, so the line cannot overshoot a quiet day.
            float t = at - day, e = t * t * (3 - 2 * t);
            xs[i] = cx + at * cw / (DAYS - 1);
            ys[i] = base - (float) ((hours[day] + (hours[day + 1] - hours[day]) * e) / top * ch) * grow;
        }
        Mesh.area(g, xs, ys, base, Draw.alpha(Theme.accent(), .30f), Draw.alpha(Theme.accent(), .02f));
        Mesh.line(g, xs, ys, 1.4f, Theme.accent());
        Draw.text(g, font, DAY.format(first), cx, base + 7, Theme.dim());
        Draw.textCentered(g, font, DAY.format(first.plusDays(DAYS / 2)), cx + cw / 2, base + 7, Theme.dim());
        Draw.textRight(g, font, "Today", cx + cw, base + 7, Theme.dim());
        if (Chrome.contains(cx - 3, cy - 4, cw + 6, ch + 8, mx, my)) {
            int day = Math.max(0, Math.min(DAYS - 1, Math.round((mx - cx) * (DAYS - 1f) / cw)));
            int px = cx + Math.round(day * cw / (DAYS - 1f)), py = base - (int) Math.round(hours[day] / top * ch * grow);
            Draw.rect(g, px, cy, 1, ch, Draw.alpha(Theme.text(), .18f));
            Draw.roundedRect(g, px - 3, py - 3, 7, 7, 3, Draw.alpha(Theme.accent(), .3f));
            Draw.roundedRect(g, px - 2, py - 2, 5, 5, 2, Theme.text());
            String text = DAY.format(first.plusDays(day)) + "  " + PlayStats.time(hours[day] * 3600);
            int bw = font.width(text) + 12, bx = Math.max(x + 4, Math.min(px - bw / 2, x + w - 4 - bw)), by = Math.max(y + 30, py - 22);
            g.nextStratum();
            Draw.box(g, bx, by, bw, 15, Theme.RADIUS_SM, Theme.surface(), Draw.alpha(Theme.accent(), .6f));
            Draw.text(g, font, text, bx + 6, by + 4, Theme.text());
        }
    }

    /** Where the time went, as a ring and a list. */
    private void mix(GuiGraphicsExtractor g, Font font, int x, int y, int w) {
        Chrome.card(g, x, y, w, CHART_H, 0);
        title(g, font, "Time by place", "Since you installed Clover", x, y, w);
        // Beside a narrow list the ring shrinks and times keep only their larger unit.
        boolean narrow = w < 210;
        float outer = narrow ? 25 : 35, inner = narrow ? 18 : 26, cx = x + PAD + outer, cy = y + 38 + (CHART_H - 46) / 2f;
        double total = PlayStats.total();
        Mesh.slice(g, cx, cy, inner, outer, 0, 1, Draw.alpha(Theme.line(), .5f));
        float grow = Anim.outCubic(Anim.since(shownAt, 200)), at = 0;
        int lx = Math.round(cx + outer) + (narrow ? 8 : 12), right = x + w - PAD, ly = Math.round(cy) - 2 * 17 + 4;
        for (int i = 0; i < PlayStats.PLACES.size(); i++) {
            String name = PlayStats.PLACES.get(i);
            double s = PlayStats.in(name);
            float share = total <= 0 ? 0 : (float) (s / total);
            int tint = Theme.tint(i);
            // A hair of space between slices, unless one place has the whole ring.
            float gap = share > .995f ? 0 : .006f;
            if (share > 0) Mesh.slice(g, cx, cy, inner, outer, (at + gap / 2) * grow, (at + share - gap / 2) * grow, tint);
            at += share;
            Draw.roundedRect(g, lx, ly + i * 17 + 1, 6, 6, 3, tint);
            String time = narrow ? PlayStats.time(s).split(" ")[0] : PlayStats.time(s);
            int tw = font.width(time);
            Draw.textRight(g, font, time, right, ly + i * 17, s > 0 ? Theme.text() : Theme.dim());
            Draw.text(g, font, Draw.fit(font, name, right - tw - 6 - lx - 11), lx + 11, ly + i * 17, Theme.muted());
        }
        String sum = narrow ? PlayStats.time(total).split(" ")[0] : PlayStats.time(total);
        Draw.textBold(g, font, sum, Math.round(cx) - Draw.boldWidth(font, sum) / 2, Math.round(cy) - 4, Theme.text());
    }

    private static int chipW(Font font, int i) { return font.width(RELEASES.get(i).version()) + 12; }

    /** Where a version's tag starts, from the left end of the row. */
    private static int chipX(Font font, int i) {
        int at = 0;
        for (int k = 0; k < i; k++) at += chipW(font, k) + 4;
        return at;
    }

    private static int chipMax(Font font, int w) { return Math.max(0, chipX(font, RELEASES.size()) - 4 - (w - PAD * 2)); }

    /** Read another version, and bring its tag and a bit of the next one into the row. */
    private void read(Font font, int w, int i) {
        i = Math.max(0, Math.min(RELEASES.size() - 1, i));
        if (i != release) {
            release = i;
            noteScroll = 0;
            noteAnim.set(0);
        }
        int at = chipX(font, i), room = w - PAD * 2;
        if (at - 24 < chipScroll) chipScroll = at - 24;
        if (at + chipW(font, i) + 24 > chipScroll + room) chipScroll = at + chipW(font, i) + 24 - room;
        chipScroll = Math.max(0, Math.min(chipScroll, chipMax(font, w)));
    }

    private static int stepX(int x, int w, boolean older) { return x + w - PAD - (older ? 14 : 31); }

    private void notes(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my) {
        Chrome.card(g, x, y, w, FOOT_H, 0);
        Draw.textBold(g, font, "What's new", x + PAD, y + 9, Theme.text());
        step(g, stepX(x, w, false), y + 5, MenuIcons.Arrow.LEFT, newer, release > 0, mx, my);
        step(g, stepX(x, w, true), y + 5, MenuIcons.Arrow.RIGHT, older, release < RELEASES.size() - 1, mx, my);

        int left = x + PAD, room = w - PAD * 2;
        chipScroll = Math.max(0, Math.min(chipScroll, chipMax(font, w)));
        int row = left - Math.round(chipAnim.glide(chipScroll, Theme.GLIDE_MS));
        boolean over = Chrome.contains(left, y + CHIP_Y, room, CHIP_H, mx, my);
        g.enableScissor(left, y + CHIP_Y, left + room, y + CHIP_Y + CHIP_H);
        try {
            for (int i = 0, cx = row; i < RELEASES.size() && cx < left + room; i++) {
                int cw = chipW(font, i);
                if (cx + cw > left) {
                    String v = RELEASES.get(i).version();
                    float h = chips[i].to(over && mx >= cx && mx < cx + cw ? 1 : 0, Theme.EASE_FAST);
                    Draw.roundedRect(g, cx, y + CHIP_Y, cw, CHIP_H, Theme.RADIUS_SM,
                            i == release ? Draw.alpha(Theme.accent(), .24f) : Draw.alpha(Theme.hover(), .4f + .4f * h));
                    Draw.text(g, font, v, cx + 6, y + CHIP_Y + 4, i == release ? Theme.accent() : Draw.lerp(Theme.muted(), Theme.text(), h));
                }
                cx += cw + 4;
            }
        } finally { g.disableScissor(); }

        Release r = RELEASES.get(release);
        Draw.textBold(g, font, Draw.fitBold(font, r.title(), room), left, y + 47, Theme.text());
        List<List<String>> notes = new ArrayList<>();
        int tall = -NOTE_GAP;
        for (String note : r.notes()) {
            List<String> lines = Draw.wrap(font, note, room - 18, 12);
            notes.add(lines);
            tall += lines.size() * LINE + NOTE_GAP;
        }
        noteMax = Math.max(0, tall - BODY_H);
        noteScroll = Math.max(0, Math.min(noteScroll, noteMax));
        float shown = noteGrab >= 0 ? noteScroll : noteAnim.glide(noteScroll, Theme.GLIDE_MS);
        if (noteGrab >= 0) noteAnim.set(noteScroll);
        int top = y + BODY_Y, ly = top + 1 - Math.round(shown);
        g.enableScissor(left, top, left + room - 6, top + BODY_H);
        try {
            for (List<String> lines : notes) {
                if (ly + lines.size() * LINE > top && ly < top + BODY_H) {
                    Draw.leaf(g, left + 3, ly + 3, 7, Theme.accent());
                    for (int k = 0; k < lines.size(); k++) Draw.text(g, font, lines.get(k), left + 12, ly + k * LINE, Theme.muted());
                }
                ly += lines.size() * LINE + NOTE_GAP;
            }
        } finally { g.disableScissor(); }
        if (noteMax > 0) {
            float hot = noteBar.to(noteGrab >= 0 || overNoteBar(x, y, w, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.scrollbar(g, noteBarX(x, w), top, BODY_H, noteMax, shown, hot);
        }
    }

    private static void step(GuiGraphicsExtractor g, int x, int y, MenuIcons.Arrow arrow, Anim anim, boolean can, int mx, int my) {
        float h = anim.to(can && Chrome.contains(x, y, 14, 14, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, 14, 14, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), can ? .4f + .4f * h : .18f));
        MenuIcons.arrow(g, x + 1, y + 1, arrow, can ? Draw.lerp(Theme.muted(), Theme.text(), h) : Draw.alpha(Theme.dim(), .5f));
    }

    private static int noteBarX(int x, int w) { return x + w - PAD - 2; }

    private boolean overNoteBar(int x, int y, int w, int mx, int my) {
        return noteMax > 0 && Chrome.contains(noteBarX(x, w) - 3, y + BODY_Y, 9, BODY_H, mx, my);
    }

    /** The wheel over What's new: along the versions on their row, through the notes below. False leaves it to the page. */
    boolean scrolled(Font font, int x, int y, int w, double mx, double my, double by) {
        int ny = notesY(y, w), cw = left(w);
        if (!Chrome.contains(x, ny, cw, FOOT_H, mx, my)) return false;
        boolean versions = my >= ny + CHIP_Y - 2 && my < ny + CHIP_Y + CHIP_H + 2;
        int was = versions ? chipScroll : noteScroll, max = versions ? chipMax(font, cw) : noteMax;
        int now = Math.max(0, Math.min(max, was + (int) Math.round(-by * (versions ? 60 : LINE * 2))));
        if (versions) chipScroll = now; else noteScroll = now;
        long at = System.nanoTime();
        // A turn of the wheel that reaches the end stops there instead of running on into the page.
        if (now == was && at - wheelAt > 400_000_000L) return false;
        wheelAt = at;
        return true;
    }

    boolean dragged(int y, int w, int my) {
        if (noteGrab < 0) return false;
        noteScroll = Draw.scrollFromThumb(notesY(y, w) + BODY_Y, BODY_H, noteMax, my, noteGrab);
        return true;
    }

    boolean released() {
        boolean was = noteGrab >= 0;
        noteGrab = -1;
        return was;
    }

    private void setup(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my) {
        Chrome.card(g, x, y, w, FOOT_H, 0);
        title(g, font, "Your setup", "Jump to any of these", x, y, w);
        int bound = Keybinds.all().size() + 1;
        String[] names = {"Theme", "Keybinds", "HUD layout", "Features"};
        String[] values = {Theme.palette().name(), bound + " set", "Edit", "Browse"};
        int[] icons = {MenuIcons.PALETTE, MenuIcons.KEYBOARD, MenuIcons.MOVE, MenuIcons.GRID};
        for (int i = 0; i < names.length; i++) {
            int ry = y + 36 + i * (ROW + 3);
            float h = rows[i].to(Chrome.contains(x + 6, ry, w - 12, ROW, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, x + 6, ry, w - 12, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .22f + .5f * h));
            MenuIcons.icon(g, icons[i], x + 11, ry + 4, Theme.tint(i));
            Draw.text(g, font, names[i], x + 29, ry + 6, Draw.lerp(Theme.muted(), Theme.text(), h));
            int nudge = Math.round(2 * h);
            MenuIcons.arrow(g, x + w - 21 + nudge, ry + 4, MenuIcons.Arrow.RIGHT, Draw.lerp(Theme.dim(), Theme.accent(), h));
            Draw.textRight(g, font, Draw.fit(font, values[i], w - 60 - font.width(names[i])), x + w - 25, ry + 6, Theme.text());
        }
    }

    /** What a click on the page asks for. */
    Go click(Font font, int x, int y, int w, int mx, int my) {
        int ny = notesY(y, w), cw = left(w);
        if (Chrome.contains(stepX(x, cw, false), ny + 5, 14, 14, mx, my)) read(font, cw, release - 1);
        else if (Chrome.contains(stepX(x, cw, true), ny + 5, 14, 14, mx, my)) read(font, cw, release + 1);
        else if (Chrome.contains(x + PAD, ny + CHIP_Y, cw - PAD * 2, CHIP_H, mx, my)) {
            int at = mx - x - PAD + chipScroll;
            for (int i = 0; i < RELEASES.size(); i++) {
                int from = chipX(font, i);
                if (at >= from && at < from + chipW(font, i)) { read(font, cw, i); break; }
            }
        } else if (overNoteBar(x, ny, cw, mx, my)) {
            int thumb = Draw.scrollThumb(BODY_H, noteMax), top = Draw.scrollbar(null, 0, ny + BODY_Y, BODY_H, noteMax, noteScroll, 0);
            noteGrab = my >= top && my < top + thumb ? my - top : thumb / 2;
            dragged(y, w, my);
        }
        Go[] go = {Go.APPEARANCE, Go.KEYBINDS, Go.HUD, Go.FEATURES};
        for (int i = 0; i < go.length; i++)
            if (Chrome.contains(mixX(x, w) + 6, setupY(y, w) + 36 + i * (ROW + 3), sideW(w) - 12, ROW, mx, my)) return go[i];
        if (Chrome.contains(tileX(x, w, 4), y + HERO_H + GAP, w / 5, TILE_H, mx, my)) return Go.FEATURES;
        return Go.NONE;
    }
}
