package io.github.ik4w4.lotus.pets.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired before a pet purchase is charged. Cancelling refuses the buy. */
public final class PetBuyEvent extends Event implements Cancellable {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final String petId;
    public UUID getPlayerId() { return playerId; }
    public String getPetId() { return petId; }
    public PetBuyEvent(UUID playerId, String petId) {
        this.playerId = playerId;
        this.petId = petId == null ? "" : petId;
    }

    private boolean cancelled;
    public boolean isCancelled() { return cancelled; }
    public void setCancelled(boolean cancelled) { this.cancelled = cancelled; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
