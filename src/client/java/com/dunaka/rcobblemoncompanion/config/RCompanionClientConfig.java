package com.dunaka.rcobblemoncompanion.config;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Global (not per-world) client-side config file for the mod: config/r-cobblemon-companion-client.cfg,
 * in Fabric's standard config directory. Deliberately a flat java.util.Properties file (key=value),
 * not JSON — this is meant to hold small standalone UI settings, not structured data like
 * caught-data.json, so there's no need for Gson/nested objects here.
 *
 * Loaded lazily on first access, cached in memory afterward. setPokedexGuiScale() only updates the
 * in-memory value (so dragging the scale bar is instant, every frame, with no disk I/O); save() is
 * called explicitly (on mouse release) to persist it. Every OTHER setting here is a plain checkbox
 * toggle (ModMenu screen or otherwise) with no "in-progress" drag state, so those setters persist
 * immediately.
 *
 * MASTER SWITCH: isModEnabled() gates every other isXEnabled() getter below it (each one is
 * `isModEnabled() && <its own raw flag>`) — so turning the master switch off is equivalent to
 * turning every individual toggle off, WITHOUT touching any of their own stored values. Flip the
 * master switch back on and every feature's own toggle reverts to exactly whatever it was
 * individually set to before. This only covers features that actually check one of these getters at
 * their own decision point — see each mixin's own doc comment for exactly what it gates.
 */
public final class RCompanionClientConfig {

    private static final String FILE_NAME = "r-cobblemon-companion-client.cfg";
    private static final String KEY_POKEDEX_GUI_SCALE = "pokedexGuiScale";
    private static final String KEY_POKEDEX_OPEN_KEYBIND = "pokedexOpenKeybindKey";
    private static final String KEY_SHOW_GUI_SCALE_SLIDER = "showPokedexGuiScaleSlider";
    private static final String KEY_MOD_ENABLED = "modEnabled";
    private static final String KEY_ROANOKE_SYNC_BUTTON = "roanokeSyncButtonEnabled";
    private static final String KEY_R_SERVER_CAPABILITIES = "rServerCapabilitiesEnabled";
    private static final String KEY_CATCH_INDICATOR_COMPAT = "catchIndicatorCompatEnabled";
    private static final String KEY_UNCAUGHT_ICON = "uncaughtIconEnabled";
    private static final String KEY_KNOWLEDGE_SPECIES = "knowledgeSpeciesAlwaysKnown";
    private static final String KEY_KNOWLEDGE_FORMS = "knowledgeFormsAlwaysVisible";
    private static final String KEY_KNOWLEDGE_SHINY_STATES = "knowledgeShinyStatesAlwaysSeen";
    private static final String KEY_KNOWLEDGE_GENDERS = "knowledgeGendersAlwaysSeen";
    private static final String KEY_KNOWLEDGE_ASPECTS = "knowledgeAspectsAlwaysSeen";

    public static final float MIN_POKEDEX_GUI_SCALE = 1.0f;
    public static final float MAX_POKEDEX_GUI_SCALE = 5.0f;
    // Fresh installs default to 3.0 (previously 5.0 — that old default doubled as the slider's max,
    // so every new player started at the largest possible size).
    private static final float DEFAULT_POKEDEX_GUI_SCALE = 3.0f;
    private static final boolean DEFAULT_SHOW_GUI_SCALE_SLIDER = true;
    private static final boolean DEFAULT_MOD_ENABLED = true;
    private static final boolean DEFAULT_ROANOKE_SYNC_BUTTON = true;
    private static final boolean DEFAULT_R_SERVER_CAPABILITIES = true;
    private static final boolean DEFAULT_CATCH_INDICATOR_COMPAT = true;
    private static final boolean DEFAULT_UNCAUGHT_ICON = true;
    private static final boolean DEFAULT_KNOWLEDGE_SPECIES = true;
    private static final boolean DEFAULT_KNOWLEDGE_FORMS = true;
    private static final boolean DEFAULT_KNOWLEDGE_SHINY_STATES = true;
    private static final boolean DEFAULT_KNOWLEDGE_GENDERS = true;
    private static final boolean DEFAULT_KNOWLEDGE_ASPECTS = true;

