package com.clover.hooks;

import com.clover.hud.Sidebar;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import net.minecraft.world.scores.Objective;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game has already chosen the scoreboard here; only who draws it changes. */
@Mixin(Hud.class)
abstract class ScoreboardMixin {
    @Inject(method = "displayScoreboardSidebar", at = @At("HEAD"), cancellable = true)
    private void clover$scoreboard(GuiGraphicsExtractor g, Objective objective, CallbackInfo ci) {
        if (Sidebar.draw(g, objective)) ci.cancel();
    }
}
