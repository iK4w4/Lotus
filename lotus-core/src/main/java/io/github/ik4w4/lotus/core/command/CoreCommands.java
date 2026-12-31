package io.github.ik4w4.lotus.core.command;

import io.github.ik4w4.lotus.core.LotusCorePlugin;
import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusAPI;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.api.LotusSubcommand;
import io.github.ik4w4.lotus.core.api.ServerProfile;
import io.github.ik4w4.lotus.core.preset.PresetService;
import io.github.ik4w4.lotus.core.config.ConfigBackup;
import io.github.ik4w4.lotus.core.config.ConfigEditor;
import io.github.ik4w4.lotus.core.config.YamlGuard;
import io.github.ik4w4.lotus.core.config.CoreConfig;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.gui.LevelGui;
import io.github.ik4w4.lotus.core.gui.MenuGui;
import io.github.ik4w4.lotus.core.level.LevelCurve;
import io.github.ik4w4.lotus.core.level.LevelService;
import io.github.ik4w4.lotus.core.level.LevelSummary;
import io.github.ik4w4.lotus.core.level.TelekinesisLine;
import io.github.ik4w4.lotus.core.util.BrandedBroadcast;
import io.github.ik4w4.lotus.core.util.Messages;
import io.github.ik4w4.lotus.core.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * /lotus router plus the short aliases /balance /pay /level /menu.
 *
 * Primary form is always /lotus <sub> ...; Core registers its own
 * subcommands (menu, balance, pay, level, help, version, eco, player,
 * difficulty, broadcast, reload) into the same router modules use through
 * LotusCoreApi.registerSubcommand, so /lotus help and tab-completion
 * list the whole suite, grouped player/admin and filtered by the
 * sender's permissions. Short aliases can be turned off with
 * commands.short-aliases: false (live on reload).
 *
 * All text from messages.yml; feature toggles, permission nodes, pay
 * tax/min/max/cooldown and sounds come from the plugin's current
 * CoreConfig, so /lotus reload applies live.
 */
public final class CoreCommands implements CommandExecutor, TabCompleter {

    private final LotusCorePlugin plugin;
    private final Messages messages;
    private final MenuGui menuGui;
    private final LevelGui levelGui;
    /** Last successful /pay per player, for the cooldown. Cleared on quit. */
    private final Map<UUID, Long> lastPay = new ConcurrentHashMap<UUID, Long>();

    public CoreCommands(LotusCorePlugin plugin, Messages messages,
                        MenuGui menuGui, LevelGui levelGui) {
        this.plugin = plugin;
        this.messages = messages;
        this.menuGui = menuGui;
        this.levelGui = levelGui;
        registerCoreSubcommands();
    }

    /** Quit cleanup: drop per-player command state. */
    public void forget(UUID uuid) {
        lastPay.remove(uuid);
    }

    // ---- subcommand registration ----

