package com.dunaka.rcobblemoncompanion.client;

import com.dunaka.rcobblemoncompanion.command.RCompanionCommand;
import com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;

/**
 * Standalone keybind (default K) that opens the default Pokedex (PokedexType.RED), the same
 * end result as "/rcompanion dex open" with no type argument — just without having to type it.
 *
 * Registered as a genuine vanilla KeyMapping via KeyBindingHelper, so it shows up (and is
 * remappable) in Controls > Key Binds like any other keybind, and vanilla handles persisting
 * whatever key the player rebinds it to in options.txt automatically. The actual "open" action
 * goes through RCompanionCommand.openDefaultPokedexFromKeybind(), which reuses the same
 * tick-deferred scheduling the command itself uses — see that class's doc comment on
 * scheduleDeferredOpen() for why a plain immediate Minecraft#setScreen() call here would be
 * unreliable. A keypress isn't raced by a chat-screen close the way a typed command is, but going
 * through the same deferred path costs nothing (2 ticks, imperceptible) and keeps both entry
 * points behaving identically.
 */
public final class PokedexOpenKeyHandler {

    private static KeyMapping openPokedexKey;

    private PokedexOpenKeyHandler() {
    }

    public static void init() {
        openPokedexKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.r-cobblemon-companion.open_pokedex",
                RCompanionClientConfig.getPokedexOpenKeycode(),
                "category.r-cobblemon-companion.general"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openPokedexKey.consumeClick()) {
                if (client.player != null) {
                    RCompanionCommand.openDefaultPokedexFromKeybind();
                }
            }
        });
    }
}