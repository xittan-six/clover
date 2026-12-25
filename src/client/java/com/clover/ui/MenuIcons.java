package com.clover.ui;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** One tintable Lucide atlas: navigation never inherits resource-pack item models or colors. */
final class MenuIcons {
    private MenuIcons() { }
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("clover", "textures/gui/navigation.png");
    private static final int CELL = 32, COUNT = 27;

    /** Atlas cells by meaning, for callers that are not picking by category. */
    static final int GRID = 0, STAR = 1, SWORDS = 2, EYE = 3, CASTLE = 4, PICKAXE = 5, ARCHIVE = 6, CHAT = 7,
            SLIDERS = 8, MOVE = 9, PALETTE = 10, CROSSHAIR = 11, WRENCH = 12, SHIRT = 13, SPARKLES = 14, BOT = 15,
            SEARCH = 20, BELL = 21, KEYBOARD = 22, BROADCAST = 23, SCROLL = 24, BONE = 25, MUSIC = 26;

    static void icon(GuiGraphicsExtractor g, int index, int x, int y, int color) {
        color = Draw.faded(color);
        if (color >>> 24 == 0) return;
        g.blit(RenderPipelines.GUI_TEXTURED, ATLAS, x, y, (float) index * CELL, 0f,
                12, 12, CELL, CELL, CELL * COUNT, CELL, color);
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

    /** The atlas cell for a category or tool name; the grid for anything unknown. */
    static int index(String category) {
        return switch (category == null ? "" : category) {
            case ModuleRegistry.FAVORITES -> 1;
            case "Slayers" -> 2;
            case "The End" -> 3;
            case "Dungeons" -> 4;
            case "Mining" -> 5;
            case "Storage", "Inventory" -> 6;
            case "Chat" -> 7;
            case "General", "Quality of Life" -> 8;
            case "Edit HUD" -> 9;
            case "Keybinds" -> 22;
            case "Appearance" -> 10;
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
