package io.github.ik4w4.lotus.shop;

import java.util.Map;

/**
 * Pure placeholder key handling for LotusShopPlugin.placeholderValue.
 * Accepted forms: "backpack_slots", "lotusshop_backpack_slots",
 * "%lotusshop_backpack_slots%", any case, '-' treated as '_'.
 * Unknown keys resolve to null so callers can leave their token untouched.
 */
public final class ShopPlaceholders {
    private ShopPlaceholders() {}

    public static String normalize(String key) {
        if (key == null) return "";
        String k = key.trim().toLowerCase().replace('-', '_');
        if (k.startsWith("%") && k.endsWith("%") && k.length() > 2) {
            k = k.substring(1, k.length() - 1);
        }
        if (k.startsWith("lotusshop_")) k = k.substring("lotusshop_".length());
        else if (k.startsWith("lotus_shop_")) k = k.substring("lotus_shop_".length());
        else if (k.startsWith("shop_")) k = k.substring("shop_".length());
        return k;
    }

    /** Value for key from a prebuilt map, or null when unknown. */
    public static String resolve(String key, Map<String, String> values) {
        if (values == null) return null;
        String k = normalize(key);
        if (k.isEmpty()) return null;
        return values.get(k);
    }
}
