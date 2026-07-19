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
 * Drives the Roanoke "/dex" import on the client tick — no packet listeners, no screen-title
 * matching. Everything is detected from the live AbstractContainerMenu:
 *   - AWAITING_MENU: waits for any non-inventory container to open (containerId != 0) and clicks
 *     the chorus fruit slot.
 *   - AWAITING_DEX: after a cooldown, whatever's open now is treated as the dex grid — no title
 *     check needed (a previous version required an exact "Your Pokedex" title match here and got
 *     stuck forever because it apparently never matched).
 *   - PAGING: parses the current page, clicks Next Page, repeats.
 *   - CLOSING: sends the two closeContainer() calls Roanoke's GUI needs to fully exit.
 *
 * This class used to depend on RoanokeDexScreenMixin to catch open-screen packets by exact title
 * text ("Pokedex" / "Your Pokedex"). That was fragile — if the real title didn't match byte-for-byte
 * (formatting, spacing, etc.) the mixin's fallback branch would silently call finish() the instant
 * the screen opened, aborting the whole import with no clicks and no error. Removing the title
 * dependency entirely removes that failure mode; the mixin has been deleted since nothing sets
 * expectedContainerId anymore except this class.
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
            com.dunaka.rcobblemoncompanion.data.CaughtDataStore.abortFreshSync();
            RoanokeDexImportState.finish();
            return;
        }
        if (RoanokeDexImportState.tickCooldown()) {
            return;
        }

        AbstractContainerMenu menu = mc.player.containerMenu;

        switch (stage) {
            case AWAITING_MENU -> {
                if (menu == null || menu.containerId == 0) {
                    return; // still looking at plain inventory — no server GUI open yet
                }
                RoanokeDexImportState.setExpectedContainerId(menu.containerId);
                if (menu.slots.size() <= RoanokeDexImporter.CHORUS_FRUIT_SLOT
                        || menu.getSlot(RoanokeDexImporter.CHORUS_FRUIT_SLOT).getItem().isEmpty()) {
                    // Screen object exists but its contents haven't arrived yet — wait and recheck.
                    RoanokeDexImportState.startCooldown();
                    return;
                }
                RoanokeDexImporter.clickSlot(menu.containerId, menu.getStateId(), RoanokeDexImporter.CHORUS_FRUIT_SLOT);
                RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.AWAITING_DEX);
                RoanokeDexImportState.startCooldown();
            }
            case AWAITING_DEX -> {
                if (menu == null) {
                    return; // nothing open yet, keep waiting
                }
                RoanokeDexImportState.setExpectedContainerId(menu.containerId);
                if (!RoanokeDexImporter.hasPokemonModelItem(readItems(menu))) {
                    int streak = RoanokeDexImportState.bumpNotReadyStreak();
                    if (streak % RoanokeDexImportState.getNotReadyRetryThreshold() == 0) {
                        int retryNumber = streak / RoanokeDexImportState.getNotReadyRetryThreshold();
                        if (retryNumber > RoanokeDexImportState.getNotReadyMaxRetries()) {
                            RCobblemonCompanionClient.LOGGER.warn("{} Roanoke dex import: gave up waiting for the dex grid to appear after {} retries.",
                                    RCobblemonCompanionClient.LOG_PREFIX, retryNumber - 1);
                            com.dunaka.rcobblemoncompanion.data.CaughtDataStore.abortFreshSync();
                            RoanokeDexImportState.finish();
                            return;
                        }
                        // First chorus-fruit click likely got dropped/rejected by the server — resend it.
                        RCobblemonCompanionClient.LOGGER.info("{} Roanoke dex import: dex grid hasn't appeared yet, retrying chorus fruit click ({}/{}).",
                                RCobblemonCompanionClient.LOG_PREFIX, retryNumber, RoanokeDexImportState.getNotReadyMaxRetries());
                        RoanokeDexImporter.clickSlot(menu.containerId, menu.getStateId(), RoanokeDexImporter.CHORUS_FRUIT_SLOT);
                    }
                    RoanokeDexImportState.startCooldown();
                    return;
                }
                RoanokeDexImportState.resetNotReadyStreak();
                RoanokeDexImportState.setStage(RoanokeDexImportState.Stage.PAGING);
                parseAndAdvance(menu);
            }
            case PAGING -> {
                if (menu == null || menu.containerId != RoanokeDexImportState.getExpectedContainerId()) {
                    RCobblemonCompanionClient.LOGGER.warn("{} Roanoke dex import: expected container closed/changed mid-paging, aborting.",
                            RCobblemonCompanionClient.LOG_PREFIX);
                    com.dunaka.rcobblemoncompanion.data.CaughtDataStore.abortFreshSync();
                    RoanokeDexImportState.finish();
                    return;
                }
                if (!RoanokeDexImporter.hasPokemonModelItem(readItems(menu))) {
                    // Next-page click sent, but the new page's contents haven't landed yet — wait.
                    RoanokeDexImportState.startCooldown();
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
            // All pages parsed — commit the brand-new file now, before the close sequence starts.
            com.dunaka.rcobblemoncompanion.data.CaughtDataStore.commitFreshSync(true);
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