package com.clover.rift;

import com.clover.ui.Anim;
import com.clover.ui.Chrome;
import com.clover.ui.Draw;
import com.clover.ui.Theme;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The Rift tab: the step you are on, then every chapter with its steps to tick, reopen or jump to. */
public final class RiftPage {
    private static final int GAP = 6, PAD = 11, BUTTON_H = 18, CHAPTER_H = 34, ROW = 17, BOX = 9;
    private static final String[] BUTTONS = {"Done", "Skip", "Back", "Settings"};

    private static final String[] TABS = {"The route", "Enigma Souls"};
    private static final int TAB_H = 20;
    private static boolean onSouls;
    private final RiftSouls souls = new RiftSouls();
    private final Map<Object, Anim> anims = new HashMap<>();
    /** Which chapter is open, "" for none; null follows the step you are on. */
    private String open;

    private Anim anim(Object key) { return anims.computeIfAbsent(key, ignored -> new Anim(0)); }

    private boolean opened(RiftStep.Chapter c) {
        RiftStep s = RiftGuide.current();
        return open == null ? s != null && s.chapter() == c : open.equals(c.id());
    }

    private static List<RiftStep> rows(RiftStep.Chapter c) {
        return c.steps().stream().filter(RiftGuide::shown).toList();
    }

