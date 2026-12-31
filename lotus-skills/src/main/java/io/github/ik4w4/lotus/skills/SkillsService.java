package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.skills.api.event.SkillLevelUpEvent;
import io.github.ik4w4.lotus.core.util.AdventureText;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Skill XP, prizes, effects, feedback, crate keys, streak, placeholders.
 * Config/messages/curve are volatile snapshots swapped by reloadLotus();
 * readers always see one consistent generation.
 */
public final class SkillsService {
    public static final org.bukkit.NamespacedKey CRATE_KEY =
            new org.bukkit.NamespacedKey("lotus", "crate_key");

    private final LotusSkillsPlugin plugin;
    private final SkillsStore store;
    private volatile SkillsConfig cfg;
    private volatile SkillsMessages msg;
    private volatile SkillCurve curve;
    private final Map<UUID, Map<Skill, Long>> pendingFb = new HashMap<UUID, Map<Skill, Long>>();

    public SkillsService(LotusSkillsPlugin p, SkillsStore s, SkillsConfig c,
                         SkillsMessages m, SkillCurve curve) {
        plugin = p; store = s; cfg = c; msg = m; this.curve = curve;
    }

    /** Live reload swap. Main thread; in-flight reads keep the old snapshot. */
    public void applyReload(SkillsConfig c, SkillsMessages m, SkillCurve newCurve) {
        cfg = c; msg = m; curve = newCurve;
    }

    public SkillsConfig config() { return cfg; }
    public SkillsMessages messages() { return msg; }
    public SkillCurve curve() { return curve; }
    public SkillsStore store() { return store; }
    public int level(UUID u, Skill s) { return curve.levelForXp(store.peekXp(u, s)); }
    public int totalLevel(UUID u) {
        int t = 0;
        for (Skill s : Skill.values()) t += level(u, s);
        return t;
    }
    public ZoneId zone() { return cfg.zone; }
    public long today() { return LocalDate.now(cfg.zone).toEpochDay(); }

    /**
     * Grant skill XP. Free farm: no caps, no placed-block tracking.
     * Order: config base -> config xp.multiplier -> Core difficulty
     * skillXp scale -> daily bonus percent on the scaled amount.
     * The actionbar shows the final scaled amount.
     */
    public void addXp(Player player, Skill skill, long base, String source) {
        if (base <= 0 || player == null) return;
        SkillsConfig c = cfg;
        UUID u = player.getUniqueId();
        double mult = c.xpMultiplierGlobal * c.xpMultiplier.get(skill);
        long baseAmount = Math.round(base * mult);
        long amount = DifficultyScale.scaleSkillXp(baseAmount);
        if (amount <= 0) return;
        boolean daily = false;
        if (c.dailyBonusEnabled && c.dailyBonusPercent > 0
                && store.tryMarkDailyBonus(u, skill, today())) {
            amount += (long) Math.ceil(amount * c.dailyBonusPercent / 100.0);
            daily = true;
        }
        long before = store.getXp(u, skill);
        int oldLevel = curve.levelForXp(before);
        long after = before + amount;
        if (after < before) after = Long.MAX_VALUE / 2; // overflow guard
        int newLevel = curve.levelForXp(after);
        int claimed = store.getClaimed(u, skill);
        store.setXpClaimed(u, skill, after, Math.max(claimed, newLevel));
        feedback(player, skill, amount, daily);
        // Job pay: base (pre-difficulty, pre-daily-bonus) XP x
        // pay-per-xp x coins multiplier. One lever: coin rewards
        // scale by coins exactly once (was granted-XP x coins =
        // 5.33x/action super-easy, a double-scale).
        if (c.featJobs) {
            SkillsConfig.JobDef job = c.jobs.get(store.state(u).job);
            if (job != null && job.skill == skill && job.payPerXp > 0) {
                long pay = SkillsValidate.multiplyCapped(baseAmount, job.payPerXp, 1000000000L);
                pay = Math.min(1000000000L, DifficultyScale.scaleCoins(pay));
                if (pay > 0) LotusCoreApi.get().economy().addCoins(u, pay, "job:" + job.id);
            }
        }
        // One level: classic one-line message. A multi-level jump
        // gets the same aggregated summary an admin grant shows.
        int firstPrize = Math.max(oldLevel + 1, claimed + 1);
        int prizeLevels = Math.max(0, newLevel - firstPrize + 1);
        if (prizeLevels > 0) {
            // XP+claimed on disk before coins/keys are granted: a
            // crash after the grant but before the async skill row
            // landed would roll the level back and pay the prize
            // (and crate key) a second time on re-earn.
            store.flush(5);
        }
        if (prizeLevels == 1) {
            grantPrize(player, skill, firstPrize);
        } else if (prizeLevels > 1) {
            grantPrizeRange(player, u, skill, oldLevel,
                    firstPrize - 1, newLevel, null);
        }
        if (newLevel > oldLevel) {
            applyEffects(player);
            Bukkit.getPluginManager().callEvent(
                    new SkillLevelUpEvent(u, skill, oldLevel, newLevel));
        }
    }

