package com.clover.custom;

import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.util.FormattedCharSequence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.WeakHashMap;

/**
 * Names in colour: yours wherever the game draws it - chat, tab, nametags, the scoreboard,
 * this mod's own screens - and those of other Clover players around you (see SharedLooks).
 * A name can also read as a nickname. Other Clover players see yours unless you turn that off.
 *
 * It works at the font (hooks.NickFontMixin) rather than in chat, tab and nametags one by
 * one, because every one of those, and every screen we have not thought of, ends in the
 * font. The width is swapped as well as the drawing, or a longer nick would run over
 * whatever the tab list or a nametag plate measured around your real name.
 *
 * Only whole names are swapped: "ImFear" in "ImFear_" or "ImFears" is someone else.
 * The colours are worked out as each line is drawn, not when it was swapped, so a moving
 * gradient moves on chat lines that arrived an hour ago.
 */
public final class Nick {

    static final int MAX = 32;

    private static boolean loaded, on;
    private static String text = "";
    private static final Flow FLOW = Flow.of(0f, true, 0x55FFFF);
    /** Keep each line's own colour on the name and change only the letters. */
    static boolean keepColour;
    static boolean bold, italic, underline, strike;
    /** Draw your own nametag in third person, which the game never does. */
    static boolean selfTag;
    /** Colours you saved from the editor, newest last. */
    static final List<Flow> SAVED = new ArrayList<>();
    static final int SAVED_MAX = 16;
    /** Set while the editor draws your typed nick, which must show as typed. */
    static boolean bypass;
    /** Set while the editor draws its preview, which shows the nick even when it is off. */
    static boolean force;

    private static String me = "";
    private static String meLower = "";
    private static final WeakHashMap<FormattedCharSequence, Object> CACHE = new WeakHashMap<>();
    private static final Object NONE = new Object();

    private Nick() {
    }

    public static Module module() {
        load();
        return new Module("visual.nick", "Name Colours",
                "Put your own colours or a moving gradient on your name, or a nickname in its place.", "Visual",
                () -> on, v -> { on(v); save(); }, settings());
    }

    private static List<Setting> settings() {
        List<Setting> out = new ArrayList<>();
        out.add(new Setting.Action("Name and colours", "Opens the editor.", "Edit",
                () -> CustomizeScreen.openName(Minecraft.getInstance().gui.screen())));
        if (!Share.server.isEmpty()) {
            out.add(new Setting.Toggle("Show others your nickname", "Players with Clover read your nickname in place of your name.",
                    Share::sendingNick, Share::sendingNick));
            out.add(new Setting.Toggle("See other players' nicknames", "Off shows their real names, still in their colours.",
                    Share::receivingNicks, Share::receivingNicks));
        }
        return out;
    }

    static Flow flow() {
        load();
        return FLOW;
    }

    static boolean on() {
        load();
        return on;
    }

    static void on(boolean v) {
        on = v;
        changed();
    }

    static String text() {
        load();
        return text;
    }

    static void text(String v) {
        text = v == null ? "" : v.strip();
        if (text.length() > MAX) text = text.substring(0, MAX);
        changed();
    }

    static void changed() {
        CACHE.clear();
    }

    /** Your username, or "" before you are signed in. */
    public static String me() {
        Minecraft mc = Minecraft.getInstance();
        String name = mc == null || mc.getUser() == null ? "" : mc.getUser().getName();
        if (!name.equals(me)) {
            me = name;
            meLower = name.toLowerCase(Locale.ROOT);
            changed();
        }
        return me;
    }

    /** Whether your own name is drawn differently right now. */
    private static boolean mine() {
        return (on() || force) && !me().isEmpty();
    }

    private static boolean active() {
        return !bypass && (mine() || SharedLooks.anyNames());
    }

    /** How one player's name is drawn: the nickname or "", its colours, unless it keeps each line's own, and its style. */
    record Look(String text, Flow flow, boolean keepColour, boolean bold, boolean italic, boolean underline, boolean strike) {

        private Style on(Style base, int letter, int letters, long now) {
            Style s = base;
            if (!keepColour) s = s.withColor(TextColor.fromRgb(colour(flow, letter, letters, now) & 0xFFFFFF));
            if (bold) s = s.withBold(true);
            if (italic) s = s.withItalic(true);
            if (underline) s = s.withUnderlined(true);
            if (strike) s = s.withStrikethrough(true);
            return s;
        }

        /** Another player's, or null when there is nothing in it to draw. */
        static Look read(JsonObject o) {
            Flow flow = o.has("colours") ? Flow.read(o.getAsJsonObject("colours")) : null;
            String text = o.has("nick") ? clean(o.get("nick").getAsString()) : "";
            Look look = new Look(text, flow, flow == null, flag(o, "bold"), flag(o, "italic"), flag(o, "underline"), flag(o, "strike"));
            return text.isEmpty() && flow == null && !look.bold && !look.italic && !look.underline && !look.strike ? null : look;
        }

