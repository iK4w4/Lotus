package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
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
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Gambling GUI (/lotus gamble): hub with the five games,
 * per-game choice page with bet presets, spin animation
 * with sounds, result page, and a stats page (plays / wins /
 * not won / wagered / returned / net per game and total).
 *
 * Every game icon shows the exact win chance, payout multiplier
 * and average return for the currently selected bet, computed by
 * the same ChanceMath functions that settle the bet, so lore can
 * never promise a different number. Difficulty never scales bets
 * or payouts; the hub says so.
 *
 * Navigation (docs/GUI-STANDARD.md): Back arrow 45 (game/stats ->
 * hub, result -> hub, animation -> game, hub -> Menu), Close 53;
 * hub games spaced 20/22/24/30/32, Stats 37, Daily Limits 40,
 * Jackpot Pool 43, Legend 49. Game choices 11/15 (slots reels
 * 11/13/15 + Spin 22, roulette 11/13/15, jackpot 13), Your Bet
 * 22 (not slots), percent row 27, fixed row 36. Every card has a
 * distinct material; selected presets keep theirs, turn green.
 * Percent selection recomputes from the live balance; fixed
 * selection stores the amount and clears the percent.
 * High variance:
 * most plays lose the whole bet, rare plays win huge; the
 * average return is shown plain on every game icon.
 * the holder carries the opened-from-menu flag through every page.
 * Closing the GUI or disconnecting mid-animation settles the
 * journal immediately (exactly once); joining recovers any funded
 * journal row left by a crash. Click policy matches ShopGui:
 * every click/drag cancelled, only plain left/right clicks act.
 */
public final class GambleGui implements Listener {
    static final class Holder implements InventoryHolder {
        String page; // hub | game | anim | result | stats
        String game;
        boolean fromMenu;
        GambleService.PlacedBet placed;
        Inventory inventory;
        public Inventory getInventory() { return inventory; }
    }

    static final int[] GAME_SLOTS = {20, 22, 24, 30, 32}; // spaced, same as mod
    // Hub info row only (bet selection lives on game pages, once):
    // Stats 37 / Daily Limits 40 / Jackpot Pool 43, Legend 49.
    static final int STATS_SLOT = 37;
    static final int DAILY_SLOT = 40;
    static final int POOL_SLOT = 43;
    private static final int CHOICE_A_SLOT = 11;
    private static final int CHOICE_B_SLOT = 15;
    // Coin Flip page: one Heads button (11), one Tails button
    // (15), Your Bet centre (22), bet presets below. No duplicate
    // buttons on any page.
    static final int[] COIN_HEADS_SLOTS = {11};
    static final int[] COIN_TAILS_SLOTS = {15};
    static final int COIN_PCT_ROW = 27;
    static final int COIN_FIXED_ROW = 36;
    /** Same failed bet inside this window = one error message. */
    static final long ERROR_DEDUPE_MS = 1000L;
    private static final int SPIN_SLOT = 13;
    private static final int GAME_INFO_SLOT = 22;
    private static final int[] REEL_SLOTS = {11, 13, 15};
    private static final int RESULT_CENTER = 22;
    private static final int AGAIN_SLOT = 40; // Back 45 = hub

    private static final Material[] SLOT_MATERIALS = {
            Material.APPLE, Material.GOLDEN_CARROT, Material.BELL,
            Material.ALLIUM};
    /** Distinct material per fixed-preset rank (selected = green
     *  name + check lore, material never swaps to a duplicate). */
    static final Material[] FIXED_PRESET_MATERIALS = {
            Material.IRON_NUGGET, Material.GOLD_NUGGET,
            Material.IRON_INGOT, Material.GOLD_INGOT,
            Material.EMERALD, Material.DIAMOND,
            Material.NETHERITE_INGOT};
    /** Distinct material per percent-preset rank. */
    static final Material[] PCT_PRESET_MATERIALS = {
            Material.LIGHT_BLUE_DYE, Material.BLUE_DYE,
            Material.PURPLE_DYE, Material.MAGENTA_DYE,
            Material.PINK_DYE, Material.RED_DYE,
            Material.ORANGE_DYE};

    /** One distinct icon material per game, hub/stats/header. */
    static Material gameMaterial(String game) {
        if (ChanceMath.GAME_COINFLIP.equals(game)) {
            return Material.SUNFLOWER;
        }
        if (ChanceMath.GAME_DICE.equals(game)) return Material.BONE;
        if (ChanceMath.GAME_SLOTS.equals(game)) return Material.BELL;
        if (ChanceMath.GAME_ROULETTE.equals(game)) {
            return Material.TARGET;
        }
        return Material.BEACON; // jackpot (pool card is nether star)
    }
    private static final String[] SLOT_NAMES = {
            "&c&lCherry", "&e&lLemon", "&6&lBell", "&d&lLotus"};

    private final LotusChancePlugin plugin;
    private final ChanceService service;
    private final GambleService gamble;
    private final Map<UUID, Integer> tasks = new HashMap<UUID, Integer>();
    private final Map<UUID, Long> bets = new HashMap<UUID, Long>();
    /** Percent-of-balance selection, stored as the percent itself:
     *  the bet amount recomputes from the live balance on every
     *  open/play, so 10% stays selected (and stays 10%) after a
     *  win AND after a loss. Storing only the amount broke this:
     *  10% is the max bet, a win raised the max above the stale
     *  amount (selection lost), a loss clamped back to 10%. */
    private final Map<UUID, Double> betPercent =
            new HashMap<UUID, Double>();
    private final Map<UUID, Long> animating = new HashMap<UUID, Long>();
    private final Map<UUID, String> lastErrorKey =
            new HashMap<UUID, String>();
    private final Map<UUID, Long> lastErrorAt =
            new HashMap<UUID, Long>();
    private final Random random = new Random();

    public GambleGui(LotusChancePlugin plugin, ChanceService service,
                     GambleService gamble) {
        this.plugin = plugin;
        this.service = service;
        this.gamble = gamble;
    }

    private ChanceConfig config() { return gamble.config(); }

    private long bet(Player player) {
        Double pct = betPercent.get(player.getUniqueId());
        if (pct != null) {
            long amount = percentAmount(player, pct.doubleValue());
            if (amount > 0) {
                bets.put(player.getUniqueId(), Long.valueOf(amount));
                return amount;
            }
        }
        Long bet = bets.get(player.getUniqueId());
        if (bet != null) return bet.longValue();
        long def = config().betPresets.size() > 1
                ? config().betPresets.get(1).longValue() : 100L;
        bets.put(player.getUniqueId(), Long.valueOf(def));
        return def;
    }

    /**
     * Fixed presets this player may place in EVERY game, highest
     * 7: capped at the common max bet (smallest effective max
     * across enabled games), never one game's max. A preset the
     * hub shows is always placeable; if every configured preset
     * is over the common max, the clamped common max shows alone.
     */
    private java.util.List<Long> visiblePresets(Player player) {
        long max = gamble.commonMaxBet(player);
        java.util.List<Long> out = new java.util.ArrayList<Long>();
        for (Long preset : config().betPresets) {
            if (preset.longValue() <= max) out.add(preset);
        }
        if (out.isEmpty()) {
            long only = ChanceMath.clampBet(
                    config().betPresets.isEmpty() ? 100L
                            : config().betPresets.get(0).longValue(),
                    100L, max, 20L);
            out.add(Long.valueOf(only));
        }
        while (out.size() > 7) out.remove(0);
        return out;
    }

