package com.clover.rift;

import com.clover.ui.Anim;
import com.clover.ui.Chrome;
import com.clover.ui.Draw;
import com.clover.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** All 52 Enigma Souls by area. Each opens into every move it takes, what to bring and the fastest way. */
final class RiftSouls {
    private static final int GAP = 6, PAD = 11, HERO_H = 70, AREA_H = 24, ROW = 18, LINE = 11, BUTTON_H = 16, BUTTON_W = 80, BOX = 9;
    /** What a soul adds to the cloak, and how many Enigma wants for each upgrade. */
    private static final int SECONDS = 20, UPGRADE = 4;

    private static boolean hideFound;
    private final Map<String, Anim> anims = new HashMap<>();
    private String open = "";

    private Anim anim(String key) { return anims.computeIfAbsent(key, ignored -> new Anim(0)); }

    private static String name(RiftStep s) {
        return s.title().startsWith("Soul: ") ? s.title().substring(6) : s.id().equals("woods.soul0") ? "Next to Enigma" : s.title().equals("Listen to Tel Kar") ? "Tel Kar" : s.title();
    }

    private static List<RiftStep> of(RiftStep.Chapter c) {
        return c.steps().stream().filter(s -> s.soul() && (!hideFound || !RiftGuide.done(s))).toList();
    }

    /** Where the soul itself is: a trail starts elsewhere and names it last. */
    private static Vec3 spot(RiftStep s) {
        for (RiftStep.Place p : s.at()) if (p.label().equals("Enigma Soul")) return p.pos();
        return s.at().getLast().pos();
    }

