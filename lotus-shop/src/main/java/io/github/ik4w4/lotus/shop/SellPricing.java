package io.github.ik4w4.lotus.shop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Pure sell-value table: every obtainable item has a base value.
 *
 * Values are in hundredths of a coin ("cents") so fractional bulk goods
 * (slabs, sticks, seeds) can stay below their crafting ingredients:
 * the audited craft rule is crafted sell <= ingredients sell x 0.95,
 * which whole-coin minimums would break (4 planks from 1 log).
 *
 * Resolution order in ShopService: config sell.prices override (whole
 * coins) > explicit table below > category fallback (config
 * sell.fallback.values.<category>, coins, may be fractional) x
 * sell.fallback.multiplier. Unobtainable/technical materials are
 * excluded by name so classic and modern enums share one table.
 */
public final class SellPricing {
    private SellPricing() {}

    /** Explicit base values, cents. */
    private static final Map<String, Long> EXPLICIT = new HashMap<String, Long>();
    /** Category fallback values, cents (config may override per category). */
    private static final Map<String, Long> CATEGORY = new HashMap<String, Long>();
    private static final Set<String> EXCLUDED = new HashSet<String>();

    private static void e(String name, double coins) {
        EXPLICIT.put(name, Long.valueOf(Math.round(coins * 100.0)));
    }
    private static void cat(String name, double coins) {
        CATEGORY.put(name, Long.valueOf(Math.round(coins * 100.0)));
    }
    private static void ex(String... names) {
        for (String n : names) EXCLUDED.add(n);
    }

