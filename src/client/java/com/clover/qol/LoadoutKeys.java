package com.clover.qol;

import com.clover.Servers;
import com.clover.Text;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The hotbar keys put on a loadout while Hypixel's Loadouts menu is open.
 *
 * They are the game's own hotbar keys, so rebinding those in Controls moves these too. One press is
 * one left-click on one loadout: it never opens the menu, turns its page or clicks twice.
 */
public final class LoadoutKeys {
    private LoadoutKeys() { }

    private static final Pattern MENU = Pattern.compile("^(?:\\(\\d+/\\d+\\) )?Loadouts$");
    /** The first nine of the twelve on a page, which sit three to a row on the right of the menu. */
    private static final int[] SLOTS = {14, 15, 16, 23, 24, 25, 32, 33, 34};

    private static boolean enabled = true, labels = true;
    /** The key being held, so the game's key repeat does not click again. */
    private static int held = Keybinds.NONE;

    public static Module module() {
        return new Module("inventory.loadoutKeys", "Loadout Keys", "Your hotbar keys pick a loadout in /loadouts.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Note("Your keys", () -> "Hotbar 1 to 9 put on the first nine loadouts of the page you are on. "
                        + "They follow the hotbar keys you have set in Controls."),
                new Setting.Toggle("Show the keys", "Each loadout has its key in the corner.", () -> labels, v -> labels = v)));
    }

    public static void init() {
        // Watched here and not by its release, which goes missing when the server swaps the window.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (held != Keybinds.NONE && !Keybinds.isDown(mc.getWindow(), held)) held = Keybinds.NONE;
        });
    }

    private static boolean open(Screen screen) {
        return enabled && Servers.active() && screen instanceof AbstractContainerScreen<?> s
                && MENU.matcher(Text.plain(s.getTitle())).matches();
    }

    public static boolean keyPressed(AbstractContainerScreen<?> screen, KeyEvent event) {
        return press(screen, key -> key.matches(event), event.key());
    }

    /** For a hotbar key set to a mouse button. The left and right ones always click what is under them. */
    public static boolean mouseClicked(AbstractContainerScreen<?> screen, MouseButtonEvent event) {
        return event.button() != InputConstants.MOUSE_BUTTON_LEFT && event.button() != InputConstants.MOUSE_BUTTON_RIGHT
                && press(screen, key -> key.matchesMouse(event), Keybinds.NONE);
    }

    /** Whether the press was a hotbar key in the Loadouts menu, so the game does not also swap items with it. */
    private static boolean press(AbstractContainerScreen<?> screen, Predicate<KeyMapping> pressed, int code) {
        if (!open(screen)) return false;
        Minecraft mc = Minecraft.getInstance();
        KeyMapping[] keys = mc.options.keyHotbarSlots;
        for (int i = 0; i < SLOTS.length; i++) {
            if (!pressed.test(keys[i])) continue;
            if (code == Keybinds.NONE || code != held) click(mc, screen, SLOTS[i]);
            held = code;
            return true;
        }
        return false;
    }

    private static void click(Minecraft mc, AbstractContainerScreen<?> screen, int index) {
        List<Slot> slots = screen.getMenu().slots;
        if (mc.player == null || mc.gameMode == null || index >= slots.size() || !loadout(slots.get(index))) return;
        // The game shows a clicked item on the cursor until the server has answered.
        if (!screen.getMenu().getCarried().isEmpty()) return;
        mc.gameMode.handleContainerInput(screen.getMenu().containerId, slots.get(index).index, 0, ContainerInput.PICKUP, mc.player);
    }

    /** Something to put on: not the background, and not a loadout with nothing in it yet. */
    private static boolean loadout(Slot slot) {
        ItemStack stack = slot.getItem();
        if (stack.isEmpty() || slot.container instanceof Inventory
                || BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("stained_glass_pane")) return false;
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore != null) for (Component line : lore.lines())
            if (Text.plain(line).toLowerCase(Locale.ROOT).contains("must customize this loadout")) return false;
        return true;
    }

    /** The key in the slot's corner. */
    public static void overSlot(GuiGraphicsExtractor g, Slot slot) {
        if (!labels || slot.container instanceof Inventory) return;
        int i = 0;
        while (i < SLOTS.length && SLOTS[i] != slot.index) i++;
        Minecraft mc = Minecraft.getInstance();
        if (i == SLOTS.length || !open(mc.gui.screen()) || !loadout(slot)) return;
        KeyMapping key = mc.options.keyHotbarSlots[i];
        if (key.isUnbound()) return;
        Font font = CloverFont.get();
        InputConstants.Key bound = KeyMappingHelper.getBoundKeyOf(key);
        String name = bound.getType() == InputConstants.Type.MOUSE ? Keybinds.label(Keybinds.mouse(bound.getValue()))
                : key.getTranslatedKeyMessage().getString();
        String label = font.plainSubstrByWidth(name, 16);
        Draw.rect(g, slot.x - 1, slot.y - 1, font.width(label) + 3, 9, 0xB0000000);
        Draw.text(g, font, label, slot.x + 1, slot.y, Theme.accent());
    }
}
