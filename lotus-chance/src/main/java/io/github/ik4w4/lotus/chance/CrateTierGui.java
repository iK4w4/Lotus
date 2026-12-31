package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Tiered crate GUI: hub (all six tiers), per-tier page
 * with every loot entry, exact chance % (pity-conditional when
 * the next open is guaranteed Rare or better), exact average
 * prize, pity progress, key exchange, spin animation
 * and result page. Tier-key protection lives in ChanceListeners
 * (one handler set, never duplicated here).
 *
 * Navigation (docs/GUI-STANDARD.md): Back arrow 45 (tier -> hub,
 * result/animation -> tier, hub -> Menu), Close barrier 53; the
 * holder carries the opened-from-menu flag through every page.
 * Click policy matches ShopGui: every click/drag in these GUIs is
 * cancelled; only plain left/right clicks act.
 */
public final class CrateTierGui implements Listener {
    static final class Holder implements InventoryHolder {
        String page; // hub | tier | anim | result
        String tierId;
        boolean fromMenu;
        CrateTierService.OpenResult result;
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    // Spaced 6-card standard (jobs/mod): 20/22/24 + 29/31/33.
    private static final int[] TIER_SLOTS = {20, 22, 24, 29, 31, 33};
    private static final int CENTER = 31;
    private static final int OPEN_SLOT = 40;
    private static final int BUY_SLOT = 39;
    // Bottom row: Back 45, downgrade 47, exchange info 49,
    // upgrade 51, Close barrier 53.
    static final int DOWNGRADE_SLOT = 47;
    static final int EXCHANGE_INFO_SLOT = 49;
    static final int UPGRADE_SLOT = 51;

    private final LotusChancePlugin plugin;
    private final ChanceService service;
    private final CrateTierService crates;
    private final ChanceStore store;
    private final Map<UUID, Integer> tasks = new HashMap<UUID, Integer>();
    private final Random random = new Random();

    public CrateTierGui(LotusChancePlugin plugin, ChanceService service,
                        CrateTierService crates, ChanceStore store) {
        this.plugin = plugin;
        this.service = service;
        this.crates = crates;
        this.store = store;
    }

    private ChanceSettings settings() { return service.settings(); }
    private ChanceConfig config() { return crates.config(); }

    private Inventory create(Holder holder, int size, String title) {
        holder.inventory = Bukkit.createInventory(
                holder, size, ChanceText.color(title));
        return holder.inventory;
    }

    /** Plain (colour-stripped) tier / key name for titles + lore. */
    private static String plain(String text) {
        return ChanceText.strip(ChanceText.color(text));
    }

    /**
     * Config title for a crate page (gui.titles.crate /
     * crate-anim / crate-result); {tier} {keys} {player} fill,
     * otherwise the tier name is appended as a suffix.
     */
    private String pageTitle(Player player, String key,
                             ChanceConfig.Tier tier) {
        return ChanceGuiUtil.title(settings(), key,
                "&5&l\u2726 LOTUS CRATE \u2726",
                tier == null ? "" : plain(tier.name),
                "tier", tier == null ? "" : plain(tier.name),
                "keys", tier == null ? ""
                        : String.valueOf(crates.countKeys(player, tier.id)),
                "player", player.getName());
    }

    /** gui.crate.* template pairs shared by the crate icons. */
    private String[] cratePairs(Player player, ChanceConfig.Tier tier) {
        int keys = crates.countKeys(player, tier.id);
        long price = crates.keyPrice(player, tier);
        double rtp = price > 0
                ? crates.pityEvFor(player, tier) / price * 100.0 : 0.0;
        ChanceStore.CrateState state =
                store.crateState(player.getUniqueId(), tier.id);
        return new String[]{
                "keys", String.valueOf(keys),
                "keys-after", String.valueOf(Math.max(0, keys - 1)),
                "ev", ChanceCrateMath.formatEv(crates.evFor(player, tier)),
                "pity-ev", ChanceCrateMath.formatEv(crates.pityEvFor(player, tier)),
                "key-price", CoinMath.format(price),
                "rtp", ChanceGuiUtil.pct(rtp),
                "house-edge", ChanceGuiUtil.pct(100.0 - rtp),
                "profit-hit", ChanceGuiUtil.pct(
                        crates.profitHitPercent(player, tier)),
                "profit-one-in", ChanceCrateMath.formatOneInX(
                        crates.profitHitPercent(player, tier) / 100.0),
                "median", ChanceCrateMath.formatEv(
                        crates.medianFor(player, tier)),
                "house-100", ChanceCrateMath.formatEv(
                        crates.houseKeepsPer100(player, tier)),
                "jackpot-chance", ChanceGuiUtil.pct(
                        crates.jackpotChancePercent(tier)),
                "jackpot-one-in", ChanceCrateMath.formatOneInX(
                        crates.jackpotChancePercent(tier) / 100.0),
                "opens", CoinMath.format(state.opens),
                "session-net", service.sessionNetText(
                        player.getUniqueId()),
                "today-net", service.netTodayText(player.getUniqueId()),
                "tier", plain(tier.name),
                "key", plain(tier.keyName),
                "player", player.getName()};
    }

