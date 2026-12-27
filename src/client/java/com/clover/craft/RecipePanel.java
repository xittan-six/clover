package com.clover.craft;

import com.clover.SkyBlock;
import com.clover.ui.Anim;
import com.clover.ui.Calculator;
import com.clover.ui.Chrome;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.RecipeScreen;
import com.clover.ui.Theme;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.util.List;

/** Beside your inventory: the total of what everything you starred takes, down to what has to be collected. */
final class RecipePanel {
    private RecipePanel() { }

    private static final int PAD = 7, LEAST_W = 90, MOST_W = 230;
    /** How small it may get to keep names whole where there is little room, as at a large GUI scale. */
    private static final float LEAST_ZOOM = .65f;
    /** Clear of the keybind profile buttons above and the calculator's button below. */
    private static final int TOP = 28, FOOT = 28;

    static boolean enabled = true;

    private static Totals.Count list = new Totals.Count(List.of(), List.of());
    /** Its corner on the screen; its size and everything in it are before {@link #zoom}. */
    private static int x, y, w, h, scroll;
    private static float zoom = 1f;
    private static boolean pressed;
    private static final Anim barHot = new Anim();
    private static final Chrome.Tip tip = new Chrome.Tip();

    /** Whether it takes the place of the list on the HUD right now. */
    static boolean showing() {
        return Minecraft.getInstance().gui.screen() instanceof InventoryScreen s && wanted() && place(s);
    }

    private static boolean wanted() {
        return enabled && RecipeHud.enabled() && SkyBlock.here() && !RecipeHud.favorites().isEmpty();
    }

