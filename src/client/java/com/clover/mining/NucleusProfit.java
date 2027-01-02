package com.clover.mining;

import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.TrackerHud;
import com.clover.mining.HollowsLoot.Book;
import com.clover.mining.HollowsLoot.From;
import com.clover.mining.HollowsLoot.Haul;
import com.clover.mining.HollowsLoot.Tally;
import com.clover.mining.HollowsPlaces.Crystal;
import com.clover.mining.HollowsPlaces.Place;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What a Crystal Nucleus run earns: the loot bundle, less the key, egg and robot parts that went into it. */
public final class NucleusProfit {
    private NucleusProfit() { }

    private static final String ID = "mining.nucleusProfit", RUN = "This session", EVER = "All time", NOW = "Sell now", OFFER = "Sell offer", GOING = "While you do runs", HOLLOWS = "In the Crystal Hollows";
    private static final long AWAY = 120_000;

    private static boolean enabled = true, costs = true, rates = true, current = true;
    private static String span = RUN, sell = NOW, where = GOING;
    private static double most = 3;

    private static final Book book = new Book("nucleus");
    private static Tally last;
    private static long tickedAt, movedAt;
    private static Vec3 stood;

    public static Module module() {
        return new Module(ID, "Nucleus Profit", "What your Crystal Nucleus runs earn, less what you hand in to get the crystals.", "Mining", () -> enabled, v -> enabled = v, List.of(
                new Setting.Choice("Count", "What the readout adds up.", List.of(RUN, EVER), () -> span, v -> { span = v; rows = null; }),
                new Setting.Choice("Bazaar prices", "What selling right now brings, or what an offer does. What you hand in is priced to match.", List.of(NOW, OFFER), () -> sell, v -> { sell = v; rows = null; }),
                new Setting.Toggle("Take off what you hand in", "Counts the Jungle Key, Goblin Egg and robot parts as a cost, also ones you found yourself.", () -> costs, v -> { costs = v; rows = null; }),
                new Setting.Toggle("Averages", "Profit per run and per hour, and how long a run takes.", () -> rates, v -> { rates = v; rows = null; }),
                new Setting.Toggle("Current run", "How long this run has taken, and what it cost so far.", () -> current, v -> { current = v; rows = null; }),
                new Setting.Slider("Items", "How many kinds of loot get a line. The rest are added up in one.", 0, 20, 1, () -> most, v -> { most = v; rows = null; }, ""),
                new Setting.Choice("Show it", "When the readout is on your screen.", List.of(GOING, HOLLOWS), () -> where, v -> where = v),
                new Setting.Action("New session", "Starts this session's count over.", "Start", () -> { book.session = new Tally(); rows = null; }),
                new Setting.Action("Restart this run", "Forgets the time and cost since the last bundle.", "Restart", () -> { book.run = new Tally(); book.changed(); rows = null; }),
                new Setting.Action("Clear all time", "Forgets everything counted on this profile, this session too.", "Clear", () -> { book.clear(); last = null; rows = null; }),
                new Setting.Note("How it counts", () -> "A run goes from one loot bundle to the next, and counts the time you spend in the Crystal Hollows unless you stand still for two minutes. The loot is what chat lists for the bundle. "
                        + "Prices come from the Bazaar and the cheapest auctions, without the tax, and on Ironman from what an NPC pays. Powder has no price, so it has its own line."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Nucleus Profit", .35f, .85f, () -> enabled && HollowsPlaces.here() && (where.equals(HOLLOWS) || going()), NucleusProfit::draw);
        HollowsLoot.onHaul(NucleusProfit::bundle);
        ClientTickEvents.END_CLIENT_TICK.register(NucleusProfit::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> book.save());
    }

    /** Whether a run was done, or one is on its way. */
    private static boolean going() {
        if (book.session.n > 0 || !book.run.spent.isEmpty()) return true;
        for (int i = 0; i < 5; i++) {
            Crystal c = HollowsPlaces.crystal(Place.values()[i]);
            if (c == Crystal.FOUND || c == Crystal.PLACED) return true;
        }
        return false;
    }

    private static void tick(Minecraft mc) {
        long now = System.currentTimeMillis(), passed = Math.clamp(now - tickedAt, 0, 1000);
        tickedAt = now;
        book.tick();
        if (!enabled || !HollowsPlaces.here() || mc.player == null) return;
        book.load();
        Vec3 at = mc.player.position();
        if (stood == null || stood.distanceToSqr(at) > 1) {
            stood = at;
            movedAt = now;
        }
        if (now - movedAt > AWAY) return;
        book.run.ms += passed;
        book.changed();
    }

    /** Something you gave to get a crystal. */
    static void spent(String id) {
        if (!enabled) return;
        book.load();
        book.run.spent.merge(id, 1L, Long::sum);
        book.changed();
        rows = null;
    }

    private static void bundle(Haul haul) {
        if (!enabled || haul.from() != From.NUCLEUS) return;
        book.load();
        book.run.add(haul);
        book.session.add(book.run);
        book.ever.add(book.run);
        last = book.run;
        book.run = new Tally();
        book.changed();
        rows = null;
    }

    private static boolean offer() { return sell.equals(OFFER); }

    static double profit(Tally t) { return t.brought(offer()) - (costs ? t.cost(offer()) : 0); }

    // -- on the screen ---------------------------------------------------------------------

    private static List<HudCard.Row> rows;
    private static double profit;
    private static long rowsAt;

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean all = span.equals(EVER);
        Tally t = all ? book.ever : book.session;
        String title = all ? "Nucleus runs, all time" : "Nucleus runs";
        if (sample && t.n == 0) return TrackerHud.draw(g, font, x, y, title, "+6.84m", Theme.pos(), List.of(new HudCard.Row("Flawless Jasper", "1 §8· 4.1m"), new HudCard.Row("Flawed Ruby", "92 §8· 410k"),
                new HudCard.Row("Other loot", "9 §8· 2.9m"), new HudCard.Row("Handed in", "8 §8· -570k"), new HudCard.Row("Gemstone Powder", "18.4k"), new HudCard.Row("Runs", "3"),
                new HudCard.Row("Per run", "15m 02s §8· 2.28m"), new HudCard.Row("Per hour", "9.1m"), new HudCard.Row("This run", "6m 12s")), -1f);
        long now = System.currentTimeMillis();
        if (rows == null || now - rowsAt >= 1000 || now < rowsAt) {
            rowsAt = now;
            rows = rows(t);
            profit = profit(t);
        }
        return TrackerHud.draw(g, font, x, y, title, (profit >= 1 ? "+" : "") + HollowsLoot.coins(profit), profit >= 1 ? Theme.pos() : profit <= -1 ? Theme.neg() : Theme.muted(), rows, -1f);
    }

    private static List<HudCard.Row> rows(Tally t) {
        List<HudCard.Row> out = new ArrayList<>();
        HollowsLoot.rows(out, t, (int) most, offer());
        if (costs && !t.spent.isEmpty()) out.add(new HudCard.Row("Handed in", count(t) + " §8· " + HollowsLoot.coins(-t.cost(offer()))));
        if (t.powder > 0) out.add(new HudCard.Row("Gemstone Powder", Hud.compact(t.powder)));
        out.add(new HudCard.Row("Runs", String.format(Locale.ROOT, "%,d", t.n)));
        if (rates && t.n > 0) {
            double sum = profit(t);
            out.add(new HudCard.Row("Per run", Hud.time(t.ms / t.n) + " §8· " + HollowsLoot.coins(sum / t.n)));
            if (t.ms >= 60_000) {
                out.add(new HudCard.Row("Per hour", HollowsLoot.coins(sum * 3_600_000 / t.ms)));
            }
        }
        if (last != null && t.n > 1) out.add(new HudCard.Row("Last run", Hud.time(last.ms) + " §8· " + HollowsLoot.coins(profit(last))));
        if (current) out.add(new HudCard.Row("This run", Hud.time(book.run.ms) + (costs && !book.run.spent.isEmpty() ? " §8· " + HollowsLoot.coins(-book.run.cost(offer())) : "")));
        return out;
    }

    private static long count(Tally t) { return t.spent.values().stream().mapToLong(Long::longValue).sum(); }
}
