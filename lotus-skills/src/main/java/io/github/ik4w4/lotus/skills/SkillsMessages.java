package io.github.ik4w4.lotus.skills;

import io.github.ik4w4.lotus.core.util.Messages;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * messages.yml: every user-facing string. Embedded defaults mirror the
 * shipped file, so a deleted key falls back instead of printing blank,
 * and missing keys are appended to the file with their defaults
 * (existing values and comments are never rewritten). A key that
 * exists nowhere shows a humanized form of the key, never an error
 * string, and is warned about once. Supports '&' + &#RRGGBB hex
 * (SkillsText) and {placeholder} pairs.
 */
public final class SkillsMessages {
    private final Map<String, String> single = new LinkedHashMap<String, String>();
    private final Map<String, List<String>> lists = new LinkedHashMap<String, List<String>>();
    private final Set<String> warned =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private Logger logger = Logger.getLogger("LotusSkills");

    private SkillsMessages() { }

    public static SkillsMessages load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            try { if (!new java.io.File(plugin.getDataFolder(), "messages.yml").exists()) plugin.saveResource("messages.yml", false); }
            catch (Exception e) { plugin.getLogger().warning("Could not write messages.yml: " + e); }
        }
        return loadFrom(file, plugin.getLogger());
    }

    static SkillsMessages loadFrom(File file, Logger logger) {
        SkillsMessages m = new SkillsMessages();
        if (logger != null) m.logger = logger;
        Map<String, String> defSingle = defaultSingle();
        Map<String, List<String>> defLists = defaultLists();
        Map<String, Object> defaults = new LinkedHashMap<String, Object>();
        defaults.putAll(defSingle);
        defaults.putAll(defLists);
        Messages.appendMissingKeys(file, defaults, m.logger);
        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        int missing = 0;
        for (Map.Entry<String, String> e : defSingle.entrySet()) {
            String v = yml.getString(e.getKey());
            if (v == null) { v = e.getValue(); missing++; }
            m.single.put(e.getKey(), v);
        }
        for (Map.Entry<String, List<String>> e : defLists.entrySet()) {
            List<String> v = yml.getStringList(e.getKey());
            if (v == null || v.isEmpty()) { v = e.getValue(); missing++; }
            m.lists.put(e.getKey(), v);
        }
        // Keys the user added that we have no embedded default for.
        for (String key : yml.getKeys(true)) {
            if (yml.isConfigurationSection(key)
                    || m.single.containsKey(key) || m.lists.containsKey(key)) {
                continue;
            }
            if (yml.isList(key)) m.lists.put(key, yml.getStringList(key));
            else if (yml.getString(key) != null) m.single.put(key, yml.getString(key));
        }
        if (missing > 0) {
            m.logger.warning("messages.yml: " + missing
                    + " missing key(s), using built-in defaults for those.");
        }
        return m;
    }

    public int keyCount() { return single.size() + lists.size(); }

    private void warnOnce(String key) {
        if (warned.add(key)) {
            logger.warning("messages.yml has no key '" + key
                    + "' (not in the file, not in the built-in defaults);"
                    + " showing \"" + Messages.humanize(key) + "\" instead.");
        }
    }

    /** Coloured message with {placeholder} pairs filled. */
    public String get(String key, Object... pairs) {
        String template = single.get(key);
        if (template == null) {
            warnOnce(key);
            template = Messages.humanize(key);
        }
        return SkillsText.color(SkillsText.fill(template, pairs));
    }

    /** Coloured lore lines with {placeholder} pairs filled. */
    public List<String> getList(String key, Object... pairs) {
        List<String> template = lists.get(key);
        List<String> out = new ArrayList<String>();
        if (template == null) { warnOnce(key); return out; }
        for (String line : template) out.add(SkillsText.color(SkillsText.fill(line, pairs)));
        return out;
    }

    /** Colour + fill an arbitrary config template (GUI titles etc). */
    public String format(String template, Object... pairs) {
        return SkillsText.color(SkillsText.fill(template == null ? "" : template, pairs));
    }

    private static Map<String, String> defaultSingle() {
        Map<String, String> d = new LinkedHashMap<String, String>();
        d.put("player-only", "&cPlayer-only command.");
        d.put("no-permission", "&cNo permission.");
        d.put("feature-disabled", "&cDisabled.");
        d.put("toggle-usage", "&e/{command} &7[on|off]");
        d.put("toggle-state", "&f{name}: {state}{extra}");
        d.put("toggle-on", "&aOn");
        d.put("toggle-off", "&cOff");
        d.put("telekinesis-locked-extra", " &7· &cLocked &7Level {level}");
        d.put("level-up", "&6&l★ {color}{skill} &fLevel {level} &7· &6+{coins} Coins &7· &b+{level_xp} Level experience{key}{emblem}");
        d.put("level-up-key", " &7· &d+{keys}x Crate Key");
        d.put("level-up-item", " &7· &e+{amount}x {item}");
        d.put("emblem-master", "&b★ Master");
        d.put("emblem-grandmaster", "&d♛ Grandmaster");
        d.put("emblem-eternal", "&6✦ Eternal");
        d.put("daily-bonus-actionbar", "&6★ Daily +{percent}%");
        d.put("xpfb-entry", "{color}+{amount} {skill} experience &7· &f{into}/{needed} &a{percent}%");
        d.put("xpfb-separator", " &7| ");
        d.put("xpfb-max", "Maximum");
        d.put("streak-reward", "&6&l🎁 Streak Day {day} &7· &6+{coins} Coins");
        d.put("streak-reward-key", " &7· &d+Crate Key");
        d.put("streak-reward-item", " &7· &e+{amount}x {item}");
        d.put("quest-already-claimed", "&eAlready claimed.");
        d.put("quest-not-enough", "&c✖ Need &f{amount}x {item}&c, have &f{have}");
        d.put("quest-save-failed", "&c✖ Save failed. Nothing taken.");
        d.put("purse-clamped", "&c⚠ Purse full: &6{coins} Coins &cnot paid");
        d.put("quest-complete", "&a✔ Quest &7· &6+{coins} Coins &7· &b+{level_xp} Level experience");
        d.put("quest-complete-keys", " &7· &d+{keys}x Crate Key");
        d.put("job-joined", "&a✔ Job: &f&l{job}");
        d.put("job-left", "&a✔ Left job: &f&l{job}");
        d.put("gui-filler-name", " ");
        d.put("gui-skill-name", "{color}&l{skill} &7Level {level}");
        d.put("gui-header-name", "&d&l✦ SKILLS ✦");
        d.put("gui-roadmap-name", "{color}&l{skill} &7Level {level}");
        d.put("gui-roadmap-legend-milestone-name", "&d✦ Milestone");
        d.put("gui-quest-easy-name", "&a&lEasy &7Daily Quest");
        d.put("gui-quest-medium-name", "&e&lMedium &7Daily Quest");
        d.put("gui-quest-hard-name", "&c&lHard &7Daily Quest");
        d.put("gui-quest-weekly-name", "&d&lWeekly Quest");
        d.put("gui-streak-name", "&6&lStreak &7Day &f{day}");
        d.put("gui-reset-name", "&b&lReset");
        d.put("gui-job-name", "&a&l{job}");
        d.put("gui-quests-header-name", "&6&l✦ QUESTS ✦");
        d.put("gui-jobs-header-name", "&a&l✦ JOBS ✦");
        d.put("crate-key-name", "&f&lCommon Crate Key");
        d.put("alias-disabled", "&cUse &e/lotus {command}&c.");
        d.put("streak-info", "&6&lStreak &fDay {day}");
        d.put("skills-info", "&d&l✦ Skills &7· total &6{total} &7· &e/lotus skills &7for the roadmap");
        d.put("admin-help", "&e/lotus skills admin &7set <player> <skill> <level> [noprizes] | add <player> <skill> <xp> [noprizes] | reset <player> [skill] | key give <player> [amount] | reload");
        d.put("admin-set-usage", "&e/lotus skills admin set|add &7<player> <skill> <level|xp> [noprizes]");
        d.put("admin-unknown-player", "&cUnknown player: &f{player}");
        d.put("admin-unknown-skill", "&cUnknown skill: &f{skill}");
        d.put("admin-bad-amount", "&cBad amount: &f{amount} &7· max &f{max}");
        d.put("admin-set-done-noprizes", "&a✔ &f{player} {skill} Level {level} &7· &f{xp} experience &7· no prizes");
        d.put("admin-set-done-prizes", "&a✔ &f{player} {skill} Level {level} &7· &f{xp} experience &7· &a+{coins} Coins &7· &b+{level_xp} Level experience &7· &d+{keys}x Key");
        d.put("admin-prizes-online-only", "&c✖ &f{player} &cmust be online. Nothing changed.");
        d.put("admin-reset-done", "&a✔ &f{player} {skill} &areset to Level 1");
        d.put("admin-key-done", "&a✔ Gave &f{amount}x &dCrate Key &a→ &f{player}");
        d.put("admin-key-received", "&a✔ +{amount}x &dCrate Key &7· &e/lotus crate");
        d.put("prize-summary-header", "&6&l★ SKILL LEVEL UP");
        d.put("admin-summary-player", "&f{player} &7· {line}");
        d.put("prize-summary-skill", "{color}&l{skill} &fLevel {from} &e→ {color}&lLevel {to}");
        d.put("prize-summary-coins", "&a+{coins} Coins");
        d.put("prize-summary-level-xp", "&b+{level_xp} Level experience");
        d.put("prize-summary-items", "{items}");
        d.put("prize-summary-item-key", "&d+{keys}x Crate Key");
        d.put("prize-summary-milestone-items", "&e+{amount}x milestone item");
        d.put("prize-summary-emblem", "{emblem}");
        d.put("prize-summary-effect", "&a{effect}");
        d.put("buffs-usage", "&e/lotus skills buffs &7[on|off|<skill> on|off]");
        d.put("buffs-header", "&d&l✦ Buffs {state}");
        d.put("buffs-line", "&f{skill} {state}");
        d.put("buffs-set-global", "&a✔ Buffs {state}");
        d.put("buffs-set-skill", "&a✔ {skill} buffs {state}");
        d.put("gui-skill-click", "&e▶ Click to open the roadmap");
        d.put("gui-skill-experience",
                "&7Experience: &f{into} &7/ &f{needed}");
        d.put("gui-skill-experience-max",
                "&7Total experience: &f{total}");
        d.put("gui-buff-off", "&cOff");
        d.put("gui-buff-mining-1", "&7Extra ore drop chance: &a{value}");
        d.put("gui-buff-mining-2", "&7Experience from ores: &a+{value}");
        d.put("gui-buff-farming-1", "&7Extra crop drop chance: &a{value}");
        d.put("gui-buff-farming-2", "&7Saturation per harvest: &a+{value}");
        d.put("gui-buff-combat-1", "&7Damage dealt: &a+{value}");
        d.put("gui-buff-combat-2", "&7Critical hits deal x{crit}: &a{value}");
        d.put("gui-buff-foraging-1", "&7Extra log drop chance: &a{value}");
        d.put("gui-buff-foraging-2", "&7Apple drop chance: &a{value}");
        d.put("gui-buff-fishing-1", "&7Treasure on catch: &a{value}");
        d.put("gui-buff-fishing-2", "&7Experience per catch: &a+{value}");
        d.put("gui-buff-enchanting-1", "&7All experience gained: &a+{value}");
        d.put("gui-buff-enchanting-2", "&7Lapis refund chance: &a{value}");
        d.put("gui-buff-building-1", "&7Fall damage taken: &a-{value}");
        d.put("gui-buff-building-2", "&7Speed holding a block: &a+{value}");
        d.put("admin-reloaded", "&a✔ Reloaded.");
        return d;
    }

    private static Map<String, List<String>> defaultLists() {
        Map<String, List<String>> d = new LinkedHashMap<String, List<String>>();
        d.put("crate-key-lore", Arrays.asList("&7Opens the &fCommon Crate&7.", "&e\u25b6 Use &f/lotus crate", "", "&f&lCOMMON \u00b7 KEY"));
        // SkyBlock card shape: pips, progress, one plain line per
        // buff, blank, click line, category footer (SkillsGui
        // stamps the footer; legends carry only unique info).
        d.put("gui-skill-lore", Arrays.asList(
                "{pips}", "&a{bar} &f{progress}"));
        d.put("gui-total-lore", Arrays.asList(
                "&7Magnet radius: &b{radius}"));
        d.put("gui-magnet-next-line", Arrays.asList(
                "&7Next radius at total &f{next_total}"));
        d.put("gui-magnet-max-line", Arrays.asList(
                "&7Magnet radius is maximum"));
        d.put("gui-telekinesis-line", Arrays.asList(
                "&7Telekinesis: {telekinesis}"));
        d.put("gui-daily-bonus-line", Arrays.asList(
                "&7Daily bonus per skill: &a+{daily_bonus}%"));
        d.put("gui-header-lore", Arrays.asList(
                "&7Total level: &6{total} &7of &f{max_total}",
                "&7Prize at every skill level",
                "&7Buffs grow with each level"));
        d.put("gui-skills-legend-lore", Arrays.asList(
                "&7Six pips show level progress"));
        d.put("gui-how-lore", Arrays.asList(
                "&7Mine, farm, fight, chop, fish,",
                "&7enchant and build to train.",
                "&e/lotus telekinesis"));
        d.put("gui-telekinesis-state-on", Arrays.asList("&aOn"));
        d.put("gui-telekinesis-state-off", Arrays.asList("&cOff"));
        d.put("gui-telekinesis-state-locked",
                Arrays.asList("&c✖ Locked, Level {level}"));
        d.put("gui-quests-header-lore", Arrays.asList(
                "&7Deliver items for rewards",
                "&7Rewards scale with difficulty"));
        d.put("gui-jobs-header-lore", Arrays.asList(
                "&7Earn Coins by training a skill",
                "&7One job at a time."));
        d.put("gui-roadmap-lore", Arrays.asList(
                "&7Prize: &6{coins} Coins",
                "&7Prize: &b{level_xp} Level experience"));
        d.put("gui-roadmap-key-line",
                Arrays.asList("&dCrate Keys: +{keys}"));
        d.put("gui-roadmap-item-line",
                Arrays.asList("&e+{amount}x {item}"));
        d.put("gui-quest-key-line",
                Arrays.asList("&dCrate Keys: +{keys}"));
        d.put("gui-roadmap-emblem-line", Arrays.asList("{emblem}"));
        d.put("gui-roadmap-claimed", Arrays.asList("&a✔ Claimed"));
        d.put("gui-roadmap-next", Arrays.asList("&6▶ Next prize"));
        d.put("gui-roadmap-locked", Arrays.asList("&7✖ Locked"));
        d.put("gui-roadmap-needs", Arrays.asList(
                "&7Total experience: &b{xp}"));
        d.put("gui-roadmap-legend-claimed-lore", Arrays.asList(
                "&7Prize already paid"));
        d.put("gui-roadmap-legend-next-lore", Arrays.asList(
                "&7Earn this level next"));
        d.put("gui-roadmap-legend-locked-lore", Arrays.asList(
                "&7Reach this level to earn"));
        d.put("gui-roadmap-legend-milestone-lore", Arrays.asList(
                "&7Every tenth level"));
        d.put("gui-quest-lore", Arrays.asList(
                "{pips}",
                "&7Deliver &b{amount}x &f{item}",
                "&7Progress: {progress_color}{have} &7/ &f{amount}",
                "&7Reward: &6{coins} Coins",
                "&7Reward: &b{level_xp} Level experience",
                "{state}"));
        d.put("gui-quest-state-claimed", Arrays.asList("&a✔ Claimed"));
        d.put("gui-quest-state-ready",
                Arrays.asList("&e▶ Click to collect"));
        d.put("gui-quest-state-locked",
                Arrays.asList("&7✖ Items still needed"));
        d.put("gui-streak-lore", Arrays.asList(
                "{pips}", "&7Log in daily for Coins",
                "&7Today: &6{coins} Coins"));
        d.put("gui-streak-key-line", Arrays.asList(
                "&dCrate Keys: +1 every {days} days"));
        d.put("gui-streak-item-line", Arrays.asList(
                "&7+{amount}x {item} every {days} days"));
        d.put("gui-reset-lore", Arrays.asList(
                "&7Daily reset at midnight",
                "&7Weekly reset on Monday",
                "&7Reset time zone:", "&f{timezone}"));
        d.put("gui-job-lore", Arrays.asList(
                "&7Train {color}{skill}&7, earn Coins",
                "&7Pay: &6{pay} Coins &7per experience", "",
                "&e▶ Click to {action}"));
        d.put("gui-buff-lore", Arrays.asList("{buff1}", "{buff2}"));
        d.put("gui-quests-legend-lore", Arrays.asList(
                "&7Shop-bought items never count",
                "&7Worn items never count"));
        d.put("gui-jobs-legend-lore", Arrays.asList(
                "&7Switch jobs at any time",
                "&7Pay needs the matching skill",
                "&7Training has no pay limit"));
        d.put("gui-job-join", Arrays.asList("join"));
        d.put("gui-job-leave", Arrays.asList("leave"));
        return d;
    }
}
