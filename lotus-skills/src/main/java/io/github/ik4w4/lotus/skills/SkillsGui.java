package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * /skills grid, roadmap pages, /quests cards, /jobs picker.
 * Navigation (docs/GUI-STANDARD.md): all 54 slots, header 4,
 * Back ARROW 45 (roadmap -> Skills; Skills/Quests/Jobs -> Menu,
 * direct opens included), Previous ARROW 47 / page BOOK 49 /
 * Next SPECTRAL_ARROW 51 on the roadmap, Close BARRIER 53
 * (an arrow is never Close). The holder carries the
 * opened-from-menu flag from the top-level open into sub-GUIs.
 * Titles/materials/sounds from config gui.*, every string from
 * messages.yml. All clicks/drags in these inventories are cancelled
 * (shift, number-key, double, drop included); actions only fire for
 * plain left/right clicks in the top inventory.
 */
public final class SkillsGui implements Listener {
    static final class Holder implements InventoryHolder {
        Inventory inv;
        String type;
        Skill skill;
        int page;
        boolean fromMenu;
        List<String> jobIds;
        public Inventory getInventory() { return inv; }
    }

    private static final int[] SKILL_SLOTS = {10, 12, 14, 16, 20, 22, 24};
    private static final int[] QUEST_SLOTS = {11, 13, 15};
    // Centred 6 default jobs (mod-identical); 38/42 = custom 7th/8th pair.
    private static final int[] JOB_SLOTS = {20, 22, 24, 29, 31, 33, 38, 42};

    private final LotusSkillsPlugin plugin;
    private final SkillsService service;
    private final Quests quests;
    private final Set<UUID> clickGuard = new HashSet<UUID>();

    public SkillsGui(LotusSkillsPlugin p, SkillsService s, Quests q) {
        plugin = p; service = s; quests = q;
    }

    static ItemStack item(Material m, String name, List<String> lore) {
        return item(m, name, lore, 1, false);
    }

    static ItemStack item(Material m, String name, List<String> lore, int count, boolean glint) {
        ItemStack st = new ItemStack(m == null || !m.isItem()
                ? Material.STONE : m, Math.max(1, Math.min(64, count)));
        ItemMeta meta = st.getItemMeta();
        if (meta != null) {
            // Name/lore may be pre-coloured message text or a raw
            // '&' hardcoded line (Back arrow); colour both here so
            // no raw code can reach the client. Idempotent on
            // section-sign text.
            meta.setDisplayName(Text.color(name));
            if (lore != null) {
                java.util.List<String> coloured =
                        new java.util.ArrayList<String>(lore.size());
                for (String line : lore) coloured.add(Text.color(line));
                meta.setLore(Text.compactLore(coloured));
            }
            // No vanilla lore on GUI items: a sword/pickaxe icon must
            // not show "When in Main Hand: Attack Damage" etc.
            // values() = every hide flag this tier has (classic
            // HIDE_POTION_EFFECTS, modern HIDE_ADDITIONAL_TOOLTIP /
            // HIDE_ARMOR_TRIM / ...), one source for both tiers.
            meta.addItemFlags(ItemFlag.values());
            if (glint) {
                org.bukkit.enchantments.Enchantment e =
                        org.bukkit.enchantments.Enchantment.getByKey(NamespacedKey.minecraft("unbreaking"));
                if (e == null) {
                    e = org.bukkit.enchantments.Enchantment.getByKey(NamespacedKey.minecraft("durability"));
                }
                if (e != null) meta.addEnchant(e, 1, true);
            }
            st.setItemMeta(meta);
        }
        return st;
    }

