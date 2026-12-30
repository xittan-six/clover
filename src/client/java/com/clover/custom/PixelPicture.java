package com.clover.custom;

import java.util.ArrayDeque;
import java.util.Arrays;

/**
 * Turns any picture into a 16 by 16 item texture.
 *
 * A picture's plain background is cut away, what is left is fitted to the square, every pixel
 * becomes the average of what it covers, and the colours are gathered into a few, so it reads as
 * drawn for the game rather than as a blurred photo. A picture that is 16 by 16 already, or was
 * and has only been made bigger, is not converted at all: it goes in pixel for pixel.
 */
final class PixelPicture {
    static final int SIDE = 16;
    /** Bigger pictures are made this big first: far more than 16 pixels can show. */
    private static final int WORK = 384;

    private final int[] argb, cut;
    private final int w, h;
    /** Whether a background was found to cut away. */
    final boolean cuttable;
    /** It was drawn 16 by 16, so it is used as it is. */
    final boolean exact;

    PixelPicture(int[] source, int sw, int sh) {
        int step = Math.max(1, (int) Math.ceil(Math.max(sw, sh) / (double) WORK));
        exact = sw == SIDE && sh == SIDE || grid(source, sw, sh);
        if (exact) {
            argb = pick(source, sw, sh);
            w = h = SIDE;
        } else if (step > 1) {
            w = Math.max(1, sw / step);
            h = Math.max(1, sh / step);
            argb = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
                argb[y * w + x] = average(source, sw, sh, x * sw / (double) w, y * sh / (double) h, (x + 1) * sw / (double) w, (y + 1) * sh / (double) h, false);
        } else {
            argb = source;
            w = sw;
            h = sh;
        }
        cut = cutOut(argb, w, h);
        cuttable = cut != null;
    }

    /** Whether some of it is see-through, with or without its background. */
    boolean clear(boolean noBackground) {
        for (int c : noBackground && cuttable ? cut : argb) if (c >>> 24 < 128) return true;
        return false;
    }

    // ── the background ───────────────────────────────────────────────────────

    private static int far(int a, int b) {
        int r = (a >> 16 & 255) - (b >> 16 & 255), g = (a >> 8 & 255) - (b >> 8 & 255), l = (a & 255) - (b & 255);
        return r * r * 2 + g * g * 4 + l * l * 3;
    }

    /** The picture without the plain colour that surrounds it, or null when nothing plain does. */
    private static int[] cutOut(int[] argb, int w, int h) {
        for (int c : argb) if (c >>> 24 < 128) return null;
        if (w < 3 || h < 3) return null;
        int[] edge = new int[2 * (w + h) - 4];
        int n = 0;
        for (int x = 0; x < w; x++) { edge[n++] = argb[x]; edge[n++] = argb[(h - 1) * w + x]; }
        for (int y = 1; y < h - 1; y++) { edge[n++] = argb[y * w]; edge[n++] = argb[y * w + w - 1]; }
        final int near = 9 * 24 * 24;
        int back = 0, most = 0;
        for (int i = 0; i < n; i += Math.max(1, n / 64)) {
            int same = 0;
            for (int c : edge) if (far(c, edge[i]) < near) same++;
            if (same > most) {
                most = same;
                back = edge[i];
            }
        }
        if (most < n * .7) return null;
        int[] out = argb.clone();
        ArrayDeque<Integer> next = new ArrayDeque<>();
        boolean[] seen = new boolean[w * h];
        for (int i = 0; i < w * h; i++) {
            int x = i % w, y = i / w;
            if ((x == 0 || y == 0 || x == w - 1 || y == h - 1) && far(argb[i], back) < near) {
                seen[i] = true;
                next.add(i);
            }
        }
        int gone = 0;
        while (!next.isEmpty()) {
            int i = next.poll(), x = i % w, y = i / w;
            out[i] = 0;
            gone++;
            for (int k = 0; k < 4; k++) {
                int nx = x + (k == 0 ? 1 : k == 1 ? -1 : 0), ny = y + (k == 2 ? 1 : k == 3 ? -1 : 0), j = ny * w + nx;
                if (nx < 0 || ny < 0 || nx >= w || ny >= h || seen[j] || far(argb[j], back) >= near) continue;
                seen[j] = true;
                next.add(j);
            }
        }
        // All of it is one colour, or as good as.
        return gone > w * h * .97 ? null : out;
    }

    // ── the square ───────────────────────────────────────────────────────────

    /** Whether each sixteenth is one flat colour, as when a texture was only made bigger. */
    private static boolean grid(int[] argb, int w, int h) {
        if (w != h || w < SIDE * 2) return false;
        // Made bigger by an uneven amount or saved as a JPG, only the middle of each pixel is sure to be clean.
        return flat(argb, w, 0, 200) || w >= SIDE * 4 && flat(argb, w, .3, 500);
    }

    /** @param rim how much of each side of a sixteenth to leave out */
    private static boolean flat(int[] argb, int w, double rim, int near) {
        if (rim == 0 && w % SIDE != 0) return false;
        double cell = w / (double) SIDE;
        for (int cy = 0; cy < SIDE; cy++) for (int cx = 0; cx < SIDE; cx++) {
            int first = argb[(int) ((cy + .5) * cell) * w + (int) ((cx + .5) * cell)];
            for (int y = (int) Math.ceil((cy + rim) * cell); y < (cy + 1 - rim) * cell; y++) for (int x = (int) Math.ceil((cx + rim) * cell); x < (cx + 1 - rim) * cell; x++) {
                int c = argb[y * w + x];
                if (Math.abs((first >>> 24) - (c >>> 24)) > 12 || c >>> 24 >= 16 && far(first, c) > near) return false;
            }
        }
        return true;
    }

