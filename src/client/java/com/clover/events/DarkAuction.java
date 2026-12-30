package com.clover.events;

import com.clover.SkyBlock;
import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.Toast;
import com.clover.hud.TrackerHud;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How long until the next Dark Auction.
 *
 * It opens at midnight of every third SkyBlock day. A SkyBlock day is 20 minutes, so that is once an
 * hour, always 55 minutes past the hour in UTC.
 */
public final class DarkAuction {
    private DarkAuction() { }

    private static final String ID = "hud.darkAuction";
    private static final long HOUR = 3_600_000, PAST = 55 * 60_000L, MINUTE = 60_000;
    /** How long the readout says it is starting before it counts to the next one. */
    private static final long STARTING = 30_000;
    /** A bigger step than this is a lag spike or a change of clock, and old news by then. */
    private static final long STEP = 10_000;
    /** What the doorman wants to see in your purse. The bank doesn't count. */
    private static final long ENTRY = 400_000;
    private static final int GOLD = 0xFFFFAA00, PURPLE = 0xFFC77DFF;
    private static final Pattern PURSE = Pattern.compile("^(?:Purse|Piggy): ([\\d,]+)");
    private static final DateTimeFormatter H12 = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH), H24 = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final String CHAT = "Chat", POPUP = "Small popup", BIG = "Big text", T12 = "12 hour", T24 = "24 hour";

    private static boolean enabled = true, details = true, early = true, opening = true, rich, dungeons;
    private static double show = 60, before = 5;
    private static String how = CHAT, hours = T12;
    private static LongSupplier clock = System::currentTimeMillis;
    private static long last = -1;

    public static Module module() {
        return new Module(ID, "Dark Auction Timer", "Counts down to the next Dark Auction and warns you before it.", "HUD",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Show it before", "At 60 minutes it always shows.", 1, 60, 1, () -> show, v -> show = v, " min"),
                new Setting.Toggle("Details", "Also when it opens on your clock, and your purse.", () -> details, v -> details = v),
                new Setting.Choice("Clock", "How the opening time is written.", List.of(T12, T24), () -> hours, v -> hours = v),
                new Setting.Toggle("Warn me early", "Tells you while there is time to get there.", () -> early, v -> early = v),
                new Setting.Slider("Warn me at", "This long before it opens.", 1, 30, 1, () -> before, v -> before = v, " min"),
                new Setting.Toggle("Tell me when it opens", "Once more when it starts.", () -> opening, v -> opening = v),
                new Setting.Choice("Tell me with", "Where the news shows up.", List.of(CHAT, POPUP, BIG), () -> how, v -> how = v),
                new Setting.Toggle("Only with enough coins", "No warning with less than 400,000 coins in your purse.", () -> rich, v -> rich = v),
                new Setting.Toggle("In dungeons too", "The timer and its warnings also during a dungeon.", () -> dungeons, v -> dungeons = v),
                new Setting.Note("Where it is", () -> "Sirius stands in the Wilderness in the Hub, at 91, 75, 176, when it opens. You need 400,000 coins in your purse to get in. "
                        + "The timer goes by your computer's clock, so that has to be right."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Dark Auction", .01f, .02f, () -> enabled && open() && (starting() || left() <= show * MINUTE), DarkAuction::draw);
        ClientTickEvents.END_CLIENT_TICK.register(DarkAuction::tick);
    }

    /** Where the timer is of use. Bingo profiles can't get in. */
    private static boolean open() {
        return SkyBlock.here() && SkyBlock.mode() != SkyBlock.Mode.BINGO
                && (dungeons || SkyBlock.sidebar().stream().noneMatch(l -> l.contains("The Catacombs (")));
    }

    static long left() { return HOUR - Math.floorMod(clock.getAsLong() - PAST, HOUR); }
    private static boolean starting() { return HOUR - left() < STARTING; }

    /** Coins in the purse, or -1 while the sidebar doesn't say. */
    private static long purse() {
        List<String> now = SkyBlock.sidebar();
        if (now != read) {
            read = now;
            purse = look(now);
        }
        return purse;
    }

    private static List<String> read;
    private static long purse = -1, writtenFor = -1;
    private static String written = "", writtenAs = "";

    /** When it opens on your clock. Written once for each auction, not once a frame. */
    private static String opens(long at) {
        if (at != writtenFor || !hours.equals(writtenAs)) {
            writtenFor = at;
            writtenAs = hours;
            written = (hours.equals(T24) ? H24 : H12).format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()));
        }
        return written;
    }

    private static long look(List<String> lines) {
        for (String line : lines) {
            Matcher m = PURSE.matcher(line.trim());
            if (m.find()) try {
                return Long.parseLong(m.group(1).replace(",", ""));
            } catch (NumberFormatException e) {
                return -1;
            }
        }
        return -1;
    }

    private static void tick(Minecraft mc) {
        if (!enabled || mc.level == null || mc.player == null || !open()) {
            last = -1;
            return;
        }
        long now = clock.getAsLong(), was = last;
        last = now;
        if (was < 0 || now <= was || now - was > STEP || SkyBlock.place().contains("Dark Auction")) return;
        long next = now + left(), warn = next - (long) (before * MINUTE), start = next - HOUR;
        if (opening && was < start) news(mc, true);
        else if (early && was < warn && now >= warn) news(mc, false);
    }

    private static void news(Minecraft mc, boolean now) {
        long purse = purse();
        boolean poor = purse >= 0 && purse < ENTRY;
        if (poor && rich) return;
        int min = (int) before;
        String when = now ? "is open now" : "opens in " + min + (min == 1 ? " minute" : " minutes");
        String more = poor ? "You need 400k in your purse, you have " + Hud.compact(purse) : "In the Hub's Wilderness, by Sirius";
        switch (how) {
            case POPUP -> Toast.changed("Dark Auction " + when, more);
            case BIG -> Alerts.show("DARK AUCTION", (now ? "Open now" : "Opens in " + min + (min == 1 ? " minute" : " minutes")) + (poor ? ", needs 400k in your purse" : ""), PURPLE);
            default -> mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withColor(Theme.accent() & 0xFFFFFF)
                    .append(Component.literal("The ").withColor(0xAAAAAA))
                    .append(Component.literal("Dark Auction").withColor(PURPLE & 0xFFFFFF))
                    .append(Component.literal(" " + when + ". ").withColor(0xAAAAAA))
                    .append(Component.literal(more + ".").withColor(poor ? GOLD & 0xFFFFFF : 0xFFFFFF)));
        }
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        long left = left();
        boolean starting = starting();
        List<HudCard.Row> rows = new ArrayList<>();
        if (details) {
            // Rounded to the minute it is, so the ticking clock can't show 2:54.
            long at = (clock.getAsLong() + left + MINUTE / 2) / MINUTE * MINUTE;
            rows.add(new HudCard.Row(starting ? "Next" : "Opens", opens(at)));
            long purse = purse();
            if (purse >= 0) rows.add(new HudCard.Row("Purse", Hud.compact(purse) + (purse < ENTRY ? " of 400k" : ""), purse < ENTRY ? GOLD : Theme.text()));
        }
        return TrackerHud.draw(g, font, x, y, "Dark Auction", starting ? "Open now" : Hud.time(left),
                starting ? Theme.pos() : left <= before * MINUTE ? GOLD : Theme.muted(), rows, -1f);
    }
}
