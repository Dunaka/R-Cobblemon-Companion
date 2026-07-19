package com.dunaka.rcobblemoncompanion.dex;

import com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig;
import net.minecraft.client.Minecraft;

/**
 * Single source of truth for the Pokedex GUI's custom scale math.
 *
 * This used to be declared independently (as private methods with identical names/signatures) in
 * BOTH PokedexGUIMixin and PokedexGUIScaleMixin, since they both target PokedexGUI. Mixin cannot
 * merge two private methods with the same name/signature from different mixin classes into one
 * target — when that happens it logs a "Method overwrite conflict... Skipping method" warning and
 * silently drops one of the two copies. Whichever one got skipped meant callers of that dropped
 * copy were, at best, relying on undefined behavior, and at worst calling into a
 * half-initialized/wrong version — which was the actual cause of the Pokedex GUI opening (sound
 * plays, mc.screen is confirmed a PokedexGUI instance) but rendering nothing: PokedexGUIScaleMixin's
 * render()-HEAD injector pushes `pose.scale(effectiveScale(), effectiveScale(), 1.0f)`, and if that
 * scale value was ever wrong (e.g. 0), everything drawn before the matching TAIL pop collapses to a
 * single point — invisible, even though the screen is genuinely open.
 *
 * Being a plain static utility class (not a @Mixin), there's nothing for Mixin to merge here, so
 * both mixins calling into this instead of declaring their own copies guarantees they always agree
 * on the exact same scale/coordinate math, with zero risk of a repeat "skipped method" conflict.
 */
public final class PokedexGuiScaleHelper {

    private PokedexGuiScaleHelper() {
    }

    private static int screenWidth() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int screenHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    /**
     * Minecraft's own GUI Scale option is already baked into every logical pixel coordinate the
     * vanilla render code (and Cobblemon's) works in. Our own PoseStack scale would otherwise
     * multiply ON TOP of that (real result = mcGuiScale * ourScale). Dividing our configured 1-5
     * value by the player's current mcGuiScale before applying it cancels that out, so the
     * configured value is the ONLY thing that determines the Pokedex's final on-screen size,
     * regardless of the player's Minecraft GUI Scale setting.
     */
    public static float effectiveScale() {
        double mcScale = Minecraft.getInstance().getWindow().getGuiScale();
        if (mcScale <= 0.0) {
            mcScale = 1.0;
        }
        float configuredScale = RCompanionClientConfig.getPokedexGuiScale();
        return (float) (configuredScale / mcScale);
    }

    /** Converts a REAL (hardware) screen X into the "virtual" (unscaled) coordinate PokedexGUI's own content/widgets are laid out in — the exact inverse of the scale-around-center transform pushed at PokedexGUI#render()'s HEAD. */
    public static double toVirtualX(double realX) {
        float scale = effectiveScale();
        double cx = screenWidth() / 2.0;
        return cx + (realX - cx) / scale;
    }

    /** Same as {@link #toVirtualX(double)}, for Y. */
    public static double toVirtualY(double realY) {
        float scale = effectiveScale();
        double cy = screenHeight() / 2.0;
        return cy + (realY - cy) / scale;
    }
}
