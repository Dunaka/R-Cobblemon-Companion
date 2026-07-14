package com.dunaka.rcobblemoncompanion.compat;

/**
 * Tracks whether a pokedex sync from CatchIndicator was explicitly triggered by the user
 * (via the future "sync cobbledex" command) rather than happening automatically off the
 * server's own buggy pokedex sync packets.
 *
 * This class must NEVER import or reference any CatchIndicator types — unlike CatchIndicatorBridge,
 * it needs to be safe to load and query even when CatchIndicator isn't installed, since the
 * cancelling mixin's condition checks this flag regardless of CatchIndicator's presence.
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