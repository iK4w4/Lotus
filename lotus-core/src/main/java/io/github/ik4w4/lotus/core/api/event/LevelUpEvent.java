package io.github.ik4w4.lotus.core.api.event;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired by LevelService.addLevelXp once per level crossed, in ascending
 * order, after the XP total and any level-prize Coins have been applied.
 * A grant crossing three levels fires three events (e.g. 4-&gt;5, 5-&gt;6,
 * 6-&gt;7). Not cancellable: XP only ever moves forward.
 *
 * Fired on whichever thread granted the XP (the async flag follows the
 * calling thread). Listeners must be fast.
 */
public final class LevelUpEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final UUID player;
    private final int oldLevel;
    private final int newLevel;

    public LevelUpEvent(UUID player, int oldLevel, int newLevel) {
        super(isAsyncThread());
        this.player = player;
        this.oldLevel = oldLevel;
        this.newLevel = newLevel;
    }

    /** Async flag follows the calling thread; true when no server exists. */
    private static boolean isAsyncThread() {
        try {
            return !Bukkit.isPrimaryThread();
        } catch (RuntimeException e) {
            return true;
        }
    }

    public UUID getPlayer() {
        return player;
    }

    public int getOldLevel() {
        return oldLevel;
    }

    public int getNewLevel() {
        return newLevel;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
