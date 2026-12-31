package io.github.ik4w4.lotus.chance.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired after a gambling journal row settles exactly once and pays out. */
public final class GambleSettleEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final String game;
    private final long bet;
    private final long payout;
    public UUID getPlayerId() { return playerId; }
    public String getGame() { return game; }
    public long getBet() { return bet; }
    public long getPayout() { return payout; }
    public GambleSettleEvent(UUID playerId, String game, long bet, long payout) {
        this.playerId = playerId;
        this.game = game == null ? "" : game;
        this.bet = bet;
        this.payout = payout;
    }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
