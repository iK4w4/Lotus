package io.github.ik4w4.lotus.core.config;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.economy.EconomyProvider;
import io.github.ik4w4.lotus.core.gui.MenuLayout;
import io.github.ik4w4.lotus.core.level.LevelCurve;
import io.github.ik4w4.lotus.core.util.Validate;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Validated, immutable snapshot of config.yml. Built at enable and on
 * every /lotus reload; commands and the GUI read the current snapshot
 * from the plugin, so reloads apply live.
 *
 * Every value is type- and range-checked. A bad value logs one WARN
 * naming the exact key path and falls back to a safe default (or the
 * clamped bound) — a broken config can never crash the plugin.
 */
public final class CoreConfig {

    /** One configurable /menu button. Lore lines support {placeholders}. */
    public static final class Button {
        public final int slot;
        public final Material material;
        public final String name;
        public final List<String> lore;
        /** Level button only: lore shown at max level. Null for others. */
        public final List<String> loreMax;

        Button(int slot, Material material, String name,
               List<String> lore, List<String> loreMax) {
            this.slot = slot;
            this.material = material;
            this.name = name;
            this.lore = lore;
            this.loreMax = loreMax;
        }
    }

    private final Logger logger;
    private final FileConfiguration config;

    public final String storageFile;

    public final boolean featureMenu;
    public final boolean featureBalance;
    public final boolean featurePay;
    public final boolean featureLevel;

    public final String permissionAdmin;
    public final String permissionBalanceOthers;
    public final String permissionLevelOthers;
    public final String permissionUse;
    /** One-time LuckPerms preset groups on enable (marker-guarded). */
    public final boolean permissionsAutoSetup;
    /**
     * Explicit opt-in: grant a newly created LuckPerms owner group
     * the {@code *} wildcard. Default false - owner gets the Lotus
     * admin nodes only. Existing groups are never overwritten, so
     * this only matters before the preset first runs.
     */
    public final boolean permissionsOwnerWildcard;
    /** Short top-level aliases (/menu /balance /pay /level) on/off. */
    public final boolean shortAliases;

    /** Effective difficulty: preset table + config overrides/custom. */
    public final Difficulty difficulty;

    /** Server profile id (profile.current); unknown = custom. */
    public final String profile;
    /** Setup wizard finished (setup.completed). */
    public final boolean setupCompleted;
    /** Prompt admins with the wizard until setup completes. */
    public final boolean setupPrompt;

    public final boolean integrationPlaceholderApi;
    public final boolean integrationVault;

    /** economy.provider: lotus (default) or vault-external. */
    public final EconomyProvider economyProvider;
    public final String currencyName;
    public final String currencyNameSingular;
    public final long startingBalance;

    /**
     * Starting balance scaled by difficulty coins (super-easy
     * 2,000, easy 1,500, normal 1,000, hard 750 at default):
     * new-player purchasing power tracks the preset. Existing
     * balances never change.
     */
    public long scaledStartingBalance() {
        return startingBalance <= 0 ? startingBalance
                : Difficulty.scale(startingBalance, difficulty.coins);
    }
    public final long maxBalance;
    public final int payTaxBasisPoints;
    public final long payMinAmount;
    public final long payMaxAmount;
    public final int payCooldownSeconds;

    public final LevelCurve curve;
    public final int telekinesisUnlockLevel;
    public final int progressBarWidth;
    public final String progressBarFilled, progressBarEmpty;
    public final String levelGuiTitle;
    public final Material levelGuiFiller, levelGuiChecker, levelGuiCorner, levelGuiHeader,
            levelGuiClaimed, levelGuiNext, levelGuiLocked, levelGuiMilestone,
            levelGuiMilestoneClaimed;

    public final String menuTitle;
    /** Border material (gui.menu.filler-material, black). */
    public final Material menuFiller;
    /** Uniform inner fill (gui.menu.checker-material, dark gray). */
    public final Material menuChecker;
    public final Material menuCorner;
    /** Card icon when its module plugin is absent (gray). */
    public final Material menuMissing;
    public final Set<String> menuWorldBlacklist;
    /** Hub cards by MenuLayout id (gui.menu.cards.<id>.*). */
    public final Map<String, Button> menuCards;
    public final Button buttonProfile;
    public final Button buttonPurse;
    public final Button buttonCommands;
    public final Button buttonDifficulty;

