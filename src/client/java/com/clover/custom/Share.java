package com.clover.custom;

import com.clover.Servers;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.ProfileKeyPair;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Signature;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Shows your looks to other players who run Clover, and theirs to you.
 *
 * A game server passes nothing between mods, so this goes through Clover's own small server
 * (the {@code server} folder of the repository). Your looks are sent when they change. The
 * players around you are asked about by account id, a batch at a time.
 *
 * Each upload is signed with the key Mojang gives your game for signing chat, so nobody can
 * change another player's looks. That key proves who you are without a login, and no
 * password or session is ever sent.
 */
public final class Share {
    private Share() { }

    private static final Logger LOG = LoggerFactory.getLogger("Clover sharing");
    private static final int BATCH = 50, MAX_BYTES = 30_000;
    private static final long REFRESH_MS = 60_000, BETWEEN_MS = 3_000, SETTLE_MS = 3_000, MAX_WAIT_MS = 10 * 60_000;

    private static boolean loaded, sending = true, receiving = true, sendingNick = true, receivingNicks = true;
    /** Whether you were told that others see your nickname. It used to stay in your game, so it isn't sent before that. */
    private static boolean told;
    /** What the server last took from this account, so an unchanged look is not sent again. */
    private static String sent = "";
    private static boolean dirty = true;
    private static long changedAt, nextUpload, nextAsk, uploadWait = REFRESH_MS, askWait = REFRESH_MS;
    private static boolean uploading, asking, unreachable, unsigned;

    private record Known(String name, long version, long askedAt) { }
    private static final Map<UUID, Known> KNOWN = new HashMap<>();
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    static Supplier<CompletableFuture<Optional<ProfileKeyPair>>> keys =
            () -> Minecraft.getInstance().getProfileKeyPairManager().prepareKeyPair();
    static String server = server();

    /** Where Clover's own server is, or nothing in a build without one. */
    public static String address() { return server; }

