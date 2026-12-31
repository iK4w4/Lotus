package io.github.ik4w4.lotus.core.gui;

import java.util.Arrays;
import java.util.List;

/**
 * Pure layout of the /lotus menu hub (6 rows, 54 slots), shared by
 * CoreConfig (config defaults under gui.menu.cards.*), MenuGui
 * (rendering + clicks) and the unit tests, so the three can never
 * drift. No Bukkit types: materials are names.
 *
 * Slot table (docs/GUI-STANDARD.md):
 *   row 0: black border, purple corners, profile header slot 4
 *   row 1: Skills Quests Jobs LEVEL Daily Perks Enchants (10-16);
 *          Level is slot 13, the exact centre column (SkyBlock
 *          root: progression flanks the Level centrepiece)
 *   row 2: Shop Sell Crate Gamble Backpack Pets Boss (19-25)
 *   row 3: Claim Home RTP Lobby Rules centred (29-33)
 *   row 4: Purse 38, Commands 40, Difficulty 42 (Level is
 *          card 13 only; profile header is info, not a button)
 *   row 5: black border, purple corner 45 (the menu root has no
 *          Back), Close BARRIER 53; 47/49/51 stay black border
 * Inner fill is uniform dark gray; purple is corners 0/8/45 only
 * (45 is Back on every non-root GUI).
 *
 * Card names carry the owning module's branding colour (v7):
 * Core violet &d, Skills emerald &a, Shop gold &e, World aqua &b,
 * Enchants crimson &c, Chance orange &6, Pets pink &d. Boss is a
 * LotusWorld card (aqua &b): a world event, not economy. Click hints are always &e.
 * Legacy codes
 * have no orange/gold pair, so Shop gold is &e and Chance
 * orange is &6.
 *
 * A card whose module plugin is absent/disabled renders gray with
 * an install hint and its click is denied; a present card runs
 * "/lotus <command>" as the player. Level is LotusCore itself, so
 * it is always present (module name "LotusCore").
 */
public final class MenuLayout {
    private MenuLayout() { }

    public static final int SIZE = 54;
    /** Header slot on every GUI; the menu profile sits here. */
    public static final int HEADER_SLOT = 4;
    public static final int PROFILE_SLOT = HEADER_SLOT;
    /** Level centrepiece: centre column, fixed like the header. */
    public static final int LEVEL_SLOT = 13;
    public static final int PURSE_SLOT = 38;
    public static final int COMMANDS_SLOT = 40;
    public static final int DIFFICULTY_SLOT = 42;
    /**
     * Standard nav slots (mirror GuiNavigation): Back 45 ARROW,
     * Previous 47 ARROW, page indicator 49 BOOK, Next 51
     * SPECTRAL_ARROW, Close 53 BARRIER. The menu root itself has
     * no Back and no paging: 45 is its purple corner and only
     * Close 53 is placed.
     */
    public static final int BACK_SLOT = 45;
    public static final int PREV_SLOT = 47;
    public static final int PAGE_SLOT = 49;
    public static final int NEXT_SLOT = 51;
    public static final int CLOSE_SLOT = 53;

    /** One hub card. Lore defaults are built from desc + action. */
    public static final class Card {
        public final String id;
        public final int slot;
        /** Bukkit plugin name that must be enabled, e.g. LotusShop. */
        public final String module;
        /** /lotus subcommand run on click, e.g. "shop". */
        public final String command;
        public final String material;
        public final String name;
        public final String desc;
        /** Click-hint lore line, e.g. "&e▶ Click to open Skills". */
        public final String action;

        Card(String id, int slot, String module, String command,
             String material, String name, String desc, String action) {
            this.id = id;
            this.slot = slot;
            this.module = module;
            this.command = command;
            this.material = material;
            this.name = name;
            this.desc = desc;
            this.action = action;
        }

        /**
         * True when the card opens a GUI (so the menu marks the
         * opened-from-menu token for it). Chat/teleport cards
         * (daily, claim, home, rtp, lobby, rules) never mark:
         * no GUI consumes the token and it must not leak into a
         * later direct open. LotusWorld has no GUI pages at all.
         */
        public boolean opensGui() {
            return !("daily".equals(id)
                    || "claim".equals(id) || "home".equals(id)
                    || "rtp".equals(id) || "lobby".equals(id)
                    || "rules".equals(id));
        }