    /** Null sound = silent (config "none" or empty). */
    public final Sound soundMenuOpen;
    public final Sound soundMenuClick;
    public final Sound soundMenuDenied;
    public final Sound soundPaySent;
    public final Sound soundPayReceived;
    public final float soundVolume;
    public final float soundPitch;

    /** Level-up celebration (config celebration.*). */
    public final boolean celebrationEnabled;
    public final boolean celebrationBroadcast;
    public final boolean celebrationMilestoneBroadcast;
    public final boolean celebrationTitle;
    public final boolean celebrationActionbar;
    public final boolean celebrationParticles;
    public final Sound celebrationSound;
    public final Particle celebrationParticle;
    public final int celebrationParticleCount;
    public final List<Integer> celebrationMilestones;

    public CoreConfig(Logger logger, FileConfiguration config) {
        this.logger = logger;
        this.config = config;

        String file = str("storage.file", "lotus.db");
        if (!Validate.isSafeFileName(file)) {
            warn("storage.file", file, "lotus.db (plain file name only)");
            file = "lotus.db";
        }
        this.storageFile = file.trim();

        this.featureMenu = bool("features.menu", true);
        this.featureBalance = bool("features.balance", true);
        this.featurePay = bool("features.pay", true);
        this.featureLevel = bool("features.level", true);

        this.permissionAdmin = permission("permissions.admin", "lotus.admin");
        this.permissionBalanceOthers =
                permission("permissions.balance-others", "lotus.balance.others");
        String useNode = permission("permissions.use", "lotus.use");
        if (useNode.equalsIgnoreCase(this.permissionAdmin)) {
            warn("permissions.use", useNode + " (= permissions.admin)",
                    "lotus.use");
            useNode = "lotus.use";
        }
        this.permissionUse = useNode;
        this.permissionLevelOthers =
                permission("permissions.level-others", "lotus.level.others");
        this.permissionsAutoSetup = bool("permissions.auto-setup", true);
        this.permissionsOwnerWildcard =
                bool("permissions.owner-wildcard", false);
        this.shortAliases = bool("commands.short-aliases", true);

        this.difficulty = difficulty();
        io.github.ik4w4.lotus.core.api.ServerProfile parsedProfile =
                io.github.ik4w4.lotus.core.api.ServerProfile.byId(
                        str("profile.current", "custom"));
        this.profile = parsedProfile == null ? "custom" : parsedProfile.id;
        this.setupCompleted = bool("setup.completed", false);
        this.setupPrompt = bool("setup.prompt-admins", true);

        this.integrationPlaceholderApi = bool("integrations.placeholderapi", true);
        this.integrationVault = bool("integrations.vault", true);

        String providerRaw = str("economy.provider", "lotus");
        EconomyProvider provider = EconomyProvider.parse(providerRaw);
        if (provider == null) {
            warn("economy.provider", String.valueOf(providerRaw),
                    "lotus (lotus or vault-external)");
            provider = EconomyProvider.LOTUS;
        }
        this.economyProvider = provider;
        this.currencyName = Validate.nonBlank(
                str("economy.currency-name", "Coins"), "Coins");
        String singular = str("economy.currency-name-singular", "");
        this.currencyNameSingular = singular == null || singular.trim().isEmpty()
                ? this.currencyName : singular.trim();
        this.startingBalance = longNum("economy.starting-balance", 1000L, 0L,
                CoinMath.DEFAULT_MAX_BALANCE);
        this.maxBalance = longNum("economy.max-balance",
                CoinMath.DEFAULT_MAX_BALANCE, 0L, Long.MAX_VALUE);
        if (this.maxBalance > 0L && this.maxBalance < this.startingBalance) {
            logger.warning("config economy.max-balance (" + this.maxBalance
                    + ") is below economy.starting-balance (" + this.startingBalance
                    + "); new players will start over the cap.");
        }
        double taxPercent = doubleNum("economy.pay.tax-percent", 0.0, 0.0, 90.0);
        this.payTaxBasisPoints = (int) Math.round(taxPercent * 100.0);
        this.payMinAmount = longNum("economy.pay.min-amount", 1L, 1L,
                CoinMath.DEFAULT_MAX_BALANCE);
        long payMax = longNum("economy.pay.max-amount", 0L, 0L, Long.MAX_VALUE);
        if (payMax > 0L && payMax < this.payMinAmount) {
            warn("economy.pay.max-amount", Long.toString(payMax),
                    "0 = unlimited (below min-amount)");
            payMax = 0L;
        }
        this.payMaxAmount = payMax;
        this.payCooldownSeconds = intNum("economy.pay.cooldown-seconds", 0, 0, 86400);

        int maxLevel = intNum("level.max-level", 120, 2, 1000);
        double xpBase = doubleNum("level.xp.base", 40.0, 0.0, 1000000.0);
        double xpLinear = doubleNum("level.xp.linear", 18.0, 0.0, 100000.0);
        double xpQuad = doubleNum("level.xp.quad", 1.2, 0.0, 10000.0);
        boolean prizeEnabled = bool("level.prize.enabled", true);
        double prizeBase = doubleNum("level.prize.base", 100.0, 0.0, 1000000.0);
        double prizeLinear = doubleNum("level.prize.linear", 15.0, 0.0, 100000.0);
        double prizeQuad = doubleNum("level.prize.quad", 1.0, 0.0, 10000.0);
        double prizeCubic = doubleNum("level.prize.cubic", 0.015, 0.0, 100.0);
        boolean discountEnabled = bool("level.discount.enabled", true);
        double discountPer = doubleNum("level.discount.per-level", 0.15, 0.0, 100.0);
        double discountCap = doubleNum("level.discount.cap", 15.0, 0.0, 100.0);
        // Milestone bonus table level.prize.milestone-bonus
        // {level: coins}; absent = built-in defaults, present
        // (even empty) = exactly that table. prize.enabled false
        // disables curve prize and bonuses together.
        java.util.Map<Integer, Long> milestoneBonus =
                LevelCurve.defaultMilestoneBonus();
        org.bukkit.configuration.ConfigurationSection bonusSec =
                config.getConfigurationSection(
                        "level.prize.milestone-bonus");
        if (bonusSec != null) {
            milestoneBonus = new java.util.LinkedHashMap<Integer, Long>();
            for (String key : bonusSec.getKeys(false)) {
                try {
                    int lv = Integer.parseInt(key.trim());
                    long coins = bonusSec.getLong(key, 0L);
                    if (lv >= 2 && lv <= maxLevel && coins > 0L
                            && coins <= 100000000L) {
                        milestoneBonus.put(lv, coins);
                    } else {
                        warn("level.prize.milestone-bonus." + key,
                                Long.toString(coins), "skipped");
                    }
                } catch (NumberFormatException e) {
                    warn("level.prize.milestone-bonus." + key, key,
                            "skipped (level must be a number)");
                }
            }
        }
        this.curve = new LevelCurve(maxLevel, xpBase, xpLinear, xpQuad,
                prizeEnabled ? prizeBase : 0.0,
                prizeEnabled ? prizeLinear : 0.0,
                prizeEnabled ? prizeQuad : 0.0,
                prizeEnabled ? prizeCubic : 0.0,
                discountEnabled ? discountPer : 0.0,
                discountEnabled ? discountCap : 0.0,
                prizeEnabled ? milestoneBonus
                        : java.util.Collections.<Integer, Long>emptyMap());
        this.telekinesisUnlockLevel = intNum(
                "level.telekinesis-unlock-level", 6, 1, maxLevel);
        this.progressBarWidth = intNum("level.progress-bar-width", 20, 1, 22);
        this.progressBarFilled = barChar("level.progress-bar-filled", "|");
        this.progressBarEmpty = barChar("level.progress-bar-empty", "-");
        this.levelGuiTitle = str("gui.level.title", "&d&l\u2726 Level Roadmap &7(Page {page}/{pages})");
        this.levelGuiFiller = material("gui.level.filler-material", Material.BLACK_STAINED_GLASS_PANE);
        this.levelGuiChecker = material("gui.level.checker-material", Material.GRAY_STAINED_GLASS_PANE);
        this.levelGuiCorner = material("gui.level.corner-material", Material.PURPLE_STAINED_GLASS_PANE);
        this.levelGuiHeader = material("gui.level.header-material", Material.ENCHANTED_BOOK);
        this.levelGuiClaimed = material("gui.level.claimed-material", Material.EMERALD);
        this.levelGuiNext = material("gui.level.next-material", Material.GOLD_BLOCK);
        this.levelGuiLocked = material("gui.level.locked-material", Material.COAL);
        this.levelGuiMilestone = material("gui.level.milestone-material", Material.NETHER_STAR);
        this.levelGuiMilestoneClaimed = material("gui.level.milestone-claimed-material", Material.EMERALD_BLOCK);
        // Nav materials are standard (Back/Prev ARROW, page BOOK,
        // Next SPECTRAL_ARROW, Close BARRIER) and have no config
        // keys; legacy gui.level.*-material nav keys are ignored.

        String title = str("gui.menu.title", null);
        if (title == null) {
            // Pre-rework key, still honoured.
            title = str("gui.menu-title", "&d&l✦ Lotus Menu ✦");
        }
        this.menuTitle = title;
        // The hub is always 6 rows / 54 slots (MenuLayout); the old
        // gui.menu.rows + gui.menu.buttons.* keys are ignored, so a
        // stale live config cannot shrink it or revive "(soon)".
        this.menuFiller = material("gui.menu.filler-material",
                Material.BLACK_STAINED_GLASS_PANE);
        this.menuChecker = material("gui.menu.checker-material",
                Material.GRAY_STAINED_GLASS_PANE);
        this.menuCorner = material("gui.menu.corner-material",
                Material.PURPLE_STAINED_GLASS_PANE);
        this.menuMissing = material("gui.menu.missing-material",
                Material.GRAY_DYE);
        this.menuWorldBlacklist = new HashSet<String>();
        for (String world : strList("gui.menu.world-blacklist",
                new ArrayList<String>())) {
            this.menuWorldBlacklist.add(world.trim().toLowerCase());
        }

        Set<Integer> usedSlots = new HashSet<Integer>();
        // Reserve addon-card slots so a configured card/info
        // button can never land on (or be overwritten by) one.
        for (int addonSlot : io.github.ik4w4.lotus.core.api
                .LotusCoreApi.ADDON_CARD_SLOTS) {
            usedSlots.add(Integer.valueOf(addonSlot));
        }
        // Header is always slot 4 (GUI standard): the profile
        // config supplies material/name/lore, never the slot.
        this.buttonProfile = buttonFixed("gui.menu.profile",
                MenuLayout.HEADER_SLOT, usedSlots, Material.PLAYER_HEAD,
                // No Purse line here: the Purse card (slot 38)
                // owns the balance, profile owns Level/progress.
                "&f&l{player}",
                MenuLayout.profileLore("{level}", "{max_level}",
                        "{bar}", "{xp_into}", "{xp_needed}"),
                false);
        this.menuCards = new LinkedHashMap<String, Button>();
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            List<String> lore = card.defaultLore();
            if (card.id.equals("level")) {
                // Shared SkyBlock template, placeholders filled
                // at render (MenuLayout.levelLore, mod-identical).
                lore = MenuLayout.levelLore(card.desc,
                        "{next_level}", "{next_prize}", "{currency}",
                        "{discount}", card.action);
            }
            // Level is the fixed centrepiece (slot 13, SkyBlock
            // root): its config slot is ignored like the header,
            // so an old config (daily 13 / level 14) migrates
            // itself - Daily then falls back to its new default
            // 14. Name/material/lore stay configurable.
            this.menuCards.put(card.id, card.id.equals("level")
                    ? buttonFixed("gui.menu.cards.level",
                            MenuLayout.LEVEL_SLOT, usedSlots,
                            Material.matchMaterial(card.material),
                            card.name, lore, true)
                    : buttonAt("gui.menu.cards." + card.id, card.slot,
                            usedSlots,
                            Material.matchMaterial(card.material),
                            card.name, lore, false));
        }
        this.buttonPurse = buttonAt("gui.menu.info.purse",
                MenuLayout.PURSE_SLOT, usedSlots, Material.GOLD_BLOCK,
                "&6&lPurse",
                MenuLayout.purseLore("{balance}", "{currency}"),
                false);
        // Commands, not a second Level card: Level is card 13
        // only (old gui.menu.info.level keys are ignored).
        this.buttonCommands = buttonAt("gui.menu.info.commands",
                MenuLayout.COMMANDS_SLOT, usedSlots,
                Material.COMMAND_BLOCK, "&d&lCommands",
                MenuLayout.commandsLore(), false);
        this.buttonDifficulty = buttonAt("gui.menu.info.difficulty",
                MenuLayout.DIFFICULTY_SLOT, usedSlots,
                Material.IRON_SWORD,
                "&c&lDifficulty: &f{difficulty}",
                MenuLayout.difficultyLore("{skill_xp_mult}",
                        "{level_xp_mult}", "{coins_mult}",
                        "{shop_price_mult}", "{claim_cost_mult}"),
                false);
        // Close is standard, not themed: slot 53, BARRIER,
        // "&c✖ Close" / "&e▶ Click to close" (MenuGui places it).
        // Legacy gui.menu.close.* keys are ignored so an old config
        // can never revive an arrow Close or move it.
        usedSlots.add(Integer.valueOf(MenuLayout.CLOSE_SLOT));