    public int height(Font font, int w) {
        if (onSouls) return TAB_H + GAP + souls.height(font, w);
        int h = TAB_H + GAP + hero(null, font, 0, 0, w) + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) h += CHAPTER_H + GAP + (opened(c) ? rows(c).size() * ROW + 8 : 0);
        return h + 10;
    }

    // ── drawing ───────────────────────────────────────────────────────────────

    public void draw(GuiGraphicsExtractor g, Font font, int x, int y, int w, int mx, int my, int top, int bottom, Chrome.Tip tip) {
        for (int i = 0; i < TABS.length; i++) {
            Anim hover = anim(TABS[i]);
            hover.to(Chrome.contains(tabX(x, w, i), y, tabW(w), TAB_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, hover, tabX(x, w, i), y, tabW(w), TAB_H, TABS[i], onSouls == (i == 1));
        }
        y += TAB_H + GAP;
        if (onSouls) {
            souls.draw(g, font, x, y, w, mx, my, top, bottom);
            return;
        }
        int h = hero(null, font, x, y, w);
        Chrome.card(g, x, y, w, h, 0);
        Draw.gradient(g, x, y, w, h, Theme.RADIUS, Draw.alpha(Theme.accent(), .18f), Draw.alpha(Theme.accent(), 0f), false);
        hero(g, font, x, y, w);
        int by = y + h - PAD - BUTTON_H;
        for (int i = 0; i < BUTTONS.length; i++) {
            int bx = buttonX(x, w, i), bw = buttonW(w);
            Anim hover = anim(BUTTONS[i]);
            hover.to(Chrome.contains(bx, by, bw, BUTTON_H, mx, my) ? 1 : 0, Theme.EASE_FAST);
            Chrome.button(g, font, hover, bx, by, bw, BUTTON_H, BUTTONS[i], i == 0);
        }
        y += h + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) {
            boolean opened = opened(c);
            int ch = CHAPTER_H + (opened ? rows(c).size() * ROW + 8 : 0);
            if (y < bottom && y + ch > top) {
                g.nextStratum();
                chapter(g, font, c, opened, x, y, w, ch, mx, my, top, bottom, tip);
            }
            y += ch + GAP;
        }
    }

    private static int tabW(int w) { return (w - GAP) / 2; }
    private static int tabX(int x, int w, int i) { return x + i * (tabW(w) + GAP); }

    private static int buttonW(int w) { return Math.min(92, (w - PAD * 2 - GAP * 3) / 4); }
    private static int buttonX(int x, int w, int i) { return x + PAD + i * (buttonW(w) + GAP); }

    /** The step you are on. With no graphics it only measures. */
    private static int hero(GuiGraphicsExtractor g, Font font, int x, int y, int w) {
        RiftStep s = RiftGuide.current();
        int top = y, left = x + PAD, right = x + w - PAD, room = w - PAD * 2;
        int[] all = RiftGuide.progress(RiftGuide.steps());
        y += PAD;
        if (g != null) {
            Draw.text(g, font, s == null ? "All done" : "Chapter " + s.chapter().number() + ", " + s.chapter().title(), left, y, Theme.accent());
            Draw.textRight(g, font, all[0] + " of " + all[1] + " steps", right, y, Theme.muted());
            Draw.roundedRect(g, left, y + 13, room, 4, 2, Draw.alpha(Theme.text(), .12f));
            int fill = all[1] == 0 ? 0 : Math.round(room * all[0] / (float) all[1]);
            if (fill > 3) Draw.gradient(g, left, y + 13, fill, 4, 2, Theme.accent(), Theme.accent2(), false);
        }
        y += 25;
        String title = s == null ? "You've closed the Breach" : s.title();
        if (g != null) Draw.title(g, font, Draw.fitBold(font, title, Math.round(room / Draw.displayScale())), left, y, Theme.text());
        y += Draw.titleHeight() + 5;
        List<String> lines = new ArrayList<>(s == null ? List.of("Every step is ticked off. Untick one below to do it again.") : s.lines());
        for (String line : lines) {
            for (String l : Draw.wrap(font, line, room, 6)) {
                if (g != null) Draw.text(g, font, l, left, y, Draw.lerp(Theme.muted(), Theme.text(), .6f));
                y += 11;
            }
            y += 1;
        }
        if (s != null && !s.need().isEmpty()) {
            y += 4;
            int at = left;
            for (RiftStep.Need n : s.need()) {
                int have = RiftGuide.have(s, n);
                boolean enough = have >= n.count();
                String text = Math.min(have, n.count()) + "/" + n.count() + " " + n.item();
                int pw = Chrome.pillWidth(font, text);
                if (at > left && at + pw > right) { at = left; y += 15; }
                if (g != null) Chrome.pill(g, font, text, at, y, enough ? Theme.pos() : Theme.text(), Draw.alpha(enough ? Theme.pos() : Theme.hover(), enough ? .16f : .7f));
                at += pw + 4;
            }
            y += 16;
        }
        if (s != null && !s.tip().isEmpty()) {
            y += 2;
            for (String l : Draw.wrap(font, s.tip(), room, 4)) {
                if (g != null) Draw.text(g, font, l, left, y, Theme.obs());
                y += 11;
            }
        }
        if (s != null) {
            y += 2;
            for (String l : Draw.wrap(font, "Fastest: " + s.fast(), room, 4)) {
                if (g != null) Draw.text(g, font, l, left, y, Theme.pos());
                y += 11;
            }
        }
        return y + 7 + BUTTON_H + PAD - top;
    }

    private void chapter(GuiGraphicsExtractor g, Font font, RiftStep.Chapter c, boolean opened, int x, int y, int w, int h,
                         int mx, int my, int top, int bottom, Chrome.Tip tip) {
        boolean over = Chrome.contains(x, y, w, CHAPTER_H, mx, my);
        float hot = anim(c).to(over ? 1 : 0, Theme.EASE_FAST);
        Chrome.card(g, x, y, w, h, hot * .7f);
        int[] p = RiftGuide.progress(c.steps());
        boolean all = p[0] == p[1];
        Draw.roundedRect(g, x + 8, y + 8, 18, 18, Theme.RADIUS_SM, Draw.alpha(all ? Theme.pos() : Theme.accent(), .18f));
        if (all) Draw.check(g, x + 14, y + 13, Theme.pos());
        else Draw.textCentered(g, font, Integer.toString(c.number()), x + 17, y + 13, Theme.accent());
        String count = p[0] + " / " + p[1];
        int bar = Math.min(90, w / 5), right = x + w - 24, bx = right - bar;
        int room = bx - font.width(count) - 14 - (x + 34);
        Draw.textBold(g, font, Draw.fitBold(font, c.title(), room), x + 34, y + 8, Theme.text());
        Draw.text(g, font, Draw.fit(font, c.seconds() > 0 ? c.about() + ". Needs " + RiftHud.clock(c.seconds()) : c.about(), room), x + 34, y + 19, Theme.muted());
        Draw.textRight(g, font, count, bx - 7, y + 13, all ? Theme.pos() : Theme.muted());
        Draw.roundedRect(g, bx, y + 15, bar, 4, 2, Draw.alpha(Theme.text(), .12f));
        int fill = p[1] == 0 ? 0 : Math.round(bar * p[0] / (float) p[1]);
        if (fill > 3) Draw.roundedRect(g, bx, y + 15, fill, 4, 2, all ? Theme.pos() : Theme.accent());
        Draw.chevron(g, x + w - 13, y + 17, Draw.lerp(Theme.muted(), Theme.text(), hot), opened ? 1 : 0);
        if (!opened) return;
        int ry = y + CHAPTER_H;
        Draw.rect(g, x + 10, ry - 1, w - 20, 1, Draw.alpha(Theme.line(), .5f));
        ry += 2;
        for (RiftStep s : rows(c)) {
            if (ry + ROW > top && ry < bottom) row(g, font, s, x, ry, w, mx, my, tip);
            ry += ROW;
        }
    }

    private void row(GuiGraphicsExtractor g, Font font, RiftStep s, int x, int y, int w, int mx, int my, Chrome.Tip tip) {
        boolean over = Chrome.contains(x + 6, y, w - 12, ROW, mx, my), box = over && mx < x + 30, now = s == RiftGuide.current(), done = RiftGuide.done(s);
        float hot = anim(s.id()).to(over ? 1 : 0, Theme.EASE_FAST);
        if (now) Draw.roundedRect(g, x + 6, y, w - 12, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .16f));
        if (hot > .02f) Draw.roundedRect(g, x + 6, y, w - 12, ROW, Theme.RADIUS_SM, Draw.alpha(Theme.hover(), .6f * hot));
        int bx = x + 13, by = y + (ROW - BOX) / 2;
        Draw.box(g, bx, by, BOX, BOX, 3, done ? Draw.alpha(Theme.pos(), .25f) : Draw.alpha(Theme.input(), .9f), done ? Theme.pos() : box ? Theme.accent() : Theme.borderHot());
        if (done) Draw.check(g, bx + 1, by + 1, Theme.pos());
        String tag = now ? "Now" : RiftGuide.skipped(s) ? "Skipped" : over && !box ? "Guide me" : s.optional() ? "Optional" : "";
        int tw = tag.isEmpty() ? 0 : font.width(tag) + 8;
        Draw.text(g, font, Draw.fit(font, s.title(), w - 48 - tw), x + 29, y + 5, now ? Theme.accent() : done ? Theme.dim() : Theme.text());
        if (tw > 0) Draw.textRight(g, font, tag, x + w - 14, y + 5, now || over ? Theme.accent() : Theme.dim());
        if (over) tip.offer(s.id() + box, box ? done ? "Untick this step" : "Tick this step off" : String.join(" ", s.lines()) + " Fastest: " + s.fast());
    }

    // ── clicking ──────────────────────────────────────────────────────────────

    /** True when the settings were asked for. */
    public boolean click(Font font, int x, int y, int w, int mx, int my) {
        for (int i = 0; i < TABS.length; i++) if (Chrome.contains(tabX(x, w, i), y, tabW(w), TAB_H, mx, my)) {
            onSouls = i == 1;
            return false;
        }
        y += TAB_H + GAP;
        if (onSouls) {
            souls.click(font, x, y, w, mx, my);
            return false;
        }
        int h = hero(null, font, x, y, w), by = y + h - PAD - BUTTON_H;
        for (int i = 0; i < BUTTONS.length; i++) if (Chrome.contains(buttonX(x, w, i), by, buttonW(w), BUTTON_H, mx, my)) {
            switch (i) {
                case 0 -> RiftGuide.finish();
                case 1 -> RiftGuide.skip();
                case 2 -> RiftGuide.back();
                default -> { return true; }
            }
            open = null;
            return false;
        }
        y += h + GAP;
        for (RiftStep.Chapter c : RiftGuide.chapters()) {
            boolean opened = opened(c);
            if (Chrome.contains(x, y, w, CHAPTER_H, mx, my)) {
                // The number is the whole chapter's box.
                if (mx < x + 30) {
                    open = c.id();
                    int[] p = RiftGuide.progress(c.steps());
                    RiftGuide.set(c, p[0] < p[1]);
                } else open = opened ? "" : c.id();
                return false;
            }
            y += CHAPTER_H;
            if (opened) {
                y += 2;
                for (RiftStep s : rows(c)) {
                    if (Chrome.contains(x + 6, y, w - 12, ROW, mx, my)) {
                        open = c.id();
                        if (mx < x + 30) RiftGuide.set(s, !RiftGuide.done(s));
                        else RiftGuide.pick(s);
                        return false;
                    }
                    y += ROW;
                }
                y += 6;
            }
            y += GAP;
        }
        return false;
    }
}
