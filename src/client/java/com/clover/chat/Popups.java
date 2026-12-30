package com.clover.chat;

import com.clover.hud.Pictures;
import com.clover.hud.Toast;
import com.clover.ui.Anim;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.MessagesScreen;
import com.clover.ui.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;

import java.util.ArrayList;
import java.util.List;

/** New messages at the bottom right: they slide in, stay long enough to read, and leave. Above the toasts, which share the corner. */
public final class Popups {
    private Popups() { }

    private static final long IN_MS = 240, OUT_MS = 260;
    private static final int W = 176, PAD = 8, FACE = 18, MARGIN = 10, GAP = 5, MOST = 3, LINES = 4, PIC_H = 104;

    private record Popup(Chat.Talk in, Chat.Person who, Chat.Line line, String text, long born, long stay, Anim y) {
        long age() { return System.currentTimeMillis() - born; }
        boolean done() { return age() >= IN_MS + stay + OUT_MS; }
        float slide() {
            long age = age();
            if (age < IN_MS) return 1 - Anim.outQuint(age / (float) IN_MS);
            if (age < IN_MS + stay) return 0;
            return Anim.outCubic(Math.min(1, (age - IN_MS - stay) / (float) OUT_MS));
        }
    }

    private static final List<Popup> LIVE = new ArrayList<>();

    static void line(Chat.Talk in, Chat.Person who, Chat.Line line) {
        String text = !line.text.isEmpty() ? line.text : !line.picture || line.w > 0 ? "" : line.lost ? "Sent a picture that didn't come through" : "Sent a picture";
        // Long enough to read, and a GIF gets a second look.
        put(new Popup(in, who, line, text, System.currentTimeMillis(), (long) (Chat.seconds * 1000) + text.length() * 25L + (line.w > 0 ? 3000 : 0), new Anim()));
    }

    static void note(Chat.Person who, String text) {
        put(new Popup(who, who, null, text, System.currentTimeMillis(), (long) (Chat.seconds * 1000), new Anim()));
    }

    private static void put(Popup p) {
        LIVE.add(p);
        while (LIVE.size() > MOST) LIVE.removeFirst();
    }

    static void drop(Chat.Talk in) { LIVE.removeIf(p -> p.in == in); }
    static void clear() { LIVE.clear(); }

    /** A picture's size in a box, never blown up more than half again. */
    public static int[] fit(int w, int h, int mostW, int mostH) {
        int scale = Minecraft.getInstance().getWindow().getGuiScale();
        float by = Math.min(Math.min(mostW / (float) w, mostH / (float) h), Math.max(1.5f / scale, .5f));
        return new int[]{Math.max(12, Math.round(w * by)), Math.max(12, Math.round(h * by))};
    }

    public static void draw(GuiGraphicsExtractor g) {
        com.clover.ui.TextAreas.push(com.clover.ui.TextAreas.Area.MESSAGES);
        try {
            all(g);
        } finally {
            com.clover.ui.TextAreas.pop();
        }
    }

    private static void all(GuiGraphicsExtractor g) {
        if (LIVE.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        LIVE.removeIf(p -> p.done() || mc.gui.screen() instanceof MessagesScreen s && s.reading(p.in));
        if (LIVE.isEmpty() || mc.player == null || mc.gui.hud.isHidden()) return;
        Font font = CloverFont.get();
        int sw = mc.getWindow().getGuiScaledWidth(), sh = mc.getWindow().getGuiScaledHeight();
        int stack = Toast.height();
        for (int i = LIVE.size() - 1; i >= 0; i--) {
            Popup p = LIVE.get(i);
            int w = Math.min(W, sw - MARGIN * 2);
            List<String> lines = p.text.isEmpty() ? List.of() : Draw.wrap(font, p.text, w - PAD * 2 - FACE - 7, LINES);
            int[] pic = p.line != null && p.line.w > 0 ? fit(p.line.w, p.line.h, w - PAD * 2, Math.min(PIC_H, sh / 3)) : null;
            int h = PAD * 2 + Math.max(FACE, 11 + lines.size() * 10) + (pic == null ? 0 : pic[1] + 6);
            float want = sh - MARGIN - h - stack;
            stack += h + GAP;
            // Off the top there is nothing to read.
            if (want < 4) continue;
            draw(g, font, p, sw, Math.round(p.y.to(want, Theme.EASE_FAST)), w, h, lines, pic);
        }
    }

    private static void draw(GuiGraphicsExtractor g, Font font, Popup p, int sw, int y, int w, int h, List<String> lines, int[] pic) {
        float slide = p.slide(), alpha = 1 - slide;
        if (alpha <= .01f) return;
        int x = Math.round(sw - MARGIN - w + slide * (w + MARGIN));
        float old = Draw.opacity(Draw.opacity() * alpha);
        try {
            Draw.shadow(g, x, y, w, h, Theme.RADIUS, .8f);
            Draw.roundedRect(g, x, y, w, h, Theme.RADIUS, Draw.alpha(Theme.surface(), .97f));
            Draw.gradient(g, x, y, Math.min(w, 80), h, Theme.RADIUS, Draw.alpha(Theme.accent(), .12f), Draw.alpha(Theme.accent(), 0f), false);
            Draw.roundedRing(g, x, y, w, h, Theme.RADIUS, Theme.border());
            Draw.rect(g, x + Theme.RADIUS, y + 1, w - Theme.RADIUS * 2, 1, Draw.alpha(Theme.text(), .07f));
            PlayerFaceExtractor.extractRenderState(g, p.who.face(), x + PAD, y + PAD, FACE);
            int tx = x + PAD + FACE + 7, ty = y + PAD;
            int room = w - PAD * 2 - FACE - 7, line = lines.isEmpty() ? ty + 5 : ty;
            String name = Draw.fitBold(font, p.who.shown(), room);
            Draw.textBold(g, font, name, tx, line, Theme.accent());
            int left = room - Draw.boldWidth(font, name) - 5;
            if (p.in instanceof Chat.Group group && left > 20) Draw.text(g, font, Draw.fit(font, "in " + group.shown(), left), tx + room - left, line, Theme.dim());
            ty += 11;
            for (String l : lines) {
                Draw.text(g, font, l, tx, ty, Theme.text());
                ty += 10;
            }
            if (pic != null) {
                int py = y + h - PAD - pic[1];
                Pictures.drawHeld(g, p.line.key(), x + PAD, py, pic[0], pic[1]);
                Draw.roundedRing(g, x + PAD, py, pic[0], pic[1], 1, Theme.border());
            }
        } finally {
            Draw.opacity(old);
        }
    }
}
