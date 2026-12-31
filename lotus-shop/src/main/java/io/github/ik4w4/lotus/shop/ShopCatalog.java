package io.github.ik4w4.lotus.shop;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Parsed catalog lists from config.yml: shop categories/items, sell prices, perks. Materials/entities resolved by name; unknown on
 * this server version are skipped with a WARN (classic tier never sees
 * newer items), invalid prices/chances/ids are skipped or clamped with a
 * WARN naming the key and the fallback. Loading never throws on config.
 */
public final class ShopCatalog {
    public static final class Item {
        public Material material; public long price; public boolean multi;
        public String rarity = "COMMON"; public String desc = "";
        public String name = "";
        /** Custom XP bottle: XP points granted on use, 0 = plain item. */
        public long xp = 0;
        public List<String> lore = new ArrayList<String>();
        public String id() { return material.name(); }
    }
    public static final class Category {
        public String key; public String name; public Material icon;
        public List<String> lore = new ArrayList<String>();
        public final List<Item> items = new ArrayList<Item>();
    }
    public static final class Perk {
        public String id; public String name;
        /** Tier I price (legacy field; prices[0] is the same value). */
        public long price;
        public Material icon; public String effect; public int amplifier;
        public String desc = "";
        /** combat / movement / survival / economy (GUI category). */
        public String category = "survival";
        /** Admin toggle: false = unbuyable, effect off, owned kept. */
        public boolean enabled = true;
        /** Tier prices I..V; length 1..5 is the max tier. */
        public long[] prices = new long[0];
        /** Numeric effect magnitude per tier (heal, %, radius...). */
        public double[] values = new double[0];
        public int[] amplifiers = new int[0];
        /** Potion effect names (comma fallbacks) per tier. */
        public String[] effects = new String[0];
        /** Exact effect text per tier for GUI lore. */
        public String[] tierDesc = new String[0];
        /**
         * Prices of tiers removed by a rework (Leap IV/V), index
         * tier-1, captured from the old config at load so owners
         * refund exactly what those tiers cost. Empty otherwise.
         */
        public long[] removedTierPrices = new long[0];

        public int maxTier() {
            return Math.min(prices.length, PerkMath.MAX_TIER);
        }
        /** Price of tier (1-based), or -1 when that tier does not exist. */
        public long priceForTier(int tier) {
            return tier >= 1 && tier <= maxTier() ? prices[tier - 1] : -1L;
        }
        /** Price to upgrade from currentTier, or -1 at max. */
        public long nextPrice(int currentTier) {
            return PerkMath.nextPrice(prices, currentTier);
        }
        public long totalCost() { return PerkMath.totalCost(prices); }
        public double valueForTier(int tier) {
            if (tier < 1 || values.length == 0) return 0.0;
            double v = values[Math.min(tier, values.length) - 1];
            return PerkMath.capValue(id, v);
        }
        public int amplifierForTier(int tier) {
            if (tier < 1) return 0;
            int amp = amplifiers.length == 0
                    ? amplifier + tier - 1
                    : amplifiers[Math.min(tier, amplifiers.length) - 1];
            return PerkMath.capAmplifier(amp);
        }
        public String effectForTier(int tier) {
            if (tier < 1) return "";
            if (effects.length > 0) {
                return effects[Math.min(tier, effects.length) - 1];
            }
            return effect == null ? "" : effect;
        }
        public String tierDescForTier(int tier) {
            if (tier < 1) return "None";
            if (tierDesc.length > 0) {
                return tierDesc[Math.min(tier, tierDesc.length) - 1];
            }
            return desc;
        }
    }
    public final List<Category> categories = new ArrayList<Category>();
    public final Map<Material, Long> sellPrices = new LinkedHashMap<Material, Long>();
    public final Map<String, Long> buyPrices = new LinkedHashMap<String, Long>();
    public final List<Perk> perks = new ArrayList<Perk>();

    private final Logger logger;

    public ShopCatalog(FileConfiguration c) { this(c, null); }

    public ShopCatalog(FileConfiguration c, Logger logger) {
        this.logger = logger;
        loadCategories(c);
        loadSell(c);
        loadPerks(c);
        warnDuplicatePerkEffects();
    }

