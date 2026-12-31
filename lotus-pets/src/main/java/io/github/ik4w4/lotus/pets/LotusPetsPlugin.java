package io.github.ik4w4.lotus.pets;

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
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * LotusPets: buy/call/dismiss pets, protection, respawn.
 * Split out of LotusShop; needs LotusCore only. First enable
 * migrates config/messages and owned/active pets from the old
 * LotusShop folder/shop.db when present. No telemetry.
 *
 * Public API: reloadLotus(), placeholderValue(uuid, key),
 * events in io.github.ik4w4.lotus.pets.api.event.
 */
public final class LotusPetsPlugin extends JavaPlugin
        implements CommandExecutor, TabCompleter {
    private PetStore store;
    private PetService service;
    private PetGui gui;
    private PetMessages messages;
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
            getLogger().severe("LotusCore not enabled; disabling LotusPets.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        try {
            store = new PetStore(new File(getDataFolder(), "pets.db"), getLogger());
            store.migrateFromShopDb(new File(
                    getDataFolder().getParentFile(), "LotusShop/shop.db"));
        } catch (Exception e) {
            getLogger().severe("SQLite driver unavailable, disabling: " + e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        messages = new PetMessages(
                new File(getDataFolder(), "messages.yml"), getLogger());
        PetSettings settings = new PetSettings(getConfig(), getLogger());
        PetCatalog catalog = new PetCatalog(getConfig(), getLogger());
        service = new PetService(this, store, catalog, settings, messages);
        gui = new PetGui(this, service);
        getServer().getPluginManager().registerEvents(gui, this);
        getServer().getPluginManager().registerEvents(
                new PetListeners(service), this);
        for (String cmd : new String[]{"pets", "lotuspets"}) {
            PluginCommand pc = getCommand(cmd);
            if (pc != null) { pc.setExecutor(this); pc.setTabCompleter(this); }
        }
        service.startTasks();
        registerWithCore();
        // Recall active pets for players already online (reload-safe).
        for (Player p : Bukkit.getOnlinePlayers()) service.onJoin(p);
        getLogger().info("LotusPets enabled. Pets " + catalog.pets.size()
                + " in catalog.");
    }

    private File shopFile(String name) {
        return new File(getDataFolder().getParentFile(), "LotusShop/" + name);
    }
    private void migrateConfigFromShop() {
        File old = shopFile("config.yml");
        if (!old.isFile()) return;
        try {
            YamlConfiguration oldCfg = YamlConfiguration.loadConfiguration(old);
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(
                    new File(getDataFolder(), "config.yml"));
            String[] roots = {"commands", "pets",
                    "features.pets", "world-blacklists.pets", "gui"};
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
                getLogger().info("LotusPets migrated " + copied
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
                getLogger().info("LotusPets migrated " + copied
                        + " message(s) from LotusShop messages.yml.");
            }
        } catch (Exception e) {
            getLogger().warning("LotusShop messages migration skipped: " + e);
        }
    }

    private void registerWithCore() {
        LotusRouter.registerModule(getLogger(), "LotusPets",
                getDescription().getVersion());
        routerRegistered = LotusRouter.registerSubcommand(getLogger(),
                "pets", "lotus.pets.use",
                "/lotus pets [call <pet>|recall|dismiss|noise|particles|admin]",
                new LotusRouter.Handler() {
            public boolean execute(CommandSender sender, String[] args) {
                return dispatch(sender, "pets", args);
            }
            public List<String> complete(CommandSender sender, String[] args) {
                return LotusPetsPlugin.this.complete(sender, "pets", args);
            }
        });
        if (!routerRegistered) {
            getLogger().info("LotusCore router API not found; "
                    + "/lotus pets unavailable, /pets active.");
        }
    }
    private boolean shortAliasesOn() {
        return routerRegistered ? service.settings().shortAliases : true;
    }

    @Override
    public void onDisable() {
        LotusRouter.unregisterSubcommand("pets");
        if (gui != null) gui.closeAll();
        if (service != null) service.shutdown();
        if (store != null) store.close();
        getLogger().info("LotusPets disabled.");
    }

    public void reloadLotus() {
        if (service == null) return;
        try {
            reloadConfig();
            PetSettings settings = new PetSettings(getConfig(), getLogger());
            PetCatalog catalog = new PetCatalog(getConfig(), getLogger());
            messages.reload(new File(getDataFolder(), "messages.yml"));
            if (gui != null) gui.closeAll();
            service.reload(catalog, settings);
            getLogger().info("LotusPets reloaded. Pets " + catalog.pets.size()
                    + " in catalog.");
        } catch (Exception e) {
            getLogger().severe("LotusPets reload failed, keeping "
                    + "previous config: " + e);
        }
    }

    public String placeholderValue(UUID uuid, String key) {
        return service == null ? null : service.placeholderValue(uuid, key);
    }
    /** Owned pet ids for cross-module reads. */
    public java.util.Set<String> ownedPets(UUID uuid) {
        if (service == null || uuid == null) {
            return Collections.emptySet();
        }
        PetStore.State state = store.peekState(uuid);
        return state == null ? Collections.<String>emptySet()
                : Collections.unmodifiableSet(
                        new java.util.HashSet<String>(state.pets));
    }
    public String activePet(UUID uuid) {
        if (service == null || uuid == null) return "";
        PetStore.State state = store.peekState(uuid);
        return state == null || state.activePet == null ? "" : state.activePet;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command,
                             String label, String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!shortAliasesOn()) {
            messages.send(sender, "alias-disabled", "command",
                    name.equals("lotuspets") ? "pets admin" : name);
            return true;
        }
        return dispatch(sender, name, args);
    }

    boolean dispatch(CommandSender sender, String name, String[] args) {
        if (!isEnabled() || service == null) return true;
        if (name.equals("lotuspets")) return admin(sender, args);
        if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            return admin(sender, Arrays.copyOfRange(args, 1, args.length));
        }
        if (!(sender instanceof Player)) {
            messages.send(sender, "player-only");
            return true;
        }
        Player player = (Player) sender;
        String granular = args.length > 0
                && (args[0].equalsIgnoreCase("call")
                    || args[0].equalsIgnoreCase("buy")
                    || args[0].equalsIgnoreCase("dismiss")
                    || args[0].equalsIgnoreCase("recall")
                    || args[0].equalsIgnoreCase("noise")
                    || args[0].equalsIgnoreCase("particles"))
                ? "lotus.pets." + args[0].toLowerCase(Locale.ROOT)
                : "lotus.pets.pets";
        if (!player.hasPermission("lotus.pets.use")
                || !player.hasPermission(granular)) {
            service.send(player, "no-permission");
            return true;
        }
        if (args.length == 0) {
            gui.openPets(player);
        } else if (args.length == 2
                && args[0].equalsIgnoreCase("call")) {
            if (!service.gate(player)) return true;
            // callPet already messages every failure path; a
            // second line here duplicated it.
            service.callPetById(player,
                    args[1].toLowerCase(Locale.ROOT));
        } else if (args.length == 2 && args[0].equalsIgnoreCase("buy")) {
            // /lotus pets buy <pet> (mod): same buy path as GUI.
            if (!service.gate(player)) return true;
            PetCatalog.Pet pet = service.catalog().pet(
                    args[1].toLowerCase(Locale.ROOT));
            if (pet == null) {
                service.send(player, "pet-unknown", "pet", args[1]);
            } else {
                service.buyPet(player, pet);
            }
        } else if (args.length == 1 && args[0].equalsIgnoreCase("recall")) {
            if (!service.gate(player)) return true;
            service.recallPet(player);
        } else if (args.length == 1 && args[0].equalsIgnoreCase("dismiss")) {
            service.dismissPet(player, true);
        } else if (args.length == 1 && args[0].equalsIgnoreCase("noise")) {
            if (!service.gate(player)) return true;
            service.toggleNoise(player);
        } else if (args.length == 1
                && args[0].equalsIgnoreCase("particles")) {
            if (!service.gate(player)) return true;
            service.toggleParticles(player);
        } else {
            service.send(player, "usage");
            service.playSound(player, "error");
        }
        return true;
    }

    private boolean admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lotus.pets.admin")) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length >= 1
                && (args[0].equalsIgnoreCase("reset")
                    || args[0].equalsIgnoreCase("reload"))
                && !sender.hasPermission("lotus.pets.admin."
                        + args[0].toLowerCase(Locale.ROOT))) {
            messages.send(sender, "no-permission");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadLotus();
            if (sender instanceof Player) {
                service.send((Player) sender, "reloaded");
            } else {
                messages.send(sender, "reloaded");
            }
            return true;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            UUID target = resolvePlayer(args[1]);
            if (target == null) {
                messages.send(sender, "admin-unknown-player",
                        "player", args[1]);
                return true;
            }
            service.resetPlayer(target);
            messages.send(sender, "admin-reset-done",
                    "player", displayName(target, args[1]), "what", "pets");
            return true;
        }
        messages.send(sender, "admin-usage");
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

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        return complete(sender,
                command.getName().toLowerCase(Locale.ROOT), args);
    }
    List<String> complete(CommandSender sender, String name, String[] args) {
        List<String> out = new ArrayList<String>();
        if (service == null) return out;
        boolean admin = sender.hasPermission("lotus.pets.admin");
        String[] a = null;
        if (name.equals("lotuspets")) a = args;
        else if (args.length > 0 && args[0].equalsIgnoreCase("admin")) {
            a = Arrays.copyOfRange(args, 1, args.length);
        }
        if (a != null) {
            if (!admin) return out;
            if (a.length == 1) out.addAll(Arrays.asList("reset", "reload"));
            else if (a.length == 2 && a[0].equalsIgnoreCase("reset")) {
                for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            }
            return filterPrefix(out, a);
        }
        if (args.length == 1) {
            out.addAll(Arrays.asList("call", "buy", "recall", "dismiss", "noise",
                    "particles"));
            if (admin) out.add("admin");
        } else if (args.length == 2 && (args[0].equalsIgnoreCase("call")
                || args[0].equalsIgnoreCase("buy"))) {
            for (PetCatalog.Pet pet : service.catalog().pets) out.add(pet.id);
        }
        return filterPrefix(out, args);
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