    private Inventory base(Holder h, int size, String title) {
        SkillsConfig c = service.config();
        Inventory inv = Bukkit.createInventory(h, size, title);
        h.inv = inv;
        String blank = service.messages().get("gui-filler-name");
        ItemStack filler = item(c.guiFiller, blank, null);
        ItemStack checker = item(c.guiChecker, blank, null);
        ItemStack corner = item(c.guiCorner, blank, null);
        int rows = size / 9;
        // Global frame: black border, uniform gray inner fill
        // (checker material), purple corners 0/8 ONLY - no
        // mid-border accents, no alternating checker. Bottom
        // corners are nav: Back 45 / Close 53, placed by nav().
        for (int i = 0; i < size; i++) {
            int row = i / 9, col = i % 9;
            boolean border = row == 0 || row == rows - 1 || col == 0 || col == 8;
            inv.setItem(i, border ? filler : checker);
        }
        inv.setItem(0, corner); inv.setItem(8, corner);
        return inv;
    }

    /**
     * Close BARRIER, slot 53 on every GUI. Name/lore/material are
     * standard, never themed: an old messages/config copy cannot
     * revive an arrow Close.
     */
    private ItemStack closeItem() {
        return item(Material.BARRIER, "&c\u2716 Close",
                java.util.Collections.singletonList(
                        "&e\u25b6 Click to close"));
    }

    /** Back ARROW, slot 45, labelled with its destination. */
    private ItemStack backItem(String destination) {
        return item(Material.ARROW, "&e\u2190 Back to " + destination,
                java.util.Collections.singletonList(
                        "&e\u25b6 Click to go back"));
    }

    /** Place Back 45 + Close 53 on the bottom border row. */
    private void nav(Inventory inv, String backDestination) {
        inv.setItem(LotusRouter.BACK_SLOT, backItem(backDestination));
        inv.setItem(LotusRouter.CLOSE_SLOT, closeItem());
    }

    /** Roadmap icon count: the level itself up to 64, else 1. */
    static int roadmapCount(int level) {
        return level >= 1 && level <= 64 ? level : 1;
    }

    private boolean guiAllowed(Player p) {
        if (service.config().featGui) return true;
        p.sendMessage(service.messages().get("feature-disabled"));
        return false;
    }

    /**
     * One skill card (main grid + roadmap header share it, so the
     * progress lore can never drift). At the maximum the bar is
     * full and the label is Maximum alone, with total experience
     * under it instead of into/needed.
     */
    private ItemStack skillCard(Player p, Skill skill) {
        return skillCard(p, skill, true);
    }

    private ItemStack skillCard(Player p, Skill skill,
                                boolean clickHint) {
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        SkillCurve curve = service.curve();
        long xp = service.store().peekXp(p.getUniqueId(), skill);
        int lvl = curve.levelForXp(xp);
        boolean maximum = curve.isMaxLevel(xp);
        String into = CoinMath.format(curve.xpIntoLevel(xp));
        String needed = CoinMath.format(curve.xpNeededForNext(xp));
        List<String> lore = new ArrayList<String>(msg.getList("gui-skill-lore",
                "color", skill.color, "level", lvl,
                "max", curve.getMaxLevel(),
                "pips", SkillsLore.skillPips(lvl,
                        curve.getMaxLevel(), skill.color),
                "bar", Text.progressBar(curve.progressFraction(xp), 10),
                "into", into, "needed", needed,
                "progress", maximum ? msg.get("xpfb-max")
                        : curve.progressPercent(xp) + "%"));
        lore.add(maximum
                ? msg.get("gui-skill-experience-max",
                        "total", CoinMath.format(xp))
                : msg.get("gui-skill-experience",
                        "into", into, "needed", needed));
        lore.addAll(buffLore(skill, lvl));
        // Roadmap header reuses this card but is not clickable.
        // SkyBlock shape: stats, blank, click line, footer last.
        if (clickHint) { lore.add(""); lore.add(msg.get("gui-skill-click")); }
        lore = SkillsLore.withFooter(lore,
                SkillsLore.footer(skill.color, "SKILL"));
        // Standard: main GUI icons are count 1; level lives in
        // the name/lore only. (Roadmap grid is the one documented
        // exception: its count is the level it represents.)
        return item(c.skillIcons.get(skill),
                msg.get("gui-skill-name", "color", skill.color,
                        "skill", skill.display, "level", lvl),
                lore, 1, maximum);
    }

