package com.clover.qol;

import com.clover.Servers;
import com.clover.custom.Customize;
import com.clover.ui.Draw;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Auto Sell: sells what is on your list while /trades or /boostercookiemenu is open.
 *
 * This is the one part of Clover that clicks for the player, which Hypixel's rules forbid. It is
 * off until switched on and its page says so. It never opens a menu, and "Sell for me" can be
 * turned off to only light the items up.
 */
public final class SellList {
    private SellList() { }

    private static final String ID = "inventory.sellList", MARK = ID + ".mark";
    private static final int LIT = 0xFF5BE38A;
    /** Ids many different items share, where only the name says which one it is. */
    private static final Set<String> SHARED = Set.of("ENCHANTED_BOOK", "POTION", "RUNE", "UNIQUE_RUNE", "ATTRIBUTE_SHARD");

    private static boolean enabled = false, auto = true, guard = true, tellFull = true;
    private static boolean loaded, mouseWasDown, selling, wasFull;
    private static long toldAt;
    /** As in Goopendium: a moment after the menu opens, then a moment between clicks. */
    private static final int OPEN_TICKS = 3, CLICK_TICKS = 2, CLOSED_TICKS = 10;
    private static AbstractContainerScreen<?> menu;
    private static int wait, away;
    private static boolean paused;
    /** What was clicked in each slot this visit, so an item that will not sell is tried once. */
    private static final Map<Integer, ItemStack> TRIED = new HashMap<>();
    /** What an item is known by, and the name to show for it. */
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();

