package com.clover.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.font.TextFieldHelper;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringUtil;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * One module's settings, laid out from its {@link Setting} list.
 *
 * Used two ways: embedded, as the drawer under a card in the menu, and standalone, as a
 * page of its own with the same two-card shape as the menu. Every control is drawn here and
 * only here, so a toggle, slider, dropdown, field, colour, button or key looks and behaves
 * the same in every module, in every theme.
 *
 * <h2>The rows</h2>
 * Label and description on the left, the control in one right-hand column. Rows share a
 * hairline between them rather than each being a box, so a long page reads as one list;
 * the row under the cursor washes up. Sections fold, notes are callouts with an accent edge.
 */
public class SettingsScreen extends Screen {

    private final Screen parent;
    private final String brand;
    private final Module module;
    private final boolean embedded;
    private int embeddedX, embeddedY, embeddedW, clipTop, clipBottom;
    private int overlayLeft, overlayTop, overlayRight, overlayBottom;
    private String settingsQuery = "";
    private final Set<Integer> collapsed = new HashSet<>();

    /** Where the page is going. Wheel, clamping and restore all write this. */
    private int scroll;
    /** Where the page is drawn: chases {@link #scroll} each frame. Layout and hit testing both read this. */
    private float shownScroll;
    private final Anim scrollAnim = new Anim();
    private int contentHeight;
    private Setting.Slider dragging;
    /** The slider whose number is being typed into its box, and what has been typed so far. */
    private Setting.Slider typing;
    private String typed = "";
    /** The id waiting for a key, or null. One at a time - two would race for the press. */
    private String binding;
    private boolean suppressCharacter;
    /** The command row being typed into, or null. */
    private Setting.Command editing;
    private TextFieldHelper commandInput;
    /** The colour picker; open when a Color row's swatch was clicked. */
    private final ColorPicker picker = new ColorPicker();
    /** The option list; open when a Choice row's field was clicked. */
    private final ChoicePopup choices = new ChoicePopup();
    private final KeybindsView keys = new KeybindsView();
    private final Chrome.Transition transition;
    private final Chrome.Tip tip = new Chrome.Tip();
    private boolean closeScheduled;

    private final Map<String, Anim> anims = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private List<SettingsOutline.Entry> outline;
    private List<Setting> outlineSettings;
    private int outlineSize;
    private Set<Integer> outlineCollapsed = Set.of();
    private String outlineQuery = "";
    private long outlineAt;
    private Setting.Command outlineFocus;

    private record Row(Setting setting, int index, boolean expanded, boolean matching, int children,
                       int x, int y, int w, int h) {
    }
    private record WrappedNote(Font font, String text, int width, List<String> lines, long at) { }
    private final Map<Setting.Note, WrappedNote> wrappedNotes = new IdentityHashMap<>();

    private static final int ROW_H = 40;
    private static final int SECTION_ROW_H = 22;
    /** Room above a grouped page's next feature, with a rule in it. */
    private static final int HEAD_GAP = 10;
    /** A note wraps to this many lines at most; a tier with forty items is still a glance. */
    private static final int NOTE_LINES = 6;
    private static final int FIELD_H = 18;

    private int noteH(Setting.Note n, int w) {
        return 26 + noteLines(n, w).size() * 10;
    }

    private List<String> noteLines(Setting.Note note, int width) {
        WrappedNote cached = wrappedNotes.get(note);
        long now = System.currentTimeMillis();
        // description() is live and some build it from scratch, so it is only re-asked a
        // few times a second, not per measure.
        if (cached != null && cached.font() == font && cached.width() == width && now - cached.at() < 250) {
            return cached.lines();
        }
        String text = note.description();
        if (cached != null && cached.font() == font && cached.width() == width && cached.text().equals(text)) {
            wrappedNotes.put(note, cached = new WrappedNote(font, text, width, cached.lines(), now));
        } else {
            cached = new WrappedNote(font, text, width, Draw.wrap(font, text, Math.max(20, width - 20), NOTE_LINES), now);
            wrappedNotes.put(note, cached);
        }
        return cached.lines();
    }
    private static final int TRACK_H = 4;
    private static final int KNOB = 9;
    /** A slider sits in the right-hand column with every other control once a row has the width. */
    private static final int INLINE_SLIDER_ROW = 320, INLINE_TRACK = 120, INLINE_VALUE = 44;

    private static boolean inline(int rowWidth) {
        return rowWidth >= INLINE_SLIDER_ROW;
    }

    /**
     * Where each module's page was scrolled to, and which page was open when the GUI
     * was closed - so opening it again lands where you left it, not on a fresh browser.
     * Cleared by Back and Escape, which are you leaving the page on purpose.
     */
    private static final Map<String, Integer> scrolls = new HashMap<>();
    private static final Map<String, Set<Integer>> sectionViews = new HashMap<>();
    private static String openModule;

    public SettingsScreen(Screen parent, String brand, Module module) {
        this(parent, brand, module, false);
    }

    private SettingsScreen(Screen parent, String brand, Module module, boolean embedded) {
        super(Component.literal(module.title()));
        this.parent = parent;
        this.brand = brand;
        this.module = module;
        this.embedded = embedded;
        // From inside a menu the panel is already up: only a fresh open rises into place.
        this.transition = new Chrome.Transition(!embedded && !(parent instanceof CloverScreen || parent instanceof DropdownScreen));
        Set<Integer> previousSections = sectionViews.get(module.id());
        if (previousSections != null) collapsed.addAll(previousSections);
        else if (embedded) collapsed.addAll(SettingsOutline.initiallyCollapsed(module.settings()));
        if (!embedded) {
            this.scroll = scrolls.getOrDefault(module.id(), 0);
            this.shownScroll = scroll;
            openModule = module.id();
        }
    }

    static SettingsScreen embedded(Screen parent, String brand, Module module) {
        return new SettingsScreen(parent, brand, module, true);
    }

    @Override
    protected void init() {
        // Resize and resource-driven reinitialization must remeasure using the current font.
        wrappedNotes.clear();
    }

    @Override
    public void tick() {
        suppressCharacter = false;
        if (!embedded && transition.done()) finishClose();
    }

    int embeddedHeight(int width, String query) {
        embeddedW = width;
        settingsQuery = query;
        layout();
        return contentHeight;
    }

    void embeddedBounds(int x, int y, int width, int top, int bottom, String query) {
        embeddedX = x; embeddedY = y; embeddedW = width;
        clipTop = top; clipBottom = bottom; settingsQuery = query;
        layout();
    }

    void embeddedPopupBounds(int left, int top, int right, int bottom) {
        overlayLeft = left; overlayTop = top; overlayRight = right; overlayBottom = bottom;
    }

