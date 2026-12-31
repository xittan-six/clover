package com.clover.ask;

import com.clover.SkyBlock;
import com.clover.craft.Materials;
import com.clover.craft.Recipes;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Today's prices, looked up only when a question needs them and kept for a few minutes: the Bazaar and
 * what NPCs pay from Hypixel's own lists, and auctions from SkyCofl. Only an item's id is ever sent.
 */
public final class Market implements Facts {
    private static final String BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar", ITEMS = "https://api.hypixel.net/v2/resources/skyblock/items",
            AUCTIONS = "https://sky.coflnet.com/api/auctions/tag/",
            CHEAPEST = "https://sky.coflnet.com/api/prices/neu";
    private static final long FRESH = 5 * 60_000, AGAIN = 30_000, WEEK = 7L * 24 * 3600_000;

    private record Price(double coins, long at) { }

    private static final ExecutorService LOOKUPS = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "Clover prices");
        t.setDaemon(true);
        return t;
    });
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).followRedirects(HttpClient.Redirect.NORMAL).executor(LOOKUPS).build();

    private static volatile Map<String, Bazaar> bazaar = Map.of();
    private static volatile Map<String, Double> npc = Map.of();
    private static final Map<String, Price> BINS = new ConcurrentHashMap<>();
    private static final Set<String> ASKING = ConcurrentHashMap.newKeySet();
    /** The cheapest of everything at once, for a guide to hundreds of items. */
    private static volatile Map<String, Double> cheapest = Map.of();
    private static volatile long bazaarAt, bazaarTried, npcTried, cheapestAt, cheapestTried;
    private static volatile String trouble = "";
    /** Goes up whenever something arrives, so an open answer knows to work itself out again. */
    private static final AtomicInteger NEWS = new AtomicInteger();

    public static final Market NOW = new Market();

    private Market() {
    }

    public static int news() { return NEWS.get(); }

    /** Something else an open answer waits for has come. */
    static void arrived() { NEWS.incrementAndGet(); }

    // ── looking up ───────────────────────────────────────────────────────────

    private static String fetch(String url) throws Exception {
        HttpResponse<String> r = HTTP.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", "Clover").GET().build(),
                HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() == 404 || r.statusCode() == 204) return "[]";
        if (r.statusCode() != 200) throw new IllegalStateException("status " + r.statusCode());
        return r.body();
    }

    private interface Work { void run() throws Exception; }

    private static void look(String what, Work work, Runnable failed) {
        if (!ASKING.add(what)) return;
        LOOKUPS.execute(() -> {
            try {
                work.run();
            } catch (Exception e) {
                failed.run();
            } finally {
                ASKING.remove(what);
                NEWS.incrementAndGet();
            }
        });
    }

    /** Asks for the lists every answer needs, unless they are recent. */
    public static void refresh() {
        long now = System.currentTimeMillis();
        if (now - bazaarAt > FRESH && now - bazaarTried > AGAIN && !ASKING.contains("bazaar")) {
            bazaarTried = now;
            look("bazaar", () -> {
                bazaar = readBazaar(JsonParser.parseString(fetch(BAZAAR)).getAsJsonObject());
                bazaarAt = System.currentTimeMillis();
                trouble = "";
            }, () -> trouble = "the Bazaar isn't answering");
        }
        if (npc.isEmpty() && now - npcTried > AGAIN && !ASKING.contains("npc")) {
            npcTried = now;
            look("npc", () -> {
                Path f = FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("npc-prices.json");
                if (Files.exists(f) && System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() < WEEK) try {
                    npc = numbers(JsonParser.parseString(Files.readString(f)).getAsJsonObject());
                    return;
                } catch (RuntimeException e) {
                    // Cut short while being written, so it is fetched again.
                }
                JsonObject slim = readNpc(JsonParser.parseString(fetch(ITEMS)).getAsJsonObject());
                npc = numbers(slim);
                Files.createDirectories(f.getParent());
                Files.writeString(f, slim.toString());
            }, () -> { });
        }
    }

    private static final String ELECTION = "https://api.hypixel.net/v2/resources/skyblock/election";
    private static volatile boolean ezpz;
    private static volatile long electionAt, electionTried;

    /** Asks who is mayor, unless that is recent. */
    public static void election() {
        long now = System.currentTimeMillis();
        if (now - electionAt < FRESH * 4 || now - electionTried < AGAIN) return;
        electionTried = now;
        look("election", () -> {
            ezpz = ezpz(JsonParser.parseString(fetch(ELECTION)).getAsJsonObject());
            electionAt = System.currentTimeMillis();
        }, () -> { });
    }

    /** Whether the mayor or the minister gives every dungeon run 10 score more. */
    public static boolean ezpz() { return ezpz; }

    static boolean ezpz(JsonObject root) {
        if (!(root.get("mayor") instanceof JsonObject mayor)) return false;
        if (mayor.get("perks") instanceof JsonArray perks) for (JsonElement p : perks) if (named(p)) return true;
        return mayor.get("minister") instanceof JsonObject minister && named(minister.get("perk"));
    }

    private static boolean named(JsonElement perk) { return perk instanceof JsonObject p && p.has("name") && p.get("name").getAsString().equals("EZPZ"); }

    /** Every item's cheapest auction, or an empty map until it is here. Asks for it unless it is recent. */
    public static Map<String, Double> all() {
        refresh();
        long now = System.currentTimeMillis();
        if (now - cheapestAt > FRESH * 2 && now - cheapestTried > AGAIN) {
            cheapestTried = now;
            look("all", () -> {
                cheapest = numbers(JsonParser.parseString(fetch(CHEAPEST)).getAsJsonObject());
                cheapestAt = System.currentTimeMillis();
            }, () -> { });
        }
        return cheapest;
    }

    /** Whether that list is still on its way for the first time. */
    static boolean listing() { return ASKING.contains("all") || ASKING.contains("bazaar"); }

    static Map<String, Bazaar> readBazaar(JsonObject root) {
        Map<String, Bazaar> out = new HashMap<>();
        for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("products").entrySet()) {
            JsonObject q = e.getValue().getAsJsonObject().getAsJsonObject("quick_status");
            // Hypixel names these for the other side of the sale: "buyPrice" is what you pay to buy at once.
            double buy = q.get("buyPrice").getAsDouble(), sell = q.get("sellPrice").getAsDouble();
            out.put(e.getKey(), new Bazaar(buy, sell, buy));
        }
        return out;
    }

    static JsonObject readNpc(JsonObject root) {
        JsonObject out = new JsonObject();
        for (JsonElement e : root.getAsJsonArray("items")) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("npc_sell_price")) out.addProperty(o.get("id").getAsString(), o.get("npc_sell_price").getAsDouble());
        }
        return out;
    }

    private static Map<String, Double> numbers(JsonObject o) {
        Map<String, Double> out = new HashMap<>();
        o.entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsDouble()));
        return out;
    }

    /** The cheapest of a page of auctions, of one rarity unless {@code tier} is null, or 0. */
    static double cheapest(JsonArray auctions, String tier) {
        double best = 0;
        for (JsonElement e : auctions) {
            JsonObject o = e.getAsJsonObject();
            if (tier != null && o.has("tier") && !o.get("tier").isJsonNull() && !tier.equalsIgnoreCase(o.get("tier").getAsString())) continue;
            if (o.has("bin") && !o.get("bin").getAsBoolean()) continue;
            double coins = o.get("startingBid").getAsDouble() / (o.has("count") && !o.get("count").isJsonNull() ? Math.max(1, o.get("count").getAsInt()) : 1);
            if (coins > 0 && (best == 0 || coins < best)) best = coins;
        }
        return best;
    }

    // ── facts ────────────────────────────────────────────────────────────────

    @Override
    public Bazaar bazaar(String id) {
        refresh();
        return bazaar.get(Sources.market(id));
    }

    @Override
    public double npc(String id) {
        refresh();
        return npc.getOrDefault(Sources.market(id), 0.0);
    }

    @Override
    public double auction(String id) {
        // Until the Bazaar is known, anything might be on it.
        if (bazaar.isEmpty() && ASKING.contains("bazaar")) return -1;
        boolean pet = Names.pet(id);
        String tag = pet ? "PET_" + id.substring(0, id.indexOf(';')) : id;
        if (id.contains(";") && !pet) return -1;
        if (!tag.matches("[A-Z0-9_]+")) return 0;
        Price known = BINS.get(id);
        if (known != null && System.currentTimeMillis() - known.at() < (known.coins() < 0 ? AGAIN : FRESH)) return known.coins();
        String tier = pet ? Names.rarity(id) : null;
        look("bin " + id, () -> BINS.put(id, new Price(cheapest(JsonParser.parseString(fetch(AUCTIONS + tag + "/active/bin")).getAsJsonArray(), tier), System.currentTimeMillis())),
                () -> BINS.put(id, new Price(-1, System.currentTimeMillis())));
        // An older price is better than none while the new one comes.
        return known != null ? known.coins() : -1;
    }

    @Override
    public boolean waiting() { return !ASKING.isEmpty(); }

    @Override
    public String trouble() { return bazaar.isEmpty() ? trouble : ""; }

    @Override
    public long have(String id) { return Materials.have(id); }

    @Override
    public long purse() { return Materials.carried(Recipes.COINS); }

    @Override
    public SkyBlock.Mode mode() { return SkyBlock.mode(); }

    @Override
    public Fortune fortune(String crop) { return FortuneSeen.of(crop); }
}
