package io.github.ik4w4.lotus.enchants;

import java.util.EnumMap;
import java.util.Map;

/** Pure-logic tests, main harness (no JUnit download needed). */
public final class EnchantsLogicTest {
    static int pass = 0, fail = 0;
    static void eq(String name, long got, long want) {
        if (got == want) { pass++; }
        else { fail++; System.out.println("FAIL " + name + " got=" + got + " want=" + want); }
    }
    static void ok(String name, boolean cond) {
        if (cond) { pass++; }
        else { fail++; System.out.println("FAIL " + name); }
    }
    static void eqs(String name, String got, String want) {
        if (want == null ? got == null : want.equals(got)) { pass++; }
        else { fail++; System.out.println("FAIL " + name + " got=" + got + " want=" + want); }
    }
    static void eqd(String name, double got, double want) {
        if (Math.abs(got - want) < 0.0001) { pass++; }
        else { fail++; System.out.println("FAIL " + name + " got=" + got + " want=" + want); }
    }

    public static void main(String[] args) {
        // Descriptions carry no "+%" shorthand typo.
        for (EnchantDef def : EnchantDef.values()) {
            ok("description no +% " + def.id,
                    !def.description.contains("+%")
                            && !def.description.contains("-%"));
        }
        // SkyBlock lore width: no line over 32 visible chars.
        for (EnchantDef def : EnchantDef.values()) {
            ok("desc short " + def.id,
                    EnchantLore.visibleLength(def.description)
                            <= EnchantLore.MAX_WIDTH);
            for (int tier = 1; tier <= def.maxTier; tier++) {
                String eff = EnchantLore.effect(def,
                        EnchantMath.effectValue(def, tier,
                                def.defaultStrength),
                        EnchantLore.defaultExtra(def));
                boolean fits = true;
                for (String w : EnchantLore.wrap(eff)) {
                    if (EnchantLore.visibleLength(w)
                            > EnchantLore.MAX_WIDTH) fits = false;
                }
                ok("effect fits " + def.id + " " + tier, fits);
                ok("effect plain " + def.id + " " + tier,
                        !eff.contains("dmg") && !eff.contains("dup")
                        && !eff.contains("/piece")
                        && !eff.contains(" HP"));
            }
            ok("footer fits " + def.id,
                    EnchantLore.visibleLength(
                            EnchantLore.footer(def, "Ultimate"))
                            <= EnchantLore.MAX_WIDTH);
        }
        for (String line : EnchantLore.wrap(
                "&7Bonus damage per tier for every target here")) {
            ok("wrap width", EnchantLore.visibleLength(line)
                    <= EnchantLore.MAX_WIDTH);
            ok("wrap colour kept", line.startsWith("&7"));
        }
        // Ultimate slot separate: 8 normal full, ultimate still fits.
        {
            java.util.Map<EnchantDef, Integer> full =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            EnchantDef[] normals = {EnchantDef.LIFESTEAL,
                    EnchantDef.CRITICAL, EnchantDef.FIRST_STRIKE,
                    EnchantDef.GIANT_KILLER, EnchantDef.EXECUTE,
                    EnchantDef.THUNDERLORD, EnchantDef.EXPERIENCE,
                    EnchantDef.SCAVENGER};
            for (EnchantDef d : normals) full.put(d, 1);
            ok("normal full blocks normal",
                    EnchantMath.slotFull(full, EnchantDef.VENOM, 8));
            ok("ultimate fits past normal cap",
                    !EnchantMath.slotFull(full, EnchantDef.COMBO, 8));
            full.put(EnchantDef.COMBO, 1);
            ok("second ultimate blocked",
                    EnchantMath.slotFull(full, EnchantDef.SWARM, 8));
            java.util.Map<EnchantDef, Integer> add =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            add.put(EnchantDef.SWARM, 1);
            java.util.Map<EnchantDef, Integer> base8 =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            for (EnchantDef d : normals) base8.put(d, 1);
            ok("anvil ultimate past normal cap",
                    EnchantMath.merge(base8, add, 8) != null);
            add.clear(); add.put(EnchantDef.VENOM, 1);
            ok("anvil normal past cap refused",
                    EnchantMath.merge(base8, add, 8) == null);
        }
        // Catalogue: 28 enchants, normal I-V, ultimate I-III.
        eq("enchant count", EnchantDef.values().length, 28);
        // Fortune/Looting clone guard: containers never clone.
        ok("duplicable diamond", EnchantMath.duplicableDropMaterial("DIAMOND"));
        ok("not duplicable shulker",
                !EnchantMath.duplicableDropMaterial("PURPLE_SHULKER_BOX"));
        ok("not duplicable bundle",
                !EnchantMath.duplicableDropMaterial("BUNDLE"));
        ok("not duplicable null",
                !EnchantMath.duplicableDropMaterial(null));
        int ultimates = 0;
        for (EnchantDef def : EnchantDef.values()) {
            if (def.isUltimate()) ultimates++;
        }
        eq("ultimate count", ultimates, 10);
        ok("wisdom ultimate", EnchantDef.WISDOM.isUltimate()
                && EnchantDef.WISDOM.maxTier == 3);
        ok("combo ultimate", EnchantDef.COMBO.isUltimate()
                && EnchantDef.COMBO.maxTier == 3);
        ok("ofa conflicts all", EnchantDef.ONE_FOR_ALL
                .conflictsWith(EnchantDef.LIFESTEAL)
                && EnchantDef.LIFESTEAL.conflictsWith(EnchantDef.ONE_FOR_ALL));
        ok("ultimates conflict", EnchantDef.CHIMERA
                .conflictsWith(EnchantDef.SWARM));
        ok("merge ofa refused", EnchantMath.merge(
                EnchantMath.parse("one_for_all:1"),
                EnchantMath.parse("lifesteal:1"), 8) == null);
        ok("merge onto ofa refused", EnchantMath.merge(
                EnchantMath.parse("lifesteal:1"),
                EnchantMath.parse("one_for_all:1"), 8) == null);
        ok("merge two ultimates refused", EnchantMath.merge(
                EnchantMath.parse("soul_eater:1"),
                EnchantMath.parse("combo:1"), 8) == null);
        eq("soul eater max tier", EnchantDef.SOUL_EATER.maxTier, 3);
        ok("soul eater ultimate", EnchantDef.SOUL_EATER.isUltimate());
        ok("telekinesis removed", EnchantDef.byId("telekinesis") == null);
        ok("magnet removed", EnchantDef.byId("magnet") == null);
        ok("bank removed", EnchantDef.byId("bank") == null);
        eq("thorns max tier", EnchantDef.THORNS_PLUS.maxTier, 5);
        ok("thorns legendary",
                EnchantDef.THORNS_PLUS.rarity == EnchantDef.Rarity.LEGENDARY);
        eq("replenish single tier", EnchantDef.REPLENISH.maxTier, 1);
        for (EnchantDef def : EnchantDef.values()) {
            ok("tier range " + def.id, def.maxTier >= 1 && def.maxTier <= 5);
            ok("lookup " + def.id, EnchantDef.byId(def.id) == def);
            ok("lookup display " + def.id, EnchantDef.byId(def.display) == def);
        }
        ok("lookup plus", EnchantDef.byId("looting+") == EnchantDef.LOOTING_PLUS);
        ok("lookup spaces", EnchantDef.byId("first strike") == EnchantDef.FIRST_STRIKE);
        ok("lookup unknown", EnchantDef.byId("nope") == null);
        ok("lookup null", EnchantDef.byId(null) == null);

        // Conflicts are symmetric; one ultimate per item.
        ok("conflict first/execute", EnchantDef.FIRST_STRIKE.conflictsWith(EnchantDef.EXECUTE));
        ok("conflict execute/first", EnchantDef.EXECUTE.conflictsWith(EnchantDef.FIRST_STRIKE));
        ok("conflict lifesteal/venom", EnchantDef.LIFESTEAL.conflictsWith(EnchantDef.VENOM));
        ok("conflict critical/combo", EnchantDef.CRITICAL.conflictsWith(EnchantDef.COMBO));
        ok("no self conflict", !EnchantDef.LIFESTEAL.conflictsWith(EnchantDef.LIFESTEAL));
        ok("no false conflict", !EnchantDef.LIFESTEAL.conflictsWith(EnchantDef.CRITICAL));

        // Prices: triangular tier multiplier on rarity base.
        eq("triangular 1", EnchantMath.triangular(1), 1);
        eq("triangular 5", EnchantMath.triangular(5), 15);
        eq("rare I coins", EnchantMath.coinCost(2000, 1, 1.0), 2000);
        eq("rare V coins", EnchantMath.coinCost(2000, 5, 1.0), 30000);
        eq("ultimate III coins", EnchantMath.coinCost(10000, 3, 1.0), 60000);
        eq("cost multiplier", EnchantMath.coinCost(2000, 1, 0.5), 1000);
        eq("cost multiplier NaN", EnchantMath.coinCost(2000, 1, Double.NaN), 2000);
        eq("free stays free", EnchantMath.coinCost(0, 5, 1.0), 0);
        eq("rare I xp", EnchantMath.xpLevelCost(7, 1), 7);
        eq("rare V xp", EnchantMath.xpLevelCost(7, 5), 35);
        eq("total rare V coins", EnchantMath.totalCoinCost(2000, 5, 1.0), 70000);
        eq("total rare V xp", EnchantMath.totalXpLevelCost(7, 5), 105);

        // Refund: partial, capped at 90, never a profit loop.
        eq("refund 50%", EnchantMath.refund(70000, 50), 35000);
        eq("refund cap 90", EnchantMath.refund(1000, 100), 900);
        eq("refund zero", EnchantMath.refund(1000, 0), 0);
        ok("buy-remove no profit",
                EnchantMath.refund(EnchantMath.totalCoinCost(2000, 5, 1.0), 90)
                        < EnchantMath.totalCoinCost(2000, 5, 1.0));

        // Applies by material name.
        ok("sword weapon", EnchantMath.appliesTo(EnchantDef.LIFESTEAL, "DIAMOND_SWORD"));
        ok("axe weapon", EnchantMath.appliesTo(EnchantDef.LIFESTEAL, "NETHERITE_AXE"));
        ok("pickaxe not weapon", !EnchantMath.appliesTo(EnchantDef.LIFESTEAL, "DIAMOND_PICKAXE"));
        ok("pickaxe tool", EnchantMath.appliesTo(EnchantDef.FORTUNE_SOUL, "DIAMOND_PICKAXE"));
        ok("hoe replenish", EnchantMath.appliesTo(EnchantDef.REPLENISH, "IRON_HOE"));
        ok("sword not replenish", !EnchantMath.appliesTo(EnchantDef.REPLENISH, "IRON_SWORD"));
        ok("boots feather", EnchantMath.appliesTo(EnchantDef.FEATHER_FALLING_PLUS, "DIAMOND_BOOTS"));
        ok("helmet not feather", !EnchantMath.appliesTo(EnchantDef.FEATHER_FALLING_PLUS, "DIAMOND_HELMET"));
        ok("chestplate growth", EnchantMath.appliesTo(EnchantDef.GROWTH, "DIAMOND_CHESTPLATE"));
        ok("elytra armor", EnchantMath.appliesTo(EnchantDef.GROWTH, "ELYTRA"));
        ok("thorns chestplate", EnchantMath.appliesTo(EnchantDef.THORNS_PLUS, "DIAMOND_CHESTPLATE"));
        ok("thorns helmet", EnchantMath.appliesTo(EnchantDef.THORNS_PLUS, "DIAMOND_HELMET"));
        ok("thorns not sword", !EnchantMath.appliesTo(EnchantDef.THORNS_PLUS, "DIAMOND_SWORD"));
        ok("bow no enchants", !EnchantMath.hasApplicableEnchant("BOW"));
        ok("mace weapon", EnchantMath.appliesTo(EnchantDef.LIFESTEAL, "MACE"));
        ok("spear weapon", EnchantMath.appliesTo(EnchantDef.LIFESTEAL, "DIAMOND_SPEAR"));
        eqs("mace gear type", EnchantMath.gearTypeName("MACE"), "MACE");
        eqs("spear gear type", EnchantMath.gearTypeName("DIAMOND_SPEAR"), "SPEAR");
        ok("sword has enchants", EnchantMath.hasApplicableEnchant("DIAMOND_SWORD"));
        ok("dirt no enchants", !EnchantMath.hasApplicableEnchant("DIRT"));
        ok("experience tool", EnchantMath.appliesTo(EnchantDef.EXPERIENCE, "IRON_SHOVEL"));

        // PDC format round-trip + hostile input.
        Map<EnchantDef, Integer> set = new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        set.put(EnchantDef.CRITICAL, 2);
        set.put(EnchantDef.LIFESTEAL, 3);
        eqs("serialize catalogue order", EnchantMath.serialize(set), "lifesteal:3,critical:2");
        ok("parse round trip", EnchantMath.parse("lifesteal:3,critical:2").equals(set));
        eq("parse clamps tier", EnchantMath.parse("lifesteal:99").get(EnchantDef.LIFESTEAL), 5);
        ok("parse drops unknown", EnchantMath.parse("nope:3").isEmpty());
        ok("parse drops malformed", EnchantMath.parse("lifesteal,critical:x,:2").isEmpty());
        ok("parse drops zero", EnchantMath.parse("lifesteal:0").isEmpty());
        ok("parse null", EnchantMath.parse(null).isEmpty());
        eq("parse keeps higher", EnchantMath.parse("lifesteal:2,lifesteal:4").get(EnchantDef.LIFESTEAL), 4);

        // Anvil merge: higher tier wins, conflicts refuse, limit holds.
        Map<EnchantDef, Integer> base = EnchantMath.parse("lifesteal:3");
        Map<EnchantDef, Integer> merged =
                EnchantMath.merge(base, EnchantMath.parse("critical:2"), 8);
        ok("merge adds", merged != null && merged.size() == 2);
        merged = EnchantMath.merge(base, EnchantMath.parse("lifesteal:5"), 8);
        eq("merge upgrades", merged.get(EnchantDef.LIFESTEAL), 5);
        merged = EnchantMath.merge(EnchantMath.parse("lifesteal:5"),
                EnchantMath.parse("lifesteal:3"), 8);
        eq("merge keeps higher", merged.get(EnchantDef.LIFESTEAL), 5);
        ok("merge conflict refused",
                EnchantMath.merge(base, EnchantMath.parse("venom:2"), 8) == null);
        ok("merge over limit refused",
                EnchantMath.merge(base, EnchantMath.parse("critical:2"), 1) == null);
        ok("merge empty add", EnchantMath.merge(base, null, 8).equals(base));
        // Full-or-cancel: a partial merge eats the skipped enchant,
        // so any add enchant that cannot survive refuses the whole
        // merge even when another enchant would have applied.
        ok("merge partial conflict refused", EnchantMath.merge(base,
                EnchantMath.parse("venom:2,critical:2"), 8) == null);
        ok("merge partial over-limit refused", EnchantMath.merge(
                EnchantMath.parse("lifesteal:1,critical:1,execute:1,"
                        + "giant_killer:1,thunderlord:1,experience:1,"
                        + "scavenger:1"),
                EnchantMath.parse("combo:1,soul_eater:1"), 8) == null);
        ok("merge partial ultimate refused", EnchantMath.merge(
                EnchantMath.parse("combo:1"),
                EnchantMath.parse("soul_eater:1,critical:2"), 8) == null);
        ok("merge identical full", EnchantMath.merge(base,
                EnchantMath.parse("lifesteal:3"), 8).equals(base));
        ok("merge lower tier already present", EnchantMath.merge(
                EnchantMath.parse("lifesteal:5"),
                EnchantMath.parse("lifesteal:3,critical:2"), 8) != null);

        // Effect formulas.
        eqd("lifesteal heal", EnchantMath.lifestealHeal(20, 5, 0.5, 4.0), 0.5);
        eqd("lifesteal cap", EnchantMath.lifestealHeal(1000, 5, 0.5, 4.0), 4.0);
        eqd("execute full hp", EnchantMath.executeBonusPercent(1.0, 5, 8.0), 0);
        eqd("execute half hp", EnchantMath.executeBonusPercent(0.5, 5, 8.0), 20.0);
        eqd("execute zero hp", EnchantMath.executeBonusPercent(0.0, 5, 8.0), 40.0);
        eqd("giant killer none", EnchantMath.giantKillerBonusPercent(20, 20, 5, 0.25, 100), 0);
        eqd("giant killer double hp", EnchantMath.giantKillerBonusPercent(20, 40, 5, 0.25, 100), 100.0);
        eqd("combo bonus", EnchantMath.comboBonusPercent(10, 5, 2.0), 100.0);
        eqd("soul eater bonus", EnchantMath.soulEaterBonus(100, 3, 10.0, 40), 30.0);
        eqd("soul eater cap", EnchantMath.soulEaterBonus(1000, 3, 10.0, 40), 40.0);
        eqd("protection total", EnchantMath.protectionReductionPercent(20, 1.5, 60), 30.0);
        eqd("protection cap", EnchantMath.protectionReductionPercent(100, 1.5, 60), 60.0);
        // Thorns+: 1%/tier/piece, total cap 25 (full V set = 20%).
        eqd("thorns one piece V", EnchantMath.thornsReflectPercent(5, 1.0, 25), 5.0);
        eqd("thorns full set V", EnchantMath.thornsReflectPercent(20, 1.0, 25), 20.0);
        eqd("thorns capped", EnchantMath.thornsReflectPercent(20, 5.0, 25), 25.0);
        eqd("thorns reflect damage", EnchantMath.thornsReflectDamage(10, 20, 1.0, 25), 2.0);
        eqd("thorns reflect capped damage", EnchantMath.thornsReflectDamage(10, 20, 5.0, 25), 2.5);
        eqd("thorns none", EnchantMath.thornsReflectDamage(10, 0, 1.0, 25), 0.0);
        eq("sugar amp I", EnchantMath.sugarRushAmplifier(1), 0);
        eq("sugar amp III", EnchantMath.sugarRushAmplifier(3), 1);
        eq("sugar amp V", EnchantMath.sugarRushAmplifier(5), 2);
        // Depth Strider+ smooth per-tick push (water-lag fix):
        // perTick^20 == old once-a-second factor 1+6*tier/100.
        for (int tier = 1; tier <= 5; tier++) {
            double perTick = EnchantMath.depthStriderFactorPerTick(
                    6.0, tier);
            ok("depth per-tick compounds tier " + tier,
                    Math.abs(Math.pow(perTick, 20)
                            - (1.0 + 6.0 * tier / 100.0)) < 1e-12);
        }
        ok("depth per-tick V small",
                EnchantMath.depthStriderFactorPerTick(6.0, 5) > 1.013
                        && EnchantMath.depthStriderFactorPerTick(6.0, 5)
                                < 1.014);
        ok("depth per-tick zero tier",
                EnchantMath.depthStriderFactorPerTick(6.0, 0) == 1.0);
        eqs("roman 3", EnchantMath.roman(3), "III");
        eqs("roman 5", EnchantMath.roman(5), "V");

        // ---- Fall cap: max 75% total, never immunity ----
        // Feather Falling+ exact tiers at default strength 10.
        eqd("feather I", EnchantMath.featherFallingPercent(1, 10.0), 10.0);
        eqd("feather II", EnchantMath.featherFallingPercent(2, 10.0), 20.0);
        eqd("feather III", EnchantMath.featherFallingPercent(3, 10.0), 30.0);
        eqd("feather IV", EnchantMath.featherFallingPercent(4, 10.0), 40.0);
        eqd("feather V", EnchantMath.featherFallingPercent(5, 10.0), 50.0);
        eqd("feather none", EnchantMath.featherFallingPercent(0, 10.0), 0.0);
        eqd("feather strength capped", EnchantMath.featherFallingPercent(5, 30.0), 75.0);
        // Building buff max 30, Fall Guard tiers 50/75/100.
        eqd("fall guard III alone capped",
                EnchantMath.combinedFallReductionPercent(0, 0, 100), 75.0);
        eqd("fall guard II alone",
                EnchantMath.combinedFallReductionPercent(0, 0, 75), 75.0);
        eqd("building alone",
                EnchantMath.combinedFallReductionPercent(0, 30, 0), 30.0);
        eqd("feather V + building capped",
                EnchantMath.combinedFallReductionPercent(50, 30, 0), 65.0);
        eqd("feather V + fall guard I capped",
                EnchantMath.combinedFallReductionPercent(50, 0, 50), 75.0);
        eqd("all three max capped",
                EnchantMath.combinedFallReductionPercent(50, 30, 100), 75.0);
        eqd("small combo multiplicative",
                EnchantMath.combinedFallReductionPercent(10, 10, 0), 19.0);
        eqd("configured lower cap",
                EnchantMath.combinedFallReductionPercent(50, 30, 100, 50), 50.0);
        eqd("configured cap above 75 clamped",
                EnchantMath.combinedFallReductionPercent(50, 30, 100, 100), 75.0);
        eqd("fall damage floor 25%",
                EnchantMath.fallDamageAfter(20, 50, 30, 100, 75), 5.0);
        eqd("fall damage no sources",
                EnchantMath.fallDamageAfter(20, 0, 0, 0, 75), 20.0);
        eqd("fall floor helper", EnchantMath.fallDamageFloor(20, 75), 5.0);
        ok("fall never zero",
                EnchantMath.fallDamageAfter(1, 75, 100, 100, 75) > 0);

        // Validation + text helpers.
        eq("clampInt", EnchantsValidate.clampInt(99, 0, 75), 75);
        ok("clampDouble NaN", EnchantsValidate.clampDouble(Double.NaN, 0, 75, 75) == 75);
        eq("parseBounded ok", EnchantsValidate.parseBounded("3", 1, 5), 3);
        eq("parseBounded bad", EnchantsValidate.parseBounded("x", 1, 5), -1);
        eqs("hex colour", EnchantsText.color("&#FF8800Hi"),
                "§x§f§f§8§8§0§0Hi");
        eqs("strip colours", EnchantsText.strip(EnchantsText.color("&4&l✦ Test")),
                "✦ Test");
        ok("legacy rendered lore line", EnchantItems.isRenderedLine("§c✦ Lifesteal III"));
        ok("foreign lore line", !EnchantItems.isRenderedLine("§7A fine sword"));
        ok("grouped lore no bullet", !EnchantItems.isRenderedLine("§9Lifesteal III§7, §9Critical II"));
        eqs("gui trim number", EnchantsGui.trimNumber(50.0), "50");
        eqs("gui trim decimal", EnchantsGui.trimNumber(12.50), "12.5");
        eqs("gui pretty", EnchantsGui.pretty("DIAMOND_SWORD"), "Diamond Sword");

        // GUI tabs: default matches hand item, counts are exact.
        ok("tab sword weapon", EnchantsGui.defaultTab("DIAMOND_SWORD") == EnchantsGui.Tab.WEAPON);
        ok("tab axe weapon", EnchantsGui.defaultTab("NETHERITE_AXE") == EnchantsGui.Tab.WEAPON);
        ok("tab pickaxe tool", EnchantsGui.defaultTab("DIAMOND_PICKAXE") == EnchantsGui.Tab.TOOL);
        ok("tab hoe tool", EnchantsGui.defaultTab("IRON_HOE") == EnchantsGui.Tab.TOOL);
        ok("tab boots armor", EnchantsGui.defaultTab("DIAMOND_BOOTS") == EnchantsGui.Tab.ARMOR);
        ok("tab bow weapon", EnchantsGui.defaultTab("BOW") == EnchantsGui.Tab.WEAPON);
        // Sword: 9 normal weapon + experience = 10; 7 ultimates.
        eq("sword weapon tab", EnchantsGui.countInTab(EnchantsGui.Tab.WEAPON, "DIAMOND_SWORD"), 10);
        eq("sword tool tab", EnchantsGui.countInTab(EnchantsGui.Tab.TOOL, "DIAMOND_SWORD"), 1);
        eq("sword armor tab", EnchantsGui.countInTab(EnchantsGui.Tab.ARMOR, "DIAMOND_SWORD"), 0);
        eq("sword ultimate tab", EnchantsGui.countInTab(EnchantsGui.Tab.ULTIMATE, "DIAMOND_SWORD"), 7);
        eq("pickaxe tool tab", EnchantsGui.countInTab(EnchantsGui.Tab.TOOL, "DIAMOND_PICKAXE"), 2); // fortune+experience
        eq("hoe tool tab", EnchantsGui.countInTab(EnchantsGui.Tab.TOOL, "IRON_HOE"), 2); // experience+replenish
        eq("boots armor tab", EnchantsGui.countInTab(EnchantsGui.Tab.ARMOR, "DIAMOND_BOOTS"), 6); // normal only
        eq("chestplate armor tab", EnchantsGui.countInTab(EnchantsGui.Tab.ARMOR, "DIAMOND_CHESTPLATE"), 3); // growth/prot/thorns only
        eq("chestplate ultimate tab", EnchantsGui.countInTab(EnchantsGui.Tab.ULTIMATE, "DIAMOND_CHESTPLATE"), 3);
        // Empty tab: no Ultimate applies to a pickaxe (empty card).
        eq("pickaxe ultimate tab empty", EnchantsGui.countInTab(EnchantsGui.Tab.ULTIMATE, "DIAMOND_PICKAXE"), 0);
        ok("weapon ultimate only in ultimate tab",
                !EnchantsGui.inTab(EnchantsGui.Tab.WEAPON, EnchantDef.SOUL_EATER)
                && EnchantsGui.inTab(EnchantsGui.Tab.ULTIMATE, EnchantDef.SOUL_EATER));
        ok("armor ultimate only in ultimate tab",
                !EnchantsGui.inTab(EnchantsGui.Tab.ARMOR, EnchantDef.WISDOM)
                && EnchantsGui.inTab(EnchantsGui.Tab.ULTIMATE, EnchantDef.WISDOM));
        // Every ultimate in exactly one tab; every enchant in
        // at least one; Experience is the one documented overlap.
        for (EnchantDef def : EnchantDef.values()) {
            int tabs = 0;
            for (EnchantsGui.Tab t : EnchantsGui.Tab.values()) {
                if (EnchantsGui.inTab(t, def)) tabs++;
            }
            if (def.isUltimate()) {
                eq("ultimate one tab " + def.id, tabs, 1);
            } else if (def == EnchantDef.EXPERIENCE) {
                eq("experience weapon+tool tabs", tabs, 2);
            } else {
                eq("normal one tab " + def.id, tabs, 1);
            }
        }
        ok("thorns in armor tab", EnchantsGui.inTab(EnchantsGui.Tab.ARMOR, EnchantDef.THORNS_PLUS));

        // Centred grid slots: inside rows 2-4 / cols 1-7, no dupes,
        // never on header/tabs/bottom controls.
        for (int n = 1; n <= 21; n++) {
            int[] slots = EnchantsGui.cardSlots(n);
            eq("cardSlots length " + n, slots.length, n);
            java.util.Set<Integer> seen = new java.util.HashSet<Integer>();
            for (int s : slots) {
                int row = s / 9, col = s % 9;
                ok("cardSlot inner " + n + "/" + s,
                        row >= 2 && row <= 4 && col >= 1 && col <= 7);
                ok("cardSlot unique " + n + "/" + s, seen.add(s));
            }
        }
        eq("single card centred", EnchantsGui.cardSlots(1)[0], 31);
        eq("empty card slot", EnchantsGui.EMPTY_SLOT, 31);
        eq("header slot", EnchantsGui.HEADER_SLOT, 4);
        eq("back slot", EnchantsGui.BACK_SLOT, 45);
        eq("close slot", EnchantsGui.CLOSE_SLOT, 53);
        eq("help slot", EnchantsGui.HELP_SLOT, 49);

        // Tier pips + exact effect values (strength*tier and caps).
        eqs("pips 0/5", EnchantsGui.pips(0, 5), "○○○○○");
        eqs("pips 2/5", EnchantsGui.pips(2, 5), "●●○○○");
        eqs("pips 3/3", EnchantsGui.pips(3, 3), "●●●");
        eqd("effect lifesteal III", EnchantsGui.effectValue(EnchantDef.LIFESTEAL, 3, 0.5), 1.5);
        eqd("effect critical V", EnchantsGui.effectValue(EnchantDef.CRITICAL, 5, 4.0), 20.0);
        eqd("effect thorns V piece", EnchantsGui.effectValue(EnchantDef.THORNS_PLUS, 5, 1.0), 5.0);
        eqd("effect sugar V level", EnchantsGui.effectValue(EnchantDef.SUGAR_RUSH, 5, 1.0), 3.0);
        eqd("effect feather V", EnchantsGui.effectValue(EnchantDef.FEATHER_FALLING_PLUS, 5, 10.0), 50.0);
        eqd("effect feather capped", EnchantsGui.effectValue(EnchantDef.FEATHER_FALLING_PLUS, 5, 30.0), 75.0);
        eqd("effect none tier0", EnchantsGui.effectValue(EnchantDef.LIFESTEAL, 0, 0.5), 0.0);

        // ---- Removed-enchant migration: parse, strip, refund sums ----
        Map<EnchantMath.RemovedEnchant, Integer> removed =
                EnchantMath.removedTiers("lifesteal:3,telekinesis:1,magnet:5,bank:2");
        eq("removed count", removed.size(), 3);
        eq("removed tele tier", removed.get(EnchantMath.RemovedEnchant.TELEKINESIS), 1);
        eq("removed magnet tier", removed.get(EnchantMath.RemovedEnchant.MAGNET), 5);
        eq("removed bank tier", removed.get(EnchantMath.RemovedEnchant.BANK), 2);
        eq("removed clamp tele", EnchantMath.removedTiers("telekinesis:9")
                .get(EnchantMath.RemovedEnchant.TELEKINESIS), 1);
        eq("removed clamp magnet", EnchantMath.removedTiers("magnet:99")
                .get(EnchantMath.RemovedEnchant.MAGNET), 5);
        ok("removed malformed dropped",
                EnchantMath.removedTiers("magnet:x,bank,lifesteal:2").isEmpty());
        ok("removed none", EnchantMath.removedTiers("lifesteal:2").isEmpty());
        eqs("without removed keeps known+unknown",
                EnchantMath.withoutRemoved("lifesteal:3,magnet:5,future_enchant:2,bank:1"),
                "lifesteal:3,future_enchant:2");
        eqs("without removed empty",
                EnchantMath.withoutRemoved("telekinesis:1"), "");
        // Full summed tier Coin cost at default rarity bases
        // (uncommon 750, legendary 12000; triangular tier prices).
        eq("refund telekinesis I", EnchantMath.totalCoinCost(750, 1, 1.0), 750);
        eq("refund magnet I", EnchantMath.totalCoinCost(750, 1, 1.0), 750);
        eq("refund magnet II", EnchantMath.totalCoinCost(750, 2, 1.0), 3000);
        eq("refund magnet V", EnchantMath.totalCoinCost(750, 5, 1.0), 26250);
        eq("refund bank I", EnchantMath.totalCoinCost(12000, 1, 1.0), 12000);
        eq("refund bank V", EnchantMath.totalCoinCost(12000, 5, 1.0), 420000);
        eq("saturating add", EnchantMath.saturatingAdd(Long.MAX_VALUE - 5, 100),
                Long.MAX_VALUE);
        eq("saturating add normal", EnchantMath.saturatingAdd(40, 2), 42);

        // ---- XP sanity caps (exact) ----
        eqd("wisdom full set", EnchantMath.wisdomBonusPercent(12, 10.0, 100), 100.0);
        eqd("wisdom cap config 10000 clamped",
                EnchantMath.wisdomBonusPercent(12, 10.0, 10000), 100.0);
        eqd("wisdom strength huge clamped",
                EnchantMath.wisdomBonusPercent(12, 500.0, 10000), 100.0);
        eqd("wisdom lower cap honoured",
                EnchantMath.wisdomBonusPercent(12, 10.0, 40), 40.0);
        eq("xp cap constant", EnchantMath.MAX_XP_PER_EVENT, 20000);
        eq("xp amount normal", EnchantMath.cappedXpAmount(100, 100), 200);
        eq("xp amount capped", EnchantMath.cappedXpAmount(15000, 100), 20000);
        eq("xp amount at cap no bonus", EnchantMath.cappedXpAmount(20000, 0), 20000);
        eq("xp amount over cap no bonus", EnchantMath.cappedXpAmount(999999, 0), 20000);
        eq("xp amount hostile bonus", EnchantMath.cappedXpAmount(100, 1.0e9), 20000);
        eq("xp amount zero", EnchantMath.cappedXpAmount(0, 100), 0);
        eq("xp amount negative", EnchantMath.cappedXpAmount(-50, 100), 0);
        // Combined max kill-XP rate at defaults, multiplicative:
        // Experience V 2x * XP Boost perk 1.8x * Enchanting buff
        // 1.15x * Wisdom full set 2x = 8.28x.
        double experienceMult = 1.0 + EnchantMath.effectValue(
                EnchantDef.EXPERIENCE, 5, 20.0) / 100.0;
        double wisdomMult = 1.0 + EnchantMath.wisdomBonusPercent(12, 10.0, 100) / 100.0;
        eqd("experience mult max", experienceMult, 2.0);
        eqd("wisdom mult max", wisdomMult, 2.0);
        eqd("combined kill xp max", experienceMult * 1.8 * 1.15 * wisdomMult, 8.28);
        // XP refund is POINTS, capped at the minimum points spent:
        // vanilla curve exact values.
        eq("xp points level 0", EnchantMath.totalXpPointsForLevel(0), 0);
        eq("xp points level 1", EnchantMath.totalXpPointsForLevel(1), 7);
        eq("xp points level 16", EnchantMath.totalXpPointsForLevel(16), 352);
        eq("xp points level 17", EnchantMath.totalXpPointsForLevel(17), 394);
        eq("xp points level 30", EnchantMath.totalXpPointsForLevel(30), 1395);
        eq("xp points level 31", EnchantMath.totalXpPointsForLevel(31), 1507);
        eq("xp points level 32", EnchantMath.totalXpPointsForLevel(32), 1628);
        eq("xp points level 35", EnchantMath.totalXpPointsForLevel(35), 2045);
        // Rare (base 7) V: costs 7/14/21/28/35 levels, minimum
        // points 91+280+612+1186+2045 = 4214, refund 50% = 2107
        // points at ANY current level (52 levels at level 500
        // would have been ~227k points: the amplifier is gone).
        eq("rare V min xp spent",
                EnchantMath.minimumXpPointsSpent(7, 5), 4214);
        eq("rare V xp point refund 50",
                EnchantMath.xpPointRefund(7, 5, 50), 2107);
        eq("rare V xp point refund cap 90",
                EnchantMath.xpPointRefund(7, 5, 100), 3792);
        // Ultimate (base 15) III: 315+1395+4020 = 5730.
        eq("ultimate III min xp spent",
                EnchantMath.minimumXpPointsSpent(15, 3), 5730);
        eq("ultimate III xp point refund 50",
                EnchantMath.xpPointRefund(35, 3, 50), 24855);
        eq("common I xp point refund 50",
                EnchantMath.xpPointRefund(2, 1, 50), 8);
        ok("xp refund never exceeds min spent",
                EnchantMath.xpPointRefund(35, 3, 90)
                        < EnchantMath.minimumXpPointsSpent(35, 3));
        // Non-fall combined cap: Protection+ 60 + Last Stand 40
        // combines to 76 uncapped, exactly 75 at the default cap.
        eqd("combined reduction uncapped 76",
                EnchantMath.combinedReductionPercent(60, 40), 76.0);
        eqd("combined damage cap 75",
                EnchantMath.combinedDamageReductionPercent(75, 60, 40),
                75.0);
        eqd("combined damage cap config 100 clamped 75",
                EnchantMath.combinedDamageReductionPercent(100, 60, 40),
                75.0);
        eqd("combined damage under cap",
                EnchantMath.combinedDamageReductionPercent(75, 60, 25),
                70.0);
        eqd("damage floor 25% of pre-lotus",
                EnchantMath.damageFloor(20, 75), 5.0);
        eqd("damage floor lower cap",
                EnchantMath.damageFloor(20, 50), 10.0);
        eq("buy level floor", EnchantMath.levelAfterXpCost(3, 10), 0);
        eq("buy level normal", EnchantMath.levelAfterXpCost(10, 3), 7);
        eq("buy level exact", EnchantMath.levelAfterXpCost(7, 7), 0);

        // ---- Item lore block (SkyBlock style, exact lines) ----
        Map<EnchantDef, Integer> loreSet =
                new EnumMap<EnchantDef, Integer>(EnchantDef.class);
        loreSet.put(EnchantDef.LIFESTEAL, 3);
        loreSet.put(EnchantDef.CRITICAL, 2);
        loreSet.put(EnchantDef.EXPERIENCE, 5);
        loreSet.put(EnchantDef.SOUL_EATER, 1);
        eq("lore pairs", EnchantMath.groupedPairs(loreSet).size(), 2);
        ok("lore highest rarity ultimate",
                EnchantMath.highestRarity(loreSet) == EnchantDef.Rarity.ULTIMATE);
        eqs("gear type sword", EnchantMath.gearTypeName("DIAMOND_SWORD"), "SWORD");
        eqs("gear type boots", EnchantMath.gearTypeName("NETHERITE_BOOTS"), "BOOTS");
        eqs("gear type book", EnchantMath.gearTypeName("ENCHANTED_BOOK"), "BOOK");
        eqs("gear type fallback", EnchantMath.gearTypeName("BOW"), "GEAR");
        try {
            // Built-in defaults via reflection + MemoryConfiguration:
            // YamlConfiguration needs a matching SnakeYAML on the
            // harness classpath, which the classic tier does not.
            java.lang.reflect.Constructor<EnchantsMessages> ctor =
                    EnchantsMessages.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            EnchantsMessages msg = ctor.newInstance();
            java.lang.reflect.Method defSingle =
                    EnchantsMessages.class.getDeclaredMethod("defaultSingle");
            defSingle.setAccessible(true);
            java.lang.reflect.Method defLists =
                    EnchantsMessages.class.getDeclaredMethod("defaultLists");
            defLists.setAccessible(true);
            java.lang.reflect.Field singleField =
                    EnchantsMessages.class.getDeclaredField("single");
            singleField.setAccessible(true);
            java.lang.reflect.Field listsField =
                    EnchantsMessages.class.getDeclaredField("lists");
            listsField.setAccessible(true);
            @SuppressWarnings("unchecked")
            Map<String, String> singleMap =
                    (Map<String, String>) singleField.get(msg);
            @SuppressWarnings("unchecked")
            Map<String, java.util.List<String>> listsMap =
                    (Map<String, java.util.List<String>>) listsField.get(msg);
            singleMap.putAll((Map<String, String>) defSingle.invoke(null));
            listsMap.putAll((Map<String, java.util.List<String>>)
                    defLists.invoke(null));
            EnchantsConfig cfg = new EnchantsConfig(
                    new org.bukkit.configuration.MemoryConfiguration(), null);
            java.util.List<String> block = EnchantItems.renderLoreBlock(
                    loreSet, "DIAMOND_SWORD");
            // Names only: pair + single + Ultimate + blank +
            // footer = 5. No Stats section on the item.
            eq("lore block lines", block.size(), 5);
            eqs("lore pair 1", EnchantsText.strip(block.get(0)),
                    "Lifesteal III, Critical II");
            eqs("lore pair 2a", EnchantsText.strip(block.get(1)),
                    "Experience V");
            eqs("lore ultimate own line",
                    EnchantsText.strip(block.get(2)),
                    "Ultimate Soul Eater I");
            eqs("lore blank", block.get(3), "");
            eqs("lore footer",
                    EnchantsText.strip(block.get(4)),
                    "LEGENDARY SWORD");
            ok("lore no stats", !block.toString().contains("Stats:")
                    && !block.toString().contains("Healing"));
            for (String line : block) {
                ok("lore line fits item width",
                        EnchantLore.visibleLength(line)
                                <= EnchantLore.ITEM_MAX_WIDTH);
            }
            // Paper/mod parity: same shared renderer, only the
            // colour-code alphabet differs (& vs section sign).
            java.util.List<String> shared = EnchantLore.loreBlock(
                    loreSet, "DIAMOND_SWORD");
            eq("lore parity lines", shared.size(), block.size());
            for (int i = 0; i < block.size(); i++) {
                eqs("lore parity " + i,
                        EnchantLore.stripCodes(shared.get(i)),
                        EnchantsText.strip(block.get(i)));
            }
            // Snapshot: his maxed axe, 8 normal V + Fatal Tempo
            // III (screenshot set, 2026-12-31). Exact lore, max
            // visible 27, 8 lore lines (9 with the item name).
            Map<EnchantDef, Integer> axe =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            axe.put(EnchantDef.LIFESTEAL, 5);
            axe.put(EnchantDef.CRITICAL, 5);
            axe.put(EnchantDef.FIRST_STRIKE, 5);
            axe.put(EnchantDef.GIANT_KILLER, 5);
            axe.put(EnchantDef.THUNDERLORD, 5);
            axe.put(EnchantDef.EXPERIENCE, 5);
            axe.put(EnchantDef.SCAVENGER, 5);
            axe.put(EnchantDef.LOOTING_PLUS, 5);
            axe.put(EnchantDef.FATAL_TEMPO, 3);
            java.util.List<String> axeLore =
                    EnchantItems.renderLoreBlock(axe, "NETHERITE_AXE");
            String[] axeWant = {"Lifesteal V, Critical V",
                    "First Strike V", "Giant Killer V",
                    "Thunderlord V, Experience V",
                    "Scavenger V, Looting+ V",
                    "Ultimate Fatal Tempo III", "", "MYTHIC AXE"};
            eq("axe lore lines", axeLore.size(), axeWant.length);
            int axeMax = 0;
            for (int i = 0; i < axeWant.length; i++) {
                eqs("axe lore " + i,
                        EnchantsText.strip(axeLore.get(i)),
                        axeWant[i]);
                axeMax = Math.max(axeMax,
                        EnchantLore.visibleLength(axeLore.get(i)));
            }
            eq("axe lore max visible", axeMax, 27);
            ok("axe lore height fits", axeLore.size() + 1 <= 10);
            ok("axe ultimate pink bold",
                    axeLore.get(5).contains("\u00a7d")
                            && axeLore.get(5).contains("\u00a7l"));
            ok("axe normals blue", axeLore.get(0).contains("\u00a79"));
            // Snapshot: maxed chestplate, 3 normal V + Last
            // Stand III = Legendary, 5 lore lines.
            Map<EnchantDef, Integer> chestSet =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            chestSet.put(EnchantDef.GROWTH, 5);
            chestSet.put(EnchantDef.PROTECTION_PLUS, 5);
            chestSet.put(EnchantDef.THORNS_PLUS, 5);
            chestSet.put(EnchantDef.LAST_STAND, 3);
            java.util.List<String> chestLore =
                    EnchantItems.renderLoreBlock(chestSet,
                            "NETHERITE_CHESTPLATE");
            String[] chestWant = {"Growth V, Protection+ V",
                    "Thorns+ V", "Ultimate Last Stand III", "",
                    "LEGENDARY CHESTPLATE"};
            eq("chest lore lines", chestLore.size(),
                    chestWant.length);
            for (int i = 0; i < chestWant.length; i++) {
                eqs("chest lore " + i,
                        EnchantsText.strip(chestLore.get(i)),
                        chestWant[i]);
                ok("chest line fits " + i,
                        EnchantLore.visibleLength(chestLore.get(i))
                                <= EnchantLore.ITEM_MAX_WIDTH);
            }
            // Every gear type: maxed-ish set stays within the
            // item width and never carries a Stats section.
            String[] gear = {"NETHERITE_SWORD", "NETHERITE_AXE",
                    "NETHERITE_PICKAXE", "NETHERITE_SHOVEL",
                    "NETHERITE_HOE", "NETHERITE_HELMET",
                    "NETHERITE_CHESTPLATE", "NETHERITE_LEGGINGS",
                    "NETHERITE_BOOTS", "TRIDENT", "MACE", "ELYTRA"};
            for (String mat : gear) {
                for (String line : EnchantLore.loreBlock(axe, mat)) {
                    ok("gear lore fits " + mat,
                            EnchantLore.visibleLength(line)
                                    <= EnchantLore.ITEM_MAX_WIDTH);
                }
            }
            // Idempotent migration refresh 10x: start from the
            // retired messy lore (Stats block, wrapped tails,
            // duplicated footers) plus foreign lore; strip by
            // wording and rebuild, as both platforms do.
            java.util.List<String> lore =
                    new java.util.ArrayList<String>();
            lore.add("Forged for Jasmine");
            lore.add("Lifesteal V, Critical V");
            lore.add("Ultimate Fatal Tempo III");
            lore.add("");
            lore.add("Stats:");
            lore.add("Healing: 2.5% of damage (cap 4)");
            lore.add("Critical: 20% chance, +50%");
            lore.add("damage");
            lore.add("Giant Killer: +1.25% damage per");
            lore.add("1% health lead (cap +100%)");
            lore.add("Attack speed: +12% per stack");
            lore.add("(max 5 stacks)");
            lore.add("");
            lore.add("MYTHIC AXE");
            lore.add("MYTHIC AXE");
            lore.add("mythic axe");
            java.util.List<String> rebuilt = lore;
            for (int round = 0; round < 10; round++) {
                java.util.List<String> next =
                        new java.util.ArrayList<String>();
                for (String line : rebuilt) {
                    if (line.isEmpty()) continue;
                    if (EnchantLore.isLotusLoreLine(line)) continue;
                    next.add(line);
                }
                for (String line : EnchantLore.loreBlock(axe,
                        "NETHERITE_AXE")) {
                    next.add(EnchantLore.stripCodes(line));
                }
                rebuilt = next;
            }
            eq("migration lore lines", rebuilt.size(),
                    axeWant.length + 1);
            eqs("migration foreign kept", rebuilt.get(0),
                    "Forged for Jasmine");
            int footers = 0;
            for (String line : rebuilt) {
                if (EnchantLore.isFooterLine(line)) footers++;
            }
            eq("migration one footer", footers, 1);
            ok("migration no stats left",
                    !rebuilt.toString().contains("Stats:")
                            && !rebuilt.toString()
                                    .contains("Healing"));
            // GUI cards keep the full plain-words explanation.
            eqs("gui effect fatal tempo",
                    EnchantLore.effect(EnchantDef.FATAL_TEMPO, 12, 5),
                    "Attack speed: +12% per stack (max 5 stacks)");
            // Config defaults = shipped rebalanced bases.
            eq("cfg default common coins",
                    cfg.baseCoins.get(EnchantDef.Rarity.COMMON), 100);
            eq("cfg default ultimate coins",
                    cfg.baseCoins.get(EnchantDef.Rarity.ULTIMATE), 10000);
            eq("cfg default ultimate xp",
                    cfg.baseXpLevels.get(EnchantDef.Rarity.ULTIMATE), 15);
            eq("cfg default rare xp",
                    cfg.baseXpLevels.get(EnchantDef.Rarity.RARE), 3);
            ok("gui rarity footer coloured",
                    msg.get("gui-rarity-footer", "color", "&9",
                            "rarity", "Rare", "applies", "Weapon",
                            "category", "Weapon")
                            .startsWith("\u00a79"));
            ok("enchants bought net red + balance",
                    msg.get("bought", "enchant", "Lifesteal",
                            "roman", "III", "coins", "1,000", "xp", 5,
                            "balance", "2,000").contains("-1,000"));
            ok("enchants removed net green",
                    msg.get("removed", "enchant", "Lifesteal",
                            "coins", "500", "xp", "10")
                            .contains("\u00a7a+500"));
            ok("enchants list compact",
                    !msg.get("list-line", "color", "&9",
                            "enchant", "Lifesteal", "roman", "III",
                            "applies", "Weapon", "rarity", "Rare")
                            .contains("Rare")
                            && msg.get("list-separator").contains("|"));
            ok("gui effect no +% typo",
                    !msg.get("gui-effect-chimera", "value", 2,
                            "extra", 10).contains("+%"));
            ok("lore no bullets", !block.toString().contains("✦"));
            ok("lore skyblock colours", block.get(0).contains("§9")
                    && block.get(2).contains("§d")
                    && block.get(2).contains("§l"));
            // Single: name + blank + footer, nothing else.
            Map<EnchantDef, Integer> one =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            one.put(EnchantDef.THORNS_PLUS, 5);
            java.util.List<String> thornsBlock = EnchantItems.renderLoreBlock(
                    one, "DIAMOND_CHESTPLATE");
            eq("lore single lines", thornsBlock.size(), 3);
            eqs("lore thorns name", EnchantsText.strip(thornsBlock.get(0)),
                    "Thorns+ V");
            eqs("lore thorns blank", thornsBlock.get(1), "");
            eqs("lore thorns footer",
                    EnchantsText.strip(thornsBlock.get(2)),
                    "RARE CHESTPLATE");
            ok("lore empty block", EnchantItems.renderLoreBlock(
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class),
                    "DIAMOND_SWORD").isEmpty());
            // Wisdom config clamp: 10000 in file -> 100 snapshot.
            org.bukkit.configuration.MemoryConfiguration yml =
                    new org.bukkit.configuration.MemoryConfiguration();
            yml.set("effects.wisdom-cap-percent", 10000);
            yml.set("enchants.magnet.cost-multiplier", 2.0);
            EnchantsConfig clamped = new EnchantsConfig(yml, null);
            eqd("wisdom config clamped 100", clamped.wisdomCapPercent, 100.0);
            eqd("legacy multiplier read",
                    clamped.legacyCostMultiplier(
                            EnchantMath.RemovedEnchant.MAGNET), 2.0);
            eqd("legacy multiplier default",
                    clamped.legacyCostMultiplier(
                            EnchantMath.RemovedEnchant.BANK), 1.0);
        } catch (Exception e) {
            fail++;
            System.out.println("FAIL lore block exception " + e);
        }

