package io.github.ik4w4.lotus.core;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.command.CoreCommands;
import io.github.ik4w4.lotus.core.config.CoreConfig;
import io.github.ik4w4.lotus.core.config.ConfigBackup;
import io.github.ik4w4.lotus.core.config.SchemaMigrator;
import io.github.ik4w4.lotus.core.config.YamlGuard;
import io.github.ik4w4.lotus.core.content.CustomItems;
import io.github.ik4w4.lotus.core.gui.SetupGui;
import io.github.ik4w4.lotus.core.preset.PresetService;
import io.github.ik4w4.lotus.core.data.Database;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.data.PlayerStore;
import io.github.ik4w4.lotus.core.economy.EconomyProvider;
import io.github.ik4w4.lotus.core.economy.EconomyService;
import io.github.ik4w4.lotus.core.economy.ExternalEconomy;
import io.github.ik4w4.lotus.core.gui.LevelGui;
import io.github.ik4w4.lotus.core.gui.MenuGui;
import io.github.ik4w4.lotus.core.integration.IntegrationRegistrar;
import io.github.ik4w4.lotus.core.integration.LuckPermsSetup;
import io.github.ik4w4.lotus.core.level.LevelCelebration;
import io.github.ik4w4.lotus.core.level.LevelService;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * LotusCore: Coins economy, Level, SQLite data, /menu GUI, module API.
 * No telemetry, no auto-download, no auto-update. Ever.
 *
 * Optional integrations, only when the matching plugin is installed and
 * enabled in config: PlaceholderAPI (%lotus_*% expansion) and Vault.
 * Vault works both ways (economy.provider): lotus registers LotusCore
 * as the Economy provider for other plugins; vault-external uses
 * another plugin's Vault economy (EssentialsX etc.) for every Lotus
 * balance, with a WARN + lotus fallback when none is available.
 * Both integrations are compileOnly; neither is shaded.
 */
public final class LotusCorePlugin extends JavaPlugin implements Listener {

    private Database database;
    private PlayerStore store;
    private Messages messages;
    private CoreCommands commands;
    private EconomyService economy;
    private LevelService level;
    private volatile CoreConfig coreConfig;
    private PresetService presets;
    private CustomItems customItems;
    private SetupGui setupGui;
    private Object placeholderExpansion;
    private Object vaultProvider;
    /** Last economy-provider state logged; repeats stay quiet. */
    private String lastEconomyState;
    /** Guards against overlapping LuckPerms preset runs. */
    private final AtomicBoolean luckPermsSetupRunning = new AtomicBoolean();
    /** The "no LuckPerms / auto-setup off" line is logged once, not per reload. */
    private boolean luckPermsSkipLogged;

    /** Current validated config snapshot; swapped live on reload. */
    public CoreConfig coreConfig() {
        return coreConfig;
    }

    public PresetService presets() { return presets; }
    public CustomItems customItems() { return customItems; }
    public SetupGui setupGui() { return setupGui; }

