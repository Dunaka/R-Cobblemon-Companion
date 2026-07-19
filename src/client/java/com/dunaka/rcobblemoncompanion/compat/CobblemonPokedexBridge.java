package com.dunaka.rcobblemoncompanion.compat;

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress;
import com.cobblemon.mod.common.api.pokedex.SpeciesDexRecord;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.storage.player.client.ClientInstancedPlayerData;
import com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager;
import com.cobblemon.mod.common.client.CobblemonClient;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads Cobblemon's OWN client-side pokedex data (CobblemonClient.INSTANCE.getClientPokedexData())
 * directly, rather than going through CatchIndicator at all. This is Cobblemon core API, confirmed
 * via decompile of the shipped Cobblemon jar:
 *   - CobblemonClient.INSTANCE.getClientPokedexData() -> ClientPokedexManager
 *   - ClientPokedexManager.getSpeciesRecords() -> Map<ResourceLocation, SpeciesDexRecord>
 *   - SpeciesDexRecord.getKnowledge() -> PokedexEntryProgress
 * NOTE: SpeciesDexRecord.getId() is NOT safe to call — for species the player hasn't encountered yet,
 * Cobblemon leaves its "id" field (a Kotlin lateinit var) unset, and calling getId() on those throws
 * kotlin.UninitializedPropertyAccessException (this crashed on login and on manual sync before this was
 * found). We use the Map's own key instead, which is always valid.
 * It's present and populated regardless of whether CatchIndicator is installed, which is what makes
 * this usable both for the manual "/rcompanion dex sync" (built-in Cobbledex) path AND for live catch
 * tracking (see CobblemonPokedexLiveSyncMixin) without any CatchIndicator dependency at all.
 *
 * Deliberately upgrade-only: NONE/ENCOUNTERED/CAUGHT here only ever RAISES a species' recorded state
 * in CaughtDataStore (via markSeen/markCaught), never lowers it — so this can never quietly erase a
 * Roanoke-imported "caught" entry just because Cobblemon's own local client pokedex hasn't caught up
 * (e.g. right after joining, before a full pokedex sync packet has arrived).
 *
 * LIVE CATCH TRACKING (mergeIncrementalDelta) vs FULL MERGE (mergeLiveClientPokedex): these look at two
 * different maps on purpose. mergeLiveClientPokedex() reads Cobblemon's whole ACCUMULATED client-side
 * pokedex (CobblemonClient.INSTANCE.getClientPokedexData().getSpeciesRecords()) — this is the data
 * that's confirmed buggy over a session. mergeIncrementalDelta() instead only ever looks at the small
 * per-update map ClientPokedexManager.runIncremental itself receives as its "data" argument BEFORE
 * Cobblemon folds it into that accumulated state (see ClientPokedexManager.Companion.runIncremental:
 * `CobblemonClient.clientPokedexData.speciesRecords.putAll(data.speciesRecords)`) — i.e. exactly the
 * one (or few) species Cobblemon is telling us just changed, nothing else. Feeding every single catch
 * through a full-map merge was re-surfacing whatever bad entries already existed in the accumulated
 * pokedex on every catch; reading only the incremental packet's own delta avoids the accumulated state
 * entirely for live tracking.
 */
public final class CobblemonPokedexBridge {

    private CobblemonPokedexBridge() {
    }

    /** @return the live species-record map, or null if the client pokedex hasn't been populated yet. */
    private static Map<ResourceLocation, SpeciesDexRecord> liveRecords() {
        ClientPokedexManager manager = CobblemonClient.INSTANCE.getClientPokedexData();
        if (manager == null) {
            return null;
        }
        return manager.getSpeciesRecords();
    }

