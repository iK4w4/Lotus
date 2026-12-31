package io.github.ik4w4.lotus.world;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Logger;

/**
 * Validated, immutable snapshot of config.yml. Every value is read once at
 * load/reload; an invalid value logs "WARN key ... using default ..." and
 * falls back, it never throws. The plugin swaps the whole snapshot on
 * reload, so async chat reads a consistent view. Legacy keys keep working:
 * presentation.enabled/chat/sidebar/death-messages and lobby.block-mob-spawn
 * are ANDed with the features.* toggles.
 */
public final class WorldConfig {
    // features
    public final boolean fLobby, fNpc, fClaim, fRtp, fHomes, fBack, fTpa,
            fChat, fTab, fSidebar, fNametag, fDaily, fRules, fCommands,
            fStarterKit, fWelcome, fDeathMessages, fBoss;
    /** commands.short-aliases: short /claim etc beside /lotus claim. */
    public final boolean shortAliases;
    // intervals (ticks)
    public final long sidebarTicks, npcLookTicks, voidTicks, cleanupTicks;
    // lobby
    public final boolean joinToLobby, lobbyOpBypass, voidRescue;
    public final double lobbyRadius, voidRescueY;
    public final String welcomeTitle, welcomeSubtitle,
            welcomeSubtitleNoLobby;
    public final int titleFadeIn, titleStay, titleFadeOut;
    public final List<String> starterKit;
    public final boolean protBreak, protPlace, protInteract, protBucket,
            protPvp, protMobDamage, protExplosions, protPistons, protFluid,
            protFire, protMobSpawn, protHunger, protFall, protItemDrop,
            protItemPickup, protEnvironment;
    // lobby setup wizard: template/palette/hologram/particles/positions
    public final String lobbySpawnConfig;
    public final Map<String, String> lobbyNpcPositions;
    public final double npcRingRadius;
    public final String templateType, templatePalette;
    public final int templateSize, templateDepth, templateMinSize,
            templateMaxSize, templateMaxDepth;
    public final long templateMaxBlocks, schematicMaxBlocks;
    /** Selected palette resolved to validated block material names. */
    public final Map<String, String> templateMaterials;
    /** Every palette (preset + config-defined), role -> material name. */
    public final Map<String, Map<String, String>> templatePalettes;
    /** All palette names (shipped presets + config-defined), GUI cycle. */
    public final List<String> paletteNames;
    public final List<String> guiMaterials;
    public final boolean hologramEnabled, particlesEnabled;
    public final double hologramOffsetY, hologramSpacing, particlesRadius,
            particlesSpeed;
    public final int hologramMaxLines, particlesCount;
    public final long particlesIntervalTicks;
    public final String particlesType;
    public final List<String> hologramLines;
    public final int backupMaxBackups;
    // npc
    public final boolean npcLook, npcSurvivalTeleport;
    public final double npcLookRadius;
    public final long npcClickCooldownMs;
    public final Map<String, String> npcNames, npcHelmets, npcCommands;
    public final Set<String> npcTypes;
    // claim
    public final long claimCostPerBlock;
    public final int claimMinSide, claimMaxSide, claimMaxPerPlayer,
            claimRefundPercent, claimPistonBuffer, claimSeparationBuffer,
            claimTrustLimit;
    public final long claimMaxArea;
    public final boolean claimAdminBypass, claimExplosionProtection,
            claimPistonProtection, claimFluidProtection, claimFireProtection,
            claimAutomationProtection, claimPvpAllowed, claimBlockMobSpawn;
    public final Set<String> claimWorldBlacklist;
    // rtp
    public final String rtpWorld;
    public final int rtpRadius, rtpMinRadius, rtpMaxAttempts,
            rtpWarmupSeconds, rtpAvoidPlayersRadius, rtpMaxSlope;
    public final long rtpCooldownSeconds;
    public final boolean rtpCenterOnSpawn, rtpAvoidClaims, rtpAvoidLobby,
            rtpGenerateChunks;
    public final Set<String> rtpBiomeBlacklist, rtpBiomeWhitelist,
            rtpGroundBlacklist, rtpWorldBlacklist;
    // homes / back / tpa
    public final int homesDefaultLimit, homeNameMaxLength;
    public final Map<String, Integer> homeLimits;
    public final Set<String> homesWorldBlacklist;
    public final boolean homesAllowInLobby;
    public final long homeCooldownSeconds, backCooldownSeconds,
            backExpireSeconds, tpaTimeoutSeconds, tpaCooldownSeconds;
    // boss (moved from LotusShop; same config keys/defaults)
    public final String bossTitle;
    public final long bossClickCooldownMs;
    public final Set<String> bossWorldBlacklist;
    public final String bossName;
    public final List<String> bossEntityPreference;
    public final double bossHpBase, bossHpPerExtra, bossRadius,
            bossRewardRadius, bossMinDamagePercent;
    public final long bossCooldownMinutes, bossRewardPool, bossLevelXp;
    public final boolean bossCrateKeyEach;
    // daily
    public final ZoneId dailyZone;
    public final List<Long> dailyRewards;
    public final Map<Integer, Long> dailyRewardsTable;
    // presentation
    public final String chatFormat, tabFormat, nametagFormat, sidebarTitle,
            deathFormat, joinFormat, leaveFormat;
    /**
     * rank-assignments: lowercased player name or UUID -> lowercased
     * rank name. Grants that rank beside the lotus.rank.<name>
     * permission; highest weight held either way wins.
     */
    public final Map<String, String> rankAssignments;
    public final boolean fJoinLeave;
    public final boolean sidebarHideNumbers;
    /** presentation.timezone: sidebar {date}/{time} zone only. */
    public final ZoneId presentationZone;
    public final List<String> tabHeader, tabFooter, sidebarLines, rules;
    // sounds: key -> {name, volume, pitch}
    public final boolean soundsEnabled;
    public final Map<String, String[]> sounds;
    // titles: key -> {title, subtitle}
    public final boolean titlesEnabled;
    public final Map<String, String[]> titles;

    private final Logger log;
    private final FileConfiguration cfg;

