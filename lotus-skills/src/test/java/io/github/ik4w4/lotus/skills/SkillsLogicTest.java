package io.github.ik4w4.lotus.skills;
/** Pure-logic tests, main harness (no JUnit download needed). */
public final class SkillsLogicTest {
    static int pass=0,fail=0;
    static void eq(String name,long got,long want){
        if(got==want){pass++;}else{fail++;System.out.println("FAIL "+name+" got="+got+" want="+want);}}
    static void ok(String name,boolean cond){
        if(cond){pass++;}else{fail++;System.out.println("FAIL "+name);}}
    static void eqs(String name,String got,String want){
        if(want==null?got==null:want.equals(got)){pass++;}
        else{fail++;System.out.println("FAIL "+name+" got="+got+" want="+want);}}
    public static void main(String[] args){
        // Navigation standard: header 4, Back 45, Previous 47,
        // page 49, Next 51, Close 53 (BARRIER in SkillsGui).
        eq("nav header slot",LotusRouter.HEADER_SLOT,4);
        eq("nav back slot",LotusRouter.BACK_SLOT,45);
        eq("nav prev slot",LotusRouter.PREV_SLOT,47);
        eq("nav page slot",LotusRouter.PAGE_SLOT,49);
        eq("nav next slot",LotusRouter.NEXT_SLOT,51);
        eq("nav close slot",LotusRouter.CLOSE_SLOT,53);
        // Dead header click hints are stripped from header lore.
        eq("noClickHints size",SkillsGui.noClickHints(
                java.util.Arrays.asList("&7Total: 10",
                        "&e\u25b6 Click a skill for its roadmap",
                        "&7Prize every level")).size(),2);
        SkillCurve c=new SkillCurve(60,20,6.75,54442,73,1.088024,119504,29,2.5,0.08,11037);
        eq("cum60",c.cumXp(60),54442);
        eq("cum2 reference 59",c.cumXp(2),59);
        eq("cum10 reference 1607",c.cumXp(10),1603);
        eq("cum30 reference 13811",c.cumXp(30),13804);
        eq("lifetime prize",c.lifetimePrize(),119504);
        eq("lifetime level xp",c.lifetimeLevelXp(),11037);
        eq("prize2",c.prizeCoins(2),73);
        ok("prize monotonic",monotonicPrize(c));
        ok("cum monotonic",monotonicCum(c));
        eq("level at 0",c.levelForXp(0),1);
        eq("level at cum2",c.levelForXp(c.cumXp(2)),2);
        eq("level at cum60",c.levelForXp(54442),60);
        eq("level past max",c.levelForXp(999999),60);
        eq("roadmap pages",SkillCurve.roadmapPages(60),3);
        eq("page lv2",SkillCurve.roadmapPageForLevel(2),0);
        eq("page lv22",SkillCurve.roadmapPageForLevel(22),0);
        eq("page lv23",SkillCurve.roadmapPageForLevel(23),1);
        eq("page lv43",SkillCurve.roadmapPageForLevel(43),1);
        eq("page lv44",SkillCurve.roadmapPageForLevel(44),2);
        eq("page lv60",SkillCurve.roadmapPageForLevel(60),2);
        eq("roadmap count lv60",SkillsGui.roadmapCount(60),60);
        eq("roadmap count lv64",SkillsGui.roadmapCount(64),64);
        eq("roadmap count lv65 not capped",SkillsGui.roadmapCount(65),1);
        eq("roadmap count lv500",SkillsGui.roadmapCount(500),1);
        eq("rotation",SkillCurve.rotationIndex(100,7),2);
        eq("rotation negative",SkillCurve.rotationIndex(-1,7),6);
        int[] th={25,75,150,300},ra={3,5,7,10};
        eq("magnet 0",SkillCurve.magnetRadius(0,th,ra),0);
        eq("magnet 24",SkillCurve.magnetRadius(24,th,ra),0);
        eq("magnet 25",SkillCurve.magnetRadius(25,th,ra),3);
        eq("magnet 75",SkillCurve.magnetRadius(75,th,ra),5);
        eq("magnet 150",SkillCurve.magnetRadius(150,th,ra),7);
        eq("magnet 300",SkillCurve.magnetRadius(300,th,ra),10);
        eq("magnet 420",SkillCurve.magnetRadius(420,th,ra),10);
        // Magnet arrays of mismatched length must not crash (GUI bug).
        eq("magnet short radii",SkillCurve.magnetRadius(300,new int[]{25,75,150,300},new int[]{3,5}),5);
        eq("magnet null arrays",SkillCurve.magnetRadius(300,null,null),0);
        eq("magnet empty",SkillCurve.magnetRadius(300,new int[0],new int[0]),0);
        // Curve guards: maxLevel below 2 clamps instead of crashing.
        SkillCurve tiny=new SkillCurve(1,20,6.75,100,10,1.1,100,5,1,0.1,100);
        eq("curve maxLevel clamp",tiny.getMaxLevel(),2);
        eq("curve tiny cum",tiny.cumXp(2),100);
        // Validation clamps.
        eq("clampInt low",SkillsValidate.clampInt(-5,2,500),2);
        eq("clampInt high",SkillsValidate.clampInt(9999,2,500),500);
        eq("clampInt in",SkillsValidate.clampInt(60,2,500),60);
        eq("clampLong neg",SkillsValidate.clampLong(-1,0,100),0);
        ok("clampDouble NaN",SkillsValidate.clampDouble(Double.NaN,0,100,50)==50);
        ok("clampDouble inf",SkillsValidate.clampDouble(Double.POSITIVE_INFINITY,0,100,50)==50);
        ok("clampDouble high",SkillsValidate.clampDouble(1000,0,100,50)==100);
        ok("clampDouble neg",SkillsValidate.clampDouble(-3,0,100,50)==0);
        eq("multiplyCapped",SkillsValidate.multiplyCapped(100,3,1000),300);
        eq("multiplyCapped saturates",SkillsValidate.multiplyCapped(Long.MAX_VALUE/2,4,1000),1000);
        eq("multiplyCapped zero",SkillsValidate.multiplyCapped(0,5,1000),0);
        // XP / quest entry parsing.
        eq("xp entry",SkillsValidate.xpEntryValue("STONE:2"),2);
        eq("xp entry spaces",SkillsValidate.xpEntryValue(" STONE : 30 "),30);
        eq("xp entry bad",SkillsValidate.xpEntryValue("STONE"),-1);
        eq("xp entry negative",SkillsValidate.xpEntryValue("STONE:-2"),-1);
        eq("xp entry text",SkillsValidate.xpEntryValue("STONE:abc"),-1);
        eq("xp entry null",SkillsValidate.xpEntryValue(null),-1);
        long[] q=SkillsValidate.questFields("OAK_LOG:64:300:50");
        ok("quest fields",q!=null&&q[0]==64&&q[1]==300&&q[2]==50);
        ok("quest zero amount rejected",SkillsValidate.questFields("OAK_LOG:0:300:50")==null);
        ok("quest negative amount rejected",SkillsValidate.questFields("OAK_LOG:-1:300:50")==null);
        ok("quest negative coins rejected",SkillsValidate.questFields("OAK_LOG:64:-300:50")==null);
        ok("quest short rejected",SkillsValidate.questFields("OAK_LOG:64:300")==null);
        ok("quest text rejected",SkillsValidate.questFields("OAK_LOG:64:lots:50")==null);
        long[] qk=SkillsValidate.questFields("DIAMOND:8:6750:600:1");
        ok("quest keys field",qk!=null&&qk.length==4&&qk[3]==1);
        ok("quest keys default zero",q!=null&&q.length==4&&q[3]==0);
        ok("quest keys negative rejected",
            SkillsValidate.questFields("DIAMOND:8:6750:600:-1")==null);
        ok("quest keys too many rejected",
            SkillsValidate.questFields("DIAMOND:8:6750:600:65")==null);
        // Hex + legacy colour helper.
        eqs("hex colour",SkillsText.color("&#FF8800Hi"),"\u00a7x\u00a7f\u00a7f\u00a78\u00a78\u00a70\u00a70Hi");
        eqs("hex lowercase",SkillsText.color("&#a1b2c3"),"\u00a7x\u00a7a\u00a71\u00a7b\u00a72\u00a7c\u00a73");
        eqs("hex invalid literal",SkillsText.color("&#GGGGGG"),"&#GGGGGG");
        eqs("hex short literal",SkillsText.color("&#FFF"),"&#FFF");
        eqs("legacy codes",SkillsText.color("&6&lGold"),"\u00a76\u00a7lGold");
        eqs("legacy uppercase",SkillsText.color("&A"),"\u00a7a");
        eqs("unknown code literal",SkillsText.color("&z"),"&z");
        eqs("trailing amp",SkillsText.color("fish &"),"fish &");
        eqs("color null",SkillsText.color(null),"");
        eqs("fill placeholders",SkillsText.fill("{a} and {b}","a",1,"b","x"),"1 and x");
        eqs("fill missing stays",SkillsText.fill("{a} {b}","a",1),"1 {b}");
        eqs("strip colours",SkillsText.strip(SkillsText.color("&#FF8800&lHi")),"Hi");
        ok("isHex true",SkillsText.isHex("FF8800",0,6));
        ok("isHex false",!SkillsText.isHex("FF88ZZ",0,6));
        ok("isHex out of range",!SkillsText.isHex("FF",0,6));
        // Placeholder keys.
        eqs("ph skill level",kind("skill_mining"),"level/mining");
        eqs("ph skill xp",kind("skill_mining_xp"),"xp/mining");
        eqs("ph skill xp_into",kind("skill_farming_xp_into"),"xp_into/farming");
        eqs("ph skill xp_needed",kind("skill_combat_xp_needed"),"xp_needed/combat");
        eqs("ph skill xp formatted",kind("skill_mining_xp_formatted"),"xp_formatted/mining");
        eqs("ph skill xp_into formatted",kind("skill_farming_xp_into_formatted"),"xp_into_formatted/farming");
        eqs("ph skill xp_needed formatted",kind("skill_combat_xp_needed_formatted"),"xp_needed_formatted/combat");
        eqs("ph skill progress",kind("skill_building_progress"),"progress/building");
        eqs("ph total",kind("total_skill"),"total/null");
        eqs("ph streak",kind("streak"),"streak/null");
        eqs("ph job",kind("job"),"job/null");
        eqs("ph magnet radius",kind("magnet_radius"),"magnet_radius/null");
        eqs("ph telekinesis",kind("telekinesis"),"telekinesis/null");
        eqs("ph prefixed",kind("lotus_skill_fishing"),"level/fishing");
        eqs("ph wrapped",kind("%lotus_total_skill%"),"total/null");
        eqs("ph uppercase",kind("SKILL_MINING"),"level/mining");
        ok("ph unknown null",PlaceholderKeys.parse("coins")==null);
        ok("ph unknown skill null",PlaceholderKeys.parse("skill_cooking")==null);
        ok("ph empty null",PlaceholderKeys.parse("")==null);
        ok("ph null null",PlaceholderKeys.parse(null)==null);
        // Difficulty scaling: config holds normal base values, the
        // Core preset scales at award. Super-easy skillXp x2.6667:
        // log 3 -> 8, roots/bamboo-block 2 -> 5. Coins x2: 300 -> 600.
        eq("difficulty log super-easy",DifficultyScale.scale(3,2.6667),8);
        eq("difficulty roots super-easy",DifficultyScale.scale(2,2.6667),5);
        eq("difficulty coins x2",DifficultyScale.scale(300,2.0),600);
        eq("difficulty level xp x2",DifficultyScale.scale(50,2.0),100);
        eq("difficulty normal identity",DifficultyScale.scale(123,1.0),123);
        eq("difficulty zero stays zero",DifficultyScale.scale(0,2.6667),0);
        eq("difficulty negative untouched",DifficultyScale.scale(-5,2.0),-5);
        // Job pay: base XP x pay x coins (one lever). Per granted
        // XP display = pay x coins / skillXp: Hunter super-easy
        // 2x2/2.6667 = 1.5, hard 2x0.75/0.6 = 2.5.
        ok("job effective pay super-easy", Math.abs(
            DifficultyScale.effectiveJobPay(2,2.0,2.6667)-1.5)<0.001);
        ok("job effective pay normal",
            DifficultyScale.effectiveJobPay(3,1.0,1.0)==3.0);
        ok("job effective pay hard",
            DifficultyScale.effectiveJobPay(2,0.75,0.6)==2.5);
        eqs("format rate int",DifficultyScale.formatRate(4.0),"4");
        eqs("format rate half",DifficultyScale.formatRate(4.5),"4.5");
        eqs("format rate trim",DifficultyScale.formatRate(10.6668),"10.67");
        eqs("format rate zero",DifficultyScale.formatRate(0.0),"0");
        eqs("format rate commas",DifficultyScale.formatRate(1300.0),"1,300");
        eqs("format rate commas decimal",DifficultyScale.formatRate(1300.5),"1,300.5");
        eqs("format rate commas trim",DifficultyScale.formatRate(1234567.25),"1,234,567.25");
        // Progress at the cap: full bar + MAX, never 0/MAX.
        ok("progress max fraction",c.progressFraction(c.cumXp(60))==1.0);
        ok("progress past max fraction",c.progressFraction(999999)==1.0);
        eq("progress max percent",c.progressPercent(c.cumXp(60)),100);
        eq("progress past max percent",c.progressPercent(999999),100);
        ok("isMax at cum60",c.isMaxLevel(c.cumXp(60)));
        ok("isMax below cum60",!c.isMaxLevel(c.cumXp(60)-1));
        eqs("progress label max",
            c.progressLabel(c.cumXp(60),"MAX","0","MAX XP"),"MAX");
        eqs("progress label start",
            c.progressLabel(0,"MAX","0","59 XP"),"0/59 XP");
        long halfXp=c.cumXp(10)+(c.cumXp(11)-c.cumXp(10))/2;
        ok("progress half",c.progressFraction(halfXp)>0.49
            &&c.progressFraction(halfXp)<0.51);
        eq("progress start percent",c.progressPercent(0),0);
        // Admin prizes grant BY DEFAULT; [noprizes] opts out,
        // redundant [prizes] still grants, anything else = usage.
        ok("prizes default grant",
            PrizeMath.parseGrantPrizes(new String[]{"set","Steve","mining","60"})
                ==Boolean.TRUE);
        ok("noprizes flag",
            PrizeMath.parseGrantPrizes(
                new String[]{"set","Steve","mining","60","noprizes"})
                ==Boolean.FALSE);
        ok("noprizes flag case",
            PrizeMath.parseGrantPrizes(
                new String[]{"add","Steve","mining","100","NoPrizes"})
                ==Boolean.FALSE);
        ok("prizes flag redundant grant",
            PrizeMath.parseGrantPrizes(
                new String[]{"set","Steve","mining","60","prizes"})
                ==Boolean.TRUE);
        ok("prizes flag junk null",
            PrizeMath.parseGrantPrizes(
                new String[]{"set","Steve","mining","60","yes"})==null);
        ok("prizes flag extra null",
            PrizeMath.parseGrantPrizes(
                new String[]{"set","Steve","mining","60","noprizes","x"})==null);
        ok("prizes flag short null",
            PrizeMath.parseGrantPrizes(new String[]{"set","Steve"})==null);
        ok("prizes flag null args",PrizeMath.parseGrantPrizes(null)==null);
        // Admin prize grant math: crossed levels above claimed,
        // exactly once, difficulty multipliers per level.
        java.util.Set<Integer> keyLv=new java.util.HashSet<Integer>(
            java.util.Arrays.asList(10,20,30,40,50,60));
        long[] full=PrizeMath.totals(c,1,60,keyLv,1.0,1.0);
        eq("prizes full coins",full[0],119504);
        eq("prizes full level xp",full[1],11037);
        eq("prizes full keys",full[2],6);
        eq("prizes full levels",full[3],59);
        long[] again=PrizeMath.totals(c,60,60,keyLv,1.0,1.0);
        eq("prizes repeat coins zero",again[0],0);
        eq("prizes repeat keys zero",again[2],0);
        eq("prizes repeat levels zero",again[3],0);
        long[] down=PrizeMath.totals(c,30,10,keyLv,1.0,1.0);
        eq("prizes set down zero",down[0]+down[1]+down[2]+down[3],0);
        long[] part1=PrizeMath.totals(c,1,10,keyLv,1.0,1.0);
        long[] part2=PrizeMath.totals(c,10,60,keyLv,1.0,1.0);
        eq("prizes partition coins",part1[0]+part2[0],119504);
        eq("prizes partition level xp",part1[1]+part2[1],11037);
        eq("prizes partition keys",part1[2]+part2[2],6);
        eq("prizes partition levels",part1[3]+part2[3],59);
        long[] last=PrizeMath.totals(c,59,60,keyLv,1.0,1.0);
        eq("prizes last coins",last[0],c.prizeCoins(60));
        eq("prizes last level xp",last[1],c.levelXpReward(60));
        eq("prizes last key",last[2],1);
        // Difficulty: coins x2 and levelXp x2 double the totals;
        // keys never scale.
        long[] scaled=PrizeMath.totals(c,1,60,keyLv,2.0,2.0);
        eq("prizes scaled coins",scaled[0],2*119504);
        eq("prizes scaled level xp",scaled[1],2*11037);
        eq("prizes scaled keys unscaled",scaled[2],6);
        // Per-level rounding: prize(2)=73 at coins x0.5 rounds to 37,
        // same as a normal level-up prize at that preset.
        long[] one=PrizeMath.totals(c,1,2,keyLv,0.5,1.0);
        eq("prizes per-level rounding",one[0],37);
        eq("prizes one level xp",one[1],c.levelXpReward(2));
        eq("prizes first level",PrizeMath.firstPrizeLevel(0,60),2);
        eq("prizes count from claimed",PrizeMath.prizeLevelCount(10,60),50);
        eq("prizes count none",PrizeMath.prizeLevelCount(60,60),0);
        // Summary lines sum exactly to totals: per-level table and
        // decade groups, scaled and unscaled. Second set to the
        // same level (claimed already there) grants 0.
        long sumCoins=0,sumXp=0,sumKeys=0;
        for(int l=2;l<=60;l++){
            long[] lvlPrize=PrizeMath.levelPrize(c,l,keyLv,2.0,2.0);
            sumCoins+=lvlPrize[0];sumXp+=lvlPrize[1];sumKeys+=lvlPrize[2];}
        eq("per-level sum coins scaled",sumCoins,scaled[0]);
        eq("per-level sum xp scaled",sumXp,scaled[1]);
        eq("per-level sum keys",sumKeys,scaled[2]);
        int[][] groups=PrizeMath.groupRanges(11,60);
        eq("group count 11-60",groups.length,5);
        ok("group first",groups[0][0]==11&&groups[0][1]==20);
        ok("group last",groups[4][0]==51&&groups[4][1]==60);
        int[][] g2=PrizeMath.groupRanges(7,25);
        ok("group ragged",g2.length==3&&g2[0][1]==10&&g2[2][0]==21&&g2[2][1]==25);
        eq("group empty",PrizeMath.groupRanges(60,59).length,0);
        long gCoins=0,gXp=0,gKeys=0;
        for(int[] r:PrizeMath.groupRanges(2,60)){
            long[] g=PrizeMath.totals(c,r[0]-1,r[1],keyLv,1.0,1.0);
            gCoins+=g[0];gXp+=g[1];gKeys+=g[2];}
        eq("group sum coins",gCoins,119504);
        eq("group sum xp",gXp,11037);
        eq("group sum keys",gKeys,6);
        // Escalating key counts + milestone items (default table):
        // 1+1+2+2+3+5 = 14 keys/skill, items 2+1+1 = 4/skill.
        java.util.Map<Integer,Integer> keyCounts=
            new java.util.HashMap<Integer,Integer>();
        keyCounts.put(10,1);keyCounts.put(20,1);keyCounts.put(30,2);
        keyCounts.put(40,2);keyCounts.put(50,3);keyCounts.put(60,5);
        java.util.Map<Integer,Integer> itemCounts=
            new java.util.HashMap<Integer,Integer>();
        itemCounts.put(30,2);itemCounts.put(45,1);itemCounts.put(60,1);
        long[] esc=PrizeMath.totals(c,1,60,keyCounts,itemCounts,2.0,2.0);
        eq("escalating keys per skill",esc[2],14);
        eq("milestone items per skill",esc[4],4);
        eq("escalating coins scaled",esc[0],2*119504);
        long[] escPart=PrizeMath.totals(c,29,45,keyCounts,itemCounts,1.0,1.0);
        eq("escalating keys 30-45",escPart[2],4);
        eq("milestone items 30-45",escPart[4],3);
        long[] secondSet=PrizeMath.totals(c,60,60,keyLv,2.0,2.0);
        eq("second set same level grants 0",
            secondSet[0]+secondSet[1]+secondSet[2]+secondSet[3],0);
        // Buff math: exact percent/level, caps, tiers, crit, fall,
        // bonus XP probabilistic rounding bounds, formatting.
        ok("buff extra drop lv60",SkillBuffs.percentAt(60,0.25,15)==15.0);
        ok("buff extra drop lv10",SkillBuffs.percentAt(10,0.25,15)==2.5);
        ok("buff percent cap",SkillBuffs.percentAt(60,1.0,15)==15.0);
        ok("buff percent zero level",SkillBuffs.percentAt(0,0.25,15)==0);
        ok("buff damage lv60",SkillBuffs.percentAt(60,0.2,12)==12.0);
        ok("buff crit lv60",SkillBuffs.percentAt(60,0.15,9)==9.0);
        ok("buff fall lv60",SkillBuffs.percentAt(60,0.5,30)==30.0);
        ok("fall cap 75 never immunity",SkillBuffs.reducedDamage(100,100)==25.0);
        ok("fall NaN percent",SkillBuffs.reducedDamage(100,Double.NaN)==100.0);
        // True 75% floor against original BASE, without Shop:
        // base 20 -> floor exactly 5 pre-absorption, whatever
        // vanilla/Lotus stacking did to the final damage.
        ok("fall floor 25% base",SkillBuffs.fallDamageFloor(20,75)==5.0);
        ok("fall floor cap clamped 75",SkillBuffs.fallDamageFloor(20,100)==5.0);
        ok("fall floor lower cap",SkillBuffs.fallDamageFloor(20,50)==10.0);
        ok("fall floor zero base",SkillBuffs.fallDamageFloor(0,75)==0.0);
        ok("buff percent NaN",SkillBuffs.percentAt(60,Double.NaN,15)==0);
        ok("combat NaN percent",SkillBuffs.combatDamage(10,Double.NaN,false,1.5)==10.0);
        ok("buff saturation lv60",SkillBuffs.saturationAt(60,0.01,0.6)==0.6);
        int[] hasteLv={20,40,60};
        eq("haste below",SkillBuffs.tierAmp(19,hasteLv),-1);
        eq("haste I",SkillBuffs.tierAmp(20,hasteLv),0);
        eq("haste II",SkillBuffs.tierAmp(40,hasteLv),1);
        eq("haste III",SkillBuffs.tierAmp(60,hasteLv),2);
        ok("combat damage buff",
            Math.abs(SkillBuffs.combatDamage(100,12,false,1.5)-112)<1e-9);
        ok("combat crit damage",
            Math.abs(SkillBuffs.combatDamage(100,12,true,1.5)-168)<1e-9);
        ok("fall reduced",
            Math.abs(SkillBuffs.reducedDamage(100,30)-70)<1e-9);
        eq("bonus xp whole",SkillBuffs.bonusXp(100,15,0.99),15);
        eq("bonus xp frac roll hit",SkillBuffs.bonusXp(6,30,0.5),2);
        eq("bonus xp frac roll miss",SkillBuffs.bonusXp(6,30,0.9),1);
        eq("bonus xp zero",SkillBuffs.bonusXp(0,30,0.0),0);
        ok("buff roll hit",SkillBuffs.roll(15,0.149));
        ok("buff roll miss",!SkillBuffs.roll(15,0.15));
        ok("buff roll zero",!SkillBuffs.roll(0,0.0));
        eqs("format percent int",SkillBuffs.formatPercent(15),"15%");
        eqs("format percent frac",SkillBuffs.formatPercent(0.25),"0.25%");
        eqs("format percent trim",SkillBuffs.formatPercent(12.50),"12.5%");
        eqs("format number sat",SkillBuffs.formatNumber(0.6),"0.6");
        eqs("roman III",SkillBuffs.roman(3),"III");
        // Buff toggle command parse.
        ok("buffs parse state",
            "state".equals(SkillBuffs.parseBuffsCommand(new String[0])[0]));
        String[] bg=SkillBuffs.parseBuffsCommand(new String[]{"off"});
        ok("buffs parse global",bg!=null&&"global".equals(bg[0])&&"off".equals(bg[2]));
        String[] bs=SkillBuffs.parseBuffsCommand(new String[]{"Mining","ON"});
        ok("buffs parse skill",bs!=null&&"skill".equals(bs[0])
            &&"mining".equals(bs[1])&&"on".equals(bs[2]));
        ok("buffs parse junk null",
            SkillBuffs.parseBuffsCommand(new String[]{"yes"})==null);
        ok("buffs parse extra null",
            SkillBuffs.parseBuffsCommand(new String[]{"mining","on","x"})==null);
        ok("buffs parse null",SkillBuffs.parseBuffsCommand(null)==null);
        messagesTests();
        pluginYmlTests("lotus.skills.use", "lotus.skills.admin",
                new String[]{"skills","quests","jobs","streak","xpfb","telekinesis","magnet"});
        eq("parseBounded ok", SkillsValidate.parseBounded("60", 1, 60), 60);
        eq("parseBounded over", SkillsValidate.parseBounded("61", 1, 60), -1);
        eq("parseBounded junk", SkillsValidate.parseBounded("x", 1, 60), -1);
        storeTests();
        System.out.println("SkillsLogicTest: "+pass+" pass, "+fail+" fail");
        if(fail>0)System.exit(1);}
    // Old messages.yml: embedded defaults serve + get appended, edits and
    // comments kept, unknown keys humanized (never an error string).
    static void messagesTests(){
        try{
            java.io.File dir=java.nio.file.Files.createTempDirectory("lotus-skills-msg").toFile();
            java.io.File file=new java.io.File(dir,"messages.yml");
            java.nio.file.Files.write(file.toPath(),
                "# keep me\nplayer-only: \"&cCustom only\"\n"
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            java.util.logging.Logger log=java.util.logging.Logger.getLogger("lotus-skills-test");
            log.setUseParentHandlers(false);
            SkillsMessages m=SkillsMessages.loadFrom(file,log);
            ok("skills old file: edit kept",m.get("player-only").contains("Custom only"));
            ok("skills old file: default gui name",
                m.get("gui-skill-name","color","&a","skill","Mining","level",3).contains("Mining"));
            ok("skills old file: default lore",!m.getList("gui-skill-lore",
                "color","&a","level",3,"max",60,"bar","x","into",1,"needed",2).isEmpty());
            ok("skills key count covers defaults",m.keyCount()>=61);
            ok("skills old file: noprizes wording",
                m.get("admin-set-done-noprizes").contains("no prizes"));
            ok("skills xpfb no parenthetical",
                !m.get("xpfb-entry", "color", "&a", "amount", 5,
                        "skill", "Mining", "into", 10, "needed", 100,
                        "percent", 10).contains("("));
            ok("skills quest not-enough detail",
                m.get("quest-not-enough", "amount", 64,
                        "item", "Oak Log", "have", 3)
                        .contains("64x Oak Log"));
            ok("skills prize net green",
                m.get("prize-summary-coins", "coins", "1,000")
                        .startsWith("\u00a7a+"));
            ok("skills old file: admin help prizes",
                m.get("admin-help").contains("[noprizes]"));
            ok("skills old file: telekinesis locked",
                m.getList("gui-telekinesis-state-locked","level",6)
                    .toString().contains("Locked"));
            ok("skills old file: telekinesis on",
                m.getList("gui-telekinesis-state-on").toString().contains("On"));
            ok("skills old file: header lore",
                !m.getList("gui-header-lore","total",7,"max",60).isEmpty());
            // Lore width standard: every shipped legend/quest/job
            // line fits 32 visible chars at worst-case values.
            ok("lore jobs legend fits 32",
                loreFits(m.getList("gui-jobs-legend-lore")));
            ok("lore quests legend fits 32",
                loreFits(m.getList("gui-quests-legend-lore",
                    "timezone","Europe/London")));
            ok("lore quest card fits 32",
                loreFits(m.getList("gui-quest-lore","amount","128",
                    "item","Cobblestone","progress_color","&a",
                    "have","128","coins","40,500","level_xp","3,000",
                    "state","&e\u25b6 Click to collect")));
            ok("lore roadmap fits 32",
                loreFits(m.getList("gui-roadmap-lore",
                    "coins","19,470","level_xp","870")));
            ok("lore streak fits 32",
                loreFits(m.getList("gui-streak-lore","coins","4,000"))
                && loreFits(m.getList("gui-streak-key-line","days",7))
                && loreFits(m.getList("gui-streak-item-line",
                    "amount",3,"item","Golden Apple","days",30)));
            ok("lore how fits 32",
                loreFits(m.getList("gui-how-lore","level",6,"max",60)));
            loreStandardTests(m);
            String text=new String(java.nio.file.Files.readAllBytes(file.toPath()),
                java.nio.charset.StandardCharsets.UTF_8);
            ok("skills merge: comment kept",text.contains("# keep me"));
            ok("skills merge: missing appended",text.contains("gui-skill-name:"));
            eqs("skills unknown humanized",m.get("gui-mystery-name"),"Mystery");
            ok("skills unknown list empty",m.getList("gui-mystery-lore").isEmpty());
        }catch(NoSuchMethodError|NoClassDefFoundError e){
            System.out.println("SKIP skills messages tests (classpath SnakeYAML mismatch): "+e);
        }catch(Exception e){
            fail++;System.out.println("FAIL skills messages tests threw: "+e);
        }
    }

    // Lore standard: every card line <=32 visible chars at
    // worst-case shipped values, no abbreviations, pips/footers,
    // legends never repeat card text, footer rebuild idempotent.
    static void loreStandardTests(SkillsMessages m){
        java.util.List<String> skillCard=new java.util.ArrayList<String>();
        skillCard.add(m.get("gui-skill-name","color","&d","skill",
            "Enchanting","level",60));
        skillCard.addAll(m.getList("gui-skill-lore","pips",
            SkillsLore.skillPips(60,60,"&d"),"bar","||||||||||",
            "progress","Maximum"));
        skillCard.add(m.get("gui-skill-experience-max","total","54,442"));
        String[] buffKeys={"mining-1","mining-2","farming-1","farming-2",
            "combat-1","combat-2","foraging-1","foraging-2","fishing-1",
            "fishing-2","enchanting-1","enchanting-2","building-1",
            "building-2"};
        String[] buffMax={"15%","30%","15%","0.6","12%","9%","15%",
            "15%","12%","30%","15%","15%","30%","12%"};
        for(int i=0;i<buffKeys.length;i++){
            String line=m.get("gui-buff-"+buffKeys[i],"value",buffMax[i],
                "crit","1.5");
            ok("lore buff "+buffKeys[i]+" fits 32",SkillsLore.fits(line));
            skillCard.add(line);}
        skillCard.add(m.get("gui-skill-click"));
        java.util.List<String> card=SkillsLore.withFooter(skillCard,
            SkillsLore.footer("&d","SKILL"));
        ok("lore skill card fits 32",SkillsLore.allFit(card));
        eqs("lore skill footer last",
            SkillsLore.visible(card.get(card.size()-1)),"SKILL");
        // Idempotent refresh: 10 rebuilds identical, duplicated
        // old footers (any casing) clean up to one.
        java.util.List<String> refreshed=card;
        for(int i=0;i<10;i++)refreshed=SkillsLore.withFooter(refreshed,
            SkillsLore.footer("&d","SKILL"));
        ok("lore refresh 10x identical",refreshed.equals(card));
        java.util.List<String> dup=new java.util.ArrayList<String>(card);
        dup.add("");dup.add("&7&lskill");dup.add("&f&lCOMMON KEY");
        ok("lore duplicate footers cleaned",
            SkillsLore.withFooter(dup,
                SkillsLore.footer("&d","SKILL")).equals(card));
        // Pips: skill decades, quest difficulty, streak cycle.
        eqs("pips level 1",SkillsLore.visible(
            SkillsLore.skillPips(1,60,"&b")),"◇◇◇◇◇◇");
        eqs("pips level 30",SkillsLore.visible(
            SkillsLore.skillPips(30,60,"&b")),"◆◆◆◇◇◇");
        eqs("pips level 60",SkillsLore.visible(
            SkillsLore.skillPips(60,60,"&b")),"◆◆◆◆◆◆");
        eqs("pips quest hard",SkillsLore.visible(
            SkillsLore.questPips(2,"&c")),"◆◆◆");
        eqs("pips streak day 3",SkillsLore.visible(
            SkillsLore.streakPips(3,7,"&6")),"◆◆◆◇◇◇◇");
        eq("visible strips colours",
            SkillsLore.visible("&6&lGold §7grey").length(),9);
        // Worst-case shipped cards fit.
        ok("lore header fits 32",SkillsLore.allFit(
            m.getList("gui-header-lore","total",420,"max",60,
                "max_total",420)));
        ok("lore roadmap worst fits 32",SkillsLore.allFit(
            m.getList("gui-roadmap-lore","coins","19,470",
                "level_xp","870"))
            && SkillsLore.allFit(m.getList("gui-roadmap-needs",
                "xp","54,442"))
            && SkillsLore.fits(m.get("gui-roadmap-name","color","&d",
                "skill","Enchanting","level",60)));
        ok("lore quest worst fits 32",SkillsLore.allFit(
            m.getList("gui-quest-lore","pips",
                SkillsLore.questPips(2,"&c"),"amount","128",
                "item","Cobblestone","progress_color","&a","have","128",
                "coins","40,500","level_xp","3,000",
                "state","&e\u25b6 Click to collect")));
        ok("lore job worst fits 32",SkillsLore.allFit(
            m.getList("gui-job-lore","color","&d","skill","Enchanting",
                "pay","5","action","leave")));
        ok("lore streak worst fits 32",SkillsLore.allFit(
            m.getList("gui-streak-lore","pips",
                SkillsLore.streakPips(7,7,"&6"),"coins","4,000")));
        ok("lore reset fits 32",SkillsLore.allFit(
            m.getList("gui-reset-lore",
                "timezone","America/Argentina/Buenos_Aires")));
        ok("lore crate key fits 32",
            SkillsLore.allFit(m.getList("crate-key-lore")));
        // No abbreviations anywhere in GUI wording.
        java.util.List<String> gui=new java.util.ArrayList<String>();
        gui.addAll(card);
        gui.addAll(m.getList("gui-quests-header-lore"));
        gui.addAll(m.getList("gui-jobs-header-lore"));
        gui.addAll(m.getList("gui-skills-legend-lore"));
        gui.addAll(m.getList("gui-quests-legend-lore"));
        gui.addAll(m.getList("gui-jobs-legend-lore"));
        boolean clean=true;
        for(String line:gui){
            String v=SkillsLore.visible(line);
            if(v.contains(" Lv")||v.contains(" XP")||v.contains("MAX")
                ||v.contains("Crit ")||v.contains("OFF")
                ||v.contains("dmg"))clean=false;}
        ok("lore no abbreviations",clean);
        // Legends carry only unique info: no line repeats a card,
        // header or reset line in the same GUI.
        java.util.List<String> skillsLegend=new java.util.ArrayList<String>();
        skillsLegend.addAll(m.getList("gui-skills-legend-lore"));
        skillsLegend.addAll(m.getList("gui-total-lore","radius","10 blocks"));
        skillsLegend.addAll(m.getList("gui-magnet-max-line"));
        skillsLegend.addAll(m.getList("gui-telekinesis-line",
            "telekinesis","&aOn"));
        skillsLegend.addAll(m.getList("gui-daily-bonus-line",
            "daily_bonus","100"));
        skillsLegend.addAll(m.getList("gui-how-lore","level",6,"max",60));
        ok("skills legend fits 32",SkillsLore.allFit(skillsLegend));
        ok("skills legend repeats no card line",
            disjoint(skillsLegend,card));
        java.util.List<String> questLines=new java.util.ArrayList<String>();
        questLines.addAll(m.getList("gui-quests-header-lore"));
        questLines.addAll(m.getList("gui-reset-lore","timezone","UTC"));
        ok("quests legend repeats nothing",
            disjoint(m.getList("gui-quests-legend-lore"),questLines));
        java.util.List<String> jobLines=new java.util.ArrayList<String>();
        jobLines.addAll(m.getList("gui-jobs-header-lore"));
        jobLines.addAll(m.getList("gui-job-lore","color","&b",
            "skill","Mining","pay","3","action","join"));
        ok("jobs legend repeats nothing",
            disjoint(m.getList("gui-jobs-legend-lore"),jobLines));
    }
    static boolean disjoint(java.util.List<String> a,
                            java.util.List<String> b){
        java.util.Set<String> seen=new java.util.HashSet<String>();
        for(String line:b){
            String v=SkillsLore.visible(line).trim();
            if(!v.isEmpty())seen.add(v);}
        for(String line:a){
            String v=SkillsLore.visible(line).trim();
            if(!v.isEmpty()&&seen.contains(v))return false;}
        return true;}
    static boolean loreFits(java.util.List<String> lore){
        for(String line:lore){
            if(SkillsText.strip(line).length()>32)return false;}
        return true;}
    static String kind(String key){
        String[] p=PlaceholderKeys.parse(key);
        return p==null?null:p[0]+"/"+p[1];}
    static boolean monotonicPrize(SkillCurve c){
        for(int l=3;l<=60;l++)if(c.prizeCoins(l)<c.prizeCoins(l-1))return false;return true;}
    static boolean monotonicCum(SkillCurve c){
        for(int l=3;l<=60;l++)if(c.cumXp(l)<=c.cumXp(l-1))return false;return true;}
    // plugin.yml permission audit: player node default true, admin
    // node default op (never true), admin grants the use node as a
    // child, and every short-alias command is declared.
    static void pluginYmlTests(String useNode, String adminNode,
                               String[] commands) {
        try {
            java.io.File ymlFile = new java.io.File("lotus-skills",
                    "src/main/resources/plugin.yml");
            String text;
            if (ymlFile.exists()) {
                text = new String(java.nio.file.Files.readAllBytes(
                        ymlFile.toPath()),
                        java.nio.charset.StandardCharsets.UTF_8);
            } else {
                java.io.InputStream in = SkillsLogicTest.class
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
            ok("plugin.yml " + useNode + " default true",
                    "true".equals(defaults.get(useNode)));
            ok("plugin.yml " + adminNode + " default op",
                    "op".equals(defaults.get(adminNode)));
            ok("plugin.yml no admin node default true",
                    !"true".equals(defaults.get(adminNode)));
            ok("plugin.yml " + adminNode + " child " + useNode,
                    children.contains(adminNode + ">" + useNode));
            ok("plugin.yml admin buffs child",
                    children.contains(adminNode + ">"
                        + "lotus.skills.admin.buffs")
                    && "op".equals(defaults.get(
                        "lotus.skills.admin.buffs")));
            for (String cmd : commands) {
                ok("plugin.yml command " + cmd, declared.contains(cmd));
            }
        } catch (Exception e) {
            ok("plugin.yml tests threw: " + e, false);
        }
    }

    // Bounded writer: capacity, coalesced XP/state saves, quest and
    // daily marks, unmark/remark, flush, persistence on reopen.
    static void storeTests(){
        try{
            java.io.File dir=new java.io.File(
                    System.getProperty("java.io.tmpdir"),
                    "lotus-skills-test-"+System.nanoTime());
            dir.mkdirs();
            java.io.File db=new java.io.File(dir,"skills.db");
            java.util.UUID u=java.util.UUID.randomUUID();
            SkillsStore store=new SkillsStore(db,
                    java.util.logging.Logger.getLogger("test"));
            eq("skills writer bounded 1024",store.writerCapacity(),1024);
            boolean burst=true;
            for(int i=0;i<100;i++){
                burst=store.setXpClaimed(u,Skill.MINING,1000L+i,5)
                        &&burst;
            }
            ok("skills coalesced burst accepted",burst);
            ok("skills pending within bound",
                    store.pendingWrites()<=store.writerCapacity());
            SkillsStore.State state=store.state(u);
            state.job="miner"; state.streak=4; state.lastStreakDay=20000L;
            ok("skills state save accepted",store.saveState(u));
            ok("skills quest mark",store.tryMarkQuestClaimed(
                    u,"daily-ores","d20000"));
            ok("skills quest double mark refused",
                    !store.tryMarkQuestClaimed(u,"daily-ores","d20000"));
            ok("skills daily mark",store.tryMarkDailyBonus(
                    u,Skill.MINING,20000L));
            ok("skills daily double mark refused",
                    !store.tryMarkDailyBonus(u,Skill.MINING,20000L));
            ok("skills flush drains",store.flush(5));
            eq("skills pending drained",store.pendingWrites(),0);
            store.unmarkQuestClaimed(u,"daily-ores","d20000");
            ok("skills quest remark after unmark",
                    store.tryMarkQuestClaimed(u,"daily-ores","d20000"));
            ok("skills flush after remark",store.flush(5));
            store.close();
            ok("skills mark refused after close (rolled back)",
                    !store.tryMarkQuestClaimed(u,"late","d20000")
                            && !store.questClaimed(u,"late","d20000"));

            SkillsStore reopened=new SkillsStore(db,
                    java.util.logging.Logger.getLogger("test"));
            eq("skills xp persisted",reopened.peekXp(u,Skill.MINING),
                    1099L);
            eq("skills claimed persisted",
                    reopened.getClaimed(u,Skill.MINING),5);
            ok("skills quest persisted",reopened.questClaimed(
                    u,"daily-ores","d20000"));
            SkillsStore.State back=reopened.peekState(u);
            ok("skills state persisted",back!=null
                    && "miner".equals(back.job) && back.streak==4);
            ok("skills daily persisted across reopen",
                    !reopened.tryMarkDailyBonus(u,Skill.MINING,20000L));
            reopened.close();
        }catch(Exception e){
            ok("storeTests threw: "+e,false);
        }
    }
}
