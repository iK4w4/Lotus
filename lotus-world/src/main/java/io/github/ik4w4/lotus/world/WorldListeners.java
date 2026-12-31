package io.github.ik4w4.lotus.world;

import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.world.api.event.LobbyJoinEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleDamageEvent;
import org.bukkit.event.player.PlayerShearEntityEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.block.BlockDispenseEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.Directional;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Projectile;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.projectiles.ProjectileSource;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;

/** Lobby + claim protection, NPC clicks, boss tracking, chat format, death messages. */
public final class WorldListeners implements Listener {
    private final java.util.Set<UUID> welcomed = java.util.Collections.synchronizedSet(new java.util.HashSet<UUID>());
    private final java.util.Map<UUID, Long> lastDeny =
            new java.util.concurrent.ConcurrentHashMap<UUID, Long>();
    private final LotusWorldPlugin plugin;
    private final WorldCommands commands;

    public WorldListeners(LotusWorldPlugin plugin) {
        this.plugin = plugin;
        this.commands = new WorldCommands(plugin);
    }

    private boolean claimBypass(Player p) {
        return plugin.cfg.claimAdminBypass
                && (p.hasPermission("lotus.world.admin")
                        || p.hasPermission("lotus.claim.bypass"));
    }

    private boolean canBuild(Player p, Location loc) {
        if (plugin.inLobby(loc)) return plugin.lobbyBypass(p);
        if (!plugin.cfg.fClaim) return true;
        WorldStore.Claim claim = commands.claimAt(loc);
        if (claim == null) return true;
        if (claimBypass(p)) return true;
        return claim.owner.equals(p.getUniqueId())
                || claim.trusted.contains(p.getUniqueId());
    }

    /** Protected-land feedback, throttled: holding break/place/
     *  attack must not spam the same line every event. */
    private void deny(Player p, Location loc) {
        long now = System.currentTimeMillis();
        Long last = lastDeny.get(p.getUniqueId());
        if (last != null && now - last.longValue() < 2000L) return;
        lastDeny.put(p.getUniqueId(), Long.valueOf(now));
        plugin.sendMessage(p, plugin.inLobby(loc)
                ? "lobby.protected" : "claim.protected");
    }

