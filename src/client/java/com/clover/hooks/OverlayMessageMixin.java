package com.clover.hooks;

import com.clover.mining.HollowsFinders;
import com.clover.visual.Cooldowns;
import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The action bar as it is set. A server can fill it with its own packet, which never reaches
 * the chat events, so it is read where the game stores it.
 */
@Mixin(Hud.class)
abstract class OverlayMessageMixin {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"))
    private void clover$actionBar(Component message, boolean tinted, CallbackInfo ci) {
        if (message == null) return;
        Cooldowns.actionBar(message.getString());
        HollowsFinders.actionBar(message.getString());
    }
}
