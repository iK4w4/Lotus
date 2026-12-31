package io.github.ik4w4.lotus.enchants;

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
 * (EnchantsText) and {placeholder} pairs. Same shape as the other
 * modules' *Messages classes.
 */
public final class EnchantsMessages {
    private final Map<String, String> single = new LinkedHashMap<String, String>();
    private final Map<String, List<String>> lists = new LinkedHashMap<String, List<String>>();
    private final Set<String> warned =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private Logger logger = Logger.getLogger("LotusEnchants");

    private EnchantsMessages() { }

    public static EnchantsMessages load(JavaPlugin plugin) {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            try { if (!new java.io.File(plugin.getDataFolder(), "messages.yml").exists()) plugin.saveResource("messages.yml", false); }
            catch (Exception e) {
                plugin.getLogger().warning("Could not write messages.yml: " + e);
            }
        }
        return loadFrom(file, plugin.getLogger());
    }

    static EnchantsMessages loadFrom(File file, Logger logger) {
        EnchantsMessages m = new EnchantsMessages();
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
        for (String key : yml.getKeys(true)) {
            if (yml.isConfigurationSection(key)
                    || m.single.containsKey(key) || m.lists.containsKey(key)) {
                continue;
            }
            if (yml.isList(key)) m.lists.put(key, yml.getStringList(key));
            else if (yml.getString(key) != null) {
                m.single.put(key, yml.getString(key));
            }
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
        return EnchantsText.color(EnchantsText.fill(template, pairs));
    }

    /** Coloured lore lines with {placeholder} pairs filled. */
    public List<String> getList(String key, Object... pairs) {
        List<String> template = lists.get(key);
        List<String> out = new ArrayList<String>();
        if (template == null) { warnOnce(key); return out; }
        for (String line : template) {
            out.add(EnchantsText.color(EnchantsText.fill(line, pairs)));
        }
        return out;
    }

    /** Colour + fill an arbitrary config template (GUI titles etc). */
    public String format(String template, Object... pairs) {
        return EnchantsText.color(
                EnchantsText.fill(template == null ? "" : template, pairs));
    }

    private static Map<String, String> defaultSingle() {
        Map<String, String> d = new LinkedHashMap<String, String>();
        d.put("player-only", "&cPlayer-only command.");
        d.put("no-permission", "&cNo permission.");
        d.put("feature-disabled", "&cDisabled.");
        d.put("alias-disabled", "&cUse &e/lotus {command}&c.");
        d.put("hold-item", "&c✖ Hold gear, then &e/lotus enchants");
        d.put("bought", "&a✔ {enchant} {roman} &7· &c-{coins} Coins &7· &c-{xp} XP levels &7· Bal &6{balance}");
        d.put("removed", "&a✔ {enchant} removed &7· &a+{coins} Coins &7· &a+{xp} XP points");
        d.put("remove-refund-blocked", "&c✖ {enchant} kept: purse full. Spend, retry.");
        d.put("migration-refunded", "&a✔ Refund &a+{coins} Coins &7· &f{count} enchants &7· &f{books} books");
        d.put("migration-pending", "&c✖ Refund &6{coins} Coins&c pending. Rejoin to retry.");
        d.put("cant-afford-coins", "&c✖ {enchant} {roman}: &6{coins} Coins&c, have &6{balance}");
        d.put("cant-afford-xp", "&c✖ {enchant} {roman}: &b{xp} XP levels&c, have &b{levels}");
        d.put("max-tier", "&e{enchant} maxed &7· &f{roman}");
        d.put("not-applied", "&c✖ No {enchant} here.");
        d.put("conflict", "&c✖ {enchant} conflicts with {other}.");
        d.put("disabled-enchant", "&c✖ {enchant} disabled.");
        d.put("item-full", "&c✖ Normal full &7· max &f{max} &7+ 1 Ultimate");
        d.put("hand-changed", "&c✖ Hand item changed. Reopen &e/lotus enchants");
        d.put("unstack-first", "&c✖ Unstack the item first, then &e/lotus enchants");
        d.put("list-header", "&d&l✦ ENCHANTS ✦ &f{count} &7· hold gear, &e/lotus enchants");
        d.put("list-line", "{color}{enchant} &f{roman} &7· {applies}");
        d.put("list-separator", " &8| ");
        d.put("admin-help", "&e/lotus enchants admin toggle <enchant> [on|off] | give <player> <enchant> <tier> | reload");
        d.put("admin-unknown-player", "&cUnknown player: &f{player}");
        d.put("admin-unknown-enchant", "&cUnknown enchant: &f{enchant}");
        d.put("admin-bad-tier", "&cBad tier: &f{tier} &7· &f1-{max} &7for &f{enchant}");
        d.put("admin-toggled", "&a✔ {enchant}: {state}");
        d.put("admin-gave-book", "&a✔ Gave {enchant} {roman} book → &f{player}");
        d.put("admin-received-book", "&a✔ {enchant} {roman} book &7· apply in anvil");
        d.put("admin-reloaded", "&a✔ Reloaded.");
        d.put("state-on", "&aON");
        d.put("state-off", "&cOFF");
        d.put("book-name", "{color}{enchant} {roman} &7Book");
        d.put("book-multi-name", "&d&lEnchant Book &7· {count} enchants");
        d.put("book-multi-hint", "&e▶ Anvil with the item");
        d.put("lore-enchant", "{color}{enchant} {roman}");
        d.put("gui-filler-name", "&7");
        d.put("gui-header-name", "&d&l✦ {item} ✦");
        d.put("gui-preview-enchants-label", "&d&lNormal &7{count}/{max} &d&lUlt {ultimate}/1");
        d.put("gui-preview-enchant", "&7- {color}{enchant} {roman}");
        d.put("gui-preview-none", "&fNone yet");
        d.put("gui-preview-more", "&7+{count} more enchants");
        d.put("gui-tab-weapon-name", "{color}&lWeapon");
        d.put("gui-tab-tool-name", "{color}&lTool");
        d.put("gui-tab-armor-name", "{color}&lArmor");
        d.put("gui-tab-ultimate-name", "{color}&lUltimate");
        d.put("gui-tab-weapon-desc", "&7Sword · axe · trident · mace");
        d.put("gui-tab-tool-desc", "&7Pickaxe · shovel · axe · hoe");
        d.put("gui-tab-armor-desc", "&7Armor · boots");
        d.put("gui-tab-ultimate-desc", "&7One Ultimate per item");
        d.put("gui-tab-count", "&7For {item}: &f{count}");
        d.put("gui-tab-active", "&a✔ Active tab");
        d.put("gui-tab-click", "&e▶ View {category} enchants");
        d.put("gui-empty-name", "&c&lNo enchants here");
        d.put("gui-close-name", "&c✖ Close");
        d.put("gui-back-name", "&e\u2190 Back to Menu");
        d.put("gui-help-name", "&e&lHow enchants work");
        d.put("gui-enchant-name", "{color}&l{enchant} &f{roman}");
        d.put("gui-effect-current", "&7{effect}");
        d.put("gui-effect-next", "&7{effect}");
        d.put("gui-effect-lifesteal", "Healing: {value}% of damage (cap {extra})");
        d.put("gui-effect-critical", "Critical: {value}% chance, +{extra}% damage");
        d.put("gui-effect-first_strike", "First hit: +{value}% damage");
        d.put("gui-effect-giant_killer", "Giant Killer: +{value}% damage per 1% health lead (cap +{extra}%)");
        d.put("gui-effect-execute", "Execute: up to +{value}% damage as target health falls");
        d.put("gui-effect-thunderlord", "Lightning: +{value} damage every {extra} hits");
        d.put("gui-effect-venom", "Poison {extra} for {value} seconds");
        d.put("gui-effect-experience", "Experience: +{value}% gained");
        d.put("gui-effect-scavenger", "Coins: +{value} per kill");
        d.put("gui-effect-looting_plus", "Duplicate drop: {value}% chance");
        d.put("gui-effect-combo", "Combo: +{value}% damage per stack (max {extra} stacks)");
        d.put("gui-effect-soul_eater", "Soul charge: +{value}% health (cap {extra})");
        d.put("gui-effect-chimera", "Chimera: +{value}% damage per enchant (cap +{extra}%)");
        d.put("gui-effect-fatal_tempo", "Attack speed: +{value}% per stack (max {extra} stacks)");
        d.put("gui-effect-inferno", "Ignite: {value} seconds every {extra} hits");
        d.put("gui-effect-swarm", "Swarm: +{value}% damage per nearby mob (cap +{extra}%)");
        d.put("gui-effect-one_for_all", "Damage: +{value}% (solo only)");
        d.put("gui-effect-legion", "Legion: +{value}% damage per player and armor piece (cap +{extra}%)");
        d.put("gui-effect-last_stand", "Last Stand: -{value}% damage taken per piece at low health (cap {extra}%)");
        d.put("gui-effect-fortune_soul", "Duplicate drop: {value}% chance");
        d.put("gui-effect-replenish", "Crops replant from your seeds");
        d.put("gui-effect-growth", "Health: +{value} per armor piece");
        d.put("gui-effect-protection_plus", "Damage taken: -{value}% per armor piece (cap {extra}%)");
        d.put("gui-effect-feather_falling_plus", "Fall damage: -{value}% (cap {extra}%)");
        d.put("gui-effect-depth_strider_plus", "Swim speed: +{value}%");
        d.put("gui-effect-sugar_rush", "Speed {value} while sprinting");
        d.put("gui-effect-wisdom", "Experience: +{value}% per armor piece (cap +{extra}%)");
        d.put("gui-effect-thorns_plus", "Reflect: {value}% damage per armor piece (cap {extra}%)");
        d.put("gui-pips", "&5{pips} &7({current}/{max})");
        d.put("gui-cost-next", "&7Cost &6{coins} Coins &7· &b{xp} XP");
        d.put("gui-state-disabled", "&c✖ Locked - disabled by admin");
        d.put("gui-state-conflict", "&c✖ Conflicts: {other}");
        d.put("gui-status-full", "&c✖ Full ({count}/{max} + Ult)");
        d.put("gui-click-buy", "&e▶ Left: buy next tier");
        d.put("gui-click-remove", "&e▶ Right-click: remove");
        d.put("gui-rarity-footer", "{color}&l{rarity} &7• {category}");
        // Compact lore (max ~8 lines): combined one-line templates.
        d.put("gui-effect-both", "&7Next tier: &a{next}");
        d.put("gui-need-coins", " &c(need &6{coins} Coins&c)");
        d.put("gui-need-xp", " &c(need {xp} more XP)");
        d.put("gui-refund-suffix", "&7Refund ({percent}% of {paid} paid):");
        d.put("gui-refund-coins", "&a+{coins} Coins back");
        d.put("gui-refund-xp", "&a+{xp} XP points back");
        d.put("gui-click-both", "&e▶ Left: buy &7· &eRight: remove");
        d.put("gui-preview-purse", "&7Bal &6{coins} Coins &7· &b{levels} XP lvl");
        return d;
    }

    private static Map<String, List<String>> defaultLists() {
        Map<String, List<String>> d = new LinkedHashMap<String, List<String>>();
        d.put("gui-empty-lore", Arrays.asList(
                "&7No {category} enchants for this {item}.",
                "&e▶ Pick another tab above"));
        d.put("gui-close-lore-full", Arrays.asList(
                "&e▶ Click to close"));
        d.put("gui-back-lore", Arrays.asList(
                "&e▶ Click to go back"));
        d.put("gui-help-lore", Arrays.asList(
                "&eLeft-click: &7buy next tier",
                "&eRight/Shift-click: &7remove (part refund)",
                "&7Grindstone strips (no refund)",
                "&7Cost: &6Coins &7+ &bXP levels&7/tier",
                "&7Max &f{max} normal &7+ &d1 Ultimate",
                "&7Conflicts cannot share an item"));
        d.put("book-lore", Arrays.asList(
                "&7{effect}",
                "{color}&l{rarity} &7• {category}",
                "&e▶ Anvil with the item",
                "&dLotusEnchants"));
        return d;
    }
}
