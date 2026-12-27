package com.clover.custom;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ResolvableProfile;

import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * What an item can be made to look like, and only what fits it: a drill gets drills, a
 * helmet gets helmets. Turning a drill into a fish was the first version's mistake.
 *
 * Made for this item: the item skins whose "applies to" names this very item. Heads, for a
 * helmet: SkyBlock's, sorted into skins, helmets, hats, accessories and the rest. Dyed
 * leather, for armour. Vanilla: items of the same type.
 *
 * A look is plain data (a base item, a model, a head texture, a colour), and an item's
 * style keeps a copy of it, so an item drawn before the lists have loaded still looks right.
 */
public final class Looks {

    /**
     * The kinds of look, in the order the grid shows them under their headings. The last
     * three are off unless asked for (see {@link #onByDefault}): they are heads people only
     * occasionally want on a helmet, and together they are most of the 2,500.
     */
    public enum Source {
        OFFICIAL("Made for this item"), SKINS("SkyBlock skins"), HELMETS("Helmets"), HATS("Hats and cosmetics"),
        LEATHER("Dyed leather"), ACCESSORIES("Accessory heads"), OTHER("Other heads"), VANILLA("Vanilla");

        public final String label;

        Source(String label) {
            this.label = label;
        }

        public boolean onByDefault() {
            return this != ACCESSORIES && this != OTHER && this != VANILLA;
        }
    }

    /**
     * @param base   the item to draw it as, or null to keep the item's own
     * @param model  an item model id, or null for the base's own
     * @param skin   a head texture (the base64 "textures" value), or null
     * @param colour a leather colour, 0xRRGGBB, or null
     */
    public record Look(String key, String name, Source source, String base, String model, String skin, Integer colour) {

        JsonObject write() {
            JsonObject o = new JsonObject();
            o.addProperty("key", key);
            o.addProperty("name", name);
            o.addProperty("source", source.name());
            if (base != null) o.addProperty("base", base);
            if (model != null) o.addProperty("model", model);
            if (skin != null) o.addProperty("skin", skin);
            if (colour != null) o.addProperty("colour", colour);
            return o;
        }

        static Look read(JsonObject o) {
            Source s;
            try { s = Source.valueOf(o.has("source") ? o.get("source").getAsString() : ""); } catch (RuntimeException e) { s = Source.HELMETS; }
            return new Look(o.get("key").getAsString(), o.has("name") ? o.get("name").getAsString() : "",
                    s, str(o, "base"), str(o, "model"), str(o, "skin"), o.has("colour") ? o.get("colour").getAsInt() : null);
        }
    }

