package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.PokedexUiState;
import com.dunaka.rcobblemoncompanion.dex.PokedexGuiScaleHelper;

import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.dunaka.rcobblemoncompanion.client.RoanokeDetection;
import com.dunaka.rcobblemoncompanion.command.RCompanionCommand;
import com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Locale;

/**
 * Item #6: a standalone, draggable "Pokedex GUI Scale" bar, static at the top-middle of the screen,
 * completely separate from Minecraft's own GUI Scale option — only affects the Pokedex GUI. Range
 * 1.0-5.0 in 0.1 steps, defaulting to 5.0 (both the default value AND the slider's upper bound, per
 * spec). Persisted to config/r-cobblemon-companion-client.cfg via RCompanionClientConfig.
 *
 * HOW THE SCALING ACTUALLY WORKS (no widget layout code anywhere else has to change):
 *  - render(): a PoseStack scale transform is pushed at HEAD (scale around the screen center) and
 *    popped at TAIL, so everything PokedexGUI/its widgets already draw comes out bigger/smaller,
 *    unmodified.
 *  - The pushed transform uses rcc$effectiveScale(), NOT the raw configured value. Minecraft's own GUI
 *    Scale option is already baked into every logical coordinate this whole render tree works in, so our
 *    scale would otherwise multiply ON TOP of it (real result = mcGuiScale * ourScale — e.g. 5x5 = 25x,
 *    "horribly big/off screen"). Dividing our configured scale by the player's current mcGuiScale before
 *    pushing it cancels that out, so the configured 1-5 value is the ONLY thing that determines the
 *    Pokedex's final on-screen size, regardless of the player's Minecraft GUI Scale setting. This also
 *    fixes the scrollable list icons and the model-viewer portrait box appearing to not scale/getting
 *    clipped — both draw via GuiGraphics.enableScissor + the same PoseStack we push here, which already
 *    transforms scissor bounds by the current pose; the visible mismatch was purely a symptom of the
 *    double-scaling bug above, not a separate scissor problem.
 *  - Every incoming REAL mouse coordinate (render's mouseX/mouseY, and mouseClicked/mouseDragged/
 *    mouseReleased's) is rewritten via @ModifyVariable into the equivalent "virtual" (unscaled)
 *    coordinate — the exact inverse of that same transform — the instant each method starts. Every
 *    hover/click/hit-test check anywhere else in PokedexGUI or its child widgets keeps using plain
 *    mouseX/mouseY like nothing happened, and it lines up with the scaled visuals correctly.
 *  - The bar itself is drawn AFTER the popPose() (i.e. real, unscaled screen space) so it never
 *    grows/shrinks itself, and its own click/drag detection runs on the untouched real coordinates,
 *    BEFORE the virtual-coordinate rewrite below (this Mixin's `@Inject` handlers are declared earlier
 *    in the file than the `@ModifyVariable` remap methods, and Mixin applies same-priority injectors at
 *    a given point in declaration order). When the bar handles a click/drag/release, it cancels the
 *    callback immediately, so neither the coordinate rewrite nor PokedexGUI's own vanilla handling ever
 *    run for that event at all.
 *
 * NOTE: mouseMoved/mouseScrolled aren't remapped (PokedexGUI doesn't override either itself, so doing
 * this for them would mean fully replacing Screen's default child-dispatch behavior rather than just
 * adjusting two numbers) — hover glow and scroll-wheel targeting may be slightly off from the true
 * cursor position whenever scale != 1.0. Everything actually clickable (buttons, list rows, sort
 * controls, form/gender/shiny toggles, etc.) goes through mouseClicked/mouseDragged/mouseReleased,
 * which ARE fully remapped.
 */
@Mixin(PokedexGUI.class)
public abstract class PokedexGUIScaleMixin {

    // --- bar geometry, always in REAL (unscaled) screen space ---
    private static final int RCC$BAR_WIDTH = 200;
    private static final int RCC$BAR_HEIGHT = 8;
    private static final int RCC$BAR_Y = 16;
    private static final int RCC$BAR_HIT_SLACK = 4; // a little extra grab margin above/below the bar

