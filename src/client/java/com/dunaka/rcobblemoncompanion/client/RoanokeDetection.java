package com.dunaka.rcobblemoncompanion.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ServerData;

public final class RoanokeDetection {

    // Matched by suffix (not exact equality) so any shard subdomain — e.g. "shard1.play.roanoke.network" —
    // still counts as Roanoke, not just the base address. See WorldContext for the matching shard-agnostic
    // storage-key behavior this enables.
    private static final String ROANOKE_DOMAIN_SUFFIX = "roanoke.network";
    private static volatile boolean onRoanoke = false;

    private RoanokeDetection() {
    }

    public static boolean isOnRoanoke() {
        return onRoanoke;
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            ServerData entry = client.getCurrentServer();
            String address = entry != null ? entry.ip : null;
            onRoanoke = address != null && address.trim().toLowerCase().endsWith(ROANOKE_DOMAIN_SUFFIX);
            RCobblemonCompanionClient.LOGGER.info("{} Roanoke detection: address='{}', onRoanoke={}",
                    RCobblemonCompanionClient.LOG_PREFIX, address, onRoanoke);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            onRoanoke = false;
        });
    }
}