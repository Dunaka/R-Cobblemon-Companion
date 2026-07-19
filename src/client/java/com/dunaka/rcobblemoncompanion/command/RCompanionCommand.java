package com.dunaka.rcobblemoncompanion.command;

import com.cobblemon.mod.common.api.pokedex.Dexes;
import com.cobblemon.mod.common.client.net.gui.PokedexUIPacketHandler;
import com.cobblemon.mod.common.client.pokedex.PokedexType;
import com.cobblemon.mod.common.net.messages.client.ui.PokedexUIPacket;
import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.client.RoanokeDetection;
import com.dunaka.rcobblemoncompanion.compat.CobblemonPokedexBridge;
import com.dunaka.rcobblemoncompanion.compat.PokedexSyncManager;
import com.dunaka.rcobblemoncompanion.dex.RoanokeDexImporter;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

/**
 * Root of all /rcompanion commands. Every future command lives under here; every future
 * dex-related command lives under /rcompanion dex specifically, so a future GUI's buttons can
 * invoke these same command strings.
 *
 * Public command surface is intentionally just:
 *   /rcompanion dex sync        - smart entry point: prompts if on Roanoke, else syncs cobbledex directly
 *   /rcompanion dex open [type] - opens the Pokedex GUI directly, no item required; [type] matches a
 *                                 PokedexType enum name (e.g. "red"), defaults to red if omitted/invalid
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

    // --- deferred screen-open scheduling ---
    //
    // ROOT CAUSE of the "command says it opened the GUI but nothing ever shows, and you can still
    // move/chat/look around" bug: typed client commands (the ones you enter via the chat box) are
    // NOT dispatched on some other thread — they run synchronously on the render/client thread, as
    // part of ChatScreen's own Enter-key handling, which calls Minecraft#setScreen(null) to close
    // the chat box immediately AFTER the command returns, in that same call stack.
    //
    // Minecraft#execute(Runnable) (what runOpenPokedex/runOpenTestScreen used to wrap the actual
    // setScreen call in) only *defers* a Runnable when called from a different thread than the
    // client thread. Called from the client thread — which typed commands already are — it just
    // runs the Runnable immediately, inline, via executeIfPossible(). So the old code's
    // "schedule the open for next render tick" comment was based on a false premise: the setScreen
    // call, and even the nested "check again one tick later" execute() call inside it, both ran
    // synchronously, still nested inside ChatScreen's own handleChatInput() call. Both diagnostic
    // checks reported "confirmed open" correctly, because at that exact synchronous instant it WAS
    // open — but control then unwound back up into ChatScreen, which called setScreen(null) right
    // after, wiping the Pokedex screen back out before a single render() frame ever ran for it.
    // That's also why RccTestScreen (zero mixins, zero Cobblemon code) showed the identical
    // "confirmed open, then nothing" symptom — this was never a PokedexGUI/mixin problem.
    //
    // Fix: don't touch the screen at all inside the command handler. Queue the request and let a
    // genuine ClientTickEvents.END_CLIENT_TICK callback perform the actual open a couple of real
    // ticks later — guaranteed to run on a later pass through Minecraft's tick loop, after
    // ChatScreen has already finished closing itself, so nothing is left to race it.
    private static Runnable pendingOpenAction;
    private static int pendingOpenDelayTicks;

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (pendingOpenAction == null) {
                return;
            }
            if (pendingOpenDelayTicks > 0) {
                pendingOpenDelayTicks--;
                return;
            }
            Runnable action = pendingOpenAction;
            pendingOpenAction = null;
            action.run();
        });
    }

    private static void scheduleDeferredOpen(Runnable action) {
        // 2 full ticks of margin past the chat-close race described above, rather than 1 — cheap
        // insurance, and at 20 ticks/sec it's imperceptible (100ms) to the player.
        pendingOpenDelayTicks = 2;
        pendingOpenAction = action;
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
                                        .then(ClientCommandManager.literal("open")
                                                .executes(ctx -> runOpenPokedex(ctx.getSource(), null))
                                                .then(ClientCommandManager.argument("type", StringArgumentType.word())
                                                        .executes(ctx -> runOpenPokedex(ctx.getSource(),
                                                                StringArgumentType.getString(ctx, "type"))))
                                        )
                                // TEMPORARY diagnostic command — served its purpose confirming the
                                // chat-close race (see scheduleDeferredOpen's doc above) was the real
                                // bug, not PokedexGUI/our mixins. Registration disabled; runOpenTestScreen()
                                // is left in place below in case it's ever needed again.
                                // .then(ClientCommandManager.literal("testscreen")
                                //         .executes(ctx -> runOpenTestScreen(ctx.getSource()))
                                // )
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

    /**
     * Opens the Pokedex GUI directly, with no item/inventory involvement at all.
     *
     * PokedexUsageContext.openPokedexGUI(...) is a plain function that just calls
     * PokedexGUI.open(CobblemonClient.clientPokedexData, type, speciesId) — none of the tick-based
     * "charge up the horn" flow PokedexItem drives (startUsingItem/useTick/stopUsing) is actually
     * required to open the info-browsing GUI; that flow exists for the scan-a-live-Pokemon feature.
     * clientPokedexData is eagerly initialized (never null) so this is safe to call at any time,
     * synced or not — worst case it opens showing whatever's been synced so far.
     *
     * typeArg lets a player pick a specific dex "skin" (matches PokedexType enum names, e.g. "red",
     * case-insensitive); an unrecognized or omitted value just falls back to PokedexType.RED rather
     * than erroring, since RED is also PokedexUsageContext's own default.
     *
     * DIAGNOSTICS: PokedexGUI.open() itself silently no-ops (after sending its own "No Pokedex
     * regions available" chat line) if Dexes.dexEntryMap is empty — so we check that same condition
     * ourselves first and report it clearly with our own prefix, instead of relying on that easy-to-
     * miss vanilla-red line. We also wrap the actual open in try/catch and report any exception
     * straight to chat (as well as the log) rather than letting it disappear into a "task failed on
     * client" log entry with no visible symptom other than "nothing happened".
     *
     * IMPORTANT: Fabric API's client commands run on the network thread, not the render thread —
     * SoundManager#play is thread-safe (so the open sound plays fine either way), but
     * Minecraft#setScreen (which PokedexGUI.open ends up calling) needs the render thread, and
     * silently does nothing if called off it. Hence the Minecraft#execute wrapper below, which
     * schedules the actual open for the next render tick instead of running it inline.
     */
    /**
     * TEMPORARY diagnostic. Opens RccTestScreen (plain magenta block + text, no Cobblemon code
     * involved at all) via the identical Minecraft#execute deferral runOpenPokedex uses. If this
     * renders fine, screens-from-this-command works in general and the bug is specific to
     * PokedexGUI/our mixins on it. If this ALSO renders nothing, the bug is in the command's
     * screen-opening mechanism itself, independent of Cobblemon entirely.
     */
    private static int runOpenTestScreen(FabricClientCommandSource source) {
        source.sendFeedback(PREFIX.copy()
                .append(Component.literal("testscreen received — scheduling test screen open...")
                        .withStyle(ChatFormatting.GRAY)));

        scheduleDeferredOpen(() -> {
            try {
                Minecraft.getInstance().setScreen(new com.dunaka.rcobblemoncompanion.client.gui.RccTestScreen());

                if (Minecraft.getInstance().screen instanceof com.dunaka.rcobblemoncompanion.client.gui.RccTestScreen) {
                    source.sendFeedback(PREFIX.copy()
                            .append(Component.literal("Test screen confirmed open (mc.screen is RccTestScreen).")
                                    .withStyle(ChatFormatting.GREEN)));
                } else {
                    source.sendFeedback(PREFIX.copy()
                            .append(Component.literal("Test screen open was called, but mc.screen isn't it afterward (mc.screen = "
                                            + Minecraft.getInstance().screen + ").")
                                    .withStyle(ChatFormatting.RED)));
                }
            } catch (Throwable t) {
                source.sendFeedback(PREFIX.copy()
                        .append(Component.literal("Failed to open test screen: " + t + " (see log).")
                                .withStyle(ChatFormatting.RED)));
                RCobblemonCompanionClient.LOGGER.warn("{} /rcompanion dex testscreen threw an exception.",
                        RCobblemonCompanionClient.LOG_PREFIX, t);
            }
        });
        return 1;
    }

    private static int runOpenPokedex(FabricClientCommandSource source, String typeArg) {
        PokedexType type = PokedexType.RED;

        if (typeArg != null) {
            try {
                type = PokedexType.valueOf(typeArg.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                source.sendFeedback(PREFIX.copy()
                        .append(Component.literal("Unknown Pokedex type '" + typeArg + "' — opening the default Pokédex instead.")
                                .withStyle(ChatFormatting.YELLOW)));
            }
        }

        // Sent synchronously, immediately, before we even schedule anything — proves the command
        // dispatcher actually reached this method at all, independent of whether the deferred
        // Minecraft#execute below runs, throws, or silently no-ops for some other reason.
        source.sendFeedback(PREFIX.copy()
                .append(Component.literal("dex open received, type=" + type + " — scheduling GUI open...")
                        .withStyle(ChatFormatting.GRAY)));

        PokedexType finalType = type;
        scheduleDeferredOpen(() -> {
            try {
                if (Dexes.INSTANCE.getDexEntryMap().isEmpty()) {
                    source.sendFeedback(PREFIX.copy()
                            .append(Component.literal("Can't open the Pokédex yet — Cobblemon's dex region data hasn't synced from the server (Dexes.dexEntryMap is empty). Try again in a few seconds, or re-join if it persists.")
                                    .withStyle(ChatFormatting.RED)));
                    return;
                }

                // Was: CobblemonClient.INSTANCE.getPokedexUsageContext().openPokedexGUI(finalType, null);
                //
                // Now goes through the exact same object Cobblemon's OWN client packet handler uses
                // to open the Pokedex on request (PokedexUIPacketHandler, normally driven by a
                // server-sent PokedexUIPacket) — except we build the packet locally and hand it
                // straight to the handler ourselves, in-process. No networking involved at all: this
                // never touches the wire, never needs server-side support, and works identically for
                // a solo/vanilla-server player with zero permissions on the server. All this changes
                // vs. the old call is which Cobblemon entry point constructs the PokedexGUI — the
                // underlying PokedexGUI.open(CobblemonClient.clientPokedexData, type, species,
                // blockPos) call at the bottom of both paths is identical, but this rules
                // PokedexUsageContext.openPokedexGUI() itself out as a variable, in case something
                // specific to THAT wrapper (not the PokedexGUI.open() call itself) was ever the issue.
                //
                // initSpecies/blockPos are both null — an empty/default-state Pokedex is fine, since
                // all real data is rerouted through our own caught-data.json anyway.
                PokedexUIPacket packet = new PokedexUIPacket(finalType, null, null);
                PokedexUIPacketHandler.INSTANCE.handle(packet, Minecraft.getInstance());

                // Confirms setScreen actually stuck (not swapped back out by something else the
                // same tick) — if this ever reports false, the problem is downstream of our call.
                if (Minecraft.getInstance().screen instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI) {
                    source.sendFeedback(PREFIX.copy()
                            .append(Component.literal("Pokedex screen confirmed open (mc.screen is a PokedexGUI instance).")
                                    .withStyle(ChatFormatting.GREEN)));

                    // Re-check one MORE tick later — catches a race where something (e.g. the chat
                    // box's own close-on-submit handling) nulls the screen back out shortly after we
                    // set it, which would look identical to "opened fine" in the check just above.
                    Minecraft.getInstance().execute(() -> {
                        Object screenNow = Minecraft.getInstance().screen;
                        if (!(screenNow instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI)) {
                            source.sendFeedback(PREFIX.copy()
                                    .append(Component.literal("...but one tick later mc.screen is now " + screenNow
                                                    + " — something closed it right after we opened it.")
                                            .withStyle(ChatFormatting.RED)));
                        } else {
                            source.sendFeedback(PREFIX.copy()
                                    .append(Component.literal("...and it's still open one tick later. If you still don't see it, this is a pure rendering problem, not an open/close one.")
                                            .withStyle(ChatFormatting.GREEN)));
                        }
                    });
                } else {
                    source.sendFeedback(PREFIX.copy()
                            .append(Component.literal("Pokédex open was called, but the screen isn't showing afterward (mc.screen = "
                                            + Minecraft.getInstance().screen + ") — something else is closing/blocking it.")
                                    .withStyle(ChatFormatting.RED)));
                }
            } catch (Throwable t) {
                source.sendFeedback(PREFIX.copy()
                        .append(Component.literal("Failed to open Pokédex: " + t + " (see log for the full stack trace).")
                                .withStyle(ChatFormatting.RED)));
                RCobblemonCompanionClient.LOGGER.warn("{} /rcompanion dex open threw an exception.",
                        RCobblemonCompanionClient.LOG_PREFIX, t);
            }
        });
        return 1;
    }

    /**
     * Same underlying open path as "/rcompanion dex open" (default PokedexType.RED), for the
     * keybind (see PokedexOpenKeyHandler) to call directly without needing a command source or
     * going through the chat/command dispatcher at all. Quiet on success — only reports failures,
     * straight to the player's chat, same as the command does for its own error cases.
     */
    public static void openDefaultPokedexFromKeybind() {
        scheduleDeferredOpen(() -> {
            try {
                if (Dexes.INSTANCE.getDexEntryMap().isEmpty()) {
                    Minecraft.getInstance().player.sendSystemMessage(PREFIX.copy()
                            .append(Component.literal("Can't open the Pokédex yet — Cobblemon's dex region data hasn't synced from the server. Try again in a few seconds, or re-join if it persists.")
                                    .withStyle(ChatFormatting.RED)));
                    return;
                }

                PokedexUIPacket packet = new PokedexUIPacket(PokedexType.RED, null, null);
                PokedexUIPacketHandler.INSTANCE.handle(packet, Minecraft.getInstance());

                if (!(Minecraft.getInstance().screen instanceof com.cobblemon.mod.common.client.gui.pokedex.PokedexGUI)) {
                    Minecraft.getInstance().player.sendSystemMessage(PREFIX.copy()
                            .append(Component.literal("Pokédex open was called, but the screen isn't showing afterward (mc.screen = "
                                            + Minecraft.getInstance().screen + ") — something else is closing/blocking it.")
                                    .withStyle(ChatFormatting.RED)));
                }
            } catch (Throwable t) {
                Minecraft.getInstance().player.sendSystemMessage(PREFIX.copy()
                        .append(Component.literal("Failed to open Pokédex: " + t + " (see log for the full stack trace).")
                                .withStyle(ChatFormatting.RED)));
                RCobblemonCompanionClient.LOGGER.warn("{} Pokedex-open keybind threw an exception.",
                        RCobblemonCompanionClient.LOG_PREFIX, t);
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

    /**
     * Pulls straight from Cobblemon's own client-side Pokédex (CobblemonPokedexBridge) — no CatchIndicator
     * dependency at all, so this works for every player regardless of whether CatchIndicator is installed.
     * Still runs under PokedexSyncManager's manual-sync flag: CatchIndicatorReadRedirectMixin makes CI's
     * own display irrelevant either way, but keeping this flag raised here costs nothing and keeps every
     * sync path (manual command, live catch mixin) going through the same "this was a deliberate sync"
     * bookkeeping for consistency.
     */
    private static int runCobbledexSync(FabricClientCommandSource source) {
        source.sendFeedback(PREFIX.copy()
                .append(Component.literal("Syncing with the built-in Cobblemon Pokédex...").withStyle(ChatFormatting.YELLOW)));

        boolean available = PokedexSyncManager.runManualSyncWithResult(CobblemonPokedexBridge::fullResync);

        if (available) {
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("Sync complete!").withStyle(ChatFormatting.GREEN)));
        } else {
            source.sendFeedback(PREFIX.copy()
                    .append(Component.literal("Cobblemon's Pokédex data isn't available yet — try again in a moment.").withStyle(ChatFormatting.YELLOW)));
        }
        return 1;
    }

    /**
     * Direct entry point for the "Roanoke Dex Sync" GUI button (PokedexGUIScaleMixin) — runs the exact
     * same Roanoke /dex import as typing "/rcompanion dex sync" and clicking [YES], minus the prompt
     * (clicking a button labeled "Roanoke Dex Sync" already IS the player's choice) and minus chat
     * feedback (there's no FabricClientCommandSource from a GUI button click; RoanokeDexImporter reports
     * its own progress in chat as the import runs regardless).
     */
    public static void runRoanokeSyncFromButton() {
        PromptState.invalidate();
        RoanokeDexImporter.startImport();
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