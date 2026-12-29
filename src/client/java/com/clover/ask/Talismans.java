package com.clover.ask;

import com.clover.SkyBlock.Mode;
import com.clover.ask.Answer.Act;
import com.clover.ask.Answer.Kind;
import com.clover.ask.Answer.Row;
import com.clover.ask.Answer.Tone;
import com.clover.craft.Recipes;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every accessory, how it is got and how easy that is, from clover_ask/talismans.json in the jar.
 *
 * Easy is measured in hours: coins are counted as the time they take to earn, and everything else as
 * the time to gather it, reach the level it needs or finish what gives it. Those are rough on purpose,
 * as they only have to put a five minute talisman before a five day one.
 */
public final class Talismans {
    private Talismans() { }

    /** Coins an hour that a cost is weighed by. Without other players to sell to, they come slower. */
    private static final double EARNS = 3e6, EARNS_ALONE = 1e6;

    public enum Ease {
        VERY_EASY("Very easy", .3), EASY("Easy", 2), MEDIUM("Medium", 10), HARD("Hard", 50), VERY_HARD("Very hard", Double.MAX_VALUE);

        public final String label;
        private final double most;

        Ease(String label, double most) {
            this.label = label;
            this.most = most;
        }

        static Ease of(double hours) {
            for (Ease e : values()) if (hours < e.most) return e;
            return VERY_HARD;
        }
    }

    /** One accessory as the file has it. {@code same} are others that count as this one, and {@code hours} is 0 when it isn't said. */
    record Kept(String id, String rarity, int power, String use, List<String> same, double hours, List<String> how) { }

    private enum Way { BUY, CRAFT, SHOP, DROP, EARN, NONE }

    /**
     * One to get next.
     * @param gain the Accessory Power it adds over the one of its family that comes before it
     * @param coins what it costs, or 0 when it is earned rather than paid for
     * @param first the tier before it, when that isn't owned yet, or null
     */
    public record Step(String id, String rarity, int power, int gain, double coins, double hours, String first, boolean owned, Kept kept, Way way) {
        public Ease ease() { return Ease.of(hours); }

        boolean known() { return way != Way.NONE; }

        /** What it takes for each point of power, for the best value first. */
        public double value() { return hours / Math.max(1, gain); }

        /** "160 coins", or "~2 hours". */
        public String price() {
            return owned ? "Have it" : way == Way.NONE ? "" : coins >= 1 ? Ask.coins(coins) + " coins" : hours > 24 * 60 ? "Months" : "~" + Ask.time(rough()).replace("an hour", "1 hour");
        }

        /** Guesses to the minute would only look exact. */
        private double rough() {
            double m = hours * 60, to = m < 10 ? 1 : m < 60 ? 5 : m < 600 ? 30 : m < 2880 ? 60 : 1440;
            return Math.max(1, Math.ceil(m / to) * to) / 60;
        }
    }

    /** The guide for one kind of profile, worked out once and kept while nothing it goes by changes. */
    public static final class Guide {
        /** Easiest first, with those already owned left in their place. */
        public final List<Step> steps = new ArrayList<>();
        /** Power from the best owned of each family, and from the best there is. */
        public int power, most;
        /** Families with one owned, and all of them. */
        public int have, families;
        /** Prices haven't come yet. */
        public boolean waiting;
        /** There are no prices to be had. */
        public boolean priceless;
        private Work work;

        public List<Step> missing() { return steps.stream().filter(s -> !s.owned() && s.way() != Way.NONE).toList(); }

        /** What to do, step by step. */
        public List<String> how(Step s) { return work.how(s); }

        /** What goes into it, and how to come by each part. */
        public List<Row> parts(Step s) { return work.parts(s); }

        /** What it takes in a few words, for the closed row. */
        public String brief(Step s) { return work.brief(s); }
    }

    private static List<List<Kept>> families;
    private static final Map<String, Kept> BY_ID = new HashMap<>();
    /** Every id that counts as one of these, and the entry it counts as. */
    private static final Map<String, String> COUNTS = new HashMap<>();

