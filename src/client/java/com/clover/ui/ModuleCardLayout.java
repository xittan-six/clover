package com.clover.ui;

/**
 * Where one feature's box puts its icon, name, gear, description, key, star and switch.
 *
 * Drawing and clicking both read these rectangles, and CloverScreen rebuilds them every
 * frame, so a click can never test numbers that differ from what was drawn.
 *
 * <pre>
 *  ┌──────────────────────────┐
 *  │ [ico] Name          [o]  │
 *  │ Description, wrapped to  │
 *  │ two lines.               │
 *  │ [key]          [*] [==]  │
 *  └──────────────────────────┘
 * </pre>
 */
record ModuleCardLayout(Rect card, Rect icon, Rect gear, Rect key, Rect pin, Rect toggle, int titleX, int titleW, int descY, int descW) {
    static final int H = 68, PAD = 10;

    enum Target { NONE, KEY, TOGGLE, PIN, CARD }

    record Rect(int x, int y, int w, int h) {
        /** A control the card does not have: zero-sized, so it never contains a point. */
        static final Rect NONE = new Rect(0, 0, 0, 0);

        boolean contains(double px, double py) {
            return px >= x && px < x + w && py >= y && py < y + h;
        }
    }

    /**
     * @param keyW width of the key pill, 0 when the module has no key bound: an unbound key
     *             is set from the module's page or the Keybinds page, not from the box.
     */
    static ModuleCardLayout of(int x, int y, int w, boolean togglable, boolean hasSettings, int keyW) {
        int right = x + w - PAD, foot = y + H - 14;
        Rect gear = hasSettings ? new Rect(right - 12, y + 9, 12, 12) : Rect.NONE;
        // The hit box is bigger than the 20x10 switch: aiming at ten units is a chore.
        Rect toggle = togglable ? new Rect(right - Draw.TOGGLE_W - 4, foot - 9, Draw.TOGGLE_W + 8, 18) : Rect.NONE;
        Rect pin = new Rect((togglable ? toggle.x() : right) - 17, foot - 8, 16, 16);
        Rect key = keyW > 0 ? new Rect(x + PAD, foot - 6, keyW, 12) : Rect.NONE;
        int titleX = x + PAD + 17;
        return new ModuleCardLayout(new Rect(x, y, w, H), new Rect(x + PAD, y + 9, 12, 12), gear, key, pin, toggle,
                titleX, Math.max(10, (hasSettings ? gear.x() - 5 : right) - titleX), y + 26, w - PAD * 2);
    }

    /** Which control a click lands on; the rest of the card is the card. */
    Target target(double px, double py) {
        if (!card.contains(px, py)) return Target.NONE;
        if (key.contains(px, py)) return Target.KEY;
        if (toggle.contains(px, py)) return Target.TOGGLE;
        if (pin.contains(px, py)) return Target.PIN;
        return Target.CARD;
    }
}
