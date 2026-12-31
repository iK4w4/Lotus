package io.github.ik4w4.lotus.enchants;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Item storage: enchants live in the item's PersistentDataContainer
 * under {@code lotus:enchants} as "lifesteal:3,critical:2"
 * (EnchantMath format). Identity is PDC-only - lore is a rendering,
 * never parsed back, so renaming or lore-editing an item cannot
 * create or destroy enchants. Without the LotusEnchants jar the
 * PDC and lore are inert vanilla item data: harmless, ignored by
 * every other module.
 *
 * Item lore is a SkyBlock-style block appended after any foreign
 * lore: enchants comma-paired (normal blue, Ultimate bold pink
 * on its own line), a blank line, and a bold footer in the
 * item-rarity colour (rarity earned by enchant count, name
 * recoloured to match, custom rename text preserved). Names
 * only, no stats on the item (owner verdict 2026-12-31); exact
 * numbers live on the GUI cards and books. No bullet spam. The exact rendered lines are stored under
 * {@code lotus:enchants_lore} so re-rendering removes precisely
 * those lines and never eats foreign lore; pre-rework items are
 * recognised by their legacy "✦ " lines and relored on join /
 * inventory open / click. Other lore is left untouched.
 *
 * Books are ENCHANTED_BOOK with the same PDC key (single enchant)
 * plus {@code lotus:enchant_book} = 1, applied through an anvil.
 * A book keeps its book lore (name, description, rarity, applies)
 * instead of the gear lore block.
 */
final class EnchantItems {
    private final NamespacedKey enchantsKey;
    private final NamespacedKey bookKey;
    private final NamespacedKey loreKey;
    /** Original display name before rarity colouring ("" = none). */
    private final NamespacedKey nameKey;

    EnchantItems(JavaPlugin plugin) {
        // Explicit namespace "lotus" (not the plugin name) so the keys
        // match the suite convention (lotus:crate_key in LotusSkills).
        enchantsKey = new NamespacedKey("lotus", "enchants");
        bookKey = new NamespacedKey("lotus", "enchant_book");
        loreKey = new NamespacedKey("lotus", "enchants_lore");
        nameKey = new NamespacedKey("lotus", "enchants_name");
    }

    Map<EnchantDef, Integer> read(ItemStack item) {
        return EnchantMath.parse(rawEnchants(item));
    }

    int tier(ItemStack item, EnchantDef def) {
        Integer t = read(item).get(def);
        return t == null ? 0 : t.intValue();
    }

    boolean hasAny(ItemStack item) {
        return !read(item).isEmpty();
    }

    boolean isBook(ItemStack item) {
        return hasBookMark(item) && hasAny(item);
    }

    /** Raw lotus:enchants PDC string, or null when absent. */
    String rawEnchants(ItemStack item) {
        if (item == null || item.getType() == Material.AIR
                || !item.hasItemMeta()) {
            return null;
        }
        return item.getItemMeta().getPersistentDataContainer()
                .get(enchantsKey, PersistentDataType.STRING);
    }

    /**
     * True for a Lotus enchant book by its mark alone. Unlike
     * isBook() this does not require a surviving enchant, so a book
     * holding only a removed enchant is still recognised (and can be
     * removed + refunded by the migration instead of lingering).
     */
    boolean hasBookMark(ItemStack item) {
        if (item == null || item.getType() != Material.ENCHANTED_BOOK
                || !item.hasItemMeta()) {
            return false;
        }
        Byte mark = item.getItemMeta().getPersistentDataContainer()
                .get(bookKey, PersistentDataType.BYTE);
        return mark != null && mark.byteValue() == 1;
    }

    // ---- Lore block rendering ----

    /**
     * The item lore block, names only, rendered by the shared
     * EnchantLore.loreBlock so Paper and the mod platforms are
     * byte-identical apart from & -> section-sign translation:
     * blue enchant pairs (<= 28 visible chars), bold pink
     * Ultimate on its own line, blank, bold rarity footer.
     * Empty set renders no lines.
     */
    static List<String> renderLoreBlock(
            Map<EnchantDef, Integer> enchants, String material) {
        List<String> lines = new ArrayList<String>();
        for (String line : EnchantLore.loreBlock(enchants,
                material)) {
            lines.add(EnchantsText.color(line));
        }
        return lines;
    }

