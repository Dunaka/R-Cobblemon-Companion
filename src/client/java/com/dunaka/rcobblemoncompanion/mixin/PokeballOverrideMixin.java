package com.dunaka.rcobblemoncompanion.mixin;

import com.cobblemon.mod.common.pokemon.Pokemon;
import com.dunaka.rcobblemoncompanion.data.CaughtDataStore;
import com.levelscraft7.catchindicator.client.CatchIndicatorClientConfig;
import com.levelscraft7.catchindicator.client.DiscoveryStatus;
import com.levelscraft7.catchindicator.client.PokemonNameplateSuffixHelper;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Replaces CatchIndicator's name decoration decision entirely.
 *
 * Both the pokeball icon AND the caught/seen/unknown name-masking are now driven exclusively
 * by our caught-data.json through CaughtDataStore:
 *   - unknown (not caught, not seen): name masked to "???", prefixed with our own uncaught icon
 *   - seen only: real name shown, prefixed with our own uncaught icon
 *   - caught: pokeball icon + real name (unchanged from CatchIndicator's own default)
 *
 * CatchIndicator's own discovery cache/status enum (the `status` param) is ignored — we only
 * take `baseName`/`pokemon` from the original call and decide everything ourselves.
 *
 * Per the decompiled original decorateName(...) (confirmed from the shipped CatchIndicator jar),
 * PokemonNameplateSuffixHelper.appendGenderSuffix(...) is actually a misnomer — despite the name,
 * it appends ALL of CatchIndicator's configured nameplate suffixes (shiny glyph, alpha/boss/special
 * label, size label, AND gender symbol), not just gender. The original method calls it on every
 * branch, including the masked "???" case, so a shiny/gendered mon still shows those suffixes even
 * before it's been caught or seen. We replicate that exactly here instead of dropping it, which our
 * previous version of this redirect was doing.
 */
@Pseudo
@Mixin(targets = "com.levelscraft7.catchindicator.client.PokemonNameRefreshScheduler", remap = false)
public class PokeballOverrideMixin {

    // Our own "not caught yet" icon. Rather than defining a whole separate font resource of our
    // own, this provider is added at assets/catchindicator/font/default.json (in OUR mod's
    // resources) — Minecraft merges font provider lists ADDITIVELY across every resource
    // pack/mod that defines a font at the same location, rather than one replacing the other.
    // So this merges straight into CatchIndicator's own "catchindicator:font/default" font
    // alongside their existing pokeball/shiny providers (untouched), and we can just reuse
    // CatchIndicatorClientConfig.getIconFont() directly below — the exact same font reference
    // their own (known-working) pokeball icon already uses, instead of trusting a brand new
    // font resource location of our own to be wired up correctly.
    private static final char RCC$UNCAUGHT_GLYPH = '\ue100';

    @Redirect(
            method = "refreshEntity(Lnet/minecraft/world/entity/Entity;)V",
            at = @At(
                    value = "INVOKE",
                    target =
                            "Lcom/levelscraft7/catchindicator/client/PokemonNameRefreshScheduler;" +
                                    "decorateName(" +
                                    "Lnet/minecraft/network/chat/Component;" +
                                    "Lcom/levelscraft7/catchindicator/client/DiscoveryStatus;" +
                                    "Lcom/cobblemon/mod/common/pokemon/Pokemon;" +
                                    ")" +
                                    "Lnet/minecraft/network/chat/Component;"
            )
    )
    private static Component rcc$replaceCatchIcon(
            Component baseName,
            DiscoveryStatus status,
            Pokemon pokemon
    ) {
        if (pokemon == null || pokemon.getSpecies() == null || !CaughtDataStore.isLoaded()) {
            return baseName;
        }

        String speciesId = pokemon.getSpecies().showdownId();

        // Since this @Redirect replaces the ENTIRE call to CatchIndicator's own decorateName(...),
        // its original "mask the name for anything not yet seen" logic never runs at all — we were
        // always falling through to the real baseName for every case except "caught", which is why
        // names were showing for pokemon that should still be "???". We now drive all three states
        // ourselves off CaughtDataStore (our real caught-data.json), the same single source of
        // truth the pokeball icon below already uses.
        boolean caught = CaughtDataStore.isCaught(speciesId);
        boolean seen = caught || CaughtDataStore.isSeen(speciesId);

        if (caught) {
            Component nameWithSuffix = PokemonNameplateSuffixHelper.appendGenderSuffix(baseName, pokemon);
            return Component.empty()
                    .append(rcc$caughtIcon())
                    .append(Component.literal(" "))
                    .append(nameWithSuffix);
        }

        if (seen) {
            Component nameWithSuffix = PokemonNameplateSuffixHelper.appendGenderSuffix(baseName, pokemon);
            return Component.empty()
                    .append(rcc$uncaughtIcon())
                    .append(Component.literal(" "))
                    .append(nameWithSuffix);
        }

        Component maskedWithSuffix = PokemonNameplateSuffixHelper.appendGenderSuffix(rcc$maskedName(), pokemon);
        return Component.empty()
                .append(rcc$uncaughtIcon())
                .append(Component.literal(" "))
                .append(maskedWithSuffix);
    }

    private static Component rcc$caughtIcon() {
        return Component.literal("\uA000")
                .withStyle(style ->
                        style.withFont(CatchIndicatorClientConfig.getIconFont())
                                .withColor(16777215)
                );
    }

    private static Component rcc$uncaughtIcon() {
        return Component.literal(String.valueOf(RCC$UNCAUGHT_GLYPH))
                .withStyle(style ->
                        style.withFont(CatchIndicatorClientConfig.getIconFont())
                                .withColor(16777215)
                );
    }

    private static Component rcc$maskedName() {
        return Component.literal("???");
    }
}