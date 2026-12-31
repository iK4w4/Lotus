package io.github.ik4w4.lotus.core.content;

import io.github.ik4w4.lotus.core.util.ItemBuilder;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;

/**
 * Owner-defined items, no code: plugins/LotusCore/custom-items.yml.
 *
 *   items:
 *     dragon-egg-token:
 *       material: DRAGON_EGG
 *       name: "&d&lDragon Token"
 *       lore: ["&7Trade it in."]  (footer added for you)
 *       glow: true
 *       custom-model-data: 0
 *       unbreakable: false
 *
 * Built stacks carry PDC lotus:custom_item = id, so other plugins
 * (and LotusShop sell protection) can recognise them. Give with
 * /lotus item give <id> [player] [amount], or from an addon via
 * LotusAPI.customItem(id). Reloaded with /lotus reload. A bad entry
 * logs one WARN and is skipped; the rest still load.
 */
public final class CustomItems {

    public static final class Definition {
        public final String id;
        public final String material;
        public final String name;
        public final List<String> lore;
        public final boolean glow;
        public final boolean unbreakable;
        public final int customModelData;

        Definition(String id, String material, String name,
                   List<String> lore, boolean glow, boolean unbreakable,
                   int customModelData) {
            this.id = id;
            this.material = material;
            this.name = name;
            this.lore = Collections.unmodifiableList(
                    new ArrayList<String>(lore));
            this.glow = glow;
            this.unbreakable = unbreakable;
            this.customModelData = customModelData;
        }
    }

    private final Plugin plugin;
    private final Logger logger;
    private volatile Map<String, Definition> definitions =
            Collections.emptyMap();

    public CustomItems(Plugin plugin) {
        this.plugin = plugin;
        this.logger = plugin.getLogger();
    }

    /**
     * (Re)load custom-items.yml; creates it from the bundle first.
     * Corrupt YAML is backed up and the previous definitions stay
     * live (loadConfiguration would silently swap in an empty set);
     * returns false then.
     */
    public boolean reload() {
        File file = new File(plugin.getDataFolder(), "custom-items.yml");
        if (!file.exists()) {
            plugin.saveResource("custom-items.yml", false);
        }
        if (io.github.ik4w4.lotus.core.config.YamlGuard
                .backupIfCorrupt(file, logger) != null) {
            logger.warning("custom-items.yml corrupt, keeping "
                    + definitions.size() + " loaded item(s).");
            return false;
        }
        Map<String, Definition> loaded =
                new LinkedHashMap<String, Definition>();
        try {
            YamlConfiguration yaml = io.github.ik4w4.lotus.core.config
                    .YamlGuard.loadStrict(file);
            ConfigurationSection items = yaml.getConfigurationSection("items");
            if (items != null) {
                for (String id : items.getKeys(false)) {
                    Definition def = parse(id,
                            items.getConfigurationSection(id));
                    if (def != null) {
                        loaded.put(def.id, def);
                    }
                }
            }
        } catch (Exception e) {
            logger.warning("custom-items.yml unreadable, keeping "
                    + definitions.size() + " loaded item(s): " + e.getMessage());
            return false;
        }
        definitions = Collections.unmodifiableMap(loaded);
        logger.info("Custom items loaded: " + loaded.size()
                + " (custom-items.yml).");
        return true;
    }

    private Definition parse(String rawId, ConfigurationSection section) {
        String id = normalizeId(rawId);
        if (id == null || section == null) {
            logger.warning("custom-items.yml: bad item id '" + rawId
                    + "' skipped (use a-z, 0-9, - and _).");
            return null;
        }
        String material = section.getString("material", "STONE");
        if (Material.matchMaterial(material == null ? "" : material) == null) {
            logger.warning("custom-items.yml: item '" + id
                    + "' has unknown material '" + material + "', skipped.");
            return null;
        }
        List<String> lore = section.getStringList("lore");
        return new Definition(id, material.trim().toUpperCase(Locale.ROOT),
                section.getString("name", ""), lore,
                section.getBoolean("glow", false),
                section.getBoolean("unbreakable", false),
                Math.max(0, section.getInt("custom-model-data", 0)));
    }

    /** Canonical id or null: lowercase a-z0-9-_ , 1..48 chars. */
    public static String normalizeId(String raw) {
        if (raw == null) return null;
        String id = raw.trim().toLowerCase(Locale.ROOT);
        return id.matches("[a-z0-9][a-z0-9_-]{0,47}") ? id : null;
    }

    public List<String> ids() {
        return new ArrayList<String>(definitions.keySet());
    }

    public Definition definition(String id) {
        String key = normalizeId(id);
        return key == null ? null : definitions.get(key);
    }

    /** Built stack for an id, or null when undefined. Amount 1..64. */
    public ItemStack build(String id, int amount) {
        Definition def = definition(id);
        if (def == null) return null;
        // Canonical category footer, rebuilt idempotently: any
        // old CUSTOM/rarity footer in the config lore, in any
        // casing, is stripped and written once, in name colour.
        java.util.List<String> lore =
                io.github.ik4w4.lotus.core.gui.MenuLayout
                        .rebuildLore(def.lore,
                                java.util.Arrays.asList("",
                                        io.github.ik4w4.lotus.core.gui
                                                .MenuLayout
                                                .customItemFooter(
                                                        def.name)));
        ItemBuilder builder = ItemBuilder.of(def.material)
                .amount(amount)
                .name(def.name)
                .lore(lore)
                .customModelData(def.customModelData);
        if (def.glow) builder.glow();
        if (def.unbreakable) builder.unbreakable();
        ItemStack stack = builder.build();
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.getPersistentDataContainer().set(
                    new NamespacedKey(plugin, "custom_item"),
                    PersistentDataType.STRING, def.id);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Custom item id stamped on a stack, or null. */
    public String idOf(ItemStack stack) {
        if (stack == null || !stack.hasItemMeta()) return null;
        return stack.getItemMeta().getPersistentDataContainer().get(
                new NamespacedKey(plugin, "custom_item"),
                PersistentDataType.STRING);
    }
}