        /**
         * A nickname a stranger typed. Signs that hide, stack up or turn text around are dropped, and so
         * are square brackets, which would let anyone write themselves a rank.
         */
        static String clean(String nick) {
            StringBuilder out = new StringBuilder();
            nick.codePoints().limit(MAX).filter(Look::plain).forEach(out::appendCodePoint);
            return out.toString().strip();
        }

        private static boolean plain(int cp) {
            if (cp == '[' || cp == ']' || cp == '§') return false;
            return switch (Character.getType(cp)) {
                case Character.CONTROL, Character.FORMAT, Character.PRIVATE_USE, Character.SURROGATE, Character.UNASSIGNED,
                     Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK,
                     Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR -> false;
                default -> true;
            };
        }

        private static boolean flag(JsonObject o, String key) {
            return o.has(key) && o.get(key).getAsBoolean();
        }
    }

    private static Look look() {
        return new Look(text, FLOW, keepColour, bold, italic, underline, strike);
    }

    /** What other Clover players are told: the colours and style, and the nickname if you show it. Null when off. */
    static JsonObject shared() {
        String nick = Share.sendingNick() && Share.told() ? Look.clean(text()) : "";
        if (!on() || nick.isEmpty() && keepColour && !bold && !italic && !underline && !strike) return null;
        JsonObject o = new JsonObject();
        if (!nick.isEmpty()) o.addProperty("nick", nick);
        if (!keepColour) o.add("colours", FLOW.write());
        if (bold) o.addProperty("bold", true);
        if (italic) o.addProperty("italic", true);
        if (underline) o.addProperty("underline", true);
        if (strike) o.addProperty("strike", true);
        return o;
    }

    /** The look of a name on screen: yours, another Clover player's, or null for everyone else. */
    private static Look lookOf(String lower) {
        if (lower.equals(meLower)) return mine() ? look() : null;
        return SharedLooks.anyNames() ? SharedLooks.name(lower) : null;
    }

    /** Keeps a copy of the current colours, unless the same ones are already saved. */
    static boolean saveColours() {
        String now = FLOW.write().toString();
        for (Flow f : SAVED) if (f.write().toString().equals(now)) return false;
        if (SAVED.size() >= SAVED_MAX) SAVED.remove(0);
        SAVED.add(FLOW.copy());
        save();
        return true;
    }

    /**
     * Whether your own nametag is drawn. The game hides it for the camera's player in every
     * view, so in F5 you never see the name you picked; this lets it through there only,
     * never in first person where it would sit in front of your eyes.
     */
    public static boolean showSelfTag(Object entity) {
        if (!selfTag) return false;
        Minecraft mc = Minecraft.getInstance();
        return entity == mc.player && entity == mc.getCameraEntity()
                && !mc.options.getCameraType().isFirstPerson() && !mc.gui.hud.isHidden();
    }

    // ── swapping ─────────────────────────────────────────────────────────────

    private static final int LONGEST = 16;

    /** A cheap first look for strings: is anyone's name with a look in it. */
    public static boolean mentions(String s) {
        if (s == null || !active()) return false;
        for (int i = 0; i < s.length(); ) {
            // The letter after a § is a colour, not the start of a name.
            if (s.charAt(i) == '§') { i += 2; continue; }
            int end = i;
            while (end < s.length() && nameChar(s.charAt(end))) end++;
            if (end == i) { i++; continue; }
            if (end - i <= LONGEST && (lengths() >> end - i & 1) != 0 && lookOf(s.substring(i, end).toLowerCase(Locale.ROOT)) != null) return true;
            i = end;
        }
        return false;
    }

    /** One drawn character; {@code look} is null outside a name. */
    private record Glyph(Style style, int cp, Look look, int letter, int letters) {
    }

    private record Plan(List<Glyph> glyphs) {
    }

    public static FormattedCharSequence rewrite(FormattedCharSequence seq) {
        if (seq == null || !active()) return seq;
        Object cached = CACHE.get(seq);
        if (cached == null) {
            // Most text never holds your name, and most of it is new every frame (a string
            // drawn on a screen is wrapped afresh each time), so the first look keeps nothing.
            cached = holds(seq) ? plan(seq) : NONE;
            if (CACHE.size() >= 1024) CACHE.clear();
            CACHE.put(seq, cached);
        }
        if (!(cached instanceof Plan plan)) return seq;
        long now = System.currentTimeMillis();
        return sink -> {
            int i = 0;
            for (Glyph g : plan.glyphs) {
                Style style = g.look == null ? g.style : g.look.on(g.style, g.letter, g.letters, now);
                if (!sink.accept(i++, style, g.cp)) return false;
            }
            return true;
        };
    }

