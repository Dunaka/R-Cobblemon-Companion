package com.dunaka.rcobblemoncompanion.dex;

import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.client.gui.pokedex.widgets.EntriesScrollingWidget;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * Small pieces of transient Pokedex-GUI state shared between mixins.
 *
 * These are plain static holders rather than fields on the mixins themselves, because Mixin requires
 * every non-shadow/non-injected method added to a mixin class to be private — a package-visible
 * helper method would get merged straight into the target's real bytecode. Static + volatile (no
 * further locking) is fine throughout: only one Pokedex GUI is ever open/alive at a time, and every
 * reader/writer here runs on the render thread.
 */
public final class PokedexUiState {

    private PokedexUiState() {
    }

    /** Whether the Pokedex GUI is currently being scaled, and by how much (used by the scale mixins). */
    public static volatile boolean scaling = false;
    public static volatile float scale = 1.0F;

    // --- Entry order -------------------------------------------------------------------------------
    // The exact filtered + sorted PokedexEntry list currently on screen, in display order. Captured by
    // PokedexScrollListMixin whenever the list is rebuilt (search, dex/region filter, sort), and read
    // by PokedexGUIMixin's arrow-key/WASD navigation handler.

    private static volatile List<PokedexEntry> orderedEntries = Collections.emptyList();

    public static void setOrderedEntries(Collection<PokedexEntry> filteredPokedex) {
        orderedEntries = new ArrayList<>(filteredPokedex);
    }

    public static List<PokedexEntry> getOrderedEntries() {
        return orderedEntries;
    }

    // --- Selected entry ------------------------------------------------------------------------------
    // The speciesId of whichever PokedexEntry is currently selected (click or WASD navigation), so
    // EntriesScrollingWidget's row renderer (via PokemonScrollSlotRowMixin) can draw a selection
    // border around the matching slot. Updated by PokedexGUIMixin whenever setSelectedEntry(...) runs.

    private static volatile ResourceLocation selectedSpeciesId = null;

    public static void setSelectedEntry(PokedexEntry entry) {
        selectedSpeciesId = entry != null ? entry.getSpeciesId() : null;
    }

    public static boolean isSelected(ResourceLocation speciesId) {
        return selectedSpeciesId != null && selectedSpeciesId.equals(speciesId);
    }

    // --- Active scroll widget ------------------------------------------------------------------------
    // Reference to the currently-alive EntriesScrollingWidget, captured by PokedexScrollListMixin
    // whenever the list is rebuilt, so PokedexGUIMixin's WASD navigation handler can ask it to scroll
    // a newly-selected row into view via PokedexScrollWidgetInvokerMixin#rcc$invokeEnsureVisible.

    private static volatile EntriesScrollingWidget scrollWidget = null;

    public static void setScrollWidget(EntriesScrollingWidget instance) {
        scrollWidget = instance;
    }

    public static EntriesScrollingWidget getScrollWidget() {
        return scrollWidget;
    }
}
