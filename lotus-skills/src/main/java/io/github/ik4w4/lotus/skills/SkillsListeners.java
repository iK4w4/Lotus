package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.EffectClaim;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * XP triggers + Telekinesis + Magnet. All tables/thresholds come from the
 * validated config snapshot (swapped live on reload); material names
 * newer than the server tier were already skipped at parse time.
 * Free farm: no caps, no placed-block tracking.
 */
public final class SkillsListeners implements Listener {
    private final LotusSkillsPlugin plugin;
    private final SkillsService service;
    /** uuid -> {totalLevel, radius}; cleared on quit and on config swap. */
    private final Map<UUID, int[]> magnetCache = new HashMap<UUID, int[]>();
    private SkillsConfig magnetCacheCfg;
    private final java.util.Random random = new java.util.Random();

    public SkillsListeners(LotusSkillsPlugin p, SkillsService s) {
        plugin = p; service = s;
    }

    private boolean eligible(Player p) {
        return !(service.config().creativeNoXp
                && (p.getGameMode() == GameMode.CREATIVE
                || p.getGameMode() == GameMode.SPECTATOR));
    }

    private boolean telekinesisOn(Player p) {
        SkillsConfig c = service.config();
        return c.featTelekinesis
                && service.store().state(p.getUniqueId()).telekinesis
                && LotusCoreApi.get().level().hasTelekinesisUnlocked(p.getUniqueId())
                && !c.telekinesisWorlds.contains(p.getWorld().getName().toLowerCase(Locale.ROOT));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player p = event.getPlayer();
        if (!eligible(p)) return;
        long[] hit = service.config().blockXp.get(event.getBlock().getType());
        if (hit != null && hit[1] > 0) {
            service.addXp(p, Skill.values()[(int) hit[0]], hit[1], "break");
            // Mining buff 2: +% vanilla XP from mined blocks.
            if (Skill.values()[(int) hit[0]] == Skill.MINING
                    && event.getExpToDrop() > 0) {
                double pct = service.buffPercent(p, Skill.MINING, false);
                long bonus = SkillBuffs.bonusXp(event.getExpToDrop(),
                        pct, random.nextDouble());
                if (bonus > 0) {
                    event.setExpToDrop(event.getExpToDrop() + (int) bonus);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player p = event.getPlayer();
        if (!eligible(p)) return;
        SkillsConfig c = service.config();
        Long override = c.placingXp.get(event.getBlockPlaced().getType());
        long xp = override != null ? override : c.buildingPerBlock;
        if (xp > 0) service.addXp(p, Skill.BUILDING, xp, "place");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null || !eligible(killer)) return;
        SkillsConfig c = service.config();
        Long xp = c.mobXp.get(event.getEntityType().name());
        if (xp == null) xp = c.combatDefault;
        if (xp > 0) service.addXp(killer, Skill.COMBAT, xp, "kill");
        if (c.telekinesisEntities && eligible(killer)
                && telekinesisOn(killer)) {
            List<ItemStack> drops = new ArrayList<ItemStack>(event.getDrops());
            event.getDrops().clear();
            for (ItemStack d : drops) SkillsService.giveOrDrop(killer, d);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        Player p = event.getPlayer();
        if (!eligible(p)) return;
        service.addXp(p, Skill.FISHING, service.config().fishingPerCatch, "fish");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnchant(EnchantItemEvent event) {
        Player p = event.getEnchanter();
        if (!eligible(p)) return;
        long xp = (long) event.getExpLevelCost() * service.config().enchantingPerLevel;
        if (xp > 0) service.addXp(p, Skill.ENCHANTING, xp, "enchant");
        // Enchanting buff: lapis refund chance (1 lapis back).
        double refund = service.buffPercent(p, Skill.ENCHANTING, false);
        if (SkillBuffs.roll(refund, random.nextDouble())) {
            SkillsService.giveOrDrop(p,
                    new ItemStack(org.bukkit.Material.LAPIS_LAZULI));
        }
    }

    /**
     * Block drops: extra-drop buffs (Mining/Farming/Foraging) and
     * Farming saturation, then Telekinesis moves the original
     * drops to the inventory. An extra drop is one new item on a
     * successful roll, delivered through the Telekinesis path
     * when it is on (inventory, overflow drops) and dropped
     * naturally otherwise - never a duplicated stack.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockDrops(BlockDropItemEvent event) {
        Player p = event.getPlayer();
        List<Item> items = new ArrayList<Item>(event.getItems());
        long[] hit = service.config().blockXp.get(event.getBlock().getType());
        if (hit != null && !items.isEmpty()) {
            Skill skill = Skill.values()[(int) hit[0]];
            Boolean first = skill == Skill.MINING
                    || skill == Skill.FARMING || skill == Skill.FORAGING
                    ? Boolean.TRUE : null;
            if (first != null) {
                double chance = service.buffPercent(p, skill, first);
                // Fortune Soul (HIGH) may already have procced on
                // this event: one extra-drop proc per block.
                if (!EffectClaim.isClaimed(event,
                        EffectClaim.EXTRA_DROP)
                        && SkillBuffs.roll(chance, random.nextDouble())
                        && EffectClaim.claim(event,
                                EffectClaim.EXTRA_DROP)) {
                    // Plain material only, never a clone: a filled
                    // shulker / banner / head drop carries its
                    // contents in item meta, cloning it would
                    // duplicate the contents for free.
                    ItemStack extra = new ItemStack(items.get(
                            random.nextInt(items.size()))
                            .getItemStack().getType(), 1);
                    if (service.config().telekinesisBlocks
                            && telekinesisOn(p)) {
                        SkillsService.giveOrDrop(p, extra);
                    } else {
                        p.getWorld().dropItemNaturally(
                                event.getBlock().getLocation(), extra);
                    }
                }
            }
            if (skill == Skill.FORAGING) {
                // Foraging buff 2: apple chance on log breaks.
                double apple = service.buffPercent(p, Skill.FORAGING, false);
                if (SkillBuffs.roll(apple, random.nextDouble())) {
                    ItemStack fruit = new ItemStack(
                            org.bukkit.Material.APPLE);
                    if (service.config().telekinesisBlocks
                            && telekinesisOn(p)) {
                        SkillsService.giveOrDrop(p, fruit);
                    } else {
                        p.getWorld().dropItemNaturally(
                                event.getBlock().getLocation(), fruit);
                    }
                }
            }
            if (skill == Skill.FARMING) {
                double gain = service.buffPercent(p, Skill.FARMING, false);
                if (gain > 0) {
                    p.setSaturation((float) Math.min(20.0,
                            p.getSaturation() + gain));
                }
            }
        }
        if (!eligible(p) || !service.config().telekinesisBlocks
                || !telekinesisOn(p)) return;
        for (Item item : items) {
            Map<Integer, ItemStack> left = p.getInventory().addItem(item.getItemStack());
            if (left.isEmpty()) {
                item.remove();
            } else {
                boolean first = true;
                for (ItemStack rest : left.values()) {
                    if (first) { item.setItemStack(rest); first = false; }
                    else p.getWorld().dropItemNaturally(item.getLocation(), rest);
                }
            }
        }
    }

    /**
     * Combat buffs: +% damage always; crit x multiplier only
     * when the Critical enchant has not already procced on this
     * hit (one crit proc per event, EFFECT-MATRIX).
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCombatDamage(EntityDamageByEntityEvent event) {
        // Melee and player-shot projectiles alike (bow/trident):
        // damager is the projectile, shooter is the player.
        Player p = null;
        if (event.getDamager() instanceof Player) {
            p = (Player) event.getDamager();
        } else if (event.getDamager()
                instanceof org.bukkit.entity.Projectile
                && ((org.bukkit.entity.Projectile) event.getDamager())
                        .getShooter() instanceof Player) {
            p = (Player) ((org.bukkit.entity.Projectile)
                    event.getDamager()).getShooter();
        }
        if (p == null) return;
        if (event.getEntity() instanceof Player
                && !service.config().buffs.get(Skill.COMBAT).applyToPlayers) {
            return;
        }
        double damagePct = service.buffPercent(p, Skill.COMBAT, true);
        double critChance = service.buffPercent(p, Skill.COMBAT, false);
        if (damagePct <= 0 && critChance <= 0) return;
        boolean crit = !EffectClaim.isClaimed(event, EffectClaim.CRIT)
                && SkillBuffs.roll(critChance, random.nextDouble())
                && EffectClaim.claim(event, EffectClaim.CRIT);
        event.setDamage(SkillBuffs.combatDamage(event.getDamage(),
                damagePct, crit,
                service.config().buffs.get(Skill.COMBAT).critMultiplier));
    }

    private static double absorptionModifier(EntityDamageEvent event) {
        return event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)
                ? event.getDamage(
                        EntityDamageEvent.DamageModifier.ABSORPTION)
                : 0.0;
    }

    private static double preAbsorption(EntityDamageEvent event) {
        return event.getFinalDamage() - absorptionModifier(event);
    }

    /** Absorption soaks min(hearts held, pre-absorption damage). */
    private static void adjustAbsorption(EntityDamageEvent event,
                                         Player p) {
        if (!event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)) return;
        double pre = Math.max(0.0, preAbsorption(event));
        event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION,
                -Math.min(Math.max(0.0, p.getAbsorptionAmount()), pre));
    }

    /** Scale every modifier except ABSORPTION by {@code factor}. */
    private static void scaleModifiers(EntityDamageEvent event,
                                       double factor) {
        for (EntityDamageEvent.DamageModifier modifier
                : EntityDamageEvent.DamageModifier.values()) {
            if (modifier
                    == EntityDamageEvent.DamageModifier.ABSORPTION) {
                continue;
            }
            if (event.isApplicable(modifier)) {
                event.setDamage(modifier,
                        event.getDamage(modifier) * factor);
            }
        }
    }

    /**
     * Building buff: fall damage reduction. Scales the whole
     * pre-absorption damage (not just BASE, which left vanilla
     * Feather Falling/Resistance modifiers unscaled and pushed
     * the total past the cap), then re-derives absorption.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFallDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player)) return;
        Player p = (Player) event.getEntity();
        double reduction = service.buffPercent(p, Skill.BUILDING, true);
        if (reduction > 0 && preAbsorption(event) > 0) {
            double pct = Math.min(
                    SkillBuffs.FALL_REDUCTION_CAP_PERCENT, reduction);
            scaleModifiers(event, 1.0 - pct / 100.0);
            adjustAbsorption(event, p);
        }
    }

    /**
     * Fall floor guard, runs last with or without LotusShop /
     * LotusEnchants: pre-absorption fall damage is raised back to
     * 25% of the original BASE damage (true 75% total cap, vanilla
     * modifiers included); absorption soaks on top of the floor.
     * An immunity cancel (final damage zeroed, then cancelled) is
     * un-cancelled at the floor; a protection cancel (damage left
     * positive, e.g. lobby) is left alone.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onFallFloor(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(event.getEntity() instanceof Player)) return;
        Player p = (Player) event.getEntity();
        // Creative/spectator fall immunity is vanilla, not a buff
        // proc: never un-cancel it at the floor.
        if (p.getGameMode() == GameMode.CREATIVE
                || p.getGameMode() == GameMode.SPECTATOR) return;
        double floor = SkillBuffs.fallDamageFloor(
                event.getOriginalDamage(
                        EntityDamageEvent.DamageModifier.BASE),
                SkillBuffs.FALL_REDUCTION_CAP_PERCENT);
        if (floor <= 0) return;
        if (event.isCancelled()) {
            if (event.getFinalDamage() <= 0) {
                event.setCancelled(false);
                for (EntityDamageEvent.DamageModifier modifier
                        : EntityDamageEvent.DamageModifier.values()) {
                    if (event.isApplicable(modifier)
                            && modifier != EntityDamageEvent
                                    .DamageModifier.BASE) {
                        event.setDamage(modifier, 0);
                    }
                }
                event.setDamage(floor);
                adjustAbsorption(event, p);
            }
            return;
        }
        double pre = preAbsorption(event);
        if (pre > 0 && pre < floor) {
            scaleModifiers(event, floor / pre);
            adjustAbsorption(event, p);
        } else if (pre <= 0) {
            event.setDamage(floor);
            adjustAbsorption(event, p);
        }
    }

    /** Fishing buffs: treasure roll + bonus catch XP. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFishBuffs(PlayerFishEvent event) {
        if (event.getState() != PlayerFishEvent.State.CAUGHT_FISH) return;
        Player p = event.getPlayer();
        double catchPct = service.buffPercent(p, Skill.FISHING, false);
        if (catchPct > 0 && event.getExpToDrop() > 0) {
            long bonus = SkillBuffs.bonusXp(event.getExpToDrop(),
                    catchPct, random.nextDouble());
            if (bonus > 0) {
                event.setExpToDrop(event.getExpToDrop() + (int) bonus);
            }
        }
        double treasureChance = service.buffPercent(p, Skill.FISHING, true);
        if (SkillBuffs.roll(treasureChance, random.nextDouble())) {
            List<org.bukkit.Material> items =
                    service.config().buffs.get(Skill.FISHING).treasureItems;
            if (!items.isEmpty()) {
                ItemStack loot = new ItemStack(
                        items.get(random.nextInt(items.size())));
                if (telekinesisOn(p)) {
                    SkillsService.giveOrDrop(p, loot);
                } else {
                    p.getWorld().dropItemNaturally(p.getLocation(), loot);
                }
            }
        }
    }

    /** Enchanting buff: +% vanilla XP gain (probabilistic rounding). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExpChange(PlayerExpChangeEvent event) {
        if (event.getAmount() <= 0) return;
        // Exact XP grant (LotusEnchants remove refund): never
        // boosted. Key literal shared with LotusEnchants (no
        // shared jar); set only around its synchronous giveExp.
        if (event.getPlayer().hasMetadata("lotus_xp_exact_grant")) {
            return;
        }
        double pct = service.buffPercent(
                event.getPlayer(), Skill.ENCHANTING, true);
        if (pct <= 0) return;
        long bonus = SkillBuffs.bonusXp(event.getAmount(), pct,
                random.nextDouble());
            // Never cap below the vanilla amount: a huge gain
            // (bottle stack, boss) must not lose XP to the bonus.
            if (bonus > 0) event.setAmount((int) Math.min(
                    Integer.MAX_VALUE, (long) event.getAmount() + bonus));
    }

    /** Legacy milestone effects follow world/gamemode eligibility live. */
    @EventHandler
    public void onWorldChange(
            org.bukkit.event.player.PlayerChangedWorldEvent event) {
        service.removeEffects(event.getPlayer());
        service.applyEffects(event.getPlayer());
        service.refreshBuildingSpeed(event.getPlayer());
    }

    @EventHandler
    public void onGameModeChange(
            org.bukkit.event.player.PlayerGameModeChangeEvent event) {
        // Next tick: the new gamemode is not applied yet here.
        final Player p = event.getPlayer();
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (!p.isOnline()) return;
                service.removeEffects(p);
                service.applyEffects(p);
                service.refreshBuildingSpeed(p);
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        service.onJoinStreak(event.getPlayer());
        service.applyEffects(event.getPlayer());
    }

    /**
     * Quit cleanup: transient feedback + magnet cache dropped, state
     * flushed to the async writer. Persisted xp/state caches stay: they
     * are the all-player DB cache, evicting would need a per-player
     * reload path and risks losing unsaved toggles.
     */
    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID u = event.getPlayer().getUniqueId();
        service.clearPlayer(u);
        service.clearBuildingSpeed(event.getPlayer());
        magnetCache.remove(u);
        service.store().saveState(u);
    }

    public void clearCaches() { magnetCache.clear(); }

    /**
     * Magnet tick (interval = magnet.interval-ticks). Online players
     * only, radius cached per total level, entity scan capped by
     * magnet.max-entities-per-player (0 = unlimited).
     */
    public void magnetTick() {
        SkillsConfig c = service.config();
        if (!c.featMagnet || (!c.magnetPullItems && !c.magnetPullOrbs)) return;
        if (magnetCacheCfg != c) { magnetCache.clear(); magnetCacheCfg = c; }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.isOnline() || p.isDead()) continue;
            if (c.magnetSkipSpectators && p.getGameMode() == GameMode.SPECTATOR) continue;
            if (!service.store().state(p.getUniqueId()).magnet) continue;
            World w = p.getWorld();
            if (c.magnetWorlds.contains(w.getName().toLowerCase(Locale.ROOT))) continue;
            int radius = radiusFor(p, c);
            if (radius <= 0) continue;
            int moved = 0;
            double radiusSq = (double) radius * radius;
            Location at = p.getLocation();
            for (Entity e : p.getNearbyEntities(radius, radius, radius)) {
                if (c.magnetMaxEntities > 0
                        && moved >= c.magnetMaxEntities) break;
                if (!(e instanceof Item)
                        && !(e instanceof ExperienceOrb)) continue;
                // getNearbyEntities is a box: corners reach ~1.73x
                // the configured radius. Magnet radius is a sphere.
                if (e.getLocation().distanceSquared(at) > radiusSq) continue;
                if (e instanceof Item) {
                    if (!c.magnetPullItems) continue;
                    Item item = (Item) e;
                    if (c.magnetRespectPickupDelay && item.getPickupDelay() > 0) continue;
                    if (c.magnetRespectOwner) {
                        UUID owner = item.getOwner();
                        if (owner != null && !owner.equals(p.getUniqueId())) continue;
                    }
                    item.teleport(at);
                    moved++;
                } else if (e instanceof ExperienceOrb) {
                    if (!c.magnetPullOrbs) continue;
                    e.teleport(at);
                    moved++;
                }
            }
        }
    }

    private int radiusFor(Player p, SkillsConfig c) {
        int total = service.totalLevel(p.getUniqueId());
        int[] cached = magnetCache.get(p.getUniqueId());
        if (cached != null && cached[0] == total) return cached[1];
        int radius = c.magnetRadius(total);
        magnetCache.put(p.getUniqueId(), new int[]{total, radius});
        return radius;
    }
}
