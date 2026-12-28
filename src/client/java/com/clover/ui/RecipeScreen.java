package com.clover.ui;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.craft.Breakdown;
import com.clover.craft.Materials;
import com.clover.craft.RecipeHud;
import com.clover.craft.Recipes;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every recipe: the items to pick from on the left, and on the right how the picked one is made
 * and how much of it you have. A click on a material goes to how that is made, and Back returns.
 */
public final class RecipeScreen extends Screen {
    private static final int HEAD = 32, PAD = 12, ROW = 20, MATERIAL = 24, CELL = 20, TAB_H = 16;
    private static final String[] TABS = {"All", "Starred", "Can craft"};

    // Kept for the session, so closing it to look at something doesn't lose your place.
    private static String query = "", picked;
    private static int tab, scroll;

    private final Font font = CloverFont.get();
    private final Screen parent;
    private final Deque<String> back = new ArrayDeque<>();
    private final Anim[] tabHover = {new Anim(), new Anim(), new Anim()};
    private final Anim searchHover = new Anim(), starHover = new Anim(), backHover = new Anim(), formHover = new Anim(), glide = new Anim(), barHot = new Anim();
    private final Draw.Caret caret = new Draw.Caret();
    private final Chrome.Tip tip = new Chrome.Tip();
    private List<Recipes.Entry> shown = List.of();
    private int recipe, times = 1, materialScroll;
    private boolean dragging;
    private int grab;

    /** A place to click, kept from the last frame drawn. */
    private record Spot(int x, int y, int w, int h, Runnable run) { }
    private final List<Spot> spots = new ArrayList<>();

    public RecipeScreen(Screen parent, String id) {
        super(Component.literal("Recipes"));
        this.parent = parent;
        if (id != null) picked = id;
        load();
        filter();
        glide.set(scroll);
    }

    private void load() {
        RecipeHud.Favorite f = picked == null ? null : RecipeHud.favorite(picked);
        recipe = f == null ? 0 : f.recipe;
        times = f == null ? 1 : f.times;
        materialScroll = 0;
    }

    private void filter() {
        List<Recipes.Entry> from = switch (tab) {
            case 1 -> RecipeHud.favorites().stream().map(f -> Recipes.known(f.id)).toList();
            case 2 -> Recipes.craftable().stream().filter(e -> Recipes.of(e.id()).stream().anyMatch(r -> Materials.ready(r, 1))).toList();
            default -> Recipes.craftable();
        };
        shown = Recipes.search(from, query);
        scroll = Math.clamp(scroll, 0, maxScroll());
    }

    private void search(String q) {
        query = q.length() > 40 ? q.substring(0, 40) : q;
        scroll = 0;
        glide.set(0);
        filter();
    }

    private void pick(String id, boolean remember) {
        if (id.equals(picked)) return;
        if (remember && picked != null) back.push(picked);
        if (!remember) back.clear();
        picked = id;
        load();
    }

    /** A star keeps what is on the screen up to date with what is set here. */
    private void store() {
        RecipeHud.Favorite f = RecipeHud.favorite(picked);
        if (f == null) return;
        f.recipe = recipe;
        f.times(times);
        RecipeHud.save();
    }

    private void star(String id) {
        boolean mine = id.equals(picked);
        RecipeHud.star(id, mine ? recipe : 0, mine ? times : 1);
        UiSounds.toggled(RecipeHud.favorite(id) != null);
        if (tab == 1) filter();
    }

    // -- geometry ----------------------------------------------------------------------

    private int pw() { return Theme.panelW(width); }
    private int ph() { return Theme.panelH(height); }
    private int px() { return Theme.panelX(width); }
    private int py() { return Theme.panelY(height); }
    private int listX() { return px() + PAD; }
    private int listW() { return Math.clamp(Math.round(pw() * .4f), 150, 280); }
    private int listTop() { return py() + HEAD + 22 + TAB_H + 6; }
    private int listH() { return py() + ph() - PAD - listTop(); }
    private int maxScroll() { return height == 0 ? Integer.MAX_VALUE : Math.max(0, shown.size() * ROW - listH()); }
    private int sideX() { return listX() + listW() + PAD + 6; }
    private int sideW() { return px() + pw() - PAD - sideX(); }