    /**
     * Buff lore: one plain line per buff at its exact current
     * value (difficulty never scales buffs). No next-level line:
     * two unlabelled values repeated these lines ambiguously;
     * the header states buffs grow with each level.
     */
    private List<String> buffLore(Skill skill, int lvl) {
        return service.messages().getList("gui-buff-lore",
                "buff1", buffLine(skill, true, lvl),
                "buff2", buffLine(skill, false, lvl));
    }

    private String buffLine(Skill skill, boolean first, int lvl) {
        SkillsConfig.BuffCfg buff = service.config().buffs.get(skill);
        return service.messages().get(
                "gui-buff-" + skill.key() + (first ? "-1" : "-2"),
                "value", buffValue(skill, first, lvl),
                "crit", buff == null ? "1.5"
                        : SkillBuffs.formatNumber(buff.critMultiplier));
    }

    /** One buff's value text at a level (OFF / %). */
    private String buffValue(Skill skill, boolean first, int lvl) {
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        SkillsConfig.BuffCfg buff = c.buffs.get(skill);
        if (!c.buffsEnabled || buff == null || !buff.enabled
                || !(first ? buff.aEnabled : buff.bEnabled)) {
            return msg.get("gui-buff-off");
        }
        double value = first
                ? SkillBuffs.percentAt(lvl, buff.aPerLevel, buff.aMax)
                : SkillBuffs.percentAt(lvl, buff.bPerLevel, buff.bMax);
        // Farming saturation is points, everything else percent.
        return skill == Skill.FARMING && !first
                ? SkillBuffs.formatNumber(value)
                : SkillBuffs.formatPercent(value);
    }

    /**
     * Telekinesis state line: Locked below the Lotus Level unlock,
     * ON/OFF only once unlocked (the toggle means nothing before).
     */
    private String telekinesisState(Player p) {
        SkillsMessages msg = service.messages();
        if (!LotusCoreApi.get().level()
                .hasTelekinesisUnlocked(p.getUniqueId())) {
            return first(msg, "gui-telekinesis-state-locked", "level",
                    LotusCoreApi.get().level().getTelekinesisUnlockLevel());
        }
        return first(msg, service.store().state(p.getUniqueId()).telekinesis
                ? "gui-telekinesis-state-on" : "gui-telekinesis-state-off");
    }

    public void openSkills(Player p) {
        openSkills(p, LotusRouter.consumeMenuOrigin(p));
    }

