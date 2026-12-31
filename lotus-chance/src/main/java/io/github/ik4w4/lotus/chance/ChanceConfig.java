package io.github.ik4w4.lotus.chance;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Validated snapshot of the crates: + gamble: config sections
 * (tiered crates and gambling). Kept out of ChanceSettings so the
 * feature is one removable unit; missing keys use the built-in
 * defaults below, so an old config.yml needs no replacement.
 * Bad values warn with key + fallback and never throw.
 *
 * Common tier loot is NOT here: it stays the existing crate.loot
 * table (ChanceCatalog), so existing servers keep their table and
 * their legacy keys. Rare-Divine default tables live here
 * and can be overridden per tier with crates.tiers.<id>.loot in
 * the same entry format as crate.loot. Default chances sum to
 * exactly 100 per tier; a custom table that does not sum to 100
 * warns and rolls normalised, with displayed chances/EV computed
 * from the actual sum (exact either way).
 */
public final class ChanceConfig {
    public static final String[] TIER_IDS = {
            "common", "rare", "epic", "legendary", "mythic",
            "divine"};

    public static final class Tier {
        public String id;
        public String name;
        public Material icon;
        public Material keyMaterial;
        public String keyName;
        public List<String> keyLore = new ArrayList<String>();
        /** Opens until rare+ is guaranteed (that open included). */
        public int pityThreshold;
        /** Config toggle: disabled tier keeps keys, cannot open. */
        public boolean enabled = true;
        /** Loot for rare-divine; common uses crate.loot. */
        public List<ChanceCatalog.Loot> loot =
                new ArrayList<ChanceCatalog.Loot>();
        public int rank() {
            for (int i = 0; i < TIER_IDS.length; i++) {
                if (TIER_IDS[i].equals(id)) return i;
            }
            return 0;
        }
    }

    public static final class Game {
        public String id;
        public boolean enabled = true;
        public long minBet;
        public long maxBet;
        public long step;
        public long cooldownMs;
    }

    private final FileConfiguration c;
    private final Logger logger;

    // crates
    public boolean cratesEnabled = true;
    public boolean duplicateProtection = true;
    /** Lower keys consumed to mint one key of the next tier. */
    public int upgradeCost = 4;
    /** Lower keys received for one key of the higher tier. */
    public int downgradeYield = 3;
    /** Key buy price = ceil(this x pity EV / 10) x 10 (> EV). */
    public double keyPriceMultiplier = 1.08;
    /** Optional per-tier key price floor (0 = auto only). */
    public final Map<String, Long> keyPriceFloors =
            new LinkedHashMap<String, Long>();
    public final Map<String, Tier> tiers =
            new LinkedHashMap<String, Tier>();

