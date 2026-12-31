package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.chance.api.event.GambleBetEvent;
import io.github.ik4w4.lotus.chance.api.event.GambleSettleEvent;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.entity.Player;

import java.util.Calendar;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Gambling with in-game Coins only. No real money, no purchases,
 * no cash-out: bets come from the LotusCore coin balance and
 * payouts return to it. Bets and payouts are NEVER scaled by the
 * difficulty coins multiplier or Coin Boost (ChanceMath takes no
 * multiplier input at all).
 *
 * Bet flow (journal-first, exactly-once payout):
 *   1. validate (toggle, world, bet range/step, cooldown, daily
 *      loss limit, balance, max-balance headroom)
 *   2. roll the outcome and fix the payout
 *   3. reserve the journal row PREPARED (memory + bounded async
 *      queue; refused up front when the queue is full, before
 *      any Coins move - the main thread never waits on disk)
 *   4. jackpot only: claim/feed the pool, write final payout
 *   5. deduct the bet from Core economy
 *   6. mark the journal FUNDED (queued write, same order)
 *   7. GUI animates, then settle() claims FUNDED -> SETTLED and
 *      pays. Quit settles immediately; join recovery settles any
 *      FUNDED row left by a crash; PREPARED rows refund only when
 *      the Core ledger proves the bet was deducted, else void;
 *      disable settles everything FUNDED.
 * The outcome is decided at placement and stored in the journal
 * detail, so disconnecting mid-animation changes nothing.
 *
 * Responsible-play defaults: per-game cooldown, daily net-loss
 * limit (a bet that could push today's net loss past the limit is
 * refused), bet min/max per game, admin toggle per game (config
 * gamble.games.<id>.enabled, overridden live by
 * /lotus chance admin gamble <game> on|off, persisted in chance.db).
 */
public final class GambleService {
    /** A placed, funded bet ready for the animation GUI. */
    public static final class PlacedBet {
        public long journalId;
        public String game;
        public long bet;
        public long payout;
        /** coinflip: "heads"/"tails" result (+",pity" on a streak
         *  refund); dice: "d1,d2,seven|double"; slots: "a,b,c"
         *  symbol ids; roulette: rolled number; jackpot: win/lose. */
        public String detail = "";
        public String choice = "";
        public boolean won() { return payout > bet; }
    }

    private final LotusChancePlugin plugin;
    private final ChanceService service;
    private final ChanceStore store;
    private volatile ChanceConfig config;
    private final Random random = new Random();
    private final Map<String, Long> lastPlay = new HashMap<String, Long>();
    /** uuid -> {loss streak, smallest bet that built it}. The
     *  refund is capped at that smallest bet (anti-farm). */
    private final Map<UUID, long[]> coinflipLossStreak =
            new HashMap<UUID, long[]>();

    public GambleService(LotusChancePlugin plugin, ChanceService service,
                         ChanceStore store, ChanceConfig config) {
        this.plugin = plugin;
        this.service = service;
        this.store = store;
        this.config = config;
    }

    public ChanceConfig config() { return config; }
    public void reload(ChanceConfig newConfig) { this.config = newConfig; }

    private LotusCoreApi api() { return LotusCoreApi.get(); }

    /** Admin toggle override (chance.db) wins over config. */
    public boolean gameEnabled(String game) {
        ChanceConfig.Game g = config.game(game);
        if (g == null || !config.gambleEnabled) return false;
        Boolean override = store.metaBool("gamble." + game + ".enabled");
        return override == null ? g.enabled : override.booleanValue();
    }

    public void setGameEnabled(String game, boolean enabled) {
        store.setMetaBool("gamble." + game + ".enabled", enabled);
    }

    /** Overall gate with a player-facing reason. True = allowed.
     *  Both toggle layers apply: features.gamble +
     *  world-blacklists.gamble (ChanceSettings) AND
     *  gamble.enabled + gamble.world-blacklist (ChanceConfig). */
    public boolean gate(Player player) {
        if (!service.gate(player, "gamble")) return false;
        if (!config.gambleEnabled) {
            service.send(player, "feature-disabled");
            service.playSound(player, "error");
            return false;
        }
        if (ChanceValidate.worldBlocked(config.gambleWorldBlacklist,
                player.getWorld().getName())) {
            service.send(player, "world-blocked");
            service.playSound(player, "error");
            return false;
        }
        return true;
    }

