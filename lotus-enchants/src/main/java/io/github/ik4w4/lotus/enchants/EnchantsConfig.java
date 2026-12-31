package io.github.ik4w4.lotus.enchants;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;

import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Validated, immutable snapshot of config.yml. Built on enable and on
 * reloadLotus(); swapped atomically into the service so a bad edit can
 * never half-apply. Every value is clamped / defaulted with a WARN -
 * config mistakes never crash the plugin. Same shape as the other
 * modules' *Config classes.
 *
 * Prices here are NORMAL-difficulty base values; the Core difficulty
 * shopPrice multiplier scales Coin costs at purchase time
 * (EnchantsDifficulty). XP-level costs are never scaled.
 */
public final class EnchantsConfig {

    public static final class SoundCfg {
        public final Sound sound; public final float volume, pitch;
        SoundCfg(Sound s, float v, float p) { sound = s; volume = v; pitch = p; }
        public void play(Player p) {
            if (sound != null && p != null) {
                p.playSound(p.getLocation(), sound, volume, pitch);
            }
        }
    }

    // Features / commands
    public final boolean featGui, featEffects, featAnvil, featGrindstone,
            featBooks, featList;
    public final boolean shortAliases;
    // Costs
    public final Map<EnchantDef.Rarity, Long> baseCoins;
    public final Map<EnchantDef.Rarity, Integer> baseXpLevels;
    public final double refundPercent;
    public final int maxPerItem;
    public final int anvilXpPerEnchant;
    // Per-enchant
    public final Map<EnchantDef, Boolean> enabled;
    public final Map<EnchantDef, Double> strength;
    public final Map<EnchantDef, Double> costMultiplier;
    // Effect tuning
    public final double lifestealCap, criticalBonusPercent,
            firstStrikeWindowSeconds, giantKillerCapPercent,
            thunderlordHits, thunderlordCooldownSeconds,
            comboWindowSeconds, comboMaxStacks,
            soulEaterCap, protectionCapPercent, wisdomCapPercent,
            thornsCapPercent, fallReductionCapPercent,
            damageReductionCapPercent,
            chimeraCapPercent, legionRadius, legionMaxPlayers,
            legionCapPercent, lastStandHealthPercent,
            lastStandCapPercent, fatalTempoMaxStacks,
            fatalTempoWindowSeconds, infernoHits, infernoRadius,
            infernoCooldownSeconds, swarmRadius, swarmMaxMobs,
            swarmCapPercent;
    public final int armorIntervalTicks;
    public final boolean scavengerPlayers, lootingPlayers;
    /**
     * Legacy enchants.<id>.cost-multiplier for removed enchants,
     * read from an old config.yml when present (default 1.0) so the
     * join migration refunds at the price basis they were sold at.
     * The shipped config no longer lists these keys.
     */
    public final Map<EnchantMath.RemovedEnchant, Double>
            legacyCostMultiplier;
    public final Set<String> effectWorldBlacklist; // lower-case names
    // GUI
    public final String titleGui;
    public final Material guiFiller, guiChecker, guiCorner, guiAccent,
            guiHeader, guiDisabled;
    public final SoundCfg soundOpen, soundBuy, soundRemove, soundDenied;

    private final Logger log;
    private int warnings;

