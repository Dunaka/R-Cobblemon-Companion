package com.dunaka.rcobblemoncompanion.mixin;

import com.dunaka.rcobblemoncompanion.dex.RoanokeDexImportState;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Only responsible for catching the Roanoke "/dex" screen transitions by title:
 *   - "Pokedex" (initial menu) -> AWAITING_MENU
 *   - "Your Pokedex" (the actual grid) -> PAGING
 *
 * All clicking/parsing/pagination logic lives in RoanokeDexTickHandler, which reads the live
 * container menu directly on a cooldown instead of depending on a specific packet type — this
 * mixin just tells it which container id to watch and when the screen has changed.
 */
@Mixin(ClientPacketListener.class)
public class RoanokeDexScreenMixin {

    @Inject(method = "handleOpenScreen", at = @At("TAIL"))
    private void rcc$onOpenScreen(ClientboundOpenScreenPacket packet, CallbackInfo ci) {
        if (RoanokeDexImportState.getStage() == RoanokeDexImportState.Stage.NONE) {
            return;
        }

        String title = packet.getTitle().getString();
        if ("Pokedex".equals(title)) {
            RoanokeDexImportState.setExpectedContainerId(packet.getContainerId());
            RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.AWAITING_MENU);
        } else if ("Your Pokedex".equals(title)) {
            RoanokeDexImportState.setExpectedContainerId(packet.getContainerId());
            RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.PAGING);
        } else {
            // Something unrelated opened while we were mid-import — bail rather than misparse it.
            RoanokeDexImportState.finish();
        }
    }
}