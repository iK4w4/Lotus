package io.github.ik4w4.lotus.core.level;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.api.event.LevelUpEvent;
import io.github.ik4w4.lotus.core.data.Database;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.data.PlayerStore;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.economy.EconomyService;
import org.bukkit.Bukkit;

import java.util.UUID;

/**
 * Lotus player Level (cap from config, default 120).
 * XP is a lifetime total; level derives from the curve, never stored apart.
 * Level-up prize coins are granted here so no module can double-pay
 * them. Natural XP, admin add and admin set all share one path: every
 * crossed level pays its prize exactly once ever, guarded by the
 * claimed high-water mark on PlayerData (set down then re-add pays
 * nothing twice). A LevelUpEvent fires once per crossed level after
 * XP and prizes apply, and the celebration hook fires once per grant.
 */
public final class LevelService {

    /** Outcome of a level grant, for messages/sounds in the caller. */
    public static final class LevelUpResult {
        public final int oldLevel;
        public final int newLevel;
        /** Prize coins actually granted (cap/cancel may reduce it). */
        public final long prizeCoins;
        /** Table total for the levels paid by this grant. */
        public final long prizeTableCoins;
        /** First/last level paid by this grant; 0/0 when none paid. */
        public final int firstPaidLevel;
        public final int lastPaidLevel;
        /** Claimed high-water mark before this grant. */
        public final int claimedBefore;
        public final double discountBefore;
        public final double discountAfter;
        /** Telekinesis newly unlocked by this grant (not a re-cross). */
        public final boolean telekinesisUnlocked;
        /** Difficulty coins multiplier the prize table was scaled by. */
        public final double coinsMultiplier;

        LevelUpResult(int oldLevel, int newLevel, long prizeCoins) {
            this(oldLevel, newLevel, prizeCoins, prizeCoins, 0, 0,
                    oldLevel, 0.0, 0.0, false, 1.0);
        }

        LevelUpResult(int oldLevel, int newLevel, long prizeCoins,
                      long prizeTableCoins, int firstPaidLevel,
                      int lastPaidLevel, int claimedBefore,
                      double discountBefore, double discountAfter,
                      boolean telekinesisUnlocked,
                      double coinsMultiplier) {
            this.oldLevel = oldLevel;
            this.newLevel = newLevel;
            this.prizeCoins = prizeCoins;
            this.prizeTableCoins = prizeTableCoins;
            this.firstPaidLevel = firstPaidLevel;
            this.lastPaidLevel = lastPaidLevel;
            this.claimedBefore = claimedBefore;
            this.discountBefore = discountBefore;
            this.discountAfter = discountAfter;
            this.telekinesisUnlocked = telekinesisUnlocked;
            this.coinsMultiplier = coinsMultiplier;
        }

        public boolean leveledUp() {
            return newLevel > oldLevel;
        }

        public int levelsGained() {
            return Math.max(0, newLevel - oldLevel);
        }
    }

    /**
     * Aggregated level-up hook: called ONCE per XP grant that crossed
     * at least one level, with the highest level reached and the total
     * prize actually granted. Must be fast and non-blocking (it runs
     * on the granting thread); schedule Bukkit effects yourself.
     */
    public interface CelebrationHandler {
        void celebrate(UUID uuid, String playerName, int oldLevel,
                       int newLevel, long prizeCoins);

        /**
         * Full-result form (summary data included); LevelService calls
         * this once per upward grant. Default delegates to the plain
         * form so existing handlers keep working.
         */
        default void celebrateResult(UUID uuid, String playerName,
                                     LevelUpResult result) {
            celebrate(uuid, playerName, result.oldLevel, result.newLevel,
                    result.prizeCoins);
        }
    }

    private final PlayerStore store;
    private final Database database;
    private final EconomyService economy;
    private volatile LevelCurve curve;
    private volatile int telekinesisUnlockLevel;
    private volatile CelebrationHandler celebrationHandler;

    public LevelService(PlayerStore store, Database database, EconomyService economy,
                        LevelCurve curve, int telekinesisUnlockLevel) {
        this.store = store;
        this.database = database;
        this.economy = economy;
        this.curve = curve;
        this.telekinesisUnlockLevel = telekinesisUnlockLevel;
    }

    public LevelCurve getCurve() {
        return curve;
    }