    /**
     * Unique-owner rule (docs/EFFECT-MATRIX.md): one perk per
     * potion effect. The default table satisfies it; a custom
     * config that duplicates an effect still loads (runtime
     * merges at the highest amplifier) but is warned by name so
     * the admin sees the duplicate instead of silent stacking.
     * Disabled perks do not count.
     */
    private void warnDuplicatePerkEffects() {
        if (logger == null) return;
        java.util.Map<String, String> owner =
                new java.util.HashMap<String, String>();
        for (Perk perk : perks) {
            if (!perk.enabled) continue;
            java.util.Set<String> mine =
                    new java.util.HashSet<String>();
            for (String tierEffects : perk.effects) {
                if (tierEffects == null) continue;
                for (String token : tierEffects.split(",")) {
                    String name = PerkMath.canonicalEffectName(
                            PerkMath.effectName(token));
                    if (!name.isEmpty()) mine.add(name);
                }
            }
            if (mine.isEmpty() && perk.effect != null
                    && !perk.effect.isEmpty()) {
                mine.add(PerkMath.canonicalEffectName(
                        PerkMath.effectName(perk.effect)));
            }
            for (String name : mine) {
                String first = owner.put(name, perk.id);
                if (first != null && !first.equals(perk.id)) {
                    logger.warning("LotusShop: perks '" + first
                            + "' and '" + perk.id + "' both grant "
                            + name + "; unique-owner rule broken by"
                            + " custom config (highest amplifier"
                            + " wins at runtime, never stacks).");
                }
            }
        }
    }

    /** Rarity whitelist; anything else warns and falls back. */
    String rarity(String raw, String key) {
        String r = rarityOrCommon(raw);
        if (r == null) {
            warn(key, raw, "COMMON (rarity must be COMMON, "
                    + "UNCOMMON, RARE, EPIC, LEGENDARY or MYTHIC)");
            return "COMMON";
        }
        return r;
    }

    /** Whitelisted rarity, COMMON when blank, null when invalid. */
    static String rarityOrCommon(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "COMMON";
        String r = raw.trim().toUpperCase(java.util.Locale.ROOT);
        if (r.equals("COMMON") || r.equals("UNCOMMON")
                || r.equals("RARE") || r.equals("EPIC")
                || r.equals("LEGENDARY") || r.equals("MYTHIC")) {
            return r;
        }
        return null;
    }

    private void warn(String key, Object value, String fallback) {
        if (logger != null) {
            logger.warning("config " + key + " = " + value
                    + " is invalid, using " + fallback + ".");
        }
    }

    private void loadCategories(FileConfiguration c) {
        ConfigurationSection cats = c.getConfigurationSection("shop.categories");
        if (cats == null) {
            warn("shop.categories", null, "empty shop (no categories)");
            return;
        }
        for (String key : cats.getKeys(false)) {
            String base = "shop.categories." + key;
            Category cat = new Category();
            cat.key = key;
            cat.name = cats.getString(key + ".name", key);
            String iconName = cats.getString(key + ".icon", "CHEST");
            cat.icon = material(iconName);
            if (cat.icon == null || cat.icon == Material.AIR) {
                warn(base + ".icon", iconName, "default CHEST");
                cat.icon = Material.CHEST;
            }
            cat.lore = cats.getStringList(key + ".lore");
            List<Map<?, ?>> rawItems = cats.getMapList(key + ".items");
            for (int i = 0; i < rawItems.size(); i++) {
                Map<?, ?> raw = rawItems.get(i);
                String itemKey = base + ".items[" + i + "]";
                String matName = str(raw, "material");
                Material m = material(matName);
                if (m == null || m == Material.AIR) {
                    warn(itemKey + ".material", matName,
                            "skipped (unknown material on this server version)");
                    continue;
                }
                long price = num(raw, "price");
                if (!ShopValidate.validPositivePrice(price)) {
                    warn(itemKey + ".price", Long.valueOf(price),
                            "skipped (price must be > 0)");
                    continue;
                }
                Item item = new Item();
                item.material = m;
                item.price = price;
                item.multi = Boolean.TRUE.equals(raw.get("multi"));
                item.rarity = rarity(str(raw, "rarity"),
                        itemKey + ".rarity");
                item.desc = str(raw, "desc") == null ? "" : str(raw, "desc");
                item.name = str(raw, "name") == null ? "" : str(raw, "name");
                item.lore = strList(raw.get("lore"));
                item.xp = Math.max(0, Math.min(1000000, num(raw, "xp")));
                cat.items.add(item);
                Long prev = buyPrices.get(m.name());
                if (prev == null || price < prev.longValue()) {
                    buyPrices.put(m.name(), Long.valueOf(price));
                }
            }
            if (cat.items.isEmpty()) {
                warn(base, key, "skipped (no valid items)");
            } else {
                categories.add(cat);
            }
        }
    }

