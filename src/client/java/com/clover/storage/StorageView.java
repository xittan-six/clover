package com.clover.storage;

import com.clover.SkyBlock;
import com.clover.hud.Toast;
import com.clover.ui.Anim;
import com.clover.ui.Chrome;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.clover.visual.RarityOutline;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Every ender chest page and backpack on one panel, with the player's inventory under them.
 * Goopendium's storage view, redrawn as one of Clover's panes and fitted to Hypixel's storage.
 *
 * The open page is the real menu with its slots moved into place, so taking, shift-clicking,
 * dragging and number keys are the game's own. The other pages are what was last seen in them,
 * and a click asks for that page with the command Hypixel has for it. Hypixel answers with a
 * whole new window, so where the view is scrolled to and what is searched for is kept here
 * rather than with the window, and only the highlight appears to move.
 */
public final class StorageView {
    private StorageView() { }

    private static final int CELL = 18, INSET = 6, CARD_W = 9 * CELL + 1 + INSET * 2, CARD_HEAD = 18;
    private static final int GAP = 8, PAD = 12, EDGE = 8, HEAD = 40, BAR = 9;
    /** The inventory's four rows, with the hotbar set a little apart. */
    private static final int HOTBAR_GAP = 4, INVENTORY_H = CARD_HEAD + 4 * CELL + HOTBAR_GAP + 1 + INSET;
    private static final int SEARCH_W = 150, SEARCH_H = 20, BUTTON_W = 84, BUTTON_H = 18;
    /** Less of the pages than this and Hypixel's own window is the better one. */
    private static final int LEAST_VIEW = 60, LEAST_W = 380;
    /** Rows drawn for a page nobody has looked in yet. */
    private static final int UNSEEN_ROWS = 3;
    /** Hypixel's own row of buttons, along the top of every page. */
    private static final int BUTTONS = 9;
    private static final int AWAY = -10_000;
    private static final long OPENING_MS = 3_000, AGAIN_MS = 400, SAME_VISIT_MS = 1_500;

    private static boolean enabled = true, keepMouse = true;
    private static double dark = 45, columns = 5;

    // ── what outlives a window ────────────────────────────────────────────────
    private static float scroll;
    private static final Anim glide = new Anim(0);
    private static String query = "";
    private static boolean typing;
    /** Hypixel's own windows, until storage is next opened afresh. */
    private static boolean classic;
    private static long leftAt;
    /** The page asked for, and when. */
    private static int opening = -1;
    private static long openingAt;
    private static double[] mouse;
    /** The pages the Storage menu listed when it was last seen, and any opened since. */
    private static final TreeSet<Integer> known = new TreeSet<>();
    private static Chrome.Transition entrance = new Chrome.Transition(false);

    // ── the window being shown ────────────────────────────────────────────────
    private static AbstractContainerScreen<?> owner;
    private static final Map<Slot, int[]> originals = new IdentityHashMap<>();
    private static int[] window;
    private static Layout layout;
    private static boolean pressed, dragging;
    private static int grab;
    private static final Map<Integer, Anim> hovers = new HashMap<>(), lit = new HashMap<>();
    private static final Anim searchHot = new Anim(0), searchFocus = new Anim(0), barHot = new Anim(0), buttonHot = new Anim(0);
    private static final Draw.Caret caret = new Draw.Caret();

    private record Card(int page, int x, int y, int rows, PageSnapshot seen) {
        int height() { return CARD_HEAD + rows * CELL + 1 + INSET; }
    }

    /** @param top where the pages begin, {@code view} units of them showing */
    private record Layout(int x, int y, int w, int h, int top, int view, int content, List<Card> cards) {
        int maxScroll() { return Math.max(0, content - view); }
        int inventoryX() { return x + (w - CARD_W) / 2; }
        int inventoryY() { return top + view + GAP; }
        int searchX() { return x + w - PAD - SEARCH_W; }
        int searchY() { return y + 12; }
        int barX() { return x + w - PAD + 3; }
        int buttonY() { return y + h - PAD - BUTTON_H; }
        boolean showing(double my) { return my >= top && my < top + view; }
    }

