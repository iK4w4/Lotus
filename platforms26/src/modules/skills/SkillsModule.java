package io.github.ik4w4.lotus.modules.skills;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.ik4w4.lotus.modules.core.CoreModule;
import io.github.ik4w4.lotus.platform.Data;
import io.github.ik4w4.lotus.platform.Fx;
import io.github.ik4w4.lotus.platform.Gui;
import io.github.ik4w4.lotus.platform.It;
import io.github.ik4w4.lotus.platform.Cfg;
import io.github.ik4w4.lotus.platform.Cmd;
import io.github.ik4w4.lotus.platform.Lotus;
import io.github.ik4w4.lotus.platform.Txt;
import io.github.ik4w4.lotus.platform.Perm;
import io.github.ik4w4.lotus.skills.SkillBuffs;
import io.github.ik4w4.lotus.skills.SkillCurve;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * LotusSkills for Fabric/NeoForge 26.3 (common code, no loader imports).
 * 7 skills cap 60, XP from block-break/kill hooks, daily+weekly delivery
 * quests, jobs, login streak, Telekinesis/Magnet toggles.
 * Numbers are the Paper config.yml defaults (normal difficulty base);
 * pure math is compile-included from the Paper tree (SkillCurve, SkillBuffs).
 * Data keys: skill.<key>.xp, skill.<key>.claimed, skill.<key>.daily,
 * job, quest.*, streak.*, telekinesis, magnet, xpfb.
 */
public final class SkillsModule implements Lotus.Module {

    public static final int MAX_LEVEL = 60;
    /** cum60=54,442 XP, lifetime prize 119,504 Coins/skill,
     *  lifetime Level XP 11,037/skill (exact Paper targets). */
    public static final SkillCurve CURVE = new SkillCurve(
            MAX_LEVEL, 20, 6.75, 54442, 73, 1.088024, 119504,
            29, 2.5, 0.08, 11037);
    private static final int[] MAGNET_THRESHOLDS = {25, 75, 150, 300};
    private static final int[] MAGNET_RADII = {3, 5, 7, 10};
    private static final Map<Integer, Integer> KEY_COUNTS =
            Map.of(10, 1, 20, 1, 30, 2, 40, 2, 50, 3, 60, 5);
    private static final long[] STREAK_REWARDS = {200, 300, 450, 650, 900, 1300, 2000};

    enum Skill {
        MINING("mining", "Mining", "&b", "diamond_pickaxe",
                "&7Extra ore drop chance: &a", 0.25, 15, "&7Experience from ores: &a+", 0.5, 30),
        FARMING("farming", "Farming", "&a", "wheat",
                "&7Extra crop drop chance: &a", 0.25, 15, "&7Saturation per harvest: &a+", 0.01, 0.6),
        COMBAT("combat", "Combat", "&c", "diamond_sword",
                "&7Damage dealt: &a+", 0.2, 12, "&7Critical hits deal x{crit}: &a", 0.15, 9),
        FORAGING("foraging", "Foraging", "&2", "oak_log",
                "&7Extra log drop chance: &a", 0.25, 15, "&7Apple drop chance: &a", 0.25, 15),
        FISHING("fishing", "Fishing", "&3", "fishing_rod",
                "&7Treasure on catch: &a", 0.2, 12, "&7Experience per catch: &a+", 0.5, 30),
        ENCHANTING("enchanting", "Enchanting", "&d", "enchanting_table",
                "&7All experience gained: &a+", 0.25, 15, "&7Lapis refund chance: &a", 0.25, 15),
        BUILDING("building", "Building", "&e", "bricks",
                "&7Fall damage taken: &a-", 0.5, 30, "&7Speed holding a block: &a+", 0.2, 12);

        final String key, display, color, icon, buff1, buff2;
        final double per1, max1, per2, max2;
        Skill(String key, String display, String color, String icon,
              String buff1, double per1, double max1,
              String buff2, double per2, double max2) {
            this.key = key; this.display = display; this.color = color; this.icon = icon;
            this.buff1 = buff1; this.per1 = per1; this.max1 = max1;
            this.buff2 = buff2; this.per2 = per2; this.max2 = max2;
        }
        static Skill byKey(String k) {
            for (Skill s : values()) if (s.key.equalsIgnoreCase(k)) return s;
            return null;
        }
        String buffLine(int level, boolean first) {
            double v = SkillBuffs.percentAt(level, first ? per1 : per2, first ? max1 : max2);
            String text = this == FARMING && !first
                    ? SkillBuffs.formatNumber(v)
                    : SkillBuffs.formatPercent(v);
            return (first ? buff1 : buff2) + text;
        }
    }

    /** Block id (no namespace) -> {skill ordinal, XP}. Paper xp.blocks table. */
    private static final Map<String, long[]> BLOCK_XP = new HashMap<>();
    /** Entity id (no namespace) -> Combat XP. Paper xp.mobs; others default 6. */
    private static final Map<String, Long> MOB_XP = new HashMap<>();
    private static final long COMBAT_DEFAULT_XP = 6;

    static {
        String[][] mining = {{"stone", "2"}, {"cobblestone", "1"}, {"coal_ore", "6"},
                {"deepslate_coal_ore", "6"}, {"iron_ore", "10"}, {"deepslate_iron_ore", "10"},
                {"gold_ore", "14"}, {"deepslate_gold_ore", "14"}, {"redstone_ore", "10"},
                {"deepslate_redstone_ore", "10"}, {"lapis_ore", "12"},
                {"deepslate_lapis_ore", "12"}, {"diamond_ore", "30"},
                {"deepslate_diamond_ore", "30"}, {"emerald_ore", "36"},
                {"deepslate_emerald_ore", "36"}, {"nether_quartz_ore", "8"},
                {"nether_gold_ore", "8"}, {"ancient_debris", "60"}, {"obsidian", "8"},
                {"copper_ore", "6"}, {"deepslate_copper_ore", "6"}};
        String[][] foraging = {{"oak_log", "3"}, {"spruce_log", "3"}, {"birch_log", "3"},
                {"jungle_log", "3"}, {"acacia_log", "3"}, {"dark_oak_log", "3"},
                {"mangrove_log", "3"}, {"cherry_log", "3"}, {"crimson_stem", "3"},
                {"warped_stem", "3"}, {"oak_wood", "3"}, {"spruce_wood", "3"},
                {"birch_wood", "3"}, {"jungle_wood", "3"}, {"acacia_wood", "3"},
                {"dark_oak_wood", "3"}, {"mangrove_roots", "2"}, {"bamboo_block", "2"}};
        String[][] farming = {{"wheat", "3"}, {"carrots", "3"}, {"potatoes", "3"},
                {"beetroots", "3"}, {"nether_wart", "4"}, {"sugar_cane", "2"},
                {"bamboo", "2"}, {"kelp_plant", "2"}, {"melon", "4"}, {"pumpkin", "4"},
                {"cocoa", "4"}, {"sweet_berry_bush", "3"}, {"cave_vines", "3"},
                {"cave_vines_plant", "3"}, {"chorus_plant", "4"}, {"chorus_flower", "4"},
                {"torchflower", "5"}, {"pitcher_crop", "5"}};
        putBlocks(Skill.MINING, mining);
        putBlocks(Skill.FORAGING, foraging);
        putBlocks(Skill.FARMING, farming);
        String[][] mobs = {{"zombie", "6"}, {"skeleton", "6"}, {"spider", "6"},
                {"creeper", "8"}, {"enderman", "14"}, {"blaze", "14"},
                {"wither_skeleton", "16"}, {"warden", "100"}, {"wither", "100"},
                {"ender_dragon", "100"}};
        for (String[] m : mobs) MOB_XP.put(m[0], Long.parseLong(m[1]));
    }

    private static void putBlocks(Skill skill, String[][] rows) {
        for (String[] r : rows) {
            BLOCK_XP.put(r[0], new long[]{skill.ordinal(), Long.parseLong(r[1])});
        }
    }

    @Override public String id() { return "lotusskills"; }

    // ---------- static API / state ----------

