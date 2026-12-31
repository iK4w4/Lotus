package io.github.ik4w4.lotus.core.api.event;

import org.bukkit.Bukkit;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired BEFORE a Coins balance change is applied, from
 * EconomyService.addCoins / removeCoins / setCoins / transfer.
 * Cancelling aborts the change: the balance is left untouched and the
 * economy call returns CoinMath.Result.CANCELLED. For a transfer both
 * sides are fired before either balance moves; cancelling either side
 * aborts the whole transfer.
 *
 * The event is fired on whichever thread called the economy (the async
 * flag follows the calling thread), while the player's balance lock is
 * held so old/new values cannot go stale. Listeners must be fast and
 * must not block waiting on another thread that needs the same balance.
 */
public final class CoinsChangeEvent extends Event implements Cancellable {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final long oldCoins;
    private final long newCoins;
    private final String reason;
    private boolean cancelled;

    public CoinsChangeEvent(UUID player, long oldCoins, long newCoins, String reason) {
        super(isAsyncThread());
        this.player = player;
        this.oldCoins = oldCoins;
        this.newCoins = newCoins;
        this.reason = reason == null ? "" : reason;
    }

    /** Async flag follows the calling thread; true when no server exists. */
    private static boolean isAsyncThread() {
        try {
            return !Bukkit.isPrimaryThread();
        } catch (RuntimeException e) {
            return true;
        }
    }

    public UUID getPlayer() {
        return player;
    }

    public long getOldCoins() {
        return oldCoins;
    }

    public long getNewCoins() {
        return newCoins;
    }

    /** Signed change: newCoins - oldCoins. */
    public long getDelta() {
        return newCoins - oldCoins;
    }

    /** Short machine string from the caller, e.g. "shop-buy", "pay:Steve". */
    public String getReason() {
        return reason;
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
