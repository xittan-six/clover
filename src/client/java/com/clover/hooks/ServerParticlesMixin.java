package com.clover.hooks;

import com.clover.mining.HollowsFinders;
import com.clover.mining.PowderChests;
import com.clover.visual.EnderNodeGlow;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Particles as the server sends them. At the end, which only the game's own thread reaches. */
@Mixin(ClientPacketListener.class)
abstract class ServerParticlesMixin {
    @Inject(method = "handleParticleEvent", at = @At("RETURN"))
    private void clover$particles(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        EnderNodeGlow.particle(packet.particle().getType(), packet.x(), packet.y(), packet.z());
        PowderChests.particle(packet.particle().getType(), packet.x(), packet.y(), packet.z());
        HollowsFinders.particle(packet.particle().getType(), packet.x(), packet.y(), packet.z());
    }
}
