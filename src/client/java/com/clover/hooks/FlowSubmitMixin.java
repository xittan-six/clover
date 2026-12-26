package com.clover.hooks;

import com.clover.custom.Flow;
import com.clover.custom.FlowCarrier;
import com.clover.custom.FlowPaint;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A recorded model keeps the flow it was submitted with, as GlintSubmitMixin does for items. */
@Mixin(ModelFeatureRenderer.Submit.class)
abstract class FlowSubmitMixin implements FlowCarrier {

    @Unique
    private Flow clover$flow;

    @Override
    public Flow clover$flow() {
        return clover$flow;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void clover$capture(CallbackInfo ci) {
        clover$flow = FlowPaint.submitting;
    }
}
