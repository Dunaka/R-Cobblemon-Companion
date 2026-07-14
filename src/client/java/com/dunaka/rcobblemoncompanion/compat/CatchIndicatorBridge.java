package com.dunaka.rcobblemoncompanion.compat;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.levelscraft7.catchindicator.client.PokedexRefreshManager;
import com.levelscraft7.catchindicator.client.DiscoveryStatus;

public final class CatchIndicatorBridge {

    private CatchIndicatorBridge() {
    }

    public static boolean isSpeciesCaught(String speciesId) {
        return PokedexRefreshManager.isSpeciesCaught(speciesId);
    }

    public static String getCachedStatus(String speciesId) {
        DiscoveryStatus status = PokedexRefreshManager.getCachedStatus(speciesId);
        return status != null ? status.name() : DiscoveryStatus.UNKNOWN.name();
    }

    public static void markSpeciesCaught(String speciesId) {
        PokedexRefreshManager.markSpeciesCaught(speciesId);
    }

    /**
     * Manually re-runs CatchIndicator's own pokedex-sync parsing (normally cancelled by our mixin unless
     * PokedexSyncManager.isManualSync() is true) against Cobblemon's LIVE client-side pokedex data, then
     * merges the resulting caught/seen statuses into CaughtDataStore. This is what /rcompanion dex sync
     * cobbledex calls into.
     *
     * TODO (Step 9): onPokedexSync(Object) duck-types its argument via reflection (invokeFirst/
     * readFieldIfExists looking for getSpeciesRecords()/speciesRecords), so it doesn't need Cobblemon's exact
     * type — just something map-shaped. We still need to find WHERE to get that live object from on
     * Cobblemon's client side (its own client-side pokedex manager/tracker). Same approach as decompiling
     * PokedexRefreshManager: find and decompile Cobblemon's client pokedex manager class, confirm the field/
     * accessor that holds the per-species records map, then pass that object in here.
     *
     * Once that object is available, this method should also loop over CaughtDataStore's known species,
     * pull each one's status via getCachedStatus(), and call into CaughtDataStore to merge the result
     * (CaughtDataStore already knows how to record caught/seen — this bridge should never write to the
     * data file directly).
     *
     * Returns false / does nothing until that's wired up, so callers (the command) can tell the user this
     * isn't finished yet rather than silently reporting success.
     */
    public static boolean triggerCobbledexSync() {
        RCobblemonCompanionClient.LOGGER.warn("{} triggerCobbledexSync() called but not yet implemented (Step 9 TODO).",
                RCobblemonCompanionClient.LOG_PREFIX);
        return false;
    }
}