    @Override
    public void onEnable() {
        File configFile = new File(getDataFolder(), "config.yml");
        boolean firstInstall = !configFile.exists();
        saveDefaultConfig();
        if (!firstInstall) {
            mergeConfigDefaults(configFile);
        }
        migrateConfigSchemas(configFile);
        if (YamlGuard.parseError(configFile) != null) {
            // Already backed up by the merge/migration guards above;
            // never append to or rewrite the corrupt file. Defaults
            // serve until the owner fixes it and reloads/restarts.
            getLogger().severe("config.yml is corrupt; LotusCore is "
                    + "running on bundled defaults until it is fixed.");
        }
        reloadConfig();
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        coreConfig = new CoreConfig(getLogger(), getConfig());

        database = new Database(getLogger(), getDataFolder(), coreConfig.storageFile);
        if (!database.open()) {
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        store = new PlayerStore();
        for (PlayerData data : database.loadAllPlayers()) {
            store.put(data);
        }

        economy = new EconomyService(store, database, coreConfig.maxBalance);
        economy.setLogger(getLogger());
        level = new LevelService(store, database, economy, coreConfig.curve,
                coreConfig.telekinesisUnlockLevel);
        LotusCoreApi api = new LotusCoreApi(economy, level, store, coreConfig.currencyName);
        api.setDifficulty(coreConfig.difficulty);
        api.setProfile(coreConfig.profile);
        presets = new PresetService(this);
        customItems = new CustomItems(this);
        customItems.reload();
        api.setCustomItemFactory(new java.util.function.Function<String,
                org.bukkit.inventory.ItemStack>() {
            @Override
            public org.bukkit.inventory.ItemStack apply(String id) {
                return customItems.build(id, 1);
            }
        });
        api.registerModule("LotusCore", getDescription().getVersion());
        LotusCoreApi.set(api);
        Bukkit.getServicesManager().register(
                LotusCoreApi.class, api, this, ServicePriority.Normal);

        messages = new Messages(new File(getDataFolder(), "messages.yml"),
                getResource("messages.yml"), getLogger());
        level.setCelebrationHandler(new LevelCelebration(this, messages));
        LevelGui levelGui = new LevelGui(this, messages);
        MenuGui menuGui = new MenuGui(this, levelGui, messages);
        setupGui = new SetupGui(this, presets, messages);
        commands = new CoreCommands(this, messages, menuGui, levelGui);
        getCommand("balance").setExecutor(commands);
        getCommand("balance").setTabCompleter(commands);
        getCommand("pay").setExecutor(commands);
        getCommand("pay").setTabCompleter(commands);
        getCommand("lotus").setExecutor(commands);
        getCommand("lotus").setTabCompleter(commands);
        getCommand("level").setExecutor(commands);
        getCommand("level").setTabCompleter(commands);
        getCommand("menu").setExecutor(commands);
        getCommand("menu").setTabCompleter(commands);
        getServer().getPluginManager().registerEvents(menuGui, this);
        getServer().getPluginManager().registerEvents(setupGui, this);
        getServer().getPluginManager().registerEvents(levelGui, this);
        getServer().getPluginManager().registerEvents(this, this);

        // Resolve the economy provider before ensuring online
        // players: in vault-external mode a new player must not be
        // granted the Lotus starting balance.
        syncEconomyProvider();
        for (Player player : getServer().getOnlinePlayers()) {
            ensurePlayer(player);
        }

        syncIntegrations();
        scheduleExternalEconomyRetry();

        getLogger().info("Difficulty: " + coreConfig.difficulty + ".");
        getLogger().info("LotusCore enabled. Players known: " + store.size()
                + ", max level " + coreConfig.curve.getMaxLevel()
                + ", lifetime level prizes " + coreConfig.curve.getLifetimePrizeCoins()
                + " " + coreConfig.currencyName + ".");
        if (firstInstall) {
            getLogger().info("First install: config.yml and messages.yml "
                    + "created in plugins/LotusCore/. Difficulty is "
                    + coreConfig.difficulty.preset + ", new players start "
                    + "with " + coreConfig.scaledStartingBalance() + " "
                    + coreConfig.currencyName + ". Everyone can use "
                    + "/lotus menu, /lotus balance, /lotus pay and "
                    + "/lotus level (lotus.player defaults to true); "
                    + "admin commands are op-only (lotus.admin). "
                    + "Type /lotus help in game. If LotusWorld is "
                    + "installed, set the lobby with /lotusworld setlobby.");
        }
        scheduleLuckPermsSetup();
        warnIfOfflineWithoutAuth();
    }

    /**
     * Lotus has no login system. On an offline-mode server anyone can
     * join with any name - including an op's name, inheriting op,
     * Coins, claims and homes. Say so loudly at startup when no known
     * auth plugin is present; online-mode needs nothing.
     */
    private void warnIfOfflineWithoutAuth() {
        try {
            if (Bukkit.getOnlineMode()) {
                return;
            }
            String[] authPlugins = {"AuthMe", "EasyAuth", "nLogin",
                    "LoginSecurity", "JPremium", "FastLogin", "LibreLogin",
                    "CrazyLogin", "UserLogin", "xAuth", "OpeNLogin"};
            for (String name : authPlugins) {
                Plugin auth = Bukkit.getPluginManager().getPlugin(name);
                if (auth != null && auth.isEnabled()) {
                    getLogger().info("Offline-mode server with auth plugin "
                            + name + " detected.");
                    return;
                }
            }
            getLogger().severe("OFFLINE-MODE WITHOUT AUTH: anyone can join "
                    + "with any name, including an operator's name, and "
                    + "inherit op, Coins, claims and homes. Lotus has no "
                    + "login system. Install an auth plugin (AuthMe / "
                    + "EasyAuth / nLogin) or set online-mode=true in "
                    + "server.properties.");
        } catch (Throwable t) {
            // Never let the warning break enable.
        }
    }

    /**
     * Append bundled config keys an older config.yml lacks (whole new
     * top-level sections only, same rule as messages.yml: the existing
     * file is never rewritten, comments and edits survive). Missing
     * sub-keys of an existing section still apply from CoreConfig
     * defaults in memory.
     */
    private void mergeConfigDefaults(File configFile) {
        Messages.mergeConfigDefaults(configFile, getResource("config.yml"),
                getLogger());
    }

    /**
     * One-time LuckPerms preset groups, delayed so LuckPerms (a
     * softdepend) is fully enabled, async because the setup joins
     * LuckPerms futures. Marker/auto-setup/absent handling lives in
     * LuckPermsSetup; safe to call on every enable and reload.
     */
    private void scheduleLuckPermsSetup() {
        if (new File(getDataFolder(), LuckPermsSetup.MARKER_NAME).exists()) {
            return;
        }
        Plugin luckPermsNow = Bukkit.getPluginManager().getPlugin("LuckPerms");
        boolean presentNow = luckPermsNow != null && luckPermsNow.isEnabled();
        if ((!presentNow || !coreConfig.permissionsAutoSetup)
                && luckPermsSkipLogged) {
            return;
        }
        if (!luckPermsSetupRunning.compareAndSet(false, true)) {
            return;
        }
        if (!presentNow || !coreConfig.permissionsAutoSetup) {
            luckPermsSkipLogged = true;
        }
        final boolean autoSetup = coreConfig.permissionsAutoSetup;
        final boolean ownerWildcard = coreConfig.permissionsOwnerWildcard;
        final File dataFolder = getDataFolder();
        Bukkit.getScheduler().runTaskLaterAsynchronously(this, new Runnable() {
            @Override
            public void run() {
                try {
                    Plugin luckPerms = Bukkit.getPluginManager()
                            .getPlugin("LuckPerms");
                    LuckPermsSetup.run(getLogger(), dataFolder, autoSetup,
                            luckPerms != null && luckPerms.isEnabled(),
                            ownerWildcard);
                } finally {
                    luckPermsSetupRunning.set(false);
                }
            }
        }, 40L);
    }

    @Override
    public void onDisable() {
        Bukkit.getServicesManager().unregisterAll(this);
        LotusCoreApi.set(null);
        unregisterIntegrations();
        if (database != null) {
            if (store != null) {
                java.util.List<PlayerData> rejected =
                        new java.util.ArrayList<PlayerData>();
                for (PlayerData data : store.all()) {
                    if (!database.savePlayerAsync(data)) {
                        rejected.add(data);
                    }
                }
                if (!rejected.isEmpty()) {
                    // Bounded queue was full (more known players
                    // than pending slots): drain, then retry once
                    // so every final snapshot lands before close.
                    database.flushSync();
                    for (PlayerData data : rejected) {
                        database.savePlayerAsync(data);
                    }
                }
            }
            // close() drains the async writer before closing the file.
            database.close();
            database = null;
        }
        getLogger().info("LotusCore disabled.");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        ensurePlayer(event.getPlayer());
        // First-install wizard prompt: admins only, until a profile
        // is picked or setup.completed is set. Never blocks play.
        if (coreConfig != null && !coreConfig.setupCompleted
                && coreConfig.setupPrompt && messages != null
                && event.getPlayer().hasPermission(
                        coreConfig.permissionAdmin)) {
            messages.send(event.getPlayer(), "setup-prompt");
        }
    }

    /**
     * Config schema migration (config-version) for Core and every
     * sibling module config on disk. Core enables first (modules
     * depend on it), so siblings are migrated before they read
     * their config. Newer-than-known files are left untouched.
     */
    private void migrateConfigSchemas(File coreConfigFile) {
        migrateOne("LotusCore", coreConfigFile);
        File pluginsDir = getDataFolder().getParentFile();
        if (pluginsDir == null) return;
        String[] modules = {"LotusSkills", "LotusShop", "LotusWorld",
                "LotusEnchants", "LotusChance", "LotusPets"};
        for (String name : modules) {
            migrateOne(name, new File(new File(pluginsDir, name),
                    "config.yml"));
        }
    }

    private void migrateOne(String name, File file) {
        if (!file.exists()) return;
        if (YamlGuard.backupIfCorrupt(file, getLogger()) != null) {
            getLogger().warning(name + " config schema migration "
                    + "skipped: file is corrupt (see above).");
            return;
        }
        try {
            java.util.List<String> lines = new java.util.ArrayList<String>(
                    java.nio.file.Files.readAllLines(file.toPath(),
                            StandardCharsets.UTF_8));
            int from = SchemaMigrator.migrate(lines);
            if (from < SchemaMigrator.CURRENT_VERSION) {
                // Backup + atomic rename: if the backup cannot be
                // made, the migration write is skipped and the
                // owner's file stays exactly as it was (in-memory
                // defaults still apply; retry next enable).
                ConfigBackup.writeLinesAtomically(file, lines,
                        getLogger());
                getLogger().info(name + " config migrated schema "
                        + from + " -> " + SchemaMigrator.CURRENT_VERSION
                        + ".");
            }
        } catch (Exception e) {
            getLogger().warning(name + " config schema migration "
                    + "failed, continuing: " + e.getMessage());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        if (commands != null) {
            commands.forget(uuid);
        }
        PlayerData data = store == null ? null : store.get(uuid);
        if (data != null && database != null) {
            database.savePlayerAsync(data);
        }
    }

    private void ensurePlayer(Player player) {
        synchronized (store) {
            PlayerData data = store.get(player.getUniqueId());
            long now = System.currentTimeMillis();
            if (data == null) {
                // External balances belong to the other plugin,
                // starting balance included; Lotus grants nothing.
                long starting = economy != null && economy.isExternalActive()
                        ? 0L : coreConfig.scaledStartingBalance();
                data = new PlayerData(player.getUniqueId(), player.getName(),
                        starting, 0L, now, now);
                store.put(data);
                database.savePlayerAsync(data);
                if (starting > 0L) {
                    database.logTransactionAsync(player.getUniqueId(), starting,
                            starting, "starting-balance");
                }
                getLogger().info("New player " + player.getName()
                        + (economy != null && economy.isExternalActive()
                                ? " created (balance held by "
                                        + economy.externalName() + ")."
                                : " created with " + starting
                                        + " starting coins."));
            } else {
                data.setName(player.getName());
                data.setLastJoin(now);
                store.put(data);
                database.savePlayerAsync(data);
            }
        }
    }

    /**
     * Create an account for a UUID that has never joined (Vault
     * createPlayerAccount). Returns false when the account exists
     * already handled by caller, true when created or present.
     */
    public boolean createAccount(UUID uuid, String name) {
        if (uuid == null || store == null || database == null) {
            return false;
        }
        synchronized (store) {
            if (store.get(uuid) != null) {
                return true;
            }
            long now = System.currentTimeMillis();
            long starting = economy != null && economy.isExternalActive()
                    ? 0L : coreConfig.scaledStartingBalance();
            PlayerData data = new PlayerData(uuid, name == null ? "" : name,
                    starting, 0L, now, now);
            store.put(data);
            database.savePlayerAsync(data);
            if (starting > 0L) {
                database.logTransactionAsync(uuid, starting, starting,
                        "starting-balance");
            }
            return true;
        }
    }

    /** Outcome of a live reload, for honest command replies. */
    public static final class ReloadResult {
        /** Core config+messages reloaded (false = kept previous). */
        public boolean coreReloaded;
        /** Other Lotus modules reloaded successfully. */
        public int modulesReloaded;
        /** Other modules whose reloadLotus() threw/was missing. */
        public final java.util.List<String> failedModules =
                new java.util.ArrayList<String>();

        public boolean ok() {
            return coreReloaded && failedModules.isEmpty();
        }
    }

    /**
     * Reload config + messages and push the new values into the live
     * services (economy cap, level curve, currency, difficulty, GUI, commands,
     * integrations). Only storage.file needs a restart. This is the
     * method /lotus reload calls on every Lotus module by reflection.
     * A corrupt config.yml/messages.yml is backed up and the
     * previous values stay live (see reloadLotusChecked).
     */
    public void reloadLotus() {
        reloadLotusChecked();
    }

    /**
     * reloadLotus with an honest result: false when config.yml or
     * messages.yml is corrupt YAML (backed up, left untouched,
     * previous snapshot/messages kept - Bukkit's reloadConfig would
     * otherwise swap in empty-config defaults and lose every owner
     * setting until the file is fixed).
     */
    public boolean reloadLotusChecked() {
        File configFile = new File(getDataFolder(), "config.yml");
        if (YamlGuard.backupIfCorrupt(configFile, getLogger()) != null) {
            // Messages are independent: still reload them.
            if (messages != null) {
                messages.reload(new File(getDataFolder(), "messages.yml"),
                        getResource("messages.yml"));
            }
            getLogger().severe("LotusCore reload aborted: config.yml "
                    + "is corrupt; previous config stays live.");
            return false;
        }
        String oldStorageFile = coreConfig == null ? null : coreConfig.storageFile;
        reloadConfig();
        CoreConfig fresh = new CoreConfig(getLogger(), getConfig());
        coreConfig = fresh;
        if (oldStorageFile != null && !oldStorageFile.equals(fresh.storageFile)) {
            getLogger().warning("config storage.file changed to '" + fresh.storageFile
                    + "'; that needs a server restart, still using '" + oldStorageFile + "'.");
        }
        boolean messagesOk = true;
        if (messages != null) {
            messagesOk = messages.reload(
                    new File(getDataFolder(), "messages.yml"),
                    getResource("messages.yml"));
        }
        if (economy != null) {
            economy.setMaxBalance(fresh.maxBalance);
        }
        if (level != null) {
            level.setCurve(fresh.curve);
            level.setTelekinesisUnlockLevel(fresh.telekinesisUnlockLevel);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api != null) {
            api.setCurrencyName(fresh.currencyName);
            api.setDifficulty(fresh.difficulty);
            api.setProfile(fresh.profile);
        }
        boolean customItemsOk = true;
        if (customItems != null) {
            customItemsOk = customItems.reload();
        }
        lastEconomyState = null; // reload re-reports the provider state
        syncIntegrations();
        if (commands != null) {
            commands.refreshSubcommandPermissions();
        }
        scheduleLuckPermsSetup();
        getLogger().info("Difficulty: " + fresh.difficulty + ".");
        getLogger().info("LotusCore reloaded. Max level " + fresh.curve.getMaxLevel()
                + ", lifetime level prizes " + fresh.curve.getLifetimePrizeCoins()
                + " " + fresh.currencyName + ".");
        return messagesOk && customItemsOk;
    }

    /** Kept for compatibility; same as reloadLotus(). */
    public void reloadLotusConfig() {
        reloadLotus();
    }

    /**
     * /lotus reload: reload Core, then every other enabled Lotus module
     * via its public reloadLotus() method (reflection, so Core never
     * depends on a module). Returns how many OTHER modules reloaded
     * (Core itself is not in the count; the reply says so).
     */
    public int reloadAllLotus() {
        return reloadAllLotusChecked().modulesReloaded;
    }

    /**
     * reloadAllLotus with failures named: a module counts only when
     * its reloadLotus() returned normally, and Core counts as
     * reloaded only when its config/messages actually parsed.
     */
    public ReloadResult reloadAllLotusChecked() {
        ReloadResult result = new ReloadResult();
        result.coreReloaded = reloadLotusChecked();
        String[] modules = {"LotusSkills", "LotusShop", "LotusWorld",
                "LotusEnchants", "LotusChance", "LotusPets"};
        for (String name : modules) {
            Plugin module = getServer().getPluginManager().getPlugin(name);
            if (module == null || !module.isEnabled()) {
                continue;
            }
            try {
                Method method = module.getClass().getMethod("reloadLotus");
                method.invoke(module);
                result.modulesReloaded++;
            } catch (Exception e) {
                result.failedModules.add(name);
                getLogger().warning(name + " reloadLotus() failed: " + e);
            }
        }
        return result;
    }

    // ---- optional integrations: present + config toggle, guarded ----

    private void syncIntegrations() {
        boolean wantPapi = coreConfig.integrationPlaceholderApi
                && getServer().getPluginManager().getPlugin("PlaceholderAPI") != null;
        if (wantPapi && placeholderExpansion == null) {
            try {
                placeholderExpansion = IntegrationRegistrar.registerPlaceholderApi(this);
                getLogger().info(placeholderExpansion != null
                        ? "PlaceholderAPI expansion 'lotus' registered."
                        : "PlaceholderAPI refused the 'lotus' expansion.");
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI integration failed: " + t);
                placeholderExpansion = null;
            }
        } else if (!wantPapi && placeholderExpansion != null) {
            unregisterPlaceholderApi();
        }

        syncEconomyProvider();
    }

    /**
     * economy.provider, both ways. lotus (default): Lotus balances,
     * and LotusCore registers as the Vault Economy provider when
     * Vault is installed and integrations.vault is on.
     * vault-external: another plugin's Vault economy holds every
     * Lotus balance; LotusCore's own provider is unregistered so it
     * cannot shadow the external one, and a missing Vault/provider
     * logs a clear WARN and falls back to lotus balances.
     * State changes log once; /lotus reload re-reports.
     */
    private void syncEconomyProvider() {
        if (economy == null || coreConfig == null) {
            return;
        }
        boolean vaultInstalled =
                getServer().getPluginManager().getPlugin("Vault") != null;
        if (coreConfig.economyProvider == EconomyProvider.VAULT_EXTERNAL) {
            unregisterVault();
            if (!vaultInstalled) {
                economy.setExternalEconomy(null);
                logEconomyState("fallback:no-vault", true,
                        "economy.provider is vault-external but Vault is "
                        + "not installed. Falling back to Lotus balances. "
                        + "Install Vault plus an economy plugin "
                        + "(EssentialsX etc.), or set "
                        + "economy.provider: lotus.");
                return;
            }
            try {
                ExternalEconomy external =
                        IntegrationRegistrar.lookupExternalVault();
                if (external == null) {
                    economy.setExternalEconomy(null);
                    logEconomyState("fallback:no-provider", true,
                            "economy.provider is vault-external and Vault "
                            + "is installed, but no external Economy "
                            + "provider is registered (an economy plugin "
                            + "such as EssentialsX is missing or has not "
                            + "enabled yet). Falling back to Lotus "
                            + "balances; rechecking shortly after "
                            + "startup and on /lotus reload.");
                } else {
                    economy.setExternalEconomy(external);
                    logEconomyState("external:" + economy.externalName(),
                            false,
                            "Economy provider: vault-external ("
                            + economy.externalName() + "). Every Lotus "
                            + "balance, /pay, shop and reward uses that "
                            + "economy; economy.starting-balance does "
                            + "not apply, economy.max-balance still caps "
                            + "Lotus adds. Switching provider does not "
                            + "migrate balances.");
                }
            } catch (Throwable t) {
                economy.setExternalEconomy(null);
                logEconomyState("fallback:error", true,
                        "economy.provider is vault-external but reading "
                        + "the Vault Economy provider failed (" + t
                        + "). Falling back to Lotus balances.");
            }
            return;
        }
        economy.setExternalEconomy(null);
        boolean wantVault = coreConfig.integrationVault && vaultInstalled;
        if (wantVault && vaultProvider == null) {
            try {
                vaultProvider = IntegrationRegistrar.registerVault(this);
                logEconomyState("lotus+vault", false,
                        "Vault Economy provider registered (LotusCore).");
            } catch (Throwable t) {
                getLogger().warning("Vault integration failed: " + t);
                vaultProvider = null;
                lastEconomyState = "lotus";
            }
        } else if (!wantVault && vaultProvider != null) {
            unregisterVault();
            lastEconomyState = "lotus";
        } else if (vaultProvider == null) {
            lastEconomyState = "lotus";
        }
    }

    private void logEconomyState(String state, boolean warning,
                                 String message) {
        if (state.equals(lastEconomyState)) {
            return;
        }
        lastEconomyState = state;
        if (warning) {
            getLogger().warning(message);
        } else {
            getLogger().info(message);
        }
    }

    /**
     * Economy plugins enable in no guaranteed order relative to
     * LotusCore, so a vault-external provider that registers after
     * Core is picked up one second after startup. Only when Vault
     * is present but no provider was found yet - a missing Vault
     * plugin cannot appear without a restart.
     */
    private void scheduleExternalEconomyRetry() {
        if (coreConfig.economyProvider != EconomyProvider.VAULT_EXTERNAL
                || economy.isExternalActive()
                || getServer().getPluginManager().getPlugin("Vault") == null) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, new Runnable() {
            @Override
            public void run() {
                syncEconomyProvider();
            }
        }, 20L);
    }

    private void unregisterIntegrations() {
        unregisterPlaceholderApi();
        unregisterVault();
        if (economy != null) {
            economy.setExternalEconomy(null);
        }
    }

    private void unregisterPlaceholderApi() {
        if (placeholderExpansion != null) {
            try {
                IntegrationRegistrar.unregisterPlaceholderApi(placeholderExpansion);
            } catch (Throwable t) {
                getLogger().warning("PlaceholderAPI unregister failed: " + t);
            }
            placeholderExpansion = null;
        }
    }

    private void unregisterVault() {
        if (vaultProvider != null) {
            try {
                IntegrationRegistrar.unregisterVault(this, vaultProvider);
            } catch (Throwable t) {
                getLogger().warning("Vault unregister failed: " + t);
            }
            vaultProvider = null;
        }
    }
}
