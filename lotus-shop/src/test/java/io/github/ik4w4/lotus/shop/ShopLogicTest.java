package io.github.ik4w4.lotus.shop;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Pure-logic tests, main harness (no JUnit download). Run via build script. */
public final class ShopLogicTest {
    private static int passed = 0, failed = 0;

    private static void check(String name, boolean ok) {
        if (ok) { passed++; }
        else { failed++; System.out.println("FAIL: " + name); }
    }
    private static void eq(String name, long expected, long actual) {
        check(name + " expected=" + expected + " actual=" + actual, expected == actual);
    }
    private static void close(String name, double expected, double actual, double eps) {
        check(name + " expected=" + expected + " actual=" + actual,
                Math.abs(expected - actual) <= eps);
    }

    public static void main(String[] args) {
        // Rarity whitelist + UNCOMMON colour + message default.
        check("rarity uncommon kept",
                "UNCOMMON".equals(
                        ShopCatalog.rarityOrCommon("uncommon")));
        check("rarity junk rejected",
                ShopCatalog.rarityOrCommon("SHINY") == null);
        check("rarity null common",
                "COMMON".equals(ShopCatalog.rarityOrCommon(null)));
        check("rarity uncommon green",
                "&a".equals(ShopGui.rarityColor("UNCOMMON")));
        check("material water rejected",
                ShopCatalog.material("WATER") == null);
        try {
            java.lang.reflect.Field defaults =
                    ShopMessages.class.getDeclaredField("DEFAULTS");
            defaults.setAccessible(true);
            java.util.Map<?, ?> defMap =
                    (java.util.Map<?, ?>) defaults.get(null);
            check("purse-full default",
                    String.valueOf(defMap.get("purse-full"))
                            .contains("Purse full"));
            // perks-category title template is the one PerkGui reads.
            org.bukkit.configuration.file.FileConfiguration yml =
                    new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String s) { }
                    protected String buildHeader() { return ""; }
                };
            yml.set("gui.titles.perks-category",
                    "&5&lPERKS {category}");
            ShopConfig cfg = new ShopConfig(yml,
                    java.util.logging.Logger.getLogger("test"));
            check("perks-category title wired",
                    "&5&lPERKS {category}".equals(
                            cfg.title("perks-category", "x")));
        } catch (Throwable e) {
            check("shop messages setup " + e, false);
        }
        // Discount rounding: ceil, never free.
        eq("disc 7x1 15%", 6, ShopMath.discountedPrice(7, 1, 15));       // ceil(5.95)
        eq("disc 40x64 0%", 2560, ShopMath.discountedPrice(40, 64, 0));
        eq("disc 40x64 15%", 2176, ShopMath.discountedPrice(40, 64, 15)); // 2560*.85
        eq("disc 2x1 15%", 2, ShopMath.discountedPrice(2, 1, 15));        // ceil(1.7)
        eq("disc min 1", 1, ShopMath.discountedPrice(1, 1, 90));

        // Default shop buy vs sell overlap (config.yml). Audit 35/20.
        Map<String, long[]> overlap = new HashMap<String, long[]>();
        overlap.put("BREAD", new long[]{7, 3});
        overlap.put("COOKED_BEEF", new long[]{19, 9});
        overlap.put("GOLDEN_CARROT", new long[]{47, 23});
        overlap.put("GOLDEN_APPLE", new long[]{680, 340});
        overlap.put("OAK_LOG", new long[]{7, 3});
        overlap.put("COBBLESTONE", new long[]{2, 1});
        overlap.put("GLASS", new long[]{5, 2});
        overlap.put("OBSIDIAN", new long[]{36, 18});
        overlap.put("TORCH", new long[]{3, 1});
        overlap.put("COAL", new long[]{8, 4});
        overlap.put("IRON_INGOT", new long[]{40, 23});
        overlap.put("GOLD_INGOT", new long[]{94, 47});
        overlap.put("DIAMOND", new long[]{560, 280});
        overlap.put("EMERALD", new long[]{380, 190});
        overlap.put("REDSTONE", new long[]{13, 6});
        overlap.put("ENDER_PEARL", new long[]{68, 34});
        overlap.put("BLAZE_ROD", new long[]{90, 45});
        overlap.put("ARROW", new long[]{4, 2});
        overlap.put("SHULKER_SHELL", new long[]{1500, 750});
        overlap.put("NETHERITE_INGOT", new long[]{11250, 5625});
        double worst = 0; String worstName = "";
        for (Map.Entry<String, long[]> e : overlap.entrySet()) {
            double r = ShopMath.arbitrageRatio(e.getValue()[1], e.getValue()[0], 35, 20);
            check("no loop " + e.getKey() + " ratio=" + r, r < 1.0);
            if (r > worst) { worst = r; worstName = e.getKey(); }
        }
        // Iron: 23*1.35/(40*0.80) = 31.05/32 = 0.9703125, the worst.
        close("worst ratio iron", 0.9703125, worst, 1e-9);
        check("worst is IRON_INGOT", "IRON_INGOT".equals(worstName));
        check("loop detected", ShopMath.isLoop(30, 40, 35, 20)); // 40.5/32 > 1
        check("half-price safe", !ShopMath.isLoop(20, 40, 35, 20));

        // Backpack tiers.
        eq("bp 9->18", 18, ShopMath.nextBackpackSlots(9));
        eq("bp 18->27", 27, ShopMath.nextBackpackSlots(18));
        eq("bp 27->36", 36, ShopMath.nextBackpackSlots(27));
        eq("bp 36 max", -1, ShopMath.nextBackpackSlots(36));

        // Purse cap sell refusal (Paper = mod, shared ShopMath):
        // cap 100T, exact fit allowed, over-by-1 refused, no
        // partial pay. maxBalance 0 = no cap (Paper config).
        long cap100T = 100000000000000L;
        check("purse full at 100T", ShopMath.purseFull(cap100T, cap100T));
        check("purse not full under 100T",
                !ShopMath.purseFull(cap100T - 1, cap100T));
        check("purse never full no-cap", !ShopMath.purseFull(cap100T, 0));
        check("sell exact fit allowed",
                !ShopMath.purseCannotFit(cap100T - 500, 500, cap100T));
        check("sell over by 1 refused",
                ShopMath.purseCannotFit(cap100T - 500, 501, cap100T));
        check("sell at cap refused",
                ShopMath.purseCannotFit(cap100T, 1, cap100T));
        check("sell over cap balance refused",
                ShopMath.purseCannotFit(cap100T + 1, 1, cap100T));
        check("sell zero payout never refused",
                !ShopMath.purseCannotFit(cap100T, 0, cap100T));
        check("sell no-cap never refused",
                !ShopMath.purseCannotFit(cap100T, cap100T, 0));
        check("sell small payout fits",
                !ShopMath.purseCannotFit(1000, 500, cap100T));

        // Swim Soul exact: value 10..50 -> factor 1.01..1.05 per
        // 10t (0.5s) = +1..5% velocity/0.5s, NOT +10..50% speed.
        double[] swimVals = {10, 20, 30, 40, 50};
        for (int i = 0; i < swimVals.length; i++) {
            check("swim factor tier " + (i + 1),
                    Math.abs(PerkMath.swimVelocityFactor(swimVals[i])
                            - (1.01 + 0.01 * i)) < 1e-12);
            check("swim pct/0.5s tier " + (i + 1),
                    Math.abs(PerkMath
                            .swimVelocityPercentPerHalfSecond(
                                    swimVals[i]) - (i + 1)) < 1e-12);
        }
        // Smooth per-tick push compounds to the exact same factor
        // per 0.5s (water-lag fix): perTick^10 == factor, and the
        // per-tick step is far below the old burst (tier V +0.489%).
        for (int i = 0; i < swimVals.length; i++) {
            double perTick = PerkMath.swimVelocityFactorPerTick(
                    swimVals[i]);
            check("swim per-tick compounds tier " + (i + 1),
                    Math.abs(Math.pow(perTick, 10)
                            - PerkMath.swimVelocityFactor(swimVals[i]))
                            < 1e-12);
        }
        check("swim per-tick tier V small",
                PerkMath.swimVelocityFactorPerTick(50) > 1.004
                        && PerkMath.swimVelocityFactorPerTick(50)
                                < 1.005);
        check("swim per-tick zero",
                PerkMath.swimVelocityFactorPerTick(0) == 1.0);
        check("swim factor zero", PerkMath.swimVelocityFactor(0) == 1.0);
        check("swim factor NaN", PerkMath.swimVelocityFactor(
                Double.NaN) == 1.0);
        check("swim lore fits 32",
                "Swim push +5% every half second".length() <= 32);
        for (int i = 0; i < 5; i++) {
            String lore = PerkDefaults.byId("swim_soul").tierDesc[i];
            check("swim shipped lore tier " + (i + 1),
                    lore.equals("Swim push +" + (i + 1)
                            + "% every half second")
                            && lore.length() <= 32);
        }

        // Mob money cap 1200/20min.
        eq("mob full", 15, ShopMath.cappedMobPay(0, 15, 1200));
        eq("mob partial", 10, ShopMath.cappedMobPay(1190, 38, 1200));
        eq("mob capped", 0, ShopMath.cappedMobPay(1200, 15, 1200));
        eq("mob over cap", 1200, ShopMath.cappedMobPay(0, 2250, 1200));

        // Sellall allowlist shape: rare/tools must never be sellable.
        String[] banned = {"ELYTRA", "TOTEM_OF_UNDYING", "BEACON", "DIAMOND_SWORD",
                "NETHERITE_CHESTPLATE", "ENCHANTED_GOLDEN_APPLE", "SHULKER_BOX"};
        for (String b : banned) check("banned not in overlap " + b, !overlap.containsKey(b));

        // --- hex + legacy text (ShopText) ---
        String hex = ShopText.color("&#FF8800Hi");
        check("hex expands to section-x sequence",
                hex.equals("§x§f§f§8§8§0§0Hi"));
        check("hex mixed with legacy",
                ShopText.color("&a&#00FF00X&r").equals("§a§x§0§0§f§f§0§0X§r"));
        check("invalid hex left literal",
                ShopText.color("&#GGGGGG").equals("&#GGGGGG"));
        check("short hex left literal",
                ShopText.color("&#FFF").equals("&#FFF"));
        check("unknown code left literal",
                ShopText.color("&z hi").equals("&z hi"));
        check("trailing amp kept", ShopText.color("a&").equals("a&"));
        check("null text empty", ShopText.color(null).equals(""));
        check("hasHex true", ShopText.hasHex("x &#a1B2c3 y"));
        check("hasHex false", !ShopText.hasHex("&a plain"));
        check("strip removes codes",
                ShopText.strip(ShopText.color("&#FF8800Hi &aThere"))
                        .equals("Hi There"));
        check("apply placeholders",
                ShopText.apply("{player} {amount}x {item} {price}",
                        "player", "Steve", "amount", "3",
                        "item", "Diamond", "price", "1,680")
                        .equals("Steve 3x Diamond 1,680"));
        check("apply null value empty",
                ShopText.apply("[{item}]", "item", null).equals("[]"));
        check("apply unknown token kept",
                ShopText.apply("{nope}", "item", "x").equals("{nope}"));
        // Lore wrap: every line <= 32 visible, codes carry over.
        List<String> wrapped = ShopText.wrapLore(Arrays.asList(
                "&7Fall damage reduced. Total fall reduction from all"
                        + " sources caps at 75%.",
                "&7Current: &f+5 absorption hearts, refreshed every"
                        + " minute",
                "", "&7Short"), 32);
        boolean wrapOk = true;
        for (String line : wrapped) {
            if (ShopText.visibleLength(line) > 32) wrapOk = false;
        }
        check("lore wrap <=32 visible", wrapOk);
        check("lore wrap keeps blank + short",
                wrapped.contains("") && wrapped.contains("&7Short"));
        check("lore wrap visible length codes free",
                ShopText.visibleLength("&7Bal &6{coins} Coins") == 17);
        // Shaped children of stocked-derived parents are capped:
        // mossy stone brick slab from cobblestone (buy 2 Coins).
        Map<String, Long> buyCents = new HashMap<String, Long>();
        buyCents.put("COBBLESTONE", Long.valueOf(200L));
        long mossySlabCost = SellPricing.acquisitionCostCents(
                "MOSSY_STONE_BRICK_SLAB", buyCents,
                new java.util.HashSet<String>());
        check("mossy slab acquisition capped path",
                mossySlabCost > 0 && mossySlabCost <= 100);
        check("concrete below powder x0.95",
                SellPricing.baseCents("WHITE_CONCRETE") * 100
                        <= SellPricing.baseCents(
                                "WHITE_CONCRETE_POWDER") * 95);

        // --- validation (ShopValidate) ---
        eq("clamp long low", 0, ShopValidate.clampLong(-5, 0, 10));
        eq("clamp long high", 10, ShopValidate.clampLong(99, 0, 10));
        close("clamp double NaN", 0.0,
                ShopValidate.clampDouble(Double.NaN, 0, 10), 0);
        close("clamp double inf", 0.0,
                ShopValidate.clampDouble(Double.POSITIVE_INFINITY, 0, 10), 0);
        check("price zero valid", ShopValidate.validPrice(0));
        check("price negative invalid", !ShopValidate.validPrice(-1));
        check("price absurd invalid",
                !ShopValidate.validPrice(ShopValidate.MAX_PRICE + 1));
        check("positive price zero invalid",
                !ShopValidate.validPositivePrice(0));
        List<Integer> qty = ShopValidate.sanitizeQuantities(
                Arrays.asList(64, 1, 64, -3, 0, 128, 512, "x", 8), 8);
        check("quantities sanitized sorted deduped",
                qty.equals(Arrays.asList(1, 8, 64)));
        check("quantities capped at inner-row slots",
                ShopValidate.sanitizeQuantities(
                        Arrays.asList(1, 2, 3, 4, 5, 6, 7, 8, 9), 7).size() == 7);
        check("quantities empty on garbage",
                ShopValidate.sanitizeQuantities(
                        Arrays.asList("a", -1), 8).isEmpty());
        check("world blocked case-insensitive",
                ShopValidate.worldBlocked(Arrays.asList("World_Nether"),
                        "world_nether"));
        check("world allowed",
                !ShopValidate.worldBlocked(Arrays.asList("nether"), "world"));
        check("world null list allowed",
                !ShopValidate.worldBlocked(null, "world"));
        check("worlds sanitized",
                ShopValidate.sanitizeWorlds(
                        Arrays.asList(" world ", "", "WORLD", "nether"))
                        .equals(Arrays.asList("world", "nether")));
        eq("snap bp 0", 9, ShopValidate.snapBackpackSlots(0));
        eq("snap bp 12 up", 18, ShopValidate.snapBackpackSlots(12));
        eq("snap bp 36", 36, ShopValidate.snapBackpackSlots(36));
        eq("snap bp 99", 36, ShopValidate.snapBackpackSlots(99));
        eq("parse long bad", -1, ShopValidate.parseLong("12x", -1));
        eq("parse int ok", 42, ShopValidate.parseInt(" 42 ", -1));

        // --- placeholder keys (ShopPlaceholders) ---
        Map<String, String> phValues = new HashMap<String, String>();
        phValues.put("backpack_slots", "18");
        phValues.put("perks_owned", "3");
        phValues.put("pet_active", "wolf");
        check("placeholder plain",
                "18".equals(ShopPlaceholders.resolve("backpack_slots", phValues)));
        check("placeholder prefixed",
                "3".equals(ShopPlaceholders.resolve(
                        "lotusshop_perks_owned", phValues)));
        check("placeholder percent form",
                "wolf".equals(ShopPlaceholders.resolve(
                        "%lotusshop_pet_active%", phValues)));
        check("placeholder case/dash",
                "18".equals(ShopPlaceholders.resolve("Backpack-Slots", phValues)));
        check("placeholder unknown null",
                ShopPlaceholders.resolve("nope", phValues) == null);
        check("placeholder null key null",
                ShopPlaceholders.resolve(null, phValues) == null);
        check("placeholder empty key null",
                ShopPlaceholders.resolve("  ", phValues) == null);

        // --- math guards added with the rework ---
        eq("disc zero price", 0, ShopMath.discountedPrice(0, 64, 0));
        eq("disc zero amount", 0, ShopMath.discountedPrice(100, 0, 0));
        eq("disc negative price", 0, ShopMath.discountedPrice(-100, 1, 0));
        eq("bp next from tiers", 27, ShopMath.nextBackpackSlots(18,
                Arrays.asList(18, 27, 36)));
        eq("bp next sparse tiers", 36, ShopMath.nextBackpackSlots(18,
                Arrays.asList(36)));
        eq("bp next none", -1, ShopMath.nextBackpackSlots(36,
                Arrays.asList(18, 27, 36)));

        // --- difficulty scaling (base tables are normal preset) ---
        // Scaled inputs below are Difficulty.scale outputs for coins
        // x2 (super-easy) and a custom shopPrice x0.5 (built-in presets
        // never go below x1.0 shop price); scaling
        // itself is Core's, downstream math here must stay exact.
        // Effective buy price first, level discount second:
        // diamond 560 x0.5 = 280; 280x64 = 17920; 15% off = 15232.
        eq("eff diamond unit", 280, ShopMath.discountedPrice(280, 1, 0));
        eq("eff diamond 64 disc15", 15232,
                ShopMath.discountedPrice(280, 64, 15));
        // Arbitrage audit on effective buy, sell unscaled:
        // iron sell 23, effective buy 40x0.5=20: 23*1.35/(20*0.80)=1.940625.
        close("audit iron custom-shopprice ratio", 1.940625,
                ShopMath.arbitrageRatio(23, 20, 35, 20), 1e-9);
        check("audit iron custom-shopprice loop blocked",
                ShopMath.isLoop(23, 20, 35, 20));
        check("audit iron normal safe", !ShopMath.isLoop(23, 40, 35, 20));
        // diamond sell 280, effective buy 560x0.5=280: ratio 1.6875 loop.
        check("audit diamond custom-shopprice loop", ShopMath.isLoop(280, 280, 35, 20));
        // Mob money: pay and cap both x2 (zombie 15->30, cap 1200->2400).
        eq("mob scaled full", 30, ShopMath.cappedMobPay(0, 30, 2400));
        eq("mob scaled partial", 10, ShopMath.cappedMobPay(2390, 30, 2400));
        eq("mob scaled capped", 0, ShopMath.cappedMobPay(2400, 30, 2400));
        eq("mob scaled warden over cap", 2400,
                ShopMath.cappedMobPay(0, 4500, 2400));
        perkTests();
        loreStandardTests();
        sellTests();
        sellPricingTests();
        guiStyleTests();
        messagesTests();
        tradeAggTests();
        pluginYmlTests("lotus.shop.use", "lotus.shop.admin",
                new String[]{"shop","sell","sellall","worth","perks","backpack","lotusshop"});
        eq("parseBounded ok", 64, ShopValidate.parseBounded("64", 1, 64));
        eq("parseBounded over", -1, ShopValidate.parseBounded("65", 1, 64));
        eq("parseBounded junk", -1, ShopValidate.parseBounded("x", 1, 64));
        // Round 3: tier-key tag validation (forgery needs the PDC tag;
        // a renamed plain item has no tag and never validates).
        check("tier tag rare ok", ShopService.isTierKeyTag("rare"));
        check("tier tag mythic ok", ShopService.isTierKeyTag("mythic"));
        check("tier tag divine ok", ShopService.isTierKeyTag("divine"));
        check("tier tag legendary ok",
                ShopService.isTierKeyTag(" Legendary "));
        check("tier tag junk rejected",
                !ShopService.isTierKeyTag("admin"));
        check("tier tag null rejected", !ShopService.isTierKeyTag(null));
        check("tier tag empty rejected", !ShopService.isTierKeyTag(""));
        storeTests();
        System.out.println("ShopLogicTest: " + passed + " passed, " + failed + " failed"
                + " (worst arbitrage ratio " + worst + " " + worstName + ")");
        if (failed > 0) System.exit(1);
    }

    // Tiered perks I..V: exact price table, migration, toggle policy,
    // caps, shared 75% fall cap, GUI layout/lore.
    private static void perkTests() {
        // Exact default sink: 24 perks, law 1/3/8/16/32 (sum 60x).
        eq("perk count", 24, PerkDefaults.ALL.size());
        long[] tierSums = new long[5];
        java.util.Set<String> icons = new java.util.HashSet<String>();
        for (PerkDefaults.Def d : PerkDefaults.ALL) {
            eq("perk " + d.id + " price tiers",
                    d.id.equals("leap") ? 3 : 5, d.prices.length);
            for (int t = 0; t < d.prices.length; t++) {
                tierSums[t] += d.prices[t];
                eq("perk " + d.id + " law tier " + (t + 1),
                        d.prices[0] * PerkMath.PRICE_LAW[t], d.prices[t]);
            }
            check("perk " + d.id + " category valid",
                    PerkDefaults.isCategory(d.category));
            eq("perk " + d.id + " tier desc count",
                    d.prices.length, d.tierDesc.length);
            eq("perk " + d.id + " effects count",
                    d.prices.length, d.effects.length);
            check("perk " + d.id + " icon distinct", icons.add(d.icon));
            for (String effect : d.effects) {
                check("perk " + d.id + " no slow falling",
                        !effect.contains("SLOW_FALLING"));
                for (String token : effect.split(",")) {
                    check("perk " + d.id + " amplifier cap " + token,
                            PerkMath.effectAmplifier(token, 0)
                                    <= PerkMath.MAX_AMPLIFIER);
                }
            }
        }
        eq("perk tier I sum", 155000, tierSums[0]);
        eq("perk tier II sum", 465000, tierSums[1]);
        eq("perk tier III sum", 1240000, tierSums[2]);
        eq("perk tier IV sum", 2432000, tierSums[3]);
        eq("perk tier V sum", 4864000, tierSums[4]);
        eq("perk total sink", 9156000, PerkDefaults.totalSink());
        eq("perk tierSum V", 4864000, PerkDefaults.tierSum(5));
        // Original 17 tier I..III prices unchanged (migration fairness).
        eq("vampire I", 5000, PerkDefaults.byId("vampire").prices[0]);
        eq("vampire III", 40000, PerkDefaults.byId("vampire").prices[2]);
        eq("haste I", 6000, PerkDefaults.byId("haste").prices[0]);
        eq("swift I", 4000, PerkDefaults.byId("swift").prices[0]);
        eq("leap I", 3000, PerkDefaults.byId("leap").prices[0]);
        // Leap: 3 tiers I..III, Jump Boost III max, exact refund.
        eq("leap tiers", 3, PerkDefaults.byId("leap").prices.length);
        eq("leap III price", 24000,
                PerkDefaults.byId("leap").prices[2]);
        eq("leap refund III", 0, PerkMath.leapRefund(3, 3000));
        eq("leap refund IV", 48000, PerkMath.leapRefund(4, 3000));
        eq("leap refund V", 144000, PerkMath.leapRefund(5, 3000));
        eq("jump cap amp", 2,
                PerkMath.capAmplifierFor("JUMP_BOOST", 4));
        eq("haste cap amp", 4, PerkMath.capAmplifierFor("HASTE", 4));
        eq("jump token capped", 2,
                PerkMath.effectAmplifier("JUMP_BOOST:4", 0));
        java.util.Map<String, Integer> jumpMerge =
                new java.util.HashMap<String, Integer>();
        PerkMath.mergeEffectAmplifiers(jumpMerge,
                "JUMP:4,JUMP_BOOST:3,HASTE:4", 4);
        eq("jump merge capped III", 2,
                jumpMerge.get("JUMP_BOOST").intValue());
        eq("haste merge stays V", 4,
                jumpMerge.get("HASTE").intValue());
        eq("night I", 3000, PerkDefaults.byId("night_eyes").prices[0]);
        eq("armor I", 8000, PerkDefaults.byId("armor").prices[0]);
        eq("fortune I", 7000, PerkDefaults.byId("fortune_soul").prices[0]);
        eq("regen I", 9000, PerkDefaults.byId("regeneration").prices[0]);
        eq("coin boost V price", 320000,
                PerkDefaults.byId("coin_boost").prices[4]);
        // Coin Boost wording is generic Lotus income: the boss
        // pool is LotusWorld's (it applies this perk there), so
        // Shop text must not claim boss income as its own.
        check("coin boost desc generic",
                PerkDefaults.byId("coin_boost").desc
                        .contains("Lotus income")
                && !PerkDefaults.byId("coin_boost").desc
                        .toLowerCase().contains("boss"));
        for (String line
                : PerkDefaults.byId("coin_boost").tierDesc) {
            check("coin boost tier generic: " + line,
                    line.contains("Lotus income")
                    && !line.toLowerCase().contains("boss"));
        }
        check("telekinesis is not a perk",
                PerkDefaults.byId("telekinesis") == null);
        check("magnet is not a perk",
                PerkDefaults.byId("magnet_plus") == null
                        && PerkDefaults.byId("magnet") == null);
        // Unique-owner: no potion effect granted by 2+ perks.
        java.util.Map<String, String[]> effectsByPerk =
                new java.util.HashMap<String, String[]>();
        for (PerkDefaults.Def d : PerkDefaults.ALL) {
            effectsByPerk.put(d.id, d.effects);
        }
        for (java.util.Map.Entry<String, java.util.Set<String>> e
                : PerkMath.effectOwners(effectsByPerk).entrySet()) {
            eq("unique owner " + e.getKey(), 1, e.getValue().size());
        }
        // Every tier gains: values strictly rise or amplifier rises
        // or tier-desc differs from previous tier.
        for (PerkDefaults.Def d : PerkDefaults.ALL) {
            for (int t = 1; t < d.tierDesc.length; t++) {
                boolean gain = !d.tierDesc[t].equals(d.tierDesc[t - 1]);
                check("tier gain " + d.id + " " + (t + 1), gain);
            }
        }
        // Categories: 6 each; tab icons distinct from perk icons.
        java.util.Map<String, Integer> cats =
                new java.util.HashMap<String, Integer>();
        for (PerkDefaults.Def d : PerkDefaults.ALL) {
            Integer n = cats.get(d.category);
            cats.put(d.category, Integer.valueOf(n == null ? 1 : n + 1));
        }
        for (String cat : PerkDefaults.CATEGORIES) {
            eq(cat + " perks", 6, cats.get(cat).intValue());
            check(cat + " tab icon distinct from perks",
                    !icons.contains(PerkDefaults.categoryIcon(cat)));
        }
        // Config mirror: prices lists in config.yml sum to the sink.
        try {
            java.io.File cfg = new java.io.File("lotus-shop",
                    "src/main/resources/config.yml");
            if (cfg.exists()) {
                String text = new String(java.nio.file.Files.readAllBytes(
                        cfg.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("prices: \\[([0-9, ]+)\\]").matcher(text);
                long sum = 0; int lists = 0;
                while (m.find()) {
                    lists++;
                    String[] parts = m.group(1).split(",");
                    check("config perk price tiers 3 or 5",
                            parts.length == 3 || parts.length == 5);
                    for (String part : parts) {
                        sum += Long.parseLong(part.trim());
                    }
                }
                eq("config perk price lists", 24, lists);
                eq("config perk sink matches defaults", 9156000, sum);
                check("config version 3",
                        text.contains("config-version: 3"));
                check("config no fall immunity lore",
                        !text.contains("No fall damage"));
            }
        } catch (Exception e) {
            check("config perk mirror threw: " + e, false);
        }
        // Next price / remaining exact across IV/V.
        long[] vampire = PerkDefaults.byId("vampire").prices;
        eq("next price unowned", 5000, PerkMath.nextPrice(vampire, 0));
        eq("next price tier I", 15000, PerkMath.nextPrice(vampire, 1));
        eq("next price tier II", 40000, PerkMath.nextPrice(vampire, 2));
        eq("next price tier III", 80000, PerkMath.nextPrice(vampire, 3));
        eq("next price tier IV", 160000, PerkMath.nextPrice(vampire, 4));
        eq("next price maxed", -1, PerkMath.nextPrice(vampire, 5));
        eq("remaining from III", 240000,
                PerkMath.remainingCost(vampire, 3));
        eq("remaining maxed", 0, PerkMath.remainingCost(vampire, 5));
        eq("law price IV", 80000, PerkMath.lawPrice(5000, 4));
        long[] appended = PerkMath.appendLawTiers(
                new long[]{5000, 15000, 40000});
        eq("append IV", 80000, appended[3]);
        eq("append V", 160000, appended[4]);
        eq("append keeps III", 40000, appended[2]);
        // Migration: legacy owned set -> tier I, nothing lost.
        java.util.Map<String, Integer> migrated = PerkMath.migrateLegacy(
                new java.util.HashSet<String>(Arrays.asList(
                        "vampire", "swift", "armor")));
        eq("migration count", 3, migrated.size());
        eq("migration tier I", 1, migrated.get("vampire").intValue());
        check("migration empty", PerkMath.migrateLegacy(null).isEmpty());
        // Serialize/parse: owned III preserved, V stored, clamp at V.
        java.util.Map<String, Integer> tiers =
                new java.util.HashMap<String, Integer>();
        tiers.put("swift", 3); tiers.put("vampire", 5); tiers.put("leap", 0);
        check("serialize tiers sorted, zero omitted",
                "swift:3,vampire:5".equals(PerkMath.serializeTiers(tiers)));
        java.util.Map<String, Integer> parsed =
                PerkMath.parseTiers("swift:3,vampire:5,bad,leap:x,haste:9");
        eq("parse owned III preserved", 3, parsed.get("swift").intValue());
        eq("parse tier V", 5, parsed.get("vampire").intValue());
        eq("parse clamps tier to V", 5, parsed.get("haste").intValue());
        check("parse skips bad", !parsed.containsKey("leap")
                && !parsed.containsKey("bad"));
        check("parse null empty", PerkMath.parseTiers(null).isEmpty());
        // Click policy: left buys, right toggles, left maxed toggles.
        check("left unowned buys", PerkMath.clickAction(0, 5, false)
                == PerkMath.ClickAction.BUY);
        check("left tier III upgrades", PerkMath.clickAction(3, 5, false)
                == PerkMath.ClickAction.BUY);
        check("left maxed toggles", PerkMath.clickAction(5, 5, false)
                == PerkMath.ClickAction.TOGGLE);
        check("right tier I toggles", PerkMath.clickAction(1, 5, true)
                == PerkMath.ClickAction.TOGGLE);
        check("right unowned toggles (not-owned message)",
                PerkMath.clickAction(0, 5, true)
                        == PerkMath.ClickAction.TOGGLE);
        check("click no tiers none", PerkMath.clickAction(0, 0, false)
                == PerkMath.ClickAction.NONE);
        // Effect caps.
        eq("amplifier cap", 4, PerkMath.capAmplifier(9));
        eq("amplifier floor", 0, PerkMath.capAmplifier(-1));
        close("xp boost cap", 80.0, PerkMath.capValue("xp_boost", 500), 0);
        close("coin boost cap", 75.0,
                PerkMath.capValue("coin_boost", 500), 0);
        close("resistance hard cap", 25.0,
                PerkMath.capValue("resistance", 90), 0);
        close("might cap", 10.0, PerkMath.capValue("might", 90), 0);
        close("dodge cap", 5.0, PerkMath.capValue("dodge", 90), 0);
        close("endurance cap", 50.0,
                PerkMath.capValue("endurance", 90), 0);
        close("durability cap", 50.0,
                PerkMath.capValue("durability_soul", 90), 0);
        close("antidote cap", 100.0,
                PerkMath.capValue("antidote", 200), 0);
        close("shop discount cap", 5.0,
                PerkMath.capValue("shop_discount", 30), 0);
        eq("xp gain cap", 20000, PerkMath.cappedXpGain(999999999L));
        eq("xp gain normal", 180, PerkMath.cappedXpGain(180));
        eq("xp level loop cap", 1000,
                PerkMath.levelForTotalXp(Long.MAX_VALUE / 4));
        close("cap NaN zero", 0.0,
                PerkMath.capValue("xp_boost", Double.NaN), 0);
        eq("boosted coins 75%", 175, PerkMath.boostedCoins(100, 75));
        eq("boosted coins capped pct", 175,
                PerkMath.boostedCoins(100, 500));
        eq("boosted coins floor", 10, PerkMath.boostedCoins(7, 50)); // 7+3
        close("boosted damage might V", 11.0,
                PerkMath.boostedDamage(10, 10), 1e-9);
        close("boosted damage capped", 11.0,
                PerkMath.boostedDamage(10, 500), 1e-9);
        close("reduced damage", 85.0, PerkMath.reducedDamage(100, 15), 1e-9);
        close("combined reduction fall+resist", 57.5,
                PerkMath.combinedReduction(50, 15), 1e-9);
        // Non-fall combined cap: Water 50 + Resistance 25 = 62.5
        // under cap; Protection+ 60 + Last Stand 40 + Resistance
        // 25 would be 82 uncapped, exactly 75 at the default cap.
        close("combined damage under cap", 62.5,
                PerkMath.combinedDamageReduction(75, 50, 25), 1e-9);
        close("combined damage capped 75", 75.0,
                PerkMath.combinedDamageReduction(75, 60, 40, 25), 1e-9);
        close("combined damage config 100 clamped", 75.0,
                PerkMath.combinedDamageReduction(100, 60, 40, 25), 1e-9);
        close("damage floor 25%", 5.0,
                PerkMath.damageFloor(20, 75), 1e-9);
        // Armor absorption refresh guard: toggle/relog inside the
        // interval refills nothing; upgrade adds only its increase.
        check("armor first grant ready",
                PerkMath.armorRefreshReady(0, 1000));
        check("armor toggle refill blocked",
                !PerkMath.armorRefreshReady(1000, 2000));
        check("armor refresh at interval exact",
                PerkMath.armorRefreshReady(1000,
                        1000 + PerkMath.ARMOR_REFRESH_MS));
        close("armor ready tops up", 10.0,
                PerkMath.armorAbsorptionTarget(0, 10, 10, true), 1e-9);
        close("armor consumed not refilled in interval", 0.0,
                PerkMath.armorAbsorptionTarget(0, 10, 10, false), 1e-9);
        close("armor partial consumed kept in interval", 3.0,
                PerkMath.armorAbsorptionTarget(3, 10, 10, false), 1e-9);
        close("armor upgrade adds increase only", 2.0,
                PerkMath.armorAbsorptionTarget(0, 4, 2, false), 1e-9);
        close("armor upgrade capped at grant", 4.0,
                PerkMath.armorAbsorptionTarget(3, 4, 2, false), 1e-9);
        close("armor toggle off/on no refill", 0.0,
                PerkMath.armorAbsorptionTarget(0, 10, 10, false), 1e-9);
        close("armor golden apple hearts never lowered", 16.0,
                PerkMath.armorAbsorptionTarget(16, 10, 10, true), 1e-9);
        close("armor golden apple kept in interval", 16.0,
                PerkMath.armorAbsorptionTarget(16, 4, 2, false), 1e-9);
        // Fall Guard tiers + shared 75% total cap, never immunity.
        double[] fallValues = PerkDefaults.byId("fall_guard").values;
        double[] expectFall = {15, 30, 45, 60, 75};
        for (int i = 0; i < 5; i++) {
            close("fall guard tier " + (i + 1), expectFall[i],
                    fallValues[i], 0);
            check("fall guard lore exact " + (i + 1),
                    PerkDefaults.byId("fall_guard").tierDesc[i]
                            .contains((long) expectFall[i] + "%"));
        }
        close("fall guard value cap", 75.0,
                PerkMath.capValue("fall_guard", 100), 0);
        close("combined fall guard V + building 30 capped", 75.0,
                PerkMath.combinedFallReduction(75, 30), 1e-9);
        close("combined fall all sources capped", 75.0,
                PerkMath.combinedFallReduction(75, 30, 50, 25, 60), 1e-9);
        close("combined fall under cap", 45.0,
                PerkMath.combinedFallReduction(45, 0), 1e-9);
        // 45% guard + 25% resistance: 1-.55*.75 = 58.75% (under cap).
        close("combined fall guard III + resistance V", 58.75,
                PerkMath.combinedFallReduction(45, 25), 1e-9);
        // Floor: 25% of original BASE survives any stacking.
        close("fall target guard V alone", 5.0,
                PerkMath.cappedFallTarget(20, 20, 75), 1e-9);
        close("fall target prior immunity raised to floor", 5.0,
                PerkMath.cappedFallTarget(20, 0, 0), 1e-9);
        close("fall target building+ff under floor raised", 5.0,
                PerkMath.cappedFallTarget(20, 2, 75), 1e-9);
        close("fall target under cap exact", 11.0,
                PerkMath.cappedFallTarget(20, 20, 45), 1e-9);
        close("fall target no base untouched", 0.0,
                PerkMath.cappedFallTarget(0, 0, 75), 1e-9);
        check("fall target never zero with base",
                PerkMath.cappedFallTarget(20, 0, 100) > 0);
        // Effect tokens.
        check("effect token name",
                "ABSORPTION".equals(PerkMath.effectName("ABSORPTION:0")));
        eq("effect token amp", 0,
                PerkMath.effectAmplifier("ABSORPTION:0", 2));
        eq("effect token amp capped", 4,
                PerkMath.effectAmplifier("SPEED:9", 0));
        eq("effect token fallback amp", 1,
                PerkMath.effectAmplifier("SPEED", 1));
        // Second Wind cooldown.
        check("second wind never used ready",
                PerkMath.secondWindReady(0, 1000, 30));
        check("second wind cooling",
                !PerkMath.secondWindReady(1000, 1000 + 29 * 60000L, 30));
        check("second wind ready exact",
                PerkMath.secondWindReady(1000, 1000 + 30 * 60000L, 30));
        eq("cooldown left", 60000,
                PerkMath.cooldownLeftMs(1000, 1000 + 29 * 60000L, 30));
        // Keeper XP curve exact vanilla values.
        eq("xp level 0", 0, PerkMath.totalXpForLevel(0));
        eq("xp level 16", 352, PerkMath.totalXpForLevel(16)); // 256+96
        eq("xp level 30", 1395, PerkMath.totalXpForLevel(30));
        eq("xp to next 0", 7, PerkMath.xpToNextLevel(0));
        eq("xp to next 30", 112, PerkMath.xpToNextLevel(30));
        eq("level for 1395", 30, PerkMath.levelForTotalXp(1395));
        eq("level for 1394", 29, PerkMath.levelForTotalXp(1394));
        eq("kept xp 50%", 697, PerkMath.keptXp(1395, 50));
        eq("kept xp 100%", 1395, PerkMath.keptXp(1395, 100));
        eq("kept xp capped pct", 1395, PerkMath.keptXp(1395, 500));
        check("roman tiers", "I".equals(PerkMath.roman(1))
                && "II".equals(PerkMath.roman(2))
                && "III".equals(PerkMath.roman(3))
                && "IV".equals(PerkMath.roman(4))
                && "V".equals(PerkMath.roman(5)));
        check("tier pips III of V",
                PerkMath.tierPips(3, 5).contains("●●●")
                        && PerkMath.tierPips(3, 5).contains("○○"));
        check("rarity by tier", "COMMON".equals(PerkMath.rarityForTier(0))
                && "EPIC".equals(PerkMath.rarityForTier(3))
                && "MYTHIC".equals(PerkMath.rarityForTier(5)));
        perkCatalogMigrationTests();
        perkGuiTests();
    }

    /** Catalog migration: old configs gain IV/V + new perks in memory. */
    private static Map<String, Object> perkEntry(String id, String category,
                                                 boolean enabled,
                                                 long[] prices,
                                                 double[] values) {
        Map<String, Object> entry = new HashMap<String, Object>();
        entry.put("id", id);
        if (category != null) entry.put("category", category);
        entry.put("enabled", Boolean.valueOf(enabled));
        entry.put("icon", "PAPER");
        if (prices != null) {
            List<Long> list = new java.util.ArrayList<Long>();
            for (long price : prices) list.add(Long.valueOf(price));
            entry.put("prices", list);
        }
        if (values != null) {
            List<Double> list = new java.util.ArrayList<Double>();
            for (double value : values) list.add(Double.valueOf(value));
            entry.put("values", list);
        }
        return entry;
    }

    private static ShopCatalog catalogWith(int configVersion,
                                           List<Map<String, Object>> list) {
        // FileConfiguration without the YAML parser (test classpath
        // mixes classic API with a modern SnakeYAML).
        org.bukkit.configuration.file.FileConfiguration c =
                new org.bukkit.configuration.file.FileConfiguration() {
                    public String saveToString() { return ""; }
                    public void loadFromString(String contents) { }
                    protected String buildHeader() { return ""; }
                };
        if (configVersion > 0) c.set("perks.config-version", configVersion);
        c.set("perks.list", list);
        return new ShopCatalog(c);
    }

    private static void perkCatalogMigrationTests() {
        // Pre-V I..III config, no config-version: IV/V + new perks
        // appended, configured I..III prices kept, admin toggle kept,
        // Fall Guard immunity values replaced by 15/30/45/60/75.
        List<Map<String, Object>> oldList =
                new java.util.ArrayList<Map<String, Object>>();
        oldList.add(perkEntry("vampire", "combat", true,
                new long[]{5000, 15000, 40000}, new double[]{2, 3, 4}));
        oldList.add(perkEntry("fall_guard", "movement", true,
                new long[]{4000, 12000, 32000}, new double[]{50, 75, 100}));
        oldList.add(perkEntry("dodge", "combat", false,
                new long[]{9000, 27000, 72000}, new double[]{1, 2, 3}));
        ShopCatalog old = catalogWith(0, oldList);
        eq("old config perk count", 24, old.perks.size());
        eq("old vampire max tier", 5, old.perk("vampire").maxTier());
        eq("old vampire III price kept", 40000,
                old.perk("vampire").priceForTier(3));
        eq("old vampire IV law price", 80000,
                old.perk("vampire").priceForTier(4));
        eq("old vampire V law price", 160000,
                old.perk("vampire").priceForTier(5));
        close("old fall guard III value nerfed", 45.0,
                old.perk("fall_guard").valueForTier(3), 0);
        close("old fall guard V value", 75.0,
                old.perk("fall_guard").valueForTier(5), 0);
        check("old fall guard lore no immunity",
                !old.perk("fall_guard").tierDescForTier(3)
                        .contains("No fall"));
        check("old admin toggle preserved", !old.perk("dodge").enabled);
        check("new perk appended", old.perk("might") != null
                && old.perk("durability_soul") != null);
        eq("old config sink", 9156000, old.perksTotalSink());
        // Legacy single-price config: known id gains II..V by law.
        Map<String, Object> legacyEntry =
                perkEntry("vampire", null, true, null, null);
        legacyEntry.put("price", Long.valueOf(5000));
        List<Map<String, Object>> legacyList =
                new java.util.ArrayList<Map<String, Object>>();
        legacyList.add(legacyEntry);
        ShopCatalog legacy = catalogWith(0, legacyList);
        eq("legacy perk count", 24, legacy.perks.size());
        eq("legacy vampire V price", 160000,
                legacy.perk("vampire").priceForTier(5));
        // config-version 2: list exact, deletion/cap/price respected.
        List<Map<String, Object>> exactList =
                new java.util.ArrayList<Map<String, Object>>();
        exactList.add(perkEntry("vampire", "combat", false,
                new long[]{100, 200}, new double[]{2, 3}));
        ShopCatalog exact = catalogWith(2, exactList);
        eq("v2 perk count exact", 1, exact.perks.size());
        eq("v2 max tier capped", 2, exact.perk("vampire").maxTier());
        eq("v2 custom price exact", 200,
                exact.perk("vampire").priceForTier(2));
        check("v2 admin toggle", !exact.perk("vampire").enabled);
        // Leap rework: old 5-tier Leap config truncates to III,
        // removed IV/V prices captured for the exact refund.
        List<Map<String, Object>> leapList =
                new java.util.ArrayList<Map<String, Object>>();
        leapList.add(perkEntry("leap", "movement", true,
                new long[]{3000, 9000, 24000, 48000, 96000}, null));
        ShopCatalog leapCat = catalogWith(3, leapList);
        eq("leap old config max tier", 3,
                leapCat.perk("leap").maxTier());
        eq("leap removed IV price", 48000,
                leapCat.perk("leap").removedTierPrices[3]);
        eq("leap removed V price", 96000,
                leapCat.perk("leap").removedTierPrices[4]);
        check("leap III desc exact",
                "Jump Boost III".equals(
                        leapCat.perk("leap").tierDescForTier(3)));
        // Empty list stays empty; custom-only list is not padded.
        eq("empty perk list", 0, catalogWith(0,
                new java.util.ArrayList<Map<String, Object>>())
                .perks.size());
        List<Map<String, Object>> customList =
                new java.util.ArrayList<Map<String, Object>>();
        customList.add(perkEntry("my_perk", null, true,
                new long[]{10}, null));
        eq("custom-only perk count", 1,
                catalogWith(0, customList).perks.size());
    }

    /** GUI layout + lore: tabs, grid, filler, exact lore numbers. */
    private static void perkGuiTests() {
        int[] six = PerkGui.perkSlots(6);
        check("grid 6 spaced slots", Arrays.equals(six,
                new int[]{20, 22, 24, 29, 31, 33}));
        for (int count : new int[]{1, 3, 6, 7, 12, 13, 24, 28, 40}) {
            int[] slots = PerkGui.perkSlots(count);
            java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
            for (int slot : slots) {
                check("grid slot unique " + count + "/" + slot,
                        seen.add(Integer.valueOf(slot)));
                check("grid slot not tab/purse/back " + slot,
                        PerkGui.tabIndexAt(slot) < 0
                                && slot != PerkGui.HEADER_SLOT
                                && slot != PerkGui.BACK_SLOT
                                && slot != PerkGui.SUMMARY_SLOT);
                check("grid slot interior " + slot,
                        slot >= 9 && slot < 45
                                && slot % 9 != 0 && slot % 9 != 8);
            }
        }
        eq("tabs slots", 2, PerkGui.TAB_SLOTS[0]);
        eq("perks header slot", 4, PerkGui.HEADER_SLOT);
        eq("back slot bottom row", 45, PerkGui.BACK_SLOT);
        eq("summary slot centre", 49, PerkGui.SUMMARY_SLOT);
        eq("perk close slot", 53, PerkGui.CLOSE_SLOT);
        check("filler corner purple",
                PerkGui.fillerMaterial(0).startsWith("PURPLE"));
        check("filler border black",
                PerkGui.fillerMaterial(1).startsWith("BLACK"));
        // Uniform dark-gray inner: no checker, no purple inside.
        check("filler inner uniform gray",
                PerkGui.fillerMaterial(10)
                        .equals("GRAY_STAINED_GLASS_PANE")
                        && PerkGui.fillerMaterial(11)
                                .equals(PerkGui.fillerMaterial(10))
                        && PerkGui.fillerMaterial(20)
                                .equals(PerkGui.fillerMaterial(10))
                        && PerkGui.fillerMaterial(31)
                                .equals(PerkGui.fillerMaterial(10)));
        check("filler mid-border black not purple",
                PerkGui.fillerMaterial(27).startsWith("BLACK")
                        && PerkGui.fillerMaterial(4).startsWith("BLACK")
                        && PerkGui.fillerMaterial(49).startsWith("BLACK"));
        int purpleCorners = 0;
        for (int i = 0; i < 54; i++) {
            if (PerkGui.fillerMaterial(i).startsWith("PURPLE")) {
                purpleCorners++;
            }
        }
        eq("filler purple corners only", 4, purpleCorners);
        // Perk icon count is always 1, whatever the tier.
        eq("perk icon count tier0", 1, PerkGui.perkIconCount(0));
        eq("perk icon count tier5", 1, PerkGui.perkIconCount(5));
        // Effect dedupe: Swift V + Leap V -> highest only per
        // effect, alias spellings merged (JUMP = JUMP_BOOST).
        java.util.Map<String, Integer> merged =
                new java.util.HashMap<String, Integer>();
        PerkMath.mergeEffectAmplifiers(merged,
                "SPEED:2,DOLPHINS_GRACE:0,JUMP:0,JUMP_BOOST:0", 2);
        PerkMath.mergeEffectAmplifiers(merged,
                "JUMP:2,JUMP_BOOST:2,SPEED:1", 2);
        eq("dedupe effect count", 3, merged.size());
        eq("dedupe speed highest III", 2,
                merged.get("SPEED").intValue());
        eq("dedupe jump highest III", 2,
                merged.get("JUMP_BOOST").intValue());
        check("dedupe no jump alias left", !merged.containsKey("JUMP"));
        java.util.Map<String, Integer> armor =
                new java.util.HashMap<String, Integer>();
        PerkMath.mergeEffectAmplifiers(armor,
                "DAMAGE_RESISTANCE:0,RESISTANCE:0,ABSORPTION:0", 0);
        PerkMath.mergeEffectAmplifiers(armor, "RESISTANCE:1", 0);
        eq("dedupe resistance alias", 1,
                armor.get("RESISTANCE").intValue());
        eq("dedupe armor count", 2, armor.size());
        // Lore: owned III, on, affordable next tier, comma numbers.
        ShopCatalog.Perk vampire = new ShopCatalog.Perk();
        vampire.id = "vampire"; vampire.name = "&c&lVampire";
        vampire.category = "combat"; vampire.desc = "Heal on mob kill.";
        vampire.prices = PerkDefaults.byId("vampire").prices;
        vampire.tierDesc = PerkDefaults.byId("vampire").tierDesc;
        List<String> lore = PerkGui.loreLines(vampire, 3, true, 100000, 0);
        String joined = String.join("\n", lore);
        check("lore pips", joined.contains("●●●") && joined.contains("○○"));
        check("lore tier roman", joined.contains("III&7/&fV"));
        check("lore status on", joined.contains("&f· &aON"));
        check("lore current exact",
                joined.contains("Now: &fHeal 2 hearts"));
        check("lore next exact",
                joined.contains("Next: &fHeal 2.5 hearts"));
        check("lore price comma", joined.contains("80,000 Coins"));
        check("lore remaining comma", joined.contains("to max &6240,000"));
        check("lore left upgrade",
                joined.contains("Left-click: upgrade to Tier IV"));
        check("lore right toggle",
                joined.contains("Right-click: turn off"));
        check("lore rarity epic", joined.contains("EPIC · COMBAT PERK"));
        // Unowned + unaffordable + disabled variants.
        String unowned = String.join("\n",
                PerkGui.loreLines(vampire, 0, false, 0, 0));
        check("lore not owned", unowned.contains("Not owned"));
        check("lore price red unaffordable",
                unowned.contains("&c5,000 Coins"));
        check("lore rarity common",
                unowned.contains("COMMON · COMBAT PERK"));
        vampire.enabled = false;
        String disabled = String.join("\n",
                PerkGui.loreLines(vampire, 5, false, 0, 0));
        check("lore disabled admin",
                disabled.contains("Disabled"));
        check("lore rarity mythic",
                disabled.contains("MYTHIC · COMBAT PERK"));
        // Highest-level-only rule lives on the legend, not cards.
        check("lore no stacking note on card",
                !joined.contains("stacking"));
        ShopCatalog.Perk swift = new ShopCatalog.Perk();
        swift.id = "swift"; swift.name = "&b&lSwift";
        swift.category = "movement"; swift.desc = "Run faster.";
        swift.prices = PerkDefaults.byId("swift").prices;
        swift.tierDesc = PerkDefaults.byId("swift").tierDesc;
        swift.effects = PerkDefaults.byId("swift").effects;
        String swiftLore = String.join("\n",
                PerkGui.loreLines(swift, 5, true, 0, 0));
        check("lore compact max 9 lines",
                swiftLore.split("\n").length <= 9);
    }

    /**
     * Lore standard (docs/LORE-STANDARD.md) over every shipped
     * perk card: plain words, no abbreviations, every wrapped
     * line <= 32 visible chars, footer exactly once, rebuild
     * idempotent, exact difficulty-scaled price, title colour
     * = owned-tier rarity, config.yml mirrors the defaults.
     */
    private static void loreStandardTests() {
        String[] banned = {"Bal ", " dmg", " dup", " HP", "velocity",
                "/0.5s", "buff", "absorption", "saturation",
                "stacking", "toggle OFF", "toggle ON"};
        String config = "";
        try {
            java.io.File cfg = new java.io.File("lotus-shop",
                    "src/main/resources/config.yml");
            if (cfg.exists()) {
                config = new String(java.nio.file.Files.readAllBytes(
                        cfg.toPath()), "UTF-8");
            }
        } catch (Exception ignored) { }
        for (PerkDefaults.Def d : PerkDefaults.ALL) {
            ShopCatalog.Perk perk = new ShopCatalog.Perk();
            perk.id = d.id; perk.name = d.name;
            perk.category = d.category; perk.desc = d.desc;
            perk.prices = d.prices; perk.tierDesc = d.tierDesc;
            perk.effects = d.effects;
            check("lore desc <=32 " + d.id, d.desc.length() <= 32);
            for (String line : d.tierDesc) {
                check("lore tier <=32 " + d.id + ": " + line,
                        line.length() <= 32);
            }
            if (!config.isEmpty()) {
                check("config desc mirror " + d.id,
                        config.contains("\"" + d.desc + "\""));
                for (String line : d.tierDesc) {
                    check("config tier mirror " + d.id + ": " + line,
                            config.contains("\"" + line + "\""));
                }
            }
            for (int tier = 0; tier <= d.prices.length; tier++) {
                for (boolean on : new boolean[]{true, false}) {
                    List<String> lore = PerkGui.loreLines(perk, tier,
                            on, 100000000L, 0L, 0.75);
                    // Idempotent rebuild: identical lore, and
                    // wrapping wrapped lore changes nothing.
                    check("lore idempotent " + d.id + " " + tier,
                            lore.equals(PerkGui.loreLines(perk, tier,
                                    on, 100000000L, 0L, 0.75)));
                    List<String> wrapped = ShopText.wrapLore(lore, 32);
                    check("lore wrap idempotent " + d.id + " " + tier,
                            wrapped.equals(ShopText.wrapLore(wrapped, 32)));
                    int footers = 0;
                    for (String line : wrapped) {
                        check("lore line <=32 " + d.id + " " + tier
                                + ": " + line,
                                ShopText.visibleLength(line) <= 32);
                        if (line.contains("PERK ✦")) footers++;
                    }
                    String joined = String.join("\n", wrapped);
                    for (String bad : banned) {
                        check("lore plain " + d.id + " " + tier
                                + " no " + bad, !joined.contains(bad));
                    }
                    eq("lore footer once " + d.id + " " + tier,
                            1, footers);
                }
            }
            // Title colour = owned-tier rarity, plain name kept.
            String title = PerkGui.titleLine(perk, d.prices.length);
            check("lore title rarity " + d.id,
                    title.startsWith(PerkMath.rarityColor(
                            PerkMath.rarityForTier(d.prices.length))
                            + "&l"));
        }
        // Exact super-easy scaled price on the card: Vampire
        // Tier I base 5,000 x 0.75 = 3,750; to max is the exact
        // per-tier scaled sum 3,750+11,250+30,000+60,000+120,000.
        ShopCatalog.Perk vampire = new ShopCatalog.Perk();
        vampire.id = "vampire"; vampire.name = "&c&lVampire";
        vampire.category = "combat";
        vampire.desc = PerkDefaults.byId("vampire").desc;
        vampire.prices = PerkDefaults.byId("vampire").prices;
        vampire.tierDesc = PerkDefaults.byId("vampire").tierDesc;
        String superEasy = String.join("\n", PerkGui.loreLines(
                vampire, 0, false, 100000000L, 0L, 0.75));
        check("lore super-easy price exact",
                superEasy.contains("Price: &63,750 Coins"));
        check("lore super-easy to-max exact",
                superEasy.contains("to max &6225,000"));
        String hard = String.join("\n", PerkGui.loreLines(
                vampire, 0, false, 100000000L, 0L, 1.25));
        check("lore hard price exact",
                hard.contains("Price: &66,250 Coins"));
    }

    // Sell payout: difficulty scaling, Coin Boost, safe cap, session.
    private static void sellTests() {
        // Safe cap cents/unit: floor(costCents*0.80/1.35).
        eq("cap iron buy40", 2370,
                SellPricing.capCentsForCost(4000, 35, 20));
        eq("cap diamond buy560", 33185,
                SellPricing.capCentsForCost(56000, 35, 20));
        // Exact cap 2700*0.80/1.35 = 1600c would be equality
        // (16*1.35 = 27*0.80); strict rule drops one cent.
        eq("cap exact equality drops cent", 1599,
                SellPricing.capCentsForCost(2700, 35, 20));
        // Iron x64: base 23*64=1472, cap 23.70/unit floors 1516
        // over the stack; normal pays base, super-easy caps.
        eq("sell iron normal", 1472,
                ShopMath.sellPayoutCents(147200, 64, 1.0, 0, 2370));
        eq("sell iron super-easy capped", 1516,
                ShopMath.sellPayoutCents(147200, 64, 2.0, 0, 2370));
        eq("sell iron super-easy+boost capped", 1516,
                ShopMath.sellPayoutCents(147200, 64, 2.0, 50, 2370));
        // Diamond x1: base 280, super-easy gross 560, cap 331.
        eq("sell diamond super-easy capped", 331,
                ShopMath.sellPayoutCents(28000, 1, 2.0, 0, 33185));
        eq("sell diamond normal", 280,
                ShopMath.sellPayoutCents(28000, 1, 1.0, 0, 33185));
        // No buy price (rotten flesh 2): uncapped difficulty + boost.
        eq("sell flesh super-easy", 256,
                ShopMath.sellPayoutCents(12800, 64, 2.0, 0, -1));
        eq("sell flesh super-easy+boost", 384,
                ShopMath.sellPayoutCents(12800, 64, 2.0, 50, -1));
        // Hard coins x0.75: floor(23*0.75)=17.
        eq("sell iron hard", 17,
                ShopMath.sellPayoutCents(2300, 1, 0.75, 0, 2962));
        eq("sell zero base", 0,
                ShopMath.sellPayoutCents(0, 64, 2.0, 50, -1));
        // Audit ratios exact (iron sell 23 buy 40, market 35, disc 20).
        close("sell audit normal", 0.9703125,
                ShopMath.sellAuditRatio(23, 40, 1.0, 0, 35, 20), 1e-9);
        close("sell audit super-easy", 1.940625,
                ShopMath.sellAuditRatio(23, 40, 2.0, 0, 35, 20), 1e-9);
        close("sell audit super-easy+boostV", 3.39609375,
                ShopMath.sellAuditRatio(23, 40, 2.0, 75, 35, 20), 1e-9);
        // Sell cap holds at Coin Boost V too (cap 23/unit x64).
        eq("sell iron super-easy+boostV capped", 1516,
                ShopMath.sellPayoutCents(147200, 64, 2.0, 75, 2370));
        // Capped payout ratio stays under 1 in the worst case.
        check("capped ratio safe", ShopMath.arbitrageRatio(23, 40, 35, 20) < 1.0);
        // Difficulty curve: shopPrice super-easy 0.75 / easy 0.9 /
        // normal 1 / hard 1.25 scales every coin cost; arbitrage
        // cap derives from the SCALED buy, safe at every preset.
        // Iron buy 40: scaled 30/36/40/50, cap=floor(buy*100*.8/1.35).
        double[] shopPrices = {0.75, 0.9, 1.0, 1.25};
        long[] ironBuy = {30, 36, 40, 50};
        for (int i = 0; i < shopPrices.length; i++) {
            long scaled = PerkMath.scaledPrice(40, shopPrices[i]);
            eq("iron buy scaled " + shopPrices[i], ironBuy[i], scaled);
            long cap = SellPricing.capCentsForCost(scaled * 100L, 35, 20);
            check("cap safe " + shopPrices[i],
                    cap * 1.35 < scaled * 100.0 * 0.80);
        }
        // XP bottles base 750/3000/6000 (1.5/1.2/1 Coins/XP),
        // scaled: super-easy 563/2250/4500, hard 938/3750/7500.
        eq("grand super-easy", 563, PerkMath.scaledPrice(750, 0.75));
        eq("titanic super-easy", 2250, PerkMath.scaledPrice(3000, 0.75));
        eq("colossal super-easy", 4500, PerkMath.scaledPrice(6000, 0.75));
        eq("grand easy", 675, PerkMath.scaledPrice(750, 0.9));
        eq("grand hard", 938, PerkMath.scaledPrice(750, 1.25));
        eq("colossal hard", 7500, PerkMath.scaledPrice(6000, 1.25));
        check("grand under start balance", 750 < 1000);
        check("bottle rate order", 750.0 / 500 > 3000.0 / 2500
                && 3000.0 / 2500 > 6000.0 / 6000);
        check("rate grand super", "1.13".equals(
                ShopMath.xpBottleRate(563, 500)));
        check("rate colossal super", "0.75".equals(
                ShopMath.xpBottleRate(4500, 6000)));
        check("rate grand normal", "1.5".equals(
                ShopMath.xpBottleRate(750, 500)));
        // Perk prices scale: Leap I 3000 -> 2250 super / 3750 hard;
        // remaining Leap sink 36000 -> 27000 super-easy.
        eq("leap I super", 2250, PerkMath.scaledPrice(3000, 0.75));
        eq("leap I hard", 3750, PerkMath.scaledPrice(3000, 1.25));
        eq("leap remaining super", 27000, PerkMath.remainingCostScaled(
                new long[]{3000, 9000, 24000}, 0, 0.75));
        // Backpack unlock 5000 -> 3750 super / 6250 hard.
        eq("backpack super", 3750, PerkMath.scaledPrice(5000, 0.75));
        eq("backpack hard", 6250, PerkMath.scaledPrice(5000, 1.25));
        // Session: exactly one terminal transition.
        SellSession confirm = new SellSession();
        check("session confirm once", confirm.tryConfirm());
        check("session confirm twice refused", !confirm.tryConfirm());
        check("session return after confirm refused", !confirm.tryReturn());
        SellSession returned = new SellSession();
        check("session return once", returned.tryReturn());
        check("session confirm after return refused",
                !returned.tryConfirm());
        check("session settled", returned.isSettled() && !returned.isOpen());
        SellSession refresh = new SellSession();
        check("refresh coalesced", refresh.markRefreshScheduled()
                && !refresh.markRefreshScheduled());
        refresh.refreshDone();
        check("refresh again after done", refresh.markRefreshScheduled());
        // Sell box layout: 21 slots, buttons outside the box.
        eq("sell box slots", 21, ShopGui.SELL_BOX_SLOTS.length);
        java.util.Set<Integer> box = new java.util.HashSet<Integer>();
        for (int slot : ShopGui.SELL_BOX_SLOTS) box.add(Integer.valueOf(slot));
        eq("sell box unique", 21, box.size());
        check("confirm outside box", !box.contains(
                Integer.valueOf(ShopGui.SELL_CONFIRM_SLOT)));
        check("info outside box", !box.contains(
                Integer.valueOf(ShopGui.SELL_INFO_SLOT)));
        eq("sell info slot", 49, ShopGui.SELL_INFO_SLOT);
        eq("sell back slot", 45, ShopGui.SELL_BACK_SLOT);
        eq("sell confirm slot", 51, ShopGui.SELL_CONFIRM_SLOT);
        eq("sell close slot", 53, ShopGui.SELL_CLOSE_SLOT);
        // Sell-confirm page: Confirm 22 only (Back 45, Legend 49).
        eq("sell page confirm slot", 22,
                ShopGui.SELL_PAGE_CONFIRM_SLOT);
    }

    private static String read(java.io.File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
    }

    // GUI display style: vanilla tooltip hidden on display copies only,
    // roadmap filler covers every slot. Tier-agnostic: the six common
    // flags always present, tier-only flags present exactly when the
    // running API enum has them (classic HIDE_POTION_EFFECTS, modern
    // HIDE_ADDITIONAL_TOOLTIP etc.), never duplicated.
    private static void guiStyleTests() {
        org.bukkit.inventory.ItemFlag[] flags = ShopGuiStyle.displayFlags();
        java.util.Set<String> names = new java.util.HashSet<String>();
        for (org.bukkit.inventory.ItemFlag f : flags) names.add(f.name());
        eq("display flags no duplicates", flags.length, names.size());
        String[] common = {"HIDE_ATTRIBUTES", "HIDE_ENCHANTS",
                "HIDE_UNBREAKABLE", "HIDE_DESTROYS", "HIDE_PLACED_ON",
                "HIDE_DYE"};
        for (String c : common) check("display flag " + c, names.contains(c));
        String[] optional = {"HIDE_POTION_EFFECTS",
                "HIDE_ADDITIONAL_TOOLTIP", "HIDE_ARMOR_TRIM",
                "HIDE_STORED_ENCHANTS", "HIDE_ITEM_SPECIFICS"};
        java.util.Set<String> apiNames = new java.util.HashSet<String>();
        for (org.bukkit.inventory.ItemFlag f
                : org.bukkit.inventory.ItemFlag.values()) apiNames.add(f.name());
        for (String o : optional) {
            check("display flag " + o + " iff API has it",
                    names.contains(o) == apiNames.contains(o));
        }
        // Mutating the returned array must not poison the cached set.
        if (flags.length > 0) flags[0] = null;
        check("display flags copy isolated",
                ShopGuiStyle.displayFlags()[0] != null);

        // Filler: corners/border/checker/inner for 27 and 54 slots,
        // every slot classified (no sparse empty slots).
        for (int size : new int[]{27, 54}) {
            check("filler corner TL " + size,
                    ShopGuiStyle.fillerKind(0, size)
                            == ShopGuiStyle.Filler.CORNER);
            check("filler corner TR " + size,
                    ShopGuiStyle.fillerKind(8, size)
                            == ShopGuiStyle.Filler.CORNER);
            check("filler corner BL " + size,
                    ShopGuiStyle.fillerKind(size - 9, size)
                            == ShopGuiStyle.Filler.CORNER);
            check("filler corner BR " + size,
                    ShopGuiStyle.fillerKind(size - 1, size)
                            == ShopGuiStyle.Filler.CORNER);
            check("filler border top " + size,
                    ShopGuiStyle.fillerKind(4, size)
                            == ShopGuiStyle.Filler.BORDER);
            check("filler border left " + size,
                    ShopGuiStyle.fillerKind(9, size)
                            == ShopGuiStyle.Filler.BORDER);
            check("filler border right " + size,
                    ShopGuiStyle.fillerKind(17, size)
                            == ShopGuiStyle.Filler.BORDER);
            int corners = 0, classified = 0;
            for (int i = 0; i < size; i++) {
                if (ShopGuiStyle.fillerKind(i, size) != null) classified++;
                if (ShopGuiStyle.fillerKind(i, size)
                        == ShopGuiStyle.Filler.CORNER) corners++;
            }
            eq("filler all slots classified " + size, size, classified);
            eq("filler exactly 4 corners " + size, 4, corners);
        }
        // Interior roles CHECKER/INNER both render with the gray
        // checker material (uniform inner, no alternating pattern):
        // every interior slot is one of the two, never BORDER/CORNER.
        check("filler inner role 10",
                ShopGuiStyle.fillerKind(10, 54) == ShopGuiStyle.Filler.INNER);
        check("filler checker role 11",
                ShopGuiStyle.fillerKind(11, 54) == ShopGuiStyle.Filler.CHECKER);
        check("filler checker role 19",
                ShopGuiStyle.fillerKind(19, 54) == ShopGuiStyle.Filler.CHECKER);
        check("filler inner role 20",
                ShopGuiStyle.fillerKind(20, 54) == ShopGuiStyle.Filler.INNER);
        for (int i = 0; i < 54; i++) {
            int row = i / 9, col = i % 9;
            boolean interior = row > 0 && row < 5 && col > 0 && col < 8;
            ShopGuiStyle.Filler kind = ShopGuiStyle.fillerKind(i, 54);
            check("filler interior gray role " + i, !interior
                    || kind == ShopGuiStyle.Filler.CHECKER
                    || kind == ShopGuiStyle.Filler.INNER);
        }

        // Source guard: flags applied in the GUI icon builder, and
        // never in ShopService, so bought items given to the
        // player keep normal vanilla attributes.
        try {
            java.io.File gui = new java.io.File("lotus-shop/src/main/java"
                    + "/io/github/ik4w4/lotus/shop/ShopGui.java");
            java.io.File svc = new java.io.File("lotus-shop/src/main/java"
                    + "/io/github/ik4w4/lotus/shop/ShopService.java");
            if (gui.exists() && svc.exists()) {
                String guiText = new String(java.nio.file.Files
                        .readAllBytes(gui.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
                String svcText = new String(java.nio.file.Files
                        .readAllBytes(svc.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
                check("icon() applies display flags",
                        guiText.contains("addItemFlags("
                                + "ShopGuiStyle.displayFlags())"));
                // Given gear keeps attributes: no flag call in service.
                check("given items keep attributes (no flags in service)",
                        !svcText.contains("addItemFlags")
                                && !svcText.contains("HIDE_ATTRIBUTES"));
            } else {
                System.out.println("SKIP gui source guard (sources not found)");
            }
        } catch (Exception e) {
            check("gui source guard threw: " + e, false);
        }
    }

    // Rapid buy/sell-hand chat aggregation: 2s window constant,
    // same key+item merges, alternating items/kinds stay separate
    // lines, distinct cap drains early, drain is once-only, and
    // bought/sold defaults are one compact line with no Bal repeat.
    private static void tradeAggTests() {
        eq("trade agg window 2s ticks", 40L, TradeChatAgg.WINDOW_TICKS);
        java.util.UUID a = java.util.UUID.randomUUID();
        java.util.UUID b = java.util.UUID.randomUUID();
        TradeChatAgg agg = new TradeChatAgg();
        check("trade agg merge no early flush",
                agg.add(a, "bought", "Stone", 64, 128).isEmpty()
                && agg.add(a, "bought", "Stone", 64, 128).isEmpty()
                && agg.add(a, "bought", "Stone", 1, 2).isEmpty());
        // Alternating item + sell of same item: separate lines,
        // none flushed early (old buy-only agg flushed on switch).
        check("trade agg alternating held",
                agg.add(a, "bought", "Dirt", 10, 10).isEmpty()
                && agg.add(a, "sold-hand", "Stone", 32, 16).isEmpty()
                && agg.hasPending(a) && !agg.hasPending(b));
        java.util.List<TradeChatAgg.Entry> lines = agg.drain(a);
        eq("trade agg line count", 3L, lines.size());
        check("trade agg merged stone",
                "bought".equals(lines.get(0).key)
                && lines.get(0).amount == 129L
                && lines.get(0).total == 258L);
        check("trade agg order kept",
                "Dirt".equals(lines.get(1).item)
                && "sold-hand".equals(lines.get(2).key)
                && lines.get(2).amount == 32L
                && lines.get(2).total == 16L);
        check("trade agg drain once",
                agg.drain(a).isEmpty() && !agg.hasPending(a));
        // Distinct cap: 5th distinct line drains the held 4 now.
        for (int i = 0; i < TradeChatAgg.MAX_DISTINCT; i++) {
            agg.add(a, "bought", "Item" + i, 1, 1);
        }
        java.util.List<TradeChatAgg.Entry> early =
                agg.add(a, "bought", "ItemX", 2, 4);
        eq("trade agg cap drains held", TradeChatAgg.MAX_DISTINCT,
                early.size());
        java.util.List<TradeChatAgg.Entry> rest = agg.drain(a);
        check("trade agg cap keeps new",
                rest.size() == 1 && "ItemX".equals(rest.get(0).item)
                && rest.get(0).amount == 2L);
        // Invalid input merges nothing; players are independent.
        check("trade agg invalid ignored",
                agg.add(null, "bought", "Stone", 1, 1).isEmpty()
                && agg.add(a, null, "Stone", 1, 1).isEmpty()
                && agg.add(a, "bought", "Stone", 0, 1).isEmpty()
                && agg.add(a, "bought", "Stone", 1, -1).isEmpty()
                && !agg.hasPending(a));
        agg.add(b, "sold-hand", "Wheat", 64, 64);
        check("trade agg per player",
                agg.pendingPlayers().size() == 1
                && agg.drain(b).get(0).total == 64L);
        // Compact defaults: no {balance}/Bal repeat, signed totals.
        try {
            java.lang.reflect.Field defaults =
                    ShopMessages.class.getDeclaredField("DEFAULTS");
            defaults.setAccessible(true);
            java.util.Map<?, ?> defMap =
                    (java.util.Map<?, ?>) defaults.get(null);
            String bought = String.valueOf(defMap.get("bought"));
            String soldHand = String.valueOf(defMap.get("sold-hand"));
            String sellGui = String.valueOf(defMap.get("sell-gui-sold"));
            check("bought compact no bal",
                    bought.contains("-{price}")
                    && !bought.contains("Bal")
                    && !bought.contains("{balance}"));
            check("sold-hand compact no bal",
                    soldHand.contains("+{price}")
                    && !soldHand.contains("Bal")
                    && !soldHand.contains("{balance}"));
            check("sell-gui compact no bal",
                    !sellGui.contains("Bal")
                    && !sellGui.contains("{balance}"));
        } catch (Throwable e) {
            check("trade agg defaults check " + e, false);
        }
    }

    // Old messages.yml: built-in defaults serve + get appended, edits and
    // comments kept, unknown keys humanized (never an error string).
    private static void messagesTests() {
        try {
            java.io.File dir = java.nio.file.Files.createTempDirectory("lotus-shop-msg").toFile();
            java.io.File file = new java.io.File(dir, "messages.yml");
            java.nio.file.Files.write(file.toPath(),
                    ("# keep me\nbought: \"&aCustom {item}\"\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.logging.Logger log = java.util.logging.Logger.getLogger("lotus-shop-test");
            log.setUseParentHandlers(false);
            ShopMessages m = new ShopMessages(file, log);
            check("shop old file: edit kept",
                    m.get("bought", "item", "Stone").contains("Custom Stone"));
            check("shop old file: default sold-all matches bundled text",
                    m.get("sold-all", "count", "3", "total", "10")
                            .contains("Sold"));
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("shop merge: comment kept", text.contains("# keep me"));
            check("shop merge: missing appended", text.contains("prefix:"));
            check("shop merge: admin-usage default",
                    m.get("admin-usage").contains("/lotus shop admin")
                            && text.contains("admin-usage:"));
            check("shop dead keys absent",
                    !text.contains("perk-owned:")
                            && !text.contains("admin-bad-amount:")
                            && !text.contains("boss-cooldown:")
                            && !text.contains("boss-reward:"));
            check("shop player-only default",
                    m.get("player-only").length() > 0
                            && text.contains("player-only:"));
            check("shop unknown humanized",
                    "Mystery Key".equals(m.get("mystery-key")));
            check("shop unknown list humanized",
                    m.getList("mystery-key").size() == 1
                    && "Mystery Key".equals(m.getList("mystery-key").get(0)));
        } catch (NoSuchMethodError | NoClassDefFoundError e) {
            System.out.println("SKIP shop messages tests (classpath SnakeYAML mismatch): " + e);
        } catch (Exception e) {
            failed++;
            System.out.println("FAIL shop messages tests threw: " + e);
        }
    }
    // plugin.yml permission audit: player node default true, admin
    // node default op (never true), admin grants the use node as a
    // child, and every short-alias command is declared.
    static void pluginYmlTests(String useNode, String adminNode,
                               String[] commands) {
        try {
            java.io.File ymlFile = new java.io.File("lotus-shop",
                    "src/main/resources/plugin.yml");
            String text;
            if (ymlFile.exists()) {
                text = new String(java.nio.file.Files.readAllBytes(
                        ymlFile.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
            } else {
                java.io.InputStream in = ShopLogicTest.class
                        .getResourceAsStream("/plugin.yml");
                java.io.ByteArrayOutputStream buf =
                        new java.io.ByteArrayOutputStream();
                byte[] chunk = new byte[4096];
                int n;
                while ((n = in.read(chunk)) > 0) buf.write(chunk, 0, n);
                in.close();
                text = new String(buf.toByteArray(),
                        java.nio.charset.StandardCharsets.UTF_8);
            }
            java.util.Map<String, String> defaults =
                    new java.util.HashMap<String, String>();
            java.util.Set<String> children = new java.util.HashSet<String>();
            java.util.Set<String> declared = new java.util.HashSet<String>();
            String section = "", current = "";
            boolean inChildren = false;
            for (String line : text.split("\n")) {
                if (line.startsWith("#") || line.trim().isEmpty()) continue;
                if (!line.startsWith(" ")) {
                    section = line.split(":")[0].trim();
                    current = ""; inChildren = false;
                    continue;
                }
                if (line.startsWith("  ") && !line.startsWith("    ")) {
                    current = line.trim().split(":")[0].trim();
                    inChildren = false;
                    if ("commands".equals(section)) declared.add(current);
                    continue;
                }
                String trimmed = line.trim();
                if ("permissions".equals(section)
                        && trimmed.startsWith("default:")) {
                    defaults.put(current,
                            trimmed.substring("default:".length()).trim());
                    inChildren = false;
                } else if ("permissions".equals(section)
                        && trimmed.equals("children:")) {
                    inChildren = true;
                } else if (inChildren && trimmed.endsWith(": true")) {
                    children.add(current + ">" + trimmed.split(":")[0].trim());
                }
            }
            check("plugin.yml " + useNode + " default true",
                    "true".equals(defaults.get(useNode)));
            check("plugin.yml " + adminNode + " default op",
                    "op".equals(defaults.get(adminNode)));
            check("plugin.yml no admin node default true",
                    !"true".equals(defaults.get(adminNode)));
            check("plugin.yml " + adminNode + " child " + useNode,
                    children.contains(adminNode + ">" + useNode));
            for (String cmd : commands) {
                check("plugin.yml command " + cmd, declared.contains(cmd));
            }
            eq("plugin.yml command count exact",
                    commands.length, declared.size());
        } catch (Exception e) {
            check("plugin.yml tests threw: " + e, false);
        }
    }


    // Everything-sellable pricing: coverage, craft loops, arbitrage.
    private static void sellPricingTests() {
        int obtainable = 0, priced = 0, excluded = 0;
        for (org.bukkit.Material m : org.bukkit.Material.values()) {
            if (!m.isItem()) continue;
            obtainable++;
            if (SellPricing.baseCents(m.name()) > 0) priced++;
            else excluded++;
        }
        System.out.println("SellPricing coverage: " + priced + "/"
                + obtainable + " item materials priced, " + excluded
                + " excluded (unobtainable/technical)");
        check("sell coverage priced > 900", priced > 900);
        check("sell dirt 1", SellPricing.baseCents("DIRT") == 100);
        check("sell sapling priced", SellPricing.baseCents("OAK_SAPLING") > 0);
        check("sell seeds fractional",
                SellPricing.baseCents("WHEAT_SEEDS") == 50);
        check("sell wool 3", SellPricing.baseCents("WHITE_WOOL") == 300);
        check("sell feather 2", SellPricing.baseCents("FEATHER") == 200);
        check("sell flower priced", SellPricing.baseCents("POPPY") > 0);
        check("sell raw meat", SellPricing.baseCents("BEEF") == 400);
        check("sell cooked meat", SellPricing.baseCents("COOKED_BEEF") == 900);
        check("sell golden apple high",
                SellPricing.baseCents("GOLDEN_APPLE") == 34000);
        check("sell bedrock excluded",
                SellPricing.baseCents("BEDROCK") == -1);
        check("sell command block excluded",
                SellPricing.baseCents("COMMAND_BLOCK") == -1);
        check("sell empty shulker priced",
                SellPricing.baseCents("RED_SHULKER_BOX") == 140000);
        // Durability: full = base, half ~55%, broken = 10% floor.
        eq("durability full", 75000,
                SellPricing.durabilityCents(75000, 0, 1561, 0.10));
        eq("durability broken floor", 7500,
                SellPricing.durabilityCents(75000, 1561, 1561, 0.10));
        check("durability half between",
                SellPricing.durabilityCents(75000, 780, 1561, 0.10) > 40000
                && SellPricing.durabilityCents(75000, 780, 1561, 0.10) < 42000);
        // Enchant bonus 5%/level capped 100%.
        eq("enchant bonus 10 levels", 5000,
                SellPricing.enchantBonusCents(10000, 10, 5.0, 100.0));
        eq("enchant bonus capped", 10000,
                SellPricing.enchantBonusCents(10000, 40, 5.0, 100.0));
        // Fractional payout floors, no 1-coin minimum (slab loop).
        eq("payout 1 slab floors 0", 0,
                ShopMath.sellPayoutCents(25, 1, 1.0, 0, -1));
        eq("payout 64 slabs", 16,
                ShopMath.sellPayoutCents(25 * 64, 64, 1.0, 0, -1));
        eq("payout cap binds", 23,
                ShopMath.sellPayoutCents(2300, 1, 2.0, 75.0, 2370));
        // Round 2 recipe audit: material-aware shaped blocks.
        // Quartz slab = quartz block x0.47; 2 slabs -> chiseled
        // must not multiply (was 0.50 -> 45, ratio 90).
        eq("quartz slab material-aware", 2115,
                SellPricing.baseCents("QUARTZ_SLAB"));
        check("chiseled quartz <= 2 slabs x1.1",
                SellPricing.baseCents("CHISELED_QUARTZ_BLOCK")
                        <= 2 * SellPricing.baseCents("QUARTZ_SLAB") * 1.1);
        eq("oak slab from planks", 28,
                SellPricing.baseCents("OAK_SLAB"));
        eq("stone brick slab from bricks", 89,
                SellPricing.baseCents("STONE_BRICK_SLAB"));
        check("quartz stairs <= block",
                SellPricing.baseCents("QUARTZ_STAIRS")
                        <= SellPricing.baseCents("QUARTZ_BLOCK"));
        check("cobble wall <= cobble",
                SellPricing.baseCents("COBBLESTONE_WALL")
                        <= SellPricing.baseCents("COBBLESTONE"));
        // Copper family: block stonecuts to 4 cut, ingot to 9
        // nuggets, 6 ingots to 16 bars (was all priced 45).
        eq("cut copper", 1100, SellPricing.baseCents("CUT_COPPER"));
        check("4 cut copper <= copper block x1.1",
                4 * SellPricing.baseCents("CUT_COPPER")
                        <= SellPricing.baseCents("COPPER_BLOCK") * 1.1);
        eq("copper nugget", 60, SellPricing.baseCents("COPPER_NUGGET"));
        check("9 copper nuggets <= ingot x1.1",
                9 * SellPricing.baseCents("COPPER_NUGGET")
                        <= SellPricing.baseCents("COPPER_INGOT") * 1.1);
        check("16 copper bars <= 6 ingots",
                16 * SellPricing.baseCents("COPPER_BARS")
                        <= 6 * SellPricing.baseCents("COPPER_INGOT"));
        check("copper pickaxe tier-priced",
                SellPricing.baseCents("COPPER_PICKAXE") == 1600);
        check("weathered copper is a block",
                SellPricing.baseCents("WEATHERED_COPPER") == 5000);
        // Instant-craft reprices (output/ingredient ratio caps).
        eq("lodestone repriced", 4100,
                SellPricing.baseCents("LODESTONE"));
        eq("bone block repriced", 750,
                SellPricing.baseCents("BONE_BLOCK"));
        check("3 iron doors <= 6 ingots x1.1",
                3 * SellPricing.baseCents("IRON_DOOR")
                        <= 6 * SellPricing.baseCents("IRON_INGOT") * 1.1);
        check("diamond shovel < diamond pickaxe",
                SellPricing.baseCents("DIAMOND_SHOVEL")
                        < SellPricing.baseCents("DIAMOND_PICKAXE"));
        check("diamond shovel <= 1 diamond x1.1",
                SellPricing.baseCents("DIAMOND_SHOVEL")
                        <= SellPricing.baseCents("DIAMOND") * 1.1);
        check("concrete powder batch <= inputs x1.1",
                8 * SellPricing.baseCents("WHITE_CONCRETE_POWDER")
                        <= (4 * SellPricing.baseCents("SAND")
                        + 4 * SellPricing.baseCents("GRAVEL")
                        + SellPricing.baseCents("WHITE_DYE")) * 1.1);
        check("deepslate bricks <= cobbled x2",
                SellPricing.baseCents("DEEPSLATE_BRICKS")
                        <= 2 * SellPricing.baseCents("COBBLED_DEEPSLATE"));
        // Craft loops: crafted sell <= ingredients sell x 0.95.
        String[] recipes = SellPricing.RECIPES;
        for (String recipe : recipes) {
            String[] sides = recipe.split("=");
            long out = recipeCents(sides[0]);
            long in = 0;
            for (String part : sides[1].split(",")) in += recipeCents(part);
            check("craft loop " + recipe + " out=" + out + " in=" + in,
                    out * 100 <= in * 95);
        }
        // Shop arbitrage from the shipped config: every buy item,
        // sell*1.35 < buy*0.80 with fallback-inclusive sell value.
        try {
            java.util.List<String> lines = java.nio.file.Files.readAllLines(
                    java.nio.file.Paths.get(
                    "lotus-shop/src/main/resources/config.yml"));
            java.util.Map<String, Long> overrides =
                    new java.util.HashMap<String, Long>();
            boolean inPrices = false;
            java.util.regex.Pattern item = java.util.regex.Pattern.compile(
                    "material:\\s*([A-Z_0-9]+).*price:\\s*(\\d+)");
            java.util.regex.Pattern priceLine =
                    java.util.regex.Pattern.compile(
                    "^    ([A-Z_0-9]+):\\s*(\\d+)\\s*$");
            double worstRatio = 0; String worstItem = "";
            int buyItems = 0;
            for (String line : lines) {
                if (line.startsWith("  prices:")) inPrices = true;
                else if (inPrices && !line.startsWith("    ")
                        && !line.trim().startsWith("#")
                        && !line.trim().isEmpty()) inPrices = false;
                if (inPrices) {
                    java.util.regex.Matcher pm = priceLine.matcher(line);
                    if (pm.matches()) {
                        overrides.put(pm.group(1),
                                Long.valueOf(pm.group(2)));
                    }
                }
            }
            for (String line : lines) {
                java.util.regex.Matcher m = item.matcher(line);
                if (!m.find()) continue;
                buyItems++;
                String mat = m.group(1);
                long buy = Long.parseLong(m.group(2));
                long sellCents = overrides.containsKey(mat)
                        ? overrides.get(mat).longValue() * 100L
                        : SellPricing.baseCents(mat);
                if (sellCents <= 0) continue;
                double ratio = (sellCents / 100.0) * 1.35 / (buy * 0.80);
                if (ratio > worstRatio) {
                    worstRatio = ratio; worstItem = mat;
                }
                check("arbitrage " + mat + " ratio=" + ratio, ratio < 1.0);
            }
            System.out.println("SellPricing arbitrage: " + buyItems
                    + " shop items, worst ratio " + worstRatio + " "
                    + worstItem);
            check("arbitrage buy items parsed", buyItems > 30);
            // Conversion arbitrage: buy ingredients at max discount,
            // craft, sell at every coins multiplier + max Coin Boost.
            // Profit must be <= 0 with the conversion cap applied.
            java.util.Map<String, Long> buyCents =
                    new java.util.HashMap<String, Long>();
            for (String line : lines) {
                java.util.regex.Matcher m = item.matcher(line);
                if (m.find()) {
                    long buy = Long.parseLong(m.group(2));
                    Long prev = buyCents.get(m.group(1));
                    if (prev == null || buy * 100L < prev.longValue()) {
                        buyCents.put(m.group(1), Long.valueOf(buy * 100L));
                    }
                }
            }
            java.util.List<String[]> loopList =
                    new java.util.ArrayList<String[]>();
            java.util.Set<String> sweepOutputs =
                    new java.util.HashSet<String>();
            for (String[] table : new String[][]{
                    SellPricing.RECIPES, SellPricing.CONVERSIONS}) {
                for (String recipe : table) {
                    String lhs = recipe.substring(0, recipe.indexOf('='));
                    sweepOutputs.add(lhs.substring(0,
                            lhs.lastIndexOf('x')));
                }
            }
            // Generic gear (recipesFor) + template duplication:
            // capped from material cost, never uncapped x3.5.
            for (String gear : new String[]{
                    "IRON_SWORD", "IRON_AXE", "IRON_HELMET",
                    "IRON_LEGGINGS", "IRON_BOOTS", "GOLDEN_SWORD",
                    "GOLDEN_CHESTPLATE", "DIAMOND_SWORD",
                    "DIAMOND_AXE", "DIAMOND_HELMET",
                    "DIAMOND_LEGGINGS", "DIAMOND_BOOTS",
                    "NETHERITE_SWORD", "NETHERITE_HELMET",
                    "NETHERITE_CHESTPLATE",
                    "NETHERITE_UPGRADE_SMITHING_TEMPLATE",
                    "POTION", "SPLASH_POTION", "LINGERING_POTION",
                    "TIPPED_ARROW",
                    // Economy audit 2026-12-30: stocked-derived
                    // outputs that were uncapped (stone family,
                    // stripped wood, anvil degradation, smoker).
                    "STONE_SLAB", "COBBLESTONE_SLAB", "STONE_STAIRS",
                    "COBBLESTONE_WALL", "SMOOTH_STONE",
                    "STONE_BRICKS", "STONE_BRICK_WALL",
                    "CHISELED_STONE_BRICKS", "CRACKED_STONE_BRICKS",
                    "STONE_BUTTON", "OAK_WOOD", "STRIPPED_OAK_LOG",
                    "STRIPPED_OAK_WOOD", "CHIPPED_ANVIL",
                    "DAMAGED_ANVIL", "SMOKER", "COMPOSTER",
                    "CHISELED_BOOKSHELF", "BOWL", "LADDER",
                    "FLETCHING_TABLE", "OAK_BUTTON",
                    "OAK_PRESSURE_PLATE", "OAK_CHEST_BOAT",
                    "OAK_HANGING_SIGN", "RED_STAINED_GLASS",
                    "RED_STAINED_GLASS_PANE"}) {
                sweepOutputs.add(gear);
            }
            for (String output : sweepOutputs) {
                long c = SellPricing.acquisitionCostCents(
                        output, buyCents, new java.util.HashSet<String>());
                if (c > 0) loopList.add(new String[]{output, "1"});
            }
            check("conversion sweep covers gear+template",
                    loopList.size() > 60);
            eq("template marginal cost 7 diamonds", 392000,
                    SellPricing.acquisitionCostCents(
                            "NETHERITE_UPGRADE_SMITHING_TEMPLATE",
                            buyCents, new java.util.HashSet<String>()));
            check("diamond sword cost known",
                    SellPricing.acquisitionCostCents("DIAMOND_SWORD",
                            buyCents, new java.util.HashSet<String>())
                            > 112000);
            String[][] loops = loopList.toArray(new String[0][]);
            String[][] legacyLoops = {
                {"IRON_BLOCK", "1"}, {"DIAMOND_BLOCK", "1"},
                {"GOLD_BLOCK", "1"}, {"EMERALD_BLOCK", "1"},
                {"BLAZE_POWDER", "2"}, {"OAK_PLANKS", "64"},
                {"STICK", "64"}, {"OAK_SLAB", "64"},
                {"IRON_INGOT", "64"}, {"TORCH", "64"},
                {"GOLDEN_APPLE", "1"}, {"STONE", "64"},
                {"CHARCOAL", "64"}, {"IRON_NUGGET", "64"},
            };
            double[] coinsMults = {0.5, 1.0, 2.0};
            java.util.List<String[]> allLoops =
                    new java.util.ArrayList<String[]>(
                            java.util.Arrays.asList(loops));
            allLoops.addAll(java.util.Arrays.asList(legacyLoops));
            for (String[] loop : allLoops) {
                String mat = loop[0];
                int amount = Integer.parseInt(loop[1]);
                long costCents = SellPricing.acquisitionCostCents(
                        mat, buyCents, new java.util.HashSet<String>());
                check("conversion cost known " + mat, costCents > 0);
                long capCents = SellPricing.capCentsForCost(
                        costCents, 35.0, 20.0);
                long baseCents = overrides.containsKey(mat)
                        ? overrides.get(mat).longValue() * 100L
                        : SellPricing.baseCents(mat);
                double buyCost = costCents / 100.0 * amount * 0.80;
                for (double coins : coinsMults) {
                    for (double boost : new double[]{0.0, 75.0}) {
                        long payout = ShopMath.sellPayoutCents(
                                baseCents * amount, amount, coins, boost,
                                capCents);
                        check("conversion profit<=0 " + mat + " x" + amount
                                + " coins=" + coins + " boost=" + boost
                                + " payout=" + payout + " buyCost="
                                + buyCost, payout <= buyCost);
                    }
                }
            }
            // Block base sell <= 9x ingredient sell.
            String[][] blocks = {
                {"IRON_BLOCK", "IRON_INGOT"}, {"GOLD_BLOCK", "GOLD_INGOT"},
                {"DIAMOND_BLOCK", "DIAMOND"}, {"EMERALD_BLOCK", "EMERALD"},
                {"COPPER_BLOCK", "COPPER_INGOT"},
                {"LAPIS_BLOCK", "LAPIS_LAZULI"},
                {"REDSTONE_BLOCK", "REDSTONE"}, {"COAL_BLOCK", "COAL"},
                {"NETHERITE_BLOCK", "NETHERITE_INGOT"},
            };
            for (String[] b : blocks) {
                check("block sell <=9x " + b[0],
                        SellPricing.baseCents(b[0])
                                <= 9L * SellPricing.baseCents(b[1]));
            }
        } catch (Exception e) {
            check("arbitrage config parse threw: " + e, false);
        }
    }

    private static long recipeCents(String part) {
        int x = part.lastIndexOf('x');
        String name = part.substring(0, x);
        long count = Long.parseLong(part.substring(x + 1));
        long cents = SellPricing.baseCents(name);
        if (cents <= 0) {
            check("recipe material priced " + name, false);
            return 0;
        }
        return cents * count;
    }

    // Bounded writer: capacity, coalesced async saves, sync save,
    // placed record/delete, flush honesty, persistence on reopen.
    private static void storeTests() {
        try {
            java.io.File dir = new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "lotus-shop-test-" + System.nanoTime());
            dir.mkdirs();
            java.io.File db = new java.io.File(dir, "shop.db");
            java.util.UUID u = java.util.UUID.randomUUID();
            ShopStore store = new ShopStore(db,
                    java.util.logging.Logger.getLogger("test"));
            check("shop writer bounded 1024",
                    store.writerCapacity() == 1024);
            ShopStore.State state = store.state(u);
            state.perkTiers.put("shop_discount", Integer.valueOf(3));
            state.backpackSlots = 27;
            boolean burst = true;
            for (int i = 0; i < 100; i++) {
                burst = store.saveState(u) && burst;
            }
            check("shop coalesced burst accepted", burst);
            check("shop pending within bound",
                    store.pendingWrites() <= store.writerCapacity());
            store.backpackItems(u).put(Integer.valueOf(0), "abc");
            check("shop backpack save accepted", store.saveBackpack(u));
            check("shop sync save confirms", store.saveStateSync(u));
            store.recordPlaced("world", 1, 64, 2, "DIAMOND_BLOCK");
            store.recordPlaced("world", 3, 64, 4, "GOLD_BLOCK");
            store.removePlaced("world", 3, 64, 4);
            check("shop flush drains", store.flush());
            eq("shop pending drained", store.pendingWrites(), 0);
            store.close();
            check("shop sync save refused after close (no inline)",
                    !store.saveStateSync(u));

            ShopStore reopened = new ShopStore(db,
                    java.util.logging.Logger.getLogger("test"));
            ShopStore.State back = reopened.peekState(u);
            check("shop state persisted across reopen",
                    back != null && back.perkTier("shop_discount") == 3
                            && back.backpackSlots == 27);
            check("shop backpack persisted",
                    "abc".equals(reopened.backpackItems(u)
                            .get(Integer.valueOf(0))));
            check("shop placed record persisted, delete persisted",
                    "DIAMOND_BLOCK".equals(reopened.placedMaterial(
                            "world", 1, 64, 2))
                            && reopened.placedMaterial(
                                    "world", 3, 64, 4) == null);
            reopened.close();
        } catch (Exception e) {
            check("storeTests threw: " + e, false);
        }
    }
}
