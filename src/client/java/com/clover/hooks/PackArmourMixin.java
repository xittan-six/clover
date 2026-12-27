package com.clover.hooks;

import com.clover.custom.PackArmour;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The moment before a player's armour is drawn, when a texture pack's own armour can still be taken off. */
@Mixin(HumanoidArmorLayer.class)
abstract class PackArmourMixin {

    @Inject(method = "submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/client/renderer/entity/state/HumanoidRenderState;FF)V", at = @At("HEAD"))
    private void clover$pack(PoseStack pose, SubmitNodeCollector out, int light, HumanoidRenderState state, float yRot, float xRot, CallbackInfo ci) {
        var level = Minecraft.getInstance().level;
        if (level != null && state instanceof AvatarRenderState avatar) PackArmour.before(state, level.getEntity(avatar.id));
    }
}
