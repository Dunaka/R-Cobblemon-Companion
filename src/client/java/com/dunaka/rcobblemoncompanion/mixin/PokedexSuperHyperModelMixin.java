package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.client.gui.pokedex.widgets.PokemonInfoWidget;
import com.cobblemon.mod.common.pokemon.RenderablePokemon;
import com.dunaka.rcobblemoncompanion.dex.SuperHyperResolverInjector;
import com.dunaka.rcobblemoncompanion.dex.SuperHyperState;
import com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Adds render-only Super/Hyper aspects to the Pokemon shown inside the Cobblemon Pokedex model
 * viewer. This only touches the temporary RenderablePokemon that PokemonInfoWidget builds for the
 * preview — it never modifies real Pokemon data, party/world/stored Pokemon, or anything networked.
 *
 * Hooked on updateAspects() rather than setDexEntry(): per the decompiled source, updateAspects()
 * is the single place renderablePokemon actually gets rebuilt — it's called from setDexEntry, but
 * also directly from the shiny/gender toggles and switchForm/switchPose. Hooking setDexEntry alone
 * would mean toggling shiny/gender/form/pose while in Super/Hyper mode silently rebuilds
 * renderablePokemon without our aspect and drops back to normal.
 *
 * (Note: an earlier version of this mixin tried to @ModifyArg the RenderablePokemon constructor
 * call directly, but Kotlin's default-argument bridge constructor has a different descriptor than
 * expected, so Mixin found zero matching call sites. Hooking the TAIL of updateAspects() and
 * shadowing the field instead sidesteps that.)
 */
@Mixin(PokemonInfoWidget.class)
public abstract class PokedexSuperHyperModelMixin {

    @Shadow
    private RenderablePokemon renderablePokemon;

    @Inject(method = "updateAspects", at = @At("TAIL"))
    private void rcc$injectDisplayVariants(CallbackInfo ci) {
        RenderablePokemon current = this.renderablePokemon;
        if (current == null) {
            return;
        }

        SuperHyperResolverInjector.ensureInjected(current.getSpecies());

        String speciesId = current.getSpecies().showdownId();
        SuperHyperState.Mode activeMode = SuperHyperState.getMode();

        boolean missingTexture = (activeMode == SuperHyperState.Mode.SUPER && !SuperHyperTextureRegistry.hasSuper(speciesId))
                || (activeMode == SuperHyperState.Mode.HYPER && !SuperHyperTextureRegistry.hasHyper(speciesId));

        if (missingTexture) {
            SuperHyperState.reset();
        }

        this.renderablePokemon = new RenderablePokemon(
                current.getSpecies(),
                SuperHyperState.applyToAspects(current.getAspects()),
                current.getHeldItem()
        );
    }
}
