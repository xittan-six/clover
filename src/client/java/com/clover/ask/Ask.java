package com.clover.ask;

import com.clover.ask.Answer.Act;
import com.clover.ask.Answer.Kind;
import com.clover.ask.Answer.Row;
import com.clover.ask.Answer.Tone;
import com.clover.craft.Recipes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Answers a question about SkyBlock from what Clover knows: recipes, shops, drops, today's prices and
 * how farming works. Nothing typed here is sent anywhere. Only prices are looked up.
 */
public final class Ask {

    static final String WIKI = "https://hypixelskyblock.minecraft.wiki/";
    private static final String NUM = "(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|m|b|mil|million|thousand|billion)?\\b";
    private static final Pattern FORTUNE = Pattern.compile(NUM + "\\s*(?:farming |crop )?(?:fortune|ff)\\b|\\b(?:fortune|ff)\\s*(?:of|is|=|:|at)?\\s*" + NUM);
    private static final Pattern SPEED = Pattern.compile(NUM + "\\s*(?:bps\\b|(?:blocks?|crops?|breaks?)\\s*(?:/|per|a|every)\\s*s(?:ec(?:ond)?)?\\b)");
    private static final Pattern TIME = Pattern.compile("(?:(\\d+(?:\\.\\d+)?)|\\b(?:an|a|per|half an))\\s*(minutes?|mins?|hours?|hrs?|h|days?)\\b");
    private static final Pattern NUMBER = Pattern.compile(NUM);
    private static final String[] PIECES = {"Helmet", "Chestplate", "Leggings", "Boots"};
    /** Good enough to answer about, rather than offer. */
    private static final double SURE = .74;

    private final Facts facts;
    private final String asked, low;
    private final List<String> words;

    private Ask(String question, Facts facts) {
        this.facts = facts;
        asked = question.trim();
        low = asked.toLowerCase(Locale.ROOT).replace('’', '\'');
        words = Names.words(asked);
    }

    public static Answer answer(String question, Facts facts) {
        Sources.load();
        Answer a = new Ask(question, facts).work();
        a.waiting = facts.waiting() && a.waiting;
        return a;
    }

    private boolean says(String... any) {
        for (String s : any) if ((" " + String.join(" ", words) + " ").contains(" " + s + " ")) return true;
        return false;
    }

    // ── what is being asked ──────────────────────────────────────────────────

    private Answer work() {
        Farming.Crop crop = crop();
        boolean rate = says("hour", "hr", "hours", "day", "minute", "minutes", "money", "coins", "profit", "earn", "income", "collection", "fortune", "ff", "bps", "nonstop", "long");
        boolean farm = says("farm", "farming", "farmed", "harvest", "harvesting", "breaking");
        if (says("crop", "crops") && says("best", "which", "what", "whats", "most", "money", "profitable", "good") && crop == null && !says("cost", "price")
                || crop == null && farm && says("money", "coins", "profit", "most") && Names.subject(low.replaceAll("\\b(crops?|farming|fortune|most|profit|profitable|earn|nonstop)\\b", " ")).stream().allMatch(w -> Character.isDigit(w.charAt(0))))
            return crops();
        if (crop == null && says("my farming fortune", "my fortune", "farming fortune", "my ff")) return ownFortune();
        if (crop != null && (rate || farm) && !says("price", "cost", "worth", "recipe", "craft", "minion")) return farming(crop);

        List<String> about = Names.subject(low.replaceAll("\\b(how long|what level)\\b", " "));
        if (about.isEmpty()) about = words;
        List<Names.Hit<Recipes.Entry>> items = Names.items(about, words);
        List<Names.Hit<Sources.Mob>> mobs = Names.among(about, Sources.MOBS.values(), m -> m.name);
        List<Names.Hit<Sources.Person>> people = Names.among(about, Sources.PEOPLE.values(), Sources.Person::name);
        // A boss has a page for every tier, and the last ones drop the most.
        if (mobs.size() > 1) mobs.sort((x, y) -> Math.abs(x.score() - y.score()) > .001 ? Double.compare(y.score(), x.score()) : y.what().loot.size() - x.what().loot.size());
        double item = top(items), mob = top(mobs), person = top(people);

        Matcher set = Pattern.compile("\\b(armou?r|set|full set)\\b").matcher(low);
        if (set.find()) {
            Answer a = set(about.stream().filter(w -> !w.matches("armou?r|set|full")).toList(), item);
            if (a != null) return a;
        }
        boolean where = says("where", "wheres", "location", "located", "coords", "coordinates");
        if (where && person >= SURE && person >= item - .03) return person(people.getFirst().what());
        if (where && mob >= SURE && mob >= item - .03) return mob(mobs.getFirst().what());
        // "What does a Yeti drop" against "what drops Hunk of Blue Ice".
        if (says("drop", "drops", "loot") && mob >= SURE && mob >= item) return mob(mobs.getFirst().what());
        if (item < SURE && item >= .64 && item > Math.max(mob, person) && clear(items)) item = SURE;
        if (item >= SURE && item >= Math.max(mob, person) - .02) {
            Recipes.Entry e = items.getFirst().what();
            if (says("used for", "use for", "uses", "use of", "made with", "made from", "do with")) return uses(e);
            if (says("price", "worth", "value", "lowest bin", "how much is", "how much are", "how much does", "how much do", "cost", "costs", "sell for")) return price(e);
            return get(e);
        }
        if (mob >= .95 && mob >= person) return also(mob(mobs.getFirst().what()), items);
        if (person >= (says("who", "npc") ? SURE : .95)) return person(people.getFirst().what());
        return lost(items, mobs, people);
    }

