package com.clover.visual;

import com.clover.CloverClient;
import com.clover.Config;
import com.clover.hud.Pictures;
import com.clover.ui.Draw;
import com.clover.ui.Module;
import com.clover.ui.Setting;
import com.clover.ui.SlotScreen;
import com.clover.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * The inventory's looks: a picture or GIF behind it, and a backing for every slot, the same for
 * all of them or chosen one by one. Nothing but drawing; clicks and items stay the game's.
 */
public final class InventoryStyle {
    private InventoryStyle() { }

    public static final String ID = "inventory.style";
    private static final String OWN = "Game's own", COLOUR = "Colour", PICTURE = "Your picture";
    private static final String FILL = "Fill the window", WHOLE = "Show all of it", STRETCH = "Stretch";
    public static final String NO_SHAPE = "None";
    public static final List<String> SHAPES = List.of(NO_SHAPE, "Rounded", "Square", "Circle", "Glass", "Corners");

    /** How one slot looks. */
    public record Look(String shape, int colour, double strength, boolean outlined, int outline, String picture) {
        public Look shape(String v) { return new Look(v, colour, strength, outlined, outline, picture); }
        public Look colour(int v) { return new Look(shape, v, strength, outlined, outline, picture); }
        public Look strength(double v) { return new Look(shape, colour, v, outlined, outline, picture); }
        public Look outlined(boolean v) { return new Look(shape, colour, strength, v, outline, picture); }
        public Look outline(int v) { return new Look(shape, colour, strength, outlined, v, picture); }
        public Look picture(String v) { return new Look(shape, colour, strength, outlined, outline, v); }
    }

    private static boolean enabled = true, chests = true, border = true, smooth = true, portrait = true;
    private static String background = OWN, fit = FILL, picture = "";
    private static double pictureStrength = 100, darken = 25, zoom = 100, across = 50, down = 50, speed = 100, windowStrength = 85;
    private static int windowColour = 0xFF0E1A14, borderColour = 0xFF5FD38A, textColour = 0xFFF2FAF4;
    private static Look all = new Look(NO_SHAPE, 0xFF000000, 45, true, 0xFFFFFFFF, "");
    private static final Map<String, Look> single = new TreeMap<>();

    private static String message = "";
    private static long messageAt;

    public static Module module() {
        return new Module(ID, "Custom Inventory", "Your own picture or GIF, and a backing for each slot.", "Inventory",
                () -> enabled, v -> enabled = v, List.of(
                new Setting.Section("Background", "What is behind your items."),
                new Setting.Note("Your picture", InventoryStyle::status),
                new Setting.Action("Choose a picture", "A PNG, JPG or GIF from your computer.", "Choose", () -> Pictures.choose(InventoryStyle::picture, InventoryStyle::say)),
                new Setting.Choice("Show", "Your picture, one colour, or the game's own window.", List.of(OWN, COLOUR, PICTURE), () -> background, InventoryStyle::background),
                new Setting.Choice("Picture fit", "What to do when it is not the window's shape.", List.of(FILL, WHOLE, STRETCH), () -> fit, v -> fit = v),
                new Setting.Slider("Zoom", "Go closer into the picture.", 100, 400, 5, () -> zoom, v -> zoom = v, "%"),
                new Setting.Slider("Left or right", "Which part shows when the sides are cut off.", 0, 100, 1, () -> across, v -> across = v, "%"),
                new Setting.Slider("Up or down", "Which part shows when the top or bottom is cut off.", 0, 100, 1, () -> down, v -> down = v, "%"),
                new Setting.Slider("Picture strength", "Lower lets the game show through.", 10, 100, 5, () -> pictureStrength, v -> pictureStrength = v, "%"),
                new Setting.Slider("Darken", "Dims the picture so items stand out.", 0, 90, 5, () -> darken, v -> darken = v, "%"),
                new Setting.Action("Remove the picture", "The file you chose it from is not touched.", "Remove", () -> picture("")),
                new Setting.Section("Window", "The frame around it."),
                new Setting.Toggle("Chests too", "Also behind chests and server menus.", () -> chests, v -> chests = v),
                new Setting.Color("Window colour", "For the colour background, and behind a see-through picture.", () -> windowColour, v -> windowColour = v),
                new Setting.Slider("Window strength", "How solid that colour is.", 0, 100, 5, () -> windowStrength, v -> windowStrength = v, "%"),
                new Setting.Toggle("Border", "A line around the window.", () -> border, v -> border = v),
                new Setting.Color("Border colour", "", () -> borderColour, v -> borderColour = v),
                new Setting.Color("Text colour", "The window's own words, like Crafting.", () -> textColour, v -> textColour = v),
                new Setting.Section("Slots", "The backing behind every slot."),
                new Setting.Action("Slots one by one", "Give single slots their own look or picture.", "Open", SlotScreen::open),
                new Setting.Choice("Slot shape", "None leaves slots without a backing.", SHAPES, () -> all.shape(), v -> all = all.shape(v)),
                new Setting.Color("Slot colour", "Shows once a slot shape is picked.", () -> all.colour(), v -> all = all.colour(v)),
                new Setting.Slider("Slot strength", "How solid the backing is.", 0, 100, 5, () -> all.strength(), v -> all = all.strength(v), "%"),
                new Setting.Toggle("Slot outline", "A thin line around each slot.", () -> all.outlined(), v -> all = all.outlined(v)),
                new Setting.Color("Slot outline colour", "", () -> all.outline(), v -> all = all.outline(v)),
                new Setting.Action("Slot picture", "A picture or GIF inside every slot.", "Choose", () -> Pictures.choose(n -> replaceAll(n), InventoryStyle::say)),
                new Setting.Action("Remove slot picture", "", "Remove", () -> replaceAll("")),
                Setting.Section.advanced("GIF speed and drawing."),
                new Setting.Slider("GIF speed", "100% is the GIF's own speed.", 25, 400, 5, () -> speed, v -> speed = v, "%"),
                new Setting.Toggle("Smooth pictures", "Turn off for sharp pixel art.", () -> smooth, v -> smooth = v),
                new Setting.Toggle("Backing behind you", "A dark box behind your character.", () -> portrait, v -> portrait = v)));
    }

