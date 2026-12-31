package io.github.ik4w4.lotus.pets;

import org.bukkit.entity.LivingEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.persistence.PersistentDataType;

/** Pet protection, death respawn, join recall (moved from LotusShop). */
public final class PetListeners implements Listener {
    private final PetService service;

    public PetListeners(PetService service) { this.service = service; }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (victim.getPersistentDataContainer()
                .has(PetService.PET_KEY, PersistentDataType.STRING)) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            service.petDied(victim);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        service.onPetDamage(event);
    }

    /** Cosmetic pets cannot die: cancel every damage cause. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnyDamage(
            org.bukkit.event.entity.EntityDamageEvent event) {
        service.onPetDamage(event);
    }

    /**
     * Cosmetic pets take no direct interaction at all, owner
     * included: bucketing an axolotl/fish pet mints a sellable
     * bucket per call, an amethyst shard duplicates a dancing
     * allay, and milk/shear/stew/honey/ride/storage interactions
     * farm or swallow items. Control is GUI + commands only.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetInteract(PlayerInteractEntityEvent event) {
        if (PetMath.interactCancelled(
                service.isPet(event.getRightClicked()))) {
            event.setCancelled(true);
            // Cosmetic only: hearts + sound for the owner.
            service.friendlyInteract(event.getPlayer(),
                    event.getRightClicked());
        }
    }

    /** At-entity variant (armor-stand style clicks) same guard. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetInteractAt(
            org.bukkit.event.player.PlayerInteractAtEntityEvent event) {
        if (PetMath.interactCancelled(
                service.isPet(event.getRightClicked()))) {
            event.setCancelled(true);
            service.friendlyInteract(event.getPlayer(),
                    event.getRightClicked());
        }
    }

    /** Nothing targets a cosmetic pet (no mob aggro on pets). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetTarget(
            org.bukkit.event.entity.EntityTargetEvent event) {
        if (service.isPet(event.getTarget())) {
            event.setCancelled(true);
        }
    }

    /** Pets never breed, even if a flag is ever lost. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetBreed(
            org.bukkit.event.entity.EntityBreedEvent event) {
        if (service.isPet(event.getEntity())
                || service.isPet(event.getMother())
                || service.isPet(event.getFather())) {
            event.setCancelled(true);
        }
    }

    /** Fishing rod cannot pull a pet. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetFish(
            org.bukkit.event.player.PlayerFishEvent event) {
        if (service.isPet(event.getCaught())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPetLeash(PlayerLeashEntityEvent event) {
        if (PetMath.leashCancelled(
                service.isPet(event.getEntity()))) {
            event.setCancelled(true);
        }
    }

    /** Blacklisted world: pet stays behind; allowed world: recall. */
    @EventHandler
    public void onWorldChange(
            org.bukkit.event.player.PlayerChangedWorldEvent event) {
        org.bukkit.entity.Player player = event.getPlayer();
        if (!service.featureOn(player)) {
            service.dismissPet(player, false);
        } else {
            service.onJoin(player);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.onJoin(event.getPlayer());
    }

    /** Pet left in an unloaded chunk must not duplicate on recall. */
    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        service.onChunkLoad(event.getChunk());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        service.onQuit(event.getPlayer());
    }
}
