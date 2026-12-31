package io.github.ik4w4.lotus.shop;

/**
 * Pure sell-box state machine, no Bukkit. One session per open sell
 * GUI. Exactly one terminal transition ever succeeds:
 *   OPEN --tryConfirm()--> CONFIRMED (items claimed, paid once)
 *   OPEN --tryReturn()---> RETURNED  (items given back once)
 * Every later confirm/return/close/quit/death attempt is refused, so
 * double-clicks, close-after-confirm, quit-during-close and similar
 * races can neither pay twice nor return sold items. The GUI journals
 * the box contents to SQLite while OPEN (crash/restart recovery) and
 * clears the journal inside the terminal transition, before paying.
 */
public final class SellSession {
    public enum State { OPEN, CONFIRMED, RETURNED }

    private State state = State.OPEN;
    private boolean refreshScheduled = false;

    public State state() { return state; }
    public boolean isOpen() { return state == State.OPEN; }
    public boolean isSettled() { return state != State.OPEN; }

    /** Claim the box for payment. True exactly once. */
    public synchronized boolean tryConfirm() {
        if (state != State.OPEN) return false;
        state = State.CONFIRMED;
        return true;
    }

    /** Claim the box for return-to-owner. True exactly once. */
    public synchronized boolean tryReturn() {
        if (state != State.OPEN) return false;
        state = State.RETURNED;
        return true;
    }

    /** Coalesce live-total refreshes: true when one should schedule. */
    public synchronized boolean markRefreshScheduled() {
        if (state != State.OPEN || refreshScheduled) return false;
        refreshScheduled = true;
        return true;
    }

    public synchronized void refreshDone() { refreshScheduled = false; }
}
