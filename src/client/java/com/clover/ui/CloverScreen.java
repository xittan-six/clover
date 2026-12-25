package com.clover.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The Clover menu: a sidebar of places and a grid of module cards, with one module's
 * settings opening as a drawer under its row of cards.
 *
 * <h2>Shape</h2>
 * Two floating cards, not one slab: the sidebar (brand, Browse, Categories, Tools and your
 * profile) and the content (a header with the page title and search, then the page). A
 * page is a grid of cards grouped under ruled headings; a card shows what a module is,
 * whether it is on, and its key, and switches it in one click. Its settings are the same
 * {@link SettingsScreen} rows the standalone page uses, embedded, so the two never differ.
 *
 * <h2>Motion</h2>
 * The menu rises and fades in and out ({@link Chrome.Transition}); a new page fades up; the
 * category bead slides to where you went; a drawer opens as a reveal while the clicked card
 * holds still; switching a module sweeps a line of accent across its card. Every duration
 * goes through {@link Anim}, so the Animations setting slows, shortens or removes all of it.
 */
public class CloverScreen extends Screen {
    private final ModuleRegistry registry;
    private final String brand;
    private static String category, expandedId;
    private static String query = "";
    private static int scroll;
    private static final String APPEARANCE = "@appearance", KEYBINDS = "@keybinds";
    private record ViewState(String category, String query, int scroll, String expanded) { }
    private static final Map<ModuleRegistry, ViewState> views = new WeakHashMap<>();
    private static ModuleRegistry activeRegistry;

    private String binding;
    private boolean suppressCharacter;
    private boolean searchFocused = true;
    private int contentHeight, navScroll, refreshTicks, bindTicks, resultCount;
    private SettingsScreen editor;
    private Module editingModule;
    /** The drawer that was open before, still drawn while it folds away. */
    private SettingsScreen closingEditor;
    private Module closingModule;
    /** Where the list is drawn; chases the static {@link #scroll}, which is where it is going. */
    private float shownScroll;
    private final Anim scrollAnim = new Anim();
    /** The selected place's bead, which slides to the new item instead of reappearing there. */
    private final Anim navBar = new Anim();
    private boolean navBarShown;
    private Map<String, List<Module>> groups;
    private final Map<String, String> matchSummaries = new HashMap<>();
    private final Map<String, Anim> anims = new HashMap<>();
    private final Module appearance = appearance();
    private final Chrome.Transition transition = new Chrome.Transition();
    private final Chrome.Tip tip = new Chrome.Tip();
    private final Draw.Caret caret = new Draw.Caret();
    /** When the page last changed, for the content's fade-up. */
    private long pageAt = System.nanoTime() - 10_000_000_000L;
    private boolean closeScheduled;

    /** Shared with the dropdown menu, which has no sidebar and opens this as its own page. */
    public static Module appearance() {
        return Module.group("ui.appearance", "Appearance", "Theme, motion and interface preferences.", "Appearance", List.of(
                new Setting.Choice("Theme", "Shared by both menus, every popup and your readouts.", Theme.palettes().stream().map(Palette::name).toList(),
                        () -> Theme.palette().name(), name -> Theme.palettes().stream().filter(p -> p.name().equals(name)).findFirst()
                                .ifPresent(p -> { Theme.set(p); UiSounds.selected(p); })),
                new Setting.Choice("Menu style", "Pages: one module at a time. Dropdown: every category as a column.",
                        Theme.MENU_STYLES, Theme::menuStyle, Theme::menuStyle),
                new Setting.Choice("Animations", "Smooth plays everything. Reduced is quicker and drops decoration. Off is instant.",
                        Theme.MOTION_STYLES, Theme::motion, Theme::motion),
                new Setting.Slider("Menu opacity", "How much of the game shows through.", 60, 100, 2,
                        () -> Theme.panelOpacity() * 100, value -> Theme.panelOpacity((float) value / 100f), "%"),
                new Setting.Slider("Menu sounds", "How loud each theme's sounds are when you open the menu, switch things and pick a theme. 0 turns them off.",
                        0, 100, 5, () -> UiSounds.volume(), value -> UiSounds.volume((int) Math.round(value)), "%"),
                new Setting.Action("Menu position and size",
                        "Drag the menu by its top edge and resize it by its edges. Double-click the top to reset.",
                        "Reset", MenuFrame::reset)));
    }
    private final Map<String, List<Module>> appearanceGroups = Map.of("Appearance", List.of(appearance));
    private final Module keybinds = Module.group("ui.keybinds", "Keybinds", "Click a key to set it, right-click to clear it.", "Keybinds",
            List.of(new Setting.Binds("Keybinds", this::binds)));
    private final Map<String, List<Module>> keybindsGroups = Map.of("Keybinds", List.of(keybinds));
    /** The list behind that page. Kept, and dropped every second, so a new command shows up without a walk per frame. */
    private List<Setting.Bind> bindList;
    private int beforeSearchScroll;
    private String beforeSearchExpanded;
    private final List<Placed> cards = new ArrayList<>();
    private final List<Heading> headings = new ArrayList<>();
    private final List<Nav> nav = new ArrayList<>();
    /**
     * One card, and the drawer under its row when this card owns it. {@code geometry} is null
     * on a full page (Appearance, Keybinds), whose settings stand on the page with no card.
     */
    private record Placed(Module module, ModuleCardLayout geometry, int bodyY, int bodyH, SettingsScreen body) { }
    private record Heading(String title, int count, int y) { }
    /** A sidebar row; {@code label} rows are the small group titles and take no clicks. */
    private record Nav(String title, String category, int y, boolean label) { }

    private static final int HEADER = 40, BRAND_H = 42, NAV_ROW = 19, NAV_PITCH = 20, NAV_LABEL = 15,
            HEADING_H = 22, BODY_GAP = 6, GALLERY_H = 64, SEARCH_H = 18;

    public CloverScreen(String brand, ModuleRegistry registry) {
        super(Component.literal(brand));
        this.brand = brand;
        this.registry = registry;
        if (activeRegistry != registry) {
            if (activeRegistry != null) views.put(activeRegistry, new ViewState(category, query, scroll, expandedId));
            ViewState view = views.get(registry);
            category = view == null ? registry.browserView() : view.category();
            query = view == null ? "" : view.query();
            scroll = view == null ? 0 : view.scroll();
            expandedId = view == null ? null : view.expanded();
            if (view == null && ModuleRegistry.FAVORITES.equals(category))
                expandedId = registry.favorites().values().stream().flatMap(List::stream).map(Module::id).findFirst().orElse(null);
            activeRegistry = registry;
        }
        shownScroll = scroll;
    }

    @Override
    protected void init() {
        if (editor != null) editor.init(width, height);
        if (closingEditor != null) closingEditor.init(width, height);
    }

    @Override
    public void tick() {
        super.tick();
        if (transition.done()) { finishClose(); return; }
        // Choosing Dropdown on the Appearance page swaps the menu straight away.
        if (Theme.dropdown() && minecraft != null) {
            minecraft.setScreen(new DropdownScreen(registry));
            return;
        }
        suppressCharacter = false;
        if (editor != null) editor.tick();
        // Most settings are immutable descriptors. Only live notes/command text need
        // a bounded refresh while searching; a frame must not refilter fifty modules.
        if (++refreshTicks >= 10) {
            refreshTicks = 0;
            if (!query.isBlank() && (editor == null || !editor.capturesKeyboard())) registry.invalidateSearch();
        }
        if (++bindTicks >= 20) {
            bindTicks = 0;
            bindList = null;
        }
    }

    /** Escape and the close key fade the menu out first; the real close follows when that ends. */
    @Override
    public void onClose() {
        if (transition.close()) {
            if (editor != null) editor.cancelInteractions();
            binding = null;
            return;
        }
        finishClose();
    }

    private void finishClose() {
        if (closeScheduled) return;
        closeScheduled = true;
        super.onClose();
    }

