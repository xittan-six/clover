package com.clover.storage;

import com.clover.Servers;
import com.clover.SkyBlock;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Storage snapshots, written to disk so they survive a restart.
 *
 * Until now every relaunch started blind: the snapshots lived in a HashMap and nothing
 * wrote them anywhere, so the first hover over every page showed "open this page once
 * to remember it" no matter how many times you had already opened it.
 *
 * NBT rather than the properties file the settings use, because a snapshot is up to 63
 * live ItemStacks with full components - enchantments, custom names, lore, skull
 * textures. Writing names and counts as text would be trivial and would quietly throw
 * away everything that makes the preview worth looking at; the items would come back as
 * the right shape and the wrong objects. ItemStack has a codec that does this properly,
 * and NBT is what that codec speaks.
 *
 * Keyed by server address. Showing snapshots
 * from one server while connected to another is worse than showing none - it looks
 * live. Connecting somewhere else starts empty rather than lying.
 */
public final class SnapshotStore {

    private SnapshotStore() {
    }

    private static final String SERVER = "server";
    private static final String PAGES = "pages";
    private static final String ITEMS = "items";
    private static final String KNOWN = "known";
    private static final String NAMES = "names";

    /** Saved at most this often while playing, so a long session is not lost to a crash. */
    private static final long SAVE_EVERY_MS = 15_000;

    private static boolean loaded;
    private static boolean dirty;
    private static long lastSave;
    private static String loadedServer;
    /** Kept past the world, so what was seen just before leaving can still be written. */
    private static RegistryAccess registries;

    /** Every SkyBlock profile has a storage of its own. */
    private static Path file(String profile) {
        return FabricLoader.getInstance().getConfigDir().resolve(profile.isEmpty() ? "clover-storage.nbt" : "clover-storage-" + profile + ".nbt");
    }

    private static final Pattern PROFILE = Pattern.compile("^Profile: ([A-Za-z]+)\\b.*$");
    /** As the tab list last named it, and as it was when the pages in memory were loaded. */
    private static String profile = "", loadedProfile = "";

    /** The SkyBlock profile being played, or "" until the tab list names it. */
    public static String profile() { return profile; }

