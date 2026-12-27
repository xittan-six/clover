package com.clover.hooks;

import com.clover.custom.Customize;
import com.clover.custom.FlowPaint;
import com.clover.custom.GlintTint;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.resources.model.EquipmentAssetManager;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Worn armour reads its dye and glint straight off the stack here, not through the item model. */
@Mixin(EquipmentLayerRenderer.class)
abstract class EquipmentCustomizeMixin {

    @Unique
    private static final String LAYERS = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";

    @Shadow
    @Final
    private EquipmentAssetManager equipmentAssets;

    /**
     * Draws the styled copy in place of the worn stack. The armour's material comes in apart
     * from the stack, read off the real one, so it is taken from the copy here: that is what
     * turns a dyed diamond chestplate, or a leather look on one, into leather on your body.
     */
    @WrapMethod(method = LAYERS)
    private <S> void clover$styled(EquipmentClientInfo.LayerType type, ResourceKey<EquipmentAsset> asset, Model<? super S> model, S state,
                                   ItemStack stack, PoseStack pose, SubmitNodeCollector out, int light, Identifier playerTexture,
                                   int outline, int order, Operation<Void> draw) {
        // The render state is all this has of the wearer, and it keeps the entity's number.
        var level = Minecraft.getInstance().level;
        Entity owner = level != null && state instanceof AvatarRenderState avatar ? level.getEntity(avatar.id) : null;
        ItemStack shown = Customize.forRender(stack, owner);
        if (shown == stack) {
            draw.call(type, asset, model, state, stack, pose, out, light, playerTexture, outline, order);
            return;
        }
        Equippable worn = shown.get(DataComponents.EQUIPPABLE);
        if (worn != null && worn.assetId().isPresent()) asset = worn.assetId().get();
        // A material of the server's own may have no layer that takes a colour.
        if (Customize.dyed(shown) && equipmentAssets.get(asset).getLayers(type).stream().noneMatch(l -> l.dyeable().isPresent()))
            asset = EquipmentAssets.LEATHER;
        FlowPaint.submitting = Customize.wornFlow(shown);
        try {
            draw.call(type, asset, model, state, shown, pose, out, light, playerTexture, outline, order);
        } finally {
            FlowPaint.submitting = null;
        }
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
