package io.github.ik4w4.lotus.shop;

import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.logging.Logger;

/**
 * Validated snapshot of config.yml (everything except the catalog lists in
 * ShopCatalog). Reload builds a fresh snapshot and swaps it in, so readers
 * never see half-parsed values. Every bad value warns with its key and the
 * default/clamp used; loading never throws on config content.
 */
public final class ShopConfig {
    public static final String[] FEATURES = {"shop", "sellall", "mobmoney",
            "perks", "backpack"};

    public static final class SoundSpec {
        public Sound sound; public float volume; public float pitch;
        SoundSpec(Sound sound, float volume, float pitch) {
            this.sound = sound; this.volume = volume; this.pitch = pitch;
        }
    }

    private final Logger logger;
    private final FileConfiguration c;

    /** commands.short-aliases: short /shop etc beside /lotus shop. */
    public boolean shortAliases = true;

    // features + world blacklists
    public final Map<String, Boolean> features = new HashMap<String, Boolean>();
    public final Map<String, List<String>> worldBlacklists =
            new HashMap<String, List<String>>();

    // gui
    public final Map<String, String> titles = new HashMap<String, String>();
    public Material fillerBorder = Material.BLACK_STAINED_GLASS_PANE;
    public Material fillerChecker = Material.GRAY_STAINED_GLASS_PANE;
    public Material fillerCorner = Material.PURPLE_STAINED_GLASS_PANE;
    public Material fillerLocked = Material.GRAY_STAINED_GLASS_PANE;
    public String fillerName = " ";
    public final Map<String, SoundSpec> sounds = new HashMap<String, SoundSpec>();
    public long clickCooldownMs = 300L;
    public List<String> categoryLore = def("&7{count} items", "&e▶ Click to browse");
    public List<String> quantityLore = def("&7Total: &6{price} Coins", "&e▶ Click to buy");
    public String backName = "&e← Back to {destination}";
    public List<String> backLore = def("&e▶ Click to go back");
    public String purseName = "&6&lPurse";
    public List<String> purseLore = def("&7Balance: &6{coins} Coins", "&7Discount: &a{discount}% &7off prices");
    public List<String> lockedLore = def("&7Unlock &f{slots} slots &7below");
    public String lockedName = "&c✖ Locked";
    public String unlockName = "&a&lUnlock {slots} slots";
    public List<String> unlockLore = def("&7Price: &6{price} Coins",
            "&e▶ Click to unlock");

    // shop
    public List<Integer> quantities = ShopValidate.defaultQuantities();
    public double auditMarketPercent = 35.0;
    public double auditDiscountPercent = 20.0;

    // sell (everything obtainable is sellable; see SellPricing)
    public boolean sellSkipNamed = true;
    /** Enchanted gear sells with a bonus; true restores the old block. */
    public boolean sellSkipEnchanted = false;
    public boolean sellFallbackEnabled = true;
    public double sellFallbackMultiplier = 1.0;
    /** Category fallback overrides, coins (sell.fallback.values.<cat>). */
    public final Map<String, Double> sellFallbackValues =
            new HashMap<String, Double>();
    public boolean sellDurabilityEnabled = true;
    public double sellDurabilityMinFraction = 0.10;
    public double sellEnchantBonusPercent = 5.0;
    public double sellEnchantBonusMaxPercent = 100.0;
    /** sellall skips tools/armor unless enabled (GUI/hand always sell). */
    public boolean sellAllIncludeGear = false;
    /** Perk potion amplifier cap (2 = level III). Admin-raisable. */
    public int perkMaxAmplifier = PerkMath.MAX_AMPLIFIER;

    // mob money
    public boolean mobEnabled = true;
    public long mobCap = 7000L;
    public long mobWindowMinutes = 20L;
    public boolean mobSpawnerBlacklist = true;
    public final Map<String, Long> mobPrices = new HashMap<String, Long>();

