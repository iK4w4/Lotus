package io.github.ik4w4.lotus.skills;

import java.util.Locale;

/**
 * Pure placeholder key parsing for placeholderValue(UUID, String).
 * Core's PlaceholderAPI expansion delegates here, so accept the bare key
 * ("skill_mining"), prefixed forms ("lotus_skill_mining",
 * "skills_skill_mining") and %-wrapped forms. Returns {kind, skillKey}
 * or null for unknown keys (PlaceholderAPI convention: null = not ours).
 *
 * Kinds: level, xp, xp_into, xp_needed, progress (per skill, raw),
 * plus xp_formatted / xp_into_formatted / xp_needed_formatted
 * (comma-grouped display forms);
 * total, streak, job, magnet_radius, telekinesis, magnet, xpfb, max.
 */
public final class PlaceholderKeys {
    private static final String[] SKILLS = {
            "mining", "farming", "combat", "foraging", "fishing", "enchanting", "building"};

    private PlaceholderKeys() { }

    public static String[] parse(String raw) {
        if (raw == null) return null;
        String key = raw.trim().toLowerCase(Locale.ROOT);
        if (key.startsWith("%")) key = key.substring(1);
        if (key.endsWith("%")) key = key.substring(0, key.length() - 1);
        if (key.startsWith("lotus_")) key = key.substring(6);
        if (key.startsWith("skills_")) key = key.substring(7);
        if (key.isEmpty()) return null;

        if (key.equals("total_skill") || key.equals("total_level") || key.equals("total")) {
            return new String[]{"total", null};
        }
        if (key.equals("streak")) return new String[]{"streak", null};
        if (key.equals("job")) return new String[]{"job", null};
        if (key.equals("magnet_radius")) return new String[]{"magnet_radius", null};
        if (key.equals("telekinesis")) return new String[]{"telekinesis", null};
        if (key.equals("magnet")) return new String[]{"magnet", null};
        if (key.equals("xpfb")) return new String[]{"xpfb", null};
        if (key.equals("skill_max") || key.equals("max_level")) return new String[]{"max", null};

        if (key.startsWith("skill_")) {
            String rest = key.substring(6);
            for (String skill : SKILLS) {
                if (rest.equals(skill)) return new String[]{"level", skill};
                if (rest.equals(skill + "_level")) return new String[]{"level", skill};
                if (rest.equals(skill + "_xp")) return new String[]{"xp", skill};
                if (rest.equals(skill + "_xp_into")) return new String[]{"xp_into", skill};
                if (rest.equals(skill + "_xp_needed")) return new String[]{"xp_needed", skill};
                if (rest.equals(skill + "_progress")) return new String[]{"progress", skill};
                if (rest.equals(skill + "_xp_formatted")) return new String[]{"xp_formatted", skill};
                if (rest.equals(skill + "_xp_into_formatted")) return new String[]{"xp_into_formatted", skill};
                if (rest.equals(skill + "_xp_needed_formatted")) return new String[]{"xp_needed_formatted", skill};
            }
        }
        return null;
    }
}
