package com.clover.custom;

import com.clover.Text;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * How one item was made to look, held so it can go on another: its skin, repaint, colours,
 * glint, trim and rune. Not its name, which belongs to the item it was written for.
 *
 * It is a copy, so changing or resetting the first item afterwards leaves it alone, and it
 * stays until the game closes or something else is copied.
 */
record LookCopy(String from, EquipmentSlot slot, Customize.Style style, Paint.Image paint) {

    static LookCopy held;

    /** The look of this item, or null when nothing but its name was changed. */
    static LookCopy of(ItemStack stack) {
        Customize.Style s = Customize.style(stack);
        if (s == null) return null;
        Customize.Style c = new Customize.Style();
        put(s, c);
        Paint.Image paint = s.paint == null ? null : Paint.load(s.paint);
        c.paint = null;
        if (paint == null && c.empty()) return null;
        return new LookCopy(Text.plain(stack.getHoverName()), Customize.slot(stack), c, paint);
    }

    private static void put(Customize.Style s, Customize.Style to) {
        to.dye = s.dye;
        to.dyeId = s.dyeId;
        to.glint = s.glint;
        to.glintColour = s.glintColour;
        to.glintId = s.glintId;
        to.look = s.look;
        to.trimPattern = s.trimPattern;
        to.trimMaterial = s.trimMaterial;
        to.rune = s.rune;
        to.runeLevel = s.runeLevel;
        to.paint = s.paint;
    }

    /** Takes the look off an item and leaves its name. */
    static void clear(ItemStack stack) {
        Customize.Style s = Customize.edit(stack);
        if (s.paint != null) Paint.delete(s.paint);
        put(new Customize.Style(), s);
        Customize.changed();
    }

    /** Puts this look on an item in place of the one it has. Returns what the item cannot take. */
    List<String> onto(ItemStack stack) {
        clear(stack);
        Customize.Style s = Customize.edit(stack);
        List<String> left = new ArrayList<>();
        boolean sameKind = slot == Customize.slot(stack);
        Looks.ForItem fits = Looks.forItem(stack);
        // A head on a sword or a helmet on a pair of boots would draw as something broken.
        if (style.look != null) {
            if (sameKind && (style.look.skin() == null || fits.head() || fits.carried())) s.look = style.look;
            else left.add("skin");
        }
        s.glint = style.glint;
        s.glintColour = style.glintColour;
        s.glintId = style.glintId;
        // Asked with the new skin on, since leather brings its own answer.
        if (style.dyed()) {
            if (Customize.dyeable(s.look == null ? stack : Looks.apply(stack.copy(), s.look))) {
                s.dye = style.dye;
                s.dyeId = style.dyeId;
            } else left.add("dye");
        }
        if (style.trimmed()) {
            if (sameKind && slot != null) {
                s.trimPattern = style.trimPattern;
                s.trimMaterial = style.trimMaterial;
            } else left.add("trim");
        }
        Runes.Rune rune = Runes.of(style);
        if (rune != null) {
            if (rune.fit() == Runes.fit(stack)) {
                s.rune = style.rune;
                s.runeLevel = style.runeLevel;
            } else left.add("rune");
        }
        Customize.changed();
        if (paint != null) {
            // Only flat items can be repainted, and this has to see the new skin first.
            String file = Paint.fileKey(Customize.key(stack));
            if (sameKind && Paint.read(stack) != null && Paint.save(file, paint)) {
                Customize.edit(stack).paint = file;
                Customize.changed();
            } else left.add("texture");
        }
        return left;
    }
}
