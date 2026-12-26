package com.clover.hooks;

import com.clover.custom.GlintCarrier;
import com.clover.custom.GlintTint;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds the glint colour, and hands it to the submits this state records. */
@Mixin(ItemStackRenderState.class)
abstract class GlintStateMixin implements GlintCarrier {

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

    @Inject(method = "clear", at = @At("TAIL"))
    private void clover$clear(CallbackInfo ci) {
        clover$glint = 0;
    }

    @Inject(method = "submit", at = @At("HEAD"))
    private void clover$submitStart(CallbackInfo ci) {
        GlintTint.submitting = clover$glint;
    }

    @Inject(method = "submit", at = @At("RETURN"))
    private void clover$submitEnd(CallbackInfo ci) {
        GlintTint.submitting = 0;
    }
}
