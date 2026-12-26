package com.clover.rift;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.hud.Alerts;
import com.clover.hud.Toast;
import com.clover.ui.CloverScreen;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Rift from the first portal to the last breach, one step at a time.
 *
 * It only watches and points: what is in your inventory, what chat says, where you stand, and
 * the ticks in Hypixel's own Rift Guide menu decide when a step is done. It never moves, clicks
 * or types for you.
 */
public final class RiftGuide {
    private RiftGuide() { }

    static final String ID = "rift.guide";
    private static final int EVERY = 5;
    /** Standing this near a place for this long counts as having been there. */
    private static final double VISIT = 4;
    private static final int DWELL = 30;
    /** How long an NPC has to be quiet before the talk is over. */
    private static final long QUIET_MS = 5_000;
    /** How far from a soul's spot the message about it may come. */
    private static final double SOUL = 12;
    private static final int BUNCH = 20;

    private static final Pattern NPC = Pattern.compile("^\\[NPC] ([^:]+): .*$");
    private static final Pattern TERMINAL = Pattern.compile("^You've set the color of this terminal to (\\w+)!$");
    private static final Pattern PROFILE = Pattern.compile("^Profile: ([A-Za-z]+)\\b.*$");
    private static final Pattern TIME = Pattern.compile("(?:(\\d+)m ?)?(\\d+)s ?[\uE020ф]");
    private static final Pattern SAVED = Pattern.compile("^clover-rift(?:-([a-z]+))?\\.json$");
    /** Each is made from the one before. */
    private static final List<String> CRUXES = List.of("woods.talisman", "west.ring", "farm.artifact", "plaza.relic", "cave.heirloom", "chateau.chrono", "mountain.star");

    private static List<RiftStep.Chapter> chapters;
    private static List<RiftStep> steps;
    private static Map<String, List<Vec3>> courses;

    static boolean enabled = true;
    private static boolean souls = true, news = true, say = true;

    // ── what is saved, one file a SkyBlock profile ────────────────────────────

    private static final Set<String> done = new HashSet<>(), skipped = new HashSet<>();
    /** What Hypixel's menu has ticked, as "name@area". */
    private static final Set<String> ticked = new HashSet<>();
    private static final Map<String, BitSet> visited = new HashMap<>();
    private static final Deque<String> history = new ArrayDeque<>();
    /** A step picked by hand, until it is done. */
    private static String picked = "";
    private static String profile = "", loaded;
    private static boolean dirty;

    // ── what is only known now ────────────────────────────────────────────────

    private static RiftStep current;
    private static int ticks, dwell, dwellAt = -1;
    private static long talkedAt, timeAt;
    private static int time = -1;
    private static boolean reached;
    /** The most of the step's first item you have had since it began. */
    private static int most;
    private static final Map<String, Integer> carried = new HashMap<>();
    private static final Set<Vec3> pressed = new HashSet<>();
    private static List<Vec3> targets = List.of();
    /** The step last put in chat, and since when the present one has been up. */
    private static RiftStep told;
    private static int toldIn;
    private static Object menu;
    private static int menuRead;

