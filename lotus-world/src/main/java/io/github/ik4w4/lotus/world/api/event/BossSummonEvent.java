package io.github.ik4w4.lotus.world.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired before a Lotus boss spawns. Cancelling aborts (no cooldown taken). */
public final class BossSummonEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final String entityType;
    public UUID getPlayerId() { return playerId; }
    public String getEntityType() { return entityType; }
    public BossSummonEvent(UUID playerId, String entityType) {
        this.playerId = playerId;
        this.entityType = entityType == null ? "" : entityType;
    }

    private boolean cancelled;
    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
