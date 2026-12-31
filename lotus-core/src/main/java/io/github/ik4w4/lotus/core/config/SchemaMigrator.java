package io.github.ik4w4.lotus.core.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Config schema versioning for every Lotus module config.yml.
 * Each file carries a top-level {@code config-version: N}. On enable
 * LotusCore (which loads before every module, they all depend on it)
 * migrates sibling config files on disk before those modules read
 * them: missing version = version 0 (pre-schema), steps apply in
 * order, comments and owner edits survive because edits go through
 * the line-based {@link ConfigEditor}.
 *
 * Adding a future step: bump CURRENT_VERSION, add one entry to
 * STEPS (renames old.path -> new.path, defaults path -> raw YAML
 * inserted only when absent). Never remove a step.
 * Pure text in/out: unit-tested without a server.
 */
public final class SchemaMigrator {
    private SchemaMigrator() {}

    public static final int CURRENT_VERSION = 1;
    public static final String VERSION_KEY = "config-version";

    static final class Step {
        final Map<String, String> renames = new LinkedHashMap<String, String>();
        final Map<String, String> defaults = new LinkedHashMap<String, String>();
    }

    private static final Map<Integer, Step> STEPS =
            new LinkedHashMap<Integer, Step>();

    static {
        // 0 -> 1: schema introduced. No key moved; stamping the
        // version is the migration, so old files are provably read.
        STEPS.put(Integer.valueOf(1), new Step());
    }

    /** Version stamped in the file; 0 when absent/unparseable. */
    public static int versionOf(List<String> lines) {
        String raw = ConfigEditor.get(lines, VERSION_KEY);
        if (raw == null) return 0;
        try {
            return Math.max(0, Integer.parseInt(raw.trim()
                    .replace("\"", "").replace("'", "")));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /**
     * Migrate lines in place to CURRENT_VERSION. Returns the version
     * the file started at; equal to CURRENT_VERSION means no change
     * was needed. A file from a NEWER Lotus (version > current) is
     * left untouched - downgrading must never eat new keys.
     */
    public static int migrate(List<String> lines) {
        int from = versionOf(lines);
        if (from >= CURRENT_VERSION) return from;
        for (int v = from + 1; v <= CURRENT_VERSION; v++) {
            Step step = STEPS.get(Integer.valueOf(v));
            if (step != null) apply(lines, step);
        }
        ConfigEditor.set(lines, VERSION_KEY,
                Integer.toString(CURRENT_VERSION));
        return from;
    }

    private static void apply(List<String> lines, Step step) {
        for (Map.Entry<String, String> rename : step.renames.entrySet()) {
            String value = ConfigEditor.get(lines, rename.getKey());
            if (value != null
                    && ConfigEditor.get(lines, rename.getValue()) == null) {
                ConfigEditor.set(lines, rename.getValue(), value);
            }
        }
        for (Map.Entry<String, String> def : step.defaults.entrySet()) {
            if (ConfigEditor.get(lines, def.getKey()) == null
                    && !ConfigEditor.isSection(lines, def.getKey())) {
                ConfigEditor.set(lines, def.getKey(), def.getValue());
            }
        }
    }

    /** Test hook: steps registered for versions 1..CURRENT_VERSION. */
    static List<Integer> stepVersions() {
        return new ArrayList<Integer>(STEPS.keySet());
    }
}
