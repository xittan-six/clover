package com.clover.hooks;

import com.clover.custom.Customize;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Entity;
import com.clover.custom.FlowPaint;
import com.clover.custom.GlintTint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Worn armour reads its dye and glint straight off the stack here, not through the item model. */
@Mixin(EquipmentLayerRenderer.class)
abstract class EquipmentCustomizeMixin {

    @Unique
    private static final String LAYERS = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";

    @ModifyVariable(method = LAYERS, at = @At("HEAD"), argsOnly = true)
    private ItemStack clover$styled(ItemStack stack, @Local(argsOnly = true) Object state) {
        // The render state is all this has of the wearer, and it keeps the entity's number.
        var level = Minecraft.getInstance().level;
        Entity owner = level != null && state instanceof AvatarRenderState avatar ? level.getEntity(avatar.id) : null;
        ItemStack shown = Customize.forRender(stack, owner);
        FlowPaint.submitting = shown == stack ? null : Customize.wornFlow(shown);
        return shown;
    }

    @Inject(method = LAYERS, at = @At("RETURN"))
    private void clover$done(CallbackInfo ci) {
        FlowPaint.submitting = null;
    }

    /** The plain armour glint, and the pass a trimmed piece gets of its own. */
    @ModifyExpressionValue(method = LAYERS, at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCullGlint(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;trimmedArmorGlint()Lnet/minecraft/client/renderer/rendertype/RenderType;")})
    private RenderType clover$glint(RenderType vanilla, @Local(argsOnly = true) ItemStack stack) {
        int colour = Customize.wornGlintOf(stack);
        return colour == 0 ? vanilla : GlintTint.tinted(vanilla, colour);
    }
}