    private static Data data(ServerPlayer p) { return Data.of(p.getUUID()); }
    private static long xpOf(ServerPlayer p, Skill s) {
        return data(p).getLong("skill." + s.key + ".xp", 0);
    }
    public static int skillLevel(ServerPlayer p, String key) {
        Skill s = Skill.byKey(key);
        return s == null ? 1 : CURVE.levelForXp(xpOf(p, s));
    }
    public static int totalLevel(ServerPlayer p) {
        int total = 0;
        for (Skill s : Skill.values()) total += CURVE.levelForXp(xpOf(p, s));
        return total;
    }
    public static int magnetRadius(ServerPlayer p) {
        return SkillCurve.magnetRadius(totalLevel(p),
                magnetThresholds(), magnetRadii());
    }
    // ---- config catalogs (Paper LotusSkills keys) ----
    private static int[] cfgInts(String key, int[] def) {
        java.util.List<String> raw = Cfg.list(key, java.util.List.of());
        if (raw.isEmpty()) return def;
        java.util.List<Integer> out = new ArrayList<>();
        for (String v : raw) try { out.add(Integer.parseInt(v.trim())); }
            catch (Exception ignored) {}
        return out.isEmpty() ? def
                : out.stream().mapToInt(Integer::intValue).toArray();
    }
    private static int[] magnetThresholds() {
        return cfgInts("magnet.thresholds", MAGNET_THRESHOLDS);
    }
    private static int[] magnetRadii() {
        int[] r = cfgInts("magnet.radii", MAGNET_RADII);
        int n = Math.min(r.length, magnetThresholds().length);
        int[] out = new int[Math.max(1, n)];
        for (int i = 0; i < out.length; i++)
            out[i] = Math.max(0, Math.min(32, r[Math.min(i, r.length - 1)]));
        return out;
    }
    private static long[] streakRewards() {
        java.util.List<String> raw = Cfg.list("streak.rewards", java.util.List.of());
        if (raw.isEmpty()) return STREAK_REWARDS;
        java.util.List<Long> out = new ArrayList<>();
        for (String v : raw) try { out.add(Math.max(0, Long.parseLong(v.trim()))); }
            catch (Exception ignored) {}
        return out.isEmpty() ? STREAK_REWARDS
                : out.stream().mapToLong(Long::longValue).toArray();
    }
    private static int keyCount(int level) {
        return (int) Math.max(0, Cfg.lng("skills.key-counts." + level,
                KEY_COUNTS.getOrDefault(level, 0)));
    }
    private static String dim(ServerPlayer p) {
        return p.level().dimension().identifier().toString();
    }
    private static boolean teleBlocked(ServerPlayer p) {
        return Cfg.worldBlocked(dim(p), "telekinesis.world-blacklist");
    }
    private static boolean buffBlocked(ServerPlayer p) {
        // Paper: empty buffs list = same as telekinesis list.
        return Cfg.list("buffs.world-blacklist", java.util.List.of()).isEmpty()
                ? teleBlocked(p)
                : Cfg.worldBlocked(dim(p), "buffs.world-blacklist");
    }
    private static String buffName(Skill s, boolean first) {
        return switch (s) {
            case MINING -> first ? "extra-drop" : "ore-xp";
            case FARMING -> first ? "extra-drop" : "saturation";
            case COMBAT -> first ? "damage" : "crit";
            case FORAGING -> first ? "extra-drop" : "apple";
            case FISHING -> first ? "treasure" : "catch-xp";
            case ENCHANTING -> first ? "xp-gain" : "lapis-refund";
            case BUILDING -> first ? "fall-damage" : "block-speed";
        };
    }
    private static double buffPer(Skill s, boolean first) {
        return Math.max(0, Cfg.dbl("buffs." + s.key + "." + buffName(s, first)
                + ".per-level", first ? s.per1 : s.per2));
    }
    private static double buffMax(Skill s, boolean first) {
        return Math.max(0, Cfg.dbl("buffs." + s.key + "." + buffName(s, first)
                + ".max", first ? s.max1 : s.max2));
    }
    private static boolean buffEnabled(Skill s, boolean first) {
        return Cfg.bool("buffs.enabled", true)
                && Cfg.bool("buffs." + s.key + ".enabled", true)
                && Cfg.bool("buffs." + s.key + "." + buffName(s, first)
                        + ".enabled", true);
    }
    private static String buffLineCfg(Skill s, int level, boolean first) {
        boolean enabled = buffEnabled(s, first);
        double v = enabled
                ? SkillBuffs.percentAt(level, buffPer(s, first), buffMax(s, first)) : 0;
        String text = !enabled ? "&cOff"
                : s == Skill.FARMING && !first
                ? SkillBuffs.formatNumber(v) : SkillBuffs.formatPercent(v);
        String label = (first ? s.buff1 : s.buff2).replace("{crit}",
                SkillBuffs.formatNumber(Math.max(1,
                        Cfg.dbl("buffs.combat.crit.damage-multiplier", 1.5))));
        return label + text;
    }
    /** Block XP from xp.blocks.<skill> lists + xp.overrides (Paper);
     *  shipped lists equal the built-in table. */
    private static long[] blockXp(String blockId) {
        String id = stripNamespace(blockId);
        for (Skill s : Skill.values()) {
            long ov = Cfg.lng("xp.overrides." + s.key + "."
                    + id.toUpperCase(java.util.Locale.ROOT), -1);
            if (ov >= 0) return new long[]{s.ordinal(), ov};
        }
        for (Skill s : new Skill[]{Skill.MINING, Skill.FORAGING, Skill.FARMING}) {
            for (String row : Cfg.list("xp.blocks." + s.key, java.util.List.of())) {
                String[] a = row.split(":");
                if (a.length == 2 && stripNamespace(a[0]).equals(id)) {
                    try { return new long[]{s.ordinal(),
                            Math.max(0, Long.parseLong(a[1].trim()))}; }
                    catch (Exception ignored) {}
                }
            }
        }
        return BLOCK_XP.get(id);
    }
    private static long mobXp(String entityId) {
        String id = stripNamespace(entityId);
        for (String row : Cfg.list("xp.mobs", java.util.List.of())) {
            String[] a = row.split(":");
            if (a.length == 2 && stripNamespace(a[0]).equals(id)) {
                try { return Math.max(0, Long.parseLong(a[1].trim())); }
                catch (Exception ignored) {}
            }
        }
        return MOB_XP.getOrDefault(id,
                Math.max(0, Cfg.lng("xp.combat-default", COMBAT_DEFAULT_XP)));
    }
    private static java.time.ZoneId questZone() {
        try { return java.time.ZoneId.of(Cfg.get("quests.timezone", "UTC")); }
        catch (Exception e) { return ZoneOffset.UTC; }
    }
    public static boolean telekinesisUnlocked(ServerPlayer p) {
        return CoreModule.levelOf(p) >= CoreModule.telekinesisUnlockLevel();
    }
    private static String emblem(int level) {
        return level >= 60 ? "&6✦ Eternal" : level >= 45 ? "&d♛ Grandmaster"
                : level >= 30 ? "&b★ Master" : null;
    }

    // ---------- XP award ----------

    /** Aggregated actionbar feedback, flushed once a second (Paper xpfb). */
    private static final Map<UUID, Map<Skill, Long>> PENDING = new HashMap<>();
    private static final Map<UUID, Boolean> PENDING_DAILY = new HashMap<>();
    private long tickCount;

    /** Award skill XP by key (for hooks and other modules). Returns new level. */
    public static int addSkillXp(ServerPlayer p, String key, long base) {
        Skill s = Skill.byKey(key);
        return s == null ? 1 : award(p, s, base);
    }

    private static int award(ServerPlayer p, Skill skill, long base) {
        return award(p, skill, base, false);
    }

    /** Admin grants are exact: no creative/spectator block, no daily
     *  double, no job pay. Normal gains keep all three rules. */
    private static int award(ServerPlayer p, Skill skill, long base, boolean admin) {
        if (base <= 0 || (!admin && (p.isCreative() || p.isSpectator()))) {
            return CURVE.levelForXp(xpOf(p, skill));
        }
        Data d = data(p);
        long scaledBase = base;
        if (!admin) { // xp.multiplier global x per-skill, then difficulty
            double mult = Math.max(0, Cfg.dbl("xp.multiplier.global", 1.0))
                    * Math.max(0, Cfg.dbl("xp.multiplier." + skill.key, 1.0));
            scaledBase = Math.round(base * mult);
            if (scaledBase <= 0) return CURVE.levelForXp(xpOf(p, skill));
        }
        long amount = admin ? base : Cfg.scaleSkillXp(scaledBase);
        long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        boolean daily = !admin && Cfg.bool("skills.daily-bonus-enabled", true)
                && d.getLong("skill." + skill.key + ".daily", -1) != today;
        if (daily) { // first gain today: +daily-bonus-percent (100 = double)
            d.setLong("skill." + skill.key + ".daily", today);
            amount += Math.round(amount * Math.max(0,
                    Cfg.dbl("skills.daily-bonus-percent", 100)) / 100.0);
        }
        long before = xpOf(p, skill);
        int oldLevel = CURVE.levelForXp(before);
        // XP keeps accumulating past the Lv60 cap (Paper parity:
        // job pay and feedback continue at MAX). Overflow guard
        // only, never a cap discard.
        long after = before + amount;
        if (after < before) after = Long.MAX_VALUE / 2;
        int newLevel = CURVE.levelForXp(after);
        int claimed = (int) d.getLong("skill." + skill.key + ".claimed", 1);
        // Persist XP + claimed before paying prizes: never double-pay.
        d.setLong("skill." + skill.key + ".xp", after);
        if (newLevel > claimed) d.setLong("skill." + skill.key + ".claimed", newLevel);
        // Job pay: base (pre-difficulty) XP x rate x coins, one
        // lever (was granted-XP x coins = 5.33x super-easy).
        Job job = Job.byId(d.get("job", ""));
        if (!admin && job != null && job.skill == skill && amount > 0
                && Cfg.feat("jobs") && !jobDisabled(job)) {
            long rate = jobPay(job);
            long pay = scaledBase > 1_000_000_000L / Math.max(1, rate)
                    ? 1_000_000_000L : scaledBase * rate;
            Lotus.coins(p, Math.min(1_000_000_000L, Cfg.scaleCoins(pay)),
                    "job pay");
        }
        if (!admin && amount > 0) queueFeedback(p, skill, amount, daily);
        int firstPrize = Math.max(oldLevel + 1, claimed + 1);
        if (newLevel >= firstPrize) payPrizes(p, skill, firstPrize, newLevel);
        return newLevel;
    }

    /** Coins + Level XP + crate keys + milestone items for a level range. */
    private static void payPrizes(ServerPlayer p, Skill skill, int first, int last) {
        long coins = 0, levelXp = 0;
        int keys = 0;
        List<String> items = new ArrayList<>();
        for (int l = first; l <= last; l++) {
            // Per-level scaling, same rounding as Paper level-ups.
            coins += Cfg.scaleCoins(CURVE.prizeCoins(l));
            levelXp += CURVE.levelXpReward(l);
            keys += keyCount(l);
            String milestone = Cfg.get("skills.milestone-items." + l, null);
            if (milestone != null && !milestone.isBlank()) {
                String[] a = milestone.split(":");
                int n = 1;
                if (a.length > 1) try { n = Math.max(1,
                        Integer.parseInt(a[1].trim())); } catch (Exception ignored) {}
                String mat = a[0].trim().toLowerCase(java.util.Locale.ROOT);
                giveItem(p, mat, n);
                items.add("+" + n + "x " + pretty(mat));
            }
        }
        long paid = coins > 0 ? Lotus.coins(p, coins, "skill prize") : 0;
        if (keys > 0) giveCrateKeys(p, keys);
        StringBuilder msg = new StringBuilder("&6&l★ " + skill.color + skill.display
                + " &fLevel " + last + " &7· &6+" + CoreModule.formatCoins(paid)
                + " Coins &7· &b+" + CoreModule.formatCoins(Cfg.scaleLevelXp(levelXp)) + " Level experience");
        if (keys > 0) msg.append(" &7· &d+").append(keys).append("x Crate Key");
        for (String item : items) msg.append(" &7· &e").append(item);
        String emblem = emblem(last);
        if (emblem != null && (first <= 30 && last >= 30 || first <= 45 && last >= 45
                || first <= 60 && last >= 60)) {
            msg.append(" &7· ").append(emblem);
        }
        Lotus.msg(p, msg.toString());
        if (paid < coins) {
            Lotus.msg(p, "&c⚠ Purse full: &6" + CoreModule.formatCoins(coins - paid)
                    + " Coins &cnot paid");
        }
        if (levelXp > 0) CoreModule.addLevelXp(p, levelXp);
    }