    // ---------- hub ----------
    public void openHub(Player player) {
        openHub(player, LotusRouter.consumeMenuOrigin(player));
    }

    private void openHub(Player player, boolean fromMenu) {
        if (!config().cratesEnabled) {
            service.send(player, "feature-disabled");
            service.playSound(player, "error");
            return;
        }
        if (!service.gate(player, "crate")) return;
        // Collect a blocked pending (purse was full) on hub open.
        if (!service.crateOpening.contains(player.getUniqueId())) {
            service.collectPending(player, true);
        }
        cancelTask(player.getUniqueId());
        Holder holder = new Holder();
        holder.page = "hub"; holder.fromMenu = fromMenu;
        Inventory inv = create(holder, 54,
                pageTitle(player, "crate", null));
        ChanceGuiUtil.fill(inv, settings());
        java.util.List<String> hubHead =
                new java.util.ArrayList<String>();
        hubHead.add("&7Pick a crate tier.");
        hubHead.add("&7Keys: earn, exchange or buy.");
        hubHead.addAll(ChanceLore.coinsLines("Session net",
                service.sessionNetText(player.getUniqueId()), "&f"));
        hubHead.addAll(ChanceLore.coinsLines("Today net",
                service.netTodayText(player.getUniqueId()), "&f"));
        hubHead.add("&7Opens all-time: &f"
                + CoinMath.format(store.totalCrateOpens(
                        player.getUniqueId())));
        hubHead.add("");
        hubHead.add(ChanceLore.footer("&d", "CRATES · CHANCE"));
        inv.setItem(4, ChanceGuiUtil.icon(
                settings().crateCenterMaterial,
                ChanceText.apply(settings().crateCenterName,
                        "tier", "Crates", "player", player.getName()),
                hubHead.toArray(new String[0])));
        for (int i = 0; i < ChanceConfig.TIER_IDS.length; i++) {
            ChanceConfig.Tier tier =
                    config().tier(ChanceConfig.TIER_IDS[i]);
            inv.setItem(TIER_SLOTS[i], tierIcon(player, tier));
        }
        inv.setItem(49, ChanceGuiUtil.icon(Material.BOOK,
                "&e&lLegend",
                "&7Most opens return less",
                "&7than the key price.",
                "&7Average prize: mean value",
                "&7of one open, pity included.",
                "&7Average return: share of",
                "&7the key price paid back.",
                "&7Median prize: half of opens",
                "&7win less than this.",
                "&7Pity: Rare or better is",
                "&7guaranteed by the cap.",
                "&7Exchange: &f" + config().upgradeCost
                        + " lower &7make &f1 higher",
                "&71 higher &7makes &f"
                        + config().downgradeYield + " lower",
                "&7Both ways lose average value.",
                "&eShift-click: &7buy or open 10",
                "&eShift-click: &7exchange 10"));
        ChanceGuiUtil.nav(inv, "Menu", settings());
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    /** Tier title in its rarity colour, config name text kept. */
    private static String tierTitle(ChanceConfig.Tier tier) {
        return ChanceLore.tierColor(tier.id) + "&l" + plain(tier.name);
    }

    private static String tierFooter(ChanceConfig.Tier tier) {
        return ChanceLore.footer(ChanceLore.tierColor(tier.id),
                tier.id.toUpperCase(java.util.Locale.ROOT)
                        + " \u00b7 CRATE");
    }

    private ItemStack tierIcon(Player player, ChanceConfig.Tier tier) {
        int keys = crates.countKeys(player, tier.id);
        ChanceStore.CrateState state =
                store.crateState(player.getUniqueId(), tier.id);
        long price = crates.keyPrice(player, tier);
        double averageReturn = price > 0
                ? crates.pityEvFor(player, tier) / price * 100.0 : 0.0;
        double beatKey = crates.profitHitPercent(player, tier);
        double jackpot = crates.jackpotChancePercent(tier);
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        lore.add(ChanceLore.pipsLine(
                ChanceLore.tierColor(tier.id), tier.rank(), 6));
        lore.add("&7Keys: &d" + keys);
        lore.addAll(ChanceLore.coinsLines("Average prize",
                ChanceCrateMath.formatEv(
                        crates.pityEvFor(player, tier))));
        lore.addAll(ChanceLore.coinsLines("Key price",
                CoinMath.format(price)));
        lore.add(ChanceLore.averageReturnLine(
                ChanceGuiUtil.pct(averageReturn)));
        lore.add(ChanceLore.chanceLine("Beat key price",
                ChanceGuiUtil.pct(beatKey),
                ChanceCrateMath.formatOneInX(beatKey / 100.0)));
        lore.add(ChanceLore.chanceLine("Jackpot",
                ChanceGuiUtil.pct(jackpot),
                ChanceCrateMath.formatOneInX(jackpot / 100.0)));
        for (String line : pityLines(tier, state)) lore.add(line);
        lore.add(tier.enabled ? "&e\u25b6 Click to view loot"
                : "&c\u2716 Disabled");
        lore.add("");
        lore.add(tierFooter(tier));
        // Count 1 standard: keys held are in the lore.
        return ChanceGuiUtil.icon(
                tier.enabled ? tier.icon
                        : Material.RED_STAINED_GLASS_PANE,
                tier.enabled ? tierTitle(tier)
                        : "&8&l" + plain(tier.name),
                lore.toArray(new String[0]));
    }

    /** Pity streak, visible on hub card + tier header. */
    private String[] pityLines(ChanceConfig.Tier tier,
                               ChanceStore.CrateState state) {
        if (tier.pityThreshold <= 0) {
            return new String[]{"&7Pity: &foff"};
        }
        if (ChanceMath.pityGuaranteed(state.streak,
                tier.pityThreshold)) {
            return new String[]{
                    "&dPity: &anext open is",
                    "&aguaranteed Rare or better"};
        }
        return new String[]{
                "&7Pity: &f" + state.streak + "&7/&f"
                        + tier.pityThreshold + " &7opens",
                "&7Rare or better by open &f"
                        + tier.pityThreshold};
    }

    // ---------- tier page ----------
    private void openTier(Player player, String tierId, boolean fromMenu) {
        if (!service.gate(player, "crate")) return;
        if (!service.crateOpening.contains(player.getUniqueId())) {
            service.collectPending(player, true);
        }
        cancelTask(player.getUniqueId());
        ChanceConfig.Tier tier = config().tier(tierId);
        Holder holder = new Holder();
        holder.page = "tier"; holder.fromMenu = fromMenu;
        holder.tierId = tier.id;
        Inventory inv = create(holder, 54,
                pageTitle(player, "crate", tier));
        ChanceGuiUtil.fill(inv, settings());
        lootRow(player, inv, tier);
        header(player, inv, tier);
        inv.setItem(OPEN_SLOT, openIcon(player, tier, false));
        inv.setItem(BUY_SLOT, buyIcon(player, tier));
        ChanceGuiUtil.nav(inv, "Crates", settings());
        exchangeIcons(player, inv, tier);
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    private void lootRow(Player player, Inventory inv,
                         ChanceConfig.Tier tier) {
        List<ChanceCatalog.Loot> loot = crates.loot(tier);
        int shown = Math.min(loot.size(), 14);
        if (loot.size() > 14) {
            plugin.getLogger().warning("Crate tier " + tier.id + " has "
                    + loot.size() + " loot entries; only the first 14"
                    + " fit the GUI (all still roll).");
        }
        // Same centred two-row table as the legacy crate page.
        int[] slots = ChanceGuiUtil.crateLootSlots(shown);
        for (int i = 0; i < shown; i++) {
            inv.setItem(slots[i], lootIcon(player, tier, loot.get(i)));
        }
    }

    /** Header slot 4 on tier/anim/result pages. Stats shown
     *  here (median, pity) are not repeated on the buy card. */
    private void header(Player player, Inventory inv,
                        ChanceConfig.Tier tier) {
        ChanceStore.CrateState state =
                store.crateState(player.getUniqueId(), tier.id);
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        lore.add(ChanceLore.pipsLine(
                ChanceLore.tierColor(tier.id), tier.rank(), 6));
        lore.add("&7Keys: &d" + crates.countKeys(player, tier.id));
        for (String line : pityLines(tier, state)) lore.add(line);
        lore.addAll(ChanceLore.coinsLines("Median prize",
                ChanceCrateMath.formatEv(
                        crates.medianFor(player, tier))));
        if (config().duplicateProtection) {
            lore.add("&7Duplicate item becomes Coins");
            lore.add("&7at its listed item value.");
        } else {
            lore.add("&7Duplicate protection: &foff");
        }
        lore.add(service.coinBoostPercent(player) > 0
                ? "&7Coin Boost: &a+"
                        + ChanceGuiUtil.pct(
                                service.coinBoostPercent(player))
                        + "% &7on Coins"
                : "&7Coin Boost: &foff");
        lore.add("");
        lore.add(tierFooter(tier));
        inv.setItem(4, ChanceGuiUtil.icon(tier.icon, tierTitle(tier),
                lore.toArray(new String[0])));
    }

    private ItemStack lootIcon(Player player, ChanceConfig.Tier tier,
                               ChanceCatalog.Loot loot) {
        Material material = loot.material == null
                ? Material.GOLD_INGOT : loot.material;
        // Config loot lore; the won marker lives only on the
        // result centre icon (one YOU WON per page), never here.
        double chancePct = crates.chancePercentFor(player, tier, loot);
        long price = crates.keyPrice(player, tier);
        double value = crates.valueFor(player, loot);
        java.util.List<String> lore = ChanceGuiUtil.fillLines(
                settings().crateLootLore,
                "chance", ChanceGuiUtil.pct(chancePct),
                "one-in", ChanceCrateMath.formatOneInX(
                        chancePct / 100.0),
                "coins", CoinMath.format(crates.coinsFor(player, loot)),
                "value", ChanceCrateMath.formatDecimal(value),
                "key-price", CoinMath.format(price),
                "net", ChanceCrateMath.formatSigned(
                        Math.round(value) - price),
                "rarity", loot.rarity,
                "amount", String.valueOf(loot.amount),
                "reward", crates.displayName(player, loot),
                "tier", plain(tier.name),
                "player", player.getName());
        if (!ChanceGuiUtil.usesPlaceholder(
                settings().crateLootLore, "one-in")) {
            lore.add(ChanceLore.chanceLine("Chance",
                    ChanceGuiUtil.pct(chancePct),
                    ChanceCrateMath.formatOneInX(chancePct / 100.0)));
        }
        if (!ChanceGuiUtil.usesPlaceholder(
                settings().crateLootLore, "key-price")) {
            lore.addAll(ChanceLore.coinsLines(
                    value > price ? "Beats key price"
                            : "Below key price",
                    CoinMath.format(price)));
        }
        lore.add("");
        lore.add(ChanceLore.footer(
                ChanceGuiUtil.rarityColor(loot.rarity),
                loot.rarity + " \u00b7 CRATE LOOT"));
        ItemStack stack = ChanceGuiUtil.icon(material,
                ChanceGuiUtil.rarityColor(loot.rarity) + "&l"
                        + crates.displayName(player, loot),
                lore.toArray(new String[0]));
        // Count 1 standard: loot amount is in the lore.
        return stack;
    }

    private ItemStack openIcon(Player player, ChanceConfig.Tier tier,
                               boolean again) {
        int keys = crates.countKeys(player, tier.id);
        if (keys <= 0) {
            java.util.List<String> noKeysLore =
                    ChanceGuiUtil.fillLines(
                            settings().crateNoKeysLore,
                            cratePairs(player, tier));
            noKeysLore.add("&7Buy a key below,");
            noKeysLore.add("&7exchange, or earn more.");
            noKeysLore.add("");
            noKeysLore.add(tierFooter(tier));
            return ChanceGuiUtil.icon(
                    settings().crateOpenDisabledMaterial,
                    ChanceText.apply(settings().crateNoKeysName,
                            cratePairs(player, tier)),
                    noKeysLore.toArray(new String[0]));
        }
        java.util.List<String> openLore = ChanceGuiUtil.fillLines(
                settings().crateOpenLore, cratePairs(player, tier));
        // Click lines belong last, once: drop any template click
        // line, then append shift + click in that order. The
        // average prize lives on the buy card only, never twice
        // on this page, so an old template line is dropped too.
        java.util.Iterator<String> it = openLore.iterator();
        boolean hasCost = false;
        while (it.hasNext()) {
            String plain = ChanceText.strip(
                    ChanceText.color(it.next()))
                    .toLowerCase(java.util.Locale.ROOT);
            if (plain.contains("cost")) hasCost = true;
            if (plain.contains("click")
                    || plain.contains("average prize")) {
                it.remove();
            }
        }
        if (!hasCost) {
            openLore.add(0, "&7Cost: &d1 " + plain(tier.keyName));
            openLore.add(1, "&7Keys left after: &d" + (keys - 1));
        }
        openLore.add("&eShift-click: open &f"
                + Math.min(10, keys) + " &eat once");
        openLore.add("&e\u25b6 Click to open");
        openLore.add("");
        openLore.add(tierFooter(tier));
        return ChanceGuiUtil.icon(settings().crateOpenMaterial,
                ChanceText.apply(again
                        ? settings().crateOpenAgainName
                        : settings().crateOpenName,
                        cratePairs(player, tier)),
                openLore.toArray(new String[0]));
    }

    /** Buy keys: the one card on this page with the average
     *  prize, average return, beat-key and jackpot chances. */
    private ItemStack buyIcon(Player player, ChanceConfig.Tier tier) {
        long price = crates.keyPrice(player, tier);
        double averageReturn = price > 0
                ? crates.pityEvFor(player, tier) / price * 100.0 : 0.0;
        double beatKey = crates.profitHitPercent(player, tier);
        double jackpot = crates.jackpotChancePercent(tier);
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        lore.addAll(ChanceLore.coinsLines("Price",
                CoinMath.format(price)));
        lore.addAll(ChanceLore.coinsLines("Average prize",
                ChanceCrateMath.formatEv(
                        crates.pityEvFor(player, tier))));
        lore.add(ChanceLore.averageReturnLine(
                ChanceGuiUtil.pct(averageReturn)));
        lore.add(ChanceLore.chanceLine("Beat key price",
                ChanceGuiUtil.pct(beatKey),
                ChanceCrateMath.formatOneInX(beatKey / 100.0)));
        lore.add(ChanceLore.chanceLine("Jackpot",
                ChanceGuiUtil.pct(jackpot),
                ChanceCrateMath.formatOneInX(jackpot / 100.0)));
        lore.add("&cPrice is above average prize.");
        lore.add("&cYou expect to lose on average.");
        lore.add("&7Bought keys keep buy-time");
        lore.add("&7coin reward scaling.");
        lore.add("&e\u25b6 Click: buy 1 key");
        lore.add("&eShift-click: buy 10 keys");
        lore.addAll(ChanceLore.coinsLines("Total for 10",
                CoinMath.format(price * 10L)));
        lore.add("");
        lore.add(tierFooter(tier));
        return ChanceGuiUtil.icon(Material.GOLD_NUGGET,
                ChanceLore.tierColor(tier.id) + "&lBuy "
                        + plain(tier.keyName),
                lore.toArray(new String[0]));
    }

    private void exchangeIcons(Player player, Inventory inv,
                               ChanceConfig.Tier tier) {
        inv.setItem(EXCHANGE_INFO_SLOT, ChanceGuiUtil.icon(
                Material.BOOK, "&b&lKey Exchange",
                "&7" + config().upgradeCost
                        + " lower keys make 1 higher",
                "&71 higher key makes "
                        + config().downgradeYield + " lower",
                "&7Both ways lose average value.",
                "&eShift-click: &7exchange 10",
                "",
                ChanceLore.footer("&b", "KEY EXCHANGE")));
        ChanceConfig.Tier above = crates.tierAbove(tier);
        ChanceConfig.Tier below = crates.tierBelow(tier);
        if (above != null) {
            int have = crates.countKeys(player, tier.id);
            inv.setItem(UPGRADE_SLOT, ChanceGuiUtil.icon(
                    Material.ANVIL, "&b&lUpgrade Keys",
                    "&7Trade &f" + config().upgradeCost + "x",
                    ChanceLore.tierColor(tier.id)
                            + plain(tier.keyName),
                    "&7for &f1x",
                    ChanceLore.tierColor(above.id)
                            + plain(above.keyName),
                    "&7You have: &d" + have + "&7/&f"
                            + config().upgradeCost,
                    have >= config().upgradeCost
                            ? "&e\u25b6 Click: upgrade"
                            : "&c\u2716 Not enough keys",
                    have >= config().upgradeCost
                            ? "&eShift-click: upgrade 10"
                            : "&7Earn or buy more keys",
                    "",
                    ChanceLore.footer("&b", "KEY EXCHANGE")));
        }
        if (below != null) {
            int have = crates.countKeys(player, tier.id);
            inv.setItem(DOWNGRADE_SLOT, ChanceGuiUtil.icon(
                    Material.GRINDSTONE, "&b&lDowngrade Key",
                    "&7Trade &f1x",
                    ChanceLore.tierColor(tier.id)
                            + plain(tier.keyName),
                    "&7for &f" + config().downgradeYield + "x",
                    ChanceLore.tierColor(below.id)
                            + plain(below.keyName),
                    "&7You have: &d" + have,
                    have >= 1 ? "&e\u25b6 Click: downgrade"
                            : "&c\u2716 No key to downgrade",
                    have >= 1 ? "&eShift-click: downgrade 10"
                            : "&7Earn or buy a key",
                    "",
                    ChanceLore.footer("&b", "KEY EXCHANGE")));
        }
    }

    // ---------- animation + result ----------
    private void animate(final Player player,
                         final CrateTierService.OpenResult result,
                         final boolean fromMenu) {
        cancelTask(player.getUniqueId());
        final ChanceConfig.Tier tier = result.tier;
        final Holder holder = new Holder();
        holder.page = "anim"; holder.fromMenu = fromMenu;
        holder.tierId = tier.id;
        holder.result = result;
        final Inventory inv = create(holder, 54,
                pageTitle(player, "crate-anim", tier));
        ChanceGuiUtil.fill(inv, settings());
        lootRow(player, inv, tier);
        header(player, inv, tier);
        // Nav stays live mid-spin: Back/Close pay the pending
        // reward exactly once, same as closing with Esc.
        ChanceGuiUtil.nav(inv, plain(tier.name), settings());
        player.openInventory(inv);
        final List<ChanceCatalog.Loot> loot = crates.loot(tier);
        final double[] spinChances = new double[loot.size()];
        for (int i = 0; i < loot.size(); i++) {
            // Pity open: frames sample rare+ only, like the roll.
            spinChances[i] = result.pityUsed
                    && !ChanceMath.isRarePlus(loot.get(i).rarity)
                    ? 0.0 : loot.get(i).chance;
        }
        final int steps = Math.max(1, settings().crateAnimSteps);
        final int[] step = {0};
        final int[] taskId = new int[1];
        taskId[0] = Bukkit.getScheduler().runTaskTimer(plugin,
                new Runnable() {
            public void run() {
                if (!player.isOnline()) {
                    cancelTask(player.getUniqueId());
                    return;
                }
                step[0]++;
                if (step[0] > steps) {
                    cancelTask(player.getUniqueId());
                    showResult(player, result, fromMenu);
                    return;
                }
                // Weighted by true chance: the jackpot icon shows
                // at its real rate, never 1-in-8.
                int spinIndex = loot.isEmpty() ? -1
                        : ChanceMath.weightedSpinIndex(spinChances,
                                random.nextDouble());
                ChanceCatalog.Loot spin = spinIndex < 0 ? result.loot
                        : loot.get(spinIndex);
                Material material = spin.material == null
                        ? Material.GOLD_INGOT : spin.material;
                inv.setItem(CENTER, ChanceGuiUtil.icon(material,
                        ChanceGuiUtil.rarityColor(spin.rarity) + "&l"
                                + crates.displayName(player, spin),
                        ChanceText.apply(
                                settings().crateRollingLine,
                                cratePairs(player, tier))));
                service.playSound(player, "crate-spin");
            }
        }, 0L, Math.max(1L, settings().crateAnimPeriodTicks)).getTaskId();
        tasks.put(player.getUniqueId(), Integer.valueOf(taskId[0]));
    }

    private void showResult(Player player,
                            CrateTierService.OpenResult result,
                            boolean fromMenu) {
        // Pay exactly once, then show the result. The result page
        // is the message; no duplicate chat line. Celebration
        // (YOU WON + level-up sound in givePending) only when the
        // value beat the key price; plain Result otherwise.
        service.suppressNextWonChat(player);
        crates.finishOpen(player);
        ChanceConfig.Tier tier = result.tier;
        Holder holder = new Holder();
        holder.page = "result"; holder.fromMenu = fromMenu;
        holder.tierId = tier.id;
        holder.result = result;
        Inventory inv = create(holder, 54,
                pageTitle(player, "crate-result", tier));
        ChanceGuiUtil.fill(inv, settings());
        lootRow(player, inv, tier);
        header(player, inv, tier);
        Material material = result.loot.material == null
                ? Material.GOLD_INGOT : result.loot.material;
        double chancePct = result.pityUsed
                ? pityChancePercent(tier, result.loot)
                : crates.chancePercent(tier, result.loot);
        String[] wonPairs = {
                "chance", ChanceGuiUtil.pct(chancePct),
                "one-in", ChanceCrateMath.formatOneInX(
                        chancePct / 100.0),
                "coins", CoinMath.format(
                        crates.coinsFor(player, result.loot)),
                "value", CoinMath.format(result.value),
                "key-price", CoinMath.format(result.keyPrice),
                "net", ChanceCrateMath.formatSigned(
                        result.value - result.keyPrice),
                "session-net", service.sessionNetText(
                        player.getUniqueId()),
                "today-net", service.netTodayText(player.getUniqueId()),
                "rarity", result.loot.rarity,
                "amount", String.valueOf(result.loot.amount),
                "reward", result.displayName,
                "keys", String.valueOf(
                        crates.countKeys(player, tier.id)),
                "tier", plain(tier.name),
                "player", player.getName()};
        java.util.List<String> template = result.profit
                ? settings().crateWonLore : settings().cratePlainLore;
        java.util.List<String> wonLore = ChanceGuiUtil.fillLines(
                template, wonPairs);
        if (!result.profit) {
            // No false win: strip any YOU WON a custom plain
            // template (or an old won template) might carry.
            java.util.Iterator<String> it = wonLore.iterator();
            while (it.hasNext()) {
                String line = it.next();
                if (ChanceText.strip(ChanceText.color(line))
                        .toUpperCase(java.util.Locale.ROOT)
                        .contains("YOU WON")) {
                    it.remove();
                }
            }
            boolean plainSeen = false;
            for (String line : wonLore) {
                if (ChanceText.strip(ChanceText.color(line))
                        .trim().equalsIgnoreCase("Result")) {
                    plainSeen = true;
                }
            }
            if (!plainSeen) {
                wonLore.add(0, ChanceText.apply(
                        settings().cratePlainLoreLine, wonPairs));
            }
        } else {
            boolean wonSeen = false;
            java.util.Iterator<String> wonIt = wonLore.iterator();
            while (wonIt.hasNext()) {
                String line = wonIt.next();
                if (ChanceText.strip(ChanceText.color(line))
                        .toUpperCase(java.util.Locale.ROOT)
                        .contains("YOU WON")) {
                    if (wonSeen) wonIt.remove();
                    wonSeen = true;
                }
            }
            if (!wonSeen) {
                wonLore.add(0, ChanceText.apply(
                        settings().crateWonLoreLine, wonPairs));
            }
        }
        if (!ChanceGuiUtil.usesPlaceholder(template, "one-in")) {
            wonLore.add(ChanceLore.chanceLine("Chance",
                    ChanceGuiUtil.pct(chancePct),
                    ChanceCrateMath.formatOneInX(chancePct / 100.0)));
        }
        if (!ChanceGuiUtil.usesPlaceholder(template, "key-price")) {
            wonLore.addAll(ChanceLore.coinsLines("Value",
                    CoinMath.format(result.value)));
            wonLore.addAll(ChanceLore.coinsLines("Key price",
                    CoinMath.format(result.keyPrice)));
            wonLore.addAll(ChanceLore.coinsLines("Net",
                    ChanceCrateMath.formatSigned(
                            result.value - result.keyPrice), "&f"));
        }
        if (result.pityUsed) {
            wonLore.add("&d\u2714 Pity was used.");
        }
        if (result.duplicateConverted) {
            wonLore.addAll(ChanceLore.coinsLines("Duplicate became",
                    "+" + CoinMath.format(result.conversionCoins)));
        }
        wonLore.add("");
        wonLore.add(ChanceLore.footer(
                ChanceGuiUtil.rarityColor(result.loot.rarity),
                result.loot.rarity + " \u00b7 CRATE LOOT"));
        inv.setItem(CENTER, ChanceGuiUtil.icon(material,
                ChanceGuiUtil.rarityColor(result.loot.rarity) + "&l"
                        + result.displayName,
                wonLore.toArray(new String[0])));
        inv.setItem(OPEN_SLOT, openIcon(player, tier, true));
        ChanceGuiUtil.nav(inv, plain(tier.name), settings());
        player.openInventory(inv);
        service.maybeRealityCheck(player, result.playsBefore);
        if (settings().crateAutoReopen
                && crates.countKeys(player, tier.id) > 0) {
            final Holder resultHolder = holder;
            Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
                public void run() {
                    if (!player.isOnline()) return;
                    Inventory top = player.getOpenInventory()
                            .getTopInventory();
                    // Only if still on this exact result page.
                    if (top != null
                            && top.getHolder() == resultHolder) {
                        openTier(player, tier.id, fromMenu);
                    }
                }
            }, Math.max(1L, settings().crateAutoReopenDelayTicks));
        }
    }