    private Looks() {
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    /**
     * The stack to draw with this look on. The base swap keeps every component (name,
     * enchants, the uuid that keys the style), and the model is reset to the new base's,
     * since a server-set model on the original would otherwise win over the new base.
     */
    static ItemStack apply(ItemStack stack, Look look) {
        ItemStack out = stack;
        Item base = item(look.base);
        if (base != null && base != stack.getItem()) {
            out = stack.transmuteCopy(base);
            Identifier own = base.components().get(DataComponents.ITEM_MODEL);
            if (own != null) out.set(DataComponents.ITEM_MODEL, own);
        }
        Identifier model = look.model == null ? null : Identifier.tryParse(look.model);
        if (model != null) out.set(DataComponents.ITEM_MODEL, model);
        // An animated skin shows the frame for now; Customize rebuilds moving copies as time passes.
        if (look.skin != null) {
            out.set(DataComponents.PROFILE, profile(SkullAnims.now(look.skin)));
            // Only the plain head model draws a skin, whatever model the server gave this one.
            if (model == null) out.set(DataComponents.ITEM_MODEL, Items.PLAYER_HEAD.components().get(DataComponents.ITEM_MODEL));
        }
        if (look.colour != null) out.set(DataComponents.DYED_COLOR, new DyedItemColor(look.colour & 0xFFFFFF));
        return out;
    }

    private static final Map<String, ResolvableProfile> PROFILES = new HashMap<>();

    /** A head profile from the code of its skin. */
    public static ResolvableProfile head(String hash) {
        return profile(SkullAnims.texture(hash));
    }

    /** A head profile for a texture; the same texture always gets the same uuid, so its skin is fetched once. */
    public static ResolvableProfile profile(String texture) {
        return PROFILES.computeIfAbsent(texture, t -> {
            PropertyMap properties = new PropertyMap(ImmutableMultimap.of("textures", new Property("textures", t)));
            return ResolvableProfile.createResolved(new GameProfile(UUID.nameUUIDFromBytes(t.getBytes(StandardCharsets.UTF_8)), "Clover", properties));
        });
    }

    private static final Map<String, ItemStack> ICONS = new HashMap<>();

    /** The look on its own, for the grid. */
    static ItemStack icon(Look look) {
        return ICONS.computeIfAbsent(look.key, k -> {
            Item base = item(look.base);
            return apply(new ItemStack(base != null ? base : Items.PAPER), look);
        });
    }

    static Item item(String id) {
        if (id == null) return null;
        Identifier key = Identifier.tryParse(id);
        if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) return null;
        Item i = BuiltInRegistries.ITEM.getValue(key);
        return i == Items.AIR ? null : i;
    }

    // ── what an item is ──────────────────────────────────────────────────────

    /** Hypixel's id for a stack ("HYPERION"), or "". */
    static String itemId(ItemStack stack) {
        return Customize.skyBlockId(stack);
    }

    /** Hypixel's category for an item id ("DRILL", "SWORD"), or null while the list loads or for a menu icon. */
    static String categoryOf(String id) {
        Def def = defs.get(id);
        return def == null ? null : def.category;
    }

    /** Worn on the head: a head item, or anything whose slot is the head. */
    static boolean onHead(ItemStack stack, String category) {
        if (stack.is(Items.PLAYER_HEAD) || "HELMET".equals(category)) return true;
        return Customize.slot(stack) == EquipmentSlot.HEAD;
    }

    // ── the lists, per item ──────────────────────────────────────────────────

    /** Every source's looks for one item, made once when the screen opens and refilled as lists arrive. */
    public static final class ForItem {
        private final ItemStack stack;
        private final String id;
        private String category = "";
        private boolean head;
        /** A backpack, power orb, minion or pet: a head to look at, but nothing you wear, so only its own skins fit. */
        private final boolean carried;
        private final EquipmentSlot slot;
        private final Map<Source, List<Look>> lists = new HashMap<>();
        private int madeAt = -1;

        ForItem(ItemStack stack) {
            this.stack = stack;
            this.id = itemId(stack);
            List<NeuSkin> mine = neuSkins().stream().filter(n -> n.fits(id)).toList();
            this.carried = !mine.isEmpty() && mine.stream().noneMatch(NeuSkin::worn);
            this.slot = carried ? null : Customize.slot(stack);
            describe();
        }

        /** Hypixel's item list may still be loading when the screen opens, so this is asked again when it lands. */
        private void describe() {
            Def def = defs.get(id);
            category = def == null || def.category == null ? "" : def.category;
            head = !carried && onHead(stack, category);
        }

        /** One kind's looks, or every kind's in heading order for null. */
        public List<Look> list(Source source) {
            int now = loads;
            if (now != madeAt) {
                madeAt = now;
                describe();
                for (Source s : Source.values()) lists.put(s, make(s));
            }
            if (source != null) return lists.get(source);
            List<Look> all = new ArrayList<>();
            for (Source s : Source.values()) all.addAll(lists.get(s));
            return all;
        }

        /** The kinds that have something for this item, in heading order. */
        public List<Source> kinds() {
            List<Source> out = new ArrayList<>();
            for (Source s : Source.values()) if (!list(s).isEmpty()) out.add(s);
            return out;
        }

