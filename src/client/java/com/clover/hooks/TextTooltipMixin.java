package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.clover.ui.TextAreas.Area;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Item tooltips. A larger one is placed as if the screen were smaller, so it still stays on it. */
@Mixin(GuiGraphicsExtractor.class)
abstract class TextTooltipMixin {
    @Unique private float clover$size = 1;

    @WrapMethod(method = "tooltip")
    private void clover$tooltip(Font f, List<ClientTooltipComponent> lines, int x, int y, ClientTooltipPositioner at, Identifier style, boolean z, Operation<Void> draw) {
        float s = TextAreas.size(Area.TOOLTIPS);
        var pose = ((GuiGraphicsExtractor) (Object) this).pose();
        TextAreas.push(Area.TOOLTIPS);
        clover$size = s;
        pose.pushMatrix();
        pose.scale(s, s);
        try {
            draw.call(f, lines, Math.round(x / s), Math.round(y / s), at, style, z);
        } finally {
            pose.popMatrix();
            clover$size = 1;
            TextAreas.pop();
        }
    }

    @ModifyReturnValue(method = "guiWidth", at = @At("RETURN"))
    private int clover$width(int w) { return clover$size == 1 ? w : (int) (w / clover$size); }

    @ModifyReturnValue(method = "guiHeight", at = @At("RETURN"))
    private int clover$height(int h) { return clover$size == 1 ? h : (int) (h / clover$size); }
}
