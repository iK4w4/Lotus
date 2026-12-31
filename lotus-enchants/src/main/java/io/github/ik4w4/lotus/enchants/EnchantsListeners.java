package io.github.ik4w4.lotus.enchants;

import io.github.ik4w4.lotus.core.api.EffectClaim;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExpEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Every enchant effect hook. Rules that keep this dupe-safe:
 *  - bonus drops duplicate an existing natural drop stack once,
 *    never create items from nothing, never on player death
 *    (config can opt in);
 *  - Replenish consumes a real seed from the inventory;
 *  - Scavenger Coins go through the Core economy ledger;
 *  - Experience/Wisdom XP amounts are hard-capped per event
 *    (EnchantMath.MAX_XP_PER_EVENT); Wisdom total bonus hard-capped
 *    at +100% (EnchantMath.WISDOM_CAP_MAX_PERCENT);
 *  - Thorns+ reflect is melee-only, capped, and guard-blocked from
 *    reflecting reflected damage (no reflect loops);
 *  - total Lotus fall-damage reduction is hard-capped at 75%
 *    (EnchantMath.FALL_REDUCTION_CAP_PERCENT): Feather Falling+
 *    applies at HIGH, and a MONITOR floor guard raises the final
 *    damage back to 25% of the original if Building buff + Fall
 *    Guard + Feather Falling+ combined past the cap - including
 *    un-cancelling a Fall Guard III 100% immunity cancel.
 */
public final class EnchantsListeners implements Listener {
    private static final UUID GROWTH_ID =
            UUID.fromString("6c6f7475-7300-4000-8000-000000000001");

    private final LotusEnchantsPlugin plugin;
    private final EnchantsService service;
    private final Random random = new Random();
    private final Map<String, Long> lastHit = new HashMap<String, Long>();
    private final Map<String, int[]> combo = new HashMap<String, int[]>();
    private final Map<UUID, int[]> thunder = new HashMap<UUID, int[]>();
    private final Map<UUID, Long> thunderCooldown = new HashMap<UUID, Long>();
    private final Map<UUID, Double> soulCharge = new HashMap<UUID, Double>();
    private final Set<UUID> thunderGuard = new HashSet<UUID>();
    private final Set<UUID> thornsGuard = new HashSet<UUID>();
    private final Map<UUID, int[]> fatalTempo = new HashMap<UUID, int[]>();
    private final Map<UUID, Long> fatalTempoStamps =
            new HashMap<UUID, Long>();
    private final Map<UUID, int[]> inferno = new HashMap<UUID, int[]>();
    private final Map<UUID, Long> infernoCooldown =
            new HashMap<UUID, Long>();
    private static final UUID FATAL_TEMPO_ID =
            UUID.fromString("6c6f7475-7300-4000-8000-000000000002");
    /** event -> {original BASE, pre-Lotus pre-absorption final}. */
    private final Map<EntityDamageEvent, double[]> damageOriginal =
            new java.util.IdentityHashMap<EntityDamageEvent, double[]>();
    /**
     * Metadata key marking a synchronous exact XP grant (enchant
     * remove refund): set around giveExp in EnchantsService, read
     * by every Lotus XP booster (Wisdom here, LotusShop xp_boost,
     * LotusSkills Enchanting buff - same literal there, no shared
     * jar) so none of them amplifies the refund past the exact
     * amount the GUI lore promised.
     */
    static final String XP_EXACT_META = "lotus_xp_exact_grant";

    EnchantsListeners(LotusEnchantsPlugin plugin, EnchantsService service) {
        this.plugin = plugin;
        this.service = service;
    }

    private EnchantsConfig cfg() { return service.config(); }

    private boolean effectsOn(Player p) {
        EnchantsConfig c = cfg();
        return c.featEffects
                && !c.effectWorldBlacklist.contains(
                        p.getWorld().getName().toLowerCase(Locale.ROOT));
    }

    private int tier(ItemStack item, EnchantDef def) {
        return cfg().isEnabled(def) ? service.items().tier(item, def) : 0;
    }

    private double strength(EnchantDef def) { return cfg().strength(def); }

    /** LotusPets cosmetic pet (PDC lotus:pet_owner). */
    private static boolean isLotusPet(Entity e) {
        return e.getPersistentDataContainer().has(
                new org.bukkit.NamespacedKey("lotus", "pet_owner"),
                org.bukkit.persistence.PersistentDataType.STRING);
    }

    private ItemStack weapon(Player p) {
        return p.getInventory().getItemInMainHand();
    }

    private int armorTierTotal(Player p, EnchantDef def) {
        int total = 0;
        for (ItemStack piece : p.getInventory().getArmorContents()) {
            total += tier(piece, def);
        }
        return total;
    }

    // ---- Damage dealt (weapon enchants) ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageDealt(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player)) return;
        if (!(event.getEntity() instanceof LivingEntity)) return;
        Player p = (Player) event.getDamager();
        if (!effectsOn(p) || thunderGuard.contains(p.getUniqueId())) return;
        // Reflected/thunder bonus damage is not a melee swing:
        // it must not proc lifesteal, combo, thunder, etc.
        if (event.getCause() == EntityDamageEvent.DamageCause.THORNS
                || thornsGuard.contains(p.getUniqueId())
                || thornsGuard.contains(
                        event.getEntity().getUniqueId())) return;
        LivingEntity target = (LivingEntity) event.getEntity();
        ItemStack weapon = weapon(p);
        EnchantsConfig c = cfg();
        double bonusPercent = 0;
        long now = System.currentTimeMillis();
        String pair = p.getUniqueId() + "|" + target.getUniqueId();

        int first = tier(weapon, EnchantDef.FIRST_STRIKE);
        if (first > 0) {
            Long last = lastHit.get(pair);
            long window = (long) (c.firstStrikeWindowSeconds * 1000);
            if (last == null || now - last.longValue() > window) {
                bonusPercent += strength(EnchantDef.FIRST_STRIKE) * first;
            }
            // Only First Strike hits reset its own window.
            lastHit.put(pair, now);
        }

