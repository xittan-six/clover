package com.clover.hooks;

import com.clover.visual.Animations;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Animations: the held item's place, size and swing in first person.
 *
 * The place goes in right after the hand's pose is pushed, before any branch runs. Hooking
 * applyItemArmTransform instead would move the item twice: a few use animations call it a
 * second time. Empty hands and maps are left alone; the option is about the item.
 */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
abstract class HeldItemAnimationsMixin {
    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", shift = At.Shift.AFTER))
    private void clover$place(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float partialTick, float pitch, InteractionHand hand,
                                float swingProgress, ItemStack stack, float equippedProgress, PoseStack poseStack,
                                SubmitNodeCollector collector, int light, CallbackInfo ci) {
        if (stack.isEmpty() || stack.has(DataComponents.MAP_ID)) return;
        Animations.place(poseStack, arm(hand));
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/item/ItemStackRenderState;submit(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;III)V"))
    private void clover$size(PlayerRenderState player, FirstPersonHandsAndItemsRenderState hands, float partialTick, float pitch, InteractionHand hand,
                               float swingProgress, ItemStack stack, float equippedProgress, PoseStack poseStack,
                               SubmitNodeCollector collector, int light, CallbackInfo ci) {
        Animations.size(poseStack);
    }

    @Inject(method = "swingArm", at = @At("HEAD"), cancellable = true)
    private void clover$swing(float swingProgress, PoseStack poseStack, int side, HumanoidArm arm, CallbackInfo ci) {
        if (Animations.swing(poseStack, arm, swingProgress)) ci.cancel();
    }

    private static HumanoidArm arm(InteractionHand hand) {
        HumanoidArm main = Minecraft.getInstance().options.mainHand().get();
        return hand == InteractionHand.MAIN_HAND ? main : main.getOpposite();
    }
}