    /**
     * Rarity-colour the item name (SkyBlock: name in rarity
     * colour). Custom rename text is preserved, only recoloured;
     * the original name is stored in PDC on first touch and
     * restored when the last enchant is removed. No item loss.
     */
    void applyRarityName(ItemMeta meta, String material,
                         Map<EnchantDef, Integer> enchants) {
        String original = meta.getPersistentDataContainer()
                .get(nameKey, PersistentDataType.STRING);
        if (enchants == null || enchants.isEmpty()) {
            if (original != null) {
                meta.setDisplayName(original.isEmpty()
                        ? null : original);
                meta.getPersistentDataContainer().remove(nameKey);
            }
            return;
        }
        if (original == null) {
            original = meta.hasDisplayName()
                    ? meta.getDisplayName() : "";
            meta.getPersistentDataContainer().set(nameKey,
                    PersistentDataType.STRING, original);
        }
        String base = original.isEmpty()
                ? EnchantLore.prettyName(material)
                : EnchantsText.strip(original);
        meta.setDisplayName(EnchantsText.color(
                EnchantLore.itemRarity(enchants).color + base));
    }

    /** Legacy pre-rework rendered line (reserved "✦ " prefix). */
    static boolean isRenderedLine(String line) {
        return line != null
                && EnchantsText.strip(line).startsWith("✦ ");
    }

    /** Lines we rendered last time, from PDC (empty when none). */
    private List<String> storedLoreLines(ItemMeta meta) {
        List<String> out = new ArrayList<String>();
        String stored = meta.getPersistentDataContainer()
                .get(loreKey, PersistentDataType.STRING);
        if (stored != null && !stored.isEmpty()) {
            for (String line : stored.split("\n", -1)) out.add(line);
        }
        return out;
    }

    /**
     * Foreign lore: current lore minus the lines we rendered last
     * time (one occurrence each) and minus legacy "✦ " lines.
     * Unknown-id legacy lines survive only when keepUnknownLegacy
     * (migration strip, where their PDC pair also survives).
     */
    private List<String> foreignLore(ItemMeta meta,
                                     boolean keepUnknownLegacy,
                                     List<String> block) {
        List<String> stored = storedLoreLines(meta);
        List<String> out = new ArrayList<String>();
        if (!meta.hasLore() || meta.getLore() == null) return out;
        for (String line : meta.getLore()) {
            // Idempotent rebuild: EVERY copy of a rendered line
            // is stripped, anywhere in the lore (duplicated
            // footers from the old case-sensitive strip clean up
            // here), then applyLore adds exactly one block.
            if (!line.isEmpty() && stored.contains(line)) continue;
            if (EnchantLore.isLotusLoreLine(EnchantsText.strip(line))
                    && !(keepUnknownLegacy
                            && isRenderedLine(line)
                            && !isKnownRenderedLine(line))) {
                continue;
            }
            out.add(line);
        }
        // Collapse blank runs left by stripped blocks.
        List<String> tidy = new ArrayList<String>();
        for (String line : out) {
            if (line.isEmpty() && (tidy.isEmpty()
                    || tidy.get(tidy.size() - 1).isEmpty())) {
                continue;
            }
            tidy.add(line);
        }
        while (!tidy.isEmpty()
                && tidy.get(tidy.size() - 1).isEmpty()) {
            tidy.remove(tidy.size() - 1);
        }
        out = tidy;
        // Relore duplicate guard: a contiguous copy of the block
        // can survive the stored-line removal when the stored PDC
        // was lost (anvil/grindstone/other plugin) or the block
        // was rendered twice. It is our rendering, not foreign
        // lore; drop every such copy, applyLore re-adds exactly one.
        if (block != null && !block.isEmpty()) {
            int at;
            while ((at = indexOfBlock(out, block)) >= 0) {
                out.subList(at, at + block.size()).clear();
            }
        }
        return out;
    }

    /** Start of {@code block} as a contiguous run in lore, or -1. */
    private static int indexOfBlock(List<String> lore,
                                    List<String> block) {
        for (int i = 0; i + block.size() <= lore.size(); i++) {
            boolean match = true;
            for (int j = 0; j < block.size(); j++) {
                if (!block.get(j).equals(lore.get(i + j))) {
                    match = false;
                    break;
                }
            }
            if (match) return i;
        }
        return -1;
    }