        // ---- Rarity by enchant count (his rule) ----
        {
            EnchantDef[] n = {EnchantDef.LIFESTEAL,
                    EnchantDef.CRITICAL, EnchantDef.FIRST_STRIKE,
                    EnchantDef.GIANT_KILLER, EnchantDef.EXECUTE,
                    EnchantDef.THUNDERLORD, EnchantDef.EXPERIENCE,
                    EnchantDef.SCAVENGER};
            String[] want = {"Common", "Rare", "Rare", "Epic",
                    "Epic", "Legendary", "Legendary", "Legendary",
                    "Mythic"};
            for (int count = 0; count <= 8; count++) {
                Map<EnchantDef, Integer> rset =
                        new EnumMap<EnchantDef, Integer>(
                                EnchantDef.class);
                for (int i = 0; i < count; i++) rset.put(n[i], 5);
                eqs("rarity count " + count,
                        EnchantLore.itemRarity(rset).display,
                        want[count]);
            }
            Map<EnchantDef, Integer> ofa =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            ofa.put(EnchantDef.ONE_FOR_ALL, 3);
            eqs("rarity One For All alone Epic",
                    EnchantLore.itemRarity(ofa).display, "Epic");
            Map<EnchantDef, Integer> chest =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            chest.put(EnchantDef.GROWTH, 5);
            chest.put(EnchantDef.PROTECTION_PLUS, 5);
            chest.put(EnchantDef.THORNS_PLUS, 5);
            chest.put(EnchantDef.LEGION, 3);
            eqs("rarity chestplate 3+Ult Legendary",
                    EnchantLore.itemRarity(chest).display,
                    "Legendary");
            Map<EnchantDef, Integer> six =
                    new EnumMap<EnchantDef, Integer>(EnchantDef.class);
            for (int i = 0; i < 6; i++) six.put(n[i], 5);
            six.put(EnchantDef.SOUL_EATER, 3);
            eqs("rarity 6+Ult Mythic",
                    EnchantLore.itemRarity(six).display, "Mythic");
            // Footer strip: any casing, anywhere, idempotent.
            ok("footer strip upper",
                    EnchantLore.isLotusLoreLine("ULTIMATE CHESTPLATE"));
            ok("footer strip mythic",
                    EnchantLore.isLotusLoreLine("MYTHIC AXE"));
            ok("footer strip legendary",
                    EnchantLore.isLotusLoreLine("LEGENDARY CHESTPLATE"));
            ok("foreign lore kept",
                    !EnchantLore.isLotusLoreLine("Forged for Jasmine"));
            // Refund loop: sequential buy I..max then remove,
            // net <= 0 at every difficulty shopPrice.
            double[] shop = {0.75, 0.90, 1.0, 1.25};
            for (EnchantDef def : EnchantDef.values()) {
                long rbase = def.rarity == EnchantDef.Rarity.ULTIMATE
                        ? 10000 : def.rarity == EnchantDef.Rarity.LEGENDARY
                        ? 3000 : def.rarity == EnchantDef.Rarity.EPIC
                        ? 1500 : def.rarity == EnchantDef.Rarity.RARE
                        ? 600 : def.rarity == EnchantDef.Rarity.UNCOMMON
                        ? 250 : 100;
                for (double mult : shop) {
                    long paid = 0;
                    for (int t = 1; t <= def.maxTier; t++) {
                        paid += Math.round(EnchantMath.coinCost(
                                rbase, t, 1.0) * mult);
                    }
                    long refund = EnchantMath.refund(Math.round(
                            EnchantMath.totalCoinCost(
                                    rbase, def.maxTier, 1.0) * mult),
                            50);
                    ok("refund loop " + def.id + " x" + mult,
                            refund <= paid && refund * 2 <= paid + 2);
                }
            }
            // Thorns+ V exact: paid 78,750 super-easy, refund half.
            eq("thorns paid super-easy",
                    Math.round(EnchantMath.totalCoinCost(3000, 5, 1.0)
                            * 0.75), 78750);
            eq("thorns refund super-easy",
                    EnchantMath.refund(78750, 50), 39375);
        }