    /** Wealth tier row for a balance, or null (base limits). */
    public long[] wealthTier(long balance) {
        return wealthTier(config, balance);
    }

    /** Highest tier row a wealth value reaches, or null. Rows are
     *  merged/sorted at config load; the scan takes the highest
     *  matching threshold even if a custom table is unsorted. */
    static long[] wealthTier(ChanceConfig config, long wealth) {
        long[] best = null;
        for (long[] row : config.wealthTiers) {
            if (wealth >= row[0]
                    && (best == null || row[0] >= best[0])) {
                best = row;
            }
        }
        return best;
    }

    /**
     * Effective max bet for a balance: the highest of the game's
     * config max, the wealth-tier max and the smooth wealth scale
     * (balance / 10), then capped so the best payout fits the
     * balance cap (RTP exact). An old live config (game max or
     * tier table stuck at 1M) can no longer cap a wealthy player:
     * balance 100M -> max bet 10M in every game, roulette too.
     */
    static long maxBetFor(ChanceConfig config, String game,
                          long balance, long balanceCap) {
        ChanceConfig.Game g = config.game(game);
        if (g == null) return 0L;
        long max = g.maxBet;
        long[] tier = wealthTier(config, balance);
        if (tier != null) max = Math.max(max, tier[1]);
        max = Math.max(max, ChanceMath.wealthScaledMaxBet(balance));
        long capMax = ChanceMath.maxBetForCap(balanceCap, game);
        if (capMax > 0) max = Math.min(max, capMax);
        return max;
    }

    public long effectiveMaxBet(Player player, String game) {
        long cap = api() == null ? 0L
                : api().economy().getMaxBalance();
        return maxBetFor(config, game, balance(player), cap);
    }

    /**
     * Bet cap every enabled game accepts (smallest effective max).
     * Hub presets / percent presets / +/- step use this, never one
     * game's max, so a preset selected on the hub is placeable in
     * coinflip, dice, slots, roulette and jackpot alike.
     */
    public long commonMaxBet(Player player) {
        long[] maxes = new long[ChanceMath.GAMES.length];
        int n = 0;
        for (String game : ChanceMath.GAMES) {
            if (gameEnabled(game)) {
                maxes[n++] = effectiveMaxBet(player, game);
            }
        }
        if (n == 0) {
            for (String game : ChanceMath.GAMES) {
                maxes[n++] = effectiveMaxBet(player, game);
            }
        }
        long[] used = new long[n];
        System.arraycopy(maxes, 0, used, 0, n);
        return ChanceMath.commonMaxBet(used);
    }

    /** Selected bet clamped into this game's exact [min, max]. */
    public long clampBetForGame(Player player, String game,
                                long bet) {
        ChanceConfig.Game g = config.game(game);
        if (g == null) return bet;
        return ChanceMath.clampBet(bet, g.minBet,
                effectiveMaxBet(player, game), g.step);
    }

    /**
     * Wealth basis for today's daily limits (see
     * ChanceMath.wealthBasis): losses today do not shrink it.
     */
    public long wealthBasis(Player player) {
        return ChanceMath.wealthBasis(balance(player),
                dailyNetLoss(player.getUniqueId()),
                openExposure(player.getUniqueId()));
    }

    /**
     * Effective daily net-loss limit: highest of base, wealth tier
     * and wealth basis / 2. Base 0 = limit off, stays off at every
     * wealth (scaling never re-enables an admin-disabled limit).
     */
    static long dailyLossLimitFor(ChanceConfig config, long balance,
                                  long netLossToday,
                                  long openExposure) {
        if (config.dailyLossLimit <= 0) return 0L;
        long basis = ChanceMath.wealthBasis(balance, netLossToday,
                openExposure);
        long limit = Math.max(config.dailyLossLimit,
                ChanceMath.wealthScaledDailyLossLimit(basis));
        long[] tier = wealthTier(config, basis);
        if (tier != null) limit = Math.max(limit, tier[2]);
        return limit;
    }

