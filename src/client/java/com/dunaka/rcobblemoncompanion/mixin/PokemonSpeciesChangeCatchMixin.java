package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.pokemon.Pokemon;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Marks a species CAUGHT when an existing Pokemon we already own changes species client-side —
 * covers evolution (and anything else that reassigns `species` in place) that ClientStorageManager-
 * CatchMixin can't see.
 *
 * WHY THIS EXISTS: evolution does NOT go through ClientStorageManager.setPartyPokemon/setPCPokemon.
 * The Pokemon object already sitting in that party/PC slot keeps its identity — only its `species`
 * field is reassigned in place (see Pokemon.kt's `var species` setter, which unconditionally runs
 * `onChange(SpeciesUpdatePacket(...))` and is exactly what a client applies its half of an evolution
 * sync through). ClientStorageManagerCatchMixin only fires when a *slot* gets a *new* Pokemon
 * reference, so an in-place species swap on an existing specimen is invisible to it. Cobblemon's own
 * server->client dex-knowledge sync (CobblemonPokedexLiveSyncMixin) should normally also catch this
 * independently, but only if the server's own dex tracking is authoritative/enabled — hooking the
 * setter directly here means we don't depend on that.
 *
 * Hooked at TAIL so `pokemon.getSpecies()` already reflects the new species when we read it.
 *
 * OWNERSHIP GUARD: `species` is set on the client for Pokemon we don't own too — e.g. an opponent's
 * or an NPC trainer's Pokemon visible in a battle. Pokemon.isPlayerOwned() (backed by
 * storeCoordinates, Cobblemon's own store-membership tracker: true only for PlayerPartyStore/PCStore)
 * filters those out, and belongsTo(player) further confirms it's specifically the LOCAL player's own
 * store, not some other player's visible-in-range storage.
 */
@Mixin(Pokemon.class)
public class PokemonSpeciesChangeCatchMixin {

    @Inject(method = "setSpecies", at = @At("TAIL"))
    private void rcc$onSpeciesSet(Species value, CallbackInfo ci) {
        try {
            Pokemon self = (Pokemon) (Object) this;
            if (!self.isPlayerOwned()) {
                return;
            }

            Minecraft mc = Minecraft.getInstance();
            if (mc.player == null || !self.belongsTo(mc.player)) {
                return;
            }

            String showdownId = value.showdownId();
            CaughtDataStore.markCaught(showdownId);
            rcc$refreshPokemonCounts(mc);
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn(
                    "{} Failed to mark caught from a species change.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
        }
    }

    /**
     * Same immediate-refresh trick ClientStorageManagerCatchMixin/PokedexButtonMixin use — keeps the
     * "X / Y caught" display current if the Pokedex GUI happens to be open at the moment of evolve.
     */
    private static void rcc$refreshPokemonCounts(Minecraft mc) {
        if (mc.screen instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI gui) {
            ((PokedexGUIAccessor) (Object) gui).rcc$invokeUpdatePokemonCounts();
        }
    }
}