    /** Stored bet clamped to what every game accepts (hub range). */
    private long clampedHubBet(Player player) {
        long clamped = ChanceMath.clampBet(bet(player), 100L,
                gamble.commonMaxBet(player), 20L);
        bets.put(player.getUniqueId(), Long.valueOf(clamped));
        return clamped;
    }

    /** Bet +/- step scales with the bet (10%, min 100, step 20). */
    static long betStep(long bet) {
        long step = Math.max(100L, bet / 10L);
        return step / 20L * 20L;
    }

    /** First slot of a centred preset row (max 7 shown). */
    static int presetRowStart(int row, int count) {
        int n = Math.max(0, Math.min(count, 7));
        return row + (9 - n) / 2;
    }

    static boolean inSlots(int[] slots, int slot) {
        for (int s : slots) if (s == slot) return true;
        return false;
    }

    /**
     * True when this exact failed bet (game+choice+amount) was
     * already messaged inside the dedupe window: a double-click
     * must not print the same error twice.
     */
    static boolean duplicateError(String lastKey, long lastAtMs,
                                  String key, long nowMs) {
        return key != null && key.equals(lastKey)
                && nowMs - lastAtMs >= 0L
                && nowMs - lastAtMs < ERROR_DEDUPE_MS;
    }

    /**
     * Percent-of-balance preset amount (0 = balance too low),
     * capped at the common max bet so it places in every game.
     */
    private long percentAmount(Player player, double pct) {
        return ChanceMath.percentBet(gamble.balance(player), pct,
                20L, 100L, gamble.commonMaxBet(player));
    }

    private ItemStack percentPresetIcon(Player player, long bet,
                                        double pct, int index) {
        long amount = percentAmount(player, pct);
        Double sel = betPercent.get(player.getUniqueId());
        boolean selected = sel != null
                && Math.abs(sel.doubleValue() - pct) < 0.0001;
        if (selected && amount > 0) amount = bet; // game-min clamp
        Material material = PCT_PRESET_MATERIALS[Math.max(0,
                Math.min(index, PCT_PRESET_MATERIALS.length - 1))];
        long balance = gamble.balance(player);
        boolean exact = amount > 0 && balance > 0
                && Math.abs(amount * 100.0 / balance - pct) < 0.05;
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        if (amount > 0) {
            lore.addAll(ChanceLore.coinsLines("Bet",
                    CoinMath.format(amount)));
        } else {
            lore.add("&c\u2716 Balance too low");
        }
        lore.add(exact ? "&7Stays " + ChanceGuiUtil.pct(pct)
                        + "% after a win or loss"
                : "&7Smallest/largest bet applies");
        lore.add(selected ? "&a\u2714 Selected bet"
                : amount > 0 ? "&e\u25b6 Click to bet this"
                        : "&7Earn Coins first");
        return ChanceGuiUtil.icon(material,
                (selected ? "&a&l" : "&6&l")
                        + ChanceGuiUtil.pct(pct) + "% of balance",
                lore.toArray(new String[0]));
    }

    private ItemStack fixedPresetIcon(Player player, long bet,
                                      long preset, int index) {
        boolean selected = !betPercent.containsKey(player.getUniqueId())
                && preset == bet;
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        if (preset > gamble.balance(player)) {
            lore.add("&c\u2716 Over your balance");
            lore.addAll(ChanceLore.coinsLines("Balance",
                    CoinMath.format(gamble.balance(player))));
        }
        lore.add("&7Fixed amount.");
        lore.add(selected ? "&a\u2714 Selected bet"
                : "&e\u25b6 Click to bet this");
        Material material = FIXED_PRESET_MATERIALS[Math.max(0,
                Math.min(index, FIXED_PRESET_MATERIALS.length - 1))];
        return ChanceGuiUtil.icon(material,
                (selected ? "&a&l" : "&6&l")
                        + CoinMath.format(preset) + " Coins",
                lore.toArray(new String[0]));
    }

    /** Centred percent + fixed preset rows on a game page. */
    private void presetRows(Player player, Inventory inv, long bet) {
        int pctCount = Math.min(7,
                config().betPresetsPercent.size());
        int pctStart = presetRowStart(COIN_PCT_ROW, pctCount);
        for (int i = 0; i < pctCount; i++) {
            inv.setItem(pctStart + i, percentPresetIcon(player, bet,
                    config().betPresetsPercent.get(i).doubleValue(),
                    i));
        }
        java.util.List<Long> visible = visiblePresets(player);
        int fixedStart = presetRowStart(COIN_FIXED_ROW,
                visible.size());
        for (int i = 0; i < visible.size(); i++) {
            inv.setItem(fixedStart + i, fixedPresetIcon(player, bet,
                    visible.get(i).longValue(), i));
        }
    }

    private Inventory create(Holder holder, int size, String title) {
        holder.inventory = Bukkit.createInventory(
                holder, size, ChanceText.color(title));
        return holder.inventory;
    }

    /**
     * Config title (gui.titles.gamble); {game} {player} fill,
     * otherwise the page suffix (game name / Stats) is appended.
     */
    private String pageTitle(Player player, String suffix,
                             String game) {
        return ChanceGuiUtil.title(service.settings(), "gamble",
                "&c&l\u2726 GAMBLE \u2726", suffix,
                "game", game == null ? "" : GambleService.gameName(game),
                "player", player.getName());
    }

    private void sound(Player player, Sound sound, float pitch) {
        player.playSound(player.getLocation(), sound, 0.7f, pitch);
    }

    // ---------- hub ----------
    public void openHub(Player player) {
        openHub(player, LotusRouter.consumeMenuOrigin(player));
    }