    /** Effective daily wager limit: base / tier / 5*basis/2. */
    static long dailyWagerLimitFor(ChanceConfig config, long balance,
                                   long netLossToday,
                                   long openExposure) {
        if (config.dailyWagerLimit <= 0) return 0L;
        long basis = ChanceMath.wealthBasis(balance, netLossToday,
                openExposure);
        long limit = Math.max(config.dailyWagerLimit,
                ChanceMath.wealthScaledDailyWagerLimit(basis));
        long[] tier = wealthTier(config, basis);
        if (tier != null) limit = Math.max(limit, tier[3]);
        return limit;
    }

    public long effectiveDailyLossLimit(Player player) {
        return dailyLossLimitFor(config, balance(player),
                dailyNetLoss(player.getUniqueId()),
                openExposure(player.getUniqueId()));
    }

    public long effectiveDailyWagerLimit(Player player) {
        return dailyWagerLimitFor(config, balance(player),
                dailyNetLoss(player.getUniqueId()),
                openExposure(player.getUniqueId()));
    }

    public long balance(Player player) {
        return api() == null ? 0L
                : api().economy().getBalance(player.getUniqueId());
    }

    public long jackpotPool() {
        return store.jackpotPool(config.jackpotSeed);
    }

    public Map<String, ChanceStore.Stats> stats(UUID uuid) {
        return store.stats(uuid);
    }

    public long dailyNetLoss(UUID uuid) {
        return store.dailyNetLoss(uuid, today());
    }
    public long dailyWagered(UUID uuid) {
        return store.dailyWagered(uuid, today());
    }
    /** Signed gamble net today (returned - wagered). */
    public long dailyNet(UUID uuid) {
        return store.gambleNetToday(uuid, today());
    }

    /** Worst-case loss on this player's unsettled journal rows. */
    public long openExposure(UUID uuid) {
        java.util.List<ChanceStore.JournalEntry> open =
                store.openJournal(uuid);
        long[] bets = new long[open.size()];
        long[] payouts = new long[open.size()];
        for (int i = 0; i < open.size(); i++) {
            bets[i] = open.get(i).bet;
            payouts[i] = open.get(i).payout;
        }
        return ChanceMath.openBetExposure(bets, payouts);
    }

    /** Sum of bets on unsettled journal rows (wager exposure). */
    public long openWagered(UUID uuid) {
        long total = 0L;
        for (ChanceStore.JournalEntry e : store.openJournal(uuid)) {
            total += e.bet;
        }
        return total;
    }

    static int today() { return dayOf(System.currentTimeMillis()); }

    static int dayOf(long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return cal.get(Calendar.YEAR) * 10000
                + (cal.get(Calendar.MONTH) + 1) * 100
                + cal.get(Calendar.DAY_OF_MONTH);
    }

    /** Cooldown remaining for a game, ms (0 = ready). */
    public long cooldownLeftMs(Player player, String game) {
        ChanceConfig.Game g = config.game(game);
        if (g == null) return 0L;
        Long last = lastPlay.get(player.getUniqueId() + ":" + game);
        return ChanceMath.cooldownLeftMs(
                last == null ? 0L : last.longValue(),
                System.currentTimeMillis(), g.cooldownMs);
    }

