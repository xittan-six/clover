package com.clover.hud;

import com.clover.Config;
import com.clover.CloverClient;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.sdl.SDLDialog;
import org.lwjgl.sdl.SDLError;
import org.lwjgl.sdl.SDL_DialogFileCallback;
import org.lwjgl.sdl.SDL_DialogFileFilter;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * GIFs from the player's computer, on the screen like any other readout.
 *
 * Each one is a {@link HudLayout} element, so moving, hiding, fading, pinning, undo and saved
 * layouts all come from Edit HUD. This class only adds, removes and plays them. A GIF is
 * copied into the config folder when added, so moving or deleting the original does nothing
 * to it. Pictures are unpacked on a thread of their own, a frame ahead of when they are
 * needed, and only while the GIF is being drawn.
 */
public final class Gifs {

    private Gifs() { }

    private static final String MODULE = "visual.gifs", PREFIX = "gif.";
    /** The longer side at 100%, in GUI pixels. */
    private static final int BASE = 96;
    private static final int MAX_TEXTURE = 1024;
    private static final long MAX_FILE = 100L << 20;

    private static boolean enabled = true, smooth = true;
    /** Live: the settings page reads this list, so a GIF's rows show as soon as it is added. */
    private static final List<Setting> settings = new ArrayList<>();
    private static final List<Gif> gifs = new ArrayList<>();
    private static int nextId;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Clover GIFs");
        t.setDaemon(true);
        return t;
    });

    // -- the module ----------------------------------------------------------------

    public static Module module() {
        settings.add(new Setting.Note("Your GIFs", Gifs::status));
        settings.add(new Setting.Action("Add a GIF", "Pick one or more GIFs from your computer.", "Choose", () -> choose(null)));
        settings.add(new Setting.Action("Move and resize", "Drag a GIF to move it. Scroll over it or drag its corner to resize it.", "Open", HudPlacementScreen::open));
        settings.add(Setting.Section.advanced("How GIFs are drawn."));
        settings.add(new Setting.Toggle("Smooth GIFs", "Softens a GIF that is drawn bigger than it is. Turn off for sharp pixel art.",
                () -> smooth, v -> smooth = v));
        return new Module(MODULE, "Screen GIFs", "Put your own GIFs on screen.",
                "General", () -> enabled, v -> enabled = v, settings);
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            for (Identifier old : retired) mc.getTextureManager().release(old);
            retired.clear();
        });
        HudElementRegistry.attachElementBefore(VanillaHudElements.PLAYER_LIST, Identifier.fromNamespaceAndPath("clover", "gifs"), (g, delta) -> {
            Minecraft mc = Minecraft.getInstance();
            if (!enabled || mc.gui.hud.isHidden() || mc.player == null) return;
            for (Gif gif : gifs) HudLayout.draw(gif.id, g, com.clover.ui.CloverFont.get(), false);
        });
    }

    /** Whether a HUD element is one of these. */
    public static boolean is(String id) { return id.startsWith(PREFIX); }

    private static String message = "";
    private static long messageAt;

    private static void say(String s) {
        message = s;
        messageAt = System.currentTimeMillis();
    }

    private static String status() {
        if (System.currentTimeMillis() - messageAt < 6000) return message;
        return gifs.isEmpty() ? "None yet. Choose one below, or drag a GIF file onto this window."
                : gifs.size() + (gifs.size() == 1 ? " GIF" : " GIFs") + " added. You can also drag GIF files onto this window.";
    }

    // -- adding and removing -----------------------------------------------------------

    private static volatile boolean choosing;

    /** Kept until the next pick: SDL may call it from another thread, any time after choose() returns. */
    private static SDL_DialogFileCallback picked;

    static void choose(Consumer<Added> then) {
        pick("GIF pictures", "gif", true, files -> add(files, then),
                () -> tell(then, null, "Couldn't open the file picker. Drag the GIF onto this window instead."));
    }

    /**
     * Opens the computer's own file picker, which answers later through a callback.
     * {@code then} may be called on any thread, {@code failed} on the game's.
     */
    public static void pick(String kind, String endings, boolean many, Consumer<List<Path>> then, Runnable failed) {
        if (choosing) return;
        choosing = true;
        ByteBuffer name = MemoryUtil.memUTF8(kind), pattern = MemoryUtil.memUTF8(endings);
        SDL_DialogFileFilter.Buffer types = SDL_DialogFileFilter.calloc(1);
        types.get(0).name(name).pattern(pattern);
        if (picked != null) picked.free();
        picked = SDL_DialogFileCallback.create((userdata, list, filter) -> {
            try {
                // No list is an error, an empty one is a cancel.
                if (list == MemoryUtil.NULL) {
                    System.err.println("[Clover] no file picker: " + SDLError.SDL_GetError());
                    Minecraft.getInstance().execute(failed);
                    return;
                }
                List<Path> files = new ArrayList<>();
                for (long at = list, s; (s = MemoryUtil.memGetAddress(at)) != MemoryUtil.NULL; at += Pointer.POINTER_SIZE)
                    files.add(Path.of(MemoryUtil.memUTF8(s)));
                then.accept(files);
            } finally {
                MemoryUtil.memFree(name);
                MemoryUtil.memFree(pattern);
                types.free();
                choosing = false;
            }
        });
        SDLDialog.SDL_ShowOpenFileDialog(picked, MemoryUtil.NULL, Minecraft.getInstance().getWindow().handle(), types, (ByteBuffer) null, many);
    }

    /** What came of adding a file: its element's id, or null when it could not be added, and words for the player. */
    public record Added(String id, String message) { }

    private static void tell(Consumer<Added> then, String id, String text) {
        say(text);
        if (then != null) then.accept(new Added(id, text));
    }

    /** Checks and copies each file, then puts it on the screen. {@code then} may be null. */
    public static void add(List<Path> files, Consumer<Added> then) {
        for (Path file : files) WORKER.execute(() -> {
            Minecraft mc = Minecraft.getInstance();
            String given = String.valueOf(file.getFileName());
            try {
                if (Files.size(file) > MAX_FILE) throw new IOException("bigger than 100 MB");
                byte[] bytes = Files.readAllBytes(file);
                GifDecoder decoder = new GifDecoder(bytes);
                Path to = free(given);
                Files.write(to, bytes);
                String name = strip(to.getFileName().toString());
                mc.execute(() -> {
                    Gif gif = new Gif(PREFIX + nextId++, name, to, decoder);
                    // An undone removal can leave an old place behind under this id.
                    HudLayout.reset(gif.id);
                    put(gif);
                    enabled = true;
                    tell(then, gif.id, "Added " + name);
                    Config.save(CloverClient.registry());
                });
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                String why = "not a GIF".equals(e.getMessage()) ? given + " isn't a GIF" : "Couldn't add " + given + ": " + e.getMessage();
                mc.execute(() -> tell(then, null, why));
            }
        });
    }

    private static Path folder() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("gifs");
    }

    private static String strip(String file) {
        return file.toLowerCase(Locale.ROOT).endsWith(".gif") ? file.substring(0, file.length() - 4) : file;
    }

    /** A name in the folder that is not taken: "cat.gif", then "cat 2.gif". */
    private static Path free(String given) throws IOException {
        Files.createDirectories(folder());
        String name = strip(given).replaceAll("[^\\p{L}\\p{N} ._()\\-]", "").trim();
        if (name.length() > 40) name = name.substring(0, 40).trim();
        if (name.isEmpty()) name = "gif";
        Path p = folder().resolve(name + ".gif");
        for (int i = 2; Files.exists(p); i++) p = folder().resolve(name + " " + i + ".gif");
        return p;
    }

    private static void put(Gif gif) {
        gifs.add(gif);
        // Side by side, so several added at once don't hide each other.
        int n = gifs.size() - 1;
        HudLayout.register(gif.id, gif.name, .3f + n % 5 * .1f, .3f + n / 5 % 4 * .12f, gif::draw);
        gif.rows = List.of(new Setting.Section(gif.name),
                new Setting.Toggle("Show " + gif.name, "Hide it for now without removing it.",
                        () -> !HudLayout.hidden(gif.id), v -> HudLayout.hidden(gif.id, !v)),
                new Setting.Slider(gif.name + " size", "How big it is on the screen.",
                        Math.round(HudLayout.minScale(gif.id) * 100), Math.round(HudLayout.maxScale(gif.id) * 100), 1,
                        () -> Math.round(HudLayout.scale(gif.id) * 100), v -> HudLayout.setScale(gif.id, (float) v / 100f), "%"),
                new Setting.Slider(gif.name + " speed", "100% is the GIF's own speed.",
                        25, 400, 5, () -> gif.speed, v -> gif.speed = v, "%"),
                new Setting.Action("Remove " + gif.name, "Takes it off the screen for good. The file you added it from is not touched.",
                        "Remove", () -> remove(gif.id)));
        settings.addAll(gif.rows);
    }

    public static void remove(String id) {
        for (Gif gif : List.copyOf(gifs)) {
            if (!gif.id.equals(id)) continue;
            gifs.remove(gif);
            settings.removeAll(gif.rows);
            HudLayout.unregister(id);
            gif.close();
            say("Removed " + gif.name);
            // Only ever the copy this class made. On its thread, after any reading of it.
            WORKER.execute(() -> {
                try {
                    Files.deleteIfExists(gif.file);
                } catch (IOException e) {
                    System.err.println("[Clover] could not delete " + gif.file + ": " + e);
                }
            });
            Config.save(CloverClient.registry());
        }
    }

    // -- saving --------------------------------------------------------------------

    public static void save(Properties p) {
        for (Gif gif : gifs) {
            p.setProperty(PREFIX + "file." + gif.id.substring(PREFIX.length()), gif.file.getFileName().toString());
        }
    }

    /** Before the HUD's own places are read, which are only read for elements that exist. */
    public static void load(Properties p) {
        String key = PREFIX + "file.";
        p.stringPropertyNames().stream().filter(s -> s.startsWith(key) && s.substring(key.length()).matches("\\d{1,8}"))
                .map(s -> Integer.parseInt(s.substring(key.length()))).sorted().forEach(n -> {
                    nextId = Math.max(nextId, n + 1);
                    String name = p.getProperty(key + n);
                    if (name.contains("/") || name.contains("\\")) return;
                    Path file = folder().resolve(name);
                    if (Files.isRegularFile(file)) put(new Gif(PREFIX + n, strip(name), file, null));
                });
    }

    // -- playing -------------------------------------------------------------------

    /** Textures replaced this frame. Something already drawn may still use one, so they go at the next tick. */
    private static final List<Identifier> retired = new ArrayList<>();
    private static int textures;

    /** A frame ready to show: pixels as the graphics card wants them, already shrunk to about the size drawn. */
    private record Ready(int[] abgr, int w, int h, int delay, int shrink) { }

    private static final class Texture extends DynamicTexture {
        private Boolean soft;

        Texture(int w, int h) {
            super(() -> "clover gif", new NativeImage(w, h, false));
        }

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

    private static final class Gif {
        final String id, name;
        final Path file;
        List<Setting> rows = List.of();
        double speed = 100;

        /** Only the worker touches this once the GIF is made. */
        private GifDecoder decoder;
        /** The shape, known once the file has been read. */
        private volatile int w, h, frames;
        private volatile Ready ready;
        private volatile boolean busy, failed, closed;

        private Texture texture;
        private Identifier textureId;
        private int texW, texH, shrink;
        private long due;

        Gif(String id, String name, Path file, GifDecoder decoder) {
            this.id = id;
            this.name = name;
            this.file = file;
            this.decoder = decoder;
            if (decoder != null) shape(decoder);
            // The shape decides where it goes on screen, so read it now rather than when first drawn.
            else WORKER.execute(this::open);
        }

        private void shape(GifDecoder d) {
            frames = d.count();
            h = d.height;
            w = d.width;
        }

        private void open() {
            try {
                decoder = new GifDecoder(Files.readAllBytes(file));
                shape(decoder);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                failed = true;
                System.err.println("[Clover] could not read " + file + ": " + e);
            }
        }

        int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
            int long_ = Math.max(w, h);
            if (long_ == 0) return new int[]{BASE, BASE};
            int dw = Math.max(1, Math.round(BASE * w / (float) long_)), dh = Math.max(1, Math.round(BASE * h / (float) long_));
            int[] size = {dw, dh};
            if (g == null || failed || closed) return size;
            play(long_);
            if (textureId != null) {
                texture.soft(smooth);
                g.blit(RenderPipelines.GUI_TEXTURED, textureId, x, y, 0f, 0f, dw, dh, dw, dh, dw, dh,
                        Math.round(Draw.opacity() * 255) << 24 | 0xFFFFFF);
            }
            return size;
        }

        /** Shows the next frame when it is time, and asks for the one after. */
        private void play(int long_) {
            // Shrunk by a whole number to no less than it covers on the screen: less to send to the
            // graphics card each frame, and a big GIF drawn small stays clean instead of sparkling.
            double covers = BASE * HudLayout.scale(id) * Minecraft.getInstance().getWindow().getGuiScale();
            int want = Math.max(1, Math.max((int) (long_ / Math.max(1, covers)), (long_ + MAX_TEXTURE - 1) / MAX_TEXTURE));
            long now = System.nanoTime();
            Ready r = ready;
            if (r != null && (texture == null || now >= due || frames == 1)) {
                if (texture == null || r.w() != texW || r.h() != texH) {
                    if (textureId != null) retired.add(textureId);
                    texture = new Texture(texW = r.w(), texH = r.h());
                    textureId = Identifier.fromNamespaceAndPath("clover", "dynamic/gif_" + textures++);
                    Minecraft.getInstance().getTextureManager().register(textureId, texture);
                }
                texture.show(r.abgr());
                shrink = r.shrink();
                long length = (long) (r.delay() * 1_000_000L * 100 / speed);
                // On from when it was due, so the speed is right whatever the frame rate; but after
                // a pause (hidden, a loading screen) from now, not racing to catch up.
                due = now - due < length ? due + length : now + length;
                ready = null;
            }
            // A still picture is only made again when its size on the screen calls for it.
            if (ready == null && !busy && (frames > 1 || texture == null || shrink != want)) {
                busy = true;
                WORKER.execute(() -> prepare(want));
            }
        }

        private void prepare(int by) {
            try {
                if (closed || decoder == null) return;
                int[] argb = decoder.next();
                int tw = Math.max(1, w / by), th = Math.max(1, h / by);
                ready = new Ready(shrink(argb, w, h, tw, th), tw, th, decoder.delay(), by);
            } catch (RuntimeException | OutOfMemoryError e) {
                failed = true;
                System.err.println("[Clover] could not play " + file + ": " + e);
            } finally {
                busy = false;
            }
        }

        void close() {
            closed = true;
            ready = null;
            if (textureId != null) retired.add(textureId);
            textureId = null;
            texture = null;
        }
    }

    /** ARGB to ABGR at another size, no bigger: each new pixel the average of those it covers. */
    public static int[] shrink(int[] src, int w, int h, int tw, int th) {
        int[] out = new int[tw * th];
        for (int ty = 0; ty < th; ty++) {
            int y0 = (int) ((long) ty * h / th), y1 = (int) ((long) (ty + 1) * h / th);
            for (int tx = 0; tx < tw; tx++) {
                int x0 = (int) ((long) tx * w / tw), x1 = (int) ((long) (tx + 1) * w / tw);
                // Weighed by how solid each is, so a faint edge neither turns solid nor tints the rest.
                long r = 0, g = 0, b = 0, solid = 0;
                for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
                    int c = src[y * w + x];
                    int a = c >>> 24;
                    r += (long) (c >> 16 & 255) * a; g += (long) (c >> 8 & 255) * a; b += (long) (c & 255) * a;
                    solid += a;
                }
                if (solid > 0) out[ty * tw + tx] = (int) (solid / ((x1 - x0) * (y1 - y0))) << 24 | (int) (b / solid) << 16 | (int) (g / solid) << 8 | (int) (r / solid);
            }
        }
        // See-through pixels take a neighbour's colour, or smoothing would draw a dark rim round
        // every cut-out shape.
        int[] full = out.clone();
        for (int y = 0; y < th; y++) for (int x = 0; x < tw; x++) {
            int i = y * tw + x;
            if (full[i] >>> 24 != 0) continue;
            int near = x > 0 && full[i - 1] >>> 24 != 0 ? full[i - 1] : x < tw - 1 && full[i + 1] >>> 24 != 0 ? full[i + 1]
                    : y > 0 && full[i - tw] >>> 24 != 0 ? full[i - tw] : y < th - 1 ? full[i + tw] : 0;
            out[i] = near & 0xFFFFFF;
        }
        return out;
    }
}