    static {
        // ---- unobtainable / technical / admin-only: never priced ----
        ex("AIR", "CAVE_AIR", "VOID_AIR", "BEDROCK", "BARRIER",
                "COMMAND_BLOCK", "CHAIN_COMMAND_BLOCK",
                "REPEATING_COMMAND_BLOCK", "COMMAND_BLOCK_MINECART",
                "STRUCTURE_BLOCK", "STRUCTURE_VOID", "JIGSAW", "LIGHT",
                "DEBUG_STICK", "KNOWLEDGE_BOOK", "SPAWNER",
                "TRIAL_SPAWNER", "VAULT", "OMINOUS_VAULT",
                "END_PORTAL_FRAME", "REINFORCED_DEEPSLATE",
                "PETRIFIED_OAK_SLAB", "MOVING_PISTON", "PISTON_HEAD",
                "FIRE", "SOUL_FIRE", "WATER", "LAVA", "NETHER_PORTAL",
                "END_PORTAL", "END_GATEWAY", "BUBBLE_COLUMN",
                "FROSTED_ICE", "POWDER_SNOW", "TRIPWIRE",
                "REDSTONE_WIRE", "WALL_TORCH", "SOUL_WALL_TORCH",
                "REDSTONE_WALL_TORCH", "ATTACHED_MELON_STEM",
                "ATTACHED_PUMPKIN_STEM", "MELON_STEM", "PUMPKIN_STEM",
                "COCOA", "CARROTS", "POTATOES", "BEetroots".toUpperCase(),
                "SWEET_BERRY_BUSH", "KELP_PLANT", "BAMBOO_SAPLING",
                "POTTED_ACACIA_SAPLING", "PLAYER_WALL_HEAD",
                "ZOMBIE_WALL_HEAD", "CREEPER_WALL_HEAD",
                "SKELETON_WALL_SKULL", "WITHER_SKELETON_WALL_SKULL",
                "DRAGON_WALL_HEAD", "PIGLIN_WALL_HEAD");

        // ---- category fallbacks (coins) ----
        cat("dirt", 1); cat("sand", 0.5); cat("gravel", 0.5);
        cat("stone", 1); cat("deepslate", 1); cat("netherrack", 0.5);
        cat("end-stone", 2); cat("wood-log", 3); cat("planks", 0.6);
        cat("sapling", 2); cat("leaves", 0.25); cat("seeds", 0.5);
        cat("crop", 2); cat("flower", 2); cat("mushroom", 3);
        cat("wool", 3); cat("carpet", 1); cat("dye", 1);
        cat("glass", 2); cat("glass-pane", 0.6); cat("brick", 3);
        cat("slab", 0.25); cat("stairs", 0.7); cat("fence", 0.8);
        cat("door", 1); cat("trapdoor", 1); cat("button", 0.5);
        cat("pressure-plate", 1); cat("sign", 1); cat("bed", 9);
        cat("banner", 12); cat("candle", 2.2); cat("terracotta", 3);
        cat("concrete", 0.5); cat("concrete-powder", 0.55);
        cat("glazed-terracotta", 6); cat("copper", 50);
        cat("brick-block", 1.4); cat("wall", 1);
        cat("raw-meat", 4); cat("cooked-meat", 9); cat("food", 3);
        cat("mob-drop", 4); cat("ingot", 10); cat("nugget", 1);
        cat("gem", 50); cat("redstone", 4); cat("potion", 40);
        cat("spawn-egg", 100); cat("music-disc", 300);
        cat("tool-wood", 3); cat("tool-stone", 3); cat("tool-iron", 60);
        cat("tool-gold", 120); cat("tool-diamond", 750);
        cat("tool-netherite", 6000); cat("tool-copper", 16); cat("armor-leather", 30);
        cat("armor-chainmail", 60); cat("armor-iron", 120);
        cat("armor-gold", 240); cat("armor-diamond", 1500);
        cat("armor-netherite", 6600); cat("armor-copper", 34); cat("sword-wood", 2);
        cat("sword-stone", 2); cat("sword-iron", 40);
        cat("sword-gold", 85); cat("sword-diamond", 500);
        cat("sword-netherite", 5500); cat("sword-copper", 11); cat("misc", 1);

        // ---- terrain / building ----
        e("DIRT", 1); e("COARSE_DIRT", 1); e("ROOTED_DIRT", 2);
        e("GRASS_BLOCK", 2); e("PODZOL", 2); e("MYCELIUM", 3);
        e("DIRT_PATH", 1); e("MUD", 1); e("MUD_BRICKS", 1.9);
        e("PACKED_MUD", 2); e("CLAY", 2); e("CLAY_BALL", 0.5);
        e("SAND", 0.5); e("RED_SAND", 0.5); e("GRAVEL", 0.5);
        e("COBBLESTONE", 1); e("STONE", 2); e("SMOOTH_STONE", 2);
        e("STONE_BRICKS", 1.9); e("MOSSY_STONE_BRICKS", 2.6);
        e("CRACKED_STONE_BRICKS", 2.6); e("CHISELED_STONE_BRICKS", 2.6);
        e("COBBLED_DEEPSLATE", 1); e("DEEPSLATE", 2);
        e("POLISHED_DEEPSLATE", 1.4); e("DEEPSLATE_BRICKS", 1.9);
        e("DEEPSLATE_TILES", 1.9); e("GRANITE", 1.5); e("DIORITE", 1.5);
        e("ANDESITE", 1.5); e("POLISHED_GRANITE", 2);
        e("POLISHED_DIORITE", 2); e("POLISHED_ANDESITE", 2);
        e("CALCITE", 2); e("TUFF", 1); e("DRIPSTONE_BLOCK", 2);
        e("POINTED_DRIPSTONE", 2); e("OBSIDIAN", 18);
        e("CRYING_OBSIDIAN", 60); e("NETHERRACK", 0.5);
        e("SOUL_SAND", 1); e("SOUL_SOIL", 1); e("BASALT", 1);
        e("SMOOTH_BASALT", 2); e("POLISHED_BASALT", 1.4);
        e("BLACKSTONE", 1); e("POLISHED_BLACKSTONE", 1.4);
        e("POLISHED_BLACKSTONE_BRICKS", 1.9); e("GILDED_BLACKSTONE", 20);
        e("END_STONE", 2); e("END_STONE_BRICKS", 1.9); e("PURPUR_BLOCK", 5);
        e("PURPUR_PILLAR", 5); e("CHORUS_PLANT", 5); e("CHORUS_FLOWER", 8);
        e("MAGMA_BLOCK", 8); e("GLOWSTONE", 14); e("GLOWSTONE_DUST", 4);
        e("SEA_LANTERN", 25); e("PRISMARINE", 15);
        e("PRISMARINE_BRICKS", 15); e("DARK_PRISMARINE", 20);
        e("ICE", 2); e("PACKED_ICE", 8); e("BLUE_ICE", 30);
        e("SNOWBALL", 0.25); e("SNOW_BLOCK", 1); e("SNOW", 0.25);
        e("BRICKS", 11); e("BRICK", 3); e("RESIN_BLOCK", 8.5);
        e("RESIN_CLUMP", 1); e("RESIN_BRICKS", 0.9); e("LEAF_LITTER", 0.4);
        e("IRON_CHAIN", 25); e("NETHER_BRICKS", 5.5);
        e("NETHER_BRICK", 1.5); e("RED_NETHER_BRICKS", 8);
        e("QUARTZ_BLOCK", 45); e("SMOOTH_QUARTZ", 45);
        e("CHISELED_QUARTZ_BLOCK", 45); e("QUARTZ_PILLAR", 45);
        e("QUARTZ_BRICKS", 45); e("AMETHYST_BLOCK", 55);
        e("BUDDING_AMETHYST", 100); e("SCULK", 5);
        e("SCULK_VEIN", 3); e("SCULK_CATALYST", 100);
        e("SCULK_SHRIEKER", 150); e("SCULK_SENSOR", 80);
        e("CALIBRATED_SCULK_SENSOR", 120); e("MOSS_BLOCK", 3);
        e("MOSS_CARPET", 1); e("HANGING_ROOTS", 2); e("SPORE_BLOSSOM", 20);
        e("BIG_DRIPLEAF", 5); e("SMALL_DRIPLEAF", 4); e("AZALEA", 4);
        e("FLOWERING_AZALEA", 6); e("LILY_PAD", 3); e("VINE", 1);
        e("GLOW_LICHEN", 3); e("FERN", 1); e("LARGE_FERN", 1);
        e("GRASS", 0.5); e("SHORT_GRASS", 0.5); e("TALL_GRASS", 0.5);
        e("DEAD_BUSH", 0.5); e("SEAGRASS", 0.5); e("KELP", 0.5);
        e("DRIED_KELP", 1); e("DRIED_KELP_BLOCK", 8);
        e("BAMBOO", 1); e("BAMBOO_BLOCK", 8); e("CACTUS", 2);
        e("SUGAR_CANE", 3); e("COBWEB", 10);

        // ---- wood products (craft-safe fractions) ----
        e("STICK", 0.25); e("BOWL", 0.5); e("CHEST", 3);
        e("TRAPPED_CHEST", 10); e("BARREL", 3);
        e("CRAFTING_TABLE", 2); e("FURNACE", 6); e("BLAST_FURNACE", 80);
        e("SMOKER", 15); e("CAMPFIRE", 10); e("SOUL_CAMPFIRE", 10);
        e("BOOKSHELF", 35); e("CHISELED_BOOKSHELF", 4);
        e("LECTERN", 30); e("COMPOSTER", 1.5); e("BEEHIVE", 20);
        e("BEE_NEST", 60); e("HONEYCOMB", 6); e("HONEY_BOTTLE", 8);
        e("HONEY_BLOCK", 30); e("HONEYCOMB_BLOCK", 20);
        e("LADDER", 0.5); e("SCAFFOLDING", 1.4); e("ITEM_FRAME", 7);
        e("GLOW_ITEM_FRAME", 12); e("PAINTING", 4.5);
        e("ARMOR_STAND", 1.5); e("JUKEBOX", 60); e("NOTE_BLOCK", 8.5);
        e("DAYLIGHT_DETECTOR", 40); e("TARGET", 15);
        e("BELL", 500); e("LANTERN", 12); e("SOUL_LANTERN", 14);
        e("TORCH", 1); e("SOUL_TORCH", 1.5); e("REDSTONE_TORCH", 4);
        e("END_ROD", 13); e("LIGHTNING_ROD", 15);
        e("CHAIN", 20); e("IRON_BARS", 8); e("GRINDSTONE", 1.8);
        e("STONECUTTER", 27); e("LOOM", 6.5); e("CARTOGRAPHY_TABLE", 4.6);
        e("FLETCHING_TABLE", 6); e("SMITHING_TABLE", 45);
        e("ANVIL", 600); e("CHIPPED_ANVIL", 400); e("DAMAGED_ANVIL", 200);
        e("ENCHANTING_TABLE", 600); e("ENDER_CHEST", 180);
        e("BREWING_STAND", 45); e("CAULDRON", 80);
        e("WATER_CAULDRON", 80); e("LAVA_CAULDRON", 80);
        e("POWDER_SNOW_CAULDRON", 80); e("HOPPER", 60);
        e("DROPPER", 8); e("DISPENSER", 19); e("PISTON", 25);
        e("STICKY_PISTON", 35); e("OBSERVER", 27); e("TNT", 30);
        e("RESPAWN_ANCHOR", 380); e("LODESTONE", 41); // <=0.95*(8 chiseled+iron)=41.61
        e("BEACON", 3000); e("CONDUIT", 1200); e("END_CRYSTAL", 150);
        e("DRAGON_EGG", 25000); e("SHULKER_BOX", 1400);
        e("BUNDLE", 4.5); e("DECORATED_POT", 11); e("FLOWER_POT", 8);
        e("CRAFTER", 100);

        // ---- ores, ingots, gems ----
        e("COAL", 4); e("CHARCOAL", 3); e("COAL_BLOCK", 34);
        e("COAL_ORE", 6); e("DEEPSLATE_COAL_ORE", 6);
        e("IRON_INGOT", 23); e("IRON_NUGGET", 2.25);
        e("RAW_IRON", 15); e("IRON_BLOCK", 195); e("RAW_IRON_BLOCK", 128);
        e("IRON_ORE", 18); e("DEEPSLATE_IRON_ORE", 18);
        e("GOLD_INGOT", 47); e("GOLD_NUGGET", 4.5);
        e("RAW_GOLD", 30); e("GOLD_BLOCK", 400); e("RAW_GOLD_BLOCK", 255);
        e("GOLD_ORE", 40); e("DEEPSLATE_GOLD_ORE", 40);
        e("NETHER_GOLD_ORE", 12); e("GILDED_BLACKSTONE", 20);
        e("COPPER_INGOT", 6); e("RAW_COPPER", 2);
        e("COPPER_BLOCK", 50); e("RAW_COPPER_BLOCK", 17);
        e("COPPER_ORE", 4); e("DEEPSLATE_COPPER_ORE", 4);
        e("DIAMOND", 280); e("DIAMOND_BLOCK", 2350);
        e("DIAMOND_ORE", 300); e("DEEPSLATE_DIAMOND_ORE", 300);
        e("EMERALD", 190); e("EMERALD_BLOCK", 1600);
        e("EMERALD_ORE", 200); e("DEEPSLATE_EMERALD_ORE", 200);
        e("LAPIS_LAZULI", 8); e("LAPIS_BLOCK", 68);
        e("LAPIS_ORE", 30); e("DEEPSLATE_LAPIS_ORE", 30);
        e("REDSTONE", 6); e("REDSTONE_BLOCK", 50);
        e("REDSTONE_ORE", 20); e("DEEPSLATE_REDSTONE_ORE", 20);
        e("QUARTZ", 12); e("NETHER_QUARTZ_ORE", 14);
        e("AMETHYST_SHARD", 15); e("ECHO_SHARD", 400);
        e("ANCIENT_DEBRIS", 1500); e("NETHERITE_SCRAP", 1450);
        e("NETHERITE_INGOT", 5625); e("NETHERITE_BLOCK", 48000);
        e("NETHERITE_UPGRADE_SMITHING_TEMPLATE", 1000);
        e("FLINT", 2); e("NETHER_STAR", 4000);
        e("HEART_OF_THE_SEA", 1000); e("NAUTILUS_SHELL", 250);
        e("HEAVY_CORE", 4000); e("BREEZE_ROD", 150);
        e("WIND_CHARGE", 15); e("TRIAL_KEY", 250);
        e("OMINOUS_TRIAL_KEY", 750); e("OMINOUS_BOTTLE", 300);
        e("DISC_FRAGMENT_5", 50); e("GOAT_HORN", 200);

        // ---- mob drops / materials ----
        e("ROTTEN_FLESH", 2); e("BONE", 3); e("BONE_MEAL", 0.9);
        e("BONE_BLOCK", 7.5); e("STRING", 3); e("GUNPOWDER", 8);
        e("SPIDER_EYE", 6); e("FERMENTED_SPIDER_EYE", 12);
        e("SLIME_BALL", 12); e("SLIME_BLOCK", 100);
        e("MAGMA_CREAM", 15); e("GHAST_TEAR", 40);
        e("PRISMARINE_SHARD", 10); e("PRISMARINE_CRYSTALS", 12);
        e("BLAZE_ROD", 45); e("BLAZE_POWDER", 20);
        e("ENDER_PEARL", 34); e("ENDER_EYE", 50);
        e("SHULKER_SHELL", 750); e("PHANTOM_MEMBRANE", 25);
        e("TURTLE_SCUTE", 30); e("ARMADILLO_SCUTE", 15);
        e("LEATHER", 6); e("RABBIT_HIDE", 2); e("RABBIT_FOOT", 40);
        e("FEATHER", 2); e("EGG", 1); e("INK_SAC", 3);
        e("GLOW_INK_SAC", 6); e("WITHER_ROSE", 50);
        e("NETHER_WART", 4); e("NETHER_WART_BLOCK", 34);
        e("WARPED_WART_BLOCK", 10); e("SHROOMLIGHT", 8);
        e("CHORUS_FRUIT", 5); e("POPPED_CHORUS_FRUIT", 8);
        e("DRAGON_BREATH", 100); e("TOTEM_OF_UNDYING", 5625);
        e("ELYTRA", 28125); e("TRIDENT", 2500); e("MACE", 3500);
        e("WITHER_SKELETON_SKULL", 1000); e("SKELETON_SKULL", 200);
        e("ZOMBIE_HEAD", 200); e("CREEPER_HEAD", 200);
        e("DRAGON_HEAD", 5000); e("PIGLIN_HEAD", 300);
        e("PLAYER_HEAD", 200); e("TURTLE_HELMET", 100);
        e("WOLF_ARMOR", 80); e("SNIFFER_EGG", 800);
        e("FROGSPAWN", 100); e("TADPOLE_BUCKET", 60);
        e("AXOLOTL_BUCKET", 100); e("COD_BUCKET", 50);
        e("SALMON_BUCKET", 50); e("TROPICAL_FISH_BUCKET", 60);
        e("PUFFERFISH_BUCKET", 60); e("BUCKET", 25);
        e("WATER_BUCKET", 30); e("LAVA_BUCKET", 30);
        e("MILK_BUCKET", 30); e("POWDER_SNOW_BUCKET", 30);

        // ---- food / crops ----
        e("WHEAT_SEEDS", 0.5); e("BEETROOT_SEEDS", 0.5);
        e("MELON_SEEDS", 0.5); e("PUMPKIN_SEEDS", 0.5);
        e("TORCHFLOWER_SEEDS", 10); e("PITCHER_POD", 10);
        e("WHEAT", 3); e("CARROT", 3); e("POTATO", 3); e("BAKED_POTATO", 5);
        e("BEETROOT", 2); e("BEETROOT_SOUP", 10);
        e("MUSHROOM_STEW", 6); e("RABBIT_STEW", 18);
        e("SUSPICIOUS_STEW", 8); e("BREAD", 3); e("COOKIE", 1);
        e("CAKE", 30); e("PUMPKIN_PIE", 9); e("APPLE", 5);
        e("GOLDEN_APPLE", 340); e("ENCHANTED_GOLDEN_APPLE", 14060);
        e("GOLDEN_CARROT", 23); e("GLISTERING_MELON_SLICE", 35);
        e("MELON_SLICE", 2); e("MELON", 15); e("PUMPKIN", 8);
        e("CARVED_PUMPKIN", 10); e("JACK_O_LANTERN", 12);
        e("SWEET_BERRIES", 2); e("GLOW_BERRIES", 3);
        e("HAY_BLOCK", 25); e("SUGAR", 1); e("COCOA_BEANS", 3);
        e("BEEF", 4); e("COOKED_BEEF", 9); e("PORKCHOP", 4);
        e("COOKED_PORKCHOP", 9); e("CHICKEN", 4); e("COOKED_CHICKEN", 9);
        e("MUTTON", 4); e("COOKED_MUTTON", 9); e("RABBIT", 5);
        e("COOKED_RABBIT", 10); e("COD", 4); e("COOKED_COD", 8);
        e("SALMON", 5); e("COOKED_SALMON", 10);
        e("TROPICAL_FISH", 10); e("PUFFERFISH", 8);
        e("DRIED_KELP", 1); e("HONEY_BOTTLE", 8);
        e("MILK_BUCKET", 30); e("OMINOUS_BOTTLE", 300);

        // ---- gear / tools / misc craftables (craft-safe) ----
        e("BOW", 9); e("CROSSBOW", 35); e("SHIELD", 25);
        e("FISHING_ROD", 6); e("CARROT_ON_A_STICK", 8);
        e("WARPED_FUNGUS_ON_A_STICK", 10); e("FLINT_AND_STEEL", 22);
        e("SHEARS", 40); e("COMPASS", 25); e("RECOVERY_COMPASS", 800);
        e("CLOCK", 40); e("SPYGLASS", 35); e("LEAD", 10);
        e("NAME_TAG", 6); e("SADDLE", 35);
        e("IRON_HORSE_ARMOR", 150); e("GOLDEN_HORSE_ARMOR", 300);
        e("DIAMOND_HORSE_ARMOR", 1750); e("LEATHER_HORSE_ARMOR", 55);
        e("ARROW", 0.9); e("SPECTRAL_ARROW", 3.5); e("TIPPED_ARROW", 5);
        e("PAPER", 2.5); e("BOOK", 12); e("WRITABLE_BOOK", 14);
        e("WRITTEN_BOOK", 14); e("ENCHANTED_BOOK", 100);
        e("MAP", 40); e("FILLED_MAP", 40); e("EXPERIENCE_BOTTLE", 25);
        e("GLASS_BOTTLE", 1); e("POTION", 40); e("SPLASH_POTION", 50);
        e("LINGERING_POTION", 60); e("FIREWORK_ROCKET", 3.3);
        e("FIREWORK_STAR", 10); e("FIRE_CHARGE", 10);
        e("MINECART", 105); e("CHEST_MINECART", 100);
        e("FURNACE_MINECART", 100); e("HOPPER_MINECART", 150);
        e("TNT_MINECART", 125); e("RAIL", 8); e("POWERED_RAIL", 30);
        e("DETECTOR_RAIL", 15); e("ACTIVATOR_RAIL", 15);
        e("TRIPWIRE_HOOK", 8); e("REDSTONE_LAMP", 25);
        e("REPEATER", 12.5); e("COMPARATOR", 19); e("LEVER", 1);
        e("STONE_BUTTON", 0.5); e("OAK_BUTTON", 0.5);
        e("IRON_DOOR", 45); e("COPPER_DOOR", 11);
        e("IRON_TRAPDOOR", 40); e("COPPER_TRAPDOOR", 11);
    }