    public static Module module() {
        return new Module("storage.view", "Storage Screen", "Every ender chest page and backpack on one screen.", "Inventory",
                () -> enabled, v -> { enabled = v; if (!v && owner != null) restore(owner); }, List.of(
                new Setting.Note("How to use it", () -> "Open your storage, an ender chest page or a backpack. Click any page to open it, scroll for more, and search to "
                        + "see only the pages with a match. Hypixel only shows what is in a page once you open it, so open each one once."),
                new Setting.Slider("Most columns", "How many pages side by side, if they fit.", 2, 5, 1, () -> columns, v -> columns = v, ""),
                new Setting.Slider("Darken the world", "How dark it gets behind the storage.", 0, 100, 5, () -> dark, v -> dark = v, "%"),
                new Setting.Toggle("Keep the mouse in place", "The mouse stays where it was when you change pages.", () -> keepMouse, v -> keepMouse = v)));
    }

    static boolean enabled() { return enabled; }
    static TreeSet<Integer> known() { return known; }

    // ── taking over a window ──────────────────────────────────────────────────

    public static void init() {
        ScreenEvents.BEFORE_INIT.register((mc, screen, w, h) -> {
            // A resize lays the window out again, which has to start from where the game had it.
            if (screen instanceof AbstractContainerScreen<?> container) restore(container);
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> s) || !StoragePreview.isStorageWindow(s)) return;
            pressed = dragging = false;
            if (System.currentTimeMillis() - leftAt > SAME_VISIT_MS && owner == null) {
                classic = false;
                scroll = 0;
                glide.set(0);
                query = "";
                entrance = new Chrome.Transition();
            }
            type(mc, s, false);
            int page = StoragePreview.pageOfTitle(StoragePreview.plainText(s.getTitle()));
            opening = -1;
            if (page >= 0) {
                if (known.add(page)) SnapshotStore.markDirty();
                reveal(s, page);
            }
            ScreenEvents.afterTick(screen).register(x -> {
                if (page >= 0) mouse = null;
                learn(s);
            });
            ScreenEvents.afterExtract(screen).register((x, g, mx, my, delta) -> { if (enabled && classic) drawReturn(s, g, mx, my); });
            ScreenMouseEvents.allowMouseClick(screen).register((x, e) -> !(pressed = click(mc, s, e.x(), e.y(), e.button())));
            ScreenMouseEvents.allowMouseDrag(screen).register((x, e, dx, dy) -> {
                if (dragging && layout != null) jump(Draw.scrollFromThumb(layout.top, layout.view, layout.maxScroll(), (int) e.y(), grab));
                return !pressed;
            });
            ScreenMouseEvents.allowMouseRelease(screen).register((x, e) -> {
                boolean ours = pressed;
                pressed = dragging = false;
                return !ours;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((x, mx, my, sx, sy) -> {
                if (!active(s)) return true;
                scrollTo(scroll - (float) sy * 36);
                return false;
            });
            ScreenKeyboardEvents.allowKeyPress(screen).register((x, e) -> !active(s) || !key(mc, s, e));
            ScreenKeyboardEvents.allowCharType(screen).register((x, e) -> !active(s) || !character(e));
            ScreenEvents.remove(screen).register(x -> {
                restore(s);
                typing = false;
                leftAt = System.currentTimeMillis();
            });
        });
    }

    /** Whether this window is ours to draw. */
    public static boolean active(AbstractContainerScreen<?> screen) {
        return enabled && !classic && SkyBlock.here() && Minecraft.getInstance().player != null && fits(screen)
                && StoragePreview.isStorageWindow(screen);
    }

    /** The same, once a frame has settled it: for what asks slot by slot. */
    public static boolean owns(Object screen) { return owner != null && owner == screen; }

    private static boolean fits(AbstractContainerScreen<?> s) {
        return s.width - EDGE * 2 >= LEAST_W && room(s) >= LEAST_VIEW;
    }

