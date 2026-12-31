package io.github.ik4w4.lotus.modules.enchants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import io.github.ik4w4.lotus.enchants.*;
import io.github.ik4w4.lotus.platform.*;
import net.minecraft.commands.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import java.util.*;
import java.util.function.Consumer;
/** LotusEnchants common port. Catalogue/prices from EnchantDef + config.yml
 *  costs.*; storage = It.tag "enchants" ("lifesteal:3,..." EnchantMath format,
 *  same as Paper PDC) + lore lines. Ultimates I-III, one per item, conflicts
 *  and max 8/item via EnchantMath/EnchantDef. Remove refunds 50% coins + XP
 *  points (minimum-points basis, no amplifier).
 *  Effects enforced through the Fx pipeline (damage pool, protection,
 *  thorns, fortune/looting duplicate, replenish, growth/sugar/depth,
 *  wisdom/experience XP scopes). Anvil/grindstone/books via menu
 * tick-watch (both loaders, Paper full-or-cancel merge). */
public final class EnchantsModule implements Lotus.Module {
  public String id(){return "lotusenchants";}
  // Paper config keys/defaults: limits.max-enchants-per-item,
  // costs.refund-percent, costs.<rarity>.{coins,xp-levels},
  // enchants.<id>.{strength,cost-multiplier}.
  static int maxPerItem(){return (int)Math.max(1,Math.min(28,
    Cfg.lng("limits.max-normal-enchants-per-item",
      Cfg.lng("limits.max-enchants-per-item",8))));}
  static double refundPercent(){return Math.max(0,Math.min(90,
    Cfg.dbl("costs.refund-percent",50)));}
  static long baseCoins(EnchantDef.Rarity r){long def=switch(r){
    case COMMON->100;case UNCOMMON->250;case RARE->600;case EPIC->1500;
    case LEGENDARY->3000;case ULTIMATE->10000;};
    return Math.max(0,Math.min(1000000000L,Cfg.lng("costs."+r.name().toLowerCase(Locale.ROOT)+".coins",def)));}
  static int baseXp(EnchantDef.Rarity r){int def=switch(r){
    case COMMON->1;case UNCOMMON->2;case RARE->3;case EPIC->5;
    case LEGENDARY->8;case ULTIMATE->15;};
    return (int)Math.max(0,Math.min(1000,Cfg.lng("costs."+r.name().toLowerCase(Locale.ROOT)+".xp-levels",def)));}
  static double mult(EnchantDef d){return Math.max(0,Math.min(100,
    Cfg.dbl("enchants."+d.id+".cost-multiplier",1.0)));}
  /** Live effects.* tuning (Paper config.yml keys/defaults). */
  static double eff(String key,double def){
    double v=Cfg.dbl("effects."+key,def);
    return Double.isNaN(v)||Double.isInfinite(v)?def:v;}
  static String fmt(long n){return String.format(Locale.US,"%,d",n);}
  /** Secondary exact number for card lore (live caps). */
  static double extraFor(EnchantDef d,int tier){
    return switch(d){
      case LIFESTEAL->eff("lifesteal-cap",4);
      case CRITICAL->eff("critical-bonus-percent",50);
      case GIANT_KILLER->eff("giant-killer-cap-percent",100);
      case THUNDERLORD->eff("thunderlord-hits",3);
      case VENOM->EnchantLore.venomLevel(tier);
      case COMBO->eff("combo-max-stacks",10);
      case SOUL_EATER->eff("soul-eater-cap",40);
      case PROTECTION_PLUS->eff("protection-cap-percent",60);
      case FEATHER_FALLING_PLUS->Math.min(75,eff("fall-reduction-cap-percent",75));
      case WISDOM->Math.min(100,eff("wisdom-cap-percent",100));
      case THORNS_PLUS->eff("thorns-plus-cap-percent",25);
      case CHIMERA->eff("chimera-cap-percent",30);
      case FATAL_TEMPO->eff("fatal-tempo-max-stacks",5);
      case INFERNO->eff("inferno-hits",5);
      case SWARM->eff("swarm-cap-percent",60);
      case LEGION->eff("legion-cap-percent",15);
      case LAST_STAND->eff("last-stand-cap-percent",40);
      default->0;};}
  long ticks; final Random random=new Random();

