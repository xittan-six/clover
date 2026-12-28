package com.clover.craft;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToLongFunction;

/**
 * Recipes all the way down, added up: one total for each thing that has to be collected,
 * however many of the recipes and their materials it goes into. What you already have is taken
 * off on the way, so 3 Enchanted Iron in a sack are 480 iron less to find.
 */
public final class Breakdown {
    /** {@code have} is all you have of it, which can be more than is needed. */
    public record Total(String id, long need, long have) {
        public boolean enough() { return have >= need; }
    }

    /** Leather has a recipe from rabbit hide, but nobody gets it that way. */
    private static final Set<String> COLLECTED = Set.of("LEATHER");
    private static final int MOST_STEPS = 5_000;

    private final ToLongFunction<String> stock;
    private final Map<String, Long> taken = new HashMap<>();
    /** What a recipe that makes several at once leaves over, for the next that needs it. */
    private final Map<String, Long> spare = new HashMap<>();
    private final Set<String> path = new HashSet<>();
    private final Map<String, Long> totals = new LinkedHashMap<>();
    private int steps;

    /** Stop at enchanted items, for 160 Enchanted Iron rather than 25,600 iron. */
    private final boolean enchanted;

    public Breakdown(ToLongFunction<String> stock, boolean enchanted) {
        this.stock = stock;
        this.enchanted = enchanted;
    }

    public Breakdown add(Recipes.Recipe recipe, int times) {
        path.add(recipe.result());
        walk(recipe, times);
        path.clear();
        return this;
    }

    public List<Total> totals() {
        List<Total> out = new ArrayList<>();
        totals.forEach((id, need) -> out.add(new Total(id, need, stock.applyAsLong(id))));
        return out;
    }

    private record Part(String id, long need, long missing) { }

    private void walk(Recipes.Recipe recipe, long times) {
        // Every material of this recipe takes its share before any of them is broken down further.
        List<Part> parts = new ArrayList<>();
        recipe.materials(1).forEach((id, each) -> {
            long left = spare.getOrDefault(id, 0L), need = each * times, used = Math.min(left, need);
            spare.put(id, left - used);
            need -= used;
            if (need == 0) return;
            long have = Math.min(need, Math.max(0, stock.applyAsLong(id) - taken.getOrDefault(id, 0L)));
            taken.merge(id, have, Long::sum);
            parts.add(new Part(id, need, need - have));
        });
        for (Part part : parts) {
            Recipes.Recipe next = part.missing() == 0 || ++steps > MOST_STEPS ? null : how(part.id());
            if (next == null) {
                totals.merge(part.id(), part.need(), Long::sum);
                continue;
            }
            long crafts = Math.ceilDiv(part.missing(), next.count());
            path.add(part.id());
            walk(next, crafts);
            path.remove(part.id());
            spare.merge(part.id(), crafts * next.count() - part.missing(), Long::sum);
        }
    }

    /** How to craft this material, or null for one that is collected. */
    private Recipes.Recipe how(String id) {
        if (COLLECTED.contains(id) || enchanted && Recipes.known(id).plain().startsWith("Enchanted ")) return null;
        for (Recipes.Recipe r : Recipes.of(id))
            if (!unpacks(r) && r.materials(1).keySet().stream().noneMatch(path::contains) && !r.materials(1).containsKey(id)) return r;
        return null;
    }

    /** A block taken apart into the nine ingots it was made of. */
    private static boolean unpacks(Recipes.Recipe r) {
        Map<String, Long> from = r.materials(1);
        if (r.count() <= from.values().stream().mapToLong(Long::longValue).sum()) return false;
        for (String id : from.keySet())
            for (Recipes.Recipe back : Recipes.of(id)) if (back.materials(1).containsKey(r.result())) return true;
        return false;
    }
}