    int height(Font font, int w) {
        int h = HERO_H + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) {
            List<RiftStep> souls = of(c);
            if (souls.isEmpty()) continue;
            h += AREA_H + 6 + GAP;
            for (RiftStep s : souls) h += ROW + (s.id().equals(open) ? detail(null, font, s, 0, 0, w, 0, 0) : 0);
        }
        return h + 10;
    }

    void draw(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my, int top, int bottom) {
        List<RiftStep> all = RiftGuide.souls();
        int found = (int) all.stream().filter(RiftGuide::done).count(), right = x + w - PAD;
        Chrome.card(g, x, y, w, HERO_H, 0);
        Draw.gradient(g, x, y, w, HERO_H, Theme.RADIUS, Draw.alpha(Theme.accent(), .18f), Draw.alpha(Theme.accent(), 0f), false);
        Draw.title(g, font, found + " of " + all.size() + " souls", x + PAD, y + 10, Theme.text());
        Draw.textRight(g, font, "+" + RiftHud.clock(found * SECONDS) + " Rift Time", right, y + 14, Theme.pos());
        int fill = Math.round((w - PAD * 2) * found / (float) all.size());
        Draw.roundedRect(g, x + PAD, y + 30, w - PAD * 2, 4, 2, Draw.alpha(Theme.text(), .12f));
        if (fill > 3) Draw.gradient(g, x + PAD, y + 30, fill, 4, 2, Theme.accent(), Theme.accent2(), false);
        int more = UPGRADE - found % UPGRADE;
        String note = found == all.size() ? "Every soul is yours." : more + (more == 1 ? " more soul" : " more souls") + " to the next cloak upgrade.";
        Draw.text(g, font, Draw.fit(font, note, w - PAD * 2 - (BUTTON_W + GAP) * 2 - 6), x + PAD, y + 48, Theme.muted());
        button(g, font, "Nearest", right - BUTTON_W * 2 - GAP, y + 43, mx, my, true);
        button(g, font, hideFound ? "Show found" : "Hide found", right - BUTTON_W, y + 43, mx, my, false);
        y += HERO_H + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) {
            List<RiftStep> souls = of(c);
            if (souls.isEmpty()) continue;
            int h = AREA_H + 6;
            for (RiftStep s : souls) h += ROW + (s.id().equals(open) ? detail(null, font, s, x, 0, w, 0, 0) : 0);
            if (y < bottom && y + h > top) {
                g.nextStratum();
                Chrome.card(g, x, y, w, h, 0);
                Draw.textBold(g, font, c.title(), x + PAD, y + 9, Theme.accent());
                long have = c.steps().stream().filter(s -> s.soul() && RiftGuide.done(s)).count(), of = c.steps().stream().filter(RiftStep::soul).count();
                Draw.textRight(g, font, have + " / " + of, right, y + 9, have == of ? Theme.pos() : Theme.muted());
                int ry = y + AREA_H;
                for (RiftStep s : souls) {
                    row(g, font, s, x, ry, w, mx, my);
                    ry += ROW;
                    if (s.id().equals(open)) ry += detail(g, font, s, x, ry, w, mx, my);
                }
            }
            y += h + GAP;
        }
    }

    private void button(GuiGraphicsExtractor g, Font font, String label, int x, int y, int mx, int my, boolean primary) {
        Anim hover = anim("button:" + label + y);
        hover.to(Chrome.contains(x, y, BUTTON_W, BUTTON_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, hover, x, y, BUTTON_W, BUTTON_H, label, primary);
    }

    private void row(GuiGraphicsExtractor g, Font font, RiftStep s, int x, int y, int w, int mx, int my) {
        boolean over = Chrome.contains(x + 6, y, w - 12, ROW, mx, my), done = RiftGuide.done(s), opened = s.id().equals(open), now = s == RiftGuide.current();
        float hot = anim(s.id()).to(over ? 1 : 0, Theme.EASE_FAST);
        if (now) Draw.roundedRect(g, x + 6, y, w - 12, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .16f));
        if (hot > .02f) Draw.roundedRect(g, x + 6, y, w - 12, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .6f * hot));
        int bx = x + 13, by = y + (ROW - BOX) / 2;
        Draw.box(g, bx, by, BOX, BOX, 3, done ? Draw.alpha(Theme.pos(), .25f) : Draw.alpha(Theme.input(), .9f), done ? Theme.pos() : over && mx < x + 30 ? Theme.accent() : Theme.borderHot());
        if (done) Draw.check(g, bx + 1, by + 1, Theme.pos());
        Vec3 at = spot(s);
        String where = (int) Math.floor(at.x) + " " + (int) Math.floor(at.y) + " " + (int) Math.floor(at.z);
        Draw.text(g, font, Draw.fit(font, name(s), w - 60 - font.width(where)), x + 29, y + 5, now ? Theme.accent() : done ? Theme.dim() : Theme.text());
        Draw.textRight(g, font, where, x + w - 28, y + 5, Theme.dim());
        Draw.chevron(g, x + w - 17, y + 9, Theme.muted(), opened ? 1 : 0);
    }

    /** Everything about one soul. With no graphics it only measures. */
    private int detail(GuiGraphicsExtractor g, Font font, RiftStep s, int x, int y, int w, int mx, int my) {
        int start = y, left = x + 29, room = w - 29 - 20;
        y += 3;
        if (!s.need().isEmpty()) {
            StringBuilder need = new StringBuilder("Bring: ");
            for (RiftStep.Need n : s.need()) need.append(need.length() > 7 ? ", " : "").append(n.count()).append(' ').append(n.item()).append(" (you have ").append(RiftGuide.carried(n.item())).append(')');
            for (String l : Draw.wrap(font, need.toString(), room, 3)) {
                if (g != null) Draw.text(g, font, l, left, y, Theme.crown());
                y += LINE;
            }
            y += 3;
        }
        int number = 1;
        for (String step : s.how()) {
            if (g != null) Draw.text(g, font, number + ".", left, y, Theme.accent());
            for (String l : Draw.wrap(font, step, room - 14, 6)) {
                if (g != null) Draw.text(g, font, l, left + 14, y, Draw.lerp(Theme.muted(), Theme.text(), .6f));
                y += LINE;
            }
            number++;
            y += 2;
        }
        y += 2;
        for (String l : Draw.wrap(font, "Fastest: " + s.fast(), room, 4)) {
            if (g != null) Draw.text(g, font, l, left, y, Theme.pos());
            y += LINE;
        }
        y += 4;
        if (g != null) {
            button(g, font, "Guide me", left, y, mx, my, true);
            button(g, font, RiftGuide.done(s) ? "Not found" : "Found it", left + BUTTON_W + GAP, y, mx, my, false);
        }
        return y + BUTTON_H + 8 - start;
    }

    void click(Font font, int x, int y, int w, int mx, int my) {
        int right = x + w - PAD;
        if (Chrome.contains(right - BUTTON_W * 2 - GAP, y + 43, BUTTON_W, BUTTON_H, mx, my)) {
            RiftStep near = RiftGuide.nearestSoul();
            if (near == null) return;
            RiftGuide.pick(near);
            open = near.id();
            return;
        }
        if (Chrome.contains(right - BUTTON_W, y + 43, BUTTON_W, BUTTON_H, mx, my)) {
            hideFound = !hideFound;
            return;
        }
        y += HERO_H + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) {
            List<RiftStep> souls = of(c);
            if (souls.isEmpty()) continue;
            y += AREA_H;
            for (RiftStep s : souls) {
                if (Chrome.contains(x + 6, y, w - 12, ROW, mx, my)) {
                    if (mx < x + 30) RiftGuide.set(s, !RiftGuide.done(s));
                    else open = s.id().equals(open) ? "" : s.id();
                    return;
                }
                y += ROW;
                if (!s.id().equals(open)) continue;
                y += detail(null, font, s, x, 0, w, 0, 0);
                int by = y - BUTTON_H - 8, left = x + 29;
                if (Chrome.contains(left, by, BUTTON_W, BUTTON_H, mx, my)) { RiftGuide.pick(s); return; }
                if (Chrome.contains(left + BUTTON_W + GAP, by, BUTTON_W, BUTTON_H, mx, my)) { RiftGuide.set(s, !RiftGuide.done(s)); return; }
            }
            y += 6 + GAP;
        }
    }
}