    private void openHub(Player player, boolean fromMenu) {
        if (!gamble.gate(player)) return;
        if (!player.hasPermission("lotus.chance.gamble")) {
            service.send(player, "no-permission");
            return;
        }
        cancelTask(player.getUniqueId());
        Holder holder = new Holder();
        holder.page = "hub"; holder.fromMenu = fromMenu;
        Inventory inv = create(holder, 54,
                pageTitle(player, "", null));
        ChanceGuiUtil.fill(inv, service.settings());
        long bet = clampedHubBet(player);
        String discount = "0";
        io.github.ik4w4.lotus.core.api.LotusCoreApi api =
                io.github.ik4w4.lotus.core.api.LotusCoreApi.get();
        if (api != null) {
            double d = api.level().getDiscountPercent(
                    player.getUniqueId());
            discount = d == Math.floor(d)
                    ? String.valueOf((long) d)
                    : String.valueOf(Math.round(d * 10.0) / 10.0);
        }
        String[] pursePairs = {
                "coins", CoinMath.format(gamble.balance(player)),
                "balance", CoinMath.format(gamble.balance(player)),
                "bet", CoinMath.format(bet),
                "discount", discount,
                "player", player.getName()};
        java.util.List<String> purseLore = ChanceGuiUtil.fillLines(
                service.settings().purseLore, pursePairs);
        if (!ChanceGuiUtil.usesPlaceholder(
                service.settings().purseLore, "bet")) {
            purseLore.addAll(ChanceLore.coinsLines("Bet",
                    CoinMath.format(bet)));
        }
        purseLore.addAll(ChanceLore.coinsLines("Session net",
                service.sessionNetText(player.getUniqueId()), "&f"));
        purseLore.addAll(ChanceLore.coinsLines("Today net",
                service.netTodayText(player.getUniqueId()), "&f"));
        purseLore.add("");
        purseLore.add(ChanceLore.footer("&6", "PURSE · GAMBLE"));
        inv.setItem(4, ChanceGuiUtil.icon(Material.CHEST,
                ChanceText.apply(service.settings().purseName,
                        pursePairs),
                purseLore.toArray(new String[0])));
        for (int i = 0; i < ChanceMath.GAMES.length; i++) {
            inv.setItem(GAME_SLOTS[i],
                    gameIcon(player, ChanceMath.GAMES[i], bet));
        }
        // Bet selection lives on each game page only (same as
        // mod); hub stays clean: games spaced, one info row
        // (Stats / Daily Limits / Jackpot Pool), Legend 49.
        inv.setItem(STATS_SLOT, ChanceGuiUtil.icon(
                Material.KNOWLEDGE_BOOK, "&d&lYour Stats",
                "&7Plays, wins and net result",
                "&7for every game.",
                "&e\u25b6 Click to view",
                "",
                ChanceLore.footer("&d", "GAMBLE · STATS")));
        long netLoss = gamble.dailyNetLoss(player.getUniqueId());
        long wageredToday = gamble.dailyWagered(player.getUniqueId());
        long lossLimit = gamble.effectiveDailyLossLimit(player);
        long wagerLimit = gamble.effectiveDailyWagerLimit(player);
        // Exact used/limit amounts; percent capped at 100 (usage
        // over a shrunken limit shows the exact overage, never a
        // five-digit percent).
        java.util.List<String> dailyLore =
                new java.util.ArrayList<String>();
        if (lossLimit > 0) {
            dailyLore.addAll(ChanceLore.coinsLines("Net loss today",
                    CoinMath.format(netLoss), "&c"));
            dailyLore.addAll(ChanceLore.coinsLines("Loss limit",
                    CoinMath.format(lossLimit), "&f"));
            dailyLore.add("&7Loss limit used: &f"
                    + ChanceGuiUtil.pct(ChanceMath.limitPercent(
                            netLoss, lossLimit)) + "%");
        } else {
            dailyLore.add("&7No daily loss limit.");
        }
        if (wagerLimit > 0) {
            dailyLore.addAll(ChanceLore.coinsLines("Wagered today",
                    CoinMath.format(wageredToday)));
            dailyLore.addAll(ChanceLore.coinsLines("Wager limit",
                    CoinMath.format(wagerLimit), "&f"));
            dailyLore.add("&7Wager limit used: &f"
                    + ChanceGuiUtil.pct(ChanceMath.limitPercent(
                            wageredToday, wagerLimit)) + "%");
        } else {
            dailyLore.add("&7No daily wager limit.");
        }
        long lossOver = ChanceMath.limitOver(netLoss, lossLimit);
        long wagerOver = ChanceMath.limitOver(wageredToday,
                wagerLimit);
        if (lossOver > 0 || wagerOver > 0) {
            dailyLore.addAll(ChanceLore.coinsLines(
                    "Over loss limit by",
                    CoinMath.format(lossOver), "&c"));
            dailyLore.addAll(ChanceLore.coinsLines(
                    "Over wager limit by",
                    CoinMath.format(wagerOver), "&c"));
        } else if (lossLimit > 0 || wagerLimit > 0) {
            dailyLore.addAll(ChanceLore.coinsLines("Loss room left",
                    CoinMath.format(ChanceMath.limitRemaining(
                            netLoss, lossLimit)), "&f"));
            dailyLore.addAll(ChanceLore.coinsLines("Wager room left",
                    CoinMath.format(ChanceMath.limitRemaining(
                            wageredToday, wagerLimit)), "&f"));
        }
        if ((lossOver == 0 && wagerOver == 0)
                && (ChanceMath.limitWarningDue(netLoss, lossLimit,
                        config().limitWarningPercent)
                || ChanceMath.limitWarningDue(wageredToday,
                        wagerLimit,
                        config().limitWarningPercent))) {
            dailyLore.add("&e\u26a0 Near a daily limit");
            dailyLore.add("&7" + ChanceGuiUtil.pct(
                    config().limitWarningPercent) + "% or more used");
        }
        dailyLore.add("&7Limits grow with wealth.");
        dailyLore.addAll(ChanceLore.coinsLines("Counted wealth",
                CoinMath.format(gamble.wealthBasis(player)), "&f"));
        dailyLore.add("");
        dailyLore.add(ChanceLore.footer("&b", "GAMBLE · LIMITS"));
        inv.setItem(DAILY_SLOT, ChanceGuiUtil.icon(Material.CLOCK,
                "&b&lDaily Limits",
                dailyLore.toArray(new String[0])));
        ChanceGuiUtil.legend(inv,
                "&7Most plays lose.",
                "&7Rare plays win huge.",
                "&7Win chance shows percent",
                "&7and 1-in-X odds.",
                "&7Average return: share of",
                "&7bets paid back over time.",
                "&7Below 100% means you",
                "&7expect to lose on average.",
                "&7Jackpot return is live:",
                "&7it moves with the pool.");
        java.util.List<String> poolLore =
                new java.util.ArrayList<String>();
        poolLore.addAll(ChanceLore.coinsLines("Pool",
                CoinMath.format(gamble.jackpotPool())));
        poolLore.add("&7" + ChanceGuiUtil.pct(
                ChanceMath.JACKPOT_POOL_FRACTION * 100.0)
                + "% of each bet feeds it.");
        poolLore.add(ChanceLore.chanceLine("Win chance",
                ChanceGuiUtil.pct(
                        ChanceMath.JACKPOT_WIN_CHANCE * 100.0),
                ChanceCrateMath.formatOneInX(
                        ChanceMath.JACKPOT_WIN_CHANCE)));
        poolLore.add("");
        poolLore.add(ChanceLore.footer("&d", "JACKPOT · GAMBLE"));
        inv.setItem(POOL_SLOT, ChanceGuiUtil.icon(Material.NETHER_STAR,
                "&d&lJackpot Pool",
                poolLore.toArray(new String[0])));
        ChanceGuiUtil.nav(inv, "Menu", service.settings());
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    /** "Win chance: 10% (1 in 10)" from live math. */
    private static String oddsLine(String game) {
        double win = ChanceMath.winChance(game);
        return ChanceLore.chanceLine("Win chance",
                ChanceGuiUtil.pct(win * 100.0),
                ChanceCrateMath.formatOneInX(win));
    }

    /** Bet range, split when the largest bet is huge. */
    private static java.util.List<String> rangeLines(
            long min, long max) {
        java.util.List<String> out =
                new java.util.ArrayList<String>();
        String one = "&7Bet range: &f" + CoinMath.format(min)
                + "-" + CoinMath.format(max);
        if (ChanceLore.visible(one) <= ChanceLore.MAX_WIDTH) {
            out.add(one);
        } else {
            out.add("&7Bet range:");
            out.add("&f" + CoinMath.format(min)
                    + "-" + CoinMath.format(max));
        }
        return out;
    }

    private static String gameFooter(String game) {
        return ChanceLore.footer(ChanceLore.gameColor(game),
                GambleService.gameName(game).toUpperCase(
                        java.util.Locale.ROOT) + " \u00b7 GAMBLE");
    }

    private ItemStack gameIcon(Player player, String game, long bet) {
        boolean enabled = gamble.gameEnabled(game);
        ChanceConfig.Game g = config().game(game);
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        if (ChanceMath.GAME_COINFLIP.equals(game)) {
            lore.add("&7Pick Heads or Tails.");
            lore.add(oddsLine(game));
            lore.addAll(ChanceLore.coinsLines("Pays x"
                    + ChanceGuiUtil.pct(
                            ChanceMath.COINFLIP_MULTIPLIER),
                    CoinMath.format(ChanceMath.payoutFor(bet,
                            ChanceMath.COINFLIP_MULTIPLIER))));
            lore.add("&7Includes streak refunds.");
        } else if (ChanceMath.GAME_DICE.equals(game)) {
            lore.add("&7Exactly 7 or Any Double.");
            lore.add("&7Each wins on 6 of 36 rolls.");
            lore.add(oddsLine(game));
            lore.addAll(ChanceLore.coinsLines("Pays x"
                    + ChanceGuiUtil.pct(ChanceMath.DICE_MULTIPLIER),
                    CoinMath.format(ChanceMath.payoutFor(bet,
                            ChanceMath.DICE_MULTIPLIER))));
        } else if (ChanceMath.GAME_SLOTS.equals(game)) {
            lore.add("&7Three of a kind only.");
            lore.add(oddsLine(game));
            lore.add("&7Cherry pays x"
                    + ChanceGuiUtil.pct(
                            ChanceMath.SLOT_TRIPLE_MULTIPLIERS[0])
                    + ", Lemon x" + ChanceGuiUtil.pct(
                            ChanceMath.SLOT_TRIPLE_MULTIPLIERS[1]));
            lore.add("&7Bell pays x" + ChanceGuiUtil.pct(
                    ChanceMath.SLOT_TRIPLE_MULTIPLIERS[2]));
            lore.add("&7Lotus pays x" + ChanceGuiUtil.pct(
                    ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]));
            lore.add(ChanceLore.chanceLine("Lotus chance",
                    ChanceGuiUtil.pct(
                            ChanceMath.slotJackpotChance() * 100.0),
                    ChanceCrateMath.formatOneInX(
                            ChanceMath.slotJackpotChance())));
            lore.add(ChanceLore.chanceLine("Pair chance",
                    ChanceGuiUtil.pct(
                            ChanceMath.slotPairChance() * 100.0),
                    ChanceCrateMath.formatOneInX(
                            ChanceMath.slotPairChance())));
            lore.add("&7Pairs pay nothing.");
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            lore.add("&7Pick 7, 13 or 21.");
            lore.add("&7One of " + ChanceMath.ROULETTE_NUMBERS
                    + " numbers wins.");
            lore.add(oddsLine(game));
            lore.addAll(ChanceLore.coinsLines("Pays x"
                    + ChanceGuiUtil.pct(
                            ChanceMath.ROULETTE_MULTIPLIER),
                    CoinMath.format(ChanceMath.payoutFor(bet,
                            ChanceMath.ROULETTE_MULTIPLIER))));
        } else {
            lore.add("&7Win the whole pool.");
            lore.add(oddsLine(game));
            lore.add("&7Average return now: &f"
                    + ChanceGuiUtil.pct(
                            gamble.rtpFor(game, bet) * 100.0) + "%");
            lore.add("&7Long-run average: &f"
                    + ChanceGuiUtil.pct(
                            ChanceMath.jackpotLongRunRtp(
                                    gamble.jackpotSeed(), bet)
                                    * 100.0) + "%");
            lore.add("&7Long-run counts the seed.");
        }
        if (!ChanceMath.GAME_JACKPOT.equals(game)) {
            lore.add(ChanceLore.averageReturnLine(
                    ChanceGuiUtil.pct(
                            gamble.rtpFor(game, bet) * 100.0)));
        }
        if (g != null) {
            lore.addAll(ChanceLore.coinsLines("Bet",
                    CoinMath.format(bet)));
            lore.addAll(rangeLines(g.minBet,
                    gamble.effectiveMaxBet(player, game)));
        }
        lore.add(enabled ? "&e\u25b6 Click to play"
                : "&c\u2716 Disabled");
        lore.add("");
        lore.add(gameFooter(game));
        return ChanceGuiUtil.icon(gameMaterial(game),
                enabled ? ChanceLore.gameColor(game) + "&l"
                        + GambleService.gameName(game)
                        : "&8&l" + GambleService.gameName(game),
                lore.toArray(new String[0]));
    }

