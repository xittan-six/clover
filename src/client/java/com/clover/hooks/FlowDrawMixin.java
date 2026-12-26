package com.clover.hooks;

import com.clover.custom.Flow;
import com.clover.custom.FlowCarrier;
import com.clover.custom.FlowPaint;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Draws a piece whose dye flows up the body through FlowPaint. */
@Mixin(ModelFeatureRenderer.class)
abstract class FlowDrawMixin {
    /** Only the dyed layer: the overlay (straps, studs) is white and trims have their own colours. */
    @ModifyArg(method = "prepareModel", index = 1, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/model/Model;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
    private VertexConsumer clover$paint(VertexConsumer out, @Local(argsOnly = true) ModelFeatureRenderer.Submit<?> submit) {
        Flow flow = ((FlowCarrier) (Object) submit).clover$flow();
        if (flow == null || submit.tintedColor() == -1 || submit.renderType().hasBlending()) return out;
        return new FlowPaint(out, flow, submit.pose());
    }
}
