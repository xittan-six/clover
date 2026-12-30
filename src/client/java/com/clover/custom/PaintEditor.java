package com.clover.custom;

import net.minecraft.util.Mth;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The texture being repainted, and what part of it is being changed.
 *
 * You pick what to change at one of three sizes: everything, one part (a colour family:
 * all the reds of a blade, every grey of a handle), or one exact colour (every pixel of
 * that shade). Then any colour from the picker moves the whole selection there, each shade
 * keeping how much lighter or darker it was than the one you are steering by, so shading
 * and shadows travel with the new colour instead of going flat.
 *
 * A recolour always works from the pixels as they were when the selection was made, so
 * dragging the picker around never compounds. Paint (the pencil) puts the picker's colour
 * on single pixels, in every animation frame at once.
 */
final class PaintEditor {

    static final int UNDO = 40;
    static final float GREY = .12f;

    enum Scope { NONE, ALL, PART, SHADE }

    /** One colour family: its shades from dark to light, and how many pixels use them. */
    record Part(String name, List<Integer> shades, int pixels) {
    }

    final Paint.Image original;
    Paint.Image img;
    List<Part> parts = List.of();
    Map<Integer, Integer> counts = new HashMap<>();
    boolean painting;
    int brush = 0xFFFFFFFF;
    /** Changed since it was opened, so it needs saving. */
    boolean dirty;
    /** Cleared back to the item's own texture: delete the saved repaint on close. */
    boolean cleared;

    Scope scope = Scope.NONE;
    int part = -1;
    Set<Integer> selection = Set.of();
    private Paint.Image base;
    private int reference, target;
    /** How the texture was turned since it was opened or a picture was put on: mirrored first, then quarter turns to the right. */
    private boolean mirrored;
    private int turns;
    private record Step(Paint.Image img, boolean mirrored, int turns) { }
    private final Deque<Step> undo = new ArrayDeque<>();

    PaintEditor(Paint.Image start, Paint.Image original) {
        this.original = original;
        this.img = start.copy();
        refresh();
    }

    // ── what the texture is made of ──────────────────────────────────────────

    /** Recounts the colours and regroups them into parts, biggest part first. */
    void refresh() {
        counts = new HashMap<>();
        for (int c : img.argb) {
            if (((c >>> 24) & 255) < 16) continue;
            counts.merge(0xFF000000 | (c & 0xFFFFFF), 1, Integer::sum);
        }
        // Chromatic colours join a part when their hue is near one already in it; greys are one part.
        List<List<Integer>> groups = new ArrayList<>();
        List<Integer> greys = new ArrayList<>();
        List<Integer> colours = new ArrayList<>(counts.keySet());
        colours.sort((a, b) -> Float.compare(hsv(a)[0], hsv(b)[0]));
        for (int c : colours) {
            float[] h = hsv(c);
            if (h[1] < GREY) { greys.add(c); continue; }
            List<Integer> into = null;
            for (List<Integer> g : groups) {
                for (int m : g) if (hueGap(hsv(m)[0], h[0]) < .045f) { into = g; break; }
                if (into != null) break;
            }
            if (into == null) groups.add(into = new ArrayList<>());
            into.add(c);
        }
        if (!greys.isEmpty()) groups.add(greys);
        List<Part> out = new ArrayList<>();
        for (List<Integer> g : groups) {
            g.sort((a, b) -> Float.compare(hsv(a)[2], hsv(b)[2]));
            int px = 0;
            for (int c : g) px += counts.get(c);
            out.add(new Part(name(g), g, px));
        }
        out.sort((a, b) -> b.pixels() - a.pixels());
        parts = out;
    }

    /** "Red", "Grey", "Dark blue": what a part looks like, from its most used shade. */
    private String name(List<Integer> shades) {
        int main = shades.get(0);
        for (int c : shades) if (counts.get(c) > counts.get(main)) main = c;
        float[] h = hsv(main);
        if (h[1] < GREY) return h[2] < .2f ? "Black" : h[2] > .85f ? "White" : "Grey";
        String[] names = {"Red", "Orange", "Yellow", "Lime", "Green", "Teal", "Cyan", "Blue", "Purple", "Magenta", "Pink", "Red"};
        float[] at = {.03f, .1f, .18f, .25f, .4f, .47f, .53f, .7f, .78f, .87f, .95f, 1.01f};
        String n = "Red";
        for (int i = 0; i < at.length; i++) if (h[0] < at[i]) { n = names[i]; break; }
        return h[2] < .35f ? "Dark " + n.toLowerCase() : n;
    }

