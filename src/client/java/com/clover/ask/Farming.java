package com.clover.ask;

import com.clover.craft.Recipes;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What farming a crop brings in an hour. */
final class Farming {

    /**
     * {@code each} is how many one break drops with no fortune. Sugar cane and cactus stand two
     * high, and breaking the lower one takes both.
     */
    record Crop(String id, String name, double each, List<String> called) { }

    static final List<Crop> CROPS = List.of(
            new Crop("WHEAT", "Wheat", 1, List.of("wheat")),
            new Crop("CARROT_ITEM", "Carrot", 3, List.of("carrot", "carrots")),
            new Crop("POTATO_ITEM", "Potato", 3, List.of("potato", "potatoes", "potatos")),
            new Crop("NETHER_STALK", "Nether Wart", 2.5, List.of("nether wart", "nether warts", "netherwart", "wart", "warts")),
            new Crop("PUMPKIN", "Pumpkin", 1, List.of("pumpkin", "pumpkins")),
            new Crop("MELON", "Melon Slice", 5, List.of("melon", "melons", "melon slice", "melon slices")),
            new Crop("INK_SACK-3", "Cocoa Beans", 3, List.of("cocoa", "cocoa bean", "cocoa beans", "coco beans")),
            new Crop("SUGAR_CANE", "Sugar Cane", 2, List.of("sugar cane", "sugarcane", "cane", "canes")),
            new Crop("CACTUS", "Cactus", 2, List.of("cactus", "cacti", "cactuses")),
            new Crop("RED_MUSHROOM", "Mushroom", 1, List.of("mushroom", "mushrooms", "shrooms", "red mushroom", "red mushrooms", "brown mushroom", "brown mushrooms")),
            new Crop("DOUBLE_PLANT", "Sunflower", 2, List.of("sunflower", "sunflowers")),
            new Crop("MOONFLOWER", "Moonflower", 2, List.of("moonflower", "moonflowers")),
            new Crop("WILD_ROSE", "Wild Rose", 2, List.of("wild rose", "wild roses")));

    /** The most the game lets you break: one block a tick. */
    static final double FASTEST = 20;
    /** What the Bazaar keeps of a sale, without any upgrades. */
    private static final double TAX = .0125;

    /** One way to sell: the form it is sold in, and the coins for a single crop. */
    record Sale(String how, String form, double each) { }

    private Farming() {
    }

    static double hourly(Crop c, double fortune, double speed) {
        return speed * 3600 * c.each() * (1 + fortune / 100);
    }

    /** The crop and everything packed out of nothing else, with how many crops are in one. */
    static Map<String, Double> forms(String crop) { return FORMS.computeIfAbsent(crop, Farming::packed); }

    private static final Map<String, Map<String, Double>> FORMS = new java.util.concurrent.ConcurrentHashMap<>();

    private static Map<String, Double> packed(String crop) {
        Map<String, Double> out = new LinkedHashMap<>();
        out.put(crop, 1.0);
        List<String> queue = new ArrayList<>(List.of(crop));
        List<Recipes.Entry> all = Recipes.craftable();
        while (!queue.isEmpty()) {
            String from = queue.removeFirst();
            double worth = out.get(from);
            for (Recipes.Entry e : all) for (Recipes.Recipe r : Recipes.of(e.id())) {
                Map<String, Long> m = r.materials(1);
                if (out.containsKey(e.id()) || m.size() != 1 || !m.containsKey(from) || r.forge()) continue;
                double n = worth * m.get(from) / r.count();
                // Only things that pack crops together: a minion or a tool isn't a way to sell them.
                if (n < 9 * worth || !e.plain().matches("Enchanted .*|Mutant .*|Polished .*|Box of .*|Compacted .*|Tightly-Tied .*|.* Block")) continue;
                out.put(e.id(), n);
                queue.add(e.id());
            }
        }
        return out;
    }

    /** The best form for each way to sell, dearest first. A way with no price is left out. */
    static List<Sale> sales(String crop, Facts facts) {
        Sale npc = null, now = null, offer = null;
        for (Map.Entry<String, Double> f : forms(crop).entrySet()) {
            double n = f.getValue(), paid = facts.npc(f.getKey()) / n;
            if (paid > 0 && (npc == null || paid > npc.each() * 1.0001)) npc = new Sale("Sell to an NPC", f.getKey(), paid);
            Facts.Bazaar b = facts.alone() ? null : facts.bazaar(f.getKey());
            if (b == null) continue;
            double sell = b.sell() / n * (1 - TAX), made = b.offer() / n * (1 - TAX);
            if (sell > 0 && (now == null || sell > now.each())) now = new Sale("Bazaar, sold at once", f.getKey(), sell);
            if (made > 0 && (offer == null || made > offer.each())) offer = new Sale("Bazaar, with a sell offer", f.getKey(), made);
        }
        List<Sale> out = new ArrayList<>();
        for (Sale s : new Sale[]{npc, now, offer}) if (s != null) out.add(s);
        out.sort((a, b) -> Double.compare(b.each(), a.each()));
        return out;
    }
}
