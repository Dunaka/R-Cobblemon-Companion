package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI;
import com.cobblemon.mod.common.client.pokedex.PokedexType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * PokedexGUI's own constructor is private, and its Companion object (which almost certainly holds the
 * real public open()-style factory Cobblemon itself uses to launch the screen) isn't in the decompile
 * we were given — Kotlin compiles a companion object to its own separate .class file, which wasn't
 * included. Rather than guess at a Companion API we can't see, this uses Mixin's @Invoker to call the
 * private constructor directly instead. The constructor's parameter types ARE visible in the decompiled
 * source (confirmed): PokedexGUI(PokedexType type, ResourceLocation initSpecies, BlockPos blockPos),
 * with initSpecies/blockPos both @Nullable — so passing null for both (no initial species, no block
 * context) is a valid, intended call. This is a standard Mixin pattern for reaching a private
 * constructor from outside its class.
 *
 * PokedexType's own enum constant names weren't visible anywhere in what we decompiled either, so
 * rather than guess a name, RCompanionCommand just uses PokedexType.values()[0] — any constant works
 * here since "type" only affects which texture set frames the GUI (getTexturePath()), not what data
 * it shows.
 */
@Mixin(PokedexGUI.class)
public interface PokedexGUIAccessor {

    @Invoker("<init>")
    static PokedexGUI rcc$create(PokedexType type, ResourceLocation initSpecies, BlockPos blockPos) {
        throw new AssertionError("Mixin invoker not applied");
    }

    /**
     * Re-runs PokedexGUI's own private updatePokemonCounts() (same method rcc$realCounts in
     * PokedexGUIMixin redirects into) on demand, so the "X / Y caught" display in the top-right
     * updates immediately when CaughtDataStore changes — e.g. from PokedexButtonMixin's caught-status
     * toggle — instead of only refreshing the next time the Pokedex GUI is reopened.
     */
    @Invoker("updatePokemonCounts")
    void rcc$invokeUpdatePokemonCounts();
}