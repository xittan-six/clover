package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.hud.Alert;
import com.clover.hud.Hud;
import com.clover.hud.HudLayout;
import com.clover.ui.Anim;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Your dungeon party's health, and a warning when someone is low.
 *
 * Read from the sidebar, which gives each teammate a line: "[M] Name 7,361❤", or DEAD. It never
 * says what their full health is, so a bar is measured against the most they had this run.
 * Hypixel writes a low number in red, and that counts as low whatever the bar says.
 */
public final class PartyHealth {
    private PartyHealth() { }

    private static final String ID = "dungeon.partyHealth";
    /** The heart after the number has changed before, so anything that is not a word may follow. */
    private static final Pattern MEMBER = Pattern.compile("^\\W*\\[([A-Z])]\\s+(\\w{2,16})\\s+(DEAD|[\\d,.]+[kKmM]?)\\W*$");
    private static final int RED = 0xFFFF5555;
    private static final long AGAIN_MS = 5_000;
    private static final int W = 150, H = 22, GAP = 4, FACE = 16;

    /** One teammate during one run. */
    private static final class Member {
        final String name;
        char role;
        String shown = "";
        double health, most;
        boolean dead, low;
        long warnedAt;
        PlayerSkin skin;
        final Anim bar = new Anim();

        Member(String name) { this.name = name; }

        float share() { return dead || most <= 0 ? 0 : (float) Math.clamp(health / most, 0, 1); }
    }

    private static boolean enabled = true, warn = true, sound = true, faces = true;
    private static double lowAt = 35;
    private static final Map<String, Member> MEMBERS = new LinkedHashMap<>();
    private static List<Member> party = List.of();
    private static List<String> read = List.of();
    /** Who got low in the lines being read. */
    private static final List<Member> dropped = new ArrayList<>();
    private static Object level;

