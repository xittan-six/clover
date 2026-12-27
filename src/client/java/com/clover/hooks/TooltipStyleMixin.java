package com.clover.hooks;

import com.clover.custom.HypixelPack;
import net.minecraft.client.gui.screens.inventory.tooltip.TooltipRenderUtil;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Hypixel's items bring a tooltip frame from its pack. */
@Mixin(TooltipRenderUtil.class)
abstract class TooltipStyleMixin {

    @ModifyVariable(method = "extractTooltipBackground", at = @At("HEAD"), argsOnly = true)
    private static Identifier clover$style(Identifier style) {
        return HypixelPack.tooltip(style);
    }
}