    /** An animal can be a mob and a pet, so the answer about one leads to the other. */
    private static Answer also(Answer a, List<Names.Hit<Recipes.Entry>> items) {
        if (!items.isEmpty() && items.getFirst().score() > .9) a.acts.addFirst(new Act("Get the " + items.getFirst().what().plain() + (Names.pet(items.getFirst().what().id()) ? " pet" : ""), Kind.ASK, "how to get " + ask(items.getFirst().what().id())));
        return a;
    }

    /** Whether the best match is well ahead of the next thing by another name. */
    private static boolean clear(List<Names.Hit<Recipes.Entry>> items) {
        Names.Hit<Recipes.Entry> best = items.getFirst();
        return items.stream().allMatch(h -> h.what().plain().equals(best.what().plain()) || h.score() < best.score() - .05);
    }

    private static double top(List<? extends Names.Hit<?>> hits) {
        return hits.isEmpty() ? 0 : hits.getFirst().score();
    }

    private Farming.Crop crop() {
        Farming.Crop best = null;
        int length = 0;
        // "Enchanted carrots", a carrot minion and the like are items, not something to farm.
        if (says("enchanted", "minion", "candy", "golden", "talisman", "hoe", "dicer", "seeds", "boots", "helmet", "armor")) return null;
        for (Farming.Crop c : Farming.CROPS) for (String n : c.called()) if (n.length() > length && says(n)) {
            best = c;
            length = n.length();
        }
        return best;
    }

    // ── farming ──────────────────────────────────────────────────────────────

    private static double number(String n, String unit) {
        double v = Double.parseDouble(n.replace(",", ""));
        return unit == null ? v : v * switch (unit.charAt(0)) { case 'k', 't' -> 1e3; case 'm' -> 1e6; default -> 1e9; };
    }

    private Double typed(Pattern p) {
        Matcher m = p.matcher(low);
        if (!m.find()) return null;
        boolean first = m.group(1) != null;
        return number(first ? m.group(1) : m.group(3), first ? m.group(2) : m.group(4));
    }

    private double speed() {
        Double s = typed(SPEED);
        return s == null ? Farming.FASTEST : Math.clamp(s, .1, Farming.FASTEST);
    }

    private double hours() {
        Matcher m = TIME.matcher(low);
        if (!m.find()) return 1;
        double n = m.group(1) != null ? Double.parseDouble(m.group(1)) : m.group().startsWith("half") ? .5 : 1;
        return Math.clamp(n * switch (m.group(2).charAt(0)) { case 'm' -> 1 / 60.0; case 'd' -> 24; default -> 1; }, 1 / 60.0, 10_000);
    }

    private Facts.Fortune fortune(Farming.Crop c) {
        Double n = typed(FORTUNE);
        return n != null ? new Facts.Fortune(n, 0, "typed") : facts.fortune(c.id());
    }

    private String told(Facts.Fortune f, Farming.Crop c) {
        return f.from().equals("typed") ? "with " + full(f.total()) + " fortune"
                : "with your " + full(f.total()) + " fortune" + (f.crop() > 0 ? " (" + full(f.all()) + " farming and " + full(f.crop()) + " for " + c.name().toLowerCase(Locale.ROOT) + ")" : "");
    }

    private Answer ownFortune() {
        Facts.Fortune f = facts.fortune("");
        Answer a = new Answer("Your farming fortune", "FARMING_TALISMAN");
        a.says.add(f == null ? "Clover hasn't seen it yet. Go to the Garden with your farming tool in your hand and the Stats widget on in /tablist."
                : "Clover last saw " + full(f.all()) + " farming fortune, so each crop drops " + trim(1 + f.all() / 100) + " times as much.");
        a.acts.add(new Act("Best crop for money", Kind.ASK, "best crop to farm for money"));
        a.acts.add(new Act("Wiki", Kind.LINK, WIKI + "w/Farming_Fortune"));
        return a;
    }

    /** How many crops the question wants, for "how long for 1m carrots", or 0. */
    private double goal() {
        if (!says("how long", "time", "how many hours", "how many days", "how fast")) return 0;
        String rest = FORTUNE.matcher(SPEED.matcher(low).replaceAll(" ")).replaceAll(" ");
        Matcher m = NUMBER.matcher(TIME.matcher(rest).replaceAll(" "));
        return m.find() ? number(m.group(1), m.group(2)) : 0;
    }

