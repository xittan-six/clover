package com.clover.rift;

import com.clover.hud.Hud;
import com.clover.hud.TrackerHud;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Keybinds;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;
import java.util.Locale;

/** The step in hand: what to do, what it takes, how far it is and what comes next. */
final class RiftHud {
    private RiftHud() { }

    private static final int W = 196, PAD = 7, ROW = 10;
    private static final String SMALL = "Small", FULL = "Full";
    private static String size = SMALL;
    private static boolean shown = true, tips = true, next = true;
    /** The step last drawn and when it came up, for its entrance. */
    private static RiftStep last;
    private static long since;

    static List<Setting> settings() {
        return List.of(
                new Setting.Section("Readout"),
                new Setting.Toggle("Show the step", "A card with what to do now.", () -> shown, v -> shown = v),
                new Setting.Choice("Card size", "Small has the goal and the fastest way. Full has every line.", List.of(SMALL, FULL), () -> size, v -> size = v),
                new Setting.Toggle("Tips", "A hint under the steps that have one, on the full card.", () -> tips, v -> tips = v),
                new Setting.Toggle("Next step", "What comes after this one.", () -> next, v -> next = v),
                Hud.position());
    }

    static void init() {
        Hud.add("hud.rift", "Rift Guide", .01f, .28f, () -> shown && RiftGuide.showing(), RiftHud::draw);
    }

