package com.clover.ask;

import com.clover.SkyBlock;
import com.clover.Text;
import com.clover.craft.Materials;
import com.clover.craft.Recipes;
import com.clover.storage.SnapshotStore;
import com.clover.ui.Anim;
import com.clover.ui.Calculator;
import com.clover.ui.Chrome;
import com.clover.ui.CloverFont;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.TalismanScreen;
import com.clover.ui.Theme;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Talisman Guide: which accessories you own, read from your Accessory Bag while it is open and
 * remembered for each profile, and beside the open bag the easiest ones still missing from it.
 */
public final class TalismanBag {
    private TalismanBag() { }

    private static final String ID = "tools.talismans";
    /** "Accessory Bag", "Accessory Bag (1/3)" or "(1/3) Accessory Bag", but not its other menus. */
    private static final Pattern BAG = Pattern.compile("^(?:\\((\\d+)/\\d+\\) )?Accessory Bag(?: \\((\\d+)/\\d+\\))?$");
    private static final int PAD = 7, ROW = 22, HEAD = 26, FOOT = 24, WIDE = 200, LEAST = 110, MOST = 30, TOP = 28;
    private static final float LEAST_ZOOM = .65f;

    private static boolean enabled = true, beside = true;

    /** What each page of the bag last held, and what was marked by hand. */
    private static final Map<Integer, Set<String>> PAGES = new TreeMap<>();
    private static final Set<String> MARKED = new TreeSet<>();
    private static String loaded;

    private static CompletableFuture<Void> warm;
    private static Talismans.Guide guide;
    private static SkyBlock.Mode guideFor;
    private static Set<String> guideOwned = Set.of();
    private static int guideNews;
    private static long guideAt;

