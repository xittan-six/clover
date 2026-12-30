package com.clover.ui;

import com.clover.custom.CustomizeScreen;
import com.clover.hud.HudLayout;
import com.clover.hud.HudPlacementScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * How text looks in each part of the screen. While a part is being drawn or measured it is the area at hand: the game asks for its letters
 * through {@link #letters}, and every line on its way to the screen goes through {@link #dress}. Outside of an area nothing changes,
 * so names over players and signs stay as they are.
 */
public final class TextAreas {
    private TextAreas() { }

    static final List<String> FONTS = List.of("As it is", "Clover", "Clover bold", "Minecraft", "Thin"), SHADOWS = List.of("As it is", "On", "Off"),
            SCALES = List.of("Much smaller", "Smaller", "Same as the game", "Larger", "Much larger");
    private static final String ALL = "All of them";

    /** How far an area can be resized: freely around a point, in steps of the GUI scale, or not at all. */
    private enum Sizing { FREE, STEPS, NONE }

    public enum Area {
        CHAT("Chat", "Messages in chat, and the line you type.", Sizing.FREE, "\u00a7b[MVP\u00a7c+\u00a7b] Steve\u00a7f: one more healer for F7?", "\u00a77You have 3 unclaimed gifts."),
        SCOREBOARD("Scoreboard", "The lines at the side of your screen.", Sizing.FREE, "Purse: \u00a761,204,551", "\u00a77\u23e3 \u00a7bVillage"),
        ACTION_BAR("Action Bar", "Health, defence and mana above the hotbar.", Sizing.FREE, "\u00a7c2,410/2,410\u2764     \u00a7a812\u2748 Defense", "\u00a7b1,340/1,340\u270e Mana"),
        TITLES("Titles", "The large words in the middle of your screen.", Sizing.FREE, "\u00a7cYou died!", "The Watcher is waiting"),
        TAB("Tab List", "The list of players and widgets behind Tab.", Sizing.FREE, "\u00a7b[210] Steve", "Area: \u00a77Dwarven Mines"),
        BOSS_BAR("Boss Bar", "The name over a boss's health.", Sizing.FREE, "\u00a75\u00a7lEnder Dragon", "Objective: Talk to the Baker"),
        HELD_ITEM("Held Item Name", "The name that shows when you switch items.", Sizing.FREE, "\u00a76Heroic Hyperion", "Stick"),
        TOOLTIPS("Item Tooltips", "What an item says when you point at it.", Sizing.FREE, "\u00a76Heroic Hyperion", "\u00a77Damage: \u00a7c+260"),
        INVENTORIES("Inventories", "Titles and numbers in chests and menus.", Sizing.STEPS, "SkyBlock Menu", "64"),
        MENUS("Minecraft Menus", "The pause menu, options and other screens of the game.", Sizing.STEPS, "Back to Game", "Options..."),
        CLOVER("Clover Menu", "This menu and its settings.", Sizing.STEPS, "Dungeon Map", "Which rooms have their name on them."),
        ASK("Ask Clover Text", "The question box and its answers.", Sizing.STEPS, "How to get Glacial Scythe", "It costs about 12.4m coins."),
        CUSTOMIZER("Customizer Text", "The item customizer.", Sizing.STEPS, "Gradient", "Pick a colour for each end."),
        MESSAGES("Messages Text", "Clover's messages, and the ones that pop up.", Sizing.STEPS, "Steve", "are you on tonight?"),
        GUIDES("Recipes and Guides", "The recipe browser and the Talisman Guide.", Sizing.STEPS, "Enchanted Iron Block", "160 Enchanted Iron"),
        HUD("HUD Readouts", "Clover's readouts, all at once or one by one.", Sizing.NONE, "Mithril Powder  1,204,551", "Forge  2h 05m"),
        ALERTS("Alerts and Toasts", "Clover's alerts in the middle and notes in the corner.", Sizing.NONE, "Teammate is low", "Clover is up to date"),
        PANELS("Clover in Inventories", "Clover's panels beside a chest or inventory.", Sizing.NONE, "Loadouts", "Museum Helper");

        final String title, description, first, second;
        final Sizing sizing;
        final Look look = new Look();

        Area(String title, String description, Sizing sizing, String first, String second) {
            this.title = title;
            this.description = description;
            this.sizing = sizing;
            this.first = first;
            this.second = second;
        }

        String id() { return "text." + name().toLowerCase(java.util.Locale.ROOT); }
        boolean clovers() { return ordinal() >= CLOVER.ordinal(); }
    }

    /** One area's settings, or one readout's. */
    private static final class Look {
        boolean on, own, all, italic;
        String font = "As it is", shadow = "As it is";
        double size = 100, opacity = 100;
        int step = 2, colour = 0xFFFFFFFF;

        String pack() { return on + ";" + own + ";" + all + ";" + italic + ";" + font + ";" + shadow + ";" + size + ";" + opacity + ";" + step + ";" + colour; }

        static Look of(String s) {
            String[] p = s.split(";");
            Look l = new Look();
            l.on = Boolean.parseBoolean(p[0]);
            l.own = Boolean.parseBoolean(p[1]);
            l.all = Boolean.parseBoolean(p[2]);
            l.italic = Boolean.parseBoolean(p[3]);
            if (FONTS.contains(p[4])) l.font = p[4];
            if (SHADOWS.contains(p[5])) l.shadow = p[5];
            l.size = Math.clamp(Double.parseDouble(p[6]), 50, 200);
            l.opacity = Math.clamp(Double.parseDouble(p[7]), 10, 100);
            l.step = Math.clamp(Integer.parseInt(p[8]), 0, 4);
            l.colour = Integer.parseInt(p[9]);
            return l;
        }
    }

    // -- settings ---------------------------------------------------------------------------

    /** Readouts that look different from the rest. */
    private static final Map<String, Look> READOUTS = new LinkedHashMap<>();
    /** The readout whose settings are on the page, or null for all of them. */
    private static String editing;

    private static Look look(Area a) { return a == Area.HUD && editing != null ? READOUTS.computeIfAbsent(editing, k -> new Look()) : a.look; }

    /** Something on the page was changed by hand, which also switches it on. The saved settings are read without a page. */
    private static void changed(Area a) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null || of(mc.gui.screen()) != Area.CLOVER) return;
        look(a).on = true;
        refresh(a);
    }

    private static void refresh(Area a) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null || mc.gui.screen() == null) return;
        if (a == Area.CHAT) mc.gui.hud.getChat().rescaleChat();
        fit();
    }

    public static List<Module> modules() {
        List<Module> out = new ArrayList<>();
        for (Area a : Area.values()) out.add(module(a));
        return out;
    }

    private static Module module(Area a) {
        List<Setting> s = new ArrayList<>();
        s.add(new Setting.Preview("Preview", (g, x, y, w, h) -> preview(a, g, x, y, w, h)));
        if (a == Area.HUD) {
            List<String> names = new ArrayList<>(List.of(ALL));
            s.add(new Setting.Choice("Readout", "Which one the settings below are for. One with its own look leaves the others alone.", new java.util.AbstractList<>() {
                @Override public String get(int i) { return i == 0 ? ALL : HudLayout.label(readouts().get(i - 1)); }
                @Override public int size() { return readouts().size() + 1; }
            }, () -> editing == null ? ALL : HudLayout.label(editing), v -> editing = readouts().stream().filter(id -> HudLayout.label(id).equals(v)).findFirst().orElse(null)));
            s.add(new Setting.Toggle("Its own look", "For one readout: on uses the settings below, off the ones for all of them.", () -> editing != null && look(a).on, v -> { if (editing != null) look(a).on = v; }));
        }
        s.add(new Setting.Choice("Font", "The letters.", FONTS, () -> look(a).font, v -> { look(a).font = v; changed(a); }));
        if (a.sizing == Sizing.FREE) s.add(new Setting.Slider("Size", "How large it is, with what belongs to it.", 50, 200, 5, () -> look(a).size, v -> { look(a).size = v; changed(a); }, "%"));
        if (a.sizing == Sizing.STEPS) s.add(new Setting.Choice("Size", "Its own GUI scale. The rest of the screen follows it while it is open.", SCALES, () -> SCALES.get(look(a).step), v -> { look(a).step = Math.max(0, SCALES.indexOf(v)); changed(a); }));
        s.add(new Setting.Toggle("Own colour", "Uses your colour. Text that is dimmer stays dimmer.", () -> look(a).own, v -> { look(a).own = v; changed(a); }));
        s.add(new Setting.Color("Colour", "The colour of the text.", () -> look(a).colour, v -> { look(a).colour = v; changed(a); }));
        s.add(new Setting.Toggle("Colour everything", "Also text that has a colour of its own, such as ranks and rarities.", () -> look(a).all, v -> { look(a).all = v; changed(a); }));
        s.add(new Setting.Choice("Shadow", "The shadow under the letters.", SHADOWS, () -> look(a).shadow, v -> { look(a).shadow = v; changed(a); }));
        s.add(new Setting.Toggle("Italic", "Slanted letters.", () -> look(a).italic, v -> { look(a).italic = v; changed(a); }));
        s.add(new Setting.Slider("Opacity", "How solid the text is.", 10, 100, 5, () -> look(a).opacity, v -> { look(a).opacity = v; changed(a); }, "%"));
        if (a == Area.SCOREBOARD) s.add(new Setting.Note("Clover's scoreboard", () -> "While Clover draws the scoreboard, its size is set in Edit HUD."));
        if (a == Area.HUD) s.add(new Setting.Note("Size", () -> "Each readout's size is set in Edit HUD, with the wheel over it."));
        return new Module(a.id(), a.title, a.description, "Text", () -> a.look.on, v -> { a.look.on = v; refresh(a); }, s);
    }

    private static List<String> readouts() {
        return HudLayout.ids().stream().filter(id -> !id.startsWith("gif") && !com.clover.hud.Gifs.is(id) && !id.equals("hud.scoreboard")).toList();
    }

    /** Two lines the way they come out, whether the area is switched on yet or not. */
    private static void preview(Area a, GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Font f = a.clovers() && a != Area.HUD ? CloverFont.get() : a == Area.SCOREBOARD ? CloverFont.get() : Minecraft.getInstance().font;
        Look l = look(a);
        float s = a.sizing == Sizing.FREE ? (float) l.size / 100 : 1;
        STACK.push(new At(a, l, s, true));
        try {
            var pose = g.pose();
            pose.pushMatrix();
            pose.translate(x + w / 2f, y + h / 2f);
            pose.scale(s, s);
            for (int i = 0; i < 2; i++) {
                String t = i == 0 ? a.first : a.second;
                g.text(f, t, -f.width(t) / 2, i == 0 ? -11 : 2, i == 0 ? 0xFFFFFFFF : 0xFFB8B8B8, true);
            }
            pose.popMatrix();
        } finally {
            pop();
        }
    }

    /** Before the pages are saved by what their rows show: that has to be the look of all readouts, not of the one being changed. */
    public static void saving() { editing = null; }

    public static void save(Properties p) {
        for (var e : READOUTS.entrySet()) if (e.getValue().on) p.setProperty("textreadout." + e.getKey(), e.getValue().pack());
    }

    public static void load(Properties p) {
        READOUTS.clear();
        editing = null;
        for (String k : p.stringPropertyNames()) try {
            if (k.startsWith("textreadout.")) READOUTS.put(k.substring(12), Look.of(p.getProperty(k)));
        } catch (RuntimeException e) {
            // A broken line leaves that one as it was.
        }
    }

    // -- the area at hand -------------------------------------------------------------------

    private record At(Area area, Look look, float scale, boolean on) { }
    private static final Deque<At> STACK = new ArrayDeque<>();
    private static final At NONE = new At(null, null, 1, false);

    public static void push(Area a) { push(a, null); }

    /** @param readout which readout it is, for the ones with a look of their own */
    public static void push(Area a, String readout) {
        Look own = readout == null ? null : READOUTS.get(readout), l = own != null && own.on ? own : a.look;
        STACK.push(l.on ? new At(a, l, size(a), true) : NONE);
    }

    public static void pop() { STACK.poll(); }

    /** The area a screen is, for its own text. */
    public static Area of(Screen s) {
        return switch (s) {
            case null -> null;
            case CloverScreen ignored -> Area.CLOVER;
            case DropdownScreen ignored -> Area.CLOVER;
            case SettingsScreen ignored -> Area.CLOVER;
            case TextSettingScreen ignored -> Area.CLOVER;
            case HudPlacementScreen ignored -> null;
            case AskScreen ignored -> Area.ASK;
            case CustomizeScreen ignored -> Area.CUSTOMIZER;
            case MessagesScreen ignored -> Area.MESSAGES;
            case RecipeScreen ignored -> Area.GUIDES;
            case TalismanScreen ignored -> Area.GUIDES;
            case ChatScreen ignored -> Area.CHAT;
            case AbstractContainerScreen<?> ignored -> Area.INVENTORIES;
            default -> s.getClass().getName().startsWith("com.clover") ? null : Area.MENUS;
        };
    }

    public static void push(Screen s) {
        Area a = of(s);
        if (a == null) STACK.push(NONE);
        else if (a == Area.INVENTORIES) STACK.push(new At(a, a.look, 1, a.look.on));
        else push(a);
    }

    private static At at(Font f) {
        At at = STACK.peek();
        if (at == null || at.look == null) return null;
        // Clover's own panels in there are told apart by their letters.
        if (at.area == Area.INVENTORIES && CloverFont.pixels(f) > 0) return Area.PANELS.look.on ? new At(Area.PANELS, Area.PANELS.look, 1, true) : null;
        return at.on ? at : null;
    }

    /** Changes whenever text would be measured differently, for what is kept between frames. */
    public static String key(Font f) {
        At at = STACK.isEmpty() ? null : at(f);
        return at == null || at.look.font.equals("As it is") ? "" : at.look.font;
    }

    // -- letters ----------------------------------------------------------------------------

    /** The font to measure with in place of this one. */
    public static FontDescription letters(Font f, FontDescription wanted) {
        if (STACK.isEmpty() || f instanceof Fixed) return wanted;
        At at = at(f);
        if (at == null) return wanted;
        int pixels = CloverFont.pixels(f);
        return mapped(at.look.font, wanted, pixels > 0 ? pixels : Math.round(CloverFont.guiScale() * at.scale));
    }

    private static FontDescription mapped(String font, FontDescription wanted, int pixels) {
        boolean bold = wanted.equals(CloverFont.BOLD) || wanted.equals(CloverFont.TITLE);
        if (!bold && !wanted.equals(FontDescription.DEFAULT)) return wanted;
        return switch (font) {
            case "Clover" -> bold ? wanted : CloverFont.text(pixels);
            case "Clover bold" -> wanted.equals(CloverFont.TITLE) ? wanted : CloverFont.bold(pixels);
            case "Minecraft" -> CloverFont.gameCut(pixels);
            case "Thin" -> UNIFORM;
            default -> wanted;
        };
    }

    private static final FontDescription UNIFORM = new FontDescription.Resource(net.minecraft.resources.Identifier.withDefaultNamespace("uniform"));

    /** Letters that are settled, as lines are only turned into shapes after everything has been gone through. */
    private static final class Fixed extends Font {
        Fixed(Font.Provider p) { super(p); }
    }

    private static final Map<String, Font> FIXED = new HashMap<>();

    private static Font fixed(Font from, String font, int pixels) {
        int own = CloverFont.pixels(from);
        return FIXED.computeIfAbsent(font + pixels + (own > 0 ? "c" + own : ""), k -> {
            Font.Provider p = from.provider;
            return new Fixed(new Font.Provider() {
                @Override public net.minecraft.client.gui.GlyphSource glyphs(FontDescription wanted) { return p.glyphs(mapped(font, wanted, pixels)); }
                @Override public net.minecraft.client.gui.font.glyphs.EffectGlyph effect() { return p.effect(); }
            });
        });
    }

    /** A line on its way to the screen, as its area has it. */
    public static GuiTextRenderState dress(GuiTextRenderState s) {
        if (STACK.isEmpty()) return s;
        At at = at(s.font);
        if (at == null) return s;
        Look l = at.look;
        Font font = s.font;
        if (!l.font.equals("As it is")) font = fixed(font, l.font, Math.max(1, Math.round(CloverFont.guiScale() * Math.abs(s.pose.m00()) + Math.abs(s.pose.m01()))));
        int colour = s.color, back = s.backgroundColor;
        if ((colour >>> 24) == 0) return s;
        if (l.own && (l.all || !vivid(colour))) colour = tinted(colour, Setting.Color.live(l.colour));
        colour = faded(colour, l.opacity);
        boolean shadow = l.shadow.equals("On") || !l.shadow.equals("Off") && s.dropShadow, plain = l.own && l.all;
        FormattedCharSequence text = s.text;
        if (plain || l.italic) {
            FormattedCharSequence was = text;
            text = sink -> was.accept((i, style, cp) -> sink.accept(i, changed(style, plain, l.italic), cp));
        }
        return new GuiTextRenderState(font, text, s.pose, s.x, s.y, colour, back, shadow, s.includeEmpty, s.scissor);
    }

    private static Style changed(Style s, boolean plain, boolean italic) {
        if (plain && s.getColor() != null) s = s.withColor((net.minecraft.network.chat.TextColor) null);
        return italic ? s.withItalic(true) : s;
    }

    private static int faded(int c, double percent) { return percent >= 100 ? c : Math.max(4, (int) Math.round((c >>> 24) * percent / 100)) << 24 | c & 0xFFFFFF; }

    /** A colour that says something, unlike white and the greys. */
    private static boolean vivid(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255, most = Math.max(r, Math.max(g, b)), least = Math.min(r, Math.min(g, b));
        return most > 0 && (most - least) / (float) most > .35f;
    }

    private static int tinted(int was, int to) {
        float bright = Math.max(was >> 16 & 255, Math.max(was >> 8 & 255, was & 255)) / 255f;
        return was & 0xFF000000 | Math.round((to >> 16 & 255) * bright) << 16 | Math.round((to >> 8 & 255) * bright) << 8 | Math.round((to & 255) * bright);
    }

    // -- size -------------------------------------------------------------------------------

    public static float size(Area a) { return a.look.on && a.sizing == Sizing.FREE ? (float) a.look.size / 100 : 1; }

    /** Draws a part of the game's HUD in its area, larger or smaller around a point of the screen. */
    public static void hud(Area a, GuiGraphicsExtractor g, float x, float y, Runnable draw) {
        float s = size(a);
        push(a);
        var pose = g.pose();
        if (s != 1) {
            pose.pushMatrix();
            pose.translate(x * (1 - s), y * (1 - s));
            pose.scale(s, s);
        }
        try {
            draw.run();
        } finally {
            if (s != 1) pose.popMatrix();
            pop();
        }
    }

    /** The GUI scale for the screen that is open, from the one in the options. */
    public static int guiScale(int options) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui == null) return options;
        Area a = of(mc.gui.screen());
        if (a == null || !a.look.on || a.sizing != Sizing.STEPS || a.look.step == 2) return options;
        // A menu needs some room, whatever is asked for.
        int most = Math.max(1, Math.min(mc.getWindow().getWidth() / 320, mc.getWindow().getHeight() / 240));
        return Math.clamp(options + a.look.step - 2, 1, Math.max(options, most));
    }

    /** After another screen has opened, or a size was changed. */
    public static void fit() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getWindow().getGuiScale() != mc.getWindow().calculateScale(mc.options.guiScale().get(), mc.isEnforceUnicode())) mc.resizeGui();
    }
}
