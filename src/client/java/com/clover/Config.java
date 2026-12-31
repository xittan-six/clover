package com.clover;

import com.clover.ui.Module;
import com.clover.ui.ModuleRegistry;
import com.clover.ui.Keybinds;
import com.clover.ui.Setting;
import com.clover.ui.Theme;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public final class Config {

    private Config() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("clover.properties");
    }

    /** Written to the file, so a later change to a default can tell old configs apart. */
    private static final int VERSION = 2;

    // ── load ──────────────────────────────────────────────────────────────────

    public static void load(ModuleRegistry registry) {
        Path path = file();
        if (!Files.exists(path)) return;

        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(path)) {
            p.load(in);
        } catch (IOException | IllegalArgumentException e) {
            // A corrupt config must not stop the mod loading. Defaults are always a
            // working state, so falling back to them loses preferences and nothing else.
            System.err.println("[Clover] could not read config, using defaults: " + e);
            return;
        }

        registry.loadBrowserState(p);
        Theme.menuStyle(p.getProperty("menuStyle", "Pages"));
        Theme.motion(p.getProperty("animations", "Smooth"));
        try {
            com.clover.ui.UiSounds.volume(Integer.parseInt(p.getProperty("menuSounds", "70").trim()));
        } catch (NumberFormatException ignored) {
            com.clover.ui.UiSounds.volume(70);
        }
        try {
            float opacity = Float.parseFloat(p.getProperty("menuOpacity", Float.toString(Theme.DEFAULT_OPACITY)));
            // Version 1 saved its own default, .86, for everyone; only a value someone chose is kept.
            boolean untouched = "1".equals(p.getProperty("configVersion")) && opacity == .86f;
            Theme.panelOpacity(untouched ? Theme.DEFAULT_OPACITY : opacity);
            Theme.backgroundDim(Float.parseFloat(p.getProperty("backgroundDim", "1")));
        } catch (NumberFormatException keepDefault) { }
        Theme.cursorLight(!"false".equals(p.getProperty("cursorLight")));
        com.clover.hud.ChatHudDrag.enabled(!"false".equals(p.getProperty("chatHudDrag")));
        com.clover.ui.MenuFrame.load(p);
        com.clover.ui.ThemeProfiles.load(p);

        com.clover.hud.Gifs.load(p);
        com.clover.visual.InventoryStyle.load(p);
        com.clover.hud.Sidebar.load(p);
        com.clover.ui.KeyProfiles.load(p);
        com.clover.qol.CommandBinds.load(p);
        com.clover.hud.ChatAlerts.load(p);
        com.clover.ask.AskClover.load(p);
        com.clover.ask.MuseumHelper.load(p);
        com.clover.ui.TextAreas.load(p);
        for (String id : com.clover.hud.HudLayout.ids()) {
            String ss = p.getProperty("hud." + id + ".scale");
            if (ss != null) {
                try {
                    com.clover.hud.HudLayout.setScale(id, Float.parseFloat(ss));
                } catch (NumberFormatException ignored) {
                }
            }
            String sx = p.getProperty("hud." + id + ".x");
            String sy = p.getProperty("hud." + id + ".y");
            if (sx == null || sy == null) continue;
            try {
                com.clover.hud.HudLayout.restore(id, Float.parseFloat(sx), Float.parseFloat(sy));
            } catch (NumberFormatException ignored) {
                // Hand-edited or from an older build: the default position stands.
            }
        }
        com.clover.hud.HudLayout.loadExtras(p);

        for (String name : p.stringPropertyNames()) {
            if (!name.startsWith("bind.")) continue;
            try {
                Keybinds.set(name.substring(5), Integer.parseInt(p.getProperty(name)));
            } catch (NumberFormatException ignored) {
                // Hand-edited: the action stays unbound rather than bound to nonsense.
            }
        }

        for (Module m : registry.all()) {
            // Group cards only present old modules' controls; those stable ids own the saved values.
            if (m.group()) continue;
            String base = "module." + m.id();

            String on = p.getProperty(base + ".enabled");
            if (on != null && m.setEnabled() != null) {
                m.setEnabled().accept(Boolean.parseBoolean(on));
            }

            for (Setting s : m.settings()) {
                String key = base + ".set." + s.label();
                String raw = p.getProperty(key);
                if (raw == null) continue;
                apply(s, raw);
            }
        }
    }

    /**
     * One saved string back into one setting.
     *
     * Every branch is guarded: a config edited by hand, or left over from a build where
     * a slider had a different range, must not throw on startup. A value that no longer
     * makes sense is dropped and the default stands.
     */
    private static void apply(Setting s, String raw) {
        try {
            if (s instanceof Setting.Toggle t) {
                t.set().accept(Boolean.parseBoolean(raw));
            } else if (s instanceof Setting.Slider sl) {
                sl.set().accept(sl.clamp(Double.parseDouble(raw)));
            } else if (s instanceof Setting.Choice c) {
                // Only accept an option that still exists - a renamed or removed choice
                // would otherwise leave the setting holding a value nothing matches.
                if (c.options().contains(raw)) c.set().accept(raw);
            } else if (s instanceof Setting.Color c) {
                int v = Setting.Color.parse(raw);
                if (v != Setting.Color.INVALID) c.set().accept(v);
            } else if (s instanceof Setting.Text t) {
                if (raw.length() <= t.maxLength() && t.valid().test(raw)) t.set().accept(raw);
            }
            // Section and Action hold nothing, so there is nothing to restore.
        } catch (RuntimeException e) {
            System.err.println("[Clover] dropping unreadable setting " + s.label() + ": " + e);
        }
    }

    // ── save ──────────────────────────────────────────────────────────────────

    public static void save(ModuleRegistry registry) {
        com.clover.ui.TextAreas.saving();
        Properties p = new Properties();
        p.setProperty("configVersion", String.valueOf(VERSION));
        registry.saveBrowserState(p);
        com.clover.ui.ThemeProfiles.save(p);
        p.setProperty("menuOpacity", Float.toString(Theme.panelOpacity()));
        p.setProperty("backgroundDim", Float.toString(Theme.backgroundDim()));
        p.setProperty("cursorLight", Boolean.toString(Theme.cursorLight()));
        p.setProperty("menuStyle", Theme.menuStyle());
        p.setProperty("animations", Theme.motion());
        p.setProperty("menuSounds", Integer.toString(com.clover.ui.UiSounds.volume()));
        com.clover.ui.MenuFrame.save(p);
        p.setProperty("chatHudDrag", Boolean.toString(com.clover.hud.ChatHudDrag.enabled()));

        com.clover.hud.Gifs.save(p);
        com.clover.visual.InventoryStyle.save(p);
        com.clover.hud.Sidebar.save(p);
        com.clover.ui.KeyProfiles.save(p);
        com.clover.qol.CommandBinds.save(p);
        com.clover.hud.ChatAlerts.save(p);
        com.clover.ask.AskClover.save(p);
        com.clover.ask.MuseumHelper.save(p);
        com.clover.ui.TextAreas.save(p);
        com.clover.hud.HudLayout.saveExtras(p);
        com.clover.hud.HudLayout.scales().forEach((id, s) -> p.setProperty("hud." + id + ".scale", String.valueOf(s)));
        for (String id : com.clover.hud.HudLayout.ids()) {
            float[] f = com.clover.hud.HudLayout.saved(id);
            if (f == null) continue;            // never moved, so nothing to pin down
            p.setProperty("hud." + id + ".x", String.valueOf(f[0]));
            p.setProperty("hud." + id + ".y", String.valueOf(f[1]));
        }

        Keybinds.all().forEach((id, key) -> p.setProperty("bind." + id, String.valueOf(key)));

        for (Module m : registry.all()) {
            if (m.group()) continue;
            String base = "module." + m.id();
            p.setProperty(base + ".enabled", String.valueOf(m.isEnabled()));

            for (Setting s : m.settings()) {
                String key = base + ".set." + s.label();
                if (s instanceof Setting.Toggle t) {
                    p.setProperty(key, String.valueOf(t.get().getAsBoolean()));
                } else if (s instanceof Setting.Slider sl) {
                    p.setProperty(key, String.valueOf(sl.get().getAsDouble()));
                } else if (s instanceof Setting.Choice c) {
                    p.setProperty(key, c.get().get());
                } else if (s instanceof Setting.Color c) {
                    p.setProperty(key, Setting.Color.hex(c.get().getAsInt()));
                } else if (s instanceof Setting.Text t) {
                    p.setProperty(key, t.get().get());
                }
            }
        }

        try {
            Path path = file();
            Files.createDirectories(path.getParent());
            try (OutputStream out = Files.newOutputStream(path)) {
                p.store(out, "Clover - written on exit and when the menu closes");
            }
        } catch (IOException e) {
            System.err.println("[Clover] could not write config: " + e);
        }
    }
}
