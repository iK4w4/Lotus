package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.chance.api.event.CrateOpenEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Tiered crates: Common-Divine keys, pity and
 * duplicate protection on top of the existing crate machinery.
 *
 * Keys: identity is the PDC tag lotus:crate_key_tier (string tier
 * id). Legacy keys (lotus:crate_key = 1, minted by boss/skill
 * rewards and older versions) count as Common, so no existing key
 * loses value. Common keys minted here carry both tags, so every
 * legacy guard (unplaceable, uncraftable, unsellable) covers them;
 * higher-tier keys carry only the tier tag, so the legacy crate
 * can never consume a Rare+ key for a Common roll. Tier-key guards
 * (place/craft/anvil/smithing/interact) live in ChanceListeners.
 *
 * Common loot is the existing crate.loot table; Rare-Divine
 * tables come from ChanceConfig (crates.tiers.<id>.loot
 * or the built-in defaults, chances summing to exactly 100).
 * Coin rewards keep difficulty scaling + Coin Boost exactly like
 * the legacy crate; item rewards and item values do not scale.
 *
 * Pity: per player per tier, after pity-threshold-1 consecutive
 * non-rare opens the next open is guaranteed rare-or-better
 * (renormalised roll over rare+ entries). Streak + last loot are
 * persisted in chance.db at roll time, before the animation.
 *
 * Duplicate protection (crates.duplicate-protection): when the
 * rolled item part duplicates the previous win in the same tier
 * (same loot id), or a Legendary/Mythic item the player already
 * carries, the item part is paid as coins at exactly its EV item
 * value (itemValue * amount) instead. EV is unchanged to the coin.
 *
 * The rolled reward is persisted through the existing crate
 * pending slot (ChanceStore.PlayerState.cratePending) and paid by
 * ChanceService.givePending exactly once, so disconnect/crash
 * during the animation cannot lose or duplicate it.
 *
 * Keys are sold just above pity EV (price = ceil(1.08 x pity
 * EV / 10) x 10 by default, key RTP about 92.6%, config
 * crates.key-price-multiplier >= 1.05), so expected
 * buy-open-sell profit is negative at every preset. Bought
 * keys carry a buy-time scaling snapshot (difficulty + Coin
 * Boost in PDC): opening later at higher scaling pays the
 * snapshot, never more, so toggling boost off to buy cheap
 * and on to open cannot appreciate a key. Exchange propagates
 * the lowest snapshot consumed. Earned keys have no snapshot
 * and pay live scaling.
 * Exchange also exists:
 * upgrade-cost (default 4) lower keys -> 1 higher key, 1 higher
 * key -> downgrade-yield (default 3) lower keys. Both directions
 * lose EV at base and pity-adjusted values (ChanceMath).
 */
public final class CrateTierService {
    public static final NamespacedKey KEY_TIER =
            new NamespacedKey("lotus", "crate_key_tier");
    /** Bought-key scaling snapshot (buy-time difficulty/boost). */
    public static final NamespacedKey KEY_SNAP_DIFF =
            new NamespacedKey("lotus", "crate_key_snap_diff");
    public static final NamespacedKey KEY_SNAP_BOOST =
            new NamespacedKey("lotus", "crate_key_snap_boost");

    /** One rolled open, ready for the animation GUI. */
    public static final class OpenResult {
        public ChanceConfig.Tier tier;
        public ChanceCatalog.Loot loot;
        public boolean pityUsed;
        public boolean duplicateConverted;
        public long conversionCoins;
        public String displayName;
        /** Buy price of the key spent (opportunity cost). */
        public long keyPrice;
        /** Coin-equivalent value won (coins + item sell value). */
        public long value;
        /** Coins paid (coin part + duplicate conversion). */
        public long coins;
        /** value > keyPrice: only then celebration is honest. */
        public boolean profit;
        /** Session plays before this open (reality-check crossing). */
        public long playsBefore;
    }

    private final LotusChancePlugin plugin;
    private final ChanceService service;
    private final ChanceStore store;
    private volatile ChanceConfig config;
    private final Random random = new Random();
    /** Players mid-animation in the tier GUI (double-open guard). */
    public final Set<UUID> opening = new HashSet<UUID>();
    /** Rapid key-buy aggregation: uuid -> [item, amount, total, task]. */
    private final java.util.Map<UUID, Object[]> buyAgg =
            new java.util.HashMap<UUID, Object[]>();

