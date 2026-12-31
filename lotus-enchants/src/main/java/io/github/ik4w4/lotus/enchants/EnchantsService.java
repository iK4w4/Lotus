package io.github.ik4w4.lotus.enchants;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.enchants.api.event.EnchantApplyEvent;
import io.github.ik4w4.lotus.enchants.api.event.EnchantRemoveEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Buy / remove logic behind the GUI. Charge order is deliberate:
 * validate everything, fire the cancellable event, re-validate the
 * hand item, then charge Coins, then XP levels, then write the item.
 * A failure at any step leaves the player whole (Coins refunded if
 * the item write throws). No database: enchants live on items (PDC).
 */
public final class EnchantsService {
    private final LotusEnchantsPlugin plugin;
    private final EnchantItems items;
    private volatile EnchantsConfig cfg;
    private volatile EnchantsMessages msg;

    EnchantsService(LotusEnchantsPlugin plugin, EnchantItems items,
                    EnchantsConfig cfg, EnchantsMessages msg) {
        this.plugin = plugin;
        this.items = items;
        this.cfg = cfg;
        this.msg = msg;
    }

    public EnchantsConfig config() { return cfg; }
    public EnchantsMessages messages() { return msg; }
    EnchantItems items() { return items; }

    void applyReload(EnchantsConfig newCfg, EnchantsMessages newMsg) {
        cfg = newCfg;
        msg = newMsg;
    }

    /** Difficulty-scaled Coin price of buying {@code tier} today. */
    public long coinCost(EnchantDef def, int tier) {
        return EnchantsDifficulty.scaleCost(cfg.baseCoinCost(def, tier));
    }

    public int xpLevelCost(EnchantDef def, int tier) {
        return cfg.xpLevelCost(def, tier);
    }

    /** Partial Coin refund for removing a tier-{@code tier} enchant. */
    /** Total scaled Coins paid for tiers 1..tier (refund basis). */
    public long totalPaid(EnchantDef def, int tier) {
        return EnchantsDifficulty.scaleCost(EnchantMath.totalCoinCost(
                cfg.baseCoins.get(def.rarity), tier,
                cfg.costMultiplier(def)));
    }

    public long coinRefund(EnchantDef def, int tier) {
        long total = EnchantMath.totalCoinCost(
                cfg.baseCoins.get(def.rarity), tier, cfg.costMultiplier(def));
        long scaled = EnchantsDifficulty.scaleCost(total);
        return EnchantMath.refund(scaled, cfg.refundPercent);
    }

    /**
     * XP POINTS refunded on removal (never levels: refunding levels
     * at a high current level amplifies XP). Capped at the refund
     * percent of the minimum points the tier costs could have cost
     * - see EnchantMath.xpPointRefund.
     */
    public long xpPointRefund(EnchantDef def, int tier) {
        return EnchantMath.xpPointRefund(
                cfg.baseXpLevels.get(def.rarity), tier,
                cfg.refundPercent);
    }

