package com.clover.ask;

import com.clover.craft.Recipes;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/** Finds what a question is about, by the names of things, forgiving plurals, nicknames and small typos. */
final class Names {

    /** Something with a name, and how well the question matches it, from 0 to 1. */
    record Hit<T>(T what, double score) { }

    /** Words that say nothing about which thing is meant. */
    private static final Set<String> FILLER = new HashSet<>(List.of(("a an the of i me my we you your it its is are was be do does did can could should would will how what whats where wheres which who when why "
            + "to for in on at from with using and or if get getting got obtain obtaining acquire buy buying sell selling find finding found make making made craft crafting crafted farm farming "
            + "fast fastest faster quick quickest quickly best easy easiest easily way ways method possible cheap cheapest as so much many cost costs price prices worth value money coins coin "
            + "recipe recipes drop drops dropped dropping located location please tell show need needed needs use used uses using one some any there here right now currently have take takes "
            + "long hour hours an per ingame skyblock hypixel solo early late game player id like want u ur gonna go about than that this lowest bin current sold sells"
            + " cheaper better more less then still really actually worth it does craftable per give gives kill killing mob mobs boss item items npc rate rates chance chances loot unlock unlocking").split(" ")));

    /** Little words inside names, which nobody has to type. */
    private static final Set<String> SMALL = Set.of("the", "of", "a", "an", "pet", "book", "and", "to", "in", "on", "with", "for");

    private static final Map<String, String> CALLED = new HashMap<>();

    static {
        String[] all = {"hype", "hyperion", "hyp", "hyperion", "term", "terminator", "aote", "aspect of the end", "aotv", "aspect of the void", "aotd", "aspect of the dragons",
                "aots", "axe of the shredded", "juju", "juju shortbow", "jbow", "juju shortbow", "gdrag", "golden dragon", "edrag", "ender dragon", "valk", "valkyrie", "recomb", "recombobulator 3000",
                "recombobulator", "recombobulator 3000", "hpb", "hot potato book", "fpb", "fuming potato book", "sa", "shadow assassin", "icespray", "ice spray wand", "midas", "midas sword",
                "claymore", "dark claymore", "bonem", "bonemerang", "scyla", "scylla", "astrea", "astraea", "eman", "enderman", "dctr", "divans drill", "daed", "daedalus blade",
                "gyro", "gyrokinetic wand", "sup", "superior dragon", "goldor", "goldors", "necron", "necrons", "storm", "storms", "maxor", "maxors", "rag", "ragnarock", "rev", "revenant",
                "tara", "tarantula", "booster", "booster cookie", "gcookie", "booster cookie", "ench", "enchanted", "helm", "helmet", "chest", "chestplate", "legs", "leggings", "pants", "leggings", "netherwart", "nether wart",
                "sugarcane", "sugar cane", "endstone", "end stone", "cobble", "cobblestone", "eob", "enchanted eye of ender"};
        for (int i = 0; i < all.length; i += 2) CALLED.put(all[i], all[i + 1]);
    }

    private static final Set<String> KINDS = Set.of("book", "potion", "shard", "rune");

    static final List<String> RARITIES = List.of("common", "uncommon", "rare", "epic", "legendary", "mythic");

    private record Item(Recipes.Entry entry, List<String> words) { }

    private static List<Item> items;

    private Names() {
    }

    /** Lower case words with the punctuation gone: "Necron's Handle" is "necrons handle". Roman numerals become numbers. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (String w : text.toLowerCase(Locale.ROOT).replaceAll("['’]", "").replaceAll("[^\\p{L}\\p{N}]+", " ").trim().split(" ")) {
            if (w.isEmpty()) continue;
            int n = out.isEmpty() ? 0 : List.of("ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x").indexOf(w) + 2;
            out.add(n >= 2 ? "" + n : w);
        }
        // "I" is the first of something at the end of a name, and before what kind of thing it is.
        for (int i = 1; i < out.size(); i++)
            if (out.get(i).equals("i") && (i == out.size() - 1 || i == out.size() - 2 && KINDS.contains(out.get(i + 1)))) out.set(i, "1");
        return out;
    }

    /** The words of a question that name something. */
    static List<String> subject(String question) {
        List<String> all = words(question), out = new ArrayList<>();
        for (String w : all) if (!FILLER.contains(w)) out.add(w);
        return out;
    }

    private static List<Item> items() {
        if (items == null) {
            Sources.load();
            List<Item> list = new ArrayList<>();
            for (Recipes.Entry e : Recipes.all()) {
                List<String> words = words(e.plain());
                // A pet is only its animal's name, so the word tells it from an item called the same.
                if (pet(e.id())) words.add("pet");
                if (!words.isEmpty()) list.add(new Item(e, words));
            }
            items = list;
        }
        return items;
    }

    /** A pet's rarity, from the number its id ends with. */
    static String rarity(String id) {
        int n = id.charAt(id.length() - 1) - '0';
        return n >= 0 && n < RARITIES.size() ? RARITIES.get(n) : "special";
    }

    static boolean pet(String id) { return Sources.pet(id); }

    /** The same words with nicknames written out. */
    private static List<String> named(List<String> subject) {
        List<String> out = new ArrayList<>();
        for (String w : subject) out.addAll(words(CALLED.getOrDefault(w, w)));
        return out;
    }

    static List<Hit<Recipes.Entry>> items(List<String> subject) { return items(subject, subject); }

