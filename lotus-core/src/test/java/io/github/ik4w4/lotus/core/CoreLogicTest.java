package io.github.ik4w4.lotus.core;

import io.github.ik4w4.lotus.core.api.Difficulty;
import io.github.ik4w4.lotus.core.api.LotusAPI;
import io.github.ik4w4.lotus.core.api.LotusCoreApi;
import io.github.ik4w4.lotus.core.api.LotusSubcommand;
import io.github.ik4w4.lotus.core.command.SubcommandRouter;
import io.github.ik4w4.lotus.core.data.PlayerData;
import io.github.ik4w4.lotus.core.data.PlayerStore;
import io.github.ik4w4.lotus.core.economy.EconomyProvider;
import io.github.ik4w4.lotus.core.economy.EconomyService;
import io.github.ik4w4.lotus.core.economy.ExternalEconomy;
import io.github.ik4w4.lotus.core.level.LevelCelebration;
import io.github.ik4w4.lotus.core.level.LevelService;
import io.github.ik4w4.lotus.core.level.LevelSummary;
import io.github.ik4w4.lotus.core.level.TelekinesisLine;
import io.github.ik4w4.lotus.core.permission.LuckPermsPresets;
import io.github.ik4w4.lotus.core.util.BrandedBroadcast;
import io.github.ik4w4.lotus.core.util.GuiBuilder;
import io.github.ik4w4.lotus.core.util.ItemBuilder;
import io.github.ik4w4.lotus.core.config.CoreConfig;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.level.LevelCurve;
import io.github.ik4w4.lotus.core.gui.LevelGui;
import io.github.ik4w4.lotus.core.gui.MenuLayout;
import io.github.ik4w4.lotus.core.util.Messages;
import io.github.ik4w4.lotus.core.util.Text;
import io.github.ik4w4.lotus.core.util.Validate;

import java.util.HashMap;
import java.util.Map;

/**
 * Pure-logic test harness (no JUnit download needed):
 *   javac -d out $(find src/main/java src/test/java -name '*.java' | grep -vE 'Plugin|command|gui|Messages|api|config|integration|Database|EconomyService|LevelService')
 *   java -cp out io.github.ik4w4.lotus.core.CoreLogicTest
 * Exits non-zero on any failure.
 */
public final class CoreLogicTest {

    private static int passed;
    private static int failed;

    public static void main(String[] args) {
        LevelCurve curve = new LevelCurve(120, 40.0, 18.0, 1.2,
                100.0, 15.0, 1.0, 0.015, 0.15, 15.0);

        // XP curve: round(40 + 18x + 1.2x^2), x = level-2
        eq("xp need Lv2", 40L, curve.xpNeededForLevel(2));
        eq("xp need Lv10", 261L, curve.xpNeededForLevel(10));
        eq("xp need Lv60", 5121L, curve.xpNeededForLevel(60));
        eq("xp need Lv120", 18873L, curve.xpNeededForLevel(120));
        eq("cum XP Lv1", 0L, curve.cumulativeXpForLevel(1));
        eq("cum XP Lv2", 40L, curve.cumulativeXpForLevel(2));
        eq("cum XP Lv120", 796729L, curve.cumulativeXpForLevel(120));

        // Prize: round(100 + 15x + x^2 + 0.015x^3)
        eq("prize Lv2", 100L, curve.prizeCoinsForLevel(2));
        eq("prize Lv10 curve+milestone", 1292L, curve.prizeCoinsForLevel(10));
        eq("prize Lv60", 7261L, curve.prizeCoinsForLevel(60));
        eq("prize Lv100 curve+milestone", 85292L, curve.prizeCoinsForLevel(100));
        eq("prize Lv120 curve+milestone", 160439L, curve.prizeCoinsForLevel(120));
        eq("lifetime prize sum", 1642293L, curve.getLifetimePrizeCoins());

        // Independent re-sum must match the curve's lifetime total.
        long resum = 0L;
        for (int level = 2; level <= 120; level++) {
            resum += curve.prizeCoinsForLevel(level);
        }
        eq("lifetime prize re-sum", curve.getLifetimePrizeCoins(), resum);

        // Level lookup boundaries
        eq("level at 0 xp", 1L, curve.levelForXp(0L));
        eq("level at 39 xp", 1L, curve.levelForXp(39L));
        eq("level at 40 xp", 2L, curve.levelForXp(40L));
        eq("level at cum120-1", 119L, curve.levelForXp(796728L));
        eq("level at cum120", 120L, curve.levelForXp(796729L));
        eq("level past cap", 120L, curve.levelForXp(999999999L));
        eq("xp into Lv2 start", 0L, curve.xpIntoLevel(40L));
        eq("xp to next at 0", 40L, curve.xpToNextLevel(0L));
        eq("xp to next at max", 0L, curve.xpToNextLevel(796729L));

        // Discount: min(15, level*0.15)
        eqD("discount Lv1", 0.0, curve.discountPercentForLevel(1));
        eqD("discount Lv10", 1.5, curve.discountPercentForLevel(10));
        eqD("discount Lv100", 15.0, curve.discountPercentForLevel(100));
        eqD("discount Lv120 capped", 15.0, curve.discountPercentForLevel(120));

        // Coin parsing
        eq("parse 100", 100L, CoinMath.parseAmount("100"));
        eq("parse spaces", 42L, CoinMath.parseAmount(" 42 "));
        eq("parse zero invalid", -1L, CoinMath.parseAmount("0"));
        eq("parse negative invalid", -1L, CoinMath.parseAmount("-5"));
        eq("parse decimal invalid", -1L, CoinMath.parseAmount("1.5"));
        eq("parse text invalid", -1L, CoinMath.parseAmount("abc"));
        eq("parse empty invalid", -1L, CoinMath.parseAmount(""));
        eq("parse huge invalid", -1L, CoinMath.parseAmount("9999999999999999999"));

        // Coin checks
        eqS("add ok", CoinMath.Result.OK, CoinMath.checkAdd(100L, 50L, 0L));
        eqS("add zero invalid", CoinMath.Result.INVALID_AMOUNT, CoinMath.checkAdd(100L, 0L, 0L));
        eqS("add overflow", CoinMath.Result.OVERFLOW,
                CoinMath.checkAdd(Long.MAX_VALUE - 10L, 100L, 0L));
        eqS("add over max", CoinMath.Result.OVER_MAX, CoinMath.checkAdd(900L, 200L, 1000L));
        eqS("add at max ok", CoinMath.Result.OK, CoinMath.checkAdd(900L, 100L, 1000L));
        eqS("remove ok", CoinMath.Result.OK, CoinMath.checkRemove(100L, 100L));
        eqS("remove insufficient", CoinMath.Result.INSUFFICIENT, CoinMath.checkRemove(100L, 101L));
        eqS("remove zero invalid", CoinMath.Result.INVALID_AMOUNT, CoinMath.checkRemove(100L, 0L));
        eqS("set zero ok", CoinMath.Result.OK, CoinMath.checkSet(0L, 0L));
        eqS("set negative invalid", CoinMath.Result.INVALID_AMOUNT, CoinMath.checkSet(-1L, 0L));
        eqS("set over max", CoinMath.Result.OVER_MAX, CoinMath.checkSet(1001L, 1000L));

        // Formatting
        eqS("format 0", "0", CoinMath.format(0L));
        eqS("format 999", "999", CoinMath.format(999L));
        eqS("format 1000", "1,000", CoinMath.format(1000L));
        eqS("format 1300", "1,300", CoinMath.format(1300L));
        eqS("format lifetime", "1,642,293", CoinMath.format(1642293L));
        eqS("format negative", "-1,234", CoinMath.format(-1234L));

        // Cap clamp: partial add lands, over-cap balance adds 0
        // (never wiped), unlimited still overflow-safe.
        eq("default max balance 100T", 100000000000000L,
                CoinMath.DEFAULT_MAX_BALANCE);
        eq("clamp add partial at 100T", 100L,
                CoinMath.clampedAddAmount(99999999999900L, 500L,
                        CoinMath.DEFAULT_MAX_BALANCE));
        eq("clamp add at 100T cap", 0L,
                CoinMath.clampedAddAmount(CoinMath.DEFAULT_MAX_BALANCE,
                        500L, CoinMath.DEFAULT_MAX_BALANCE));
        eq("clamp set over 100T cap", CoinMath.DEFAULT_MAX_BALANCE,
                CoinMath.clampedSetAmount(Long.MAX_VALUE,
                        CoinMath.DEFAULT_MAX_BALANCE));
        eqS("check add over 100T cap", CoinMath.Result.OVER_MAX,
                CoinMath.checkAdd(CoinMath.DEFAULT_MAX_BALANCE, 1L,
                        CoinMath.DEFAULT_MAX_BALANCE));
        eq("clamp add partial", 100L,
                CoinMath.clampedAddAmount(99999900L, 500L, 100000000L));
        eq("clamp add at cap", 0L,
                CoinMath.clampedAddAmount(100000000L, 500L, 100000000L));
        eq("clamp add over cap no wipe", 0L,
                CoinMath.clampedAddAmount(4999997304129L, 500L, 100000000L));
        eq("clamp add unlimited overflow", 10L,
                CoinMath.clampedAddAmount(Long.MAX_VALUE - 10L, 100L, 0L));
        eq("clamp add invalid", 0L,
                CoinMath.clampedAddAmount(0L, -5L, 100000000L));
        eq("clamp set over cap", 100000000L,
                CoinMath.clampedSetAmount(4999997304129L, 100000000L));
        eq("clamp set unlimited", 4999997304129L,
                CoinMath.clampedSetAmount(4999997304129L, 0L));

        // Sidebar compact: exact below 1M, floored suffix above.
        eqS("compact 0", "0", CoinMath.formatCompact(0L));
        eqS("compact 724k exact", "724,000",
                CoinMath.formatCompact(724000L));
        eqS("compact 999999 exact", "999,999",
                CoinMath.formatCompact(999999L));
        eqS("compact 1M", "1M", CoinMath.formatCompact(1000000L));
        eqS("compact 1.5M", "1.5M", CoinMath.formatCompact(1500000L));
        eqS("compact floor not round", "1.99M",
                CoinMath.formatCompact(1999999L));
        eqS("compact 100M", "100M",
                CoinMath.formatCompact(100000000L));
        eqS("compact 100T cap", "100T",
                CoinMath.formatCompact(100000000000000L));
        eqS("compact just under 100T floors", "99.99T",
                CoinMath.formatCompact(99999999999999L));
        eqS("compact huge purse", "4.99T",
                CoinMath.formatCompact(4999997304129L));
        eqS("compact negative", "-2.5B",
                CoinMath.formatCompact(-2500000000L));

        // Menu hub layout: 19 cards, unique interior slots, header/
        // info/close slots, module + command per card.
        eq("menu size", 54L, MenuLayout.SIZE);
        eq("menu card count", 19L, MenuLayout.CARDS.length);
        eq("menu profile slot", 4L, MenuLayout.PROFILE_SLOT);
        eq("menu purse slot", 38L, MenuLayout.PURSE_SLOT);
        eq("menu commands slot", 40L, MenuLayout.COMMANDS_SLOT);
        eq("menu difficulty slot", 42L, MenuLayout.DIFFICULTY_SLOT);
        eq("menu close slot", 53L, MenuLayout.CLOSE_SLOT);
        eq("menu header slot", 4L, MenuLayout.HEADER_SLOT);
        eq("menu back slot", 45L, MenuLayout.BACK_SLOT);
        // Locked-card standard (shared Paper/Fabric/NeoForge):
        // teaser desc kept, why + install hint, click message.
        eqS("locked material", "GRAY_DYE", MenuLayout.LOCKED_MATERIAL);
        eqS("locked name", "&c✖ &7&lSkills &8· locked",
                MenuLayout.lockedName("Skills"));
        java.util.List<String> locked = MenuLayout.lockedLore(
                MenuLayout.cardById("skills").desc,
                "LotusSkills", "plugins");
        eq("locked lore lines", 6L, locked.size());
        check("locked lore teaser",
                locked.get(0).contains("7 skills"));
        check("locked lore status",
                locked.get(2).contains("Not installed"));
        check("locked lore install",
                locked.get(4).contains("plugins/"));
        check("locked msg mods", MenuLayout.lockedMessage(
                "Pets", "LotusPets", "mods").contains("mods/"));
        check("gamble lore coins-only", MenuLayout.cardById("gamble")
                .defaultLore().toString().contains("In-game"));
        eq("menu prev slot", 47L, MenuLayout.PREV_SLOT);
        eq("menu page slot", 49L, MenuLayout.PAGE_SLOT);
        eq("menu next slot", 51L, MenuLayout.NEXT_SLOT);
        java.util.Set<Integer> menuSlots =
                new java.util.HashSet<Integer>();
        java.util.Set<String> menuIds = new java.util.HashSet<String>();
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            eqS("menu card slot unique " + card.id, Boolean.TRUE,
                    menuSlots.add(Integer.valueOf(card.slot)));
            eqS("menu card id unique " + card.id, Boolean.TRUE,
                    menuIds.add(card.id));
            eqS("menu card interior " + card.id, Boolean.TRUE,
                    card.slot >= 9 && card.slot < 36
                            && card.slot % 9 != 0 && card.slot % 9 != 8);
            eqS("menu card command " + card.id, card.id, card.command);
            eqS("menu card no soon " + card.id, Boolean.FALSE,
                    card.name.toLowerCase().contains("soon"));
        }
        eqS("menu skills module", "LotusSkills",
                MenuLayout.cardById("skills").module);
        eqS("menu shop module", "LotusShop",
                MenuLayout.cardById("shop").module);
        eqS("menu daily module", "LotusWorld",
                MenuLayout.cardById("daily").module);
        eqS("menu enchants module", "LotusEnchants",
                MenuLayout.cardById("enchants").module);
        eqS("menu level module core", "LotusCore",
                MenuLayout.cardById("level").module);
        // SkyBlock root: Level is the exact centre column.
        eq("menu level centre slot", 13L,
                MenuLayout.cardById("level").slot);
        eq("menu level slot const", 13L, MenuLayout.LEVEL_SLOT);
        eq("menu daily slot", 14L, MenuLayout.cardById("daily").slot);
        eq("level count", 42L, MenuLayout.levelCount(42));
        eq("level count over stack", 1L, MenuLayout.levelCount(120));

