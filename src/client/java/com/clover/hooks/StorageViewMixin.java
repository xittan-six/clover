package com.clover.hooks;

import com.clover.ask.MuseumHelper;
import com.clover.storage.StorageView;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Draws the storage view in place of the window it stands in for, and points the mouse at its slots. */
@Mixin(AbstractContainerScreen.class)
abstract class StorageViewMixin {

    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void clover$view(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        var screen = (AbstractContainerScreen<?>) (Object) this;
        if (!StorageView.active(screen)) {
            StorageView.restore(screen);
            return;
        }
        StorageView.render(screen, g, mouseX, mouseY, delta);
        ci.cancel();
    }

    @Inject(method = "extractLabels", at = @At("HEAD"), cancellable = true)
    private void clover$labels(GuiGraphicsExtractor g, int mouseX, int mouseY, CallbackInfo ci) {
        if (StorageView.owns(this)) ci.cancel();
    }

    @Inject(method = "extractSlot", at = @At("HEAD"))
    private void clover$clip(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        StorageView.clip(this, g, slot);
    }

    @Inject(method = "extractSlot", at = @At("RETURN"))
    private void clover$unclip(GuiGraphicsExtractor g, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        if (StorageView.clips(this, slot)) g.disableScissor();
    }

    @Inject(method = "isHovering(Lnet/minecraft/world/inventory/Slot;DD)Z", at = @At("HEAD"), cancellable = true)
    private void clover$hover(Slot slot, double x, double y, CallbackInfoReturnable<Boolean> cir) {
        if (StorageView.owns(this)) cir.setReturnValue(StorageView.hovered(slot, x, y));
        else if (MuseumHelper.covers(this, x, y)) cir.setReturnValue(false);
    }
}
