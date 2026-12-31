package io.github.ik4w4.lotus.core.data;

import java.util.UUID;

/**
 * In-memory player record. The cache is authoritative while the server runs;
 * every mutation is written through to SQLite on the async writer thread.
 * Mutations are synchronized on the instance so economy operations are atomic.
 */
public final class PlayerData {

    private final UUID uuid;
    private String name;
    private long coins;
    private long levelXp;
    /**
     * Highest level whose prize has been paid (claimed high-water
     * mark). Prizes pay only for levels above this, so admin
     * set-down then re-add can never double-pay. 0 = legacy/unknown:
     * LevelService then treats the current level as claimed.
     */
    private int claimedLevel;
    private final long firstJoin;
    private long lastJoin;

    public PlayerData(UUID uuid, String name, long coins, long levelXp,
                      long firstJoin, long lastJoin) {
        this(uuid, name, coins, levelXp, firstJoin, lastJoin, 0);
    }

    public PlayerData(UUID uuid, String name, long coins, long levelXp,
                      long firstJoin, long lastJoin, int claimedLevel) {
        this.uuid = uuid;
        this.name = name;
        this.coins = Math.max(0L, coins);
        this.levelXp = Math.max(0L, levelXp);
        this.firstJoin = firstJoin;
        this.lastJoin = lastJoin;
        this.claimedLevel = Math.max(0, claimedLevel);
    }

    public UUID getUuid() {
        return uuid;
    }

    public synchronized String getName() {
        return name;
    }

    public synchronized void setName(String name) {
        this.name = name;
    }

    public synchronized long getCoins() {
        return coins;
    }

    public synchronized void setCoins(long coins) {
        this.coins = Math.max(0L, coins);
    }

    public synchronized long getLevelXp() {
        return levelXp;
    }

    public synchronized void setLevelXp(long levelXp) {
        this.levelXp = Math.max(0L, levelXp);
    }

    public synchronized int getClaimedLevel() {
        return claimedLevel;
    }

    /** Claimed mark only ever moves up. */
    public synchronized void setClaimedLevel(int claimedLevel) {
        this.claimedLevel = Math.max(this.claimedLevel,
                Math.max(0, claimedLevel));
    }

    public long getFirstJoin() {
        return firstJoin;
    }

    public synchronized long getLastJoin() {
        return lastJoin;
    }

    public synchronized void setLastJoin(long lastJoin) {
        this.lastJoin = lastJoin;
    }
}