    private void registerCoreSubcommands() {
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return;
        }
        CoreConfig config = plugin.coreConfig();
        api.registerSubcommand("menu", config.permissionUse,
                "/lotus menu", "main menu", false,
                (sender, args) -> menu(sender));
        api.registerSubcommand("balance", config.permissionUse,
                "/lotus balance [player]", "your purse", false,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return balance(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        return args.length <= 1 && canSeeOthers(sender,
                                plugin.coreConfig().permissionBalanceOthers)
                                ? onlinePlayerNames() : noCandidates();
                    }
                }, "bal", "purse");
        api.registerSubcommand("pay", config.permissionUse,
                "/lotus pay <player> <amount>", "send Coins", false,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return pay(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        return args.length <= 1
                                ? onlinePlayerNames() : noCandidates();
                    }
                });
        api.registerSubcommand("level", config.permissionUse,
                "/lotus level [info|player]", "your Level and next prize",
                false, new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return level(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        return levelComplete(sender, args);
                    }
                }, "levels");
        api.registerSubcommand("help", null,
                "/lotus help", "this list", false,
                (sender, args) -> help(sender));
        api.registerSubcommand("version", null,
                "/lotus version", "versions and modules", false,
                (sender, args) -> version(sender), "info");
        api.registerSubcommand("eco", config.permissionAdmin,
                "/lotus eco <give|take|set|reset> <player> [amount]",
                "change a balance", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return eco(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        if (args.length <= 1) {
                            return Arrays.asList("give", "take", "set", "reset");
                        }
                        return args.length == 2
                                ? onlinePlayerNames() : noCandidates();
                    }
                });
        api.registerSubcommand("player", config.permissionAdmin,
                "/lotus player <name> [info]",
                "coins, level and difficulty of a player", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return playerInfo(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        if (args.length <= 1) {
                            return onlinePlayerNames();
                        }
                        return args.length == 2
                                ? Arrays.asList("info") : noCandidates();
                    }
                });
        api.registerSubcommand("difficulty", config.permissionUse,
                "/lotus difficulty [preset]",
                "show difficulty (admin: set preset)", false,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return difficulty(sender, args);
                    }
                    public List<String> complete(CommandSender sender, String[] args) {
                        if (args.length > 1 || !isAdminSender(sender)) {
                            return noCandidates();
                        }
                        List<String> out = new ArrayList<String>(
                                Arrays.asList(PRESET_NAMES));
                        out.add("custom");
                        return out;
                    }
                });
        api.registerSubcommand("broadcast", config.permissionAdmin,
                "/lotus broadcast <message>",
                "branded server announcement", true,
                (sender, args) -> broadcast(sender, args));
        api.registerSubcommand("reload", config.permissionAdmin,
                "/lotus reload", "reload every Lotus module live", true,
                (sender, args) -> reload(sender));
        api.registerSubcommand("config", config.permissionAdmin,
                "/lotus config <get|set> <module> <path> [value]",
                "read/write a module config value live", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender,
                                           String[] args) {
                        return configCommand(sender, args);
                    }
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        return configComplete(sender, args);
                    }
                });
        api.registerSubcommand("preset", config.permissionAdmin,
                "/lotus preset [casual|skyblock|hardcore|minimal|custom]",
                "server profile: difficulty + features in one command",
                true, new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return preset(sender, args);
                    }
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        return args.length <= 1
                                ? Arrays.asList("casual", "skyblock",
                                        "hardcore", "minimal", "custom")
                                : noCandidates();
                    }
                }, "profile");
        api.registerSubcommand("setup", config.permissionAdmin,
                "/lotus setup", "first-install setup wizard", true,
                (sender, args) -> setup(sender));
        api.registerSubcommand("features", config.permissionAdmin,
                "/lotus features [module] [feature] [on|off]",
                "list or toggle module features", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return features(sender, args);
                    }
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        if (args.length <= 1) {
                            List<String> out = new ArrayList<String>();
                            for (String[] pair : CONFIG_MODULES) {
                                out.add(pair[0]);
                            }
                            return out;
                        }
                        if (args.length == 2) {
                            Plugin module = configModulePlugin(args[0]);
                            return module == null ? noCandidates()
                                    : new ArrayList<String>(plugin.presets()
                                            .featuresOf(module.getName())
                                            .keySet());
                        }
                        return args.length == 3
                                ? Arrays.asList("on", "off")
                                : noCandidates();
                    }
                });
        api.registerSubcommand("item", config.permissionAdmin,
                "/lotus item give <id> [player] [amount]",
                "give a custom-items.yml item", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender, String[] args) {
                        return item(sender, args);
                    }
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        if (args.length <= 1) {
                            return Arrays.asList("give", "list");
                        }
                        if (args.length == 2
                                && args[0].equalsIgnoreCase("give")) {
                            return plugin.customItems().ids();
                        }
                        return args.length == 3
                                ? onlinePlayerNames() : noCandidates();
                    }
                });        // /lotus admin umbrella (mod): eco / level / skills /
        // broadcast under one admin-first tree.
        api.registerSubcommand("admin", config.permissionAdmin,
                "/lotus admin [eco|level|skills|broadcast] ...",
                "admin commands", true,
                new LotusSubcommand() {
                    public boolean execute(CommandSender sender,
                                           String[] args) {
                        return adminUmbrella(sender, args);
                    }
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        if (args.length <= 1) {
                            return Arrays.asList("eco", "level",
                                    "skills", "broadcast");
                        }
                        return noCandidates();
                    }
                });
    }

    /** Permission nodes may be renamed in config; keep the router in sync. */
    public void refreshSubcommandPermissions() {
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return;
        }
        CoreConfig config = plugin.coreConfig();
        SubcommandRouter router = api.router();
        router.setPermission("menu", config.permissionUse);
        router.setPermission("balance", config.permissionUse);
        router.setPermission("pay", config.permissionUse);
        router.setPermission("level", config.permissionUse);
        router.setPermission("eco", config.permissionAdmin);
        router.setPermission("player", config.permissionAdmin);
        router.setPermission("difficulty", config.permissionUse);
        router.setPermission("broadcast", config.permissionAdmin);
        router.setPermission("reload", config.permissionAdmin);
        router.setPermission("config", config.permissionAdmin);
        router.setPermission("preset", config.permissionAdmin);
        router.setPermission("setup", config.permissionAdmin);
        router.setPermission("features", config.permissionAdmin);
        router.setPermission("item", config.permissionAdmin);
        router.setPermission("admin", config.permissionAdmin);
    }

    // ---- Bukkit command entry points ----

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (name.equals("lotus")) {
            return lotus(sender, args);
        }
        if (!plugin.coreConfig().shortAliases) {
            messages.send(sender, "short-alias-disabled", "command", name);
            return true;
        }
        if (name.equals("balance")) {
            return balance(sender, args);
        }
        if (name.equals("pay")) {
            return pay(sender, args);
        }
        if (name.equals("level")) {
            return level(sender, args);
        }
        if (name.equals("menu")) {
            return menu(sender);
        }
        return false;
    }

    /** /lotus [sub] [args...]: player alone opens menu, console gets help. */
    private boolean lotus(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return sender instanceof Player ? menu(sender) : help(sender);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        SubcommandRouter router = api.router();
        SubcommandRouter.Entry entry = router.lookup(args[0]);
        Predicate<String> hasPermission = sender::hasPermission;
        if (entry == null) {
            messages.send(sender, "unknown-subcommand", "input", args[0]);
            String suggestion = router.suggest(args[0], hasPermission,
                    isAdminSender(sender));
            if (suggestion != null) {
                messages.send(sender, "unknown-subcommand-suggest",
                        "suggestion", suggestion);
            } else {
                messages.send(sender, "unknown-subcommand-hint");
            }
            return true;
        }
        if (!entry.visibleTo(hasPermission)) {
            messages.send(sender, "no-permission");
            return true;
        }
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        try {
            return entry.handler.execute(sender, rest);
        } catch (RuntimeException e) {
            plugin.getLogger().warning("/lotus " + entry.name
                    + " failed for " + sender.getName() + ": " + e);
            messages.send(sender, "command-failed");
            return true;
        }
    }

    /** Grouped, permission-filtered help built from the live registry. */
    private boolean help(CommandSender sender) {
        messages.send(sender, "help-header",
                "version", plugin.getDescription().getVersion());
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return true;
        }
        // Admin-group usage only for lotus.admin/op senders (or the
        // holder of that entry's own admin node): never to players.
        List<SubcommandRouter.Entry> visible = api.router().helpVisible(
                sender::hasPermission, isAdminSender(sender));
        sendHelpGroup(sender, visible, false, "help-player-header");
        sendHelpGroup(sender, visible, true, "help-admin-header");
        return true;
    }

    private void sendHelpGroup(CommandSender sender,
                               List<SubcommandRouter.Entry> visible,
                               boolean admin, String headerKey) {
        boolean headerSent = false;
        for (SubcommandRouter.Entry entry : visible) {
            if (entry.admin != admin) {
                continue;
            }
            if (!headerSent) {
                messages.send(sender, headerKey);
                headerSent = true;
            }
            if (entry.description.isEmpty()) {
                messages.send(sender, "help-line-plain",
                        "usage", entry.usage);
            } else {
                messages.send(sender, "help-line",
                        "usage", entry.usage,
                        "description", entry.description);
            }
        }
    }

    /** /lotus version (alias info): Core, API, difficulty, modules. */
    private boolean version(CommandSender sender) {
        LotusCoreApi api = LotusCoreApi.get();
        List<String> modules = new ArrayList<String>();
        if (api != null) {
            for (LotusCoreApi.ModuleInfo module : api.modules()) {
                modules.add(module.toString());
            }
        }
        // Suite modules that have not registered yet still show up.
        String[] suite = {"LotusSkills", "LotusShop", "LotusWorld",
                "LotusEnchants", "LotusChance", "LotusPets"};
        for (String name : suite) {
            Plugin module = Bukkit.getPluginManager().getPlugin(name);
            if (module != null && module.isEnabled()
                    && (api == null || api.module(name) == null)) {
                modules.add(name + " "
                        + module.getDescription().getVersion());
            }
        }
        CoreConfig config = plugin.coreConfig();
        messages.send(sender, "version-info",
                "version", plugin.getDescription().getVersion(),
                "api", LotusAPI.API_VERSION,
                "difficulty", currentDifficulty(config).preset,
                "currency", api == null ? config.currencyName
                        : api.currencyName(),
                "players", Integer.toString(
                        api == null ? 0 : api.players().size()),
                "modules", modules.isEmpty() ? "-"
                        : join(modules, ", "));
        return true;
    }

    /**
     * Admin sender for help/completion filtering and admin handlers:
     * op (console included), the configured admin node, or lotus.admin
     * itself when the node was renamed in config.
     */
    private boolean isAdminSender(CommandSender sender) {
        return sender.isOp()
                || sender.hasPermission(plugin.coreConfig().permissionAdmin)
                || sender.hasPermission("lotus.admin");
    }

    /** Granular admin node lotus.admin.<sub> (default op, child of
     *  lotus.admin): revoking it blocks that admin branch only. */
    private boolean adminGranular(CommandSender sender, String sub) {
        if (sender.hasPermission("lotus.admin." + sub)) return true;
        messages.send(sender, "no-permission");
        return false;
    }

    /** /lotus admin [eco|level|skills|broadcast] ... (mod tree).
     *  Skills delegates through the router entry LotusSkills
     *  registered, so its own admin checks still run. */
    private boolean adminUmbrella(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            // Canonical (mod): player gets the Admin Hub GUI,
            // console keeps the text usage.
            if (sender instanceof Player) {
                plugin.setupGui().openAdminHub((Player) sender);
            } else {
                messages.send(sender, "admin-usage");
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        String[] rest = Arrays.copyOfRange(args, 1, args.length);
        if (sub.equals("eco")) return eco(sender, rest);
        if (sub.equals("broadcast")) return broadcast(sender, rest);
        if (sub.equals("level")) {
            return level(sender, prepend("admin", rest));
        }
        if (sub.equals("skills")) {
            LotusCoreApi api = LotusCoreApi.get();
            SubcommandRouter.Entry entry = api == null ? null
                    : api.router().lookup("skills");
            if (entry == null) {
                messages.send(sender, "admin-usage");
                return true;
            }
            return entry.handler.execute(sender, prepend("admin", rest));
        }
        messages.send(sender, "admin-usage");
        return true;
    }

    private static String[] prepend(String first, String[] rest) {
        String[] out = new String[rest.length + 1];
        out[0] = first;
        System.arraycopy(rest, 0, out, 1, rest.length);
        return out;
    }

    /**
     * /lotus broadcast <message...> (admin/console only): branded
     * announcement for deploy/restart warnings, no [Server]/[Rcon]
     * prefix. RCON/console runs it as
     * {@code lotus broadcast Server restarting in 5 minutes}.
     */
    private boolean broadcast(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "broadcast")) {
            messages.send(sender, "no-permission");
            return true;
        }
        String text = join(Arrays.asList(args), " ");
        if (BrandedBroadcast.format(text) == null) {
            messages.send(sender, "broadcast-usage");
            return true;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null || !api.broadcast(text)) {
            messages.send(sender, "broadcast-usage");
            return true;
        }
        return true;
    }


    // ---- /lotus config get/set <module> <path> [value] (admin) ----

    private static final String[][] CONFIG_MODULES = {
            {"core", "LotusCore"}, {"skills", "LotusSkills"},
            {"shop", "LotusShop"}, {"world", "LotusWorld"},
            {"enchants", "LotusEnchants"}, {"chance", "LotusChance"},
            {"pets", "LotusPets"}};

    private Plugin configModulePlugin(String name) {
        if (name == null) return null;
        for (String[] pair : CONFIG_MODULES) {
            if (pair[0].equalsIgnoreCase(name)
                    || pair[1].equalsIgnoreCase(name)) {
                return Bukkit.getPluginManager().getPlugin(pair[1]);
            }
        }
        return null;
    }

    private List<String> readLines(java.io.File file) {
        try {
            return new ArrayList<String>(java.nio.file.Files.readAllLines(
                    file.toPath(), java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private static String joinLines(List<String> lines) {
        StringBuilder out = new StringBuilder();
        for (String line : lines) out.append(line).append('\n');
        return out.toString();
    }

    private List<String> bundledConfigLines(Plugin module) {
        try {
            java.io.InputStream in = module.getResource("config.yml");
            if (in == null) return new ArrayList<String>();
            List<String> out = new ArrayList<String>();
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(in,
                            java.nio.charset.StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) out.add(line);
            reader.close();
            return out;
        } catch (Exception e) {
            return new ArrayList<String>();
        }
    }

    /**
     * Admin config editor: scalar values only (lists/sections are
     * edited in the file). Set validates type against the live or
     * bundled value plus known ranges, writes config.yml preserving
     * comments, then reloads that module live. Missing keys are
     * inserted, so old live files gain new settings in place.
     */
    private boolean configCommand(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "config")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 3
                || !(args[0].equalsIgnoreCase("get")
                        || args[0].equalsIgnoreCase("set"))) {
            messages.send(sender, "config-usage");
            return true;
        }
        Plugin module = configModulePlugin(args[1]);
        if (module == null) {
            messages.send(sender, "config-unknown-module",
                    "module", args[1]);
            return true;
        }
        String path = args[2];
        if (!ConfigEditor.validPath(path)) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "bad path");
            return true;
        }
        java.io.File file = new java.io.File(
                module.getDataFolder(), "config.yml");
        if (YamlGuard.backupIfCorrupt(file, plugin.getLogger()) != null) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "config.yml is corrupt YAML (backed up, "
                            + "left untouched) - fix it first");
            return true;
        }
        List<String> lines = readLines(file);
        if (lines == null) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "config.yml not readable");
            return true;
        }
        String live = ConfigEditor.get(lines, path);
        if (args[0].equalsIgnoreCase("get")) {
            if (live != null) {
                messages.send(sender, "config-get", "module",
                        module.getName(), "path", path, "value", live);
            } else if (ConfigEditor.isSection(lines, path)) {
                messages.send(sender, "config-error", "module",
                        module.getName(), "path", path,
                        "reason", "section, not a value");
            } else {
                String bundled = ConfigEditor.get(
                        bundledConfigLines(module), path);
                messages.send(sender, "config-get-default", "module",
                        module.getName(), "path", path,
                        "value", bundled == null ? "(code default)"
                                : bundled);
            }
            return true;
        }
        if (args.length < 4) {
            messages.send(sender, "config-usage");
            return true;
        }
        String input = join(Arrays.asList(
                Arrays.copyOfRange(args, 3, args.length)), " ");
        String existing = live != null ? live : ConfigEditor.get(
                bundledConfigLines(module), path);
        if (existing == null) {
            // Unknown path: a typo must not insert a junk key that
            // reload silently ignores. Keys missing from an old live
            // file are fine - they exist in the bundled config above.
            // Brand-new dynamic map entries (sell.prices.X, npc
            // types) are added by editing config.yml directly.
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "unknown path (not in live or bundled "
                            + "config; check spelling)");
            return true;
        }
        String[] error = new String[]{""};
        String raw = ConfigEditor.validate(path, input, existing, error);
        if (raw == null) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path, "reason", error[0]);
            return true;
        }
        String lower = path.toLowerCase(Locale.ROOT);
        if (lower.contains("material") || lower.endsWith("filler")
                || lower.endsWith("checker") || lower.endsWith("corner")
                || lower.endsWith("accent") || lower.endsWith("icon")
                || lower.endsWith("locked")) {
            org.bukkit.Material mat =
                    org.bukkit.Material.matchMaterial(input.trim());
            if (mat == null) {
                messages.send(sender, "config-error", "module",
                        module.getName(), "path", path,
                        "reason", "unknown material " + input.trim());
                return true;
            }
            raw = mat.name();
        }
        if (!ConfigEditor.set(lines, path, raw)) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "section or inline map/list - edit file");
            return true;
        }
        try {
            YamlGuard.loadStrict(joinLines(lines));
        } catch (Exception e) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "edit would corrupt the YAML ("
                            + YamlGuard.describe(e) + "); not saved");
            return true;
        }
        try {
            ConfigBackup.writeLinesAtomically(file, lines,
                    plugin.getLogger());
        } catch (Exception e) {
            messages.send(sender, "config-error", "module",
                    module.getName(), "path", path,
                    "reason", "save failed: " + e.getMessage());
            return true;
        }
        String reloadNote = "reloaded";
        try {
            if (module == plugin) {
                if (!plugin.reloadLotusChecked()) {
                    reloadNote = "saved, reload kept previous values"
                            + " (corrupt config/messages - see console)";
                }
            } else {
                module.getClass().getMethod("reloadLotus").invoke(module);
            }
        } catch (Exception e) {
            reloadNote = "saved, reload failed: " + e.getMessage();
            plugin.getLogger().warning(module.getName()
                    + " reload after config set failed: " + e);
        }
        messages.send(sender, "config-set", "module", module.getName(),
                "path", path, "value", raw, "reload", reloadNote);
        return true;
    }

    private List<String> configComplete(CommandSender sender,
                                        String[] args) {
        if (!isAdminSender(sender)) return noCandidates();
        if (args.length <= 1) return Arrays.asList("get", "set");
        if (args.length == 2) {
            List<String> out = new ArrayList<String>();
            for (String[] pair : CONFIG_MODULES) out.add(pair[0]);
            return out;
        }
        if (args.length == 3) {
            Plugin module = configModulePlugin(args[1]);
            if (module == null) return noCandidates();
            List<String> lines = readLines(new java.io.File(
                    module.getDataFolder(), "config.yml"));
            if (lines == null) lines = new ArrayList<String>();
            List<String> out = ConfigEditor.scalarPaths(lines);
            for (String path : ConfigEditor.scalarPaths(
                    bundledConfigLines(module))) {
                if (!out.contains(path)) out.add(path);
            }
            return out;
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("set")) {
            Plugin module = configModulePlugin(args[1]);
            if (module != null) {
                List<String> lines = readLines(new java.io.File(
                        module.getDataFolder(), "config.yml"));
                String live = lines == null ? null
                        : ConfigEditor.get(lines, args[2]);
                if (live == null) {
                    live = ConfigEditor.get(
                            bundledConfigLines(module), args[2]);
                }
                if (ConfigEditor.boolValue(live) != null) {
                    return Arrays.asList("true", "false");
                }
            }
        }
        return noCandidates();
    }

    /** /lotus preset [name] (admin): show or apply a server profile. */
    private boolean preset(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "preset")) {
            messages.send(sender, "no-permission");
            return true;
        }
        String current = plugin.presets().currentProfile();
        if (args.length == 0) {
            messages.send(sender, "preset-header", "preset", current);
            for (ServerProfile profile : ServerProfile.ALL) {
                messages.send(sender, "preset-row",
                        "preset", profile.id,
                        "description", profile.description,
                        "current", profile.id.equals(current)
                                ? " &a(current)" : "");
            }
            messages.send(sender, "preset-usage");
            return true;
        }
        ServerProfile profile = ServerProfile.byId(args[0]);
        if (profile == null) {
            messages.send(sender, "preset-invalid", "input", args[0]);
            return true;
        }
        PresetService.Result result = plugin.presets().apply(profile);
        sendPresetResult(sender, profile, result);
        return true;
    }

    /**
     * Honest preset reply: full success, partial (named failures),
     * or failure - never "applied" when a module write/reload
     * failed. Shared shape with the setup wizard.
     */
    private void sendPresetResult(CommandSender sender,
                                  ServerProfile profile,
                                  PresetService.Result result) {
        if (result == null || (!result.cancelled && !result.ok()
                && result.modulesWritten == 0)) {
            messages.send(sender, "preset-failed", "preset", profile.id);
        } else if (result.cancelled) {
            messages.send(sender, "preset-cancelled", "preset", profile.id);
        } else if (result.ok()) {
            messages.send(sender, "preset-applied",
                    "preset", profile.displayName,
                    "modules", Integer.toString(result.modulesWritten),
                    "toggles", Integer.toString(result.togglesWritten));
        } else {
            List<String> failed = new ArrayList<String>(
                    result.failedModules);
            for (String name : result.reloadFailedModules) {
                if (!failed.contains(name)) failed.add(name);
            }
            messages.send(sender, "preset-partial",
                    "preset", profile.displayName,
                    "modules", Integer.toString(result.modulesWritten),
                    "toggles", Integer.toString(result.togglesWritten),
                    "failed", join(failed, ", "));
        }
        if (result != null && !result.skippedModules.isEmpty()) {
            messages.send(sender, "preset-skipped",
                    "modules", join(result.skippedModules, ", "));
        }
        if (result != null && result.togglesVetoed > 0) {
            messages.send(sender, "preset-vetoed",
                    "vetoed", Integer.toString(result.togglesVetoed));
        }
    }

    /** /lotus setup (admin): profile wizard GUI; console gets text. */
    private boolean setup(CommandSender sender) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "setup")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (sender instanceof Player) {
            plugin.setupGui().open((Player) sender);
        } else {
            return preset(sender, new String[0]);
        }
        return true;
    }

    /** /lotus features [module] [feature] [on|off] (admin). */
    private boolean features(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "features")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0 && sender instanceof Player) {
            // Canonical (mod): player gets the toggle GUI,
            // console keeps the text list below.
            plugin.setupGui().openFeatures((Player) sender, 0);
            return true;
        }
        if (args.length == 0) {
            for (String[] pair : CONFIG_MODULES) {
                Plugin module = Bukkit.getPluginManager().getPlugin(pair[1]);
                if (module == null || !module.isEnabled()) continue;
                messages.send(sender, "features-header", "module", pair[1]);
                for (Map.Entry<String, Boolean> feature
                        : plugin.presets().featuresOf(pair[1]).entrySet()) {
                    messages.send(sender, "features-row",
                            "feature", feature.getKey(),
                            "state", feature.getValue().booleanValue()
                                    ? "&aon" : "&coff");
                }
            }
            messages.send(sender, "features-usage");
            return true;
        }
        Plugin module = configModulePlugin(args[0]);
        if (module == null || !module.isEnabled()) {
            messages.send(sender, "config-unknown-module", "module", args[0]);
            return true;
        }
        Map<String, Boolean> features =
                plugin.presets().featuresOf(module.getName());
        if (args.length == 1) {
            messages.send(sender, "features-header",
                    "module", module.getName());
            for (Map.Entry<String, Boolean> feature : features.entrySet()) {
                messages.send(sender, "features-row",
                        "feature", feature.getKey(),
                        "state", feature.getValue().booleanValue()
                                ? "&aon" : "&coff");
            }
            return true;
        }
        String feature = args[1].toLowerCase(Locale.ROOT);
        if (!features.containsKey(feature) || args.length < 3
                || !(args[2].equalsIgnoreCase("on")
                        || args[2].equalsIgnoreCase("off"))) {
            messages.send(sender, "features-usage");
            return true;
        }
        boolean on = args[2].equalsIgnoreCase("on");
        String outcome = plugin.presets().setFeature(
                module.getName(), feature, on);
        if (outcome.equals("ok")) {
            messages.send(sender, "features-set", "module",
                    module.getName(), "feature", feature,
                    "state", on ? "&aon" : "&coff");
        } else {
            String reason = outcome.equals("label-failed")
                    ? "toggle saved and reloaded, profile label failed"
                    : outcome.equals("reload-failed")
                            ? "saved, reload failed - run /lotus reload"
                            : outcome;
            messages.send(sender, "features-failed", "module",
                    module.getName(), "feature", feature,
                    "reason", reason);
        }
        return true;
    }

    /** /lotus item give|list (admin): custom-items.yml content. */
    private boolean item(CommandSender sender, String[] args) {
        if (!isAdminSender(sender)
                || !adminGranular(sender, "item")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length >= 1 && args[0].equalsIgnoreCase("list")) {
            messages.send(sender, "item-list",
                    "items", plugin.customItems().ids().isEmpty() ? "-"
                            : join(plugin.customItems().ids(), ", "));
            return true;
        }
        if (args.length < 2 || !args[0].equalsIgnoreCase("give")) {
            messages.send(sender, "item-usage");
            return true;
        }
        Player target = args.length >= 3
                ? Bukkit.getPlayerExact(args[2])
                : sender instanceof Player ? (Player) sender : null;
        if (target == null) {
            messages.send(sender, "item-no-player");
            return true;
        }
        int amount = 1;
        if (args.length >= 4) {
            try {
                amount = Math.max(1, Math.min(64,
                        Integer.parseInt(args[3])));
            } catch (NumberFormatException e) {
                messages.send(sender, "item-usage");
                return true;
            }
        }
        org.bukkit.inventory.ItemStack stack =
                plugin.customItems().build(args[1], amount);
        if (stack == null) {
            messages.send(sender, "item-unknown", "item", args[1]);
            return true;
        }
        java.util.HashMap<Integer, org.bukkit.inventory.ItemStack> leftover =
                target.getInventory().addItem(stack);
        for (org.bukkit.inventory.ItemStack rest : leftover.values()) {
            target.getWorld().dropItemNaturally(target.getLocation(), rest);
        }
        messages.send(sender, "item-given", "item", args[1],
                "amount", Integer.toString(amount),
                "player", target.getName());
        return true;
    }

    private boolean reload(CommandSender sender) {
        if (!sender.hasPermission(plugin.coreConfig().permissionAdmin)
                || !adminGranular(sender, "reload")) {
            messages.send(sender, "no-permission");
            return true;
        }
        LotusCorePlugin.ReloadResult result =
                plugin.reloadAllLotusChecked();
        if (result.ok()) {
            messages.send(sender, "reloaded",
                    "modules", Integer.toString(result.modulesReloaded));
        } else {
            List<String> failed = new ArrayList<String>();
            if (!result.coreReloaded) failed.add("LotusCore");
            failed.addAll(result.failedModules);
            messages.send(sender, "reload-partial",
                    "modules", Integer.toString(result.modulesReloaded),
                    "failed", join(failed, ", "));
        }
        return true;
    }

    private boolean disabled(CommandSender sender) {
        messages.send(sender, "feature-disabled");
        return true;
    }

    private boolean canSeeOthers(CommandSender sender, String othersNode) {
        CoreConfig config = plugin.coreConfig();
        return sender.hasPermission(othersNode)
                || sender.hasPermission(config.permissionAdmin);
    }

    // ---- player subcommands ----

    private boolean menu(CommandSender sender) {
        CoreConfig config = plugin.coreConfig();
        if (!config.featureMenu) {
            return disabled(sender);
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "player-only");
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission(config.permissionUse)
                || !player.hasPermission("lotus.menu")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (config.menuWorldBlacklist.contains(
                player.getWorld().getName().toLowerCase(Locale.ROOT))) {
            messages.send(sender, "menu-world-blocked",
                    "world", player.getWorld().getName());
            return true;
        }
        menuGui.open(player);
        return true;
    }

    private boolean balance(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        if (!config.featureBalance) {
            return disabled(sender);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        if (args.length >= 1) {
            if (!canSeeOthers(sender, config.permissionBalanceOthers)) {
                messages.send(sender, "no-permission");
                return true;
            }
            PlayerData target = api.players().getByName(args[0]);
            if (target == null) {
                messages.send(sender, "unknown-player", "player", args[0]);
                return true;
            }
            messages.send(sender, "balance-other",
                    "player", target.getName(),
                    "amount", CoinMath.format(
                            api.economy().getBalance(target.getUuid())),
                    "currency", api.currencyName());
            return true;
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "balance-console-usage");
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission(config.permissionUse)
                || !player.hasPermission("lotus.balance")) {
            messages.send(sender, "no-permission");
            return true;
        }
        messages.send(sender, "balance",
                "amount", CoinMath.format(
                        api.economy().getBalance(player.getUniqueId())),
                "currency", api.currencyName());
        return true;
    }

    private boolean pay(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        if (!config.featurePay) {
            return disabled(sender);
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "player-only");
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission(config.permissionUse)
                || !player.hasPermission("lotus.pay")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 2) {
            messages.send(sender, "pay-usage");
            return true;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        PlayerData target = api.players().getByName(args[0]);
        if (target == null) {
            messages.send(sender, "unknown-player", "player", args[0]);
            return true;
        }
        if (target.getUuid().equals(player.getUniqueId())) {
            messages.send(sender, "pay-self");
            return true;
        }
        long amount = CoinMath.parseAmount(args[1]);
        if (amount < 0L) {
            messages.send(sender, "invalid-amount", "input", args[1]);
            return true;
        }
        if (amount < config.payMinAmount) {
            messages.send(sender, "pay-too-small",
                    "min", CoinMath.format(config.payMinAmount),
                    "currency", api.currencyName());
            return true;
        }
        if (config.payMaxAmount > 0L && amount > config.payMaxAmount) {
            messages.send(sender, "pay-too-large",
                    "max", CoinMath.format(config.payMaxAmount),
                    "currency", api.currencyName());
            return true;
        }
        if (config.payCooldownSeconds > 0
                && !player.hasPermission(config.permissionAdmin)) {
            Long last = lastPay.get(player.getUniqueId());
            long now = System.currentTimeMillis();
            long waitMs = last == null ? 0L
                    : last.longValue() + config.payCooldownSeconds * 1000L - now;
            if (waitMs > 0L) {
                messages.send(sender, "pay-cooldown",
                        "seconds", Long.toString((waitMs + 999L) / 1000L));
                return true;
            }
        }
        long tax = CoinMath.taxFor(amount, config.payTaxBasisPoints);
        CoinMath.Result result = api.economy().transfer(
                player.getUniqueId(), target.getUuid(), amount, tax,
                "pay:" + target.getName());
        if (result == CoinMath.Result.INSUFFICIENT) {
            messages.send(sender, "insufficient",
                    "amount", CoinMath.format(amount),
                    "currency", api.currencyName(),
                    "balance", CoinMath.format(
                            api.economy().getBalance(player.getUniqueId())));
            return true;
        }
        if (result == CoinMath.Result.CANCELLED) {
            messages.send(sender, "pay-cancelled");
            return true;
        }
        if (result != CoinMath.Result.OK) {
            messages.send(sender, "pay-failed");
            return true;
        }
        lastPay.put(player.getUniqueId(), System.currentTimeMillis());
        long received = amount - tax;
        // ONE aggregated sender line: pay-tax is the combined
        // sent+tax+received form, never a second message.
        messages.send(sender, tax > 0L ? "pay-tax" : "pay-sent",
                "amount", CoinMath.format(amount),
                "received", CoinMath.format(received),
                "tax", CoinMath.format(tax),
                "currency", api.currencyName(),
                "player", target.getName());
        play(player, config.soundPaySent, config);
        Player onlineTarget = Bukkit.getPlayer(target.getUuid());
        if (onlineTarget != null) {
            messages.send(onlineTarget, "pay-received",
                    "amount", CoinMath.format(received),
                    "sent", CoinMath.format(amount),
                    "tax", CoinMath.format(tax),
                    "currency", api.currencyName(),
                    "player", player.getName());
            play(onlineTarget, config.soundPayReceived, config);
        }
        return true;
    }

    // ---- admin subcommands ----

    /**
     * /lotus eco give|take|set <player> <amount>, reset <player>
     * (reset = back to economy.starting-balance). Admin only.
     */
    private boolean eco(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        if (!sender.hasPermission(config.permissionAdmin)
                || !adminGranular(sender, "eco")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 2) {
            messages.send(sender, "eco-usage");
            return true;
        }
        String action = args[0].toLowerCase(Locale.ROOT);
        boolean reset = action.equals("reset");
        if (!reset && !action.equals("give") && !action.equals("take")
                && !action.equals("set")) {
            messages.send(sender, "eco-usage");
            return true;
        }
        if (!reset && args.length < 3) {
            messages.send(sender, "eco-usage");
            return true;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        PlayerData target = api.players().getByName(args[1]);
        if (target == null) {
            messages.send(sender, "unknown-player", "player", args[1]);
            return true;
        }
        long amount;
        if (reset) {
            amount = config.scaledStartingBalance();
        } else {
            amount = CoinMath.parseAmount(args[2]);
            if (amount < 0L && !(action.equals("set") && "0".equals(args[2]))) {
                messages.send(sender, "invalid-amount", "input", args[2]);
                return true;
            }
            if (amount < 0L) {
                amount = 0L;
            }
        }
        UUID uuid = target.getUuid();
        long balanceBefore = api.economy().getBalance(uuid);
        long maxBalance = api.economy().getMaxBalance();
        CoinMath.Result result;
        if (action.equals("give")) {
            result = api.economy().addCoins(uuid, amount, "admin-give");
        } else if (action.equals("take")) {
            result = api.economy().removeCoins(uuid, amount, "admin-take");
        } else {
            result = api.economy().setCoins(uuid, amount,
                    reset ? "admin-reset" : "admin-set");
        }
        if (result != CoinMath.Result.OK) {
            if (result == CoinMath.Result.OVER_MAX
                    && action.equals("give")) {
                // One line: clamped carries asked/applied/bal/max.
                messages.send(sender, "eco-clamped",
                        "player", target.getName(),
                        "requested", CoinMath.format(amount),
                        "added", "0",
                        "amount", CoinMath.format(
                                api.economy().getBalance(uuid)),
                        "max", CoinMath.format(maxBalance),
                        "currency", api.currencyName());
            } else {
                messages.send(sender, "eco-failed",
                        "reason", result.name());
            }
            return true;
        }
        // One summary line: clamped (exact numbers, incl. balance)
        // OR eco-done, never both repeating the balance.
        long balanceAfter = api.economy().getBalance(uuid);
        // take is never cap-clamped; only give/set/reset can clamp.
        boolean clamped = maxBalance > 0L && (action.equals("give")
                ? balanceAfter - balanceBefore < amount
                : !action.equals("take") && amount > maxBalance);
        if (clamped) {
            messages.send(sender, "eco-clamped",
                    "player", target.getName(),
                    "requested", CoinMath.format(amount),
                    "added", CoinMath.format(action.equals("give")
                            ? balanceAfter - balanceBefore : balanceAfter),
                    "amount", CoinMath.format(balanceAfter),
                    "max", CoinMath.format(maxBalance),
                    "currency", api.currencyName());
            return true;
        }
        messages.send(sender, "eco-done",
                "player", target.getName(),
                "amount", CoinMath.format(api.economy().getBalance(uuid)),
                "currency", api.currencyName());
        return true;
    }

    /** /lotus player <name> [info] (admin): coins/level/difficulty. */
    private boolean playerInfo(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        if (!sender.hasPermission(config.permissionAdmin)
                || !adminGranular(sender, "player")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 1
                || (args.length >= 2 && !args[1].equalsIgnoreCase("info"))) {
            messages.send(sender, "player-usage");
            return true;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        PlayerData target = api.players().getByName(args[0]);
        if (target == null) {
            messages.send(sender, "unknown-player", "player", args[0]);
            return true;
        }
        LevelCurve curve = api.level().getCurve();
        messages.send(sender, "player-info",
                "player", target.getName(),
                "amount", CoinMath.format(
                        api.economy().getBalance(target.getUuid())),
                "currency", api.currencyName(),
                "level", Integer.toString(
                        api.level().getLevel(target.getUuid())),
                "max", Integer.toString(curve.getMaxLevel()),
                "xp", CoinMath.format(target.getLevelXp()),
                "discount", Text.trimDecimal(
                        api.level().getDiscountPercent(target.getUuid())),
                "difficulty", currentDifficulty(config).preset,
                "online", Bukkit.getPlayer(target.getUuid()) != null
                        ? "yes" : "no");
        return true;
    }

    /**
     * /lotus difficulty [preset] (admin). No argument shows the
     * effective current multipliers plus the preset table. An argument
     * line-edits difficulty.preset in config.yml (comments survive -
     * Bukkit saveConfig() would strip them all), with a backup and
     * an atomic rename, then reloads every Lotus module live. A
     * corrupt config.yml is backed up and refused, and a failed
     * reload is reported instead of claiming the new preset is live.
     */
    private boolean difficulty(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        // View is player-facing (mod); setting needs admin.
        if (args.length > 0
                && (!sender.hasPermission(config.permissionAdmin)
                    || !adminGranular(sender, "difficulty"))) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            Difficulty current = currentDifficulty(config);
            messages.send(sender, "difficulty-header", "preset", current.preset);
            if (current.preset.equals("custom")) {
                sendDifficultyRow(sender, current, true);
            }
            for (String name : PRESET_NAMES) {
                sendDifficultyRow(sender,
                        name.equals(current.preset) ? current
                                : Difficulty.preset(name),
                        name.equals(current.preset));
            }
            messages.send(sender, "difficulty-note");
            messages.send(sender, "difficulty-usage");
            return true;
        }
        if (args.length > 1) {
            messages.send(sender, "difficulty-usage");
            return true;
        }
        String name = Difficulty.normalize(args[0]);
        if (name == null || (!name.equals("custom")
                && Difficulty.preset(name) == null)) {
            messages.send(sender, "difficulty-invalid", "input", args[0]);
            return true;
        }
        java.io.File file = new java.io.File(
                plugin.getDataFolder(), "config.yml");
        if (YamlGuard.backupIfCorrupt(file, plugin.getLogger()) != null) {
            messages.send(sender, "difficulty-failed",
                    "preset", name,
                    "reason", "config.yml is corrupt YAML (backed up, "
                            + "left untouched) - fix it first");
            return true;
        }
        List<String> lines = readLines(file);
        // Hand-tuning difficulty marks the profile custom, same
        // as a feature flip (mod cycleDifficulty). Best-effort:
        // a config without profile.current still sets difficulty.
        if (lines != null) {
            ConfigEditor.set(lines, "profile.current", "custom");
        }
        if (lines == null
                || !ConfigEditor.set(lines, "difficulty.preset", name)) {
            messages.send(sender, "difficulty-failed",
                    "preset", name,
                    "reason", "could not edit difficulty.preset in "
                            + "config.yml (section/inline value?)");
            return true;
        }
        try {
            YamlGuard.loadStrict(joinLines(lines));
            ConfigBackup.writeLinesAtomically(file, lines,
                    plugin.getLogger());
        } catch (Exception e) {
            messages.send(sender, "difficulty-failed",
                    "preset", name,
                    "reason", "save failed: " + e.getMessage());
            return true;
        }
        LotusCorePlugin.ReloadResult reload =
                plugin.reloadAllLotusChecked();
        Difficulty effective = plugin.coreConfig().difficulty;
        if (!reload.coreReloaded || !effective.preset.equals(name)) {
            messages.send(sender, "difficulty-failed",
                    "preset", name,
                    "reason", "saved, but reload kept "
                            + effective.preset
                            + " live - check the console, fix, "
                            + "then /lotus reload");
            return true;
        }
        int modules = reload.modulesReloaded;
        messages.send(sender, "difficulty-set",
                "preset", effective.preset,
                "skill_xp", Difficulty.format(effective.skillXp),
                "level_xp", Difficulty.format(effective.levelXp),
                "coins", Difficulty.format(effective.coins),
                "shop_price", Difficulty.format(effective.shopPrice),
                "claim_cost", Difficulty.format(effective.claimCost),
                "modules", Integer.toString(modules));
        if (!reload.failedModules.isEmpty()) {
            messages.send(sender, "reload-partial",
                    "modules", Integer.toString(modules),
                    "failed", join(reload.failedModules, ", "));
        }
        return true;
    }

    private static final String[] PRESET_NAMES =
            {"super-easy", "easy", "normal", "hard"};

    /** Live effective difficulty; config snapshot if the API is down. */
    static Difficulty currentDifficulty(CoreConfig config) {
        LotusCoreApi api = LotusCoreApi.get();
        return api != null ? api.difficulty() : config.difficulty;
    }

    private void sendDifficultyRow(CommandSender sender, Difficulty row,
                                   boolean current) {
        messages.send(sender, "difficulty-row",
                "preset", row.preset,
                "skill_xp", Difficulty.format(row.skillXp),
                "level_xp", Difficulty.format(row.levelXp),
                "coins", Difficulty.format(row.coins),
                "shop_price", Difficulty.format(row.shopPrice),
                "claim_cost", Difficulty.format(row.claimCost),
                "current", current ? " &a(current)" : "");
    }

    // ---- level (player view + admin set/add) ----

    private boolean level(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        if (args.length >= 1 && (args[0].equalsIgnoreCase("set")
                || args[0].equalsIgnoreCase("add"))) {
            return levelAdmin(sender, args, config);
        }
        // /lotus level admin add|set|reset ... (mod grammar:
        // add = exact Level XP, set = level, reset = level 1).
        if (args.length >= 1 && args[0].equalsIgnoreCase("admin")) {
            return levelAdminGrammar(sender,
                    Arrays.copyOfRange(args, 1, args.length), config);
        }
        if (!config.featureLevel) {
            return disabled(sender);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        boolean info = args.length >= 1 && args[0].equalsIgnoreCase("info");
        if (!info && sender instanceof Player
                && (args.length == 0
                        || ((Player) sender).getName().equalsIgnoreCase(args[0]))) {
            Player player = (Player) sender;
            if (!player.hasPermission(config.permissionUse)
                    || !player.hasPermission("lotus.level")) {
                messages.send(sender, "no-permission");
                return true;
            }
            levelGui.open(player);
            return true;
        }
        if (info) {
            args = Arrays.copyOfRange(args, 1, args.length);
        }
        PlayerData target = null;
        if (args.length >= 1) {
            boolean self = sender instanceof Player
                    && ((Player) sender).getName().equalsIgnoreCase(args[0]);
            if (!self && !canSeeOthers(sender, config.permissionLevelOthers)) {
                messages.send(sender, "no-permission");
                return true;
            }
            if (self && (!sender.hasPermission(config.permissionUse)
                    || !sender.hasPermission("lotus.level"))) {
                messages.send(sender, "no-permission");
                return true;
            }
            target = api.players().getByName(args[0]);
            if (target == null) {
                messages.send(sender, "unknown-player", "player", args[0]);
                return true;
            }
        } else if (sender instanceof Player) {
            Player player = (Player) sender;
            if (!player.hasPermission(config.permissionUse)
                    || !player.hasPermission("lotus.level")) {
                messages.send(sender, "no-permission");
                return true;
            }
            target = api.players().get(player.getUniqueId());
        }
        if (target == null) {
            messages.send(sender, "level-console-usage");
            return true;
        }
        LevelCurve curve = api.level().getCurve();
        long xp = target.getLevelXp();
        int level = curve.levelForXp(xp);
        String discount = Text.trimDecimal(
                api.level().getDiscountPercent(target.getUuid()));
        if (level >= curve.getMaxLevel()) {
            messages.send(sender, "level-max",
                    "player", target.getName(),
                    "level", Integer.toString(level),
                    "max", Integer.toString(curve.getMaxLevel()),
                    "discount", discount);
            return true;
        }
        long into = curve.xpIntoLevel(xp);
        long needed = curve.xpNeededForLevel(level + 1);
        double fraction = needed <= 0L ? 1.0 : (double) into / (double) needed;
        messages.send(sender, "level-info",
                "player", target.getName(),
                "level", Integer.toString(level),
                "max", Integer.toString(curve.getMaxLevel()),
                "bar", Text.progressBar(fraction, config.progressBarWidth,
                        config.progressBarFilled, config.progressBarEmpty),
                "into", CoinMath.format(into),
                "needed", CoinMath.format(needed),
                "percent", Long.toString(Math.round(fraction * 100.0)),
                "next", Integer.toString(level + 1),
                "prize", CoinMath.format(curve.scaledPrizeCoinsForLevel(level + 1, api.difficulty().coins)),
                "currency", api.currencyName(),
                "discount", discount,
                // Locked below the unlock level, never an ON/OFF
                // claim there (TelekinesisLine rule).
                "telekinesis", TelekinesisLine.unlocked(level,
                        api.level().getTelekinesisUnlockLevel())
                        ? messages.get("telekinesis-unlocked")
                        : messages.get("telekinesis-locked",
                                "level", Integer.toString(
                                        api.level().getTelekinesisUnlockLevel())));
        return true;
    }

    /**
     * /lotus level set <player> <level> - exact start of that level;
     * setting up pays every crossed prize like a natural grant
     * (claimed-guarded, never twice), celebration once.
     * /lotus level add <player> <levels> - normal XP path, prizes paid.
     * Both print the LevelSummary detail to the sender on a gain.
     * Admin only (lotus.admin); the plain /lotus level view stays
     * lotus.use and other players' levels need lotus.level.others.
     */
    private boolean levelAdminGrammar(CommandSender sender,
                                      String[] args,
                                      CoreConfig config) {
        if (!sender.hasPermission(config.permissionAdmin)
                || !adminGranular(sender, "level")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 2) {
            messages.send(sender, "level-admin-usage");
            return true;
        }
        String verb = args[0].toLowerCase(Locale.ROOT);
        if (verb.equals("set")) {
            return levelAdmin(sender,
                    new String[]{"set", args[1],
                            args.length >= 3 ? args[2] : ""}, config);
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) return disabled(sender);
        PlayerData target = api.players().getByName(args[1]);
        if (target == null) {
            messages.send(sender, "unknown-player", "player", args[1]);
            return true;
        }
        if (verb.equals("reset")) {
            // Level 1; claimed mark kept, prizes never pay twice.
            io.github.ik4w4.lotus.core.level.LevelService.LevelUpResult
                    result = api.level().setLevel(target.getUuid(), 1);
            messages.send(sender, "level-set-done",
                    "player", target.getName(),
                    "old", Integer.toString(result.oldLevel),
                    "level", Integer.toString(result.newLevel),
                    "prize", CoinMath.format(result.prizeCoins),
                    "currency", api.currencyName());
            return true;
        }
        if (verb.equals("add") && args.length >= 3) {
            long xp;
            try {
                xp = Long.parseLong(args[2].trim());
            } catch (NumberFormatException e) {
                messages.send(sender, "level-admin-usage");
                return true;
            }
            if (xp < 1L) {
                messages.send(sender, "level-admin-usage");
                return true;
            }
            io.github.ik4w4.lotus.core.level.LevelService.LevelUpResult
                    result = api.level().addLevelXp(
                            target.getUuid(), xp, "admin-level-xp");
            messages.send(sender, "level-add-done",
                    "player", target.getName(),
                    "old", Integer.toString(result.oldLevel),
                    "level", Integer.toString(result.newLevel),
                    "prize", CoinMath.format(result.prizeCoins),
                    "currency", api.currencyName());
            sendLevelSummary(sender, api, result);
            return true;
        }
        messages.send(sender, "level-admin-usage");
        return true;
    }

    private boolean levelAdmin(CommandSender sender, String[] args,
                               CoreConfig config) {
        if (!sender.hasPermission(config.permissionAdmin)
                || !adminGranular(sender, "level")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length < 3) {
            messages.send(sender, "level-admin-usage");
            return true;
        }
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return disabled(sender);
        }
        PlayerData target = api.players().getByName(args[1]);
        if (target == null) {
            messages.send(sender, "unknown-player", "player", args[1]);
            return true;
        }
        int max = api.level().getCurve().getMaxLevel();
        int number;
        try {
            number = Integer.parseInt(args[2].trim());
        } catch (NumberFormatException e) {
            messages.send(sender, "level-invalid",
                    "input", args[2], "max", Integer.toString(max));
            return true;
        }
        if (args[0].equalsIgnoreCase("set")) {
            if (number < 1 || number > max) {
                messages.send(sender, "level-invalid",
                        "input", args[2], "max", Integer.toString(max));
                return true;
            }
            LevelService.LevelUpResult result =
                    api.level().setLevel(target.getUuid(), number);
            messages.send(sender, "level-set-done",
                    "player", target.getName(),
                    "old", Integer.toString(result.oldLevel),
                    "level", Integer.toString(result.newLevel),
                    "prize", CoinMath.format(result.prizeCoins),
                    "currency", api.currencyName());
            sendLevelSummary(sender, api, result);
            return true;
        }
        if (number < 1) {
            messages.send(sender, "level-invalid",
                    "input", args[2], "max", Integer.toString(max));
            return true;
        }
        LevelService.LevelUpResult result = api.level().addLevels(
                target.getUuid(), number, "admin-level-add");
        if (!result.leveledUp()) {
            messages.send(sender, "level-add-max",
                    "player", target.getName(),
                    "level", Integer.toString(result.newLevel));
            return true;
        }
        messages.send(sender, "level-add-done",
                "player", target.getName(),
                "old", Integer.toString(result.oldLevel),
                "level", Integer.toString(result.newLevel),
                "prize", CoinMath.format(result.prizeCoins),
                "currency", api.currencyName());
        sendLevelSummary(sender, api, result);
        return true;
    }

    /** Summary detail to the admin sender (header is in the done line). */
    private void sendLevelSummary(CommandSender sender, LotusCoreApi api,
                                  LevelService.LevelUpResult result) {
        if (!result.leveledUp()) {
            return;
        }
        for (String line : LevelSummary.render(messages, result,
                api.currencyName(), api.level().getCurve(), false)) {
            sender.sendMessage(line);
        }
    }

    private List<String> levelComplete(CommandSender sender, String[] args) {
        CoreConfig config = plugin.coreConfig();
        boolean admin = sender.hasPermission(config.permissionAdmin);
        if (args.length <= 1) {
            List<String> out = new ArrayList<String>();
            out.add("info");
            if (admin) {
                out.add("set");
                out.add("add");
                out.add("admin");
            }
            if (canSeeOthers(sender, config.permissionLevelOthers)) {
                out.addAll(onlinePlayerNames());
            }
            return out;
        }
        if (args.length == 2 && admin
                && args[0].equalsIgnoreCase("admin")) {
            return Arrays.asList("add", "set", "reset");
        }
        if (args.length == 3 && admin
                && args[0].equalsIgnoreCase("admin")) {
            return onlinePlayerNames();
        }
        if (args.length == 2 && admin
                && (args[0].equalsIgnoreCase("set")
                        || args[0].equalsIgnoreCase("add"))) {
            return onlinePlayerNames();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("info")
                && canSeeOthers(sender, config.permissionLevelOthers)) {
            return onlinePlayerNames();
        }
        return noCandidates();
    }

    // ---- tab completion ----

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        List<String> candidates;
        if (name.equals("lotus")) {
            candidates = lotusComplete(sender, args);
        } else if (!plugin.coreConfig().shortAliases) {
            candidates = noCandidates();
        } else if (name.equals("pay")) {
            candidates = args.length <= 1
                    ? onlinePlayerNames() : noCandidates();
        } else if (name.equals("menu")) {
            // /menu takes no arguments; without a completer Bukkit
            // would complete player names here.
            candidates = noCandidates();
        } else if (name.equals("balance")) {
            candidates = args.length <= 1 && canSeeOthers(sender,
                    plugin.coreConfig().permissionBalanceOthers)
                    ? onlinePlayerNames() : noCandidates();
        } else if (name.equals("level")) {
            candidates = levelComplete(sender, args);
        } else {
            candidates = noCandidates();
        }
        String prefix = args.length == 0 ? ""
                : args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> filtered = new ArrayList<String>();
        for (String option : candidates) {
            if (option != null
                    && option.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                filtered.add(option);
            }
        }
        return filtered;
    }

    private List<String> lotusComplete(CommandSender sender, String[] args) {
        LotusCoreApi api = LotusCoreApi.get();
        if (api == null) {
            return noCandidates();
        }
        SubcommandRouter router = api.router();
        if (args.length <= 1) {
            return router.completableNames(sender::hasPermission,
                    isAdminSender(sender));
        }
        SubcommandRouter.Entry entry = router.lookup(args[0]);
        if (entry == null || !entry.visibleInHelp(sender::hasPermission,
                isAdminSender(sender))) {
            return noCandidates();
        }
        List<String> out = entry.handler.complete(sender,
                Arrays.copyOfRange(args, 1, args.length));
        return out == null ? noCandidates() : out;
    }

    private static List<String> noCandidates() {
        return new ArrayList<String>();
    }

    private static List<String> onlinePlayerNames() {
        List<String> out = new ArrayList<String>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            out.add(player.getName());
        }
        return out;
    }

    private static String join(List<String> parts, String separator) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (out.length() > 0) {
                out.append(separator);
            }
            out.append(part);
        }
        return out.toString();
    }

    private static void play(Player player, Sound sound, CoreConfig config) {
        if (sound != null) {
            player.playSound(player.getLocation(), sound,
                    config.soundVolume, config.soundPitch);
        }
    }
}
