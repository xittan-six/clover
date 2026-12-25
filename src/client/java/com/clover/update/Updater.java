package com.clover.update;

import com.clover.hud.Toast;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.CustomValue;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.ZipFile;

/**
 * Keeps Clover up to date from its GitHub releases.
 *
 * Asks GitHub for the newest release when the game starts and every so often while it runs,
 * downloads its jar, tells the player a restart will install it, and hands over to
 * {@link Swap} when the game closes. Nothing about the player is sent. A download is only used if
 * it matches the checksum GitHub lists, is Clover, is newer, and is for this Minecraft version.
 */
public final class Updater {
    private Updater() { }

    private static final Logger LOG = LoggerFactory.getLogger("Clover updates");
    private static final int MAX_BYTES = 32 << 20;
    private static final String CLOVER = "clover";
    /** GitHub allows 60 questions an hour from one address, shared by everyone behind it. */
    private static final long EVERY_MS = 15 * 60_000;

    private static String api = "https://api.github.com", site = "https://github.com";
    private static boolean check = true, install = true;
    private static volatile boolean busy;
    /** Asked for by hand, so the answer is shown even when there is nothing new. */
    private static volatile boolean asked;
    private static long nextCheck;
    /** The last version the player was told is out, so checking again does not repeat it. */
    private static String told = "";

    /** A message for the player, shown once they are in a world with no menu open. {@code chat} may be empty. */
    private record Note(String title, String detail, String chat) { }
    private static volatile Note note;

    private record Download(Path file, String version) { }
    private static volatile Download ready;

