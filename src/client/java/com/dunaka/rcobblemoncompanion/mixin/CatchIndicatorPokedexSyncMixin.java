package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.compat.PokedexSyncManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Cancels CatchIndicator's own pokedex sync by default, since it pulls from Roanoke's buggy
 * server-side pokedex data. Only lets it through when PokedexSyncManager.isManualSync() is true,
 * i.e. the user explicitly triggered it via /rcompanion dex sync cobbledex.
 *
 * Confirmed target signature via decompile: public static void onPokedexSync(Object clientPokedexManagerOrData)
 *
 * @Pseudo + a String target (targets = "...") instead of value = PokedexRefreshManager.class is what
 * actually makes this optional: PokedexRefreshManager exists at compile time (it's in /libs), but if a
 * player doesn't have CatchIndicator installed, the class won't exist on the RUNTIME classpath at all.
 * A class-literal @Mixin target still tries to hard-resolve the class regardless of @Pseudo; only the
 * string-based targets form lets Mixin skip applying this mixin gracefully instead of erroring.
 * (Also note: @Mixin itself has no "required" element — that only exists at the mixin-CONFIG level in
 * the .mixins.json, not per-mixin, which is what caused the original compile error.)
 */
@Pseudo
@Mixin(targets = "com.levelscraft7.catchindicator.client.PokedexRefreshManager", remap = false)
public class CatchIndicatorPokedexSyncMixin {

	@Inject(method = "onPokedexSync(Ljava/lang/Object;)V", at = @At("HEAD"), cancellable = true)
	private static void rcc$cancelUnlessManual(Object clientPokedexManagerOrData, CallbackInfo ci) {
		if (!PokedexSyncManager.isManualSync()) {
			ci.cancel();
		}
	}
}