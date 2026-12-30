package com.clover.dungeon;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.ask.Market;
import com.clover.hud.Hud;
import com.clover.hud.HudCard;
import com.clover.hud.TrackerHud;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.monster.zombie.Zombie;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the run is worth, added up from everything that gives or takes score: rooms, puzzles, deaths, secrets, time,
 * crypts, the mimic, the prince, bats and the mayor. The number the sidebar has is never used, as that one counts the
 * Blood Room and the boss as missing until they are done.
 */
public final class DungeonScore {
    private DungeonScore() { }

    private static final String ID = "dungeon.score";
    private static final Pattern FLOOR = Pattern.compile("The Catacombs \\(([EFM]\\d?)\\)"), CLEARED = Pattern.compile("Cleared: (\\d+)%"),
            TIME = Pattern.compile("^(?:Time|Time Elapsed): (?:(\\d+)h ?)?(?:(\\d+)m ?)?(?:(\\d+)s)?"), ROOMS = Pattern.compile("Completed Rooms: (\\d+)"),
            SECRETS = Pattern.compile("Secrets Found: ([\\d.]+)%"), CRYPTS = Pattern.compile("Crypts: (\\d+)"), DEATHS = Pattern.compile("Team Deaths: (\\d+)"),
            PUZZLE = Pattern.compile("^ .+: \\[[✖✦]].*"), BOSS = Pattern.compile("^\\[BOSS] (?!The Watcher)[^:]+: .+"),
            DIED = Pattern.compile("^☠ \\w{1,16} .*became a ghost\\.$"),
            PARTY = Pattern.compile("^Party > (?:\\[[^]]+] ?)*(\\w{1,16})[^:]*: (.+)$"), KILLED = Pattern.compile("(?:^|.* )(mimic|prince|bat) (?:killed|slain|dead)!?$");

    /** How much of its secrets a floor wants, in percent, and how many seconds it gives. */
    private record Floor(int secrets, int seconds) { }
    private static final Map<String, Floor> FLOORS = Map.ofEntries(Map.entry("E", new Floor(30, 1200)), Map.entry("F1", new Floor(30, 600)), Map.entry("F2", new Floor(40, 600)),
            Map.entry("F3", new Floor(50, 600)), Map.entry("F4", new Floor(60, 720)), Map.entry("F5", new Floor(70, 600)), Map.entry("F6", new Floor(85, 720)), Map.entry("F7", new Floor(100, 840)),
            Map.entry("M1", new Floor(100, 480)), Map.entry("M2", new Floor(100, 480)), Map.entry("M3", new Floor(100, 480)), Map.entry("M4", new Floor(100, 480)),
            Map.entry("M5", new Floor(100, 480)), Map.entry("M6", new Floor(100, 600)), Map.entry("M7", new Floor(100, 840)));

    record Parts(int skill, int explore, int speed, int bonus, int total) { }
    private static final Parts NONE = new Parts(0, 0, 0, 0, 0);

    private static final int EVERY = 4, ROOMS_GUESS = 36;
    /** The tab list counts the Blood Room this long after the Watcher is done. */
    private static final long BLOOD_LATE = 5500;

    private static boolean enabled, spirit;
    private static Object world;
    private static int ticks, died;
    private static boolean boss, mimic, prince;
    private static long bloodDone;
    /** Everyone whose bat gave a point: one each. */
    private static final Set<String> BATS = new HashSet<>();
    private static Parts parts = NONE;