    // gamble
    public boolean gambleEnabled = true;
    public List<String> gambleWorldBlacklist = new ArrayList<String>();
    public long dailyLossLimit = 50000L;
    public long dailyWagerLimit = 250000L;
    public long jackpotSeed = 1000L;
    /** Coin-flip losses before refund-only streak protection (0=off). */
    public int coinflipStreakProtection = 8;
    public final Map<String, Game> games =
            new LinkedHashMap<String, Game>();
    /** Built-in fixed bet presets (migration floor, see load). */
    public static final List<Long> DEFAULT_BET_PRESETS =
            Arrays.asList(100L, 500L, 1000L, 5000L, 10000L, 100000L,
                    1000000L, 10000000L, 100000000L, 1000000000L,
                    10000000000L, 100000000000L, 1000000000000L);
    public List<Long> betPresets = new ArrayList<Long>(
            DEFAULT_BET_PRESETS);
    /** Percent-of-balance bet presets shown beside fixed ones. */
    public static final List<Double> DEFAULT_BET_PRESETS_PERCENT =
            Arrays.asList(0.1, 0.5, 1.0, 5.0, 10.0);
    public List<Double> betPresetsPercent = new ArrayList<Double>(
            DEFAULT_BET_PRESETS_PERCENT);
    /**
     * Wealth tiers by balance: each row {balanceAtLeast, maxBet,
     * dailyLossLimit, dailyWagerLimit}. A tier only ever RAISES the
     * per-game max bet and daily limits above the base config, so
     * high rollers (100M+ bets) scale while RTP stays identical.
     * Daily loss = 5x max bet, wager = 25x (base ratio 50k/250k
     * at 10k max bet, kept at every tier). The smooth scale in
     * ChanceMath (max = wealth/10, loss = wealth/2, wager =
     * 5*wealth/2) matches these rows at every threshold, so the
     * table is a floor, never a stale cap between thresholds.
     */
    /** Built-in wealth scale (migration floor, see load). */
    public static final List<long[]> DEFAULT_WEALTH_TIERS =
            Arrays.asList(
                new long[]{1000000L, 100000L, 500000L, 2500000L},
                new long[]{10000000L, 1000000L, 5000000L, 25000000L},
                new long[]{100000000L, 10000000L, 50000000L, 250000000L},
                new long[]{1000000000L, 100000000L, 500000000L,
                        2500000000L},
                new long[]{10000000000L, 1000000000L, 5000000000L,
                        25000000000L},
                new long[]{100000000000L, 10000000000L, 50000000000L,
                        250000000000L},
                new long[]{1000000000000L, 100000000000L,
                        500000000000L, 2500000000000L},
                new long[]{10000000000000L, 1000000000000L,
                        5000000000000L, 25000000000000L});
    public final List<long[]> wealthTiers = new ArrayList<long[]>(
            ChanceMath.mergeWealthTiers(null, DEFAULT_WEALTH_TIERS));
    public int gambleAnimSteps = 10;
    public long gambleAnimPeriodTicks = 4L;

    // responsible play (crate + gamble combined)
    /** Chat reality-check summary every N plays (0 = off). */
    public int realityCheckEveryPlays = 50;
    /** Warn at this % of a daily limit (0 = warnings off). */
    public double limitWarningPercent = 80.0;

    public ChanceConfig(FileConfiguration config, Logger logger) {
        this.c = config;
        this.logger = logger;
        load();
    }

    public Tier tier(String id) {
        Tier t = id == null ? null : tiers.get(id.toLowerCase());
        return t == null ? tiers.get("common") : t;
    }

    public Game game(String id) {
        return id == null ? null : games.get(id.toLowerCase());
    }

    private void warn(String key, Object value, String fallback) {
        if (logger != null) {
            logger.warning("config " + key + " = " + value
                    + " is invalid, using " + fallback + ".");
        }
    }

