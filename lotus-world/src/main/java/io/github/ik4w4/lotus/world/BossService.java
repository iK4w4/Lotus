package io.github.ik4w4.lotus.world;

import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.Text;
import io.github.ik4w4.lotus.world.api.event.BossDefeatEvent;
import io.github.ik4w4.lotus.world.api.event.BossSummonEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Lotus boss (moved from LotusShop): summon Warden/Wither from the
 * Boss GUI, one at a time server-wide, 30-minute fade, flat 300 HP
 * default. Reward pool splits BY DAMAGE DEALT (exact
 * largest-remainder shares, sum = pool before Coin Boost); a
 * fighter must deal at least boss.min-damage-percent (default 1%)
 * of max(boss max HP, all credited player damage) - bystanders/
 * AFK/one-tap alts get
 * nothing. The Common Crate Key goes to the top damage dealer only
 * (boss.crate-key-each restores one per eligible fighter), once
 * per cooldown per player; the summoner always may take theirs.
 * Taking a reward sets your cooldown whoever summoned, so rotating
 * alt summoners cannot farm keys for the same accounts. Op
 * bypasses the summon cooldown. GUI in BossGui, damage/death
 * tracking in WorldListeners, pure math in WorldMath.
 */
public final class BossService {
    public static final NamespacedKey BOSS_KEY =
            new NamespacedKey("lotus", "boss");

    private final LotusWorldPlugin plugin;
    /** boss entity -> fighter -> credited damage dealt. */
    private final Map<UUID, Map<UUID, Double>> bossDamage =
            new HashMap<UUID, Map<UUID, Double>>();
    /** boss entity -> summoner (key-eligible, cooldown from summon). */
    private final Map<UUID, UUID> bossSummoners =
            new HashMap<UUID, UUID>();
    /** Double-click / macro guard on summon (gui.click-cooldown-ms). */
    private final Map<UUID, Long> lastAction = new HashMap<UUID, Long>();

    public BossService(LotusWorldPlugin plugin) {
        this.plugin = plugin;
    }

    private WorldConfig cfg() { return plugin.cfg; }

    /** Scaled reward pool shown in the Boss GUI / paid on kill. */
    public long bossPool() {
        return WorldDifficulty.scale(cfg().bossRewardPool,
                WorldDifficulty.coins());
    }

