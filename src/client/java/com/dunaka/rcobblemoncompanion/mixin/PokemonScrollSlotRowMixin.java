package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.PokedexUiState;

import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexForm;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.api.storage.player.client.ClientPokedexManager;
import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUIConstants;
import com.cobblemon.mod.common.client.gui.pokedex.widgets.EntriesScrollingWidget;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.List;

/**
 * Replaces Cobblemon's Pokedex list display checks with RCC's own caught data.
 *
 * Handles:
 * - showing every Pokemon model in the list
 * - displaying caught/uncaught badges from CaughtDataStore
 * - allowing the player to toggle caught status from the list
 * - adding a gray overlay to uncaught Pokemon icons
 */
@Mixin(EntriesScrollingWidget.PokemonScrollSlotRow.class)
public abstract class PokemonScrollSlotRowMixin {

    @Shadow
    private int getHoveredSlotIndex(int mouseX, int mouseY) {
        throw new AssertionError("Mixin shadow not applied");
    }

    @Shadow
    public abstract List<PokedexEntry> getDexDataList();

    @Shadow
    @Final
    private static ResourceLocation unknownIcon;

    @Shadow
    @Final
    private static ResourceLocation caughtIcon;


    /**
     * Stores the species currently being rendered for the caught badge.
     */
    private String rcc$currentBadgeSpeciesId;


    /**
     * Forces Cobblemon's caught badge rendering path to run for every valid species.
     *
     * Cobblemon normally only renders the badge when its own Pokedex progress marks
     * the entry as caught. This redirects that check so RCC can control the icon instead.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Ljava/util/List;get(I)Ljava/lang/Object;"))
    private Object rcc$forceBadgeVisible(List<?> discoveryLevelList, int index) {
        List<PokedexEntry> list = this.getDexDataList();
        this.rcc$currentBadgeSpeciesId = null;

        if (index >= 0 && index < list.size()) {
            PokedexEntry entry = list.get(index);
            Species species = PokemonSpecies.getByIdentifier(entry.getSpeciesId());

            if (species != null && species.showdownId() != null) {
                this.rcc$currentBadgeSpeciesId = species.showdownId();
                return com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress.CAUGHT;
            }
        }

        return discoveryLevelList.get(index);
    }


    /**
     * Replaces Cobblemon's caught badge texture with RCC's caught or unknown icon.
     */
    @Redirect(method = "render", at = @At(value = "FIELD", target = "Lcom/cobblemon/mod/common/client/gui/pokedex/widgets/EntriesScrollingWidget$PokemonScrollSlotRow;caughtIcon:Lnet/minecraft/resources/ResourceLocation;"))
    private ResourceLocation rcc$pickBadgeIcon() {
        return CaughtDataStore.isCaught(this.rcc$currentBadgeSpeciesId) ? caughtIcon : unknownIcon;
    }


    /**
     * Makes every Pokemon form available for rendering in the list.
     *
     * This prevents Cobblemon's knowledge state from hiding models or showing
     * silhouettes based on its own discovery tracking.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE", target = "Lcom/cobblemon/mod/common/api/storage/player/client/ClientPokedexManager;getEncounteredForms(Lcom/cobblemon/mod/common/api/pokedex/entry/PokedexEntry;)Ljava/util/List;"))
    private List<PokedexForm> rcc$alwaysShowMonInList(ClientPokedexManager manager, PokedexEntry entry) {
        List<PokedexForm> forms = entry.getForms();

        if (forms != null && !forms.isEmpty()) {
            return Collections.singletonList(forms.get(0));
        }

        return manager.getEncounteredForms(entry);
    }


    /**
     * Cycles the caught state of the hovered Pokemon.
     *
     * Triggered by right-click or shift + left-click.
     */
    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void rcc$cycleCatchState(double mouseX, double mouseY, int button, CallbackInfoReturnable<Boolean> cir) {
        boolean trigger = button == 1 || (button == 0 && net.minecraft.client.gui.screens.Screen.hasShiftDown());

        if (!trigger) {
            return;
        }

        int hoverIndex = this.getHoveredSlotIndex((int) mouseX, (int) mouseY);
        List<PokedexEntry> list = this.getDexDataList();

        if (hoverIndex < 0 || hoverIndex >= list.size()) {
            return;
        }

        PokedexEntry entry = list.get(hoverIndex);
        Species species = PokemonSpecies.getByIdentifier(entry.getSpeciesId());

        if (species == null || species.showdownId() == null) {
            return;
        }

        CaughtDataStore.cycleState(species.showdownId());

        cir.setReturnValue(true);
        cir.cancel();
    }
    /**
     * Stores the species currently being rendered for the model tint check.
     */
    private String rcc$currentTintSpeciesId;

