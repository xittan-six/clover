package com.clover.ask;

import com.clover.ask.Answer.Act;
import com.clover.ask.Answer.Kind;
import com.clover.ask.Answer.Row;
import com.clover.ask.Answer.Tone;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * What the Hypixel SkyBlock Wiki says, put into the answers.
 *
 * Its pages are read when they're asked about, one or two requests to a question, and kept until the
 * game closes. That way an answer is as new as the wiki is, and nothing of it is copied into Clover.
 */
public final class Wiki {
    private static final String API = Ask.WIKI + "api.php?format=json&formatversion=2&";
    private static final int BIGGEST = 6 << 20;
    private static final long KEEP = 30 * 60_000, AGAIN = 20_000;

    private Wiki() {
    }

    // ── looking up ───────────────────────────────────────────────────────────

    private static final ExecutorService LOOKUPS = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Clover wiki");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).executor(LOOKUPS).build();

    /** Something asked of the wiki: what came, or null while it is on its way or when {@code failed}. */
    private record Got<T>(T what, boolean failed, long at) {
        boolean old() { return System.currentTimeMillis() - at > (failed ? AGAIN : KEEP); }
    }

    /** A page of {@link #NONE} is one the wiki doesn't have. */
    private static final WikiPage NONE = WikiPage.read("", "");
    private static final Map<String, Got<WikiPage>> PAGES = kept();
    private static final Map<String, Got<Found>> SEARCHES = kept();
    private static final Set<String> ASKING = ConcurrentHashMap.newKeySet();

    /** The page a question is about with the heading it means, or null, and the next best ones. */
    record Found(String page, String heading, List<String> others) { }