    private void openSkills(Player p, boolean fromMenu) {
        if (!guiAllowed(p)) return;
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        Holder h = new Holder();
        h.type = "skills"; h.fromMenu = fromMenu;
        // 54 slots: header 4, skill cards 10/12/14/16 + 20/22/24,
        // Legend 49, Back 45, Close 53
        // (47/49/51 stay black border: not a paged GUI).
        // Black border, uniform gray inner, purple corners 0/8.
        Inventory inv = base(h, 54, msg.format(c.titleSkills));
        int total = service.totalLevel(p.getUniqueId());
        inv.setItem(LotusRouter.HEADER_SLOT, item(c.guiHeader,
                msg.get("gui-header-name", "total", total,
                        "max", service.curve().getMaxLevel()),
                noClickHints(msg.getList("gui-header-lore",
                        "total", total,
                        "max", service.curve().getMaxLevel(),
                        "max_total", Skill.values().length
                                * service.curve().getMaxLevel()))));
        Skill[] skills = Skill.values();
        for (int i = 0; i < skills.length; i++) {
            inv.setItem(SKILL_SLOTS[i], skillCard(p, skills[i]));
        }
        nav(inv, "Menu");
        // Legend carries only what no card shows: pips meaning,
        // Magnet radius/next tier, Telekinesis state, the daily
        // bonus and how training works. No card text repeated.
        java.util.List<String> legend = new java.util.ArrayList<String>();
        legend.addAll(noClickHints(msg.getList("gui-skills-legend-lore")));
        int radius = c.magnetRadius(total);
        legend.addAll(msg.getList("gui-total-lore",
                "radius", radius + (radius == 1 ? " block" : " blocks"),
                "total", total));
        int nextTotal = -1;
        for (int i = 0; i < c.magnetThresholds.length; i++) {
            if (total < c.magnetThresholds[i]) {
                nextTotal = c.magnetThresholds[i];
                break;
            }
        }
        legend.addAll(nextTotal >= 0
                ? msg.getList("gui-magnet-next-line",
                        "next_total", nextTotal)
                : msg.getList("gui-magnet-max-line"));
        legend.addAll(msg.getList("gui-telekinesis-line",
                "telekinesis", telekinesisState(p)));
        if (c.dailyBonusEnabled && c.dailyBonusPercent > 0) {
            legend.addAll(msg.getList("gui-daily-bonus-line",
                    "daily_bonus",
                    SkillBuffs.formatNumber(c.dailyBonusPercent)));
        }
        legend.add("");
        legend.addAll(msg.getList("gui-how-lore",
                "level", LotusCoreApi.get().level()
                        .getTelekinesisUnlockLevel(),
                "max", service.curve().getMaxLevel()));
        inv.setItem(49, item(c.guiLegend, "&e&lLegend", legend));
        p.openInventory(inv);
        c.soundOpen.play(p);
    }

