package io.github.ik4w4.lotus.chance.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired before a gambling bet is rolled or charged. Cancelling refuses the bet. */
public final class GambleBetEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final String game;
    private final long bet;
    public UUID getPlayerId() { return playerId; }
    public String getGame() { return game; }
    public long getBet() { return bet; }
    public GambleBetEvent(UUID playerId, String game, long bet) {
        this.playerId = playerId;
        this.game = game == null ? "" : game;
        this.bet = bet;
    }

    private boolean cancelled;
    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