    private Answer farming(Farming.Crop c) {
        Answer a = new Answer("Farming " + c.name(), c.id());
        double speed = speed(), hours = hours(), goal = goal();
        Facts.Fortune f = fortune(c);
        List<Farming.Sale> sales = Farming.sales(c.id(), facts);
        a.waiting = true;
        boolean unknown = f == null;
        double each = sales.isEmpty() ? 0 : sales.getFirst().each();
        // Breaking wheat drops seeds too, which sell on their own.
        double seeds = c.id().equals("WHEAT") ? 1.5 : 0;
        List<Farming.Sale> seedSales = seeds > 0 ? Farming.sales("SEEDS", facts) : List.of();
        double seedCoins = seedSales.isEmpty() ? 0 : seedSales.getFirst().each() * seeds / c.each();

        if (unknown) {
            a.says.add("Clover hasn't seen your farming fortune yet. Here is what it comes to at a few amounts.");
            List<Row> rows = a.section("Crops and coins in " + time(hours) + ", nonstop");
            for (int n : new int[]{0, 500, 1000, 1500, 2000}) {
                double crops = Farming.hourly(c, n, speed) * hours;
                rows.add(Row.of(c.id(), full(n) + " fortune", full(crops) + (c.id().equals("MELON") ? " slices" : ""), each > 0 ? coins(crops * (each + seedCoins)) + " coins" : "")
                        .click(new Act("", Kind.ASK, "money farming " + c.name() + " for " + time(hours) + " with " + n + " fortune")));
            }
            a.notes.add("To use your own, go to the Garden with your farming tool in your hand and the Stats widget on in /tablist. Or type it, like \"with 1500 fortune\".");
        } else {
            double crops = Farming.hourly(c, f.total(), speed) * hours;
            if (goal > 0) {
                double need = goal / Farming.hourly(c, f.total(), speed);
                a.says.add(full(goal) + " " + plural(c) + " takes about " + time(need) + " of nonstop farming " + told(f, c) + ".");
                if (each > 0) a.says.add("You'd make about " + coins(goal * (each + seedCoins)) + " coins on the way.");
            } else {
                a.says.add("You'd farm about " + full(crops) + " " + plural(c) + " in " + time(hours) + " " + told(f, c) + ", going nonstop.");
                if (each > 0) a.says.add("That's about " + coins(crops * (each + seedCoins)) + " coins" + (hours == 1 ? " an hour" : "") + ", " + sold(sales.getFirst()) + ".");
                else if (!facts.waiting()) a.says.add("Clover couldn't look up what they sell for" + (facts.trouble().isEmpty() ? "." : ": " + facts.trouble() + "."));
            }
            double shown = goal > 0 ? goal : crops;
            List<Row> gain = a.section("What you'd gain");
            gain.add(Row.of(c.id(), c.name() + " collection", "+" + full(shown), "Everything you farm counts, whatever you do with it"));
            if (seeds > 0) gain.add(Row.of("SEEDS", "Seeds as well", "+" + full(shown * seeds / c.each()), seedCoins > 0 ? coins(shown * seedCoins) + " coins, counted above" : ""));
            if (!sales.isEmpty()) {
                List<Row> rows = a.section("What they sell for");
                for (Farming.Sale s : sales) {
                    String form = s.form().equals(c.id()) ? "As they are" : "As " + Recipes.known(s.form()).plain();
                    rows.add(Row.of(s.form(), s.how(), coins(shown * s.each()), form).tone(s == sales.getFirst() ? Tone.GOOD : Tone.PLAIN));
                }
            }
        }
        if (f != null && f.from().equals("partly")) a.notes.add("This leaves out fortune that only counts for " + plural(c) + ". Hold your tool for them in the Garden once, and Clover will know it.");
        a.notes.add("Nonstop means " + trim(speed) + " blocks a second" + (speed == Farming.FASTEST ? ", the most the game allows. Turning and lag make it a little less" : "")
                + ". Pests, rare drops, pets and contests aren't counted.");
        if (!facts.alone() && !sales.isEmpty()) a.notes.add("Bazaar prices are from the last few minutes, with the 1.25% tax taken off.");
        if (facts.alone()) a.notes.add("Your profile can't use the Bazaar, so only NPC prices are shown.");
        a.acts.add(new Act("Best crop for money", Kind.ASK, "best crop to farm for money"));
        if (goal == 0) a.acts.add(new Act("How long for 1m?", Kind.ASK, "how long to farm 1m " + plural(c)));
        return a;
    }

    private static String sold(Farming.Sale s) {
        return s.how().startsWith("Sell") ? "sold to an NPC" : s.how().endsWith("offer") ? "sold with Bazaar sell offers" : "sold on the Bazaar";
    }

    private static String plural(Farming.Crop c) {
        return switch (c.id()) {
            case "CARROT_ITEM" -> "carrots";
            case "POTATO_ITEM" -> "potatoes";
            case "PUMPKIN", "MELON", "RED_MUSHROOM", "DOUBLE_PLANT", "MOONFLOWER", "WILD_ROSE" -> c.name().toLowerCase(Locale.ROOT) + "s";
            default -> c.name().toLowerCase(Locale.ROOT);
        };
    }

    private Answer crops() {
        Answer a = new Answer("The best crops for money", "ENCHANTED_GOLDEN_CARROT");
        a.waiting = true;
        double speed = speed();
        record Line(Farming.Crop crop, double coins, double amount, Farming.Sale sale) { }
        List<Line> lines = new ArrayList<>();
        boolean seen = true;
        for (Farming.Crop c : Farming.CROPS) {
            Facts.Fortune f = fortune(c);
            if (f == null) seen = false;
            double crops = Farming.hourly(c, f == null ? 0 : f.total(), speed);
            List<Farming.Sale> sales = Farming.sales(c.id(), facts);
            if (sales.isEmpty()) continue;
            double coins = crops * sales.getFirst().each();
            if (c.id().equals("WHEAT")) {
                List<Farming.Sale> s = Farming.sales("SEEDS", facts);
                if (!s.isEmpty()) coins += crops * 1.5 * s.getFirst().each();
            }
            lines.add(new Line(c, coins, crops, sales.getFirst()));
        }
        if (lines.isEmpty()) {
            a.says.add(facts.waiting() ? "Looking up today's prices…" : "Clover couldn't look up today's prices" + (facts.trouble().isEmpty() ? "." : ": " + facts.trouble() + "."));
            return a;
        }
        lines.sort((x, y) -> Double.compare(y.coins(), x.coins()));
        Double typed = typed(FORTUNE);
        a.says.add(lines.getFirst().crop().name() + " makes the most right now, about " + coins(lines.getFirst().coins()) + " coins an hour"
                + (typed != null ? " with " + full(typed) + " fortune" : seen ? " with your fortune" : "") + ".");
        if (!seen) a.says.add("That's with no fortune, since Clover hasn't seen yours yet. More fortune raises every crop alike.");
        List<Row> rows = a.section("Coins in an hour, nonstop");
        for (Line l : lines) rows.add(Row.of(l.crop().id(), l.crop().name(), coins(l.coins()), full(l.amount()) + " crops, sold as " + Recipes.known(l.sale().form()).plain())
                .tone(l == lines.getFirst() ? Tone.GOOD : Tone.PLAIN).click(new Act("", Kind.ASK, "money farming " + l.crop().name() + " for an hour" + (typed == null ? "" : " with " + full(typed) + " fortune"))));
        a.notes.add("At " + trim(speed) + " blocks a second. Pests, rare drops and contests aren't counted. Bonuses for a single crop count only for those Clover has seen you hold the tool for.");
        return a;
    }

