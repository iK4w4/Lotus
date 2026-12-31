package io.github.ik4w4.lotus.skills;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Validated, immutable snapshot of config.yml. Built on enable and on
 * reloadLotus(); swapped atomically into the service so a bad edit can
 * never half-apply. Every value is clamped / defaulted with a WARN -
 * config mistakes never crash the plugin. Unknown material names in XP
 * and quest tables are skipped silently (one config serves both tiers,
 * newer names simply do not exist on 1.16.5); GUI materials warn + fall
 * back because they must render something.
 */
public final class SkillsConfig {

    public static final class SoundCfg {
        public final Sound sound; public final float volume, pitch;
        SoundCfg(Sound s, float v, float p) { sound = s; volume = v; pitch = p; }
        public void play(Player p) {
            if (sound != null && p != null) p.playSound(p.getLocation(), sound, volume, pitch);
        }
    }

    public static final class JobDef {
        public final String id, display;
        public final Skill skill;
        public final long payPerXp;
        public final Material icon;
        JobDef(String id, String display, Skill skill, long pay, Material icon) {
            this.id = id; this.display = display; this.skill = skill;
            this.payPerXp = pay; this.icon = icon;
        }
    }

    // Feature toggles
    public final boolean featQuests, featJobs, featTelekinesis, featMagnet,
            featStreak, featXpfb, featGui;
    /** commands.short-aliases: short /skills etc beside /lotus skills. */
    public final boolean shortAliases;
    // Skills / curve
    public final int maxLevel;
    public final boolean creativeNoXp;
    public final boolean dailyBonusEnabled;
    public final double dailyBonusPercent;
    /** Level -> Common Crate Keys granted at that level. */
    public final Map<Integer, Integer> keyCounts;
    /** Level -> milestone item [material, amount] (emblem levels). */
    public final Map<Integer, Object[]> milestoneItems;
    public final Material crateKeyMaterial;
    public final String crateKeyName; // null = use messages.yml
    public final boolean effectsEnabled;
    public final int[] effectLevels;
    public final Map<Skill, PotionEffectType> effectTypes;
    public final Map<Skill, Integer> effectMaxAmp;
    public final boolean effectAmbient, effectParticles, effectIcon;
    public final int emblemMaster, emblemGrandmaster, emblemEternal;
    public final double cumA, cumB, prizeBase, prizeGrowth, lxBase, lxLin, lxQuad;
    public final long targetCum, targetPrize, targetLevelXp;
    // XP tables
    public final Map<Material, long[]> blockXp;      // material -> [skillOrdinal, xp]
    public final Map<String, Long> mobXp;
    public final Map<Material, Long> placingXp;      // per-material building overrides
    public final long buildingPerBlock, fishingPerCatch, enchantingPerLevel, combatDefault;
    public final double xpMultiplierGlobal;
    public final Map<Skill, Double> xpMultiplier;
    // Quests / jobs / streak
    public final ZoneId zone;
    public final Map<String, List<Quests.Quest>> dailyPools; // tier -> pool (period set later)
    public final List<Quests.Quest> weeklyPool;
    public final Map<String, JobDef> jobs;
    public final long[] streakRewards;
    /** Streak day multiple that also grants a Crate Key (0 = off). */
    public final int streakKeyEveryDays;
    /** Streak day multiple granting streakItemAmount of streakItem. */
    public final int streakItemEveryDays;
    public final Material streakItem;
    public final int streakItemAmount;
    // Telekinesis / magnet / feedback
    public final Set<String> telekinesisWorlds, magnetWorlds; // lower-case names
    public final boolean telekinesisBlocks, telekinesisEntities;
    public final int[] magnetThresholds, magnetRadii;
    public final int magnetIntervalTicks, xpfbIntervalTicks;
    public final boolean magnetPullItems, magnetPullOrbs, magnetRespectOwner,
            magnetRespectPickupDelay, magnetSkipSpectators;
    public final int magnetMaxEntities;
    // Skill buffs: two per skill, each toggle + strength in config.
    // a/b are the skill's two buffs in lore order (see config.yml
    // buffs.*): perLevel/max are percent unless the buff is
    // saturation (points). No potion buffs: perks own those.
    public static final class BuffCfg {
        public final boolean enabled, aEnabled, bEnabled, applyToPlayers;
        public final double aPerLevel, aMax, bPerLevel, bMax, critMultiplier;
        public final List<Material> treasureItems;
        BuffCfg(boolean enabled, boolean aEnabled, boolean bEnabled,
                double aPerLevel, double aMax, double bPerLevel, double bMax,
                double critMultiplier,
                boolean applyToPlayers, List<Material> treasureItems) {
            this.enabled = enabled; this.aEnabled = aEnabled;
            this.bEnabled = bEnabled; this.aPerLevel = aPerLevel;
            this.aMax = aMax; this.bPerLevel = bPerLevel; this.bMax = bMax;
            this.critMultiplier = critMultiplier;
            this.applyToPlayers = applyToPlayers;
            this.treasureItems = treasureItems;
        }
    }
    public final boolean buffsEnabled;
    public final int buffIntervalTicks;
    public final Set<String> buffWorlds; // lower-case names
    public final Map<Skill, BuffCfg> buffs;
    // GUI
    public final String titleSkills, titleRoadmap, titleQuests, titleJobs;
    public final Material guiFiller, guiChecker, guiCorner, guiHeader,
            guiLegend,
            guiStreak, guiReset, guiQuestEasy, guiQuestMedium, guiQuestHard,
            guiQuestReady, guiQuestClaimed, guiQuestWeekly, guiRoadmapClaimed,
            guiRoadmapNext, guiRoadmapLocked, guiRoadmapMilestone, guiRoadmapMilestoneClaimed;
    public final Map<Skill, Material> skillIcons;
    public final SoundCfg soundOpen, soundClick, soundLevelUp, soundQuest, soundJob;

