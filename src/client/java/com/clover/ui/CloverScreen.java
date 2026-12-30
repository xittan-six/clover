package com.clover.ui;

import com.clover.update.Updater;
import com.mojang.blaze3d.platform.InputConstants;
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
import java.util.Objects;

/**
 * The Clover menu: a sidebar of places, and the page you are on.
 *
 * <h2>Pages</h2>
 * It opens on your {@link ProfileView profile}. Favorites, All features and each category are
 * grids of boxes that say what each feature does; a box switches its feature in one click,
 * and opens a page with that feature's settings. Keybinds and Appearance are pages of their own. Every settings page is
 * the same {@link SettingsScreen} rows, embedded.
 *
 * <h2>Shape and motion</h2>
 * Two panes of glass: the sidebar, and the content under a header with the page's title and
 * search. A new page fades up, the sidebar's bead slides to where you went, and everything
 * goes through {@link Anim}, so the Animations setting slows, shortens or removes all of it.
 */
public class CloverScreen extends Screen {
    /** In place of the one every Screen is given. */
    private final Font font = CloverFont.get();
    private static final String PROFILE = "@profile", APPEARANCE = "@appearance", KEYBINDS = "@keybinds", RIFT = "Rift";

    /** Where you are: a list or a named page, and the feature whose settings are open over it, if any. */
    private static String category = PROFILE, openId;
    private static String query = "";
    private static int scroll;
    /** Where Back goes: the list's scroll, and the search it was opened from. */
    private static int listScroll;
    private static String listQuery = "";

    /** Make the next menu open on the profile. */
    public static void home() {
        category = PROFILE;
        openId = null;
        query = listQuery = "";
        scroll = listScroll = 0;
    }

    /** Open the menu on one of its categories. */
    public static void show(String name) {
        home();
        category = name;
        var mc = net.minecraft.client.Minecraft.getInstance();
        mc.gui.setScreen(new CloverScreen("Clover", com.clover.CloverClient.registry()));
    }

    private final ModuleRegistry registry;
    private final String brand;
    private String binding;
    private boolean suppressCharacter;
    private boolean searchFocused;
    private int contentHeight, navScroll, refreshTicks, bindTicks, resultCount;
    private SettingsScreen editor;
    private Module editingModule;
    private final ProfileView profile;
    private final com.clover.rift.RiftPage rift = new com.clover.rift.RiftPage();
    /** Where the page is drawn; chases the static {@link #scroll}, which is where it is going. */
    private float shownScroll;
    private final Anim scrollAnim = new Anim();
    /** The selected place's bead, which slides to the new item instead of reappearing there. */
    private final Anim navBar = new Anim();
    private boolean navBarShown;
    private Map<String, List<Module>> groups = Map.of();
    private final Map<String, String> matchSummaries = new HashMap<>();
    private final Map<String, Anim> anims = new HashMap<>();
    private Module appearance = appearance(true);
    private int themesAt = ThemeProfiles.version();
    private final Chrome.Transition transition = new Chrome.Transition();
    private final Chrome.Tip tip = new Chrome.Tip();
    private final Draw.Caret caret = new Draw.Caret();
    /** When the page last changed, for the content's fade-up. */
    private long pageAt = System.nanoTime() - 10_000_000_000L;
    private boolean closeScheduled;

    /** Shared with the dropdown menu, which opens this as its own page without the theme {@code gallery}. */
    public static Module appearance(boolean gallery) {
        List<Setting> settings = new ArrayList<>(ThemeProfiles.rows(gallery));
        settings.addAll(List.of(
                new Setting.Section("Look", "The menu, popups and your readouts."),
                new Setting.Choice("Theme", "The colors everything is drawn in.", Theme.palettes().stream().map(Palette::name).toList(),
                        () -> Theme.palette().name(), name -> Theme.palettes().stream().filter(p -> p.name().equals(name)).findFirst()
                                .ifPresent(ThemeProfiles::select)),
                new Setting.Choice("Menu style", "Pages opens on your profile. Dropdown shows every category as a column.",
                        Theme.MENU_STYLES, Theme::menuStyle, Theme::menuStyle),
                new Setting.Slider("Glass opacity", "Lower lets more of the game through.", Theme.MIN_OPACITY * 100, 100, 5,
                        () -> Math.round(Theme.panelOpacity() * 100), value -> Theme.panelOpacity((float) value / 100f), "%"),
                new Setting.Section("Motion and sound"),
                new Setting.Choice("Animations", "Smooth plays everything, Reduced is quicker, Off is instant.",
                        Theme.MOTION_STYLES, Theme::motion, Theme::motion),
                new Setting.Slider("Menu sounds", "How loud the menu's clicks are. 0 is silent.",
                        0, 100, 5, () -> UiSounds.volume(), value -> UiSounds.volume((int) Math.round(value)), "%"),
                Setting.Section.advanced("Fine-tune the glass and the window."),
                new Setting.Slider("Background dim", "How much the game darkens behind the menu.", 0, 100, 5,
                        () -> Math.round(Theme.backgroundDim() * 100), value -> Theme.backgroundDim((float) value / 100f), "%"),
                new Setting.Toggle("Cursor light", "A soft glow in the glass that follows your mouse.", Theme::cursorLight, Theme::cursorLight),
                new Setting.Action("Menu position and size", "Drag the top edge to move it and any side to resize it.", "Reset", MenuFrame::reset)));
        // Folded sections are remembered by place, and the player's own theme adds rows above them.
        return Module.group(ThemeProfiles.editing() ? "ui.appearance.own" : "ui.appearance." + settings.size(), "Appearance",
                "Theme, motion and interface preferences.", "Appearance", List.copyOf(settings));
    }
    private final Module keybinds = Module.group("ui.keybinds", "Keybinds", "Click a key to set it, right-click to clear it.", "Keybinds",
            List.of(new Setting.Binds("Keybinds", this::binds)));
    /** The list behind that page. Kept, and dropped every second, so a new command shows up without a walk per frame. */
    private List<Setting.Bind> bindList;
    private final List<Placed> cards = new ArrayList<>();
    private final List<Heading> headings = new ArrayList<>();
    private final List<Nav> nav = new ArrayList<>();
    private record Placed(Module module, ModuleCardLayout geometry) { }
    private record Heading(String title, int y) { }
    /** A sidebar row; {@code label} rows are the small group titles and take no clicks. */
    private record Nav(String title, String category, int count, int y, boolean label) { }

