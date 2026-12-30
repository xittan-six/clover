package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;

/** A click is measured with the letters it was drawn with. */
@Mixin(MouseHandler.class)
abstract class TextInputMixin {
    @WrapMethod(method = "onButton")
    private void clover$click(long window, MouseButtonInfo button, int action, Operation<Void> click) {
        TextAreas.push(Minecraft.getInstance().gui.screen());
        try { click.call(window, button, action); } finally { TextAreas.pop(); }
    }
}