    private void loadSell(FileConfiguration c) {
        ConfigurationSection sell = c.getConfigurationSection("sell.prices");
        if (sell == null) return;
        for (String key : sell.getKeys(false)) {
            Material m = material(key);
            long price = sell.getLong(key, 0L);
            if (m == null || m == Material.AIR) {
                warn("sell.prices." + key, key,
                        "skipped (unknown material on this server version)");
                continue;
            }
            if (!ShopValidate.validPositivePrice(price)) {
                warn("sell.prices." + key, Long.valueOf(price),
                        "skipped (price must be > 0)");
                continue;
            }
            sellPrices.put(m, Long.valueOf(price));
        }
    }

    private void loadPerks(FileConfiguration c) {
        Set<String> ids = new HashSet<String>();
        List<Map<?, ?>> rawList = c.getMapList("perks.list");
        boolean newFormat = false;
        boolean hasKnown = false;
        boolean currentFormat = c.getInt("perks.config-version", 1) >= 2;
        for (Map<?, ?> raw : rawList) {
            if (raw.containsKey("prices")) newFormat = true;
            String id = str(raw, "id") == null ? ""
                    : str(raw, "id").trim().toLowerCase();
            if (PerkDefaults.byId(id) != null) hasKnown = true;
        }
        double legacyVampireHeal = c.getDouble("perks.vampire-heal", 2.0);
        for (int i = 0; i < rawList.size(); i++) {
            Map<?, ?> raw = rawList.get(i);
            String base = "perks.list[" + i + "]";
            Perk p = new Perk();
            p.id = str(raw, "id") == null ? "" : str(raw, "id").trim().toLowerCase();
            if (p.id.equals("magnet_plus")) p.id = "shop_discount";
            if (p.id.isEmpty() || !ids.add(p.id)) {
                warn(base + ".id", p.id, "skipped (blank or duplicate id)");
                continue;
            }
            PerkDefaults.Def def = PerkDefaults.byId(p.id);
            p.name = str(raw, "name") == null
                    ? (def == null ? p.id : def.name) : str(raw, "name");
            // Stale pre-Lotus names never survive a load, any
            // config-version: Aether Armor -> Armor, and the old
            // magnet_plus display name -> Shop Discount (Magnet
            // is skill-only; this perk is a price discount).
            if (def != null && p.id.equals("armor")
                    && p.name.contains("Aether")) {
                p.name = def.name;
            }
            if (def != null && p.id.equals("shop_discount")
                    && p.name.contains("Magnet")) {
                p.name = def.name;
            }
            p.enabled = !Boolean.FALSE.equals(raw.get("enabled"));
            String category = str(raw, "category") == null ? null
                    : str(raw, "category").trim().toLowerCase();
            if (category == null) {
                p.category = def == null ? "survival" : def.category;
            } else if (PerkDefaults.isCategory(category)) {
                p.category = category;
            } else {
                warn(base + ".category", category,
                        "survival (combat/movement/survival/economy)");
                p.category = "survival";
            }
            // Prices: prices [I..V] wins. Pre-V migration (no
            // config-version: 2): a known id with exactly the old
            // 3 prices gains IV/V at the price law; 1-2 prices in a
            // prices: list is a deliberate cap and stays capped.
            // Legacy single price is tier I; known ids gain II..V.
            List<Long> priceList = longList(raw.get("prices"));
            if (!priceList.isEmpty()) {
                int n = Math.min(priceList.size(), PerkMath.MAX_TIER);
                if (priceList.size() > PerkMath.MAX_TIER) {
                    warn(base + ".prices", priceList,
                            "first " + PerkMath.MAX_TIER + " tiers kept");
                }
                p.prices = new long[n];
                boolean bad = false;
                for (int t = 0; t < n; t++) {
                    p.prices[t] = priceList.get(t).longValue();
                    if (!ShopValidate.validPrice(p.prices[t])) bad = true;
                    if (t > 0 && p.prices[t] < p.prices[t - 1]) {
                        warn(base + ".prices", priceList,
                                "kept as configured (tier prices decrease)");
                    }
                }
                if (bad) {
                    warn(base + ".prices", priceList,
                            "skipped (prices must be >= 0)");
                    continue;
                }
                if (!currentFormat && def != null && n == 3) {
                    p.prices = PerkMath.appendLawTiers(p.prices);
                }
            } else {
                long tier1 = raw.containsKey("price")
                        ? num(raw, "price")
                        : (def == null ? 0L : def.prices[0]);
                if (!ShopValidate.validPrice(tier1)) {
                    warn(base + ".price", Long.valueOf(tier1),
                            "skipped (price must be >= 0)");
                    continue;
                }
                p.prices = def == null
                        ? new long[]{tier1}
                        : PerkMath.lawPrices(tier1);
            }
            p.price = p.prices[0];
            String iconName = str(raw, "icon");
            p.icon = material(iconName);
            if (p.icon == null || p.icon == Material.AIR) {
                p.icon = def == null ? null : material(def.icon);
                if (p.icon == null || p.icon == Material.AIR) {
                    warn(base + ".icon", iconName, "default PAPER");
                    p.icon = Material.PAPER;
                }
            }
            p.effect = str(raw, "effect") == null ? "" : str(raw, "effect");
            long amp = num(raw, "amplifier");
            p.amplifier = PerkMath.capAmplifier((int)
                    ShopValidate.clampLong(amp, 0, PerkMath.MAX_AMPLIFIER));
            p.desc = str(raw, "desc") == null
                    ? (def == null ? "" : def.desc) : str(raw, "desc");
            p.values = doubleList(raw.get("values"));
            if (p.values.length == 0 && def != null) p.values = def.values;
            if (p.id.equals("vampire") && !raw.containsKey("values")
                    && c.contains("perks.vampire-heal")) {
                double heal = ShopValidate.clampDouble(
                        legacyVampireHeal, 0.0, 20.0);
                p.values = new double[]{heal, heal * 1.5, heal * 2.0,
                        heal * 2.5, heal * 3.0};
            }
            p.amplifiers = intList(raw.get("amplifiers"));
            if (p.amplifiers.length == 0 && def != null
                    && !raw.containsKey("amplifier")) {
                p.amplifiers = def.amplifiers;
            }
            List<String> effects = strList(raw.get("effects"));
            p.effects = effects.toArray(new String[0]);
            if (p.effects.length == 0 && def != null
                    && !raw.containsKey("effect")) {
                p.effects = def.effects;
                p.effect = def.effects.length == 0 ? "" : def.effects[0];
            }
            List<String> tierDesc = strList(raw.get("tier-desc"));
            p.tierDesc = tierDesc.toArray(new String[0]);
            if (p.tierDesc.length == 0 && def != null) {
                p.tierDesc = def.tierDesc;
            }
            if (!currentFormat && def != null
                    && p.id.equals("fall_guard")) {
                // Pre-V Fall Guard was 50/75/100 (immunity at III).
                // The 75% total cap replaces it wholesale so values
                // and lore stay exact; owned tier is preserved.
                p.values = def.values;
                p.tierDesc = def.tierDesc;
                p.desc = def.desc;
            }
            if (def != null && p.id.equals("leap")) {
                // Leap rework: Jump Boost III max, tiers IV/V
                // removed on every config-version. Capture the
                // old IV/V prices for the exact owner refund,
                // then take the 3-tier default table wholesale
                // (enabled/icon/category/name kept as configured).
                long[] removed = new long[PerkMath.MAX_TIER];
                for (int t = PerkMath.LEAP_MAX_TIER;
                        t < p.prices.length
                                && t < PerkMath.MAX_TIER; t++) {
                    removed[t] = p.prices[t];
                }
                p.removedTierPrices = removed;
                p.prices = def.prices.clone();
                p.price = p.prices[0];
                p.effects = def.effects;
                p.effect = def.effects[0];
                p.amplifiers = def.amplifiers;
                p.tierDesc = def.tierDesc;
                p.values = def.values;
            }
            if (def != null) padFromDefault(p, def);
            if (def != null
                    && c.getInt("perks.config-version", 1) < 3) {
                // Unique-owner rework migration (config-version 3):
                // pre-3 effect bundles duplicated potion effects
                // across perks (Absorption/Dolphin/Water/Night/
                // Conduit rotation, Haste<->Luck, Swift<->Leap).
                // Known perks take the new single-mechanic table;
                // prices, enabled, category, icon and owned tiers
                // are preserved exactly. Custom perks untouched.
                // Set perks.config-version: 3 to make a list exact.
                p.effects = def.effects;
                p.effect = def.effects.length == 0 ? "" : def.effects[0];
                p.values = def.values;
                p.amplifiers = def.amplifiers;
                p.tierDesc = def.tierDesc;
                p.desc = def.desc;
                if (p.id.equals("fortune_soul")
                        && p.name.contains("Fortune")) {
                    p.name = def.name; // Loot Luck; enchant owns name
                }
            }
            perks.add(p);
        }
        // Pre-V config: append the perks it predates. A
        // config-version: 2 list is exact, deletions included.
        if (!currentFormat && hasKnown && !rawList.isEmpty()) {
            int appended = 0;
            for (PerkDefaults.Def def : PerkDefaults.ALL) {
                if (ids.contains(def.id)) continue;
                perks.add(perkFromDefault(def));
                ids.add(def.id);
                appended++;
            }
            if (logger != null && (appended > 0 || !newFormat)) {
                logger.info("LotusShop: perks.list upgraded in memory "
                        + "to tiers I..V (" + perks.size() + " perks, "
                        + appended + " appended). Owned tiers are "
                        + "preserved. Add perks.config-version: 3 to "
                        + "make the list exact (deletions/caps stick); "
                        + "enabled: false disables one perk.");
            }
        }
    }