    private static final int HEADER = 40, BRAND_H = 42, NAV_ROW = 19, NAV_PITCH = 20, NAV_LABEL = 15,
            HEADING_H = 26, GALLERY_H = 64, SEARCH_H = 18, HERO_H = 54;

    public CloverScreen(String brand, ModuleRegistry registry) {
        super(Component.literal(brand));
        this.brand = brand;
        this.registry = registry;
        this.profile = new ProfileView(registry);
        shownScroll = scroll;
    }

    @Override
    protected void init() {
        if (editor != null) editor.init(width, height);
    }

    @Override
    public void tick() {
        super.tick();
        if (transition.done()) { finishClose(); return; }
        // Choosing Dropdown on the Appearance page swaps the menu straight away.
        // The Rift guide has no column of its own there, so it keeps its page.
        if (Theme.dropdown() && !onRift() && minecraft != null) {
            minecraft.gui.setScreen(new DropdownScreen(registry));
            return;
        }
        suppressCharacter = false;
        if (editor != null) editor.tick();
        // Most settings are immutable descriptors. Only live notes/command text need
        // a bounded refresh while searching; a frame must not refilter fifty modules.
        if (++refreshTicks >= 10) {
            refreshTicks = 0;
            if (!query.isBlank()) registry.invalidateSearch();
        }
        if (++bindTicks >= 20) {
            bindTicks = 0;
            bindList = null;
        }
    }