    private void openRoadmap(Player p, Skill skill, int page,
                             boolean fromMenu) {
        if (!guiAllowed(p)) return;
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        int pages = SkillCurve.roadmapPages(service.curve().getMaxLevel());
        page = Math.max(0, Math.min(pages - 1, page));
        Holder h = new Holder();
        h.type = "roadmap"; h.skill = skill; h.page = page;
        h.fromMenu = fromMenu;
        Inventory inv = base(h, 54, msg.format(c.titleRoadmap,
                "color", skill.color, "skill", skill.display.toUpperCase(),
                "page", page + 1, "pages", pages));
        int lvl = service.level(p.getUniqueId(), skill);
        // Header card slot 4: the skill's own icon/colour, like /skills.
        inv.setItem(LotusRouter.HEADER_SLOT, skillCard(p, skill, false));
        int start = 2 + page * 21;
        for (int i = 0; i < 21; i++) {
            int level = start + i;
            if (level > service.curve().getMaxLevel()) break;
            int slot = 10 + (i / 7) * 9 + (i % 7);
            boolean claimed = level <= lvl, next = level == lvl + 1;
            Material mat = claimed ? c.guiRoadmapClaimed
                    : next ? c.guiRoadmapNext : c.guiRoadmapLocked;
            if (level % 10 == 0) mat = claimed ? c.guiRoadmapMilestoneClaimed : c.guiRoadmapMilestone;
            // Lore shows the difficulty-scaled grant, same as level-up.
            List<String> lore = new ArrayList<String>(msg.getList("gui-roadmap-lore",
                    "coins", CoinMath.format(DifficultyScale.scaleCoins(
                            service.curve().prizeCoins(level))),
                    "level_xp", CoinMath.format(DifficultyScale.scaleLevelXp(
                            service.curve().levelXpReward(level)))));
            if (c.keyCounts.containsKey(level)) {
                lore.addAll(msg.getList("gui-roadmap-key-line",
                        "keys", c.keyCounts.get(level)));
            }
            Object[] milestoneItem = c.milestoneItems.get(level);
            if (milestoneItem != null) {
                lore.addAll(msg.getList("gui-roadmap-item-line",
                        "amount", milestoneItem[1],
                        "item", Quests.pretty(
                                (org.bukkit.Material) milestoneItem[0])));
            }
            if (service.emblemStartsAt(level)) {
                lore.addAll(msg.getList("gui-roadmap-emblem-line",
                        "emblem", service.emblemFor(level)));
            }
            lore.addAll(msg.getList("gui-roadmap-needs",
                    "xp", CoinMath.format(service.curve().cumXp(level))));
            lore.add("");
            lore.addAll(msg.getList(claimed ? "gui-roadmap-claimed"
                    : next ? "gui-roadmap-next" : "gui-roadmap-locked"));
            lore = SkillsLore.withFooter(lore,
                    SkillsLore.footer(skill.color, "SKILL PRIZE"));
            // Roadmap grid exception: count = level while it fits
            // a stack (documented standard; every other main GUI
            // icon is count 1). Above 64 (max-level is configurable
            // to 500) count is 1, never a capped 64 that makes
            // every later icon read the same - same rule as the
            // Core Level roadmap.
            inv.setItem(slot, item(mat,
                    msg.get("gui-roadmap-name", "color", skill.color,
                            "skill", skill.display, "level", level),
                    lore, roadmapCount(level), next));
        }
        // Legend row: real sample items, same materials as the
        // grid, each labelled claimed/next/locked/milestone.
        ItemStack checker = item(c.guiChecker, msg.get("gui-filler-name"), null);
        // 36/44 stay black border: purple is corners 0/8 only.
        inv.setItem(37, item(c.guiRoadmapClaimed,
                last(msg, "gui-roadmap-claimed"),
                msg.getList("gui-roadmap-legend-claimed-lore")));
        inv.setItem(39, item(c.guiRoadmapNext,
                last(msg, "gui-roadmap-next"),
                msg.getList("gui-roadmap-legend-next-lore"), 1, true));
        inv.setItem(41, item(c.guiRoadmapLocked,
                last(msg, "gui-roadmap-locked"),
                msg.getList("gui-roadmap-legend-locked-lore")));
        inv.setItem(43, item(c.guiRoadmapMilestone,
                msg.get("gui-roadmap-legend-milestone-name"),
                msg.getList("gui-roadmap-legend-milestone-lore")));
        // Nav row (standard, never themed by legacy config keys):
        // Back ARROW 45, Previous ARROW 47, page BOOK 49,
        // Next SPECTRAL_ARROW 51, Close BARRIER 53. No arrow on a
        // dead direction: gray pane instead.
        nav(inv, "Skills");
        inv.setItem(LotusRouter.PREV_SLOT, page > 0
                ? item(Material.ARROW, "&e\u25c0 Previous Page",
                        java.util.Collections.singletonList(
                                "&e\u25b6 Click for previous page"))
                : checker);
        int end = Math.min(service.curve().getMaxLevel(), start + 20);
        inv.setItem(LotusRouter.PAGE_SLOT, item(Material.BOOK,
                "&ePage " + (page + 1) + " &7/ " + pages,
                java.util.Arrays.asList(
                        "&7" + skill.display + " levels &f" + start
                                + " to " + end + " &7of &f"
                                + service.curve().getMaxLevel()),
                page + 1, false));
        inv.setItem(LotusRouter.NEXT_SLOT, page < pages - 1
                ? item(Material.SPECTRAL_ARROW, "&eNext Page \u25b6",
                        java.util.Collections.singletonList(
                                "&e\u25b6 Click for next page"))
                : checker);
        p.openInventory(inv);
        c.soundOpen.play(p);
    }

    public void openQuests(Player p) {
        openQuests(p, LotusRouter.consumeMenuOrigin(p));
    }