    /**
     * Apply a rendered block: foreign lore + block, PDC updated.
     * Enchanted gear hides the vanilla tooltip sections (attack
     * damage, vanilla enchants, ...) so only the Lotus block
     * shows; removing the last enchant restores them.
     */
    private void applyLore(ItemMeta meta, List<String> foreign,
                           List<String> block) {
        List<String> lore = new ArrayList<String>(foreign);
        lore.addAll(block);
        meta.setLore(lore.isEmpty() ? null : lore);
        if (block.isEmpty()) {
            java.util.List<org.bukkit.inventory.ItemFlag> flags =
                    io.github.ik4w4.lotus.core.util.ItemBuilder
                            .hideFlags();
            meta.removeItemFlags(flags.toArray(
                    new org.bukkit.inventory.ItemFlag[flags.size()]));
        } else {
            io.github.ik4w4.lotus.core.util.ItemBuilder
                    .hideVanillaLore(meta);
        }
        if (block.isEmpty()) {
            meta.getPersistentDataContainer().remove(loreKey);
        } else {
            StringBuilder stored = new StringBuilder();
            for (String line : block) {
                if (stored.length() > 0) stored.append('\n');
                stored.append(line);
            }
            meta.getPersistentDataContainer().set(loreKey,
                    PersistentDataType.STRING, stored.toString());
        }
    }

    /**
     * Write the enchant set onto the item and re-render its lore
     * block. An empty set removes the PDC keys and the block.
     */
    void write(ItemStack item, Map<EnchantDef, Integer> enchants,
               EnchantsMessages msg, EnchantsConfig cfg) {
        if (item == null || item.getType() == Material.AIR) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        Map<EnchantDef, Integer> clean =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        if (enchants != null) {
            for (Map.Entry<EnchantDef, Integer> e : enchants.entrySet()) {
                int t = e.getValue() == null ? 0 : e.getValue().intValue();
                if (t > 0) {
                    clean.put(e.getKey(), Math.min(t, e.getKey().maxTier));
                }
            }
        }
        if (clean.isEmpty()) {
            meta.getPersistentDataContainer().remove(enchantsKey);
        } else {
            meta.getPersistentDataContainer().set(enchantsKey,
                    PersistentDataType.STRING, EnchantMath.serialize(clean));
        }
        List<String> block = renderLoreBlock(clean,
                item.getType().name());
        applyRarityName(meta, item.getType().name(), clean);
        applyLore(meta, foreignLore(meta, false, block), block);
        item.setItemMeta(meta);
    }

    /**
     * Re-render the lore block from the item's stored enchants when
     * it is stale (legacy "✦ " lore, config strength change, lore
     * edited). Books keep book lore. True when the item changed.
     */
    boolean relore(ItemStack item, EnchantsMessages msg,
                   EnchantsConfig cfg) {
        if (item == null || item.getType() == Material.AIR
                || !item.hasItemMeta() || hasBookMark(item)) {
            return false;
        }
        Map<EnchantDef, Integer> enchants = read(item);
        if (enchants.isEmpty()) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return false;
        List<String> block = renderLoreBlock(enchants,
                item.getType().name());
        List<String> foreign = foreignLore(meta, false, block);
        List<String> expected = new ArrayList<String>(foreign);
        expected.addAll(block);
        boolean flagsHidden = meta.getItemFlags().containsAll(
                io.github.ik4w4.lotus.core.util.ItemBuilder
                        .hideFlags());
        String original = meta.getPersistentDataContainer()
                .get(nameKey, PersistentDataType.STRING);
        String base = original == null || original.isEmpty()
                ? EnchantLore.prettyName(item.getType().name())
                : EnchantsText.strip(original);
        String expectedName = EnchantsText.color(
                EnchantLore.itemRarity(enchants).color + base);
        if (storedLoreLines(meta).equals(block) && flagsHidden
                && expectedName.equals(meta.hasDisplayName()
                        ? meta.getDisplayName() : null)
                && expected.equals(meta.hasLore()
                        ? meta.getLore() : null)) {
            return false; // already current, no churn
        }
        applyRarityName(meta, item.getType().name(), enchants);
        applyLore(meta, foreign, block);
        item.setItemMeta(meta);
        return true;
    }

