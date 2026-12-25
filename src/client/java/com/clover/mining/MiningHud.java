package com.clover.mining;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.hud.Alerts;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.TrackerHud;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Commissions, powder and the Forge, read from the tab list's own widgets. */
public final class MiningHud {
    private MiningHud() { }

    private static final String COMMISSIONS = "hud.commissions", POWDER = "hud.powder", FORGE = "hud.forge";
    private static final Pattern PAIR = Pattern.compile("^(.+?): (.+)$");
    private static final Pattern FORGE_LINE = Pattern.compile("^(\\d)\\) (.+?)(?:: (.+))?$");
    private static final Pattern COMPLETE = Pattern.compile("^(.+?) Commission Complete!.*$", Pattern.CASE_INSENSITIVE);

    private static boolean commissions = true, powder = true, forge = true;
    private static boolean doneAlert = true, readyAlert = true, everywhere;
    /** What each powder stood at when this session first saw it. */
    private static final Map<String, Long> first = new LinkedHashMap<>();
    private static Set<String> ready;

    public static Module commissions() {
        return new Module(COMMISSIONS, "Commissions", "How far along each commission is.", "Mining",
                () -> commissions, v -> commissions = v, List.of(
                new Setting.Toggle("Commission alert", "Big text when one is complete.", () -> doneAlert, v -> doneAlert = v),
                Hud.position()));
    }

    public static Module powder() {
        return new Module(POWDER, "Powder", "Your powder and what you gained.", "Mining",
                () -> powder, v -> powder = v, List.of(
                new Setting.Action("Reset gains", "Count this session's powder from now.", "Reset", first::clear),
                Hud.position()));
    }

    public static Module forge() {
        return new Module(FORGE, "Forge", "What is forging and when it is ready.", "Mining",
                () -> forge, v -> forge = v, List.of(
                new Setting.Toggle("Forge alert", "Big text when an item is ready.", () -> readyAlert, v -> readyAlert = v),
                new Setting.Toggle("Show on every island", "Wherever the tab list has the Forge, not only in the mines.", () -> everywhere, v -> everywhere = v),
                Hud.position()));
    }

    public static void init() {
        Hud.add(COMMISSIONS, "Commissions", .85f, .3f, () -> commissions && SkyBlock.mines() && !SkyBlock.widget("Commissions:").isEmpty(), MiningHud::drawCommissions);
        Hud.add(POWDER, "Powder", .85f, .48f, () -> powder && SkyBlock.mines() && !SkyBlock.widget("Powders:").isEmpty(), MiningHud::drawPowder);
        Hud.add(FORGE, "Forge", .85f, .62f, () -> forge && (everywhere || SkyBlock.mines()) && !SkyBlock.widget("Forges:").isEmpty(), MiningHud::drawForge);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (overlay || !commissions || !doneAlert || !SkyBlock.here()) return;
            String line = Text.plain(message);
            Matcher m = COMPLETE.matcher(line);
            if (!Text.player(line) && m.matches()) Alerts.show("COMMISSION DONE", m.group(1), 0xFF55FF55);
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> tick());
    }

    private static void tick() {
        for (String line : SkyBlock.widget("Powders:")) {
            Matcher m = PAIR.matcher(line);
            if (m.matches()) first.putIfAbsent(m.group(1), number(m.group(2)));
        }
        List<String> lines = SkyBlock.widget("Forges:");
        if (lines.isEmpty()) return;
        Set<String> now = new HashSet<>();
        for (String line : lines) {
            Matcher m = FORGE_LINE.matcher(line);
            if (!m.matches() || m.group(3) == null || !m.group(3).startsWith("Ready")) continue;
            now.add(line);
            // The first look only learns what was already waiting.
            if (ready != null && !ready.contains(line) && forge && readyAlert) Alerts.show("FORGE READY", m.group(2), 0xFFFFAA00);
        }
        ready = now;
    }

    public static long number(String text) {
        try {
            return Long.parseLong(text.replaceAll("[^\\d]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int[] drawCommissions(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<String> lines = SkyBlock.widget("Commissions:");
        if (lines.isEmpty()) lines = List.of("Mithril Miner: 45%", "Goblin Slayer: DONE");
        List<HudCard.Row> rows = new ArrayList<>();
        int done = 0;
        for (String line : lines) {
            Matcher m = PAIR.matcher(line);
            if (!m.matches()) continue;
            boolean finished = m.group(2).equals("DONE");
            if (finished) done++;
            rows.add(new HudCard.Row(m.group(1), finished ? "Done" : m.group(2), finished ? Theme.pos() : Theme.text()));
        }
        return TrackerHud.draw(g, font, x, y, "Commissions", done > 0 ? done + " to claim" : "", Theme.pos(), rows, -1f);
    }

    private static int[] drawPowder(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<String> lines = SkyBlock.widget("Powders:");
        boolean example = lines.isEmpty();
        if (example) lines = List.of("Mithril: 1,204,331", "Gemstone: 802,114");
        List<HudCard.Row> rows = new ArrayList<>();
        for (String line : lines) {
            Matcher m = PAIR.matcher(line);
            if (!m.matches()) continue;
            long now = number(m.group(2)), gained = example ? 12_400 : now - first.getOrDefault(m.group(1), now);
            rows.add(new HudCard.Row(m.group(1), gained > 0 ? Hud.compact(now) + " §8· §7+" + Hud.compact(gained) : Hud.compact(now)));
        }
        return TrackerHud.draw(g, font, x, y, "Powder", "", Theme.muted(), rows, -1f);
    }

    private static int[] drawForge(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<String> lines = SkyBlock.widget("Forges:");
        if (lines.isEmpty()) lines = List.of("1) Refined Mithril: 1h 12m", "2) Fuel Tank: Ready!");
        List<HudCard.Row> rows = new ArrayList<>();
        for (String line : lines) {
            Matcher m = FORGE_LINE.matcher(line);
            if (!m.matches() || m.group(2).equals("LOCKED")) continue;
            String left = m.group(3);
            boolean done = left != null && left.startsWith("Ready");
            rows.add(new HudCard.Row(left == null ? "Slot " + m.group(1) : m.group(2), left == null ? "Empty" : done ? "Ready" : left,
                    done ? Theme.pos() : left == null ? Theme.muted() : Theme.text()));
        }
        return TrackerHud.draw(g, font, x, y, "Forge", "", Theme.muted(), rows, -1f);
    }
}
