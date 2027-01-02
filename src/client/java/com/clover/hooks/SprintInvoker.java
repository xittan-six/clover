package com.clover.hooks;

import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game's own rules for when a sprint can start: walking forward, not too hungry, not sneaking or using an item. */
@Mixin(LocalPlayer.class)
public interface SprintInvoker {
    @Invoker("canStartSprinting")
    boolean clover$canStartSprinting();
}