    // ---- Removed-enchant migration support ----

    /**
     * Apply a migration plan in place: PDC rewritten to the kept
     * set (unknown pairs preserved), lore re-rendered as the new
     * block for the survivors, foreign lore untouched, an unknown
     * id's legacy line kept while its PDC pair survives. A book
     * whose name no longer matches its first surviving enchant
     * (stripped/clamped) is re-identified with fresh book lore.
     * Caller removes the stack itself when a book has nothing left.
     */
    void applyMigrationPlan(ItemStack item,
                            EnchantMath.MigrationPlan plan,
                            EnchantsMessages msg, EnchantsConfig cfg) {
        if (item == null || !item.hasItemMeta() || plan == null) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        String finalPdc = plan.finalPdc();
        if (finalPdc.isEmpty()) {
            meta.getPersistentDataContainer().remove(enchantsKey);
        } else {
            meta.getPersistentDataContainer().set(enchantsKey,
                    PersistentDataType.STRING, finalPdc);
        }
        if (hasBookMark(item) && !plan.kept.isEmpty()
                && meta.hasDisplayName()
                && bookNameStale(meta.getDisplayName(), plan)) {
            Map.Entry<EnchantDef, Integer> first =
                    EnchantMath.ordered(plan.kept).entrySet()
                            .iterator().next();
            EnchantDef def = first.getKey();
            int tier = first.getValue().intValue();
            meta.setDisplayName(msg.get("book-name",
                    "color", def.rarity.color, "enchant", def.display,
                    "roman", EnchantMath.roman(tier), "tier", tier));
            meta.setLore(EnchantLore.wrapAll(bookLore(msg, cfg, def, tier)));
            meta.getPersistentDataContainer().remove(loreKey);
            item.setItemMeta(meta);
            return;
        }
        List<String> block = renderLoreBlock(plan.kept,
                item.getType().name());
        if (!hasBookMark(item)) {
            applyRarityName(meta, item.getType().name(), plan.kept);
        }
        applyLore(meta, foreignLore(meta, !plan.unknownPairs.isEmpty(),
                block), block);
        item.setItemMeta(meta);
    }

    /** Book name mentions a refunded enchant or a stale tier. */
    private static boolean bookNameStale(String displayName,
                                         EnchantMath.MigrationPlan plan) {
        String plain = EnchantsText.strip(displayName);
        for (EnchantMath.MigrationRefund refund : plan.refunds) {
            if (plain.contains(refund.display)) return true;
            // Legacy display without the "Ultimate " prefix.
            String bare = refund.display.replace("Ultimate ", "");
            if (plain.contains(bare)) return true;
        }
        return false;
    }

    /** Legacy rendered line for a catalogue or removed enchant. */
    private static boolean isKnownRenderedLine(String line) {
        String plain = EnchantsText.strip(line);
        for (EnchantDef def : EnchantDef.values()) {
            if (plain.startsWith("✦ " + def.display)) return true;
        }
        for (EnchantMath.RemovedEnchant def
                : EnchantMath.RemovedEnchant.values()) {
            if (plain.startsWith("✦ " + def.display)) return true;
        }
        return false;
    }

    /** Book lore lines: exact effect + rarity/category footer. */
    static List<String> bookLore(EnchantsMessages msg,
                                 EnchantsConfig cfg,
                                 EnchantDef def, int tier) {
        double value = EnchantMath.effectValue(def, tier,
                cfg.strength(def));
        if (def == EnchantDef.SCAVENGER) {
            value = EnchantsDifficulty.scaleReward(Math.round(value));
        }
        double extra = def == EnchantDef.VENOM
                ? EnchantLore.venomLevel(tier)
                : EnchantLore.defaultExtra(def);
        String category = def.isUltimate() ? "Ultimate"
                : def.applies == EnchantDef.Applies.ARMOR
                        || def.applies == EnchantDef.Applies.BOOTS
                        ? "Armor"
                        : def.applies == EnchantDef.Applies.WEAPON
                                ? "Weapon" : "Tool";
        return msg.getList("book-lore",
                "description", def.description,
                "effect", EnchantLore.effect(def, value, extra),
                "color", def.rarity.color,
                "rarity", def.rarity.display,
                "category", category,
                "applies", def.applies.display,
                "enchant", def.display,
                "roman", EnchantMath.roman(tier), "tier", tier);
    }