    private static void queueFeedback(ServerPlayer p, Skill skill, long amount, boolean daily) {
        if (!Cfg.feat("xpfb") || "off".equals(data(p).get("xpfb", "on"))) return;
        PENDING.computeIfAbsent(p.getUUID(), k -> new HashMap<>())
                .merge(skill, amount, Long::sum);
        if (daily) PENDING_DAILY.put(p.getUUID(), true);
    }

    @Override public void onTick(MinecraftServer server) {
        tickCount++;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            watchFishing(p);
            watchEnchanting(p);
            checkPlacements(p);
            if (tickCount % Math.max(1, Cfg.lng("magnet.interval-ticks", 10)) == 0)
                magnetTick(p);
            if (tickCount % Math.max(1, Cfg.lng("buffs.interval-ticks", 10)) == 0)
                buildingSpeed(p);
        }
        if (tickCount % Math.max(1, Cfg.lng("xpfb.interval-ticks", 20)) != 0
                || PENDING.isEmpty()) return;
        for (Map.Entry<UUID, Map<Skill, Long>> e : new HashMap<>(PENDING).entrySet()) {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) continue;
            List<String> parts = new ArrayList<>();
            for (Map.Entry<Skill, Long> gain : e.getValue().entrySet()) {
                Skill s = gain.getKey();
                long xp = xpOf(p, s);
                String progress = CURVE.isMaxLevel(xp) ? "&6Maximum"
                        : "&f" + CoreModule.formatCoins(CURVE.xpIntoLevel(xp)) + "/"
                                + CoreModule.formatCoins(CURVE.xpNeededForNext(xp))
                                + " &a" + CURVE.progressPercent(xp) + "%";
                parts.add(s.color + "+" + CoreModule.formatCoins(gain.getValue()) + " " + s.display + " experience &7· " + progress);
            }
            String line = String.join(" &7| ", parts);
            if (Boolean.TRUE.equals(PENDING_DAILY.get(e.getKey()))) {
                line = "&6★ Daily +100% &7| " + line;
            }
            p.sendSystemMessage(Txt.c(line), true);
        }
        PENDING.clear();
        PENDING_DAILY.clear();
    }

    // ---------- hooks ----------

    @Override public void onBlockBreak(ServerPlayer p, String blockId) {
        long[] hit = blockXp(blockId);
        if (hit != null) award(p, Skill.values()[(int) hit[0]], hit[1]);
    }

    @Override public void onKill(ServerPlayer p, String entityId) {
        if ("player".equals(stripNamespace(entityId))) return;
        award(p, Skill.COMBAT, mobXp(entityId));
    }

    private static String stripNamespace(String id) {
        if (id == null) return "";
        int colon = id.indexOf(':');
        return (colon >= 0 ? id.substring(colon + 1) : id).toLowerCase(java.util.Locale.ROOT);
    }

    @Override public void onJoin(ServerPlayer p) {
        if (!Cfg.feat("streak")) return;
        Data d = data(p);
        long today = LocalDate.now(ZoneOffset.UTC).toEpochDay();
        long last = d.getLong("streak.day", -1);
        if (last == today) return;
        long streak = last == today - 1 ? d.getLong("streak.count", 0) + 1 : 1;
        d.setLong("streak.day", today);
        d.setLong("streak.count", streak);
        long[] rewards = streakRewards();
        long coins = Cfg.scaleCoins(rewards[(int) Math.min(streak, rewards.length) - 1]);
        long paid = Lotus.coins(p, coins, "streak");
        StringBuilder msg = new StringBuilder("&6&l🎁 Streak Day " + streak
                + " &7· &6+" + CoreModule.formatCoins(paid) + " Coins");
        long keyEvery = Cfg.lng("streak.key-every-days", 7);
        if (keyEvery > 0 && streak % keyEvery == 0) {
            giveCrateKeys(p, 1); msg.append(" &7· &d+Crate Key"); }
        long itemEvery = Cfg.lng("streak.item-every-days", 30);
        if (itemEvery > 0 && streak % itemEvery == 0) {
            String mat = Cfg.mat("streak.item", "golden_apple");
            int n = (int) Math.max(1, Cfg.lng("streak.item-amount", 3));
            giveItem(p, mat, n);
            msg.append(" &7· &e+").append(n).append("x ").append(pretty(mat)); }
        Lotus.msg(p, msg.toString());
        if (paid < coins) {
            Lotus.msg(p, "&c⚠ Purse full: &6"
                    + CoreModule.formatCoins(coins - paid)
                    + " Coins &cnot paid");
        }
    }

    // ---------- items ----------

    /** Full inventory: leftover goes to crate pending collect, never dropped. */
    static void giveItem(ServerPlayer p, String material, int count) {
        int left = count;
        while (left > 0) {
            int n = Math.min(64, left);
            ItemStack stack = It.make(material, n, null);
            It.give(p,stack);
            left -= n - stack.getCount();
            if (stack.getCount() > 0) break;
        }
        if (left > 0) {
            data(p).addLong("chance.pending." + material, left, 0, Long.MAX_VALUE);
            Lotus.msg(p, "&e⚠ Inventory full: &f" + left + "x " + material
                    + " &epending &7· &e/lotus crate collect");
        }
    }

    static void giveCrateKeys(ServerPlayer p, int count) {
        int left = count;
        while (left > 0) {
            int n = Math.min(64, left);
            ItemStack stack = It.make("tripwire_hook", n, "&f&lCommon Crate Key",
                    "&7Opens the &fCommon Crate&7.", "&e▶ Use &f/lotus crate",
                    "", "&f&lCOMMON \u00b7 KEY");
            It.tag(stack, "crate_key", "common");
            It.give(p,stack);
            left -= n - stack.getCount();
            if (stack.getCount() > 0) break;
        }
        if (left > 0) { // stored keys materialize when crate GUI opens
            data(p).addLong("chance.keys.common", left, 0, Long.MAX_VALUE);
            Lotus.msg(p, "&e⚠ Inventory full: &f" + left
                    + " &eCrate Keys stored &7· open &e/lotus crate");
        }
    }

    private static void drop(ServerPlayer p, ItemStack stack) {
        ItemEntity entity = new ItemEntity(p.level(), p.getX(), p.getY() + 0.5, p.getZ(), stack);
        p.level().addFreshEntity(entity);
    }


    // ---------- effect pipeline: buffs / telekinesis / magnet ----------

    @Override public int phase() { return 3; }

    private static boolean eligible(ServerPlayer p) {
        return !p.isCreative() && !p.isSpectator();
    }
    private double buff(ServerPlayer p, Skill s, boolean first) {
        if (!eligible(p) || !buffEnabled(s, first) || buffBlocked(p)) return 0;
        int level = CURVE.levelForXp(xpOf(p, s));
        return SkillBuffs.percentAt(level, buffPer(s, first), buffMax(s, first));
    }
    private boolean teleBase(ServerPlayer p) {
        return eligible(p) && Cfg.feat("telekinesis")
                && telekinesisUnlocked(p) && !teleBlocked(p)
                && !"off".equals(data(p).get("telekinesis", "on"));
    }
    @Override public boolean telekinesisOn(ServerPlayer p) {
        return teleBase(p) && Cfg.bool("telekinesis.block-drops", true);
    }
    private boolean magnetOn(ServerPlayer p) {
        boolean blocked = Cfg.list("magnet.world-blacklist",
                java.util.List.of()).isEmpty() ? teleBlocked(p)
                : Cfg.worldBlocked(dim(p), "magnet.world-blacklist");
        return (!p.isCreative()
                && !(Cfg.bool("magnet.skip-spectators", true)
                    && p.isSpectator()))
                && Cfg.feat("magnet") && !blocked
                && !"off".equals(data(p).get("magnet", "on"))
                && magnetRadius(p) > 0;
    }

    /** Combat buff (damage + crit, one crit proc vs Critical enchant)
     *  and Building fall reduction. Fall floor enforced in Fx. */
    @Override public void onDamage(Fx.Dmg d) {
        if (d.victim instanceof ServerPlayer sp && d.fall()) {
            double red = buff(sp, Skill.BUILDING, true);
            if (red > 0) {
                d.amount *= (float) (1.0 - Math.min(75.0, red) / 100.0);
            }
        }
        ServerPlayer atk = d.attackerPlayer();
        if (atk == null || atk == d.victim || !eligible(atk)) return;
        if (d.victim instanceof ServerPlayer
                && !Cfg.bool("buffs.combat.apply-to-players", true)) return;
        double dmgPct = buff(atk, Skill.COMBAT, true);
        double critChance = buff(atk, Skill.COMBAT, false);
        if (dmgPct <= 0 && critChance <= 0) return;
        boolean crit = !d.critClaimed && Fx.roll(critChance);
        if (crit) d.critClaimed = true;
        d.amount = (float) SkillBuffs.combatDamage(d.amount, dmgPct, crit,
                        Math.max(1, Cfg.dbl("buffs.combat.crit.damage-multiplier", 1.5)));
    }

    private Skill blockSkill(BlockState state) {
        long[] hit = blockXp(Fx.blockId(state));
        return hit == null ? null : Skill.values()[(int) hit[0]];
    }

    /** Apple chance, Farming saturation, ore-XP scope. Skill XP
     *  itself still awards through onBlockBreak. */
    @Override public void onBlockBreakEx(ServerPlayer p, BlockState state,
            BlockPos pos, boolean tele) {
        if (!eligible(p)) return;
        Skill skill = blockSkill(state);
        if (skill == null) return;
        if (skill == Skill.MINING) Fx.markXpScope(p, "ore", 200);
        if (skill == Skill.FORAGING && Fx.roll(buff(p, Skill.FORAGING, false))) {
            ItemStack apple = It.make("apple", 1, null);
            if (tele) Fx.giveOrDrop(p, apple);
            else dropAt(p, pos, apple);
        }
        if (skill == Skill.FARMING) {
            double gain = buff(p, Skill.FARMING, false);
            if (gain > 0) {
                var food = p.getFoodData();
                food.setSaturation((float) Math.min(20.0,
                        food.getSaturationLevel() + gain));
            }
        }
    }
    private void dropAt(ServerPlayer p, BlockPos pos, ItemStack stack) {
        ItemEntity e = new ItemEntity(p.level(),
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack);
        e.setDefaultPickUpDelay();
        p.level().addFreshEntity(e);
    }

    /** Extra-drop buff (Mining/Farming/Foraging): +1 plain item,
     *  one proc per block vs Fortune Soul (Fx claim). */
    private ItemStack extraDrop(ServerPlayer p, BlockState state, BlockPos pos,
            List<ItemStack> drops) {
        if (!eligible(p) || drops.isEmpty()) return null;
        Skill skill = blockSkill(state);
        if (skill != Skill.MINING && skill != Skill.FARMING
                && skill != Skill.FORAGING) return null;
        if (!Fx.roll(buff(p, skill, true))) return null;
        if (!Fx.claimExtraDrop(pos)) return null;
        ItemStack pick = drops.get(Fx.RNG.nextInt(drops.size()));
        return It.make(It.idOf(pick), 1, null);
    }
    @Override public void onBlockDrops(ServerPlayer p, BlockState state,
            BlockPos pos, List<ItemStack> drops) {
        ItemStack extra = extraDrop(p, state, pos, drops);
        if (extra != null) drops.add(extra);
    }
    @Override public void onBlockDropEntities(ServerPlayer p, BlockState state,
            BlockPos pos, List<ItemEntity> drops) {
        List<ItemStack> stacks = new ArrayList<>();
        for (ItemEntity e : drops) stacks.add(e.getItem());
        ItemStack extra = extraDrop(p, state, pos, stacks);
        if (extra != null) dropAt(p, pos, extra);
    }

    /** Telekinesis entity drops: mob loot straight to inventory,
     *  leftover stays on the ground entity. */
    @Override public void onKillDrops(ServerPlayer killer, LivingEntity victim,
            List<ItemEntity> drops) {
        if (!teleBase(killer) || !Cfg.bool("telekinesis.entity-drops", true)) return;
        for (ItemEntity e : drops) {
            if (!e.isAlive()) continue;
            ItemStack left = e.getItem().copy();
            It.give(killer, left);
            if (left.isEmpty()) e.discard();
            else e.setItem(left);
        }
    }

    /** Magnet: pull items + XP orbs in radius (sphere), respecting
     *  owner and pickup delay, max 64 per run (Paper defaults). */
    private void magnetTick(ServerPlayer p) {
        if (!magnetOn(p) || !p.isAlive()) return;
        int r = magnetRadius(p);
        Vec3 at = p.position();
        int moved = 0;
        for (Entity e : p.level().getEntities(p,
                new AABB(at.x - r, at.y - r, at.z - r,
                        at.x + r, at.y + r, at.z + r),
                x -> (x instanceof ItemEntity || x instanceof ExperienceOrb)
                        && x.isAlive())) {
            long maxMoved = Cfg.lng("magnet.max-entities-per-player", 64);
            if (maxMoved > 0 && moved >= maxMoved) break;
            if (e.position().distanceToSqr(at) > (double) r * r) continue;
            if (e instanceof ItemEntity item) {
                if (!Cfg.bool("magnet.pull-items", true)) continue;
                if (Cfg.bool("magnet.respect-pickup-delay", true)
                        && item.hasPickUpDelay()) continue;
                Entity owner = item.getOwner();
                if (Cfg.bool("magnet.respect-owner", true)
                        && owner != null && !owner.getUUID().equals(p.getUUID())) {
                    continue;
                }
            }
            if (e instanceof ExperienceOrb
                    && !Cfg.bool("magnet.pull-xp-orbs", true)) continue;
            e.setPos(at.x, at.y + 0.5, at.z);
            moved++;
        }
    }

    /** Building buff 2: speed while holding a block (attribute %). */
    private void buildingSpeed(ServerPlayer p) {
        double pct = p.getMainHandItem().getItem() instanceof BlockItem
                ? buff(p, Skill.BUILDING, false) : 0;
        Fx.attrPct(p, Attributes.MOVEMENT_SPEED, "building_speed", pct);
    }

    // ---------- Fishing / Enchanting / Building XP ----------

    private final Map<UUID, long[]> fishWatch = new HashMap<>();
    private static java.lang.reflect.Field bitingField;
    private static boolean hookBiting(FishingHook hook) {
        try {
            if (bitingField == null) {
                bitingField = FishingHook.class.getDeclaredField("biting");
                bitingField.setAccessible(true);
            }
            return bitingField.getBoolean(hook);
        } catch (Throwable t) { return false; }
    }
    /** Catch = hook was biting, then gone (reeled in). Awards
     *  Fishing XP (12/catch, job pay via award), treasure roll,
     *  catch-XP scope for the vanilla orb. */
    private void watchFishing(ServerPlayer p) {
        FishingHook hook = p.fishing;
        if (hook != null) {
            if (hookBiting(hook) && hook.getHookedIn() == null) {
                fishWatch.put(p.getUUID(), new long[]{tickCount});
            }
            return;
        }
        long[] bite = fishWatch.remove(p.getUUID());
        if (bite == null || tickCount - bite[0] > 3 || !eligible(p)) return;
        award(p, Skill.FISHING, Math.max(0, Cfg.lng("xp.fishing-per-catch", 12)));
        Fx.markXpScope(p, "catch", 200);
        if (Fx.roll(buff(p, Skill.FISHING, true))) {
            java.util.List<String> treasureCfg = Cfg.list(
                    "buffs.fishing.treasure.items", java.util.List.of());
            String[] treasure = treasureCfg.isEmpty()
                    ? new String[]{"name_tag", "saddle", "bow", "fishing_rod",
                        "enchanted_book", "nautilus_shell", "heart_of_the_sea"}
                    : treasureCfg.stream().map(v -> v.trim()
                        .toLowerCase(java.util.Locale.ROOT)).toArray(String[]::new);
            ItemStack loot = It.make(
                    treasure[Fx.RNG.nextInt(treasure.length)], 1, null);
            if (telekinesisOn(p)) Fx.giveOrDrop(p, loot);
            else drop(p, loot);
        }
    }

    private final Map<UUID, int[]> enchantWatch = new HashMap<>();
    /** Enchanting table: vanilla levels spent while the menu is
     *  open = Enchanting XP (4/level, job pay via award) plus
     *  lapis refund roll. Anvil spends never count. */
    private void watchEnchanting(ServerPlayer p) {
        if (!(p.containerMenu instanceof EnchantmentMenu menu)) {
            enchantWatch.remove(p.getUUID());
            return;
        }
        int[] prev = enchantWatch.get(p.getUUID());
        int level = p.experienceLevel;
        enchantWatch.put(p.getUUID(), new int[]{level, menu.getGoldCount()});
        if (prev == null || !eligible(p)) return;
        int spent = prev[0] - level;
        if (spent < 1 || spent > 3) return;
        award(p, Skill.ENCHANTING, spent * Math.max(0, Cfg.lng("xp.enchanting-per-level", 4)));
        if (Fx.roll(buff(p, Skill.ENCHANTING, false))) {
            Fx.giveOrDrop(p, It.make("lapis_lazuli", 1, null));
        }
    }

    /** Building XP: 1 per block placed, no placed-block tracking
     *  (free farm, Paper rule). NeoForge fires onBlockPlace;
     *  Fabric confirms use-block candidates next tick. */
    @Override public void onBlockPlace(ServerPlayer p, BlockState state,
            BlockPos pos) {
        if (eligible(p)) award(p, Skill.BUILDING, buildingXp(
                stripNamespace(Fx.blockId(state))));
    }
    private record PlaceWatch(BlockPos pos, String blockId,
            BlockState before, long tick) {}
    private final Map<UUID, List<PlaceWatch>> placeWatch = new HashMap<>();
    @Override public void onBlockUse(ServerPlayer p, BlockHitResult hit) {
        if (!eligible(p)) return;
        String held = null;
        for (ItemStack st : new ItemStack[]{p.getMainHandItem(),
                p.getOffhandItem()}) {
            if (st.getItem() instanceof BlockItem bi) {
                held = Fx.blockId(bi.getBlock().defaultBlockState());
                break;
            }
        }
        if (held == null) return;
        List<PlaceWatch> list = new ArrayList<>();
        for (BlockPos pos : new BlockPos[]{hit.getBlockPos(),
                hit.getBlockPos().relative(hit.getDirection())}) {
            list.add(new PlaceWatch(pos.immutable(), held,
                    p.level().getBlockState(pos), tickCount));
        }
        placeWatch.put(p.getUUID(), list);
    }
    private void checkPlacements(ServerPlayer p) {
        List<PlaceWatch> list = placeWatch.get(p.getUUID());
        if (list == null) return;
        if (tickCount - list.get(0).tick() < 1) return;
        placeWatch.remove(p.getUUID());
        for (PlaceWatch w : list) {
            BlockState now = p.level().getBlockState(w.pos());
            if (now != w.before() && Fx.blockId(now).equals(w.blockId())) {
                award(p, Skill.BUILDING, buildingXp(stripNamespace(w.blockId())));
                return;
            }
        }
    }

    /** Vanilla XP bonuses: Enchanting buff on all gains, Fishing
     *  catch-XP and Mining ore-XP inside their scopes. */
    @Override public long onXpGain(ServerPlayer p, long amount) {
        if (!eligible(p)) return 0;
        long bonus = Fx.bonusPoints(amount, buff(p, Skill.ENCHANTING, true));
        long running = amount + bonus;
        if (Fx.xpScope(p, "catch")) {
            long b = Fx.bonusPoints(running, buff(p, Skill.FISHING, false));
            bonus += b; running += b;
        }
        if (Fx.xpScope(p, "ore")) {
            bonus += Fx.bonusPoints(running, buff(p, Skill.MINING, false));
        }
        return bonus;
    }

    private static long buildingXp(String blockId) {
        long ov = Cfg.lng("xp.placing."
                + blockId.toUpperCase(java.util.Locale.ROOT), -1);
        return ov >= 0 ? ov : Math.max(0, Cfg.lng("xp.building-per-block", 1));
    }
    private static long jobPay(Job job) {
        return Math.max(0, Cfg.lng("jobs.pay-per-xp." + job.id, job.payPerXp));
    }
    private static boolean jobDisabled(Job job) {
        for (String id : Cfg.list("jobs.disabled", java.util.List.of()))
            if (id.trim().equalsIgnoreCase(job.id)) return true;
        return false;
    }

    // ---------- commands ----------

    private interface PlayerCmd { void run(ServerPlayer p); }

    private static int playerOnly(CommandSourceStack src, PlayerCmd cmd) {
        ServerPlayer p = src.getPlayer();
        if (p == null) {
            src.sendSystemMessage(Txt.c("&cPlayer-only command."));
            return 0;
        }
        cmd.run(p);
        return 1;
    }

    @Override public void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("lotus")
                .then(skillsNode()).then(questsNode()).then(jobsNode())
                .then(Commands.literal("streak").executes(ctx -> playerOnly(ctx.getSource(),
                        p -> Lotus.msg(p, "&6&lStreak &fDay "
                                + data(p).getLong("streak.count", 0)))))
                .then(toggleNode("telekinesis"))
                .then(toggleNode("magnet"))
                .then(toggleNode("xpfb")));
        if (Cfg.shortAliases()) {
            d.register(skillsNode());
            d.register(questsNode());
            d.register(jobsNode());
            d.register(Commands.literal("streak").executes(ctx -> playerOnly(ctx.getSource(),
                    p -> Lotus.msg(p, "&6&lStreak &fDay "
                            + data(p).getLong("streak.count", 0)))));
            d.register(toggleNode("telekinesis"));
            d.register(toggleNode("magnet"));
            d.register(toggleNode("xpfb"));
        }
        // /lotus admin skills ... (same admin tree, admin-first order)
        d.register(Commands.literal("lotus").then(Commands.literal("admin")
                .requires(Cmd.perm(Perm.SKILLS_ADMIN)).then(skillsAdminNode())));
    }

    private static final String[] SKILL_KEYS =
            {"mining", "farming", "combat", "foraging", "fishing", "enchanting", "building"};

    private LiteralArgumentBuilder<CommandSourceStack> skillsNode() {
        return Commands.literal("skills")
                .executes(ctx -> playerOnly(ctx.getSource(), this::openSkillsGui))
                .then(Commands.literal("info").executes(ctx -> playerOnly(ctx.getSource(),
                        p -> Lotus.msg(p, "&d&l✦ Skills &7· total &6" + totalLevel(p)
                                + " &7· &e/lotus skills &7for the roadmap"))))
                .then(skillsAdminNode());
    }

    /** Admin tree shared by /lotus skills admin and /lotus admin skills. */
    private LiteralArgumentBuilder<CommandSourceStack> skillsAdminNode() {
        String[] usage = {
                "&d&l✦ Skills admin",
                "&e/lotus skills admin add &7<player> <skill> <xp> [noprizes]",
                "&e/lotus skills admin set &7<player> <skill> <level 1-" + MAX_LEVEL + "> [noprizes]",
                "&e/lotus skills admin reset &7<player> [skill]",
                "&e/lotus skills admin key give &7<player> [amount]",
                "&e/lotus skills admin reload",
                "&7Skills: &f" + String.join(" ", SKILL_KEYS)};
        return Commands.literal("admin")
                .requires(Cmd.perm(Perm.SKILLS_ADMIN))
                .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                .then(Commands.literal("set")
                        .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                        .then(playerSkillAmount("set", usage)))
                .then(Commands.literal("add")
                        .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                        .then(playerSkillAmount("add", usage)))
                .then(Commands.literal("reset")
                        .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                        .then(Cmd.player()
                                .executes(ctx -> adminReset(ctx.getSource(),
                                        StringArgumentType.getString(ctx, "player"), null))
                                .then(Cmd.word("skill", SKILL_KEYS)
                                        .executes(ctx -> adminReset(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "skill"))))))
                .then(Commands.literal("key")
                        .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                        .then(Commands.literal("give")
                                .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                                .then(Cmd.player()
                                        .executes(ctx -> adminKey(ctx.getSource(),
                                                StringArgumentType.getString(ctx, "player"), 1))
                                        .then(Commands.argument("amount",
                                                        Cmd.longArg(1, 64))
                                                .executes(ctx -> adminKey(ctx.getSource(),
                                                        StringArgumentType.getString(ctx, "player"),
                                                        (int) LongArgumentType.getLong(ctx, "amount")))))))
                .then(Commands.literal("reload")
                        .executes(ctx -> {
                            if (!Perm.require(ctx.getSource(), Perm.SKILLS_ADMIN))
                                return 0;
                            Cfg.reload();
                            ctx.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
                            return 1;
                        }));
    }

    private com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String>
            playerSkillAmount(String verb, String[] usage) {
        return Cmd.player()
                .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                .then(Cmd.word("skill", SKILL_KEYS)
                        .executes(ctx -> Cmd.usage(ctx.getSource(), usage))
                        .then(Commands.argument("amount", Cmd.longArg(0))
                                .suggests(Cmd.list("100", "1000", "10000", "100000"))
                                .executes(ctx -> adminSetAdd(ctx.getSource(), verb,
                                        StringArgumentType.getString(ctx, "player"),
                                        StringArgumentType.getString(ctx, "skill"),
                                        LongArgumentType.getLong(ctx, "amount"),
                                        true))
                                .then(Commands.literal("noprizes")
                                        .executes(ctx -> adminSetAdd(
                                                ctx.getSource(), verb,
                                                StringArgumentType.getString(ctx, "player"),
                                                StringArgumentType.getString(ctx, "skill"),
                                                LongArgumentType.getLong(ctx, "amount"),
                                                false)))));
    }

    private int adminSetAdd(CommandSourceStack src, String verb, String targetName,
                            String skillKey, long amount, boolean prizes) {
        if (!Perm.require(src, Perm.SKILLS_ADMIN)) return 0;
        ServerPlayer t = Cmd.requirePlayer(src, targetName);
        Skill skill = Skill.byKey(skillKey);
        if (t == null) return 0;
        if (skill == null) {
            src.sendSystemMessage(Txt.c("&c✖ Unknown skill: &f" + skillKey
                    + " &7· &f" + String.join(" ", SKILL_KEYS)));
            return 0;
        }
        if ("set".equals(verb)) {
            if (amount < 1 || amount > MAX_LEVEL) {
                src.sendSystemMessage(Txt.c("&cBad amount: &f" + amount
                        + " &7· max &f" + MAX_LEVEL));
                return 0;
            }
            Data d = data(t);
            int oldLevel = CURVE.levelForXp(xpOf(t, skill));
            int claimed = (int) d.getLong("skill." + skill.key + ".claimed", 1);
            d.setLong("skill." + skill.key + ".xp", CURVE.cumXp((int) amount));
            if (amount > claimed) d.setLong("skill." + skill.key + ".claimed", amount);
            int first = Math.max(oldLevel + 1, claimed + 1);
            if (prizes && amount >= first) payPrizes(t, skill, first, (int) amount);
            src.sendSystemMessage(Txt.c("&a✔ &f" + CoreModule.name(t) + " " + skill.display
                    + " Level " + amount + " &7· &f"
                    + CoreModule.formatCoins(CURVE.cumXp((int) amount)) + " experience"
                    + (prizes ? "" : " &7· no prizes")));
        } else {
            if (!prizes) {
                // Advance claimed past every level this grant
                // crosses first, so award pays nothing (Paper
                // [noprizes]: claimed still moves, never double).
                long target = xpOf(t, skill) + amount;
                int newLevel = CURVE.levelForXp(
                        target < 0 ? Long.MAX_VALUE / 2 : target);
                Data d = data(t);
                if (newLevel > d.getLong(
                        "skill." + skill.key + ".claimed", 1)) {
                    d.setLong("skill." + skill.key + ".claimed", newLevel);
                }
            }
            award(t, skill, amount, true);
            String head = amount > 0 ? "&a✔ " : "&e⚠ ";
            src.sendSystemMessage(Txt.c(head + "&f" + CoreModule.name(t) + " " + skill.display
                    + " &a+" + CoreModule.formatCoins(amount) + " experience"
                    + " &7· Level " + CURVE.levelForXp(xpOf(t, skill)) + " &7· &f"
                    + CoreModule.formatCoins(xpOf(t, skill)) + " experience"
                    + (prizes ? "" : " &7· no prizes")));
            if (src.getPlayer() == null
                    || !src.getPlayer().getUUID().equals(t.getUUID())) {
                Lotus.msg(t, head + skill.color + skill.display + " &a+"
                        + CoreModule.formatCoins(amount) + " experience &7· Level "
                        + CURVE.levelForXp(xpOf(t, skill)));
            }
        }
        return 1;
    }

    private int adminReset(CommandSourceStack src, String targetName, String skillKey) {
        if (!Perm.require(src, Perm.SKILLS_ADMIN)) return 0;
        ServerPlayer t = Cmd.requirePlayer(src, targetName);
        if (t == null) return 0;
        Skill only = skillKey == null ? null : Skill.byKey(skillKey);
        if (skillKey != null && only == null) {
            src.sendSystemMessage(Txt.c("&cUnknown skill: &f" + skillKey));
            return 0;
        }
        for (Skill s : Skill.values()) {
            if (only != null && s != only) continue;
            data(t).setLong("skill." + s.key + ".xp", 0);
            // Claimed is a high-water mark: reset keeps it, so
            // re-earning levels never pays prizes twice.
            if (data(t).getLong("skill." + s.key + ".claimed", 1) < 1) {
                data(t).setLong("skill." + s.key + ".claimed", 1);
            }
        }
        src.sendSystemMessage(Txt.c("&a✔ &f" + CoreModule.name(t) + " "
                + (only == null ? "all skills" : only.display) + " &areset to Level 1"));
        return 1;
    }

    private int adminKey(CommandSourceStack src, String targetName, int amount) {
        if (!Perm.require(src, Perm.SKILLS_ADMIN)) return 0;
        ServerPlayer t = Cmd.requirePlayer(src, targetName);
        if (t == null) return 0;
        giveCrateKeys(t, amount);
        Lotus.msg(t, "&a✔ +" + amount + "x &dCrate Key &7· &e/lotus crate");
        src.sendSystemMessage(Txt.c("&a✔ Gave &f" + amount + "x &dCrate Key &a→ &f"
                + CoreModule.name(t)));
        return 1;
    }

    private LiteralArgumentBuilder<CommandSourceStack> toggleNode(String name) {
        return Commands.literal(name)
                .executes(ctx -> playerOnly(ctx.getSource(), p -> toggle(p, name, null)))
                .then(Commands.literal("on")
                        .executes(ctx -> playerOnly(ctx.getSource(), p -> toggle(p, name, true))))
                .then(Commands.literal("off")
                        .executes(ctx -> playerOnly(ctx.getSource(), p -> toggle(p, name, false))));
    }

    private void toggle(ServerPlayer p, String name, Boolean wanted) {
        if (!Perm.require(p, Perm.SKILLS_USE)) return;
        if (!Cfg.feat(name)) {
            Lotus.msg(p, Cfg.msg("feature-disabled")); return;
        }
        Data d = data(p);
        boolean current = !"off".equals(d.get(name, "on"));
        boolean next = wanted != null ? wanted : !current;
        String label = switch (name) {
            case "telekinesis" -> "Telekinesis";
            case "magnet" -> "Magnet";
            default -> "Experience feedback";
        };
        if ("telekinesis".equals(name) && !telekinesisUnlocked(p)) {
            Lotus.msg(p, "&fTelekinesis: " + (next ? "&aOn" : "&cOff")
                    + " &7· &cLocked &7Level " + CoreModule.telekinesisUnlockLevel()
                    + " &7(you are Level " + CoreModule.levelOf(p) + ")");
            d.set(name, next ? "on" : "off");
            return;
        }
        if ("magnet".equals(name) && totalLevel(p) < magnetThresholds()[0]) {
            Lotus.msg(p, "&fMagnet: " + (next ? "&aOn" : "&cOff")
                    + " &7· &cLocked &7total skill " + magnetThresholds()[0]
                    + " &7(you are " + totalLevel(p) + ")");
            d.set(name, next ? "on" : "off");
            return;
        }
        d.set(name, next ? "on" : "off");
        String extra = switch (name) {
            case "telekinesis" -> " &7· drops go straight to your inventory";
            case "magnet" -> " &7· radius &b" + magnetRadius(p) + " &7blocks";
            default -> "";
        };
        Lotus.msg(p, "&f" + label + ": " + (next ? "&aOn" : "&cOff") + extra);
    }

    // ---------- skills GUI (4 + 3) ----------

    private static final int[] SKILL_SLOTS = {10, 12, 14, 16, 20, 22, 24};

    // Lore shaping mirrors Paper SkillsLore exactly (identical
    // wording): tier pips, category footer last, idempotent
    // footer rebuild. Skills have no rarity, so the footer is
    // the category alone in the card colour.
    private static String pips(int filled, int total, String color) {
        int safeTotal = Math.max(1, total);
        int safeFilled = Math.max(0, Math.min(safeTotal, filled));
        StringBuilder out = new StringBuilder();
        if (safeFilled > 0) {
            out.append(color);
            for (int i = 0; i < safeFilled; i++) out.append('\u25c6');
        }
        if (safeFilled < safeTotal) {
            out.append("&7");
            for (int i = safeFilled; i < safeTotal; i++) out.append('\u25c7');
        }
        return out.toString();
    }

    private static String footer(String color, String category) {
        return color + "&l" + category;
    }

    private static List<String> withFooter(List<String> lore, String footer) {
        java.util.Set<String> footers = java.util.Set.of("SKILL",
                "SKILL PRIZE", "DAILY QUEST", "WEEKLY QUEST", "JOB",
                "LOGIN STREAK", "QUEST RESET", "COMMON \u00b7 KEY",
                "COMMON KEY");
        List<String> out = new ArrayList<>();
        for (String line : lore) {
            String plain = line.replaceAll("&[0-9a-fk-orx]", "")
                    .trim().toUpperCase(java.util.Locale.ROOT);
            if (!footers.contains(plain)) out.add(line);
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isBlank()) {
            out.remove(out.size() - 1);
        }
        if (!out.isEmpty()) out.add("");
        out.add(footer);
        return out;
    }

    private void openSkillsGui(ServerPlayer p) {
        if (!Perm.require(p, Perm.SKILLS_USE)) return;
        if (!Cfg.feat("skills-gui")) {
            Lotus.msg(p, Cfg.msg("feature-disabled")); return;
        }
        int total = totalLevel(p);
        Gui gui = new Gui(6, Cfg.get("gui.titles.skills", "&d&l✦ SKILLS ✦")).key("skills").label("Skills")
                .reopen(() -> openSkillsGui(p));
        gui.frame("enchanted_book", Cfg.get("gui.titles.skills", "&d&l✦ SKILLS ✦"),
                "&7Total level: &6" + total + " &7of &f"
                        + Skill.values().length * MAX_LEVEL,
                "&7Prize at every skill level",
                "&7Buffs grow with each level");
        gui.back("Menu", () -> backToMenu(p));
        Skill[] skills = Skill.values();
        for (int i = 0; i < skills.length; i++) {
            gui.set(SKILL_SLOTS[i], skillCard(p, skills[i]));
        }
        boolean tele = telekinesisUnlocked(p);
        boolean teleOn = !"off".equals(data(p).get("telekinesis", "on"));
        // Legend carries only what no card shows.
        List<String> legend = new ArrayList<>();
        legend.add("&7Six pips show level progress");
        int radius = magnetRadius(p);
        legend.add("&7Magnet radius: &b" + radius
                + (radius == 1 ? " block" : " blocks"));
        int nextTotal = -1;
        for (int threshold : magnetThresholds()) {
            if (total < threshold) { nextTotal = threshold; break; }
        }
        legend.add(nextTotal >= 0
                ? "&7Next radius at total &f" + nextTotal
                : "&7Magnet radius is maximum");
        legend.add("&7Telekinesis: " + (tele ? (teleOn ? "&aOn" : "&cOff")
                : "&c✖ Locked, Level " + CoreModule.telekinesisUnlockLevel()));
        if (Cfg.bool("skills.daily-bonus-enabled", true)
                && Cfg.dbl("skills.daily-bonus-percent", 100) > 0) {
            legend.add("&7Daily bonus per skill: &a+"
                    + SkillBuffs.formatNumber(Math.max(0,
                            Cfg.dbl("skills.daily-bonus-percent", 100))) + "%");
        }
        legend.add("");
        legend.add("&7Mine, farm, fight, chop, fish,");
        legend.add("&7enchant and build to train.");
        legend.add("&e/lotus telekinesis");
        gui.set(49, It.make("book", 1, "&e&lLegend",
                legend.toArray(new String[0])));
        gui.onClick((player, slot, shift, right) -> {
            if (slot == 45) { backToMenu(player); return; }
            for (int i = 0; i < SKILL_SLOTS.length; i++) {
                if (slot == SKILL_SLOTS[i]) {
                    Skill s = skills[i];
                    openRoadmap(player, s,
                            SkillCurve.roadmapPageForLevel(CURVE.levelForXp(xpOf(player, s)) + 1));
                    return;
                }
            }
        });
        gui.open(p);
    }

    /** Skill card lore shared by the grid and roadmap header. */
    private List<String> skillLore(ServerPlayer p, Skill s, boolean clickHint) {
        long xp = xpOf(p, s);
        int level = CURVE.levelForXp(xp);
        boolean maximum = CURVE.isMaxLevel(xp);
        List<String> lore = new ArrayList<>();
        lore.add(pips(level * 6 / MAX_LEVEL, 6, s.color));
        lore.add(CoreModule.bar(CURVE.progressFraction(xp), 10) + " &f"
                + (maximum ? "Maximum" : CURVE.progressPercent(xp) + "%"));
        lore.add(maximum
                ? "&7Total experience: &f" + CoreModule.formatCoins(xp)
                : "&7Experience: &f"
                        + CoreModule.formatCoins(CURVE.xpIntoLevel(xp))
                        + " &7/ &f"
                        + CoreModule.formatCoins(CURVE.xpNeededForNext(xp)));
        lore.add(buffLineCfg(s, level, true));
        lore.add(buffLineCfg(s, level, false));
        if (clickHint) {
            lore.add("");
            lore.add("&e▶ Click to open the roadmap");
        }
        return withFooter(lore, footer(s.color, "SKILL"));
    }

    private ItemStack skillCard(ServerPlayer p, Skill s) {
        int level = CURVE.levelForXp(xpOf(p, s));
        return It.make(s.icon, 1, s.color + "&l" + s.display + " &7Level " + level,
                skillLore(p, s, true).toArray(new String[0]));
    }

    private void openRoadmap(ServerPlayer p, Skill skill, int page) {
        int pages = SkillCurve.roadmapPages(MAX_LEVEL);
        page = Math.max(0, Math.min(pages - 1, page));
        int level = CURVE.levelForXp(xpOf(p, skill));
        final int currentPage = page;
        Gui gui = new Gui(6, skill.color + "&l✦ " + skill.display
                + " &7Page " + (page + 1) + "/" + pages)
                .key("skill-" + skill.key).label(skill.display)
                .reopen(() -> openRoadmap(p, skill, currentPage));
        // Header card = the skill card itself, without a click line.
        gui.frame(skill.icon, skill.color + "&l" + skill.display + " &7Level " + level,
                skillLore(p, skill, false).toArray(new String[0]));
        gui.back("Skills", () -> openSkillsGui(p));
        int start = 2 + page * 21;
        for (int i = 0; i < 21; i++) {
            int l = start + i;
            if (l > MAX_LEVEL) break;
            int slot = 10 + (i / 7) * 9 + (i % 7);
            boolean claimed = l <= level;
            boolean next = l == level + 1;
            boolean milestone = l % 10 == 0;
            String mat = milestone
                    ? (claimed ? "emerald_block" : "nether_star")
                    : claimed ? "emerald" : next ? "gold_block" : "coal";
            List<String> lore = new ArrayList<>();
            lore.add("&7Prize: &6" + CoreModule.formatCoins(
                    Cfg.scaleCoins(CURVE.prizeCoins(l))) + " Coins");
            lore.add("&7Prize: &b" + CoreModule.formatCoins(Cfg.scaleLevelXp(CURVE.levelXpReward(l)))
                    + " Level experience");
            int keys = keyCount(l);
            if (keys > 0) lore.add("&dCrate Keys: +" + keys);
            if (l == 30) lore.add("&e+2x Golden Apple");
            if (l == 45) lore.add("&e+1x Enchanted Golden Apple");
            if (l == 60) lore.add("&e+1x Totem of Undying");
            if (l == 30 || l == 45 || l == 60) lore.add(emblem(l));
            lore.add("&7Total experience: &b" + CoreModule.formatCoins(CURVE.cumXp(l)));
            lore.add("");
            lore.add(claimed ? "&a✔ Claimed" : next ? "&6▶ Next prize" : "&7✖ Locked");
            lore = withFooter(lore, footer(skill.color, "SKILL PRIZE"));
            // Roadmap count = level (Paper rule), 1 above 64.
            gui.set(slot, It.make(mat, l >= 1 && l <= 64 ? l : 1,
                    skill.color + "&l" + skill.display + " &7Level " + l,
                    lore.toArray(new String[0])));
        }
        gui.set(37, It.make("emerald", 1, "&a✔ Claimed",
                "&7Prize already paid"));
        gui.set(39, It.make("gold_block", 1, "&6▶ Next prize",
                "&7Earn this level next"));
        gui.set(41, It.make("coal", 1, "&7✖ Locked",
                "&7Reach this level to earn"));
        gui.set(43, It.make("nether_star", 1, "&d✦ Milestone",
                "&7Every tenth level"));
        gui.page(page, pages);
        final int current = page;
        gui.onClick((player, slot, shift, right) -> {
            if (slot == 45) openSkillsGui(player);
            else if (slot == 47 && current > 0) openRoadmap(player, skill, current - 1);
            else if (slot == 51 && current < pages - 1) openRoadmap(player, skill, current + 1);
        });
        gui.open(p);
    }

    private void backToMenu(ServerPlayer p) {
        if (Lotus.has("lotuscore")) CoreModule.openMenu(p);
        else p.closeContainer();
    }

    // ---------- quests ----------

    /** material, amount, coins, levelXp, keys (Paper quests pools). */
    private record Quest(String material, int amount, long coins, long levelXp, int keys) {}
    private static final Quest[][] DAILY = {
            {new Quest("oak_log", 64, 600, 100, 0), new Quest("wheat", 64, 600, 100, 0),
             new Quest("cobblestone", 128, 400, 100, 0), new Quest("coal", 32, 400, 100, 0),
             new Quest("carrot", 64, 600, 100, 0), new Quest("sugar_cane", 64, 600, 100, 0),
             new Quest("bone", 32, 300, 100, 0)},
            {new Quest("iron_ingot", 16, 1100, 250, 0), new Quest("gold_ingot", 8, 1150, 250, 0),
             new Quest("ender_pearl", 8, 850, 250, 0), new Quest("blaze_rod", 8, 1100, 250, 0),
             new Quest("diamond", 3, 2550, 250, 0), new Quest("emerald", 4, 2300, 250, 0),
             new Quest("obsidian", 16, 900, 250, 0)},
            {new Quest("diamond", 8, 6750, 600, 1), new Quest("ancient_debris", 2, 9000, 600, 1),
             new Quest("wither_skeleton_skull", 1, 3000, 600, 1),
             new Quest("shulker_shell", 2, 4500, 600, 1), new Quest("echo_shard", 2, 2400, 600, 1),
             new Quest("heart_of_the_sea", 1, 3000, 600, 1),
             new Quest("netherite_scrap", 1, 4400, 600, 1)}};
    private static final Quest[] WEEKLY = {
            new Quest("diamond", 24, 20250, 1500, 2),
            new Quest("netherite_ingot", 1, 17000, 1500, 2),
            new Quest("emerald", 32, 18300, 1500, 2),
            new Quest("ender_pearl", 64, 6600, 1500, 2),
            new Quest("blaze_rod", 32, 4350, 1500, 2),
            new Quest("shulker_shell", 8, 18000, 1500, 2)};
    private static final String[] TIER_NAMES = {"&a&lEasy &7Daily Quest",
            "&e&lMedium &7Daily Quest", "&c&lHard &7Daily Quest"};
    private static final String[] TIER_COLORS = {"&a", "&e", "&c", "&d"};
    private static final String[] TIER_MATS = {"lime_concrete", "yellow_concrete", "red_concrete"};
    private static final int[] QUEST_SLOTS = {11, 13, 15};

    private static long epochDay() {
        return LocalDate.now(questZone()).toEpochDay();
    }
    private static Quest[] questPool(String key, Quest[] def) {
        java.util.List<String> raw = Cfg.list(key, java.util.List.of());
        if (raw.isEmpty()) return def;
        java.util.List<Quest> out = new ArrayList<>();
        for (String row : raw) {
            String[] a = row.split(":");
            if (a.length < 4) continue;
            try { out.add(new Quest(stripNamespace(a[0]),
                    Math.max(1, Integer.parseInt(a[1].trim())),
                    Math.max(0, Long.parseLong(a[2].trim())),
                    Math.max(0, Long.parseLong(a[3].trim())),
                    a.length > 4 ? Math.max(0, Integer.parseInt(a[4].trim())) : 0)); }
            catch (Exception ignored) {}
        }
        return out.isEmpty() ? def : out.toArray(new Quest[0]);
    }
    private static Quest dailyQuest(int tier) {
        String[] names = {"easy", "medium", "hard"};
        Quest[] pool = questPool("quests.daily." + names[tier], DAILY[tier]);
        return pool[SkillCurve.rotationIndex(epochDay(), pool.length)];
    }
    private static String weekPeriod() {
        // ISO week, same rotation/reset as Paper (Monday).
        java.time.LocalDate now = java.time.LocalDate.now(questZone());
        return now.get(java.time.temporal.WeekFields.ISO.weekBasedYear())
                + "-" + now.get(java.time.temporal.WeekFields.ISO
                        .weekOfWeekBasedYear());
    }
    private static Quest weeklyQuest() {
        String[] parts = weekPeriod().split("-");
        long index = Long.parseLong(parts[0]) * 53L
                + Long.parseLong(parts[1]);
        Quest[] pool = questPool("quests.weekly", WEEKLY);
        return pool[SkillCurve.rotationIndex(index, pool.length)];
    }
    private static String questKey(int tier) { // tier 3 = weekly
        return tier < 3 ? "quest.daily." + epochDay() + "." + tier
                : "quest.weekly." + weekPeriod();
    }
    private static String pretty(String material) {
        StringBuilder out = new StringBuilder();
        for (String word : material.split("_")) {
            if (!out.isEmpty()) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    /** Count deliverable items; shop-bought tagged items never count (Paper rule). */
    private static int countItems(ServerPlayer p, String material) {
        int have = 0;
        for (int i = 0; i < 36; i++) { // storage only, no armor/offhand
            ItemStack stack = p.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            if (!("minecraft:" + material).equals(It.idOf(stack))) continue;
            if (It.tag(stack, "shop_bought") != null) continue;
            have += stack.getCount();
        }
        return have;
    }

    private static void takeItems(ServerPlayer p, String material, int amount) {
        int left = amount;
        for (int i = 0; i < 36 && left > 0; i++) { // storage only
            ItemStack stack = p.getInventory().getItem(i);
            if (stack.isEmpty()) continue;
            if (!("minecraft:" + material).equals(It.idOf(stack))) continue;
            if (It.tag(stack, "shop_bought") != null) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            if (stack.isEmpty()) p.getInventory().setItem(i, ItemStack.EMPTY);
            left -= take;
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> questsNode() {
        return Commands.literal("quests")
                .executes(ctx -> playerOnly(ctx.getSource(), this::openQuestsGui));
    }

    private void openQuestsGui(ServerPlayer p) {
        if (!Perm.require(p, Perm.SKILLS_USE)) return;
        if (!Cfg.feat("quests")) {
            Lotus.msg(p, Cfg.msg("feature-disabled")); return;
        }
        Gui gui = new Gui(6, Cfg.get("gui.titles.quests", "&6&l✦ QUESTS ✦")).key("quests").label("Quests")
                .reopen(() -> openQuestsGui(p));
        gui.frame("enchanted_book", Cfg.get("gui.titles.quests", "&6&l✦ QUESTS ✦"),
                "&7Deliver items for rewards",
                "&7Rewards scale with difficulty");
        gui.back("Menu", () -> backToMenu(p));
        for (int tier = 0; tier < 3; tier++) {
            gui.set(QUEST_SLOTS[tier], questCard(p, tier, dailyQuest(tier)));
        }
        gui.set(31, questCard(p, 3, weeklyQuest()));
        long streak = data(p).getLong("streak.count", 0);
        if (Cfg.feat("streak")) {
            List<String> streakLore = new ArrayList<>();
            streakLore.add(pips((int) Math.min(streak,
                    Math.min(10, streakRewards().length)),
                    Math.min(10, streakRewards().length), "&6"));
            streakLore.add("&7Log in daily for Coins");
            streakLore.add("&7Today: &6" + CoreModule.formatCoins(Cfg.scaleCoins(
                    streakRewards()[(int) Math.min(Math.max(streak, 1),
                            streakRewards().length) - 1])) + " Coins");
            if (Cfg.lng("streak.key-every-days", 7) > 0) {
                streakLore.add("&dCrate Keys: +1 every "
                        + Cfg.lng("streak.key-every-days", 7) + " days");
            }
            if (Cfg.lng("streak.item-every-days", 30) > 0
                    && Cfg.lng("streak.item-amount", 3) > 0) {
                streakLore.add("&7+" + Cfg.lng("streak.item-amount", 3) + "x "
                        + pretty(Cfg.mat("streak.item", "golden_apple"))
                        + " every " + Cfg.lng("streak.item-every-days", 30)
                        + " days");
            }
            gui.set(39, It.make("golden_apple", 1,
                    "&6&lStreak &7Day &f" + streak,
                    withFooter(streakLore, footer("&6", "LOGIN STREAK"))
                            .toArray(new String[0])));
        }
        gui.set(41, It.make("clock", 1, "&b&lReset",
                withFooter(List.of("&7Daily reset at midnight",
                        "&7Weekly reset on Monday",
                        "&7Reset time zone:",
                        "&f" + Cfg.get("quests.timezone", "UTC")),
                        footer("&b", "QUEST RESET"))
                        .toArray(new String[0])));
        // Legend: only rules no card states.
        gui.set(49, It.make("book", 1, "&e&lLegend",
                "&7Shop-bought items never count",
                "&7Worn items never count"));
        gui.onClick((player, slot, shift, right) -> {
            if (slot == 45) { backToMenu(player); return; }
            for (int tier = 0; tier < 3; tier++) {
                if (slot == QUEST_SLOTS[tier]) { claimQuest(player, tier); return; }
            }
            if (slot == 31) claimQuest(player, 3);
        });
        gui.open(p);
    }

    private ItemStack questCard(ServerPlayer p, int tier, Quest q) {
        boolean claimed = "1".equals(data(p).get(questKey(tier), "0"));
        int have = countItems(p, q.material());
        boolean ready = !claimed && have >= q.amount();
        String mat = claimed ? "lime_concrete"
                : ready ? "orange_concrete"
                : tier < 3 ? TIER_MATS[tier] : "purple_concrete";
        String name = tier < 3 ? TIER_NAMES[tier] : "&d&lWeekly Quest";
        List<String> lore = new ArrayList<>();
        if (tier < 3) lore.add(pips(tier + 1, 3, TIER_COLORS[tier]));
        lore.add("&7Deliver &b" + CoreModule.formatCoins(q.amount())
                + "x &f" + pretty(q.material()));
        lore.add("&7Progress: " + (have >= q.amount() ? "&a" : "&7")
                + CoreModule.formatCoins(Math.min(have, q.amount()))
                + " &7/ &f" + CoreModule.formatCoins(q.amount()));
        lore.add("&7Reward: &6" + CoreModule.formatCoins(
                Cfg.scaleQuestCoins(q.coins())) + " Coins");
        lore.add("&7Reward: &b" + CoreModule.formatCoins(Cfg.scaleLevelXp(q.levelXp()))
                + " Level experience");
        if (q.keys() > 0) lore.add("&dCrate Keys: +" + q.keys());
        lore.add("");
        lore.add(claimed ? "&a✔ Claimed" : ready ? "&e▶ Click to collect"
                : "&7✖ Items still needed");
        lore = withFooter(lore, footer(TIER_COLORS[tier],
                tier < 3 ? "DAILY QUEST" : "WEEKLY QUEST"));
        return It.make(mat, 1, name, lore.toArray(new String[0]));
    }

    private void claimQuest(ServerPlayer p, int tier) {
        Quest q = tier < 3 ? dailyQuest(tier) : weeklyQuest();
        Data d = data(p);
        if ("1".equals(d.get(questKey(tier), "0"))) {
            Lotus.msg(p, "&eAlready claimed.");
            return;
        }
        int have = countItems(p, q.material());
        if (have < q.amount()) {
            Lotus.msg(p, "&c✖ Need &f" + q.amount() + "x " + pretty(q.material())
                    + "&c, have &f" + have);
            return;
        }
        d.set(questKey(tier), "1"); // mark before taking/paying: never double-claim
        takeItems(p, q.material(), q.amount());
        long questCoins = Cfg.scaleQuestCoins(q.coins());
        long paid = Lotus.coins(p, questCoins, "quest");
        if (q.keys() > 0) giveCrateKeys(p, q.keys());
        StringBuilder msg = new StringBuilder("&a✔ Quest &7· &6+"
                + CoreModule.formatCoins(paid) + " Coins &7· &b+"
                + CoreModule.formatCoins(Cfg.scaleLevelXp(q.levelXp())) + " Level experience");
        if (q.keys() > 0) msg.append(" &7· &d+").append(q.keys()).append("x Crate Key");
        Lotus.msg(p, msg.toString());
        if (paid < questCoins) {
            Lotus.msg(p, "&c⚠ Purse full: &6" + CoreModule.formatCoins(questCoins - paid)
                    + " Coins &cnot paid");
        }
        CoreModule.addLevelXp(p, q.levelXp());
        openQuestsGui(p);
    }

    // ---------- jobs ----------

    enum Job {
        MINER("miner", "Miner", Skill.MINING, 3, "iron_pickaxe"),
        FARMER("farmer", "Farmer", Skill.FARMING, 3, "iron_hoe"),
        HUNTER("hunter", "Hunter", Skill.COMBAT, 4, "bow"),
        LUMBERJACK("lumberjack", "Lumberjack", Skill.FORAGING, 3, "iron_axe"),
        FISHER("fisher", "Fisher", Skill.FISHING, 4, "fishing_rod"),
        ENCHANTER("enchanter", "Enchanter", Skill.ENCHANTING, 4, "enchanting_table");

        final String id, display, icon;
        final Skill skill;
        final long payPerXp;
        Job(String id, String display, Skill skill, long payPerXp, String icon) {
            this.id = id; this.display = display; this.skill = skill;
            this.payPerXp = payPerXp; this.icon = icon;
        }
        static Job byId(String id) {
            for (Job j : values()) if (j.id.equals(id)) return j;
            return null;
        }
    }

    private static final int[] JOB_SLOTS = {20, 22, 24, 29, 31, 33};

    private LiteralArgumentBuilder<CommandSourceStack> jobsNode() {
        return Commands.literal("jobs")
                .executes(ctx -> playerOnly(ctx.getSource(), this::openJobsGui));
    }

    private void openJobsGui(ServerPlayer p) {
        if (!Perm.require(p, Perm.SKILLS_USE)) return;
        if (!Cfg.feat("jobs")) {
            Lotus.msg(p, Cfg.msg("feature-disabled")); return;
        }
        String current = data(p).get("job", "");
        Gui gui = new Gui(6, Cfg.get("gui.titles.jobs", "&a&l✦ JOBS ✦")).key("jobs").label("Jobs")
                .reopen(() -> openJobsGui(p));
        gui.frame("enchanted_book", Cfg.get("gui.titles.jobs", "&a&l✦ JOBS ✦"),
                "&7Earn Coins by training a skill",
                "&7One job at a time.");
        gui.back("Menu", () -> backToMenu(p));
        Job[] jobs = java.util.Arrays.stream(Job.values())
                .filter(j -> !jobDisabled(j)).toArray(Job[]::new);
        for (int i = 0; i < jobs.length; i++) {
            Job job = jobs[i];
            boolean active = job.id.equals(current);
            String rate = SkillBuffs.formatNumber(
                    jobPay(job) * Cfg.difficulty().coins
                    / Math.max(0.0001, Cfg.difficulty().skillXp));
            gui.set(JOB_SLOTS[i], It.make(job.icon, 1,
                    "&a&l" + job.display + (active ? " &a✔" : ""),
                    withFooter(List.of(
                            "&7Train " + job.skill.color + job.skill.display
                                    + "&7, earn Coins",
                            "&7Pay: &6" + rate + " Coins &7per experience",
                            "",
                            "&e▶ Click to " + (active ? "leave" : "join")),
                            footer("&a", "JOB")).toArray(new String[0])));
        }
        gui.set(49, It.make("book", 1, "&e&lLegend",
                "&7Switch jobs at any time",
                "&7Pay needs the matching skill",
                "&7Training has no pay limit"));
        gui.onClick((player, slot, shift, right) -> {
            if (slot == 45) { backToMenu(player); return; }
            for (int i = 0; i < jobs.length; i++) {
                if (slot != JOB_SLOTS[i]) continue;
                Job job = jobs[i];
                if (job.id.equals(data(player).get("job", ""))) {
                    data(player).set("job", null);
                    Lotus.msg(player, "&a✔ Left job: &f&l" + job.display);
                } else {
                    data(player).set("job", job.id);
                    Lotus.msg(player, "&a✔ Job: &f&l" + job.display);
                }
                openJobsGui(player);
                return;
            }
        });
        gui.open(p);
    }
}