    public static Module module() {
        return new Module(ID, "Party Health", "Your dungeon teammates' health on your screen, and a warning when someone is low.", "Dungeons",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Slider("Low health", "How much of their health is left when a teammate counts as low.", 10, 70, 5, () -> lowAt, v -> lowAt = v, "%"),
                new Setting.Toggle("Low health warning", "Shows a teammate's name in the middle of your screen when they get low.", () -> warn, v -> warn = v),
                new Setting.Toggle("Play a sound", "Ping when a teammate gets low.", () -> sound, v -> sound = v),
                new Setting.Toggle("Player heads", "Shows each teammate's face. Off shows the letter of their class.", () -> faces, v -> faces = v),
                new Setting.Action("Test warning", "Close the menu and show one.", "Test", () -> {
                    Minecraft.getInstance().gui.setScreen(null);
                    fire("Teammate is low", "4,210");
                }),
                new Setting.Note("How full a bar is", () -> "Hypixel doesn't say what a teammate's full health is, so a bar is full at the most they had this run."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Party Health", .01f, .3f, () -> enabled && !party.isEmpty(), PartyHealth::draw);
        HudLayout.sideways(ID, () -> party.isEmpty() ? Samples.PARTY.size() : party.size());
        ClientTickEvents.END_CLIENT_TICK.register(PartyHealth::tick);
    }

    // ── reading ──────────────────────────────────────────────────────────────

    private static void tick(Minecraft mc) {
        if (level != mc.level) {
            level = mc.level;
            MEMBERS.clear();
            party = List.of();
            read = List.of();
        }
        if (!enabled || !SkyBlock.here() || !SkyBlock.sidebarHas("Catacombs")) {
            party = List.of();
            read = List.of();
            return;
        }
        List<String> lines = SkyBlock.sidebarColoured();
        if (lines == read) return;
        read = lines;
        List<Member> now = new ArrayList<>();
        for (String line : lines) {
            Member m = read(line);
            if (m != null) now.add(m);
        }
        party = List.copyOf(now);
        if (dropped.isEmpty()) return;
        // Everyone who dropped at once, because a second warning would take the first one's place.
        String names = dropped.stream().map(m -> m.name).collect(Collectors.joining(", "));
        fire(names + (dropped.size() == 1 ? " is low" : " are low"), dropped.stream().map(m -> m.shown).collect(Collectors.joining(", ")));
        dropped.clear();
    }

    /** The teammate this line is about, brought up to date, or null. */
    private static Member read(String line) {
        Matcher found = MEMBER.matcher(Text.strip(line).trim());
        if (!found.matches()) return null;
        String name = found.group(2), value = found.group(3);
        Member m = MEMBERS.computeIfAbsent(name, Member::new);
        m.role = found.group(1).charAt(0);
        m.shown = value;
        m.dead = value.equals("DEAD");
        if (m.dead) {
            m.health = 0;
            m.low = false;
            return m;
        }
        m.health = number(value);
        m.most = Math.max(m.most, m.health);
        // Only what comes after the name, which can have the same digits in it.
        String after = line.substring(line.indexOf(name) + name.length());
        boolean low = Text.colourOf(after, value) == RED || m.share() * 100 <= lowAt;
        long now = System.currentTimeMillis();
        if (low && !m.low && now - m.warnedAt > AGAIN_MS) {
            m.warnedAt = now;
            dropped.add(m);
        }
        m.low = low;
        return m;
    }

    private static double number(String s) {
        String digits = s.replace(",", "").toLowerCase(Locale.ROOT);
        double unit = digits.endsWith("k") ? 1_000 : digits.endsWith("m") ? 1_000_000 : 1;
        try {
            return Double.parseDouble(unit == 1 ? digits : digits.substring(0, digits.length() - 1)) * unit;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void fire(String title, String health) {
        // Smaller than an ordinary alert: it comes mid-fight.
        if (warn) Alert.show(title, health + " health", RED, .6f, 1.6);
        Minecraft mc = Minecraft.getInstance();
        if (sound && mc.player != null) mc.player.playSound(SoundEvents.NOTE_BLOCK_PLING.value(), 1f, .8f);
    }

    // ── drawing ──────────────────────────────────────────────────────────────

    private static final class Samples {
        static final List<Member> PARTY = List.of(of("Healer", 'H', "24,310", 1f), of("Mage", 'M', "9,420", .62f),
                of("Archer", 'A', "3,105", .2f), of("Tank", 'T', "DEAD", 0f));

        private static Member of(String name, char role, String shown, float share) {
            Member m = new Member(name);
            m.role = role;
            m.shown = shown;
            m.dead = share == 0;
            m.low = share > 0 && share < .3f;
            m.health = share;
            m.most = 1;
            return m;
        }
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        List<Member> all = sample && party.isEmpty() ? Samples.PARTY : party;
        int columns = Math.clamp(HudLayout.columns(ID), 1, Math.max(1, all.size())), deep = Math.ceilDiv(Math.max(1, all.size()), columns);
        columns = Math.ceilDiv(Math.max(1, all.size()), deep);
        int[] size = {columns * (W + GAP) - GAP, deep * (H + GAP) - GAP};
        if (g == null) return size;
        for (int i = 0; i < all.size(); i++) row(g, font, all.get(i), x + i / deep * (W + GAP), y + i % deep * (H + GAP));
        return size;
    }

    private static void row(GuiGraphicsExtractor g, Font font, Member m, int x, int y) {
        float share = m.bar.to(m.share(), Theme.EASE_SLOW);
        int health = m.low ? RED : m.share() < .65f ? 0xFFFFC95C : Theme.pos();
        Draw.roundedRect(g, x, y, W, H, Theme.RADIUS_SM, Draw.alpha(Theme.bg(), .55f));
        if (m.low) {
            // A slow pulse, or a steady glow with animations off.
            float beat = Theme.motionScale() == 0 ? 1f : .5f + .5f * Mth.sin((float) (System.currentTimeMillis() % 100_000 / 160.0));
            Draw.roundedRect(g, x, y, W, H, Theme.RADIUS_SM, Draw.alpha(RED, .08f + .14f * beat));
            Draw.roundedRing(g, x, y, W, H, Theme.RADIUS_SM, Draw.alpha(RED, .55f + .45f * beat));
        } else Draw.roundedRing(g, x, y, W, H, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), .3f));

        PlayerSkin skin = faces ? skin(m) : null;
        int fx = x + 3, fy = y + 3;
        if (skin != null) PlayerFaceExtractor.extractRenderState(g, skin, fx, fy, FACE, Draw.faded(m.dead ? 0xFF6A6A6A : 0xFFFFFFFF));
        else {
            Draw.roundedRect(g, fx, fy, FACE, FACE, 3, Draw.alpha(role(m.role), m.dead ? .12f : .25f));
            Draw.textCentered(g, font, String.valueOf(m.role), fx + FACE / 2, fy + 4, m.dead ? Theme.dim() : role(m.role));
        }

        int left = fx + FACE + 5, right = x + W - 5;
        String value = m.dead ? "Dead" : m.shown;
        int room = right - left - font.width(value) - 4;
        Draw.text(g, font, Draw.fit(font, m.name, room), left, y + 4, m.dead ? Theme.dim() : role(m.role));
        Draw.textRight(g, font, value, right, y + 4, m.dead ? Theme.dim() : m.low ? RED : Theme.text());
        Draw.roundedRect(g, left, y + 15, right - left, 3, 1, Draw.alpha(0xFF000000, .5f));
        int full = Math.round((right - left) * share);
        if (full > 0) Draw.roundedRect(g, left, y + 15, full, 3, 1, health);
    }

    /** Kept once found, because a teammate across the dungeon is not loaded. */
    private static PlayerSkin skin(Member m) {
        if (m.skin != null) return m.skin;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.getConnection() == null) return null;
        for (var p : mc.level.players()) if (p.getGameProfile().name().equals(m.name)) return m.skin = p.getSkin();
        var info = mc.getConnection().getPlayerInfo(m.name);
        return info == null ? null : (m.skin = info.getSkin());
    }

    private static int role(char role) {
        return switch (role) {
            case 'H' -> 0xFFF291C8;
            case 'M' -> 0xFF7CC4FF;
            case 'B' -> 0xFFFF8C66;
            case 'A' -> 0xFFFFCF5C;
            case 'T' -> 0xFF86E09A;
            default -> Theme.text();
        };
    }
}
