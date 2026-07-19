package com.dunaka.rcobblemoncompanion.dex;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.Species;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Drives Roanoke's "/dex" chest-GUI flow end to end:
 *   1. startImport() sends the "/dex" command and arms RoanokeDexImportState.
 *   2. RoanokeDexTickHandler catches the screen opening/updating and clicks the fixed slots below.
 *   3. Each dex page is parsed here (parsePage) and merged straight into CaughtDataStore.
 *
 * Slot positions are hardcoded per the known Roanoke GUI layout (see CHORUS_FRUIT_SLOT /
 * PREVIOUS_PAGE_SLOT / NEXT_PAGE_SLOT) rather than scanned, per request.
 */
public final class RoanokeDexImporter {

    private static final String POKEMON_MODEL_ITEM_ID = "cobblemon:pokemon_model";

    // "Charizard #6" -> caught. Group 1 = species display name, group 2 = dex number.
    private static final Pattern CAUGHT_PATTERN = Pattern.compile("^(.+) #(\\d+)$");
    // "??? #1" -> uncaught. Group 1 = dex number.
    private static final Pattern UNCAUGHT_PATTERN = Pattern.compile("^\\?\\?\\? #(\\d+)$");

    /** Fixed slot indices (0-indexed), per the known Roanoke /dex GUI layout — no more scanning by name/item id. */
    // "Pokedex" menu: 45-slot chest (generic_9x5). Confirmed on-server: chorus fruit is slot 22.
    public static final int CHORUS_FRUIT_SLOT = 22;
    // "Your Pokedex" grid (a different, larger chest size than the menu above). Row 5, col 4
    // (1-indexed) = Previous Page — this comes out to slot 39 whether the grid is 45 or 54 slots,
    // since row 5 is the last row either way.
    public static final int PREVIOUS_PAGE_SLOT = 39;
    // Row 5, col 6 (1-indexed) = Next Page — likewise slot 41 regardless of 45 vs 54 total slots.
    public static final int NEXT_PAGE_SLOT = 41;

    /** 1025 Pokemon / 25 per page = 41 exact pages -> 40 "Next Page" clicks needed. Cap at 50 for safety margin. */
    public static final int MAX_NEXT_PAGE_CLICKS = 50;

    private RoanokeDexImporter() {
    }

    /** @return true if an import was actually started (player connected), false otherwise. */
    public static boolean startImport() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            RCobblemonCompanionClient.LOGGER.warn("{} Cannot start Roanoke dex import — not connected.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return false;
        }

        // Replace-not-merge per request: wipe to a fresh, all-unknown dataset now, so every species this
        // import doesn't confirm as caught simply stays uncaught in the brand-new file we write at the end.
        CaughtDataStore.beginFreshSync();
        RoanokeDexImportState.beginExpecting();
        mc.player.connection.sendCommand("dex");
        RCobblemonCompanionClient.LOGGER.info("{} Sent /dex, awaiting Roanoke's pokedex GUI.",
                RCobblemonCompanionClient.LOG_PREFIX);
        return true;
    }

    /** @return true if any slot currently holds a cobblemon:pokemon_model item — i.e. real page content has loaded. */
    public static boolean hasPokemonModelItem(List<ItemStack> items) {
        for (ItemStack stack : items) {
            if (stack != null && !stack.isEmpty() && POKEMON_MODEL_ITEM_ID.equals(itemId(stack))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Parses every cobblemon:pokemon_model slot on this page, merges caught species into
     * CaughtDataStore, and returns a signature string of the page contents (used to detect that
     * "Next Page" was clicked but nothing changed, i.e. we're already on the last page).
     */
    public static String parsePage(List<ItemStack> items) {
        StringBuilder signature = new StringBuilder();
        int mergedThisPage = 0;

        for (ItemStack stack : items) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (!POKEMON_MODEL_ITEM_ID.equals(itemId(stack))) {
                continue;
            }

            String name = displayName(stack);
            signature.append(name).append('|');

            Matcher uncaught = UNCAUGHT_PATTERN.matcher(name);
            if (uncaught.matches()) {
                // Roanoke's /dex only distinguishes caught vs not — nothing to record for uncaught entries.
                continue;
            }

            Matcher caught = CAUGHT_PATTERN.matcher(name);
            if (caught.matches()) {
                int dexNumber;
                try {
                    dexNumber = Integer.parseInt(caught.group(2));
                } catch (NumberFormatException e) {
                    continue;
                }
                String speciesId = resolveSpeciesIdByDexNumber(dexNumber);
                if (speciesId != null) {
                    CaughtDataStore.markCaught(speciesId);
                    mergedThisPage++;
                } else {
                    RCobblemonCompanionClient.LOGGER.warn("{} Roanoke dex import: couldn't resolve species for dex #{} (\"{}\").",
                            RCobblemonCompanionClient.LOG_PREFIX, dexNumber, name);
                }
            }
        }

        RCobblemonCompanionClient.LOGGER.info("{} Roanoke dex import: parsed page, merged {} caught species.",
                RCobblemonCompanionClient.LOG_PREFIX, mergedThisPage);

        return signature.toString();
    }

    private static String resolveSpeciesIdByDexNumber(int dexNumber) {
        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                if (species.getNationalPokedexNumber() == dexNumber) {
                    return species.showdownId();
                }
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to look up species for dex #{}.",
                    RCobblemonCompanionClient.LOG_PREFIX, dexNumber, t);
        }
        return null;
    }

    /**
     * Sends a plain left-click on the given slot in the given container.
     *
     * NOTE: ServerboundContainerClickPacket's constructor signature can vary slightly between MC
     * versions (1.21.1 mojmap, at time of writing: containerId, stateId, slotNum, buttonNum,
     * ClickType, carriedItem, changedSlots map). If this fails to compile, right-click the class in
     * IntelliJ -> Go To -> Declaration to confirm the exact constructor and adjust this call.
     */
    public static void clickSlot(int containerId, int stateId, int slot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getConnection() == null) {
            return;
        }
        mc.getConnection().send(new ServerboundContainerClickPacket(
                containerId,
                stateId,
                (short) slot,
                (byte) 0,
                ClickType.PICKUP,
                ItemStack.EMPTY,
                new Int2ObjectOpenHashMap<>()
        ));
    }

    private static String itemId(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    private static String displayName(ItemStack stack) {
        return stack.getHoverName().getString();
    }
}