    // ── what things cost ─────────────────────────────────────────────────────

    private enum How { BAZAAR, AUCTION, SHOP, CRAFT }

    private record Cost(double coins, How how, String where) { }

    private final Map<String, Cost> costs = new HashMap<>();
    private final Map<String, Double> auctions = new HashMap<>();
    private boolean usedAuctions;
    private static final int MOST_AUCTIONS = 20;

    private double auction(String id) {
        if (facts.alone() || Sources.soulbound(id) || id.equals(Recipes.COINS)) return 0;
        Double known = auctions.get(id);
        if (known != null) return known;
        if (auctions.size() >= MOST_AUCTIONS) return 0;
        double d = facts.auction(id);
        auctions.put(id, d);
        if (d > 0) usedAuctions = true;
        return d;
    }

    /** Buying one from other players, or null. */
    private Cost market(String id) {
        if (facts.alone()) return null;
        Facts.Bazaar b = facts.bazaar(id);
        if (b != null) return b.buy() > 0 ? new Cost(b.buy(), How.BAZAAR, "Bazaar") : null;
        double bin = auction(id);
        return bin > 0 ? new Cost(bin, How.AUCTION, "Auction House") : null;
    }

    /** An NPC who sells it for nothing but coins, or null. */
    private Cost shop(String id) {
        Cost best = null;
        for (Sources.Shop s : Sources.shops(id)) if (s.cost().stream().allMatch(p -> p.id().equals(Recipes.COINS))) {
            double each = s.cost().stream().mapToDouble(Recipes.Part::amount).sum() / s.count();
            if (best == null || each < best.coins()) best = new Cost(each, How.SHOP, s.who());
        }
        return best;
    }

    /** The cheapest way to have one with coins alone, or null when coins can't. */
    private Cost cost(String id, int depth) {
        if (id.equals(Recipes.COINS)) return new Cost(1, How.SHOP, "");
        if (costs.containsKey(id)) return costs.get(id);
        costs.put(id, null);
        Cost best = market(id), shop = shop(id);
        if (shop != null && (best == null || shop.coins() < best.coins())) best = shop;
        if (depth < 4) for (Recipes.Recipe r : Recipes.of(id)) {
            Double made = making(r, depth + 1);
            if (made != null && (best == null || made / r.count() < best.coins())) best = new Cost(made / r.count(), How.CRAFT, "");
        }
        costs.put(id, best);
        return best;
    }

    private Double making(Recipes.Recipe r, int depth) {
        double sum = 0;
        for (Map.Entry<String, Long> m : r.materials(1).entrySet()) {
            Cost c = cost(m.getKey(), depth);
            if (c == null) return null;
            sum += c.coins() * m.getValue();
        }
        return sum;
    }

    /** What the parts you don't have yet come to, or null. */
    private Double rest(Recipes.Recipe r) {
        double sum = 0;
        for (Map.Entry<String, Long> m : r.materials(1).entrySet()) {
            long missing = Math.max(0, m.getValue() - facts.have(m.getKey()));
            if (missing == 0) continue;
            Cost c = cost(m.getKey(), 1);
            if (c == null) return null;
            sum += c.coins() * missing;
        }
        return sum;
    }

    /** How to come by it without other players, in a few words, or "". */
    private String alone(String id) { return alone(id, 1); }

    private String alone(String id, long many) {
        if (id.equals(Recipes.COINS)) return "Coins from your purse";
        Cost shop = shop(id);
        if (shop != null) return "Buy it from " + shop.where() + " for " + coins(shop.coins());
        String found = Sources.found(id);
        if (found != null) return found;
        List<Sources.Drop> drops = Sources.drops(id);
        if (!drops.isEmpty()) {
            Sources.Drop d = drops.getFirst();
            double kills = d.odds() <= 0 ? 0 : Math.ceil(many / (d.odds() * d.count()));
            return "Dropped by " + drop(d) + (kills > 1 ? ", about " + full(kills) + " kills" : "");
        }
        if (!Recipes.of(id).isEmpty()) return Recipes.of(id).getFirst().forge() ? "Forge it" : "Craft it";
        if (!Sources.shops(id).isEmpty()) return "Sold by " + Sources.shops(id).getFirst().who();
        if (!Sources.trades(id).isEmpty()) return "Trade for it";
        if (Sources.kat(id) != null) return "Upgrade a pet at Kat";
        return "";
    }

    private static String drop(Sources.Drop d) {
        return d.mob() + (d.area().isEmpty() ? "" : " in " + in(d.area())) + (d.chance().isEmpty() ? "" : ", " + d.chance());
    }

    private static String in(String area) {
        return area.equals("Hub") || area.equals("Rift") || area.equals("Crystal Hollows") || area.equals("Dwarven Mines") || area.equals("Crimson Isle")
                || area.equals("Glacite Mineshafts") || area.equals("Deep Caverns") || area.equals("Gold Mine") || area.equals("Dungeon Hub") ? "the " + area : area;
    }

    /** About how many it takes, on average, to see one. */
    private static String kills(Sources.Drop d) {
        double odds = d.odds();
        return odds <= 0 ? "" : odds >= 1 ? d.count() + " every time" : "about " + full(Math.ceil(1 / odds)) + (Math.ceil(1 / odds) == 1 ? " kill" : " kills");
    }

    // ── getting an item ──────────────────────────────────────────────────────