    /**
     * Pay coins and return what actually landed (balance-cap clamp,
     * CoinsChangeEvent cancel and external failure all pay less
     * than the table amount; messages must report the real number).
     */
    static long paidCoins(LotusCoreApi api, UUID u, long amount,
                          String reason) {
        if (amount <= 0) return 0L;
        long before = api.economy().getBalance(u);
        if (api.economy().addCoinsSync(u, amount, reason)
                != CoinMath.Result.OK) {
            return 0L;
        }
        return Math.max(0L, api.economy().getBalance(u) - before);
    }

    /** Balance-cap clamp must warn with the exact shortfall,
     *  never vanish silently (100T cap interaction). */
    private void warnClamped(Player player, long owed, long landed) {
        if (player != null && owed > landed) {
            player.sendMessage(msg.get("purse-clamped",
                    "coins", CoinMath.format(owed - landed)));
        }
    }

    private void grantPrize(Player player, Skill skill, int level) {
        SkillsConfig c = cfg;
        UUID u = player.getUniqueId();
        LotusCoreApi api = LotusCoreApi.get();
        // Prize coins are progression income: difficulty coins scale
        // applies, like quest/job/streak coins. Level XP scales by
        // levelXp. Crate key below is unchanged at every preset.
        long owed = DifficultyScale.scaleCoins(curve.prizeCoins(level));
        long lvlXp = DifficultyScale.scaleLevelXp(curve.levelXpReward(level));
        long coins = paidCoins(api, u, owed,
                "skill-prize:" + skill.key() + ":" + level);
        warnClamped(player, owed, coins);
        if (lvlXp > 0) api.level().addLevelXp(u, lvlXp, "skill:" + skill.key() + ":" + level);
        int keyCount = c.keyCounts.containsKey(level)
                ? c.keyCounts.get(level) : 0;
        if (keyCount > 0) {
            ItemStack keys = crateKey();
            keys.setAmount(Math.min(64, keyCount));
            giveOrDrop(player, keys);
        }
        Object[] milestone = c.milestoneItems.get(level);
        if (milestone != null) {
            giveOrDrop(player, new ItemStack(
                    (org.bukkit.Material) milestone[0],
                    (Integer) milestone[1]));
        }
        String emblem = emblemFor(level);
        player.sendMessage(msg.get("level-up",
                "color", skill.color, "skill", skill.display, "level", level,
                "coins", CoinMath.format(coins),
                "level_xp", CoinMath.format(lvlXp),
                "key", (keyCount > 0 ? msg.get("level-up-key",
                        "keys", keyCount) : "")
                        + (milestone != null
                                ? msg.get("level-up-item", "item",
                                        Quests.pretty(
                                                (org.bukkit.Material)
                                                        milestone[0]),
                                        "amount", milestone[1]) : ""),
                "emblem", emblem.isEmpty() ? "" : " &7\u00b7 " + emblem));
        c.soundLevelUp.play(player);
    }

