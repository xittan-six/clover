package com.clover.hud;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reads an animated GIF one frame at a time.
 *
 * Only the file's own bytes and one full picture are kept, not every frame: a few seconds of
 * a large GIF unpacked is hundreds of megabytes, and unpacking the next frame while this one
 * shows takes a few milliseconds. Frames come in order and start again after the last.
 *
 * Not safe to share between threads; {@link Gifs} only ever uses one from its own.
 */
public final class GifDecoder {

    /** A picture bigger than this is refused rather than taking the game's memory with it. */
    private static final long MAX_PIXELS = 4096L * 4096L;

    private record Frame(int x, int y, int w, int h, int delay, int disposal, int transparent,
                         boolean interlaced, int[] palette, int data) { }

    private final byte[] b;
    private final List<Frame> frames = new ArrayList<>();
    public final int width, height;
    private final int[] canvas;
    private int[] saved;
    private int index;
    private int at;

    public GifDecoder(byte[] bytes) throws IOException {
        b = bytes;
        if (b.length < 13 || b[0] != 'G' || b[1] != 'I' || b[2] != 'F') throw new IOException("not a GIF");
        width = u16(6);
        height = u16(8);
        if (width == 0 || height == 0) throw new IOException("empty picture");
        if ((long) width * height > MAX_PIXELS) throw new IOException("picture too big");
        int flags = u8(10);
        at = 13;
        int[] global = (flags & 0x80) != 0 ? palette(2 << (flags & 7)) : null;
        try {
            parse(global);
        } catch (IndexOutOfBoundsException cutShort) {
            // A download that stopped early still has the frames it got to.
        }
        if (frames.isEmpty()) throw new IOException("no frames");
        canvas = new int[width * height];
    }

    public int count() { return frames.size(); }

    private int u8(int i) { return b[i] & 255; }
    private int u16(int i) { return u8(i) | u8(i + 1) << 8; }

    private int[] palette(int n) {
        int[] p = new int[256];
        Arrays.fill(p, 0xFF000000);
        for (int i = 0; i < n; i++, at += 3) p[i] = 0xFF000000 | u8(at) << 16 | u8(at + 1) << 8 | u8(at + 2);
        return p;
    }

    private void skipBlocks() {
        while (true) {
            int n = u8(at++);
            if (n == 0) return;
            at += n;
        }
    }

    private void parse(int[] global) {
        int delay = 100, disposal = 0, transparent = -1;
        while (true) {
            int kind = u8(at++);
            if (kind == 0x3B) return;
            if (kind == 0x21) {
                int label = u8(at++);
                if (label == 0xF9 && u8(at) >= 4) {
                    int f = u8(at + 1), hundredths = u16(at + 2);
                    // Browsers show a frame marked 0 or 1 hundredths for a tenth of a second, and
                    // GIFs are made expecting it.
                    delay = hundredths <= 1 ? 100 : hundredths * 10;
                    disposal = f >> 2 & 7;
                    transparent = (f & 1) != 0 ? u8(at + 4) : -1;
                }
                skipBlocks();
            } else if (kind == 0x2C) {
                int x = u16(at), y = u16(at + 2), w = u16(at + 4), h = u16(at + 6), f = u8(at + 8);
                at += 9;
                int[] own = (f & 0x80) != 0 ? palette(2 << (f & 7)) : global;
                int data = at++;
                skipBlocks();
                if (w > 0 && h > 0 && own != null && (long) w * h <= MAX_PIXELS)
                    frames.add(new Frame(x, y, w, h, delay, disposal, transparent, (f & 0x40) != 0, own, data));
                delay = 100;
                disposal = 0;
                transparent = -1;
            } else if (kind != 0) {
                return;     // Junk after the last frame: what came before it still plays.
            }
        }
    }

    /** How long the frame {@link #next} last returned should show, in milliseconds. */
    public int delay() { return frames.get((index + frames.size() - 1) % frames.size()).delay(); }

    /** The next whole picture as ARGB, width by height. The same array every time: copy it to keep it. */
    public int[] next() {
        if (index == 0) Arrays.fill(canvas, 0);
        else {
            Frame p = frames.get(index - 1);
            if (p.disposal() == 2) {
                for (int y = Math.max(0, p.y()); y < Math.min(height, p.y() + p.h()); y++) {
                    int from = y * width + Math.min(width, p.x());
                    Arrays.fill(canvas, from, y * width + Math.min(width, p.x() + p.w()), 0);
                }
            } else if (p.disposal() == 3 && saved != null) System.arraycopy(saved, 0, canvas, 0, canvas.length);
        }
        Frame f = frames.get(index);
        if (f.disposal() == 3) {
            if (saved == null) saved = new int[canvas.length];
            System.arraycopy(canvas, 0, saved, 0, canvas.length);
        }
        byte[] px = new byte[f.w() * f.h()];
        int got = unpack(f, px);
        int i = 0;
        int[] starts = f.interlaced() ? new int[]{0, 4, 2, 1} : new int[]{0}, steps = f.interlaced() ? new int[]{8, 8, 4, 2} : new int[]{1};
        for (int pass = 0; pass < starts.length; pass++) {
            for (int row = starts[pass]; row < f.h(); row += steps[pass]) {
                int y = f.y() + row;
                for (int col = 0; col < f.w(); col++, i++) {
                    if (i >= got) { index = (index + 1) % frames.size(); return canvas; }
                    int c = px[i] & 255, x = f.x() + col;
                    if (c != f.transparent() && x < width && y < height) canvas[y * width + x] = f.palette()[c];
                }
            }
        }
        index = (index + 1) % frames.size();
        return canvas;
    }

    private final short[] prefix = new short[4096];
    private final byte[] suffix = new byte[4096], stack = new byte[4097];

    /** LZW, as GIF does it. Returns how many pixels there were, fewer than asked for in a damaged file. */
    private int unpack(Frame f, byte[] out) {
        int p = f.data(), min = u8(p++), n = 0;
        if (min < 1 || min > 11) return 0;
        int clear = 1 << min, end = clear + 1, next = clear + 2, size = min + 1, old = -1, first = 0;
        for (int i = 0; i < clear; i++) suffix[i] = (byte) i;
        int bits = 0, have = 0, left = 0;
        while (n < out.length) {
            while (have < size) {
                if (left == 0) {
                    if (p >= b.length || (left = u8(p++)) == 0) return n;
                }
                if (p >= b.length) return n;
                bits |= u8(p++) << have;
                have += 8;
                left--;
            }
            int code = bits & (1 << size) - 1;
            bits >>>= size;
            have -= size;
            if (code == clear) {
                size = min + 1;
                next = clear + 2;
                old = -1;
                continue;
            }
            if (code == end) return n;
            if (old < 0) {
                if (code >= clear) return n;
                out[n++] = (byte) (first = code);
                old = code;
                continue;
            }
            if (code > next) return n;
            int in = code, top = 0;
            if (code == next) {         // The one code that can be used before it is written down.
                stack[top++] = (byte) first;
                code = old;
            }
            while (code >= clear) {
                stack[top++] = suffix[code];
                code = prefix[code];
            }
            first = code;
            out[n++] = (byte) first;
            while (top > 0 && n < out.length) out[n++] = stack[--top];
            if (next < 4096) {
                prefix[next] = (short) old;
                suffix[next] = (byte) first;
                next++;
                if (next == 1 << size && size < 12) size++;
            }
            old = in;
        }
        return n;
    }
}
