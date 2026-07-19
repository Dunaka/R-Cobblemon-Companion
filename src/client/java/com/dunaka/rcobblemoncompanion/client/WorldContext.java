package com.dunaka.rcobblemoncompanion.client;

import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;

public final class WorldContext {

    /** Subfolder name we create inside the world's own save folder (singleplayer) or inside the config dir (servers). */
    private static final String DATA_SUBFOLDER = "r-cobblemon-companion";

    private static volatile String currentKey = null;

    private WorldContext() {
    }

    /** Human-readable label for logging only — NOT used to build the storage path anymore (see computeStorageDir). */
    public static String getCurrentKey() {
        return currentKey;
    }

    public static void init() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            currentKey = computeDisplayLabel(client);
            Path storageDir = computeStorageDir(client);

            RCobblemonCompanionClient.LOGGER.info("{} World/server key set to: {}",
                    RCobblemonCompanionClient.LOG_PREFIX, currentKey);

            CaughtDataStore.load(storageDir, currentKey);
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            currentKey = null;
        });
    }

    /**
     * Determines where the caught-data.json for this session should live.
     * Singleplayer: nested inside the world's OWN save folder, using the actual on-disk folder name
     * (server.getWorldPath(LevelResource.ROOT)) rather than the display/level name. This matters because
     * Minecraft allows two separate saves to share the same display name (it's just a string in level.dat),
     * while the actual save folder on disk is always unique — Minecraft appends "-2", "-3", etc. to the folder
     * name if there's a collision when the world is created. Keying off the display name alone could cause two
     * unrelated worlds to silently share/overwrite the same caught-data.json.
     * Multiplayer: there's no local save folder to nest into, so we fall back to a folder under the mod's config
     * dir, keyed by sanitized server address (same approach as before).
     */
    private static Path computeStorageDir(Minecraft client) {
        if (client.hasSingleplayerServer()) {
            MinecraftServer server = client.getSingleplayerServer();
            if (server != null && !server.isDedicatedServer()) {
                Path worldSaveRoot = server.getWorldPath(LevelResource.ROOT);
                return worldSaveRoot.resolve(DATA_SUBFOLDER);
            }
        }

        // Roanoke has multiple shards a player can be swapped between (each may be a distinct backing
        // address/connection). We want ONE shared caught-data.json for the whole server regardless of
        // which shard the player currently happens to be on, so we key off a fixed "roanoke" folder name
        // instead of the raw (possibly shard-specific) address whenever RoanokeDetection says we're there.
        if (RoanokeDetection.isOnRoanoke()) {
            RCobblemonCompanionClient.LOGGER.info("{} On Roanoke — using the shared shard-agnostic storage key.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return FabricLoader.getInstance().getConfigDir()
                    .resolve(DATA_SUBFOLDER)
                    .resolve("servers")
                    .resolve("roanoke");
        }

        ServerData entry = client.getCurrentServer();
        String address = entry != null ? entry.ip : "unknown_server";
        return FabricLoader.getInstance().getConfigDir()
                .resolve(DATA_SUBFOLDER)
                .resolve("servers")
                .resolve(sanitize(address));
    }

    /** Purely cosmetic — only used for the log line, has no bearing on where data is actually stored. */
    private static String computeDisplayLabel(Minecraft client) {
        if (client.hasSingleplayerServer()) {
            MinecraftServer server = client.getSingleplayerServer();
            if (server != null && !server.isDedicatedServer()) {
                String saveName = server.getWorldData().getLevelName();
                return sanitize("singleplayer_" + saveName);
            }
        }

        ServerData entry = client.getCurrentServer();
        String address = entry != null ? entry.ip : "unknown_server";
        return sanitize(address);
    }

    private static String sanitize(String raw) {
        return raw.trim().toLowerCase().replaceAll("[^a-z0-9._-]", "_");
    }
}