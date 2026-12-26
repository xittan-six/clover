package com.clover.hooks;

import com.clover.custom.GlintCarrier;
import com.clover.custom.GlintTint;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The recorded item keeps the colour it was submitted with, since it is drawn later from
 * a queue. A field on the record rather than a side map: a map keyed by the submit would
 * hash its quad list, and would need clearing every frame to not leak.
 */
@Mixin(ItemFeatureRenderer.Submit.class)
abstract class GlintSubmitMixin implements GlintCarrier {

    @Unique
    private int clover$glint;

    @Override
    public int clover$glint() {
        return clover$glint;
    }

    @Override
    public void clover$glint(int argb) {
        clover$glint = argb;
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void clover$capture(CallbackInfo ci) {
        clover$glint = GlintTint.submitting;
    }
}
