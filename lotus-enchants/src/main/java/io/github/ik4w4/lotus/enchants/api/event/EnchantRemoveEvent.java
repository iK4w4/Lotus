package io.github.ik4w4.lotus.enchants.api.event;

import io.github.ik4w4.lotus.enchants.EnchantDef;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Fired on the main thread before a GUI removal refunds anything.
 * Cancelling keeps the enchant and pays no refund. The refund is the
 * configured partial percent of the summed tier prices at today's
 * config/difficulty (see EnchantMath), in Coins and XP POINTS
 * (capped at the minimum points the tier costs could have cost,
 * never levels - refunding levels at a high level amplifies XP).
 * Grindstone stripping does not fire this (no refund there).
 */
public final class EnchantRemoveEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final EnchantDef enchant;
    private final int tier;
    private final long coinRefund;
    private final long xpPointRefund;
    private final ItemStack item;
    private boolean cancelled;

    public EnchantRemoveEvent(UUID playerId, EnchantDef enchant, int tier,
                              long coinRefund, long xpPointRefund,
                              ItemStack item) {
        this.playerId = playerId;
        this.enchant = enchant;
        this.tier = tier;
        this.coinRefund = coinRefund;
        this.xpPointRefund = xpPointRefund;
        this.item = item;
    }

    public UUID getPlayerId() { return playerId; }
    public EnchantDef getEnchant() { return enchant; }
    /** Tier being removed (the whole enchant goes, all tiers). */
    public int getTier() { return tier; }
    public long getCoinRefund() { return coinRefund; }
    /** XP points refunded (exact, current-level independent). */
    public long getXpPointRefund() { return xpPointRefund; }
    /** The hand item being stripped (live stack; do not replace it). */
    public ItemStack getItem() { return item; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