        this.soundMenuOpen = sound("sounds.menu-open", "UI_BUTTON_CLICK");
        this.soundMenuClick = sound("sounds.menu-click", "UI_BUTTON_CLICK");
        this.soundMenuDenied = sound("sounds.menu-denied",
                "ENTITY_VILLAGER_NO");
        this.soundPaySent = sound("sounds.pay-sent", "ENTITY_EXPERIENCE_ORB_PICKUP");
        this.soundPayReceived = sound("sounds.pay-received", "ENTITY_EXPERIENCE_ORB_PICKUP");
        this.soundVolume = (float) doubleNum("sounds.volume", 0.7, 0.0, 2.0);
        this.soundPitch = (float) doubleNum("sounds.pitch", 1.2, 0.5, 2.0);

        this.celebrationEnabled = bool("celebration.enabled", true);
        this.celebrationBroadcast = bool("celebration.broadcast", true);
        this.celebrationMilestoneBroadcast =
                bool("celebration.milestone-broadcast", true);
        this.celebrationTitle = bool("celebration.title", true);
        this.celebrationActionbar = bool("celebration.actionbar", true);
        this.celebrationParticles = bool("celebration.particles", true);
        this.celebrationSound = sound("celebration.sound",
                "ENTITY_PLAYER_LEVELUP");
        this.celebrationParticle = particle("celebration.particle", "TOTEM");
        this.celebrationParticleCount =
                intNum("celebration.particle-count", 40, 0, 500);
        this.celebrationMilestones = intList("celebration.milestones",
                Arrays.asList(10, 25, 50, 75, 100, 120));
    }

    /** Particle by name, accepting pre/post-rename spellings both tiers. */
    private Particle particle(String key, String defName) {
        String name = str(key, defName);
        if (name == null || name.trim().isEmpty()
                || name.trim().equalsIgnoreCase("none")) {
            return null;
        }
        Particle particle = resolveParticle(name.trim());
        if (particle == null) {
            warn(key, name, defName);
            return resolveParticle(defName);
        }
        return particle;
    }

    static Particle resolveParticle(String name) {
        String upper = name.toUpperCase(java.util.Locale.ROOT)
                .replace('.', '_').replace('-', '_');
        String[] candidates = {upper,
                upper.equals("TOTEM") ? "TOTEM_OF_UNDYING"
                        : upper.equals("TOTEM_OF_UNDYING") ? "TOTEM" : upper,
                upper.equals("VILLAGER_HAPPY") ? "HAPPY_VILLAGER"
                        : upper.equals("HAPPY_VILLAGER") ? "VILLAGER_HAPPY"
                        : upper,
                upper.equals("FIREWORKS_SPARK") ? "FIREWORK"
                        : upper.equals("FIREWORK") ? "FIREWORKS_SPARK" : upper};
        for (String candidate : candidates) {
            try {
                return Particle.valueOf(candidate);
            } catch (IllegalArgumentException e) {
                // Try the next spelling.
            }
        }
        return null;
    }

    private List<Integer> intList(String key, List<Integer> def) {
        if (!config.contains(key)) {
            return new ArrayList<Integer>(def);
        }
        if (!config.isList(key)) {
            warn(key, String.valueOf(config.get(key)), "the default list");
            return new ArrayList<Integer>(def);
        }
        List<Integer> out = new ArrayList<Integer>();
        for (Object entry : config.getList(key)) {
            if (entry instanceof Number) {
                out.add(Integer.valueOf(((Number) entry).intValue()));
            } else if (entry instanceof String
                    && ((String) entry).trim().matches("-?\\d+")) {
                // Defaults-merge may append list entries as strings.
                out.add(Integer.valueOf(((String) entry).trim()));
            } else {
                warn(key, String.valueOf(entry),
                        "skipping the non-number entry");
            }
        }
        return out;
    }

    /**
     * difficulty.preset (default normal) picks the table row in
     * Difficulty.preset; difficulty.presets.<preset>.* overrides single
     * multipliers of the selected preset, and preset "custom" reads
     * difficulty.custom.* instead (defaults 1.0). An unknown preset
     * WARNs and falls back to normal. Every multiplier goes through
     * doubleNum(0.1..10), so out-of-range values WARN and clamp.
     */
    private Difficulty difficulty() {
        String raw = str("difficulty.preset", "normal");
        String name = Difficulty.normalize(raw);
        if (name != null && name.equals("custom")) {
            return new Difficulty("custom",
                    multiplier("difficulty.custom.skill-xp", 1.0),
                    multiplier("difficulty.custom.level-xp", 1.0),
                    multiplier("difficulty.custom.coins", 1.0),
                    multiplier("difficulty.custom.shop-price", 1.0),
                    multiplier("difficulty.custom.claim-cost", 1.0));
        }
        Difficulty base = Difficulty.preset(name);
        if (base == null) {
            warn("difficulty.preset", String.valueOf(raw),
                    "normal (super-easy, easy, normal, hard or custom)");
            base = Difficulty.preset("normal");
        }
        String prefix = "difficulty.presets." + base.preset + ".";
        return new Difficulty(base.preset,
                multiplier(prefix + "skill-xp", base.skillXp),
                multiplier(prefix + "level-xp", base.levelXp),
                multiplier(prefix + "coins", base.coins),
                multiplier(prefix + "shop-price", base.shopPrice),
                multiplier(prefix + "claim-cost", base.claimCost));
    }

    private double multiplier(String key, double def) {
        return doubleNum(key, def,
                Difficulty.MIN_MULTIPLIER, Difficulty.MAX_MULTIPLIER);
    }

    private String barChar(String key, String def) {
        String v = str(key, def);
        if (v == null || v.isEmpty()) { warn(key, String.valueOf(v), def); return def; }
        return v.substring(0, 1);
    }
    /**
     * One menu button from config at base (slot/material/name/lore),
     * falling back to the MenuLayout defaults. loreMax=true also
     * reads base.lore-max (level buttons at max level).
     */
    private Button buttonAt(String base, int defaultSlot,
                            Set<Integer> usedSlots,
                            Material defaultMaterial, String defaultName,
                            List<String> defaultLore, boolean loreMax) {
        int requested = intNum(base + ".slot", defaultSlot, 0,
                MenuLayout.SIZE - 1);
        int slot = MenuLayout.resolveSlot(requested, defaultSlot,
                usedSlots);
        if (slot != requested) {
            logger.warning("config " + base + ".slot (" + requested
                    + ") is a frame/close slot or duplicates another"
                    + " menu button; using slot " + slot + " instead.");
        }
        return buildButton(base, slot, usedSlots, defaultMaterial,
                defaultName, defaultLore, loreMax);
    }

    /** Button pinned to a standard slot (header 4); config slot ignored. */
    private Button buttonFixed(String base, int slot,
                               Set<Integer> usedSlots,
                               Material defaultMaterial, String defaultName,
                               List<String> defaultLore, boolean loreMax) {
        return buildButton(base, slot, usedSlots, defaultMaterial,
                defaultName, defaultLore, loreMax);
    }

    private Button buildButton(String base, int slot,
                               Set<Integer> usedSlots,
                               Material defaultMaterial, String defaultName,
                               List<String> defaultLore, boolean loreMax) {
        usedSlots.add(Integer.valueOf(slot));
        List<String> max = null;
        if (loreMax) {
            max = strList(base + ".lore-max", MenuLayout.levelMaxLore(
                    "{discount}", "&e▶ Click: Level roadmap"));
        }
        return new Button(slot,
                material(base + ".material", defaultMaterial),
                str(base + ".name", defaultName),
                strList(base + ".lore", defaultLore),
                max);
    }

    // ---- typed, validated readers. Each warns with the key path. ----

    private void warn(String key, String value, String used) {
        logger.warning("config " + key + " = '" + value + "' is invalid; using " + used + ".");
    }

    private boolean bool(String key, boolean def) {
        if (!config.contains(key)) {
            return def;
        }
        if (!config.isBoolean(key)) {
            warn(key, String.valueOf(config.get(key)), Boolean.toString(def));
            return def;
        }
        return config.getBoolean(key);
    }

    private String str(String key, String def) {
        if (!config.contains(key)) {
            return def;
        }
        if (!config.isString(key)) {
            warn(key, String.valueOf(config.get(key)), String.valueOf(def));
            return def;
        }
        return config.getString(key);
    }

    /** Nodes that default to true for every player (plugin.yml). */
    private static final java.util.Set<String> PLAYER_NODES =
            new java.util.HashSet<String>(java.util.Arrays.asList(
                    "lotus.player", "lotus.use", "lotus.skills.use",
                    "lotus.shop.use", "lotus.world.use",
                    "lotus.enchants.use", "lotus.chance.use",
                    "lotus.chance.gamble", "lotus.pets.use",
                    "lotus.homes.guest"));

    private String permission(String key, String def) {
        String value = Validate.nonBlank(str(key, def), def);
        if (value.indexOf(' ') >= 0) {
            warn(key, value, def);
            return def;
        }
        // An admin/others node renamed onto a default-true player
        // node would hand admin to every player. Refuse and keep
        // the safe default. (Renaming to an undeclared node is safe:
        // Bukkit defaults undeclared nodes to op-only.)
        boolean adminKey = key.contains("admin")
                || key.contains("others");
        if (adminKey && PLAYER_NODES.contains(
                value.toLowerCase(java.util.Locale.ROOT))) {
            warn(key, value + " (a player node, default true)", def);
            return def;
        }
        return value;
    }

    private long longNum(String key, long def, long min, long max) {
        if (!config.contains(key)) {
            return def;
        }
        Object raw = config.get(key);
        if (!(raw instanceof Number)) {
            warn(key, String.valueOf(raw), Long.toString(def));
            return def;
        }
        long value = ((Number) raw).longValue();
        long clamped = Validate.clampLong(value, min, max);
        if (clamped != value) {
            warn(key, Long.toString(value),
                    clamped + " (allowed " + min + ".." + max + ")");
        }
        return clamped;
    }

    private int intNum(String key, int def, int min, int max) {
        long value = longNum(key, def, min, max);
        return (int) value;
    }

    private double doubleNum(String key, double def, double min, double max) {
        if (!config.contains(key)) {
            return def;
        }
        Object raw = config.get(key);
        if (!(raw instanceof Number)) {
            warn(key, String.valueOf(raw), Double.toString(def));
            return def;
        }
        double value = ((Number) raw).doubleValue();
        double clamped = Validate.clampDouble(value, min, max, def);
        if (clamped != value) {
            warn(key, Double.toString(value),
                    clamped + " (allowed " + min + ".." + max + ")");
        }
        return clamped;
    }

    private List<String> strList(String key, List<String> def) {
        if (!config.contains(key)) {
            return new ArrayList<String>(def);
        }
        if (!config.isList(key)) {
            warn(key, String.valueOf(config.get(key)), "the default list");
            return new ArrayList<String>(def);
        }
        List<String> out = new ArrayList<String>();
        for (Object entry : config.getList(key)) {
            if (entry instanceof String) {
                out.add((String) entry);
            } else {
                warn(key, String.valueOf(entry), "skipping the non-text entry");
            }
        }
        return out;
    }

    private Material material(String key, Material def) {
        String name = str(key, def.name());
        Material material = name == null ? null : Material.matchMaterial(name.trim());
        if (material == null || !material.isItem()) {
            warn(key, String.valueOf(name), def.name());
            return def;
        }
        return material;
    }

    /** Sound by Bukkit name; "none"/empty means silent (null). */
    private Sound sound(String key, String defName) {
        String name = str(key, defName);
        if (name == null || name.trim().isEmpty()
                || name.trim().equalsIgnoreCase("none")) {
            return null;
        }
        try {
            return Sound.valueOf(name.trim().toUpperCase().replace('.', '_'));
        } catch (IllegalArgumentException e) {
            warn(key, name, defName);
            return Sound.valueOf(defName);
        }
    }
}
