package io.github.ik4w4.lotus.shop;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.BrewEvent;
import org.bukkit.event.inventory.FurnaceSmeltEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.inventory.PrepareSmithingEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataType;

/**
 * Mob money, perks, sell box, spawner tagging, saves.
 * Crate-key protection lives in LotusChance, pet protection in
 * LotusPets.
 *
 * Special-item audit: the crate key (LotusChance) is the only
 * physical special item in Lotus. Backpack is GUI/storage (no
 * item), pets are entities (no egg item), quest deliveries are
 * plain materials,
 * perk/shop icons are display copies, and shop-bought stacks are
 * real usable items by design. The shop_bought tag blocks
 * sell/quest credit and PROPAGATES (Round 2): crafting, smithing,
 * anvil, grindstone, smelting, brewing, stonecutting or trading with a
 * bought ingredient tags the output, and a placed bought block is
 * recorded (ShopStore.placed_tagged) so its drops come back
 * tagged. Without this, buy -> craft/place+mine -> sell/quest
 * laundered the tag and printed coins at super-easy + Coin Boost.
 * The key's place/use guards live in LotusChance.
 */
public final class ShopListeners implements Listener {
    private final LotusShopPlugin plugin;
    private final ShopService service;
    private final ShopGui gui;

    public ShopListeners(LotusShopPlugin plugin, ShopService service, ShopGui gui) {
        this.plugin = plugin;
        this.service = service;
        this.gui = gui;
    }