        /** Module branding colour code, e.g. "&a" (Skills). */
        public String colorCode() {
            return name.substring(0, 2);
        }

        /**
         * Default lore, SkyBlock root shape: gray description,
         * one blank, yellow click hint last. Stat cards insert
         * "&7Label: &fvalue" lines between desc and the blank.
         */
        public List<String> defaultLore() {
            if ("gamble".equals(id)) {
                return Arrays.asList("&7" + desc,
                        "&7In-game &6Coins &7only.", "", action);
            }
            return Arrays.asList("&7" + desc, "", action);
        }
    }

    public static final Card[] CARDS = {
        // Row 1: progression.
        new Card("skills", 10, "LotusSkills", "skills",
                "DIAMOND_PICKAXE", "&a&lSkills",
                "7 skills, prizes at each level.",
                "&e▶ Click to open Skills"),
        new Card("quests", 11, "LotusSkills", "quests",
                "WRITABLE_BOOK", "&a&lQuests",
                "Daily and weekly quests.",
                "&e▶ Click to open Quests"),
        new Card("jobs", 12, "LotusSkills", "jobs",
                "ANVIL", "&a&lJobs",
                "Earn &6Coins &7training a skill.",
                "&e▶ Click to pick a Job"),
        new Card("level", LEVEL_SLOT, "LotusCore", "level",
                "NETHER_STAR", "&d&l✦ Level &b{level}",
                "Your Level and prize roadmap.",
                "&e▶ Click: Level roadmap"),
        new Card("daily", 14, "LotusWorld", "daily",
                "CLOCK", "&b&lDaily",
                "Claim Coins once every day.",
                "&e▶ Click to claim Daily"),
        new Card("perks", 15, "LotusShop", "perks",
                "BEACON", "&e&lPerks",
                "Pay &6Coins &7once. Keep it forever.",
                "&e▶ Click to open Perks"),
        new Card("enchants", 16, "LotusEnchants", "enchants",
                "ENCHANTING_TABLE", "&c&lEnchants",
                "Enchant the item in your hand.",
                "&e▶ Click to open Enchants"),
        // Row 2: economy + chance.
        new Card("shop", 19, "LotusShop", "shop",
                "EMERALD", "&e&lShop",
                "Gear and essentials for &6Coins&7.",
                "&e▶ Click to open the Shop"),
        new Card("sell", 20, "LotusShop", "sell",
                "HOPPER", "&e&lSell",
                "Sell items from your inventory.",
                "&e▶ Click to open the Sell box"),
        new Card("crate", 21, "LotusChance", "crate",
                "ENDER_CHEST", "&6&lCrate",
                "Use earned keys to open crates.",
                "&e▶ Click to open Crates"),
        new Card("gamble", 22, "LotusChance", "gamble",
                "FIREWORK_ROCKET", "&6&lGamble",
                "Coin flip, dice, slots, jackpot.",
                "&e▶ Click to open Gamble"),
        new Card("backpack", 23, "LotusShop", "backpack",
                "CHEST", "&e&lBackpack",
                "Carry extra storage with you.",
                "&e▶ Click to open your Backpack"),
        new Card("pets", 24, "LotusPets", "pets",
                "BONE", "&d&lPets",
                "Buy, call and send away pets.",
                "&e▶ Click to open Pets"),
        new Card("boss", 25, "LotusWorld", "boss",
                "WITHER_SKELETON_SKULL", "&b&lBoss",
                "Share Boss &6Coins &7by damage.",
                "&e▶ Click to open the Boss"),
        // Row 3: world, centred.
        new Card("claim", 29, "LotusWorld", "claim",
                "GRASS_BLOCK", "&b&lClaim",
                "Land claims protect your builds.",
                "&e▶ Click for Claim commands"),
        new Card("home", 30, "LotusWorld", "home",
                "RED_BED", "&b&lHome",
                "Teleport to your home.",
                "&e▶ Click to go Home"),
        new Card("rtp", 31, "LotusWorld", "rtp",
                "COMPASS", "&b&lRTP",
                "Random teleport into the wild.",
                "&e▶ Click to teleport randomly"),
        new Card("lobby", 32, "LotusWorld", "lobby",
                "OAK_DOOR", "&b&lLobby",
                "Return to the server lobby.",
                "&e▶ Click to go to the Lobby"),
        new Card("rules", 33, "LotusWorld", "rules",
                "BOOK", "&b&lRules",
                "The server rules.",
                "&e▶ Click to read the Rules"),
    };

