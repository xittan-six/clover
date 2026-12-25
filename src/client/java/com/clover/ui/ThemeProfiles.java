package com.clover.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * The player's own themes: named sets of colours with an emblem, each started from another theme
 * and saved beside the built-in ones.
 *
 * The one in use is edited in place, so every change shows on the menu as it is made.
 */
public final class ThemeProfiles {
    private ThemeProfiles() { }

    public static final int MAX = 12, NAME_LENGTH = 20;

    /** A theme being kept: what was picked, and the palette made from it. */
    private static final class Profile {
        String name;
        Palette base;
        int bg, accent, accent2, trim, text;
        Palette.Motif emblem;
        UiSounds.Voice voice;
        Palette palette;

        void rebuild() { palette = Palette.custom(name, base, bg, accent, accent2, trim, text, emblem); }
    }

    private static final List<Profile> profiles = new ArrayList<>();
    private static List<Palette> palettes = Palette.ALL;
    private static Profile deleted;
    /** Goes up when a theme is added, removed, renamed or switched to, so pages know to lay out again. */
    private static int version;

    static int version() { return version; }

    /** Every theme there is: the built-in ones, then the player's. */
    static List<Palette> palettes() { return palettes; }

    static List<Palette> own() { return palettes.subList(Palette.ALL.size(), palettes.size()); }

    static boolean full() { return profiles.size() >= MAX; }

    static boolean canRestore() { return deleted != null && !full(); }

    static String deletedName() { return deleted == null ? "" : deleted.name; }

    private static void changed() {
        List<Palette> all = new ArrayList<>(Palette.ALL);
        for (Profile p : profiles) all.add(p.palette);
        palettes = List.copyOf(all);
    }

    private static Profile active() {
        for (Profile p : profiles) if (p.palette == Theme.palette()) return p;
        return null;
    }

    /** Whether the theme in use is one of the player's. */
    static boolean editing() { return active() != null; }

    /** The instrument a theme plays: the player's choice for their own, the emblem's for the rest. */
    static UiSounds.Voice voice(Palette p) {
        for (Profile own : profiles) if (own.palette == p) return own.voice;
        return UiSounds.Voice.of(p.motif());
    }

    // ── adding, removing, choosing ────────────────────────────────────────────

    static void select(Palette p) {
        Theme.set(p);
        UiSounds.selected(p);
        version++;
    }

    /** Copies the theme in use into a new one of the player's, and switches to it. */
    static void create() {
        if (full()) return;
        Palette from = Theme.palette();
        Profile source = active(), p = new Profile();
        p.base = source == null ? from : source.base;
        p.bg = from.bg();
        p.accent = from.accent();
        p.accent2 = from.accent2();
        p.trim = from.crown();
        p.text = from.text();
        p.emblem = from.motif();
        p.voice = voice(from);
        p.name = free(source == null ? "My " + from.name() : from.name());
        add(p);
    }

    private static void add(Profile p) {
        p.rebuild();
        profiles.add(p);
        changed();
        select(p.palette);
    }

    /** Takes the theme in use away and goes back to the one it started from. */
    static void delete() {
        Profile p = active();
        if (p == null) return;
        profiles.remove(p);
        deleted = p;
        changed();
        select(p.base);
    }

    static void restore() {
        if (!canRestore()) return;
        Profile p = deleted;
        deleted = null;
        p.name = free(p.name);
        add(p);
    }

    private static boolean taken(String name, Profile except) {
        for (Palette p : Palette.ALL) if (p.name().equalsIgnoreCase(name)) return true;
        for (Profile p : profiles) if (p != except && p.name.equalsIgnoreCase(name)) return true;
        return false;
    }

    private static String free(String wanted) {
        String name = cut(wanted, NAME_LENGTH);
        for (int i = 2; taken(name, null); i++) name = cut(wanted.replaceFirst(" \\d+$", ""), NAME_LENGTH - 3) + " " + i;
        return name;
    }

    private static String cut(String s, int length) { return s.length() <= length ? s : s.substring(0, length).trim(); }

    // ── editing ───────────────────────────────────────────────────────────────

    /** Shows an edit at once: a cross-fade on every step of a drag would trail behind the cursor. */
    private static void edited(Profile p) {
        p.rebuild();
        changed();
        Theme.apply(p.palette);
    }

    private interface Edit { void to(Profile p, int colour); }
    private interface Read { int of(Profile p); }

    private static Setting.Color colour(String label, String description, Read read, Edit edit) {
        return new Setting.Color(label, description, () -> {
            Profile p = active();
            return p == null ? 0xFFFFFFFF : 0xFF000000 | read.of(p);
        }, v -> {
            Profile p = active();
            if (p == null) return;
            edit.to(p, v & 0xFFFFFF);
            edited(p);
        }, false);
    }

