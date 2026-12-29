package com.clover.visual;

import com.clover.SkyBlock;
import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.hud.HudPlacementScreen;
import com.clover.storage.Equipment;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** The armor and equipment you have on, as icons; hover one with a menu or chat open to read it. */
public final class ArmorHud {
    private ArmorHud() { }

    private static final String ID = "hud.armor";
    private static final int PAD = 2, CELL = 20;
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static boolean enabled = false;
    private static double opacity;
    private static final String ABOVE = "Above", BELOW = "Below", BESIDE = "Beside";
    private static final String[] NAMES = {"Necklace", "Cloak", "Belt", "Gloves"};
    private static boolean equipment = true;
    private static String side = ABOVE;

    /** Made on first use: item stacks cannot exist while the mod is still starting. */
    private static final class Samples {
        static final ItemStack[] ARMOR = {new ItemStack(Items.DIAMOND_HELMET), new ItemStack(Items.DIAMOND_CHESTPLATE),
                new ItemStack(Items.DIAMOND_LEGGINGS), new ItemStack(Items.DIAMOND_BOOTS)};
        static final ItemStack[] EQUIPMENT = {new ItemStack(Items.IRON_CHAIN), new ItemStack(Items.PHANTOM_MEMBRANE),
                new ItemStack(Items.LEAD), new ItemStack(Items.RABBIT_HIDE)};
    }

    public static Module module() {
        return new Module(ID, "Armor Display", "The armor and equipment you have on, as icons.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Background opacity", "Darkness behind the icons.", 0, 100, 5, () -> opacity, v -> opacity = v, "%"),
                new Setting.Toggle("Show equipment", "Your necklace, cloak, belt and gloves too, while you are on SkyBlock.", () -> equipment, v -> equipment = v),
                new Setting.Choice("Equipment place", "Where it goes from the armor.", List.of(ABOVE, BELOW, BESIDE), () -> side, v -> side = v),
                new Setting.Note("If equipment is missing", () -> "Hypixel only shows it in its own menus. Open Stats & Equipment in the SkyBlock Menu once, and Clover remembers it for that profile."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Armor Display", .66f, .96f, () -> enabled, ArmorHud::draw);
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (!(screen instanceof HudPlacementScreen))
                ScreenEvents.afterExtract(screen).register((s, g, mx, my, delta) -> tooltip(g, mx, my));
        });
    }

    private static boolean both(boolean sample) { return equipment && (sample || SkyBlock.here()); }

    /** 0 to 3 is armor and 4 to 7 is equipment. */
    private static ItemStack worn(int index, boolean sample) {
        if (index >= SLOTS.length) {
            ItemStack worn = Equipment.get(index - SLOTS.length);
            return sample && worn.isEmpty() ? Samples.EQUIPMENT[index - SLOTS.length] : worn;
        }
        Minecraft mc = Minecraft.getInstance();
        ItemStack worn = mc.player == null ? ItemStack.EMPTY : mc.player.getItemBySlot(SLOTS[index]);
        return sample && worn.isEmpty() ? Samples.ARMOR[index] : worn;
    }

    private static int column(int index) { return index >= SLOTS.length && !side.equals(BESIDE) ? index - SLOTS.length : index; }

    private static int row(int index, boolean both) {
        return both && !side.equals(BESIDE) && index >= SLOTS.length == side.equals(BELOW) ? 1 : 0;
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean both = both(sample), beside = side.equals(BESIDE);
        int count = both ? SLOTS.length + Equipment.SLOTS : SLOTS.length;
        int w = PAD * 2 + CELL * (both && beside ? count : SLOTS.length) - (CELL - 16), h = PAD * 2 + 16 + (both && !beside ? CELL : 0);
        if (g == null) return new int[]{w, h};
        if (opacity > 0) Draw.roundedRect(g, x, y, w, h, 3, Draw.alpha(Theme.bg(), (float) (opacity / 100)));
        for (int i = 0; i < count; i++) {
            int ix = x + PAD + column(i) * CELL, iy = y + PAD + row(i, both) * CELL;
            ItemStack stack = worn(i, sample);
            if (i >= SLOTS.length && !sample && !Equipment.known()) {
                Draw.roundedRect(g, ix + 1, iy + 1, 14, 14, 3, Draw.alpha(Theme.bg(), .55f));
                g.text(font, "?", ix + 8 - font.width("?") / 2, iy + 4, Draw.alpha(Theme.muted(), .9f), true);
                continue;
            }
            if (stack.isEmpty()) continue;
            g.item(stack, ix, iy);
            g.itemDecorations(font, stack, ix, iy);
        }
        return new int[]{w, h};
    }

    /** Which piece the point is over, in the readout's own unscaled pixels, or -1. */
    static int index(double x, double y) {
        boolean both = both(false);
        for (int i = 0; i < (both ? SLOTS.length + Equipment.SLOTS : SLOTS.length); i++) {
            int ix = PAD + column(i) * CELL, iy = PAD + row(i, both) * CELL;
            if (x >= ix && x < ix + 16 && y >= iy && y < iy + 16) return i;
        }
        return -1;
    }

    private static void tooltip(GuiGraphicsExtractor g, int mx, int my) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled || mc.player == null || mc.level == null || mc.gui.hud.isHidden()) return;
        int[] b = HudLayout.bounds(ID);
        if (b == null) return;
        float scale = HudLayout.scale(ID);
        int i = index((mx - b[0]) / scale, (my - b[1]) / scale);
        ItemStack stack = i < 0 ? ItemStack.EMPTY : worn(i, false);
        boolean unseen = i >= SLOTS.length && !Equipment.known();
        if (stack.isEmpty() && !unseen) return;
        g.nextStratum();
        if (unseen) g.setTooltipForNextFrame(Component.literal(NAMES[i - SLOTS.length] + ": open Stats & Equipment once to show it"), mx, my);
        else g.setTooltipForNextFrame(mc.font, stack, mx, my);
        // This runs after the game drew its own tooltips, so ours is drawn now.
        g.extractDeferredElements(mx, my, 0f);
    }
}
