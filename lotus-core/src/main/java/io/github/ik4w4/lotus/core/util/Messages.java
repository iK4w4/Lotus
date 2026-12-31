package io.github.ik4w4.lotus.core.util;

import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * messages.yml with {placeholder} substitution (Text.fill) and '&amp;'
 * plus &amp;#RRGGBB colours (Text.color). The jar's bundled messages.yml
 * is registered as defaults, so keys added in an update work even when
 * the server's copy is old, and missing bundled keys are appended to
 * the server's file (existing values and comments are never rewritten).
 * An optional "prefix" key is prepended to single-line messages sent
 * with send().
 *
 * A key that exists nowhere never reaches players as an error string:
 * get() falls back to a humanized form of the key ("gui-level-name"
 * becomes "Level"), getList() to an empty list, and each such key is
 * warned about once in the console.
 *
 * Bukkit note: getString(key) consults the registered defaults, but
 * getString(key, fallback) does NOT - it returns the fallback whenever
 * the user's file lacks the key, even if the bundled defaults have it.
 * That is why every lookup here uses the one-argument form plus a
 * null check.
 */
public final class Messages {

    private final Logger logger;
    private final Set<String> warned =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private volatile FileConfiguration config;

    public Messages(File file, InputStream defaultsStream, Logger logger) {
        this.logger = logger != null ? logger : Logger.getLogger("Lotus");
        reload(file, defaultsStream);
    }

    public Messages(File file, InputStream defaultsStream) {
        this(file, defaultsStream, null);
    }

    public Messages(File file) {
        this(file, null, null);
    }

    public boolean reload(File file) {
        return reload(file, null);
    }

    /**
     * Reload from {@code file}. defaultsStream is consumed; pass a
     * fresh stream on every reload. Returns false when the file is
     * corrupt YAML: it is backed up, left untouched (no missing-key
     * append - appending defaults to a file Bukkit parses as empty
     * would duplicate the whole block every reload), and the
     * previous messages stay live. On a first load with a corrupt
     * file the bundled defaults serve instead.
     */
    public boolean reload(File file, InputStream defaultsStream) {
        YamlConfiguration defaults = null;
        if (defaultsStream != null) {
            try {
                defaults = io.github.ik4w4.lotus.core.config.YamlGuard
                        .loadStrict(readAll(defaultsStream));
            } catch (Exception e) {
                logger.warning("Could not read bundled messages.yml defaults: "
                        + io.github.ik4w4.lotus.core.config.YamlGuard
                                .describe(e));
            }
        }
        if (file != null && file.isFile()
                && io.github.ik4w4.lotus.core.config.YamlGuard
                        .backupIfCorrupt(file, logger) != null) {
            if (config == null) {
                YamlConfiguration fallback = new YamlConfiguration();
                if (defaults != null) {
                    fallback.setDefaults(defaults);
                }
                config = fallback;
            }
            return false;
        }
        if (defaults != null && file != null) {
            appendMissingKeys(file, leafValues(defaults), logger);
        }
        try {
            FileConfiguration loaded = io.github.ik4w4.lotus.core.config
                    .YamlGuard.loadStrict(file);
            if (defaults != null) {
                loaded.setDefaults(defaults);
            }
            warned.clear();
            config = loaded;
            return true;
        } catch (Exception e) {
            // Raced corruption / unreadable file: keep previous.
            logger.severe("Could not reload " + file.getName() + " ("
                    + io.github.ik4w4.lotus.core.config.YamlGuard
                            .describe(e)
                    + "); keeping the previous messages.");
            if (config == null) {
                YamlConfiguration fallback = new YamlConfiguration();
                if (defaults != null) {
                    fallback.setDefaults(defaults);
                }
                config = fallback;
            }
            return false;
        }
    }

