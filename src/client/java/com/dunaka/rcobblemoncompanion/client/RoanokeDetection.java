package com.dunaka.rcobblemoncompanion.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.multiplayer.ServerData;

public final class RoanokeDetection {

    private static final String ROANOKE_ADDRESS = "play.roanoke.network";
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
            onRoanoke = address != null && address.trim().equalsIgnoreCase(ROANOKE_ADDRESS);
            RCobblemonCompanionClient.LOGGER.info("{} Roanoke detection: {}", RCobblemonCompanionClient.LOG_PREFIX, onRoanoke);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            onRoanoke = false;
        });
    }
}