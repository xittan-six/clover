package com.clover.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** One tintable Lucide atlas: navigation never inherits resource-pack item models or colors. */
final class MenuIcons {
    private MenuIcons() { }
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("clover", "textures/gui/navigation.png");
    private static final int CELL = 128, COUNT = 39;

    /** Atlas cells by meaning, for callers that are not picking by category. */
    static final int GRID = 0, STAR = 1, SWORDS = 2, EYE = 3, CASTLE = 4, PICKAXE = 5, ARCHIVE = 6, CHAT = 7,
            SLIDERS = 8, MOVE = 9, PALETTE = 10, CROSSHAIR = 11, WRENCH = 12, SHIRT = 13, SPARKLES = 14, BOT = 15,
            SEARCH = 20, BELL = 21, KEYBOARD = 22, BROADCAST = 23, SCROLL = 24, BONE = 25, MUSIC = 26, USER = 27, CLOCK = 28, CALENDAR = 29, FLAME = 30,
            PLAY = 31, SERVER = 32, MOUSE = 33, GAUGE = 34, CLOVER = 35, CHART = 36, TUNE = 37,
            /** The one cell with its own colours: a crack in the sky. */
            RIFT = 38;

    static void icon(GuiGraphicsExtractor g, int index, int x, int y, int color) {
        icon(g, index, x, y, 12, color);
    }

    static void icon(GuiGraphicsExtractor g, int index, int x, int y, int size, int color) {
        color = Draw.faded(color);
        if (color >>> 24 == 0) return;
        if (index == RIFT) {
            // Finer than the line drawings beside it, so it stands a little larger.
            color |= 0x00FFFFFF;
            x--; y--; size += 2;
        }
        g.blit(RenderPipelines.GUI_TEXTURED, ATLAS, x, y, (float) index * CELL, 0f,
                size, size, CELL, CELL, CELL * COUNT, CELL, color);
    }

    enum Arrow { UP, RIGHT, DOWN, LEFT }
    static void arrow(GuiGraphicsExtractor g, int x, int y, Arrow direction, int color) {
        icon(g, 16 + direction.ordinal(), x, y, color);
    }
    /**
     * An arrow at {@code t} visibility: opacity t, scaled 0.25 to 1 about its centre. Two of
     * these cross-fading is how an expand arrow turns; swapping in one frame changed the very
     * thing that was clicked, where the eye already is.
     */
    static void arrow(GuiGraphicsExtractor g, int x, int y, Arrow direction, int color, float t) {
        if (t < .02f) return;
        if (t > .98f) { arrow(g, x, y, direction, color); return; }
        float s = .25f + .75f * t;
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x + 6f, y + 6f);
        pose.scale(s, s);
        arrow(g, -6, -6, direction, Draw.alpha(color, ((color >>> 24) / 255f) * t));
        pose.popMatrix();
    }
    static void star(GuiGraphicsExtractor g, int x, int y, int color) { icon(g, 1, x, y, color); }
    /** The star at {@code scale} about its centre, for the pop when it is pinned and the lift on hover. */
    static void star(GuiGraphicsExtractor g, int x, int y, int color, float scale) {
        if (Math.abs(scale - 1f) < .02f) { star(g, x, y, color); return; }
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x + 6f, y + 6f);
        pose.scale(scale, scale);
        star(g, -6, -6, color);
        pose.popMatrix();
    }
    static void search(GuiGraphicsExtractor g, int x, int y, int color) { icon(g, 20, x, y, color); }
    static void draw(GuiGraphicsExtractor g, String category, int x, int y, int color) {
        icon(g, index(category), x, y, color);
    }

    /** A feature's own icon, or its category's until it has one. */
    static int index(Module module) {
        return switch (module.id()) {
            case "hud.stats" -> GAUGE;
            case "clover.updates" -> BROADCAST;
            case "tools.ask" -> SEARCH;
            case "inventory.calculator", "dungeon.map", "dungeon.score" -> GRID;
            case "visual.gifs" -> SPARKLES;
            case "hud.armor", "visual.rarity", "inventory.armorHex" -> SHIRT;
            case "hud.pet" -> FLAME;
            case "hud.cooldowns", "hud.darkAuction", "mining.king" -> CLOCK;
            case "hud.inventoryPreview", "visual.fullbright", "visual.noFog", "mining.raffle" -> EYE;
            case "qol.commands", "inventory.slotLock", "inventory.keyProfiles" -> KEYBOARD;
            case "visual.camera", "visual.etherwarp" -> CROSSHAIR;
            case "visual.animations", "qol.toggleSprint" -> PLAY;
            case "inventory.sellList", "qol.auctionTotal", "hud.powder", "hud.scoreboard", "hud.arachne" -> CHART;
            case "chat.drops", "tools.talismans", "tools.museum" -> STAR;
            case "alerts" -> BELL;
            case "chat.messages" -> CHAT;
            case "mining.puzzler", "dungeon.bloodLine", "dungeon.keyTrail", "dungeon.keyPopup" -> CROSSHAIR;
            case "hud.commissions", "inventory.recipes" -> SCROLL;
            case "inventory.style" -> PALETTE;
            case "hud.forge" -> WRENCH;
            default -> index(module.category());
        };
    }

    /** The atlas cell for a category or tool name; the grid for anything unknown. */
    static int index(String category) {
        return switch (category == null ? "" : category) {
            case ModuleRegistry.FAVORITES -> 1;
            case "Profile" -> USER;
            case "Mining" -> 5;
            case "Dungeons" -> 25;
            case "The End" -> EYE;
            case "Rift" -> RIFT;
            case "Movement" -> PLAY;
            case "Year of the Seal" -> CALENDAR;
            case "Storage", "Inventory" -> 6;
            case "Chat", "Chat & Alerts" -> 7;
            case "General", "Quality of Life" -> 8;
            case "Edit HUD", "HUD" -> 9;
            case "Keybinds" -> 22;
            case "Appearance" -> 10;
            case "Text" -> TUNE;
            case "Tools" -> 12;
            case "Visual" -> 14;
            case "Alerts" -> 21;
            case "Trackers" -> 8;
            case "Tracker" -> 24;
            case "Weapon Addons" -> 25;
            case "Social" -> 23;
            case "Media Player" -> 26;
            default -> 0;
        };
    }
}