    /**
     * Write a merged enchant set onto a book: PDC plus book
     * identity (name/lore listing every enchant it carries).
     * Gear lore on a book, or a stale single-enchant name hiding
     * the rest of the set, would misstate what the anvil applies.
     */
    void writeBook(ItemStack item, Map<EnchantDef, Integer> enchants,
                   EnchantsMessages msg, EnchantsConfig cfg) {
        if (item == null || item.getType() == Material.AIR) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        Map<EnchantDef, Integer> clean =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        if (enchants != null) {
            for (Map.Entry<EnchantDef, Integer> e : enchants.entrySet()) {
                int t = e.getValue() == null ? 0 : e.getValue().intValue();
                if (t > 0) {
                    clean.put(e.getKey(), Math.min(t, e.getKey().maxTier));
                }
            }
        }
        if (clean.isEmpty()) {
            meta.getPersistentDataContainer().remove(enchantsKey);
        } else {
            meta.getPersistentDataContainer().set(enchantsKey,
                    PersistentDataType.STRING, EnchantMath.serialize(clean));
        }
        meta.getPersistentDataContainer().set(bookKey,
                PersistentDataType.BYTE, (byte) 1);
        meta.getPersistentDataContainer().remove(loreKey);
        if (clean.size() == 1) {
            Map.Entry<EnchantDef, Integer> only =
                    clean.entrySet().iterator().next();
            EnchantDef def = only.getKey();
            int tier = only.getValue().intValue();
            meta.setDisplayName(msg.get("book-name",
                    "color", def.rarity.color, "enchant", def.display,
                    "roman", EnchantMath.roman(tier), "tier", tier));
            meta.setLore(EnchantLore.wrapAll(bookLore(msg, cfg, def, tier)));
        } else {
            java.util.List<String> lore =
                    new java.util.ArrayList<String>();
            for (Map.Entry<EnchantDef, Integer> e
                    : EnchantMath.ordered(clean).entrySet()) {
                lore.add(msg.get("lore-enchant",
                        "color", e.getKey().rarity.color,
                        "enchant", e.getKey().display,
                        "roman", EnchantMath.roman(
                                e.getValue().intValue()),
                        "tier", e.getValue().intValue(),
                        "rarity", e.getKey().rarity.display));
            }
            lore.add(msg.get("book-multi-hint"));
            meta.setDisplayName(msg.get("book-multi-name",
                    "count", clean.size()));
            meta.setLore(EnchantLore.wrapAll(lore));
        }
        io.github.ik4w4.lotus.core.util.ItemBuilder
                .hideVanillaLore(meta);
        item.setItemMeta(meta);
    }

    /** Strip book mark + name/lore (grindstone plain-book result). */
    void clearBookIdentity(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return;
        ItemMeta meta = item.getItemMeta();
        if (meta == null) return;
        meta.getPersistentDataContainer().remove(bookKey);
        meta.getPersistentDataContainer().remove(loreKey);
        meta.setDisplayName(null);
        meta.setLore(null);
        item.setItemMeta(meta);
    }

    /** Admin book for one enchant at one tier (book lore, no block). */
    ItemStack book(EnchantDef def, int tier, EnchantsMessages msg,
                   EnchantsConfig cfg) {
        int t = EnchantsValidate.clampInt(tier, 1, def.maxTier);
        ItemStack item = new ItemStack(Material.ENCHANTED_BOOK, 1);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(msg.get("book-name",
                    "color", def.rarity.color, "enchant", def.display,
                    "roman", EnchantMath.roman(t), "tier", t));
            meta.setLore(EnchantLore.wrapAll(bookLore(msg, cfg, def, t)));
            io.github.ik4w4.lotus.core.util.ItemBuilder
                    .hideVanillaLore(meta);
            meta.getPersistentDataContainer().set(bookKey,
                    PersistentDataType.BYTE, (byte) 1);
            Map<EnchantDef, Integer> one =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            one.put(def, t);
            meta.getPersistentDataContainer().set(enchantsKey,
                    PersistentDataType.STRING, EnchantMath.serialize(one));
            item.setItemMeta(meta);
        }
        return item;
    }
}
