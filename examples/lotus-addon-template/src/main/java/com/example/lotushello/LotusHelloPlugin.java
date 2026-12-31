package com.example.lotushello;

import io.github.ik4w4.lotus.core.api.LotusAPI;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.api.LotusSubcommand;
import io.github.ik4w4.lotus.core.api.event.CoinsChangeEvent;
import io.github.ik4w4.lotus.core.api.event.LevelUpEvent;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Minimal Lotus addon template. Shows the whole contract:
 * depend on LotusCore in plugin.yml, register a /lotus subcommand
 * through the router, announce the module for /lotus version, use the
 * economy, and listen to Core events. Copy this folder, rename the
 * package/class/plugin, and build against the LotusCore jar of the
 * tier you target (classic 1.16.5-1.20.4, modern 1.20.5+).
 */
public final class LotusHelloPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        // plugin.yml declares depend: [LotusCore], so the API is live.
        LotusCoreApi api = LotusAPI.get();
        if (api == null) {
            getLogger().severe("LotusCore API unavailable; disabling.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        if (LotusAPI.API_VERSION_MAJOR != 1) {
            getLogger().warning("Built for Lotus API 1.x, server has "
                    + LotusAPI.API_VERSION + "; continuing anyway.");
        }

        // /lotus hello - the primary command form. The permission is
        // checked by the router and filters /lotus help + tab-complete.
        api.registerSubcommand("hello", "lotus.use",
                "/lotus hello [coins]", "greeting and your purse", false,
                new LotusSubcommand() {
                    @Override
                    public boolean execute(CommandSender sender, String[] args) {
                        return hello(sender, args);
                    }

                    @Override
                    public List<String> complete(CommandSender sender,
                                                 String[] args) {
                        return args.length <= 1
                                ? new ArrayList<String>(
                                        Arrays.asList("coins"))
                                : new ArrayList<String>();
                    }
                });

        // Shown by /lotus version.
        api.registerModule(getName(), getDescription().getVersion());

        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("LotusHello enabled. Try /lotus hello");
    }

    @Override
    public void onDisable() {
        LotusCoreApi api = LotusAPI.get();
        if (api != null) {
            api.unregisterSubcommand("hello");
        }
    }

    /** /lotus hello [coins]: greeting, plus purse when asked. */
    private boolean hello(CommandSender sender, String[] args) {
        LotusCoreApi api = LotusAPI.get();
        if (api == null) {
            sender.sendMessage(Text.color("&cLotusCore is not enabled."));
            return true;
        }
        sender.sendMessage(Text.render(
                "&5✦ &7Hello, &f{player}&7! Difficulty: &f{difficulty}",
                "player", sender.getName(),
                "difficulty", api.difficulty().preset));
        if (args.length >= 1 && args[0].equalsIgnoreCase("coins")) {
            if (!(sender instanceof Player)) {
                sender.sendMessage(Text.color(
                        "&cOnly players have a purse."));
                return true;
            }
            Player player = (Player) sender;
            long balance = api.economy().getBalance(player.getUniqueId());
            sender.sendMessage(Text.render(
                    "&7Purse: &6{amount} {currency} &8(Level {level})",
                    "amount", CoinMath.format(balance),
                    "currency", api.currencyName(),
                    "level", api.level().getLevel(player.getUniqueId())));
        }
        return true;
    }

    /** Example economy listener: log big balance changes. */
    @EventHandler
    public void onCoinsChange(CoinsChangeEvent event) {
        if (Math.abs(event.getDelta()) >= 10000L) {
            getLogger().info("Big coin change for " + event.getPlayer()
                    + ": " + event.getOldCoins() + " -> "
                    + event.getNewCoins() + " (" + event.getReason() + ")");
        }
        // event.setCancelled(true) would abort the change entirely.
    }

    /** Example level listener: fires once per level crossed. */
    @EventHandler
    public void onLevelUp(LevelUpEvent event) {
        getLogger().info(event.getPlayer() + " reached Lotus Level "
                + event.getNewLevel());
    }
}