    /** {@code question} is every word of it, and {@code subject} those that name something. */
    static List<Hit<Recipes.Entry>> items(List<String> subject, List<String> question) {
        if (subject.isEmpty()) return List.of();
        String rarity = null;
        List<String> want = new ArrayList<>(subject), named = named(subject);
        String all = " " + String.join(" ", question) + " ";
        for (String w : subject) if (RARITIES.contains(w)) rarity = w;
        List<Hit<Recipes.Entry>> out = new ArrayList<>();
        for (Item i : items()) {
            double s = Math.max(score(want, i.words()), score(named, i.words()));
            // Its whole name, even when some of it is a word that usually says nothing, like "Chance".
            if (i.words().size() > 1 && all.contains(" " + String.join(" ", i.words()) + " ") && i.words().containsAll(subject)) s = Math.max(s, .999);
            boolean pet = pet(i.entry().id());
            if (rarity != null && pet) {
                List<String> rest = want.stream().filter(w -> !RARITIES.contains(w)).toList();
                if (i.entry().id().endsWith(";" + RARITIES.indexOf(rarity))) s = Math.max(s, score(rest, i.words()) + .02);
                // An animal without that rarity is still the animal that was asked for.
                else s = Math.max(s, score(rest, i.words()) - .02);
            }
            if (s < .4) continue;
            // Between things called the same: one that can be got, then a pet's best rarity or a book's first level.
            if (Sources.anywhere(i.entry().id())) s += .004;
            int semi = i.entry().id().indexOf(';');
            if (semi > 0 && i.entry().id().substring(semi + 1).matches("\\d+")) {
                int n = Integer.parseInt(i.entry().id().substring(semi + 1));
                s += pet ? n * .0005 : -n * .0005;
            }
            if (pet && !want.contains("pet")) s -= .003;
            out.add(new Hit<>(i.entry(), s));
        }
        out.sort(Comparator.comparingDouble((Hit<Recipes.Entry> h) -> -h.score()).thenComparingInt(h -> h.what().id().length()).thenComparing(h -> h.what().id()));
        return out;
    }

    static <T> List<Hit<T>> among(List<String> subject, Collection<T> of, Function<T, String> name) {
        List<Hit<T>> out = new ArrayList<>();
        if (subject.isEmpty()) return out;
        List<String> named = named(subject);
        for (T t : of) {
            List<String> words = words(name.apply(t));
            double s = Math.max(score(subject, words), score(named, words));
            if (s >= .4) out.add(new Hit<>(t, s));
        }
        out.sort(Comparator.comparingDouble(h -> -h.score()));
        return out;
    }

    /** Mostly how much of what was typed is in the name, then how much of the name was typed. */
    static double score(List<String> typed, List<String> name) {
        double typedAll = 0, typedHit = 0, nameAll = 0, nameHit = 0;
        for (String n : name) nameAll += weight(n);
        boolean[] used = new boolean[name.size()];
        int last = -1;
        double order = 0;
        for (String t : typed) {
            double w = weight(t), best = 0;
            int at = -1;
            typedAll += w;
            for (int i = 0; i < name.size(); i++) {
                if (used[i]) continue;
                double s = same(t, name.get(i));
                if (s > best) { best = s; at = i; }
            }
            if (at < 0) continue;
            used[at] = true;
            typedHit += w * best;
            nameHit += weight(name.get(at)) * best;
            if (at < last) order += .01;
            last = at;
        }
        return typedAll == 0 || nameAll == 0 ? 0 : .68 * typedHit / typedAll + .32 * nameHit / nameAll - order;
    }

    private static double weight(String word) {
        return SMALL.contains(word) ? .6 : Character.isDigit(word.charAt(0)) ? 2.5 : 2 + Math.min(word.length(), 8) * .5;
    }

    /** How alike two words are: 1 the same, less for a plural, a word cut short or a typo, and 0 for different words. */
    private static double same(String a, String b) {
        if (a.equals(b)) return 1;
        if (Character.isDigit(a.charAt(0)) || Character.isDigit(b.charAt(0))) return 0;
        if (single(a).equals(single(b))) return .985;
        if (a.length() >= 3 && b.startsWith(a)) return .8 + .15 * a.length() / b.length();
        int most = Math.min(a.length(), b.length());
        int allowed = most >= 8 ? 2 : most >= 4 ? 1 : 0;
        // Cut short and misspelt: "syth" for scythe.
        if (a.length() >= 4 && b.length() > a.length() && distance(a, b.substring(0, Math.min(b.length(), a.length() + 1))) <= 1) return .74;
        if (allowed == 0 || Math.abs(a.length() - b.length()) > allowed) return 0;
        int d = distance(a, b);
        return d <= allowed ? .93 - .06 * d : 0;
    }

    private static String single(String w) {
        if (w.length() > 4 && w.endsWith("ies")) return w.substring(0, w.length() - 3) + "y";
        if (w.length() > 4 && (w.endsWith("oes") || w.endsWith("xes") || w.endsWith("ches") || w.endsWith("shes"))) return w.substring(0, w.length() - 2);
        return w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w;
    }

    /** How many letters to change, add, drop or swap to turn one into the other. */
    private static int distance(String a, String b) {
        int[][] d = new int[a.length() + 1][b.length() + 1];
        for (int i = 0; i <= a.length(); i++) for (int j = 0; j <= b.length(); j++) {
            if (i == 0 || j == 0) { d[i][j] = i + j; continue; }
            d[i][j] = Math.min(Math.min(d[i - 1][j], d[i][j - 1]) + 1, d[i - 1][j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) d[i][j] = Math.min(d[i][j], d[i - 2][j - 2] + 1);
        }
        return d[a.length()][b.length()];
    }
}
