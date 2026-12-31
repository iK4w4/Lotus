package io.github.ik4w4.lotus.chance;

import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/** Common crate loot table (crate.loot), parsed exactly as LotusShop did. */
public final class ChanceCatalog {
    public static final class Loot {
        public String id; public String rarity; public double chance;
        public long coins; public Material material; public int amount;
        public long itemValue; public String name;
    }
    public final List<Loot> loot = new ArrayList<Loot>();
    private final Logger logger;

    public ChanceCatalog(FileConfiguration c, Logger logger) {
        this.logger = logger;
        loadLoot(c);
    }
    private void warn(String key, Object value, String fallback) {
        if (logger != null) logger.warning("config " + key + " = " + value
                + " is invalid, using " + fallback + ".");
    }
    private void loadLoot(FileConfiguration c) {
        List<Map<?, ?>> rawLoot = c.getMapList("crate.loot");
        Set<String> ids = new HashSet<String>();
        for (int i = 0; i < rawLoot.size(); i++) {
            Map<?, ?> raw = rawLoot.get(i);
            String base = "crate.loot[" + i + "]";
            Loot l = new Loot();
            l.rarity = str(raw, "rarity") == null ? "COMMON"
                    : str(raw, "rarity").toUpperCase();
            l.id = str(raw, "id") == null ? l.rarity.toLowerCase()
                    : str(raw, "id").trim().toLowerCase();
            if (l.id.isEmpty() || !ids.add(l.id)) {
                warn(base + ".id", l.id, "skipped (blank or duplicate id)");
                continue;
            }
            l.chance = dbl(raw, "chance");
            if (Double.isNaN(l.chance) || Double.isInfinite(l.chance)
                    || l.chance <= 0) {
                warn(base + ".chance", Double.valueOf(l.chance),
                        "skipped (chance must be > 0)");
                continue;
            }
            l.coins = num(raw, "coins");
            if (!ChanceValidate.validPrice(l.coins)) {
                warn(base + ".coins", Long.valueOf(l.coins), "clamped to 0");
                l.coins = 0L;
            }
            String matName = str(raw, "material");
            l.material = material(matName);
            long amount = num(raw, "amount");
            if (amount < 0 || amount > 2304) {
                warn(base + ".amount", Long.valueOf(amount),
                        "clamped to " + ChanceValidate.clampLong(amount, 0, 2304));
                amount = ChanceValidate.clampLong(amount, 0, 2304);
            }
            l.amount = (int) amount;
            if (l.amount > 0 && (l.material == null || l.material == Material.AIR)) {
                warn(base + ".material", matName,
                        "skipped (unknown material on this server version)");
                continue;
            }
            l.itemValue = num(raw, "item-value");
            if (!ChanceValidate.validPrice(l.itemValue)) {
                warn(base + ".item-value", Long.valueOf(l.itemValue), "clamped to 0");
                l.itemValue = 0L;
            }
            l.name = str(raw, "name") == null ? l.coins + " Coins" : str(raw, "name");
            loot.add(l);
        }
        if (loot.isEmpty()) {
            warn("crate.loot", rawLoot.size() + " entries",
                    "empty loot table (crate disabled until fixed)");
        } else if (!ChanceValidate.chancesSumTo100(chances())) {
            warn("crate.loot chances",
                    Double.valueOf(ChanceCrateMath.chanceSum(chances())),
                    "rolls normalised by the actual sum; displayed % may not add to 100");
        }
    }
    public double[] chances() {
        double[] chances = new double[loot.size()];
        for (int i = 0; i < chances.length; i++) chances[i] = loot.get(i).chance;
        return chances;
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
    private static long num(Map<?, ?> m, String k) {
        Object v = m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v != null) return ChanceValidate.parseLong(String.valueOf(v), 0L);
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