    /**
     * Pad a known perk's per-tier arrays from the defaults when the
     * config arrays are shorter than its price table (the normal
     * pre-V shape: 3 values/effects/descriptions, now 5 prices).
     * Configured entries always win at their own index; only the
     * missing tail comes from PerkDefaults. Fall Guard values are
     * additionally clamped to the 75% total cap by PerkMath at use
     * time, so an old 100 value can never restore immunity.
     */
    private void padFromDefault(Perk p, PerkDefaults.Def def) {
        int tiers = p.prices.length;
        if (p.values.length > 0 && p.values.length < tiers
                && def.values.length >= tiers) {
            double[] values = new double[tiers];
            System.arraycopy(p.values, 0, values, 0, p.values.length);
            System.arraycopy(def.values, p.values.length, values,
                    p.values.length, tiers - p.values.length);
            p.values = values;
        }
        if (p.amplifiers.length > 0 && p.amplifiers.length < tiers
                && def.amplifiers.length >= tiers) {
            int[] amplifiers = new int[tiers];
            System.arraycopy(p.amplifiers, 0, amplifiers, 0,
                    p.amplifiers.length);
            System.arraycopy(def.amplifiers, p.amplifiers.length,
                    amplifiers, p.amplifiers.length,
                    tiers - p.amplifiers.length);
            p.amplifiers = amplifiers;
        }
        if (p.effects.length > 0 && p.effects.length < tiers
                && def.effects.length >= tiers) {
            String[] effects = new String[tiers];
            System.arraycopy(p.effects, 0, effects, 0, p.effects.length);
            System.arraycopy(def.effects, p.effects.length, effects,
                    p.effects.length, tiers - p.effects.length);
            p.effects = effects;
        }
        if (p.tierDesc.length > 0 && p.tierDesc.length < tiers
                && def.tierDesc.length >= tiers) {
            String[] tierDesc = new String[tiers];
            System.arraycopy(p.tierDesc, 0, tierDesc, 0,
                    p.tierDesc.length);
            System.arraycopy(def.tierDesc, p.tierDesc.length, tierDesc,
                    p.tierDesc.length, tiers - p.tierDesc.length);
            p.tierDesc = tierDesc;
        }
    }

