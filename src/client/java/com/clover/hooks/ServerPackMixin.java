package com.clover.hooks;

import com.clover.custom.HypixelPack;
import net.minecraft.client.resources.server.DownloadedPackSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.net.URL;
import java.util.UUID;

/** Notes which of the server's packs are Hypixel's, by where they are downloaded from. */
@Mixin(DownloadedPackSource.class)
abstract class ServerPackMixin {

    @Inject(method = "pushPack", at = @At("HEAD"))
    private void clover$offered(UUID id, URL url, String hash, CallbackInfo ci) {
        HypixelPack.offered(id, url);
    }
}