    private static float hueGap(float a, float b) {
        float d = Math.abs(a - b);
        return Math.min(d, 1 - d);
    }

    // ── choosing what to change ──────────────────────────────────────────────

    void selectAll() {
        select(Scope.ALL, -1, new HashSet<>(counts.keySet()), steering(counts.keySet()));
    }

    void selectPart(int i) {
        if (i < 0 || i >= parts.size()) return;
        select(Scope.PART, i, new HashSet<>(parts.get(i).shades()), steering(parts.get(i).shades()));
    }

    void selectShade(int argb) {
        int c = 0xFF000000 | (argb & 0xFFFFFF);
        if (!counts.containsKey(c)) return;
        int p = partOf(c);
        select(Scope.SHADE, p, Set.of(c), c);
    }

    int partOf(int c) {
        for (int i = 0; i < parts.size(); i++) if (parts.get(i).shades().contains(c)) return i;
        return -1;
    }

    /**
     * The colour the picker steers by: the most used one, and for a mixed selection the
     * most used colourful one, so moving "everything" turns the main colour, not an outline.
     */
    private int steering(java.util.Collection<Integer> in) {
        int best = 0, bestN = -1;
        boolean colourful = false;
        for (int c : in) {
            boolean chroma = hsv(c)[1] >= GREY;
            int n = counts.getOrDefault(c, 0);
            if (chroma && !colourful || chroma == colourful && n > bestN) { best = c; bestN = n; colourful = chroma; }
        }
        return best;
    }

    private void select(Scope s, int p, Set<Integer> sel, int ref) {
        scope = s;
        part = p;
        selection = sel;
        base = img.copy();
        reference = ref;
        target = ref;
    }

    boolean selected(int c) {
        return scope != Scope.NONE && selection.contains(0xFF000000 | (c & 0xFFFFFF));
    }

    int selectedColour() {
        return scope == Scope.NONE ? 0xFFFFFFFF : target;
    }

    // ── edits ────────────────────────────────────────────────────────────────