        int giant = tier(weapon, EnchantDef.GIANT_KILLER);
        if (giant > 0) {
            bonusPercent += EnchantMath.giantKillerBonusPercent(
                    maxHealth(p), maxHealth(target), giant,
                    strength(EnchantDef.GIANT_KILLER),
                    c.giantKillerCapPercent);
        }
        int execute = tier(weapon, EnchantDef.EXECUTE);
        if (execute > 0 && maxHealth(target) > 0) {
            bonusPercent += EnchantMath.executeBonusPercent(
                    target.getHealth() / maxHealth(target), execute,
                    strength(EnchantDef.EXECUTE));
        }
        int crit = tier(weapon, EnchantDef.CRITICAL);
        // One crit proc per hit: if the Combat skill crit already
        // procced on this event, Critical stands down (and the
        // claim below makes the skill stand down in the reverse
        // handler order). Failed rolls claim nothing.
        if (crit > 0
                && !EffectClaim.isClaimed(event, EffectClaim.CRIT)
                && random.nextDouble() * 100.0
                        < strength(EnchantDef.CRITICAL) * crit
                && EffectClaim.claim(event, EffectClaim.CRIT)) {
            bonusPercent += c.criticalBonusPercent;
        }
        int comboTier = tier(weapon, EnchantDef.COMBO);
        if (comboTier > 0) {
            int[] state = combo.get(pair);
            Long stamp = comboStamps.get(pair);
            long window = (long) (c.comboWindowSeconds * 1000);
            int stacks = 0;
            if (state != null && stamp != null
                    && now - stamp.longValue() <= window) {
                stacks = Math.min((int) c.comboMaxStacks, state[0] + 1);
            }
            combo.put(pair, new int[]{stacks});
            comboStamps.put(pair, now);
            bonusPercent += EnchantMath.comboBonusPercent(stacks, comboTier,
                    strength(EnchantDef.COMBO));
        }
        // Ultimate weapon/armor damage bonuses.
        int chimera = tier(weapon, EnchantDef.CHIMERA);
        if (chimera > 0) {
            // Disabled enchants do not count: their effects stop.
            int others = 0;
            for (EnchantDef other : service.items().read(weapon)
                    .keySet()) {
                if (other != EnchantDef.CHIMERA
                        && cfg().isEnabled(other)) others++;
            }
            bonusPercent += EnchantMath.chimeraBonusPercent(others,
                    chimera, strength(EnchantDef.CHIMERA),
                    c.chimeraCapPercent);
        }
        int swarm = tier(weapon, EnchantDef.SWARM);
        if (swarm > 0 && c.swarmRadius > 0) {
            int mobs = 0;
            for (Entity e : p.getNearbyEntities(c.swarmRadius,
                    c.swarmRadius, c.swarmRadius)) {
                if (e instanceof LivingEntity && !(e instanceof Player)
                        && !e.isDead() && !isLotusPet(e)) {
                    mobs++;
                }
            }
            bonusPercent += EnchantMath.swarmBonusPercent(mobs, swarm,
                    strength(EnchantDef.SWARM), (int) c.swarmMaxMobs,
                    c.swarmCapPercent);
        }
        int legion = armorTierTotal(p, EnchantDef.LEGION);
        if (legion > 0 && c.legionRadius > 0) {
            int players = 0;
            for (Entity e : p.getNearbyEntities(c.legionRadius,
                    c.legionRadius, c.legionRadius)) {
                if (e instanceof Player && e != p
                        && ((Player) e).getGameMode() != GameMode.SPECTATOR) {
                    players++;
                }
            }
            bonusPercent += EnchantMath.legionBonusPercent(players,
                    legion, strength(EnchantDef.LEGION),
                    (int) c.legionMaxPlayers, c.legionCapPercent);
        }
        int oneForAll = tier(weapon, EnchantDef.ONE_FOR_ALL);
        if (oneForAll > 0) {
            bonusPercent += EnchantMath.oneForAllBonusPercent(oneForAll,
                    strength(EnchantDef.ONE_FOR_ALL));
        }
        double flatBonus = 0;
        int soul = tier(weapon, EnchantDef.SOUL_EATER);
        if (soul > 0) {
            Double charge = soulCharge.remove(p.getUniqueId());
            if (charge != null) flatBonus += charge.doubleValue();
        }
        if (bonusPercent > 0 || flatBonus > 0) {
            event.setDamage(event.getDamage() * (1.0 + bonusPercent / 100.0)
                    + flatBonus);
        }

