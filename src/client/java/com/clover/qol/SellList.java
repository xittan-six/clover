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
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A list of what you sell, lit up in any menu that buys.
 *
 * It never clicks. Hypixel bans anything that plays for you, so each sale is a click of the
 * player's own; what Clover does is show where to click, and drop a click that would have
 * sold something that is not on the list.
 */
public final class SellList {
    private SellList() { }

    private static final String ID = "inventory.sellList", MARK = ID + ".mark", OPEN = ID + ".open";
    private static final int LIT = 0xFF5BE38A;
    /** Ids many different items share, where only the name says which one it is. */
    private static final Set<String> SHARED = Set.of("ENCHANTED_BOOK", "POTION", "RUNE", "UNIQUE_RUNE", "ATTRIBUTE_SHARD");

    private static boolean enabled = false, guard = true, tellFull = true;
    private static boolean loaded, mouseWasDown, selling, wasFull;
    private static long toldAt;
    /** What an item is known by, and the name to show for it. */
    private static final Map<String, String> ITEMS = new LinkedHashMap<>();

    public static Module module() {
        return new Module(ID, "Sell List", "Light up what you sell in /trades.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Note("Your list", SellList::status),
                new Setting.KeyAction(MARK, "Add or remove key", "Press it with the mouse over an item in any menu.", "Use held item", SellList::held),
                new Setting.KeyAction(OPEN, "Open /trades", "Opens the menu. You click each item to sell it.", "Open", SellList::open),
                new Setting.Toggle("Only sell what is listed", "Blocks clicks on your other items in a menu that buys.", () -> guard, v -> guard = v),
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
        String name = name(stack);
        boolean gone = ITEMS.remove(key(stack)) != null;
        if (!gone) ITEMS.put(key(stack), name);
        save();
        say(Component.literal(name + (gone ? " is off your sell list." : " is on your sell list.")));
    }

    private static void held() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) toggle(mc.player.getMainHandItem());
    }

    private static void open() {
        Minecraft mc = Minecraft.getInstance();
        if (on() && mc.getConnection() != null) mc.getConnection().sendCommand("trades");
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

    // ── in a menu that buys ───────────────────────────────────────────────────

    private static boolean mine(Slot slot) { return slot.container instanceof Inventory; }

    /** /trades, a shop and the Booster Cookie menu all have a Sell Item button, which turns into the last thing sold. */
    private static boolean buys(AbstractContainerScreen<?> screen) {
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

    /** Whether to drop this click, because it would sell something that is not on the list. */
    public static boolean intercept(AbstractContainerScreen<?> screen, Slot slot) {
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
                + (stacks == 1 ? " stack" : " stacks") + " to sell. ").append(Component.literal("[Open /trades]")
                .withStyle(s -> s.withColor(ChatFormatting.YELLOW).withClickEvent(new ClickEvent.RunCommand("/trades")))));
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