    /** Call before an edit begins (a press, not every drag step), so Undo steps back one action. */
    void snapshot() {
        undo.push(new Step(img.copy(), mirrored, turns));
        while (undo.size() > UNDO) undo.removeLast();
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    void undo() {
        if (undo.isEmpty()) return;
        Step back = undo.pop();
        img = back.img();
        mirrored = back.mirrored();
        turns = back.turns();
        dirty = true;
        cleared = false;
        refresh();
        scope = Scope.NONE;
        selection = Set.of();
    }

    /** The selection moved so its steering colour becomes this one, worked out from the pixels at the pick. */
    void recolour(int to) {
        if (scope == Scope.NONE || base == null) return;
        target = 0xFF000000 | (to & 0xFFFFFF);
        float[] from = hsv(reference), dest = hsv(target);
        for (int i = 0; i < base.argb.length; i++) {
            int c = base.argb[i];
            int rgb = 0xFF000000 | (c & 0xFFFFFF);
            img.argb[i] = selection.contains(rgb) ? (c & 0xFF000000) | (shift(rgb, from, dest) & 0xFFFFFF) : c;
        }
        dirty = true;
        cleared = false;
    }

    /**
     * After a recolour: the colours are new, so the parts are counted again and the same
     * kind of selection is made over the new colours.
     */
    void settle() {
        Scope was = scope;
        int c = target;
        float[] from = hsv(reference), dest = hsv(target);
        Set<Integer> moved = new LinkedHashSet<>();
        for (int s : selection) moved.add(0xFF000000 | shift(s, from, dest));
        refresh();
        switch (was) {
            case ALL -> selectAll();
            case PART -> {
                int p = partOf(c);
                if (p >= 0) selectPart(p);
                else select(Scope.PART, -1, moved, c);
            }
            case SHADE -> selectShade(c);
            default -> { }
        }
    }

    /**
     * One shade moved the way the steering colour moved: the hue turns by the same amount,
     * saturation and value scale by the same ratio (or shift, near zero, where a ratio
     * would blow up), so lighter stays lighter and darker stays darker. Greys under a
     * colourful steer stay grey: outlines keep being outlines.
     */
    static int shift(int c, float[] from, float[] to) {
        float[] h = hsv(c);
        if (from[1] >= GREY && h[1] < GREY) {
            float val = from[2] < .15f ? h[2] + to[2] - from[2] : h[2] * to[2] / from[2];
            return Mth.hsvToRgb(h[0], h[1], Mth.clamp(val * .5f + h[2] * .5f, 0, 1));
        }
        float hue = from[1] < GREY ? to[0] : (h[0] + to[0] - from[0] + 1f) % 1f;
        float sat = from[1] < GREY ? Math.min(1, to[1] * (0.6f + h[1] * 4))
                : from[1] < .15f ? h[1] + to[1] - from[1] : h[1] * to[1] / from[1];
        float val = from[2] < .15f ? h[2] + to[2] - from[2] : h[2] * to[2] / from[2];
        return Mth.hsvToRgb(hue, Mth.clamp(sat, 0, 1), Mth.clamp(val, 0, 1));
    }

    /** The brush on one pixel of the first frame, and the same pixel in every other frame. */
    void paint(int x, int y) {
        if (x < 0 || y < 0 || x >= img.w || y >= img.h) return;
        for (int f = 0; f < img.frames; f++) img.argb[(f * img.h + y) * img.w + x] = brush;
        dirty = true;
        cleared = false;
    }

    /** Clears one pixel to fully transparent in every frame, the item's own pixels too. */
    void erase(int x, int y) {
        if (x < 0 || y < 0 || x >= img.w || y >= img.h) return;
        for (int f = 0; f < img.frames; f++) img.argb[(f * img.h + y) * img.w + x] = 0;
        dirty = true;
        cleared = false;
    }

    /**
     * After erasing: the colours are counted again, and any selection is dropped, because a
     * recolour works from the pixels as they were when it was picked and would bring the
     * erased ones back.
     */
    void settleErase() {
        refresh();
        scope = Scope.NONE;
        part = -1;
        selection = Set.of();
    }

    int pixel(int x, int y) {
        if (x < 0 || y < 0 || x >= img.w || y >= img.h) return 0;
        return img.argb[y * img.w + x];
    }

    /** A whole new picture in place of the texture. {@code again} is the same one made another way, which is no step to undo. */
    void picture(int[] argb, int side, boolean again) {
        if (!again) {
            snapshot();
            mirrored = false;
            turns = 0;
        }
        img = new Paint.Image(side, side, 1, argb, 1);
        // Made again, it stays the way round it was put.
        if (mirrored) img = turned(img, Turn.SIDEWAYS);
        for (int i = 0; i < turns; i++) img = turned(img, Turn.RIGHT);
        painting = false;
        scope = Scope.NONE;
        selection = Set.of();
        refresh();
        dirty = true;
        cleared = false;
    }

    enum Turn { LEFT, RIGHT, SIDEWAYS, OVER }

    /** The whole texture a quarter turn round, or mirrored, in every frame. False when it isn't square, so it can't turn. */
    boolean turn(Turn how) {
        boolean quarter = how == Turn.LEFT || how == Turn.RIGHT;
        if (quarter && img.w != img.h) return false;
        snapshot();
        img = turned(img, how);
        if (quarter) turns = (turns + (how == Turn.RIGHT ? 1 : 3)) % 4;
        else {
            turns = ((how == Turn.OVER ? 2 : 0) + 4 - turns) % 4;
            mirrored = !mirrored;
        }
        // The colours are the same ones, so what was selected still is.
        if (scope != Scope.NONE) base = img.copy();
        dirty = true;
        cleared = false;
        return true;
    }

    private static Paint.Image turned(Paint.Image from, Turn how) {
        Paint.Image to = from.copy();
        int w = from.w, h = from.h;
        for (int f = 0; f < from.frames; f++) for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int sx = switch (how) { case LEFT -> w - 1 - y; case RIGHT -> y; case SIDEWAYS -> w - 1 - x; case OVER -> x; };
            int sy = switch (how) { case LEFT -> x; case RIGHT -> h - 1 - x; case SIDEWAYS -> y; case OVER -> h - 1 - y; };
            to.argb[(f * h + y) * w + x] = from.argb[(f * h + sy) * w + sx];
        }
        return to;
    }

    /** Back to the item's own texture. */
    void clear() {
        snapshot();
        mirrored = false;
        turns = 0;
        img = original.copy();
        scope = Scope.NONE;
        selection = Set.of();
        refresh();
        dirty = true;
        cleared = true;
    }

    static float[] hsv(int rgb) {
        return Picker.hsv(rgb);
    }
}
