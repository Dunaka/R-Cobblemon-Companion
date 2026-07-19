package com.dunaka.rcobblemoncompanion.data;

import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorBridge;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorCompat;
import com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig;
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

    private static final int UNKNOWN_DEX = Integer.MAX_VALUE;

    private static volatile Path dataFilePath;
    private static volatile boolean loaded = false;
    private static volatile boolean freshlyCreated = false;
    private static volatile boolean lastSyncWasRoanoke = false;
    private static volatile boolean batching = false;

    private static Map<String, Entry> freshSyncBackup;


    private CaughtDataStore() {
    }


    private static final class CaughtData {
        List<Entry> pokemon = new ArrayList<>();
        boolean lastSyncWasRoanoke = false;
    }


    private static final class Entry {
        int dex;
        String species;
        String name;
        boolean caught;
        boolean seen;

        Entry(String species, int dex, String name, boolean caught, boolean seen) {
            this.species = species;
            this.dex = dex;
            this.name = name;
            this.caught = caught;
            this.seen = seen;
        }
    }


    private record SpeciesMeta(int dex, String name) {
    }


    public static synchronized void load(Path storageDir, String label) {
        if (storageDir == null) {
            RCobblemonCompanionClient.LOGGER.warn("{} No storage directory available; skipping data load.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return;
        }

        Path newPath = storageDir.resolve("caught-data.json");

        if (loaded && newPath.equals(dataFilePath)) {
            return;
        }

        dataFilePath = newPath;
        ENTRIES.clear();
        loaded = false;
        freshlyCreated = false;
        lastSyncWasRoanoke = false;

        Map<String, SpeciesMeta> speciesLookup = buildSpeciesMetaLookup();

        if (Files.exists(dataFilePath)) {
            try (Reader reader = Files.newBufferedReader(dataFilePath, StandardCharsets.UTF_8)) {
                CaughtData data = GSON.fromJson(reader, DATA_TYPE);

                if (data != null && data.pokemon != null) {
                    for (Entry entry : data.pokemon) {
                        if (entry.species != null && !entry.species.isBlank()) {
                            ENTRIES.put(entry.species, entry);
                        }
                    }
                }

                lastSyncWasRoanoke = data != null && data.lastSyncWasRoanoke;

                mergeMissingSpeciesFromRegistry(speciesLookup);

            } catch (IOException e) {
                RCobblemonCompanionClient.LOGGER.warn("{} Failed loading caught data.",
                        RCobblemonCompanionClient.LOG_PREFIX, e);
            }

        } else {
            freshlyCreated = true;
            mergeMissingSpeciesFromRegistry(speciesLookup);
        }

        if (!speciesLookup.isEmpty()) {
            backfillSpeciesMeta(speciesLookup);
        }

        if (freshlyCreated) {
            saveToDisk();
        }

        loaded = true;

        if (CatchIndicatorCompat.IS_LOADED && RCompanionClientConfig.isCatchIndicatorCompatEnabled()) {
            pushAllToCatchIndicator();
        }
    }


    public static synchronized boolean consumeFreshlyCreatedFlag() {
        boolean result = freshlyCreated;
        freshlyCreated = false;
        return result;
    }


    private static Map<String, SpeciesMeta> buildSpeciesMetaLookup() {
        Map<String, SpeciesMeta> lookup = new HashMap<>();

        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                String id = species.showdownId();

                if (id != null && !id.isBlank()) {
                    lookup.put(id, new SpeciesMeta(
                            species.getNationalPokedexNumber(),
                            resolveDisplayName(species, id)
                    ));
                }
            }

        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed reading species registry.",
                    RCobblemonCompanionClient.LOG_PREFIX, t);
        }

        return lookup;
    }


    private static String resolveDisplayName(Species species, String fallback) {
        try {
            return species.getTranslatedName().getString();
        } catch (Throwable ignored) {
            return fallback;
        }
    }


    private static void mergeMissingSpeciesFromRegistry(Map<String, SpeciesMeta> lookup) {
        for (Map.Entry<String, SpeciesMeta> species : lookup.entrySet()) {
            if (!ENTRIES.containsKey(species.getKey())) {
                SpeciesMeta meta = species.getValue();

                ENTRIES.put(
                        species.getKey(),
                        new Entry(species.getKey(), meta.dex(), meta.name(), false, false)
                );
            }
        }
    }
    private static SpeciesMeta lookupSpeciesMeta(String speciesId) {
        try {
            for (Species species : PokemonSpecies.getSpecies()) {
                if (speciesId.equals(species.showdownId())) {
                    return new SpeciesMeta(
                            species.getNationalPokedexNumber(),
                            resolveDisplayName(species, speciesId)
                    );
                }
            }
        } catch (Throwable t) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed looking up species metadata for '{}'.",
                    RCobblemonCompanionClient.LOG_PREFIX, speciesId, t);
        }

        return new SpeciesMeta(UNKNOWN_DEX, speciesId);
    }


    private static void backfillSpeciesMeta(Map<String, SpeciesMeta> lookup) {
        for (Entry entry : ENTRIES.values()) {
            SpeciesMeta meta = lookup.get(entry.species);

            if (meta != null) {
                entry.dex = meta.dex();
                entry.name = meta.name();
            } else {
                entry.dex = UNKNOWN_DEX;

                if (entry.name == null || entry.name.isBlank()) {
                    entry.name = entry.species;
                }
            }
        }
    }


    public static boolean isLoaded() {
        return loaded;
    }


    public static boolean isLastSyncWasRoanoke() {
        return lastSyncWasRoanoke;
    }


    public static synchronized void setLastSyncWasRoanoke(boolean value) {
        lastSyncWasRoanoke = value;
        saveToDisk();
    }


    /**
     * Executes multiple data changes while delaying disk writes until completion.
     */
    public static synchronized void runBatch(Runnable action) {
        boolean wasBatching = batching;
        batching = true;

        try {
            action.run();
        } finally {
            batching = wasBatching;

            if (!batching) {
                saveToDisk();
            }
        }
    }


    /**
     * Starts a full replacement sync by rebuilding the data set from the current species registry.
     */
    public static synchronized void beginFreshSync() {
        freshSyncBackup = deepCopyEntries();
        batching = true;

        ENTRIES.clear();

        Map<String, SpeciesMeta> lookup = buildSpeciesMetaLookup();
        mergeMissingSpeciesFromRegistry(lookup);
        backfillSpeciesMeta(lookup);
    }


    /**
     * Completes a replacement sync and writes the new data.
     */
    public static synchronized void commitFreshSync(boolean wasRoanoke) {
        freshSyncBackup = null;
        batching = false;
        lastSyncWasRoanoke = wasRoanoke;
        saveToDisk();
    }


    /**
     * Cancels a replacement sync and restores the previous data.
     */
    public static synchronized void abortFreshSync() {
        if (freshSyncBackup != null) {
            ENTRIES.clear();
            ENTRIES.putAll(freshSyncBackup);
            freshSyncBackup = null;
        }

        batching = false;
    }


    private static Map<String, Entry> deepCopyEntries() {
        Map<String, Entry> copy = new HashMap<>();

        for (Map.Entry<String, Entry> entry : ENTRIES.entrySet()) {
            Entry value = entry.getValue();

            copy.put(
                    entry.getKey(),
                    new Entry(
                            value.species,
                            value.dex,
                            value.name,
                            value.caught,
                            value.seen
                    )
            );
        }

        return copy;
    }


    public static boolean isCaught(String speciesId) {
        Entry entry = speciesId != null ? ENTRIES.get(speciesId) : null;
        return entry != null && entry.caught;
    }


    public static boolean isSeen(String speciesId) {
        Entry entry = speciesId != null ? ENTRIES.get(speciesId) : null;
        return entry != null && entry.seen;
    }


    /**
     * Marks a species as caught.
     */
    public static synchronized void markCaught(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) {
            return;
        }

        Entry entry = ENTRIES.computeIfAbsent(speciesId, id -> {
            SpeciesMeta meta = lookupSpeciesMeta(id);
            return new Entry(id, meta.dex(), meta.name(), false, false);
        });

        boolean changed = !entry.caught || !entry.seen;

        entry.caught = true;
        entry.seen = true;

        if (changed) {
            if (!batching) {
                saveToDisk();
            }

            if (CatchIndicatorCompat.IS_LOADED && RCompanionClientConfig.isCatchIndicatorCompatEnabled()) {
                CatchIndicatorBridge.markSpeciesCaught(speciesId);
            }
        }
    }


    /**
     * Marks a species as seen without marking it caught.
     */
    public static synchronized void markSeen(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) {
            return;
        }

        Entry entry = ENTRIES.computeIfAbsent(speciesId, id -> {
            SpeciesMeta meta = lookupSpeciesMeta(id);
            return new Entry(id, meta.dex(), meta.name(), false, false);
        });

        if (!entry.seen) {
            entry.seen = true;

            if (!batching) {
                saveToDisk();
            }
        }
    }


    /**
     * Removes caught and seen status from a species.
     */
    public static synchronized void markUnknown(String speciesId) {
        if (speciesId == null) {
            return;
        }

        Entry entry = ENTRIES.get(speciesId);

        if (entry != null && (entry.caught || entry.seen)) {
            entry.caught = false;
            entry.seen = false;

            if (!batching) {
                saveToDisk();
            }
        }
    }


    /**
     * Toggles a species between caught and uncaught.
     *
     * Seen state is intentionally ignored here.
     */
    public static synchronized void cycleState(String speciesId) {
        if (speciesId == null || speciesId.isBlank()) {
            return;
        }

        if (isCaught(speciesId)) {
            markUnknown(speciesId);
        } else {
            markCaught(speciesId);
        }
    }
    public record PokedexRow(int dex, String speciesId, String name, boolean caught, boolean seen) {
    }


    /**
     * Returns all stored species sorted by dex number, then name.
     */
    public static synchronized List<PokedexRow> snapshotSorted() {
        List<PokedexRow> rows = new ArrayList<>(ENTRIES.size());

        for (Entry entry : ENTRIES.values()) {
            rows.add(new PokedexRow(
                    entry.dex,
                    entry.species,
                    entry.name,
                    entry.caught,
                    entry.seen
            ));
        }

        rows.sort(dexOrderComparator(PokedexRow::dex, PokedexRow::name));

        return rows;
    }


    private static <T> java.util.Comparator<T> dexOrderComparator(
            java.util.function.ToIntFunction<T> dexFunction,
            java.util.function.Function<T, String> nameFunction
    ) {
        return java.util.Comparator.comparingInt(dexFunction)
                .thenComparing(nameFunction, String.CASE_INSENSITIVE_ORDER);
    }


    private static void pushAllToCatchIndicator() {
        for (Entry entry : ENTRIES.values()) {
            if (entry.caught) {
                CatchIndicatorBridge.markSpeciesCaught(entry.species);
            }
        }
    }


    /**
     * Writes the current caught data to disk.
     */
    private static void saveToDisk() {
        if (dataFilePath == null) {
            RCobblemonCompanionClient.LOGGER.warn("{} Cannot save without a data path.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            return;
        }

        try {
            Files.createDirectories(dataFilePath.getParent());

            CaughtData data = new CaughtData();
            data.pokemon = new ArrayList<>(ENTRIES.values());
            data.lastSyncWasRoanoke = lastSyncWasRoanoke;

            data.pokemon.sort(
                    dexOrderComparator(
                            entry -> entry.dex,
                            entry -> entry.name != null ? entry.name : entry.species
                    )
            );

            Files.deleteIfExists(dataFilePath);

            try (Writer writer = Files.newBufferedWriter(
                    dataFilePath,
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE_NEW,
                    java.nio.file.StandardOpenOption.WRITE
            )) {
                GSON.toJson(data, DATA_TYPE, writer);
            }

            RCobblemonCompanionClient.LOGGER.debug("{} Saved {} caught data entries.",
                    RCobblemonCompanionClient.LOG_PREFIX,
                    data.pokemon.size());

        } catch (IOException e) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed writing caught data.",
                    RCobblemonCompanionClient.LOG_PREFIX, e);
        }
    }
}