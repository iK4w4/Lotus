package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.chance.api.event.CrateOpenEvent;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * LotusChance behaviour: legacy crate keys/pending.
 * Tiered crates + gambling live in CrateTierService/GambleService.
 * Extracted from LotusShop ShopService unchanged in numbers;
 * Coin Boost is read optionally from LotusShop by reflection
 * (0 when Shop is absent, so Chance works without it).
 */
public final class ChanceService {
    public static final NamespacedKey CRATE_KEY =
            new NamespacedKey("lotus", "crate_key");

    private final LotusChancePlugin plugin;
    private final ChanceStore store;
    private final ChanceMessages messages;
    private volatile ChanceCatalog catalog;
    private volatile ChanceSettings settings;
    private volatile ChanceConfig chanceConfig;
    /** Limit warnings already sent: uuid|day|kind (once per day). */
    private final java.util.Set<String> limitWarned =
            new HashSet<String>();
    public volatile double crateEv = 0.0;
    private final Map<UUID, Long> lastAction = new HashMap<UUID, Long>();
    public final Set<UUID> crateOpening = new HashSet<UUID>();

    public ChanceService(LotusChancePlugin plugin, ChanceStore store,
                         ChanceCatalog catalog, ChanceSettings settings,
                         ChanceMessages messages) {
        this.plugin = plugin; this.store = store;
        this.catalog = catalog; this.settings = settings;
        this.messages = messages;
        recomputeEv();
    }
    public ChanceCatalog catalog() { return catalog; }
    public ChanceSettings settings() { return settings; }
    public ChanceStore store() { return store; }
    public ChanceMessages messages() { return messages; }
    private LotusCoreApi api() { return LotusCoreApi.get(); }

    public void setChanceConfig(ChanceConfig config) {
        this.chanceConfig = config;
    }
    public ChanceConfig chanceConfig() { return chanceConfig; }

    // ---------- reality check + limit warnings ----------
    /** Session net (crate + gamble) for hub lore. */
    public long sessionNet(UUID uuid) {
        return store.session(uuid).net();
    }

    public String sessionNetText(UUID uuid) {
        return ChanceCrateMath.formatSigned(sessionNet(uuid));
    }

    public String netTodayText(UUID uuid) {
        return ChanceCrateMath.formatSigned(
                store.netToday(uuid, GambleService.today()));
    }

    /**
     * Reality-check chat summary when this batch of plays crossed
     * a multiple of responsible-play.reality-check-every-plays.
     * No autoplay exists; shift-open x10 counts its 10 plays here.
     */
    public void maybeRealityCheck(Player player, long playsBefore) {
        ChanceConfig config = chanceConfig;
        if (config == null || player == null || !player.isOnline()) {
            return;
        }
        ChanceStore.Session session = store.session(
                player.getUniqueId());
        if (!ChanceMath.realityCheckCrossed(playsBefore, session.plays,
                config.realityCheckEveryPlays)) return;
        send(player, "reality-check",
                "plays", CoinMath.format(session.plays),
                "session-net", ChanceCrateMath.formatSigned(session.net()),
                "today-net", netTodayText(player.getUniqueId()),
                "crate-net", ChanceCrateMath.formatSigned(
                        session.crateNet),
                "gamble-net", ChanceCrateMath.formatSigned(
                        session.gambleNet));
    }

