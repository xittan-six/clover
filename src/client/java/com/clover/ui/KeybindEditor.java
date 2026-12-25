package com.clover.ui;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every key in the mod on one page: a keyboard and a mouse showing what each key does, and
 * under them the list of things that can have one.
 *
 * Pick an action and press a key, or click one on the picture. A lit key already has an
 * action, and clicking it picks that action. Keys Minecraft itself uses carry a dot, because
 * both would fire.
 */
final class KeybindEditor {
    private static final int ROW_H = 30, GAP = 4, TAB_H = 18, TAB_W = 76, MIN_W = 186, PAD = 12, TITLE_H = 26, FOOT = 24;

    /** One key: where it sits in key widths from the top left, and its size. NONE for a key that cannot be bound. */
    private record Cap(int key, float x, float y, float w, float h, String label) { }
    /** A placed key, in screen units. */
    private record Spot(Cap cap, int x, int y, int w, int h) {
        boolean contains(int mx, int my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }

    private static final List<Cap> MAIN = new ArrayList<>(), NAV = new ArrayList<>(), MOUSE = new ArrayList<>();
    private static final float MAIN_W = 15, NAV_X = 15.4f, NAV_W = 3, MOUSE_W = 4.2f, KEYS_H = 6.3f;

    /** A run of keys from {@code x}; each entry is a scancode, a width and a label (null for the key's own name). */
    private static void row(List<Cap> to, float x, float y, Object... keys) {
        for (int i = 0; i < keys.length; i += 3) {
            float w = ((Number) keys[i + 1]).floatValue();
            to.add(new Cap((Integer) keys[i], x, y, w, 1, (String) keys[i + 2]));
            x += w;
        }
    }

    private static Object[] plain(int... keys) {
        Object[] out = new Object[keys.length * 3];
        for (int i = 0; i < keys.length; i++) {
            out[i * 3] = keys[i];
            out[i * 3 + 1] = 1;
        }
        return out;
    }