    /**
     * Aggregated prize grant for a level range: every level above
     * claimed up to newLevel pays exactly once (coins / Level XP /
     * Crate Keys / effects / emblem, per-level difficulty scaling,
     * see PrizeMath), with a readable chat summary instead of a
     * message per level. Used by admin set/add (default) and by a
     * natural multi-level jump. Caller must advance claimed to
     * newLevel BEFORE calling, so a repeat grants 0, never double.
     * target may be null (offline admin grant, only when no Crate
     * Key level is crossed): coins/Level XP still land, effects
     * apply on join. summaryOut, when non-null, also collects the
     * summary lines (admin sender echo). Returns PrizeMath totals
     * [coins, levelXp, keys, levels].
     */
    public long[] grantPrizeRange(Player target, UUID u, Skill skill,
                                  int fromLevel, int claimed, int newLevel,
                                  java.util.List<String> summaryOut) {
        SkillsConfig c = cfg;
        double coinsMult = DifficultyScale.coins();
        double levelXpMult = DifficultyScale.levelXp();
        java.util.Map<Integer, Integer> itemCounts =
                new java.util.HashMap<Integer, Integer>();
        for (java.util.Map.Entry<Integer, Object[]> e
                : c.milestoneItems.entrySet()) {
            itemCounts.put(e.getKey(), (Integer) e.getValue()[1]);
        }
        long[] totals = PrizeMath.totals(curve, claimed, newLevel,
                c.keyCounts, itemCounts, coinsMult, levelXpMult);
        LotusCoreApi api = LotusCoreApi.get();
        long owedCoins = totals[0];
        totals[0] = paidCoins(api, u, totals[0],
                "skill-prize:" + skill.key() + ":" + newLevel);
        if (totals[1] > 0) {
            api.level().addLevelXp(u, totals[1],
                    "skill:" + skill.key() + ":" + newLevel);
        }
        if (target != null && totals[2] > 0) {
            long left = totals[2];
            while (left > 0) {
                ItemStack keys = crateKey();
                keys.setAmount((int) Math.min(64, left));
                giveOrDrop(target, keys);
                left -= keys.getAmount();
            }
        }
        if (target != null && totals.length > 4 && totals[4] > 0) {
            int first = PrizeMath.firstPrizeLevel(claimed, newLevel);
            for (int level = first; level <= newLevel; level++) {
                Object[] milestone = c.milestoneItems.get(level);
                if (milestone != null) {
                    giveOrDrop(target, new ItemStack(
                            (org.bukkit.Material) milestone[0],
                            (Integer) milestone[1]));
                }
            }
        }
        if (totals[3] > 0) {
            java.util.List<String> lines = prizeSummaryLines(skill,
                    fromLevel, claimed, newLevel, totals,
                    coinsMult, levelXpMult);
            if (summaryOut != null) summaryOut.addAll(lines);
            if (target != null) {
                for (String line : lines) target.sendMessage(line);
                warnClamped(target, owedCoins, totals[0]);
                c.soundLevelUp.play(target);
                applyEffects(target);
            }
        }
        return totals;
    }

    /**
     * SkyBlock-style summary, always 2 lines: header + skill
     * LvFrom -> LvTo (+ emblem/effect when earned), then the
     * exact totals (Coins / Level XP / Crate Keys). Per-level
     * detail lives in the roadmap GUI, never repeated in chat.
     */
    private java.util.List<String> prizeSummaryLines(
            Skill skill, int fromLevel, int claimed, int newLevel,
            long[] totals, double coinsMult, double levelXpMult) {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        String head = msg.get("prize-summary-header") + " "
                + msg.get("prize-summary-skill",
                "color", skill.color, "skill", skill.display,
                "from", fromLevel, "to", newLevel);
        String emblem = emblemFor(newLevel);
        if (!emblem.isEmpty()) {
            head += " " + msg.get("prize-summary-emblem",
                    "emblem", emblem);
        }
        String effect = effectLabel(skill, newLevel);
        if (!effect.isEmpty()) {
            head += " " + msg.get("prize-summary-effect",
                    "effect", effect);
        }
        lines.add(head);
        String totalsLine = msg.get("prize-summary-coins",
                "coins", CoinMath.format(totals[0]))
                + " " + msg.get("prize-summary-level-xp",
                "level_xp", CoinMath.format(totals[1]));
        if (totals[2] > 0) {
            totalsLine += " " + msg.get("prize-summary-items",
                    "items", msg.get("prize-summary-item-key",
                            "keys", totals[2]));
        }
        if (totals.length > 4 && totals[4] > 0) {
            totalsLine += " " + msg.get("prize-summary-milestone-items",
                    "amount", totals[4]);
        }
        lines.add(totalsLine);
        return lines;
    }

    /** Current permanent effect for a skill level, "" when none. */
    private String effectLabel(Skill skill, int level) {
        SkillsConfig c = cfg;
        if (!c.effectsEnabled) return "";
        int amp = -1;
        for (int i = 0; i < c.effectLevels.length; i++) {
            if (level >= c.effectLevels[i]) amp = i;
        }
        if (amp < 0) return "";
        PotionEffectType type = c.effectTypes.get(skill);
        if (type == null) return "";
        int capped = Math.min(amp, c.effectMaxAmp.get(skill));
        return prettyEffect(type.getName()) + " " + SkillBuffs.roman(capped + 1);
    }