    /**
     * Place a bet. choice: coinflip "heads"/"tails", dice
     * "seven"/"double", roulette "0".."36", slots/jackpot
     * ignored. Invalid choices are refused, never defaulted.
     * Returns the funded
     * bet for animation, or null (reason already messaged).
     */
    public PlacedBet placeBet(Player player, String game, long bet,
                              String choice) {
        if (!gate(player)) return null;
        ChanceConfig.Game g = config.game(game);
        if (g == null || !gameEnabled(game)) {
            service.send(player, "gamble-game-disabled",
                    "game", gameName(game));
            service.playSound(player, "error");
            return null;
        }
        long effMax = effectiveMaxBet(player, game);
        if (!ChanceMath.validBet(bet, g.minBet, effMax, g.step)) {
            service.send(player, "gamble-bad-bet",
                    "game", gameName(game),
                    "amount", CoinMath.format(bet),
                    "min", CoinMath.format(g.minBet),
                    "max", CoinMath.format(effMax),
                    "step", CoinMath.format(g.step));
            service.playSound(player, "error");
            return null;
        }
        if (!ChanceMath.validChoice(game, choice)) {
            service.send(player, "gamble-bad-bet",
                    "game", gameName(game),
                    "amount", CoinMath.format(bet),
                    "min", CoinMath.format(g.minBet),
                    "max", CoinMath.format(effMax),
                    "step", CoinMath.format(g.step));
            service.playSound(player, "error");
            return null;
        }
        long cooldown = cooldownLeftMs(player, game);
        if (cooldown > 0) {
            service.send(player, "gamble-cooldown",
                    "game", gameName(game),
                    "seconds", String.valueOf(
                            (cooldown + 999L) / 1000L));
            service.playSound(player, "error");
            return null;
        }
        long netLoss = dailyNetLoss(player.getUniqueId())
                + openExposure(player.getUniqueId());
        long lossLimit = effectiveDailyLossLimit(player);
        if (!ChanceMath.dailyLossAllows(netLoss, bet, lossLimit)) {
            service.send(player, "gamble-daily-limit",
                    "amount", CoinMath.format(netLoss),
                    "limit", CoinMath.format(lossLimit));
            service.playSound(player, "error");
            return null;
        }
        long wagered = dailyWagered(player.getUniqueId())
                + openWagered(player.getUniqueId());
        long wagerLimit = effectiveDailyWagerLimit(player);
        if (!ChanceMath.dailyWagerAllows(wagered, bet, wagerLimit)) {
            service.send(player, "gamble-daily-wager-limit",
                    "amount", CoinMath.format(wagered),
                    "limit", CoinMath.format(wagerLimit));
            service.playSound(player, "error");
            return null;
        }
        if (api() == null || balance(player) < bet) {
            service.send(player, "not-enough",
                    "price", CoinMath.format(bet),
                    "amount", "1", "item", gameName(game));
            service.playSound(player, "error");
            return null;
        }
        // Cap headroom BEFORE the roll, worst case: a bet whose
        // best payout cannot fit under the balance cap is refused
        // up front, so no winning roll is ever refused/clamped
        // (RTP exact at every wealth level).
        long cap = api().economy().getMaxBalance();
        if (cap > 0L) {
            long worst = ChanceMath.GAME_JACKPOT.equals(game)
                    ? jackpotPool() + ChanceMath.jackpotContribution(bet)
                    : ChanceMath.payoutFor(bet,
                            ChanceMath.maxMultiplier(game));
            long headroom = cap - (balance(player) - bet);
            if (worst > headroom) {
                service.send(player, "gamble-max-balance",
                        "game", gameName(game));
                service.playSound(player, "error");
                return null;
            }
        }
        if (!service.actionGuard(player)) return null;
        GambleBetEvent betEvent = new GambleBetEvent(
                player.getUniqueId(), game, bet);
        org.bukkit.Bukkit.getPluginManager().callEvent(betEvent);
        if (betEvent.isCancelled()) return null;

        // Roll now; the journal fixes outcome + payout pre-animation.
        PlacedBet placed = new PlacedBet();
        placed.game = game;
        placed.bet = bet;
        placed.choice = choice == null ? "" : choice;
        boolean jackpotWin = false;
        // Coin-flip streak state after this bet, applied only
        // once the bet is funded: a refused/failed bet must not
        // build or consume protection it never paid for.
        long[] streakAfter = null;
        if (ChanceMath.GAME_COINFLIP.equals(game)) {
            boolean heads = random.nextBoolean();
            boolean pickedHeads = !"tails".equals(placed.choice);
            boolean win = heads == pickedHeads;
            placed.detail = heads ? "heads" : "tails";
            long[] state = coinflipLossStreak.get(
                    player.getUniqueId());
            int streak = state == null ? 0 : (int) state[0];
            long streakMin = state == null ? bet : state[1];
            long refund = ChanceMath.coinflipRefundAmount(bet,
                    streak, config.coinflipStreakProtection, win,
                    streakMin);
            if (refund > 0) {
                placed.payout = refund; // capped refund, never profit
                placed.detail = placed.detail + ",pity";
                streakAfter = new long[]{0L, 0L};
            } else {
                placed.payout = win ? ChanceMath.payoutFor(
                        bet, ChanceMath.COINFLIP_MULTIPLIER) : 0L;
                streakAfter = win ? new long[]{0L, 0L}
                        : new long[]{streak + 1L,
                                Math.min(streakMin, bet)};
            }
        } else if (ChanceMath.GAME_DICE.equals(game)) {
            int d1 = 1 + random.nextInt(6);
            int d2 = 1 + random.nextInt(6);
            boolean seven = !"double".equals(placed.choice);
            placed.detail = d1 + "," + d2 + ","
                    + (seven ? "seven" : "double");
            boolean win = seven ? ChanceMath.diceSevenWins(d1 + d2)
                    : ChanceMath.diceDoubleWins(d1, d2);
            placed.payout = win
                    ? ChanceMath.payoutFor(bet, ChanceMath.DICE_MULTIPLIER)
                    : 0L;
        } else if (ChanceMath.GAME_SLOTS.equals(game)) {
            int a = ChanceMath.slotSymbol(random.nextInt(
                    ChanceMath.SLOT_STOPS));
            int b = ChanceMath.slotSymbol(random.nextInt(
                    ChanceMath.SLOT_STOPS));
            int c = ChanceMath.slotSymbol(random.nextInt(
                    ChanceMath.SLOT_STOPS));
            placed.detail = a + "," + b + "," + c;
            placed.payout = ChanceMath.payoutFor(
                    bet, ChanceMath.slotMultiplier(a, b, c));
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            int rolled = random.nextInt(ChanceMath.ROULETTE_NUMBERS);
            int picked = ChanceValidate.parseInt(placed.choice, 7);
            placed.detail = String.valueOf(rolled);
            placed.payout = ChanceMath.rouletteWins(rolled, picked)
                    ? ChanceMath.payoutFor(
                            bet, ChanceMath.ROULETTE_MULTIPLIER)
                    : 0L;
        } else if (ChanceMath.GAME_JACKPOT.equals(game)) {
            jackpotWin = ChanceMath.jackpotWins(random.nextDouble());
            placed.detail = jackpotWin ? "win" : "lose";
            placed.payout = 0L; // fixed by the pool claim below
        } else {
            return null;
        }

        // Max-balance headroom: never take a bet whose payout the
        // cap would clamp. Jackpot payout is pool + contribution.
        // Overflow-safe: compare headroom, never sum huge balances;
        // max <= 0 means no cap. A balance already over the cap has
        // no headroom, so the bet is refused, balance untouched.
        long maxPayout = ChanceMath.GAME_JACKPOT.equals(game)
                ? jackpotPool() + ChanceMath.jackpotContribution(bet)
                : placed.payout;
        long maxBalance = api().economy().getMaxBalance();
        long afterBet = balance(player) - bet;
        if (maxBalance > 0L && (afterBet >= maxBalance
                ? maxPayout > 0L
                : maxPayout > maxBalance - afterBet)) {
            service.send(player, "gamble-max-balance",
                    "game", gameName(game));
            service.playSound(player, "error");
            return null;
        }

        long journalId = store.journalPrepare(player.getUniqueId(), game,
                bet, placed.payout, placed.detail);
        if (journalId < 0) {
            service.send(player, "gamble-unavailable");
            service.playSound(player, "error");
            return null;
        }
        placed.journalId = journalId;

        long poolBefore = -1L;
        if (ChanceMath.GAME_JACKPOT.equals(game)) {
            poolBefore = jackpotPool();
            long poolPayout = store.jackpotPlay(config.jackpotSeed,
                    ChanceMath.jackpotContribution(bet), jackpotWin,
                    journalId);
            placed.payout = poolPayout < 0 ? 0L : poolPayout;
            if (!store.journalSetPayout(journalId, placed.payout)) {
                store.setJackpotPool(poolBefore);
                store.journalVoid(journalId);
                service.send(player, "gamble-unavailable");
                service.playSound(player, "error");
                return null;
            }
        }

        CoinMath.Result deducted = api().economy().removeCoins(
                player.getUniqueId(), bet, "gamble-" + game + "-" + journalId);
        if (deducted != CoinMath.Result.OK) {
            if (poolBefore >= 0) store.setJackpotPool(poolBefore);
            store.journalVoid(journalId);
            service.send(player, "not-enough",
                    "price", CoinMath.format(bet),
                    "amount", "1", "item", gameName(game));
            service.playSound(player, "error");
            return null;
        }
        if (!store.journalFund(journalId)) {
            // Bet deducted but journal not funded: refund in full
            // and void, rather than risk an unpayable outcome.
            api().economy().addCoinsSync(player.getUniqueId(), bet,
                    "gamble-refund-" + game);
            if (poolBefore >= 0) store.setJackpotPool(poolBefore);
            store.journalVoid(journalId);
            service.send(player, "gamble-unavailable");
            service.playSound(player, "error");
            return null;
        }
        if (streakAfter != null) {
            coinflipLossStreak.put(player.getUniqueId(), streakAfter);
        }
        lastPlay.put(player.getUniqueId() + ":" + game,
                Long.valueOf(System.currentTimeMillis()));
        return placed;
    }