    public static Module module() {
        return new Module("clover.updates", "Updates", "Gets new versions of Clover from GitHub.", "General",
                () -> check, v -> check = v, List.of(
                new Setting.Toggle("Install by itself", "Downloads a new version and swaps it in when you restart. Off only tells you about it.",
                        () -> install, v -> install = v),
                new Setting.Action("Check for updates", "Looks for a new version now.", "Check", () -> {
                    asked = true;
                    begin();
                })));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Updater::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> handOver());
    }

    private static void tick(Minecraft mc) {
        // First on the first tick rather than at launch, when the settings have been read.
        if (check && System.currentTimeMillis() >= nextCheck) {
            nextCheck = System.currentTimeMillis() + EVERY_MS;
            begin();
        }
        Note now = note;
        if (now == null || mc.player == null || mc.gui.screen() != null) return;
        note = null;
        Toast.big(now.title(), now.detail());
        if (!now.chat().isEmpty())
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal(now.chat()).withStyle(ChatFormatting.GRAY)));
    }

    /** The version a restart will install, or empty when there is none. */
    public static String waiting() {
        Download download = ready;
        return download == null || !install || !check ? "" : download.version();
    }

    private static ModContainer clover() {
        return FabricLoader.getInstance().getModContainer(CLOVER).orElseThrow();
    }

    /** "owner/name", set when Clover is built. Empty in a build that has nowhere to update from. */
    private static String repository() {
        CustomValue value = clover().getMetadata().getCustomValue("clover:repository");
        return value == null ? "" : value.getAsString();
    }

    /** The jar Clover is running from, or null when run from its source folder. */
    private static Path jar() {
        ModOrigin origin = clover().getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path path = origin.getPaths().getFirst().toAbsolutePath();
        return Files.isRegularFile(path) && path.toString().endsWith(".jar") ? path : null;
    }

    private static void begin() {
        String repository = repository();
        if (busy || repository.isEmpty()) return;
        busy = true;
        Thread.ofVirtual().name("Clover updates").start(() -> {
            try {
                look(repository);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                LOG.warn("Could not check for updates: {}", e.toString());
                if (asked) note = new Note("Updates", "Could not check", "");
            } finally {
                asked = false;
                busy = false;
            }
        });
    }

    private static void look(String repository) throws Exception {
        try (HttpClient http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL)
                .connectTimeout(Duration.ofSeconds(15)).build()) {
            HttpResponse<String> reply = http.send(request(api + "/repos/" + repository + "/releases/latest"), HttpResponse.BodyHandlers.ofString());
            if (reply.statusCode() != 200) throw new IOException("GitHub answered " + reply.statusCode());
            JsonObject release = JsonParser.parseString(reply.body()).getAsJsonObject();
            String name = release.get("tag_name").getAsString().replaceFirst("^v", "");
            Version current = clover().getMetadata().getVersion();
            if (Version.parse(name).compareTo(current) <= 0) {
                if (asked) note = new Note("Clover " + current.getFriendlyString(), "Up to date", "");
                return;
            }
            Note restart = new Note("Clover " + name, "Restart to update", name + " is ready. Restart Minecraft when it suits you to install it.");
            if (ready != null && ready.version().equals(name)) {
                if (asked) note = restart;
                return;
            }
            if (!install || jar() == null) {
                if (asked || !told.equals(name)) note = new Note("Clover " + name, "Out now", name + " is out on GitHub.");
                told = name;
                return;
            }
            JsonObject asset = asset(release, "clover-" + name + ".jar");
            String url = asset.get("browser_download_url").getAsString(), digest = asset.get("digest").getAsString();
            if (!url.startsWith(site + "/" + repository + "/releases/download/")) throw new IOException("Unexpected download address");
            // Under its own name, so a bad download never replaces a good one that is waiting.
            Path file = FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("update").resolve("clover-" + name + ".download");
            fetch(http, url, digest, file);
            try {
                verify(file, current);
            } catch (Exception e) {
                Files.deleteIfExists(file);
                throw e;
            }
            Download before = ready;
            ready = new Download(file, name);
            note = restart;
            if (before != null) Files.deleteIfExists(before.file());
        }
    }

    private static HttpRequest request(String url) {
        return HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "Clover-Updater").timeout(Duration.ofMinutes(2)).build();
    }

    private static JsonObject asset(JsonObject release, String name) throws IOException {
        for (JsonElement e : release.getAsJsonArray("assets"))
            if (e.getAsJsonObject().get("name").getAsString().equals(name)) return e.getAsJsonObject();
        throw new IOException("The release has no " + name);
    }

    private static void fetch(HttpClient http, String url, String digest, Path file) throws Exception {
        HttpResponse<InputStream> reply = http.send(request(url), HttpResponse.BodyHandlers.ofInputStream());
        byte[] bytes;
        try (InputStream in = reply.body()) {
            if (reply.statusCode() != 200) throw new IOException("The download answered " + reply.statusCode());
            bytes = in.readNBytes(MAX_BYTES + 1);
        }
        if (bytes.length > MAX_BYTES) throw new IOException("The download is too large");
        String sum = "sha256:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        if (!sum.equals(digest)) throw new IOException("The download does not match its checksum");
        Files.createDirectories(file.getParent());
        Files.write(file, bytes);
    }

    /** A jar Fabric would refuse to load would stop the game from starting, so look inside first. */
    private static void verify(Path file, Version current) throws Exception {
        JsonObject mod;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            var entry = zip.getEntry("fabric.mod.json");
            if (entry == null) throw new IOException("The download is not a mod");
            mod = JsonParser.parseString(new String(zip.getInputStream(entry).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        }
        if (!mod.get("id").getAsString().equals(CLOVER)) throw new IOException("The download is not Clover");
        if (Version.parse(mod.get("version").getAsString()).compareTo(current) <= 0) throw new IOException("The download is not newer");
        for (var need : mod.getAsJsonObject("depends").entrySet()) {
            String id = need.getKey();
            var have = FabricLoader.getInstance().getModContainer(id.equals("fabric") ? "fabric-api" : id);
            if (have.isEmpty() || !VersionPredicate.parse(need.getValue().getAsString()).test(have.get().getMetadata().getVersion()))
                throw new IOException("The new version needs " + id + " " + need.getValue().getAsString());
        }
    }

    /** Starts {@link Swap} from a copy of its own class, so that it holds neither jar open. */
    private static void handOver() {
        Download download = ready;
        Path running = jar();
        if (download == null || !install || !check || running == null) return;
        try {
            Path helper = download.file().getParent().resolve("helper"), code = helper.resolve("com/clover/update/Swap.class");
            Files.createDirectories(code.getParent());
            try (InputStream in = Updater.class.getResourceAsStream("Swap.class")) {
                Files.copy(in, code, StandardCopyOption.REPLACE_EXISTING);
            }
            String java = ProcessHandle.current().info().command().orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString());
            new ProcessBuilder(java, "-cp", helper.toString(), "com.clover.update.Swap", Long.toString(ProcessHandle.current().pid()),
                    running.toString(), download.file().toString(), running.resolveSibling("clover-" + download.version() + ".jar").toString())
                    .redirectErrorStream(true).redirectOutput(helper.resolve("log.txt").toFile()).start();
        } catch (IOException e) {
            LOG.warn("Could not install the update: {}", e.toString());
        }
    }
}
