package com.clover.craft;

import com.clover.hud.TrackerHud;
import com.clover.ui.Draw;
import com.clover.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** What everything you starred takes in total, and how it is drawn on the HUD and beside your inventory. */
final class Totals {
    private Totals() { }

    /** One material, the name of the item the next ones are for, or a plain line of text when {@code id} is null. */
    record Line(String id, String name, String value, long more, boolean some, boolean title) {
        Line(String id, String name, String value, long more, boolean some) { this(id, name, value, more, some, false); }

        boolean ready() { return more == 0; }
    }

    /** What the list is for. */
    record Item(String id, String name) { }

    record Count(List<Item> items, List<Line> lines) { }

    static final int ROW = 12, ICON = 10, SLOT = 18, PAD = 5, LABEL = 12;
    private static final Line NOTHING = new Line(null, "You have everything", "", 0, true);
    private static final int COUNT_EVERY_MS = 250;
    private static Count counted = new Count(List.of(), List.of());
    private static long countedAt;

    /** Count again on the next frame: something was starred, or the inventory was opened. */
    static void changed() { countedAt = 0; }

    static Count count() {
        long now = System.currentTimeMillis();
        if (now - countedAt < COUNT_EVERY_MS) return counted;
        countedAt = now;
        List<Item> items = new ArrayList<>();
        List<Line> lines = new ArrayList<>();
        boolean several = RecipeHud.favorites().size() > 1;
        Breakdown all = new Breakdown(Materials::have, RecipeHud.enchanted());
        for (RecipeHud.Favorite f : RecipeHud.favorites()) {
            Recipes.Recipe r = f.recipe();
            if (r == null) continue;
            items.add(new Item(f.id, Recipes.known(f.id).name() + (f.times > 1 ? " §7x" + RecipeHud.number(f.times) : "")));
            if (RecipeHud.totals()) {
                all.add(r, f.times);
                continue;
            }
            List<Line> own = new ArrayList<>();
            r.materials(f.times).forEach((id, need) -> add(own, id, Materials.have(id), need));
            if (several) lines.add(new Line(f.id, items.getLast().name(), "", 0, true, true));
            lines.addAll(own.isEmpty() ? List.of(NOTHING) : own);
        }
        if (RecipeHud.totals()) {
            for (Breakdown.Total t : all.totals()) add(lines, t.id(), t.have(), t.need());
            // What is still to get comes first.
            lines.sort(Comparator.comparing(Line::ready));
        }
        if (lines.isEmpty()) lines.add(NOTHING);
        return counted = new Count(items, lines);
    }

    private static void add(List<Line> to, String id, long have, long need) {
        if (have < need || !RecipeHud.onlyMissing())
            to.add(new Line(id, Recipes.known(id).name(), RecipeHud.number(have) + "/" + RecipeHud.number(need), Math.max(0, need - have), have > 0));
    }

    // ── sizes ────────────────────────────────────────────────────────────────

    static int width(Font font, Line l) {
        return (l.id() == null ? 0 : ICON + 3) + font.width(l.name()) + 14 + font.width(l.value());
    }

    /** The least width for the heading: the item's name, or a few of the items' icons. */
    static int headWidth(Font font, List<Item> items) {
        return items.size() == 1 ? 22 + font.width(items.getFirst().name()) : Math.min(items.size(), 5) * SLOT;
    }

    private static int across(int w) { return Math.max(1, w / SLOT); }

    static int headHeight(List<Item> items, int w) {
        return Math.ceilDiv(Math.max(1, items.size()), across(w)) * SLOT + 3;
    }

    /** Which item of the heading is at this place in it, or null. */
    static Item itemAt(List<Item> items, int w, double hx, double hy) {
        if (hx < 0 || hy < 0 || hx >= w || hy >= headHeight(items, w) - 3) return null;
        if (items.size() == 1) return items.getFirst();
        int column = (int) hx / SLOT, i = (int) hy / SLOT * across(w) + column;
        return column < across(w) && i < items.size() ? items.get(i) : null;
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    /** One item by its icon and underlined name, several by their icons. */
    static void head(GuiGraphicsExtractor g, Font font, List<Item> items, int x, int y, int w) {
        if (items.size() == 1) {
            Item only = items.getFirst();
            String name = Draw.fit(font, only.name(), w - 22);
            g.item(Recipes.stack(only.id()), x, y);
            Draw.text(g, font, name, x + 21, y + 3, Theme.text());
            Draw.rect(g, x + 21, y + 14, font.width(name) + 1, 1, Theme.accent());
            return;
        }
        for (int i = 0; i < items.size(); i++)
            g.item(Recipes.stack(items.get(i).id()), x + i % across(w) * SLOT + 1, y + i / across(w) * SLOT);
    }

    static void box(GuiGraphicsExtractor g, Font font, int x, int y, int w, int h) {
        Draw.roundedRect(g, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.bg(), .45f));
        Draw.roundedRing(g, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .45f));
        Draw.text(g, font, RecipeHud.totals() ? "Total items" : "Materials", x + PAD, y + 4, TrackerHud.labelColour());
    }

    static void row(GuiGraphicsExtractor g, Font font, Line l, int x, int y, int w) {
        int right = x + w - font.width(l.value()), left = x;
        if (l.id() != null) {
            g.pose().pushMatrix();
            g.pose().translate(x, y + 1);
            g.pose().scale(ICON / 16f, ICON / 16f);
            g.item(Recipes.stack(l.id()), 0, 0);
            g.pose().popMatrix();
            left += ICON + 3;
        }
        String name = Draw.fit(font, l.name(), right - left - 4);
        Draw.text(g, font, name, left, y + 2, Theme.text());
        if (l.title()) Draw.rect(g, left, y + 11, font.width(name), 1, Theme.accent());
        Draw.text(g, font, l.value(), right, y + 2, l.ready() ? Theme.pos() : l.some() ? Theme.text() : TrackerHud.labelColour());
    }
}
