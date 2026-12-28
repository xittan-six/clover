package com.clover.custom;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Every rune in SkyBlock, by Hypixel's own ids, with the kind of gear it goes on.
 *
 * Only the look is here: a rune put on in the customizer is drawn by your game (see RuneFx
 * for what each one looks like and RuneWorld for when it plays) and Hypixel never hears of it.
 */
final class Runes {

    /** What a rune goes on, as its tooltip in the game says it. */
    enum Fit {
        WEAPON("weapons"), BOW("bows"), AXE("axes"), HOE("farming tools"), HELMET("helmets"), CHEST("chestplates"), BOOTS("boots");

        final String many;

        Fit(String many) {
            this.many = many;
        }

        /** Plays all the time while worn, rather than when something happens. */
        boolean worn() {
            return this == HELMET || this == CHEST || this == BOOTS;
        }
    }

    enum Rarity {
        COMMON(0xFFFFFFFF), UNCOMMON(0xFF55FF55), RARE(0xFF6C7CFF), EPIC(0xFFC05CFF), LEGENDARY(0xFFFFAA00);

        final int colour;

        Rarity(int colour) {
            this.colour = colour;
        }
    }

    /** {@code levels} is 3 for a rune that is fused up from I, and 1 for one that only comes as a III. */
    record Rune(String id, String name, Fit fit, Rarity rarity, int levels, String looks) {
        /** The name with the level it shows, "Blood Rune II". */
        String full(int level) {
            return name + " Rune " + ROMAN[levels == 1 ? 3 : clamp(level)];
        }
    }

    static final String[] ROMAN = {"", "I", "II", "III"};