    /**
     * Settle one journal row exactly once and pay the payout.
     * Returns the settled entry, or null when another path already
     * settled/voided it. Safe from animation end, quit, join
     * recovery and disable, in any order.
     */
    public ChanceStore.JournalEntry settle(long journalId) {
        ChanceStore.JournalEntry entry = store.journalEntry(journalId);
        if (entry == null) return null;
        if (entry.payout > 0 && api() != null
                && ChanceMath.journalCanSettle(entry.status)) {
            // Balance may have risen during the animation: paying
            // now would clamp at max-balance and lose the rest.
            // Leave the row FUNDED; join recovery / next settle
            // pays it whole once there is headroom.
            long maxBalance = api().economy().getMaxBalance();
            long balance = api().economy().getBalance(entry.uuid);
            if (maxBalance > 0 && (balance >= maxBalance
                    || entry.payout > maxBalance - balance)) {
                Player online = org.bukkit.Bukkit.getPlayer(entry.uuid);
                if (online != null) {
                    service.send(online, "gamble-payout-pending",
                            "game", gameName(entry.game),
                            "amount", CoinMath.format(entry.bet),
                            "payout", CoinMath.format(entry.payout));
                }
                return null;
            }
        }
        long playsBefore = store.session(entry.uuid).plays;
        ChanceStore.JournalEntry claimed =
                store.journalSettle(journalId, dayOf(entry.createdMs));
        if (claimed == null) return null;
        store.recordGambleSession(claimed.uuid, claimed.bet,
                claimed.payout);
        if (claimed.payout > 0 && api() != null) {
            CoinMath.Result paid = api().economy().addCoinsSync(
                    claimed.uuid, claimed.payout,
                    "gamble-payout-" + claimed.game);
            if (paid != CoinMath.Result.OK) {
                plugin.getLogger().severe("Gambling payout failed for "
                        + claimed.uuid + " journal " + claimed.id
                        + " payout " + claimed.payout + ": " + paid
                        + " (journal settled; pay manually if owed).");
            }
        }
        org.bukkit.Bukkit.getPluginManager().callEvent(
                new GambleSettleEvent(claimed.uuid, claimed.game,
                        claimed.bet, claimed.payout));
        Player online = org.bukkit.Bukkit.getPlayer(claimed.uuid);
        if (online != null && online.isOnline()) {
            service.maybeRealityCheck(online, playsBefore);
            service.warnDailyLimits(online);
        }
        return claimed;
    }

