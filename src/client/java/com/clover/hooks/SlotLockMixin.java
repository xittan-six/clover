package com.clover.hooks;

import com.clover.qol.LoadoutKeys;
import com.clover.qol.SellList;
import com.clover.qol.SlotLock;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Where a locked slot says no.
 *
 * Every way a window can move an item - pick up, shift-click, a number key, throwing it,
 * double-click collect - arrives at slotClicked, so one cancel at the head of it covers
 * them all, and cancelling before the method runs means no packet leaves the client and
 * the server never hears the click.
 */
@Mixin(AbstractContainerScreen.class)
abstract class SlotLockMixin {

    @Inject(method = "slotClicked(Lnet/minecraft/world/inventory/Slot;IILnet/minecraft/world/inventory/ContainerInput;)V", at = @At("HEAD"), cancellable = true)
    private void clover$locked(Slot slot, int slotId, int button, ContainerInput input, CallbackInfo ci) {
        if (SlotLock.intercept((AbstractContainerScreen<?>) (Object) this, slot, button, input)
                || SellList.intercept((AbstractContainerScreen<?>) (Object) this, slot)) ci.cancel();
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void clover$keyPressed(KeyEvent event, CallbackInfoReturnable<Boolean> ci) {
        if (LoadoutKeys.keyPressed((AbstractContainerScreen<?>) (Object) this, event)
                || SlotLock.keyPressed((AbstractContainerScreen<?>) (Object) this, event.key())
                || SellList.keyPressed((AbstractContainerScreen<?>) (Object) this, event.key())) {
            ci.setReturnValue(true);
        }
    }

    @Shadow private boolean skipNextRelease;

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void clover$mouseClicked(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> ci) {
        if (!LoadoutKeys.mouseClicked((AbstractContainerScreen<?>) (Object) this, event)) return;
        // Or letting go of the button would click the slot under it too, as after any other click.
        skipNextRelease = true;
        ci.setReturnValue(true);
    }
}