    private void load() {
        cratesEnabled = bool("crates.enabled", true);
        duplicateProtection = bool("crates.duplicate-protection", true);
        upgradeCost = (int) clampLong("crates.upgrade-cost", 4L, 2L, 64L);
        downgradeYield = (int) clampLong(
                "crates.downgrade-yield", 3L, 1L, 64L);
        if (downgradeYield >= upgradeCost) {
            // yield >= cost would let exchange mint keys in a loop.
            warn("crates.downgrade-yield", Integer.valueOf(downgradeYield),
                    "clamped to upgrade-cost - 1 = " + (upgradeCost - 1));
            downgradeYield = upgradeCost - 1;
        }
        // Common key defaults fall back to the legacy crate.key.*
        // settings so existing customisations keep applying.
        Material legacyKeyMat = ChanceCatalog.material(
                c.getString("crate.key.material"));
        loadTier("common", "&f&lCommon Crate", Material.CHEST,
                legacyKeyMat == null || legacyKeyMat == Material.AIR
                        ? Material.TRIPWIRE_HOOK : legacyKeyMat,
                str("crate.key.name", "&f&lCommon Crate Key"), 30, null);
        loadTier("rare", "&9&lRare Crate", Material.BLUE_SHULKER_BOX,
                Material.TRIPWIRE_HOOK, "&9&lRare Crate Key", 30,
                defaultRareLoot());
        loadTier("epic", "&5&lEpic Crate", Material.PURPLE_SHULKER_BOX,
                Material.TRIPWIRE_HOOK, "&5&lEpic Crate Key", 25,
                defaultEpicLoot());
        loadTier("legendary", "&6&lLegendary Crate", Material.ORANGE_SHULKER_BOX,
                Material.TRIPWIRE_HOOK, "&6&lLegendary Crate Key", 20,
                defaultLegendaryLoot());
        loadTier("mythic", "&d&lMythic Crate", Material.MAGENTA_SHULKER_BOX,
                Material.TRIPWIRE_HOOK, "&d&lMythic Crate Key", 15,
                defaultMythicLoot());
        loadTier("divine", "&b&lDivine Crate", Material.BEACON,
                Material.TRIPWIRE_HOOK, "&b&lDivine Crate Key", 12,
                defaultDivineLoot());

        double mult = c.getDouble("crates.key-price-multiplier", 1.08);
        if (Double.isNaN(mult) || mult < 1.05 || mult > 5.0) {
            warn("crates.key-price-multiplier", Double.valueOf(mult),
                    "clamped to 1.05-5.0 (price must stay above EV)");
            mult = Math.max(1.05, Math.min(5.0,
                    Double.isNaN(mult) ? 1.08 : mult));
        }
        keyPriceMultiplier = mult;
        for (String id : TIER_IDS) {
            keyPriceFloors.put(id, Long.valueOf(clampLong(
                    "crates.key-prices." + id, 0L, 0L,
                    ChanceValidate.MAX_PRICE)));
        }
        gambleEnabled = bool("gamble.enabled", true);
        gambleWorldBlacklist = ChanceValidate.sanitizeWorlds(
                c.getList("gamble.world-blacklist"));
        dailyLossLimit = clampLong(
                "gamble.daily-loss-limit", 50000L, 0L, ChanceValidate.MAX_PRICE);
        dailyWagerLimit = clampLong(
                "gamble.daily-wager-limit", 250000L, 0L,
                ChanceValidate.MAX_PRICE);
        jackpotSeed = clampLong(
                "gamble.jackpot.seed", 1000L, 0L, ChanceValidate.MAX_PRICE);
        coinflipStreakProtection = (int) clampLong(
                "gamble.coinflip-streak-protection", 8L, 0L, 100L);
        gambleAnimSteps = (int) clampLong(
                "gamble.animation.steps", 10L, 1L, 200L);
        gambleAnimPeriodTicks = clampLong(
                "gamble.animation.period-ticks", 4L, 1L, 100L);
        realityCheckEveryPlays = (int) clampLong(
                "responsible-play.reality-check-every-plays",
                50L, 0L, 10000L);
        double warnPct = c.getDouble(
                "responsible-play.limit-warning-percent", 80.0);
        if (Double.isNaN(warnPct) || warnPct < 0.0 || warnPct > 100.0) {
            warn("responsible-play.limit-warning-percent",
                    Double.valueOf(warnPct), "clamped to 0-100");
            warnPct = Double.isNaN(warnPct) ? 80.0
                    : Math.max(0.0, Math.min(100.0, warnPct));
        }
        limitWarningPercent = warnPct;
        List<?> rawPresets = c.getList("gamble.bet-presets");
        if (rawPresets != null && !rawPresets.isEmpty()) {
            List<Long> parsed = new ArrayList<Long>();
            for (Object o : rawPresets) {
                long v = o instanceof Number
                        ? ((Number) o).longValue()
                        : ChanceValidate.parseLong(String.valueOf(o), -1L);
                if (v > 0 && v <= ChanceValidate.MAX_PRICE
                        && !parsed.contains(Long.valueOf(v))) {
                    parsed.add(Long.valueOf(v));
                }
            }
            if (!parsed.isEmpty()) {
                // Live-config migration: an old short preset list
                // (written before wealth scaling) gains the built-in
                // high presets in memory; the file is not rewritten
                // and custom extras are kept.
                betPresets = ChanceMath.mergePresets(parsed,
                        DEFAULT_BET_PRESETS);
            } else {
                warn("gamble.bet-presets", rawPresets,
                        "default " + betPresets);
            }
        }
        List<?> rawPct = c.getList("gamble.bet-presets-percent");
        if (rawPct != null && !rawPct.isEmpty()) {
            List<Double> parsedPct = new ArrayList<Double>();
            for (Object o : rawPct) {
                double v = o instanceof Number
                        ? ((Number) o).doubleValue() : Double.NaN;
                if (v > 0 && v <= 100.0
                        && !parsedPct.contains(Double.valueOf(v))) {
                    parsedPct.add(Double.valueOf(v));
                }
            }
            if (!parsedPct.isEmpty()) {
                java.util.Collections.sort(parsedPct);
                for (Double def : DEFAULT_BET_PRESETS_PERCENT) {
                    if (!parsedPct.contains(def)) parsedPct.add(def);
                }
                java.util.Collections.sort(parsedPct);
                betPresetsPercent = parsedPct;
            }
        }
        List<Map<?, ?>> rawTiers = c.getMapList("gamble.wealth-tiers");
        if (rawTiers != null && !rawTiers.isEmpty()) {
            List<long[]> parsedTiers = new ArrayList<long[]>();
            for (Map<?, ?> row : rawTiers) {
                long at = numOf(row, "balance");
                long maxBet = numOf(row, "max-bet");
                long loss = numOf(row, "daily-loss-limit");
                long wager = numOf(row, "daily-wager-limit");
                if (at > 0 && maxBet > 0 && loss >= 0 && wager >= 0) {
                    parsedTiers.add(new long[]{at, maxBet, loss, wager});
                } else {
                    warn("gamble.wealth-tiers", row, "row skipped");
                }
            }
            if (!parsedTiers.isEmpty()) {
                // Live-config migration: mergeConfigDefaults only
                // appends missing top-level sections, so an old
                // gamble: block keeps its stale wealth-tiers (e.g.
                // top max-bet 1M) forever. Union with the built-in
                // scale in memory (per-threshold maximum, file
                // untouched): old caps rise to the current scale,
                // custom rows above it are kept exactly.
                wealthTiers.clear();
                wealthTiers.addAll(ChanceMath.mergeWealthTiers(
                        parsedTiers, DEFAULT_WEALTH_TIERS));
            }
        }
        // Per-game defaults: min/max/step keep payouts exact (see
        // ChanceMath). Jackpot min 500 bounds the seed subsidy.
        loadGame(ChanceMath.GAME_COINFLIP, 100L, 10000L,
                ChanceMath.COINFLIP_STEP, 3000L);
        loadGame(ChanceMath.GAME_DICE, 100L, 10000L,
                ChanceMath.DICE_STEP, 3000L);
        loadGame(ChanceMath.GAME_SLOTS, 100L, 10000L,
                ChanceMath.SLOTS_STEP, 3000L);
        loadGame(ChanceMath.GAME_ROULETTE, 100L, 10000L,
                ChanceMath.ROULETTE_STEP, 3000L);
        loadGame(ChanceMath.GAME_JACKPOT, 500L, 10000L,
                ChanceMath.JACKPOT_STEP, 3000L);
    }