    public static boolean isExcluded(String materialName) {
        return materialName == null || EXCLUDED.contains(materialName)
                || materialName.endsWith("_WALL_SIGN")
                || materialName.endsWith("_WALL_HANGING_SIGN")
                || materialName.endsWith("_WALL_BANNER")
                || materialName.startsWith("POTTED_")
                || materialName.endsWith("_CANDLE_CAKE")
                || materialName.equals("CANDLE_CAKE");
    }

    /** Category key for a material name (fallback pricing + config). */
    public static String category(String n) {
        if (n == null) return "misc";
        if (n.endsWith("_LOG") || n.endsWith("_WOOD")
                || n.endsWith("_STEM") || n.endsWith("_HYPHAE")
                || n.equals("BAMBOO_BLOCK")) return "wood-log";
        if (n.endsWith("_PLANKS")) return "planks";
        if (n.endsWith("_SAPLING") || n.endsWith("_PROPAGULE")) return "sapling";
        if (n.endsWith("_LEAVES")) return "leaves";
        if (n.endsWith("_SEEDS")) return "seeds";
        if (n.endsWith("_WOOL")) return "wool";
        if (n.endsWith("_CARPET")) return "carpet";
        if (n.endsWith("_DYE")) return "dye";
        if (n.endsWith("_STAINED_GLASS_PANE") || n.equals("GLASS_PANE")) {
            return "glass-pane";
        }
        if (n.endsWith("_STAINED_GLASS") || n.equals("GLASS")
                || n.equals("TINTED_GLASS")) return "glass";
        if (n.endsWith("_SLAB")) return "slab";
        if (n.endsWith("_STAIRS")) return "stairs";
        if (n.endsWith("_FENCE_GATE") || n.endsWith("_FENCE")) return "fence";
        if (n.endsWith("_DOOR")) return "door";
        if (n.endsWith("_TRAPDOOR")) return "trapdoor";
        if (n.endsWith("_BUTTON")) return "button";
        if (n.endsWith("_PRESSURE_PLATE")) return "pressure-plate";
        if (n.endsWith("_SIGN")) return "sign";
        if (n.endsWith("_BED")) return "bed";
        if (n.endsWith("_BANNER")) return "banner";
        if (n.endsWith("_CANDLE")) return "candle";
        if (n.endsWith("_GLAZED_TERRACOTTA")) return "glazed-terracotta";
        if (n.endsWith("_TERRACOTTA") || n.equals("TERRACOTTA")) {
            return "terracotta";
        }
        if (n.endsWith("_CONCRETE_POWDER")) return "concrete-powder";
        if (n.endsWith("_CONCRETE")) return "concrete";
        if (n.endsWith("_BRICKS")) return "brick-block";
        if (n.endsWith("_WALL")) return "wall";
        if (n.startsWith("COPPER_") || n.contains("_COPPER_")) {
            // copper gear prices by tier, not as a copper block
            if (n.endsWith("_SWORD")) return "sword-copper";
            if (n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE")
                    || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")) {
                return "armor-copper";
            }
            if (n.endsWith("_PICKAXE") || n.endsWith("_AXE")
                    || n.endsWith("_SHOVEL") || n.endsWith("_HOE")
                    || n.endsWith("_SPEAR")) return "tool-copper";
        }
        if (isCopperBlockVariant(n)) return "copper";
        if (n.startsWith("MUSIC_DISC_")) return "music-disc";
        if (n.endsWith("_SPAWN_EGG")) return "spawn-egg";
        if (n.endsWith("_SHULKER_BOX")) return "misc"; // explicit base below
        if (n.contains("TULIP") || n.contains("ORCHID") || n.contains("POPPY")
                || n.contains("DAISY") || n.contains("ALLIUM")
                || n.contains("CORNFLOWER") || n.contains("LILY")
                || n.contains("SUNFLOWER") || n.contains("PEONY")
                || n.contains("ROSE") || n.contains("DANDELION")
                || n.contains("AZURE") || n.contains("EYEBLOSSOM")) {
            return "flower";
        }
        if (n.contains("MUSHROOM") || n.endsWith("_FUNGUS")
                || n.equals("WARPED_ROOTS") || n.equals("CRIMSON_ROOTS")) {
            return "mushroom";
        }
        String tier = tierOf(n);
        if (tier != null) {
            if (n.endsWith("_SWORD")) return "sword-" + tier;
            if (n.endsWith("_HELMET") || n.endsWith("_CHESTPLATE")
                    || n.endsWith("_LEGGINGS") || n.endsWith("_BOOTS")) {
                return "armor-" + tier;
            }
            return "tool-" + tier;
        }
        if (n.startsWith("COOKED_")) return "cooked-meat";
        if (n.contains("DEEPSLATE")) return "deepslate";
        if (n.contains("DIRT")) return "dirt";
        if (n.contains("SAND") && !n.contains("SANDSTONE")) return "sand";
        if (n.contains("STONE") || n.contains("GRANITE")
                || n.contains("DIORITE") || n.contains("ANDESITE")
                || n.contains("TUFF") || n.contains("CALCITE")) return "stone";
        if (n.endsWith("_INGOT")) return "ingot";
        if (n.endsWith("_NUGGET")) return "nugget";
        return "misc";
    }