    private WorldConfig(FileConfiguration cfg, Logger log) {
        this.cfg = cfg;
        this.log = log;

        boolean presEnabled = bool("presentation.enabled", true);
        fLobby = bool("features.lobby", true);
        fNpc = bool("features.npc", true);
        fClaim = bool("features.claim", true);
        fRtp = bool("features.rtp", true);
        fHomes = bool("features.homes", true);
        fBack = bool("features.back", true);
        fTpa = bool("features.tpa", true);
        fChat = presEnabled && bool("features.chat", true)
                && bool("presentation.chat", true);
        fTab = presEnabled && bool("features.tab", true);
        fSidebar = presEnabled && bool("features.sidebar", true)
                && bool("presentation.sidebar", true);
        fNametag = presEnabled && bool("features.nametag", true)
                && bool("presentation.nametag", true);
        fDaily = bool("features.daily", true);
        fRules = bool("features.rules", true);
        fCommands = bool("features.commands", true);
        fStarterKit = bool("features.starter-kit", true);
        fWelcome = bool("features.welcome", true);
        shortAliases = bool("commands.short-aliases", true);
        fDeathMessages = bool("features.death-messages", true)
                && bool("presentation.death-messages", true);
        fBoss = bool("features.boss", true);

        long legacyRefresh = num("presentation.refresh-ticks", 20, 72000, 40);
        sidebarTicks = num("intervals.sidebar-ticks", 5, 72000, legacyRefresh);
        npcLookTicks = num("intervals.npc-look-ticks", 5, 72000, legacyRefresh);
        voidTicks = num("intervals.void-rescue-ticks", 5, 72000, legacyRefresh);
        cleanupTicks = num("intervals.cleanup-ticks", 20, 72000, 200);

        joinToLobby = bool("lobby.join-to-lobby", true);
        lobbyRadius = dbl("lobby.protection-radius", 0, 10000, 32);
        lobbyOpBypass = bool("lobby.op-bypass", false);
        voidRescue = bool("lobby.void-rescue", true);
        voidRescueY = dbl("lobby.void-rescue-y", -10000, 10000, 0);
        // ONE welcome block (chat, messages.yml lobby.welcome*).
        // Title default blank = off, so join never repeats it;
        // subtitles apply only if an owner sets a title.
        welcomeTitle = str("lobby.welcome-title", "");
        welcomeSubtitle = str("lobby.welcome-subtitle",
                "&fRight-click &a&lSURVIVAL &fto play");
        // Shown instead when no lobby is set: no NPC claim, primary
        // /lotus menu + /lotus rtp forms.
        welcomeSubtitleNoLobby = str("lobby.welcome-subtitle-no-lobby",
                "&e/lotus menu &7\u00b7 &e/lotus rtp &fto play");
        titleFadeIn = (int) num("lobby.welcome-title-fade-in", 0, 200, 10);
        titleStay = (int) num("lobby.welcome-title-stay", 0, 72000, 60);
        titleFadeOut = (int) num("lobby.welcome-title-fade-out", 0, 200, 10);
        starterKit = validatedKit(strList("lobby.starter-kit", defaultKit()));

        protBreak = prot("break", true);
        protPlace = prot("place", true);
        protInteract = prot("interact", true);
        protBucket = prot("bucket", true);
        protPvp = prot("pvp", true);
        protMobDamage = prot("mob-damage", true);
        protExplosions = prot("explosions", true);
        protPistons = prot("pistons", true);
        protFluid = prot("fluid", true);
        protFire = prot("fire", true);
        protMobSpawn = prot("mob-spawn", true)
                && bool("lobby.block-mob-spawn", true);
        protHunger = prot("hunger", false);
        protFall = prot("fall-damage", false);
        protItemDrop = prot("item-drop", false);
        protItemPickup = prot("item-pickup", false);
        protEnvironment = prot("environment-damage", false);

        lobbySpawnConfig = validatedLoc("lobby.spawn",
                str("lobby.spawn", ""));
        lobbyNpcPositions = validatedNpcPositions();
        npcRingRadius = dbl("lobby.npc-ring-radius", 1, 64, 6.0);
        String type = LobbyTemplate.normalize(
                str("lobby.template.type", LobbyTemplate.VOID_ISLAND));
        if (type == null) {
            warn("lobby.template.type",
                    str("lobby.template.type", ""), LobbyTemplate.VOID_ISLAND);
            type = LobbyTemplate.VOID_ISLAND;
        }
        templateType = type;
        int minSize = (int) num("lobby.template.min-size", 1, 64, 4);
        int maxSize = (int) num("lobby.template.max-size", 1, 64, 48);
        if (minSize > maxSize) {
            warn("lobby.template.min-size/lobby.template.max-size",
                    minSize + " > " + maxSize, "4/48");
            minSize = 4; maxSize = 48;
        }
        templateMinSize = minSize;
        templateMaxSize = maxSize;
        templateMaxDepth = (int) num("lobby.template.max-depth", 1, 64, 32);
        templateSize = LobbyTemplate.clamp(
                (int) num("lobby.template.size", 1, 64, 16),
                templateMinSize, templateMaxSize);
        templateDepth = LobbyTemplate.clamp(
                (int) num("lobby.template.depth", 1, 64, 6),
                1, templateMaxDepth);
        templateMaxBlocks = num("lobby.template.max-blocks", 1,
                10000000L, 120000L);
        schematicMaxBlocks = num("lobby.schematic.max-blocks", 1,
                10000000L, 200000L);
        Map<String, Map<String, String>> palettes = validatedPalettes();
        List<String> names = new ArrayList<String>(LobbyTemplate.PALETTES);
        for (String name : palettes.keySet()) {
            if (!names.contains(name)) names.add(name);
        }
        paletteNames = Collections.unmodifiableList(names);
        String palette = str("lobby.template.palette", "lotus")
                .trim().toLowerCase(Locale.ROOT);
        if (!palettes.containsKey(palette)) {
            warn("lobby.template.palette", palette, "lotus");
            palette = "lotus";
        }
        templatePalette = palette;
        templateMaterials = Collections.unmodifiableMap(
                new LinkedHashMap<String, String>(palettes.get(palette)));
        Map<String, Map<String, String>> allPalettes =
                new LinkedHashMap<String, Map<String, String>>();
        for (Map.Entry<String, Map<String, String>> e : palettes.entrySet()) {
            allPalettes.put(e.getKey(), Collections.unmodifiableMap(
                    new LinkedHashMap<String, String>(e.getValue())));
        }
        templatePalettes = Collections.unmodifiableMap(allPalettes);
        guiMaterials = validatedGuiMaterials();
        hologramEnabled = bool("lobby.hologram.enabled", true);
        hologramOffsetY = dbl("lobby.hologram.offset-y", -16, 64, 3.4);
        hologramSpacing = dbl("lobby.hologram.line-spacing", 0.05, 2, 0.28);
        hologramMaxLines = (int) num("lobby.hologram.max-lines", 1, 32, 8);
        List<String> holoLines = strList("lobby.hologram.lines",
                defaultHologramLines());
        if (holoLines.size() > hologramMaxLines) {
            warn("lobby.hologram.lines", holoLines.size() + " lines",
                    "first " + hologramMaxLines);
            holoLines = new ArrayList<String>(
                    holoLines.subList(0, hologramMaxLines));
        }
        hologramLines = Collections.unmodifiableList(
                new ArrayList<String>(holoLines));
        particlesEnabled = bool("lobby.particles.enabled", true);
        String particle = str("lobby.particles.type", "END_ROD")
                .trim().toUpperCase(Locale.ROOT);
        if (!particle.matches("[A-Z0-9_]+")) {
            warn("lobby.particles.type", particle, "END_ROD");
            particle = "END_ROD";
        }
        particlesType = particle;
        particlesIntervalTicks = num("lobby.particles.interval-ticks",
                1, 72000, 20);
        particlesCount = (int) num("lobby.particles.count", 1, 256, 16);
        particlesRadius = dbl("lobby.particles.radius", 0.5, 64, 5.0);
        particlesSpeed = dbl("lobby.particles.speed", 0, 10, 0.01);
        backupMaxBackups = (int) num("lobby.backup.max-backups",
                0, 1000, 10);

        npcLook = bool("npc.look-at-player", true);
        npcLookRadius = dbl("npc.look-radius", 1, 64, 8);
        npcSurvivalTeleport = bool("npc.survival-teleport", false);
        npcClickCooldownMs = num("npc.click-cooldown-ms", 0, 60000, 500);
        npcNames = stringMap("npc.names", defaultNpcNames());
        npcHelmets = validatedHelmets(stringMap("npc.helmets", defaultNpcHelmets()));
        npcCommands = stringMap("npc.commands", defaultNpcCommands());
        Set<String> types = new HashSet<String>();
        types.addAll(npcNames.keySet());
        types.addAll(npcHelmets.keySet());
        types.addAll(npcCommands.keySet());
        types.add("survival");
        npcTypes = Collections.unmodifiableSet(types);

        claimCostPerBlock = num("claim.cost-per-block", 0, 1000000, 1);
        int minSide = (int) num("claim.min-side", 1, 10000, 8);
        int maxSide = (int) num("claim.max-side", 1, 10000, 64);
        if (minSide > maxSide) {
            warn("claim.min-side/claim.max-side",
                    minSide + " > " + maxSide, "8/64");
            minSide = 8; maxSide = 64;
        }
        claimMinSide = minSide;
        claimMaxSide = maxSide;
        claimMaxArea = num("claim.max-area", 1, 100000000L,
                (long) claimMaxSide * claimMaxSide);
        claimMaxPerPlayer = (int) num("claim.max-per-player", 0, 10000, 3);
        claimRefundPercent = (int) num("claim.refund-percent", 0, 100, 50);
        claimPistonBuffer = (int) num("claim.piston-buffer", 0, 64, 16);
        claimSeparationBuffer = (int) num("claim.separation-buffer", 0, 1000, 0);
        claimTrustLimit = (int) num("claim.trust-limit", 0, 10000, 20);
        claimAdminBypass = bool("claim.admin-bypass", true);
        claimExplosionProtection = bool("claim.explosion-protection", true);
        claimPistonProtection = bool("claim.piston-protection", true);
        claimFluidProtection = bool("claim.fluid-protection", true);
        claimFireProtection = bool("claim.fire-protection", true);
        claimAutomationProtection = bool("claim.automation-protection", true);
        claimPvpAllowed = bool("claim.pvp-allowed", true);
        claimBlockMobSpawn = bool("claim.block-mob-spawn", false);
        claimWorldBlacklist = lowerSet(strList("claim.world-blacklist",
                Collections.<String>emptyList()));

        rtpWorld = str("rtp.world", "world");
        int radius = (int) num("rtp.radius", 16, 30000000, 12000);
        int minRadius = (int) num("rtp.min-radius", 0, 30000000, 1000);
        if (minRadius > radius) {
            warn("rtp.min-radius/rtp.radius", minRadius + " > " + radius,
                    "1000/12000");
            minRadius = 1000; radius = 12000;
        }
        rtpRadius = radius;
        rtpMinRadius = minRadius;
        rtpCooldownSeconds = num("rtp.cooldown-seconds", 0, 86400, 60);
        rtpMaxAttempts = (int) num("rtp.max-attempts", 1, 200, 12);
        rtpWarmupSeconds = (int) num("rtp.warmup-seconds", 0, 30, 3);
        rtpAvoidPlayersRadius = (int) num(
                "rtp.avoid-players-radius", 0, 10000, 32);
        rtpMaxSlope = (int) num("rtp.max-slope", 0, 64, 3);
        rtpCenterOnSpawn = bool("rtp.center-on-spawn", true);
        rtpAvoidClaims = bool("rtp.avoid-claims", true);
        rtpAvoidLobby = bool("rtp.avoid-lobby", true);
        rtpGenerateChunks = bool("rtp.generate-chunks", true);
        rtpBiomeBlacklist = upperSet(strList("rtp.biome-blacklist",
                defaultBiomes()));
        rtpBiomeWhitelist = upperSet(strList("rtp.biome-whitelist",
                Collections.<String>emptyList()));
        rtpGroundBlacklist = upperSet(strList("rtp.ground-blacklist",
                defaultGround()));
        rtpWorldBlacklist = lowerSet(strList("rtp.world-blacklist",
                Collections.<String>emptyList()));

        homesDefaultLimit = (int) num("homes.default-limit", 0, 10000, 1);
        homeLimits = validatedHomeLimits();
        homesWorldBlacklist = lowerSet(strList("homes.world-blacklist",
                Collections.<String>emptyList()));
        homesAllowInLobby = bool("homes.allow-in-lobby", false);
        homeNameMaxLength = (int) num("homes.name-max-length", 1, 64, 16);
        homeCooldownSeconds = num("homes.teleport-cooldown-seconds", 0, 86400, 0);
        backCooldownSeconds = num("back.cooldown-seconds", 0, 86400, 60);
        backExpireSeconds = num("back.expire-seconds", 0, 31536000, 0);
        tpaTimeoutSeconds = num("tpa.timeout-seconds", 1, 86400, 60);
        tpaCooldownSeconds = num("tpa.cooldown-seconds", 0, 86400, 0);

        dailyZone = validatedZone("daily.timezone",
                str("daily.timezone", "UTC"), "UTC");
        dailyRewards = validatedRewards();
        dailyRewardsTable = validatedRewardsTable();

        bossTitle = str("gui.titles.boss", "&c&l\u2726 LOTUS BOSS \u2726");
        bossClickCooldownMs = clampNum("gui.click-cooldown-ms",
                0, 5000, 300);
        bossWorldBlacklist = lowerSet(strList("world-blacklists.boss",
                Collections.<String>emptyList()));
        bossName = str("boss.name", "&d&lLotus Warden");
        bossEntityPreference = validatedBossPreference();
        bossHpBase = clampDbl("boss.hp-base", 1.0, 1000000.0, 300.0);
        bossHpPerExtra = clampDbl("boss.hp-per-extra-player",
                0.0, 1000000.0, 0.0);
        bossRadius = clampDbl("boss.radius", 1.0, 1000.0, 32.0);
        bossRewardRadius = clampDbl("boss.reward-radius",
                0.0, 10000.0, 0.0);
        if (cfg.contains("boss.cooldown-minutes")) {
            bossCooldownMinutes = clampNum("boss.cooldown-minutes",
                    0, 60L * 24L * 365L, 20L * 60L);
        } else {
            double hours = clampDbl("boss.cooldown-hours",
                    0.0, 24.0 * 365.0, 20.0);
            bossCooldownMinutes = Math.round(hours * 60.0);
        }
        bossRewardPool = clampNum("boss.reward-pool",
                0, 1000000000000L, 12000L);
        bossCrateKeyEach = bool("boss.crate-key-each", false);
        bossLevelXp = clampNum("boss.level-xp",
                0, 1000000000000L, 0L);
        bossMinDamagePercent = clampDbl("boss.min-damage-percent",
                0.0, 100.0, 1.0);

        fJoinLeave = presEnabled
                && bool("presentation.join-leave-messages", true);
        // One identity everywhere: &b[level] rank-prefix &fName in
        // chat, tab, nametag, join/leave and death; sidebar carries
        // the same level + rank lines.
        joinFormat = str("presentation.join-format",
                "&a+ &b[{level}] {rank} &f{name}");
        leaveFormat = str("presentation.leave-format",
                "&c- &b[{level}] {rank} &f{name}");
        chatFormat = str("presentation.chat-format",
                "&b[{level}] {rank} &f{name}&7: &f{message}");
        tabFormat = str("presentation.tab-format", "&b[{level}] {rank} &f{name}");
        nametagFormat = str("presentation.nametag-format",
                "&b[{level}] {rank} &f{name}");
        rankAssignments = validatedRankAssignments();
        tabHeader = strList("presentation.tab-header",
                Collections.singletonList("&d&l\u2726 LOTUS \u2726"));
        tabFooter = strList("presentation.tab-footer",
                Collections.singletonList("&7Online: &a{online}"));
        sidebarTitle = str("presentation.sidebar-title",
                "&d&l\u2726 LOTUS \u2726");
        sidebarHideNumbers = bool("presentation.sidebar-hide-numbers", true);
        // Sidebar clock zone, separate from daily.timezone (the
        // daily claim day): a Tehran clock must not move claims.
        presentationZone = validatedZone("presentation.timezone",
                str("presentation.timezone", "Asia/Tehran"),
                "Asia/Tehran");
        List<String> lines = strList("presentation.sidebar-lines", defaultSidebar());
        int maxLines = (int) num("presentation.sidebar-max-lines", 1, 15, 15);
        if (lines.size() > maxLines) {
            warn("presentation.sidebar-lines", lines.size() + " lines",
                    "first " + maxLines);
            lines = new ArrayList<String>(lines.subList(0, maxLines));
        }
        sidebarLines = lines;
        deathFormat = str("presentation.death-format",
                "&c\u2620 &b[{level}] {rank} &f{name} &7\u00b7 &f{detail}");
        rules = strList("rules", Collections.<String>emptyList());

        soundsEnabled = bool("sounds.enabled", true);
        sounds = validatedSounds();
        titlesEnabled = bool("titles.enabled", true);
        titles = validatedTitles();
    }