    private static synchronized List<List<Kept>> families() {
        if (families != null) return families;
        Sources.load();
        List<List<Kept>> all = new ArrayList<>();
        try (var in = Talismans.class.getResourceAsStream("/assets/clover_ask/talismans.json")) {
            for (JsonElement f : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("families")) {
                List<Kept> family = new ArrayList<>();
                for (JsonElement e : f.getAsJsonArray()) {
                    JsonObject o = e.getAsJsonObject();
                    Kept k = new Kept(o.get("id").getAsString(), o.get("rarity").getAsString(), o.get("power").getAsInt(), o.has("use") ? o.get("use").getAsString() : "",
                            strings(o, "same"), o.has("hours") ? o.get("hours").getAsDouble() : 0, strings(o, "how"));
                    family.add(k);
                    BY_ID.put(k.id(), k);
                    COUNTS.put(k.id(), k.id());
                    for (String s : k.same()) COUNTS.put(s, k.id());
                }
                all.add(family);
            }
        } catch (Exception e) {
            System.err.println("[Clover] talismans.json unreadable: " + e);
        }
        return families = all;
    }

    private static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        if (o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) out.add(e.getAsString());
        return List.copyOf(out);
    }

    /** Whether this item is an accessory the guide knows. */
    public static boolean is(String id) {
        families();
        return COUNTS.containsKey(id);
    }

    /** The next and earlier tiers of its family, lowest first, itself among them. */
    public static List<String> family(String id) {
        for (List<Kept> f : families()) if (f.stream().anyMatch(k -> k.id().equals(id))) return f.stream().map(Kept::id).toList();
        return List.of(id);
    }

    public static String wiki(String id) { return Sources.wiki(id); }

    /** A question about it, for the same kind of profile. */
    public static String question(String id, Mode mode) {
        return "how to get " + Recipes.known(id).plain() + (mode == Mode.IRONMAN ? " on ironman" : " on a " + mode.label.toLowerCase(java.util.Locale.ROOT) + " profile");
    }

    /** Reads the lists and works one out ahead of the first look, off the game's own thread. */
    static void warm() {
        guide(new Nobody(), Map.of(), false, Set.of());
    }

    /** Someone with nothing, which needs no game to ask. */
    private record Nobody() implements Facts {
        @Override public Bazaar bazaar(String id) { return null; }
        @Override public double auction(String id) { return 0; }
        @Override public double npc(String id) { return 0; }
        @Override public boolean waiting() { return false; }
        @Override public String trouble() { return ""; }
        @Override public long have(String id) { return 0; }
        @Override public long purse() { return 0; }
        @Override public Mode mode() { return Mode.IRONMAN; }
        @Override public Fortune fortune(String crop) { return null; }
    }

    static Guide guide(Mode mode, Set<String> owned) { return guide(new Facts.As(Market.NOW, mode), Market.all(), Market.listing(), owned); }

    static Guide guide(Facts facts, Map<String, Double> cheapest, boolean waiting, Set<String> owned) {
        List<List<Kept>> all = families();
        Set<String> mine = new HashSet<>();
        for (String id : owned) if (COUNTS.containsKey(id)) mine.add(COUNTS.get(id));
        Guide g = new Guide();
        g.families = all.size();
        g.waiting = waiting && !facts.alone() && cheapest.isEmpty();
        g.priceless = !g.waiting && !facts.alone() && cheapest.isEmpty();
        g.work = new Work(new Known(facts, cheapest, mine));
        for (List<Kept> f : all) {
            int top = -1;
            for (int i = 0; i < f.size(); i++) if (mine.contains(f.get(i).id())) top = i;
            g.most += f.getLast().power();
            if (top >= 0) {
                g.have++;
                Kept k = f.get(top);
                g.power += k.power();
                g.steps.add(new Step(k.id(), k.rarity(), k.power(), k.power(), 0, 0, null, true, k, Way.NONE));
            }
            List<Step> steps = new ArrayList<>();
            double easiest = Double.MAX_VALUE;
            for (int i = f.size() - 1; i > top; i--) {
                Kept k = f.get(i);
                // With the tier before it already there, only the rest of the way counts.
                double done = top < 0 ? 0 : f.get(top).hours();
                Work.Found w = g.work.found(k.id());
                double hours = Math.max(.01, k.hours() > 0 && w.way() == Way.EARN ? w.hours() - done : w.hours());
                // No reason to get one when the next is no harder.
                if (hours >= easiest && w.way() != Way.NONE) continue;
                if (w.way() != Way.NONE) easiest = hours;
                steps.addFirst(new Step(k.id(), k.rarity(), k.power(), k.power(), w.coins(), hours, null, false, k, w.way()));
            }
            int before = top < 0 ? 0 : f.get(top).power();
            String first = null;
            for (Step s : steps) {
                // Some families have two of one rarity, and the second adds nothing.
                if (s.power() <= before) continue;
                g.steps.add(new Step(s.id(), s.rarity(), s.power(), Math.max(0, s.power() - before), s.coins(), s.hours(), first, false, s.kept(), s.way()));
                before = Math.max(before, s.power());
                first = s.id();
            }
        }
        g.steps.sort(Comparator.comparingDouble((Step s) -> s.way() == Way.NONE && !s.owned() ? Double.MAX_VALUE : s.hours()).thenComparing(s -> -s.gain()).thenComparingDouble(Step::coins).thenComparing(Step::id));
        return g;
    }

    /** The facts with every auction price in hand, and with the accessories in the bag counted as there. */
    private record Known(Facts of, Map<String, Double> cheapest, Set<String> mine) implements Facts {
        @Override public Bazaar bazaar(String id) { return of.bazaar(id); }
        @Override public double auction(String id) { return cheapest.getOrDefault(id, 0.0); }
        @Override public boolean listed() { return true; }
        @Override public double npc(String id) { return of.npc(id); }
        @Override public boolean waiting() { return false; }
        @Override public String trouble() { return ""; }
        @Override public long have(String id) { return mine.contains(id) ? Math.max(1, of.have(id)) : of.have(id); }
        @Override public long purse() { return of.purse(); }
        @Override public Mode mode() { return of.mode(); }
        @Override public Fortune fortune(String crop) { return null; }
    }

    /** The same guesses for anything else, one item at a time. */
    static final class Finder {
        private final Work work;

        Finder(Mode mode) { work = new Work(new Known(new Facts.As(Market.NOW, mode), Market.all(), Set.of())); }

        /** @param xp stands in for the power it adds */
        Step step(String id, int xp) {
            families();
            Kept k = BY_ID.getOrDefault(id, new Kept(id, "", 0, "", List.of(), 0, List.of()));
            Work.Found f = work.found(id);
            return new Step(id, "", xp, xp, f.coins(), Math.max(.01, f.hours()), null, false, k, f.way());
        }

        String brief(Step s) {
            if (s.way() != Way.NONE) return work.brief(s);
            List<Sources.Drop> drops = Sources.drops(s.id());
            return drops.isEmpty() ? "Ask Clover how to get it" : "Dropped by " + drops.getFirst().mob();
        }
    }

    // ── how long it takes ────────────────────────────────────────────────────

    private static final Pattern NEEDS = Pattern.compile("^(.*?) ?([IVX]+|\\d+)$");
    private static final double[] COLLECTION = {0, .05, .1, .25, .5, 1, 2, 4, 8, 15, 25}, SLAYER = {0, .15, .5, 1, 3, 8, 20, 50, 120, 250}, HOTM = {0, 0, 1.5, 4, 8, 14, 25, 40, 70, 100, 140};

    /** Hours to reach what a recipe or an accessory asks for: "Coal III", "Zombie Slayer 6", "HotM 4". */
    static double level(String needs) {
        Matcher m = NEEDS.matcher(needs);
        if (!m.matches()) return 0;
        int n = m.group(2).matches("\\d+") ? Integer.parseInt(m.group(2)) : roman(m.group(2));
        double[] by = m.group(1).contains("Slayer") ? SLAYER : m.group(1).contains("HotM") || m.group(1).contains("Mountain") ? HOTM : COLLECTION;
        return by[Math.min(n, by.length - 1)];
    }

    private static int roman(String s) { return List.of("I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X", "XI", "XII", "XIII", "XIV", "XV").indexOf(s) + 1; }

    /** Seconds for one of what is neither killed for nor dug up by the stack. */
    private static final Map<String, Integer> SLOW = new HashMap<>();

    static {
        // The rare crops, at 20 crops a second in the right armor.
        SLOW.put("CROPIE", 170); SLOW.put("SQUASH", 500); SLOW.put("FERMENTO", 1000); SLOW.put("HELIANTHUS", 2500);
        SLOW.put("GRIFFIN_FEATHER", 90); SLOW.put("GLACIAL_FRAGMENT", 30); SLOW.put("VISITORS_GRATITUDE", 900); SLOW.put("LUSH_BERBERIS", 5);
        SLOW.put("STOCK_OF_STONKS", 600); SLOW.put("DARK_CANDY", 60); SLOW.put("CANE_KNOT", 900); SLOW.put("REFINED_MINERAL", 400); SLOW.put("GLOSSY_GEMSTONE", 1200);
        SLOW.put("KUUDRA_TENTACLE", 2400); SLOW.put("RITUAL_RESIDUE", 6000); SLOW.put("TITANIUM_ORE", 2); SLOW.put("LEAVES", 1); SLOW.put("MILK_BUCKET", 5); SLOW.put("LAVA_BUCKET", 5);
        SLOW.put("NULL_SPHERE", 60); SLOW.put("METAL_HEART", 1800); SLOW.put("PRE_DIGESTION_FISH", 1800); SLOW.put("DEVOURER", 3600); SLOW.put("RUSTY_COIN", 200); SLOW.put("BUSTED_BELT_BUCKLE", 1800);
        // What the golden and diamond boss heads take isn't listed with a number, and is many runs of that floor.
        SLOW.put("ESSENCE_GOLD", 40_000); SLOW.put("ESSENCE_DIAMOND", 120_000);
        for (String d : List.of("OLD", "WISE", "YOUNG", "STRONG", "UNSTABLE", "PROTECTOR", "HOLY")) SLOW.put(d + "_FRAGMENT", 270);
        SLOW.put("SUPERIOR_FRAGMENT", 1800);
    }

    private static final class Work {
        /** The easiest way to one: {@code coins} is 0 unless it is only paid for. */
        record Found(Way way, double coins, double hours) { }

        private static final Found NOTHING = new Found(Way.NONE, 0, 1e6);
        private final Facts facts;
        private final Ask ask;
        private final double earns;
        private final Map<String, Found> found = new HashMap<>();
        /** What nothing says how to get, for the tests. */
        final Set<String> unknown = new HashSet<>();
        private final Set<String> piling = new HashSet<>();

        Work(Known facts) {
            this.facts = facts;
            ask = new Ask("", facts);
            earns = facts.alone() ? EARNS_ALONE : EARNS;
            // What is in the bag costs nothing more when the next tier is made of it.
            if (!facts.alone()) for (String id : facts.mine()) ask.costs.put(id, new Ask.Cost(0, Ask.How.CRAFT, ""));
        }

        private double paid(double coins) { return coins / earns; }

        Found found(String id) {
            Found known = found.get(id);
            if (known != null) return known;
            found.put(id, NOTHING);
            Kept k = BY_ID.get(id);
            double use = k == null || k.use().isEmpty() ? 0 : level(k.use());
            Found best = NOTHING;
            Ask.Cost buy = ask.market(id), shop = ask.shop(id);
            if (k != null) for (String s : k.same()) {
                Ask.Cost other = ask.market(s);
                if (other != null && (buy == null || other.coins() < buy.coins())) buy = other;
            }
            if (buy != null) best = better(best, Way.BUY, buy.coins(), paid(buy.coins()));
            if (shop != null) best = better(best, Way.SHOP, shop.coins(), paid(shop.coins()));
            for (Sources.Shop s : Sources.shops(id)) if (shop == null && (k == null || k.hours() <= 0)) {
                double coins = 0, hours = 0;
                for (Recipes.Part p : s.cost()) {
                    if (p.id().equals(Recipes.COINS)) coins += p.amount();
                    else if (facts.have(p.id()) < p.amount()) {
                        Ask.Cost c = facts.alone() ? null : ask.cost(p.id(), 1);
                        if (c != null) coins += c.coins() * p.amount();
                        else {
                            Found f = BY_ID.containsKey(p.id()) ? found(p.id()) : null;
                            if (f != null && f.coins() > 0) coins += f.coins();
                            else hours += f != null ? f.hours() : pile(p.id(), p.amount());
                        }
                    }
                }
                best = better(best, Way.SHOP, hours > 0 ? 0 : coins, paid(coins) + hours);
            }
            // A written answer knows better than the recipe, which may need what only an event gives.
            if (k != null && !k.how().isEmpty()) {
                if (k.hours() > 0) best = better(best, Way.EARN, 0, k.hours());
            } else {
                for (Recipes.Recipe r : Recipes.of(id)) best = making(best, id, r);
                for (Sources.Drop d : Sources.drops(id)) if (d.odds() > 0) best = better(best, Way.DROP, 0, Math.max(1, Math.ceil(1 / (d.odds() * d.count()))) * d.seconds() / 3600);
            }
            if (best != NOTHING) best = new Found(best.way(), best.coins(), best.hours() + use);
            found.put(id, best);
            return best;
        }

        private static Found better(Found best, Way way, double coins, double hours) { return hours < best.hours() ? new Found(way, coins, hours) : best; }

        private Found making(Found best, String id, Recipes.Recipe r) {
            double coins = 0, hours = level(Recipes.known(id).needs()) + r.seconds() / 3600.0 / 4;
            if (facts.alone()) {
                for (Map.Entry<String, Long> m : ask.gathered(List.of(id)).entrySet()) {
                    Ask.Cost c = m.getKey().equals(Recipes.COINS) ? new Ask.Cost(1, Ask.How.SHOP, "") : ask.shop(m.getKey());
                    // An NPC sells 640 of a thing a day, so past that it is often quicker to gather it.
                    double days = m.getKey().equals(Recipes.COINS) ? 0 : m.getValue() / 640.0 - 1;
                    if (c != null) hours += Math.min(paid(c.coins() * m.getValue()) + Math.max(0, days) * 2, days > 0 ? pile(m.getKey(), m.getValue()) : Double.MAX_VALUE);
                    else hours += pile(m.getKey(), m.getValue());
                }
                return better(best, Way.CRAFT, 0, hours);
            }
            boolean all = true;
            for (Map.Entry<String, Long> m : r.materials(1).entrySet()) {
                long need = m.getValue();
                Ask.Cost c = ask.cost(m.getKey(), 1);
                if (c != null) coins += c.coins() * need;
                else {
                    all = false;
                    hours += pile(m.getKey(), Math.max(0, need - facts.have(m.getKey())));
                }
            }
            return better(best, Way.CRAFT, all ? coins : 0, hours + paid(coins));
        }

        /** Hours to gather this many yourself. */
        private double pile(String id, long many) {
            if (many <= 0) return 0;
            Found f = BY_ID.containsKey(id) ? found(id) : null;
            if (f != null && f != NOTHING) return f.hours() * many;
            double drop = Double.MAX_VALUE;
            for (Sources.Drop d : Sources.drops(id)) if (d.odds() > 0) drop = Math.min(drop, Math.ceil(many / (d.odds() * d.count())) * d.seconds());
            if (SLOW.containsKey(id)) return many * (double) SLOW.get(id) / 3600;
            if (Sources.found(id) != null || Ask.minion(id) != null) drop = Math.min(drop, many / 15.0);
            if (drop < Double.MAX_VALUE) return drop / 3600;
            // Some shops trade two things back and forth, and some things can be crafted back again.
            if (piling.add(id)) try {
                for (Recipes.Recipe r : Recipes.of(id)) {
                    double hours = level(Recipes.known(id).needs()) + r.seconds() / 3600.0 / 4;
                    for (Map.Entry<String, Long> m : r.materials(1).entrySet()) {
                        long need = (long) Math.ceil(m.getValue() * (double) many / r.count());
                        hours += m.getKey().equals(Recipes.COINS) ? paid(need) : pile(m.getKey(), need);
                    }
                    return hours;
                }
                for (Sources.Shop s : Sources.shops(id)) {
                    double hours = 0;
                    for (Recipes.Part p : s.cost()) hours += p.id().equals(Recipes.COINS) ? paid(p.amount()) : pile(p.id(), p.amount());
                    return hours * many / s.count();
                }
            } finally {
                piling.remove(id);
            }
            unknown.add(id);
            return many * (id.startsWith("ESSENCE_") ? 4 : id.startsWith("ATTRIBUTE_SHARD") ? 600 : 60) / 3600.0;
        }

        // ── saying it ────────────────────────────────────────────────────────

        private Recipes.Recipe recipe(String id) { return Recipes.of(id).isEmpty() ? null : Recipes.of(id).getFirst(); }

        private String bought(String id) {
            Ask.Cost c = ask.market(id);
            return c == null ? "" : "on the " + c.where();
        }

        String brief(Step s) {
            String needs = Recipes.known(s.id()).needs();
            return switch (s.way()) {
                case BUY -> "Buy it " + bought(s.id()) + (s.kept().use().isEmpty() ? "" : ", needs " + s.kept().use());
                case CRAFT -> (Recipes.of(s.id()).getFirst().forge() ? "Forge it" : "Craft it") + (needs.isEmpty() ? "" : ", needs " + needs);
                case SHOP -> "Sold by " + (Sources.shops(s.id()).isEmpty() ? "an NPC" : Sources.shops(s.id()).getFirst().who() + Ask.place(Sources.shops(s.id()).getFirst().who()));
                case DROP -> "Dropped by " + drop(s.id()).mob() + ", " + drop(s.id()).chance();
                // The way in is the same for all of the Rift's, so what to do there says more.
                case EARN -> s.kept().how().get(s.kept().how().size() > 1 && s.kept().how().getFirst().startsWith("Enter the Rift") ? 1 : 0);
                case NONE -> s.owned() ? "" : "Nobody is selling one";
            };
        }

        private static Sources.Drop drop(String id) { return Sources.drops(id).getFirst(); }

        List<String> how(Step s) {
            List<String> out = new ArrayList<>();
            String id = s.id(), needs = Recipes.known(id).needs();
            Recipes.Recipe r = recipe(id);
            boolean written = !s.kept().how().isEmpty();
            if (s.owned()) {
                out.add("You have this one.");
                return out;
            }
            if (s.first() != null) out.add("Get the " + Recipes.known(s.first()).plain() + " first if you can. It's easier, and this one replaces it.");
            switch (s.way()) {
                case BUY -> {
                    out.add("Buy it " + bought(id) + " for about " + Ask.coins(s.coins()) + " coins.");
                    if (!written && r != null) {
                        Double made = ask.making(r, 1);
                        out.add(made == null ? "It can be made too, but not all of the parts can be bought." : "Making it would cost about " + Ask.coins(made) + ", so buying is cheaper.");
                    }
                    if (written) {
                        out.add("To get it without buying it:");
                        out.addAll(s.kept().how());
                    }
                }
                case CRAFT -> {
                    if (!needs.isEmpty()) out.add("Unlock the recipe: " + needs(needs) + ".");
                    out.add((s.coins() >= 1 ? "Buy the parts below for about " + Ask.coins(s.coins()) + " coins" : "Get the parts below") + (r.forge() ? ", then forge it in the Dwarven Mines, which takes " + Ask.time(r.seconds() / 3600.0) + "." : ", then craft it."));
                    Ask.Cost buy = ask.market(id);
                    if (buy != null) out.add("Buying it ready-made costs about " + Ask.coins(buy.coins()) + ".");
                }
                case SHOP -> {
                    if (Sources.shops(id).isEmpty()) break;
                    Sources.Shop shop = Sources.shops(id).getFirst();
                    Sources.Person p = Sources.PEOPLE.get(shop.who());
                    out.add("Buy it from " + shop.who() + (shop.area().isEmpty() ? "" : " in " + Ask.in(shop.area())) + (p == null ? "" : ", at " + p.x() + ", " + p.y() + ", " + p.z()) + ", for " + Ask.cost(shop.cost()) + ".");
                }
                case DROP -> {
                    Sources.Drop d = drop(id);
                    long kills = (long) Math.ceil(1 / (d.odds() * d.count()));
                    out.add("Kill " + d.mob() + (d.area().isEmpty() ? "" : " in " + Ask.in(d.area())) + ". " + (d.odds() >= 1 ? "It always drops one." : "Each has a " + d.chance() + " chance, so about " + Ask.full(kills) + (kills == 1 ? " kill." : " kills.")));
                    if (kills > 20) out.add("Magic Find makes it drop more often.");
                }
                case EARN -> out.addAll(s.kept().how());
                case NONE -> out.addAll(written ? s.kept().how() : List.of("Nobody is selling one right now, and Clover knows no other way to it."));
            }
            if (!s.kept().use().isEmpty()) out.add("It only works with " + s.kept().use() + ".");
            return out;
        }

        private static String needs(String n) { return n.contains("Slayer") || n.contains("HotM") ? n.replace("HotM", "Heart of the Mountain") : n + " collection"; }

        List<Row> parts(Step s) {
            List<Row> rows = new ArrayList<>();
            Recipes.Recipe r = recipe(s.id());
            if (s.owned() || r == null || s.way() != Way.CRAFT) return rows;
            Map<String, Long> parts = new LinkedHashMap<>(r.materials(1));
            // Alone, what to gather says more than what goes on the crafting table.
            if (facts.alone()) {
                Map<String, Long> all = ask.gathered(List.of(s.id()));
                if (!all.isEmpty()) parts = all;
            }
            for (Map.Entry<String, Long> m : parts.entrySet()) {
                String id = m.getKey();
                long need = m.getValue(), have = facts.have(id);
                Ask.Cost c = facts.alone() ? null : ask.cost(id, 1);
                String sub = c != null && c.coins() > 0 && c.how() != Ask.How.CRAFT ? Ask.coins(c.coins() * need) + " " + (c.how() == Ask.How.SHOP ? "from " : "on the ") + c.where()
                        : c != null && c.coins() > 0 ? Ask.coins(c.coins() * need) + " if you make " + (need == 1 ? "it" : "them") : ask.yourself(id, need);
                // What is left to gather already has what you own taken off.
                rows.add(new Row(id, Recipes.known(id).plain(), facts.alone() ? Ask.full(need) : Ask.full(have) + "/" + Ask.full(need), sub, !facts.alone() && have >= need ? Tone.GOOD : Tone.PLAIN,
                        id.equals(Recipes.COINS) ? null : new Act("", Kind.ASK, "how to get " + Recipes.known(id).plain())));
            }
            return rows;
        }
    }

    /** What nothing says how to get, for the tests. */
    static Set<String> unknown(Guide g) { return g.work.unknown; }
}
