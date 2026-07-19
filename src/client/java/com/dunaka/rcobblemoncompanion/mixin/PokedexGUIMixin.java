package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.PokedexUiState;

import com.cobblemon.mod.common.api.pokedex.CaughtCount;
import com.cobblemon.mod.common.api.pokedex.Dexes;
import com.cobblemon.mod.common.api.pokedex.PokedexValueCalculator;
import com.cobblemon.mod.common.api.pokedex.SeenCount;
import com.cobblemon.mod.common.api.pokedex.def.PokedexDef;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexForm;
import com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import com.dunaka.rcobblemoncompanion.client.RoanokeDetection;
import net.minecraft.resources.ResourceLocation;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Fixes three separate problems on the main Pokedex GUI (species list + top bar), all stemming from
 * the same root cause as everywhere else in this mod: Cobblemon gates real game data behind
 * per-player "have you encountered/caught this" knowledge, which we don't want.
 */
@Mixin(PokedexGUI.class)
public abstract class PokedexGUIMixin {

    private static final List<PokedexForm> RCC$DEFAULT_FORM = Collections.singletonList(new PokedexForm());

    private static List<PokedexForm> rcc$formsFromSpeciesData(ResourceLocation speciesId) {
        Species species = PokemonSpecies.getByIdentifier(speciesId);
        if (species == null || species.getForms().isEmpty()) {
            return RCC$DEFAULT_FORM;
        }

        List<PokedexForm> synthetic = new ArrayList<>();

        for (com.cobblemon.mod.common.pokemon.FormData formData : species.getForms()) {
            PokedexForm pf = new PokedexForm();
            pf.setDisplayForm(formData.getName());
            synthetic.add(pf);
        }

        return synthetic;
    }