    /**
     * Buy the next tier of {@code def} for the item in the player's
     * main hand. Messages the player on every outcome; true on success.
     * {@code expected} is the stack the GUI was opened for - if the
     * hand changed since, nothing is charged.
     */
    public boolean buy(Player p, EnchantDef def, ItemStack expected) {
        EnchantsConfig c = cfg;
        EnchantsMessages m = msg;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!sameItem(hand, expected)) {
            p.sendMessage(m.get("hand-changed"));
            return false;
        }
        if (hand.getAmount() != 1) {
            // One price must never enchant a whole stack.
            p.sendMessage(m.get("unstack-first"));
            return false;
        }
        if (!c.isEnabled(def)) {
            p.sendMessage(m.get("disabled-enchant", "enchant", def.display));
            return false;
        }
        if (!EnchantMath.appliesTo(def, hand.getType().name())) {
            p.sendMessage(m.get("hold-item"));
            return false;
        }
        Map<EnchantDef, Integer> have = items.read(hand);
        int current = have.containsKey(def) ? have.get(def).intValue() : 0;
        if (current >= def.maxTier) {
            p.sendMessage(m.get("max-tier", "enchant", def.display,
                    "roman", EnchantMath.roman(def.maxTier)));
            return false;
        }
        EnchantDef conflict = EnchantMath.conflictIn(have, def);
        if (conflict != null) {
            p.sendMessage(m.get("conflict", "enchant", def.display,
                    "other", conflict.display));
            return false;
        }
        if (current == 0 && EnchantMath.slotFull(have, def, c.maxPerItem)) {
            p.sendMessage(m.get("item-full", "max", c.maxPerItem));
            return false;
        }
        int next = current + 1;
        long coins = coinCost(def, next);
        int xp = xpLevelCost(def, next);
        long balance = LotusCoreApi.get().economy().getBalance(p.getUniqueId());
        if (balance < coins) {
            p.sendMessage(m.get("cant-afford-coins", "enchant", def.display,
                    "roman", EnchantMath.roman(next),
                    "coins", CoinMath.format(coins),
                    "balance", CoinMath.format(balance)));
            return false;
        }
        if (p.getLevel() < xp) {
            p.sendMessage(m.get("cant-afford-xp", "enchant", def.display,
                    "roman", EnchantMath.roman(next),
                    "xp", xp, "levels", p.getLevel()));
            return false;
        }
        EnchantApplyEvent event = new EnchantApplyEvent(p.getUniqueId(), def,
                current, next, coins, xp, hand);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        // Re-validate after the event: a listener may have moved items.
        hand = p.getInventory().getItemInMainHand();
        if (!sameItem(hand, expected) || hand.getAmount() != 1
                || items.tier(hand, def) != current
                || p.getLevel() < xp
                || LotusCoreApi.get().economy()
                        .getBalance(p.getUniqueId()) < coins) {
            // A listener may have moved items or drained the
            // purse/levels; charge nothing on a stale validation.
            p.sendMessage(m.get("hand-changed"));
            return false;
        }
        if (coins > 0) {
            CoinMath.Result r = LotusCoreApi.get().economy().removeCoins(
                    p.getUniqueId(), coins, "enchant:" + def.id + ":" + next);
            if (r != CoinMath.Result.OK) {
                p.sendMessage(m.get("cant-afford-coins",
                        "enchant", def.display,
                        "roman", EnchantMath.roman(next),
                        "coins", CoinMath.format(coins),
                        "balance", CoinMath.format(
                                LotusCoreApi.get().economy()
                                        .getBalance(p.getUniqueId()))));
                return false;
            }
        }
        int levelBefore = p.getLevel();
        try {
            if (xp > 0) {
                p.setLevel(EnchantMath.levelAfterXpCost(p.getLevel(), xp));
            }
            Map<EnchantDef, Integer> updated = items.read(hand);
            updated.put(def, next);
            items.write(hand, updated, m, c);
        } catch (RuntimeException e) {
            // Roll both charges back; the item was not (fully)
            // written. XP levels were deducted inside the try, so
            // restoring only Coins would still charge the player.
            p.setLevel(levelBefore);
            if (coins > 0) {
                CoinMath.Result refunded = LotusCoreApi.get().economy()
                        .addCoins(p.getUniqueId(), coins,
                                "enchant-refund:" + def.id);
                if (refunded != CoinMath.Result.OK) {
                    plugin.getLogger().severe("Enchant purchase coin "
                            + "rollback failed for " + p.getName()
                            + " (" + def.id + ", " + coins
                            + " Coins): " + refunded);
                }
            }
            plugin.getLogger().warning("Enchant purchase failed for "
                    + p.getName() + " (" + def.id + "): " + e);
            return false;
        }
        p.sendMessage(m.get("bought", "enchant", def.display,
                "roman", EnchantMath.roman(next),
                "coins", CoinMath.format(coins), "xp", xp,
                "balance", CoinMath.format(LotusCoreApi.get()
                        .economy().getBalance(p.getUniqueId()))));
        c.soundBuy.play(p);
        return true;
    }

    /**
     * Pay exactly {@code coins} or nothing: addCoins clamps at
     * max-balance and returns OK on a partial land, so compare the
     * balance and claw any partial amount back. True only when the
     * full amount landed.
     */
    private boolean payExact(Player p, long coins, String reason) {
        if (coins <= 0) return true;
        try {
            LotusCoreApi api = LotusCoreApi.get();
            if (api == null || api.economy() == null) return false;
            long before = api.economy().getBalance(p.getUniqueId());
            CoinMath.Result r = api.economy().addCoins(
                    p.getUniqueId(), coins, reason);
            long landed = Math.max(0L,
                    api.economy().getBalance(p.getUniqueId()) - before);
            if (r == CoinMath.Result.OK && landed >= coins) return true;
            if (landed > 0) {
                CoinMath.Result clawed = api.economy().removeCoins(
                        p.getUniqueId(), landed, reason + "-clawback");
                if (clawed != CoinMath.Result.OK) {
                    plugin.getLogger().severe("Partial enchant refund "
                            + "clawback failed for " + p.getName()
                            + " (" + landed + " Coins): " + clawed);
                }
            }
            return false;
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("Enchant refund for "
                    + p.getName() + " failed: " + e);
            return false;
        }
    }

    /**
     * Remove {@code def} (all tiers) from the hand item for the
     * configured partial refund. True on success.
     */
    public boolean remove(Player p, EnchantDef def, ItemStack expected) {
        EnchantsConfig c = cfg;
        EnchantsMessages m = msg;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!sameItem(hand, expected)) {
            p.sendMessage(m.get("hand-changed"));
            return false;
        }
        if (hand.getAmount() != 1) {
            // One refund must never strip a whole stack.
            p.sendMessage(m.get("unstack-first"));
            return false;
        }
        Map<EnchantDef, Integer> have = items.read(hand);
        Integer tier = have.get(def);
        if (tier == null) {
            p.sendMessage(m.get("not-applied", "enchant", def.display));
            return false;
        }
        long coins = coinRefund(def, tier.intValue());
        long xp = xpPointRefund(def, tier.intValue());
        EnchantRemoveEvent event = new EnchantRemoveEvent(p.getUniqueId(),
                def, tier.intValue(), coins, xp, hand);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        hand = p.getInventory().getItemInMainHand();
        if (!sameItem(hand, expected) || hand.getAmount() != 1
                || items.tier(hand, def) != tier.intValue()) {
            p.sendMessage(m.get("hand-changed"));
            return false;
        }
        // Pay the partial Coin refund BEFORE stripping: if the
        // economy refuses (max balance, cancelled), the enchant
        // stays on the item and nothing is lost - a paid enchant
        // never refunds 0 Coins by being stripped first.
        long paid = 0;
        if (coins > 0) {
            if (!payExact(p, coins, "enchant-remove:" + def.id)) {
                plugin.getLogger().warning("Enchant refund of " + coins
                        + " Coins to " + p.getName()
                        + " blocked; enchant kept.");
                p.sendMessage(m.get("remove-refund-blocked",
                        "enchant", def.display,
                        "coins", CoinMath.format(coins)));
                return false;
            }
            paid = coins;
        }
        try {
            Map<EnchantDef, Integer> updated = items.read(hand);
            updated.remove(def);
            items.write(hand, updated, m, c);
        } catch (RuntimeException e) {
            // Refund paid but strip failed: claw it back, or the
            // same enchant could be "removed" for a refund forever.
            if (paid > 0) {
                CoinMath.Result clawed = LotusCoreApi.get().economy()
                        .removeCoins(p.getUniqueId(), paid,
                                "enchant-remove-clawback:" + def.id);
                if (clawed != CoinMath.Result.OK) {
                    plugin.getLogger().severe("Enchant remove clawback "
                            + "failed for " + p.getName() + " ("
                            + def.id + ", " + paid + " Coins): "
                            + clawed);
                }
            }
            plugin.getLogger().warning("Enchant remove failed for "
                    + p.getName() + " (" + def.id + "): " + e);
            p.sendMessage(m.get("remove-refund-blocked",
                    "enchant", def.display,
                    "coins", CoinMath.format(coins)));
            return false;
        }
        // XP points, exact amount, whatever the current level is.
        // Guarded so no XP booster (Wisdom, LotusShop xp_boost,
        // LotusSkills Enchanting buff) boosts the refund past the
        // exact amount the GUI lore promised: giveExp fires
        // PlayerExpChangeEvent synchronously, and every booster
        // skips gains carrying this metadata.
        if (xp > 0) {
            p.setMetadata(EnchantsListeners.XP_EXACT_META,
                    new org.bukkit.metadata.FixedMetadataValue(
                            plugin, Boolean.TRUE));
            try {
                p.giveExp((int) Math.min(Integer.MAX_VALUE, xp));
            } finally {
                p.removeMetadata(EnchantsListeners.XP_EXACT_META,
                        plugin);
            }
        }
        p.sendMessage(m.get("removed", "enchant", def.display,
                "coins", CoinMath.format(paid),
                "xp", CoinMath.format(xp)));
        c.soundRemove.play(p);
        return true;
    }

    /**
     * Re-render stale item lore (legacy "✦ " lines, config strength
     * changes) on everything the player carries: storage, armor,
     * offhand. Books keep book lore. Returns items changed.
     */
    public int reloreCarried(Player p) {
        if (p == null || !p.isOnline()) return 0;
        int changed = 0;
        PlayerInventory inv = p.getInventory();
        for (ItemStack item : inv.getStorageContents()) {
            if (items.relore(item, msg, cfg)) changed++;
        }
        for (ItemStack item : inv.getArmorContents()) {
            if (items.relore(item, msg, cfg)) changed++;
        }
        if (items.relore(inv.getItemInOffHand(), msg, cfg)) changed++;
        return changed;
    }

    /** Re-render stale lore in an opened inventory (chest, ender). */
    public int reloreInventory(org.bukkit.inventory.Inventory inventory) {
        if (inventory == null) return 0;
        // Never relore a Lotus GUI: its display items (e.g. this
        // module's hand-item preview, which carries the real
        // enchant PDC) are renderings, not stored gear. Reloring
        // the preview overwrote its purse/count lore one tick
        // after the GUI opened.
        org.bukkit.inventory.InventoryHolder holder =
                inventory.getHolder();
        if (holder != null && holder.getClass().getName()
                .startsWith("io.github.ik4w4.lotus.")) {
            return 0;
        }
        int changed = 0;
        for (ItemStack item : inventory.getContents()) {
            if (items.relore(item, msg, cfg)) changed++;
        }
        return changed;
    }

    /** One scanned slot with a migration plan. */
    private static final class MigrationSlot {
        final ItemStack item;
        final int kind; // 0 storage, 1 armor, 2 offhand
        final int index;
        final boolean bookOnly; // book with nothing surviving: remove stack
        final EnchantMath.MigrationPlan plan;
        MigrationSlot(ItemStack item, int kind, int index, boolean bookOnly,
                      EnchantMath.MigrationPlan plan) {
            this.item = item; this.kind = kind;
            this.index = index; this.bookOnly = bookOnly;
            this.plan = plan;
        }
    }

    /**
     * Join migration: removed enchants (Telekinesis, Magnet, Bank)
     * strip with a full summed-tier Coin refund, Wisdom/Combo tiers
     * above the new ultimate max III clamp with the excess refunded
     * at the old rarity, extra ultimates strip with a full refund
     * (one ultimate per item; most valuable stays), and One For All
     * strips everything else. Scan is storage + armor + offhand
     * (not the ender chest - those items migrate on a later join
     * once carried; chest/ender gear relores on open but migrates
     * when carried at a join). A book with nothing surviving is
     * removed and refunded per book in the stack; gear is refunded
     * once per stack. The summed base refund is difficulty-scaled
     * once. Payment happens
     * before any item is touched: if the economy is unavailable or
     * refuses (e.g. max balance), nothing is stripped, the player
     * is told the exact pending amount, and the next join retries.
     * Idempotent - a stripped item has nothing left to refund.
     * Returns true when the player is fully migrated (or had
     * nothing to migrate).
     */
    public boolean migrateRemovedEnchants(Player p) {
        if (p == null || !p.isOnline()) return false;
        EnchantsMessages m = msg;
        PlayerInventory inv = p.getInventory();
        List<MigrationSlot> slots = new ArrayList<MigrationSlot>();
        long totalBaseRefund = 0;
        int enchantCount = 0;
        java.util.Map<String, Double> multipliers =
                new java.util.HashMap<String, Double>();
        for (EnchantDef def : EnchantDef.values()) {
            multipliers.put(def.id, cfg.costMultiplier(def));
        }
        for (EnchantMath.RemovedEnchant removed
                : EnchantMath.RemovedEnchant.values()) {
            multipliers.put(removed.id, cfg.legacyCostMultiplier(removed));
        }
        ItemStack[] storage = inv.getStorageContents();
        for (int i = 0; i < storage.length; i++) {
            totalBaseRefund = scanSlot(storage[i], 0, i, slots,
                    totalBaseRefund, multipliers);
        }
        ItemStack[] armor = inv.getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            totalBaseRefund = scanSlot(armor[i], 1, i, slots,
                    totalBaseRefund, multipliers);
        }
        totalBaseRefund = scanSlot(inv.getItemInOffHand(), 2, 0, slots,
                totalBaseRefund, multipliers);
        long totalRefund = EnchantsDifficulty.scaleCost(totalBaseRefund);
        if (slots.isEmpty()) return true;
        for (MigrationSlot slot : slots) {
            enchantCount += slot.plan.refunds.size();
        }
        if (totalRefund > 0
                && !payExact(p, totalRefund, "enchant-migration-refund")) {
            plugin.getLogger().warning("Enchant migration for "
                    + p.getName() + " deferred: refund of "
                    + totalRefund + " Coins not paid in full"
                    + "; items left untouched, retry next join.");
            p.sendMessage(m.get("migration-pending",
                    "coins", CoinMath.format(totalRefund)));
            return false;
        }
        int booksRemoved = 0;
        ItemStack[] armorNow = inv.getArmorContents();
        boolean armorChanged = false;
        for (MigrationSlot slot : slots) {
            try {
                if (slot.bookOnly) {
                    booksRemoved += slot.item.getAmount();
                    if (slot.kind == 0) {
                        inv.setItem(slot.index, null);
                    } else if (slot.kind == 1) {
                        armorNow[slot.index] = null;
                        armorChanged = true;
                    } else {
                        inv.setItemInOffHand(null);
                    }
                } else {
                    items.applyMigrationPlan(slot.item, slot.plan, m, cfg);
                }
            } catch (RuntimeException e) {
                // Refund already paid; log loudly, keep migrating.
                plugin.getLogger().severe("Enchant migration strip failed "
                        + "for " + p.getName() + " (" + slot.item.getType()
                        + "): " + e);
            }
        }
        if (armorChanged) inv.setArmorContents(armorNow);
        p.sendMessage(m.get("migration-refunded",
                "coins", CoinMath.format(totalRefund),
                "count", enchantCount, "books", booksRemoved));
        plugin.getLogger().info("Enchant migration for " + p.getName()
                + ": migrated " + enchantCount + " enchant refund(s) on "
                + slots.size() + " stack(s), removed " + booksRemoved
                + " book(s), refunded " + totalRefund + " Coins.");
        return true;
    }

    /** Add one slot to the migration plan; returns new base total. */
    private long scanSlot(ItemStack item, int kind, int index,
                          List<MigrationSlot> slots, long totalBaseRefund,
                          java.util.Map<String, Double> multipliers) {
        if (item == null || item.getType() == Material.AIR) {
            return totalBaseRefund;
        }
        String raw = items.rawEnchants(item);
        if (raw == null || raw.trim().isEmpty()) return totalBaseRefund;
        EnchantMath.MigrationPlan plan = EnchantMath.planMigration(
                raw, cfg.baseCoins, multipliers, cfg.maxPerItem);
        if (!plan.changed) return totalBaseRefund;
        boolean book = items.hasBookMark(item);
        boolean bookOnly = book && plan.kept.isEmpty()
                && plan.unknownPairs.isEmpty();
        // Books refund per book in the stack; gear once per stack
        // (a stacked creative gear pile must not mint Coins).
        long copies = book ? Math.max(1, item.getAmount()) : 1;
        totalBaseRefund = EnchantMath.saturatingAdd(totalBaseRefund,
                EnchantMath.saturatingMultiply(plan.totalBaseRefund, copies));
        slots.add(new MigrationSlot(item, kind, index, bookOnly, plan));
        return totalBaseRefund;
    }

    /**
     * This player's Feather Falling+ fall-reduction contribution in
     * percent (boots tier x configured strength, capped at the
     * suite-wide 75% fall cap). Public API for LotusShop/LotusSkills:
     * combined fall reduction of all Lotus sources is
     * EnchantMath.combinedFallReductionPercent(feather, building,
     * fallGuard) and must never exceed 75% - see docs/API.md.
     */
    public double featherFallingPercent(Player p) {
        if (p == null || !cfg.featEffects
                || !cfg.isEnabled(EnchantDef.FEATHER_FALLING_PLUS)) {
            return 0;
        }
        int tier = items.tier(p.getInventory().getBoots(),
                EnchantDef.FEATHER_FALLING_PLUS);
        return EnchantMath.featherFallingPercent(tier,
                cfg.strength(EnchantDef.FEATHER_FALLING_PLUS));
    }

    /** Same stack identity for GUI purposes: type + enchant set. */
    boolean sameItem(ItemStack a, ItemStack b) {
        if (a == null || b == null) return false;
        if (a.getType() == Material.AIR || a.getType() != b.getType()) {
            return false;
        }
        return items.read(a).equals(items.read(b));
    }

    /**
     * Placeholder value for Core's PlaceholderAPI expansion; null when
     * the key is not ours. Keys: feather_falling_percent (Feather Falling+ contribution %),
     * enchants_held (count on the main-hand
     * item, online players), enchant_&lt;id&gt; (tier on the main-hand
     * item, 0 when absent). Safe async: reads only the online player.
     */
    public String placeholderValue(UUID uuid, String key) {
        if (uuid == null || key == null) return null;
        String k = key.trim().toLowerCase(java.util.Locale.ROOT);
        if (k.startsWith("lotus_")) k = k.substring("lotus_".length());
        Player p = Bukkit.getPlayer(uuid);
        if (p == null) return null;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (k.equals("feather_falling_percent")) {
            double pct = featherFallingPercent(p);
            return pct == Math.floor(pct)
                    ? String.valueOf((long) pct) : String.valueOf(pct);
        }
        if (k.equals("enchants_held")) {
            return String.valueOf(items.read(hand).size());
        }
        if (k.startsWith("enchant_")) {
            EnchantDef def = EnchantDef.byId(k.substring("enchant_".length()));
            if (def == null) return null;
            return String.valueOf(items.tier(hand, def));
        }
        return null;
    }
}