    /** Escape and the close key fade the menu out first; the real close follows when that ends. */
    @Override
    public void onClose() {
        if (!transition.closing()) UiSounds.close();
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
    private int sidebarW() { return Math.min(150, Math.max(118, Math.round(panelW() * .21f))); }
    private int contentX() { return panelX() + sidebarW() + Theme.SPLIT; }
    private int contentW() { return panelW() - sidebarW() - Theme.SPLIT; }
    private int contentTop() { return panelY() + HEADER + 1; }
    private int contentBottom() { return panelY() + panelH() - 3; }
    private int innerX() { return contentX() + 11; }
    private int innerW() { return Math.max(80, contentW() - 22); }
    private int navTop() { return panelY() + BRAND_H; }
    private int navBottom() { return Math.max(navTop() + 20, footerTop() - 1); }
    /** The top of the footer: Tools (Keybinds, Edit HUD, Appearance). */
    private int footerTop() { return panelY() + panelH() - 8 - NAV_LABEL - NAV_PITCH * 3; }
    private int toolY(int i) { return footerTop() + NAV_LABEL + i * NAV_PITCH; }
    private int searchW() { return Math.max(90, Math.min(190, Math.round(contentW() * .32f))); }
    private int searchX() { return contentX() + contentW() - 11 - searchW(); }
    private int searchY() { return panelY() + (HEADER - SEARCH_H) / 2 + 1; }
    private int maxScroll() { return Math.max(0, contentHeight - (contentBottom() - contentTop())); }
    private int navHeight() {
        int h = 0;
        for (Nav n : nav) h = Math.max(h, n.y() + navScroll - navTop() + (n.label() ? NAV_LABEL : NAV_PITCH));
        return h;
    }
    private int maxNavScroll() { return Math.max(0, navHeight() - (navBottom() - navTop())); }
    /** The page's first line, as it is scrolled this frame. */
    private int pageY() { return contentTop() + 9 - Math.round(shownScroll); }

    // ── which page ────────────────────────────────────────────────────────────

    private boolean onKeybinds() { return openId == null && KEYBINDS.equals(category); }
    private boolean onProfile() { return openId == null && query.isBlank() && PROFILE.equals(category); }
    private boolean onRift() { return openId == null && query.isBlank() && RIFT.equals(category); }
    private boolean onAppearance() { return openId == null && query.isBlank() && APPEARANCE.equals(category); }

    /** The feature whose page is open, or null on a list or a named page. */
    private Module opened() {
        if (openId == null) return null;
        for (List<Module> group : registry.grouped(null, "").values()) for (Module module : group)
            if (module.id().equals(openId)) return module;
        return null;
    }

    private Anim anim(String key) { return anims.computeIfAbsent(key, ignored -> new Anim()); }

    /** A card's animations, held per module object so a frame builds no keys. */
    private static final class Motion {
        final Anim row = new Anim(), toggle = new Anim(), star = new Anim(), toggleHot = new Anim(), starHot = new Anim(), key = new Anim();
        /** When the module was last switched, for the sweep across its card. */
        long switchedAt = Long.MIN_VALUE;
        private List<String> lines = List.of();
        private String linesText;
        private int linesW;

        /** The description on two lines, wrapped again only when it or the box changes. */
        List<String> lines(Font font, String text, int w) {
            if (w != linesW || !text.equals(linesText)) {
                lines = text.isBlank() ? List.of() : Draw.wrap(font, text, w, 2);
                linesText = text;
                linesW = w;
            }
            return lines;
        }
    }

    private final Map<Module, Motion> motion = new IdentityHashMap<>();

    private Motion motion(Module module) { return motion.computeIfAbsent(module, ignored -> new Motion()); }

    /** Moves the page without animating: scrolling a different page into place reads as the old one sliding away. */
    private void jumpTo(int value) {
        scroll = value;
        shownScroll = value;
        scrollAnim.set(value);
    }

    /** A new page: it starts at {@code at} and fades up. */
    private void turnTo(int at) {
        jumpTo(at);
        pageAt = System.nanoTime();
        binding = null;
        if (editor != null) editor.cancelInteractions();
        if (onProfile()) profile.restart();
        layout();
    }

    private void go(String next) {
        category = next;
        openId = null;
        query = listQuery = "";
        turnTo(0);
    }

    /** Opens a feature's settings over the list it was clicked in. */
    private void open(Module module) {
        listScroll = scroll;
        listQuery = query;
        openId = module.id();
        query = "";
        searchFocused = false;
        turnTo(0);
    }

    private void back() {
        openId = null;
        query = listQuery;
        turnTo(listScroll);
    }

    private void search(String value) {
        boolean entering = query.isBlank() != value.isBlank();
        openId = null;
        query = value;
        searchFocused = true;
        jumpTo(0);
        if (entering) pageAt = System.nanoTime();
        if (editor != null) editor.cancelInteractions();
        layout();
    }

    private void results() {
        // The header search is global; keeping a hidden category filter made real features appear missing.
        // Keybinds keeps its own page while searching: the box filters the keys on it.
        Map<String, List<Module>> next = openId != null || onKeybinds() || onProfile() || onRift() || onAppearance() ? Map.of()
                : !query.isBlank() ? registry.grouped(null, query)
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

    /** Every key the menu can set, in sidebar order, once each. */
    private List<Setting.Bind> binds() {
        if (bindList != null) return bindList;
        List<Setting.Bind> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        out.add(new Setting.Bind(Keybinds.OPEN_MENU, "Open menu", "Clover", "Menu"));
        for (Map.Entry<String, List<Module>> group : registry.grouped(null, "").entrySet()) for (Module module : group.getValue()) {
            String own = Keybinds.moduleId(module);
            if (module.togglable() && Keybinds.worthAKey(own) && seen.add(own))
                out.add(new Setting.Bind(own, module.title(), "Turn on or off", group.getKey()));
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

    private void ensureEditor(Module module) {
        if (editingModule == module) return;
        if (editor != null) editor.cancelInteractions();
        editingModule = module;
        editor = module == null || !module.hasSettings() ? null : SettingsScreen.embedded(this, brand, module);
        if (editor != null) editor.init(width, height);
    }

    // ── layout ────────────────────────────────────────────────────────────────

    private void layout() {
        Module module = opened();
        if (module == null) openId = null;
        if (category != null && !category.startsWith("@") && !registry.categories().contains(category)) category = null;
        results();
        if (themesAt != ThemeProfiles.version()) {
            themesAt = ThemeProfiles.version();
            appearance = appearance(true);
            previews.clear();
            // A theme just made is there to be changed, so its settings come into view.
            if (ThemeProfiles.own().size() > ownThemes && onAppearance()) showEditor = true;
            ownThemes = ThemeProfiles.own().size();
        }
        ensureEditor(module != null ? module : onKeybinds() ? keybinds : onAppearance() ? appearance : null);
        layoutNav();
        // The height is measured before the scroll is held to it, so a page that shrinks pulls back.
        contentHeight = place(false);
        if (showEditor) {
            showEditor = false;
            scroll = editorY() - contentTop() - 6 + Math.round(shownScroll);
        }
        scroll = Math.max(0, Math.min(scroll, maxScroll()));
        shownScroll = scrollAnim.glide(scroll, Theme.GLIDE_MS);
        place(true);
    }

    private void layoutNav() {
        nav.clear();
        int ny = navTop() - navScroll;
        nav.add(new Nav("BROWSE", null, 0, ny, true));
        ny += NAV_LABEL;
        nav.add(new Nav("Profile", PROFILE, 0, ny, false));
        ny += NAV_PITCH;
        nav.add(new Nav("Favorites", ModuleRegistry.FAVORITES, registry.favorites().values().stream().mapToInt(List::size).sum(), ny, false));
        ny += NAV_PITCH;
        nav.add(new Nav("All features", null, registry.count(null, ""), ny, false));
        ny += NAV_PITCH + 4;
        nav.add(new Nav("CATEGORIES", null, 0, ny, true));
        ny += NAV_LABEL;
        for (String name : registry.categories()) {
            nav.add(new Nav(name, name, registry.count(name, ""), ny, false));
            ny += NAV_PITCH;
        }
        navScroll = Math.max(0, Math.min(navScroll, maxNavScroll()));
    }

    /** Where the open page's settings start: under a feature's heading card, or under the theme gallery. */
    private int editorY() { return pageY() + (openId != null ? HERO_H + 4 : onAppearance() ? galleryH() + 6 : 0); }

    /** Lays the page out and returns its height. {@code bind} also hands the settings their place on screen. */
    private int place(boolean bind) {
        cards.clear();
        headings.clear();
        int x = innerX(), w = innerW(), top = pageY();
        galleryY = top;
        if (onProfile()) return ProfileView.height(w) + 18;
        if (onRift()) return rift.height(font, w);
        if (editor != null) {
            int by = editorY(), full = editor.embeddedHeight(w + 12, query);
            if (bind) {
                editor.embeddedBounds(x - 6, by, w + 12, contentTop(), contentBottom(), query);
                editor.embeddedPopupBounds(contentX() + 4, contentTop(), contentX() + contentW() - 4, contentBottom());
            }
            return by - top + full + 14;
        }
        if (openId != null) return HERO_H + 40;
        int y = top, cols = Math.max(1, (w + Theme.GAP) / (Theme.CARD_MIN_W + Theme.GAP)), cw = (w - Theme.GAP * (cols - 1)) / cols;
        boolean titled = category == null || category.startsWith("@") || !query.isBlank();
        for (Map.Entry<String, List<Module>> group : groups.entrySet()) {
            if (titled) {
                headings.add(new Heading(group.getKey(), y));
                y += HEADING_H;
            }
            List<Module> mods = group.getValue();
            for (int i = 0; i < mods.size(); i++) {
                Module m = mods.get(i);
                cards.add(new Placed(m, ModuleCardLayout.of(x + i % cols * (cw + Theme.GAP), y + i / cols * (ModuleCardLayout.H + Theme.GAP), cw,
                        m.togglable(), m.hasSettings(), keyPillW(m))));
            }
            y += (mods.size() + cols - 1) / cols * (ModuleCardLayout.H + Theme.GAP) + 6;
        }
        return y - top + 12;
    }

    private int keyPillW(Module module) {
        if (!module.togglable()) return 0;
        String id = Keybinds.moduleId(module);
        int key = Keybinds.get(id);
        if (key == Keybinds.NONE && !id.equals(binding)) return 0;
        return font.width(id.equals(binding) ? "..." : Keybinds.label(key)) + 8;
    }

    private int galleryY;
    /** Set to bring the settings under the gallery into view at the next layout. */
    private boolean showEditor;
    private int ownThemes = ThemeProfiles.own().size();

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
            Chrome.watermark(g, contentX(), py, contentW(), panelH());
            Chrome.cursorLight(g, px, py, sidebarW(), panelH(), mouseX, mouseY);
            Chrome.cursorLight(g, contentX(), py, contentW(), panelH(), mouseX, mouseY);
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
        Chrome.mascot(g, x + 12, y + 13);
        Draw.title(g, font, Draw.fitBold(font, brand, w - 60), x + 41, y + 10, Theme.text());
        String update = Updater.waiting();
        Draw.text(g, font, Draw.fit(font, update.isEmpty() ? version() : "Restart for v" + update, w - 48), x + 41, y + 25,
                update.isEmpty() ? Theme.dim() : Theme.accent());

        g.enableScissor(x + 1, navTop(), x + w - 1, navBottom());
        try {
            Nav current = null;
            if (query.isBlank()) for (Nav item : nav) if (!item.label() && Objects.equals(category, item.category())) current = item;
            if (current != null) {
                // One bead that travels to the new place, so a click shows where you went from.
                int listY = current.y() + navScroll;
                if (!navBarShown) navBar.set(listY);
                bead(g, Math.round(navBar.glide(listY, 180)) - navScroll);
            }
            navBarShown = current != null;
            for (Nav item : nav) {
                if (item.y() + NAV_PITCH <= navTop() || item.y() >= navBottom()) continue;
                if (item.label()) {
                    Chrome.sectionLabel(g, font, item.title(), x + 12, item.y() + 4);
                    continue;
                }
                boolean hot = Chrome.contains(x + 6, item.y(), w - 12, NAV_ROW, mx, my) && my >= navTop() && my < navBottom();
                navItem(g, item.title(), item.category() == null ? "" : item.category(), item.y(), item == current, hot);
                if (item.count() > 0) Draw.textRight(g, font, Integer.toString(item.count()), x + w - 14, item.y() + 6,
                        item == current ? Theme.accent() : Theme.dim());
            }
        } finally { g.disableScissor(); }
        if (maxNavScroll() > 0) {
            if (navScroll > 0) Draw.fadeDown(g, x + 1, navTop(), w - 2, 6, Theme.shadow());
            if (navScroll < maxNavScroll()) MenuIcons.arrow(g, x + w / 2 - 6, navBottom() - 9, MenuIcons.Arrow.DOWN, Theme.dim());
        }

        Chrome.sectionLabel(g, font, "TOOLS", x + 12, footerTop() + 4);
        String[] tools = {"Keybinds", "Edit HUD", "Appearance"};
        for (int i = 0; i < tools.length; i++) {
            boolean selected = query.isBlank() && (i == 0 && KEYBINDS.equals(category) || i == 2 && APPEARANCE.equals(category));
            if (selected) bead(g, toolY(i));
            navItem(g, tools[i], tools[i], toolY(i), selected, Chrome.contains(x + 6, toolY(i), w - (i == 1 ? 42 : 12), NAV_ROW, mx, my));
        }
        drawChatDragSwitch(g, mx, my);
    }

    /** The lit glass behind the place you are in. */
    private void bead(GuiGraphicsExtractor g, int y) {
        int x = panelX() + 6, w = sidebarW() - 12;
        Draw.gradient(g, x, y, w, NAV_ROW, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .30f), Draw.alpha(Theme.accent(), .08f), false);
        Draw.diagonal(g, ShapeRenderState.Kind.RING, x, y, w, NAV_ROW, Theme.RADIUS_SM, Draw.alpha(Theme.text(), .30f), Draw.alpha(Theme.accent(), .10f));
    }

    /** One sidebar row: a hover wash, the icon and the name. The selected row's glass is drawn under it. */
    private void navItem(GuiGraphicsExtractor g, String title, String icon, int y, boolean selected, boolean hot) {
        int x = panelX(), w = sidebarW();
        float a = anim(title).to(hot && !selected ? 1 : 0, Theme.EASE_FAST);
        float s = anim("sel:" + title).to(selected ? 1 : 0, Theme.EASE_FAST);
        float held = hot ? Btn.held() : 0f;
        if (a > .01f || held > .01f)
            Draw.roundedRect(g, x + 6, y, w - 12, NAV_ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .55f * a + .2f * held));
        int color = Draw.lerp(Draw.lerp(Theme.muted(), Theme.text(), a), Theme.text(), s);
        int nudge = Math.round(2f * a);
        MenuIcons.icon(g, PROFILE.equals(icon) ? MenuIcons.USER : MenuIcons.index(icon), x + 14 + nudge, y + 4, Draw.lerp(color, Theme.accent(), s));
        Draw.text(g, font, Draw.fit(font, title, w - 56), x + 32 + nudge, y + 6, color);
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
        return openId != null ? editingModule != null ? editingModule.category() : "" : KEYBINDS.equals(category) ? "Keybinds" : !query.isBlank() ? "Search"
                : PROFILE.equals(category) ? "Profile" : ModuleRegistry.FAVORITES.equals(category) ? "Favorites"
                : APPEARANCE.equals(category) ? "Appearance" : category == null ? "All features" : category;
    }

    private String pageSubtitle() {
        if (openId != null) return "Feature settings";
        if (onKeybinds()) return KeybindEditor.boundCount(binds()) + " set";
        if (onAppearance()) return "Theme and motion";
        if (onProfile()) return "Your overview";
        if (onRift()) return "Start to finish";
        if (!query.isBlank()) return resultCount + (resultCount == 1 ? " result" : " results");
        return resultCount + (resultCount == 1 ? " feature" : " features");
    }

    private void drawHeader(GuiGraphicsExtractor g, int mx, int my) {
        int x = contentX() + 13, py = panelY();
        int ty = py + (HEADER - Draw.titleHeight()) / 2 + 1;
        float back = anim("back:in").to(openId != null ? 1 : 0, Theme.EASE_FAST);
        if (openId != null) {
            float h = anim("back").to(overBack(mx, my) ? 1 : 0, Theme.EASE_FAST);
            Draw.roundedRect(g, x - 3, py + 12, 18, 18, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), (.4f + .5f * h) * back));
            MenuIcons.arrow(g, x - Math.round(2 * h), py + 15, MenuIcons.Arrow.LEFT, Draw.lerp(Theme.muted(), Theme.text(), h));
        }
        x += Math.round(22 * back);
        String title = pageTitle();
        int tw = Draw.title(g, font, Draw.fitBold(font, title, Math.max(20, Math.round((searchX() - x - 10) / Draw.displayScale()))), x, ty, Theme.text());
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
                onKeybinds() ? "Search keys..." : "Search features...", focus, h, caret, searchFocused && binding == null);
        Draw.gradient(g, contentX() + 12, contentTop() - 1, contentW() - 24, 1, 0, Theme.line(), Draw.alpha(Theme.line(), .15f), false);
    }

    private boolean overBack(int mx, int my) { return openId != null && Chrome.contains(contentX() + 8, panelY() + 10, 22, 22, mx, my); }

    private void drawContent(GuiGraphicsExtractor g, int mx, int my) {
        int top = contentTop(), bottom = contentBottom();
        float page = Anim.outCubic(Anim.since(pageAt, 180));
        g.enableScissor(contentX() + 1, top, contentX() + contentW() - 1, bottom);
        float old = Draw.opacity(Draw.opacity() * page);
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(0, (1f - page) * 6f);
        boolean live = my >= top && my < bottom && binding == null;
        try {
            if (onProfile()) profile.draw(g, font, innerX(), pageY(), innerW(), live ? mx : -10_000, live ? my : -10_000, tip);
            if (onRift()) rift.draw(g, font, innerX(), pageY(), innerW(), live ? mx : -10_000, live ? my : -10_000, top, bottom, tip);
            if (onAppearance()) drawGallery(g, mx, my);
            if (openId != null && editingModule != null) drawHero(g, editingModule, live ? mx : -10_000, live ? my : -10_000);
            if (editor != null) {
                g.nextStratum();
                editor.renderEmbedded(g, mx, my);
            }
            for (Heading heading : headings) {
                if (heading.y() + HEADING_H <= top || heading.y() >= bottom) continue;
                int hx = innerX() + 1, after = hx + Draw.title(g, font, heading.title(), hx, heading.y() + 4, Theme.text()) + 8;
                Chrome.rule(g, after, heading.y() + 11, innerX() + innerW() - after);
            }
            for (Placed placed : cards) {
                ModuleCardLayout.Rect card = placed.geometry().card();
                if (card.y() + card.h() <= top || card.y() >= bottom) continue;
                // One stratum per card: cards never overlap, and the GUI checks each element
                // against everything in its stratum, so one shared stratum costs the square.
                g.nextStratum();
                drawCard(g, placed, live, mx, my);
            }
            if (cards.isEmpty() && editor == null && openId == null && !onProfile() && !onRift()) drawEmpty(g);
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
        MenuIcons.icon(g, MenuIcons.CLOVER, cx - 14, y - 4, 28, Draw.alpha(Theme.accent(), .7f));
        Draw.textCentered(g, font, favorites ? "No favorites yet" : "Nothing matches \"" + Draw.fit(font, query, 120) + "\"", cx, y + 34, Theme.text());
        Draw.textCentered(g, font, favorites ? "Star a feature to pin it here" : "Try a shorter or different word", cx, y + 47, Theme.muted());
    }

    // ── one feature's page ────────────────────────────────────────────────────

    private int heroSwitchX() { return innerX() + innerW() - 12 - Draw.TOGGLE_W; }
    private int heroKeyX() { return heroSwitchX() - 14 - Keybinds.CHIP_W; }
    private int heroStarX() { return (editingModule.togglable() ? heroKeyX() : innerX() + innerW()) - 24; }

    /** The top of a feature's page: what it is, its star, its key and its switch. */
    private void drawHero(GuiGraphicsExtractor g, Module module, int mx, int my) {
        int x = innerX(), y = pageY(), w = innerW(), cy = y + HERO_H / 2;
        if (y + HERO_H <= contentTop()) return;
        Motion m = motion(module);
        float on = m.toggle.to(!module.togglable() || module.isEnabled() ? 1 : 0, Theme.EASE_FAST);
        Chrome.card(g, x, y, w, HERO_H, 0);
        if (on > .01f) Draw.gradient(g, x, y, w, HERO_H, Theme.RADIUS, Draw.alpha(Theme.accent(), .20f * on), Draw.alpha(Theme.accent(), .02f * on), false);
        sweep(g, m, x, y, w, HERO_H);
        Chrome.iconTile(g, MenuIcons.index(module), x + 12, cy - 15, 30, on, 0);
        int right = heroStarX();
        Draw.title(g, font, Draw.fitBold(font, module.title(), Math.round((right - x - 60) / Draw.displayScale())), x + 52, y + 13, Theme.text());
        Draw.text(g, font, Draw.fit(font, module.description(), right - x - 60), x + 52, y + 32, Theme.muted());

        boolean overStar = Chrome.contains(right, cy - 8, 16, 16, mx, my);
        star(g, module, m, right + 2, cy - 6, overStar, 1);
        if (!module.togglable()) return;
        String id = Keybinds.moduleId(module);
        boolean overKey = Chrome.contains(heroKeyX(), cy - 8, Keybinds.CHIP_W, Keybinds.CHIP_H, mx, my);
        m.key.to(overKey || id.equals(binding) ? 1 : 0, Theme.EASE_FAST);
        Keybinds.chip(g, font, id, heroKeyX(), cy - 8, m.key.value(), m.key.rising(), id.equals(binding), true);
        if (overKey) tip.offer("herokey", "Key that turns this on or off. Right-click to clear");
        boolean overSwitch = Chrome.contains(heroSwitchX() - 5, cy - 11, Draw.TOGGLE_W + 10, 22, mx, my);
        Draw.toggle(g, heroSwitchX(), cy - 5, on, m.toggleHot.to(overSwitch ? 1 : 0, Theme.EASE_FAST));
    }

    /** A click on the page's heading card. True if it was on it, control or not. */
    private boolean clickHero(MouseButtonEvent event, int mx, int my) {
        int y = pageY(), cy = y + HERO_H / 2;
        if (openId == null || editingModule == null || !Chrome.contains(innerX(), y, innerW(), HERO_H, mx, my)) return false;
        String was = binding;
        binding = null;
        if (Chrome.contains(heroStarX(), cy - 8, 16, 16, mx, my)) registry.toggleFavorite(editingModule.id());
        else if (editingModule.togglable()) {
            if (Chrome.contains(heroKeyX(), cy - 8, Keybinds.CHIP_W, Keybinds.CHIP_H, mx, my)) listen(Keybinds.moduleId(editingModule), was, event);
            else if (Chrome.contains(heroSwitchX() - 5, cy - 11, Draw.TOGGLE_W + 10, 22, mx, my)) switchModule(editingModule);
        }
        return true;
    }

    /** Waits for a key for {@code id}, or stops if it already was; a right-click clears it instead. */
    private void listen(String id, String was, MouseButtonEvent event) {
        if (event.button() == InputConstants.MOUSE_BUTTON_RIGHT) Keybinds.clear(id);
        else binding = id.equals(was) ? null : id;
    }

    // ── a feature's box ──────────────────────────────────────────────────────

    private void drawCard(GuiGraphicsExtractor g, Placed placed, boolean live, int mx, int my) {
        Module module = placed.module();
        ModuleCardLayout L = placed.geometry();
        ModuleCardLayout.Rect c = L.card();
        boolean hot = live && c.contains(mx, my);
        Motion m = motion(module);
        float h = m.row.to(hot ? 1 : 0, Theme.EASE_FAST);
        float on = m.toggle.to(module.togglable() && module.isEnabled() ? 1 : 0, Theme.EASE_FAST);

        if (h > .02f) Draw.shadow(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS, .45f * h);
        Chrome.card(g, c.x(), c.y(), c.w(), c.h(), h);
        if (on > .01f) Draw.gradient(g, c.x(), c.y(), c.w(), c.h(), Theme.RADIUS,
                Draw.alpha(Theme.accent(), .17f * on), Draw.alpha(Theme.accent(), .02f * on), false);
        sweep(g, m, c.x(), c.y(), c.w(), c.h());

        boolean real = module.implemented();
        int icon = MenuIcons.index(module);
        MenuIcons.icon(g, icon, L.icon().x(), L.icon().y(), real ? Theme.tint(icon) : Theme.dim());
        Draw.textBold(g, font, Draw.fitBold(font, module.title(), L.titleW()), L.titleX(), c.y() + 11, real ? Theme.text() : Theme.dim());
        // What the feature is, or the settings a search matched.
        String match = matchSummaries.get(module.id()), about = match != null ? match : module.description();
        List<String> lines = m.lines(font, about, L.descW());
        for (int i = 0; i < lines.size(); i++)
            Draw.text(g, font, lines.get(i), L.icon().x(), L.descY() + i * 10, match != null ? Theme.accent() : real ? Theme.muted() : Theme.dim());
        if (hot && !lines.isEmpty() && lines.getLast().endsWith("...")) tip.offer(module, about);
        if (module.hasSettings())
            Draw.gearSmall(g, L.gear().x(), L.gear().y(), Draw.lerp(Theme.dim(), live && L.gear().contains(mx, my) ? Theme.accent() : Theme.text(), h));

        if (L.key().w() > 0) {
            String id = Keybinds.moduleId(module);
            boolean listening = id.equals(binding), keyHot = live && L.key().contains(mx, my);
            float kh = m.key.to(keyHot || listening ? 1 : 0, Theme.EASE_FAST);
            ModuleCardLayout.Rect k = L.key();
            Draw.roundedRect(g, k.x(), k.y(), k.w(), k.h(), 4, Draw.alpha(Theme.accent(), .14f + .14f * kh));
            if (listening) Draw.roundedRing(g, k.x(), k.y(), k.w(), k.h(), 4, Theme.accent());
            Draw.text(g, font, listening ? "..." : Keybinds.label(Keybinds.get(id)), k.x() + 4, k.y() + 2, Draw.lerp(Theme.accent(), Theme.text(), kh));
            if (keyHot) tip.offer(k, "Click to rebind, right-click to clear");
        }
        // A star that is not pinned only shows while the card is pointed at, so a list is not a grid of stars.
        star(g, module, m, L.pin().x() + 2, L.pin().y() + 2, live && L.pin().contains(mx, my), h * .8f);
        if (module.togglable()) {
            ModuleCardLayout.Rect t = L.toggle();
            Draw.toggle(g, t.x() + 4, t.y() + 4, on, m.toggleHot.to(live && t.contains(mx, my) ? 1 : 0, Theme.EASE_FAST));
        } else if (!real) {
            int pw = Chrome.pillWidth(font, "Soon");
            Chrome.pill(g, font, "Soon", c.x() + ModuleCardLayout.PAD, c.y() + c.h() - 20, Theme.dim(), Draw.alpha(Theme.hover(), .7f));
        }
    }

    /** A band of light that crosses a pane once as its feature is switched. */
    private static void sweep(GuiGraphicsExtractor g, Motion m, int x, int y, int w, int h) {
        float t = Anim.since(m.switchedAt, 200);
        if (t >= 1f || !Theme.decorative()) return;
        int bx = x + Theme.RADIUS + Math.round((w - 40 - Theme.RADIUS * 2) * Anim.outCubic(t));
        Draw.gradient(g, bx, y + 1, 40, h - 2, 0, Draw.alpha(Theme.text(), 0f), Draw.alpha(Theme.text(), .12f * (1f - t)), false);
    }

    private void star(GuiGraphicsExtractor g, Module module, Motion m, int x, int y, boolean hot, float rest) {
        float pinned = m.star.to(registry.favorite(module.id()) ? 1 : 0, Theme.EASE_FAST);
        float h = m.starHot.to(hot ? 1 : 0, Theme.EASE_FAST);
        // Pinning pops it past full size and settles; hover lifts it.
        float pop = (m.star.rising() ? 2f * pinned * (1f - pinned) : 0f) + .15f * h - .1f * Btn.press(h);
        float show = Math.max(pinned, Math.max(rest, h));
        if (show > .02f) {
            int color = Draw.lerp(Draw.lerp(Theme.dim(), Theme.text(), h), Theme.crown(), pinned);
            MenuIcons.star(g, x, y, Draw.alpha(color, show), 1f + pop);
        }
        if (hot) tip.offer("star", pinned > .5f ? "Unpin from Favorites" : "Pin to Favorites");
    }

    // ── the theme gallery on the Appearance page ──────────────────────────────

    private final Map<Palette, int[]> previews = new HashMap<>();

    private int[] preview(Palette p) {
        // Each surface is a contrast search, so a palette's preview colours are solved once. Dragging
        // through a colour makes a new palette every frame, so the old ones are let go now and then.
        if (previews.size() > 60) previews.clear();
        return previews.computeIfAbsent(p, q -> new int[]{q.ground(), q.surface(), q.raised(), q.line()});
    }

    /** Four themes to a row, or three or two on a smaller menu, so a name is never cut. Twelve fill any of them evenly. */
    private int galleryCols() {
        for (int cols = 4; cols > 2; cols--)
            if ((innerW() - Theme.GAP * (cols - 1)) / cols >= 126) return cols;
        return 2;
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
            for (Palette p : Palette.ALL) widestName = Math.max(widestName, Draw.boldWidth(font, p.name()));
        }
        return widestName;
    }

    /** The whole gallery's height, so the settings below it start under the last row. */
    private int galleryH() { return tileY(tiles() - 1) + GALLERY_H - galleryY; }

    /** Every theme, and a last tile that makes a new one while there is room for it. */
    private int tiles() { return Theme.palettes().size() + (ThemeProfiles.full() ? 0 : 1); }

    /** The player's themes start a row of their own, under a heading. */
    private int tileX(int i) {
        int built = Palette.ALL.size();
        return innerX() + ((i < built ? i : i - built) % galleryCols()) * (galleryTileW() + Theme.GAP);
    }

    private int tileY(int i) {
        int built = Palette.ALL.size(), pitch = GALLERY_H + Theme.GAP;
        return i < built ? galleryY + i / galleryCols() * pitch : ownY() + HEADING_H + (i - built) / galleryCols() * pitch;
    }

    private int ownY() { return galleryY + (Palette.ALL.size() + galleryCols() - 1) / galleryCols() * (GALLERY_H + Theme.GAP) + 2; }

    private void drawGallery(GuiGraphicsExtractor g, int mx, int my) {
        int tw = galleryTileW();
        if (galleryY + galleryH() <= contentTop() || galleryY >= contentBottom()) return;
        g.nextStratum();
        List<Palette> all = Theme.palettes();
        int hx = innerX() + 1, after = hx + Draw.title(g, font, "Your themes", hx, ownY() + 4, Theme.text()) + 8;
        Chrome.rule(g, after, ownY() + 11, innerX() + innerW() - after);
        if (!ThemeProfiles.full()) drawNewTheme(g, tileX(all.size()), tileY(all.size()), tw, mx, my);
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
            // A miniature pane in the theme's glass, wearing its emblem.
            // The preview gives up width first, so the name beside it stays whole.
            int mw = Math.max(34, Math.min(50, tw - 21 - widestName()));
            int mx0 = tx + 7, my0 = y + 7, mh = GALLERY_H - 14;
            Draw.diagonal(g, ShapeRenderState.Kind.ROUNDED, mx0, my0, mw, mh, 5, Draw.lerp(c[1], p.accent2Color(), .30f), c[0]);
            Draw.roundedRing(g, mx0, my0, mw, mh, 5, Draw.lerp(c[3], p.crownColor(), .45f + .3f * Math.max(h, s)));
            Draw.roundedRing(g, mx0 + 2, my0 + 2, mw - 4, mh - 4, 3, Draw.alpha(p.crownColor(), .22f));
            Mesh.light(g, mx0 + mw / 2f, my0 + mh / 2f, mw * .55f, Draw.alpha(p.accentColor(), .22f + .16f * h));
            Crest.emblem(g, p, mx0 + mw / 2f, my0 + mh / 2f, Math.min(mw, mh) * (.30f + .02f * h));
            int textX = mx0 + mw + 8, room = tx + tw - textX - 6;
            Draw.textBold(g, font, Draw.fitBold(font, p.name(), room), textX, y + 10, Theme.text());
            Draw.text(g, font, font.width(p.tagline()) <= room ? p.tagline() : Draw.fit(font, p.tagline().split(",")[0], room), textX, y + 22, Theme.muted());
            // Its colours, as cut stones.
            float dx = textX + 4;
            for (int col : new int[]{p.accentColor(), p.accent2Color(), p.crownColor()}) {
                Chrome.lozenge(g, dx, y + 40.5f, 4.5f, Draw.alpha(Theme.text(), .28f));
                Chrome.lozenge(g, dx, y + 40.5f, 3.8f, col);
                dx += 11;
            }
            if (s > .02f) {
                String state = i < Palette.ALL.size() ? "Active" : "Edit";
                int pw = Chrome.pillWidth(font, state);
                Chrome.pill(g, font, state, tx + tw - 7 - pw, y + GALLERY_H - 18,
                        Draw.alpha(Theme.onAccent(), s), Draw.alpha(Theme.accent(), s));
            }
        }
    }

    /** The tile that copies the theme in use into one of the player's own. */
    private void drawNewTheme(GuiGraphicsExtractor g, int x, int y, int w, int mx, int my) {
        if (y + GALLERY_H <= contentTop() || y >= contentBottom()) return;
        boolean hot = Chrome.contains(x, y, w, GALLERY_H, mx, my) && my >= contentTop() && my < contentBottom();
        float h = anim("pal:+").to(hot ? 1 : 0, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, GALLERY_H, Theme.RADIUS, Draw.lerp(Draw.alpha(Theme.raised(), .18f), Theme.cardHot(), h));
        Draw.roundedRing(g, x, y, w, GALLERY_H, Theme.RADIUS, Draw.lerp(Theme.border(), Theme.crown(), .25f + .55f * h));
        int cx = x + 24, cy = y + GALLERY_H / 2;
        Chrome.lozenge(g, cx, cy, 13, Draw.alpha(Theme.accent(), .20f + .20f * h));
        int plus = Draw.lerp(Theme.muted(), Theme.crown(), .5f + .5f * h);
        Draw.rect(g, cx - 4, cy - 1, 9, 1, plus);
        Draw.rect(g, cx, cy - 5, 1, 9, plus);
        int tx = x + 46, room = w - 52;
        Draw.textBold(g, font, Draw.fitBold(font, "New theme", room), tx, y + 17, Theme.text());
        List<String> lines = Draw.wrap(font, "Copy of " + Theme.palette().name(), room, 2);
        for (int i = 0; i < lines.size(); i++) Draw.text(g, font, lines.get(i), tx, y + 29 + i * 10, Theme.muted());
    }

    private boolean clickGallery(int mx, int my) {
        if (!(APPEARANCE.equals(category) && query.isBlank())) return false;
        int tw = galleryTileW();
        List<Palette> all = Theme.palettes();
        for (int i = 0; i < tiles(); i++) {
            if (Chrome.contains(tileX(i), tileY(i), tw, GALLERY_H, mx, my) && my >= contentTop() && my < contentBottom()) {
                if (editor != null) editor.cancelInteractions();
                if (i == all.size()) ThemeProfiles.create();
                // The player's own, clicked again, goes to its settings.
                else if (all.get(i) == Theme.palette()) showEditor = ThemeProfiles.editing();
                else ThemeProfiles.select(all.get(i));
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

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (transition.closing()) return true;
        if (binding != null && event.button() != InputConstants.MOUSE_BUTTON_LEFT && event.button() != InputConstants.MOUSE_BUTTON_RIGHT) {
            Keybinds.set(binding, Keybinds.mouse(event.button())); binding = null; return true;
        }
        layout();
        int mx = (int) event.x(), my = (int) event.y();
        if (overBack(mx, my)) { back(); return true; }
        boolean overSearch = Chrome.contains(searchX(), searchY(), searchW(), SEARCH_H, mx, my);
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && !overSearch) {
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
            searchFocused = false;
            registry.invalidateSearch();
            if (editingModule.settings().size() > previousSettings) {
                layout();
                int bottom = editor.focusedCommandBottom();
                if (bottom > contentBottom()) { scroll += bottom - contentBottom(); layout(); }
            }
            return true;
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && overBar(mx, my)) {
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
        if (Chrome.contains(panelX(), panelY(), sidebarW(), panelH(), mx, my)) return clickSidebar(mx, my) || super.mouseClicked(event, doubleClick);
        if (!Chrome.contains(contentX(), contentTop(), contentW(), contentBottom() - contentTop(), mx, my))
            return super.mouseClicked(event, doubleClick);
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && clickGallery(mx, my)) return true;
        if (onProfile()) {
            switch (profile.click(font, innerX(), pageY(), innerW(), mx, my)) {
                case FEATURES -> go(null);
                case KEYBINDS -> go(KEYBINDS);
                case APPEARANCE -> go(APPEARANCE);
                case HUD -> com.clover.hud.HudPlacementScreen.open();
                case NONE -> { }
            }
            return true;
        }
        if (onRift()) {
            if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && rift.click(font, innerX(), pageY(), innerW(), mx, my))
                registry.grouped(RIFT, "").values().stream().flatMap(List::stream).findFirst().ifPresent(this::open);
            return true;
        }
        if (clickHero(event, mx, my)) return true;
        for (Placed placed : cards) {
            Module module = placed.module();
            String was = binding;
            ModuleCardLayout.Target target = placed.geometry().target(mx, my);
            if (target == ModuleCardLayout.Target.NONE) continue;
            binding = null;
            switch (target) {
                case KEY -> listen(Keybinds.moduleId(module), was, event);
                case TOGGLE -> switchModule(module);
                case PIN -> registry.toggleFavorite(module.id());
                default -> {
                    // Right-click switches from anywhere on the card; a left click opens its
                    // page, or switches a feature that has nothing to configure.
                    if (module.togglable() && (event.button() == InputConstants.MOUSE_BUTTON_RIGHT || !module.hasSettings())) switchModule(module);
                    else if (module.hasSettings()) open(module);
                }
            }
            return true;
        }
        binding = null;
        return super.mouseClicked(event, doubleClick);
    }

    private boolean clickSidebar(int mx, int my) {
        int sx = panelX() + 6, sw = sidebarW() - 12;
        if (overChatDrag(mx, my)) {
            com.clover.hud.ChatHudDrag.enabled(!com.clover.hud.ChatHudDrag.enabled());
            UiSounds.toggled(com.clover.hud.ChatHudDrag.enabled());
            com.clover.Config.save(registry);
            return true;
        }
        if (Chrome.contains(sx, toolY(0), sw, NAV_ROW, mx, my)) { bindList = null; go(KEYBINDS); return true; }
        if (Chrome.contains(sx, toolY(1), sw, NAV_ROW, mx, my)) { com.clover.hud.HudPlacementScreen.open(); return true; }
        if (Chrome.contains(sx, toolY(2), sw, NAV_ROW, mx, my)) { go(APPEARANCE); return true; }
        if (my >= navTop() && my < navBottom()) for (Nav item : nav)
            if (!item.label() && Chrome.contains(sx, item.y(), sw, NAV_ROW, mx, my)) { go(item.category()); return true; }
        return false;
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
            if (event.key() == InputConstants.KEY_ESCAPE) Keybinds.clear(binding); else Keybinds.set(binding, event.key());
            binding = null; suppressCharacter = true; return true;
        }
        if (event.key() == InputConstants.KEY_F && event.hasControlDown()) {
            searchFocused = true;
            if (editor != null) editor.cancelInteractions();
            return true;
        }
        if (editor != null && editor.keyPressed(event)) {
            if (!editor.capturesKeyboard()) registry.invalidateSearch();
            return true;
        }
        if (event.key() == InputConstants.KEY_BACKSPACE && !query.isEmpty()) {
            search(query.substring(0, query.offsetByCodePoints(query.length(), -1))); return true;
        }
        if (event.key() == InputConstants.KEY_ESCAPE) {
            if (!query.isEmpty()) { search(""); searchFocused = false; return true; }
            if (openId != null) { back(); return true; }
        }
        if (event.key() == InputConstants.KEY_TAB) { searchFocused = true; return true; }
        if ((event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) && !cards.isEmpty() && !query.isEmpty()) {
            Module first = cards.getFirst().module();
            if (first.hasSettings()) open(first);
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
        if (onProfile() && profile.dragged(pageY(), innerW(), (int) event.y())) return true;
        return editor != null && editor.mouseDragged(event, dx, dy) || super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (frame.release()) return true;
        if (barGrab >= 0) { barGrab = -1; return true; }
        if (profile.released()) return true;
        return editor != null && editor.mouseReleased(event) || super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        layout();
        if (editor != null && editor.popupScrolled(mouseX, mouseY, scrollY)) return true;
        if (onProfile() && mouseY >= contentTop() && mouseY < contentBottom()
                && profile.scrolled(font, innerX(), pageY(), innerW(), mouseX, mouseY, scrollY)) return true;
        if (Chrome.contains(panelX(), navTop(), sidebarW(), navBottom() - navTop(), mouseX, mouseY)) {
            navScroll = Math.max(0, Math.min(navScroll + (int) (-scrollY * NAV_PITCH), maxNavScroll()));
        } else scroll = Math.max(0, Math.min(scroll + (int) (-scrollY * 30), maxScroll()));
        return true;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    /** A GIF dragged in from the computer goes on the screen; on Custom Inventory's or Custom Scoreboard's page, behind that. */
    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) {
        if (com.clover.visual.InventoryStyle.ID.equals(openId)) com.clover.visual.InventoryStyle.dropped(files);
        else if (com.clover.hud.Sidebar.ID.equals(openId)) com.clover.hud.Sidebar.dropped(files);
        else com.clover.hud.Gifs.add(files, null);
    }
}