    private static void readProfile() {
        for (String line : SkyBlock.tab()) {
            Matcher m = PROFILE.matcher(line.trim());
            if (m.matches()) {
                profile = m.group(1).toLowerCase(Locale.ROOT);
                return;
            }
        }
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null) {
                // Left the server: forget that we loaded, so reconnecting re-reads and
                // re-checks the server key rather than carrying another world's pages.
                loaded = false;
                if (dirty) save(false);
                return;
            }
            registries = client.level.registryAccess();
            readProfile();
            if (!profile.equals(loadedProfile)) {
                // Another profile, or the first word on which one this is.
                if (dirty) save(false);
                loadedServer = null;
                loaded = false;
            }
            if (!loaded) {
                load();
                loaded = true;
            }
            if (dirty && System.currentTimeMillis() - lastSave > SAVE_EVERY_MS) {
                save(false);
            }
        });

        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            if (dirty) save(true);
        });
    }

    /** Called by StoragePreview whenever a page snapshot changes. */
    public static void markDirty() {
        dirty = true;
    }

    // ── reading ───────────────────────────────────────────────────────────────

    private static void load() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;

        String currentServer = serverKey();
        Map<Integer, PageSnapshot> into = StoragePreview.snapshots();
        // Hypixel moves you between worlds all the time; what is in memory is the newest there is.
        if (currentServer.equals(loadedServer)) return;
        // Page numbers are server-local. Never carry another server's previews
        // into this one's overview, even when there is no saved file to load.
        into.clear();
        StorageView.forget();
        dirty = false;
        loadedServer = currentServer;
        loadedProfile = profile;

        Path path = file(profile);
        try {
            // From before profiles were kept apart: it goes to the first one played.
            if (!profile.isEmpty() && !Files.exists(path) && Files.exists(file(""))) Files.move(file(""), path);
        } catch (IOException e) {
            System.err.println("[Clover] could not move snapshots to their profile: " + e);
        }
        if (!Files.exists(path)) return;

        try {
            CompoundTag root = NbtIo.readCompressed(path, NbtAccounter.create(32L * 1024 * 1024));
            String savedServer = key(root.getStringOr(SERVER, ""));
            if (!savedServer.equals(currentServer)) return;

            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, mc.level.registryAccess());

            for (int page : root.getIntArray(KNOWN).orElse(new int[0])) StorageView.known().add(page);
            CompoundTag names = root.getCompoundOrEmpty(NAMES);
            for (String page : names.keySet()) StorageView.names().put(Integer.parseInt(page), names.getStringOr(page, ""));
            for (CompoundTag pageTag : root.getListOrEmpty(PAGES).compoundStream().toList()) {
                int page = pageTag.getIntOr("page", -1);
                if (page < 0) continue;

                List<ItemStack> items = new ArrayList<>();
                for (Tag itemTag : pageTag.getListOrEmpty(ITEMS)) {
                    items.add(ItemStack.OPTIONAL_CODEC.parse(ops, itemTag)
                            .result().orElse(ItemStack.EMPTY));
                }

                into.put(page, new PageSnapshot(page,
                        pageTag.getIntOr("count", 0),
                        items,
                        pageTag.getLongOr("at", System.currentTimeMillis())));
            }
        } catch (IOException | RuntimeException e) {
            // A snapshot file is a convenience, never load-bearing. A corrupt or
            // out-of-date one costs the previews and nothing else, so it is dropped
            // rather than allowed to stop the mod.
            System.err.println("[Clover] could not read snapshots, starting empty: " + e);
        }
    }

    // ── writing ───────────────────────────────────────────────────────────────

    private static void save(boolean wait) {
        if (registries == null || loadedServer == null) return;

        Map<Integer, PageSnapshot> from = StoragePreview.snapshots();
        lastSave = System.currentTimeMillis();
        dirty = false;
        if (from.isEmpty() && StorageView.known().isEmpty() && StorageView.names().isEmpty()) return;

        try {
            RegistryOps<Tag> ops = RegistryOps.create(NbtOps.INSTANCE, registries);

            ListTag pages = new ListTag();
            for (PageSnapshot snap : from.values()) {
                CompoundTag pageTag = new CompoundTag();
                pageTag.putInt("page", snap.page());
                pageTag.putInt("count", snap.pageCount());
                pageTag.putLong("at", snap.capturedAt());

                ListTag items = new ListTag();
                for (ItemStack stack : snap.items()) {
                    ItemStack.OPTIONAL_CODEC.encodeStart(ops, stack)
                            .result().ifPresent(items::add);
                }
                pageTag.put(ITEMS, items);
                pages.add(pageTag);
            }

            CompoundTag root = new CompoundTag();
            root.putString(SERVER, loadedServer);
            root.put(PAGES, pages);
            root.putIntArray(KNOWN, StorageView.known().stream().mapToInt(Integer::intValue).toArray());

            CompoundTag names = new CompoundTag();
            StorageView.names().forEach((page, name) -> names.putString(Integer.toString(page), name));
            root.put(NAMES, names);

            if (wait) BackgroundNbt.writeAndWait(root, file(loadedProfile), "snapshots");
            else BackgroundNbt.write(root, file(loadedProfile), "snapshots");
        } catch (RuntimeException e) {
            System.err.println("[Clover] could not write snapshots: " + e);
        }
    }

    /**
     * Which server these snapshots belong to.
     *
     * The address rather than the display name, because the name is whatever the server
     * list entry was called and two entries can point at the same place.
     */
    private static String serverKey() {
        ServerData data = Minecraft.getInstance().getCurrentServer();
        return data == null || data.ip == null ? "singleplayer" : key(data.ip);
    }

    /** Hypixel has several addresses for the one storage. */
    private static String key(String address) {
        return Servers.matches(address) ? "hypixel.net" : address.toLowerCase(Locale.ROOT);
    }
}