    /** Inner (non-frame) slot: rows 1-4, columns 1-7. */
    public static boolean isInnerSlot(int slot) {
        int row = slot / 9, col = slot % 9;
        return slot >= 0 && slot < SIZE && row >= 1 && row <= 4
                && col >= 1 && col <= 7;
    }

    /**
     * Resolve a configured menu-button slot so it can never
     * overwrite the frame, a purple corner (0/8/45), Close (53)
     * or another button, and can never become unreachable behind
     * the profile/info/close click checks. The button's own
     * default slot is always allowed (profile header 4 and Close
     * 53 are frame slots by design); any other custom slot must
     * be a free inner slot. Invalid/duplicate requests fall back to
     * the default, or to the first free inner slot when an
     * earlier custom button already took that default.
     */
    public static int resolveSlot(int requested, int defaultSlot,
                                  java.util.Set<Integer> used) {
        if (requested == defaultSlot && !used.contains(requested)) {
            return requested;
        }
        if (isInnerSlot(requested) && !used.contains(requested)) {
            return requested;
        }
        if (!used.contains(defaultSlot)) {
            return defaultSlot;
        }
        for (int slot = 0; slot < SIZE; slot++) {
            if (isInnerSlot(slot) && !used.contains(slot)) {
                return slot;
            }
        }
        return defaultSlot;
    }

    // ---------- Core lore standard (docs/LORE-STANDARD.md) ----------
    // One shape on every platform: title coloured by category,
    // gray description, one plain stat per line (gray label,
    // coloured value, gold Coins), one blank, yellow click line
    // last. No duplicated stat across hub cards: the profile owns
    // Level/progress/XP, the Level card owns next prize/discount,
    // the Purse owns the balance, Difficulty owns multipliers.
    // Navigation cards carry no rarity footer: they have no
    // rarity and the title already names the category, so a
    // footer would only repeat it. The roadmap status line and
    // the custom-item footer are the Core footers.
    // Paper config/messages defaults carry these exact strings
    // with {placeholders}; the mod fills the same templates here
    // (this file is compile-included), so wording cannot drift.
    // Every line is <= 32 visible chars at worst-case values
    // (asserted in CoreLogicTest).

    /** Menu profile header lore (info only, no click line). */
    public static List<String> profileLore(String level, String max,
            String bar, String into, String needed) {
        return Arrays.asList(
                "&7Level: &b" + level + " &7/ " + max,
                "&7Progress: &b" + bar,
                "&7XP: &b" + into + " &7/ " + needed);
    }

    /** Level centrepiece lore (values pre-formatted by caller). */
    public static List<String> levelLore(String desc, String nextLevel,
            String nextPrize, String currency, String discount,
            String action) {
        return Arrays.asList("&7" + desc,
                "&7Next Level: &b" + nextLevel,
                "&7Next prize: &6+" + nextPrize + " " + currency,
                "&7Shop discount: &a" + discount + "%",
                "", action);
    }

    /** Level centrepiece lore at max level. */
    public static List<String> levelMaxLore(String discount,
            String action) {
        return Arrays.asList("&7Your Level and prize roadmap.",
                "&7All prizes claimed.",
                "&7Shop discount: &a" + discount + "%",
                "", action);
    }

    /** Stack count of the Level centrepiece: the level (1..64). */
    public static int levelCount(int level) {
        return level >= 1 && level <= 64 ? level : 1;
    }

    /** Purse info card lore: exact balance, title is the label. */
    public static List<String> purseLore(String balance,
            String currency) {
        return Arrays.asList("&6" + balance + " " + currency, "",
                "&e▶ Click to check your balance");
    }

    /** Commands info card lore. */
    public static List<String> commandsLore() {
        return Arrays.asList("&7Every Lotus command, grouped.", "",
                "&e▶ Click to list commands");
    }

