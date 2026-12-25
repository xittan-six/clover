package com.clover.ui;

import com.clover.CloverClient;
import com.clover.Config;
import com.clover.hud.Toast;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;

/**
 * Whole sets of keys, switched with buttons at the top left of the inventory.
 *
 * A profile holds every key in Controls, other mods' included, and every key set in Clover.
 * The one in use is not a copy: whatever keys are set now are its keys, so changing one the
 * usual way changes the profile, and it is written down when another is switched to.
 */
public final class KeyProfiles {
    private KeyProfiles() { }

    public static final String ID = "inventory.keyProfiles";
    private static final int MOST = 8, NAME = 20;
    private static final int H = 18, GAP = 4, EDGE = 6, FIELD = 104, TRASH = 46;

    private static final class Profile {
        String name;
        Map<String, String> game = new TreeMap<>();
        Map<String, Integer> clover = new TreeMap<>();
        final Anim hover = new Anim();

        Profile(String name) { this.name = name; }
    }

    private static boolean enabled = true, small;
    private static final List<Profile> profiles = new ArrayList<>(List.of(new Profile("Main")));
    private static int active;
    /** Live: the settings page reads this list, so it follows every change. */
    private static final List<Setting> settings = new ArrayList<>();
    /** The one whose Delete was pressed once on the settings page. */
    private static Profile doomed;

    public static Module module() {
        rows();
        return new Module(ID, "Keybind Profiles", "Switch all your keys from your inventory.", "Inventory",
                () -> enabled, v -> enabled = v, settings);
    }

    private static void rows() {
        settings.clear();
        settings.add(new Setting.Note("Your profiles", () -> "Using " + profiles.get(active).name
                + ". Keys you change now, in Controls or in Clover, belong to it. The buttons are at the top left of your inventory."));
        settings.add(new Setting.Action("New profile", "Starts as a copy of the keys you have now.", "New", KeyProfiles::create));
        settings.add(new Setting.Toggle("Small boxes", "The buttons are little squares with one letter. Point at one to see its name.", () -> small, v -> small = v));
        for (Profile p : profiles) {
            settings.add(new Setting.Section(p.name));
            settings.add(new Setting.Action("Use " + p.name, "Switch to these keys.", "Use", () -> use(profiles.indexOf(p))));
            settings.add(new Setting.Action("Rename " + p.name, "", "Rename", () -> {
                Minecraft mc = Minecraft.getInstance();
                mc.gui.setScreen(new TextSettingScreen(mc.gui.screen(), new Setting.Text("Rename " + p.name, "A name of up to " + NAME + " letters.", NAME,
                        () -> p.name, v -> rename(p, v), v -> !v.isBlank())));
            }));
            if (profiles.size() > 1) settings.add(new Setting.Action("Delete " + p.name, "Your other profiles are not touched.", p == doomed ? "Sure?" : "Delete", () -> {
                if (p == doomed) delete(p);
                else {
                    doomed = p;
                    rows();
                }
            }));
        }
    }

    // -- what a profile does -----------------------------------------------------------