    private void openQuests(Player p, boolean fromMenu) {
        if (!guiAllowed(p)) return;
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        if (!c.featQuests) { p.sendMessage(msg.get("feature-disabled")); return; }
        Holder h = new Holder();
        h.type = "quests"; h.fromMenu = fromMenu;
        Inventory inv = base(h, 54, msg.format(c.titleQuests));
        inv.setItem(LotusRouter.HEADER_SLOT, item(c.guiHeader,
                msg.get("gui-quests-header-name"),
                noClickHints(msg.getList("gui-quests-header-lore"))));
        nav(inv, "Menu");
        Material[] mats = {c.guiQuestEasy, c.guiQuestMedium, c.guiQuestHard};
        String[] names = {"gui-quest-easy-name", "gui-quest-medium-name", "gui-quest-hard-name"};
        List<Quests.Quest> daily = quests.dailyForToday();
        for (int i = 0; i < daily.size() && i < 3; i++) {
            inv.setItem(QUEST_SLOTS[i], questCard(p, daily.get(i), mats[i], msg.get(names[i]), i));
        }
        Quests.Quest weekly = quests.weeklyForThisWeek();
        if (weekly != null) {
            inv.setItem(31, questCard(p, weekly, c.guiQuestWeekly, msg.get("gui-quest-weekly-name"), 3));
        }
        SkillsStore.State s = service.store().state(p.getUniqueId());
        if (c.featStreak) {
            // Live config values, difficulty-scaled like the grant:
            // today's streak reward, key/item cadence when enabled.
            java.util.List<String> streakLore = new ArrayList<String>(
                    msg.getList("gui-streak-lore",
                            "pips", SkillsLore.streakPips(s.streak,
                                    c.streakRewards.length, "&6"),
                            "coins",
                            CoinMath.format(DifficultyScale.scaleCoins(
                                    c.streakRewards.length == 0 ? 0
                                            : c.streakRewards[Math.min(
                                                    Math.max(s.streak, 1),
                                                    c.streakRewards.length)
                                                    - 1]))));
            if (c.streakKeyEveryDays > 0) {
                streakLore.addAll(msg.getList("gui-streak-key-line",
                        "days", c.streakKeyEveryDays));
            }
            if (c.streakItemEveryDays > 0 && c.streakItemAmount > 0) {
                streakLore.addAll(msg.getList("gui-streak-item-line",
                        "amount", c.streakItemAmount,
                        "item", Quests.pretty(c.streakItem),
                        "days", c.streakItemEveryDays));
            }
            inv.setItem(39, item(c.guiStreak,
                    msg.get("gui-streak-name", "day", s.streak),
                    SkillsLore.withFooter(streakLore,
                            SkillsLore.footer("&6", "LOGIN STREAK"))));
        }
        inv.setItem(41, item(c.guiReset, msg.get("gui-reset-name"),
                SkillsLore.withFooter(
                        msg.getList("gui-reset-lore",
                                "timezone", c.zone.getId()),
                        SkillsLore.footer("&b", "QUEST RESET"))));
        inv.setItem(49, item(c.guiLegend, "&e&lLegend",
                msg.getList("gui-quests-legend-lore",
                        "timezone", c.zone.getId())));
        p.openInventory(inv);
        c.soundOpen.play(p);
    }

    private ItemStack questCard(Player p, Quests.Quest q, Material mat,
                                String name, int tier) {
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        int have = quests.countInInventory(p, q.material);
        boolean done = quests.isClaimed(p, q);
        boolean ready = !done && have >= q.amount;
        Material shown = done ? c.guiQuestClaimed : ready ? c.guiQuestReady : mat;
        String state = first(msg, done ? "gui-quest-state-claimed"
                : ready ? "gui-quest-state-ready" : "gui-quest-state-locked");
        // Difficulty pips on daily cards (Easy/Medium/Hard);
        // the weekly card is a different cycle, so no pips.
        String[] tierColors = {"&a", "&e", "&c", "&d"};
        java.util.List<String> lore = new ArrayList<String>(
                msg.getList("gui-quest-lore",
                "pips", tier < 3 ? SkillsLore.questPips(tier,
                        tierColors[tier]) : "",
                "amount", CoinMath.format(q.amount), "item", pretty(q.material),
                "progress_color", ready || done ? "&a" : "&7",
                "have", CoinMath.format(Math.min(have, q.amount)),
                "coins", CoinMath.format(DifficultyScale.scaleQuestCoins(q.coins)),
                "level_xp", CoinMath.format(
                        DifficultyScale.scaleLevelXp(q.levelXp)),
                "state", state));
        if (q.keys > 0) {
            // Key line above the blank + state line (last entries).
            java.util.List<String> keyLine = msg.getList(
                    "gui-quest-key-line", "keys", q.keys);
            if (!keyLine.isEmpty()) {
                lore.add(Math.max(0, lore.size() - 1), keyLine.get(0));
            }
        }
        // SkyBlock shape: blank before the state/click line,
        // category footer last.
        if (!lore.isEmpty()) lore.add(lore.size() - 1, "");
        lore = SkillsLore.withFooter(lore, SkillsLore.footer(
                tierColors[tier], tier < 3 ? "DAILY QUEST" : "WEEKLY QUEST"));
        return item(shown, name, lore);
    }

