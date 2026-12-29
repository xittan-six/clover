package com.clover.chat;

import com.clover.custom.Share;
import com.clover.hud.Pictures;
import com.clover.ui.MessagesScreen;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.item.component.ResolvableProfile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Messages between players who have Clover and are friends in it.
 *
 * They go through Clover's own server and never through the game's chat, so nothing is typed or sent on
 * Hypixel. The server only knows accounts by id: names are looked up here, so nobody can call
 * themselves someone else.
 */
public final class Chat {
    private Chat() { }

    private static final Logger LOG = LoggerFactory.getLogger("Clover messages");
    public static final int LONGEST = 400;
    private static final int KEPT = 200;
    private static final long PING_MS = 25_000, QUIET_MS = 70_000, FIRST_WAIT = 5_000, MOST_WAIT = 5 * 60_000;

    static boolean enabled = true, popups = true, pictures = true, sound = true, askable = true, keep = true;
    static double seconds = 8;

    // -- who and what ----------------------------------------------------------------------

    public enum State { FRIEND, ASKED, ASKING, BLOCKED }

    public static final class Person {
        public final UUID id;
        /** Null until it has been looked up. */
        public String name;
        /** Null for someone who isn't a friend any more. */
        public State state;
        public int unread;
        public final List<Line> lines = new ArrayList<>();
        private boolean looking;
        private ResolvableProfile face;

        Person(UUID id) { this.id = id; }

        public String shown() { return name == null ? "…" : name; }
        public ResolvableProfile face() { return face == null ? face = ResolvableProfile.createUnresolved(id) : face; }
        public long last() { return lines.isEmpty() ? 0 : lines.getLast().at; }
    }

    public enum Sent { SENDING, WAITING, THERE, FAILED }

    public static final class Line {
        public final String id, text;
        public final boolean mine, picture;
        public final long at;
        public Sent sent = Sent.SENDING;
        /** Words for why it did not go. */
        public String why = "";
        /** A picture's size once it is here; 0 until then. */
        public int w, h;
        /** One that is gone or can't be read. */
        public boolean lost;
        private boolean opening;

        Line(String id, String text, boolean mine, boolean picture, long at) {
            this.id = id;
            this.text = text;
            this.mine = mine;
            this.picture = picture;
            this.at = at;
        }

        public String key() { return "message/" + id; }
    }

    private static final Map<UUID, Person> PEOPLE = new LinkedHashMap<>();
    private static UUID me;
    private static boolean dirty;
    private static long savedAt;

    public static Person person(UUID id) { return PEOPLE.computeIfAbsent(id, Person::new); }

    /** Requests first, then friends by who wrote last. */
    public static List<Person> people() {
        return PEOPLE.values().stream().filter(p -> p.state != null).sorted(Comparator.comparing((Person p) -> switch (p.state) {
            case ASKING -> 0;
            case FRIEND -> 1;
            case ASKED -> 2;
            case BLOCKED -> 3;
        }).thenComparing(p -> -p.last()).thenComparing(p -> p.shown().toLowerCase())).toList();
    }

    public static int unread() { return PEOPLE.values().stream().filter(p -> p.state == State.FRIEND).mapToInt(p -> p.unread).sum(); }

    // -- the module ------------------------------------------------------------------------