    private static String tierOf(String n) {
        if (n.startsWith("WOODEN_")) return "wood";
        if (n.startsWith("STONE_") && (n.endsWith("_PICKAXE")
                || n.endsWith("_AXE") || n.endsWith("_SHOVEL")
                || n.endsWith("_HOE") || n.endsWith("_SWORD"))) return "stone";
        if (n.startsWith("IRON_")) return "iron";
        if (n.startsWith("GOLDEN_")) return "gold";
        if (n.startsWith("DIAMOND_")) return "diamond";
        if (n.startsWith("NETHERITE_")) return "netherite";
        if (n.startsWith("LEATHER_")) return "leather";
        if (n.startsWith("CHAINMAIL_")) return "chainmail";
        if (n.startsWith("COPPER_")) return "copper";
        return null;
    }

    /** Armor piece factor vs the tier category base (chestplate = 1). */
    private static double armorFactor(String n) {
        if (n.endsWith("_CHESTPLATE")) return 1.0;
        if (n.endsWith("_LEGGINGS")) return 0.875;
        if (n.endsWith("_HELMET")) return 0.625;
        if (n.endsWith("_BOOTS")) return 0.5;
        return 1.0;
    }

    /** Copper block variants (plain/exposed/weathered/oxidized/waxed). */
    private static boolean isCopperBlockVariant(String n) {
        return n.equals("COPPER_BLOCK") || n.equals("WAXED_COPPER_BLOCK")
                || n.endsWith("_COPPER") && !n.contains("CUT")
                && !n.contains("CHISELED") && !n.contains("GRATE")
                && !n.contains("BULB") && !n.contains("BARS")
                && !n.contains("CHAIN") && !n.contains("TORCH")
                && !n.contains("LANTERN") && !n.contains("DOOR")
                && !n.contains("TRAPDOOR") && !n.contains("NUGGET")
                && !n.contains("INGOT") && !n.contains("ORE")
                && !n.contains("GOLEM") && !n.contains("STATUE");
    }

    /**
     * Copper family members that are not blocks: a copper block
     * stonecuts into 4 cut/chiseled/grate, an ingot into 9 nuggets,
     * 6 ingots into 16 bars. Pricing every copper name at block
     * value multiplied value 3.6-67x per conversion (Round 2).
     * -1 = not a copper family member handled here.
     */
    private static long copperFamilyCents(String n) {
        if (!n.contains("COPPER")) return -1L;
        if (n.endsWith("_NUGGET")) return 60L;
        if (n.contains("CUT_COPPER") || n.contains("CHISELED_COPPER")
                || n.contains("COPPER_GRATE")) return 1100L;
        if (n.contains("COPPER_BULB")) return 4000L;
        if (n.equals("COPPER_BARS")) return 200L;
        if (n.equals("COPPER_CHAIN")) return 700L;
        if (n.equals("COPPER_TORCH")) return 110L;
        if (n.equals("COPPER_LANTERN")) return 600L;
        return -1L;
    }

    /**
     * Slab/stairs/wall priced from their parent block (slab x0.47,
     * stairs/wall x0.95) so stonecutting/crafting cannot multiply
     * sell value: 1 block -> 2 slabs, 2 slabs -> 1 chiseled block.
     * A flat slab price made chiseled quartz/copper worth 90x its
     * ingredients (Round 2). -1 = no known parent, use category.
     */
    private static long shapedBlockCents(String n) {
        String suffix = null;
        double factor = 0;
        if (n.endsWith("_SLAB")) { suffix = "_SLAB"; factor = 0.47; }
        else if (n.endsWith("_STAIRS")) { suffix = "_STAIRS"; factor = 0.95; }
        else if (n.endsWith("_WALL")) { suffix = "_WALL"; factor = 0.95; }
        else return -1L;
        String stem = n.substring(0, n.length() - suffix.length());
        // _PLANKS last: QUARTZ_PLANKS/STONE_BRICK_PLANKS do not exist
        // but category() prices any *_PLANKS name, which shadowed the
        // real parent block (quartz slab sold as oak-priced 29).
        // BAMBOO_SLAB/STAIRS craft from BAMBOO_PLANKS (0.60), not
        // BAMBOO_BLOCK (8): planks must win for bamboo or slabs
        // multiply 12.5x (audit 2026-12-29).
        String[] candidates = stem.equals("BAMBOO")
                ? new String[]{stem + "_PLANKS", stem + "_BLOCK", stem}
                : new String[]{stem + "S", stem + "_BLOCK", stem,
                stem + "_PLANKS"};
        for (String cand : candidates) {
            if (EXPLICIT.containsKey(cand)
                    || copperFamilyCents(cand) > 0
                    || !"misc".equals(category(cand))) {
                // Floor, never round up: a wall crafted 6-from-6
                // at x0.95 must not round past the 0.95 craft rule
                // (stone brick wall 181 > 190 x 0.95 = 180.5).
                return Math.max(1L,
                        (long) Math.floor(baseCents(cand) * factor));
            }
        }
        return -1L;
    }

