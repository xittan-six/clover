package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;

/** A screen's text, when it is laid out and when it is drawn. */
@Mixin(Screen.class)
abstract class TextScreenMixin {
    @WrapMethod(method = "extractRenderStateWithTooltipAndSubtitles")
    private void clover$draw(GuiGraphicsExtractor g, int x, int y, float d, Operation<Void> draw) {
        TextAreas.push((Screen) (Object) this);
        try { draw.call(g, x, y, d); } finally { TextAreas.pop(); }
    }

    @WrapMethod(method = "init(II)V")
    private void clover$init(int w, int h, Operation<Void> init) {
        TextAreas.push((Screen) (Object) this);
        try { init.call(w, h); } finally { TextAreas.pop(); }
    }

    @WrapMethod(method = "resize")
    private void clover$resize(int w, int h, Operation<Void> resize) {
        TextAreas.push((Screen) (Object) this);
        try { resize.call(w, h); } finally { TextAreas.pop(); }
    }
}