    /** The rows for the theme in use, when it is the player's. */
    private static final List<Setting> ROWS = List.of(
            new Setting.Section("Your theme", "Changes show as you make them."),
            new Setting.Text("Theme name", "Up to " + NAME_LENGTH + " letters. No two themes share a name.", NAME_LENGTH,
                    () -> active() == null ? "" : active().name, v -> {
                        Profile p = active();
                        if (p == null) return;
                        p.name = v.trim();
                        edited(p);
                        version++;
                    }, v -> !v.isBlank() && !taken(v.trim(), active())),
            new Setting.Choice("Emblem", "The crest on the top edge, and what the clover is made of.",
                    java.util.Arrays.stream(Palette.Motif.values()).map(Palette.Motif::label).toList(),
                    () -> active() == null ? "" : active().emblem.label(), v -> {
                        Profile p = active();
                        if (p == null || Palette.Motif.named(v) == null) return;
                        p.emblem = Palette.Motif.named(v);
                        edited(p);
                    }),
            new Setting.Choice("Sounds", "What the menu plays. Picking one lets you hear it.", UiSounds.Voice.labels(),
                    () -> active() == null ? "" : active().voice.label(), v -> {
                        Profile p = active();
                        if (p == null || UiSounds.Voice.named(v) == null) return;
                        p.voice = UiSounds.Voice.named(v);
                        UiSounds.selected(p.palette);
                    }),
            colour("Background", "The tint of the glass. It is always darkened so text stands out.", p -> p.bg, (p, c) -> p.bg = c),
            colour("Main color", "Switches, sliders and whatever is selected.", p -> p.accent, (p, c) -> p.accent = c),
            colour("Second color", "What the main color fades into.", p -> p.accent2, (p, c) -> p.accent2 = c),
            colour("Trim", "The metal of the emblem, the scrolls and the edges.", p -> p.trim, (p, c) -> p.trim = c),
            colour("Text", "Lightened if it would be too dark to read.", p -> p.text, (p, c) -> p.text = c),
            new Setting.Action("Make a copy", "Try something without losing this one.", "Copy", ThemeProfiles::create),
            new Setting.Action("Delete this theme", "You can bring it back until you close the game.", "Delete", ThemeProfiles::delete));

    /** What the Appearance page shows above its own settings. {@code gallery}: it has a tile for making one already. */
    static List<Setting> rows(boolean gallery) {
        if (editing()) return ROWS;
        List<Setting> out = new ArrayList<>();
        out.add(new Setting.Section(gallery ? "Deleted theme" : "Your themes", gallery ? "" : "Start from the theme you are using."));
        if (!full() && !gallery) out.add(new Setting.Action("New theme", "Copies this theme so you can change its colors and emblem.", "Create", ThemeProfiles::create));
        if (canRestore()) out.add(new Setting.Action("Bring back " + deletedName(), "The theme you deleted.", "Restore", ThemeProfiles::restore));
        return out.size() == 1 ? List.of() : out;
    }

    // ── saved with the rest of the config ─────────────────────────────────────

    public static void save(Properties out) {
        out.setProperty("palette", Theme.palette().name());
        for (int i = 0; i < profiles.size(); i++) {
            Profile p = profiles.get(i);
            String key = "theme." + i + ".";
            out.setProperty(key + "name", p.name);
            out.setProperty(key + "base", p.base.name());
            out.setProperty(key + "emblem", p.emblem.label());
            out.setProperty(key + "sounds", p.voice.label());
            out.setProperty(key + "colors", String.join(",", hex(p.bg), hex(p.accent), hex(p.accent2), hex(p.trim), hex(p.text)));
        }
    }

    private static String hex(int colour) { return Setting.Color.hex(0xFF000000 | colour); }

    /** A theme that cannot be read is left out; the rest still load. */
    public static void load(Properties in) {
        profiles.clear();
        for (int i = 0; i < MAX; i++) {
            String key = "theme." + i + ".", name = in.getProperty(key + "name"), colours = in.getProperty(key + "colors");
            if (name == null || name.isBlank() || colours == null) continue;
            String[] parts = colours.split(",");
            int[] c = new int[5];
            boolean good = parts.length == c.length;
            for (int k = 0; good && k < c.length; k++) {
                int v = Setting.Color.parse(parts[k]);
                good = v != Setting.Color.INVALID && v != Setting.Color.CHROMA;
                c[k] = v & 0xFFFFFF;
            }
            if (!good) {
                System.err.println("[Clover] dropping unreadable theme " + name.toLowerCase(Locale.ROOT));
                continue;
            }
            Profile p = new Profile();
            Palette base = Palette.builtIn(in.getProperty(key + "base"));
            p.base = base == null ? Palette.CLOVER : base;
            Palette.Motif emblem = Palette.Motif.named(in.getProperty(key + "emblem"));
            p.emblem = emblem == null ? p.base.motif() : emblem;
            UiSounds.Voice voice = UiSounds.Voice.named(in.getProperty(key + "sounds"));
            p.voice = voice == null ? UiSounds.Voice.of(p.emblem) : voice;
            p.name = free(name.trim());
            p.bg = c[0]; p.accent = c[1]; p.accent2 = c[2]; p.trim = c[3]; p.text = c[4];
            p.rebuild();
            profiles.add(p);
        }
        changed();
        version++;
        String wanted = in.getProperty("palette");
        Palette chosen = Palette.builtIn(wanted);
        for (Profile p : profiles) if (p.name.equals(wanted)) chosen = p.palette;
        // Instant: a theme saved last session must not wash in on startup.
        if (chosen != null) Theme.apply(chosen);
    }
}
