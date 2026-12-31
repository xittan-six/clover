package com.clover.hooks;

import com.clover.qol.ToggleSprint;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After the game has read its movement keys each tick, and after other mods, which may have changed them. */
@Mixin(value = KeyboardInput.class, priority = 2000)
abstract class SprintInputMixin extends ClientInput {

    @Inject(method = "tick", at = @At("TAIL"))
    private void clover$sprint(CallbackInfo ci) {
        Input k = keyPresses;
        boolean sprint = ToggleSprint.holding(k.sprint());
        if (sprint != k.sprint()) keyPresses = new Input(k.forward(), k.backward(), k.left(), k.right(), k.jump(), k.shift(), sprint);
    }
}