    static final List<Rune> ALL = List.of(
            new Rune("BLOOD_2", "Blood", Fit.WEAPON, Rarity.COMMON, 3, "Splatters of blood where a mob dies"),
            new Rune("SNOW", "Snow", Fit.WEAPON, Rarity.COMMON, 3, "A burst of snow where a mob dies"),
            new Rune("JERRY", "Jerry", Fit.WEAPON, Rarity.COMMON, 1, "Mobs burst into little Jerrys"),
            new Rune("HEARTS", "Hearts", Fit.WEAPON, Rarity.RARE, 3, "Hearts scatter where a mob dies"),
            new Rune("SPIRIT", "Spirit", Fit.WEAPON, Rarity.RARE, 3, "A trail of runes rises, with aqua swirls on top"),
            new Rune("ZOMBIE_SLAYER", "Pestilence", Fit.WEAPON, Rarity.RARE, 3, "Dark void specks spread out where a mob dies"),
            new Rune("MUSIC", "Music", Fit.WEAPON, Rarity.EPIC, 3, "Notes float up, with a short tune"),
            new Rune("SOULTWIST", "Soultwist", Fit.WEAPON, Rarity.EPIC, 3, "Purple magic and smoke fly from the mob to you"),
            new Rune("LIGHTNING", "Lightning", Fit.WEAPON, Rarity.LEGENDARY, 3, "Lightning can strike where a mob dies"),
            new Rune("BARK_TUNES", "Bark Tunes", Fit.WEAPON, Rarity.LEGENDARY, 1, "A note and a bark when a mob dies"),
            new Rune("MEOW_MUSIC", "Meow Music", Fit.WEAPON, Rarity.LEGENDARY, 1, "A note and a meow when a mob dies"),
            new Rune("EXPLOSIFALL", "Explosifall", Fit.WEAPON, Rarity.LEGENDARY, 1, "Petals burst out in the color of the SkyBlock season"),
            new Rune("HEARTSPLOSION", "Heartsplosion", Fit.WEAPON, Rarity.LEGENDARY, 1, "The mob explodes into a big heart"),
            new Rune("GEM", "Gem", Fit.BOW, Rarity.COMMON, 3, "A trail of green gems behind your arrows"),
            new Rune("LAVA", "Lava", Fit.BOW, Rarity.COMMON, 3, "Your arrows drip lava"),
            new Rune("SLIMY", "Slimy", Fit.BOW, Rarity.COMMON, 3, "A trail of slime behind your arrows"),
            new Rune("SMOKEY", "Smokey", Fit.BOW, Rarity.COMMON, 3, "A smoky trail behind your arrows"),
            new Rune("WHITE_SPIRAL", "White Spiral", Fit.BOW, Rarity.UNCOMMON, 3, "White sparks spiral around your arrows"),
            new Rune("FIRE_SPIRAL", "Fire Spiral", Fit.BOW, Rarity.RARE, 3, "Flames spiral around your arrows"),
            new Rune("ICE", "Ice", Fit.BOW, Rarity.RARE, 3, "Icy white puffs behind your arrows"),
            new Rune("MAGIC", "Magical", Fit.BOW, Rarity.RARE, 3, "A purple magic trail behind your arrows"),
            new Rune("BITE", "Bite", Fit.BOW, Rarity.EPIC, 3, "Two trails, one of green sparks and one of lava"),
            new Rune("DRAGON", "End", Fit.BOW, Rarity.EPIC, 3, "Black smoke and purple magic behind your arrows"),
            new Rune("GOLDEN", "Golden", Fit.BOW, Rarity.EPIC, 3, "Yellow smoke, with gold items falling behind your arrows"),
            new Rune("LAVATEARS", "Lavatears", Fit.BOW, Rarity.LEGENDARY, 3, "Flames and tears of lava fall from your arrows"),
            new Rune("WAKE", "Wake", Fit.BOW, Rarity.LEGENDARY, 3, "Water splashes out behind your arrows"),
            new Rune("HOT", "Hot", Fit.BOOTS, Rarity.UNCOMMON, 3, "Lava drips from your steps"),
            new Rune("ZAP", "Zap", Fit.BOOTS, Rarity.UNCOMMON, 3, "Yellow sparks where you walk"),
            new Rune("REDSTONE", "Redstone", Fit.BOOTS, Rarity.RARE, 3, "Redstone dust where you walk"),
            new Rune("SPARKLING", "Sparkling", Fit.BOOTS, Rarity.RARE, 3, "White sparkles where you walk"),
            new Rune("CLOUDS", "Clouds", Fit.BOOTS, Rarity.EPIC, 3, "Small clouds under your feet"),
            new Rune("COUTURE", "Couture", Fit.BOOTS, Rarity.LEGENDARY, 3, "Now and then, flames and sparks spiral around you"),
            new Rune("DARKNESS_WITHIN", "Darkness Within", Fit.BOOTS, Rarity.LEGENDARY, 3, "Black smoke around your boots"),
            new Rune("ENDERSNAKE", "Endersnake", Fit.BOOTS, Rarity.LEGENDARY, 3, "A purple zigzag behind you"),
            new Rune("RAINBOW", "Rainbow", Fit.BOOTS, Rarity.LEGENDARY, 3, "Swirls of every color where you walk"),
            new Rune("SNAKE", "Snake", Fit.BOOTS, Rarity.LEGENDARY, 3, "A green zigzag behind you"),
            new Rune("TIDAL", "Tidal", Fit.BOOTS, Rarity.LEGENDARY, 3, "A wavy trail of water behind you"),
            new Rune("FLOWER_CARPET", "Flowery Carpet", Fit.BOOTS, Rarity.LEGENDARY, 1, "Two green trails with bright petals between them"),
            new Rune("FLOWING_FALL", "Flowing Fall", Fit.BOOTS, Rarity.LEGENDARY, 1, "A trail of flowers behind you"),
            new Rune("GOLDEN_CARPET", "Golden Carpet", Fit.BOOTS, Rarity.LEGENDARY, 1, "Two trails of fire with gold between them"),
            new Rune("ICE_SKATES", "Ice Skates", Fit.BOOTS, Rarity.LEGENDARY, 1, "White sparkles and chips of ice behind you"),
            new Rune("RAINBOW_CARPET", "Rainbow Carpet", Fit.BOOTS, Rarity.LEGENDARY, 1, "Two white trails with a rainbow between them"),
            new Rune("ENCHANT", "Enchant", Fit.CHEST, Rarity.LEGENDARY, 3, "Enchanting letters drift in to you"),
            new Rune("BLOOMING", "Blooming", Fit.CHEST, Rarity.LEGENDARY, 1, "A circle of flowers floats around you"),
            new Rune("GRAND_FREEZING", "Grand Freezing", Fit.CHEST, Rarity.LEGENDARY, 1, "Frost spirals around your legs, stronger in Jerry's Workshop"),
            new Rune("GRAND_GARDENING", "Grand Gardening", Fit.CHEST, Rarity.LEGENDARY, 1, "Two green waves circle you, stronger where you farm"),
            new Rune("GRAND_LEAFING", "Grand Leaf-ing", Fit.CHEST, Rarity.LEGENDARY, 1, "Flowers and sparks circle your feet, with cherry leaves on foraging islands"),
            new Rune("GRAND_SEARING", "Grand Searing", Fit.CHEST, Rarity.LEGENDARY, 1, "Fire spirals around your legs, stronger on the Crimson Isle"),
            new Rune("HARMONY", "Harmony", Fit.CHEST, Rarity.LEGENDARY, 1, "Notes of every color circle you"),
            new Rune("ORNAMENTAL", "Ornamental", Fit.CHEST, Rarity.LEGENDARY, 1, "Colored ornaments around you, with hearts above"),
            new Rune("PEAFOWL", "Peafowl", Fit.CHEST, Rarity.LEGENDARY, 1, "A blue peacock tail on your back"),
            new Rune("PRANCING_PUMPKIN", "Prancin' Pumpkin", Fit.CHEST, Rarity.LEGENDARY, 1, "Pumpkins twirl around you"),
            new Rune("PRIMAL_FEAR", "Primal Fear", Fit.CHEST, Rarity.LEGENDARY, 1, "A dark aura of purple magic"),
            new Rune("SNOWRIDER", "Snowrider", Fit.CHEST, Rarity.LEGENDARY, 1, "A spinning snowflake under your feet"),
            new Rune("SUNNY_SPIRAL", "Sunny Spiral", Fit.CHEST, Rarity.LEGENDARY, 1, "Orange diamonds circle out from you"),
            new Rune("SUPER_PUMPKIN", "Super Pumpkin", Fit.CHEST, Rarity.LEGENDARY, 1, "A giant pumpkin around your body"),
            new Rune("TURKEY", "Turkey", Fit.CHEST, Rarity.LEGENDARY, 1, "A brown and orange turkey tail on your back"),
            new Rune("ANTLERS", "Antlers", Fit.HELMET, Rarity.LEGENDARY, 1, "Two brown antlers on your head"),
            new Rune("BLAZING_SUN", "Blazing Sun", Fit.HELMET, Rarity.LEGENDARY, 1, "A burning sun above your head"),
            new Rune("CROWNED", "Crowned", Fit.HELMET, Rarity.LEGENDARY, 1, "A gold crown with red and blue gems"),
            new Rune("RAINY_DAY", "Rainy Day", Fit.HELMET, Rarity.LEGENDARY, 1, "A gray cloud rains on your head"),
            new Rune("SMITTEN", "Smitten", Fit.HELMET, Rarity.LEGENDARY, 1, "A beating red heart above your head"),
            new Rune("SPELLBOUND", "Spellbound", Fit.HELMET, Rarity.LEGENDARY, 1, "A halo of enchanting magic"),
            new Rune("AXE_FADING_WHITE", "Fading White", Fit.AXE, Rarity.COMMON, 3, "White smoke where you chop"),
            new Rune("AXE_FADING_GREEN", "Fading Green", Fit.AXE, Rarity.UNCOMMON, 3, "Green smoke where you chop"),
            new Rune("AXE_FADING_BLUE", "Fading Blue", Fit.AXE, Rarity.RARE, 3, "Blue smoke where you chop"),
            new Rune("AXE_RAINBOW", "Fading Rainbow", Fit.AXE, Rarity.LEGENDARY, 1, "Smoke in every color where you chop"),
            new Rune("AXE_SHATTER", "Barkshatter", Fit.AXE, Rarity.LEGENDARY, 1, "Bark flies everywhere where you chop"),
            new Rune("AXE_SOUL_SLICE", "Soul Slice", Fit.AXE, Rarity.LEGENDARY, 1, "Blue souls and dark omens where you chop"),
            new Rune("FIERY_BURST", "Fiery Burst", Fit.HOE, Rarity.LEGENDARY, 3, "Fire bursts from the crops you break"));