    /** Renormalised rare+ chance percent (pity result odds). */
    private double pityChancePercent(ChanceConfig.Tier tier,
                                     ChanceCatalog.Loot entry) {
        double rareSum = 0.0;
        for (ChanceCatalog.Loot l : crates.loot(tier)) {
            if (ChanceMath.isRarePlus(l.rarity)) rareSum += l.chance;
        }
        return ChanceCrateMath.chancePercent(entry.chance, rareSum);
    }

    private void cancelTask(UUID uuid) {
        Integer taskId = tasks.remove(uuid);
        if (taskId != null) {
            Bukkit.getScheduler().cancelTask(taskId.intValue());
        }
    }

    /** Reload/disable: stop animations, pay any pending reward. */
    public void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            cancelTask(player.getUniqueId());
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof Holder) {
                crates.finishOpen(player);
                player.closeInventory();
            }
        }
        tasks.clear();
    }

    // ---------- clicks ----------
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top == null || !(top.getHolder() instanceof Holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        if (event.getClick() != ClickType.LEFT
                && event.getClick() != ClickType.RIGHT
                && event.getClick() != ClickType.SHIFT_LEFT
                && event.getClick() != ClickType.SHIFT_RIGHT) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= top.getSize()) return;
        Player player = (Player) event.getWhoClicked();
        Holder holder = (Holder) top.getHolder();
        // Close barrier 53 everywhere (mid-spin the close handler
        // pays the pending reward exactly once).
        if (slot == LotusRouter.CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if ("hub".equals(holder.page)) {
            if (slot == LotusRouter.BACK_SLOT) {
                LotusRouter.openMenu(player);
                return;
            }
            for (int i = 0; i < TIER_SLOTS.length; i++) {
                if (slot == TIER_SLOTS[i]) {
                    if (!config().tier(ChanceConfig.TIER_IDS[i])
                            .enabled) {
                        service.send(player, "feature-disabled");
                        service.playSound(player, "error");
                        return;
                    }
                    openTier(player, ChanceConfig.TIER_IDS[i],
                            holder.fromMenu);
                    return;
                }
            }
            return;
        }
        ChanceConfig.Tier tier = config().tier(holder.tierId);
        if ("anim".equals(holder.page)) {
            // Only Back acts mid-spin: pay, then the tier page.
            if (slot == LotusRouter.BACK_SLOT) {
                cancelTask(player.getUniqueId());
                crates.finishOpen(player);
                if (holder.result != null) {
                    service.maybeRealityCheck(player,
                            holder.result.playsBefore);
                }
                openTier(player, tier.id, holder.fromMenu);
            }
            return;
        }
        if (slot == LotusRouter.BACK_SLOT) {
            // Tier backs to the hub; result backs to its tier.
            if ("result".equals(holder.page)) {
                openTier(player, tier.id, holder.fromMenu);
            } else {
                openHub(player, holder.fromMenu);
            }
        } else if (slot == BUY_SLOT) {
            boolean shift = event.getClick() == ClickType.SHIFT_LEFT
                    || event.getClick() == ClickType.SHIFT_RIGHT;
            crates.buyKeys(player, tier, shift ? 10 : 1);
            openTier(player, tier.id, holder.fromMenu);
        } else if (slot == OPEN_SLOT) {
            boolean shift = event.getClick() == ClickType.SHIFT_LEFT
                    || event.getClick() == ClickType.SHIFT_RIGHT;
            if (shift) {
                crates.openMany(player, tier, 10);
                openTier(player, tier.id, holder.fromMenu);
                return;
            }
            CrateTierService.OpenResult result = crates.open(player, tier);
            if (result != null) animate(player, result, holder.fromMenu);
            else openTier(player, tier.id, holder.fromMenu);
        } else if (slot == UPGRADE_SLOT
                && crates.tierAbove(tier) != null) {
            boolean shift = event.getClick() == ClickType.SHIFT_LEFT
                    || event.getClick() == ClickType.SHIFT_RIGHT;
            crates.upgradeKeys(player, tier, shift ? 10 : 1);
            openTier(player, tier.id, holder.fromMenu);
        } else if (slot == DOWNGRADE_SLOT
                && crates.tierBelow(tier) != null) {
            boolean shift = event.getClick() == ClickType.SHIFT_LEFT
                    || event.getClick() == ClickType.SHIFT_RIGHT;
            crates.downgradeKeys(player, tier, shift ? 10 : 1);
            openTier(player, tier.id, holder.fromMenu);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top != null && top.getHolder() instanceof Holder) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        Inventory top = event.getInventory();
        if (top == null || !(top.getHolder() instanceof Holder)) return;
        if (!(event.getPlayer() instanceof Player)) return;
        Player player = (Player) event.getPlayer();
        Holder holder = (Holder) top.getHolder();
        if ("anim".equals(holder.page)) {
            // Closed mid-spin: stop and pay the pending reward now.
            cancelTask(player.getUniqueId());
            crates.finishOpen(player);
            if (holder.result != null) {
                service.maybeRealityCheck(player,
                        holder.result.playsBefore);
            }
        }
    }

    @EventHandler
    public void onJoinReloreKeys(PlayerJoinEvent event) {
        org.bukkit.entity.Player player = event.getPlayer();
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            ItemStack stack = contents[i];
            if (!crates.isAnyKey(stack)) continue;
            String tierId = crates.keyTier(stack);
            ChanceConfig.Tier tier = tierId == null ? null
                    : crates.config().tier(tierId);
            if (tier == null) tier = crates.config().tier("common");
            if (tier == null) continue;
            ItemStack fresh = crates.keyItem(tier,
                    crates.snapshotOf(stack));
            fresh.setAmount(stack.getAmount());
            contents[i] = fresh;
        }
        player.getInventory().setContents(contents);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        // Pending reward stays persisted; join pays it exactly once.
        cancelTask(event.getPlayer().getUniqueId());
        crates.forget(event.getPlayer().getUniqueId());
    }

}