        /**
         * Filters earn their place only on a long list made of several kinds: a drill's nine
         * colours are one short list, a helmet's heads run to thousands.
         */
        public boolean needsFilters() {
            return kinds().size() >= 2 && list(null).size() > 48;
        }

        /** Remembered filters are kept per kind of item: a drill's choices are not a helmet's. */
        public String family() {
            return head ? "head" : slot != null ? "armour" : "item";
        }

        public boolean head() {
            return head;
        }

        public boolean carried() {
            return carried;
        }

        public boolean loading() {
            return !skyblockState.isEmpty();
        }

        private List<Look> make(Source s) {
            List<Look> out = new ArrayList<>();
            if (carried && s != Source.OFFICIAL) return out;
            switch (s) {
                case OFFICIAL -> {
                    Set<String> seen = new HashSet<>();
                    for (NeuSkin n : neuSkins())
                        if (n.fits(id)) {
                            Look l = neuLook(n, Source.OFFICIAL);
                            if (seen.add(l.key())) out.add(l);
                        }
                }
                case SKINS -> {
                    if (!head) break;
                    // Every item skin worn on the head, once: a skin with colour sets is one
                    // entry (its variants are in the picker), under the skin's own name.
                    Map<String, Look> byKey = new java.util.LinkedHashMap<>();
                    for (NeuSkin n : neuSkins()) if (n.worn()) { Look l = neuLook(n, Source.SKINS); byKey.putIfAbsent(l.key(), l); }
                    for (Look l : SkullAnims.skins()) byKey.putIfAbsent(l.key(), l);
                    out.addAll(byKey.values());
                    out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
                }
                case HELMETS, HATS, ACCESSORIES, OTHER -> {
                    if (!head) break;
                    for (Look l : heads.getOrDefault(s, List.of())) if (!l.key().equals("skyblock:" + id)) out.add(l);
                    if (s == Source.OTHER) {
                        out.addAll(SkullAnims.otherSkins());
                        for (NeuSkin n : neuSkins()) if (!n.worn() && !n.company()) out.add(neuLook(n, Source.OTHER));
                    }
                }
                case LEATHER -> {
                    String piece = slot == null ? "" : switch (slot) {
                        case HEAD -> "minecraft:leather_helmet";
                        case CHEST -> "minecraft:leather_chestplate";
                        case LEGS -> "minecraft:leather_leggings";
                        case FEET -> "minecraft:leather_boots";
                        default -> "";
                    };
                    if (!head || slot == EquipmentSlot.HEAD && stack.is(Items.LEATHER_HELMET))
                        for (Look l : leather) if (piece.equals(l.base())) out.add(l);
                }
                case VANILLA -> out.addAll(vanilla());
            }
            return out;
        }

        private List<Look> vanilla() {
            List<Look> out = new ArrayList<>();
            for (Item i : BuiltInRegistries.ITEM) {
                if (i == Items.AIR || !sameType(i)) continue;
                Identifier model = i.components().get(DataComponents.ITEM_MODEL);
                if (model == null) continue;
                out.add(new Look("vanilla:" + BuiltInRegistries.ITEM.getKey(i), new ItemStack(i).getHoverName().getString(),
                        Source.VANILLA, null, model.toString(), null, null));
            }
            return out;
        }

        /** Same armour slot, or the same kind of tool or weapon. */
        private boolean sameType(Item i) {
            ItemStack other = new ItemStack(i);
            if (slot != null || head) {
                EquipmentSlot s = head ? EquipmentSlot.HEAD : slot;
                var e = other.get(DataComponents.EQUIPPABLE);
                return e != null && e.slot() == s || head && (i == Items.PLAYER_HEAD || i == Items.CARVED_PUMPKIN);
            }
            if (category.toUpperCase(Locale.ROOT).contains("BOW") || stack.is(Items.BOW) || stack.is(Items.CROSSBOW))
                return i == Items.BOW || i == Items.CROSSBOW;
            TagKey<Item> kind = kind();
            if (kind != null) return other.is(kind);
            return false;
        }

