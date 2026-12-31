package io.github.ik4w4.lotus.core.api;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * One-command server profiles for non-technical owners:
 * /lotus preset casual|skyblock|hardcore|minimal|custom
 *
 * A profile is only a bundle of existing knobs - a difficulty preset
 * plus features.* toggles in each installed module's config.yml.
 * Applying one never touches player data, prices or XP tables, and
 * every value stays editable afterwards (that edit makes the server
 * "custom" in spirit; re-applying a profile resets the toggles).
 * Modules that are not installed are skipped, so Core+Skills alone
 * still gets a working casual/skyblock/... switch. Pure data, no
 * Bukkit types, unit-tested.
 */
public final class ServerProfile {

    public final String id;
    public final String displayName;
    public final String description;
    /** Difficulty preset name, or null = leave difficulty alone. */
    public final String difficulty;
    /** plugin name -> (feature -> on). Unmodifiable. */
    public final Map<String, Map<String, Boolean>> features;

    private ServerProfile(String id, String displayName, String description,
                          String difficulty,
                          Map<String, Map<String, Boolean>> features) {
        this.id = id;
        this.displayName = displayName;
        this.description = description;
        this.difficulty = difficulty;
        Map<String, Map<String, Boolean>> copy =
                new LinkedHashMap<String, Map<String, Boolean>>();
        for (Map.Entry<String, Map<String, Boolean>> e : features.entrySet()) {
            copy.put(e.getKey(), Collections.unmodifiableMap(
                    new LinkedHashMap<String, Boolean>(e.getValue())));
        }
        this.features = Collections.unmodifiableMap(copy);
    }