    private final Logger log;
    private int warnings;

    public SkillsConfig(FileConfiguration c, Logger log) {
        this.log = log;
        // Features
        featQuests = c.getBoolean("features.quests", true);
        featJobs = c.getBoolean("features.jobs", true);
        featTelekinesis = c.getBoolean("features.telekinesis", true);
        featMagnet = c.getBoolean("features.magnet", true);
        featStreak = c.getBoolean("features.streak", true);
        featXpfb = c.getBoolean("features.xpfb", true);
        featGui = c.getBoolean("features.gui", true);
        shortAliases = c.getBoolean("commands.short-aliases", true);
        // Skills
        maxLevel = intClamped(c, "skills.max-level", 60, 2, 500);
        creativeNoXp = c.getBoolean("skills.creative-no-xp", true);
        dailyBonusEnabled = c.getBoolean("skills.daily-bonus-enabled", true);
        dailyBonusPercent = doubleClamped(c, "skills.daily-bonus-percent", 100, 0, 1000);
        // Crate Keys per skill level: skills.key-counts {level: n}
        // wins; absent + old default key-levels list (or no list)
        // = escalating defaults 10:1 20:1 30:2 40:2 50:3 60:5
        // (14 keys/skill, 98 lifetime); a custom key-levels list
        // keeps 1 key at each listed level.
        keyCounts = new java.util.LinkedHashMap<Integer, Integer>();
        org.bukkit.configuration.ConfigurationSection keySec =
                c.getConfigurationSection("skills.key-counts");
        java.util.List<Integer> legacyKeyLevels =
                c.getIntegerList("skills.key-levels");
        if (keySec != null) {
            for (String key : keySec.getKeys(false)) {
                try {
                    int lv = Integer.parseInt(key.trim());
                    int n = keySec.getInt(key, 0);
                    if (lv >= 2 && lv <= maxLevel && n >= 1 && n <= 64) {
                        keyCounts.put(lv, n);
                    } else {
                        warn("skills.key-counts." + key,
                                "value " + n + " skipped");
                    }
                } catch (NumberFormatException e) {
                    warn("skills.key-counts." + key, "bad level, skipped");
                }
            }
        } else if (legacyKeyLevels.isEmpty()
                || legacyKeyLevels.equals(
                        java.util.Arrays.asList(10, 20, 30, 40, 50, 60))) {
            keyCounts.put(10, 1); keyCounts.put(20, 1);
            keyCounts.put(30, 2); keyCounts.put(40, 2);
            keyCounts.put(50, 3); keyCounts.put(60, 5);
            keyCounts.keySet().removeIf(
                    l -> l > maxLevel);
        } else {
            for (int l : legacyKeyLevels) {
                if (l >= 2 && l <= maxLevel) keyCounts.put(l, 1);
                else warn("skills.key-levels", "level " + l
                        + " outside 2.." + maxLevel + ", ignored");
            }
        }
        // Milestone items at emblem levels: skills.milestone-items
        // {level: "MATERIAL:amount"}; absent = defaults below,
        // present (even empty) = exactly that table.
        milestoneItems =
                new java.util.LinkedHashMap<Integer, Object[]>();
        org.bukkit.configuration.ConfigurationSection itemSec =
                c.getConfigurationSection("skills.milestone-items");
        if (itemSec == null) {
            milestoneItems.put(30, new Object[]{
                    Material.GOLDEN_APPLE, 2});
            milestoneItems.put(45, new Object[]{
                    Material.ENCHANTED_GOLDEN_APPLE, 1});
            milestoneItems.put(60, new Object[]{
                    Material.TOTEM_OF_UNDYING, 1});
            milestoneItems.keySet().removeIf(l -> l > maxLevel);
        } else {
            for (String key : itemSec.getKeys(false)) {
                String raw = itemSec.getString(key, "");
                String[] parts = raw == null ? new String[0]
                        : raw.split(":");
                try {
                    int lv = Integer.parseInt(key.trim());
                    Material m = parts.length >= 1
                            ? Material.matchMaterial(parts[0].trim())
                            : null;
                    int amount = parts.length >= 2
                            ? Integer.parseInt(parts[1].trim()) : 1;
                    if (lv >= 2 && lv <= maxLevel && m != null
                            && m.isItem() && amount >= 1
                            && amount <= 64) {
                        milestoneItems.put(lv,
                                new Object[]{m, amount});
                    } else {
                        warn("skills.milestone-items." + key,
                                "bad entry '" + raw + "', skipped");
                    }
                } catch (NumberFormatException e) {
                    warn("skills.milestone-items." + key,
                            "bad entry '" + raw + "', skipped");
                }
            }
        }
        crateKeyMaterial = material(c, "skills.crate-key-material", Material.TRIPWIRE_HOOK);
        crateKeyName = c.getString("skills.crate-key-name"); // legacy key, may be null
        // Default false (legacy opt-in): milestone potion effects
        // duplicate LotusShop perks, which own potion effects.
        // Skill buffs are chance/drop/% only, never potion
        // effects. Set true only for the old behaviour.
        effectsEnabled = c.getBoolean("skills.effects-enabled", false);
        List<Integer> tiers = new ArrayList<Integer>();
        for (int l : c.getIntegerList("skills.effect-levels")) {
            int v = SkillsValidate.clampInt(l, 1, maxLevel);
            if (v != l) warn("skills.effect-levels", l + " clamped to " + v);
            if (!tiers.contains(v)) tiers.add(v);
        }
        if (tiers.isEmpty()) { tiers.add(10); tiers.add(30); tiers.add(60); }
        java.util.Collections.sort(tiers);
        effectLevels = new int[tiers.size()];
        for (int i = 0; i < tiers.size(); i++) effectLevels[i] = tiers.get(i);
        effectTypes = new HashMap<Skill, PotionEffectType>();
        effectMaxAmp = new HashMap<Skill, Integer>();
        for (Skill s : Skill.values()) {
            String name = c.getString("skills.effects." + s.key(), s.effectName);
            PotionEffectType type = name == null ? null : PotionEffectType.getByName(name.trim());
            if (type == null) {
                warn("skills.effects." + s.key(), "unknown effect '" + name + "', using " + s.effectName);
                type = PotionEffectType.getByName(s.effectName);
            }
            if (type != null) effectTypes.put(s, type);
            effectMaxAmp.put(s, intClamped(c, "skills.effect-max-amplifier." + s.key(), 2, 0, 10));
        }
        effectAmbient = c.getBoolean("skills.effect-ambient", true);
        effectParticles = c.getBoolean("skills.effect-particles", false);
        effectIcon = c.getBoolean("skills.effect-icon", true);
        emblemMaster = intClamped(c, "skills.emblems.master", 30, 1, maxLevel);
        emblemGrandmaster = intClamped(c, "skills.emblems.grandmaster", 45, 1, maxLevel);
        emblemEternal = intClamped(c, "skills.emblems.eternal", 60, 1, maxLevel);
        // Curve coefficients: must stay positive or the curve collapses.
        cumA = doubleClamped(c, "skills.curve.cum-a", 20, 0, 100000);
        cumB = doubleClamped(c, "skills.curve.cum-b", 6.75, 0, 100000);
        targetCum = longClamped(c, "skills.curve.target-cum-xp", 54442, 1, 100000000L);
        prizeBase = doubleClamped(c, "skills.curve.prize-base", 73, 0, 1000000);
        prizeGrowth = doubleClamped(c, "skills.curve.prize-growth", 1.088024, 0.01, 10);
        targetPrize = longClamped(c, "skills.curve.target-lifetime-prize", 119504, 0, 1000000000L);
        lxBase = doubleClamped(c, "skills.curve.level-xp-base", 29, 0, 1000000);
        lxLin = doubleClamped(c, "skills.curve.level-xp-linear", 2.5, 0, 100000);
        lxQuad = doubleClamped(c, "skills.curve.level-xp-quadratic", 0.08, 0, 10000);
        targetLevelXp = longClamped(c, "skills.curve.target-lifetime-level-xp", 11037, 0, 100000000L);
        // XP
        buildingPerBlock = longClamped(c, "xp.building-per-block", 1, 0, 1000000);
        fishingPerCatch = longClamped(c, "xp.fishing-per-catch", 12, 0, 1000000);
        enchantingPerLevel = longClamped(c, "xp.enchanting-per-level", 4, 0, 1000000);
        combatDefault = longClamped(c, "xp.combat-default", 6, 0, 1000000);
        xpMultiplierGlobal = doubleClamped(c, "xp.multiplier.global", 1.0, 0, 100);
        xpMultiplier = new HashMap<Skill, Double>();
        for (Skill s : Skill.values()) {
            xpMultiplier.put(s, doubleClamped(c, "xp.multiplier." + s.key(), 1.0, 0, 100));
        }
        blockXp = new HashMap<Material, long[]>();
        for (Skill skill : Skill.values()) {
            for (String line : c.getStringList("xp.blocks." + skill.key())) {
                long xp = SkillsValidate.xpEntryValue(line);
                Material m = materialOrNull(line);
                if (xp < 0) { warn("xp.blocks." + skill.key(), "bad entry '" + line + "', skipped"); continue; }
                if (m == null) continue; // newer material, absent on this tier
                blockXp.put(m, new long[]{skill.ordinal(), xp});
            }
        }
        // Per-material overrides win over every list above, so they
        // apply in a second pass (an interleaved pass let a later
        // skill's list overwrite an earlier skill's override).
        for (Skill skill : Skill.values()) {
            ConfigurationSection over = c.getConfigurationSection("xp.overrides." + skill.key());
            if (over != null) {
                for (String name : over.getKeys(false)) {
                    Material m = Material.matchMaterial(name.trim());
                    if (m == null) continue;
                    long xp = SkillsValidate.clampLong(over.getLong(name, 0), 0, 1000000);
                    blockXp.put(m, new long[]{skill.ordinal(), xp});
                }
            }
        }
        placingXp = new HashMap<Material, Long>();
        ConfigurationSection placing = c.getConfigurationSection("xp.placing");
        if (placing != null) {
            for (String name : placing.getKeys(false)) {
                Material m = Material.matchMaterial(name.trim());
                if (m == null) continue;
                placingXp.put(m, SkillsValidate.clampLong(placing.getLong(name, 0), 0, 1000000));
            }
        }
        mobXp = new HashMap<String, Long>();
        for (String line : c.getStringList("xp.mobs")) {
            long xp = SkillsValidate.xpEntryValue(line);
            if (xp < 0) { warn("xp.mobs", "bad entry '" + line + "', skipped"); continue; }
            mobXp.put(line.split(":")[0].trim().toUpperCase(Locale.ROOT), xp);
        }
        // Quests
        ZoneId z;
        String tz = c.getString("quests.timezone", "UTC");
        try { z = ZoneId.of(tz == null ? "UTC" : tz.trim()); }
        catch (Exception e) { warn("quests.timezone", "unknown timezone '" + tz + "', using UTC"); z = ZoneId.of("UTC"); }
        zone = z;
        dailyPools = new LinkedHashMap<String, List<Quests.Quest>>();
        for (String tier : new String[]{"easy", "medium", "hard"}) {
            dailyPools.put(tier, parseQuests(c, "quests.daily." + tier, tier));
        }
        weeklyPool = parseQuests(c, "quests.weekly", "weekly");
        // Jobs: built-in six (no Builder: placing is too loopable to
        // pay per XP), legacy pay-per-xp, then definitions override/add.
        jobs = new LinkedHashMap<String, JobDef>();
        addJob(c, "miner", "Miner", Skill.MINING, 3, Material.IRON_PICKAXE);
        addJob(c, "farmer", "Farmer", Skill.FARMING, 3, Material.IRON_HOE);
        addJob(c, "hunter", "Hunter", Skill.COMBAT, 4, Material.BOW);
        addJob(c, "lumberjack", "Lumberjack", Skill.FORAGING, 3, Material.IRON_AXE);
        addJob(c, "fisher", "Fisher", Skill.FISHING, 4, Material.FISHING_ROD);
        addJob(c, "enchanter", "Enchanter", Skill.ENCHANTING, 4, Material.ENCHANTING_TABLE);
        ConfigurationSection defs = c.getConfigurationSection("jobs.definitions");
        if (defs != null) {
            for (String id : defs.getKeys(false)) {
                String key = id.toLowerCase(Locale.ROOT);
                Skill skill = Skill.byKey(String.valueOf(defs.getString(id + ".skill", "")));
                JobDef old = jobs.get(key);
                if (skill == null) skill = old != null ? old.skill : null;
                if (skill == null) { warn("jobs.definitions." + id, "unknown skill, job skipped"); continue; }
                String display = defs.getString(id + ".display", old != null ? old.display : cap(key));
                long pay = SkillsValidate.clampLong(
                        defs.getLong(id + ".pay-per-xp", old != null ? old.payPerXp : 0), 0, 100000);
                Material icon = materialName(defs.getString(id + ".icon"),
                        old != null ? old.icon : Material.PAPER, "jobs.definitions." + id + ".icon");
                jobs.put(key, new JobDef(key, display, skill, pay, icon));
            }
        }
        for (String id : c.getStringList("jobs.disabled")) {
            jobs.remove(id.trim().toLowerCase(Locale.ROOT));
        }
        // Streak
        List<Integer> rewards = c.getIntegerList("streak.rewards");
        if (rewards.isEmpty()) rewards = java.util.Arrays.asList(200, 300, 450, 650, 900, 1300, 2000);
        streakRewards = new long[rewards.size()];
        for (int i = 0; i < rewards.size(); i++) {
            streakRewards[i] = SkillsValidate.clampLong(rewards.get(i), 0, 100000000L);
            if (streakRewards[i] != rewards.get(i)) warn("streak.rewards", "value clamped at index " + i);
        }
        streakKeyEveryDays = intClamped(c,
                "streak.key-every-days", 7, 0, 3650);
        streakItemEveryDays = intClamped(c,
                "streak.item-every-days", 30, 0, 3650);
        streakItem = material(c, "streak.item", Material.GOLDEN_APPLE);
        streakItemAmount = intClamped(c, "streak.item-amount", 3, 0, 64);
        // Telekinesis / magnet / feedback
        telekinesisWorlds = lowerSet(c.getStringList("telekinesis.world-blacklist"));
        List<String> magnetList = c.getStringList("magnet.world-blacklist");
        magnetWorlds = magnetList.isEmpty() ? telekinesisWorlds : lowerSet(magnetList);
        telekinesisBlocks = c.getBoolean("telekinesis.block-drops", true);
        telekinesisEntities = c.getBoolean("telekinesis.entity-drops", true);
        List<Integer> th = c.getIntegerList("magnet.thresholds");
        List<Integer> ra = c.getIntegerList("magnet.radii");
        if (th.isEmpty() || ra.isEmpty()) {
            if (!th.isEmpty() || !ra.isEmpty()) warn("magnet", "thresholds/radii incomplete, using defaults");
            th = java.util.Arrays.asList(25, 75, 150, 300);
            ra = java.util.Arrays.asList(3, 5, 7, 10);
        }
        int tiersCount = Math.min(th.size(), ra.size());
        if (th.size() != ra.size()) {
            warn("magnet", "thresholds (" + th.size() + ") and radii (" + ra.size()
                    + ") differ; using first " + tiersCount + " tier(s)");
        }
        magnetThresholds = new int[tiersCount];
        magnetRadii = new int[tiersCount];
        int prev = -1;
        for (int i = 0; i < tiersCount; i++) {
            int t = SkillsValidate.clampInt(th.get(i), 0, 100000);
            if (t <= prev) { warn("magnet.thresholds", "not increasing at index " + i + ", tier raised"); t = prev + 1; }
            prev = t;
            magnetThresholds[i] = t;
            magnetRadii[i] = SkillsValidate.clampInt(ra.get(i), 0, 32);
            if (magnetRadii[i] != ra.get(i)) warn("magnet.radii", "radius clamped at index " + i);
        }
        magnetIntervalTicks = intClamped(c, "magnet.interval-ticks", 10, 1, 1200);
        xpfbIntervalTicks = intClamped(c, "xpfb.interval-ticks", 20, 1, 1200);
        magnetPullItems = c.getBoolean("magnet.pull-items", true);
        magnetPullOrbs = c.getBoolean("magnet.pull-xp-orbs", true);
        magnetRespectOwner = c.getBoolean("magnet.respect-owner", true);
        magnetRespectPickupDelay = c.getBoolean("magnet.respect-pickup-delay", true);
        magnetSkipSpectators = c.getBoolean("magnet.skip-spectators", true);
        magnetMaxEntities = intClamped(c, "magnet.max-entities-per-player", 64, 0, 10000);
        // Skill buffs (difficulty never scales these).
        buffsEnabled = c.getBoolean("buffs.enabled", true);
        buffIntervalTicks = intClamped(c, "buffs.interval-ticks", 10, 1, 1200);
        List<String> buffList = c.getStringList("buffs.world-blacklist");
        buffWorlds = buffList.isEmpty() ? telekinesisWorlds : lowerSet(buffList);
        buffs = new HashMap<Skill, BuffCfg>();
        buffs.put(Skill.MINING, buffCfg(c, Skill.MINING,
                "extra-drop", "ore-xp", 0.25, 15, 0.5, 30));
        buffs.put(Skill.FARMING, buffCfg(c, Skill.FARMING,
                "extra-drop", "saturation", 0.25, 15, 0.01, 0.6));
        buffs.put(Skill.COMBAT, buffCfg(c, Skill.COMBAT,
                "damage", "crit", 0.2, 12, 0.15, 9));
        buffs.put(Skill.FORAGING, buffCfg(c, Skill.FORAGING,
                "extra-drop", "apple", 0.25, 15, 0.25, 15));
        buffs.put(Skill.FISHING, buffCfg(c, Skill.FISHING,
                "treasure", "catch-xp", 0.2, 12, 0.5, 30));
        buffs.put(Skill.ENCHANTING, buffCfg(c, Skill.ENCHANTING,
                "xp-gain", "lapis-refund", 0.25, 15, 0.25, 15));
        buffs.put(Skill.BUILDING, buffCfg(c, Skill.BUILDING,
                "fall-damage", "block-speed", 0.5, 30, 0.2, 12));
        // GUI
        titleSkills = str(c, "gui.titles.skills", "&d&l✦ SKILLS ✦");
        titleRoadmap = str(c, "gui.titles.roadmap", "{color}&l✦ {skill} &7Page {page}/{pages}");
        titleQuests = str(c, "gui.titles.quests", "&6&l✦ QUESTS ✦");
        titleJobs = str(c, "gui.titles.jobs", "&a&l✦ JOBS ✦");
        guiFiller = material(c, "gui.materials.filler", Material.BLACK_STAINED_GLASS_PANE);
        guiChecker = material(c, "gui.materials.checker", Material.GRAY_STAINED_GLASS_PANE);
        guiCorner = material(c, "gui.materials.corner", Material.PURPLE_STAINED_GLASS_PANE);
        // Legacy gui.materials.accent/close/back/prev-page/
        // next-page keys are ignored: nav materials are standard
        // (Back/Prev ARROW, page BOOK, Next SPECTRAL_ARROW, Close
        // BARRIER) and have no config keys.
        guiHeader = material(c, "gui.materials.header", Material.ENCHANTED_BOOK);
        guiLegend = material(c, "gui.materials.legend", Material.BOOK);
        guiStreak = material(c, "gui.materials.streak", Material.GOLDEN_APPLE);
        guiReset = material(c, "gui.materials.reset", Material.CLOCK);
        guiQuestEasy = material(c, "gui.materials.quest-easy", Material.LIME_CONCRETE);
        guiQuestMedium = material(c, "gui.materials.quest-medium", Material.YELLOW_CONCRETE);
        guiQuestHard = material(c, "gui.materials.quest-hard", Material.RED_CONCRETE);
        guiQuestReady = material(c, "gui.materials.quest-ready", Material.ORANGE_CONCRETE);
        guiQuestClaimed = material(c, "gui.materials.quest-claimed", Material.LIME_CONCRETE);
        guiQuestWeekly = material(c, "gui.materials.quest-weekly", Material.PURPLE_CONCRETE);
        guiRoadmapClaimed = material(c, "gui.materials.roadmap-claimed", Material.EMERALD);
        guiRoadmapNext = material(c, "gui.materials.roadmap-next", Material.GOLD_BLOCK);
        guiRoadmapLocked = material(c, "gui.materials.roadmap-locked", Material.COAL);
        guiRoadmapMilestone = material(c, "gui.materials.roadmap-milestone", Material.NETHER_STAR);
        guiRoadmapMilestoneClaimed = material(c, "gui.materials.roadmap-milestone-claimed", Material.EMERALD_BLOCK);
        skillIcons = new HashMap<Skill, Material>();
        for (Skill s : Skill.values()) {
            skillIcons.put(s, material(c, "gui.skill-icons." + s.key(), s.icon));
        }
        soundOpen = sound(c, "gui.sounds.open", Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        soundClick = sound(c, "gui.sounds.click", Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
        soundLevelUp = sound(c, "gui.sounds.level-up", Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        soundQuest = sound(c, "gui.sounds.quest-complete", Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.4f);
        soundJob = sound(c, "gui.sounds.job", Sound.UI_BUTTON_CLICK, 0.6f, 1.0f);
    }

    public int warningCount() { return warnings; }

    public SkillCurve buildCurve() {
        return new SkillCurve(maxLevel, cumA, cumB, targetCum, prizeBase, prizeGrowth,
                targetPrize, lxBase, lxLin, lxQuad, targetLevelXp);
    }

    public int magnetRadius(int totalLevel) {
        if (!featMagnet) return 0;
        return SkillCurve.magnetRadius(totalLevel, magnetThresholds, magnetRadii);
    }

    private BuffCfg buffCfg(FileConfiguration c, Skill skill,
                            String a, String b,
                            double aPer, double aMax,
                            double bPer, double bMax) {
        String base = "buffs." + skill.key();
        // Building fall reduction is hard-capped at 75% total in
        // enforcement, so its config max clamps there too: lore
        // can never promise more than the listener applies.
        double aCap = skill == Skill.BUILDING
                ? SkillBuffs.FALL_REDUCTION_CAP_PERCENT : 100;
        List<Material> treasure = new ArrayList<Material>();
        if (skill == Skill.FISHING) {
            List<String> names = c.getStringList(base + ".treasure.items");
            if (names.isEmpty()) {
                names = java.util.Arrays.asList("NAME_TAG", "SADDLE", "BOW",
                        "FISHING_ROD", "ENCHANTED_BOOK", "NAUTILUS_SHELL",
                        "HEART_OF_THE_SEA");
            }
            for (String name : names) {
                Material m = Material.matchMaterial(name.trim());
                if (m != null && m.isItem()) treasure.add(m);
            }
        }
        return new BuffCfg(
                c.getBoolean(base + ".enabled", true),
                c.getBoolean(base + "." + a + ".enabled", true),
                c.getBoolean(base + "." + b + ".enabled", true),
                doubleClamped(c, base + "." + a + ".per-level", aPer, 0, 100),
                doubleClamped(c, base + "." + a + ".max", aMax, 0, aCap),
                doubleClamped(c, base + "." + b + ".per-level", bPer, 0, 100),
                doubleClamped(c, base + "." + b + ".max", bMax, 0, 100),
                doubleClamped(c, base + ".crit.damage-multiplier", 1.5, 1, 10),
                c.getBoolean(base + ".apply-to-players", true),
                treasure);
    }

    private void addJob(FileConfiguration c, String id, String display, Skill skill,
                        long defaultPay, Material icon) {
        long pay = longClamped(c, "jobs.pay-per-xp." + id, defaultPay, 0, 100000);
        jobs.put(id, new JobDef(id, display, skill, pay, icon));
    }

    private List<Quests.Quest> parseQuests(FileConfiguration c, String path, String tier) {
        List<Quests.Quest> out = new ArrayList<Quests.Quest>();
        for (String line : c.getStringList(path)) {
            long[] f = SkillsValidate.questFields(line);
            if (f == null) { warn(path, "bad quest '" + line + "', skipped"); continue; }
            Material m = materialOrNull(line);
            // Quest items are delivered from inventory: item only.
            if (m == null || !m.isItem()) continue;
            out.add(new Quests.Quest(tier + ":" + m.name(), "", m, (int) f[0], f[1], f[2], (int) f[3]));
        }
        return out;
    }

    private static Material materialOrNull(String line) {
        if (line == null) return null;
        return Material.matchMaterial(line.split(":")[0].trim());
    }

    private static Set<String> lowerSet(List<String> names) {
        Set<String> out = new HashSet<String>();
        if (names != null) for (String n : names) {
            if (n != null && !n.trim().isEmpty()) out.add(n.trim().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static String cap(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void warn(String path, String detail) {
        warnings++;
        log.warning("config " + path + ": " + detail);
    }

    private int intClamped(FileConfiguration c, String path, int def, int min, int max) {
        int v = c.getInt(path, def);
        int out = SkillsValidate.clampInt(v, min, max);
        if (out != v) warn(path, v + " clamped to " + out);
        return out;
    }

    private long longClamped(FileConfiguration c, String path, long def, long min, long max) {
        long v = c.getLong(path, def);
        long out = SkillsValidate.clampLong(v, min, max);
        if (out != v) warn(path, v + " clamped to " + out);
        return out;
    }

    private double doubleClamped(FileConfiguration c, String path, double def, double min, double max) {
        double v = c.getDouble(path, def);
        double out = SkillsValidate.clampDouble(v, min, max, def);
        if (out != v) warn(path, v + " corrected to " + out);
        return out;
    }

    private String str(FileConfiguration c, String path, String def) {
        String v = c.getString(path);
        return v == null || v.isEmpty() ? def : v;
    }

    private Material material(FileConfiguration c, String path, Material def) {
        return materialName(c.getString(path), def, path);
    }

    private Material materialName(String name, Material def, String path) {
        if (name == null || name.trim().isEmpty()) return def;
        Material m = Material.matchMaterial(name.trim());
        if (m == null || !m.isItem()) {
            warn(path, "unknown or non-item material '" + name + "' on this server, using " + def.name());
            return def;
        }
        return m;
    }

    private SoundCfg sound(FileConfiguration c, String path, Sound def, float defVol, float defPitch) {
        String name = c.getString(path + ".sound");
        Sound sound = def;
        if (name != null && !name.trim().isEmpty()) {
            if (name.trim().equalsIgnoreCase("none")) sound = null;
            else {
                try { sound = Sound.valueOf(name.trim().toUpperCase(Locale.ROOT)); }
                catch (IllegalArgumentException e) {
                    warn(path + ".sound", "unknown sound '" + name + "', using " + def.name());
                }
            }
        }
        float vol = (float) doubleClamped(c, path + ".volume", defVol, 0, 10);
        float pitch = (float) doubleClamped(c, path + ".pitch", defPitch, 0.1, 2);
        return new SoundCfg(sound, vol, pitch);
    }
}
