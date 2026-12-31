package io.github.ik4w4.lotus.skills.api.event;

import io.github.ik4w4.lotus.skills.Skill;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread after a skill level increases and its prizes
 * have been granted. One event per XP grant, even when several levels are
 * gained at once (oldLevel -> newLevel may span more than one level).
 * Not cancellable: the XP and prizes are already applied.
 */
public final class SkillLevelUpEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final Skill skill;
    private final int oldLevel;
    private final int newLevel;

    public SkillLevelUpEvent(UUID playerId, Skill skill, int oldLevel, int newLevel) {
        this.playerId = playerId;
        this.skill = skill;
        this.oldLevel = oldLevel;
        this.newLevel = newLevel;
    }

    public UUID getPlayerId() { return playerId; }
    public Skill getSkill() { return skill; }
    public int getOldLevel() { return oldLevel; }
    public int getNewLevel() { return newLevel; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