    private static String prettyEffect(String name) {
        String[] words = name.toLowerCase(java.util.Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            if (!w.isEmpty()) {
                sb.append(Character.toUpperCase(w.charAt(0)))
                        .append(w.substring(1));
            }
        }
        return sb.toString();
    }


    /** Emblem label for a level ("" below master), from messages.yml. */
    public String emblemFor(int level) {
        SkillsConfig c = cfg;
        if (level >= c.emblemEternal) return msg.get("emblem-eternal");
        if (level >= c.emblemGrandmaster) return msg.get("emblem-grandmaster");
        if (level >= c.emblemMaster) return msg.get("emblem-master");
        return "";
    }

    /** True when this exact level first earns an emblem (roadmap marker). */
    public boolean emblemStartsAt(int level) {
        return !emblemFor(level).isEmpty() && emblemFor(level - 1).isEmpty()
                || level == cfg.emblemMaster || level == cfg.emblemGrandmaster
                || level == cfg.emblemEternal;
    }

    public ItemStack crateKey() {
        SkillsConfig c = cfg;
        ItemStack item = new ItemStack(c.crateKeyMaterial);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(c.crateKeyName != null && !c.crateKeyName.isEmpty()
                    ? SkillsText.color(c.crateKeyName) : msg.get("crate-key-name"));
            // Footer rebuild is idempotent: old or duplicated
            // footers in a customised lore clean up to one.
            meta.setLore(SkillsLore.withFooter(
                    msg.getList("crate-key-lore"),
                    SkillsLore.footer("&f", "COMMON \u00b7 KEY")));
            // No vanilla lore, whatever material config picks.
            meta.addItemFlags(org.bukkit.inventory.ItemFlag.values());
            meta.getPersistentDataContainer().set(CRATE_KEY, PersistentDataType.BYTE, (byte) 1);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static boolean isCrateKey(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta()
                .getPersistentDataContainer().has(CRATE_KEY, PersistentDataType.BYTE);
    }

    public static void giveOrDrop(Player player, ItemStack item) {
        Map<Integer, ItemStack> left = player.getInventory().addItem(item);
        for (ItemStack rest : left.values()) {
            player.getWorld().dropItemNaturally(player.getLocation(), rest);
        }
    }

    /**
     * Buff gate: global + skill + single-buff toggles, survival/
     * adventure only (creative/spectator never), world blacklist.
     * first=true is the skill's first buff in lore order.
     */
    public boolean buffActive(Player player, Skill skill, boolean first) {
        SkillsConfig c = cfg;
        SkillsConfig.BuffCfg buff = c.buffs.get(skill);
        if (!c.buffsEnabled || buff == null || !buff.enabled) return false;
        if (!(first ? buff.aEnabled : buff.bEnabled)) return false;
        org.bukkit.GameMode mode = player.getGameMode();
        if (mode == org.bukkit.GameMode.CREATIVE
                || mode == org.bukkit.GameMode.SPECTATOR) return false;
        return !c.buffWorlds.contains(
                player.getWorld().getName().toLowerCase(java.util.Locale.ROOT));
    }

    /** Buff percent value for a player now (0 when inactive). */
    public double buffPercent(Player player, Skill skill, boolean first) {
        if (!buffActive(player, skill, first)) return 0;
        SkillsConfig.BuffCfg buff = cfg.buffs.get(skill);
        int lvl = level(player.getUniqueId(), skill);
        return first
                ? SkillBuffs.percentAt(lvl, buff.aPerLevel, buff.aMax)
                : SkillBuffs.percentAt(lvl, buff.bPerLevel, buff.bMax);
    }

    /** Effects we applied per player (type -> amplifier), so removal
     *  only strips our own, never a potion/beacon/perk effect. */
    private final Map<java.util.UUID, Map<PotionEffectType, Integer>>
            appliedSkillEffects =
            new java.util.concurrent.ConcurrentHashMap<java.util.UUID,
                    Map<PotionEffectType, Integer>>();


    /**
     * Permanent skill effects: tier I/II/III at config levels
     * (10/30/60), legacy opt-in only; perks own potion effects.
     */
    public void applyEffects(Player player) {
        SkillsConfig c = cfg;
        Map<PotionEffectType, Integer> desired =
                new HashMap<PotionEffectType, Integer>();
        // Same eligibility as buffs: creative/spectator never carry
        // skill effects (gamemode change re-applies through here).
        org.bukkit.GameMode mode = player.getGameMode();
        boolean eligibleMode = mode != org.bukkit.GameMode.CREATIVE
                && mode != org.bukkit.GameMode.SPECTATOR;
        if (c.effectsEnabled && eligibleMode) {
            for (Skill s : Skill.values()) {
                int lvl = level(player.getUniqueId(), s);
                int amp = -1;
                for (int i = 0; i < c.effectLevels.length; i++) {
                    if (lvl >= c.effectLevels[i]) amp = i;
                }
                if (amp < 0) continue;
                PotionEffectType type = c.effectTypes.get(s);
                if (type == null) continue;
                int capped = Math.min(amp, c.effectMaxAmp.get(s));
                Integer old = desired.get(type);
                if (old == null || capped > old) desired.put(type, capped);
            }
        }
        if (desired.isEmpty()) { removeEffects(player); return; }
        for (Map.Entry<PotionEffectType, Integer> e : desired.entrySet()) {
            org.bukkit.potion.PotionEffect current =
                    player.getPotionEffect(e.getKey());
            if (current != null
                    && (current.getAmplifier() > e.getValue().intValue()
                        || (current.getAmplifier()
                                == e.getValue().intValue()
                            && current.getDuration() > 1000000))) {
                continue; // stronger external, or ours already infinite
            }
            player.addPotionEffect(new PotionEffect(e.getKey(),
                    Integer.MAX_VALUE, e.getValue(),
                    c.effectAmbient, c.effectParticles, c.effectIcon));
        }
        // Strip effects we applied before but no longer want.
        Map<PotionEffectType, Integer> previous =
                appliedSkillEffects.get(player.getUniqueId());
        if (previous != null) {
            for (Map.Entry<PotionEffectType, Integer> e
                    : previous.entrySet()) {
                if (!desired.containsKey(e.getKey())) {
                    stripOwnEffect(player, e.getKey(),
                            e.getValue().intValue());
                }
            }
        }
        appliedSkillEffects.put(player.getUniqueId(), desired);
    }

    /**
     * Strip only effects we applied: amplifier at/below ours and
     * duration in our infinite window. A finite potion/beacon effect
     * of the same type is never removed by skills.
     */
    private void stripOwnEffect(Player player, PotionEffectType type,
                                int ourAmplifier) {
        org.bukkit.potion.PotionEffect current =
                player.getPotionEffect(type);
        if (current != null
                && current.getAmplifier() <= ourAmplifier
                && current.getDuration() > 1000000) {
            player.removePotionEffect(type);
        }
    }

    /** Strip our legacy milestone effects (toggle/reload/quit). */
    public void removeEffects(Player player) {
        Map<PotionEffectType, Integer> applied =
                appliedSkillEffects.remove(player.getUniqueId());
        if (applied != null) {
            for (Map.Entry<PotionEffectType, Integer> e
                    : applied.entrySet()) {
                stripOwnEffect(player, e.getKey(),
                        e.getValue().intValue());
            }
        }
    }

    // Building block-hold speed: one stable modifier, refreshed on
    // the buff tick, removed on quit/disable (modifiers persist in
    // player data, so they must never be left behind).
    private static final UUID BLOCK_SPEED_ID =
            UUID.fromString("6c6f7475-732d-626c-6f63-6b7370656564");
    private static org.bukkit.attribute.Attribute speedAttribute;
    private static boolean speedResolved;

    private static org.bukkit.attribute.Attribute speedAttribute() {
        if (!speedResolved) {
            speedResolved = true;
            for (String name : new String[]{
                    "GENERIC_MOVEMENT_SPEED", "MOVEMENT_SPEED"}) {
                try {
                    speedAttribute =
                            org.bukkit.attribute.Attribute.valueOf(name);
                    break;
                } catch (IllegalArgumentException ignored) { }
            }
        }
        return speedAttribute;
    }

    /** Refresh Building speed while holding a block (buff tick). */
    public void refreshBuildingSpeed(Player player) {
        org.bukkit.attribute.Attribute attr = speedAttribute();
        if (attr == null) return;
        org.bukkit.attribute.AttributeInstance inst =
                player.getAttribute(attr);
        if (inst == null) return;
        double percent = 0;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand != null && hand.getType().isBlock()) {
            percent = buffPercent(player, Skill.BUILDING, false);
        }
        org.bukkit.attribute.AttributeModifier existing = null;
        for (org.bukkit.attribute.AttributeModifier mod
                : inst.getModifiers()) {
            if (BLOCK_SPEED_ID.equals(mod.getUniqueId())) existing = mod;
        }
        if (existing != null && percent > 0
                && Math.abs(existing.getAmount() - percent / 100.0) < 1e-9) {
            return; // already correct, no churn on the buff tick
        }
        if (existing != null) inst.removeModifier(existing);
        if (percent > 0) {
            inst.addModifier(new org.bukkit.attribute.AttributeModifier(
                    BLOCK_SPEED_ID, "lotus-building-speed",
                    percent / 100.0,
                    org.bukkit.attribute.AttributeModifier.Operation
                            .MULTIPLY_SCALAR_1));
        }
    }

