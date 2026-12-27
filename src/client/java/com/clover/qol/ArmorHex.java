package com.clover.qol;

import com.clover.ui.Module;
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * An armor piece's colour as a hex code under its name. Seymour's armor is worth what its
 * colour is, and the game only says "Dyed". It is the item's real colour, whatever dye the
 * customizer draws over it.
 */
public final class ArmorHex {
    private ArmorHex() { }

    /** How Hypixel notes it in the item's own data: "58:252:249". */
    private static final Pattern NOTED = Pattern.compile("^(\\d{1,3}):(\\d{1,3}):(\\d{1,3})$");
    private static final Identifier LAST = Identifier.fromNamespaceAndPath("clover", "last");
    private static boolean enabled = true;

    public static Module module() {
        return new Module("inventory.armorHex", "Armor Hex Codes", "The color code of leather armor, right below its name.", "Inventory",
                () -> enabled, v -> enabled = v, List.of());
    }

    public static void init() {
        // After every other mod, so a hex line that is already there can be seen.
        ItemTooltipCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
        ItemTooltipCallback.EVENT.register(LAST, (stack, context, flag, lines) -> {
            if (!enabled || lines.isEmpty()) return;
            // Seymour Analyzer writes its own.
            for (Component line : lines) if (line.getString().startsWith("Hex: #")) return;
            int colour = colour(stack);
            // The code itself stays grey: a dark one in its own colour could not be read.
            if (colour >= 0) lines.add(1, Component.literal("■ ").withColor(colour)
                    .append(Component.literal(String.format(Locale.ROOT, "#%06X", colour)).withStyle(ChatFormatting.GRAY)));
        });
    }

    /** The armor's colour, or -1 for anything without one. */
    static int colour(ItemStack stack) {
        var dyed = stack.get(DataComponents.DYED_COLOR);
        if (dyed != null) return dyed.rgb() & 0xFFFFFF;
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null || !stack.has(DataComponents.EQUIPPABLE)) return -1;
        Matcher m = NOTED.matcher(data.copyTag().getStringOr("color", ""));
        return m.matches() ? (Integer.parseInt(m.group(1)) & 255) << 16 | (Integer.parseInt(m.group(2)) & 255) << 8 | Integer.parseInt(m.group(3)) & 255 : -1;
    }
}
