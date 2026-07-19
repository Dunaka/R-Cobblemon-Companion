package com.dunaka.rcobblemoncompanion.dex;

import com.cobblemon.mod.common.client.render.ModelAssetVariation;
import com.cobblemon.mod.common.client.render.VaryingRenderableResolver;
import com.cobblemon.mod.common.client.render.models.blockbench.repository.VaryingModelRepository;
import com.cobblemon.mod.common.pokemon.Species;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wires our custom "super" / "hyper" render-only aspects (added by PokedexSuperHyperModelMixin)
 * to the actual textures found by SuperHyperTextureRegistry, by appending
 * {@link ModelAssetVariation} entries directly onto the same live list Cobblemon's own resolver
 * ({@link VaryingRenderableResolver}) checks — this is the exact mechanism the base game uses
 * for its own "shiny" variation, we're just adding to it at runtime instead of via a resolver
 * JSON (since which species have Super/Hyper is dynamic, scanned from whatever resource pack is
 * currently loaded — see SuperHyperTextureRegistry).
 *
 * Deliberately lazy: {@link VaryingModelRepository#reload} wipes and rebuilds its whole
 * "variations" map on every resource reload, discarding anything we'd previously appended. Rather
 * than fight reload-listener ordering against Cobblemon's own listener, we just re-check/re-inject
 * on demand right before a species is shown in the Pokedex preview, and drop our "already
 * injected" tracking whenever SuperHyperTextureRegistry rescans (i.e. on every resource reload).
 *
 * Fully defensive: any failure here (unexpected internal shape, species not yet known to the
 * resolver map, etc.) just means that species' preview silently falls back to its normal texture
 * — it must never crash the Pokedex.
 */
public final class SuperHyperResolverInjector {

    // Tracks species (by showdownId) we've already appended variations for, so we don't keep
    // growing the resolver's list every time the preview rebuilds (e.g. on every shiny/gender/
    // form/pose toggle). Cleared on every resource reload via clearInjectedTracking().
    private static final Set<String> injectedSpecies = ConcurrentHashMap.newKeySet();

    private SuperHyperResolverInjector() {
    }

    public static void clearInjectedTracking() {
        injectedSpecies.clear();
    }

    /**
     * Ensures {@code species} has Super/Hyper ModelAssetVariation entries appended to its live
     * Cobblemon resolver, if (and only if) SuperHyperTextureRegistry found textures for it.
     * Safe to call unconditionally and often — it's a no-op after the first successful call per
     * species per resource reload.
     */
    public static void ensureInjected(Species species) {
        if (species == null) {
            return;
        }

        String showdownId = species.showdownId();
        if (showdownId == null || !injectedSpecies.add(showdownId)) {
            // either invalid, or we've already handled this species since the last reload
            return;
        }

        try {
            ResourceLocation superNormal = SuperHyperTextureRegistry.superTexture(showdownId, false);
            ResourceLocation superShiny = SuperHyperTextureRegistry.superTexture(showdownId, true);
            ResourceLocation hyperNormal = SuperHyperTextureRegistry.hyperTexture(showdownId, false);
            ResourceLocation hyperShiny = SuperHyperTextureRegistry.hyperTexture(showdownId, true);

            if (superNormal == null && superShiny == null && hyperNormal == null && hyperShiny == null) {
                // nothing to inject for this species
                return;
            }

            ResourceLocation speciesId = species.getResourceIdentifier();
            if (speciesId == null) {
                return;
            }

            VaryingRenderableResolver resolver = VaryingModelRepository.INSTANCE.getVariations().get(speciesId);
            if (resolver == null) {
                // Cobblemon hasn't got a resolver entry for this species (shouldn't normally
                // happen for a real species) — nothing safe to append to.
                RCobblemonCompanionClient.LOGGER.warn(
                        "{} No Cobblemon resolver found for '{}' — skipping Super/Hyper texture injection.",
                        RCobblemonCompanionClient.LOG_PREFIX, showdownId);
                return;
            }

            // getVariations() returns the resolver's actual live, mutable backing list (confirmed
            // via decompile — no defensive copy is made), and resolution scans it last-to-first,
            // so entries appended here take priority over earlier (e.g. base/shiny) entries.
            List<ModelAssetVariation> variations = resolver.getVariations();

            if (superNormal != null) {
                variations.add(variation(Set.of("super"), superNormal));
            }
            if (superShiny != null) {
                variations.add(variation(Set.of("super", "shiny"), superShiny));
            }
            if (hyperNormal != null) {
                variations.add(variation(Set.of("hyper"), hyperNormal));
            }
            if (hyperShiny != null) {
                variations.add(variation(Set.of("hyper", "shiny"), hyperShiny));
            }

            RCobblemonCompanionClient.LOGGER.debug(
                    "{} Injected Super/Hyper texture variation(s) for '{}'.",
                    RCobblemonCompanionClient.LOG_PREFIX, showdownId);

        } catch (Throwable t) {
            // Never let an unexpected internal shape (e.g. a future Cobblemon update changing
            // this class) crash the Pokedex — the preview just won't show the custom texture.
            RCobblemonCompanionClient.LOGGER.warn(
                    "{} Failed to inject Super/Hyper texture variation for '{}' — falling back to normal texture.",
                    RCobblemonCompanionClient.LOG_PREFIX, showdownId, t);
            // Let it be retried next reload rather than permanently marked "injected" but broken.
            injectedSpecies.remove(showdownId);
        }
    }

    private static ModelAssetVariation variation(Set<String> aspects, ResourceLocation texture) {
        return new ModelAssetVariation(
                aspects,
                null,               // condition
                null,               // poser (fall back to whatever the base variation set)
                null,               // model (fall back likewise)
                state -> texture,   // ModelTextureSupplier — SAM lambda
                null,               // layers
                null                // sprites
        );
    }
}