    public void clearBuildingSpeed(Player player) {
        org.bukkit.attribute.Attribute attr = speedAttribute();
        if (attr == null) return;
        org.bukkit.attribute.AttributeInstance inst =
                player.getAttribute(attr);
        if (inst == null) return;
        for (org.bukkit.attribute.AttributeModifier mod
                : new java.util.ArrayList<org.bukkit.attribute
                        .AttributeModifier>(inst.getModifiers())) {
            if (BLOCK_SPEED_ID.equals(mod.getUniqueId())) {
                inst.removeModifier(mod);
            }
        }
    }

    private void feedback(Player player, Skill skill, long amount, boolean daily) {
        SkillsConfig c = cfg;
        if (!c.featXpfb || !store.state(player.getUniqueId()).xpfb) return;
        synchronized (pendingFb) {
            Map<Skill, Long> m = pendingFb.get(player.getUniqueId());
            if (m == null) {
                m = new java.util.EnumMap<Skill, Long>(Skill.class);
                pendingFb.put(player.getUniqueId(), m);
            }
            Long cur = m.get(skill);
            m.put(skill, (cur == null ? 0 : cur) + amount);
        }
        if (daily) {
            AdventureText.actionBar(player,
                    msg.get("daily-bonus-actionbar", "percent", SkillBuffs.formatNumber(c.dailyBonusPercent)));
        }
    }

