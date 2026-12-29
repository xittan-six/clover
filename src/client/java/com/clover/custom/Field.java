package com.clover.custom;

import com.mojang.blaze3d.platform.InputConstants;
import com.clover.ui.Anim;
import com.clover.ui.Draw;
import com.clover.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.KeyEvent;

import java.util.function.Consumer;

/**
 * A one-line text field drawn with the rest of the screen, not a vanilla EditBox: an
 * EditBox is a widget with its own bounds, and this screen recomputes every position each
 * frame, like every hit test in the menus. Caret, arrows, Home/End, Ctrl+A/C/V/Backspace.
 */
public final class Field {

    public String text = "";
    public int caret;
    public boolean focused;
    /** Ctrl+A: the next edit replaces everything. */
    private boolean all;
    private final int max;
    private final Consumer<String> changed;
    private final Draw.Caret blink = new Draw.Caret();
    private final Anim focus = new Anim(), hot = new Anim();
    private int scroll;

    public Field(int max, Consumer<String> changed) {
        this.max = max;
        this.changed = changed;
    }

    public void set(String value) {
        text = value == null ? "" : value;
        caret = text.length();
        all = false;
    }

    public void draw(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h, String placeholder, int mx, int my) {
        float f = focus.to(focused ? 1 : 0, Theme.EASE_FAST);
        float o = hot.to(Picker.in(x, y, w, h, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, h, 5, Draw.lerp(Theme.input(), Theme.hover(), o * (1 - f) * .6f));
        if (f > .01f) Draw.roundedRing(g, x, y, w, h, 5, Draw.alpha(Theme.accent(), f));
        int pad = 6, room = w - pad * 2, ty = y + (h - 8) / 2;
        if (text.isEmpty()) {
            Draw.text(g, font, Draw.fit(font, placeholder, room), x + pad, ty, Theme.dim());
            if (focused && blink.on(text, caret)) Draw.rect(g, x + pad, ty - 1, 1, 10, Theme.text());
            return;
        }
        // Keep the caret in view: scroll is how many pixels of the text are off the left.
        int caretPx = font.width(text.substring(0, caret));
        if (caretPx - scroll > room - 2) scroll = caretPx - room + 2;
        if (caretPx - scroll < 0) scroll = caretPx;
        scroll = Math.max(0, Math.min(scroll, Math.max(0, font.width(text) - room + 2)));
        g.enableScissor(x + 2, y, x + w - 2, y + h);
        try {
            if (all && focused) Draw.rect(g, x + pad - scroll, ty - 1, font.width(text), 10, Draw.alpha(Theme.accent(), .35f));
            Draw.text(g, font, text, x + pad - scroll, ty, Theme.text());
            if (focused && blink.on(text, caret)) Draw.rect(g, x + pad - scroll + caretPx, ty - 1, 1, 10, Theme.text());
        } finally {
            g.disableScissor();
        }
    }

    /** Put text at the caret, for the code chips under the name field. */
    public void insert(String s) {
        if (all) { text = ""; caret = 0; all = false; }
        if (text.length() + s.length() > max) return;
        text = text.substring(0, caret) + s + text.substring(caret);
        caret += s.length();
        changed.accept(text);
    }

    public boolean typed(char c) {
        if (!focused || c < 32 || c == 127) return false;
        insert(String.valueOf(c));
        return true;
    }

    public boolean key(KeyEvent e) {
        if (!focused) return false;
        boolean ctrl = e.hasControlDownWithQuirk();
        int k = e.key();
        if (e.isSelectAll()) { all = true; caret = text.length(); return true; }
        if (e.isCopy()) { Minecraft.getInstance().keyboardHandler.setClipboard(text); return true; }
        if (e.isPaste()) {
            String clip = Minecraft.getInstance().keyboardHandler.getClipboard().replaceAll("[\\r\\n\\t]", "");
            insert(clip.length() > max ? clip.substring(0, max) : clip);
            return true;
        }
        switch (k) {
            case InputConstants.KEY_BACKSPACE -> {
                if (all) { text = ""; caret = 0; all = false; changed.accept(text); }
                else if (caret > 0) {
                    int from = ctrl ? wordStart(caret) : caret - 1;
                    text = text.substring(0, from) + text.substring(caret);
                    caret = from;
                    changed.accept(text);
                }
            }
            case InputConstants.KEY_DELETE -> {
                if (all) { text = ""; caret = 0; all = false; changed.accept(text); }
                else if (caret < text.length()) { text = text.substring(0, caret) + text.substring(caret + 1); changed.accept(text); }
            }
            case InputConstants.KEY_LEFT -> { all = false; caret = Math.max(0, ctrl ? wordStart(caret) : caret - 1); }
            case InputConstants.KEY_RIGHT -> { all = false; caret = Math.min(text.length(), caret + 1); }
            case InputConstants.KEY_HOME -> { all = false; caret = 0; }
            case InputConstants.KEY_END -> { all = false; caret = text.length(); }
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER, InputConstants.KEY_ESCAPE -> focused = false;
            default -> { return k != InputConstants.KEY_TAB; }                // swallow everything but Tab while typing
        }
        return true;
    }

    private int wordStart(int from) {
        int i = from;
        while (i > 0 && text.charAt(i - 1) == ' ') i--;
        while (i > 0 && text.charAt(i - 1) != ' ') i--;
        return i;
    }

    /** Click inside: focus and put the caret under the mouse. */
    public void clickAt(Font font, int x, int mx) {
        focused = true;
        all = false;
        int rel = mx - (x + 6) + scroll;
        caret = font.plainSubstrByWidth(text, Math.max(0, rel)).length();
    }
}