    @Override
    public void removed() {
        views.put(registry, new ViewState(category, query, scroll, expandedId));
        registry.browserView(category);
        if (editor != null) editor.cancelInteractions();
        super.removed();
    }

    // ── geometry ──────────────────────────────────────────────────────────────

    /** The panel's rectangle is the player's to move and resize: see {@link MenuFrame}. */
    private final MenuFrame frame = new MenuFrame();
    private int panelX() { return MenuFrame.x(width); }
    private int panelY() { return MenuFrame.y(height); }
    private int panelW() { return MenuFrame.w(width); }
    private int panelH() { return MenuFrame.h(height); }
    private int sidebarW() { return Math.min(156, Math.max(118, Math.round(panelW() * .23f))); }
    private int contentX() { return panelX() + sidebarW() + Theme.SPLIT; }
    private int contentW() { return panelW() - sidebarW() - Theme.SPLIT; }
    private int contentTop() { return panelY() + HEADER + 1; }
    private int contentBottom() { return panelY() + panelH() - 3; }
    private int innerX() { return contentX() + 10; }
    private int innerW() { return Math.max(80, contentW() - 22); }
    private int navTop() { return panelY() + BRAND_H; }
    private int navBottom() { return Math.max(navTop() + 20, footerTop() - 6); }
    /** The top of the footer: Tools (Keybinds, Edit HUD, Appearance). */
    private int footerTop() { return panelY() + panelH() - 8 - NAV_LABEL - NAV_PITCH * 3; }
    private int toolY(int i) { return footerTop() + NAV_LABEL + i * NAV_PITCH; }
    private int searchW() { return Math.max(90, Math.min(210, Math.round(contentW() * .36f))); }
    private int searchX() { return contentX() + contentW() - 10 - searchW(); }
    private int searchY() { return panelY() + (HEADER - SEARCH_H) / 2; }
    private int maxScroll() { return Math.max(0, contentHeight - (contentBottom() - contentTop())); }
    private int navHeight() {
        int h = 0;
        for (Nav n : nav) h = Math.max(h, n.y() + navScroll - navTop() + (n.label() ? NAV_LABEL : NAV_PITCH));
        return h;
    }
    private int maxNavScroll() { return Math.max(0, navHeight() - (navBottom() - navTop())); }
    private boolean pageMode() {
        return KEYBINDS.equals(category) || APPEARANCE.equals(category) && query.isBlank();
    }
    private int columns() { return Math.max(1, (innerW() + Theme.GAP) / (Theme.CARD_MIN_W + Theme.GAP)); }
    private int cardW() { int c = columns(); return (innerW() - Theme.GAP * (c - 1)) / c; }

    private Anim anim(String key) { return anims.computeIfAbsent(key, ignored -> new Anim()); }

    /** A card's animations and caches, held per module object so a frame builds no keys. */
    private static final class Motion {
        final Anim row = new Anim(), toggle = new Anim(), open = new Anim(), star = new Anim();
        final Anim toggleHot = new Anim(), starHot = new Anim(), gearHot = new Anim(), key = new Anim();
        /** Null until shown: a drawer first seen at rest starts open, one opened by a click starts at 0. */
        Anim body;
        /** When the module was last switched from its card, for the sweep across it. */
        long switchedAt = Long.MIN_VALUE;
        List<String> lines = List.of();
        String linesText;
        int linesWidth = -1;
    }

    private final Map<Module, Motion> motion = new IdentityHashMap<>();

    private Motion motion(Module module) { return motion.computeIfAbsent(module, ignored -> new Motion()); }

    private Anim bodyAnim(Module module) {
        Motion m = motion(module);
        if (m.body == null) m.body = new Anim();
        return m.body;
    }

    /** The drawer's height at rest, kept from the resting pass so the drawn pass does not lay out again. */
    private int editorFull;

    /** Moves the list without animating: scrolling a different list into place reads as the old one sliding away. */
    private void jumpTo(int value) {
        scroll = value;
        shownScroll = value;
        scrollAnim.set(value);
    }

    /** A new page: the list jumps, and the content fades up. */
    private void newPage() {
        jumpTo(0);
        pageAt = System.nanoTime();
    }

    private void dropClosing() {
        if (closingModule != null) motion(closingModule).body = null;
        closingEditor = null;
        closingModule = null;
    }

    private void results() {
        // The header search is global; keeping a hidden category filter made real features appear missing.
        // Keybinds keeps its own page while searching: the box filters the keys on it.
        Map<String, List<Module>> next = KEYBINDS.equals(category) ? keybindsGroups
                : !query.isBlank() ? registry.grouped(null, query)
                : APPEARANCE.equals(category) ? appearanceGroups
                : ModuleRegistry.FAVORITES.equals(category) ? registry.favorites() : registry.grouped(category, "");
        if (groups == next) return;
        groups = next;
        resultCount = 0;
        matchSummaries.clear();
        for (List<Module> group : groups.values()) for (Module module : group) {
            resultCount++;
            List<String> labels = SettingsSearch.matchingLabels(module, query);
            if (!labels.isEmpty()) {
                String text = String.join(", ", labels.subList(0, Math.min(2, labels.size())));
                matchSummaries.put(module.id(), "Matches: " + text + (labels.size() > 2 ? " +" + (labels.size() - 2) : ""));
            }
        }
    }

    /** Every key the browser can reach, in sidebar order, once each. */
    private List<Setting.Bind> binds() {
        if (bindList != null) return bindList;
        List<Setting.Bind> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        out.add(new Setting.Bind(Keybinds.OPEN_MENU, "Open menu", "", "Menu"));
        for (Map.Entry<String, List<Module>> group : registry.grouped(null, "").entrySet()) for (Module module : group.getValue()) {
            if (module.settings() == null) continue;
            for (Setting setting : module.settings()) {
                if (setting instanceof Setting.KeyAction action && Keybinds.worthAKey(action.id()) && seen.add(action.id())) {
                    String name = action.label().endsWith(" key") ? action.label().substring(0, action.label().length() - 4) : action.label();
                    out.add(new Setting.Bind(action.id(), name, name.equals(module.title()) ? "" : module.title(), group.getKey()));
                } else if (setting instanceof Setting.Command command && seen.add(command.id())) {
                    out.add(new Setting.Bind(command.id(), command.command().isBlank() ? "Empty command" : command.command(), module.title(), group.getKey()));
                }
            }
        }
        // A switch set before the list was cut still works, so it has to stay where it can be cleared.
        for (Module module : registry.all()) {
            String id = Keybinds.moduleId(module);
            if (Keybinds.get(id) != Keybinds.NONE && seen.add(id)) out.add(new Setting.Bind(id, module.title(), "", module.category()));
        }
        bindList = List.copyOf(out);
        return bindList;
    }

    private Module visibleModule(String id) {
        if (id == null) return null;
        for (List<Module> group : groups.values()) for (Module module : group)
            if (id.equals(module.id())) return module;
        return null;
    }

    private void ensureEditor(Module module) {
        if (editingModule == module && editor != null) return;
        SettingsScreen previous = editor;
        Module previousModule = editingModule;
        editingModule = module;
        if (module != null && module == closingModule && closingEditor != null) {
            // Reopened while still folding: the same drawer turns round.
            editor = closingEditor;
        } else {
            editor = module == null || !module.hasSettings() ? null : SettingsScreen.embedded(this, brand, module);
            if (editor != null) editor.init(width, height);
        }
        if (closingModule == module) { closingEditor = null; closingModule = null; }
        if (previous != null && previous != editor) {
            previous.cancelInteractions();
            dropClosing();
            closingEditor = previous;
            closingModule = previousModule;
        }
    }

    // ── layout ────────────────────────────────────────────────────────────────