    /** Aggregated actionbar flush; interval is xpfb.interval-ticks. */
    public void flushFeedback() {
        Map<UUID, Map<Skill, Long>> copy;
        synchronized (pendingFb) {
            if (pendingFb.isEmpty()) return;
            copy = new HashMap<UUID, Map<Skill, Long>>(pendingFb);
            pendingFb.clear();
        }
        for (Map.Entry<UUID, Map<Skill, Long>> e : copy.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || !p.isOnline()) continue;
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<Skill, Long> g : e.getValue().entrySet()) {
                long xp = store.peekXp(e.getKey(), g.getKey());
                boolean max = curve.isMaxLevel(xp);
                if (sb.length() > 0) sb.append(msg.get("xpfb-separator"));
                sb.append(msg.get("xpfb-entry",
                        "color", g.getKey().color,
                        "amount", CoinMath.format(g.getValue().longValue()),
                        "skill", g.getKey().display,
                        "into", max ? msg.get("xpfb-max")
                                : CoinMath.format(curve.xpIntoLevel(xp)),
                        "needed", max ? msg.get("xpfb-max")
                                : CoinMath.format(curve.xpNeededForNext(xp)),
                        "percent", curve.progressPercent(xp)));
            }
            AdventureText.actionBar(p, sb.toString());
        }
    }

    /** Quit cleanup: drop transient feedback. Persisted state stays cached. */
    public void clearPlayer(UUID u) {
        synchronized (pendingFb) { pendingFb.remove(u); }
    }

    public void clearAll() {
        synchronized (pendingFb) { pendingFb.clear(); }
    }

    /** Login streak: yesterday -> +1, today -> same, else reset 1. */
    public void onJoinStreak(Player player) {
        SkillsConfig c = cfg;
        if (!c.featStreak) return;
        SkillsStore.State s = store.state(player.getUniqueId());
        long today = today();
        if (s.lastStreakDay == today) return;
        s.streak = (s.lastStreakDay == today - 1) ? s.streak + 1 : 1;
        s.lastStreakDay = today;
        store.saveState(player.getUniqueId());
        store.flush(5); // streak mark on disk before paying
        // Coins, key and item are independent rewards: a zeroed
        // coin table must not swallow the key/item cadence.
        long owed = 0;
        if (c.streakRewards.length > 0) {
            int idx = Math.min(s.streak, c.streakRewards.length) - 1;
            owed = DifficultyScale.scaleCoins(
                    c.streakRewards[Math.max(0, idx)]);
        }
        long coins = paidCoins(LotusCoreApi.get(),
                player.getUniqueId(), owed, "streak:" + s.streak);
        warnClamped(player, owed, coins);
        String extra = "";
        if (c.streakKeyEveryDays > 0
                && s.streak % c.streakKeyEveryDays == 0) {
            giveOrDrop(player, crateKey());
            extra += msg.get("streak-reward-key");
        }
        if (c.streakItemEveryDays > 0 && c.streakItemAmount > 0
                && s.streak % c.streakItemEveryDays == 0) {
            giveOrDrop(player, new ItemStack(c.streakItem,
                    c.streakItemAmount));
            extra += msg.get("streak-reward-item",
                    "amount", c.streakItemAmount,
                    "item", Quests.pretty(c.streakItem));
        }
        if (owed > 0 || !extra.isEmpty()) {
            player.sendMessage(msg.get("streak-reward", "day", s.streak,
                    "coins", CoinMath.format(coins)) + extra);
        }
    }

    /**
     * Placeholder values for Core's PlaceholderAPI expansion.
     * Keys: skill_<name> (level), skill_<name>_xp / _xp_into / _xp_needed /
     * _progress (raw, parseable; _xp_formatted / _xp_into_formatted /
     * _xp_needed_formatted are the comma-grouped display forms),
     * total_skill, streak, job, magnet_radius, telekinesis,
     * magnet, xpfb, skill_max. Unknown key or null uuid -> null.
     * Safe to call async: only concurrent-cache peeks, no entry creation.
     */
    public String placeholderValue(UUID u, String key) {
        if (u == null) return null;
        String[] parsed = PlaceholderKeys.parse(key);
        if (parsed == null) return null;
        String kind = parsed[0];
        SkillsConfig c = cfg;
        if ("total".equals(kind)) return String.valueOf(totalLevel(u));
        if ("max".equals(kind)) return String.valueOf(curve.getMaxLevel());
        if ("streak".equals(kind)) {
            SkillsStore.State s = store.peekState(u);
            return String.valueOf(s == null ? 0 : s.streak);
        }
        if ("job".equals(kind)) {
            SkillsStore.State s = store.peekState(u);
            if (s == null || s.job == null || s.job.isEmpty()) return "";
            SkillsConfig.JobDef def = c.jobs.get(s.job);
            return def != null ? def.display : s.job;
        }
        if ("magnet_radius".equals(kind)) {
            return String.valueOf(c.magnetRadius(totalLevel(u)));
        }
        if ("telekinesis".equals(kind) || "magnet".equals(kind) || "xpfb".equals(kind)) {
            SkillsStore.State s = store.peekState(u);
            boolean on = s == null || ("telekinesis".equals(kind) ? s.telekinesis
                    : "magnet".equals(kind) ? s.magnet : s.xpfb);
            return on ? "on" : "off";
        }
        Skill skill = Skill.byKey(parsed[1]);
        if (skill == null) return null;
        long xp = store.peekXp(u, skill);
        if ("level".equals(kind)) return String.valueOf(curve.levelForXp(xp));
        if ("xp".equals(kind)) return String.valueOf(xp);
        if ("xp_formatted".equals(kind)) return CoinMath.format(xp);
        if ("xp_into".equals(kind)) return String.valueOf(curve.xpIntoLevel(xp));
        if ("xp_into_formatted".equals(kind)) {
            return CoinMath.format(curve.xpIntoLevel(xp));
        }
        if ("xp_needed".equals(kind)) return String.valueOf(curve.xpNeededForNext(xp));
        if ("xp_needed_formatted".equals(kind)) {
            return CoinMath.format(curve.xpNeededForNext(xp));
        }
        if ("progress".equals(kind)) {
            return String.valueOf(curve.progressPercent(xp));
        }
        return null;
    }
}
