package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.shop.api.event.PerkChangeEvent;
import io.github.ik4w4.lotus.shop.api.event.ShopBuyEvent;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** All LotusShop behaviour. GUI in ShopGui, events in ShopListeners. */
public final class ShopService {
    public static final NamespacedKey CRATE_KEY = new NamespacedKey("lotus", "crate_key");
    public static final NamespacedKey CRATE_KEY_TIER =
            new NamespacedKey("lotus", "crate_key_tier");
    /**
     * Tag on every item stack given by a shop purchase:
     * lotus:shop_bought = BYTE 1. LotusSkills quest guard reads it so
     * bought items never count as gathered; /sellall skips tagged stacks.
     */
    public static final NamespacedKey XP_BOTTLE_KEY =
            new NamespacedKey("lotus", "xp_bottle");
    public static final NamespacedKey SHOP_BOUGHT_KEY =
            new NamespacedKey("lotus", "shop_bought");

    private final LotusShopPlugin plugin;
    private final ShopStore store;
    private final ShopMessages messages;
    private volatile ShopCatalog catalog;
    private volatile ShopConfig settings;
    private final Random random = new Random();

    public volatile double worstRatio = 0.0;
    public volatile String worstItem = "";
    /** Worst uncapped sell ratio incl. coins multiplier + max boost. */
    public volatile double worstSellRatio = 0.0;
    /** Multipliers the cached audit/EV were computed with (see below). */
    private volatile double auditedShopPrice = Double.NaN;
    private volatile double auditedCoins = Double.NaN;

    private final Map<UUID, long[]> mobWindow = new HashMap<UUID, long[]>();
    /** Rapid buy/sell-hand chat aggregation (2s sliding window,
     *  see TradeChatAgg) plus its per-player flush task id. */
    private final TradeChatAgg tradeAgg = new TradeChatAgg();
    private final Map<UUID, Integer> tradeAggTask =
            new HashMap<UUID, Integer>();
    private final Map<UUID, Long> lastAction = new HashMap<UUID, Long>();
    /** event -> pre-Lotus pre-absorption damage (non-fall floor). */
    private final Map<EntityDamageEvent, Double> damageOriginal =
            new java.util.IdentityHashMap<EntityDamageEvent, Double>();
    /** Potion effects we applied per player, with their amplifier. */
    private final Map<UUID, Map<PotionEffectType, Integer>> appliedEffects =
            new HashMap<UUID, Map<PotionEffectType, Integer>>();
    /** Last Regeneration-perk heal per player (hearts/minute gate). */
    private final Map<UUID, Long> lastRegenHeal = new HashMap<UUID, Long>();
    /** Absorption hearts last granted by the Armor perk per player. */
    private final Map<UUID, Double> armorAbsorption =
            new HashMap<UUID, Double>();
    /**
     * Last Armor absorption refill per player. Deliberately NOT
     * cleared on quit/toggle/remove: relogging or toggling the
     * perk off/on must not refill consumed hearts (refresh guard).
     */
    private final Map<UUID, Long> lastArmorGrant =
            new HashMap<UUID, Long>();
    /** Players currently drinking a Lotus XP bottle: exact points,
     *  XP Boost must not multiply the bottle (lore promises exact). */
    private final Set<UUID> xpBottleDrinkers = new HashSet<UUID>();
    /** Monsters Night Eyes made glow; unset when out of radius. */
    private final Set<UUID> nightGlow = new HashSet<UUID>();
    private static final UUID SWIFT_MODIFIER =
            UUID.fromString("10f7a1c2-3d4e-4a5b-8c6d-7e8f90a1b2c3");
    public static final NamespacedKey MAGNET_BONUS_KEY =
            new NamespacedKey("lotus", "magnet_radius_bonus");

    public ShopService(LotusShopPlugin plugin, ShopStore store,
                       ShopCatalog catalog, ShopConfig settings,
                       ShopMessages messages) {
        this.plugin = plugin;
        this.store = store;
        this.catalog = catalog;
        this.settings = settings;
        this.messages = messages;
        recompute();
    }

    public ShopCatalog catalog() { return catalog; }
    public ShopConfig settings() { return settings; }
    public ShopStore store() { return store; }
    public ShopMessages messages() { return messages; }
    private LotusCoreApi api() { return LotusCoreApi.get(); }