    /** Warn once per day per limit kind at/above the warning %. */
    public void warnDailyLimits(Player player) {
        ChanceConfig config = chanceConfig;
        if (config == null || player == null || !player.isOnline()) {
            return;
        }
        UUID uuid = player.getUniqueId();
        int day = GambleService.today();
        // Wealth-scaled effective limits, exactly as placeBet and
        // the hub enforce them. The base config limits alone made
        // a wealthy player's warning read 20004% of 50,000.
        long balance = api() == null ? 0L
                : api().economy().getBalance(uuid);
        long netLoss = store.dailyNetLoss(uuid, day);
        java.util.List<ChanceStore.JournalEntry> open =
                store.openJournal(uuid);
        long[] openBets = new long[open.size()];
        long[] openPayouts = new long[open.size()];
        for (int i = 0; i < open.size(); i++) {
            openBets[i] = open.get(i).bet;
            openPayouts[i] = open.get(i).payout;
        }
        long exposure = ChanceMath.openBetExposure(openBets,
                openPayouts);
        warnLimit(player, "net-loss", netLoss,
                GambleService.dailyLossLimitFor(config, balance,
                        netLoss, exposure),
                config.limitWarningPercent, day);
        warnLimit(player, "wagered",
                store.dailyWagered(uuid, day),
                GambleService.dailyWagerLimitFor(config, balance,
                        netLoss, exposure),
                config.limitWarningPercent, day);
    }

    private void warnLimit(Player player, String kind, long used,
                           long limit, double warnPercent, int day) {
        if (!ChanceMath.limitWarningDue(used, limit, warnPercent)) {
            return;
        }
        String key = player.getUniqueId() + "|" + day + "|" + kind;
        synchronized (limitWarned) {
            if (!limitWarned.add(key)) return;
        }
        send(player, "limit-warning",
                "kind", kind,
                "percent", ChanceCrateMath.formatDecimal(
                        ChanceMath.limitPercent(used, limit)),
                "amount", CoinMath.format(used),
                "limit", CoinMath.format(limit));
    }

    public void reload(ChanceCatalog newCatalog, ChanceSettings newSettings) {
        this.catalog = newCatalog; this.settings = newSettings;
        lastAction.clear(); recomputeEv();
    }
    private void recomputeEv() {
        double[] chances = catalog.chances();
        long[] coins = new long[chances.length];
        long[] values = new long[chances.length];
        int[] amounts = new int[chances.length];
        for (int i = 0; i < chances.length; i++) {
            ChanceCatalog.Loot l = catalog.loot.get(i);
            coins[i] = scaledCoins(l.coins);
            values[i] = l.itemValue; amounts[i] = l.amount;
        }
        crateEv = ChanceCrateMath.crateEv(chances, coins, values, amounts);
    }
    public String difficultyNote() {
        return "difficulty " + ChanceDifficulty.preset()
                + " (coins x" + ChanceDifficulty.coins() + ")";
    }
    public long scaledCoins(long baseCoins) {
        return ChanceDifficulty.scale(baseCoins, ChanceDifficulty.coins());
    }
    /** Coin Boost perk percent from LotusShop when present, else 0. */
    public double coinBoostPercent(Player player) {
        if (player == null) return 0.0;
        try {
            Plugin shop = Bukkit.getPluginManager().getPlugin("LotusShop");
            if (shop == null || !shop.isEnabled()) return 0.0;
            Method m = shop.getClass().getMethod(
                    "coinBoostPercent", Player.class);
            Object v = m.invoke(shop, player);
            return v instanceof Number ? ((Number) v).doubleValue() : 0.0;
        } catch (Exception | LinkageError e) {
            return 0.0;
        }
    }
    public boolean featureOn(String feature, Player player) {
        if (!settings.feature(feature)) return false;
        return player == null
                || !settings.worldBlocked(feature, player.getWorld().getName());
    }
    public boolean gate(Player player, String feature) {
        if (!settings.feature(feature)) {
            send(player, "feature-disabled"); playSound(player, "error");
            return false;
        }
        if (settings.worldBlocked(feature, player.getWorld().getName())) {
            send(player, "world-blocked"); playSound(player, "error");
            return false;
        }
        return true;
    }
    public void send(Player player, String key, String... pairs) {
        List<String> all = new ArrayList<String>();
        if (pairs != null) for (String s : pairs) all.add(s);
        long balance = api() == null ? 0L
                : api().economy().getBalance(player.getUniqueId());
        all.add("player"); all.add(player.getName());
        all.add("coins"); all.add(CoinMath.format(balance));
        all.add("balance"); all.add(CoinMath.format(balance));
        messages.send(player, key, all.toArray(new String[0]));
    }
    public void playSound(Player player, String key) {
        ChanceSettings.SoundSpec spec = settings.sound(key);
        if (spec != null && spec.sound != null) {
            player.playSound(player.getLocation(), spec.sound,
                    spec.volume, spec.pitch);
        }
    }
    public boolean actionGuard(Player player) {
        long cooldown = settings.clickCooldownMs;
        if (cooldown <= 0) return true;
        long now = System.currentTimeMillis();
        Long last = lastAction.get(player.getUniqueId());
        if (last != null && now - last.longValue() < cooldown) return false;
        lastAction.put(player.getUniqueId(), Long.valueOf(now));
        return true;
    }