    private static String readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out =
                new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) >= 0) {
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    public String get(String key, Object... replacements) {
        String raw = config.getString(key);
        if (raw == null) {
            warnOnce(key);
            raw = humanize(key);
        }
        return Text.color(Text.fill(raw, replacements));
    }

    public List<String> getList(String key, Object... replacements) {
        List<String> raw = new ArrayList<String>(config.getStringList(key));
        if (raw.isEmpty() && config.get(key) == null) {
            warnOnce(key);
            return raw;
        }
        for (int i = 0; i < raw.size(); i++) {
            raw.set(i, Text.color(Text.fill(raw.get(i), replacements)));
        }
        return raw;
    }

    public void send(CommandSender sender, String key, Object... replacements) {
        if (config.isList(key)) {
            for (String line : getList(key, replacements)) {
                AdventureText.send(sender, line);
            }
            return;
        }
        String prefix = config.getString("prefix");
        String line = get(key, replacements);
        AdventureText.send(sender, prefix == null || prefix.isEmpty()
                ? line : Text.color(prefix) + line);
    }

    private void warnOnce(String key) {
        if (warned.add(key)) {
            logger.warning("messages.yml has no key '" + key
                    + "' (not in the file, not in the bundled defaults);"
                    + " showing \"" + humanize(key) + "\" instead.");
        }
    }

    /**
     * Player-safe fallback text for a key that exists nowhere:
     * "gui-level-name" -&gt; "Level", "gui-level-header-name" -&gt;
     * "Level Header", "claim.cant-afford" -&gt; "Cant Afford",
     * "player-only" -&gt; "Player Only".
     */
    public static String humanize(String key) {
        if (key == null) {
            return "Message";
        }
        String last = key.substring(key.lastIndexOf('.') + 1);
        String[] parts = last.split("-");
        List<String> words = new ArrayList<String>();
        for (int i = 0; i < parts.length; i++) {
            String part = parts[i].trim();
            if (part.isEmpty()) {
                continue;
            }
            if (i == 0 && part.equals("gui")) {
                continue;
            }
            if (i == parts.length - 1 && words.size() >= 1
                    && (part.equals("name") || part.equals("lore")
                    || part.equals("line"))) {
                continue;
            }
            words.add(Character.toUpperCase(part.charAt(0)) + part.substring(1));
        }
        if (words.isEmpty()) {
            return "Message";
        }
        StringBuilder out = new StringBuilder();
        for (String word : words) {
            if (out.length() > 0) {
                out.append(' ');
            }
            out.append(word);
        }
        return out.toString();
    }

    /**
     * Append bundled config.yml keys an older live file lacks (whole
     * new top-level sections only; existing file never rewritten).
     * Missing sub-keys of an existing section still apply from each
     * module loader's in-memory defaults. Call after saveDefaultConfig
     * only when the file already existed. Returns keys appended.
     */
    public static int mergeConfigDefaults(File configFile,
                                          InputStream bundled,
                                          Logger logger) {
        if (configFile == null || bundled == null) return 0;
        try {
            YamlConfiguration defaults = io.github.ik4w4.lotus.core
                    .config.YamlGuard.loadStrict(readAll(bundled));
            return appendMissingKeys(configFile, leafValues(defaults),
                    logger);
        } catch (Exception e) {
            if (logger != null) {
                logger.warning("Could not merge new config.yml keys: " + e
                        + " (bundled defaults still apply in memory)");
            }
            return 0;
        }
    }

    /** Leaf (non-section) keys of a defaults config, in file order. */
    static Map<String, Object> leafValues(YamlConfiguration defaults) {
        Map<String, Object> leaves = new LinkedHashMap<String, Object>();
        for (String key : defaults.getKeys(true)) {
            if (!defaults.isConfigurationSection(key)) {
                leaves.put(key, defaults.get(key));
            }
        }
        return leaves;
    }

    /**
     * Append bundled keys that the user's file lacks, with their default
     * values, at the end of the file. The existing file is never
     * rewritten, so edits and comments survive (a YamlConfiguration
     * save() would strip every comment). Returns how many keys were
     * appended.
     *
     * Nested keys (admin.usage) are only appended when their whole
     * top-level section is missing: appending a second "admin:" block
     * under an existing one would make SnakeYAML keep only the last
     * block and silently drop the user's other admin.* values on the
     * next load. A missing sub-key of an existing section is still
     * served from the in-memory defaults; it is just not written back.
     */
    public static int appendMissingKeys(File file, Map<String, Object> defaults,
                                        Logger logger) {
        if (file == null || defaults == null || defaults.isEmpty()) {
            return 0;
        }
        try {
            // Strict parse first: loadConfiguration() would return an
            // empty config for a corrupt file, every bundled key
            // would look missing, and the defaults block would be
            // appended again on every reload. Corrupt = back it up,
            // append nothing.
            if (file.isFile() && io.github.ik4w4.lotus.core.config
                    .YamlGuard.backupIfCorrupt(file, logger) != null) {
                return 0;
            }
            YamlConfiguration user = io.github.ik4w4.lotus.core.config
                    .YamlGuard.loadStrict(file);
            Map<String, Object> missing = new LinkedHashMap<String, Object>();
            for (Map.Entry<String, Object> entry : defaults.entrySet()) {
                String key = entry.getKey();
                if (user.get(key) != null) {
                    continue;
                }
                int dot = key.indexOf('.');
                if (dot > 0 && user.get(key.substring(0, dot)) != null) {
                    continue;
                }
                missing.put(key, entry.getValue());
            }
            if (missing.isEmpty()) {
                return 0;
            }
            // Backup + atomic rename: appending missing keys is a
            // migration write. If the backup cannot be made this
            // throws, the append is skipped, and bundled defaults
            // still apply in memory. The existing text is carried
            // over byte-for-byte (comments and edits survive); only
            // the new block is added at the end.
            String existingText = file.isFile()
                    ? new String(Files.readAllBytes(file.toPath()),
                            StandardCharsets.UTF_8)
                    : "";
            StringBuilder block = new StringBuilder(existingText);
            if (!existingText.isEmpty()) {
                if (!existingText.endsWith("\n")) {
                    block.append('\n');
                }
                block.append('\n');
            }
            block.append("# Added by a Lotus update: keys that were missing"
                    + " from this file, with their default values.\n");
            appendYaml(block, missing, 0);
            io.github.ik4w4.lotus.core.config.ConfigBackup
                    .writeTextAtomically(file, block.toString(), logger);
            if (logger != null) {
                logger.info(file.getName() + ": added " + missing.size()
                        + " missing key(s) with default values: "
                        + missing.keySet());
            }
            return missing.size();
        } catch (Exception e) {
            if (logger != null) {
                logger.warning("Could not add missing keys to "
                        + file.getName() + ": " + e
                        + " (bundled defaults still apply in memory)");
            }
            return 0;
        }
    }

    /** Emit flat/nested "key: value" YAML for the given leaf map. */
    private static void appendYaml(StringBuilder out, Map<String, Object> leaves,
                                   int indent) {
        Map<String, Map<String, Object>> sections =
                new LinkedHashMap<String, Map<String, Object>>();
        for (Map.Entry<String, Object> entry : leaves.entrySet()) {
            String key = entry.getKey();
            int dot = key.indexOf('.');
            if (dot < 0) {
                appendEntry(out, indent, key, entry.getValue());
            } else {
                String head = key.substring(0, dot);
                Map<String, Object> sub = sections.get(head);
                if (sub == null) {
                    sub = new LinkedHashMap<String, Object>();
                    sections.put(head, sub);
                }
                sub.put(key.substring(dot + 1), entry.getValue());
            }
        }
        for (Map.Entry<String, Map<String, Object>> section : sections.entrySet()) {
            pad(out, indent).append(section.getKey()).append(":\n");
            appendYaml(out, section.getValue(), indent + 2);
        }
    }

    private static void appendEntry(StringBuilder out, int indent, String key,
                                    Object value) {
        if (value instanceof List) {
            pad(out, indent).append(key).append(":\n");
            for (Object item : (List<?>) value) {
                pad(out, indent + 2).append("- ")
                        .append(quote(String.valueOf(item))).append('\n');
            }
        } else if (value instanceof Number || value instanceof Boolean) {
            pad(out, indent).append(key).append(": ").append(value).append('\n');
        } else {
            pad(out, indent).append(key).append(": ")
                    .append(quote(value == null ? "" : String.valueOf(value)))
                    .append('\n');
        }
    }

    private static StringBuilder pad(StringBuilder out, int indent) {
        for (int i = 0; i < indent; i++) {
            out.append(' ');
        }
        return out;
    }

    /** YAML double-quoted scalar; unicode (stars, arrows) stays raw UTF-8. */
    static String quote(String value) {
        StringBuilder out = new StringBuilder(value.length() + 2);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"': out.append("\\\""); break;
                case '\\': out.append("\\\\"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\t': out.append("\\t"); break;
                default:
                    if (c < 0x20 || c == 0x7f) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
            }
        }
        return out.append('"').toString();
    }
}