    public static Module module() {
        List<Setting> settings = new ArrayList<>(List.of(
                new Setting.Action("Open the guide", "Every step, and what you have done.", "Open", RiftGuide::openPage),
                new Setting.Toggle("Optional souls", "Include the Enigma Souls that need a detour.", () -> souls, v -> { souls = v; choose(); }),
                new Setting.Toggle("Progress messages", "Say so when a step or a chapter is done.", () -> news, v -> news = v),
                new Setting.Toggle("Tell me in chat", "Each new step with the fastest way to do it. Only you see it.", () -> say, v -> say = v)));
        settings.addAll(RiftTrail.settings());
        settings.addAll(RiftMobs.settings());
        settings.addAll(RiftHud.settings());
        settings.addAll(List.of(
                new Setting.Section("Steps", "For the steps Clover cannot see you finish."),
                new Setting.KeyAction("rift.done", "Step done", "Tick off the step you are on.", "Done", RiftGuide::finish),
                new Setting.KeyAction("rift.skip", "Skip step", "Leave this step for later.", "Skip", RiftGuide::skip),
                new Setting.KeyAction("rift.back", "Previous step", "Go back to the step before.", "Back", RiftGuide::back)));
        return new Module(ID, "Rift Guide", "Every step of the Rift in order, with a line on the ground to each.", "Rift",
                () -> enabled, v -> enabled = v, List.copyOf(settings));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RiftGuide::tick);
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!enabled || !here()) return;
            String line = Text.plain(message);
            if (overlay) time(line);
            else if (!Text.player(line)) heard(line);
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> save());
        RiftTrail.init();
        RiftMobs.init();
        RiftHud.init();
    }

    private static void openPage() {
        Minecraft mc = Minecraft.getInstance();
        mc.schedule(() -> CloverScreen.show("Rift"));
    }

    // ── asking ────────────────────────────────────────────────────────────────

    public static List<RiftStep.Chapter> chapters() {
        if (chapters == null) {
            chapters = RiftStep.load();
            steps = chapters.stream().flatMap(c -> c.steps().stream()).toList();
            courses = RiftStep.courses();
            newest();
        }
        return chapters;
    }

    static List<Vec3> course(RiftStep step) { return courses.getOrDefault(step.course(), List.of()); }

    /** The step you are on, or null when there is nothing left. */
    public static RiftStep current() {
        chapters();
        return current;
    }

    /** The one after it. */
    static RiftStep next() {
        for (RiftStep s : steps) if (s != current && open(s)) return s;
        return null;
    }

    static boolean done(RiftStep s) { return done.contains(s.id()); }
    static boolean skipped(RiftStep s) { return skipped.contains(s.id()); }
    static boolean shown(RiftStep s) { return souls || !s.optional(); }
    private static boolean open(RiftStep s) { return shown(s) && !done(s) && !skipped(s); }
    static boolean visited(RiftStep s, int place) { return visited.getOrDefault(s.id(), new BitSet()).get(place); }

    /** Finished and all, of the steps that are shown. */
    static int[] progress(List<RiftStep> of) {
        int n = 0, all = 0;
        for (RiftStep s : of) if (shown(s)) {
            all++;
            if (done(s)) n++;
        }
        return new int[]{n, all};
    }

    static List<RiftStep> steps() {
        chapters();
        return steps;
    }

    /** In the Rift, going by the tab list or, with that turned off, the Rift's own icon before the place. */
    public static boolean here() {
        return SkyBlock.here() && (SkyBlock.area().equals("The Rift")
                || SkyBlock.area().isEmpty() && (SkyBlock.sidebarHas("ф") || SkyBlock.sidebarHas("\uE020")));
    }

    /** Whether the step in hand is worth showing where you are. */
    static boolean showing() {
        if (!enabled || !SkyBlock.here() || current() == null) return false;
        if (here()) return true;
        // Outside, only what is done outside. The way in is only news beside it.
        return current.outside() && (!current.has("rift") || SkyBlock.place().equals("Wizard Tower"));
    }

    /** Seconds of Rift Time left, or -1 when the action bar has not said lately. */
    static int time() { return System.currentTimeMillis() - timeAt < 5_000 ? time : -1; }

    static int carried(String item) { return carried.getOrDefault(item.toLowerCase(Locale.ROOT), 0); }

    /** What the need has so far; a crop also counts the bunches made of it. */
    static int have(RiftStep step, RiftStep.Need need) {
        String crop = step.rule("bunch");
        return carried(need.item()) + (crop != null && crop.equals(need.item()) ? carried(crop + " Bunch") * BUNCH : 0);
    }

    /** The places the line may lead to right now. */
    static List<Vec3> targets() { return targets; }

    static Set<Vec3> pressed() { return pressed; }

    static List<RiftStep> souls() { return steps().stream().filter(RiftStep::soul).toList(); }

    /** The nearest soul not found yet, in the chapters you have got to. */
    static RiftStep nearestSoul() {
        Minecraft mc = Minecraft.getInstance();
        int reached = current() == null ? chapters().size() : current.chapter().number();
        for (RiftStep s : steps) if (done(s)) reached = Math.max(reached, s.chapter().number());
        RiftStep best = null;
        double near = Double.MAX_VALUE;
        for (RiftStep s : souls()) {
            if (done(s) || s.chapter().number() > reached) continue;
            double d = mc.player == null || !here() ? s.chapter().number() : s.at().getFirst().pos().distanceTo(mc.player.position());
            if (d < near) { near = d; best = s; }
        }
        return best;
    }

    // ── moving through it ─────────────────────────────────────────────────────

    static void finish() {
        if (current() != null) complete(current, true);
    }

    static void skip() {
        if (current() == null) return;
        skipped.add(current.id());
        history.push(current.id());
        picked = "";
        changed();
    }

    static void back() {
        chapters();
        if (history.isEmpty()) return;
        String id = history.pop();
        done.remove(id);
        skipped.remove(id);
        visited.remove(id);
        picked = id;
        changed();
    }

    /** Guide to this one next, even if it was already done. */
    static void pick(RiftStep s) {
        done.remove(s.id());
        skipped.remove(s.id());
        visited.remove(s.id());
        picked = s.id();
        changed();
    }

    static void set(RiftStep s, boolean on) {
        if (on) done.add(s.id());
        else done.remove(s.id());
        skipped.remove(s.id());
        visited.remove(s.id());
        if (on && s.id().equals(picked)) picked = "";
        changed();
    }

    static void set(RiftStep.Chapter c, boolean on) {
        for (RiftStep s : c.steps()) if (shown(s)) {
            if (on) done.add(s.id());
            else {
                done.remove(s.id());
                visited.remove(s.id());
            }
            skipped.remove(s.id());
        }
        picked = "";
        changed();
    }

    private static void complete(RiftStep s, boolean byHand) {
        if (!done.add(s.id())) return;
        skipped.remove(s.id());
        history.push(s.id());
        if (s.id().equals(picked)) picked = "";
        int crux = CRUXES.indexOf(s.id());
        if (crux > 0) done.addAll(CRUXES.subList(0, crux));
        changed();
        if (!news) return;
        int[] p = progress(s.chapter().steps());
        if (p[0] == p[1]) Alerts.show(s.chapter().title().toUpperCase(Locale.ROOT) + " DONE", current == null ? "The whole Rift is behind you" : "Next: " + current.chapter().title(), Theme.accent());
        else if (!byHand) Toast.changed(s.title(), "Done");
    }

    private static void changed() {
        dirty = true;
        choose();
    }

    private static void choose() {
        if (steps == null) return;
        RiftStep was = current;
        current = null;
        for (RiftStep s : steps) if (s.id().equals(picked) && !done(s)) current = s;
        if (current == null) for (RiftStep s : steps) if (open(s)) { current = s; break; }
        // What was skipped comes round again once the rest is done.
        if (current == null) for (RiftStep s : steps) if (shown(s) && !done(s)) { current = s; break; }
        if (was != current) {
            dwell = 0;
            dwellAt = -1;
            talkedAt = 0;
            reached = false;
            most = 0;
            pressed.clear();
        }
        aim();
    }

    private static void aim() {
        if (current == null) { targets = List.of(); return; }
        List<Vec3> buttons = current.course().equals("buttons") ? course(current).stream().filter(b -> !pressed.contains(b)).toList() : List.of();
        if (!buttons.isEmpty()) { targets = buttons; return; }
        List<Vec3> out = new ArrayList<>();
        for (int i = 0; i < current.at().size(); i++) {
            if (visited(current, i)) continue;
            out.add(current.at().get(i).pos());
            if (current.ordered()) break;
        }
        // Everything was visited and it is still not done: show them all again.
        if (out.isEmpty()) for (RiftStep.Place p : current.at()) out.add(p.pos());
        if (!out.equals(targets)) targets = List.copyOf(out);
    }

    // ── watching ──────────────────────────────────────────────────────────────

    private static void tick(Minecraft mc) {
        if (!enabled || mc.level == null || mc.player == null || !SkyBlock.here()) {
            if (dirty) save();
            return;
        }
        if (++ticks % EVERY != 0) return;
        chapters();
        readProfile();
        if (!here()) {
            if (dirty) save();
            return;
        }
        tell(mc);
        count(mc);
        readMenu(mc);
        for (RiftStep s : steps) if (!done(s) && s.has("make") && made(s)) complete(s, false);
        RiftStep s = current;
        if (s != null) {
            visit(mc, s);
            press(mc, s);
            if (s == current && finished(mc, s)) complete(s, false);
        }
        aim();
        if (dirty && ticks % 200 == 0) save();
    }

    /** Made or bought, going by what you carry. The axe is an ordinary one, so it only counts on its own step. */
    private static boolean made(RiftStep s) {
        if (s.make().equals("Iron Axe") && s != current) return false;
        int n = 0;
        String wanted = s.make().toLowerCase(Locale.ROOT);
        for (Map.Entry<String, Integer> e : carried.entrySet()) if (e.getKey().contains(wanted)) n += e.getValue();
        return n >= s.count();
    }

    private static boolean finished(Minecraft mc, RiftStep s) {
        Vec3 me = mc.player.position();
        if (s.has("rift")) return true;
        if (s.has("have") || s.has("bunch")) return s.need().stream().allMatch(n -> have(s, n) >= n.count());
        if (s.has("own") || s.has("visit") || s.has("colors")) {
            if (visited.getOrDefault(s.id(), new BitSet()).cardinality() == s.at().size()) return true;
        }
        String near = s.rule("near");
        if (near != null) for (RiftStep.Place p : s.at()) if (p.pos().distanceTo(me) <= Double.parseDouble(near)) return true;
        String place = s.rule("place");
        if (place != null && SkyBlock.place().toLowerCase(Locale.ROOT).startsWith(place.toLowerCase(Locale.ROOT))) return true;
        String leave = s.rule("leave");
        if (leave != null) {
            double d = s.at().getFirst().pos().distanceTo(me);
            if (d < Math.min(8, Double.parseDouble(leave) - 1)) reached = true;
            // Further than that is a warp out of the Rift's rooms, not the next one.
            return reached && d > Double.parseDouble(leave) && d < 60;
        }
        if (s.has("talk")) {
            boolean over = talkedAt > 0 && System.currentTimeMillis() - talkedAt > QUIET_MS;
            if (s.need().isEmpty()) return over;
            // Handed over, not only talked about.
            RiftStep.Need need = s.need().getFirst();
            int now = carried(need.item());
            most = Math.max(most, now);
            return talkedAt > 0 && most >= need.count() && now <= most - need.count();
        }
        return false;
    }

    /** Waits a moment, so ticking several off in a row does not fill the chat. */
    private static void tell(Minecraft mc) {
        if (current != told) {
            told = current;
            toldIn = 4;
        } else if (toldIn > 0 && --toldIn == 0 && say && current != null) {
            mc.gui.hud.getChat().addClientSystemMessage(Component.literal("Clover ").withColor(Theme.accent() & 0xFFFFFF)
                    .append(Component.literal(current.title() + ". ").withStyle(ChatFormatting.WHITE))
                    .append(Component.literal(current.lines().getFirst()).withStyle(ChatFormatting.GRAY))
                    .append(Component.literal(" Fastest: " + current.fast()).withStyle(ChatFormatting.AQUA)));
        }
    }

    private static void visit(Minecraft mc, RiftStep s) {
        if (s.has("own")) for (int i = 0; i < s.at().size(); i++) {
            String item = s.own().get(i).toLowerCase(Locale.ROOT);
            if (carried.keySet().stream().anyMatch(k -> k.contains(item))) mark(s, i);
        }
        if (s.at().size() < 2 || s.has("own") || s.has("colors") || s.has("have")) return;
        int at = -1;
        for (int i = 0; i < s.at().size() && at < 0; i++) {
            if (visited(s, i)) continue;
            if (s.at().get(i).pos().distanceTo(mc.player.position()) <= VISIT) at = i;
            if (s.ordered()) break;
        }
        if (at != dwellAt) dwell = 0;
        dwellAt = at;
        if (at >= 0 && (dwell += EVERY) >= DWELL) mark(s, at);
    }

    private static void mark(RiftStep s, int place) {
        BitSet set = visited.computeIfAbsent(s.id(), k -> new BitSet());
        if (set.get(place)) return;
        set.set(place);
        dirty = true;
    }

    /** A button that is seen pushed in has been pressed. */
    private static void press(Minecraft mc, RiftStep s) {
        if (!s.course().equals("buttons")) return;
        for (Vec3 b : course(s)) {
            if (pressed.contains(b) || b.distanceToSqr(mc.player.position()) > 48 * 48) continue;
            BlockState state = mc.level.getBlockState(BlockPos.containing(b));
            if (state.hasProperty(BlockStateProperties.POWERED) && state.getValue(BlockStateProperties.POWERED)) pressed.add(b);
        }
    }

    private static void count(Minecraft mc) {
        carried.clear();
        var inventory = mc.player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (!stack.isEmpty()) carried.merge(Text.plain(stack.getHoverName()).toLowerCase(Locale.ROOT), stack.getCount(), Integer::sum);
        }
    }

    private static void time(String line) {
        Matcher m = TIME.matcher(line);
        if (!m.find()) return;
        time = (m.group(1) == null ? 0 : Integer.parseInt(m.group(1)) * 60) + Integer.parseInt(m.group(2));
        timeAt = System.currentTimeMillis();
    }

    private static void heard(String line) {
        Minecraft mc = Minecraft.getInstance();
        RiftStep s = current();
        if (mc.player == null || s == null) return;
        Matcher m = NPC.matcher(line);
        String who = s.rule("talk");
        if (who != null && m.matches() && m.group(1).toLowerCase(Locale.ROOT).contains(who.toLowerCase(Locale.ROOT))) talkedAt = System.currentTimeMillis();
        m = TERMINAL.matcher(line);
        if (m.matches()) for (int i = 0; i < s.at().size(); i++) if (s.has("colors") && s.at().get(i).label().equalsIgnoreCase(m.group(1))) mark(s, i);
        if (line.startsWith("SOUL! You unlocked an Enigma Soul") || line.startsWith("You have already found that Enigma Soul")) soul(mc.player.position());
    }

    /** Which soul it was is a matter of where you are: any of them may be found out of turn. */
    private static void soul(Vec3 me) {
        RiftStep best = null;
        double near = SOUL;
        for (RiftStep s : steps) if (s.has("soul")) for (RiftStep.Place p : s.at()) {
            double d = p.pos().distanceTo(me);
            if (d < near) { near = d; best = s; }
        }
        // Some move about, or sit at the end of a course the step only starts.
        if (best == null && current.has("soul")) best = current;
        if (best != null) complete(best, false);
    }

    // ── Hypixel's own list ────────────────────────────────────────────────────

    /** Its ticks are the truth about what was done before Clover was there to see it. */
    private static void readMenu(Minecraft mc) {
        if (!(mc.gui.screen() instanceof AbstractContainerScreen<?> screen)) { menu = null; return; }
        String title = Text.plain(screen.getTitle());
        if (!title.startsWith("Rift Guide")) return;
        if (menu != screen) {
            menu = screen;
            menuRead = 0;
        }
        // The items come a moment after the window. A few looks catch them all.
        if (menuRead++ > 8) return;
        StringBuilder where = new StringBuilder(title);
        Set<String> found = new HashSet<>();
        for (Slot slot : screen.getMenu().slots) {
            if (slot.container == mc.player.getInventory() || !slot.hasItem()) continue;
            String name = Text.plain(slot.getItem().getHoverName());
            ItemLore lore = slot.getItem().get(DataComponents.LORE);
            if (lore != null) lore.lines().forEach(l -> { if (Text.plain(l).startsWith("To Rift Guide")) where.append(' ').append(Text.plain(l)); });
            if (name.startsWith("✔")) found.add(name.substring(1).trim());
        }
        String area = "";
        for (RiftStep.Chapter c : chapters) if (where.indexOf(c.title()) >= 0) area = c.title();
        if (where.indexOf("Mountaintop") >= 0) area = "Mountaintop";
        String at = area;
        if (found.stream().map(n -> n + "@" + at).filter(ticked::add).toList().isEmpty()) return;
        sync();
    }

    private static boolean ticked(String task) {
        if (task.contains("@")) return ticked.contains(task);
        for (String t : ticked) if (t.substring(0, t.lastIndexOf('@')).equalsIgnoreCase(task)) return true;
        return false;
    }

    private static void sync() {
        int before = done.size(), last = -1;
        for (int i = 0; i < steps.size(); i++) {
            RiftStep s = steps.get(i);
            if (s.tasks().isEmpty() || !s.tasks().stream().allMatch(RiftGuide::ticked)) continue;
            done.add(s.id());
            // Souls can be found in any order, so they say nothing about the way there.
            if (!s.optional() && !s.has("soul")) last = i;
        }
        // Hypixel does not list the small steps, but nobody gets past them without doing them.
        for (int i = 0; i < last; i++) if (steps.get(i).tasks().isEmpty()) done.add(steps.get(i).id());
        changed();
        if (done.size() > before && news) Toast.changed("Rift Guide", "Caught up, " + (done.size() - before) + " more done");
    }

    // ── files ─────────────────────────────────────────────────────────────────

    private static void readProfile() {
        for (String line : SkyBlock.tab()) {
            Matcher m = PROFILE.matcher(line.trim());
            if (!m.matches()) continue;
            // The Rift writes it backwards.
            profile = (here() ? new StringBuilder(m.group(1)).reverse().toString() : m.group(1)).toLowerCase(Locale.ROOT);
            break;
        }
        if (profile.equals(loaded)) return;
        if (dirty) save();
        load();
    }

    private static Path file(String name) {
        return FabricLoader.getInstance().getConfigDir().resolve(name.isEmpty() ? "clover-rift.json" : "clover-rift-" + name + ".json");
    }

    /** Until SkyBlock says which profile this is, the one last played. */
    private static void newest() {
        try (var files = Files.list(FabricLoader.getInstance().getConfigDir())) {
            files.map(p -> SAVED.matcher(p.getFileName().toString())).filter(Matcher::matches)
                    .max(Comparator.comparingLong(m -> file(m.group(1) == null ? "" : m.group(1)).toFile().lastModified()))
                    .ifPresent(m -> profile = m.group(1) == null ? "" : m.group(1));
        } catch (IOException e) {
            System.err.println("[Clover] could not look for Rift progress: " + e);
        }
        load();
    }

    private static void load() {
        loaded = profile;
        done.clear();
        skipped.clear();
        ticked.clear();
        visited.clear();
        history.clear();
        picked = "";
        Path path = file(profile);
        if (Files.exists(path)) try {
            JsonObject o = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            strings(o, "done", done);
            strings(o, "skipped", skipped);
            strings(o, "ticked", ticked);
            if (o.has("picked")) picked = o.get("picked").getAsString();
            if (o.has("visited")) for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("visited").entrySet())
                visited.put(e.getKey(), BitSet.valueOf(new long[]{e.getValue().getAsLong()}));
        } catch (IOException | RuntimeException e) {
            // An unreadable file must not stop the guide; it starts over.
            System.err.println("[Clover] could not read Rift progress: " + e);
        }
        dirty = false;
        choose();
    }

    private static void strings(JsonObject o, String key, Set<String> into) {
        if (o.has(key)) for (JsonElement e : o.getAsJsonArray(key)) into.add(e.getAsString());
    }

    private static void save() {
        if (!dirty || loaded == null) return;
        dirty = false;
        JsonObject o = new JsonObject(), places = new JsonObject();
        o.add("done", array(done));
        o.add("skipped", array(skipped));
        o.add("ticked", array(ticked));
        o.addProperty("picked", picked);
        visited.forEach((id, set) -> { if (!set.isEmpty() && !done.contains(id)) places.addProperty(id, set.toLongArray()[0]); });
        o.add("visited", places);
        try {
            Path path = file(loaded), part = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(part, o.toString());
            Files.move(part, path, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("[Clover] could not save Rift progress: " + e);
        }
    }

    private static JsonArray array(Set<String> of) {
        JsonArray out = new JsonArray();
        of.stream().sorted().forEach(out::add);
        return out;
    }
}
