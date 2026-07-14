package com.dunaka.rcobblemoncompanion.dex;

/**
 * Tracks the current stage of a Roanoke "/dex" import, which container id it's happening in, and the
 * last container-state-id (needed on every click packet) plus a signature of the last page seen so we
 * know when pagination has looped back to the same (last) page.
 */
public final class RoanokeDexImportState {

    public enum Stage {
        NONE,
        /** We ran /dex and are waiting for the "Pokedex" chest with the chorus fruit to open. */
        AWAITING_MENU,
        /** We clicked the chorus fruit; waiting for the "Your Pokedex" screen (or a content update reusing the same container). */
        AWAITING_DEX,
        /** We're on a page of the actual dex grid, parsing + clicking "Next Page" until the page stops changing. */
        PAGING,
        /** Last page reached — sending the two closeContainer() calls needed to fully back out of the GUI. */
        CLOSING
    }

    private static volatile Stage stage = Stage.NONE;
    private static volatile int expectedContainerId = -1;
    private static volatile int lastStateId = 0;
    private static volatile String lastPageSignature = null;
    private static volatile int pagesRead = 0;
    private static volatile int cooldownTicks = 0;
    private static volatile int closesRemaining = 0;

    /** Roanoke's /dex GUI needs two ESC/close presses to fully exit. */
    private static final int REQUIRED_CLOSES = 2;

    /** Safety cap so a parsing bug can never turn into an infinite click loop against the server.
     *  1025 Pokemon / 25 per page = 41 exact pages; 50 leaves a safety margin (per request). */
    private static final int MAX_PAGES = 50;

    /** Ticks to wait after each click before reading the menu again, giving the server time to respond. */
    public static final int CLICK_COOLDOWN_TICKS = 10;

    private static volatile int notReadyStreak = 0;

    /** After this many consecutive "not ready yet" ticks (~3s), assume the click was dropped/rejected and resend it. */
    private static final int NOT_READY_RETRY_THRESHOLD = 6;
    /** Give up after this many retries rather than waiting forever. */
    private static final int NOT_READY_MAX_RETRIES = 5;

    public static int bumpNotReadyStreak() {
        return ++notReadyStreak;
    }

    public static void resetNotReadyStreak() {
        notReadyStreak = 0;
    }

    public static int getNotReadyRetryThreshold() {
        return NOT_READY_RETRY_THRESHOLD;
    }

    public static int getNotReadyMaxRetries() {
        return NOT_READY_MAX_RETRIES;
    }

    private RoanokeDexImportState() {
    }

    public static void beginExpecting() {
        stage = Stage.AWAITING_MENU;
        expectedContainerId = -1;
        lastStateId = 0;
        lastPageSignature = null;
        pagesRead = 0;
        cooldownTicks = 0;
        notReadyStreak = 0;
    }

    /** Call right after sending a click packet so the tick handler waits before reading again. */
    public static void startCooldown() {
        cooldownTicks = CLICK_COOLDOWN_TICKS;
    }

    /** @return true and decrements if still cooling down; false once ready to act again. */
    public static boolean tickCooldown() {
        if (cooldownTicks > 0) {
            cooldownTicks--;
            return true;
        }
        return false;
    }

    public static boolean isImporting() {
        return stage != Stage.NONE;
    }

    public static Stage getStage() {
        return stage;
    }

    public static void setStage(Stage newStage) {
        stage = newStage;
    }

    public static void setExpectedContainerId(int containerId) {
        expectedContainerId = containerId;
    }

    public static int getExpectedContainerId() {
        return expectedContainerId;
    }

    public static void setStateId(int stateId) {
        lastStateId = stateId;
    }

    public static int getStateId() {
        return lastStateId;
    }

    /** @return true if this signature matches the previous page's signature (i.e. "Next Page" did nothing — we're on the last page). */
    public static boolean isSamePageAsLast(String signature) {
        return signature.equals(lastPageSignature);
    }

    public static void recordPageSignature(String signature) {
        lastPageSignature = signature;
        pagesRead++;
    }

    public static boolean exceededMaxPages() {
        return pagesRead >= MAX_PAGES;
    }

    /** Call once the last page is detected — starts the required double-close sequence instead of finishing immediately. */
    public static void beginClosing() {
        stage = Stage.CLOSING;
        closesRemaining = REQUIRED_CLOSES;
    }

    /** @return true if a close still needs to be sent (and decrements the remaining count). */
    public static boolean needsAnotherClose() {
        if (closesRemaining > 0) {
            closesRemaining--;
            return true;
        }
        return false;
    }

    public static void finish() {
        stage = Stage.NONE;
        expectedContainerId = -1;
        lastStateId = 0;
        lastPageSignature = null;
        closesRemaining = 0;
    }
}