    private void loadTier(String id, String defName, Material defIcon,
                          Material defKeyMat, String defKeyName,
                          int defPity, List<ChanceCatalog.Loot> defLoot) {
        String base = "crates.tiers." + id;
        Tier t = new Tier();
        t.id = id;
        t.name = str(base + ".name", defName);
        t.icon = material(base + ".icon", defIcon);
        t.keyMaterial = material(base + ".key.material", defKeyMat);
        t.keyName = str(base + ".key.name", defKeyName);
        List<String> lore = c.getStringList(base + ".key.lore");
        // Key lore: plain tier name; pips + footer added on mint.
        t.keyLore = lore == null || lore.isEmpty()
                ? new ArrayList<String>(Arrays.asList(
                        "&7Opens the " + ChanceText.strip(
                                ChanceText.color(defName)) + "&7.",
                        "&e▶ Right-click: open crates"))
                : lore;
        t.pityThreshold = (int) clampLong(
                base + ".pity-threshold", defPity, 0L, 1000L);
        t.enabled = bool(base + ".enabled", true);
        if (defLoot != null) {
            List<Map<?, ?>> raw = c.getMapList(base + ".loot");
            t.loot = raw == null || raw.isEmpty()
                    ? defLoot : parseLoot(base + ".loot", raw, defLoot);
        }
        tiers.put(id, t);
    }

