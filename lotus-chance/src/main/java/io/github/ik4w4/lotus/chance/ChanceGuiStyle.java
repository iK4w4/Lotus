package io.github.ik4w4.lotus.chance;

import org.bukkit.inventory.ItemFlag;

import java.util.ArrayList;
import java.util.List;

/**
 * Display-only GUI styling: vanilla-tooltip hiding + filler layout.
 *
 * Every item ShopGui puts in an inventory is a display copy built by
 * ShopGui.icon(); the item a player actually receives on buy/crate is
 * a fresh stack from ChanceService (giveOrDrop/shopBoughtStack) and
 * never passes through here, so bought gear keeps its normal
 * "When in Main Hand" attributes in the player's own inventory.
 * Backpack storage slots hold the player's real items verbatim and
 * are likewise never styled.
 */
final class ChanceGuiStyle {
    private ChanceGuiStyle() { }

    /**
     * Flags hiding every vanilla tooltip section a display icon could
     * show (attributes, enchants, unbreakable, dye, potion effects,
     * adventure tags, ...), leaving only the custom name + lore.
     * The six constants present on both compile floors (1.16.5 classic
     * and 1.20.5 modern) are referenced directly; the rest differ per
     * tier (HIDE_POTION_EFFECTS is classic-only, HIDE_ADDITIONAL_TOOLTIP
     * / HIDE_ARMOR_TRIM / HIDE_STORED_ENCHANTS / HIDE_ITEM_SPECIFICS are
     * modern-only), so they are resolved by name and skipped when the
     * running API lacks them. Java 8 compatible.
     */
    private static final ItemFlag[] DISPLAY_FLAGS = resolveDisplayFlags();

    static ItemFlag[] displayFlags() {
        return DISPLAY_FLAGS.clone();
    }

    private static ItemFlag[] resolveDisplayFlags() {
        List<ItemFlag> flags = new ArrayList<ItemFlag>();
        flags.add(ItemFlag.HIDE_ATTRIBUTES);
        flags.add(ItemFlag.HIDE_ENCHANTS);
        flags.add(ItemFlag.HIDE_UNBREAKABLE);
        flags.add(ItemFlag.HIDE_DESTROYS);
        flags.add(ItemFlag.HIDE_PLACED_ON);
        flags.add(ItemFlag.HIDE_DYE);
        String[] optional = {"HIDE_POTION_EFFECTS", "HIDE_ADDITIONAL_TOOLTIP",
                "HIDE_ARMOR_TRIM", "HIDE_STORED_ENCHANTS",
                "HIDE_ITEM_SPECIFICS"};
        for (String name : optional) {
            try {
                ItemFlag flag = ItemFlag.valueOf(name);
                if (!flags.contains(flag)) flags.add(flag);
            } catch (IllegalArgumentException absentOnThisTier) {
                // Flag does not exist on this tier's API: nothing to hide
                // under that name there.
            }
        }
        return flags.toArray(new ItemFlag[0]);
    }

    /** Filler role of one slot (global GUI standard, docs/GUI-STANDARD.md). */
    enum Filler { CORNER, BORDER, CHECKER, INNER }

    /**
     * Frame for a 9-wide inventory: purple corners ONLY, black
     * border, uniform dark-gray inner fill. Every slot gets a role,
     * so no slot is left empty (the sparse brown inventory
     * background). CHECKER and INNER are both inner slots and both
     * render with the checker material (gray by default); the enum
     * keeps both names so layout tests/callers stay stable, but
     * there is no alternating checker pattern any more.
     */
    static Filler fillerKind(int slot, int size) {
        int rows = size / 9;
        int row = slot / 9, col = slot % 9;
        boolean edgeRow = row == 0 || row == rows - 1;
        boolean edgeCol = col == 0 || col == 8;
        if (edgeRow && edgeCol) return Filler.CORNER;
        if (edgeRow || edgeCol) return Filler.BORDER;
        return (row + col) % 2 == 1 ? Filler.CHECKER : Filler.INNER;
    }
}
