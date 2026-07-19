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
 * not JSON — this is meant to hold small standalone UI settings (currently just one), not structured
 * data like caught-data.json, so there's no need for Gson/nested objects here.
 *
 * Loaded lazily on first access, cached in memory afterward. setPokedexGuiScale() only updates the
 * in-memory value (so dragging the scale bar is instant, every frame, with no disk I/O); save() is
 * called explicitly (on mouse release) to persist it.
 */
public final class RCompanionClientConfig {

    private static final String FILE_NAME = "r-cobblemon-companion-client.cfg";
    private static final String KEY_POKEDEX_GUI_SCALE = "pokedexGuiScale";
    private static final String KEY_POKEDEX_OPEN_KEYBIND = "pokedexOpenKeybindKey";
    private static final String KEY_SHOW_GUI_SCALE_SLIDER = "showPokedexGuiScaleSlider";

    public static final float MIN_POKEDEX_GUI_SCALE = 1.0f;
    public static final float MAX_POKEDEX_GUI_SCALE = 5.0f;
    // Fresh installs default to 3.0 (previously 5.0 — that old default doubled as the slider's max,
    // so every new player started at the largest possible size).
    private static final float DEFAULT_POKEDEX_GUI_SCALE = 3.0f;
    private static final boolean DEFAULT_SHOW_GUI_SCALE_SLIDER = true;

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

        String rawShowSlider = props.getProperty(KEY_SHOW_GUI_SCALE_SLIDER);
        if (rawShowSlider != null) {
            showGuiScaleSlider = Boolean.parseBoolean(rawShowSlider.trim());
        }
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
        return showGuiScaleSlider;
    }

    /** Updates in memory AND persists immediately — this is a plain checkbox toggle, not a drag bar,
     *  so there's no "in-progress" state to defer saving until. */
    public static void setGuiScaleSliderVisible(boolean visible) {
        ensureLoaded();
        showGuiScaleSlider = visible;
        save();
    }

    /** Writes every setting currently held in memory to disk, overwriting the file. */
    public static synchronized void save() {
        Path path = configPath();
        Properties props = new Properties();
        props.setProperty(KEY_POKEDEX_GUI_SCALE, String.format(java.util.Locale.ROOT, "%.1f", pokedexGuiScale));
        props.setProperty(KEY_POKEDEX_OPEN_KEYBIND, String.valueOf(pokedexOpenKeycode));
        props.setProperty(KEY_SHOW_GUI_SCALE_SLIDER, String.valueOf(showGuiScaleSlider));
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