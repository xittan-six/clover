package com.clover.rift;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * One thing to do in the Rift, as written in assets/clover/rift/guide.json.
 *
 * {@code by} is how Clover can tell it was done; a step with only "manual" waits for you to say so.
 *
 * @param own   the item each place in {@code at} is for, when that is how they are ticked off
 * @param fast  the quickest way to do it
 * @param mobs  who to look out for besides the names in {@code at}
 * @param how   every move in full, for the Enigma Souls
 * @param tasks its names in Hypixel's own Rift Guide menu, "name" or "name@area" where two share one
 */
record RiftStep(String id, String title, Chapter chapter, List<String> lines, List<Place> at, boolean ordered, boolean optional,
                boolean outside, List<Need> need, String make, int count, List<String> own, String tip, String course,
                List<String> by, List<String> tasks, String fast, List<String> mobs, boolean soul, List<String> how) {

    record Place(Vec3 pos, String label) { }
    record Need(String item, int count) { }
    record Chapter(int number, String id, String title, String about, int seconds, List<RiftStep> steps) {
        // By name: a chapter holds its steps and they hold it, so comparing the parts would never end.
        @Override public boolean equals(Object o) { return o instanceof Chapter c && c.id.equals(id); }
        @Override public int hashCode() { return id.hashCode(); }
        @Override public String toString() { return id; }
    }

    /** The rest of a rule that starts with {@code kind}, "" for one without more, or null when the step has no such rule. */
    String rule(String kind) {
        for (String rule : by) {
            if (rule.equals(kind)) return "";
            if (rule.startsWith(kind + ":")) return rule.substring(kind.length() + 1);
        }
        return null;
    }

    boolean has(String kind) { return rule(kind) != null; }

    // ── reading ───────────────────────────────────────────────────────────────

    private static JsonElement read(String name) {
        try (InputStream in = RiftStep.class.getResourceAsStream("/assets/clover/rift/" + name)) {
            if (in == null) throw new IOException("missing");
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Clover's Rift data is broken: " + name, e);
        }
    }

    static List<Chapter> load() {
        List<Chapter> out = new ArrayList<>();
        for (JsonElement e : read("guide.json").getAsJsonArray()) {
            JsonObject c = e.getAsJsonObject();
            List<RiftStep> steps = new ArrayList<>();
            Chapter chapter = new Chapter(out.size() + 1, c.get("id").getAsString(), c.get("title").getAsString(),
                    c.get("about").getAsString(), c.has("time") ? c.get("time").getAsInt() : 0, steps);
            for (JsonElement s : c.getAsJsonArray("steps")) steps.add(step(s.getAsJsonObject(), chapter));
            out.add(chapter);
        }
        return List.copyOf(out);
    }

    private static RiftStep step(JsonObject o, Chapter chapter) {
        List<Place> at = new ArrayList<>();
        for (JsonElement e : array(o, "at")) {
            JsonArray p = e.getAsJsonArray();
            at.add(new Place(point(p), p.get(3).getAsString()));
        }
        List<Need> need = new ArrayList<>();
        for (JsonElement e : array(o, "need")) need.add(new Need(e.getAsJsonArray().get(0).getAsString(), e.getAsJsonArray().get(1).getAsInt()));
        return new RiftStep(o.get("id").getAsString(), o.get("title").getAsString(), chapter, strings(o, "do"), List.copyOf(at),
                flag(o, "order"), flag(o, "side"), flag(o, "outside"), List.copyOf(need), text(o, "make"),
                o.has("count") ? o.get("count").getAsInt() : 1, strings(o, "own"), text(o, "tip"), text(o, "course"),
                strings(o, "by"), strings(o, "tasks"), text(o, "fast"), strings(o, "mobs"), flag(o, "soul"), strings(o, "how"));
    }

    /** The skins worn as heads by what has no name over it, and whose they are. */
    static Map<String, String> heads() {
        Map<String, String> out = new HashMap<>();
        read("heads.json").getAsJsonObject().entrySet().forEach(e -> e.getValue().getAsJsonArray().forEach(skin -> out.put(skin.getAsString(), e.getKey())));
        return out;
    }

    static Map<String, List<Vec3>> courses() {
        Map<String, List<Vec3>> out = new HashMap<>();
        read("courses.json").getAsJsonObject().entrySet().forEach(e -> {
            List<Vec3> points = new ArrayList<>();
            for (JsonElement p : e.getValue().getAsJsonArray()) points.add(point(p.getAsJsonArray()));
            out.put(e.getKey(), List.copyOf(points));
        });
        return out;
    }

    /** Whole numbers name a block, whose middle is half a block further. */
    static Vec3 point(JsonArray p) {
        return centred(p.get(0).getAsDouble(), p.get(1).getAsDouble(), p.get(2).getAsDouble());
    }

    static Vec3 centred(double x, double y, double z) {
        return new Vec3(x == Math.rint(x) ? x + .5 : x, y, z == Math.rint(z) ? z + .5 : z);
    }

    private static JsonArray array(JsonObject o, String key) { return o.has(key) ? o.getAsJsonArray(key) : new JsonArray(); }
    private static boolean flag(JsonObject o, String key) { return o.has(key) && o.get(key).getAsBoolean(); }
    private static String text(JsonObject o, String key) { return o.has(key) ? o.get(key).getAsString() : ""; }

    private static List<String> strings(JsonObject o, String key) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : array(o, key)) out.add(e.getAsString());
        return List.copyOf(out);
    }
}
