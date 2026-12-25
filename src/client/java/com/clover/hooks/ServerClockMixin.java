package com.clover.hooks;

import com.clover.hud.ServerStats;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times every clock packet the server sends, for the TPS readout.
 *
 * TAIL, because the handler first hops to the game thread: the network thread's call
 * stops at that hop, so only the game thread's call gets here, once per packet.
 */
@Mixin(ClientPacketListener.class)
abstract class ServerClockMixin {
    @Inject(method = "handleSetTime", at = @At("TAIL"))
    private void clover$serverClock(ClientboundSetTimePacket packet, CallbackInfo ci) {
        ServerStats.timePacket(packet.gameTime());
    }
}