    /** Custom tier loot, same entry format/validation as crate.loot. */
    private List<ChanceCatalog.Loot> parseLoot(String base,
                                             List<Map<?, ?>> rawList,
                                             List<ChanceCatalog.Loot> fallback) {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        java.util.Set<String> ids = new java.util.HashSet<String>();
        for (int i = 0; i < rawList.size(); i++) {
            Map<?, ?> raw = rawList.get(i);
            String key = base + "[" + i + "]";
            ChanceCatalog.Loot l = new ChanceCatalog.Loot();
            l.rarity = strOf(raw, "rarity") == null ? "COMMON"
                    : strOf(raw, "rarity").toUpperCase();
            l.id = strOf(raw, "id") == null
                    ? l.rarity.toLowerCase()
                    : strOf(raw, "id").trim().toLowerCase();
            if (l.id.isEmpty() || !ids.add(l.id)) {
                warn(key + ".id", l.id, "skipped (blank or duplicate id)");
                continue;
            }
            l.chance = dblOf(raw, "chance");
            if (Double.isNaN(l.chance) || Double.isInfinite(l.chance)
                    || l.chance <= 0) {
                warn(key + ".chance", Double.valueOf(l.chance),
                        "skipped (chance must be > 0)");
                continue;
            }
            l.coins = Math.max(0L, numOf(raw, "coins"));
            l.material = ChanceCatalog.material(strOf(raw, "material"));
            long amount = ChanceValidate.clampLong(
                    numOf(raw, "amount"), 0L, 2304L);
            l.amount = (int) amount;
            if (l.amount > 0 && (l.material == null
                    || l.material == Material.AIR)) {
                warn(key + ".material", strOf(raw, "material"),
                        "skipped (unknown material on this server version)");
                continue;
            }
            l.itemValue = Math.max(0L, numOf(raw, "item-value"));
            l.name = strOf(raw, "name") == null
                    ? l.coins + " Coins" : strOf(raw, "name");
            out.add(l);
        }
        if (out.isEmpty()) {
            warn(base, rawList.size() + " entries",
                    "default loot table (no valid entries)");
            return fallback;
        }
        double sum = 0.0;
        for (ChanceCatalog.Loot l : out) sum += l.chance;
        if (Math.abs(sum - 100.0) > 1e-9) {
            warn(base + " chances", Double.valueOf(sum),
                    "rolls normalised by the actual sum; displayed % "
                    + "and EV use the actual sum");
        }
        return out;
    }

