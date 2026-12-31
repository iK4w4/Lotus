package io.github.ik4w4.lotus.chance;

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
 * Chat-only derivations (see derive): gamble {net} from
 * payout-amount, {net-color}/{session-net-color}/{today-net-color}
 * green/red/grey by sign, and {reward} without parenthetical
 * duplicate values. Session totals stay in stats/GUI/reality
 * check; bulk crate chat never shows them.
 */
public final class ChanceMessages {
    private final Logger logger;
    private YamlConfiguration config;
    private final Set<String> warned = new HashSet<String>();

    private static final Map<String, String> DEFAULTS = new LinkedHashMap<String, String>();
    static {
        DEFAULTS.put("prefix", "&d&lLotus &7» &r");
        DEFAULTS.put("storage-unavailable", "&cBusy - nothing taken. Try again.");
        DEFAULTS.put("not-enough", "&c✖ Need &6{price} Coins&c, have &6{balance}");
        DEFAULTS.put("crate-won", "&d&lCrate &a✔ &f{reward} &7· net {net-color}{net} Coins");
        DEFAULTS.put("crate-cancelled", "&c✖ Cancelled. Key kept.");
        DEFAULTS.put("crate-pending-broken", "&c✖ Crate reward stuck. Tell an admin - it is kept safe.");
        DEFAULTS.put("crate-pending-none", "&eNo pending crate items.");
        DEFAULTS.put("crate-pending-coins", "&c✖ Purse full: &6{price} Coins&c pending. Spend, then &e/lotus crate");
        DEFAULTS.put("player-only", "&cPlayer-only command.");
        DEFAULTS.put("feature-disabled", "&cDisabled.");
        DEFAULTS.put("world-blocked", "&cDisabled in this world.");
        DEFAULTS.put("no-permission", "&cNo permission.");
        DEFAULTS.put("reloaded", "&a✔ Reloaded.");
        DEFAULTS.put("already-opening", "&eCrate already opening.");
        DEFAULTS.put("crate-empty", "&c✖ Crate empty. Tell an admin.");
        DEFAULTS.put("crate-key-unplaceable", "&c✖ Keys cannot be placed. &eRight-click &cto open.");
        DEFAULTS.put("alias-disabled", "&cUse &e/lotus {command}&c.");
        DEFAULTS.put("admin-usage", "&e/lotus chance admin key give <player> [amount] [common|rare|epic|legendary|mythic|divine] | gamble <coinflip|dice|slots|roulette|jackpot> <on|off> | jackpot set <amount> | crate reset <player> | reset <player> [crate|gamble|all] | reload");
        DEFAULTS.put("admin-unknown-player", "&cUnknown player: &f{player}");
        DEFAULTS.put("admin-bad-amount", "&cBad amount: &f{amount} &7(max {max})");
        DEFAULTS.put("admin-key-done", "&a✔ Gave &f{amount}x &d{item} &a→ &f{player}");
        DEFAULTS.put("admin-key-received", "&a✔ +{amount}x &d{item} &7· &e/lotus crate");
        DEFAULTS.put("admin-reset-done", "&a✔ Reset &f{what} &afor &f{player}");
        DEFAULTS.put("crate-no-tier-key", "&c✖ Need &d{item}&c. Exchange in &e/lotus crate");
        DEFAULTS.put("crate-pity", "&d&lPity &a✔ rare+ guaranteed");
        DEFAULTS.put("crate-key-upgraded", "&a✔ Upgraded → &f{item}");
        DEFAULTS.put("crate-key-downgraded", "&a✔ Downgraded → &f{amount}x {item}");
        DEFAULTS.put("crate-key-exchange-short", "&c✖ Need &f{amount}x {item} &7(have {keys})");
        DEFAULTS.put("gamble-won", "&a&l{game} ✔ &7bet {amount} → {payout} · net {net-color}{net} Coins");
        DEFAULTS.put("gamble-refunded", "&6&l{game} ↩ &7bet {amount} → {payout} refunded · net {net-color}{net} Coins");
        DEFAULTS.put("gamble-lost", "&c&l{game} ✖ &7bet {amount} → {payout} · net {net-color}{net} Coins");
        DEFAULTS.put("gamble-pending", "&f{game} settled &7bet {amount} → {payout} · net {net-color}{net} Coins");
        DEFAULTS.put("gamble-game-disabled", "&c✖ {game} disabled.");
        DEFAULTS.put("gamble-bad-bet", "&c✖ Bet &6{min}&c-&6{max} Coins&c, step &6{step}");
        DEFAULTS.put("gamble-cooldown", "&e{game} cooldown: &f{seconds}s");
        DEFAULTS.put("gamble-daily-wager-limit", "&c✖ Daily wager limit: &6{amount}&c/&6{limit} Coins");
        DEFAULTS.put("gamble-daily-limit", "&c✖ Daily loss limit: &6{amount}&c/&6{limit} Coins");
        DEFAULTS.put("gamble-payout-pending", "&c✖ Purse full: &6{payout} Coins&c pending. Spend + relog.");
        DEFAULTS.put("gamble-max-balance", "&c✖ Payout over max balance. Bet less.");
        DEFAULTS.put("gamble-unavailable", "&c✖ Unavailable. No Coins taken.");
        DEFAULTS.put("admin-gamble-done", "&a✔ {game}: {state}");
        DEFAULTS.put("admin-jackpot-done", "&a✔ Jackpot pool: &6{amount} Coins");
        DEFAULTS.put("crate-key-bought", "&a✔ Bought &f{amount}x {item} &7· &6{price} Coins");
        DEFAULTS.put("crate-bulk-header", "&6&l★ CRATE x{amount} &f{tier}");
        DEFAULTS.put("crate-bulk-line", "&f{rewards}");
        DEFAULTS.put("crate-bulk-total", "&fTotal &6+{coins} Coins &7· {keys} keys left · net {net-color}{net}");
        DEFAULTS.put("crate-result", "&d&lCrate &f{reward} &7· net {net-color}{net} Coins");
        DEFAULTS.put("reality-check", "&e⚠ Reality &7{plays} plays · session {session-net-color}{session-net} · today {today-net-color}{today-net} Coins");
        DEFAULTS.put("limit-warning", "&e⚠ Daily {kind} limit &f{percent}% &7· &6{amount}&7/&6{limit} Coins");
    }