    public void openJobs(Player p) {
        openJobs(p, LotusRouter.consumeMenuOrigin(p));
    }

    private void openJobs(Player p, boolean fromMenu) {
        if (!guiAllowed(p)) return;
        SkillsConfig c = service.config();
        SkillsMessages msg = service.messages();
        if (!c.featJobs) { p.sendMessage(msg.get("feature-disabled")); return; }
        Holder h = new Holder();
        h.type = "jobs"; h.fromMenu = fromMenu;
        h.jobIds = new ArrayList<String>();
        Inventory inv = base(h, 54, msg.format(c.titleJobs));
        inv.setItem(LotusRouter.HEADER_SLOT, item(c.guiHeader,
                msg.get("gui-jobs-header-name"),
                noClickHints(msg.getList("gui-jobs-header-lore"))));
        nav(inv, "Menu");
        String current = service.store().state(p.getUniqueId()).job;
        int i = 0;
        for (SkillsConfig.JobDef job : c.jobs.values()) {
            if (i >= JOB_SLOTS.length) break;
            h.jobIds.add(job.id);
            boolean active = job.id.equals(current);
            inv.setItem(JOB_SLOTS[i], item(job.icon,
                    msg.get("gui-job-name", "job", job.display)
                            + (active ? " &a\u2714" : ""),
                    SkillsLore.withFooter(msg.getList("gui-job-lore",
                            "color", job.skill.color, "skill", job.skill.display,
                            // Exact pay per granted XP: base-XP pay
                            // x coins / skillXp (see DifficultyScale).
                            "pay", DifficultyScale.formatRate(
                                    DifficultyScale.effectiveJobPay(
                                            job.payPerXp, DifficultyScale.coins(),
                                            DifficultyScale.skillXpMultiplier())),
                            "action", first(msg, job.id.equals(current)
                                    ? "gui-job-leave" : "gui-job-join")),
                            SkillsLore.footer("&a", "JOB"))));
            i++;
        }
        inv.setItem(49, item(c.guiLegend, "&e&lLegend",
                msg.getList("gui-jobs-legend-lore")));
        p.openInventory(inv);
        c.soundOpen.play(p);
    }

    /**
     * Header/legend icons are not clickable, so click hints in
     * their lore are dead text; drop them (also fixes lore from
     * an older messages.yml that still carries the hint line).
     */
    static List<String> noClickHints(List<String> lore) {
        List<String> out = new ArrayList<String>();
        if (lore != null) {
            for (String line : lore) {
                String plain = line == null ? ""
                        : SkillsText.strip(line).trim()
                                .toLowerCase(java.util.Locale.ROOT);
                if (!plain.contains("click")) out.add(line);
            }
        }
        return out;
    }

    private static String last(SkillsMessages msg, String key) {
        List<String> lines = msg.getList(key);
        return lines.isEmpty() ? "" : lines.get(lines.size() - 1);
    }

    private static String first(SkillsMessages msg, String key, Object... pairs) {
        List<String> lines = msg.getList(key, pairs);
        return lines.isEmpty() ? "" : lines.get(0);
    }