        // ---- Ultimate formulas (exact) ----
        eqd("chimera 7 others III", EnchantMath.chimeraBonusPercent(7, 3, 2.0, 30), 30.0);
        eqd("chimera 3 others II", EnchantMath.chimeraBonusPercent(3, 2, 2.0, 30), 12.0);
        eqd("swarm 10 mobs III capped", EnchantMath.swarmBonusPercent(25, 3, 2.0, 10, 60), 60.0);
        eqd("swarm 4 mobs I", EnchantMath.swarmBonusPercent(4, 1, 2.0, 10, 60), 8.0);
        eqd("legion full set III 5 players", EnchantMath.legionBonusPercent(9, 12, 1.0, 5, 15), 15.0);
        eqd("legion 2 players one piece I", EnchantMath.legionBonusPercent(2, 1, 1.0, 5, 15), 2.0);
        eqd("last stand low hp", EnchantMath.lastStandReductionPercent(0.3, 12, 5.0, 40, 40), 40.0);
        eqd("last stand high hp none", EnchantMath.lastStandReductionPercent(0.9, 12, 5.0, 40, 40), 0.0);
        eqd("last stand at threshold", EnchantMath.lastStandReductionPercent(0.4, 2, 5.0, 40, 40), 10.0);
        eqd("fatal tempo max", EnchantMath.fatalTempoBonusPercent(9, 3, 4.0, 5), 60.0);
        eqd("fatal tempo 2 stacks I", EnchantMath.fatalTempoBonusPercent(2, 1, 4.0, 5), 8.0);
        eqd("one for all III", EnchantMath.oneForAllBonusPercent(3, 50.0), 150.0);
        eqd("combo ultimate III max stacks", EnchantMath.comboBonusPercent(10, 3, 3.0), 90.0);

