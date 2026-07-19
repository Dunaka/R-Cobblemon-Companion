package com.dunaka.rcobblemoncompanion.compat;

/**
 * Tracks whether the player explicitly triggered a full pokedex sync via /rcompanion dex sync, as
 * opposed to a bulk resync packet arriving automatically (e.g. on every login). Read by
 * CobblemonPokedexLiveSyncMixin to decide whether a bulk "runAction" resync from Cobblemon should be
 * merged into CaughtDataStore — see that class's docs for why manual-only (plus first-ever-file)
 * matters there.
 *
 * This class must NEVER import or reference any CatchIndicator types — unlike CatchIndicatorBridge,
 * it needs to be safe to load and query even when CatchIndicator isn't installed.
 */
public final class PokedexSyncManager {

    private static volatile boolean manualSync = false;

    private PokedexSyncManager() {
    }

    /** Checked by the CatchIndicator-cancelling mixin: true = let this sync call through, false = cancel it. */
    public static boolean isManualSync() {
        return manualSync;
    }

    /**
     * Runs the given sync action with the manual-sync flag raised, so the cancelling mixin lets it
     * through, then always lowers the flag again afterward — including if the action throws, so a
     * failed manual sync can never leave the flag stuck "on" and accidentally let a later automatic
     * sync through too.
     */
    public static void runManualSync(Runnable action) {
        manualSync = true;
        try {
            action.run();
        } finally {
            manualSync = false;
        }
    }

    /**
     * Same as runManualSync, but for sync actions that report back whether they actually did anything —
     * used by /rcompanion dex sync so the command can give accurate feedback in chat.
     */
    public static boolean runManualSyncWithResult(java.util.function.BooleanSupplier action) {
        manualSync = true;
        try {
            return action.getAsBoolean();
        } finally {
            manualSync = false;
        }
    }
}