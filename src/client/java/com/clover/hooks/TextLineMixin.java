package com.clover.hooks;

import com.clover.ui.TextAreas;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Every line of text on the screen comes through here. */
@Mixin(GuiRenderState.class)
abstract class TextLineMixin {
    @ModifyVariable(method = "addText", at = @At("HEAD"), argsOnly = true)
    private GuiTextRenderState clover$dress(GuiTextRenderState line) { return TextAreas.dress(line); }
}