    private static final Map<String, Rune> BY_ID = new HashMap<>();

    static {
        for (Rune r : ALL) BY_ID.put(r.id(), r);
    }

    private static final Set<String> SWORDS = Set.of("SWORD", "LONGSWORD", "GAUNTLET", "WAND");
    /** Farming tools that are axes in the hand but take a farming tool's rune. */
    private static final Set<String> FARMING = Set.of("MELON_DICER", "PUMPKIN_DICER", "COCO_CHOPPER", "CACTUS_KNIFE", "FUNGI_CUTTER");

    private Runes() {
    }

    static int clamp(int level) {
        return Math.max(1, Math.min(3, level));
    }

    /** The rune with this id, or null: also the check on an id another player sent. */
    static Rune get(String id) {
        return id == null ? null : BY_ID.get(id);
    }

    /** The rune an item's edits put on it, or null. */
    static Rune of(Customize.Style s) {
        return s == null ? null : get(s.rune);
    }

    static List<Rune> fitting(Fit fit) {
        return fit == null ? List.of() : ALL.stream().filter(r -> r.fit() == fit).toList();
    }

    /** The kind of rune this item takes, or null for none. */
    static Fit fit(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return null;
        String id = Customize.skyBlockId(stack), category = id.isEmpty() ? null : Looks.categoryOf(id);
        for (String f : FARMING) if (id.startsWith(f)) return Fit.HOE;
        if (category != null) {
            if (SWORDS.contains(category)) return Fit.WEAPON;
            switch (category) {
                case "BOW": return Fit.BOW;
                case "AXE": return Fit.AXE;
                case "HOE": return Fit.HOE;
                case "HELMET": return Fit.HELMET;
                case "CHESTPLATE": return Fit.CHEST;
                case "BOOTS": return Fit.BOOTS;
                default: break;
            }
        }
        EquipmentSlot slot = Customize.slot(stack);
        if (slot == EquipmentSlot.HEAD) return Fit.HELMET;
        if (slot == EquipmentSlot.CHEST) return Fit.CHEST;
        if (slot == EquipmentSlot.FEET) return Fit.BOOTS;
        // Not a SkyBlock item, or one the item list does not know yet: go by what it is made of.
        String path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (path.endsWith("_sword")) return Fit.WEAPON;
        if (path.equals("bow") || path.equals("crossbow")) return Fit.BOW;
        if (path.endsWith("_axe")) return Fit.AXE;
        if (path.endsWith("_hoe")) return Fit.HOE;
        return null;
    }
}