    /**
     * Difficulty info card lore: one multiplier per line, exact
     * values. The preset name is in the card title, not repeated.
     */
    public static List<String> difficultyLore(String skillXp,
            String levelXp, String coins, String shopPrice,
            String claimCost) {
        return Arrays.asList(
                "&7Skill XP: &bx" + skillXp,
                "&7Level XP: &bx" + levelXp,
                "&7Coins: &6x" + coins,
                "&7Shop prices: &bx" + shopPrice,
                "&7Claim costs: &bx" + claimCost,
                "", "&e▶ Click for details");
    }

    /** Roadmap header lore (not max). Purse is exact, gold. */
    public static List<String> roadmapHeaderLore(String bar,
            String into, String needed, String balance,
            String discount, String nextPrize, String currency) {
        return Arrays.asList(
                "&7Progress: &b" + bar,
                "&7XP: &b" + into + " &7/ " + needed,
                "&7Purse: &6" + balance,
                "&7Shop discount: &a" + discount + "%",
                "&7Next prize: &6+" + nextPrize + " " + currency);
    }

    /** Roadmap header lore at max level. */
    public static List<String> roadmapHeaderMaxLore(String balance,
            String discount) {
        return Arrays.asList(
                "&7Progress: &6&lMAX",
                "&7Purse: &6" + balance,
                "&7Shop discount: &a" + discount + "%");
    }

    /**
     * One roadmap level card. prizeTotal is the exact scaled
     * total granted; bonus (null when none) is the milestone part
     * already included in that total, never added on top in lore.
     * status is the footer line (claimed/next/locked).
     */
    public static List<String> roadmapLevelLore(String prizeTotal,
            String currency, String bonus, String discount,
            String totalXp, boolean telekinesis, String status) {
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        lore.add("&7Prize: &6+" + prizeTotal + " " + currency);
        if (bonus != null) {
            lore.add("&d✦ Includes milestone: &6+" + bonus);
        }
        lore.add("&7Shop discount: &a" + discount + "%");
        lore.add("&7XP needed in total: &b" + totalXp);
        if (telekinesis) {
            lore.add("&d✦ Unlocks Telekinesis here");
        }
        lore.add("");
        lore.add(status);
        return lore;
    }

    /** Roadmap level title, coloured by state. */
    public static String roadmapLevelName(int level, String state) {
        String color = "claimed".equals(state) ? "&a"
                : "next".equals(state) ? "&6" : "&c";
        return color + "&lLevel " + level;
    }

    public static List<String> legendClaimedLore() {
        return Arrays.asList("&7You already got this prize.");
    }

    public static List<String> legendNextLore() {
        return Arrays.asList("&7Your next Level prize.");
    }

    public static List<String> legendLockedLore() {
        return Arrays.asList("&7Reach this Level to earn it.");
    }

    public static List<String> legendMilestoneLore() {
        return Arrays.asList("&7Extra Coins at this Level.",
                "&7Emerald block means claimed.");
    }

    // ---------- setup / features / admin lore ----------

    public static List<String> setupHeaderLore(String current) {
        return Arrays.asList("&7Pick a server profile.",
                "&7Current: &a" + current,
                "&7Applies right away, no restart.");
    }

    /**
     * One server-profile card. difficulty null = unchanged;
     * systemsSet negative = unchanged. The count is systems on
     * installed modules only, so the number is exact.
     */
    public static List<String> profileCardLore(
            List<String> descriptionLines, String difficulty,
            int systemsSet, boolean active) {
        java.util.List<String> lore =
                new java.util.ArrayList<String>();
        for (String line : descriptionLines) {
            lore.add("&7" + line);
        }
        lore.add(difficulty == null
                ? "&7Difficulty: &funchanged"
                : "&7Difficulty: &a" + difficulty);
        lore.add(systemsSet < 0
                ? "&7Systems: &funchanged"
                : "&7Systems set: &b" + systemsSet);
        lore.add("");
        lore.add(active ? "&a✔ Current profile"
                : "&e▶ Click to apply");
        return lore;
    }

    /** Position pips for the 5 difficulty presets, in order. */
    public static String difficultyPips(String preset) {
        String[] order = {"super-easy", "easy", "normal", "hard",
                "custom"};
        int index = 2;
        for (int i = 0; i < order.length; i++) {
            if (order[i].equals(preset)) index = i;
        }
        StringBuilder out = new StringBuilder("&a");
        for (int i = 0; i < order.length; i++) {
            if (i == index + 1) out.append("&8");
            out.append(i <= index ? "●" : "○");
        }
        return out.toString();
    }

