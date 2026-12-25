package com.clover.hooks;

import com.clover.storage.StorageView;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A server that closes one page before opening the next sends the mouse to the middle of the screen. */
@Mixin(MouseHandler.class)
abstract class MouseHandlerMixin {
    @Shadow private double xpos;
    @Shadow private double ypos;

    @Inject(method = "releaseMouse", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/mojang/blaze3d/platform/InputConstants;releaseMouse(Lcom/mojang/blaze3d/platform/Window;DD)V"))
    private void clover$keepPlace(CallbackInfo ci) {
        double[] at = StorageView.mouseToKeep();
        if (at == null) return;
        xpos = at[0];
        ypos = at[1];
        InputConstants.releaseMouse(Minecraft.getInstance().getWindow(), xpos, ypos);
    }
}