    private int rcc$tintX1;
    private int rcc$tintY1;
    private int rcc$tintX2;
    private int rcc$tintY2;


    /**
     * Captures the species currently being rendered so the tint can use RCC caught data.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/cobblemon/mod/common/api/pokemon/PokemonSpecies;getByIdentifier(Lnet/minecraft/resources/ResourceLocation;)Lcom/cobblemon/mod/common/pokemon/Species;"))
    private Species rcc$captureSpeciesForTint(ResourceLocation speciesId) {
        Species species = PokemonSpecies.getByIdentifier(speciesId);
        this.rcc$currentTintSpeciesId = species != null ? species.showdownId() : null;
        return species;
    }


    /**
     * Saves the model render area before Cobblemon enables its scissor box.
     *
     * The saved bounds are used to apply the uncaught overlay after the model renders.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;enableScissor(IIII)V"))
    private void rcc$captureTintBounds(GuiGraphics context, int x1, int y1, int x2, int y2) {
        this.rcc$tintX1 = x1;
        this.rcc$tintY1 = y1;
        this.rcc$tintX2 = x2;
        this.rcc$tintY2 = y2;

        context.enableScissor(x1, y1, x2, y2);
    }


    /**
     * Draws a gray overlay over Pokemon models that are not caught in RCC data.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphics;disableScissor()V"))
    private void rcc$drawUncaughtTint(GuiGraphics context) {
        context.disableScissor();

        if (com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isUncaughtIconEnabled()
                && this.rcc$currentTintSpeciesId != null
                && !CaughtDataStore.isCaught(this.rcc$currentTintSpeciesId)) {

            context.fill(
                    this.rcc$tintX1,
                    this.rcc$tintY1,
                    this.rcc$tintX2,
                    this.rcc$tintY2 + 1,
                    0x80404040
            );
        }
    }

    /**
     * Draws a gold border around whichever slot in this row (if any) matches the Pokedex's
     * currently selected entry (tracked via PokedexUiState, updated by
     * PokedexGUIMixin#setSelectedEntry).
     *
     * Runs once at the very end of PokemonScrollSlotRow#render, after every one of the row's up-to-5
     * slots has drawn its icon/model, so the border is layered on top and never gets painted over.
     *
     * NOTE: slotSpacing/slotSize below mirror EntriesScrollingWidget's own
     * PokedexGUIConstants.SCROLL_SLOT_SPACING / SCROLL_SLOT_SIZE. If PokedexGUIConstants is a Kotlin
     * "object" without @JvmField, the static accessors are PokedexGUIConstants.INSTANCE.getX() as
     * used below; if that fails to compile, swap to the direct static fields instead
     * (PokedexGUIConstants.SCROLL_SLOT_SPACING / SCROLL_SLOT_SIZE).
     */
    @Inject(method = "render", at = @At("RETURN"))
    private void rcc$drawSelectionBorder(
            GuiGraphics context,
            int index,
            int y,
            int x,
            int entryWidth,
            int entryHeight,
            int mouseX,
            int mouseY,
            boolean hovered,
            float tickDelta,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci
    ) {
        List<PokedexEntry> list = this.getDexDataList();
        int slotSpacing = PokedexGUIConstants.SCROLL_SLOT_SPACING;
        int slotSize = PokedexGUIConstants.SCROLL_SLOT_SIZE;

        for (int i = 0; i < list.size(); i++) {
            PokedexEntry entry = list.get(i);
            if (!PokedexUiState.isSelected(entry.getSpeciesId())) {
                continue;
            }

            int startPosX = x + ((slotSpacing + slotSize) * i);
            int startPosY = y + slotSpacing + 1;
            int x2 = startPosX + slotSize;
            int y2 = startPosY + slotSize;
            int gold = 0xFFFFD700;

            context.fill(startPosX, startPosY, x2, startPosY + 1, gold);
            context.fill(startPosX, y2 - 1, x2, y2, gold);
            context.fill(startPosX, startPosY, startPosX + 1, y2, gold);
            context.fill(x2 - 1, startPosY, x2, y2, gold);
        }
    }
}