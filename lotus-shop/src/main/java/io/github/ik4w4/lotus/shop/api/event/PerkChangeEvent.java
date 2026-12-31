package io.github.ik4w4.lotus.shop.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread AFTER a perk tier is bought/upgraded or a
 * perk is toggled on/off by its owner. Not cancellable: the change is
 * already persisted when listeners run.
 *
 * Integration point for other modules that mirror perk state.
 * Magnet/Telekinesis are NOT perks (skill/level-owned), so no
 * perkId here ever grants them; the legacy PDC key
 * lotus:magnet_radius_bonus and placeholder perks_magnet_bonus
 * are pinned to 0 for old integrations.
 */
public final class PerkChangeEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID playerId;
    private final String perkId;
    private final int tier;
    private final boolean active;

    public PerkChangeEvent(UUID playerId, String perkId, int tier,
                           boolean active) {
        this.playerId = playerId;
        this.perkId = perkId;
        this.tier = tier;
        this.active = active;
    }

    public UUID getPlayerId() { return playerId; }
    public String getPerkId() { return perkId; }
    /** Owned tier after the change, 1..5. */
    public int getTier() { return tier; }
    /** True when the perk is toggled on after the change. */
    public boolean isActive() { return active; }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
