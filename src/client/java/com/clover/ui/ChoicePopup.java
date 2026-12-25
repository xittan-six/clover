package com.clover.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * The list a {@link Setting.Choice} field opens: every option, the current one ticked.
 *
 * Choices used to cycle on click, which is fine for two options and a guessing game for
 * seven: you could not see what came next, or get back to the one you passed without going
 * round again. This shows them all. Right-click on the field still steps backward, for
 * anyone who liked cycling.
 *
 * Opens as a short reveal downward (or upward, when the page runs out below), scrolls when
 * there are more than {@link #MAX_ROWS}, and closes on a pick, a click elsewhere or Escape.
 * An option named after a palette carries that palette's colour, so the theme list shows
 * the themes rather than only naming them.
 */
final class ChoicePopup {
    private static final int ROW = 16, MAX_ROWS = 8, PAD = 3, OPEN_MS = 170;

    private Setting.Choice choice;
    private long openedAt;
    private int x, y, w, h, rows, scroll;
    private boolean up;
    private final Anim hoverY = new Anim();
    private boolean hoverSeen;

    Setting.Choice choice() { return choice; }

    boolean open() { return choice != null; }

    void open(Setting.Choice c) {
        choice = c;
        openedAt = System.nanoTime();
        hoverSeen = false;
        int i = Math.max(0, c.options().indexOf(c.get().get()));
        scroll = Math.max(0, Math.min(i - MAX_ROWS / 2, c.options().size() - MAX_ROWS));
        if (c.options().size() <= MAX_ROWS) scroll = 0;
    }

    void close() {
        choice = null;
    }

    /** 0..1 through the opening, for the field's chevron to turn with it. */
    float progress() {
        return choice == null ? 0f : Anim.outQuint(Anim.since(openedAt, OPEN_MS));
    }

    /** Under the field, right-aligned with it; above it when there is no room below. */
    void layout(Font font, int fieldX, int fieldY, int fieldW, int fieldH, int minX, int maxX, int top, int bottom) {
        if (choice == null) return;
        int widest = 0;
        for (String o : choice.options()) widest = Math.max(widest, font.width(o));
        w = Math.max(fieldW, Math.min(240, widest + 34));
        rows = Math.min(MAX_ROWS, choice.options().size());
        h = rows * ROW + PAD * 2;
        x = Math.max(minX, Math.min(fieldX + fieldW - w, maxX - w));
        y = fieldY + fieldH + 3;
        up = y + h > bottom && fieldY - h - 3 >= top;
        if (up) y = fieldY - h - 3;
        y = Math.max(top, Math.min(y, bottom - h));
    }

    void draw(GuiGraphicsExtractor g, Font font, int mx, int my) {
        if (choice == null || rows == 0) return;
        float t = progress();
        g.nextStratum();
        float old = Draw.opacity(Draw.opacity() * Math.min(1f, .2f + t));
        int shown = Math.max(4, Math.round(h * (.55f + .45f * t)));
        int top = up ? y + h - shown : y;
        Draw.shadow(g, x, top, w, shown, Theme.RADIUS, 1f);
        Draw.box(g, x, top, w, shown, Theme.RADIUS, Draw.lerp(Theme.surface(), Theme.bg(), .15f), Theme.borderHot());
        g.enableScissor(x + 1, top + 1, x + w - 1, top + shown - 1);
        try {
            String current = choice.get().get();
            int hovered = -1;
            for (int i = 0; i < rows; i++) {
                int ry = top + PAD + i * ROW - (up ? 0 : 0);
                if (mx >= x && mx < x + w && my >= ry && my < ry + ROW) hovered = i;
            }
            if (hovered >= 0) {
                int target = top + PAD + hovered * ROW;
                if (!hoverSeen) hoverY.set(target);
                hoverSeen = true;
                int hy = Math.round(hoverY.to(target, 30f));
                Draw.roundedRect(g, x + 3, hy, w - 6, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .9f));
            } else hoverSeen = false;
            for (int i = 0; i < rows; i++) {
                int index = i + scroll;
                if (index >= choice.options().size()) break;
                String option = choice.options().get(index);
                int ry = top + PAD + i * ROW;
                boolean selected = option.equals(current);
                boolean hot = i == hovered;
                int tx = x + 9;
                Palette palette = palette(option);
                if (palette != null) {
                    Draw.gradient(g, tx, ry + 4, 8, 8, 4, palette.accentColor(), palette.accent2Color(), true);
                    tx += 13;
                }
                Draw.text(g, font, Draw.fit(font, option, w - (tx - x) - 20), tx, ry + 4,
                        selected ? Theme.accent() : hot ? Theme.text() : Theme.muted());
                if (selected) Draw.check(g, x + w - 15, ry + 4, Theme.accent());
            }
            if (choice.options().size() > rows) {
                int max = choice.options().size() - rows;
                Draw.scrollbar(g, x + w - 4, top + 3, shown - 6, max * ROW, scroll * ROW, .5f);
            }
        } finally {
            g.disableScissor();
            Draw.opacity(old);
        }
    }

    private static Palette palette(String name) {
        for (Palette p : Theme.palettes()) if (p.name().equals(name)) return p;
        return null;
    }

    /** True if the click was the popup's, whether it picked something or not. */
    boolean click(int mx, int my) {
        if (choice == null) return false;
        if (mx < x || mx >= x + w || my < y || my >= y + h) return false;
        int i = (my - y - PAD) / ROW;
        if (my >= y + PAD && i >= 0 && i < rows) {
            int index = i + scroll;
            if (index < choice.options().size()) choice.set().accept(choice.options().get(index));
            close();
        }
        return true;
    }

    boolean contains(double mx, double my) {
        return choice != null && mx >= x && mx < x + w && my >= y && my < y + h;
    }

    boolean scrolled(double mx, double my, double amount) {
        if (!contains(mx, my)) return false;
        int max = Math.max(0, choice.options().size() - rows);
        scroll = Math.max(0, Math.min(max, scroll - (int) Math.signum(amount)));
        return true;
    }
}