    public CrateTierService(LotusChancePlugin plugin, ChanceService service,
                            ChanceStore store, ChanceConfig config) {
        this.plugin = plugin;
        this.service = service;
        this.store = store;
        this.config = config;
    }

    public ChanceConfig config() { return config; }
    public void reload(ChanceConfig newConfig) { this.config = newConfig; }

    /** Loot table for a tier (common = legacy crate.loot). */
    public List<ChanceCatalog.Loot> loot(ChanceConfig.Tier tier) {
        return "common".equals(tier.id)
                ? service.catalog().loot : tier.loot;
    }

    // ---------- keys ----------
    /** Tier id tagged on a stack, or null when not a tier key. */
    public String keyTier(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        String tag = stack.getItemMeta().getPersistentDataContainer()
                .get(KEY_TIER, PersistentDataType.STRING);
        if (tag == null) return null;
        String id = tag.trim().toLowerCase();
        for (String known : ChanceConfig.TIER_IDS) {
            if (known.equals(id)) return id;
        }
        return null;
    }

    /** True for any crate key: tier-tagged or legacy. */
    public boolean isAnyKey(ItemStack stack) {
        return keyTier(stack) != null || service.isCrateKey(stack);
    }

    /** True when the stack is a key of exactly this tier. Legacy
     *  keys (no tier tag) count as Common. */
    public boolean isKeyOf(ItemStack stack, String tierId) {
        String tag = keyTier(stack);
        if (tag != null) return tag.equals(tierId);
        return "common".equals(tierId) && service.isCrateKey(stack);
    }

