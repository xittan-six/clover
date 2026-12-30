package com.clover.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;

/**
 * The smooth font Clover draws with. The game's own text keeps the game's font.
 *
 * It is a Font of our own rather than a style on every string, so measuring, wrapping and
 * drawing all use the same letters without each call having to ask for them. The game samples
 * letters without smoothing, so each GUI scale has its own cut, drawn at exactly its size on
 * screen; any other size comes out ragged. SkyBlock's symbols are Clover's own, from
 * tools/make_symbols.py, and whatever is missing after that comes from the game's font with
 * any resource pack's additions.
 */
public final class CloverFont {
    private CloverFont() { }

    private static final int MAX = 7;
    static final FontDescription BOLD = resource("bold"), TITLE = resource("title");
    private static final FontDescription[] TEXTS = cuts("text"), BOLDS = cuts("bold"), TITLES = cuts("title"), GAMES = cuts("game");
    private static Font font, game;

    public static Font get() {
        if (font == null) {
            Font.Provider vanilla = Minecraft.getInstance().font.provider;
            font = new Font(new Font.Provider() {
                @Override public GlyphSource glyphs(FontDescription wanted) { return vanilla.glyphs(cut(wanted)); }
                @Override public EffectGlyph effect() { return vanilla.effect(); }
            });
        }
        return font;
    }

    /** The game's own letters, with Clover's symbols for those neither the game nor a pack has. */
    public static Font game() {
        if (game == null) {
            Font.Provider vanilla = Minecraft.getInstance().font.provider;
            game = new Font(new Font.Provider() {
                @Override public GlyphSource glyphs(FontDescription wanted) {
                    return vanilla.glyphs(wanted.equals(FontDescription.DEFAULT) ? GAMES[Math.min(MAX, guiScale()) - 1] : wanted);
                }
                @Override public EffectGlyph effect() { return vanilla.effect(); }
            });
        }
        return game;
    }

    private static final int[] LARGE = {8, 12, 16};
    private static final FontDescription[] BIG = {resource("text_big_8"), resource("text_big_12"), resource("text_big_16")}, BIG_BOLD = {resource("bold_big_8"), resource("bold_big_12"), resource("bold_big_16")};

    static FontDescription text(int pixels) { return pixels > MAX ? BIG[large(pixels)] : TEXTS[Math.max(1, pixels) - 1]; }
    static FontDescription bold(int pixels) { return pixels > MAX ? BIG_BOLD[large(pixels)] : BOLDS[Math.max(1, pixels) - 1]; }
    static FontDescription gameCut(int pixels) { return GAMES[Math.clamp(pixels, 1, MAX) - 1]; }
    private static int large(int pixels) { return pixels <= LARGE[0] ? 0 : pixels <= LARGE[1] ? 1 : 2; }

    /** For one of Clover's fonts, how many pixels to a unit it is cut for. 0 for any other. */
    static int pixels(Font f) {
        if (f == null) return 0;
        if (f == font) return guiScale();
        for (int i = 0; i < MAX; i++) if (f == FIXED[i]) return i + 1;
        return 0;
    }

    private static final Font[] FIXED = new Font[MAX];

    /** Clover's letters for text drawn at this many screen pixels to a unit, whatever the GUI scale. */
    public static Font at(int pixels) {
        int i = Math.clamp(pixels, 1, MAX) - 1;
        if (FIXED[i] == null) {
            Font.Provider vanilla = Minecraft.getInstance().font.provider;
            FIXED[i] = new Font(new Font.Provider() {
                @Override public GlyphSource glyphs(FontDescription wanted) { return vanilla.glyphs(wanted.equals(FontDescription.DEFAULT) ? TEXTS[i] : wanted.equals(BOLD) ? BOLDS[i] : wanted); }
                @Override public EffectGlyph effect() { return vanilla.effect(); }
            });
        }
        return FIXED[i];
    }

    public static int guiScale() {
        return Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
    }

    private static FontDescription cut(FontDescription wanted) {
        int scale = guiScale();
        if (wanted.equals(FontDescription.DEFAULT)) return TEXTS[Math.min(MAX, scale) - 1];
        if (wanted.equals(BOLD)) return BOLDS[Math.min(MAX, scale) - 1];
        // Titles are drawn one screen pixel per unit larger: see Draw.displayScale.
        if (wanted.equals(TITLE)) return TITLES[Math.min(MAX, scale + 1) - 1];
        return wanted;
    }

    private static FontDescription resource(String path) {
        return new FontDescription.Resource(Identifier.fromNamespaceAndPath("clover", path));
    }

    private static FontDescription[] cuts(String name) {
        FontDescription[] out = new FontDescription[MAX];
        for (int i = 0; i < MAX; i++) out[i] = resource(name + "_" + (i + 1));
        return out;
    }
}
