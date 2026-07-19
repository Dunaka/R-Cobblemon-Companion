package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.api.storage.player.client.ClientInstancedPlayerData;
import com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.compat.CobblemonPokedexBridge;
import com.dunaka.rcobblemoncompanion.compat.PokedexSyncManager;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cobblemon itself — not CatchIndicator — is our real source of truth for "the player just caught or
 * saw a Pokemon" on the client. ClientPokedexManager.Companion.runAction / runIncremental are the two
 * methods Cobblemon's own client applies incoming pokedex updates through (confirmed via decompile of
 * the shipped Cobblemon jar). This is also the exact pair of methods CatchIndicator's own
 * ClientPokedexIncrementalMixin hooks for the same reason, so it's a proven choke point for "the local
 * pokedex data just changed" — full sync AND incremental catch/seen updates both flow through here.
 *
 * Cobblemon is a hard dependency (unlike CatchIndicator), so — unlike CatchIndicatorReadRedirectMixin —
 * this targets it directly with a class literal instead of @Pseudo/string targeting.
 *
 * runAction vs runIncremental — these are treated very differently here:
 *   - runIncremental fires for a single species' dex entry changing (i.e. the player just caught/saw ONE
 *     mon). Per Cobblemon's own decompiled source, this method's "data" argument is NOT the wider
 *     accumulated pokedex — it's just the small delta packet:
 *       fun runIncremental(data: ClientInstancedPlayerData) {
 *           CobblemonClient.clientPokedexData.speciesRecords.putAll(data.speciesRecords)
 *           ...
 *       }
 *     i.e. "data" only carries the species that just changed, and this method is what folds it into the
 *     wider (known-buggy over a session) accumulated pokedex. We deliberately merge ONLY that delta (via
 *     CobblemonPokedexBridge.mergeIncrementalDelta(data), reading data's OWN speciesRecords) instead of
 *     re-scanning the whole accumulated pokedex on every single catch — the accumulated map is exactly
 *     what's bugged, so scanning all of it every time a single Pokemon was caught was re-surfacing
 *     whatever bad entries already existed in there. This is effectively treating the delta itself as
 *     the "you just caught this" event, never touching the wider pokedex state at all.
 *   - runAction fires for a bulk/full pokedex resync from the server (e.g. the whole-pokedex snapshot the
 *     server pushes on every login). We deliberately do NOT auto-merge this every single login — only
 *     the very first time this session's caught-data.json had to be freshly generated (CaughtDataStore.
 *     consumeFreshlyCreatedFlag()), or when the player explicitly ran /rcompanion dex sync
 *     (PokedexSyncManager.isManualSync()). Otherwise a full auto-merge on every login would silently
 *     re-run the built-in Cobbledex sync every time, which the player should only get by asking for it.
 */
@Mixin(ClientPokedexManager.Companion.class)
public class CobblemonPokedexLiveSyncMixin {

    @Inject(method = "runAction(Lcom/cobblemon/mod/common/api/storage/player/client/ClientInstancedPlayerData;)V", at = @At("TAIL"))
    private void rcc$afterAction(ClientInstancedPlayerData data, CallbackInfo ci) {
        try {
            boolean manual = PokedexSyncManager.isManualSync();
            boolean freshFile = CaughtDataStore.consumeFreshlyCreatedFlag();
            if (manual || freshFile) {
                RCobblemonCompanionClient.LOGGER.debug(
                        "{} Cobblemon full pokedex sync (runAction) — merging (manual={}, freshFile={}).",
                        RCobblemonCompanionClient.LOG_PREFIX, manual, freshFile);
                CobblemonPokedexBridge.mergeLiveClientPokedex();
            } else {
                RCobblemonCompanionClient.LOGGER.debug(
                        "{} Cobblemon full pokedex sync (runAction) fired but skipped — not a manual sync and not a fresh file.",
                        RCobblemonCompanionClient.LOG_PREFIX);
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} rcc$afterAction hook failed.", RCobblemonCompanionClient.LOG_PREFIX, t);
        }
    }

    @Inject(method = "runIncremental(Lcom/cobblemon/mod/common/api/storage/player/client/ClientInstancedPlayerData;)V", at = @At("TAIL"))
    private void rcc$afterIncremental(ClientInstancedPlayerData data, CallbackInfo ci) {
        try {
            RCobblemonCompanionClient.LOGGER.debug(
                    "{} Cobblemon incremental pokedex update (runIncremental) — merging only this update's own delta.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            CobblemonPokedexBridge.mergeIncrementalDelta(data);
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} rcc$afterIncremental hook failed.", RCobblemonCompanionClient.LOG_PREFIX, t);
        }
    }
}