    // ---------- game page ----------
    private void openGame(Player player, String game, boolean fromMenu) {
        if (!gamble.gate(player)) return;
        cancelTask(player.getUniqueId());
        // Clamp a stale selection into this game's range (10M at a
        // 1M max opens at exactly 1M; 100 at jackpot opens at its
        // 500 min) instead of every choice click being refused.
        long bet = gamble.clampBetForGame(player, game, bet(player));
        bets.put(player.getUniqueId(), Long.valueOf(bet));
        Holder holder = new Holder();
        holder.page = "game"; holder.fromMenu = fromMenu;
        holder.game = game;
        Inventory inv = create(holder, 54, pageTitle(player,
                GambleService.gameName(game), game));
        ChanceGuiUtil.fill(inv, service.settings());
        boolean coinflip = ChanceMath.GAME_COINFLIP.equals(game);
        ChanceConfig.Game gameCfg = config().game(game);
        java.util.List<String> head =
                new java.util.ArrayList<String>();
        head.addAll(ChanceLore.coinsLines("Bet",
                CoinMath.format(bet)));
        head.addAll(ChanceLore.coinsLines("Balance",
                CoinMath.format(gamble.balance(player))));
        if (gameCfg == null) {
            head.add("&7Pick a bet below.");
        } else {
            head.addAll(rangeLines(gameCfg.minBet,
                    gamble.effectiveMaxBet(player, game)));
        }
        head.add("");
        head.add(gameFooter(game));
        inv.setItem(4, ChanceGuiUtil.icon(gameMaterial(game),
                ChanceLore.gameColor(game) + "&l"
                        + GambleService.gameName(game),
                head.toArray(new String[0])));
        if (coinflip) {
            coinFlipPage(player, inv, bet);
        } else if (ChanceMath.GAME_DICE.equals(game)) {
            long payout = ChanceMath.payoutFor(bet,
                    ChanceMath.DICE_MULTIPLIER);
            inv.setItem(CHOICE_A_SLOT, ChanceGuiUtil.icon(
                    Material.WHITE_CONCRETE, "&a&lExactly 7",
                    choiceLore("&7Two dice sum to exactly 7.",
                            bet, payout, game,
                            "&e\u25b6 Click to roll")));
            inv.setItem(CHOICE_B_SLOT, ChanceGuiUtil.icon(
                    Material.BLACK_CONCRETE, "&b&lAny Double",
                    choiceLore(
                            "&7Both dice show the same number.",
                            bet, payout, game,
                            "&e\u25b6 Click to roll")));
        } else if (ChanceMath.GAME_SLOTS.equals(game)) {
            for (int i = 0; i < REEL_SLOTS.length; i++) {
                inv.setItem(REEL_SLOTS[i], ChanceGuiUtil.icon(
                        SLOT_MATERIALS[i], SLOT_NAMES[i],
                        "&7Reel " + (i + 1)));
            }
            java.util.List<String> spin =
                    new java.util.ArrayList<String>();
            spin.addAll(ChanceLore.coinsLines("Bet",
                    CoinMath.format(bet)));
            spin.add("&7Pairs pay nothing.");
            spin.add(oddsLine(game));
            spin.add(ChanceLore.averageReturnLine(
                    ChanceGuiUtil.pct(
                            gamble.rtpFor(game, bet) * 100.0)));
            spin.addAll(ChanceLore.coinsLines("Lotus pays x"
                    + ChanceGuiUtil.pct(
                            ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]),
                    CoinMath.format(ChanceMath.payoutFor(bet,
                            ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]))));
            spin.add(ChanceLore.chanceLine("Lotus chance",
                    ChanceGuiUtil.pct(
                            ChanceMath.slotJackpotChance() * 100.0),
                    ChanceCrateMath.formatOneInX(
                            ChanceMath.slotJackpotChance())));
            spin.add("&e\u25b6 Click to spin");
            spin.add("");
            spin.add(gameFooter(game));
            inv.setItem(GAME_INFO_SLOT, ChanceGuiUtil.icon(
                    Material.EMERALD, "&a&lSpin",
                    spin.toArray(new String[0])));
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            int[] numbers = {7, 13, 21};
            int[] slots = {CHOICE_A_SLOT, SPIN_SLOT, CHOICE_B_SLOT};
            Material[] numberMats = {Material.RED_CONCRETE,
                    Material.BLACK_CONCRETE, Material.GREEN_CONCRETE};
            String[] numberCols = {"&c&l", "&8&l", "&a&l"};
            long payout = ChanceMath.payoutFor(bet,
                    ChanceMath.ROULETTE_MULTIPLIER);
            for (int i = 0; i < numbers.length; i++) {
                inv.setItem(slots[i], ChanceGuiUtil.icon(
                        numberMats[i],
                        numberCols[i] + "Number " + numbers[i],
                        choiceLore(null, bet, payout, game,
                                "&e\u25b6 Click to spin")));
            }
        } else {
            java.util.List<String> enter =
                    new java.util.ArrayList<String>();
            enter.addAll(ChanceLore.coinsLines("Bet",
                    CoinMath.format(bet)));
            enter.addAll(ChanceLore.coinsLines("Win up to",
                    CoinMath.format(gamble.jackpotPool()
                            + ChanceMath.jackpotContribution(bet))));
            enter.add(oddsLine(game));
            enter.add("&e\u25b6 Click to enter");
            enter.add("");
            enter.add(gameFooter(game));
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.BEACON, "&d&lEnter Jackpot",
                    enter.toArray(new String[0])));
        }
        double averageReturn = gamble.rtpFor(game, bet);
        if (!ChanceMath.GAME_SLOTS.equals(game)) {
            java.util.List<String> betLore =
                    new java.util.ArrayList<String>();
            if (ChanceMath.GAME_JACKPOT.equals(game)) {
                betLore.add("&7Average return now: &f"
                        + ChanceGuiUtil.pct(averageReturn * 100.0)
                        + "%");
            } else {
                betLore.add(ChanceLore.averageReturnLine(
                        ChanceGuiUtil.pct(averageReturn * 100.0)));
            }
            betLore.addAll(ChanceLore.coinsLines("Session net",
                    service.sessionNetText(player.getUniqueId()),
                    "&f"));
            if (coinflip) {
                for (String line : streakLines(player, bet)) {
                    betLore.add(line);
                }
            } else {
                betLore.add("&7Pick a choice above.");
            }
            betLore.add("");
            betLore.add(gameFooter(game));
            inv.setItem(GAME_INFO_SLOT, ChanceGuiUtil.icon(
                    Material.NAME_TAG, "&6&lYour Bet",
                    betLore.toArray(new String[0])));
        }
        // Bet presets on every game page (coinflip page already
        // drew them in coinFlipPage): change bet in place, no
        // trip back to the hub, same centred rows everywhere.
        if (!coinflip) presetRows(player, inv, bet);
        ChanceGuiUtil.legend(inv,
                "&7Most plays lose.",
                "&7Rare plays win huge.",
                averageReturn >= 1.0
                        ? "&aThis pool: profit expected"
                        : "&cYou expect to lose",
                averageReturn >= 1.0
                        ? "&aon average at this bet."
                        : "&con average at this bet.");
        ChanceGuiUtil.nav(inv, "Gamble Hub", service.settings());
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    /** One choice card: effect, bet, win, chance, click, footer. */
    private static String[] choiceLore(String effect, long bet,
                                       long payout, String game,
                                       String click) {
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        if (effect != null) lore.add(effect);
        lore.addAll(ChanceLore.coinsLines("Bet",
                CoinMath.format(bet)));
        lore.addAll(ChanceLore.coinsLines("Win",
                CoinMath.format(payout)));
        lore.add(oddsLine(game));
        lore.add(click);
        lore.add("");
        lore.add(gameFooter(game));
        return lore.toArray(new String[0]);
    }

    /**
     * Coin Flip page body: big gold Heads block vs big iron
     * Tails block (every slot clickable, same lore), centre
     * payout card, then percent-of-balance presets (row 27) and
     * fixed presets (row 36). Odds/payout from live ChanceMath:
     * true 50/50 coin, pays x1.90.
     */
    private void coinFlipPage(Player player, Inventory inv, long bet) {
        long payout = ChanceMath.payoutFor(bet,
                ChanceMath.COINFLIP_MULTIPLIER);
        java.util.List<String> side =
                new java.util.ArrayList<String>();
        side.addAll(ChanceLore.coinsLines("Bet",
                CoinMath.format(bet)));
        side.addAll(ChanceLore.coinsLines("Win",
                CoinMath.format(payout)));
        side.add("&7Pays x" + ChanceGuiUtil.pct(
                ChanceMath.COINFLIP_MULTIPLIER) + " your bet.");
        side.addAll(ChanceLore.coinsLines("Profit if you win",
                "+" + CoinMath.format(payout - bet), "&a"));
        side.add(oddsLine(ChanceMath.GAME_COINFLIP));
        side.addAll(ChanceLore.coinsLines("Lose",
                "-" + CoinMath.format(bet), "&c"));
        side.add("&e\u25b6 Click to flip");
        side.add("");
        side.add(gameFooter(ChanceMath.GAME_COINFLIP));
        String[] sideLore = side.toArray(new String[0]);
        inv.setItem(COIN_HEADS_SLOTS[0], ChanceGuiUtil.icon(
                Material.GOLD_BLOCK, "&6&lHEADS", sideLore));
        inv.setItem(COIN_TAILS_SLOTS[0], ChanceGuiUtil.icon(
                Material.IRON_BLOCK, "&f&lTAILS", sideLore));
        presetRows(player, inv, bet);
    }

    /** Streak-protection disclosure for the coin-flip card. */
    private String[] streakLines(Player player, long bet) {
        int threshold = gamble.coinflipStreakThreshold();
        if (threshold <= 0) {
            return new String[]{"&7Streak protection: &foff"};
        }
        int streak = gamble.coinflipStreak(player.getUniqueId());
        long cap = gamble.coinflipRefundCap(
                player.getUniqueId(), bet);
        if (cap > 0) {
            java.util.List<String> lines =
                    new java.util.ArrayList<String>();
            lines.add("&dLoss streak: &f" + streak + "&7/&f"
                    + threshold);
            lines.addAll(ChanceLore.coinsLines("A loss refunds",
                    CoinMath.format(cap)));
            return lines.toArray(new String[0]);
        }
        return new String[]{
                "&7Loss streak: &f" + streak + "&7/&f" + threshold,
                "&7Refund after &f"
                        + Math.max(0, threshold - streak)
                        + " &7more losses"};
    }

    // ---------- stats page ----------
    private void openStats(Player player, boolean fromMenu) {
        Holder holder = new Holder();
        holder.page = "stats"; holder.fromMenu = fromMenu;
        Inventory inv = create(holder, 54,
                pageTitle(player, "Stats", null));
        ChanceGuiUtil.fill(inv, service.settings());
        java.util.List<String> head =
                new java.util.ArrayList<String>();
        head.addAll(ChanceLore.coinsLines("Session net",
                service.sessionNetText(player.getUniqueId()), "&f"));
        head.addAll(ChanceLore.coinsLines("Today net",
                service.netTodayText(player.getUniqueId()), "&f"));
        head.add("");
        head.add(ChanceLore.footer("&d", "GAMBLE · STATS"));
        inv.setItem(4, ChanceGuiUtil.icon(Material.KNOWLEDGE_BOOK,
                "&d&lGamble Stats", head.toArray(new String[0])));
        Map<String, ChanceStore.Stats> stats =
                gamble.stats(player.getUniqueId());
        long plays = 0, wins = 0, wagered = 0, returned = 0;
        for (int i = 0; i < ChanceMath.GAMES.length; i++) {
            String game = ChanceMath.GAMES[i];
            ChanceStore.Stats s = stats.get(game);
            if (s == null) s = new ChanceStore.Stats();
            plays += s.plays; wins += s.wins;
            wagered += s.wagered; returned += s.returned;
            inv.setItem(GAME_SLOTS[i], statsIcon(game, s,
                    gameMaterial(game)));
        }
        ChanceStore.Stats total = new ChanceStore.Stats();
        total.plays = plays; total.wins = wins;
        total.wagered = wagered; total.returned = returned;
        java.util.List<String> today =
                ChanceLore.coinsLines("Today net (gamble)",
                        ChanceCrateMath.formatSigned(
                                gamble.dailyNet(player.getUniqueId())),
                        "&f");
        inv.setItem(40, statsIcon(null, total,
                Material.ENDER_CHEST,
                today.toArray(new String[0])));
        ChanceGuiUtil.legend(inv,
                "&7Your return: returned",
                "&7divided by wagered.",
                "&7Average return for each",
                "&7game is on its hub card.",
                "&7Short runs swing a lot.");
        ChanceGuiUtil.nav(inv, "Gamble Hub", service.settings());
        player.openInventory(inv);
        service.playSound(player, "click");
    }

    private ItemStack statsIcon(String game, ChanceStore.Stats s,
                                Material material, String... extra) {
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        lore.add("&7Plays: &f" + CoinMath.format(s.plays));
        lore.add("&7Wins: &a" + CoinMath.format(s.wins));
        lore.add("&7Not won: &c" + CoinMath.format(s.losses()));
        lore.addAll(ChanceLore.coinsLines("Wagered",
                CoinMath.format(s.wagered)));
        lore.addAll(ChanceLore.coinsLines("Returned",
                CoinMath.format(s.returned)));
        lore.addAll(ChanceLore.coinsLines("Net",
                ChanceCrateMath.formatSigned(s.net()), "&f"));
        lore.add("&7Your return: &f" + (s.wagered > 0
                ? ChanceGuiUtil.pct(ChanceMath.realizedRtp(
                        s.returned, s.wagered) * 100.0) + "%"
                : "no bets yet"));
        for (String line : extra) lore.add(line);
        lore.add("");
        lore.add(game == null
                ? ChanceLore.footer("&d", "GAMBLE · STATS")
                : ChanceLore.footer(ChanceLore.gameColor(game),
                        GambleService.gameName(game).toUpperCase(
                                java.util.Locale.ROOT)
                                + " \u00b7 STATS"));
        return ChanceGuiUtil.icon(material,
                game == null ? "&d&lAll Games"
                        : ChanceLore.gameColor(game) + "&l"
                                + GambleService.gameName(game),
                lore.toArray(new String[0]));
    }

    // ---------- animation + result ----------
    private void play(Player player, String game, String choice,
                      boolean fromMenu) {
        // Final guard: wealth may have moved since the page opened.
        long bet = gamble.clampBetForGame(player, game, bet(player));
        bets.put(player.getUniqueId(), Long.valueOf(bet));
        String key = game + "|" + choice + "|" + bet;
        long now = System.currentTimeMillis();
        Long lastAt = lastErrorAt.get(player.getUniqueId());
        if (duplicateError(lastErrorKey.get(player.getUniqueId()),
                lastAt == null ? 0L : lastAt.longValue(), key, now)) {
            return; // double-click: error already shown once
        }
        GambleService.PlacedBet placed =
                gamble.placeBet(player, game, bet, choice);
        if (placed == null) {
            // placeBet already sent the one error. Stay on this
            // page: reopening re-ran gate() and printed the same
            // disabled/world error a second time.
            lastErrorKey.put(player.getUniqueId(), key);
            lastErrorAt.put(player.getUniqueId(), Long.valueOf(now));
            return;
        }
        lastErrorKey.remove(player.getUniqueId());
        lastErrorAt.remove(player.getUniqueId());
        animate(player, placed, fromMenu);
    }

    private void animate(final Player player,
                         final GambleService.PlacedBet placed,
                         final boolean fromMenu) {
        cancelTask(player.getUniqueId());
        animating.put(player.getUniqueId(),
                Long.valueOf(placed.journalId));
        final Holder holder = new Holder();
        holder.page = "anim"; holder.fromMenu = fromMenu;
        holder.game = placed.game;
        holder.placed = placed;
        final Inventory inv = create(holder, 54, pageTitle(player,
                GambleService.gameName(placed.game), placed.game));
        ChanceGuiUtil.fill(inv, service.settings());
        inv.setItem(4, ChanceGuiUtil.icon(
                gameMaterial(placed.game),
                ChanceLore.gameColor(placed.game) + "&l"
                        + GambleService.gameName(placed.game),
                "&7Bet: &6" + CoinMath.format(placed.bet)
                        + " Coins",
                "&fRolling..."));
        // Nav stays live mid-spin: Back/Close settle the journal
        // exactly once, same as closing with Esc.
        ChanceGuiUtil.nav(inv, GambleService.gameName(placed.game), service.settings());
        player.openInventory(inv);
        final int steps = Math.max(1, config().gambleAnimSteps);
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
                    showResult(player, placed, fromMenu);
                    return;
                }
                spinFrame(player, inv, placed);
                sound(player, Sound.UI_BUTTON_CLICK,
                        0.8f + step[0] * 0.05f);
            }
        }, 0L, Math.max(1L, config().gambleAnimPeriodTicks)).getTaskId();
        tasks.put(player.getUniqueId(), Integer.valueOf(taskId[0]));
    }

    private void spinFrame(Player player, Inventory inv,
                           GambleService.PlacedBet placed) {
        String game = placed.game;
        if (ChanceMath.GAME_SLOTS.equals(game)) {
            for (int slot : REEL_SLOTS) {
                int symbol = ChanceMath.slotSymbol(
                        random.nextInt(ChanceMath.SLOT_STOPS));
                inv.setItem(slot, ChanceGuiUtil.icon(
                        SLOT_MATERIALS[symbol], SLOT_NAMES[symbol],
                        "&7Spinning..."));
            }
        } else if (ChanceMath.GAME_DICE.equals(game)) {
            inv.setItem(CHOICE_A_SLOT, diceIcon(1 + random.nextInt(6)));
            inv.setItem(CHOICE_B_SLOT, diceIcon(1 + random.nextInt(6)));
        } else if (ChanceMath.GAME_COINFLIP.equals(game)) {
            // True 50/50 flip frames, same as the settled roll.
            boolean pickedHeads = !"tails".equals(placed.choice);
            boolean yourSide = random.nextDouble()
                    < ChanceMath.COINFLIP_WIN_CHANCE;
            boolean heads = yourSide == pickedHeads;
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    heads ? Material.SUNFLOWER : Material.IRON_NUGGET,
                    heads ? "&6&lHeads" : "&f&lTails", "&7Flipping..."));
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.TARGET,
                    "&c&l" + random.nextInt(ChanceMath.ROULETTE_NUMBERS),
                    "&7Spinning..."));
        } else {
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.BEACON, "&d&lJackpot",
                    "&7Pool: &6" + CoinMath.format(gamble.jackpotPool())
                            + " Coins",
                    "&7Drawing..."));
        }
    }

    private ItemStack diceIcon(int value) {
        ItemStack stack = ChanceGuiUtil.icon(Material.BONE,
                "&f&l" + value, "&7Die");
        // Count 1 standard: die value is in the name.
        return stack;
    }

    private void showResult(Player player,
                            GambleService.PlacedBet placed,
                            boolean fromMenu) {
        animating.remove(player.getUniqueId());
        ChanceStore.JournalEntry settled = gamble.settle(placed.journalId);
        long payout = settled == null ? placed.payout : settled.payout;
        boolean won = payout > placed.bet;
        boolean refunded = !won && payout > 0
                && placed.detail.endsWith(",pity");
        Holder holder = new Holder();
        holder.page = "result"; holder.fromMenu = fromMenu;
        holder.game = placed.game;
        holder.placed = placed;
        Inventory inv = create(holder, 54, pageTitle(player,
                GambleService.gameName(placed.game), placed.game));
        ChanceGuiUtil.fill(inv, service.settings());
        java.util.List<String> head =
                new java.util.ArrayList<String>();
        head.addAll(ChanceLore.coinsLines("Balance",
                CoinMath.format(gamble.balance(player))));
        head.add("");
        head.add(gameFooter(placed.game));
        inv.setItem(4, ChanceGuiUtil.icon(
                gameMaterial(placed.game),
                ChanceLore.gameColor(placed.game) + "&l"
                        + GambleService.gameName(placed.game),
                head.toArray(new String[0])));
        resultIcons(inv, placed, payout);
        long net = payout - placed.bet;
        java.util.List<String> centre =
                new java.util.ArrayList<String>();
        centre.addAll(ChanceLore.coinsLines("Bet",
                CoinMath.format(placed.bet)));
        centre.addAll(ChanceLore.coinsLines("Payout",
                CoinMath.format(payout)));
        centre.addAll(ChanceLore.coinsLines("Net",
                ChanceCrateMath.formatSigned(net), "&f"));
        centre.add(oddsLine(placed.game));
        centre.addAll(ChanceLore.coinsLines("Session net",
                service.sessionNetText(player.getUniqueId()), "&f"));
        centre.addAll(ChanceLore.coinsLines("Today net",
                service.netTodayText(player.getUniqueId()), "&f"));
        centre.add("");
        centre.add(gameFooter(placed.game));
        inv.setItem(RESULT_CENTER, ChanceGuiUtil.icon(
                won ? Material.EMERALD
                        : refunded ? Material.GOLD_INGOT
                        : Material.RED_STAINED_GLASS_PANE,
                won ? "&a&lYOU WON"
                        : refunded ? "&6&lREFUNDED" : "&c&lYOU LOST",
                centre.toArray(new String[0])));
        inv.setItem(AGAIN_SLOT, ChanceGuiUtil.icon(Material.LIME_DYE,
                "&a&lPlay Again", "", "&e▶ Click to play again"));
        // Back 45 = Gamble Hub (no second hub button).
        ChanceGuiUtil.nav(inv, "Gamble Hub", service.settings());
        player.openInventory(inv);
        if (refunded) {
            service.send(player, "gamble-refunded",
                    "game", GambleService.gameName(placed.game),
                    "amount", CoinMath.format(placed.bet),
                    "payout", CoinMath.format(payout));
            // Refund is not profit: neutral sound, no celebration.
            service.playSound(player, "crate-plain");
        } else if (won) {
            service.send(player, "gamble-won",
                    "game", GambleService.gameName(placed.game),
                    "amount", CoinMath.format(placed.bet),
                    "payout", CoinMath.format(payout));
            service.playSound(player, "gamble-win");
        } else {
            service.send(player, "gamble-lost",
                    "game", GambleService.gameName(placed.game),
                    "amount", CoinMath.format(placed.bet),
                    "payout", CoinMath.format(payout));
            service.playSound(player, "gamble-lose");
        }
    }

    /** Final outcome icons above the result summary. */
    private void resultIcons(Inventory inv,
                             GambleService.PlacedBet placed, long payout) {
        String game = placed.game;
        if (ChanceMath.GAME_SLOTS.equals(game)) {
            String[] parts = placed.detail.split(",");
            for (int i = 0; i < REEL_SLOTS.length && i < parts.length; i++) {
                int symbol = ChanceValidate.parseInt(parts[i], 0);
                if (symbol < 0 || symbol >= SLOT_MATERIALS.length) {
                    symbol = 0;
                }
                inv.setItem(REEL_SLOTS[i], ChanceGuiUtil.icon(
                        SLOT_MATERIALS[symbol], SLOT_NAMES[symbol],
                        "&7Reel " + (i + 1)));
            }
        } else if (ChanceMath.GAME_DICE.equals(game)) {
            String[] parts = placed.detail.split(",");
            int d1 = parts.length > 0
                    ? ChanceValidate.parseInt(parts[0], 1) : 1;
            int d2 = parts.length > 1
                    ? ChanceValidate.parseInt(parts[1], 1) : 1;
            inv.setItem(CHOICE_A_SLOT, diceIcon(
                    Math.max(1, Math.min(6, d1))));
            inv.setItem(CHOICE_B_SLOT, diceIcon(
                    Math.max(1, Math.min(6, d2))));
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.PAPER, "&f&lTotal: " + (d1 + d2),
                    "&7You picked: &f" + placed.choice));
        } else if (ChanceMath.GAME_COINFLIP.equals(game)) {
            boolean heads = placed.detail.startsWith("heads");
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    heads ? Material.SUNFLOWER : Material.IRON_NUGGET,
                    heads ? "&6&lHeads" : "&f&lTails",
                    "&7You picked: &f" + placed.choice));
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.TARGET, "&c&lNumber " + placed.detail,
                    "&7You picked: &f" + placed.choice));
        } else {
            inv.setItem(SPIN_SLOT, ChanceGuiUtil.icon(
                    Material.BEACON,
                    payout > 0 ? "&d&lJACKPOT" : "&7&lNo Jackpot",
                    "&7Pool &6"
                            + CoinMath.format(gamble.jackpotPool())
                            + " Coins"));
        }
    }

    private void cancelTask(UUID uuid) {
        Integer taskId = tasks.remove(uuid);
        if (taskId != null) {
            Bukkit.getScheduler().cancelTask(taskId.intValue());
        }
    }

    /** Settle a mid-animation bet now (close/quit/disable). */
    private void settleAnimating(UUID uuid) {
        cancelTask(uuid);
        Long journalId = animating.remove(uuid);
        if (journalId != null) gamble.settle(journalId.longValue());
    }

    /** Reload/disable: settle animations, close gamble GUIs. */
    public void closeAll() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            settleAnimating(player.getUniqueId());
            Inventory top = player.getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof Holder) {
                player.closeInventory();
            }
        }
        tasks.clear();
        animating.clear();
    }

    // ---------- clicks ----------
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        if (top == null || !(top.getHolder() instanceof Holder)) return;
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        if (event.getClick() != ClickType.LEFT
                && event.getClick() != ClickType.RIGHT) return;
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= top.getSize()) return;
        Player player = (Player) event.getWhoClicked();
        Holder holder = (Holder) top.getHolder();
        // Close barrier 53 everywhere (mid-animation the close
        // handler settles the journal exactly once).
        if (slot == LotusRouter.CLOSE_SLOT) {
            player.closeInventory();
            return;
        }
        if ("anim".equals(holder.page)) {
            // Only Back acts mid-spin: settle, then the game page.
            if (slot == LotusRouter.BACK_SLOT) {
                settleAnimating(player.getUniqueId());
                openGame(player, holder.game, holder.fromMenu);
            }
            return;
        }
        if ("hub".equals(holder.page)) {
            hubClick(player, holder, slot);
        } else if ("game".equals(holder.page)) {
            gameClick(player, holder, slot);
        } else if ("result".equals(holder.page)) {
            if (slot == AGAIN_SLOT) {
                openGame(player, holder.game, holder.fromMenu);
            } else if (slot == LotusRouter.BACK_SLOT) {
                openHub(player, holder.fromMenu);
            }
        } else if ("stats".equals(holder.page)) {
            if (slot == LotusRouter.BACK_SLOT) {
                openHub(player, holder.fromMenu);
            }
        }
    }

    private void hubClick(Player player, Holder holder, int slot) {
        for (int i = 0; i < GAME_SLOTS.length; i++) {
            if (slot == GAME_SLOTS[i]) {
                String game = ChanceMath.GAMES[i];
                if (!gamble.gameEnabled(game)) {
                    service.send(player, "gamble-game-disabled",
                            "game", GambleService.gameName(game));
                    service.playSound(player, "error");
                    return;
                }
                openGame(player, game, holder.fromMenu);
                return;
            }
        }
        if (slot == STATS_SLOT) {
            openStats(player, holder.fromMenu);
            return;
        }
        if (slot == LotusRouter.BACK_SLOT) {
            LotusRouter.openMenu(player);
            return;
        }
    }

    private void gameClick(Player player, Holder holder, int slot) {
        String game = holder.game;
        if (slot == LotusRouter.BACK_SLOT) {
            openHub(player, holder.fromMenu);
            return;
        }
        if (ChanceMath.GAME_COINFLIP.equals(game)) {
            if (inSlots(COIN_HEADS_SLOTS, slot)) {
                play(player, game, "heads", holder.fromMenu);
            } else if (inSlots(COIN_TAILS_SLOTS, slot)) {
                play(player, game, "tails", holder.fromMenu);
            } else if (gamePresetClick(player, holder, slot)) {
                openGame(player, game, holder.fromMenu);
            }
            return;
        }
        // Preset rows on every game page, same slots as coinflip.
        if (gamePresetClick(player, holder, slot)) {
            openGame(player, game, holder.fromMenu);
            return;
        }
        if (ChanceMath.GAME_DICE.equals(game)) {
            if (slot == CHOICE_A_SLOT) play(player, game, "seven", holder.fromMenu);
            else if (slot == CHOICE_B_SLOT) play(player, game, "double", holder.fromMenu);
        } else if (ChanceMath.GAME_ROULETTE.equals(game)) {
            if (slot == CHOICE_A_SLOT) play(player, game, "7", holder.fromMenu);
            else if (slot == SPIN_SLOT) play(player, game, "13", holder.fromMenu);
            else if (slot == CHOICE_B_SLOT) play(player, game, "21", holder.fromMenu);
        } else if (ChanceMath.GAME_SLOTS.equals(game)) {
            if (slot == GAME_INFO_SLOT) play(player, game, "", holder.fromMenu);
        } else if (ChanceMath.GAME_JACKPOT.equals(game)) {
            if (slot == SPIN_SLOT) play(player, game, "", holder.fromMenu);
        }
    }

    /**
     * Game page preset rows (every game): percent-of-balance
     * (row 27) then fixed (row 36), same centring as presetRows.
     * True when a usable preset was picked (caller reopens to
     * refresh lore); a too-low percent preset is a silent no-op,
     * its lore already says "Balance too low". Amounts are capped
     * at the common max, then clamped to this game on reopen.
     */
    private boolean gamePresetClick(Player player, Holder holder,
                                    int slot) {
        int pctCount = Math.min(7,
                config().betPresetsPercent.size());
        int pctStart = presetRowStart(COIN_PCT_ROW, pctCount);
        if (slot >= pctStart && slot < pctStart + pctCount) {
            long amount = percentAmount(player,
                    config().betPresetsPercent.get(
                            slot - pctStart).doubleValue());
            if (amount <= 0) return false;
            Double currentPct = betPercent.get(player.getUniqueId());
            if (currentPct != null && Math.abs(currentPct.doubleValue()
                    - config().betPresetsPercent.get(
                            slot - pctStart).doubleValue()) < 0.0001) {
                return false;
            }
            betPercent.put(player.getUniqueId(),
                    config().betPresetsPercent.get(slot - pctStart));
            bets.put(player.getUniqueId(), Long.valueOf(amount));
            return true;
        }
        java.util.List<Long> visible = visiblePresets(player);
        int fixedStart = presetRowStart(COIN_FIXED_ROW,
                visible.size());
        if (slot >= fixedStart
                && slot < fixedStart + visible.size()) {
            if (!betPercent.containsKey(player.getUniqueId())
                    && visible.get(slot - fixedStart).equals(
                            bets.get(player.getUniqueId()))) {
                return false;
            }
            betPercent.remove(player.getUniqueId());
            bets.put(player.getUniqueId(),
                    visible.get(slot - fixedStart));
            return true;
        }
        return false;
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
        Holder holder = (Holder) top.getHolder();
        if ("anim".equals(holder.page)) {
            settleAnimating(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        settleAnimating(event.getPlayer().getUniqueId());
        lastErrorKey.remove(event.getPlayer().getUniqueId());
        lastErrorAt.remove(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        gamble.recover(event.getPlayer());
    }
}
