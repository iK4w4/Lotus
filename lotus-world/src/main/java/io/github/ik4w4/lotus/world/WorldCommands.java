package io.github.ik4w4.lotus.world;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.world.api.event.ClaimCreateEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Biome;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/** All LotusWorld commands. Console-safe: player-only commands say so. */
public final class WorldCommands implements CommandExecutor, TabCompleter {
    private final LotusWorldPlugin plugin;
    private final Random random = new Random();

    public WorldCommands(LotusWorldPlugin plugin) { this.plugin = plugin; }

    /**
     * Pay coins and return what actually landed: addCoinsSync
     * clamps at max-balance and still returns OK on a partial
     * amount, so messages must report the landed number, never
     * the table amount.
     */
    private long paidCoins(java.util.UUID uuid, long amount,
                           String reason) {
        if (amount <= 0) return 0L;
        long before = plugin.api.economy().getBalance(uuid);
        if (plugin.api.economy().addCoinsSync(uuid, amount, reason)
                != CoinMath.Result.OK) {
            return 0L;
        }
        return Math.max(0L,
                plugin.api.economy().getBalance(uuid) - before);
    }

    public boolean onCommand(CommandSender sender, Command command, String label,
                             String[] args) {
        String name = command.getName().toLowerCase(Locale.ROOT);
        if (!plugin.shortAliasesOn()) {
            plugin.sendMessage(sender, "alias-disabled", "command",
                    name.equals("lotusworld") ? "world" : name);
            return true;
        }
        return dispatch(sender, name, args);
    }

    /**
     * Shared executor for the short commands and the /lotus <sub>
     * router forms. Player actions need lotus.world.use (default
     * true); admin (/lotus world ..., short /lotusworld ...) needs
     * lotus.world.admin (default op) and works from console where no
     * player location is needed. No player action is op-gated;
     * admin only bypasses cooldowns and claim/lobby protection.
     */
    boolean dispatch(CommandSender sender, String name, String[] args) {
        if (!plugin.isEnabled() || plugin.store == null) return true;
        WorldConfig cfg = plugin.cfg;
        if (name.equals("lotusworld") || name.equals("world")) {
            return admin(sender, args);
        }
        boolean lobbyAdminBranch = name.equals("lobby")
                && args.length > 0;
        if (sender instanceof Player
                && (!sender.hasPermission("lotus.world.use")
                    || (!lobbyAdminBranch
                        && !sender.hasPermission(
                                "lotus.world." + name)))) {
            plugin.sendMessage(sender, "no-permission");
            return true;
        }
        if (name.equals("rules")) {
            if (!cfg.fRules) {
                plugin.sendMessage(sender, "feature-disabled"); return true;
            }
            for (String line : cfg.rules) {
                sender.sendMessage(sender instanceof Player
                        ? plugin.render((Player) sender, line)
                        : WorldMath.colorize(line));
            }
            return true;
        }
        if (name.equals("commands")) {
            if (!cfg.fCommands) {
                plugin.sendMessage(sender, "feature-disabled"); return true;
            }
            // Primary /lotus form list; the admin section is appended
            // only for lotus.admin / lotus.world.admin / op senders.
            for (String line : WorldMath.commandsLines(
                    plugin.messageList("help.commands"),
                    plugin.messageList("help.commands-admin"),
                    isAdminSender(sender))) {
                sender.sendMessage(line);
            }
            return true;
        }
        if (name.equals("lobby") && args.length > 0) {
            // Admin setup: /lotus lobby setup|generate|... (checked
            // inside). Works even with features.lobby off, so a lobby
            // can be built before it is switched on.
            return lobbyAdmin(sender, args);
        }
        if (!(sender instanceof Player)) {
            plugin.sendMessage(sender, "player-only", "command", name);
            return true;
        }
        Player p = (Player) sender;
        if (!featureEnabled(name, cfg)) {
            plugin.sendMessage(p, "feature-disabled");
            return true;
        }
        if (name.equals("lobby") || name.equals("spawn")) return lobby(p);
        if (name.equals("claim")) return claim(p, args);
        if (name.equals("rtp")) return rtp(p, false);
        if (name.equals("rtpback")) return back(p, true);
        if (name.equals("sethome")) return setHome(p, args);
        if (name.equals("home")) return home(p, args);
        if (name.equals("delhome")) return delHome(p, args);
        if (name.equals("back")) return back(p, false);
        if (name.equals("tpa")) return tpa(p, args);
        if (name.equals("tpaccept")) return tpAccept(p);
        if (name.equals("tpdeny")) return tpDeny(p);
        if (name.equals("daily")) return daily(p);
        if (name.equals("boss")) {
            plugin.bossGui.open(p);
            return true;
        }
        return false;
    }

    /** Admin sender: op (console included) or a Lotus admin node. */
    static boolean isAdminSender(CommandSender sender) {
        return sender.isOp()
                || sender.hasPermission("lotus.admin")
                || sender.hasPermission("lotus.world.admin");
    }

    private boolean featureEnabled(String name, WorldConfig cfg) {
        if (name.equals("lobby") || name.equals("spawn")) return cfg.fLobby;
        if (name.equals("claim")) return cfg.fClaim;
        if (name.equals("rtp")) return cfg.fRtp;
        if (name.equals("rtpback") || name.equals("back")) return cfg.fBack;
        if (name.equals("sethome") || name.equals("home")
                || name.equals("delhome")) return cfg.fHomes;
        if (name.equals("tpa") || name.equals("tpaccept")
                || name.equals("tpdeny")) return cfg.fTpa;
        if (name.equals("daily")) return cfg.fDaily;
        if (name.equals("boss")) return cfg.fBoss;
        return true;
    }

    public List<String> onTabComplete(CommandSender sender, Command command,
                                      String alias, String[] args) {
        return complete(sender,
                command.getName().toLowerCase(Locale.ROOT), args);
    }

