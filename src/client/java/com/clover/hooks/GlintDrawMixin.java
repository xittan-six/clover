package com.clover.hooks;

import com.clover.custom.GlintCarrier;
import com.clover.custom.GlintTint;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The last hop: an item with a glint colour is drawn with that colour's copy of its render type. */
@Mixin(ItemFeatureRenderer.class)
abstract class GlintDrawMixin {
    @ModifyArg(method = "prepareMainSubmit", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/feature/ItemFeatureRenderer;getVertexBuilder(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
    private RenderType clover$tint(RenderType type, @Local(argsOnly = true) ItemFeatureRenderer.Submit submit) {
        int glint = ((GlintCarrier) (Object) submit).clover$glint();
        return glint == 0 ? type : GlintTint.tinted(type, glint);
    }
}