    /**
     * Live reload hook. Levels re-derive from stored XP under the new
     * curve; prizes are not retroactive (only future crossings pay).
     */
    public void setCurve(LevelCurve curve) {
        this.curve = curve;
    }

    public void setTelekinesisUnlockLevel(int level) {
        this.telekinesisUnlockLevel = level;
    }

    /** Aggregated celebration hook; null disables it. */
    public void setCelebrationHandler(CelebrationHandler handler) {
        this.celebrationHandler = handler;
    }

    public long getLevelXp(UUID uuid) {
        PlayerData data = store.get(uuid);
        return data == null ? 0L : data.getLevelXp();
    }

    public int getLevel(UUID uuid) {
        return curve.levelForXp(getLevelXp(uuid));
    }

    public double getDiscountPercent(UUID uuid) {
        return curve.discountPercentForLevel(getLevel(uuid));
    }

    /** Telekinesis unlock flag; the drop behaviour itself lives in LotusSkills. */
    public boolean hasTelekinesisUnlocked(UUID uuid) {
        return TelekinesisLine.unlocked(getLevel(uuid),
                telekinesisUnlockLevel);
    }

    public int getTelekinesisUnlockLevel() {
        return telekinesisUnlockLevel;
    }

    /**
     * Grant level XP. Negative or zero grants are ignored.
     * XP past max level is still recorded (progress display caps at max).
     */
    public LevelUpResult addLevelXp(UUID uuid, long amount, String reason) {
        PlayerData data = store.get(uuid);
        LevelCurve activeCurve = curve;
        if (data == null || amount <= 0L) {
            int level = data == null ? 1 : activeCurve.levelForXp(data.getLevelXp());
            return new LevelUpResult(level, level, 0L);
        }
        LevelUpResult result;
        String playerName;
        synchronized (data) {
            long before = data.getLevelXp();
            int oldLevel = activeCurve.levelForXp(before);
            long after = before > Long.MAX_VALUE - amount ? Long.MAX_VALUE : before + amount;
            data.setLevelXp(after);
            int newLevel = activeCurve.levelForXp(after);
            result = applyCrossing(uuid, data, activeCurve,
                    oldLevel, newLevel);
            playerName = data.getName();
        }
        celebrateOnce(uuid, playerName, result);
        return result;
    }

    /**
     * Admin set: put the player exactly at the start of {@code level}
     * (stored XP = cumulative XP for that level, clamped 1..max).
     * Setting UP pays every crossed level's prize exactly like a
     * natural grant (events per crossed level, celebration once,
     * summary data in the result), except levels already claimed
     * before a set-down never pay twice. Setting down/same pays
     * nothing and keeps the claimed mark, so re-adding is safe.
     */
    public LevelUpResult setLevel(UUID uuid, int level) {
        PlayerData data = store.get(uuid);
        LevelCurve activeCurve = curve;
        if (data == null) {
            return new LevelUpResult(1, 1, 0L);
        }
        int clamped = Math.max(1, Math.min(activeCurve.getMaxLevel(), level));
        LevelUpResult result;
        String playerName;
        synchronized (data) {
            int oldLevel = activeCurve.levelForXp(data.getLevelXp());
            data.setLevelXp(activeCurve.cumulativeXpForLevel(clamped));
            result = applyCrossing(uuid, data, activeCurve,
                    oldLevel, clamped);
            playerName = data.getName();
        }
        celebrateOnce(uuid, playerName, result);
        return result;
    }

