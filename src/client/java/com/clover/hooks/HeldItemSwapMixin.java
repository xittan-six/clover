package com.clover.hooks;

import com.clover.visual.NoItemReset;
import net.minecraft.client.player.FirstPersonHandsAndItems;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No Item Reset: the same item with rewritten lore is swapped in without the equip dip. */
@Mixin(FirstPersonHandsAndItems.class)
abstract class HeldItemSwapMixin {
    @Inject(method = "shouldInstantlyReplaceVisibleItem", at = @At("HEAD"), cancellable = true)
    private void clover$noReset(ItemStack shown, ItemStack held, LocalPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (NoItemReset.sameItem(shown, held)) cir.setReturnValue(true);
    }
}
