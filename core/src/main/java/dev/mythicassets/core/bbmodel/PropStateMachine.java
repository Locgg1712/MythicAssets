package dev.mythicassets.core.bbmodel;

/**
 * Deterministic state machine for standalone decorative animated props (e.g. gate or chest):
 * {@code CLOSED -> OPENING -> OPEN -> CLOSING -> CLOSED}.
 */
public final class PropStateMachine {

    public enum PropState {
        CLOSED,
        OPENING,
        OPEN,
        CLOSING
    }

    private final long openDurationMs;
    private final long closeDurationMs;
    private final long autoCloseHoldMs;
    private final String closedAnimation;
    private final String openingAnimation;
    private final String openAnimation;
    private final String closingAnimation;

    private PropState state = PropState.CLOSED;
    private long stateEnteredAtMs;

    public PropStateMachine(
        long openDurationMs,
        long closeDurationMs,
        long autoCloseHoldMs,
        String closedAnimation,
        String openingAnimation,
        String openAnimation,
        String closingAnimation
    ) {
        this.openDurationMs = Math.max(0L, openDurationMs);
        this.closeDurationMs = Math.max(0L, closeDurationMs);
        this.autoCloseHoldMs = Math.max(0L, autoCloseHoldMs);
        this.closedAnimation = nonBlankOr(closedAnimation, "idle");
        this.openingAnimation = nonBlankOr(openingAnimation, "open");
        this.openAnimation = nonBlankOr(openAnimation, "open_hold");
        this.closingAnimation = nonBlankOr(closingAnimation, "close");
    }

    public static PropStateMachine defaultGate() {
        return new PropStateMachine(600L, 600L, 0L, "idle", "open", "open_hold", "close");
    }

    public PropState state() {
        return state;
    }

    public String currentAnimation() {
        return switch (state) {
            case CLOSED -> closedAnimation;
            case OPENING -> openingAnimation;
            case OPEN -> openAnimation;
            case CLOSING -> closingAnimation;
        };
    }

    public PropState toggle(long nowMs) {
        tick(nowMs);
        if (state == PropState.CLOSED || state == PropState.CLOSING) {
            state = openDurationMs == 0L ? PropState.OPEN : PropState.OPENING;
        } else {
            state = closeDurationMs == 0L ? PropState.CLOSED : PropState.CLOSING;
        }
        stateEnteredAtMs = nowMs;
        return state;
    }

    public boolean needsTick() {
        return state == PropState.OPENING
            || state == PropState.CLOSING
            || (state == PropState.OPEN && autoCloseHoldMs > 0L);
    }

    public PropState tick(long nowMs) {
        long elapsed = Math.max(0L, nowMs - stateEnteredAtMs);
        if (state == PropState.OPENING && elapsed >= openDurationMs) {
            state = PropState.OPEN;
            stateEnteredAtMs = nowMs;
        } else if (state == PropState.OPEN && autoCloseHoldMs > 0L && elapsed >= autoCloseHoldMs) {
            state = closeDurationMs == 0L ? PropState.CLOSED : PropState.CLOSING;
            stateEnteredAtMs = nowMs;
        } else if (state == PropState.CLOSING && elapsed >= closeDurationMs) {
            state = PropState.CLOSED;
            stateEnteredAtMs = nowMs;
        }
        return state;
    }

    private static String nonBlankOr(String v, String fallback) {
        return (v == null || v.isBlank()) ? fallback : v.trim();
    }
}
