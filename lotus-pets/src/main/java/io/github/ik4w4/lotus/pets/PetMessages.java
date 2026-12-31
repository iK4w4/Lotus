package io.github.ik4w4.lotus.pets;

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
public final class PetMessages {
    private final Logger logger;
    private YamlConfiguration config;
    private final Set<String> warned = new HashSet<String>();

    private static final Map<String, String> DEFAULTS = new LinkedHashMap<String, String>();
    static {
        DEFAULTS.put("prefix", "&d&lLotus &7» &r");
        DEFAULTS.put("storage-unavailable", "&cBusy - nothing taken. Try again.");
        DEFAULTS.put("not-enough", "&c✖ Need &6{price} Coins&c, have &6{balance}");
        DEFAULTS.put("pet-bought", "&a✔ {name} &7· &c-{price} Coins &7· Bal &6{balance}");
        DEFAULTS.put("pet-called", "&a✔ {name} &acalled");
        DEFAULTS.put("pet-dismissed", "&e✔ {name} &edismissed");
        DEFAULTS.put("pet-none", "&eNo pet out.");
        DEFAULTS.put("pet-died", "&c✖ {name} &cdown &7· respawn &f{seconds}s");
        DEFAULTS.put("pet-cooldown", "&e{name} &erecovering &7· &f{seconds}s");
        DEFAULTS.put("pet-unavailable", "&c✖ Pet unavailable here.");
        DEFAULTS.put("pet-unknown", "&c✖ Unknown pet: &f{pet}");
        DEFAULTS.put("pet-not-owned", "&c✖ {name} &cnot owned &7· &6{price} Coins &7in &e/lotus pets");
        DEFAULTS.put("usage", "&e/lotus pets [call <pet>|buy <pet>|dismiss|noise|particles]");
        DEFAULTS.put("player-only", "&cPlayer-only command.");
        DEFAULTS.put("feature-disabled", "&cDisabled.");
        DEFAULTS.put("world-blocked", "&cDisabled in this world.");
        DEFAULTS.put("no-permission", "&cNo permission.");
        DEFAULTS.put("reloaded", "&a✔ Reloaded.");
        DEFAULTS.put("alias-disabled", "&cUse &e/lotus {command}&c.");
        DEFAULTS.put("admin-usage", "&e/lotus pets admin reset <player> | reload");
        DEFAULTS.put("admin-unknown-player", "&cUnknown player: &f{player}");
        DEFAULTS.put("admin-reset-done", "&a✔ Reset &f{what} &afor &f{player}");
        DEFAULTS.put("pet-noise-on", "&a✔ Noise &aON &7· Particles {particles}");
        DEFAULTS.put("pet-noise-off", "&a✔ Noise &cOFF &7· Particles {particles}");
        DEFAULTS.put("pet-particles-on", "&a✔ Noise {noise} &7· Particles &aON");
        DEFAULTS.put("pet-particles-off", "&a✔ Noise {noise} &7· Particles &cOFF");
    }

    public PetMessages(File file, Logger logger) {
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
        String text = PetText.apply(raw(key), replacements);
        text = text.replace("{prefix}", prefix());
        return PetText.color(text);
    }

    public List<String> getList(String key, String... replacements) {
        List<String> lines = config == null ? null : config.getStringList(key);
        List<String> out = new ArrayList<String>();
        if (lines == null || lines.isEmpty()) {
            out.add(get(key, replacements));
            return out;
        }
        for (String line : lines) {
            String text = PetText.apply(line, replacements);
            text = text.replace("{prefix}", prefix());
            out.add(PetText.color(text));
        }
        return out;
    }

    public void send(CommandSender sender, String key, String... replacements) {
        if (sender == null) return;
        for (String line : getList(key, replacements)) AdventureText.send(sender, line);
    }
}