    public int countKeys(Player player, String tierId) {
        int n = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (isKeyOf(s, tierId)) n += s.getAmount();
        }
        return n;
    }

    /**
     * Consume n keys of a tier. All-or-nothing: returns false and
     * removes nothing when the player holds fewer than n. Common
     * consumes legacy-only keys first so tagged keys remain.
     */
    public boolean consumeKeys(Player player, String tierId, int n) {
        return consumeKeysSnapshot(player, tierId, n) != FAILED;
    }

    private static final double[] FAILED = new double[]{-1.0, -1.0};

    /**
     * Consume n keys; returns the lowest scaling snapshot among
     * the keys consumed ({difficulty, boost}), null when every
     * consumed key was earned (no snapshot), FAILED when fewer
     * than n keys are held (nothing removed).
     */
    public double[] consumeKeysSnapshot(Player player, String tierId,
                                        int n) {
        if (n <= 0) return null;
        if (countKeys(player, tierId) < n) return FAILED;
        ItemStack[] contents = player.getInventory().getStorageContents();
        int left = n;
        double[] snapshot = null;
        // Two passes for common: legacy-only first, then tagged.
        for (int pass = 0; pass < 2 && left > 0; pass++) {
            for (int i = 0; i < contents.length && left > 0; i++) {
                ItemStack s = contents[i];
                if (!isKeyOf(s, tierId)) continue;
                boolean legacyOnly = keyTier(s) == null;
                if ("common".equals(tierId) && pass == 0 && !legacyOnly) {
                    continue;
                }
                double[] snap = snapshotOf(s);
                if (snap != null) {
                    snapshot = snapshot == null ? snap
                            : new double[]{
                                    Math.min(snapshot[0], snap[0]),
                                    Math.min(snapshot[1], snap[1])};
                }
                int take = Math.min(left, s.getAmount());
                if (take >= s.getAmount()) contents[i] = null;
                else s.setAmount(s.getAmount() - take);
                left -= take;
            }
        }
        player.getInventory().setStorageContents(contents);
        return left == 0 ? snapshot : FAILED;
    }

    /** Scaling snapshot stamped on a stack, or null (earned). */
    public double[] snapshotOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        Double diff = stack.getItemMeta().getPersistentDataContainer()
                .get(KEY_SNAP_DIFF, PersistentDataType.DOUBLE);
        if (diff == null || diff.doubleValue() <= 0) return null;
        Double boost = stack.getItemMeta().getPersistentDataContainer()
                .get(KEY_SNAP_BOOST, PersistentDataType.DOUBLE);
        return new double[]{diff.doubleValue(),
                boost == null ? 0.0 : boost.doubleValue()};
    }

    /** Mint one earned key item of a tier (amount set by caller). */
    public ItemStack keyItem(ChanceConfig.Tier tier) {
        return keyItem(tier, null);
    }

    /** Mint one key; snapshot != null stamps buy-time scaling. */
    public ItemStack keyItem(ChanceConfig.Tier tier,
                             double[] snapshot) {
        ItemStack key = new ItemStack(tier.keyMaterial);
        ItemMeta meta = key.getItemMeta();
        if (meta != null) {
            // Title colour = tier rarity; config name text kept.
            meta.setDisplayName(ChanceText.color(
                    ChanceLore.tierColor(tier.id) + "&l"
                            + ChanceText.strip(
                                    ChanceText.color(tier.keyName))));
            // Idempotent rebuild: pips + footer are stripped
            // and re-added, so reloring a key never duplicates.
            List<String> fresh = new ArrayList<String>();
            fresh.add(ChanceLore.pipsLine(
                    ChanceLore.tierColor(tier.id), tier.rank(), 6));
            for (String line : tier.keyLore) {
                fresh.add(ChanceLore.plainWords(line));
            }
            if (snapshot != null) {
                fresh.add("&7Bought key: coin rewards");
                fresh.add("&7keep buy-time scaling.");
                meta.getPersistentDataContainer().set(
                        KEY_SNAP_DIFF, PersistentDataType.DOUBLE,
                        Double.valueOf(snapshot[0]));
                meta.getPersistentDataContainer().set(
                        KEY_SNAP_BOOST, PersistentDataType.DOUBLE,
                        Double.valueOf(snapshot[1]));
            }
            fresh.add("");
            fresh.add(ChanceLore.footer(
                    ChanceLore.tierColor(tier.id),
                    tier.id.toUpperCase(java.util.Locale.ROOT)
                            + " \u00b7 CRATE KEY"));
            List<String> lore = new ArrayList<String>();
            for (String line : ChanceLore.wrapAll(
                    ChanceLore.rebuild(fresh, fresh))) {
                lore.add(ChanceText.color(line));
            }
            meta.setLore(lore);
            meta.addItemFlags(ChanceGuiStyle.displayFlags());
            meta.getPersistentDataContainer().set(
                    KEY_TIER, PersistentDataType.STRING, tier.id);
            if ("common".equals(tier.id)) {
                // Legacy tag too: every existing key guard applies.
                meta.getPersistentDataContainer().set(
                        ChanceService.CRATE_KEY, PersistentDataType.BYTE,
                        (byte) 1);
            }
            key.setItemMeta(meta);
        }
        return key;
    }

    /** Give earned keys, overflow drops at the feet. */
    public void giveKeys(Player player, ChanceConfig.Tier tier, int amount) {
        giveKeys(player, tier, amount, null);
    }

    /** Give keys with a scaling snapshot (bought/exchanged). */
    public void giveKeys(Player player, ChanceConfig.Tier tier,
                         int amount, double[] snapshot) {
        int left = Math.max(0, amount);
        while (left > 0) {
            ItemStack key = keyItem(tier, snapshot);
            int stack = Math.min(64, left);
            key.setAmount(stack);
            java.util.Map<Integer, ItemStack> rest =
                    player.getInventory().addItem(key);
            for (ItemStack r : rest.values()) {
                player.getWorld().dropItemNaturally(
                        player.getLocation(), r);
            }
            left -= stack;
        }
    }

    // ---------- exchange ----------
    /** Next tier up, or null at Divine. */
    public ChanceConfig.Tier tierAbove(ChanceConfig.Tier tier) {
        int rank = tier.rank();
        return rank + 1 < ChanceConfig.TIER_IDS.length
                ? config.tier(ChanceConfig.TIER_IDS[rank + 1]) : null;
    }

    /** Next tier down, or null at Common. */
    public ChanceConfig.Tier tierBelow(ChanceConfig.Tier tier) {
        int rank = tier.rank();
        return rank > 0
                ? config.tier(ChanceConfig.TIER_IDS[rank - 1]) : null;
    }

    /** upgrade-cost keys of this tier -> 1 key of the next tier. */
    public boolean upgradeKey(Player player, ChanceConfig.Tier tier) {
        return upgradeKeys(player, tier, 1);
    }
    /** Bulk upgrade (shift-click x10): all-or-nothing consume. */
    public boolean upgradeKeys(Player player, ChanceConfig.Tier tier,
                               int count) {
        ChanceConfig.Tier above = tierAbove(tier);
        if (above == null || count <= 0) return false;
        if (!above.enabled) {
            service.send(player, "feature-disabled");
            service.playSound(player, "error");
            return false;
        }
        int cost = config.upgradeCost * count;
        double[] snapshot = consumeKeysSnapshot(player, tier.id, cost);
        if (snapshot == FAILED) {
            service.send(player, "crate-key-exchange-short",
                    "amount", String.valueOf(cost),
                    "item", ChanceText.strip(ChanceText.color(tier.keyName)),
                    "keys", String.valueOf(countKeys(player, tier.id)));
            service.playSound(player, "error");
            return false;
        }
        giveKeys(player, above, count, snapshot);
        service.send(player, "crate-key-upgraded",
                "amount", String.valueOf(cost),
                "item", ChanceText.strip(ChanceText.color(above.keyName)));
        service.playSound(player, "buy");
        return true;
    }

    /** 1 key of this tier -> downgrade-yield keys of the tier below. */
    public boolean downgradeKey(Player player, ChanceConfig.Tier tier) {
        return downgradeKeys(player, tier, 1);
    }
    /** Bulk downgrade (shift-click x10): all-or-nothing consume. */
    public boolean downgradeKeys(Player player, ChanceConfig.Tier tier,
                                 int count) {
        ChanceConfig.Tier below = tierBelow(tier);
        if (below == null || count <= 0) return false;
        if (!below.enabled) {
            service.send(player, "feature-disabled");
            service.playSound(player, "error");
            return false;
        }
        double[] snapshot = consumeKeysSnapshot(player, tier.id, count);
        if (snapshot == FAILED) {
            service.send(player, "crate-key-exchange-short",
                    "amount", String.valueOf(count),
                    "item", ChanceText.strip(ChanceText.color(tier.keyName)),
                    "keys", String.valueOf(countKeys(player, tier.id)));
            service.playSound(player, "error");
            return false;
        }
        giveKeys(player, below, config.downgradeYield * count, snapshot);
        service.send(player, "crate-key-downgraded",
                "amount", String.valueOf(config.downgradeYield * count),
                "item", ChanceText.strip(ChanceText.color(below.keyName)));
        service.playSound(player, "buy");
        return true;
    }

    // ---------- EV ----------
    private double[] chances(List<ChanceCatalog.Loot> loot) {
        double[] out = new double[loot.size()];
        for (int i = 0; i < loot.size(); i++) out[i] = loot.get(i).chance;
        return out;
    }

    private String[] rarities(List<ChanceCatalog.Loot> loot) {
        String[] out = new String[loot.size()];
        for (int i = 0; i < loot.size(); i++) out[i] = loot.get(i).rarity;
        return out;
    }

    /** Coin reward for this player: difficulty, then Coin Boost. */
    public long coinsFor(Player player, ChanceCatalog.Loot loot) {
        return ChanceMath.boostedCoins(service.scaledCoins(loot.coins),
                service.coinBoostPercent(player));
    }

    /** Coin-equivalent value of one loot entry for this player. */
    public double valueFor(Player player, ChanceCatalog.Loot loot) {
        return coinsFor(player, loot)
                + (double) loot.itemValue * loot.amount;
    }

    /** Exact base EV per open of a tier for this player. */
    public double evFor(Player player, ChanceConfig.Tier tier) {
        List<ChanceCatalog.Loot> loot = loot(tier);
        double[] chances = chances(loot);
        long[] coins = new long[loot.size()];
        long[] values = new long[loot.size()];
        int[] amounts = new int[loot.size()];
        for (int i = 0; i < loot.size(); i++) {
            coins[i] = coinsFor(player, loot.get(i));
            values[i] = loot.get(i).itemValue;
            amounts[i] = loot.get(i).amount;
        }
        return ChanceCrateMath.crateEv(chances, coins, values, amounts);
    }

    /** Exact pity-adjusted long-run EV per open for this player. */
    public double pityEvFor(Player player, ChanceConfig.Tier tier) {
        List<ChanceCatalog.Loot> loot = loot(tier);
        double[] values = new double[loot.size()];
        for (int i = 0; i < loot.size(); i++) {
            values[i] = valueFor(player, loot.get(i));
        }
        return ChanceMath.pityEv(chances(loot), rarities(loot), values,
                tier.pityThreshold);
    }

    /** Displayed chance percent of an entry, normalised like the roll. */
    public double chancePercent(ChanceConfig.Tier tier,
                                ChanceCatalog.Loot entry) {
        return ChanceCrateMath.chancePercent(entry.chance,
                ChanceCrateMath.chanceSum(chances(loot(tier))));
    }

    /**
     * Chance percent of an entry on this player's NEXT open:
     * when pity guarantees rare+, common entries are 0% and
     * rare+ entries renormalise over the rare+ sum, exactly
     * like the pity roll. Otherwise the base chance.
     */
    public double chancePercentFor(Player player,
                                   ChanceConfig.Tier tier,
                                   ChanceCatalog.Loot entry) {
        ChanceStore.CrateState state =
                store.crateState(player.getUniqueId(), tier.id);
        if (!ChanceMath.pityGuaranteed(state.streak,
                tier.pityThreshold)) {
            return chancePercent(tier, entry);
        }
        if (!ChanceMath.isRarePlus(entry.rarity)) return 0.0;
        double rareSum = 0.0;
        for (ChanceCatalog.Loot l : loot(tier)) {
            if (ChanceMath.isRarePlus(l.rarity)) rareSum += l.chance;
        }
        return ChanceCrateMath.chancePercent(entry.chance, rareSum);
    }

    /** Coin-equivalent values of every entry for this player. */
    public double[] valuesFor(Player player, ChanceConfig.Tier tier) {
        List<ChanceCatalog.Loot> loot = loot(tier);
        double[] values = new double[loot.size()];
        for (int i = 0; i < loot.size(); i++) {
            values[i] = valueFor(player, loot.get(i));
        }
        return values;
    }

    /** P(one open beats the key price), percent. */
    public double profitHitPercent(Player player,
                                   ChanceConfig.Tier tier) {
        return ChanceMath.profitHitChance(chances(loot(tier)),
                valuesFor(player, tier), keyPrice(player, tier)) * 100.0;
    }

    /** Median return (half of opens return this or less). */
    public double medianFor(Player player, ChanceConfig.Tier tier) {
        return ChanceMath.medianValue(chances(loot(tier)),
                valuesFor(player, tier));
    }

    /** Expected house keep per 100 opens at the key price. */
    public double houseKeepsPer100(Player player,
                                   ChanceConfig.Tier tier) {
        return ChanceMath.houseKeepsPer100(keyPrice(player, tier),
                pityEvFor(player, tier));
    }

    /**
     * Jackpot-entry chance percent, computed from the live table:
     * the highest-value entry (the jackpot), normalised like the
     * roll. Never hardcoded.
     */
    public double jackpotChancePercent(ChanceConfig.Tier tier) {
        List<ChanceCatalog.Loot> loot = loot(tier);
        ChanceCatalog.Loot best = null;
        double bestValue = -1.0;
        for (ChanceCatalog.Loot entry : loot) {
            double value = entry.coins
                    + (double) entry.itemValue * entry.amount;
            if (value > bestValue) {
                bestValue = value;
                best = entry;
            }
        }
        return best == null ? 0.0 : chancePercent(tier, best);
    }

    /** Small-entry share percent: P(value <= key price). */
    public double smallChancePercent(Player player,
                                     ChanceConfig.Tier tier) {
        return 100.0 - profitHitPercent(player, tier);
    }

    public String displayName(Player player, ChanceCatalog.Loot loot) {
        return ChanceCrateMath.scaledRewardName(
                loot.name, loot.coins, coinsFor(player, loot));
    }

    // ---------- open ----------
    /**
     * Roll one open of a tier: pity-aware roll, duplicate check,
     * CrateOpenEvent, consume one key, queue the pending reward
     * and the pity state (bounded async writer) before any
     * animation. Returns the
     * result for the GUI, or null (reason already messaged). The
     * GUI animates, then pays via ChanceService.givePending; quit /
     * join / disable pay the same pending exactly once.
     */
    public OpenResult open(Player player, ChanceConfig.Tier tier) {
        return open(player, tier, false);
    }

    OpenResult open(Player player, ChanceConfig.Tier tier,
                    boolean bulk) {
        if (!config.cratesEnabled || !tier.enabled) {
            service.send(player, "feature-disabled");
            service.playSound(player, "error");
            return null;
        }
        if (!service.gate(player, "crate")) return null;
        UUID uuid = player.getUniqueId();
        if (opening.contains(uuid) || service.crateOpening.contains(uuid)) {
            service.send(player, "already-opening");
            return null;
        }
        ChanceStore.PlayerState state = service.store().state(uuid);
        if (!state.cratePending.isEmpty()) {
            // Collect first; only a still-blocked pending (purse
            // full / broken row) stops this open, key untouched.
            service.collectPending(player, false);
            if (!state.cratePending.isEmpty()) return null;
        }
        List<ChanceCatalog.Loot> loot = loot(tier);
        if (loot.isEmpty()) {
            service.send(player, "crate-empty");
            return null;
        }
        if (countKeys(player, tier.id) <= 0) {
            service.send(player, "crate-no-tier-key",
                    "item", ChanceText.strip(ChanceText.color(tier.keyName)),
                    "tier", ChanceText.strip(ChanceText.color(tier.name)));
            service.playSound(player, "error");
            return null;
        }
        if (!bulk && !service.actionGuard(player)) return null;

        ChanceStore.CrateState crateState = store.crateState(uuid, tier.id);
        boolean pity = ChanceMath.pityGuaranteed(
                crateState.streak, tier.pityThreshold);
        int index = pity
                ? ChanceMath.rollRarePlusIndex(
                        chances(loot), rarities(loot), random.nextDouble())
                : ChanceCrateMath.rollIndexNormalized(
                        chances(loot), random.nextDouble());
        if (index < 0) {
            // Pity table without a rare+ entry: fall back to a
            // normal roll rather than eating the key.
            pity = false;
            index = ChanceCrateMath.rollIndexNormalized(
                    chances(loot), random.nextDouble());
        }
        if (index < 0) {
            service.send(player, "crate-empty");
            return null;
        }
        ChanceCatalog.Loot won = loot.get(index);

        // Duplicate protection: same loot as last win in this tier,
        // or a Legendary/Mythic item already carried. The item part
        // converts to coins at exactly its EV value.
        boolean duplicate = false;
        long conversion = 0L;
        if (config.duplicateProtection && won.amount > 0
                && won.material != null) {
            boolean sameAsLast = won.id != null
                    && won.id.equals(crateState.lastLoot);
            boolean carriedTop = ChanceMath.rarityRank(won.rarity) >= 3
                    && player.getInventory().contains(won.material);
            duplicate = sameAsLast || carriedTop;
            if (duplicate) {
                conversion = ChanceMath.duplicateConversionCoins(
                        won.itemValue, won.amount);
            }
        }

        String display = displayName(player, won);
        CrateOpenEvent event = new CrateOpenEvent(
                uuid, won.id, won.rarity, display);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            service.send(player, "crate-cancelled",
                    "item", display, "reward", display,
                    "amount", "1", "price", "0");
            return null;
        }
        if (!store.canSaveState(uuid)) {
            // Bounded write queue full: refuse before keys move.
            service.send(player, "storage-unavailable");
            return null;
        }
        double[] snapshot = player.isOnline()
                ? consumeKeysSnapshot(player, tier.id, 1) : FAILED;
        if (snapshot == FAILED) {
            if (player.isOnline()) {
                service.send(player, "crate-no-tier-key",
                        "item", ChanceText.strip(
                                ChanceText.color(tier.keyName)),
                        "tier", ChanceText.strip(
                                ChanceText.color(tier.name)));
            }
            return null;
        }
        long wonCoins = ChanceMath.cappedCrateCoins(won.coins,
                ChanceDifficulty.coins(),
                service.coinBoostPercent(player),
                snapshot == null ? 0.0 : snapshot[0],
                snapshot == null ? 0.0 : snapshot[1]);
        display = ChanceCrateMath.scaledRewardName(
                won.name, won.coins, wonCoins);
        // Duplicate conversion is its own result-lore line; the
        // reward name itself stays one short claim (no suffix).
        long coins = wonCoins + conversion;
        String material = duplicate || won.material == null
                ? "" : won.material.name();
        int amount = duplicate ? 0 : won.amount;
        long price = keyPrice(player, tier);
        // Value: coins paid + item sell value (duplicate conversion
        // already replaced the item part at exactly that value).
        long value = coins + (duplicate ? 0L
                : won.itemValue * (long) won.amount);
        state.cratePending = coins + "|" + material + "|" + amount
                + "|" + price + "|" + value + "|" + display;
        if (!service.store().saveState(uuid)) {
            plugin.getLogger().warning("Crate pending save not queued for "
                    + player.getName() + "; reward kept in memory.");
        }
        store.recordCrateOpen(uuid, tier.id,
                ChanceMath.nextStreak(crateState.streak,
                        ChanceMath.isRarePlus(won.rarity)),
                won.id);
        long playsBefore = store.session(uuid).plays;
        store.recordCrateEconomics(uuid, GambleService.today(),
                price, value);
        opening.add(uuid);
        service.crateOpening.add(uuid);

        OpenResult result = new OpenResult();
        result.tier = tier;
        result.loot = won;
        result.pityUsed = pity;
        result.duplicateConverted = duplicate;
        result.conversionCoins = conversion;
        result.displayName = display;
        result.keyPrice = price;
        result.value = value;
        result.coins = coins;
        result.profit = ChanceMath.isProfit(value, price);
        result.playsBefore = playsBefore;
        if (pity && !bulk) {
            service.send(player, "crate-pity",
                    "tier", ChanceText.strip(ChanceText.color(tier.name)));
        }
        return result;
    }

    /** Buy price for one key: always above pity EV (see class doc). */
    public long keyPrice(Player player, ChanceConfig.Tier tier) {
        Long floor = config.keyPriceFloors.get(tier.id);
        return ChanceCrateMath.keyPrice(pityEvFor(player, tier),
                config.keyPriceMultiplier,
                floor == null ? 0L : floor.longValue());
    }

    /** Buy one key with Coins at {@link #keyPrice}. */
    public boolean buyKey(Player player, ChanceConfig.Tier tier) {
        return buyKeys(player, tier, 1);
    }

    /**
     * Buy count keys (shift-click x10): one atomic deduction of
     * count x key price, exact total shown in lore/message.
     * Price per key stays above pity EV, so bulk changes nothing
     * about expected profit (still negative).
     */
    public boolean buyKeys(Player player, ChanceConfig.Tier tier,
                           int count) {
        if (!config.cratesEnabled || !tier.enabled || count <= 0) {
            service.send(player, "feature-disabled");
            return false;
        }
        long price = keyPrice(player, tier) * (long) count;
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null
                || api.economy().getBalance(player.getUniqueId()) < price) {
            service.send(player, "not-enough",
                    "price", CoinMath.format(price));
            service.playSound(player, "error");
            return false;
        }
        CoinMath.Result r = api.economy().removeCoins(
                player.getUniqueId(), price, "crate-key:" + tier.id);
        if (r != CoinMath.Result.OK) {
            service.send(player, "not-enough",
                    "price", CoinMath.format(price));
            service.playSound(player, "error");
            return false;
        }
        giveKeys(player, tier, count, new double[]{
                ChanceDifficulty.coins(),
                service.coinBoostPercent(player)});
        aggregateKeyBuy(player,
                ChanceText.strip(ChanceText.color(tier.keyName)),
                count, price);
        service.playSound(player, "buy");
        return true;
    }

    /** Merge rapid key buys into ONE summary (1.5s after last). */
    private void aggregateKeyBuy(final Player player, String item,
                                 int count, long price) {
        UUID uuid = player.getUniqueId();
        Object[] agg = buyAgg.get(uuid);
        if (agg != null && !item.equals(agg[0])) {
            flushKeyBuyAgg(player);
            agg = null;
        }
        if (agg == null) {
            agg = new Object[]{item, 0, 0L, -1};
            buyAgg.put(uuid, agg);
        }
        agg[1] = Integer.valueOf(((Integer) agg[1]).intValue() + count);
        agg[2] = Long.valueOf(((Long) agg[2]).longValue() + price);
        int oldTask = ((Integer) agg[3]).intValue();
        if (oldTask >= 0) Bukkit.getScheduler().cancelTask(oldTask);
        agg[3] = Integer.valueOf(Bukkit.getScheduler()
                .runTaskLater(plugin, new Runnable() {
                    @Override public void run() {
                        Player p = Bukkit.getPlayer(player.getUniqueId());
                        if (p != null) flushKeyBuyAgg(p);
                        else buyAgg.remove(player.getUniqueId());
                    }
                }, 30L).getTaskId());
    }

    /** Send the one aggregated key-buy summary, if any. */
    public void flushKeyBuyAgg(Player player) {
        Object[] agg = buyAgg.remove(player.getUniqueId());
        if (agg == null) return;
        int task = ((Integer) agg[3]).intValue();
        if (task >= 0) Bukkit.getScheduler().cancelTask(task);
        service.send(player, "crate-key-bought",
                "item", String.valueOf(agg[0]),
                "amount", String.valueOf(agg[1]),
                "price", CoinMath.format(((Long) agg[2]).longValue()));
    }

    /**
     * All bulk rewards on ONE chat line, first-seen order:
     * "225 Coins &7x3 &7\u00b7 &f750 Coins" (x1 omitted).
     */
    static String bulkRewardsText(
            java.util.Map<String, Integer> won) {
        StringBuilder out = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e
                : won.entrySet()) {
            if (out.length() > 0) out.append(" &7\u00b7 ");
            out.append("&f").append(e.getKey());
            if (e.getValue().intValue() > 1) {
                out.append(" &7x").append(e.getValue());
            }
        }
        return out.toString();
    }

    /**
     * Shift-open up to {@code count} keys, animation skipped.
     * Each roll is a normal open (pity streak, duplicate
     * protection, pending paid exactly once per roll), so bulk
     * EV per key is identical; only variance per session drops.
     * Chat is one 3-line summary (header / joined rewards /
     * total with green-red net), no per-roll win or pity chat
     * and no session net. Returns opens completed.
     */
    public int openMany(Player player, ChanceConfig.Tier tier,
                        int count) {
        int want = Math.min(count, countKeys(player, tier.id));
        if (want <= 0) {
            service.send(player, "crate-no-tier-key",
                    "item", ChanceText.strip(
                            ChanceText.color(tier.keyName)),
                    "tier", ChanceText.strip(
                            ChanceText.color(tier.name)));
            service.playSound(player, "error");
            return 0;
        }
        java.util.Map<String, Integer> won =
                new java.util.LinkedHashMap<String, Integer>();
        long totalCoins = 0L;
        long totalValue = 0L;
        long totalKeyPrice = 0L;
        long playsBefore = store.session(player.getUniqueId()).plays;
        int done = 0;
        for (int i = 0; i < want; i++) {
            OpenResult result = open(player, tier, true);
            if (result == null) break;
            service.suppressNextWonChat(player);
            finishOpen(player);
            // Coin part owed by this roll (paid now, or kept
            // pending when the purse is full) - never a balance
            // delta, which a blocked pending would undercount.
            totalCoins += result.coins;
            totalValue += result.value;
            totalKeyPrice += result.keyPrice;
            String reward = ChanceMessages.rewardText(
                    result.displayName);
            Integer n = won.get(reward);
            won.put(reward,
                    Integer.valueOf(n == null ? 1 : n.intValue() + 1));
            done++;
        }
        if (done > 0) {
            // Exactly 3 chat lines: header, all rewards joined
            // on one line, total. No session net here; that
            // lives in stats/GUI and the reality check only.
            // Net colour comes from {net-color} (ChanceMessages).
            service.send(player, "crate-bulk-header",
                    "amount", String.valueOf(done),
                    "tier", ChanceText.strip(
                            ChanceText.color(tier.name)));
            service.send(player, "crate-bulk-line",
                    "rewards", bulkRewardsText(won));
            service.send(player, "crate-bulk-total",
                    "coins", CoinMath.format(totalCoins),
                    "amount", String.valueOf(done),
                    "keys", String.valueOf(countKeys(player, tier.id)),
                    "net", ChanceCrateMath.formatSigned(
                            totalValue - totalKeyPrice),
                    "value", CoinMath.format(totalValue),
                    "price", CoinMath.format(totalKeyPrice));
            // Celebration only when the batch beat its key prices.
            service.playSound(player,
                    ChanceMath.isProfit(totalValue, totalKeyPrice)
                            ? "crate-win" : "crate-plain");
            service.maybeRealityCheck(player, playsBefore);
        }
        return done;
    }

    /** Animation finished (or GUI closed): pay the pending once. */
    public void finishOpen(Player player) {
        opening.remove(player.getUniqueId());
        service.givePending(player);
    }

    /** Quit/disable: forget animation state; pending pays on join
     *  (quit) or was already paid by the disable path. */
    public void forget(UUID uuid) {
        opening.remove(uuid);
        Player p = Bukkit.getPlayer(uuid);
        if (p != null) flushKeyBuyAgg(p); else buyAgg.remove(uuid);
    }
}