    private static String pretty(Material m) {
        String[] w = m.name().toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String x : w) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(x.charAt(0))).append(x.substring(1));
        }
        return sb.toString();
    }

    /** Close any open LotusSkills GUI (reload: no stale quest/job state). */
    public void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) {
                p.closeInventory();
            }
        }
        clickGuard.clear();
    }

    public void clearPlayer(UUID u) { clickGuard.remove(u); }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof Holder)) return;
        // Cancel everything: shift/number/double/drop/creative included.
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player)) return;
        ClickType click = event.getClick();
        if (click != ClickType.LEFT && click != ClickType.RIGHT) return;
        Holder h = (Holder) event.getInventory().getHolder();
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize()) return; // bottom inventory
        Player p = (Player) event.getWhoClicked();
        // Re-check on click: revoking lotus.skills.use closes the GUI
        // path too, not only the command that opened it.
        if (!p.hasPermission("lotus.skills.use")) {
            p.closeInventory();
            return;
        }
        if (!clickGuard.add(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            public void run() { clickGuard.remove(p.getUniqueId()); }
        }, 3L);
        service.config().soundClick.play(p);
        if (slot == LotusRouter.CLOSE_SLOT) { p.closeInventory(); return; }
        if (slot == LotusRouter.BACK_SLOT) {
            // Sub-GUI backs to its parent, top-level to the menu
            // (direct command opens included: never a dead end).
            if ("roadmap".equals(h.type)) openSkills(p, h.fromMenu);
            else LotusRouter.openMenu(p);
            return;
        }
        if ("skills".equals(h.type)) {
            for (int i = 0; i < SKILL_SLOTS.length; i++) {
                if (slot == SKILL_SLOTS[i]) {
                    Skill s = Skill.values()[i];
                    int next = service.level(p.getUniqueId(), s) + 1;
                    openRoadmap(p, s, SkillCurve.roadmapPageForLevel(next),
                            h.fromMenu);
                    return;
                }
            }
        } else if ("roadmap".equals(h.type)) {
            if (slot == LotusRouter.PREV_SLOT && h.page > 0) {
                openRoadmap(p, h.skill, h.page - 1, h.fromMenu);
            } else if (slot == LotusRouter.NEXT_SLOT && h.page
                    < SkillCurve.roadmapPages(service.curve().getMaxLevel()) - 1) {
                openRoadmap(p, h.skill, h.page + 1, h.fromMenu);
            }
        } else if ("quests".equals(h.type)) {
            List<Quests.Quest> daily = quests.dailyForToday();
            for (int i = 0; i < daily.size() && i < 3; i++) {
                if (slot == QUEST_SLOTS[i]) {
                    quests.collect(p, daily.get(i));
                    openQuests(p, h.fromMenu);
                    return;
                }
            }
            if (slot == 31) {
                Quests.Quest w = quests.weeklyForThisWeek();
                if (w != null) { quests.collect(p, w); openQuests(p, h.fromMenu); }
            }
        } else if ("jobs".equals(h.type) && h.jobIds != null) {
            for (int i = 0; i < h.jobIds.size() && i < JOB_SLOTS.length; i++) {
                if (slot == JOB_SLOTS[i]) {
                    String id = h.jobIds.get(i);
                    SkillsConfig.JobDef def = service.config().jobs.get(id);
                    if (def == null) return;
                    SkillsStore.State s = service.store().state(p.getUniqueId());
                    s.job = id.equals(s.job) ? "" : id;
                    service.store().saveState(p.getUniqueId());
                    SkillsMessages msg = service.messages();
                    p.sendMessage(s.job.isEmpty()
                            ? msg.get("job-left", "job", def.display)
                            : msg.get("job-joined", "job", def.display));
                    service.config().soundJob.play(p);
                    openJobs(p, h.fromMenu);
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Holder) event.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder() instanceof Holder
                && event.getPlayer() instanceof Player) {
            clickGuard.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clickGuard.remove(event.getPlayer().getUniqueId());
    }
}