    private Answer get(Recipes.Entry e) {
        String id = e.id(), name = e.plain() + (Names.pet(id) ? " pet" : "");
        Answer a = new Answer("How to get " + name + (Names.pet(id) ? " (" + Names.RARITIES.get(id.charAt(id.length() - 1) - '0') + ")" : ""), id);
        a.waiting = true;
        Cost buy = market(id);
        Recipes.Recipe recipe = null;
        Double making = null;
        for (Recipes.Recipe r : Recipes.of(id)) {
            Double m = making(r, 1);
            if (recipe == null || m != null && (making == null || m < making)) { recipe = r; making = m; }
        }
        // The rest is what to work on, so it counts what is already there.
        Double rest = recipe == null ? null : rest(recipe);
        double each = recipe == null || making == null ? 0 : making / recipe.count();
        Cost shop = shop(id);
        List<Sources.Drop> drops = Sources.drops(id);
        long have = facts.have(id);
        if (have > 0) a.says.add("You already have " + full(have) + ".");

        // The fastest way first, then the cheapest if that is another one.
        String needs = e.needs().isEmpty() ? "" : " You need " + e.needs() + " to craft it.";
        boolean pays = false;
        if (shop != null && (buy == null || shop.coins() <= buy.coins())) {
            a.says.add("Fastest: buy it from " + shop.where() + place(shop.where()) + " for " + coins(shop.coins()) + (shop.coins() == 1 ? " coin" : " coins") + purse(shop.coins()) + ".");
        } else if (buy != null) {
            a.says.add("Fastest: buy it on the " + buy.where() + " for about " + coins(buy.coins()) + " coins" + purse(buy.coins()) + ".");
            if (making != null && each < buy.coins() * .97) {
                pays = true;
                a.says.add("Cheapest: " + verb(recipe) + " it. The parts cost about " + coins(making) + (recipe.count() > 1 ? " for " + recipe.count() : "") + ", which saves " + coins(buy.coins() - each) + (recipe.count() > 1 ? " each." : ".") + needs);
            } else if (making != null) a.says.add("Crafting it costs about " + coins(each) + ", so buying it is also the cheapest.");
            else if (recipe != null) a.says.add("You can also " + verb(recipe) + " it, but some of the parts can't be bought." + needs);
        } else {
            boolean looking = facts.waiting() && !facts.alone();
            if (Sources.soulbound(id)) a.says.add("It's soulbound, so it can't be bought from other players.");
            else if (looking) a.says.add("Looking up what it sells for…");
            else if (!facts.trouble().isEmpty() && !facts.alone()) a.says.add("Clover couldn't look up prices: " + facts.trouble() + ".");
            else if (!facts.alone() && auction(id) == 0 && Sources.anywhere(id) && facts.bazaar(id) == null) a.says.add("Nobody is selling one right now.");
            else if (!facts.alone() && auction(id) < 0 && !looking) a.says.add("Clover couldn't look up auctions for it just now.");
            if (recipe != null) {
                if (making != null) a.says.add("Fastest: buy the parts for about " + coins(making) + " coins and " + verb(recipe) + " it." + needs);
                else a.says.add((looking ? "To make one, get" : "Fastest: get") + " the parts below and " + verb(recipe) + " it." + needs);
            } else if (!drops.isEmpty()) a.says.add("Fastest: kill " + killing(drops.getFirst()) + ".");
            else if (Sources.found(id) != null) a.says.add(Sources.found(id));
        }
        if (recipe != null && rest != null && rest > 0 && making != null && rest < making * .995) a.says.add("With what you already have, the parts left cost about " + coins(rest) + ".");
        if (recipe != null && recipe.materials(1).entrySet().stream().allMatch(m -> facts.have(m.getKey()) >= m.getValue())) a.says.add("You have everything to " + verb(recipe) + " one now.");
        if (recipe == null && !drops.isEmpty() && (buy != null || shop != null)) a.says.add("To get it yourself, kill " + killing(drops.getFirst()) + ".");

        if (recipe != null) {
            List<Row> rows = a.section(recipe.count() > 1 ? "To make " + recipe.count() + (recipe.forge() ? " in the Forge" : "") : recipe.forge() ? "What it takes in the Forge, " + time(recipe.seconds() / 3600.0) : "What it takes");
            String slowest = null;
            for (Map.Entry<String, Long> m : recipe.materials(1).entrySet()) {
                String part = m.getKey(), yourself;
                long need = m.getValue(), got = facts.have(part);
                yourself = alone(part, Math.max(1, need - got));
                Cost c = cost(part, 1);
                String with = part.equals(Recipes.COINS) ? "" : c == null ? "" : switch (c.how()) {
                    case BAZAAR -> coins(c.coins() * need) + " on the Bazaar";
                    case AUCTION -> coins(c.coins() * need) + " on the Auction House";
                    case SHOP -> coins(c.coins() * need) + " from " + c.where();
                    case CRAFT -> coins(c.coins() * need) + " if you make " + (need == 1 ? "it" : "them");
                };
                boolean twice = c != null && (c.how() == How.SHOP || yourself.matches("(Craft|Forge) it"));
                String sub = with.isEmpty() ? yourself : twice || yourself.isEmpty() ? with : with + ". " + yourself;
                if (c == null && got < need && !part.equals(Recipes.COINS)) slowest = part;
                rows.add(new Row(part, Recipes.known(part).plain(), full(got) + "/" + full(need), sub, got >= need ? Tone.GOOD : Tone.PLAIN,
                        part.equals(Recipes.COINS) ? null : new Act("", Kind.ASK, "how to get " + ask(part))));
            }
            if (slowest != null && !facts.waiting() && !facts.alone() && facts.trouble().isEmpty())
                a.says.add("Start with " + Recipes.known(slowest).plain() + ", which can't be bought." + (alone(slowest).isEmpty() ? "" : alone(slowest).matches("(Craft|Forge) it") ? " Click it below to see how it's made." : " " + end(alone(slowest))));
        }
        if (!drops.isEmpty()) {
            List<Row> rows = a.section("Who drops it");
            for (Sources.Drop d : drops.subList(0, Math.min(6, drops.size())))
                rows.add(Row.of(null, d.mob() + (d.level() > 0 ? " (level " + d.level() + ")" : ""), d.chance().isEmpty() ? "" : d.chance(),
                        join(d.area(), kills(d))).click(new Act("", Kind.ASK, "what does " + d.mob() + " drop")));
            if (drops.stream().anyMatch(d -> d.odds() > 0 && d.odds() < 1)) a.notes.add("Kills are the average before Magic Find, so you can be luckier or unluckier.");
        }
        if (!Sources.shops(id).isEmpty()) {
            List<Row> rows = a.section("Who sells it");
            for (Sources.Shop s : Sources.shops(id).stream().limit(5).toList())
                rows.add(Row.of(null, s.who(), cost(s.cost()), join(s.area(), s.count() > 1 ? "for " + s.count() : "")).click(Sources.PEOPLE.containsKey(s.who()) ? new Act("", Kind.ASK, "where is " + s.who()) : null));
        }
        if (!Sources.trades(id).isEmpty()) {
            List<Row> rows = a.section("Trades");
            for (Sources.Trade t : Sources.trades(id)) rows.add(Row.of(t.cost().id(), "Give " + part(t.cost()), "", "for " + t.count()));
        }
        Sources.Kat kat = Sources.kat(id);
        if (kat != null) {
            List<Row> rows = a.section("Upgrade it at Kat, " + time(kat.seconds() / 3600.0));
            rows.add(Row.of(kat.from(), "Start with the " + Names.RARITIES.get(kat.from().charAt(kat.from().length() - 1) - '0') + " one", "", "").click(new Act("", Kind.ASK, "how to get " + ask(kat.from()))));
            for (Recipes.Part p : kat.items()) rows.add(Row.of(p.id(), Recipes.known(p.id()).plain(), full(facts.have(p.id())) + "/" + full(p.amount()), ""));
            rows.add(Row.of(Recipes.COINS, "Coins", coins(kat.coins()), "Less for a pet with levels"));
        }
        if (Sources.found(id) != null && (recipe != null || buy != null || shop != null)) a.section("Getting it yourself").add(Row.of(null, Sources.found(id), "", ""));
        if (!Sources.anywhere(id)) a.says.add("Clover doesn't know where this one comes from" + (buy == null ? "" : " otherwise") + ". The wiki will.");
        finish(a, e);
        return a;
    }

