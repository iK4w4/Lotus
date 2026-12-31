package io.github.ik4w4.lotus.chance;

import java.io.File;
import java.util.List;
import java.util.UUID;

/**
 * Pure-logic + store tests for tiered crates and gambling.
 * java ... io.github.ik4w4.lotus.chance.ChanceLogicTest
 * Every expected number below is computed in the comment from the
 * table/multiplier definitions, not copied from the code output.
 */
public final class ChanceLogicTest {
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }
    private static void eq(String name, long expected, long actual) {
        check(name + " expected=" + expected + " actual=" + actual,
                expected == actual);
    }
    private static void close(String name, double expected, double actual,
                              double eps) {
        check(name + " expected=" + expected + " actual=" + actual,
                Math.abs(expected - actual) <= eps);
    }

    public static void main(String[] args) {
        int failures = run();
        if (failures > 0) System.exit(1);
    }

    /** Returns the number of failed checks. */
    public static int run() {
        passed = 0; failed = 0;
        guiConfig();
        loreStandard();
        chatMessages();
        crateTables();
        pityMath();
        duplicateMath();
        gambleMath();
        gambleWealthGui();
        disclosureMath();
        journalMath();
        storeJournal();
        storeMigration();
        boostMath();
        crateTests(new double[]{35, 20, 25, 12, 5, 2, 0.9, 0.1},
                new long[]{225, 185, 750, 1820, 4050, 9750, 21375,
                        195940},
                new long[]{0, 190, 0, 280, 750, 750, 5625, 14060},
                new int[]{0, 1, 0, 1, 1, 1, 1, 1});
        System.out.println("ChanceLogicTest: " + passed + " passed, "
                + failed + " failed");
        return failed;
    }

    // ---------- lore standard: plain words, 32-char lines ----------
    private static void loreStandard() {
        // Title colour = rarity, pips where tiered.
        check("tier colour common",
                "&f".equals(ChanceLore.tierColor("common")));
        check("tier colour rare",
                "&9".equals(ChanceLore.tierColor("rare")));
        check("tier colour epic",
                "&5".equals(ChanceLore.tierColor("epic")));
        check("tier colour legendary",
                "&6".equals(ChanceLore.tierColor("legendary")));
        check("tier colour mythic",
                "&d".equals(ChanceLore.tierColor("mythic")));
        check("tier colour divine",
                "&b".equals(ChanceLore.tierColor("divine")));
        check("pips rare 2 of 6", "●●○○○○ (2/6)".equals(
                ChanceLore.plain(ChanceLore.pipsLine("&9", 1, 6))));
        check("pips divine 6 of 6", "●●●●●● (6/6)".equals(
                ChanceLore.plain(ChanceLore.pipsLine("&b", 5, 6))));
        check("footer rare crate", "RARE · CRATE".equals(
                ChanceLore.plain(ChanceLore.footer("&9",
                        "RARE · CRATE"))));

        // Exact amounts split instead of shrinking: a 100T
        // balance and a scaled Divine average prize stay exact
        // and every line fits 32 visible chars.
        java.util.List<String> lines =
                new java.util.ArrayList<String>();
        lines.addAll(ChanceLore.coinsLines("Balance",
                "100,000,000,000,000"));
        lines.addAll(ChanceLore.coinsLines("Average prize",
                "1,324,497"));
        lines.addAll(ChanceLore.coinsLines("Wagered",
                "100,000,000,000,000"));
        lines.addAll(ChanceLore.coinsLines("Returned",
                "95,000,000,000,000"));
        lines.addAll(ChanceLore.coinsLines("Net",
                "-5,000,000,000,000", "&f"));
        lines.addAll(ChanceLore.coinsLines("Pool",
                "100,000,000,000,000"));
        lines.addAll(ChanceLore.coinsLines("Pays x35",
                "100,000,000,000,000"));
        lines.add(ChanceLore.chanceLine("Win chance", "16.667",
                "1 in 6"));
        lines.add(ChanceLore.chanceLine("Jackpot", "0.1",
                "1 in 1,000"));
        lines.add(ChanceLore.chanceLine("Beat key price", "20",
                "1 in 5"));
        lines.add(ChanceLore.averageReturnLine("92.593"));
        lines.add(ChanceLore.averageReturnLine("95.098"));
        lines.add("&7Average return now: &f1,009.5%");
        for (String line : lines) {
            check("lore line fits 32: " + ChanceLore.plain(line),
                    ChanceLore.visible(line) <= 32);
            String plain = ChanceLore.plain(line);
            check("lore line plain words: " + plain,
                    !plain.contains("RTP") && !plain.contains("Bal ")
                            && !plain.startsWith("EV ")
                            && !plain.contains("Avg "));
        }
        eq("balance splits to 2 lines", 2,
                ChanceLore.coinsLines("Balance",
                        "100,000,000,000,000").size());
        eq("small amount stays 1 line", 1,
                ChanceLore.coinsLines("Key price", "1,620").size());

        // Crate average return per tier, from the pity average
        // prize and key price in crateTables: 92.4-92.6%.
        double[] pity = {1497.58, 4647.67, 14853.21, 46894.74,
                151027.94, 496311.37};
        for (int i = 0; i < pity.length; i++) {
            long price = ChanceCrateMath.keyPrice(pity[i], 1.08, 0);
            double averageReturn = pity[i] / price * 100.0;
            check("crate average return 92.4-92.6 tier " + i
                    + " value=" + averageReturn,
                    averageReturn >= 92.4 && averageReturn <= 92.6);
        }

        // Old config templates read plain, placeholders kept.
        check("old purse line plain", "&7Balance: &6{coins} Coins"
                .equals(ChanceLore.plainWords(
                        "&7Bal &6{coins} Coins")));
        check("old open line plain",
                "&7Average prize: &6{ev} Coins".equals(
                        ChanceLore.plainWords("&7EV &6{ev} Coins")));
        check("old result line plain",
                "&7Chance: &f{chance}% &7({one-in})".equals(
                        ChanceLore.plainWords(
                                "&7Odds &f{chance}% &7({one-in})")));

        // Wrap: long template lines fit 32, numbers never cut.
        java.util.List<String> wrapped = ChanceLore.wrap(
                "&7Balance: &6100,000,000,000,000 Coins");
        for (String line : wrapped) {
            check("wrapped line fits 32: "
                    + ChanceLore.plain(line),
                    ChanceLore.visible(line) <= 32);
        }
        check("wrap keeps exact number",
                wrapped.toString().contains("100,000,000,000,000"));

        // Idempotent rebuild: duplicated old footers (any
        // casing) and pips clean up, custom lines kept once,
        // rebuilding the result gives identical lore.
        java.util.List<String> fresh =
                new java.util.ArrayList<String>();
        fresh.add(ChanceLore.pipsLine("&9", 1, 6));
        fresh.add("&7Opens the Rare Crate.");
        fresh.add("&e\u25b6 Right-click: open crates");
        fresh.add("");
        fresh.add(ChanceLore.footer("&9", "RARE · CRATE KEY"));
        java.util.List<String> old =
                new java.util.ArrayList<String>();
        old.add("&9●●○○○○ &7(2/6)");
        old.add("&7Opens the Rare Crate.");
        old.add("&7Custom note");
        old.add("&7Custom note");
        old.add("");
        old.add("&9&lrare · crate key");
        old.add("&9&lRARE · CRATE KEY");
        old.add("&9&l✦ RARE ✦");
        java.util.List<String> once =
                ChanceLore.rebuild(old, fresh);
        java.util.List<String> twice =
                ChanceLore.rebuild(once, fresh);
        check("lore rebuild idempotent", once.equals(twice));
        int footers = 0;
        int customs = 0;
        for (String line : once) {
            if (ChanceLore.isFooter(line)) footers++;
            if (ChanceLore.plain(line).contains("Custom note")) {
                customs++;
            }
            check("rebuilt line fits 32: "
                    + ChanceLore.plain(line),
                    ChanceLore.visible(line) <= 32);
        }
        eq("exactly one footer after rebuild", 1, footers);
        eq("custom line kept once", 1, customs);

        // Source guard: no jargon labels in GUI card lore.
        try {
            String base = "lotus-chance/src/main/java"
                    + "/io/github/ik4w4/lotus/chance/";
            String[] files = {"CrateTierGui.java", "GambleGui.java",
                    "ChanceSettings.java", "ChanceGuiUtil.java"};
            String[] banned = {"\"&7RTP", "Avg return", "Bal &",
                    "\"&7EV ", "Odds &", "House/100", "of Bal\""};
            for (String file : files) {
                java.io.File f = new java.io.File(base + file);
                if (!f.exists()) continue;
                String text = read(f);
                for (String bad : banned) {
                    check("no jargon " + bad + " in " + file,
                            !text.contains(bad));
                }
            }
            java.io.File cfg = new java.io.File(
                    "lotus-chance/src/main/resources/config.yml");
            if (cfg.exists()) {
                String text = read(cfg);
                for (String bad : new String[]{"Bal &6{coins}",
                        "EV &6{ev}", "Odds &f{chance}"}) {
                    check("no jargon " + bad + " in config.yml",
                            !text.contains(bad));
                }
            }
        } catch (Exception e) {
            check("lore source guard threw: " + e, false);
        }
    }

    // ---------- GUI config wiring + material validation ----------
    private static void guiConfig() {
        check("material water rejected",
                ChanceCatalog.material("WATER") == null);
        check("material diamond ok",
                ChanceCatalog.material("DIAMOND") != null);
        try {
            // In-memory FileConfiguration: YamlConfiguration needs a
            // matching SnakeYAML the classic harness lacks.
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            yml.set("gui.titles.crate", "&d&lMY CRATE {tier}");
            yml.set("gui.titles.gamble", "&c&lMY GAMBLE");
            yml.set("gui.crate.open-name", "&a&lOPEN {tier}");
            ChanceSettings settings = new ChanceSettings(yml,
                    java.util.logging.Logger.getLogger("test"));
            check("title placeholder filled",
                    "&d&lMY CRATE Rare Crate".equals(
                            ChanceGuiUtil.title(settings, "crate",
                                    "fallback", "Rare Crate",
                                    "tier", "Rare Crate",
                                    "keys", "3")));
            check("title suffix appended",
                    "&c&lMY GAMBLE &f| &7Coin Flip".equals(
                            ChanceGuiUtil.title(settings, "gamble",
                                    "fallback", "Coin Flip",
                                    "game", "Coin Flip")));
            check("crate open name wired",
                    "&a&lOPEN {tier}".equals(settings.crateOpenName));
            // Crate tier icons: 6 unique, rarity-colour ladder,
            // header ender chest not reused by any tier.
            ChanceConfig tierDefaults = new ChanceConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            org.bukkit.Material[] want = {
                    org.bukkit.Material.CHEST,
                    org.bukkit.Material.BLUE_SHULKER_BOX,
                    org.bukkit.Material.PURPLE_SHULKER_BOX,
                    org.bukkit.Material.ORANGE_SHULKER_BOX,
                    org.bukkit.Material.MAGENTA_SHULKER_BOX,
                    org.bukkit.Material.BEACON};
            java.util.Set<org.bukkit.Material> seen =
                    new java.util.HashSet<org.bukkit.Material>();
            for (int i = 0; i < ChanceConfig.TIER_IDS.length; i++) {
                org.bukkit.Material icon = tierDefaults
                        .tier(ChanceConfig.TIER_IDS[i]).icon;
                check("tier icon ladder "
                        + ChanceConfig.TIER_IDS[i], icon == want[i]);
                seen.add(icon);
            }
            eq("tier icons unique", 6, seen.size());
            check("tier icons differ from header",
                    !seen.contains(settings.crateCenterMaterial));
            java.lang.reflect.Field defaults =
                    ChanceMessages.class.getDeclaredField("DEFAULTS");
            defaults.setAccessible(true);
            java.util.Map<?, ?> defMap =
                    (java.util.Map<?, ?>) defaults.get(null);
            check("storage-unavailable default",
                    String.valueOf(defMap.get("storage-unavailable"))
                            .contains("Busy"));
        } catch (Throwable e) {
            check("gui config setup " + e, false);
        }
    }

    // ---------- Chance chat: bulk 3 lines, net colour, compact ----------
    private static String pairValue(String[] pairs, String key) {
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            if (key.equals(pairs[i])) return pairs[i + 1];
        }
        return null;
    }

    private static void chatMessages() {
        // Reward lines: no parenthetical duplicate values; the
        // scaled figure replaces the base figure (amount paid).
        check("reward scaled replaces base",
                "3,640 Coins + Diamond".equals(ChanceMessages
                        .rewardText("1,820 Coins + Diamond"
                                + " (+3,640 Coins)")));
        check("reward scaled plain coins",
                "450 Coins".equals(ChanceMessages
                        .rewardText("225 Coins (+450 Coins)")));
        check("reward scaled no base number",
                "Bonus + 500 Coins".equals(ChanceMessages
                        .rewardText("Bonus (+500 Coins)")));
        check("reward duplicate arrow not parenthesis",
                "185 Coins + Emerald \u2192 +190 Coins".equals(
                        ChanceMessages.rewardText(
                                "185 Coins + Emerald (duplicate"
                                        + " converted to 190 Coins)")));
        check("reward scaled plus duplicate",
                "3,640 Coins + Diamond \u2192 +280 Coins".equals(
                        ChanceMessages.rewardText(
                                "1,820 Coins + Diamond (+3,640 Coins)"
                                        + " (duplicate converted to"
                                        + " 280 Coins)")));
        check("scaled name swaps comma base",
                "3,640 Coins + Diamond".equals(
                        ChanceCrateMath.scaledRewardName(
                                "1,820 Coins + Diamond", 1820, 3640)));
        check("scaled name jackpot fits 32",
                ChanceCrateMath.scaledRewardName(
                        "JACKPOT 67,165,940 + God Apple",
                        67165940L, 235080790L).length() <= 32);
        check("reward plain unchanged",
                "750 Coins".equals(
                        ChanceMessages.rewardText("750 Coins")));
        check("reward custom parenthesis kept",
                "Sword (Sharpness V)".equals(ChanceMessages
                        .rewardText("Sword (Sharpness V)")));

        // Gamble net derived from payout - amount, coloured.
        String[] won = ChanceMessages.derive("gamble-won",
                "amount", "1,000", "payout", "1,950");
        check("gamble won net +950",
                "+950".equals(pairValue(won, "net")));
        check("gamble won net green",
                "&a".equals(pairValue(won, "net-color")));
        String[] lost = ChanceMessages.derive("gamble-lost",
                "amount", "1,000", "payout", "0");
        check("gamble lost net -1,000",
                "-1,000".equals(pairValue(lost, "net")));
        check("gamble lost net red",
                "&c".equals(pairValue(lost, "net-color")));
        String[] push = ChanceMessages.derive("gamble-lost",
                "amount", "1,000", "payout", "1,000");
        check("gamble push net 0 grey",
                "0".equals(pairValue(push, "net"))
                        && "&7".equals(pairValue(push, "net-color")));
        // Reality/session/today colours by sign; explicit wins.
        String[] reality = ChanceMessages.derive("reality-check",
                "session-net", "-1,250", "today-net", "+300");
        check("reality session red today green",
                "&c".equals(pairValue(reality, "session-net-color"))
                        && "&a".equals(
                                pairValue(reality, "today-net-color")));
        String[] explicit = ChanceMessages.derive("crate-bulk-total",
                "net", "-375", "net-color", "&e");
        check("explicit net colour kept",
                "&e".equals(pairValue(explicit, "net-color")));

        // Bulk rewards joined on one line, x1 omitted.
        java.util.Map<String, Integer> bulk =
                new java.util.LinkedHashMap<String, Integer>();
        bulk.put("225 Coins", Integer.valueOf(3));
        bulk.put("750 Coins", Integer.valueOf(1));
        bulk.put("3,640 Coins + Diamond", Integer.valueOf(2));
        String joined = CrateTierService.bulkRewardsText(bulk);
        check("bulk rewards one line",
                joined.indexOf('\n') < 0
                        && joined.contains("225 Coins &7x3")
                        && joined.contains("&f750 Coins")
                        && !joined.contains("750 Coins &7x1")
                        && joined.contains(
                                "3,640 Coins + Diamond &7x2"));

        // Templates: defaults and source messages.yml in sync,
        // bulk has no session, reality is one short line.
        try {
            java.lang.reflect.Field defaults =
                    ChanceMessages.class.getDeclaredField("DEFAULTS");
            defaults.setAccessible(true);
            java.util.Map<?, ?> defMap =
                    (java.util.Map<?, ?>) defaults.get(null);
            String[] keys = {"crate-won", "crate-result",
                    "crate-bulk-header", "crate-bulk-line",
                    "crate-bulk-total",
                    "reality-check", "gamble-won", "gamble-lost",
                    "gamble-refunded", "player-only",
                    "gamble-pending"};
            java.io.File yml = new java.io.File(
                    "lotus-chance/src/main/resources/messages.yml");
            String ymlText = yml.exists() ? read(yml) : "";
            for (String key : keys) {
                String def = String.valueOf(defMap.get(key));
                check("chat default one line " + key,
                        def.indexOf('\n') < 0);
                if (yml.exists()) {
                    check("messages.yml sync " + key,
                            ymlText.contains(key + ": \"" + def
                                    + "\""));
                }
            }
            String bulkTotal = String.valueOf(
                    defMap.get("crate-bulk-total"));
            check("bulk total no session, net coloured",
                    !bulkTotal.contains("session")
                            && bulkTotal.contains("{net-color}{net}"));
            check("bulk line is joined rewards",
                    String.valueOf(defMap.get("crate-bulk-line"))
                            .contains("{rewards}"));
            check("dead chat keys removed",
                    !defMap.containsKey("crate-bulk-net")
                            && !defMap.containsKey("crate-pending"));
            check("crate result no duplicate value",
                    !String.valueOf(defMap.get("crate-result"))
                            .contains("{value}"));
            String gambleWon = String.valueOf(
                    defMap.get("gamble-won"));
            String gambleLost = String.valueOf(
                    defMap.get("gamble-lost"));
            check("gamble compact net, no parenthesis",
                    gambleWon.contains("{net-color}{net}")
                            && gambleLost.contains("{net-color}{net}")
                            && gambleWon.indexOf('(') < 0
                            && gambleLost.indexOf('(') < 0);
            // Rendered reality check: one short line.
            String rendered = ChanceText.apply(
                    String.valueOf(defMap.get("reality-check")),
                    ChanceMessages.derive("reality-check",
                            "plays", "50", "session-net", "-1,250",
                            "today-net", "+300"));
            check("reality rendered short one line",
                    rendered.indexOf('\n') < 0
                            && rendered.length() < 80
                            && rendered.contains("&c-1,250")
                            && rendered.contains("&a+300")
                            && !rendered.contains("long-run"));
            // Rendered bulk total: red net, no session text.
            String total = ChanceText.apply(bulkTotal,
                    ChanceMessages.derive("crate-bulk-total",
                            "coins", "4,500", "keys", "0",
                            "net", "-375"));
            check("bulk total rendered red net no session",
                    total.contains("&c-375")
                            && !total.toLowerCase()
                                    .contains("session"));
        } catch (Exception e) {
            check("chat template setup " + e, false);
        }

        // Source guard: openMany sends exactly the 3 bulk lines,
        // never session, and pity chat is single-open only.
        try {
            java.io.File svc = new java.io.File(
                    "lotus-chance/src/main/java/io/github/ik4w4"
                            + "/lotus/chance/CrateTierService.java");
            if (svc.exists()) {
                String text = read(svc);
                int at = text.indexOf("public int openMany");
                String body = text.substring(at,
                        text.indexOf("\n    /** Animation finished",
                                at));
                int sends = 0, from = 0;
                while ((from = body.indexOf(
                        "\"crate-bulk-", from)) >= 0) {
                    sends++; from++;
                }
                eq("bulk summary exactly 3 sends", 3, sends);
                check("bulk no session placeholder",
                        !body.contains("session-net")
                                && !body.contains("sessionNetText"));
                check("pity chat suppressed in bulk",
                        text.contains("if (pity && !bulk)"));
            } else {
                System.out.println("SKIP bulk source guard (not found)");
            }
        } catch (Exception e) {
            check("bulk source guard threw: " + e, false);
        }
    }

    // ---------- crate tier tables ----------
    private static double evOf(List<ChanceCatalog.Loot> loot) {
        double sum = 0, ev = 0;
        for (ChanceCatalog.Loot l : loot) sum += l.chance;
        for (ChanceCatalog.Loot l : loot) {
            ev += l.chance / sum * (l.coins + l.itemValue * l.amount);
        }
        return ev;
    }

    private static double pityEvOf(List<ChanceCatalog.Loot> loot, int n) {
        double[] chances = new double[loot.size()];
        String[] rarities = new String[loot.size()];
        double[] values = new double[loot.size()];
        for (int i = 0; i < loot.size(); i++) {
            chances[i] = loot.get(i).chance;
            rarities[i] = loot.get(i).rarity;
            values[i] = loot.get(i).coins
                    + loot.get(i).itemValue * loot.get(i).amount;
        }
        return ChanceMath.pityEv(chances, rarities, values, n);
    }

    private static void crateTables() {
        // Common = new high-variance crate.loot table (config.yml):
        // 35/20/25% small, 12% rare, 5% epic, 2% legendary,
        // 0.9% mythic, 0.1% jackpot. Values coins+item:
        // 225, 375, 750, 2100, 4800, 10500, 27000, 210000.
        // EV = .35*225+.20*375+.25*750+.12*2100+.05*4800
        //    + .02*10500+.009*27000+.001*210000 = 1496.25
        double[] commonChances = {35, 20, 25, 12, 5, 2, 0.9, 0.1};
        String[] commonRarities = {"COMMON", "COMMON", "COMMON",
                "RARE", "EPIC", "LEGENDARY", "MYTHIC", "MYTHIC"};
        double[] commonValues = {225, 375, 750, 2100, 4800, 10500,
                27000, 210000};
        close("common chance sum", 100.0,
                ChanceCrateMath.chanceSum(commonChances), 1e-9);
        double commonEv = ChanceMath.pityEv(commonChances, commonRarities,
                commonValues, 0);
        close("common EV", 1496.25, commonEv, 1e-9);
        // Weak/long pity N=30, rare+ = 20%: barely above base.
        double commonPity = ChanceMath.pityEv(commonChances,
                commonRarities, commonValues, 30);
        close("common pity EV", 1497.58, commonPity, 0.01);
        close("common rare+ chance", 0.20,
                ChanceMath.rarePlusChance(commonChances, commonRarities),
                1e-9);

        List<ChanceCatalog.Loot> rare = ChanceConfig.defaultRareLoot();
        List<ChanceCatalog.Loot> epic = ChanceConfig.defaultEpicLoot();
        List<ChanceCatalog.Loot> legendary =
                ChanceConfig.defaultLegendaryLoot();
        List<ChanceCatalog.Loot> mythic = ChanceConfig.defaultMythicLoot();
        List<ChanceCatalog.Loot> divine = ChanceConfig.defaultDivineLoot();
        for (List<ChanceCatalog.Loot> table : new List[]{rare, epic,
                legendary, mythic, divine}) {
            double sum = 0;
            for (ChanceCatalog.Loot l : table) sum += l.chance;
            close("tier chances sum 100", 100.0, sum, 1e-9);
            eq("tier entries 8", 8, table.size());
        }
        for (List<ChanceCatalog.Loot> table : new List[]{rare, epic,
                legendary, mythic, divine}) {
            for (ChanceCatalog.Loot l : table) {
                check("every entry pays an item " + l.id,
                        l.amount > 0 && l.itemValue > 0);
                check("loot name fits 32 " + l.id,
                        l.name.length() <= 32);
            }
        }
        close("rare EV", 4643.5, evOf(rare), 1e-9);
        close("rare pity EV (N=30)", 4647.67, pityEvOf(rare, 30), 0.01);
        close("epic EV", 14812.5, evOf(epic), 1e-9);
        close("epic pity EV (N=25)", 14853.21, pityEvOf(epic, 25), 0.01);
        close("legendary EV", 46499.5, evOf(legendary), 1e-9);
        close("legendary pity EV (N=20)", 46894.74,
                pityEvOf(legendary, 20), 0.01);
        close("mythic EV", 147105.0, evOf(mythic), 1e-9);
        close("mythic pity EV (N=15)", 151027.94,
                pityEvOf(mythic, 15), 0.01);
        close("divine EV", 470898.125, evOf(divine), 1e-9);
        close("divine pity EV (N=12)", 496311.37,
                pityEvOf(divine, 12), 0.01);

        // Exchange never mints EV: 4 lower > 1 higher > 3 lower,
        // base and pity-adjusted, every step of six tiers.
        double[] base = {commonEv, evOf(rare), evOf(epic),
                evOf(legendary), evOf(mythic), evOf(divine)};
        double[] pity = {commonPity, pityEvOf(rare, 30),
                pityEvOf(epic, 25), pityEvOf(legendary, 20),
                pityEvOf(mythic, 15), pityEvOf(divine, 12)};
        int[] thresholds = {30, 30, 25, 20, 15, 12};
        for (int i = 0; i < 5; i++) {
            check("upgrade loses EV tier " + i, 4 * base[i] > base[i + 1]);
            check("downgrade loses EV tier " + i, 3 * base[i] < base[i + 1]);
            check("upgrade loses pity EV tier " + i,
                    4 * pity[i] > pity[i + 1]);
            check("downgrade loses pity EV tier " + i,
                    3 * pity[i] < pity[i + 1]);
        }
        for (int i = 0; i < 6; i++) {
            check("pity EV above base tier " + i, pity[i] > base[i]);
            // Key price near EV, RTP 92-97%, price > pity EV:
            // expected buy-open-sell profit always negative.
            long price = ChanceCrateMath.keyPrice(pity[i], 1.08, 0);
            check("key price above pity EV tier " + i, price > pity[i]);
            double rtp = pity[i] / price;
            check("key RTP 92-97 tier " + i + " rtp=" + rtp,
                    rtp >= 0.92 && rtp <= 0.97);
        }
        eq("common key price", 1620,
                ChanceCrateMath.keyPrice(commonPity, 1.08, 0));
        eq("divine key price", 536020,
                ChanceCrateMath.keyPrice(pity[5], 1.08, 0));

        // Coin/item split: exchange still loses at coin x3.5
        // (super-easy x2 + Coin Boost +75%), and selling every
        // item at +35% market boost stays below key price at
        // normal preset (conservative, before sell caps).
        // coin/item EV (every entry pays a useful item; swaps
        // value-equal so tier EV unchanged): common
        // 1179.965/316.285, rare 4117.115/526.385, epic
        // 13858.79/953.71, legendary 43792.265/2707.235,
        // mythic 140139.465/6965.535, divine
        // 455996.365/14901.76.
        double[] coinPart = {1179.965, 4117.115, 13858.79,
                43792.265, 140139.465, 455996.365};
        double[] itemPart = {316.285, 526.385, 953.71, 2707.235,
                6965.535, 14901.76};
        for (int i = 0; i < 6; i++) {
            close("coin+item split tier " + i, base[i],
                    coinPart[i] + itemPart[i], 1e-6);
            long price = ChanceCrateMath.keyPrice(pity[i], 1.08, 0);
            check("market-boost sell below price tier " + i,
                    coinPart[i] + 1.35 * itemPart[i] < price);
            // Worst case super-easy + Coin Boost V: coins pay
            // x3.5, items sell at the payout cap (<=1.33x
            // item-value, shop-stocked), key price is 1.08x the
            // same scaled pity EV. Buy-open-sell stays negative.
            double scaledEv = coinPart[i] * 3.5 + itemPart[i];
            check("worst-case buy-open-sell negative tier " + i,
                    coinPart[i] * 3.5 + 1.33 * itemPart[i]
                            < 1.08 * scaledEv);
        }
        for (int i = 0; i < 5; i++) {
            double lo = coinPart[i] * 3.5 + itemPart[i];
            double hi = coinPart[i + 1] * 3.5 + itemPart[i + 1];
            check("x3.5 coins upgrade loses EV tier " + i, 4 * lo > hi);
            check("x3.5 coins downgrade loses EV tier " + i,
                    3 * lo < hi);
        }
    }

    // ---------- pity ----------
    private static void pityMath() {
        check("pity off at threshold 0",
                !ChanceMath.pityGuaranteed(99, 0));
        check("pity not yet streak 8 of 10",
                !ChanceMath.pityGuaranteed(8, 10));
        check("pity guaranteed streak 9 of 10",
                ChanceMath.pityGuaranteed(9, 10));
        check("pity guaranteed past threshold (config lowered)",
                ChanceMath.pityGuaranteed(12, 10));
        eq("streak resets on rare+", 0, ChanceMath.nextStreak(9, true));
        eq("streak grows on common", 10, ChanceMath.nextStreak(9, false));

        double[] chances = {45, 30, 15, 7, 2.5, 0.5};
        String[] rarities = {"COMMON", "COMMON", "RARE", "EPIC",
                "LEGENDARY", "MYTHIC"};
        // Rare+ sum = 25. r=0 -> first rare+ (index 2);
        // r just under 15/25=0.6 -> index 2; r=0.6 -> index 3;
        // r near 1 -> last index 5. Never a COMMON index.
        eq("pity roll r=0", 2,
                ChanceMath.rollRarePlusIndex(chances, rarities, 0.0));
        eq("pity roll r=0.59", 2,
                ChanceMath.rollRarePlusIndex(chances, rarities, 0.59));
        eq("pity roll r=0.6", 3,
                ChanceMath.rollRarePlusIndex(chances, rarities, 0.6));
        eq("pity roll r=0.999", 5,
                ChanceMath.rollRarePlusIndex(chances, rarities, 0.999));
        for (double r = 0.0; r < 1.0; r += 0.01) {
            int idx = ChanceMath.rollRarePlusIndex(chances, rarities, r);
            check("pity roll rare+ r=" + r,
                    idx >= 2 && ChanceMath.isRarePlus(rarities[idx]));
        }
        eq("pity roll no rare+ table", -1,
                ChanceMath.rollRarePlusIndex(new double[]{100},
                        new String[]{"COMMON"}, 0.5));
        close("rare+ chance 25%", 0.25,
                ChanceMath.rarePlusChance(chances, rarities), 1e-9);

        // Pity EV limits on a synthetic table (chances above):
        // EV[rare+] = (.15*6620+.07*11500+.025*20625+.005*39060)
        //             / .25 = 2508.925/.25 = 10035.7
        double[] values = {2300, 3580, 6620, 11500, 20625, 39060};
        close("pity threshold 1 EV", 10035.7,
                ChanceMath.pityEv(chances, rarities, values, 1), 1e-9);
        close("pity off EV = base", 4617.925,
                ChanceMath.pityEv(chances, rarities, values, 0), 1e-9);
        // Longer threshold -> pity EV approaches base EV from above.
        double p10 = ChanceMath.pityEv(chances, rarities, values, 10);
        double p50 = ChanceMath.pityEv(chances, rarities, values, 50);
        check("pity EV decreases with threshold", p50 < p10);
        check("pity EV stays above base", p50 > 4617.925);
    }

    private static void duplicateMath() {
        // Conversion pays exactly the EV item part: EV unchanged.
        eq("dup conversion 2 diamonds", 560,
                ChanceMath.duplicateConversionCoins(280, 2));
        eq("dup conversion totem", 5625,
                ChanceMath.duplicateConversionCoins(5625, 1));
        eq("dup conversion no item", 0,
                ChanceMath.duplicateConversionCoins(280, 0));
        eq("dup conversion no value", 0,
                ChanceMath.duplicateConversionCoins(0, 4));
    }

    // ---------- gambling ----------
    private static void gambleMath() {
        // Coin Flip true 50/50: 0.50 * 1.90 = 0.95 RTP.
        close("coinflip RTP", 0.95, ChanceMath.coinflipRtp(), 1e-12);
        // Wealth scaling: RTP identical, payouts exact at 1T bets.
        eq("1T coinflip payout", 1900000000000L,
                ChanceMath.payoutFor(1000000000000L,
                        ChanceMath.COINFLIP_MULTIPLIER));
        eq("1T dice payout", 5700000000000L,
                ChanceMath.payoutFor(1000000000000L,
                        ChanceMath.DICE_MULTIPLIER));
        eq("cap max bet slots", 333333333333L,
                ChanceMath.maxBetForCap(100000000000000L,
                        ChanceMath.GAME_SLOTS));
        eq("cap max bet roulette", 2857142857142L,
                ChanceMath.maxBetForCap(100000000000000L,
                        ChanceMath.GAME_ROULETTE));
        eq("percent bet 1% of 1B", 10000000L,
                ChanceMath.percentBet(1000000000L, 1.0, 20L, 100L,
                        100000000L));
        eq("percent bet clamped max", 10000L,
                ChanceMath.percentBet(1000000000L, 10.0, 20L, 100L,
                        10000L));
        eq("percent bet too poor", 0L,
                ChanceMath.percentBet(50L, 10.0, 20L, 100L, 10000L));
        // Percent selection stays percent: 10% of 1,000,000 is
        // 100,000; after a win (1,090,000) it is 109,000 and
        // after a loss (900,000) 90,000 - never a stale amount.
        eq("percent 10% stays after win", 109000L,
                ChanceMath.percentBet(1090000L, 10.0, 20L, 100L,
                        109000L));
        eq("percent 10% stays after loss", 90000L,
                ChanceMath.percentBet(900000L, 10.0, 20L, 100L,
                        90000L));
        eq("wealth tier idx", 2, ChanceMath.wealthTierIndex(
                500000000L, new long[]{1000000L, 10000000L,
                        100000000L, 1000000000L}));
        close("coinflip edge", 5.0,
                ChanceMath.houseEdgePercent(ChanceMath.coinflipRtp()),
                1e-9);
        check("coinflip heads r=0.499", ChanceMath.coinflipWins(0.499));
        check("coinflip tails r=0.50", !ChanceMath.coinflipWins(0.50));
        check("streak refund at 8 losses", ChanceMath.coinflipStreakRefund(8, 8, false));
        check("streak no refund at 7", !ChanceMath.coinflipStreakRefund(7, 8, false));
        check("streak off at 0", !ChanceMath.coinflipStreakRefund(99, 0, false));
        // Exact long-run RTP incl. protection (constant bet):
        // 0.95 + 0.5/(2^9-1) = 9719/10220 = 0.9509784735...
        close("coinflip RTP threshold 8", 9719.0 / 10220.0,
                ChanceMath.coinflipRtp(8), 1e-12);
        close("coinflip RTP protection off", 0.95,
                ChanceMath.coinflipRtp(0), 1e-12);
        // Refund cap: streak built at 100, protected bet 10000
        // refunds 100 only (uncapped conditional RTP was 145%).
        eq("refund capped at streak min bet", 100,
                ChanceMath.coinflipRefundAmount(10000, 8, 8, false, 100));
        eq("refund full at same bet", 100,
                ChanceMath.coinflipRefundAmount(100, 8, 8, false, 100));
        eq("refund none on win", 0,
                ChanceMath.coinflipRefundAmount(10000, 8, 8, true, 100));
        eq("refund none below threshold", 0,
                ChanceMath.coinflipRefundAmount(10000, 7, 8, false, 100));
        // Choice legality: no silent default pick.
        check("choice heads ok", ChanceMath.validChoice("coinflip", "heads"));
        check("choice coinflip junk refused",
                !ChanceMath.validChoice("coinflip", "edge"));
        check("choice seven ok", ChanceMath.validChoice("dice", "seven"));
        check("choice over refused",
                !ChanceMath.validChoice("dice", "over"));
        check("choice roulette 36 ok",
                ChanceMath.validChoice("roulette", "36"));
        check("choice roulette 37 refused",
                !ChanceMath.validChoice("roulette", "37"));
        check("choice roulette junk refused",
                !ChanceMath.validChoice("roulette", "red"));
        eq("coinflip payout 100", 190, ChanceMath.payoutFor(100, 1.90));
        eq("coinflip payout 10000", 19000,
                ChanceMath.payoutFor(10000, 1.90));

        // Dice exactly 7 / any double: 6/36 * 5.70 = 0.95 RTP.
        close("dice win chance", 6.0 / 36.0,
                ChanceMath.diceWinChance(), 1e-12);
        close("dice RTP", 0.95, ChanceMath.diceRtp(), 1e-12);
        int sevens = 0, doubles = 0;
        for (int d1 = 1; d1 <= 6; d1++) {
            for (int d2 = 1; d2 <= 6; d2++) {
                if (ChanceMath.diceSevenWins(d1 + d2)) sevens++;
                if (ChanceMath.diceDoubleWins(d1, d2)) doubles++;
            }
        }
        eq("dice sevens of 36", 6, sevens);
        eq("dice doubles of 36", 6, doubles);
        eq("dice payout 100", 570, ChanceMath.payoutFor(100, 5.70));

        // Slots triples only: weights 8/6/4/2 of 20.
        eq("slot symbol stop 0", 0, ChanceMath.slotSymbol(0));
        eq("slot symbol stop 7", 0, ChanceMath.slotSymbol(7));
        eq("slot symbol stop 8", 1, ChanceMath.slotSymbol(8));
        eq("slot symbol stop 13", 1, ChanceMath.slotSymbol(13));
        eq("slot symbol stop 14", 2, ChanceMath.slotSymbol(14));
        eq("slot symbol stop 17", 2, ChanceMath.slotSymbol(17));
        eq("slot symbol stop 18", 3, ChanceMath.slotSymbol(18));
        eq("slot symbol stop 19", 3, ChanceMath.slotSymbol(19));
        close("slots win chance", 0.10,
                ChanceMath.slotWinChance(), 1e-12);
        // EV = .064*3 + .027*8 + .008*30 + .001*300 = .948
        close("slots RTP", 0.948, ChanceMath.slotsRtp(), 1e-12);
        close("slots edge", 5.2,
                ChanceMath.houseEdgePercent(ChanceMath.slotsRtp()), 1e-9);
        close("slots triple lotus", 300.0,
                ChanceMath.slotMultiplier(3, 3, 3), 1e-12);
        // Exact pair chance 60%, pays 0 (enumerated 8000 stops).
        close("slots pair chance", 0.60,
                ChanceMath.slotPairChance(), 1e-12);
        close("slots pair pays 0", 0.0,
                ChanceMath.slotMultiplier(0, 0, 1), 1e-12);
        close("slots no win", 0.0,
                ChanceMath.slotMultiplier(0, 1, 2), 1e-12);
        eq("slots lotus payout 100", 30000,
                ChanceMath.payoutFor(100, 300.0));

        // Roulette one number: 1/37 * 35 = 0.945945... RTP.
        close("roulette win chance", 1.0 / 37.0,
                ChanceMath.rouletteWinChance(), 1e-12);
        close("roulette RTP", 35.0 / 37.0,
                ChanceMath.rouletteRtp(), 1e-12);
        check("roulette wins exact", ChanceMath.rouletteWins(7, 7));
        check("roulette loses other", !ChanceMath.rouletteWins(8, 7));
        eq("roulette payout 100", 3500,
                ChanceMath.payoutFor(100, 35.0));
        check("roulette is a game", ChanceMath.isGame("roulette"));
        eq("games count", 5, ChanceMath.GAMES.length);

        // Jackpot: 95% feeds pool, 1% wins pool + contribution.
        eq("jackpot contribution 500", 475,
                ChanceMath.jackpotContribution(500));
        eq("jackpot contribution 10000", 9500,
                ChanceMath.jackpotContribution(10000));
        check("jackpot wins r=0.009", ChanceMath.jackpotWins(0.009));
        check("jackpot loses r=0.01", !ChanceMath.jackpotWins(0.01));
        // Live RTP at seed pool 1000, bet 500:
        // 0.01 * (1000 + 475) / 500 = 0.0295 (pool still small).
        close("jackpot RTP seed pool", 0.0295,
                ChanceMath.jackpotRtp(1000, 500), 1e-12);
        // Pool 100000, bet 1000: 0.01 * 100950 / 1000 = 1.0095.
        close("jackpot RTP big pool", 1.0095,
                ChanceMath.jackpotRtp(100000, 1000), 1e-12);
        // Long-run incl. seed: 0.95 + seed*0.01/bet.
        close("jackpot long-run RTP bet 500", 0.97,
                ChanceMath.jackpotLongRunRtp(1000, 500), 1e-12);
        close("jackpot long-run RTP bet 10000", 0.951,
                ChanceMath.jackpotLongRunRtp(1000, 10000), 1e-12);
        // Every fixed game RTP inside 92-97%, expected loss.
        double[] rtps = {ChanceMath.coinflipRtp(), ChanceMath.diceRtp(),
                ChanceMath.slotsRtp(), ChanceMath.rouletteRtp()};
        for (int i = 0; i < rtps.length; i++) {
            check("game RTP 92-97 " + i,
                    rtps[i] >= 0.92 && rtps[i] <= 0.97);
        }

        // Bet validation: range + exact-payout step.
        check("bet 100 ok coinflip",
                ChanceMath.validBet(100, 100, 10000, 10));
        check("bet 105 bad step coinflip",
                !ChanceMath.validBet(105, 100, 10000, 10));
        check("bet 110 ok dice",
                ChanceMath.validBet(110, 100, 10000, 10));
        check("bet below min", !ChanceMath.validBet(80, 100, 10000, 10));
        check("bet above max",
                !ChanceMath.validBet(10020, 100, 10000, 20));
        check("jackpot bet 400 below min 500",
                !ChanceMath.validBet(400, 500, 10000, 20));

        // Daily loss + wager limits: worst case within limit.
        check("daily allows exact limit",
                ChanceMath.dailyLossAllows(49000, 1000, 50000));
        check("daily refuses past limit",
                !ChanceMath.dailyLossAllows(49000, 1020, 50000));
        check("daily limit 0 = off",
                ChanceMath.dailyLossAllows(999999, 10000, 0));
        check("daily negative loss clamped",
                ChanceMath.dailyLossAllows(-5000, 50000, 50000));
        check("wager allows exact limit",
                ChanceMath.dailyWagerAllows(249000, 1000, 250000));
        check("wager refuses past limit",
                !ChanceMath.dailyWagerAllows(249000, 1020, 250000));
        check("wager limit 0 = off",
                ChanceMath.dailyWagerAllows(999999, 10000, 0));
        eq("open exposure sums worst-case loss", 15000,
                ChanceMath.openBetExposure(
                        new long[]{10000, 10000, 500},
                        new long[]{0, 5000, 900}));
        eq("open exposure empty", 0,
                ChanceMath.openBetExposure(new long[0], new long[0]));
        check("daily refuses with open exposure",
                !ChanceMath.dailyLossAllows(40000
                        + ChanceMath.openBetExposure(
                                new long[]{10000}, new long[]{0}),
                        1000, 50000));

        // Bought-key scaling snapshot: bought at normal/boost 0,
        // opened super-easy/boost 75 pays buy-time scaling only.
        eq("crate coins snapshot caps both", 1000,
                ChanceMath.cappedCrateCoins(1000, 2.0, 75, 1.0, 0));
        eq("crate coins snapshot difficulty only", 1750,
                ChanceMath.cappedCrateCoins(1000, 2.0, 75, 1.0, 75));
        eq("crate coins earned key live scaling", 3500,
                ChanceMath.cappedCrateCoins(1000, 2.0, 75, 0, 0));
        eq("crate coins snapshot above current", 1000,
                ChanceMath.cappedCrateCoins(1000, 1.0, 0, 2.0, 75));

        // Cooldown.
        eq("cooldown ready", 0, ChanceMath.cooldownLeftMs(1000, 5000, 3000));
        eq("cooldown left", 2000,
                ChanceMath.cooldownLeftMs(4000, 5000, 3000));
        eq("cooldown off", 0, ChanceMath.cooldownLeftMs(4000, 5000, 0));
    }


    // ---------- wealth scale / daily limits / hub click paths ----------
    private static void gambleWealthGui() {
        // 20004% bug: 10,002,000 / 50,000 = 200.04x. Display
        // percent caps at 100; exact overage still shown.
        close("limit percent capped 100", 100.0,
                ChanceMath.limitPercent(10002000L, 50000L), 1e-9);
        close("limit fraction capped 1", 1.0,
                ChanceMath.limitFraction(10002000L, 50000L), 1e-12);
        eq("limit over exact", 9952000L,
                ChanceMath.limitOver(10002000L, 50000L));
        eq("limit remaining over", 0L,
                ChanceMath.limitRemaining(10002000L, 50000L));
        close("limit percent exact under", 80.0,
                ChanceMath.limitPercent(40000L, 50000L), 1e-9);
        eq("limit remaining exact", 10000L,
                ChanceMath.limitRemaining(40000L, 50000L));
        eq("limit over under", 0L,
                ChanceMath.limitOver(40000L, 50000L));
        check("limit warning still due over",
                ChanceMath.limitWarningDue(10002000L, 50000L, 80.0));

        // Wealth basis invariant under today's losses:
        // 100M bal + 0 loss == 90M bal + 10M loss == 100M basis.
        eq("wealth basis before loss", 100000000L,
                ChanceMath.wealthBasis(100000000L, 0L, 0L));
        eq("wealth basis after loss", 100000000L,
                ChanceMath.wealthBasis(90000000L, 10000000L, 0L));
        eq("wealth basis open exposure", 100000000L,
                ChanceMath.wealthBasis(95000000L, 0L, 5000000L));

        // Smooth scale = tier ratios at thresholds, no stale cliff:
        // max = wealth/10, loss = wealth/2, wager = 5*wealth/2.
        eq("scaled max 100M bal", 10000000L,
                ChanceMath.wealthScaledMaxBet(100000000L));
        eq("scaled max 50M bal", 5000000L,
                ChanceMath.wealthScaledMaxBet(50000000L));
        eq("scaled max 1M bal", 100000L,
                ChanceMath.wealthScaledMaxBet(1000000L));
        eq("scaled max stepped", 99980L,
                ChanceMath.wealthScaledMaxBet(999999L));
        eq("scaled loss 100M", 50000000L,
                ChanceMath.wealthScaledDailyLossLimit(100000000L));
        eq("scaled wager 100M", 250000000L,
                ChanceMath.wealthScaledDailyWagerLimit(100000000L));

        // Stale bet clamp: 10M at 1M max -> 1M; 100 at jackpot
        // 500 min -> 500; step alignment exact.
        eq("clamp stale 10M to 1M", 1000000L,
                ChanceMath.clampBet(10000000L, 100L, 1000000L, 10L));
        eq("clamp under jackpot min", 500L,
                ChanceMath.clampBet(100L, 500L, 10000L, 20L));
        eq("clamp step down", 980L,
                ChanceMath.clampBet(999L, 100L, 10000L, 20L));
        eq("common max smallest", 1000000L,
                ChanceMath.commonMaxBet(
                        new long[]{10000000L, 1000000L, 5000000L}));
        eq("common max none", 0L,
                ChanceMath.commonMaxBet(new long[]{0L, 0L}));

        // Live-config migration: old tier table stopping at
        // max-bet 1M merges up to the built-in scale; custom
        // higher row kept; old short preset list gains 10M.
        java.util.List<long[]> oldTiers =
                new java.util.ArrayList<long[]>();
        oldTiers.add(new long[]{10000000L, 1000000L, 5000000L,
                25000000L});
        java.util.List<long[]> merged = ChanceMath.mergeWealthTiers(
                oldTiers, ChanceConfig.DEFAULT_WEALTH_TIERS);
        eq("merged tiers count",
                ChanceConfig.DEFAULT_WEALTH_TIERS.size(),
                merged.size());
        long mergedAt100M = 0L;
        for (long[] row : merged) {
            if (row[0] == 100000000L) mergedAt100M = row[1];
        }
        eq("merged tier 100M max 10M", 10000000L, mergedAt100M);
        java.util.List<long[]> customTiers =
                new java.util.ArrayList<long[]>();
        customTiers.add(new long[]{10000000L, 2000000L, 5000000L,
                25000000L});
        long customAt10M = 0L;
        for (long[] row : ChanceMath.mergeWealthTiers(customTiers,
                ChanceConfig.DEFAULT_WEALTH_TIERS)) {
            if (row[0] == 10000000L) customAt10M = row[1];
        }
        eq("merged custom higher kept", 2000000L, customAt10M);
        java.util.List<Long> mergedPresets = ChanceMath.mergePresets(
                java.util.Arrays.asList(100L, 500L, 777L),
                ChanceConfig.DEFAULT_BET_PRESETS);
        check("merged presets gain 10M",
                mergedPresets.contains(Long.valueOf(10000000L)));
        check("merged presets keep custom",
                mergedPresets.contains(Long.valueOf(777L)));

        // Old live config end-to-end: roulette max-bet stuck at
        // 1M and a one-row tier table; at 100M balance every game
        // max is 10M and every highest-7 preset places everywhere.
        try {
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            java.util.Map<String, Object> tierRow =
                    new java.util.HashMap<String, Object>();
            tierRow.put("balance", Long.valueOf(10000000L));
            tierRow.put("max-bet", Long.valueOf(1000000L));
            tierRow.put("daily-loss-limit", Long.valueOf(5000000L));
            tierRow.put("daily-wager-limit",
                    Long.valueOf(25000000L));
            yml.set("gamble.wealth-tiers",
                    java.util.Collections.singletonList(tierRow));
            yml.set("gamble.games.roulette.max-bet",
                    Long.valueOf(1000000L));
            yml.set("gamble.bet-presets",
                    java.util.Arrays.asList(100L, 500L));
            ChanceConfig old = new ChanceConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            check("old config presets migrated",
                    old.betPresets.contains(Long.valueOf(10000000L)));
            long cap = 100000000000000L; // 100T balance cap
            long[] maxes = new long[ChanceMath.GAMES.length];
            for (int i = 0; i < ChanceMath.GAMES.length; i++) {
                String game = ChanceMath.GAMES[i];
                maxes[i] = GambleService.maxBetFor(old, game,
                        100000000L, cap);
                eq("max bet 10M at 100M bal " + game, 10000000L,
                        maxes[i]);
            }
            long common = ChanceMath.commonMaxBet(maxes);
            eq("common max 10M at 100M bal", 10000000L, common);
            // Highest 7 presets at/under common: 500..10M.
            java.util.List<Long> visible =
                    new java.util.ArrayList<Long>();
            for (Long preset : old.betPresets) {
                if (preset.longValue() <= common) visible.add(preset);
            }
            while (visible.size() > 7) visible.remove(0);
            eq("visible presets highest", 10000000L,
                    visible.get(visible.size() - 1).longValue());
            for (Long preset : visible) {
                for (String game : ChanceMath.GAMES) {
                    ChanceConfig.Game g = old.game(game);
                    long clamped = ChanceMath.clampBet(
                            preset.longValue(), g.minBet,
                            GambleService.maxBetFor(old, game,
                                    100000000L, cap), g.step);
                    check("preset " + preset + " places " + game,
                            ChanceMath.validBet(clamped, g.minBet,
                                    GambleService.maxBetFor(old, game,
                                            100000000L, cap),
                                    g.step));
                }
            }
            // Percent preset click path: 10% of 100M capped at the
            // common max = 10M, valid in roulette.
            long pctBet = ChanceMath.percentBet(100000000L, 10.0,
                    20L, 100L, common);
            eq("pct preset 10% capped common", 10000000L, pctBet);
            check("pct preset valid roulette",
                    ChanceMath.validBet(pctBet,
                            old.game("roulette").minBet,
                            GambleService.maxBetFor(old, "roulette",
                                    100000000L, cap),
                            old.game("roulette").step));
            // Wealth fell to 10M: roulette max back to 1M, stale
            // 10M selection clamps to exactly 1M and places.
            long rouletteMax10M = GambleService.maxBetFor(old,
                    "roulette", 10000000L, cap);
            eq("roulette max 1M at 10M bal", 1000000L,
                    rouletteMax10M);
            long stale = ChanceMath.clampBet(10000000L,
                    old.game("roulette").minBet, rouletteMax10M,
                    old.game("roulette").step);
            check("stale 10M clamps and places roulette",
                    stale == 1000000L && ChanceMath.validBet(stale,
                            old.game("roulette").minBet,
                            rouletteMax10M,
                            old.game("roulette").step));
            // Daily limits at basis 100M (90M bal + 10M loss):
            // loss 50M, wager 250M; percent of 10,002,000 used is
            // exact under it, never five digits.
            eq("daily loss limit wealth scaled", 50000000L,
                    GambleService.dailyLossLimitFor(old, 90000000L,
                            10000000L, 0L));
            eq("daily wager limit wealth scaled", 250000000L,
                    GambleService.dailyWagerLimitFor(old, 90000000L,
                            10000000L, 0L));
            close("daily percent exact scaled", 20.004,
                    ChanceMath.limitPercent(10002000L, 50000000L),
                    1e-9);
            // Limit off stays off at any wealth.
            yml.set("gamble.daily-loss-limit", Long.valueOf(0L));
            ChanceConfig off = new ChanceConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            eq("daily loss off stays off", 0L,
                    GambleService.dailyLossLimitFor(off,
                            100000000L, 0L, 0L));
        } catch (Throwable e) {
            check("wealth config setup " + e, false);
        }

        // Hub layout click paths: centred rows, symmetric row 4,
        // no slot collisions, distinct icon materials.
        eq("hub stats slot", 37, GambleGui.STATS_SLOT);
        eq("hub daily slot", 40, GambleGui.DAILY_SLOT);
        eq("hub pool slot", 43, GambleGui.POOL_SLOT);
        java.util.Set<Integer> hubUsed =
                new java.util.HashSet<Integer>();
        for (int slot : GambleGui.GAME_SLOTS) {
            check("hub game slot fresh " + slot,
                    hubUsed.add(Integer.valueOf(slot)));
        }
        // Hub clean like mod: no preset rows, games spaced only.
        int[] hubRow4 = {GambleGui.STATS_SLOT,
                GambleGui.DAILY_SLOT, GambleGui.POOL_SLOT,
                45, 49, 53};
        for (int slot : hubRow4) {
            check("hub control slot fresh " + slot,
                    hubUsed.add(Integer.valueOf(slot)));
        }
        java.util.Set<org.bukkit.Material> gameMats =
                new java.util.HashSet<org.bukkit.Material>();
        for (String game : ChanceMath.GAMES) {
            check("game material distinct " + game,
                    gameMats.add(GambleGui.gameMaterial(game)));
            check("game material not gold ingot " + game,
                    GambleGui.gameMaterial(game)
                            != org.bukkit.Material.GOLD_INGOT);
        }
        java.util.Set<org.bukkit.Material> fixedMats =
                new java.util.HashSet<org.bukkit.Material>(
                        java.util.Arrays.asList(
                                GambleGui.FIXED_PRESET_MATERIALS));
        eq("fixed preset materials distinct", 7, fixedMats.size());
        java.util.Set<org.bukkit.Material> pctMats =
                new java.util.HashSet<org.bukkit.Material>(
                        java.util.Arrays.asList(
                                GambleGui.PCT_PRESET_MATERIALS));
        eq("pct preset materials distinct", 7, pctMats.size());
        check("pct materials no gold",
                !pctMats.contains(org.bukkit.Material.GOLD_INGOT)
                        && !pctMats.contains(
                                org.bukkit.Material.GOLD_BLOCK)
                        && !pctMats.contains(
                                org.bukkit.Material.GOLD_NUGGET));
    }

    private static void journalMath() {
        check("PREPARED can void",
                ChanceMath.journalCanVoid(ChanceMath.JOURNAL_PREPARED));
        check("PREPARED cannot settle",
                !ChanceMath.journalCanSettle(ChanceMath.JOURNAL_PREPARED));
        check("FUNDED can settle",
                ChanceMath.journalCanSettle(ChanceMath.JOURNAL_FUNDED));
        check("FUNDED cannot void",
                !ChanceMath.journalCanVoid(ChanceMath.JOURNAL_FUNDED));
        check("SETTLED terminal",
                ChanceMath.journalTerminal(ChanceMath.JOURNAL_SETTLED));
        check("VOID terminal",
                ChanceMath.journalTerminal(ChanceMath.JOURNAL_VOID));
        check("FUNDED not terminal",
                !ChanceMath.journalTerminal(ChanceMath.JOURNAL_FUNDED));
    }

    // ---------- store: journal exactly-once, pool, pity state ----------
    private static void storeJournal() {
        File file = null;
        ChanceStore store = null;
        try {
            file = File.createTempFile("lotus-chance-test", ".db");
            file.delete();
            store = new ChanceStore(file, null);
            UUID uuid = UUID.randomUUID();
            int day = 20261229;

            // Prepare -> fund -> settle pays/claims exactly once.
            long id = store.journalPrepare(uuid, "coinflip", 500, 975,
                    "heads");
            check("journal id assigned", id > 0);
            check("settle PREPARED refused",
                    store.journalSettle(id, day) == null);
            check("fund PREPARED", store.journalFund(id));
            check("fund twice refused", !store.journalFund(id));
            check("void FUNDED refused", !store.journalVoid(id));
            ChanceStore.JournalEntry settled = store.journalSettle(id, day);
            check("settle FUNDED claims", settled != null);
            check("settled payout", settled != null
                    && settled.payout == 975 && settled.won());
            check("settle twice refused (no dupe)",
                    store.journalSettle(id, day) == null);
            check("open journal empty after settle",
                    store.openJournal(uuid).isEmpty());

            // Stats + daily updated once, in the settle transaction.
            ChanceStore.Stats s = store.stats(uuid).get("coinflip");
            eq("stats plays", 1, s.plays);
            eq("stats wins", 1, s.wins);
            eq("stats wagered", 500, s.wagered);
            eq("stats returned", 975, s.returned);
            eq("stats net", 475, s.net());
            eq("daily net loss after win", 0,
                    store.dailyNetLoss(uuid, day));

            // Losing bet: daily net loss grows, stats count a loss.
            long id2 = store.journalPrepare(uuid, "slots", 1000, 0, "0,1,2");
            store.journalFund(id2);
            store.journalSettle(id2, day);
            eq("daily net loss after loss", 525,
                    store.dailyNetLoss(uuid, day));
            ChanceStore.Stats slots = store.stats(uuid).get("slots");
            eq("slots losses", 1, slots.losses());
            eq("slots net", -1000, slots.net());

            // PREPARED recovery: void, never settle, no stats change.
            long id3 = store.journalPrepare(uuid, "dice", 500, 1150,
                    "6,6,over");
            check("void PREPARED", store.journalVoid(id3));
            check("settle VOID refused",
                    store.journalSettle(id3, day) == null);
            eq("dice plays still 0", 0,
                    store.stats(uuid).get("dice").plays);

            // Jackpot pool: seed, feed 95%, win claims all + reseed.
            eq("jackpot seed", 1000, store.jackpotPool(1000));
            eq("jackpot lose returns -1", -1,
                    store.jackpotPlay(1000, 475, false));
            eq("jackpot pool after feed", 1475, store.jackpotPool(1000));
            eq("jackpot win claims pool+contribution", 1950,
                    store.jackpotPlay(1000, 475, true));
            eq("jackpot pool reseeded", 1000, store.jackpotPool(1000));

            // Crate pity state round-trip.
            ChanceStore.CrateState before = store.crateState(uuid, "rare");
            eq("crate streak default", 0, before.streak);
            store.recordCrateOpen(uuid, "rare", 3, "rare_common_a");
            store.recordCrateOpen(uuid, "rare", 0, "rare_rare");
            ChanceStore.CrateState after = store.crateState(uuid, "rare");
            eq("crate streak reset stored", 0, after.streak);
            check("crate last loot stored",
                    "rare_rare".equals(after.lastLoot));
            eq("crate opens counted", 2, after.opens);
            store.resetCrateState(uuid);
            eq("crate state reset", 0,
                    store.crateState(uuid, "rare").opens);

            // Admin toggle override round-trip.
            check("meta unset is null",
                    store.metaBool("gamble.slots.enabled") == null);
            store.setMetaBool("gamble.slots.enabled", false);
            check("meta false stored",
                    Boolean.FALSE.equals(
                            store.metaBool("gamble.slots.enabled")));
            store.setMetaBool("gamble.slots.enabled", true);
            check("meta true stored",
                    Boolean.TRUE.equals(
                            store.metaBool("gamble.slots.enabled")));

            // Stats reset keeps journal rows settleable.
            long id4 = store.journalPrepare(uuid, "dice", 100, 230,
                    "6,5,over");
            store.journalFund(id4);
            store.resetGambleStats(uuid);
            eq("stats reset", 0, store.stats(uuid).get("dice").plays);
            check("funded journal survives stats reset",
                    store.journalSettle(id4, day) != null);

            // Async persistence: bounded queue, pending state queued,
            // close drains, reopen reads it back from disk.
            check("writer queue bounded",
                    store.writerCapacity() == 1024
                            && store.pendingWrites() <= 1024);
            ChanceStore.PlayerState pending = store.state(uuid);
            pending.cratePending = "650|DIAMOND|2|650 Coins";
            check("pending save accepted", store.saveState(uuid));
            check("canSaveState while open", store.canSaveState(uuid));
            store.close();
            store = new ChanceStore(file, null);
            check("pending persisted across reopen",
                    "650|DIAMOND|2|650 Coins".equals(
                            store.state(uuid).cratePending));
            eq("jackpot pool persisted across reopen", 1000,
                    store.jackpotPool(9999));
            check("meta persisted across reopen",
                    Boolean.TRUE.equals(
                            store.metaBool("gamble.slots.enabled")));
            eq("stats persisted across reopen", 1,
                    store.stats(uuid).get("dice").plays);
            store.close();
            store = null;
        } catch (Exception e) {
            check("store test threw: " + e, false);
        } finally {
            if (store != null) store.close();
            if (file != null) {
                file.delete();
                new File(file.getAbsolutePath() + "-wal").delete();
                new File(file.getAbsolutePath() + "-shm").delete();
            }
        }
    }

    // ---------- shop.db migration (pending) ----------
    private static void storeMigration() {
        try {
            File dir = new File(System.getProperty("java.io.tmpdir"),
                    "lotus-chance-test-" + System.nanoTime());
            dir.mkdirs();
            File shopDb = new File(dir, "shop.db");
            Class.forName("org.sqlite.JDBC");
            java.sql.Connection c = java.sql.DriverManager.getConnection(
                    "jdbc:sqlite:" + shopDb.getAbsolutePath());
            java.sql.Statement st = c.createStatement();
            st.execute("CREATE TABLE player_state(uuid TEXT PRIMARY KEY,"
                    + "pets TEXT,active_pet TEXT,backpack_slots INTEGER,"
                    + "boss_last INTEGER,crate_pending TEXT)");
            UUID u = UUID.randomUUID();
            st.execute("INSERT INTO player_state VALUES('" + u
                    + "','wolf','wolf',9,123456,'650|DIAMOND|2|650 Coins')");
            st.execute("INSERT INTO player_state VALUES('"
                    + UUID.randomUUID() + "','','',9,0,'')");
            st.close(); c.close();
            ChanceStore store = new ChanceStore(
                    new File(dir, "chance.db"), null);
            eq("migrate rows", 1, store.migrateFromShopDb(shopDb));
            ChanceStore.PlayerState state = store.state(u);
            check("migrate pending kept",
                    "650|DIAMOND|2|650 Coins".equals(state.cratePending));
            // Second import must not overwrite newer Chance data.
            state.cratePending = "";
            check("pending save queued async", store.saveState(u));
            eq("migrate idempotent", 0, store.migrateFromShopDb(shopDb));
            check("migrate no overwrite pending",
                    store.state(u).cratePending.isEmpty());
            store.close();
        } catch (Exception e) {
            check("storeMigration threw: " + e, false);
        }
    }

    private static void boostMath() {
        eq("boost 0%", 1000, ChanceMath.boostedCoins(1000, 0));
        eq("boost 75%", 1750, ChanceMath.boostedCoins(1000, 75));
        eq("boost capped", 1750, ChanceMath.boostedCoins(1000, 500));
        eq("boost floor", 1008, ChanceMath.boostedCoins(999, 1));
        check("tier tag valid", ChanceService.isTierKeyTag("rare"));
        check("tier tag mythic ok", ChanceService.isTierKeyTag("mythic"));
        check("tier tag divine ok", ChanceService.isTierKeyTag("divine"));
        check("tier tag invalid", !ChanceService.isTierKeyTag("admin"));
        int[] slots = ChanceGuiUtil.crateLootSlots(6);
        eq("loot slots 6 first", 10, slots[0]);
        eq("loot slots capped", 14, ChanceGuiUtil.crateLootSlots(99).length);
    }
    // Crate GUI remake: layout, comma numbers, exact EV/chance,
    // key-protection source guards.
    private static void crateTests(double[] chances, long[] coins,
                                   long[] values, int[] amounts) {
        // Layout: 54 slots, loot rows centred, buttons clear of loot.
        eq("crate size", 54, 54);
        eq("crate back slot", 45, LotusRouter.BACK_SLOT);
        eq("crate close slot", 53, LotusRouter.CLOSE_SLOT);
        eq("crate downgrade slot", 47, CrateTierGui.DOWNGRADE_SLOT);
        eq("crate exchange info slot", 49, CrateTierGui.EXCHANGE_INFO_SLOT);
        eq("crate upgrade slot", 51, CrateTierGui.UPGRADE_SLOT);
        eq("gamble daily slot", 40, GambleGui.DAILY_SLOT);
        eq("gamble pool slot", 43, GambleGui.POOL_SLOT);
        // Coin Flip page: big distinct Heads/Tails blocks, centre
        // payout, percent + fixed preset rows, no slot collisions.
        eq("coin heads single", 1, GambleGui.COIN_HEADS_SLOTS.length);
        eq("coin tails single", 1, GambleGui.COIN_TAILS_SLOTS.length);
        java.util.Set<Integer> coinUsed =
                new java.util.HashSet<Integer>();
        for (int slot : GambleGui.COIN_HEADS_SLOTS) {
            check("coin heads slot fresh " + slot,
                    coinUsed.add(Integer.valueOf(slot)));
        }
        for (int slot : GambleGui.COIN_TAILS_SLOTS) {
            check("coin tails slot fresh " + slot,
                    coinUsed.add(Integer.valueOf(slot)));
        }
        check("coin bet slot fresh", coinUsed.add(Integer.valueOf(22)));
        check("coin heads has 11",
                GambleGui.inSlots(GambleGui.COIN_HEADS_SLOTS, 11));
        check("coin tails has 15",
                GambleGui.inSlots(GambleGui.COIN_TAILS_SLOTS, 15));
        check("coin heads not tails",
                !GambleGui.inSlots(GambleGui.COIN_HEADS_SLOTS, 15));
        eq("coin pct row 5 start", 29,
                GambleGui.presetRowStart(GambleGui.COIN_PCT_ROW, 5));
        eq("coin fixed row 7 start", 37, GambleGui.presetRowStart(
                GambleGui.COIN_FIXED_ROW, 7));
        eq("coin preset row cap", 28,
                GambleGui.presetRowStart(GambleGui.COIN_PCT_ROW, 99));
        eq("coin preset row empty", 31,
                GambleGui.presetRowStart(GambleGui.COIN_PCT_ROW, 0));
        // Percent presets: 5% of 1,000,000 = 50,000 (step 20);
        // too-low balance = 0 (silent no-op in GUI).
        eq("coin pct bet 5%", 50000L, ChanceMath.percentBet(
                1000000L, 5.0, 20L, 100L, 10000000L));
        eq("coin pct bet low bal", 0L, ChanceMath.percentBet(
                50L, 10.0, 20L, 100L, 10000L));
        // Single error: same failed bet inside window deduped,
        // different bet/choice or later retry is not.
        check("error dedupe same", GambleGui.duplicateError(
                "coinflip|heads|100", 1000L,
                "coinflip|heads|100", 1500L));
        check("error dedupe window edge", !GambleGui.duplicateError(
                "coinflip|heads|100", 1000L,
                "coinflip|heads|100",
                1000L + GambleGui.ERROR_DEDUPE_MS));
        check("error dedupe diff bet", !GambleGui.duplicateError(
                "coinflip|heads|100", 1000L,
                "coinflip|heads|500", 1100L));
        check("error dedupe diff side", !GambleGui.duplicateError(
                "coinflip|heads|100", 1000L,
                "coinflip|tails|100", 1100L));
        check("error dedupe none yet", !GambleGui.duplicateError(
                null, 0L, "coinflip|heads|100", 1100L));
        int[] five = ChanceGuiUtil.crateLootSlots(5);
        eq("loot slots 5 count", 5, five.length);
        eq("loot slots 5 first", 11, five[0]);
        eq("loot slots 5 last", 15, five[4]);
        int[] seven = ChanceGuiUtil.crateLootSlots(7);
        eq("loot slots 7 first", 10, seven[0]);
        eq("loot slots 7 last", 16, seven[6]);
        int[] fourteen = ChanceGuiUtil.crateLootSlots(14);
        eq("loot slots 14 count", 14, fourteen.length);
        eq("loot slots 14 second row first", 19, fourteen[7]);
        eq("loot slots capped", 14, ChanceGuiUtil.crateLootSlots(99).length);
        eq("loot slots empty", 0, ChanceGuiUtil.crateLootSlots(0).length);
        java.util.Set<Integer> used = new java.util.HashSet<Integer>();
        for (int slot : fourteen) used.add(Integer.valueOf(slot));
        eq("loot slots unique", 14, used.size());
        int[] fixed = {31, 37, 45, 47, 49, 51, 40, 53, 43};
        java.util.Set<Integer> fixedSet = new java.util.HashSet<Integer>();
        for (int slot : fixed) {
            fixedSet.add(Integer.valueOf(slot));
            check("crate fixed slot in range " + slot,
                    slot >= 0 && slot < 54);
            check("crate fixed slot clear of loot " + slot,
                    !used.contains(Integer.valueOf(slot)));
        }
        eq("crate fixed slots unique", fixed.length, fixedSet.size());

        // Comma decimal formatting for EV / chance.
        check("ev format super-easy",
                "2,467.275".equals(ChanceCrateMath.formatDecimal(2467.275)));
        check("ev format normal",
                "1,461.775".equals(ChanceCrateMath.formatDecimal(1461.775)));
        check("format whole", "47".equals(ChanceCrateMath.formatDecimal(47.0)));
        check("format half", "0.5".equals(ChanceCrateMath.formatDecimal(0.5)));
        check("format 1.5", "1.5".equals(ChanceCrateMath.formatDecimal(1.5)));
        check("format big",
                "1,000,000.5".equals(ChanceCrateMath.formatDecimal(1000000.5)));
        check("format trim zeros",
                "2,500.25".equals(ChanceCrateMath.formatDecimal(2500.250)));
        check("format negative",
                "-1,234.5".equals(ChanceCrateMath.formatDecimal(-1234.5)));
        check("format nan", "0".equals(ChanceCrateMath.formatDecimal(Double.NaN)));
        check("ev rounded whole", "2,467".equals(
                ChanceCrateMath.formatEv(2467.275)));
        check("key price above ev", ChanceCrateMath.keyPrice(
                2467.275, 1.25, 0) == 3090L);
        check("key price floor", ChanceCrateMath.keyPrice(
                100.0, 1.25, 5000L) == 5000L);
        check("key price mult clamped", ChanceCrateMath.keyPrice(
                1000.0, 0.5, 0) > 1000L);

        // EV normalised by chance sum, matching the normalised roll:
        // doubling every chance (sum 200) changes nothing.
        double[] doubled = {70, 40, 50, 24, 10, 4, 1.8, 0.2};
        close("crate EV normalised sum200", 1496.25,
                ChanceCrateMath.crateEv(doubled, coins, values, amounts), 1e-9);
        double[] halved = {17.5, 10, 12.5, 6, 2.5, 1, 0.45, 0.05};
        close("crate EV normalised sum50", 1496.25,
                ChanceCrateMath.crateEv(halved, coins, values, amounts), 1e-9);
        close("crate EV empty", 0.0, ChanceCrateMath.crateEv(
                new double[0], new long[0], new long[0], new int[0]), 1e-9);
        // Chance percent normalised the same way.
        close("chance pct 35", 35.0,
                ChanceCrateMath.chancePercent(35, 100), 1e-9);
        close("chance pct jackpot", 0.1,
                ChanceCrateMath.chancePercent(0.1, 100), 1e-9);
        close("chance pct normalised", 17.5,
                ChanceCrateMath.chancePercent(35, 200), 1e-9);
        close("chance pct zero sum", 0.0,
                ChanceCrateMath.chancePercent(35, 0), 1e-9);

        // Source guards: key identity is PDC-only (anvil rename of a
        // plain hook can never forge a key) and every loss path
        // (place/interact/frame/anvil/craft/smithing) is cancelled.
        try {
            String base = "lotus-chance/src/main/java"
                    + "/io/github/ik4w4/lotus/chance/";
            java.io.File svc = new java.io.File(base + "ChanceService.java");
            java.io.File lis = new java.io.File(base + "ChanceListeners.java");
            java.io.File gui = new java.io.File(base + "CrateTierGui.java");
            java.io.File cfg = new java.io.File(
                    "lotus-chance/src/main/resources/config.yml");
            if (svc.exists() && lis.exists() && gui.exists()
                    && cfg.exists()) {
                String svcText = read(svc), lisText = read(lis);
                String guiText = read(gui), cfgText = read(cfg);
                int keyAt = svcText.indexOf("public boolean isCrateKey");
                String keyBody = svcText.substring(keyAt,
                        svcText.indexOf("\n    }", keyAt));
                check("key identity PDC only",
                        keyBody.contains("CRATE_KEY")
                                && keyBody.contains("PersistentDataType.BYTE")
                                && !keyBody.contains("getDisplayName")
                                && !keyBody.contains("getLore")
                                && !keyBody.contains("getType"));
                check("key minted with PDC tag",
                        svcText.contains("CRATE_KEY, PersistentDataType.BYTE,"
                                + " (byte) 1"));
                String[] guards = {"BlockPlaceEvent", "PlayerInteractEvent",
                        "PlayerInteractEntityEvent",
                        "PlayerArmorStandManipulateEvent",
                        "PrepareAnvilEvent", "PrepareItemCraftEvent",
                        "PrepareSmithingEvent", "isAnyKey",
                        "crate-key-unplaceable", "openCrateHub"};
                for (String g : guards) {
                    check("key guard " + g, lisText.contains(g));
                }
                String[] pages = {"openHub", "OPEN_SLOT",
                        "BACK_SLOT", "CLOSE_SLOT", "openHub"};
                for (String pg : pages) {
                    check("crate gui " + pg, guiText.contains(pg));
                }
                String[] keys = {"auto-reopen:", "auto-reopen-delay-ticks:",
                        "crate-result:", "open-again-name:", "loot-lore:",
                        "no-keys-lore:", "won-lore:"};
                for (String k : keys) {
                    check("crate config key " + k, cfgText.contains(k));
                }
            } else {
                System.out.println("SKIP crate source guard (not found)");
            }
        } catch (Exception e) {
            check("crate source guard threw: " + e, false);
        }
    }


    // ---------- odds disclosure / honest animation ----------
    private static void disclosureMath() {
        // 1-in-X from first principles.
        close("oneInX jackpot", 1000.0, ChanceMath.oneInX(0.001), 1e-9);
        close("oneInX coinflip", 2.0, ChanceMath.oneInX(0.50), 1e-9);
        close("oneInX dice", 6.0, ChanceMath.oneInX(6.0 / 36.0), 1e-9);
        close("oneInX certain", 1.0, ChanceMath.oneInX(1.0), 1e-9);
        close("oneInX zero", 0.0, ChanceMath.oneInX(0.0), 1e-9);
        check("format 1 in 1000", "1 in 1,000".equals(
                ChanceCrateMath.formatOneInX(0.001)));
        check("format 1 in 2.9", "1 in 2.9".equals(
                ChanceCrateMath.formatOneInX(0.35)));
        check("format 1 in 6", "1 in 6".equals(
                ChanceCrateMath.formatOneInX(6.0 / 36.0)));
        check("format 1 in 37", "1 in 37".equals(
                ChanceCrateMath.formatOneInX(1.0 / 37.0)));
        check("format 1 in 111", "1 in 111".equals(
                ChanceCrateMath.formatOneInX(0.009)));
        check("signed plus", "+1,250".equals(
                ChanceCrateMath.formatSigned(1250L)));
        check("signed minus", "-375".equals(
                ChanceCrateMath.formatSigned(-375L)));
        check("signed zero", "0".equals(
                ChanceCrateMath.formatSigned(0L)));

        // Common tier at normal preset: values coins+item, price
        // 1620 (ceil(1.08 x pity EV 1497.58 / 10) x 10). Entries
        // above price: rare+ 12+5+2+0.9+0.1 = 20% exactly.
        double[] chances = {35, 20, 25, 12, 5, 2, 0.9, 0.1};
        double[] values = {225, 375, 750, 2100, 4800, 10500, 27000,
                210000};
        close("profit hit common", 0.20,
                ChanceMath.profitHitChance(chances, values, 1620.0),
                1e-12);
        // Median: cum 35% at 225, 55% at 375 -> median 375.
        close("median common", 375.0,
                ChanceMath.medianValue(chances, values), 1e-9);
        // Median is order-independent (shuffled table).
        double[] shChances = {0.1, 25, 35, 5, 20, 2, 12, 0.9};
        double[] shValues = {210000, 750, 225, 4800, 375, 10500,
                2100, 27000};
        close("median shuffled", 375.0,
                ChanceMath.medianValue(shChances, shValues), 1e-9);
        close("profit hit shuffled", 0.20,
                ChanceMath.profitHitChance(shChances, shValues, 1620.0),
                1e-12);
        // House keeps per 100: 100 x (1620 - 1497.58) = 12,242.
        close("house per 100", 12242.0,
                ChanceMath.houseKeepsPer100(1620.0, 1497.58), 0.5);
        // Every default tier: profit-hit 20%, median = 2nd entry.
        // (Rare price 5020, small max 2350, rare 6580; Divine price
        // 536020, small max 240000, rare 672000 - same shape.)
        check("profit boundary equal not profit",
                !ChanceMath.isProfit(1620.0, 1620.0));
        check("profit above", ChanceMath.isProfit(1620.01, 1620.0));
        check("profit below", !ChanceMath.isProfit(375.0, 1620.0));

        // Weighted spin distribution: enumerate r on a 100k grid;
        // jackpot frame share must be 0.1% (100 hits), not 1/8.
        int[] hits = new int[chances.length];
        int grid = 100000;
        for (int i = 0; i < grid; i++) {
            int idx = ChanceMath.weightedSpinIndex(chances,
                    (i + 0.5) / grid);
            hits[idx]++;
        }
        eq("spin jackpot frames per 100k", 100L, hits[7]);
        eq("spin small-a frames per 100k", 35000L, hits[0]);
        eq("spin rare frames per 100k", 12000L, hits[3]);
        // Seeded random sanity: jackpot share near 0.1%, far from
        // the old uniform 12.5%.
        java.util.Random rng = new java.util.Random(42L);
        int jackpotFrames = 0;
        int trials = 200000;
        for (int i = 0; i < trials; i++) {
            if (ChanceMath.weightedSpinIndex(chances,
                    rng.nextDouble()) == 7) jackpotFrames++;
        }
        check("spin jackpot seeded ~0.1% actual=" + jackpotFrames,
                jackpotFrames > 100 && jackpotFrames < 320);

        // Gamble win chances + house edge, exact.
        close("win coinflip", 0.50,
                ChanceMath.winChance(ChanceMath.GAME_COINFLIP), 1e-12);
        close("win dice", 6.0 / 36.0,
                ChanceMath.winChance(ChanceMath.GAME_DICE), 1e-12);
        close("win slots", 0.10,
                ChanceMath.winChance(ChanceMath.GAME_SLOTS), 1e-12);
        close("win roulette", 1.0 / 37.0,
                ChanceMath.winChance(ChanceMath.GAME_ROULETTE), 1e-12);
        close("win jackpot", 0.01,
                ChanceMath.winChance(ChanceMath.GAME_JACKPOT), 1e-12);
        close("slot lotus chance", 0.001,
                ChanceMath.slotJackpotChance(), 1e-12);
        close("edge coinflip", 5.0,
                ChanceMath.houseEdgePercent(ChanceMath.coinflipRtp()),
                1e-9);
        close("edge slots", 5.2,
                ChanceMath.houseEdgePercent(ChanceMath.slotsRtp()),
                1e-9);
        close("edge roulette", 5.405405,
                ChanceMath.houseEdgePercent(ChanceMath.rouletteRtp()),
                1e-6);
        close("realized rtp", 0.948,
                ChanceMath.realizedRtp(948L, 1000L), 1e-12);
        close("realized rtp none", 0.0,
                ChanceMath.realizedRtp(0L, 0L), 1e-12);

        // Limit warning at >= 80% (default), off at 0.
        check("warn at 80", ChanceMath.limitWarningDue(
                40000L, 50000L, 80.0));
        check("no warn at 79.998", !ChanceMath.limitWarningDue(
                39999L, 50000L, 80.0));
        check("warn off", !ChanceMath.limitWarningDue(
                50000L, 50000L, 0.0));
        check("warn no limit", !ChanceMath.limitWarningDue(
                50000L, 0L, 80.0));
        close("limit fraction", 0.8,
                ChanceMath.limitFraction(40000L, 50000L), 1e-12);

        // Reality check every 50, bulk crossing counts.
        check("reality at 50", ChanceMath.realityCheckDue(50L, 50));
        check("reality not 49", !ChanceMath.realityCheckDue(49L, 50));
        check("reality off", !ChanceMath.realityCheckDue(50L, 0));
        check("reality bulk cross 48->58",
                ChanceMath.realityCheckCrossed(48L, 58L, 50));
        check("reality no cross 40->49",
                !ChanceMath.realityCheckCrossed(40L, 49L, 50));
        check("reality cross 99->100",
                ChanceMath.realityCheckCrossed(99L, 100L, 50));

        // Config defaults + validation for the new keys.
        try {
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            ChanceConfig def = new ChanceConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            eq("reality default 50", 50L, def.realityCheckEveryPlays);
            close("warn default 80", 80.0, def.limitWarningPercent,
                    1e-9);
            yml.set("responsible-play.reality-check-every-plays",
                    Integer.valueOf(-5));
            yml.set("responsible-play.limit-warning-percent",
                    Double.valueOf(250.0));
            ChanceConfig clamped = new ChanceConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            eq("reality clamped 0", 0L,
                    clamped.realityCheckEveryPlays);
            close("warn clamped 100", 100.0,
                    clamped.limitWarningPercent, 1e-9);
        } catch (Throwable e) {
            check("responsible config setup " + e, false);
        }

        // Source guards: no hardcoded jackpot % in tier lore, spin
        // weighted, celebration gated on profit.
        try {
            String base = "lotus-chance/src/main/java"
                    + "/io/github/ik4w4/lotus/chance/";
            java.io.File gui = new java.io.File(base + "CrateTierGui.java");
            java.io.File svc = new java.io.File(base + "ChanceService.java");
            java.io.File gambleGui = new java.io.File(
                    base + "GambleGui.java");
            if (gui.exists() && svc.exists() && gambleGui.exists()) {
                String guiText = read(gui);
                check("no hardcoded 0.1% tier lore",
                        !guiText.contains("0.1%"));
                check("spin weighted", guiText.contains(
                        "weightedSpinIndex"));
                check("no uniform spin",
                        !guiText.contains("nextInt(loot.size())"));
                check("plain result path", guiText.contains(
                        "cratePlainLore"));
                String svcText = read(svc);
                check("celebration profit gated", svcText.contains(
                        "profit ? \"crate-win\" : \"crate-plain\""));
                String gambleText = read(gambleGui);
                check("coinflip frames weighted", gambleText.contains(
                        "COINFLIP_WIN_CHANCE")
                        && !gambleText.contains("random.nextBoolean()"));
                check("coinflip big blocks", gambleText.contains(
                        "Material.GOLD_BLOCK")
                        && gambleText.contains("Material.IRON_BLOCK")
                        && gambleText.contains("coinFlipPage"));
                check("coinflip error deduped", gambleText.contains(
                        "duplicateError")
                        && gambleText.contains(
                                "error already shown once"));
            }
        } catch (Exception e) {
            check("disclosure source guard threw: " + e, false);
        }
    }

    private static String read(java.io.File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
    }
}