    private void layout() {
        results();
        if (category != null && !ModuleRegistry.FAVORITES.equals(category) && !APPEARANCE.equals(category) && !KEYBINDS.equals(category) && !registry.categories().contains(category)) {
            category = null;
            results();
        }
        ensureEditor(visibleModule(expandedId));
        layoutNav();
        placeCards(false);
        int clamped = Math.max(0, Math.min(scroll, maxScroll()));
        if (clamped != scroll) scroll = clamped;
        // Stepped here, between the passes: the scroll and every drawer glide on one clock,
        // which is what keeps the clicked card still while a drawer above it folds.
        shownScroll = scrollAnim.glide(scroll, Theme.GLIDE_MS);
        placeCards(true);
    }

    private void layoutNav() {
        nav.clear();
        int ny = navTop() - navScroll;
        nav.add(new Nav("BROWSE", null, ny, true));
        ny += NAV_LABEL;
        nav.add(new Nav("Favorites", ModuleRegistry.FAVORITES, ny, false));
        ny += NAV_PITCH;
        nav.add(new Nav("All features", null, ny, false));
        ny += NAV_PITCH + 4;
        nav.add(new Nav("CATEGORIES", null, ny, true));
        ny += NAV_LABEL;
        for (String name : registry.categories()) {
            nav.add(new Nav(name, name, ny, false));
            ny += NAV_PITCH;
        }
        navScroll = Math.max(0, Math.min(navScroll, maxNavScroll()));
    }

    /**
     * Lays the page out twice. {@code animated == false} is where everything comes to rest:
     * it alone sets {@link #contentHeight}, and expand() measures its anchor in it.
     * {@code animated == true} is what is drawn and clicked: the scroll and every drawer
     * height as they are this frame. Positions accumulate as floats and round per row, so
     * a drawer folding above the clicked card and the scroll compensating cancel exactly.
     */
    private void placeCards(boolean animated) {
        cards.clear();
        headings.clear();
        int x = innerX(), w = innerW();
        float offset = animated ? shownScroll : scroll;
        float y = contentTop() + 10 - offset;
        if (pageMode()) {
            // A page of settings, no card: Appearance and Keybinds are places, not modules.
            if (closingModule != null) dropClosing();
            if (APPEARANCE.equals(category)) {
                galleryY = Math.round(y);
                y += galleryH() + 12;
            }
            for (List<Module> group : groups.values()) for (Module module : group) {
                int by = Math.round(y);
                int full = 0;
                if (module == editingModule && editor != null) {
                    full = editor.embeddedHeight(w + 12, query);
                    if (animated) {
                        editor.embeddedBounds(x - 6, by, w + 12, contentTop(), contentBottom(), query);
                        editor.embeddedPopupBounds(contentX() + 4, contentTop(), contentX() + contentW() - 4, contentBottom());
                    }
                }
                cards.add(new Placed(module, null, by, full, full > 0 ? editor : null));
                y += full;
            }
            if (!animated) contentHeight = Math.round(y + offset - contentTop() + 10);
            return;
        }
        int cols = columns(), cw = cardW();
        boolean showHeadings = category == null || ModuleRegistry.FAVORITES.equals(category) || !query.isBlank();
        boolean closingSeen = false;
        for (Map.Entry<String, List<Module>> group : groups.entrySet()) {
            if (showHeadings) {
                headings.add(new Heading(group.getKey(), group.getValue().size(), Math.round(y)));
                y += HEADING_H;
            }
            List<Module> mods = group.getValue();
            for (int i = 0; i < mods.size(); i += cols) {
                int ry = Math.round(y);
                Module owner = null;
                boolean hasEditing = false, hasClosing = false;
                for (int j = i; j < Math.min(mods.size(), i + cols); j++) {
                    if (mods.get(j) == editingModule && editor != null) hasEditing = true;
                    if (mods.get(j) == closingModule) hasClosing = true;
                }
                if (hasEditing && hasClosing && animated) {
                    // Switching between two cards in one row: the drawer stays and changes
                    // content, rather than one folding while another opens in the same place.
                    Anim from = motion(closingModule).body;
                    if (from != null) bodyAnim(editingModule).set(from.value());
                    dropClosing();
                    hasClosing = false;
                }
                if (hasEditing) owner = editingModule;
                else if (hasClosing) owner = closingModule;
                SettingsScreen body = owner == null ? null : owner == editingModule ? editor : closingEditor;
                int head = owner != null && owner.togglable() ? 24 : 6;
                float open = 0;
                if (owner == editingModule && editor != null) {
                    if (!animated) editorFull = editor.embeddedHeight(w - 12, query);
                    open = editorFull + head + 6 + BODY_GAP;
                }
                if (animated && body != null) open = bodyAnim(owner).glide(open, Theme.GLIDE_MS);
                if (owner != null && owner == closingModule) {
                    closingSeen = true;
                    if (animated && open < .5f) body = null;
                }
                int bodyY = ry + ModuleCardLayout.H + BODY_GAP;
                int bodyH = body == null ? 0 : Math.max(0, Math.round(open - BODY_GAP));
                for (int j = i; j < Math.min(mods.size(), i + cols); j++) {
                    Module module = mods.get(j);
                    int keyW = keyPillW(module);
                    ModuleCardLayout geometry = ModuleCardLayout.of(x + (j - i) * (cw + Theme.GAP), ry, cw,
                            module.togglable(), module.hasSettings(), keyW);
                    boolean mine = module == owner;
                    cards.add(new Placed(module, geometry, bodyY, mine ? bodyH : 0, mine && bodyH > 0 ? body : null));
                }
                if (animated && body != null && bodyH > 0) {
                    // Clipped to the drawer's current height: opening is a reveal from the top,
                    // the settings already in their final place, not a squash.
                    body.embeddedBounds(x + 6, bodyY + head, w - 12, contentTop(), Math.min(contentBottom(), bodyY + bodyH - 2), query);
                    body.embeddedPopupBounds(contentX() + 4, contentTop(), contentX() + contentW() - 4, contentBottom());
                }
                y += ModuleCardLayout.H + Math.max(0, open) + Theme.GAP;
            }
            y += 6;
        }
        if (!animated) contentHeight = Math.round(y + offset - contentTop() + 6);
        if (animated && closingModule != null) {
            boolean done = !closingSeen;
            for (Placed placed : cards) if (placed.module() == closingModule && placed.bodyH() == 0 && placed.geometry() != null) {
                Anim b = motion(closingModule).body;
                if (b == null || b.value() < .5f) done = true;
            }
            if (done) dropClosing();
        }
    }

    private int keyPillW(Module module) {
        if (!module.togglable()) return 0;
        String id = Keybinds.moduleId(module);
        int key = Keybinds.get(id);
        if (key == Keybinds.NONE && !id.equals(binding)) return 0;
        return font.width(id.equals(binding) ? "..." : Keybinds.label(key)) + 8;
    }

    private int galleryY;

    // ── drawing ───────────────────────────────────────────────────────────────

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        // The vanilla backdrop blurs the game; it is faded with the menu so closing does not
        // leave a blurred frame behind for a beat after the panel has gone.
        if (transition.value() > .35f) super.extractBackground(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        if (transition.done() && !closeScheduled && minecraft != null) minecraft.execute(this::finishClose);
        lastMouseX = mouseX; lastMouseY = mouseY;
        layout();
        Chrome.backdrop(g, width, height, transition.value());
        transition.begin(g, panelX() + panelW() / 2f, panelY() + panelH() / 2f);
        try {
            int px = panelX(), py = panelY();
            Chrome.panel(g, px, py, sidebarW(), panelH());
            Chrome.panel(g, contentX(), py, contentW(), panelH());
            drawSidebar(g, mouseX, mouseY);
            drawContent(g, mouseX, mouseY);
            drawHeader(g, mouseX, mouseY);
            Chrome.motif(g, contentX(), py, contentW(), Theme.RADIUS_LG);
            frame.draw(g, font, width, height, mouseX, mouseY);
            if (editor != null) editor.renderEmbeddedOverlay(g, mouseX, mouseY);
            if (binding != null) bindingHint(g);
            tip.draw(g, font, mouseX, mouseY, width, height);
        } finally {
            transition.end(g);
        }
    }