    // GLFW.GLFW_KEY_K — stored as a plain int rather than importing LWJGL's GLFW class here, so this
    // config class doesn't need a render-thread/GLFW dependency just to hold a number. The actual
    // live keybind (including any in-game remap via Controls > Key Binds) lives in
    // PokedexOpenKeyHandler's KeyMapping, which vanilla persists to options.txt on its own; this
    // value is only the DEFAULT used the first time the keybind is registered, and a record of it
    // here so it's visible/editable alongside the mod's other settings in one place.
    public static final int DEFAULT_POKEDEX_OPEN_KEYCODE = 75; // GLFW_KEY_K

    private static volatile boolean loaded = false;
    private static volatile float pokedexGuiScale = DEFAULT_POKEDEX_GUI_SCALE;
    private static volatile int pokedexOpenKeycode = DEFAULT_POKEDEX_OPEN_KEYCODE;
    private static volatile boolean showGuiScaleSlider = DEFAULT_SHOW_GUI_SCALE_SLIDER;
    private static volatile boolean modEnabled = DEFAULT_MOD_ENABLED;
    private static volatile boolean roanokeSyncButtonEnabled = DEFAULT_ROANOKE_SYNC_BUTTON;
    private static volatile boolean rServerCapabilitiesEnabled = DEFAULT_R_SERVER_CAPABILITIES;
    private static volatile boolean catchIndicatorCompatEnabled = DEFAULT_CATCH_INDICATOR_COMPAT;
    private static volatile boolean uncaughtIconEnabled = DEFAULT_UNCAUGHT_ICON;
    private static volatile boolean knowledgeSpeciesAlwaysKnown = DEFAULT_KNOWLEDGE_SPECIES;
    private static volatile boolean knowledgeFormsAlwaysVisible = DEFAULT_KNOWLEDGE_FORMS;
    private static volatile boolean knowledgeShinyStatesAlwaysSeen = DEFAULT_KNOWLEDGE_SHINY_STATES;
    private static volatile boolean knowledgeGendersAlwaysSeen = DEFAULT_KNOWLEDGE_GENDERS;
    private static volatile boolean knowledgeAspectsAlwaysSeen = DEFAULT_KNOWLEDGE_ASPECTS;