    static {
        int none = Keybinds.NONE;
        row(MAIN, 0, 0, none, 1, "Esc");
        row(MAIN, 2, 0, plain(InputConstants.KEY_F1, InputConstants.KEY_F2, InputConstants.KEY_F3, InputConstants.KEY_F4));
        row(MAIN, 6.5f, 0, plain(InputConstants.KEY_F5, InputConstants.KEY_F6, InputConstants.KEY_F7, InputConstants.KEY_F8));
        row(MAIN, 11, 0, plain(InputConstants.KEY_F9, InputConstants.KEY_F10, InputConstants.KEY_F11, InputConstants.KEY_F12));
        row(MAIN, 0, 1.3f, plain(InputConstants.KEY_GRAVE, InputConstants.KEY_1, InputConstants.KEY_2, InputConstants.KEY_3, InputConstants.KEY_4,
                InputConstants.KEY_5, InputConstants.KEY_6, InputConstants.KEY_7, InputConstants.KEY_8, InputConstants.KEY_9, InputConstants.KEY_0,
                InputConstants.KEY_MINUS, InputConstants.KEY_EQUALS));
        row(MAIN, 13, 1.3f, InputConstants.KEY_BACKSPACE, 2, "Back");
        row(MAIN, 0, 2.3f, InputConstants.KEY_TAB, 1.5, "Tab");
        row(MAIN, 1.5f, 2.3f, plain(InputConstants.KEY_Q, InputConstants.KEY_W, InputConstants.KEY_E, InputConstants.KEY_R, InputConstants.KEY_T,
                InputConstants.KEY_Y, InputConstants.KEY_U, InputConstants.KEY_I, InputConstants.KEY_O, InputConstants.KEY_P,
                InputConstants.KEY_LBRACKET, InputConstants.KEY_RBRACKET));
        row(MAIN, 13.5f, 2.3f, InputConstants.KEY_BACKSLASH, 1.5, null);
        row(MAIN, 0, 3.3f, InputConstants.KEY_CAPSLOCK, 1.75, "Caps");
        row(MAIN, 1.75f, 3.3f, plain(InputConstants.KEY_A, InputConstants.KEY_S, InputConstants.KEY_D, InputConstants.KEY_F, InputConstants.KEY_G,
                InputConstants.KEY_H, InputConstants.KEY_J, InputConstants.KEY_K, InputConstants.KEY_L, InputConstants.KEY_SEMICOLON, InputConstants.KEY_APOSTROPHE));
        row(MAIN, 12.75f, 3.3f, InputConstants.KEY_RETURN, 2.25, "Enter");
        row(MAIN, 0, 4.3f, InputConstants.KEY_LSHIFT, 2.25, "Shift");
        row(MAIN, 2.25f, 4.3f, plain(InputConstants.KEY_Z, InputConstants.KEY_X, InputConstants.KEY_C, InputConstants.KEY_V, InputConstants.KEY_B,
                InputConstants.KEY_N, InputConstants.KEY_M, InputConstants.KEY_COMMA, InputConstants.KEY_PERIOD, InputConstants.KEY_SLASH));
        row(MAIN, 12.25f, 4.3f, InputConstants.KEY_RSHIFT, 2.75, "Shift");
        row(MAIN, 0, 5.3f, InputConstants.KEY_LCONTROL, 1.5, "Ctrl", none, 1.25, "Win", InputConstants.KEY_LALT, 1.25, "Alt",
                InputConstants.KEY_SPACE, 7, "Space", InputConstants.KEY_RALT, 1.25, "Alt", none, 1.25, "Win", InputConstants.KEY_RCONTROL, 1.5, "Ctrl");
        row(NAV, NAV_X, 0, InputConstants.KEY_PRINTSCREEN, 1, "Prt", InputConstants.KEY_SCROLLLOCK, 1, "Scr", InputConstants.KEY_PAUSE, 1, "Pse");
        row(NAV, NAV_X, 1.3f, InputConstants.KEY_INSERT, 1, "Ins", InputConstants.KEY_HOME, 1, "Hm", InputConstants.KEY_PAGEUP, 1, "PU");
        row(NAV, NAV_X, 2.3f, InputConstants.KEY_DELETE, 1, "Del", InputConstants.KEY_END, 1, "End", InputConstants.KEY_PAGEDOWN, 1, "PD");
        row(NAV, NAV_X + 1, 4.3f, InputConstants.KEY_UP, 1, "↑");
        row(NAV, NAV_X, 5.3f, InputConstants.KEY_LEFT, 1, "←", InputConstants.KEY_DOWN, 1, "↓", InputConstants.KEY_RIGHT, 1, "→");
        // The two main buttons play the game, so they are shown but never taken.
        MOUSE.add(new Cap(none, .5f, .3f, 1.35f, 2.2f, "L"));
        MOUSE.add(new Cap(none, 2.35f, .3f, 1.35f, 2.2f, "R"));
        MOUSE.add(new Cap(Keybinds.mouse(InputConstants.MOUSE_BUTTON_MIDDLE), 1.7f, .75f, .8f, 1.35f, null));
        MOUSE.add(new Cap(Keybinds.mouse(InputConstants.MOUSE_BUTTON_5), .1f, 2.7f, 1.15f, .8f, null));
        MOUSE.add(new Cap(Keybinds.mouse(InputConstants.MOUSE_BUTTON_4), .1f, 3.6f, 1.15f, .8f, null));
    }

    /** Kept when the menu closes: the two lists are the same page to a player. */
    private static boolean showAll = true;

    /** One placed tile, relative to the page. */
    private record Cell(int x, int y, int w, Setting.Bind bind) { }
    private List<Cell> cells = List.of();
    private int height, bound;
    private List<Setting.Bind> builtFrom;
    private Object builtKeys;
    private boolean builtAll;
    private String builtQuery = "";
    private int builtWidth;

    // ── geometry ──────────────────────────────────────────────────────────────

    private static boolean nav(int w) { return unit(w, true) >= 16; }
    private static float unit(int w, boolean nav) {
        return Math.min(25, (w - PAD * 2) / ((nav ? NAV_X + NAV_W : MAIN_W) + .7f + MOUSE_W));
    }
    private static float unit(int w) { return unit(w, nav(w)); }
    private static int boardH(int w) { return TITLE_H + Math.round(KEYS_H * unit(w)) + FOOT; }
    private static float mouseX(int w) { return (nav(w) ? NAV_X + NAV_W : MAIN_W) + .7f; }

    private List<Spot> spots = List.of();
    private int spotsX, spotsY, spotsW = -1;

    private List<Spot> spots(int x, int y, int w) {
        if (spotsW == w && spotsX == x && spotsY == y) return spots;
        spotsX = x; spotsY = y; spotsW = w;
        List<Spot> out = new ArrayList<>();
        float u = unit(w);
        // What is left over on a wide page goes either side.
        float ox = x + (w - u * (mouseX(w) + MOUSE_W)) / 2, oy = y + TITLE_H;
        for (Cap c : MAIN) out.add(place(c, ox, oy, u));
        if (nav(w)) for (Cap c : NAV) out.add(place(c, ox, oy, u));
        for (Cap c : MOUSE) out.add(place(c, ox + mouseX(w) * u, oy, u));
        return spots = out;
    }

