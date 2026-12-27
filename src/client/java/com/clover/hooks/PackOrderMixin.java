package com.clover.hooks;

import com.clover.custom.HypixelPack;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.repository.PackRepository;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** The packs as the game opens them to load textures, lowest first. */
@Mixin(PackRepository.class)
abstract class PackOrderMixin {

    @ModifyReturnValue(method = "openAllSelected", at = @At("RETURN"))
    private List<PackResources> clover$order(List<PackResources> packs) {
        return HypixelPack.order(packs);
    }
}
