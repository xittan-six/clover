package com.clover.ui;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** Activity-based browser entries. Original modules still own every saved value and action. */
public final class FeatureCatalog {
    private FeatureCatalog() { }

    /**
     * The switches that head each feature on a grouped page. Drawn alike, one
     * feature reads as one more setting of the feature above it, so the page sets these apart.
     * Weak, because a page rebuilds its rows whenever a feature's settings change.
     */
    private static final java.util.Set<Setting> HEADS = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    static boolean head(Setting setting) {
        return HEADS.contains(setting);
    }

    public static void publicLayout(ModuleRegistry registry) {
        Catalog c = new Catalog(registry);
        c.single("hud.stats", "General");
        c.single("visual.gifs", "General");
        c.single("visual.windowOpacity", "General");
        c.single("qol.commands", "General");
        c.single("tools.ask", "General");
        c.single("tools.talismans", "General");
        c.single("clover.updates", "General");
        c.single("qol.toggleSprint", "Movement");
        c.single("hud.scoreboard", "HUD");
        c.single("hud.armor", "HUD");
        c.single("hud.pet", "HUD");
        c.single("hud.cooldowns", "HUD");
        c.single("hud.inventoryPreview", "HUD");
        c.single("hud.darkAuction", "HUD");
        c.single("hud.arachne", "HUD");
        c.single("item_customize", "Visual");
        c.single("visual.nick", "Visual");
        c.single("visual.camera", "Visual");
        c.single("visual.animations", "Visual");
        c.single("visual.noItemReset", "Visual");
        c.single("visual.fullbright", "Visual");
        c.single("visual.noFog", "Visual");
        c.single("visual.explosionParticles", "Visual");
        c.single("visual.hypixelPack", "Visual");
        c.single("qol.damage", "Visual");
        c.single("visual.etherwarp", "Visual");
        c.single("inventory.style", "Inventory");
        c.single("inventory.keyProfiles", "Inventory");
        c.single("inventory.calculator", "Inventory");
        c.single("storage.view", "Inventory");
        c.single("storage.preview", "Inventory");
        c.single("inventory.slotLock", "Inventory");
        c.single("inventory.loadoutKeys", "Inventory");
        c.single("inventory.sellList", "Inventory");
        c.single("inventory.recipes", "Inventory");
        c.single("visual.rarity", "Inventory");
        c.single("inventory.armorHex", "Inventory");
        c.single("qol.auctionTotal", "Inventory");
        c.single("tools.museum", "Inventory");
        c.single("chat.messages", "Chat & Alerts");
        c.single("alerts", "Chat & Alerts");
        c.single("chat.drops", "Chat & Alerts");
        c.single("qol.copychat", "Chat & Alerts");
        c.single("chat.spam", "Chat & Alerts");
        c.single("dungeon.partyHealth", "Dungeons");
        c.single("dungeon.score", "Dungeons");
        c.single("dungeon.bloodLine", "Dungeons");
        c.single("dungeon.keyTrail", "Dungeons");
        c.single("dungeon.keyPopup", "Dungeons");
        c.single("dungeon.map", "Dungeons");
        c.single("hud.commissions", "Mining");
        c.single("hud.powder", "Mining");
        c.single("hud.forge", "Mining");
        c.single("mining.hollowsMap", "Mining");
        c.single("mining.crystals", "Mining");
        c.single("mining.powderChests", "Mining");
        c.single("mining.nucleusProfit", "Mining");
        c.single("mining.metalDetector", "Mining");
        c.single("mining.wishingCompass", "Mining");
        c.single("mining.worms", "Mining");
        c.single("mining.raffle", "Mining");
        c.single("mining.king", "Mining");
        c.single("mining.puzzler", "Mining");
        c.single("visual.enderNodes", "The End");
        c.single("rift.guide", "Rift");
        c.single("events.beachBall", "Year of the Seal");
        for (TextAreas.Area a : TextAreas.Area.values()) c.single(a.id(), "Text");
        c.finish(List.of("hud.stats", "visual.gifs", "hud.cooldowns", "alerts", "storage.preview"));
    }

