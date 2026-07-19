package com.dunaka.rcobblemoncompanion.dex;

import java.util.HashSet;
import java.util.Set;

/**
 * Tracks the current Pokedex-only preview mode: Regular, Shiny, Super Shiny, or Hyper Shiny.
 *
 * This is purely client-side display state — it never touches real Pokemon data, server data,
 * stored Pokemon, or textures directly. The active mode is converted into temporary
 * RenderablePokemon aspects (via {@link #applyToAspects}) by PokedexSuperHyperModelMixin and
 * PokedexButtonMixin.
 */
public final class SuperHyperState {

    private static Mode mode = Mode.REGULAR;

    private SuperHyperState() {
    }

    public enum Mode {
        REGULAR,
        SHINY,
        SUPER,
        HYPER
    }

    /**
     * Applies the current preview mode to a base aspect set without mutating it: strips any
     * previous shiny/super/hyper preview aspect, then adds the ones for the current mode. Super and
     * Hyper are themselves shiny variants (per the *_shiny_super.png / *_shiny_hyper.png texture
     * naming), so both also add the "shiny" aspect alongside their own.
     */
    public static Set<String> applyToAspects(Set<String> baseAspects) {
        Set<String> aspects = new HashSet<>(baseAspects);
        aspects.remove("shiny");
        aspects.remove("super");
        aspects.remove("hyper");

        switch (mode) {
            case SHINY -> aspects.add("shiny");
            case SUPER -> {
                aspects.add("shiny");
                aspects.add("super");
            }
            case HYPER -> {
                aspects.add("shiny");
                aspects.add("hyper");
            }
            case REGULAR -> {
                // no extra render aspect
            }
        }

        return aspects;
    }

    public static Mode getMode() {
        return mode;
    }

    public static boolean isRegular() {
        return mode == Mode.REGULAR;
    }

    public static boolean isShiny() {
        return mode == Mode.SHINY;
    }

    public static boolean isSuper() {
        return mode == Mode.SUPER;
    }

    public static boolean isHyper() {
        return mode == Mode.HYPER;
    }

    /** Sets the mode directly. Used by the four static shiny-form buttons (mutually exclusive). */
    public static void setMode(Mode newMode) {
        mode = newMode != null ? newMode : Mode.REGULAR;
    }

    /** Resets the preview back to Cobblemon's default rendering. */
    public static void reset() {
        mode = Mode.REGULAR;
    }
}