    /**
     * Base value in cents before config category overrides/multiplier,
     * or -1 when excluded/unobtainable.
     */
    public static long baseCents(String materialName) {
        if (isExcluded(materialName)) return -1L;
        Long exact = EXPLICIT.get(materialName);
        if (exact != null) return exact.longValue();
        if (materialName.endsWith("_SHULKER_BOX")) return 140000L;
        if (materialName.contains("CHEST")
                && (materialName.endsWith("_BOAT")
                || materialName.endsWith("_RAFT"))) {
            return 500L;
        }
        if (materialName.endsWith("_BOAT") || materialName.endsWith("_RAFT")) {
            return 200L;
        }
        long shaped = shapedBlockCents(materialName);
        if (shaped > 0) return shaped;
        long copper = copperFamilyCents(materialName);
        if (copper > 0) return copper;
        String cat = category(materialName);
        Long v = CATEGORY.get(cat);
        long cents = v == null ? 100L : v.longValue();
        if (cat.startsWith("armor-")) {
            cents = Math.round(cents * armorFactor(materialName));
        }
        if (cat.startsWith("tool-")) {
            // tool category = 3-material tools (pickaxe/axe);
            // shovel/spear use 1, hoe uses 2
            if (materialName.endsWith("_SHOVEL")
                    || materialName.endsWith("_SPEAR")) {
                cents = Math.round(cents * 0.36);
            } else if (materialName.endsWith("_HOE")) {
                cents = Math.round(cents * 0.68);
            }
        }
        return Math.max(1L, cents);
    }

    public static long categoryDefaultCents(String category) {
        Long v = CATEGORY.get(category);
        return v == null ? -1L : v.longValue();
    }

    public static Set<String> categories() {
        return new HashSet<String>(CATEGORY.keySet());
    }

    /**
     * Durability-scaled cents: full = base, broken = base x minFraction,
     * linear in remaining durability. Non-damageable passes through.
     */
    public static long durabilityCents(long baseCents, int damage,
                                       int maxDurability,
                                       double minFraction) {
        if (baseCents <= 0 || maxDurability <= 0 || damage <= 0) {
            return baseCents;
        }
        double remaining = 1.0 - Math.min(1.0,
                (double) damage / (double) maxDurability);
        double min = Math.max(0.0, Math.min(1.0, minFraction));
        double factor = min + (1.0 - min) * remaining;
        return Math.max(1L, Math.round(baseCents * factor));
    }

    /**
     * Enchant bonus cents: percentPerLevel x total enchant levels,
     * capped at maxPercent of base.
     */
    public static long enchantBonusCents(long baseCents, int totalLevels,
                                         double percentPerLevel,
                                         double maxPercent) {
        if (baseCents <= 0 || totalLevels <= 0 || percentPerLevel <= 0) {
            return 0L;
        }
        double pct = Math.min(Math.max(0.0, maxPercent),
                totalLevels * percentPerLevel);
        return Math.round(baseCents * pct / 100.0);
    }

    /** Format cents as coins: 34000 -> "340", 60 -> "0.6", 225 -> "2.25". */
    public static String formatCents(long cents) {
        long whole = cents / 100;
        long frac = Math.abs(cents % 100);
        if (frac == 0) return String.valueOf(whole);
        if (frac % 10 == 0) return whole + "." + (frac / 10);
        return whole + "." + (frac < 10 ? "0" : "") + frac;
    }