    // ---------- crate keys / pending ----------
    public boolean isCrateKey(ItemStack s) {
        if (s == null || !s.hasItemMeta()) return false;
        Byte tag = s.getItemMeta().getPersistentDataContainer()
                .get(CRATE_KEY, PersistentDataType.BYTE);
        return tag != null && tag.byteValue() == 1;
    }
    public boolean isAnyKey(ItemStack s) {
        if (isCrateKey(s)) return true;
        if (s == null || !s.hasItemMeta()) return false;
        String tag = s.getItemMeta().getPersistentDataContainer()
                .get(CrateTierService.KEY_TIER, PersistentDataType.STRING);
        return isTierKeyTag(tag);
    }
    public static boolean isTierKeyTag(String tag) {
        if (tag == null) return false;
        String id = tag.trim().toLowerCase(java.util.Locale.ROOT);
        for (String known : ChanceConfig.TIER_IDS) {
            if (known.equals(id)) return true;
        }
        return false;
    }
    /** All crate keys held, every tier (placeholder count). */
    public int countKeys(Player player) {
        int n = 0;
        for (ItemStack s : player.getInventory().getStorageContents())
            if (isAnyKey(s)) n += s.getAmount();
        return n;
    }
    public ItemStack crateKeyItem() {
        ItemStack key = new ItemStack(settings.crateKeyMaterial);
        ItemMeta meta = key.getItemMeta();
        if (meta != null) {
            // Legacy key is the Common tier: white title, pips,
            // bold footer, rebuilt idempotently like tier keys.
            meta.setDisplayName(ChanceText.color(
                    ChanceLore.tierColor("common") + "&l"
                            + ChanceText.strip(ChanceText.color(
                                    settings.crateKeyName))));
            List<String> fresh = new ArrayList<String>();
            fresh.add(ChanceLore.pipsLine(
                    ChanceLore.tierColor("common"), 0, 6));
            for (String line : settings.crateKeyLore) {
                fresh.add(ChanceLore.plainWords(line));
            }
            fresh.add("");
            fresh.add(ChanceLore.footer(
                    ChanceLore.tierColor("common"),
                    "COMMON \u00b7 CRATE KEY"));
            List<String> lore = new ArrayList<String>();
            for (String line : ChanceLore.wrapAll(
                    ChanceLore.rebuild(fresh, fresh))) {
                lore.add(ChanceText.color(line));
            }
            meta.setLore(lore);
            meta.addItemFlags(ChanceGuiStyle.displayFlags());
            meta.getPersistentDataContainer().set(
                    CRATE_KEY, PersistentDataType.BYTE, (byte) 1);
            key.setItemMeta(meta);
        }
        return key;
    }
    public long crateCoinsFor(Player player, ChanceCatalog.Loot loot) {
        return ChanceMath.boostedCoins(
                scaledCoins(loot.coins), coinBoostPercent(player));
    }
    public String crateDisplayName(Player player, ChanceCatalog.Loot loot) {
        return ChanceCrateMath.scaledRewardName(
                loot.name, loot.coins, crateCoinsFor(player, loot));
    }
    private final java.util.Set<UUID> suppressWonChat =
            new java.util.HashSet<UUID>();

