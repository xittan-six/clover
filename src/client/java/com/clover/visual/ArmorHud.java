package com.clover.visual;

import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.hud.HudPlacementScreen;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** The armor you have on, as four icons; hover one with a menu or chat open to read it. */
public final class ArmorHud {
    private ArmorHud() { }

    private static final String ID = "hud.armor";
    private static final int PAD = 2, CELL = 20;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static boolean enabled = false;
    private static double opacity;

    /** Made on first use: item stacks cannot exist while the mod is still starting. */
    private static final class Samples {
        static final ItemStack[] ARMOR = {new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE),
                new ItemStack(Items.DIAMOND_LEGGINGS), new ItemStack(Items.DIAMOND_BOOTS)};
    }

    public static Module module() {
        return new Module(ID, "Armor Display", "The armor you have on, as icons.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Background opacity", "Darkness behind the icons.", 0, 100, 5, () -> opacity, v -> opacity = v, "%"),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Armor Display", .66f, .96f, () -> enabled, ArmorHud::draw);
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof HudPlacementScreen))
                ScreenEvents.afterExtract(screen).register((s, g, mx, my, delta) -> tooltip(g, mx, my));
        });
    }

    private static ItemStack worn(int index, boolean sample) {
        Minecraft mc = Minecraft.getInstance();
        ItemStack worn = mc.player == null ? ItemStack.EMPTY : mc.player.getItemBySlot(SLOTS[index]);
        return sample && worn.isEmpty() ? Samples.ARMOR[index] : worn;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        int w = PAD * 2 + CELL * SLOTS.length - (CELL - 16), h = PAD * 2 + 16;
        if (g == null) return new int[]{w, h};
        if (opacity > 0) Draw.roundedRect(g, x, y, w, h, 3, Draw.alpha(Theme.bg(), (float) (opacity / 100)));
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = worn(i, sample);
            if (stack.isEmpty()) continue;
            g.item(stack, x + PAD + i * CELL, y + PAD);
            g.itemDecorations(font, stack, x + PAD + i * CELL, y + PAD);
        }
        return new int[]{w, h};
    }

    /** Which piece the point is over, in the readout's own unscaled pixels, or -1. */
    static int index(double x, double y) {
        if (y < PAD || y >= PAD + 16 || x < PAD) return -1;
        int i = (int) ((x - PAD) / CELL);
        return i >= SLOTS.length || x >= PAD + i * CELL + 16 ? -1 : i;
    }

    private static void tooltip(GuiGraphicsExtractor g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;
        int[] b = HudLayout.bounds(ID);
        if (b == null) return;
        float scale = HudLayout.scale(ID);
        int i = index((mx - b[0]) / scale, (my - b[1]) / scale);
        ItemStack stack = i < 0 ? ItemStack.EMPTY : worn(i, false);
        if (stack.isEmpty()) return;
        g.nextStratum();
        g.setTooltipForNextFrame(mc.font, stack, mx, my);
        // This runs after the game drew its own tooltips, so ours is drawn now.
        g.extractDeferredElements(mx, my, 0f);
    }
}