    /**
     * Shared crossing path for natural XP / admin add / admin set.
     * Caller holds synchronized(data) and has already stored the new
     * XP. Pays prizes for crossed levels above the claimed mark,
     * advances the mark, saves, fires one LevelUpEvent per crossed
     * level. Downward/same: no pay, no events, claimed mark still
     * raised to the old level so a later re-add cannot double-pay a
     * legacy player whose mark was never recorded.
     */
    private LevelUpResult applyCrossing(UUID uuid, PlayerData data,
                                        LevelCurve activeCurve,
                                        int oldLevel, int newLevel) {
        int claimedBefore = Math.max(data.getClaimedLevel(), oldLevel);
        int firstPaid = 0;
        int lastPaid = 0;
        long table = 0L;
        long granted = 0L;
        // Prize bases are normal-preset; scale per level by the
        // difficulty coins multiplier like every other Lotus coin
        // reward (super-easy x2). Read live, never cached.
        LotusCoreApi api = LotusCoreApi.get();
        double coinsMult = api == null || api.difficulty() == null
                ? 1.0 : api.difficulty().coins;
        if (newLevel > claimedBefore) {
            firstPaid = Math.max(2, claimedBefore + 1);
            lastPaid = newLevel;
            for (int level = firstPaid; level <= lastPaid; level++) {
                table += Difficulty.scale(
                        activeCurve.prizeCoinsForLevel(level), coinsMult);
            }
            if (table > 0L) {
                granted = grantPrize(uuid, table);
            }
            if (lastPaid < firstPaid) {
                firstPaid = 0;
                lastPaid = 0;
            }
        }
        data.setClaimedLevel(Math.max(claimedBefore, newLevel));
        if (database != null) {
            database.savePlayerAsync(data);
        }
        for (int level = oldLevel + 1; level <= newLevel; level++) {
            fire(new LevelUpEvent(uuid, level - 1, level));
        }
        boolean telekinesis = claimedBefore < telekinesisUnlockLevel
                && newLevel >= telekinesisUnlockLevel
                && newLevel > oldLevel;
        return new LevelUpResult(oldLevel, newLevel, granted, table,
                firstPaid, lastPaid, claimedBefore,
                activeCurve.discountPercentForLevel(oldLevel),
                activeCurve.discountPercentForLevel(newLevel),
                telekinesis, coinsMult);
    }

    /** One aggregated celebration per upward grant, never per level. */
    private void celebrateOnce(UUID uuid, String playerName,
                               LevelUpResult result) {
        CelebrationHandler handler = celebrationHandler;
        if (handler != null && result.leveledUp()) {
            try {
                handler.celebrateResult(uuid, playerName, result);
            } catch (RuntimeException e) {
                // A broken celebration must never fail the grant.
            }
        }
    }

    /**
     * Admin add: raise the player by {@code levels} whole levels
     * through the normal XP path, so every crossed level pays its
     * prize coins (claimed-guarded, never twice) and fires
     * LevelUpEvent exactly as earned XP would.
     * XP already earned inside the current level counts, so the grant
     * is cumulativeXp(current + levels) - currentXp. At max level (or
     * levels &lt;= 0) this is a no-op.
     */
    public LevelUpResult addLevels(UUID uuid, int levels, String reason) {
        PlayerData data = store.get(uuid);
        LevelCurve activeCurve = curve;
        if (data == null || levels <= 0) {
            int level = data == null ? 1
                    : activeCurve.levelForXp(data.getLevelXp());
            return new LevelUpResult(level, level, 0L);
        }
        int current = activeCurve.levelForXp(data.getLevelXp());
        int target = Math.min(activeCurve.getMaxLevel(), current + levels);
        if (target <= current) {
            return new LevelUpResult(current, current, 0L);
        }
        long delta = activeCurve.cumulativeXpForLevel(target)
                - data.getLevelXp();
        if (delta <= 0L) {
            return new LevelUpResult(current, current, 0L);
        }
        return addLevelXp(uuid, delta, reason);
    }

    /**
     * Grant prize coins, reduced to what actually fits under the balance
     * cap / long overflow. Returns the amount really granted, so a cap
     * or a CoinsChangeEvent cancellation is never reported as paid.
     */
    private long grantPrize(UUID uuid, long prize) {
        if (economy == null || prize <= 0L) {
            return 0L;
        }
        // Pre-clamp so the reported prize is the amount that lands
        // (addCoins also clamps; a balance over the cap gets 0 and
        // is never wiped down).
        long before = economy.getBalance(uuid);
        long fits = CoinMath.clampedAddAmount(before,
                prize, economy.getMaxBalance());
        if (fits > 0L
                && economy.addCoinsSync(uuid, fits, "level-prize")
                        == CoinMath.Result.OK) {
            // Measure, don't assume: an external (vault-external)
            // balance can carry a fraction, so the exact cap room
            // can be one coin less than the floored pre-clamp.
            return Math.max(0L, economy.getBalance(uuid) - before);
        }
        return 0L;
    }

    private static void fire(LevelUpEvent event) {
        try {
            Bukkit.getPluginManager().callEvent(event);
        } catch (RuntimeException e) {
            // No server (unit context): no listeners to honour. Bukkit
            // logs listener exceptions itself without propagating them.
        }
    }
}
