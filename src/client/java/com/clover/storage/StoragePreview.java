package com.clover.storage;

import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.clover.visual.RarityOutline;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Remembers what was in each storage page and draws it again when you hover that page
 * in the Storage menu.
 *
 * Opening a page gives a window titled "Ender Chest (2/9)" or "Jumbo Backpack (Slot #5)",
 * sometimes with a ✦ before the bracket. In the Storage menu itself a page is known by its
 * place, ender chests in the second row and backpacks in the fourth and fifth, because the
 * items there can be called and look like anything. Ender chest pages keep their number here
 * and backpacks are 100 up.
 *
 * Capture is on tick, not only on close. Closing is how the feature was described -
 * snapshot the page as it closes - but "closed" is not a moment this side of the
 * connection can trust: paging replaces the whole screen, and reading a menu Minecraft
 * is midway through tearing down is how you get an empty snapshot over a page that had
 * things in it. Ticking keeps a copy that is at most one tick stale, so the last one
 * taken is the closing state whether or not the close is clean.
 */
public final class StoragePreview {

    private StoragePreview() {
    }

    private static final Pattern ENDER_WINDOW = Pattern.compile("(?i)^Ender Chest\\b.*\\((\\d+)\\s*/\\s*(\\d+)\\)$");
    private static final Pattern PACK_WINDOW = Pattern.compile("(?i)^.*Backpack\\b.*\\(Slot #(\\d+)\\)$");
    private static final Pattern ENDER_ITEM = Pattern.compile("^Ender Chest Page (\\d+)$");
    private static final Pattern PACK_ITEM = Pattern.compile("^Backpack Slot (\\d+)$");
    /** Backpack slot N is remembered as page BACKPACK + N. */
    static final int BACKPACK = 100;

    private static final Map<Integer, PageSnapshot> SNAPSHOTS = new HashMap<>();

    /**
     * Rows of the page skipped when drawing, counted from the top.
     *
     * The server puts its own furniture in the first row - the close barrier and the
     * page arrows - and that is chrome, not stash. Dropped at draw time rather than at
     * capture so the snapshot stays a faithful copy of the page; if the server ever
     * moves its furniture, this is one number rather than a re-capture.
     */
    private static final int SKIP_ROWS = 1;

    // ── module state, owned here so the card and the feature cannot disagree ──
    private static boolean enabled = true;
    private static boolean capturing = true;
    private static double delayMs = 200;
    private static boolean showCounts = true;

    /** Nudge from the default anchor, set on the placement screen. Resets on restart. */
    static int offsetX = 0;
    static int offsetY = 0;

    /** Which page the cursor is resting on and since when, for the hover delay. */
    private static int hoverPage = -1;
    private static long hoverSince = 0L;

    /** Most recent page seen, so placement has something real to show. */
    private static int lastPage = -1;

    public static Module module() {
        return new Module("storage.preview", "Storage Preview",
                "Hover a storage page to see inside.", "Inventory",
                () -> enabled, v -> enabled = v,
                concat(List.of(
                        new Setting.Section("Preview"),
                        new Setting.Toggle("Snapshot on close",
                                "Remember each page as you leave it.",
                                () -> capturing, v -> capturing = v),
                        new Setting.Slider("Preview delay",
                                "Hover time before it opens.",
                                0, 1000, 50, () -> delayMs, v -> delayMs = v, "ms"),
                        new Setting.Toggle("Show stack sizes",
                                "Draw the count on each stack.",
                                () -> showCounts, v -> showCounts = v),
                        new Setting.Action("Reposition preview",
                                "Drag the preview where you want it.",
                                "Move", StoragePreview::openPlacement)),
                        StorageSearch.settings()));
    }

