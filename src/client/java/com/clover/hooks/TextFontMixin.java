package com.clover.hooks;

import com.clover.ui.TextAreas;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FontDescription;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Text is measured with the letters it will be drawn with. */
@Mixin(Font.class)
abstract class TextFontMixin {
    @ModifyVariable(method = "getGlyphSource", at = @At("HEAD"), argsOnly = true)
    private FontDescription clover$letters(FontDescription wanted) { return TextAreas.letters((Font) (Object) this, wanted); }
}