    /** Shared completion for short commands and /lotus <sub>. */
    List<String> complete(CommandSender sender, String name, String[] args) {
        List<String> out = new ArrayList<String>();
        boolean admin = sender.hasPermission("lotus.world.admin");
        if (name.equals("claim") && args.length == 1) {
            out.addAll(Arrays.asList("pos1", "pos2", "buy", "info", "list",
                    "remove", "trust"));
        } else if ((name.equals("lotusworld") || name.equals("world"))
                && admin) {
            if (args.length == 1) {
                out.addAll(Arrays.asList("setlobby", "setsurvival", "lobby",
                        "npc", "claim", "home", "homes", "delhome",
                        "cooldowns", "boss", "reload"));
            } else if (args.length >= 2
                    && args[0].equalsIgnoreCase("lobby")) {
                out.addAll(lobbyComplete(
                        Arrays.copyOfRange(args, 1, args.length)));
            } else if (args.length == 2
                    && args[0].equalsIgnoreCase("npc")) {
                out.addAll(Arrays.asList("create", "remove", "list"));
            } else if (args.length == 2
                    && args[0].equalsIgnoreCase("claim")) {
                out.addAll(Arrays.asList("remove", "list"));
            } else if (args.length == 2
                    && (args[0].equalsIgnoreCase("cooldowns")
                        || args[0].equalsIgnoreCase("boss"))) {
                out.add("reset");
            } else if (args.length == 2
                    && (args[0].equalsIgnoreCase("home")
                        || args[0].equalsIgnoreCase("homes")
                        || args[0].equalsIgnoreCase("delhome"))) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    out.add(online.getName());
                }
            } else if (args.length == 3
                    && args[0].equalsIgnoreCase("npc")
                    && args[1].equalsIgnoreCase("create")) {
                out.addAll(plugin.cfg.npcTypes);
            } else if (args.length == 3
                    && args[0].equalsIgnoreCase("claim")
                    && args[1].equalsIgnoreCase("remove")) {
                for (WorldStore.Claim c : plugin.store.claims) {
                    out.add(String.valueOf(c.id));
                }
            } else if (args.length == 3
                    && ((args[0].equalsIgnoreCase("claim")
                            && args[1].equalsIgnoreCase("list"))
                        || ((args[0].equalsIgnoreCase("cooldowns")
                                || args[0].equalsIgnoreCase("boss"))
                            && args[1].equalsIgnoreCase("reset")))) {
                for (Player online : Bukkit.getOnlinePlayers()) {
                    out.add(online.getName());
                }
            } else if (args.length == 4
                    && args[0].equalsIgnoreCase("claim")
                    && args[1].equalsIgnoreCase("remove")) {
                out.add("refund");
            }
        } else if (name.equals("lobby") && admin) {
            out.addAll(lobbyComplete(args));
        } else if ((name.equals("home") || name.equals("delhome"))
                && sender instanceof Player && args.length == 1) {
            out.addAll(plugin.store.homes(((Player) sender).getUniqueId()).keySet());
        } else if (name.equals("claim") && args.length == 2
                && args[0].equalsIgnoreCase("trust")) {
            for (Player online : Bukkit.getOnlinePlayers()) out.add(online.getName());
        } else if (name.equals("tpa") && args.length == 1) {
            for (Player online : Bukkit.getOnlinePlayers()) out.add(online.getName());
        }
        String prefix = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
        List<String> filtered = new ArrayList<String>();
        for (String s : out) {
            if (s.toLowerCase(Locale.ROOT).startsWith(prefix)) filtered.add(s);
        }
        return filtered;
    }

    // ---- admin ----
    /**
     * Admin: /lotus world ... (short: /lotusworld ...), node
     * lotus.world.admin checked here in code (not only plugin.yml).
     * Console may reload, list/remove NPCs and claims, delete homes
     * and reset cooldowns; setlobby/setsurvival/npc create/home need
     * an in-game player (location / teleport target).
     *   claim remove <id> [refund]  remove anyone's claim; refund pays
     *                               the owner the configured percent
     *   claim list <player>         list anyone's claims
     *   home <player> [name]        teleport to another player's home
     *   homes <player>              list another player's homes
     *   delhome <player> [name]     delete another player's home
     *   cooldowns reset <player>    rtp/home/back/tpa cooldowns
     *   boss reset <player>         boss summon/reward cooldown
     */
    private boolean admin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lotus.world.admin")) {
            plugin.sendMessage(sender, "no-permission"); return true;
        }
        if (args.length == 0) {
            plugin.sendMessage(sender, "admin.usage"); return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (Arrays.asList("setlobby", "setsurvival", "lobby", "npc",
                "claim", "home", "homes", "delhome", "cooldowns",
                "boss", "reload").contains(sub)
                && !sender.hasPermission("lotus.world.admin." + sub)) {
            plugin.sendMessage(sender, "no-permission");
            return true;
        }
        if (sub.equals("reload")) {
            plugin.reloadLotus();
            plugin.sendMessage(sender, "admin.reloaded");
            return true;
        }
        if (sub.equals("lobby")) {
            return lobbyAdmin(sender,
                    Arrays.copyOfRange(args, 1, args.length));
        }
        if (sub.equals("npc")) return npcAdmin(sender, args);
        if (sub.equals("claim")) return claimAdmin(sender, args);
        if (sub.equals("homes") || sub.equals("delhome")) {
            return homeAdmin(sender, args, sub.equals("delhome"));
        }
        if (sub.equals("cooldowns")) {
            if (args.length != 3 || !args[1].equalsIgnoreCase("reset")) {
                plugin.sendMessage(sender, "admin.usage"); return true;
            }
            java.util.UUID target = resolvePlayer(args[2]);
            if (target == null) {
                plugin.sendMessage(sender, "admin.unknown-player",
                        "name", args[2]);
                return true;
            }
            plugin.rtpCooldown.remove(target);
            plugin.homeCooldown.remove(target);
            plugin.backCooldown.remove(target);
            plugin.tpaCooldown.remove(target);
            plugin.sendMessage(sender, "admin.cooldowns-reset",
                    "name", displayName(target, args[2]));
            return true;
        }
        if (sub.equals("boss")) {
            if (args.length != 3 || !args[1].equalsIgnoreCase("reset")) {
                plugin.sendMessage(sender, "admin.usage"); return true;
            }
            java.util.UUID target = resolvePlayer(args[2]);
            if (target == null) {
                plugin.sendMessage(sender, "admin.unknown-player",
                        "name", args[2]);
                return true;
            }
            plugin.bossService.resetCooldown(target);
            plugin.sendMessage(sender, "admin.boss-reset",
                    "name", displayName(target, args[2]));
            return true;
        }
        if (!(sender instanceof Player)) {
            plugin.sendMessage(sender, "admin.player-only");
            return true;
        }
        Player p = (Player) sender;
        if (sub.equals("setlobby")) {
            plugin.lobbyManager.setSpawn(p, p.getLocation());
            plugin.sendMessage(p, "admin.lobby-set");
        } else if (sub.equals("setsurvival")) {
            plugin.store.setMeta("survival",
                    LotusWorldPlugin.fromLocation(p.getLocation()).encode());
            plugin.sendMessage(p, "admin.survival-set");
        } else if (sub.equals("home")) {
            if (args.length < 2 || args.length > 3) {
                plugin.sendMessage(p, "admin.usage"); return true;
            }
            java.util.UUID target = resolvePlayer(args[1]);
            if (target == null) {
                plugin.sendMessage(p, "admin.unknown-player",
                        "name", args[1]);
                return true;
            }
            String homeName = args.length == 3
                    ? args[2].toLowerCase(Locale.ROOT) : "home";
            Location loc = LotusWorldPlugin.toLocation(
                    plugin.store.homes(target).get(homeName));
            if (loc == null) {
                plugin.sendMessage(p, "home.missing", "name", homeName);
                return true;
            }
            p.teleport(loc);
            plugin.sendMessage(p, "admin.home-teleported",
                    "name", displayName(target, args[1]), "home", homeName);
        } else {
            plugin.sendMessage(p, "admin.usage");
        }
        return true;
    }

    private boolean claimAdmin(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("list")) {
            if (args.length != 3) {
                plugin.sendMessage(sender, "admin.usage"); return true;
            }
            java.util.UUID target = resolvePlayer(args[2]);
            if (target == null) {
                plugin.sendMessage(sender, "admin.unknown-player",
                        "name", args[2]);
                return true;
            }
            int count = 0;
            for (WorldStore.Claim c : plugin.store.claims) {
                if (c.owner.equals(target)) {
                    count++;
                    plugin.sendMessage(sender, "claim.list-line",
                            "id", String.valueOf(c.id), "world", c.world,
                            "size", c.box.width() + "x" + c.box.depth(),
                            "cost", CoinMath.format(c.cost));
                }
            }
            if (count == 0) plugin.sendMessage(sender, "claim.list-empty");
            return true;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("remove")) {
            int id;
            try { id = Integer.parseInt(args[2]); }
            catch (NumberFormatException e) {
                plugin.sendMessage(sender, "admin.usage"); return true;
            }
            boolean refund = args.length >= 4
                    && args[3].equalsIgnoreCase("refund");
            synchronized (plugin.claimLock) {
                WorldStore.Claim found = null;
                for (WorldStore.Claim c : plugin.store.claims) {
                    if (c.id == id) found = c;
                }
                if (found == null || !plugin.store.removeClaim(id)) {
                    plugin.sendMessage(sender, "admin.claim-missing",
                            "id", String.valueOf(id));
                    return true;
                }
                long paid = 0;
                if (refund) {
                    long refundAmount = WorldMath.claimRefund(found.cost,
                            plugin.cfg.claimRefundPercent);
                    plugin.store.flushSync();
                    paid = paidCoins(found.owner, refundAmount,
                            "claim-admin-refund");
                }
                plugin.sendMessage(sender, "admin.claim-removed",
                        "id", String.valueOf(id),
                        "owner", ownerName(found),
                        "refund", CoinMath.format(paid));
            }
            return true;
        }
        plugin.sendMessage(sender, "admin.usage");
        return true;
    }

    private boolean homeAdmin(CommandSender sender, String[] args,
                              boolean delete) {
        if (args.length < 2 || args.length > (delete ? 3 : 2)) {
            plugin.sendMessage(sender, "admin.usage"); return true;
        }
        java.util.UUID target = resolvePlayer(args[1]);
        if (target == null) {
            plugin.sendMessage(sender, "admin.unknown-player",
                    "name", args[1]);
            return true;
        }
        if (!delete) {
            Map<String, WorldStore.Loc> homes = plugin.store.homes(target);
            if (homes.isEmpty()) {
                plugin.sendMessage(sender, "admin.homes-empty",
                        "name", displayName(target, args[1]));
            }
            for (String homeName : homes.keySet()) {
                plugin.sendMessage(sender, "admin.homes-line",
                        "name", displayName(target, args[1]),
                        "home", homeName);
            }
            return true;
        }
        String homeName = args.length == 3
                ? args[2].toLowerCase(Locale.ROOT) : "home";
        if (!plugin.store.homes(target).containsKey(homeName)) {
            plugin.sendMessage(sender, "home.missing", "name", homeName);
            return true;
        }
        plugin.store.saveHome(target, homeName, null);
        plugin.sendMessage(sender, "admin.home-deleted",
                "name", displayName(target, args[1]), "home", homeName);
        return true;
    }

    /** Online exact name, else a name LotusCore has seen; null unknown. */
    private java.util.UUID resolvePlayer(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online.getUniqueId();
        if (plugin.api == null) return null;
        io.github.ik4w4.lotus.core.data.PlayerData data =
                plugin.api.players().getByName(name);
        return data == null ? null : data.getUuid();
    }

    private String displayName(java.util.UUID uuid, String fallback) {
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) return online.getName();
        if (plugin.api != null && plugin.api.players().get(uuid) != null) {
            return plugin.api.players().get(uuid).getName();
        }
        return fallback;
    }

    private boolean npcAdmin(CommandSender sender, String[] args) {
        if (args.length >= 2 && args[1].equalsIgnoreCase("list")) {
            for (WorldStore.Npc n : plugin.store.npcs) {
                plugin.sendMessage(sender, "admin.npc-list-line",
                        "id", String.valueOf(n.id), "type", n.type,
                        "world", n.loc.world,
                        "x", String.valueOf((int) n.loc.x),
                        "y", String.valueOf((int) n.loc.y),
                        "z", String.valueOf((int) n.loc.z));
            }
            if (plugin.store.npcs.isEmpty()) {
                plugin.sendMessage(sender, "admin.npc-empty");
            }
            return true;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("create")) {
            if (!(sender instanceof Player)) {
                plugin.sendMessage(sender, "admin.player-only");
                return true;
            }
            Player p = (Player) sender;
            String type = args[2].toLowerCase(Locale.ROOT);
            if (!plugin.cfg.npcTypes.contains(type)) {
                plugin.sendMessage(p, "admin.npc-type"); return true;
            }
            WorldStore.Npc npc = plugin.store.addNpc(type,
                    LotusWorldPlugin.fromLocation(p.getLocation()));
            if (plugin.cfg.fNpc) plugin.spawnNpc(npc);
            else plugin.sendMessage(p, "admin.npc-disabled");
            plugin.sendMessage(p, "admin.npc-created",
                    "id", String.valueOf(npc.id), "type", type);
            return true;
        }
        if (args.length >= 3 && args[1].equalsIgnoreCase("remove")) {
            int id;
            try { id = Integer.parseInt(args[2]); }
            catch (NumberFormatException e) {
                plugin.sendMessage(sender, "admin.npc-type"); return true;
            }
            plugin.despawnNpc(id);
            if (plugin.store.removeNpc(id)) {
                plugin.sendMessage(sender, "admin.npc-removed",
                        "id", String.valueOf(id));
            } else {
                plugin.sendMessage(sender, "admin.npc-missing",
                        "id", String.valueOf(id));
            }
            return true;
        }
        plugin.sendMessage(sender, "admin.usage");
        return true;
    }

    private boolean lobby(Player p) {
        Location lobby = plugin.lobbyLocation();
        if (lobby == null) {
            // Setup hint: admins get the wizard command, players get
            // menu/RTP (never a dead end, never an NPC claim).
            plugin.sendMessage(p, p.hasPermission("lotus.world.admin")
                    ? "lobby.not-set-admin" : "lobby.not-set");
            return true;
        }
        p.teleport(lobby);
        plugin.playSound(p, "lobby");
        plugin.sendConfiguredTitle(p, "lobby");
        plugin.sendMessage(p, "lobby.teleported");
        return true;
    }

    // ---- lobby setup admin (/lotus lobby <sub>, /lotus world lobby) ----
    /**
     * Admin lobby setup. Primary: /lotus lobby setup (wizard GUI),
     * /lotus lobby generate [template] [size] [depth] [palette],
     * undo/backup/export/import/info, setspawn/setnpc/npcring,
     * template/size/depth/palette/material, protection/joinspawn/
     * particles/hologram toggles and text. Same tree under
     * /lotus world lobby ... Settings save to config.yml live.
     * Console may change settings/info; anything needing a location
     * (wizard, generate, positions, region ops) needs a player.
     */
    private boolean lobbyAdmin(CommandSender sender, String[] args) {
        if (!sender.hasPermission("lotus.world.admin")
                || !sender.hasPermission("lotus.world.admin.lobby")) {
            plugin.sendMessage(sender, "no-permission");
            return true;
        }
        WorldConfig cfg = plugin.cfg;
        LobbyManager manager = plugin.lobbyManager;
        if (args.length == 0) {
            if (sender instanceof Player) {
                plugin.lobbyGui.open((Player) sender);
            } else {
                plugin.sendMessage(sender, "lobby.admin-usage");
            }
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("setup") || sub.equals("gui")) {
            Player p = requirePlayer(sender);
            if (p != null) plugin.lobbyGui.open(p);
            return true;
        }
        if (sub.equals("info")) {
            lobbyInfo(plugin, sender);
            return true;
        }
        if (sub.equals("generate")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            String template = cfg.templateType;
            int size = cfg.templateSize, depth = cfg.templateDepth;
            List<LobbyManager.Edit> edits =
                    new ArrayList<LobbyManager.Edit>();
            if (args.length >= 2) {
                template = LobbyTemplate.normalize(args[1]);
                if (template == null) {
                    plugin.sendMessage(p, "lobby.invalid-template",
                            "name", args[1]);
                    return true;
                }
                edits.add(LobbyManager.Edit.quoted(template,
                        "lobby", "template", "type"));
            }
            if (args.length >= 3) {
                Integer parsed = parseInt(args[2]);
                if (parsed == null || parsed < cfg.templateMinSize
                        || parsed > cfg.templateMaxSize) {
                    plugin.sendMessage(p, "lobby.invalid-size",
                            "min", String.valueOf(cfg.templateMinSize),
                            "max", String.valueOf(cfg.templateMaxSize),
                            "maxdepth",
                            String.valueOf(cfg.templateMaxDepth));
                    return true;
                }
                size = parsed;
                edits.add(LobbyManager.Edit.number(size,
                        "lobby", "template", "size"));
            }
            if (args.length >= 4) {
                Integer parsed = parseInt(args[3]);
                if (parsed == null || parsed < 1
                        || parsed > cfg.templateMaxDepth) {
                    plugin.sendMessage(p, "lobby.invalid-size",
                            "min", String.valueOf(cfg.templateMinSize),
                            "max", String.valueOf(cfg.templateMaxSize),
                            "maxdepth",
                            String.valueOf(cfg.templateMaxDepth));
                    return true;
                }
                depth = parsed;
                edits.add(LobbyManager.Edit.number(depth,
                        "lobby", "template", "depth"));
            }
            if (args.length >= 5) {
                String palette = args[4].toLowerCase(Locale.ROOT);
                if (!cfg.paletteNames.contains(palette)) {
                    plugin.sendMessage(p, "lobby.invalid-palette",
                            "name", args[4]);
                    return true;
                }
                edits.add(LobbyManager.Edit.quoted(palette,
                        "lobby", "template", "palette"));
            }
            if (!edits.isEmpty() && !manager.applyEdits(p, edits)) {
                return true;
            }
            manager.generate(p, template, size, depth);
            return true;
        }
        if (sub.equals("undo")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            if (args.length >= 2
                    && !LobbyTemplate.validFileName(args[1])) {
                plugin.sendMessage(p, "lobby.invalid-name");
                return true;
            }
            manager.undo(p, args.length >= 2 ? args[1] : null);
            return true;
        }
        if (sub.equals("backup")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            if (args.length >= 2
                    && !LobbyTemplate.validFileName(args[1])) {
                plugin.sendMessage(p, "lobby.invalid-name");
                return true;
            }
            manager.backupNow(p, args.length >= 2 ? args[1] : null);
            return true;
        }
        if (sub.equals("export")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            if (args.length < 2
                    || !LobbyTemplate.validFileName(args[1])) {
                plugin.sendMessage(p, "lobby.invalid-name");
                return true;
            }
            int size = cfg.templateSize;
            if (args.length >= 3) {
                Integer parsed = parseInt(args[2]);
                if (parsed == null || parsed < cfg.templateMinSize
                        || parsed > cfg.templateMaxSize) {
                    plugin.sendMessage(p, "lobby.invalid-size",
                            "min", String.valueOf(cfg.templateMinSize),
                            "max", String.valueOf(cfg.templateMaxSize),
                            "maxdepth",
                            String.valueOf(cfg.templateMaxDepth));
                    return true;
                }
                size = parsed;
            }
            manager.exportSchematic(p, args[1], size);
            return true;
        }
        if (sub.equals("import")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            if (args.length < 2
                    || !LobbyTemplate.validFileName(args[1])) {
                plugin.sendMessage(p, "lobby.invalid-name");
                return true;
            }
            boolean here = args.length >= 3
                    && args[2].equalsIgnoreCase("here");
            manager.importSchematic(p, args[1], here);
            return true;
        }
        if (sub.equals("setspawn")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            manager.setSpawn(p, p.getLocation());
            plugin.sendMessage(p, "lobby.spawn-set");
            return true;
        }
        if (sub.equals("setnpc") || sub.equals("npcpos")) {
            Player p = requirePlayer(sender);
            if (p == null) return true;
            if (args.length < 2) {
                plugin.sendMessage(p, "lobby.admin-usage");
                return true;
            }
            String type = args[1].toLowerCase(Locale.ROOT);
            if (!cfg.npcTypes.contains(type)) {
                plugin.sendMessage(p, "admin.npc-type");
                return true;
            }
            if (args.length >= 3 && args[2].equalsIgnoreCase("clear")) {
                manager.clearNpcPosition(p, type);
                plugin.sendMessage(p, "lobby.npc-position-cleared",
                        "type", type);
            } else {
                manager.setNpcPosition(p, type, p.getLocation());
                plugin.sendMessage(p, "lobby.npc-position-set",
                        "type", type);
            }
            return true;
        }
        if (sub.equals("npcring")) {
            Player p = requirePlayer(sender);
            if (p != null) manager.npcRing(p);
            return true;
        }
        if (sub.equals("template") && args.length >= 2) {
            String template = LobbyTemplate.normalize(args[1]);
            if (template == null) {
                plugin.sendMessage(sender, "lobby.invalid-template",
                        "name", args[1]);
                return true;
            }
            if (manager.applyEdit(sender, LobbyManager.Edit.quoted(
                    template, "lobby", "template", "type"))) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", "template", "value", template);
            }
            return true;
        }
        if ((sub.equals("size") || sub.equals("depth"))
                && args.length >= 2) {
            Integer parsed = parseInt(args[1]);
            boolean isSize = sub.equals("size");
            int min = isSize ? cfg.templateMinSize : 1;
            int max = isSize ? cfg.templateMaxSize : cfg.templateMaxDepth;
            if (parsed == null || parsed < min || parsed > max) {
                plugin.sendMessage(sender, "lobby.invalid-size",
                        "min", String.valueOf(cfg.templateMinSize),
                        "max", String.valueOf(cfg.templateMaxSize),
                        "maxdepth", String.valueOf(cfg.templateMaxDepth));
                return true;
            }
            if (manager.applyEdit(sender, LobbyManager.Edit.number(
                    parsed, "lobby", "template", sub))) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", sub, "value", String.valueOf(parsed));
            }
            return true;
        }
        if (sub.equals("palette") && args.length >= 2) {
            String palette = args[1].toLowerCase(Locale.ROOT);
            if (!cfg.paletteNames.contains(palette)) {
                plugin.sendMessage(sender, "lobby.invalid-palette",
                        "name", args[1]);
                return true;
            }
            if (manager.applyEdit(sender, LobbyManager.Edit.quoted(
                    palette, "lobby", "template", "palette"))) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", "palette", "value", palette);
            }
            return true;
        }
        if (sub.equals("material") && args.length >= 3) {
            String role = args[1].toLowerCase(Locale.ROOT);
            if (!LobbyTemplate.ROLES.contains(role)) {
                plugin.sendMessage(sender, "lobby.invalid-role",
                        "name", args[1]);
                return true;
            }
            Material mat = Material.matchMaterial(args[2]);
            if (mat == null || !mat.isBlock() || mat == Material.AIR) {
                plugin.sendMessage(sender, "lobby.invalid-material",
                        "name", args[2]);
                return true;
            }
            if (manager.setMaterial(sender, role, mat.name())) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", "material " + role, "value", mat.name());
            }
            return true;
        }
        if (sub.equals("protection") && args.length >= 2) {
            String key = args[1].toLowerCase(Locale.ROOT);
            if (!LobbyTemplate.PROTECTION_KEYS.contains(key)) {
                plugin.sendMessage(sender, "lobby.invalid-protection",
                        "name", args[1]);
                return true;
            }
            Boolean value = args.length >= 3
                    ? parseOnOff(args[2]) : null;
            if (args.length >= 3 && value == null) {
                plugin.sendMessage(sender, "lobby.admin-usage");
                return true;
            }
            boolean target = value != null ? value.booleanValue()
                    : !manager.protectionValue(key);
            if (manager.setProtection(sender, key, target)) {
                plugin.sendMessage(sender, "lobby.protection-set",
                        "key", key, "value", target ? "ON" : "OFF");
            }
            return true;
        }
        if (sub.equals("joinspawn") || sub.equals("particles")) {
            boolean current = sub.equals("joinspawn")
                    ? cfg.joinToLobby : cfg.particlesEnabled;
            Boolean value = args.length >= 2
                    ? parseOnOff(args[1]) : null;
            if (args.length >= 2 && value == null) {
                plugin.sendMessage(sender, "lobby.admin-usage");
                return true;
            }
            boolean target = value != null ? value.booleanValue()
                    : !current;
            LobbyManager.Edit edit = sub.equals("joinspawn")
                    ? LobbyManager.Edit.bool(target,
                            "lobby", "join-to-lobby")
                    : LobbyManager.Edit.bool(target,
                            "lobby", "particles", "enabled");
            if (manager.applyEdit(sender, edit)) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", sub, "value", target ? "ON" : "OFF");
            }
            return true;
        }
        if (sub.equals("hologram")) {
            return hologramAdmin(sender, args);
        }
        plugin.sendMessage(sender, "lobby.admin-usage");
        return true;
    }

    private boolean hologramAdmin(CommandSender sender, String[] args) {
        WorldConfig cfg = plugin.cfg;
        LobbyManager manager = plugin.lobbyManager;
        if (args.length == 1) {
            // Toggle when no argument.
            boolean target = !cfg.hologramEnabled;
            if (manager.applyEdit(sender, LobbyManager.Edit.bool(target,
                    "lobby", "hologram", "enabled"))) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", "hologram", "value", target ? "ON" : "OFF");
            }
            return true;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        Boolean onOff = parseOnOff(action);
        if (onOff != null) {
            if (manager.applyEdit(sender, LobbyManager.Edit.bool(
                    onOff.booleanValue(),
                    "lobby", "hologram", "enabled"))) {
                plugin.sendMessage(sender, "lobby.setting-set",
                        "key", "hologram",
                        "value", onOff.booleanValue() ? "ON" : "OFF");
            }
            return true;
        }
        if (action.equals("refresh")) {
            manager.refreshHologram();
            plugin.sendMessage(sender, plugin.lobbyLocation() == null
                    ? "lobby.hologram-no-spawn" : "lobby.hologram-refreshed");
            return true;
        }
        if (action.equals("line") && args.length >= 4) {
            Integer line = parseInt(args[2]);
            List<String> lines = new ArrayList<String>(cfg.hologramLines);
            if (line == null || line < 1 || line > lines.size()) {
                plugin.sendMessage(sender, "lobby.hologram-missing-line",
                        "line", args[2]);
                return true;
            }
            lines.set(line - 1, joinArgs(args, 3));
            if (manager.applyEdit(sender, LobbyManager.Edit.stringList(
                    lines, "lobby", "hologram", "lines"))) {
                plugin.sendMessage(sender, "lobby.hologram-line-set",
                        "line", String.valueOf(line));
            }
            return true;
        }
        if (action.equals("add") && args.length >= 3) {
            List<String> lines = new ArrayList<String>(cfg.hologramLines);
            if (lines.size() >= cfg.hologramMaxLines) {
                plugin.sendMessage(sender, "lobby.hologram-full",
                        "max", String.valueOf(cfg.hologramMaxLines));
                return true;
            }
            lines.add(joinArgs(args, 2));
            if (manager.applyEdit(sender, LobbyManager.Edit.stringList(
                    lines, "lobby", "hologram", "lines"))) {
                plugin.sendMessage(sender, "lobby.hologram-line-added",
                        "count", String.valueOf(lines.size()));
            }
            return true;
        }
        if (action.equals("remove") && args.length >= 3) {
            Integer line = parseInt(args[2]);
            List<String> lines = new ArrayList<String>(cfg.hologramLines);
            if (line == null || line < 1 || line > lines.size()) {
                plugin.sendMessage(sender, "lobby.hologram-missing-line",
                        "line", args[2]);
                return true;
            }
            lines.remove(line - 1);
            if (manager.applyEdit(sender, LobbyManager.Edit.stringList(
                    lines, "lobby", "hologram", "lines"))) {
                plugin.sendMessage(sender, "lobby.hologram-line-removed",
                        "line", String.valueOf(line));
            }
            return true;
        }
        plugin.sendMessage(sender, "lobby.admin-usage");
        return true;
    }

    private Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player) return (Player) sender;
        plugin.sendMessage(sender, "admin.player-only");
        return null;
    }

    private static Integer parseInt(String text) {
        try {
            return Integer.valueOf(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static Boolean parseOnOff(String text) {
        if (text == null) return null;
        String t = text.trim().toLowerCase(Locale.ROOT);
        if (t.equals("on") || t.equals("true") || t.equals("yes")) {
            return Boolean.TRUE;
        }
        if (t.equals("off") || t.equals("false") || t.equals("no")) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String joinArgs(String[] args, int from) {
        StringBuilder out = new StringBuilder();
        for (int i = from; i < args.length; i++) {
            if (out.length() > 0) out.append(' ');
            out.append(args[i]);
        }
        return out.toString();
    }

    static void lobbyInfo(LotusWorldPlugin plugin, CommandSender sender) {
        WorldConfig cfg = plugin.cfg;
        Location spawn = plugin.lobbyLocation();
        String latest = plugin.lobbyManager.latestBackupName();
        // Two short lines, never one wrapping wall. All values go
        // to both so an old custom lobby.info still fills in.
        String[] info = {
                "template", cfg.templateType,
                "size", String.valueOf(cfg.templateSize),
                "depth", String.valueOf(cfg.templateDepth),
                "palette", cfg.templatePalette,
                "blocks", CoinMath.format(LobbyTemplate.count(
                        cfg.templateType, cfg.templateSize,
                        cfg.templateDepth)),
                "spawn", spawn == null ? "not set"
                        : spawn.getWorld().getName() + " "
                                + spawn.getBlockX() + ","
                                + spawn.getBlockY() + ","
                                + spawn.getBlockZ(),
                "join", cfg.joinToLobby ? "ON" : "OFF",
                "hologram", cfg.hologramEnabled
                        ? "ON \u00b7 " + cfg.hologramLines.size() + " lines"
                        : "OFF",
                "particles", cfg.particlesEnabled ? "ON" : "OFF",
                "backup", latest == null ? "none" : latest};
        plugin.sendMessage(sender, "lobby.info", info);
        plugin.sendMessage(sender, "lobby.info-2", info);
    }

    /** Completion for args after "lobby" (both command trees). */
    private List<String> lobbyComplete(String[] args) {
        List<String> out = new ArrayList<String>();
        if (args.length <= 1) {
            out.addAll(Arrays.asList("setup", "generate", "undo",
                    "backup", "export", "import", "info", "setspawn",
                    "setnpc", "npcpos", "npcring", "template", "size",
                    "depth", "palette", "material", "protection",
                    "joinspawn", "particles", "hologram"));
            return out;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if (sub.equals("generate") || sub.equals("template")) {
                out.addAll(LobbyTemplate.TEMPLATES);
            } else if (sub.equals("palette")) {
                out.addAll(plugin.cfg.paletteNames);
            } else if (sub.equals("material")) {
                out.addAll(LobbyTemplate.ROLES);
            } else if (sub.equals("protection")) {
                out.addAll(LobbyTemplate.PROTECTION_KEYS);
            } else if (sub.equals("setnpc") || sub.equals("npcpos")) {
                out.addAll(plugin.cfg.npcTypes);
            } else if (sub.equals("undo")) {
                out.addAll(plugin.lobbyManager.backupNames());
            } else if (sub.equals("import")) {
                out.addAll(plugin.lobbyManager.schematicNames());
            } else if (sub.equals("joinspawn") || sub.equals("particles")) {
                out.addAll(Arrays.asList("on", "off"));
            } else if (sub.equals("hologram")) {
                out.addAll(Arrays.asList("on", "off", "refresh", "line",
                        "add", "remove"));
            }
        } else if (args.length == 3) {
            if (sub.equals("generate")) {
                out.add(String.valueOf(plugin.cfg.templateSize));
            } else if (sub.equals("material")) {
                out.addAll(plugin.cfg.guiMaterials);
            } else if (sub.equals("protection")) {
                out.addAll(Arrays.asList("on", "off"));
            } else if (sub.equals("import")) {
                out.addAll(Arrays.asList("lobby", "here"));
            } else if (sub.equals("npcpos")) {
                out.add("clear");
            } else if (sub.equals("hologram")
                    && (args[1].equalsIgnoreCase("line")
                            || args[1].equalsIgnoreCase("remove"))) {
                for (int i = 1; i <= plugin.cfg.hologramLines.size(); i++) {
                    out.add(String.valueOf(i));
                }
            }
        } else if (args.length == 5 && sub.equals("generate")) {
            out.addAll(plugin.cfg.paletteNames);
        }
        return out;
    }

    // ---- claims ----
    WorldStore.Claim claimAt(Location l) {
        if (l == null || l.getWorld() == null) return null;
        return plugin.store.claimAt(l.getWorld().getName(),
                l.getBlockX(), l.getBlockZ());
    }

    private boolean claim(Player p, String[] args) {
        if (args.length == 0) {
            plugin.sendMessage(p, "claim.usage"); return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("pos1") || sub.equals("pos2")) {
            Location[] pos = plugin.claimPos.get(p.getUniqueId());
            if (pos == null) {
                pos = new Location[2];
                plugin.claimPos.put(p.getUniqueId(), pos);
            }
            pos[sub.equals("pos1") ? 0 : 1] = p.getLocation();
            plugin.sendMessage(p, "claim.pos-set", "which", sub);
            return true;
        }
        if (sub.equals("info")) {
            WorldStore.Claim c = claimAt(p.getLocation());
            if (c == null) plugin.sendMessage(p, "claim.info-none");
            else plugin.sendMessage(p, "claim.info",
                    "id", String.valueOf(c.id),
                    "owner", ownerName(c),
                    "size", c.box.width() + "x" + c.box.depth(),
                    "area", CoinMath.format(c.box.area()),
                    // Stored paid cost (already difficulty-scaled at buy).
                    "cost", CoinMath.format(c.cost));
            return true;
        }
        if (sub.equals("list")) {
            int count = 0;
            for (WorldStore.Claim c : plugin.store.claims) {
                if (c.owner.equals(p.getUniqueId())) {
                    count++;
                    plugin.sendMessage(p, "claim.list-line",
                            "id", String.valueOf(c.id), "world", c.world,
                            "size", c.box.width() + "x" + c.box.depth(),
                            "cost", CoinMath.format(c.cost));
                }
            }
            if (count == 0) plugin.sendMessage(p, "claim.list-empty");
            return true;
        }
        if (sub.equals("buy")) {
            Location[] pos = plugin.claimPos.get(p.getUniqueId());
            if (pos == null) pos = new Location[2];
            return claimBuy(p, pos);
        }
        if (sub.equals("remove")) return claimRemove(p);
        if (sub.equals("trust")) return claimTrust(p, args);
        plugin.sendMessage(p, "claim.usage");
        return true;
    }

    private String ownerName(WorldStore.Claim c) {
        Player owner = Bukkit.getPlayer(c.owner);
        if (owner != null) return owner.getName();
        return plugin.api.players().get(c.owner) != null
                ? plugin.api.players().get(c.owner).getName() : c.owner.toString();
    }

    private int ownedClaims(Player p) {
        int owned = 0;
        for (WorldStore.Claim c : plugin.store.claims) {
            if (c.owner.equals(p.getUniqueId())) owned++;
        }
        return owned;
    }

    /** Null = purchasable, else message key already sent. */
    private boolean validatePurchase(Player p, Location[] pos,
                                     WorldMath.ClaimBox box) {
        WorldConfig cfg = plugin.cfg;
        String worldName = pos[0].getWorld().getName();
        if (cfg.claimWorldBlacklist.contains(worldName.toLowerCase(Locale.ROOT))) {
            plugin.sendMessage(p, "claim.world-blacklisted", "world", worldName);
            return false;
        }
        if (plugin.claimOverlapsLobby(worldName, box)) {
            plugin.sendMessage(p, "claim.lobby-blocked"); return false;
        }
        if (ownedClaims(p) >= cfg.claimMaxPerPlayer) {
            plugin.sendMessage(p, "claim.max",
                    "max", String.valueOf(cfg.claimMaxPerPlayer));
            return false;
        }
        String error = WorldMath.validateClaim(box, cfg.claimMinSide, cfg.claimMaxSide);
        if (error == null && box.area() > cfg.claimMaxArea) error = "too-big";
        if (error != null) {
            plugin.sendMessage(p, "claim." + error,
                    "size", box.width() + "x" + box.depth(),
                    "min", cfg.claimMinSide + "x" + cfg.claimMinSide,
                    "max", cfg.claimMaxSide + "x" + cfg.claimMaxSide);
            return false;
        }
        for (WorldStore.Claim c : plugin.store.claims) {
            if (!c.world.equals(worldName)) continue;
            if (c.box.overlaps(box)) {
                plugin.sendMessage(p, "claim.overlap"); return false;
            }
            if (cfg.claimSeparationBuffer > 0
                    && c.box.overlapsBuffered(box, cfg.claimSeparationBuffer)) {
                plugin.sendMessage(p, "claim.buffer",
                        "buffer", String.valueOf(cfg.claimSeparationBuffer));
                return false;
            }
        }
        return true;
    }

    private boolean claimBuy(Player p, Location[] pos) {
        if (pos[0] == null || pos[1] == null) {
            plugin.sendMessage(p, "claim.pos-missing"); return true;
        }
        if (pos[0].getWorld() == null || pos[1].getWorld() == null) {
            plugin.sendMessage(p, "claim.world-mismatch"); return true;
        }
        if (!pos[0].getWorld().equals(pos[1].getWorld())) {
            plugin.sendMessage(p, "claim.world-mismatch"); return true;
        }
        WorldMath.ClaimBox box = new WorldMath.ClaimBox(
                pos[0].getBlockX(), pos[0].getBlockZ(),
                pos[1].getBlockX(), pos[1].getBlockZ());
        String worldName = pos[0].getWorld().getName();
        // Base cost is the normal preset (area x cost-per-block); the
        // difficulty claimCost multiplier scales the TOTAL, not the
        // per-block price (scaling 1/block would round away). The scaled
        // amount is charged, shown and stored as the claim's paid cost.
        long cost = WorldDifficulty.scale(
                WorldMath.claimCost(box, plugin.cfg.claimCostPerBlock),
                WorldDifficulty.claimCost());
        // One lock across validate -> event -> charge -> store: a listener
        // or a double-click can never slip a second purchase in between.
        synchronized (plugin.claimLock) {
            if (!validatePurchase(p, pos, box)) return true;
            ClaimCreateEvent event = new ClaimCreateEvent(p.getUniqueId(),
                    worldName, box.minX, box.minZ, box.maxX, box.maxZ, cost);
            Bukkit.getPluginManager().callEvent(event);
            if (event.isCancelled()) {
                plugin.sendMessage(p, "claim.cancelled");
                return true;
            }
            // A listener may have changed the world; re-validate pre-charge.
            if (!p.isOnline() || !validatePurchase(p, pos, box)) return true;
            if (cost > 0) {
                CoinMath.Result result = plugin.api.economy().removeCoins(
                        p.getUniqueId(), cost, "claim-buy");
                if (result != CoinMath.Result.OK) {
                    plugin.sendMessage(p, "claim.cant-afford",
                            "cost", CoinMath.format(cost),
                            "balance", CoinMath.format(
                                    plugin.api.economy().getBalance(p.getUniqueId())));
                    return true;
                }
            }
            WorldStore.Claim claim;
            try {
                claim = plugin.store.addClaim(p.getUniqueId(), worldName, box, cost);
                plugin.store.flushSync(); // claim row on disk: charge is sync too
            } catch (RuntimeException e) {
                // Charged but not stored: refund in full, never keep both.
                if (cost > 0) {
                    plugin.api.economy().addCoinsSync(p.getUniqueId(), cost,
                            "claim-buy-refund");
                }
                plugin.getLogger().warning("LotusWorld claim store failed for "
                        + p.getName() + ", refunded " + cost + ": " + e.getMessage());
                plugin.sendMessage(p, "claim.failed");
                return true;
            }
            pos[0] = null; pos[1] = null;
            plugin.playSound(p, "claim");
            plugin.sendMessage(p, "claim.bought",
                    "id", String.valueOf(claim.id),
                    "size", box.width() + "x" + box.depth(),
                    "area", CoinMath.format(box.area()),
                    "cost", CoinMath.format(cost),
                    "balance", CoinMath.format(plugin.api.economy()
                            .getBalance(p.getUniqueId())));
            return true;
        }
    }

    private boolean claimRemove(Player p) {
        synchronized (plugin.claimLock) {
            WorldStore.Claim c = claimAt(p.getLocation());
            if (c == null || !c.owner.equals(p.getUniqueId())) {
                plugin.sendMessage(p, "claim.remove-none"); return true;
            }
            // Refund is refund-percent of the STORED paid cost (the
            // difficulty-scaled amount actually charged at buy), never
            // recomputed at the current preset: a preset change between
            // buy and remove cannot inflate or shrink the refund.
            long refund = WorldMath.claimRefund(c.cost,
                    plugin.cfg.claimRefundPercent);
            // Refund only when this call actually removed the claim; the
            // old code ignored the result and could refund twice.
            if (!plugin.store.removeClaim(c.id)) {
                plugin.sendMessage(p, "claim.remove-none"); return true;
            }
            plugin.store.flushSync(); // deletion on disk before refund
            long paid = paidCoins(p.getUniqueId(), refund,
                    "claim-refund");
            plugin.sendMessage(p, "claim.removed",
                    "id", String.valueOf(c.id),
                    "refund", CoinMath.format(paid));
            return true;
        }
    }

    private boolean claimTrust(Player p, String[] args) {
        if (args.length < 2) {
            plugin.sendMessage(p, "claim.usage"); return true;
        }
        WorldStore.Claim c = claimAt(p.getLocation());
        if (c == null || !c.owner.equals(p.getUniqueId())) {
            plugin.sendMessage(p, "claim.trust-none"); return true;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        java.util.UUID targetId = target != null ? target.getUniqueId()
                : (plugin.api.players().getByName(args[1]) != null
                        ? plugin.api.players().getByName(args[1]).getUuid() : null);
        if (targetId == null) {
            plugin.sendMessage(p, "claim.trust-unknown", "name", args[1]);
            return true;
        }
        if (targetId.equals(p.getUniqueId())) {
            plugin.sendMessage(p, "claim.trust-self"); return true;
        }
        synchronized (plugin.claimLock) {
            if (c.trusted.contains(targetId)) {
                c.trusted.remove(targetId);
                plugin.sendMessage(p, "claim.untrusted", "name", args[1]);
            } else {
                if (c.trusted.size() >= plugin.cfg.claimTrustLimit) {
                    plugin.sendMessage(p, "claim.trust-limit",
                            "max", String.valueOf(plugin.cfg.claimTrustLimit));
                    return true;
                }
                c.trusted.add(targetId);
                plugin.sendMessage(p, "claim.trusted", "name", args[1]);
            }
            plugin.store.saveClaim(c);
        }
        return true;
    }

    // ---- RTP ----
    boolean rtp(Player p, boolean fromNpc) {
        WorldConfig cfg = plugin.cfg;
        if (!cfg.fRtp) {
            plugin.sendMessage(p, "feature-disabled"); return true;
        }
        if (plugin.rtpInProgress.contains(p.getUniqueId())) {
            plugin.sendMessage(p, "rtp.in-progress"); return true;
        }
        long now = System.currentTimeMillis();
        Long last = plugin.rtpCooldown.get(p.getUniqueId());
        long remaining = last == null ? 0 : WorldMath.cooldownRemaining(
                last, now, cfg.rtpCooldownSeconds * 1000L);
        if (remaining > 0 && !p.hasPermission("lotus.world.admin")) {
            long secs = WorldMath.cooldownSeconds(remaining);
            plugin.sendMessage(p, "rtp.cooldown",
                    "seconds", String.valueOf(secs),
                    "time", WorldMath.formatDuration(secs));
            return true;
        }
        World world = Bukkit.getWorld(cfg.rtpWorld);
        if (world == null) world = p.getWorld();
        if (cfg.rtpWorldBlacklist.contains(
                world.getName().toLowerCase(Locale.ROOT))) {
            plugin.sendMessage(p, "rtp.world-blacklisted",
                    "world", world.getName());
            return true;
        }
        final World targetWorld = world;
        final Location origin = p.getLocation().clone();
        plugin.rtpCooldown.put(p.getUniqueId(), now);
        plugin.rtpInProgress.add(p.getUniqueId());
        plugin.rtpToken.put(p.getUniqueId(), now);
        if (cfg.rtpWarmupSeconds > 0) {
            plugin.sendMessage(p, "rtp.warmup", "seconds",
                    String.valueOf(cfg.rtpWarmupSeconds));
            warmupRtp(p, targetWorld, origin, now,
                    cfg.rtpWarmupSeconds * 2, p.getHealth());
        } else {
            beginRtpSearch(p, targetWorld, origin);
        }
        return true;
    }

    /** Stand-still warmup: move >1 block or take damage = cancel,
     *  cooldown fully refunded (a cancel is not a failed search). */
    private void warmupRtp(final Player p, final World world,
            final Location origin, final long token, final int halfTicks,
            final double startHealth) {
        if (!Long.valueOf(token).equals(
                plugin.rtpToken.get(p.getUniqueId()))) return;
        if (!p.isOnline() || p.isDead()) { finishRtp(p, false, true); return; }
        Location at = p.getLocation();
        boolean moved = at.getWorld() != origin.getWorld()
                || at.distanceSquared(origin) > 1.0;
        if (moved || p.getHealth() < startHealth - 0.01) {
            finishRtp(p, false, true);
            plugin.sendMessage(p, "rtp.warmup-cancelled");
            return;
        }
        if (halfTicks <= 0) { beginRtpSearch(p, world, origin); return; }
        if (halfTicks % 2 == 0) {
            plugin.sendActionBar(p, "rtp.warmup-count", "seconds",
                    String.valueOf(halfTicks / 2));
        }
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            public void run() {
                warmupRtp(p, world, origin, token, halfTicks - 1,
                        startHealth);
            }
        }, 10L);
    }

    private void beginRtpSearch(Player p, World world, Location origin) {
        WorldConfig cfg = plugin.cfg;
        plugin.sendMessage(p, "rtp.searching",
                "world", world.getName(),
                "min", WorldMath.formatDistance(cfg.rtpMinRadius),
                "radius", WorldMath.formatDistance(cfg.rtpRadius));
        tryRtp(p, world, origin, 0);
    }

    private void tryRtp(final Player p, final World world, final Location origin,
                        final int attempt) {
        WorldConfig cfg = plugin.cfg;
        if (attempt >= cfg.rtpMaxAttempts) {
            finishRtp(p, false);
            long retry = Math.min(10L, cfg.rtpCooldownSeconds);
            plugin.sendMessage(p, "rtp.failed",
                    "attempts", String.valueOf(cfg.rtpMaxAttempts),
                    "retry", WorldMath.formatDuration(retry));
            return;
        }
        if (!p.isOnline()) {
            finishRtp(p, false);
            return;
        }
        final Long token = plugin.rtpToken.get(p.getUniqueId());
        if (token == null) { finishRtp(p, false); return; }
        plugin.sendActionBar(p, "rtp.progress",
                "bar", WorldMath.progressBar(
                        (attempt + 1) * 100 / cfg.rtpMaxAttempts, 10),
                "attempt", String.valueOf(attempt + 1),
                "max", String.valueOf(cfg.rtpMaxAttempts));
        Location center = cfg.rtpCenterOnSpawn
                ? world.getSpawnLocation() : origin;
        int[] point = WorldMath.rtpPointAttempt(random, center.getBlockX(),
                center.getBlockZ(), cfg.rtpMinRadius, cfg.rtpRadius, attempt);
        final int x = point[0], z = point[1];
        // Async chunk load; the callback is re-dispatched to the main
        // thread before touching blocks, teleporting or saving state.
        world.getChunkAtAsync(x >> 4, z >> 4, cfg.rtpGenerateChunks,
                new java.util.function.Consumer<org.bukkit.Chunk>() {
            public void accept(final org.bukkit.Chunk chunk) {
                if (Bukkit.isPrimaryThread()) {
                    applyRtp(p, world, origin, attempt, x, z, chunk, token);
                } else {
                    Bukkit.getScheduler().runTask(plugin, new Runnable() {
                        public void run() {
                            applyRtp(p, world, origin, attempt, x, z, chunk,
                                    token);
                        }
                    });
                }
            }
        });
    }

    private void finishRtp(Player p, boolean success) {
        finishRtp(p, success, false);
    }

    private void finishRtp(Player p, boolean success, boolean refund) {
        plugin.rtpInProgress.remove(p.getUniqueId());
        plugin.rtpToken.remove(p.getUniqueId());
        if (refund) {
            plugin.rtpCooldown.remove(p.getUniqueId());
        } else if (!success) {
            // Failed search still generated/loaded up to max-attempts
            // chunks: keep a short retry delay (10s) instead of a free
            // immediate re-roll, without eating the full cooldown.
            long fullMs = plugin.cfg.rtpCooldownSeconds * 1000L;
            long retryMs = Math.min(10000L, fullMs);
            plugin.rtpCooldown.put(p.getUniqueId(),
                    System.currentTimeMillis() - (fullMs - retryMs));
        }
    }

    private void applyRtp(Player p, World world, Location origin, int attempt,
                          int x, int z, org.bukkit.Chunk chunk, Long token) {
        WorldConfig cfg = plugin.cfg;
        // Quit/rejoin during the search invalidates the old search.
        if (!token.equals(plugin.rtpToken.get(p.getUniqueId()))) return;
        if (!p.isOnline() || p.isDead()) {
            finishRtp(p, false);
            return;
        }
        if (chunk == null || Bukkit.getWorld(world.getName()) == null) {
            tryRtp(p, world, origin, attempt + 1);
            return;
        }
        Biome biome = world.getBiome(x, z);
        String biomeName = biome == null ? "" : biome.name()
                .toUpperCase(Locale.ROOT);
        if (cfg.rtpBiomeBlacklist.contains(biomeName)
                || (!cfg.rtpBiomeWhitelist.isEmpty()
                        && !cfg.rtpBiomeWhitelist.contains(biomeName))) {
            tryRtp(p, world, origin, attempt + 1); return;
        }
        int y = world.getHighestBlockYAt(x, z);
        Block ground = world.getBlockAt(x, y, z);
        Block feet = world.getBlockAt(x, y + 1, z);
        Block head = world.getBlockAt(x, y + 2, z);
        String groundName = ground.getType().name()
                .toUpperCase(Locale.ROOT);
        if (ground.isLiquid() || !ground.getType().isSolid()
                || feet.getType().isSolid() || head.getType().isSolid()
                || feet.isLiquid() || head.isLiquid()
                || WorldMath.unsafeRtpGround(groundName)
                || cfg.rtpGroundBlacklist.contains(groundName)) {
            tryRtp(p, world, origin, attempt + 1); return;
        }
        // Cliff edge / steep slope: neighbours 2 blocks out must be
        // within max-slope of the landing height.
        int[] neighbours = {
            world.getHighestBlockYAt(x + 2, z),
            world.getHighestBlockYAt(x - 2, z),
            world.getHighestBlockYAt(x, z + 2),
            world.getHighestBlockYAt(x, z - 2) };
        if (!WorldMath.rtpSlopeOk(y, neighbours, cfg.rtpMaxSlope)) {
            tryRtp(p, world, origin, attempt + 1); return;
        }
        Location destination = new Location(world, x + 0.5, y + 1, z + 0.5,
                p.getLocation().getYaw(), 0);
        if (cfg.rtpAvoidLobby && plugin.inLobby(destination)) {
            tryRtp(p, world, origin, attempt + 1); return;
        }
        if (cfg.rtpAvoidClaims && claimAt(destination) != null) {
            tryRtp(p, world, origin, attempt + 1); return;
        }
        if (cfg.rtpAvoidPlayersRadius > 0) {
            double r2 = (double) cfg.rtpAvoidPlayersRadius
                    * cfg.rtpAvoidPlayersRadius;
            for (Player other : world.getPlayers()) {
                if (!other.equals(p) && other.getLocation()
                        .distanceSquared(destination) < r2) {
                    tryRtp(p, world, origin, attempt + 1); return;
                }
            }
        }
        WorldStore.State state = plugin.store.state(p.getUniqueId());
        state.back = LotusWorldPlugin.fromLocation(origin);
        state.backSetAt = System.currentTimeMillis();
        plugin.store.saveState(p.getUniqueId());
        p.setFallDistance(0);
        p.setVelocity(new org.bukkit.util.Vector(0, 0, 0));
        p.teleport(destination);
        finishRtp(p, true);
        plugin.playSound(p, "rtp");
        plugin.sendConfiguredTitle(p, "rtp");
        double dx = x - origin.getBlockX(), dz = z - origin.getBlockZ();
        plugin.sendMessage(p, "rtp.done",
                "x", String.valueOf(x),
                "y", String.valueOf(y + 1),
                "z", String.valueOf(z),
                "biome", WorldMath.prettyBiome(biomeName),
                "distance", WorldMath.formatDistance(Math.hypot(dx, dz)),
                "direction", WorldMath.direction8(dx, dz));
    }

    // ---- homes / back / tpa ----
    static int homeLimit(LotusWorldPlugin plugin, Player p) {
        List<String> perms = new ArrayList<String>();
        List<Integer> limits = new ArrayList<Integer>();
        for (Map.Entry<String, Integer> e : plugin.cfg.homeLimits.entrySet()) {
            perms.add("lotus.homes." + e.getKey());
            limits.add(e.getValue());
        }
        boolean[] has = new boolean[perms.size()];
        int[] lim = new int[limits.size()];
        for (int i = 0; i < perms.size(); i++) {
            has[i] = p.hasPermission(perms.get(i));
            lim[i] = limits.get(i);
        }
        return WorldMath.homeLimit(has, lim, plugin.cfg.homesDefaultLimit);
    }

    private int homeLimit(Player p) { return homeLimit(plugin, p); }

    private boolean setHome(Player p, String[] args) {
        String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "home";
        if (!WorldMath.validHomeName(name, plugin.cfg.homeNameMaxLength)) {
            plugin.sendMessage(p, "home.invalid-name", "name", name);
            return true;
        }
        String worldName = p.getWorld().getName();
        if (plugin.cfg.homesWorldBlacklist.contains(
                worldName.toLowerCase(Locale.ROOT))) {
            plugin.sendMessage(p, "home.world-blacklisted", "world", worldName);
            return true;
        }
        if (!plugin.cfg.homesAllowInLobby && plugin.inLobby(p.getLocation())) {
            plugin.sendMessage(p, "home.lobby-blocked"); return true;
        }
        Map<String, WorldStore.Loc> homes = plugin.store.homes(p.getUniqueId());
        if (!homes.containsKey(name) && homes.size() >= homeLimit(p)) {
            plugin.sendMessage(p, "home.limit",
                    "limit", String.valueOf(homeLimit(p)));
            return true;
        }
        plugin.store.saveHome(p.getUniqueId(), name,
                LotusWorldPlugin.fromLocation(p.getLocation()));
        plugin.sendMessage(p, "home.set", "name", name);
        return true;
    }

    private boolean home(Player p, String[] args) {
        String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "home";
        WorldStore.Loc loc = plugin.store.homes(p.getUniqueId()).get(name);
        Location target = LotusWorldPlugin.toLocation(loc);
        if (target == null) {
            plugin.sendMessage(p, "home.missing", "name", name); return true;
        }
        long now = System.currentTimeMillis();
        Long last = plugin.homeCooldown.get(p.getUniqueId());
        long remaining = last == null ? 0 : WorldMath.cooldownRemaining(
                last, now, plugin.cfg.homeCooldownSeconds * 1000L);
        if (remaining > 0 && !p.hasPermission("lotus.world.admin")) {
            plugin.sendMessage(p, "home.cooldown", "seconds",
                    String.valueOf(WorldMath.cooldownSeconds(remaining)));
            return true;
        }
        plugin.homeCooldown.put(p.getUniqueId(), now);
        p.teleport(target);
        plugin.playSound(p, "home");
        plugin.sendMessage(p, "home.teleported", "name", name);
        return true;
    }

    private boolean delHome(Player p, String[] args) {
        String name = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "home";
        if (!plugin.store.homes(p.getUniqueId()).containsKey(name)) {
            plugin.sendMessage(p, "home.missing", "name", name); return true;
        }
        plugin.store.saveHome(p.getUniqueId(), name, null);
        plugin.sendMessage(p, "home.deleted", "name", name);
        return true;
    }

    private boolean back(Player p, boolean rtpBack) {
        long now = System.currentTimeMillis();
        Long last = plugin.backCooldown.get(p.getUniqueId());
        long remaining = last == null ? 0 : WorldMath.cooldownRemaining(
                last, now, plugin.cfg.backCooldownSeconds * 1000L);
        if (remaining > 0 && !p.hasPermission("lotus.world.admin")) {
            plugin.sendMessage(p, "back.cooldown", "seconds",
                    String.valueOf(WorldMath.cooldownSeconds(remaining)));
            return true;
        }
        WorldStore.State state = plugin.store.state(p.getUniqueId());
        Location target = LotusWorldPlugin.toLocation(state.back);
        if (target == null) {
            plugin.sendMessage(p, "back.none"); return true;
        }
        if (plugin.cfg.backExpireSeconds > 0 && state.backSetAt > 0
                && now - state.backSetAt
                        > plugin.cfg.backExpireSeconds * 1000L) {
            plugin.sendMessage(p, "back.expired"); return true;
        }
        plugin.backCooldown.put(p.getUniqueId(), now);
        p.teleport(target);
        plugin.playSound(p, "back");
        plugin.sendMessage(p, "back.done");
        return true;
    }

    private boolean tpa(Player p, String[] args) {
        if (args.length < 1) {
            plugin.sendMessage(p, "tpa.usage"); return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || target.equals(p)) {
            plugin.sendMessage(p, "tpa.unknown", "name", args[0]); return true;
        }
        long now = System.currentTimeMillis();
        Long last = plugin.tpaCooldown.get(p.getUniqueId());
        long remaining = last == null ? 0 : WorldMath.cooldownRemaining(
                last, now, plugin.cfg.tpaCooldownSeconds * 1000L);
        if (remaining > 0 && !p.hasPermission("lotus.world.admin")) {
            plugin.sendMessage(p, "tpa.cooldown", "seconds",
                    String.valueOf(WorldMath.cooldownSeconds(remaining)));
            return true;
        }
        plugin.tpaCooldown.put(p.getUniqueId(), now);
        plugin.tpaFrom.put(target.getUniqueId(), p.getUniqueId());
        plugin.tpaAt.put(target.getUniqueId(), now);
        plugin.sendMessage(p, "tpa.sent", "name", target.getName());
        plugin.playSound(target, "tpa");
        plugin.sendMessage(target, "tpa.received", "name", p.getName());
        return true;
    }

    private boolean tpAccept(Player p) {
        java.util.UUID from = plugin.tpaFrom.remove(p.getUniqueId());
        Long at = plugin.tpaAt.remove(p.getUniqueId());
        long timeout = plugin.cfg.tpaTimeoutSeconds * 1000L;
        Player requester = from == null ? null : Bukkit.getPlayer(from);
        if (requester == null || at == null
                || System.currentTimeMillis() - at > timeout) {
            plugin.sendMessage(p, "tpa.none"); return true;
        }
        requester.teleport(p.getLocation());
        plugin.playSound(requester, "tpa");
        plugin.sendMessage(p, "tpa.accepted", "name", requester.getName());
        plugin.sendMessage(requester, "tpa.teleported", "name", p.getName());
        return true;
    }

    private boolean tpDeny(Player p) {
        java.util.UUID from = plugin.tpaFrom.remove(p.getUniqueId());
        plugin.tpaAt.remove(p.getUniqueId());
        Player requester = from == null ? null : Bukkit.getPlayer(from);
        plugin.sendMessage(p, "tpa.denied");
        if (requester != null) plugin.sendMessage(requester, "tpa.denied-by",
                "name", p.getName());
        return true;
    }

    // ---- daily (own streak; Skills login streak is separate, documented) ----
    private boolean daily(Player p) {
        long today = LocalDate.now(plugin.cfg.dailyZone).toEpochDay();
        WorldStore.State state = plugin.store.state(p.getUniqueId());
        int streak = WorldMath.nextStreak(state.lastDailyDay, today, state.dailyStreak);
        if (streak < 0) {
            plugin.sendMessage(p, "daily.already",
                    "streak", String.valueOf(state.dailyStreak));
            return true;
        }
        // Reward table is the normal preset; scale by the difficulty
        // coins multiplier. Message below shows the scaled amount paid.
        long reward = WorldDifficulty.scale(
                WorldMath.dailyRewardTable(plugin.cfg.dailyRewardsTable,
                        plugin.cfg.dailyRewards, streak),
                WorldDifficulty.coins());
        // Mark claimed before paying: a crash between the two loses the
        // reward, it can never pay twice.
        state.lastDailyDay = today;
        state.dailyStreak = streak;
        plugin.store.saveState(p.getUniqueId());
        plugin.store.flushSync(); // claim mark on disk before paying
        long paid = paidCoins(p.getUniqueId(), reward, "daily");
        plugin.playSound(p, "daily");
        plugin.sendConfiguredTitle(p, "daily");
        plugin.sendMessage(p, "daily.claimed",
                "streak", String.valueOf(streak),
                "reward", CoinMath.format(paid));
        if (reward > paid) {
            plugin.sendMessage(p, "daily.purse-clamped",
                    "coins", CoinMath.format(reward - paid));
        }
        return true;
    }
}