        /** The tag a drill, sword or bow belongs with; drills are pickaxes whatever their base. */
        private TagKey<Item> kind() {
            String c = category.toUpperCase(Locale.ROOT);
            if (c.contains("DRILL") || c.contains("PICKAXE") || c.contains("GAUNTLET")) return ItemTags.PICKAXES;
            if (c.contains("SWORD") || c.contains("LONGSWORD") || c.contains("DAGGER")) return ItemTags.SWORDS;
            if (c.contains("AXE")) return ItemTags.AXES;
            if (c.contains("HOE") || c.contains("SCYTHE")) return ItemTags.HOES;
            if (c.contains("SHOVEL")) return ItemTags.SHOVELS;
            for (TagKey<Item> t : List.of(ItemTags.PICKAXES, ItemTags.SWORDS, ItemTags.AXES, ItemTags.HOES, ItemTags.SHOVELS))
                if (stack.is(t)) return t;
            return null;
        }

    }

    /** Starts Hypixel's item list loading. */
    public static void warm() {
        ensureLoaded();
    }

    public static ForItem forItem(ItemStack stack) {
        ensureLoaded();
        return new ForItem(stack);
    }

    /** Bumped whenever a list finishes loading, so a ForItem knows to rebuild. */
    private static volatile int loads;

    static void listsChanged() {
        loads++;
    }

    // ── hypixel's items ──────────────────────────────────────────────────────

    /** What an item is called and what kind of thing it is, by its id. */
    private record Def(String name, String category) {
    }

    private static volatile Map<String, Def> defs = Map.of();
    private static final Map<Source, List<Look>> heads = new HashMap<>();
    private static List<Look> leather = List.of();

    /** Called when the screen opens: a resource pack may have changed what the icons look like. */
    public static void packsChanged() {
        ICONS.clear();
        loads++;
    }

    private static List<Look> sorted(List<Look> l) {
        l.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return l;
    }

    // ── skyblock item skins ──────────────────────────────────────────────────

    private static final java.util.regex.Pattern MINION = java.util.regex.Pattern.compile("\\w+_GENERATOR_\\d+");

    /**
     * A SkyBlock item skin: its head texture and the ids of the items it goes on. A pet is
     * "PET:WOLF", and a minion is "MINION" since its skins go on any of them.
     */
    record NeuSkin(String id, String name, String texture, Set<String> items, boolean worn) {

        boolean fits(String item) {
            return items.contains(MINION.matcher(item).matches() ? "MINION" : item);
        }

        /** For a pet or a minion, which are a crowd of their own and never something to wear. */
        boolean company() {
            return items.stream().anyMatch(i -> i.startsWith("PET:") || i.equals("MINION"));
        }
    }

    private static volatile List<NeuSkin> neuSkins;

    /**
     * Every SkyBlock item skin, shipped as clover_skins/skyblock_skins.json (from the
     * NotEnoughUpdates item repo, MIT; built by tools/skyblock_skins/build.py). Neither Hypixel's
     * item list nor the animated-skull list has the single ones, like Chaos Terror. Read from the
     * mod's own jar, since it is first asked for before the game's resources are loaded.
     */
    static List<NeuSkin> neuSkins() {
        if (neuSkins != null) return neuSkins;
        List<NeuSkin> out = new ArrayList<>();
        try {
            var file = Looks.class.getResourceAsStream("/assets/clover_skins/skyblock_skins.json");
            if (file != null) try (var in = new InputStreamReader(file, StandardCharsets.UTF_8)) {
                for (JsonElement e : JsonParser.parseReader(in).getAsJsonObject().getAsJsonArray("skins")) {
                    JsonObject o = e.getAsJsonObject();
                    Set<String> items = new HashSet<>();
                    for (JsonElement i : o.getAsJsonArray("items")) items.add(i.getAsString());
                    out.add(new NeuSkin(str(o, "id"), strip(str(o, "name")), str(o, "texture"), items,
                            o.has("worn") && o.get("worn").getAsBoolean()));
                }
            }
        } catch (Exception e) {
            System.err.println("[Clover] skins unreadable: " + e);
        }
        return neuSkins = out;
    }