    public EnchantsConfig(MemoryConfiguration c, Logger log) {
        this.log = log;
        featGui = c.getBoolean("features.gui", true);
        featEffects = c.getBoolean("features.effects", true);
        featAnvil = c.getBoolean("features.anvil", true);
        featGrindstone = c.getBoolean("features.grindstone", true);
        featBooks = c.getBoolean("features.books", true);
        featList = c.getBoolean("features.list", true);
        shortAliases = c.getBoolean("commands.short-aliases", true);

        baseCoins = new EnumMap<EnchantDef.Rarity, Long>(EnchantDef.Rarity.class);
        baseXpLevels = new EnumMap<EnchantDef.Rarity, Integer>(EnchantDef.Rarity.class);
        // Defaults must match config.yml costs.* exactly.
        putCost(c, EnchantDef.Rarity.COMMON, 100L, 1);
        putCost(c, EnchantDef.Rarity.UNCOMMON, 250L, 2);
        putCost(c, EnchantDef.Rarity.RARE, 600L, 3);
        putCost(c, EnchantDef.Rarity.EPIC, 1500L, 5);
        putCost(c, EnchantDef.Rarity.LEGENDARY, 3000L, 8);
        putCost(c, EnchantDef.Rarity.ULTIMATE, 10000L, 15);
        // Refund is capped at 90: buy -> remove can never profit.
        refundPercent = doubleClamped(c, "costs.refund-percent", 50, 0, 90);
        // Normal cap only; ultimate slot separate (EnchantMath).
        maxPerItem = intClamped(c,
                c.contains("limits.max-normal-enchants-per-item")
                        ? "limits.max-normal-enchants-per-item"
                        : "limits.max-enchants-per-item",
                8, 1, EnchantDef.values().length);
        anvilXpPerEnchant = intClamped(c, "costs.anvil-xp-levels-per-enchant", 2, 0, 100);

        enabled = new EnumMap<EnchantDef, Boolean>(EnchantDef.class);
        strength = new EnumMap<EnchantDef, Double>(EnchantDef.class);
        costMultiplier = new EnumMap<EnchantDef, Double>(EnchantDef.class);
        for (EnchantDef def : EnchantDef.values()) {
            String base = "enchants." + def.id + ".";
            enabled.put(def, c.getBoolean(base + "enabled", true));
            strength.put(def, doubleClamped(c, base + "strength",
                    def.defaultStrength, 0, 100000));
            costMultiplier.put(def, doubleClamped(c, base + "cost-multiplier",
                    1.0, 0, 100));
        }

        legacyCostMultiplier =
                new EnumMap<EnchantMath.RemovedEnchant, Double>(
                        EnchantMath.RemovedEnchant.class);
        for (EnchantMath.RemovedEnchant removed
                : EnchantMath.RemovedEnchant.values()) {
            legacyCostMultiplier.put(removed, doubleClamped(c,
                    "enchants." + removed.id + ".cost-multiplier",
                    1.0, 0, 100));
        }

        lifestealCap = doubleClamped(c, "effects.lifesteal-cap", 4.0, 0, 1000);
        criticalBonusPercent = doubleClamped(c, "effects.critical-bonus-percent", 50, 0, 1000);
        firstStrikeWindowSeconds = doubleClamped(c, "effects.first-strike-window-seconds", 10, 0, 3600);
        giantKillerCapPercent = doubleClamped(c, "effects.giant-killer-cap-percent", 100, 0, 10000);
        thunderlordHits = doubleClamped(c, "effects.thunderlord-hits", 3, 1, 100);
        thunderlordCooldownSeconds = doubleClamped(c, "effects.thunderlord-cooldown-seconds", 2, 0, 3600);
        comboWindowSeconds = doubleClamped(c, "effects.combo-window-seconds", 4, 0, 3600);
        comboMaxStacks = doubleClamped(c, "effects.combo-max-stacks", 10, 1, 1000);
        soulEaterCap = doubleClamped(c, "effects.soul-eater-cap", 40, 0, 100000);
        protectionCapPercent = doubleClamped(c, "effects.protection-cap-percent", 60, 0, 95);
        wisdomCapPercent = doubleClamped(c, "effects.wisdom-cap-percent", 100, 0,
                EnchantMath.WISDOM_CAP_MAX_PERCENT);
        thornsCapPercent = doubleClamped(c, "effects.thorns-plus-cap-percent", 25, 0, 100);
        chimeraCapPercent = doubleClamped(c, "effects.chimera-cap-percent", 30, 0, 1000);
        legionRadius = doubleClamped(c, "effects.legion-radius", 10, 0, 64);
        legionMaxPlayers = doubleClamped(c, "effects.legion-max-players", 5, 0, 100);
        legionCapPercent = doubleClamped(c, "effects.legion-cap-percent", 15, 0, 1000);
        lastStandHealthPercent = doubleClamped(c, "effects.last-stand-health-percent", 40, 0, 100);
        lastStandCapPercent = doubleClamped(c, "effects.last-stand-cap-percent", 40, 0, 95);
        fatalTempoMaxStacks = doubleClamped(c, "effects.fatal-tempo-max-stacks", 5, 0, 100);
        fatalTempoWindowSeconds = doubleClamped(c, "effects.fatal-tempo-window-seconds", 4, 0, 3600);
        infernoHits = doubleClamped(c, "effects.inferno-hits", 5, 1, 100);
        infernoRadius = doubleClamped(c, "effects.inferno-radius", 4, 0, 32);
        infernoCooldownSeconds = doubleClamped(c, "effects.inferno-cooldown-seconds", 3, 0, 3600);
        swarmRadius = doubleClamped(c, "effects.swarm-radius", 8, 0, 64);
        swarmMaxMobs = doubleClamped(c, "effects.swarm-max-mobs", 10, 0, 1000);
        swarmCapPercent = doubleClamped(c, "effects.swarm-cap-percent", 60, 0, 1000);
        // Hard ceiling 75: config may lower the fall cap, never raise
        // it past the suite-wide maximum (no fall immunity).
        fallReductionCapPercent = doubleClamped(c,
                "effects.fall-reduction-cap-percent", 75, 0,
                EnchantMath.FALL_REDUCTION_CAP_PERCENT);
        // Same hard ceiling for total non-fall Lotus reduction.
        damageReductionCapPercent = doubleClamped(c,
                "effects.damage-reduction-cap-percent", 75, 0,
                EnchantMath.DAMAGE_REDUCTION_CAP_PERCENT);
        armorIntervalTicks = intClamped(c, "effects.armor-interval-ticks", 20, 1, 1200);
        scavengerPlayers = c.getBoolean("effects.scavenger-on-players", false);
        lootingPlayers = c.getBoolean("effects.looting-plus-on-players", false);
        effectWorldBlacklist = new HashSet<String>();
        for (String w : c.getStringList("effects.world-blacklist")) {
            if (w != null && !w.trim().isEmpty()) {
                effectWorldBlacklist.add(w.trim().toLowerCase(Locale.ROOT));
            }
        }

        titleGui = str(c, "gui.title", "&d&l✦ ENCHANTS ✦");
        // Black border, uniform dark-gray inner fill, purple corners
        // only, gray accent separators. Header slot is a clone of the
        // hand item; gui.header is the labelled empty-tab card icon.
        guiFiller = material(c, "gui.filler", Material.BLACK_STAINED_GLASS_PANE);
        guiChecker = material(c, "gui.checker", Material.GRAY_STAINED_GLASS_PANE);
        guiCorner = material(c, "gui.corner", Material.PURPLE_STAINED_GLASS_PANE);
        guiAccent = material(c, "gui.accent", Material.GRAY_STAINED_GLASS_PANE);
        guiHeader = material(c, "gui.header", Material.ENCHANTING_TABLE);
        guiDisabled = material(c, "gui.disabled", Material.GRAY_DYE);
        soundOpen = sound(c, "gui.sounds.open", "BLOCK_ENCHANTMENT_TABLE_USE");
        soundBuy = sound(c, "gui.sounds.buy", "ENTITY_PLAYER_LEVELUP");
        soundRemove = sound(c, "gui.sounds.remove", "BLOCK_GRINDSTONE_USE");
        soundDenied = sound(c, "gui.sounds.denied", "ENTITY_VILLAGER_NO");
    }