        // ---- Lore standard (docs/LORE-STANDARD.md) ----
        // Level card owns next prize/discount only: no profile
        // Level/progress/XP duplication.
        java.util.List<String> levelCard = MenuLayout.levelLore(
                MenuLayout.cardById("level").desc, "120",
                "320,878", "Coins", "15",
                "&e▶ Click: Level roadmap");
        eq("level lore lines", 6L, levelCard.size());
        check("level lore no profile dup",
                !levelCard.toString().contains("Progress:")
                        && !levelCard.toString().contains("XP:"));
        check("level lore blank before click",
                levelCard.get(4).isEmpty());
        // Exact discount text: Level 3 is 0.45%, never 0.5%.
        eqS("discount text exact 0.45", "0.45",
                Text.trimDecimal(0.45));
        eqS("discount text exact 1.05", "1.05",
                Text.trimDecimal(1.05));
        eqS("discount text whole", "15", Text.trimDecimal(15.0));
        eqS("discount text half", "1.5", Text.trimDecimal(1.5));
        // Difficulty pips: position in the 5-preset order.
        eq("pips visible length", 5L,
                MenuLayout.visibleLength(
                        MenuLayout.difficultyPips("super-easy")));
        check("pips hard position",
                MenuLayout.difficultyPips("hard")
                        .contains("●●●●&8○"));
        // Every Core lore template at worst-case values: each
        // line <=32 visible chars, no duplicate line in a card,
        // no jargon/abbreviations.
        java.util.List<java.util.List<String>> allLore =
                new java.util.ArrayList<java.util.List<String>>();
        String bar22 = "||||||||||||||||||||||";
        String purseMax = "100,000,000,000,000";
        allLore.add(MenuLayout.profileLore("120", "120", bar22,
                "796,729", "796,729"));
        allLore.add(levelCard);
        allLore.add(MenuLayout.levelMaxLore("15",
                "&e▶ Click: Level roadmap"));
        allLore.add(MenuLayout.purseLore(purseMax, "Coins"));
        allLore.add(MenuLayout.commandsLore());
        allLore.add(MenuLayout.difficultyLore("2.6667", "2", "2",
                "0.75", "0.5"));
        allLore.add(MenuLayout.roadmapHeaderLore(bar22, "18,872",
                "18,873", purseMax, "15", "320,878", "Coins"));
        allLore.add(MenuLayout.roadmapHeaderMaxLore(purseMax,
                "15"));
        allLore.add(MenuLayout.roadmapLevelLore("320,878",
                "Coins", "240,000", "15", "796,729", true,
                "&6&l▶ NEXT PRIZE"));
        allLore.add(MenuLayout.roadmapLevelLore("100", "Coins",
                null, "0.3", "40", false, "&c&l✖ LOCKED"));
        allLore.add(MenuLayout.legendClaimedLore());
        allLore.add(MenuLayout.legendNextLore());
        allLore.add(MenuLayout.legendLockedLore());
        allLore.add(MenuLayout.legendMilestoneLore());
        allLore.add(MenuLayout.setupHeaderLore("skyblock"));
        for (io.github.ik4w4.lotus.core.api.ServerProfile prof
                : io.github.ik4w4.lotus.core.api.ServerProfile.ALL) {
            allLore.add(MenuLayout.profileCardLore(
                    prof.descriptionLines(), prof.difficulty,
                    prof.toggleCount() == 0 ? -1 : 42, false));
            allLore.add(MenuLayout.profileCardLore(
                    prof.descriptionLines(), prof.difficulty,
                    prof.toggleCount() == 0 ? -1 : 42, true));
        }
        for (String preset : new String[]{"super-easy", "easy",
                "normal", "hard", "custom"}) {
            allLore.add(MenuLayout.setupDifficultyLore(preset));
        }
        allLore.add(MenuLayout.featureTogglesCardLore());
        allLore.add(MenuLayout.adminHubCardLore());
        allLore.add(MenuLayout.setupLegendLore());
        allLore.add(MenuLayout.featuresHeaderLore("skyblock"));
        allLore.add(MenuLayout.featureLore("LotusEnchants", true));
        allLore.add(MenuLayout.featureLore("LotusEnchants", false));
        allLore.add(MenuLayout.adminHeaderLore("skyblock",
                "super-easy"));
        for (String[] card : MenuLayout.ADMIN_CARDS) {
            allLore.add(MenuLayout.adminCardLore(card));
            check("admin name <=32 " + card[2],
                    MenuLayout.visibleLength(card[1]) <= 32);
        }
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            allLore.add(card.defaultLore());
            allLore.add(MenuLayout.lockedLore(card.desc,
                    card.module, "plugins"));
            allLore.add(MenuLayout.lockedLore(card.desc,
                    card.module, "mods"));
            check("card name <=32 " + card.id,
                    MenuLayout.visibleLength(card.name) <= 32);
        }
        allLore.add(java.util.Arrays.asList(
                MenuLayout.customItemFooter("&d&lLotus Token")));
        String[] jargon = {" lv", "dmg", " npc", " jar",
                "toggles set", "pool split", "hand-tuning",
                "re-apply", "dismiss"};
        int loreIndex = 0;
        for (java.util.List<String> lore : allLore) {
            loreIndex++;
            java.util.Set<String> seen =
                    new java.util.HashSet<String>();
            for (String line : lore) {
                check("lore <=32 #" + loreIndex + " " + line,
                        MenuLayout.visibleLength(line) <= 32);
                String plain = Text.strip(line).trim()
                        .toLowerCase(java.util.Locale.ROOT);
                if (!plain.isEmpty()) {
                    check("lore no dup #" + loreIndex + " " + line,
                            seen.add(plain));
                }
                for (String word : jargon) {
                    check("lore plain #" + loreIndex + " " + line,
                            !(" " + plain).contains(word));
                }
            }
            check("lore lines <=8 #" + loreIndex, lore.size() <= 8);
        }
        // Idempotent rebuild: old Lotus lines in any casing are
        // stripped anywhere, owner lines keep order, refresh 10x
        // is identical, footer written exactly once.
        java.util.List<String> messy = java.util.Arrays.asList(
                "&7A token of the Lotus.", "&d✦ custom ✦",
                "&9&lRARE · ITEM", "Stats:", "&e▶ Click to open",
                "&a&l✔ claimed", "&7Trade it in.",
                "&D&LCUSTOM · ITEM");
        java.util.List<String> fresh = java.util.Arrays.asList("",
                MenuLayout.customItemFooter("&d&lLotus Token"));
        java.util.List<String> rebuilt =
                MenuLayout.rebuildLore(messy, fresh);
        java.util.List<String> refreshed = rebuilt;
        for (int i = 0; i < 10; i++) {
            refreshed = MenuLayout.rebuildLore(refreshed, fresh);
        }
        eqS("rebuild refresh 10x identical", rebuilt, refreshed);
        eq("rebuild lines", 4L, rebuilt.size());
        eqS("rebuild owner line kept", "&7A token of the Lotus.",
                rebuilt.get(0));
        eqS("rebuild owner line 2 kept", "&7Trade it in.",
                rebuilt.get(1));
        eqS("rebuild footer once", "&d&lCUSTOM · ITEM",
                rebuilt.get(3));
        // Paper defaults carry the template wording exactly.
        String loreConfig = readRepoFile(
                "lotus-core/src/main/resources/config.yml");
        if (loreConfig != null) {
            String[] configLines = {
                    "&7Level: &b{level} &7/ {max_level}",
                    "&7Next Level: &b{next_level}",
                    "&7All prizes claimed.",
                    "&6{balance} {currency}",
                    "&c&lDifficulty: &f{difficulty}",
                    "&7Skill XP: &bx{skill_xp_mult}",
                    "&7Shop prices: &bx{shop_price_mult}",
                    "&77 skills, prizes at each level.",
                    "&7Claim Coins once every day.",
                    "&7Pay &6Coins &7once. Keep it forever.",
                    "&7Enchant the item in your hand.",
                    "&7Use earned keys to open crates.",
                    "&7Carry extra storage with you.",
                    "&7Buy, call and send away pets.",
                    "&7Share Boss &6Coins &7by damage.",
                    "&7Return to the server lobby.",
                    "&e▶ Click to teleport randomly"};
            for (String line : configLines) {
                check("config lore parity " + line,
                        loreConfig.contains(line));
            }
            check("config no dup profile discount",
                    !loreConfig.contains(
                            "&7Difficulty: &a{difficulty}"));
        }
        String loreMessages = readRepoFile(
                "lotus-core/src/main/resources/messages.yml");
        if (loreMessages != null) {
            String[] messageLines = {
                    "&7XP: &b{into} &7/ {needed}",
                    "&7Purse: &6{balance}",
                    "&a&lLevel {level}", "&6&lLevel {level}",
                    "&c&lLevel {level}",
                    "&7Prize: &6+{prize} {currency}",
                    "&7XP needed in total: &b{xp}",
                    "&d✦ Includes milestone: &6+{bonus}",
                    "&d✦ Unlocks Telekinesis here",
                    "&7You already got this prize.",
                    "&7Your next Level prize.",
                    "&7Reach this Level to earn it.",
                    "&7Extra Coins at this Level.",
                    "is not installed"};
            for (String line : messageLines) {
                check("messages lore parity " + line,
                        loreMessages.contains(line));
            }
        }
        // Mod parity: CoreModule renders through the shared
        // templates and carries none of the old lore strings.
        String modCore = readRepoFile(
                "platforms26/src/modules/core/CoreModule.java");
        if (modCore != null) {
            String[] templates = {"MenuLayout.profileLore",
                    "MenuLayout.levelLore", "MenuLayout.purseLore",
                    "MenuLayout.commandsLore",
                    "MenuLayout.difficultyLore",
                    "MenuLayout.setupHeaderLore",
                    "MenuLayout.profileCardLore",
                    "MenuLayout.setupDifficultyLore",
                    "MenuLayout.featureLore",
                    "MenuLayout.adminHeaderLore",
                    "MenuLayout.ADMIN_CARDS",
                    "MenuLayout.roadmapHeaderLore",
                    "MenuLayout.roadmapLevelLore",
                    "MenuLayout.roadmapLevelName",
                    "MenuLayout.legendClaimedLore"};
            for (String template : templates) {
                check("mod uses " + template,
                        modCore.contains(template));
            }
            String[] oldLore = {"toggles set", "Hand-tuning",
                    "Total XP:", "Emerald &f=",
                    "Applying reloads live", "Click flips"};
            for (String old : oldLore) {
                check("mod old lore gone " + old,
                        !modCore.contains(old));
            }
        }
        eqS("menu cardAtSlot rtp", "rtp",
                MenuLayout.cardAtSlot(31).id);
        // Branding v7 module colours on hub cards (name + lore hint).
        eqS("menu colour core violet", "&d",
                MenuLayout.cardById("level").colorCode());
        eqS("menu colour skills emerald", "&a",
                MenuLayout.cardById("skills").colorCode());
        eqS("menu colour shop gold", "&e",
                MenuLayout.cardById("shop").colorCode());
        eqS("menu colour world aqua", "&b",
                MenuLayout.cardById("rtp").colorCode());
        eqS("menu colour enchants crimson", "&c",
                MenuLayout.cardById("enchants").colorCode());
        eqS("menu colour chance orange", "&6",
                MenuLayout.cardById("crate").colorCode());
        eqS("menu colour gamble orange", "&6",
                MenuLayout.cardById("gamble").colorCode());
        eqS("menu crate module chance", "LotusChance",
                MenuLayout.cardById("crate").module);
        eqS("menu boss module world", "LotusWorld",
                MenuLayout.cardById("boss").module);
        eqS("menu pets module", "LotusPets",
                MenuLayout.cardById("pets").module);
        eqS("menu colour pets pink", "&d",
                MenuLayout.cardById("pets").colorCode());
        for (MenuLayout.Card card : MenuLayout.CARDS) {
            // Names keep module branding; click hints are &e.
            eqS("menu lore hint colour " + card.id, Boolean.TRUE,
                    card.action.startsWith("&e\u25b6 Click"));
            eqS("menu lore no dim label " + card.id, Boolean.FALSE,
                    card.defaultLore().toString().contains("&8"));
            eqS("menu lore compact " + card.id, Boolean.TRUE,
                    card.defaultLore().size() <= 8);
        }
        // Configured menu slots can never take frame/close/other
        // buttons (Round 1 GUI audit).
        java.util.Set<Integer> used =
                new java.util.HashSet<Integer>();
        eq("menu slot default profile", 4L,
                MenuLayout.resolveSlot(4, 4, used));
        used.add(Integer.valueOf(4));
        eq("menu slot frame rejected to default", 10L,
                MenuLayout.resolveSlot(0, 10, used));
        eq("menu slot close rejected to default", 10L,
                MenuLayout.resolveSlot(53, 10, used));
        eq("menu slot custom inner kept", 28L,
                MenuLayout.resolveSlot(28, 10, used));
        used.add(Integer.valueOf(10));
        eq("menu slot duplicate falls to free inner", 11L,
                MenuLayout.resolveSlot(10, 10, used));
        // GUI lore hard cap: 8 lines, footer preserved.
        java.util.List<String> longLore =
                io.github.ik4w4.lotus.core.util.Text.compactLore(
                        java.util.Arrays.asList("a", "b", "c", "d",
                                "e", "f", "g", "h", "i", "",
                                "rarity"));
        eq("lore capped at 8", 8L, longLore.size());
        eqS("lore cap keeps footer", "rarity",
                longLore.get(longLore.size() - 1));
        eqS("lore cap keeps blank before footer", "",
                longLore.get(longLore.size() - 2));
        // Cap reserves click + blank + footer, not just blank+footer.
        java.util.List<String> clickLore =
                io.github.ik4w4.lotus.core.util.Text.compactLore(
                        java.util.Arrays.asList("d1", "d2", "d3", "d4",
                                "d5", "d6", "d7",
                                "&e\u25b6 Click to buy", "",
                                "&9&l\u2726 RARE \u2726"));
        eq("lore click cap 8", 8L, clickLore.size());
        eqS("lore cap keeps click", "&e\u25b6 Click to buy",
                clickLore.get(5));
        eqS("lore cap click blank", "", clickLore.get(6));
        // Duplicate click hint / YOU WON collapse to one copy.
        java.util.List<String> dupLore =
                io.github.ik4w4.lotus.core.util.Text.compactLore(
                        java.util.Arrays.asList("&a\u2714 YOU WON",
                                "&7Chance: 1%", "&a\u2714 YOU WON",
                                "&e\u25b6 Click to open",
                                "&e\u25b6 Click to open", "",
                                "&6&l\u2726 LEGENDARY \u2726"));
        eq("lore dedupe size", 5L, dupLore.size());
        // Keep-last: the surviving YOU WON sits by the footer.
        eqS("lore dedupe won kept last", "&a\u2714 YOU WON",
                dupLore.get(1));
        // Last blank wins: blank before footer, not mid-lore blank.
        java.util.List<String> blankLore =
                io.github.ik4w4.lotus.core.util.Text.compactLore(
                        java.util.Arrays.asList("desc", "", "detail",
                                "click hint", "", "footer"));
        eq("lore one blank size", 5L, blankLore.size());
        eqS("lore blank before footer", "", blankLore.get(3));
        eqS("item non-item fallback", "STONE",
                new ItemBuilder(org.bukkit.Material.WATER)
                        .material().name());
        eqS("item of non-item fallback", "STONE",
                ItemBuilder.of("WATER").material().name());
        // One proc per event/mechanic across modules.
        Object fakeEvent = new Object();
        eqS("claim first wins", Boolean.TRUE,
                io.github.ik4w4.lotus.core.api.EffectClaim.claim(
                        fakeEvent,
                        io.github.ik4w4.lotus.core.api.EffectClaim.CRIT));
        eqS("claim second stands down", Boolean.FALSE,
                io.github.ik4w4.lotus.core.api.EffectClaim.claim(
                        fakeEvent,
                        io.github.ik4w4.lotus.core.api.EffectClaim.CRIT));
        eqS("claim other mechanic free", Boolean.TRUE,
                io.github.ik4w4.lotus.core.api.EffectClaim.claim(
                        fakeEvent,
                        io.github.ik4w4.lotus.core.api.EffectClaim.EXTRA_DROP));
        eqS("claim other event free", Boolean.TRUE,
                io.github.ik4w4.lotus.core.api.EffectClaim.claim(
                        new Object(),
                        io.github.ik4w4.lotus.core.api.EffectClaim.CRIT));
        // Navigation standard: header 4, Back 45, Previous 47,
        // page 49, Next 51, Close 53, 54 slots; only GUI cards
        // mark the opened-from-menu token.
        eq("nav size", 54L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.SIZE);
        eq("nav header slot", 4L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.HEADER_SLOT);
        eq("nav back slot", 45L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.BACK_SLOT);
        eq("nav prev slot", 47L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.PREV_SLOT);
        eq("nav page slot", 49L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.PAGE_SLOT);
        eq("nav next slot", 51L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.NEXT_SLOT);
        eq("nav close slot", 53L,
                io.github.ik4w4.lotus.core.api.GuiNavigation.CLOSE_SLOT);
        eqS("nav back material", "ARROW",
                io.github.ik4w4.lotus.core.api.GuiNavigation.BACK_MATERIAL);
        eqS("nav prev material", "ARROW",
                io.github.ik4w4.lotus.core.api.GuiNavigation.PREV_MATERIAL);
        eqS("nav page material", "BOOK",
                io.github.ik4w4.lotus.core.api.GuiNavigation.PAGE_MATERIAL);
        eqS("nav next material", "SPECTRAL_ARROW",
                io.github.ik4w4.lotus.core.api.GuiNavigation.NEXT_MATERIAL);
        eqS("nav close material barrier", "BARRIER",
                io.github.ik4w4.lotus.core.api.GuiNavigation.CLOSE_MATERIAL);
        eqS("nav back name", "&e\u2190 Back to Menu",
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .backName("Menu"));
        eqS("nav back lore", "&e\u25b6 Click to go back",
                io.github.ik4w4.lotus.core.api.GuiNavigation.backLore());
        eqS("nav close name", "&c\u2716 Close",
                io.github.ik4w4.lotus.core.api.GuiNavigation.closeName());
        eqS("nav close lore", "&e\u25b6 Click to close",
                io.github.ik4w4.lotus.core.api.GuiNavigation.closeLore());
        eqS("nav prev name", "&e\u25c0 Previous Page",
                io.github.ik4w4.lotus.core.api.GuiNavigation.prevName());
        eqS("nav next name", "&eNext Page \u25b6",
                io.github.ik4w4.lotus.core.api.GuiNavigation.nextName());
        eqS("nav page name", "&ePage 2 &7/ 6",
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .pageName(2, 6));
        // Setup wizard (54 canonical): header 4, Back 45, Close 53.
        eq("setup size", 54L,
                io.github.ik4w4.lotus.core.gui.SetupGui.SIZE);
        eq("setup header slot", 4L,
                io.github.ik4w4.lotus.core.gui.SetupGui.HEADER_SLOT);
        eq("setup back slot", 45L,
                io.github.ik4w4.lotus.core.gui.SetupGui.BACK_SLOT);
        eq("setup close slot", 53L,
                io.github.ik4w4.lotus.core.gui.SetupGui.CLOSE_SLOT);
        for (String id : new String[]{"skills", "quests", "jobs",
                "level", "perks", "enchants", "shop", "sell", "crate",
                "gamble", "backpack", "pets", "boss"}) {
            eqS("menu card opens gui " + id, Boolean.TRUE,
                    MenuLayout.cardById(id).opensGui());
        }
        for (String id : new String[]{"daily", "claim",
                "home", "rtp", "lobby", "rules"}) {
            eqS("menu card no gui " + id, Boolean.FALSE,
                    MenuLayout.cardById(id).opensGui());
        }
        java.util.UUID navPlayer = java.util.UUID.randomUUID();
        io.github.ik4w4.lotus.core.api.GuiNavigation
                .markMenuOriginAt(navPlayer, 1000L);
        eqS("menu origin consumed once", Boolean.TRUE,
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .consumeMenuOriginAt(navPlayer, 2000L));
        eqS("menu origin not twice", Boolean.FALSE,
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .consumeMenuOriginAt(navPlayer, 2000L));
        io.github.ik4w4.lotus.core.api.GuiNavigation
                .markMenuOriginAt(navPlayer, 1000L);
        eqS("menu origin expires", Boolean.FALSE,
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .consumeMenuOriginAt(navPlayer,
                                1000L + io.github.ik4w4.lotus.core.api
                                        .GuiNavigation.ORIGIN_TTL_MS + 1L));
        eqS("direct open no origin", Boolean.FALSE,
                io.github.ik4w4.lotus.core.api.GuiNavigation
                        .consumeMenuOrigin(java.util.UUID.randomUUID()));

        // Text: '&' codes
        eqS("color basic", "\u00a7aHi \u00a7lBold", Text.color("&aHi &lBold"));
        eqS("color uppercase code", "\u00a7aHi", Text.color("&AHi"));
        eqS("color invalid code kept", "&zHi", Text.color("&zHi"));
        eqS("color trailing amp", "Hi&", Text.color("Hi&"));
        eqS("color null", "", Text.color(null));
        eqS("color reset", "\u00a7r", Text.color("&r"));

        // Text: &#RRGGBB hex, both tiers
        eqS("hex full string", "\u00a7x\u00a7f\u00a7f\u00a70\u00a70\u00a70\u00a70",
                Text.color("&#FF0000"));
        eqS("hex inline", "a\u00a7x\u00a71\u00a72\u00a73\u00a7a\u00a7b\u00a7cb",
                Text.color("a&#123AbCb"));
        eqS("hex plus codes", "\u00a7x\u00a7a\u00a7a\u00a7b\u00a7b\u00a7c\u00a7c\u00a7lX",
                Text.color("&#aabbcc&lX"));
        eqS("hex invalid kept", "&#GGGGGG", Text.color("&#GGGGGG"));
        eqS("hex short kept", "&#FFF", Text.color("&#FFF"));
        eqS("hex two", "\u00a7x\u00a71\u00a71\u00a72\u00a72\u00a73\u00a73"
                + "\u00a7x\u00a74\u00a74\u00a75\u00a75\u00a76\u00a76",
                Text.color("&#112233&#445566"));

        // Text.fill placeholders
        eqS("fill varargs", "Steve has 100 Coins",
                Text.fill("{player} has {coins} {currency}",
                        "player", "Steve", "coins", 100, "currency", "Coins"));
        eqS("fill unknown kept", "Steve {nope}",
                Text.fill("{player} {nope}", "player", "Steve"));
        eqS("fill null value", "[]", Text.fill("[{x}]", "x", null));
        eqS("fill trailing key ignored", "{x}", Text.fill("{x}", "x"));
        eqS("fill null template", "", Text.fill(null, "x", 1));
        Map<String, Object> values = new HashMap<String, Object>();
        values.put("player", "Alex");
        values.put("level", 42);
        eqS("fill map", "Alex Lv42", Text.fill("{player} Lv{level}", values));
        eqS("fill map unknown kept", "{zzz}", Text.fill("{zzz}", values));
        eqS("fill does not colour", "&aSteve",
                Text.fill("&a{player}", "player", "Steve"));

        // Validate clamps (config safety)
        eq("clamp long low", 0L, Validate.clampLong(-5L, 0L, 10L));
        eq("clamp long high", 10L, Validate.clampLong(99L, 0L, 10L));
        eq("clamp long inside", 5L, Validate.clampLong(5L, 0L, 10L));
        eq("clamp int rows", 6L, Validate.clampInt(9, 1, 6));
        eqD("clamp double nan fallback", 1.2,
                Validate.clampDouble(Double.NaN, 0.0, 10.0, 1.2));
        eqD("clamp double infinite fallback", 1.2,
                Validate.clampDouble(Double.POSITIVE_INFINITY, 0.0, 10.0, 1.2));
        eqD("clamp double high", 90.0, Validate.clampDouble(150.0, 0.0, 90.0, 0.0));
        eqS("nonBlank blank", "Coins", Validate.nonBlank("  ", "Coins"));
        eqS("nonBlank trims", "Gems", Validate.nonBlank(" Gems ", "Coins"));
        eqS("safe file plain", Boolean.TRUE, Validate.isSafeFileName("lotus.db"));
        eqS("safe file traversal", Boolean.FALSE, Validate.isSafeFileName("../evil.db"));
        eqS("safe file subdir", Boolean.FALSE, Validate.isSafeFileName("sub/lotus.db"));
        eqS("safe file blank", Boolean.FALSE, Validate.isSafeFileName(" "));

        // Pay tax: floor(amount * bp / 10000)
        eq("tax zero rate", 0L, CoinMath.taxFor(1000L, 0));
        eq("tax 5% of 1000", 50L, CoinMath.taxFor(1000L, 500));
        eq("tax floors", 0L, CoinMath.taxFor(19L, 500));
        eq("tax 90% of 100", 90L, CoinMath.taxFor(100L, 9000));
        eq("tax huge no overflow", 4500000000000000000L,
                CoinMath.taxFor(9000000000000000000L, 5000));

        // Formatting edge: Long.MIN_VALUE must not overflow on negation
        eqS("format min long", "-9,223,372,036,854,775,808",
                CoinMath.format(Long.MIN_VALUE));

        // Progress bar plain ASCII (screenshot tofu fix)
        eqS("bar empty", "----------", Text.progressBar(0.0, 10));
        eqS("bar half", "|||||-----", Text.progressBar(0.5, 10));
        eqS("bar full", "||||||||||", Text.progressBar(1.0, 10));
        eqS("bar custom chars", "###--", Text.progressBar(0.6, 5, "#", "-"));
        // Level roadmap paging: Lv2-22/23-43/44-64/65-85/86-106/107-120
        eq("level pages 120", 6L, LevelGui.pages(120));
        eq("level page for Lv1", 0L, LevelGui.pageForLevel(1, 120));
        eq("level page for Lv22", 1L, LevelGui.pageForLevel(22, 120));
        eq("level page for Lv119", 5L, LevelGui.pageForLevel(119, 120));
        eq("level page for Lv120", 5L, LevelGui.pageForLevel(120, 120));

        difficultyTests();
        messagesTests();
        routerTests();
        presetTests();
        pluginYmlTests();
        apiTests(curve);
        celebrationTests(curve);
        screenshotTests();
        configEditorTests();
        externalEconomyTests();
        profileTests();
        configCommandBugTests();
        persistenceTests();
        adventureTests();
        System.out.println("CoreLogicTest: " + passed + " passed, " + failed + " failed");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // Difficulty preset table, scaling, clamping and config parsing.
    private static void difficultyTests() {
        Difficulty se = Difficulty.preset("super-easy");
        eqS("preset super-easy name", "super-easy", se.preset);
        eqD("super-easy skillXp", 2.6667, se.skillXp);
        eqD("super-easy levelXp", 2.0, se.levelXp);
        eqD("super-easy coins", 2.0, se.coins);
        eqD("super-easy shopPrice", 0.75, se.shopPrice);
        eqD("super-easy claimCost", 0.5, se.claimCost);
        Difficulty easy = Difficulty.preset("easy");
        eqD("easy skillXp", 1.5, easy.skillXp);
        eqD("easy levelXp", 1.25, easy.levelXp);
        eqD("easy coins", 1.5, easy.coins);
        eqD("easy shopPrice", 0.9, easy.shopPrice);
        eqD("easy claimCost", 0.75, easy.claimCost);
        eqS("preset normal is NORMAL", Boolean.TRUE,
                Difficulty.preset("normal") == Difficulty.NORMAL);
        eqD("NORMAL skillXp", 1.0, Difficulty.NORMAL.skillXp);
        Difficulty hard = Difficulty.preset("hard");
        eqD("hard skillXp", 0.6, hard.skillXp);
        eqD("hard levelXp", 0.75, hard.levelXp);
        eqD("hard coins", 0.75, hard.coins);
        eqD("hard shopPrice", 1.25, hard.shopPrice);
        eqD("hard claimCost", 1.5, hard.claimCost);
        // Purchasing power coins/shopPrice: 2.67 / 1.67 / 1 / 0.6.
        eqS("power super-easy", Boolean.TRUE,
                Math.abs(se.coins / se.shopPrice - 2.6667) < 0.001);
        eqS("power hard", Boolean.TRUE,
                Math.abs(hard.coins / hard.shopPrice - 0.6) < 0.001);
        eqS("preset unknown null", Boolean.TRUE, Difficulty.preset("nightmare") == null);
        eqS("preset custom null (config-defined)", Boolean.TRUE,
                Difficulty.preset("custom") == null);
        eqS("preset null null", Boolean.TRUE, Difficulty.preset(null) == null);
        eqS("preset normalized", "super-easy",
                Difficulty.preset(" Super_Easy ").preset);

        // scale: round(base*mult), base<=0 unchanged, positive min 1.
        eq("scale log 3 super-easy -> 8", 8L, Difficulty.scale(3L, se.skillXp));
        eq("scale normal identity", 100L, Difficulty.scale(100L, 1.0));
        eq("scale rounds half up", 3L, Difficulty.scale(5L, 0.5));
        eq("scale min 1", 1L, Difficulty.scale(1L, 0.1));
        eq("scale zero stays zero", 0L, Difficulty.scale(0L, 2.0));
        eq("scale negative unchanged", -50L, Difficulty.scale(-50L, 2.0));
        eq("scale hard coins", 75L, Difficulty.scale(100L, hard.coins));

        // Constructor clamps 0.1..10, NaN -> 1.0, blank name -> custom.
        Difficulty clamped = new Difficulty("custom", 0.0, 99.0, Double.NaN, -5.0, 1.0);
        eqD("clamp low", 0.1, clamped.skillXp);
        eqD("clamp high", 10.0, clamped.levelXp);
        eqD("clamp NaN to 1", 1.0, clamped.coins);
        eqD("clamp negative", 0.1, clamped.shopPrice);
        eqS("blank preset name custom", "custom",
                new Difficulty(" ", 1, 1, 1, 1, 1).preset);
        eqS("format 2.6667", "2.6667", Difficulty.format(2.6667));
        eqS("format 1.25", "1.25", Difficulty.format(1.25));
        eqS("format 2", "2", Difficulty.format(2.0));

        // Config parsing: default, overrides, custom, invalid fallback.
        try {
            java.util.logging.Logger log =
                    java.util.logging.Logger.getLogger("lotus-test-diff");
            log.setUseParentHandlers(false);
            CoreConfig def = coreConfig(log, "");
            eqS("config default preset normal", "normal", def.difficulty.preset);
            eqD("config default skillXp", 1.0, def.difficulty.skillXp);
            eq("config difficulty button slot 42", 42L, def.buttonDifficulty.slot);
            eq("config default max-balance 100T", 100000000000000L, def.maxBalance);
            eq("config menu cards", 19L, def.menuCards.size());
            eq("config menu profile slot", 4L, def.buttonProfile.slot);
            eq("config menu close slot standard", 53L,
                    io.github.ik4w4.lotus.core.gui.MenuLayout.CLOSE_SLOT);
            eqS("config menu checker gray", "GRAY_STAINED_GLASS_PANE",
                    def.menuChecker.name());
            eqS("config menu filler black", "BLACK_STAINED_GLASS_PANE",
                    def.menuFiller.name());
            eqS("config menu corner purple", "PURPLE_STAINED_GLASS_PANE",
                    def.menuCorner.name());
            CoreConfig over = coreConfig(log,
                    "difficulty:\n  preset: easy\n  presets:\n    easy:\n"
                    + "      coins: 3.0\n      shop-price: 99.0\n");
            eqS("config override preset", "easy", over.difficulty.preset);
            eqD("config override coins", 3.0, over.difficulty.coins);
            eqD("config override keeps table skillXp", 1.5, over.difficulty.skillXp);
            eqD("config override clamped to 10", 10.0, over.difficulty.shopPrice);
            CoreConfig custom = coreConfig(log,
                    "difficulty:\n  preset: custom\n  custom:\n"
                    + "    skill-xp: 3.5\n    claim-cost: 0.5\n");
            eqS("config custom preset", "custom", custom.difficulty.preset);
            eqD("config custom skillXp", 3.5, custom.difficulty.skillXp);
            eqD("config custom claimCost", 0.5, custom.difficulty.claimCost);
            eqD("config custom unset defaults 1", 1.0, custom.difficulty.coins);
            CoreConfig bad = coreConfig(log,
                    "difficulty:\n  preset: nightmare\n");
            eqS("config invalid preset falls back normal",
                    "normal", bad.difficulty.preset);
            eqD("config invalid fallback skillXp", 1.0, bad.difficulty.skillXp);
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            // Same classic-classpath SnakeYAML mismatch as messagesTests;
            // these run for real on the modern classpath.
            System.out.println("SKIP difficulty config tests (classpath"
                    + " SnakeYAML mismatch): " + e);
        } catch (Exception e) {
            failed++;
            System.out.println("FAIL difficulty config tests threw: " + e);
        }
    }

    private static CoreConfig coreConfig(java.util.logging.Logger log, String yaml) {
        org.bukkit.configuration.file.YamlConfiguration config =
                new org.bukkit.configuration.file.YamlConfiguration();
        try {
            config.loadFromString(yaml);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return new CoreConfig(log, config);
    }

    // Old messages.yml (missing newer keys) must serve bundled defaults,
    // append them to the file, keep edits/comments, and never show an
    // error string for a key that exists nowhere.
    private static void messagesTests() {
        eqS("humanize gui-level-name", "Level", Messages.humanize("gui-level-name"));
        eqS("humanize header", "Level Header", Messages.humanize("gui-level-header-name"));
        eqS("humanize nested", "Cant Afford", Messages.humanize("claim.cant-afford"));
        eqS("humanize plain", "Player Only", Messages.humanize("player-only"));
        eqS("humanize null", "Message", Messages.humanize(null));
        try {
            java.io.File dir = java.nio.file.Files.createTempDirectory("lotus-msg").toFile();
            java.io.File file = new java.io.File(dir, "messages.yml");
            java.nio.file.Files.write(file.toPath(),
                    ("# my comment\nbalance: \"&7Custom {amount}\"\n"
                    + "admin:\n  usage: \"&7mine\"\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String bundled = "prefix: \"\"\n"
                    + "balance: \"&7Purse {amount}\"\n"
                    + "gui-level-name: \"&b&lLevel {level}\"\n"
                    + "gui-level-lore:\n  - \"&7Prize {prize}\"\n  - \"&8Lotus\"\n"
                    + "admin:\n  usage: \"&7default usage\"\n"
                    + "  reloaded: \"&aReloaded\"\n"
                    + "help:\n  commands:\n    - \"&e/help\"\n";
            java.util.logging.Logger log = java.util.logging.Logger.getLogger("lotus-test");
            log.setUseParentHandlers(false);
            final java.util.List<String> warnings = new java.util.ArrayList<String>();
            log.addHandler(new java.util.logging.Handler() {
                public void publish(java.util.logging.LogRecord r) {
                    if (r.getLevel() == java.util.logging.Level.WARNING) {
                        warnings.add(r.getMessage());
                    }
                }
                public void flush() { }
                public void close() { }
            });
            Messages m = new Messages(file, new java.io.ByteArrayInputStream(
                    bundled.getBytes(java.nio.charset.StandardCharsets.UTF_8)), log);
            eqS("old file: bundled gui-level-name", "\u00a7b\u00a7lLevel 5",
                    m.get("gui-level-name", "level", 5));
            eqS("old file: edit kept", "\u00a77Custom 9",
                    m.get("balance", "amount", 9));
            eq("old file: bundled list", 2L, m.getList("gui-level-lore", "prize", 1).size());
            eqS("old file: nested subkey from defaults", "\u00a7aReloaded",
                    m.get("admin.reloaded"));
            eq("old file: bundled nested list", 1L, m.getList("help.commands").size());
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            eqS("merge: comment kept", Boolean.TRUE, text.contains("# my comment"));
            eqS("merge: gui key appended", Boolean.TRUE, text.contains("gui-level-name:"));
            eqS("merge: whole section appended", Boolean.TRUE,
                    text.contains("help:") && text.contains("commands:"));
            eq("merge: no duplicate admin section", 1L,
                    text.split("(?m)^admin:", -1).length - 1);
            long size = file.length();
            m.reload(file, new java.io.ByteArrayInputStream(
                    bundled.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            eq("merge: idempotent", size, file.length());
            eqS("unknown key humanized", "Totally Unknown Key",
                    m.get("totally-unknown-key"));
            m.get("totally-unknown-key");
            int unknownWarnings = 0;
            for (String w : warnings) if (w.contains("totally-unknown-key")) unknownWarnings++;
            eq("unknown key warned once", 1L, unknownWarnings);
            eq("unknown list empty", 0L, m.getList("no-such-lore").size());
            java.io.File fresh = new java.io.File(dir, "fresh/messages.yml");
            Messages m2 = new Messages(fresh, new java.io.ByteArrayInputStream(
                    bundled.getBytes(java.nio.charset.StandardCharsets.UTF_8)), log);
            eqS("missing file created from defaults", "\u00a7b\u00a7lLevel 2",
                    m2.get("gui-level-name", "level", 2));
            eqS("missing file written", Boolean.TRUE, fresh.exists());
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            // Build script test classpath pairs the 1.16.5 API with
            // SnakeYAML 2.2, which cannot construct YamlConfiguration.
            // These cases run for real on the modern classpath.
            System.out.println("SKIP messages file tests (classpath SnakeYAML mismatch): " + e);
        } catch (Exception e) {
            failed++;
            System.out.println("FAIL messages tests threw: " + e);
        }
    }

    // /lotus router: registration, clash rules, visibility, suggestion.
    private static void routerTests() {
        LotusSubcommand noop = new LotusSubcommand() {
            public boolean execute(org.bukkit.command.CommandSender sender,
                                   String[] args) {
                return true;
            }
        };
        SubcommandRouter router = new SubcommandRouter();
        eqS("router register menu", Boolean.TRUE,
                router.register("menu", "lotus.use", "/lotus menu", "menu",
                        false, noop));
        eqS("router register eco admin", Boolean.TRUE,
                router.register("eco", "lotus.admin", "/lotus eco", "eco",
                        true, noop));
        eqS("router register version alias info", Boolean.TRUE,
                router.register("version", null, "/lotus version", "ver",
                        false, noop, "info"));
        eqS("router lookup alias", "version", router.lookup("INFO").name);
        eqS("router lookup case-insensitive", "menu",
                router.lookup("MeNu").name);
        eqS("router lookup unknown null", Boolean.TRUE,
                router.lookup("nope") == null);
        eqS("router invalid name rejected", Boolean.FALSE,
                router.register("bad name", null, null, null, false, noop));
        eqS("router null handler rejected", Boolean.FALSE,
                router.register("x", null, null, null, false, null));
        eqS("router alias clash rejected", Boolean.FALSE,
                router.register("other", null, null, null, false, noop, "info"));
        eqS("router name clash with alias rejected", Boolean.FALSE,
                router.register("info", null, null, null, false, noop));
        eqS("router re-register same name ok", Boolean.TRUE,
                router.register("menu", "lotus.use", "/lotus menu", "menu2",
                        false, noop));
        eq("router entry count after re-register", 3L, router.entries().size());
        java.util.function.Predicate<String> player =
                node -> node.equals("lotus.use");
        java.util.function.Predicate<String> admin = node -> true;
        eq("router visible to player", 2L, router.visible(player).size());
        eq("router visible to admin", 3L, router.visible(admin).size());
        eqS("router completable hides admin", Boolean.FALSE,
                router.completableNames(player).contains("eco"));
        eqS("router completable has alias", Boolean.TRUE,
                router.completableNames(player).contains("info"));
        eqS("suggest typo menu", "menu", router.suggest("men", player));
        eqS("suggest typo version", "version",
                router.suggest("verson", player));
        eqS("suggest hides admin eco from player", Boolean.TRUE,
                router.suggest("eco1", player) == null
                        || !router.suggest("eco1", player).equals("eco"));
        eqS("suggest eco for admin", "eco", router.suggest("eco1", admin));
        eqS("suggest far word null", Boolean.TRUE,
                router.suggest("zzzzzz", admin) == null);
        eq("levenshtein same", 0L, SubcommandRouter.levenshtein("menu", "menu"));
        eq("levenshtein one sub", 1L,
                SubcommandRouter.levenshtein("menu", "menx"));
        eq("levenshtein kitten", 3L,
                SubcommandRouter.levenshtein("kitten", "sitting"));
        eqS("looksAdmin lotus.admin", Boolean.TRUE,
                SubcommandRouter.looksAdmin("lotus.admin"));
        eqS("looksAdmin shop.admin", Boolean.TRUE,
                SubcommandRouter.looksAdmin("lotus.shop.admin"));
        eqS("looksAdmin others", Boolean.TRUE,
                SubcommandRouter.looksAdmin("lotus.balance.others"));
        eqS("looksAdmin use false", Boolean.FALSE,
                SubcommandRouter.looksAdmin("lotus.use"));
        // Help filtering: admin usage never leaks to players, even
        // when an admin entry was registered with a player node.
        SubcommandRouter leak = new SubcommandRouter();
        leak.register("menu", "lotus.use", "/lotus menu", "menu",
                false, noop);
        leak.register("eco", "lotus.admin", "/lotus eco", "eco",
                true, noop);
        leak.register("wipe", "lotus.use", "/lotus wipe", "wipe",
                true, noop);
        leak.register("shopadmin", "lotus.shop.admin",
                "/lotus shopadmin", "shop admin", true, noop);
        java.util.function.Predicate<String> shopMod =
                node -> node.equals("lotus.use")
                        || node.equals("lotus.shop.admin");
        eq("help player sees player only", 1L,
                leak.helpVisible(player, false).size());
        eqS("help player no eco usage", Boolean.FALSE,
                leak.helpVisible(player, false).toString()
                        .contains("eco"));
        eq("help admin sender sees all", 4L,
                leak.helpVisible(admin, true).size());
        eq("help shop mod sees own admin", 2L,
                leak.helpVisible(shopMod, false).size());
        eqS("complete player hides admin", Boolean.FALSE,
                leak.completableNames(player, false).contains("wipe"));
        eqS("complete admin has wipe", Boolean.TRUE,
                leak.completableNames(admin, true).contains("wipe"));
        eqS("suggest hides leaked admin", Boolean.TRUE,
                leak.suggest("wipe1", player, false) == null
                        || !leak.suggest("wipe1", player, false)
                                .equals("wipe"));
        eqS("router setPermission", Boolean.TRUE,
                router.setPermission("eco", "custom.admin"));
        eqS("router permission updated", "custom.admin",
                router.lookup("eco").permission());
        eqS("router unregister", Boolean.TRUE, router.unregister("version"));
        eqS("router alias gone after unregister", Boolean.TRUE,
                router.lookup("info") == null);
    }

    // LuckPerms preset plan: exact groups/nodes/weights/prefix/parents,
    // and the skip-existing decision.
    private static void presetTests() {
        java.util.List<LuckPermsPresets.GroupPlan> plan =
                LuckPermsPresets.plan();
        eq("preset group count", 4L, plan.size());
        eqS("preset default name", "default", plan.get(0).name);
        eq("preset default weight", 10L, plan.get(0).weight);
        eqS("preset default no prefix", Boolean.TRUE,
                plan.get(0).prefix == null);
        eqS("preset default nodes", "[lotus.player]",
                plan.get(0).nodes.toString());
        eqS("preset default no parent", Boolean.TRUE,
                plan.get(0).parent == null);
        eqS("preset member prefix", "&a[MEMBER]", plan.get(1).prefix);
        eq("preset member weight", 50L, plan.get(1).weight);
        eqS("preset member nodes", "[lotus.rank.member, lotus.player]",
                plan.get(1).nodes.toString());
        eqS("preset member inherits default", "default", plan.get(1).parent);
        eqS("preset admin prefix", "&c&l[ADMIN]", plan.get(2).prefix);
        eq("preset admin weight", 80L, plan.get(2).weight);
        eqS("preset admin nodes", "[lotus.admin, lotus.rank.admin]",
                plan.get(2).nodes.toString());
        eqS("preset admin inherits member", "member", plan.get(2).parent);
        eqS("preset owner prefix", "&c&l[OWNER]", plan.get(3).prefix);
        eq("preset owner weight", 100L, plan.get(3).weight);
        eqS("preset owner nodes no wildcard by default",
                "[lotus.admin, lotus.rank.owner]",
                plan.get(3).nodes.toString());
        check("preset default plan has no wildcard anywhere",
                !plan.toString().contains("*")
                        && !plan.get(3).nodes.contains("*"));
        eqS("preset owner wildcard only on explicit opt-in", "[*]",
                LuckPermsPresets.plan(true).get(3).nodes.toString());
        eqS("preset plan() is the no-wildcard plan",
                LuckPermsPresets.plan(false).get(3).nodes.toString(),
                plan.get(3).nodes.toString());
        eqS("preset owner inherits admin", "admin", plan.get(3).parent);
        java.util.Set<String> none = new java.util.HashSet<String>();
        eq("preset create all when none exist", 4L,
                LuckPermsPresets.toCreate(none).size());
        eq("preset skip none when none exist", 0L,
                LuckPermsPresets.toSkip(none).size());
        java.util.Set<String> stock = new java.util.HashSet<String>(
                java.util.Arrays.asList("default"));
        eq("preset stock LP skips default only", 3L,
                LuckPermsPresets.toCreate(stock).size());
        eqS("preset shouldSkip case-insensitive", Boolean.TRUE,
                LuckPermsPresets.shouldSkip("admin",
                        new java.util.HashSet<String>(
                                java.util.Arrays.asList("ADMIN"))));
        eqS("preset shouldSkip absent false", Boolean.FALSE,
                LuckPermsPresets.shouldSkip("owner", stock));
        java.util.Set<String> all = new java.util.HashSet<String>(
                java.util.Arrays.asList("default", "member", "admin", "owner"));
        eq("preset create none when all exist", 0L,
                LuckPermsPresets.toCreate(all).size());
        eq("preset skip all when all exist", 4L,
                LuckPermsPresets.toSkip(all).size());
    }

    // plugin.yml permission tree: player defaults true, NO admin node
    // defaults true, parents carry the suite children, softdepend LP.
    private static void pluginYmlTests() {
        String[] paths = {
            "lotus-core/src/main/resources/plugin.yml",
            "src/main/resources/plugin.yml",
            "../lotus-core/src/main/resources/plugin.yml"};
        String text = null;
        for (String path : paths) {
            java.io.File file = new java.io.File(path);
            if (file.exists()) {
                try {
                    text = new String(java.nio.file.Files.readAllBytes(
                            file.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception e) {
                    text = null;
                }
                break;
            }
        }
        if (text == null) {
            System.out.println("SKIP plugin.yml tests (file not found from "
                    + new java.io.File(".").getAbsolutePath() + ")");
            return;
        }
        eqS("plugin.yml softdepend LuckPerms", Boolean.TRUE,
                text.contains("softdepend: [Vault, LuckPerms, PlaceholderAPI, AuthMe"));
        java.util.Map<String, String> defaults =
                new java.util.LinkedHashMap<String, String>();
        java.util.Map<String, java.util.List<String>> children =
                new java.util.LinkedHashMap<String, java.util.List<String>>();
        String current = null;
        boolean inChildren = false;
        boolean inPermissions = false;
        for (String line : text.split("\n")) {
            if (line.startsWith("permissions:")) {
                inPermissions = true;
                continue;
            }
            if (!inPermissions) {
                continue;
            }
            java.util.regex.Matcher perm = java.util.regex.Pattern
                    .compile("^  ([a-z0-9.*]+):\\s*$").matcher(line);
            java.util.regex.Matcher def = java.util.regex.Pattern
                    .compile("^    default: (\\S+)\\s*$").matcher(line);
            java.util.regex.Matcher child = java.util.regex.Pattern
                    .compile("^      ([a-z0-9.*]+): true\\s*$").matcher(line);
            if (perm.matches()) {
                current = perm.group(1);
                inChildren = false;
            } else if (def.matches() && current != null) {
                defaults.put(current, def.group(1));
            } else if (line.equals("    children:")) {
                inChildren = true;
                children.put(current, new java.util.ArrayList<String>());
            } else if (child.matches() && inChildren && current != null) {
                children.get(current).add(child.group(1));
            }
        }
        eqS("lotus.player default true", "true", defaults.get("lotus.player"));
        eqS("lotus.use default true", "true", defaults.get("lotus.use"));
        eqS("lotus.admin default op", "op", defaults.get("lotus.admin"));
        eqS("lotus.balance.others default op", "op",
                defaults.get("lotus.balance.others"));
        eqS("lotus.level.others default op", "op",
                defaults.get("lotus.level.others"));
        for (java.util.Map.Entry<String, String> entry : defaults.entrySet()) {
            String node = entry.getKey();
            boolean adminish = node.endsWith(".admin")
                    || node.endsWith(".others") || node.startsWith("lotus.rank.")
                    || node.equals("lotus.claim.bypass");
            if (adminish) {
                eqS("no admin default true: " + node, Boolean.FALSE,
                        "true".equals(entry.getValue()));
            }
        }
        eqS("lotus.player children", Boolean.TRUE,
                children.get("lotus.player").containsAll(java.util.Arrays.asList(
                        "lotus.use", "lotus.skills.use", "lotus.shop.use",
                        "lotus.world.use")));
        eqS("lotus.player has no others child", Boolean.FALSE,
                children.get("lotus.player").contains("lotus.balance.others"));
        eqS("lotus.admin children", Boolean.TRUE,
                children.get("lotus.admin").containsAll(java.util.Arrays.asList(
                        "lotus.skills.admin", "lotus.shop.admin",
                        "lotus.world.admin", "lotus.balance.others",
                        "lotus.level.others")));
        eqS("rank flags declared false", "false",
                defaults.get("lotus.rank.owner"));
    }

    // API facade, module registry, builders, text helpers, level set/add.
    private static void apiTests(LevelCurve curve) {
        eqS("API_VERSION", "1.1", LotusAPI.API_VERSION);
        eq("API_VERSION_MAJOR", 1L, LotusAPI.API_VERSION_MAJOR);
        PlayerStore store = new PlayerStore();
        java.util.UUID uuid = java.util.UUID.randomUUID();
        PlayerData data = new PlayerData(uuid, "Steve", 500L, 0L, 0L, 0L);
        store.put(data);
        LevelService level = new LevelService(store, null, null, curve, 6);
        LotusCoreApi api = new LotusCoreApi(null, level, store, "Coins");
        eqS("apiVersion matches facade", LotusAPI.API_VERSION, api.apiVersion());
        eqS("registerModule ok", Boolean.TRUE,
                api.registerModule("LotusCore", "0.1.0"));
        eqS("registerModule blank rejected", Boolean.FALSE,
                api.registerModule(" ", "1"));
        api.registerModule("LotusHello", "1.0.0");
        api.registerModule("lotuscore", "0.2.0");
        eq("modules count after update", 2L, api.modules().size());
        eqS("module lookup case-insensitive", "0.2.0",
                api.module("LOTUSCORE").version);
        eqS("module unknown null", Boolean.TRUE, api.module("nope") == null);
        LotusSubcommand noop = new LotusSubcommand() {
            public boolean execute(org.bukkit.command.CommandSender sender,
                                   String[] args) {
                return true;
            }
        };
        eqS("api registerSubcommand 3-arg", Boolean.TRUE,
                api.registerSubcommand("hello", "lotus.use", noop));
        eqS("api subcommand listed", "hello", api.subcommands().get(0).name);
        eqS("api subcommand default usage", "/lotus hello",
                api.subcommands().get(0).usage);
        eqS("api subcommand not admin", Boolean.FALSE,
                api.subcommands().get(0).admin);
        api.registerSubcommand("wipe", "lotus.admin", noop);
        eqS("api admin inferred from node", Boolean.TRUE,
                api.subcommands().get(1).admin);
        eqS("api unregisterSubcommand", Boolean.TRUE,
                api.unregisterSubcommand("wipe"));

        // Level set up: exact cumulative XP, crossed prizes paid like
        // natural (economy null here, so granted reports 0 while the
        // table total is the exact sum for levels 2..10).
        LevelService.LevelUpResult set = level.setLevel(uuid, 10);
        eq("setLevel old", 1L, set.oldLevel);
        eq("setLevel new", 10L, set.newLevel);
        eq("setLevel granted zero no economy", 0L, set.prizeCoins);
        long setTable = 0L;
        for (int lv = 2; lv <= 10; lv++) {
            setTable += curve.prizeCoinsForLevel(lv);
        }
        eq("setLevel table exact sum 2..10", setTable,
                set.prizeTableCoins);
        eq("setLevel first paid", 2L, set.firstPaidLevel);
        eq("setLevel last paid", 10L, set.lastPaidLevel);
        eq("setLevel claimed mark", 10L, data.getClaimedLevel());
        eqS("setLevel telekinesis crossed", Boolean.TRUE,
                set.telekinesisUnlocked);
        eq("setLevel xp exact cum10", curve.cumulativeXpForLevel(10),
                data.getLevelXp());
        eq("setLevel clamps high", 120L, level.setLevel(uuid, 999).newLevel);
        eq("setLevel clamps low", 1L, level.setLevel(uuid, 0).newLevel);
        eq("setLevel xp back to 0", 0L, data.getLevelXp());
        data.setLevelXp(curve.cumulativeXpForLevel(5) + 10L);
        LevelService.LevelUpResult add = level.addLevels(uuid, 2, "test");
        eq("addLevels from mid-level old", 5L, add.oldLevel);
        eq("addLevels target", 7L, add.newLevel);
        eq("addLevels xp exact cum7", curve.cumulativeXpForLevel(7),
                data.getLevelXp());
        eq("addLevels zero no-op", 7L, level.addLevels(uuid, 0, "t").newLevel);
        level.setLevel(uuid, 120);
        eq("addLevels at max no-op", 120L,
                level.addLevels(uuid, 5, "t").newLevel);

        // Builders keep raw state; build() needs a server for meta.
        ItemBuilder item = new ItemBuilder(
                org.bukkit.Material.GOLD_INGOT)
                .name("&6Purse").lore("&7one", null, "&7two")
                .amount(999).glow().customModelData(7);
        eq("item amount clamped", 64L, item.amount());
        eqS("item raw name", "&6Purse", item.rawName());
        eq("item lore lines", 3L, item.rawLore().size());
        eqS("item lore null became empty", "", item.rawLore().get(1));
        eqS("item glow", Boolean.TRUE, item.isGlow());
        eqS("item unknown material fallback", "STONE",
                ItemBuilder.of("not_a_material").material().name());
        GuiBuilder gui = new GuiBuilder("&5Shop", 99);
        eq("gui rows clamped", 6L, gui.rows());
        eq("gui size", 54L, gui.size());
        gui.set(0, new org.bukkit.inventory.ItemStack(
                org.bukkit.Material.STONE));
        gui.set(999, new org.bukkit.inventory.ItemStack(
                org.bukkit.Material.STONE));
        eq("gui out-of-range slot ignored", 1L, gui.items().size());

        // Text render/strip.
        eqS("render fills and colours", "\u00a77Steve: \u00a765",
                Text.render("&7{player}: &6{coins}",
                        "player", "Steve", "coins", 5));
        eqS("strip codes", "Hi Bold", Text.strip("&aHi &lBold"));
        eqS("strip hex", "Red", Text.strip("&#FF0000Red"));
        eqS("strip section codes", "Hi", Text.strip("\u00a7aHi"));
        eqS("strip keeps plain amp", "fish & chips",
                Text.strip("fish & chips"));
        eqS("strip null", "", Text.strip(null));
    }

    // Celebration aggregation: multi-level jump = one plan, highest
    // level, total prize; milestone crossing incl. jump-over.
    private static void celebrationTests(LevelCurve curve) {
        java.util.List<Integer> milestones = java.util.Arrays.asList(
                10, 25, 50, 75, 100, 120);
        LevelCelebration.Plan single = LevelCelebration.plan(
                4, 5, 292L, milestones);
        eq("celebration single level", 5L, single.newLevel);
        eq("celebration single gained", 1L, single.levelsGained);
        eqS("celebration single not milestone", Boolean.FALSE,
                single.milestone());
        LevelCelebration.Plan jump = LevelCelebration.plan(
                9, 12, 1000L, milestones);
        eq("celebration jump shows highest", 12L, jump.newLevel);
        eq("celebration jump gained", 3L, jump.levelsGained);
        eq("celebration jump prize total", 1000L, jump.prizeCoins);
        eqS("celebration jump-over milestone banners", Boolean.TRUE,
                jump.milestone());
        eqS("celebration crossed list", "[10]",
                jump.milestonesCrossed.toString());
        LevelCelebration.Plan exact = LevelCelebration.plan(
                24, 25, 500L, milestones);
        eqS("celebration exact milestone", "[25]",
                exact.milestonesCrossed.toString());
        LevelCelebration.Plan multi = LevelCelebration.plan(
                9, 30, 9000L, milestones);
        eqS("celebration two milestones crossed", "[10, 25]",
                multi.milestonesCrossed.toString());
        eqS("celebration aggregate empty null", Boolean.TRUE,
                LevelCelebration.aggregate(
                        new java.util.ArrayList<LevelService.LevelUpResult>(),
                        milestones) == null);

        // Real grant crossing 3 levels: one aggregated result, prize is
        // the exact sum of the crossed levels' prizes, balance moves
        // by that sum, celebration handler fires exactly once.
        PlayerStore store = new PlayerStore();
        java.util.UUID uuid = java.util.UUID.randomUUID();
        PlayerData data = new PlayerData(uuid, "Alex", 0L,
                curve.cumulativeXpForLevel(9), 0L, 0L);
        store.put(data);
        EconomyService economy = new EconomyService(store, null, 0L);
        LevelService level = new LevelService(store, null, economy, curve, 6);
        final java.util.List<String> calls =
                new java.util.ArrayList<String>();
        level.setCelebrationHandler(new LevelService.CelebrationHandler() {
            public void celebrate(java.util.UUID id, String name,
                                  int oldLevel, int newLevel, long prize) {
                calls.add(name + " " + oldLevel + "->" + newLevel
                        + " prize=" + prize);
            }
        });
        long grant = curve.cumulativeXpForLevel(12)
                - curve.cumulativeXpForLevel(9);
        LevelService.LevelUpResult result =
                level.addLevelXp(uuid, grant, "test");
        long expectedPrize = curve.prizeCoinsForLevel(10)
                + curve.prizeCoinsForLevel(11)
                + curve.prizeCoinsForLevel(12);
        eq("multi-jump old level", 9L, result.oldLevel);
        eq("multi-jump new level", 12L, result.newLevel);
        eq("multi-jump prize exact sum", expectedPrize, result.prizeCoins);
        eq("multi-jump balance moved by prize", expectedPrize,
                data.getCoins());
        eq("celebration fired once", 1L, calls.size());
        eqS("celebration aggregated call",
                "Alex 9->12 prize=" + expectedPrize, calls.get(0));
        level.addLevelXp(uuid, 1L, "test");
        eq("no crossing no celebration", 1L, calls.size());
        // Admin set up pays all crossed prizes, celebration once.
        long balanceBeforeSet = data.getCoins();
        LevelService.LevelUpResult setUp = level.setLevel(uuid, 50);
        long setExpected = 0L;
        for (int lv = 13; lv <= 50; lv++) {
            setExpected += curve.prizeCoinsForLevel(lv);
        }
        eq("setLevel 12->50 prize exact sum", setExpected,
                setUp.prizeCoins);
        eq("setLevel balance moved exact", balanceBeforeSet + setExpected,
                data.getCoins());
        eq("setLevel celebration once", 2L, calls.size());
        eqS("setLevel celebration call",
                "Alex 12->50 prize=" + setExpected, calls.get(1));
        // Set down then re-add/set up: claimed, never double-pay.
        level.setLevel(uuid, 20);
        eq("set down no celebration", 2L, calls.size());
        long balanceAfterDown = data.getCoins();
        LevelService.LevelUpResult reAdd = level.addLevels(uuid, 30, "t");
        eq("re-add to 50 level", 50L, reAdd.newLevel);
        eq("re-add prize zero claimed", 0L, reAdd.prizeCoins);
        eq("re-add table zero claimed", 0L, reAdd.prizeTableCoins);
        eq("re-add balance unchanged", balanceAfterDown, data.getCoins());
        level.setLevel(uuid, 10);
        LevelService.LevelUpResult reSet = level.setLevel(uuid, 60);
        long reSetExpected = 0L;
        for (int lv = 51; lv <= 60; lv++) {
            reSetExpected += curve.prizeCoinsForLevel(lv);
        }
        eq("re-set pays only unclaimed 51..60", reSetExpected,
                reSet.prizeCoins);
        eq("re-set first paid 51", 51L, reSet.firstPaidLevel);
        java.util.List<LevelService.LevelUpResult> results =
                java.util.Arrays.asList(result);
        LevelCelebration.Plan aggregated =
                LevelCelebration.aggregate(results, milestones);
        eq("aggregate plan level", 12L, aggregated.newLevel);
        eq("aggregate plan prize", expectedPrize, aggregated.prizeCoins);
        eqS("aggregate plan milestone", Boolean.TRUE,
                aggregated.milestone());
    }

    // Screenshot bugs 2026-12-29: telekinesis line, branded
    // broadcast, GUI hide flags, roadmap stack counts.
    private static void screenshotTests() {
        // Telekinesis: locked below Lv6 whatever the toggle says
        // (stored default is on - the old "ON (unlocks at Level 6)").
        eqS("telekinesis Lv5 on-toggle locked",
                "locked (unlocks at Level 6)",
                TelekinesisLine.state(5, 6, true));
        eqS("telekinesis Lv5 off-toggle locked",
                "locked (unlocks at Level 6)",
                TelekinesisLine.state(5, 6, false));
        eqS("telekinesis Lv1 line",
                "Telekinesis: locked (unlocks at Level 6)",
                TelekinesisLine.line(1, 6, true));
        eqS("telekinesis Lv6 on", "ON", TelekinesisLine.state(6, 6, true));
        eqS("telekinesis Lv6 off", "OFF",
                TelekinesisLine.state(6, 6, false));
        eqS("telekinesis Lv120 on", "ON",
                TelekinesisLine.state(120, 6, true));
        eqS("telekinesis unlocked boundary", Boolean.TRUE,
                TelekinesisLine.unlocked(6, 6));
        eqS("telekinesis locked boundary", Boolean.FALSE,
                TelekinesisLine.unlocked(5, 6));

        // Branded broadcast: brand prefix, no [Rcon]/[Server], blank
        // message rejected so the command shows usage instead.
        eqS("broadcast branded",
                "&d&l\u2726 LOTUS \u2726 &fServer restarting",
                BrandedBroadcast.format("  Server restarting  "));
        eqS("broadcast keeps colour codes",
                "&d&l\u2726 LOTUS \u2726 &f&cRestart in 5m",
                BrandedBroadcast.format("&cRestart in 5m"));
        eqS("broadcast blank null", Boolean.TRUE,
                BrandedBroadcast.format("   ") == null);
        eqS("broadcast null null", Boolean.TRUE,
                BrandedBroadcast.format(null) == null);
        eqS("broadcast no rcon prefix", Boolean.FALSE,
                BrandedBroadcast.format("hi").contains("[Rcon]"));

        // GUI items hide vanilla lore on both tiers (names resolved
        // per tier; HIDE_ATTRIBUTES must exist on every tier).
        eqS("hide flags include attributes", Boolean.TRUE,
                ItemBuilder.hideFlagNames().contains("HIDE_ATTRIBUTES"));
        eqS("hide flags include enchants", Boolean.TRUE,
                ItemBuilder.hideFlagNames().contains("HIDE_ENCHANTS"));
        eqS("hide flags resolve attributes", Boolean.TRUE,
                ItemBuilder.hideFlags().contains(
                        org.bukkit.inventory.ItemFlag.HIDE_ATTRIBUTES));
        eqS("hide flags non-empty", Boolean.TRUE,
                !ItemBuilder.hideFlags().isEmpty());
        eqS("hideVanillaLore null stack", Boolean.TRUE,
                ItemBuilder.hideVanillaLore(
                        (org.bukkit.inventory.ItemStack) null) == null);

        // Roadmap counts: level while it fits, else 1 (never 64-cap).
        eq("roadmap count Lv2", 2L, LevelGui.roadmapCount(2));
        eq("roadmap count Lv6", 6L, LevelGui.roadmapCount(6));
        eq("roadmap count Lv64", 64L, LevelGui.roadmapCount(64));
        eq("roadmap count Lv65", 1L, LevelGui.roadmapCount(65));
        eq("roadmap count Lv86", 1L, LevelGui.roadmapCount(86));
        eq("roadmap count Lv106", 1L, LevelGui.roadmapCount(106));
        eq("roadmap count Lv120", 1L, LevelGui.roadmapCount(120));
        eq("roadmap count Lv0", 1L, LevelGui.roadmapCount(0));
        eqS("milestone Lv10", Boolean.TRUE, LevelGui.isMilestone(10, 120));
        eqS("milestone Lv120 max", Boolean.TRUE,
                LevelGui.isMilestone(120, 120));
        eqS("milestone Lv86 no", Boolean.FALSE,
                LevelGui.isMilestone(86, 120));
        eqS("milestone Lv100", Boolean.TRUE,
                LevelGui.isMilestone(100, 120));

        // Level summary entries: per-level <=10, grouped above,
        // exact sums either way. Curve here is the default table.
        LevelCurve curve = new LevelCurve(120, 40.0, 18.0, 1.2,
                100.0, 15.0, 1.0, 0.015, 0.15, 15.0);
        java.util.List<LevelSummary.Entry> few =
                LevelSummary.entries(2, 10, curve);
        eq("summary per-level count 2..10", 9L, few.size());
        long fewSum = 0L;
        for (LevelSummary.Entry e : few) {
            fewSum += e.prizeCoins;
            eqS("summary per-level not grouped", Boolean.FALSE,
                    e.grouped());
        }
        eq("summary per-level exact sum",
                LevelSummary.tableTotal(2, 10, curve), fewSum);
        java.util.List<LevelSummary.Entry> many =
                LevelSummary.entries(2, 120, curve);
        eqS("summary grouped <=10 lines", Boolean.TRUE,
                many.size() <= 10);
        long manySum = 0L;
        for (LevelSummary.Entry e : many) manySum += e.prizeCoins;
        eq("summary grouped exact lifetime sum", 1642293L, manySum);
        eq("summary grouped first from", 2L, many.get(0).fromLevel);
        eq("summary grouped last to", 120L,
                many.get(many.size() - 1).toLevel);
        eq("summary empty when none paid", 0L,
                LevelSummary.entries(0, 0, curve).size());
        eq("summary 11 levels grouped", 6L,
                LevelSummary.entries(2, 12, curve).size());
        // Difficulty scaling: super-easy coins x2 per level, exact
        // lifetime 2 x 1,642,293; milestone bonus table sums 231,000.
        long superSum = 0L;
        for (LevelSummary.Entry e
                : LevelSummary.entries(2, 120, curve, 2.0)) {
            superSum += e.prizeCoins;
        }
        eq("summary super-easy lifetime", 3284586L, superSum);
        eq("milestone bonus Lv50", 15000L,
                curve.milestoneBonusForLevel(50));
        eq("milestone bonus Lv51 none", 0L,
                curve.milestoneBonusForLevel(51));
        eq("scaled prize Lv120 super", 320878L,
                curve.scaledPrizeCoinsForLevel(120, 2.0));
        // Roadmap lore: Prize line is the exact total granted
        // (Lv10 = 1,292 incl. 1,000 milestone), bonus line only
        // when bonus > 0 (Lv25/75 yes, Lv20 no).
        eq("roadmap prize Lv10 total", 1292L,
                curve.prizeCoinsForLevel(10));
        eq("milestone bonus Lv25", 5000L,
                curve.milestoneBonusForLevel(25));
        eq("milestone bonus Lv20 none", 0L,
                curve.milestoneBonusForLevel(20));
    }

    private static void check(String name, boolean ok) {
        if (ok) { passed++; } else { failed++; System.out.println("FAIL " + name); }
    }

    private static void eq(String name, long expected, long actual) {
        if (expected == actual) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name + ": expected " + expected + " got " + actual);
        }
    }

    private static void eqD(String name, double expected, double actual) {
        if (Math.abs(expected - actual) < 0.0001) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name + ": expected " + expected + " got " + actual);
        }
    }

    private static void eqS(String name, Object expected, Object actual) {
        if (expected.equals(actual)) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name + ": expected " + expected + " got " + actual);
        }
    }

    private static void configEditorTests() {
        java.util.List<String> lines = new java.util.ArrayList<String>(
                java.util.Arrays.asList(
                "# header comment",
                "economy:",
                "  max-balance: 0 # old cap",
                "gui:",
                "  menu:",
                "    filler-material: BLACK_STAINED_GLASS_PANE",
                "features:",
                "  shop: true",
                "gamble:",
                "  games:",
                "    coinflip: {enabled: true, min-bet: 100}"));
        check("config get nested",
                "0".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.get(lines, "economy.max-balance")));
        check("config get missing null",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .get(lines, "sell.fallback.multiplier") == null);
        check("config set in place",
                io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                        lines, "economy.max-balance", "100000000"));
        check("config set kept comment",
                lines.get(2).contains("# old cap")
                        && lines.get(2).contains("100000000"));
        check("config insert missing under parent",
                io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                        lines, "gui.menu.checker-material",
                        "GRAY_STAINED_GLASS_PANE"));
        check("config inserted readable",
                "GRAY_STAINED_GLASS_PANE".equals(
                        io.github.ik4w4.lotus.core.config.ConfigEditor
                                .get(lines, "gui.menu.checker-material")));
        check("config insert new root section",
                io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                        lines, "sell.fallback.multiplier", "1.5"));
        check("config new root readable",
                "1.5".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.get(lines,
                                "sell.fallback.multiplier")));
        check("config section set refused",
                !io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                        lines, "economy", "5"));
        check("config inline map child refused",
                !io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                        lines, "gamble.games.coinflip.enabled", "false"));
        check("config scalar paths has filler",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .scalarPaths(lines)
                        .contains("gui.menu.filler-material"));
        String[] err = new String[]{""};
        check("config validate bool",
                "false".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.validate("features.shop", "false",
                                "true", err)));
        check("config validate bool rejects junk",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "features.shop", "yes", "true", err) == null);
        check("config validate cap negative rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.max-balance", "-5", "0", err) == null);
        check("config validate multiplier range",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "sell.fallback.multiplier", "99", "1.0", err)
                        == null);
        check("config validate sell price positive",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "sell.prices.DIRT", "0", "1", err) == null);
        check("config validate int rejects fraction",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.max-balance", "1.5", "0", err) == null);
        check("config path traversal rejected",
                !io.github.ik4w4.lotus.core.config.ConfigEditor
                        .validPath("../etc.passwd"));
        // Round 3: string values that YAML would misread get quoted.
        check("config string numeric quoted",
                "\"123\"".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.validate("economy.currency-name",
                                "123", "Coins", err)));
        check("config string anchor quoted",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.currency-name", "&Coins", "Coins", err)
                        .startsWith("\""));
        check("config string plain unquoted",
                "Coins".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.validate("economy.currency-name",
                                "Coins", "Coins", err)));
        check("config string colon-space quoted",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.currency-name", "a: b", "Coins", err)
                        .startsWith("\""));
        check("config negative cooldown rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "pay.cooldown-seconds", "-5", "3", err) == null);
        check("config negative radius rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "rtp.radius", "-100", "12000", err) == null);
        check("config huge ticks rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "intervals.sidebar-ticks", "999999", "40", err)
                        == null);
        check("config negative coordinate allowed",
                "-120".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.validate("lobby.spawn.x", "-120",
                                "0", err)));
    }



    /** Fake external (Vault) economy: exact double balances, failable. */
    private static final class FakeExternal implements ExternalEconomy {
        final java.util.Map<java.util.UUID, Double> balances =
                new java.util.HashMap<java.util.UUID, Double>();
        boolean failDeposit;
        boolean failWithdraw;
        boolean throwOnBalance;
        boolean refuseAccounts;

        public String name() { return "FakeVault"; }
        public boolean ensureAccount(java.util.UUID uuid, String name) {
            if (refuseAccounts) return false;
            if (!balances.containsKey(uuid)) {
                balances.put(uuid, Double.valueOf(0.0));
            }
            return true;
        }
        public double balance(java.util.UUID uuid) {
            if (throwOnBalance) throw new IllegalStateException("down");
            Double value = balances.get(uuid);
            return value == null ? 0.0 : value.doubleValue();
        }
        public boolean deposit(java.util.UUID uuid, double amount) {
            if (failDeposit) return false;
            balances.put(uuid, Double.valueOf(balance(uuid) + amount));
            return true;
        }
        public boolean withdraw(java.util.UUID uuid, double amount) {
            if (failWithdraw || balance(uuid) < amount) return false;
            balances.put(uuid, Double.valueOf(balance(uuid) - amount));
            return true;
        }
    }

    // economy.provider both ways: default lotus untouched, and
    // vault-external through the same EconomyService surface every
    // module calls (balance/pay/shop/quests all share it).
    private static void externalEconomyTests() {
        // Provider parsing: exact ids, tolerant spelling, junk null.
        eqS("provider lotus", EconomyProvider.LOTUS,
                EconomyProvider.parse("lotus"));
        eqS("provider vault-external", EconomyProvider.VAULT_EXTERNAL,
                EconomyProvider.parse("vault-external"));
        eqS("provider normalized", EconomyProvider.VAULT_EXTERNAL,
                EconomyProvider.parse(" Vault_External "));
        check("provider junk null", EconomyProvider.parse("essentials") == null);
        check("provider null null", EconomyProvider.parse(null) == null);
        eqS("provider default id", "lotus", EconomyProvider.LOTUS.id);

        // Whole-coin conversion of exact external balances.
        eq("whole 100.9 floors", 100L, CoinMath.wholeCoins(100.9));
        eq("whole 0.9 floors to 0", 0L, CoinMath.wholeCoins(0.9));
        eq("whole NaN fails", -1L, CoinMath.wholeCoins(Double.NaN));
        eq("whole negative fails", -1L, CoinMath.wholeCoins(-5.0));
        eq("whole huge clamps", Long.MAX_VALUE,
                CoinMath.wholeCoins(1.0e30));
        eq("exact clamp room floored", 0L,
                CoinMath.clampedAddAmountExact(99.5, 10L, 100L));
        eq("exact clamp partial", 5L,
                CoinMath.clampedAddAmountExact(94.5, 10L, 100L));
        eq("exact clamp no cap", 10L,
                CoinMath.clampedAddAmountExact(94.5, 10L, 0L));
        eq("exact clamp bad balance", 0L,
                CoinMath.clampedAddAmountExact(Double.NaN, 10L, 0L));

        PlayerStore store = new PlayerStore();
        java.util.UUID alex = java.util.UUID.randomUUID();
        java.util.UUID bea = java.util.UUID.randomUUID();
        PlayerData alexData = new PlayerData(alex, "Alex", 700L, 0L, 0L, 0L);
        PlayerData beaData = new PlayerData(bea, "Bea", 0L, 0L, 0L, 0L);
        store.put(alexData);
        store.put(beaData);
        EconomyService economy = new EconomyService(store, null, 1000L);

        // Default: lotus balances, no external backend.
        check("default not external", !economy.isExternalActive());
        eq("default lotus balance", 700L, economy.getBalance(alex));
        eqS("default lotus add", CoinMath.Result.OK,
                economy.addCoins(alex, 100L, "test"));
        eq("default lotus balance after add", 800L,
                economy.getBalance(alex));

        // Switch to external: balances now come from the fake Vault
        // provider, fractions floored for display, mirror updated.
        FakeExternal fake = new FakeExternal();
        fake.balances.put(alex, Double.valueOf(100.9));
        fake.balances.put(bea, Double.valueOf(50.0));
        economy.setExternalEconomy(fake);
        check("external active", economy.isExternalActive());
        eqS("external name", "FakeVault", economy.externalName());
        eq("external balance floors", 100L, economy.getBalance(alex));
        eq("external mirror updated", 100L, alexData.getCoins());
        check("external has exact whole", economy.has(alex, 100L));
        check("external has not fraction coin", !economy.has(alex, 101L));
        eq("external unknown balance 0", 0L,
                economy.getBalance(java.util.UUID.randomUUID()));
        eqS("external unknown add invalid",
                CoinMath.Result.INVALID_AMOUNT,
                economy.addCoins(java.util.UUID.randomUUID(), 5L, "test"));

        // Add/remove move whole coins, fraction survives.
        eqS("external add ok", CoinMath.Result.OK,
                economy.addCoinsSync(alex, 50L, "quest"));
        eq("external balance after add", 150L, economy.getBalance(alex));
        eqD("external fraction kept after add", 150.9, fake.balance(alex));
        eqS("external remove too much", CoinMath.Result.INSUFFICIENT,
                economy.removeCoins(alex, 151L, "shop-buy"));
        eqD("external untouched after insufficient", 150.9,
                fake.balance(alex));
        eqS("external remove ok", CoinMath.Result.OK,
                economy.removeCoins(alex, 150L, "shop-buy"));
        eqD("external fraction kept after remove", 0.9, fake.balance(alex));
        eq("external display after remove", 0L, economy.getBalance(alex));

        // Cap still applies: partial add lands, at-cap add refused.
        fake.balances.put(alex, Double.valueOf(995.0));
        eqS("external capped add ok", CoinMath.Result.OK,
                economy.addCoins(alex, 50L, "prize"));
        eq("external capped at max", 1000L, economy.getBalance(alex));
        eqS("external at-cap add over max", CoinMath.Result.OVER_MAX,
                economy.addCoins(alex, 1L, "prize"));

        // Admin set sets the exact target, fraction included.
        fake.balances.put(alex, Double.valueOf(100.9));
        eqS("external set ok", CoinMath.Result.OK,
                economy.setCoins(alex, 42L, "admin-set"));
        eqD("external set exact", 42.0, fake.balance(alex));
        eqS("external set clamped", CoinMath.Result.OK,
                economy.setCoins(alex, 99999L, "admin-set"));
        eqD("external set clamped to cap", 1000.0, fake.balance(alex));

        // Transfer with tax, then failure paths.
        fake.balances.put(alex, Double.valueOf(500.0));
        fake.balances.put(bea, Double.valueOf(50.0));
        eqS("external transfer ok", CoinMath.Result.OK,
                economy.transfer(alex, bea, 200L, 10L, "pay:Bea"));
        eqD("external transfer sender", 300.0, fake.balance(alex));
        eqD("external transfer receiver taxed", 240.0, fake.balance(bea));
        eqS("external transfer insufficient",
                CoinMath.Result.INSUFFICIENT,
                economy.transfer(alex, bea, 301L, 0L, "pay:Bea"));
        fake.balances.put(bea, Double.valueOf(999.0));
        eqS("external transfer over max", CoinMath.Result.OVER_MAX,
                economy.transfer(alex, bea, 100L, 0L, "pay:Bea"));
        fake.balances.put(bea, Double.valueOf(50.0));
        fake.failDeposit = true;
        eqS("external transfer deposit fails",
                CoinMath.Result.EXTERNAL_FAILURE,
                economy.transfer(alex, bea, 100L, 0L, "pay:Bea"));
        // Deposit failure also fails the refund in this fake (same
        // switch), so only the receiver-unchanged half is asserted
        // here; the refund path is covered by the selective fake
        // below.
        eqD("external transfer receiver unchanged on failure", 50.0,
                fake.balance(bea));
        fake.failDeposit = false;
        fake.balances.put(alex, Double.valueOf(300.0));

        // Refund: deposit to the receiver fails, refund to the
        // sender lands, sender ends whole.
        ExternalEconomy picky = new ExternalEconomy() {
            public String name() { return "Picky"; }
            public boolean ensureAccount(java.util.UUID u, String n) {
                return true;
            }
            public double balance(java.util.UUID u) {
                return fake.balance(u);
            }
            public boolean deposit(java.util.UUID u, double amount) {
                return !u.equals(bea) && fake.deposit(u, amount);
            }
            public boolean withdraw(java.util.UUID u, double amount) {
                return fake.withdraw(u, amount);
            }
        };
        economy.setExternalEconomy(picky);
        eqS("external transfer refunded failure",
                CoinMath.Result.EXTERNAL_FAILURE,
                economy.transfer(alex, bea, 100L, 0L, "pay:Bea"));
        eqD("external transfer sender refunded whole", 300.0,
                fake.balance(alex));
        eqD("external transfer receiver still unchanged", 50.0,
                fake.balance(bea));
        economy.setExternalEconomy(fake);

        // Provider refusal / explosion = EXTERNAL_FAILURE, no move.
        fake.failWithdraw = true;
        eqS("external withdraw refused",
                CoinMath.Result.EXTERNAL_FAILURE,
                economy.removeCoins(alex, 10L, "shop-buy"));
        fake.failWithdraw = false;
        fake.refuseAccounts = true;
        fake.balances.remove(bea);
        eqS("external no account add fails",
                CoinMath.Result.EXTERNAL_FAILURE,
                economy.addCoins(bea, 10L, "quest"));
        fake.refuseAccounts = false;
        fake.throwOnBalance = true;
        eqS("external balance throw add fails",
                CoinMath.Result.EXTERNAL_FAILURE,
                economy.addCoins(alex, 10L, "quest"));
        eq("external balance throw shows mirror", 300L,
                economy.getBalance(alex));
        check("external balance throw has nothing",
                !economy.has(alex, 1L));
        fake.throwOnBalance = false;

        // Back to lotus: mirror is the resumed balance, external
        // numbers no longer consulted.
        economy.setExternalEconomy(null);
        check("back to lotus not external", !economy.isExternalActive());
        eq("back to lotus mirror balance", 300L,
                economy.getBalance(alex));
        fake.balances.put(alex, Double.valueOf(9999.0));
        eq("lotus ignores external after switch", 300L,
                economy.getBalance(alex));

        // Config: default lotus, explicit external, junk falls back.
        try {
            java.util.logging.Logger log =
                    java.util.logging.Logger.getLogger("lotus-test-eco");
            log.setUseParentHandlers(false);
            eqS("config provider default lotus", EconomyProvider.LOTUS,
                    coreConfig(log, "").economyProvider);
            eqS("config provider vault-external",
                    EconomyProvider.VAULT_EXTERNAL,
                    coreConfig(log, "economy:\n  provider: vault-external\n")
                            .economyProvider);
            eqS("config provider junk falls back lotus",
                    EconomyProvider.LOTUS,
                    coreConfig(log, "economy:\n  provider: essentials\n")
                            .economyProvider);
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            System.out.println("SKIP provider config tests (classpath"
                    + " SnakeYAML mismatch): " + e);
        }

        // /lotus config set validation for the provider key.
        String[] err = new String[1];
        eqS("config editor provider ok", "vault-external",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.provider", "Vault_External", "lotus", err));
        check("config editor provider junk rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "economy.provider", "essentials", "lotus", err)
                        == null);
    }

    /** Server profiles, schema migration, custom item ids (API 1.1). */
    private static void profileTests() {
        io.github.ik4w4.lotus.core.api.ServerProfile casual =
                io.github.ik4w4.lotus.core.api.ServerProfile.byId("Casual");
        check("profile casual found", casual != null
                && "super-easy".equals(casual.difficulty));
        check("profile gamble off casual", casual != null
                && Boolean.FALSE.equals(casual.features
                        .get("LotusChance").get("gamble")));
        io.github.ik4w4.lotus.core.api.ServerProfile skyblock =
                io.github.ik4w4.lotus.core.api.ServerProfile.byId("skyblock");
        check("profile skyblock all on", skyblock != null
                && skyblock.toggleCount() > 40);
        boolean anyOff = false;
        for (java.util.Map<String, Boolean> module
                : skyblock.features.values()) {
            if (module.containsValue(Boolean.FALSE)) anyOff = true;
        }
        check("profile skyblock no off toggles", !anyOff);
        io.github.ik4w4.lotus.core.api.ServerProfile minimal =
                io.github.ik4w4.lotus.core.api.ServerProfile.byId("minimal");
        check("profile minimal core on skills off", minimal != null
                && Boolean.TRUE.equals(minimal.features
                        .get("LotusCore").get("balance"))
                && Boolean.FALSE.equals(minimal.features
                        .get("LotusSkills").get("quests")));
        io.github.ik4w4.lotus.core.api.ServerProfile custom =
                io.github.ik4w4.lotus.core.api.ServerProfile.byId("custom");
        check("profile custom touches nothing", custom != null
                && custom.difficulty == null && custom.toggleCount() == 0);
        check("profile unknown null",
                io.github.ik4w4.lotus.core.api.ServerProfile
                        .byId("nope") == null);
        check("profile hardcore hard",
                "hard".equals(io.github.ik4w4.lotus.core.api
                        .ServerProfile.HARDCORE.difficulty));

        java.util.List<String> old = new java.util.ArrayList<String>(
                java.util.Arrays.asList("# hi", "features:", "  menu: true"));
        int from = io.github.ik4w4.lotus.core.config.SchemaMigrator
                .migrate(old);
        check("schema old file from 0", from == 0);
        check("schema stamped current",
                io.github.ik4w4.lotus.core.config.SchemaMigrator
                        .versionOf(old)
                        == io.github.ik4w4.lotus.core.config.SchemaMigrator
                                .CURRENT_VERSION);
        check("schema keeps owner values", "true".equals(
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .get(old, "features.menu")));
        java.util.List<String> newer = new java.util.ArrayList<String>(
                java.util.Arrays.asList("config-version: 99", "x: 1"));
        check("schema newer untouched",
                io.github.ik4w4.lotus.core.config.SchemaMigrator
                        .migrate(newer) == 99
                && newer.size() == 2);
        // ConfigEditor: duplicate keys (YAML last wins), exponent
        // doubles, integer overflow, control-char string escaping.
        java.util.List<String> dup = new java.util.ArrayList<String>(
                java.util.Arrays.asList("a: 1", "a: 2"));
        check("config dup get last", "2".equals(
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .get(dup, "a")));
        io.github.ik4w4.lotus.core.config.ConfigEditor.set(dup, "a", "3");
        check("config dup set last", "a: 1".equals(dup.get(0))
                && "a: 3".equals(dup.get(1)));
        String[] err = new String[1];
        check("config exponent double", "1000.0".equals(
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "x.y", "1e3", "1.0e2", err)));
        check("config int overflow rejected",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "x.y", "99999999999999999999", "5", err) == null);
        String esc = io.github.ik4w4.lotus.core.config.ConfigEditor
                .validate("x.y", "a\nb\"c", "text", err);
        check("config string control escaped",
                esc != null && esc.indexOf('\n') < 0
                        && esc.contains("\\n"));
        check("custom item id ok", "dragon-token".equals(
                io.github.ik4w4.lotus.core.content.CustomItems
                        .normalizeId(" Dragon-Token ")));
        check("custom item id bad null",
                io.github.ik4w4.lotus.core.content.CustomItems
                        .normalizeId("../evil") == null);
    }


    // Config/command bug round: list-of-maps bogus paths, duplicate
    // sections (last wins), quoted bools, hyphen paths, router
    // ownership, preset counting, atomic writes, bundled
    // profile/setup keys, corrupt-YAML append/reload.
    private static void configCommandBugTests() {
        java.util.List<String> listMaps = new java.util.ArrayList<String>(
                java.util.Arrays.asList(
                "items:",
                "  - name: foo",
                "    price: 5",
                "    tags:",
                "      - shiny",
                "    weight: 2",
                "  - name: bar",
                "    price: 9",
                "features:",
                "  menu: true",
                "note: |",
                "  fake: not-a-key",
                "  other: also-text",
                "after: 1"));
        java.util.List<String> paths = io.github.ik4w4.lotus.core.config
                .ConfigEditor.scalarPaths(listMaps);
        check("list-of-maps no bogus items.price",
                !paths.contains("items.price"));
        check("list-of-maps no bogus items.name/weight",
                !paths.contains("items.name")
                        && !paths.contains("items.weight"));
        check("list-of-maps real keys still found",
                paths.contains("features.menu")
                        && paths.contains("after"));
        check("block scalar body not keys",
                !paths.contains("fake") && !paths.contains("note.fake")
                        && io.github.ik4w4.lotus.core.config.ConfigEditor
                                .get(listMaps, "fake") == null);
        check("list-of-maps get bogus null",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .get(listMaps, "items.price") == null);
        check("insert under list section refused",
                !io.github.ik4w4.lotus.core.config.ConfigEditor
                        .set(listMaps, "items.newkey", "1"));
        java.util.List<String> flow = new java.util.ArrayList<String>(
                java.util.Arrays.asList(
                "games: {coinflip: {enabled: true,",
                "  min-bet: 100}, dice: {enabled: false}}",
                "label: \"first line",
                "  fake: not-a-key\"",
                "section: # trailing comment",
                "  real: 1"));
        java.util.List<String> flowPaths = io.github.ik4w4.lotus.core
                .config.ConfigEditor.scalarPaths(flow);
        check("flow/quoted bodies no bogus paths",
                !flowPaths.contains("min-bet")
                        && !flowPaths.contains("fake")
                        && flowPaths.contains("section.real"));
        check("set after list still works",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .set(listMaps, "features.balance", "true")
                        && "true".equals(io.github.ik4w4.lotus.core.config
                                .ConfigEditor.get(listMaps,
                                        "features.balance")));

        // Duplicate sections: parser keeps the LAST block only.
        java.util.List<String> dupSection =
                new java.util.ArrayList<String>(java.util.Arrays.asList(
                "features:",
                "  menu: false",
                "  shadowed: 1",
                "features:",
                "  balance: true",
                "other: 2"));
        check("dup section shadowed key invisible",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .get(dupSection, "features.menu") == null
                        && !io.github.ik4w4.lotus.core.config.ConfigEditor
                                .scalarPaths(dupSection)
                                .contains("features.shadowed"));
        check("dup section live key read",
                "true".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.get(dupSection, "features.balance")));
        check("dup section insert goes to last block",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .set(dupSection, "features.pay", "false"));
        int secondFeatures = dupSection.lastIndexOf("features:");
        int payAt = dupSection.indexOf("  pay: false");
        check("dup section insert after last header",
                payAt > secondFeatures);
        check("dup section inserted readable",
                "false".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.get(dupSection, "features.pay")));

        // Quoted bools/numbers type as what they spell.
        String[] err = new String[1];
        check("quoted bool validates as bool",
                "false".equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.validate("features.menu", "false",
                                "\"true\"", err)));
        check("quoted bool rejects junk",
                io.github.ik4w4.lotus.core.config.ConfigEditor.validate(
                        "features.menu", "banana", "\"true\"", err)
                        == null);
        check("boolValue quoted true",
                Boolean.TRUE.equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.boolValue("\"true\" # on")));
        check("boolValue single-quoted off",
                Boolean.FALSE.equals(io.github.ik4w4.lotus.core.config
                        .ConfigEditor.boolValue("'off'")));
        check("boolValue junk null",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .boolValue("banana") == null);
        java.util.List<String> quoted =
                new java.util.ArrayList<String>(java.util.Arrays.asList(
                "features:", "  menu: \"true\" # keep me"));
        check("quoted bool set keeps comment",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .set(quoted, "features.menu", "false")
                        && quoted.get(1).contains("# keep me")
                        && quoted.get(1).contains("false"));

        // validPath: hyphen-leading segments are list entries, not keys.
        check("validPath rejects a.-b",
                !io.github.ik4w4.lotus.core.config.ConfigEditor
                        .validPath("a.-b"));
        check("validPath rejects -x and -",
                !io.github.ik4w4.lotus.core.config.ConfigEditor
                        .validPath("-x")
                        && !io.github.ik4w4.lotus.core.config.ConfigEditor
                                .validPath("-"));
        check("validPath allows internal hyphens",
                io.github.ik4w4.lotus.core.config.ConfigEditor
                        .validPath("difficulty.presets.super-easy.skill-xp")
                        && io.github.ik4w4.lotus.core.config.ConfigEditor
                                .validPath("economy.max-balance"));

        // Router ownership: steal/unregister/re-permission by another
        // owner are refused; the owner may replace and remove.
        LotusSubcommand noop = new LotusSubcommand() {
            public boolean execute(org.bukkit.command.CommandSender sender,
                                   String[] args) {
                return true;
            }
        };
        SubcommandRouter owned = new SubcommandRouter();
        check("router owner register",
                owned.register("LotusCore", "menu", "lotus.use",
                        "/lotus menu", "menu", false, noop));
        check("router steal by other owner refused",
                !owned.register("EvilPlugin", "menu", null,
                        "/lotus menu", "stolen", false, noop)
                        && "LotusCore".equals(owned.lookup("menu").owner));
        check("router replace by same owner ok",
                owned.register("LotusCore", "menu", "lotus.use",
                        "/lotus menu", "menu2", false, noop));
        check("router unregister by other owner refused",
                !owned.unregister("EvilPlugin", "menu")
                        && owned.lookup("menu") != null);
        check("router setPermission by other owner refused",
                !owned.setPermission("EvilPlugin", "menu", null)
                        && "lotus.use".equals(
                                owned.lookup("menu").permission()));
        check("router setPermission by owner ok",
                owned.setPermission("LotusCore", "menu", "lotus.use2"));
        check("router unregister by owner ok",
                owned.unregister("LotusCore", "menu")
                        && owned.lookup("menu") == null);
        check("router blank owner refused",
                !owned.register(" ", "x", null, null, null, false, noop));
        // Legacy overloads: registering class owns the entry.
        check("router legacy register",
                owned.register("legacy", "lotus.use", null, null,
                        false, noop));
        check("router legacy entry not stealable by named owner",
                !owned.register("EvilPlugin", "legacy", null, null,
                        null, false, noop));
        check("router legacy unregister same class ok",
                owned.unregister("legacy"));

        // Preset counting: written only after success, failures named.
        io.github.ik4w4.lotus.core.preset.PresetService.Result result =
                new io.github.ik4w4.lotus.core.preset.PresetService
                        .Result();
        result.recordWritten(4);
        result.recordFailed("LotusShop", 6);
        eq("preset modulesWritten counts successes only", 1L,
                result.modulesWritten);
        eq("preset togglesWritten counts successes only", 4L,
                result.togglesWritten);
        eq("preset togglesFailed counted apart", 6L,
                result.togglesFailed);
        check("preset partial is not ok",
                result.partial() && !result.ok()
                        && result.failedModules.contains("LotusShop"));
        io.github.ik4w4.lotus.core.preset.PresetService.Result clean =
                new io.github.ik4w4.lotus.core.preset.PresetService
                        .Result();
        clean.recordWritten(2);
        check("preset clean result ok", clean.ok() && !clean.partial());

        // Atomic write: backup first, content replaced, no temp left.
        try {
            java.io.File dir = java.nio.file.Files
                    .createTempDirectory("lotus-atomic").toFile();
            java.io.File cfg = new java.io.File(dir, "config.yml");
            java.nio.file.Files.write(cfg.toPath(),
                    "# keep\ndifficulty:\n  preset: normal\n"
                            .getBytes(java.nio.charset.StandardCharsets
                                    .UTF_8));
            java.util.List<String> lines = new java.util.ArrayList<String>(
                    java.nio.file.Files.readAllLines(cfg.toPath(),
                            java.nio.charset.StandardCharsets.UTF_8));
            io.github.ik4w4.lotus.core.config.ConfigEditor.set(
                    lines, "difficulty.preset", "hard");
            io.github.ik4w4.lotus.core.config.ConfigBackup
                    .writeLinesAtomically(cfg, lines, null);
            String text = new String(java.nio.file.Files.readAllBytes(
                    cfg.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("atomic difficulty edit keeps comment",
                    text.contains("# keep")
                            && text.contains("preset: hard"));
            boolean backup = false;
            boolean temp = false;
            for (String name : dir.list()) {
                if (name.startsWith("config.yml.bak-")) backup = true;
                if (name.endsWith(".tmp")) temp = true;
            }
            check("atomic write made backup, left no temp",
                    backup && !temp);
        } catch (Exception e) {
            check("atomic write tests threw: " + e, false);
        }

        // Bundled config carries profile/setup; messages carry the
        // honest-failure keys.
        String configText = readRepoFile(
                "lotus-core/src/main/resources/config.yml");
        if (configText != null) {
            java.util.List<String> bundled =
                    new java.util.ArrayList<String>(
                            java.util.Arrays.asList(
                                    configText.split("\n")));
            check("bundled profile.current custom",
                    "custom".equals(io.github.ik4w4.lotus.core.config
                            .ConfigEditor.get(bundled, "profile.current")));
            check("bundled setup.completed false",
                    "false".equals(io.github.ik4w4.lotus.core.config
                            .ConfigEditor.get(bundled, "setup.completed")));
            check("bundled setup.prompt-admins true",
                    "true".equals(io.github.ik4w4.lotus.core.config
                            .ConfigEditor.get(bundled,
                                    "setup.prompt-admins")));
        }
        String messagesText = readRepoFile(
                "lotus-core/src/main/resources/messages.yml");
        if (messagesText != null) {
            check("messages honest-failure keys present",
                    messagesText.contains("preset-partial:")
                            && messagesText.contains("preset-vetoed:")
                            && messagesText.contains("reload-partial:")
                            && messagesText.contains("difficulty-failed:"));
            // Compact summaries: pay-tax/eco-clamped name the
            // currency once; level-info is 3 lines, level-max 2.
            check("pay-tax currency once",
                    countOccurrences(lineOf(messagesText, "pay-tax:"),
                            "{currency}") == 1);
            check("eco-clamped currency once",
                    countOccurrences(lineOf(messagesText, "eco-clamped:"),
                            "{currency}") == 1);
            eq("level-info compact lines", 3L,
                    listLinesBetween(messagesText,
                            "level-info:", "level-max:"));
            eq("level-max compact lines", 2L,
                    listLinesBetween(messagesText,
                            "level-max:", "# /lotus help"));
        }
        String pluginText = readRepoFile(
                "lotus-core/src/main/java/io/github/ik4w4/lotus/core/"
                        + "LotusCorePlugin.java");
        if (pluginText != null) {
            check("menu command has tab completer",
                    pluginText.contains(
                            "getCommand(\"menu\").setTabCompleter"));
        }

        // Corrupt YAML: appendMissingKeys backs up, appends nothing,
        // never duplicates; Messages reload keeps previous values.
        try {
            java.io.File dir = java.nio.file.Files
                    .createTempDirectory("lotus-corrupt").toFile();
            java.io.File cfg = new java.io.File(dir, "config.yml");
            String corrupt = "economy:\n\tmax-balance: [unclosed\n";
            java.nio.file.Files.write(cfg.toPath(), corrupt.getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            java.util.Map<String, Object> defaults =
                    new java.util.LinkedHashMap<String, Object>();
            defaults.put("profile.current", "custom");
            defaults.put("setup.completed", Boolean.FALSE);
            java.util.logging.Logger log =
                    java.util.logging.Logger.getLogger("lotus-test-corrupt");
            log.setUseParentHandlers(false);
            int appended = Messages.appendMissingKeys(cfg, defaults, log);
            eq("corrupt append adds nothing", 0L, appended);
            eqS("corrupt file untouched", corrupt,
                    new String(java.nio.file.Files.readAllBytes(
                            cfg.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8));
            int backups = 0;
            for (String name : dir.list()) {
                if (name.startsWith("config.yml.bak-")) backups++;
            }
            eq("corrupt file backed up once", 1L, backups);
            Messages.appendMissingKeys(cfg, defaults, log);
            backups = 0;
            for (String name : dir.list()) {
                if (name.startsWith("config.yml.bak-")) backups++;
            }
            eq("corrupt re-append no duplicate backup/block", 1L,
                    backups);
            check("yaml guard detects corrupt",
                    io.github.ik4w4.lotus.core.config.YamlGuard
                            .parseError(cfg) != null);

            java.io.File msgFile = new java.io.File(dir, "messages.yml");
            java.nio.file.Files.write(msgFile.toPath(),
                    "balance: \"&7Mine {amount}\"\n".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            String bundled = "balance: \"&7Default {amount}\"\n";
            Messages messages = new Messages(msgFile,
                    new java.io.ByteArrayInputStream(bundled.getBytes(
                            java.nio.charset.StandardCharsets.UTF_8)),
                    log);
            eqS("messages before corruption", "\u00a77Mine 3",
                    messages.get("balance", "amount", 3));
            java.nio.file.Files.write(msgFile.toPath(),
                    "balance: [broken\n".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            boolean reloaded = messages.reload(msgFile,
                    new java.io.ByteArrayInputStream(bundled.getBytes(
                            java.nio.charset.StandardCharsets.UTF_8)));
            check("corrupt messages reload reports failure", !reloaded);
            eqS("corrupt messages reload keeps previous",
                    "\u00a77Mine 4",
                    messages.get("balance", "amount", 4));
            eqS("corrupt messages file not appended to",
                    "balance: [broken\n",
                    new String(java.nio.file.Files.readAllBytes(
                            msgFile.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8));
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            System.out.println("SKIP corrupt-YAML tests (classpath"
                    + " SnakeYAML mismatch): " + e);
        } catch (Exception e) {
            check("corrupt-YAML tests threw: " + e, false);
        }
    }

    private static String lineOf(String text, String prefix) {
        for (String line : text.split("\n")) {
            if (line.startsWith(prefix)) return line;
        }
        return "";
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        for (int i = text.indexOf(needle); i >= 0;
                i = text.indexOf(needle, i + needle.length())) {
            count++;
        }
        return count;
    }

    /** YAML list items ("  - ...") between two marker lines. */
    private static long listLinesBetween(String text, String from,
                                         String to) {
        int start = text.indexOf(from);
        int end = start < 0 ? -1 : text.indexOf(to, start);
        if (start < 0 || end < 0) return -1L;
        long count = 0L;
        for (String line : text.substring(start, end).split("\n")) {
            if (line.startsWith("  - ")) count++;
        }
        return count;
    }

    private static String readRepoFile(String relative) {
        String[] prefixes = {"", "lotus-core/", "../"};
        for (String prefix : prefixes) {
            java.io.File file = new java.io.File(prefix + relative);
            if (file.exists()) {
                try {
                    return new String(java.nio.file.Files.readAllBytes(
                            file.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8);
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    // Bounded async writer, config-migration backup, Core DB async
    // saves: no caller waits on disk, queue never grows past its
    // bound, coalesced saves keep order behind ledger appends.
    private static void persistenceTests() {
        try {
            // --- BoundedWriter bound + backpressure ---
            final java.util.concurrent.CountDownLatch block =
                    new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch started =
                    new java.util.concurrent.CountDownLatch(1);
            final java.util.List<String> ran =
                    java.util.Collections.synchronizedList(
                            new java.util.ArrayList<String>());
            io.github.ik4w4.lotus.core.data.BoundedWriter writer =
                    new io.github.ik4w4.lotus.core.data.BoundedWriter(
                            "test-writer", 3, null);
            check("writer accepts blocking task", writer.submit(
                    new Runnable() {
                        public void run() {
                            started.countDown();
                            try { block.await(); }
                            catch (InterruptedException e) { }
                            ran.add("block");
                        }
                    }));
            started.await(5, java.util.concurrent.TimeUnit.SECONDS);
            check("writer accepts to capacity",
                    writer.submit(task(ran, "a"))
                            && writer.submit(task(ran, "b"))
                            && writer.submit(task(ran, "c")));
            eq("writer pending at bound", 3L, writer.pendingCount());
            check("writer refuses past bound (no block, no drop-run)",
                    !writer.submit(task(ran, "overflow")));
            check("writer canAccept false when full",
                    !writer.canAccept(1));
            // Coalesced replacement still accepted for a pending key.
            check("writer coalesced first", writer.submitCoalesced(
                    "k", task(ran, "k1")) == false);
            block.countDown();
            check("writer flush drains", writer.flush(5000L));
            eqS("writer ran in order, overflow never ran",
                    "[block, a, b, c]", ran.toString());
            writer.close(5000L);
            check("writer refuses after close",
                    !writer.submit(task(ran, "late")));

            // --- Coalescing + order behind appends ---
            ran.clear();
            final java.util.concurrent.CountDownLatch block2 =
                    new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch started2 =
                    new java.util.concurrent.CountDownLatch(1);
            io.github.ik4w4.lotus.core.data.BoundedWriter w2 =
                    new io.github.ik4w4.lotus.core.data.BoundedWriter(
                            "test-writer-2", 8, null);
            w2.submit(new Runnable() {
                public void run() {
                    started2.countDown();
                    try { block2.await(); }
                    catch (InterruptedException e) { }
                }
            });
            started2.await(5, java.util.concurrent.TimeUnit.SECONDS);
            w2.submitCoalesced("player", task(ran, "save-v1"));
            w2.submit(task(ran, "ledger"));
            w2.submitCoalesced("player", task(ran, "save-v2"));
            eq("coalesced saves count once", 2L, w2.pendingCount());
            block2.countDown();
            check("coalesce flush", w2.flush(5000L));
            eqS("latest snapshot only, behind the ledger append",
                    "[ledger, save-v2]", ran.toString());
            w2.close(5000L);

            // --- Reservations hold capacity for a write sequence ---
            ran.clear();
            io.github.ik4w4.lotus.core.data.BoundedWriter w3 =
                    new io.github.ik4w4.lotus.core.data.BoundedWriter(
                            "test-writer-3", 2, null);
            io.github.ik4w4.lotus.core.data.BoundedWriter.Reservation
                    held = w3.tryReserve(2);
            check("reservation granted within bound", held != null);
            check("held capacity refuses other submissions",
                    !w3.submit(task(ran, "other"))
                            && w3.tryReserve(1) == null
                            && !w3.canAccept(1));
            check("reserved writes always land",
                    w3.submitReserved(held, task(ran, "ledger"))
                            && w3.submitCoalescedReserved(held,
                                    "player", task(ran, "snapshot")));
            w3.release(held);
            check("reservation flush", w3.flush(5000L));
            eqS("reserved sequence ran in order",
                    "[ledger, snapshot]", ran.toString());
            io.github.ik4w4.lotus.core.data.BoundedWriter.Reservation
                    spare = w3.tryReserve(2);
            w3.release(spare);
            check("released capacity is reusable",
                    w3.submit(task(ran, "after-release")));
            w3.close(5000L);

            // --- ConfigBackup: before-write copy, never overwrite ---
            java.io.File dir = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "lotus-core-test-" + System.nanoTime());
            dir.mkdirs();
            java.io.File cfg = new java.io.File(dir, "config.yml");
            java.nio.file.Files.write(cfg.toPath(),
                    "owner: edit\n".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8));
            java.io.File bak = io.github.ik4w4.lotus.core.config
                    .ConfigBackup.backupBeforeWrite(cfg, null);
            check("backup created beside config",
                    bak != null && bak.isFile()
                            && bak.getName().startsWith("config.yml.bak-"));
            eqS("backup holds pre-migration bytes", "owner: edit\n",
                    new String(java.nio.file.Files.readAllBytes(
                            bak.toPath()),
                            java.nio.charset.StandardCharsets.UTF_8));
            java.io.File bak2 = io.github.ik4w4.lotus.core.config
                    .ConfigBackup.backupBeforeWrite(cfg, null);
            check("second backup is a new file, first untouched",
                    bak2 != null && !bak2.equals(bak) && bak.isFile());
            check("backup of absent file is null (first install)",
                    io.github.ik4w4.lotus.core.config.ConfigBackup
                            .backupBeforeWrite(
                                    new java.io.File(dir, "nope.yml"),
                                    null) == null);

            // --- appendMissingKeys backs up before appending ---
            // (classic test classpath pairs the 1.16.5 API with
            // SnakeYAML 2.2, which cannot construct YamlConfiguration;
            // this section runs for real on the modern classpath,
            // same skip pattern as messagesTests.)
            try {
            java.util.Map<String, Object> defaults =
                    new java.util.LinkedHashMap<String, Object>();
            defaults.put("newsection", "x");
            defaults.put("added-key", Integer.valueOf(7));
            int before = dir.list().length;
            int appended = Messages.appendMissingKeys(cfg, defaults, null);
            check("merge appended missing keys", appended >= 1);
            check("merge wrote a backup first",
                    dir.list().length == before + 1);
            String merged = new String(java.nio.file.Files.readAllBytes(
                    cfg.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("merge kept owner edit and added key",
                    merged.contains("owner: edit")
                            && merged.contains("added-key"));
            int afterFirst = dir.list().length;
            Messages.appendMissingKeys(cfg, defaults, null);
            eq("merge with nothing missing writes no backup",
                    (long) afterFirst, (long) dir.list().length);
            } catch (NoSuchMethodError | NoClassDefFoundError e) {
                System.out.println("SKIP merge-backup tests (classpath"
                        + " SnakeYAML mismatch): " + e);
            }

            // --- Core Database: async save + ledger + reopen ---
            io.github.ik4w4.lotus.core.data.Database db =
                    new io.github.ik4w4.lotus.core.data.Database(
                            java.util.logging.Logger.getLogger("test"),
                            dir, "lotus.db");
            check("database opens", db.open());
            check("database writer bounded",
                    db.writerCapacity() == io.github.ik4w4.lotus.core
                            .data.BoundedWriter.DEFAULT_CAPACITY);
            java.util.UUID uuid = java.util.UUID.randomUUID();
            long now = System.currentTimeMillis();
            PlayerData data = new PlayerData(uuid, "Alex", 500L, 0L,
                    now, now);
            check("async save accepted", db.savePlayerAsync(data));
            check("ledger debit queued", db.logTransactionAsync(
                    uuid, -200L, 300L, "gamble-coinflip-1"));
            data.setCoins(300L);
            check("async save after debit accepted",
                    db.savePlayerAsync(data));
            check("hasLedgerDebit fast path (session index)",
                    db.hasLedgerDebit(uuid, "gamble-coinflip-1"));
            check("hasLedgerDebit miss is false",
                    !db.hasLedgerDebit(uuid, "gamble-coinflip-999"));
            check("database flush drains", db.flushSync());
            eq("database pending drained", 0L, db.pendingWrites());
            db.close();

            io.github.ik4w4.lotus.core.data.Database reopened =
                    new io.github.ik4w4.lotus.core.data.Database(
                            java.util.logging.Logger.getLogger("test"),
                            dir, "lotus.db");
            check("database reopens", reopened.open());
            java.util.List<PlayerData> players =
                    reopened.loadAllPlayers();
            check("async save persisted across reopen",
                    players.size() == 1
                            && players.get(0).getCoins() == 300L);
            check("hasLedgerDebit after reopen (loaded index)",
                    reopened.hasLedgerDebit(uuid, "gamble-coinflip-1"));
            reopened.close();
        } catch (Exception e) {
            check("persistenceTests threw: " + e, false);
        }
    }

    // Adventure adapter: Modern floor gate is pure; with no server
    // the Adventure path stays off (legacy), and the reflection
    // deserialize either works (Adventure on the test classpath) or
    // cleanly returns null - never throws into shared code.
    private static void adventureTests() {
        check("adventure classic 1.16.5 not modern",
                !io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("1.16.5-R0.1-SNAPSHOT"));
        check("adventure 1.20.4 not modern",
                !io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("1.20.4-R0.1-SNAPSHOT"));
        check("adventure 1.20.5 modern",
                io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("1.20.5-R0.1-SNAPSHOT"));
        check("adventure 1.21 modern",
                io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("1.21-R0.1-SNAPSHOT"));
        check("adventure 26.4.1 modern",
                io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("26.4.1-123-abc"));
        check("adventure junk version not modern",
                !io.github.ik4w4.lotus.core.util.AdventureText
                        .isModernVersion("junk")
                        && !io.github.ik4w4.lotus.core.util.AdventureText
                                .isModernVersion(null)
                        && !io.github.ik4w4.lotus.core.util.AdventureText
                                .isModernVersion("1.20"));
        check("adventure normalize raw ampersand code",
                "\u00a7e\u2190 Back to Skills".equals(
                        io.github.ik4w4.lotus.core.util.AdventureText
                                .normalize("&e\u2190 Back to Skills")));
        check("adventure off with no server (legacy path)",
                !io.github.ik4w4.lotus.core.util.AdventureText
                        .adventureAvailable());
        Object component = io.github.ik4w4.lotus.core.util
                .AdventureText.toComponent(
                        "\u00a7aHi \u00a7x\u00a7f\u00a7f\u00a70\u00a70"
                                + "\u00a7a\u00a7aHex");
        check("adventure deserialize null-or-component",
                component == null
                        || component.toString().contains("Hi"));
        if (component != null) {
            check("adventure hex colour parsed",
                    component.toString().contains("#FF00AA"));
        }
    }

    private static Runnable task(final java.util.List<String> ran,
                                 final String name) {
        return new Runnable() {
            public void run() { ran.add(name); }
        };
    }
}
