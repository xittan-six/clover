package com.clover.ui;

/**
 * Where one module card puts its icon, title, key, switch, star and gear.
 *
 * Drawing and clicking both read these rectangles, and CloverScreen rebuilds them every
 * frame, so a click can never test numbers that differ from what was drawn.
 *
 * <pre>
 *  ┌──────────────────────────────────────┐
 *  │ [ico]  Title ............ [key] [==] │
 *  │                                      │
 *  │ Description, wrapped to two lines,   │
 *  │ cut with an ellipsis.       [*] [o]  │
 *  └──────────────────────────────────────┘
 * </pre>
 */
record ModuleCardLayout(Rect card, Rect icon, Rect title, Rect key, Rect toggle, Rect pin, Rect gear,
                        int descX, int descY, int descW) {
    static final int H = 58;
    private static final int PAD = 8, ICON = 18;

    enum Target { NONE, KEY, TOGGLE, PIN, GEAR, CARD }

    record Rect(int x, int y, int w, int h) {
        /** A control the card does not have: zero-sized, so it never contains a point. */
        static final Rect NONE = new Rect(0, 0, 0, 0);

        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }

        int cx() { return x + w / 2; }
        int cy() { return y + h / 2; }
    }

    /**
     * @param keyW width of the key pill, 0 when the module has no key bound: an unbound key
     *             is set from the module's settings or the Keybinds page, not from the card,
     *             where an empty slot on every card was clutter.
     */
    static ModuleCardLayout of(int x, int y, int w, boolean togglable, boolean hasSettings, int keyW) {
        Rect card = new Rect(x, y, w, H);
        Rect icon = new Rect(x + PAD, y + PAD, ICON, ICON);
        int right = x + w - PAD;
        Rect toggle = Rect.NONE;
        if (togglable) {
            // The hit box is bigger than the 20x10 switch: aiming at ten units is a chore.
            toggle = new Rect(right - Draw.TOGGLE_W - 4, y + PAD + 1, Draw.TOGGLE_W + 8, 16);
            right = toggle.x();
        }
        Rect key = Rect.NONE;
        if (keyW > 0 && w >= 130) {
            key = new Rect(right - keyW - 2, y + PAD + 3, keyW, 12);
            right = key.x() - 2;
        }
        int titleX = icon.x() + ICON + 7;
        Rect title = new Rect(titleX, y + PAD + 5, Math.max(0, right - titleX - 4), 9);
        int by = y + H - PAD - 12;
        Rect gear = hasSettings ? new Rect(x + w - PAD - 14, by - 1, 14, 14) : Rect.NONE;
        Rect pin = new Rect((hasSettings ? gear.x() : x + w - PAD) - 16, by - 1, 14, 14);
        return new ModuleCardLayout(card, icon, title, key, toggle, pin, gear,
                x + PAD, y + PAD + ICON + 5, Math.max(10, pin.x() - x - PAD - 4));
    }

    /** Which control a click lands on; the rest of the card is the card. */
    Target target(double px, double py) {
        if (!card.contains(px, py)) return Target.NONE;
        if (key.contains(px, py)) return Target.KEY;
        if (toggle.contains(px, py)) return Target.TOGGLE;
        if (pin.contains(px, py)) return Target.PIN;
        if (gear.contains(px, py)) return Target.GEAR;
        return Target.CARD;
    }
}