    /** While a key is being listened for, a strip at the foot of the content says how to answer. */
    private void bindingHint(GuiGraphicsExtractor g) {
        String text = "Press a key or mouse button  ·  Esc clears";
        int w = font.width(text) + 16, x = contentX() + (contentW() - w) / 2, y = contentBottom() - 22;
        g.nextStratum();
        Draw.shadow(g, x, y, w, 16, Theme.RADIUS_SM, .8f);
        Draw.box(g, x, y, w, 16, Theme.RADIUS_SM, Theme.surface(), Draw.alpha(Theme.accent(), .7f));
        Draw.text(g, font, text, x + 8, y + 4, Theme.text());
    }

    private void drawSidebar(GuiGraphicsExtractor g, int mx, int my) {
        int x = panelX(), y = panelY(), w = sidebarW();
        Chrome.mascot(g, x + 11, y + 13);
        Draw.textBold(g, font, Draw.fitBold(font, brand, w - 48), x + 41, y + 12, Theme.text());
        Draw.text(g, font, Draw.fit(font, version(), w - 48), x + 41, y + 23, Theme.dim());
        Draw.gradient(g, x + 10, y + BRAND_H - 6, w - 20, 1, 0, Draw.alpha(Theme.line(), 0f), Theme.line(), false);

        g.enableScissor(x + 1, navTop(), x + w - 1, navBottom());
        try {
            Nav current = null;
            if (query.isBlank() && !APPEARANCE.equals(category) && !KEYBINDS.equals(category))
                for (Nav item : nav) if (!item.label() && java.util.Objects.equals(category, item.category())) current = item;
            if (current != null) {
                // One bead that travels to the new place, so a click shows where you went from.
                int listY = current.y() + navScroll;
                if (!navBarShown) navBar.set(listY);
                int by = Math.round(navBar.glide(listY, 200)) - navScroll;
                Draw.roundedRect(g, x + 6, by, w - 12, NAV_ROW, Theme.RADIUS_SM, Theme.accentSoft());
                Draw.gradient(g, x + 6, by + 4, 2, NAV_ROW - 8, 1, Theme.accent(), Theme.accent2(), true);
            }
            navBarShown = current != null;
            for (Nav item : nav) {
                if (item.y() + NAV_PITCH <= navTop() || item.y() >= navBottom()) continue;
                if (item.label()) {
                    Chrome.sectionLabel(g, font, item.title(), x + 12, item.y() + 4);
                    continue;
                }
                boolean selected = item == current;
                boolean hot = Chrome.contains(x + 6, item.y(), w - 12, NAV_ROW, mx, my) && my >= navTop() && my < navBottom();
                navItem(g, item.title(), item.category() == null ? "" : item.category(), item.y(), selected, hot);
            }
        } finally { g.disableScissor(); }
        if (maxNavScroll() > 0) {
            if (navScroll > 0) Draw.fadeDown(g, x + 1, navTop(), w - 2, 6, Theme.shadow());
            if (navScroll < maxNavScroll()) MenuIcons.arrow(g, x + w - 18, navBottom() - 12, MenuIcons.Arrow.DOWN, Theme.dim());
        }

        int ft = footerTop();
        Draw.gradient(g, x + 10, ft - 3, w - 20, 1, 0, Draw.alpha(Theme.line(), 0f), Theme.line(), false);
        Chrome.sectionLabel(g, font, "TOOLS", x + 12, ft + 4);
        navItem(g, "Keybinds", "Keybinds", toolY(0), KEYBINDS.equals(category),
                Chrome.contains(x + 6, toolY(0), w - 12, NAV_ROW, mx, my));
        navItem(g, "Edit HUD", "Edit HUD", toolY(1), false,
                Chrome.contains(x + 6, toolY(1), w - 32, NAV_ROW, mx, my));
        navItem(g, "Appearance", "Appearance", toolY(2), APPEARANCE.equals(category),
                Chrome.contains(x + 6, toolY(2), w - 12, NAV_ROW, mx, my));
        drawChatDragSwitch(g, mx, my);
    }