    // -- choosing --------------------------------------------------------------------

    private static void say(String s) {
        message = s;
        messageAt = System.currentTimeMillis();
    }

    private static String status() {
        if (System.currentTimeMillis() - messageAt < 6000) return message;
        return picture.isEmpty() ? "None yet. Choose one below, or drag a picture or GIF onto this window." : picture + ". Drag another onto this window to change it.";
    }

    /** What the last failed choice said, for the slot editor; empty after a few seconds. */
    public static String message() { return System.currentTimeMillis() - messageAt < 6000 ? message : ""; }

    public static void fail(String s) { say(s); }

    /** A file dragged onto this feature's page. */
    public static void dropped(List<Path> files) {
        if (!files.isEmpty()) Pictures.add(files.getFirst(), InventoryStyle::picture, InventoryStyle::say);
    }

    private static void background(String v) {
        // Without the game's own window there is no grid either, so give the slots one.
        if (background.equals(OWN) && !v.equals(OWN) && all.shape().equals(NO_SHAPE)) all = all.shape("Rounded");
        background = v;
    }

    private static void picture(String name) {
        String was = picture;
        picture = name;
        if (!name.isEmpty()) {
            enabled = true;
            background(PICTURE);
            say("Added " + name);
        } else {
            if (background.equals(PICTURE)) background = OWN;
            if (!was.isEmpty()) say("Removed " + was);
        }
        tidy(was);
        Config.save(CloverClient.registry());
    }

    private static void replaceAll(String name) {
        String was = all.picture();
        all = all.picture(name);
        if (!name.isEmpty()) enabled = true;
        tidy(was);
        Config.save(CloverClient.registry());
    }

    /** Deletes a picture's copy once nothing uses it. */
    private static void tidy(String name) {
        if (name.isEmpty() || name.equals(picture) || name.equals(all.picture())) return;
        for (Look look : single.values()) if (name.equals(look.picture())) return;
        Pictures.delete(name);
    }

    // -- single slots ------------------------------------------------------------------

    /** A name for a slot that is the same in every window: i0 to i40 for the player's own, c0 to c4 for crafting. */
    public static String key(Slot slot) {
        return slot.container instanceof Inventory ? "i" + slot.getContainerSlot() : "c" + slot.index;
    }

    public static Look look(String key) { return single.getOrDefault(key, all); }
    public static boolean own(String key) { return single.containsKey(key); }
    public static boolean anyOwn() { return !single.isEmpty(); }

    /** Gives one slot its own look, or with null the same as the rest again. */
    public static void look(String key, Look look) {
        Look was = look == null ? single.remove(key) : single.put(key, look);
        if (look != null) enabled = true;
        if (was != null && (look == null || !look.picture().equals(was.picture()))) tidy(was.picture());
    }

    // -- drawing -----------------------------------------------------------------------

    private static boolean here(Object screen) {
        return enabled && (screen instanceof InventoryScreen || chests && screen instanceof ContainerScreen);
    }

    /** Whether this draws the window itself, in place of the game's. */
    public static boolean window(Object screen) { return here(screen) && !background.equals(OWN); }

    public static int text() { return Setting.Color.live(textColour); }

    public static void drawWindow(AbstractContainerScreen<?> screen, GuiGraphicsExtractor g) {
        drawWindow(g, screen.leftPos, screen.topPos, screen.imageWidth, screen.imageHeight, screen instanceof InventoryScreen);
    }