    public static Module module() {
        return new Module(ID, "Dungeon Score", "What your run is worth, added up from everything in it.", "Dungeons", () -> enabled, v -> enabled = v, List.of(
                new Setting.Toggle("Spirit Pet", "The first death costs 1 instead of 2, as when that player owns a legendary Spirit Pet.", () -> spirit, v -> spirit = v),
                new Setting.Note("Score now", () -> parts.total == 0 ? "You aren't in a dungeon run." : parts.total + ": " + parts.skill + " skill, " + parts.explore + " explore, " + parts.speed + " speed, " + parts.bonus + " bonus."),
                new Setting.Note("What it counts", () -> "Rooms, puzzles, deaths, secrets, time, crypts, the Mimic, the Prince, bats and the mayor's EZPZ perk. "
                        + "The Blood Room and the boss count as done, as they still are to come, and open puzzles cost 10 until they are solved."),
                new Setting.Note("What it can miss", () -> "A Mimic, Prince or bat a teammate killed out of your sight counts once someone says so in party chat, like \"Mimic killed\". "
                        + "The Dungeon Map and the Blood Room Trail use this score too, also while this readout is off."),
                Hud.position()));
    }

    public static void init() {
        Hud.add(ID, "Dungeon Score", .01f, .47f, () -> enabled && parts.total > 0, DungeonScore::draw);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientReceiveMessageEvents.GAME_CANCELED.register((message, overlay) -> { if (!overlay) chat(Text.plain(message).trim()); });
        ClientTickEvents.END_CLIENT_TICK.register(DungeonScore::tick);
    }

    /** With the Blood Room and the boss done, or 0 outside a run. */
    static int total() { return parts.total; }

    // -- what happened ----------------------------------------------------------------------

    private static void chat(String line) {
        if (!SkyBlock.here() || !DungeonMap.inside()) return;
        if (BOSS.matcher(line).matches()) boss = true;
        else if (line.equals("[BOSS] The Watcher: You have proven yourself. You may pass.")) bloodDone = System.currentTimeMillis();
        else if (line.equals("A Prince falls. +1 Bonus Score")) prince = true;
        else if (line.equals("A Bat has been slain. +1 Bonus Score")) BATS.add(Minecraft.getInstance().getUser().getName());
        else if (DIED.matcher(line).matches()) died++;
        else {
            Matcher m = PARTY.matcher(line);
            if (!m.matches()) return;
            if (m.group(2).contains("$SKYTILS-DUNGEON-SCORE-MIMIC$")) mimic = true;
            Matcher k = KILLED.matcher(m.group(2).trim().toLowerCase(Locale.ROOT));
            if (k.matches()) switch (k.group(1)) {
                case "mimic" -> mimic = true;
                case "prince" -> prince = true;
                default -> BATS.add(m.group(1));
            }
        }
    }

    private static void tick(Minecraft mc) {
        if (mc.level != world) {
            world = mc.level;
            boss = mimic = prince = false;
            bloodDone = 0;
            died = 0;
            BATS.clear();
            parts = NONE;
        }
        if (++ticks % EVERY != 0) return;
        if (mc.level == null || mc.player == null || !SkyBlock.here() || !DungeonMap.inside()) {
            parts = NONE;
            return;
        }
        Market.election();
        String floor = floor();
        if (!mimic && !boss && mimics(floor)) for (Entity e : mc.level.entitiesForRendering())
            if (e instanceof Zombie z && z.isBaby() && z.isDeadOrDying() && z.getItemBySlot(EquipmentSlot.HEAD).isEmpty() && z.getItemBySlot(EquipmentSlot.CHEST).isEmpty()) mimic = true;
        parts = add(floor);
    }

    // -- adding it up -----------------------------------------------------------------------

    private static boolean mimics(String floor) { return floor.endsWith("6") || floor.endsWith("7"); }

    private static String floor() {
        for (String l : SkyBlock.sidebar()) {
            Matcher m = FLOOR.matcher(l);
            if (m.find()) return m.group(1);
        }
        return "";
    }

    private static double number(List<String> lines, Pattern p, double or) {
        for (String l : lines) {
            Matcher m = p.matcher(l);
            if (m.find()) return Double.parseDouble(m.group(1));
        }
        return or;
    }

