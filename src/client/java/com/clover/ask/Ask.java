package com.clover.ask;

import com.clover.SkyBlock.Mode;
import com.clover.ask.Answer.Act;
import com.clover.ask.Answer.Kind;
import com.clover.ask.Answer.Row;
import com.clover.ask.Answer.Tone;
import com.clover.craft.Recipes;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Answers a question about SkyBlock from what Clover knows: recipes, shops, drops, today's prices and
 * how farming works. Only prices are looked up. {@link Wiki} adds what the wiki says.
 */
public final class Ask {

    static final String WIKI = "https://hypixelskyblock.minecraft.wiki/";
    private static final String NUM = "(\\d[\\d,]*(?:\\.\\d+)?)\\s*(k|m|b|mil|million|thousand|billion)?\\b";
    private static final Pattern FORTUNE = Pattern.compile(NUM + "\\s*(?:farming |crop )?(?:fortune|ff)\\b|\\b(?:fortune|ff)\\s*(?:of|is|=|:|at)?\\s*" + NUM);
    private static final Pattern SPEED = Pattern.compile(NUM + "\\s*(?:bps\\b|(?:blocks?|crops?|breaks?)\\s*(?:/|per|a|every)\\s*s(?:ec(?:ond)?)?\\b)");
    private static final Pattern TIME = Pattern.compile("(?:(\\d+(?:\\.\\d+)?)|\\b(?:an|a|per|half an))\\s*(minutes?|mins?|hours?|hrs?|h|days?)\\b");
    private static final Pattern NUMBER = Pattern.compile(NUM);
    /** "On ironman", "im on an ironman profile", "in bingo mode". Items are called Bingo and Stranded too, so those need the word profile. */
    private static final String ON = "(?:\\b(?:if|since|because|when|but)\\s+)?(?:\\b(?:i'?m|i am|playing|play)\\s+)?(?:\\b(?:on|as|for|in|with|using)\\s+)?(?:\\b(?:an?|my|the)\\s+)?",
            KIND = "\\s+(?:profile|mode|gamemode|account|player)s?\\b";
    private static final Pattern MODE = Pattern.compile(ON + "\\b(?:((?:not|non)[ -]?(?:an? )?iron ?man)|(iron ?man)|(normal|classic|regular|stranded|bingo)(?=" + KIND + "))\\b(?:" + KIND + ")?");
    private static final String[] PIECES = {"Helmet", "Chestplate", "Leggings", "Boots"};
    /** Good enough to answer about, rather than offer. */
    private static final double SURE = .74;

    private final Facts facts;
    private final String asked, low;
    private final List<String> words;

    /** The kind of profile the question names, when that isn't the one being played. */
    private final Mode other;

    Ask(String question, Facts now) {
        Matcher m = MODE.matcher(question.toLowerCase(Locale.ROOT).replace('’', '\''));
        Mode named = null;
        if (m.find()) {
            named = m.group(2) != null ? Mode.IRONMAN : m.group(1) != null ? Mode.NORMAL
                    : m.group(3).equals("stranded") ? Mode.STRANDED : m.group(3).equals("bingo") ? Mode.BINGO : Mode.NORMAL;
            question = question.substring(0, m.start()) + " " + question.substring(m.end());
        }
        other = named == now.mode() ? null : named;
        facts = other == null ? now : new Facts.As(now, other);
        asked = question.trim().replaceAll("\\s+", " ");
        low = asked.toLowerCase(Locale.ROOT).replace('’', '\'');
        words = Names.words(asked);
    }

    public static Answer answer(String question, Facts facts) {
        Sources.load();
        Ask ask = new Ask(question, facts);
        Answer a = ask.work();
        ask.carry(a);
        a.waiting = facts.waiting() && a.waiting;
        return a;
    }

    private static String on(Mode m) { return m == Mode.IRONMAN ? " on ironman" : " on a " + m.label.toLowerCase(Locale.ROOT) + " profile"; }

    /** What an answer leads to is about the same kind of profile, and one button asks about the other kind. */
    private void carry(Answer a) {
        if (other != null) {
            a.acts.replaceAll(this::carry);
            for (Answer.Section s : a.sections) s.rows().replaceAll(r -> r.click() == null ? r : r.click(carry(r.click())));
        }
        if (a.depends) {
            Mode to = facts.alone() ? Mode.NORMAL : Mode.IRONMAN;
            a.acts.add(new Act("On " + (to == Mode.NORMAL ? "a normal profile" : "Ironman"), Kind.ASK, asked.replaceAll("[?!.\\s]+$", "") + on(to)));
        }
    }

    private Act carry(Act act) { return act.kind() == Kind.ASK ? new Act(act.label(), act.kind(), act.value() + on(other)) : act; }

    /** Whose answer it is, for the small print. */
    private String whose() { return (other == null ? "your " : facts.mode() == Mode.IRONMAN ? "an " : "a ") + facts.mode().label + " profile"; }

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