    public static Module module() {
        return new Module("chat.messages", "Messages", "Text other Clover players. Messages, pictures and GIFs pop up at the bottom right.", "Chat & Alerts",
                () -> enabled, v -> { enabled = v; if (!v) leave(); nextTry = 0; }, List.of(
                new Setting.KeyAction("chat.messages.open", "Messages key", "Opens your messages.", "Open", () -> open(null)),
                new Setting.Toggle("Pop up new messages", "Shows them at the bottom right for a moment.", () -> popups, v -> popups = v),
                new Setting.Slider("Pop up for", "How long a message stays. Longer ones and pictures stay a little more.", 3, 20, 1, () -> seconds, v -> seconds = v, "s"),
                new Setting.Toggle("Show pictures and GIFs", "Off shows that someone sent one. Click it in Messages to see it.", () -> pictures, v -> pictures = v),
                new Setting.Toggle("Message sound", "A soft note when one comes in.", () -> sound, v -> sound = v),
                new Setting.Toggle("Friend requests", "Off, and nobody new can ask to be your friend.", () -> askable, v -> { askable = v; say("closed", null, "on", !v); }),
                new Setting.Toggle("Keep messages", "Remembers your last messages on this computer. Pictures are only kept until you close the game.", () -> keep, v -> { keep = v; dirty = true; }),
                new Setting.Note("How to use it", () -> "Type /messages, or /cmsg and a name and your message. /cr answers whoever wrote last. You both need Clover, and you both have to say yes before either can write."),
                new Setting.Note("Connection", Chat::status),
                new Setting.Note("Privacy", () -> "Messages go through Clover's own server, not Hypixel. They are deleted there once they reach your friend, or after a week. "
                        + "They are not end-to-end encrypted, so don't send passwords or anything you need to keep secret.")));
    }

    public static String status() {
        if (Share.address().isEmpty()) return "Not available in this version.";
        if (!enabled) return "Messages are turned off.";
        if (socket != null) return "Connected.";
        if (unsigned) return "Minecraft has not given your game a signing key. Restarting the game usually fixes it.";
        if (missing) return "Clover's server doesn't do messages yet. It will be tried again on its own.";
        return tries > 1 ? "Clover's server isn't answering. It will be tried again on its own." : "Connecting…";
    }

    public static boolean connected() { return socket != null; }

