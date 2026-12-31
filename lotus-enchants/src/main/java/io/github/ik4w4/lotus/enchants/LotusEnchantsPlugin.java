package io.github.ik4w4.lotus.enchants;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.util.Messages;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * LotusEnchants: 28 SkyBlock-style custom enchants (normal I-V,
 * ultimate I-III, one ultimate per item) bought with Coins + XP levels for the item in
 * hand, stored in item PDC, applied by GUI or anvil book, stripped
 * by grindstone. Needs LotusCore. Removed enchants (Telekinesis,
 * Magnet, Bank) are migrated off items on join with a full Coin
 * refund (EnchantMigrationListener). No telemetry, no database,
 * no auto-download.
 *
 * Public contract for Core: placeholderValue(UUID, String) for the
 * PlaceholderAPI expansion, reloadLotus() for live config/messages
 * reload, events in io.github.ik4w4.lotus.enchants.api.event,
 * EnchantsService.featherFallingPercent(Player) for the fall cap.
 */
public final class LotusEnchantsPlugin extends JavaPlugin
        implements CommandExecutor, TabCompleter {
    private EnchantsService service;
    private EnchantsGui gui;
    private EnchantsListeners listeners;
    private BukkitTask armorTask;
    private BukkitTask depthTask;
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
            getLogger().severe("LotusCore not enabled; disabling LotusEnchants.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        EnchantsConfig cfg = new EnchantsConfig(getConfig(), getLogger());
        EnchantsMessages msg = EnchantsMessages.load(this);
        EnchantItems items = new EnchantItems(this);
        service = new EnchantsService(this, items, cfg, msg);
        gui = new EnchantsGui(this, service);
        listeners = new EnchantsListeners(this, service);
        getServer().getPluginManager().registerEvents(listeners, this);
        getServer().getPluginManager().registerEvents(gui, this);
        EnchantMigrationListener migration =
                new EnchantMigrationListener(this, service);
        getServer().getPluginManager().registerEvents(migration, this);
        migration.migrateOnline();
        try {
            getServer().getPluginManager().registerEvents(
                    new EnchantGrindstoneListener(service), this);
        } catch (NoClassDefFoundError e) {
            getLogger().warning("PrepareGrindstoneEvent unavailable "
                    + "(Spigot classic?): grindstone will not strip "
                    + "Lotus enchants on this server.");
        }
        PluginCommand pc = getCommand("enchants");
        if (pc != null) { pc.setExecutor(this); pc.setTabCompleter(this); }
        registerWithCore();
        scheduleTasks();
        int enabledCount = 0;
        for (EnchantDef def : EnchantDef.values()) {
            if (cfg.isEnabled(def)) enabledCount++;
        }
        getLogger().info("LotusEnchants enabled. Enchants " + enabledCount
                + "/" + EnchantDef.values().length
                + ", fall reduction cap " + cfg.fallReductionCapPercent
                + "%, config warnings " + cfg.warningCount()
                + ", message keys " + msg.keyCount() + ".");
    }

    private void registerWithCore() {
        LotusRouter.registerModule(getLogger(), "LotusEnchants",
                getDescription().getVersion());
        routerRegistered = LotusRouter.registerSubcommand(getLogger(),
                "enchants", "lotus.enchants.use",
                "/lotus enchants [list|admin]",
                new LotusRouter.Handler() {
            public boolean execute(CommandSender sender, String[] args) {
                return dispatch(sender, args);
            }
            public List<String> complete(CommandSender sender, String[] args) {
                return LotusEnchantsPlugin.this.complete(sender, args);
            }
        });
        if (!routerRegistered) {
            getLogger().info("LotusCore router API not found; "
                    + "/lotus enchants unavailable, /enchants active.");
        }
    }

    private boolean shortAliasesOn() {
        return routerRegistered ? service.config().shortAliases : true;
    }

    @Override
    public void onDisable() {
        LotusRouter.unregisterSubcommand("enchants");
        cancelTasks();
        if (gui != null) gui.closeAll();
        if (listeners != null) {
            listeners.clearGrowth();
            listeners.clearCaches();
        }
        getLogger().info("LotusEnchants disabled.");
    }

    public EnchantsService service() { return service; }

    /** Placeholder value for Core's PlaceholderAPI expansion. */
    public String placeholderValue(UUID uuid, String key) {
        return service == null ? null : service.placeholderValue(uuid, key);
    }

    /**
     * Live reload: config.yml + messages.yml re-read, validated
     * snapshot swapped in, tasks rescheduled, open GUIs closed.
     * Items keep their enchants (PDC); a failed reload keeps the
     * old snapshot. Safe to call off-thread: defers to main.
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
            EnchantsConfig cfg = new EnchantsConfig(getConfig(), getLogger());
            EnchantsMessages msg = EnchantsMessages.load(this);
            service.applyReload(cfg, msg);
            if (gui != null) gui.closeAll();
            if (listeners != null) listeners.clearCaches();
            scheduleTasks();
            getLogger().info("LotusEnchants reloaded. Config warnings "
                    + cfg.warningCount() + ", message keys "
                    + msg.keyCount() + ".");
        } catch (Exception e) {
            getLogger().severe("LotusEnchants reload failed, keeping "
                    + "previous config: " + e);
        }
    }

    private void scheduleTasks() {
        cancelTasks();
        EnchantsConfig cfg = service.config();
        if (cfg.featEffects) {
            armorTask = getServer().getScheduler().runTaskTimer(this,
                    new Runnable() {
                        public void run() { listeners.armorTick(); }
                    }, cfg.armorIntervalTicks, cfg.armorIntervalTicks);
            // Depth Strider+ smooth swim push: every tick from the
            // armor tick's tier cache (same factor/second, no
            // +6..30% once-a-second burst). No-op when nobody
            // wears the boots.
            depthTask = getServer().getScheduler().runTaskTimer(this,
                    new Runnable() {
                        public void run() { listeners.depthTick(); }
                    }, cfg.armorIntervalTicks + 1L, 1L);
        } else if (listeners != null) {
            // No tick will run to decay it: Growth must not
            // outlive the effects feature toggle.
            listeners.clearGrowth();
        }
    }

    private void cancelTasks() {
        if (armorTask != null) { armorTask.cancel(); armorTask = null; }
        if (depthTask != null) { depthTask.cancel(); depthTask = null; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        if (!shortAliasesOn()) {
            sender.sendMessage(service.messages().get("alias-disabled",
                    "command", "enchants"));
            return true;
        }
        return dispatch(sender, args);
    }

    boolean dispatch(CommandSender sender, String[] args) {
        EnchantsMessages msg = service.messages();
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            return dispatchAdmin(sender,
                    Arrays.copyOfRange(args, 1, args.length));
        }
        // /lotus enchants book <player> <enchant> <tier> (mod):
        // same admin give path.
        if (args.length > 0 && args[0].equalsIgnoreCase("book")) {
            String[] give = new String[args.length];
            give[0] = "give";
            System.arraycopy(args, 1, give, 1, args.length - 1);
            return dispatchAdmin(sender, give);
        }
        String granular = args.length > 0
                && args[0].equalsIgnoreCase("list")
                ? "lotus.enchants.list" : "lotus.enchants.enchants";
        if (!sender.hasPermission("lotus.enchants.use")
                || !sender.hasPermission(granular)) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("list")) {
            return list(sender);
        }
        if (args.length > 0) {
            sender.sendMessage(msg.get("admin-help"));
            return true;
        }
        if (!(sender instanceof Player)) {
            sender.sendMessage(msg.get("player-only"));
            return true;
        }
        gui.open((Player) sender);
        return true;
    }

    private boolean list(CommandSender sender) {
        EnchantsConfig cfg = service.config();
        EnchantsMessages msg = service.messages();
        if (!cfg.featList) {
            sender.sendMessage(msg.get("feature-disabled"));
            return true;
        }
        sender.sendMessage(msg.get("list-header",
                "count", EnchantDef.values().length));
        // Two enchants per chat line; the header carries the
        // hold-gear hint, so no footer line repeats it.
        String pending = null;
        for (EnchantDef def : EnchantDef.values()) {
            String line = msg.get("list-line",
                    "color", def.rarity.color, "enchant", def.display,
                    "roman", EnchantMath.roman(def.maxTier),
                    "applies", def.applies.display,
                    "rarity", def.rarity.display);
            if (!cfg.isEnabled(def)) {
                line += " " + msg.get("state-off");
            }
            if (pending == null) {
                pending = line;
            } else {
                sender.sendMessage(pending
                        + msg.get("list-separator") + line);
                pending = null;
            }
        }
        if (pending != null) sender.sendMessage(pending);
        return true;
    }

    private boolean dispatchAdmin(CommandSender sender, String[] args) {
        EnchantsMessages msg = service.messages();
        if (!sender.hasPermission("lotus.enchants.admin")) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(msg.get("admin-help"));
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (Arrays.asList("toggle", "give", "reload").contains(sub)
                && !sender.hasPermission(
                        "lotus.enchants.admin." + sub)) {
            sender.sendMessage(msg.get("no-permission"));
            return true;
        }
        if (sub.equals("reload")) {
            reloadLotus();
            sender.sendMessage(msg.get("admin-reloaded"));
            return true;
        }
        if (sub.equals("toggle")) {
            if (args.length < 2) {
                sender.sendMessage(msg.get("admin-help"));
                return true;
            }
            EnchantDef def = EnchantDef.byId(joinFrom(args, 1,
                    args.length > 2 && isOnOff(args[args.length - 1])
                            ? args.length - 1 : args.length));
            if (def == null) {
                sender.sendMessage(msg.get("admin-unknown-enchant",
                        "enchant", args[1]));
                return true;
            }
            boolean on;
            if (args.length > 2 && isOnOff(args[args.length - 1])) {
                on = isOn(args[args.length - 1]);
            } else {
                on = !service.config().isEnabled(def);
            }
            getConfig().set("enchants." + def.id + ".enabled", on);
            saveConfig();
            reloadLotus();
            sender.sendMessage(msg.get("admin-toggled",
                    "enchant", def.display,
                    "state", msg.get(on ? "state-on" : "state-off")));
            return true;
        }
        if (sub.equals("give")) {
            // give <player> <enchant...> <tier>
            if (args.length < 4) {
                sender.sendMessage(msg.get("admin-help"));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(msg.get("admin-unknown-player",
                        "player", args[1]));
                return true;
            }
            EnchantDef def = EnchantDef.byId(
                    joinFrom(args, 2, args.length - 1));
            if (def == null) {
                sender.sendMessage(msg.get("admin-unknown-enchant",
                        "enchant", args[2]));
                return true;
            }
            long tier = EnchantsValidate.parseBounded(
                    args[args.length - 1], 1, def.maxTier);
            if (tier < 0) {
                sender.sendMessage(msg.get("admin-bad-tier",
                        "tier", args[args.length - 1],
                        "max", def.maxTier, "enchant", def.display));
                return true;
            }
            ItemStack book = service.items().book(def, (int) tier, msg, service.config());
            Map<Integer, ItemStack> overflow =
                    target.getInventory().addItem(book);
            for (ItemStack left : overflow.values()) {
                target.getWorld().dropItemNaturally(
                        target.getLocation(), left);
            }
            sender.sendMessage(msg.get("admin-gave-book",
                    "enchant", def.display,
                    "roman", EnchantMath.roman((int) tier),
                    "player", target.getName()));
            target.sendMessage(msg.get("admin-received-book",
                    "enchant", def.display,
                    "roman", EnchantMath.roman((int) tier)));
            return true;
        }
        sender.sendMessage(msg.get("admin-help"));
        return true;
    }

    private static boolean isOnOff(String text) {
        return isOn(text) || text.equalsIgnoreCase("off");
    }

    private static boolean isOn(String text) {
        return text.equalsIgnoreCase("on") || text.equalsIgnoreCase("true");
    }

    private static String joinFrom(String[] args, int from, int to) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i < to && i < args.length; i++) {
            if (out.length() > 0) out.append(' ');
            out.append(args[i]);
        }
        return out.toString();
    }

    List<String> complete(CommandSender sender, String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length <= 1) {
            out.add("list");
            if (sender.hasPermission("lotus.enchants.admin")) {
                out.add("admin");
                out.add("book");
            }
            return out;
        }
        if (!args[0].equalsIgnoreCase("admin")
                || !sender.hasPermission("lotus.enchants.admin")) {
            return out;
        }
        if (args.length == 2) {
            out.addAll(Arrays.asList("toggle", "give", "reload"));
        } else if (args[1].equalsIgnoreCase("toggle") && args.length == 3) {
            for (EnchantDef def : EnchantDef.values()) out.add(def.id);
        } else if (args[1].equalsIgnoreCase("toggle") && args.length == 4) {
            out.addAll(Arrays.asList("on", "off"));
        } else if (args[1].equalsIgnoreCase("give") && args.length == 3) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (args[1].equalsIgnoreCase("give") && args.length == 4) {
            for (EnchantDef def : EnchantDef.values()) out.add(def.id);
        } else if (args[1].equalsIgnoreCase("give") && args.length == 5) {
            EnchantDef def = EnchantDef.byId(args[3]);
            int max = def == null ? 5 : def.maxTier;
            for (int t = 1; t <= max; t++) out.add(String.valueOf(t));
        }
        return out;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        List<String> candidates = complete(sender, args);
        String partial = args.length == 0 ? ""
                : args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<String>();
        for (String candidate : candidates) {
            if (candidate.toLowerCase(Locale.ROOT).startsWith(partial)) {
                out.add(candidate);
            }
        }
        Collections.sort(out);
        return out;
    }
}