    public static WorldConfig load(FileConfiguration cfg, Logger log) {
        return new WorldConfig(cfg, log);
    }

    // ---- typed readers: WARN key + default, never throw ----

    private void warn(String key, String got, String used) {
        log.warning("LotusWorld config: invalid '" + key + "' (" + got
                + "), using default " + used + ".");
    }

    private boolean bool(String key, boolean def) {
        Object raw = cfg.get(key);
        if (raw != null && !(raw instanceof Boolean)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
        }
        return WorldMath.boolValue(raw, def);
    }

    private long num(String key, long min, long max, long def) {
        Object raw = cfg.get(key);
        if (WorldMath.isInvalidNumber(raw, min, max)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
        }
        return WorldMath.longInRange(raw, min, max, def);
    }

    private double dbl(String key, double min, double max, double def) {
        Object raw = cfg.get(key);
        if (WorldMath.isInvalidNumber(raw, min, max)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
        }
        return WorldMath.doubleInRange(raw, min, max, def);
    }

    /**
     * Boss numeric readers keep the old LotusShop clamp semantics:
     * a numeric value outside [min,max] is clamped (WARN), a
     * non-numeric value falls back to the default (WARN).
     */
    private long clampNum(String key, long min, long max, long def) {
        Object raw = cfg.get(key);
        if (raw == null) return def;
        if (!(raw instanceof Number)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
            return def;
        }
        long v = ((Number) raw).longValue();
        long clamped = Math.max(min, Math.min(max, v));
        if (clamped != v) {
            warn(key, String.valueOf(v), "clamped to " + clamped);
        }
        return clamped;
    }