    private RCompanionClientConfig() {
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;

        Path path = configPath();
        if (!Files.exists(path)) {
            // No file yet — keep the in-memory default and write it out now, so the file exists
            // (and is inspectable/editable) from the very first launch, not just after the first drag.
            save();
            return;
        }

        Properties props = new Properties();
        try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            props.load(reader);
        } catch (IOException e) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to read {}; using defaults.",
                    RCobblemonCompanionClient.LOG_PREFIX, path, e);
            return;
        }

        String raw = props.getProperty(KEY_POKEDEX_GUI_SCALE);
        if (raw != null) {
            try {
                pokedexGuiScale = clamp(Float.parseFloat(raw.trim()));
            } catch (NumberFormatException e) {
                RCobblemonCompanionClient.LOGGER.warn("{} Invalid {} value '{}' in {}; using default {}.",
                        RCobblemonCompanionClient.LOG_PREFIX, KEY_POKEDEX_GUI_SCALE, raw, path, DEFAULT_POKEDEX_GUI_SCALE);
                pokedexGuiScale = DEFAULT_POKEDEX_GUI_SCALE;
            }
        }

        String rawKeycode = props.getProperty(KEY_POKEDEX_OPEN_KEYBIND);
        if (rawKeycode != null) {
            try {
                pokedexOpenKeycode = Integer.parseInt(rawKeycode.trim());
            } catch (NumberFormatException e) {
                RCobblemonCompanionClient.LOGGER.warn("{} Invalid {} value '{}' in {}; using default {}.",
                        RCobblemonCompanionClient.LOG_PREFIX, KEY_POKEDEX_OPEN_KEYBIND, rawKeycode, path, DEFAULT_POKEDEX_OPEN_KEYCODE);
                pokedexOpenKeycode = DEFAULT_POKEDEX_OPEN_KEYCODE;
            }
        }

        showGuiScaleSlider = readBool(props, KEY_SHOW_GUI_SCALE_SLIDER, showGuiScaleSlider);
        modEnabled = readBool(props, KEY_MOD_ENABLED, modEnabled);
        roanokeSyncButtonEnabled = readBool(props, KEY_ROANOKE_SYNC_BUTTON, roanokeSyncButtonEnabled);
        rServerCapabilitiesEnabled = readBool(props, KEY_R_SERVER_CAPABILITIES, rServerCapabilitiesEnabled);
        catchIndicatorCompatEnabled = readBool(props, KEY_CATCH_INDICATOR_COMPAT, catchIndicatorCompatEnabled);
        uncaughtIconEnabled = readBool(props, KEY_UNCAUGHT_ICON, uncaughtIconEnabled);
        knowledgeSpeciesAlwaysKnown = readBool(props, KEY_KNOWLEDGE_SPECIES, knowledgeSpeciesAlwaysKnown);
        knowledgeFormsAlwaysVisible = readBool(props, KEY_KNOWLEDGE_FORMS, knowledgeFormsAlwaysVisible);
        knowledgeShinyStatesAlwaysSeen = readBool(props, KEY_KNOWLEDGE_SHINY_STATES, knowledgeShinyStatesAlwaysSeen);
        knowledgeGendersAlwaysSeen = readBool(props, KEY_KNOWLEDGE_GENDERS, knowledgeGendersAlwaysSeen);
        knowledgeAspectsAlwaysSeen = readBool(props, KEY_KNOWLEDGE_ASPECTS, knowledgeAspectsAlwaysSeen);
    }

    private static boolean readBool(Properties props, String key, boolean current) {
        String raw = props.getProperty(key);
        return raw != null ? Boolean.parseBoolean(raw.trim()) : current;
    }

    private static float clamp(float value) {
        float clamped = Math.max(MIN_POKEDEX_GUI_SCALE, Math.min(MAX_POKEDEX_GUI_SCALE, value));
        // Snap to the nearest 0.1 so values keyed/parsed from disk always match what the .1-interval
        // drag bar itself can ever produce.
        return Math.round(clamped * 10.0f) / 10.0f;
    }

    public static float getPokedexGuiScale() {
        ensureLoaded();
        return pokedexGuiScale;
    }

    /** Updates the in-memory value only — call save() separately to persist it (see class doc). */
    public static void setPokedexGuiScale(float value) {
        ensureLoaded();
        pokedexGuiScale = clamp(value);
    }

    public static int getPokedexOpenKeycode() {
        ensureLoaded();
        return pokedexOpenKeycode;
    }

    /**
     * Called by PokedexOpenKeyHandler whenever the player remaps the keybind via vanilla's
     * Controls > Key Binds screen, so our own config file stays in sync with whatever vanilla
     * persisted to options.txt, rather than the two silently drifting apart.
     */
    public static void setPokedexOpenKeycode(int keycode) {
        ensureLoaded();
        pokedexOpenKeycode = keycode;
        save();
    }

    public static boolean isGuiScaleSliderVisible() {
        ensureLoaded();
        return isModEnabled() && showGuiScaleSlider;
    }

    public static void setGuiScaleSliderVisible(boolean visible) {
        ensureLoaded();
        showGuiScaleSlider = visible;
        save();
    }

    /**
     * Master switch. Deliberately does NOT recurse through the isModEnabled() && ... pattern the
     * other getters use (there's nothing above it to gate against) — this is the one raw flag every
     * other toggle below is ANDed with.
     */
    public static boolean isModEnabled() {
        ensureLoaded();
        return modEnabled;
    }

    public static void setModEnabled(boolean enabled) {
        ensureLoaded();
        modEnabled = enabled;
        save();
    }

    public static boolean isRoanokeSyncButtonEnabled() {
        ensureLoaded();
        return isModEnabled() && roanokeSyncButtonEnabled;
    }

    public static void setRoanokeSyncButtonEnabled(boolean enabled) {
        ensureLoaded();
        roanokeSyncButtonEnabled = enabled;
        save();
    }

    /** Gates the Roanoke-specific /dex sync button AND the Super/Hyper shiny viewer/buttons. */
    public static boolean isRServerCapabilitiesEnabled() {
        ensureLoaded();
        return isModEnabled() && rServerCapabilitiesEnabled;
    }

    public static void setRServerCapabilitiesEnabled(boolean enabled) {
        ensureLoaded();
        rServerCapabilitiesEnabled = enabled;
        save();
    }

    public static boolean isCatchIndicatorCompatEnabled() {
        ensureLoaded();
        return isModEnabled() && catchIndicatorCompatEnabled;
    }

    public static void setCatchIndicatorCompatEnabled(boolean enabled) {
        ensureLoaded();
        catchIndicatorCompatEnabled = enabled;
        save();
    }

    /** Gates the gray overlay drawn over uncaught Pokemon models in the Pokedex scroll list. */
    public static boolean isUncaughtIconEnabled() {
        ensureLoaded();
        return isModEnabled() && uncaughtIconEnabled;
    }

    public static void setUncaughtIconEnabled(boolean enabled) {
        ensureLoaded();
        uncaughtIconEnabled = enabled;
        save();
    }

    public static boolean isKnowledgeSpeciesAlwaysKnownEnabled() {
        ensureLoaded();
        return isModEnabled() && knowledgeSpeciesAlwaysKnown;
    }

    public static void setKnowledgeSpeciesAlwaysKnownEnabled(boolean enabled) {
        ensureLoaded();
        knowledgeSpeciesAlwaysKnown = enabled;
        save();
    }

    public static boolean isKnowledgeFormsAlwaysVisibleEnabled() {
        ensureLoaded();
        return isModEnabled() && knowledgeFormsAlwaysVisible;
    }

    public static void setKnowledgeFormsAlwaysVisibleEnabled(boolean enabled) {
        ensureLoaded();
        knowledgeFormsAlwaysVisible = enabled;
        save();
    }

    public static boolean isKnowledgeShinyStatesAlwaysSeenEnabled() {
        ensureLoaded();
        return isModEnabled() && knowledgeShinyStatesAlwaysSeen;
    }

    public static void setKnowledgeShinyStatesAlwaysSeenEnabled(boolean enabled) {
        ensureLoaded();
        knowledgeShinyStatesAlwaysSeen = enabled;
        save();
    }

    public static boolean isKnowledgeGendersAlwaysSeenEnabled() {
        ensureLoaded();
        return isModEnabled() && knowledgeGendersAlwaysSeen;
    }

    public static void setKnowledgeGendersAlwaysSeenEnabled(boolean enabled) {
        ensureLoaded();
        knowledgeGendersAlwaysSeen = enabled;
        save();
    }

    public static boolean isKnowledgeAspectsAlwaysSeenEnabled() {
        ensureLoaded();
        return isModEnabled() && knowledgeAspectsAlwaysSeen;
    }

    public static void setKnowledgeAspectsAlwaysSeenEnabled(boolean enabled) {
        ensureLoaded();
        knowledgeAspectsAlwaysSeen = enabled;
        save();
    }

    /** Writes every setting currently held in memory to disk, overwriting the file. */
    public static synchronized void save() {
        Path path = configPath();
        Properties props = new Properties();
        props.setProperty(KEY_POKEDEX_GUI_SCALE, String.format(java.util.Locale.ROOT, "%.1f", pokedexGuiScale));
        props.setProperty(KEY_POKEDEX_OPEN_KEYBIND, String.valueOf(pokedexOpenKeycode));
        props.setProperty(KEY_SHOW_GUI_SCALE_SLIDER, String.valueOf(showGuiScaleSlider));
        props.setProperty(KEY_MOD_ENABLED, String.valueOf(modEnabled));
        props.setProperty(KEY_ROANOKE_SYNC_BUTTON, String.valueOf(roanokeSyncButtonEnabled));
        props.setProperty(KEY_R_SERVER_CAPABILITIES, String.valueOf(rServerCapabilitiesEnabled));
        props.setProperty(KEY_CATCH_INDICATOR_COMPAT, String.valueOf(catchIndicatorCompatEnabled));
        props.setProperty(KEY_UNCAUGHT_ICON, String.valueOf(uncaughtIconEnabled));
        props.setProperty(KEY_KNOWLEDGE_SPECIES, String.valueOf(knowledgeSpeciesAlwaysKnown));
        props.setProperty(KEY_KNOWLEDGE_FORMS, String.valueOf(knowledgeFormsAlwaysVisible));
        props.setProperty(KEY_KNOWLEDGE_SHINY_STATES, String.valueOf(knowledgeShinyStatesAlwaysSeen));
        props.setProperty(KEY_KNOWLEDGE_GENDERS, String.valueOf(knowledgeGendersAlwaysSeen));
        props.setProperty(KEY_KNOWLEDGE_ASPECTS, String.valueOf(knowledgeAspectsAlwaysSeen));
        try {
            Files.createDirectories(path.getParent());
            try (var writer = Files.newBufferedWriter(path, StandardCharsets.UTF_8)) {
                props.store(writer, "R-Cobblemon-Companion client settings");
            }
        } catch (IOException e) {
            RCobblemonCompanionClient.LOGGER.warn("{} Failed to write {}.",
                    RCobblemonCompanionClient.LOG_PREFIX, path, e);
        }
    }
}