    /**
     * Builds a dex-entry-path -> showdownId lookup fresh each call. This is only ever called on a
     * manual sync or after a (comparatively rare) pokedex update packet, so the cost of rebuilding it
     * every time isn't worth the complexity of caching + invalidating it.
     */
    private static Map<String, String> buildPathToShowdownIdLookup() {
        Map<String, String> lookup = new HashMap<>();
        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                ResourceLocation id = species.getResourceIdentifier();
                if (id != null) {
                    lookup.put(id.getPath(), species.showdownId());
                }
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to build species path lookup.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
        }
        RCobblemonCompanionClient.LOGGER.debug("{} Built species path->showdownId lookup with {} entries.",
                RCobblemonCompanionClient.LOG_PREFIX, lookup.size());
        return lookup;
    }

    /**
     * Merges every species record currently known to Cobblemon's client-side pokedex into
     * CaughtDataStore (upgrade-only — see class docs).
     *
     * @return true if the pokedex data was accessible at all (even if nothing changed), false if it
     *         isn't available yet (e.g. called immediately on login, before the pokedex has synced).
     */
    public static synchronized boolean mergeLiveClientPokedex() {
        return mergeLiveClientPokedex(false);
    }

    /**
     * Manual "/rcompanion dex sync" entry point when the built-in Cobbledex path is chosen: wipes
     * caught-data.json and rebuilds it from scratch from Cobblemon's live client pokedex (replace, not
     * merge — same contract as the Roanoke import), instead of only ever upgrading existing entries.
     */
    public static synchronized boolean fullResync() {
        CaughtDataStore.beginFreshSync();
        boolean available = mergeLiveClientPokedex(true);
        if (available) {
            CaughtDataStore.commitFreshSync(false);
        } else {
            CaughtDataStore.abortFreshSync();
        }
        return available;
    }

    private static boolean mergeLiveClientPokedex(boolean freshSyncInProgress) {
        RCobblemonCompanionClient.LOGGER.debug("{} mergeLiveClientPokedex() starting.", RCobblemonCompanionClient.LOG_PREFIX);

        Map<ResourceLocation, SpeciesDexRecord> records;
        try {
            records = liveRecords();
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to read Cobblemon's client pokedex.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
            return false;
        }
        if (records == null) {
            RCobblemonCompanionClient.LOGGER.debug(
                    "{} Cobblemon's client pokedex isn't populated yet (null) — nothing to merge this call.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return false;
        }
        if (records.isEmpty()) {
            RCobblemonCompanionClient.LOGGER.debug("{} Cobblemon's client pokedex is empty — nothing to merge.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return true;
        }

        RCobblemonCompanionClient.LOGGER.debug("{} Merging {} live pokedex record(s).",
                RCobblemonCompanionClient.LOG_PREFIX, records.size());

        Map<String, String> pathLookup = buildPathToShowdownIdLookup();
        int[] counts = new int[4]; // merged, skippedNoRecord, skippedUnknownSpecies, skippedErrored

        CaughtDataStore.runBatch(() -> processRecords(records, pathLookup, counts));

        RCobblemonCompanionClient.LOGGER.debug(
                "{} mergeLiveClientPokedex() finished: merged={}, skippedNoRecord={}, skippedUnknownSpecies={}, skippedErrored={}.",
                RCobblemonCompanionClient.LOG_PREFIX, counts[0], counts[1], counts[2], counts[3]);
        return true;
    }

    /**
     * Live catch-tracking entry point for CobblemonPokedexLiveSyncMixin#rcc$afterIncremental. Processes
     * ONLY the small delta map ClientPokedexManager.runIncremental itself received (the "data" argument's
     * own speciesRecords — captured by the mixin BEFORE Cobblemon folds it into the wider, known-buggy
     * accumulated client pokedex). This is deliberately NOT mergeLiveClientPokedex(): it never touches
     * CobblemonClient's accumulated state at all, so nothing already-bugged in there can leak into
     * CaughtDataStore just because one unrelated Pokemon was caught.
     *
     * @param data the ClientInstancedPlayerData passed into runIncremental; a no-op unless it's actually
     *             a ClientPokedexManager (mirrors the same instanceof check Cobblemon's own code does).
     */
    public static synchronized void mergeIncrementalDelta(ClientInstancedPlayerData data) {
        if (!(data instanceof ClientPokedexManager)) {
            return;
        }

        Map<ResourceLocation, SpeciesDexRecord> delta = ((ClientPokedexManager) data).getSpeciesRecords();
        if (delta == null || delta.isEmpty()) {
            RCobblemonCompanionClient.LOGGER.debug(
                    "{} Incremental pokedex update carried no delta records — nothing to merge.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return;
        }

        RCobblemonCompanionClient.LOGGER.debug("{} Merging {} incremental pokedex delta record(s) (single-catch tracking).",
                RCobblemonCompanionClient.LOG_PREFIX, delta.size());

        Map<String, String> pathLookup = buildPathToShowdownIdLookup();
        int[] counts = new int[4];

        CaughtDataStore.runBatch(() -> processRecords(delta, pathLookup, counts));

        RCobblemonCompanionClient.LOGGER.debug(
                "{} mergeIncrementalDelta() finished: merged={}, skippedNoRecord={}, skippedUnknownSpecies={}, skippedErrored={}.",
                RCobblemonCompanionClient.LOG_PREFIX, counts[0], counts[1], counts[2], counts[3]);
    }

    /**
     * Shared per-record processing loop used by both the full merge and the incremental-delta merge.
     * counts layout: [0]=merged, [1]=skippedNoRecord, [2]=skippedUnknownSpecies, [3]=skippedErrored.
     */
    private static void processRecords(Map<ResourceLocation, SpeciesDexRecord> records, Map<String, String> pathLookup, int[] counts) {
        for (Map.Entry<ResourceLocation, SpeciesDexRecord> entry : records.entrySet()) {
            try {
                SpeciesDexRecord record = entry.getValue();
                if (record == null) {
                    counts[1]++;
                    continue;
                }

                // IMPORTANT: never call record.getId() here. Cobblemon creates placeholder SpeciesDexRecord
                // instances for species the player hasn't encountered yet, and on those, the record's own
                // "id" field is a Kotlin lateinit var that was NEVER SET — calling getId() on one of those
                // throws kotlin.UninitializedPropertyAccessException (confirmed via a live crash report),
                // it does NOT return null like the old code here assumed. The map KEY (entry.getKey()) is
                // always a valid, already-initialized ResourceLocation regardless of the record's own state,
                // so we use that exclusively instead.
                ResourceLocation id = entry.getKey();
                if (id == null) {
                    counts[1]++;
                    continue;
                }

                String showdownId = pathLookup.get(id.getPath());
                if (showdownId == null) {
                    // species not found in the current registry (e.g. removed/renamed) — skip rather than guess
                    counts[2]++;
                    continue;
                }

                PokedexEntryProgress knowledge = record.getKnowledge();
                if (knowledge == PokedexEntryProgress.CAUGHT) {
                    boolean wasCaught = CaughtDataStore.isCaught(showdownId);
                    CaughtDataStore.markCaught(showdownId);
                    if (!wasCaught) {
                        counts[0]++;
                        RCobblemonCompanionClient.LOGGER.debug("{} Merged '{}' as CAUGHT from Cobblemon's client pokedex.",
                                RCobblemonCompanionClient.LOG_PREFIX, showdownId);
                    }
                } else if (knowledge == PokedexEntryProgress.ENCOUNTERED) {
                    boolean wasSeen = CaughtDataStore.isSeen(showdownId);
                    CaughtDataStore.markSeen(showdownId);
                    if (!wasSeen) {
                        counts[0]++;
                        RCobblemonCompanionClient.LOGGER.debug("{} Merged '{}' as SEEN from Cobblemon's client pokedex.",
                                RCobblemonCompanionClient.LOG_PREFIX, showdownId);
                    }
                }
            } catch (Throwable t) {
                // One malformed/placeholder record must never abort the whole merge — log it and move on.
                counts[3]++;
                RCobblemonCompanionClient.LOGGER.warn("{} Skipped one pokedex record while merging (path='{}') due to an error.",
                        RCobblemonCompanionClient.LOG_PREFIX, entry.getKey(), t);
            }
        }
    }
}