    public static List<String> setupDifficultyLore(String preset) {
        return Arrays.asList(
                "&7Presets: &fsuper-easy, easy,",
                "&fnormal, hard, custom",
                difficultyPips(preset),
                "",
                "&e▶ Click: next preset",
                "&e▶ Right-click: previous");
    }

    public static List<String> featureTogglesCardLore() {
        return Arrays.asList(
                "&7Turn single systems on or off.",
                "&7Changes mark the profile Custom.",
                "", "&e▶ Click to open");
    }

    public static List<String> adminHubCardLore() {
        return Arrays.asList("&7Admin tools for every system.",
                "", "&e▶ Click to open");
    }

    public static List<String> setupLegendLore() {
        return Arrays.asList("&7Glowing card is current.",
                "&7Custom keeps your settings.");
    }

    public static List<String> featuresHeaderLore(String profile) {
        return Arrays.asList("&7Profile: &a" + profile,
                "&7Click a system to switch it.");
    }

    /** One feature toggle card: module, state, click line. */
    public static List<String> featureLore(String module,
            boolean on) {
        return Arrays.asList("&7" + module,
                on ? "&a✔ ON" : "&c✖ OFF", "",
                "&e▶ Click to turn " + (on ? "off" : "on"));
    }

    public static List<String> adminHeaderLore(String profile,
            String difficulty) {
        return Arrays.asList("&7Profile: &a" + profile,
                "&7Difficulty: &f" + difficulty,
                "&7Click a card for its command.");
    }

    /**
     * Admin hub cards, shared Paper/mod: material, name, command,
     * one plain description line. Same order on every platform.
     */
    public static final String[][] ADMIN_CARDS = {
            {"GOLD_BLOCK", "&6&lCoins", "lotus eco",
                    "&7Give, take, set, or reset."},
            {"NETHER_STAR", "&b&lLevel", "lotus level admin",
                    "&7Add, set, or reset Level XP."},
            {"DIAMOND_PICKAXE", "&a&lSkills", "lotus skills admin",
                    "&7Add, set, or reset skills."},
            {"TRIPWIRE_HOOK", "&d&lKeys", "lotus chance admin key",
                    "&7Give crate keys."},
            {"WITHER_SKELETON_SKULL", "&c&lBoss", "lotus world boss",
                    "&7Reset the Boss timer."},
            {"GRASS_BLOCK", "&a&lClaims", "lotus world claim",
                    "&7List or remove land claims."},
            {"ENCHANTED_BOOK", "&d&lSetup", "lotus setup",
                    "&7Pick a server profile."},
            {"OAK_DOOR", "&b&lLobby Setup", "lotus lobby setup",
                    "&7Set lobby, spawn and protection."},
            {"IRON_SWORD", "&e&lDifficulty", "lotus difficulty",
                    "&7Reward and price multipliers."},
            {"REDSTONE_TORCH", "&e&lFeatures", "lotus features",
                    "&7Turn systems on or off."},
            {"BOOK", "&f&lVersion", "lotus version",
                    "&7Modules and server profile."},
            {"COMPARATOR", "&a&lReload", "lotus reload",
                    "&7Reload settings right away."}};

    /** Admin card lore: description, blank, click + command. */
    public static List<String> adminCardLore(String[] card) {
        return Arrays.asList(card[3], "",
                "&e▶ Click: /" + card[2]);
    }

    // ---------- idempotent lore rebuild ----------

    /** Visible length: colour codes (&x and section-x) removed. */
    public static int visibleLength(String line) {
        return stripCodes(line).length();
    }

    static String stripCodes(String line) {
        if (line == null) return "";
        StringBuilder out = new StringBuilder(line.length());
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < line.length()
                    && "0123456789abcdefklmnorx".indexOf(
                            Character.toLowerCase(
                                    line.charAt(i + 1))) >= 0) {
                i++;
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }

    /**
     * True for a Lotus-owned lore line in any casing: rarity or
     * custom footer, Stats header, roadmap status, click hint.
     * Owner-written lines are never Lotus lines.
     */
    static boolean isLotusLine(String line) {
        String text = stripCodes(line).trim()
                .toLowerCase(java.util.Locale.ROOT);
        if (text.isEmpty()) return false;
        if (text.equals("stats:")) return true;
        if (text.startsWith("▶ click")
                || text.startsWith("click to")
                || text.startsWith("click:")) return true;
        String bare = text.replace("✦", "").replace("✔", "")
                .replace("▶", "").replace("✖", "").trim();
        if (bare.equals("claimed") || bare.equals("next prize")
                || bare.equals("locked")
                || bare.equals("milestone")) return true;
        String[] rarities = {"common", "rare", "epic", "legendary",
                "mythic", "custom"};
        for (String rarity : rarities) {
            if (bare.equals(rarity)
                    || bare.startsWith(rarity + " ·")) return true;
        }
        return false;
    }

    /**
     * Rebuild lore idempotently: every old Lotus line (any
     * casing, anywhere) and every line the fresh block already
     * carries is stripped from the existing lore, owner lines
     * keep their order, then the fresh block is appended.
     * Refreshing any number of times gives identical lore.
     */
    public static List<String> rebuildLore(List<String> existing,
            List<String> fresh) {
        java.util.List<String> kept =
                new java.util.ArrayList<String>();
        if (existing != null) {
            for (String line : existing) {
                if (line == null || isLotusLine(line)) continue;
                boolean inFresh = false;
                if (fresh != null) {
                    for (String freshLine : fresh) {
                        if (stripCodes(line).trim().equalsIgnoreCase(
                                stripCodes(freshLine).trim())) {
                            inFresh = true;
                            break;
                        }
                    }
                }
                if (!inFresh) kept.add(line);
            }
        }
        while (!kept.isEmpty()
                && stripCodes(kept.get(kept.size() - 1))
                        .trim().isEmpty()) {
            kept.remove(kept.size() - 1);
        }
        if (fresh != null) kept.addAll(fresh);
        return kept;
    }

    /** Custom-item footer, coloured like the item name. */
    public static String customItemFooter(String name) {
        String color = "&d";
        if (name != null && name.length() >= 2
                && name.charAt(0) == '&'
                && "0123456789abcdef".indexOf(
                        Character.toLowerCase(name.charAt(1))) >= 0) {
            color = "&" + Character.toLowerCase(name.charAt(1));
        }
        return color + "&lCUSTOM · ITEM";
    }

    // ---------- locked (module not installed) standard ----------
    // One standard on every platform (Paper/Fabric/NeoForge compile
    // this same file): a locked card stays visible as a teaser so
    // players discover the module, but it can never look usable.
    // Gray dye, red ✖, gray name, description kept, then exactly
    // why it is locked and how the owner unlocks it. Clicking it
    // plays the denied sound and sends lockedMessage(); the menu
    // stays open. folder is "plugins" (Paper) or "mods" (mod).

    /** Material of every locked card, all platforms. */
    public static final String LOCKED_MATERIAL = "GRAY_DYE";

    /** Locked card name from the plain card name, e.g. Skills. */
    public static String lockedName(String plainName) {
        return "&c✖ &7&l" + plainName + " &8· locked";
    }

    /** Locked card lore: teaser desc, status, install hint. */
    public static List<String> lockedLore(String desc, String module,
                                          String folder) {
        return Arrays.asList(
                "&7" + desc,
                "",
                "&c✖ Not installed",
                "&7Needs &f" + module,
                "&7Owner: add it to &f" + folder + "/",
                "&7then restart the server.");
    }

    /** Chat line sent when a locked card is clicked. */
    public static String lockedMessage(String plainName, String module,
                                       String folder) {
        return "&c✖ &f" + plainName + " &cis not installed &7- it "
                + "needs &f" + module + "&7. Owner: add it to &f"
                + folder + "/ &7and restart the server.";
    }

    /** Card at a slot, or null. */
    public static Card cardAtSlot(int slot) {
        for (Card card : CARDS) {
            if (card.slot == slot) return card;
        }
        return null;
    }

    /** Card by config id, or null. */
    public static Card cardById(String id) {
        for (Card card : CARDS) {
            if (card.id.equals(id)) return card;
        }
        return null;
    }
}