    // perks / backpack
    public double vampireHeal = 2.0;
    public int perkEffectSeconds = 90;
    /** Second Wind recharge minutes per tier I/II/III/IV/V. */
    public long[] secondWindCooldownMinutes =
            new long[]{30L, 20L, 10L, 7L, 5L};
    /** Total non-fall Lotus damage reduction cap % (hard max 75). */
    public double damageReductionCapPercent = 75.0;
    // sell GUI
    public String sellConfirmName = "&a&lConfirm Sell";
    public String sellInfoName = "&6&lSell Box";
    public int backpackStartSlots = 9;
    public final TreeMap<Integer, Long> backpackUnlocks =
            new TreeMap<Integer, Long>();

    public ShopConfig(FileConfiguration config, Logger logger) {
        this.c = config;
        this.logger = logger;
        load();
    }

    public boolean feature(String name) {
        Boolean v = features.get(name);
        return v == null || v.booleanValue();
    }

    public boolean worldBlocked(String feature, String world) {
        return ShopValidate.worldBlocked(worldBlacklists.get(feature), world);
    }

    public String title(String key, String fallback) {
        String v = titles.get(key);
        return v == null ? fallback : v;
    }

    public SoundSpec sound(String key) {
        SoundSpec s = sounds.get(key);
        return s == null ? sounds.get("click") : s;
    }