    /** One sidebar row: a hover wash, the icon and the name. The selected row's wash is the travelling bead. */
    private void navItem(GuiGraphicsExtractor g, String title, String icon, int y, boolean selected, boolean hot) {
        int x = panelX(), w = sidebarW();
        float a = anim(title).to(hot && !selected ? 1 : 0, Theme.EASE_FAST);
        float s = anim("sel:" + title).to(selected ? 1 : 0, Theme.EASE_FAST);
        float held = hot ? Btn.held() : 0f;
        if (a > .01f || held > .01f)
            Draw.roundedRect(g, x + 6, y, w - 12, NAV_ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .55f * a + .2f * held));
        // A selected tool (Keybinds, Appearance) has no travelling bead, so it wears its own.
        if (selected && (KEYBINDS.equals(category) || APPEARANCE.equals(category)) && (title.equals("Keybinds") || title.equals("Appearance"))) {
            Draw.roundedRect(g, x + 6, y, w - 12, NAV_ROW, Theme.RADIUS_SM, Theme.accentSoft());
            Draw.gradient(g, x + 6, y + 4, 2, NAV_ROW - 8, 1, Theme.accent(), Theme.accent2(), true);
        }
        int color = Draw.lerp(Draw.lerp(Theme.muted(), Theme.text(), a), Theme.text(), s);
        int nudge = Math.round(2f * a);
        MenuIcons.draw(g, icon, x + 14 + nudge, y + 4, Draw.lerp(color, Theme.accent(), s));
        Draw.text(g, font, Draw.fit(font, title, w - 48), x + 32 + nudge, y + 6, color);
    }

    private int chatDragX() { return panelX() + sidebarW() - 32; }

    private boolean overChatDrag(int mx, int my) {
        return Chrome.contains(chatDragX() - 4, toolY(1), 30, NAV_ROW, mx, my);
    }

    /** Whether chat is a second way to move the HUD: small, on the Edit HUD row, because it is the same job. */
    private void drawChatDragSwitch(GuiGraphicsExtractor g, int mx, int my) {
        boolean on = com.clover.hud.ChatHudDrag.enabled();
        boolean hot = overChatDrag(mx, my);
        float t = anim("chatdrag").to(on ? 1 : 0, Theme.EASE_FAST);
        float h = anim("chatdrag:hot").to(hot ? 1 : 0, Theme.EASE_FAST);
        Draw.toggle(g, chatDragX(), toolY(1) + 4, t, h);
        if (hot) tip.offer("chatdrag", "Drag HUD readouts from chat: " + (on ? "on" : "off"));
    }

    private static String version;

    private static String version() {
        if (version == null) {
            version = net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("clover")
                    .map(c -> "v" + c.getMetadata().getVersion().getFriendlyString()).orElse("client");
        }
        return version;
    }

    private String pageTitle() {
        return KEYBINDS.equals(category) ? "Keybinds" : !query.isBlank() ? "Search" : ModuleRegistry.FAVORITES.equals(category) ? "Favorites"
                : APPEARANCE.equals(category) ? "Appearance" : category == null ? "All features" : category;
    }

    private String pageSubtitle() {
        if (KEYBINDS.equals(category)) return KeybindsView.boundCount(binds()) + " bound";
        if (APPEARANCE.equals(category) && query.isBlank()) return "Theme and motion";
        if (!query.isBlank()) return resultCount + (resultCount == 1 ? " result" : " results");
        return resultCount + (resultCount == 1 ? " feature" : " features");
    }

    private void drawHeader(GuiGraphicsExtractor g, int mx, int my) {
        int x = contentX() + 12, py = panelY();
        int room = searchX() - x - 10;
        String title = pageTitle();
        int ty = py + (HEADER - Draw.titleHeight()) / 2 + 1;
        int tw = Draw.title(g, font, Draw.fitBold(font, title, Math.max(20, Math.round(room / Draw.displayScale()))), x, ty, Theme.text());
        String sub = pageSubtitle();
        int sx = x + tw + 8;
        if (sx + font.width(sub) + 6 < searchX() - 6) {
            Draw.rect(g, sx - 1, ty + 2, 1, Draw.titleHeight() - 3, Theme.line());
            Draw.text(g, font, sub, sx + 6, ty + Draw.titleHeight() - 9, Theme.muted());
        }
        boolean hot = Chrome.contains(searchX(), searchY(), searchW(), SEARCH_H, mx, my);
        float focus = anim("search:focus").to(searchFocused ? 1 : 0, Theme.EASE_FAST);
        float h = anim("search:hot").to(hot ? 1 : 0, Theme.EASE_FAST);
        Chrome.search(g, font, searchX(), searchY(), searchW(), SEARCH_H, query,
                KEYBINDS.equals(category) ? "Search keys..." : "Search features...", focus, h, caret, searchFocused && binding == null);
        Draw.rect(g, contentX() + 1, contentTop() - 1, contentW() - 2, 1, Theme.hair());
    }

    private void drawContent(GuiGraphicsExtractor g, int mx, int my) {
        int top = contentTop(), bottom = contentBottom();
        float page = Anim.outQuint(Anim.since(pageAt, 260));
        g.enableScissor(contentX() + 1, top, contentX() + contentW() - 1, bottom);
        float old = Draw.opacity(Draw.opacity() * (.25f + .75f * page));
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, (1f - page) * 8f);
        try {
            if (APPEARANCE.equals(category) && query.isBlank()) drawGallery(g, mx, my);
            for (Heading heading : headings) {
                if (heading.y() + HEADING_H <= top || heading.y() >= bottom) continue;
                Chrome.heading(g, font, heading.title(), heading.count(), innerX() + 1, heading.y() + 6, innerW() - 1);
            }
            for (Placed placed : cards) {
                SettingsScreen body = placed.body();
                if (placed.geometry() == null) {
                    if (body != null) {
                        if (g != null) g.nextStratum();
                        body.renderEmbedded(g, mx, my);
                    }
                    continue;
                }
                ModuleCardLayout.Rect card = placed.geometry().card();
                int extent = body != null ? placed.bodyY() + placed.bodyH() : card.y() + card.h();
                if (extent <= top || card.y() >= bottom) continue;
                // One stratum per card: cards never overlap, and the GUI checks each element
                // against everything in its stratum, so one shared stratum costs the square.
                if (g != null) g.nextStratum();
                drawCard(g, placed, mx, my);
                if (body != null) drawDrawer(g, placed, body, mx, my);
            }
            if (resultCount == 0) drawEmpty(g);
        } finally {
            pose.popMatrix();
            Draw.opacity(old);
            g.disableScissor();
        }
        drawScrollbar(g);
    }

    private void drawEmpty(GuiGraphicsExtractor g) {
        boolean favorites = query.isBlank() && ModuleRegistry.FAVORITES.equals(category);
        int cx = contentX() + contentW() / 2, y = contentTop() + 46;
        Chrome.iconTile(g, favorites ? MenuIcons.STAR : MenuIcons.SEARCH, cx - 11, y, 22, 0f, 0f);
        Draw.textCentered(g, font, favorites ? "No favorites yet" : "Nothing matches \"" + Draw.fit(font, query, 120) + "\"", cx, y + 32, Theme.text());
        Draw.textCentered(g, font, favorites ? "Star a feature to pin it here" : "Try a shorter or different word", cx, y + 45, Theme.dim());
    }

    private void drawCard(GuiGraphicsExtractor g, Placed placed, int mx, int my) {
        Module module = placed.module();
        ModuleCardLayout L = placed.geometry();
        ModuleCardLayout.Rect c = L.card();
        boolean live = my >= contentTop() && my < contentBottom() && binding == null;
        boolean hot = live && c.contains(mx, my);
        Motion m = motion(module);
        float h = m.row.to(hot ? 1 : 0, Theme.EASE_FAST);
        float on = m.toggle.to(module.togglable() && module.isEnabled() ? 1 : 0, Theme.EASE_FAST);
        boolean expanded = module == editingModule && editor != null;
        float open = m.open.to(expanded ? 1 : 0, Theme.EASE_FAST);
        boolean real = module.implemented();

        if (h > .02f) Draw.shadow(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS, .55f * h);
        Draw.roundedRect(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS, Draw.lerp(Theme.card(), Theme.cardHot(), h));
        if (on > .01f) Draw.gradient(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS,
                Draw.alpha(Theme.accent(), .12f * on), Draw.alpha(Theme.accent2(), .03f * on), true);
        int rim = Draw.lerp(Draw.lerp(Theme.border(), Theme.borderHot(), h), Draw.alpha(Theme.accent(), .6f), Math.max(on * .55f, open));
        Draw.roundedRing(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS, rim);
        // The line along the top fills with the module's state: switching it on sweeps the
        // accent across the card from the left, switching off draws it back.
        int run = c.w() - Theme.RADIUS * 2;
        int lit = Math.round(run * on);
        if (lit > 0) Draw.gradient(g, c.x() + Theme.RADIUS, c.y(), lit, 1, 0, Theme.accent(), Draw.alpha(Theme.accent2(), .2f), false);
        float sweep = Anim.since(m.switchedAt, 520);
        if (sweep < 1f && Theme.decorative()) {
            int bx = c.x() + Math.round((c.w() - 30) * Anim.outCubic(sweep));
            Draw.gradient(g, bx, c.y() + 1, 30, c.h() - 2, 0, Draw.alpha(Theme.text(), 0f), Draw.alpha(Theme.text(), .07f * (1f - sweep)), false);
        }

        int iconIndex = MenuIcons.index(module.category());
        Chrome.iconTile(g, iconIndex, L.icon().x(), L.icon().y(), L.icon().w(), on, h);

        ModuleCardLayout.Rect title = L.title();
        Draw.textBold(g, font, Draw.fitBold(font, module.title(), title.w()), title.x(), title.y(),
                real ? Theme.text() : Theme.dim());

        if (L.key().w() > 0) {
            String id = Keybinds.moduleId(module);
            boolean listening = id.equals(binding);
            boolean keyHot = live && L.key().contains(mx, my);
            float kh = m.key.to(keyHot || listening ? 1 : 0, Theme.EASE_FAST);
            ModuleCardLayout.Rect k = L.key();
            float breath = listening ? .5f + .5f * (float) Math.sin(System.currentTimeMillis() / 260.0) : 0f;
            Draw.roundedRect(g, k.x(), k.y(), k.w(), k.h(), 3, Draw.alpha(Theme.accent(), .14f + .14f * kh + .15f * breath));
            if (listening) Draw.roundedRing(g, k.x(), k.y(), k.w(), k.h(), 3, Theme.accent());
            Draw.text(g, font, listening ? "..." : Keybinds.label(Keybinds.get(id)), k.x() + 4, k.y() + 2,
                    Draw.lerp(Theme.accent(), Theme.text(), kh));
            if (keyHot) tip.offer(k, "Click to rebind, right-click to clear");
        }

        if (module.togglable()) {
            ModuleCardLayout.Rect t = L.toggle();
            float th = m.toggleHot.to(live && t.contains(mx, my) ? 1 : 0, Theme.EASE_FAST);
            int sx = t.x() + 4, sy = t.y() + 3;
            Draw.toggle(g, sx, sy, on, th);
            float ring = Anim.since(m.switchedAt, 420);
            if (ring < 1f) {
                int grow = Math.round(5f * Anim.outCubic(ring));
                Draw.roundedRing(g, sx - grow, sy - grow, Draw.TOGGLE_W + grow * 2, Draw.TOGGLE_H + grow * 2, 5 + grow,
                        Draw.alpha(Theme.accent(), .55f * (1f - ring)));
            }
        } else if (!real) {
            int pw = Chrome.pillWidth(font, "Soon");
            Chrome.pill(g, font, "Soon", c.x() + c.w() - 8 - pw, c.y() + 11, Theme.dim(), Draw.alpha(Theme.hover(), .7f));
        }

        // Two lines of description, or the settings a search matched, in the accent.
        String match = matchSummaries.get(module.id());
        if (match != null) {
            Draw.text(g, font, Draw.fit(font, match, L.descW()), L.descX(), L.descY(), Theme.accent());
        } else {
            List<String> lines = descLines(m, module.description(), L.descW());
            for (int i = 0; i < lines.size(); i++)
                Draw.text(g, font, lines.get(i), L.descX(), L.descY() + i * 10, real ? Theme.muted() : Theme.dim());
            if (hot && lines.size() >= 2 && lines.get(1).endsWith("...")) tip.offer(module, module.description());
        }

        ModuleCardLayout.Rect pin = L.pin();
        boolean pinHot = live && pin.contains(mx, my);
        float star = m.star.to(registry.favorite(module.id()) ? 1 : 0, Theme.EASE_FAST);
        float starHot = m.starHot.to(pinHot ? 1 : 0, Theme.EASE_FAST);
        // Pinning pops it past full size and settles; hover lifts it. A star that is not
        // pinned only shows while the card is pointed at, so a grid of cards is not a grid of stars.
        float pop = (m.star.rising() ? .5f * 4f * star * (1f - star) : 0f) + .15f * starHot - .1f * Btn.press(starHot);
        float starShow = Math.max(star, Math.max(h * .8f, starHot));
        if (starShow > .02f) {
            int sc = Draw.lerp(Draw.lerp(Theme.dim(), Theme.text(), starHot), Theme.accent(), star);
            MenuIcons.star(g, pin.x() + 1, pin.y() + 1, Draw.alpha(sc, ((sc >>> 24) / 255f) * starShow), 1f + pop);
        }
        if (pinHot) tip.offer(pin, star > .5f ? "Unpin from Favorites" : "Pin to Favorites");
        if (module.hasSettings()) {
            ModuleCardLayout.Rect gear = L.gear();
            boolean gearHot = live && gear.contains(mx, my);
            float gh = m.gearHot.to(gearHot ? 1 : 0, Theme.EASE_FAST);
            if (gh > .01f) Draw.roundedRect(g, gear.x() - 1, gear.y() - 1, gear.w() + 2, gear.h() + 2, 3, Draw.alpha(Theme.hover(), gh));
            Draw.gearSmall(g, gear.x() + 1, gear.y() + 1,
                    Draw.lerp(Draw.lerp(Draw.lerp(Theme.dim(), Theme.muted(), h), Theme.text(), gh), Theme.accent(), open));
        }
    }

    private List<String> descLines(Motion m, String text, int width) {
        if (m.linesWidth != width || !text.equals(m.linesText)) {
            m.lines = text.isBlank() ? List.of() : Draw.wrap(font, text, width, 2);
            m.linesText = text;
            m.linesWidth = width;
        }
        return m.lines;
    }

    /** The settings drawer under a row of cards, with a notch pointing up at the card it belongs to. */
    private void drawDrawer(GuiGraphicsExtractor g, Placed placed, SettingsScreen body, int mx, int my) {
        int x = innerX(), w = innerW(), y = placed.bodyY(), h = placed.bodyH();
        Module module = placed.module();
        boolean live = body == editor;
        int fill = Draw.lerp(Theme.surface(), Theme.bg(), .25f);
        Draw.roundedRect(g, x, y, w, h, Theme.RADIUS, fill);
        Draw.roundedRing(g, x, y, w, h, Theme.RADIUS, Draw.alpha(Theme.accent(), .32f));
        Draw.gradient(g, x + 1, y + 1, w - 2, Math.min(h - 2, 20), Theme.RADIUS, Draw.alpha(Theme.accent(), .06f), Draw.alpha(Theme.accent(), 0f), true);
        int nx = placed.geometry().card().cx();
        for (int i = 0; i < 4; i++) {
            Draw.rect(g, nx - i, y - 4 + i, i * 2 + 1, 1, Draw.alpha(Theme.accent(), .32f));
            if (i > 0) Draw.rect(g, nx - i + 1, y - 4 + i, i * 2 - 1, 1, fill);
        }
        if (module.togglable() && h > 14) {
            // The module's own key, which the card only shows once one is set.
            g.enableScissor(x, Math.max(contentTop(), y), x + w, Math.min(contentBottom(), y + h));
            try {
                int hy = y + 6;
                Draw.text(g, font, "Keybind", x + 12, hy + 4, Theme.muted());
                String id = Keybinds.moduleId(module);
                int chipX = x + 12 + font.width("Keybind") + 8;
                boolean hot = live && Chrome.contains(chipX, hy, Keybinds.CHIP_W, Keybinds.CHIP_H, mx, my);
                Anim an = anim("drawerkey");
                float a = an.to(hot || id.equals(binding) ? 1 : 0, Theme.EASE_FAST);
                Keybinds.chip(g, font, id, chipX, hy, a, an.rising(), id.equals(binding), false);
                String state = module.isEnabled() ? "Enabled" : "Disabled";
                int sw = font.width(state);
                Draw.text(g, font, state, x + w - 12 - sw, hy + 4, module.isEnabled() ? Theme.accent() : Theme.dim());
                Draw.rect(g, x + 8, y + 24, w - 16, 1, Theme.hair());
            } finally { g.disableScissor(); }
        }
        // A folding drawer takes no hover: it is leaving.
        body.renderEmbedded(g, live ? mx : -10_000, live ? my : -10_000);
    }

    private int drawerKeyX() { return innerX() + 12 + font.width("Keybind") + 8; }

    // ── the theme gallery on the Appearance page ──────────────────────────────

    private final Map<Palette, int[]> previews = new IdentityHashMap<>();

    private int[] preview(Palette p) {
        // Each surface is a contrast search, so a palette's preview colours are solved once.
        return previews.computeIfAbsent(p, q -> new int[]{q.ground(), q.surface(), q.raised(), q.line()});
    }

    /**
     * The gallery is a grid of four tiles to a row, each row filling the page's width so the
     * columns line up: twelve themes make three even rows of four. Only on a menu too narrow
     * for four readable tiles ({@link #TILE_MIN}) does it drop to two a row.
     */
    private static final int GALLERY_COLS = 4, TILE_MIN = 104;

    private int galleryCols() {
        int four = (innerW() - Theme.GAP * (GALLERY_COLS - 1)) / GALLERY_COLS;
        return four >= TILE_MIN ? GALLERY_COLS : 2;
    }

    private int galleryTileW() {
        int cols = galleryCols();
        return (innerW() - Theme.GAP * (cols - 1)) / cols;
    }

    /** The widest theme name in bold, so a narrow tile can shrink its preview to keep names whole. */
    private int widestName = -1;
    private Font widestFont;

    private int widestName() {
        if (widestFont != font) {
            widestFont = font;
            widestName = 0;
            for (Palette p : Theme.palettes()) widestName = Math.max(widestName, Draw.boldWidth(font, p.name()));
        }
        return widestName;
    }

    /** The whole grid's height, so the settings below it start under the last row. */
    private int galleryH() {
        int rows = (Theme.palettes().size() + galleryCols() - 1) / galleryCols();
        return rows * GALLERY_H + Math.max(0, rows - 1) * Theme.GAP;
    }

    private int tileX(int i) { return innerX() + (i % galleryCols()) * (galleryTileW() + Theme.GAP); }
    private int tileY(int i) { return galleryY + (i / galleryCols()) * (GALLERY_H + Theme.GAP); }

    private void drawGallery(GuiGraphicsExtractor g, int mx, int my) {
        int tw = galleryTileW();
        if (galleryY + galleryH() <= contentTop() || galleryY >= contentBottom()) return;
        g.nextStratum();
        List<Palette> all = Theme.palettes();
        for (int i = 0; i < all.size(); i++) {
            Palette p = all.get(i);
            int tx = tileX(i), y = tileY(i);
            if (y + GALLERY_H <= contentTop() || y >= contentBottom()) continue;
            boolean selected = p == Theme.palette();
            boolean hot = Chrome.contains(tx, y, tw, GALLERY_H, mx, my) && my >= contentTop() && my < contentBottom();
            float h = anim("pal:" + p.name()).to(hot ? 1 : 0, Theme.EASE_FAST);
            float s = anim("palsel:" + p.name()).to(selected ? 1 : 0, Theme.EASE_FAST);
            int[] c = preview(p);
            if (h > .02f) Draw.shadow(g, tx, y, tw, GALLERY_H, Theme.RADIUS, .5f * h);
            Draw.roundedRect(g, tx, y, tw, GALLERY_H, Theme.RADIUS, Draw.lerp(Theme.card(), Theme.cardHot(), h));
            Draw.roundedRing(g, tx, y, tw, GALLERY_H, Theme.RADIUS,
                    Draw.lerp(Draw.lerp(Theme.border(), Theme.borderHot(), h), Theme.accent(), s));
            // A miniature of the palette's own menu: its ground, a sidebar, a lit card.
            // The preview gives up width first, so the name beside it stays whole.
            int mw = Math.max(34, Math.min(52, tw - 21 - widestName()));
            int mx0 = tx + 7, my0 = y + 7, mh = GALLERY_H - 14;
            Draw.roundedRect(g, mx0, my0, mw, mh, 4, c[0]);
            Draw.roundedRect(g, mx0 + 3, my0 + 3, 12, mh - 6, 2, c[1]);
            Draw.roundedRect(g, mx0 + 4, my0 + 6, 10, 3, 1, p.accentColor());
            Draw.rect(g, mx0 + 5, my0 + 12, 8, 2, p.dimColor());
            Draw.rect(g, mx0 + 5, my0 + 17, 7, 2, p.dimColor());
            Draw.roundedRect(g, mx0 + 18, my0 + 3, mw - 21, 14, 2, c[2]);
            Draw.gradient(g, mx0 + 18, my0 + 3, mw - 21, 1, 0, p.accentColor(), p.accent2Color(), false);
            Draw.rect(g, mx0 + 21, my0 + 8, Math.max(2, Math.min(16, mw - 37)), 2, p.textColor());
            Draw.roundedRect(g, mx0 + mw - 14, my0 + 7, 9, 5, 2, p.accentColor());
            Draw.roundedRect(g, mx0 + 18, my0 + 20, mw - 21, mh - 23, 2, c[2]);
            Draw.rect(g, mx0 + 21, my0 + 24, Math.max(2, Math.min(20, mw - 27)), 2, p.mutedColor());
            Draw.roundedRing(g, mx0, my0, mw, mh, 4, c[3]);
            int textX = mx0 + mw + 8, room = tx + tw - textX - 6;
            Draw.textBold(g, font, Draw.fitBold(font, p.name(), room), textX, y + 10, Theme.text());
            Draw.text(g, font, Draw.fit(font, p.tagline(), room), textX, y + 22, Theme.muted());
            // The palette's three meaning colours, as dots.
            int dx = textX;
            for (int col : new int[]{p.accentColor(), p.accent2Color(), p.posColor(), p.negColor()}) {
                Draw.roundedRect(g, dx, y + 36, 7, 7, 3, col);
                dx += 10;
            }
            if (s > .02f) {
                int pw = Chrome.pillWidth(font, "Active");
                Chrome.pill(g, font, "Active", tx + tw - 7 - pw, y + GALLERY_H - 18,
                        Draw.alpha(Theme.onAccent(), s), Draw.alpha(Theme.accent(), s));
            }
        }
    }

    private boolean clickGallery(int mx, int my) {
        if (!(APPEARANCE.equals(category) && query.isBlank())) return false;
        int tw = galleryTileW();
        List<Palette> all = Theme.palettes();
        for (int i = 0; i < all.size(); i++) {
            if (Chrome.contains(tileX(i), tileY(i), tw, GALLERY_H, mx, my) && my >= contentTop() && my < contentBottom()) {
                Theme.set(all.get(i));
                UiSounds.selected(all.get(i));
                return true;
            }
        }
        return false;
    }

    // ── scrollbar ─────────────────────────────────────────────────────────────

    private int barX() { return contentX() + contentW() - 6; }
    private int barTrack() { return Math.max(1, contentBottom() - contentTop() - 8); }
    /** The grab zone is wider than the 3-unit bar: aiming at three units is a chore. */
    private boolean overBar(double mx, double my) {
        return maxScroll() > 0 && mx >= barX() - 4 && mx < barX() + 5 && my >= contentTop() && my < contentBottom();
    }
    /** Units below the thumb's top where the drag took hold, or -1 while not dragging. */
    private int barGrab = -1;
    private final Anim barHot = new Anim();

    private void drawScrollbar(GuiGraphicsExtractor g) {
        int max = maxScroll();
        if (max <= 0) return;
        float hot = barHot.to(barGrab >= 0 || overBar(lastMouseX, lastMouseY) ? 1 : 0, Theme.EASE_FAST);
        Draw.scrollbar(g, barX(), contentTop() + 4, barTrack(), max, shownScroll, hot);
        if (shownScroll > 1) Draw.fadeDown(g, contentX() + 1, contentTop(), contentW() - 8, 6, Theme.shadow());
    }

    private int lastMouseX, lastMouseY;

    // ── behaviour ─────────────────────────────────────────────────────────────

    /**
     * Every measurement here is in the resting layout ({@code placeCards(false)}): the
     * anchor and the room-to-show check are about where things end up. The drawn list
     * then gets there by animating, and because the scroll and the drawers glide on one
     * curve from the same moment, the clicked card holds still while a drawer above it folds.
     */
    private void expand(Module module) {
        placeCards(false);
        int anchor = contentTop() + 8;
        for (Placed placed : cards) if (placed.module() == module && placed.geometry() != null) anchor = placed.geometry().card().y();
        binding = null;
        expandedId = module.id().equals(expandedId) ? null : module.id();
        if (expandedId != null && motion(module).body == null) motion(module).body = new Anim(0);
        ensureEditor(visibleModule(expandedId));
        layout();
        placeCards(false);
        for (Placed placed : cards) if (placed.module() == module && placed.geometry() != null) {
            scroll += placed.geometry().card().y() - anchor;
            break;
        }
        layout();
        placeCards(false);
        if (editor != null) for (Placed placed : cards) if (placed.module() == editingModule && placed.body() != null) {
            int need = placed.bodyY() + Math.min(110, placed.bodyH()) - contentBottom();
            if (need > 0) scroll += need;
            break;
        }
        layout();
    }

    private void search(String value) {
        if (query.isBlank() && !value.isBlank()) { beforeSearchScroll = scroll; beforeSearchExpanded = expandedId; }
        boolean restoring = !query.isBlank() && value.isBlank();
        boolean entering = query.isBlank() != value.isBlank();
        query = value; jumpTo(0); searchFocused = true;
        if (entering) pageAt = System.nanoTime();
        if (restoring) { jumpTo(beforeSearchScroll); expandedId = beforeSearchExpanded; }
        if (editor != null) editor.cancelInteractions();
        results();
        if (resultCount == 1) {
            Module only = groups.values().iterator().next().getFirst();
            if (only.hasSettings() && !SettingsSearch.matchingLabels(only, query).isEmpty()) expandedId = only.id();
        }
        layout();
    }

    private void go(String next, String expand) {
        boolean changed = !java.util.Objects.equals(category, next) || !query.isEmpty();
        category = next; query = ""; binding = null;
        if (expand != null) expandedId = expand;
        if (editor != null) editor.cancelInteractions();
        if (changed) newPage(); else jumpTo(0);
        results();
        layout();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (transition.closing()) return true;
        if (binding != null && event.button() >= 2) {
            Keybinds.set(binding, Keybinds.mouse(event.button())); binding = null; return true;
        }
        layout();
        int mx = (int) event.x(), my = (int) event.y();
        boolean overSearch = Chrome.contains(searchX(), searchY(), searchW(), SEARCH_H, mx, my);
        if (event.button() == 0 && !overSearch) {
            // The top strip of either card moves the panel; the search box is a control.
            if (frame.press(mx, my, doubleClick, width, height, Math.min(MenuFrame.HEADER_GRAB, BRAND_H - 8))) {
                if (editor != null) editor.cancelInteractions();
                binding = null;
                return true;
            }
        }
        int previousSettings = editingModule == null || editingModule.settings() == null ? 0 : editingModule.settings().size();
        if (editor != null && editor.mouseClicked(event, doubleClick)) {
            binding = null;
            registry.invalidateSearch();
            if (editingModule.settings().size() > previousSettings) {
                layout();
                int bottom = editor.focusedCommandBottom();
                if (bottom > contentBottom()) { scroll += bottom - contentBottom(); layout(); }
            }
            return true;
        }
        if (event.button() == 0 && overBar(mx, my)) {
            // Dragging is direct, so it snaps: a thumb that lags the hand reads as broken.
            int top = contentTop() + 4, thumbY = Draw.scrollbar(null, barX(), top, barTrack(), maxScroll(), scroll, 0);
            int thumb = Draw.scrollThumb(barTrack(), maxScroll());
            barGrab = my >= thumbY && my < thumbY + thumb ? my - thumbY : thumb / 2;
            jumpTo(Draw.scrollFromThumb(top, barTrack(), maxScroll(), my, barGrab));
            return true;
        }
        if (overSearch) {
            binding = null; searchFocused = true;
            if (!query.isEmpty() && mx >= searchX() + searchW() - 16) search("");
            return true;
        }
        searchFocused = false;
        int sx = panelX() + 6, sw = sidebarW() - 12;
        if (Chrome.contains(sx, toolY(2), sw, NAV_ROW, mx, my)) {
            go(APPEARANCE, appearance.id());
            return true;
        }
        if (overChatDrag(mx, my)) {
            com.clover.hud.ChatHudDrag.enabled(!com.clover.hud.ChatHudDrag.enabled());
            UiSounds.toggled(com.clover.hud.ChatHudDrag.enabled());
            com.clover.Config.save(registry);
            return true;
        }
        if (Chrome.contains(sx, toolY(1), sw, NAV_ROW, mx, my)) {
            com.clover.hud.HudPlacementScreen.open(); return true;
        }
        if (Chrome.contains(sx, toolY(0), sw, NAV_ROW, mx, my)) {
            bindList = null;
            go(KEYBINDS, keybinds.id());
            return true;
        }
        if (Chrome.contains(panelX(), navTop(), sidebarW(), navBottom() - navTop(), mx, my)) for (Nav item : nav) {
            if (item.label() || !Chrome.contains(sx, item.y(), sw, NAV_ROW, mx, my)) continue;
            go(item.category(), null);
            return true;
        }
        if (!Chrome.contains(contentX(), contentTop(), contentW(), contentBottom() - contentTop(), mx, my))
            return super.mouseClicked(event, doubleClick);
        if (event.button() == 0 && clickGallery(mx, my)) return true;
        for (Placed placed : cards) {
            if (placed.body() != null && placed.geometry() != null && placed.module().togglable()) {
                int hy = placed.bodyY() + 6;
                if (Chrome.contains(drawerKeyX(), hy, Keybinds.CHIP_W, Keybinds.CHIP_H, mx, my)) {
                    String id = Keybinds.moduleId(placed.module());
                    if (event.button() == 1) { Keybinds.clear(id); binding = null; }
                    else binding = id.equals(binding) ? null : id;
                    return true;
                }
            }
            if (placed.geometry() == null) continue;
            ModuleCardLayout.Target target = placed.geometry().target(mx, my);
            if (target == ModuleCardLayout.Target.NONE) continue;
            Module module = placed.module();
            if (editor != null) editor.cancelInteractions();
            switch (target) {
                case KEY -> {
                    String id = Keybinds.moduleId(module);
                    if (event.button() == 1) { Keybinds.clear(id); binding = null; }
                    else binding = id.equals(binding) ? null : id;
                }
                case TOGGLE -> { binding = null; switchModule(module); }
                case PIN -> { binding = null; registry.toggleFavorite(module.id()); layout(); }
                case GEAR -> { if (module.hasSettings()) expand(module); }
                case CARD -> {
                    binding = null;
                    // Right-click switches from anywhere on the card; a left click opens the
                    // settings, or switches a module that has nothing to configure.
                    if (event.button() == 1 && module.togglable()) switchModule(module);
                    else if (module.hasSettings()) expand(module);
                    else if (module.togglable()) switchModule(module);
                }
                default -> { }
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    private void switchModule(Module module) {
        module.toggle();
        UiSounds.toggled(module.isEnabled());
        motion(module).switchedAt = System.nanoTime();
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        if (transition.closing()) return true;
        if (suppressCharacter) { suppressCharacter = false; return true; }
        if (binding != null) return true;
        if (editor != null && editor.capturesKeyboard() && editor.charTyped(event)) return true;
        if (event.isAllowedChatCharacter() && query.length() < 120) { search(query + event.codepointAsString()); return true; }
        return super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (transition.closing()) return true;
        if (binding != null) {
            if (event.key() == 256) Keybinds.clear(binding); else Keybinds.set(binding, event.key());
            binding = null; suppressCharacter = true; return true;
        }
        if (event.key() == 70 && (event.modifiers() & 2) != 0) {
            searchFocused = true;
            if (editor != null) editor.cancelInteractions();
            return true;
        }
        if (editor != null && editor.keyPressed(event)) {
            if (!editor.capturesKeyboard()) registry.invalidateSearch();
            return true;
        }
        if (event.key() == 259 && !query.isEmpty()) {
            search(query.substring(0, query.offsetByCodePoints(query.length(), -1))); return true;
        }
        if (event.key() == 256) {
            if (!query.isEmpty()) { search(""); return true; }
            // A key, so no fold: keyboard actions answer at once. A full page has no card
            // to fold back into, so Escape there closes the menu instead.
            if (editor != null && !pageMode()) { expandedId = null; ensureEditor(null); dropClosing(); layout(); return true; }
        }
        if (event.key() == 258) { searchFocused = true; return true; }
        if ((event.key() == 257 || event.key() == 335) && resultCount > 0 && !query.isEmpty()) {
            Module first = groups.values().iterator().next().getFirst();
            if (first.hasSettings() && !first.id().equals(expandedId)) expand(first);
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (frame.drag((int) event.x(), (int) event.y(), width, height)) return true;
        if (barGrab >= 0) {
            jumpTo(Draw.scrollFromThumb(contentTop() + 4, barTrack(), maxScroll(), (int) event.y(), barGrab));
            return true;
        }
        return editor != null && editor.mouseDragged(event, dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (frame.release()) return true;
        if (barGrab >= 0) { barGrab = -1; return true; }
        return editor != null && editor.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        layout();
        if (editor != null && editor.popupScrolled(mouseX, mouseY, scrollY)) return true;
        if (Chrome.contains(panelX(), navTop(), sidebarW(), navBottom() - navTop(), mouseX, mouseY)) {
            navScroll = Math.max(0, Math.min(navScroll + (int) (-scrollY * NAV_PITCH), maxNavScroll()));
        } else scrollBy((int) (-scrollY * 30));
        return true;
    }

    public void scrollBy(int amount) {
        scroll = Math.max(0, Math.min(scroll + amount, maxScroll()));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** A GIF dragged in from the computer goes on the screen. */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) { com.clover.hud.Gifs.add(files, null); }
}