    private static List<Setting> concat(List<Setting> a, List<Setting> b) {
        List<Setting> out = new java.util.ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static void openPlacement() {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(new PreviewPlacementScreen(mc.gui.screen()));
    }

    public static void init() {
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (!(screen instanceof AbstractContainerScreen<?> container)) return;

            // Registered per screen rather than globally because that is the only shape
            // the screen API offers for these - they hang off a specific screen.
            ScreenEvents.afterTick(screen).register(s -> capture(container));
            ScreenEvents.remove(screen).register(s -> {
                capture(container);
                if (snapshotScreen == container) {
                    // Persist the last observation on close, without rewriting the
                    // entire NBT file repeatedly while an unchanged page stays open.
                    SnapshotStore.markDirty();
                    snapshotScreen = null;
                }
                if (emptyScreen == container) emptyScreen = null;
            });
            ScreenEvents.afterExtract(screen).register(
                    (s, g, mouseX, mouseY, delta) -> { if (!StorageView.owns(container)) draw(container, g); });
        });
    }

    // ── capture ───────────────────────────────────────────────────────────────

    private static void capture(AbstractContainerScreen<?> screen) {
        if (!StorageView.enabled() && !(enabled && capturing)) return;

        String title = plain(screen.getTitle());
        int page = pageOfTitle(title), count = 0;
        if (page < 0) return;
        Matcher m = ENDER_WINDOW.matcher(title);
        if (m.matches()) count = parse(m.group(2));

        List<ItemStack> items = containerSlots(screen);
        if (items.isEmpty()) return;

        // A newly opened window can be all-empty before its contents arrive. Wait for
        // an empty read to stay stable, but do eventually record a page the player
        // really cleared instead of showing old items forever.
        PageSnapshot existing = SNAPSHOTS.get(page);
        long now = System.currentTimeMillis();
        if (allEmpty(items) && existing != null && existing.filled() > 0) {
            if (emptyScreen != screen) {
                emptyScreen = screen;
                emptySince = now;
            }
            if (now - emptySince < 400) return;
        } else {
            emptyScreen = null;
        }

        boolean unchanged = existing != null && existing.pageCount() == count && sameItems(items, existing.items());
        // Keeping a window open used to copy every component of every stack twenty
        // times a second, and dirty the NBT file even when its contents never changed.
        // Refresh the observation time once a second using the same immutable items.
        if (unchanged && snapshotScreen == screen && now - existing.capturedAt() < 1000) return;
        List<ItemStack> saved;
        if (unchanged) saved = existing.items();
        else {
            saved = new ArrayList<>(items.size());
            for (ItemStack stack : items) saved.add(stack.copy());
            saved = List.copyOf(saved);
        }
        SNAPSHOTS.put(page, new PageSnapshot(page, count, saved, now));
        snapshotScreen = screen;
        lastPage = page;
        if (!unchanged) SnapshotStore.markDirty();
    }

    private static boolean allEmpty(List<ItemStack> items) {
        for (ItemStack s : items) {
            if (!s.isEmpty()) return false;
        }
        return true;
    }

    private static AbstractContainerScreen<?> emptyScreen;
    private static AbstractContainerScreen<?> snapshotScreen;
    private static long emptySince;

    static boolean sameItems(List<ItemStack> first, List<ItemStack> second) {
        if (first == second) return true;
        if (first == null || second == null || first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) {
            ItemStack a = first.get(i), b = second.get(i);
            if (a.isEmpty() && b.isEmpty()) continue;
            if (a.getCount() != b.getCount() || !ItemStack.isSameItemSameComponents(a, b)) return false;
        }
        return true;
    }

    /**
     * The window's own slots, without the player inventory underneath.
     *
     * Split by which Container a slot belongs to rather than by index. Index maths
     * ("the first 54 are the chest") holds for a plain chest and stops holding the
     * moment the server opens anything else, and this menu is whatever the server says
     * it is.
     */
    private static List<ItemStack> containerSlots(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        Container playerInv = mc.player == null ? null : mc.player.getInventory();

        List<ItemStack> out = new ArrayList<>();
        try {
            for (Slot slot : screen.getMenu().slots) {
                if (slot.container == playerInv) continue;
                out.add(slot.getItem());
            }
        } catch (RuntimeException ignored) {
            // Reached from remove(), where the menu may already be half torn down. A
            // missed snapshot is a stale preview; throwing here would take the screen
            // down with it.
            return List.of();
        }
        return out;
    }

    // ── geometry ──────────────────────────────────────────────────────────────

    static final int CELL = 18;
    static final int PAD = 8;
    static final int HEADER = 16;

    /**
     * Air between the panel and the game's own window.
     *
     * The first pass sat the panel flush on the window, covering the row of arrows and
     * the close button on the grounds that nobody reads them. It was correct and it
     * looked wrong - two panels touching read as one badly-drawn panel, and the seam is
     * the first thing the eye finds. A gap costs nothing and stops it looking pasted on.
     */
    static final int GAP = 6;

    /**
     * Where the game's storage window last was, remembered so the placement screen has
     * a real frame to aim at instead of a guess.
     *
     * Absolute screen coordinates rather than an offset from centre, because that is
     * what the panel is positioned against and the two must not drift apart. They only
     * hold while the GUI scale is unchanged, which is the case for anything short of
     * changing video settings mid-placement.
     */
    static int[] frameCells;      // x,y pairs for the container's own slots
    static int frameGridLeft = -1;
    static int frameWindowTop = -1;
    static int frameRows = 6;

    /**
     * Panel rectangle for a given anchor, recomputed every time it is needed.
     *
     * Not cached between frames even though drawing and dragging both want it, because
     * the window moves when the game window is resized and a stale rectangle would then
     * be catching drags where nothing is drawn.
     */
    static int[] boundsAt(int gridLeft, int windowTop, int rows, int screenW, int screenH) {
        int w = PageSnapshot.COLS * CELL + PAD * 2;
        int h = PAD + HEADER + rows * CELL + PAD;

        // Columns aligned to the window's columns, floating a gap clear of the top of it.
        int x = gridLeft - PAD;
        int y = windowTop - GAP - h;
        if (y < 4) {
            // No room up there without covering the very pages you point at, so beside it. On the
            // left first, because the item's own tooltip opens to the right.
            int left = x - GAP - w, right = x + PAD * 2 + PageSnapshot.COLS * CELL + GAP;
            x = left >= 4 || right + w > screenW - 4 ? left : right;
            y = windowTop;
        }
        x += offsetX;
        y += offsetY;

        x = clamp(x, 4, Math.max(4, screenW - w - 4));
        y = clamp(y, 4, Math.max(4, screenH - h - 4));
        return new int[]{x, y, w, h};
    }

    /** Records where this window is, and returns the panel rectangle for it. */
    private static int[] bounds(AbstractContainerScreen<?> screen, int rows) {
        Minecraft mc = Minecraft.getInstance();
        Container playerInv = mc.player == null ? null : mc.player.getInventory();

        int count = 0;
        int minX = Integer.MAX_VALUE;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == playerInv) continue;
            minX = Math.min(minX, slot.x);
            count++;
        }
        if (minX == Integer.MAX_VALUE) return null;

        frameGridLeft = screen.leftPos + minX;
        frameWindowTop = screen.topPos;
        frameRows = Math.max(1, count / PageSnapshot.COLS);
        if (frameCells == null || frameCells.length != count * 2) frameCells = new int[count * 2];
        int i = 0;
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == playerInv) continue;
            frameCells[i++] = screen.leftPos + slot.x;
            frameCells[i++] = screen.topPos + slot.y;
        }

        return boundsAt(frameGridLeft, frameWindowTop, rows, screen.width, screen.height);
    }

    /** Rows actually drawn: the page minus the server's furniture row. */
    static int drawnRows(PageSnapshot snap) {
        return snap == null ? Math.max(1, frameRows - SKIP_ROWS) : Math.max(1, snap.rows() - SKIP_ROWS);
    }

    /** The live map, for SnapshotStore to read on save and fill on load. */
    public static Map<Integer, PageSnapshot> snapshots() {
        return SNAPSHOTS;
    }

    /** The most recent page seen, for the placement screen to show something real. */
    static PageSnapshot lastSnapshot() {
        return SNAPSHOTS.get(lastPage);
    }

    // ── draw ──────────────────────────────────────────────────────────────────

    private static void draw(AbstractContainerScreen<?> screen, GuiGraphicsExtractor g) {
        if (!enabled) {
            hoverPage = -1;
            return;
        }

        // hoveredSlot rather than a hit test of our own: it is already correct about
        // inactive and scrolled-away slots, and it is set during the same extract pass
        // this runs at the end of.
        Slot slot = screen.hoveredSlot;
        int page = pageAt(screen, slot);
        if (page != hoverPage) {
            hoverPage = page;
            hoverSince = System.currentTimeMillis();
        }

        PageSnapshot snap = SNAPSHOTS.get(page);

        // The frame is recorded on every container screen, hovered or not, so opening
        // Storage once is enough to teach the placement screen where the window sits.
        int[] b = bounds(screen, drawnRows(snap));
        if (page < 0 || b == null) return;
        if (page >= 0) lastPage = page;

        long now = System.currentTimeMillis();
        if (now - hoverSince < (long) delayMs) return;

        // Above what is already drawn, so the panel is not buried under the slot grid
        // it is sitting on top of.
        g.nextStratum();
        drawPanel(g, snap, page, b, now, false);
    }

    /**
     * The panel itself. Shared with the placement screen so what you place is exactly
     * what you later see - a separate "preview of the preview" would drift.
     */
    static void drawPanel(GuiGraphicsExtractor g, PageSnapshot snap, int page, int[] b, long now, boolean placing) {
        Font font = Minecraft.getInstance().font;
        int x = b[0], y = b[1], w = b[2], h = b[3];
        int rows = drawnRows(snap);

        // Themed rather than grey. A plain hairline border is the correct colour and
        // reads as a debug box - the palette is the only thing tying this panel to the
        // rest of the mod, since it is drawn over the game rather than inside a screen
        // anyone would recognise. At rest the border sits halfway to accent so it is
        // tinted without shouting; while placing it goes the whole way and gains a ring.
        int border = placing ? Theme.accent() : Draw.lerp(Theme.line(), Theme.accent(), 0.55f);
        if (placing) {
            Draw.roundedRect(g, x - 2, y - 2, w + 4, h + 4, Theme.RADIUS + 2,
                    Draw.alpha(Theme.accent(), 0.22f));
        }
        Draw.roundedOutline(g, x, y, w, h, Theme.RADIUS, border, Theme.surface());

        String title;
        String right;
        if (snap == null) {
            title = page > 0 ? name(page) : "Storage Preview";
            right = placing ? "drag to place" : "not seen yet";
        } else {
            title = name(snap.page());
            right = placing ? "drag to place" : snap.age(now);
        }
        Draw.text(g, font, Draw.fit(font, title, w - PAD * 2 - font.width(right) - 6), x + PAD, y + PAD, placing ? Theme.accent() : Theme.text());
        Draw.textRight(g, font, right, x + w - PAD, y + PAD,
                placing ? Theme.accent() : Theme.dim());

        // Splits header from grid. Without it the title floats over the cells and the
        // panel reads as one undifferentiated box.
        Draw.rect(g, x + PAD, y + PAD + 11, w - PAD * 2, 1, Draw.alpha(Theme.accent(), 0.35f));

        int gx = x + PAD;
        int gy = y + PAD + HEADER;
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < PageSnapshot.COLS; c++) {
                int cx = gx + c * CELL;
                int cy = gy + r * CELL;
                Draw.roundedRect(g, cx, cy, CELL - 2, CELL - 2, 2, Theme.input());

                if (snap == null) continue;
                ItemStack stack = snap.at((r + SKIP_ROWS) * PageSnapshot.COLS + c);
                if (stack.isEmpty()) continue;
                RarityOutline.behindHotbar(g, cx, cy, stack);
                g.item(stack, cx, cy);
                if (showCounts) g.itemDecorations(font, stack, cx, cy);
            }
        }
        // Only an opened page's items are ever sent to the game, so say what to do about it.
        if (snap == null && !placing) {
            g.nextStratum();
            int cy = gy + rows * CELL / 2;
            Draw.roundedRect(g, x + PAD, cy - 14, w - PAD * 2, 27, Theme.RADIUS_SM, Theme.surface());
            Draw.textCentered(g, font, "Open this page once", x + w / 2, cy - 10, Theme.text());
            Draw.textCentered(g, font, "and Clover will remember it", x + w / 2, cy + 1, Theme.muted());
        }
    }

    // ── helpers ───────────────────────────────────────────────────────────────


    // ── shared with StorageSearch ─────────────────────────────────────────────

    /** True for the root Storage menu and for any single page of it. */
    static boolean isStorageWindow(AbstractContainerScreen<?> screen) {
        String t = plain(screen.getTitle());
        return t.equalsIgnoreCase("Storage") || pageOfTitle(t) >= 0;
    }

    static int pageOfTitle(String title) {
        Matcher m = ENDER_WINDOW.matcher(title);
        if (m.matches()) return parse(m.group(1));
        m = PACK_WINDOW.matcher(title);
        return m.matches() ? BACKPACK + parse(m.group(1)) : -1;
    }

    /** What to call a page: the player's name for it, or else Hypixel's. */
    static String name(int page) {
        String given = StorageView.names().get(page);
        return given == null ? ownName(page) : given;
    }

    static String ownName(int page) {
        return page > BACKPACK ? "Backpack " + (page - BACKPACK) : "Ender Chest " + page;
    }

    /** The page a slot of the Storage menu opens, or -1. */
    static int pageAt(AbstractContainerScreen<?> screen, Slot slot) {
        if (slot == null || !slot.hasItem()) return -1;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && slot.container == mc.player.getInventory()) return -1;
        ItemStack stack = slot.getItem();
        // A page not bought yet, and a backpack slot with no backpack in it.
        if (stack.is(Items.STAINED_GLASS_PANE.red()) || stack.is(Items.STAINED_GLASS_PANE.brown())) return -1;
        if (plain(screen.getTitle()).equalsIgnoreCase("Storage")) {
            int i = slot.index;
            if (i >= 9 && i < 18) return i - 8;
            if (i >= 27 && i < 45) return BACKPACK + i - 26;
        }
        return pageOf(stack);
    }

    static boolean hasSnapshot(int page) {
        return SNAPSHOTS.containsKey(page);
    }

    /** How many stacks in a remembered page match, furniture row excluded. */
    static int matchesIn(int page, String query) {
        PageSnapshot snap = SNAPSHOTS.get(page);
        return searchMatches(snap, query).cardinality();
    }

    private record SearchMatch(List<ItemStack> items, BitSet slots) { }
    private static String matchQuery = "";
    private static final Map<Integer, SearchMatch> matchCache = new HashMap<>();
    private static final BitSet NO_MATCHES = new BitSet();

    /** A single pass answers both the page count and every highlighted slot. */
    static BitSet searchMatches(PageSnapshot snap, String query) {
        String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals(matchQuery)) {
            matchQuery = normalized;
            matchCache.clear();
        }
        if (snap == null || normalized.isEmpty()) return NO_MATCHES;
        SearchMatch cached = matchCache.get(snap.page());
        if (cached != null && cached.items() == snap.items()) return cached.slots();
        BitSet slots = new BitSet(snap.items().size());
        for (int i = SKIP_ROWS * PageSnapshot.COLS; i < snap.items().size(); i++) {
            ItemStack stack = snap.at(i);
            if (!stack.isEmpty() && plain(stack.getHoverName()).toLowerCase(Locale.ROOT).contains(normalized))
                slots.set(i);
        }
        // Page numbers are bounded by the server menu in normal use; cap the cache
        // too so stale snapshots from another server cannot accumulate indefinitely.
        if (matchCache.size() >= 128) matchCache.clear();
        matchCache.put(snap.page(), new SearchMatch(snap.items(), slots));
        return slots;
    }

    static String plainText(Component c) {
        return plain(c);
    }

    static String plainText(String text) {
        return text == null ? "" : LEGACY_FORMAT.matcher(text).replaceAll("").trim();
    }

    static int pageNumber(String title) {
        String name = plainText(title);
        Matcher m = ENDER_ITEM.matcher(name);
        if (m.matches()) return parse(m.group(1));
        m = PACK_ITEM.matcher(name);
        return m.matches() ? BACKPACK + parse(m.group(1)) : -1;
    }

    private static int pageOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return -1;
        return pageNumber(stack.getHoverName().getString());
    }

    /**
     * Component text with formatting removed.
     *
     * getString() drops styles that arrived as style objects, but a server is free to
     * put legacy section codes in the literal text and this one does colour its titles,
     * so both have to go or every match fails on an invisible prefix.
     */
    private static String plain(Component c) {
        if (c == null) return "";
        return plainText(c.getString());
    }

    private static final Pattern LEGACY_FORMAT = Pattern.compile("§[0-9A-Fa-fK-Ok-orRxX]");

    private static int parse(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(Math.max(lo, hi), v));
    }
}
