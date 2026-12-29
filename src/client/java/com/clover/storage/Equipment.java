package com.clover.storage;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.rift.RiftGuide;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The necklace, cloak, belt and gloves you have on. Hypixel never sends these as worn items, so they are
 * read whenever one of its menus shows them or you put one on by hand, and remembered for each profile.
 */
public final class Equipment {
    private Equipment() { }

    public static final int SLOTS = 4;
    private static final Pattern MENU = Pattern.compile("^(?:Stats & Equipment|Your Equipment and Stats|(?:\\(\\d+/\\d+\\) )?Loadouts)$");
    private static final Pattern SETS = Pattern.compile("^(?:\\(\\d+/\\d+\\) )?Equipment Sets$");
    private static final Pattern KIND = Pattern.compile("\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL|SUPREME)\\b.*\\b(NECKLACE|CLOAK|BELT|GLOVES|BRACELET)\\b");
    private static final Pattern PUT_ON = Pattern.compile("^You equipped an? (.+)!$");
    private static final long HELD_FOR = 3000;

    private record Held(ItemStack stack, int slot, long at) { }

    /** The Rift has a set of its own. Null until it has been seen. */
    private static ItemStack[] normal, rift;
    private static String loaded;

    private static final Deque<Held> HELD = new ArrayDeque<>();
    private static ItemStack hand = ItemStack.EMPTY, handCopy = hand;
    private static int handSlot = -1;
    /** The set marked as worn while its menu is open. */
    private static int wornSet = -1;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.level == null || !SkyBlock.here()) return;
            load(mc);
            hold(mc.player.getMainHandItem());
            if (mc.gui.screen() instanceof AbstractContainerScreen<?> s) read(s);
            else wornSet = -1;
        });
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message)); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message)); });
    }

    /** Whether it has been seen on this profile. */
    public static boolean known() { return worn() != null; }

    /** 0 to 3 for the necklace, cloak, belt and gloves. */
    public static ItemStack get(int slot) {
        ItemStack[] worn = worn();
        return worn == null ? ItemStack.EMPTY : worn[slot];
    }

    private static ItemStack[] worn() { return RiftGuide.here() ? rift : normal; }

    // ── seeing it ────────────────────────────────────────────────────────────

    private static void read(AbstractContainerScreen<?> s) {
        String title = Text.plain(s.getTitle()).trim();
        if (MENU.matcher(title).matches()) column(s, 1);
        else if (SETS.matcher(title).matches()) {
            int set = -1;
            for (int i = 0; i < 9; i++) if (item(s, 36 + i).is(Items.DYE.lime())) { set = i; break; }
            if (set >= 0) {
                wornSet = set;
                column(s, set);
            } else if (wornSet >= 0 && dye(item(s, 36 + wornSet))) {
                // It was just taken off.
                wornSet = -1;
                put(none());
            }
        }
    }

    private static void column(AbstractContainerScreen<?> s, int column) {
        int top = MENU.matcher(Text.plain(s.getTitle()).trim()).matches() ? 1 : 0;
        ItemStack[] seen = none();
        for (int i = 0; i < SLOTS; i++) {
            ItemStack stack = item(s, (top + i) * 9 + column);
            // An empty place has a glass pane in it, so nothing at all means the menu is still filling.
            if (stack.isEmpty()) return;
            String name = Text.plain(stack.getHoverName()).trim().toLowerCase(Locale.ROOT);
            if (!pane(stack) && !name.startsWith("empty") && !name.startsWith("slot ")) seen[i] = stack.copy();
        }
        put(seen);
    }

    private static ItemStack item(AbstractContainerScreen<?> s, int index) {
        List<Slot> slots = s.getMenu().slots;
        return index >= slots.size() || slots.get(index).container instanceof Inventory ? ItemStack.EMPTY : slots.get(index).getItem();
    }

    private static boolean pane(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("stained_glass_pane"); }

    private static boolean dye(ItemStack stack) { return BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().endsWith("_dye"); }

    /** By the time the chat says it went on, the piece it replaced is already in the hand. */
    private static void hold(ItemStack stack) {
        long now = System.currentTimeMillis();
        if (stack != hand) {
            hand = stack;
            handSlot = kind(stack);
            handCopy = handSlot < 0 ? ItemStack.EMPTY : stack.copy();
        }
        while (!HELD.isEmpty() && now - HELD.getFirst().at > HELD_FOR) HELD.removeFirst();
        if (handSlot < 0) return;
        if (!HELD.isEmpty() && HELD.getLast().stack == handCopy) HELD.removeLast();
        HELD.addLast(new Held(handCopy, handSlot, now));
    }

    private static int kind(ItemStack stack) {
        ItemLore lore = stack.get(DataComponents.LORE);
        if (lore == null) return -1;
        for (int i = lore.lines().size() - 1; i >= 0; i--) {
            Matcher m = KIND.matcher(Text.plain(lore.lines().get(i)));
            if (m.find()) return switch (m.group(1)) {
                case "NECKLACE" -> 0;
                case "CLOAK" -> 1;
                case "BELT" -> 2;
                default -> 3;
            };
        }
        return -1;
    }

    private static void chat(String line) {
        if (HELD.isEmpty() || !SkyBlock.here()) return;
        Matcher m = PUT_ON.matcher(line.trim());
        if (!m.matches()) return;
        for (Held h : HELD) if (Text.plain(h.stack.getHoverName()).trim().equals(m.group(1).trim())) {
            // Without the other three nothing is known yet, and a half filled row would look like the rest is empty.
            if (worn() == null) return;
            ItemStack[] now = worn().clone();
            now[h.slot] = h.stack;
            put(now);
            return;
        }
    }

    private static ItemStack[] none() {
        ItemStack[] out = new ItemStack[SLOTS];
        Arrays.fill(out, ItemStack.EMPTY);
        return out;
    }

    private static void put(ItemStack[] seen) {
        ItemStack[] was = worn();
        boolean same = was != null;
        for (int i = 0; same && i < SLOTS; i++) same = ItemStack.matches(was[i], seen[i]);
        if (same) return;
        if (RiftGuide.here()) rift = seen;
        else normal = seen;
        save();
    }

    // ── remembering it ───────────────────────────────────────────────────────

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "equipment.nbt" : "equipment-" + profile + ".nbt");
    }

    private static void load(Minecraft mc) {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        loaded = profile;
        normal = rift = null;
        HELD.clear();
        BackgroundNbt.flush();
        if (!Files.exists(file(profile))) return;
        try {
            CompoundTag root = NbtIo.readCompressed(file(profile), NbtAccounter.create(4L * 1024 * 1024));
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, mc.level.registryAccess());
            normal = list(root, "normal", ops);
            rift = list(root, "rift", ops);
        } catch (Exception e) {
            System.err.println("[Clover] equipment unreadable: " + e);
        }
    }

    private static ItemStack[] list(CompoundTag root, String name, RegistryOps<Tag> ops) {
        ListTag in = root.getListOrEmpty(name);
        if (in.size() != SLOTS) return null;
        ItemStack[] out = none();
        for (int i = 0; i < SLOTS; i++) out[i] = ItemStack.OPTIONAL_CODEC.parse(ops, in.get(i)).result().orElse(ItemStack.EMPTY);
        return out;
    }

    private static void save() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || loaded == null) return;
        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, mc.level.registryAccess());
            CompoundTag root = new CompoundTag();
            write(root, "normal", normal, ops);
            write(root, "rift", rift, ops);
            BackgroundNbt.write(root, file(loaded), "equipment");
        } catch (RuntimeException e) {
            System.err.println("[Clover] could not save equipment: " + e);
        }
    }

    private static void write(CompoundTag root, String name, ItemStack[] items, RegistryOps<Tag> ops) {
        if (items == null) return;
        ListTag out = new ListTag();
        for (ItemStack stack : items) out.add(ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack).result().orElseGet(CompoundTag::new));
        root.put(name, out);
    }
}
