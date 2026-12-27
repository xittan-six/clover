package com.clover.custom;

import com.clover.ui.Module;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns off the texture pack that Hypixel makes your game load.
 *
 * The pack is still downloaded and kept, as Hypixel asks, but it goes underneath the game's
 * own textures and your packs, so nothing in it covers them. It can't be dropped altogether:
 * Hypixel's items and symbols in text only exist there, and would turn into purple squares.
 *
 * That leaves the items, which name one of the pack's pictures as their own. Most of them had a
 * plain look before the pack came, a head or an ordinary item, and are given that back from the
 * list in clover_skins/before_pack.json. An item that came later never had another look, so it
 * keeps the pack's. Only what is drawn changes, never the item itself.
 */
public final class HypixelPack {

    private static final String NAMESPACE = "hypixel_skyblock";
    private static boolean enabled;
    /** The ids of the packs that came from Hypixel. */
    private static final Set<String> OFFERED = ConcurrentHashMap.newKeySet();
    private static Map<String, String> before;

    private record Old(Object item, Object data, Object model, int damage, ItemStack copy) {
    }

    /** By the stack itself, and nothing in a value leads back to its key, so old stacks can go. */
    private static final Cache<ItemStack, Old> DRAWN = CacheBuilder.newBuilder().weakKeys()
            .maximumSize(2000).expireAfterAccess(Duration.ofMinutes(1)).build();

    private HypixelPack() {
    }

    public static Module module() {
        return new Module("visual.hypixelPack", "Hypixel Pack Off",
                "Hides Hypixel's own texture pack and gives items back their old look.", "Visual",
                () -> enabled, HypixelPack::set, List.of());
    }

    private static void set(boolean on) {
        if (on == enabled) return;
        enabled = on;
        DRAWN.invalidateAll();
        // The order of the packs is only read when textures load. Before the first join there is nothing to reorder.
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && !OFFERED.isEmpty() && mc.getConnection() != null) mc.execute(mc::reloadResourcePacks);
    }

    // ── the pack ─────────────────────────────────────────────────────────────

    /** The server asks the game to load a pack. */
    public static void offered(Object id, URL url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        if (host.equals("hypixel.net") || host.endsWith(".hypixel.net")) OFFERED.add(id.toString());
    }

    /** The packs in the order they cover each other, lowest first, with Hypixel's moved to the bottom. */
    public static List<PackResources> order(List<PackResources> packs) {
        if (!enabled || OFFERED.isEmpty()) return packs;
        List<PackResources> under = new ArrayList<>(), over = new ArrayList<>();
        for (PackResources p : packs) (hypixels(p.packId()) ? under : over).add(p);
        if (under.isEmpty()) return packs;
        under.addAll(over);
        return List.copyOf(under);
    }

    /** The game names a server's pack "server/<number>/<id>". */
    private static boolean hypixels(String packId) {
        return packId.startsWith("server/") && OFFERED.contains(packId.substring(packId.lastIndexOf('/') + 1));
    }

    // ── what the items show ──────────────────────────────────────────────────

    /** The frame around a tooltip, or null for the game's own. */
    public static Identifier tooltip(Identifier style) {
        return enabled && style != null && style.getNamespace().equals(NAMESPACE) ? null : style;
    }

    /** The stack to draw in place of this one, the same object when it doesn't use the pack. */
    public static ItemStack withoutPack(ItemStack stack) {
        if (!enabled || stack == null || stack.isEmpty()) return stack;
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        if (model == null || !model.getNamespace().equals(NAMESPACE)) return stack;
        Object data = stack.get(DataComponents.CUSTOM_DATA);
        Old old = DRAWN.getIfPresent(stack);
        if (old == null || old.item != stack.getItem() || old.data != data || old.model != model || old.damage != stack.getDamageValue()) {
            old = new Old(stack.getItem(), data, model, stack.getDamageValue(), plain(stack));
            DRAWN.put(stack, old);
        }
        return old.copy == null ? stack : old.copy;
    }

    /** The stack with its look from before the pack, or null when it never had one. */
    private static ItemStack plain(ItemStack stack) {
        String look = before().get(Customize.skyBlockId(stack));
        if (look == null) {
            // Hypixel sends paper for whatever has no item of its own in the game, and paper says nothing.
            if (stack.is(Items.PAPER)) return null;
            look = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        }
        ItemStack copy = stack.copy();
        boolean head = look.length() >= 32;
        var item = head ? Items.PLAYER_HEAD : BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(look));
        if (item == Items.AIR) return null;
        if (head) copy.set(DataComponents.PROFILE, Looks.profile(SkullAnims.texture(look)));
        copy.set(DataComponents.ITEM_MODEL, item.components().get(DataComponents.ITEM_MODEL));
        return copy;
    }

    /** Read from the jar on first use: SkyBlock id to a head's skin code or the name of an item. */
    static Map<String, String> before() {
        if (before != null) return before;
        Map<String, String> read = new HashMap<>();
        try (var in = HypixelPack.class.getResourceAsStream("/assets/clover_skins/before_pack.json")) {
            var items = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("items");
            for (Map.Entry<String, JsonElement> e : items.entrySet()) read.put(e.getKey(), e.getValue().getAsString());
        } catch (Exception e) {
            System.err.println("[Clover] before_pack.json unreadable: " + e);
        }
        return before = read;
    }
}
