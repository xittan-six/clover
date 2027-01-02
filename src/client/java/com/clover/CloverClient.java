package com.clover;

import com.clover.hud.Alerts;
import com.clover.mining.MiningHud;
import com.clover.qol.AuctionTotal;
import com.clover.qol.ChatSpam;
import com.clover.qol.CommandBinds;
import com.clover.qol.CopyChat;
import com.clover.qol.DamageNumbers;
import com.clover.qol.DropAlerts;
import com.clover.qol.SellList;
import com.clover.qol.SlotLock;
import com.clover.storage.SnapshotStore;
import com.clover.storage.StoragePreview;
import com.clover.storage.StorageSearch;
import com.clover.visual.Animations;
import com.clover.visual.ArmorHud;
import com.clover.visual.CameraTweaks;
import com.clover.visual.Cooldowns;
import com.clover.visual.EnderNodeGlow;
import com.clover.visual.Etherwarp;
import com.clover.visual.ExplosionParticles;
import com.clover.visual.Fullbright;
import com.clover.visual.InventoryPreview;
import com.clover.visual.NoFog;
import com.clover.visual.NoItemReset;
import com.clover.visual.PetHud;
import com.clover.visual.RarityOutline;
import com.clover.visual.WindowOpacity;
import com.clover.hud.Alert;
import com.clover.hud.ChatHudDrag;
import com.clover.hud.Gifs;
import com.clover.hud.HudLayout;
import com.clover.hud.HudPlacementScreen;
import com.clover.hud.ServerStats;
import com.clover.hud.Toast;
import com.clover.ui.CloverScreen;
import com.clover.ui.DropdownScreen;
import com.clover.ui.FeatureCatalog;
import com.clover.ui.Keybinds;
import com.clover.ui.Module;
import com.clover.ui.ModuleRegistry;
import com.clover.ui.Setting;
import com.clover.ui.SettingsScreen;
import com.clover.ui.Theme;
import com.clover.ui.UiSounds;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.resources.Identifier;

import java.util.HashSet;
import java.util.Set;

/**
 * Opens the menu and owns the list of modules.
 *
 * The registry lives here rather than in com.clover.ui, which draws modules and knows
 * nothing about which ones exist. Adding a feature is a line in {@link #registry()} and one
 * in {@link FeatureCatalog#publicLayout}.
 */
public class CloverClient implements ClientModInitializer {

    public static final KeyMapping.Category KEYS = KeyMapping.Category.register(id("clover"));

    /**
     * A real KeyMapping, so it can be rebound in Controls, but polled rather than consumed:
     * a KeyMapping's own click counter is dead while a screen is open.
     */
    private static final KeyMapping OPEN = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.clover.menu", InputConstants.Type.KEYBOARD, InputConstants.KEY_RSHIFT, KEYS));