    /** A skin as a look: its colour-set family when it has one, so the variants come with it. */
    private static Look neuLook(NeuSkin n, Source source) {
        String leader = SkullAnims.leaderFor(n.id());
        String tex = leader == null ? null : SkullAnims.firstTexture(leader);
        if (tex != null) return new Look("skull:" + leader, n.name(), source, "minecraft:player_head", null, tex, null);
        return new Look("neu:" + n.id(), n.name(), source, "minecraft:player_head", null, n.texture(), null);
    }

    // ── skyblock ─────────────────────────────────────────────────────────────

    private static final String SKYBLOCK_URL = "https://api.hypixel.net/v2/resources/skyblock/items";
    private static final long WEEK = 7L * 24 * 3600_000;
    private static boolean skyblockAsked;
    private static String skyblockState = "";

    private static Path skyblockFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("skyblock-items.json");
    }

    private static void ensureLoaded() {
        if (skyblockAsked) return;
        skyblockAsked = true;
        skyblockState = "Loading…";
        CompletableFuture.runAsync(() -> {
            JsonArray kept = null;
            Path f = skyblockFile();
            try {
                if (Files.exists(f)) {
                    kept = JsonParser.parseString(Files.readString(f)).getAsJsonArray();
                    if (System.currentTimeMillis() - Files.getLastModifiedTime(f).toMillis() < WEEK) {
                        publish(kept);
                        return;
                    }
                }
            } catch (Exception ignored) {
                kept = null;
            }
            try {
                HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
                HttpResponse<String> r = http.send(HttpRequest.newBuilder(URI.create(SKYBLOCK_URL))
                                .timeout(Duration.ofSeconds(20)).header("User-Agent", "Clover").GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                JsonArray slim = slim(JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonArray("items"));
                Files.createDirectories(f.getParent());
                Files.writeString(f, slim.toString());
                publish(slim);
            } catch (Exception e) {
                // Offline or refused: a week-old list still beats none.
                if (kept != null) publish(kept);
                else Minecraft.getInstance().execute(() -> skyblockState = "Couldn't load SkyBlock items");
            }
        });
    }

    /** Only what a look needs, so the saved copy is a fraction of the 5 MB download. */
    private static JsonArray slim(JsonArray items) {
        JsonArray out = new JsonArray();
        for (JsonElement e : items) {
            JsonObject o = e.getAsJsonObject();
            String skin = texture(o.get("skin"));
            String colour = str(o, "color");
            JsonObject s = new JsonObject();
            s.addProperty("id", str(o, "id"));
            s.addProperty("name", str(o, "name"));
            if (skin != null || colour != null) s.addProperty("material", str(o, "material"));
            if (str(o, "category") != null) s.addProperty("category", str(o, "category"));
            if (skin != null) s.addProperty("skin", skin);
            if (colour != null) s.addProperty("color", colour);
            out.add(s);
        }
        return out;
    }

    /**
     * SkyBlock's heads by what they are: helmets and helmet skins, hats and cosmetics,
     * accessories, and everything else that happens to be a head. Pet skins are left out,
     * since they fit no item.
     */
    private static void publish(JsonArray slim) {
        Map<Source, List<Look>> byKind = new HashMap<>();
        List<Look> lt = new ArrayList<>();
        Map<String, Def> known = new HashMap<>();
        for (JsonElement e : slim) {
            JsonObject o = e.getAsJsonObject();
            String id = str(o, "id"), name = str(o, "name"), cat = str(o, "category"), skin = str(o, "skin");
            if (id == null || name == null) continue;
            known.put(id, new Def(strip(name), cat));
            if (skin != null) {
                if (id.startsWith("PET_SKIN") || "PET".equals(cat)) continue;
                Source kind = notWorn(id) ? Source.OTHER
                        : "HELMET".equals(cat) || id.endsWith("_SKIN") ? Source.HELMETS
                        : "CARNIVAL_MASK".equals(cat) || "COSMETIC".equals(cat) && HAT.matcher(id).find() ? Source.HATS
                        : "ACCESSORY".equals(cat) ? Source.ACCESSORIES : Source.OTHER;
                byKind.computeIfAbsent(kind, k -> new ArrayList<>())
                        .add(new Look("skyblock:" + id, strip(name), kind, "minecraft:player_head", null, skin, null));
                continue;
            }
            Integer c = colour(str(o, "color"));
            Item base = item(material(str(o, "material")));
            if (c != null && base != null && BuiltInRegistries.ITEM.getKey(base).getPath().startsWith("leather_"))
                lt.add(new Look("skyblock:" + id, strip(name), Source.LEATHER, BuiltInRegistries.ITEM.getKey(base).toString(), null, null, c));
        }
        for (List<Look> l : byKind.values()) sorted(l);
        sorted(lt);
        Minecraft.getInstance().execute(() -> {
            defs = known;
            heads.clear();
            heads.putAll(byKind);
            leather = lt;
            skyblockState = "";
            loads++;
        });
    }

    /**
     * Skins for things you do not wear: barns, greenhouses, minions, power orbs (the Flux
     * skins: phone booths, ice creams, campfires), islands. SkyBlock tags most of them
     * COSMETIC like a hat, which put them among the helmets; they belong in Other heads.
     */
    private static final java.util.regex.Pattern NOT_WORN = java.util.regex.Pattern.compile(
            "BARN|GREENHOUSE|MINION|FLUX|_ORB|BOOTH|ICE_CREAM|ISLAND|SPRAYONATOR|BACKPACK|_SACK|RUNE|GAUNTLET|DITTO|ALLIGATOR|WEREWOLF_SKIN");
    /** What reads as worn on the head among cosmetics. */
    private static final java.util.regex.Pattern HAT = java.util.regex.Pattern.compile("HAT|MASK|CROWN|HELMET|GOGGLES|HOOD|CAP|HEAD|HALO|WIG|BEANIE");

    static boolean notWorn(String id) {
        return NOT_WORN.matcher(id).find();
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    /** Hypixel still names items the 1.8 way. Only the dyed pieces matter here. */
    private static String material(String m) {
        if (m == null) return null;
        m = m.toLowerCase(Locale.ROOT).replace("minecraft:", "");
        return "minecraft:" + switch (m) {
            case "skull_item", "skull" -> "player_head";
            default -> m;
        };
    }

    /** "255,0,0" or "#FF0000" to 0xFF0000. */
    static Integer colour(String c) {
        if (c == null || c.isBlank()) return null;
        try {
            if (c.startsWith("#")) return Integer.parseInt(c.substring(1), 16);
            String[] bits = c.split(",");
            return Integer.parseInt(bits[0].trim()) << 16 | Integer.parseInt(bits[1].trim()) << 8 | Integer.parseInt(bits[2].trim());
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String texture(JsonElement v) {
        if (v == null || v.isJsonNull()) return null;
        if (v.isJsonPrimitive()) return v.getAsString().isBlank() ? null : v.getAsString();
        return v.isJsonObject() ? str(v.getAsJsonObject(), "value") : null;
    }

    private static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    /** Names arrive with § colours from some sources. */
    private static String strip(String s) {
        return s == null ? "" : s.replaceAll("§.", "");
    }

    static String pretty(String path) {
        StringBuilder b = new StringBuilder();
        for (String w : path.split("[_\\-/]+")) {
            if (w.isEmpty()) continue;
            if (!b.isEmpty()) b.append(' ');
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }
}
