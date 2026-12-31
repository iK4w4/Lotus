package io.github.ik4w4.lotus.world;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Score;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.logging.Level;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * LotusWorld: lobby (setup wizard, templates, hologram), NPCs,
 * claims, RTP, homes, daily, boss, chat/tab/sidebar.
 * No telemetry, no auto-download, no auto-update.
 *
 * Public API for other modules:
 *   reloadLotus()                  live reload config/messages/presentation/NPCs
 *   placeholderValue(uuid, key)    claim_count, home_count, rank, level, ...
 *   events in io.github.ik4w4.lotus.world.api.event
 */
public final class LotusWorldPlugin extends JavaPlugin {
    WorldStore store;
    Messages messages;
    LotusCoreApi api;
    volatile WorldConfig cfg;

    final Map<UUID, Integer> npcIdByEntity = new ConcurrentHashMap<UUID, Integer>();
    final Map<UUID, ArmorStand> npcEntities = new ConcurrentHashMap<UUID, ArmorStand>();
    final Map<UUID, Location[]> claimPos = new ConcurrentHashMap<UUID, Location[]>();
    final Map<UUID, Long> rtpCooldown = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> backCooldown = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> homeCooldown = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> tpaCooldown = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> npcClickAt = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, UUID> tpaFrom = new ConcurrentHashMap<UUID, UUID>();
    final Map<UUID, Long> tpaAt = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, Long> rtpToken = new ConcurrentHashMap<UUID, Long>();
    final Map<UUID, List<String>> lastSidebarLines =
            new ConcurrentHashMap<UUID, List<String>>();
    /**
     * Immutable chat state per player, written ONLY on the main
     * thread (refreshPresentation) and read by the async chat
     * handler. Async chat must never read Bukkit/Core player state
     * (permissions, ping, location, level, balance) off-thread.
     */
    final Map<UUID, WorldMath.ChatSnapshot> chatSnapshots =
            new ConcurrentHashMap<UUID, WorldMath.ChatSnapshot>();
    /** Last tab header/footer/name sent per player (skip resends). */
    private final Map<UUID, String> lastTabText =
            new ConcurrentHashMap<UUID, String>();
    /**
     * Last team signature (team+prefix+suffix) per viewer:player, so
     * an unchanged nametag/tab placement is not resent every refresh.
     */
    private final Map<String, String> lastTeamSig =
            new ConcurrentHashMap<String, String>();
    final Set<UUID> rtpInProgress =
            Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());
    /** Serialises claim buy/remove so charge/refund can never double-fire. */
    final Object claimLock = new Object();
    final LobbyManager lobbyManager = new LobbyManager(this);
    final LobbyGui lobbyGui = new LobbyGui(this);
    final BossService bossService = new BossService(this);
    final BossGui bossGui = new BossGui(this);
    boolean routerRegistered;
    private final List<BukkitTask> tasks = new ArrayList<BukkitTask>();
    private final Set<String> warnedSounds =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    static final class Rank {
        String name, prefix, permission; int weight;
        /** Place sorted by weight desc (0 = heaviest); tab/nametag sort. */
        int ordinal;
    }
    volatile List<Rank> ranks = Collections.emptyList();
    volatile int maxRankWeight = 0;

    @Override
    public void onEnable() {
        // Boss moved here from LotusShop: snapshot which boss keys
        // this install already has BEFORE defaults are merged in,
        // so migration only fills gaps (see migrateBossFromShop).
        java.util.Set<String> preBossConfigKeys = existingKeys(
                new File(getDataFolder(), "config.yml"),
                BOSS_CONFIG_KEYS);
        java.util.Set<String> preBossMessageKeys = existingKeys(
                new File(getDataFolder(), "messages.yml"),
                BOSS_MESSAGE_KEYS);
        boolean hadConfig = new File(getDataFolder(), "config.yml").exists();
        saveDefaultConfig();
        if (hadConfig) {
            Messages.mergeConfigDefaults(
                    new File(getDataFolder(), "config.yml"),
                    getResource("config.yml"), getLogger());
        }
        if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
        messages = new Messages(new File(getDataFolder(), "messages.yml"),
                getResource("messages.yml"), getLogger());
        cfg = WorldConfig.load(getConfig(), getLogger());
        api = LotusCoreApi.get();
        if (api == null) {
            getLogger().severe("LotusCore not found, disabling LotusWorld.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            store = new WorldStore(new File(getDataFolder(), "world.db"), getLogger());
        } catch (Exception e) {
            getLogger().severe("SQLite unavailable (" + e.getMessage()
                    + "), disabling LotusWorld. No fake fallback.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        migrateBossFromShop(preBossConfigKeys, preBossMessageKeys);
        loadRanks();
        WorldCommands commands = new WorldCommands(this);
        String[] names = {"lotusworld", "lobby", "spawn", "claim", "rtp", "rtpback",
                "sethome", "home", "delhome", "back", "tpa", "tpaccept", "tpdeny",
                "daily", "boss", "rules", "commands"};
        for (String n : names) {
            if (getCommand(n) != null) {
                getCommand(n).setExecutor(commands);
                getCommand(n).setTabCompleter(commands);
            }
        }
        registerWithCore(commands);
        getServer().getPluginManager().registerEvents(new WorldListeners(this), this);
        // Config spawn/NPC positions are authoritative: sync into the
        // DB before spawning anything. Generation never runs here.
        lobbyManager.syncFromConfig();
        if (cfg.fNpc) spawnAllNpcs();
        lobbyManager.refreshHologram();
        scheduleTasks();
        refreshPresentation();
        getLogger().info("LotusWorld enabled: " + store.claims.size() + " claims, "
                + store.npcs.size() + " NPCs, lobby "
                + (lobbyLocation() == null ? "not set" : "set") + ".");
    }


    // ---- boss migration from LotusShop (one-way, once) ----
    private static final String[] BOSS_CONFIG_KEYS = {
            "features.boss", "world-blacklists.boss", "gui.titles.boss",
            "gui.click-cooldown-ms", "boss.name", "boss.entity-preference",
            "boss.hp-base", "boss.hp-per-extra-player", "boss.radius",
            "boss.cooldown-hours", "boss.cooldown-minutes",
            "boss.reward-radius", "boss.reward-pool", "boss.level-xp",
            "boss.crate-key-each", "boss.min-damage-percent"};
    /** World nested message key -> old LotusShop flat key. */
    private static final String[][] BOSS_MESSAGE_MAP = {
            {"boss.cooldown", "boss-cooldown"},
            {"boss.spawned", "boss-spawned"},
            {"boss.reward", "boss-reward"},
            {"boss.reward-no-key", "boss-reward-no-key"},
            {"boss.reward-coins", "boss-reward-coins"},
            {"boss.reward-coins-no-key", "boss-reward-coins-no-key"},
            {"boss.no-spot", "boss-no-spot"},
            {"boss.active", "boss-active"},
            {"boss.faded", "boss-faded"},
            {"boss.no-reward", "boss-no-reward"},
            {"boss.damage", "boss-damage"},
            {"boss.purse-clamped", "purse-clamped"},
            {"boss.world-blocked", "world-blocked"}};
    private static final String[] BOSS_MESSAGE_KEYS = {
            "boss.cooldown", "boss.spawned", "boss.reward",
            "boss.reward-no-key", "boss.reward-coins",
            "boss.reward-coins-no-key", "boss.no-spot", "boss.active",
            "boss.faded", "boss.no-reward", "boss.damage",
            "boss.purse-clamped", "boss.world-blocked"};

    /** Which of {@code keys} the file already defines (pre-merge). */
    private static java.util.Set<String> existingKeys(File file,
                                                      String[] keys) {
        java.util.Set<String> found = new java.util.HashSet<String>();
        if (file == null || !file.isFile()) return found;
        try {
            org.bukkit.configuration.file.YamlConfiguration yml =
                    org.bukkit.configuration.file.YamlConfiguration
                            .loadConfiguration(file);
            for (String key : keys) {
                if (yml.contains(key)) found.add(key);
            }
        } catch (Exception ignored) { }
        return found;
    }

    /**
     * One-time boss move from LotusShop: config values, messages
     * and boss_last cooldown rows copy over only where this
     * install does not already define them (snapshot taken before
     * defaults merged), so owner edits here always win and stale
     * shop files never overwrite them on later restarts (meta
     * marker). Shop files/DB are left untouched as the source.
     * Writes keep comments (LobbyConfigWriter line edits) and are
     * backed up first. No LotusShop folder yet = retry next
     * enable; a failure also retries (marker only on success).
     */
    private void migrateBossFromShop(
            java.util.Set<String> preConfigKeys,
            java.util.Set<String> preMessageKeys) {
        if (store == null || store.meta("boss-shop-migration") != null) {
            return;
        }
        File shopDir = new File(getDataFolder().getParentFile(),
                "LotusShop");
        File shopConfig = new File(shopDir, "config.yml");
        File shopMessages = new File(shopDir, "messages.yml");
        File shopDb = new File(shopDir, "shop.db");
        if (!shopConfig.isFile() && !shopMessages.isFile()
                && !shopDb.isFile()) {
            return;
        }
        try {
            int copied = 0;
            if (shopConfig.isFile()) {
                copied += copyBossValues(shopConfig,
                        new File(getDataFolder(), "config.yml"),
                        BOSS_CONFIG_KEYS, preConfigKeys, null);
            }
            if (shopMessages.isFile()) {
                copied += copyBossValues(shopMessages,
                        new File(getDataFolder(), "messages.yml"),
                        BOSS_MESSAGE_KEYS, preMessageKeys,
                        BOSS_MESSAGE_MAP);
            }
            int rows = store.migrateBossFromShopDb(shopDb);
            if (copied > 0) {
                reloadConfig();
                cfg = WorldConfig.load(getConfig(), getLogger());
                messages.reload(new File(getDataFolder(),
                        "messages.yml"), getResource("messages.yml"));
            }
            store.setMeta("boss-shop-migration", "1");
            store.flushSync();
            if (copied > 0 || rows > 0) {
                getLogger().info("LotusWorld boss migration from "
                        + "LotusShop: " + copied + " config/message "
                        + "value(s), " + rows + " cooldown row(s).");
            }
        } catch (Exception e) {
            getLogger().warning("LotusWorld boss migration from "
                    + "LotusShop skipped (retry next enable): " + e);
        }
    }

    /**
     * Copy {@code keys} from the old shop file into the world file
     * for keys the world file did not already define. {@code map}
     * (messages) renames old flat keys to nested world keys.
     * Returns values copied; writes only when something changed.
     */
    private int copyBossValues(File from, File to, String[] keys,
            java.util.Set<String> preExisting, String[][] map)
            throws Exception {
        org.bukkit.configuration.file.YamlConfiguration old =
                org.bukkit.configuration.file.YamlConfiguration
                        .loadConfiguration(from);
        String text = new String(java.nio.file.Files.readAllBytes(
                to.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        int copied = 0;
        for (String key : keys) {
            if (preExisting.contains(key)) continue;
            String oldKey = key;
            if (map != null) {
                for (String[] pair : map) {
                    if (pair[0].equals(key)) oldKey = pair[1];
                }
            }
            if (!old.contains(oldKey)) continue;
            Object value = old.get(oldKey);
            String[] path = key.split("\\.");
            if (value instanceof List) {
                List<String> items = new ArrayList<String>();
                for (Object o : (List<?>) value) {
                    items.add(String.valueOf(o));
                }
                text = LobbyConfigWriter.setStringList(text, path, items);
            } else if (value instanceof Boolean
                    || value instanceof Number) {
                text = LobbyConfigWriter.setScalar(text, path,
                        String.valueOf(value));
            } else if (value != null) {
                text = LobbyConfigWriter.setScalar(text, path,
                        LobbyConfigWriter.quote(String.valueOf(value)));
            } else {
                continue;
            }
            copied++;
        }
        if (copied > 0) {
            io.github.ik4w4.lotus.core.config.ConfigBackup
                    .writeTextAtomically(to, text, getLogger());
        }
        return copied;
    }

    /**
     * /lotus <sub> namespace + module registry via LotusCore when the
     * router API is present. Old Core: registration returns false and
     * the short commands stay fully working (see shortAliasesOn()).
     * Player subs carry lotus.world.use, the admin sub "world"
     * (/lotus world ...) carries lotus.world.admin; dispatch()
     * re-checks both in code.
     */
    private void registerWithCore(final WorldCommands commands) {
        LotusRouter.registerModule(getLogger(), "LotusWorld",
                getDescription().getVersion());
        String[] subs = {"daily", "boss", "claim", "home", "sethome", "delhome",
                "tpa", "tpaccept", "tpdeny", "rtp", "rtpback", "back",
                "lobby", "spawn", "rules", "commands"};
        for (final String sub : subs) {
            boolean ok = LotusRouter.registerSubcommand(getLogger(), sub,
                    "lotus.world.use", "/lotus " + sub,
                    new LotusRouter.Handler() {
                public boolean execute(CommandSender sender, String[] args) {
                    return commands.dispatch(sender, sub, args);
                }
                public List<String> complete(CommandSender sender, String[] args) {
                    return commands.complete(sender, sub, args);
                }
            });
            routerRegistered = routerRegistered || ok;
        }
        boolean adminOk = LotusRouter.registerSubcommand(getLogger(), "world",
                "lotus.world.admin", "/lotus world <...>",
                new LotusRouter.Handler() {
            public boolean execute(CommandSender sender, String[] args) {
                return commands.dispatch(sender, "world", args);
            }
            public List<String> complete(CommandSender sender, String[] args) {
                return commands.complete(sender, "world", args);
            }
        });
        routerRegistered = routerRegistered || adminOk;
        if (!routerRegistered) {
            getLogger().info("LotusCore router API not found; "
                    + "/lotus subcommands unavailable, short commands active.");
        }
    }

    /** Short aliases obey config, unless the router is missing. */
    boolean shortAliasesOn() {
        return routerRegistered ? cfg.shortAliases : true;
    }

    @Override
    public void onDisable() {
        for (String sub : new String[]{"daily", "boss", "claim", "home",
                "sethome", "delhome", "tpa", "tpaccept", "tpdeny", "rtp",
                "rtpback", "back", "lobby", "spawn", "rules", "commands",
                "world"}) {
            LotusRouter.unregisterSubcommand(sub);
        }
        for (BukkitTask task : tasks) task.cancel();
        tasks.clear();
        bossGui.closeAll();
        bossService.shutdown();
        // Save back locations and clear our presentation before flushing.
        if (store != null && cfg != null && cfg.fBack) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!inLobby(p.getLocation())) {
                    WorldStore.State state = store.state(p.getUniqueId());
                    state.back = fromLocation(p.getLocation());
                    state.backSetAt = System.currentTimeMillis();
                    store.saveState(p.getUniqueId());
                }
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) clearPresentation(p);
        despawnAllNpcs();
        lobbyManager.despawnHologram();
        claimPos.clear(); tpaFrom.clear(); tpaAt.clear();
        chatSnapshots.clear();
        rtpInProgress.clear(); npcClickAt.clear();
        rtpToken.clear(); lastSidebarLines.clear();
        if (store != null) store.close();
        getLogger().info("LotusWorld disabled.");
    }

    /**
     * Live reload: config.yml (validated, WARN + default on bad values),
     * messages.yml, ranks, task intervals, NPC entities (respawned so name/
     * helmet/command changes apply; despawned when the feature is off) and
     * tab/sidebar for everyone online. Safe to call from the main thread.
     */
    public void reloadLotus() {
        if (messages == null) {
            if (!new java.io.File(getDataFolder(), "messages.yml").exists()) saveResource("messages.yml", false);
            messages = new Messages(new File(getDataFolder(), "messages.yml"),
                    getResource("messages.yml"), getLogger());
        }
        reloadConfig();
        cfg = WorldConfig.load(getConfig(), getLogger());
        bossGui.closeAll();
        // Re-resolve the sidebar number format so toggling
        // sidebar-hide-numbers (or retrying after a failure) takes
        // effect on reload instead of staying latched unavailable.
        resetSidebarNumberFormat();
        File msgFile = new File(getDataFolder(), "messages.yml");
        if (!msgFile.exists()) saveResource("messages.yml", false);
        messages.reload(msgFile, getResource("messages.yml"));
        loadRanks();
        if (store == null || api == null) {
            getLogger().warning("LotusWorld reload: config/messages only, "
                    + "plugin not fully enabled.");
            return;
        }
        scheduleTasks();
        despawnAllNpcs();
        lobbyManager.despawnHologram();
        lobbyManager.syncFromConfig();
        if (cfg.fNpc) spawnAllNpcs();
        lobbyManager.refreshHologram();
        refreshPresentation();
        getLogger().info("LotusWorld reloaded.");
    }

    private void scheduleTasks() {
        // Initial delays staggered (+0/+11/+23/+37/+5) so the
        // 20/40/200-tick tasks do not all land on the same tick;
        // periods unchanged.
        for (BukkitTask task : tasks) task.cancel();
        tasks.clear();
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { refreshPresentation(); }
        }, cfg.sidebarTicks, cfg.sidebarTicks));
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { if (cfg.fNpc) npcLook(); }
        }, cfg.npcLookTicks + 11L, cfg.npcLookTicks));
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { voidRescue(); }
        }, cfg.voidTicks + 23L, cfg.voidTicks));
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { cleanupTransient(); }
        }, cfg.cleanupTicks + 37L, cfg.cleanupTicks));
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { lobbyManager.particleTick(); }
        }, cfg.particlesIntervalTicks + 5L, cfg.particlesIntervalTicks));
        // Boss tracking prune (dead/vanished without a death event).
        tasks.add(getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() { bossService.pruneBosses(); }
        }, 20L * 60L + 17L, 20L * 60L));
    }

    /** Expire stale tpa requests and prune old cooldown entries. */
    void cleanupTransient() {
        long now = System.currentTimeMillis();
        long tpaTimeout = cfg.tpaTimeoutSeconds * 1000L;
        for (Map.Entry<UUID, Long> e : tpaAt.entrySet()) {
            if (now - e.getValue() > tpaTimeout) {
                tpaAt.remove(e.getKey());
                tpaFrom.remove(e.getKey());
            }
        }
        prune(rtpCooldown, now, cfg.rtpCooldownSeconds * 1000L);
        prune(backCooldown, now, cfg.backCooldownSeconds * 1000L);
        prune(homeCooldown, now, cfg.homeCooldownSeconds * 1000L);
        prune(tpaCooldown, now, cfg.tpaCooldownSeconds * 1000L);
        prune(npcClickAt, now, Math.max(cfg.npcClickCooldownMs, 1000));
        lobbyGui.prunePrompts();
    }

    private static void prune(Map<UUID, Long> map, long now, long keepMs) {
        if (keepMs <= 0) { map.clear(); return; }
        for (Map.Entry<UUID, Long> e : map.entrySet()) {
            if (now - e.getValue() > keepMs) map.remove(e.getKey());
        }
    }

    void loadRanks() {
        List<Rank> loaded = new ArrayList<Rank>();
        int maxWeight = 0;
        Set<String> seen = new HashSet<String>();
        List<Map<?, ?>> list = getConfig().getMapList("ranks");
        for (Map<?, ?> m : list) {
            Object nameRaw = m.get("name");
            if (!(nameRaw instanceof String)
                    || ((String) nameRaw).trim().isEmpty()) {
                getLogger().warning("LotusWorld config: invalid 'ranks' entry "
                        + m + " (missing name), skipped.");
                continue;
            }
            Rank r = new Rank();
            r.name = ((String) nameRaw).trim();
            if (!seen.add(r.name.toLowerCase(Locale.ROOT))) {
                getLogger().warning("LotusWorld config: duplicate rank '"
                        + r.name + "', skipped.");
                continue;
            }
            Object prefix = m.get("prefix");
            r.prefix = prefix instanceof String ? (String) prefix : "";
            Object perm = m.get("permission");
            r.permission = perm instanceof String && !((String) perm).isEmpty()
                    ? (String) perm : "lotus.rank." + r.name.toLowerCase(Locale.ROOT);
            Object w = m.get("weight");
            if (w != null && WorldMath.isInvalidNumber(w, 0, 100000)) {
                getLogger().warning("LotusWorld config: invalid 'ranks."
                        + r.name + ".weight' (" + w + "), using default 0.");
                r.weight = 0;
            } else {
                r.weight = WorldMath.intInRange(w, 0, 100000, 0);
            }
            loaded.add(r);
            maxWeight = Math.max(maxWeight, r.weight);
        }
        if (loaded.isEmpty()) {
            Rank guest = new Rank();
            guest.name = "guest"; guest.prefix = "&7[GUEST]";
            guest.permission = "lotus.rank.guest"; guest.weight = 10;
            loaded.add(guest); maxWeight = 10;
        }
        // Ordinal = tab/nametag sort place: weight descending, name
        // ascending on a tie, so the heaviest rank (owner) is 0 and
        // sorts on top however the weights are spaced.
        List<Rank> sorted = new ArrayList<Rank>(loaded);
        Collections.sort(sorted, new java.util.Comparator<Rank>() {
            public int compare(Rank a, Rank b) {
                if (a.weight != b.weight) return b.weight - a.weight;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        for (int i = 0; i < sorted.size(); i++) sorted.get(i).ordinal = i;
        // Config assignments naming a rank that does not exist would
        // silently do nothing; name them in the console instead.
        if (cfg != null) {
            for (Map.Entry<String, String> e
                    : cfg.rankAssignments.entrySet()) {
                boolean known = false;
                for (Rank r : loaded) {
                    if (r.name.equalsIgnoreCase(e.getValue())) known = true;
                }
                if (!known) {
                    getLogger().warning("LotusWorld config: "
                            + "'rank-assignments." + e.getKey() + "' names "
                            + "unknown rank '" + e.getValue()
                            + "', assignment ignored.");
                }
            }
        }
        // Swap, never mutate: a reload must not tear a rank list a
        // main-thread snapshot capture is walking.
        ranks = Collections.unmodifiableList(loaded);
        maxRankWeight = maxWeight;
    }

    /**
     * Highest-weight rank the player holds by permission
     * (lotus.rank.<name>, granted by LuckPerms or any permission
     * plugin - no compile-time dependency) or by config assignment
     * (rank-assignments by player name/UUID, e.g. ExampleName -> friend).
     * An assignment never demotes a heavier permission rank; lowest
     * rank is the fallback for everyone else.
     * MAIN THREAD ONLY (hasPermission); async chat uses the snapshot.
     */
    Rank rankOf(Player p) {
        List<Rank> current = ranks;
        String[] names = new String[current.size()];
        int[] weights = new int[current.size()];
        boolean[] permitted = new boolean[current.size()];
        for (int i = 0; i < current.size(); i++) {
            Rank r = current.get(i);
            names[i] = r.name;
            weights[i] = r.weight;
            permitted[i] = p != null && p.hasPermission(r.permission);
        }
        String assigned = p == null || cfg == null ? null
                : WorldMath.assignedRank(cfg.rankAssignments, p.getName(),
                        p.getUniqueId().toString());
        int pick = WorldMath.pickRank(names, weights, permitted, assigned);
        return pick >= 0 ? current.get(pick) : null;
    }

    // ---- placeholders ----

    /**
     * Placeholder values for other modules / PlaceholderAPI-style bridges.
     * Keys: claim_count, claim_limit, home_count, home_limit, rank,
     * rank_prefix, level, coins, balance, online, ping, world, in_lobby,
     * daily_streak, npc_count, lobby_set. A leading "lotus_" is accepted.
     * Unknown key -> null. Player-specific values for an offline player:
     * ping/world are "", rank is the fallback rank, counts/level/coins
     * still resolve from storage.
     * MAIN THREAD ONLY: reads live Bukkit player state. Async
     * callers (chat) must use the chat snapshot instead.
     */
    public String placeholderValue(UUID uuid, String key) {
        if (uuid == null || key == null || store == null || api == null
                || cfg == null) return null;
        String k = key.trim().toLowerCase(Locale.ROOT);
        if (k.startsWith("lotus_")) k = k.substring("lotus_".length());
        Player p = Bukkit.getPlayer(uuid);
        if (k.equals("claim_count")) {
            int count = 0;
            for (WorldStore.Claim c : store.claims) {
                if (c.owner.equals(uuid)) count++;
            }
            return String.valueOf(count);
        }
        if (k.equals("claim_limit")) return String.valueOf(cfg.claimMaxPerPlayer);
        if (k.equals("home_count")) {
            return String.valueOf(store.homes(uuid).size());
        }
        if (k.equals("home_limit")) {
            return String.valueOf(p == null ? cfg.homesDefaultLimit
                    : WorldCommands.homeLimit(this, p));
        }
        if (k.equals("rank")) return rankOf(p).name;
        if (k.equals("rank_prefix")) return WorldMath.colorize(rankOf(p).prefix);
        if (k.equals("level")) {
            return String.valueOf(api.level().getLevel(uuid));
        }
        if (k.equals("coins") || k.equals("balance") || k.equals("purse")) {
            return CoinMath.format(api.economy().getBalance(uuid));
        }
        if (k.equals("coins_compact") || k.equals("balance_compact")
                || k.equals("purse_compact")) {
            return CoinMath.formatCompact(api.economy().getBalance(uuid));
        }
        if (k.equals("online") || k.equals("players")) {
            return String.valueOf(Bukkit.getOnlinePlayers().size());
        }
        if (k.equals("ping")) return p == null ? "" : String.valueOf(p.getPing());
        if (k.equals("world")) {
            return p == null ? "" : worldLabel(p);
        }
        if (k.equals("in_lobby")) {
            return String.valueOf(p != null && inLobby(p.getLocation()));
        }
        if (k.equals("daily_streak")) {
            return String.valueOf(store.state(uuid).dailyStreak);
        }
        if (k.equals("boss_cooldown_seconds")) {
            return String.valueOf(
                    bossService.bossCooldownLeftMs(uuid) / 1000L);
        }
        if (k.equals("boss_cooldown_minutes")) {
            return String.valueOf(
                    bossService.bossCooldownLeftMs(uuid) / 60000L);
        }
        if (k.equals("npc_count")) return String.valueOf(store.npcs.size());
        if (k.equals("lobby_set")) return String.valueOf(lobbyLocation() != null);
        if (k.equals("lobby_template")) return cfg.templateType;
        if (k.equals("lobby_size")) return String.valueOf(cfg.templateSize);
        if (k.equals("lobby_palette")) return cfg.templatePalette;
        if (k.equals("player") || k.equals("name")) {
            if (p != null) return p.getName();
            return api.players().get(uuid) != null
                    ? api.players().get(uuid).getName() : "";
        }
        return null;
    }

    String worldLabel(Player p) {
        return inLobby(p.getLocation()) ? "Lobby"
                : WorldMath.worldDisplayName(p.getWorld().getName());
    }

    /** Placeholder map for chat/tab/sidebar/header/footer/title rendering. */
    Map<String, String> placeholders(Player p) {
        Map<String, String> values = new HashMap<String, String>();
        Rank rank = rankOf(p);
        // Sidebar/tab purse is compact at >= 1M (4.99T, not
        // 4,999,997,304,129 overflowing the sidebar); templates
        // that need the exact number use {coins_exact}.
        long balance = api.economy().getBalance(p.getUniqueId());
        String coins = CoinMath.formatCompact(balance);
        values.put("player", p.getName());
        values.put("name", p.getName());
        values.put("level", String.valueOf(api.level().getLevel(p.getUniqueId())));
        values.put("rank", WorldMath.colorize(rank.prefix));
        values.put("rank_name", rank.name);
        values.put("coins", coins);
        values.put("purse", coins);
        values.put("balance", coins);
        values.put("coins_compact", coins);
        values.put("purse_compact", coins);
        values.put("balance_compact", coins);
        values.put("coins_exact", CoinMath.format(balance));
        values.put("coins_sidebar", WorldMath.sidebarPurse(balance));
        values.put("online", String.valueOf(Bukkit.getOnlinePlayers().size()));
        values.put("players", values.get("online"));
        values.put("ping", String.valueOf(p.getPing()));
        values.put("ping_colored", WorldMath.pingColored(p.getPing()));
        values.put("world", worldLabel(p));
        // Sidebar clock in presentation.timezone (not server
        // UTC, not daily.timezone): "31 Dec 2026" + "02:19".
        // English month names on every server locale.
        java.time.ZonedDateTime now = java.time.ZonedDateTime
                .now(cfg.presentationZone);
        values.put("date", now.format(java.time.format
                .DateTimeFormatter.ofPattern("d MMM yyyy",
                        Locale.ENGLISH)));
        values.put("time", now.format(java.time.format
                .DateTimeFormatter.ofPattern("HH:mm",
                        Locale.ENGLISH)));
        values.put("difficulty", api.difficulty().preset);
        // Live objective: daily ready, or claimed with streak.
        // {objective} is the whole sidebar line; {daily} stays
        // for custom templates that label it themselves.
        long today = java.time.LocalDate.now(cfg.dailyZone)
                .toEpochDay();
        WorldStore.State state = store.state(p.getUniqueId());
        boolean dailyClaimed = state.lastDailyDay == today;
        values.put("daily", dailyClaimed
                ? "&7Claimed &8\u00b7 &fstreak " + state.dailyStreak
                : "&aReady");
        values.put("objective", dailyClaimed
                ? "&7\u2726 Daily claimed &8\u00b7 &fstreak "
                        + state.dailyStreak
                : "&6&l\u2726 Daily reward ready");
        return values;
    }

    String render(Player p, String template) {
        return WorldMath.colorize(
                WorldMath.renderPlaceholders(template, placeholders(p)));
    }

    /**
     * Capture everything async chat rendering needs, on the main
     * thread, into an immutable snapshot. Called from
     * refreshPresentation (join, reload, and the periodic
     * intervals.sidebar-ticks task), so chat values lag live state
     * by at most that interval - the price of never touching
     * Bukkit/Core state from the async chat thread.
     */
    void refreshChatSnapshot(Player p, Map<String, String> values) {
        if (!cfg.fChat) {
            chatSnapshots.remove(p.getUniqueId());
            return;
        }
        Rank rank = rankOf(p);
        chatSnapshots.put(p.getUniqueId(), new WorldMath.ChatSnapshot(
                values,
                api.level().getLevel(p.getUniqueId()),
                rank.prefix, p.getName()));
    }

    /** Snapshot for the async chat thread; null = none captured yet. */
    WorldMath.ChatSnapshot chatSnapshot(UUID uuid) {
        return uuid == null ? null : chatSnapshots.get(uuid);
    }

    // ---- messages with hex support (Core Messages only does & codes) ----

    void sendMessage(CommandSender sender, String key, String... replacements) {
        List<String> lines = messages.getList(key, replacements);
        if (lines.isEmpty()) {
            sender.sendMessage(WorldMath.colorize(messages.get(key, replacements)));
        } else {
            for (String line : lines) sender.sendMessage(WorldMath.colorize(line));
        }
    }

    void sendActionBar(Player p, String key, String... replacements) {
        AdventureText.actionBar(p, WorldMath.colorize(
                messages.get(key, replacements)));
    }

    List<String> messageList(String key, String... replacements) {
        List<String> lines = messages.getList(key, replacements);
        List<String> out = new ArrayList<String>(lines.size());
        for (String line : lines) out.add(WorldMath.colorize(line));
        return out;
    }

    // ---- sounds / titles ----

    void playSound(Player p, String key) {
        if (!cfg.soundsEnabled) return;
        String[] spec = cfg.sounds.get(key);
        if (spec == null) return;
        Sound sound = resolveSound(spec[0]);
        if (sound == null) {
            if (warnedSounds.add(spec[0])) {
                getLogger().warning("LotusWorld config: unknown sound '"
                        + spec[0] + "' for sounds." + key + ", skipped.");
            }
            return;
        }
        float volume = parseFloat(spec[1], 1.0f);
        float pitch = parseFloat(spec[2], 1.0f);
        p.playSound(p.getLocation(), sound, volume, pitch);
    }

    private static float parseFloat(String s, float def) {
        try { return Float.parseFloat(s); }
        catch (Exception e) { return def; }
    }

    /**
     * Sound lookup that compiles on both tiers: classic Sound is an enum
     * (valueOf), modern may expose constants instead. Reflection only.
     */
    private static Sound resolveSound(String name) {
        try {
            Method valueOf = Sound.class.getMethod("valueOf", String.class);
            Object v = valueOf.invoke(null, name);
            if (v instanceof Sound) return (Sound) v;
        } catch (Exception ignored) { }
        try {
            Field field = Sound.class.getField(name);
            Object v = field.get(null);
            if (v instanceof Sound) return (Sound) v;
        } catch (Exception ignored) { }
        return null;
    }

    void sendConfiguredTitle(Player p, String key) {
        if (!cfg.titlesEnabled) return;
        String[] spec = cfg.titles.get(key);
        if (spec == null || spec[0].isEmpty()) return;
        AdventureText.title(p, render(p, spec[0]), render(p, spec[1]),
                cfg.titleFadeIn, cfg.titleStay, cfg.titleFadeOut);
    }

    // ---- locations ----

    Location lobbyLocation() {
        return toLocation(WorldStore.Loc.decode(store.meta("lobby")));
    }

    Location survivalLocation() {
        return toLocation(WorldStore.Loc.decode(store.meta("survival")));
    }

    static Location toLocation(WorldStore.Loc loc) {
        if (loc == null) return null;
        World w = Bukkit.getWorld(loc.world);
        if (w == null) return null;
        return new Location(w, loc.x, loc.y, loc.z, loc.yaw, loc.pitch);
    }

    static WorldStore.Loc fromLocation(Location l) {
        return new WorldStore.Loc(l.getWorld().getName(), l.getX(), l.getY(),
                l.getZ(), l.getYaw(), l.getPitch());
    }

    boolean inLobby(Location l) {
        if (!cfg.fLobby) return false;
        Location lobby = lobbyLocation();
        if (lobby == null || l == null || l.getWorld() == null) return false;
        if (!lobby.getWorld().equals(l.getWorld())) return false;
        // XZ cylinder, full height - same as claims and the mod.
        // A sphere left the air above/below the lobby unprotected.
        double radius = cfg.lobbyRadius;
        double dx = l.getX() - lobby.getX();
        double dz = l.getZ() - lobby.getZ();
        return dx * dx + dz * dz <= radius * radius;
    }

    /** Claim box vs lobby circle (XZ, full-height claim). */
    boolean claimOverlapsLobby(String worldName,
                               WorldMath.ClaimBox box) {
        if (!cfg.fLobby) return false;
        Location lobby = lobbyLocation();
        if (lobby == null || box == null
                || !lobby.getWorld().getName().equals(worldName)) {
            return false;
        }
        return box.intersectsCircleXZ(lobby.getX(), lobby.getZ(),
                cfg.lobbyRadius);
    }

    boolean lobbyBypass(Player p) {
        return cfg.lobbyOpBypass && p.hasPermission("lotus.world.admin");
    }

    // ---- NPCs (armor stands: works 1.16.5 and 26.x, no mannequin API) ----
    String npcName(String type) {
        String name = cfg.npcNames.get(type);
        return WorldMath.colorize(name != null ? name
                : "&e" + type.toUpperCase(Locale.ROOT));
    }

    String npcCommand(String type) {
        String command = cfg.npcCommands.get(type);
        return command == null ? "" : command;
    }

    void spawnAllNpcs() {
        for (WorldStore.Npc npc : store.npcs) spawnNpc(npc);
    }

    void spawnNpc(WorldStore.Npc npc) {
        Location loc = toLocation(npc.loc);
        if (loc == null) return;
        removeStaleNpcStands(npc, loc);
        Entity e = loc.getWorld().spawnEntity(loc, EntityType.ARMOR_STAND);
        if (!(e instanceof ArmorStand)) { e.remove(); return; }
        ArmorStand stand = (ArmorStand) e;
        stand.setCustomName(npcName(npc.type));
        stand.setCustomNameVisible(true);
        stand.setArms(true);
        stand.setBasePlate(false);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setCollidable(false);
        stand.setRemoveWhenFarAway(false);
        // Session-only: persistent stands survived restarts and duplicated
        // on every enable (old code set this true).
        stand.setPersistent(false);
        stand.addScoreboardTag("lotus_npc_" + npc.id);
        String helmet = cfg.npcHelmets.get(npc.type);
        Material mat = helmet == null || helmet.isEmpty()
                ? null : Material.matchMaterial(helmet);
        if (mat != null && mat.isItem()
                && stand.getEquipment() != null) {
            stand.getEquipment().setHelmet(new ItemStack(mat));
        }
        npcEntities.put(stand.getUniqueId(), stand);
        npcIdByEntity.put(stand.getUniqueId(), npc.id);
    }

    /** Remove untracked stands from older builds at this NPC's spot. */
    private void removeStaleNpcStands(WorldStore.Npc npc, Location loc) {
        String tag = "lotus_npc_" + npc.id;
        String name = npcName(npc.type);
        for (Entity e : loc.getWorld().getNearbyEntities(loc, 2, 2, 2)) {
            if (!(e instanceof ArmorStand)) continue;
            if (npcEntities.containsKey(e.getUniqueId())) continue;
            ArmorStand stand = (ArmorStand) e;
            boolean ours = stand.getScoreboardTags().contains(tag)
                    || (name.equals(stand.getCustomName())
                            && stand.isInvulnerable() && !stand.hasGravity());
            if (ours) stand.remove();
        }
    }

    void despawnNpc(int id) {
        UUID found = null;
        for (Map.Entry<UUID, Integer> e : npcIdByEntity.entrySet()) {
            if (e.getValue() == id) found = e.getKey();
        }
        if (found != null) {
            ArmorStand stand = npcEntities.remove(found);
            npcIdByEntity.remove(found);
            if (stand != null && stand.isValid()) stand.remove();
        }
    }

    void despawnAllNpcs() {
        for (ArmorStand stand : npcEntities.values()) {
            if (stand != null && stand.isValid()) stand.remove();
        }
        npcEntities.clear(); npcIdByEntity.clear();
    }

    WorldStore.Npc npcById(int id) {
        for (WorldStore.Npc n : store.npcs) if (n.id == id) return n;
        return null;
    }

    void npcLook() {
        if (!cfg.npcLook || npcEntities.isEmpty()
                || Bukkit.getOnlinePlayers().isEmpty()) return;
        double radiusSq = cfg.npcLookRadius * cfg.npcLookRadius;
        for (ArmorStand stand : npcEntities.values()) {
            if (stand == null || !stand.isValid()) continue;
            Location loc = stand.getLocation();
            Player nearest = null; double best = radiusSq;
            for (Player p : stand.getWorld().getPlayers()) {
                double d = p.getLocation().distanceSquared(loc);
                if (d < best) { best = d; nearest = p; }
            }
            if (nearest != null) {
                Location eye = nearest.getEyeLocation();
                double dx = eye.getX() - loc.getX(), dz = eye.getZ() - loc.getZ();
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                if (Math.abs(yaw - loc.getYaw()) > 5) {
                    loc.setYaw(yaw);
                    stand.teleport(loc);
                }
            }
        }
    }

    void voidRescue() {
        if (!cfg.fLobby || !cfg.voidRescue) return;
        Location lobby = lobbyLocation();
        if (lobby == null) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            // XZ-bound to the lobby radius: below-Y anywhere else in
            // the lobby's world (deep caves, a fall far away) is
            // normal survival, not a lobby void fall.
            double dx = p.getLocation().getX() - lobby.getX();
            double dz = p.getLocation().getZ() - lobby.getZ();
            if (p.getWorld().equals(lobby.getWorld())
                    && dx * dx + dz * dz
                            <= cfg.lobbyRadius * cfg.lobbyRadius
                    && p.getLocation().getY() < cfg.voidRescueY) {
                p.setFallDistance(0);
                p.teleport(lobby);
                sendMessage(p, "lobby.void-rescue");
            }
        }
    }

    void giveStarterKit(Player p) {
        for (String entry : cfg.starterKit) {
            String[] parts = entry.split(":");
            Material mat = Material.matchMaterial(parts[0].trim());
            if (mat == null || !mat.isItem()) continue;
            int amount = 1;
            if (parts.length > 1) {
                try { amount = Math.max(1, Integer.parseInt(parts[1].trim())); }
                catch (NumberFormatException ignored) { }
            }
            HashMap<Integer, ItemStack> left =
                    p.getInventory().addItem(new ItemStack(mat, amount));
            for (ItemStack drop : left.values()) {
                p.getWorld().dropItemNaturally(p.getLocation(), drop);
            }
        }
    }

    // ---- Presentation: chat snapshot, tab, sidebar, nametags ----

    void refreshPresentation() {
        Map<UUID, Map<String, String>> all = presentationValues();
        for (Player p : Bukkit.getOnlinePlayers()) {
            refreshPresentation(p, all);
        }
    }

    void refreshPresentation(Player p) {
        refreshPresentation(p, presentationValues());
    }

    /**
     * Placeholder map per online player, built once per refresh and
     * shared by every viewer: chat snapshot, tab, sidebar and the
     * nametag teams each viewer sees all render the same values, so
     * level/rank can never disagree between surfaces in one refresh.
     * Empty when every presentation feature is off.
     */
    private Map<UUID, Map<String, String>> presentationValues() {
        Map<UUID, Map<String, String>> all =
                new HashMap<UUID, Map<String, String>>();
        if (!(cfg.fChat || cfg.fTab || cfg.fSidebar || cfg.fNametag)) {
            return all;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            all.put(p.getUniqueId(), placeholders(p));
        }
        return all;
    }

    private void refreshPresentation(Player p,
                                     Map<UUID, Map<String, String>> all) {
        Map<String, String> values = all.get(p.getUniqueId());
        // Main thread: keep the async-chat snapshot current even
        // when tab/sidebar are off but chat formatting is on.
        refreshChatSnapshot(p, values);
        if (cfg.fTab) {
            String header = WorldMath.colorize(WorldMath.renderPlaceholders(
                    joinLines(cfg.tabHeader), values));
            String footer = WorldMath.colorize(WorldMath.renderPlaceholders(
                    joinLines(cfg.tabFooter), values));
            String name = WorldMath.colorize(
                    WorldMath.renderPlaceholders(cfg.tabFormat, values));
            String joined = header + "\u0001" + footer + "\u0001" + name;
            if (!joined.equals(lastTabText.put(p.getUniqueId(), joined))) {
                p.setPlayerListHeaderFooter(header, footer);
                p.setPlayerListName(name);
            }
        }
        if (!cfg.fTab && lastTabText.remove(p.getUniqueId()) != null) {
            p.setPlayerListHeaderFooter("", "");
            p.setPlayerListName(null);
        }
        if (cfg.fSidebar) updateSidebar(p, values);
        else clearSidebar(p);
        // Teams carry both the tab sort and the above-head nametag
        // (prefix/suffix), so either feature keeps them alive; both
        // off removes them instead of leaving a stale nametag behind.
        if (cfg.fTab || cfg.fNametag) updateTeams(p, all);
        else clearTeams(p);
        releaseBoardIfUnused(p);
    }

    /** The viewer's own scoreboard, created when still on the main one. */
    private Scoreboard ensureBoard(Player p) {
        Scoreboard board = p.getScoreboard();
        if (board == Bukkit.getScoreboardManager().getMainScoreboard()) {
            board = Bukkit.getScoreboardManager().getNewScoreboard();
            p.setScoreboard(board);
        }
        return board;
    }

    private void clearSidebar(Player p) {
        sidebarNumbersHidden.remove(p.getUniqueId());
        lastSidebarLines.remove(p.getUniqueId());
        Scoreboard board = p.getScoreboard();
        if (board == Bukkit.getScoreboardManager().getMainScoreboard()) return;
        Objective obj = board.getObjective("lotus");
        if (obj != null) obj.unregister();
        for (Team team : new ArrayList<Team>(board.getTeams())) {
            if (team.getName().startsWith("lotus_sb_")) {
                team.unregister();
            }
        }
    }

    /** Remove our teams from a viewer's board (tab+nametag both off). */
    private void clearTeams(Player viewer) {
        lastTeamSig.keySet().removeIf(
                k -> k.startsWith(viewer.getUniqueId() + ":"));
        Scoreboard board = viewer.getScoreboard();
        if (board == Bukkit.getScoreboardManager().getMainScoreboard()) return;
        for (Team team : new ArrayList<Team>(board.getTeams())) {
            // Sidebar line teams (lotus_sb_*) are not nametag teams.
            if (team.getName().startsWith("lotus")
                    && !team.getName().startsWith("lotus_sb_")) {
                team.unregister();
            }
        }
    }

    /**
     * Hand the scoreboard back once sidebar, tab and nametag are all
     * off, so another plugin's board is not held hostage.
     */
    private void releaseBoardIfUnused(Player p) {
        if (cfg.fSidebar || cfg.fTab || cfg.fNametag) return;
        Scoreboard board = p.getScoreboard();
        if (board == Bukkit.getScoreboardManager().getMainScoreboard()) return;
        Objective obj = board.getObjective("lotus");
        if (obj != null) obj.unregister();
        for (Team team : new ArrayList<Team>(board.getTeams())) {
            if (team.getName().startsWith("lotus")) team.unregister();
        }
        p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
    }

    /** Remove everything we put on a player's screen (quit/disable/off). */
    void clearPresentation(Player p) {
        chatSnapshots.remove(p.getUniqueId());
        lastTabText.remove(p.getUniqueId());
        lastTeamSig.keySet().removeIf(k -> k.startsWith(
                p.getUniqueId() + ":") || k.endsWith(":" + p.getName()));
        try {
            p.setPlayerListHeaderFooter("", "");
            p.setPlayerListName(null);
            sidebarNumbersHidden.remove(p.getUniqueId());
            lastSidebarLines.remove(p.getUniqueId());
            Scoreboard board = p.getScoreboard();
            if (board != Bukkit.getScoreboardManager().getMainScoreboard()) {
                Objective obj = board.getObjective("lotus");
                if (obj != null) obj.unregister();
                for (Team team : new ArrayList<Team>(board.getTeams())) {
                    if (team.getName().startsWith("lotus")) team.unregister();
                }
                p.setScoreboard(Bukkit.getScoreboardManager().getMainScoreboard());
            }
            // Drop the quitter from everyone else's nametag/tab teams.
            for (Player other : Bukkit.getOnlinePlayers()) {
                if (other.equals(p)) continue;
                Scoreboard otherBoard = other.getScoreboard();
                if (otherBoard == Bukkit.getScoreboardManager()
                        .getMainScoreboard()) continue;
                for (Team team : otherBoard.getTeams()) {
                    if (team.getName().startsWith("lotus")
                            && team.hasEntry(p.getName())) {
                        team.removeEntry(p.getName());
                    }
                }
            }
        } catch (Exception e) {
            getLogger().warning("LotusWorld presentation cleanup for "
                    + p.getName() + " failed: " + e.getMessage());
        }
    }

    /**
     * One scoreboard team per (rank, level, rendered text) on the
     * viewer's own board. Vanilla renders team prefix + player name
     * + suffix above the head and sorts the tab list by team name
     * then player name, so this one placement is both the SkyBlock
     * nametag (&b[level] rank &fName by default) and the tab order
     * (owner first, rank weight, higher level, name). The tab list
     * name itself is set separately, so the prefix never doubles
     * there. String setPrefix/setSuffix exist on both tiers
     * (classic 1.16.5 and modern, where they are deprecated in
     * favour of Adventure components but still honoured); the text
     * is capped at the classic 64-char limit by WorldMath.
     * Tab-only mode (nametag off) keeps the teams for sorting with
     * an empty prefix/suffix: the vanilla name shows above the head.
     */
    private void updateTeams(Player viewer,
                             Map<UUID, Map<String, String>> all) {
        Scoreboard board = ensureBoard(viewer);
        Set<String> desired = new HashSet<String>();
        Set<String> onlineNames = new HashSet<String>();
        // Ordinal by rank name, resolved once: the placeholder map
        // already carries each player's rank, so no per-viewer
        // rankOf/hasPermission repeat.
        Map<String, Integer> ordinalByRank = new HashMap<String, Integer>();
        for (Rank r : ranks) ordinalByRank.put(r.name, r.ordinal);
        for (Player other : Bukkit.getOnlinePlayers()) {
            onlineNames.add(other.getName());
            Map<String, String> values = all.get(other.getUniqueId());
            if (values == null) continue;
            Integer ordinal = ordinalByRank.get(values.get("rank_name"));
            int level = parseLevel(values.get("level"));
            String[] parts = cfg.fNametag
                    ? WorldMath.nametagParts(cfg.nametagFormat, values)
                    : new String[]{"", ""};
            String teamName = WorldMath.nametagTeamName(
                    ordinal == null ? 99 : ordinal.intValue(), level,
                    parts[0], parts[1]);
            desired.add(teamName);
            // Cache key includes the viewer: each viewer has their own
            // scoreboard, so "already placed" is per viewer+player.
            // The signature includes prefix/suffix: a text change at
            // the same rank+level must still be resent.
            String cacheKey = viewer.getUniqueId() + ":" + other.getName();
            String sig = teamName + "\u0001" + parts[0] + "\u0001" + parts[1];
            if (sig.equals(lastTeamSig.get(cacheKey))) {
                Team existing = board.getTeam(teamName);
                if (existing != null && existing.hasEntry(other.getName())) {
                    continue;
                }
            }
            Team team = board.getTeam(teamName);
            if (team == null) team = board.registerNewTeam(teamName);
            if (!parts[0].equals(team.getPrefix())) {
                team.setPrefix(parts[0]);
            }
            if (!parts[1].equals(team.getSuffix())) {
                team.setSuffix(parts[1]);
            }
            // Name colour matches chat/tab (&f): the prefix's last
            // colour would otherwise tint the name when a custom
            // format drops the &f before {name}.
            if (team.getColor() != ChatColor.WHITE) {
                team.setColor(ChatColor.WHITE);
            }
            if (team.getOption(Team.Option.NAME_TAG_VISIBILITY)
                    != Team.OptionStatus.ALWAYS) {
                team.setOption(Team.Option.NAME_TAG_VISIBILITY,
                        Team.OptionStatus.ALWAYS);
            }
            // Rank/level change: leave the old team or the nametag
            // and tab order stay stale.
            for (Team t : board.getTeams()) {
                if (t.getName().startsWith("lotus") && !t.equals(team)
                        && t.hasEntry(other.getName())) {
                    t.removeEntry(other.getName());
                }
            }
            if (!team.hasEntry(other.getName())) team.addEntry(other.getName());
            lastTeamSig.put(cacheKey, sig);
        }
        // Prune teams nobody belongs in any more (level/rank moved,
        // player quit, prefix edited): drop offline entries, then
        // unregister what is left empty so stale teams never pile up
        // on a viewer's board.
        for (Team team : new ArrayList<Team>(board.getTeams())) {
            if (!team.getName().startsWith("lotus")
                    || team.getName().startsWith("lotus_sb_")
                    || desired.contains(team.getName())) {
                continue;
            }
            for (String entry : new ArrayList<String>(team.getEntries())) {
                if (!onlineNames.contains(entry)) team.removeEntry(entry);
            }
            if (team.getEntries().isEmpty()) team.unregister();
        }
    }

    private static int parseLevel(String level) {
        try {
            return level == null ? 0 : Integer.parseInt(level.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Flicker-free sidebar: each line is a fixed invisible entry
     * key (WorldMath.sidebarEntryKey) whose visible text rides on
     * its team's prefix. A changed purse/ping updates one prefix
     * in place; entries are never removed/recreated, so the panel
     * never strobes. Unchanged lines send nothing. Classic tier:
     * String team prefixes, capped at the classic 64-char limit;
     * modern tier honours the same calls. Numbers blanked via
     * the Paper 1.20.3+ number format when available.
     */
    private void updateSidebar(Player p, Map<String, String> values) {
        Scoreboard board = ensureBoard(p);
        Objective obj = board.getObjective("lotus");
        String title = WorldMath.colorize(
                WorldMath.renderPlaceholders(cfg.sidebarTitle, values));
        if (obj == null) {
            obj = board.registerNewObjective("lotus", "dummy", title);
            obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            lastSidebarLines.remove(p.getUniqueId());
        } else {
            if (!title.equals(obj.getDisplayName())) {
                obj.setDisplayName(title);
            }
            if (obj.getDisplaySlot() != DisplaySlot.SIDEBAR) {
                obj.setDisplaySlot(DisplaySlot.SIDEBAR);
            }
        }
        List<String> lines = WorldMath.renderLines(cfg.sidebarLines,
                values);
        List<String> shown = new ArrayList<String>(lines.size());
        for (String line : lines) {
            String text = WorldMath.colorize(line);
            if (text.length() > 64) text = text.substring(0, 64);
            shown.add(text);
        }
        List<String> previous = lastSidebarLines.get(p.getUniqueId());
        if (shown.equals(previous)) return;
        if (previous == null) {
            // First render on this board: drop legacy visible-text
            // entries from the old sidebar so they cannot linger
            // as extra lines under the fixed-key panel.
            java.util.Set<String> keys = new HashSet<String>();
            for (int i = 0; i < 15; i++) {
                keys.add(WorldMath.sidebarEntryKey(i));
            }
            for (String entry
                    : new ArrayList<String>(board.getEntries())) {
                if (!keys.contains(entry)
                        && obj.getScore(entry).isScoreSet()) {
                    board.resetScores(entry);
                }
            }
        }
        List<Score> scores = new ArrayList<Score>(shown.size());
        for (int i = 0; i < shown.size(); i++) {
            String key = WorldMath.sidebarEntryKey(i);
            Team team = board.getTeam(WorldMath.sidebarTeamName(i));
            if (team == null) {
                team = board.registerNewTeam(
                        WorldMath.sidebarTeamName(i));
            }
            if (!shown.get(i).equals(team.getPrefix())) {
                team.setPrefix(shown.get(i));
            }
            if (!team.getSuffix().isEmpty()) team.setSuffix("");
            if (!team.hasEntry(key)) team.addEntry(key);
            Score entry = obj.getScore(key);
            int score = shown.size() - i;
            if (entry.getScore() != score) entry.setScore(score);
            scores.add(entry);
        }
        // Panel shrank: drop only the stale fixed keys past the end.
        if (previous != null) {
            for (int i = shown.size(); i < previous.size(); i++) {
                board.resetScores(WorldMath.sidebarEntryKey(i));
                Team team = board.getTeam(
                        WorldMath.sidebarTeamName(i));
                if (team != null) team.unregister();
            }
        }
        if (cfg.sidebarHideNumbers) hideSidebarNumbers(p, obj, scores);
        else restoreSidebarNumbers(p, obj);
        lastSidebarLines.put(p.getUniqueId(), shown);
    }

    // Paper 1.20.3+ blank number format via reflection (the classic tier
    // compiles against 1.16.5, which has no NumberFormat at all). The
    // setter is numberFormat(NumberFormat) on Paper 1.20.5+ (javap-verified
    // on the 1.20.5 and 26.4.1 API jars, Objective and Score alike);
    // setNumberFormat is only a fallback for older Paper. Applied to the
    // objective and to each score (each player has their own board).
    private Method sidebarObjectiveFormatMethod;
    private Method sidebarScoreFormatMethod;
    private boolean sidebarScoreFormatChecked;
    private Class<?> sidebarNumberFormatClass;
    private Object sidebarBlankFormat;
    private boolean sidebarNumberFormatUnavailable;
    private boolean sidebarNumberFormatLogged;
    private boolean sidebarNumberFormatFailureLogged;
    private boolean sidebarScoreFormatFailureLogged;
    /** Players whose objective currently carries the blank format. */
    private final Set<UUID> sidebarNumbersHidden =
            Collections.newSetFromMap(new ConcurrentHashMap<UUID, Boolean>());

    /** Forget the resolved format state; called on reload. */
    private void resetSidebarNumberFormat() {
        sidebarObjectiveFormatMethod = null;
        sidebarScoreFormatMethod = null;
        sidebarScoreFormatChecked = false;
        sidebarNumberFormatClass = null;
        sidebarBlankFormat = null;
        sidebarNumberFormatUnavailable = false;
        sidebarNumberFormatLogged = false;
        sidebarNumberFormatFailureLogged = false;
        sidebarScoreFormatFailureLogged = false;
    }

    /** numberFormat first, setNumberFormat fallback; API class, then impl. */
    private static Method numberFormatSetter(Class<?> api, Class<?> impl,
                                             Class<?> numberFormat) {
        String[] names = {"numberFormat", "setNumberFormat"};
        for (String name : names) {
            try {
                return api.getMethod(name, numberFormat);
            } catch (NoSuchMethodException ignored) { }
        }
        for (String name : names) {
            try {
                return impl.getMethod(name, numberFormat);
            } catch (NoSuchMethodException ignored) { }
        }
        return null;
    }

    private boolean resolveSidebarNumberFormat(Objective obj) {
        if (sidebarObjectiveFormatMethod != null) return true;
        if (sidebarNumberFormatUnavailable) return false;
        try {
            Class<?> nf = Class.forName(
                    "io.papermc.paper.scoreboard.numbers.NumberFormat");
            sidebarBlankFormat = nf.getMethod("blank").invoke(null);
            Method setter = numberFormatSetter(Objective.class,
                    obj.getClass(), nf);
            if (setter == null) {
                throw new NoSuchMethodException(
                        "Objective.numberFormat/setNumberFormat(NumberFormat)");
            }
            sidebarNumberFormatClass = nf;
            sidebarObjectiveFormatMethod = setter;
            return true;
        } catch (Throwable t) {
            failSidebarNumberFormat(t);
            return false;
        }
    }

    private void failSidebarNumberFormat(Throwable t) {
        sidebarNumberFormatUnavailable = true;
        if (!sidebarNumberFormatFailureLogged) {
            sidebarNumberFormatFailureLogged = true;
            getLogger().log(Level.WARNING,
                    "Sidebar numbers stay visible: blank number format "
                            + "unavailable on this server (needs Paper "
                            + "1.20.3+).", unwrap(t));
        }
    }

    private static Throwable unwrap(Throwable t) {
        if (t instanceof InvocationTargetException
                && ((InvocationTargetException) t).getCause() != null) {
            return ((InvocationTargetException) t).getCause();
        }
        return t;
    }

    private void hideSidebarNumbers(Player p, Objective obj,
                                    List<Score> scores) {
        if (!resolveSidebarNumberFormat(obj)) return;
        try {
            sidebarObjectiveFormatMethod.invoke(obj, sidebarBlankFormat);
        } catch (Throwable t) {
            failSidebarNumberFormat(t);
            return;
        }
        sidebarNumbersHidden.add(p.getUniqueId());
        String scoreMethod = null;
        for (Score entry : scores) {
            if (!sidebarScoreFormatChecked) {
                sidebarScoreFormatChecked = true;
                sidebarScoreFormatMethod = numberFormatSetter(Score.class,
                        entry.getClass(), sidebarNumberFormatClass);
            }
            if (sidebarScoreFormatMethod == null) break;
            scoreMethod = sidebarScoreFormatMethod.getName();
            try {
                sidebarScoreFormatMethod.invoke(entry, sidebarBlankFormat);
            } catch (Throwable t) {
                // Objective format already hides the numbers; a per-score
                // failure is logged once, never silent, and not latched.
                if (!sidebarScoreFormatFailureLogged) {
                    sidebarScoreFormatFailureLogged = true;
                    getLogger().log(Level.WARNING,
                            "Per-score sidebar number format failed; "
                                    + "objective format still applies.",
                            unwrap(t));
                }
                break;
            }
        }
        if (!sidebarNumberFormatLogged) {
            sidebarNumberFormatLogged = true;
            getLogger().info("Sidebar numbers hidden via Objective."
                    + sidebarObjectiveFormatMethod.getName()
                    + "(NumberFormat.blank())"
                    + (scoreMethod == null
                            ? " (no Score number-format setter on this "
                                    + "server; objective format only)."
                            : " + Score." + scoreMethod
                                    + "(NumberFormat.blank())."));
        }
    }

    /** Config toggled off: clear the blank format so numbers return. */
    private void restoreSidebarNumbers(Player p, Objective obj) {
        if (!sidebarNumbersHidden.remove(p.getUniqueId())) return;
        if (!resolveSidebarNumberFormat(obj)) return;
        try {
            sidebarObjectiveFormatMethod.invoke(obj, new Object[]{null});
        } catch (Throwable t) {
            if (!sidebarNumberFormatFailureLogged) {
                sidebarNumberFormatFailureLogged = true;
                getLogger().log(Level.WARNING,
                        "Could not restore sidebar numbers (clearing the "
                                + "blank number format failed).", unwrap(t));
            }
        }
    }
    static String joinLines(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(line);
        }
        return sb.toString();
    }
}
