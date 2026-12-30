package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.clover.ui.TextAreas.Area;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;

/** Which part of the game's HUD is being drawn, and its size. */
@Mixin(Hud.class)
abstract class TextHudMixin {
    @WrapMethod(method = "extractOverlayMessage")
    private void clover$actionBar(GuiGraphicsExtractor g, DeltaTracker d, Operation<Void> draw) {
        TextAreas.hud(Area.ACTION_BAR, g, g.guiWidth() / 2f, g.guiHeight() - 64, () -> draw.call(g, d));
    }

    @WrapMethod(method = "extractTitle")
    private void clover$title(GuiGraphicsExtractor g, DeltaTracker d, Operation<Void> draw) {
        TextAreas.hud(Area.TITLES, g, g.guiWidth() / 2f, g.guiHeight() / 2f, () -> draw.call(g, d));
    }

    @WrapMethod(method = "extractSelectedItemName")
    private void clover$item(GuiGraphicsExtractor g, Operation<Void> draw) {
        TextAreas.hud(Area.HELD_ITEM, g, g.guiWidth() / 2f, g.guiHeight() - 50, () -> draw.call(g));
    }

    @WrapMethod(method = "extractTabList")
    private void clover$tab(GuiGraphicsExtractor g, DeltaTracker d, Operation<Void> draw) {
        TextAreas.hud(Area.TAB, g, g.guiWidth() / 2f, 10, () -> draw.call(g, d));
    }

    @WrapMethod(method = "extractBossOverlay")
    private void clover$boss(GuiGraphicsExtractor g, DeltaTracker d, Operation<Void> draw) {
        TextAreas.hud(Area.BOSS_BAR, g, g.guiWidth() / 2f, 0, () -> draw.call(g, d));
    }

    @WrapMethod(method = "displayScoreboardSidebar")
    private void clover$sidebar(GuiGraphicsExtractor g, net.minecraft.world.scores.Objective o, Operation<Void> draw) {
        // Clover's own has its size and place in Edit HUD.
        if (com.clover.hud.Sidebar.draws()) draw.call(g, o);
        else TextAreas.hud(Area.SCOREBOARD, g, g.guiWidth(), g.guiHeight() / 2f, () -> draw.call(g, o));
    }
}
