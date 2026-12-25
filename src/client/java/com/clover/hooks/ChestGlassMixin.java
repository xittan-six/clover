package com.clover.hooks;

import com.clover.storage.StorageSearch;
import com.clover.storage.StorageView;
import com.clover.visual.InventoryStyle;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ContainerScreen.class)
abstract class ChestGlassMixin {
    @Redirect(method = "extractBackground", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blit(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
    private void clover$glass(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier texture,
                                int x, int y, float u, float v, int w, int h, int tw, int th) {
        if (StorageView.active((ContainerScreen) (Object) this)) return;
        if (InventoryStyle.window(this)) {
            // A chest background is two texture slices; draw the complete frame only once.
            if (v == 0) InventoryStyle.drawWindow((ContainerScreen) (Object) this, g);
        } else g.blit(pipeline, texture, x, y, u, v, w, h, tw, th);
    }

    /** Between the window's texture and its widgets, so the search text lands on its own box. */
    @Inject(method = "extractBackground", at = @At("TAIL"))
    private void clover$searchBox(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (StorageView.active((ContainerScreen) (Object) this)) return;
        InventoryStyle.drawSlots((ContainerScreen) (Object) this, g);
        StorageSearch.drawBox(this, g);
    }
}
