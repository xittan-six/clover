package com.clover.hooks;

import com.clover.mining.PowderChests;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Blocks and sounds as the server sends them. At the end, which only the game's own thread reaches. */
@Mixin(ClientPacketListener.class)
abstract class ServerBlocksMixin {
    @Inject(method = "handleBlockUpdate", at = @At("RETURN"))
    private void clover$block(ClientboundBlockUpdatePacket packet, CallbackInfo ci) { PowderChests.block(packet.getPos(), packet.getBlockState()); }

    @Inject(method = "handleChunkBlocksUpdate", at = @At("RETURN"))
    private void clover$blocks(ClientboundSectionBlocksUpdatePacket packet, CallbackInfo ci) { packet.runUpdates(PowderChests::block); }

    @Inject(method = "handleSoundEvent", at = @At("RETURN"))
    private void clover$sound(ClientboundSoundPacket packet, CallbackInfo ci) { PowderChests.sound(packet.getSound().value(), packet.getPitch()); }
}