    private static int seconds() {
        for (List<String> lines : List.of(SkyBlock.tab(), SkyBlock.sidebar())) for (String l : lines) {
            Matcher m = TIME.matcher(l.trim());
            if (!m.find() || m.end() == m.start() || m.group(1) == null && m.group(2) == null && m.group(3) == null) continue;
            int s = 0;
            for (int i = 1; i <= 3; i++) s = s * 60 + (m.group(i) == null ? 0 : Integer.parseInt(m.group(i)));
            return s;
        }
        return 0;
    }

    /** The game only says how many percent are cleared, so that has to go with the rooms that were recognised. */
    private static double rooms(double done) {
        int seen = DungeonRooms.layout().rooms().size();
        double percent = number(SkyBlock.sidebar(), CLEARED, 0);
        if (done == 0 || percent == 0) return Math.max(seen, seen == 0 ? ROOMS_GUESS : 1);
        return seen > 0 && Math.abs(done * 100 / seen - percent) <= 1 ? seen : Math.max(1, Math.round(done * 100 / percent));
    }

    private static Parts add(String name) {
        Floor floor = FLOORS.get(name);
        if (floor == null) return NONE;
        List<String> tab = SkyBlock.tab();
        boolean entrance = name.equals("E");
        double done = number(tab, ROOMS, 0), all = rooms(done);
        int coming = (bloodDone != 0 && System.currentTimeMillis() - bloodDone > BLOOD_LATE ? 0 : 1) + (boss || entrance ? 0 : 1);
        double cleared = Math.min(1, (done + coming) / all), found = number(tab, SECRETS, 0);
        int deaths = Math.max(died, (int) number(tab, DEATHS, 0)), open = 0;
        for (String l : tab) if (PUZZLE.matcher(l).matches()) open++;

        int skill = 20 + Math.clamp((int) (80 * cleared) - 10 * open - 2 * deaths + (spirit && deaths > 0 ? 1 : 0), 0, 80);
        int explore = (int) (60 * cleared) + (int) (40 * Math.min(1, found / floor.secrets));
        int speed = speed(seconds(), floor.seconds);
        // The last secrets of a run with a mimic are in its chest.
        int bonus = (int) Math.min(5, number(tab, CRYPTS, 0)) + (mimics(name) && (mimic || found >= 100) ? 2 : 0) + (prince ? 1 : 0) + Math.min(5, BATS.size()) + (Market.ezpz() ? 10 : 0);
        if (entrance) {
            skill = Math.round(skill * .7f);
            explore = Math.round(explore * .7f);
            speed = Math.round(speed * .7f);
            bonus = Math.round(bonus * .7f);
        }
        return new Parts(skill, explore, speed, bonus, skill + explore + speed + bonus);
    }

    /** 100 in time, and less and less taken off the longer it goes over. */
    private static int speed(double seconds, int limit) {
        double over = (seconds - limit) * 100 / limit;
        if (over <= 0) return 100;
        double off = over < 20 ? over / 2 : over < 40 ? 10 + (over - 20) / 4 : over < 50 ? 15 + (over - 40) / 5 : over < 60 ? 17 + (over - 50) / 6 : 18 + 2 / 3.0 + (over - 60) / 7;
        return Math.clamp(100 - (int) off, 0, 100);
    }

    // -- the readout ------------------------------------------------------------------------

    private static int[] draw(GuiGraphicsExtractor g, Font font, int x, int y, boolean sample) {
        Parts p = parts.total == 0 ? new Parts(96, 91, 100, 5, 292) : parts;
        String rank = p.total >= 300 ? "S+" : p.total >= 270 ? "S" : p.total >= 230 ? "A" : p.total >= 160 ? "B" : p.total >= 100 ? "C" : "D";
        return TrackerHud.draw(g, font, x, y, "Dungeon Score", p.total + " " + rank, p.total >= 300 ? Theme.pos() : p.total >= 270 ? 0xFFFFE27A : Theme.text(), List.of(
                new HudCard.Row("Skill", p.skill + ""), new HudCard.Row("Explore", p.explore + ""), new HudCard.Row("Speed", p.speed + ""), new HudCard.Row("Bonus", p.bonus + "")), -1f);
    }
}