    public ChanceMessages(File file, Logger logger) {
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
        String text = ChanceText.apply(raw(key),
                derive(key, replacements));
        text = text.replace("{prefix}", prefix());
        return ChanceText.color(text);
    }

    public List<String> getList(String key, String... replacements) {
        replacements = derive(key, replacements);
        List<String> lines = config == null ? null : config.getStringList(key);
        List<String> out = new ArrayList<String>();
        if (lines == null || lines.isEmpty()) {
            out.add(get(key, replacements));
            return out;
        }
        for (String line : lines) {
            String text = ChanceText.apply(line, replacements);
            text = text.replace("{prefix}", prefix());
            out.add(ChanceText.color(text));
        }
        return out;
    }

    // ---------- chat derivations ----------

    private static final java.util.regex.Pattern DUPLICATE_SUFFIX =
            java.util.regex.Pattern.compile(
                    "\\s*\\(duplicate converted to ([0-9,]+) Coins\\)$");
    private static final java.util.regex.Pattern SCALED_SUFFIX =
            java.util.regex.Pattern.compile(
                    "\\s*\\(\\+([0-9,]+) Coins\\)$");
    private static final java.util.regex.Pattern FIRST_NUMBER =
            java.util.regex.Pattern.compile("[0-9][0-9,]*");

    /**
     * Reward name for chat, without parenthetical duplicate
     * values: a scaled coin part replaces the base figure in the
     * name ("1,820 Coins + Diamond (+3,640 Coins)" reads
     * "3,640 Coins + Diamond", the amount actually paid), and a
     * duplicate conversion reads as an arrow, not a parenthesis
     * ("... + Emerald \u2192 +190 Coins"). Other names pass
     * through unchanged; GUI lore keeps the full display name.
     */
    static String rewardText(String display) {
        String text = display == null ? "" : display.trim();
        String duplicate = null;
        java.util.regex.Matcher dup = DUPLICATE_SUFFIX.matcher(text);
        if (dup.find()) {
            duplicate = dup.group(1);
            text = text.substring(0, dup.start()).trim();
        }
        java.util.regex.Matcher scaled = SCALED_SUFFIX.matcher(text);
        if (scaled.find()) {
            String head = text.substring(0, scaled.start()).trim();
            String coins = scaled.group(1);
            java.util.regex.Matcher number = FIRST_NUMBER.matcher(head);
            text = number.find()
                    ? head.substring(0, number.start()) + coins
                            + head.substring(number.end())
                    : head + " + " + coins + " Coins";
        }
        if (duplicate != null) {
            text = text + " \u2192 +" + duplicate + " Coins";
        }
        return text;
    }

    private static String valueOf(List<String> pairs, String key) {
        for (int i = 0; i + 1 < pairs.size(); i += 2) {
            if (key.equals(pairs.get(i))) return pairs.get(i + 1);
        }
        return null;
    }

    /** Parse a formatted signed amount ("+1,250"/"-375"), or null. */
    private static Long parseAmount(String text) {
        if (text == null) return null;
        String clean = text.replaceAll("[&\u00a7][0-9a-fk-orA-FK-OR]", "")
                .replace(",", "").trim();
        try {
            return Long.valueOf(clean);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String netColor(long net) {
        return net > 0 ? "&a" : net < 0 ? "&c" : "&7";
    }

    /**
     * Fill chat placeholders the send sites do not supply:
     * {reward} cleaned by rewardText, gamble {net} =
     * payout - amount, and a *-color (green/red/grey) for every
     * signed net value present. Explicitly supplied values win.
     */
    static String[] derive(String key, String... replacements) {
        List<String> pairs = new ArrayList<String>();
        if (replacements != null) {
            for (String s : replacements) pairs.add(s);
        }
        for (int i = 0; i + 1 < pairs.size(); i += 2) {
            if ("reward".equals(pairs.get(i))) {
                pairs.set(i + 1, rewardText(pairs.get(i + 1)));
            }
        }
        if (key != null && key.startsWith("gamble-")
                && valueOf(pairs, "net") == null) {
            Long amount = parseAmount(valueOf(pairs, "amount"));
            Long payout = parseAmount(valueOf(pairs, "payout"));
            if (amount != null && payout != null) {
                pairs.add("net");
                pairs.add(ChanceCrateMath.formatSigned(
                        payout.longValue() - amount.longValue()));
            }
        }
        String[] nets = {"net", "session-net", "today-net",
                "crate-net", "gamble-net"};
        for (String base : nets) {
            Long value = parseAmount(valueOf(pairs, base));
            if (value != null
                    && valueOf(pairs, base + "-color") == null) {
                pairs.add(base + "-color");
                pairs.add(netColor(value.longValue()));
            }
        }
        return pairs.toArray(new String[0]);
    }

    public void send(CommandSender sender, String key, String... replacements) {
        if (sender == null) return;
        for (String line : getList(key, replacements)) AdventureText.send(sender, line);
    }
}