    /** Custom XP bottle: right-click drinks, never throws. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onXpBottle(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (ShopService.xpBottleValue(event.getItem()) <= 0) return;
        event.setCancelled(true);
        service.useXpBottle(event.getPlayer());
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent event) {
        CreatureSpawnEvent.SpawnReason reason = event.getSpawnReason();
        // TRIAL_SPAWNER by name: enum constant does not exist on classic API.
        if (reason == CreatureSpawnEvent.SpawnReason.SPAWNER
                || reason.name().equals("TRIAL_SPAWNER")
                || reason == CreatureSpawnEvent.SpawnReason.SPAWNER_EGG) {
            event.getEntity().getPersistentDataContainer().set(
                    new NamespacedKey(plugin, "spawner"),
                    PersistentDataType.BYTE, (byte) 1);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        LivingEntity victim = event.getEntity();
        // A LotusWorld boss (lotus:boss) never pays mob money,
        // Vampire heal or cooked drops here: its reward pool is
        // paid by LotusWorld, so paying WARDEN/WITHER mob money
        // too would double-pay the kill.
        if (victim.getPersistentDataContainer().has(
                new NamespacedKey("lotus", "boss"),
                PersistentDataType.BYTE)) {
            return;
        }
        Player killer = victim.getKiller();
        // Lotus pets (lotus:pet_owner) never pay mob money; their
        // death/respawn is owned by LotusPets.
        if (victim.getPersistentDataContainer().has(
                new NamespacedKey("lotus", "pet_owner"),
                PersistentDataType.STRING)) {
            return;
        }
        if (killer != null && !(victim instanceof Player)) {
            service.mobKilled(killer, victim);
            service.vampireKill(killer);
            service.cookDrops(killer, event.getDrops());
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        service.onPlayerDealDamage(event); // Might perk
    }

    /** Pre-Lotus damage capture for the non-fall cap floor. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamageCapture(EntityDamageEvent event) {
        service.captureDamage(event);
    }

    /** Drop captures the HIGHEST handler never consumed. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamageCleanup(EntityDamageEvent event) {
        service.forgetDamageCapture(event);
    }

    /**
     * Dodge / shared 75% fall cap / Antidote / Resistance / Second
     * Wind (see ShopService). HIGHEST so the fall cap enforces its
     * floor after Building (HIGH) and Feather Falling+ (<= HIGH).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageEvent event) {
        service.onPlayerDamage(event);
    }

    /** Endurance perk: chance a hunger point is not lost. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFoodLevelChange(FoodLevelChangeEvent event) {
        service.onFoodLevelChange(event);
    }

    /** Durability Soul / Elytra Guard perks. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onItemDamage(PlayerItemDamageEvent event) {
        service.onItemDamage(event);
    }

    /** XP Boost at NORMAL so Skills Enchanting (HIGH) stacks on top. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onExpChange(PlayerExpChangeEvent event) {
        service.onExpChange(event);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.onJoin(event.getPlayer());
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        service.applyPerks(event.getPlayer());
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        // Backpack contents are stored, never dropped: persist the open
        // GUI before death closes it. Perks reapply on respawn.
        // Sell box items go to inventory/drops; Keeper sets kept XP.
        gui.saveOpenBackpack(event.getEntity());
        gui.handleSellDeath(event);
        service.onPlayerDeathKeeper(event);
        service.removePerkEffects(event.getEntity());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTagCraft(PrepareItemCraftEvent event) {
        ItemStack result = event.getInventory().getResult();
        if (result == null) return;
        if (!service.anyShopBought(event.getInventory().getMatrix())) {
            return;
        }
        ItemStack tagged = result.clone();
        service.tagShopBought(tagged);
        event.getInventory().setResult(tagged);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTagSmithing(PrepareSmithingEvent event) {
        ItemStack result = event.getResult();
        if (result == null) return;
        if (!service.anyShopBought(event.getInventory().getContents())) {
            return;
        }
        ItemStack tagged = result.clone();
        service.tagShopBought(tagged);
        event.setResult(tagged);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTagAnvil(PrepareAnvilEvent event) {
        ItemStack result = event.getResult();
        if (result == null) return;
        if (!service.anyShopBought(event.getInventory().getContents())) {
            return;
        }
        ItemStack tagged = result.clone();
        service.tagShopBought(tagged);
        event.setResult(tagged);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onTagSmelt(FurnaceSmeltEvent event) {
        if (!service.isShopBought(event.getSource())) return;
        ItemStack tagged = event.getResult().clone();
        service.tagShopBought(tagged);
        event.setResult(tagged);
    }

    /**
     * Brewed potions from a bought ingredient/bottle stay tagged.
     * The blaze-powder fuel (slot 4) is consumed as fuel and does
     * not enter the potion, so it does not tag the output.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onTagBrew(BrewEvent event) {
        boolean bought = service.anyShopBought(
                event.getContents().getItem(0),
                event.getContents().getItem(1),
                event.getContents().getItem(2),
                event.getContents().getItem(3));
        if (!bought) return;
        // BrewEvent has no results list on either tier: the brewed
        // potions land in slots 0-2 after this event, so tag them
        // next tick in the stand (a player cannot take them in
        // the same tick the brew finishes).
        final Block stand = event.getBlock();
        plugin.getServer().getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (!(stand.getState()
                        instanceof org.bukkit.block.BrewingStand)) return;
                org.bukkit.inventory.BrewerInventory inv =
                        ((org.bukkit.block.BrewingStand) stand.getState())
                                .getInventory();
                for (int slot = 0; slot < 3; slot++) {
                    service.tagShopBought(inv.getItem(slot));
                }
            }
        });
    }

    /**
     * Stonecutter has no prepare event on either tier: tag the
     * result stack in place when it is clicked, before vanilla
     * hands it over (covers take, shift-take and number swap).
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTagStonecutter(InventoryClickEvent event) {
        if (event.getInventory().getType() != InventoryType.STONECUTTER) {
            return;
        }
        if (event.getRawSlot() != 1) return;
        if (!service.isShopBought(event.getInventory().getItem(0))) return;
        ItemStack result = event.getInventory().getItem(1);
        if (result != null) service.tagShopBought(result);
    }

    /**
     * Villager/wandering-trader output of a shop-bought input stays
     * tagged. Without this the tag launders through trades at a
     * large profit: 4 bought oak logs (28 Coins, 22.40 discounted)
     * craft 32 tagged sticks, a fletcher trades them for an
     * untagged emerald that sells for 190 (225 capped on
     * super-easy); bought redstone/coal/iron/glass trades are the
     * same shape. The recipe ingredients are templates, so the
     * actual paid stacks are read from the open merchant slots.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTagTrade(
            io.papermc.paper.event.player.PlayerTradeEvent event) {
        org.bukkit.inventory.Inventory top = event.getPlayer()
                .getOpenInventory().getTopInventory();
        if (!(top instanceof MerchantInventory)) return;
        MerchantInventory merchant = (MerchantInventory) top;
        if (!service.anyShopBought(merchant.getItem(0),
                merchant.getItem(1))) {
            return;
        }
        MerchantRecipe trade = event.getTrade();
        if (trade == null || trade.getResult() == null) return;
        ItemStack tagged = trade.getResult().clone();
        service.tagShopBought(tagged);
        MerchantRecipe copy = new MerchantRecipe(tagged,
                trade.getMaxUses(), trade.getUses(),
                trade.hasExperienceReward(),
                trade.getVillagerExperience(),
                trade.getPriceMultiplier(),
                trade.shouldIgnoreDiscounts());
        copy.setIngredients(trade.getIngredients());
        event.setTrade(copy);
    }

    // ---------- placed shop-bought blocks ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlaceTagged(BlockPlaceEvent event) {
        if (!service.isShopBought(event.getItemInHand())) return;
        Block block = event.getBlockPlaced();
        recordTagged(block);
        // Two-block placements: record the other half too, or
        // breaking that half would drop an untagged item.
        if (block.getBlockData() instanceof Bed) {
            Bed bed = (Bed) block.getBlockData();
            if (bed.getPart() == Bed.Part.FOOT) {
                recordTagged(block.getRelative(bed.getFacing()));
            }
        } else if (block.getBlockData() instanceof Bisected) {
            Bisected bisected = (Bisected) block.getBlockData();
            if (bisected.getHalf() == Bisected.Half.BOTTOM) {
                recordTagged(block.getRelative(BlockFace.UP));
            }
        }
    }

    private void recordTagged(Block block) {
        service.store().recordPlaced(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ(),
                block.getType().name());
    }

    private String placedMaterial(Block block) {
        return service.store().placedMaterial(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }

    private void removeTagged(Block block) {
        service.store().removePlaced(block.getWorld().getName(),
                block.getX(), block.getY(), block.getZ());
    }

    /**
     * Tag drops of a placed bought block at LOWEST, before
     * telekinesis/magnet handlers (HIGH/MONITOR) move them.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTaggedDrops(BlockDropItemEvent event) {
        Block block = event.getBlock();
        String material = placedMaterial(block);
        if (material == null) return;
        removeTagged(block);
        // Other half of a bed/door keeps no record once broken.
        // (Only for two-block placements: a bought block stacked
        // above must keep its own record.)
        if (event.getBlockState().getBlockData() instanceof Bed
                || event.getBlockState().getBlockData()
                        instanceof Bisected) {
            removeTagged(block.getRelative(BlockFace.UP));
            removeTagged(block.getRelative(BlockFace.DOWN));
            removeTagged(block.getRelative(BlockFace.NORTH));
            removeTagged(block.getRelative(BlockFace.SOUTH));
            removeTagged(block.getRelative(BlockFace.EAST));
            removeTagged(block.getRelative(BlockFace.WEST));
        }
        for (org.bukkit.entity.Item drop : event.getItems()) {
            service.tagShopBought(drop.getItemStack());
        }
    }

    /**
     * Break with no drops (wrong tool, creative): drop the record
     * next tick so a later unrelated block here is not tagged.
     * The drop handler above normally removes it first.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreakTagged(BlockBreakEvent event) {
        final Block block = event.getBlock();
        if (placedMaterial(block) == null) return;
        plugin.getServer().getScheduler().runTask(plugin, new Runnable() {
            public void run() { removeTagged(block); }
        });
    }

    // Explosion drops spawn as loose items with no drop event:
    // remember blasted tagged locations briefly and tag item
    // spawns landing in them. Key "world|x|y|z" -> expiry ms.
    private final java.util.Map<String, Long> blastTagged =
            new java.util.concurrent.ConcurrentHashMap<String, Long>();

    private void blastTaggedBlocks(java.util.List<Block> blocks) {
        long expiry = System.currentTimeMillis() + 2000L;
        for (Block block : blocks) {
            if (placedMaterial(block) == null) continue;
            blastTagged.put(block.getWorld().getName() + "|"
                    + block.getX() + "|" + block.getY() + "|"
                    + block.getZ(), Long.valueOf(expiry));
            removeTagged(block);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        blastTaggedBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        blastTaggedBlocks(event.blockList());
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlastDropSpawn(ItemSpawnEvent event) {
        if (blastTagged.isEmpty()) return;
        org.bukkit.Location loc = event.getLocation();
        String key = loc.getWorld().getName() + "|" + loc.getBlockX()
                + "|" + loc.getBlockY() + "|" + loc.getBlockZ();
        Long expiry = blastTagged.get(key);
        if (expiry == null) return;
        if (expiry.longValue() < System.currentTimeMillis()) {
            blastTagged.remove(key);
            return;
        }
        service.tagShopBought(event.getEntity().getItemStack());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        BlockFace dir = event.getDirection();
        for (Block block : event.getBlocks()) {
            service.store().movePlaced(block.getWorld().getName(),
                    block.getX(), block.getY(), block.getZ(),
                    block.getX() + dir.getModX(),
                    block.getY() + dir.getModY(),
                    block.getZ() + dir.getModZ());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        BlockFace dir = event.getDirection();
        for (Block block : event.getBlocks()) {
            service.store().movePlaced(block.getWorld().getName(),
                    block.getX(), block.getY(), block.getZ(),
                    block.getX() + dir.getModX(),
                    block.getY() + dir.getModY(),
                    block.getZ() + dir.getModZ());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        // InventoryCloseEvent is not guaranteed on quit: save explicitly.
        gui.saveOpenBackpack(player);
        gui.returnSellOnQuit(player);
        service.onQuit(player);
    }
}