        if (TALISMANS.matcher(low).find() && Names.subject(low.replaceAll(TALISMANS.pattern() + "|\\b(guide|missing|next|first|start|beginner|beginners|new|power|accessory|bag|list|good|value|upgrade|should|normal|ironman)\\b", " ")).isEmpty()) return talismans();
        Answer rare = drops();
        if (rare != null) return rare;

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
                else if (!facts.waiting()) a.says.add("Clover couldn't look up what they sell for" + (facts.alone() || facts.trouble().isEmpty() ? "." : ": " + facts.trouble() + "."));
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
        if (facts.alone()) a.notes.add("This is for " + whose() + ", which can't sell on the Bazaar, so only NPC prices are shown.");
        a.depends = true;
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
        a.depends = true;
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
            a.says.add(facts.waiting() ? "Looking up today's prices…" : "Clover couldn't look up today's prices" + (facts.alone() || facts.trouble().isEmpty() ? "." : ": " + facts.trouble() + "."));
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
        if (facts.alone()) a.notes.add("This is for " + whose() + ", which can't sell on the Bazaar, so it goes by what NPCs pay.");
        a.notes.add("At " + trim(speed) + " blocks a second. Pests, rare drops and contests aren't counted. Bonuses for a single crop count only for those Clover has seen you hold the tool for.");
        return a;
    }

    // ── what things cost ─────────────────────────────────────────────────────

    enum How { BAZAAR, AUCTION, SHOP, CRAFT }

    record Cost(double coins, How how, String where) { }

    final Map<String, Cost> costs = new HashMap<>();
    private final Map<String, Double> auctions = new HashMap<>();
    private boolean usedAuctions;
    private static final int MOST_AUCTIONS = 20, NPC_DAILY = 640;

    private double auction(String id) {
        if (facts.alone() || Sources.soulbound(id) || id.equals(Recipes.COINS)) return 0;
        Double known = auctions.get(id);
        if (known != null) return known;
        if (auctions.size() >= MOST_AUCTIONS && !facts.listed()) return 0;
        double d = facts.auction(id);
        auctions.put(id, d);
        if (d > 0) usedAuctions = true;
        return d;
    }

    /** What the Bazaar asks, or null where this profile can't use it. Booster Cookies are the one thing it sells to Ironman. */
    private Facts.Bazaar bazaar(String id) {
        return cut(id) ? null : facts.bazaar(id);
    }

    private boolean cut(String id) { return facts.alone() && !(facts.mode() == Mode.IRONMAN && id.equals("BOOSTER_COOKIE")); }

    private boolean traded(String id) { return facts.mode() == Mode.STRANDED && !Sources.trades(id).isEmpty(); }

    /** Buying one from other players, or null. */
    Cost market(String id) {
        Facts.Bazaar b = bazaar(id);
        if (b != null) return b.buy() > 0 ? new Cost(b.buy(), How.BAZAAR, "Bazaar") : null;
        double bin = auction(id);
        return bin > 0 ? new Cost(bin, How.AUCTION, "Auction House") : null;
    }

    /** An NPC who sells it for nothing but coins, or null. */
    Cost shop(String id) {
        Cost best = null;
        for (Sources.Shop s : Sources.shops(id)) if (s.cost().stream().allMatch(p -> p.id().equals(Recipes.COINS))) {
            double each = s.cost().stream().mapToDouble(Recipes.Part::amount).sum() / s.count();
            if (best == null || each < best.coins()) best = new Cost(each, How.SHOP, s.who());
        }
        return best;
    }

    /** The cheapest way to have one with coins alone, or null when coins can't. */
    Cost cost(String id, int depth) {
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

    Double making(Recipes.Recipe r, int depth) {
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
        if (traded(id)) return "Trade a Villager " + part(Sources.trades(id).getFirst().cost());
        Cost shop = shop(id);
        if (shop != null) return "Buy it from " + shop.where() + " for " + coins(shop.coins());
        String found = Sources.found(id);
        if (found != null) return found;
        if (facts.alone() && packs(id) != null) return "Craft it";
        if (!Sources.drops(id).isEmpty()) return dropped(id, many);
        if (!Recipes.of(id).isEmpty()) return Recipes.of(id).getFirst().forge() ? "Forge it" : "Craft it";
        if (!Sources.shops(id).isEmpty()) return "Sold by " + Sources.shops(id).getFirst().who();
        if (Sources.kat(id) != null) return "Upgrade a pet at Kat";
        return "";
    }

    // ── gathering it all yourself ────────────────────────────────────────────

    /** Whether this only takes something apart that is made of the same thing, like a block back into ingots. */
    private static boolean unpacks(Recipes.Recipe r) {
        Map<String, Long> m = r.materials(1);
        return m.size() == 1 && Recipes.of(m.keySet().iterator().next()).stream().anyMatch(back -> back.materials(1).keySet().equals(Set.of(r.result())));
    }

    /** The recipe that makes an enchanted form out of a pile of the plain one, or null. A few mobs drop those too, but nobody gets a stack that way. */
    private static Recipes.Recipe packs(String id) {
        if (!Recipes.known(id).plain().startsWith("Enchanted ")) return null;
        Recipes.Recipe best = null;
        for (Recipes.Recipe r : Recipes.of(id)) {
            Map<String, Long> m = r.materials(1);
            if (unpacks(r) || m.size() != 1 || m.values().iterator().next() < 9L * r.count()) continue;
            String from = m.keySet().iterator().next();
            // Of two ways, the one from what is mined, farmed or made by a minion: ice rather than packed ice.
            if (Sources.found(from) != null || minion(from) != null) return r;
            if (best == null) best = r;
        }
        return best;
    }

    /** What one is made of, when that is short enough to say. */
    private static String madeOf(String id) {
        Recipes.Recipe r = packs(id);
        if (r == null && !Recipes.of(id).isEmpty()) r = Recipes.of(id).getFirst();
        if (r == null || r.materials(1).size() > 2) return "Click to see how to make it";
        List<String> parts = new ArrayList<>();
        r.materials(1).forEach((part, n) -> parts.add(full(n) + " " + Recipes.known(part).plain()));
        return (r.forge() ? "Forge " : "Craft ") + (r.count() > 1 ? r.count() : "each") + " from " + String.join(" and ", parts);
    }

    /**
     * Follows a recipe down to what has to be mined, farmed, killed for or bought from an NPC, using up what
     * is already there on the way. {@code stock} is what is left of that.
     */
    private void gather(String id, long many, Map<String, Long> into, Map<String, Long> stock, Set<String> path) {
        long got = Math.min(many, stock.computeIfAbsent(id, facts::have));
        // What was asked for is wanted new.
        if (!path.isEmpty()) {
            stock.merge(id, -got, Long::sum);
            many -= got;
        }
        if (many <= 0) return;
        Recipes.Recipe how = null;
        boolean plain = !path.isEmpty() && (id.equals(Recipes.COINS) || Sources.found(id) != null || shop(id) != null
                || packs(id) == null && !Sources.drops(id).isEmpty() && Sources.drops(id).getFirst().odds() >= .5);
        if (!plain && path.size() < 12) how = packs(id);
        if (how != null && path.containsAll(how.materials(1).keySet())) how = null;
        if (!plain && how == null && path.size() < 12) for (Recipes.Recipe r : Recipes.of(id))
            if (!unpacks(r) && r.materials(1).keySet().stream().noneMatch(p -> p.equals(id) || path.contains(p) || p.endsWith("_PIGGY_BANK"))) { how = r; break; }
        if (how == null) {
            into.merge(id, many, Long::sum);
            return;
        }
        long times = Math.ceilDiv(many, how.count());
        path.add(id);
        for (Map.Entry<String, Long> m : how.materials(1).entrySet()) gather(m.getKey(), m.getValue() * times, into, stock, path);
        path.remove(id);
    }

    /** Each thing a minion makes, by the first one's recipe, which takes a pile of it. */
    private static Map<String, String> minions;

    static synchronized String minion(String id) {
        if (minions == null) {
            Map<String, String> all = new HashMap<>();
            for (Recipes.Entry e : Recipes.craftable()) if (e.id().endsWith("_GENERATOR_1")) for (Recipes.Recipe r : Recipes.of(e.id()))
                r.materials(1).forEach((part, n) -> { if (n >= 64) all.putIfAbsent(part, e.plain().replaceAll(" [IVX]+$", "")); });
            minions = all;
        }
        return minions.get(id);
    }

    Map<String, Long> gathered(List<String> ids) {
        Map<String, Long> all = new LinkedHashMap<>(), stock = new HashMap<>();
        for (String id : ids) gather(id, 1, all, stock, new HashSet<>());
        ids.forEach(all::remove);
        return all;
    }

    /** Whether coins alone make it soon: with other players selling, or when a day's worth from NPCs is enough. */
    private boolean buyable(String id) {
        return !facts.alone() || gathered(List.of(id)).entrySet().stream().allMatch(m -> m.getKey().equals(Recipes.COINS) || shop(m.getKey()) != null && m.getValue() <= NPC_DAILY);
    }

    /** A rough length for getting this much of it, to put the long jobs first: ten seconds a kill, and five things gathered a second. */
    private double work(String id, long many) {
        double kills = killsFor(id, many);
        return kills > 0 ? kills * 10 : shop(id) != null && many <= NPC_DAILY ? 0 : many / 5.0;
    }

    /** Lists all there is to gather for these, and says which part of it is the biggest job. */
    private void gathering(Answer a, List<String> ids, Set<String> listed) {
        Map<String, Long> all = gathered(ids);
        Long coins = all.remove(Recipes.COINS);
        if (all.isEmpty()) return;
        List<Map.Entry<String, Long>> most = new ArrayList<>(all.entrySet());
        most.sort((x, y) -> Double.compare(work(y.getKey(), y.getValue()), work(x.getKey(), x.getValue())));
        Map.Entry<String, Long> top = most.getFirst();
        String name = Recipes.known(top.getKey()).plain(), how = yourself(top.getKey(), top.getValue());
        if (work(top.getKey(), top.getValue()) > 200)
            a.says.add("The longest part is likely " + (top.getValue() > 1 ? full(top.getValue()) + " " : "") + name + (how.isEmpty() ? "." : ". " + end(how)));
        if (listed.containsAll(all.keySet())) return;
        List<Row> rows = a.section("Everything left to gather");
        for (Map.Entry<String, Long> m : most.subList(0, Math.min(16, most.size()))) {
            String id = m.getKey();
            rows.add(Row.of(id, Recipes.known(id).plain(), full(m.getValue()), yourself(id, m.getValue())).click(new Act("", Kind.ASK, "how to get " + ask(id))));
        }
        if (most.size() > 16) a.notes.add("The " + (most.size() - 16) + " smallest parts aren't listed.");
        if (coins != null) rows.add(Row.of(Recipes.COINS, "Coins", coins(coins), "For the recipes themselves"));
        a.notes.add("What you carry and what Clover has seen in your sacks is already taken off.");
    }

    /** How to come by a pile of something, minions included. */
    String yourself(String id, long many) {
        String minion = minion(id), found = Sources.found(id), how = "";
        Cost shop = traded(id) ? null : shop(id);
        // NPCs sell only so many of a thing a day, so a big pile has to come from somewhere else if it can.
        boolean soon = many <= NPC_DAILY * 7, only = found == null && minion == null && Sources.drops(id).isEmpty();
        if (shop != null && (soon || only)) {
            String buy = "uy from " + shop.where() + ", " + coins(shop.coins() * many) + " coins in all" + (many <= NPC_DAILY ? "" : ", some each day");
            how = many <= NPC_DAILY || found == null ? "B" + buy : end(found) + " Or b" + buy;
        } else if (shop == null) how = alone(id, many);
        else if (found != null) how = found;
        else if (!Sources.drops(id).isEmpty()) how = dropped(id, many);
        return minion == null || how.contains("Minion") || many < 64 ? how : how.isEmpty() ? minion + "s make it" : end(how) + " " + minion + "s make it too";
    }

    /** The kills it takes on average, or 0 when it is got another way. */
    private double killsFor(String id, long many) {
        if (shop(id) != null && many <= NPC_DAILY * 7 || Sources.found(id) != null || Sources.drops(id).isEmpty()) return 0;
        Sources.Drop d = Sources.drops(id).getFirst();
        return d.odds() <= 0 ? 0 : Math.ceil(many / (d.odds() * d.count()));
    }

    private static String dropped(String id, long many) {
        Sources.Drop d = Sources.drops(id).getFirst();
        double kills = d.odds() <= 0 ? 0 : Math.ceil(many / (d.odds() * d.count()));
        return "Dropped by " + drop(d) + (kills > 1 ? ", about " + full(kills) + " kills" : "");
    }

    private static String drop(Sources.Drop d) {
        return d.mob() + (d.area().isEmpty() ? "" : " in " + in(d.area())) + (d.chance().isEmpty() ? "" : ", " + d.chance());
    }

    static String in(String area) {
        return area.equals("Hub") || area.equals("Rift") || area.equals("Crystal Hollows") || area.equals("Dwarven Mines") || area.equals("Crimson Isle")
                || area.equals("Glacite Mineshafts") || area.equals("Deep Caverns") || area.equals("Gold Mine") || area.equals("Dungeon Hub") ? "the " + area : area;
    }

    /** About how many it takes, on average, to see one. */
    private static String kills(Sources.Drop d) {
        double odds = d.odds();
        return odds <= 0 ? "" : odds >= 1 ? d.count() + " every time" : "about " + full(Math.max(1, Math.round(1 / odds))) + (Math.ceil(1 / odds) == 1 ? " kill" : " kills");
    }

    // ── getting an item ──────────────────────────────────────────────────────

    private Answer get(Recipes.Entry e) {
        String id = e.id(), name = e.plain() + (Names.pet(id) ? " pet" : "");
        Answer a = new Answer("How to get " + name + (Names.pet(id) ? " (" + Names.rarity(id) + ")" : ""), id);
        a.depends = true;
        a.waiting = !facts.alone() || bazaar(id) != null;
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
        Cost shop = traded(id) ? null : shop(id);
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
            boolean trade = traded(id);
            if (trade) a.says.add("Fastest: trade a Villager on your island " + part(Sources.trades(id).getFirst().cost()) + " for it.");
            else if (facts.alone()) { }
            else if (Sources.soulbound(id)) a.says.add("It's soulbound, so it can't be bought from other players.");
            else if (looking) a.says.add("Looking up what it sells for…");
            else if (!facts.trouble().isEmpty()) a.says.add("Clover couldn't look up prices: " + facts.trouble() + ".");
            else if (auction(id) == 0 && Sources.anywhere(id) && facts.bazaar(id) == null) a.says.add("Nobody is selling one right now.");
            else if (auction(id) < 0) a.says.add("Clover couldn't look up auctions for it just now.");
            String first = trade ? "You can also " : "Fastest: ";
            if (recipe != null) {
                if (making != null && buyable(id)) a.says.add(first + "buy the parts for about " + coins(making) + " coins and " + verb(recipe) + " it." + needs);
                else a.says.add((looking ? "To make one, get" : first + "get") + " the parts below and " + verb(recipe) + " it." + needs);
                // Other profiles would only buy it, but here it can be the shorter way.
                if (facts.alone() && !drops.isEmpty()) a.says.add("It can drop as well: kill " + killing(drops.getFirst()) + ".");
            } else if (!drops.isEmpty()) a.says.add(first + "kill " + killing(drops.getFirst()) + ".");
            else if (Sources.found(id) != null) a.says.add(Sources.found(id));
            else if (facts.alone() && !trade && !alone(id).isEmpty()) a.says.add(end(alone(id)));
        }
        if (recipe != null && buyable(id) && rest != null && rest > 0 && making != null && rest < making * .995) a.says.add("With what you already have, the parts left cost about " + coins(rest) + ".");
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
                String with = part.equals(Recipes.COINS) || facts.alone() && c != null && c.how() == How.CRAFT ? "" : c == null ? "" : switch (c.how()) {
                    case BAZAAR -> coins(c.coins() * need) + " on the Bazaar";
                    case AUCTION -> coins(c.coins() * need) + " on the Auction House";
                    case SHOP -> coins(c.coins() * need) + " from " + c.where();
                    case CRAFT -> coins(c.coins() * need) + " if you make " + (need == 1 ? "it" : "them");
                };
                boolean twice = c != null && (c.how() == How.SHOP || yourself.matches("(Craft|Forge) it"));
                if (facts.alone() && yourself.matches("(Craft|Forge) it")) yourself = madeOf(part);
                String sub = with.isEmpty() ? yourself : twice || yourself.isEmpty() ? with : with + ". " + yourself;
                if (c == null && got < need && !part.equals(Recipes.COINS)) slowest = part;
                rows.add(new Row(part, Recipes.known(part).plain(), full(got) + "/" + full(need), sub, got >= need ? Tone.GOOD : Tone.PLAIN,
                        part.equals(Recipes.COINS) ? null : new Act("", Kind.ASK, "how to get " + ask(part))));
            }
            if (slowest != null && !facts.waiting() && !facts.alone() && facts.trouble().isEmpty())
                a.says.add("Start with " + Recipes.known(slowest).plain() + ", which can't be bought." + (alone(slowest).isEmpty() ? "" : alone(slowest).matches("(Craft|Forge) it") ? " Click it below to see how it's made." : " " + end(alone(slowest))));
        }
        if (facts.alone() && recipe != null) gathering(a, List.of(id), recipe.materials(1).keySet());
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
            List<Row> rows = a.section(facts.mode() == Mode.STRANDED ? "Villagers trade it" : "Villagers trade it, on Stranded profiles");
            for (Sources.Trade t : Sources.trades(id)) rows.add(Row.of(t.cost().id(), "Give " + part(t.cost()), "", "for " + t.count()));
        }
        Sources.Kat kat = Sources.kat(id);
        if (kat != null) {
            List<Row> rows = a.section("Upgrade it at Kat, " + time(kat.seconds() / 3600.0));
            rows.add(Row.of(kat.from(), "Start with the " + Names.rarity(kat.from()) + " one", "", "").click(new Act("", Kind.ASK, "how to get " + ask(kat.from()))));
            for (Recipes.Part p : kat.items()) rows.add(Row.of(p.id(), Recipes.known(p.id()).plain(), full(facts.have(p.id())) + "/" + full(p.amount()), ""));
            rows.add(Row.of(Recipes.COINS, "Coins", coins(kat.coins()), "Less for a pet with levels"));
        }
        if (Sources.found(id) != null && (recipe != null || buy != null || shop != null)) a.section("Getting it yourself").add(Row.of(null, Sources.found(id), "", ""));
        if (!Sources.anywhere(id)) a.says.add("Clover doesn't know where this one comes from" + (buy == null ? "" : " otherwise") + ". The wiki will.");
        finish(a, e);
        return a;
    }

    static String verb(Recipes.Recipe r) { return r.forge() ? "forge" : "craft"; }

    static String end(String s) { return s.endsWith(".") ? s : s + "."; }

    private static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + ", " + b; }

    private static String killing(Sources.Drop d) {
        String k = kills(d);
        return d.mob() + (d.area().isEmpty() ? "" : " in " + in(d.area())) + (k.isEmpty() ? "" : d.odds() >= 1 ? ", which drops " + k : ". It has a " + d.chance() + " chance, so " + k);
    }

    static String place(String who) {
        Sources.Person p = Sources.PEOPLE.get(who);
        return p == null || p.area().isEmpty() ? "" : " in " + in(p.area());
    }

    private String purse(double cost) {
        long purse = facts.purse();
        return purse <= 0 || cost < 1000 ? "" : purse >= cost ? ", which you have" : ", " + coins(cost - purse) + " more than your purse";
    }

    static String part(Recipes.Part p) { return full(p.amount()) + " " + Recipes.known(p.id()).plain(); }

    static String cost(List<Recipes.Part> parts) {
        List<String> out = new ArrayList<>();
        for (Recipes.Part p : parts) out.add(p.id().equals(Recipes.COINS) ? coins(p.amount()) + " coins" : part(p));
        return String.join(" + ", out);
    }

    /** What to call an item so that asking about it finds the same one. */
    private static String ask(String id) {
        String name = Recipes.known(id).plain();
        return Names.pet(id) ? Names.rarity(id) + " " + name + " pet" : name;
    }

    /** The buttons and small print every answer about an item has. */
    private void finish(Answer a, Recipes.Entry e) {
        String id = e.id();
        if (!Recipes.of(id).isEmpty()) a.acts.add(new Act("Recipe", Kind.RECIPE, id));
        if (Sources.drops(id).stream().anyMatch(d -> d.odds() > 0 && d.odds() < 1)) a.acts.add(new Act("How rare is it?", Kind.ASK, "drop chance of " + ask(id)));
        if (Talismans.is(id)) a.acts.add(new Act("Talisman Guide", Kind.GUIDE, id));
        if (!facts.alone() || bazaar(id) != null) {
            if (facts.bazaar(id) != null) a.acts.add(new Act("Open Bazaar", Kind.COMMAND, "bz " + e.plain()));
            else if (auction(id) > 0) a.acts.add(new Act("Open auctions", Kind.COMMAND, "ahs " + e.plain()));
        }
        a.acts.add(new Act("Wiki", Kind.LINK, Sources.wiki(id)));
        if (usedAuctions) a.acts.add(new Act("Auction prices from SkyCofl", Kind.LINK, "https://sky.coflnet.com"));
        if (facts.alone()) a.notes.add("This is for " + whose() + ", which can't trade with other players, so the Bazaar and Auction House are left out."
                + (facts.mode() == Mode.STRANDED ? " Stranded can't leave its island and Garden either, so what is only found elsewhere is out of reach." : ""));
        else if (usedAuctions || !costs.isEmpty() && facts.trouble().isEmpty() && !facts.waiting()) a.notes.add("Prices are from the last few minutes" + (usedAuctions ? ", and auctions are the cheapest Buy It Now" : "") + ".");
    }

    // ── rare drops ───────────────────────────────────────────────────────────

    private static final Pattern TALISMANS = Pattern.compile("\\b(talismans?|talismens?|talis|accessor(?:y|ies))\\b"),
            RARE = Pattern.compile("\\b(chances?|odds|drop ?rates?|rare|rarest|rarity|rarities|percent(?:age)?|rng|rngesus|rng ?meter|magic find|mf|how many (?:kills|runs|bosses|times)|luck|lucky)\\b"),
            FIND = Pattern.compile(NUM + "\\s*(?:magic find|mf)\\b|\\b(?:magic find|mf)\\s*(?:of|is|=|:|at)?\\s*" + NUM),
            TRIES = Pattern.compile("(?:\\b(?:after|in|for|from|with|of)\\s+)?" + NUM + "\\s*(?:kills?|runs?|bosses|times|tries|slayers?)\\b");
    private static final int MOST_FIND = 500;
    /** What the questions call bosses that go by a name of their own. */
    private static final String[][] BOSSES = {{"(?:zombie|rev|revenant)\\s+slayer|revs?", "Revenant Horror"}, {"(?:spider|tara|tarantula)\\s+slayer|taras?", "Tarantula Broodfather"}, {"(?:wolf|sven)\\s+slayer|svens?", "Sven Packmaster"},
            {"(?:enderman|eman|voidgloom)\\s+slayer|emans?|voidgloom(?!\\s+(?:seraph|radical|maniac|devotee|crazed))", "Voidgloom Seraph"}, {"(?:blaze|inferno|demonlord)\\s+slayer", "Inferno Demonlord"}, {"(?:vampire|vamp|riftstalker)\\s+slayer", "Riftstalker Bloodfiend"}};
    private static final String[] FLOORS = {"Bonzo", "Scarf", "The Professor", "Thorn", "Livid", "Sadan", "Necron"};

    /**
     * What players call a chance like this one. The wiki gives the names with one number each, 20%, 5%, 1%, under 1%
     * and far under 1%, so each takes in what is under the one before it, and the last starts at a tenth of a percent.
     */
    static String rarity(double odds) {
        return odds >= .9999 ? "Guaranteed" : odds > .0501 ? "Occasional" : odds > .0101 ? "Rare" : odds > .0099 ? "Extraordinary" : odds >= .00099 ? "Pray RNGesus" : "RNGesus Incarnate";
    }

    /** 0.075%, without the noise of a long fraction. */
    private static String percent(double odds) {
        double p = odds * 100;
        if (p >= 99.995) return "100%";
        int digits = p >= 10 ? 1 : p >= 1 ? 2 : (int) Math.ceil(-Math.log10(p)) + 2;
        return String.format(Locale.ROOT, "%." + Math.min(digits, 9) + "f", p).replaceAll("0+$", "").replaceAll("\\.$", "") + "%";
    }

    private static String oneIn(double odds) { return "1 in " + (odds > .1 ? trim(1 / odds) : full(1 / odds)); }

    /** Chests at the end of a dungeon or a Kuudra fight, and what is dug up or opened, take no notice of Magic Find. */
    private static boolean chest(Sources.Drop d) { return d.area().equals("The Catacombs") || d.mob().startsWith("Kuudra") || d.mob().endsWith("Gift"); }

    private static String unit(Sources.Drop d) { return d.mob().endsWith("Gift") ? "gifts" : chest(d) ? "runs" : "kills"; }

    /** Answers about chances, or null when that isn't what was asked. */
    private Answer drops() {
        if (!RARE.matcher(low).find() || says("price", "cost", "costs", "worth", "how to get", "how do i get", "how do you get", "recipe", "craft", "sell")) return null;
        Double typed = typed(FIND);
        double find = typed == null ? -1 : Math.min(MOST_FIND, typed);
        String rest = FIND.matcher(low).replaceAll(" ");
        Matcher t = TRIES.matcher(rest);
        double tries = 0;
        if (t.find()) {
            tries = Math.min(1e9, number(t.group(1), t.group(2)));
            rest = t.replaceFirst(" ");
        }
        boolean meter = rest.matches(".*\\brng ?meter\\b.*");
        rest = rest.replaceAll("\\b(drop ?rates?|chances?|odds|rarest|rarity|rarities|percent(age)?|rng ?meter|rngesus|incarnate|pray|magic find|mf|rng|lucky?|kills?|runs?|bosses|times|meter|mean|means|crazy|insane|very|names?|tiers?|different|all|kinds?|system|affect|affects|work|works|increase|more|see|seeing|average|list)\\b", " ");
        // "Rare" is a pet's rarity too.
        if (!rest.matches(".*\\bpets?\\b.*")) rest = rest.replaceAll("\\brare\\b", " ");
        for (String[] b : BOSSES) rest = rest.replaceAll("\\b(?:" + b[0] + ")\\b(?!\\s+(?:sword|minion|flesh|viscera|falchion|silk|web|catalyst|boots|chestplate|helmet|leggings|talisman|ring|relic))", b[1]);
        String boss = "";
        Matcher floor = Pattern.compile("\\b(?:(master mode|master|mm|catacombs)\\s+)?(?:(?:floor\\s*|f)([1-7])|m([1-7])|floor\\s+(i|ii|iii|iv|v|vi|vii))\\b").matcher(rest);
        if (floor.find()) {
            int n = floor.group(4) != null ? List.of("i", "ii", "iii", "iv", "v", "vi", "vii").indexOf(floor.group(4)) : Integer.parseInt(floor.group(2) != null ? floor.group(2) : floor.group(3)) - 1;
            boolean master = floor.group(3) != null || floor.group(1) != null && floor.group(1).startsWith("m") || rest.contains("master mode");
            Sources.Mob m = Sources.MOBS.get(FLOORS[n] + (master ? " (Master Mode)" : ""));
            List<String> left = Names.subject(rest.replace(floor.group(), " ").replace("master mode", " ").replaceAll("\\b(catacombs|dungeons?|floor)\\b", " "));
            if (m != null && left.isEmpty()) return rare(m, find, tries);
            rest = floor.replaceFirst(" ");
            if (m != null) boss = m.name;
        }
        List<String> about = Names.subject(rest);
        if (about.isEmpty()) return says("rarest") || says("rare drops") && !says("what are rare drops") ? rarest() : names(find);
        List<Names.Hit<Recipes.Entry>> items = Names.items(about, Names.words(rest));
        List<Names.Hit<Sources.Mob>> mobs = Names.among(about, Sources.MOBS.values(), m -> m.name);
        mobs.sort((x, y) -> Math.abs(x.score() - y.score()) > .001 ? Double.compare(y.score(), x.score()) : y.what().loot.size() - x.what().loot.size());
        double item = top(items), mob = top(mobs);
        boolean from = says("from") || says("drops") || says("loot");
        if (mob >= SURE && (mob > item || from && mob >= item - .12)) return rare(mobs.getFirst().what(), find, tries);
        if (item < SURE) return null;
        // Of things called the same, the one that drops.
        Recipes.Entry e = items.getFirst().what();
        for (Names.Hit<Recipes.Entry> h : items) if (h.score() > item - .01 && h.what().plain().equals(e.plain()) && !Sources.drops(h.what().id()).isEmpty()) { e = h.what(); break; }
        return chance(e, find, tries, meter, boss);
    }

    private static double lucky(Sources.Drop d, double find) { return chest(d) ? d.odds() : Math.min(1, d.odds() * (1 + Math.max(0, find) / 100)); }

    /** @param boss the one the question named, which comes first */
    private Answer chance(Recipes.Entry e, double find, double tries, boolean meter, String boss) {
        String id = e.id(), name = e.plain() + (Names.pet(id) ? " pet" : "");
        List<Sources.Drop> drops = new ArrayList<>(Sources.drops(id).stream().filter(d -> d.odds() > 0).toList());
        drops.sort((x, y) -> x.mob().equals(boss) != y.mob().equals(boss) ? x.mob().equals(boss) ? -1 : 1 : Double.compare(y.odds(), x.odds()));
        if (drops.isEmpty()) {
            Answer a = get(e);
            List<Sources.Drop> odd = Sources.drops(id);
            String text = !odd.isEmpty() && !odd.getFirst().chance().isEmpty() ? ("It drops from " + drop(odd.getFirst()) + ".").replace(" .", " 0.")
                    : !odd.isEmpty() ? "It drops from " + odd.getFirst().mob() + ", but nobody has worked out the exact chance."
                    : Sources.found(id) != null ? "No mob drops it, so it has no kill chance. Here is where it comes from."
                    : "Clover knows no drop chance for this one, so here is how you get it.";
            a.says.addFirst(text);
            return a;
        }
        Answer a = new Answer("How rare is " + name + "?", id);
        Sources.Drop d = drops.getFirst();
        double base = d.odds(), odds = lucky(d, find);
        a.says.add(base >= .9999 ? d.mob() + " drops it every time." : d.mob() + (d.area().isEmpty() ? "" : " in " + in(d.area())) + " drops it " + percent(base) + " of the time, or " + oneIn(base) + ". That's " + called(base) + ".");
        if (find >= 0 && base < 1) a.says.add(chest(d) ? "Magic Find doesn't change that." : "With " + full(find) + " Magic Find it's " + percent(odds) + ", or " + oneIn(odds) + ".");
        String unit = unit(d);
        if (tries > 0 && odds < 1) a.says.add("Over " + full(tries) + " " + unit + ", the chance of at least one is " + percent(1 - Math.pow(1 - odds, tries)) + ".");
        if (odds < 1) {
            List<Row> rows = a.section("How many " + unit + " it takes" + (find > 0 && !chest(d) ? " with " + full(find) + " Magic Find" : ""));
            rows.add(Row.of(id, "On average", full(Math.ceil(1 / odds)), "One drop for this many " + unit + " over a long time"));
            rows.add(Row.of(id, "For an even chance of one", full(Math.ceil(Math.log(.5) / Math.log1p(-odds))), "Half of all players have one by then"));
            rows.add(Row.of(id, "To be 90% sure of one", full(Math.ceil(Math.log(.1) / Math.log1p(-odds))), "One in ten players is still without"));
        }
        for (Sources.Meter m : Sources.meters(id)) {
            Sources.Drop of = drops.stream().filter(x -> x.mob().equals(m.mob()) || x.mob().startsWith(m.mob() + " ") && !x.mob().endsWith("(Master Mode)")).findFirst().orElse(null);
            if (of == null) continue;
            boolean run = of.area().equals("The Catacombs");
            int tier = of.mob().endsWith(" V") ? 1500 : of.mob().endsWith(" IV") ? 500 : 100;
            List<Row> rows = a.sections.stream().filter(x -> x.heading().equals("RNG meter")).findFirst().map(Answer.Section::rows).orElseGet(() -> a.section("RNG meter"));
            // The Rift's slayer gives far less XP, so its count isn't worked out.
            String many = run ? "About " + full(Math.ceil(m.needs() / 300.0)) + " runs at 300 score" : of.mob().startsWith("Riftstalker") ? "" : "About " + full(Math.ceil(m.needs() / (double) tier)) + " bosses of the tier that drops it most, " + tier + " XP each";
            rows.add(Row.of(id, m.mob(), full(m.needs()) + (run ? " score" : " XP"), many));
            if (meter && rows.size() == 1) a.says.add("Picked on the RNG meter, it's certain after " + full(m.needs()) + (run ? " Dungeon Score." : " Slayer XP."));
        }
        if (base < .9999 && !chest(d) && find < 0) {
            List<Row> rows = a.section("With Magic Find");
            for (int n : new int[]{100, 200, 300}) rows.add(Row.of(null, full(n) + " Magic Find", percent(lucky(d, n)), oneIn(lucky(d, n))).click(new Act("", Kind.ASK, "drop chance of " + ask(id) + " with " + n + " magic find")));
        }
        List<Row> rows = a.section("Who drops it");
        for (Sources.Drop x : drops.subList(0, Math.min(8, drops.size()))) {
            double p = lucky(x, find);
            rows.add(Row.of(null, x.mob() + (x.level() > 0 ? " (level " + x.level() + ")" : ""), percent(p), join(rarity(x.odds()), join(x.area(), p >= 1 ? "" : oneIn(p)))).click(new Act("", Kind.ASK, "rare drops from " + x.mob())));
        }
        if (!a.sections.stream().filter(x -> x.heading().equals("RNG meter")).toList().isEmpty()) a.notes.add("While the meter fills, the drop you picked gets likelier too, up to three times.");
        luck(a, find, chest(d), unit);
        a.acts.add(new Act("How to get it", Kind.ASK, "how to get " + ask(id)));
        a.acts.add(new Act("Rarity names", Kind.ASK, "drop rarities"));
        a.acts.add(new Act("Wiki", Kind.LINK, Sources.wiki(id)));
        return a;
    }

    private static String called(double odds) {
        String r = rarity(odds);
        return switch (r) {
            case "Occasional", "Extraordinary" -> "an " + r.toLowerCase(Locale.ROOT) + " drop";
            case "Rare" -> "a rare drop";
            case "Pray RNGesus" -> "a \"Pray RNGesus\" drop, under 1%";
            default -> "an \"RNGesus Incarnate\" drop, the rarest kind";
        };
    }

    private void luck(Answer a, double find, boolean chest, String unit) {
        if (chest) a.notes.add("Magic Find doesn't change what is in " + (unit.equals("gifts") ? "a gift." : "a reward chest."));
        else if (find < 0) a.notes.add("Chances are before Magic Find. Add yours to the question, like \"with 200 magic find\".");
        else a.notes.add("Magic Find multiplies a chance: 100 of it doubles one. It counts up to " + MOST_FIND + ", and not for dungeon chests.");
        a.notes.add("Every " + unit.substring(0, unit.length() - 1) + " is a fresh roll, so a dry streak doesn't make the next one likelier, unless a meter is filling.");
    }

    /** What a mob drops 5% of the time or less, which is what the game calls out in chat. */
    private Answer rare(Sources.Mob m, double find, double tries) {
        List<Sources.Drop> loot = new ArrayList<>();
        Map<Sources.Drop, String> of = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (Sources.Loot l : m.loot) {
            Sources.Drop d = new Sources.Drop(m.name, l.count(), l.chance(), m.area, m.level);
            if (d.odds() <= 0 || d.odds() > .0501 || !seen.add(l.id())) continue;
            // Two can be alike in all but the item.
            loot.add(d = new Sources.Drop(m.name + "\0" + l.id(), l.count(), l.chance(), m.area, m.level));
            of.put(d, l.id());
        }
        if (loot.isEmpty()) {
            Answer a = mob(m);
            a.says.addFirst("Nothing it drops is rarer than 5%.");
            return a;
        }
        loot.sort((x, y) -> Double.compare(x.odds(), y.odds()));
        Answer a = new Answer("Rare drops from " + m.name, of.get(loot.getFirst()));
        boolean chest = chest(new Sources.Drop(m.name, 1, "", m.area, m.level));
        String unit = unit(new Sources.Drop(m.name, 1, "", m.area, m.level));
        Sources.Drop first = loot.getFirst();
        a.says.add("The rarest is " + Recipes.known(of.get(first)).plain() + " at " + percent(first.odds()) + ", or " + oneIn(first.odds()) + ". That's " + called(first.odds()) + ".");
        double none = 1;
        for (Sources.Drop d : loot) none *= 1 - (chest ? d.odds() : Math.min(1, d.odds() * (1 + Math.max(0, find) / 100)));
        a.says.add("Any one of these " + loot.size() + " comes about once in " + full(Math.max(1, 1 / (1 - none))) + " " + unit + (find > 0 && !chest ? " with " + full(find) + " Magic Find." : "."));
        List<Row> rows = a.section("Rarest first" + (find > 0 && !chest ? ", with " + full(find) + " Magic Find" : ""));
        for (Sources.Drop d : loot) {
            double p = chest ? d.odds() : Math.min(1, d.odds() * (1 + Math.max(0, find) / 100));
            rows.add(Row.of(of.get(d), Recipes.known(of.get(d)).plain() + (d.count() > 1 ? " x" + full(d.count()) : ""), percent(p),
                    rarity(d.odds()) + ", " + oneIn(p) + (tries > 0 ? ", " + percent(1 - Math.pow(1 - p, tries)) + " over " + full(tries) + " " + unit : "")).click(new Act("", Kind.ASK, "drop chance of " + ask(of.get(d)))));
        }
        luck(a, find, chest, unit);
        a.acts.add(new Act("Everything it drops", Kind.ASK, "what does " + m.name + " drop"));
        a.acts.add(new Act("Rarity names", Kind.ASK, "drop rarities"));
        a.acts.add(new Act("Wiki", Kind.LINK, search(m.name.replace(" (Master Mode)", ""))));
        return a;
    }

    /** The rarest drops there are, dyes apart, since every mob has one of those at a chance next to nothing. */
    private Answer rarest() {
        Map<String, Sources.Drop> best = new HashMap<>();
        for (Sources.Mob m : Sources.MOBS.values()) for (Sources.Loot l : m.loot) {
            Sources.Drop d = new Sources.Drop(m.name, l.count(), l.chance(), m.area, m.level);
            if (d.odds() > 0 && !l.id().startsWith("DYE_")) best.merge(l.id(), d, (x, y) -> x.odds() >= y.odds() ? x : y);
        }
        List<Map.Entry<String, Sources.Drop>> all = new ArrayList<>(best.entrySet());
        all.sort((x, y) -> Double.compare(x.getValue().odds(), y.getValue().odds()));
        Answer a = new Answer("The rarest drops in SkyBlock", all.getFirst().getKey());
        a.says.add("The rarest one Clover knows is " + Recipes.known(all.getFirst().getKey()).plain() + ", " + oneIn(all.getFirst().getValue().odds()) + " from " + all.getFirst().getValue().mob() + ".");
        List<Row> rows = a.section("At their best chance");
        for (Map.Entry<String, Sources.Drop> e : all.subList(0, Math.min(30, all.size())))
            rows.add(Row.of(e.getKey(), Recipes.known(e.getKey()).plain(), percent(e.getValue().odds()), rarity(e.getValue().odds()) + ", " + oneIn(e.getValue().odds()) + " from " + e.getValue().mob())
                    .click(new Act("", Kind.ASK, "drop chance of " + ask(e.getKey()))));
        a.notes.add("Dyes are left out, as nearly every one is rarer than all of these. Ask about one by name for its chance.");
        a.acts.add(new Act("Rarity names", Kind.ASK, "drop rarities"));
        return a;
    }

    private Answer names(double find) {
        Answer a = new Answer("How rare drops are named", "RECOMBOBULATOR_3000");
        a.says.add("Each drop has a chance, and the names below say how small it is. The game calls out a drop in chat when its chance is 5% or less.");
        a.says.add("Magic Find multiplies the chance, so 100 of it doubles it and 200 triples it" + (find > 0 ? ". With " + full(find) + ", a 1% drop becomes " + percent(Math.min(1, .01 * (1 + find / 100))) + "." : "."));
        List<Row> rows = a.section("From common to rarest");
        rows.add(Row.of("REVENANT_FLESH", "Guaranteed", "100%", "Every kill").click(new Act("", Kind.ASK, "drop chance of revenant flesh")));
        rows.add(Row.of("FOUL_FLESH", "Occasional", "around 20%", "Such as Foul Flesh, at 10%").click(new Act("", Kind.ASK, "drop chance of foul flesh")));
        rows.add(Row.of("NULL_ATOM", "Rare", "around 5%", "Such as Null Atom, at 5%").click(new Act("", Kind.ASK, "drop chance of null atom")));
        rows.add(Row.of("HAZMAT_ENDERMAN", "Extraordinary", "around 1%", "Such as Hazmat Enderman, at 1%").click(new Act("", Kind.ASK, "drop chance of hazmat enderman")));
        rows.add(Row.of("BEHEADED_HORROR", "Pray RNGesus", "under 1%", "Such as Beheaded Horror, at 0.1%").click(new Act("", Kind.ASK, "drop chance of beheaded horror")));
        rows.add(Row.of("JUDGEMENT_CORE", "RNGesus Incarnate", "far under 1%", "Such as Judgement Core, at 0.075%").click(new Act("", Kind.ASK, "drop chance of judgement core")));
        a.notes.add("An item's own rarity, like epic or legendary, is something else. It says how good the item is, not how often it drops.");
        a.notes.add("Where one name ends and the next begins isn't written down exactly, so Clover goes by the nearest.");
        a.acts.add(new Act("The rarest drops", Kind.ASK, "rarest drops"));
        a.acts.add(new Act("Wiki", Kind.LINK, WIKI + "w/Drop_Chance"));
        return a;
    }

    // ── talismans ────────────────────────────────────────────────────────────

    private Answer talismans() {
        Talismans.Guide g = Talismans.guide(facts, Market.all(), Market.listing(), TalismanBag.owned());
        Answer a = new Answer("The easiest talismans to get", "SPEED_TALISMAN");
        a.waiting = a.depends = true;
        boolean value = says("value", "cheapest", "best");
        List<Talismans.Step> steps = new ArrayList<>(g.missing());
        if (value) steps.sort((x, y) -> Double.compare(x.value(), y.value()));
        steps = steps.subList(0, Math.min(15, steps.size()));
        if (steps.isEmpty()) a.says.add("You have every talisman there is.");
        else {
            int gain = steps.stream().mapToInt(Talismans.Step::gain).sum();
            a.says.add("Start with " + Recipes.known(steps.getFirst().id()).plain() + ". " + end(g.brief(steps.getFirst())) + (steps.size() < 2 ? "" : " These " + steps.size() + " add " + gain + " Accessory Power together."));
        }
        if (!TalismanBag.seen()) a.says.add("Open your Accessory Bag once, and the ones you have are left out.");
        List<Row> rows = a.section(value ? "Most power for the least" : "Easiest first");
        for (Talismans.Step s : steps) rows.add(Row.of(s.id(), Recipes.known(s.id()).plain(), "+" + s.gain(), s.price() + ". " + g.brief(s)).click(new Act("", Kind.GUIDE, s.id())));
        a.acts.add(new Act("Open the Talisman Guide", Kind.GUIDE, ""));
        a.notes.add("This is for " + whose() + (facts.alone() ? ", which can't trade with other players, so it goes by getting them yourself." : ", with today's cheapest prices.") + " Times are rough guesses.");
        return a;
    }

    // ── the other questions ──────────────────────────────────────────────────

    private Answer price(Recipes.Entry e) {
        Answer a = new Answer("What " + e.plain() + " costs", e.id());
        a.waiting = a.depends = true;
        Facts.Bazaar b = bazaar(e.id());
        List<Row> rows = a.section("Prices");
        long amount = 1;
        Matcher m = NUMBER.matcher(low);
        // "How much are 64 Enchanted Diamond", but not the number in an item's own name.
        if (m.find() && Names.words(e.plain()).stream().noneMatch(w -> w.equals(m.group(1)))) amount = Math.max(1, (long) number(m.group(1), m.group(2)));
        String of = amount == 1 ? "One" : full(amount);
        if (b != null) {
            a.says.add(of + " costs about " + coins(b.buy() * amount) + " coins on the Bazaar" + (facts.alone() ? "." : ", and sells for " + coins(b.sell() * amount) + "."));
            rows.add(Row.of(e.id(), "Buy at once", coins(b.buy() * amount), ""));
            if (!facts.alone()) {
                rows.add(Row.of(e.id(), "Buy order", coins(b.sell() * amount), "Cheaper, but you wait for it"));
                rows.add(Row.of(e.id(), "Sell at once", coins(b.sell() * amount), "Before the 1.25% tax"));
                rows.add(Row.of(e.id(), "Sell offer", coins(b.offer() * amount), "Before the 1.25% tax"));
            }
        } else {
            double bin = auction(e.id());
            if (bin > 0) {
                a.says.add("The cheapest one on the Auction House is " + coins(bin) + " coins.");
                rows.add(Row.of(e.id(), "Cheapest Buy It Now", coins(bin), ""));
            } else if (Sources.soulbound(e.id()) && !facts.alone()) a.says.add("It's soulbound, so it isn't sold between players.");
            else if (cut(e.id())) a.says.add("You can't buy it from other players on " + whose() + "." + (alone(e.id()).isEmpty() ? "" : alone(e.id()).matches("(Craft|Forge) it") ? " You have to make it yourself." : " " + end(alone(e.id()))));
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
        if (made != null && buyable(e.id())) rows.add(Row.of(e.id(), "Making it", coins(made * amount), "Buying all the parts"));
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
        a.depends = true;
        a.waiting = !facts.alone();
        List<Row> rows = a.section("Pieces");
        double buy = 0, make = 0;
        for (Recipes.Entry e : pieces) {
            Cost b = market(e.id()), s = shop(e.id());
            if (s != null && (b == null || s.coins() < b.coins())) b = s;
            Double made = null;
            for (Recipes.Recipe r : Recipes.of(e.id())) {
                Double x = facts.alone() ? null : making(r, 1);
                if (x != null && (made == null || x < made)) made = x;
            }
            buy = b == null || buy < 0 ? -1 : buy + b.coins();
            make = made == null || make < 0 ? -1 : make + made;
            List<Sources.Drop> d = Sources.drops(e.id());
            String how = made != null ? coins(made) + " to craft" : !Recipes.of(e.id()).isEmpty() ? "Can be crafted" : !d.isEmpty() ? "Dropped by " + drop(d.getFirst()) : alone(e.id());
            rows.add(Row.of(e.id(), e.plain(), facts.have(e.id()) > 0 ? "Have it" : b == null ? "" : coins(b.coins()), how).click(new Act("", Kind.ASK, "how to get " + e.plain())));
        }
        if (buy > 0) a.says.add("Fastest: buy all " + pieces.size() + " pieces for about " + coins(buy) + " coins" + purse(buy) + ".");
        else if (facts.waiting() && !facts.alone()) a.says.add("Looking up today's prices…");
        if (make > 0 && (buy <= 0 || make < buy * .97)) a.says.add((buy > 0 ? "Cheapest: craft" : "Fastest: buy the parts and craft") + " them for about " + coins(make) + (buy > 0 ? ", which saves " + coins(buy - make) + "." : "."));
        else if (make > 0) a.says.add("Crafting them costs about " + coins(make) + ", so buying is also the cheapest.");
        if (facts.alone()) {
            List<String> made = pieces.stream().map(Recipes.Entry::id).filter(id -> !Recipes.of(id).isEmpty()).toList();
            if (made.size() == pieces.size() && a.says.isEmpty()) a.says.add("Fastest: gather what's below and craft all " + made.size() + " pieces.");
            if (!made.isEmpty()) gathering(a, made, Set.of());
            a.notes.add("This is for " + whose() + ", which can't trade with other players, so the Bazaar and Auction House are left out.");
        }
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
            rows.add(Row.of(l.id(), Recipes.known(l.id()).plain() + (l.count() > 1 ? " x" + full(l.count()) : ""), l.chance(), o > 0 && o < 1 ? rarity(o) + ", about " + full(Math.ceil(1 / o)) + " kills" : "")
                    .click(new Act("", Kind.ASK, "how to get " + ask(l.id()))));
        }
        a.notes.add("Kills are the average before Magic Find.");
        if (best.values().stream().anyMatch(l -> odds(l) > 0 && odds(l) <= .0501)) a.acts.add(new Act("Rare drops only", Kind.ASK, "rare drops from " + m.name));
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
        a.says.add("It answers how to get items, what they cost, who drops or sells them, how rare a drop is, the easiest talismans, and what farming makes. For anything else, look it up on the wiki.");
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