    static String clock(int seconds) { return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60); }

    private static int[] draw(GuiGraphicsExtractor g, Font given, int x, int y, boolean sample) {
        // The menu's own face, which reads better in sentences than the game's.
        Font font = CloverFont.get();
        RiftStep s = RiftGuide.current();
        if (s == null) s = RiftGuide.steps().getFirst();
        int h = body(null, font, 0, 0, s);
        if (g == null) return new int[]{W, h};
        if (s != last) {
            last = s;
            since = System.currentTimeMillis();
        }
        // A new step glows for a moment, so a change at the edge of the eye is noticed.
        float fresh = Math.max(0, 1 - (System.currentTimeMillis() - since) / 900f) * Theme.motionScale();
        Draw.roundedRect(g, x, y, W, h, Theme.RADIUS, Draw.alpha(Theme.bg(), .8f));
        Draw.gradient(g, x, y, W, 26, Theme.RADIUS, Draw.alpha(Theme.accent(), .16f + .3f * fresh), Draw.alpha(Theme.accent(), 0f), true);
        Draw.roundedRing(g, x, y, W, h, Theme.RADIUS, Draw.lerp(Draw.alpha(Theme.line(), .6f), Theme.accent(), fresh));
        body(g, font, x, y, s);
        return new int[]{W, h};
    }

    /** Draws the card's text, or with no graphics only measures it. Returns its height. */
    private static int body(GuiGraphicsExtractor g, Font font, int x, int y, RiftStep s) {
        int left = x + PAD, right = x + W - PAD, room = W - PAD * 2, top = y, grey = TrackerHud.labelColour();
        y += PAD;
        int[] p = RiftGuide.progress(s.chapter().steps());
        if (g != null) {
            Draw.text(g, font, s.chapter().title(), left, y, Theme.accent());
            int time = RiftGuide.time();
            String state = time >= 0 ? clock(time) + " left" : p[0] + " / " + p[1];
            Draw.textRight(g, font, state, right, y, time >= 0 && time < 60 ? Theme.neg() : grey);
            Draw.roundedRect(g, left, y + 11, room, 2, 1, Draw.alpha(Theme.text(), .16f));
            int fill = p[1] == 0 ? 0 : Math.round(room * p[0] / (float) p[1]);
            if (fill > 1) Draw.roundedRect(g, left, y + 11, fill, 2, 1, Theme.accent());
        }
        y += 18;
        for (String l : Draw.wrap(font, s.title(), room - 12, 2)) {
            if (g != null) Draw.textBold(g, font, l, left, y, Theme.text());
            y += ROW + 1;
        }
        y += 2;
        boolean full = size.equals(FULL);
        if (full) for (String line : s.lines()) {
            for (String l : Draw.wrap(font, line, room, 6)) {
                if (g != null) Draw.text(g, font, l, left, y, Draw.lerp(grey, Theme.text(), .5f));
                y += ROW;
            }
            y += 2;
        }
        if (!s.need().isEmpty()) {
            y += 2;
            for (RiftStep.Need n : s.need()) {
                int have = RiftGuide.have(s, n);
                boolean enough = have >= n.count();
                if (g != null) {
                    if (enough) Draw.check(g, left, y + 1, Theme.pos());
                    else Draw.roundedRing(g, left, y + 1, 6, 6, 3, grey);
                    String amount = Math.min(have, n.count()) + " / " + n.count();
                    Draw.text(g, font, Draw.fit(font, n.item(), room - 16 - font.width(amount)), left + 11, y, enough ? Theme.pos() : Theme.text());
                    Draw.textRight(g, font, amount, right, y, enough ? Theme.pos() : Theme.text());
                }
                y += ROW + 1;
            }
            y += 1;
        }
        for (String l : Draw.wrap(font, full ? "Fastest: " + s.fast() : s.lines().getFirst(), room, full ? 4 : 2)) {
            if (g != null) Draw.text(g, font, l, left, y, full ? Theme.pos() : Draw.lerp(grey, Theme.text(), .5f));
            y += ROW;
        }
        if (!full) for (String l : Draw.wrap(font, "Fastest: " + s.fast(), room, 3)) {
            if (g != null) Draw.text(g, font, l, left, y + 1, Theme.pos());
            y += ROW;
        }
        y += 3;
        if (full && tips && !s.tip().isEmpty()) {
            y += 1;
            for (String l : Draw.wrap(font, s.tip(), room, 4)) {
                if (g != null) Draw.text(g, font, l, left, y, Theme.obs());
                y += ROW;
            }
            y += 2;
        }
        int time = RiftGuide.time();
        if (time >= 0 && time < s.chapter().seconds() && RiftTrail.distance() > 40) {
            for (String l : Draw.wrap(font, "The way in needs " + clock(s.chapter().seconds()) + " of Rift Time.", room, 2)) {
                if (g != null) Draw.text(g, font, l, left, y, Theme.neg());
                y += ROW;
            }
            y += 2;
        }
        List<RiftMobs.Seen> seen = RiftMobs.seen();
        if (!seen.isEmpty()) {
            String near = Math.round(Math.sqrt(seen.getFirst().body().distanceToSqr(Minecraft.getInstance().player))) + "m";
            String who = seen.getFirst().name() + (seen.size() > 1 ? " and " + (seen.size() - 1) + " more in view" : " in view");
            if (g != null) {
                Draw.text(g, font, Draw.fit(font, who, room - font.width(near) - 8), left, y, Theme.crown());
                Draw.textRight(g, font, near, right, y, Theme.text());
            }
            y += ROW + 1;
        }
        double far = RiftTrail.distance();
        if (RiftTrail.warp()) {
            if (g != null) Draw.text(g, font, far < 0 ? "Type /warp rift to get there" : "/warp rift is quicker from here", left, y, Theme.crown());
            y += ROW + 2;
        }
        if (far >= 0 && !RiftGuide.targets().isEmpty()) {
            String metres = Math.max(1, Math.round(far)) + "m";
            if (g != null) {
                Draw.text(g, font, Draw.fit(font, RiftTrail.label(), room - font.width(metres) - 8), left, y, RiftTrail.colour());
                Draw.textRight(g, font, metres, right, y, Theme.text());
            }
            y += ROW + 2;
        }
        if (s.has("manual")) {
            int key = Keybinds.get("rift.done");
            if (g != null) Draw.text(g, font, Draw.fit(font, key == Keybinds.NONE ? "Tick it off in the Rift tab when done" : "Press " + Keybinds.label(key) + " when done", room), left, y, grey);
            y += ROW + 2;
        }
        RiftStep after = next ? RiftGuide.next() : null;
        if (after != null) {
            if (g != null) {
                Draw.rect(g, left, y, room, 1, Draw.alpha(Theme.line(), .6f));
                Draw.text(g, font, Draw.fit(font, "Next: " + after.title(), room), left, y + 5, grey);
            }
            y += ROW + 6;
        }
        return y + PAD - 3 - top;
    }
}
