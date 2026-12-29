package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ask.TalismanBag;
import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.Toast;
import com.clover.hud.TrackerHud;
import com.clover.storage.SnapshotStore;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which of the Dwarven Mines' seven kings reigns, and for how much longer.
 *
 * A reign is one SkyBlock day, 20 minutes. The seven follow each other in their seats' order, and every
 * month of 31 days starts with the same one, so the order skips at a month's end. That comes from other
 * mods, not from Hypixel, so a king seen in the game always wins over what was worked out.
 */
public final class DwarvenKings {
    private DwarvenKings() { }

    private static final String ID = "mining.king", TALISMAN = "KING_TALISMAN", PALACE = "Royal Palace";
    static final List<String> KINGS = List.of("Brammor", "Emkam", "Redros", "Erren", "Thormyr", "Emmor", "Grandan");
    private static final long FIRST_DAY = 1_559_829_300_000L, DAY = 20 * 60_000L;
    private static final int MONTH = 31;
    /** The game may be a little late to seat the new one. */
    private static final long SETTLE = 20_000;
    private static final Pattern STAND = Pattern.compile("^King (" + String.join("|", KINGS) + ")$");
    private static final Pattern SPEAKS = Pattern.compile("^\\[NPC] (?:King )?(" + String.join("|", KINGS) + "): (.+)$");
    private static final Pattern TODAY = Pattern.compile("Today the King is (?:King )?(" + String.join("|", KINGS) + ")\\b");
    private static final Pattern GOT = Pattern.compile("^You have received a King Talisman!?$");

    private static boolean enabled = true, tell = true, everywhere, hide, needed;
    private static final String CHAT = "Chat", POPUP = "Small popup", BIG = "Big text";
    private static String how = CHAT;
    private static LongSupplier clock = System::currentTimeMillis;

    /** The king the game showed, on the day it did, when that isn't who was worked out. */
    private static int seenKing = -1;
    private static long seenDay, lastDay = -1, ownedAt;
    private static boolean owned;
    private static final Set<String> MET = new TreeSet<>();
    private static String loaded;

