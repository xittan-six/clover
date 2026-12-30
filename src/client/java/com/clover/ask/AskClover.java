package com.clover.ask;

import com.clover.ui.AskScreen;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

/** Ask Clover: type a question about SkyBlock and get the answer. */
public final class AskClover {
    private static final String ID = "tools.ask";
    private static final int RECENT = 6;
    private static boolean enabled = true, wiki = true, compact;
    /** Where the small window is, as shares of the space it can move in. */
    private static float atX = .5f, atY = .22f;

    /** What was asked since the game started, the newest first. */
    private static final List<String> ASKED = new ArrayList<>();

    private AskClover() {
    }

    public static Module module() {
        return new Module(ID, "Ask Clover", "Ask how to get an item, what it costs, or how anything in SkyBlock works.", "General",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.KeyAction(ID + ".open", "Ask key", "Opens the question box.", "Open", () -> open(null)),
                new Setting.Toggle("Compact", "A small window with the short answer, which leaves the game in view. Drag it by its top edge.", () -> compact, v -> compact = v),
                new Setting.Note("How to use it", () -> "Type /ask and your question, such as /ask how to get Glacial Scythe the fastest way. "
                        + "It knows recipes, shops, drops, prices, where people are and what farming makes, and reads the SkyBlock wiki for the rest. Your farming fortune comes from the Stats widget in the tab list, so turn that on in /tablist."),
                new Setting.Toggle("Wiki answers", "Adds what the SkyBlock wiki says, and answers from it when Clover doesn't know.", () -> wiki, v -> wiki = v),
                new Setting.Note("The wiki", () -> "It is the Hypixel SkyBlock Wiki, hypixelskyblock.minecraft.wiki, written by players and shared under CC BY-NC-SA 3.0. "
                        + "Its pages are looked up only when you ask, so the words of your question go to the wiki and nowhere else. Type wiki and a name, such as /ask wiki Kuudra, to read a page here."),
                new Setting.Note("Ironman and other profiles", () -> "Clover sees which kind of profile you're on. Ironman, Stranded and Bingo get answers without the Bazaar and Auction House, "
                        + "with everything there is to gather yourself. Add \"on ironman\" or \"on a normal profile\" to a question to ask about the other kind."),
                new Setting.Note("Where prices come from", () -> "The Bazaar and NPC prices are Hypixel's own. Auction prices are from SkyCofl, sky.coflnet.com. "
                        + "They're looked up only when you ask, by the item's name.")));
    }

    public static boolean enabled() { return enabled; }

    static boolean wiki() { return wiki; }

    public static boolean compact() { return compact; }
    public static void compact(boolean on) { compact = on; }
    public static float atX() { return atX; }
    public static float atY() { return atY; }
    public static void at(float x, float y) {
        atX = Math.clamp(x, 0f, 1f);
        atY = Math.clamp(y, 0f, 1f);
    }

    public static void save(Properties p) { p.setProperty("ask.at", atX + " " + atY); }

    public static void load(Properties p) {
        String[] s = p.getProperty("ask.at", "").split(" ");
        try {
            if (s.length == 2) at(Float.parseFloat(s[0]), Float.parseFloat(s[1]));
        } catch (NumberFormatException e) {
            // A broken line leaves it where it starts.
        }
    }

    public static void init() { FortuneSeen.init(); }

    /** Opens the question box, with the answer to {@code question} if there is one. */
    public static void open(String question) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.gui.setScreen(new AskScreen(mc.gui.screen(), question));
    }

    /** Reads the item lists ahead of the first question, since that takes a moment. */
    public static CompletableFuture<Void> ready() {
        Market.refresh();
        return CompletableFuture.runAsync(() -> Names.items(List.of("clover")));
    }

    public static List<String> recent() { return List.copyOf(ASKED); }

    public static void asked(String question) {
        ASKED.removeIf(q -> q.equalsIgnoreCase(question));
        ASKED.addFirst(question);
        if (ASKED.size() > RECENT) ASKED.removeLast();
    }
}
