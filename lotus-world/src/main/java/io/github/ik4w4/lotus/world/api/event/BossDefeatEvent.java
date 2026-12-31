package io.github.ik4w4.lotus.world.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/** Fired when a Lotus boss dies, before the pool is split and paid. */
public final class BossDefeatEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final java.util.List<UUID> fighterIds;
    private final long rewardPool;
    public java.util.List<UUID> getFighterIds() { return fighterIds; }
    public long getRewardPool() { return rewardPool; }
    public BossDefeatEvent(java.util.List<UUID> fighterIds, long rewardPool) {
        this.fighterIds = fighterIds == null
                ? java.util.Collections.<UUID>emptyList()
                : java.util.Collections.unmodifiableList(
                        new java.util.ArrayList<UUID>(fighterIds));
        this.rewardPool = rewardPool;
    }

    public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
