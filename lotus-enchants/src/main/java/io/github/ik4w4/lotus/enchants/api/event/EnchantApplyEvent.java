package io.github.ik4w4.lotus.enchants.api.event;

import io.github.ik4w4.lotus.enchants.EnchantDef;
import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.bukkit.inventory.ItemStack;

import java.util.UUID;

/**
 * Fired on the main thread before a GUI purchase is charged or
 * applied (anvil book merges do not fire this; they cost XP levels
 * only). Cancelling aborts the purchase: no Coins or XP levels are
 * taken and the item is unchanged. All validation (applies, tier cap,
 * conflicts, item limit, affordability) has already passed; the
 * purchase re-validates the hand item after this event returns
 * before charging.
 */
public final class EnchantApplyEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final EnchantDef enchant;
    private final int fromTier;
    private final int toTier;
    private final long coinCost;
    private final int xpLevelCost;
    private final ItemStack item;
    private boolean cancelled;

    public EnchantApplyEvent(UUID playerId, EnchantDef enchant, int fromTier,
                             int toTier, long coinCost, int xpLevelCost,
                             ItemStack item) {
        this.playerId = playerId;
        this.enchant = enchant;
        this.fromTier = fromTier;
        this.toTier = toTier;
        this.coinCost = coinCost;
        this.xpLevelCost = xpLevelCost;
        this.item = item;
    }

    public UUID getPlayerId() { return playerId; }
    public EnchantDef getEnchant() { return enchant; }
    public int getFromTier() { return fromTier; }
    public int getToTier() { return toTier; }
    /** Difficulty-scaled Coins that will be charged. */
    public long getCoinCost() { return coinCost; }
    public int getXpLevelCost() { return xpLevelCost; }
    /** The hand item being enchanted (live stack; do not replace it). */
    public ItemStack getItem() { return item; }

    @Override public boolean isCancelled() { return cancelled; }
    @Override public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