    private Perk perkFromDefault(PerkDefaults.Def def) {
        Perk p = new Perk();
        p.id = def.id; p.name = def.name; p.category = def.category;
        p.enabled = true;
        p.prices = def.prices.clone();
        p.price = def.prices[0];
        p.icon = material(def.icon);
        if (p.icon == null || p.icon == Material.AIR) p.icon = Material.PAPER;
        p.effect = def.effects.length == 0 ? "" : def.effects[0];
        p.amplifier = def.amplifiers.length == 0 ? 0 : def.amplifiers[0];
        p.desc = def.desc;
        p.values = def.values; p.amplifiers = def.amplifiers;
        p.effects = def.effects; p.tierDesc = def.tierDesc;
        return p;
    }

    /** Perks in one GUI category, config order preserved. */
    public List<Perk> perksInCategory(String category) {
        List<Perk> out = new ArrayList<Perk>();
        for (Perk p : perks) if (p.category.equals(category)) out.add(p);
        return out;
    }

    /** Exact sum of every tier price of every configured perk. */
    public long perksTotalSink() {
        long sum = 0L;
        for (Perk p : perks) sum += p.totalCost();
        return sum;
    }

    public Perk perk(String id) {
        if (id == null) return null;
        for (Perk p : perks) if (p.id.equals(id)) return p;
        return null;
    }
    /**
     * Item material by name, or null when unknown on this tier
     * or not an item at all (WATER, FIRE, ... cannot be held in
     * an ItemStack, so they are invalid icons/items/keys).
     */
    public static Material material(String name) {
        if (name == null) return null;
        try {
            Material m = Material.valueOf(name.trim().toUpperCase());
            return m.isItem() ? m : null;
        } catch (IllegalArgumentException e) { return null; }
    }
    private static String str(Map<?, ?> m, String k) {
        Object v = m.get(k);
        return v == null ? null : String.valueOf(v);
    }
    private static List<String> strList(Object v) {
        List<String> out = new ArrayList<String>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) if (o != null) out.add(String.valueOf(o));
        } else if (v != null) {
            out.add(String.valueOf(v));
        }
        return out;
    }
    private static List<Long> longList(Object v) {
        List<Long> out = new ArrayList<Long>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o instanceof Number) {
                    out.add(Long.valueOf(((Number) o).longValue()));
                } else if (o != null) {
                    out.add(Long.valueOf(
                            ShopValidate.parseLong(String.valueOf(o), -1L)));
                }
            }
        } else if (v instanceof Number) {
            out.add(Long.valueOf(((Number) v).longValue()));
        }
        return out;
    }
    private static double[] doubleList(Object v) {
        List<Double> out = new ArrayList<Double>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o instanceof Number) {
                    out.add(Double.valueOf(((Number) o).doubleValue()));
                } else if (o != null) {
                    try {
                        out.add(Double.valueOf(
                                Double.parseDouble(String.valueOf(o).trim())));
                    } catch (NumberFormatException e) {
                        out.add(Double.valueOf(0.0));
                    }
                }
            }
        } else if (v instanceof Number) {
            out.add(Double.valueOf(((Number) v).doubleValue()));
        }
        double[] arr = new double[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i).doubleValue();
        return arr;
    }
    private static int[] intList(Object v) {
        List<Long> raw = longList(v);
        int[] arr = new int[raw.size()];
        for (int i = 0; i < arr.length; i++) {
            arr[i] = PerkMath.capAmplifier((int) ShopValidate.clampLong(
                    raw.get(i).longValue(), 0, PerkMath.MAX_AMPLIFIER));
        }
        return arr;
    }
    private static long num(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v != null) return ShopValidate.parseLong(String.valueOf(v), 0L);
        return 0L;
    }
    private static double dbl(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v != null) {
            try { return Double.parseDouble(String.valueOf(v).trim()); }
            catch (NumberFormatException e) { return 0.0; }
        }
        return 0.0;
    }
}