    /** Refreshed only when a child list changes; command rows remain editable after grouping. */
    private static List<Setting> live(List<Module> children, Supplier<List<Setting>> build) {
        return new AbstractList<>() {
            private List<List<Setting>> membership;
            private List<Setting> cached;
            private List<Setting> snapshot() {
                if (membership == null || stale()) {
                    membership = children.stream().map(m -> List.copyOf(m.settings())).toList();
                    cached = List.copyOf(build.get());
                }
                return cached;
            }
            /**
             * By reference, and without a stream. This runs on every get() and size(), so with
             * List.equals a page of thirty rows compared thousands of records a frame.
             */
            private boolean stale() {
                for (int i = 0; i < membership.size(); i++) {
                    List<Setting> was = membership.get(i), now = children.get(i).settings();
                    if (was.size() != now.size()) return true;
                    for (int j = 0; j < was.size(); j++) if (was.get(j) != now.get(j)) return true;
                }
                return false;
            }
            @Override public Setting get(int index) { return snapshot().get(index); }
            @Override public int size() { return snapshot().size(); }
        };
    }

    /** Under a heading only if there is anything for it to head. */
    private static void keys(List<Setting> settings, List<Module> modules) {
        List<Setting> keys = new ArrayList<>();
        for (Module module : modules)
            if (module.togglable() && Keybinds.worthAKey(Keybinds.moduleId(module)))
                keys.add(new Setting.KeyAction(Keybinds.moduleId(module), module.title() + " key",
                        "Assign a shortcut for " + module.title() + ".", "Toggle", module::toggle));
        if (keys.isEmpty()) return;
        settings.add(new Setting.Section("Keybinds", "A shortcut for each switch on this page.", true));
        settings.addAll(keys);
    }

    private static final class Catalog {
        private final ModuleRegistry registry;
        private final Map<String, Module> originals = new LinkedHashMap<>();
        private final Map<String, String> aliases = new LinkedHashMap<>();
        private final List<Module> entries = new ArrayList<>();
        private final java.util.Set<String> originallyVisible = new java.util.HashSet<>();
        private final java.util.Set<String> covered = new java.util.HashSet<>();
        private Catalog(ModuleRegistry registry) {
            this.registry = registry;
            for (Module module : registry.all()) originals.put(module.id(), module);
            registry.grouped(null, "").values().forEach(group -> group.forEach(m -> originallyVisible.add(m.id())));
        }

        private Module require(String id) {
            Module module = originals.get(id);
            if (module == null) throw new IllegalStateException("Missing browser feature: " + id);
            covered.add(id);
            return module;
        }

        private void single(String id, String category) { single(id, category, null, null); }
        private void single(String id, String category, String title, String description) {
            Module old = require(id);
            entries.add(new Module(id, title == null ? old.title() : title, description == null ? old.description() : description,
                    category, old.enabled(), old.setEnabled(), old.settings()));
            aliases.put(id, old.title() + " " + old.category());
        }

        private void group(String id, String title, String description, String category, String... ids) {
            List<Module> children = java.util.Arrays.stream(ids).map(this::require).toList();
            // Each feature's switch heads its own settings, open, with no sections of its own.
            // The page used to be a Controls list of switches and then a collapsed
            // "Slayer Tracker / Readout" section per heading, most holding one setting -
            // three clicks to see three toggles, and a switch far from what it switches.
            List<Setting> settings = live(children, () -> {
                List<Setting> result = new ArrayList<>();
                for (Module child : children) {
                    if (child.togglable()) {
                        Setting.Toggle head = new Setting.Toggle(child.title(), child.description(), child.enabled(), child.setEnabled());
                        HEADS.add(head);
                        result.add(head);
                    }
                    for (Setting setting : child.settings()) if (!(setting instanceof Setting.Section)) result.add(setting);
                }
                keys(result, children);
                return result;
            });
            entries.add(Module.group(id, title, description, category, settings));
            aliases.put(id, children.stream().map(m -> m.title() + " " + m.category()).collect(java.util.stream.Collectors.joining(" ")));
        }

        private void finish(List<String> defaults) {
            // New real features must remain discoverable even before a presentation is assigned.
            for (Module module : originals.values()) if (originallyVisible.contains(module.id()) && !covered.contains(module.id()) && module.implemented())
                single(module.id(), module.category());
            registry.present(entries, aliases, defaults);
        }
    }
}
