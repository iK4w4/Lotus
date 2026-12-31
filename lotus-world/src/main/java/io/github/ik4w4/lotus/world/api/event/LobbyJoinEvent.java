package io.github.ik4w4.lotus.world.api.event;

import org.bukkit.event.Cancellable;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread during PlayerJoinEvent handling, before the
 * join-to-lobby teleport. Cancelling keeps the player where they logged in;
 * welcome text, starter kit and presentation still run. Not fired for the
 * /lobby command (that is an explicit player action).
 */
public final class LobbyJoinEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final String world;
    private final double x, y, z;
    private boolean cancelled;

    public LobbyJoinEvent(UUID player, String world, double x, double y, double z) {
        this.player = player;
        this.world = world;
        this.x = x; this.y = y; this.z = z;
    }

    public UUID getPlayer() { return player; }
    /** Lobby destination world name. */
    public String getWorld() { return world; }
    public double getX() { return x; }
    public double getY() { return y; }
    public double getZ() { return z; }

    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
