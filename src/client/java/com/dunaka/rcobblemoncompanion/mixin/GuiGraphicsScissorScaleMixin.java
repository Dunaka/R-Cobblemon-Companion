package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.PokedexUiState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Companion fix to PokedexGUIScaleMixin's PoseStack-based scaling.
 *
 * GuiGraphics.enableScissor does NOT respect PoseStack transforms in 1.21.1 — it pushes the raw ints
 * it's given straight onto the scissor stack, which converts them to framebuffer pixels using only the
 * window's own guiScale, completely bypassing any PoseStack scale/translate active at the time it's
 * called. Every scrollable list row (Pokemon icon, caught icon, dex number, etc), the model viewer's
 * portrait box, and the entry-section text box all clip themselves through this exact call, using the
 * ORIGINAL unscaled widget coordinates — so as our Pokedex GUI Scale slider increases, the scaled-up
 * visuals overflow a scissor box that never grew to match, and get cut off at its edges.
 *
 * Fix: while PokedexGUIScaleMixin's render() has an active scale pushed, remap every
 * enableScissor(x1,y1,x2,y2) call through the exact same forward transform used to draw
 * everything else (scale around the screen center), so the scissor box grows/shrinks together with the
 * content it's clipping. Scoped tightly to PokedexGUI's own render body by the shared state, so every
 * other screen's scissor calls in the game are completely unaffected.
 */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsScissorScaleMixin {

    private static float rcc$centerX() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth() / 2.0f;
    }

    private static float rcc$centerY() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight() / 2.0f;
    }

    @ModifyVariable(method = "enableScissor", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int rcc$remapScissorX1(int x1) {
        if (!PokedexUiState.scaling) {
            return x1;
        }
        float cx = rcc$centerX();
        return Math.round(cx + (x1 - cx) * PokedexUiState.scale);
    }

    @ModifyVariable(method = "enableScissor", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private int rcc$remapScissorY1(int y1) {
        if (!PokedexUiState.scaling) {
            return y1;
        }
        float cy = rcc$centerY();
        return Math.round(cy + (y1 - cy) * PokedexUiState.scale);
    }

    @ModifyVariable(method = "enableScissor", at = @At("HEAD"), ordinal = 2, argsOnly = true)
    private int rcc$remapScissorX2(int x2) {
        if (!PokedexUiState.scaling) {
            return x2;
        }
        float cx = rcc$centerX();
        return Math.round(cx + (x2 - cx) * PokedexUiState.scale);
    }

    @ModifyVariable(method = "enableScissor", at = @At("HEAD"), ordinal = 3, argsOnly = true)
    private int rcc$remapScissorY2(int y2) {
        if (!PokedexUiState.scaling) {
            return y2;
        }
        float cy = rcc$centerY();
        return Math.round(cy + (y2 - cy) * PokedexUiState.scale);
    }
}