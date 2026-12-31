package io.github.ik4w4.lotus.skills.api.event;

import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

import java.util.UUID;

/**
 * Fired on the main thread after a delivery quest is collected: items
 * removed, claim marked, rewards paid. questId is the stable quest key
 * (e.g. "easy:OAK_LOG", "weekly:DIAMOND"). Not cancellable.
 */
public final class QuestCompleteEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();
    private final UUID playerId;
    private final String questId;
    private final long coinsReward;

    public QuestCompleteEvent(UUID playerId, String questId, long coinsReward) {
        this.playerId = playerId;
        this.questId = questId;
        this.coinsReward = coinsReward;
    }

    public UUID getPlayerId() { return playerId; }
    public String getQuestId() { return questId; }
    public long getCoinsReward() { return coinsReward; }

    @Override public HandlerList getHandlers() { return HANDLERS; }
    public static HandlerList getHandlerList() { return HANDLERS; }
}