    private void loadGame(String id, long defMin, long defMax,
                          long step, long defCooldownMs) {
        String base = "gamble.games." + id;
        Game g = new Game();
        g.id = id;
        g.enabled = bool(base + ".enabled", true);
        g.minBet = clampLong(base + ".min-bet", defMin, 1L,
                ChanceValidate.MAX_PRICE);
        g.maxBet = clampLong(base + ".max-bet", defMax, 1L,
                ChanceValidate.MAX_PRICE);
        if (g.maxBet < g.minBet) {
            warn(base + ".max-bet", Long.valueOf(g.maxBet),
                    "raised to min-bet " + g.minBet);
            g.maxBet = g.minBet;
        }
        // Step is fixed by the payout math, not config: a step that
        // does not divide the multiplier would silently round
        // payouts down and break the displayed EV%.
        g.step = step;
        if (g.minBet % step != 0) {
            long raised = (g.minBet / step + 1) * step;
            warn(base + ".min-bet", Long.valueOf(g.minBet),
                    "raised to " + raised + " (multiple of " + step
                    + " so payouts are exact)");
            g.minBet = raised;
            if (g.maxBet < g.minBet) g.maxBet = g.minBet;
        }
        long cooldownSeconds = clampLong(base + ".cooldown-seconds",
                defCooldownMs / 1000L, 0L, 86400L);
        g.cooldownMs = cooldownSeconds * 1000L;
        games.put(id, g);
    }

    // ---------- default loot tables (chances sum to exactly 100) ----------
    // Values are coins + itemValue*amount at normal preset; item
    // values are the sell prices from the default sell table
    // (emerald 190, diamond 280, shulker shell 750, totem half shop
    // price 5625, god apple half shop price 14060).
    private static ChanceCatalog.Loot loot(String id, String rarity,
                                         double chance, long coins,
                                         String material, int amount,
                                         long itemValue, String name) {
        ChanceCatalog.Loot l = new ChanceCatalog.Loot();
        l.id = id; l.rarity = rarity; l.chance = chance; l.coins = coins;
        l.material = ChanceCatalog.material(material);
        l.amount = amount; l.itemValue = itemValue; l.name = name;
        return l;
    }

    // High-variance shape, every tier: 35/20/25% small COMMON,
    // 12% RARE, 5% EPIC, 2% LEGENDARY, 0.9% MYTHIC, 0.1%
    // jackpot MYTHIC worth about 140x tier EV. Rare+ = 20%.
    // Every entry pays Coins + a useful item (consumables at
    // the low end); swaps are value-equal, so tier EV/pity EV/
    // key prices are unchanged. Most items are shop-stocked, so
    // sell payout caps at ~1.19-1.33x item-value; Ancient
    // Debris is not stocked and sells uncapped at its listed
    // value scaled. Buy-key/open/sell stays negative at
    // super-easy + Coin Boost V either way (tested). Bought
    // keys also lock coin scaling to buy time (snapshot).

    /** Rare EV = 4643.5, pity(30) EV = 4647.67, rare+ = 20%. */
    static List<ChanceCatalog.Loot> defaultRareLoot() {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        out.add(loot("rare_small_a", "COMMON", 35, 360,
                "GOLDEN_APPLE", 1, 340, "360 Coins + Golden Apple"));
        out.add(loot("rare_small_b", "COMMON", 20, 760,
                "EMERALD", 1, 190, "760 Coins + Emerald"));
        out.add(loot("rare_small_c", "COMMON", 25, 1670,
                "GOLDEN_APPLE", 2, 340,
                "1,670 Coins + 2 Golden Apples"));
        out.add(loot("rare_rare", "RARE", 12, 6020,
                "DIAMOND", 2, 280, "6,020 Coins + 2 Diamonds"));
        out.add(loot("rare_epic", "EPIC", 5, 14250,
                "SHULKER_SHELL", 1, 750,
                "14,250 Coins + Shulker Shell"));
        out.add(loot("rare_legendary", "LEGENDARY", 2, 31500,
                "ANCIENT_DEBRIS", 1, 1500,
                "31,500 Coins + Ancient Debris"));
        out.add(loot("rare_mythic", "MYTHIC", 0.9, 78975,
                "TOTEM_OF_UNDYING", 1, 5625,
                "78,975 Coins + Totem"));
        out.add(loot("rare_jackpot", "MYTHIC", 0.1, 645940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "JACKPOT 645,940 + God Apple"));
        return out;
    }

