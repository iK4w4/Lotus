package io.github.ik4w4.lotus.world.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread before a claim is charged or created.
 * Cancelling aborts the purchase: no Coins are taken and no claim is stored.
 * All validation (size, overlap, limits, lobby, blacklist) has already passed;
 * listeners may still re-check state, the purchase re-validates after this
 * event returns before charging.
 */
public final class ClaimCreateEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final String world;
    private final int minX, minZ, maxX, maxZ;
    private final long cost;
    private boolean cancelled;

    public ClaimCreateEvent(UUID player, String world,
                            int minX, int minZ, int maxX, int maxZ, long cost) {
        this.player = player;
        this.world = world;
        this.minX = Math.min(minX, maxX);
        this.maxX = Math.max(minX, maxX);
        this.minZ = Math.min(minZ, maxZ);
        this.maxZ = Math.max(minZ, maxZ);
        this.cost = cost;
    }

    public UUID getPlayer() { return player; }
    public String getWorld() { return world; }
    public int getMinX() { return minX; }
    public int getMinZ() { return minZ; }
    public int getMaxX() { return maxX; }
    public int getMaxZ() { return maxZ; }
    public long getCost() { return cost; }
    public long getArea() {
        return (long) (maxX - minX + 1) * (maxZ - minZ + 1);
    }

    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