        int venom = tier(weapon, EnchantDef.VENOM);
        if (venom > 0) {
            PotionEffectType poison = PotionEffectType.getByName("POISON");
            if (poison != null) {
                target.addPotionEffect(new PotionEffect(poison,
                        (int) (strength(EnchantDef.VENOM) * venom * 20),
                        Math.min(2, venom - 1), false, true, true), false);
            }
        }
        int lifesteal = tier(weapon, EnchantDef.LIFESTEAL);
        if (lifesteal > 0 && !p.isDead()) {
            double heal = EnchantMath.lifestealHeal(event.getDamage(),
                    lifesteal, strength(EnchantDef.LIFESTEAL),
                    c.lifestealCap);
            if (heal > 0) {
                p.setHealth(Math.min(maxHealth(p), p.getHealth() + heal));
            }
        }
        int thunderTier = tier(weapon, EnchantDef.THUNDERLORD);
        if (thunderTier > 0) {
            int[] state = thunder.get(p.getUniqueId());
            int hits = (state == null ? 0 : state[0]) + 1;
            if (hits >= (int) c.thunderlordHits) {
                Long ready = thunderCooldown.get(p.getUniqueId());
                if (ready == null || now >= ready.longValue()) {
                    thunderCooldown.put(p.getUniqueId(), now
                            + (long) (c.thunderlordCooldownSeconds * 1000));
                    hits = 0;
                    final LivingEntity struck = target;
                    final double bonus = strength(EnchantDef.THUNDERLORD)
                            * thunderTier;
                    final UUID attacker = p.getUniqueId();
                    Bukkit.getScheduler().runTask(plugin, new Runnable() {
                        public void run() {
                            if (struck.isDead()) return;
                            struck.getWorld().strikeLightningEffect(
                                    struck.getLocation());
                            thunderGuard.add(attacker);
                            try {
                                Player online = Bukkit.getPlayer(attacker);
                                if (online != null) struck.damage(bonus, online);
                                else struck.damage(bonus);
                            } finally {
                                thunderGuard.remove(attacker);
                            }
                        }
                    });
                }
            }
            thunder.put(p.getUniqueId(), new int[]{hits});
        }
        int tempo = tier(weapon, EnchantDef.FATAL_TEMPO);
        if (tempo > 0) {
            int[] state = fatalTempo.get(p.getUniqueId());
            Long stamp = fatalTempoStamps.get(p.getUniqueId());
            long window = (long) (c.fatalTempoWindowSeconds * 1000);
            int stacks = 1;
            if (state != null && stamp != null
                    && now - stamp.longValue() <= window) {
                stacks = Math.min((int) c.fatalTempoMaxStacks,
                        state[0] + 1);
            }
            fatalTempo.put(p.getUniqueId(), new int[]{stacks});
            fatalTempoStamps.put(p.getUniqueId(), now);
            setFatalTempo(p, EnchantMath.fatalTempoBonusPercent(stacks,
                    tempo, strength(EnchantDef.FATAL_TEMPO),
                    (int) c.fatalTempoMaxStacks));
        }
        int infernoTier = tier(weapon, EnchantDef.INFERNO);
        if (infernoTier > 0) {
            int[] state = inferno.get(p.getUniqueId());
            int hits = (state == null ? 0 : state[0]) + 1;
            if (hits >= (int) c.infernoHits) {
                Long ready = infernoCooldown.get(p.getUniqueId());
                if (ready == null || now >= ready.longValue()) {
                    infernoCooldown.put(p.getUniqueId(), now
                            + (long) (c.infernoCooldownSeconds * 1000));
                    hits = 0;
                    int fireTicks = (int) Math.round(
                            strength(EnchantDef.INFERNO) * infernoTier * 20);
                    if (fireTicks > 0) {
                        target.setFireTicks(Math.max(
                                target.getFireTicks(), fireTicks));
                        if (c.infernoRadius > 0) {
                            for (Entity e : target.getNearbyEntities(
                                    c.infernoRadius, c.infernoRadius,
                                    c.infernoRadius)) {
                                if (e instanceof LivingEntity
                                        && e != p && !e.isDead()
                                        && !isLotusPet(e)) {
                                    LivingEntity mob = (LivingEntity) e;
                                    mob.setFireTicks(Math.max(
                                            mob.getFireTicks(), fireTicks));
                                }
                            }
                        }
                    }
                }
            }
            inferno.put(p.getUniqueId(), new int[]{hits});
        }
    }

    /** Apply/remove the Fatal Tempo attack-speed modifier. */
    private void setFatalTempo(Player p, double bonusPercent) {
        AttributeInstance attr = null;
        for (String name : new String[]{"GENERIC_ATTACK_SPEED",
                "ATTACK_SPEED"}) {
            try {
                attr = p.getAttribute(Attribute.valueOf(name));
                if (attr != null) break;
            } catch (IllegalArgumentException ignored) { }
        }
        if (attr == null) return;
        AttributeModifier existing = null;
        for (AttributeModifier mod : attr.getModifiers()) {
            if (FATAL_TEMPO_ID.equals(mod.getUniqueId())) existing = mod;
        }
        double want = Math.max(0, bonusPercent) / 100.0;
        double current = existing == null ? 0 : existing.getAmount();
        if (Math.abs(current - want) < 0.0001) return;
        if (existing != null) attr.removeModifier(existing);
        if (want > 0) {
            attr.addModifier(new AttributeModifier(FATAL_TEMPO_ID,
                    "lotus_fatal_tempo", want,
                    AttributeModifier.Operation.ADD_SCALAR));
        }
    }

    /** Decay Fatal Tempo when stacks expire or the weapon is gone. */
    void fatalTempoTick() {
        if (fatalTempo.isEmpty()) return;
        long now = System.currentTimeMillis();
        long window = (long) (cfg().fatalTempoWindowSeconds * 1000);
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!fatalTempo.containsKey(p.getUniqueId())) continue;
            Long stamp = fatalTempoStamps.get(p.getUniqueId());
            boolean expired = stamp == null
                    || now - stamp.longValue() > window;
            boolean unarmed = tier(weapon(p),
                    EnchantDef.FATAL_TEMPO) <= 0 || !effectsOn(p);
            if (expired || unarmed) {
                fatalTempo.remove(p.getUniqueId());
                fatalTempoStamps.remove(p.getUniqueId());
                setFatalTempo(p, 0);
            }
        }
    }

    private final Map<String, Long> comboStamps = new HashMap<String, Long>();

    // ---- Damage taken: Protection+, fall + non-fall caps ----

    /** Absorption modifier (negative) or 0 when not applicable. */
    private static double absorptionModifier(EntityDamageEvent event) {
        return event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)
                ? event.getDamage(
                        EntityDamageEvent.DamageModifier.ABSORPTION)
                : 0.0;
    }

    /** Final damage before absorption hearts soak any of it. */
    private static double preAbsorption(EntityDamageEvent event) {
        return event.getFinalDamage() - absorptionModifier(event);
    }

    /**
     * Re-derive the absorption modifier after Lotus changed the
     * pre-absorption damage: absorption soaks at most the hearts
     * the player actually has, and at most the damage itself.
     * Without this, raising damage to a cap floor would leave the
     * old (smaller) absorption soak, and cutting damage would
     * drain absorption hearts for damage that never landed.
     */
    private static void adjustAbsorption(EntityDamageEvent event,
                                         Player p) {
        if (!event.isApplicable(
                EntityDamageEvent.DamageModifier.ABSORPTION)) return;
        double pre = Math.max(0.0, preAbsorption(event));
        event.setDamage(EntityDamageEvent.DamageModifier.ABSORPTION,
                -Math.min(Math.max(0.0, p.getAbsorptionAmount()), pre));
    }

    /** Scale every modifier except ABSORPTION by {@code factor}. */
    private void scaleModifiers(EntityDamageEvent event, double factor) {
        for (EntityDamageEvent.DamageModifier modifier
                : EntityDamageEvent.DamageModifier.values()) {
            if (modifier
                    == EntityDamageEvent.DamageModifier.ABSORPTION) {
                continue;
            }
            if (event.isApplicable(modifier)) {
                event.setDamage(modifier, event.getDamage(modifier) * factor);
            }
        }
    }

    /** Causes the non-fall Lotus cap never touches. */
    private static boolean damageCapExempt(
            EntityDamageEvent.DamageCause cause) {
        // Poison/Wither: Antidote perk owns them (tier V = immunity
        // by design). Void/suicide/starvation/magic: never reduced
        // by Lotus resistance sources.
        return cause == EntityDamageEvent.DamageCause.VOID
                || cause == EntityDamageEvent.DamageCause.SUICIDE
                || cause == EntityDamageEvent.DamageCause.STARVATION
                || cause == EntityDamageEvent.DamageCause.MAGIC
                || cause == EntityDamageEvent.DamageCause.POISON
                || cause == EntityDamageEvent.DamageCause.WITHER;
    }

    /**
     * Capture pre-Lotus damage (vanilla modifiers included, before
     * any Lotus handler): original BASE for the fall floor, and
     * pre-absorption final for the non-fall floor.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onDamageCapture(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (damageOriginal.size() > 512) damageOriginal.clear();
        damageOriginal.put(event, new double[]{
                event.getOriginalDamage(
                        EntityDamageEvent.DamageModifier.BASE),
                preAbsorption(event)});
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageTaken(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        Player p = (Player) event.getEntity();
        if (!effectsOn(p)) return;
        EntityDamageEvent.DamageCause cause = event.getCause();
        // Config contract: void/suicide/starvation/magic are
        // never reduced by Lotus resistance sources.
        if (cause == EntityDamageEvent.DamageCause.VOID
                || cause == EntityDamageEvent.DamageCause.SUICIDE
                || cause == EntityDamageEvent.DamageCause.STARVATION
                || cause == EntityDamageEvent.DamageCause.MAGIC) {
            return;
        }
        double protection = 0;
        int protectionTiers = armorTierTotal(p, EnchantDef.PROTECTION_PLUS);
        if (protectionTiers > 0) {
            protection = EnchantMath.protectionReductionPercent(
                    protectionTiers,
                    strength(EnchantDef.PROTECTION_PLUS),
                    cfg().protectionCapPercent);
        }
        double stand = 0;
        int lastStand = armorTierTotal(p, EnchantDef.LAST_STAND);
        if (lastStand > 0 && maxHealth(p) > 0) {
            stand = EnchantMath.lastStandReductionPercent(
                    p.getHealth() / maxHealth(p), lastStand,
                    strength(EnchantDef.LAST_STAND),
                    cfg().lastStandHealthPercent,
                    cfg().lastStandCapPercent);
        }
        double reduction;
        if (cause == EntityDamageEvent.DamageCause.FALL) {
            // Multiplicative with Feather Falling+; the MONITOR
            // floor guard caps the all-sources total at 75% of BASE.
            reduction = EnchantMath.combinedFallReductionPercent(
                    service.featherFallingPercent(p), 0,
                    EnchantMath.combinedReductionPercent(
                            protection, stand),
                    cfg().fallReductionCapPercent);
        } else if (damageCapExempt(cause)) {
            // Protection+/Last Stand still apply, but the combined
            // non-fall cap does not (Antidote owns Poison/Wither).
            reduction = EnchantMath.combinedReductionPercent(
                    protection, stand);
            reduction = Math.min(95.0, reduction);
        } else {
            reduction = EnchantMath.combinedDamageReductionPercent(
                    cfg().damageReductionCapPercent, protection, stand);
        }
        if (reduction > 0) {
            scaleModifiers(event, 1.0 - reduction / 100.0);
            adjustAbsorption(event, p);
        }
    }

    /**
     * Cap floor guard. Runs last (MONITOR), with or without
     * LotusShop/LotusSkills installed:
     *  - FALL: pre-absorption damage is raised back to
     *    (100-cap)% of the original BASE damage - a true 75% cap
     *    against the base, vanilla Feather Falling/Resistance and
     *    every Lotus source included; absorption then soaks on
     *    top of the floor. An immunity cancel (final damage
     *    zeroed, then cancelled) is un-cancelled at the floor; a
     *    protection cancel (damage left positive, e.g. lobby) and
     *    a Second Wind cancel are left alone.
     *  - Non-fall: pre-absorption damage is raised back to
     *    (100-cap)% of the pre-Lotus damage, so total Lotus
     *    reduction (here + Shop perks) never passes the cap.
     *    Cancelled events are never un-cancelled here (Dodge,
     *    lobby protection, vanilla immunity stay cancelled).
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDamageFloor(EntityDamageEvent event) {
        double[] original = damageOriginal.remove(event);
        if (original == null) return;
        if (!(event.getEntity() instanceof Player)) return;
        Player p = (Player) event.getEntity();
        if (!cfg().featEffects) return;
        // Blacklisted worlds: enchant effects do nothing there,
        // so the floor must not un-cancel lobby fall protection.
        if (cfg().effectWorldBlacklist.contains(
                p.getWorld().getName().toLowerCase(Locale.ROOT))) {
            return;
        }
        EntityDamageEvent.DamageCause cause = event.getCause();
        boolean fall = cause == EntityDamageEvent.DamageCause.FALL;
        if (!fall && damageCapExempt(cause)) return;
        double floor = fall
                ? EnchantMath.fallDamageFloor(original[0],
                        cfg().fallReductionCapPercent)
                : EnchantMath.damageFloor(original[1],
                        cfg().damageReductionCapPercent);
        if (floor <= 0) return;
        if (event.isCancelled()) {
            if (fall && event.getFinalDamage() <= 0) {
                // Immunity cancel: restore exactly the floor.
                event.setCancelled(false);
                for (EntityDamageEvent.DamageModifier modifier
                        : EntityDamageEvent.DamageModifier.values()) {
                    if (event.isApplicable(modifier)
                            && modifier != EntityDamageEvent.DamageModifier.BASE) {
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
        } else if (pre <= 0 && fall) {
            // Stacked reductions zeroed it without cancelling:
            // restore the floor (never fall immunity).
            event.setDamage(floor);
            adjustAbsorption(event, p);
        }
    }

    // ---- Kills: Scavenger, Looting+, Experience, Soul Eater ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityDeath(EntityDeathEvent event) {
        Player killer = event.getEntity().getKiller();
        if (killer == null || !effectsOn(killer)) return;
        // LotusPets cosmetic pet: never Scavenger Coins, Looting+
        // clones or a Soul Eater charge (mob money already refuses
        // pets; a killable-pet config must not become a coin farm).
        if (isLotusPet(event.getEntity())) return;
        EnchantsConfig c = cfg();
        ItemStack weapon = weapon(killer);
        boolean playerVictim = event.getEntity() instanceof Player;

        int soul = tier(weapon, EnchantDef.SOUL_EATER);
        if (soul > 0 && !playerVictim) {
            soulCharge.put(killer.getUniqueId(), EnchantMath.soulEaterBonus(
                    maxHealth(event.getEntity()), soul,
                    strength(EnchantDef.SOUL_EATER), c.soulEaterCap));
        }
        int scavenger = tier(weapon, EnchantDef.SCAVENGER);
        if (scavenger > 0 && killer.getGameMode() != GameMode.CREATIVE
                && (!playerVictim || c.scavengerPlayers)) {
            long coins = EnchantsDifficulty.scaleReward(Math.round(
                    strength(EnchantDef.SCAVENGER) * scavenger));
            if (coins > 0) {
                LotusCoreApi.get().economy().addCoins(killer.getUniqueId(),
                        coins, "enchant:scavenger");
            }
        }
        int experience = tier(weapon, EnchantDef.EXPERIENCE);
        if (experience > 0 && event.getDroppedExp() > 0) {
            double bonus = strength(EnchantDef.EXPERIENCE) * experience;
            event.setDroppedExp(EnchantMath.cappedXpAmount(
                    event.getDroppedExp(), bonus));
        }
        int looting = tier(weapon, EnchantDef.LOOTING_PLUS);
        if (looting > 0
                && killer.getGameMode() != GameMode.CREATIVE
                && (!playerVictim || c.lootingPlayers)
                && random.nextDouble() * 100.0
                        < strength(EnchantDef.LOOTING_PLUS) * looting) {
            java.util.List<ItemStack> eligible =
                    new java.util.ArrayList<ItemStack>();
            for (ItemStack drop : event.getDrops()) {
                if (duplicableDrop(drop)) eligible.add(drop);
            }
            if (!eligible.isEmpty()) {
                event.getDrops().add(eligible.get(
                        random.nextInt(eligible.size())).clone());
            }
        }
    }

    // ---- Blocks: Fortune Soul, Experience, Replenish ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockDrops(BlockDropItemEvent event) {
        Player p = event.getPlayer();
        if (!effectsOn(p)) return;
        ItemStack tool = weapon(p);
        if (p.getGameMode() == GameMode.CREATIVE) return;
        int fortune = tier(tool, EnchantDef.FORTUNE_SOUL);
        // One extra-drop proc per block: claiming here makes the
        // skill extra-drop (MONITOR) stand down on this event.
        if (fortune > 0 && !hasSilkTouch(tool)
                && random.nextDouble() * 100.0
                        < strength(EnchantDef.FORTUNE_SOUL) * fortune) {
            java.util.List<ItemStack> eligible =
                    new java.util.ArrayList<ItemStack>();
            for (org.bukkit.entity.Item drop : event.getItems()) {
                if (duplicableDrop(drop.getItemStack())) {
                    eligible.add(drop.getItemStack());
                }
            }
            if (!eligible.isEmpty()
                    && EffectClaim.claim(event, EffectClaim.EXTRA_DROP)) {
                ItemStack extra = eligible.get(
                        random.nextInt(eligible.size())).clone();
                event.getBlock().getWorld().dropItemNaturally(
                        event.getBlock().getLocation(), extra);
            }
        }
    }

    /** Clone-safe drop: plain material, no PDC special tags. */
    private boolean duplicableDrop(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) return false;
        if (!EnchantMath.duplicableDropMaterial(stack.getType().name())) {
            return false;
        }
        if (!stack.hasItemMeta()) return true;
        org.bukkit.inventory.meta.ItemMeta meta = stack.getItemMeta();
        // Never clone a special stack: vanilla-enchanted mob gear,
        // renamed/lored items, damaged gear or a stored-enchant
        // book would duplicate at full value.
        if (!meta.getPersistentDataContainer().getKeys().isEmpty()
                || meta.hasEnchants() || meta.hasDisplayName()
                || meta.hasLore()) {
            return false;
        }
        if (meta instanceof org.bukkit.inventory.meta.Damageable
                && ((org.bukkit.inventory.meta.Damageable) meta)
                        .getDamage() > 0) {
            return false;
        }
        if (meta instanceof
                org.bukkit.inventory.meta.EnchantmentStorageMeta
                && ((org.bukkit.inventory.meta
                        .EnchantmentStorageMeta) meta)
                        .hasStoredEnchants()) {
            return false;
        }
        return true;
    }

    private boolean hasSilkTouch(ItemStack tool) {
        if (tool == null || !tool.hasItemMeta()) return false;
        for (org.bukkit.enchantments.Enchantment e
                : tool.getItemMeta().getEnchants().keySet()) {
            String key = e.getKey().getKey();
            if (key.equals("silk_touch")) return true;
        }
        return false;
    }

    // BlockExpEvent carries no player, so remember who broke each
    // block (position -> player + time) and match the XP event to it.
    private final Map<String, Object[]> recentBreaks =
            new HashMap<String, Object[]>();

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreakTrack(BlockBreakEvent event) {
        if (recentBreaks.size() > 512) recentBreaks.clear();
        Block b = event.getBlock();
        recentBreaks.put(b.getWorld().getName() + "|" + b.getX() + "|"
                + b.getY() + "|" + b.getZ(),
                new Object[]{event.getPlayer().getUniqueId(),
                        System.currentTimeMillis()});
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExp(BlockExpEvent event) {
        if (event.getExpToDrop() <= 0) return;
        Block b = event.getBlock();
        Object[] breaker = recentBreaks.remove(b.getWorld().getName()
                + "|" + b.getX() + "|" + b.getY() + "|" + b.getZ());
        if (breaker == null
                || System.currentTimeMillis()
                        - ((Long) breaker[1]).longValue() > 5000) {
            return;
        }
        Player p = Bukkit.getPlayer((UUID) breaker[0]);
        if (p == null || !effectsOn(p)) return;
        int experience = tier(weapon(p), EnchantDef.EXPERIENCE);
        if (experience <= 0) return;
        double bonus = strength(EnchantDef.EXPERIENCE) * experience;
        event.setExpToDrop(EnchantMath.cappedXpAmount(
                event.getExpToDrop(), bonus));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onReplenish(BlockBreakEvent event) {
        Player p = event.getPlayer();
        if (!effectsOn(p)) return;
        if (tier(weapon(p), EnchantDef.REPLENISH) <= 0) return;
        Block block = event.getBlock();
        if (!(block.getBlockData() instanceof Ageable)) return;
        Ageable ageable = (Ageable) block.getBlockData();
        if (ageable.getAge() < ageable.getMaximumAge()) return;
        Material crop = block.getType();
        Material seed = seedFor(crop);
        if (seed == null) return;
        final Block target = block;
        final Player player = p;
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (target.getType() != Material.AIR) return;
                if (!consumeOne(player, seed)) return;
                target.setType(crop, false);
                if (target.getBlockData() instanceof Ageable) {
                    Ageable fresh = (Ageable) target.getBlockData();
                    fresh.setAge(0);
                    target.setBlockData(fresh, false);
                }
            }
        });
    }

    static Material seedFor(Material crop) {
        switch (crop) {
            case WHEAT: return Material.WHEAT_SEEDS;
            case CARROTS: return Material.CARROT;
            case POTATOES: return Material.POTATO;
            case BEETROOTS: return Material.BEETROOT_SEEDS;
            case NETHER_WART: return Material.NETHER_WART;
            case MELON_STEM: return Material.MELON_SEEDS;
            case PUMPKIN_STEM: return Material.PUMPKIN_SEEDS;
            case COCOA: return Material.COCOA_BEANS;
            default:
                // Newer crops by name (classic tier may lack them).
                if (crop.name().equals("TORCHFLOWER_CROP")) {
                    return Material.matchMaterial("TORCHFLOWER_SEEDS");
                }
                if (crop.name().equals("PITCHER_CROP")) {
                    return Material.matchMaterial("PITCHER_POD");
                }
                if (crop.name().equals("SWEET_BERRY_BUSH")) {
                    return Material.matchMaterial("SWEET_BERRIES");
                }
                return null;
        }
    }

    private boolean consumeOne(Player p, Material material) {
        PlayerInventory inv = p.getInventory();
        // Storage + offhand only (never armor slots), and only a
        // plain seed: a renamed/PDC custom item that happens to
        // share the seed material must not be eaten.
        for (int i = 0; i < inv.getSize(); i++) {
            if (i >= 36 && i <= 39) continue;
            ItemStack stack = inv.getItem(i);
            if (stack != null && stack.getType() == material
                    && stack.getAmount() > 0
                    && (!stack.hasItemMeta()
                            || (stack.getItemMeta()
                                    .getPersistentDataContainer()
                                    .getKeys().isEmpty()
                                    && !stack.getItemMeta()
                                            .hasDisplayName()
                                    && !stack.getItemMeta()
                                            .hasLore()))) {
                if (stack.getAmount() == 1) inv.setItem(i, null);
                else stack.setAmount(stack.getAmount() - 1);
                return true;
            }
        }
        return false;
    }

    // ---- XP gain: Wisdom (+ Experience is kill-side, above) ----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onExpChange(PlayerExpChangeEvent event) {
        Player p = event.getPlayer();
        if (!effectsOn(p) || event.getAmount() <= 0) return;
        if (p.hasMetadata(XP_EXACT_META)) return;
        int wisdom = armorTierTotal(p, EnchantDef.WISDOM);
        if (wisdom <= 0) return;
        double bonus = EnchantMath.wisdomBonusPercent(wisdom,
                strength(EnchantDef.WISDOM), cfg().wisdomCapPercent);
        event.setAmount(EnchantMath.cappedXpAmount(
                event.getAmount(), bonus));
    }

    // ---- Damage taken: Thorns+ reflect (melee only) ----

    /**
     * Thorns+: reflect strength% per tier per armor piece of the
     * melee hit's final damage (after Protection+ at HIGH, hence
     * HIGHEST), total capped by effects.thorns-plus-cap-percent.
     * Melee only: the damager must be a living entity (projectiles
     * and thorns-caused damage never reflect), never self-damage,
     * never into creative players. Reflect is dealt next tick under
     * thornsGuard so reflected damage cannot itself be reflected
     * back - no reflect loops between two Thorns+ wearers.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onThorns(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player)) return;
        if (!(event.getDamager() instanceof LivingEntity)) return;
        if (event.getCause() == EntityDamageEvent.DamageCause.THORNS) return;
        Player victim = (Player) event.getEntity();
        final LivingEntity attacker = (LivingEntity) event.getDamager();
        if (attacker == victim || !effectsOn(victim)) return;
        if (victim.getGameMode() == GameMode.CREATIVE
                || victim.getGameMode() == GameMode.SPECTATOR) return;
        if (attacker instanceof Player
                && ((Player) attacker).getGameMode() == GameMode.CREATIVE) {
            return;
        }
        // The guard holds the reflect's victim while it lands;
        // checking only the attacker let two Thorns+ wearers
        // ping-pong reflected damage forever.
        if (thornsGuard.contains(attacker.getUniqueId())
                || thornsGuard.contains(victim.getUniqueId())
                || thunderGuard.contains(attacker.getUniqueId())) return;
        int thorns = armorTierTotal(victim, EnchantDef.THORNS_PLUS);
        if (thorns <= 0) return;
        final double reflect = EnchantMath.thornsReflectDamage(
                event.getFinalDamage(), thorns,
                strength(EnchantDef.THORNS_PLUS), cfg().thornsCapPercent);
        if (reflect <= 0) return;
        final Player source = victim;
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            public void run() {
                if (attacker.isDead() || !attacker.isValid()) return;
                thornsGuard.add(attacker.getUniqueId());
                try {
                    attacker.damage(reflect, source);
                } finally {
                    thornsGuard.remove(attacker.getUniqueId());
                }
            }
        });
    }

    // ---- Anvil / crafting ----

    /**
     * Anvil: book + gear, gear + gear, book + book merge Lotus
     * enchants (higher tier wins; FULL OR CANCEL - a partial merge
     * that would eat a conflicting/over-limit enchant refuses the
     * result, so no item is ever lost). Cost is XP levels per
     * enchant gained/upgraded (config). Rename/repair of enchanted
     * gear passes through with lore re-rendered.
     */
    @EventHandler(priority = EventPriority.HIGH)
    public void onAnvil(PrepareAnvilEvent event) {
        if (!cfg().featAnvil) return;
        ItemStack first = event.getInventory().getItem(0);
        ItemStack second = event.getInventory().getItem(1);
        if (first == null) return;
        Map<EnchantDef, Integer> base = service.items().read(first);
        if (second == null || second.getType() == Material.AIR) {
            if (!base.isEmpty() && event.getResult() != null) {
                ItemStack result = event.getResult().clone();
                service.items().write(result, base, service.messages(), cfg());
                event.setResult(result);
            }
            return;
        }
        // A stacked input must never merge/strip as one item.
        if (first.getAmount() != 1 || second.getAmount() != 1) {
            if (service.items().hasAny(first)
                    || service.items().hasAny(second)) {
                event.setResult(null);
            }
            return;
        }
        Map<EnchantDef, Integer> add = service.items().read(second);
        boolean book = service.items().isBook(second);
        if (add.isEmpty() && !book) return; // vanilla work, untouched
        if (!cfg().featBooks && book) {
            event.setResult(null);
            return;
        }
        boolean resultIsBook = service.items().isBook(first);
        if (resultIsBook && !book) {
            // Book + gear is not a transfer: enchants never move
            // from gear back into a book.
            event.setResult(null);
            return;
        }
        if (!resultIsBook) {
            for (EnchantDef def : add.keySet()) {
                if (!cfg().isEnabled(def)
                        || !EnchantMath.appliesTo(def, first.getType().name())) {
                    event.setResult(null);
                    return;
                }
            }
        }
        Map<EnchantDef, Integer> merged = EnchantMath.merge(base, add,
                cfg().maxPerItem);
        if (merged == null) {
            event.setResult(null);
            return;
        }
        int changed = 0;
        for (Map.Entry<EnchantDef, Integer> e : merged.entrySet()) {
            Integer before = base.get(e.getKey());
            if (before == null || before.intValue() < e.getValue().intValue()) {
                changed++;
            }
        }
        // Start from the vanilla result when there is one (repair +
        // vanilla enchant merge preserved), else the first item.
        ItemStack vanilla = event.getResult();
        if (changed == 0 && vanilla == null) {
            // No gain and no vanilla work: refuse, or the second
            // book/gear would be eaten for nothing.
            event.setResult(null);
            return;
        }
        ItemStack result = vanilla != null
                ? vanilla.clone() : first.clone();
        result.setAmount(1);
        if (resultIsBook) {
            service.items().writeBook(result, merged,
                    service.messages(), cfg());
        } else {
            service.items().write(result, merged,
                    service.messages(), cfg());
        }
        event.setResult(result);
        try {
            // Never cheaper than vanilla: the Lotus cost adds to
            // (does not replace) repair/rename cost.
            int vanillaCost = event.getInventory().getRepairCost();
            event.getInventory().setRepairCost(vanillaCost
                    + Math.max(changed > 0 ? 1 : 0,
                            changed * cfg().anvilXpPerEnchant));
        } catch (Exception | LinkageError ignored) {
            // Older API without setRepairCost: vanilla cost stands.
        }
    }

    /** Crafting/repair-crafting with enchanted gear is refused. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onCraft(PrepareItemCraftEvent event) {
        for (ItemStack ingredient : event.getInventory().getMatrix()) {
            if (service.items().hasAny(ingredient)) {
                event.getInventory().setResult(null);
                return;
            }
        }
    }

    // ---- Periodic: Growth, Sugar Rush, Depth Strider+ ----

    void armorTick() {
        fatalTempoTick();
        if (!cfg().featEffects) return;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!effectsOn(p)) {
                setGrowth(p, 0);
                depthTierCache.remove(p.getUniqueId());
                continue;
            }
            int growth = armorTierTotal(p, EnchantDef.GROWTH);
            setGrowth(p, growth * strength(EnchantDef.GROWTH));
            int sugar = tier(p.getInventory().getBoots(),
                    EnchantDef.SUGAR_RUSH);
            if (sugar > 0 && p.isSprinting()) {
                PotionEffectType speed = PotionEffectType.getByName("SPEED");
                int amp = EnchantMath.sugarRushAmplifier(sugar);
                if (speed != null && amp >= 0) {
                    PotionEffect existing = p.getPotionEffect(speed);
                    if (existing == null
                            || existing.getAmplifier() < amp
                            || (existing.getAmplifier() == amp
                                    && existing.getDuration() < 60)) {
                        p.addPotionEffect(new PotionEffect(speed, 60, amp,
                                true, false, true), true);
                    }
                }
            }
            // Depth Strider+ tier cached here (boots PDC read once
            // per armor tick, not per tick); depthTick() applies
            // the smooth per-tick push from this cache.
            int depth = tier(p.getInventory().getBoots(),
                    EnchantDef.DEPTH_STRIDER_PLUS);
            if (depth > 0) depthTierCache.put(p.getUniqueId(), depth);
            else depthTierCache.remove(p.getUniqueId());
        }
    }

    /** Depth Strider+ boots tier per player, refreshed by the
     *  20-tick armor tick so the 1-tick swim push never re-reads
     *  item PDC. Boots swap applies within 1s, as before. */
    private final Map<UUID, Integer> depthTierCache =
            new HashMap<UUID, Integer>();

    /**
     * 1-tick Depth Strider+ swim push, smoothed (2026-12-31): was
     * +6..30% horizontal velocity in one burst every second.
     * Per tick the 20th root compounds to the exact same factor
     * per second (tier V +1.32%/tick). Same gates as before:
     * in water, horizontal speed in (0.01, 0.6).
     */
    void depthTick() {
        if (depthTierCache.isEmpty() || !cfg().featEffects) return;
        double strength = strength(EnchantDef.DEPTH_STRIDER_PLUS);
        for (Player p : Bukkit.getOnlinePlayers()) {
            Integer depth = depthTierCache.get(p.getUniqueId());
            if (depth == null || depth.intValue() <= 0
                    || !p.isInWater() || !effectsOn(p)) continue;
            Vector velocity = p.getVelocity();
            double horizontal = Math.sqrt(velocity.getX() * velocity.getX()
                    + velocity.getZ() * velocity.getZ());
            if (horizontal > 0.01 && horizontal < 0.6) {
                double factor = EnchantMath.depthStriderFactorPerTick(
                        strength, depth.intValue());
                p.setVelocity(new Vector(velocity.getX() * factor,
                        velocity.getY(), velocity.getZ() * factor));
            }
        }
    }

    private void setGrowth(Player p, double bonus) {
        AttributeInstance attr = maxHealthAttribute(p);
        if (attr == null) return;
        AttributeModifier existing = null;
        for (AttributeModifier mod : attr.getModifiers()) {
            if (GROWTH_ID.equals(mod.getUniqueId())) existing = mod;
        }
        double current = existing == null ? 0 : existing.getAmount();
        if (Math.abs(current - bonus) < 0.001) return;
        if (existing != null) attr.removeModifier(existing);
        if (bonus > 0) {
            attr.addModifier(new AttributeModifier(GROWTH_ID,
                    "lotus_growth", bonus,
                    AttributeModifier.Operation.ADD_NUMBER));
        }
        if (p.getHealth() > attr.getValue()) {
            p.setHealth(Math.max(1.0, attr.getValue()));
        }
    }

    void clearGrowth() {
        depthTierCache.clear();
        for (Player p : Bukkit.getOnlinePlayers()) setGrowth(p, 0);
    }

    private double maxHealth(LivingEntity entity) {
        AttributeInstance attr = maxHealthAttribute(entity);
        return attr == null ? 20.0 : attr.getValue();
    }

    private AttributeInstance maxHealthAttribute(LivingEntity entity) {
        for (String name : new String[]{"GENERIC_MAX_HEALTH", "MAX_HEALTH"}) {
            try {
                Attribute attr = Attribute.valueOf(name);
                AttributeInstance inst = entity.getAttribute(attr);
                if (inst != null) return inst;
            } catch (IllegalArgumentException ignored) { }
        }
        return null;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        thunder.remove(id);
        thunderCooldown.remove(id);
        soulCharge.remove(id);
        fatalTempo.remove(id);
        fatalTempoStamps.remove(id);
        inferno.remove(id);
        infernoCooldown.remove(id);
        depthTierCache.remove(id);
        String prefix = id + "|";
        lastHit.keySet().removeIf(k -> k.startsWith(prefix));
        combo.keySet().removeIf(k -> k.startsWith(prefix));
        comboStamps.keySet().removeIf(k -> k.startsWith(prefix));
    }

    void clearCaches() {
        lastHit.clear();
        combo.clear();
        comboStamps.clear();
        thunder.clear();
        thunderCooldown.clear();
        soulCharge.clear();
        fatalTempo.clear();
        fatalTempoStamps.clear();
        inferno.clear();
        infernoCooldown.clear();
        depthTierCache.clear();
        for (Player p : Bukkit.getOnlinePlayers()) setFatalTempo(p, 0);
        damageOriginal.clear();
        recentBreaks.clear();
    }
}
