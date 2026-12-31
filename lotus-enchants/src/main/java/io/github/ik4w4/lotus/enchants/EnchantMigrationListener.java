package io.github.ik4w4.lotus.enchants;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;

import java.util.UUID;

/**
 * Join migration for removed enchants (Telekinesis, Magnet, Bank)
 * plus item-lore refresh. Migration runs a second after join so
 * the Core economy profile is loaded before the refund is paid; a
 * player who leaves first simply migrates on the next join
 * (nothing was stripped). Also run for players already online
 * when the plugin enables (reload), so no one keeps a removed
 * enchant until their next relog. The scan, refund and strip live
 * in EnchantsService.migrateRemovedEnchants; surviving gear is
 * then relored to the current lore block.
 *
 * Lore also refreshes when an inventory opens (chest / ender
 * chest gear relores as it is seen) and after any inventory click
 * (next tick, never mid-click, so item movement is undisturbed).
 * Relore is a no-op when the block is already current.
 */
final class EnchantMigrationListener implements Listener {
    private final LotusEnchantsPlugin plugin;
    private final EnchantsService service;

    EnchantMigrationListener(LotusEnchantsPlugin plugin,
                             EnchantsService service) {
        this.plugin = plugin;
        this.service = service;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        schedule(event.getPlayer());
    }

    /** Migrate everyone already online (plugin enable / reload). */
    void migrateOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            schedule(p);
        }
    }

    private void schedule(Player p) {
        final UUID id = p.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            public void run() {
                Player online = Bukkit.getPlayer(id);
                if (online != null && online.isOnline()
                        && service.migrateRemovedEnchants(online)) {
                    service.reloreCarried(online);
                }
            }
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player)) return;
        final Player p = (Player) event.getPlayer();
        final Inventory top = event.getInventory();
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (!p.isOnline()) return;
                service.reloreInventory(top);
                service.reloreCarried(p);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player)) return;
        final Player p = (Player) event.getWhoClicked();
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (!p.isOnline()) return;
                service.reloreCarried(p);
                if (p.getOpenInventory() != null) {
                    service.reloreInventory(
                            p.getOpenInventory().getTopInventory());
                }
            }
        });
    }
}