    private static <T> Map<String, Got<T>> kept() {
        return Collections.synchronizedMap(new LinkedHashMap<>(16, .75f, true) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, Got<T>> e) { return size() > 40; }
        });
    }

    private interface Work<T> { T run() throws Exception; }

    private static <T> Got<T> get(Map<String, Got<T>> kept, String key, Work<T> work) {
        Got<T> known = kept.get(key);
        if (known != null && !known.old()) return known;
        String what = (kept == (Object) PAGES ? "page " : "search ") + key;
        if (ASKING.add(what)) LOOKUPS.execute(() -> {
            Got<T> got;
            try {
                got = new Got<>(work.run(), false, System.currentTimeMillis());
            } catch (Exception e) {
                got = new Got<>(null, true, System.currentTimeMillis());
            }
            kept.put(key, got);
            ASKING.remove(what);
            Market.arrived();
        });
        // A page read a while ago is better than none while it is read again.
        return known != null && !known.failed() ? known : null;
    }

    private static JsonObject fetch(String query) throws Exception {
        HttpResponse<InputStream> r = HTTP.send(HttpRequest.newBuilder(URI.create(API + query)).timeout(Duration.ofSeconds(20))
                .header("User-Agent", "Clover (Minecraft mod; github.com/xittan-six/clover)").header("Accept-Encoding", "gzip").GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream raw = r.body()) {
            if (r.statusCode() != 200) throw new IllegalStateException("status " + r.statusCode());
            InputStream in = r.headers().firstValue("Content-Encoding").orElse("").equals("gzip") ? new GZIPInputStream(raw) : raw;
            byte[] all = in.readNBytes(BIGGEST + 1);
            if (all.length > BIGGEST) throw new IllegalStateException("too big");
            return JsonParser.parseString(new String(all, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Got<WikiPage> page(String title) {
        return get(PAGES, title.replace('_', ' '), () -> {
            JsonObject o = fetch("action=parse&prop=text&redirects=1&disableeditsection=1&disabletoc=1&page=" + Ask.encode(title));
            if (!o.has("parse")) return NONE;
            JsonObject parse = o.getAsJsonObject("parse");
            return WikiPage.read(parse.get("title").getAsString(), parse.get("text").getAsString());
        });
    }

    private static Got<Found> search(String question) {
        List<String> words = words(question);
        return get(SEARCHES, String.join(" ", words), () -> {
            List<String> named = titles(words);
            if (named.isEmpty()) return new Found(null, null, List.of());
            String about = String.join(" ", words.stream().filter(w -> !LITTLE.contains(w.toLowerCase(Locale.ROOT))).toList());
            return pick(named, fetch("action=query&redirects=1&titles=" + Ask.encode(String.join("|", named))
                    + "&list=search&srlimit=8&srprop=&srsearch=" + Ask.encode(about + " -intitle:Changelog")).getAsJsonObject("query"));
        });
    }

    // ── what a question is about ─────────────────────────────────────────────

    /** Words that no page is named by, though they can stand inside a name. */
    private static final Set<String> LITTLE = new HashSet<>(List.of(("a an the of to in on at for from with and or if is are was be do does did can could should would will i me my we you your it its this that there "
            + "how what whats where wheres when whens which who why get got getting work works working explain tell about mean means use used using need needed make makes made best good better fast fastest way ways much many "
            + "any some all please game hypixel skyblock wiki guide help know want start started doing done most more long take takes happens happen every time have has not dont im new player players easiest easy quickest quick "
            + "go going between difference vs give gives unlocked reach").split(" ")));
    /** Words that end some names, like Magic Find, and mean nothing on their own here. */
    private static final Set<String> LOOSE = new HashSet<>(List.of("beat kill find buy sell cost drop drops unlock level levels leveling event time chance contest boss mob item quest armor set pet".split(" ")));

    /** Only these say that something is to be explained rather than got or priced. */
    private static final Pattern EXPLAIN = Pattern.compile("^(?:can you |please )?(?:explain|tell me about|how (?:do|does|did|is|are|many|long|often)\\b|what(?:'?s| is| are| does| do| happens)\\b|when\\b|why\\b|how to (?:beat|kill|level|unlock|use|start|do|solve|enter|reach|join|summon|spawn)\\b|how can i (?:beat|kill|level|unlock|use|start|do|solve|enter|reach|join|summon|spawn)\\b|which\\b|is\\b|are\\b|can\\b|does\\b|do\\b)");
    /** What Clover answers itself, however the question begins. */
    private static final Pattern OWN = Pattern.compile("\\b(?:get|obtain|craft|recipe|price|cost|costs|worth|drop chance|drops?|lowest bin|per hour|an hour|money|coins|sell|buy|rare|rarity|used for|easiest)\\b");
    private static final Pattern READ = Pattern.compile("^(?:the )?(?:hypixel |skyblock )*wiki(?: page)?(?: for| on| about)?\\s+(.+?)(?:\\s+>\\s+(.+))?$", Pattern.CASE_INSENSITIVE);

    static List<String> words(String question) {
        List<String> out = new ArrayList<>();
        for (String w : question.replace('’', '\'').replaceAll("[^\\p{L}\\p{N}' -]+", " ").trim().split("\\s+")) if (!w.isBlank() && out.size() < 24) out.add(w);
        return out;
    }

    /** Every run of words that could be the name of a page, the longest first, written the ways the wiki may. */
    static List<String> titles(List<String> words) {
        Set<String> out = new LinkedHashSet<>();
        for (int n = Math.min(5, words.size()); n > 0; n--) for (int i = 0; i + n <= words.size() && out.size() < 48; i++) {
            List<String> run = words.subList(i, i + n);
            if (LITTLE.contains(run.getFirst().toLowerCase(Locale.ROOT)) || LITTLE.contains(run.getLast().toLowerCase(Locale.ROOT))) continue;
            if (n == 1 && LOOSE.contains(run.getFirst().toLowerCase(Locale.ROOT))) continue;
            StringBuilder title = new StringBuilder();
            for (String w : run) {
                String l = w.toLowerCase(Locale.ROOT);
                if (!title.isEmpty()) title.append(' ');
                // Letters and numbers in capitals are a short name or a Roman numeral.
                title.append(!title.isEmpty() && Set.of("of", "the", "and", "in", "to", "a", "for", "on").contains(l) ? l : w.length() > 1 && w.equals(w.toUpperCase(Locale.ROOT)) ? w : up(l));
            }
            String t = title.toString();
            out.add(t);
            if (n == 1 && t.length() <= 4) out.add(t.toUpperCase(Locale.ROOT));
            if (t.endsWith("s") && !t.endsWith("ss")) out.add(t.substring(0, t.length() - 1));
            else if (n < 3) out.add(t + "s");
        }
        return new ArrayList<>(out).subList(0, Math.min(48, out.size()));
    }

    private static String up(String w) { return w.isEmpty() ? w : w.substring(0, 1).toUpperCase(Locale.ROOT) + w.substring(1); }

    /** The longest run that is a page, helped along by what the wiki's own search puts first. */
    static Found pick(List<String> named, JsonObject query) {
        Map<String, String> to = new HashMap<>(), heading = new HashMap<>();
        for (String step : List.of("normalized", "redirects")) if (query.has(step)) for (JsonElement e : query.getAsJsonArray(step)) {
            JsonObject o = e.getAsJsonObject();
            to.put(o.get("from").getAsString(), o.get("to").getAsString());
            if (o.has("tofragment")) heading.put(o.get("from").getAsString(), o.get("tofragment").getAsString().replace('_', ' '));
        }
        Set<String> there = new HashSet<>();
        if (query.has("pages")) for (JsonElement e : query.getAsJsonArray("pages")) if (!e.getAsJsonObject().has("missing")) there.add(e.getAsJsonObject().get("title").getAsString());
        List<String> hits = new ArrayList<>();
        if (query.has("search")) for (JsonElement e : query.getAsJsonArray("search")) hits.add(e.getAsJsonObject().get("title").getAsString());
        hits.removeIf(h -> h.endsWith("(disambiguation)"));
        String best = null, part = null;
        double most = 0;
        for (String n : named) {
            String at = n, h = heading.get(n);
            for (int i = 0; i < 3 && to.containsKey(at); i++) {
                at = to.get(at);
                if (h == null) h = heading.get(at);
            }
            if (!there.contains(at) || at.startsWith("Changelog") || at.endsWith("(disambiguation)")) continue;
            int hit = hits.indexOf(at);
            double score = n.split(" ").length * 2 + (hit < 0 ? 0 : 2 - hit * .2) + n.length() / 40.0;
            if (score <= most) continue;
            most = score;
            best = at;
            part = h;
        }
        if (best == null && !hits.isEmpty()) best = hits.getFirst();
        hits.remove(best);
        return new Found(best, part, List.copyOf(hits.subList(0, Math.min(5, hits.size()))));
    }

    // ── answering ────────────────────────────────────────────────────────────

    /** Clover's own answer with what the wiki adds to it, or the wiki's when Clover has none. */
    public static Answer answer(String question, Facts facts) {
        Matcher read = READ.matcher(question.trim());
        if (AskClover.wiki() && read.matches()) return whole(read.group(1), read.group(2));
        Answer a = Ask.answer(question, facts);
        if (!AskClover.wiki()) return a;
        String low = question.trim().toLowerCase(Locale.ROOT).replace('’', '\'');
        boolean explain = EXPLAIN.matcher(low).find() && !OWN.matcher(low).find();
        String link = linked(a);
        if (a.found && link == null) return a;
        if (a.found && !explain) return add(a, question, page(link), null, false);

        Got<Found> found = search(question);
        if (found == null) {
            a.reading = true;
            return a;
        }
        if (found.failed()) return failed(a);
        if (found.what().page() == null) return a;
        Got<WikiPage> got = page(found.what().page());
        if (a.found && same(a.title.replaceFirst("^How to get ", ""), found.what().page())) return add(a, question, got, found.what().heading(), true);
        if (got == null) {
            a.reading = true;
            return a;
        }
        if (got.failed()) return failed(a);
        if (got.what() == NONE) return a;
        return instead(a, question, got.what(), found.what());
    }

    /** The page an answer links to, or null. */
    private static String linked(Answer a) {
        for (Act act : a.acts) if (act.kind() == Kind.LINK && act.value().startsWith(Ask.WIKI)) {
            String at = act.value().substring(Ask.WIKI.length()).replaceFirst("^(?:w/|\\?search=)", "");
            return URLDecoder.decode(at.replace("+", "%2B"), StandardCharsets.UTF_8).replace('_', ' ');
        }
        return null;
    }

    private static boolean same(String a, String b) { return Names.words(a).equals(Names.words(b)); }

    private static Answer failed(Answer a) {
        a.notes.add("The wiki isn't answering right now.");
        return a;
    }

    private static void credit(Answer a, String page) {
        a.notes.add("From \"" + page + "\" on the Hypixel SkyBlock Wiki, by its editors, CC BY-NC-SA 3.0.");
    }

    private static String url(String page) { return Ask.WIKI + "w/" + Ask.encode(page.replace(' ', '_')); }

    private static Act more(WikiPage p) { return new Act("Read the wiki page", Kind.ASK, "wiki " + p.title); }

    private static Answer add(Answer a, String question, Got<WikiPage> got, String heading, boolean explain) {
        if (got == null) {
            a.reading = true;
            return a;
        }
        if (got.failed()) return failed(a);
        WikiPage p = got.what();
        if (p == NONE) return a;
        List<Row> rows = new ArrayList<>();
        if (explain) for (int i = 0; i < Math.min(2, p.opening.size()); i++) a.says.add(i, p.opening.get(i).all());
        else for (WikiPage.Line l : p.opening.subList(0, Math.min(2, p.opening.size()))) rows.add(row(l));
        if (!rows.isEmpty()) a.sections.add(explain ? 0 : a.sections.size(), new Answer.Section("What the wiki says", rows));
        int at = explain ? 0 : a.sections.size();
        for (WikiPage.Part part : passages(p, question, heading, explain ? 2 : 1, explain)) a.sections.add(at++, passage(p, part, question));
        if (rows.isEmpty() && at == (explain ? 0 : a.sections.size()) && !explain) return a;
        a.acts.addFirst(more(p));
        credit(a, p.title);
        return a;
    }

    /** The wiki's own answer. Whatever Clover took the question for is left as a button. */
    private static Answer instead(Answer was, String question, WikiPage p, Found found) {
        Answer a = new Answer(p.title, null);
        for (WikiPage.Line l : p.opening.subList(0, Math.min(3, p.opening.size()))) a.says.add(l.all());
        for (WikiPage.Part part : passages(p, question, found.heading(), 2, true)) a.sections.add(passage(p, part, question));
        if (a.says.isEmpty() && a.sections.isEmpty()) glance(a, p);
        a.acts.add(more(p));
        if (was.found && was.title.startsWith("How to get ")) a.acts.add(new Act(was.title, Kind.ASK, "h" + was.title.substring(1)));
        a.acts.add(new Act("Open in browser", Kind.LINK, url(p.title)));
        if (!found.others().isEmpty()) {
            List<Row> rows = a.section("Other wiki pages");
            for (String o : found.others()) rows.add(Row.of(null, o, "", "").click(new Act("", Kind.ASK, "wiki " + o)));
        }
        credit(a, p.title);
        return a;
    }

    private static void glance(Answer a, WikiPage p) {
        if (p.facts.isEmpty()) return;
        List<Row> rows = a.section("At a glance");
        for (WikiPage.Fact f : p.facts) if (!f.name().matches("(?i)unicode.*|.*metadata.*|raw .*")) rows.add(f.value().length() < 28 ? Row.of(null, f.name(), f.value(), "") : Row.of(null, f.name(), "", f.value()));
    }

    /** A page to read: its opening and headings, or everything under one heading. */
    private static Answer whole(String name, String heading) {
        Answer a = new Answer(heading == null ? up(name) : up(name) + ": " + heading, null);
        Got<WikiPage> got = page(up(name));
        List<String> others = List.of();
        if (got != null && !got.failed() && got.what() == NONE) {
            // Not its exact name, so it is searched for.
            Got<Found> found = search(name);
            if (found != null && !found.failed()) {
                if (found.what().page() == null) {
                    a.found = false;
                    a.says.add("The wiki has no page for that.");
                    return a;
                }
                others = found.what().others();
                got = page(found.what().page());
            } else if (found != null) return failed(a);
            else got = null;
        }
        if (got == null) {
            a.reading = true;
            return a;
        }
        if (got.failed()) return failed(a);
        WikiPage p = got.what();
        List<WikiPage.Part> in = heading == null ? List.of() : under(p, heading);
        a = new Answer(in.isEmpty() ? p.title : p.title + ": " + in.getFirst().heading(), null);
        if (in.isEmpty()) {
            for (WikiPage.Line l : p.opening.subList(0, Math.min(8, p.opening.size()))) a.says.add(l.all());
            List<Row> rows = a.section("On this page");
            for (WikiPage.Part part : p.parts) {
                if (part.depth() > 2) continue;
                List<WikiPage.Part> inside = under(p, part.heading());
                String names = String.join(", ", inside.stream().skip(1).map(WikiPage.Part::heading).toList());
                if (inside.stream().allMatch(x -> x.lines().isEmpty())) continue;
                rows.add(Row.of(null, part.heading(), "", names).click(new Act("", Kind.ASK, "wiki " + p.title + " > " + part.heading())));
            }
            glance(a, p);
            if (!others.isEmpty()) {
                List<Row> more = a.section("Other wiki pages");
                for (String o : others) more.add(Row.of(null, o, "", "").click(new Act("", Kind.ASK, "wiki " + o)));
            }
        } else {
            for (WikiPage.Part part : in) {
                List<Row> rows = a.section(part.heading());
                for (WikiPage.Line l : part.lines()) rows.add(row(l));
            }
            a.acts.add(new Act("Whole page", Kind.ASK, "wiki " + p.title));
        }
        a.acts.add(new Act("Open in browser", Kind.LINK, url(p.title)));
        credit(a, p.title);
        return a;
    }

    private static Row row(WikiPage.Line l) { return new Row(null, l.text(), "", l.sub(), Tone.PLAIN, null); }

    /** A heading and the smaller ones inside it. */
    private static List<WikiPage.Part> under(WikiPage p, String heading) {
        for (int i = 0; i < p.parts.size(); i++) if (p.parts.get(i).heading().equalsIgnoreCase(heading.trim())) {
            int to = i + 1;
            while (to < p.parts.size() && p.parts.get(to).depth() > p.parts.get(i).depth()) to++;
            return p.parts.subList(i, to);
        }
        return List.of();
    }

    // ── the part that answers ────────────────────────────────────────────────

    /** What a question asks for, and the headings that tell it. */
    private static final String[][] MEANT = {
            {"get|obtain|find|where|location|located|spawn|spawns|summon", "obtain|location|spawn|acqui|source|where|summon"},
            {"work|works|use|using|does|mechanic|explain", "mechanic|usage|overview|behav|function|how|ability|abilities"},
            {"beat|kill|fight|solve|tips|strategy|guide|best", "strateg|tip|fight|phase|solution|combat|behav|recommend|guide"},
            {"drop|drops|loot|reward|rewards|give|gives", "drop|loot|reward"},
            {"unlock|require|requires|requirement|requirements|enter|access|join|start", "require|access|unlock|enter|start|quest"},
            {"level|levels|leveling|xp|experience|grind", "level|xp|experience|gain|training|progress"},
            {"upgrade|upgrades|increase|raise|boost|more", "upgrad|increas|source|boost"},
            {"cost|costs|price|much", "cost|price|shop"},
            {"when|time|often|long|schedule", "time|schedule|event|date|duration|spawn"},
            {"max|maximum|cap", "max|cap|limit"}};

    private static String stem(String w) { return w.length() > 4 ? w.replaceFirst("(?:ing|ers|er|ies|es|s|ed)$", "") : w; }

    /** The question's words that aren't the page's own name. */
    private static Set<String> asked(WikiPage p, String question) {
        Set<String> title = new HashSet<>(), out = new LinkedHashSet<>();
        for (String w : Names.words(p.title)) title.add(stem(w));
        for (String w : Names.words(question)) if (!LITTLE.contains(w) && !LOOSE.contains(w) && !title.contains(stem(w))) out.add(stem(w));
        return out;
    }

    private static int hits(Set<String> want, String text) {
        String low = " " + text.toLowerCase(Locale.ROOT);
        int n = 0;
        for (String w : want) if (Pattern.compile("[^\\p{L}\\p{N}]" + Pattern.quote(w)).matcher(low).find()) n++;
        return n;
    }

    static List<WikiPage.Part> passages(WikiPage p, String question, String heading, int most, boolean fill) {
        List<WikiPage.Part> out = new ArrayList<>();
        if (heading != null) for (WikiPage.Part part : under(p, heading)) if (!part.lines().isEmpty() && out.size() < most) out.add(part);
        Set<String> want = asked(p, question);
        List<String> all = Names.words(question);
        Map<WikiPage.Part, Double> score = new HashMap<>();
        for (WikiPage.Part part : p.parts) {
            if (part.lines().isEmpty()) continue;
            String head = part.heading().toLowerCase(Locale.ROOT);
            double s = hits(want, head) * 4;
            for (String[] m : MEANT) if (all.stream().anyMatch(w -> w.matches(m[0])) && Pattern.compile("(?:^|[^a-z])(?:" + m[1] + ")").matcher(head).find()) s += 2.5;
            int line = 0;
            for (WikiPage.Line l : part.lines()) line = Math.max(line, hits(want, l.all()));
            s += line * 1.5;
            if (head.equals("history") || head.equals("trivia") || head.contains("changelog")) s *= .3;
            score.put(part, s);
        }
        List<WikiPage.Part> best = p.parts.stream().filter(x -> score.getOrDefault(x, 0.0) >= 1.5).sorted((x, y) -> Double.compare(score.get(y), score.get(x))).toList();
        for (WikiPage.Part part : best) if (out.size() < most && !out.contains(part) && (out.isEmpty() || score.get(part) > score.getOrDefault(best.getFirst(), 0.0) * .55)) out.add(part);
        // A plain "what is it" gets the start of the page.
        if (fill && out.isEmpty()) for (WikiPage.Part part : p.parts) if (!part.lines().isEmpty() && out.isEmpty() && !part.heading().matches("(?i)history|trivia|terminology")) out.add(part);
        return out;
    }

    /** The lines of a part that matter to the question, and a way to the rest. */
    private static Answer.Section passage(WikiPage p, WikiPage.Part part, String question) {
        final int show = 6;
        List<WikiPage.Line> lines = part.lines();
        int from = 0;
        if (lines.size() > show) {
            Set<String> want = asked(p, question);
            int most = 0;
            for (int i = 0; i < lines.size(); i++) {
                int n = hits(want, lines.get(i).all());
                if (n > most) {
                    most = n;
                    from = i;
                }
            }
            // From the start when the best line is near it anyway.
            from = from < show ? 0 : Math.min(from - 1, lines.size() - show);
        }
        List<Row> rows = new ArrayList<>();
        for (WikiPage.Line l : lines.subList(from, Math.min(lines.size(), from + show))) rows.add(row(l));
        if (lines.size() > show) rows.add(Row.of(null, "Read all of " + part.heading(), full(lines.size()), "").tone(Tone.DIM).click(new Act("", Kind.ASK, "wiki " + p.title + " > " + part.heading())));
        return new Answer.Section(part.heading(), rows);
    }

    private static String full(int n) { return n + " lines"; }
}