    private static String server() {
        // A test points this at its own copy of the server; a released Clover never reads it.
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) return System.getProperty("clover.shareServer", "");
        var value = FabricLoader.getInstance().getModContainer("clover").orElseThrow().getMetadata().getCustomValue("clover:share_server");
        String url = value == null ? "" : value.getAsString().trim();
        while (url.endsWith("/")) url = url.substring(0, url.length() - 1);
        return url.startsWith("https://") ? url : "";
    }

    // ── settings ─────────────────────────────────────────────────────────────

    static boolean sending() { load(); return sending; }
    static boolean receiving() { load(); return receiving; }

    static void sending(boolean on) {
        load();
        sending = on;
        changed();
        save();
    }

    static void receiving(boolean on) {
        load();
        receiving = on;
        if (!on) forgetAll();
        save();
    }

    static boolean sendingNick() { load(); return sendingNick; }
    static boolean receivingNicks() { load(); return receivingNicks; }
    static boolean told() { load(); return told; }

    static void sendingNick(boolean on) {
        load();
        sendingNick = on;
        changed();
        save();
    }

    static void receivingNicks(boolean on) {
        load();
        receivingNicks = on;
        Nick.changed();
        save();
    }

    /** Whether a nickname holds the name of you or of someone else around you, which would make its owner look like them. */
    static boolean passesAsAnother(String owner, String nick) {
        for (String word : nick.split("[^A-Za-z0-9_]+")) {
            if (word.isEmpty() || word.equalsIgnoreCase(owner)) continue;
            if (word.equalsIgnoreCase(Nick.me())) return true;
            for (Known k : KNOWN.values()) if (word.equalsIgnoreCase(k.name)) return true;
        }
        return false;
    }

    private static void tell(Minecraft mc) {
        if (told || !sending || !sendingNick || !Nick.on() || Nick.text().isEmpty()) return;
        told = true;
        mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal("Other Clover players now see your nickname. To keep it to yourself, turn off "
                        + "\"Show others your nickname\" under Visual, Name Colours.").withStyle(ChatFormatting.GRAY)));
        changed();
        save();
    }

    static String status() {
        load();
        if (server.isEmpty()) return "Not available yet. For now only you can see your looks.";
        if (!sending && !receiving) return "Off. Turning off \"Show others your looks\" also takes yours off the server.";
        if (unreachable) return "Clover's sharing server isn't answering. It will be tried again on its own.";
        if (sending && unsigned) return "Minecraft has not given your game a signing key, so your looks can't be sent. Restarting the game usually fixes it.";
        return "Clover asks its server about players near you by their account id. Names you type for items are never sent.";
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("share.json");
    }

    private static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            JsonObject o = JsonParser.parseString(Files.readString(file())).getAsJsonObject();
            sending = !o.has("send") || o.get("send").getAsBoolean();
            receiving = !o.has("receive") || o.get("receive").getAsBoolean();
            sendingNick = !o.has("send_nick") || o.get("send_nick").getAsBoolean();
            receivingNicks = !o.has("receive_nicks") || o.get("receive_nicks").getAsBoolean();
            told = o.has("told_nick") && o.get("told_nick").getAsBoolean();
            if (o.has("sent")) sent = o.get("sent").getAsString();
        } catch (Exception e) {
            LOG.warn("share.json unreadable: {}", e.toString());
        }
    }

    private static void save() {
        JsonObject o = new JsonObject();
        o.addProperty("send", sending);
        o.addProperty("receive", receiving);
        o.addProperty("send_nick", sendingNick);
        o.addProperty("receive_nicks", receivingNicks);
        o.addProperty("told_nick", told);
        o.addProperty("sent", sent);
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), o.toString());
        } catch (Exception e) {
            LOG.warn("share.json not saved: {}", e.toString());
        }
    }

    // ── running ──────────────────────────────────────────────────────────────

    static void init() {
        load();
        ClientTickEvents.END_CLIENT_TICK.register(Share::tick);
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(Share::forgetAll));
    }

    private static void forgetAll() {
        KNOWN.clear();
        SharedLooks.clear();
        nextAsk = 0;
    }

    /** Your looks may be different now. They are sent once you stop changing them. */
    static void changed() {
        dirty = true;
        changedAt = System.currentTimeMillis();
    }

    private static void tick(Minecraft mc) {
        if (server.isEmpty() || mc.player == null || mc.getConnection() == null || !Servers.active()) return;
        long now = System.currentTimeMillis();
        if (!(mc.gui.screen() instanceof CustomizeScreen)) tell(mc);
        // Not while the customizer is open: every drag of a colour would be a change.
        if (dirty && !uploading && now >= nextUpload && now - changedAt >= SETTLE_MS && !(mc.gui.screen() instanceof CustomizeScreen))
            upload(mc);
        if (receiving && !asking && now >= nextAsk) ask(mc, now);
    }

    // ── sending yours ────────────────────────────────────────────────────────

    private static String payload() {
        JsonObject looks = sending ? SharedLooks.write() : new JsonObject();
        String text = looks.toString();
        // Repaints are by far the largest part, so they go first, last item first, then whole items.
        for (int pass = 0; pass < 2 && size(text) > MAX_BYTES; pass++) {
            JsonArray items = looks.getAsJsonArray("items");
            for (int i = items.size() - 1; i >= 0 && size(text) > MAX_BYTES; i--) {
                if (pass == 0 && items.get(i).getAsJsonObject().remove("paint") == null) continue;
                if (pass == 1) items.remove(i);
                text = looks.toString();
            }
        }
        return text;
    }

    private static int size(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    private static void upload(Minecraft mc) {
        dirty = false;
        UUID me = mc.getUser().getProfileId();
        String payload = payload(), mark = me + " " + Integer.toHexString(server.hashCode()) + " " + payload.hashCode() + " " + payload.length();
        // Nothing to show and nothing there to take down.
        if (mark.equals(sent) || payload.equals("{}") && !sent.startsWith(me.toString())) return;
        uploading = true;
        keys.get().thenCompose(pair -> {
            if (pair.isEmpty()) throw new IllegalStateException("no key");
            return HTTP.sendAsync(request("/me", signed(pair.get(), me, "clover-looks", payload, "looks")), HttpResponse.BodyHandlers.ofString());
        }).whenComplete((answer, error) -> mc.execute(() -> {
            uploading = false;
            boolean ok = error == null && answer.statusCode() == 200;
            unsigned = error != null && String.valueOf(error).contains("no key");
            unreachable = !ok && !unsigned;
            if (ok) {
                sent = payload.equals("{}") ? "" : mark;
                uploadWait = REFRESH_MS;
                nextUpload = System.currentTimeMillis() + BETWEEN_MS;
                save();
                return;
            }
            LOG.warn("Your looks were not sent: {}", error != null ? error.toString() : answer.statusCode() + " " + answer.body());
            dirty = true;
            nextUpload = System.currentTimeMillis() + uploadWait;
            uploadWait = Math.min(MAX_WAIT_MS, uploadWait * 2);
        }));
    }

    /** Proof for Clover's server of whose game this is, for one purpose. Fails when the game has no key. */
    public static CompletableFuture<String> proof(UUID me, String purpose, String what) {
        return keys.get().thenApply(pair -> signed(pair.orElseThrow(() -> new IllegalStateException("no key")), me, purpose, what, null));
    }

    /** What is signed says what it is for, so the signature is good for nothing else, chat included. */
    private static String signed(ProfileKeyPair pair, UUID me, String purpose, String payload, String sentAs) {
        try {
            long time = System.currentTimeMillis();
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(pair.privateKey());
            signature.update((purpose + "\n" + me + "\n" + time + "\n" + payload).getBytes(StandardCharsets.UTF_8));
            var key = pair.publicKey().data();
            JsonObject o = new JsonObject();
            o.addProperty("player", me.toString());
            o.addProperty("time", time);
            if (sentAs != null) o.addProperty(sentAs, payload);
            o.addProperty("signature", base64(signature.sign()));
            o.addProperty("key", base64(key.key().getEncoded()));
            o.addProperty("keyExpires", key.expiresAt().toEpochMilli());
            o.addProperty("keySignature", base64(key.keySignature()));
            return o.toString();
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String base64(byte[] bytes) {
        return Base64.getEncoder().encodeToString(bytes);
    }

    private static HttpRequest request(String path, String body) {
        return HttpRequest.newBuilder(URI.create(server + path)).timeout(Duration.ofSeconds(15))
                .header("User-Agent", "Clover").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    // ── asking about others ──────────────────────────────────────────────────

    private static void ask(Minecraft mc, long now) {
        nextAsk = now + BETWEEN_MS;
        Map<UUID, String> here = new LinkedHashMap<>();
        for (var p : mc.level.players()) here(here, p.getUUID(), p.getGameProfile().name());
        for (var p : mc.getConnection().getOnlinePlayers()) here(here, p.getProfile().id(), p.getProfile().name());
        here.remove(mc.player.getUUID());
        // Players who left are let go once there are many, so a long session does not collect lobbies.
        if (KNOWN.size() > 600) KNOWN.keySet().removeIf(id -> {
            if (here.containsKey(id)) return false;
            SharedLooks.forget(id);
            return true;
        });
        JsonObject players = new JsonObject();
        Map<UUID, String> batch = new HashMap<>();
        for (var e : here.entrySet()) {
            Known known = KNOWN.get(e.getKey());
            if (known != null && now - known.askedAt < REFRESH_MS) continue;
            players.addProperty(e.getKey().toString(), known == null ? 0 : known.version);
            batch.put(e.getKey(), e.getValue());
            KNOWN.put(e.getKey(), new Known(e.getValue(), known == null ? 0 : known.version, now));
            if (batch.size() >= BATCH) break;
        }
        if (batch.isEmpty()) return;
        JsonObject body = new JsonObject();
        body.add("players", players);
        asking = true;
        HTTP.sendAsync(request("/looks", body.toString()), HttpResponse.BodyHandlers.ofString()).thenApply(r -> {
            if (r.statusCode() != 200) throw new IllegalStateException("answered " + r.statusCode());
            return JsonParser.parseString(r.body()).getAsJsonObject().getAsJsonObject("players");
        }).whenComplete((answer, error) -> mc.execute(() -> {
            asking = false;
            unreachable = error != null;
            if (error != null) {
                LOG.warn("Other players' looks could not be fetched: {}", error.toString());
                nextAsk = System.currentTimeMillis() + askWait;
                askWait = Math.min(MAX_WAIT_MS, askWait * 2);
                batch.keySet().forEach(id -> KNOWN.computeIfPresent(id, (k, was) -> new Known(was.name, was.version, 0)));
                return;
            }
            askWait = REFRESH_MS;
            if (receiving) for (Map.Entry<String, JsonElement> e : answer.entrySet()) take(batch, e.getKey(), e.getValue());
        }));
    }

    private static void take(Map<UUID, String> asked, String key, JsonElement value) {
        try {
            UUID id = UUID.fromString(key);
            Known known = KNOWN.get(id);
            if (!asked.containsKey(id) || known == null) return;
            JsonObject o = value.getAsJsonObject();
            KNOWN.put(id, new Known(known.name, o.get("version").getAsLong(), known.askedAt));
            SharedLooks.put(id, known.name, o.getAsJsonObject("looks"));
        } catch (RuntimeException e) {
            LOG.warn("One player's looks could not be read: {}", e.toString());
        }
    }

    /**
     * Real accounts only. Hypixel's NPCs and the lines of its tab list are players too as far as
     * the game knows, but their ids are not the kind Mojang hands out.
     */
    private static void here(Map<UUID, String> here, UUID id, String name) {
        boolean account = id.version() == 4 || FabricLoader.getInstance().isDevelopmentEnvironment();
        if (account && name != null && name.matches("\\w{1,16}")) here.putIfAbsent(id, name);
    }
}
