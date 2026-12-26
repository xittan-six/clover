package com.clover.custom;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.FaceInfo;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Repainted item textures, one per item.
 *
 * An edit starts from the sprite the item is drawn with right now (your texture pack's, or a
 * look picked on Skins) and is saved as a PNG under config/clover/paint. It is drawn from a
 * texture of its own: the item's model is resolved as usual, so it sits in the hand and the
 * slot as it always did, and only its quads are swapped for ones cut from the repaint. No
 * resource reload is needed, which is also what lets another player's repaint simply appear.
 */
public final class Paint {

    static final int MAX_SIDE = 64, MAX_FRAMES = 64;

    private Paint() {
    }

    private static Path root() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("paint");
    }

    /** A file-safe name for an item's key ("uuid:af9a…" -> "uuid_af9a…"). */
    static String fileKey(String styleKey) {
        return styleKey.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    // ── reading the sprite an item is drawn with ─────────────────────────────

    /** The pixels of a sprite: every animation frame stacked, as in its PNG. */
    public static final class Image {
        public final int w, h, frames;
        public final int[] argb;
        /** How many game ticks each frame shows for. */
        final int ticks;

        Image(int w, int h, int frames, int[] argb, int ticks) {
            this.w = w;
            this.h = h;
            this.frames = frames;
            this.argb = argb;
            this.ticks = ticks;
        }

        public int at(int x, int y) {
            return argb[y * w + x];
        }

        Image copy() {
            return new Image(w, h, frames, argb.clone(), ticks);
        }
    }

    /** Set while the editor reads an item's current sprite, so an older repaint is not read back as the base. */
    static boolean unpainted;

    /**
     * The sprite this item is drawn with now: the model resolved the way a slot does, its
     * particle sprite (which for a flat item is its one layer), read back from the pack
     * that won. Null for things with no single flat sprite to paint: heads, blocks.
     */
    static Image read(ItemStack stack) {
        if (stack.isEmpty() || stack.is(Items.PLAYER_HEAD)) return null;
        Minecraft mc = Minecraft.getInstance();
        ItemStackRenderState state = new ItemStackRenderState();
        unpainted = true;
        try {
            mc.getItemModelResolver().updateForTopItem(state, stack, ItemDisplayContext.GUI, mc.level, null, 0);
        } finally {
            unpainted = false;
        }
        // A block is lit like one in a slot. Its sprite is one face of it, not the item.
        if (state.isEmpty() || state.usesBlockLight()) return null;
        var material = state.pickParticleMaterial(RandomSource.create(0));
        if (material == null) return null;
        Identifier sprite = material.sprite().contents().name();
        Identifier file = Identifier.fromNamespaceAndPath(sprite.getNamespace(), "textures/" + sprite.getPath() + ".png");
        var res = mc.getResourceManager().getResource(file);
        if (res.isEmpty()) return null;
        try (InputStream in = res.get().open(); NativeImage img = NativeImage.read(in)) {
            int ticks = 1;
            var meta = mc.getResourceManager().getResource(file.withSuffix(".mcmeta"));
            if (meta.isPresent()) try (InputStream m = meta.get().open()) {
                var animation = JsonParser.parseString(new String(m.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject().getAsJsonObject("animation");
                if (animation != null && animation.has("frametime")) ticks = Math.max(1, animation.get("frametime").getAsInt());
            }
            return image(img, material.sprite().contents().height(), ticks);
        } catch (Exception e) {
            return null;
        }
    }

    /** The pixels of a picture whose frames are {@code h} tall, or null when it is not one Clover can draw. */
    private static Image image(NativeImage img, int h, int ticks) {
        int w = img.getWidth(), full = img.getHeight();
        if (h <= 0 || full % h != 0 || w > MAX_SIDE || h > MAX_SIDE || full / h > MAX_FRAMES) return null;
        int[] px = new int[w * full];
        for (int y = 0; y < full; y++) for (int x = 0; x < w; x++) px[y * w + x] = img.getPixel(x, y);
        return new Image(w, h, full / h, px, ticks);
    }

    // ── saving ───────────────────────────────────────────────────────────────

    /** A saved repaint, read back for editing; null when missing or not the same size as the sprite now. */
    static Image readSaved(String paint, Image like) {
        Image saved = load(paint);
        return saved == null || saved.w != like.w || saved.h != like.h || saved.frames != like.frames ? null : saved;
    }

    private static Image load(String paint) {
        try {
            return decode(Files.readAllBytes(root().resolve(paint + ".png")), size(paint)[0], size(paint)[1]);
        } catch (Exception e) {
            return null;
        }
    }

    /** The frame height and speed kept beside the picture, which a PNG has no place for. */
    private static int[] size(String paint) throws Exception {
        String[] bits = Files.readString(root().resolve(paint + ".txt")).trim().split(" ");
        return new int[]{Integer.parseInt(bits[0]), Integer.parseInt(bits[1])};
    }

    static boolean save(String paint, Image img) {
        try {
            Files.createDirectories(root());
            Files.write(root().resolve(paint + ".png"), encode(img));
            Files.writeString(root().resolve(paint + ".txt"), img.h + " " + img.ticks);
            show(paint, img);
            return true;
        } catch (Exception e) {
            System.err.println("[Clover] paint not saved: " + e);
            return false;
        }
    }

    static void delete(String paint) {
        drop(paint);
        for (String end : new String[]{".png", ".txt"}) {
            try { Files.deleteIfExists(root().resolve(paint + end)); } catch (Exception ignored) { }
        }
    }

    private static byte[] encode(Image img) throws Exception {
        Path temp = Files.createTempFile("clover-paint", ".png");
        try (NativeImage out = picture(img)) {
            out.writeToFile(temp);
            return Files.readAllBytes(temp);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    /** The saved picture as it goes to other players, or null when there is none. */
    static Packed pack(String paint) {
        try {
            int[] size = size(paint);
            return new Packed(Files.readAllBytes(root().resolve(paint + ".png")), size[0], size[1]);
        } catch (Exception e) {
            return null;
        }
    }

    record Packed(byte[] png, int h, int ticks) {
    }

    /**
     * A PNG from disk or from another player. Its size is read from the header first, so a small
     * file that claims to be enormous is refused before any memory is set aside for it.
     */
    static Image decode(byte[] png, int h, int ticks) throws Exception {
        if (png.length < 33 || png.length > 64 << 10) return null;
        java.nio.ByteBuffer head = java.nio.ByteBuffer.wrap(png);
        if (head.getLong(0) != 0x89504E470D0A1A0AL) return null;
        int w = head.getInt(16), full = head.getInt(20);
        if (w <= 0 || full <= 0 || w > MAX_SIDE || full > MAX_SIDE * MAX_FRAMES) return null;
        try (NativeImage img = NativeImage.read(png)) {
            return image(img, h, Math.max(1, Math.min(200, ticks)));
        }
    }

    private static NativeImage picture(Image img) {
        int full = img.h * img.frames;
        NativeImage out = new NativeImage(img.w, full, false);
        for (int y = 0; y < full; y++) for (int x = 0; x < img.w; x++) out.setPixel(x, y, img.argb[y * img.w + x]);
        return out;
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    /** A repaint ready to draw: its texture, and the quads for each frame. */
    private static final class Shown {
        final Image img;
        final Identifier texture;
        final List<ItemQuads> frames = new ArrayList<>();

        Shown(Image img, Identifier texture) {
            this.img = img;
            this.texture = texture;
        }
    }

    private static final Map<String, Shown> SHOWN = new HashMap<>();
    /** Names with no picture to draw, so the disk is asked once and not every frame. */
    private static final java.util.Set<String> MISSING = new java.util.HashSet<>();
    private static int made;

    /** Makes this picture the one drawn for a name. Used for another player's repaint, which has no file here. */
    static void show(String paint, Image img) {
        drop(paint);
        Identifier id = Identifier.fromNamespaceAndPath("clover", "paint/" + made++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, picture(img)));
        SHOWN.put(paint, new Shown(img, id));
    }

    static void drop(String paint) {
        MISSING.remove(paint);
        Shown was = SHOWN.remove(paint);
        if (was != null) Minecraft.getInstance().getTextureManager().release(was.texture);
    }

    /** Swaps what a resolved item draws for its repaint, leaving how it is held alone. */
    public static void draw(ItemStackRenderState state, String paint) {
        if (state.isEmpty() || MISSING.contains(paint)) return;
        Shown shown = SHOWN.get(paint);
        if (shown == null) {
            Image img = load(paint);
            if (img == null) {
                MISSING.add(paint);
                return;
            }
            show(paint, img);
            shown = SHOWN.get(paint);
        }
        var material = state.pickParticleMaterial(RandomSource.create(0));
        if (material == null) return;
        if (shown.frames.isEmpty())
            for (int f = 0; f < shown.img.frames; f++) shown.frames.add(quads(shown, f, material.sprite()));
        int frame = shown.img.frames == 1 ? 0
                : (int) (System.currentTimeMillis() / 50 / shown.img.ticks % shown.img.frames);
        // A leather piece draws its straps as a second layer; the repaint already has them.
        for (int i = 1; i < state.activeLayerCount; i++) state.layers[i].clear();
        state.activeLayerCount = 1;
        state.layers[0].setQuads(shown.frames.get(frame));
        // The GUI keeps a picture of each different item, so a repaint has to count as different.
        state.appendModelIdentityElement(shown.frames.get(frame));
    }

    private static boolean clear(Image img, int frame, int x, int y) {
        return x < 0 || y < 0 || x >= img.w || y >= img.h || (img.at(x, y + frame * img.h) >>> 24) < 26;
    }

    /** A flat item the way the game builds one: a front, a back, and a sliver along every edge of the drawing. */
    private static ItemQuads quads(Shown shown, int frame, TextureAtlasSprite sprite) {
        Image img = shown.img;
        boolean glassy = false;
        for (int i = 0; i < img.w * img.h; i++) {
            int a = img.argb[frame * img.w * img.h + i] >>> 24;
            if (a > 25 && a < 230) glassy = true;
        }
        Identifier t = shown.texture;
        BakedQuad.MaterialInfo info = glassy
                ? new BakedQuad.MaterialInfo(sprite, ChunkSectionLayer.TRANSLUCENT, RenderTypes.itemTranslucent(t),
                        RenderTypes.itemTranslucentGlint(t), RenderTypes.itemTranslucentGlintSpecial(t), -1, null, 0)
                : new BakedQuad.MaterialInfo(sprite, ChunkSectionLayer.CUTOUT, RenderTypes.itemCutout(t),
                        RenderTypes.itemCutoutGlint(t), RenderTypes.itemCutoutGlintSpecial(t), -1, null, 0);
        float sx = 1f / img.w, sy = 1f / img.h, z0 = 7.5f / 16, z1 = 8.5f / 16;
        List<BakedQuad> out = new ArrayList<>();
        out.add(quad(img, frame, info, Direction.SOUTH, new Vector3f(0, 0, z0), new Vector3f(1, 1, z1), 0, 0, img.w, img.h));
        out.add(quad(img, frame, info, Direction.NORTH, new Vector3f(0, 0, z0), new Vector3f(1, 1, z1), img.w, 0, 0, img.h));
        for (int y = 0; y < img.h; y++) {
            for (int x = 0; x < img.w; x++) {
                if (clear(img, frame, x, y)) continue;
                float left = x * sx, right = (x + 1) * sx, top = 1 - y * sy, bottom = 1 - (y + 1) * sy;
                // Just inside the pixel, so its neighbour's colour never bleeds along the edge.
                float u0 = x + .1f, u1 = x + .9f, v0 = y + .1f, v1 = y + .9f;
                if (clear(img, frame, x, y - 1))
                    out.add(quad(img, frame, info, Direction.UP, new Vector3f(left, top, z0), new Vector3f(right, top, z1), u0, v0, u1, v1));
                if (clear(img, frame, x, y + 1))
                    out.add(quad(img, frame, info, Direction.DOWN, new Vector3f(left, bottom, z0), new Vector3f(right, bottom, z1), u0, v0, u1, v1));
                if (clear(img, frame, x - 1, y))
                    out.add(quad(img, frame, info, Direction.WEST, new Vector3f(left, bottom, z0), new Vector3f(left, top, z1), u0, v0, u1, v1));
                if (clear(img, frame, x + 1, y))
                    out.add(quad(img, frame, info, Direction.EAST, new Vector3f(right, bottom, z0), new Vector3f(right, top, z1), u0, v0, u1, v1));
            }
        }
        return ItemQuads.split(out);
    }

    private static BakedQuad quad(Image img, int frame, BakedQuad.MaterialInfo info, Direction face,
                                  Vector3fc from, Vector3fc to, float u0, float v0, float u1, float v1) {
        Vector3fc[] at = new Vector3fc[4];
        long[] uv = new long[4];
        for (int i = 0; i < 4; i++) {
            at[i] = FaceInfo.fromFacing(face).getVertexInfo(i).select(from, to);
            float u = i < 2 ? u0 : u1, v = i == 0 || i == 3 ? v0 : v1;
            uv[i] = UVPair.pack(u / img.w, (v + frame * img.h) / (img.h * img.frames));
        }
        return new BakedQuad(at[0], at[1], at[2], at[3], uv[0], uv[1], uv[2], uv[3], face, info);
    }
}