    // --- "Roanoke Dex Sync" button: below the GUI Scale bar, real (unscaled) screen space, only
    //     visible/clickable while RoanokeDetection.isOnRoanoke() is true ---
    private static final int RCC$SYNC_BTN_WIDTH = 140;
    private static final int RCC$SYNC_BTN_HEIGHT = 14;
    private static final int RCC$SYNC_BTN_Y = RCC$BAR_Y + RCC$BAR_HEIGHT + 6;

    private boolean rcc$draggingBar = false;

    // --- shared with GuiGraphicsScissorScaleMixin: GuiGraphics.enableScissor does NOT respect PoseStack
    //     transforms in 1.21.1 (confirmed via decompile of ScissorStack.push — it converts the raw ints
    //     it's given straight to framebuffer pixels using only the window's own guiScale, completely
    //     bypassing any PoseStack scale/translate active at the time). That's why the scrollable list
    //     icons, dex numbers, model viewer, and entry-section text all get clipped as our scale
    //     increases: the visuals grow via the pushed PoseStack, but their scissor box stays anchored to
    //     the original unscaled coordinates. Fix: expose the currently-active scale (and whether one is
    //     active at all) so the scissor mixin can remap enableScissor's rect through the exact same
    //     forward transform, scoped tightly to PokedexGUI's own render body via these two flags. ---

    private static int rcc$screenWidth() {
        return Minecraft.getInstance().getWindow().getGuiScaledWidth();
    }

    private static int rcc$screenHeight() {
        return Minecraft.getInstance().getWindow().getGuiScaledHeight();
    }

    private static int rcc$barX() {
        return (rcc$screenWidth() - RCC$BAR_WIDTH) / 2;
    }

    private static float rcc$scale() {
        return RCompanionClientConfig.getPokedexGuiScale();
    }

    // rcc$effectiveScale()/rcc$toVirtualX()/rcc$toVirtualY() used to be declared as private methods
    // right here. PokedexGUIMixin (also @Mixin(PokedexGUI.class)) declared its own private copies of
    // the exact same names/signatures — Mixin can't merge two same-named private methods from two
    // different mixin classes onto one target, so it silently dropped one at load time ("Method
    // overwrite conflict... Skipping method"), and whichever copy got dropped was the actual cause
    // of the Pokedex opening with sound but rendering nothing (a bad scale value collapsing
    // everything drawn inside render() to a single point). Delegating each wrapper to
    // PokedexGuiScaleHelper does NOT fix this on its own — it's still two private methods of the
    // same name/signature on the same target, so Mixin would still conflict. The real fix: no
    // wrapper methods at all. Every call site below goes straight to
    // PokedexGuiScaleHelper.effectiveScale()/toVirtualX()/toVirtualY().

    private static float rcc$valueForMouseX(double mouseX) {
        int barX = rcc$barX();
        float fraction = (float) ((mouseX - barX) / (double) RCC$BAR_WIDTH);
        fraction = Math.max(0.0f, Math.min(1.0f, fraction));
        return RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE
                + fraction * (RCompanionClientConfig.MAX_POKEDEX_GUI_SCALE - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE);
    }

    private static boolean rcc$isOverBar(double mouseX, double mouseY) {
        if (!RCompanionClientConfig.isGuiScaleSliderVisible()) {
            return false;
        }
        int barX = rcc$barX();
        return mouseX >= barX && mouseX <= barX + RCC$BAR_WIDTH
                && mouseY >= RCC$BAR_Y - RCC$BAR_HIT_SLACK
                && mouseY <= RCC$BAR_Y + RCC$BAR_HEIGHT + RCC$BAR_HIT_SLACK;
    }

    private static int rcc$roanokeSyncBtnX() {
        return (rcc$screenWidth() - RCC$SYNC_BTN_WIDTH) / 2;
    }

    private static boolean rcc$isOverRoanokeSyncBtn(double mouseX, double mouseY) {
        if (!RoanokeDetection.isOnRoanoke()) {
            return false;
        }
        int x = rcc$roanokeSyncBtnX();
        return mouseX >= x && mouseX <= x + RCC$SYNC_BTN_WIDTH
                && mouseY >= RCC$SYNC_BTN_Y && mouseY <= RCC$SYNC_BTN_Y + RCC$SYNC_BTN_HEIGHT;
    }