    private static int room(AbstractContainerScreen<?> s) {
        return s.height - EDGE * 2 - 4 - HEAD - GAP - INVENTORY_H - PAD;
    }

    private static int openPage(AbstractContainerScreen<?> s) {
        return StoragePreview.pageOfTitle(StoragePreview.plainText(s.getTitle()));
    }

    /** The page the highlight is on: the one asked for, or else the one that is open. */
    private static int highlighted(int open) {
        return opening >= 0 && System.currentTimeMillis() - openingAt < OPENING_MS ? opening : open;
    }

    /** The Storage menu says which pages there are. Empty until its items have arrived. */
    private static void learn(AbstractContainerScreen<?> s) {
        if (!StoragePreview.plainText(s.getTitle()).equalsIgnoreCase("Storage")) return;
        TreeSet<Integer> listed = new TreeSet<>();
        for (Slot slot : s.getMenu().slots) {
            int page = StoragePreview.pageAt(s, slot);
            if (page >= 0) listed.add(page);
        }
        if (listed.isEmpty() || listed.equals(known)) return;
        known.clear();
        known.addAll(listed);
        SnapshotStore.markDirty();
    }

    private static List<Integer> pages(int open) {
        TreeSet<Integer> all = new TreeSet<>(known);
        if (all.isEmpty()) all.addAll(StoragePreview.snapshots().keySet());
        if (open >= 0) all.add(open);
        if (query.isBlank()) return new ArrayList<>(all);
        // The open one stays, as its slots are still in use.
        all.removeIf(p -> p != open && StoragePreview.matchesIn(p, query) == 0);
        return new ArrayList<>(all);
    }

    private static Layout lay(AbstractContainerScreen<?> s) {
        int open = openPage(s);
        List<Integer> pages = pages(open);
        int fit = (s.width - EDGE * 2 - PAD * 2 + GAP) / (CARD_W + GAP);
        // By every page there is, or the panel would change width as you type.
        int all = Math.max(pages.size(), known.size());
        int cols = Math.max(1, Math.min(Math.min(fit, (int) columns), Math.max(2, all)));
        List<int[]> spots = new ArrayList<>();
        int y = 0;
        for (int i = 0; i < pages.size(); i += cols) {
            int tallest = 0;
            for (int c = i; c < Math.min(pages.size(), i + cols); c++) {
                int rows = rows(s, pages.get(c), open);
                spots.add(new int[]{c - i, y, rows});
                tallest = Math.max(tallest, rows);
            }
            y += CARD_HEAD + tallest * CELL + 1 + INSET + GAP;
        }
        int content = Math.max(0, y - GAP), room = room(s);
        int view = query.isBlank() ? Math.max(LEAST_VIEW, Math.min(content, room)) : room;
        int grid = cols * (CARD_W + GAP) - GAP, w = Math.max(LEAST_W, grid + PAD * 2), h = HEAD + view + GAP + INVENTORY_H + PAD;
        int px = (s.width - w) / 2, py = Math.max(EDGE + 4, (s.height - h) / 2 + 2), left = px + (w - grid) / 2;
        int top = py + HEAD, shift = Math.round(Math.max(0, Math.min(content - view, glide.value())));
        List<Card> cards = new ArrayList<>();
        for (int i = 0; i < pages.size(); i++) {
            int[] at = spots.get(i);
            cards.add(new Card(pages.get(i), left + at[0] * (CARD_W + GAP), top + at[1] - shift, at[2], StoragePreview.snapshots().get(pages.get(i))));
        }
        return new Layout(px, py, w, h, top, view, content, cards);
    }

    private static int rows(AbstractContainerScreen<?> s, int page, int open) {
        if (page == open) return Math.max(1, (theirs(s) - BUTTONS + 8) / 9);
        PageSnapshot seen = StoragePreview.snapshots().get(page);
        return seen == null ? UNSEEN_ROWS : Math.max(1, seen.rows() - 1);
    }

