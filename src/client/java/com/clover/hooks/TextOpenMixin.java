package com.clover.hooks;

import com.clover.ui.TextAreas;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
abstract class TextOpenMixin {
    @Inject(method = "setScreen", at = @At("RETURN"))
    private void clover$fit(Screen screen, CallbackInfo ci) { TextAreas.fit(); }
}