    public static void drawWindow(GuiGraphicsExtractor g, int x, int y, int w, int h, boolean player) {
        boolean shown = background.equals(PICTURE) && Pictures.exists(picture);
        int r = shown ? 0 : Theme.RADIUS;
        if (windowStrength > 0) Draw.roundedRect(g, x, y, w, h, r, Draw.alpha(Setting.Color.live(windowColour), (float) windowStrength / 100f));
        if (shown) {
            g.nextStratum();
            Pictures.draw(g, picture, x, y, w, h, fit.equals(FILL) ? Pictures.Fit.FILL : fit.equals(WHOLE) ? Pictures.Fit.WHOLE : Pictures.Fit.STRETCH,
                    (float) zoom / 100f, (float) across / 100f, (float) down / 100f, (float) pictureStrength / 100f, smooth, (float) speed / 100f);
            g.nextStratum();
            if (darken > 0) Draw.rect(g, x, y, w, h, Draw.alpha(0xFF000000, (float) darken / 100f));
        }
        if (border) Draw.roundedRing(g, x, y, w, h, r, Setting.Color.live(borderColour));
        if (!player) return;
        if (portrait) Draw.roundedRect(g, x + 26, y + 8, 49, 70, 3, 0x73000000);
        // The arrow from the crafting squares to what they make.
        int c = Draw.alpha(text(), .8f);
        Draw.rect(g, x + 135, y + 35, 11, 2, c);
        for (int i = 0; i < 4; i++) Draw.rect(g, x + 143 + i, y + 32 + i, 1, 8 - i * 2, c);
    }

    /** The window without a screen, for the slot editor. The game's own is drawn from its picture. */
    public static void drawPreview(GuiGraphicsExtractor g, int w, int h) {
        if (background.equals(OWN)) g.blit(net.minecraft.client.renderer.RenderPipelines.GUI_TEXTURED, AbstractContainerScreen.INVENTORY_LOCATION, 0, 0, 0f, 0f, w, h, 256, 256);
        else drawWindow(g, 0, 0, w, h, true);
        g.nextStratum();
    }

    public static void drawSlots(AbstractContainerScreen<?> screen, GuiGraphicsExtractor g) {
        if (!here(screen)) return;
        boolean player = screen instanceof InventoryScreen;
        g.nextStratum();
        for (Slot slot : screen.getMenu().slots)
            if (slot.isActive()) drawSlot(g, screen.leftPos + slot.x, screen.topPos + slot.y,
                    player || slot.container instanceof Inventory ? look(key(slot)) : all);
        g.nextStratum();
    }

    /** One backing, given the corner its item is drawn at. */
    public static void drawSlot(GuiGraphicsExtractor g, int x, int y, Look look) {
        float a = (float) look.strength() / 100f;
        int c = Draw.alpha(Setting.Color.live(look.colour()), a), rim = Draw.alpha(Setting.Color.live(look.outline()), .4f);
        x--;
        y--;
        int r = switch (look.shape()) { case "Rounded", "Glass" -> 4; case "Circle" -> 9; default -> 0; };
        switch (look.shape()) {
            case "Rounded", "Circle", "Square" -> Draw.roundedRect(g, x, y, 18, 18, r, c);
            case "Glass" -> {
                Draw.roundedRect(g, x, y, 18, 18, r, Draw.alpha(c, a * .7f));
                Draw.gradient(g, x, y, 18, 18, r, Draw.alpha(0xFFFFFFFF, .30f * a), Draw.alpha(0xFFFFFFFF, .02f), true);
            }
            case "Corners" -> Draw.corners(g, x, y, 18, 18, 5, c);
            default -> { }
        }
        if (!look.picture().isEmpty()) {
            g.nextStratum();
            Pictures.draw(g, look.picture(), x + 1, y + 1, 16, 16, Pictures.Fit.FILL, 1, .5f, .5f, 1, smooth, (float) speed / 100f);
            g.nextStratum();
        }
        if (look.outlined() && !look.shape().equals(NO_SHAPE) && !look.shape().equals("Corners")) Draw.roundedRing(g, x, y, 18, 18, r, rim);
    }

    // -- saving ------------------------------------------------------------------------

    public static void save(Properties p) {
        p.setProperty("inventory.picture", picture);
        p.setProperty("inventory.slotPicture", all.picture());
        single.forEach((key, l) -> p.setProperty("inventory.slot." + key, String.join("|", l.shape(), Setting.Color.hex(l.colour()),
                String.valueOf(l.strength()), String.valueOf(l.outlined()), Setting.Color.hex(l.outline()), l.picture())));
    }

    public static void load(Properties p) {
        String name = p.getProperty("inventory.picture", "");
        picture = Pictures.exists(name) ? name : "";
        name = p.getProperty("inventory.slotPicture", "");
        all = all.picture(Pictures.exists(name) ? name : "");
        single.clear();
        for (String s : p.stringPropertyNames()) {
            if (!s.matches("inventory\\.slot\\.[ic]\\d{1,2}")) continue;
            String[] v = p.getProperty(s).split("\\|", -1);
            try {
                int colour = Setting.Color.parse(v[1]), outline = Setting.Color.parse(v[4]);
                double strength = Double.parseDouble(v[2]);
                if (v.length != 6 || !SHAPES.contains(v[0]) || colour == Setting.Color.INVALID || outline == Setting.Color.INVALID || !(strength >= 0 && strength <= 100)) continue;
                single.put(s.substring("inventory.slot.".length()).toLowerCase(Locale.ROOT),
                        new Look(v[0], colour, strength, Boolean.parseBoolean(v[3]), outline, Pictures.exists(v[5]) ? v[5] : ""));
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException handEdited) {
                // That slot looks like the rest again.
            }
        }
    }
}