    public static Module module() {
        return new Module(ID, "Auto Sell", "Sells your list in /trades or the cookie menu.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Note("Your list", SellList::status),
                new Setting.KeyAction(MARK, "Add or remove key", "Press it with the mouse over an item in any menu.", "Use held item", SellList::held),
                new Setting.Note("Ban risk", () -> "Hypixel does not allow mods that click for you, and can ban an account for it. "
                        + "Turn off Sell for me to only light the items up and click them yourself."),
                new Setting.Toggle("Sell for me", "Only while /trades or /boostercookiemenu is open. It never opens them.", () -> auto, v -> auto = v),
                new Setting.Toggle("Only sell what is listed", "Blocks your clicks on other items in those two menus.", () -> guard, v -> guard = v),
                new Setting.Toggle("Tell me when I'm full", "A line in chat when your inventory fills up with things to sell.", () -> tellFull, v -> tellFull = v),
                new Setting.Action("Clear the list", "Take every item off.", "Clear", () -> { ITEMS.clear(); save(); })));
    }

    private static boolean on() { return enabled && Servers.active(); }

    private static String status() {
        if (ITEMS.isEmpty()) return "Nothing yet. Hold an item, or point at one in a menu, and add it with the key below.";
        return String.join(", ", ITEMS.values());
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            AbstractContainerScreen<?> screen = mc.gui.screen() instanceof AbstractContainerScreen<?> s ? s : null;
            selling = on() && screen != null && buys(screen);
            int key = Keybinds.get(MARK);
            boolean down = on() && screen != null && Keybinds.isMouse(key) && Keybinds.isDown(mc.getWindow(), key);
            if (down && !mouseWasDown) mark(screen);
            mouseWasDown = down;
            sell(mc, screen);
            full(mc);
        });
    }

    // ── the list ──────────────────────────────────────────────────────────────

    private static String name(ItemStack stack) {
        // The server's own name: Clover may be showing another one that the player made up.
        Component given = stack.get(DataComponents.CUSTOM_NAME);
        return ChatFormatting.stripFormatting((given == null ? stack.getHoverName() : given).getString()).trim();
    }

    private static String key(ItemStack stack) {
        String id = Customize.skyBlockId(stack);
        return id.isEmpty() || SHARED.contains(id) ? "name:" + name(stack) : id;
    }

    public static boolean listed(ItemStack stack) {
        return !stack.isEmpty() && !ITEMS.isEmpty() && ITEMS.containsKey(key(stack));
    }

    private static void toggle(ItemStack stack) {
        // The SkyBlock Menu star sits in the hotbar on every profile and can never be sold.
        if (stack.isEmpty() || Customize.skyBlockId(stack).equals("SKYBLOCK_MENU")) return;
        // Editing the list in the menu itself must not sell something the moment it is added.
        paused = selling;
        String name = name(stack);
        boolean gone = ITEMS.remove(key(stack)) != null;
        if (!gone) ITEMS.put(key(stack), name);
        save();
        say(Component.literal(name + (gone ? " is off your sell list." : " is on your sell list.")
                + (!gone && selling && auto ? " It sells the next time you open this." : "")));
    }

    private static void held() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) toggle(mc.player.getMainHandItem());
    }

    public static boolean keyPressed(AbstractContainerScreen<?> screen, int key) {
        return on() && key >= 0 && key == Keybinds.get(MARK) && mark(screen);
    }

    private static boolean mark(AbstractContainerScreen<?> screen) {
        Minecraft mc = Minecraft.getInstance();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()) - screen.leftPos;
        double y = mc.mouseHandler.getScaledYPos(mc.getWindow()) - screen.topPos;
        for (Slot slot : screen.getMenu().slots) {
            if (!slot.isActive() || x < slot.x - 1 || x >= slot.x + 17 || y < slot.y - 1 || y >= slot.y + 17) continue;
            if (!mine(slot) || slot.getItem().isEmpty()) return false;
            toggle(slot.getItem());
            return true;
        }
        return false;
    }

    // ── in /trades and /boostercookiemenu ─────────────────────────────────────

    private static boolean mine(Slot slot) { return slot.container instanceof Inventory; }

    /** Both menus have a Sell Item button, which turns into the last thing sold. */
    private static boolean buys(AbstractContainerScreen<?> screen) {
        String title = ChatFormatting.stripFormatting(screen.getTitle().getString()).trim();
        if (!title.equalsIgnoreCase("Trades") && !title.equalsIgnoreCase("Booster Cookie")) return false;
        for (Slot slot : screen.getMenu().slots) {
            if (mine(slot)) continue;
            ItemStack stack = slot.getItem();
            if (stack.isEmpty()) continue;
            if (name(stack).equals("Sell Item")) return true;
            ItemLore lore = stack.get(DataComponents.LORE);
            if (lore != null) for (Component line : lore.lines())
                if (line.getString().toLowerCase(java.util.Locale.ROOT).contains("click to buyback")) return true;
        }
        return false;
    }

    private static void sell(Minecraft mc, AbstractContainerScreen<?> screen) {
        if (!selling) {
            // The server may swap the window after a sale, which is still the same visit.
            if (++away > CLOSED_TICKS) {
                menu = null;
                paused = false;
                TRIED.clear();
            }
            return;
        }
        away = 0;
        if (menu != screen) {
            menu = screen;
            wait = OPEN_TICKS;
        }
        if (!auto || paused || mc.player == null || mc.gameMode == null) return;
        if (wait > 0) {
            wait--;
            return;
        }
        // The game shows a clicked item on the cursor until the server has taken it.
        if (!screen.getMenu().getCarried().isEmpty()) return;
        for (Slot slot : screen.getMenu().slots) {
            ItemStack stack = slot.getItem();
            if (!mine(slot) || !listed(stack) || SlotLock.locked(slot)) continue;
            ItemStack before = TRIED.get(slot.index);
            if (before != null && ItemStack.matches(before, stack)) continue;
            TRIED.put(slot.index, stack.copy());
            mc.gameMode.handleContainerInput(screen.getMenu().containerId, slot.index, 0, ContainerInput.PICKUP, mc.player);
            wait = CLICK_TICKS;
            return;
        }
    }

    /** Whether to drop this click, because it would sell something that is not on the list. */
    public static boolean intercept(AbstractContainerScreen<?> screen, Slot slot) {
        // Buying something, or buying a sale back, must not have it sold again.
        if (selling && slot != null && !mine(slot) && !slot.getItem().isEmpty()) paused = true;
        return on() && guard && !ITEMS.isEmpty() && slot != null && mine(slot) && !slot.getItem().isEmpty()
                && !listed(slot.getItem()) && buys(screen);
    }

    public static void overSlot(GuiGraphicsExtractor g, Slot slot) {
        if (!selling || ITEMS.isEmpty() || !mine(slot) || slot.getItem().isEmpty()) return;
        if (!listed(slot.getItem()) || SlotLock.locked(slot)) {
            g.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, 0x90101014);
            return;
        }
        float pulse = .75f + .25f * (float) Math.sin(System.currentTimeMillis() / 260.0);
        g.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, Draw.alpha(LIT, .16f * pulse));
        Draw.frame(g, slot.x - 1, slot.y - 1, 18, 18, Draw.alpha(LIT, pulse));
    }

    // ── a full inventory ──────────────────────────────────────────────────────

    private static void full(Minecraft mc) {
        if (!on() || !tellFull || mc.player == null || ITEMS.isEmpty()) {
            wasFull = false;
            return;
        }
        int stacks = 0;
        boolean full = true;
        for (int i = 0; i < 36 && full; i++) {
            ItemStack stack = mc.player.getInventory().getItem(i);
            if (stack.isEmpty()) full = false;
            else if (listed(stack)) stacks++;
        }
        long now = System.currentTimeMillis();
        // Picking up and dropping the last stack would otherwise fill chat with this.
        if (full && !wasFull && stacks > 0 && now - toldAt > 30_000) {
            toldAt = now;
            say(Component.literal("Your inventory is full, with " + stacks
                + (stacks == 1 ? " stack" : " stacks") + " to sell."));
        }
        wasFull = full;
    }

    private static void say(Component text) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ")
                .withStyle(ChatFormatting.GREEN).append(Component.empty().withStyle(ChatFormatting.GRAY).append(text)));
    }

    // ── on disk ───────────────────────────────────────────────────────────────

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("sell-list.txt"); }

    public static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) {
                // Only the first time, so a key the player takes off stays off.
                if (Keybinds.get(MARK) == Keybinds.NONE) Keybinds.set(MARK, InputConstants.KEY_K);
                save();
                return;
            }
            for (String line : Files.readAllLines(file(), StandardCharsets.UTF_8)) {
                String[] p = line.split("\t", 2);
                if (p.length == 2) ITEMS.put(p[0], p[1]);
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[Clover] could not read the sell list: " + e);
        }
    }

    private static void save() {
        try {
            Files.createDirectories(file().getParent());
            Files.write(file(), ITEMS.entrySet().stream().map(e -> e.getKey() + "\t" + e.getValue()).toList(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            System.err.println("[Clover] could not save the sell list: " + e);
        }
    }
}