    @Redirect(method = "setSelectedEntry", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/storage/player/client/ClientPokedexManager;getEncounteredForms(Lcom/cobblemon/mod/common/api/pokedex/entry/PokedexEntry;)Ljava/util/List;"))
    private List<PokedexForm> rcc$alwaysHaveAFormToSelect(ClientPokedexManager manager, PokedexEntry entry) {
        List<PokedexForm> real = manager.getEncounteredForms(entry);

        if (!real.isEmpty()) {
            return real;
        }

        List<PokedexForm> forms = entry.getForms();

        if (forms != null && !forms.isEmpty()) {
            return forms;
        }

        return rcc$formsFromSpeciesData(entry.getSpeciesId());
    }

    @Redirect(method = "canSelectTab",
            at = @At(value = "INVOKE",
                    target = "Ljava/util/List;contains(Ljava/lang/Object;)Z"))
    private boolean rcc$alwaysEncounteredForTabSelection(List<?> encounteredForms, Object selectedForm) {
        return true;
    }

    @Redirect(method = {"render", "updateTabInfoElement"}, at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/storage/player/client/ClientPokedexManager;getCaughtForms(Lcom/cobblemon/mod/common/api/pokedex/entry/PokedexEntry;)Ljava/util/List;"))
    private List<PokedexForm> rcc$alwaysCaughtForDataDisplay(ClientPokedexManager manager, PokedexEntry entry) {
        List<PokedexForm> real = manager.getCaughtForms(entry);

        if (!real.isEmpty()) {
            return real;
        }

        List<PokedexForm> forms = entry.getForms();

        if (forms != null && !forms.isEmpty()) {
            return forms;
        }

        return rcc$formsFromSpeciesData(entry.getSpeciesId());
    }
    @Redirect(method = "updatePokemonCounts", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/storage/player/client/ClientPokedexManager;getDexCalculatedValue(Lnet/minecraft/resources/ResourceLocation;Lcom/cobblemon/mod/common/api/pokedex/PokedexValueCalculator;)Ljava/lang/Object;"))
    private Object rcc$realCounts(ClientPokedexManager manager, ResourceLocation dexPath, PokedexValueCalculator<?> calculator) {
        PokedexDef def = Dexes.INSTANCE.getDexEntryMap().get(dexPath);
        List<PokedexEntry> entries = def != null ? def.getEntries() : null;

        if (entries == null) {
            return manager.getDexCalculatedValue(dexPath, calculator);
        }

        if (calculator == SeenCount.INSTANCE) {
            return entries.size();
        }

        if (calculator == CaughtCount.INSTANCE) {
            int count = 0;

            for (PokedexEntry entry : entries) {
                Species species = PokemonSpecies.getByIdentifier(entry.getSpeciesId());
                String speciesId = species != null ? species.showdownId() : null;

                if (speciesId != null && CaughtDataStore.isCaught(speciesId)) {
                    count++;
                }
            }

            return count;
        }

        return manager.getDexCalculatedValue(dexPath, calculator);
    }

    @Shadow
    private PokedexEntry selectedEntry;

    @Shadow
    public abstract void setSelectedEntry(PokedexEntry newSelectedEntry);

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void rcc$arrowKeyNavigation(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        int delta;

        switch (keyCode) {
            case GLFW.GLFW_KEY_A:
                delta = -1;
                break;

            case GLFW.GLFW_KEY_D:
                delta = 1;
                break;

            case GLFW.GLFW_KEY_W:
                delta = -5;
                break;

            case GLFW.GLFW_KEY_S:
                delta = 5;
                break;

            default:
                return;
        }

        List<PokedexEntry> ordered =
                com.dunaka.rcobblemoncompanion.dex.PokedexUiState.getOrderedEntries();

        if (ordered.isEmpty()) {
            cir.setReturnValue(true);
            return;
        }

        int currentIndex = ordered.indexOf(this.selectedEntry);

        if (currentIndex < 0) {
            currentIndex = 0;
        }

        int newIndex = currentIndex + delta;

        if (newIndex < 0) {
            newIndex = 0;
        } else if (newIndex >= ordered.size()) {
            newIndex = ordered.size() - 1;
        }

        this.setSelectedEntry(ordered.get(newIndex));
        cir.setReturnValue(true);

        // NOTE: this previously also tried to auto-scroll the list to follow the selection via an
        // @Invoker onto AbstractSelectionList's "ensure this entry is visible" method. Both the Yarn
        // name (ensureVisible) and the Mojmap name (centerScrollOn) failed to resolve against
        // Cobblemon's EntriesScrollingWidget on this build, which is a hard mixin-apply crash at
        // class-load time — a try/catch here cannot protect against that, since the method never
        // gets generated in the first place. Dropped until the real target method is confirmed from
        // a decompile of EntriesScrollingWidget. Selection still works correctly via setSelectedEntry
        // above; the list just won't auto-scroll to keep the newly selected row in view.
    }
    /**
     * Keeps PokedexUiState (read by PokemonScrollSlotRowMixin to draw the gold
     * selection border) in sync with every path that changes the selected entry — WASD navigation,
     * clicking a slot directly, or anything else that calls setSelectedEntry(...).
     */
    @Inject(method = "setSelectedEntry", at = @At("HEAD"))
    private void rcc$trackSelectedEntry(PokedexEntry newSelectedEntry, CallbackInfo ci) {
        com.dunaka.rcobblemoncompanion.dex.PokedexUiState.setSelectedEntry(newSelectedEntry);
    }

    // --- Roanoke /dex sync button: animated pokeball, center-top of the GUI ---

    private static final net.minecraft.resources.ResourceLocation RCC$SYNC_BUTTON_TEXTURE =
            com.cobblemon.mod.common.util.MiscUtilsKt.cobblemonResource(
                    "textures/gui/pokedex/pokedex_screen_poke_ball.png"
            );

    private static final int RCC$SYNC_FRAME_COUNT = 16;
    private static final int RCC$SYNC_FRAME_SIZE = 50;
    private static final int RCC$SYNC_TOP_MARGIN = 105;
    private static final int RCC$SYNC_TICKS_PER_FRAME = 3;
    private static final int RCC$SYNC_PURPLE = 0x80A020F0;

    private int rcc$syncAnimTicks = 0;

    // rcc$syncButtonX()/Y() and RCC$SYNC_FRAME_SIZE are all in "virtual" (unscaled) coordinates —
    // the same space PokedexGUI's own panel/widgets are laid out in — NOT real screen pixels. They
    // get carried through rcc$pushVirtualSpace()'s transform below, same as everything else Cobblemon
    // draws, so the button's position AND size grow/shrink together with the custom Pokedex GUI scale
    // slider exactly like the rest of the panel does.
    private int rcc$syncButtonX() {
        int screenWidth = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth();
        return (screenWidth / 2) - (RCC$SYNC_FRAME_SIZE / 2);
    }

    private int rcc$syncButtonY() {
        return RCC$SYNC_TOP_MARGIN;
    }

    /**
     * The real, unscaled hardware cursor position — read directly from the mouse handler rather than
     * trusting render()/mouseClicked()'s own mouseX/mouseY parameters, since whether those have
     * already been rewritten to "virtual" coordinates by PokedexGUIScaleMixin's @ModifyVariable by
     * the time THIS mixin's callbacks run depends on Mixin's cross-class ordering, which neither
     * mixin controls.
     */
    private static double rcc$realMouseX() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc.mouseHandler.xpos() * mc.getWindow().getGuiScaledWidth() / mc.getWindow().getScreenWidth();
    }

    private static double rcc$realMouseY() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        return mc.mouseHandler.ypos() * mc.getWindow().getGuiScaledHeight() / mc.getWindow().getScreenHeight();
    }

    // rcc$effectiveScale()/rcc$toVirtualX()/rcc$toVirtualY() used to be declared as private methods
    // right here. PokedexGUIScaleMixin (also @Mixin(PokedexGUI.class)) declared its own private
    // copies of the exact same names/signatures — Mixin can't merge two same-named private methods
    // from two different mixin classes onto one target, so it silently dropped one at load time
    // ("Method overwrite conflict... Skipping method"), and whichever copy got dropped was the
    // actual cause of the Pokedex opening with sound but rendering nothing. Every call site below
    // now goes straight to PokedexGuiScaleHelper instead.

    /**
     * Converts a REAL (hardware) screen coordinate into the "virtual" (unscaled) coordinate space
     * PokedexGUI's own content/widgets are laid out in — the exact inverse of the scale-around-center
     * transform PokedexGUIScaleMixin pushes around the whole of PokedexGUI#render(). Used so this
     * button's hit box (defined in virtual coordinates, same as its rendering) can be compared
     * against the cursor correctly at any Pokedex GUI scale.
     */
    private boolean rcc$isOverSyncButton() {
        if (!RoanokeDetection.isOnRoanoke()
                || !com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRoanokeSyncButtonEnabled()) {
            return false;
        }

        double virtualMouseX = com.dunaka.rcobblemoncompanion.dex.PokedexGuiScaleHelper.toVirtualX(rcc$realMouseX());
        double virtualMouseY = com.dunaka.rcobblemoncompanion.dex.PokedexGuiScaleHelper.toVirtualY(rcc$realMouseY());

        int x = rcc$syncButtonX();
        int y = rcc$syncButtonY();

        return virtualMouseX >= x
                && virtualMouseX <= x + RCC$SYNC_FRAME_SIZE
                && virtualMouseY >= y
                && virtualMouseY <= y + RCC$SYNC_FRAME_SIZE;
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void rcc$renderSyncButton(
            net.minecraft.client.gui.GuiGraphics graphics,
            int mouseX,
            int mouseY,
            float partialTick,
            CallbackInfo ci
    ) {
        if (!RoanokeDetection.isOnRoanoke()
                || !com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRoanokeSyncButtonEnabled()) {
            return;
        }

        rcc$syncAnimTicks++;

        int frame = (rcc$syncAnimTicks / RCC$SYNC_TICKS_PER_FRAME) % RCC$SYNC_FRAME_COUNT;

        int x = rcc$syncButtonX();
        int y = rcc$syncButtonY();

        // NOTE: the incoming mouseX/mouseY params are NOT used for hover/highlight below (see
        // rcc$realMouseX/Y's doc) — only rcc$isOverSyncButton()'s own independent read of the real
        // cursor position is trusted here.
        boolean hovered = rcc$isOverSyncButton();

        int vOffset = frame * RCC$SYNC_FRAME_SIZE;
        int fullTextureHeight = RCC$SYNC_FRAME_SIZE * RCC$SYNC_FRAME_COUNT;

        // Reset to identity first (cancels out whatever ambient pose state exists when this TAIL
        // injector runs, regardless of whether PokedexGUIScaleMixin's own transform has been popped
        // yet — that ordering between two separate Mixin classes isn't guaranteed either way), then
        // reapply PokedexGUIScaleMixin's exact scale-around-center transform ourselves. This makes the
        // button draw at its virtual (x, y, RCC$SYNC_FRAME_SIZE) position/size scaled and positioned
        // exactly like the rest of the Pokedex panel, deterministically, regardless of injection order.
        int screenWidth = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledWidth();
        int screenHeight = net.minecraft.client.Minecraft.getInstance().getWindow().getGuiScaledHeight();
        float scale = com.dunaka.rcobblemoncompanion.dex.PokedexGuiScaleHelper.effectiveScale();
        float cx = screenWidth / 2.0F;
        float cy = screenHeight / 2.0F;

        graphics.pose().pushPose();
        graphics.pose().last().pose().identity();
        graphics.pose().last().normal().identity();
        graphics.pose().translate(cx, cy, 0);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.pose().translate(-cx, -cy, 0);

        // Defensive: explicitly neutralize BOTH the shader color AND the blend function before
        // drawing anything. Cobblemon's own widget hover effects (e.g. the built-in dex/filter
        // buttons brightening on hover) don't just tint via setShaderColor — some use an
        // additive/"glow" blend function (glBlendFunc) for their hover highlight. That's separate
        // GPU state from shader color, isn't wrapped in try/finally, and isn't reset just by us
        // setting shaderColor back to (1,1,1,1). If it leaks, our button (always drawing LAST,
        // at TAIL of render()) would visibly inherit that OTHER widget's highlight blend mode even
        // though our own `hovered` is correctly false for it — which matches what you're seeing.
        // Forcing both back to a known-good baseline here every frame is the "clear the cache"
        // this button needs, since it's redrawn every single frame like an animation.
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);

        graphics.blit(
                RCC$SYNC_BUTTON_TEXTURE,
                x,
                y,
                0,
                vOffset,
                RCC$SYNC_FRAME_SIZE,
                RCC$SYNC_FRAME_SIZE,
                RCC$SYNC_FRAME_SIZE,
                fullTextureHeight
        );

        if (hovered) {
            // Re-draws the same frame brightened instead of filling a plain rectangle behind it —
            // blit respects the texture's own alpha, so only the pokeball's actual (circular) opaque
            // pixels get brightened and the fully-transparent corners stay untouched, instead of the
            // previous flat highlight showing through as a square.
            com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.6F, 1.6F, 1.6F, 1.0F);
            graphics.blit(
                    RCC$SYNC_BUTTON_TEXTURE,
                    x,
                    y,
                    0,
                    vOffset,
                    RCC$SYNC_FRAME_SIZE,
                    RCC$SYNC_FRAME_SIZE,
                    RCC$SYNC_FRAME_SIZE,
                    fullTextureHeight
            );
            com.mojang.blaze3d.systems.RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        }

        // "Sync" label, scaled down to ~2/3 of the button's width so it sits inside the pokeball
        // icon instead of overflowing it.
        net.minecraft.client.gui.Font font = net.minecraft.client.Minecraft.getInstance().font;
        String label = "Sync";
        int rawTextWidth = font.width(label);
        float targetWidth = RCC$SYNC_FRAME_SIZE * (2.0F / 3.0F);
        float textScale = rawTextWidth > 0 ? targetWidth / rawTextWidth : 1.0F;

        float centerX = x + RCC$SYNC_FRAME_SIZE / 2.0F;
        float centerY = y + RCC$SYNC_FRAME_SIZE / 2.0F;

        graphics.pose().pushPose();
        graphics.pose().translate(
                centerX - (rawTextWidth * textScale) / 2.0F,
                centerY - (font.lineHeight * textScale) / 2.0F,
                0
        );
        graphics.pose().scale(textScale, textScale, 1.0F);
        graphics.drawString(font, label, 0, 0, 0xFFFFFF, true);
        graphics.pose().popPose();

        graphics.pose().popPose();

        if (hovered) {
            com.cobblemon.mod.common.client.gui.pokedex.PokedexTooltipKt.renderTooltip(
                    graphics,
                    com.cobblemon.mod.common.api.text.TextKt.bold(
                            com.cobblemon.mod.common.api.text.TextKt.text(
                                    "Click to sync with Roanoke's /dex!"
                            )
                    ),
                    (int) Math.round(rcc$realMouseX()),
                    (int) Math.round(rcc$realMouseY()),
                    partialTick,
                    10
            );
        }
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void rcc$syncButtonClicked(
            double mouseX,
            double mouseY,
            int button,
            CallbackInfoReturnable<Boolean> cir
    ) {
        if (button != 0 || !rcc$isOverSyncButton()) {
            return;
        }

        // Go through the screen's own onClose() (equivalent to pressing Escape) rather than yanking
        // the screen reference directly via setScreen(null) — PokedexGUI/its parent Screen may run
        // its own teardown in onClose() (releasing widgets, notifying Cobblemon the dex closed, etc.),
        // and skipping that was leaving the GUI in a state where the Roanoke import's chest-GUI
        // detection never got a clean start. "this" here is the PokedexGUI instance itself (mixin
        // merges into the target class), so cast to Screen to reach the inherited method.
        ((net.minecraft.client.gui.screens.Screen) (Object) this).onClose();
        com.dunaka.rcobblemoncompanion.command.RCompanionCommand.runRoanokeSyncFromButton();

        cir.setReturnValue(true);
    }
}