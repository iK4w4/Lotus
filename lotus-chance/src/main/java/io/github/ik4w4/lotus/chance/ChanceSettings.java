package io.github.ik4w4.lotus.chance;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;

/** Validated config snapshot for LotusChance (crate/gamble GUI). */
public final class ChanceSettings {
    public static final String[] FEATURES = {"crate", "gamble"};

    public static final class SoundSpec {
        public Sound sound; public float volume; public float pitch;
        SoundSpec(Sound sound, float volume, float pitch) {
            this.sound = sound; this.volume = volume; this.pitch = pitch;
        }
    }

    private final Logger logger;
    private final FileConfiguration c;
    public boolean shortAliases = true;
    public final Map<String, Boolean> features = new HashMap<String, Boolean>();
    public final Map<String, List<String>> worldBlacklists =
            new HashMap<String, List<String>>();
    public final Map<String, String> titles = new HashMap<String, String>();
    public Material fillerBorder = Material.BLACK_STAINED_GLASS_PANE;
    public Material fillerChecker = Material.GRAY_STAINED_GLASS_PANE;
    public Material fillerCorner = Material.PURPLE_STAINED_GLASS_PANE;
    public String fillerName = " ";
    public final Map<String, SoundSpec> sounds = new HashMap<String, SoundSpec>();
    public long clickCooldownMs = 300L;
    public String backName = "&e\u2190 Back to {destination}";
    public List<String> backLore = def("&e▶ Click to go back");
    public String purseName = "&6&lPurse";
    public List<String> purseLore = def(
            "&7Balance: &6{coins} Coins", "&7Discount: &a{discount}%");
    public String crateIconName = "&d&lOpen Crate";

    public int crateAnimSteps = 10;
    public long crateAnimPeriodTicks = 4L;
    public Material crateKeyMaterial = Material.TRIPWIRE_HOOK;
    public String crateKeyName = "&f&lCommon Crate Key";
    public List<String> crateKeyLore = def(
            "&7Opens the Common Crate.",
            "&e▶ Right-click: open crates");
    public boolean crateAutoReopen = false;
    public long crateAutoReopenDelayTicks = 60L;
    public Material crateCenterMaterial = Material.ENDER_CHEST;
    public String crateCenterName = "&d&l✦ LOTUS CRATE ✦";
    public List<String> crateLootLore = def(
            "&7Chance: &f{chance}% &7({one-in})",
            "&7Coins: &6{coins}",
            "&7Value: &6{value} Coins");
    public Material crateOpenMaterial = Material.EMERALD;
    public Material crateOpenDisabledMaterial =
            Material.RED_STAINED_GLASS_PANE;
    public String crateOpenName = "&a&lOpen Crate";
    public List<String> crateOpenLore = def(
            "&7Cost: &d1 Key",
            "&7Keys left after: &d{keys-after}");
    public String crateOpenAgainName = "&a&lOpen Again";
    public String crateNoKeysName = "&c&lNo Crate Keys";
    public List<String> crateNoKeysLore = def(
            "&c✖ No Crate Keys",
            "&7Earn from skill levels",
            "&7and boss rewards");
    public String crateWonLoreLine = "&a✔ YOU WON";
    public List<String> crateWonLore = def(
            "&a✔ YOU WON",
            "&7Chance: &f{chance}% &7({one-in})",
            "&7Value: &6{value} Coins",
            "&7Key price: &6{key-price} Coins",
            "&7Net: &a{net} Coins");
    /** Plain result (value <= key price): no win language, ever. */
    public String cratePlainLoreLine = "&7Result";
    public List<String> cratePlainLore = def(
            "&7Result",
            "&7Chance: &f{chance}% &7({one-in})",
            "&7Value: &6{value} Coins",
            "&7Key price: &6{key-price} Coins",
            "&7Net: &c{net} Coins");
    public String crateRollingLine = "&7Rolling...";
    public String crateCloseName = "&c\u2716 Close";
    public List<String> crateCloseLore = def("&e▶ Click to close");