    /** Writes the keys that are set now into the profile in use. */
    private static void capture() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) return;
        Profile p = profiles.get(active);
        p.game = new TreeMap<>(p.game);
        for (KeyMapping key : mc.options.keyMappings) p.game.put(key.getName(), key.saveString());
        p.clover = new TreeMap<>(Keybinds.all());
    }

    private static void use(int i) {
        if (i < 0 || i >= profiles.size() || i == active) return;
        capture();
        active = i;
        apply();
        UiSounds.toggled(true);
        saved();
    }

    private static void apply() {
        Minecraft mc = Minecraft.getInstance();
        Profile p = profiles.get(active);
        for (KeyMapping key : mc.options.keyMappings) {
            String to = p.game.get(key.getName());
            // A key from a mod added since: it stays as it is.
            if (to == null) continue;
            try {
                key.setKey(InputConstants.getKey(to));
            } catch (IllegalArgumentException handEdited) {
                key.setKey(key.getDefaultKey());
            }
        }
        KeyMapping.releaseAll();
        KeyMapping.resetMapping();
        mc.options.save();
        for (String id : Keybinds.all().keySet()) Keybinds.clear(id);
        p.clover.forEach(Keybinds::set);
    }

    private static void create() {
        if (profiles.size() >= MOST) {
            Toast.warn("Keybind Profiles", "You can have up to " + MOST);
            return;
        }
        capture();
        Profile from = profiles.get(active), made = new Profile(free());
        made.game = new TreeMap<>(from.game);
        made.clover = new TreeMap<>(from.clover);
        profiles.add(made);
        active = profiles.size() - 1;
        UiSounds.toggled(true);
        saved();
    }

    private static String free() {
        for (int i = profiles.size() + 1; ; i++) {
            String name = "Profile " + i;
            if (profiles.stream().noneMatch(p -> p.name.equals(name))) return name;
        }
    }

    private static void rename(Profile p, String name) {
        name = name.strip();
        if (name.isEmpty()) return;
        p.name = name.length() > NAME ? name.substring(0, NAME) : name;
        saved();
    }

    private static void delete(Profile p) {
        int i = profiles.indexOf(p);
        if (i < 0 || profiles.size() < 2) return;
        boolean using = i == active;
        profiles.remove(i);
        if (using) {
            active = Math.max(0, i - 1);
            apply();
        } else if (i < active) active--;
        UiSounds.toggled(false);
        saved();
    }

    private static void saved() {
        doomed = null;
        rows();
        Config.save(CloverClient.registry());
    }

    /** A command that is gone must not leave its key behind for the next one to be given that id. */
    public static void forget(String id) {
        for (Profile p : profiles) p.clover.remove(id);
    }

    // -- the buttons -------------------------------------------------------------------

    private static Profile renaming;
    private static EditBox field;
    /** Deleting takes a second click, because there is no undo. */
    private static boolean sure;
    private static boolean pressed;
    private static final Anim plus = new Anim(), trash = new Anim();
    private static final Chrome.Tip tip = new Chrome.Tip();

    private record Spot(Profile profile, int x, int y, int w) { }

    public static void init() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof InventoryScreen) && !(screen instanceof CreativeModeInventoryScreen)) return;
            stop();
            ScreenEvents.afterExtract(screen).register((s, g, mx, my, delta) -> { if (enabled) draw(s, g, mx, my, delta); });
            ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> !(pressed = enabled && click(s, click.x(), click.y(), click.button())));
            // The inventory drops the item on the mouse when it hears a release outside itself.
            ScreenMouseEvents.allowMouseRelease(screen).register((s, click) -> {
                boolean ours = pressed;
                pressed = false;
                return !ours;
            });
            ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> !key(event));
            ScreenKeyboardEvents.allowCharType(screen).register((s, event) -> {
                if (field == null) return true;
                field.charTyped(event);
                return false;
            });
            ScreenEvents.remove(screen).register(s -> commit());
        });
    }

    /**
     * One letter for each profile: the first of its name, or when another has that one already
     * the start of a later word, then anything in the name. So Mining and Main are M and A,
     * and Profile 2 and Profile 3 are P and 3.
     */
    private static List<String> letters() {
        List<String> out = new ArrayList<>();
        for (Profile p : profiles) {
            List<String> choices = new ArrayList<>();
            for (String word : p.name.strip().split("\\s+")) choices.add(letter(word.codePointAt(0)));
            p.name.codePoints().filter(Character::isLetterOrDigit).forEach(c -> choices.add(letter(c)));
            out.add(choices.stream().filter(c -> !out.contains(c)).findFirst().orElse(choices.getFirst()));
        }
        return out;
    }

    private static String letter(int c) { return Character.toString(Character.toUpperCase(c)); }

    /** Each button's place, wrapping before it reaches the middle of the screen. Null is the plus. */
    private static List<Spot> spots(Screen s) {
        Font font = CloverFont.get();
        List<Spot> out = new ArrayList<>();
        int x = EDGE, y = EDGE, right = Math.max(150, s.width / 2);
        for (int i = 0; i <= profiles.size(); i++) {
            Profile p = i < profiles.size() ? profiles.get(i) : null;
            if (p == null && profiles.size() >= MOST) break;
            int w = p == null ? H : p == renaming ? FIELD + (profiles.size() > 1 ? TRASH : 0) : small ? H : font.width(p.name) + 16;
            if (x > EDGE && x + w > right) {
                x = EDGE;
                y += H + GAP;
            }
            out.add(new Spot(p, x, y, w));
            x += w + GAP;
        }
        return out;
    }

    private static void draw(Screen s, GuiGraphicsExtractor g, int mx, int my, float delta) {
        Font font = CloverFont.get();
        g.nextStratum();
        List<String> letters = small ? letters() : List.of();
        for (Spot b : spots(s)) {
            Profile p = b.profile();
            boolean over = Chrome.contains(b.x(), b.y(), b.w(), H, mx, my);
            if (p != null && p == renaming) {
                Draw.box(g, b.x(), b.y(), FIELD - 2, H, Theme.RADIUS_SM, Draw.alpha(Theme.input(), .95f), Theme.accent());
                field.setX(b.x() + 6);
                field.setY(b.y() + 5);
                field.extractRenderState(g, mx, my, delta);
                if (profiles.size() > 1) {
                    trash.to(mx >= b.x() + FIELD && over ? 1 : 0, Theme.EASE_FAST);
                    button(g, font, trash, b.x() + FIELD, b.y(), TRASH, sure ? "Sure?" : "Delete", false);
                    if (sure) Draw.roundedRing(g, b.x() + FIELD, b.y(), TRASH, H, Theme.RADIUS_SM, Theme.neg());
                }
                continue;
            }
            Anim hover = p == null ? plus : p.hover;
            hover.to(over ? 1 : 0, Theme.EASE_FAST);
            boolean using = p != null && p == profiles.get(active);
            String label = p == null ? "+" : small ? letters.get(profiles.indexOf(p)) : p.name;
            button(g, font, hover, b.x(), b.y(), b.w(), label, using);
            if (!over || renaming != null) continue;
            tip.offer(p == null ? "+" : p, p == null ? "New keybind profile, a copy of the keys you have now"
                    : (small ? p.name + ". " : "") + (p == profiles.get(active) ? "In use. Click to rename or delete" : "Click to use these keys. Right-click to rename or delete"));
        }
        tip.draw(g, font, mx, my, s.width, s.height);
    }

    /**
     * In the theme's own colour whether in use or not. The menu's plain button is a neutral made
     * to sit on a themed panel, and with no panel behind it here it looked the same in every theme.
     */
    static void button(GuiGraphicsExtractor g, Font font, Anim hover, int x, int y, int w, String label, boolean using) {
        button(g, font, hover, x, y, w, H, label, using);
    }

    static void button(GuiGraphicsExtractor g, Font font, Anim hover, int x, int y, int w, int h, String label, boolean using) {
        float a = hover.value();
        Btn.draw(g, hover, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.bg(), .85f), Draw.alpha(Theme.bg(), .85f), Theme.accent(), using ? 1f : .6f);
        float top = using ? 1f : .30f + .20f * a, foot = using ? 1f : .16f + .20f * a;
        Draw.gradient(g, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Draw.lerp(Theme.accent(), Theme.text(), using ? .12f * a : 0f), top),
                Draw.alpha(Theme.accent2(), foot), false);
        Draw.roundedRing(g, x, y, w, h, Theme.RADIUS_SM, Draw.alpha(Theme.accent(), using ? 1f : .55f + .45f * a));
        Draw.textCentered(g, font, label, x + w / 2, y + (h - 8) / 2 + Btn.nudge(a), using ? Theme.onAccent() : Theme.text());
    }

    /** Whether the click was for these buttons, so the inventory never hears of it. */
    private static boolean click(Screen s, double mx, double my, int button) {
        for (Spot b : spots(s)) {
            if (!Chrome.contains(b.x(), b.y(), b.w(), H, mx, my)) continue;
            Profile p = b.profile();
            if (p != null && p == renaming) {
                if (mx < b.x() + FIELD) return true;
                if (!sure) sure = true;
                else {
                    stop();
                    delete(p);
                }
                return true;
            }
            commit();
            if (p == null) {
                create();
                start(profiles.get(active));
            } else if (button == InputConstants.MOUSE_BUTTON_RIGHT || p == profiles.get(active)) start(p);
            else use(profiles.indexOf(p));
            return true;
        }
        commit();
        return false;
    }

    /** While a name is typed every key is the field's, or E would close the inventory. */
    private static boolean key(KeyEvent event) {
        if (field == null) return false;
        if (event.key() == InputConstants.KEY_ESCAPE) stop();
        else if (event.key() == InputConstants.KEY_RETURN || event.key() == InputConstants.KEY_NUMPADENTER) commit();
        else field.keyPressed(event);
        return true;
    }

    private static void start(Profile p) {
        renaming = p;
        sure = false;
        field = new EditBox(CloverFont.get(), 0, 0, FIELD - 14, 10, Component.literal("Profile name"));
        field.setBordered(false);
        field.setTextShadow(false);
        field.setTextColor(Theme.text());
        field.setMaxLength(NAME);
        field.setValue(p.name);
        field.setFocused(true);
        // All of it selected, so typing replaces the name.
        field.moveCursorToEnd(false);
        field.setHighlightPos(0);
    }

    private static void commit() {
        if (renaming != null && !field.getValue().strip().equals(renaming.name)) rename(renaming, field.getValue());
        stop();
    }

    private static void stop() {
        renaming = null;
        field = null;
        sure = false;
    }

    // -- saving ------------------------------------------------------------------------

    public static void save(Properties p) {
        capture();
        p.setProperty("keys.active", String.valueOf(active));
        for (int i = 0; i < profiles.size(); i++) {
            Profile q = profiles.get(i);
            String base = "keys." + i + ".";
            p.setProperty(base + "name", q.name);
            q.game.forEach((k, v) -> p.setProperty(base + "game." + k, v));
            q.clover.forEach((k, v) -> p.setProperty(base + "clover." + k, String.valueOf(v)));
        }
    }

    /** Applies nothing: the keys set now are the ones the profile in use had. */
    public static void load(Properties p) {
        List<Profile> read = new ArrayList<>();
        Map<Integer, Profile> at = new HashMap<>();
        for (int i = 0; i < MOST; i++) {
            String name = p.getProperty("keys." + i + ".name", "").strip();
            if (name.isEmpty()) continue;
            Profile q = new Profile(name.length() > NAME ? name.substring(0, NAME) : name);
            String game = "keys." + i + ".game.", clover = "keys." + i + ".clover.";
            for (String s : p.stringPropertyNames()) {
                if (s.startsWith(game)) q.game.put(s.substring(game.length()), p.getProperty(s));
                else if (s.startsWith(clover)) try {
                    q.clover.put(s.substring(clover.length()), Integer.parseInt(p.getProperty(s).trim()));
                } catch (NumberFormatException handEdited) {
                    // That one stays without a key.
                }
            }
            read.add(q);
            at.put(i, q);
        }
        if (read.isEmpty()) return;
        profiles.clear();
        profiles.addAll(read);
        int was = 0;
        try {
            was = Integer.parseInt(p.getProperty("keys.active", "0").trim());
        } catch (NumberFormatException handEdited) {
            // The first one, then.
        }
        active = Math.max(0, profiles.indexOf(at.get(was)));
        rows();
    }
}
