package com.clover.qol;

import com.clover.Servers;
import com.clover.ui.Draw;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Locked inventory slots: nothing moves, sells or drops an item out of one until you unlock it.
 *
 * It only ever stops a click of yours. Goopendium could also link two slots so that a Shift-click
 * swapped them; that sends a different click from the one you made, so it is not here.
 */
public final class SlotLock {
    private SlotLock() { }

    private static final String ID = "inventory.slotLock", KEY_ID = ID + ".lock";
    /** The highest index in a player's inventory: armor and the off hand come after the 36 slots. */
    private static final int LAST = 40;

    private static boolean enabled = false, loaded, mouseWasDown;
    private static final Set<Integer> LOCKED = new LinkedHashSet<>();

    public static Module module() {
        return new Module(ID, "Slot Lock", "Lock slots so you cannot drop their items.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.KeyAction(KEY_ID, "Lock key", "Press it with the mouse over a slot in your inventory.", "Open inventory", () -> {
                    Minecraft mc = Minecraft.getInstance();
                    // The key alone does nothing outside a window; this is the button in the menu.
                    if (mc.player != null && mc.gui.screen() != null) mc.gui.setScreen(new InventoryScreen(mc.player));
                }),
                new Setting.Action("Unlock everything", "Take every lock off.", "Unlock", () -> { LOCKED.clear(); save(); })));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            // A mouse button bound as the lock key sends no key event, so only those are watched here.
            int key = Keybinds.get(KEY_ID);
            boolean down = on() && Keybinds.isMouse(key) && mc.gui.screen() instanceof AbstractContainerScreen<?>
                    && Keybinds.isDown(mc.getWindow(), key);
            if (down && !mouseWasDown) toggle(cursorSlot((AbstractContainerScreen<?>) mc.gui.screen()));
            mouseWasDown = down;
        });
    }

    private static boolean on() { return enabled && Servers.active(); }

    /** The player inventory index behind this slot, or -1 for a chest's own slots. */
    private static int index(Slot slot) {
        return slot != null && slot.container instanceof Inventory ? slot.getContainerSlot() : -1;
    }

    public static boolean locked(Slot slot) {
        int i = index(slot);
        return on() && i >= 0 && LOCKED.contains(i);
    }

    private static void toggle(Slot slot) {
        int i = index(slot);
        if (i < 0) return;
        if (!LOCKED.remove(i)) LOCKED.add(i);
        save();
    }

    public static boolean keyPressed(AbstractContainerScreen<?> screen, int key) {
        if (!on() || key < 0 || key != Keybinds.get(KEY_ID)) return false;
        Slot slot = cursorSlot(screen);
        if (index(slot) < 0) return false;
        toggle(slot);
        return true;
    }

    private static Slot cursorSlot(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()) - screen.leftPos;
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow()) - screen.topPos;
        for (Slot slot : screen.getMenu().slots)
            if (slot.isActive() && x >= slot.x - 1 && x < slot.x + 17 && y >= slot.y - 1 && y < slot.y + 17) return slot;
        return null;
    }

    // ── stopping a move ───────────────────────────────────────────────────────

    /** The drop key with no window open. */
    public static boolean protectSelectedDrop() {
        Minecraft mc = Minecraft.getInstance();
        return on() && mc.player != null && LOCKED.contains(mc.player.getInventory().getSelectedSlot());
    }

    /** Whether the window should ignore this click, because it would move something out of or into a locked slot. */
    public static boolean intercept(AbstractContainerScreen<?> screen, Slot slot, int button, ContainerInput input) {
        if (!on() || slot == null) return false;
        if (locked(slot)) return true;
        if (input == ContainerInput.SWAP && LOCKED.contains(button)) return true;
        if (input == ContainerInput.PICKUP_ALL && collectsLocked(screen)) return true;
        return input == ContainerInput.QUICK_MOVE && wouldMoveIntoLocked(screen, slot);
    }

    private static boolean collectsLocked(AbstractContainerScreen<?> screen) {
        ItemStack carried = screen.getMenu().getCarried();
        if (carried.isEmpty()) return false;
        for (Slot slot : screen.getMenu().slots) {
            if (locked(slot) && ItemStack.isSameItemSameComponents(carried, slot.getItem())) return true;
        }
        return false;
    }

    private static boolean wouldMoveIntoLocked(AbstractContainerScreen<?> screen, Slot source) {
        ItemStack item = source.getItem();
        if (item.isEmpty()) return false;

        List<Slot> destinations = new ArrayList<>();
        if (screen.getMenu() instanceof InventoryMenu) {
            if (source.index >= 9 && source.index < 45) {
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    EquipmentSlot equipment = mc.player.getEquipmentSlotForItem(item);
                    int equipmentIndex = equipment.getType() == EquipmentSlot.Type.HUMANOID_ARMOR
                            ? 8 - equipment.getIndex() : equipment == EquipmentSlot.OFFHAND ? 45 : -1;
                    if (equipmentIndex >= 0) {
                        Slot target = screen.getMenu().getSlot(equipmentIndex);
                        if (target.getItem().isEmpty() && locked(target)) return true;
                    }
                }
            }
            int start = source.index >= 9 && source.index < 36 ? 36 :
                    source.index >= 36 && source.index < 45 ? 9 : 9;
            int end = source.index >= 9 && source.index < 36 ? 45 :
                    source.index >= 36 && source.index < 45 ? 36 : 45;
            boolean reverse = source.index == 0;
            for (int i = reverse ? end - 1 : start; reverse ? i >= start : i < end; i += reverse ? -1 : 1) {
                destinations.add(screen.getMenu().getSlot(i));
            }
        } else if (index(source) < 0) {
            // Container output goes to the player inventory, hotbar first in vanilla menus.
            for (int i = screen.getMenu().slots.size() - 1; i >= 0; i--) {
                Slot target = screen.getMenu().slots.get(i);
                if (index(target) >= 0) destinations.add(target);
            }
        } else {
            // Moving a player item into a container cannot fill another player lock.
            return false;
        }

        int remaining = item.getCount();
        if (item.isStackable()) for (Slot target : destinations) {
            ItemStack existing = target.getItem();
            if (existing.isEmpty() || !ItemStack.isSameItemSameComponents(item, existing)) continue;
            int room = target.getMaxStackSize(item) - existing.getCount();
            if (room <= 0) continue;
            if (locked(target)) return true;
            remaining -= room;
            if (remaining <= 0) return false;
        }
        for (Slot target : destinations) {
            if (!target.getItem().isEmpty() || !target.mayPlace(item)) continue;
            return locked(target);
        }
        return false;
    }

    // ── on screen ─────────────────────────────────────────────────────────────

    /** A small padlock in the slot's corner. */
    public static void overSlot(GuiGraphicsExtractor g, Slot slot) {
        if (!locked(slot)) return;
        int c = Theme.accent(), x = slot.x + 1, y = slot.y + 1;
        Draw.rect(g, x - 1, y - 1, 8, 9, 0x90000000);
        Draw.rect(g, x + 1, y, 4, 1, c);
        Draw.rect(g, x + 1, y + 1, 1, 2, c);
        Draw.rect(g, x + 4, y + 1, 1, 2, c);
        Draw.rect(g, x, y + 3, 6, 4, c);
    }

    // ── on disk ───────────────────────────────────────────────────────────────

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("slot-locks.txt"); }

    public static void load() {
        if (loaded) return;
        loaded = true;
        if (Keybinds.get(KEY_ID) == Keybinds.NONE) Keybinds.set(KEY_ID, InputConstants.KEY_L);
        try {
            if (!Files.exists(file())) return;
            for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                int slot = Integer.parseInt(line.trim());
                if (slot >= 0 && slot <= LAST) LOCKED.add(slot);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[Clover] could not read slot locks: " + e);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), LOCKED.stream().map(String::valueOf).toList(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[Clover] could not save slot locks: " + e);
        }
    }
}