    /**
     * Conversion recipes "OUTPUTxN=INGREDIENTxN,..." used for BOTH the
     * craft-loop audit (crafted sell <= ingredients sell x 0.95) and
     * the conversion-aware payout cap: buying ingredients, crafting,
     * then selling must never profit at any difficulty/boost/discount.
     */
    public static final String[] RECIPES = {
        "OAK_PLANKSx4=OAK_LOGx1", "STICKx4=OAK_PLANKSx2",
        "OAK_SLABx6=OAK_PLANKSx3", "OAK_STAIRSx4=OAK_PLANKSx6",
        "OAK_FENCEx3=OAK_PLANKSx4,STICKx2",
        "OAK_DOORx3=OAK_PLANKSx6", "OAK_TRAPDOORx2=OAK_PLANKSx6",
        "OAK_SIGNx3=OAK_PLANKSx6,STICKx1",
        "WHITE_BEDx1=OAK_PLANKSx3,WHITE_WOOLx3",
        "WHITE_CARPETx3=WHITE_WOOLx2", "CHESTx1=OAK_PLANKSx8",
        "BARRELx1=OAK_PLANKSx6,OAK_SLABx2",
        "CRAFTING_TABLEX1=OAK_PLANKSx4".replace("X1=","x1="),
        "FURNACEx1=COBBLESTONEx8",
        "TORCHx4=COALx1,STICKx1", "BREADx1=WHEATx3",
        "COOKIEx8=WHEATx2,COCOA_BEANSx1",
        "GOLDEN_APPLEx1=GOLD_INGOTx8,APPLEx1",
        "GOLDEN_CARROTx1=GOLD_NUGGETx8,CARROTx1",
        "IRON_BLOCKx1=IRON_INGOTx9", "GOLD_BLOCKx1=GOLD_INGOTx9",
        "DIAMOND_BLOCKx1=DIAMONDx9", "EMERALD_BLOCKx1=EMERALDx9",
        "COPPER_BLOCKx1=COPPER_INGOTx9", "LAPIS_BLOCKx1=LAPIS_LAZULIx9",
        "REDSTONE_BLOCKx1=REDSTONEx9", "COAL_BLOCKx1=COALx9",
        "QUARTZ_BLOCKx1=QUARTZx4", "AMETHYST_BLOCKx1=AMETHYST_SHARDx4",
        "NETHERITE_BLOCKx1=NETHERITE_INGOTx9",
        "HAY_BLOCKx1=WHEATx9", "BONE_BLOCKx1=BONEx9",
        "SLIME_BLOCKx1=SLIME_BALLx9", "MELONx1=MELON_SLICEx9",
        "SUGARx1=SUGAR_CANEx1", "PAPERx3=SUGAR_CANEx3",
        "BOOKx1=PAPERx3,LEATHERx1",
        "BOOKSHELFx1=OAK_PLANKSx6,BOOKx3",
        "ARROWx4=FLINTx1,STICKx1,FEATHERx1",
        "BOWx1=STICKx3,STRINGx3",
        "CROSSBOWx1=STICKx3,STRINGx2,IRON_INGOTx1,TRIPWIRE_HOOKx1",
        "SHIELDx1=OAK_PLANKSx6,IRON_INGOTx1",
        "FISHING_RODx1=STICKx3,STRINGx2",
        "FLINT_AND_STEELx1=IRON_INGOTx1,FLINTx1",
        "SHEARSx1=IRON_INGOTx2", "BUCKETx1=IRON_INGOTx3",
        "ANVILx1=IRON_BLOCKx3,IRON_INGOTx4",
        "ENCHANTING_TABLEX1=DIAMONDx2,OBSIDIANx4,BOOKx1".replace("X1=","x1="),
        "ENDER_CHESTx1=OBSIDIANx8,ENDER_EYEx1",
        "ENDER_EYEx1=ENDER_PEARLx1,BLAZE_POWDERx1",
        "BLAZE_POWDERx2=BLAZE_RODx1", "BONE_MEALx3=BONEx1",
        "SHULKER_BOXx1=SHULKER_SHELLx2,CHESTx1",
        "BEACONx1=GLASSx5,OBSIDIANx3,NETHER_STARx1",
        "LODESTONEx1=CHISELED_STONE_BRICKSx8,IRON_INGOTx1",
        "RESPAWN_ANCHORx1=CRYING_OBSIDIANx6,GLOWSTONEx3",
        "SADDLEX1=LEATHERx3,IRON_INGOTx1".replace("X1=","x1="),
        "NAME_TAGx1=PAPERx1,GOLD_NUGGETx1",
        "IRON_PICKAXEx1=IRON_INGOTx3,STICKx2",
        "DIAMOND_PICKAXEx1=DIAMONDx3,STICKx2",
        "NETHERITE_PICKAXEx1=DIAMOND_PICKAXEx1,NETHERITE_INGOTx1",
        "IRON_CHESTPLATEx1=IRON_INGOTx8",
        "DIAMOND_CHESTPLATEx1=DIAMONDx8",
        "NETHERITE_CHESTPLATEx1=DIAMOND_CHESTPLATEx1,NETHERITE_INGOTx1",
        "NETHERITE_SWORDx1=DIAMOND_SWORDx1,NETHERITE_INGOTx1",
        "MINECARTx1=IRON_INGOTx5", "RAILx16=IRON_INGOTx6,STICKx1",
        "TNTx1=GUNPOWDERx5,SANDx4",
        "PISTONx1=OAK_PLANKSx3,COBBLESTONEx4,IRON_INGOTx1,REDSTONEx1",
        "HOPPERx1=IRON_INGOTx5,CHESTx1",
        "BRICKSx1=BRICKx4", "NETHER_BRICKSx1=NETHER_BRICKx4",
        "GLOWSTONEx1=GLOWSTONE_DUSTx4",
        "ITEM_FRAMEx1=STICKx8,LEATHERx1",
        "PAINTINGx1=STICKx8,WHITE_WOOLx1",
        "BUNDLEX1=LEATHERx1,STRINGx1".replace("X1=","x1="),
        // Stocked-ingredient outputs (audit 2026-12-29): without
        // these, crafting capped stocked materials into an
        // uncapped output multiplied the sell payout (diamond
        // sword 1,750 vs 662 for its 2 capped diamonds).
        "IRON_BARSx16=IRON_INGOTx6",
        "CHAINx1=IRON_NUGGETx2,IRON_INGOTx1",
        "IRON_CHAINx1=IRON_NUGGETx2,IRON_INGOTx1",
        "LANTERNx1=IRON_NUGGETx8,TORCHx1",
        "SOUL_LANTERNx1=IRON_NUGGETx8,SOUL_TORCHx1",
        "CAULDRONx1=IRON_INGOTx7",
        "BLAST_FURNACEx1=IRON_INGOTx5,FURNACEx1,SMOOTH_STONEx3",
        "BREWING_STANDx1=BLAZE_RODx1,COBBLESTONEx3",
        "REDSTONE_TORCHx1=REDSTONEx1,STICKx1",
        "REPEATERx1=REDSTONE_TORCHx2,REDSTONEx1,STONEx3",
        "COMPARATORx1=REDSTONE_TORCHx3,QUARTZx1,STONEx3",
        "OBSERVERx1=COBBLESTONEx6,REDSTONEx2,QUARTZx1",
        "DISPENSERx1=COBBLESTONEx7,BOWx1,REDSTONEx1",
        "DROPPERx1=COBBLESTONEx7,REDSTONEx1",
        "GLISTERING_MELON_SLICEx1=GOLD_NUGGETx8,MELON_SLICEx1",
        "MAGMA_CREAMx1=SLIME_BALLx1,BLAZE_POWDERx1",
        "FIRE_CHARGEx3=GUNPOWDERx1,COALx1,BLAZE_POWDERx1",
        "FIREWORK_ROCKETx3=PAPERx1,GUNPOWDERx1",
        "GLASS_PANEx16=GLASSx6",
        "GLASS_BOTTLEx3=GLASSx3",
        "IRON_TRAPDOORx1=IRON_INGOTx4",
        "COMPASSx1=IRON_INGOTx4,REDSTONEx1",
        "CLOCKx1=GOLD_INGOTx4,REDSTONEx1",
        "POWERED_RAILx6=GOLD_INGOTx6,STICKx1,REDSTONEx1",
        "DETECTOR_RAILx6=IRON_INGOTx6,STONE_PRESSURE_PLATEx1,REDSTONEx1",
        "ACTIVATOR_RAILx6=IRON_INGOTx6,STICKx2,REDSTONE_TORCHx1",
        "CHEST_MINECARTx1=MINECARTx1,CHESTx1",
        "FURNACE_MINECARTx1=MINECARTx1,FURNACEx1",
        "HOPPER_MINECARTx1=MINECARTx1,HOPPERx1",
        "TNT_MINECARTx1=MINECARTx1,TNTx1",
        "REDSTONE_LAMPx1=GLOWSTONEx1,REDSTONEx4",
        "TARGETx1=HAY_BLOCKx1,REDSTONEx4",
        "DAYLIGHT_DETECTORx1=GLASSx3,QUARTZx3,OAK_SLABx3",
        "TRIPWIRE_HOOKx2=IRON_INGOTx1,STICKx1,OAK_PLANKSx1",
        "LEVERx1=STICKx1,COBBLESTONEx1",
        "STONECUTTERx1=IRON_INGOTx1,STONEx3",
        "SMITHING_TABLEx1=OAK_PLANKSx4,IRON_INGOTx2",
        "GRINDSTONEx1=OAK_PLANKSx2,STICKx2,STONE_SLABx1",
        "TRAPPED_CHESTx1=CHESTx1,TRIPWIRE_HOOKx1",
        "JUKEBOXx1=OAK_PLANKSx8,DIAMONDx1",
        "NOTE_BLOCKx1=OAK_PLANKSx8,REDSTONEx1",
        "CAMPFIREx1=STICKx3,COALx1,OAK_LOGx3",
        "SPECTRAL_ARROWx2=ARROWx4,GLOWSTONE_DUSTx4",
        "LIGHT_WEIGHTED_PRESSURE_PLATEx1=GOLD_INGOTx2",
        "HEAVY_WEIGHTED_PRESSURE_PLATEx1=IRON_INGOTx2",
        "STONE_PRESSURE_PLATEx1=STONEx2",
        "ARMOR_STANDx1=STICKx6,SMOOTH_STONE_SLABx1",
        "CRAFTERx1=IRON_INGOTx5,CRAFTING_TABLEx1,REDSTONEx1,DROPPERx1",
        "TURTLE_HELMETx1=TURTLE_SCUTEx5",
        "WOLF_ARMORx1=ARMADILLO_SCUTEx6",
        // Stocked-ingredient outputs (economy audit 2026-12-30):
        // without these, farm-craft-sell at super-easy + Coin
        // Boost multiplied the capped ingredient payout (stone
        // bricks 6.64/unit from 1 capped cobblestone, stripped
        // oak log 10.50 from a 4.14-capped log, smoker 52.50).
        // Stonecutter yields are the cheapest acquisition path.
        "SMOKERx1=FURNACEx1,OAK_LOGx4",
        "COMPOSTERx1=OAK_SLABx7",
        "CHISELED_BOOKSHELFx1=OAK_PLANKSx6,OAK_SLABx3",
        "LADDERx3=STICKx7",
        "STONE_SLABx2=STONEx1",
        "COBBLESTONE_SLABx6=COBBLESTONEx3",
        "STONE_STAIRSx1=STONEx1",
        "COBBLESTONE_STAIRSx1=COBBLESTONEx1",
        "COBBLESTONE_WALLx1=COBBLESTONEx1",
        "STONE_BRICKSx1=STONEx1",
        "STONE_BRICK_SLABx2=STONE_BRICKSx1",
        "STONE_BRICK_STAIRSx1=STONE_BRICKSx1",
        "SMOOTH_STONE_SLABx2=SMOOTH_STONEx1",
        "STONE_BUTTONx1=STONEx1",
        "CARTOGRAPHY_TABLEx1=PAPERx2,OAK_PLANKSx4",
        "LOOMx1=STRINGx2,OAK_PLANKSx2",
        "LECTERNx1=BOOKSHELFx1,OAK_SLABx4",
        "WRITABLE_BOOKx1=BOOKx1,INK_SACx1,FEATHERx1",
        "MAPx1=PAPERx8,COMPASSx1",
        "LEADx2=STRINGx5,SLIME_BALLx1",
        "CARROT_ON_A_STICKx1=FISHING_RODx1,CARROTx1",
    };