    public ChanceSettings(FileConfiguration config, Logger logger) {
        this.c = config; this.logger = logger; load();
    }
    public boolean feature(String name) {
        Boolean v = features.get(name);
        return v == null || v.booleanValue();
    }
    public boolean worldBlocked(String feature, String world) {
        return ChanceValidate.worldBlocked(worldBlacklists.get(feature), world);
    }
    public String title(String key, String fallback) {
        String v = titles.get(key);
        return v == null ? fallback : v;
    }
    public SoundSpec sound(String key) {
        SoundSpec s = sounds.get(key);
        return s == null ? sounds.get("click") : s;
    }
    private void load() {
        shortAliases = bool("commands.short-aliases", true);
        for (String f : FEATURES) {
            features.put(f, Boolean.valueOf(bool("features." + f, true)));
            worldBlacklists.put(f, ChanceValidate.sanitizeWorlds(
                    c.getList("world-blacklists." + f)));
        }
        titles.put("crate", str("gui.titles.crate",
                str("crate.title", "&d&l✦ LOTUS CRATE ✦")));
        titles.put("crate-anim", str("gui.titles.crate-anim", titles.get("crate")));
        titles.put("crate-result", str("gui.titles.crate-result", titles.get("crate")));
        titles.put("gamble", str("gui.titles.gamble", "&c&l✦ GAMBLE ✦"));
        fillerBorder = material("gui.filler.border", fillerBorder);
        fillerChecker = material("gui.filler.checker", fillerChecker);
        fillerCorner = material("gui.filler.corner", fillerCorner);
        fillerName = str("gui.filler.name", fillerName);
        clickCooldownMs = clampLongKey("gui.click-cooldown-ms", 300L, 0L, 5000L);
        backName = str("gui.back.name", backName);
        backLore = strList("gui.back.lore", backLore);
        purseName = str("gui.purse.name", purseName);
        purseLore = strList("gui.purse.lore", purseLore);
        crateIconName = str("gui.crate-icon.name", crateIconName);
        soundSpec("click", "UI_BUTTON_CLICK", 0.6f, 1.2f);
        soundSpec("buy", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.4f);
        soundSpec("crate-spin", "UI_BUTTON_CLICK", 0.6f, 1.0f);
        soundSpec("crate-win", "ENTITY_PLAYER_LEVELUP", 0.8f, 1.2f);
        // Plain (non-profit) result: neutral click, no celebration.
        soundSpec("crate-plain", "UI_BUTTON_CLICK", 0.6f, 0.9f);
        soundSpec("gamble-win", "ENTITY_PLAYER_LEVELUP", 0.8f, 1.2f);
        soundSpec("gamble-lose", "ENTITY_VILLAGER_NO", 0.7f, 1.0f);
        soundSpec("error", "ENTITY_VILLAGER_NO", 0.7f, 1.0f);

        crateAnimSteps = (int) clampLongKey("crate.animation.steps", 10L, 1L, 200L);
        crateAnimPeriodTicks = clampLongKey("crate.animation.period-ticks", 4L, 1L, 100L);
        crateKeyMaterial = material("crate.key.material", crateKeyMaterial);
        crateKeyName = str("crate.key.name", crateKeyName);
        crateKeyLore = strList("crate.key.lore", crateKeyLore);
        crateAutoReopen = bool("crate.auto-reopen", crateAutoReopen);
        crateAutoReopenDelayTicks = clampLongKey(
                "crate.auto-reopen-delay-ticks", 60L, 20L, 1200L);
        crateCenterMaterial = material("gui.crate.center-material", crateCenterMaterial);
        crateCenterName = str("gui.crate.center-name", crateCenterName);
        crateLootLore = strList("gui.crate.loot-lore", crateLootLore);
        crateOpenMaterial = material("gui.crate.open-material", crateOpenMaterial);
        crateOpenDisabledMaterial = material(
                "gui.crate.open-disabled-material", crateOpenDisabledMaterial);
        crateOpenName = str("gui.crate.open-name",
                c.contains("gui.crate-icon.name") ? crateIconName : crateOpenName);
        crateOpenLore = strList("gui.crate.open-lore", crateOpenLore);
        crateOpenAgainName = str("gui.crate.open-again-name", crateOpenAgainName);
        crateNoKeysName = str("gui.crate.no-keys-name", crateNoKeysName);
        crateNoKeysLore = strList("gui.crate.no-keys-lore", crateNoKeysLore);
        crateWonLoreLine = str("gui.crate.won-line", crateWonLoreLine);
        crateWonLore = strList("gui.crate.won-lore", crateWonLore);
        cratePlainLoreLine = str("gui.crate.plain-line", cratePlainLoreLine);
        cratePlainLore = strList("gui.crate.plain-lore", cratePlainLore);
        crateRollingLine = str("gui.crate.rolling-line", crateRollingLine);
        crateCloseName = str("gui.crate.close-name", crateCloseName);
        crateCloseLore = strList("gui.crate.close-lore", crateCloseLore);

    }
    public void warn(String key, Object value, String fallback) {
        if (logger != null) logger.warning("config " + key + " = " + value
                + " is invalid, using " + fallback + ".");
    }
    private boolean bool(String key, boolean fallback) {
        if (!c.contains(key)) return fallback;
        if (!c.isBoolean(key)) { warn(key, c.get(key), "default " + fallback); return fallback; }
        return c.getBoolean(key, fallback);
    }
    private String str(String key, String fallback) {
        if (!c.contains(key)) return fallback;
        String v = c.getString(key);
        if (v == null) { warn(key, c.get(key), "default \"" + fallback + "\""); return fallback; }
        return v;
    }
    private List<String> strList(String key, List<String> fallback) {
        if (!c.contains(key)) return fallback;
        List<String> v = c.getStringList(key);
        if (v == null || v.isEmpty()) { warn(key, c.get(key), "default lore"); return fallback; }
        return v;
    }
    private long clampLongKey(String key, long fallback, long min, long max) {
        if (!c.contains(key)) return fallback;
        if (!c.isLong(key) && !c.isInt(key) && !c.isDouble(key)) {
            warn(key, c.get(key), "default " + fallback); return fallback;
        }
        long v = c.getLong(key, fallback);
        long clamped = ChanceValidate.clampLong(v, min, max);
        if (clamped != v) warn(key, Long.valueOf(v), "clamped to " + clamped);
        return clamped;
    }
    private double clampDoubleKey(String key, double fallback, double min, double max) {
        if (!c.contains(key)) return fallback;
        if (!c.isDouble(key) && !c.isInt(key) && !c.isLong(key)) {
            warn(key, c.get(key), "default " + fallback); return fallback;
        }
        double v = c.getDouble(key, fallback);
        double clamped = ChanceValidate.clampDouble(v, min, max);
        if (clamped != v) warn(key, Double.valueOf(v), "clamped to " + clamped);
        return clamped;
    }
    private Material material(String key, Material fallback) {
        if (!c.contains(key)) return fallback;
        String name = c.getString(key);
        Material m = ChanceCatalog.material(name);
        if (m == null || m == Material.AIR) {
            warn(key, name, "default " + fallback.name()); return fallback;
        }
        return m;
    }
    private void soundSpec(String key, String defSound, float defVol, float defPitch) {
        String base = "gui.sounds." + key;
        Sound sound = null;
        String name = c.contains(base + ".sound") ? c.getString(base + ".sound")
                : c.getString(base);
        if (name == null) name = defSound;
        try { sound = Sound.valueOf(name.trim().toUpperCase()); }
        catch (Exception e) {
            warn(base, name, "default sound " + defSound);
            try { sound = Sound.valueOf(defSound); }
            catch (Exception ignored) { sound = Sound.UI_BUTTON_CLICK; }
        }
        float volume = (float) clampDoubleKey(base + ".volume", defVol, 0.0, 2.0);
        float pitch = (float) clampDoubleKey(base + ".pitch", defPitch, 0.5, 2.0);
        sounds.put(key, new SoundSpec(sound, volume, pitch));
    }
    static boolean entityExists(String name) {
        if (name == null) return false;
        try { EntityType.valueOf(name.trim().toUpperCase()); return true; }
        catch (IllegalArgumentException e) { return false; }
    }
    private static List<String> def(String... lines) {
        return new ArrayList<String>(Arrays.asList(lines));
    }
}