    /** Epic EV = 14812.5, pity(25) EV = 14853.21, rare+ = 20%. */
    static List<ChanceCatalog.Loot> defaultEpicLoot() {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        out.add(loot("epic_small_a", "COMMON", 35, 1570,
                "GOLDEN_APPLE", 2, 340,
                "1,570 Coins + 2 Golden Apples"));
        out.add(loot("epic_small_b", "COMMON", 20, 2620,
                "EMERALD", 2, 190, "2,620 Coins + 2 Emeralds"));
        out.add(loot("epic_small_c", "COMMON", 25, 6480,
                "GOLDEN_APPLE", 3, 340,
                "6,480 Coins + 3 Golden Apples"));
        out.add(loot("epic_rare", "RARE", 12, 19880,
                "DIAMOND", 4, 280, "19,880 Coins + 4 Diamonds"));
        out.add(loot("epic_epic", "EPIC", 5, 46500,
                "SHULKER_SHELL", 2, 750,
                "46,500 Coins + 2 Shulker Shells"));
        out.add(loot("epic_legendary", "LEGENDARY", 2, 102000,
                "BEACON", 1, 3000, "102,000 Coins + Beacon"));
        out.add(loot("epic_mythic", "MYTHIC", 0.9, 258750,
                "TOTEM_OF_UNDYING", 2, 5625,
                "258,750 Coins + 2 Totems"));
        out.add(loot("epic_jackpot", "MYTHIC", 0.1, 2085940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "JACKPOT 2,085,940 + God Apple"));
        return out;
    }

    /** Legendary EV = 46499.5, pity(20) = 46894.74, rare+ 20%. */
    static List<ChanceCatalog.Loot> defaultLegendaryLoot() {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        out.add(loot("legendary_small_a", "COMMON", 35, 6370,
                "GOLDEN_APPLE", 2, 340,
                "6,370 Coins + 2 Golden Apples"));
        out.add(loot("legendary_small_b", "COMMON", 20, 7980,
                "EMERALD", 4, 190, "7,980 Coins + 4 Emeralds"));
        out.add(loot("legendary_small_c", "COMMON", 25, 17875,
                "TOTEM_OF_UNDYING", 1, 5625,
                "17,875 Coins + Totem"));
        out.add(loot("legendary_rare", "RARE", 12, 63760,
                "DIAMOND", 8, 280, "63,760 Coins + 8 Diamonds"));
        out.add(loot("legendary_epic", "EPIC", 5, 147000,
                "SHULKER_SHELL", 4, 750,
                "147,000 Coins + 4 Shulker Shells"));
        out.add(loot("legendary_legendary", "LEGENDARY", 2, 328500,
                "TOTEM_OF_UNDYING", 2, 5625,
                "328,500 Coins + 2 Totems"));
        out.add(loot("legendary_mythic", "MYTHIC", 0.9, 817875,
                "ELYTRA", 1, 28125, "817,875 Coins + Elytra"));
        out.add(loot("legendary_jackpot", "MYTHIC", 0.1, 6565940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "JACKPOT 6,565,940 + God Apple"));
        return out;
    }

    /** Mythic EV = 147105, pity(15) EV = 151027.94, rare+ 20%. */
    static List<ChanceCatalog.Loot> defaultMythicLoot() {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        out.add(loot("mythic_small_a", "COMMON", 35, 16875,
                "TOTEM_OF_UNDYING", 1, 5625,
                "16,875 Coins + Totem"));
        out.add(loot("mythic_small_b", "COMMON", 20, 24240,
                "EMERALD", 4, 190, "24,240 Coins + 4 Emeralds"));
        out.add(loot("mythic_small_c", "COMMON", 25, 60940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "60,940 Coins + God Apple"));
        out.add(loot("mythic_rare", "RARE", 12, 205520,
                "DIAMOND", 16, 280, "205,520 Coins + 16 Diamonds"));
        out.add(loot("mythic_epic", "EPIC", 5, 474000,
                "SHULKER_SHELL", 8, 750,
                "474,000 Coins + 8 Shulker Shells"));
        out.add(loot("mythic_legendary", "LEGENDARY", 2, 1038750,
                "TOTEM_OF_UNDYING", 2, 5625,
                "1,038,750 Coins + 2 Totems"));
        out.add(loot("mythic_mythic", "MYTHIC", 0.9, 2671875,
                "ELYTRA", 1, 28125, "2,671,875 Coins + Elytra"));
        out.add(loot("mythic_jackpot", "MYTHIC", 0.1, 20965940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "JACKPOT 20,965,940 + God Apple"));
        return out;
    }