    /**
     * Smelting/unpacking conversions: cap-only (processing may add
     * sell value, but buying ingredients to convert and sell is
     * still capped below ingredient cost).
     */
    public static final String[] CONVERSIONS = {
        "STONEx1=COBBLESTONEx1", "GLASSx1=SANDx1",
        "CHARCOALx1=OAK_LOGx1", "IRON_INGOTx9=IRON_BLOCKx1",
        "GOLD_INGOTx9=GOLD_BLOCKx1", "DIAMONDx9=DIAMOND_BLOCKx1",
        "EMERALDx9=EMERALD_BLOCKx1", "COPPER_INGOTx9=COPPER_BLOCKx1",
        "LAPIS_LAZULIx9=LAPIS_BLOCKx1", "REDSTONEx9=REDSTONE_BLOCKx1",
        "COALx9=COAL_BLOCKx1", "QUARTZx4=QUARTZ_BLOCKx1",
        "NETHERITE_INGOTx9=NETHERITE_BLOCKx1",
        "IRON_NUGGETx9=IRON_INGOTx1", "GOLD_NUGGETx9=GOLD_INGOTx1",
        "IRON_INGOTx1=IRON_NUGGETx9", "GOLD_INGOTx1=GOLD_NUGGETx9",
        "WHEATx9=HAY_BLOCKx1", "BONEx9=BONE_BLOCKx1",
        "SLIME_BALLx9=SLIME_BLOCKx1", "MELON_SLICEx9=MELONx1",
        "COOKED_BEEFx1=BEEFx1", "BAKED_POTATOx1=POTATOx1",
        "NETHERITE_INGOTx1=NETHERITE_SCRAPx4,GOLD_INGOTx4",
        "NETHERITE_SCRAPx1=ANCIENT_DEBRISx1",
        // Cap-only: base sell above the 0.95 craft rule, or a
        // marginal conversion (net cost of one more unit).
        "IRON_DOORx3=IRON_INGOTx6",
        "END_RODx4=BLAZE_RODx1,POPPED_CHORUS_FRUITx1",
        "CALIBRATED_SCULK_SENSORx1=SCULK_SENSORx1,AMETHYST_SHARDx3",
        "FERMENTED_SPIDER_EYEx1=SPIDER_EYEx1,SUGARx1,BROWN_MUSHROOMx1",
        "FIREWORK_STARx1=GUNPOWDERx1,RED_DYEx1",
        // Template duplication is net +1 template for 7 diamonds
        // + netherrack (farm-only, no buy-side cost); marginal
        // buy cost = 7 diamonds, cap-only. Including netherrack
        // would make the cost unknown and the cap never bind.
        "NETHERITE_UPGRADE_SMITHING_TEMPLATEx1=DIAMONDx7",
        // Brewing marginal cost: 3 bottles + blaze powder fuel
        // per 3 potions (wart/ingredient are farm-only and add
        // no buy-side cost); splash/lingering marginal = potion.
        "POTIONx3=GLASS_BOTTLEx3,BLAZE_POWDERx1",
        "SPLASH_POTIONx1=POTIONx1",
        "LINGERING_POTIONx1=SPLASH_POTIONx1",
        "TIPPED_ARROWx8=ARROWx8,LINGERING_POTIONx1",
        // Cap-only (economy audit 2026-12-30): smelting/degrading
        // stocked-derived blocks, and marginal conversions whose
        // farm-only ingredient (vine/moss, soul sand/soil, flint)
        // adds no buy-side cost, same shape as the template and
        // potion marginals above.
        "SMOOTH_STONEx1=STONEx1",
        "CRACKED_STONE_BRICKSx1=STONE_BRICKSx1",
        "CHISELED_STONE_BRICKSx1=STONE_BRICKSx1",
        "STONE_BRICK_WALLx1=STONE_BRICKSx1",
        "MOSSY_STONE_BRICKSx1=STONE_BRICKSx1",
        "MOSSY_COBBLESTONEx1=COBBLESTONEx1",
        "BOWLx4=OAK_PLANKSx3",
        "FLETCHING_TABLEx1=OAK_PLANKSx4",
        "CHIPPED_ANVILx1=ANVILx1",
        "DAMAGED_ANVILx1=CHIPPED_ANVILx1",
        "SOUL_TORCHx4=COALx1,STICKx1",
        "SOUL_CAMPFIREx1=STICKx3,OAK_LOGx3",
        "SPYGLASSx1=COPPER_INGOTx2,AMETHYST_SHARDx1",
        "RECOVERY_COMPASSx1=COMPASSx1,ECHO_SHARDx8",
        "LEATHER_HORSE_ARMORx1=LEATHERx7",
        "WARPED_FUNGUS_ON_A_STICKx1=FISHING_RODx1,WARPED_FUNGUSx1",
    };

    /** Recipes producing this material, incl. generic wood variants. */
    public static List<String> recipesFor(String name) {
        List<String> out = new ArrayList<String>();
        for (String[] table : new String[][]{RECIPES, CONVERSIONS}) {
            for (String r : table) {
                String lhs = r.substring(0, r.indexOf('='));
                if (lhs.substring(0, lhs.lastIndexOf('x')).equals(name)) {
                    out.add(r);
                }
            }
        }
        if (name.endsWith("_PLANKS")) {
            String wood = name.substring(0, name.length() - 7);
            out.add(name + "x4=" + wood + "_LOGx1");
            out.add(name + "x4=" + wood + "_STEMx1");
        } else if (name.endsWith("_SLAB")) {
            String base = name.substring(0, name.length() - 5);
            out.add(name + "x6=" + base + "_PLANKSx3");
        } else if (name.endsWith("_STAIRS")) {
            String base = name.substring(0, name.length() - 7);
            out.add(name + "x4=" + base + "_PLANKSx6");
        } else if (name.endsWith("_FENCE_GATE")) {
            String base = name.substring(0, name.length() - 11);
            out.add(name + "x1=" + base + "_PLANKSx2,STICKx4");
        } else if (name.endsWith("_FENCE")) {
            String base = name.substring(0, name.length() - 6);
            out.add(name + "x3=" + base + "_PLANKSx4,STICKx2");
        } else if (name.endsWith("_DOOR") && !name.startsWith("IRON")
                && !name.startsWith("COPPER")) {
            String base = name.substring(0, name.length() - 5);
            out.add(name + "x3=" + base + "_PLANKSx6");
        } else if (name.endsWith("_TRAPDOOR")
                && !name.startsWith("IRON") && !name.startsWith("COPPER")) {
            String base = name.substring(0, name.length() - 9);
            out.add(name + "x2=" + base + "_PLANKSx6");
        } else if (name.endsWith("_SIGN") && !name.contains("HANGING")) {
            String base = name.substring(0, name.length() - 5);
            out.add(name + "x3=" + base + "_PLANKSx6,STICKx1");
        } else if (name.endsWith("_BOAT")) {
            String base = name.substring(0, name.length() - 5);
            out.add(name + "x1=" + base + "_PLANKSx5");
        } else if (name.endsWith("_SHULKER_BOX")) {
            out.add(name + "x1=SHULKER_SHELLx2,CHESTx1");
        } else if (name.endsWith("_BED")) {
            String color = name.substring(0, name.length() - 4);
            out.add(name + "x1=OAK_PLANKSx3," + color + "_WOOLx3");
        } else if (name.endsWith("_CARPET")) {
            String color = name.substring(0, name.length() - 7);
            out.add(name + "x3=" + color + "_WOOLx2");
        }
        // Wood/stripped conversions: stripping a capped log must
        // not launder it into an uncapped stripped log/wood.
        if (name.startsWith("STRIPPED_")
                && (name.endsWith("_LOG") || name.endsWith("_STEM"))) {
            out.add(name + "x1=" + name.substring(9) + "x1");
        } else if (name.startsWith("STRIPPED_")
                && name.endsWith("_WOOD")) {
            out.add(name + "x3=STRIPPED_"
                    + name.substring(9, name.length() - 5) + "_LOGx4");
        } else if (name.startsWith("STRIPPED_")
                && name.endsWith("_HYPHAE")) {
            out.add(name + "x3=STRIPPED_"
                    + name.substring(9, name.length() - 7) + "_STEMx4");
        } else if (name.endsWith("_WOOD")) {
            out.add(name + "x3="
                    + name.substring(0, name.length() - 5) + "_LOGx4");
        } else if (name.endsWith("_HYPHAE")) {
            out.add(name + "x3="
                    + name.substring(0, name.length() - 7) + "_STEMx4");
        }
        // Wooden button / pressure plate from planks.
        String[] woods = {"OAK", "SPRUCE", "BIRCH", "JUNGLE",
                "ACACIA", "DARK_OAK", "MANGROVE", "CHERRY",
                "CRIMSON", "WARPED", "BAMBOO"};
        for (String wood : woods) {
            if (name.equals(wood + "_BUTTON")) {
                out.add(name + "x1=" + wood + "_PLANKSx1");
            } else if (name.equals(wood + "_PRESSURE_PLATE")) {
                out.add(name + "x1=" + wood + "_PLANKSx2");
            } else if (name.equals(wood + "_HANGING_SIGN")) {
                String log = (wood.equals("CRIMSON")
                        || wood.equals("WARPED"))
                        ? "STRIPPED_" + wood + "_STEM"
                        : "STRIPPED_" + wood + "_LOG";
                out.add(name + "x6=CHAINx2," + log + "x2");
            }
        }
        if (name.endsWith("_CHEST_BOAT")) {
            out.add(name + "x1="
                    + name.substring(0, name.length() - 11)
                    + "_BOATx1,CHESTx1");
        } else if (name.endsWith("_CHEST_RAFT")) {
            out.add(name + "x1="
                    + name.substring(0, name.length() - 11)
                    + "_RAFTx1,CHESTx1");
        }
        // Dyeing stocked glass: marginal cap (dye is farm-only),
        // so capped glass cannot multiply through a dye.
        if (name.endsWith("_STAINED_GLASS_PANE")) {
            out.add(name + "x8=GLASS_PANEx8");
        } else if (name.endsWith("_STAINED_GLASS")) {
            out.add(name + "x8=GLASSx8");
        }
        // Non-wood slab/stairs/wall: stonecutter/craft parent path,
        // so stocked-derived parents (mossy stone bricks from
        // cobblestone) cap their shaped children too. Wood shapes
        // keep the plank recipes above (no stonecutter for wood).
        String[] shapedWoods = {"OAK", "SPRUCE", "BIRCH", "JUNGLE",
                "ACACIA", "DARK_OAK", "MANGROVE", "CHERRY", "PALE_OAK",
                "CRIMSON", "WARPED", "BAMBOO"};
        boolean wood = false;
        for (String w : shapedWoods) {
            if (name.startsWith(w + "_")) { wood = true; break; }
        }
        if (!wood) {
            String suffix = null;
            int outCount = 1;
            if (name.endsWith("_SLAB")) { suffix = "_SLAB"; outCount = 2; }
            else if (name.endsWith("_STAIRS")) suffix = "_STAIRS";
            else if (name.endsWith("_WALL")) suffix = "_WALL";
            if (suffix != null) {
                String stem = name.substring(
                        0, name.length() - suffix.length());
                for (String cand : new String[]{stem + "S",
                        stem + "_BLOCK", stem}) {
                    if (EXPLICIT.containsKey(cand)
                            || copperFamilyCents(cand) > 0
                            || !"misc".equals(category(cand))) {
                        out.add(name + "x" + outCount + "="
                                + cand + "x1");
                        break;
                    }
                }
            }
        }
        String gear = gearRecipe(name);
        if (gear != null) out.add(gear);
        return out;
    }