    /**
     * Join recovery: PREPARED rows are refunded then voided. A crash
     * between bet deduction (Core DB) and journal FUNDED (chance DB)
     * cannot be distinguished from crash-before-deduction across two
     * SQLite files, so the player-safe side wins: refund the bet,
     * never pay the rolled outcome. The window is milliseconds and
     * only a server crash/disable can leave a PREPARED row.
     * FUNDED rows settle and tell the player.
     */
    public int recover(Player player) {
        int settled = 0;
        for (ChanceStore.JournalEntry entry
                : store.openJournal(player.getUniqueId())) {
            if (ChanceMath.journalCanVoid(entry.status)) {
                refundPrepared(entry);
            } else if (ChanceMath.journalCanSettle(entry.status)) {
                ChanceStore.JournalEntry paid = settle(entry.id);
                if (paid != null) {
                    settled++;
                    service.send(player, "gamble-pending",
                            "game", gameName(paid.game),
                            "amount", CoinMath.format(paid.bet),
                            "payout", CoinMath.format(paid.payout));
                }
            }
        }
        return settled;
    }

    /**
     * Refund a PREPARED bet only when its deduction reached the
     * Core ledger (reason gamble-<game>-<journalId>), then void.
     * A crash before deduction leaves no ledger row and an intact
     * balance; refunding then would mint the bet. A crash after
     * deduction but before the ledger write also leaves the
     * persisted balance intact (same writer queue, ledger first),
     * so the ledger is the exact witness either way.
     */
    private void refundPrepared(ChanceStore.JournalEntry entry) {
        boolean deducted = api() != null && api().economy()
                .hasLedgerDebit(entry.uuid,
                        "gamble-" + entry.game + "-" + entry.id);
        if (entry.bet > 0 && deducted) {
            CoinMath.Result refunded = api().economy().addCoinsSync(
                    entry.uuid, entry.bet,
                    "gamble-refund-recovery-" + entry.id);
            if (refunded != CoinMath.Result.OK) {
                plugin.getLogger().severe("Gambling PREPARED refund "
                        + "failed for " + entry.uuid + " journal "
                        + entry.id + " bet " + entry.bet + ": " + refunded
                        + " (row voided; refund manually if deducted).");
            }
        }
        store.journalVoid(entry.id);
    }