    /** Divine EV = 470898.125, pity(12) = 496311.37, rare+ 20%. */
    static List<ChanceCatalog.Loot> defaultDivineLoot() {
        List<ChanceCatalog.Loot> out = new ArrayList<ChanceCatalog.Loot>();
        out.add(loot("divine_small_a", "COMMON", 35, 57940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "57,940 Coins + God Apple"));
        out.add(loot("divine_small_b", "COMMON", 20, 78480,
                "EMERALD", 8, 190, "78,480 Coins + 8 Emeralds"));
        out.add(loot("divine_small_c", "COMMON", 25, 211875,
                "ELYTRA", 1, 28125, "211,875 Coins + Elytra"));
        out.add(loot("divine_rare", "RARE", 12, 663040,
                "DIAMOND", 32, 280, "663,040 Coins + 32 Diamonds"));
        out.add(loot("divine_epic", "EPIC", 5, 1524000,
                "SHULKER_SHELL", 16, 750,
                "1,524,000 + 16 Shulker Shells"));
        out.add(loot("divine_legendary", "LEGENDARY", 2, 3337500,
                "TOTEM_OF_UNDYING", 4, 5625,
                "3,337,500 Coins + 4 Totems"));
        out.add(loot("divine_mythic", "MYTHIC", 0.9, 8596875,
                "ELYTRA", 2, 28125, "8,596,875 Coins + 2 Elytra"));
        out.add(loot("divine_jackpot", "MYTHIC", 0.1, 67165940,
                "ENCHANTED_GOLDEN_APPLE", 1, 14060,
                "JACKPOT 67,165,940 + God Apple"));
        return out;
    }

    // ---------- typed getters ----------
    private boolean bool(String key, boolean fallback) {
        if (!c.contains(key)) return fallback;
        if (!c.isBoolean(key)) {
            warn(key, c.get(key), "default " + fallback);
            return fallback;
        }
        return c.getBoolean(key, fallback);
    }

    private String str(String key, String fallback) {
        if (!c.contains(key)) return fallback;
        String v = c.getString(key);
        if (v == null) {
            warn(key, c.get(key), "default \"" + fallback + "\"");
            return fallback;
        }
        return v;
    }

    private long clampLong(String key, long fallback, long min, long max) {
        if (!c.contains(key)) return fallback;
        if (!c.isLong(key) && !c.isInt(key) && !c.isDouble(key)) {
            warn(key, c.get(key), "default " + fallback);
            return fallback;
        }
        long v = c.getLong(key, fallback);
        long clamped = ChanceValidate.clampLong(v, min, max);
        if (clamped != v) {
            warn(key, Long.valueOf(v), "clamped to " + clamped);
        }
        return clamped;
    }

    private Material material(String key, Material fallback) {
        if (!c.contains(key)) return fallback;
        String name = c.getString(key);
        Material m = ChanceCatalog.material(name);
        if (m == null || m == Material.AIR) {
            warn(key, name, "default " + fallback.name());
            return fallback;
        }
        return m;
    }

    private static String strOf(Map<?, ?> m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }

    private static long numOf(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v != null) return ChanceValidate.parseLong(String.valueOf(v), 0L);
        return 0L;
    }

    private static double dblOf(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v != null) {
            try {
                return Double.parseDouble(String.valueOf(v).trim());
            } catch (NumberFormatException e) {
                return 0.0;
            }
        }
        return 0.0;
    }
}