    /** How many slots are Hypixel's rather than the player's. */
    private static int theirs(AbstractContainerScreen<?> s) {
        return s.getMenu().slots.size() - 36;
    }

    /** Moves the real slots to where they are drawn. What they are and what a click on one sends stays the game's. */
    public static void prepare(AbstractContainerScreen<?> s) {
        if (!active(s)) {
            restore(s);
            return;
        }
        if (owner != s) {
            if (owner != null) restore(owner);
            owner = s;
            window = new int[]{s.leftPos, s.topPos, s.imageWidth, s.imageHeight};
            for (Slot slot : s.getMenu().slots) originals.put(slot, new int[]{slot.x, slot.y});
            s.hoveredSlot = null;
        }
        layout = lay(s);
        // The whole screen counts as the window, or a click between two pages would throw the held stack out.
        s.leftPos = s.topPos = 0;
        s.imageWidth = s.width;
        s.imageHeight = s.height;
        int open = openPage(s), theirs = 0;
        Card card = null;
        for (Card c : layout.cards) if (c.page == open) card = c;
        LocalPlayer player = Minecraft.getInstance().player;
        for (Slot slot : s.getMenu().slots) {
            slot.x = slot.y = AWAY;
            if (slot.container == player.getInventory()) {
                int i = slot.getContainerSlot();
                if (i < 0 || i >= 36) continue;
                int row = i < 9 ? 3 : i / 9 - 1;
                slot.x = layout.inventoryX() + INSET + 1 + i % 9 * CELL;
                slot.y = layout.inventoryY() + CARD_HEAD + 1 + row * CELL + (row == 3 ? HOTBAR_GAP : 0);
                continue;
            }
            int i = theirs++ - BUTTONS;
            if (card == null || i < 0) continue;
            int y = card.y + CARD_HEAD + 1 + i / 9 * CELL;
            // Scrolled right out of view, it is not there to be drawn or pointed at.
            if (y + 16 <= layout.top || y >= layout.top + layout.view) continue;
            slot.x = card.x + INSET + 1 + i % 9 * CELL;
            slot.y = y;
        }
        StorageSearch.suspend();
    }

    /** Puts the window back the way the game had it. */
    public static void restore(AbstractContainerScreen<?> s) {
        if (owner != s) return;
        originals.forEach((slot, at) -> { slot.x = at[0]; slot.y = at[1]; });
        originals.clear();
        s.leftPos = window[0];
        s.topPos = window[1];
        s.imageWidth = window[2];
        s.imageHeight = window[3];
        s.hoveredSlot = null;
        owner = null;
        layout = null;
    }

    public static boolean hovered(Slot slot, double x, double y) {
        return slot.x != AWAY && within(x, y, slot.x - 1, slot.y - 1, CELL, CELL) && (mine(slot) || layout.showing(y));
    }

    private static boolean mine(Slot slot) {
        return Minecraft.getInstance().player != null && slot.container == Minecraft.getInstance().player.getInventory();
    }

    /** Whether a slot belongs to the open page, which the edges of the pages cut off. */
    public static boolean clips(Object screen, Slot slot) { return owns(screen) && !mine(slot); }

    public static void clip(Object screen, GuiGraphicsExtractor g, Slot slot) {
        if (clips(screen, slot)) g.enableScissor(layout.x, layout.top, layout.x + layout.w, layout.top + layout.view);
    }

    // ── scrolling ─────────────────────────────────────────────────────────────

    private static void scrollTo(float to) {
        scroll = Math.max(0, Math.min(layout == null ? to : layout.maxScroll(), to));
    }

    private static void jump(float to) {
        scrollTo(to);
        glide.set(scroll);
    }

