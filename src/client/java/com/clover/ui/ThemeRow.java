package com.clover.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The palette swatches parked at the foot of a sidebar.
 *
 * Owns its own layout, drawing, hit testing and animation so any screen can drop it
 * in with three calls. Every screen that has a sidebar wants it in the same place.
 * Each swatch shows a palette's two accents as a gradient, so the colour is the label;
 * the name appears for whatever the cursor is over.
 */
public final class ThemeRow {

    private static final int SIZE = 16;
    private static final int GAP = 6;

    private final List<Sw> swatches = new ArrayList<>();
    private final Map<String, Anim> anims = new HashMap<>();
    private int sidebarW = 150;

    private record Sw(Palette palette, int x, int y) {
    }

    private int perRow() {
        return Math.max(1, (sidebarW - 24 + GAP) / (SIZE + GAP));
    }

    /** Height this block needs, so a caller can leave room above it. */
    public static int height() {
        int rows = (Palette.ALL.size() + 4) / 5;
        return rows * (SIZE + GAP) - GAP + 44;
    }

    public void layout(int panelX, int panelY, int panelH) {
        layout(panelX, panelY, panelH, Theme.SIDEBAR_W);
    }

    public void layout(int panelX, int panelY, int panelH, int sidebarWidth) {
        sidebarW = sidebarWidth;
        swatches.clear();
        int per = perRow();
        int rows = (Theme.palettes().size() + per - 1) / per;
        int top = panelY + panelH - (rows * (SIZE + GAP) - GAP) - 24;
        for (int i = 0; i < Theme.palettes().size(); i++) {
            swatches.add(new Sw(Theme.palettes().get(i),
                    panelX + 12 + (i % per) * (SIZE + GAP),
                    top + (i / per) * (SIZE + GAP)));
        }
    }

    public void draw(GuiGraphicsExtractor g, Font font, int panelX, int mouseX, int mouseY) {
        if (swatches.isEmpty()) return;
        int top = swatches.getFirst().y();

        Draw.gradient(g, panelX + 10, top - 24, sidebarW - 20, 1, 0, Draw.alpha(Theme.line(), 0f), Theme.line(), false);
        Chrome.sectionLabel(g, font, "THEME", panelX + 12, top - 15);

        String hovered = null;
        for (Sw sw : swatches) {
            boolean selected = sw.palette == Theme.palette();
            boolean over = contains(sw.x, sw.y, SIZE, SIZE, mouseX, mouseY);
            if (over) hovered = sw.palette.name();

            float a = anims.computeIfAbsent(sw.palette.name(), k -> new Anim())
                    .to(selected ? 1f : (over ? 0.55f : 0f), Theme.EASE_FAST);

            int r = SIZE / 2;
            if (a > 0.01f) {
                Draw.roundedRing(g, sw.x - 2, sw.y - 2, SIZE + 4, SIZE + 4, r + 2,
                        Draw.alpha(selected ? Theme.accent() : Theme.text(), 0.25f + 0.65f * a));
            }
            Draw.roundedRect(g, sw.x, sw.y, SIZE, SIZE, r, sw.palette.bg());
            Draw.gradient(g, sw.x + 3, sw.y + 3, SIZE - 6, SIZE - 6, r - 3,
                    sw.palette.accentColor(), sw.palette.accent2Color(), true);
        }

        String label = hovered != null ? hovered : Theme.palette().name();
        Draw.text(g, font, Draw.fit(font, label, sidebarW - 24),
                panelX + 12, swatches.getLast().y() + SIZE + 6,
                hovered != null ? Theme.text() : Theme.muted());
    }

    public boolean click(int mx, int my) {
        for (Sw sw : swatches) {
            if (contains(sw.x, sw.y, SIZE, SIZE, mx, my)) {
                Theme.set(sw.palette);
                UiSounds.selected(sw.palette);
                return true;
            }
        }
        return false;
    }

    private static boolean contains(int x, int y, int w, int h, int px, int py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
