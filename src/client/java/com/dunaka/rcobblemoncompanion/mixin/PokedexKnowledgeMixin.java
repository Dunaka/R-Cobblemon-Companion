package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.api.pokedex.AbstractPokedexManager;
import com.cobblemon.mod.common.api.pokedex.PokedexEntryProgress;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexEntry;
import com.cobblemon.mod.common.api.pokedex.entry.PokedexForm;
import com.cobblemon.mod.common.api.pokemon.PokemonSpecies;
import com.cobblemon.mod.common.pokemon.FormData;
import com.cobblemon.mod.common.pokemon.Gender;
import com.cobblemon.mod.common.pokemon.Species;

import net.minecraft.resources.ResourceLocation;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.HashSet;
import java.util.List;
import java.util.Set;


/**
 * Removes Cobblemon Pokedex discovery restrictions.
 *
 * Makes all Pokemon information available:
 *
 * - species information
 * - names
 * - models
 * - forms
 * - shiny states
 * - genders
 * - aspects
 * - detailed viewer data
 *
 * Does not change actual caught storage.
 */
@Mixin(AbstractPokedexManager.class)
public abstract class PokedexKnowledgeMixin {


    /**
     * Makes every species fully known.
     */
    @Inject(
            method = "getKnowledgeForSpecies",
            at = @At("HEAD"),
            cancellable = true
    )
    private void rcc$alwaysKnowSpecies(
            ResourceLocation speciesId,
            CallbackInfoReturnable<PokedexEntryProgress> cir
    ) {
        if (!RCompanionClientConfig.isKnowledgeSpeciesAlwaysKnownEnabled()) {
            return;
        }

        cir.setReturnValue(PokedexEntryProgress.CAUGHT);
    }


    /**
     * Makes all forms available to the detailed model viewer.
     */
    @Inject(
            method = "getEncounteredForms",
            at = @At("HEAD"),
            cancellable = true
    )
    private void rcc$allFormsVisible(
            PokedexEntry entry,
            CallbackInfoReturnable<List<PokedexForm>> cir
    ) {
        if (!RCompanionClientConfig.isKnowledgeFormsAlwaysVisibleEnabled()) {
            return;
        }

        cir.setReturnValue(entry.getForms());
    }


    /**
     * Makes normal and shiny variants available.
     */
    @Inject(
            method = "getSeenShinyStates",
            at = @At("HEAD"),
            cancellable = true
    )
    private void rcc$allShinyStatesSeen(
            PokedexEntry entry,
            PokedexForm form,
            CallbackInfoReturnable<Set<String>> cir
    ) {
        if (!RCompanionClientConfig.isKnowledgeShinyStatesAlwaysSeenEnabled()) {
            return;
        }

        Set<String> states = new HashSet<>();

        states.add("NORMAL");
        states.add("SHINY");

        cir.setReturnValue(states);
    }


    /**
     * Makes all valid genders available.
     */
    @Inject(
            method = "getSeenGenders",
            at = @At("HEAD"),
            cancellable = true
    )
    private void rcc$allGendersSeen(
            PokedexEntry entry,
            PokedexForm form,
            CallbackInfoReturnable<Set<Gender>> cir
    ) {
        if (!RCompanionClientConfig.isKnowledgeGendersAlwaysSeenEnabled()) {
            return;
        }

        Set<Gender> genders = new HashSet<>();

        Species species =
                PokemonSpecies.getByIdentifier(entry.getSpeciesId());

        if (species == null) {
            cir.setReturnValue(genders);
            return;
        }


        FormData formData =
                species.getForms()
                        .stream()
                        .filter(f ->
                                f.getName()
                                        .equalsIgnoreCase(form.getDisplayForm()))
                        .findFirst()
                        .orElse(species.getStandardForm());


        float ratio = formData.getMaleRatio();


        if (ratio < 0) {
            cir.setReturnValue(genders);
            return;
        }


        if (ratio == 1.0f) {
            genders.add(Gender.MALE);
            cir.setReturnValue(genders);
            return;
        }


        if (ratio == 0.0f) {
            genders.add(Gender.FEMALE);
            cir.setReturnValue(genders);
            return;
        }


        genders.add(Gender.MALE);
        genders.add(Gender.FEMALE);

        cir.setReturnValue(genders);
    }


    /**
     * Makes every aspect and cosmetic variation available.
     */
    @Inject(
            method = "getSeenAspects",
            at = @At("HEAD"),
            cancellable = true
    )
    private void rcc$allAspectsSeen(
            PokedexEntry entry,
            CallbackInfoReturnable<Set<String>> cir
    ) {
        if (!RCompanionClientConfig.isKnowledgeAspectsAlwaysSeenEnabled()) {
            return;
        }

        Set<String> aspects = new HashSet<>();

        Species species =
                PokemonSpecies.getByIdentifier(entry.getSpeciesId());


        if (species == null) {
            cir.setReturnValue(aspects);
            return;
        }


        for (FormData form : species.getForms()) {
            aspects.addAll(form.getAspects());
        }


        /*
         * RCC render-only model variants.
         *
         * These are not Pokemon data.
         * They only allow the Pokedex viewer to pass
         * these aspects into Cobblemon's normal renderer.
         *
         * The actual toggle is controlled by:
         *
         * SuperHyperState
         */
        aspects.add("super");
        aspects.add("hyper");


        cir.setReturnValue(aspects);
    }
}