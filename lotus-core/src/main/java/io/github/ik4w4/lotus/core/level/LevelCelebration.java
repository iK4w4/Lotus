package io.github.ik4w4.lotus.core.level;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.config.CoreConfig;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Level-up celebration: one aggregated celebration per XP grant, even
 * when the grant crosses several levels (highest level reached, total
 * prize). LevelService calls {@link #celebrate} once per grant; the
 * per-level LevelUpEvents still fire individually for listeners.
 *
 * Everything is config celebration.* (live on /lotus reload) and text
 * is messages.yml levelup-*: chat broadcast to everyone, a bigger
 * banner when a milestone level (default 10/25/50/75/100/120) is
 * crossed, title/subtitle, actionbar prize, sound and a particle
 * burst for the player. Offline players still get the broadcast;
 * title/sound/particles need them online.
 */
public final class LevelCelebration implements LevelService.CelebrationHandler {

    /** Pure celebration decision for one aggregated grant. */
    public static final class Plan {
        public final int oldLevel;
        /** Highest level reached; the level shown everywhere. */
        public final int newLevel;
        public final int levelsGained;
        public final long prizeCoins;
        /** Milestone levels crossed by this grant, ascending. */
        public final List<Integer> milestonesCrossed;

        Plan(int oldLevel, int newLevel, long prizeCoins,
             List<Integer> milestonesCrossed) {
            this.oldLevel = oldLevel;
            this.newLevel = newLevel;
            this.levelsGained = Math.max(0, newLevel - oldLevel);
            this.prizeCoins = prizeCoins;
            this.milestonesCrossed = Collections.unmodifiableList(
                    new ArrayList<Integer>(milestonesCrossed));
        }

        public boolean milestone() {
            return !milestonesCrossed.isEmpty();
        }
    }

    private final LotusCorePlugin plugin;
    private final Messages messages;

    public LevelCelebration(LotusCorePlugin plugin, Messages messages) {
        this.plugin = plugin;
        this.messages = messages;
    }

    /**
     * Aggregate one grant: milestones in (oldLevel, newLevel] count as
     * crossed, so a 9 -&gt; 12 jump still banners the level-10
     * milestone while showing level 12.
     */
    public static Plan plan(int oldLevel, int newLevel, long prizeCoins,
                            List<Integer> milestones) {
        List<Integer> crossed = new ArrayList<Integer>();
        if (milestones != null) {
            for (Integer milestone : milestones) {
                if (milestone != null && milestone.intValue() > oldLevel
                        && milestone.intValue() <= newLevel
                        && !crossed.contains(milestone)) {
                    crossed.add(milestone);
                }
            }
            Collections.sort(crossed);
        }
        return new Plan(oldLevel, newLevel, prizeCoins, crossed);
    }

    /**
     * Aggregate several consecutive grant results into one plan
     * (highest level, summed prize). Empty list = no celebration.
     */
    public static Plan aggregate(List<LevelService.LevelUpResult> results,
                                 List<Integer> milestones) {
        if (results == null || results.isEmpty()) {
            return null;
        }
        int oldLevel = results.get(0).oldLevel;
        int newLevel = oldLevel;
        long prize = 0L;
        for (LevelService.LevelUpResult result : results) {
            newLevel = Math.max(newLevel, result.newLevel);
            prize += result.prizeCoins;
        }
        if (newLevel <= oldLevel) {
            return null;
        }
        return plan(oldLevel, newLevel, prize, milestones);
    }

    @Override
    public void celebrate(UUID uuid, String playerName, int oldLevel,
                          int newLevel, long prizeCoins) {
        celebrateResult(uuid, playerName, new LevelService.LevelUpResult(
                oldLevel, newLevel, prizeCoins));
    }

    @Override
    public void celebrateResult(UUID uuid, String playerName,
                                final LevelService.LevelUpResult result) {
        if (!result.leveledUp()) {
            return;
        }
        // XP can be granted off the main thread; Bukkit effects cannot.
        if (Bukkit.isPrimaryThread()) {
            celebrateNow(uuid, playerName, result);
        } else {
            Bukkit.getScheduler().runTask(plugin, new Runnable() {
                @Override
                public void run() {
                    celebrateNow(uuid, playerName, result);
                }
            });
        }
    }

    private void celebrateNow(UUID uuid, String playerName,
                              LevelService.LevelUpResult result) {
        int oldLevel = result.oldLevel;
        int newLevel = result.newLevel;
        long prizeCoins = result.prizeCoins;
        CoreConfig config = plugin.coreConfig();
        if (config == null || !config.celebrationEnabled) {
            return;
        }
        Plan plan = plan(oldLevel, newLevel, prizeCoins,
                config.celebrationMilestones);
        String currency = config.currencyName;
        Object[] values = {
                "player", playerName,
                "level", Integer.toString(plan.newLevel),
                "old_level", Integer.toString(plan.oldLevel),
                "levels", Integer.toString(plan.levelsGained),
                "prize", CoinMath.format(plan.prizeCoins),
                "currency", currency,
                "milestone", plan.milestone()
                        ? Integer.toString(plan.milestonesCrossed
                                .get(plan.milestonesCrossed.size() - 1))
                        : Integer.toString(plan.newLevel)};
        if (plan.milestone() && config.celebrationMilestoneBroadcast) {
            for (String line : messages.getList("levelup-milestone", values)) {
                AdventureText.broadcast(line);
            }
        } else if (config.celebrationBroadcast) {
            AdventureText.broadcast(messages.get("levelup-broadcast", values));
        }
        Player player = Bukkit.getPlayer(uuid);
        if (player == null) {
            return;
        }
        // Multi-level grant: readable summary for the player (header,
        // total, per-level/grouped prizes, discount, Telekinesis).
        // Single level keeps broadcast/title/actionbar only.
        if (result.levelsGained() >= 2) {
            for (String line : LevelSummary.render(messages, result,
                    currency, config.curve, true)) {
                AdventureText.send(player, line);
            }
        }
        if (config.celebrationTitle) {
            AdventureText.title(player, messages.get("levelup-title", values),
                    messages.get("levelup-subtitle", values), 10, 60, 20);
        }
        if (config.celebrationActionbar) {
            AdventureText.actionBar(player,
                    messages.get("levelup-actionbar", values));
        }
        if (config.celebrationSound != null) {
            player.playSound(player.getLocation(), config.celebrationSound,
                    config.soundVolume, config.soundPitch);
        }
        if (config.celebrationParticles && config.celebrationParticle != null
                && config.celebrationParticleCount > 0) {
            player.getWorld().spawnParticle(config.celebrationParticle,
                    player.getLocation().add(0.0, 1.0, 0.0),
                    config.celebrationParticleCount,
                    0.5, 0.8, 0.5, 0.1);
        }
    }
}