    /** One pixel from the middle of each sixteenth, see-through ones as see-through as they were. */
    private static int[] pick(int[] argb, int w, int h) {
        int[] out = new int[SIDE * SIDE];
        for (int y = 0; y < SIDE; y++) for (int x = 0; x < SIDE; x++) {
            int c = argb[(int) ((y + .5) * h / SIDE) * w + (int) ((x + .5) * w / SIDE)];
            out[y * SIDE + x] = c >>> 24 == 0 ? 0 : c;
        }
        return out;
    }

    /**
     * @param noBackground cut the plain background away, if there is one
     * @param fill         cover the whole square and lose the ends, rather than fit all of it in
     * @param colours      the most colours to use
     */
    int[] make(boolean noBackground, boolean fill, int colours) {
        int[] from = noBackground && cuttable ? cut : argb;
        if (exact) return from.clone();
        int x0 = w, y0 = h, x1 = 0, y1 = 0;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) if (from[y * w + x] >>> 24 >= 128) {
            x0 = Math.min(x0, x);
            y0 = Math.min(y0, y);
            x1 = Math.max(x1, x + 1);
            y1 = Math.max(y1, y + 1);
        }
        int[] out = new int[SIDE * SIDE];
        if (x1 <= x0) return out;
        double side = fill ? Math.min(x1 - x0, y1 - y0) : Math.max(x1 - x0, y1 - y0), step = side / SIDE;
        double left = (x0 + x1 - side) / 2, top = (y0 + y1 - side) / 2;
        for (int y = 0; y < SIDE; y++) for (int x = 0; x < SIDE; x++)
            out[y * SIDE + x] = average(from, w, h, left + x * step, top + y * step, left + (x + 1) * step, top + (y + 1) * step, true);
        gather(out, colours);
        return out;
    }

    private static final double[] LIGHT = new double[256];

    static {
        for (int i = 0; i < 256; i++) LIGHT[i] = Math.pow(i / 255.0, 2.2);
    }

    private static int dark(double v) { return Math.clamp(Math.round(Math.pow(Math.max(0, v), 1 / 2.2) * 255), 0, 255); }

    /** The colour of a rectangle of the picture, by how much of each pixel it covers. {@code hard} is there or not there. */
    private static int average(int[] argb, int w, int h, double x0, double y0, double x1, double y1, boolean hard) {
        double r = 0, g = 0, b = 0, a = 0, all = (x1 - x0) * (y1 - y0);
        for (int y = Math.max(0, (int) Math.floor(y0)); y < Math.min(h, Math.ceil(y1)); y++) for (int x = Math.max(0, (int) Math.floor(x0)); x < Math.min(w, Math.ceil(x1)); x++) {
            int c = argb[y * w + x];
            double part = (Math.min(x1, x + 1) - Math.max(x0, x)) * (Math.min(y1, y + 1) - Math.max(y0, y)) * (c >>> 24) / 255;
            if (part <= 0) continue;
            a += part;
            r += LIGHT[c >> 16 & 255] * part;
            g += LIGHT[c >> 8 & 255] * part;
            b += LIGHT[c & 255] * part;
        }
        double there = a / all;
        if (a <= 0 || hard && there < .4) return 0;
        return (hard ? 255 : Math.clamp(Math.round(there * 255), 0, 255)) << 24 | dark(r / a) << 16 | dark(g / a) << 8 | dark(b / a);
    }

    // ── fewer colours ────────────────────────────────────────────────────────

    /** Moves every pixel to the nearest of a few colours, chosen as far apart as the picture's own are. */
    private static void gather(int[] px, int most) {
        int[] solid = Arrays.stream(px).filter(c -> c != 0).toArray();
        if (Arrays.stream(solid).distinct().count() <= most) return;
        int[] to = new int[most];
        // From the middle colour outwards, always the one worst served so far.
        long r = 0, g = 0, b = 0;
        for (int c : solid) { r += c >> 16 & 255; g += c >> 8 & 255; b += c & 255; }
        int middle = 0xFF000000 | (int) (r / solid.length) << 16 | (int) (g / solid.length) << 8 | (int) (b / solid.length), have = 0;
        to[have++] = nearest(solid, solid.length, middle);
        while (have < most) {
            int worst = solid[0], off = -1;
            for (int c : solid) {
                int d = far(c, nearest(to, have, c));
                if (d > off) { off = d; worst = c; }
            }
            to[have++] = worst;
        }
        for (int round = 0; round < 8; round++) {
            long[][] sum = new long[most][4];
            for (int c : solid) {
                int at = index(to, most, c);
                sum[at][0] += c >> 16 & 255;
                sum[at][1] += c >> 8 & 255;
                sum[at][2] += c & 255;
                sum[at][3]++;
            }
            for (int i = 0; i < most; i++) if (sum[i][3] > 0) to[i] = 0xFF000000 | (int) (sum[i][0] / sum[i][3]) << 16 | (int) (sum[i][1] / sum[i][3]) << 8 | (int) (sum[i][2] / sum[i][3]);
        }
        for (int i = 0; i < px.length; i++) if (px[i] != 0) px[i] = nearest(to, most, px[i]);
    }

    private static int index(int[] of, int n, int c) {
        int best = 0;
        for (int i = 1; i < n; i++) if (far(of[i], c) < far(of[best], c)) best = i;
        return best;
    }

    private static int nearest(int[] of, int n, int c) { return of[index(of, n, c)]; }
}
