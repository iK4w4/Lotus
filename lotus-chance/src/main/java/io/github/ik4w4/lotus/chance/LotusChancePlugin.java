package io.github.ik4w4.lotus.chance;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * LotusChance: tiered crates, gambling (in-game Coins only).
 * Split out of LotusShop; needs LotusCore only. First enable
 * migrates config/messages/chance.db + crate-pending rows
 * from the old LotusShop folder when present. No telemetry.
 *
 * Public API: reloadLotus(), placeholderValue(uuid, key),
 * crateKeyItem() (Common key for the LotusWorld boss reward),
 * events in io.github.ik4w4.lotus.chance.api.event.
 */
public final class LotusChancePlugin extends JavaPlugin
        implements CommandExecutor, TabCompleter {
    private ChanceStore store;
    private ChanceService service;
    private CrateTierService crateTiers;
    private CrateTierGui crateTierGui;
    private GambleService gamble;
    private GambleGui gambleGui;
    private ChanceMessages messages;
    private boolean routerRegistered;

    @Override
    public void onEnable() {
        boolean hadConfig = new File(getDataFolder(), "config.yml").exists();
        saveDefaultConfig();
        if (hadConfig) {
            Messages.mergeConfigDefaults(
                    new File(getDataFolder(), "config.yml"),
                    getResource("config.yml"), getLogger());
        } else {
            migrateConfigFromShop();
        }
        boolean hadMessages = new File(getDataFolder(), "messages.yml").exists();
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        if (!hadMessages) migrateMessagesFromShop();
        if (LotusCoreApi.get() == null) {
            getLogger().severe("LotusCore not enabled; disabling LotusChance.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            migrateChanceDbFromShop();
            store = new ChanceStore(
                    new File(getDataFolder(), "chance.db"), getLogger());
            store.migrateFromShopDb(new File(
                    getDataFolder().getParentFile(), "LotusShop/shop.db"));
        } catch (Exception e) {
            getLogger().severe("SQLite driver unavailable, disabling: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        messages = new ChanceMessages(
                new File(getDataFolder(), "messages.yml"), getLogger());
        ChanceSettings settings = new ChanceSettings(getConfig(), getLogger());
        ChanceCatalog catalog = new ChanceCatalog(getConfig(), getLogger());
        service = new ChanceService(this, store, catalog, settings, messages);
        ChanceConfig chanceConfig = new ChanceConfig(getConfig(), getLogger());
        service.setChanceConfig(chanceConfig);
        crateTiers = new CrateTierService(this, service, store, chanceConfig);
        crateTierGui = new CrateTierGui(this, service, crateTiers, store);
        gamble = new GambleService(this, service, store, chanceConfig);
        gambleGui = new GambleGui(this, service, gamble);
        getServer().getPluginManager().registerEvents(
                new ChanceListeners(this, service), this);
        getServer().getPluginManager().registerEvents(crateTierGui, this);
        getServer().getPluginManager().registerEvents(gambleGui, this);
        for (String cmd : new String[]{"crate", "gamble", "lotuschance"}) {
            PluginCommand pc = getCommand(cmd);
            if (pc != null) { pc.setExecutor(this); pc.setTabCompleter(this); }
        }
        registerWithCore();
        logSummary("enabled");
    }

    private File shopFile(String name) {
        return new File(getDataFolder().getParentFile(), "LotusShop/" + name);
    }
    /** First enable: inherit crate/crates/gamble config from LotusShop. */
    private void migrateConfigFromShop() {
        File old = shopFile("config.yml");
        if (!old.isFile()) return;
        try {
            YamlConfiguration oldCfg = YamlConfiguration.loadConfiguration(old);
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(
                    new File(getDataFolder(), "config.yml"));
            String[] roots = {"commands", "crate", "crates", "gamble",
                    "features.crate", "features.gamble",
                    "world-blacklists.crate",
                    "world-blacklists.gamble", "gui"};
            int copied = 0;
            for (String root : roots) {
                if (!oldCfg.contains(root)) continue;
                if (oldCfg.isConfigurationSection(root)) {
                    for (String key : oldCfg.getConfigurationSection(root)
                            .getKeys(true)) {
                        String path = root + "." + key;
                        if (!oldCfg.isConfigurationSection(path)) {
                            cfg.set(path, oldCfg.get(path)); copied++;
                        }
                    }
                } else {
                    cfg.set(root, oldCfg.get(root)); copied++;
                }
            }
            if (copied > 0) {
                // Backup before write: abort the migration save if
                // the pre-migration file cannot be copied aside.
                io.github.ik4w4.lotus.core.config.ConfigBackup
                        .backupBeforeWrite(
                                new File(getDataFolder(), "config.yml"),
                                getLogger());
                cfg.save(new File(getDataFolder(), "config.yml"));
                reloadConfig();
                getLogger().info("LotusChance migrated " + copied
                        + " config value(s) from LotusShop config.yml.");
            }
        } catch (Exception e) {
            getLogger().warning("LotusShop config migration skipped: " + e);
        }
    }
    private void migrateMessagesFromShop() {
        File old = shopFile("messages.yml");
        if (!old.isFile()) return;
        try {
            YamlConfiguration oldCfg = YamlConfiguration.loadConfiguration(old);
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(
                    new File(getDataFolder(), "messages.yml"));
            int copied = 0;
            for (String key : oldCfg.getKeys(false)) {
                if (cfg.contains(key)) {
                    cfg.set(key, oldCfg.get(key)); copied++;
                }
            }
            if (copied > 0) {
                io.github.ik4w4.lotus.core.config.ConfigBackup
                        .backupBeforeWrite(
                                new File(getDataFolder(), "messages.yml"),
                                getLogger());
                cfg.save(new File(getDataFolder(), "messages.yml"));
                getLogger().info("LotusChance migrated " + copied
                        + " message(s) from LotusShop messages.yml.");
            }
        } catch (Exception e) {
            getLogger().warning("LotusShop messages migration skipped: " + e);
        }
    }
    private void migrateChanceDbFromShop() {
        File own = new File(getDataFolder(), "chance.db");
        File old = shopFile("chance.db");
        if (own.exists() || !old.isFile()) return;
        try {
            getDataFolder().mkdirs();
            Files.copy(old.toPath(), own.toPath());
            getLogger().info("LotusChance migrated chance.db from LotusShop.");
        } catch (Exception e) {
            getLogger().warning("chance.db migration skipped: " + e);
        }
    }

    private void registerWithCore() {
        LotusRouter.registerModule(getLogger(), "LotusChance",
                getDescription().getVersion());
        String[][] subs = {
                {"crate", "lotus.chance.use", "/lotus crate"},
                {"gamble", "lotus.chance.gamble", "/lotus gamble"},
                {"chance", "lotus.chance.admin", "/lotus chance admin ..."}};
        for (final String[] sub : subs) {
            boolean ok = LotusRouter.registerSubcommand(getLogger(), sub[0],
                    sub[1], sub[2], new LotusRouter.Handler() {
                public boolean execute(CommandSender sender, String[] args) {
                    return LotusChancePlugin.this.dispatch(sender, sub[0], args);
                }
                public List<String> complete(CommandSender sender, String[] args) {
                    return LotusChancePlugin.this.complete(sender, sub[0], args);
                }
            });
            routerRegistered = routerRegistered || ok;
        }
        if (!routerRegistered) {
            getLogger().info("LotusCore router API not found; "
                    + "/lotus subcommands unavailable, short commands active.");
        }
    }
    private boolean shortAliasesOn() {
        return routerRegistered ? service.settings().shortAliases : true;
    }

    @Override
    public void onDisable() {
        for (String sub : new String[]{"crate", "gamble", "chance"}) {
            LotusRouter.unregisterSubcommand(sub);
        }
        if (crateTierGui != null) crateTierGui.closeAll();
        if (gambleGui != null) gambleGui.closeAll();
        if (gamble != null) gamble.settleAll();
        if (service != null) service.shutdown();
        if (store != null) store.close();
        getLogger().info("LotusChance disabled.");
    }

    public void reloadLotus() {
        if (service == null) return;
        if (crateTierGui != null) crateTierGui.closeAll();
        if (gambleGui != null) gambleGui.closeAll();
        reloadConfig();
        messages.reload(new File(getDataFolder(), "messages.yml"));
        ChanceSettings settings = new ChanceSettings(getConfig(), getLogger());
        ChanceCatalog catalog = new ChanceCatalog(getConfig(), getLogger());
        service.reload(catalog, settings);
        ChanceConfig chanceConfig = new ChanceConfig(getConfig(), getLogger());
        service.setChanceConfig(chanceConfig);
        if (crateTiers != null) crateTiers.reload(chanceConfig);
        if (gamble != null) gamble.reload(chanceConfig);
        logSummary("reloaded");
    }

    public String placeholderValue(UUID uuid, String key) {
        if (service == null || uuid == null || key == null) return null;
        String k = key.trim().toLowerCase(Locale.ROOT);
        for (String prefix : new String[]{"%lotuschance_", "%lotusshop_"}) {
            if (k.startsWith(prefix) && k.endsWith("%")) {
                k = k.substring(prefix.length(), k.length() - 1);
            }
        }
        for (String prefix : new String[]{"lotuschance_", "lotusshop_"}) {
            if (k.startsWith(prefix)) k = k.substring(prefix.length());
        }
        if (gamble != null && crateTiers != null) {
            if (k.equals("jackpot_pool")) {
                return io.github.ik4w4.lotus.core.economy.CoinMath
                        .format(gamble.jackpotPool());
            }
            if (k.equals("gamble_daily_loss")) {
                return io.github.ik4w4.lotus.core.economy.CoinMath
                        .format(gamble.dailyNetLoss(uuid));
            }
            if (k.equals("gamble_net")) {
                long net = 0L;
                for (ChanceStore.Stats st : gamble.stats(uuid).values()) {
                    net += st.net();
                }
                return io.github.ik4w4.lotus.core.economy.CoinMath.format(net);
            }
            for (String tierId : ChanceConfig.TIER_IDS) {
                if (k.equals("crate_keys_" + tierId)) {
                    Player online = Bukkit.getPlayer(uuid);
                    return String.valueOf(online == null ? 0
                            : crateTiers.countKeys(online, tierId));
                }
                if (k.equals("crate_pity_" + tierId)) {
                    ChanceStore.CrateState state = store.crateState(uuid, tierId);
                    return state.streak + "/"
                            + crateTiers.config().tier(tierId).pityThreshold;
                }
            }
        }
        return service.placeholderValue(uuid, k);
    }

    /** Common Crate Key item (LotusWorld boss reward reads this). */
    public ItemStack crateKeyItem() {
        return service == null ? null : service.crateKeyItem();
    }

    private void logSummary(String verb) {
        getLogger().info("LotusChance " + verb + ". Crate EV "
                + service.crateEv + " Coins (coin rewards difficulty-scaled), "
                + service.difficultyNote() + ".");
        if (gamble != null && crateTiers != null) {
            getLogger().info("LotusChance: crate tiers "
                    + "common/rare/epic/legendary/mythic/divine (pity "
                    + "+ duplicate protection, odds disclosed, spin "
                    + "frames weighted by true chance), gambling "
                    + "coinflip/dice/slots/roulette/jackpot (RTP "
                    + ChanceCrateMath.formatDecimal(
                            ChanceMath.coinflipRtp(
                                    gamble.config()
                                            .coinflipStreakProtection)
                                    * 100.0) + "/"
                    + ChanceCrateMath.formatDecimal(
                            ChanceMath.diceRtp() * 100.0) + "/"
                    + ChanceCrateMath.formatDecimal(
                            ChanceMath.slotsRtp() * 100.0) + "/"
                    + ChanceCrateMath.formatDecimal(
                            ChanceMath.rouletteRtp() * 100.0)
                    + "/live-pool %, in-game Coins only, never "
                    + "difficulty-scaled), jackpot pool "
                    + gamble.jackpotPool() + " Coins, reality check "
                    + "every " + gamble.config().realityCheckEveryPlays
                    + " plays.");
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!shortAliasesOn()) {
            messages.send(sender, "alias-disabled", "command",
                    name.equals("lotuschance") ? "chance admin" : name);
            return true;
        }
        return dispatch(sender, name, args);
    }

    boolean dispatch(CommandSender sender, String name, String[] args) {
        if (!isEnabled() || service == null) return true;
        if (name.equals("lotuschance")) return admin(sender, args);
        if (name.equals("chance")) {
            if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
                return admin(sender, Arrays.copyOfRange(args, 1, args.length));
            }
            return admin(sender, args);
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "player-only");
            return true;
        }
        Player player = (Player) sender;
        // Coarse + granular per-command nodes (default true).
        String granular = name.equals("gamble")
                ? "lotus.chance.gamble" : "lotus.chance.crate";
        if (!player.hasPermission("lotus.chance.use")
                || !player.hasPermission(granular)) {
            service.send(player, "no-permission");
            return true;
        }
        if (name.equals("crate")) {
            // /lotus crate collect: pending crate loot (mod).
            if (args.length == 1
                    && args[0].equalsIgnoreCase("collect")) {
                if (!service.collectPending(player, false)) {
                    messages.send(player, "crate-pending-none");
                }
            } else {
                crateTierGui.openHub(player);
            }
        }
        else if (name.equals("gamble")) gambleGui.openHub(player);
        return true;
    }

    private boolean admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lotus.chance.admin")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            messages.send(sender, "admin-usage");
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (Arrays.asList("key", "gamble", "jackpot", "crate",
                "reset", "reload").contains(sub)
                && !sender.hasPermission("lotus.chance.admin." + sub)) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (sub.equals("reload")) {
            reloadLotus();
            if (sender instanceof Player) {
                service.send((Player) sender, "reloaded");
            } else {
                sender.sendMessage("LotusChance reloaded.");
            }
            return true;
        }
        if (sub.equals("key")) return adminKey(sender, args);
        if (sub.equals("gamble")) return adminGamble(sender, args);
        if (sub.equals("jackpot")) return adminJackpot(sender, args);
        if (sub.equals("crate")) {
            if (args.length != 3 || !args[1].equalsIgnoreCase("reset")) {
                messages.send(sender, "admin-usage");
                return true;
            }
            return adminReset(sender, args[2], sub);
        }
        if (sub.equals("reset")) {
            if (args.length < 2 || args.length > 3) {
                messages.send(sender, "admin-usage");
                return true;
            }
            String what = args.length == 3
                    ? args[2].toLowerCase(Locale.ROOT) : "all";
            if (!Arrays.asList("crate", "gamble", "all")
                    .contains(what)) {
                messages.send(sender, "admin-usage");
                return true;
            }
            return adminReset(sender, args[1], what);
        }
        messages.send(sender, "admin-usage");
        return true;
    }

    private boolean adminKey(CommandSender sender, String[] args) {
        if (args.length < 3 || args.length > 5
                || !args[1].equalsIgnoreCase("give")) {
            messages.send(sender, "admin-usage");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            messages.send(sender, "admin-unknown-player", "player", args[2]);
            return true;
        }
        long amount = args.length >= 4
                ? ChanceValidate.parseBounded(args[3], 1, 64) : 1;
        if (amount < 0) {
            messages.send(sender, "admin-bad-amount",
                    "amount", args[3], "max", "64");
            return true;
        }
        String tierId = args.length == 5
                ? args[4].toLowerCase(Locale.ROOT) : "common";
        if (!Arrays.asList(ChanceConfig.TIER_IDS).contains(tierId)) {
            messages.send(sender, "admin-usage");
            return true;
        }
        crateTiers.giveKeys(target, crateTiers.config().tier(tierId),
                (int) amount);
        String keyName = ChanceText.strip(ChanceText.color(
                crateTiers.config().tier(tierId).keyName));
        messages.send(sender, "admin-key-done",
                "player", target.getName(), "item", keyName,
                "amount", String.valueOf(amount));
        messages.send(target, "admin-key-received",
                "item", keyName,
                "amount", String.valueOf(amount));
        return true;
    }

    private boolean adminReset(CommandSender sender, String name, String what) {
        UUID target = resolvePlayer(name);
        if (target == null) {
            messages.send(sender, "admin-unknown-player", "player", name);
            return true;
        }
        boolean all = what.equals("all");
        ChanceStore.PlayerState state = store.state(target);
        if (all || what.equals("crate")) {
            state.cratePending = "";
            service.crateOpening.remove(target);
            if (crateTiers != null) crateTiers.forget(target);
            store.resetCrateState(target);
        }
        if (all || what.equals("gamble")) {
            store.resetGambleStats(target);
        }
        store.saveState(target);
        messages.send(sender, "admin-reset-done",
                "player", displayName(target, name), "what", what);
        return true;
    }

    private boolean adminGamble(CommandSender sender, String[] args) {
        if (args.length != 3 || !ChanceMath.isGame(
                args[1].toLowerCase(Locale.ROOT))
                || !(args[2].equalsIgnoreCase("on")
                        || args[2].equalsIgnoreCase("off"))) {
            messages.send(sender, "admin-usage");
            return true;
        }
        String game = args[1].toLowerCase(Locale.ROOT);
        boolean on = args[2].equalsIgnoreCase("on");
        gamble.setGameEnabled(game, on);
        messages.send(sender, "admin-gamble-done",
                "game", GambleService.gameName(game),
                "state", on ? "ON" : "OFF");
        return true;
    }

    private boolean adminJackpot(CommandSender sender, String[] args) {
        if (args.length != 3 || !args[1].equalsIgnoreCase("set")) {
            messages.send(sender, "admin-usage");
            return true;
        }
        long amount = ChanceValidate.parseBounded(
                args[2], 0, ChanceValidate.MAX_PRICE);
        if (amount < 0) {
            messages.send(sender, "admin-bad-amount",
                    "amount", args[2],
                    "max", String.valueOf(ChanceValidate.MAX_PRICE));
            return true;
        }
        store.setJackpotPool(amount);
        messages.send(sender, "admin-jackpot-done",
                "amount", io.github.ik4w4.lotus.core.economy.CoinMath
                        .format(amount));
        return true;
    }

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
    void openCrateHub(Player player) {
        if (crateTierGui != null) crateTierGui.openHub(player);
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        return complete(sender,
                command.getName().toLowerCase(Locale.ROOT), args);
    }
    List<String> complete(CommandSender sender, String name, String[] args) {
        List<String> out = new ArrayList<String>();
        if (service == null) return out;
        boolean admin = sender.hasPermission("lotus.chance.admin");
        String[] a = null;
        if (name.equals("lotuschance")) a = args;
        else if (name.equals("chance") && args.length > 0
                && args[0].equalsIgnoreCase("admin")) {
            a = Arrays.copyOfRange(args, 1, args.length);
        } else if (name.equals("chance") && args.length == 1 && admin) {
            out.add("admin");
            return filterPrefix(out, args);
        }
        if (a == null || !admin) return out;
        if (a.length == 1) {
            out.addAll(Arrays.asList(
                    "key", "crate", "gamble", "jackpot",
                    "reset", "reload"));
        } else if (a.length == 2) {
            if (a[0].equalsIgnoreCase("key")) out.add("give");
            else if (a[0].equalsIgnoreCase("crate")) out.add("reset");
            else if (a[0].equalsIgnoreCase("gamble")) {
                out.addAll(Arrays.asList(ChanceMath.GAMES));
            } else if (a[0].equalsIgnoreCase("jackpot")) out.add("set");
            else if (a[0].equalsIgnoreCase("reset")) out.addAll(onlineNames());
        } else if (a.length == 4 && a[0].equalsIgnoreCase("key")) {
            out.addAll(Arrays.asList("1", "8", "64"));
        } else if (a.length == 5 && a[0].equalsIgnoreCase("key")) {
            out.addAll(Arrays.asList(ChanceConfig.TIER_IDS));
        } else if (a.length == 3) {
            if (a[0].equalsIgnoreCase("reset")) {
                out.addAll(Arrays.asList("crate", "gamble", "all"));
            } else if (a[0].equalsIgnoreCase("gamble")) {
                out.addAll(Arrays.asList("on", "off"));
            } else if (!a[0].equalsIgnoreCase("reload")
                    && !a[0].equalsIgnoreCase("jackpot")) {
                out.addAll(onlineNames());
            }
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