    void renderEmbedded(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        drawRows(g, font, mouseX, mouseY);
    }

    void renderEmbeddedOverlay(GuiGraphicsExtractor g, int mouseX, int mouseY) {
        if (picker.open() && placePicker()) {
            g.enableScissor(popupLeft(), popupTop(), popupRight(), popupBottom());
            try { picker.draw(g, font, mouseX, mouseY); }
            finally { g.disableScissor(); }
        }
        if (choices.open() && placeChoices()) {
            g.enableScissor(popupLeft(), popupTop(), popupRight(), popupBottom());
            try { choices.draw(g, font, mouseX, mouseY); }
            finally { g.disableScissor(); }
        }
        tip.draw(g, font, mouseX, mouseY, width, height);
    }

    boolean capturesKeyboard() { return binding != null || editing != null || typing != null || picker.typing() || suppressCharacter; }
    boolean bindingKey() { return binding != null; }

    /** The wheel over an open option list scrolls the list, not the page under it. */
    boolean popupScrolled(double mx, double my, double amount) {
        return choices.open() && placeChoices() && choices.scrolled(mx, my, amount);
    }

    int focusedCommandBottom() {
        for (Row row : rows) if (row.setting() == editing) return row.y() + row.h() + 4;
        return -1;
    }

    private void focusCommand(Setting.Command command) {
        editing = command;
        binding = null;
        // Vanilla editing supplies selection, Unicode-safe deletion and clipboard
        // shortcuts without replacing the hand-laid-out row with a separate widget.
        commandInput = new TextFieldHelper(command::command, command::command,
                () -> StringUtil.filterText(TextFieldHelper.getClipboardContents(minecraft)),
                TextFieldHelper.createClipboardSetter(minecraft), value -> true);
        commandInput.setCursorToEnd();
    }

    void cancelInteractions() {
        dragging = null; binding = null; editing = null; typing = null; suppressCharacter = false; picker.close(); choices.close();
    }

    /** Puts a typed number into its slider: kept inside the slider's range, whole for a slider of whole numbers. */
    private void commitTyping() {
        Setting.Slider s = typing;
        typing = null;
        if (s == null) return;
        String text = typed.replace(",", ".").replaceAll("[^0-9.\\-]", "");
        try {
            double v = Double.parseDouble(text);
            if (Double.isFinite(v)) {
                s.set().accept(s.typed(v));
                UiSounds.toggled(true);
            }
        } catch (NumberFormatException ignored) {
            // Nothing typed, or not a number: the value stays as it was.
        }
    }

    /** The box a slider's number sits in, which takes a click to type a value: {x, y, w, h}. */
    private int[] valueBox(Row r, Setting.Slider s, Font font) {
        if (inline(r.w)) {
            int vw = INLINE_VALUE - 6;
            return new int[]{r.x + r.w - vw, r.y + r.h / 2 - 7, vw, 14};
        }
        int w = Math.max(30, font.width(typing == s ? typed + "_" : s.display()) + 8);
        return new int[]{r.x + r.w - w + 4, r.y + 2, w, 14};
    }

    /** The id of the settings page that was open when the GUI last closed, or null. */
    public static String openModule() {
        return openModule;
    }

    @Override
    public void removed() {
        if (!embedded) scrolls.put(module.id(), scroll);
        super.removed();
    }

    /** Back to the browser, on purpose: the next open starts there. */
    private void back() {
        openModule = null;
        minecraft.setScreen(parent);
    }

    @Override
    public void onClose() {
        if (!embedded && transition.close()) {
            cancelInteractions();
            return;
        }
        finishClose();
    }

    private void finishClose() {
        if (closeScheduled) return;
        closeScheduled = true;
        super.onClose();
    }

    private final ThemeRow themeRow = new ThemeRow();

    // ── geometry ──────────────────────────────────────────────────────────────

    /** Only the standalone page moves the panel; an embedded one is a guest in the browser's. */
    private final MenuFrame frame = new MenuFrame();
    private int panelX() { return MenuFrame.x(width); }
    private int panelY() { return MenuFrame.y(height); }
    private int panelW() { return MenuFrame.w(width); }
    private int panelH() { return MenuFrame.h(height); }
    private int sidebarW() { return Math.min(156, Math.max(118, Math.round(panelW() * .23f))); }
    private int contentX() { return embedded ? embeddedX : panelX() + sidebarW() + Theme.SPLIT; }
    private int contentW() { return embedded ? embeddedW : panelW() - sidebarW() - Theme.SPLIT; }
    private int contentTop() { return embedded ? clipTop : panelY() + Theme.HEADER_H - 1; }
    private int contentBottom() { return embedded ? clipBottom : panelY() + panelH() - 3; }
    private int backY() { return panelY() + 46; }
    private int stateY() { return panelY() + 88; }
    private int keyRowY() { return stateY() + 28; }

    private void layout() {
        rows.clear();
        int x = contentX() + (embedded ? 12 : Theme.PAD + 4);
        int w = Math.max(40, contentW() - (embedded ? 24 : (Theme.PAD + 4) * 2));
        int start = embedded ? embeddedY + 2 : contentTop() + 10 - Math.round(shownScroll);
        int y = start;

        for (SettingsOutline.Entry entry : outline()) {
            Setting s = entry.setting();
            int h = s instanceof Setting.Section ? (embedded ? 20 : SECTION_ROW_H)
                    : s instanceof Setting.Note n ? noteH(n, w)
                    : s instanceof Setting.Binds b ? keys.height(b, w, settingsQuery)
                    : !(s instanceof Setting.Slider) || inline(w) ? (embedded ? 34 : ROW_H) : 46;
            if (FeatureCatalog.head(s) && y != start) y += HEAD_GAP;
            rows.add(new Row(s, entry.index(), entry.expanded(), entry.matching(), entry.children(), x, y, w, h));
            y += h + 3;
        }
        contentHeight = y - start + (embedded ? 4 : Theme.PAD);
    }

