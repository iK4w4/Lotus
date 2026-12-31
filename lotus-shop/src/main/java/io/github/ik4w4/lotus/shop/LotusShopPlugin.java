package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * LotusShop: shop GUI, sell box, sellall, mob money, tiered perks,
 * backpack. Crates/gambling: LotusChance. Pets: LotusPets.
 * Needs LotusCore. No telemetry.
 *
 * Public API for other Lotus modules / placeholder bridges:
 *   reloadLotus()                 - live reload config/catalog/messages
 *   placeholderValue(uuid, key)   - e.g. "backpack_slots", "perks_owned"
 *   coinBoostPercent(player)      - Coin Boost perk % (LotusChance
 *                                   and LotusWorld read it
 *                                   optionally by reflection)
 *   perkTier(uuid, perkId)        - owned tier 0..5
 *   magnetRadiusBonus(uuid)       - LEGACY, always 0 (Magnet is
 *                                   skill-only in LotusSkills)
 * Events: io.github.ik4w4.lotus.shop.api.event.ShopBuyEvent,
 *         io.github.ik4w4.lotus.shop.api.event.PerkChangeEvent
 */
public final class LotusShopPlugin extends JavaPlugin
        implements CommandExecutor, TabCompleter {
    private ShopStore store;
    private ShopService service;
    private ShopGui gui;
    private ShopMessages messages;
    private boolean routerRegistered;

    @Override
    public void onEnable() {
        boolean hadConfig = new File(getDataFolder(), "config.yml").exists();
        saveDefaultConfig();
        if (hadConfig) {
            Messages.mergeConfigDefaults(
                    new File(getDataFolder(), "config.yml"),
                    getResource("config.yml"), getLogger());
        }
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        if (LotusCoreApi.get() == null) {
            getLogger().severe("LotusCore not enabled; disabling LotusShop.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            store = new ShopStore(new File(getDataFolder(), "shop.db"), getLogger());
        } catch (Exception e) {
            getLogger().severe("SQLite driver unavailable, disabling: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        messages = new ShopMessages(
                new File(getDataFolder(), "messages.yml"), getLogger());
        ShopConfig settings = new ShopConfig(getConfig(), getLogger());
        ShopCatalog catalog = new ShopCatalog(getConfig(), getLogger());
        service = new ShopService(this, store, catalog, settings, messages);
        gui = new ShopGui(this, service);
        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(gui.perkGui(), this);
        getServer().getPluginManager().registerEvents(
                new ShopListeners(this, service, gui), this);
        try {
            getServer().getPluginManager().registerEvents(
                    new ShopGrindstoneListener(service), this);
        } catch (NoClassDefFoundError e) {
            getLogger().warning("PrepareGrindstoneEvent unavailable "
                    + "(Spigot classic?): grindstone will not keep "
                    + "the shop-bought tag on this server.");
        }
        String[] cmds = {"shop", "sell", "sellall", "worth",
                "perks", "backpack", "lotusshop"};
        for (String cmd : cmds) {
            PluginCommand pc = getCommand(cmd);
            if (pc != null) { pc.setExecutor(this); pc.setTabCompleter(this); }
        }
        registerWithCore();
        // Initial delays staggered so the 10/20/1200-tick tasks do
        // not all land on the same tick; periods unchanged.
        getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { if (service != null) service.flushMobMoney(); }
        }, 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() {
                if (service == null) return;
                for (Player p : getServer().getOnlinePlayers()) {
                    service.applyPerks(p);
                }
            }
        }, 20L * 60 + 9L, 20L * 60);
        getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { if (service != null) service.perkTick(); }
        }, 15L, 10L);
        // Swim Soul smooth push: every tick, 10th-root factor
        // (same +1..5% per 0.5s, no burst). Water players only.
        getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { if (service != null) service.swimTick(); }
        }, 16L, 1L);
        logSummary("enabled");
    }

    /**
     * /lotus <sub> namespace + module registry via LotusCore when the
     * router API is present. Old Core: registration returns false and
     * the short commands stay fully working (see shortAliasesOn()).
     * Admin runs under /lotus shop admin ... (short: /lotusshop ...).
     */
    private void registerWithCore() {
        LotusRouter.registerModule(getLogger(), "LotusShop",
                getDescription().getVersion());
        String[] subs = {"shop", "sell", "sellall", "worth",
                "perks", "backpack", "xp"};
        for (final String sub : subs) {
            boolean ok = LotusRouter.registerSubcommand(getLogger(), sub,
                    "lotus.shop.use", "/lotus " + sub,
                    new LotusRouter.Handler() {
                public boolean execute(CommandSender sender, String[] args) {
                    return LotusShopPlugin.this.dispatch(sender, sub, args);
                }
                public List<String> complete(CommandSender sender, String[] args) {
                    return LotusShopPlugin.this.complete(sender, sub, args);
                }
            });
            routerRegistered = routerRegistered || ok;
        }
        if (!routerRegistered) {
            getLogger().info("LotusCore router API not found; "
                    + "/lotus subcommands unavailable, short commands active.");
        }
    }

    /** Short aliases obey config, unless the router is missing. */
    private boolean shortAliasesOn() {
        return routerRegistered ? service.settings().shortAliases : true;
    }

    @Override
    public void onDisable() {
        for (String sub : new String[]{"shop", "sell", "sellall", "worth",
                "perks", "backpack", "xp"}) {
            LotusRouter.unregisterSubcommand(sub);
        }
        if (gui != null) gui.closeAll();
        if (service != null) service.shutdown();
        if (store != null) store.close(); // flushes the writer queue first
        getLogger().info("LotusShop disabled.");
    }

    /**
     * Live reload of config.yml, the catalog and messages.yml. Open shop
     * GUIs are closed first (backpacks saved) so no
     * stale category index can be clicked against the new catalog.
     */
    public void reloadLotus() {
        if (service == null) return;
        if (gui != null) gui.closeAll();
        reloadConfig();
        messages.reload(new File(getDataFolder(), "messages.yml"));
        ShopConfig settings = new ShopConfig(getConfig(), getLogger());
        ShopCatalog catalog = new ShopCatalog(getConfig(), getLogger());
        service.reload(catalog, settings);
        logSummary("reloaded");
    }

    /**
     * Placeholder value for a player: backpack_slots, backpack_next_slots,
     * backpack_next_price, perks_owned, perks_owned_list,
     * perks_tiers_owned, perks_total_sink, perks_magnet_bonus,
     * perks_xp_boost_percent, perks_coin_boost_percent,
     * perks_second_wind_cooldown_seconds, perk_<id>_tier,
     * perk_<id>_active,
     * mob_money_cap, mob_money_paid, mob_money_remaining,
     * discount_percent, coins, balance, shop_categories, sellable_items.
     * Accepts "lotusshop_<key>" and "%lotusshop_<key>%" forms.
     * Returns null for unknown keys.
     */
    public String placeholderValue(UUID uuid, String key) {
        return service == null ? null : service.placeholderValue(uuid, key);
    }

    /** Coin Boost perk percent for a player (0 without the perk). */
    public double coinBoostPercent(Player player) {
        return service == null || player == null
                ? 0.0 : service.coinBoostPercent(player);
    }

    /** Coin Boost percent by UUID + payout world (offline boss
     *  pool; same gates as the online read). */
    public double coinBoostPercent(UUID uuid, String worldName) {
        return service == null || uuid == null
                ? 0.0 : service.coinBoostPercent(uuid, worldName);
    }

    /** Owned perk tier 0..5 for cross-module reads (0 = not owned). */
    public int perkTier(UUID uuid, String perkId) {
        return service == null || uuid == null
                ? 0 : service.perkTier(uuid, perkId);
    }

    /**
     * LEGACY compatibility stub, always 0. Magnet is owned solely
     * by LotusSkills (total-level thresholds); no perk adds radius.
     * Kept so old integrations reading it get a safe 0, and the
     * PDC lotus:magnet_radius_bonus is pinned to 0 on perk apply.
     */
    public int magnetRadiusBonus(UUID uuid) {
        if (service == null || uuid == null) return 0;
        Player player = Bukkit.getPlayer(uuid);
        return 0; // legacy stub; skill Magnet is the sole owner
    }

    private void logSummary(String verb) {
        service.refreshDifficultyCache();
        getLogger().info("LotusShop " + verb + ". Categories "
                + service.catalog().categories.size()
                + ", sellable " + service.catalog().sellPrices.size()
                + ", worst uncapped stocked ratio " + service.worstRatio
                + " (" + service.worstItem + "), worst uncapped sell ratio "
                + service.worstSellRatio
                + " (sell payout safe-capped, shop-bought unsellable)"
                + ", perks "
                + service.catalog().perks.size() + " (all tiers total "
                + service.catalog().perksTotalSink()
                + " Coins base, shop-price scaled), "
                + service.difficultyNote() + ".");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!shortAliasesOn()) {
            messages.send(sender, "alias-disabled", "command",
                    name.equals("lotusshop") ? "shop admin" : name);
            return true;
        }
        return dispatch(sender, name, args);
    }

    /**
     * Shared executor for the short commands and the /lotus <sub>
     * router forms. Player actions need lotus.shop.use (default
     * true); admin (/lotus shop admin ..., short /lotusshop ...)
     * needs lotus.shop.admin (default op) and works from console.
     * No player action is op-gated.
     */
    boolean dispatch(CommandSender sender, String name, String[] args) {
        if (!isEnabled() || service == null) return true;
        if (name.equals("lotusshop")) return admin(sender, args);
        if (name.equals("shop") && args.length > 0
                && args[0].equalsIgnoreCase("admin")) {
            return admin(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "player-only");
            return true;
        }
        Player player = (Player) sender;
        // Coarse node + granular per-command node (both default
        // true): revoking either blocks the command.
        if (!player.hasPermission("lotus.shop.use")
                || !player.hasPermission("lotus.shop." + name)) {
            service.send(player, "no-permission");
            return true;
        }
        if (name.equals("shop")) gui.openShop(player);
        else if (name.equals("sell")) {
            if (args.length == 0) gui.openSell(player);
            else if (args.length == 1
                    && args[0].equalsIgnoreCase("hand")) {
                service.sellHand(player);
            } else {
                service.send(player, "sell-usage");
            }
        }
        else if (name.equals("sellall")) service.sellAll(player);
        else if (name.equals("worth")) service.worth(player);
        else if (name.equals("perks")) gui.openPerks(player);
        else if (name.equals("backpack")) gui.openBackpack(player);
        else if (name.equals("xp")) service.useXpBottle(player);
        return true;
    }

    /**
     * Admin: /lotus shop admin ... (short: /lotusshop ...).
     *   reset <player> [perks|backpack|all]
     *                                     default all; backpack reset
     *                                     deletes stored items, no refund
     *   reload                            config/catalog/messages
     * Targets may be offline when LotusCore knows the name.
     */
    private boolean admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lotus.shop.admin")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            messages.send(sender, "admin-usage");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (Arrays.asList("reset", "reload").contains(sub)
                && !sender.hasPermission("lotus.shop.admin." + sub)) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (sub.equals("reload")) {
            reloadLotus();
            if (sender instanceof Player) {
                service.send((Player) sender, "reloaded");
            } else {
                sender.sendMessage("LotusShop reloaded.");
            }
            return true;
        }
        if (sub.equals("reset")) {
            if (args.length < 2 || args.length > 3) {
                messages.send(sender, "admin-usage");
                return true;
            }
            String what = args.length == 3
                    ? args[2].toLowerCase(Locale.ROOT) : "all";
            if (!Arrays.asList("perks", "backpack", "all").contains(what)) {
                messages.send(sender, "admin-usage");
                return true;
            }
            return adminReset(sender, args[1], what);
        }
        messages.send(sender, "admin-usage");
        return true;
    }

    private boolean adminReset(CommandSender sender, String name, String what) {
        UUID target = resolvePlayer(name);
        if (target == null) {
            messages.send(sender, "admin-unknown-player", "player", name);
            return true;
        }
        Player online = Bukkit.getPlayer(target);
        ShopStore.State state = store.state(target);
        boolean all = what.equals("all");
        if (all || what.equals("perks")) {
            state.perkTiers.clear();
            state.perksOff.clear();
            state.secondWindLast = 0L;
            if (online != null) service.removePerkEffects(online);
        }
        if (all || what.equals("backpack")) {
            // Discard any open backpack view first so its close-save
            // cannot resurrect the items being deleted.
            if (online != null) gui.discardOpenBackpack(online);
            store.backpackItems(target).clear();
            store.saveBackpackSync(target);
            state.backpackSlots = service.settings().backpackStartSlots;
        }
        store.saveStateSync(target);
        if (online != null && (all || what.equals("perks"))) {
            service.applyPerks(online);
        }
        messages.send(sender, "admin-reset-done",
                "player", displayName(target, name), "what", what);
        return true;
    }

    /** Online exact name, else a name LotusCore has seen; null unknown. */
    private UUID resolvePlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        if (LotusCoreApi.get() == null) return null;
        io.github.ik4w4.lotus.core.data.PlayerData data =
                LotusCoreApi.get().players().getByName(name);
        return data == null ? null : data.getUuid();
    }

    private String displayName(UUID uuid, String fallback) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) return online.getName();
        if (LotusCoreApi.get() != null
                && LotusCoreApi.get().players().get(uuid) != null) {
            return LotusCoreApi.get().players().get(uuid).getName();
        }
        return fallback;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        return complete(sender,
                command.getName().toLowerCase(Locale.ROOT), args);
    }

    /** Shared completion for short commands and /lotus <sub>. */
    List<String> complete(CommandSender sender, String name, String[] args) {
        List<String> out = new ArrayList<String>();
        if (service == null) return out;
        boolean admin = sender.hasPermission("lotus.shop.admin");
        // Normalise to the admin grammar: /lotusshop <...> and
        // /lotus shop admin <...> complete identically.
        if (name.equals("sell")) {
            if (args.length == 1) out.add("hand");
            return filterPrefix(out, args);
        }
        String[] a = null;
        if (name.equals("lotusshop")) a = args;
        else if (name.equals("shop") && args.length > 0
                && args[0].equalsIgnoreCase("admin")) {
            a = Arrays.copyOfRange(args, 1, args.length);
        } else if (name.equals("shop") && args.length == 1 && admin) {
            out.add("admin");
            return filterPrefix(out, args);
        }
        if (a == null || !admin) return out;
        if (a.length == 1) {
            out.addAll(Arrays.asList("reset", "reload"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("reset")) {
            out.addAll(onlineNames());
        } else if (a.length == 3 && a[0].equalsIgnoreCase("reset")) {
            out.addAll(Arrays.asList("perks", "backpack", "all"));
        }
        return filterPrefix(out, a);
    }

    private static List<String> onlineNames() {
        List<String> out = new ArrayList<String>();
        for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        return out;
    }

    static List<String> filterPrefix(List<String> options, String[] args) {
        String prefix = args.length == 0 ? ""
                : args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<String>();
        for (String s : options) {
            if (s.toLowerCase(Locale.ROOT).startsWith(prefix)) out.add(s);
        }
        Collections.sort(out);
        return out;
    }
}