    /** Whether the sequence holds a name with a look as a whole word, without keeping anything. */
    private static boolean holds(FormattedCharSequence seq) {
        StringBuilder word = new StringBuilder(LONGEST + 1);
        boolean[] found = {false};
        seq.accept((index, style, cp) -> {
            if (nameChar(cp)) {
                if (word.length() <= LONGEST) word.append((char) Character.toLowerCase(cp));
                return true;
            }
            found[0] = named(word);
            word.setLength(0);
            return !found[0];
        });
        return found[0] || named(word);
    }

    /** One bit for each length a name with a look has: most words are ruled out by that alone. */
    private static int lengths() { return 1 << Math.min(31, meLower.length()) | SharedLooks.lengths(); }

    private static boolean named(StringBuilder word) {
        return !word.isEmpty() && word.length() <= LONGEST && (lengths() >> word.length() & 1) != 0 && lookOf(word.toString()) != null;
    }

    private static Plan plan(FormattedCharSequence seq) {
        List<Glyph> in = new ArrayList<>();
        seq.accept((index, style, cp) -> {
            in.add(new Glyph(style, cp, null, 0, 0));
            return true;
        });
        List<Glyph> out = new ArrayList<>(in.size() + MAX);
        for (int i = 0; i < in.size(); ) {
            int end = i;
            StringBuilder word = new StringBuilder();
            while (end < in.size() && nameChar(in.get(end).cp)) word.append((char) Character.toLowerCase(in.get(end++).cp));
            if (end == i) { out.add(in.get(i++)); continue; }
            Look look = word.length() > LONGEST ? null : lookOf(word.toString());
            if (look == null) out.addAll(in.subList(i, end));
            else if (!look.text.isEmpty() && (word.toString().equals(meLower) || Share.receivingNicks() && !Share.passesAsAnother(word.toString(), look.text))) {
                int[] nick = look.text.codePoints().toArray();
                for (int k = 0; k < nick.length; k++) out.add(new Glyph(in.get(i).style, nick[k], look, k, nick.length));
            } else {
                for (int k = i; k < end; k++) out.add(new Glyph(in.get(k).style, in.get(k).cp, look, k - i, end - i));
            }
            i = end;
        }
        return new Plan(List.copyOf(out));
    }

    private static boolean nameChar(int cp) {
        return cp < 128 && (Character.isLetterOrDigit(cp) || cp == '_');
    }

    /**
     * One letter's colour. Still, the stops are laid across the name once, first letter to
     * last. Moving, the whole run of colours passes along the name each cycle, so a long
     * nick shows the gradient and a short one still visibly flows.
     */
    private static int colour(Flow f, int letter, int letters, long now) {
        if (f.stops.size() < 2) return f.stops.isEmpty() ? 0xFFFFFFFF : f.stops.get(0);
        float along = letters <= 1 ? 0 : letter / (float) (letters - 1);
        if (!f.moving()) return f.open(along);
        double pos = now / (f.seconds * 1000.0) - along * .5;
        pos -= Math.floor(pos);
        return f.cycle((float) pos);
    }

    static int colour(int letter, int letters, long now) {
        return colour(FLOW, letter, letters, now);
    }

    // ── disk ─────────────────────────────────────────────────────────────────

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("nick.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            JsonObject o = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            on = o.has("on") && o.get("on").getAsBoolean();
            if (o.has("text")) text = o.get("text").getAsString();
            if (o.has("colours")) {
                Flow f = Flow.read(o.getAsJsonObject("colours"));
                if (f != null) FLOW.load(f);
            }
            keepColour = o.has("keep_colour") && o.get("keep_colour").getAsBoolean();
            bold = o.has("bold") && o.get("bold").getAsBoolean();
            italic = o.has("italic") && o.get("italic").getAsBoolean();
            underline = o.has("underline") && o.get("underline").getAsBoolean();
            strike = o.has("strike") && o.get("strike").getAsBoolean();
            selfTag = o.has("self_tag") && o.get("self_tag").getAsBoolean();
            if (o.has("saved")) for (var e : o.getAsJsonArray("saved")) {
                Flow f = e.isJsonObject() ? Flow.read(e.getAsJsonObject()) : null;
                if (f != null && SAVED.size() < SAVED_MAX) SAVED.add(f);
            }
        } catch (Exception e) {
            System.err.println("[Clover] nick.json unreadable: " + e);
        }
    }

    static void save() {
        Share.changed();
        load();
        JsonObject o = new JsonObject();
        o.addProperty("on", on);
        o.addProperty("text", text);
        o.add("colours", FLOW.write());
        o.addProperty("keep_colour", keepColour);
        o.addProperty("bold", bold);
        o.addProperty("italic", italic);
        o.addProperty("underline", underline);
        o.addProperty("strike", strike);
        o.addProperty("self_tag", selfTag);
        com.google.gson.JsonArray saved = new com.google.gson.JsonArray();
        for (Flow f : SAVED) saved.add(f.write());
        o.add("saved", saved);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), new GsonBuilder().setPrettyPrinting().create().toJson(o));
        } catch (Exception e) {
            System.err.println("[Clover] nick.json not saved: " + e);
        }
    }
}
