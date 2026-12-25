package com.clover.visual;

import com.clover.Servers;
import com.clover.Text;
import com.clover.hud.Hud;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How long until your abilities are ready again.
 *
 * Works for any item: the length is the "Cooldown: 20s" under "Ability: ..." in the item's own
 * lore, and a use is seen in what the server says - "-300 Mana (Wither Impact)" on the action
 * bar, or "You used your Mining Speed Boost Pickaxe Ability!" in chat. A refused press ("This
 * ability is on cooldown for 7s.") corrects the clock.
 */
public final class Cooldowns {
    private Cooldowns() { }

    private static final String ID = "hud.cooldowns";
    private static final Pattern MANA = Pattern.compile("-[\\d,]+ Mana \\((.+?)\\)");
    private static final Pattern USED = Pattern.compile("^You used your (.+?) Pickaxe Ability!$");
    private static final Pattern WAIT = Pattern.compile("on cooldown for ([\\d.]+)s");
    private static final Pattern ABILITY = Pattern.compile("^(?:[⦾\uE000-\uF8FF] ?)?Ability: (.+?)(?: {1,2}[A-Z][A-Z -]+)?$");
    private static final Pattern LENGTH = Pattern.compile("^Cooldown: ([\\d.]+)s$");
    private static final long READY_MS = 2_000;

    record Ability(String name, double seconds) { }
    private static final class Timer {
        final ItemStack icon;
        final String name;
        long start, until;
        Timer(ItemStack icon, String name) { this.icon = icon; this.name = name; }
    }

    private static boolean enabled = true, readySound;
    private static double shortest = 1, opacity = 60;
    private static final Map<String, Timer> timers = new LinkedHashMap<>();
    private static String lastMana = "";
    private static long lastManaAt;

    public static Module module() {
        return new Module(ID, "Ability Cooldowns", "Counts down the abilities you use.", "HUD",
                () -> enabled, v -> { enabled = v; timers.clear(); }, List.of(
                new Setting.Slider("Shortest cooldown", "Leave out abilities quicker than this.", 0, 30, 1, () -> shortest, v -> shortest = v, "s"),
                new Setting.Slider("Background opacity", "Darkness behind the list.", 0, 100, 5, () -> opacity, v -> opacity = v, "%"),
                new Setting.Toggle("Ready sound", "A soft bell when one is ready again.", () -> readySound, v -> readySound = v),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Ability Cooldowns", .5f, .72f, () -> enabled && !timers.isEmpty(), Cooldowns::draw);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message)); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message)); });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (mc.player == null) { timers.clear(); return; }
            long now = System.currentTimeMillis();
            timers.values().removeIf(t -> now > t.until + READY_MS);
            if (readySound) for (Timer t : timers.values())
                if (now >= t.until && now - t.until < 50) mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_BELL.value(), .6f, 1.4f);
        });
    }

    /** Every action bar message, from OverlayMessageMixin. */
    public static void actionBar(String text) {
        if (!enabled || !Servers.active()) return;
        Matcher m = MANA.matcher(Text.strip(text));
        String used = m.find() ? m.group(1).trim() : "";
        long now = System.currentTimeMillis();
        // The part stays on the bar through several updates; only its first showing is a use.
        if (!used.isEmpty() && (!used.equals(lastMana) || now - lastManaAt > 3_000)) use(used, now);
        if (!used.isEmpty() || !lastMana.isEmpty()) lastManaAt = now;
        lastMana = used;
    }

    private static void chat(String line) {
        if (!enabled || !Servers.active()) return;
        Matcher m = USED.matcher(line);
        if (m.matches()) { use(m.group(1), System.currentTimeMillis()); return; }
        if (Text.player(line)) return;
        m = WAIT.matcher(line);
        Minecraft mc = Minecraft.getInstance();
        if (!m.find() || mc.player == null) return;
        // The refusal names no ability, so it is only trusted when the item in hand has just one.
        List<Ability> held = abilities(mc.player.getMainHandItem());
        if (held.size() != 1) return;
        Timer t = timers.computeIfAbsent(held.getFirst().name(), n -> new Timer(mc.player.getMainHandItem().copy(), n));
        long now = System.currentTimeMillis(), left = Math.round(Double.parseDouble(m.group(1)) * 1000);
        if (t.start == 0) t.start = now + left - Math.round(held.getFirst().seconds() * 1000);
        // Whole seconds, rounded: only a clear disagreement moves the clock.
        if (Math.abs(t.until - now - left) > 1_000) t.until = now + left;
    }

    private static void use(String name, long now) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        List<ItemStack> places = new ArrayList<>();
        places.add(mc.player.getMainHandItem());
        places.add(mc.player.getOffhandItem());
        places.addAll(mc.player.getInventory().getNonEquipmentItems());
        for (ItemStack stack : places) for (Ability ability : abilities(stack)) {
            if (!ability.name().equalsIgnoreCase(name)) continue;
            if (ability.seconds() < shortest) return;
            Timer t = timers.computeIfAbsent(ability.name(), n -> new Timer(stack.copy(), n));
            if (now < t.until) return;
            t.start = now;
            t.until = now + Math.round(ability.seconds() * 1000);
            return;
        }
    }

    static List<Ability> abilities(ItemStack stack) {
        var lore = stack.isEmpty() ? null : stack.get(DataComponents.LORE);
        return lore == null ? List.of() : abilities(lore.lines().stream().map(Text::plain).toList());
    }

    /** Each ability in the lore that says how long its cooldown is. */
    static List<Ability> abilities(List<String> lore) {
        List<Ability> out = new ArrayList<>();
        String name = null;
        for (String line : lore) {
            Matcher m = ABILITY.matcher(line);
            if (m.matches()) name = m.group(1).trim();
            m = LENGTH.matcher(line);
            if (name != null && m.matches()) {
                out.add(new Ability(name, Double.parseDouble(m.group(1))));
                name = null;
            }
        }
        return out;
    }

    private static final class Samples {
        static final List<Timer> LIST = List.of(sample(new ItemStack(Items.DIAMOND_PICKAXE), "Mining Speed Boost", 74),
                sample(new ItemStack(Items.IRON_SWORD), "Giant's Slam", 12));
        private static Timer sample(ItemStack icon, String name, int seconds) {
            Timer t = new Timer(icon, name);
            t.until = seconds * 1000L;
            return t;
        }
    }

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        boolean example = sample && timers.isEmpty();
        List<Timer> list = example ? Samples.LIST : List.copyOf(timers.values());
        long now = example ? 0 : System.currentTimeMillis();
        int w = 0;
        for (Timer t : list) w = Math.max(w, 24 + font.width(t.name) + 14 + font.width(left(t, now)) + 6);
        w = Math.max(w, 110);
        int h = list.size() * 19 + 1;
        if (g == null) return new int[]{w, h};
        if (opacity > 0) Draw.roundedRect(g, x, y, w, h, 4, Draw.alpha(Theme.bg(), (float) (opacity / 100)));
        int ry = y + 1;
        for (Timer t : list) {
            g.item(t.icon, x + 3, ry + 1);
            Draw.text(g, font, t.name, x + 24, ry + 5, Theme.text());
            Draw.textRight(g, font, left(t, now), x + w - 6, ry + 5, now >= t.until ? Theme.pos() : Theme.accent());
            if (t.until > t.start && now < t.until && t.start > 0) {
                int full = w - 30;
                Draw.rect(g, x + 24, ry + 16, Math.round(full * (t.until - now) / (float) (t.until - t.start)), 1, Draw.alpha(Theme.accent(), .7f));
            }
            ry += 19;
        }
        return new int[]{w, h};
    }

    private static String left(Timer t, long now) {
        long ms = t.until - now;
        return ms <= 0 ? "Ready" : ms < 10_000 ? String.format(Locale.ROOT, "%.1fs", ms / 1000.0) : Hud.time(ms);
    }
}
