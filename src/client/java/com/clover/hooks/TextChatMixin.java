package com.clover.hooks;

import com.clover.ui.TextAreas;
import com.clover.ui.TextAreas.Area;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import org.spongepowered.asm.mixin.Mixin;

/** Chat is measured when a message comes, drawn each frame, and measured again for what you click. */
@Mixin(ChatComponent.class)
abstract class TextChatMixin {
    @WrapMethod(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V")
    private void clover$draw(GuiGraphicsExtractor g, Font f, int a, int b, int c, ChatComponent.DisplayMode m, boolean z, Operation<Void> draw) {
        TextAreas.push(Area.CHAT);
        try { draw.call(g, f, a, b, c, m, z); } finally { TextAreas.pop(); }
    }

    @WrapMethod(method = "captureClickableText")
    private void clover$click(ActiveTextCollector t, int a, int b, ChatComponent.DisplayMode m, Operation<Void> find) {
        TextAreas.push(Area.CHAT);
        try { find.call(t, a, b, m); } finally { TextAreas.pop(); }
    }

    @WrapMethod(method = "addMessageToDisplayQueue")
    private void clover$split(GuiMessage message, Operation<Void> add) {
        TextAreas.push(Area.CHAT);
        try { add.call(message); } finally { TextAreas.pop(); }
    }

    @ModifyReturnValue(method = "getScale", at = @org.spongepowered.asm.mixin.injection.At("RETURN"))
    private double clover$size(double scale) { return scale * TextAreas.size(Area.CHAT); }
}
