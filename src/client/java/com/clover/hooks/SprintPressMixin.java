package com.clover.hooks;

import com.clover.qol.ToggleSprint;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Presses as the game hears them, so a tap shorter than a tick still counts. */
@Mixin(KeyMapping.class)
abstract class SprintPressMixin {

    @Inject(method = "set", at = @At("HEAD"))
    private static void clover$sprintKey(InputConstants.Key key, boolean down, CallbackInfo ci) {
        ToggleSprint.key(key, down);
    }

    @Inject(method = "releaseAll", at = @At("HEAD"))
    private static void clover$released(CallbackInfo ci) {
        ToggleSprint.released();
    }
}
