package io.github.ik4w4.lotus.core.util;

import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Fluent ItemStack builder for Lotus GUIs and rewards, identical on
 * both tiers. Built items hide all vanilla tooltip lore (attributes,
 * enchants, unbreakable, ...) via {@link #hideVanillaLore(ItemMeta)};
 * only the Lotus name + lore show (1.16.5-26.4.1). Names and lore
 * take '&amp;' codes and
 * &amp;#RRGGBB hex (see {@link Text}); colour is applied in
 * {@link #build()}, so the raw strings stay inspectable before that.
 *
 *   ItemStack item = new ItemBuilder(Material.GOLD_INGOT)
 *           .name("&amp;6&amp;lPurse")
 *           .lore("&amp;7Balance: &amp;61,000 Coins", "", "&amp;eClick")
 *           .glow()
 *           .build();
 */
public final class ItemBuilder {

    private final Material material;
    private int amount = 1;
    private String name;
    private final List<String> lore = new ArrayList<String>();
    private boolean glow;
    private boolean unbreakable;
    private int customModelData;

    public ItemBuilder(Material material) {
        // A non-item material (WATER, FIRE, ...) cannot be held in
        // an ItemStack; fall back instead of building a broken icon.
        this.material = material == null || !material.isItem()
                ? Material.STONE : material;
    }

    /** Builder from a material name (config value); STONE when unknown. */
    public static ItemBuilder of(String materialName) {
        Material material = materialName == null ? null
                : Material.matchMaterial(materialName.trim());
        return new ItemBuilder(material);
    }

    public ItemBuilder amount(int amount) {
        this.amount = Math.max(1, Math.min(64, amount));
        return this;
    }

    /** Display name with '&amp;' codes; null/empty clears it. */
    public ItemBuilder name(String name) {
        this.name = name;
        return this;
    }

    /** Replace lore. Null lines become empty lines. */
    public ItemBuilder lore(String... lines) {
        lore.clear();
        if (lines != null) {
            for (String line : lines) {
                lore.add(line == null ? "" : line);
            }
        }
        return this;
    }

    /** Replace lore from a list (config lore). */
    public ItemBuilder lore(List<String> lines) {
        lore.clear();
        if (lines != null) {
            for (String line : lines) {
                lore.add(line == null ? "" : line);
            }
        }
        return this;
    }

    /** Append one lore line. */
    public ItemBuilder addLore(String line) {
        lore.add(line == null ? "" : line);
        return this;
    }

    /** Enchant glint without a visible enchantment line. */
    public ItemBuilder glow() {
        this.glow = true;
        return this;
    }

    public ItemBuilder unbreakable() {
        this.unbreakable = true;
        return this;
    }

    /** Resource-pack custom model data; 0 = none. */
    public ItemBuilder customModelData(int data) {
        this.customModelData = Math.max(0, data);
        return this;
    }

    /**
     * Vanilla tooltip sections hidden on every Lotus GUI item, by
     * ItemFlag name. Names, not enum constants, on purpose: the set
     * differs per tier (classic 1.16.5 has HIDE_POTION_EFFECTS, modern
     * 1.20.5 replaced it with HIDE_ADDITIONAL_TOOLTIP and added
     * HIDE_ARMOR_TRIM / HIDE_STORED_ENCHANTS / HIDE_ITEM_SPECIFICS),
     * so a direct reference would not compile on both tiers. Unknown
     * names are skipped at runtime, which also covers newer servers.
     */
    private static final String[] HIDE_FLAG_NAMES = {
            "HIDE_ATTRIBUTES", "HIDE_ENCHANTS", "HIDE_UNBREAKABLE",
            "HIDE_DESTROYS", "HIDE_PLACED_ON", "HIDE_POTION_EFFECTS",
            "HIDE_DYE", "HIDE_ADDITIONAL_TOOLTIP", "HIDE_ARMOR_TRIM",
            "HIDE_STORED_ENCHANTS", "HIDE_ITEM_SPECIFICS"};

    /** Flag names {@link #hideVanillaLore(ItemMeta)} tries to apply. */
    public static List<String> hideFlagNames() {
        return Collections.unmodifiableList(
                Arrays.asList(HIDE_FLAG_NAMES.clone()));
    }

    /** The hide flags that exist on this server's API tier. */
    public static List<ItemFlag> hideFlags() {
        List<ItemFlag> flags = new ArrayList<ItemFlag>();
        for (String name : HIDE_FLAG_NAMES) {
            try {
                flags.add(ItemFlag.valueOf(name));
            } catch (IllegalArgumentException ignored) {
                // Flag does not exist on this tier; the others cover it.
            }
        }
        return flags;
    }

    /**
     * Hide all vanilla attribute/enchant/etc tooltip lore on a GUI
     * item's meta, so only the Lotus name + lore show (no "+7 Attack
     * Damage" under a menu sword). Null-safe.
     */
    public static void hideVanillaLore(ItemMeta meta) {
        if (meta == null) {
            return;
        }
        List<ItemFlag> flags = hideFlags();
        meta.addItemFlags(flags.toArray(new ItemFlag[flags.size()]));
    }

    /**
     * Clone {@code stack} with vanilla tooltip lore hidden; the
     * caller's stack is never mutated. Null in, null out.
     */
    public static ItemStack hideVanillaLore(ItemStack stack) {
        if (stack == null) {
            return null;
        }
        ItemStack copy = stack.clone();
        ItemMeta meta = copy.getItemMeta();
        if (meta != null) {
            hideVanillaLore(meta);
            copy.setItemMeta(meta);
        }
        return copy;
    }

    // ---- raw state, for tests and config round-trips ----

    public Material material() {
        return material;
    }

    public int amount() {
        return amount;
    }

    public String rawName() {
        return name;
    }

    public List<String> rawLore() {
        return Collections.unmodifiableList(lore);
    }

    public boolean isGlow() {
        return glow;
    }

    /** Build the stack. Safe on a null-meta material (returns plain). */
    public ItemStack build() {
        ItemStack stack = new ItemStack(material, amount);
        ItemMeta meta = stack.getItemMeta();
        if (meta == null) {
            return stack;
        }
        if (name != null && !name.isEmpty()) {
            meta.setDisplayName(Text.color(name));
        }
        if (!lore.isEmpty()) {
            List<String> coloured = new ArrayList<String>(lore.size());
            for (String line : lore) {
                coloured.add(Text.color(line));
            }
            // GUI-card lore standard, enforced for every builder
            // user: one blank, deduped click hint, 8-line cap with
            // the click + blank + footer block reserved.
            meta.setLore(Text.compactLore(coloured));
        }
        if (unbreakable) {
            meta.setUnbreakable(true);
        }
        hideVanillaLore(meta);
        if (customModelData > 0) {
            meta.setCustomModelData(customModelData);
        }
        stack.setItemMeta(meta);
        if (glow) {
            glint(stack);
        }
        return stack;
    }

    /** Enchant glint on a built stack, enchant line hidden. */
    public static ItemStack glint(ItemStack stack) {
        Enchantment glint = Enchantment.getByName("UNBREAKING");
        if (glint == null) {
            glint = Enchantment.getByName("DURABILITY");
        }
        if (glint != null) {
            stack.addUnsafeEnchantment(glint, 1);
            // HIDE_ENCHANTS was applied before the enchant;
            // re-apply on the post-enchant meta so no tier loses it.
            ItemMeta glintMeta = stack.getItemMeta();
            if (glintMeta != null) {
                hideVanillaLore(glintMeta);
                stack.setItemMeta(glintMeta);
            }
        }
        return stack;
    }

    /** One-call plain item: material + coloured name + lore lines. */
    public static ItemStack item(Material material, String name,
                                 String... lore) {
        return new ItemBuilder(material).name(name)
                .lore(lore == null ? Collections.<String>emptyList()
                        : Arrays.asList(lore))
                .build();
    }
}