    private static ModuleRegistry registry;
    private boolean keyWasDown;
    private boolean previewOpened;
    /** Which bound keys were down last tick, so a held key fires once. */
    private final Set<Integer> heldBinds = new HashSet<>();

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("clover", path);
    }

    private static int openKey() {
        if (OPEN.isUnbound()) return Keybinds.NONE;
        InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(OPEN);
        return key.getType() == InputConstants.Type.MOUSE ? Keybinds.mouse(key.getValue()) : key.getValue();
    }

    /** Through the game's options, so the choice is saved and Controls shows the same key. */
    private static void openKey(int key) {
        OPEN.setKey(key == Keybinds.NONE ? OPEN.getDefaultKey()
                : Keybinds.isMouse(key) ? InputConstants.Type.MOUSE.getOrCreate(Keybinds.mouseButton(key))
                : InputConstants.Type.KEYBOARD.getOrCreate(key));
        KeyMapping.resetMapping();
        Minecraft.getInstance().options.save();
    }

    /** Built once so a toggle survives closing and reopening the screen. */
    public static ModuleRegistry registry() {
        if (registry == null) {
            registry = new ModuleRegistry();
            registry.add(ServerStats.module());
            registry.add(Gifs.module());
            registry.add(com.clover.hud.Sidebar.module());
            registry.add(ArmorHud.module());
            registry.add(com.clover.chat.Chat.module());
            registry.add(com.clover.mining.Puzzler.module());
            registry.add(PetHud.module());
            registry.add(Cooldowns.module());
            registry.add(InventoryPreview.module());
            registry.add(DamageNumbers.module());
            registry.add(Fullbright.module());
            registry.add(NoFog.module());
            registry.add(ExplosionParticles.module());
            registry.add(com.clover.custom.HypixelPack.module());
            registry.add(Animations.module());
            registry.add(NoItemReset.module());
            registry.add(CameraTweaks.module());
            registry.add(Etherwarp.module());
            registry.add(EnderNodeGlow.module());
            registry.add(WindowOpacity.module());
            registry.add(com.clover.custom.Customize.module());
            registry.add(com.clover.custom.Nick.module());
            registry.add(CommandBinds.module());
            registry.add(com.clover.qol.ToggleSprint.module());
            registry.add(com.clover.update.Updater.module());
            registry.add(RarityOutline.module());
            registry.add(com.clover.visual.InventoryStyle.module());
            registry.add(com.clover.ui.KeyProfiles.module());
            registry.add(com.clover.ui.Calculator.module());
            registry.add(com.clover.storage.StorageView.module());
            registry.add(StoragePreview.module());
            registry.add(SlotLock.module());
            registry.add(com.clover.qol.LoadoutKeys.module());
            registry.add(SellList.module());
            registry.add(com.clover.craft.RecipeHud.module());
            registry.add(com.clover.ask.AskClover.module());
            registry.add(com.clover.ask.TalismanBag.module());
            registry.add(com.clover.ask.MuseumHelper.module());
            registry.add(com.clover.qol.ArmorHex.module());
            registry.add(AuctionTotal.module());
            registry.add(Alerts.module());
            registry.add(DropAlerts.module());
            registry.add(CopyChat.module());
            registry.add(ChatSpam.module());
            registry.add(com.clover.events.BeachBallHelper.module());
            registry.add(com.clover.dungeon.PartyHealth.module());
            registry.add(com.clover.dungeon.DungeonScore.module());
            registry.add(com.clover.dungeon.BloodLine.module());
            registry.add(com.clover.dungeon.KeyTrail.module());
            registry.add(com.clover.dungeon.KeyTrail.popup());
            registry.add(com.clover.dungeon.DungeonMapHud.module());
            com.clover.ui.TextAreas.modules().forEach(registry::add);
            registry.add(MiningHud.commissions());
            registry.add(MiningHud.powder());
            registry.add(MiningHud.forge());
            registry.add(com.clover.mining.HollowsMap.module());
            registry.add(com.clover.mining.CrystalTracker.module());
            registry.add(com.clover.mining.PowderChests.module());
            registry.add(com.clover.mining.NucleusProfit.module());
            registry.add(com.clover.mining.HollowsFinders.detector());
            registry.add(com.clover.mining.HollowsFinders.compass());
            registry.add(com.clover.mining.WormTimer.module());
            registry.add(com.clover.mining.RaffleTickets.module());
            registry.add(com.clover.mining.DwarvenKings.module());
            registry.add(com.clover.events.DarkAuction.module());
            registry.add(com.clover.events.ArachneTracker.module());
            registry.add(com.clover.rift.RiftGuide.module());
            FeatureCatalog.publicLayout(registry);
            Config.load(registry);
            SlotLock.load();
            SellList.load();
        }
        return registry;
    }

    @Override
    public void onInitializeClient() {
        Keybinds.openMenuKey(CloverClient::openKey, CloverClient::openKey);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        PlayStats.init();
        SkyBlock.init();
        // Before every readout, so the GIFs are drawn under them.
        Gifs.init();
        com.clover.hud.Pictures.init();
        com.clover.hud.Sidebar.init();
        ChatHudDrag.init();
        ServerStats.init();
        ArmorHud.init();
        PetHud.init();
        Cooldowns.init();
        com.clover.qol.ToggleSprint.init();
        InventoryPreview.init();
        DamageNumbers.init();
        Etherwarp.init();
        EnderNodeGlow.init();
        com.clover.events.BeachBallHelper.init();
        WindowOpacity.init();
        RarityOutline.init();
        com.clover.custom.Customize.init();
        com.clover.ui.KeyProfiles.init();
        com.clover.ui.Calculator.init();
        StoragePreview.init();
        SlotLock.init();
        com.clover.qol.LoadoutKeys.init();
        SellList.init();
        com.clover.craft.RecipeHud.init();
        com.clover.ask.AskClover.init();
        com.clover.ask.TalismanBag.init();
        com.clover.ask.MuseumHelper.init();
        com.clover.qol.ArmorHex.init();
        Alerts.init();
        DropAlerts.init();
        CopyChat.init();
        ChatSpam.init();
        StorageSearch.init();
        com.clover.storage.StorageView.init();
        SnapshotStore.init();
        com.clover.storage.Equipment.init();
        com.clover.dungeon.PartyHealth.init();
        com.clover.dungeon.DungeonScore.init();
        com.clover.dungeon.BloodLine.init();
        com.clover.dungeon.KeyTrail.init();
        com.clover.dungeon.DungeonMapHud.init();
        MiningHud.init();
        com.clover.mining.HollowsMap.init();
        com.clover.mining.CrystalTracker.init();
        com.clover.mining.PowderChests.init();
        com.clover.mining.NucleusProfit.init();
        com.clover.mining.HollowsFinders.init();
        com.clover.mining.WormTimer.init();
        com.clover.mining.RaffleTickets.init();
        com.clover.mining.DwarvenKings.init();
        com.clover.events.DarkAuction.init();
        com.clover.events.ArachneTracker.init();
        com.clover.mining.Puzzler.init();
        com.clover.chat.Chat.init();
        com.clover.rift.RiftGuide.init();
        com.clover.update.Updater.init();
        HudElementRegistry.addLast(id("alert"), (g, delta) -> Alert.draw(g));
        // Last, so a toast sits over every readout including the popup above.
        HudElementRegistry.addLast(id("messages"), (g, delta) -> com.clover.chat.Popups.draw(g));
        HudElementRegistry.addLast(id("toast"), (g, delta) -> Toast.draw(g));

        // Opened next tick, because the chat screen that ran the command closes itself after this returns.
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(asking("ask")));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(talismans("talismans")));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) ->
                dispatcher.register(ClientCommands.literal("clover").executes(c -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.schedule(() -> open(mc));
                    return 1;
                }).then(ClientCommands.literal("recipes").executes(c -> {
                    Minecraft.getInstance().schedule(com.clover.craft.RecipeHud::open);
                    return 1;
                })).then(com.clover.mining.HollowsMap.command()).then(talismans("talismans")).then(asking("ask")).then(ClientCommands.literal("alert").then(ClientCommands.argument("words", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(c -> {
                    c.getSource().sendFeedback(net.minecraft.network.chat.Component.literal(
                            com.clover.hud.ChatAlerts.add(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "words"))));
                    return 1;
                })))));

        // Saved when a menu closes as well as on exit, so a crash does not cost the session's changes.
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> Config.save(registry()));
        ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            // The game only hears letters while one of its own text boxes has focus. These draw their own.
            if (menu(screen) || screen instanceof HudPlacementScreen || screen instanceof com.clover.ui.SlotScreen
                    || screen instanceof com.clover.custom.CustomizeScreen || screen instanceof com.clover.ui.RecipeScreen
                    || screen instanceof com.clover.ui.AskScreen || screen instanceof com.clover.ui.TalismanScreen
                    || screen instanceof com.clover.ui.MessagesScreen)
                client.onTextInputFocusChange(screen, true);
            if (menu(screen) || screen instanceof HudPlacementScreen)
                ScreenEvents.remove(screen).register(s -> Config.save(registry()));
        });

        // Building the registry loads the config, so do it now rather than on the first open.
        // After the inits above: restoring HUD positions needs the readouts registered.
        registry();
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> talismans(String name) {
        return ClientCommands.literal(name).executes(c -> {
            Minecraft.getInstance().schedule(() -> com.clover.ask.TalismanBag.open(null));
            return 1;
        });
    }

    /** /ask on its own opens the question box, and with a question it opens the answer. */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource> asking(String name) {
        return ClientCommands.literal(name).executes(c -> {
            Minecraft.getInstance().schedule(() -> com.clover.ask.AskClover.open(null));
            return 1;
        }).then(ClientCommands.argument("question", com.mojang.brigadier.arguments.StringArgumentType.greedyString()).executes(c -> {
            String question = com.mojang.brigadier.arguments.StringArgumentType.getString(c, "question");
            Minecraft.getInstance().schedule(() -> com.clover.ask.AskClover.open(question));
            return 1;
        }));
    }

    private static boolean menu(Object screen) {
        return screen instanceof CloverScreen || screen instanceof DropdownScreen || screen instanceof SettingsScreen;
    }

    /** The pages menu always opens on your profile. */
    private static void open(Minecraft client) {
        if (!menu(client.gui.screen())) UiSounds.open();
        if (Theme.dropdown()) {
            client.gui.setScreen(new DropdownScreen(registry()));
            return;
        }
        CloverScreen.home();
        client.gui.setScreen(new CloverScreen("Clover", registry()));
    }

    private void onTick(Minecraft client) {
        if (client.getWindow() == null) return;
        // ./gradlew runClient -PmenuPreview opens the menu over the title screen.
        boolean preview = FabricLoader.getInstance().isDevelopmentEnvironment() && Boolean.getBoolean("clover.menuPreview");
        if (preview && !previewOpened && client.gui.screen() instanceof TitleScreen) {
            previewOpened = true;
            open(client);
        }

        int key = openKey();
        boolean down = key != Keybinds.NONE && Keybinds.isDown(client.getWindow(), key);
        // The press is also counted, because a tap shorter than a tick is never seen held down.
        boolean tapped = false;
        while (OPEN.consumeClick()) tapped = true;
        if ((tapped || down && !keyWasDown) && client.gui.screen() == null && client.level != null) open(client);
        keyWasDown = down;

        Set<Integer> held = new HashSet<>();
        for (int bound : Keybinds.all().values())
            if (Keybinds.isDown(client.getWindow(), bound)) held.add(bound);
        // Only with no screen open, or the press that binds a key would also fire it. Held keys
        // are still tracked behind a menu, so one assigned there does not fire as it closes.
        if (client.gui.screen() == null && client.level != null) fireBinds(held);
        heldBinds.clear();
        heldBinds.addAll(held);
    }

    /** Run whatever the newly pressed keys are for. Walks the registry, so a key cannot outlive its module. */
    private void fireBinds(Set<Integer> down) {
        if (heldBinds.containsAll(down)) return;
        for (Module m : registry().all()) {
            if (pressed(down, Keybinds.get(Keybinds.moduleId(m))) && m.togglable()) {
                m.toggle();
                Toast.toggled(m.title(), m.isEnabled());
            }
        }
        for (Setting.Command bind : CommandBinds.all())
            if (pressed(down, Keybinds.get(bind.id()))) CommandBinds.fire(bind);
        for (Module m : registry().all()) {
            if (!m.implemented() || m.group() || !m.isEnabled() || !m.hasSettings()) continue;
            for (Setting s : m.settings())
                if (s instanceof Setting.KeyAction a && pressed(down, Keybinds.get(a.id()))) a.run().run();
        }
    }

    private boolean pressed(Set<Integer> down, int key) {
        return key != Keybinds.NONE && down.contains(key) && !heldBinds.contains(key);
    }
}
