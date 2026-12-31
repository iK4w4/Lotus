package io.github.ik4w4.lotus.chance;

import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Shared display-icon helpers for the crate-tier + gamble GUIs.
 *  Same frame (black border, uniform gray inner, purple corners
 *  only) and tooltip hiding as ShopGui. Navigation follows
 *  docs/GUI-STANDARD.md: Back arrow 45, Close barrier 53. */
final class ChanceGuiUtil {
    private ChanceGuiUtil() {}

    static ItemStack icon(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material == null
                || !material.isItem() ? Material.STONE : material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChanceText.color(name));
            List<String> lines = new ArrayList<String>();
            // Lore standard: every line fits 32 visible chars.
            for (String line : ChanceLore.wrapAll(
                    java.util.Arrays.asList(lore))) {
                lines.add(ChanceText.color(line));
            }
            meta.setLore(io.github.ik4w4.lotus.core.util.Text
                    .compactLore(lines));
            meta.addItemFlags(ChanceGuiStyle.displayFlags());
            stack.setItemMeta(meta);
        }
        return stack;
    }

    static void fill(Inventory inv, ChanceSettings settings) {
        ItemStack border = icon(settings.fillerBorder, settings.fillerName);
        ItemStack checker = icon(settings.fillerChecker, settings.fillerName);
        ItemStack corner = icon(settings.fillerCorner, settings.fillerName);
        int size = inv.getSize();
        for (int i = 0; i < size; i++) {
            switch (ChanceGuiStyle.fillerKind(i, size)) {
                case CORNER: inv.setItem(i, corner); break;
                case CHECKER:
                case INNER: inv.setItem(i, checker); break;
                default: inv.setItem(i, border); break; // BORDER
            }
        }
    }

    /**
     * Config GUI title (gui.titles.*) with {placeholder} pairs
     * filled. When the template carries none of the given
     * placeholders and a suffix is given, the suffix (tier / game
     * name) is appended so the page still says where it is; a
     * template with {tier}/{game} keeps full control.
     */
    static String title(ChanceSettings settings, String key,
                        String fallback, String suffix,
                        String... pairs) {
        String template = settings == null ? fallback
                : settings.title(key, fallback);
        if (template == null || template.trim().isEmpty()) {
            template = fallback;
        }
        boolean hasPlaceholder = false;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (template.contains("{" + pairs[i] + "}")) {
                hasPlaceholder = true;
                break;
            }
        }
        String filled = ChanceText.apply(template, pairs);
        if (!hasPlaceholder && suffix != null
                && !suffix.trim().isEmpty()
                && !ChanceText.strip(ChanceText.color(filled))
                        .contains(ChanceText.strip(
                                ChanceText.color(suffix)))) {
            filled = filled + " &f| &7" + suffix;
        }
        return filled;
    }

    /** Fill {placeholder} pairs in every config lore line. */
    static java.util.List<String> fillLines(
            java.util.List<String> lines, String... pairs) {
        java.util.List<String> out =
                new java.util.ArrayList<String>();
        if (lines != null) {
            for (String line : lines) {
                // Old templates read plain (no jargon labels).
                out.add(ChanceLore.plainWords(
                        ChanceText.apply(line, pairs)));
            }
        }
        return out;
    }

    /** True when any config line uses the {key} placeholder. */
    static boolean usesPlaceholder(java.util.List<String> lines,
                                   String key) {
        if (lines != null) {
            for (String line : lines) {
                if (line != null && line.contains("{" + key + "}")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Back arrow (slot 45), labelled with its destination. */
    static ItemStack backIcon(ChanceSettings settings,
                              String destination) {
        String template = settings == null
                ? "&e\u2190 Back to {destination}"
                : settings.backName;
        String name = ChanceText.apply(template,
                "destination", destination);
        if (!template.contains("{destination}")
                && !ChanceText.strip(ChanceText.color(name))
                        .endsWith(destination)) {
            name = name + " to " + destination;
        }
        java.util.List<String> lore = settings == null
                ? java.util.Collections.singletonList(
                        "&e\u25b6 Click to go back")
                : fillLines(settings.backLore,
                        "destination", destination);
        return icon(Material.ARROW, name,
                lore.toArray(new String[0]));
    }

    /** Close barrier (slot 53), same on every GUI. */
    static ItemStack closeIcon(ChanceSettings settings) {
        String name = settings == null ? "&c\u2716 Close"
                : settings.crateCloseName;
        java.util.List<String> lore = settings == null
                ? java.util.Collections.singletonList(
                        "&e\u25b6 Click to close")
                : settings.crateCloseLore;
        return icon(Material.BARRIER, name,
                lore.toArray(new String[0]));
    }

    /** Legend book (slot 49), labelled, odds in plain words. */
    static void legend(Inventory inv, String... lore) {
        inv.setItem(49, icon(Material.BOOK, "&e&lLegend", lore));
    }

    /** Place Back 45 + Close 53 (overwrites the purple corner). */
    static void nav(Inventory inv, String backDestination,
                    ChanceSettings settings) {
        inv.setItem(LotusRouter.BACK_SLOT,
                backIcon(settings, backDestination));
        inv.setItem(LotusRouter.CLOSE_SLOT, closeIcon(settings));
    }

    static String rarityColor(String rarity) {
        return ChanceLore.tierColor(rarity == null ? ""
                : rarity.trim().toLowerCase(java.util.Locale.ROOT));
    }

    /** Percent with up to 3 decimals, comma-grouped: 95.833. */
    static String pct(double percent) {
        return ChanceCrateMath.formatDecimal(percent);
    }

    /** Loot/pet card slots: centred rows, cap 14 (GUI standard). */
    static int[] crateLootSlots(int count) {
        int n = Math.max(0, Math.min(count, 14));
        int[] slots = new int[n];
        if (n == 0) return slots;
        int firstRow = Math.min(n, 7);
        int secondRow = n - firstRow;
        int start1 = 10 + (7 - firstRow) / 2;
        for (int i = 0; i < firstRow; i++) slots[i] = start1 + i;
        if (secondRow > 0) {
            int start2 = 19 + (7 - secondRow) / 2;
            for (int i = 0; i < secondRow; i++) {
                slots[firstRow + i] = start2 + i;
            }
        }
        return slots;
    }
}