    public static Module module() {
        return new Module(ID, "Talisman Guide", "The easiest talismans to get next, for normal and Ironman profiles.", "General",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.KeyAction(ID + ".open", "Guide key", "Opens the guide.", "Open", () -> open(null)),
                new Setting.Toggle("Show beside your bag", "Lists the easiest ones you're missing while your Accessory Bag is open.", () -> beside, v -> beside = v),
                new Setting.Note("How to use it", () -> "Type /talismans, or open your Accessory Bag. Open every page of the bag once, and the guide knows which ones you have. "
                        + "Click one to see how to get it, step by step."),
                new Setting.Note("How easy is worked out", () -> "Clover guesses how long each takes: earning the coins, reaching the collection or slayer level, and gathering the parts. "
                        + "The times are rough and are there to put the quick ones first. Prices are Hypixel's Bazaar and SkyCofl's cheapest auctions.")));
    }

    public static boolean enabled() { return enabled; }

    public static void open(String id) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) mc.gui.setScreen(new TalismanScreen(mc.gui.screen(), id));
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!enabled || mc.player == null || !SkyBlock.here()) return;
            ready();
            if (mc.player.tickCount % 5 == 0 && mc.gui.screen() instanceof AbstractContainerScreen<?> s) read(s);
        });
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof AbstractContainerScreen<?> s) || page(s) < 0) return;
            pressed = false;
            ScreenEvents.afterExtract(screen).register((x, g, mx, my, delta) -> { if (place(s)) draw(s, g, mx, my); });
            ScreenMouseEvents.allowMouseClick(screen).register((x, click) -> {
                pressed = place(s) && over(click.x(), click.y());
                if (!pressed) return true;
                if (click.button() == InputConstants.MOUSE_BUTTON_LEFT) {
                    Talismans.Step hit = at(click.x(), click.y());
                    if (hit != null || overButton(click.x(), click.y())) mc.schedule(() -> mc.gui.setScreen(new TalismanScreen(s, hit == null ? null : hit.id())));
                }
                return false;
            });
            // A release outside the bag would drop what is on the mouse.
            ScreenMouseEvents.allowMouseRelease(screen).register((x, click) -> {
                boolean ours = pressed;
                pressed = false;
                return !ours;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((x, mx, my, sx, sy) -> {
                if (!place(s) || !over(mx, my)) return true;
                scroll = Math.clamp(scroll - (int) Math.round(sy * ROW * 2), 0, maxScroll());
                return false;
            });
        });
    }

    // ── what you own ─────────────────────────────────────────────────────────

    private static int page(AbstractContainerScreen<?> s) {
        Matcher m = BAG.matcher(Text.plain(s.getTitle()).trim());
        if (!m.matches()) return -1;
        String n = m.group(1) != null ? m.group(1) : m.group(2);
        return n == null ? 1 : Integer.parseInt(n);
    }

    private static void read(AbstractContainerScreen<?> s) {
        int page = page(s);
        if (page < 0) return;
        load();
        Set<String> seen = new TreeSet<>();
        boolean filled = false;
        for (Slot slot : s.getMenu().slots) if (!(slot.container instanceof Inventory) && slot.hasItem()) {
            filled = true;
            String id = Materials.id(slot.getItem());
            if (Talismans.is(id)) seen.add(id);
        }
        // The items come a moment after the menu does.
        if (!filled || seen.equals(PAGES.get(page))) return;
        PAGES.put(page, seen);
        save();
    }

    /** Whether the bag has been looked into on this profile. */
    public static boolean seen() {
        load();
        return !PAGES.isEmpty();
    }

    static Set<String> owned() {
        load();
        Set<String> out = new HashSet<>(MARKED);
        PAGES.values().forEach(out::addAll);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            Inventory inventory = mc.player.getInventory();
            for (int i = 0; i < inventory.getContainerSize(); i++) if (!inventory.getItem(i).isEmpty()) {
                String id = Materials.id(inventory.getItem(i));
                if (Talismans.is(id)) out.add(id);
            }
        }
        return out;
    }

    public static boolean has(String id) { return owned().contains(id); }

    /** One the game just handed over. */
    public static void got(String id) {
        load();
        if (MARKED.add(id)) save();
    }

    public static boolean marked(String id) {
        load();
        return MARKED.contains(id);
    }

    /** For one the bag didn't show, or a wrong mark taken back. */
    public static void mark(String id) {
        load();
        if (!MARKED.remove(id)) MARKED.add(id);
        save();
    }

    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve("clover").resolve(profile.isEmpty() ? "talismans.json" : "talismans-" + profile + ".json");
    }

    private static void load() {
        String profile = SnapshotStore.profile();
        if (profile.equals(loaded)) return;
        loaded = profile;
        PAGES.clear();
        MARKED.clear();
        try {
            if (!Files.exists(file(profile))) return;
            JsonObject o = JsonParser.parseString(Files.readString(file(profile))).getAsJsonObject();
            for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("pages").entrySet()) {
                Set<String> ids = new TreeSet<>();
                for (JsonElement id : e.getValue().getAsJsonArray()) ids.add(id.getAsString());
                PAGES.put(Integer.parseInt(e.getKey()), ids);
            }
            for (JsonElement id : o.getAsJsonArray("marked")) MARKED.add(id.getAsString());
        } catch (Exception e) {
            System.err.println("[Clover] talismans unreadable: " + e);
        }
    }

    private static void save() {
        JsonObject o = new JsonObject(), pages = new JsonObject();
        PAGES.forEach((page, ids) -> pages.add("" + page, array(ids)));
        o.add("pages", pages);
        o.add("marked", array(MARKED));
        try {
            Files.createDirectories(file(loaded).getParent());
            Files.writeString(file(loaded), o.toString());
        } catch (Exception e) {
            System.err.println("[Clover] could not save talismans: " + e);
        }
    }

    private static JsonArray array(Set<String> ids) {
        JsonArray a = new JsonArray();
        ids.forEach(a::add);
        return a;
    }

    // ── the guide ────────────────────────────────────────────────────────────

    /** Whether the lists have been read, which starts now if it hasn't. */
    public static boolean ready() {
        if (warm == null) warm = CompletableFuture.runAsync(Talismans::warm);
        return warm.isDone();
    }

    /** The guide for this kind of profile as things stand, or null while the lists are being read. */
    public static Talismans.Guide guide(SkyBlock.Mode mode) {
        if (!ready()) return null;
        long now = System.currentTimeMillis();
        if (guide != null && guideFor == mode && now - guideAt < 250) return guide;
        Set<String> owned = owned();
        int news = Market.news();
        // What you carry changes what the parts still cost, so it is looked at again now and then.
        if (guide != null && guideFor == mode && owned.equals(guideOwned) && news == guideNews && now - guideAt < 10_000) return guide;
        guide = Talismans.guide(mode, owned);
        guideFor = mode;
        guideOwned = owned;
        guideNews = news;
        guideAt = now;
        return guide;
    }

    /** After a mark, so that it shows at once. */
    public static void changed() { guideAt = 0; }

    // ── beside the bag ───────────────────────────────────────────────────────

    private static List<Talismans.Step> list = List.of();
    private static int x, y, w, h, scroll;
    private static float zoom = 1f;
    private static boolean pressed;
    private static final Anim barHot = new Anim(), buttonHot = new Anim();
    private static final Chrome.Tip tip = new Chrome.Tip();

    private static int rowsBottom() { return h - FOOT - 2; }

    private static int maxScroll() { return Math.max(0, list.size() * ROW - (rowsBottom() - HEAD)); }

    /** Left of the bag, or right of it while the calculator is there. False when there is nothing to show or no room. */
    private static boolean place(AbstractContainerScreen<?> s) {
        if (!enabled || !beside || !SkyBlock.here()) return false;
        Talismans.Guide g = guide(SkyBlock.mode());
        if (g == null) return false;
        list = g.missing();
        if (list.size() > MOST) list = list.subList(0, MOST);
        boolean left = !Calculator.isOpen();
        int right = s.leftPos + s.imageWidth, room = (left ? s.leftPos : s.width - right) - 12;
        if (room < LEAST) return false;
        zoom = Math.clamp(room / (float) WIDE, LEAST_ZOOM, 1f);
        w = Math.min(WIDE, (int) (room / zoom));
        x = left ? s.leftPos - 6 - Math.round(w * zoom) : right + 6;
        h = Math.min((int) ((s.height - TOP - TOP) / zoom), HEAD + Math.max(1, Math.min(10, list.size())) * ROW + FOOT + 2);
        y = Math.clamp(s.topPos, TOP, Math.max(TOP, s.height - TOP - Math.round(h * zoom)));
        scroll = Math.clamp(scroll, 0, maxScroll());
        return true;
    }

    private static boolean over(double mx, double my) { return Chrome.contains(x, y, Math.round(w * zoom), Math.round(h * zoom), mx, my); }

    private static boolean overButton(double mx, double my) {
        return Chrome.contains(PAD, h - FOOT + 2, w - 2 * PAD, 16, (mx - x) / zoom, (my - y) / zoom);
    }

    private static Talismans.Step at(double mx, double my) {
        double ly = (my - y) / zoom;
        if (!over(mx, my) || ly < HEAD || ly >= rowsBottom()) return null;
        int i = (int) (ly - HEAD + scroll) / ROW;
        return i < list.size() ? list.get(i) : null;
    }

    private static void draw(AbstractContainerScreen<?> s, GuiGraphicsExtractor g, int mx, int my) {
        Font font = CloverFont.get();
        Talismans.Step hot = at(mx, my);
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().translate(x, y);
        g.pose().scale(zoom, zoom);
        Chrome.panel(g, 0, 0, w, h, Theme.RADIUS, Draw.alpha(Theme.surface(), .94f));
        String title = "Easiest to get next";
        Draw.textBold(g, font, title, PAD + 1, 9, Theme.text());
        String mode = guide.waiting ? "Prices…" : SkyBlock.mode().label;
        if (Draw.boldWidth(font, title) + font.width(mode) + PAD * 3 < w) Draw.textRight(g, font, mode, w - PAD - 1, 9, Theme.dim());
        int max = maxScroll(), bottom = rowsBottom(), wide = w - 2 * PAD - (max > 0 ? 5 : 0);
        if (list.isEmpty()) Draw.text(g, font, "You have them all!", PAD + 2, HEAD + 6, Theme.muted());
        g.enableScissor(0, HEAD, w, bottom);
        for (int i = 0; i < list.size(); i++) {
            int ry = HEAD - scroll + i * ROW;
            if (ry + ROW <= HEAD || ry >= bottom) continue;
            Talismans.Step t = list.get(i);
            Draw.roundedRect(g, PAD, ry, wide, ROW - 2, Theme.RADIUS_SM, t == hot ? Theme.cardHot() : Theme.card());
            g.item(Recipes.stack(t.id()), PAD + 2, ry + 2);
            String gain = "+" + t.gain();
            int gw = font.width(gain);
            Draw.text(g, font, Draw.fit(font, Recipes.known(t.id()).plain(), wide - 32 - gw), PAD + 22, ry + 2, TalismanScreen.colour(t.id()));
            Draw.textRight(g, font, gain, PAD + wide - 5, ry + 2, Theme.accent());
            Draw.text(g, font, Draw.fit(font, t.price() + ", " + low(guide.brief(t)), wide - 28), PAD + 22, ry + 11, Theme.dim());
        }
        g.disableScissor();
        if (max > 0) Draw.scrollbar(g, w - PAD - 2, HEAD, bottom - HEAD, max, scroll, barHot.to(hot != null ? 1 : 0, Theme.EASE_FAST));
        buttonHot.to(overButton(mx, my) ? 1 : 0, Theme.EASE_FAST);
        Chrome.button(g, font, buttonHot, PAD, h - FOOT + 2, w - 2 * PAD, 16, "Open the full guide", true);
        g.pose().popMatrix();
        if (hot != null) tip.offer(hot.id(), "+" + hot.gain() + " Accessory Power. " + guide.brief(hot) + ". Click for the steps.");
        tip.draw(g, font, mx, my, s.width, s.height);
    }

    private static String low(String s) { return s.isEmpty() ? s : Character.toLowerCase(s.charAt(0)) + s.substring(1); }
}