    // ---------- loading ----------
    private void load() {
        shortAliases = bool("commands.short-aliases", true);
        for (String f : FEATURES) {
            features.put(f, Boolean.valueOf(bool("features." + f, true)));
            List<String> worlds = ShopValidate.sanitizeWorlds(
                    c.getList("world-blacklists." + f));
            worldBlacklists.put(f, worlds);
        }

        titles.put("shop", str("gui.titles.shop",
                str("shop.title", "&d&l✦ LOTUS SHOP ✦")));
        titles.put("category", str("gui.titles.category", "{category}"));
        titles.put("quantity", str("gui.titles.quantity", "&5&lBuy {item}"));
        titles.put("perks", str("gui.titles.perks", "&d&l✦ PERKS ✦"));
        titles.put("perks-category", str("gui.titles.perks-category",
                c.contains("gui.titles.perks")
                        ? titles.get("perks") + " &7{category}"
                        : "&d&l✦ PERKS ✦ &7{category}"));
        titles.put("sell", str("gui.titles.sell", "&d&l✦ SELL ✦"));
        titles.put("backpack", str("gui.titles.backpack",
                "&d&l✦ BACKPACK ✦ &7{slots} slots"));

        fillerBorder = material("gui.filler.border", fillerBorder);
        fillerChecker = material("gui.filler.checker", fillerChecker);
        fillerCorner = material("gui.filler.corner", fillerCorner);
        fillerLocked = material("gui.filler.locked", fillerLocked);
        fillerName = str("gui.filler.name", fillerName);
        clickCooldownMs = clampLongKey("gui.click-cooldown-ms", 300L, 0L, 5000L);
        categoryLore = strList("gui.category-lore", categoryLore);
        quantityLore = strList("gui.quantity-lore", quantityLore);
        backName = str("gui.back.name", backName);
        backLore = strList("gui.back.lore", backLore);
        purseName = str("gui.purse.name", purseName);
        purseLore = strList("gui.purse.lore", purseLore);
        lockedName = str("gui.locked.name", lockedName);
        lockedLore = strList("gui.locked.lore", lockedLore);
        unlockName = str("gui.unlock.name", unlockName);
        unlockLore = strList("gui.unlock.lore", unlockLore);

        soundSpec("click", "UI_BUTTON_CLICK", 0.6f, 1.2f);
        soundSpec("buy", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.4f);
        soundSpec("sell", "ENTITY_EXPERIENCE_ORB_PICKUP", 0.7f, 1.2f);
        soundSpec("perk", "ENTITY_PLAYER_LEVELUP", 0.7f, 1.4f);
        soundSpec("error", "ENTITY_VILLAGER_NO", 0.7f, 1.0f);

        List<Integer> q = ShopValidate.sanitizeQuantities(
                c.getList("shop.quantities"), 7); // inner row is 7 wide
        if (q.isEmpty()) {
            if (c.contains("shop.quantities")) {
                warn("shop.quantities", c.get("shop.quantities"),
                        "default " + quantities);
            }
        } else {
            quantities = q;
        }
        auditMarketPercent = clampDoubleKey("shop.audit.market-boost-percent",
                35.0, 0.0, 500.0);
        auditDiscountPercent = clampDoubleKey("shop.audit.max-discount-percent",
                20.0, 0.0, 90.0);

        sellSkipNamed = bool("sell.skip-named-items", true);
        sellSkipEnchanted = bool("sell.skip-enchanted-items", false);
        sellFallbackEnabled = bool("sell.fallback.enabled", true);
        sellFallbackMultiplier = clampDoubleKey(
                "sell.fallback.multiplier", 1.0, 0.0, 10.0);
        ConfigurationSection fb = c.getConfigurationSection(
                "sell.fallback.values");
        if (fb != null) {
            for (String key : fb.getKeys(false)) {
                double v = fb.getDouble(key, -1.0);
                if (v < 0.0 || v > 1000000.0) {
                    warn("sell.fallback.values." + key, Double.valueOf(v),
                            "skipped (must be 0..1000000 coins)");
                    continue;
                }
                sellFallbackValues.put(key.trim().toLowerCase(),
                        Double.valueOf(v));
            }
        }
        sellDurabilityEnabled = bool("sell.durability.enabled", true);
        sellDurabilityMinFraction = clampDoubleKey(
                "sell.durability.min-fraction", 0.10, 0.0, 1.0);
        sellEnchantBonusPercent = clampDoubleKey(
                "sell.enchant-bonus.percent-per-level", 5.0, 0.0, 100.0);
        sellEnchantBonusMaxPercent = clampDoubleKey(
                "sell.enchant-bonus.max-percent", 100.0, 0.0, 1000.0);
        sellAllIncludeGear = bool("sell.sellall-include-gear", false);
        // Hard cap: config may lower the amplifier cap, never
        // raise it past level V (PerkMath.MAX_AMPLIFIER).
        perkMaxAmplifier = (int) clampLongKey(
                "perks.effect-caps.max-amplifier",
                PerkMath.MAX_AMPLIFIER, 0L, PerkMath.MAX_AMPLIFIER);

        mobEnabled = bool("mob-money.enabled", true);
        mobCap = clampLongKey("mob-money.cap-coins", 7000L, 0L, ShopValidate.MAX_PRICE);
        mobWindowMinutes = clampLongKey("mob-money.window-minutes", 20L, 1L, 10080L);
        mobSpawnerBlacklist = bool("mob-money.spawner-blacklist", true);
        ConfigurationSection mob = c.getConfigurationSection("mob-money.prices");
        if (mob != null) {
            for (String key : mob.getKeys(false)) {
                String type = key.trim().toUpperCase();
                long price = mob.getLong(key, 0L);
                if (!entityExists(type)) {
                    warn("mob-money.prices." + key, key,
                            "skipped (unknown entity on this server version)");
                    continue;
                }
                if (!ShopValidate.validPrice(price) || price == 0) {
                    warn("mob-money.prices." + key, Long.valueOf(price),
                            "skipped (price must be > 0)");
                    continue;
                }
                mobPrices.put(type, Long.valueOf(price));
            }
        }

        vampireHeal = clampDoubleKey("perks.vampire-heal", 2.0, 0.0, 100.0);
        damageReductionCapPercent = clampDoubleKey(
                "perks.damage-reduction-cap-percent", 75.0, 0.0,
                PerkMath.MAX_DAMAGE_REDUCTION_PERCENT);
        perkEffectSeconds = (int) clampLongKey("perks.effect-duration-seconds",
                90L, 5L, 3600L);
        java.util.List<?> cooldowns =
                c.getList("perks.second-wind-cooldown-minutes");
        if (cooldowns != null && !cooldowns.isEmpty()) {
            long[] parsed = new long[PerkMath.MAX_TIER];
            for (int i = 0; i < PerkMath.MAX_TIER; i++) {
                Object v = i < cooldowns.size() ? cooldowns.get(i)
                        : cooldowns.get(cooldowns.size() - 1);
                long minutes = v instanceof Number
                        ? ((Number) v).longValue()
                        : ShopValidate.parseLong(String.valueOf(v), -1L);
                if (minutes < 0 || minutes > 10080L) {
                    warn("perks.second-wind-cooldown-minutes[" + i + "]",
                            v, "default " + secondWindCooldownMinutes[i]);
                    minutes = secondWindCooldownMinutes[i];
                }
                parsed[i] = minutes;
            }
            secondWindCooldownMinutes = parsed;
        }
        sellConfirmName = str("gui.sell.confirm-name", sellConfirmName);
        sellInfoName = str("gui.sell.info-name", sellInfoName);

        long start = clampLongKey("backpack.start-slots", 9L, 9L, 36L);
        backpackStartSlots = ShopValidate.snapBackpackSlots((int) start);
        if (backpackStartSlots != start) {
            warn("backpack.start-slots", Long.valueOf(start),
                    "snapped to " + backpackStartSlots);
        }
        ConfigurationSection unlocks = c.getConfigurationSection("backpack.unlocks");
        if (unlocks != null) {
            for (String key : unlocks.getKeys(false)) {
                int slots = ShopValidate.parseInt(key, -1);
                long price = unlocks.getLong(key, -1L);
                if (!ShopValidate.validBackpackTier(slots)
                        || slots <= backpackStartSlots) {
                    warn("backpack.unlocks." + key, key,
                            "skipped (slots must be 18/27/36 above start)");
                    continue;
                }
                if (!ShopValidate.validPrice(price)) {
                    warn("backpack.unlocks." + key, Long.valueOf(price),
                            "skipped (price must be >= 0); tier not unlockable");
                    continue;
                }
                backpackUnlocks.put(Integer.valueOf(slots), Long.valueOf(price));
            }
        }
    }