        // ---- Growth remove refund exact (never 0 when paid) ----
        // Growth V (rare): summed Coins 70000, XP 105; 50% refund.
        eq("growth V coin refund 50", EnchantMath.refund(
                EnchantMath.totalCoinCost(2000, 5, 1.0), 50), 35000);
        eq("growth V xp refund 50", EnchantMath.refund(
                EnchantMath.totalXpLevelCost(7, 5), 50), 52);
        eq("growth I coin refund 50", EnchantMath.refund(
                EnchantMath.totalCoinCost(2000, 1, 1.0), 50), 1000);

        // ---- Migration planner (exact) ----
        Map<EnchantDef.Rarity, Long> bases =
                new EnumMap<EnchantDef.Rarity, Long>(EnchantDef.Rarity.class);
        bases.put(EnchantDef.Rarity.COMMON, 250L);
        bases.put(EnchantDef.Rarity.UNCOMMON, 750L);
        bases.put(EnchantDef.Rarity.RARE, 2000L);
        bases.put(EnchantDef.Rarity.EPIC, 5000L);
        bases.put(EnchantDef.Rarity.LEGENDARY, 12000L);
        bases.put(EnchantDef.Rarity.ULTIMATE, 40000L);
        // Wisdom V -> III, excess IV+V at epic: 5000*(10+15)=125000
        EnchantMath.MigrationPlan plan = EnchantMath.planMigration(
                "wisdom:5,growth:2", bases, null);
        eq("plan wisdom clamped", plan.kept.get(EnchantDef.WISDOM), 3);
        eq("plan wisdom excess refund", plan.totalBaseRefund, 125000);
        ok("plan wisdom changed", plan.changed);
        // Combo V -> III, excess at rare: 2000*(10+15)=50000
        plan = EnchantMath.planMigration("combo:5", bases, null);
        eq("plan combo clamped", plan.kept.get(EnchantDef.COMBO), 3);
        eq("plan combo excess refund", plan.totalBaseRefund, 50000);
        // Soul III + Combo V: soul value 400000 > combo III rare
        // 2000*(1+3+6)=20000, combo strips: excess 50000 + full
        // kept-tier refund 20000 = 70000 (all rare tiers I-V).
        plan = EnchantMath.planMigration("soul_eater:3,combo:5,lifesteal:2",
                bases, null);
        ok("plan soul kept", plan.kept.containsKey(EnchantDef.SOUL_EATER));
        ok("plan combo stripped", !plan.kept.containsKey(EnchantDef.COMBO));
        eq("plan combo strip refund", plan.totalBaseRefund, 70000);
        // Removed + unknown preserved
        plan = EnchantMath.planMigration("magnet:5,future_enchant:2,bank:1",
                bases, null);
        eq("plan removed refund", plan.totalBaseRefund, 26250 + 12000);
        eqs("plan unknown preserved", plan.finalPdc(), "future_enchant:2");
        // One For All strips others, full refund rare lifesteal II:
        // 2000*(1+3)=8000
        plan = EnchantMath.planMigration("one_for_all:2,lifesteal:2",
                bases, null);
        eq("plan ofa kept size", plan.kept.size(), 1);
        eq("plan ofa strip refund", plan.totalBaseRefund, 8000);
        // Clean item: no change, no refund
        plan = EnchantMath.planMigration("lifesteal:3,chimera:2", bases, null);
        ok("plan clean unchanged", !plan.changed
                && plan.totalBaseRefund == 0 && plan.kept.size() == 2);
        // Two armor ultimates: wisdom III epic value 5000*10=50000,
        // legion I ultimate 40000 -> wisdom stays, legion refunds.
        plan = EnchantMath.planMigration("wisdom:3,legion:1", bases, null);
        ok("plan wisdom stays over legion",
                plan.kept.containsKey(EnchantDef.WISDOM)
                        && !plan.kept.containsKey(EnchantDef.LEGION));
        eq("plan legion refund", plan.totalBaseRefund, 40000);

