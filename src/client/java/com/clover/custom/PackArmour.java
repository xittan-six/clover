package com.clover.custom;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SkullBlock;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;

/**
 * Catharsis is the mod that lets a texture pack (FurfSky) give SkyBlock armour its own look.
 * It draws that look in place of the piece's normal texture, dye and all, so a piece you
 * restyled would still show the pack's armour. This takes the pack's look off those pieces
 * just before they are drawn, and leaves every other piece as the pack has it.
 */
public final class PackArmour {

    private static boolean present = FabricLoader.getInstance().isModLoaded("catharsis");
    private static Method looks;

    private PackArmour() {
    }

    public static void before(HumanoidRenderState state, Entity owner) {
        if (!present) return;
        step(state, EquipmentSlot.HEAD, state.headEquipment, owner);
        step(state, EquipmentSlot.CHEST, state.chestEquipment, owner);
        step(state, EquipmentSlot.LEGS, state.legsEquipment, owner);
        step(state, EquipmentSlot.FEET, state.feetEquipment, owner);
    }

    private static void step(HumanoidRenderState state, EquipmentSlot slot, ItemStack stack, Entity owner) {
        // A head look is already the styled copy by now (HumanoidHeadMixin); the rest are the real stacks.
        ItemStack drawn = Customize.drawn(stack) ? stack : Customize.forRender(stack, owner);
        if (!Customize.restyled(drawn)) return;
        clear(state, slot);
        var skin = slot == EquipmentSlot.HEAD ? drawn.get(DataComponents.PROFILE) : null;
        if (skin == null) return;
        // Catharsis also takes the head off when the pack has a helmet for it.
        state.wornHeadType = SkullBlock.Types.PLAYER;
        state.wornHeadProfile = skin;
    }

    private static List<String> covers(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> List.of("HEAD");
            case CHEST -> List.of("CHEST", "WAIST", "LEFT_ARM", "RIGHT_ARM");
            case LEGS -> List.of("WAIST", "LEFT_LEG", "RIGHT_LEG");
            default -> List.of("LEFT_LEG", "RIGHT_LEG");
        };
    }

    /** By reflection, so that Clover neither needs Catharsis nor breaks when it changes. */
    private static void clear(Object state, EquipmentSlot slot) {
        try {
            if (looks == null) looks = state.getClass().getMethod("catharsis$getArmorDefinitionRenderState");
            Object armour = looks.invoke(state);
            String setter = switch (slot) {
                case HEAD -> "setHead";
                case CHEST -> "setChest";
                case LEGS -> "setLegs";
                default -> "setFeet";
            };
            for (Method m : armour.getClass().getMethods())
                if (m.getName().equals(setter) && m.getParameterCount() == 1) m.invoke(armour, (Object) null);
            // A pack can hide the parts of you its armour covers. Leather leaves some of them bare, so they come back.
            var hidden = (Map<?, ?>) armour.getClass().getMethod("getPartVisibility").invoke(armour);
            hidden.keySet().removeIf(part -> covers(slot).contains(part.toString()));
        } catch (ReflectiveOperationException | RuntimeException e) {
            present = false;
            System.err.println("[Clover] Can't take a texture pack's armour off dyed pieces: " + e);
        }
    }
}
