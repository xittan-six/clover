package com.clover;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.util.Locale;

/**
 * Whether the features made for Hypixel should be doing anything.
 *
 * Matched on the host, so a port or a subdomain still counts. Fabric's development
 * environment always counts, so the game tests can exercise every feature.
 */
public final class Servers {
    private Servers() { }

    private static final String HOST = "hypixel.net";
    private static final boolean DEVELOPMENT = FabricLoader.getInstance().isDevelopmentEnvironment();
    private static String lastIp;
    private static boolean lastHypixel;

    public static boolean active() {
        return DEVELOPMENT || hypixel(Minecraft.getInstance());
    }

    static boolean hypixel(Minecraft mc) {
        ServerData data = mc.getCurrentServer();
        if (data == null || data.ip == null) return false;
        // Asked many times a frame. A new connection brings a new string, so identity is enough.
        if (data.ip != lastIp) {
            lastHypixel = matches(data.ip);
            lastIp = data.ip;
        }
        return lastHypixel;
    }

    public static boolean matches(String ip) {
        String host = ip.toLowerCase(Locale.ROOT).trim().split(":")[0];
        return host.equals(HOST) || host.endsWith("." + HOST);
    }
}