    private void putCost(MemoryConfiguration c, EnchantDef.Rarity rarity,
                         long defCoins, int defXp) {
        String base = "costs." + rarity.key() + ".";
        baseCoins.put(rarity, longClamped(c, base + "coins", defCoins, 0, 1000000000L));
        baseXpLevels.put(rarity, intClamped(c, base + "xp-levels", defXp, 0, 1000));
    }

    public boolean isEnabled(EnchantDef def) {
        Boolean b = enabled.get(def);
        return b == null || b.booleanValue();
    }

    public double strength(EnchantDef def) {
        Double d = strength.get(def);
        return d == null ? def.defaultStrength : d.doubleValue();
    }

    public double costMultiplier(EnchantDef def) {
        Double d = costMultiplier.get(def);
        return d == null ? 1.0 : d.doubleValue();
    }

    /** Legacy cost-multiplier a removed enchant was sold at. */
    public double legacyCostMultiplier(EnchantMath.RemovedEnchant removed) {
        Double d = legacyCostMultiplier.get(removed);
        return d == null ? 1.0 : d.doubleValue();
    }

    /** Base Coin price of buying {@code tier} of {@code def}. */
    public long baseCoinCost(EnchantDef def, int tier) {
        return EnchantMath.coinCost(baseCoins.get(def.rarity), tier,
                costMultiplier(def));
    }

    public int xpLevelCost(EnchantDef def, int tier) {
        return EnchantMath.xpLevelCost(baseXpLevels.get(def.rarity), tier);
    }

    public int warningCount() { return warnings; }

    private void warn(String key, String detail) {
        warnings++;
        if (log != null) {
            log.warning("config.yml " + key + ": " + detail);
        }
    }

    private int intClamped(MemoryConfiguration c, String key, int def,
                           int min, int max) {
        int v = c.getInt(key, def);
        int out = EnchantsValidate.clampInt(v, min, max);
        if (out != v) warn(key, v + " clamped to " + out);
        return out;
    }

    private long longClamped(MemoryConfiguration c, String key, long def,
                             long min, long max) {
        long v = c.getLong(key, def);
        long out = EnchantsValidate.clampLong(v, min, max);
        if (out != v) warn(key, v + " clamped to " + out);
        return out;
    }

    private double doubleClamped(MemoryConfiguration c, String key, double def,
                                 double min, double max) {
        double v = c.getDouble(key, def);
        double out = EnchantsValidate.clampDouble(v, min, max, def);
        if (out != v) warn(key, v + " corrected to " + out);
        return out;
    }

    private String str(MemoryConfiguration c, String key, String def) {
        String v = c.getString(key);
        if (v == null || v.trim().isEmpty()) {
            if (v != null) warn(key, "blank, using default");
            return def;
        }
        return v;
    }

    private Material material(MemoryConfiguration c, String key, Material def) {
        String name = c.getString(key);
        if (name == null || name.trim().isEmpty()) return def;
        Material m = Material.matchMaterial(name.trim());
        if (m == null || !m.isItem()) {
            warn(key, "unknown material '" + name + "', using " + def.name());
            return def;
        }
        return m;
    }

    private SoundCfg sound(MemoryConfiguration c, String key, String defName) {
        String name = c.getString(key + ".sound", defName);
        Sound s = null;
        if (name != null && !name.trim().isEmpty()
                && !"none".equalsIgnoreCase(name.trim())) {
            try {
                s = Sound.valueOf(name.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                warn(key + ".sound", "unknown sound '" + name + "', muted");
            }
        }
        float volume = (float) doubleClamped(c, key + ".volume", 0.8, 0, 4);
        float pitch = (float) doubleClamped(c, key + ".pitch", 1.0, 0.1, 2);
        return new SoundCfg(s, volume, pitch);
    }
}
