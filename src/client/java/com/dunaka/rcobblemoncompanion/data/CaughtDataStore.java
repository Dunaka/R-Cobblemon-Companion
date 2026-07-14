package com.dunaka.rcobblemoncompanion.data;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorBridge;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorCompat;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.Species;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CaughtDataStore {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type DATA_TYPE = new TypeToken<CaughtData>() {}.getType();

    private static final Map<String, Entry> ENTRIES = new HashMap<>();
    private static volatile Path dataFilePath;
    private static volatile boolean loaded = false;

    private CaughtDataStore() {
    }

    /** Used as the sort key for any species whose dex number couldn't be resolved, so they sink to the bottom instead of interleaving at "0". */
    private static final int UNKNOWN_DEX = Integer.MAX_VALUE;

    private static final class CaughtData {
        List<Entry> pokemon = new ArrayList<>();
    }

    private static final class Entry {
        // Field order matters here: Gson's reflective adapter serializes fields in declaration order,
        // so keeping "dex" first is what makes it appear first in the JSON for readability.
        int dex;
        String species;
        boolean caught;
        boolean seen;

        Entry(String species, int dex, boolean caught, boolean seen) {
            this.species = species;
            this.dex = dex;
            this.caught = caught;
            this.seen = seen;
        }
    }

    public static synchronized void load(Path storageDir, String label) {
        if (storageDir == null) {
            RCobblemonCompanionClient.LOGGER.warn("{} No storage directory available; skipping data load.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return;
        }

        dataFilePath = storageDir.resolve("caught-data.json");
        ENTRIES.clear();
        loaded = false;

        Map<String, Integer> dexLookup = buildDexNumberLookup();

        if (Files.exists(dataFilePath)) {
            try (Reader reader = Files.newBufferedReader(dataFilePath, StandardCharsets.UTF_8)) {
                CaughtData data = GSON.fromJson(reader, DATA_TYPE);
                if (data != null && data.pokemon != null) {
                    for (Entry e : data.pokemon) {
                        if (e.species != null && !e.species.isBlank()) {
                            ENTRIES.put(e.species, e);
                        }
                    }
                }
                RCobblemonCompanionClient.LOGGER.info("{} Loaded {} entries from disk for '{}'.",
                        RCobblemonCompanionClient.LOG_PREFIX, ENTRIES.size(), label);

                // Fill in any species missing from the file (e.g. Cobblemon added new ones since last save)
                mergeMissingSpeciesFromRegistry(dexLookup);
            } catch (IOException e) {
                RCobblemonCompanionClient.LOGGER.warn("{} Failed to read caught data file {}.",
                        RCobblemonCompanionClient.LOG_PREFIX, dataFilePath, e);
            }
        } else {
            RCobblemonCompanionClient.LOGGER.info("{} No existing data file found for '{}', generating a fresh one from the species registry.",
                    RCobblemonCompanionClient.LOG_PREFIX, label);
            mergeMissingSpeciesFromRegistry(dexLookup);
        }

        // Backfill dex numbers on every entry (covers both freshly-added entries and entries loaded from an
        // older data file that predates the "dex" field, which would otherwise default to 0).
        backfillDexNumbers(dexLookup);

        saveToDisk();
        loaded = true;

        if (CatchIndicatorCompat.IS_LOADED) {
            pushAllToCatchIndicator();
        }
    }

    /** Builds a species-id -> national dex number lookup from Cobblemon's live species registry. */
    private static Map<String, Integer> buildDexNumberLookup() {
        Map<String, Integer> lookup = new HashMap<>();
        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                String id = species.showdownId();
                if (id != null && !id.isBlank()) {
                    lookup.put(id, species.getNationalPokedexNumber());
                }
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to read species list from Cobblemon registry.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
        }
        return lookup;
    }

    private static void mergeMissingSpeciesFromRegistry(Map<String, Integer> dexLookup) {
        for (Map.Entry<String, Integer> species : dexLookup.entrySet()) {
            String id = species.getKey();
            if (!ENTRIES.containsKey(id)) {
                ENTRIES.put(id, new Entry(id, species.getValue(), false, false));
            }
        }
    }

    /** Looks up a single species' dex number directly from the registry (used when a brand-new entry is created outside of load()). */
    private static int lookupDexNumber(String speciesId) {
        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                if (speciesId.equals(species.showdownId())) {
                    return species.getNationalPokedexNumber();
                }
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to look up dex number for '{}'.",
                    RCobblemonCompanionClient.LOG_PREFIX, speciesId, t);
        }
        return UNKNOWN_DEX;
    }

    private static void backfillDexNumbers(Map<String, Integer> dexLookup) {
        for (Entry e : ENTRIES.values()) {
            Integer dex = dexLookup.get(e.species);
            e.dex = dex != null ? dex : UNKNOWN_DEX;
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }

    public static boolean isCaught(String speciesId) {
        Entry e = speciesId != null ? ENTRIES.get(speciesId) : null;
        return e != null && e.caught;
    }

    public static boolean isSeen(String speciesId) {
        Entry e = speciesId != null ? ENTRIES.get(speciesId) : null;
        return e != null && e.seen;
    }

    public static synchronized void markCaught(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) {
            return;
        }
        Entry e = ENTRIES.computeIfAbsent(speciesId, id -> new Entry(id, lookupDexNumber(id), false, false));
        boolean changed = !e.caught || !e.seen;
        e.caught = true;
        e.seen = true;
        if (changed) {
            saveToDisk();
            if (CatchIndicatorCompat.IS_LOADED) {
                CatchIndicatorBridge.markSpeciesCaught(speciesId);
            }
        }
    }

    public static synchronized void markSeen(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) {
            return;
        }
        Entry e = ENTRIES.computeIfAbsent(speciesId, id -> new Entry(id, lookupDexNumber(id), false, false));
        if (!e.seen) {
            e.seen = true;
            saveToDisk();
        }
    }

    public static synchronized void markUnknown(String speciesId) {
        if (speciesId == null) {
            return;
        }
        Entry e = ENTRIES.get(speciesId);
        if (e != null && (e.caught || e.seen)) {
            e.caught = false;
            e.seen = false;
            saveToDisk();
        }
    }

    private static void pushAllToCatchIndicator() {
        for (Entry e : ENTRIES.values()) {
            if (e.caught) {
                CatchIndicatorBridge.markSpeciesCaught(e.species);
            }
        }
    }

    private static void saveToDisk() {
        if (dataFilePath == null) {
            RCobblemonCompanionClient.LOGGER.warn("{} Data path not initialized; cannot save.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return;
        }
        try {
            Files.createDirectories(dataFilePath.getParent());
            CaughtData data = new CaughtData();
            data.pokemon = new ArrayList<>(ENTRIES.values());
            // Primary sort: national dex number. Fallback: alphabetical, for any species whose dex number
            // couldn't be resolved (sits at UNKNOWN_DEX and sinks to the bottom of the file).
            data.pokemon.sort(
                    java.util.Comparator.<Entry>comparingInt(e -> e.dex)
                            .thenComparing(e -> e.species, String.CASE_INSENSITIVE_ORDER)
            );
            try (Writer writer = Files.newBufferedWriter(dataFilePath, StandardCharsets.UTF_8)) {
                GSON.toJson(data, DATA_TYPE, writer);
            }
        } catch (IOException e) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to write caught data file {}.",
                    RCobblemonCompanionClient.LOG_PREFIX, dataFilePath, e);
        }
    }
}