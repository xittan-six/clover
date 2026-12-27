package com.clover.hooks;

import com.clover.qol.ToggleSprint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.player.KeyboardInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Where the game reads its movement keys each tick. The sprint key is the last of the seven. */
@Mixin(KeyboardInput.class)
abstract class SprintInputMixin {

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/KeyMapping;isDown()Z", ordinal = 6))
    private boolean clover$sprint(boolean down) {
        return ToggleSprint.holding(down);
    }
}
