package com.dunaka.rcobblemoncompanion.command;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.client.RoanokeDetection;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorBridge;
import com.dunaka.rcobblemoncompanion.compat.CatchIndicatorCompat;
import com.dunaka.rcobblemoncompanion.compat.PokedexSyncManager;
import com.dunaka.rcobblemoncompanion.dex.RoanokeDexImporter;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Root of all /rcompanion commands. Every future command lives under here; every future
 * dex-related command lives under /rcompanion dex specifically, per the naming convention
 * we're keeping so the (future) GUI's buttons can just invoke these same command strings.
 *
 * Public command surface is intentionally just:
 *   /rcompanion dex sync   - smart entry point: prompts if on Roanoke, else syncs cobbledex directly
 *
 * There's no separate "roanoke" or "cobbledex" subcommand a player can type directly — the only way
 * to trigger a Roanoke /dex import right now is by clicking [YES] on the live prompt. The Yes/No
 * buttons run a hidden resolution form of this same command
 * (/rcompanion dex sync <token> yes|no) carrying a one-time token tied to that specific prompt, so
 * they're never meant to be typed by hand.
 */
public final class RCompanionCommand {

    private static final MutableComponent PREFIX = Component.literal("[R Cobblemon Companion] ").withStyle(ChatFormatting.GOLD);

    // Matches the hidden resolution command the Yes/No buttons send, e.g. "rcompanion dex sync 7 yes".
    // Anything the player sends that does NOT match this (any other command, including re-running the
    // base sync command) invalidates whatever prompt is currently pending.
    private static final Pattern RESOLUTION_COMMAND = Pattern.compile("^rcompanion dex sync \\d+ (yes|no)$");

    private RCompanionCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(
                ClientCommandManager.literal("rcompanion")
                        .then(ClientCommandManager.literal("dex")
                                .then(ClientCommandManager.literal("sync")
                                        .executes(ctx -> runSync(ctx.getSource()))
                                        .then(ClientCommandManager.argument("token", LongArgumentType.longArg())
                                                .then(ClientCommandManager.literal("yes")
                                                        .executes(ctx -> resolvePrompt(ctx.getSource(),
                                                                LongArgumentType.getLong(ctx, "token"), true)))
                                                .then(ClientCommandManager.literal("no")
                                                        .executes(ctx -> resolvePrompt(ctx.getSource(),
                                                                LongArgumentType.getLong(ctx, "token"), false)))
                                        )
                                )
                        )
        );

        // Invalidate any pending Roanoke prompt the moment the player sends ANY command other than the
        // exact resolution form the Yes/No buttons use — covers "used another command" (this mod's or
        // anyone else's), and re-running the base sync command also falls into this bucket.
        ClientSendMessageEvents.COMMAND.register(command -> {
            if (!RESOLUTION_COMMAND.matcher(command).matches()) {
                PromptState.invalidate();
            }
        });
    }

    private static int runSync(FabricClientCommandSource source) {
        // A fresh sync always supersedes whatever prompt (if any) was pending before.
        PromptState.invalidate();

        if (RoanokeDetection.isOnRoanoke()) {
            promptRoanokeChoice(source);
        } else {
            runCobbledexSync(source);
        }
        return 1;
    }

    private static int resolvePrompt(FabricClientCommandSource source, long token, boolean wantsRoanoke) {
        if (!PromptState.consume(token)) {
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("That sync prompt has expired — run ").withStyle(ChatFormatting.GRAY))
                    .append(Component.literal("/rcompanion dex sync").withStyle(ChatFormatting.AQUA))
                    .append(Component.literal(" again.").withStyle(ChatFormatting.GRAY)));
            return 0;
        }

        return wantsRoanoke ? runRoanokeSync(source) : runCobbledexSync(source);
    }

    private static void promptRoanokeChoice(FabricClientCommandSource source) {
        long token = PromptState.newToken();

        MutableComponent roanoke = Component.literal("Roanoke").withStyle(ChatFormatting.LIGHT_PURPLE, ChatFormatting.BOLD);

        MutableComponent message = Component.literal("You're playing on ").withStyle(ChatFormatting.GRAY)
                .append(roanoke)
                .append(Component.literal("! Would you like to sync with Roanoke's ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("/dex").withStyle(ChatFormatting.AQUA))
                .append(Component.literal(" instead of the buggy Cobbledex sync? ").withStyle(ChatFormatting.GRAY));

        MutableComponent yes = Component.literal("[YES]").withStyle(style -> style
                .withColor(ChatFormatting.GREEN)
                .withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rcompanion dex sync " + token + " yes"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("Import from Roanoke's /dex"))));

        MutableComponent no = Component.literal("[NO]").withStyle(style -> style
                .withColor(ChatFormatting.RED)
                .withBold(true)
                .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rcompanion dex sync " + token + " no"))
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                        Component.literal("Sync with the built-in Cobblemon Pokédex instead"))));

        source.sendFeedback(message.append(yes).append(Component.literal("   ")).append(no));
    }

    private static int runCobbledexSync(FabricClientCommandSource source) {
        if (!CatchIndicatorCompat.IS_LOADED) {
            source.sendError(Component.literal("CatchIndicator isn't installed, so a built-in Cobbledex sync isn't available.")
                    .withStyle(ChatFormatting.RED));
            return 0;
        }

        source.sendFeedback(PREFIX.copy()
                .append(Component.literal("Syncing with the built-in Cobblemon Pokédex...").withStyle(ChatFormatting.YELLOW)));

        boolean didSomething = PokedexSyncManager.runManualSyncWithResult(CatchIndicatorBridge::triggerCobbledexSync);

        if (didSomething) {
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("Sync complete!").withStyle(ChatFormatting.GREEN)));
        } else {
            RCobblemonCompanionClient.LOGGER.info("{} Cobbledex sync ran but triggerCobbledexSync() is still a stub.",
                    RCobblemonCompanionClient.LOG_PREFIX);
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("Cobbledex sync isn't fully wired up yet — coming in a future update!").withStyle(ChatFormatting.YELLOW)));
        }
        return 1;
    }

    private static int runRoanokeSync(FabricClientCommandSource source) {
        source.sendFeedback(PREFIX.copy()
                .append(Component.literal("Starting import from Roanoke's ").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("/dex").withStyle(ChatFormatting.AQUA))
                .append(Component.literal("...").withStyle(ChatFormatting.YELLOW)));

        boolean started = RoanokeDexImporter.startImport();

        if (!started) {
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("Roanoke /dex import isn't implemented yet — coming in a future update!").withStyle(ChatFormatting.YELLOW)));
        }
        return 1;
    }

    /**
     * Tracks the single currently-pending Roanoke sync prompt, if any, via a one-time-use token.
     * There's no way to disable/edit a chat message once it's been sent (vanilla chat is append-only),
     * so instead we make the buttons' click targets carry a token that gets invalidated the moment
     * it's consumed OR the moment ANY other command runs — a stale button (old prompt scrolled back
     * into view, or superseded by a newer prompt) just reports "expired" instead of silently re-firing.
     */
    private static final class PromptState {
        private static final AtomicLong TOKEN_COUNTER = new AtomicLong(0);
        private static volatile long activeToken = -1;

        private PromptState() {
        }

        static long newToken() {
            long token = TOKEN_COUNTER.incrementAndGet();
            activeToken = token;
            return token;
        }

        static void invalidate() {
            activeToken = -1;
        }

        /** One-time use: returns true (and invalidates) only if this token is the currently active one. */
        static boolean consume(long token) {
            if (activeToken == token) {
                activeToken = -1;
                return true;
            }
            return false;
        }
    }
}