package com.dunaka.rcobblemoncompanion.client.gui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Deliberately dumb, zero-Cobblemon-dependency screen used purely to isolate whether
 * "/rcompanion dex open"'s render-thread scheduling itself is the problem, independent of
 * anything PokedexGUI or its mixins do.
 *
 * If THIS also renders nothing when opened via the command, the bug is in how the command opens
 * screens in general (timing/thread of the Minecraft#execute call, Fabric client command
 * dispatch context, etc.) — not in PokedexGUI or any of our mixins on it, and we should stop
 * looking there entirely.
 *
 * If this DOES render fine, the bug is specific to PokedexGUI (most likely one of our own mixins
 * on it doing something render-breaking only in the command's call path), and duplicating the
 * real Pokedex screen from scratch is worth doing, building outward from this as the skeleton.
 */
public class RccTestScreen extends Screen {

    // TEMPORARY DIAGNOSTIC: no mixin needed since this is our own class — proves directly and
    // unambiguously whether render() is ever actually invoked once mc.screen is confirmed to be
    // this instance. Printed once per ~20 calls so it doesn't spam if it IS running every frame.
    private static int rcc$DEBUG_renderCallCount = 0;

    public RccTestScreen() {
        super(Component.literal("RCC Test Screen"));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        rcc$DEBUG_renderCallCount++;
        if (rcc$DEBUG_renderCallCount % 20 == 1) {
            net.minecraft.client.Minecraft.getInstance().player.sendSystemMessage(
                    Component.literal("[RCC DEBUG] RccTestScreen#render() called (count="
                            + rcc$DEBUG_renderCallCount + "), width=" + width + " height=" + height));
        }

        // Deliberately NOT calling super.render() / renderBackground() — we want to see ONLY
        // what we draw here, with nothing else able to mask or explain it.
        int x = (width - 200) / 2;
        int y = (height - 100) / 2;

        // Solid, impossible-to-miss magenta block plus a white border, so partial transparency
        // or a wrong blend state would still be obviously visible as SOMETHING on screen.
        graphics.fill(x, y, x + 200, y + 100, 0xFFFF00FF);
        graphics.fill(x, y, x + 200, y + 2, 0xFFFFFFFF);
        graphics.fill(x, y + 98, x + 200, y + 100, 0xFFFFFFFF);
        graphics.fill(x, y, x + 2, y + 100, 0xFFFFFFFF);
        graphics.fill(x + 198, y, x + 200, y + 100, 0xFFFFFFFF);

        graphics.drawCenteredString(this.font, "RCC TEST SCREEN — IF YOU SEE THIS, SCREENS WORK", width / 2, y + 45, 0xFFFFFF);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}