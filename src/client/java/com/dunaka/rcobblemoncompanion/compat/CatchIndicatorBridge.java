package com.dunaka.rcobblemoncompanion.compat;

import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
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
     * Used by CatchIndicatorReadRedirectMixin#rcc$getCachedStatus — returns the real DiscoveryStatus
     * enum constant (boxed as Object, so that mixin never needs to import DiscoveryStatus itself)
     * matching CaughtDataStore's currently-recorded state for this species.
     */
    public static Object resolveDiscoveryStatus(String speciesId) {
        if (CaughtDataStore.isCaught(speciesId)) {
            return DiscoveryStatus.CAUGHT;
        } else if (CaughtDataStore.isSeen(speciesId)) {
            return DiscoveryStatus.SEEN;
        } else {
            return DiscoveryStatus.UNKNOWN;
        }
    }
}