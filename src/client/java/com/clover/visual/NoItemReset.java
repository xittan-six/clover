package com.clover.visual;

import com.clover.ui.Module;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Objects;

/**
 * Keeps the held item still when the server only rewrites it.
 *
 * Vanilla lowers and raises the item in your hand whenever the stack changes in any
 * component other than a few it ignores. SkyBlock rewrites the held item constantly - a
 * drill's fuel and a tool's counters change in the lore on every block - so mining made
 * the hand dip on each break. Same item, same identity, is the same thing in your hand,
 * so the swap is shown instantly instead. Drawing only; nothing sent changes.
 */
public final class NoItemReset {
    private NoItemReset() { }

    private static boolean on = true;

    public static Module module() {
        return new Module("visual.noItemReset", "No Item Reset",
                "Your held item stops dipping as it updates.", "Visual",
                () -> on, v -> on = v, List.of());
    }

    /**
     * True when the change should not replay the equip animation. The identity is the
     * item's SkyBlock uuid when it has one, else its name, so
     * swapping to a different drill still animates while the same drill's lore ticking
     * over does not.
     */
    public static boolean sameItem(ItemStack shown, ItemStack held) {
        if (!on || !com.clover.Servers.active()) return false;
        if (shown.isEmpty() || held.isEmpty() || shown.getItem() != held.getItem()) return false;
        return Objects.equals(key(shown), key(held));
    }

    private static String key(ItemStack stack) {
        var data = stack.get(DataComponents.CUSTOM_DATA);
        String uuid = data == null ? "" : data.copyTag().getStringOr("uuid", "");
        return uuid.isEmpty() ? stack.getHoverName().getString() : uuid;
    }
}