  static String material(ItemStack st){
    String id=It.idOf(st); int i=id.indexOf(':');
    return (i>=0?id.substring(i+1):id).toUpperCase(Locale.ROOT);}
  static Map<EnchantDef,Integer> enchantsOf(ItemStack st){
    return st==null||st.isEmpty()?new EnumMap<>(EnchantDef.class)
      :EnchantMath.parse(It.tag(st,"enchants"));}
  /** Rewrite tag + lore; foreign lore kept, old Lotus lines
   *  stripped anywhere (idempotent: refresh 10x = same lore,
   *  duplicated footers clean up), rarity by enchant count,
   *  name recoloured to rarity (rename text preserved). */
  static void applyToItem(ItemStack st,Map<EnchantDef,Integer> map){
    It.tag(st,"enchants",EnchantMath.serialize(map));
    List<Component> lore=new ArrayList<>();
    ItemLore old=st.get(DataComponents.LORE);
    if(old!=null)for(Component line:old.lines()){
      String plain=line.getString();
      if(plain.isBlank())continue;
      if(EnchantLore.isLotusLoreLine(plain))continue;
      lore.add(line);}
    if(!map.isEmpty()){
      // Names only, shared renderer: identical to Paper.
      for(String line:EnchantLore.loreBlock(map,material(st)))
        lore.add(Txt.c(line));}
    if(lore.isEmpty())st.remove(DataComponents.LORE);
    else st.set(DataComponents.LORE,new ItemLore(lore));
    // Rarity name colour (books keep book identity).
    if(!material(st).equals("ENCHANTED_BOOK")){
      String original=It.tag(st,"enchants_name");
      if(map.isEmpty()){
        if(original!=null){
          if(original.isEmpty())st.remove(DataComponents.CUSTOM_NAME);
          else st.set(DataComponents.CUSTOM_NAME,Txt.c(original));
          It.tag(st,"enchants_name","");}}
      else{
        if(original==null){
          Component cur=st.get(DataComponents.CUSTOM_NAME);
          original=cur==null?"":cur.getString();
          It.tag(st,"enchants_name",original);}
        String base=original.isEmpty()
          ?EnchantLore.prettyName(material(st)):original;
        st.set(DataComponents.CUSTOM_NAME,Txt.c(
          EnchantLore.itemRarity(map).color+base));}}}
  static boolean enchantEnabled(EnchantDef d){
    return Cfg.bool("enchants."+d.name().toLowerCase(Locale.ROOT)+".enabled",true);}
  final Map<UUID,String> guiTab=new HashMap<>();
  static boolean inTab(String tab,EnchantDef d){
    if(tab.equals("Ultimate"))return d.isUltimate();
    if(d.isUltimate())return false; // Ultimate tab only
    return switch(tab){
      case "Weapon"->d.applies==EnchantDef.Applies.WEAPON
        ||d.applies==EnchantDef.Applies.WEAPON_TOOL;
      case "Tool"->d.applies==EnchantDef.Applies.TOOL
        ||d.applies==EnchantDef.Applies.HOE
        ||d.applies==EnchantDef.Applies.WEAPON_TOOL;
      case "Armor"->d.applies==EnchantDef.Applies.ARMOR
        ||d.applies==EnchantDef.Applies.BOOTS;
      default->false;};}
  static int[] cardSlots(int count){
    count=Math.min(count,21);
    if(count<=0)return new int[0];
    int rows=count<=7?1:3,startRow=rows==1?3:2,at=0;
    int[] slots=new int[count];
    for(int r=0;r<rows;r++){
      int inRow=count/rows+(r<count%rows?1:0);
      int startCol=1+(7-inRow)/2;
      for(int i=0;i<inRow;i++)slots[at++]=(startRow+r)*9+startCol+i;}
    return slots;}
  void openGui(ServerPlayer p){
    ItemStack held=p.getMainHandItem();
    String mat=held.isEmpty()?"":material(held);
    guiTab.put(p.getUUID(),EnchantMath.isArmor(mat)?"Armor"
      :EnchantMath.isWeapon(mat)?"Weapon":"Tool");
    openGuiTab(p);}
  void openGuiTab(ServerPlayer p){
    if(!Perm.require(p,Perm.ENCHANTS_USE))return;
    if(!Cfg.feat("enchants-gui")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    ItemStack held=p.getMainHandItem();
    if(held.isEmpty()||!EnchantMath.hasApplicableEnchant(material(held))){
      Lotus.msg(p,"&c✖ Hold gear, then &e/lotus enchants");return;}
    if(held.getCount()>1){Lotus.msg(p,"&c✖ Unstack the item first, then &e/lotus enchants");return;}
    String mat=material(held);
    String tab=guiTab.getOrDefault(p.getUUID(),"Weapon");
    List<EnchantDef> list=new ArrayList<>();
    for(EnchantDef d:EnchantDef.values())
      if(inTab(tab,d)&&EnchantMath.appliesTo(d,mat))list.add(d);
    Map<EnchantDef,Integer> have=enchantsOf(held);
    Gui gui=new Gui(6,Cfg.get("gui.titles.enchants","&d&l✦ ENCHANTS ✦")).key("enchants").label("Enchants").reopen(()->openGuiTab(p));
    gui.frame("enchanted_book","&d&l✦ "+mat.toLowerCase(Locale.ROOT).replace('_',' ')+" ✦");
    gui.back("Menu",()->{if(Lotus.has("lotuscore"))io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(p);else p.closeContainer();});
    ItemStack preview=held.copy(); preview.setCount(1);
    List<Component> prev=new ArrayList<>();
    prev.add(Txt.c("&d&lNormal &7"+EnchantMath.normalCount(have)+"/"+maxPerItem()
      +" &d&lUlt "+EnchantMath.ultimateCount(have)+"/1"));
    if(have.isEmpty())prev.add(Txt.c("&fNone yet"));
    else{
      List<String> singles=new ArrayList<>();
      for(Map.Entry<EnchantDef,Integer> e:EnchantMath.ordered(have).entrySet())
        singles.add("&7- "+(e.getKey().isUltimate()?"&d&l":"&9")+e.getKey().display
          +" "+EnchantMath.roman(e.getValue()));
      List<String> pairs=EnchantLore.pairLines(singles," &7· ");
      for(String line:pairs.subList(0,Math.min(4,pairs.size())))
        prev.add(Txt.c(line));}
    prev.add(Txt.c("&7Bal &6"+fmt(Data.of(p.getUUID()).coins())
      +" Coins &7· &b"+p.experienceLevel+" XP lvl"));
    preview.set(DataComponents.LORE,new ItemLore(prev));
    gui.set(4,preview);
    String[] tabs={"Weapon","Tool","Armor","Ultimate"};
    String[] tabIcons={"netherite_sword","diamond_pickaxe","diamond_chestplate","end_crystal"};
    int[] tabSlots={10,12,14,16};
    Map<Integer,String> tabBySlot=new HashMap<>();
    for(int i=0;i<tabs.length;i++){
      tabBySlot.put(tabSlots[i],tabs[i]);
      int count=0;
      for(EnchantDef d:EnchantDef.values())
        if(inTab(tabs[i],d)&&EnchantMath.appliesTo(d,mat))count++;
      boolean active=tabs[i].equals(tab);
      gui.set(tabSlots[i],It.make(tabIcons[i],1,
        (active?"&d":"&7")+"&l"+tabs[i],
        "&7For "+mat.toLowerCase(Locale.ROOT).replace('_',' ')+": &f"+count
          +(active?" &a✔ Active tab":""),
        active?"&7Viewing now":"&e▶ View "+tabs[i]+" enchants"));}
    int[] slots=cardSlots(list.size());
    Map<Integer,EnchantDef> bySlot=new HashMap<>();
    if(list.isEmpty())gui.set(31,It.make("enchanting_table",1,
      "&c&lNo enchants here","&7No "+tab+" enchants for this item.",
      "&e▶ Pick another tab above"));
    for(int i=0;i<list.size()&&i<slots.length;i++){
      EnchantDef d=list.get(i); int tier=have.getOrDefault(d,0);
      bySlot.put(slots[i],d);
      // SkyBlock card, same shape as Paper (EnchantLore):
      // pips, exact effect, cost, click, blank, short footer.
      List<String> lore=new ArrayList<>();
      lore.add("&5"+pips(tier,d.maxTier)+" &7("+tier+"/"+d.maxTier+")");
      if(tier>0&&tier<d.maxTier){lore.add("&7"+effectText(d,tier));
        lore.add("&7Next tier: &a"+effectText(d,tier+1));}
      else if(tier>=d.maxTier)lore.add("&7"+effectText(d,tier));
      else lore.add("&7"+effectText(d,tier+1));
      EnchantDef conflict=EnchantMath.conflictIn(have,d);
      boolean full=tier==0&&EnchantMath.slotFull(have,d,maxPerItem());
      boolean buyable=enchantEnabled(d)&&tier<d.maxTier&&conflict==null&&!full;
      if(tier<d.maxTier){
        long coins=Cfg.scaleShopPrice(EnchantMath.coinCost(baseCoins(d.rarity),tier+1,mult(d)));
        int xp=EnchantMath.xpLevelCost(baseXp(d.rarity),tier+1);
        String cost="&7Cost &6"+fmt(coins)+" Coins &7· &b"+xp+" XP";
        long bal=Data.of(p.getUUID()).coins();
        if(buyable&&bal<coins)cost+=" &c(need &6"+fmt(coins-bal)+" Coins&c)";
        if(buyable&&p.experienceLevel<xp)cost+=" &c(need "+(xp-p.experienceLevel)+" more XP)";
        lore.add(cost);}
      if(!enchantEnabled(d))lore.add("&c✖ Locked - disabled by admin");
      else if(conflict!=null&&tier==0)lore.add("&c✖ Conflicts: "+conflict.display);
      else if(full)lore.add("&c✖ Full ("+EnchantMath.normalCount(have)+"/"+maxPerItem()+" + Ult)");
      if(buyable&&tier>0)lore.add("&e▶ Left: buy &7· &eRight: remove");
      else if(buyable)lore.add("&e▶ Left: buy next tier");
      else if(tier>0)lore.add("&e▶ Right-click: remove");
      if(tier>0){
        long paid=Cfg.scaleShopPrice(
          EnchantMath.totalCoinCost(baseCoins(d.rarity),tier,mult(d)));
        long rc=EnchantMath.refund(paid,refundPercent());
        long rx=EnchantMath.refund(EnchantMath.minimumXpPointsSpent(
          baseXp(d.rarity),tier),refundPercent());
        lore.add("&7Refund ("+EnchantMath.trimNumber(refundPercent())
          +"% of "+fmt(paid)+" paid):");
        lore.add("&a+"+fmt(rc)+" Coins back");
        lore.add("&a+"+fmt(rx)+" XP points back");}
      else lore.add("");
      lore.add(EnchantLore.footer(d,tab));
      lore=EnchantLore.wrapAll(lore);
      gui.set(slots[i],It.make(enchantEnabled(d)
        ?d.iconMaterial.toLowerCase(Locale.ROOT):"gray_dye",
        1,(enchantEnabled(d)?tier>=d.maxTier?"&6":d.isUltimate()?"&d&l":"&9":"&7")
          +"&l"+d.display+(tier>0?" &f"+EnchantMath.roman(tier):""),
        lore.toArray(new String[0])));}
    gui.set(49,It.make("book",1,"&e&lHow enchants work",
      "&eLeft-click: &7buy next tier",
      "&eRight/Shift-click: &7remove (part refund)",
      "&7Grindstone strips (no refund)",
      "&7Cost: &6Coins &7+ &bXP levels&7/tier",
      "&7Max &f"+maxPerItem()+" normal &7+ &d1 Ultimate",
      "&7Conflicts cannot share an item"));
    gui.onClick((pl,slot,shift,right)->{
      if(slot==45){if(Lotus.has("lotuscore"))
          io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(pl);
        else pl.closeContainer();return;}
      String newTab=tabBySlot.get(slot);
      if(newTab!=null){
        if(!newTab.equals(guiTab.get(pl.getUUID()))){
          guiTab.put(pl.getUUID(),newTab);openGuiTab(pl);}
        return;}
      EnchantDef d=bySlot.get(slot); if(d==null)return;
      if(right||shift)remove(pl,d); else buy(pl,d);
      openGuiTab(pl);});
    gui.open(p);}
  static String effectText(EnchantDef d,int tier){
    double v=EnchantMath.effectValue(d,tier,str(d));
    if(d==EnchantDef.SCAVENGER)v=Cfg.scaleCoins(Math.round(v));
    return EnchantLore.effect(d,v,extraFor(d,tier));}
  static String pips(int tier,int max){
    StringBuilder b=new StringBuilder();
    for(int i=0;i<max;i++)b.append(i<tier?"●":"○"); return b.toString();}

  void buy(ServerPlayer p,EnchantDef d){
    if(!enchantEnabled(d)){Lotus.msg(p,"&c✖ "+d.display+" is disabled by an admin.");return;}
    ItemStack held=p.getMainHandItem();
    if(held.isEmpty()||!EnchantMath.appliesTo(d,material(held))){
      Lotus.msg(p,"&c✖ Hold gear, then &e/lotus enchants");return;}
    if(held.getCount()>1){Lotus.msg(p,"&c✖ Unstack the item first");return;}
    Map<EnchantDef,Integer> have=enchantsOf(held);
    int tier=have.getOrDefault(d,0);
    if(tier>=d.maxTier){Lotus.msg(p,"&e"+d.display+" maxed &7· &f"
      +EnchantMath.roman(tier));return;}
    EnchantDef conflict=EnchantMath.conflictIn(have,d);
    if(conflict!=null){Lotus.msg(p,"&c✖ "+d.display+" conflicts with "
      +conflict.display+".");return;}
    if(tier==0&&EnchantMath.slotFull(have,d,maxPerItem())){
      Lotus.msg(p,"&c✖ Normal full &7· max &f"+maxPerItem()+" &7+ 1 Ultimate");return;}
    long coins=Cfg.scaleShopPrice(EnchantMath.coinCost(baseCoins(d.rarity),tier+1,mult(d)));
    int xp=EnchantMath.xpLevelCost(baseXp(d.rarity),tier+1);
    Data data=Data.of(p.getUUID());
    if(data.coins()<coins){Lotus.msg(p,"&c✖ "+d.display+" "
      +EnchantMath.roman(tier+1)+": &6"+fmt(coins)+" Coins&c, have &6"+fmt(data.coins()));return;}
    if(p.experienceLevel<xp){Lotus.msg(p,"&c✖ "+d.display+" "
      +EnchantMath.roman(tier+1)+": &b"+xp+" XP levels&c, have &b"
      +p.experienceLevel);return;}
    if(!data.take(coins))return;
    p.giveExperienceLevels(-xp);
    have.put(d,tier+1); applyToItem(held,have);
    Lotus.msg(p,"&a✔ "+d.display+" "+EnchantMath.roman(tier+1)+" &7· &c-"+fmt(coins)
      +" Coins &7· &c-"+xp+" XP levels &7· Bal &6"+fmt(data.coins()));}
  void remove(ServerPlayer p,EnchantDef d){
    ItemStack held=p.getMainHandItem();
    if(held.isEmpty()||held.getCount()>1||!EnchantMath.appliesTo(d,material(held))){
      Lotus.msg(p,"&c✖ Hold the single enchanted item, then remove.");return;}
    Map<EnchantDef,Integer> have=enchantsOf(held);
    int tier=have.getOrDefault(d,0);
    if(tier<=0){Lotus.msg(p,"&c✖ No "+d.display+" here.");return;}
    long coins=EnchantMath.refund(Cfg.scaleShopPrice(
      EnchantMath.totalCoinCost(baseCoins(d.rarity),tier,mult(d))),refundPercent());
    long xpPoints=EnchantMath.refund(
      EnchantMath.minimumXpPointsSpent(baseXp(d.rarity),tier),refundPercent());
    // Pay exact before stripping (Paper rule): purse cap keeps enchant.
    if(Data.of(p.getUUID()).coins()+coins>Data.MAX_COINS){
      Lotus.msg(p,"&c✖ Purse cap: refund &6"+fmt(coins)+" Coins&c would not fit. Enchant kept.");return;}
    coins=Lotus.coins(p,coins,"enchant refund");
    have.remove(d); applyToItem(held,have);
    if(xpPoints>0){
      // Paper parity: guard the exact refund so no XP booster
      // (Wisdom, Shop xp_boost, Skills Enchanting) boosts it past
      // the lore promise (buy/remove loop). Fx.xpTick excludes the
      // recorded points from the gain handed to every module.
      if(eligible(p))Fx.suppressXpBoost(p.getUUID(),
        Math.min(Integer.MAX_VALUE,xpPoints));
      p.giveExperiencePoints((int)Math.min(Integer.MAX_VALUE,xpPoints));}
    Lotus.msg(p,"&a✔ "+d.display+" removed &7· &a+"+fmt(coins)+" Coins &7· &a+"
      +fmt(xpPoints)+" XP points");}

  int tierOn(ItemStack st,EnchantDef d){
    if(!Cfg.feat("enchants-effects")||!enchantEnabled(d))return 0;
    return enchantsOf(st).getOrDefault(d,0);}
  int armorTier(ServerPlayer p,EnchantDef d){int t=0;
    for(EquipmentSlot s:new EquipmentSlot[]{EquipmentSlot.HEAD,EquipmentSlot.CHEST,
        EquipmentSlot.LEGS,EquipmentSlot.FEET})t+=tierOn(p.getItemBySlot(s),d);
    return t;}
  static double str(EnchantDef d){double v=Cfg.dbl("enchants."+d.id+".strength",d.defaultStrength);return Double.isNaN(v)||Double.isInfinite(v)?d.defaultStrength:Math.max(0,Math.min(100000,v));}
  static boolean eligible(ServerPlayer p){return !p.isCreative()&&!p.isSpectator();}
  public int phase(){return 1;}

  // ---- damage dealt: weapon pool (melee only, Paper rule) ----
  final Map<String,Long> lastHit=new HashMap<>();
  final Map<String,int[]> combo=new HashMap<>();
  final Map<String,Long> comboStamp=new HashMap<>();
  final Map<UUID,int[]> thunder=new HashMap<>(),tempo=new HashMap<>(),inferno=new HashMap<>();
  final Map<UUID,Long> thunderCd=new HashMap<>(),tempoStamp=new HashMap<>(),infernoCd=new HashMap<>();
  final Map<UUID,Double> soulCharge=new HashMap<>();
  final Map<UUID,Integer> depthCache=new HashMap<>();

  public void onDamage(Fx.Dmg d){
    // Victim side first (armor enchants), then attacker pool.
    if(d.victim instanceof ServerPlayer vp&&eligible(vp))victimDamage(vp,d);
    ServerPlayer p=d.attackerPlayer();
    if(p==null||!d.directPlayer()||p==d.victim||!eligible(p))return;
    if(d.is("thorns"))return;
    LivingEntity target=d.victim;
    ItemStack weapon=p.getMainHandItem();
    Map<EnchantDef,Integer> have=new EnumMap<>(EnchantDef.class);
    if(Cfg.feat("enchants-effects"))
      for(Map.Entry<EnchantDef,Integer> e:enchantsOf(weapon).entrySet())
        if(enchantEnabled(e.getKey()))have.put(e.getKey(),e.getValue());
    if(have.isEmpty()&&armorTier(p,EnchantDef.LEGION)<=0)return;
    long now=System.currentTimeMillis();
    String pair=p.getUUID()+"|"+target.getUUID();
    double bonus=0;
    int first=have.getOrDefault(EnchantDef.FIRST_STRIKE,0);
    if(first>0){
      Long last=lastHit.get(pair);
      if(last==null||now-last>eff("first-strike-window-seconds",10)*1000)bonus+=str(EnchantDef.FIRST_STRIKE)*first;
      lastHit.put(pair,now);
    }
    int giant=have.getOrDefault(EnchantDef.GIANT_KILLER,0);
    if(giant>0)bonus+=EnchantMath.giantKillerBonusPercent(
      p.getMaxHealth(),target.getMaxHealth(),giant,
      str(EnchantDef.GIANT_KILLER),eff("giant-killer-cap-percent",100));
    int execute=have.getOrDefault(EnchantDef.EXECUTE,0);
    if(execute>0&&target.getMaxHealth()>0)bonus+=EnchantMath.executeBonusPercent(
      target.getHealth()/target.getMaxHealth(),execute,str(EnchantDef.EXECUTE));
    int crit=have.getOrDefault(EnchantDef.CRITICAL,0);
    if(crit>0&&!d.critClaimed&&Fx.roll(str(EnchantDef.CRITICAL)*crit)){
      d.critClaimed=true; bonus+=eff("critical-bonus-percent",50);
    }
    int comboTier=have.getOrDefault(EnchantDef.COMBO,0);
    if(comboTier>0){
      int[] state=combo.get(pair); Long stamp=comboStamp.get(pair);
      int stacks=state!=null&&stamp!=null
        &&now-stamp<=eff("combo-window-seconds",4)*1000
        ?Math.min((int)eff("combo-max-stacks",10),state[0]+1):0;
      combo.put(pair,new int[]{stacks}); comboStamp.put(pair,now);
      bonus+=EnchantMath.comboBonusPercent(stacks,comboTier,str(EnchantDef.COMBO));
    }
    int chimera=have.getOrDefault(EnchantDef.CHIMERA,0);
    if(chimera>0)bonus+=EnchantMath.chimeraBonusPercent(
      Math.max(0,have.size()-1),chimera,str(EnchantDef.CHIMERA),eff("chimera-cap-percent",30));
    int swarm=have.getOrDefault(EnchantDef.SWARM,0);
    if(swarm>0){
      int mobs=0;
      for(LivingEntity e:Fx.nearbyLiving(p,(int)Math.round(eff("swarm-radius",8))))
        if(!(e instanceof ServerPlayer)&&e.isAlive())mobs++;
      bonus+=EnchantMath.swarmBonusPercent(mobs,swarm,
        str(EnchantDef.SWARM),(int)eff("swarm-max-mobs",10),
        eff("swarm-cap-percent",60));
    }
    int legion=armorTier(p,EnchantDef.LEGION);
    if(legion>0){
      int players=0;
      for(LivingEntity e:Fx.nearbyLiving(p,(int)Math.round(eff("legion-radius",10))))
        if(e instanceof ServerPlayer sp&&sp!=p&&!sp.isSpectator())players++;
      bonus+=EnchantMath.legionBonusPercent(players,legion,
        str(EnchantDef.LEGION),(int)eff("legion-max-players",5),
        eff("legion-cap-percent",15));
    }
    int ofa=have.getOrDefault(EnchantDef.ONE_FOR_ALL,0);
    if(ofa>0)bonus+=EnchantMath.oneForAllBonusPercent(ofa,str(EnchantDef.ONE_FOR_ALL));
    double flat=0;
    if(have.getOrDefault(EnchantDef.SOUL_EATER,0)>0){
      Double charge=soulCharge.remove(p.getUUID());
      if(charge!=null)flat+=charge;
    }
    if(bonus>0||flat>0)d.amount=(float)(d.amount*(1.0+bonus/100.0)+flat);
    int venom=have.getOrDefault(EnchantDef.VENOM,0);
    if(venom>0)target.addEffect(new MobEffectInstance(MobEffects.POISON,
      (int)(str(EnchantDef.VENOM)*venom*20),Math.min(2,venom-1),false,true,true));
    int lifesteal=have.getOrDefault(EnchantDef.LIFESTEAL,0);
    if(lifesteal>0){
      double heal=EnchantMath.lifestealHeal(d.amount,lifesteal,
        str(EnchantDef.LIFESTEAL),eff("lifesteal-cap",4));
      if(heal>0)p.heal((float)heal);
    }
    int thunderTier=have.getOrDefault(EnchantDef.THUNDERLORD,0);
    if(thunderTier>0){
      int hits=(thunder.containsKey(p.getUUID())?thunder.get(p.getUUID())[0]:0)+1;
      if(hits>=(int)eff("thunderlord-hits",3)&&now>=thunderCd.getOrDefault(p.getUUID(),0L)){
        thunderCd.put(p.getUUID(),now+(long)(eff("thunderlord-cooldown-seconds",2)*1000)); hits=0;
        double dmg=str(EnchantDef.THUNDERLORD)*thunderTier;
        Lotus.later(1,()->{
          if(!target.isAlive())return;
          LightningBolt bolt=net.minecraft.world.entity.EntityTypes.LIGHTNING_BOLT
            .create(target.level(),net.minecraft.world.entity.EntitySpawnReason.EVENT);
          if(bolt!=null){bolt.setVisualOnly(true);
            bolt.setPos(target.getX(),target.getY(),target.getZ());
            target.level().addFreshEntity(bolt);}
          Fx.guard(()->target.hurtServer(
            (net.minecraft.server.level.ServerLevel)target.level(),
            target.damageSources().lightningBolt(),(float)dmg));
        });
      }
      thunder.put(p.getUUID(),new int[]{hits});
    }
    int tempoTier=have.getOrDefault(EnchantDef.FATAL_TEMPO,0);
    if(tempoTier>0){
      int[] state=tempo.get(p.getUUID()); Long stamp=tempoStamp.get(p.getUUID());
      int stacks=state!=null&&stamp!=null
        &&now-stamp<=eff("fatal-tempo-window-seconds",4)*1000
        ?Math.min((int)eff("fatal-tempo-max-stacks",5),state[0]+1):1;
      tempo.put(p.getUUID(),new int[]{stacks}); tempoStamp.put(p.getUUID(),now);
      Fx.attrPct(p,Attributes.ATTACK_SPEED,"fatal_tempo",
        EnchantMath.fatalTempoBonusPercent(stacks,tempoTier,
          str(EnchantDef.FATAL_TEMPO),(int)eff("fatal-tempo-max-stacks",5)));
    }
    int infernoTier=have.getOrDefault(EnchantDef.INFERNO,0);
    if(infernoTier>0){
      int hits=(inferno.containsKey(p.getUUID())?inferno.get(p.getUUID())[0]:0)+1;
      if(hits>=(int)eff("inferno-hits",5)&&now>=infernoCd.getOrDefault(p.getUUID(),0L)){
        infernoCd.put(p.getUUID(),now+(long)(eff("inferno-cooldown-seconds",3)*1000)); hits=0;
        int fire=(int)Math.round(str(EnchantDef.INFERNO)*infernoTier*20);
        if(target.getRemainingFireTicks()<fire)target.igniteForTicks(fire);
        for(LivingEntity e:Fx.nearbyLiving(target,(int)Math.round(eff("inferno-radius",4)))){
          if(e==p||!e.isAlive())continue;
          if(e.getRemainingFireTicks()<fire)e.igniteForTicks(fire);
        }
      }
      inferno.put(p.getUUID(),new int[]{hits});
    }
  }

  // ---- damage taken: Protection+ / Last Stand / Feather+ / Thorns+ ----
  void victimDamage(ServerPlayer p,Fx.Dmg d){
    double prot=EnchantMath.protectionReductionPercent(
      armorTier(p,EnchantDef.PROTECTION_PLUS),
      str(EnchantDef.PROTECTION_PLUS),eff("protection-cap-percent",60));
    double last=0;
    if(p.getMaxHealth()>0)last=EnchantMath.lastStandReductionPercent(
      p.getHealth()/p.getMaxHealth(),armorTier(p,EnchantDef.LAST_STAND),
      str(EnchantDef.LAST_STAND),eff("last-stand-health-percent",40),
      eff("last-stand-cap-percent",40));
    if(d.fall()){
      int ff=tierOn(p.getItemBySlot(EquipmentSlot.FEET),
        EnchantDef.FEATHER_FALLING_PLUS);
      double red=EnchantMath.combinedFallReductionPercent(
        EnchantMath.featherFallingPercent(ff,
          str(EnchantDef.FEATHER_FALLING_PLUS)),0,
        EnchantMath.combinedReductionPercent(prot,last),
        eff("fall-reduction-cap-percent",75));
      if(red>0)d.amount*=(float)(1.0-red/100.0);
      return;
    }
    if(d.exempt()){
      // Protection+/Last Stand still apply; cap does not (Paper).
      double red=Math.min(95,EnchantMath.combinedReductionPercent(prot,last));
      if(red>0)d.amount*=(float)(1.0-red/100.0);
      return;
    }
    double red=EnchantMath.combinedDamageReductionPercent(
      eff("damage-reduction-cap-percent",75),prot,last);
    if(red>0)d.amount*=(float)(1.0-red/100.0);
    // Thorns+: melee reflect next tick, guarded (no loops).
    Entity attacker=d.source.getDirectEntity();
    int thorns=armorTier(p,EnchantDef.THORNS_PLUS);
    if(thorns>0&&attacker instanceof LivingEntity le&&le!=p&&!d.is("thorns")){
      double reflect=EnchantMath.thornsReflectDamage(d.amount,thorns,
        str(EnchantDef.THORNS_PLUS),eff("thorns-plus-cap-percent",25));
      if(reflect>0)Lotus.later(1,()->{
        if(!le.isAlive())return;
        if(le instanceof ServerPlayer sp&&sp.isCreative())return;
        Fx.guard(()->le.hurtServer(
          (net.minecraft.server.level.ServerLevel)le.level(),
          le.damageSources().thorns(p),(float)reflect));
      });
    }
  }

  // ---- kills: Scavenger / Soul Eater / Experience scope / Looting+ ----
  public void onKillEx(ServerPlayer killer,LivingEntity victim){
    ItemStack weapon=killer.getMainHandItem();
    boolean playerVictim=victim instanceof ServerPlayer;
    int soul=tierOn(weapon,EnchantDef.SOUL_EATER);
    if(soul>0&&!playerVictim)soulCharge.put(killer.getUUID(),EnchantMath.soulEaterBonus(
      victim.getMaxHealth(),soul,str(EnchantDef.SOUL_EATER),eff("soul-eater-cap",40)));
    int scav=tierOn(weapon,EnchantDef.SCAVENGER);
    if(scav>0&&eligible(killer)&&(!playerVictim
      ||Cfg.bool("effects.scavenger-on-players",false)))
      Data.of(killer.getUUID()).giveApplied(Cfg.scaleCoins(Math.round(str(EnchantDef.SCAVENGER)*scav)));
    if(tierOn(weapon,EnchantDef.EXPERIENCE)>0)
      Fx.markXpScope(killer,"experience",200);
  }
  public void onKillDrops(ServerPlayer killer,LivingEntity victim,
      List<ItemEntity> drops){
    int looting=tierOn(killer.getMainHandItem(),EnchantDef.LOOTING_PLUS);
    if(looting<=0||!eligible(killer))return;
    if(victim instanceof ServerPlayer
      &&!Cfg.bool("effects.looting-plus-on-players",false))return;
    if(!Fx.roll(str(EnchantDef.LOOTING_PLUS)*looting))return;
    List<ItemEntity> eligibleDrops=new ArrayList<>();
    for(ItemEntity e:drops)
      if(e.isAlive()&&Fx.duplicable(e.getItem()))eligibleDrops.add(e);
    if(eligibleDrops.isEmpty())return;
    ItemEntity pick=eligibleDrops.get(Fx.RNG.nextInt(eligibleDrops.size()));
    ItemEntity dup=new ItemEntity(killer.level(),pick.getX(),pick.getY(),
      pick.getZ(),pick.getItem().copy());
    dup.setDefaultPickUpDelay();
    killer.level().addFreshEntity(dup);
    drops.add(dup);
  }

  // ---- blocks: Fortune Soul duplicate / Experience scope / Replenish ----
  boolean silkTouch(ItemStack tool){
    var ench=tool.get(DataComponents.ENCHANTMENTS);
    if(ench==null)return false;
    for(var e:ench.entrySet())
      if(e.getKey().unwrapKey().map(k->k.identifier().getPath()
          .equals("silk_touch")).orElse(false))return true;
    return false;
  }
  public void onBlockDrops(ServerPlayer p,BlockState state,BlockPos pos,
      List<ItemStack> drops){
    int fortune=tierOn(p.getMainHandItem(),EnchantDef.FORTUNE_SOUL);
    if(fortune<=0||!eligible(p)||silkTouch(p.getMainHandItem()))return;
    if(!Fx.roll(str(EnchantDef.FORTUNE_SOUL)*fortune))return;
    List<ItemStack> ok=new ArrayList<>();
    for(ItemStack st:drops)if(Fx.duplicable(st))ok.add(st);
    if(ok.isEmpty()||!Fx.claimExtraDrop(pos))return;
    drops.add(ok.get(Fx.RNG.nextInt(ok.size())).copy());
  }
  public void onBlockDropEntities(ServerPlayer p,BlockState state,BlockPos pos,
      List<ItemEntity> drops){
    int fortune=tierOn(p.getMainHandItem(),EnchantDef.FORTUNE_SOUL);
    if(fortune<=0||!eligible(p)||silkTouch(p.getMainHandItem()))return;
    if(!Fx.roll(str(EnchantDef.FORTUNE_SOUL)*fortune))return;
    List<ItemEntity> ok=new ArrayList<>();
    for(ItemEntity e:drops)
      if(e.isAlive()&&Fx.duplicable(e.getItem()))ok.add(e);
    if(ok.isEmpty()||!Fx.claimExtraDrop(pos))return;
    ItemEntity pick=ok.get(Fx.RNG.nextInt(ok.size()));
    ItemEntity dup=new ItemEntity(p.level(),pos.getX()+0.5,pos.getY()+0.5,
      pos.getZ()+0.5,pick.getItem().copy());
    dup.setDefaultPickUpDelay();
    p.level().addFreshEntity(dup);
  }
  static final Map<String,String> SEEDS=Map.ofEntries(
    Map.entry("wheat","wheat_seeds"),Map.entry("carrots","carrot"),
    Map.entry("potatoes","potato"),Map.entry("beetroots","beetroot_seeds"),
    Map.entry("nether_wart","nether_wart"),Map.entry("melon_stem","melon_seeds"),
    Map.entry("pumpkin_stem","pumpkin_seeds"),Map.entry("cocoa","cocoa_beans"),
    Map.entry("torchflower_crop","torchflower_seeds"),
    Map.entry("pitcher_crop","pitcher_pod"),
    Map.entry("sweet_berry_bush","sweet_berries"));
  public void onBlockBreakEx(ServerPlayer p,BlockState state,BlockPos pos,
      boolean tele){
    if(tierOn(p.getMainHandItem(),EnchantDef.EXPERIENCE)>0)
      Fx.markXpScope(p,"experience",200);
    if(tierOn(p.getMainHandItem(),EnchantDef.REPLENISH)<=0||!eligible(p))return;
    String id=Fx.blockId(state);
    String name=id.substring(id.indexOf(':')+1);
    String seed=SEEDS.get(name);
    if(seed==null)return;
    // Mature only: age property at max (cocoa age 2, wart 3, crops 7/3).
    Integer age=null,maxAge=null;
    for(var prop:state.getProperties()){
      if(prop.getName().equals("age")){
        @SuppressWarnings("unchecked")
        var ip=(net.minecraft.world.level.block.state.properties.IntegerProperty)prop;
        age=state.getValue(ip);
        maxAge=ip.getPossibleValues().stream().mapToInt(Integer::intValue).max().orElse(0);
      }
    }
    if(age==null||age<maxAge)return;
    BlockState fresh=state;
    for(var prop:state.getProperties()){
      if(prop.getName().equals("age")){
        @SuppressWarnings("unchecked")
        var ip=(net.minecraft.world.level.block.state.properties.IntegerProperty)prop;
        fresh=fresh.setValue(ip,0);
      }
    }
    BlockState replant=fresh;
    Lotus.later(2,()->{
      if(!p.level().getBlockState(pos).isAir())return;
      if(!consumeSeed(p,seed))return;
      p.level().setBlock(pos,replant,3);
    });
  }
  boolean consumeSeed(ServerPlayer p,String seed){
    for(int i=0;i<36;i++){
      ItemStack st=p.getInventory().getItem(i);
      if(st.isEmpty())continue;
      if(!It.idOf(st).equals("minecraft:"+seed))continue;
      if(It.tag(st,"shop_bought")!=null)continue;
      if(st.get(DataComponents.CUSTOM_NAME)!=null)continue;
      st.shrink(1);
      if(st.isEmpty())p.getInventory().setItem(i,ItemStack.EMPTY);
      return true;
    }
    ItemStack off=p.getOffhandItem();
    if(It.idOf(off).equals("minecraft:"+seed)
        &&It.tag(off,"shop_bought")==null){
      off.shrink(1); return true;
    }
    return false;
  }

  // ---- XP: Wisdom (all gains) + Experience (kill/ore scope) ----
  // amount arrives refund-free: Fx.xpTick already excluded any
  // exact remove-refund points (Fx.suppressXpBoost), so no
  // per-module subtraction here (that would double-subtract).
  public long onXpGain(ServerPlayer p,long amount){
    if(!eligible(p)||amount<=0)return 0;
    long bonus=0;
    long running=amount;
    double wisdom=EnchantMath.wisdomBonusPercent(
      armorTier(p,EnchantDef.WISDOM),str(EnchantDef.WISDOM),eff("wisdom-cap-percent",100));
    if(wisdom>0){long b=Fx.bonusPoints(running,wisdom);bonus+=b;running+=b;}
    if(Fx.xpScope(p,"experience")){
      int exp=tierOn(p.getMainHandItem(),EnchantDef.EXPERIENCE);
      if(exp>0)bonus+=Fx.bonusPoints(running,str(EnchantDef.EXPERIENCE)*exp);
    }
    return bonus;
  }

  // ---- tick: Growth max health / Sugar Rush / Depth Strider+ / tempo decay ----
  public void onTick(MinecraftServer s){
    for(ServerPlayer p:s.getPlayerList().getPlayers()){menuWatch(p);depthTick(p);}
    if(++ticks%Math.max(1,(int)eff("armor-interval-ticks",20))!=0)return;
    long now=System.currentTimeMillis();
    for(ServerPlayer p:s.getPlayerList().getPlayers()){
      int growth=armorTier(p,EnchantDef.GROWTH);
      double bonus=growth*str(EnchantDef.GROWTH);
      Fx.attr(p,Attributes.MAX_HEALTH,"growth",bonus,
        net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE);
      if(p.getHealth()>p.getMaxHealth())
        p.setHealth(Math.max(1,p.getMaxHealth()));
      ItemStack boots=p.getItemBySlot(EquipmentSlot.FEET);
      int sugar=tierOn(boots,EnchantDef.SUGAR_RUSH);
      if(sugar>0&&p.isSprinting()&&eligible(p))
        p.addEffect(new MobEffectInstance(MobEffects.SPEED,60,
          EnchantMath.sugarRushAmplifier(sugar),true,false,true));
      depthCache.put(p.getUUID(),
        tierOn(boots,EnchantDef.DEPTH_STRIDER_PLUS));
      Long stamp=tempoStamp.get(p.getUUID());
      if(stamp!=null&&(now-stamp>eff("fatal-tempo-window-seconds",4)*1000
          ||tierOn(p.getMainHandItem(),EnchantDef.FATAL_TEMPO)<=0)){
        tempo.remove(p.getUUID()); tempoStamp.remove(p.getUUID());
        Fx.attrPct(p,Attributes.ATTACK_SPEED,"fatal_tempo",0);
      }
    }
  }
  // Depth Strider+ smoothed per tick (Paper parity): 20th root
  // of the per-second factor, tier cached by the 20t armor tick.
  void depthTick(ServerPlayer p){
    int depth=depthCache.getOrDefault(p.getUUID(),0);
    if(depth<=0||!p.isInWater()||!eligible(p))return;
    var vel=p.getDeltaMovement();
    double horiz=Math.sqrt(vel.x*vel.x+vel.z*vel.z);
    if(horiz>0.01&&horiz<0.6){
      double f=EnchantMath.depthStriderFactorPerTick(
        str(EnchantDef.DEPTH_STRIDER_PLUS),depth);
      p.setDeltaMovement(vel.x*f,vel.y,vel.z*f);
      p.syncVelocity=true;
    }
  }
  // ---- anvil / grindstone / books (Paper parity, menu watch) ----
  static boolean isBook(ItemStack st){
    return st!=null&&!st.isEmpty()
      &&It.idOf(st).equals("minecraft:enchanted_book")
      &&It.tag(st,"enchant_book")!=null;}
  static ItemStack makeBook(Map<EnchantDef,Integer> map){
    ItemStack st=It.make("enchanted_book",1,null);
    It.tag(st,"enchant_book","1");
    applyToItem(st,map);
    if(map.size()==1){var e=map.entrySet().iterator().next();
      st.set(DataComponents.CUSTOM_NAME,Txt.c(e.getKey().rarity.color
        +e.getKey().display+" "+EnchantMath.roman(e.getValue())+" &7Book"));}
    else st.set(DataComponents.CUSTOM_NAME,Txt.c("&d&lEnchant Book &7· "
      +map.size()+" enchants"));
    return st;}
  void menuWatch(ServerPlayer p){
    var menu=p.containerMenu;
    if(menu instanceof net.minecraft.world.inventory.AnvilMenu anvil
        &&Cfg.feat("enchants-anvil"))anvilWatch(p,anvil);
    else if(menu instanceof net.minecraft.world.inventory.GrindstoneMenu grind
        &&Cfg.feat("enchants-grindstone"))grindstoneWatch(p,grind);}
  final Map<UUID,String> anvilSig=new HashMap<>();
  final Map<UUID,Integer> anvilBase=new HashMap<>();
  void anvilWatch(ServerPlayer p,net.minecraft.world.inventory.AnvilMenu menu){
    ItemStack first=menu.getSlot(0).getItem();
    ItemStack second=menu.getSlot(1).getItem();
    ItemStack result=menu.getSlot(2).getItem();
    if(first.isEmpty())return;
    Map<EnchantDef,Integer> base=enchantsOf(first);
    if(second.isEmpty()){
      if(!base.isEmpty()&&!result.isEmpty()
          &&!enchantsOf(result).equals(base)){
        ItemStack r=result.copy(); applyToItem(r,base);
        menu.getSlot(2).set(r);}
      return;}
    if(first.getCount()!=1||second.getCount()!=1){
      if(!base.isEmpty()||!enchantsOf(second).isEmpty())
        menu.getSlot(2).set(ItemStack.EMPTY);
      return;}
    Map<EnchantDef,Integer> add=enchantsOf(second);
    boolean book=isBook(second);
    if(add.isEmpty()&&!book)return; // vanilla work untouched
    if(book&&!Cfg.feat("enchants-books")){
      menu.getSlot(2).set(ItemStack.EMPTY); return;}
    boolean resultIsBook=isBook(first);
    if(resultIsBook&&!book){menu.getSlot(2).set(ItemStack.EMPTY);return;}
    if(!resultIsBook)for(EnchantDef def:add.keySet())
      if(!enchantEnabled(def)||!EnchantMath.appliesTo(def,material(first))){
        menu.getSlot(2).set(ItemStack.EMPTY); return;}
    Map<EnchantDef,Integer> merged=EnchantMath.merge(base,add,maxPerItem());
    if(merged==null){menu.getSlot(2).set(ItemStack.EMPTY);return;}
    int changed=0;
    for(var e:merged.entrySet()){
      Integer before=base.get(e.getKey());
      if(before==null||before<e.getValue())changed++;}
    if(changed==0&&result.isEmpty()){
      menu.getSlot(2).set(ItemStack.EMPTY);return;}
    ItemStack desired;
    if(resultIsBook)desired=makeBook(merged);
    else{desired=result.isEmpty()?first.copy():result.copy();
      desired.setCount(1); applyToItem(desired,merged);}
    if(!ItemStack.isSameItemSameComponents(desired,result))
      menu.getSlot(2).set(desired);
    if(changed>0){
      int per=(int)Math.max(0,Cfg.lngAny(2,"costs.anvil-xp-levels-per-enchant","enchants.anvil-xp-levels-per-enchant"));
      // Added to vanilla cost, idempotent across tick-watch:
      // remember the vanilla base for this exact input signature.
      String sig=first+"|"+second+"|"+desired+"|"+changed;
      if(!sig.equals(anvilSig.get(p.getUUID()))){
        anvilSig.put(p.getUUID(),sig);
        anvilBase.put(p.getUUID(),menu.getCost());}
      int cost=anvilBase.getOrDefault(p.getUUID(),menu.getCost())
        +Math.max(1,changed*per);
      if(cost!=menu.getCost())setAnvilCost(menu,cost);}}
  static void setAnvilCost(net.minecraft.world.inventory.AnvilMenu menu,int cost){
    try{var f=menu.getClass().getDeclaredField("cost");
      f.setAccessible(true);
      ((net.minecraft.world.inventory.DataSlot)f.get(menu)).set(cost);
    }catch(Exception ignored){}}
  void grindstoneWatch(ServerPlayer p,
      net.minecraft.world.inventory.GrindstoneMenu menu){
    ItemStack first=menu.getSlot(0).getItem();
    ItemStack second=menu.getSlot(1).getItem();
    ItemStack result=menu.getSlot(2).getItem();
    boolean lotus=!enchantsOf(first).isEmpty()||!enchantsOf(second).isEmpty()
      ||isBook(first)||isBook(second);
    if(!lotus)return;
    if((!first.isEmpty()&&first.getCount()!=1)
      ||(!second.isEmpty()&&second.getCount()!=1)){
      menu.getSlot(2).set(ItemStack.EMPTY);return;}
    ItemStack desired;
    if(isBook(first)&&second.isEmpty())
      desired=It.make("book",1,null); // plain book back, no refund
    else if(!result.isEmpty()){desired=result.copy();
      applyToItem(desired,Map.of());
      It.tag(desired,"enchant_book",null);}
    else if(!first.isEmpty()&&second.isEmpty()){desired=first.copy();
      desired.setCount(1); applyToItem(desired,Map.of());}
    else return;
    if(!ItemStack.isSameItemSameComponents(desired,result))
      menu.getSlot(2).set(desired);}
  int run(CommandContext<CommandSourceStack> c,Consumer<ServerPlayer> f){
    ServerPlayer p=c.getSource().getPlayer();
    if(p==null){c.getSource().sendSystemMessage(Txt.c("&cPlayer-only command."));return 0;}
    f.accept(p); return 1;}
  public void commands(CommandDispatcher<CommandSourceStack> d){
    d.register(Commands.literal("lotus").then(enchantsNode()));
    if(Cfg.shortAliases())d.register(enchantsNode());}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> enchantsNode(){
    return Commands.literal("enchants")
      .executes(c->run(c,this::openGui))
      .then(Commands.literal("book").requires(Cmd.perm(Perm.ENCHANTS_ADMIN))
        .then(Cmd.player()
          .then(Cmd.word("enchant",java.util.Arrays.stream(EnchantDef.values())
              .map(d->d.name().toLowerCase(Locale.ROOT)).toArray(String[]::new))
            .then(Commands.argument("tier",Cmd.longArg(1))
              .suggests(Cmd.list("1","2","3","4","5"))
              .executes(c->{
                ServerPlayer t=Lotus.playerByName(
                  com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"));
                String name=com.mojang.brigadier.arguments.StringArgumentType
                  .getString(c,"enchant").toUpperCase(Locale.ROOT);
                int tier=(int)com.mojang.brigadier.arguments.LongArgumentType
                  .getLong(c,"tier");
                EnchantDef def=null;
                for(EnchantDef d:EnchantDef.values())
                  if(d.name().equals(name))def=d;
                if(!Perm.require(c.getSource(),Perm.ENCHANTS_ADMIN))return 0;
                if(t==null||def==null){c.getSource().sendSystemMessage(
                  Txt.c("&c✖ Player/enchant not found"));return 0;}
                tier=Math.min(tier,def.maxTier);
                Fx.giveOrDrop(t,makeBook(Map.of(def,tier)));
                Lotus.msg(t,"&a✔ "+def.display+" "+EnchantMath.roman(tier)
                  +" &abook &7· apply in anvil");
                c.getSource().sendSystemMessage(Txt.c("&a✔ Book given"));
                return 1;})))))
      .then(enchantsAdminNode())
      .then(Commands.literal("list").executes(c->run(c,p->{
        if(!Perm.require(p,Perm.ENCHANTS_USE))return;
        if(!Cfg.feat("list")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
        Lotus.msg(p,"&d&l✦ ENCHANTS ✦ &f"+EnchantDef.values().length
          +" &7· hold gear, &e/lotus enchants");
        for(EnchantDef def:EnchantDef.values())
          Lotus.msg(p,def.rarity.color+def.display+" &f"
            +EnchantMath.roman(def.maxTier)+" &7· "+def.applies.display);})));}

  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      enchantsAdminNode(){
    String[] names=java.util.Arrays.stream(EnchantDef.values())
      .map(d->d.name().toLowerCase(Locale.ROOT)).toArray(String[]::new);
    var node=Commands.literal("admin").requires(Cmd.perm(Perm.ENCHANTS_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&d&l✦ Enchants admin",
        "&e/lotus enchants admin toggle &7<enchant> [on|off]",
        "&e/lotus enchants admin give &7<player> <enchant> <tier>",
        "&e/lotus enchants admin reload"));
    node.then(Commands.literal("toggle").then(Cmd.word("enchant",names)
      .executes(c->toggleEnchant(c.getSource(),
        com.mojang.brigadier.arguments.StringArgumentType.getString(c,"enchant"),null))
      .then(Cmd.word("state","on","off")
        .executes(c->toggleEnchant(c.getSource(),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"enchant"),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"state"))))));
    node.then(Commands.literal("give").then(Cmd.player()
      .then(Cmd.word("enchant",names)
        .then(Commands.argument("tier",Cmd.longArg(1))
          .suggests(Cmd.list("1","2","3","4","5"))
          .executes(c->{
            if(!Perm.require(c.getSource(),Perm.ENCHANTS_ADMIN))return 0;
            ServerPlayer t=Cmd.requirePlayer(c.getSource(),
              com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"));
            EnchantDef def=defByName(com.mojang.brigadier.arguments
              .StringArgumentType.getString(c,"enchant"));
            if(t==null||def==null)return 0;
            int tier=Math.min((int)com.mojang.brigadier.arguments
              .LongArgumentType.getLong(c,"tier"),def.maxTier);
            Fx.giveOrDrop(t,makeBook(Map.of(def,tier)));
            Lotus.msg(t,"&a✔ "+def.display+" "+EnchantMath.roman(tier)
              +" &abook &7· apply in anvil");
            c.getSource().sendSystemMessage(Txt.c("&a✔ Book given"));
            return 1;})))));
    node.then(Commands.literal("reload").executes(c->{
      if(!Perm.require(c.getSource(),Perm.ENCHANTS_ADMIN))return 0;
      Cfg.reload();
      c.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
      return 1;}));
    return node;}
  static EnchantDef defByName(String name){
    for(EnchantDef d:EnchantDef.values())
      if(d.name().equalsIgnoreCase(name))return d;
    return null;}
  int toggleEnchant(CommandSourceStack src,String name,String state){
    if(!Perm.require(src,Perm.ENCHANTS_ADMIN))return 0;
    EnchantDef def=defByName(name);
    if(def==null){src.sendSystemMessage(Txt.c("&c✖ Unknown enchant &f"+name));return 0;}
    boolean on=state==null?!enchantEnabled(def):state.equalsIgnoreCase("on");
    Cfg.set("enchants."+def.name().toLowerCase(Locale.ROOT)+".enabled",
      Boolean.toString(on));
    src.sendSystemMessage(Txt.c("&a✔ &f"+def.display+" &7is now "
      +(on?"&aON":"&cOFF")));
    return 1;}
}