    private static String verb(Recipes.Recipe r) { return r.forge() ? "forge" : "craft"; }

    private static String end(String s) { return s.endsWith(".") ? s : s + "."; }

    private static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + ", " + b; }

    private static String killing(Sources.Drop d) {
        String k = kills(d);
        return d.mob() + (d.area().isEmpty() ? "" : " in " + in(d.area())) + (k.isEmpty() ? "" : d.odds() >= 1 ? ", which drops " + k : ". It has a " + d.chance() + " chance, so " + k);
    }

    private static String place(String who) {
        Sources.Person p = Sources.PEOPLE.get(who);
        return p == null || p.area().isEmpty() ? "" : " in " + in(p.area());
    }

    private String purse(double cost) {
        long purse = facts.purse();
        return purse <= 0 || cost < 1000 ? "" : purse >= cost ? ", which you have" : ", " + coins(cost - purse) + " more than your purse";
    }

    private static String part(Recipes.Part p) { return full(p.amount()) + " " + Recipes.known(p.id()).plain(); }

    private static String cost(List<Recipes.Part> parts) {
        List<String> out = new ArrayList<>();
        for (Recipes.Part p : parts) out.add(p.id().equals(Recipes.COINS) ? coins(p.amount()) + " coins" : part(p));
        return String.join(" + ", out);
    }

    /** What to call an item so that asking about it finds the same one. */
    private static String ask(String id) {
        String name = Recipes.known(id).plain();
        return Names.pet(id) ? Names.RARITIES.get(id.charAt(id.length() - 1) - '0') + " " + name + " pet" : name;
    }

    /** The buttons and small print every answer about an item has. */
    private void finish(Answer a, Recipes.Entry e) {
        String id = e.id();
        if (!Recipes.of(id).isEmpty()) a.acts.add(new Act("Recipe", Kind.RECIPE, id));
        if (!facts.alone()) {
            if (facts.bazaar(id) != null) a.acts.add(new Act("Open Bazaar", Kind.COMMAND, "bz " + e.plain()));
            else if (auction(id) > 0) a.acts.add(new Act("Open auctions", Kind.COMMAND, "ahs " + e.plain()));
        }
        a.acts.add(new Act("Wiki", Kind.LINK, Sources.wiki(id)));
        if (usedAuctions) a.acts.add(new Act("Auction prices from SkyCofl", Kind.LINK, "https://sky.coflnet.com"));
        if (facts.alone()) a.notes.add("Your profile can't trade with other players, so the Bazaar and Auction House are left out.");
        else if (usedAuctions || !costs.isEmpty() && facts.trouble().isEmpty() && !facts.waiting()) a.notes.add("Prices are from the last few minutes" + (usedAuctions ? ", and auctions are the cheapest Buy It Now" : "") + ".");
    }

    // ── the other questions ──────────────────────────────────────────────────

    private Answer price(Recipes.Entry e) {
        Answer a = new Answer("What " + e.plain() + " costs", e.id());
        a.waiting = true;
        Facts.Bazaar b = facts.alone() ? null : facts.bazaar(e.id());
        List<Row> rows = a.section("Prices");
        long amount = 1;
        Matcher m = NUMBER.matcher(low);
        // "How much are 64 Enchanted Diamond", but not the number in an item's own name.
        if (m.find() && Names.words(e.plain()).stream().noneMatch(w -> w.equals(m.group(1)))) amount = Math.max(1, (long) number(m.group(1), m.group(2)));
        String of = amount == 1 ? "One" : full(amount);
        if (b != null) {
            a.says.add(of + " costs about " + coins(b.buy() * amount) + " coins on the Bazaar, and sells for " + coins(b.sell() * amount) + ".");
            rows.add(Row.of(e.id(), "Buy at once", coins(b.buy() * amount), ""));
            rows.add(Row.of(e.id(), "Buy order", coins(b.sell() * amount), "Cheaper, but you wait for it"));
            rows.add(Row.of(e.id(), "Sell at once", coins(b.sell() * amount), "Before the 1.25% tax"));
            rows.add(Row.of(e.id(), "Sell offer", coins(b.offer() * amount), "Before the 1.25% tax"));
        } else {
            double bin = auction(e.id());
            if (bin > 0) {
                a.says.add("The cheapest one on the Auction House is " + coins(bin) + " coins.");
                rows.add(Row.of(e.id(), "Cheapest Buy It Now", coins(bin), ""));
            } else if (Sources.soulbound(e.id())) a.says.add("It's soulbound, so it isn't sold between players.");
            else if (facts.alone()) a.says.add("Your profile can't use the Bazaar or Auction House.");
            else if (facts.waiting()) a.says.add("Looking up today's prices…");
            else if (bin < 0 && facts.trouble().isEmpty()) a.says.add("Clover couldn't look up auctions for it just now.");
            else a.says.add(facts.trouble().isEmpty() ? "Nobody is selling one right now." : "Clover couldn't look up prices: " + facts.trouble() + ".");
        }
        Cost shop = shop(e.id());
        if (shop != null) rows.add(Row.of(e.id(), "From " + shop.where(), coins(shop.coins() * amount), place(shop.where()).trim()));
        Double made = null;
        for (Recipes.Recipe r : Recipes.of(e.id())) {
            Double x = making(r, 1);
            if (x != null && (made == null || x / r.count() < made)) made = x / r.count();
        }
        if (made != null) rows.add(Row.of(e.id(), "Making it", coins(made * amount), "Buying all the parts"));
        if (facts.npc(e.id()) > 0) rows.add(Row.of(e.id(), "An NPC pays you", coins(facts.npc(e.id()) * amount), ""));
        a.acts.add(new Act("How to get it", Kind.ASK, "how to get " + ask(e.id())));
        finish(a, e);
        return a;
    }

    private Answer uses(Recipes.Entry e) {
        Answer a = new Answer("What " + e.plain() + " is used for", e.id());
        List<Row> rows = a.section("Goes into");
        int n = 0;
        for (Recipes.Entry to : Recipes.craftable()) for (Recipes.Recipe r : Recipes.of(to.id())) {
            Long need = r.materials(1).get(e.id());
            if (need == null) continue;
            if (n++ < 40) rows.add(Row.of(to.id(), to.plain(), full(need), "").click(new Act("", Kind.ASK, "how to get " + ask(to.id()))));
            break;
        }
        a.says.add(n == 0 ? "It isn't part of any recipe." : "It goes into " + n + (n == 1 ? " recipe." : " recipes."));
        if (n > 40) a.notes.add("The first 40 are listed.");
        a.acts.add(new Act("How to get it", Kind.ASK, "how to get " + ask(e.id())));
        a.acts.add(new Act("Wiki", Kind.LINK, Sources.wiki(e.id())));
        return a;
    }

    private Answer set(List<String> about, double single) {
        List<Recipes.Entry> pieces = new ArrayList<>();
        double worst = 1;
        for (String p : PIECES) {
            List<String> want = new ArrayList<>(about);
            want.add(p.toLowerCase(Locale.ROOT));
            Names.Hit<Recipes.Entry> best = Names.items(want).stream().filter(h -> h.what().plain().contains(p)).findFirst().orElse(null);
            if (best == null || best.score() < .8) continue;
            worst = Math.min(worst, best.score());
            pieces.add(best.what());
        }
        if (pieces.size() < 2 || single > worst + .1) return null;
        String name = pieces.getLast().plain().replaceAll(" ?(Helmet|Chestplate|Leggings|Boots)", "");
        Answer a = new Answer("How to get " + name + " armor", pieces.get(Math.min(1, pieces.size() - 1)).id());
        a.waiting = true;
        List<Row> rows = a.section("Pieces");
        double buy = 0, make = 0;
        for (Recipes.Entry e : pieces) {
            Cost b = market(e.id()), s = shop(e.id());
            if (s != null && (b == null || s.coins() < b.coins())) b = s;
            Double made = null;
            for (Recipes.Recipe r : Recipes.of(e.id())) {
                Double x = making(r, 1);
                if (x != null && (made == null || x < made)) made = x;
            }
            buy = b == null || buy < 0 ? -1 : buy + b.coins();
            make = made == null || make < 0 ? -1 : make + made;
            List<Sources.Drop> d = Sources.drops(e.id());
            String how = made != null ? coins(made) + " to craft" : !Recipes.of(e.id()).isEmpty() ? "Can be crafted" : !d.isEmpty() ? "Dropped by " + drop(d.getFirst()) : alone(e.id());
            rows.add(Row.of(e.id(), e.plain(), facts.have(e.id()) > 0 ? "Have it" : b == null ? "" : coins(b.coins()), how).click(new Act("", Kind.ASK, "how to get " + e.plain())));
        }
        if (buy > 0) a.says.add("Fastest: buy all " + pieces.size() + " pieces for about " + coins(buy) + " coins" + purse(buy) + ".");
        else if (facts.waiting()) a.says.add("Looking up today's prices…");
        if (make > 0 && (buy <= 0 || make < buy * .97)) a.says.add((buy > 0 ? "Cheapest: craft" : "Fastest: buy the parts and craft") + " them for about " + coins(make) + (buy > 0 ? ", which saves " + coins(buy - make) + "." : "."));
        else if (make > 0) a.says.add("Crafting them costs about " + coins(make) + ", so buying is also the cheapest.");
        if (a.says.isEmpty()) a.says.add("Click a piece to see how to get it.");
        String needs = pieces.getLast().needs();
        if (!needs.isEmpty()) a.notes.add("Crafting it needs " + needs + ".");
        if (usedAuctions) a.acts.add(new Act("Auction prices from SkyCofl", Kind.LINK, "https://sky.coflnet.com"));
        return a;
    }

    private Answer mob(Sources.Mob m) {
        Answer a = new Answer(m.name, null);
        a.says.add(m.area.isEmpty() ? "Here is what it can drop." : "You find it in " + in(m.area) + (m.level > 0 ? ", up to level " + m.level : "") + ".");
        Map<String, Sources.Loot> best = new LinkedHashMap<>();
        List<Sources.Loot> loot = new ArrayList<>(m.loot);
        loot.sort((x, y) -> Double.compare(odds(y), odds(x)));
        for (Sources.Loot l : loot) best.putIfAbsent(l.id(), l);
        List<Row> rows = a.section("Drops");
        for (Sources.Loot l : best.values()) {
            double o = odds(l);
            rows.add(Row.of(l.id(), Recipes.known(l.id()).plain() + (l.count() > 1 ? " x" + full(l.count()) : ""), l.chance(), o > 0 && o < 1 ? "about " + full(Math.ceil(1 / o)) + " kills" : "")
                    .click(new Act("", Kind.ASK, "how to get " + ask(l.id()))));
        }
        a.notes.add("Kills are the average before Magic Find.");
        a.acts.add(new Act("Wiki", Kind.LINK, search(m.name)));
        return a;
    }

    private static double odds(Sources.Loot l) { return new Sources.Drop("", 1, l.chance(), "", 0).odds(); }

    private Answer person(Sources.Person p) {
        Answer a = new Answer(p.name(), null);
        a.says.add(p.name() + " is " + (p.area().isEmpty() ? "" : "in " + in(p.area()) + " ") + "at " + p.x() + ", " + p.y() + ", " + p.z() + ".");
        List<Row> rows = a.section("Sells");
        for (Recipes.Entry e : Recipes.all()) for (Sources.Shop s : Sources.shops(e.id())) if (s.who().equals(p.name())) {
            rows.add(Row.of(e.id(), e.plain() + (s.count() > 1 ? " x" + s.count() : ""), cost(s.cost()), "").click(new Act("", Kind.ASK, "how to get " + ask(e.id()))));
            break;
        }
        a.acts.add(new Act("Wiki", Kind.LINK, search(p.name())));
        return a;
    }

    private Answer lost(List<Names.Hit<Recipes.Entry>> items, List<Names.Hit<Sources.Mob>> mobs, List<Names.Hit<Sources.Person>> people) {
        Answer a = new Answer("Clover isn't sure about that one", null);
        a.found = false;
        a.says.add("It answers how to get items, what they cost, who drops or sells them, and what farming makes. For anything else, look it up on the wiki.");
        List<Row> rows = a.section("Did you mean");
        List<String> seen = new ArrayList<>();
        for (Names.Hit<Recipes.Entry> h : items) if (h.score() > .5 && rows.size() < 5 && !seen.contains(h.what().plain())) {
            seen.add(h.what().plain());
            rows.add(Row.of(h.what().id(), h.what().plain(), "", "").click(new Act("", Kind.ASK, "how to get " + ask(h.what().id()))));
        }
        for (Names.Hit<Sources.Mob> h : mobs) if (h.score() > .6 && rows.size() < 7) rows.add(Row.of(null, h.what().name, "", "What it drops").click(new Act("", Kind.ASK, "what does " + h.what().name + " drop")));
        for (Names.Hit<Sources.Person> h : people) if (h.score() > .6 && rows.size() < 8) rows.add(Row.of(null, h.what().name(), "", "Where to find them").click(new Act("", Kind.ASK, "where is " + h.what().name())));
        a.acts.add(new Act("Search the wiki", Kind.LINK, search(String.join(" ", Names.subject(low).isEmpty() ? words : Names.subject(low)))));
        return a;
    }

    // ── writing ──────────────────────────────────────────────────────────────

    static String encode(String s) { return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20"); }

    private static String search(String words) { return WIKI + "?search=" + encode(words); }

    static String full(double n) { return String.format(Locale.ROOT, "%,d", Math.round(n)); }

    private static String trim(double n) { return n == Math.rint(n) ? full(n) : String.format(Locale.ROOT, "%.1f", n); }

    /** 12.3M, 45.6k, or the number itself when it is small. */
    static String coins(double n) {
        double[] sizes = {1e9, 1e6, 1e4};
        String[] units = {"B", "M", "k"};
        for (int i = 0; i < 3; i++) if (n >= sizes[i] * .9995) {
            double v = n / (i == 2 ? 1e3 : sizes[i]);
            return String.format(Locale.ROOT, v >= 100 ? "%.0f" : v >= 10 ? "%.1f" : "%.2f", v).replaceAll("(\\.\\d*?)0+$", "$1").replaceAll("\\.$", "") + units[i];
        }
        return n >= 100 || n == Math.rint(n) ? full(n) : String.format(Locale.ROOT, "%.1f", n);
    }

    static String time(double hours) {
        long m = Math.max(1, Math.round(hours * 60));
        if (m < 60) return m + (m == 1 ? " minute" : " minutes");
        if (m == 60) return "an hour";
        long h = m / 60, left = m % 60;
        if (h >= 48) return h / 24 + " days" + (h % 24 > 0 ? " " + h % 24 + (h % 24 == 1 ? " hour" : " hours") : "");
        return h + (h == 1 ? " hour" : " hours") + (left > 0 && h < 10 ? " " + left + " minutes" : "");
    }
}