    /** True while a tracked Lotus boss is alive (one at a time). */
    public boolean bossActive() {
        for (UUID id : bossDamage.keySet()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null && !e.isDead() && e.isValid()) return true;
        }
        return false;
    }

    /** Milliseconds of summon cooldown left (0 = can summon). */
    public long bossCooldownLeftMs(Player player) {
        return bossCooldownLeftMs(player.getUniqueId());
    }

    /** Milliseconds of summon cooldown left for a UUID (0 = ready). */
    public long bossCooldownLeftMs(UUID uuid) {
        WorldStore.State state = plugin.store.state(uuid);
        return WorldMath.bossCooldownLeftMs(state.bossLast,
                System.currentTimeMillis(), cfg().bossCooldownMinutes);
    }

    /** Feature + world-blacklist gate with a player-facing reason. */
    public boolean gate(Player player) {
        if (!cfg().fBoss) {
            plugin.sendMessage(player, "feature-disabled");
            plugin.playSound(player, "error");
            return false;
        }
        if (cfg().bossWorldBlacklist.contains(
                player.getWorld().getName().toLowerCase(
                        java.util.Locale.ROOT))) {
            plugin.sendMessage(player, "boss.world-blocked");
            plugin.playSound(player, "error");
            return false;
        }
        return true;
    }

    /** Double-click / macro guard for summon. True = allowed. */
    private boolean actionGuard(Player player) {
        long cooldown = cfg().bossClickCooldownMs;
        if (cooldown <= 0) return true;
        long now = System.currentTimeMillis();
        Long last = lastAction.get(player.getUniqueId());
        if (last != null && now - last.longValue() < cooldown) return false;
        lastAction.put(player.getUniqueId(), Long.valueOf(now));
        return true;
    }

    public boolean summonBoss(Player player) {
        return summonBoss(player, null);
    }

    /**
     * Summon from the Boss GUI: kind "warden"/"wither" picks the
     * entity (config preference is the fallback when that type does
     * not exist on this version); null = config preference only.
     * One boss at a time, 30-minute fade, op bypasses cooldown.
     */
    public boolean summonBoss(Player player, String kind) {
        if (!gate(player)) return false;
        if (!actionGuard(player)) return false;
        if (bossActive()) {
            plugin.sendMessage(player, "boss.active");
            return false;
        }
        WorldStore.State state = plugin.store.state(player.getUniqueId());
        long cooldownMs = cfg().bossCooldownMinutes * 60000L;
        long left = state.bossLast + cooldownMs - System.currentTimeMillis();
        if (state.bossLast > 0 && left > 0 && !player.isOp()) {
            plugin.sendMessage(player, "boss.cooldown",
                    "hours", String.valueOf(left / 3600000L),
                    "minutes", String.valueOf((left % 3600000L) / 60000L));
            return false;
        }
        Location loc = player.getLocation().clone().add(3, 0, 0);
        // Grief protection (mod parity): no summoning in the
        // lobby or in someone else's claim - a Warden/Wither is
        // a grief tool. Owner/trusted/bypass may summon in
        // their own claim; lobby bypass follows lobby.op-bypass.
        if (!summonAllowed(player, player.getLocation())
                || !summonAllowed(player, loc)) {
            plugin.sendMessage(player, "boss.protected");
            return false;
        }
        if (!loc.getBlock().isPassable()
                || !loc.clone().add(0, 1, 0).getBlock().isPassable()
                || loc.clone().add(0, -1, 0).getBlock().isLiquid()) {
            plugin.sendMessage(player, "boss.no-spot");
            return false;
        }
        EntityType type = null;
        List<String> wanted = new ArrayList<String>();
        if ("warden".equals(kind)) wanted.add("WARDEN");
        else if ("wither".equals(kind)) wanted.add("WITHER");
        wanted.addAll(cfg().bossEntityPreference);
        for (String name : wanted) {
            try {
                EntityType candidate = EntityType.valueOf(name);
                if (isLivingType(candidate)) { type = candidate; break; }
            } catch (IllegalArgumentException ignored) { }
        }
        if (type == null) {
            plugin.sendMessage(player, "boss.no-spot");
            return false;
        }
        BossSummonEvent event = new BossSummonEvent(
                player.getUniqueId(), type.name());
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) return false;
        Entity entity;
        try {
            entity = player.getWorld().spawnEntity(loc, type);
        } catch (Exception e) {
            plugin.getLogger().warning("Boss spawn failed: " + e);
            plugin.sendMessage(player, "boss.no-spot");
            return false;
        }
        if (!(entity instanceof LivingEntity)) { entity.remove(); return false; }
        LivingEntity boss = (LivingEntity) entity;
        int nearby = 0;
        double radius = cfg().bossRadius;
        // Nearby count scales HP only when hp-per-extra-player > 0
        // (default flat). Fighters (reward + key) are
        // credited-damage-only, added in bossDamaged, and must deal
        // boss.min-damage-percent of all credited player damage:
        // bystanders/AFK and one-tap alts in radius get nothing.
        for (Player p : player.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(loc) <= radius * radius) {
                nearby++;
            }
        }
        double hp = cfg().bossHpBase
                + cfg().bossHpPerExtra * Math.max(0, nearby - 1);
        AttributeInstance attr = maxHealthAttribute(boss);
        if (attr != null) {
            attr.setBaseValue(hp);
            boss.setHealth(Math.min(hp, attr.getValue()));
        }
        String bossDisplay = "WITHER".equals(type.name())
                ? "&d&lLotus Wither" : cfg().bossName;
        boss.setCustomName(WorldMath.colorize(bossDisplay));
        boss.setCustomNameVisible(true);
        boss.setRemoveWhenFarAway(false);
        boss.getPersistentDataContainer().set(BOSS_KEY,
                PersistentDataType.BYTE, (byte) 1);
        bossDamage.put(boss.getUniqueId(),
                new HashMap<UUID, Double>());
        bossSummoners.put(boss.getUniqueId(), player.getUniqueId());
        state.bossLast = System.currentTimeMillis();
        saveStateSync(player.getUniqueId());
        // Fade after 30 minutes if still alive: no reward,
        // tracking cleared so a new boss can be summoned.
        final UUID bossId = boss.getUniqueId();
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            public void run() {
                if (!bossDamage.containsKey(bossId)) return;
                bossDamage.remove(bossId);
                bossSummoners.remove(bossId);
                Entity e = Bukkit.getEntity(bossId);
                if (e != null && !e.isDead()) e.remove();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    plugin.sendMessage(p, "boss.faded");
                }
            }
        }, 36000L);
        for (Player p : Bukkit.getOnlinePlayers()) {
            plugin.sendMessage(p, "boss.spawned",
                    "name", WorldMath.colorize(bossDisplay),
                    "item", Text.strip(WorldMath.colorize(bossDisplay)));
        }
        return true;
    }

    /** Lobby/claim summon gate, same rules as canBuild. */
    private boolean summonAllowed(Player player, Location loc) {
        if (plugin.inLobby(loc)) return plugin.lobbyBypass(player);
        if (!cfg().fClaim) return true;
        WorldStore.Claim claim = plugin.store.claimAt(
                loc.getWorld().getName(),
                loc.getBlockX(), loc.getBlockZ());
        if (claim == null) return true;
        if (cfg().claimAdminBypass
                && (player.hasPermission("lotus.world.admin")
                        || player.hasPermission("lotus.claim.bypass"))) {
            return true;
        }
        return claim.owner.equals(player.getUniqueId())
                || claim.trusted.contains(player.getUniqueId());
    }

    static boolean isLivingType(EntityType type) {
        return type != null && type.getEntityClass() != null
                && LivingEntity.class.isAssignableFrom(type.getEntityClass());
    }

    public boolean isBoss(LivingEntity entity) {
        return entity.getPersistentDataContainer()
                .has(BOSS_KEY, PersistentDataType.BYTE);
    }

    /**
     * Credit one hit's final damage to a fighter, capped at the
     * boss's remaining health (overkill does not inflate share).
     * Runs at MONITOR from WorldListeners, so the credited damage
     * is the final damage after every Lotus boost/reduction.
     */
    public void bossDamaged(LivingEntity boss, Player damager,
                            double finalDamage) {
        double credited = WorldMath.creditedBossDamage(
                finalDamage, boss.getHealth());
        if (credited <= 0) return;
        Map<UUID, Double> fighters = bossDamage.get(boss.getUniqueId());
        // Untracked boss (left over from a restart/disable): never
        // start tracking here, or its death would mint a pool for a
        // boss nobody summoned this session.
        if (fighters == null) return;
        Double prev = fighters.get(damager.getUniqueId());
        fighters.put(damager.getUniqueId(), Double.valueOf(
                (prev == null ? 0.0 : prev.doubleValue()) + credited));
    }

    /** True when LotusChance is present to mint the Crate Key. */
    public boolean crateKeyAvailable() {
        Plugin chance = Bukkit.getPluginManager().getPlugin("LotusChance");
        return chance != null && chance.isEnabled();
    }

    /** Common Crate Key from LotusChance when present, else null. */
    private ItemStack crateKeyFromChance() {
        try {
            Plugin chance = Bukkit.getPluginManager().getPlugin("LotusChance");
            if (chance == null || !chance.isEnabled()) return null;
            Method m = chance.getClass().getMethod("crateKeyItem");
            Object v = m.invoke(chance);
            return v instanceof ItemStack ? (ItemStack) v : null;
        } catch (Exception | LinkageError e) {
            return null;
        }
    }

    /**
     * Coin Boost perk percent from LotusShop when present, else
     * 0. UUID + payout-world read, so an offline top fighter is
     * boosted exactly like an online one (mod parity); the
     * Player overload is the fallback for an older Shop jar.
     */
    private double coinBoostPercent(UUID uuid, String worldName) {
        try {
            Plugin shop = Bukkit.getPluginManager().getPlugin("LotusShop");
            if (shop == null || !shop.isEnabled()) return 0.0;
            try {
                Method m = shop.getClass().getMethod(
                        "coinBoostPercent", UUID.class, String.class);
                Object v = m.invoke(shop, uuid, worldName);
                return v instanceof Number
                        ? ((Number) v).doubleValue() : 0.0;
            } catch (NoSuchMethodException older) {
                Player p = Bukkit.getPlayer(uuid);
                if (p == null) return 0.0;
                Method m = shop.getClass().getMethod(
                        "coinBoostPercent", Player.class);
                Object v = m.invoke(shop, p);
                return v instanceof Number
                        ? ((Number) v).doubleValue() : 0.0;
            }
        } catch (Exception | LinkageError e) {
            return 0.0;
        }
    }

    public void bossDied(LivingEntity boss) {
        Map<UUID, Double> fighters = bossDamage.remove(boss.getUniqueId());
        UUID summoner = bossSummoners.remove(boss.getUniqueId());
        // Untracked leftover boss: no pool, no key, no broadcast.
        if (fighters == null) return;
        double totalCredited = 0.0;
        for (Double d : fighters.values()) {
            if (d != null && d.doubleValue() > 0) {
                totalCredited += d.doubleValue();
            }
        }
        // Qualified fighters only: at least min-damage-percent of
        // max(boss max HP, all credited player damage) (default
        // 1% of 300 HP = 3 damage), so environmental damage or a
        // heal cannot mint qualifiers. Sorted by damage
        // desc, UUID tiebreak: the pool remainder goes to the top
        // fighter deterministically. Reward-radius (default 0 =
        // off) filters BEFORE the split, so shares stay exact.
        List<Map.Entry<UUID, Double>> qualified =
                new ArrayList<Map.Entry<UUID, Double>>();
        for (Map.Entry<UUID, Double> e : fighters.entrySet()) {
            if (e.getValue() == null || !WorldMath.bossFighterQualifies(
                    e.getValue().doubleValue(), bossMaxHealth(boss),
                    totalCredited, cfg().bossMinDamagePercent)) {
                continue;
            }
            if (cfg().bossRewardRadius > 0) {
                Player p = Bukkit.getPlayer(e.getKey());
                if (p == null || !p.getWorld().equals(boss.getWorld())
                        || p.getLocation().distanceSquared(
                                boss.getLocation())
                            > cfg().bossRewardRadius
                                    * cfg().bossRewardRadius) {
                    continue;
                }
            }
            qualified.add(e);
        }
        java.util.Collections.sort(qualified,
                new java.util.Comparator<Map.Entry<UUID, Double>>() {
                    public int compare(Map.Entry<UUID, Double> a,
                                       Map.Entry<UUID, Double> b) {
                        int byDamage = Double.compare(
                                b.getValue().doubleValue(),
                                a.getValue().doubleValue());
                        return byDamage != 0 ? byDamage
                                : a.getKey().toString().compareTo(
                                        b.getKey().toString());
                    }
                });
        if (qualified.isEmpty()) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                plugin.sendMessage(p, "boss.no-reward");
            }
            return;
        }
        double qualifiedTotal = 0.0;
        double[] damages = new double[qualified.size()];
        for (int i = 0; i < qualified.size(); i++) {
            damages[i] = qualified.get(i).getValue().doubleValue();
            qualifiedTotal += damages[i];
        }
        long pool = bossPool();
        List<UUID> fighterIds = new ArrayList<UUID>();
        for (Map.Entry<UUID, Double> e : qualified) {
            fighterIds.add(e.getKey());
        }
        Bukkit.getPluginManager().callEvent(
                new BossDefeatEvent(fighterIds, pool));
        // Damage-proportional split, exact: largest-remainder
        // shares sum to the pool before Coin Boost.
        long[] shares = WorldMath.splitPoolByDamage(pool, damages);
        long now = System.currentTimeMillis();
        long cooldownMs = cfg().bossCooldownMinutes * 60000L;
        for (int i = 0; i < qualified.size(); i++) {
            UUID fighterId = qualified.get(i).getKey();
            Player p = Bukkit.getPlayer(fighterId);
            long share = WorldMath.boostedCoins(shares[i],
                    coinBoostPercent(fighterId,
                            boss.getWorld().getName()));
            long landed = 0L;
            if (share > 0) {
                long balanceBefore = plugin.api.economy()
                        .getBalance(fighterId);
                if (plugin.api.economy().addCoinsSync(fighterId, share,
                        "boss-reward") == CoinMath.Result.OK) {
                    landed = Math.max(0L, plugin.api.economy()
                            .getBalance(fighterId) - balanceBefore);
                }
            }
            // Key: top damage dealer only (crate-key-each: true
            // restores one per eligible fighter), once per cooldown
            // per player; the summoner always may. Taking a reward
            // sets your cooldown whoever summoned (summoner's was
            // set at summon, not extended). Alt-summoner rotation
            // cannot farm keys for the same accounts. Offline (or
            // LotusChance absent) the key is queued pending and
            // delivered on join - never lost, no expiry, claim
            // once (mod virtual-counter parity).
            WorldStore.State state = plugin.store.state(fighterId);
            boolean isSummoner = fighterId.equals(summoner);
            boolean keyEligible = WorldMath.bossKeyEligible(
                    state.bossLast, now, cooldownMs, isSummoner);
            boolean keyGiven = false;
            if (keyEligible && (cfg().bossCrateKeyEach || i == 0)) {
                ItemStack key = p == null ? null : crateKeyFromChance();
                if (key != null) {
                    Map<Integer, ItemStack> leftover =
                            p.getInventory().addItem(key);
                    for (ItemStack leftoverStack : leftover.values()) {
                        p.getWorld().dropItemNaturally(
                                p.getLocation(), leftoverStack);
                    }
                    keyGiven = true;
                } else {
                    state.pendingBossKeys++;
                    saveStateSync(fighterId);
                    keyGiven = true;
                    if (p != null) {
                        plugin.sendMessage(p, "boss.key-pending");
                    }
                }
            }
            if (keyEligible && !isSummoner) {
                state.bossLast = now;
                saveStateSync(fighterId);
            }
            long levelXp = WorldDifficulty.scale(cfg().bossLevelXp,
                    WorldDifficulty.levelXp());
            if (levelXp > 0) {
                plugin.api.level().addLevelXp(fighterId, levelXp, "boss");
            }
            if (p != null) {
                // Message reports the Coins that actually landed
                // (balance-cap clamp pays partial, still returns OK).
                String key = levelXp > 0
                        ? (keyGiven ? "boss.reward" : "boss.reward-no-key")
                        : (keyGiven ? "boss.reward-coins"
                                : "boss.reward-coins-no-key");
                plugin.sendMessage(p, key,
                        "coins", CoinMath.format(landed),
                        "level_xp", CoinMath.format(levelXp));
                if (share > landed) {
                    plugin.sendMessage(p, "boss.purse-clamped",
                            "coins", CoinMath.format(share - landed));
                }
            }
            // Damage table for everyone.
            String fighterName = p != null ? p.getName()
                    : fighterId.toString().substring(0, 8);
            long percent = qualifiedTotal > 0
                    ? Math.round(100.0 * damages[i] / qualifiedTotal) : 0L;
            for (Player online : Bukkit.getOnlinePlayers()) {
                plugin.sendMessage(online, "boss.damage",
                        "player", fighterName,
                        "percent", String.valueOf(percent),
                        "coins", CoinMath.format(landed));
            }
        }
    }

    /** Drop tracking for bosses that died/vanished without a death event. */
    public void pruneBosses() {
        Iterator<UUID> it = bossDamage.keySet().iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Entity e = Bukkit.getEntity(id);
            if (e != null && (e.isDead() || !e.isValid())) {
                it.remove();
                bossSummoners.remove(id);
            }
        }
    }

    /**
     * Deliver queued boss keys on join. Claim-once: the queue
     * is decremented and saved sync BEFORE any item is given,
     * so crash/relog/restart can never mint a key twice (worst
     * case a crash in between loses it - never dupes). While
     * LotusChance is absent the queue stays untouched.
     */
    public void deliverPendingKeys(Player player) {
        WorldStore.State state =
                plugin.store.state(player.getUniqueId());
        int pending = state.pendingBossKeys;
        if (pending <= 0) return;
        ItemStack key = crateKeyFromChance();
        if (key == null) return;
        state.pendingBossKeys = 0;
        saveStateSync(player.getUniqueId());
        for (int i = 0; i < pending; i++) {
            ItemStack one = i == 0 ? key : crateKeyFromChance();
            if (one == null) break;
            Map<Integer, ItemStack> leftover =
                    player.getInventory().addItem(one);
            for (ItemStack leftoverStack : leftover.values()) {
                player.getWorld().dropItemNaturally(
                        player.getLocation(), leftoverStack);
            }
        }
        plugin.sendMessage(player, "boss.key-delivered",
                "amount", Integer.toString(pending));
    }

    /** Clear a player's boss cooldown (admin reset), saved sync. */
    public void resetCooldown(UUID uuid) {
        plugin.store.state(uuid).bossLast = 0L;
        saveStateSync(uuid);
    }

    /** Money-critical state save: queued write + bounded flush. */
    private void saveStateSync(UUID uuid) {
        plugin.store.saveState(uuid);
        plugin.store.flushSync();
    }

    public void shutdown() {
        // Remove tracked bosses with the plugin: a PDC boss left
        // alive across a restart would be untracked (no reward)
        // yet still block nothing and confuse the next summon.
        for (UUID id : bossDamage.keySet()) {
            Entity e = Bukkit.getEntity(id);
            if (e != null && !e.isDead()) e.remove();
        }
        bossDamage.clear();
        bossSummoners.clear();
        lastAction.clear();
    }

    private double bossMaxHealth(LivingEntity boss) {
        AttributeInstance attr = maxHealthAttribute(boss);
        return attr == null ? cfg().bossHpBase : attr.getValue();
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
}