    private static Spot place(Cap c, float ox, float oy, float u) {
        int x = Math.round(ox + c.x() * u), y = Math.round(oy + c.y() * u);
        return new Spot(c, x, y, Math.round(ox + (c.x() + c.w()) * u) - x - 2, Math.round(oy + (c.y() + c.h()) * u) - y - 2);
    }

    private void build(Setting.Binds binds, int w, String query) {
        List<Setting.Bind> all = binds.binds().get();
        Object keys = Keybinds.all();
        if (all == builtFrom && keys == builtKeys && showAll == builtAll && w == builtWidth && query.equals(builtQuery)) return;
        builtFrom = all; builtKeys = keys; builtAll = showAll; builtWidth = w; builtQuery = query;
        String find = SettingsSearch.normalize(query);
        int columns = Math.max(1, (w + GAP) / (MIN_W + GAP)), tileW = (w - GAP * (columns - 1)) / columns;
        List<Cell> next = new ArrayList<>();
        int y = boardH(w) + 8 + TAB_H + 8, column = 0;
        bound = boundCount(all);
        for (Setting.Bind bind : all) {
            boolean set = Keybinds.get(bind.id()) != Keybinds.NONE;
            if (!find.isEmpty() ? !SettingsSearch.matches(find, bind.name() + " " + bind.where() + " " + bind.group()) : !showAll && !set) continue;
            next.add(new Cell(column * (tileW + GAP), y, tileW, bind));
            if (++column == columns) { column = 0; y += ROW_H + GAP; }
        }
        if (column != 0) y += ROW_H + GAP;
        cells = next;
        height = next.isEmpty() ? y + 46 : y;
    }

    int height(Setting.Binds binds, int w, String query) {
        build(binds, w, query);
        return height;
    }

    /** How many keys are set, for the page header. */
    static int boundCount(List<Setting.Bind> binds) {
        int count = 0;
        for (Setting.Bind bind : binds) if (Keybinds.get(bind.id()) != Keybinds.NONE) count++;
        return count;
    }

    // ── what a key does ───────────────────────────────────────────────────────

    private Setting.Bind owner(int key) {
        if (key != Keybinds.NONE && builtFrom != null) for (Setting.Bind bind : builtFrom) if (Keybinds.get(bind.id()) == key) return bind;
        return null;
    }

    private Map<Integer, String> game = Map.of();
    private long gameAt;

    /** What Minecraft and other mods have on each key, from the game's own Controls. Asked again every second. */
    private String inGame(int key) {
        long now = System.currentTimeMillis();
        if (now - gameAt > 1000) {
            gameAt = now;
            Map<Integer, String> next = new HashMap<>();
            for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
                if (k.isUnbound() || k.getName().startsWith("key.clover.")) continue;
                InputConstants.Key held = KeyMappingHelper.getBoundKeyOf(k);
                int id = held.getType() == InputConstants.Type.MOUSE ? Keybinds.mouse(held.getValue()) : held.getValue();
                next.merge(id, Component.translatable(k.getName()).getString(), (a, b) -> a + ", " + b);
            }
            game = next;
        }
        return game.get(key);
    }