    /** Disable: settle FUNDED rows, refund+void PREPARED rows. */
    public void settleAll() {
        for (ChanceStore.JournalEntry entry : store.openJournalAll()) {
            if (ChanceMath.journalCanVoid(entry.status)) {
                refundPrepared(entry);
            } else if (ChanceMath.journalCanSettle(entry.status)) {
                settle(entry.id);
            }
        }
    }

    public static String gameName(String game) {
        if (ChanceMath.GAME_COINFLIP.equals(game)) return "Coin Flip";
        if (ChanceMath.GAME_DICE.equals(game)) return "Dice";
        if (ChanceMath.GAME_SLOTS.equals(game)) return "Slots";
        if (ChanceMath.GAME_ROULETTE.equals(game)) return "Roulette";
        if (ChanceMath.GAME_JACKPOT.equals(game)) return "Jackpot";
        return game == null ? "" : game;
    }

    /** Current coin-flip loss streak (0 = none). */
    public int coinflipStreak(UUID uuid) {
        long[] state = coinflipLossStreak.get(uuid);
        return state == null ? 0 : (int) state[0];
    }

    /** Refund cap if the next coin flip loses protected, else 0. */
    public long coinflipRefundCap(UUID uuid, long bet) {
        long[] state = coinflipLossStreak.get(uuid);
        if (state == null) return 0L;
        return ChanceMath.coinflipRefundAmount(bet, (int) state[0],
                config.coinflipStreakProtection, false, state[1]);
    }

    public int coinflipStreakThreshold() {
        return config.coinflipStreakProtection;
    }

    public long jackpotSeed() { return config.jackpotSeed; }

    /** Exact RTP fraction of a game at a bet (jackpot: live pool). */
    public double rtpFor(String game, long bet) {
        if (ChanceMath.GAME_COINFLIP.equals(game)) {
            return ChanceMath.coinflipRtp(
                    config.coinflipStreakProtection);
        }
        if (ChanceMath.GAME_DICE.equals(game)) {
            return ChanceMath.diceRtp();
        }
        if (ChanceMath.GAME_SLOTS.equals(game)) {
            return ChanceMath.slotsRtp();
        }
        if (ChanceMath.GAME_ROULETTE.equals(game)) {
            return ChanceMath.rouletteRtp();
        }
        if (ChanceMath.GAME_JACKPOT.equals(game)) {
            return ChanceMath.jackpotRtp(jackpotPool(), bet);
        }
        return 0.0;
    }
}
