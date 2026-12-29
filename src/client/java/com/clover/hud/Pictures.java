package com.clover.hud;

import com.clover.ui.Draw;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Pictures and GIFs from the player's computer, to be drawn inside a box: behind the inventory,
 * one slot or the scoreboard. {@link Gifs} is the other user of moving pictures, as things on the screen.
 *
 * A file is copied into the config folder when chosen and known by its name there from then on,
 * so the same picture in ten places is read and played once.
 */
public final class Pictures {
    private Pictures() { }

    private static final long MAX_FILE = 100L << 20, MAX_PIXELS = 60_000_000;
    /** The longer side a still is kept at, and the longer side sent to the graphics card. */
    private static final int KEPT = 2048, MAX_STILL = 2048, MAX_MOVING = 1024;

    private static final Map<String, Picture> open = new HashMap<>();
    private static final List<Identifier> retired = new ArrayList<>();
    private static int textures;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Clover pictures");
        t.setDaemon(true);
        return t;
    });

    /** How a picture of another shape goes in its box. */
    public enum Fit { FILL, WHOLE, STRETCH }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            for (Identifier old : retired) mc.getTextureManager().release(old);
            retired.clear();
        });
    }

    private static Path folder() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("pictures");
    }

    /** Whether a saved name still has its file. Names never lead out of the folder. */
    public static boolean exists(String name) {
        return !name.isEmpty() && !name.contains("/") && !name.contains("\\") && Files.isRegularFile(folder().resolve(name));
    }

    /** The computer's file picker, then the same as {@link #add}. */
    public static void choose(Consumer<String> then, Consumer<String> failed) {
        Gifs.pick("Pictures and GIFs", "png;jpg;jpeg;bmp;gif", false, files -> {
            if (!files.isEmpty()) add(files.getFirst(), then, failed);
        }, () -> failed.accept("Couldn't open the file picker. Drag the picture onto this window instead."));
    }

    /** Checks and copies a file. {@code then} gets its name here, {@code failed} words for the player; both on the game's thread. */
    public static void add(Path file, Consumer<String> then, Consumer<String> failed) {
        WORKER.execute(() -> {
            Minecraft mc = Minecraft.getInstance();
            String given = String.valueOf(file.getFileName());
            try {
                if (Files.size(file) > MAX_FILE) throw new IOException("bigger than 100 MB");
                byte[] bytes = Files.readAllBytes(file);
                Picture picture = new Picture(bytes);
                Path to = free(given, picture.moving() ? ".gif" : ending(bytes));
                Files.write(to, bytes);
                String name = to.getFileName().toString();
                mc.execute(() -> {
                    open.put(name, picture);
                    then.accept(name);
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                String why = "not a picture".equals(e.getMessage()) ? given + " isn't a PNG, JPG or GIF" : "Couldn't add " + given + ": " + e.getMessage();
                mc.execute(() -> failed.accept(why));
            }
        });
    }

    private static String ending(byte[] b) {
        return b[0] == (byte) 0xFF ? ".jpg" : b[0] == 'B' ? ".bmp" : ".png";
    }

    private static Path free(String given, String ending) throws IOException {
        Files.createDirectories(folder());
        int dot = given.lastIndexOf('.');
        String name = (dot > 0 ? given.substring(0, dot) : given).replaceAll("[^\\p{L}\\p{N} _()\\-]", "").trim();
        if (name.length() > 40) name = name.substring(0, 40).trim();
        if (name.isEmpty()) name = "picture";
        Path p = folder().resolve(name + ending);
        for (int i = 2; Files.exists(p); i++) p = folder().resolve(name + " " + i + ending);
        return p;
    }

    /** Deletes the copy made here, once nothing shows it. The file it came from is not touched. */
    public static void delete(String name) {
        if (!exists(name)) return;
        Picture was = open.remove(name);
        if (was != null) was.close();
        Path file = folder().resolve(name);
        WORKER.execute(() -> {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                System.err.println("[Clover] could not delete " + file + ": " + e);
            }
        });
    }

    /**
     * Draws a picture in a box, cut to it. Nothing until it has been read.
     *
     * @param zoom 1 for as large as {@code fit} makes it, more to go closer
     * @param ax   which part shows when some is cut off, 0 the left to 1 the right; {@code ay} the same downwards
     */
    public static void draw(GuiGraphicsExtractor g, String name, int x, int y, int w, int h, Fit fit,
                            float zoom, float ax, float ay, float alpha, boolean smooth, float speed) {
        if (name.isEmpty() || w <= 0 || h <= 0) return;
        Picture p = open.get(name);
        if (p == null) {
            if (!exists(name)) return;
            open.put(name, p = new Picture(folder().resolve(name)));
        }
        p.draw(g, x, y, w, h, fit, Math.max(1f, zoom), ax, ay, alpha, smooth, speed);
    }

    // -- pictures from somewhere other than the folder -----------------------------------

    /** Reads a picture and keeps it under a name no file can have. Slow, so not for the game's thread. Returns its size. */
    public static int[] hold(String name, byte[] bytes) throws IOException {
        Picture p = new Picture(bytes);
        Minecraft.getInstance().execute(() -> {
            Picture was = open.put(HELD + name, p);
            if (was != null) was.close();
        });
        return new int[]{p.w, p.h};
    }

    public static void drawHeld(GuiGraphicsExtractor g, String name, int x, int y, int w, int h) {
        Picture p = open.get(HELD + name);
        if (p != null && w > 0 && h > 0) p.draw(g, x, y, w, h, Fit.FILL, 1, .5f, .5f, 1, true, 1);
    }

    public static void letGo(String name) {
        Picture was = open.remove(HELD + name);
        if (was != null) was.close();
    }

    private static final String HELD = "/held/";

    /** A still the right way up, as ARGB. */
    public record Still(int[] argb, int w, int h) { }

    public static Still still(byte[] bytes) throws IOException {
        Picture p = new Picture(bytes);
        if (p.still == null) throw new IOException("not a still");
        return new Still(p.still, p.w, p.h);
    }

    private record Ready(int[] abgr, int w, int h, int delay, int shrink) { }

    private static final class Texture extends DynamicTexture {
        private Boolean soft;

        Texture(int w, int h) { super(() -> "clover picture", new NativeImage(w, h, false)); }

        void soft(boolean on) {
            if (soft != null && soft == on) return;
            soft = on;
            sampler = RenderSystem.getSamplerCache().getClampToEdge(on ? FilterMode.LINEAR : FilterMode.NEAREST);
        }

        void show(int[] abgr) {
            MemoryUtil.memIntBuffer(getPixels().getPointer(), abgr.length).put(abgr);
            upload();
        }
    }

    private static final class Picture {
        /** One of these two, for a GIF or a still. */
        private GifDecoder decoder;
        private int[] still;
        private volatile int w, h, frames;
        private volatile Ready ready;
        private volatile boolean busy, failed, closed;

        private Texture texture;
        private Identifier id;
        private int texW, texH, shrink;
        private long due;
        /** The longer side in screen pixels, for the largest place it was drawn lately. */
        private float need;
        private long needAt;

        Picture(byte[] bytes) throws IOException { read(bytes); }

        Picture(Path file) {
            WORKER.execute(() -> {
                try {
                    read(Files.readAllBytes(file));
                } catch (IOException | RuntimeException | OutOfMemoryError e) {
                    failed = true;
                    System.err.println("[Clover] could not read " + file + ": " + e);
                }
            });
        }

        boolean moving() { return decoder != null; }

        private void read(byte[] b) throws IOException {
            if (b.length > 3 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
                decoder = new GifDecoder(b);
                frames = decoder.count();
                h = decoder.height;
                w = decoder.width;
                return;
            }
            ByteBuffer file = MemoryUtil.memAlloc(b.length);
            ByteBuffer pixels = null;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                file.put(b).flip();
                IntBuffer pw = stack.mallocInt(1), ph = stack.mallocInt(1), n = stack.mallocInt(1);
                if (!STBImage.stbi_info_from_memory(file, pw, ph, n)) throw new IOException("not a picture");
                if ((long) pw.get(0) * ph.get(0) > MAX_PIXELS) throw new IOException("picture too big");
                pixels = STBImage.stbi_load_from_memory(file, pw, ph, n, 4);
                if (pixels == null) throw new IOException("not a picture");
                int iw = pw.get(0), ih = ph.get(0);
                int[] abgr = new int[iw * ih];
                pixels.order(java.nio.ByteOrder.LITTLE_ENDIAN).asIntBuffer().get(abgr);
                int by = (Math.max(iw, ih) + KEPT - 1) / KEPT, sw = Math.max(1, iw / by), sh = Math.max(1, ih / by);
                // This turns ABGR into ARGB as well as the other way round: it only swaps the two ends.
                int[] argb = Gifs.shrink(abgr, iw, ih, sw, sh);
                int turn = turn(b);
                if (turn > 1) argb = turned(argb, sw, sh, turn);
                still = argb;
                frames = 1;
                h = turn >= 5 ? sw : sh;
                w = turn >= 5 ? sh : sw;
            } finally {
                if (pixels != null) STBImage.stbi_image_free(pixels);
                MemoryUtil.memFree(file);
            }
        }

        void draw(GuiGraphicsExtractor g, int x, int y, int bw, int bh, Fit fit, float zoom, float ax, float ay, float alpha, boolean smooth, float speed) {
            if (w == 0 || failed || closed) return;
            float shape = w / (float) h, box = bw / (float) bh;
            float seenW = 1, seenH = 1;
            if (fit == Fit.FILL) {
                if (shape > box) seenW = box / shape; else seenH = shape / box;
            } else if (fit == Fit.WHOLE) {
                int fw = shape > box ? bw : Math.max(1, Math.round(bh * shape)), fh = shape > box ? Math.max(1, Math.round(bw / shape)) : bh;
                x += (bw - fw) / 2;
                y += (bh - fh) / 2;
                bw = fw;
                bh = fh;
            }
            seenW /= zoom;
            seenH /= zoom;
            var pose = g.pose();
            float unit = Minecraft.getInstance().getWindow().getGuiScale() * (float) Math.hypot(pose.m00(), pose.m01());
            play(Math.max(bw * unit / seenW, bh * unit / seenH), speed);
            if (id == null) return;
            texture.soft(smooth);
            // The texture is said to be this many times larger than it is, so the part that shows need not be whole pixels.
            int fine = 64, tw = texW * fine, th = texH * fine;
            int sw = Math.max(1, Math.round(tw * seenW)), sh = Math.max(1, Math.round(th * seenH));
            g.blit(RenderPipelines.GUI_TEXTURED, id, x, y, (tw - sw) * ax, (th - sh) * ay, bw, bh, sw, sh, tw, th,
                    Math.round(Draw.opacity() * alpha * 255) << 24 | 0xFFFFFF);
        }

        private void play(float covers, float speed) {
            long now = System.nanoTime();
            if (covers >= need || now - needAt > 1_000_000_000L) {
                need = covers;
                needAt = now;
            }
            int longer = Math.max(w, h), max = frames > 1 ? MAX_MOVING : MAX_STILL;
            int want = Math.max(1, Math.max((int) (longer / Math.max(1, need)), (longer + max - 1) / max));
            Ready r = ready;
            if (r != null && (texture == null || now >= due || frames == 1)) {
                if (texture == null || r.w() != texW || r.h() != texH) {
                    if (id != null) retired.add(id);
                    texture = new Texture(texW = r.w(), texH = r.h());
                    id = Identifier.fromNamespaceAndPath("clover", "dynamic/picture_" + textures++);
                    Minecraft.getInstance().getTextureManager().register(id, texture);
                }
                texture.show(r.abgr());
                shrink = r.shrink();
                long length = (long) (r.delay() * 1_000_000L / Math.max(.05f, speed));
                due = now - due < length ? due + length : now + length;
                ready = null;
            }
            if (ready == null && !busy && (frames > 1 || texture == null || shrink != want)) {
                busy = true;
                WORKER.execute(() -> prepare(want));
            }
        }

        private void prepare(int by) {
            try {
                if (closed) return;
                int tw = Math.max(1, w / by), th = Math.max(1, h / by);
                int[] argb = decoder != null ? decoder.next() : still;
                ready = new Ready(Gifs.shrink(argb, w, h, tw, th), tw, th, decoder != null ? decoder.delay() : 0, by);
            } catch (RuntimeException | OutOfMemoryError e) {
                failed = true;
                System.err.println("[Clover] could not show a picture: " + e);
            } finally {
                busy = false;
            }
        }

        void close() {
            closed = true;
            ready = null;
            if (id != null) retired.add(id);
            id = null;
            texture = null;
        }
    }

    /** How a JPG says it was held: 1 upright to 8. Phones store a sideways picture and this number. */
    static int turn(byte[] b) {
        if (b.length < 4 || (b[0] & 255) != 0xFF || (b[1] & 255) != 0xD8) return 1;
        for (int at = 2; at + 4 < b.length && (b[at] & 255) == 0xFF; ) {
            int kind = b[at + 1] & 255, length = (b[at + 2] & 255) << 8 | b[at + 3] & 255;
            if (kind == 0xDA) break;
            int tiff = at + 10;
            if (kind == 0xE1 && tiff + 8 < b.length && b[at + 4] == 'E' && b[at + 5] == 'x' && b[at + 6] == 'i' && b[at + 7] == 'f') {
                ByteBuffer t = ByteBuffer.wrap(b).order(b[tiff] == 'I' ? java.nio.ByteOrder.LITTLE_ENDIAN : java.nio.ByteOrder.BIG_ENDIAN);
                long tags = tiff + (t.getInt(tiff + 4) & 0xFFFFFFFFL);
                if (tags + 2 > b.length) return 1;
                int count = t.getShort((int) tags) & 0xFFFF;
                for (int i = 0; i < count; i++) {
                    int tag = (int) tags + 2 + i * 12;
                    if (tag + 12 > b.length) return 1;
                    if (t.getShort(tag) != 0x0112) continue;
                    int v = t.getShort(tag + 8);
                    return v >= 1 && v <= 8 ? v : 1;
                }
                return 1;
            }
            at += 2 + length;
        }
        return 1;
    }

    private static int[] turned(int[] src, int w, int h, int turn) {
        int nw = turn >= 5 ? h : w, nh = turn >= 5 ? w : h;
        int[] out = new int[src.length];
        for (int y = 0; y < nh; y++) for (int x = 0; x < nw; x++) {
            int sx = switch (turn) { case 2, 3 -> w - 1 - x; case 5, 6 -> y; case 7, 8 -> w - 1 - y; default -> x; };
            int sy = switch (turn) { case 3, 4 -> h - 1 - y; case 5, 8 -> x; case 6, 7 -> h - 1 - x; default -> y; };
            out[y * nw + x] = src[sy * w + sx];
        }
        return out;
    }
}