    /** Lobby action gate: true when this action is blocked in the lobby. */
    private boolean lobbyBlocks(Player p, Location loc, boolean protectionOn) {
        return protectionOn && plugin.inLobby(loc) && !plugin.lobbyBypass(p);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Location loc = e.getBlock().getLocation();
        if (plugin.inLobby(loc) && !plugin.cfg.protBreak) return;
        if (!canBuild(e.getPlayer(), loc)) {
            e.setCancelled(true); deny(e.getPlayer(), loc);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        // Cancelled placement does not consume the item (vanilla), no refund.
        Location loc = e.getBlock().getLocation();
        if (plugin.inLobby(loc) && !plugin.cfg.protPlace) return;
        if (!canBuild(e.getPlayer(), loc)) {
            e.setCancelled(true); deny(e.getPlayer(), loc);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) return;
        // Pressure plates / tripwire in lobby and claims keep working,
        // but jumping on farmland tramples it: that stays protected.
        if (e.getAction() == Action.PHYSICAL) {
            if (e.getClickedBlock().getType() == Material.FARMLAND
                    && !canBuild(e.getPlayer(),
                            e.getClickedBlock().getLocation())) {
                e.setCancelled(true);
            }
            return;
        }
        Location loc = e.getClickedBlock().getLocation();
        if (plugin.inLobby(loc) && !plugin.cfg.protInteract) return;
        if (!canBuild(e.getPlayer(), loc)) {
            e.setCancelled(true); deny(e.getPlayer(), loc);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        // Fluid lands on the clicked face, not in the clicked block:
        // check both, or lava can be poured one block into a claim
        // from outside it.
        Location loc = e.getBlock().getLocation();
        Location dest = e.getBlock().getRelative(e.getBlockFace())
                .getLocation();
        if (plugin.inLobby(loc) && plugin.inLobby(dest)
                && !plugin.cfg.protBucket) return;
        if (!canBuild(e.getPlayer(), loc)
                || !canBuild(e.getPlayer(), dest)) {
            e.setCancelled(true); deny(e.getPlayer(), dest);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        Location loc = e.getBlock().getLocation();
        if (plugin.inLobby(loc) && !plugin.cfg.protBucket) return;
        if (!canBuild(e.getPlayer(), loc)) {
            e.setCancelled(true); deny(e.getPlayer(), loc);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        if (plugin.lobbyManager.isHologram(e.getEntity())) {
            e.setCancelled(true); return;
        }
        if (plugin.npcIdByEntity.containsKey(e.getEntity().getUniqueId())) {
            e.setCancelled(true); return;
        }
        // The Lotus boss is a server-wide fight wherever it was
        // summoned: lobby mob-damage / claim build rules must not
        // make it unkillable (or harmless) inside protected land.
        if (e.getEntity() instanceof LivingEntity
                && plugin.bossService.isBoss((LivingEntity) e.getEntity())) {
            return;
        }
        if (e.getDamager() instanceof LivingEntity
                && plugin.bossService.isBoss((LivingEntity) e.getDamager())) {
            return;
        }
        Location loc = e.getEntity().getLocation();
        Player damager = null;
        if (e.getDamager() instanceof Player) {
            damager = (Player) e.getDamager();
        } else if (e.getDamager() instanceof org.bukkit.entity.Projectile
                && ((org.bukkit.entity.Projectile) e.getDamager()).getShooter()
                        instanceof Player) {
            damager = (Player) ((org.bukkit.entity.Projectile) e.getDamager())
                    .getShooter();
        }
        if (damager != null) {
            if (e.getEntity() instanceof Player) {
                if (lobbyBlocks(damager, loc, plugin.cfg.protPvp)) {
                    e.setCancelled(true); deny(damager, loc); return;
                }
                if (plugin.cfg.fClaim && !plugin.cfg.claimPvpAllowed
                        && commands.claimAt(loc) != null && !claimBypass(damager)) {
                    e.setCancelled(true);
                    deny(damager, loc);
                }
                return;
            }
            if (lobbyBlocks(damager, loc, plugin.cfg.protMobDamage)) {
                e.setCancelled(true); deny(damager, loc); return;
            }
            if (!canBuild(damager, loc)) {
                e.setCancelled(true); deny(damager, loc);
            }
            return;
        }
        // Mob / projectile / explosion damage with no player damager.
        if (plugin.inLobby(loc) && plugin.cfg.protMobDamage) {
            e.setCancelled(true);
            return;
        }
        if (plugin.cfg.fClaim) {
            WorldStore.Claim claim = commands.claimAt(loc);
            if (claim == null) return;
            // A player-primed TNT whose owner may build here is fine;
            // anyone else's explosion/mob must not kill claim animals
            // or (when claim PvP is off) players inside the claim.
            Player source = null;
            if (e.getDamager() instanceof org.bukkit.entity.TNTPrimed
                    && ((org.bukkit.entity.TNTPrimed) e.getDamager())
                            .getSource() instanceof Player) {
                source = (Player) ((org.bukkit.entity.TNTPrimed)
                        e.getDamager()).getSource();
            }
            if (source != null && canBuild(source, loc)) return;
            boolean explosion = e.getCause()
                    == EntityDamageEvent.DamageCause.ENTITY_EXPLOSION
                    || e.getCause()
                    == EntityDamageEvent.DamageCause.BLOCK_EXPLOSION;
            if (!(e.getEntity() instanceof Player)) {
                e.setCancelled(true);
            } else if (explosion && !plugin.cfg.claimPvpAllowed
                    && (source == null || !claimBypass(source))) {
                e.setCancelled(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEnvironmentDamage(EntityDamageEvent e) {
        if (e instanceof EntityDamageByEntityEvent) return;
        if (!(e.getEntity() instanceof Player)) return;
        if (!plugin.inLobby(e.getEntity().getLocation())) return;
        EntityDamageEvent.DamageCause cause = e.getCause();
        if (cause == EntityDamageEvent.DamageCause.FALL
                && plugin.cfg.protFall) {
            e.setCancelled(true);
        } else if (plugin.cfg.protEnvironment
                && cause != EntityDamageEvent.DamageCause.VOID) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (e.getEntity() instanceof Player && plugin.cfg.protHunger
                && plugin.inLobby(e.getEntity().getLocation())
                && e.getFoodLevel() < ((Player) e.getEntity()).getFoodLevel()) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (lobbyBlocks(e.getPlayer(), e.getPlayer().getLocation(),
                plugin.cfg.protItemDrop)) {
            e.setCancelled(true);
            deny(e.getPlayer(), e.getPlayer().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        Player p = (Player) e.getEntity();
        if (lobbyBlocks(p, e.getEntity().getLocation(),
                plugin.cfg.protItemPickup)) {
            e.setCancelled(true);
            return;
        }
        // Dropped items inside a claim belong to the claim: only
        // owner/trusted/bypass may pick them up.
        if (plugin.cfg.fClaim
                && commands.claimAt(e.getItem().getLocation()) != null
                && !canBuild(p, e.getItem().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCreatureSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.CUSTOM) return;
        if (plugin.cfg.protMobSpawn && plugin.inLobby(e.getLocation())) {
            e.setCancelled(true); return;
        }
        if (plugin.cfg.fClaim && plugin.cfg.claimBlockMobSpawn
                && commands.claimAt(e.getLocation()) != null) {
            e.setCancelled(true);
        }
    }

    private boolean explosionProtected(Location loc) {
        if (plugin.cfg.protExplosions && plugin.inLobby(loc)) return true;
        return plugin.cfg.fClaim && plugin.cfg.claimExplosionProtection
                && commands.claimAt(loc) != null;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (plugin.cfg.protExplosions && plugin.inLobby(e.getLocation())) {
            e.setCancelled(true); return;
        }
        e.blockList().removeIf(block -> explosionProtected(block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (plugin.cfg.protExplosions
                && plugin.inLobby(e.getBlock().getLocation())) {
            e.setCancelled(true); return;
        }
        e.blockList().removeIf(block -> explosionProtected(block.getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) {
        if (pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) {
        if (pistonBlocked(e.getBlock(), e.getBlocks(), e.getDirection())) {
            e.setCancelled(true);
        }
    }

    /**
     * Piston, every moved block AND each moved block's destination (the
     * old check missed the destination, so blocks could be pushed one
     * step into a claim/lobby) must stay out of protected land. A piston
     * fully inside one claim may still work inside that same claim.
     */
    private boolean pistonBlocked(Block piston, java.util.List<Block> moved,
                                  org.bukkit.block.BlockFace direction) {
        if (plugin.cfg.protPistons && plugin.inLobby(piston.getLocation())) {
            return true;
        }
        if (!plugin.cfg.fClaim || !plugin.cfg.claimPistonProtection) {
            return movedIntoLobby(moved, direction);
        }
        int buffer = plugin.cfg.claimPistonBuffer;
        if (nearOthersClaim(piston.getLocation(), buffer)) return true;
        for (Block block : moved) {
            if (plugin.cfg.protPistons && plugin.inLobby(block.getLocation())) {
                return true;
            }
            if (nearOthersClaim(block.getLocation(), buffer)) return true;
            Block destination = block.getRelative(direction);
            if (plugin.cfg.protPistons
                    && plugin.inLobby(destination.getLocation())) return true;
            if (nearOthersClaim(destination.getLocation(), buffer)) return true;
        }
        return false;
    }

    private boolean movedIntoLobby(java.util.List<Block> moved,
                                   org.bukkit.block.BlockFace direction) {
        if (!plugin.cfg.protPistons) return false;
        for (Block block : moved) {
            if (plugin.inLobby(block.getLocation())
                    || plugin.inLobby(block.getRelative(direction).getLocation())) {
                return true;
            }
        }
        return false;
    }

    /** Piston near any claim it does not fully sit inside is blocked (buffer). */
    private boolean nearOthersClaim(Location loc, int buffer) {
        if (loc.getWorld() == null) return false;
        WorldStore.Claim inside = commands.claimAt(loc);
        for (WorldStore.Claim c : plugin.store.claimsNear(
                loc.getWorld().getName(), loc.getBlockX(),
                loc.getBlockZ(), buffer)) {
            if (inside != null && inside.id == c.id) continue;
            if (c.box.withinBuffer(loc.getBlockX(), loc.getBlockZ(), buffer)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFluidFlow(BlockFromToEvent e) {
        Location from = e.getBlock().getLocation();
        Location to = e.getToBlock().getLocation();
        if (plugin.cfg.protFluid && plugin.inLobby(to)
                && !plugin.inLobby(from)) {
            e.setCancelled(true); return;
        }
        if (plugin.cfg.fClaim && plugin.cfg.claimFluidProtection) {
            WorldStore.Claim toClaim = commands.claimAt(to);
            if (toClaim != null) {
                WorldStore.Claim fromClaim = commands.claimAt(from);
                if (fromClaim == null || fromClaim.id != toClaim.id) {
                    e.setCancelled(true);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Location loc = e.getBlock().getLocation();
        if (plugin.cfg.protFire && plugin.inLobby(loc)) {
            e.setCancelled(true); return;
        }
        if (plugin.cfg.fClaim && plugin.cfg.claimFireProtection
                && commands.claimAt(loc) != null
                && e.getCause() != BlockIgniteEvent.IgniteCause.FLINT_AND_STEEL) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) {
        Location loc = e.getBlock().getLocation();
        if (plugin.cfg.protFire && plugin.inLobby(loc)) {
            e.setCancelled(true); return;
        }
        if (plugin.cfg.fClaim && plugin.cfg.claimFireProtection
                && commands.claimAt(loc) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof Player) return;
        Location loc = e.getBlock().getLocation();
        if (plugin.inLobby(loc) && plugin.cfg.protBreak) {
            e.setCancelled(true); return;
        }
        if (plugin.cfg.fClaim && commands.claimAt(loc) != null) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Location loc = e.getEntity().getLocation();
        if (e.getRemover() instanceof Player) {
            Player p = (Player) e.getRemover();
            if (!canBuild(p, loc)) {
                e.setCancelled(true); deny(p, loc);
            }
            return;
        }
        // Explosion / projectile / mob breaking a painting or frame
        // inside protected land.
        if ((plugin.inLobby(loc) && plugin.cfg.protBreak)
                || (plugin.cfg.fClaim && commands.claimAt(loc) != null)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        Location loc = e.getEntity().getLocation();
        if (!canBuild(e.getPlayer(), loc)) {
            e.setCancelled(true); deny(e.getPlayer(), loc);
        }
    }

    /** Fire/mushroom/vine spread into protected land from outside. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        Location to = e.getBlock().getLocation();
        Location from = e.getSource().getLocation();
        if (plugin.cfg.protFire && plugin.inLobby(to)
                && !plugin.inLobby(from)) {
            e.setCancelled(true);
            return;
        }
        if (plugin.cfg.fClaim && plugin.cfg.claimFireProtection) {
            WorldStore.Claim toClaim = commands.claimAt(to);
            if (toClaim != null) {
                WorldStore.Claim fromClaim = commands.claimAt(from);
                if (fromClaim == null || fromClaim.id != toClaim.id) {
                    e.setCancelled(true);
                }
            }
        }
    }

    // ---- claim automation: hopper / dispenser / dropper ----
    // All three events fire on the main thread. Zone = claim owner
    // UUID string, null = wilderness, WorldMath.ZONE_UNKNOWN for a
    // holder with no resolvable physical location. Rules live in
    // WorldMath.automationMoveBlocked / automationDispenseBlocked.

    private boolean automationOn() {
        return plugin.cfg.fClaim && plugin.cfg.claimAutomationProtection
                && !plugin.store.claims.isEmpty();
    }

    private String automationZone(Location loc) {
        if (loc == null || loc.getWorld() == null) {
            return WorldMath.ZONE_UNKNOWN;
        }
        WorldStore.Claim claim = commands.claimAt(loc);
        return claim == null ? null : claim.owner.toString();
    }

    /** Zone of an inventory's holder; a double chest checks both halves. */
    private String inventoryZone(Inventory inventory) {
        if (inventory == null) return WorldMath.ZONE_UNKNOWN;
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof DoubleChest) {
            DoubleChest chest = (DoubleChest) holder;
            return WorldMath.combineZones(
                    holderZone(chest.getLeftSide()),
                    holderZone(chest.getRightSide()));
        }
        return holderZone(holder);
    }

    private String holderZone(InventoryHolder holder) {
        if (holder instanceof BlockState) {
            return automationZone(((BlockState) holder).getLocation());
        }
        if (holder instanceof Entity) {
            // Hopper/chest minecart, llama, etc: the block the
            // entity currently occupies decides its zone.
            return automationZone(((Entity) holder).getLocation());
        }
        return WorldMath.ZONE_UNKNOWN;
    }

    /**
     * Hopper transfer between two inventories (chest, furnace,
     * brewing stand, composter, hopper minecart, ...). A hopper
     * outside a claim must not drain or fill a claim inventory, and
     * two owners' claims must not be piped together; same-owner
     * automation keeps working.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryMoveItem(InventoryMoveItemEvent e) {
        if (!automationOn()) return;
        if (WorldMath.automationMoveBlocked(
                inventoryZone(e.getSource()),
                inventoryZone(e.getDestination()))) {
            e.setCancelled(true);
        }
    }

    /**
     * Hopper (or hopper minecart) sucking a dropped item off the
     * ground: the item's zone and the hopper's zone must match
     * under the same rule, so drops inside a claim cannot be
     * vacuumed from outside it (or vice versa).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryPickupItem(InventoryPickupItemEvent e) {
        if (!automationOn()) return;
        if (WorldMath.automationMoveBlocked(
                automationZone(e.getItem().getLocation()),
                inventoryZone(e.getInventory()))) {
            e.setCancelled(true);
        }
    }

    /**
     * Dispenser/dropper (and, on modern servers, crafter - its
     * event subclasses BlockDispenseEvent) firing into the block it
     * faces. Blocked when that block is in someone else's claim;
     * a claim dropper ejecting into wilderness stays allowed.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDispense(BlockDispenseEvent e) {
        if (!automationOn()) return;
        Block block = e.getBlock();
        Block target = block;
        if (block.getBlockData() instanceof Directional) {
            target = block.getRelative(
                    ((Directional) block.getBlockData()).getFacing());
        }
        if (WorldMath.automationDispenseBlocked(
                automationZone(block.getLocation()),
                automationZone(target.getLocation()))) {
            e.setCancelled(true);
        }
    }

    /**
     * Entity interaction in protected land: villager trades, chest
     * minecarts, boats, armor stands, leashing/shearing animals.
     * NPC/hologram clicks are handled separately; a player's own
     * Lotus pet (lotus:pet_owner tag) stays usable anywhere.
     */
    private boolean entityInteractBlocked(Player p, Entity entity) {
        Location loc = entity.getLocation();
        if (plugin.inLobby(loc) && !plugin.cfg.protInteract) return false;
        if (canBuild(p, loc)) return false;
        String owner = entity.getPersistentDataContainer().get(
                new org.bukkit.NamespacedKey("lotus", "pet_owner"),
                org.bukkit.persistence.PersistentDataType.STRING);
        return owner == null
                || !owner.equals(p.getUniqueId().toString());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        if (plugin.npcIdByEntity.containsKey(
                e.getRightClicked().getUniqueId())) return;
        if (entityInteractBlocked(e.getPlayer(), e.getRightClicked())) {
            e.setCancelled(true);
            deny(e.getPlayer(), e.getRightClicked().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (plugin.npcIdByEntity.containsKey(
                e.getRightClicked().getUniqueId())) {
            e.setCancelled(true);
            return;
        }
        if (entityInteractBlocked(e.getPlayer(), e.getRightClicked())) {
            e.setCancelled(true);
            deny(e.getPlayer(), e.getRightClicked().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShear(PlayerShearEntityEvent e) {
        if (entityInteractBlocked(e.getPlayer(), e.getEntity())) {
            e.setCancelled(true);
            deny(e.getPlayer(), e.getEntity().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent e) {
        if (entityInteractBlocked(e.getPlayer(), e.getEntity())) {
            e.setCancelled(true);
            deny(e.getPlayer(), e.getEntity().getLocation());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDamage(VehicleDamageEvent e) {
        if (e.getAttacker() instanceof Player) {
            Player p = (Player) e.getAttacker();
            Location loc = e.getVehicle().getLocation();
            if (!canBuild(p, loc)) {
                e.setCancelled(true); deny(p, loc);
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onVehicleDestroy(VehicleDestroyEvent e) {
        if (e.getAttacker() instanceof Player) {
            Player p = (Player) e.getAttacker();
            Location loc = e.getVehicle().getLocation();
            if (!canBuild(p, loc)) {
                e.setCancelled(true); deny(p, loc);
            }
        }
    }

    // ---- lobby setup wizard + boss GUIs ----
    @EventHandler(priority = EventPriority.HIGH)
    public void onWizardClick(InventoryClickEvent e) {
        plugin.lobbyGui.onClick(e);
        plugin.bossGui.onClick(e);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onWizardDrag(InventoryDragEvent e) {
        if (plugin.lobbyGui.isWizard(e.getInventory())
                || plugin.bossGui.isBossGui(e.getInventory())) {
            e.setCancelled(true);
        }
    }

    // ---- boss (moved from LotusShop) ----
    @EventHandler
    public void onBossDeath(EntityDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (plugin.bossService.isBoss(victim)) {
            // Pool + key are the reward: no vanilla Wither star /
            // Warden catalyst / XP on top.
            event.getDrops().clear();
            event.setDroppedExp(0);
            plugin.bossService.bossDied(victim);
        }
    }

    /**
     * Boss fighter tracking at MONITOR: credited damage is the
     * final damage after every Lotus boost/reduction (LotusShop
     * Might runs at HIGH), capped at the boss's remaining health
     * in BossService. A cancelled hit credits nothing.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBossDamage(EntityDamageByEntityEvent event) {
        if (event.isCancelled()) return;
        if (!(event.getEntity() instanceof LivingEntity)) return;
        LivingEntity victim = (LivingEntity) event.getEntity();
        if (!plugin.bossService.isBoss(victim)) return;
        Player damager = null;
        if (event.getDamager() instanceof Player) {
            damager = (Player) event.getDamager();
        } else if (event.getDamager() instanceof Projectile) {
            ProjectileSource shooter =
                    ((Projectile) event.getDamager()).getShooter();
            if (shooter instanceof Player) damager = (Player) shooter;
        }
        // Creative/spectator hits never credit (mod rule).
        if (damager != null && event.getFinalDamage() > 0
                && damager.getGameMode()
                        != org.bukkit.GameMode.CREATIVE
                && damager.getGameMode()
                        != org.bukkit.GameMode.SPECTATOR) {
            plugin.bossService.bossDamaged(victim, damager,
                    event.getFinalDamage());
        }
    }

    /** Hologram stands are display only, never interactable. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onHologramInteract(PlayerInteractAtEntityEvent e) {
        if (plugin.lobbyManager.isHologram(e.getRightClicked())) {
            e.setCancelled(true);
        }
    }

    // ---- NPC clicks ----
    @EventHandler(priority = EventPriority.HIGH)
    public void onNpcClick(PlayerInteractAtEntityEvent e) {
        if (plugin.npcIdByEntity.containsKey(e.getRightClicked().getUniqueId())) {
            e.setCancelled(true);
            handleNpcClick(e.getPlayer(), e.getRightClicked());
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onNpcClick2(PlayerInteractEntityEvent e) {
        // InteractAtEntity already handled the click; this only stops the
        // vanilla interaction so one right-click never fires twice.
        if (plugin.npcIdByEntity.containsKey(e.getRightClicked().getUniqueId())) {
            e.setCancelled(true);
        }
    }

    private void handleNpcClick(Player p, Entity entity) {
        if (!plugin.cfg.fNpc) return;
        if (!p.hasPermission("lotus.world.use")) {
            plugin.sendMessage(p, "no-permission");
            return;
        }
        Integer id = plugin.npcIdByEntity.get(entity.getUniqueId());
        if (id == null) return;
        WorldStore.Npc npc = plugin.npcById(id);
        if (npc == null) return;
        long now = System.currentTimeMillis();
        Long last = plugin.npcClickAt.get(p.getUniqueId());
        if (last != null && WorldMath.cooldownRemaining(last, now,
                plugin.cfg.npcClickCooldownMs) > 0) {
            return;
        }
        plugin.npcClickAt.put(p.getUniqueId(), now);
        plugin.playSound(p, "npc-click");
        if (npc.type.equals("survival")) {
            Location survival = plugin.survivalLocation();
            if (survival != null && plugin.cfg.npcSurvivalTeleport) {
                p.teleport(survival);
                plugin.sendMessage(p, "lobby.survival-teleported");
            } else {
                commands.rtp(p, true);
            }
            return;
        }
        String command = plugin.npcCommand(npc.type);
        if (command == null || command.isEmpty()) {
            plugin.sendMessage(p, "npc.no-command", "type", npc.type);
            return;
        }
        // Config uses the primary /lotus form; on an older LotusCore
        // without the router, fall back to the short alias.
        if (!plugin.routerRegistered && command.startsWith("lotus ")) {
            command = command.substring("lotus ".length());
        }
        if (!p.performCommand(command)) {
            plugin.sendMessage(p, "npc.no-command", "type", npc.type);
        }
    }

    // ---- join / quit / death / chat ----
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (plugin.cfg.fJoinLeave) {
            // Compact join line replaces vanilla yellow; blank
            // format hides it. Placeholders: chat/tab/sidebar set.
            String join = plugin.cfg.joinFormat == null ? ""
                    : plugin.cfg.joinFormat.trim();
            e.setJoinMessage(join.isEmpty() ? null
                    : plugin.render(p, plugin.cfg.joinFormat));
        }
        WorldStore.State state = plugin.store.state(p.getUniqueId());
        // Boss keys earned offline land now (claim-once queue).
        plugin.bossService.deliverPendingKeys(p);
        Location lobby = plugin.lobbyLocation();
        if (plugin.cfg.fLobby && lobby != null && plugin.cfg.joinToLobby) {
            LobbyJoinEvent event = new LobbyJoinEvent(p.getUniqueId(),
                    lobby.getWorld().getName(),
                    lobby.getX(), lobby.getY(), lobby.getZ());
            Bukkit.getPluginManager().callEvent(event);
            if (!event.isCancelled()) p.teleport(lobby);
        }
        if (plugin.cfg.fStarterKit && !state.kitGiven) {
            state.kitGiven = true;
            plugin.store.saveState(p.getUniqueId());
            plugin.giveStarterKit(p);
        }
        if (plugin.cfg.fWelcome && welcomed.add(p.getUniqueId())) {
            // ONE welcome block (chat below). Title only when an
            // owner sets lobby.welcome-title (blank by default).
            // Dynamic welcome: lobby set = lobby/NPC text; lobby unset
            // (or lobby feature off) = /lotus menu + /lotus rtp text
            // with no SURVIVAL NPC claim.
            boolean lobbySet = plugin.cfg.fLobby && lobby != null;
            String title = plugin.render(p, plugin.cfg.welcomeTitle);
            String subtitle = plugin.render(p, WorldMath.welcomeSubtitle(
                    lobbySet, plugin.cfg.welcomeSubtitle,
                    plugin.cfg.welcomeSubtitleNoLobby));
            if (!title.isEmpty()) {
                AdventureText.title(p, title, subtitle, plugin.cfg.titleFadeIn,
                        plugin.cfg.titleStay, plugin.cfg.titleFadeOut);
            }
            for (String line : plugin.messageList(
                    WorldMath.welcomeMessageKey(lobbySet),
                    "name", p.getName())) {
                p.sendMessage(line);
            }
            plugin.playSound(p, "join");
        }
        // Everyone, not just the joiner: other viewers' boards need
        // the joiner's nametag/tab team now, not at the next refresh.
        plugin.refreshPresentation();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (plugin.cfg.fJoinLeave) {
            String leave = plugin.cfg.leaveFormat == null ? ""
                    : plugin.cfg.leaveFormat.trim();
            e.setQuitMessage(leave.isEmpty() ? null
                    : plugin.render(p, plugin.cfg.leaveFormat));
        }
        UUID uuid = p.getUniqueId();
        if (plugin.cfg.fBack && !plugin.inLobby(p.getLocation())) {
            WorldStore.State state = plugin.store.state(uuid);
            state.back = LotusWorldPlugin.fromLocation(p.getLocation());
            state.backSetAt = System.currentTimeMillis();
            plugin.store.saveState(uuid);
        }
        // Transient state: nothing per-player may outlive the session.
        welcomed.remove(uuid);
        lastDeny.remove(uuid);
        plugin.chatSnapshots.remove(uuid);
        plugin.lobbyGui.clearPrompt(uuid);
        plugin.claimPos.remove(uuid);
        plugin.npcClickAt.remove(uuid);
        plugin.rtpInProgress.remove(uuid);
        plugin.rtpToken.remove(uuid);
        // RTP/back/home/tpa cooldowns deliberately survive relog
        // (cleanupTransient prunes them when they expire); clearing
        // them here made every cooldown a relog bypass.
        plugin.tpaFrom.remove(uuid);
        plugin.tpaAt.remove(uuid);
        for (Map.Entry<UUID, UUID> entry : plugin.tpaFrom.entrySet()) {
            if (uuid.equals(entry.getValue())) {
                plugin.tpaFrom.remove(entry.getKey());
                plugin.tpaAt.remove(entry.getKey());
            }
        }
        plugin.clearPresentation(p);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (plugin.cfg.fBack) {
            WorldStore.State state = plugin.store.state(p.getUniqueId());
            state.back = LotusWorldPlugin.fromLocation(p.getLocation());
            state.backSetAt = System.currentTimeMillis();
            plugin.store.saveState(p.getUniqueId());
        }
        if (plugin.cfg.fDeathMessages) {
            String original = e.getDeathMessage();
            String detail = original == null ? "died"
                    : original.replace(p.getName(), "").trim();
            if (detail.isEmpty()) detail = "died";
            java.util.Map<String, String> values = plugin.placeholders(p);
            values.put("detail", detail);
            e.setDeathMessage(WorldMath.colorize(WorldMath.renderPlaceholders(
                    plugin.cfg.deathFormat, values)));
        }
    }

    /**
     * Wizard hologram line editor answers first, never broadcast.
     * Async thread: only the immutable UUID and the event's own
     * message/cancel are touched; LobbyGui re-resolves the player
     * on the main thread before applying anything.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onWizardChat(AsyncPlayerChatEvent e) {
        if (plugin.lobbyGui.handleChat(
                e.getPlayer().getUniqueId(), e.getMessage())) {
            e.setCancelled(true);
        }
    }

    /**
     * Async chat formatting. This handler runs OFF the main thread,
     * so it reads no Bukkit/Core player state at all: no
     * hasPermission (rank), getPing, getLocation/getWorld,
     * getName, level or balance lookups. It renders purely from
     * the immutable per-player snapshot captured on the main thread
     * (refreshChatSnapshot, every intervals.sidebar-ticks) plus the
     * immutable config snapshot. The only player touch is
     * getUniqueId() - the immutable identity key for the snapshot
     * lookup. No snapshot yet (join race): leave the vanilla format
     * rather than read live state off-thread.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onChat(AsyncPlayerChatEvent e) {
        WorldConfig cfg = plugin.cfg;
        if (cfg == null || !cfg.fChat) return;
        WorldMath.ChatSnapshot snapshot =
                plugin.chatSnapshot(e.getPlayer().getUniqueId());
        String format = WorldMath.renderChatFormat(cfg.chatFormat, snapshot);
        if (format != null) e.setFormat(format);
    }
}
