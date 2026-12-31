package io.github.ik4w4.lotus.shop;

import io.github.ik4w4.lotus.core.util.AdventureText;
import io.github.ik4w4.lotus.core.util.Messages;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * messages.yml with {placeholder} substitution, '&' codes and &#RRGGBB hex.
 * Missing keys are appended to the file with their built-in defaults
 * (existing values and comments are never rewritten) and fall back to
 * those defaults in memory (warned once per key); a key that exists
 * nowhere shows a humanized form of the key, never an error string.
 * Every send also substitutes {prefix} from the prefix key.
 */
public final class ShopMessages {
    private final Logger logger;
    private YamlConfiguration config;
    private final Set<String> warned = new HashSet<String>();

    private static final Map<String, String> DEFAULTS = new LinkedHashMap<String, String>();
    static {
        DEFAULTS.put("prefix", "&d&lLotus &7» &r");
        DEFAULTS.put("xp-bottle-used", "&a✔ +{xp} XP &7· Level &b{level}");
        DEFAULTS.put("xp-bottle-none", "&c✖ Hold a Lotus XP bottle, then &e/lotus xp");
        DEFAULTS.put("bought", "&a✔ Bought &f{amount}x {item} &7· &6-{price} Coins");
        DEFAULTS.put("purse-clamped", "&c⚠ Purse full: &6{coins} Coins&c did not fit.");
        DEFAULTS.put("purse-full", "&c✖ Purse full. Spend Coins first.");
        DEFAULTS.put("not-enough", "&c✖ Need &6{price} Coins&c, have &6{balance}");
        DEFAULTS.put("no-space", "&c✖ No space for &f{amount}x {item}");
        DEFAULTS.put("buy-cancelled", "&c✖ Cancelled.");
        DEFAULTS.put("sold-all", "&a✔ Sold &f{count} items &7· &6+{total} Coins");
        DEFAULTS.put("nothing-to-sell", "&c✖ Nothing here can sell.");
        DEFAULTS.put("worth", "&f{amount}x {item} &7→ &6{price} Coins &7({detail})");
        DEFAULTS.put("not-sellable", "&c✖ &f{item} &ccannot sell: &f{reason} &7· sell value &6{base} Coins");
        DEFAULTS.put("hold-item", "&c✖ Hold an item first.");
        DEFAULTS.put("perk-bought", "&a✔ Perk &f{name} &aTier {tier}");
        DEFAULTS.put("leap-refund", "&a✔ Leap capped at Tier III: &6{amount} Coins &arefunded");
        DEFAULTS.put("perk-upgraded", "&a✔ Perk &f{name} &aTier {tier} &7· &6{price} Coins");
        DEFAULTS.put("perk-maxed", "&e{name} &7already Tier {tier} (max)");
        DEFAULTS.put("perk-toggled-on", "&a{name} &aTier {tier}: &fON");
        DEFAULTS.put("perk-toggled-off", "&c{name} &cTier {tier}: &fOFF");
        DEFAULTS.put("perk-disabled", "&c✖ {name} disabled. Tier kept.");
        DEFAULTS.put("perk-not-owned", "&c✖ Not owned: &f{name}");
        DEFAULTS.put("perk-second-wind", "&6&lSecond Wind! &a{health}% health &7· back in {minutes} minutes");
        DEFAULTS.put("perk-keeper", "&dKeeper: &akept {percent}% XP");
        DEFAULTS.put("sold-hand", "&a✔ Sold &f{amount}x {item} &7· &6+{price} Coins");
        DEFAULTS.put("sell-gui-sold", "&a✔ Sold &f{count} items &7· &6+{total} Coins");
        DEFAULTS.put("sell-empty", "&c✖ Put items that sell in first.");
        DEFAULTS.put("sell-unsellable", "&c↩ Came back unsold: &f{items}");
        DEFAULTS.put("sell-returned", "&a✔ Sell box returned.");
        DEFAULTS.put("sell-journal-returned", "&a✔ Sell box returned (restart).");
        DEFAULTS.put("sell-usage", "&e/lotus sell &7box · &e/lotus sell hand &7held stack");
        DEFAULTS.put("backpack-unlocked", "&a✔ Backpack: &f{slots} slots");
        DEFAULTS.put("backpack-max", "&eBackpack maxed: &f{slots} slots");
        DEFAULTS.put("backpack-no-price", "&c✖ Backpack upgrade unavailable.");
        DEFAULTS.put("mob-money", "&6+{coins} Coins");
        DEFAULTS.put("player-only", "&cPlayer-only command.");
        DEFAULTS.put("feature-disabled", "&cDisabled.");
        DEFAULTS.put("world-blocked", "&cDisabled in this world.");
        DEFAULTS.put("no-permission", "&cNo permission.");
        DEFAULTS.put("reloaded", "&a✔ Reloaded.");
        DEFAULTS.put("alias-disabled", "&cUse &e/lotus {command}&c.");
        DEFAULTS.put("admin-usage", "&e/lotus shop admin reset <player> [perks|backpack|all] | reload");
        DEFAULTS.put("admin-unknown-player", "&cUnknown player: &f{player}");
        DEFAULTS.put("admin-reset-done", "&a✔ Reset &f{what} &afor &f{player}");
    }

    public ShopMessages(File file, Logger logger) {
        this.logger = logger;
        reload(file);
    }

    public synchronized void reload(File file) {
        Map<String, Object> defaults = new LinkedHashMap<String, Object>();
        defaults.putAll(DEFAULTS);
        Messages.appendMissingKeys(file, defaults, logger);
        config = YamlConfiguration.loadConfiguration(file);
        warned.clear();
    }

    private String raw(String key) {
        String value = config == null ? null : config.getString(key);
        if (value == null) {
            value = DEFAULTS.get(key);
            if (logger != null && warned.add(key)) {
                logger.warning("messages.yml missing key '" + key
                        + "', using " + (value == null
                        ? "\"" + Messages.humanize(key) + "\"" : "built-in default")
                        + ".");
            }
            if (value == null) value = Messages.humanize(key);
        }
        return value;
    }

    public String prefix() {
        String p = config == null ? null : config.getString("prefix");
        return p == null ? DEFAULTS.get("prefix") : p;
    }

    public String get(String key, String... replacements) {
        String text = ShopText.apply(raw(key), replacements);
        text = text.replace("{prefix}", prefix());
        return ShopText.color(text);
    }

    public List<String> getList(String key, String... replacements) {
        List<String> lines = config == null ? null : config.getStringList(key);
        List<String> out = new ArrayList<String>();
        if (lines == null || lines.isEmpty()) {
            out.add(get(key, replacements));
            return out;
        }
        for (String line : lines) {
            String text = ShopText.apply(line, replacements);
            text = text.replace("{prefix}", prefix());
            out.add(ShopText.color(text));
        }
        return out;
    }

    public void send(CommandSender sender, String key, String... replacements) {
        if (sender == null) return;
        for (String line : getList(key, replacements)) AdventureText.send(sender, line);
    }
}
