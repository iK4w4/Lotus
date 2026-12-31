package io.github.ik4w4.lotus.shop.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread BEFORE a shop purchase is charged.
 * Cancelling aborts the purchase: no coins move, no items are given.
 * itemId is the material name (e.g. "DIAMOND"); totalPrice is the final
 * discounted total that would be charged.
 */
public final class ShopBuyEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String itemId;
    private final int amount;
    private final long totalPrice;
    private boolean cancelled;

    public ShopBuyEvent(UUID playerId, String itemId, int amount, long totalPrice) {
        this.playerId = playerId;
        this.itemId = itemId;
        this.amount = amount;
        this.totalPrice = totalPrice;
    }

    public UUID getPlayerId() { return playerId; }
    /** Material name of the item being bought, e.g. "DIAMOND". */
    public String getItemId() { return itemId; }
    public int getAmount() { return amount; }
    /** Final discounted total that will be charged if not cancelled. */
    public long getTotalPrice() { return totalPrice; }

    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
