package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.PokedexUiState;

import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager;
import com.cobblemon.mod.common.client.gui.pokedex.widgets.EntriesScrollingWidget;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;

/**
 * Controls how the Pokedex list builds its entry state.
 *
 * - Stores the current visible entry order for custom Pokedex navigation.
 * - Replaces Cobblemon's knowledge checks with RCC caught data when available.
 * - Falls back to Cobblemon's own knowledge tracking for species not managed by RCC.
 */
@Mixin(EntriesScrollingWidget.class)
public class PokedexScrollListMixin {

    /**
     * Captures the current Pokedex entry order whenever the list is rebuilt.
     *
     * This keeps external navigation systems synchronized with the active
     * search, filters, sorting, and displayed entries.
     */
    @Inject(method = "createEntries", at = @At("HEAD"))
    private void rcc$captureOrderedEntries(Collection<PokedexEntry> filteredPokedex, CallbackInfo ci) {
        PokedexUiState.setOrderedEntries(filteredPokedex);
        com.dunaka.rcobblemoncompanion.dex.PokedexUiState.setScrollWidget(
                (com.cobblemon.mod.common.client.gui.pokedex.widgets.EntriesScrollingWidget) (Object) this);
    }


    /**
     * Replaces Cobblemon's knowledge lookup with RCC caught data.
     *
     * RCC states:
     * - caught  -> CAUGHT
     * - seen    -> ENCOUNTERED
     * - unknown -> Cobblemon's own knowledge state
     *
     * Falling back to Cobblemon prevents species outside RCC's stored data
     * from losing their normal Pokedex visibility.
     */
    @Redirect(
            method = "createEntries",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/cobblemon/mod/common/api/storage/player/client/ClientPokedexManager;getHighestKnowledgeFor(Lcom/cobblemon/mod/common/api/pokedex/entry/PokedexEntry;)Lcom/cobblemon/mod/common/api/pokedex/PokedexEntryProgress;"
            )
    )
    private PokedexEntryProgress rcc$highestKnowledgeFromOurData(ClientPokedexManager manager, PokedexEntry entry) {
        Species species = PokemonSpecies.getByIdentifier(entry.getSpeciesId());
        String speciesId = species != null ? species.showdownId() : null;

        if (speciesId != null && CaughtDataStore.isCaught(speciesId)) {
            return PokedexEntryProgress.CAUGHT;
        }

        if (speciesId != null && CaughtDataStore.isSeen(speciesId)) {
            return PokedexEntryProgress.ENCOUNTERED;
        }

        return manager.getHighestKnowledgeFor(entry);
    }
}