    private static Map<String, Boolean> f(Object... kv) {
        Map<String, Boolean> map = new LinkedHashMap<String, Boolean>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            map.put((String) kv[i], (Boolean) kv[i + 1]);
        }
        return map;
    }

    private static Map<String, Map<String, Boolean>> all(
            Map<String, Boolean> core, Map<String, Boolean> skills,
            Map<String, Boolean> shop, Map<String, Boolean> world,
            Map<String, Boolean> enchants, Map<String, Boolean> chance,
            Map<String, Boolean> pets) {
        Map<String, Map<String, Boolean>> map =
                new LinkedHashMap<String, Map<String, Boolean>>();
        map.put("LotusCore", core);
        map.put("LotusSkills", skills);
        map.put("LotusShop", shop);
        map.put("LotusWorld", world);
        map.put("LotusEnchants", enchants);
        map.put("LotusChance", chance);
        map.put("LotusPets", pets);
        return map;
    }

    private static final Boolean T = Boolean.TRUE;
    private static final Boolean F = Boolean.FALSE;

    /** Relaxed friends server: fast progress, no gambling pressure. */
    public static final ServerProfile CASUAL = new ServerProfile(
            "casual", "Casual",
            "Fast progress. Friendly. No gambling.",
            "super-easy",
            all(f("menu", T, "balance", T, "pay", T, "level", T),
                f("quests", T, "jobs", T, "telekinesis", T, "magnet", T,
                  "streak", T, "xpfb", T, "gui", T),
                f("shop", T, "sellall", T, "mobmoney", T, "perks", T,
                  "backpack", T),
                f("lobby", T, "npc", T, "claim", T, "rtp", T, "homes", T,
                  "back", T, "tpa", T, "chat", T, "tab", T, "sidebar", T,
                  "daily", T, "rules", T, "commands", T,
                  "starter-kit", T, "welcome", T, "death-messages", T,
                  "boss", T),
                f("gui", T, "effects", T, "anvil", T, "grindstone", T,
                  "books", T, "list", T),
                f("crate", T, "gamble", F),
                f("pets", T)));

    /** Full SkyBlock-style grind, every system on. */
    public static final ServerProfile SKYBLOCK = new ServerProfile(
            "skyblock", "SkyBlock",
            "Every system on. Long-term goals.",
            "super-easy",
            all(f("menu", T, "balance", T, "pay", T, "level", T),
                f("quests", T, "jobs", T, "telekinesis", T, "magnet", T,
                  "streak", T, "xpfb", T, "gui", T),
                f("shop", T, "sellall", T, "mobmoney", T, "perks", T,
                  "backpack", T),
                f("lobby", T, "npc", T, "claim", T, "rtp", T, "homes", T,
                  "back", T, "tpa", T, "chat", T, "tab", T, "sidebar", T,
                  "daily", T, "rules", T, "commands", T,
                  "starter-kit", T, "welcome", T, "death-messages", T,
                  "boss", T),
                f("gui", T, "effects", T, "anvil", T, "grindstone", T,
                  "books", T, "list", T),
                f("crate", T, "gamble", T),
                f("pets", T)));

    /** Slow rewards, high prices, no hand-holding. */
    public static final ServerProfile HARDCORE = new ServerProfile(
            "hardcore", "Hardcore",
            "Slow rewards. High prices. No daily rewards.",
            "hard",
            all(f("menu", T, "balance", T, "pay", T, "level", T),
                f("quests", T, "jobs", T, "telekinesis", T, "magnet", T,
                  "streak", F, "xpfb", T, "gui", T),
                f("shop", T, "sellall", T, "mobmoney", T, "perks", T,
                  "backpack", T),
                f("lobby", T, "npc", T, "claim", T, "rtp", T, "homes", T,
                  "back", F, "tpa", F, "chat", T, "tab", T, "sidebar", T,
                  "daily", F, "rules", T, "commands", T,
                  "starter-kit", F, "welcome", T, "death-messages", T,
                  "boss", T),
                f("gui", T, "effects", T, "anvil", T, "grindstone", T,
                  "books", T, "list", T),
                f("crate", T, "gamble", T),
                f("pets", T)));

    /** Economy + Level only; every extra system off. */
    public static final ServerProfile MINIMAL = new ServerProfile(
            "minimal", "Minimal",
            "Coins and Level only. Lightest server.",
            "normal",
            all(f("menu", T, "balance", T, "pay", T, "level", T),
                f("quests", F, "jobs", F, "telekinesis", F, "magnet", F,
                  "streak", F, "xpfb", F, "gui", F),
                f("shop", F, "sellall", F, "mobmoney", F, "perks", F,
                  "backpack", F),
                f("lobby", F, "npc", F, "claim", F, "rtp", F, "homes", F,
                  "back", F, "tpa", F, "chat", F, "tab", F, "sidebar", F,
                  "daily", F, "rules", F, "commands", F,
                  "starter-kit", F, "welcome", F, "death-messages", F,
                  "boss", F),
                f("gui", F, "effects", F, "anvil", F, "grindstone", F,
                  "books", F, "list", F),
                f("crate", F, "gamble", F),
                f("pets", F)));

    /** Hand-tuned: applying changes nothing except the label. */
    public static final ServerProfile CUSTOM = new ServerProfile(
            "custom", "Custom",
            "Your own settings, untouched.",
            null,
            Collections.<String, Map<String, Boolean>>emptyMap());

    public static final ServerProfile[] ALL =
            {CASUAL, SKYBLOCK, HARDCORE, MINIMAL, CUSTOM};

    /** Profile by id (case-insensitive, '_'/' ' = '-'), or null. */
    public static ServerProfile byId(String id) {
        if (id == null) return null;
        String key = id.trim().toLowerCase(Locale.ROOT)
                .replace('_', '-').replace(' ', '-');
        for (ServerProfile profile : ALL) {
            if (profile.id.equals(key)) return profile;
        }
        return null;
    }

    /** Description wrapped for GUI lore (<=32 visible chars/line). */
    public java.util.List<String> descriptionLines() {
        java.util.List<String> lines = new java.util.ArrayList<String>();
        StringBuilder line = new StringBuilder();
        for (String word : description.split(" ")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > 32) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    /** Total feature toggles this profile writes across all modules. */
    public int toggleCount() {
        int count = 0;
        for (Map<String, Boolean> module : features.values()) {
            count += module.size();
        }
        return count;
    }
}