    private double clampDbl(String key, double min, double max,
                            double def) {
        Object raw = cfg.get(key);
        if (raw == null) return def;
        if (!(raw instanceof Number)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
            return def;
        }
        double v = ((Number) raw).doubleValue();
        if (Double.isNaN(v) || Double.isInfinite(v)) {
            warn(key, String.valueOf(raw), String.valueOf(def));
            return def;
        }
        double clamped = Math.max(min, Math.min(max, v));
        if (clamped != v) {
            warn(key, String.valueOf(v), "clamped to " + clamped);
        }
        return clamped;
    }

    /** boss.entity-preference: existing entity types only, in order. */
    private List<String> validatedBossPreference() {
        List<String> def = new ArrayList<String>(Arrays.asList(
                "WARDEN", "WITHER", "ELDER_GUARDIAN"));
        Object raw = cfg.get("boss.entity-preference");
        if (raw == null) return Collections.unmodifiableList(def);
        if (!(raw instanceof List)) {
            warn("boss.entity-preference", String.valueOf(raw),
                    "default " + def);
            return Collections.unmodifiableList(def);
        }
        List<String> pref = new ArrayList<String>();
        for (Object o : (List<?>) raw) {
            String name = String.valueOf(o).trim()
                    .toUpperCase(Locale.ROOT);
            boolean exists;
            try {
                org.bukkit.entity.EntityType.valueOf(name);
                exists = true;
            } catch (IllegalArgumentException e) {
                exists = false;
            }
            if (exists) pref.add(name);
            else warn("boss.entity-preference", name,
                    "skipped (unknown entity on this server version)");
        }
        if (!pref.isEmpty()) {
            return Collections.unmodifiableList(pref);
        }
        warn("boss.entity-preference", String.valueOf(raw),
                "default " + def);
        return Collections.unmodifiableList(def);
    }

