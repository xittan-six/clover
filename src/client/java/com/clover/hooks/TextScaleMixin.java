package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A GUI scale of its own for the screen that is open. */
@Mixin(Window.class)
abstract class TextScaleMixin {
    @ModifyReturnValue(method = "calculateScale", at = @At("RETURN"))
    private int clover$scale(int scale) { return TextAreas.guiScale(scale); }
}
