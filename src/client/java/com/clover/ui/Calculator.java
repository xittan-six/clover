package com.clover.ui;

import com.clover.hud.Toast;
import com.clover.qol.Calc;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * A scientific calculator beside the inventory, opened by a small button at the bottom left of
 * the screen. While it is up the keyboard is its own; Escape puts it away and the keys back.
 */
public final class Calculator {
    private Calculator() { }

    public static final String ID = "inventory.calculator";
    private static final int COLS = 5, KEY_W = 25, KEY_H = 16, GAP = 3, PAD = 7, HEAD = 18, SCREEN_H = 50;
    private static final int W = PAD * 2 + COLS * KEY_W + (COLS - 1) * GAP, H = HEAD + SCREEN_H + 5 + 7 * (KEY_H + GAP) - GAP + PAD;
    private static final int BUTTON = 18, LONGEST = 160, REMEMBERED = 20;
    private static final String DEG = "Degrees", RAD = "Radians";

    /** What each key says and types. Two of each where the Inv key changes it. */
    private record Key(String label, String types, String invLabel, String invTypes) {
        Key(String label, String types) { this(label, types, label, types); }
        Key(String label) { this(label, label); }
    }

    private static final Key ANGLE = new Key("DEG"), INV = new Key("Inv"), DEL = new Key("Del"), CLEAR = new Key("C"), EQUALS = new Key("=");
    private static final Key[] KEYS = {
            ANGLE, INV, new Key("("), new Key(")"), DEL,
            new Key("sin", "sin(", "asin", "asin("), new Key("cos", "cos(", "acos", "acos("), new Key("tan", "tan(", "atan", "atan("),
            new Key("ln", "ln(", "e^x", "e^("), new Key("log", "log(", "10^x", "10^("),
            new Key("x²", "²", "x³", "³"), new Key("√", "√(", "cbrt", "cbrt("), new Key("x^y", "^", "1/x", "^-1"), new Key("x!", "!", "abs", "abs("), new Key("%"),
            new Key("π"), new Key("7"), new Key("8"), new Key("9"), new Key("÷"),
            new Key("e"), new Key("4"), new Key("5"), new Key("6"), new Key("×"),
            new Key("Ans"), new Key("1"), new Key("2"), new Key("3"), new Key("-"),
            CLEAR, new Key("0"), new Key("."), EQUALS, new Key("+")};

    private static boolean enabled = true, commas = true, open, inverse;
    private static final String CORNER = "Screen corner", UNDER = "Under the inventory";
    private static String place = CORNER, angles = DEG, typed = "", problem = "";
    private static double ans;
    /** The answer is in the field: a number starts over, an operator goes on from it. */
    private static boolean answered;
    private record Done(String sum, String answer) { }
    private static final List<Done> done = new ArrayList<>();
    private static int recalled;

    private static EditBox field;
    /** How far it was dragged from its own place. */
    private static int movedX, movedY;
    private static boolean pressed, dragging;
    private static double grabX, grabY;
    private static final Anim[] hover = new Anim[KEYS.length];
    private static final Anim buttonHover = new Anim(), closeHover = new Anim();
    private static final Chrome.Tip tip = new Chrome.Tip();
    static { for (int i = 0; i < hover.length; i++) hover[i] = new Anim(); }

    public static Module module() {
        return new Module(ID, "Calculator", "A scientific calculator in your inventory.", "Inventory",
                () -> enabled, v -> { enabled = v; if (!v) close(); }, List.of(
                new Setting.Note("How to use it", () -> "Open your inventory and click the small button at the bottom left, then type or click. An x is a times sign. "
                        + "Enter gives the answer, C clears, the up arrow brings back earlier sums, Escape puts it away. Prices like 12.5m and 40k work."),
                new Setting.Choice("Button place", "The bottom left of the screen, or right under the inventory.", List.of(CORNER, UNDER), () -> place, v -> place = v),
                new Setting.Choice("Angles", "What sin, cos and tan count in.", List.of(DEG, RAD), () -> angles, v -> angles = v),
                new Setting.Toggle("Commas in answers", "1,250,000 rather than 1250000.", () -> commas, v -> commas = v),
                new Setting.Action("Put it back", "If you dragged the calculator somewhere awkward.", "Reset", () -> movedX = movedY = 0)));
    }