    @Override
    protected void init() { scroll = Math.clamp(scroll, 0, maxScroll()); }

    // -- drawing -----------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        spots.clear();
        Chrome.backdrop(g, width, height, 1f);
        Chrome.panel(g, px(), py(), pw(), ph(), Theme.RADIUS_LG, Draw.alpha(Theme.surface(), Math.max(.9f, Theme.panelOpacity())));
        Chrome.motif(g, px(), py(), pw(), Theme.RADIUS_LG);
        Draw.textBold(g, font, "Recipes", listX() + 2, py() + 13, Theme.text());
        Draw.textRight(g, font, RecipeHud.number(shown.size()) + (shown.size() == 1 ? " item" : " items"), listX() + listW(), py() + 13, Theme.dim());

        int sy = py() + HEAD - 4;
        searchHover.to(Chrome.contains(listX(), sy, listW(), 20, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.search(g, font, listX(), sy, listW(), 20, query, "Search recipes", 1f, searchHover.value(), caret, true);
        if (!query.isEmpty()) spots.add(new Spot(listX() + listW() - 18, sy, 18, 20, () -> search("")));

        int tx = listX(), ty = sy + 25, tw = (listW() - 8) / 3;
        for (int i = 0; i < TABS.length; i++) {
            int n = i;
            boolean on = tab == i;
            tabHover[i].to(Chrome.contains(tx, ty, tw, TAB_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, tx, ty, tw, TAB_H, Theme.RADIUS_SM, on ? Draw.alpha(Theme.accent(), .22f) : Draw.alpha(Theme.raised(), .4f + .4f * tabHover[i].value()));
            Draw.textCentered(g, font, TABS[i], tx + tw / 2, ty + 4, on ? Theme.accent() : Draw.lerp(Theme.muted(), Theme.text(), tabHover[i].value()));
            spots.add(new Spot(tx, ty, tw, TAB_H, () -> { tab = n; scroll = 0; glide.set(0); filter(); }));
            tx += tw + 4;
        }

        list(g, mx, my);
        Draw.rect(g, sideX() - PAD / 2 - 3, py() + HEAD - 4, 1, ph() - HEAD - PAD + 4, Theme.hair());
        g.nextStratum();
        if (picked == null) {
            List<String> lines = Draw.wrap(font, "Pick an item to see how it is made. Star it to keep its materials on your screen while you play.", sideW() - 30, 5);
            int y = py() + ph() / 2 - lines.size() * 6;
            for (String line : lines) { Draw.textCentered(g, font, line, sideX() + sideW() / 2, y, Theme.dim()); y += 12; }
        } else side(g, mx, my);
        tip.draw(g, font, mx, my, width, height);
    }

    private void list(GuiGraphicsExtractor g, int mx, int my) {
        int top = listTop(), h = listH(), x = listX(), w = listW() - 8;
        scroll = Math.clamp(scroll, 0, maxScroll());
        int offset = Math.round(glide.to(scroll, 22f));
        boolean inside = my >= top && my < top + h && mx >= x && mx < x + w;
        if (shown.isEmpty()) {
            String why = !query.isEmpty() ? "Nothing by that name." : tab == 1 ? "Click a star to keep an item here." : "You don't have the materials for anything yet.";
            int y = top + 12;
            for (String line : Draw.wrap(font, why, w - 12, 4)) { Draw.text(g, font, line, x + 6, y, Theme.dim()); y += 11; }
            return;
        }
        g.enableScissor(x, top, x + listW(), top + h);
        for (int i = Math.max(0, offset / ROW); i < shown.size() && i * ROW - offset < h; i++) {
            Recipes.Entry e = shown.get(i);
            int y = top + i * ROW - offset;
            boolean hot = inside && my >= y && my < y + ROW, on = e.id().equals(picked), starred = RecipeHud.favorite(e.id()) != null;
            if (on || hot) Draw.roundedRect(g, x, y, w, ROW - 1, Theme.RADIUS_SM, on ? Draw.alpha(Theme.accent(), .18f) : Draw.alpha(Theme.hover(), .6f));
            g.item(Recipes.stack(e.id()), x + 3, y + 1);
            String name = Draw.fit(font, e.plain(), w - 24 - 18);
            Draw.text(g, font, name, x + 24, y + 6, colour(e));
            boolean overStar = hot && mx >= x + w - 17;
            if (starred || hot) MenuIcons.star(g, x + w - 15, y + 4, starred ? Theme.crown() : overStar ? Theme.text() : Theme.dim());
            if (overStar) tip.offer("star" + e.id(), starred ? "Take it off your screen" : "Show its materials on your screen");
            else if (hot && name.length() < e.plain().length()) tip.offer(e.id(), e.plain());
        }
        g.disableScissor();
        if (maxScroll() > 0) {
            boolean over = Chrome.contains(x + w + 2, top, 6, h, mx, my);
            Draw.scrollbar(g, x + w + 4, top, h, maxScroll(), offset, barHot.to(over || dragging ? 1 : 0, Theme.EASE_FAST));
        }
        spots.add(new Spot(x, top, w, h, () -> {
            int i = (int) ((clickY - top + scroll) / ROW);
            if (i < 0 || i >= shown.size()) return;
            if (clickX >= x + w - 17) star(shown.get(i).id());
            else pick(shown.get(i).id(), false);
        }));
    }

    private void side(GuiGraphicsExtractor g, int mx, int my) {
        int x = sideX(), w = sideW(), y = py() + 14, right = x + w;
        Recipes.Entry e = Recipes.known(picked);
        List<Recipes.Recipe> all = Recipes.of(picked);
        boolean starred = RecipeHud.favorite(picked) != null;
        if (!all.isEmpty()) {
            boolean hot = Chrome.contains(right - 66, y - 3, 66, 18, mx, my);
            starHover.to(hot ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, starHover, right - 66, y - 3, 66, 18, starred ? "Starred" : "Star", !starred);
            spots.add(new Spot(right - 66, y - 3, 66, 18, () -> star(picked)));
            if (hot) tip.offer("star", starred ? "Take it off your screen" : "Show its materials on your screen");
        }
        if (!back.isEmpty()) {
            boolean hot = Chrome.contains(right - 116, y - 3, 46, 18, mx, my);
            backHover.to(hot ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, backHover, right - 116, y - 3, 46, 18, "Back", false);
            spots.add(new Spot(right - 116, y - 3, 46, 18, this::back));
        }
        g.item(Recipes.stack(picked), x, y - 2);
        int room = w - 24 - (all.isEmpty() ? 0 : 72) - (back.isEmpty() ? 0 : 50);
        Draw.text(g, font, Draw.fit(font, e.plain(), room), x + 22, y + 2, colour(e));
        if (font.width(e.plain()) > room && Chrome.contains(x, y - 2, room + 22, 16, mx, my)) tip.offer("name", e.plain());
        y += 22;
        if (all.isEmpty()) {
            for (String line : Draw.wrap(font, "This has no recipe. You get it another way.", w - 10, 3)) { Draw.text(g, font, line, x, y, Theme.muted()); y += 11; }
            return;
        }
        recipe = Math.clamp(recipe, 0, all.size() - 1);
        Recipes.Recipe r = all.get(recipe);
        String where = r.forge() ? "Forge, " + time(r.seconds()) : "Crafting table";
        if (!e.needs().isEmpty()) where += "  §8·§r  Needs " + e.needs();
        Draw.text(g, font, Draw.fit(font, where, w), x, y, Theme.muted());
        y += 14;

        // The grid, or the forge's list laid out as one.
        int n = r.slots().size(), columns = 3, rows = Math.max(1, (n + columns - 1) / columns);
        for (int i = 0; i < n; i++) cell(g, r.slots().get(i), x + i % columns * CELL, y + i / columns * CELL, mx, my);
        int middle = y + rows * CELL / 2, ax = x + columns * CELL + 8;
        MenuIcons.arrow(g, ax, middle - 6, MenuIcons.Arrow.RIGHT, Theme.muted());
        cell(g, new Recipes.Part(picked, r.count()), ax + 18, middle - CELL / 2, -1, -1);

        int cx = ax + 18 + CELL + 14;
        if (right - cx >= 74) {
            int cy = all.size() > 1 ? middle - 20 : middle - 8;
            stepper(g, cx, cy, "x" + RecipeHud.number(times), mx, my, "How many times you want to craft it. Hold Shift for 10.", () -> times(-1), () -> times(1));
            if (all.size() > 1) stepper(g, cx, cy + 22, (recipe + 1) + " of " + all.size(), mx, my, "It can be made in more than one way.",
                    () -> { recipe = Math.floorMod(recipe - 1, all.size()); materialScroll = 0; store(); }, () -> { recipe = (recipe + 1) % all.size(); materialScroll = 0; store(); });
        }
        y += Math.max(rows, 2) * CELL + 8;

        Map<String, Long> materials = RecipeHud.enchanted() ? enchanted(r) : r.materials(times);
        long ready = materials.entrySet().stream().filter(m -> Materials.have(m.getKey()) >= m.getValue()).count();
        Draw.text(g, font, "Materials", x, y + 4, Theme.label());
        int bx = x + font.width("Materials") + 8, bw = font.width("Enchanted") + 14;
        boolean overForm = Chrome.contains(bx, y, bw, 16, mx, my);
        formHover.to(overForm ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, formHover, bx, y, bw, 16, "Enchanted", RecipeHud.enchanted());
        spots.add(new Spot(bx, y, bw, 16, () -> {
            RecipeHud.enchanted(!RecipeHud.enchanted());
            UiSounds.toggled(RecipeHud.enchanted());
            materialScroll = 0;
        }));
        if (overForm) tip.offer("form", RecipeHud.enchanted() ? "Show what goes in the recipe" : "Show the enchanted items it takes in all");
        boolean done = ready == materials.size();
        String state = done ? "You have everything" : ready + " of " + materials.size() + " ready";
        if (font.width(state) > right - bx - bw - 6) state = ready + "/" + materials.size();
        Draw.textRight(g, font, state, right, y + 4, done ? Theme.pos() : Theme.muted());
        y += 20;
        int bottom = py() + ph() - PAD;
        if (SkyBlock.here() && !Materials.sacksSeen()) {
            List<String> lines = Draw.wrap(font, "Open each of your sacks once, so Clover can count what is in them.", w, 2);
            bottom -= lines.size() * 11 + 4;
            for (int i = 0; i < lines.size(); i++) Draw.text(g, font, lines.get(i), x, bottom + 6 + i * 11, Theme.accent());
        }
        int max = Math.max(0, materials.size() * MATERIAL - (bottom - y));
        materialScroll = Math.clamp(materialScroll, 0, max);
        materialsTop = y;
        g.enableScissor(x, y, right, bottom);
        int my_ = y - materialScroll;
        for (Map.Entry<String, Long> m : materials.entrySet()) {
            String id = m.getKey();
            boolean known = !Recipes.of(id).isEmpty(), hot = my >= y && my < bottom && Chrome.contains(x, my_, w, MATERIAL - 2, mx, my);
            Draw.roundedRect(g, x, my_, w, MATERIAL - 2, Theme.RADIUS_SM, hot && known ? Theme.cardHot() : Theme.card());
            g.item(Recipes.stack(id), x + 3, my_ + 3);
            long carried = Materials.carried(id), sacked = Materials.sacked(id), have = carried + sacked;
            String value = RecipeHud.number(have) + "/" + RecipeHud.number(m.getValue());
            Draw.textRight(g, font, value, right - 6, my_ + 7, have >= m.getValue() ? Theme.pos() : have > 0 ? Theme.text() : Theme.muted());
            int space = w - 24 - font.width(value) - 14;
            Draw.text(g, font, Draw.fit(font, Recipes.known(id).plain(), space), x + 24, my_ + 3, colour(Recipes.known(id)));
            String split = id.equals(Recipes.COINS) ? RecipeHud.number(carried) + " in your purse" : RecipeHud.number(carried) + " on you, " + RecipeHud.number(sacked) + " in sacks";
            Draw.text(g, font, Draw.fit(font, split, space), x + 24, my_ + 13, Theme.dim());
            if (hot && known) tip.offer("m" + id, "See how " + Recipes.known(id).plain() + " is made");
            int from = Math.max(y, my_), to = Math.min(bottom, my_ + MATERIAL - 2);
            if (known && to > from) spots.add(new Spot(x, from, w, to - from, () -> pick(id, true)));
            my_ += MATERIAL;
        }
        g.disableScissor();
        if (max > 0) Draw.scrollbar(g, right + 3, y, bottom - y, max, materialScroll, 0f);
    }

    private int materialsTop;

    /** Everything it takes, each step broken down as far as an enchanted item. */
    private Map<String, Long> enchanted(Recipes.Recipe r) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (Breakdown.Total t : new Breakdown(Materials::have, true).add(r, times).totals()) out.put(t.id(), t.need());
        return out;
    }

    /** Its rarity's colour, lifted a little: the game's dark blue and purple are hard to read on a panel. */
    private static int colour(Recipes.Entry e) {
        return Draw.lerp(Text.colourOf(e.name(), e.plain()), 0xFFFFFFFF, .28f);
    }

    private void cell(GuiGraphicsExtractor g, Recipes.Part part, int x, int y, int mx, int my) {
        boolean hot = part != null && Chrome.contains(x, y, CELL, CELL, mx, my);
        Draw.box(g, x, y, CELL - 1, CELL - 1, 3, hot ? Theme.hover() : Theme.input(), Theme.border());
        if (part == null) return;
        g.item(Recipes.stack(part.id()), x + 1, y + 1);
        if (part.amount() > 1) {
            g.nextStratum();
            String n = part.amount() >= 1_000 ? com.clover.hud.Hud.compact(part.amount()) : "" + part.amount();
            g.text(minecraft.font, n, x + CELL - 2 - minecraft.font.width(n), y + CELL - 10, 0xFFFFFFFF, true);
        }
        if (!hot) return;
        tip.offer("c" + x + y, Recipes.known(part.id()).plain() + (part.amount() > 1 ? " x" + RecipeHud.number(part.amount()) : ""));
        if (!Recipes.of(part.id()).isEmpty()) spots.add(new Spot(x, y, CELL, CELL, () -> pick(part.id(), true)));
    }

    private void stepper(GuiGraphicsExtractor g, int x, int y, String text, int mx, int my, String hint, Runnable less, Runnable more) {
        boolean l = Chrome.contains(x, y, 16, 16, mx, my), r = Chrome.contains(x + 58, y, 16, 16, mx, my);
        Draw.roundedRect(g, x, y, 74, 16, Theme.RADIUS_SM, Theme.input());
        MenuIcons.arrow(g, x + 2, y + 2, MenuIcons.Arrow.LEFT, l ? Theme.accent() : Theme.muted());
        MenuIcons.arrow(g, x + 60, y + 2, MenuIcons.Arrow.RIGHT, r ? Theme.accent() : Theme.muted());
        Draw.textCentered(g, font, text, x + 37, y + 4, Theme.text());
        if (Chrome.contains(x, y, 74, 16, mx, my)) tip.offer("step" + y, hint);
        spots.add(new Spot(x, y, 16, 16, less));
        spots.add(new Spot(x + 58, y, 16, 16, more));
    }

    private void times(int by) {
        int step = shift ? 10 : 1;
        // From 1, ten more is 10 rather than 11.
        times = Math.clamp(times == 1 && by > 0 && shift ? 10 : times + (long) by * step, 1, 5_000);
        store();
    }

    private static String time(int seconds) {
        int h = seconds / 3600, m = seconds % 3600 / 60;
        return h >= 24 ? h / 24 + "d" + (h % 24 > 0 ? " " + h % 24 + "h" : "") : h > 0 ? h + "h" + (m > 0 ? " " + m + "m" : "") : m > 0 ? m + "m" : seconds + "s";
    }

    // -- input -------------------------------------------------------------------------

    private double clickX, clickY;
    private boolean shift;

    private void back() {
        if (back.isEmpty()) return;
        picked = back.pop();
        load();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        clickX = event.x();
        clickY = event.y();
        shift = event.hasShiftDown();
        // The button on the side of a mouse goes back, as it does in a browser.
        if (event.button() == 4) { back(); return true; }
        if (event.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(event, twice);
        int bar = listX() + listW() - 6;
        if (maxScroll() > 0 && Chrome.contains(bar, listTop(), 8, listH(), clickX, clickY)) {
            int thumb = Draw.scrollbar(null, 0, listTop(), listH(), maxScroll(), scroll, 0), size = Draw.scrollThumb(listH(), maxScroll());
            dragging = true;
            grab = clickY >= thumb && clickY < thumb + size ? (int) clickY - thumb : size / 2;
            drag(clickY);
            return true;
        }
        for (Spot s : List.copyOf(spots)) if (Chrome.contains(s.x(), s.y(), s.w(), s.h(), clickX, clickY)) {
            s.run().run();
            return true;
        }
        return super.mouseClicked(event, twice);
    }

    private void drag(double y) {
        scroll = Draw.scrollFromThumb(listTop(), listH(), maxScroll(), (int) y, grab);
        glide.set(scroll);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!dragging) return super.mouseDragged(event, dx, dy);
        drag(event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        dragging = false;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (mx < sideX() - PAD) scroll = Math.clamp(scroll - Math.round(sy * ROW * 3), 0, maxScroll());
        else if (my >= materialsTop) materialScroll = Math.max(0, materialScroll - (int) Math.round(sy * MATERIAL));
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (event.codepoint() < 32 || query.isEmpty() && event.codepoint() == ' ') return true;
        search(query + Character.toString(event.codepoint()));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_BACKSPACE) {
            if (!query.isEmpty()) search(event.hasControlDown() ? "" : query.substring(0, query.offsetByCodePoints(query.length(), -1)));
            return true;
        }
        if (event.isPaste()) {
            search(query + minecraft.keyboardHandler.getClipboard().replaceAll("\\p{Cntrl}", ""));
            return true;
        }
        if (event.key() == InputConstants.KEY_DOWN || event.key() == InputConstants.KEY_UP) {
            int at = -1;
            for (int i = 0; i < shown.size(); i++) if (shown.get(i).id().equals(picked)) at = i;
            at = Math.clamp(at + (event.key() == InputConstants.KEY_DOWN ? 1 : -1), 0, Math.max(0, shown.size() - 1));
            if (!shown.isEmpty()) {
                pick(shown.get(at).id(), false);
                scroll = Math.clamp(scroll, Math.max(0, (at + 1) * ROW - listH()), at * ROW);
            }
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public void onClose() { minecraft.gui.setScreen(parent); }

    @Override
    public boolean isPauseScreen() { return false; }
}