    public static void open(Person who) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.gui.setScreen(new MessagesScreen(mc.gui.screen() instanceof MessagesScreen ? null : mc.gui.screen(), who));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(Chat::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> { leave(); if (dirty) save(); });
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> {
            dispatcher.register(ClientCommands.literal("messages").executes(c -> { Minecraft.getInstance().schedule(() -> open(null)); return 1; }));
            dispatcher.register(ClientCommands.literal("cmsg").executes(c -> { Minecraft.getInstance().schedule(() -> open(null)); return 1; })
                    .then(ClientCommands.argument("name", StringArgumentType.word()).suggests((c, b) -> {
                        for (Person p : people()) if (p.state == State.FRIEND && p.name != null && p.name.toLowerCase().startsWith(b.getRemainingLowerCase())) b.suggest(p.name);
                        return b.buildFuture();
                    }).executes(c -> {
                        String name = StringArgumentType.getString(c, "name");
                        Minecraft.getInstance().schedule(() -> { Person p = friend(name); if (p != null) open(p); });
                        return 1;
                    }).then(ClientCommands.argument("message", StringArgumentType.greedyString()).executes(c -> {
                        Person p = friend(StringArgumentType.getString(c, "name"));
                        if (p != null) quick(p, StringArgumentType.getString(c, "message"));
                        return 1;
                    }))));
            dispatcher.register(ClientCommands.literal("cr").then(ClientCommands.argument("message", StringArgumentType.greedyString()).executes(c -> {
                Person p = lastWrote == null ? null : PEOPLE.get(lastWrote);
                if (p == null || p.state != State.FRIEND) tell("Nobody has written to you yet.");
                else quick(p, StringArgumentType.getString(c, "message"));
                return 1;
            })));
        });
    }

    private static UUID lastWrote;

    private static Person friend(String name) {
        for (Person p : PEOPLE.values()) if (p.state == State.FRIEND && name.equalsIgnoreCase(p.name)) return p;
        tell(name + " isn't in your Clover friends. Type /messages to add them.");
        return null;
    }

    private static void quick(Person p, String text) {
        send(p, text);
        tell("To " + p.shown() + ": " + text);
    }

    private static void tell(String text) {
        Minecraft.getInstance().gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal(text).withStyle(ChatFormatting.GRAY)));
    }

    // -- the connection ----------------------------------------------------------------------

    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "Clover messages");
        t.setDaemon(true);
        return t;
    });

    private static WebSocket socket;
    private static String pass;
    private static boolean connecting, unsigned, missing;
    private static int tries;
    private static long nextTry, wait = FIRST_WAIT, pinged, heard, outside;
    /** One after another: a WebSocket takes nothing new until the last has gone. */
    private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis();
        if (dirty && now - savedAt > 5000) save();
        if (!enabled || Share.address().isEmpty()) return;
        if (mc.level != null) outside = now;
        // In the menus for a while: a friend should see that you aren't there.
        else if (now - outside > 60_000) { leave(); return; }
        if (mc.player == null) return;
        UUID id = mc.getUser().getProfileId();
        if (!id.equals(me)) {
            leave();
            me = id;
            pass = null;
            load();
        }
        if (socket != null) {
            if (now - heard > QUIET_MS) lost(socket, "it went quiet");
            else if (now - pinged > PING_MS) {
                pinged = now;
                raw("ping");
            }
        } else if (!connecting && now >= nextTry) connect(mc);
        for (Person p : PEOPLE.values()) if (p.state != null && p.name == null && !p.looking) look(mc, p);
    }

    private static void connect(Minecraft mc) {
        connecting = true;
        tries++;
        UUID who = me;
        CompletableFuture<String> ticket = pass != null ? CompletableFuture.completedFuture(pass)
                : Share.proof(who, "clover-chat", "join").thenCompose(proof -> HTTP.sendAsync(
                        HttpRequest.newBuilder(URI.create(Share.address() + "/chat/join")).timeout(Duration.ofSeconds(15)).header("User-Agent", "Clover")
                                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(proof)).build(),
                        HttpResponse.BodyHandlers.ofString())).thenApply(r -> {
                    if (r.statusCode() != 200) throw new IllegalStateException("answered " + r.statusCode());
                    return JsonParser.parseString(r.body()).getAsJsonObject().get("pass").getAsString();
                });
        ticket.thenCompose(p -> HTTP.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(15))
                .header("User-Agent", "Clover").header("X-Clover-Player", who.toString()).header("X-Clover-Pass", p)
                .buildAsync(URI.create(Share.address().replaceFirst("^http", "ws") + "/chat/live"), new Ears()).thenApply(s -> Map.entry(p, s)))
                .whenComplete((ok, error) -> mc.execute(() -> {
                    connecting = false;
                    if (error != null) {
                        String why = String.valueOf(error);
                        unsigned = why.contains("no key");
                        missing = why.contains("answered 404");
                        // An old pass is the likeliest reason, and a new one costs nothing.
                        pass = null;
                        again();
                        LOG.warn("Not connected: {}", why);
                        return;
                    }
                    if (!enabled || !who.equals(me)) {
                        ok.getValue().abort();
                        return;
                    }
                    pass = ok.getKey();
                    socket = ok.getValue();
                    sending = CompletableFuture.completedFuture(null);
                    pinged = heard = System.currentTimeMillis();
                    unsigned = missing = false;
                    tries = 0;
                }));
    }

    private static void again() {
        nextTry = System.currentTimeMillis() + wait + ThreadLocalRandom.current().nextLong(wait / 2);
        wait = Math.min(MOST_WAIT, wait * 2);
    }

    private static void lost(WebSocket which, String why) {
        if (which != socket) return;
        LOG.info("Disconnected: {}", why);
        socket.abort();
        socket = null;
        again();
        // Whatever was on its way may or may not have got there.
        for (Person p : PEOPLE.values()) for (Line l : p.lines) if (l.mine && !l.picture && l.sent == Sent.SENDING) fail(l, "Not sent, the connection dropped");
    }

    private static void leave() {
        if (socket == null) return;
        WebSocket was = socket;
        socket = null;
        was.sendClose(WebSocket.NORMAL_CLOSURE, "").whenComplete((s, e) -> was.abort());
    }

    private static void raw(String text) {
        WebSocket to = socket;
        if (to != null) sending = sending.handle((a, b) -> null).thenCompose(a -> to.sendText(text, true));
    }

    private static void say(String what, UUID who, Object... more) {
        JsonObject o = new JsonObject();
        o.addProperty("t", what);
        if (who != null) o.addProperty("who", who.toString());
        for (int i = 0; i < more.length; i += 2) {
            if (more[i + 1] instanceof Boolean b) o.addProperty((String) more[i], b);
            else o.addProperty((String) more[i], (String) more[i + 1]);
        }
        raw(o.toString());
    }

    private static final class Ears implements WebSocket.Listener {
        private final StringBuilder text = new StringBuilder();

        @Override
        public CompletionStage<?> onText(WebSocket from, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String whole = text.toString();
                text.setLength(0);
                // The first of these can come before the game's thread knows it is connected, and it runs them in order.
                Minecraft.getInstance().execute(() -> hear(from, whole));
            }
            from.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket from, int code, String reason) {
            Minecraft.getInstance().execute(() -> {
                // Opened by the same account in another game: two would push each other out for ever.
                if (code == 4000 && from == socket) wait = MOST_WAIT;
                lost(from, code + " " + reason);
            });
            return null;
        }

        @Override
        public void onError(WebSocket from, Throwable error) {
            Minecraft.getInstance().execute(() -> lost(from, String.valueOf(error)));
        }
    }

    // -- what the server says -------------------------------------------------------------------

    private static void hear(WebSocket from, String text) {
        // Its hello can overtake the line that says it is connected.
        if (socket == null && enabled && connecting) {
            Minecraft.getInstance().schedule(() -> hear(from, text));
            return;
        }
        if (from != socket) return;
        heard = System.currentTimeMillis();
        if (text.equals("pong")) return;
        try {
            JsonObject o = JsonParser.parseString(text).getAsJsonObject();
            Person who = o.has("who") && !o.get("who").isJsonNull() ? person(UUID.fromString(o.get("who").getAsString())) : null;
            switch (o.get("t").getAsString()) {
                case "hello" -> {
                    wait = FIRST_WAIT;
                    JsonObject people = o.getAsJsonObject("people");
                    for (Person p : PEOPLE.values()) if (!people.has(p.id.toString())) p.state = null;
                    for (var e : people.entrySet()) person(UUID.fromString(e.getKey())).state = state(e.getValue());
                    if (o.get("closed").getAsBoolean() == askable) say("closed", null, "on", !askable);
                }
                case "person" -> {
                    State was = who.state;
                    who.state = state(o.get("state"));
                    if (who.state == null) who.unread = 0;
                    if (who.state == State.ASKING && was != State.ASKING) called(who, p -> Popups.note(p, "Wants to be friends. Type /messages to answer."));
                    if (who.state == State.FRIEND && was == State.ASKED) called(who, p -> Popups.note(p, "You are now friends. Say hi!"));
                }
                case "message" -> message(who, o);
                case "sent" -> {
                    String id = o.get("id").getAsString();
                    for (Line l : who.lines) if (l.mine && l.id.equals(id)) {
                        if (o.has("error")) fail(l, words(o.get("error").getAsString()));
                        else l.sent = o.has("there") && o.get("there").getAsBoolean() ? Sent.THERE : Sent.WAITING;
                    }
                }
                case "no" -> notice(who == null ? "That didn't work" : switch (o.get("why").getAsString()) {
                    case "none" -> who.shown() + " hasn't used Clover's messages yet";
                    case "closed" -> who.shown() + " isn't taking friend requests";
                    case "full" -> "There is no room for more friends";
                    case "slow" -> "That's a lot of requests. Try again later";
                    default -> who.shown() + " took their request back";
                });
                default -> { }
            }
        } catch (RuntimeException e) {
            LOG.warn("Not understood: {}", e.toString());
        }
    }

    private static State state(JsonElement e) {
        if (e == null || e.isJsonNull()) return null;
        return switch (e.getAsString()) {
            case "friend" -> State.FRIEND;
            case "asked" -> State.ASKED;
            case "asking" -> State.ASKING;
            case "blocked" -> State.BLOCKED;
            default -> null;
        };
    }

    private static String words(String error) {
        return switch (error) {
            case "friend" -> "Not sent, you aren't friends any more";
            case "slow" -> "Not sent, that was too many at once";
            case "full" -> "Not sent, too much is waiting for them";
            default -> "Not sent";
        };
    }

    private static void message(Person who, JsonObject o) {
        String id = o.get("id").getAsString();
        boolean picture = o.has("picture") && !o.get("picture").isJsonNull();
        if (who.state != State.FRIEND || !id.matches("[a-z0-9]{8,32}")) return;
        for (Line l : who.lines) if (!l.mine && l.id.equals(id)) {
            // Sent again because the server never heard that it came.
            if (!l.picture || l.w > 0 || l.lost) say("got", who.id, "id", id);
            return;
        }
        String text = o.get("text").getAsString().replaceAll("[\\p{Cntrl}§]", " ");
        Line line = new Line(id, text, false, picture, o.get("at").getAsLong());
        add(who, line);
        lastWrote = who.id;
        if (!(Minecraft.getInstance().gui.screen() instanceof MessagesScreen s) || !s.reading(who)) who.unread++;
        if (!picture) say("got", who.id, "id", id);
        if (picture && pictures) see(who, line, () -> arrived(who, line));
        else arrived(who, line);
    }

    private static void arrived(Person who, Line line) {
        if (Minecraft.getInstance().gui.screen() instanceof MessagesScreen s && s.reading(who)) return;
        if (sound) Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_CHIME.value(), 1.5f, .5f));
        if (popups) called(who, p -> Popups.line(p, line));
    }

    private static void add(Person who, Line line) {
        who.lines.add(line);
        while (who.lines.size() > KEPT) forget(who.lines.removeFirst());
        dirty = true;
    }

    private static void forget(Line line) { if (line.w > 0) Pictures.letGo(line.key()); }

    private static void fail(Line line, String why) {
        line.sent = Sent.FAILED;
        line.why = why;
    }

    /** Fetches a picture that was sent to you. */
    public static void see(Person who, Line line, Runnable then) {
        if (line.opening || line.w > 0 || line.lost || line.mine || pass == null) return;
        line.opening = true;
        JsonObject o = new JsonObject();
        o.addProperty("from", who.id.toString());
        o.addProperty("id", line.id);
        HTTP.sendAsync(request("/chat/open").header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(o.toString())).build(),
                HttpResponse.BodyHandlers.ofByteArray()).thenApplyAsync(r -> {
            try {
                if (r.statusCode() != 200) throw new IOException("answered " + r.statusCode());
                Picture.check(r.body());
                return Pictures.hold(line.key(), r.body());
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, WORKER).whenComplete((size, error) -> Minecraft.getInstance().execute(() -> {
            line.opening = false;
            if (error != null) {
                LOG.warn("A picture did not come: {}", error.toString());
                // It can be tried again unless it is the picture itself that is no good.
                line.lost = String.valueOf(error).contains("404") || String.valueOf(error).contains("picture");
                if (line.lost) say("got", who.id, "id", line.id);
            } else {
                line.w = size[0];
                line.h = size[1];
                say("got", who.id, "id", line.id);
            }
            if (then != null) then.run();
        }));
    }

    private static HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(Share.address() + path)).timeout(Duration.ofSeconds(40)).header("User-Agent", "Clover")
                .header("X-Clover-Player", me.toString()).header("X-Clover-Pass", pass);
    }

    // -- what you do --------------------------------------------------------------------------------

    private static String notice = "";
    private static long noticeAt;

    static void notice(String text) {
        notice = text;
        noticeAt = System.currentTimeMillis();
    }

    /** What the last thing you did came to, for a few seconds. */
    public static String notice() { return System.currentTimeMillis() - noticeAt < 6000 ? notice : ""; }

    static String id() {
        StringBuilder out = new StringBuilder();
        java.security.SecureRandom random = new java.security.SecureRandom();
        for (int i = 0; i < 16; i++) out.append(Character.forDigit(random.nextInt(36), 36));
        return out.toString();
    }

    /** Sends a message; one that is only a link to a picture goes as the picture. */
    public static void send(Person to, String text) {
        text = text.replaceAll("[\\p{Cntrl}§]", " ").trim();
        if (text.isEmpty()) return;
        if (Picture.link(text)) {
            String link = text;
            picture(to, () -> Picture.fetch(HTTP, link), "Couldn't get a picture from that link");
            return;
        }
        if (text.length() > LONGEST) text = text.substring(0, LONGEST);
        Line line = new Line(id(), text, true, false, System.currentTimeMillis());
        add(to, line);
        if (socket == null) fail(line, "Not sent, you aren't connected");
        else say("send", to.id, "id", line.id, "text", text);
    }

    private interface Source { byte[] get() throws IOException, InterruptedException; }

    public static void file(Person to, Path file) {
        picture(to, () -> {
            if (Files.size(file) > 40L << 20) throw new IOException("bigger than 40 MB");
            return Files.readAllBytes(file);
        }, "Couldn't read that file");
    }

    /** The picture that was copied, if one was. */
    public static boolean paste(Person to) {
        byte[] copied = Picture.copied();
        if (copied == null) return false;
        picture(to, () -> copied, "");
        return true;
    }

    private static void picture(Person to, Source from, String failed) {
        if (socket == null || pass == null) {
            notice("You aren't connected, so that wasn't sent");
            return;
        }
        Line line = new Line(id(), "", true, true, System.currentTimeMillis());
        add(to, line);
        HttpRequest.Builder request = request("/chat/picture").header("X-Clover-To", to.id.toString()).header("X-Clover-Id", line.id)
                .header("X-Clover-Text", URLEncoder.encode(line.text, StandardCharsets.UTF_8).replace("+", "%20"));
        Minecraft mc = Minecraft.getInstance();
        WORKER.execute(() -> {
            String why = failed;
            try {
                byte[] got = from.get();
                why = "";
                byte[] bytes = Picture.ready(got);
                int[] size = Pictures.hold(line.key(), bytes);
                mc.execute(() -> { line.w = size[0]; line.h = size[1]; });
                why = "Not sent, Clover's server isn't answering";
                var answer = HTTP.send(request.POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString());
                mc.execute(() -> {
                    if (answer.statusCode() == 200) line.sent = Sent.WAITING;
                    else fail(line, words(answer.statusCode() == 429 ? "slow" : answer.statusCode() == 409 ? JsonParser.parseString(answer.body()).getAsJsonObject().get("error").getAsString() : ""));
                });
            } catch (Exception e) {
                String words = why.isEmpty() ? e.getMessage() : why;
                LOG.warn("A picture was not sent: {}", e.toString());
                mc.execute(() -> { fail(line, words); if (line.w == 0) line.lost = true; });
            }
        });
    }

    /** Asks someone to be friends, or says yes to them. */
    public static void befriend(Person who) {
        if (socket == null) notice("You aren't connected yet");
        else say("add", who.id);
    }

    public static void remove(Person who) { part(who, "remove"); }
    public static void block(Person who) { part(who, "block"); }
    public static void unblock(Person who) { part(who, "unblock"); }

    private static void part(Person who, String how) {
        if (socket == null) {
            notice("You aren't connected yet");
            return;
        }
        say(how, who.id);
        who.lines.forEach(Chat::forget);
        who.lines.clear();
        who.unread = 0;
        Popups.drop(who);
        dirty = true;
    }

    // -- names -------------------------------------------------------------------------------------------

    /** Only ever asked for on another thread. A test puts its own here, since these need Mojang. */
    static Function<String, Optional<GameProfile>> byName = name -> Minecraft.getInstance().services().profileResolver().fetchByName(name);
    static Function<UUID, Optional<GameProfile>> byId = id -> Minecraft.getInstance().services().profileResolver().fetchById(id);

    private static void look(Minecraft mc, Person p) {
        p.looking = true;
        var here = mc.getConnection() == null ? null : mc.getConnection().getPlayerInfo(p.id);
        if (here != null) {
            named(p, here.getProfile().name());
            return;
        }
        CompletableFuture.supplyAsync(() -> byId.apply(p.id), WORKER).whenComplete((found, error) -> mc.execute(() -> {
            if (error == null && found.isPresent()) named(p, found.get().name());
            // Tried again when the game is next started; until then they are known by their id.
            else named(p, p.id.toString().substring(0, 8));
        }));
    }

    private static final Map<Person, List<Consumer<Person>>> WHEN_NAMED = new LinkedHashMap<>();

    private static void named(Person p, String name) {
        p.name = name;
        p.looking = false;
        dirty = true;
        List<Consumer<Person>> then = WHEN_NAMED.remove(p);
        if (then != null) then.forEach(t -> t.accept(p));
    }

    /** Once their name is known: a popup from "…" would be no use. */
    private static void called(Person p, Consumer<Person> then) {
        if (p.name != null) then.accept(p);
        else WHEN_NAMED.computeIfAbsent(p, k -> new ArrayList<>()).add(then);
    }

    public static void add(String name, Consumer<Person> then) {
        Minecraft mc = Minecraft.getInstance();
        if (!name.matches("\\w{1,16}")) {
            notice("That isn't a Minecraft name");
            return;
        }
        notice("Looking for " + name + "…");
        CompletableFuture.supplyAsync(() -> byName.apply(name), WORKER).whenComplete((found, error) -> mc.execute(() -> {
            if (error != null || found.isEmpty()) {
                notice("There is no player called " + name);
                return;
            }
            if (found.get().id().equals(me)) {
                notice("That's you");
                return;
            }
            Person p = person(found.get().id());
            named(p, found.get().name());
            if (p.state == State.FRIEND) notice(p.name + " is already your friend");
            else if (p.state == State.BLOCKED) notice("You blocked " + p.name + ". Unblock them first");
            else {
                notice(p.state == State.ASKING ? "You are now friends" : "Asked " + p.name + " to be friends");
                befriend(p);
            }
            then.accept(p);
        }));
    }

    // -- keeping them -----------------------------------------------------------------------------------------

    private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve("messages-" + me + ".json"); }

    private static void load() {
        PEOPLE.values().forEach(p -> p.lines.forEach(Chat::forget));
        PEOPLE.clear();
        WHEN_NAMED.clear();
        Popups.clear();
        lastWrote = null;
        try {
            if (!Files.exists(file())) return;
            for (var e : JsonParser.parseString(Files.readString(file())).getAsJsonObject().entrySet()) {
                JsonObject o = e.getValue().getAsJsonObject();
                Person p = person(UUID.fromString(e.getKey()));
                p.unread = o.get("unread").getAsInt();
                for (JsonElement l : o.getAsJsonArray("lines")) {
                    JsonObject x = l.getAsJsonObject();
                    Line line = new Line(x.get("id").getAsString(), x.get("text").getAsString(), x.get("mine").getAsBoolean(), x.get("picture").getAsBoolean(), x.get("at").getAsLong());
                    line.sent = Sent.WAITING;
                    line.lost = line.picture && !x.has("unseen");
                    p.lines.add(line);
                }
            }
        } catch (Exception e) {
            LOG.warn("Old messages unreadable: {}", e.toString());
        }
    }

    private static void save() {
        dirty = false;
        savedAt = System.currentTimeMillis();
        if (me == null) return;
        JsonObject all = new JsonObject();
        if (keep) for (Person p : PEOPLE.values()) {
            if (p.lines.isEmpty()) continue;
            JsonObject o = new JsonObject();
            o.addProperty("unread", p.unread);
            JsonArray lines = new JsonArray();
            for (Line l : p.lines) {
                if (l.mine && l.sent == Sent.FAILED) continue;
                JsonObject x = new JsonObject();
                x.addProperty("id", l.id);
                x.addProperty("text", l.text);
                x.addProperty("mine", l.mine);
                x.addProperty("picture", l.picture);
                x.addProperty("at", l.at);
                // Still on the server, so it can be fetched another day.
                if (l.picture && !l.mine && l.w == 0 && !l.lost) x.addProperty("unseen", true);
                lines.add(x);
            }
            o.add("lines", lines);
            all.add(p.id.toString(), o);
        }
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), all.toString());
        } catch (IOException e) {
            LOG.warn("Messages not saved: {}", e.toString());
        }
    }

    /** They have been read. */
    public static void read(Person p) {
        if (p.unread == 0) return;
        p.unread = 0;
        dirty = true;
    }

}
