package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.api.storage.party.PartyPosition;
import com.cobblemon.mod.common.api.storage.pc.PCPosition;
import com.cobblemon.mod.common.client.storage.ClientParty;
import com.cobblemon.mod.common.client.storage.ClientStorageManager;
import com.cobblemon.mod.common.pokemon.Pokemon;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;

/**
 * Marks a species CAUGHT the instant a real specimen of it lands in the local player's own party or
 * PC — independent of Cobblemon's own pokedex-knowledge sync (ClientPokedexManager.runAction/
 * runIncremental, hooked separately in CobblemonPokedexLiveSyncMixin).
 *
 * WHY THIS EXISTS: Cobblemon's server only re-sends dex-knowledge for a species when ITS OWN dex
 * state for that species actually changes. Once a species has ever been caught, its server-side dex
 * entry is permanently CAUGHT — catching another one produces no new dex-knowledge delta, so
 * runIncremental never fires again for it. That's invisible normally, but our own caught-status
 * toggle button (PokedexButtonMixin) lets the player locally override a species back to "uncaught" in
 * OUR OWN file — and since nothing about Cobblemon's dex state changed on a re-catch, there is no
 * further signal from the dex-sync path that could ever re-upgrade it, even after a genuine fresh
 * catch. The species just stays stuck at "uncaught" in our file forever. That's the bug this fixes.
 *
 * ClientStorageManager.setPartyPokemon/setPCPokemon are hooked instead as a second, independent
 * "you now possess this" signal: they fire for any REAL specimen being placed into a party/PC slot
 * (catch, trade, gift, hatched egg, etc.), and are genuinely client-side — confirmed safe to use here
 * (unlike Cobblemon's own PokemonCapturedEvent, which carries a ServerPlayer and only ever fires
 * server-side, meaning it would silently never trigger on a remote server like Roanoke).
 * CaughtDataStore.markCaught(...) unconditionally sets caught=true regardless of prior state, so this
 * always wins over a stale manual "mark uncaught" override.
 *
 * PARTY GUARD: ClientStorageManager can track other stores by UUID too (its `partyStores` map isn't
 * necessarily just the local player's own party — trade/battle UI could plausibly stream a second
 * party through the same manager). We only treat this as "I caught something" when the storeID being
 * set is the manager's own `party` field (the local player's current party), checked via reference
 * equality against `partyStores.get(storeID)` rather than assuming any particular UUID-exposing
 * accessor exists on ClientParty (whose full API we haven't decompiled).
 *
 * NO PARTY GUARD ON PC: ClientStorageManager has no equivalent "this one is mine" marker for
 * `pcStores` the way it does for `party`. In practice only the local player's own PC boxes are ever
 * streamed to their client, so this is hooked unconditionally.
 */
@Mixin(ClientStorageManager.class)
public class ClientStorageManagerCatchMixin {

    @Shadow
    private ClientParty party;

    @Shadow
    private Map<UUID, ClientParty> partyStores;

    @Inject(method = "setPartyPokemon", at = @At("TAIL"))
    private void rcc$onPartyPokemonSet(UUID storeID, PartyPosition position, Pokemon pokemon, CallbackInfo ci) {
        Object targetStore = this.partyStores.get(storeID);
        if (targetStore != this.party) {
            // Not the local player's own party (e.g. a trade/battle-visible store) — ignore.
            return;
        }
        rcc$markCaughtFrom(pokemon);
    }

    @Inject(method = "setPCPokemon", at = @At("TAIL"))
    private void rcc$onPCPokemonSet(UUID storeID, PCPosition position, Pokemon pokemon, CallbackInfo ci) {
        rcc$markCaughtFrom(pokemon);
    }

    private static void rcc$markCaughtFrom(Pokemon pokemon) {
        if (pokemon == null) {
            return;
        }

        try {
            String showdownId = pokemon.getSpecies().showdownId();
            CaughtDataStore.markCaught(showdownId);
            rcc$refreshPokemonCounts();
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn(
                    "{} Failed to mark caught from a party/PC storage update.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
        }
    }

    /**
     * Same immediate-refresh trick PokedexButtonMixin uses after its own caught-status toggle — keeps
     * the "X / Y caught" display current if the Pokedex GUI happens to be open at the moment of catch.
     */
    private static void rcc$refreshPokemonCounts() {
        if (Minecraft.getInstance().screen instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI gui) {
            ((PokedexGUIAccessor) (Object) gui).rcc$invokeUpdatePokemonCounts();
        }
    }
}