    /** Scrolls just far enough to have all of a page in view, and not at all if it already is. */
    private static void reveal(AbstractContainerScreen<?> s, int page) {
        if (!active(s)) return;
        Layout l = lay(s);
        for (Card c : l.cards) {
            if (c.page != page) continue;
            float top = c.y - l.top + Math.max(0, Math.min(l.maxScroll(), glide.value())), end = top + c.height() - l.view;
            float to = Math.min(top, Math.max(end, scroll));
            scroll = Math.max(0, Math.min(l.maxScroll(), to));
        }
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    public static void render(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my, float delta) {
        if (layout != null) scroll = Math.min(scroll, layout.maxScroll());
        glide.glide(scroll, Theme.GLIDE_MS);
        prepare(s);
        Layout l = layout;
        Font font = CloverFont.get();
        g.nextStratum();
        Draw.rect(g, 0, 0, s.width, s.height, Draw.alpha(Theme.bg(), (float) (dark / 100) * entrance.value()));
        entrance.begin(g, l.x + l.w / 2f, l.y + l.h / 2f);
        try {
            Chrome.panel(g, l.x, l.y, l.w, l.h);
            Chrome.cursorLight(g, l.x, l.y, l.w, l.h, mx, my);
            Chrome.watermark(g, l.x, l.y, l.w, l.h);
            Chrome.motif(g, l.x, l.y, l.w, Theme.RADIUS_LG);
            header(g, font, l, s, mx, my);
            int open = openPage(s), at = highlighted(open);
            boolean carrying = !s.getMenu().getCarried().isEmpty();
            // Items cannot be faded, so they come in once the pane behind them is nearly there.
            boolean items = entrance.value() > .5f;
            g.enableScissor(l.x + 1, l.top, l.x + l.w - 1, l.top + l.view);
            try {
                for (Card c : l.cards) if (c.y < l.top + l.view && c.y + c.height() > l.top) page(g, font, l, c, open, at, carrying, items, mx, my);
            } finally {
                g.disableScissor();
            }
            if (l.cards.isEmpty()) Draw.textCentered(g, font, query.isBlank() ? "Loading your storage..." : "Nothing found in the pages you have opened",
                    l.x + l.w / 2, l.top + l.view / 2 - 4, Theme.muted());
            if (l.maxScroll() > 0) Draw.scrollbar(g, l.barX(), l.top, l.view, l.maxScroll(), glide.value(),
                    barHot.to(dragging || overBar(l, mx, my) ? 1 : 0, Theme.EASE_FAST));
            g.nextStratum();
            Chrome.card(g, l.inventoryX(), l.inventoryY(), CARD_W, INVENTORY_H, 0);
            Draw.textBold(g, font, "Your inventory", l.inventoryX() + INSET + 1, l.inventoryY() + 6, Theme.text());
            grid(g, l.inventoryX() + INSET, l.inventoryY() + CARD_HEAD, 3);
            grid(g, l.inventoryX() + INSET, l.inventoryY() + CARD_HEAD + 3 * CELL + HOTBAR_GAP, 1);
            Chrome.button(g, font, overButton(l, mx, my, buttonHot), l.x + PAD, l.buttonY(), BUTTON_W, BUTTON_H, "Hypixel's menu", false);
            if (items) {
                // The game's own drawing, for the stacks being dragged out and the highlight under the mouse.
                g.nextStratum();
                boolean flat = Draw.flat(false);
                s.extractContents(g, mx, my, delta);
                Draw.flat(flat);
                if (!query.isBlank()) marks(g, s, l);
            }
        } finally {
            entrance.end(g);
        }
        s.extractCarriedItem(g, mx, my);
        s.extractTooltip(g, mx, my);
    }

    private static void header(GuiGraphicsExtractor g, Font font, Layout l, AbstractContainerScreen<?> s, int mx, int my) {
        int x = l.x + PAD + 2;
        Draw.title(g, font, "Storage", x, l.y + 11, Theme.text());
        int unseen = 0, all = known.isEmpty() ? l.cards.size() : known.size();
        for (int page : known) if (!StoragePreview.hasSnapshot(page)) unseen++;
        String under = !query.isBlank() ? found(l, s)
                : unseen > 0 ? unseen + (unseen == 1 ? " page" : " pages") + " to open once" : all + (all == 1 ? " page" : " pages");
        Draw.text(g, font, Draw.fit(font, under, l.searchX() - x - 8), x, l.y + 27, Theme.muted());
        boolean hot = within(mx, my, l.searchX(), l.searchY(), SEARCH_W, SEARCH_H);
        Chrome.search(g, font, l.searchX(), l.searchY(), SEARCH_W, SEARCH_H, query, "Search items...",
                searchFocus.to(typing ? 1 : 0, Theme.EASE_FAST), searchHot.to(hot ? 1 : 0, Theme.EASE_FAST), caret, typing);
    }

    private static String found(Layout l, AbstractContainerScreen<?> s) {
        int stacks = 0, pages = 0;
        for (Card c : l.cards) {
            int n = StoragePreview.matchesIn(c.page, query);
            stacks += n;
            if (n > 0) pages++;
        }
        return stacks == 0 ? "No matches" : stacks + " found in " + pages + (pages == 1 ? " page" : " pages");
    }

    private static void page(GuiGraphicsExtractor g, Font font, Layout l, Card c, int open, int at, boolean carrying, boolean items, int mx, int my) {
        // One stratum each: everything in one is checked against everything else in it, and a wall of
        // pages is hundreds of items.
        g.nextStratum();
        boolean live = c.page == open, over = l.showing(my) && within(mx, my, c.x, c.y, CARD_W, c.height());
        float hover = hovers.computeIfAbsent(c.page, p -> new Anim(0)).to(over && !live ? 1 : 0, Theme.EASE_FAST);
        float on = lit.computeIfAbsent(c.page, p -> new Anim(0)).to(c.page == at ? 1 : 0, Theme.EASE_FAST);
        Draw.glow(g, c.x, c.y, CARD_W, c.height(), Theme.RADIUS, Theme.accent(), on);
        Chrome.card(g, c.x, c.y, CARD_W, c.height(), hover);
        if (on > .01f) Draw.roundedRing(g, c.x, c.y, CARD_W, c.height(), Theme.RADIUS, Draw.alpha(Theme.accent(), .9f * on));
        Draw.textBold(g, font, StoragePreview.name(c.page), c.x + INSET + 1, c.y + 6, Draw.lerp(Theme.text(), Theme.accent(), on));
        int right = c.x + CARD_W - INSET;
        BitSet matches = StoragePreview.searchMatches(c.seen, query);
        if (!matches.isEmpty()) {
            String n = matches.cardinality() + " found";
            Chrome.pill(g, font, n, right - Chrome.pillWidth(font, n), c.y + 4, Theme.onAccent(), Theme.accent());
        } else if (c.page == at) Draw.textRight(g, font, live ? "Open" : "Opening...", right, c.y + 6, Theme.accent());
        else if (c.seen != null) Draw.textRight(g, font, c.seen.age(System.currentTimeMillis()), right, c.y + 6, Theme.dim());
        int gx = c.x + INSET, gy = c.y + CARD_HEAD;
        grid(g, gx, gy, c.rows);
        if (live) return;
        if (c.seen == null) {
            Draw.textCentered(g, font, "Open once to see inside", c.x + CARD_W / 2, gy + c.rows * CELL / 2 - 3, Theme.muted());
            return;
        }
        if (!items) return;
        Font game = Minecraft.getInstance().font;
        for (int i = 0; i < c.rows * 9; i++) {
            int x = gx + 1 + i % 9 * CELL, y = gy + 1 + i / 9 * CELL;
            if (i % 9 == 0) g.nextStratum();
            if (y + 16 <= l.top || y >= l.top + l.view) continue;
            ItemStack stack = c.seen.at(i + BUTTONS);
            if (stack.isEmpty()) continue;
            RarityOutline.behindHotbar(g, x, y, stack);
            g.item(stack, x, y);
            if (stack.isBarVisible()) g.itemDecorations(game, stack, x, y);
            else if (stack.getCount() > 1) {
                // The game lays a stack's number out afresh every frame, and this is hundreds of them.
                boolean flat = Draw.flat(false);
                Draw.textRight(g, game, Integer.toString(stack.getCount()), x + 17, y + 9, 0xFFFFFFFF);
                Draw.flat(flat);
            }
            if (!query.isBlank()) mark(g, x, y, matches.get(i + BUTTONS));
            if (over && !carrying && within(mx, my, x - 1, y - 1, CELL, CELL)) {
                Draw.roundedRect(g, x, y, 16, 16, 2, Draw.alpha(Theme.text(), .22f));
                g.setTooltipForNextFrame(game, stack, mx, my);
            }
        }
    }

    /** A recessed tray with faint lines across it, rather than a box for every slot: far less to draw. */
    private static void grid(GuiGraphicsExtractor g, int x, int y, int rows) {
        int w = 9 * CELL + 1, h = rows * CELL + 1, line = Draw.alpha(Theme.text(), .07f);
        Draw.roundedRect(g, x, y, w, h, 4, Draw.alpha(Theme.input(), .72f));
        for (int c = 1; c < 9; c++) Draw.rect(g, x + c * CELL, y + 1, 1, h - 2, line);
        for (int r = 1; r < rows; r++) Draw.rect(g, x + 1, y + r * CELL, w - 2, 1, line);
        Draw.roundedRing(g, x, y, w, h, 4, Draw.alpha(Theme.line(), .55f));
    }

    /** The search's marks on the slots that are really there. */
    private static void marks(GuiGraphicsExtractor g, AbstractContainerScreen<?> s, Layout l) {
        g.nextStratum();
        for (Slot slot : s.getMenu().slots) {
            if (slot.x == AWAY || !slot.hasItem()) continue;
            boolean match = StorageSearch.matches(slot.getItem(), query);
            if (mine(slot)) {
                if (match && StorageSearch.includesInventory()) mark(g, slot.x, slot.y, true);
                continue;
            }
            g.enableScissor(l.x, l.top, l.x + l.w, l.top + l.view);
            mark(g, slot.x, slot.y, match);
            g.disableScissor();
        }
    }

    private static void mark(GuiGraphicsExtractor g, int x, int y, boolean match) {
        if (match) Draw.roundedRing(g, x - 1, y - 1, 18, 18, 4, Theme.accent());
        else Draw.rect(g, x, y, 16, 16, Draw.alpha(Theme.bg(), .7f));
    }

    private static Anim overButton(Layout l, double mx, double my, Anim hot) {
        hot.to(within(mx, my, l.x + PAD, l.buttonY(), BUTTON_W, BUTTON_H) ? 1 : 0, Theme.EASE_FAST);
        return hot;
    }

    private static boolean overBar(Layout l, double mx, double my) {
        return l.maxScroll() > 0 && within(mx, my, l.barX() - 3, l.top, BAR, l.view);
    }

    /** On Hypixel's own window: the way back to this one. */
    private static void drawReturn(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my) {
        if (!SkyBlock.here() || !fits(s)) return;
        int[] at = returnAt(s);
        g.nextStratum();
        buttonHot.to(within(mx, my, at[0], at[1], BUTTON_W, BUTTON_H) ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, CloverFont.get(), buttonHot, at[0], at[1], BUTTON_W, BUTTON_H, "All pages", false);
    }

    private static int[] returnAt(AbstractContainerScreen<?> s) {
        return new int[]{s.leftPos + s.imageWidth - BUTTON_W, Math.max(2, s.topPos - BUTTON_H - 3)};
    }

    // ── input ─────────────────────────────────────────────────────────────────

    /** Whether the click was for this view rather than for a slot. */
    private static boolean click(Minecraft mc, AbstractContainerScreen<?> s, double x, double y, int button) {
        boolean left = button == InputConstants.MOUSE_BUTTON_LEFT;
        if (enabled && classic && SkyBlock.here() && fits(s)) {
            int[] at = returnAt(s);
            if (!left || !within(x, y, at[0], at[1], BUTTON_W, BUTTON_H)) return false;
            classic = false;
            return true;
        }
        if (!active(s)) return false;
        prepare(s);
        Layout l = layout;
        boolean search = within(x, y, l.searchX(), l.searchY(), SEARCH_W, SEARCH_H);
        type(mc, s, search && left);
        for (Slot slot : s.getMenu().slots) if (hovered(slot, x, y)) return false;
        if (!left) return true;
        if (search) {
            if (!query.isEmpty() && x >= l.searchX() + SEARCH_W - 16) search("");
        } else if (within(x, y, l.x + PAD, l.buttonY(), BUTTON_W, BUTTON_H)) {
            classic = true;
            restore(s);
            StorageSearch.resume();
        } else if (overBar(l, x, y)) {
            int thumb = Draw.scrollbar(null, l.barX(), l.top, l.view, l.maxScroll(), scroll, 0), size = Draw.scrollThumb(l.view, l.maxScroll());
            grab = y >= thumb && y < thumb + size ? (int) y - thumb : size / 2;
            dragging = true;
            jump(Draw.scrollFromThumb(l.top, l.view, l.maxScroll(), (int) y, grab));
        } else if (l.showing(y)) {
            for (Card c : l.cards) if (within(x, y, c.x, c.y, CARD_W, c.height())) open(mc, s, c.page);
        }
        return true;
    }

    /** Asks Hypixel for a page, the way typing its command would. */
    private static void open(Minecraft mc, AbstractContainerScreen<?> s, int page) {
        long now = System.currentTimeMillis();
        if (page == openPage(s) || mc.getConnection() == null || now - openingAt < AGAIN_MS) return;
        // Hypixel would close this page with the stack still on the mouse.
        if (!s.getMenu().getCarried().isEmpty()) {
            Toast.warn("Storage", "Put down what you are holding first");
            return;
        }
        opening = page;
        openingAt = now;
        mouse = new double[]{mc.mouseHandler.xpos(), mc.mouseHandler.ypos()};
        mc.getConnection().sendCommand(command(page));
    }

    static String command(int page) {
        return page > StoragePreview.BACKPACK ? "backpack " + (page - StoragePreview.BACKPACK) : "enderchest " + page;
    }

    /** Where the mouse was when a page was asked for, until that page is here. */
    public static double[] mouseToKeep() {
        return enabled && keepMouse && System.currentTimeMillis() - openingAt < OPENING_MS ? mouse : null;
    }

    private static void type(Minecraft mc, AbstractContainerScreen<?> s, boolean on) {
        if (typing == on) return;
        typing = on;
        mc.onTextInputFocusChange(s, on);
    }

    private static void search(String value) {
        query = value;
        scrollTo(0);
    }

    private static boolean key(Minecraft mc, AbstractContainerScreen<?> s, KeyEvent e) {
        if (!typing) {
            if (e.key() != InputConstants.KEY_F || !e.hasControlDown()) return false;
            type(mc, s, true);
            return true;
        }
        switch (e.key()) {
            case InputConstants.KEY_ESCAPE, InputConstants.KEY_RETURN -> type(mc, s, false);
            case InputConstants.KEY_BACKSPACE -> {
                if (!query.isEmpty()) search(e.hasControlDown() ? "" : query.substring(0, query.offsetByCodePoints(query.length(), -1)));
            }
            case InputConstants.KEY_V -> {
                if (e.hasControlDown()) search(cut(query + mc.keyboardHandler.getClipboard().replaceAll("\\s+", " ")));
            }
            default -> { }
        }
        // While typing, E is a letter and not the way out.
        return true;
    }

    private static boolean character(CharacterEvent e) {
        if (!typing) return false;
        if (e.isAllowedChatCharacter()) search(cut(query + e.codepointAsString()));
        return true;
    }

    private static String cut(String s) { return s.length() > 48 ? s.substring(0, 48) : s; }

    private static boolean within(double x, double y, int left, int top, int w, int h) {
        return x >= left && x < left + w && y >= top && y < top + h;
    }
}