    /**
     * Which rows are showing. layout() runs several times a frame and this only changes on a
     * click, a keystroke or a search, so it is kept while nothing it depends on has moved.
     */
    private List<SettingsOutline.Entry> outline() {
        List<Setting> settings = module.settings();
        long now = System.currentTimeMillis();
        // The collapsed set is compared by value, not by hashCode: a Set<Integer>'s hash is
        // the sum of its members, so {1,4} and {2,3} collided.
        boolean stale = outline == null || settings != outlineSettings || settings.size() != outlineSize
                || !collapsed.equals(outlineCollapsed) || editing != outlineFocus
                || !settingsQuery.equals(outlineQuery)
                || (!settingsQuery.isEmpty() && now - outlineAt > 150);
        if (stale) {
            outline = SettingsOutline.visible(settings, settingsQuery, collapsed, editing);
            outlineSettings = settings;
            outlineSize = settings.size();
            outlineCollapsed = Set.copyOf(collapsed);
            outlineFocus = editing;
            outlineQuery = settingsQuery;
            outlineAt = now;
        }
        return outline;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (contentBottom() - contentTop()));
    }

    private Anim anim(String key) {
        return anims.computeIfAbsent(key, k -> new Anim());
    }

    /**
     * A control's animation, keyed by the setting object itself and a slot (0 the row,
     * 1 the control, 2 a second part, 3 a displayed value that glides).
     */
    private final Map<Object, Anim[]> slots = new IdentityHashMap<>();

    private Anim anim(Object key, int slot) {
        Anim[] a = slots.computeIfAbsent(key, k -> new Anim[4]);
        if (a[slot] == null) a[slot] = new Anim();
        return a[slot];
    }

    /** Where a slider's track runs. Shared by drawing and dragging so they cannot disagree. */
    private static int trackX(Row r) {
        return inline(r.w) ? r.x + r.w - INLINE_VALUE - INLINE_TRACK : r.x;
    }

    private static int trackW(Row r) {
        return inline(r.w) ? INLINE_TRACK - 8 : Math.max(1, r.w - 52);
    }

    private static int trackY(Row r) {
        return inline(r.w) ? r.y + r.h / 2 - TRACK_H / 2 : r.y + r.h - 12;
    }

    // ── the standalone page ───────────────────────────────────────────────────

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        if (transition.value() > .35f) super.extractBackground(g, mouseX, mouseY, partialTick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        if (transition.done() && !closeScheduled && minecraft != null) minecraft.execute(this::finishClose);
        shownScroll = scrollAnim.glide(scroll, Theme.GLIDE_MS);
        layout();
        int clamped = Math.max(0, Math.min(scroll, maxScroll()));
        if (clamped != scroll) scroll = clamped;

        Font font = this.font;
        Chrome.backdrop(g, width, height, transition.value());
        int px = panelX(), py = panelY();
        transition.begin(g, px + panelW() / 2f, py + panelH() / 2f);
        try {
            Chrome.panel(g, px, py, sidebarW(), panelH());
            Chrome.panel(g, contentX(), py, contentW(), panelH());

            // The sidebar: brand, a way back, the module's own switch and key, the theme.
            Chrome.mascot(g, px + 11, py + 13);
            Draw.textBold(g, font, Draw.fitBold(font, brand, sidebarW() - 48), px + 41, py + 12, Theme.text());
            Draw.text(g, font, "Settings", px + 41, py + 23, Theme.dim());
            Draw.gradient(g, px + 10, py + 36, sidebarW() - 20, 1, 0, Draw.alpha(Theme.line(), 0f), Theme.line(), false);
            drawBack(g, font, mouseX, mouseY);
            drawModuleState(g, font, mouseX, mouseY);
            themeRow.layout(px, py, panelH(), sidebarW());
            themeRow.draw(g, font, px, mouseX, mouseY);

            drawRows(g, font, mouseX, mouseY);

            // The header, last, so a scrolled row slides under it.
            int hx = contentX() + Theme.PAD + 4;
            int ty = py + (Theme.HEADER_H - Draw.titleHeight()) / 2;
            int tw = Draw.title(g, font, Draw.fitBold(font, module.title(), Math.round((contentW() - 120) / Draw.displayScale())), hx, ty, Theme.text());
            Draw.rect(g, hx + tw + 7, ty + 2, 1, Draw.titleHeight() - 3, Theme.line());
            Draw.text(g, font, module.category(), hx + tw + 14, ty + Draw.titleHeight() - 9, Theme.muted());
            Draw.rect(g, contentX() + 1, contentTop() - 1, contentW() - 2, 1, Theme.hair());
            Chrome.motif(g, contentX(), py, contentW(), Theme.RADIUS_LG);

            frame.draw(g, font, width, height, mouseX, mouseY);
            if (picker.open() && placePicker()) picker.draw(g, font, mouseX, mouseY);
            if (choices.open() && placeChoices()) choices.draw(g, font, mouseX, mouseY);
            tip.draw(g, font, mouseX, mouseY, width, height);
        } finally {
            transition.end(g);
        }
    }

    /**
     * Puts the picker under its row, or closes it if the row has scrolled away - a
     * picker floating over the header with nothing to belong to is worse than none.
     */
    private boolean placePicker() {
        for (Row r : rows) {
            if (r.setting != picker.setting()) continue;
            if (r.y + r.h < contentTop() || r.y > contentBottom()) break;
            int bottom = popupBottom(), top = popupTop();
            int y = r.y + r.h + 2;
            if (y + ColorPicker.H > bottom) y = r.y - ColorPicker.H - 2;
            y = Math.max(top, Math.min(y, Math.max(top, bottom - ColorPicker.H)));
            picker.layout(r.x, y - r.h - 2, r.w, r.h, popupLeft(), popupRight(),
                    Math.max(bottom, y + ColorPicker.H));
            return true;
        }
        picker.close();
        return false;
    }

    /** Puts the option list under its field, or closes it when the row has scrolled away. */
    private boolean placeChoices() {
        for (Row r : rows) {
            if (r.setting != choices.choice()) continue;
            if (r.y + r.h < contentTop() || r.y > contentBottom()) break;
            int w = choiceWidth(r, choices.choice()), fx = r.x + r.w - w, fy = r.y + r.h / 2 - FIELD_H / 2;
            choices.layout(font, fx, fy, w, FIELD_H, popupLeft(), popupRight(), popupTop(), popupBottom());
            return true;
        }
        choices.close();
        return false;
    }

    private int popupLeft() { return embedded ? overlayLeft : contentX() + 4; }
    private int popupRight() { return embedded ? overlayRight : contentX() + contentW() - 4; }
    private int popupTop() { return embedded ? overlayTop : contentTop(); }
    private int popupBottom() { return embedded ? overlayBottom : contentBottom(); }

    private boolean inPopupViewport(int x, int y) {
        return contains(popupLeft(), popupTop(), popupRight() - popupLeft(), popupBottom() - popupTop(), x, y);
    }

    private void drawBack(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int x = panelX() + 6, y = backY(), w = sidebarW() - 12, h = 19;
        boolean hovered = contains(x, y, w, h, mouseX, mouseY);
        float a = anim("back").to(hovered ? 1f : 0f, Theme.EASE_FAST);
        if (a > 0.01f) Draw.roundedRect(g, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .55f * a));
        int color = Draw.lerp(Theme.muted(), Theme.text(), a);
        // The arrow leans the way the button goes.
        MenuIcons.arrow(g, x + 8 - Math.round(2f * a), y + 4, MenuIcons.Arrow.LEFT, color);
        Draw.text(g, font, parent instanceof CloverScreen ? "All features" : "Back", x + 26, y + 6, color);
    }

    /**
     * The module's own on/off switch and key, in the sidebar. A settings page for something
     * that is switched off elsewhere is a page you have to leave to act on.
     */
    private void drawModuleState(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int x = panelX() + 6, y = stateY(), w = sidebarW() - 12;
        Chrome.sectionLabel(g, font, module.group() ? "GROUP" : "MODULE", x + 6, y - 14);

        if (module.group() || !module.implemented()) {
            Draw.box(g, x, y, w, 22, Theme.RADIUS_SM, Draw.alpha(Theme.input(), .8f), Theme.border());
            Draw.text(g, font, Draw.fit(font, module.group() ? "Set each option" : "Not implemented", w - 12),
                    x + 7, y + 7, module.group() ? Theme.muted() : Theme.dim());
            return;
        }
        boolean on = module.isEnabled();
        boolean hovered = contains(x, y, w, 22, mouseX, mouseY);
        Anim hoverAnim = anim("state");
        float a = hoverAnim.to(hovered ? 1f : 0f, Theme.EASE_FAST);
        float t = anim("state:on").to(on ? 1f : 0f, Theme.EASE_FAST);
        Draw.roundedRect(g, x, y, w, 22, Theme.RADIUS_SM, Draw.lerp(Draw.alpha(Theme.input(), .8f), Theme.hover(), a));
        if (t > .01f) Draw.gradient(g, x, y, w, 22, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .12f * t), Draw.alpha(Theme.accent2(), .04f * t), false);
        Draw.roundedRing(g, x, y, w, 22, Theme.RADIUS_SM, Draw.lerp(Theme.border(), Draw.alpha(Theme.accent(), .6f), t));
        Draw.text(g, font, on ? "Enabled" : "Disabled", x + 7, y + 7 + Btn.nudge(a), on ? Theme.text() : Theme.muted());
        Draw.toggle(g, x + w - 26, y + 6, t, a);

        Draw.text(g, font, "Key", x + 7, keyRowY() + 4, Theme.muted());
        drawChip(g, font, Keybinds.moduleId(module), x + w - CHIP_W, keyRowY(), mouseX, mouseY);
    }

    // ── the rows ──────────────────────────────────────────────────────────────

    private void drawRows(GuiGraphicsExtractor g, Font font, int mouseX, int mouseY) {
        int top = contentTop(), bottom = contentBottom();

        if (rows.isEmpty()) {
            Draw.textCentered(g, font, "This module has nothing to configure.",
                    contentX() + contentW() / 2, top + 50, Theme.dim());
            return;
        }

        // Clip the content, not whole rows: a control must not vanish before its visible
        // part has scrolled out of the viewport.
        g.enableScissor(contentX(), top, contentX() + contentW(), bottom);
        try {
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (r.y + r.h <= top || r.y >= bottom) continue;
                if (g != null) g.nextStratum();
                Row next = i + 1 < rows.size() ? rows.get(i + 1) : null;
                drawRow(g, font, r, next, mouseX, mouseY);
            }
        } finally {
            g.disableScissor();
        }
    }

    private void drawRow(GuiGraphicsExtractor g, Font font, Row r, Row next, int mouseX, int mouseY) {
        if (r.setting instanceof Setting.Section sec) {
            int ty = r.y + (r.h - 8) / 2;
            boolean hot = contains(r.x - 6, r.y, r.w + 12, r.h, mouseX, mouseY);
            float hv = anim(sec, 0).to(hot ? 1f : 0f, Theme.EASE_FAST);
            int color = r.matching ? Theme.accent() : Draw.lerp(Theme.label(), Theme.text(), hv);
            float open = anim(sec, 1).to(r.expanded ? 1f : 0f, Theme.EASE_FAST);
            MenuIcons.arrow(g, r.x - 2, ty - 2, MenuIcons.Arrow.RIGHT, color, 1 - open);
            MenuIcons.arrow(g, r.x - 2, ty - 2, MenuIcons.Arrow.DOWN, color, open);
            String label = Draw.fitBold(font, sec.label(), r.w - 40);
            Draw.textBold(g, font, label, r.x + 14, ty, color);
            int after = r.x + 14 + Draw.boldWidth(font, label) + 6;
            if (!r.expanded && r.children > 0) {
                after += Chrome.pill(g, font, Integer.toString(r.children), after, ty - 2, Theme.muted(), Draw.alpha(Theme.hover(), .7f)) + 6;
            }
            if (after < r.x + r.w) Draw.gradient(g, after, ty + 4, r.x + r.w - after, 1, 0, Theme.line(), Draw.alpha(Theme.line(), 0f), false);
            return;
        }
        if (r.setting instanceof Setting.Note n) {
            // A callout: a heading and its paragraph on a breath of accent, with an edge.
            Draw.roundedRect(g, r.x - 4, r.y + 2, r.w + 8, r.h - 4, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .06f));
            Draw.gradient(g, r.x - 4, r.y + 4, 2, r.h - 8, 1, Theme.accent(), Theme.accent2(), true);
            Draw.textBold(g, font, Draw.fitBold(font, n.label(), r.w - 8), r.x + 4, r.y + 8, Theme.text());
            int ly = r.y + 20;
            for (String line : noteLines(n, r.w)) {
                Draw.text(g, font, line, r.x + 4, ly, Theme.muted());
                ly += 10;
            }
            return;
        }

        if (r.setting instanceof Setting.Binds b) {
            keys.draw(g, font, b, r.x, r.y, r.w, binding, settingsQuery, contentTop(), contentBottom(), mouseX, mouseY);
            return;
        }

        if (FeatureCatalog.head(r.setting) && r != rows.getFirst())
            Draw.rect(g, r.x - 6, r.y - HEAD_GAP / 2 - 3, r.w + 12, 1, Theme.line());
        boolean hovered = contains(r.x - 6, r.y, r.w + 12, r.h, mouseX, mouseY);
        float h = anim(r.setting, 0).to(hovered ? 1f : 0f, Theme.EASE_FAST);
        if (h > .01f) Draw.roundedRect(g, r.x - 6, r.y, r.w + 12, r.h, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .42f * h));
        // A hairline to the next control; none above a heading, which brings its own.
        if (next != null && !(next.setting instanceof Setting.Section) && !(next.setting instanceof Setting.Note)
                && !FeatureCatalog.head(next.setting) && h < .5f)
            Draw.rect(g, r.x, r.y + r.h + 1, r.w, 1, Draw.alpha(Theme.hair(), .9f));

        if (r.setting instanceof Setting.Command c) {
            drawCommand(g, font, r, c, mouseX, mouseY);
            return;
        }

        int textWidth = Math.max(20, r.w - controlWidth(r) - 12);
        boolean twoLines = !r.setting.description().isBlank();
        int labelY = twoLines ? r.y + r.h / 2 - 10 : r.y + r.h / 2 - 4;
        if (r.setting instanceof Setting.Slider && !inline(r.w)) labelY = r.y + 6;
        Draw.text(g, font, Draw.fit(font, r.setting.label(), textWidth), r.x, labelY,
                r.matching ? Theme.accent() : Theme.text());
        if (twoLines && !(r.setting instanceof Setting.Slider && !inline(r.w))) {
            String d = r.setting.description();
            String shown = Draw.fit(font, d, textWidth);
            Draw.text(g, font, shown, r.x, labelY + 12, Theme.muted());
            if (hovered && !shown.equals(d)) tip.offer(r.setting, d);
        }

        switch (r.setting) {
            case Setting.Toggle t -> {
                float on = anim(t, 1).to(t.get().getAsBoolean() ? 1f : 0f, Theme.EASE_FAST);
                Draw.toggle(g, r.x + r.w - Draw.TOGGLE_W, r.y + r.h / 2 - Draw.TOGGLE_H / 2, on, h);
            }
            case Setting.Slider s -> drawSlider(g, font, r, s, mouseX, mouseY);
            case Setting.Choice c -> drawChoice(g, font, r, c, mouseX, mouseY);
            case Setting.Text t -> {
                String value = t.get().get();
                int w = valueWidth(r, value.isBlank() ? "Edit" : value, 22), x = r.x + r.w - w, y = r.y + r.h / 2 - FIELD_H / 2;
                float a = anim(t, 1).to(contains(x, y, w, FIELD_H, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
                field(g, x, y, w, a, false);
                Draw.text(g, font, Draw.fit(font, value.isBlank() ? "Edit" : value, w - 14), x + 7, y + 5,
                        value.isBlank() ? Theme.dim() : Theme.text());
            }
            case Setting.Color c -> drawSwatch(g, font, r, c, mouseX, mouseY);
            case Setting.Action act -> {
                String v = act.button();
                int w = valueWidth(r, v, 22), cx = r.x + r.w - w;
                Anim an = anim(act, 1);
                an.to(contains(cx, r.y + r.h / 2 - FIELD_H / 2, w, FIELD_H, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
                Chrome.button(g, font, an, cx, r.y + r.h / 2 - FIELD_H / 2, w, FIELD_H, v, true);
            }
            case Setting.KeyAction act -> drawKeyAction(g, font, r, act, mouseX, mouseY);
            default -> { }
        }
    }

    /** A recessed field: the base of every dropdown, text value and colour. */
    private static void field(GuiGraphicsExtractor g, int x, int y, int w, float hover, boolean focus) {
        Draw.roundedRect(g, x, y, w, FIELD_H, Theme.RADIUS_SM, Draw.lerp(Theme.input(), Theme.raised(), .5f * hover));
        Draw.roundedRing(g, x, y, w, FIELD_H, Theme.RADIUS_SM,
                Draw.lerp(Draw.lerp(Theme.border(), Theme.borderHot(), hover), Theme.accent(), focus ? 1f : 0f));
        if (focus) Draw.glow(g, x, y, w, FIELD_H, Theme.RADIUS_SM, Theme.accent(), .6f);
    }

    private int choiceWidth(Row r, Setting.Choice c) {
        String v = c.get().get();
        return valueWidth(r, v, 30 + (isPalette(v) ? 13 : 0));
    }

    private static boolean isPalette(String name) {
        for (Palette p : Theme.palettes()) if (p.name().equals(name)) return true;
        return false;
    }

    /** A dropdown field: the value, a chevron that turns over while the list is open. */
    private void drawChoice(GuiGraphicsExtractor g, Font font, Row r, Setting.Choice c, int mouseX, int mouseY) {
        String v = c.get().get();
        int w = choiceWidth(r, c), x = r.x + r.w - w, y = r.y + r.h / 2 - FIELD_H / 2;
        boolean open = choices.choice() == c;
        float a = anim(c, 1).to(open || contains(x, y, w, FIELD_H, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
        field(g, x, y, w, a, open);
        int tx = x + 7;
        for (Palette p : Theme.palettes()) if (p.name().equals(v)) {
            Draw.gradient(g, tx, y + 5, 8, 8, 4, p.accentColor(), p.accent2Color(), true);
            tx += 13;
        }
        Draw.text(g, font, Draw.fit(font, v, x + w - 18 - tx), tx, y + 5, Draw.lerp(Theme.muted(), Theme.text(), Math.max(a, .6f)));
        Draw.chevron(g, x + w - 10, y + FIELD_H / 2 - 1, open ? Theme.accent() : Theme.muted(), open ? choices.progress() : 0f);
    }

    /** A swatch field with the colour itself and its hex beside it. Chroma shows as the moving colour. */
    private void drawSwatch(GuiGraphicsExtractor g, Font font, Row r, Setting.Color c, int mouseX, int mouseY) {
        int v = c.get().getAsInt();
        String text = v == Setting.Color.CHROMA ? "Chroma" : Setting.Color.hex(v);
        int w = valueWidth(r, text, 34);
        int cx = r.x + r.w - w, cy = r.y + r.h / 2 - FIELD_H / 2;
        boolean open = picker.setting() == c;
        float a = anim(c, 1).to(open || contains(cx, cy, w, FIELD_H, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
        field(g, cx, cy, w, a, open);
        Draw.roundedRect(g, cx + 5, cy + 4, 14, 10, 3, Setting.Color.live(v));
        Draw.roundedRing(g, cx + 5, cy + 4, 14, 10, 3, Draw.alpha(Theme.text(), .18f));
        Draw.text(g, font, Draw.fit(font, text, Math.max(10, w - 30)), cx + 24, cy + 5,
                Draw.lerp(Theme.muted(), Theme.text(), Math.max(a, .5f)));
    }

    private int valueWidth(Row row, String text, int padding) {
        return Math.min(font.width(text) + padding, Math.max(46, row.w / 2));
    }

    private int actionWidth(Row row, Setting.KeyAction action) {
        return Math.min(font.width(action.button()) + 20, Math.max(38, row.w / 2 - CHIP_W - 8));
    }

    private int controlWidth(Row row) {
        return switch (row.setting) {
            case Setting.Toggle ignored -> Draw.TOGGLE_W + 6;
            case Setting.Slider ignored -> inline(row.w) ? INLINE_TRACK + INLINE_VALUE : 0;
            case Setting.Choice choice -> choiceWidth(row, choice);
            case Setting.Color color -> valueWidth(row, Setting.Color.hex(color.get().getAsInt()), 34);
            case Setting.Action action -> valueWidth(row, action.button(), 22);
            case Setting.Text text -> valueWidth(row, text.get().get().isBlank() ? "Edit" : text.get().get(), 22);
            case Setting.KeyAction action -> actionWidth(row, action) + CHIP_W + 8;
            default -> 0;
        };
    }

    /**
     * Track, filled portion, knob and value. The fill runs the accent into its partner and
     * glides to a new value rather than jumping, so a click on the track is seen travelling.
     * While held, the value rides above the knob in a bubble, where the eye already is.
     */
    private void drawSlider(GuiGraphicsExtractor g, Font font, Row r, Setting.Slider s,
                            int mouseX, int mouseY) {
        int tx = trackX(r), tw = trackW(r), ty = trackY(r);
        boolean held = dragging == s;
        float f = held ? (float) s.fraction() : anim(s, 3).to((float) s.fraction(), 22f);
        if (held) anim(s, 3).set((float) s.fraction());
        int fill = Math.round(tw * f);

        boolean over = contains(tx - 4, ty - 8, tw + 8, 16, mouseX, mouseY);
        float a = anim(s, 1).to(over || held ? 1f : 0f, Theme.EASE_FAST);

        Draw.roundedRect(g, tx, ty, tw, TRACK_H, TRACK_H / 2, Theme.input());
        Draw.roundedRing(g, tx, ty, tw, TRACK_H, TRACK_H / 2, Draw.alpha(Theme.line(), .8f));
        if (fill > 0) Draw.gradient(g, tx, ty, Math.max(TRACK_H, fill), TRACK_H, TRACK_H / 2, Theme.accent(), Theme.accent2(), false);

        int size = KNOB + Math.round(2 * a);
        int kx = tx + fill - size / 2;
        int ky = ty + TRACK_H / 2 - size / 2;
        if (a > .01f) Draw.roundedRect(g, kx - 3, ky - 3, size + 6, size + 6, (size + 6) / 2, Draw.alpha(Theme.accent(), .16f * a));
        Draw.roundedRect(g, kx, ky + 1, size, size, size / 2, Draw.alpha(Theme.shadow(), .5f));
        Draw.roundedRect(g, kx, ky, size, size, size / 2, Theme.text());
        Draw.roundedRect(g, kx + 2, ky + 2, size - 4, size - 4, (size - 4) / 2, Draw.lerp(Theme.accent(), Theme.accent2(), f));

        String value = s.display();
        int[] vb = valueBox(r, s, font);
        boolean overValue = contains(vb[0], vb[1], vb[2], vb[3], mouseX, mouseY);
        if (typing == s) {
            // Typing: the box lights in the accent with a caret after what has been typed.
            Draw.roundedRect(g, vb[0], vb[1], vb[2], vb[3], Theme.RADIUS_SM, Theme.input());
            Draw.roundedRing(g, vb[0], vb[1], vb[2], vb[3], Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .9f));
            String shown = font.plainSubstrByWidth(typed, vb[2] - 10);
            int tx2 = vb[0] + vb[2] / 2 - (font.width(shown) + 2) / 2;
            Draw.text(g, font, shown, tx2, vb[1] + 3, Theme.text());
            if ((System.currentTimeMillis() / 500) % 2 == 0) Draw.rect(g, tx2 + font.width(shown) + 1, vb[1] + 2, 1, 10, Theme.accent());
        } else if (inline(r.w)) {
            int vw = vb[2], vx = vb[0], vy = vb[1];
            Draw.roundedRect(g, vx, vy, vw, 14, Theme.RADIUS_SM, Draw.lerp(Theme.input(), Theme.raised(), .5f * a));
            if (overValue) Draw.roundedRing(g, vx, vy, vw, 14, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .5f));
            Draw.textCentered(g, font, Draw.fit(font, value, vw - 4), vx + vw / 2, vy + 3, Draw.lerp(Theme.muted(), Theme.text(), a));
        } else {
            if (overValue) Draw.roundedRing(g, vb[0], vb[1], vb[2], vb[3], Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .5f));
            Draw.textRight(g, font, value, r.x + r.w, r.y + 6, Draw.lerp(Theme.muted(), Theme.text(), a));
        }
        if (overValue && typing != s) tip.offer(s, "Click to type a value");
        if (held) {
            int bw = font.width(value) + 10, bx = Math.max(tx - 4, Math.min(kx + size / 2 - bw / 2, tx + tw + 4 - bw)), by = ky - 17;
            g.nextStratum();
            Draw.shadow(g, bx, by, bw, 13, 3, .6f);
            Draw.box(g, bx, by, bw, 13, 3, Theme.surface(), Draw.alpha(Theme.accent(), .7f));
            Draw.textCentered(g, font, value, bx + bw / 2, by + 3, Theme.text());
        }
    }

    /** The module's key chip. Modules only - a key per setting was clutter. */
    private static final int CHIP_W = Keybinds.CHIP_W;
    private static final int CHIP_H = Keybinds.CHIP_H;

    private void drawChip(GuiGraphicsExtractor g, Font font, String id, int x, int y,
                          int mouseX, int mouseY) {
        boolean listening = id.equals(binding);
        boolean hovered = contains(x, y, CHIP_W, CHIP_H, mouseX, mouseY);
        // By equality, not identity: an id is not promised to be the same String object each frame.
        Anim an = anim(id);
        float a = an.to(hovered || listening ? 1f : 0f, Theme.EASE_FAST);
        Keybinds.chip(g, font, id, x, y, a, an.rising(), listening, false);
        if (hovered && !listening) tip.offer(id, "Click to bind, right-click to clear");
    }

    private final Draw.Caret caret = new Draw.Caret();

    // A command row: [ /command field ..................... ] [ key ] [ x ]
    private static final int REMOVE_W = 18;

    private static int cmdFieldW(Row r) {
        return r.w - CHIP_W - REMOVE_W - 16;
    }

    private void drawCommand(GuiGraphicsExtractor g, Font font, Row r, Setting.Command c, int mouseX, int mouseY) {
        int fy = r.y + r.h / 2 - FIELD_H / 2, fw = cmdFieldW(r);
        boolean focus = editing == c;
        boolean over = contains(r.x, fy, fw, FIELD_H, mouseX, mouseY);
        float a = anim(c, 1).to(focus || over ? 1f : 0f, Theme.EASE_FAST);
        field(g, r.x, fy, fw, a, focus);
        String text = c.command();
        boolean empty = text.isEmpty();
        int cursor = focus ? commandInput.getCursorPos() : text.length();
        int start = 0;
        while (start < cursor && font.width(text.substring(start, cursor)) > fw - 15)
            start = text.offsetByCodePoints(start, 1);
        String shown = font.plainSubstrByWidth(empty && !focus ? "type a command, /warp end"
                : text.substring(start), fw - 14);
        if (focus && commandInput.isSelecting()) {
            int from = Math.clamp(Math.min(cursor, commandInput.getSelectionPos()) - start, 0, shown.length());
            int to = Math.clamp(Math.max(cursor, commandInput.getSelectionPos()) - start, 0, shown.length());
            int left = r.x + 7 + font.width(shown.substring(0, from));
            int right = r.x + 7 + font.width(shown.substring(0, to));
            Draw.rect(g, left, fy + 4, right - left, 11, Draw.alpha(Theme.accent(), .35f));
        }
        Draw.text(g, font, shown, r.x + 7, fy + 5, empty && !focus ? Theme.dim() : Theme.text());
        if (focus && caret.on(text, cursor)) {
            int at = r.x + 7 + font.width(text.substring(start, cursor));
            Draw.rect(g, at, fy + 4, 1, 10, Theme.accent());
        }

        drawChip(g, font, c.id(), r.x + fw + 8, r.y + r.h / 2 - CHIP_H / 2, mouseX, mouseY);

        int xx = r.x + r.w - REMOVE_W;
        boolean overX = contains(xx, fy, REMOVE_W, FIELD_H, mouseX, mouseY);
        float ax = anim(c, 2).to(overX ? 1f : 0f, Theme.EASE_FAST);
        if (ax > .01f) Draw.roundedRect(g, xx, fy, REMOVE_W, FIELD_H, Theme.RADIUS_SM, Draw.alpha(Theme.neg(), .15f * ax));
        Draw.cross(g, xx + REMOVE_W / 2, fy + FIELD_H / 2, Draw.lerp(Theme.dim(), Theme.neg(), ax));
        if (overX) tip.offer(c, "Remove this command");
    }

    // A keyed action row: label/description on the left, [ run ] [ key ] on the right.
    private void drawKeyAction(GuiGraphicsExtractor g, Font font, Row r, Setting.KeyAction a, int mouseX, int mouseY) {
        int bw = actionWidth(r, a);
        int by = r.y + r.h / 2 - FIELD_H / 2;
        int bx = r.x + r.w - CHIP_W - 8 - bw;
        Anim an = anim(a, 1);
        an.to(contains(bx, by, bw, FIELD_H, mouseX, mouseY) ? 1f : 0f, Theme.EASE_FAST);
        Chrome.button(g, font, an, bx, by, bw, FIELD_H, a.button(), false);
        drawChip(g, font, a.id(), r.x + r.w - CHIP_W, r.y + r.h / 2 - CHIP_H / 2, mouseX, mouseY);
    }

    // ── input ─────────────────────────────────────────────────────────────────

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (!embedded && transition.closing()) return true;
        // A chip waiting for a key takes a mouse button too - anything but left and
        // right, which are clicking and clearing. Side buttons are the usual ask.
        if (binding != null && event.button() >= 2) {
            Keybinds.set(binding, Keybinds.mouse(event.button()));
            binding = null;
            return true;
        }
        int mx = (int) event.x(), my = (int) event.y();
        layout();

        // The option list is on top of everything, so it sees the click first; a click
        // outside it closes it and is used up, the way any menu dismisses.
        Setting.Choice wasChoosing = choices.choice();
        if (choices.open() && placeChoices()) {
            if ((!embedded || inPopupViewport(mx, my)) && choices.click(mx, my)) return true;
            choices.close();
            // Inside this page the dismissing click is spent, so it cannot also flip whatever
            // was under the list. Outside it (another card in the menu) it goes on as normal.
            if (!embedded || inPopupViewport(mx, my)) return true;
        }

        if (!embedded && event.button() == 0
                && frame.press(mx, my, doubleClick, width, height, MenuFrame.HEADER_GRAB)) {
            editing = null;
            picker.close();
            return true;
        }
        editing = null;                           // a click anywhere ends typing; the row re-focuses itself if hit
        Setting.Slider wasTyping = typing;
        commitTyping();

        // The picker is on top, so it sees the click first; one outside it closes it,
        // and the swatch that opened it is remembered so the same click does not reopen.
        Setting.Color wasPicking = picker.setting();
        if (picker.open() && placePicker()
                && (!embedded || inPopupViewport(mx, my))
                && picker.click(mx, my)) return true;
        picker.close();

        if (!embedded && themeRow.click(mx, my)) return true;

        if (!embedded && contains(panelX() + 6, backY(), sidebarW() - 12, 19, mx, my)) {
            back();
            return true;
        }

        if (!embedded && module.togglable()) {
            int sx = panelX() + 6, sw = sidebarW() - 12;
            if (contains(sx + sw - CHIP_W, keyRowY(), CHIP_W, CHIP_H, mx, my)) {
                return listen(Keybinds.moduleId(module), event);
            }
            if (contains(sx, stateY(), sw, 22, mx, my)) {
                module.toggle();
                UiSounds.toggled(module.isEnabled());
                return true;
            }
        }

        if (!contains(contentX(), contentTop(), contentW(), contentBottom() - contentTop(), mx, my)) {
            return embedded ? false : super.mouseClicked(event, doubleClick);
        }
        for (Row r : rows) {
            if (r.y + r.h <= contentTop() || r.y >= contentBottom()) continue;
            if (!contains(r.x - 6, r.y, r.w + 12, r.h, mx, my)) continue;
            if (r.setting instanceof Setting.Note) return true;
            if (r.setting instanceof Setting.Binds b) {
                String key = keys.click(b, r.x, r.y, r.w, settingsQuery, mx, my);
                return key == null || listen(key, event);
            }
            if (r.setting instanceof Setting.Section) {
                if (!collapsed.add(r.index)) collapsed.remove(r.index);
                sectionViews.put(module.id(), Set.copyOf(collapsed));
                cancelInteractions();
                return true;
            }
            if (r.setting instanceof Setting.Command c) {
                int fy = r.y + r.h / 2 - FIELD_H / 2, fw = cmdFieldW(r);
                if (contains(r.x, fy, fw, FIELD_H, mx, my)) {
                    focusCommand(c);
                } else if (contains(r.x + fw + 8, r.y + r.h / 2 - CHIP_H / 2, CHIP_W, CHIP_H, mx, my)) {
                    editing = null;
                    return listen(c.id(), event);
                } else if (contains(r.x + r.w - REMOVE_W, fy, REMOVE_W, FIELD_H, mx, my)) {
                    if (editing == c) editing = null;
                    c.remove().run();
                }
                return true;
            }

            if (r.setting instanceof Setting.Toggle t) {
                t.set().accept(!t.get().getAsBoolean());
                UiSounds.toggled(t.get().getAsBoolean());
                return true;
            }
            if (r.setting instanceof Setting.Slider s) {
                // The number's box takes typing: a click there types a value instead of dragging.
                int[] vb = valueBox(r, s, font);
                if (contains(vb[0], vb[1], vb[2], vb[3], mx, my)) {
                    if (wasTyping != s) {
                        typing = s;
                        String v = s.display();
                        typed = s.unit() == null || s.unit().isBlank() || !v.endsWith(s.unit()) ? v : v.substring(0, v.length() - s.unit().length());
                    }
                    return true;
                }
                // On the track only when it sits beside the label: a click on the words
                // must not throw the value to the far left.
                if (inline(r.w) && mx < trackX(r) - 6) return true;
                dragging = s;
                applyDrag(r, s, mx);
                return true;
            }
            if (r.setting instanceof Setting.Choice c) {
                // Right-click still steps back through the options, for anyone who cycled.
                if (event.button() == 1) c.next(-1);
                else if (wasChoosing != c) choices.open(c);
                return true;
            }
            if (r.setting instanceof Setting.Text t) {
                minecraft.setScreen(new TextSettingScreen(minecraft.screen, t));
                return true;
            }
            if (r.setting instanceof Setting.Color c) {
                if (wasPicking != c) picker.open(c);
                return true;
            }
            if (r.setting instanceof Setting.KeyAction a) {
                int bw = actionWidth(r, a);
                int by2 = r.y + r.h / 2 - FIELD_H / 2;
                int bx2 = r.x + r.w - CHIP_W - 8 - bw;
                if (contains(r.x + r.w - CHIP_W, r.y + r.h / 2 - CHIP_H / 2, CHIP_W, CHIP_H, mx, my)) {
                    return listen(a.id(), event);
                }
                if (contains(bx2, by2, bw, FIELD_H, mx, my)) a.run().run();
                return true;
            }
            if (r.setting instanceof Setting.Action a) {
                List<Setting> before = List.copyOf(module.settings());
                a.run().run();
                for (Setting setting : module.settings())
                    if (setting instanceof Setting.Command command && !before.contains(setting)) focusCommand(command);
                return true;
            }
        }
        return embedded ? false : super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!embedded && frame.drag((int) event.x(), (int) event.y(), width, height)) return true;
        if (picker.drag((int) event.x(), (int) event.y())) return true;
        if (dragging != null) {
            layout();
            for (Row r : rows) {
                if (r.setting == dragging) {
                    applyDrag(r, dragging, (int) event.x());
                    return true;
                }
            }
        }
        return embedded ? false : super.mouseDragged(event, dx, dy);
    }

    @Override
    public void onFilesDrop(java.util.List<java.nio.file.Path> files) { com.clover.hud.Gifs.add(files, null); }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        if (!embedded && frame.release()) return true;
        boolean wasDragging = dragging != null || picker.open();
        dragging = null;
        picker.release();
        return embedded ? wasDragging : super.mouseReleased(event);
    }

    private void applyDrag(Row r, Setting.Slider s, int mx) {
        int tx = trackX(r), tw = trackW(r);
        double f = tw <= 0 ? 0 : (mx - tx) / (double) tw;
        f = Math.max(0, Math.min(1, f));
        s.set().accept(s.clamp(s.min() + f * (s.max() - s.min())));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (embedded) return false;
        if (popupScrolled(mouseX, mouseY, scrollY)) return true;
        scroll = Math.max(0, Math.min(scroll + (int) (-scrollY * 28), maxScroll()));
        return true;
    }

    /**
     * Start waiting for a key for {@code id} - or, on a right-click, unbind it. Unbinding is
     * on the right button because every launcher already puts it there.
     */
    private boolean listen(String id, MouseButtonEvent event) {
        if (event.button() == 1) {
            Keybinds.clear(id);
            binding = null;
        } else {
            binding = id.equals(binding) ? null : id;
        }
        return true;
    }

    @Override
    public boolean charTyped(net.minecraft.client.input.CharacterEvent event) {
        if (suppressCharacter) { suppressCharacter = false; return true; }
        if (binding != null) return true;
        if (picker.typing()) {
            for (char ch : event.codepointAsString().toCharArray()) picker.charTyped(ch);
            return true;
        }
        if (editing != null) {
            commandInput.charTyped(event);
            return true;
        }
        if (typing != null) {
            for (char ch : event.codepointAsString().toCharArray())
                if ((Character.isDigit(ch) || ch == '.' || ch == ',' || ch == '-') && typed.length() < 10) typed += ch;
            return true;
        }
        return embedded ? false : super.charTyped(event);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!embedded && transition.closing()) return true;
        if (event.key() == 256 && choices.open()) { choices.close(); return true; }
        if (picker.keyPressed(event.key())) return true;
        if (event.key() == 256 && picker.open()) { picker.close(); return true; }
        if (typing != null) {
            int k = event.key();
            if (k == 257 || k == 335) commitTyping();                               // enter, numpad enter
            else if (k == 256) typing = null;                                       // escape leaves the value alone
            else if (k == 259 && !typed.isEmpty()) typed = typed.substring(0, typed.length() - 1);   // backspace
            return true;
        }
        if (editing != null) {
            if (event.key() == 257 || event.key() == 256 || event.key() == 335) {   // enter, escape, numpad enter
                editing = null;
            } else commandInput.keyPressed(event);
            return true;
        }
        if (binding != null) {
            // Escape clears the binding, so a chip armed by accident has a way out; anything
            // else, including a modifier on its own, binds.
            if (event.key() == 256) Keybinds.clear(binding);
            else Keybinds.set(binding, event.key());
            binding = null;
            suppressCharacter = true;
            return true;
        }
        if (embedded) return false;
        if (event.key() == 256) {                 // escape goes back, not out
            back();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean contains(int x, int y, int w, int h, int px, int py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }
}
