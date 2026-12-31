package io.github.ik4w4.lotus.chance.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread after the crate roll but BEFORE the key is
 * consumed or the reward is persisted. Cancelling aborts the open:
 * the key is kept and no reward is stored or given.
 * rewardId is the loot entry id from config (defaults to its rarity).
 */
public final class CrateOpenEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String rewardId;
    private final String rarity;
    private final String rewardName;
    private boolean cancelled;

    public CrateOpenEvent(UUID playerId, String rewardId) {
        this(playerId, rewardId, "", "");
    }

    public CrateOpenEvent(UUID playerId, String rewardId,
                          String rarity, String rewardName) {
        this.playerId = playerId;
        this.rewardId = rewardId;
        this.rarity = rarity == null ? "" : rarity;
        this.rewardName = rewardName == null ? "" : rewardName;
    }

    public UUID getPlayerId() { return playerId; }
    /** Loot entry id from crate.loot (defaults to the rarity name). */
    public String getRewardId() { return rewardId; }
    public String getRarity() { return rarity; }
    public String getRewardName() { return rewardName; }

    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