        // Ultimate I-III total: 10000*(1+3+6)=100000 Coins,
        // levels 15+30+45, minimum points 315+1395+4020=5730.
        eq("ultimate I-III total coins",
                EnchantMath.totalCoinCost(10000, 3, 1.0), 100000);
        eq("ultimate I-III total xp points",
                EnchantMath.minimumXpPointsSpent(15, 3), 5730);
        // Pair-fit lore helper.
        java.util.List<String> pairFit = EnchantLore.pairLines(
                java.util.Arrays.asList("Feather Falling+ V",
                        "Depth Strider+ V", "Growth V"), ", ");
        eq("pairfit splits long pair", pairFit.size(), 2);
        eqs("pairfit second line", pairFit.get(1),
                "Depth Strider+ V, Growth V");
        // Migration: legacy conflict pair strips cheaper, refunds.
        plan = EnchantMath.planMigration("lifesteal:1,venom:5",
                bases, null);
        ok("plan conflict keeps one", plan.kept.size() == 1
                && plan.totalBaseRefund > 0);
        // Migration: 9 normal over cap 8 strips cheapest excess.
        plan = EnchantMath.planMigration(
                "lifesteal:1,critical:1,first_strike:1,giant_killer:1,"
                + "thunderlord:1,experience:1,scavenger:1,"
                + "looting_plus:1,fortune_soul:1", bases, null);
        eq("plan overcap normal count",
                EnchantMath.normalCount(plan.kept), 8);
        ok("plan overcap refund", plan.totalBaseRefund > 0);
        eq("venom level III", EnchantLore.venomLevel(5), 3);
        eq("venom level I", EnchantLore.venomLevel(1), 1);

        System.out.println("EnchantsLogicTest: " + pass + " passed, "
                + fail + " failed");
        if (fail > 0) System.exit(1);
    }
}