    private static String name(Cap cap) {
        if (cap.key() == Keybinds.NONE) return cap.label().equals("L") ? "Left click" : cap.label().equals("R") ? "Right click" : cap.label();
        return Keybinds.isMouse(cap.key()) ? "Mouse " + Keybinds.label(cap.key()).substring(1)
                : InputConstants.Type.KEYBOARD.getOrCreate(cap.key()).getDisplayName().getString();
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    /** Fades by key, tab or action, so a sweep across the keyboard does not flicker. */
    private final Map<Object, Anim> fades = new HashMap<>();

    private Anim fade(Object key, boolean on) {
        Anim a = fades.computeIfAbsent(key, k -> new Anim(0));
        a.to(on ? 1f : 0f, Theme.EASE_FAST);
        return a;
    }

    void draw(GuiGraphicsExtractor g, Font font, Setting.Binds binds, int x, int y, int w, String binding,
              String query, int top, int bottom, int mx, int my) {
        build(binds, w, query);
        if (my < top || my >= bottom) mx = my = -10_000;
        if (y + boardH(w) > top) board(g, font, x, y, w, binding, mx, my);
        boolean searching = !query.isBlank();
        int ty = y + boardH(w) + 8;
        tab(g, font, "All " + builtFrom.size(), "all", x, ty, showAll && !searching, mx, my);
        tab(g, font, "Set " + bound, "set", x + TAB_W + GAP, ty, !showAll && !searching, mx, my);
        if (cells.isEmpty()) {
            Chrome.card(g, x, ty + TAB_H + 8, w, 40, 0);
            Draw.textCentered(g, font, searching ? "No matching keys" : "No keys set yet", x + w / 2, ty + TAB_H + 24, Theme.muted());
        }
        for (Cell cell : cells) {
            int cx = x + cell.x(), cy = y + cell.y();
            if (cy + ROW_H <= top || cy >= bottom) continue;
            g.nextStratum();
            Setting.Bind bind = cell.bind();
            boolean listening = bind.id().equals(binding);
            Anim h = fade(bind.id(), listening || Chrome.contains(cx, cy, cell.w(), ROW_H, mx, my));
            Chrome.card(g, cx, cy, cell.w(), ROW_H, h.value());
            if (listening) Draw.roundedRing(g, cx, cy, cell.w(), ROW_H, Theme.RADIUS, Theme.accent());
            int chipX = cx + cell.w() - Keybinds.CHIP_W - 8, room = chipX - cx - 16;
            boolean two = !bind.where().isEmpty();
            Draw.text(g, font, Draw.fit(font, bind.name(), room), cx + 10, cy + (two ? 6 : 11), Theme.text());
            if (two) Draw.text(g, font, Draw.fit(font, bind.where(), room), cx + 10, cy + 17, Theme.muted());
            Keybinds.chip(g, font, bind.id(), chipX, cy + (ROW_H - Keybinds.CHIP_H) / 2, h.value(), h.rising(), listening, true);
        }
    }

    private void tab(GuiGraphicsExtractor g, Font font, String label, String key, int x, int y, boolean selected, int mx, int my) {
        float h = fade("tab:" + key, Chrome.contains(x, y, TAB_W, TAB_H, mx, my)).value();
        Draw.roundedRect(g, x, y, TAB_W, TAB_H, Theme.RADIUS_SM, selected ? Draw.alpha(Theme.accent(), .2f) : Draw.alpha(Theme.hover(), .3f + .4f * h));
        Draw.textCentered(g, font, label, x + TAB_W / 2, y + 5, selected ? Theme.accent() : Draw.lerp(Theme.muted(), Theme.text(), h));
    }

    private void board(GuiGraphicsExtractor g, Font font, int x, int y, int w, String binding, int mx, int my) {
        int h = boardH(w);
        Chrome.card(g, x, y, w, h, 0);
        Setting.Bind picked = null;
        for (Setting.Bind bind : builtFrom) if (bind.id().equals(binding)) picked = bind;
        Draw.textBold(g, font, picked == null ? "Your keys" : "Choose a key for " + picked.name(), x + PAD, y + 9, picked == null ? Theme.text() : Theme.accent());
        legend(g, font, x + w - PAD, y + 9);

        float u = unit(w);
        List<Spot> placed = spots(x, y, w);
        // The mouse's body, under its buttons.
        int bx = Math.round(x + (w - u * (mouseX(w) + MOUSE_W)) / 2 + (mouseX(w) + .3f) * u), by = Math.round(y + TITLE_H + .1f * u);
        int bw = Math.round(3.6f * u), bh = Math.round(6 * u);
        Draw.roundedRect(g, bx, by, bw, bh, Math.round(1.1f * u), Draw.alpha(Theme.input(), .75f));
        Draw.roundedRing(g, bx, by, bw, bh, Math.round(1.1f * u), Draw.alpha(Theme.line(), .9f));
        Draw.leaf(g, bx + bw / 2, by + Math.round(4.4f * u), Math.round(u * .8f), Draw.alpha(Theme.accent(), .35f));
        g.nextStratum();

        Spot over = null;
        var window = Minecraft.getInstance().getWindow();
        for (Spot s : placed) {
            int key = s.cap().key();
            boolean hot = s.contains(mx, my);
            if (hot) over = s;
            Setting.Bind owner = owner(key);
            float a = fade(s.cap(), hot && key != Keybinds.NONE).value();
            float lit = fade("lit" + System.identityHashCode(s.cap()), owner != null).value();
            float down = fade("down" + System.identityHashCode(s.cap()), key != Keybinds.NONE && Keybinds.isDown(window, key)).value();
            int r = Math.max(2, Math.round(u * .2f)), kh = s.h(), ky = s.y() + Math.round(down);
            boolean mine = picked != null && owner == picked;
            Draw.roundedRect(g, s.x(), s.y() + 1, s.w(), kh, r, Draw.alpha(Theme.shadow(), .7f));
            Draw.gradient(g, s.x(), ky, s.w(), kh - 1, r, Draw.alpha(Draw.lerp(Theme.raised(), Theme.hover(), a), key == Keybinds.NONE ? .4f : .95f),
                    Draw.alpha(Theme.surface(), key == Keybinds.NONE ? .4f : .95f), true);
            if (lit > .01f) Draw.gradient(g, s.x(), ky, s.w(), kh - 1, r, Draw.alpha(Theme.accent(), lit), Draw.alpha(Theme.accent2(), lit), true);
            float glow = Math.max(a, Math.max(down, mine ? .6f + .4f * (float) Math.sin(System.currentTimeMillis() / 160.0) : 0));
            Draw.roundedRing(g, s.x(), ky, s.w(), kh - 1, r, Draw.lerp(Draw.alpha(Theme.text(), .10f), mine ? Theme.text() : Theme.accent(), glow));
            String label = s.cap().label() != null ? s.cap().label() : Keybinds.label(key);
            if (font.width(label) <= s.w() - 2)
                Draw.textCentered(g, font, label, s.x() + s.w() / 2, ky + (kh - 9) / 2, key == Keybinds.NONE ? Theme.dim()
                        : Draw.lerp(Draw.lerp(Theme.muted(), Theme.text(), a), Theme.onAccent(), lit));
            if (inGame(key) != null) {
                int mark = lit > .5f ? Theme.onAccent() : Theme.crown();
                // Small keys have no corner to spare beside the letter, so the mark goes under it.
                if (u < 18) Draw.rect(g, s.x() + s.w() / 2 - 2, ky + kh - 2, 4, 1, mark);
                else Draw.roundedRect(g, s.x() + s.w() - 5, ky + 2, 3, 3, 1, mark);
            }
        }
        Draw.text(g, font, Draw.fit(font, hint(over, picked), w - PAD * 2), x + PAD, y + h - 15, Theme.muted());
    }

    private static void legend(GuiGraphicsExtractor g, Font font, int right, int y) {
        String game = "Used by Minecraft", ours = "Clover";
        int x = right - font.width(game);
        Draw.text(g, font, game, x, y, Theme.muted());
        Draw.roundedRect(g, x - 8, y + 2, 4, 4, 2, Theme.crown());
        x -= 18 + font.width(ours);
        Draw.text(g, font, ours, x, y, Theme.muted());
        Draw.roundedRect(g, x - 10, y + 1, 6, 6, 2, Theme.accent());
    }

    private String hint(Spot over, Setting.Bind picked) {
        if (over == null) return picked == null ? "Pick an action below, then press a key or click one here." : "Press it, or click it here. Esc clears the key.";
        int key = over.cap().key();
        String name = name(over.cap());
        if (key == Keybinds.NONE) return name + " can't be set.";
        Setting.Bind owner = owner(key);
        String game = inGame(key);
        if (owner != null && owner != picked) {
            if (picked == null) return name + ": " + owner.name() + ". Click to change it, right-click to clear.";
            return owner.id().equals(Keybinds.OPEN_MENU) ? name + " opens this menu, so it can't be taken." : name + " is " + owner.name() + " now. Clicking moves it.";
        }
        return game != null ? name + ": Minecraft uses it for " + game + "." : name + " is free.";
    }

    // ── input ─────────────────────────────────────────────────────────────────

    /** The key on the picture under a click, or NONE. */
    int keyAt(int x, int y, int w, int mx, int my) {
        for (Spot s : spots(x, y, w)) if (s.contains(mx, my)) return s.cap().key();
        return Keybinds.NONE;
    }

    /** The action a key on the picture has, or null. */
    String actionOn(int key) {
        Setting.Bind owner = owner(key);
        return owner == null ? null : owner.id();
    }

    /** The action a click on the list wants set, or null. */
    String click(Setting.Binds binds, int x, int y, int w, String query, int mx, int my) {
        build(binds, w, query);
        int ty = y + boardH(w) + 8;
        if (Chrome.contains(x, ty, TAB_W, TAB_H, mx, my)) showAll = true;
        else if (Chrome.contains(x + TAB_W + GAP, ty, TAB_W, TAB_H, mx, my)) showAll = false;
        else for (Cell cell : cells)
            if (Chrome.contains(x + cell.x(), y + cell.y(), cell.w(), ROW_H, mx, my)) return cell.bind().id();
        return null;
    }
}
