package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.util.Messages;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.skills.api.event.SkillLevelUpEvent;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * LotusSkills: 7 skills to 60, daily/weekly quests, jobs, Telekinesis,
 * Magnet, streak. Needs LotusCore. No telemetry, no auto-download.
 *
 * Public contract for Core: placeholderValue(UUID, String) for the
 * PlaceholderAPI expansion, reloadLotus() for live config/messages
 * reload, events in io.github.ik4w4.lotus.skills.api.event.
 */
public final class LotusSkillsPlugin extends JavaPlugin
        implements CommandExecutor, TabCompleter {
    private SkillsStore store;
    private SkillsService service;
    private SkillsGui gui;
    private SkillsListeners listeners;
    private BukkitTask feedbackTask, magnetTask, buffTask;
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
        if (LotusCoreApi.get() == null) {
            getLogger().severe("LotusCore not enabled; disabling LotusSkills.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        SkillsConfig cfg = new SkillsConfig(getConfig(), getLogger());
        SkillsMessages msg = SkillsMessages.load(this);
        SkillCurve curve = cfg.buildCurve();
        try {
            store = new SkillsStore(new File(getDataFolder(), "skills.db"), getLogger());
        } catch (Exception e) {
            getLogger().severe("SQLite driver unavailable, disabling: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        service = new SkillsService(this, store, cfg, msg, curve);
        Quests quests = new Quests(service);
        gui = new SkillsGui(this, service, quests);
        listeners = new SkillsListeners(this, service);
        getServer().getPluginManager().registerEvents(listeners, this);
        getServer().getPluginManager().registerEvents(gui, this);
        String[] cmds = {"skills", "quests", "jobs", "streak", "xpfb",
                "telekinesis", "magnet"};
        for (String cmd : cmds) {
            PluginCommand pc = getCommand(cmd);
            if (pc != null) { pc.setExecutor(this); pc.setTabCompleter(this); }
        }
        registerWithCore();
        scheduleTasks();
        store.pruneOld(service.today() - 7);
        for (Player p : Bukkit.getOnlinePlayers()) service.applyEffects(p);
        getLogger().info("LotusSkills enabled. Skill cap " + curve.getMaxLevel()
                + ", cum XP " + curve.cumXp(curve.getMaxLevel())
                + ", lifetime prize/skill " + curve.lifetimePrize()
                + ", lifetime level XP/skill " + curve.lifetimeLevelXp()
                + ", config warnings " + cfg.warningCount()
                + ", message keys " + msg.keyCount() + ".");
    }

    /**
     * /lotus <sub> namespace + module registry via LotusCore when the
     * router API is present. Old Core: registration returns false and
     * the short commands stay fully working (see shortAliasesOn()).
     * Permission per sub is the same node the short command checks;
     * execute() re-checks in code, admin args check the admin node.
     */
    private void registerWithCore() {
        LotusRouter.registerModule(getLogger(), "LotusSkills",
                getDescription().getVersion());
        String[] subs = {"skills", "quests", "jobs", "streak", "xpfb",
                "telekinesis", "magnet"};
        for (final String sub : subs) {
            boolean ok = LotusRouter.registerSubcommand(getLogger(), sub,
                    "lotus.skills.use", "/lotus " + sub,
                    new LotusRouter.Handler() {
                public boolean execute(CommandSender sender, String[] args) {
                    return LotusSkillsPlugin.this.dispatch(sender, sub, args);
                }
                public List<String> complete(CommandSender sender, String[] args) {
                    return LotusSkillsPlugin.this.complete(sender, sub, args);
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
        return routerRegistered ? service.config().shortAliases : true;
    }

    @Override
    public void onDisable() {
        for (String sub : new String[]{"skills", "quests", "jobs",
                "streak", "xpfb", "telekinesis", "magnet"}) {
            LotusRouter.unregisterSubcommand(sub);
        }
        cancelTasks();
        if (service != null) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                service.clearBuildingSpeed(p);
            }
        }
        if (gui != null) gui.closeAll();
        if (listeners != null) listeners.clearCaches();
        if (service != null) service.clearAll();
        if (store != null) store.close(); // drains async writer, then closes
        getLogger().info("LotusSkills disabled.");
    }

    public SkillsService service() { return service; }

    /**
     * Placeholder value for Core's PlaceholderAPI expansion; null when
     * the key is not ours. Safe async. See SkillsService for key list.
     */
    public String placeholderValue(UUID uuid, String key) {
        return service == null ? null : service.placeholderValue(uuid, key);
    }

    /**
     * Live reload: config.yml + messages.yml re-read, validated snapshot
     * swapped in, tasks rescheduled at new intervals, open GUIs closed
     * (no stale quest/job state), effects re-applied. Player data and
     * caches are untouched. A failed reload keeps the old snapshot.
     * Safe to call off-thread: defers to the main thread.
     */
    public void reloadLotus() {
        if (!isEnabled()) return;
        if (!Bukkit.isPrimaryThread()) {
            Bukkit.getScheduler().runTask(this, new Runnable() {
                public void run() { reloadLotus(); }
            });
            return;
        }
        if (service == null) return;
        try {
            reloadConfig();
            SkillsConfig cfg = new SkillsConfig(getConfig(), getLogger());
            SkillsMessages msg = SkillsMessages.load(this);
            service.applyReload(cfg, msg, cfg.buildCurve());
            if (gui != null) gui.closeAll();
            if (listeners != null) listeners.clearCaches();
            scheduleTasks();
            store.pruneOld(service.today() - 7);
            for (Player p : Bukkit.getOnlinePlayers()) {
                service.removeEffects(p);
                service.applyEffects(p);
                service.refreshBuildingSpeed(p);
            }
            getLogger().info("LotusSkills reloaded. Config warnings "
                    + cfg.warningCount() + ", message keys " + msg.keyCount() + ".");
        } catch (Exception e) {
            getLogger().severe("LotusSkills reload failed, keeping previous config: " + e);
        }
    }

    private void scheduleTasks() {
        // Initial delays staggered (+0/+3/+7) so the 10/20-tick tasks
        // do not all land on the same tick; periods unchanged.
        cancelTasks();
        SkillsConfig cfg = service.config();
        if (cfg.featXpfb) {
            feedbackTask = getServer().getScheduler().runTaskTimer(this, new Runnable() {
                public void run() { service.flushFeedback(); }
            }, cfg.xpfbIntervalTicks, cfg.xpfbIntervalTicks);
        }
        buffTask = getServer().getScheduler().runTaskTimer(this, new Runnable() {
            public void run() {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    service.refreshBuildingSpeed(p);
                }
            }
        }, cfg.buffIntervalTicks + 3L, cfg.buffIntervalTicks);
        if (cfg.featMagnet) {
            magnetTask = getServer().getScheduler().runTaskTimer(this, new Runnable() {
                public void run() { listeners.magnetTick(); }
            }, cfg.magnetIntervalTicks + 7L, cfg.magnetIntervalTicks);
        }
    }

    private void cancelTasks() {
        if (feedbackTask != null) { feedbackTask.cancel(); feedbackTask = null; }
        if (magnetTask != null) { magnetTask.cancel(); magnetTask = null; }
        if (buffTask != null) { buffTask.cancel(); buffTask = null; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!shortAliasesOn()) {
            sender.sendMessage(service.messages().get("alias-disabled",
                    "command", name));
            return true;
        }
        return dispatch(sender, name, args);
    }

    /**
     * Shared executor for the short commands and the /lotus <sub>
     * router forms: one code path, one permission check per action.
     * Player actions need lotus.skills.use (default true); the admin
     * branch needs lotus.skills.admin (default op) and also works
     * from console. No player action is op-gated.
     */
    boolean dispatch(CommandSender sender, String name, String[] args) {
        if (!isEnabled() || service == null) return true;
        SkillsMessages msg = service.messages();
        if (name.equals("skills") && args.length > 0
                && args[0].equalsIgnoreCase("admin")) {
            return admin(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        if (name.equals("skills") && args.length > 0
                && args[0].equalsIgnoreCase("buffs")) {
            return adminBuffs(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(msg.get("player-only"));
            return true;
        }
        Player p = (Player) sender;
        if (!p.hasPermission("lotus.skills.use")
                || !p.hasPermission("lotus.skills." + name)) {
            p.sendMessage(msg.get("no-permission"));
            return true;
        }
        SkillsConfig cfg = service.config();
        if (name.equals("skills")) {
            // /lotus skills info: total level line (mod).
            if (args.length == 1
                    && args[0].equalsIgnoreCase("info")) {
                p.sendMessage(msg.get("skills-info",
                        "total", service.totalLevel(p.getUniqueId())));
                return true;
            }
            gui.openSkills(p); return true;
        }
        if (name.equals("quests")) { gui.openQuests(p); return true; }
        if (name.equals("jobs")) { gui.openJobs(p); return true; }
        if (name.equals("streak")) {
            if (!cfg.featStreak) {
                p.sendMessage(msg.get("feature-disabled"));
                return true;
            }
            p.sendMessage(msg.get("streak-info",
                    "day", store.state(p.getUniqueId()).streak));
            return true;
        }
        boolean featureOn = name.equals("xpfb") ? cfg.featXpfb
                : name.equals("telekinesis") ? cfg.featTelekinesis : cfg.featMagnet;
        if (!featureOn) {
            p.sendMessage(msg.get("feature-disabled"));
            return true;
        }
        SkillsStore.State s = store.state(p.getUniqueId());
        boolean on;
        if (args.length == 0) {
            on = !toggleValue(s, name);
        } else if (args[0].equalsIgnoreCase("on") || args[0].equalsIgnoreCase("true")) {
            on = true;
        } else if (args[0].equalsIgnoreCase("off") || args[0].equalsIgnoreCase("false")) {
            on = false;
        } else {
            p.sendMessage(msg.get("toggle-usage", "command", name));
            return true;
        }
        setToggle(s, name, on);
        store.saveState(p.getUniqueId());
        String extra = "";
        if (name.equals("telekinesis")
                && !LotusCoreApi.get().level().hasTelekinesisUnlocked(p.getUniqueId())) {
            extra = msg.get("telekinesis-locked-extra",
                    "level", LotusCoreApi.get().level().getTelekinesisUnlockLevel());
        }
        p.sendMessage(msg.get("toggle-state",
                "name", cap(name),
                "state", msg.get(on ? "toggle-on" : "toggle-off"),
                "extra", extra));
        return true;
    }

    /**
     * Admin: /lotus skills admin ... (short: /skills admin ...).
     *   set <player> <skill> <level> [noprizes]
     *   add <player> <skill> <xp> [noprizes]
     *   reset <player> [skill]         xp back to 0 (one or all skills)
     *   key give <player> [amount]     Crate Keys, 1-64, online only
     *   reload                         config + messages live reload
     * Admin set/add grant ALL crossed level prizes by default,
     * same as a natural level-up: every level above the claimed
     * level pays exactly once (coins/Level XP/keys/effects/
     * emblems, difficulty-scaled per level, summary in chat).
     * The optional trailing [noprizes] skips granting; claimed
     * still moves, so a repeat set/add grants 0, never double.
     * Reset never pays. Targets may be offline when LotusCore
     * knows the name, except key give and a prize grant crossing
     * a Crate Key level,
     * which need an online inventory (refused, nothing changed).
     * Whole branch needs lotus.skills.admin (default op).
     */
    private boolean admin(CommandSender sender, String[] args) {
        SkillsMessages msg = service.messages();
        if (!sender.hasPermission("lotus.skills.admin")) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(msg.get("admin-help"));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (java.util.Arrays.asList("set", "add", "reset", "key",
                "reload").contains(sub)
                && !sender.hasPermission("lotus.skills.admin." + sub)) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        if (sub.equals("reload")) {
            reloadLotus();
            sender.sendMessage(service.messages().get("admin-reloaded"));
            return true;
        }
        if (sub.equals("key")) return adminKey(sender, args);
        if (sub.equals("set") || sub.equals("add")) {
            Boolean prizes = PrizeMath.parseGrantPrizes(args);
            if (prizes == null) {
                sender.sendMessage(msg.get("admin-set-usage"));
                return true;
            }
            UUID target = resolvePlayer(args[1]);
            Skill skill = Skill.byKey(args[2]);
            if (target == null) {
                sender.sendMessage(msg.get("admin-unknown-player",
                        "player", args[1]));
                return true;
            }
            if (skill == null) {
                sender.sendMessage(msg.get("admin-unknown-skill",
                        "skill", args[2]));
                return true;
            }
            SkillCurve curve = service.curve();
            long xp;
            if (sub.equals("set")) {
                long level = SkillsValidate.parseBounded(
                        args[3], 1, curve.getMaxLevel());
                if (level < 0) {
                    sender.sendMessage(msg.get("admin-bad-amount",
                            "amount", args[3],
                            "max", curve.getMaxLevel()));
                    return true;
                }
                xp = curve.cumXp((int) level);
            } else {
                long add = SkillsValidate.parseBounded(
                        args[3], 1, 10000000L);
                if (add < 0) {
                    sender.sendMessage(msg.get("admin-bad-amount",
                            "amount", args[3],
                            "max", CoinMath.format(10000000L)));
                    return true;
                }
                xp = Math.min(curve.cumXp(curve.getMaxLevel()),
                        store.getXp(target, skill) + add);
            }
            int oldLevel = curve.levelForXp(store.getXp(target, skill));
            int claimed = store.getClaimed(target, skill);
            int newLevel = curve.levelForXp(xp);
            Player online = Bukkit.getPlayer(target);
            if (prizes && online == null) {
                // Crate Keys / milestone items need an inventory:
                // refuse the whole grant rather than advance
                // claimed and lose them.
                java.util.Map<Integer, Integer> itemCounts =
                        new java.util.HashMap<Integer, Integer>();
                for (java.util.Map.Entry<Integer, Object[]> e
                        : service.config().milestoneItems.entrySet()) {
                    itemCounts.put(e.getKey(),
                            (Integer) e.getValue()[1]);
                }
                long[] would = PrizeMath.totals(curve, claimed, newLevel,
                        service.config().keyCounts, itemCounts, 1.0, 1.0);
                if (would[2] > 0 || would[4] > 0) {
                    sender.sendMessage(msg.get("admin-prizes-online-only",
                            "player", displayName(target, args[1]),
                            "keys", would[2]));
                    return true;
                }
            }
            // Claimed advances first: prizes pay exactly once, a
            // repeat set/add to the same level pays nothing again.
            // High-water only: setting DOWN must never lower claimed,
            // or re-earning the levels would pay prizes/keys twice.
            store.setXpClaimed(target, skill, xp,
                    Math.max(claimed, newLevel));
            store.flush(5); // claimed on disk before any prize grant
            refreshEffects(target);
            if (!prizes) {
                sender.sendMessage(msg.get("admin-set-done-noprizes",
                        "player", displayName(target, args[1]),
                        "skill", skill.display, "level", newLevel,
                        "xp", CoinMath.format(xp)));
                return true;
            }
            java.util.List<String> summary =
                    new java.util.ArrayList<String>();
            long[] totals = service.grantPrizeRange(online, target,
                    skill, oldLevel, claimed, newLevel, summary);
            // Target already saw the 2-line summary; echo it (with
            // the target name) to a sender who is not the target.
            // No extra done line on top: it repeated the totals.
            if (totals[3] > 0 && (!(sender instanceof Player)
                    || !((Player) sender).getUniqueId().equals(target))) {
                for (int i = 0; i < summary.size(); i++) {
                    sender.sendMessage(i == 0
                            ? msg.get("admin-summary-player",
                                    "player", displayName(target, args[1]),
                                    "line", summary.get(i))
                            : summary.get(i));
                }
            }
            if (newLevel > oldLevel && totals[3] > 0) {
                Bukkit.getPluginManager().callEvent(new SkillLevelUpEvent(
                        target, skill, oldLevel, newLevel));
            }
            if (totals[3] > 0) return true;
            sender.sendMessage(msg.get("admin-set-done-prizes",
                    "player", displayName(target, args[1]),
                    "skill", skill.display, "level", newLevel,
                    "xp", CoinMath.format(xp),
                    "levels", totals[3],
                    "coins", CoinMath.format(totals[0]),
                    "level_xp", CoinMath.format(totals[1]),
                    "keys", totals[2]));
            return true;
        }
        if (sub.equals("reset")) {
            if (args.length < 2 || args.length > 3) {
                sender.sendMessage(msg.get("admin-help"));
                return true;
            }
            UUID target = resolvePlayer(args[1]);
            if (target == null) {
                sender.sendMessage(msg.get("admin-unknown-player",
                        "player", args[1]));
                return true;
            }
            Skill only = args.length == 3 ? Skill.byKey(args[2]) : null;
            if (args.length == 3 && only == null) {
                sender.sendMessage(msg.get("admin-unknown-skill",
                        "skill", args[2]));
                return true;
            }
            for (Skill skill : Skill.values()) {
                if (only == null || only == skill) {
                    // Claimed is a high-water mark: reset keeps it,
                    // so re-earning levels never pays prizes twice.
                    store.setXpClaimed(target, skill, 0L,
                            Math.max(1, store.getClaimed(target, skill)));
                }
            }
            refreshEffects(target);
            sender.sendMessage(msg.get("admin-reset-done",
                    "player", displayName(target, args[1]),
                    "skill", only == null ? "all" : only.display));
            return true;
        }
        sender.sendMessage(msg.get("admin-help"));
        return true;
    }

    /**
     * Admin buff toggles: /lotus skills buffs [on|off|<skill> on|off].
     * No argument shows global + per-skill state. A set writes
     * buffs.enabled / buffs.<skill>.enabled to config.yml, saves,
     * and reloads live (effects/speed/GUI refresh, no restart).
     * Needs lotus.skills.admin (default op); console allowed.
     * Note saveConfig() rewrites config.yml (Bukkit behaviour:
     * hand-written comments in it are lost on a set).
     */
    private boolean adminBuffs(CommandSender sender, String[] args) {
        SkillsMessages msg = service.messages();
        if (!sender.hasPermission("lotus.skills.admin")
                || !sender.hasPermission("lotus.skills.admin.buffs")) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        String[] parsed = SkillBuffs.parseBuffsCommand(args);
        if (parsed == null) {
            sender.sendMessage(msg.get("buffs-usage"));
            return true;
        }
        SkillsConfig cfg = service.config();
        if ("state".equals(parsed[0])) {
            sender.sendMessage(msg.get("buffs-header",
                    "state", msg.get(cfg.buffsEnabled
                            ? "toggle-on" : "toggle-off")));
            // All 7 skills on one line, not one line each.
            StringBuilder row = new StringBuilder();
            for (Skill skill : Skill.values()) {
                if (row.length() > 0) row.append(" &7\u00b7 ");
                row.append(msg.get("buffs-line",
                        "skill", skill.display,
                        "state", msg.get(cfg.buffs.get(skill).enabled
                                ? "toggle-on" : "toggle-off")));
            }
            sender.sendMessage(SkillsText.color(row.toString()));
            return true;
        }
        boolean on = "on".equals(parsed[2]);
        if ("global".equals(parsed[0])) {
            getConfig().set("buffs.enabled", on);
            saveConfig();
            reloadLotus();
            sender.sendMessage(service.messages().get("buffs-set-global",
                    "state", service.messages().get(
                            on ? "toggle-on" : "toggle-off")));
            return true;
        }
        Skill skill = Skill.byKey(parsed[1]);
        if (skill == null) {
            sender.sendMessage(msg.get("admin-unknown-skill",
                    "skill", parsed[1]));
            return true;
        }
        getConfig().set("buffs." + skill.key() + ".enabled", on);
        saveConfig();
        reloadLotus();
        sender.sendMessage(service.messages().get("buffs-set-skill",
                "skill", skill.display,
                "state", service.messages().get(
                        on ? "toggle-on" : "toggle-off")));
        return true;
    }

    private boolean adminKey(CommandSender sender, String[] args) {
        SkillsMessages msg = service.messages();
        if (args.length < 3 || args.length > 4
                || !args[1].equalsIgnoreCase("give")) {
            sender.sendMessage(msg.get("admin-help"));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            sender.sendMessage(msg.get("admin-unknown-player",
                    "player", args[2]));
            return true;
        }
        long amount = args.length == 4
                ? SkillsValidate.parseBounded(args[3], 1, 64) : 1;
        if (amount < 0) {
            sender.sendMessage(msg.get("admin-bad-amount",
                    "amount", args[3], "max", 64));
            return true;
        }
        org.bukkit.inventory.ItemStack key = service.crateKey();
        key.setAmount((int) amount);
        SkillsService.giveOrDrop(target, key);
        sender.sendMessage(msg.get("admin-key-done",
                "player", target.getName(), "amount", amount));
        target.sendMessage(msg.get("admin-key-received", "amount", amount));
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

    private void refreshEffects(UUID uuid) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            service.removeEffects(online);
            service.applyEffects(online);
        }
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
        boolean admin = sender.hasPermission("lotus.skills.admin");
        if (name.equals("skills")) {
            if (args.length == 1) {
                out.add("info");
                if (admin) { out.add("admin"); out.add("buffs"); }
            } else if (admin && args[0].equalsIgnoreCase("buffs")) {
                if (args.length == 2) {
                    out.addAll(Arrays.asList("on", "off"));
                    for (Skill s : Skill.values()) out.add(s.key());
                } else if (args.length == 3) {
                    out.addAll(Arrays.asList("on", "off"));
                }
            } else if (admin && args[0].equalsIgnoreCase("admin")) {
                if (args.length == 2) {
                    out.addAll(Arrays.asList(
                            "set", "add", "reset", "key", "reload"));
                } else if (args.length == 3
                        && !args[1].equalsIgnoreCase("reload")) {
                    if (args[1].equalsIgnoreCase("key")) out.add("give");
                    else out.addAll(onlineNames());
                } else if (args.length == 4
                        && args[1].equalsIgnoreCase("key")) {
                    out.addAll(onlineNames());
                } else if (args.length == 4
                        && (args[1].equalsIgnoreCase("set")
                            || args[1].equalsIgnoreCase("add")
                            || args[1].equalsIgnoreCase("reset"))) {
                    for (Skill s : Skill.values()) out.add(s.key());
                } else if (args.length == 6
                        && (args[1].equalsIgnoreCase("set")
                            || args[1].equalsIgnoreCase("add"))) {
                    out.add("noprizes");
                }
            }
        } else if (name.equals("xpfb") || name.equals("telekinesis")
                || name.equals("magnet")) {
            if (args.length == 1) out.addAll(Arrays.asList("on", "off"));
        }
        return filterPrefix(out, args);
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

    private boolean toggleValue(SkillsStore.State s, String name) {
        if (name.equals("xpfb")) return s.xpfb;
        if (name.equals("telekinesis")) return s.telekinesis;
        return s.magnet;
    }

    private void setToggle(SkillsStore.State s, String name, boolean on) {
        if (name.equals("xpfb")) s.xpfb = on;
        else if (name.equals("telekinesis")) s.telekinesis = on;
        else s.magnet = on;
    }

    private static String cap(String s) {
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