    static void init() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen s)) return;
            pressed = false;
            Totals.changed();
            ScreenEvents.afterExtract(screen).register((x, g, mx, my, delta) -> { if (wanted() && place(s)) draw(s, g, mx, my); });
            ScreenMouseEvents.allowMouseClick(screen).register((x, click) -> {
                pressed = wanted() && place(s) && over(click.x(), click.y());
                if (!pressed) return true;
                String hit = at(click.x(), click.y());
                if (click.button() == InputConstants.MOUSE_BUTTON_LEFT && hit != null && !Recipes.of(hit).isEmpty())
                    mc.schedule(() -> mc.gui.setScreen(new RecipeScreen(s, hit)));
                return false;
            });
            // The inventory drops the item on the mouse when it hears a release outside itself.
            ScreenMouseEvents.allowMouseRelease(screen).register((x, click) -> {
                boolean ours = pressed;
                pressed = false;
                return !ours;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((x, mx, my, sx, sy) -> {
                if (!wanted() || !place(s) || !over(mx, my)) return true;
                scroll = Math.clamp(scroll - (int) Math.round(sy * Totals.ROW * 2), 0, maxScroll());
                return false;
            });
        });
    }

    // ── where everything is ──────────────────────────────────────────────────

    private static int inner() { return w - 2 * PAD; }

    private static int boxTop() { return PAD + Totals.headHeight(list.items(), inner()); }

    /** The first row, before scrolling. */
    private static int rowsTop() { return boxTop() + Totals.PAD + Totals.LABEL; }

    private static int rowsBottom() { return h - PAD - Totals.PAD; }

    private static int maxScroll() { return Math.max(0, list.lines().size() * Totals.ROW - (rowsBottom() - rowsTop())); }

    /** Left of the inventory, or right of it while the recipe book or the calculator is there. False when neither has room. */
    private static boolean place(InventoryScreen s) {
        list = Totals.count();
        Font font = CloverFont.get();
        int right = s.leftPos + s.imageWidth;
        boolean book = s.leftPos > (s.width - s.imageWidth) / 2 + 1;
        boolean onLeft = !book && !Calculator.isOpen();
        int room = (onLeft ? s.leftPos : s.width - right) - 12;
        if (room < LEAST_W) return false;
        int want = Math.max(LEAST_W, Totals.headWidth(font, list.items()) + 2 * PAD);
        for (Totals.Line l : list.lines()) want = Math.max(want, 2 * PAD + 2 * Totals.PAD + Totals.width(font, l) + 4);
        want = Math.min(want, MOST_W);
        zoom = Math.clamp(room / (float) want, LEAST_ZOOM, 1f);
        w = Math.min(want, (int) (room / zoom));
        x = onLeft ? s.leftPos - 6 - Math.round(w * zoom) : right + 6;
        h = Math.min((int) ((s.height - TOP - FOOT) / zoom), rowsTop() + list.lines().size() * Totals.ROW + Totals.PAD + PAD);
        y = Math.clamp(s.topPos, TOP, Math.max(TOP, s.height - FOOT - Math.round(h * zoom)));
        scroll = Math.clamp(scroll, 0, maxScroll());
        return true;
    }

    private static boolean over(double mx, double my) { return Chrome.contains(x, y, Math.round(w * zoom), Math.round(h * zoom), mx, my); }

    private static Totals.Line lineAt(double my) {
        my = (my - y) / zoom;
        if (my < rowsTop() || my >= rowsBottom()) return null;
        int i = (int) (my - rowsTop() + scroll) / Totals.ROW;
        return i < list.lines().size() ? list.lines().get(i) : null;
    }

    private static Totals.Item itemAt(double mx, double my) {
        return Totals.itemAt(list.items(), inner(), (mx - x) / zoom - PAD, (my - y) / zoom - PAD);
    }

    /** The id of the item or material there, or null. */
    private static String at(double mx, double my) {
        Totals.Item item = itemAt(mx, my);
        if (item != null) return item.id();
        Totals.Line line = lineAt(my);
        return line == null ? null : line.id();
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    private static void draw(InventoryScreen s, GuiGraphicsExtractor g, int mx, int my) {
        Font font = CloverFont.get();
        boolean over = over(mx, my);
        Totals.Line hot = over ? lineAt(my) : null;
        Totals.Item item = over ? itemAt(mx, my) : null;
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(zoom, zoom);
        // Readouts can be right behind it, so it lets less through than the menus do.
        Chrome.panel(g, 0, 0, w, h, Theme.RADIUS, Draw.alpha(Theme.surface(), .94f));
        Totals.head(g, font, list.items(), PAD, PAD, inner());
        Totals.box(g, font, PAD, boxTop(), inner(), h - PAD - boxTop());
        int max = maxScroll(), top = rowsTop(), bottom = rowsBottom(), left = PAD + Totals.PAD;
        int wide = inner() - 2 * Totals.PAD - (max > 0 ? 4 : 0);
        g.enableScissor(0, top, w, bottom);
        for (int i = 0; i < list.lines().size(); i++) {
            Totals.Line l = list.lines().get(i);
            int ly = top - scroll + i * Totals.ROW;
            if (ly + Totals.ROW <= top || ly >= bottom) continue;
            if (l == hot && l.id() != null) Draw.roundedRect(g, left - 3, ly, wide + 5, Totals.ROW, 3, Theme.cardHot());
            Totals.row(g, font, l, left, ly, wide);
        }
        g.disableScissor();
        if (max > 0) Draw.scrollbar(g, w - PAD - 5, top, bottom - top, max, scroll, barHot.to(hot != null ? 1 : 0, Theme.EASE_FAST));
        g.pose().popMatrix();
        if (item != null) tip.offer("item" + item.id(), Recipes.known(item.id()).plain());
        else if (hot != null && hot.id() != null) tip.offer("needed" + hot.id(), tip(hot));
        tip.draw(g, font, mx, my, s.width, s.height);
    }

    private static String tip(Totals.Line l) {
        String name = Recipes.known(l.id()).plain();
        if (l.title()) return name;
        return l.ready() ? name + ": you have enough" : name + ": " + RecipeHud.number(l.more()) + " more";
    }
}