    public static void init() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen) && !(screen instanceof CreativeModeInventoryScreen)) return;
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) screen;
            pressed = dragging = false;
            ScreenEvents.afterExtract(screen).register((x, g, mx, my, delta) -> { if (enabled) draw(s, g, mx, my, delta); });
            ScreenMouseEvents.allowMouseClick(screen).register((x, click) -> !(pressed = enabled && click(s, click.x(), click.y(), click.button())));
            ScreenMouseEvents.allowMouseDrag(screen).register((x, click, dx, dy) -> {
                if (dragging) {
                    movedX = (int) Math.round(click.x() - grabX);
                    movedY = (int) Math.round(click.y() - grabY);
                }
                return !pressed;
            });
            // The inventory drops the item on the mouse when it hears a release outside itself.
            ScreenMouseEvents.allowMouseRelease(screen).register((x, click) -> {
                boolean ours = pressed;
                pressed = dragging = false;
                return !ours;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((x, mx, my, sx, sy) -> !(open && over(s, mx, my)));
            ScreenKeyboardEvents.allowKeyPress(screen).register((x, event) -> !(enabled && open && key(event)));
            ScreenKeyboardEvents.allowCharType(screen).register((x, event) -> !(enabled && open && character(event)));
            // Put away with the inventory, or the next one opened would not hear its own keys.
            ScreenEvents.remove(screen).register(x -> close());
        });
    }

    public static boolean isOpen() { return enabled && open; }

    private static void open() {
        open = true;
        problem = "";
        field = new EditBox(CloverFont.get(), 0, 0, W - PAD * 2 - 12, 10, Component.literal("Calculator"));
        field.setBordered(false);
        field.setTextShadow(false);
        field.setMaxLength(LONGEST);
        field.setValue(typed);
        field.setFocused(true);
        field.moveCursorToEnd(false);
        // What was left there is selected, so typing starts over and an arrow key keeps it.
        if (!answered) field.setHighlightPos(0);
        recalled = done.size();
    }

    private static void close() {
        if (field != null) typed = field.getValue();
        open = false;
        cleared = null;
        field = null;
    }

    // -- places ------------------------------------------------------------------------

    private static int buttonX(AbstractContainerScreen<?> s) { return place.equals(CORNER) ? 6 : s.leftPos; }

    /** Under the window; creative has a row of tabs there first. */
    private static int buttonY(AbstractContainerScreen<?> s) {
        if (place.equals(CORNER)) return s.height - BUTTON - 6;
        return Math.min(s.height - BUTTON - 2, s.topPos + s.imageHeight + (s instanceof CreativeModeInventoryScreen ? 32 : 4));
    }

    /** Its foot in line with the window's, but clear of the keybind profile buttons at the top. */
    private static int homeY(AbstractContainerScreen<?> s) { return Math.max(28, s.topPos + s.imageHeight - H); }

    private static int x(AbstractContainerScreen<?> s) { return Math.max(1, Math.min(s.width - W - 1, Math.max(1, s.leftPos - W - 6) + movedX)); }
    private static int y(AbstractContainerScreen<?> s) { return Math.max(2, Math.min(s.height - H - 2, homeY(s) + movedY)); }

    private static boolean over(AbstractContainerScreen<?> s, double mx, double my) { return Chrome.contains(x(s), y(s), W, H, mx, my); }

    private static int keyX(int i) { return PAD + i % COLS * (KEY_W + GAP); }
    private static int keyY(int i) { return HEAD + SCREEN_H + 5 + i / COLS * (KEY_H + GAP); }

    // -- drawing -----------------------------------------------------------------------

    private static void draw(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = CloverFont.get();
        g.nextStratum();
        int bx = buttonX(s), by = buttonY(s);
        boolean on = Chrome.contains(bx, by, BUTTON, BUTTON, mx, my) && !(open && over(s, mx, my));
        buttonHover.to(on ? 1 : 0, Theme.EASE_FAST);
        KeyProfiles.button(g, font, buttonHover, bx, by, BUTTON, "", open);
        icon(g, bx + 5, by + 4, open ? Theme.onAccent() : Theme.text());
        if (on) tip.offer("calculator", open ? "Put the calculator away" : "Calculator");
        if (open) panel(s, g, font, mx, my, delta);
        tip.draw(g, font, mx, my, s.width, s.height);
    }

    /** A little calculator: its display and six keys. */
    private static void icon(GuiGraphicsExtractor g, int x, int y, int c) {
        Draw.roundedRing(g, x - 1, y - 1, 10, 12, 2, c);
        Draw.rect(g, x + 1, y + 1, 6, 2, c);
        for (int i = 0; i < 6; i++) Draw.rect(g, x + 1 + i % 3 * 2 + i % 3 / 2, y + 5 + i / 3 * 2, 1, 1, c);
    }

    private static void panel(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, Font font, int mx, int my, float delta) {
        int x = x(s), y = y(s), in = W - PAD * 2;
        g.nextStratum();
        Draw.shadow(g, x, y, W, H, Theme.RADIUS, 1f);
        Chrome.panel(g, x, y, W, H, Theme.RADIUS, Draw.alpha(Theme.surface(), .96f));
        Draw.textBold(g, font, "Calculator", x + PAD + 1, y + 6, Theme.text());
        boolean x_ = Chrome.contains(x + W - 18, y + 3, 14, 14, mx, my);
        Draw.cross(g, x + W - 11, y + 10, Draw.lerp(Theme.muted(), Theme.text(), closeHover.to(x_ ? 1 : 0, Theme.EASE_FAST)));

        // The display: the last sum, what is being typed, and its answer as it stands.
        int dy = y + HEAD;
        Draw.box(g, x + PAD, dy, in, SCREEN_H, Theme.RADIUS_SM, Theme.input(), Draw.alpha(Theme.accent(), .6f));
        if (!done.isEmpty()) {
            Done last = done.getLast();
            String text = last.sum() + " = " + last.answer();
            // Its end is the part that matters.
            while (font.width(text) > in - 12 && text.length() > 1) text = text.substring(1);
            Draw.textRight(g, font, text, x + PAD + in - 6, dy + 5, Theme.dim());
        }
        field.setX(x + PAD + 6);
        field.setY(dy + 19);
        field.setTextColor(Theme.text());
        field.extractRenderState(g, mx, my, delta);
        String below = problem, value = field.getValue();
        int c = Theme.neg();
        if (below.isEmpty() && !answered && !value.isBlank()) {
            try {
                below = "= " + Calc.show(Calc.solve(value, degrees(), ans), commas);
                c = Theme.accent();
            } catch (Calc.Mistake unfinished) {
                // Said when Enter is pressed, not at every letter on the way.
            }
        }
        Draw.textRight(g, font, Draw.fit(font, below, in - 12), x + PAD + in - 6, dy + 36, c);

        for (int i = 0; i < KEYS.length; i++) {
            Key k = KEYS[i];
            int kx = x + keyX(i), ky = y + keyY(i);
            float a = hover[i].to(Chrome.contains(kx, ky, KEY_W, KEY_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
            String label = k == ANGLE ? degrees() ? "DEG" : "RAD" : inverse ? k.invLabel() : k.label();
            boolean number = label.length() == 1 && (Character.isDigit(label.charAt(0)) || label.equals("."));
            if (k == EQUALS || k == INV && inverse) KeyProfiles.button(g, font, hover[i], kx, ky, KEY_W, KEY_H, label, true);
            else if ("÷×-+".contains(label)) KeyProfiles.button(g, font, hover[i], kx, ky, KEY_W, KEY_H, label, false);
            else {
                Btn.draw(g, hover[i], kx, ky, KEY_W, KEY_H, Theme.RADIUS_SM, number ? Theme.raised() : Draw.alpha(Theme.raised(), .5f), Theme.hover(), Theme.accent(), .5f);
                Draw.textCentered(g, font, label, kx + KEY_W / 2, ky + 4 + Btn.nudge(a),
                        number ? Theme.text() : Draw.lerp(k == CLEAR || k == DEL ? Theme.neg() : Theme.muted(), Theme.text(), a));
            }
        }
    }

    private static boolean degrees() { return angles.equals(DEG); }

    // -- pressing and typing -----------------------------------------------------------

    /** Whether the click was the calculator's, so the inventory never hears of it. */
    private static boolean click(AbstractContainerScreen<?> s, double mx, double my, int button) {
        if (open && over(s, mx, my)) {
            if (button != InputConstants.MOUSE_BUTTON_LEFT) return true;
            int x = x(s), y = y(s);
            if (Chrome.contains(x + W - 18, y + 3, 14, 14, mx, my)) {
                UiSounds.toggled(false);
                close();
                return true;
            }
            if (my < y + HEAD) {
                dragging = true;
                // From where it is shown, not from where a drag past the edge would have it.
                movedX -= Math.max(1, s.leftPos - W - 6) + movedX - x;
                movedY -= homeY(s) + movedY - y;
                grabX = mx - movedX;
                grabY = my - movedY;
                return true;
            }
            for (int i = 0; i < KEYS.length; i++) if (Chrome.contains(x + keyX(i), y + keyY(i), KEY_W, KEY_H, mx, my)) press(KEYS[i]);
            return true;
        }
        if (!Chrome.contains(buttonX(s), buttonY(s), BUTTON, BUTTON, mx, my)) return false;
        UiSounds.toggled(!open);
        if (open) close(); else open();
        return true;
    }

    private static void press(Key k) {
        cleared = null;
        if (k == ANGLE) angles = degrees() ? RAD : DEG;
        else if (k == INV) inverse = !inverse;
        else if (k == EQUALS) equals();
        else if (k == CLEAR) {
            clear();
        } else if (k == DEL) {
            if (answered) set("");
            else {
                problem = "";
                field.deleteChars(-1);
            }
        } else {
            type(inverse ? k.invTypes() : k.types());
            inverse = false;
        }
    }

    private static void clear() {
        set("");
        done.clear();
        recalled = 0;
    }

    /** What C just cleared, until another key: cos and cbrt start with a C too. */
    private record Cleared(String text, int cursor, boolean answered, List<Done> done) { }
    private static Cleared cleared;

    /**
     * C clears, but an o or b straight after it was the start of cos or cbrt, as nothing else
     * begins with those: then all of it comes back and the word goes on.
     */
    private static boolean clearing(String c) {
        Cleared was = cleared;
        cleared = null;
        String low = c.toLowerCase(java.util.Locale.ROOT);
        if (was != null && (low.equals("o") || low.equals("b"))) {
            done.addAll(was.done());
            recalled = done.size();
            field.setValue(was.text());
            field.moveCursorTo(was.cursor(), false);
            answered = was.answered();
            type("c" + low);
            return true;
        }
        // The c inside acos and arccos.
        if (!low.equals("c") || field.getValue().substring(0, field.getCursorPosition()).toLowerCase(java.util.Locale.ROOT).matches(".*(^|[^a-z])(a|ar|arc)")) return false;
        cleared = new Cleared(field.getValue(), field.getCursorPosition(), answered, List.copyOf(done));
        clear();
        return true;
    }

    private static void set(String text) {
        problem = "";
        answered = false;
        field.setValue(text);
        field.moveCursorToEnd(false);
    }

    private static void type(String text) {
        problem = "";
        if (answered) {
            if ("+-*/^!%²³×÷".indexOf(text.charAt(0)) < 0) field.setValue("");
            // A rounded answer would lose its last digits, and -5² is not (-5)².
            else if (ans < 0 || Calc.solve(field.getValue(), true, 0) != ans) field.setValue("Ans");
            field.moveCursorToEnd(false);
            answered = false;
        }
        field.insertText(text);
    }

    private static void equals() {
        String sum = field.getValue().strip();
        if (sum.isEmpty() || answered) return;
        try {
            ans = Calc.solve(sum, degrees(), ans);
        } catch (Calc.Mistake e) {
            problem = e.getMessage();
            return;
        }
        String answer = Calc.show(ans, commas);
        done.add(new Done(sum, answer));
        if (done.size() > REMEMBERED) done.removeFirst();
        recalled = done.size();
        set(answer);
        answered = true;
    }

    /** Up and down go through the earlier sums, as in chat. */
    private static void recall(int by) {
        int to = Math.max(0, Math.min(done.size(), recalled + by));
        if (to == recalled) return;
        recalled = to;
        set(to == done.size() ? "" : done.get(to).sum());
    }

    private static boolean key(KeyEvent event) {
        int k = event.key();
        // Letters come here before they come as text; only another kind of key ends the wait.
        if (k == InputConstants.KEY_BACKSPACE || k == InputConstants.KEY_RETURN || k == InputConstants.KEY_LEFT || k == InputConstants.KEY_RIGHT) cleared = null;
        if (k == InputConstants.KEY_ESCAPE) {
            UiSounds.toggled(false);
            close();
        } else if (k == InputConstants.KEY_RETURN || k == InputConstants.KEY_NUMPADENTER) equals();
        else if (k == InputConstants.KEY_UP) recall(-1);
        else if (k == InputConstants.KEY_DOWN) recall(1);
        else if (event.hasControlDown() && k == InputConstants.KEY_C && field.getHighlighted().isEmpty()) {
            // With nothing selected, copy what there is: the answer.
            Minecraft.getInstance().keyboardHandler.setClipboard(field.getValue());
            Toast.changed("Copied", field.getValue());
        } else {
            boolean edits = k == InputConstants.KEY_BACKSPACE || k == InputConstants.KEY_DELETE;
            if (edits && answered) set("");
            else {
                String was = field.getValue();
                field.keyPressed(event);
                if (!field.getValue().equals(was)) {
                    problem = "";
                    answered = false;
                }
            }
        }
        return true;
    }

    /** An x is always a times sign, so exp is put right at its p, and e×pi again at its i. */
    private static boolean exponential(String c) {
        String before = field.getValue().substring(0, field.getCursorPosition()).toLowerCase(java.util.Locale.ROOT);
        String to = c.equalsIgnoreCase("p") && before.matches(".*(^|[^a-z])e×") ? "xp" : c.equalsIgnoreCase("i") && before.matches(".*(^|[^a-z])exp") ? "×pi" : null;
        if (to == null || answered) return false;
        field.deleteChars(to.equals("xp") ? -1 : -2);
        type(to);
        return true;
    }

    private static boolean character(CharacterEvent event) {
        String c = event.codepointAsString();
        if (clearing(c)) return true;
        if (c.equals("=")) equals();
        else if (c.equals("*") || c.equalsIgnoreCase("x")) type("×");
        else if (exponential(c)) return true;
        else if (c.equals("/")) type("÷");
        else if (event.isAllowedChatCharacter()) type(c);
        return true;
    }
}
