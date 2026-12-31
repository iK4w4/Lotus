package io.github.ik4w4.lotus.enchants;

import java.util.Locale;

/**
 * The 28 Lotus enchants: SkyBlock-style. Normal enchants tier
 * I-V (Replenish single-tier, as in SkyBlock); ultimate enchants
 * tier I-III and only ONE ultimate may be on an item, enforced on
 * buy, anvil merge and join migration. One For All additionally
 * blocks every other enchant on its item.
 *
 * This enum is the catalogue only - display name, rarity, what it
 * applies to, conflicts, GUI icon and the default strength. Prices,
 * enabled flags and strength overrides live in config.yml
 * (enchants.&lt;id&gt;.*); effect behaviour lives in EnchantsListeners.
 * Adding an enchant = one enum row + one effect hook + config rows.
 */
public enum EnchantDef {

    // ---- Weapon (swords / axes / trident) ----
    LIFESTEAL("lifesteal", "Lifesteal", Rarity.RARE, 5, Applies.WEAPON,
            "RED_DYE", 0.5, "Heal % of melee damage per tier.",
            "venom"),
    CRITICAL("critical", "Critical", Rarity.RARE, 5, Applies.WEAPON,
            "FLINT", 4.0, "Chance per tier: bonus damage.",
            "combo"),
    FIRST_STRIKE("first_strike", "First Strike", Rarity.UNCOMMON, 5, Applies.WEAPON,
            "ARROW", 20.0, "Bonus first-hit damage per tier.",
            "execute"),
    GIANT_KILLER("giant_killer", "Giant Killer", Rarity.RARE, 5, Applies.WEAPON,
            "IRON_SWORD", 0.25, "Bonus vs higher max-HP targets."),
    EXECUTE("execute", "Execute", Rarity.UNCOMMON, 5, Applies.WEAPON,
            "IRON_AXE", 8.0, "Bonus by target missing health.",
            "first_strike"),
    THUNDERLORD("thunderlord", "Thunderlord", Rarity.EPIC, 5, Applies.WEAPON,
            "LIGHTNING_ROD", 2.0, "Lightning every few hits."),
    VENOM("venom", "Venom", Rarity.UNCOMMON, 5, Applies.WEAPON,
            "SPIDER_EYE", 3.0, "Poison target, seconds per tier.",
            "lifesteal"),
    EXPERIENCE("experience", "Experience", Rarity.COMMON, 5, Applies.WEAPON_TOOL,
            "EXPERIENCE_BOTTLE", 20.0, "Bonus XP: kills and mining."),
    SCAVENGER("scavenger", "Scavenger", Rarity.COMMON, 5, Applies.WEAPON,
            "GOLD_NUGGET", 2.0, "Coins per tier on mob kills."),
    LOOTING_PLUS("looting_plus", "Looting+", Rarity.EPIC, 5, Applies.WEAPON,
            "RABBIT_FOOT", 10.0, "Chance to dup one mob drop."),
    // ---- Ultimate weapon (I-III, one ultimate per item) ----
    SOUL_EATER("soul_eater", "Ultimate Soul Eater", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "SOUL_LANTERN", 10.0, "Kill charges your next hit."),
    CHIMERA("chimera", "Ultimate Chimera", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "DRAGON_EGG", 2.0, "Bonus per other enchant here."),
    COMBO("combo", "Ultimate Combo", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "CLOCK", 3.0, "Hits stack bonus damage.",
            "critical"),
    FATAL_TEMPO("fatal_tempo", "Ultimate Fatal Tempo", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "GOLDEN_SWORD", 4.0, "Hits stack attack speed."),
    INFERNO("inferno", "Ultimate Inferno", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "BLAZE_POWDER", 2.0, "Ignite nearby enemies."),
    SWARM("swarm", "Ultimate Swarm", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "BEE_NEST", 2.0, "Bonus per nearby mob."),
    ONE_FOR_ALL("one_for_all", "Ultimate One For All", Rarity.ULTIMATE, 3, Applies.WEAPON,
            "NETHER_STAR", 50.0, "Big bonus. No other enchants."),

    // ---- Tool ----
    FORTUNE_SOUL("fortune_soul", "Fortune Soul", Rarity.EPIC, 5, Applies.TOOL,
            "EMERALD", 8.0, "Chance to dup one block drop."),
    REPLENISH("replenish", "Replenish", Rarity.RARE, 1, Applies.HOE,
            "WHEAT_SEEDS", 1.0, "Crops replant from your seeds."),