    public static Module module() {
        return new Module(ID, "Dwarven King", "Who is king in the Dwarven Mines and when that changes.", "Mining",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Toggle("Tell me when it switches", "Until you own the King Talisman.", () -> tell, v -> tell = v),
                new Setting.Choice("Tell me with", "Where the news shows up.", List.of(CHAT, POPUP, BIG), () -> how, v -> how = v),
                new Setting.Toggle("Only kings you still need", "No news about a king you have talked to.", () -> needed, v -> needed = v),
                new Setting.Toggle("Show on every island", "The timer shows everywhere, not only in the Dwarven Mines.", () -> everywhere, v -> everywhere = v),
                new Setting.Toggle("Hide once you have it", "No timer after you own the King Talisman.", () -> hide, v -> hide = v),
                new Setting.Note("How it knows", () -> "Open your Accessory Bag once so Clover can see whether you have the King Talisman. "
                        + "It counts a king as met when you talk to him in the Royal Palace while this is on."),
                new Setting.Action("Forget met kings", "Start the count of seven again.", "Forget", DwarvenKings::forget),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Dwarven King", .85f, .76f, () -> enabled && SkyBlock.here() && (everywhere || mines()) && !(hide && owned()), DwarvenKings::draw);
        ClientTickEvents.END_CLIENT_TICK.register(DwarvenKings::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay && enabled && SkyBlock.here()) read(Text.plain(message).trim()); });
        // Only the king himself opens this menu in the palace.
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (enabled && screen instanceof AbstractContainerScreen<?> && mines() && SkyBlock.place().equals(PALACE)
                    && Text.plain(screen.getTitle()).trim().equals("Commissions")) met(KINGS.get(king(today())));
        });
    }

    private static boolean mines() { return SkyBlock.here() && (SkyBlock.area().equals("Dwarven Mines") || SkyBlock.area().isEmpty() && SkyBlock.mines()); }

    // ── who and when ─────────────────────────────────────────────────────────

    private static long today() { return Math.floorDiv(clock.getAsLong() - FIRST_DAY, DAY); }
    private static long left() { return DAY - Math.floorMod(clock.getAsLong() - FIRST_DAY, DAY); }

    private static int planned(long day) { return (Math.floorMod(day, MONTH) + 6) % KINGS.size(); }

    static int king(long day) {
        return seenKing < 0 ? planned(day) : Math.floorMod(seenKing + day - seenDay, KINGS.size());
    }

    private static void saw(String name) {
        if (DAY - left() < SETTLE) return;
        int king = KINGS.indexOf(name);
        long day = today();
        if (king == planned(day)) seenKing = -1;
        else {
            seenKing = king;
            seenDay = day;
        }
    }

    private static void read(String line) {
        if (GOT.matcher(line).matches()) {
            MET.addAll(KINGS);
            save();
            TalismanBag.got(TALISMAN);
            ownedAt = 0;
            return;
        }
        Matcher m = SPEAKS.matcher(line);
        if (!m.matches()) return;
        Matcher t = TODAY.matcher(m.group(2));
        if (t.find()) saw(t.group(1));
        else if (m.group(2).startsWith("Hello Adventurer")) {
            saw(m.group(1));
            met(m.group(1));
        }
    }

    private static void tick(Minecraft mc) {
        if (!enabled || mc.level == null || mc.player == null || !SkyBlock.here()) {
            lastDay = -1;
            return;
        }
        if (mc.player.tickCount % 20 == 0 && mines() && SkyBlock.place().equals(PALACE)) {
            String only = null;
            int found = 0;
            for (Entity e : mc.level.entitiesForRendering()) if (e instanceof ArmorStand && e.hasCustomName()) {
                Matcher m = STAND.matcher(Text.plain(e.getCustomName()).trim());
                if (m.matches() && !m.group(1).equals(only)) {
                    only = m.group(1);
                    found++;
                }
            }
            if (found == 1) saw(only);
        }
        long day = today();
        if (lastDay >= 0 && day != lastDay && tell && !owned()) news(mc, KINGS.get(king(day)));
        lastDay = day;
    }

    private static void news(Minecraft mc, String name) {
        load();
        boolean met = MET.contains(name);
        if (met && needed) return;
        String more = met ? "You've already met this one." : "You still need this one for the King Talisman.";
        switch (how) {
            case POPUP -> Toast.changed("King " + name + " now rules", met ? "Already met" : "You still need this one");
            case BIG -> Alerts.show("KING " + name.toUpperCase(Locale.ROOT), met ? "Already met" : "You still need this one", 0xFFFFAA00);
            default -> mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withColor(Theme.accent() & 0xFFFFFF)
                    .append(Component.literal("The Dwarven King is now ").withColor(0xAAAAAA))
                    .append(Component.literal("King " + name).withColor(0xFFAA00))
                    .append(Component.literal(". " + more).withColor(met ? 0xAAAAAA : 0xFFFFFF)));
        }
    }

    // ── what you have ────────────────────────────────────────────────────────

    private static boolean owned() {
        long now = System.currentTimeMillis();
        if (now - ownedAt > 1000 || now < ownedAt) {
            owned = TalismanBag.has(TALISMAN);
            ownedAt = now;
        }
        return owned;
    }

    private static void met(String name) {
        load();
        if (MET.add(name)) save();
    }

    private static void forget() {
        load();
        MET.clear();
        save();
    }

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "kings.json" : "kings-" + profile + ".json");
    }

    private static void load() {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        loaded = profile;
        MET.clear();
        try {
            if (Files.exists(file(profile))) for (JsonElement e : JsonParser.parseString(Files.readString(file(profile))).getAsJsonArray()) if (KINGS.contains(e.getAsString())) MET.add(e.getAsString());
        } catch (Exception e) {
            System.err.println("[Clover] met kings unreadable: " + e);
        }
    }

    private static void save() {
        load();
        JsonArray a = new JsonArray();
        MET.forEach(a::add);
        try {
            Files.createDirectories(file(loaded).getParent());
            Files.writeString(file(loaded), a.toString());
        } catch (Exception e) {
            System.err.println("[Clover] could not save met kings: " + e);
        }
    }

    // ── the timer ────────────────────────────────────────────────────────────

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        load();
        long day = today(), left = left();
        String now = KINGS.get(king(day));
        boolean has = owned();
        List<HudCard.Row> rows = new ArrayList<>();
        rows.add(new HudCard.Row("Now", "King " + now, has || MET.contains(now) ? Theme.text() : 0xFFFFAA00));
        rows.add(new HudCard.Row("Next", "King " + KINGS.get(king(day + 1))));
        if (!has) {
            rows.add(new HudCard.Row("Kings met", MET.size() + " of " + KINGS.size(), MET.size() == KINGS.size() ? Theme.pos() : Theme.text()));
            if (MET.contains(now)) for (int n = 1; n <= MONTH; n++) {
                String then = KINGS.get(king(day + n));
                if (MET.contains(then)) continue;
                rows.add(new HudCard.Row("You need", then + " in " + Hud.time(left + (n - 1) * DAY), 0xFFFFAA00));
                break;
            } else rows.add(new HudCard.Row("You need", "Talk to him now", 0xFFFFAA00));
        }
        return TrackerHud.draw(g, font, x, y, "Dwarven King", Hud.time(left), left < 60_000 ? 0xFFFFAA00 : Theme.muted(), rows, -1f);
    }
}
