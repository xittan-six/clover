package com.clover.custom;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * A coloured enchant glint.
 *
 * The glint is a shared texture scrolled over the item inside the item's own render type,
 * and the shader has no colour input a caller can set per item. So a colour is its own copy
 * of the glint texture, tinted on the CPU once, behind a copy of whichever render type the
 * game was about to use. Everything but that one texture stays vanilla's, so it scrolls,
 * blends and fogs exactly like the real one. No shader.
 *
 * Colours are rounded to 5 bits a channel before they become a texture, so a moving colour
 * is a small, bounded set rather than one per frame; colours unused for a while are dropped.
 *
 * Item drawing is deferred: the model resolver knows the stack, the submit knows neither,
 * and the feature renderer that picks the render type knows only the submit.
 * ItemCustomizeMixin and GlintSubmitMixin carry the colour along.
 */
public final class GlintTint {

    /** Set by an item's render state while it submits itself; copied onto the submit. */
    public static int submitting;

    /** Enough for several chroma items at once; past it, colours unused for a while go. */
    private static final int KEEP = 192;
    private static final long IDLE_MS = 10_000;

    private static final class Tint {
        final Map<Identifier, Identifier> textures = new HashMap<>();
        final Map<RenderType, RenderType> types = new HashMap<>();
        long seen;
    }

    private static final Map<Integer, Tint> TINTS = new HashMap<>();
    private static final Map<Identifier, NativeImage> SOURCES = new HashMap<>();
    private static boolean failed;

    private GlintTint() {
    }

    /** The same render type with its glint in this colour, or the one given when it has no glint. */
    public static RenderType tinted(RenderType vanilla, int argb) {
        if (argb == 0 || failed) return vanilla;
        String slot = vanilla.state.textures.containsKey("GlintSampler") ? "GlintSampler"
                : vanilla.state.pipeline == RenderPipelines.GLINT ? "Sampler0" : null;
        if (slot == null) return vanilla;
        int rgb = quantise(argb);
        Tint tint = TINTS.computeIfAbsent(rgb, k -> new Tint());
        tint.seen = System.currentTimeMillis();
        RenderType type = tint.types.get(vanilla);
        if (type == null) {
            // Vanilla's armour glint has its own texture about a third as bright as the item one, and
            // the blend squares it: on a worn piece a colour could not be seen at all. A piece you
            // put a glint on gets one at the item's strength and scale instead.
            Identifier source = ItemFeatureRenderer.ENCHANTED_GLINT_ITEM;
            Identifier texture = tint.textures.get(source);
            if (texture == null) {
                texture = texture(source, rgb);
                if (texture == null) return vanilla;
                tint.textures.put(source, texture);
            }
            type = copy(vanilla, slot, texture, rgb);
            tint.types.put(vanilla, type);
        }
        return type;
    }

    private static RenderType copy(RenderType vanilla, String slot, Identifier texture, int rgb) {
        RenderSetup from = vanilla.state;
        RenderSetup.RenderSetupBuilder to = RenderSetup.builder(from.pipeline)
                .setTextureTransform(from.textureTransform == TextureTransform.ARMOR_ENTITY_GLINT_TEXTURING
                        ? TextureTransform.ENTITY_GLINT_TEXTURING : from.textureTransform).setLayeringTransform(from.layeringTransform);
        from.textures.forEach((name, binding) -> {
            if (!name.equals(slot)) to.withTexture(name, binding.location(), binding.sampler());
        });
        // Linear and repeating, as the vanilla .mcmeta asks for ("blur": true): the glint UVs
        // run far past 0..1 as it scrolls, and nearest filtering shows the texels.
        to.withTexture(slot, texture, () -> RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
        if (from.oitPipelineSet != null) to.setOitPipelines(from.oitPipelineSet);
        if (from.useLightmap) to.useLightmap();
        if (from.useOverlay) to.useOverlay();
        if (from.affectsCrumbling) to.affectsCrumbling();
        if (from.sortOnUpload) to.sortOnUpload();
        if (from.forceSolidModelPhase) to.withForcedSolidModelPhase();
        if (from.outlineTextureName == null) to.setOutline(from.outlineProperty);
        else to.setOutline(from.outlineProperty, from.outlineTextureName);
        return RenderType.create("clover_glint_" + Integer.toHexString(rgb), to.createRenderSetup());
    }

    /** Between frames only: nothing may be holding a type that is dropped here. */
    public static void trim() {
        if (TINTS.size() <= KEEP) return;
        long old = System.currentTimeMillis() - IDLE_MS;
        TINTS.values().removeIf(t -> {
            if (t.seen > old) return false;
            t.textures.values().forEach(Minecraft.getInstance().getTextureManager()::release);
            return true;
        });
    }

    private static int quantise(int argb) {
        return argb & 0xF8F8F8;
    }

    /**
     * The vanilla glint is a violet noise. Its brightness is kept and its hue thrown away:
     * each texel becomes the wanted colour at that brightness, so red is red and white is
     * white instead of both coming out violet.
     */
    private static Identifier texture(Identifier from, int rgb) {
        try {
            NativeImage source = SOURCES.get(from);
            if (source == null) {
                var res = Minecraft.getInstance().getResourceManager().getResource(from);
                if (res.isEmpty()) {
                    failed = true;
                    return null;
                }
                try (InputStream in = res.get().open()) {
                    source = NativeImage.read(in);
                }
                SOURCES.put(from, source);
            }
            int w = source.getWidth(), h = source.getHeight();
            NativeImage img = new NativeImage(w, h, false);
            float cr = ((rgb >> 16) & 255) / 255f, cg = ((rgb >> 8) & 255) / 255f, cb = (rgb & 255) / 255f;
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int p = source.getPixel(x, y);
                    float lum = Math.max((p >> 16) & 255, Math.max((p >> 8) & 255, p & 255)) / 255f * 1.15f;
                    int r = Math.min(255, Math.round(cr * lum * 255));
                    int g = Math.min(255, Math.round(cg * lum * 255));
                    int b = Math.min(255, Math.round(cb * lum * 255));
                    img.setPixel(x, y, 0xFF000000 | (r << 16) | (g << 8) | b);
                }
            }
            String name = from.getPath().substring(from.getPath().lastIndexOf('/') + 1).replace(".png", "");
            Identifier id = Identifier.fromNamespaceAndPath("clover", "glint/" + name + "/" + String.format("%06x", rgb));
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, img));
            return id;
        } catch (Exception e) {
            failed = true;
            System.err.println("[Clover] glint tint unavailable: " + e);
            return null;
        }
    }
}