    // --- visual scale transform ---

    @Inject(method = "render", at = @At("HEAD"))
    private void rcc$pushScale(GuiGraphics context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        float scale = PokedexGuiScaleHelper.effectiveScale();
        PoseStack pose = context.pose();
        float cx = rcc$screenWidth() / 2.0f;
        float cy = rcc$screenHeight() / 2.0f;
        pose.pushPose();
        pose.translate(cx, cy, 0);
        pose.scale(scale, scale, 1.0f);
        pose.translate(-cx, -cy, 0);
        PokedexUiState.scaling = true;
        PokedexUiState.scale = scale;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void rcc$popScaleAndDrawBar(GuiGraphics context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        context.pose().popPose();
        PokedexUiState.scaling = false;

        if (!RCompanionClientConfig.isGuiScaleSliderVisible()) {
            return;
        }

        int barX = rcc$barX();
        float scale = rcc$scale();
        int screenWidth = rcc$screenWidth();

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        Component label = Component.literal("Pokedex GUI Scale: " + String.format(Locale.ROOT, "%.1f", scale));
        int textWidth = font.width(label);
        context.drawString(font, label, (screenWidth - textWidth) / 2, RCC$BAR_Y - 12, 0xFFFFFF, true);

        context.fill(barX, RCC$BAR_Y, barX + RCC$BAR_WIDTH, RCC$BAR_Y + RCC$BAR_HEIGHT, 0xAA000000);
        context.fill(barX, RCC$BAR_Y, barX + RCC$BAR_WIDTH, RCC$BAR_Y + 1, 0xFFFFFFFF);
        context.fill(barX, RCC$BAR_Y + RCC$BAR_HEIGHT - 1, barX + RCC$BAR_WIDTH, RCC$BAR_Y + RCC$BAR_HEIGHT, 0xFFFFFFFF);

        float fraction = (scale - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE)
                / (RCompanionClientConfig.MAX_POKEDEX_GUI_SCALE - RCompanionClientConfig.MIN_POKEDEX_GUI_SCALE);
        int thumbX = barX + Math.round(fraction * RCC$BAR_WIDTH);
        context.fill(thumbX - 2, RCC$BAR_Y - 2, thumbX + 2, RCC$BAR_Y + RCC$BAR_HEIGHT + 2, 0xFFFFFFFF);

        /**   if (RoanokeDetection.isOnRoanoke()) {
         int btnX = rcc$roanokeSyncBtnX();
         int btnY = RCC$SYNC_BTN_Y;

         // NOTE: render's mouseX/mouseY params have already been rewritten to VIRTUAL (scaled)
         // coordinates by this same mixin's @ModifyVariable remap (applied at HEAD, still in effect
         // for the rest of the method). This button lives in real/unscaled screen space like the bar
         // above it, so we read the actual cursor position independently instead of trusting those
         // params here.
         double realMouseX = Minecraft.getInstance().mouseHandler.xpos() * rcc$screenWidth()
         / Minecraft.getInstance().getWindow().getScreenWidth();
         double realMouseY = Minecraft.getInstance().mouseHandler.ypos() * rcc$screenHeight()
         / Minecraft.getInstance().getWindow().getScreenHeight();
         boolean hovered = rcc$isOverRoanokeSyncBtn(realMouseX, realMouseY);

         context.fill(btnX, btnY, btnX + RCC$SYNC_BTN_WIDTH, btnY + RCC$SYNC_BTN_HEIGHT,
         hovered ? 0xCC303030 : 0xAA000000);
         context.fill(btnX, btnY, btnX + RCC$SYNC_BTN_WIDTH, btnY + 1, 0xFFFFFFFF);
         context.fill(btnX, btnY + RCC$SYNC_BTN_HEIGHT - 1, btnX + RCC$SYNC_BTN_WIDTH, btnY + RCC$SYNC_BTN_HEIGHT, 0xFFFFFFFF);
         context.fill(btnX, btnY, btnX + 1, btnY + RCC$SYNC_BTN_HEIGHT, 0xFFFFFFFF);
         context.fill(btnX + RCC$SYNC_BTN_WIDTH - 1, btnY, btnX + RCC$SYNC_BTN_WIDTH, btnY + RCC$SYNC_BTN_HEIGHT, 0xFFFFFFFF);

         Component btnLabel = Component.literal("Roanoke Dex Sync");
         int btnTextWidth = font.width(btnLabel);
         context.drawString(font, btnLabel, btnX + (RCC$SYNC_BTN_WIDTH - btnTextWidth) / 2, btnY + 3, 0xFFFFFF, true);
         }**/
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int rcc$remapRenderMouseX(int mouseX) {
        return (int) Math.round(PokedexGuiScaleHelper.toVirtualX(mouseX));
    }

    @ModifyVariable(method = "render", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private int rcc$remapRenderMouseY(int mouseY) {
        return (int) Math.round(PokedexGuiScaleHelper.toVirtualY(mouseY));
    }

    // --- bar dragging: real coordinates, runs BEFORE the virtual-coordinate rewrite below (declared
    //     earlier in this file, so Mixin applies it first among same-priority injectors at HEAD),
    //     cancels outright so vanilla/rewrite never see these events at all ---

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void rcc$barMouseClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button == 0 && rcc$isOverBar(mouseX, mouseY)) {
            this.rcc$draggingBar = true;
            RCompanionClientConfig.setPokedexGuiScale(rcc$valueForMouseX(mouseX));
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), cancellable = true, require = 1)
    private void rcc$barMouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY, CallbackInfoReturnable<Boolean> cir) {
        if (this.rcc$draggingBar) {
            RCompanionClientConfig.setPokedexGuiScale(rcc$valueForMouseX(mouseX));
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "mouseReleased", at = @At("HEAD"), cancellable = true, require = 1)
    private void rcc$barMouseReleased(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (this.rcc$draggingBar) {
            this.rcc$draggingBar = false;
            RCompanionClientConfig.save();
            cir.setReturnValue(true);
        }
    }

    /**
     * "Roanoke Dex Sync" button click: closes the GUI (equivalent to one Escape press) and runs the
     * Roanoke /dex import directly, same as clicking [YES] on the "/rcompanion dex sync" chat prompt.
     * Runs in real coordinates, before the virtual-coordinate remap below, same as the bar handlers
     * above (declared earlier in the file, so Mixin applies this first among same-priority HEAD
     * injectors) — and only ever fires while RoanokeDetection.isOnRoanoke() is true (see
     * rcc$isOverRoanokeSyncBtn).
     */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true, require = 1)
    private void rcc$roanokeSyncBtnClicked(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        if (button == 0 && rcc$isOverRoanokeSyncBtn(mouseX, mouseY)) {
            ((net.minecraft.client.gui.screens.Screen) (Object) this).onClose();
            RCompanionCommand.runRoanokeSyncFromButton();
            cir.setReturnValue(true);
        }
    }

    // --- real -> virtual coordinate rewrite for everything else (buttons, list rows, etc.) ---

    @ModifyVariable(method = "mouseClicked", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private double rcc$remapClickX(double mouseX) {
        return PokedexGuiScaleHelper.toVirtualX(mouseX);
    }

    @ModifyVariable(method = "mouseClicked", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private double rcc$remapClickY(double mouseY) {
        return PokedexGuiScaleHelper.toVirtualY(mouseY);
    }

    @ModifyVariable(method = "mouseDragged", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private double rcc$remapDragX(double mouseX) {
        return PokedexGuiScaleHelper.toVirtualX(mouseX);
    }

    @ModifyVariable(method = "mouseDragged", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private double rcc$remapDragY(double mouseY) {
        return PokedexGuiScaleHelper.toVirtualY(mouseY);
    }

    @ModifyVariable(method = "mouseReleased", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private double rcc$remapReleaseX(double mouseX) {
        return PokedexGuiScaleHelper.toVirtualX(mouseX);
    }

    @ModifyVariable(method = "mouseReleased", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private double rcc$remapReleaseY(double mouseY) {
        return PokedexGuiScaleHelper.toVirtualY(mouseY);
    }
}