    /** GUI result page shows YOU WON; skip the duplicate chat line. */
    public void suppressNextWonChat(Player player) {
        suppressWonChat.add(player.getUniqueId());
    }

    /** Players whose pending payout is executing (re-entry guard:
     *  economy/drop events must never pay the same pending twice). */
    private final java.util.Set<UUID> pendingClaim =
            new HashSet<UUID>();

    public boolean givePending(Player player) {
        return collectPending(player, false);
    }

    /**
     * Collect the crate pending exactly once, no loss / no dupe:
     * parse first (malformed rows are KEPT, never cleared unpaid),
     * claim in memory, pay coins (100T-cap clamp keeps the unpaid
     * remainder pending), give the item (unknown material / amount
     * over the give cap stays pending), and only then clear or
     * shrink the pending row and queue its save. A quiet collect
     * (hub/tier open) that makes no progress sends no spam.
     * Returns true when a pending existed and was processed.
     */
    public boolean collectPending(Player player, boolean quiet) {
        UUID uuid = player.getUniqueId();
        ChanceStore.PlayerState state = store.state(uuid);
        String pending = state.cratePending;
        if (pending == null || pending.isEmpty()) {
            crateOpening.remove(uuid);
            return false;
        }
        if (!pendingClaim.add(uuid)) return false;
        boolean suppressChat = suppressWonChat.remove(uuid);
        try {
            String[] parts = pending.split("\\|", -1);
            long coins = parts.length > 0
                    ? ChanceValidate.parseLong(parts[0], -1L) : -1L;
            int amount = parts.length > 2
                    ? ChanceValidate.parseInt(parts[2], -1) : -1;
            if (coins < 0 || parts.length < 3 || amount < 0) {
                plugin.getLogger().severe("Malformed crate pending for "
                        + player.getName() + ": '" + pending
                        + "' - kept pending, not cleared. Admin reset"
                        + " clears it.");
                if (!quiet) send(player, "crate-pending-broken");
                return false;
            }
            // Pending: coins|material|amount|keyPrice|value|name
            // (legacy: coins|material|amount|name, price unknown).
            boolean priced = parts.length >= 6
                    && isLong(parts[3]) && isLong(parts[4]);
            long keyPrice = priced
                    ? ChanceValidate.parseLong(parts[3], 0L) : 0L;
            long rewardValue = priced
                    ? ChanceValidate.parseLong(parts[4], coins) : coins;
            boolean profit = keyPrice > 0
                    && ChanceMath.isProfit(rewardValue, keyPrice);
            String rewardName = priced ? joinFrom(parts, 5)
                    : parts.length > 3 ? joinFrom(parts, 3)
                    : coins + " Coins";
            long landed = 0L;
            if (coins > 0 && api() != null) {
                long before = api().economy().getBalance(uuid);
                CoinMath.Result r = api().economy().addCoinsSync(
                        uuid, coins, "crate");
                landed = Math.max(0L,
                        api().economy().getBalance(uuid) - before);
                if (r != CoinMath.Result.OK || landed < coins) {
                    plugin.getLogger().warning("Crate coin payment for "
                            + player.getName() + " landed " + landed
                            + " of " + coins + " (" + r
                            + "); remainder kept pending.");
                }
            } else if (coins > 0) {
                plugin.getLogger().severe("Crate coin payment failed for "
                        + player.getName()
                        + ": no LotusCore economy; kept pending.");
            }
            String itemName = "";
            String leftMaterial = "";
            int leftAmount = 0;
            if (!parts[1].isEmpty() && amount > 0) {
                Material m = ChanceCatalog.material(parts[1]);
                if (m != null && m != Material.AIR) {
                    int give = Math.min(amount, 2304);
                    giveOrDrop(player, m, give);
                    itemName = pretty(m.name());
                    if (amount > give) {
                        leftMaterial = parts[1];
                        leftAmount = amount - give;
                    }
                } else {
                    // Unknown on this version: keep the item part
                    // pending instead of deleting it.
                    leftMaterial = parts[1];
                    leftAmount = amount;
                    plugin.getLogger().warning("Crate pending item "
                            + parts[1] + " unknown on this version for "
                            + player.getName() + "; kept pending.");
                }
            }
            long leftCoins = coins - landed;
            boolean progress = landed > 0 || !itemName.isEmpty();
            state.cratePending = leftCoins > 0 || leftAmount > 0
                    ? leftCoins + "|" + leftMaterial + "|" + leftAmount
                            + "|" + keyPrice + "|" + rewardValue + "|"
                            + rewardName
                    : "";
            crateOpening.remove(uuid);
            if (!store.saveState(uuid)) {
                plugin.getLogger().warning("Crate pending save not"
                        + " queued for " + player.getName()
                        + "; in-memory state stands, retried on close.");
            }
            if (quiet && !progress && !state.cratePending.isEmpty()) {
                return true; // still blocked (purse full): no spam
            }
            if (!state.cratePending.isEmpty()) {
                send(player, "crate-pending-coins",
                        "reward", rewardName, "item", itemName,
                        "amount", String.valueOf(leftAmount),
                        "price", CoinMath.format(leftCoins));
            } else if (!suppressChat) {
                send(player, profit ? "crate-won" : "crate-result",
                        "reward", rewardName, "item", itemName,
                        "amount", String.valueOf(amount),
                        "price", CoinMath.format(keyPrice),
                        "value", CoinMath.format(rewardValue),
                        "net", ChanceCrateMath.formatSigned(
                                rewardValue - keyPrice));
            }
            playSound(player, profit ? "crate-win" : "crate-plain");
            return true;
        } finally {
            pendingClaim.remove(uuid);
        }
    }
    private void giveOrDrop(Player player, Material material, int amount) {
        int left = amount;
        while (left > 0) {
            int stack = Math.min(left, material.getMaxStackSize());
            Map<Integer, ItemStack> leftover = player.getInventory()
                    .addItem(new ItemStack(material, stack));
            for (ItemStack s : leftover.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), s);
            }
            left -= stack;
        }
    }
    private static boolean isLong(String text) {
        if (text == null || text.isEmpty()) return false;
        try {
            Long.parseLong(text.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static String joinFrom(String[] parts, int from) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < parts.length; i++) {
            if (sb.length() > 0) sb.append('|');
            sb.append(parts[i]);
        }
        return sb.toString();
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

    public void onJoin(Player player) {
        // Fresh session per join (settle-on-quit order cannot leak
        // last session's totals into this one).
        store.endSession(player.getUniqueId());
        givePending(player);
    }
    public void onQuit(Player player) {
        crateOpening.remove(player.getUniqueId());
        lastAction.remove(player.getUniqueId());
        suppressWonChat.remove(player.getUniqueId());
    }
    public void shutdown() {
        crateOpening.clear(); lastAction.clear();
    }
    /** crate_keys, crate_pending or null. */
    public String placeholderValue(UUID uuid, String key) {
        if (uuid == null || key == null) return null;
        String k = key.trim().toLowerCase(java.util.Locale.ROOT);
        if (k.startsWith("%lotuschance_") && k.endsWith("%")) {
            k = k.substring(13, k.length() - 1);
        } else if (k.startsWith("lotuschance_")) {
            k = k.substring(12);
        } else if (k.startsWith("%lotusshop_") && k.endsWith("%")) {
            k = k.substring(11, k.length() - 1);
        } else if (k.startsWith("lotusshop_")) {
            k = k.substring(10);
        }
        ChanceStore.PlayerState state = store.peekState(uuid);
        Player online = Bukkit.getPlayer(uuid);
        if (k.equals("crate_keys")) {
            return String.valueOf(online == null ? 0 : countKeys(online));
        }
        if (k.equals("crate_pending")) {
            return String.valueOf(state != null && state.cratePending != null
                    && !state.cratePending.isEmpty());
        }
        return null;
    }
}