    /** Live reload: swap catalog/settings, recompute audit. */
    public void reload(ShopCatalog newCatalog, ShopConfig newSettings) {
        this.catalog = newCatalog;
        this.settings = newSettings;
        lastAction.clear();
        recompute();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (featureOn("perks", p)) applyPerks(p);
            else removePerkEffects(p);
        }
    }

    /**
     * Recompute the cached arbitrage audit. It depends on the
     * difficulty multipliers (effective buy prices),
     * so the multipliers used are remembered: refreshDifficultyCache()
     * re-audits when the preset changed in Core without a shop reload.
     * Reload always recomputes (reload re-audit).
     */
    private void recompute() {
        auditedShopPrice = ShopDifficulty.shopPrice();
        auditedCoins = ShopDifficulty.coins();
        auditArbitrage();
    }

    /** Re-audit if the difficulty preset changed. */
    public void refreshDifficultyCache() {
        if (ShopDifficulty.shopPrice() != auditedShopPrice
                || ShopDifficulty.coins() != auditedCoins) {
            recompute();
        }
    }

    /** Difficulty note for the enable/reload log line. */
    public String difficultyNote() {
        return "difficulty " + ShopDifficulty.preset()
                + " (coins x" + ShopDifficulty.coins()
                + ", shop price x" + ShopDifficulty.shopPrice() + ")";
    }

    // ---------- difficulty-scaled amounts (base tables are normal) ----------
    /** Effective unit buy price: scale(base, shopPrice), pre-discount. */
    public long effectiveBuyPrice(long basePrice) {
        return ShopDifficulty.scale(basePrice, ShopDifficulty.shopPrice());
    }

    public long effectiveBuyPrice(ShopCatalog.Item item) {
        return item == null ? 0L : effectiveBuyPrice(item.price);
    }

    /** Buy total: effective unit price, then level discount. */
    public long buyTotal(ShopCatalog.Item item, int amount,
                         double discountPercent) {
        return ShopMath.discountedPrice(
                effectiveBuyPrice(item), amount, discountPercent);
    }

    /** Coin-income amount scaled by the difficulty coins multiplier. */
    public long scaledCoins(long baseCoins) {
        return ShopDifficulty.scale(baseCoins, ShopDifficulty.coins());
    }

    /** Mob-money window cap, scaled by the coins multiplier. */
    public long mobMoneyCap() {
        return scaledCoins(settings.mobCap);
    }

    // ---------- gates, messages, sounds, guards ----------
    public boolean featureOn(String feature, Player player) {
        if (!settings.feature(feature)) return false;
        if ("mobmoney".equals(feature) && !settings.mobEnabled) return false;
        return player == null
                || !settings.worldBlocked(feature, player.getWorld().getName());
    }

    /** Gate with a player-facing reason. True = allowed. */
    public boolean gate(Player player, String feature) {
        if (!settings.feature(feature)
                || ("mobmoney".equals(feature) && !settings.mobEnabled)) {
            send(player, "feature-disabled");
            playSound(player, "error");
            return false;
        }
        if (settings.worldBlocked(feature, player.getWorld().getName())) {
            send(player, "world-blocked");
            playSound(player, "error");
            return false;
        }
        return true;
    }

    /**
     * Send with common placeholders always available:
     * {player} {coins} {balance} plus caller pairs (item/amount/price...).
     */
    public void send(Player player, String key, String... pairs) {
        List<String> all = new ArrayList<String>();
        if (pairs != null) {
            for (String s : pairs) all.add(s);
        }
        long balance = api() == null ? 0L
                : api().economy().getBalance(player.getUniqueId());
        all.add("player"); all.add(player.getName());
        all.add("coins"); all.add(CoinMath.format(balance));
        all.add("balance"); all.add(CoinMath.format(balance));
        messages.send(player, key, all.toArray(new String[0]));
    }

    public void playSound(Player player, String key) {
        ShopConfig.SoundSpec spec = settings.sound(key);
        if (spec != null && spec.sound != null) {
            player.playSound(player.getLocation(), spec.sound,
                    spec.volume, spec.pitch);
        }
    }

    /** Double-click / macro guard for money actions. True = allowed. */
    public boolean actionGuard(Player player) {
        long cooldown = settings.clickCooldownMs;
        if (cooldown <= 0) return true;
        long now = System.currentTimeMillis();
        Long last = lastAction.get(player.getUniqueId());
        if (last != null && now - last.longValue() < cooldown) return false;
        lastAction.put(player.getUniqueId(), Long.valueOf(now));
        return true;
    }

    private boolean charge(Player player, long price, String reason) {
        if (price < 0) {
            plugin.getLogger().warning("Refusing negative charge " + price
                    + " (" + reason + ") for " + player.getName());
            return false;
        }
        if (price == 0) return true;
        CoinMath.Result r = api().economy().removeCoins(
                player.getUniqueId(), price, reason);
        if (r != CoinMath.Result.OK) {
            send(player, "not-enough", "price", CoinMath.format(price),
                    "amount", "1", "item", reason);
            playSound(player, "error");
            return false;
        }
        return true;
    }


    // ---------- arbitrage audit ----------
    /**
     * Audit on EFFECTIVE buy prices: sell*1.35 < effectiveBuy*0.80 with
     * the configured market/discount percents. Sell prices are unscaled,
     * so a custom preset (shopPrice < 1) can turn a safe item into a loop;
     * also tagged and skipped by /sellall, so the block is the second
     * line of defence, covering untagged copies too. Sell payouts
     * are capped at the safe unit price instead of blocked.)
     */
    private void auditArbitrage() {
        double market = settings.auditMarketPercent;
        // Audit discount never below the real 20% total cap,
        // or the sell cap would loosen past the worst case.
        double discount = Math.max(20.0, settings.auditDiscountPercent);
        double shopPrice = ShopDifficulty.shopPrice();
        double coins = ShopDifficulty.coins();
        double worst = 0.0;
        String worstName = "";
        double worstSell = 0.0;
        for (Map.Entry<String, Long> e : catalog.buyPrices.entrySet()) {
            Material mat = Material.matchMaterial(e.getKey());
            if (mat == null) continue;
            double sellCoins = sellBaseCents(mat) / 100.0;
            if (sellCoins <= 0) continue;
            Long buy = e.getValue();
            long effectiveBuy = ShopDifficulty.scale(
                    buy.longValue(), shopPrice);
            double ratio = sellCoins * (1.0 + market / 100.0)
                    / (effectiveBuy * (1.0 - discount / 100.0));
            if (ratio > worst) { worst = ratio; worstName = e.getKey(); }
            // Sell payout scales with the coins multiplier and Coin
            // Boost, so the uncapped sell ratio can pass 1.0 (iron on
            // super-easy: 1.940625, with Coin Boost V 3.39609375).
            // sellPayout caps the paid unit price at the safe cap, and
            // shop-bought stacks never sell at all, so no loop exists;
            // the ratio is reported, the cap does the blocking.
            double sellRatio = ShopMath.sellAuditRatio(
                    Math.round(sellCoins), effectiveBuy, coins,
                    PerkMath.MAX_BOOST_PERCENT, market, discount);
            if (sellRatio > worstSell) worstSell = sellRatio;
            if (ratio >= 1.0) {
                plugin.getLogger().warning("Arbitrage loop capped: " + e.getKey()
                        + " sell " + sellCoins + " buy " + buy
                        + " effective buy " + effectiveBuy
                        + " (shop price x" + shopPrice + ")"
                        + " ratio " + ratio
                        + " - sell payout capped at the safe unit price.");
            }
        }
        // Conversion sweep: every recipe output whose ingredients are
        // buy-acquirable gets the same cap; warn where the uncapped
        // payout would loop (the cap is what blocks it).
        Map<String, Long> buyCents = buyCentsMap();
        java.util.Set<String> outputs = new HashSet<String>();
        for (String[] table : new String[][]{
                SellPricing.RECIPES, SellPricing.CONVERSIONS}) {
            for (String recipe : table) {
                String lhs = recipe.substring(0, recipe.indexOf('='));
                outputs.add(lhs.substring(0, lhs.lastIndexOf('x')));
            }
        }
        int cappedConversions = 0;
        for (String output : outputs) {
            long cost = SellPricing.acquisitionCostCents(
                    output, buyCents, new HashSet<String>());
            if (cost <= 0) continue;
            Material mat = Material.matchMaterial(output);
            if (mat == null) continue;
            long capCents = SellPricing.capCentsForCost(
                    cost, market, discount);
            double uncappedPayout = sellBaseCents(mat) / 100.0
                    * coins * (1.0 + PerkMath.MAX_BOOST_PERCENT / 100.0);
            if (uncappedPayout * 100.0 > capCents) {
                cappedConversions++;
                plugin.getLogger().warning("Conversion loop capped: "
                        + output + " ingredient cost " + (cost / 100.0)
                        + " uncapped payout " + uncappedPayout
                        + " capped at " + (capCents / 100.0) + "/unit.");
            }
            double afterCap = (capCents / 100.0) * (1.0 + market / 100.0)
                    / ((cost / 100.0) * (1.0 - discount / 100.0));
            if (afterCap > worst) {
                // after-cap ratio is <= 1 by construction; track only
                // as a sanity bound, worst stays the uncapped stocked
                // ratio reported to admins.
            }
        }
        if (cappedConversions > 0) {
            plugin.getLogger().info("Sell conversion audit: "
                    + cappedConversions
                    + " conversion(s) payout-capped below ingredient cost.");
        }
        worstRatio = worst;
        worstItem = worstName;
        worstSellRatio = worstSell;
    }

    /**
     * Base sell value in hundredths of a coin, before difficulty/boost/
     * cap. Order: config sell.prices (whole coins, exact) > config
     * sell.fallback.values.<category> > SellPricing explicit table >
     * category default; fallback values scale by sell.fallback.multiplier.
     * 0 = excluded/unobtainable or fallback disabled with no override.
     */
    public long sellBaseCents(Material m) {
        if (m == null || SellPricing.isExcluded(m.name())) return 0L;
        Long p = catalog.sellPrices.get(m);
        if (p != null) return p.longValue() * 100L;
        if (!settings.sellFallbackEnabled) return 0L;
        String cat = SellPricing.category(m.name());
        Double catOverride = settings.sellFallbackValues.get(cat);
        long cents;
        if (catOverride != null) {
            cents = Math.round(catOverride.doubleValue() * 100.0);
            if (cat.startsWith("armor-")) {
                // keep piece proportions under a category override
                long def = SellPricing.baseCents(m.name());
                long catDef = SellPricing.categoryDefaultCents(cat);
                if (catDef > 0) cents = Math.round(cents
                        * (double) def / (double) catDef);
            }
        } else {
            cents = SellPricing.baseCents(m.name());
        }
        if (cents <= 0) return 0L;
        return Math.max(1L, Math.round(
                cents * settings.sellFallbackMultiplier));
    }

    /** Whole-coin base sell price (floor of cents); 0 = unsellable. */
    public long sellPrice(Material m) {
        refreshDifficultyCache();
        return sellBaseCents(m) / 100L;
    }

    /** Effective buy prices in cents, for acquisition-cost caps. */
    private Map<String, Long> buyCentsMap() {
        Map<String, Long> out = new HashMap<String, Long>();
        double shopPrice = ShopDifficulty.shopPrice();
        for (Map.Entry<String, Long> e : catalog.buyPrices.entrySet()) {
            out.put(e.getKey(), Long.valueOf(ShopDifficulty.scale(
                    e.getValue().longValue(), shopPrice) * 100L));
        }
        return out;
    }

    /**
     * Safe per-unit payout cap in cents, -1 = uncapped. Conversion-
     * aware: the cap comes from the cheapest buy-side acquisition
     * cost of the item - its own shop price OR crafting/smelting it
     * from stocked ingredients (iron block from 9 stocked ingots,
     * planks from a stocked log, blaze powder from a stocked rod).
     * Cap = floor(cost x (1-maxDiscount) / (1+market)), so at every
     * difficulty coins multiplier, Coin Boost and level discount,
     * buy -> craft -> sell profit is <= 0. Shop-bought tagged stacks
     * never sell at all; this caps untagged crafted copies.
     */
    public long sellCapCentsUnit(Material m) {
        if (m == null) return -1L;
        long cost = SellPricing.acquisitionCostCents(m.name(),
                buyCentsMap(), new HashSet<String>());
        return SellPricing.capCentsForCost(cost,
                settings.auditMarketPercent,
                Math.max(20.0, settings.auditDiscountPercent));
    }

    /** Exact payout for amount of one material (no durability/enchant). */
    public long sellPayout(Player player, Material m, int amount) {
        long cents = sellBaseCents(m);
        if (cents <= 0 || amount <= 0) return 0L;
        refreshDifficultyCache();
        return ShopMath.sellPayoutCents(cents * (long) amount, amount,
                ShopDifficulty.coins(), coinBoostPercent(player),
                sellCapCentsUnit(m));
    }

    /** Total enchant levels on a stack (incl. stored book enchants). */
    public int enchantLevels(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return 0;
        ItemMeta meta = stack.getItemMeta();
        int total = 0;
        for (Integer lvl : meta.getEnchants().values()) {
            total += lvl.intValue();
        }
        if (meta instanceof org.bukkit.inventory.meta.EnchantmentStorageMeta) {
            for (Integer lvl : ((org.bukkit.inventory.meta
                    .EnchantmentStorageMeta) meta)
                    .getStoredEnchants().values()) {
                total += lvl.intValue();
            }
        }
        return total;
    }

    /**
     * Base value of one stack in cents: material value x amount,
     * durability-scaled for damageable gear, plus enchant bonus %.
     */
    public long stackBaseCents(ItemStack stack) {
        if (stack == null) return 0L;
        long unit = sellBaseCents(stack.getType());
        if (unit <= 0) return 0L;
        long perItem = unit;
        if (settings.sellDurabilityEnabled && stack.hasItemMeta()
                && stack.getItemMeta() instanceof
                        org.bukkit.inventory.meta.Damageable) {
            int damage = ((org.bukkit.inventory.meta.Damageable)
                    stack.getItemMeta()).getDamage();
            perItem = SellPricing.durabilityCents(unit, damage,
                    stack.getType().getMaxDurability(),
                    settings.sellDurabilityMinFraction);
        }
        perItem += SellPricing.enchantBonusCents(unit,
                enchantLevels(stack), settings.sellEnchantBonusPercent,
                settings.sellEnchantBonusMaxPercent);
        return perItem * (long) stack.getAmount();
    }

    /** Exact payout for one stack right now (cap included). */
    public long stackPayout(Player player, ItemStack stack) {
        long cents = stackBaseCents(stack);
        if (cents <= 0) return 0L;
        refreshDifficultyCache();
        return ShopMath.sellPayoutCents(cents, stack.getAmount(),
                ShopDifficulty.coins(), coinBoostPercent(player),
                sellCapCentsUnit(stack.getType()));
    }

    /** Tools/armor/weapons: sellall skips these unless configured. */
    public boolean isGear(ItemStack stack) {
        if (stack == null) return false;
        String n = stack.getType().name();
        String cat = SellPricing.category(n);
        return cat.startsWith("tool-") || cat.startsWith("armor-")
                || cat.startsWith("sword-") || n.equals("BOW")
                || n.equals("CROSSBOW") || n.equals("SHIELD")
                || n.equals("TRIDENT") || n.equals("MACE")
                || n.equals("ELYTRA") || n.equals("FISHING_ROD")
                || n.equals("SHEARS") || n.equals("FLINT_AND_STEEL");
    }

    private boolean filledContainer(ItemStack stack) {
        String n = stack.getType().name();
        if (!stack.hasItemMeta()) return false;
        ItemMeta meta = stack.getItemMeta();
        if (n.endsWith("SHULKER_BOX") && meta instanceof
                org.bukkit.inventory.meta.BlockStateMeta) {
            org.bukkit.block.BlockState state =
                    ((org.bukkit.inventory.meta.BlockStateMeta) meta)
                            .getBlockState();
            if (state instanceof org.bukkit.block.ShulkerBox) {
                for (ItemStack inside : ((org.bukkit.block.ShulkerBox)
                        state).getInventory().getContents()) {
                    if (inside != null
                            && inside.getType() != Material.AIR) return true;
                }
            }
        }
        if (n.equals("BUNDLE")) {
            // BundleMeta is 1.17+; reflect so classic tier compiles.
            try {
                Object items = meta.getClass().getMethod("getItems")
                        .invoke(meta);
                if (items instanceof java.util.Collection
                        && !((java.util.Collection<?>) items).isEmpty()) {
                    return true;
                }
            } catch (Exception ignored) {
                // no bundle meta on this version: empty bundle value
            }
        }
        return false;
    }

    /**
     * Why a stack cannot be sold, or "" when it can. Every obtainable
     * item sells; exclusions are special/tagged items only: crate keys,
     * shop-bought stacks, any PDC-tagged special (backpack etc.),
     * renamed/lored (config), filled shulker/bundle (empty it first -
     * contents are never valued or deleted), unobtainable materials.
     */
    public String sellBlockReason(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return "empty";
        if (isCrateKey(stack)) return "crate key";
        if (stack.hasItemMeta() && stack.getItemMeta()
                .getPersistentDataContainer().has(
                        CRATE_KEY_TIER,
                        PersistentDataType.STRING)) {
            return "crate key";
        }
        if (isShopBought(stack)) return "shop-bought";
        if (SellPricing.isExcluded(stack.getType().name())) {
            return "unobtainable";
        }
        if (sellBaseCents(stack.getType()) <= 0) return "not sellable";
        if (filledContainer(stack)) {
            return "filled container (empty it first)";
        }
        if (stack.hasItemMeta()) {
            ItemMeta meta = stack.getItemMeta();
            if (!meta.getPersistentDataContainer().getKeys().isEmpty()) {
                return "special item";
            }
            if (settings.sellSkipEnchanted
                    && (meta.hasEnchants() || enchantLevels(stack) > 0)) {
                return "enchanted";
            }
            if (settings.sellSkipNamed
                    && (meta.hasDisplayName() || meta.hasLore())) {
                return "renamed";
            }
        }
        return "";
    }

    public boolean isSellable(ItemStack stack) {
        return sellBlockReason(stack).isEmpty();
    }

    /** Sell quote over a set of stacks, per-stack valued. */
    public static final class SellQuote {
        public long payout = 0L;
        public long baseTotal = 0L;
        public long baseCentsTotal = 0L;
        public int sellableCount = 0;
        public boolean capped = false;
        public final List<ItemStack> unsellable = new ArrayList<ItemStack>();
        public int unsellableCount = 0;
        public final Map<String, Integer> unsellableReasons =
                new java.util.LinkedHashMap<String, Integer>();

        /** "12 items: shop-bought x10, renamed x2" - never a spam list. */
        public String unsellableSummary() {
            StringBuilder sb = new StringBuilder();
            sb.append(unsellableCount).append(" item(s)");
            if (!unsellableReasons.isEmpty()) {
                sb.append(": ");
                boolean first = true;
                for (Map.Entry<String, Integer> e
                        : unsellableReasons.entrySet()) {
                    if (!first) sb.append(", ");
                    first = false;
                    sb.append(e.getKey()).append(" x").append(e.getValue());
                }
            }
            return sb.toString();
        }
    }

    public SellQuote sellQuote(Player player, List<ItemStack> stacks) {
        SellQuote quote = new SellQuote();
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                if (stack == null || stack.getType() == Material.AIR) {
                    continue;
                }
                String reason = sellBlockReason(stack);
                if (!reason.isEmpty()) {
                    quote.unsellable.add(stack);
                    quote.unsellableCount += stack.getAmount();
                    Integer prev = quote.unsellableReasons.get(reason);
                    quote.unsellableReasons.put(reason, Integer.valueOf(
                            (prev == null ? 0 : prev.intValue())
                                    + stack.getAmount()));
                    continue;
                }
                long cents = stackBaseCents(stack);
                quote.baseCentsTotal += cents;
                quote.sellableCount += stack.getAmount();
                long payout = stackPayout(player, stack);
                quote.payout += payout;
                long uncapped = PerkMath.boostedCoins((long) Math.floor(
                        cents * ShopDifficulty.coins() / 100.0),
                        coinBoostPercent(player));
                if (payout < uncapped) quote.capped = true;
            }
        }
        quote.baseTotal = quote.baseCentsTotal / 100L;
        return quote;
    }

    /**
     * True for a stack given by a shop purchase (lotus:shop_bought=1).
     * Checked via getKeys() like the LotusSkills quest guard, so the
     * stored PDC type does not matter.
     */
    public boolean isShopBought(ItemStack s) {
        return s != null && s.hasItemMeta()
                && s.getItemMeta().getPersistentDataContainer()
                        .getKeys().contains(SHOP_BOUGHT_KEY);
    }

    /** True when any given stack carries the shop-bought tag. */
    public boolean anyShopBought(ItemStack... stacks) {
        if (stacks == null) return false;
        for (ItemStack s : stacks) if (isShopBought(s)) return true;
        return false;
    }

    /**
     * Stamp the shop-bought tag onto an existing stack in place.
     * Tag propagation (Round 2): anything crafted/smithed/anviled/
     * ground/smelted/brewed/stonecut from a shop-bought ingredient,
     * and drops of a placed shop-bought block, stay tagged, so the
     * buy -> transform -> sell/quest loop cannot launder the tag
     * away. The item stays fully usable; it just cannot be sold
     * back or delivered to a quest.
     */
    public void tagShopBought(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return;
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().set(
                SHOP_BOUGHT_KEY, PersistentDataType.BYTE, (byte) 1);
        stack.setItemMeta(meta);
    }

    // ---------- shop buy ----------
    public void buy(Player player, ShopCatalog.Item item, int amount) {
        if (item == null || item.material == null) return;
        if (!gate(player, "shop")) return;
        if (amount < 1 || amount > 64
                || !ShopValidate.validPositivePrice(item.price)) return;
        if (!actionGuard(player)) return;
        refreshDifficultyCache();
        double discount = totalDiscountPercent(player);
        // Effective price first (difficulty), level discount second.
        long total = buyTotal(item, amount, discount);
        if (!hasSpace(player, item.material, amount)) {
            flushTradeAgg(player);
            send(player, "no-space", "item", pretty(item.material.name()),
                    "amount", String.valueOf(amount),
                    "price", CoinMath.format(total));
            playSound(player, "error");
            return;
        }
        ShopBuyEvent event = new ShopBuyEvent(player.getUniqueId(),
                item.material.name(), amount, total);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            flushTradeAgg(player);
            send(player, "buy-cancelled", "item", pretty(item.material.name()),
                    "amount", String.valueOf(amount),
                    "price", CoinMath.format(total));
            return;
        }
        // A listener may have changed the inventory: recheck before charging.
        if (!player.isOnline() || !hasSpace(player, item.material, amount)) {
            if (player.isOnline()) {
                flushTradeAgg(player);
                send(player, "no-space", "item", pretty(item.material.name()),
                        "amount", String.valueOf(amount),
                        "price", CoinMath.format(total));
            }
            return;
        }
        if (!charge(player, total, "shop-buy:" + item.material.name())) return;
        giveBought(player, item, amount);
        playSound(player, "buy");
        aggregateTrade(player, "bought", pretty(item.material.name()),
                amount, total);
    }

    /**
     * Merge one rapid trade (buy / sell-hand) into the pending
     * chat summary; held lines flush TradeChatAgg.WINDOW_TICKS
     * (2s) after the last trade, sooner when too many distinct
     * lines pile up. One compact line per key+item, no balance
     * repeat (balance lives in the GUI purse lore / /lotus bal).
     */
    private void aggregateTrade(final Player player, String key,
                                String item, long amount, long total) {
        List<TradeChatAgg.Entry> flushNow = tradeAgg.add(
                player.getUniqueId(), key, item, amount, total);
        for (TradeChatAgg.Entry entry : flushNow) {
            sendTradeLine(player, entry);
        }
        if (!tradeAgg.hasPending(player.getUniqueId())) return;
        Integer oldTask = tradeAggTask.remove(player.getUniqueId());
        if (oldTask != null) {
            Bukkit.getScheduler().cancelTask(oldTask.intValue());
        }
        final UUID uuid = player.getUniqueId();
        tradeAggTask.put(uuid, Integer.valueOf(Bukkit.getScheduler()
                .runTaskLater(plugin, new Runnable() {
                    @Override public void run() {
                        Player p = Bukkit.getPlayer(uuid);
                        if (p != null) flushTradeAgg(p);
                        else {
                            tradeAgg.drain(uuid);
                            tradeAggTask.remove(uuid);
                        }
                    }
                }, TradeChatAgg.WINDOW_TICKS).getTaskId()));
    }

    /** Send every held trade summary line now, if any. Immediate
     *  trade lines (sell-all, sell GUI, trade errors) call this
     *  first so chat stays in chronological order. */
    public void flushTradeAgg(Player player) {
        Integer task = tradeAggTask.remove(player.getUniqueId());
        if (task != null) {
            Bukkit.getScheduler().cancelTask(task.intValue());
        }
        for (TradeChatAgg.Entry entry
                : tradeAgg.drain(player.getUniqueId())) {
            sendTradeLine(player, entry);
        }
    }

    private void sendTradeLine(Player player, TradeChatAgg.Entry entry) {
        send(player, entry.key,
                "amount", CoinMath.format(entry.amount),
                "count", CoinMath.format(entry.amount),
                "item", entry.item,
                "price", CoinMath.format(entry.total),
                "total", CoinMath.format(entry.total));
    }

    /**
     * Space for a shop purchase: empty slots plus stacks similar to the
     * tagged stack that will be given (tagged stacks only merge with
     * tagged stacks, never with farmed/untagged ones).
     */
    private boolean hasSpace(Player player, Material material, int amount) {
        int max = material.getMaxStackSize();
        if (max <= 0) max = 64;
        ItemStack prototype = shopBoughtStack(material, 1);
        int space = 0;
        for (ItemStack s : player.getInventory().getStorageContents()) {
            if (s == null || s.getType() == Material.AIR) space += max;
            else if (s.isSimilar(prototype)) {
                space += Math.max(0, max - s.getAmount());
            }
            if (space >= amount) return true;
        }
        return space >= amount;
    }

    /** A stack tagged lotus:shop_bought=1 (quest guard + sellall skip). */
    public ItemStack shopBoughtStack(Material material, int amount) {
        ItemStack stack = new ItemStack(material, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(
                    SHOP_BOUGHT_KEY, PersistentDataType.BYTE, (byte) 1);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Bought stack; custom XP bottles carry name/lore/xp tag. */
    public ItemStack boughtStack(ShopCatalog.Item item, int amount) {
        ItemStack stack = shopBoughtStack(item.material, amount);
        if (item.xp > 0) {
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                if (!item.name.isEmpty())
                    meta.setDisplayName(ShopText.color(item.name));
                java.util.List<String> lore =
                        new java.util.ArrayList<String>();
                lore.add(ShopText.color("&7Experience: &a+"
                        + CoinMath.format(item.xp)));
                lore.add(ShopText.color(
                        "&eRight-click to use"));
                lore.add("");
                lore.add(ShopText.color(PerkMath.rarityColor(item.rarity)
                        + "&l\u2726 " + item.rarity
                        + " \u00b7 XP BOTTLE \u2726"));
                meta.setLore(lore);
                meta.getPersistentDataContainer().set(XP_BOTTLE_KEY,
                        PersistentDataType.LONG, Long.valueOf(item.xp));
                stack.setItemMeta(meta);
            }
        }
        return stack;
    }
    public void giveBought(Player player, ShopCatalog.Item item,
                           int amount) {
        int max = Math.max(1, item.material.getMaxStackSize());
        int left = amount;
        while (left > 0) {
            int stack = Math.min(max, left);
            java.util.Map<Integer, ItemStack> leftover = player
                    .getInventory().addItem(boughtStack(item, stack));
            for (ItemStack s : leftover.values())
                player.getWorld().dropItemNaturally(
                        player.getLocation(), s);
            left -= stack;
        }
    }
    /** Drink held custom XP bottle: exact points, consume one. */
    public boolean useXpBottle(Player player) {
        ItemStack hand = player.getInventory().getItemInMainHand();
        long xp = xpBottleValue(hand);
        if (xp <= 0) { send(player, "xp-bottle-none"); return false; }
        if (player.getGameMode() != org.bukkit.GameMode.CREATIVE) {
            if (hand.getAmount() <= 1)
                player.getInventory().setItemInMainHand(null);
            else hand.setAmount(hand.getAmount() - 1);
        }
        xpBottleDrinkers.add(player.getUniqueId());
        try {
            player.giveExp((int) Math.min(Integer.MAX_VALUE, xp));
        } finally {
            xpBottleDrinkers.remove(player.getUniqueId());
        }
        send(player, "xp-bottle-used", "xp", CoinMath.format(xp),
                "level", String.valueOf(player.getLevel()));
        playSound(player, "buy");
        return true;
    }
    public static long xpBottleValue(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return 0;
        Long v = stack.getItemMeta().getPersistentDataContainer()
                .get(XP_BOTTLE_KEY, PersistentDataType.LONG);
        return v == null ? 0 : Math.max(0, v.longValue());
    }

    /** Give in legal stacks; overflow drops at the feet (never refund+drop). */
    public void giveOrDrop(Player player, Material material, int amount) {
        giveOrDrop(player, material, amount, false);
    }

    /**
     * Give in legal stacks. shopBought=true tags every stack
     * lotus:shop_bought=1 (shop purchases only; crate loot stays
     * untagged). Overflow drops at the feet, still tagged.
     */
    public void giveOrDrop(Player player, Material material, int amount,
                           boolean shopBought) {
        int max = Math.max(1, material.getMaxStackSize());
        int left = amount;
        while (left > 0) {
            int stack = Math.min(max, left);
            ItemStack give = shopBought
                    ? shopBoughtStack(material, stack)
                    : new ItemStack(material, stack);
            Map<Integer, ItemStack> leftover = player.getInventory()
                    .addItem(give);
            for (ItemStack s : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), s);
            }
            left -= stack;
        }
    }

    // ---------- sell ----------
    /**
     * /lotus sellall: every sellable stack in the main inventory.
     * Payout per material aggregate via sellPayout (difficulty coins
     * multiplier + Coin Boost, safe-capped for shop-stocked items),
     * identical to the sell GUI and /lotus sell hand.
     */
    public boolean purseFull(Player player) {
        // Shared decision (ShopMath, compile-shared with the mod).
        return ShopMath.purseFull(
                api().economy().getBalance(player.getUniqueId()),
                api().economy().getMaxBalance());
    }

    /**
     * True when paying {@code payout} would clamp at max-balance
     * (addCoins lands a partial amount and still returns OK).
     * Sell paths refuse instead of taking items for a clamped
     * payout the quote never promised.
     */
    public boolean purseCannotFit(Player player, long payout) {
        return ShopMath.purseCannotFit(
                api().economy().getBalance(player.getUniqueId()),
                payout, api().economy().getMaxBalance());
    }

    public void sellAll(Player player) {
        if (!gate(player, "sellall")) return;
        if (purseFull(player)) { flushTradeAgg(player); send(player, "purse-full"); playSound(player, "error"); return; }
        if (!actionGuard(player)) return;
        PlayerInventory inv = player.getInventory();
        ItemStack[] contents = inv.getStorageContents();
        ItemStack[] snapshot = contents.clone();
        List<ItemStack> stacks = new ArrayList<ItemStack>();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (stack == null || stack.getType() == Material.AIR) continue;
            if (!isSellable(stack)) continue;
            if (!settings.sellAllIncludeGear && isGear(stack)) continue;
            stacks.add(stack);
            contents[i] = null;
        }
        SellQuote quote = sellQuote(player, stacks);
        if (quote.sellableCount == 0 || quote.payout <= 0) {
            flushTradeAgg(player);
            send(player, "nothing-to-sell");
            return;
        }
        if (purseCannotFit(player, quote.payout)) {
            flushTradeAgg(player);
            send(player, "purse-full"); playSound(player, "error");
            return;
        }
        inv.setStorageContents(contents);
        long balanceBefore = api().economy().getBalance(player.getUniqueId());
        CoinMath.Result r = api().economy().addCoinsSync(
                player.getUniqueId(), quote.payout, "sellall");
        if (r != CoinMath.Result.OK) {
            // Payment failed after removal: put everything back.
            plugin.getLogger().severe("sellall payment failed for "
                    + player.getName() + ": " + r + "; items restored.");
            inv.setStorageContents(snapshot);
            return;
        }
        playSound(player, "sell");
        long landed = api().economy().getBalance(player.getUniqueId())
                - balanceBefore;
        flushTradeAgg(player);
        send(player, "sold-all", "count", CoinMath.format(quote.sellableCount),
                "amount", CoinMath.format(quote.sellableCount),
                "total", CoinMath.format(landed),
                "price", CoinMath.format(landed), "item", "");
    }

    /** /lotus sell hand: sell the whole held stack when sellable. */
    public void sellHand(Player player) {
        if (!gate(player, "sellall")) return;
        if (purseFull(player)) { flushTradeAgg(player); send(player, "purse-full"); playSound(player, "error"); return; }
        if (!actionGuard(player)) return;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR) {
            flushTradeAgg(player);
            send(player, "hold-item");
            return;
        }
        String reason = sellBlockReason(hand);
        if (!reason.isEmpty()) {
            flushTradeAgg(player);
            send(player, "not-sellable", "item", pretty(hand.getType().name()),
                    "amount", String.valueOf(hand.getAmount()), "price", "0",
                    "reason", reason);
            playSound(player, "error");
            return;
        }
        int amount = hand.getAmount();
        long payout = stackPayout(player, hand);
        if (payout <= 0) {
            flushTradeAgg(player);
            send(player, "not-sellable", "item", pretty(hand.getType().name()),
                    "amount", String.valueOf(amount), "price", "0",
                    "reason", "worth under 1 coin - sell a bigger stack");
            return;
        }
        if (purseCannotFit(player, payout)) {
            flushTradeAgg(player);
            send(player, "purse-full"); playSound(player, "error");
            return;
        }
        ItemStack held = hand.clone();
        player.getInventory().setItemInMainHand(null);
        long balanceBefore = api().economy().getBalance(player.getUniqueId());
        CoinMath.Result r = api().economy().addCoinsSync(
                player.getUniqueId(), payout, "sell-hand");
        if (r != CoinMath.Result.OK) {
            plugin.getLogger().severe("sell hand payment failed for "
                    + player.getName() + ": " + r + "; item restored.");
            player.getInventory().setItemInMainHand(held);
            return;
        }
        playSound(player, "sell");
        long landed = api().economy().getBalance(player.getUniqueId())
                - balanceBefore;
        aggregateTrade(player, "sold-hand",
                pretty(held.getType().name()), amount, landed);
    }

    public void worth(Player player) {
        if (!gate(player, "sellall")) return;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand == null || hand.getType() == Material.AIR) {
            send(player, "hold-item");
            return;
        }
        String reason = sellBlockReason(hand);
        long baseCents = stackBaseCents(hand);
        if (!reason.isEmpty()) {
            send(player, "not-sellable", "item", pretty(hand.getType().name()),
                    "amount", String.valueOf(hand.getAmount()),
                    "price", SellPricing.formatCents(baseCents),
                    "base", SellPricing.formatCents(
                            sellBaseCents(hand.getType())),
                    "reason", reason);
        } else {
            long payout = stackPayout(player, hand);
            int levels = enchantLevels(hand);
            String detail = "sell value " + SellPricing.formatCents(
                    sellBaseCents(hand.getType())) + "/item";
            if (levels > 0) {
                detail += ", enchant bonus +" + Math.min(
                        settings.sellEnchantBonusMaxPercent,
                        levels * settings.sellEnchantBonusPercent) + "%";
            }
            if (sellCapCentsUnit(hand.getType()) >= 0) {
                detail += ", capped at " + SellPricing.formatCents(
                        sellCapCentsUnit(hand.getType())) + "/item";
            }
            send(player, "worth", "item", pretty(hand.getType().name()),
                    "amount", String.valueOf(hand.getAmount()),
                    "price", CoinMath.format(payout),
                    "total", CoinMath.format(payout),
                    "base", SellPricing.formatCents(baseCents),
                    "detail", detail, "reason", "");
        }
    }

    /**
     * Return sell-box journal items after a crash/restart. The journal
     * is claimed (cleared + sync save) before items are given, so a
     * second join can never return them twice. Items are only ever
     * returned, never sold from the journal.
     */
    public void returnSellJournal(Player player) {
        ShopStore.State state = store.state(player.getUniqueId());
        String journal = state.sellJournal;
        if (journal == null || journal.isEmpty()) return;
        state.sellJournal = "";
        store.saveStateSync(player.getUniqueId());
        int returned = 0;
        for (String data : journal.split(";")) {
            if (data.trim().isEmpty()) continue;
            ItemStack stack = ShopGui.deserialize(data.trim());
            if (stack == null) {
                plugin.getLogger().warning("Sell journal item for "
                        + player.getName() + " failed to deserialize; lost.");
                continue;
            }
            giveStack(player, stack);
            returned++;
        }
        if (returned > 0) send(player, "sell-journal-returned");
    }

    /** Give a stack, dropping overflow at the feet. Never deletes. */
    public void giveStack(Player player, ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return;
        Map<Integer, ItemStack> leftover =
                player.getInventory().addItem(stack);
        for (ItemStack rest : leftover.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    // ---------- mob money ----------
    public void mobKilled(Player killer, LivingEntity victim) {
        if (!featureOn("mobmoney", killer)) return;
        Long boxed = settings.mobPrices.get(victim.getType().name());
        if (boxed == null || boxed.longValue() <= 0) return;
        // Base price and cap are normal-preset values; both scale by the
        // coins multiplier (super-easy x2: cap 7000 -> 14000).
        long price = scaledCoins(boxed.longValue());
        if (settings.mobSpawnerBlacklist
                && victim.getPersistentDataContainer().has(
                        new NamespacedKey(plugin, "spawner"),
                        PersistentDataType.BYTE)) return;
        long cap = mobMoneyCap();
        long windowMs = settings.mobWindowMinutes * 60000L;
        long now = System.currentTimeMillis();
        long[] w = mobWindow.get(killer.getUniqueId());
        if (w == null || now - w[0] >= windowMs) {
            w = new long[]{now, 0, 0};
            mobWindow.put(killer.getUniqueId(), w);
        }
        long pay = ShopMath.cappedMobPay(w[1], price, cap);
        if (pay <= 0) return;
        // Coin Boost is a bonus above the window cap: the window
        // counts the base pay only, the player receives pay + bonus.
        long total = PerkMath.boostedCoins(pay, coinBoostPercent(killer));
        long balanceBefore = api().economy()
                .getBalance(killer.getUniqueId());
        CoinMath.Result r = api().economy().addCoinsSync(
                killer.getUniqueId(), total,
                "mob-money:" + victim.getType().name());
        if (r != CoinMath.Result.OK) return;
        long landed = Math.max(0L, api().economy()
                .getBalance(killer.getUniqueId()) - balanceBefore);
        // Window counts only the landed share: a 100T-cap clamp
        // must not eat the mob-money cap for Coins never received.
        w[1] += total > 0 ? pay * landed / total : 0L;
        w[2] += landed;
        if (landed < total) {
            if (w.length < 4) {
                long[] grown = new long[4];
                System.arraycopy(w, 0, grown, 0, w.length);
                w = grown;
                mobWindow.put(killer.getUniqueId(), w);
            }
            w[3] += total - landed;
        }
    }

    /** Aggregated mob-money actionbar + housekeeping, called every second. */
    public void flushMobMoney() {
        long windowMs = settings.mobWindowMinutes * 60000L;
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<UUID, long[]>> it = mobWindow.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, long[]> e = it.next();
            long[] w = e.getValue();
            if (w[2] > 0) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    String text = messages.get("mob-money",
                            "coins", CoinMath.format(w[2]),
                            "price", CoinMath.format(w[2]),
                            "player", p.getName(), "item", "", "amount", "1");
                    AdventureText.actionBar(p, text);
                }
                w[2] = 0;
            }
            if (w.length > 3 && w[3] > 0) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) {
                    send(p, "purse-clamped",
                            "coins", CoinMath.format(w[3]));
                }
                w[3] = 0;
            }
            if (now - w[0] >= windowMs && Bukkit.getPlayer(e.getKey()) == null) {
                it.remove();
            }
        }
    }

    // Crate keys live in LotusChance now; the pure PDC tag checks
    // stay here so keys are never sellable, even without LotusChance.
    /**
     * A crate key is ONLY its PDC tag (lotus:crate_key = 1), set when
     * LotusShop/LotusSkills mint it. Name, lore and material are never
     * checked, so an anvil-renamed plain tripwire hook is not a key,
     * and the tag rides the item NBT through drop/pickup, chests,
     * hoppers and death drops. Placement/crafting/anvil use is
     * cancelled in LotusChance so the tag can never be stripped by
     * turning the key into a block or another item. An already-placed
     * tripwire hook from before that guard is a plain block with no
     * tag; it is deliberately NOT refunded on break, or placing plain
     * hooks would mint keys.
     */
    public boolean isCrateKey(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return false;
        Byte tag = s.getItemMeta().getPersistentDataContainer()
                .get(CRATE_KEY, PersistentDataType.BYTE);
        return tag != null && tag.byteValue() == 1;
    }

    /**
     * True for ANY crate key: legacy tag or a valid tier tag
     * (rare+ keys carry only the tier tag, so guards
     * that check only isCrateKey let them be placed/crafted/anviled
     * and lose the tag). Forgery still needs the PDC tag itself; a
     * renamed plain item has neither tag and is never a key.
     */
    public boolean isAnyKey(ItemStack s) {
        if (isCrateKey(s)) return true;
        if (s == null || !s.hasItemMeta()) return false;
        String tag = s.getItemMeta().getPersistentDataContainer()
                .get(CRATE_KEY_TIER, PersistentDataType.STRING);
        return isTierKeyTag(tag);
    }

    /** Valid tier-key tag value (pure, unit-tested). */
    public static boolean isTierKeyTag(String tag) {
        if (tag == null) return false;
        String id = tag.trim().toLowerCase(java.util.Locale.ROOT);
        for (String known : new String[]{"common","rare","epic",
                "legendary","mythic","divine"}) {
            if (known.equals(id)) return true;
        }
        return false;
    }

    private AttributeInstance maxHealthAttribute(LivingEntity entity) {
        for (String name : new String[]{"GENERIC_MAX_HEALTH", "MAX_HEALTH"}) {
            try {
                Attribute attr = Attribute.valueOf(name);
                AttributeInstance inst = entity.getAttribute(attr);
                if (inst != null) return inst;
            } catch (IllegalArgumentException ignored) { }
        }
        return null;
    }

    // ---------- perks ----------
    /**
     * Tiered perks I..V (24 default perks). Prices are config per
     * tier and are NEVER difficulty-scaled; perks cannot be sold, so
     * the whole table is a pure long-term coin sink (default total
     * 9,156,000). Legacy owners migrated to tier I in ShopStore and
     * tier III owners keep tier III: never re-charged, IV/V are the
     * next purchases. Left-click buys/upgrades, right-click toggles
     * an owned perk (shift-click is a toggle alias). Admin toggle:
     * enabled: false on the config entry (owned tiers kept, effect
     * off, buying/upgrading blocked); prices: is the exact charge.
     */

    /** Owned tier 0..5 (0 = not owned), regardless of toggle/admin. */
    public int perkTier(UUID uuid, String id) {
        ShopStore.State state = store.peekState(uuid);
        return state == null ? 0 : state.perkTier(id);
    }

    /**
     * Active tier for effects: owned, toggled on, admin-enabled, and
     * the perks feature on in the player's world. 0 = inactive.
     */
    public int activePerkTier(Player player, String id) {
        if (player == null || !featureOn("perks", player)) return 0;
        ShopCatalog.Perk perk = catalog.perk(id);
        if (perk == null || !perk.enabled) return 0;
        ShopStore.State state = store.state(player.getUniqueId());
        return state.perkOn(id) ? state.perkTier(id) : 0;
    }

    /** Active numeric value of a perk (percent, heal, radius...). */
    public double activePerkValue(Player player, String id) {
        int tier = activePerkTier(player, id);
        if (tier <= 0) return 0.0;
        return catalog.perk(id).valueForTier(tier);
    }

    public double xpBoostPercent(Player player) {
        return activePerkValue(player, "xp_boost");
    }

    public double coinBoostPercent(Player player) {
        return player == null ? 0.0 : activePerkValue(player, "coin_boost");
    }

    /**
     * Coin Boost percent by UUID for offline payouts (boss pool):
     * same gates as the online read - perks feature on, perk
     * admin-enabled, owned and toggled on - with the payout
     * world standing in for the player's world. Exact, never a
     * hardcoded tier table.
     */
    public double coinBoostPercent(java.util.UUID uuid, String worldName) {
        if (uuid == null || !settings.feature("perks")) return 0.0;
        if (worldName != null
                && settings.worldBlocked("perks", worldName)) return 0.0;
        ShopCatalog.Perk perk = catalog.perk("coin_boost");
        if (perk == null || !perk.enabled) return 0.0;
        ShopStore.State state = store.peekState(uuid);
        if (state == null || !state.perkOn("coin_boost")) return 0.0;
        return perk.valueForTier(state.perkTier("coin_boost"));
    }

    /** Shop Discount perk percent (total discount cap 20%). */
    public double shopDiscountPercent(Player player) {
        return activePerkValue(player, "shop_discount");
    }

    /** Total buy discount: level + perk, hard cap 20% (audit bound). */
    public double totalDiscountPercent(Player player) {
        return Math.min(20.0, api().level()
                .getDiscountPercent(player.getUniqueId())
                + shopDiscountPercent(player));
    }

    /** Exact remaining cost for a player to max every enabled perk. */
    public long perksRemainingCost(Player player) {
        ShopStore.State state = store.state(player.getUniqueId());
        long sum = 0L;
        for (ShopCatalog.Perk perk : catalog.perks) {
            if (!perk.enabled) continue;
            sum += PerkMath.remainingCostScaled(
                    perk.prices, state.perkTier(perk.id),
                    ShopDifficulty.shopPrice());
        }
        return sum;
    }

    /** GUI click entry: left buys, right toggles (PerkMath policy). */
    public void clickPerk(Player player, ShopCatalog.Perk perk,
                          boolean rightClick) {
        if (perk == null || !gate(player, "perks")) return;
        if (!actionGuard(player)) return;
        ShopStore.State state = store.state(player.getUniqueId());
        int tier = state.perkTier(perk.id);
        PerkMath.ClickAction action =
                PerkMath.clickAction(tier, perk.maxTier(), rightClick);
        if (action == PerkMath.ClickAction.TOGGLE) {
            togglePerk(player, perk);
        } else if (action == PerkMath.ClickAction.BUY) {
            buyPerkTier(player, perk, tier);
        }
    }

    private void buyPerkTier(Player player, ShopCatalog.Perk perk, int tier) {
        if (!perk.enabled) {
            send(player, "perk-disabled",
                    "name", ShopText.color(perk.name),
                    "item", ShopText.strip(ShopText.color(perk.name)),
                    "tier", PerkMath.roman(Math.max(1, tier)),
                    "price", "0", "amount", "1");
            playSound(player, "error");
            return;
        }
        long price = PerkMath.scaledPrice(perk.nextPrice(tier),
                ShopDifficulty.shopPrice());
        if (price < 0) {
            send(player, "perk-maxed",
                    "name", ShopText.color(perk.name),
                    "item", ShopText.strip(ShopText.color(perk.name)),
                    "tier", PerkMath.roman(tier),
                    "price", "0", "amount", "1");
            return;
        }
        if (!ShopValidate.validPrice(price)) return;
        // Perk prices scale by difficulty shopPrice (like every
        // coin cost), no level discount: scaled price is exact.
        if (!charge(player, price, "perk:" + perk.id + ":" + (tier + 1))) {
            return;
        }
        ShopStore.State state = store.state(player.getUniqueId());
        state.perkTiers.put(perk.id, Integer.valueOf(tier + 1));
        state.perksOff.remove(perk.id); // buying turns it on
        if (!store.saveStateSync(player.getUniqueId())) {
            plugin.getLogger().warning("Perk save unconfirmed for "
                    + player.getName() + " (" + perk.id + " tier "
                    + (tier + 1) + "); kept in memory.");
        }
        applyPerks(player);
        send(player, tier == 0 ? "perk-bought" : "perk-upgraded",
                "name", ShopText.color(perk.name),
                "item", ShopText.strip(ShopText.color(perk.name)),
                "tier", PerkMath.roman(tier + 1),
                "price", CoinMath.format(price), "amount", "1");
        playSound(player, "perk");
        Bukkit.getPluginManager().callEvent(new PerkChangeEvent(
                player.getUniqueId(), perk.id, tier + 1, true));
    }

    /** Toggle an owned perk on/off for this player. Persisted. */
    public void togglePerk(Player player, ShopCatalog.Perk perk) {
        ShopStore.State state = store.state(player.getUniqueId());
        int tier = state.perkTier(perk.id);
        if (tier <= 0) {
            send(player, "perk-not-owned",
                    "name", ShopText.color(perk.name),
                    "item", ShopText.strip(ShopText.color(perk.name)),
                    "tier", "-", "price", "0", "amount", "1");
            return;
        }
        boolean nowOn;
        if (state.perksOff.contains(perk.id)) {
            state.perksOff.remove(perk.id);
            nowOn = true;
        } else {
            state.perksOff.add(perk.id);
            nowOn = false;
        }
        store.saveStateSync(player.getUniqueId());
        applyPerks(player);
        send(player, nowOn ? "perk-toggled-on" : "perk-toggled-off",
                "name", ShopText.color(perk.name),
                "item", ShopText.strip(ShopText.color(perk.name)),
                "tier", PerkMath.roman(tier), "price", "0", "amount", "1");
        playSound(player, "click");
        Bukkit.getPluginManager().callEvent(new PerkChangeEvent(
                player.getUniqueId(), perk.id, tier, nowOn));
    }

    /**
     * (Re)apply potion perk effects. Called on join, respawn, buy,
     * toggle, reload and the 60s timer. Same effect from several
     * perks merges at the highest amplifier (hard cap level V,
     * per-token amplifiers in the effects list included);
     * a stronger temporary effect (golden apple, beacon) is never
     * downgraded. The legacy magnet PDC key is pinned to 0:
     * Magnet is skill-only (LotusSkills), no perk adds radius.
     */
    public void applyPerks(Player player) {
        if (!featureOn("perks", player)) { removePerkEffects(player); return; }
        ShopStore.State state = store.state(player.getUniqueId());
        // Dedupe by canonical effect name first (JUMP = JUMP_BOOST
        // etc.): highest amplifier only per effect, so a custom
        // duplicate can never stack two copies of one effect.
        // (Swift is a move-speed %, not Speed; Leap owns Jump.)
        Map<String, Integer> wantedByName =
                new HashMap<String, Integer>();
        for (Map.Entry<String, Integer> e : state.perkTiers.entrySet()) {
            int tier = PerkMath.clampTier(e.getValue().intValue());
            if (tier <= 0 || state.perksOff.contains(e.getKey())) continue;
            ShopCatalog.Perk perk = catalog.perk(e.getKey());
            if (perk == null || !perk.enabled) continue;
            PerkMath.mergeEffectAmplifiers(wantedByName,
                    perk.effectForTier(tier),
                    perk.amplifierForTier(tier), settings.perkMaxAmplifier);
        }
        Map<PotionEffectType, Integer> wanted =
                new HashMap<PotionEffectType, Integer>();
        for (Map.Entry<String, Integer> e : wantedByName.entrySet()) {
            PotionEffectType type = effectType(
                    PerkMath.effectNameAliases(e.getKey()));
            if (type == null) continue;
            Integer prev = wanted.get(type);
            if (prev == null || e.getValue().intValue() > prev.intValue()) {
                wanted.put(type, e.getValue());
            }
        }
        int duration = 20 * settings.perkEffectSeconds;
        // Refresh only when expiring: the 60s timer used to re-add
        // every perk effect (90s duration) because the remaining
        // duration is always below the full duration - ~15 effect
        // packets per player per minute for no change. Same
        // amplifier with >half the duration left needs no packet;
        // the next 60s pass refreshes before expiry.
        int refreshBelow = Math.max(100, duration / 2);
        for (Map.Entry<PotionEffectType, Integer> e : wanted.entrySet()) {
            PotionEffect current = player.getPotionEffect(e.getKey());
            if (current != null
                    && (current.getAmplifier() > e.getValue().intValue()
                        || (current.getAmplifier() == e.getValue().intValue()
                            && current.getDuration() > refreshBelow))) {
                continue; // stronger effect, or ours not expiring yet
            }
            player.addPotionEffect(new PotionEffect(e.getKey(), duration,
                    e.getValue().intValue(), true, false, true), true);
        }
        Map<PotionEffectType, Integer> applied =
                appliedEffects.get(player.getUniqueId());
        if (applied != null) {
            for (Map.Entry<PotionEffectType, Integer> e
                    : applied.entrySet()) {
                if (!wanted.containsKey(e.getKey())) {
                    PotionEffect current = player.getPotionEffect(e.getKey());
                    // Only strip our own effect: amplifier at/below
                    // ours AND duration inside our refresh window.
                    // A stronger or longer potion/beacon effect stays.
                    if (current != null
                            && current.getAmplifier() <= e.getValue().intValue()
                            && current.getDuration() <= duration + 60) {
                        player.removePotionEffect(e.getKey());
                    }
                }
            }
        }
        appliedEffects.put(player.getUniqueId(), wanted);
        applyUniquePerks(player);
        player.getPersistentDataContainer().set(MAGNET_BONUS_KEY,
                PersistentDataType.INTEGER, Integer.valueOf(0));
    }

    /**
     * Unique-mechanic perks (no potion): Armor absorption
     * hearts, Regeneration hearts/minute, Swift move-speed %.
     * Each mechanic has exactly one perk owner (EFFECT-MATRIX).
     */
    private void applyUniquePerks(Player player) {
        double hearts = activePerkValue(player, "armor");
        double grant = hearts * 2.0;
        Double prev = armorAbsorption.get(player.getUniqueId());
        if (grant > 0) {
            // Refresh guard: consumed hearts refill at most once
            // per interval, however applyPerks was triggered
            // (toggle, buy, join, reload, timer). A tier upgrade
            // inside the interval adds only its increase.
            long now = System.currentTimeMillis();
            Long last = lastArmorGrant.get(player.getUniqueId());
            boolean ready = PerkMath.armorRefreshReady(
                    last == null ? 0L : last.longValue(), now);
            // prev == null inside the interval means the grant was
            // toggled off / removed / quit since the last refill:
            // that is not a tier upgrade, so previousGrant = grant
            // (no increase, no refill).
            double previousGrant = prev != null
                    ? prev.doubleValue() : (ready ? 0.0 : grant);
            double target = PerkMath.armorAbsorptionTarget(
                    player.getAbsorptionAmount(), grant,
                    previousGrant, ready);
            if (target > player.getAbsorptionAmount()) {
                player.setAbsorptionAmount(target);
            }
            if (ready) {
                lastArmorGrant.put(player.getUniqueId(),
                        Long.valueOf(now));
            }
            armorAbsorption.put(player.getUniqueId(),
                    Double.valueOf(grant));
        } else if (prev != null) {
            if (player.getAbsorptionAmount() <= prev.doubleValue()) {
                player.setAbsorptionAmount(0.0);
            }
            armorAbsorption.remove(player.getUniqueId());
        }
        double regenHearts = activePerkValue(player, "regeneration");
        if (regenHearts > 0 && !player.isDead()
                && player.getHealth() > 0) {
            long now = System.currentTimeMillis();
            Long last = lastRegenHeal.get(player.getUniqueId());
            if (last == null || now - last.longValue() >= 55000L) {
                lastRegenHeal.put(player.getUniqueId(),
                        Long.valueOf(now));
                AttributeInstance attr = maxHealthAttribute(player);
                double max = attr == null ? 20.0 : attr.getValue();
                player.setHealth(Math.min(max,
                        player.getHealth() + regenHearts * 2.0));
            }
        }
        applySwift(player, activePerkValue(player, "swift"));
    }

    private void applySwift(Player player, double percent) {
        AttributeInstance inst = null;
        for (String name : new String[]{"GENERIC_MOVEMENT_SPEED",
                "MOVEMENT_SPEED"}) {
            try {
                inst = player.getAttribute(Attribute.valueOf(name));
                if (inst != null) break;
            } catch (IllegalArgumentException ignored) { }
        }
        if (inst == null) return;
        // No churn: applyPerks runs every 60s; removing + re-adding
        // an identical modifier sends an attribute packet and can
        // visibly reset move speed for a tick. Keep it if exact.
        for (AttributeModifier mod : inst.getModifiers()) {
            if (SWIFT_MODIFIER.equals(mod.getUniqueId())
                    && percent > 0
                    && Math.abs(mod.getAmount() - percent / 100.0)
                            < 1e-9) {
                return;
            }
        }
        for (AttributeModifier mod
                : new ArrayList<AttributeModifier>(inst.getModifiers())) {
            if (SWIFT_MODIFIER.equals(mod.getUniqueId())) {
                inst.removeModifier(mod);
            }
        }
        if (percent > 0) {
            inst.addModifier(new AttributeModifier(SWIFT_MODIFIER,
                    "lotus_swift", percent / 100.0,
                    AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
    }

    /**
     * 1-tick Swim Soul push, smoothed (2026-12-31): the old 10-tick
     * burst multiplied velocity +1..5% twice a second; each
     * setVelocity is a server correction packet, so at ~100ms ping
     * swimming surged/rubber-banded (worse stacked with Depth
     * Strider+). Per tick the 10th root compounds to the exact
     * same +1..5% per 0.5s (tier V: +0.489%/tick). Water only.
     */
    public void swimTick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead() || !player.isInWater()
                    || player.getGameMode() == GameMode.SPECTATOR) {
                continue;
            }
            double swim = activePerkValue(player, "swim_soul");
            if (swim <= 0) continue;
            org.bukkit.util.Vector vel = player.getVelocity();
            if (vel.lengthSquared() > 0.0001) {
                player.setVelocity(vel.multiply(
                        PerkMath.swimVelocityFactorPerTick(swim)));
            }
        }
    }

    /**
     * 10-tick unique-mechanic tick: Night Eyes hostile glow radius.
     * Called from plugin. (Swim Soul moved to swimTick, 1 tick.)
     */
    public void perkTick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()) continue;
            double radius = activePerkValue(player, "night_eyes");
            if (radius > 0) {
                double px = player.getLocation().getX();
                double pz = player.getLocation().getZ();
                for (Entity near : player.getNearbyEntities(
                        radius, radius, radius)) {
                    if (near instanceof Monster) {
                        org.bukkit.Location at = near.getLocation();
                        double dx = at.getX() - px;
                        double dz = at.getZ() - pz;
                        if (dx * dx + dz * dz <= radius * radius
                                && !((Monster) near).isGlowing()) {
                            ((Monster) near).setGlowing(true);
                            nightGlow.add(near.getUniqueId());
                        }
                    }
                }
            }
        }
        // Unset glow we set once no Night Eyes player is in radius
        // (perk off, walked away, mob dead): never glow forever.
        java.util.Iterator<UUID> it = nightGlow.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Entity e = Bukkit.getEntity(id);
            if (e == null || e.isDead() || !(e instanceof Monster)) {
                it.remove();
                continue;
            }
            boolean wanted = false;
            for (Player player : Bukkit.getOnlinePlayers()) {
                double radius = activePerkValue(player, "night_eyes");
                if (radius <= 0 || player.isDead()
                        || !player.getWorld().equals(e.getWorld())) {
                    continue;
                }
                double dx = e.getLocation().getX()
                        - player.getLocation().getX();
                double dz = e.getLocation().getZ()
                        - player.getLocation().getZ();
                if (dx * dx + dz * dz <= radius * radius) {
                    wanted = true;
                    break;
                }
            }
            if (!wanted) {
                ((Monster) e).setGlowing(false);
                it.remove();
            }
        }
    }

    /** Fire Resistance perk: chance mob meat drops cooked. */
    public void cookDrops(Player killer,
                          java.util.List<ItemStack> drops) {
        double chance = activePerkValue(killer, "fire_resistance");
        if (chance <= 0 || drops == null) return;
        for (ItemStack drop : drops) {
            if (drop == null) continue;
            Material cooked = cookedOf(drop.getType());
            if (cooked != null
                    && random.nextDouble() * 100.0 < chance) {
                drop.setType(cooked);
            }
        }
    }

    private static Material cookedOf(Material raw) {
        switch (raw) {
            case BEEF: return Material.COOKED_BEEF;
            case PORKCHOP: return Material.COOKED_PORKCHOP;
            case CHICKEN: return Material.COOKED_CHICKEN;
            case MUTTON: return Material.COOKED_MUTTON;
            case RABBIT: return Material.COOKED_RABBIT;
            case COD: return Material.COOKED_COD;
            case SALMON: return Material.COOKED_SALMON;
            case POTATO: return Material.BAKED_POTATO;
            case KELP: return Material.DRIED_KELP;
            default: return null;
        }
    }

    public void removePerkEffects(Player player) {
        Map<PotionEffectType, Integer> applied =
                appliedEffects.remove(player.getUniqueId());
        if (applied != null) {
            for (Map.Entry<PotionEffectType, Integer> e
                    : applied.entrySet()) {
                PotionEffect current = player.getPotionEffect(e.getKey());
                if (current != null
                        && current.getAmplifier() <= e.getValue().intValue()
                        && current.getDuration()
                                <= 20 * settings.perkEffectSeconds + 60) {
                    player.removePotionEffect(e.getKey());
                }
            }
        }
        applySwift(player, 0.0);
        Double prev = armorAbsorption.remove(player.getUniqueId());
        if (prev != null
                && player.getAbsorptionAmount() <= prev.doubleValue()) {
            player.setAbsorptionAmount(0.0);
        }
        player.getPersistentDataContainer().set(MAGNET_BONUS_KEY,
                PersistentDataType.INTEGER, Integer.valueOf(0));
    }

    private PotionEffectType effectType(String names) {
        for (String name : names.split(",")) {
            PotionEffectType type = PotionEffectType.getByName(name.trim());
            if (type != null) return type;
        }
        return null;
    }

    public void vampireKill(Player killer) {
        int tier = activePerkTier(killer, "vampire");
        if (tier <= 0) return;
        double heal = catalog.perk("vampire").valueForTier(tier);
        if (heal <= 0 || killer.isDead() || killer.getHealth() <= 0) return;
        AttributeInstance attr = maxHealthAttribute(killer);
        double max = attr == null ? 20.0 : attr.getValue();
        killer.setHealth(Math.min(max, killer.getHealth() + heal));
    }

    // ---------- perk event effects (called from ShopListeners) ----------
    /**
     * XP Boost: +% vanilla XP, hard cap +80% (PerkMath). Runs at NORMAL priority
     * so the LotusSkills Enchanting buff (HIGH) stacks on top
     * multiplicatively, exactly as its own config describes.
     */
    public void onExpChange(PlayerExpChangeEvent event) {
        if (event.getAmount() <= 0) return;
        // Lotus XP bottles pay exact points; never boosted.
        if (xpBottleDrinkers.contains(event.getPlayer().getUniqueId())) {
            return;
        }
        // Exact XP grant (LotusEnchants remove refund): never
        // boosted. Key literal shared with LotusEnchants (no
        // shared jar); set only around its synchronous giveExp.
        if (event.getPlayer().hasMetadata("lotus_xp_exact_grant")) {
            return;
        }
        double pct = xpBoostPercent(event.getPlayer());
        if (pct <= 0) return;
        // Probabilistic rounding so small orbs keep the exact
        // expected percent (3 XP at +50% averages 4.5, not 4).
        double exact = event.getAmount() * pct / 100.0;
        long bonus = (long) Math.floor(exact);
        if (random.nextDouble() < exact - bonus) bonus++;
        long boosted = event.getAmount() + bonus;
        event.setAmount(PerkMath.cappedXpGain(boosted));
    }

    /**
     * Dodge, fall cap, Antidote, flat Resistance, Second Wind - in
     * that order, at HIGHEST priority so Second Wind sees the final
     * damage and the fall cap runs after every other reduction.
     *
     * SHARED FALL CAP (coordinate with LotusSkills Building and
     * LotusEnchants Feather Falling+): total fall reduction from
     * every source in this event - Fall Guard, flat Resistance,
     * Resistance potion, vanilla Feather Falling/armor modifiers,
     * Building buff (HIGH), Feather Falling+ (must run at HIGH or
     * below) - caps at 75% of the event's original BASE damage.
     * This handler enforces the floor: pre-absorption fall damage
     * is raised back to 25% of original BASE when stacking pushed
     * it lower. Never fall immunity. A module running without
     * LotusShop must enforce the same floor itself. Landing
     * mechanics that change BASE before the event (water, hay
     * bale, Slow Falling) are vanilla and outside this cap.
     *
     * Non-fall: total Lotus reduction (perks here + Protection+ /
     * Last Stand in LotusEnchants at HIGH) caps at
     * perks.damage-reduction-cap-percent (default 75, hard max 75)
     * of the pre-Lotus damage captured at LOWEST; this handler
     * raises pre-absorption damage back to that floor, and the
     * Enchants MONITOR guard enforces the same floor without
     * LotusShop. Poison/Wither are exempt (Antidote owns them);
     * void/suicide/starvation/magic are never reduced. Modifiers
     * except ABSORPTION scale proportionally; the absorption
     * modifier is re-derived after every change so hearts soak
     * exactly min(hearts, pre-absorption damage). Void, suicide
     * and starvation cannot be Second-Winded or Dodged.
     */
    /** Capture pre-Lotus pre-absorption damage at LOWEST. */
    public void captureDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (damageOriginal.size() > 512) damageOriginal.clear();
        damageOriginal.put(event,
                Double.valueOf(preAbsorption(event)));
    }

    /** Drop a capture (MONITOR cleanup for cancelled events). */
    public void forgetDamageCapture(EntityDamageEvent event) {
        damageOriginal.remove(event);
    }

    private static double absorptionModifier(EntityDamageEvent event) {
        return event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)
                ? event.getDamage(
                        EntityDamageEvent.DamageModifier.ABSORPTION)
                : 0.0;
    }

    private static double preAbsorption(EntityDamageEvent event) {
        return event.getFinalDamage() - absorptionModifier(event);
    }

    private static void adjustAbsorption(EntityDamageEvent event,
                                         Player player) {
        if (!event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)) return;
        double pre = Math.max(0.0, preAbsorption(event));
        event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION,
                -Math.min(Math.max(0.0,
                        player.getAbsorptionAmount()), pre));
    }

    private static boolean damageCapExempt(
            EntityDamageEvent.DamageCause cause) {
        return cause == EntityDamageEvent.DamageCause.VOID
                || cause == EntityDamageEvent.DamageCause.SUICIDE
                || cause == EntityDamageEvent.DamageCause.STARVATION
                || cause == EntityDamageEvent.DamageCause.MAGIC
                || cause == EntityDamageEvent.DamageCause.POISON
                || cause == EntityDamageEvent.DamageCause.WITHER;
    }

    public void onPlayerDamage(EntityDamageEvent event) {
        Double captured = damageOriginal.remove(event);
        if (!(event.getEntity() instanceof Player)) return;
        Player player = (Player) event.getEntity();
        if (player.isDead()) return;
        EntityDamageEvent.DamageCause cause = event.getCause();
        boolean fall = cause == EntityDamageEvent.DamageCause.FALL;
        // Fall events at 0 final damage still need the cap floor
        // (stacked immunity is exactly what it removes).
        if (event.getFinalDamage() <= 0 && !fall) return;
        if (event instanceof EntityDamageByEntityEvent) {
            Entity damager = ((EntityDamageByEntityEvent) event)
                    .getDamager();
            boolean mobDamage = !(damager instanceof Player);
            if (damager instanceof org.bukkit.entity.Projectile) {
                ProjectileSource shooter = ((org.bukkit.entity.Projectile)
                        damager).getShooter();
                mobDamage = !(shooter instanceof Player);
            }
            double dodge = mobDamage
                    ? activePerkValue(player, "dodge") : 0.0;
            if (dodge > 0 && random.nextDouble() * 100.0 < dodge) {
                event.setCancelled(true);
                return;
            }
        }
        if (fall) {
            double perkReduction = PerkMath.combinedFallReduction(
                    activePerkValue(player, "fall_guard"),
                    activePerkValue(player, "resistance"));
            double originalBase = event.getOriginalDamage(
                    EntityDamageEvent.DamageModifier.BASE);
            double preAbsorption = preAbsorption(event);
            double target = PerkMath.cappedFallTarget(
                    originalBase, preAbsorption, perkReduction);
            if (target != preAbsorption) {
                event.setDamage(EntityDamageEvent.DamageModifier.BASE,
                        event.getDamage(
                                EntityDamageEvent.DamageModifier.BASE)
                                + (target - preAbsorption));
                adjustAbsorption(event, player);
            }
        }
        double reduction = 0.0;
        boolean exempt = damageCapExempt(cause);
        if (!fall && (cause == EntityDamageEvent.DamageCause.POISON
                || cause == EntityDamageEvent.DamageCause.WITHER)) {
            reduction = activePerkValue(player, "antidote");
        } else if (!fall && !exempt) {
            double water = player.isInWater()
                    ? activePerkValue(player, "water_breathing") : 0.0;
            reduction = PerkMath.combinedDamageReduction(
                    settings.damageReductionCapPercent, water,
                    activePerkValue(player, "resistance"));
        }
        if (reduction > 0) {
            double factor = 1.0 - Math.min(100.0, reduction) / 100.0;
            for (EntityDamageEvent.DamageModifier modifier
                    : EntityDamageEvent.DamageModifier.values()) {
                if (modifier
                        == EntityDamageEvent.DamageModifier.ABSORPTION) {
                    continue;
                }
                if (event.isApplicable(modifier)) {
                    event.setDamage(modifier,
                            event.getDamage(modifier) * factor);
                }
            }
            adjustAbsorption(event, player);
            if (event.getFinalDamage() <= 0
                    && preAbsorption(event) <= 0) {
                // Antidote tier V immunity (exempt causes only;
                // capped causes keep at least the floor below).
                event.setCancelled(true);
                return;
            }
        }
        if (!fall && !exempt && captured != null) {
            // Total Lotus cap: Enchants (HIGH) + perks (here) may
            // not cut pre-absorption damage below the floor.
            double floor = PerkMath.damageFloor(captured.doubleValue(),
                    settings.damageReductionCapPercent);
            double pre = preAbsorption(event);
            if (floor > 0 && pre > 0 && pre < floor) {
                double factor = floor / pre;
                for (EntityDamageEvent.DamageModifier modifier
                        : EntityDamageEvent.DamageModifier.values()) {
                    if (modifier
                            == EntityDamageEvent.DamageModifier.ABSORPTION) {
                        continue;
                    }
                    if (event.isApplicable(modifier)) {
                        event.setDamage(modifier,
                                event.getDamage(modifier) * factor);
                    }
                }
                adjustAbsorption(event, player);
            }
        }
        // Second Wind: lethal damage becomes survival at tier health.
        int tier = activePerkTier(player, "second_wind");
        if (tier <= 0) return;
        if (cause == EntityDamageEvent.DamageCause.VOID
                || cause == EntityDamageEvent.DamageCause.SUICIDE
                || cause == EntityDamageEvent.DamageCause.STARVATION) return;
        double health = player.getHealth() + player.getAbsorptionAmount();
        if (event.getFinalDamage() < health) return;
        ShopStore.State state = store.state(player.getUniqueId());
        long cooldown = settings.secondWindCooldownMinutes[
                Math.min(tier, PerkMath.MAX_TIER) - 1];
        long now = System.currentTimeMillis();
        if (!PerkMath.secondWindReady(state.secondWindLast, now, cooldown)) {
            return;
        }
        event.setCancelled(true);
        state.secondWindLast = now;
        store.saveStateSync(player.getUniqueId());
        AttributeInstance attr = maxHealthAttribute(player);
        double max = attr == null ? 20.0 : attr.getValue();
        double healPercent = catalog.perk("second_wind").valueForTier(tier);
        player.setHealth(Math.max(1.0,
                Math.min(max, max * healPercent / 100.0)));
        player.setFireTicks(0);
        player.setFallDistance(0.0f);
        PotionEffectType absorption = effectType("ABSORPTION");
        if (absorption != null) {
            player.addPotionEffect(new PotionEffect(absorption, 20 * 10,
                    1, true, false, true), true);
        }
        PotionEffectType resistance =
                effectType("DAMAGE_RESISTANCE,RESISTANCE");
        if (resistance != null) {
            player.addPotionEffect(new PotionEffect(resistance, 20 * 5,
                    1, true, false, true), true);
        }
        send(player, "perk-second-wind",
                "health", String.valueOf((long) healPercent),
                "minutes", String.valueOf(cooldown),
                "tier", PerkMath.roman(tier),
                "name", ShopText.color(catalog.perk("second_wind").name),
                "item", "Second Wind", "price", "0", "amount", "1");
        playSound(player, "perk");
    }

    /**
     * Keeper: keep a percent of total XP on death. Tier III+ keeps
     * the level outright; I/II set the respawn level/progress from
     * the kept total and scale the dropped orbs down by the same
     * percent, so kept + recoverable orbs can never exceed the
     * original XP. Tier IV also keeps the hotbar (each kept stack
     * is removed from the drops first, so nothing duplicates);
     * tier V keeps the whole inventory.
     */
    public void onPlayerDeathKeeper(PlayerDeathEvent event) {
        Player player = event.getEntity();
        int tier = activePerkTier(player, "keeper");
        if (tier <= 0) return;
        double percent = catalog.perk("keeper").valueForTier(tier);
        if (percent <= 0) return;
        if (tier >= 5) {
            event.setKeepInventory(true);
        } else if (tier == 4 && !event.getKeepInventory()) {
            List<ItemStack> drops = event.getDrops();
            for (int slot = 0; slot <= 8; slot++) {
                keepHotbarStack(player, slot, drops, event);
            }
            keepHotbarStack(player, 40, drops, event); // offhand
        }
        if (event.getKeepLevel()) {
            // Another plugin/gamerule already keeps the level.
        } else if (percent >= 100.0) {
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        } else {
            long total = PerkMath.totalXpForLevel(player.getLevel())
                    + Math.round(player.getExp()
                            * PerkMath.xpToNextLevel(player.getLevel()));
            long kept = PerkMath.keptXp(total, percent);
            int newLevel = PerkMath.levelForTotalXp(kept);
            long intoLevel = kept - PerkMath.totalXpForLevel(newLevel);
            long toNext = PerkMath.xpToNextLevel(newLevel);
            event.setNewLevel(newLevel);
            // setNewExp is XP points into the new level, not progress.
            event.setNewExp((int) Math.min(Integer.MAX_VALUE, intoLevel));
            event.setNewTotalExp((int) Math.min(Integer.MAX_VALUE, kept));
            event.setDroppedExp((int) Math.floor(
                    event.getDroppedExp() * (1.0 - percent / 100.0)));
        }
        send(player, "perk-keeper",
                "percent", String.valueOf((long) percent),
                "tier", PerkMath.roman(tier),
                "name", ShopText.color(catalog.perk("keeper").name),
                "item", "Keeper", "price", "0", "amount", "1");
    }

    /** Move one hotbar stack from drops to items-to-keep, no dupe. */
    private void keepHotbarStack(Player player, int slot,
                                 List<ItemStack> drops,
                                 PlayerDeathEvent event) {
        ItemStack held = player.getInventory().getItem(slot);
        if (held == null || held.getType() == Material.AIR) return;
        for (int i = 0; i < drops.size(); i++) {
            ItemStack drop = drops.get(i);
            if (drop != null && drop.isSimilar(held)
                    && drop.getAmount() == held.getAmount()) {
                drops.remove(i);
                event.getItemsToKeep().add(drop);
                return;
            }
        }
    }

    /**
     * Might: +% damage dealt to mobs (never players), hard cap
     * +10%. Runs at HIGH from ShopListeners. Modifiers scale
     * proportionally so final damage grows by exactly the percent.
     */
    public void onPlayerDealDamage(EntityDamageByEntityEvent event) {
        if (event.getEntity() instanceof Player) return;
        Player player = null;
        if (event.getDamager() instanceof Player) {
            player = (Player) event.getDamager();
        } else if (event.getDamager()
                instanceof org.bukkit.entity.Projectile) {
            ProjectileSource shooter = ((org.bukkit.entity.Projectile)
                    event.getDamager()).getShooter();
            if (shooter instanceof Player) player = (Player) shooter;
        }
        if (player == null) return;
        double pct = activePerkValue(player, "might");
        if (pct <= 0 || event.getFinalDamage() <= 0) return;
        double factor = PerkMath.boostedDamage(1.0, pct);
        for (EntityDamageEvent.DamageModifier modifier
                : EntityDamageEvent.DamageModifier.values()) {
            if (event.isApplicable(modifier)) {
                event.setDamage(modifier,
                        event.getDamage(modifier) * factor);
            }
        }
    }

    /** Endurance: chance a lost hunger point is not lost. */
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        Player player = (Player) event.getEntity();
        if (event.getFoodLevel() >= player.getFoodLevel()) return;
        double pct = activePerkValue(player, "endurance");
        if (pct > 0 && random.nextDouble() * 100.0 < pct) {
            event.setCancelled(true);
        }
    }

    /**
     * Durability protection, disjoint scopes (EFFECT-MATRIX):
     * Elytra Guard owns elytra, Durability Soul owns every other
     * gear item. Exactly one roll per item-damage event, never
     * both on an elytra.
     */
    public void onItemDamage(PlayerItemDamageEvent event) {
        Player player = event.getPlayer();
        boolean elytra = event.getItem().getType() == Material.ELYTRA;
        double pct = activePerkValue(player,
                elytra ? "elytra_guard" : "durability_soul");
        if (pct > 0 && random.nextDouble() * 100.0 < pct) {
            event.setCancelled(true);
        }
    }

    // ---------- backpack unlock ----------
    public int nextBackpackSlots(Player player) {
        int current = store.state(player.getUniqueId()).backpackSlots;
        return ShopMath.nextBackpackSlots(current, settings.backpackUnlocks.keySet());
    }

    /**
     * Difficulty-scaled price for a tier (base x shopPrice), or
     * null when that tier is not unlockable. GUI + charge share
     * this, so lore always shows the exact charge.
     */
    public Long backpackPrice(int slots) {
        Long base = settings.backpackUnlocks.get(Integer.valueOf(slots));
        if (base == null) return null;
        return Long.valueOf(PerkMath.scaledPrice(base.longValue(),
                ShopDifficulty.shopPrice()));
    }

    /**
     * Charge + grow the backpack. Caller saves open contents first and
     * reopens. Returns the new size, or -1 when nothing changed.
     */
    public int unlockBackpack(Player player) {
        if (!gate(player, "backpack")) return -1;
        if (!actionGuard(player)) return -1;
        ShopStore.State state = store.state(player.getUniqueId());
        int next = ShopMath.nextBackpackSlots(
                state.backpackSlots, settings.backpackUnlocks.keySet());
        if (next == -1) {
            send(player, "backpack-max",
                    "slots", String.valueOf(state.backpackSlots),
                    "amount", String.valueOf(state.backpackSlots),
                    "item", "Backpack", "price", "0");
            return -1;
        }
        Long price = backpackPrice(next);
        if (price == null) { send(player, "backpack-no-price"); return -1; }
        if (!charge(player, price.longValue(), "backpack-unlock:" + next)) {
            return -1;
        }
        state.backpackSlots = next;
        if (!store.saveStateSync(player.getUniqueId())) {
            plugin.getLogger().warning("Backpack unlock save unconfirmed for "
                    + player.getName() + "; kept in memory.");
        }
        send(player, "backpack-unlocked", "slots", String.valueOf(next),
                "amount", String.valueOf(next), "item", "Backpack",
                "price", CoinMath.format(price.longValue()));
        playSound(player, "buy");
        return next;
    }


    /**
     * Leap rework migration: owned Leap IV/V clamps to III with
     * an exact refund of the removed tiers (default law IV
     * 48,000 / IV+V 144,000, or the old config's IV/V prices).
     * Clamp persists BEFORE credit, so relog/restart can never
     * double-refund; a full purse defers the whole migration
     * (Jump effect is hard-capped at III meanwhile).
     */
    private void migrateLeap(Player player) {
        ShopStore.State state = store.state(player.getUniqueId());
        int owned = state.perkTier("leap");
        if (owned <= PerkMath.LEAP_MAX_TIER) return;
        ShopCatalog.Perk leap = catalog.perk("leap");
        long refund = 0L;
        if (leap != null && leap.removedTierPrices.length > 0) {
            for (int t = PerkMath.LEAP_MAX_TIER + 1;
                    t <= owned
                            && t <= leap.removedTierPrices.length;
                    t++) {
                refund += leap.removedTierPrices[t - 1];
            }
        }
        if (refund <= 0) {
            refund = PerkMath.leapRefund(owned, 3000L);
        }
        if (refund > 0 && purseCannotFit(player, refund)) return;
        state.perkTiers.put("leap",
                Integer.valueOf(PerkMath.LEAP_MAX_TIER));
        if (!store.saveStateSync(player.getUniqueId())) {
            state.perkTiers.put("leap", Integer.valueOf(owned));
            plugin.getLogger().warning("Leap migration save "
                    + "unconfirmed for " + player.getName()
                    + "; refund deferred to next join.");
            return;
        }
        if (refund > 0) {
            CoinMath.Result r = api().economy().addCoinsSync(
                    player.getUniqueId(), refund, "leap-refund");
            if (r != CoinMath.Result.OK) {
                plugin.getLogger().severe("Leap refund failed for "
                        + player.getName() + ": " + r
                        + " refund=" + refund);
                return;
            }
        }
        send(player, "leap-refund",
                "name", "Leap", "item", "Leap",
                "tier", PerkMath.roman(PerkMath.LEAP_MAX_TIER),
                "price", CoinMath.format(refund),
                "amount", CoinMath.format(refund),
                "total", CoinMath.format(refund));
    }

    // ---------- lifecycle ----------
    public void onJoin(Player player) {
        migrateLeap(player);
        applyPerks(player);
        returnSellJournal(player);
    }

    public void onQuit(Player player) {
        flushTradeAgg(player);
        removePerkEffects(player);
        lastAction.remove(player.getUniqueId());
        // mobWindow kept: relogging must not reset the money cap.
    }

    public void shutdown() {
        for (UUID uuid : tradeAgg.pendingPlayers()) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) flushTradeAgg(p);
            else {
                tradeAgg.drain(uuid);
                Integer task = tradeAggTask.remove(uuid);
                if (task != null) {
                    Bukkit.getScheduler().cancelTask(task.intValue());
                }
            }
        }
        damageOriginal.clear();
        lastAction.clear();
        appliedEffects.clear();
    }

    // ---------- placeholders ----------
    /** Placeholder value for a player, or null for unknown keys. */
    public String placeholderValue(UUID uuid, String key) {
        if (uuid == null) return null;
        ShopStore.State state = store.peekState(uuid);
        int slots = state == null ? settings.backpackStartSlots
                : state.backpackSlots;
        int next = ShopMath.nextBackpackSlots(
                slots, settings.backpackUnlocks.keySet());
        Long nextPrice = next == -1 ? null : backpackPrice(next);
        Player online = Bukkit.getPlayer(uuid);
        long[] window = mobWindow.get(uuid);
        long mobPaid = window == null ? 0L : window[1];

        Map<String, String> values = new HashMap<String, String>();
        values.put("backpack_slots", String.valueOf(slots));
        values.put("backpack_next_slots", String.valueOf(next));
        values.put("backpack_next_price",
                nextPrice == null ? "" : CoinMath.format(nextPrice.longValue()));
        values.put("perks_owned", String.valueOf(
                state == null ? 0 : state.perkTiers.size()));
        values.put("perks_owned_list", state == null ? ""
                : joinSorted(state.perkTiers.keySet()));
        int tiersOwned = 0;
        if (state != null) {
            for (Integer t : state.perkTiers.values()) {
                tiersOwned += PerkMath.clampTier(t.intValue());
            }
        }
        values.put("perks_tiers_owned", String.valueOf(tiersOwned));
        values.put("perks_total_sink",
                CoinMath.format(catalog.perksTotalSink()));
        Player perkPlayer = online;
        // Legacy placeholder, always 0: Magnet is skill-only.
        values.put("perks_magnet_bonus", "0");
        values.put("perks_xp_boost_percent", trimNumber(
                perkPlayer == null ? 0 : xpBoostPercent(perkPlayer)));
        values.put("perks_coin_boost_percent", trimNumber(
                perkPlayer == null ? 0 : coinBoostPercent(perkPlayer)));
        long secondWindLeft = 0L;
        if (state != null && state.perkTier("second_wind") > 0) {
            int tier = state.perkTier("second_wind");
            secondWindLeft = PerkMath.cooldownLeftMs(state.secondWindLast,
                    System.currentTimeMillis(),
                    settings.secondWindCooldownMinutes[
                            Math.min(tier, PerkMath.MAX_TIER) - 1]) / 1000L;
        }
        values.put("perks_second_wind_cooldown_seconds",
                String.valueOf(secondWindLeft));
        // Dynamic per-perk keys: perk_<id>_tier, perk_<id>_active.
        for (ShopCatalog.Perk perk : catalog.perks) {
            values.put("perk_" + perk.id + "_tier", String.valueOf(
                    state == null ? 0 : state.perkTier(perk.id)));
            values.put("perk_" + perk.id + "_active", String.valueOf(
                    perkPlayer != null
                            && activePerkTier(perkPlayer, perk.id) > 0));
        }
        values.put("mob_money_cap", CoinMath.format(mobMoneyCap()));
        values.put("mob_money_paid", CoinMath.format(mobPaid));
        values.put("mob_money_remaining",
                CoinMath.format(Math.max(0L, mobMoneyCap() - mobPaid)));
        values.put("discount_percent", api() == null ? "0"
                : trimNumber(api().level().getDiscountPercent(uuid)));
        long balance = api() == null ? 0L : api().economy().getBalance(uuid);
        values.put("coins", CoinMath.format(balance));
        values.put("balance", CoinMath.format(balance));
        values.put("shop_categories", String.valueOf(catalog.categories.size()));
        values.put("sellable_items", String.valueOf(catalog.sellPrices.size()));
        return ShopPlaceholders.resolve(key, values);
    }

    private static String joinSorted(Set<String> set) {
        List<String> list = new ArrayList<String>(set);
        Collections.sort(list);
        StringBuilder sb = new StringBuilder();
        for (String s : list) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(s);
        }
        return sb.toString();
    }

    static String trimNumber(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v)
                : String.valueOf(Math.round(v * 10) / 10.0);
    }

    public static String pretty(String materialName) {
        if (materialName == null || materialName.isEmpty()) return "";
        String[] parts = materialName.toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String part : parts) {
            if (part.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(part.charAt(0)))
              .append(part.substring(1));
        }
        return sb.toString();
    }
}
