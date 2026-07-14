package com.dunaka.rcobblemoncompanion.compat;

import net.fabricmc.loader.api.FabricLoader;

public final class CatchIndicatorCompat {

    public static final boolean IS_LOADED = FabricLoader.getInstance().isModLoaded("catchindicator");

    private CatchIndicatorCompat() {
    }
}