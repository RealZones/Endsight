package com.endsight;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

import java.util.Locale;

/**
 * Whether Endsight should be doing anything at all.
 *
 * The mod is a Dragsim tool and only Dragsim: off the server it stays dark - no menu,
 * no readouts, nothing counted. The reason it is a hard gate and not a per-feature toggle
 * is a real one: a tracker that keeps counting on a test server writes those hits into the
 * same saved totals as the real ones, and there is no telling the two apart afterwards.
 *
 * Matched on the host, not the full address, because the EU proxies share the host
 * dragsim.co and differ only by port - the port is dropped so every proxy reads as on, and
 * a subdomain (eu.dragsim.co and the like) counts too. Singleplayer and every other server
 * read as off.
 *
 * Fabric's development environment is always on, so the game tests, which never connect
 * to Dragsim, still exercise every feature.
 */
public final class Servers {
    private Servers() { }

    private static final String HOST = "dragsim.co";

    public static boolean active() {
        if (FabricLoader.getInstance().isDevelopmentEnvironment()) return true;
        ServerData data = Minecraft.getInstance().getCurrentServer();
        if (data == null || data.ip == null) return false;
        String ip = data.ip;
        if (ip != lastIp) {
            lastActive = matches(ip);
            lastIp = ip;
        }
        return lastActive;
    }

    /**
     * The address the answer above was worked out for. This is asked from every readout,
     * tracker and hook, many times a frame, and the address only changes when you join a
     * server, so the lower-casing and splitting is done once per address, not per call.
     * Compared by identity: a new connection brings a new string.
     */
    private static String lastIp;
    private static boolean lastActive;

    static boolean matches(String ip) {
        String host = ip.toLowerCase(Locale.ROOT).trim();
        int port = host.indexOf(':');
        if (port >= 0) host = host.substring(0, port);
        return host.equals(HOST) || host.endsWith("." + HOST);
    }
}
