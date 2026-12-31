package io.github.ik4w4.lotus.core.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.logging.Logger;

/**
 * Strict YAML parsing for live config/messages files.
 *
 * Bukkit's {@code YamlConfiguration.loadConfiguration(File)} swallows
 * parse errors and returns an EMPTY config. Code that then asks
 * "which bundled keys are missing?" sees every key missing and
 * appends the whole defaults block to a corrupt file, duplicating
 * it on every reload; code that reloads swaps in defaults and loses
 * the owner's settings. Every Lotus path that reads a live file to
 * merge, edit or reload it therefore parses strictly through here
 * first: a parse error is detected, the corrupt file is backed up
 * ({@link ConfigBackup}), nothing is appended or rewritten, and the
 * caller keeps its previous in-memory values.
 */
public final class YamlGuard {
    private YamlGuard() {}

    /**
     * Parse {@code file} strictly. An absent file parses as an empty
     * config (first install). Throws on any parse/IO error instead
     * of returning an empty config.
     */
    public static YamlConfiguration loadStrict(File file)
            throws IOException, InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        if (file == null || !file.isFile()) {
            return config;
        }
        String text = new String(Files.readAllBytes(file.toPath()),
                StandardCharsets.UTF_8);
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        config.loadFromString(text);
        return config;
    }

    /** Parse YAML text strictly (bundled defaults, tests). */
    public static YamlConfiguration loadStrict(String text)
            throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(text == null ? "" : text);
        return config;
    }

    /**
     * Null when {@code file} is absent or parses cleanly; otherwise
     * a one-line description of the parse error.
     */
    public static String parseError(File file) {
        try {
            loadStrict(file);
            return null;
        } catch (Exception e) {
            return describe(e);
        }
    }

    /**
     * When {@code file} exists but does not parse: log a SEVERE
     * naming the file and error, back the corrupt file up beside
     * itself (once per call; callers on a reload loop should expect
     * one backup per failed reload, never an overwrite), and return
     * the error. Returns null when the file is absent or clean, so
     * callers can {@code if (YamlGuard.backupIfCorrupt(...) != null)
     * keep previous / skip the write}.
     */
    public static String backupIfCorrupt(File file, Logger logger) {
        String error = parseError(file);
        if (error == null) {
            return null;
        }
        String backupNote = "";
        try {
            // One backup per distinct corrupt content: a reload loop
            // against the same broken file must not pile up copies.
            File backup = existingIdenticalBackup(file);
            if (backup == null) {
                backup = ConfigBackup.backupBeforeWrite(file, logger);
            }
            if (backup != null) {
                backupNote = " Corrupt file backed up to "
                        + backup.getName() + ".";
            }
        } catch (Exception e) {
            backupNote = " Could not back it up: " + e.getMessage() + ".";
        }
        if (logger != null) {
            logger.severe(file.getName() + " is not valid YAML ("
                    + error + "); leaving it untouched and keeping the"
                    + " previous values. Fix the file, then reload."
                    + backupNote);
        }
        return error;
    }

    /** An earlier .bak-* copy with identical bytes, or null. */
    private static File existingIdenticalBackup(File file)
            throws IOException {
        File parent = file.getAbsoluteFile().getParentFile();
        if (parent == null) return null;
        File[] siblings = parent.listFiles();
        if (siblings == null) return null;
        byte[] mine = Files.readAllBytes(file.toPath());
        for (File sibling : siblings) {
            if (sibling.isFile()
                    && sibling.getName().startsWith(
                            file.getName() + ".bak-")
                    && sibling.length() == mine.length
                    && java.util.Arrays.equals(mine,
                            Files.readAllBytes(sibling.toPath()))) {
                return sibling;
            }
        }
        return null;
    }

    /** First line of an exception message, for one-line logs. */
    public static String describe(Throwable e) {
        String message = e == null ? "unknown error" : e.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return e == null ? "unknown error"
                    : e.getClass().getSimpleName();
        }
        int newline = message.indexOf('\n');
        return (newline >= 0 ? message.substring(0, newline) : message)
                .trim();
    }
}
