package com.clover.hooks;

import com.clover.qol.SlotLock;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The drop key does nothing while a locked slot is the one in your hand. */
@Mixin(MultiPlayerGameMode.class)
abstract class SlotLockPlayerMixin {
    @Inject(method = "dropItem", at = @At("HEAD"), cancellable = true)
    private void clover$protectDrop(LocalPlayer player, boolean entireStack, CallbackInfo ci) {
        if (SlotLock.protectSelectedDrop()) ci.cancel();
    }
}