    private String str(String key, String def) {
        Object raw = cfg.get(key);
        if (raw != null && !(raw instanceof String)) {
            warn(key, String.valueOf(raw), def);
        }
        return WorldMath.stringValue(raw, def);
    }

    private List<String> strList(String key, List<String> def) {
        Object raw = cfg.get(key);
        if (raw == null) return Collections.unmodifiableList(
                new ArrayList<String>(def));
        if (!(raw instanceof List)) {
            warn(key, String.valueOf(raw), def.toString());
            return Collections.unmodifiableList(new ArrayList<String>(def));
        }
        List<String> out = new ArrayList<String>();
        for (Object o : (List<?>) raw) {
            if (o instanceof String) out.add((String) o);
            else warn(key, String.valueOf(o), "skipped entry");
        }
        return Collections.unmodifiableList(out);
    }

    private boolean prot(String name, boolean def) {
        return bool("lobby.protection." + name, def);
    }

    private Map<String, String> stringMap(String key, Map<String, String> def) {
        ConfigurationSection section = cfg.getConfigurationSection(key);
        if (section == null) {
            if (cfg.get(key) != null) warn(key, String.valueOf(cfg.get(key)),
                    "defaults");
            return Collections.unmodifiableMap(new LinkedHashMap<String, String>(def));
        }
        Map<String, String> out = new LinkedHashMap<String, String>(def);
        for (String k : section.getKeys(false)) {
            Object raw = section.get(k);
            if (raw instanceof String) {
                out.put(k.toLowerCase(Locale.ROOT), (String) raw);
            } else if (raw == null) {
                out.put(k.toLowerCase(Locale.ROOT), "");
            } else {
                warn(key + "." + k, String.valueOf(raw), "skipped entry");
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private Map<String, String> validatedHelmets(Map<String, String> helmets) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> e : helmets.entrySet()) {
            String v = e.getValue();
            if (v == null || v.trim().isEmpty()) {
                out.put(e.getKey(), "");
            } else if (Material.matchMaterial(v.trim()) == null
                    || !Material.matchMaterial(v.trim()).isItem()) {
                warn("npc.helmets." + e.getKey(), v, "none");
                out.put(e.getKey(), "");
            } else {
                out.put(e.getKey(), v.trim());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private List<String> validatedKit(List<String> kit) {
        List<String> out = new ArrayList<String>();
        for (String entry : kit) {
            String[] parts = entry.split(":");
            Material mat = parts.length == 0 ? null
                    : Material.matchMaterial(parts[0].trim());
            if (mat == null || !mat.isItem()) {
                warn("lobby.starter-kit", entry, "skipped entry");
                continue;
            }
            int amount = 1;
            if (parts.length > 1) {
                try {
                    amount = Integer.parseInt(parts[1].trim());
                    if (amount < 1 || amount > 64) {
                        warn("lobby.starter-kit", entry, "amount clamped 1-64");
                        amount = Math.max(1, Math.min(64, amount));
                    }
                } catch (NumberFormatException ex) {
                    warn("lobby.starter-kit", entry, "amount 1");
                }
            }
            out.add(mat.name() + ":" + amount);
        }
        return Collections.unmodifiableList(out);
    }

    private Map<String, Integer> validatedHomeLimits() {
        Map<String, Integer> def = new LinkedHashMap<String, Integer>();
        def.put("guest", 1); def.put("friend", 2);
        def.put("vip", 5); def.put("admin", 5);
        ConfigurationSection section = cfg.getConfigurationSection("homes.limits");
        if (section == null) {
            if (cfg.get("homes.limits") != null) {
                warn("homes.limits", String.valueOf(cfg.get("homes.limits")),
                        "defaults");
            }
            return Collections.unmodifiableMap(def);
        }
        Map<String, Integer> out = new LinkedHashMap<String, Integer>();
        for (String k : section.getKeys(false)) {
            Object raw = section.get(k);
            if (WorldMath.isInvalidNumber(raw, 0, 10000)) {
                warn("homes.limits." + k, String.valueOf(raw), "skipped entry");
                continue;
            }
            out.put(k.toLowerCase(Locale.ROOT),
                    WorldMath.intInRange(raw, 0, 10000, 0));
        }
        return Collections.unmodifiableMap(out);
    }

    /**
     * rank-assignments: player name or UUID -> rank name, both
     * stored lowercased for case-insensitive matching. Whether the
     * rank exists is checked where ranks load (plugin), which WARNs
     * on an unknown rank name; here only the shape is validated.
     */
    private Map<String, String> validatedRankAssignments() {
        ConfigurationSection section =
                cfg.getConfigurationSection("rank-assignments");
        if (section == null) {
            if (cfg.get("rank-assignments") != null) {
                warn("rank-assignments",
                        String.valueOf(cfg.get("rank-assignments")), "none");
            }
            return Collections.emptyMap();
        }
        Map<String, String> out = new LinkedHashMap<String, String>();
        for (String k : section.getKeys(false)) {
            Object raw = section.get(k);
            String key = k.trim().toLowerCase(Locale.ROOT);
            if (!(raw instanceof String)
                    || ((String) raw).trim().isEmpty() || key.isEmpty()) {
                warn("rank-assignments." + k, String.valueOf(raw),
                        "skipped entry");
                continue;
            }
            out.put(key, ((String) raw).trim().toLowerCase(Locale.ROOT));
        }
        return Collections.unmodifiableMap(out);
    }

    /** ZoneId for key; bad value WARNs and falls back. */
    private ZoneId validatedZone(String key, String name,
                                 String fallback) {
        try {
            return ZoneId.of(name);
        } catch (Exception e) {
            warn(key, name, fallback);
            return ZoneId.of(fallback);
        }
    }

    private List<Long> validatedRewards() {
        List<Long> def = new ArrayList<Long>();
        long[] d = {200, 300, 450, 650, 900, 1300, 2000};
        for (long v : d) def.add(v);
        Object raw = cfg.get("daily.rewards");
        if (raw == null) return Collections.unmodifiableList(def);
        if (!(raw instanceof List)) {
            warn("daily.rewards", String.valueOf(raw), def.toString());
            return Collections.unmodifiableList(def);
        }
        List<Long> out = new ArrayList<Long>();
        for (Object o : (List<?>) raw) {
            if (WorldMath.isInvalidNumber(o, 0, 1000000000L)) {
                warn("daily.rewards", String.valueOf(o), "skipped entry");
            } else {
                out.add(((Number) o).longValue());
            }
        }
        if (out.isEmpty()) {
            warn("daily.rewards", "empty", def.toString());
            return Collections.unmodifiableList(def);
        }
        return Collections.unmodifiableList(out);
    }

    private Map<Integer, Long> validatedRewardsTable() {
        ConfigurationSection section =
                cfg.getConfigurationSection("daily.rewards-table");
        if (section == null) return Collections.emptyMap();
        Map<Integer, Long> out = new HashMap<Integer, Long>();
        for (String k : section.getKeys(false)) {
            int day;
            try {
                day = Integer.parseInt(k.trim());
            } catch (NumberFormatException e) {
                warn("daily.rewards-table." + k, k, "skipped entry");
                continue;
            }
            Object raw = section.get(k);
            if (day < 1 || day > 3650
                    || WorldMath.isInvalidNumber(raw, 0, 1000000000L)) {
                warn("daily.rewards-table." + k, String.valueOf(raw),
                        "skipped entry");
                continue;
            }
            out.put(day, ((Number) raw).longValue());
        }
        return Collections.unmodifiableMap(out);
    }

    private Map<String, String[]> validatedSounds() {
        Map<String, String[]> def = new LinkedHashMap<String, String[]>();
        def.put("join", new String[]{"ENTITY_PLAYER_LEVELUP", "1.0", "1.0"});
        def.put("lobby", new String[]{"ENTITY_ENDERMAN_TELEPORT", "1.0", "1.0"});
        def.put("rtp", new String[]{"ENTITY_ENDERMAN_TELEPORT", "1.0", "1.0"});
        def.put("daily", new String[]{"ENTITY_PLAYER_LEVELUP", "1.0", "1.0"});
        def.put("claim", new String[]{"BLOCK_NOTE_BLOCK_PLING", "1.0", "1.0"});
        def.put("npc-click", new String[]{"UI_BUTTON_CLICK", "1.0", "1.0"});
        def.put("lobby-setup", new String[]{"UI_BUTTON_CLICK", "1.0", "1.0"});
        def.put("home", new String[]{"ENTITY_ENDERMAN_TELEPORT", "1.0", "1.0"});
        def.put("back", new String[]{"ENTITY_ENDERMAN_TELEPORT", "1.0", "1.0"});
        def.put("tpa", new String[]{"ENTITY_EXPERIENCE_ORB_PICKUP", "1.0", "1.0"});
        def.put("click", new String[]{"UI_BUTTON_CLICK", "1.0", "1.0"});
        def.put("error", new String[]{"ENTITY_VILLAGER_NO", "1.0", "1.0"});
        double vol = dbl("sounds.volume", 0, 10, 1.0);
        double pitch = dbl("sounds.pitch", 0.5, 2.0, 1.0);
        Map<String, String[]> out = new LinkedHashMap<String, String[]>();
        for (Map.Entry<String, String[]> e : def.entrySet()) {
            out.put(e.getKey(), new String[]{e.getValue()[0],
                    String.valueOf(vol), String.valueOf(pitch)});
        }
        ConfigurationSection section = cfg.getConfigurationSection("sounds");
        if (section != null) {
            for (String k : section.getKeys(false)) {
                if (k.equals("enabled") || k.equals("volume")
                        || k.equals("pitch")) continue;
                String key = k.toLowerCase(Locale.ROOT);
                Object raw = section.get(k);
                if (raw instanceof String) {
                    String name = ((String) raw).trim().toUpperCase(Locale.ROOT);
                    if (name.isEmpty()) { out.remove(key); continue; }
                    if (!name.matches("[A-Z0-9_]+")) {
                        warn("sounds." + k, (String) raw, "skipped entry");
                        continue;
                    }
                    out.put(key, new String[]{name, String.valueOf(vol),
                            String.valueOf(pitch)});
                } else if (raw instanceof ConfigurationSection) {
                    ConfigurationSection s = (ConfigurationSection) raw;
                    String name = s.getString("name", "");
                    if (name == null || name.trim().isEmpty()) {
                        out.remove(key); continue;
                    }
                    name = name.trim().toUpperCase(Locale.ROOT);
                    if (!name.matches("[A-Z0-9_]+")) {
                        warn("sounds." + k + ".name", name, "skipped entry");
                        continue;
                    }
                    double v = WorldMath.doubleInRange(s.get("volume"), 0, 10, vol);
                    double pi = WorldMath.doubleInRange(s.get("pitch"), 0.5, 2, pitch);
                    out.put(key, new String[]{name, String.valueOf(v),
                            String.valueOf(pi)});
                } else if (raw != null) {
                    warn("sounds." + k, String.valueOf(raw), "skipped entry");
                }
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private Map<String, String[]> validatedTitles() {
        Map<String, String[]> out = new LinkedHashMap<String, String[]>();
        ConfigurationSection section = cfg.getConfigurationSection("titles");
        if (section == null) return Collections.unmodifiableMap(out);
        for (String k : section.getKeys(false)) {
            if (k.equals("enabled")) continue;
            Object raw = section.get(k);
            if (raw instanceof ConfigurationSection) {
                ConfigurationSection s = (ConfigurationSection) raw;
                String title = s.getString("title", "");
                String sub = s.getString("subtitle", "");
                out.put(k.toLowerCase(Locale.ROOT), new String[]{
                        title == null ? "" : title, sub == null ? "" : sub});
            } else if (raw instanceof String) {
                out.put(k.toLowerCase(Locale.ROOT),
                        new String[]{(String) raw, ""});
            } else if (raw != null) {
                warn("titles." + k, String.valueOf(raw), "skipped entry");
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static Set<String> lowerSet(List<String> list) {
        Set<String> out = new HashSet<String>();
        for (String s : list) out.add(s.trim().toLowerCase(Locale.ROOT));
        return Collections.unmodifiableSet(out);
    }

    private static Set<String> upperSet(List<String> list) {
        Set<String> out = new HashSet<String>();
        for (String s : list) out.add(s.trim().toUpperCase(Locale.ROOT));
        return Collections.unmodifiableSet(out);
    }

    /** "world|x|y|z|yaw|pitch" or blank; malformed -> WARN + blank. */
    private String validatedLoc(String key, String value) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) return "";
        String[] parts = v.split("\\|");
        boolean ok = parts.length == 6 && !parts[0].trim().isEmpty();
        if (ok) {
            try {
                for (int i = 1; i < 6; i++) {
                    double d = Double.parseDouble(parts[i].trim());
                    if (Double.isNaN(d) || Double.isInfinite(d)) ok = false;
                }
            } catch (NumberFormatException e) {
                ok = false;
            }
        }
        if (!ok) {
            warn(key, v, "blank (database point used)");
            return "";
        }
        return v;
    }

    private Map<String, String> validatedNpcPositions() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        ConfigurationSection section =
                cfg.getConfigurationSection("lobby.npc-positions");
        if (section == null) {
            if (cfg.get("lobby.npc-positions") != null
                    && !(cfg.get("lobby.npc-positions") instanceof Map)) {
                warn("lobby.npc-positions",
                        String.valueOf(cfg.get("lobby.npc-positions")),
                        "none");
            }
            return Collections.unmodifiableMap(out);
        }
        for (String k : section.getKeys(false)) {
            Object raw = section.get(k);
            if (!(raw instanceof String)) {
                if (raw != null) {
                    warn("lobby.npc-positions." + k,
                            String.valueOf(raw), "skipped entry");
                }
                continue;
            }
            String loc = validatedLoc("lobby.npc-positions." + k,
                    (String) raw);
            if (!loc.isEmpty()) {
                out.put(k.toLowerCase(Locale.ROOT), loc);
            }
        }
        return Collections.unmodifiableMap(out);
    }

    /** Validated block material name, or fallback with a WARN. */
    private String blockMaterial(String key, String value, String fallback) {
        if (value == null || value.trim().isEmpty()) return fallback;
        Material mat = Material.matchMaterial(value.trim());
        if (mat == null || !mat.isBlock() || mat == Material.AIR) {
            warn(key, value, fallback);
            return fallback;
        }
        return mat.name();
    }

    /**
     * Shipped palettes merged with config lobby.template.palettes.*:
     * config may restyle a preset or add a whole new palette name.
     * Every role is validated; a bad material falls back to the lotus
     * preset's material for that role.
     */
    private Map<String, Map<String, String>> validatedPalettes() {
        Map<String, Map<String, String>> palettes =
                new LinkedHashMap<String, Map<String, String>>();
        for (Map.Entry<String, Map<String, String>> e
                : defaultPalettes().entrySet()) {
            palettes.put(e.getKey(),
                    new LinkedHashMap<String, String>(e.getValue()));
        }
        ConfigurationSection section =
                cfg.getConfigurationSection("lobby.template.palettes");
        if (section != null) {
            for (String name : section.getKeys(false)) {
                String key = name.toLowerCase(Locale.ROOT);
                ConfigurationSection roles = section.getConfigurationSection(name);
                if (roles == null) {
                    warn("lobby.template.palettes." + name,
                            String.valueOf(section.get(name)),
                            "skipped palette");
                    continue;
                }
                Map<String, String> palette = palettes.get(key);
                if (palette == null) {
                    palette = new LinkedHashMap<String, String>(
                            palettes.get("lotus"));
                    palettes.put(key, palette);
                }
                for (String role : roles.getKeys(false)) {
                    String roleKey = role.toLowerCase(Locale.ROOT);
                    if (!LobbyTemplate.ROLES.contains(roleKey)) {
                        warn("lobby.template.palettes." + name + "." + role,
                                "unknown role", "skipped entry");
                        continue;
                    }
                    Object raw = roles.get(role);
                    if (!(raw instanceof String)) {
                        warn("lobby.template.palettes." + name + "." + role,
                                String.valueOf(raw), "skipped entry");
                        continue;
                    }
                    palette.put(roleKey, blockMaterial(
                            "lobby.template.palettes." + name + "." + role,
                            (String) raw,
                            defaultPalettes().get("lotus").get(roleKey)));
                }
            }
        }
        // Validate shipped defaults too (a material renamed by a newer
        // server version must WARN + fall back, never crash generation).
        for (Map.Entry<String, Map<String, String>> e : palettes.entrySet()) {
            for (String role : LobbyTemplate.ROLES) {
                e.getValue().put(role, blockMaterial(
                        "lobby.template.palettes." + e.getKey() + "." + role,
                        e.getValue().get(role), "STONE"));
            }
        }
        return palettes;
    }

    private List<String> validatedGuiMaterials() {
        List<String> raw = strList("lobby.template.gui-materials",
                defaultGuiMaterials());
        List<String> out = new ArrayList<String>();
        for (String entry : raw) {
            String mat = blockMaterial("lobby.template.gui-materials",
                    entry, "");
            // Picker icons are ItemStacks: block must also be an
            // item (WATER/FIRE-style blocks cannot be shown).
            Material parsed = mat.isEmpty() ? null
                    : Material.matchMaterial(mat);
            if (parsed != null && !parsed.isItem()) {
                warn("lobby.template.gui-materials", entry,
                        "skipped (not an item)");
                continue;
            }
            if (!mat.isEmpty() && !out.contains(mat)) out.add(mat);
        }
        if (out.isEmpty()) {
            warn("lobby.template.gui-materials", "empty", "defaults");
            out = defaultGuiMaterials();
        }
        if (out.size() > 21) {
            warn("lobby.template.gui-materials", out.size() + " entries",
                    "first 21 (one GUI page)");
            out = new ArrayList<String>(out.subList(0, 21));
        }
        return Collections.unmodifiableList(out);
    }

    // ---- defaults (must match shipped config.yml) ----

    private static Map<String, String> palette(String surface,
            String subsurface, String core, String trim, String accent,
            String path) {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("surface", surface); m.put("subsurface", subsurface);
        m.put("core", core); m.put("trim", trim);
        m.put("accent", accent); m.put("path", path);
        return m;
    }

    private static Map<String, Map<String, String>> defaultPalettes() {
        Map<String, Map<String, String>> p =
                new LinkedHashMap<String, Map<String, String>>();
        p.put("lotus", palette("GRASS_BLOCK", "DIRT", "STONE",
                "PURPLE_CONCRETE", "GLOWSTONE", "GRAVEL"));
        p.put("classic", palette("GRASS_BLOCK", "DIRT", "COBBLESTONE",
                "OAK_PLANKS", "GLOWSTONE", "GRAVEL"));
        p.put("desert", palette("SAND", "SANDSTONE", "CUT_SANDSTONE",
                "RED_SANDSTONE", "SEA_LANTERN", "SMOOTH_SANDSTONE"));
        p.put("nether", palette("CRIMSON_NYLIUM", "NETHERRACK", "BASALT",
                "NETHER_BRICKS", "GLOWSTONE", "SOUL_SOIL"));
        p.put("end", palette("END_STONE", "END_STONE", "END_STONE_BRICKS",
                "PURPUR_BLOCK", "SEA_LANTERN", "OBSIDIAN"));
        p.put("custom", palette("GRASS_BLOCK", "DIRT", "STONE",
                "PURPLE_CONCRETE", "GLOWSTONE", "GRAVEL"));
        return p;
    }

    private static List<String> defaultGuiMaterials() {
        return new ArrayList<String>(Arrays.asList(
                "GRASS_BLOCK", "DIRT", "STONE", "COBBLESTONE",
                "STONE_BRICKS", "OAK_PLANKS", "QUARTZ_BLOCK",
                "PURPLE_CONCRETE", "WHITE_CONCRETE", "BLACK_CONCRETE",
                "GLOWSTONE", "SEA_LANTERN", "SANDSTONE",
                "NETHER_BRICKS", "END_STONE", "END_STONE_BRICKS",
                "PURPUR_BLOCK", "OBSIDIAN", "GRAVEL", "GLASS",
                "PRISMARINE"));
    }

    private static List<String> defaultHologramLines() {
        List<String> lines = new ArrayList<String>();
        lines.add("&d&l\u2726 LOTUS \u2726");
        lines.add("&fRight-click &a&lSURVIVAL &fto play");
        lines.add("&e/lotus menu");
        return lines;
    }

    private static List<String> defaultKit() {
        List<String> kit = new ArrayList<String>();
        kit.add("STONE_SWORD:1"); kit.add("STONE_PICKAXE:1");
        kit.add("STONE_AXE:1"); kit.add("BREAD:16"); kit.add("TORCH:32");
        kit.add("PURPLE_BED:1"); kit.add("OAK_BOAT:1");
        return kit;
    }

    private static Map<String, String> defaultNpcNames() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("shop", "&6&lSHOP"); m.put("quests", "&b&lQUESTS");
        m.put("level", "&d&lLEVEL"); m.put("daily", "&e&lDAILY");
        m.put("survival", "&a&lSURVIVAL"); m.put("menu", "&f&lMENU");
        return m;
    }

    private static Map<String, String> defaultNpcHelmets() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        m.put("shop", "GOLDEN_HELMET"); m.put("quests", "CHAINMAIL_HELMET");
        m.put("level", "DIAMOND_HELMET"); m.put("daily", "IRON_HELMET");
        m.put("survival", "NETHERITE_HELMET"); m.put("menu", "");
        return m;
    }

    private static Map<String, String> defaultNpcCommands() {
        Map<String, String> m = new LinkedHashMap<String, String>();
        // Primary /lotus forms, matching shipped config.yml: short
        // forms here would break NPC clicks when short aliases are
        // off and the npc.commands section is missing.
        m.put("shop", "lotus shop"); m.put("quests", "lotus quests");
        m.put("level", "lotus level"); m.put("daily", "lotus daily");
        m.put("menu", "lotus menu");
        return m;
    }

    private static List<String> defaultBiomes() {
        List<String> b = new ArrayList<String>();
        b.add("OCEAN"); b.add("DEEP_OCEAN"); b.add("RIVER");
        b.add("FROZEN_OCEAN"); b.add("DEEP_DARK"); b.add("LUSH_CAVES");
        b.add("DRIPSTONE_CAVES");
        return b;
    }

    private static List<String> defaultGround() {
        List<String> b = new ArrayList<String>();
        b.add("LAVA"); b.add("MAGMA_BLOCK"); b.add("CACTUS");
        b.add("FIRE"); b.add("SOUL_FIRE"); b.add("CAMPFIRE");
        b.add("SOUL_CAMPFIRE"); b.add("SWEET_BERRY_BUSH");
        b.add("POWDER_SNOW"); b.add("POINTED_DRIPSTONE");
        b.add("WITHER_ROSE"); b.add("WATER");
        return b;
    }

    private static List<String> defaultSidebar() {
        // Shared Fabric-style design (WorldMath, mod-identical).
        return WorldMath.sidebarTemplate();
    }
}
