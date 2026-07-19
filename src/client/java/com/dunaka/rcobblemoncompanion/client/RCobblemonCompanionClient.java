package com.dunaka.rcobblemoncompanion.client;

import com.dunaka.rcobblemoncompanion.command.RCompanionCommand;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorCompat;
import com.dunaka.rcobblemoncompanion.dex.RoanokeDexTickHandler;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class RCobblemonCompanionClient implements ClientModInitializer {

	public static final String LOG_PREFIX = "[R-Cobblemon-Companion]";
	public static final Logger LOGGER = LoggerFactory.getLogger("r-cobblemon-companion");

	@Override
	public void onInitializeClient() {
		if (CatchIndicatorCompat.IS_LOADED) {
			LOGGER.info("{} CatchIndicator detected — integration enabled.", LOG_PREFIX);
		} else {
			LOGGER.info("{} CatchIndicator not found — running without caught/uncaught tracking.", LOG_PREFIX);
		}

		RoanokeDetection.init();
		WorldContext.init();
		RoanokeDexTickHandler.init();
		com.dunaka.rcobblemoncompanion.dex.SuperHyperTextureRegistry.init();
		RCompanionCommand.init();
		PokedexOpenKeyHandler.init();

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> RCompanionCommand.register(dispatcher));
	}
}