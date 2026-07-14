package com.dunaka.rcobblemoncompanion.dex;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Drives the Roanoke "/dex" import on the client tick instead of relying on packet types or exact
 * screen titles.
 *
 * Why: the previous version waited for RoanokeDexScreenMixin to see an open-screen packet titled
 * exactly "Your Pokedex" before leaving AWAITING_DEX. That never fired reliably (likely the server
 * reuses the same container and just pushes new content, or the title text doesn't match exactly),
 * which is why the importer got stuck in AWAITING_DEX forever. Now: once the click cooldown after
 * the chorus-fruit click elapses, whatever container is currently open is simply treated as the dex
 * grid — no title check needed. The screen-open mixin is still useful for catching the *first*
 * "Pokedex" menu, but nothing after that depends on it.
 */
public final class RoanokeDexTickHandler {

    private RoanokeDexTickHandler() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(RoanokeDexTickHandler::onTick);
    }

    private static void onTick(Minecraft mc) {
        RoanokeDexImportState.Stage stage = RoanokeDexImportState.getStage();
        if (stage == RoanokeDexImportState.Stage.NONE) {
            return;
        }
        if (mc.player == null || mc.getConnection() == null) {
            RoanokeDexImportState.finish();
            return;
        }
        if (RoanokeDexImportState.tickCooldown()) {
            return;
        }

        AbstractContainerMenu menu = mc.player.containerMenu;

        switch (stage) {
            case AWAITING_MENU -> {
                if (menu == null || menu.containerId != RoanokeDexImportState.getExpectedContainerId()) {
                    return; // still waiting for RoanokeDexScreenMixin to catch the "Pokedex" screen opening
                }
                RoanokeDexImporter.clickSlot(menu.containerId, menu.getStateId(), RoanokeDexImporter.CHORUS_FRUIT_SLOT);
                RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.AWAITING_DEX);
                RoanokeDexImportState.startCooldown();
            }
            case AWAITING_DEX -> {
                if (menu == null) {
                    return; // nothing open yet, keep waiting
                }
                // No title check here on purpose (see class doc) — whatever's open now, after the
                // cooldown, is the dex grid, whether it's a reused container or a freshly opened one.
                RoanokeDexImportState.setExpectedContainerId(menu.containerId);
                RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.PAGING);
                parseAndAdvance(menu);
            }
            case PAGING -> {
                if (menu == null || menu.containerId != RoanokeDexImportState.getExpectedContainerId()) {
                    RCobblemonCompanionClient.LOGGER.warn("{} Roanoke dex import: expected container closed/changed mid-paging, aborting.",
                            RCobblemonCompanionClient.LOG_PREFIX);
                    RoanokeDexImportState.finish();
                    return;
                }
                parseAndAdvance(menu);
            }
            case CLOSING -> {
                if (RoanokeDexImportState.needsAnotherClose()) {
                    mc.player.closeContainer();
                    RoanokeDexImportState.startCooldown();
                } else {
                    RCobblemonCompanionClient.LOGGER.info("{} Roanoke dex import finished.", RCobblemonCompanionClient.LOG_PREFIX);
                    RoanokeDexImportState.finish();
                }
            }
            default -> { }
        }
    }

    /** Parses the current page, then either clicks Next Page or (if it's the last page) starts closing out. */
    private static void parseAndAdvance(AbstractContainerMenu menu) {
        String signature = RoanokeDexImporter.parsePage(readItems(menu));

        if (RoanokeDexImportState.isSamePageAsLast(signature) || RoanokeDexImportState.exceededMaxPages()) {
            RoanokeDexImportState.beginClosing();
            RoanokeDexImportState.startCooldown();
            return;
        }
        RoanokeDexImportState.recordPageSignature(signature);

        RoanokeDexImporter.clickSlot(menu.containerId, menu.getStateId(), RoanokeDexImporter.NEXT_PAGE_SLOT);
        RoanokeDexImportState.startCooldown();
    }

    private static List<ItemStack> readItems(AbstractContainerMenu menu) {
        List<ItemStack> items = new ArrayList<>(menu.slots.size());
        for (Slot slot : menu.slots) {
            items.add(slot.getItem());
        }
        return items;
    }
}