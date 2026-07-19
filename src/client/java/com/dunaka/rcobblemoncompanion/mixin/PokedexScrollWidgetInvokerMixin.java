package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.client.gui.pokedex.widgets.EntriesScrollingWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Exposes AbstractSelectionList's protected getEntry(int) on EntriesScrollingWidget for
 * PokedexGUIMixin's WASD navigation.
 *
 * NOTE: an @Invoker for the "scroll this entry into view" method was removed here. Neither the
 * Yarn name (ensureVisible) nor the Mojmap name (centerScrollOn) resolved against Cobblemon's
 * EntriesScrollingWidget on this build — both caused a hard mixin-apply crash at class-load time.
 * If you want auto-scroll-to-selection back, the real method needs to be confirmed from a
 * decompile of EntriesScrollingWidget before re-adding it.
 */
@Mixin(EntriesScrollingWidget.class)
public interface PokedexScrollWidgetInvokerMixin {

    @Invoker("getEntry")
    EntriesScrollingWidget.PokemonScrollSlotRow rcc$invokeGetEntry(int index);
}