    // ---------- typed getters with WARN key + default ----------
    public void warn(String key, Object value, String fallback) {
        if (logger != null) {
            logger.warning("config " + key + " = " + value
                    + " is invalid, using " + fallback + ".");
        }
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
        if (v == null || v.isEmpty()) {
            warn(key, c.get(key), "default lore");
            return fallback;
        }
        return v;
    }

    private long clampLongKey(String key, long fallback, long min, long max) {
        if (!c.contains(key)) return fallback;
        if (!c.isLong(key) && !c.isInt(key) && !c.isDouble(key)) {
            warn(key, c.get(key), "default " + fallback);
            return fallback;
        }
        long v = c.getLong(key, fallback);
        long clamped = ShopValidate.clampLong(v, min, max);
        if (clamped != v) warn(key, Long.valueOf(v), "clamped to " + clamped);
        return clamped;
    }

    private double clampDoubleKey(String key, double fallback, double min, double max) {
        if (!c.contains(key)) return fallback;
        if (!c.isDouble(key) && !c.isInt(key) && !c.isLong(key)) {
            warn(key, c.get(key), "default " + fallback);
            return fallback;
        }
        double v = c.getDouble(key, fallback);
        double clamped = ShopValidate.clampDouble(v, min, max);
        if (clamped != v) warn(key, Double.valueOf(v), "clamped to " + clamped);
        return clamped;
    }

    private Material material(String key, Material fallback) {
        if (!c.contains(key)) return fallback;
        String name = c.getString(key);
        Material m = ShopCatalog.material(name);
        if (m == null || m == Material.AIR) {
            warn(key, name, "default " + fallback.name());
            return fallback;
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
