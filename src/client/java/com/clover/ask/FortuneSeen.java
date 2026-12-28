package com.clover.ask;

import com.clover.SkyBlock;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Your farming fortune, as the Stats widget on the tab list last showed it. It shows the bonus for one
 * crop at a time, the one the tool in your hand is for, so each crop's is remembered.
 */
final class FortuneSeen {
    private static final Pattern LINE = Pattern.compile("^\\s*(.+?) Fortune: \\D*?([\\d,]+(?:\\.\\d+)?)");

    /** Crop to farming fortune and the crop's own, with "" for the farming fortune last seen at all. */
    private static final Map<String, double[]> SEEN = new HashMap<>();
    private static boolean loaded, dirty;
    private static int wait;

    private FortuneSeen() {
    }

    static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (++wait < 20) return;
            wait = 0;
            if (mc.player != null && SkyBlock.here()) read(SkyBlock.tab());
        });
    }

    static void read(Iterable<String> tab) {
        double all = -1, own = 0;
        String crop = null;
        for (String line : tab) {
            Matcher m = LINE.matcher(line);
            if (!m.find()) continue;
            String what = m.group(1).trim().toLowerCase(Locale.ROOT);
            double n = Double.parseDouble(m.group(2).replace(",", ""));
            if (what.equals("farming")) all = n;
            else for (Farming.Crop c : Farming.CROPS) if (c.called().contains(what)) {
                crop = c.id();
                own = n;
            }
        }
        if (all < 0) return;
        put("", all, 0);
        if (crop != null) put(crop, all, own);
        if (dirty) save();
    }

    private static void put(String crop, double all, double own) {
        load();
        double[] now = {all, own}, was = SEEN.put(crop, now);
        if (was == null || was[0] != all || was[1] != own) dirty = true;
    }

    static Facts.Fortune of(String crop) {
        load();
        double[] f = SEEN.get(crop), any = SEEN.get("");
        return f != null ? new Facts.Fortune(f[0], f[1], "seen") : any != null ? new Facts.Fortune(any[0], 0, "partly") : null;
    }

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("farming-fortune.json"); }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            JsonParser.parseString(Files.readString(file())).getAsJsonObject().entrySet().forEach(e -> {
                JsonArray a = e.getValue().getAsJsonArray();
                SEEN.put(e.getKey(), new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble()});
            });
        } catch (Exception e) {
            SEEN.clear();
        }
    }

    private static void save() {
        dirty = false;
        JsonObject o = new JsonObject();
        SEEN.forEach((crop, f) -> {
            JsonArray a = new JsonArray();
            a.add(f[0]);
            a.add(f[1]);
            o.add(crop, a);
        });
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] farming-fortune.json not saved: " + e);
        }
    }
}