    // ---- Armor ----
    GROWTH("growth", "Growth", Rarity.RARE, 5, Applies.ARMOR,
            "GOLDEN_APPLE", 1.0, "Bonus max health per piece."),
    PROTECTION_PLUS("protection_plus", "Protection+", Rarity.EPIC, 5, Applies.ARMOR,
            "SHIELD", 1.5, "Less damage taken per piece."),
    FEATHER_FALLING_PLUS("feather_falling_plus", "Feather Falling+", Rarity.UNCOMMON, 5, Applies.BOOTS,
            "FEATHER", 10.0, "Less fall damage per tier."),
    DEPTH_STRIDER_PLUS("depth_strider_plus", "Depth Strider+", Rarity.UNCOMMON, 5, Applies.BOOTS,
            "PRISMARINE_SHARD", 6.0, "Bonus swim speed per tier."),
    SUGAR_RUSH("sugar_rush", "Sugar Rush", Rarity.RARE, 5, Applies.BOOTS,
            "SUGAR", 1.0, "Speed while sprinting."),
    THORNS_PLUS("thorns_plus", "Thorns+", Rarity.LEGENDARY, 5, Applies.ARMOR,
            "CACTUS", 1.0, "Reflect melee damage taken."),

    // ---- Ultimate armor (I-III, one ultimate per item) ----
    WISDOM("wisdom", "Ultimate Wisdom", Rarity.ULTIMATE, 3, Applies.ARMOR,
            "ENCHANTED_BOOK", 10.0, "Bonus XP per piece."),
    LEGION("legion", "Ultimate Legion", Rarity.ULTIMATE, 3, Applies.ARMOR,
            "BEACON", 1.0, "Bonus per nearby player."),
    LAST_STAND("last_stand", "Ultimate Last Stand", Rarity.ULTIMATE, 3, Applies.ARMOR,
            "TOTEM_OF_UNDYING", 5.0, "Less damage at low health.");

    /** Rarity drives price (config costs.*) and lore colour. */
    public enum Rarity {
        COMMON("&f", "Common"),
        UNCOMMON("&a", "Uncommon"),
        RARE("&9", "Rare"),
        EPIC("&5", "Epic"),
        LEGENDARY("&6", "Legendary"),
        ULTIMATE("&d&l", "Ultimate");

        public final String color;
        public final String display;
        Rarity(String color, String display) {
            this.color = color; this.display = display;
        }
        public String key() { return name().toLowerCase(Locale.ROOT); }
        public static Rarity byKey(String key) {
            if (key == null) return null;
            for (Rarity r : values()) {
                if (r.key().equals(key.trim().toLowerCase(Locale.ROOT))) return r;
            }
            return null;
        }
    }

    /** What an enchant can be put on; checked by material name. */
    public enum Applies {
        WEAPON("Swords, axes, trident, mace, spears"),
        TOOL("Pickaxes, shovels, axes"),
        HOE("Hoes"),
        WEAPON_TOOL("Weapons and tools"),
        ARMOR("Any armor piece"),
        BOOTS("Boots");

        public final String display;
        Applies(String display) { this.display = display; }
    }

    public final String id;
    public final String display;
    public final Rarity rarity;
    public final int maxTier;
    public final Applies applies;
    public final String iconMaterial;
    /** Default strength when config has no enchants.<id>.strength. */
    public final double defaultStrength;
    public final String description;
    public final String[] conflicts;

    EnchantDef(String id, String display, Rarity rarity, int maxTier,
               Applies applies, String iconMaterial, double defaultStrength,
               String description, String... conflicts) {
        this.id = id; this.display = display; this.rarity = rarity;
        this.maxTier = maxTier; this.applies = applies;
        this.iconMaterial = iconMaterial;
        this.defaultStrength = defaultStrength;
        this.description = description;
        this.conflicts = conflicts;
    }

    public boolean isUltimate() { return rarity == Rarity.ULTIMATE; }

    /** True when this enchant and {@code other} may not share an item. */
    public boolean conflictsWith(EnchantDef other) {
        if (other == null || other == this) return false;
        // One For All blocks every other enchant on its item.
        if (this == ONE_FOR_ALL || other == ONE_FOR_ALL) return true;
        // One ultimate per item, whatever it is.
        if (isUltimate() && other.isUltimate()) return true;
        for (String c : conflicts) if (c.equals(other.id)) return true;
        for (String c : other.conflicts) if (c.equals(id)) return true;
        return false;
    }

    /** Lookup by id, display name or enum name; separators ignored. */
    public static EnchantDef byId(String text) {
        if (text == null) return null;
        String key = normalize(text);
        for (EnchantDef e : values()) {
            if (normalize(e.id).equals(key) || normalize(e.display).equals(key)
                    || normalize(e.name()).equals(key)) {
                return e;
            }
        }
        return null;
    }

    static String normalize(String text) {
        return text.trim().toLowerCase(Locale.ROOT)
                .replace('_', ' ').replace('-', ' ').replace("+", " plus")
                .replaceAll("\\s+", " ").trim();
    }
}