    /**
     * Generic gear recipe (sword/pickaxe/axe/shovel/hoe/armor)
     * for every craftable tier, so the payout cap follows the
     * material: a diamond sword caps from its 2 diamonds, not
     * uncapped at x3.5 worst-case scaling. Netherite gear is
     * the diamond piece + 1 netherite ingot (smithing).
     * Chainmail is not craftable: no recipe, no cap.
     */
    private static String gearRecipe(String name) {
        String[][] tiers = {
            {"WOODEN_", "OAK_PLANKS"}, {"STONE_", "COBBLESTONE"},
            {"COPPER_", "COPPER_INGOT"}, {"IRON_", "IRON_INGOT"},
            {"GOLDEN_", "GOLD_INGOT"}, {"DIAMOND_", "DIAMOND"},
            {"LEATHER_", "LEATHER"}};
        String material = null;
        String piece = null;
        for (String[] tier : tiers) {
            if (name.startsWith(tier[0])) {
                material = tier[1];
                piece = name.substring(tier[0].length());
                break;
            }
        }
        if (name.startsWith("NETHERITE_")) {
            String rest = name.substring("NETHERITE_".length());
            if (isGearPiece(rest)) {
                return name + "x1=DIAMOND_" + rest
                        + "x1,NETHERITE_INGOTx1";
            }
            return null;
        }
        if (material == null || piece == null) return null;
        if (piece.equals("SWORD")) {
            return name + "x1=" + material + "x2,STICKx1";
        }
        if (piece.equals("PICKAXE") || piece.equals("AXE")) {
            return name + "x1=" + material + "x3,STICKx2";
        }
        if (piece.equals("SHOVEL")) {
            return name + "x1=" + material + "x1,STICKx2";
        }
        if (piece.equals("HOE")) {
            return name + "x1=" + material + "x2,STICKx2";
        }
        if (piece.equals("HELMET")) return name + "x1=" + material + "x5";
        if (piece.equals("CHESTPLATE")) {
            return name + "x1=" + material + "x8";
        }
        if (piece.equals("LEGGINGS")) {
            return name + "x1=" + material + "x7";
        }
        if (piece.equals("BOOTS")) return name + "x1=" + material + "x4";
        return null;
    }

    private static boolean isGearPiece(String piece) {
        return piece.equals("SWORD") || piece.equals("PICKAXE")
                || piece.equals("AXE") || piece.equals("SHOVEL")
                || piece.equals("HOE") || piece.equals("HELMET")
                || piece.equals("CHESTPLATE") || piece.equals("LEGGINGS")
                || piece.equals("BOOTS");
    }

    private static String[] splitCount(String part) {
        int x = part.lastIndexOf('x');
        return new String[]{part.substring(0, x), part.substring(x + 1)};
    }

    /**
     * Cheapest buy-side acquisition cost of one unit in cents: shop buy
     * price, or crafting/smelting from acquirable ingredients,
     * whichever is cheaper. -1 when some ingredient cannot be bought
     * or crafted from bought stock (farm-only: no buy loop exists).
     * buyCents maps material name -> effective buy price in cents.
     */
    public static long acquisitionCostCents(String name,
            Map<String, Long> buyCents, java.util.Set<String> visiting) {
        if (name == null || visiting.contains(name)) return -1L;
        long best = -1L;
        Long buy = buyCents.get(name);
        if (buy != null) best = buy.longValue();
        visiting.add(name);
        for (String recipe : recipesFor(name)) {
            String[] sides = recipe.split("=");
            long outCount = Long.parseLong(splitCount(sides[0])[1]);
            long total = 0L;
            boolean known = true;
            for (String part : sides[1].split(",")) {
                String[] nc = splitCount(part);
                long unit = acquisitionCostCents(nc[0], buyCents, visiting);
                if (unit < 0) { known = false; break; }
                total += unit * Long.parseLong(nc[1]);
            }
            if (known && outCount > 0) {
                // Never floor a positive cost to 0: a 0 cost reads
                // as uncapped in capCentsForCost.
                long perUnit = total <= 0 ? 0L
                        : Math.max(1L, total / outCount);
                if (best < 0 || perUnit < best) best = perUnit;
            }
        }
        visiting.remove(name);
        return best;
    }

    /**
     * Payout cap per unit in cents from an acquisition cost: even with
     * max level discount on the buy side and worst market boost on
     * the sell side, payout x (1+market) < cost x (1-discount).
     * An exact-integer cap drops one cent so equality (zero-profit
     * loop) cannot pass the strict arbitrage rule.
     */
    public static long capCentsForCost(long costCentsPerUnit,
                                       double marketPercent,
                                       double discountPercent) {
        if (costCentsPerUnit < 0) return -1L;
        if (costCentsPerUnit == 0) return 0L; // free stock: cap 0
        double cap = costCentsPerUnit
                * (1.0 - discountPercent / 100.0)
                / (1.0 + marketPercent / 100.0);
        long floored = (long) Math.floor(cap + 1e-9);
        if (floored > 0 && Math.abs(cap - floored) < 1e-9) {
            floored--;
        }
        return Math.max(0L, floored);
    }

}
