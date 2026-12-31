package io.github.ik4w4.lotus.chance;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Crate-key protection + join/quit pending handling. */
public final class ChanceListeners implements Listener {
    private final LotusChancePlugin plugin;
    private final ChanceService service;

    public ChanceListeners(LotusChancePlugin plugin, ChanceService service) {
        this.plugin = plugin; this.service = service;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.onJoin(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.onQuit(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKeyPlace(BlockPlaceEvent event) {
        if (!service.isAnyKey(event.getItemInHand())) return;
        event.setCancelled(true);
        service.send(event.getPlayer(), "crate-key-unplaceable");
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKeyInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!service.isAnyKey(event.getItem())) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            plugin.openCrateHub(event.getPlayer());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKeyInteractEntity(PlayerInteractEntityEvent event) {
        ItemStack hand = event.getHand() == EquipmentSlot.OFF_HAND
                ? event.getPlayer().getInventory().getItemInOffHand()
                : event.getPlayer().getInventory().getItemInMainHand();
        if (service.isAnyKey(hand)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onKeyArmorStand(PlayerArmorStandManipulateEvent event) {
        if (service.isAnyKey(event.getPlayerItem())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onKeyAnvil(PrepareAnvilEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (service.isAnyKey(item)) { event.setResult(null); return; }
        }
    }

    @EventHandler
    public void onKeyCraft(PrepareItemCraftEvent event) {
        for (ItemStack item : event.getInventory().getMatrix()) {
            if (service.isAnyKey(item)) {
                event.getInventory().setResult(null); return;
            }
        }
    }

    @EventHandler
    public void onKeySmithing(PrepareSmithingEvent event) {
        for (ItemStack item : event.getInventory().getContents()) {
            if (service.isAnyKey(item)) { event.setResult(null); return; }
        }
    }
}
