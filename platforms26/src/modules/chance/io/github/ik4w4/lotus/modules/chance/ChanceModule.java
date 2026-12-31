package io.github.ik4w4.lotus.modules.chance;
import com.mojang.brigadier.CommandDispatcher;
import io.github.ik4w4.lotus.chance.*;
import io.github.ik4w4.lotus.platform.*;
import net.minecraft.commands.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
/** LotusChance common port (Fabric/NeoForge 26.3). 6 crate tiers, exact
 *  Paper loot tables (80/12/5/2/0.9/0.1), pity, key price =
 *  ceil(1.08 x pity EV /10)x10 via neutral ChanceMath/ChanceCrateMath.
 *  Gamble: coinflip true 50% x1.90, dice x5.70, slots triples
 *  x3/x8/x30/x300, roulette x35, jackpot 1% pool. Wealth-scaled bet /
 *  daily limits, stats in Data KV. Keys: chance.keys.<tier> (shared
 *  contract: World boss reward increments chance.keys.common). */
public final class ChanceModule implements Lotus.Module {
  public String id(){return "lotuschance";}
  record Loot(String rarity,double chance,long coins,String mat,int amount,long itemValue,String name){
    double value(ServerPlayer p){return coinsFor(p,this)+itemValue*(double)amount;}}
  record Tier(String id,String defName,String defIcon,int pity,List<Loot> defLoot){
    // Paper crates.tiers.<id>.name/icon; loot override below.
    String name(){return Cfg.get("crates.tiers."+id+".name",defName);}
    String icon(){return Cfg.mat("crates.tiers."+id+".icon",defIcon);}
    List<Loot> loot(){return lootFor(this);}
    double[] chances(){return loot().stream().mapToDouble(Loot::chance).toArray();}
    String[] rarities(){return loot().stream().map(Loot::rarity).toArray(String[]::new);}
    double[] values(ServerPlayer p){return loot().stream()
      .mapToDouble(l->l.value(p)).toArray();}
    double ev(ServerPlayer p){return ChanceCrateMath.crateEv(chances(),
      loot().stream().mapToLong(l->coinsFor(p,l)).toArray(),
      loot().stream().mapToLong(l->l.itemValue()).toArray(),
      loot().stream().mapToInt(Loot::amount).toArray());}
    int pityCap(){return (int)Math.max(0,Math.min(1000,Cfg.lng(
      "crates.tiers."+id+".pity-threshold",pity)));}
    boolean enabled(){return Cfg.bool("crates.enabled",true)
      &&Cfg.bool("crates.tiers."+id+".enabled",true)
      &&!loot().isEmpty();}
    double pityEv(ServerPlayer p){
      return ChanceMath.pityEv(chances(),rarities(),values(p),pityCap());}
    long keyPrice(ServerPlayer p){
      double mult=Math.max(1.05,Math.min(5.0,Cfg.dbl("crates.key-price-multiplier",1.08)));
      long floor=Math.max(0,Cfg.lng("crates.key-prices."+id,0));
      return ChanceCrateMath.keyPrice(pityEv(p),mult,floor);}}
  static Loot l(String r,double c,long coins,String m,int a,long iv,String n){
    return new Loot(r,c,coins,m,a,iv,n);}
  static final List<Tier> TIERS=List.of(
    new Tier("common","&f&lCommon Crate","chest",30,List.of(
      l("COMMON",35,125,"experience_bottle",4,25,"125 Coins + 4 XP Bottles"),
      l("COMMON",20,35,"golden_apple",1,340,"35 Coins + Golden Apple"),
      l("COMMON",25,500,"experience_bottle",10,25,"500 Coins + 10 XP Bottles"),
      l("RARE",12,1820,"diamond",1,280,"1,820 Coins + Diamond"),
      l("EPIC",5,4050,"shulker_shell",1,750,"4,050 Coins + Shulker Shell"),
      l("LEGENDARY",2,9750,"shulker_shell",1,750,"9,750 Coins + Shulker Shell"),
      l("MYTHIC",0.9,21375,"totem_of_undying",1,5625,"21,375 Coins + Totem"),
      l("MYTHIC",0.1,195940,"enchanted_golden_apple",1,14060,"JACKPOT 195,940 + God Apple"))),
    new Tier("rare","&9&lRare Crate","blue_shulker_box",30,List.of(
      l("COMMON",35,360,"golden_apple",1,340,"360 Coins + Golden Apple"),
      l("COMMON",20,760,"emerald",1,190,"760 Coins + Emerald"),
      l("COMMON",25,1670,"golden_apple",2,340,"1,670 Coins + 2 Golden Apples"),
      l("RARE",12,6020,"diamond",2,280,"6,020 Coins + 2 Diamonds"),
      l("EPIC",5,14250,"shulker_shell",1,750,"14,250 Coins + Shulker Shell"),
      l("LEGENDARY",2,31500,"ancient_debris",1,1500,"31,500 Coins + Ancient Debris"),
      l("MYTHIC",0.9,78975,"totem_of_undying",1,5625,"78,975 Coins + Totem"),
      l("MYTHIC",0.1,645940,"enchanted_golden_apple",1,14060,"JACKPOT 645,940 + God Apple"))),
    new Tier("epic","&5&lEpic Crate","purple_shulker_box",25,List.of(
      l("COMMON",35,1570,"golden_apple",2,340,"1,570 Coins + 2 Golden Apples"),
      l("COMMON",20,2620,"emerald",2,190,"2,620 Coins + 2 Emeralds"),
      l("COMMON",25,6480,"golden_apple",3,340,"6,480 Coins + 3 Golden Apples"),
      l("RARE",12,19880,"diamond",4,280,"19,880 Coins + 4 Diamonds"),
      l("EPIC",5,46500,"shulker_shell",2,750,"46,500 Coins + 2 Shulker Shells"),
      l("LEGENDARY",2,102000,"beacon",1,3000,"102,000 Coins + Beacon"),
      l("MYTHIC",0.9,258750,"totem_of_undying",2,5625,"258,750 Coins + 2 Totems"),
      l("MYTHIC",0.1,2085940,"enchanted_golden_apple",1,14060,"JACKPOT 2,085,940 + God Apple"))),
    new Tier("legendary","&6&lLegendary Crate","orange_shulker_box",20,List.of(
      l("COMMON",35,6370,"golden_apple",2,340,"6,370 Coins + 2 Golden Apples"),
      l("COMMON",20,7980,"emerald",4,190,"7,980 Coins + 4 Emeralds"),
      l("COMMON",25,17875,"totem_of_undying",1,5625,"17,875 Coins + Totem"),
      l("RARE",12,63760,"diamond",8,280,"63,760 Coins + 8 Diamonds"),
      l("EPIC",5,147000,"shulker_shell",4,750,"147,000 Coins + 4 Shulker Shells"),
      l("LEGENDARY",2,328500,"totem_of_undying",2,5625,"328,500 Coins + 2 Totems"),
      l("MYTHIC",0.9,817875,"elytra",1,28125,"817,875 Coins + Elytra"),
      l("MYTHIC",0.1,6565940,"enchanted_golden_apple",1,14060,"JACKPOT 6,565,940 + God Apple"))),
    new Tier("mythic","&d&lMythic Crate","magenta_shulker_box",15,List.of(
      l("COMMON",35,16875,"totem_of_undying",1,5625,"16,875 Coins + Totem"),
      l("COMMON",20,24240,"emerald",4,190,"24,240 Coins + 4 Emeralds"),
      l("COMMON",25,60940,"enchanted_golden_apple",1,14060,"60,940 Coins + God Apple"),
      l("RARE",12,205520,"diamond",16,280,"205,520 Coins + 16 Diamonds"),
      l("EPIC",5,474000,"shulker_shell",8,750,"474,000 Coins + 8 Shulker Shells"),
      l("LEGENDARY",2,1038750,"totem_of_undying",2,5625,"1,038,750 Coins + 2 Totems"),
      l("MYTHIC",0.9,2671875,"elytra",1,28125,"2,671,875 Coins + Elytra"),
      l("MYTHIC",0.1,20965940,"enchanted_golden_apple",1,14060,"JACKPOT 20,965,940 + God Apple"))),
    new Tier("divine","&b&lDivine Crate","beacon",12,List.of(
      l("COMMON",35,57940,"enchanted_golden_apple",1,14060,"57,940 Coins + God Apple"),
      l("COMMON",20,78480,"emerald",8,190,"78,480 Coins + 8 Emeralds"),
      l("COMMON",25,211875,"elytra",1,28125,"211,875 Coins + Elytra"),
      l("RARE",12,663040,"diamond",32,280,"663,040 Coins + 32 Diamonds"),
      l("EPIC",5,1524000,"shulker_shell",16,750,"1,524,000 + 16 Shulker Shells"),
      l("LEGENDARY",2,3337500,"totem_of_undying",4,5625,"3,337,500 Coins + 4 Totems"),
      l("MYTHIC",0.9,8596875,"elytra",2,28125,"8,596,875 Coins + 2 Elytra"),
      l("MYTHIC",0.1,67165940,"enchanted_golden_apple",1,14060,"JACKPOT 67,165,940 + God Apple"))));
  // ---- loot-table override (Paper crate.loot / tiers.<id>.loot) ----
  static long lootGen=-1;
  static final Map<String,List<Loot>> LOOT_CACHE=new HashMap<>();
  /** Config loot for a tier, cached per config generation.
   *  Common: crate.loot present-but-all-invalid = empty table =
   *  tier disabled (Paper). Rare+: present-but-all-invalid keeps
   *  the built-in table (Paper). Absent = built-in. */
  static synchronized List<Loot> lootFor(Tier t){
    if(lootGen!=Cfg.generation()){LOOT_CACHE.clear();lootGen=Cfg.generation();}
    return LOOT_CACHE.computeIfAbsent(t.id(),id->parseLoot(t));}
  static List<Loot> parseLoot(Tier t){
    String base=t.id().equals("common")?"crate.loot"
      :"crates.tiers."+t.id()+".loot";
    TreeSet<Integer> idx=new TreeSet<>();
    for(String k:Cfg.keys(base)){
      String rest=k.substring(base.length()+1);
      int dot=rest.indexOf('.');
      try{idx.add(Integer.parseInt(dot<0?rest:rest.substring(0,dot)));}
      catch(Exception ignored){}}
    if(idx.isEmpty())return t.defLoot();
    List<Loot> out=new ArrayList<>(); Set<String> ids=new HashSet<>();
    for(int i:idx){String b=base+"."+i;
      String rarity=Cfg.get(b+".rarity","COMMON").trim().toUpperCase(Locale.ROOT);
      String lid=Cfg.get(b+".id",rarity.toLowerCase(Locale.ROOT))
        .trim().toLowerCase(Locale.ROOT);
      if(lid.isEmpty()||!ids.add(lid))continue;
      double chance=Cfg.dbl(b+".chance",0);
      if(!(chance>0)||Double.isInfinite(chance))continue;
      long coins=Math.max(0,Cfg.lng(b+".coins",0));
      String mat=Cfg.mat(b+".material","");
      int amount=(int)Math.max(0,Math.min(2304,Cfg.lng(b+".amount",0)));
      if(amount>0&&!It.exists(mat))continue;
      long itemValue=Math.max(0,Cfg.lng(b+".item-value",0));
      String name=Cfg.get(b+".name",fmt(coins)+" Coins");
      out.add(new Loot(rarity,chance,coins,mat.isEmpty()?"gold_ingot":mat,
        amount,itemValue,name));}
    if(out.isEmpty()&&!t.id().equals("common"))return t.defLoot();
    return List.copyOf(out);}
  // ---- world blacklists / click guard / titles (Paper gui.*) ----
  static boolean crateBlocked(ServerPlayer p){
    return Cfg.worldBlocked(p.level().dimension().identifier().toString(),
      "world-blacklists.crate");}
  static boolean gambleBlocked(ServerPlayer p){
    return Cfg.worldBlocked(p.level().dimension().identifier().toString(),
      "world-blacklists.gamble","gamble.world-blacklist");}
  static boolean blockedMsg(ServerPlayer p,boolean blocked){
    if(blocked){Lotus.msg(p,Cfg.msg("world-blocked"));Gui.sound(p,"error");}
    return blocked;}
  static final Map<UUID,Long> MONEY_CLICK=new HashMap<>();
  /** gui.click-cooldown-ms macro guard on money actions. */
  static boolean moneyClickOk(ServerPlayer p){
    long ms=Math.max(0,Math.min(5000,Cfg.lng("gui.click-cooldown-ms",300)));
    long now=System.currentTimeMillis();
    if(ms>0&&now-MONEY_CLICK.getOrDefault(p.getUUID(),0L)<ms)return false;
    MONEY_CLICK.put(p.getUUID(),now);return true;}
  static String pageTitle(ServerPlayer p,String key,Tier t){
    String title=Cfg.get("gui.titles."+key,"&d&l✦ LOTUS CRATE ✦");
    boolean hasTier=title.contains("{tier}");
    String out=Cfg.fill(title,"tier",t==null?"":Txt.strip(t.name()),
      "keys",t==null?"":""+totalKeys(p,t),
      "player",p.getScoreboardName());
    if(t!=null&&!hasTier)out=out+" &7· "+Txt.strip(t.name());
    return out;}
  static String gambleTitle(ServerPlayer p,Game gm){
    String title=Cfg.get("gui.titles.gamble","&c&l✦ GAMBLE ✦");
    boolean hasGame=title.contains("{game}");
    String out=Cfg.fill(title,"game",gm==null?"":Txt.strip(gm.name()),
      "player",p.getScoreboardName());
    if(gm!=null&&!hasGame)out=out+" &7· "+Txt.strip(gm.name());
    return out;}
  /** Placeholder pairs shared by crate GUI templates (Paper). */
  static String[] cratePairs(ServerPlayer p,Tier t){
    long keys=totalKeys(p,t); long price=t.keyPrice(p);
    double rtp=price>0?t.pityEv(p)/price*100:0;
    double profit=ChanceMath.profitHitChance(t.chances(),t.values(p),price)*100;
    return new String[]{"keys",""+keys,"keys-after",""+Math.max(0,keys-1),
      "ev",fmtD(t.ev(p)),"pity-ev",fmtD(t.pityEv(p)),
      "key-price",fmt(price),"rtp",pct(rtp),"house-edge",pct(100-rtp),
      "profit-hit",pct(profit),
      "profit-one-in",ChanceCrateMath.formatOneInX(profit/100),
      "median",fmtD(ChanceMath.medianValue(t.chances(),t.values(p))),
      "house-100",fmtD(ChanceMath.houseKeepsPer100(price,t.pityEv(p))),
      "jackpot-chance",pct(jackpotPct(t)),
      "jackpot-one-in",ChanceCrateMath.formatOneInX(jackpotPct(t)/100),
      "opens",fmt(data(p).getLong("chance.stats.crateOpens",0)),
      "session-net",signedPlain(sessionNet(p)),
      "today-net",signedPlain(todayNet(p)),
      "tier",Txt.strip(t.name()),"key",Txt.strip(keyName(t)),
      "player",p.getScoreboardName()};}
  static String keyName(Tier t){
    String n=Cfg.get("crates.tiers."+t.id()+".key.name",null);
    if(n!=null)return n;
    if(t.id().equals("common"))
      return Cfg.get("crate.key.name",t.name().replace("Crate","Crate Key"));
    return t.name().replace("Crate","Crate Key");}
  static ItemStack crateCloseItem(){
    return It.make("barrier",1,Cfg.get("gui.crate.close-name","&c✖ Close"),
      Cfg.textList("gui.crate.close-lore",
        List.of("&e▶ Click to close")).toArray(new String[0]));}
  static final int[] INTERIOR=buildInterior();
  static int[] buildInterior(){List<Integer> l=new ArrayList<>();
    for(int r=1;r<=4;r++)for(int c=1;c<=7;c++)l.add(r*9+c);
    return l.stream().mapToInt(Integer::intValue).toArray();}
  static String fmt(long v){return String.format(Locale.US,"%,d",v);}
  static String fmtD(double v){return String.format(Locale.US,"%,.0f",v);}
  // Plain-words lore (docs/LORE-STANDARD.md), identical wording
  // to Paper ChanceLore: average return / average prize /
  // balance, odds as percent + 1-in-X, pips, rarity footer,
  // every line at most 32 visible chars.
  static String tierColor(String id){return switch(id){
    case "rare"->"&9";case "epic"->"&5";case "legendary"->"&6";
    case "mythic"->"&d";case "divine"->"&b";default->"&f";};}
  static int tierRank(Tier t){return TIERS.indexOf(t);}
  static String pipsLine(Tier t){StringBuilder b=new StringBuilder();
    for(int i=0;i<6;i++)b.append(i<=tierRank(t)?'●':'○');
    return tierColor(t.id())+b+" &7("+(tierRank(t)+1)+"/6)";}
  static String footer(String color,String text){
    return color+"&l"+text;}
  static String tierFooter(Tier t){return footer(tierColor(t.id()),
    t.id().toUpperCase(Locale.ROOT)+" · CRATE");}
  static String gameColor(Game gm){return switch(gm.id()){
    case "coinflip"->"&6";case "dice"->"&f";case "slots"->"&e";
    case "roulette"->"&c";default->"&d";};}
  static String gameFooter(Game gm){return footer(gameColor(gm),
    Txt.strip(gm.name()).toUpperCase(Locale.ROOT)+" · GAMBLE");}
  static int visible(String line){return Txt.strip(line).length();}
  static List<String> coinsLines(String label,String value){
    return coinsLines(label,value,"&6");}
  static List<String> coinsLines(String label,String value,String col){
    String one="&7"+label+": "+col+value+" Coins";
    if(visible(one)<=32)return List.of(one);
    return List.of("&7"+label+":",col+value+" Coins");}
  static String chanceLine(String label,String percent,String oneIn){
    return "&7"+label+": &f"+percent+"% &7("+oneIn+")";}
  static String averageReturnLine(String percent){
    return "&7Average return: &f"+percent+"%";}
  static List<String> rangeLines(long min,long max){
    String one="&7Bet range: &f"+fmt(min)+"-"+fmt(max);
    if(visible(one)<=32)return List.of(one);
    return List.of("&7Bet range:","&f"+fmt(min)+"-"+fmt(max));}
  /** Old config templates read plain, placeholders kept. */
  static String plainWords(String line){
    return line.replace("Avg return","Average prize:")
      .replace("Average return &","Average prize: &")
      .replace("RTP","Average return:")
      .replace("EV ","Average prize: ")
      .replace("Bal ","Balance: ")
      .replace("Odds ","Chance: ")
      .replace("House/100","House keeps per 100:")
      .replace("Beat key ","Beat key price: ")
      .replace("avg value","average value")
      .replace("avg:","average prize:");}
  static List<String> plainAll(List<String> lines){
    List<String> out=new ArrayList<>();
    for(String l:lines)out.add(plainWords(l));return out;}
  /** Wrap to 32 visible chars at word breaks, colour carried. */
  static List<String> wrapAll(List<String> lines){
    List<String> out=new ArrayList<>();
    for(String line:lines){
      if(visible(line)<=32){out.add(line);continue;}
      String lead="&7";int i=0;
      StringBuilder codes=new StringBuilder();
      while(i+1<line.length()&&line.charAt(i)=='&'
          &&"0123456789abcdefklmnor".indexOf(
            Character.toLowerCase(line.charAt(i+1)))>=0){
        codes.append(line,i,i+2);i+=2;}
      if(codes.length()>0)lead=codes.toString();
      StringBuilder cur=new StringBuilder();
      for(String word:line.split(" ")){
        if(cur.length()==0)cur.append(word);
        else if(visible(cur.toString())+1+visible(word)<=32)
          cur.append(' ').append(word);
        else{out.add(cur.toString());
          cur=new StringBuilder(lead).append(word);}}
      if(cur.length()>0)out.add(cur.toString());}
    return out;}
  static boolean isFooterLine(String line){
    String p=Txt.strip(line).trim().toUpperCase(Locale.ROOT)
      .replace("✦","").trim();
    for(String r:new String[]{"COMMON","RARE","EPIC","LEGENDARY",
        "MYTHIC","DIVINE"})
      if(p.equals(r)||p.startsWith(r+" ·"))return true;
    return p.endsWith("· GAMBLE")||p.endsWith("· STATS")
      ||p.endsWith("· CRATE")||p.endsWith("· CRATE KEY")
      ||p.endsWith("· CRATE LOOT")||p.equals("KEY EXCHANGE");}
  /** Idempotent lore rebuild, same rule as Paper ChanceLore. */
  static List<String> rebuildLore(List<String> existing,
      List<String> fresh){
    Set<String> freshPlain=new HashSet<>(),kept=new HashSet<>();
    for(String l:fresh)freshPlain.add(
      Txt.strip(l).trim().toLowerCase(Locale.ROOT));
    List<String> out=new ArrayList<>();
    for(String l:existing){
      String plain=Txt.strip(l).trim();
      if(plain.isEmpty()||isFooterLine(l)
          ||plain.startsWith("●")||plain.startsWith("○"))continue;
      String key=plain.toLowerCase(Locale.ROOT);
      if(freshPlain.contains(key)||!kept.add(key))continue;
      out.add(l);}
    out.addAll(fresh);return out;}
  static Data data(ServerPlayer p){return Data.of(p.getUUID());}
  static long keys(Data d,Tier t){return Math.max(0,d.getLong("chance.keys."+t.id(),0));}
  // Keys are visible items (tripwire_hook, lotus_crate_key=<tier>); the Data
  // counter is only overflow/legacy (boss reward, full inventory).
  static ItemStack keyItem(Tier t,int n){
    String mat=Cfg.mat("crates.tiers."+t.id()+".key.material",
      t.id().equals("common")?Cfg.mat("crate.key.material","tripwire_hook")
        :"tripwire_hook");
    List<String> fresh=new ArrayList<>();
    fresh.add(pipsLine(t));
    fresh.addAll(plainAll(t.id().equals("common")
      ?Cfg.textList("crate.key.lore",
          List.of("&7Opens the Common Crate.",
            "&e▶ Right-click: open crates"))
      :Cfg.textList("crates.tiers."+t.id()+".key.lore",
          List.of("&7Opens the "+Txt.strip(t.name())+".",
            "&e▶ Right-click: open crates"))));
    fresh.add("");
    fresh.add(footer(tierColor(t.id()),
      t.id().toUpperCase(Locale.ROOT)+" · CRATE KEY"));
    List<String> lore=wrapAll(rebuildLore(fresh,fresh));
    ItemStack st=It.make(mat,n,
      tierColor(t.id())+"&l"+Txt.strip(keyName(t)),
      lore.toArray(new String[0]));
    return It.tag(st,"crate_key",t.id());}
  static long physicalKeys(ServerPlayer p,Tier t){long n=0;
    for(int i=0;i<p.getInventory().getContainerSize();i++){
      ItemStack st=p.getInventory().getItem(i);
      if(!st.isEmpty()&&It.isTagged(st,"crate_key",t.id()))n+=st.getCount();}
    return n;}
  static long totalKeys(ServerPlayer p,Tier t){return keys(data(p),t)+physicalKeys(p,t);}
  /** Keys the player actually paid Coins for (accounting only; the
   *  physical keys are identical). Free keys (boss/skills/streak/
   *  admin/legacy) are never charged in stats: wagered counts paid
   *  keys only, so realized RTP is honest. */
  static long paidKeys(ServerPlayer p,Tier t){
    long paid=Math.max(0,data(p).getLong("chance.keys.paid."+t.id(),0));
    return Math.min(paid,totalKeys(p,t));}
  static void setPaidKeys(ServerPlayer p,Tier t,long n){
    data(p).setLong("chance.keys.paid."+t.id(),Math.max(0,n));}
  /** Move stored keys into the inventory so they are visible; returns leftover stored. */
  static long materialize(ServerPlayer p,Tier t){
    Data d=data(p); long stored=keys(d,t);
    while(stored>0){int n=(int)Math.min(64,stored);
      ItemStack st=keyItem(t,n); It.give(p,st);
      int added=n-st.getCount(); if(added<=0)break;
      stored-=added; d.addLong("chance.keys."+t.id(),-added,0,Long.MAX_VALUE);
      if(st.getCount()>0)break;}
    return stored;}
  /** Give keys as visible items; overflow stays stored. Returns stored count. */
  static long addKeys(ServerPlayer p,Tier t,long n){
    long left=n;
    while(left>0){int c=(int)Math.min(64,left);
      ItemStack st=keyItem(t,c); It.give(p,st);
      left-=c-st.getCount(); if(st.getCount()>0)break;}
    if(left>0)data(p).addLong("chance.keys."+t.id(),left,0,Long.MAX_VALUE);
    return left;}
  static void consumeKeys(ServerPlayer p,Tier t,long n){
    long left=n;
    for(int i=0;i<p.getInventory().getContainerSize()&&left>0;i++){
      ItemStack st=p.getInventory().getItem(i);
      if(st.isEmpty()||!It.isTagged(st,"crate_key",t.id()))continue;
      int take=(int)Math.min(left,st.getCount()); st.shrink(take); left-=take;}
    if(left>0)data(p).addLong("chance.keys."+t.id(),-left,0,Long.MAX_VALUE);}
  static void give(ServerPlayer p,ItemStack st){if(st.isEmpty())return;
    ItemStack left=st.copy(); It.give(p,left);
    if(!left.isEmpty()){ItemEntity e=new ItemEntity(p.level(),p.getX(),p.getY()+0.5,p.getZ(),left);
      e.setDefaultPickUpDelay(); p.level().addFreshEntity(e);}}
  // ---- pending crate loot: full inventory never loses items ----
  // Stored per material in Data KV chance.pending.<mat>; collect any time
  // with /lotus crate collect or the crate GUI button. Never dropped.
  static Map<String,Long> pending(ServerPlayer p){
    Map<String,Long> out=new TreeMap<>();
    for(String k:data(p).keys())if(k.startsWith("chance.pending.")){
      long n=data(p).getLong(k,0);
      if(n>0)out.put(k.substring("chance.pending.".length()),n);}
    return out;}
  static long pendingTotal(ServerPlayer p){
    return pending(p).values().stream().mapToLong(Long::longValue).sum();}
  /** Give into inventory; leftover goes pending. Returns pending count added. */
  static int giveOrPending(ServerPlayer p,String mat,int amount){
    int left=amount;
    while(left>0){int n=Math.min(64,left);
      ItemStack st=It.make(mat,n,null); It.give(p,st);
      left-=n-st.getCount();
      if(st.getCount()>0)break;}
    if(left>0)data(p).addLong("chance.pending."+mat,left,0,Long.MAX_VALUE);
    return left;}
  /** Move pending into inventory as space allows. Returns {moved,left}. */
  static long[] collectPending(ServerPlayer p){
    long moved=0;
    for(Map.Entry<String,Long> e:pending(p).entrySet()){
      long left=e.getValue();
      while(left>0){int n=(int)Math.min(64,left);
        ItemStack st=It.make(e.getKey(),n,null); It.give(p,st);
        int added=n-st.getCount(); if(added<=0)break;
        left-=added; moved+=added;
        if(st.getCount()>0)break;}
      data(p).setLong("chance.pending."+e.getKey(),left);}
    return new long[]{moved,pendingTotal(p)};}
  void collectCmd(ServerPlayer p){
    if(pendingTotal(p)==0){Lotus.msg(p,"&eNo pending crate items.");return;}
    long[] r=collectPending(p);
    Lotus.msg(p,"&a✔ Collected &f"+fmt(r[0])+" &aitems"
      +(r[1]>0?" &7· &e"+fmt(r[1])+" still pending (inventory full)":" &7· all collected"));}
  public void onJoin(ServerPlayer p){
    settleCrate(p,true);settleGamble(p,true);
    if(pendingTotal(p)==0)return;
    long[] r=collectPending(p);
    if(r[0]>0)Lotus.msg(p,"&a✔ Crate pending: &f"+fmt(r[0])+" &aitems collected");
    if(r[1]>0)Lotus.msg(p,"&e⚠ &f"+fmt(r[1])+" &ecrate items pending &7· free space, &e/lotus crate collect");}
  public void commands(CommandDispatcher<CommandSourceStack> d){
    d.register(Commands.literal("lotus").then(crateNode())
      .then(Commands.literal("chance").then(chanceAdminNode()))
      .then(Commands.literal("admin")
        .then(Commands.literal("key").then(Commands.literal("give")
          .then(Cmd.player()
            .executes(c->adminKey(c.getSource(),
              com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),1,"common"))
            .then(Commands.argument("amount",Cmd.longArg(1,64))
              .executes(c->adminKey(c.getSource(),
                com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
                com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"amount"),"common"))
              .then(Cmd.word("tier","common","rare","epic","legendary","mythic","divine")
                .executes(c->adminKey(c.getSource(),
                  com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
                  com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"amount"),
                  com.mojang.brigadier.arguments.StringArgumentType.getString(c,"tier")))))))))
      .then(Commands.literal("gamble").executes(c->run(c,this::gambleHub))));
    if(!Cfg.shortAliases())return;
    d.register(crateNode());
    d.register(Commands.literal("gamble").executes(c->run(c,this::gambleHub)));
    d.register(Commands.literal("lotuschance").then(chanceAdminNode()));}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> crateNode(){
    return Commands.literal("crate").executes(c->run(c,this::crateHub))
      .then(Commands.literal("collect").executes(c->run(c,this::collectCmd)));}
  interface Act{void go(ServerPlayer p);}
  static int run(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c,Act a){
    ServerPlayer p=c.getSource().getPlayer(); if(p==null){c.getSource().sendSystemMessage(Txt.c("&cPlayer-only command."));return 0;} a.go(p); return 1;}
  // ---------- crates ----------
  static String[] pityLines(Tier t,long streak){
    if(t.pityCap()<=0)return new String[]{"&7Pity: &foff"};
    if(ChanceMath.pityGuaranteed((int)streak,t.pityCap()))
      return new String[]{"&dPity: &anext open is",
        "&aguaranteed Rare or better"};
    return new String[]{"&7Pity: &f"+streak+"&7/&f"+t.pityCap()
        +" &7opens",
      "&7Rare or better by open &f"+t.pityCap()};}
  static double jackpotPct(Tier t){Loot best=null;double bv=-1;
    for(Loot l:t.loot()){double v=l.coins()+l.itemValue()*(double)l.amount();
      if(v>bv){bv=v;best=l;}}
    return best==null?0:ChanceCrateMath.chancePercent(best.chance(),
      ChanceCrateMath.chanceSum(t.chances()));}
  static String pct(double v){return ChanceCrateMath.formatDecimal(v);}
  ItemStack lootIcon(ServerPlayer p,Tier t,Loot loot){
    long streak=data(p).getLong("chance.pity."+t.id(),0);
    boolean pity=ChanceMath.pityGuaranteed((int)streak,t.pityCap());
    double pct;
    if(pity&&!ChanceMath.isRarePlus(loot.rarity()))pct=0;
    else if(pity){double rare=0;
      for(Loot l:t.loot())if(ChanceMath.isRarePlus(l.rarity()))rare+=l.chance();
      pct=ChanceCrateMath.chancePercent(loot.chance(),rare);}
    else pct=ChanceCrateMath.chancePercent(loot.chance(),
      ChanceCrateMath.chanceSum(t.chances()));
    double value=loot.value(p); long price=t.keyPrice(p);
    String[] pairs=cratePairs(p,t);
    List<String> lore=new ArrayList<>(plainAll(Cfg.textList(
      "gui.crate.loot-lore",
      List.of("&7Chance: &f{chance}% &7({one-in})","&7Coins: &6{coins}",
        "&7Value: &6{value} Coins"),
      "chance",pct(pct),"one-in",ChanceCrateMath.formatOneInX(pct/100.0),
      "coins",fmt(coinsFor(p,loot)),"value",fmtD(value),
      "rarity",loot.rarity(),"amount",""+loot.amount(),
      "reward",ChanceCrateMath.scaledRewardName(loot.name(),loot.coins(),
        coinsFor(p,loot)))));
    // Disclosure cannot be templated away (Paper rule).
    if(lore.stream().noneMatch(l->l.contains("%")))
      lore.add(chanceLine("Chance",pct(pct),
        ChanceCrateMath.formatOneInX(pct/100.0)));
    lore.addAll(coinsLines(value>price?"Beats key price"
      :"Below key price",fmt(price)));
    lore.add(""); lore.add(footer(rarityColor(loot.rarity()),
      loot.rarity()+" · CRATE LOOT"));
    lore=wrapAll(lore);
    return It.make(loot.mat(),1,
      rarityColor(loot.rarity())+"&l"+ChanceCrateMath.scaledRewardName(
        loot.name(),loot.coins(),coinsFor(p,loot)),
      lore.toArray(new String[0]));}
  void lootRow(ServerPlayer p,Gui g,Tier t){
    int shown=Math.min(14,t.loot().size());
    int firstRow=Math.min(shown,7),secondRow=shown-firstRow;
    for(int i=0;i<shown;i++){
      int slot=i<firstRow?10+(7-firstRow)/2+i
        :19+(7-secondRow)/2+(i-firstRow);
      g.set(slot,lootIcon(p,t,t.loot().get(i)));}}
  void crateHub(ServerPlayer p){
    if(!Perm.require(p,Perm.CHANCE_USE)||!Perm.require(p,Perm.CHANCE_CRATE))return;
    if(!Cfg.feat("crate")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(blockedMsg(p,crateBlocked(p)))return;
    for(Tier t:TIERS)materialize(p,t);
    collectPending(p); // auto-collect like Paper; command remains
    Data d=data(p);
    List<String> head=new ArrayList<>();
    head.add("&7Pick a crate tier.");
    head.add("&7Keys: earn, exchange or buy.");
    head.addAll(coinsLines("Session net",
      signedPlain(sessionNet(p)),"&f"));
    head.addAll(coinsLines("Today net",
      signedPlain(todayNet(p)),"&f"));
    head.add("&7Opens all-time: &f"
      +fmt(d.getLong("chance.stats.crateOpens",0)));
    long pend=pendingTotal(p);
    if(pend>0)head.add("&e⚠ "+fmt(pend)+" items pending");
    head.add(""); head.add(footer("&d","CRATES · CHANCE"));
    Gui g=new Gui(6,pageTitle(p,"crate",null)).key("crate-hub").label("Crates")
      .reopen(()->crateHub(p)).frame(
      Cfg.mat("gui.crate.center-material","ender_chest"),
      Cfg.fill(Cfg.get("gui.crate.center-name","&d&l✦ LOTUS CRATE ✦"),
        "tier","Crates","player",p.getScoreboardName()),
      head.toArray(new String[0]))
      .back("Menu",()->{if(Lotus.has("lotuscore"))io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(p);else p.closeContainer();});
    int[] slots=Gui.spaced(TIERS.size());
    for(int i=0;i<TIERS.size();i++){Tier t=TIERS.get(i);
      double beatKey=ChanceMath.profitHitChance(t.chances(),t.values(p),t.keyPrice(p))*100;
      double averageReturn=100*t.pityEv(p)/t.keyPrice(p);
      long streak=data(p).getLong("chance.pity."+t.id(),0);
      List<String> lore=new ArrayList<>();
      lore.add(pipsLine(t));
      lore.add("&7Keys: &d"+fmt(totalKeys(p,t)));
      lore.addAll(coinsLines("Average prize",fmtD(t.pityEv(p))));
      lore.addAll(coinsLines("Key price",fmt(t.keyPrice(p))));
      lore.add(averageReturnLine(pct(averageReturn)));
      lore.add(chanceLine("Beat key price",pct(beatKey),
        ChanceCrateMath.formatOneInX(beatKey/100.0)));
      lore.add(chanceLine("Jackpot",pct(jackpotPct(t)),
        ChanceCrateMath.formatOneInX(jackpotPct(t)/100.0)));
      lore.addAll(List.of(pityLines(t,streak)));
      lore.add(t.enabled()?"&e▶ Click to view loot":"&c✖ Disabled");
      lore.add(""); lore.add(tierFooter(t));
      g.set(slots[i],It.make(t.enabled()?t.icon():"red_stained_glass_pane",
        1,t.enabled()?tierColor(t.id())+"&l"+Txt.strip(t.name())
          :"&8&l"+Txt.strip(t.name()),
        wrapAll(lore).toArray(new String[0])));}
    g.set(49,It.make("book",1,"&e&lLegend",
      "&7Most opens return less","&7than the key price.",
      "&7Average prize: mean value",
      "&7of one open, pity included.",
      "&7Average return: share of",
      "&7the key price paid back.",
      "&7Median prize: half of opens",
      "&7win less than this.",
      "&7Pity: Rare or better is",
      "&7guaranteed by the cap.",
      "&7Exchange: &f"+upgradeCost()+" lower &7make &f1 higher",
      "&71 higher &7makes &f"+downgradeYield()+" lower",
      "&7Both ways lose average value.",
      "&eShift-click: &7buy or open 10",
      "&eShift-click: &7exchange 10"));
    g.set(53,crateCloseItem());
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){if(Lotus.has("lotuscore"))
          io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(pl);
        else pl.closeContainer();return;}
      for(int i=0;i<TIERS.size();i++)if(slot==slots[i]){
        if(!TIERS.get(i).enabled()){Lotus.msg(pl,Cfg.msg("feature-disabled"));return;}
        tierGui(pl,TIERS.get(i));return;}});
    g.open(p);}
  void tierGui(ServerPlayer p,Tier t){
    if(blockedMsg(p,crateBlocked(p)))return;
    if(!t.enabled()){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    materialize(p,t); collectPending(p);
    Data d=data(p); long k=totalKeys(p,t);
    long streak=d.getLong("chance.pity."+t.id(),0);
    List<String> head=new ArrayList<>();
    head.add(pipsLine(t));
    head.add("&7Keys: &d"+fmt(k));
    head.addAll(List.of(pityLines(t,streak)));
    head.addAll(coinsLines("Median prize",
      fmtD(ChanceMath.medianValue(t.chances(),t.values(p)))));
    if(Cfg.bool("crates.duplicate-protection",true)){
      head.add("&7Duplicate item becomes Coins");
      head.add("&7at its listed item value.");}
    else head.add("&7Duplicate protection: &foff");
    head.add(boostPercent(p)>0
      ?"&7Coin Boost: &a+"+boostPercent(p)+"% &7on Coins"
      :"&7Coin Boost: &foff");
    head.add(""); head.add(tierFooter(t));
    Gui g=new Gui(6,pageTitle(p,"crate",t)).key("crate-tier-"+t.id())
      .label(Txt.strip(t.name())).reopen(()->tierGui(p,t))
      .frame(t.icon(),tierColor(t.id())+"&l"+Txt.strip(t.name()),
        wrapAll(head).toArray(new String[0]))
      .back("Crates",()->crateHub(p));
    lootRow(p,g,t);
    String[] pairs=cratePairs(p,t);
    List<String> openLore=new ArrayList<>(plainAll(k>0
      ?Cfg.textList("gui.crate.open-lore",
          List.of("&7Cost: &d1 Key","&7Keys left after: &d{keys-after}"),
          pairs)
      :Cfg.textList("gui.crate.no-keys-lore",
          List.of("&c✖ No Crate Keys","&7Earn from skill levels",
            "&7and boss rewards"),pairs)));
    // Average prize lives on the buy card only (Paper rule).
    openLore.removeIf(l->Txt.strip(l).toLowerCase(Locale.ROOT)
      .contains("average prize")||Txt.strip(l)
      .toLowerCase(Locale.ROOT).contains("click"));
    if(k>0){openLore.add("&eShift-click: open &f"+Math.min(10,k)
        +" &eat once");
      openLore.add("&e▶ Click to open");}
    else{openLore.add("&7Buy a key below,");
      openLore.add("&7exchange, or earn more.");}
    openLore.add(""); openLore.add(tierFooter(t));
    g.set(40,It.make(k>0?Cfg.mat("gui.crate.open-material","emerald")
        :Cfg.mat("gui.crate.open-disabled-material","red_stained_glass_pane"),1,
      Cfg.fill(Cfg.get(k>0?"gui.crate.open-name":"gui.crate.no-keys-name",
        k>0?"&a&lOpen Crate":"&c&lNo Crate Keys"),pairs),
      wrapAll(openLore).toArray(new String[0])));
    double beatKey=ChanceMath.profitHitChance(t.chances(),t.values(p),t.keyPrice(p))*100;
    double averageReturn=100*t.pityEv(p)/t.keyPrice(p);
    List<String> buy=new ArrayList<>();
    buy.addAll(coinsLines("Price",fmt(t.keyPrice(p))));
    buy.addAll(coinsLines("Average prize",fmtD(t.pityEv(p))));
    buy.add(averageReturnLine(pct(averageReturn)));
    buy.add(chanceLine("Beat key price",pct(beatKey),
      ChanceCrateMath.formatOneInX(beatKey/100.0)));
    buy.add(chanceLine("Jackpot",pct(jackpotPct(t)),
      ChanceCrateMath.formatOneInX(jackpotPct(t)/100.0)));
    buy.add("&cPrice is above average prize.");
    buy.add("&cYou expect to lose on average.");
    buy.add("&e▶ Click: buy 1 key");
    buy.add("&eShift-click: buy 10 keys");
    buy.addAll(coinsLines("Total for 10",fmt(t.keyPrice(p)*10)));
    buy.add(""); buy.add(tierFooter(t));
    g.set(39,It.make("gold_nugget",1,
      tierColor(t.id())+"&lBuy "+Txt.strip(keyName(t)),
      wrapAll(buy).toArray(new String[0])));
    int idx=TIERS.indexOf(t);
    if(idx<TIERS.size()-1)g.set(51,It.make("anvil",1,"&b&lUpgrade Keys",
      "&7Trade &f"+upgradeCost()+"x",
      tierColor(t.id())+Txt.strip(keyName(t)),
      "&7for &f1x",
      tierColor(TIERS.get(idx+1).id())
        +Txt.strip(keyName(TIERS.get(idx+1))),
      "&7You have: &d"+fmt(k)+"&7/&f"+upgradeCost(),
      k>=upgradeCost()?"&e▶ Click: upgrade":"&c✖ Not enough keys",
      k>=upgradeCost()?"&eShift-click: upgrade 10"
        :"&7Earn or buy more keys",
      "",footer("&b","KEY EXCHANGE")));
    if(idx>0)g.set(47,It.make("grindstone",1,"&b&lDowngrade Key",
      "&7Trade &f1x",tierColor(t.id())+Txt.strip(keyName(t)),
      "&7for &f"+downgradeYield()+"x",
      tierColor(TIERS.get(idx-1).id())
        +Txt.strip(keyName(TIERS.get(idx-1))),
      "&7You have: &d"+fmt(k),
      k>=1?"&e▶ Click: downgrade":"&c✖ No key to downgrade",
      k>=1?"&eShift-click: downgrade 10":"&7Earn or buy a key",
      "",footer("&b","KEY EXCHANGE")));
    g.set(49,It.make("book",1,"&b&lKey Exchange",
      "&7"+upgradeCost()+" lower keys make 1 higher",
      "&71 higher key makes "+downgradeYield()+" lower",
      "&7Both ways lose average value.",
      "&eShift-click: &7exchange 10",
      "",footer("&b","KEY EXCHANGE")));
    g.set(53,crateCloseItem());
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){crateHub(pl);return;}
      switch(slot){
        case 40->open(pl,t,shift?10:1);
        case 39->buyKeys(pl,t,shift?10:1);
        case 51->{if(idx<TIERS.size()-1)exchange(pl,t,TIERS.get(idx+1),upgradeCost(),1,shift?10:1);}
        case 47->{if(idx>0)exchange(pl,t,TIERS.get(idx-1),1,downgradeYield(),shift?10:1);}
        default->{}}});
    g.open(p);}
  static String rarityColor(String r){return switch(r){
    case "RARE"->"&9";case "EPIC"->"&5";case "LEGENDARY"->"&6";
    case "MYTHIC"->"&d";case "DIVINE"->"&b";default->"&f";};}
  void buyKeys(ServerPlayer p,Tier t,int n){
    if(blockedMsg(p,crateBlocked(p))||!moneyClickOk(p))return;
    Data d=data(p); long total=t.keyPrice(p)*(long)n;
    if(!t.enabled()||!Cfg.feat("crate")){Lotus.msg(p,Cfg.msg("feature-disabled"));Gui.sound(p,"error");return;}
    if(!d.take(total)){Lotus.msg(p,"&c✖ Need &6"+fmt(total)+" Coins &7(bal "+fmt(d.coins())+")");return;}
    setPaidKeys(p,t,paidKeys(p,t)+n);
    long stored=addKeys(p,t,n);
    Lotus.msg(p,"&a✔ Bought &d"+n+"x "+Txt.strip(t.name())+" Key &7for &6"+fmt(total)
      +" Coins &7(keys "+fmt(totalKeys(p,t))+", bal "+fmt(d.coins())+")"
      +(stored>0?" &e(inventory full: "+stored+" stored, free space + reopen crate)":" &7— in your inventory"));
    Gui.sound(p,"buy");
    tierGui(p,t);}
  static long upgradeCost(){return Math.max(2,Math.min(64,
    Cfg.lng("crates.upgrade-cost",4)));}
  static long downgradeYield(){return Math.max(1,
    Math.min(upgradeCost()-1,Cfg.lng("crates.downgrade-yield",3)));}
  void exchange(ServerPlayer p,Tier from,Tier to,long cost,long yield,int times){
    if(blockedMsg(p,crateBlocked(p))||!moneyClickOk(p))return;
    if(!from.enabled()||!to.enabled()||!Cfg.feat("crate")){
      Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    Data d=data(p); int done=0;
    for(int i=0;i<times;i++){
      if(totalKeys(p,from)<cost)break;
      long paidFrom=paidKeys(p,from);
      long paidUsed=Math.min(cost,Math.max(0,paidFrom-(totalKeys(p,from)-cost)));
      consumeKeys(p,from,cost); addKeys(p,to,yield); done++;
      setPaidKeys(p,from,paidFrom-paidUsed);
      if(paidUsed>0)setPaidKeys(p,to,paidKeys(p,to)+yield);}
    if(done==0)Lotus.msg(p,"&c✖ Need &d"+cost+" "+Txt.strip(from.name())+" keys");
    else Lotus.msg(p,"&a✔ Exchanged &d"+(cost*done)+" → "+(yield*done)
      +" keys &7("+Txt.strip(to.name())+" keys "+fmt(totalKeys(p,to))+")");
    tierGui(p,from);}
  void open(ServerPlayer p,Tier t,int n){
    if(!Perm.require(p,Perm.CHANCE_USE)||!Perm.require(p,Perm.CHANCE_CRATE))return;
    if(blockedMsg(p,crateBlocked(p)))return;
    if(!t.enabled()||!Cfg.feat("crate")){Lotus.msg(p,Cfg.msg("feature-disabled"));Gui.sound(p,"error");return;}
    if(ANIMATING.contains(p.getUUID())){
      Lotus.msg(p,"&eAlready opening — wait for the roll.");return;}
    Data d=data(p); int count=(int)Math.min(n,totalKeys(p,t));
    if(count<=0){Lotus.msg(p,"&c✖ No "+Txt.strip(t.name())+" keys — buy one or earn from boss/skills");return;}
    long paidLeft=paidKeys(p,t); long freeLeft=totalKeys(p,t)-paidLeft;
    if(count==1){
      consumeKeys(p,t,1);
      boolean paidKey=freeLeft<=0;
      if(paidKey)setPaidKeys(p,t,paidLeft-1);
      Roll roll=rollOne(p,t,paidKey);
      d.set("chance.anim.crate",t.id()+"|"+roll.idx()+"|"+roll.coins()
        +"|"+roll.conversion()+"|"+(roll.duplicate()?"1":"0")
        +"|"+roll.loot().mat()+"|"+roll.loot().amount()
        +"|"+roll.loot().rarity());
      animateCrate(p,t,roll);
      return;}
    long totalCoins=0; double totalValue=0; int pendingAdded=0;
    int paidOpened=0,freeOpened=0; long keyCost=0; long allKeyCost=0;
    Map<String,Integer> items=new LinkedHashMap<>(); String bestRarity="COMMON";
    int duplicates=0;
    for(int i=0;i<count;i++){
      consumeKeys(p,t,1);
      boolean paidKey=freeLeft<=0;
      if(paidKey){paidLeft--;paidOpened++;}else{freeLeft--;freeOpened++;}
      Roll roll=rollOne(p,t,paidKey);
      keyCost+=paidKey?roll.keyPrice():0; allKeyCost+=roll.keyPrice();
      totalCoins+=roll.coins()+roll.conversion(); totalValue+=roll.value();
      if(roll.duplicate())duplicates++;
      else{pendingAdded+=giveOrPending(p,roll.loot().mat(),roll.loot().amount());
        items.merge(roll.loot().mat(),roll.loot().amount(),Integer::sum);}
      if(rarityRank(roll.loot().rarity())>rarityRank(bestRarity))
        bestRarity=roll.loot().rarity();}
    long appliedCoins=Lotus.coins(p,totalCoins,"crate loot");
    if(appliedCoins<totalCoins)totalValue-=totalCoins-appliedCoins;
    setPaidKeys(p,t,paidLeft);
    long net=Math.round(totalValue)-keyCost;
    StringBuilder reward=new StringBuilder("&6+"+fmt(appliedCoins)+" Coins");
    items.forEach((mat,amt)->reward.append(" &7+ &f").append(fmt(amt))
      .append(" ").append(pretty(mat)));
    // Celebration only when value beat every key price (Paper),
    // even when some keys were free (net above charges paid only).
    Lotus.msg(p,(Math.round(totalValue)>allKeyCost?"&a✔ YOU WON ":"&d✦ ")+"&f"+count+"x "+Txt.strip(t.name())
      +" &7· best "+rarityColor(bestRarity)+bestRarity
      +(duplicates>0?" &7· &e"+duplicates+" duplicate"+(duplicates>1?"s":"")
        +" converted":""));
    long pendTotal=pendingTotal(p);
    Lotus.msg(p,"&7Reward "+reward+" &7· net "+signed(net)
      +(freeOpened>0?" &7("+freeOpened+" free key"+(freeOpened>1?"s":"")+", not charged)":"")
      +" Coins &7· session "+signed(sessionNet(p))
      +" &7· keys left &d"+fmt(totalKeys(p,t))+" &7· bal &6"+fmt(d.coins())
      +(pendTotal>0?" &7· &e⚠ "+fmt(pendTotal)+" pending &7· &e/lotus crate collect":""));
    if(pendingAdded>0)Lotus.msg(p,"&e⚠ Inventory full: &f"+fmt(pendingAdded)
      +" &eitems pending &7· free space, &e/lotus crate collect &7(nothing lost)");
    tierGui(p,t);}
  static int rarityRank(String r){return switch(r){
    case "RARE"->1;case "EPIC"->2;case "LEGENDARY"->3;case "MYTHIC"->4;default->0;};}
  static String pretty(String mat){StringBuilder b=new StringBuilder();
    for(String w:mat.split("_")){if(b.length()>0)b.append(' ');
      b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));}
    return b.toString();}
  // ---------- gamble ----------
  record Game(String id,String name,String icon,long min,long step,String odds){}
  static final List<Game> GAMES=List.of(
    new Game("coinflip","&6&lCoin Flip","sunflower",100,10,""),
    new Game("dice","&f&lDice","bone",100,10,""),
    new Game("slots","&e&lSlots","bell",100,10,""),
    new Game("roulette","&c&lRoulette","target",100,10,""),
    new Game("jackpot","&d&lJackpot","beacon",500,20,""));
  static String oddsLine(Game gm){double win=ChanceMath.winChance(gm.id());
    return chanceLine("Win chance",pct(win*100),
      ChanceCrateMath.formatOneInX(win));}
  String averageReturnLine(Game gm,long bet){
    return averageReturnLine(pct(rtp(gm,bet)*100));}
  static String[] choiceLore(String effect,long bet,long payout,
      Game gm,String click){
    List<String> lore=new ArrayList<>();
    if(effect!=null)lore.add(effect);
    lore.addAll(coinsLines("Bet",fmt(bet)));
    lore.addAll(coinsLines("Win",fmt(payout)));
    lore.add(oddsLine(gm)); lore.add(click);
    lore.add(""); lore.add(gameFooter(gm));
    return wrapAll(lore).toArray(new String[0]);}
  static final long[] PRESETS={100,500,1000,5000,10000,100000,1000000,10000000,
    100000000,1000000000L,10000000000L,100000000000L,1000000000000L};
  static final Map<String,String> CHOICE=new HashMap<>();
  static final Map<String,Long> LAST_PLAY=new HashMap<>();
  static Data global(){return Data.of(new UUID(0L,0L));}
  static long pool(){long seed=Cfg.lng("gamble.jackpot.seed",1000);
    return Math.max(0,global().getLong("chance.jackpot.pool",seed));}

  // Bet selection, same as Paper: percent selection is stored as
  // the percent itself and recomputes from the live balance on
  // every open/play, so 10% stays selected after win AND loss
  // (10% is the max bet; storing only the amount lost the
  // selection on a win). Fixed selection stores the amount.
  static final double[] PCT_PRESETS={0.1,0.5,1,5,10};
  /** Config gamble.bet-presets-percent (Paper key), max 7 for the row. */
  static double[] pctPresets(){
    List<Double> out=new ArrayList<>();
    for(String s:Cfg.list("gamble.bet-presets-percent",List.of()))
      try{double v=Double.parseDouble(s.trim());
        if(v>0&&v<=100&&!out.contains(v))out.add(v);}catch(Exception ignored){}
    for(double v:PCT_PRESETS)if(!out.contains(v))out.add(v);
    Collections.sort(out);
    return out.stream().limit(7).mapToDouble(Double::doubleValue).toArray();}
  /** Config gamble.bet-presets (Paper key), sorted unique positive. */
  static long[] fixedPresets(){
    List<Long> out=new ArrayList<>();
    for(String s:Cfg.list("gamble.bet-presets",List.of()))
      try{long v=Long.parseLong(s.trim());
        if(v>0&&!out.contains(v))out.add(v);}catch(Exception ignored){}
    for(long v:PRESETS)if(!out.contains(v))out.add(v);
    Collections.sort(out);
    return out.stream().mapToLong(Long::longValue).toArray();}
  static final String[] PCT_MATS={"light_blue_dye","blue_dye","purple_dye",
    "magenta_dye","pink_dye","red_dye","orange_dye"};
  static final String[] FIXED_MATS={"iron_nugget","gold_nugget","iron_ingot",
    "gold_ingot","emerald","diamond","netherite_ingot"};
  static final Map<UUID,Double> BET_PCT=new HashMap<>();
  static final Map<UUID,Long> BET_AMT=new HashMap<>();
  static long gameMin(Game gm){long min=Math.max(1,
      Cfg.lng("gamble.games."+gm.id()+".min-bet",gm.min()));
    return min%gm.step()==0?min:(min/gm.step()+1)*gm.step();}
  static long gameCooldownMs(Game gm){return Math.max(0,
      Cfg.lng("gamble.games."+gm.id()+".cooldown-seconds",3))*1000L;}
  long maxBet(ServerPlayer p){return maxBet(p,GAMES.get(0));}
  long maxBet(ServerPlayer p,Game gm){Data d=data(p);
    long floor=Math.max(1,Cfg.lng("gamble.games."+gm.id()+".max-bet",10000));
    return Math.max(Math.max(floor,ChanceMath.wealthScaledMaxBet(d.coins())),
      wealthTier(d.coins(),"max-bet"));}
  /** gamble.wealth-tiers floor for a balance/wealth (Paper list;
   *  formula scaling still applies on top, tiers can only raise). */
  static long wealthTier(long basis,String field){
    long best=0;
    for(String k:Cfg.keys("gamble.wealth-tiers")){
      if(!k.endsWith(".balance"))continue;
      String b=k.substring(0,k.length()-".balance".length());
      if(basis>=Cfg.lng(b+".balance",Long.MAX_VALUE))
        best=Math.max(best,Cfg.lng(b+"."+field,0));}
    return best;}
  static long dailyLimit(String key,long def,long wealth,boolean wager){
    long base=Cfg.lng(key,def); if(base<=0)return 0;
    return Math.max(Math.max(base,wager
      ?ChanceMath.wealthScaledDailyWagerLimit(wealth)
      :ChanceMath.wealthScaledDailyLossLimit(wealth)),
      wealthTier(wealth,wager?"daily-wager-limit":"daily-loss-limit"));}
  long betFor(ServerPlayer p,Game gm){
    Double pct=BET_PCT.get(p.getUUID());
    if(pct!=null){long amt=ChanceMath.percentBet(data(p).coins(),pct,
        20,100,maxBet(p));
      if(amt>0)return ChanceMath.clampBet(amt,gameMin(gm),maxBet(p,gm),gm.step());}
    long amt=BET_AMT.getOrDefault(p.getUUID(),500L);
    long clamped=ChanceMath.clampBet(amt,gameMin(gm),maxBet(p,gm),gm.step());
    if(pct==null)BET_AMT.put(p.getUUID(),clamped);
    return clamped;}
  List<Long> visiblePresets(ServerPlayer p){
    long max=maxBet(p); List<Long> out=new ArrayList<>();
    long[] presets=fixedPresets();
    for(long b:presets)if(b<=max)out.add(b);
    if(out.isEmpty())out.add(ChanceMath.clampBet(presets[0],100,max,20));
    if(out.size()>7)out=out.subList(out.size()-7,out.size());
    return out;}
  static int presetRowStart(int row,int count){
    int n=Math.max(0,Math.min(count,7)); return row+(9-n)/2;}
  static String pctText(double v){
    return v==Math.rint(v)?""+(long)v:trim(v);}
  double rtp(Game gm,long bet){return switch(gm.id()){
    case "coinflip"->ChanceMath.coinflipRtp(
      (int)Cfg.lng("gamble.coinflip-streak-protection",8));
    case "dice"->ChanceMath.diceRtp();
    case "slots"->ChanceMath.slotsRtp();
    case "roulette"->ChanceMath.rouletteRtp();
    default->ChanceMath.jackpotRtp(pool(),bet);};}
  void presetRows(ServerPlayer p,Gui g,Game gm,long bet){
    double[] pctPresets=pctPresets();
    int pctStart=presetRowStart(27,pctPresets.length);
    Double sel=BET_PCT.get(p.getUUID());
    for(int i=0;i<pctPresets.length;i++){double pct=pctPresets[i];
      long amt=ChanceMath.percentBet(data(p).coins(),pct,20,100,maxBet(p));
      boolean selected=sel!=null&&Math.abs(sel-pct)<0.0001;
      if(selected&&amt>0)amt=bet;
      boolean exact=amt>0&&data(p).coins()>0
        &&Math.abs(amt*100.0/data(p).coins()-pct)<0.05;
      List<String> lore=new ArrayList<>();
      if(amt>0)lore.addAll(coinsLines("Bet",fmt(amt)));
      else lore.add("&c✖ Balance too low");
      lore.add(exact?"&7Stays "+pctText(pct)
          +"% after a win or loss"
        :"&7Smallest/largest bet applies");
      lore.add(selected?"&a✔ Selected bet"
        :amt>0?"&e▶ Click to bet this":"&7Earn Coins first");
      g.set(pctStart+i,It.make(PCT_MATS[i],1,
        (selected?"&a&l":"&6&l")+pctText(pct)+"% of balance",
        wrapAll(lore).toArray(new String[0])));}
    List<Long> visible=visiblePresets(p);
    int fixedStart=presetRowStart(36,visible.size());
    for(int i=0;i<visible.size();i++){long preset=visible.get(i);
      boolean selected=sel==null&&preset==bet;
      List<String> lore=new ArrayList<>();
      if(preset>data(p).coins()){lore.add("&c✖ Over your balance");
        lore.addAll(coinsLines("Balance",fmt(data(p).coins())));}
      lore.add("&7Fixed amount.");
      lore.add(selected?"&a✔ Selected bet":"&e▶ Click to bet this");
      g.set(fixedStart+i,It.make(FIXED_MATS[Math.min(i,6)],1,
        (selected?"&a&l":"&6&l")+fmt(preset)+" Coins",
        wrapAll(lore).toArray(new String[0])));}}
  /** True when a preset was picked (caller reopens). */
  boolean presetClick(ServerPlayer p,int slot){
    double[] pctPresets=pctPresets();
    int pctStart=presetRowStart(27,pctPresets.length);
    if(slot>=pctStart&&slot<pctStart+pctPresets.length){
      double pct=pctPresets[slot-pctStart];
      long amt=ChanceMath.percentBet(data(p).coins(),pct,20,100,maxBet(p));
      if(amt<=0)return false;
      Double cur=BET_PCT.get(p.getUUID());
      if(cur!=null&&Math.abs(cur-pct)<0.0001)return false;
      BET_PCT.put(p.getUUID(),pct); return true;}
    List<Long> visible=visiblePresets(p);
    int fixedStart=presetRowStart(36,visible.size());
    if(slot>=fixedStart&&slot<fixedStart+visible.size()){
      if(!BET_PCT.containsKey(p.getUUID())
        &&visible.get(slot-fixedStart).equals(BET_AMT.get(p.getUUID())))
        return false;
      BET_PCT.remove(p.getUUID());
      BET_AMT.put(p.getUUID(),visible.get(slot-fixedStart));
      return true;}
    return false;}
  void gambleHub(ServerPlayer p){
    if(!Perm.require(p,Perm.CHANCE_USE)||!Perm.require(p,Perm.CHANCE_GAMBLE))return;
    if(!Cfg.feat("gamble")||!Cfg.bool("gamble.enabled",true)){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(blockedMsg(p,gambleBlocked(p)))return;
    Data d=data(p); rollDaily(d);
    long bet=betFor(p,GAMES.get(0));
    List<String> purse=new ArrayList<>(plainAll(Cfg.textList(
      "gui.purse.lore",
      List.of("&7Balance: &6{coins} Coins","&7Discount: &a{discount}%"),
      "coins",fmt(d.coins()),"discount",io.github.ik4w4.lotus.modules.core.CoreModule.discountText(p))));
    purse.addAll(coinsLines("Bet",fmt(bet)));
    purse.addAll(coinsLines("Session net",
      signedPlain(sessionNet(p)),"&f"));
    purse.addAll(coinsLines("Today net",
      signedPlain(todayNet(p)),"&f"));
    purse.add(""); purse.add(footer("&6","PURSE · GAMBLE"));
    Gui g=new Gui(6,gambleTitle(p,null)).key("gamble-hub").label("Gamble")
      .reopen(()->gambleHub(p)).frame("chest",
      Cfg.get("gui.purse.name","&6&lPurse"),
      wrapAll(purse).toArray(new String[0]))
      .back("Menu",()->{if(Lotus.has("lotuscore"))io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(p);else p.closeContainer();});
    int[] slots=Gui.spaced(GAMES.size());
    for(int i=0;i<GAMES.size();i++){Game gm=GAMES.get(i);
      long gb=betFor(p,gm);
      List<String> lore=new ArrayList<>();
      switch(gm.id()){
        case "coinflip"->{lore.add("&7Pick Heads or Tails.");
          lore.add(oddsLine(gm));
          lore.addAll(coinsLines("Pays x"
            +pct(ChanceMath.COINFLIP_MULTIPLIER),
            fmt(ChanceMath.payoutFor(gb,
              ChanceMath.COINFLIP_MULTIPLIER))));
          lore.add("&7Includes streak refunds.");}
        case "dice"->{lore.add("&7Exactly 7 or Any Double.");
          lore.add("&7Each wins on 6 of 36 rolls.");
          lore.add(oddsLine(gm));
          lore.addAll(coinsLines("Pays x"
            +pct(ChanceMath.DICE_MULTIPLIER),
            fmt(ChanceMath.payoutFor(gb,
              ChanceMath.DICE_MULTIPLIER))));}
        case "slots"->{lore.add("&7Three of a kind only.");
          lore.add(oddsLine(gm));
          lore.add("&7Cherry pays x"
            +pct(ChanceMath.SLOT_TRIPLE_MULTIPLIERS[0])
            +", Lemon x"
            +pct(ChanceMath.SLOT_TRIPLE_MULTIPLIERS[1]));
          lore.add("&7Bell pays x"
            +pct(ChanceMath.SLOT_TRIPLE_MULTIPLIERS[2]));
          lore.add("&7Lotus pays x"
            +pct(ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]));
          lore.add(chanceLine("Lotus chance",
            pct(ChanceMath.slotJackpotChance()*100),
            ChanceCrateMath.formatOneInX(
              ChanceMath.slotJackpotChance())));
          lore.add(chanceLine("Pair chance",
            pct(ChanceMath.slotPairChance()*100),
            ChanceCrateMath.formatOneInX(
              ChanceMath.slotPairChance())));
          lore.add("&7Pairs pay nothing.");}
        case "roulette"->{lore.add("&7Pick 7, 13 or 21.");
          lore.add("&7One of "+ChanceMath.ROULETTE_NUMBERS
            +" numbers wins.");
          lore.add(oddsLine(gm));
          lore.addAll(coinsLines("Pays x"
            +pct(ChanceMath.ROULETTE_MULTIPLIER),
            fmt(ChanceMath.payoutFor(gb,
              ChanceMath.ROULETTE_MULTIPLIER))));}
        default->{lore.add("&7Win the whole pool.");
          lore.add(oddsLine(gm));
          lore.add("&7Average return now: &f"
            +pct(rtp(gm,gb)*100)+"%");
          lore.add("&7Long-run average: &f"
            +pct(ChanceMath.jackpotLongRunRtp(
              Cfg.lng("gamble.jackpot.seed",1000),gb)*100)+"%");
          lore.add("&7Long-run counts the seed.");}}
      if(!gm.id().equals("jackpot"))
        lore.add(averageReturnLine(gm,gb));
      lore.addAll(coinsLines("Bet",fmt(gb)));
      lore.addAll(rangeLines(gameMin(gm),maxBet(p,gm)));
      boolean enabled=Cfg.bool("gamble.games."+gm.id()+".enabled",true);
      lore.add(enabled?"&e▶ Click to play":"&c✖ Disabled");
      lore.add(""); lore.add(gameFooter(gm));
      g.set(slots[i],It.make(gm.icon(),1,
        enabled?gameColor(gm)+"&l"+Txt.strip(gm.name())
          :"&8&l"+Txt.strip(gm.name()),
        wrapAll(lore).toArray(new String[0])));}
    g.set(37,It.make("knowledge_book",1,"&d&lYour Stats",
      "&7Plays, wins and net result","&7for every game.",
      "&e▶ Click to view","",footer("&d","GAMBLE · STATS")));
    long wealth=ChanceMath.wealthBasis(d.coins(),
      d.getLong("chance.daily.netLoss",0),0);
    long lossLimit=dailyLimit("gamble.daily-loss-limit",50000,wealth,false);
    long wagerLimit=dailyLimit("gamble.daily-wager-limit",250000,wealth,true);
    long netLoss=d.getLong("chance.daily.netLoss",0);
    long wagered=d.getLong("chance.daily.wagered",0);
    List<String> daily=new ArrayList<>();
    if(lossLimit>0){
      daily.addAll(coinsLines("Net loss today",fmt(netLoss),"&c"));
      daily.addAll(coinsLines("Loss limit",fmt(lossLimit),"&f"));
      daily.add("&7Loss limit used: &f"
        +pct(ChanceMath.limitPercent(netLoss,lossLimit))+"%");}
    else daily.add("&7No daily loss limit.");
    if(wagerLimit>0){
      daily.addAll(coinsLines("Wagered today",fmt(wagered)));
      daily.addAll(coinsLines("Wager limit",fmt(wagerLimit),"&f"));
      daily.add("&7Wager limit used: &f"
        +pct(ChanceMath.limitPercent(wagered,wagerLimit))+"%");}
    else daily.add("&7No daily wager limit.");
    long lossOver=ChanceMath.limitOver(netLoss,lossLimit);
    long wagerOver=ChanceMath.limitOver(wagered,wagerLimit);
    if(lossOver>0||wagerOver>0){
      daily.addAll(coinsLines("Over loss limit by",
        fmt(lossOver),"&c"));
      daily.addAll(coinsLines("Over wager limit by",
        fmt(wagerOver),"&c"));}
    else if(lossLimit>0||wagerLimit>0){
      daily.addAll(coinsLines("Loss room left",
        fmt(ChanceMath.limitRemaining(netLoss,lossLimit)),"&f"));
      daily.addAll(coinsLines("Wager room left",
        fmt(ChanceMath.limitRemaining(wagered,wagerLimit)),"&f"));}
    double warnPct=Cfg.dbl("responsible-play.limit-warning-percent",80);
    if(lossOver==0&&wagerOver==0
      &&(ChanceMath.limitWarningDue(netLoss,lossLimit,warnPct)
      ||ChanceMath.limitWarningDue(wagered,wagerLimit,warnPct))){
      daily.add("&e⚠ Near a daily limit");
      daily.add("&7"+pct(warnPct)+"% or more used");}
    daily.add("&7Limits grow with wealth.");
    daily.addAll(coinsLines("Counted wealth",fmt(wealth),"&f"));
    daily.add(""); daily.add(footer("&b","GAMBLE · LIMITS"));
    g.set(40,It.make("clock",1,"&b&lDaily Limits",
      wrapAll(daily).toArray(new String[0])));
    List<String> poolLore=new ArrayList<>();
    poolLore.addAll(coinsLines("Pool",fmt(pool())));
    poolLore.add("&7"+pct(ChanceMath.JACKPOT_POOL_FRACTION*100)
      +"% of each bet feeds it.");
    poolLore.add(chanceLine("Win chance",
      pct(ChanceMath.JACKPOT_WIN_CHANCE*100),
      ChanceCrateMath.formatOneInX(ChanceMath.JACKPOT_WIN_CHANCE)));
    poolLore.add(""); poolLore.add(footer("&d","JACKPOT · GAMBLE"));
    g.set(43,It.make("nether_star",1,"&d&lJackpot Pool",
      wrapAll(poolLore).toArray(new String[0])));
    g.set(49,It.make("book",1,"&e&lLegend",
      "&7Most plays lose.","&7Rare plays win huge.",
      "&7Win chance shows percent","&7and 1-in-X odds.",
      "&7Average return: share of",
      "&7bets paid back over time.",
      "&7Below 100% means you",
      "&7expect to lose on average.",
      "&7Jackpot return is live:",
      "&7it moves with the pool."));
    g.onClick((pl,slot,shift,right)->{
      if(slot==37){gambleStats(pl);return;}
      if(slot==45){if(Lotus.has("lotuscore"))
          io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(pl);
        else pl.closeContainer();return;}
      for(int i=0;i<GAMES.size();i++)if(slot==slots[i]){
        if(!Cfg.bool("gamble.games."+GAMES.get(i).id()+".enabled",true)){
          Lotus.msg(pl,"&c✖ "+Txt.strip(GAMES.get(i).name())+" disabled.");return;}
        gameGui(pl,GAMES.get(i));return;}});
    g.open(p);}
  void gambleStats(ServerPlayer p){
    Data d=data(p); rollDaily(d);
    List<String> head=new ArrayList<>();
    head.addAll(coinsLines("Session net",
      signedPlain(sessionNet(p)),"&f"));
    head.addAll(coinsLines("Today net",
      signedPlain(todayNet(p)),"&f"));
    head.add(""); head.add(footer("&d","GAMBLE · STATS"));
    Gui g=new Gui(6,gambleTitle(p,null)).key("gamble-stats").label("Stats")
      .reopen(()->gambleStats(p)).frame("knowledge_book",
      "&d&lGamble Stats",wrapAll(head).toArray(new String[0]))
      .back("Gamble",()->gambleHub(p));
    int[] slots=Gui.spaced(GAMES.size());
    long plays=0,wins=0,wagered=0,returned=0;
    for(int i=0;i<GAMES.size();i++){Game gm=GAMES.get(i);
      long pl=d.getLong("chance.stats."+gm.id()+".plays",0);
      long w=d.getLong("chance.stats."+gm.id()+".wins",0);
      long wg=d.getLong("chance.stats."+gm.id()+".wagered",0);
      long rt=d.getLong("chance.stats."+gm.id()+".returned",0);
      plays+=pl;wins+=w;wagered+=wg;returned+=rt;
      g.set(slots[i],statsIcon(gm,pl,w,wg,rt));}
    long gambleToday=d.getLong("chance.today.gambleReturned",0)
      -d.getLong("chance.today.gambleWagered",0);
    g.set(40,statsIcon(null,plays,wins,wagered,returned,
      coinsLines("Today net (gamble)",
        signedPlain(gambleToday),"&f")));
    g.set(49,It.make("book",1,"&e&lLegend",
      "&7Your return: returned","&7divided by wagered.",
      "&7Average return for each",
      "&7game is on its hub card.",
      "&7Short runs swing a lot."));
    g.onClick((pl,slot,shift,right)->{if(slot==45)gambleHub(pl);});
    g.open(p);}
  ItemStack statsIcon(Game gm,long plays,long wins,
      long wagered,long returned){
    return statsIcon(gm,plays,wins,wagered,returned,List.of());}
  ItemStack statsIcon(Game gm,long plays,long wins,
      long wagered,long returned,List<String> extra){
    List<String> lore=new ArrayList<>();
    lore.add("&7Plays: &f"+fmt(plays));
    lore.add("&7Wins: &a"+fmt(wins));
    lore.add("&7Not won: &c"+fmt(plays-wins));
    lore.addAll(coinsLines("Wagered",fmt(wagered)));
    lore.addAll(coinsLines("Returned",fmt(returned)));
    lore.addAll(coinsLines("Net",signedPlain(returned-wagered),"&f"));
    lore.add("&7Your return: &f"+(wagered>0
      ?pct(ChanceMath.realizedRtp(returned,wagered)*100)+"%"
      :"no bets yet"));
    lore.addAll(extra);
    lore.add("");
    lore.add(gm==null?footer("&d","GAMBLE · STATS")
      :footer(gameColor(gm),
        Txt.strip(gm.name()).toUpperCase(Locale.ROOT)+" · STATS"));
    return It.make(gm==null?"ender_chest":gm.icon(),1,
      gm==null?"&d&lAll Games"
        :gameColor(gm)+"&l"+Txt.strip(gm.name()),
      wrapAll(lore).toArray(new String[0]));}
  String choice(ServerPlayer p,Game gm){
    return CHOICE.getOrDefault(p.getUUID()+":"+gm.id(),
      switch(gm.id()){case "coinflip"->"heads";case "dice"->"seven";case "roulette"->"7";default->"";});}
  void gameGui(ServerPlayer p,Game gm){
    if(blockedMsg(p,gambleBlocked(p)))return;
    Data d=data(p); rollDaily(d);
    long bet=betFor(p,gm);
    List<String> head=new ArrayList<>();
    head.addAll(coinsLines("Bet",fmt(bet)));
    head.addAll(coinsLines("Balance",fmt(d.coins())));
    head.addAll(rangeLines(gameMin(gm),maxBet(p,gm)));
    head.add(""); head.add(gameFooter(gm));
    Gui g=new Gui(6,gambleTitle(p,gm)).key("gamble-"+gm.id())
      .label(Txt.strip(gm.name())).reopen(()->gameGui(p,gm))
      .frame(gm.icon(),gameColor(gm)+"&l"+Txt.strip(gm.name()),
        wrapAll(head).toArray(new String[0]))
      .back("Gamble",()->gambleHub(p));
    // One button per choice, same slots as Paper.
    switch(gm.id()){
      case "coinflip"->{long payout=ChanceMath.payoutFor(bet,
          ChanceMath.COINFLIP_MULTIPLIER);
        List<String> side=new ArrayList<>();
        side.addAll(coinsLines("Bet",fmt(bet)));
        side.addAll(coinsLines("Win",fmt(payout)));
        side.add("&7Pays x"+pct(ChanceMath.COINFLIP_MULTIPLIER)
          +" your bet.");
        side.addAll(coinsLines("Profit if you win",
          "+"+fmt(payout-bet),"&a"));
        side.add(oddsLine(gm));
        side.addAll(coinsLines("Lose","-"+fmt(bet),"&c"));
        side.add("&e▶ Click to flip");
        side.add(""); side.add(gameFooter(gm));
        String[] lore=wrapAll(side).toArray(new String[0]);
        g.set(11,It.make("gold_block",1,"&6&lHEADS",lore));
        g.set(15,It.make("iron_block",1,"&f&lTAILS",lore));}
      case "dice"->{long payout=ChanceMath.payoutFor(bet,
          ChanceMath.DICE_MULTIPLIER);
        g.set(11,It.make("white_concrete",1,"&a&lExactly 7",
          choiceLore("&7Two dice sum to exactly 7.",bet,payout,gm,
            "&e▶ Click to roll")));
        g.set(15,It.make("black_concrete",1,"&b&lAny Double",
          choiceLore("&7Both dice show the same number.",bet,
            payout,gm,"&e▶ Click to roll")));}
      case "slots"->{String[] mats={"apple","golden_carrot","bell"};
        String[] names={"&c&lCherry","&e&lLemon","&6&lBell"};
        int[] reels={11,13,15};
        for(int i=0;i<3;i++)g.set(reels[i],It.make(mats[i],1,names[i],
          "&7Reel "+(i+1)));
        List<String> spin=new ArrayList<>();
        spin.addAll(coinsLines("Bet",fmt(bet)));
        spin.add("&7Pairs pay nothing.");
        spin.add(oddsLine(gm));
        spin.add(averageReturnLine(gm,bet));
        spin.addAll(coinsLines("Lotus pays x"
          +pct(ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]),
          fmt(ChanceMath.payoutFor(bet,
            ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3]))));
        spin.add(chanceLine("Lotus chance",
          pct(ChanceMath.slotJackpotChance()*100),
          ChanceCrateMath.formatOneInX(
            ChanceMath.slotJackpotChance())));
        spin.add("&e▶ Click to spin");
        spin.add(""); spin.add(gameFooter(gm));
        g.set(22,It.make("emerald",1,"&a&lSpin",
          wrapAll(spin).toArray(new String[0])));}
      case "roulette"->{int[] nums={7,13,21};int[] ns={11,13,15};
        String[] mats={"red_concrete","black_concrete","green_concrete"};
        String[] cols={"&c&l","&8&l","&a&l"};
        long payout=ChanceMath.payoutFor(bet,
          ChanceMath.ROULETTE_MULTIPLIER);
        for(int i=0;i<3;i++)g.set(ns[i],It.make(mats[i],1,
          cols[i]+"Number "+nums[i],
          choiceLore(null,bet,payout,gm,"&e▶ Click to spin")));}
      default->{List<String> enter=new ArrayList<>();
        enter.addAll(coinsLines("Bet",fmt(bet)));
        enter.addAll(coinsLines("Win up to",
          fmt(pool()+ChanceMath.jackpotContribution(bet))));
        enter.add(oddsLine(gm));
        enter.add("&e▶ Click to enter");
        enter.add(""); enter.add(gameFooter(gm));
        g.set(13,It.make("beacon",1,"&d&lEnter Jackpot",
          wrapAll(enter).toArray(new String[0])));}}
    double averageReturn=rtp(gm,bet);
    if(!gm.id().equals("slots")){
      List<String> betLore=new ArrayList<>();
      if(gm.id().equals("jackpot"))
        betLore.add("&7Average return now: &f"
          +pct(averageReturn*100)+"%");
      else betLore.add(averageReturnLine(gm,bet));
      betLore.addAll(coinsLines("Session net",
        signedPlain(sessionNet(p)),"&f"));
      if(gm.id().equals("coinflip"))
        betLore.addAll(List.of(streakLines(p,bet)));
      else betLore.add("&7Pick a choice above.");
      betLore.add(""); betLore.add(gameFooter(gm));
      g.set(22,It.make("name_tag",1,"&6&lYour Bet",
        wrapAll(betLore).toArray(new String[0])));}
    presetRows(p,g,gm,bet);
    g.set(49,It.make("book",1,"&e&lLegend",
      "&7Most plays lose.","&7Rare plays win huge.",
      averageReturn>=1.0?"&aThis pool: profit expected"
        :"&cYou expect to lose",
      averageReturn>=1.0?"&aon average at this bet."
        :"&con average at this bet."));
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){gambleHub(pl);return;}
      if(presetClick(pl,slot)){gameGui(pl,gm);return;}
      String pick=switch(gm.id()){
        case "coinflip"->slot==11?"heads":slot==15?"tails":null;
        case "dice"->slot==11?"seven":slot==15?"double":null;
        case "slots"->slot==22?"":null;
        case "roulette"->slot==11?"7":slot==13?"13":slot==15?"21":null;
        default->slot==13?"":null;};
      if(pick!=null){CHOICE.put(pl.getUUID()+":"+gm.id(),pick);
        play(pl,gm,betFor(pl,gm));}});
    g.open(p);}
  String[] streakLines(ServerPlayer p,long bet){
    int threshold=(int)Cfg.lng("gamble.coinflip-streak-protection",8);
    if(threshold<=0)return new String[]{"&7Streak protection: &foff"};
    Data d=data(p); long streak=d.getLong("chance.coinflip.lossStreak",0);
    long minBet=d.getLong("chance.coinflip.streakMinBet",0);
    long refund=ChanceMath.coinflipRefundAmount(bet,(int)streak,threshold,false,minBet);
    if(refund>0){List<String> lines=new ArrayList<>();
      lines.add("&dLoss streak: &f"+streak+"&7/&f"+threshold);
      lines.addAll(coinsLines("A loss refunds",fmt(refund)));
      return lines.toArray(new String[0]);}
    return new String[]{"&7Loss streak: &f"+streak+"&7/&f"+threshold,
      "&7Refund after &f"+Math.max(0,threshold-streak)
        +" &7more losses"};}
  double mult(Game gm){return switch(gm.id()){
    case "coinflip"->ChanceMath.COINFLIP_MULTIPLIER;
    case "dice"->ChanceMath.DICE_MULTIPLIER;
    case "roulette"->ChanceMath.ROULETTE_MULTIPLIER;
    case "slots"->ChanceMath.SLOT_TRIPLE_MULTIPLIERS[3];
    default->0;};}
  static void rollDaily(Data d){
    long today=LocalDate.now().toEpochDay();
    if(d.getLong("chance.daily.date",-1)!=today){
      d.setLong("chance.daily.date",today);
      d.setLong("chance.daily.netLoss",0); d.setLong("chance.daily.wagered",0);
      for(String k:new String[]{"chance.today.crateOpens",
        "chance.today.crateKeyValue","chance.today.crateReturned",
        "chance.today.gambleWagered","chance.today.gambleReturned"})
        d.setLong(k,0);}}
  void play(ServerPlayer p,Game gm,long bet){
    if(!Perm.require(p,Perm.CHANCE_USE)||!Perm.require(p,Perm.CHANCE_GAMBLE))return;
    if(!Cfg.feat("gamble")||!Cfg.bool("gamble.enabled",true)){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(blockedMsg(p,gambleBlocked(p))||!moneyClickOk(p))return;
    if(!Cfg.bool("gamble.games."+gm.id()+".enabled",true)){
      Lotus.msg(p,"&c✖ "+Txt.strip(gm.name())+" is disabled by an admin.");return;}
    if(ANIMATING.contains(p.getUUID())){
      Lotus.msg(p,"&eAlready playing — wait for the roll.");return;}
    Data d=data(p); rollDaily(d);
    long now=System.currentTimeMillis();
    String cdKey=p.getUUID()+":"+gm.id();
    long left=ChanceMath.cooldownLeftMs(LAST_PLAY.getOrDefault(cdKey,0L),now,gameCooldownMs(gm));
    if(left>0){Lotus.msg(p,"&c✖ Wait &f"+((left+999)/1000)+"s");return;}
    long wealth=ChanceMath.wealthBasis(d.coins(),d.getLong("chance.daily.netLoss",0),0);
    long maxBet=maxBet(p,gm);
    if(!ChanceMath.validBet(bet,gameMin(gm),maxBet,gm.step())){
      Lotus.msg(p,"&c✖ Bet must be &6"+fmt(gameMin(gm))+"–"+fmt(maxBet)+" Coins");gameGui(p,gm);return;}
    if(!ChanceMath.dailyLossAllows(d.getLong("chance.daily.netLoss",0),bet,
        dailyLimit("gamble.daily-loss-limit",50000,wealth,false))
        ||!ChanceMath.dailyWagerAllows(d.getLong("chance.daily.wagered",0),bet,
        dailyLimit("gamble.daily-wager-limit",250000,wealth,true))){
      Lotus.msg(p,"&c✖ Daily limit reached — come back tomorrow");return;}
    long maxPayout=gm.id().equals("jackpot")
      ?pool()+ChanceMath.jackpotContribution(bet)
      :ChanceMath.payoutFor(bet,mult(gm));
    if(d.coins()-bet+maxPayout>100_000_000_000_000L){
      Lotus.msg(p,"&c✖ Payout would pass the 100T balance cap");return;}
    if(!d.take(bet)){Lotus.msg(p,"&c✖ Need &6"+fmt(bet)+" Coins");return;}
    LAST_PLAY.put(cdKey,now);
    ThreadLocalRandom rnd=ThreadLocalRandom.current();
    boolean win=false; long payout=0; String detail="";
    switch(gm.id()){
      case "coinflip"->{boolean heads=ChanceMath.coinflipWins(rnd.nextDouble());
        String landed=heads?"heads":"tails"; win=landed.equals(choice(p,gm));
        detail="landed &f"+landed; if(win)payout=ChanceMath.payoutFor(bet,ChanceMath.COINFLIP_MULTIPLIER);
        long streak=d.getLong("chance.coinflip.lossStreak",0);
        long minBet=d.getLong("chance.coinflip.streakMinBet",0);
        if(!win){long refund=ChanceMath.coinflipRefundAmount(bet,(int)streak,(int)Cfg.lng("gamble.coinflip-streak-protection",8),false,minBet);
          if(refund>0){payout=refund;detail+=" &7(streak protection refund)";
            d.setLong("chance.coinflip.lossStreak",0);d.setLong("chance.coinflip.streakMinBet",0);}
          else{d.setLong("chance.coinflip.lossStreak",streak+1);
            d.setLong("chance.coinflip.streakMinBet",minBet==0?bet:Math.min(minBet,bet));}}
        else{d.setLong("chance.coinflip.lossStreak",0);d.setLong("chance.coinflip.streakMinBet",0);}}
      case "dice"->{int d1=1+rnd.nextInt(6),d2=1+rnd.nextInt(6);
        win=choice(p,gm).equals("seven")?ChanceMath.diceSevenWins(d1+d2)
          :ChanceMath.diceDoubleWins(d1,d2);
        detail="rolled &f"+d1+" + "+d2+" = "+(d1+d2);
        if(win)payout=ChanceMath.payoutFor(bet,ChanceMath.DICE_MULTIPLIER);}
      case "slots"->{int a=ChanceMath.slotSymbol(rnd.nextInt(ChanceMath.SLOT_STOPS));
        int b=ChanceMath.slotSymbol(rnd.nextInt(ChanceMath.SLOT_STOPS));
        int c=ChanceMath.slotSymbol(rnd.nextInt(ChanceMath.SLOT_STOPS));
        String[] sym={"&f●","&a◆","&b★","&d✦"};
        double m=ChanceMath.slotMultiplier(a,b,c); win=m>0;
        detail=sym[a]+" "+sym[b]+" "+sym[c]+(win?" &7x"+trim(m):"");
        if(win)payout=ChanceMath.payoutFor(bet,m);}
      case "roulette"->{int rolled=rnd.nextInt(ChanceMath.ROULETTE_NUMBERS);
        int picked=Integer.parseInt(choice(p,gm));
        win=ChanceMath.rouletteWins(rolled,picked);
        detail="rolled &f"+rolled+" &7(you picked "+picked+")";
        if(win)payout=ChanceMath.payoutFor(bet,ChanceMath.ROULETTE_MULTIPLIER);}
      case "jackpot"->{win=ChanceMath.jackpotWins(rnd.nextDouble());
        if(win){payout=pool()+ChanceMath.jackpotContribution(bet);
          global().setLong("chance.jackpot.pool",Cfg.lng("gamble.jackpot.seed",1000));
          detail="&6JACKPOT!";}
        else{global().setLong("chance.jackpot.pool",
            pool()+ChanceMath.jackpotContribution(bet));
          detail="pool now &6"+fmt(pool());}}
      default->{}}
    d.set("chance.anim.gamble",gm.id()+"|"+bet+"|"+payout+"|"
      +(win?"1":"0")+"|"+detail.replace("|","/"));
    animateGamble(p,gm,bet,payout,win,detail);}
  static String trim(double v){return v==Math.rint(v)?""+(long)v:""+v;}
  // ---- Coin Boost / duplicate protection / stats / animation ----
  static final int[] BOOST_VALUES={0,10,25,50,60,75};
  /** Shop Coin Boost perk percent (0 when off/absent), cap +75. */
  static int boostPercent(ServerPlayer p){
    Data d=data(p);
    if(d.getLong("shop.perk.coin_boost.on",1)==0)return 0;
    int tier=(int)d.getLong("shop.perk.coin_boost.tier",0);
    return tier>=0&&tier<BOOST_VALUES.length?BOOST_VALUES[tier]:0;}
  static long coinsFor(ServerPlayer p,Loot loot){
    return ChanceMath.boostedCoins(Cfg.scaleCoins(loot.coins()),boostPercent(p));}
  static boolean carries(ServerPlayer p,String mat){
    for(int i=0;i<p.getInventory().getContainerSize();i++){
      ItemStack st=p.getInventory().getItem(i);
      if(!st.isEmpty()&&It.idOf(st).endsWith(":"+mat))return true;}
    return false;}
  record Roll(Loot loot,int idx,long coins,long conversion,boolean duplicate,
      boolean pity,double value,long keyPrice,boolean paidKey){}
  /** Roll one crate: pity, Coin Boost, duplicate protection.
   *  Stats recorded here (Paper records at roll); payout is the
   *  caller's job so single opens can animate first. */
  Roll rollOne(ServerPlayer p,Tier t,boolean paidKey){
    Data d=data(p);
    long streak=d.getLong("chance.pity."+t.id(),0);
    boolean pity=ChanceMath.pityGuaranteed((int)streak,t.pityCap());
    double r=ThreadLocalRandom.current().nextDouble();
    int idx=pity?ChanceMath.rollRarePlusIndex(t.chances(),t.rarities(),r)
      :ChanceCrateMath.rollIndexNormalized(t.chances(),r);
    if(idx<0)idx=0;
    Loot loot=t.loot().get(idx);
    boolean rarePlus=ChanceMath.isRarePlus(loot.rarity());
    d.setLong("chance.pity."+t.id(),ChanceMath.nextStreak((int)streak,rarePlus));
    boolean duplicate=Cfg.bool("crates.duplicate-protection",true)
      &&loot.amount()>0&&loot.mat()!=null
      &&(d.getLong("chance.lastLoot."+t.id(),-1)==idx
        ||(rarityRank(loot.rarity())>=3&&carries(p,loot.mat())));
    d.setLong("chance.lastLoot."+t.id(),idx);
    long conversion=duplicate
      ?ChanceMath.duplicateConversionCoins(loot.itemValue(),loot.amount()):0;
    long coins=coinsFor(p,loot);
    double value=coins+(duplicate?conversion:loot.itemValue()*(double)loot.amount());
    Roll roll=new Roll(loot,idx,coins,conversion,duplicate,pity,value,
      t.keyPrice(p),paidKey);
    recordCrate(p,roll);
    return roll;}
  // Session stats: in-memory since join, cleared on quit (Paper).
  // [plays, crateNet, gambleNet, cratePaidWagered, cratePaidReturned,
  //  gambleWagered, gambleReturned]
  static final Map<UUID,long[]> SESSION=new HashMap<>();
  static long[] session(ServerPlayer p){
    return SESSION.computeIfAbsent(p.getUUID(),k->new long[7]);}
  static long sessionNet(ServerPlayer p){long[] s=session(p);return s[1]+s[2];}
  static long todayNet(ServerPlayer p){Data d=data(p);rollDaily(d);
    return d.getLong("chance.today.crateReturned",0)
      -d.getLong("chance.today.crateKeyValue",0)
      +d.getLong("chance.today.gambleReturned",0)
      -d.getLong("chance.today.gambleWagered",0);}
  static String signed(long v){return (v>=0?"&a+":"&c")+fmt(v);}
  static String rtpText(long returned,long wagered){
    return wagered>0?String.format(Locale.US,"%.1f",
      100*ChanceMath.realizedRtp(returned,wagered))+"%":"—";}
  void recordCrate(ServerPlayer p,Roll roll){
    Data d=data(p);rollDaily(d);long[] s=session(p);
    long value=Math.round(roll.value());
    s[0]++;s[1]+=value-roll.keyPrice();
    if(roll.paidKey()){s[3]+=roll.keyPrice();s[4]+=value;}
    d.addLong("chance.stats.crateOpens",1,0,Long.MAX_VALUE);
    if(roll.paidKey())d.addLong("chance.stats.crateWagered",roll.keyPrice(),0,Long.MAX_VALUE);
    d.addLong("chance.stats.crateReturned",value,0,Long.MAX_VALUE);
    d.addLong(roll.paidKey()?"chance.stats.cratePaidOpens"
      :"chance.stats.crateFreeOpens",1,0,Long.MAX_VALUE);
    d.addLong(roll.paidKey()?"chance.stats.cratePaidReturned"
      :"chance.stats.crateFreeReturned",value,0,Long.MAX_VALUE);
    // Today net charges every key at price (Paper opportunity cost).
    d.addLong("chance.today.crateOpens",1,0,Long.MAX_VALUE);
    d.addLong("chance.today.crateKeyValue",roll.keyPrice(),0,Long.MAX_VALUE);
    d.addLong("chance.today.crateReturned",value,0,Long.MAX_VALUE);
    realityCheck(p);}
  void recordGamble(ServerPlayer p,Game gm,long bet,long payout,boolean win){
    Data d=data(p);rollDaily(d);long[] s=session(p);long net=payout-bet;
    s[0]++;s[2]+=net;s[5]+=bet;s[6]+=payout;
    d.addLong("chance.stats."+gm.id()+".plays",1,0,Long.MAX_VALUE);
    if(win)d.addLong("chance.stats."+gm.id()+".wins",1,0,Long.MAX_VALUE);
    d.addLong("chance.stats."+gm.id()+".wagered",bet,0,Long.MAX_VALUE);
    d.addLong("chance.stats."+gm.id()+".returned",payout,0,Long.MAX_VALUE);
    d.addLong("chance.stats.gambleWagered",bet,0,Long.MAX_VALUE);
    d.addLong("chance.stats.gambleReturned",payout,0,Long.MAX_VALUE);
    d.addLong("chance.today.gambleWagered",bet,0,Long.MAX_VALUE);
    d.addLong("chance.today.gambleReturned",payout,0,Long.MAX_VALUE);
    d.addLong("chance.daily.wagered",bet,0,Long.MAX_VALUE);
    // Net loss = max(0, wagered - returned) today (Paper), so an
    // earlier profit offsets a later loss exactly.
    d.setLong("chance.daily.netLoss",Math.max(0,
      d.getLong("chance.today.gambleWagered",0)
      -d.getLong("chance.today.gambleReturned",0)));
    warnDailyLimits(p);
    realityCheck(p);}
  void warnDailyLimits(ServerPlayer p){
    Data d=data(p); rollDaily(d);
    double warnPct=Cfg.dbl("responsible-play.limit-warning-percent",80);
    long wealth=ChanceMath.wealthBasis(d.coins(),
      d.getLong("chance.daily.netLoss",0),0);
    warnLimit(p,"net-loss",d.getLong("chance.daily.netLoss",0),
      dailyLimit("gamble.daily-loss-limit",50000,wealth,false),warnPct);
    warnLimit(p,"wagered",d.getLong("chance.daily.wagered",0),
      dailyLimit("gamble.daily-wager-limit",250000,wealth,true),warnPct);}
  void warnLimit(ServerPlayer p,String kind,long used,long limit,double warnPct){
    if(!ChanceMath.limitWarningDue(used,limit,warnPct))return;
    Data d=data(p); String key="chance.daily.warned."+kind;
    long today=LocalDate.now().toEpochDay();
    if(d.getLong(key,-1)==today)return;
    d.setLong(key,today);
    Lotus.msg(p,Cfg.msg("limit-warning","kind",kind,
      "percent",pct(ChanceMath.limitPercent(used,limit)),
      "amount",fmt(used),"limit",fmt(limit)));}
  void realityCheck(ServerPlayer p){
    long every=Cfg.lng("responsible-play.reality-check-every-plays",50);
    long plays=session(p)[0];
    if(every>0&&plays>0&&plays%every==0)
      Lotus.msg(p,Cfg.msg("reality-check","plays",fmt(plays),
        "session-net",signedPlain(sessionNet(p)),
        "session-net-color",sessionNet(p)>0?"&a":sessionNet(p)<0?"&c":"&7",
        "today-net",signedPlain(todayNet(p)),
        "today-net-color",todayNet(p)>0?"&a":todayNet(p)<0?"&c":"&7"));}
  static String signedPlain(long v){return (v>0?"+":"")+fmt(v);}
  // ---- animation: outcome fixed at start, payout settles once ----
  static final Set<UUID> ANIMATING=new HashSet<>();
  static int animSteps(String kind){
    return (int)Math.max(1,Math.min(100,Cfg.lng(kind+".animation.steps",10)));}
  static int animPeriod(String kind){
    return (int)Math.max(1,Math.min(20,Cfg.lng(kind+".animation.period-ticks",4)));}
  /** Pay a pending animated crate exactly once. Returns summary or null. */
  String settleCrate(ServerPlayer p,boolean msg){
    Data d=data(p);String raw=d.get("chance.anim.crate","");
    if(raw.isEmpty())return null;
    d.set("chance.anim.crate","");
    String[] a=raw.split("\\|",-1);
    Tier t=tierById(a[0]);if(t==null)return null;
    // Snapshot fields (new) win over the live table index (legacy).
    Loot loot=a.length>7
      ?new Loot(a[7],0,0,a[5],Integer.parseInt(a[6]),0,"")
      :t.loot().get(Math.min(Integer.parseInt(a[1]),
          Math.max(0,t.loot().size()-1)));
    long coins=Long.parseLong(a[2]),conversion=Long.parseLong(a[3]);
    boolean duplicate=a[4].equals("1");
    long applied=Lotus.coins(p,coins+conversion,"crate loot");
    int pend=duplicate?0:giveOrPending(p,loot.mat(),loot.amount());
    String summary="&6+"+fmt(applied)+" Coins"
      +(duplicate?" &7("+Cfg.msg("crate-duplicate","coins",fmt(conversion))+"&7)"
        :" &7+ &f"+fmt(loot.amount())+" "+pretty(loot.mat()))
      +(pend>0?" &e⚠ "+pend+" pending · /lotus crate collect":"");
    if(msg)Lotus.msg(p,"&d✦ "+Txt.strip(t.name())+" &7· "
      +rarityColor(loot.rarity())+loot.rarity()+" &7· "+summary
      +" &7· bal &6"+fmt(d.coins()));
    return summary;}
  void animateCrate(ServerPlayer p,Tier t,Roll roll){
    ANIMATING.add(p.getUUID());
    Gui g=new Gui(6,pageTitle(p,"crate-anim",t)).key("crate-spin")
      .label("Opening").frame(t.icon(),
        tierColor(t.id())+"&l"+Txt.strip(t.name()),
        Cfg.get("gui.crate.rolling-line","&7Rolling..."),
        "&7Esc/close still pays out.")
      .back("Crates",()->crateHub(p));
    g.set(53,crateCloseItem());
    g.onClose(()->{ANIMATING.remove(p.getUUID());settleCrate(p,true);});
    lootRow(p,g,t);
    g.set(31,It.make(t.icon(),1,
        tierColor(t.id())+"&l"+Txt.strip(t.name()),
      Cfg.get("gui.crate.rolling-line","&7Rolling...")));
    g.open(p);
    int steps=animSteps("crate"),period=animPeriod("crate");
    List<Loot> pool=new ArrayList<>();
    for(Loot loot:t.loot())
      if(!roll.pity()||ChanceMath.isRarePlus(loot.rarity()))pool.add(loot);
    double[] w=pool.stream().mapToDouble(Loot::chance).toArray();
    for(int step=1;step<=steps;step++){
      final int s=step;
      Lotus.later((long)s*period,()->{
        if(!ANIMATING.contains(p.getUUID()))return;
        if(s<steps){
          int i=ChanceMath.weightedSpinIndex(w,
            ThreadLocalRandom.current().nextDouble());
          Loot spin=pool.get(Math.max(0,i));
          g.update(31,It.make(spin.mat(),1,
            rarityColor(spin.rarity())+"&l"
              +ChanceCrateMath.scaledRewardName(spin.name(),
                spin.coins(),coinsFor(p,spin)),
            Cfg.get("gui.crate.rolling-line","&7Rolling...")
              +" &f"+s+"&7/&f"+steps));
          Gui.sound(p,"crate-spin");
        }else crateResult(p,t,roll);
      });}}
  void crateResult(ServerPlayer p,Tier t,Roll roll){
    ANIMATING.remove(p.getUUID());
    settleCrate(p,false);
    Data d=data(p);
    long value=Math.round(roll.value()),net=value-roll.keyPrice();
    boolean won=value>roll.keyPrice();
    double pct=ChanceCrateMath.chancePercent(roll.loot().chance(),
      ChanceCrateMath.chanceSum(t.chances()));
    long streak=d.getLong("chance.pity."+t.id(),0);
    List<String> head=new ArrayList<>();
    head.add(pipsLine(t));
    head.add("&7Keys: &d"+fmt(totalKeys(p,t)));
    head.addAll(List.of(pityLines(t,streak)));
    head.addAll(coinsLines("Median prize",
      fmtD(ChanceMath.medianValue(t.chances(),t.values(p)))));
    if(Cfg.bool("crates.duplicate-protection",true)){
      head.add("&7Duplicate item becomes Coins");
      head.add("&7at its listed item value.");}
    else head.add("&7Duplicate protection: &foff");
    head.add(boostPercent(p)>0
      ?"&7Coin Boost: &a+"+boostPercent(p)+"% &7on Coins"
      :"&7Coin Boost: &foff");
    head.add(""); head.add(tierFooter(t));
    Gui g=new Gui(6,pageTitle(p,"crate-result",t)).key("crate-result")
      .label("Result").reopen(()->tierGui(p,t))
      .frame(t.icon(),tierColor(t.id())+"&l"+Txt.strip(t.name()),
        wrapAll(head).toArray(new String[0]))
      .back(Txt.strip(t.name()),()->tierGui(p,t));
    lootRow(p,g,t);
    String[] pairs=cratePairs(p,t);
    List<String> lore=new ArrayList<>(plainAll(Cfg.textList(
      won?"gui.crate.won-lore":"gui.crate.plain-lore",
      won?List.of("&a✔ YOU WON","&7Chance: &f{chance}% &7({one-in})",
          "&7Value: &6{value} Coins",
          "&7Key price: &6{key-price} Coins",
          "&7Net: &a{net} Coins")
        :List.of("&7Result","&7Chance: &f{chance}% &7({one-in})",
          "&7Value: &6{value} Coins",
          "&7Key price: &6{key-price} Coins",
          "&7Net: &c{net} Coins"),
      "chance",pct(pct),"one-in",ChanceCrateMath.formatOneInX(pct/100.0),
      "value",fmt(value),"key-price",fmt(roll.keyPrice()),
      "net",signedPlain(net),"coins",fmt(roll.coins()),
      "rarity",roll.loot().rarity(),"amount",""+roll.loot().amount(),
      "reward",ChanceCrateMath.scaledRewardName(roll.loot().name(),
        roll.loot().coins(),roll.coins()))));
    if(lore.stream().noneMatch(l->l.contains("%")))
      lore.add(chanceLine("Chance",pct(pct),
        ChanceCrateMath.formatOneInX(pct/100.0)));
    if(roll.pity())lore.add("&d✔ Pity was used.");
    if(roll.duplicate())lore.addAll(coinsLines("Duplicate became",
      "+"+fmt(roll.conversion())));
    lore.add("");
    lore.add(footer(rarityColor(roll.loot().rarity()),
      roll.loot().rarity()+" · CRATE LOOT"));
    g.set(31,It.make(roll.loot().mat(),1,
      rarityColor(roll.loot().rarity())+"&l"
        +ChanceCrateMath.scaledRewardName(roll.loot().name(),
          roll.loot().coins(),roll.coins()),
      wrapAll(lore).toArray(new String[0])));
    long k=totalKeys(p,t);
    List<String> again=new ArrayList<>();
    if(k>0){
      again.add("&7Cost: &d1 "+Txt.strip(keyName(t)));
      again.add("&7Keys left after: &d"+(k-1));
      again.add("&eShift-click: open &f"+Math.min(10,k)
        +" &eat once");
      again.add("&e▶ Click to open");}
    else{
      again.add("&c✖ No Crate Keys");
      again.add("&7Earn from skill levels");
      again.add("&7and boss rewards");
      again.add("&7Buy a key below,");
      again.add("&7exchange, or earn more.");}
    again.add(""); again.add(tierFooter(t));
    g.set(40,It.make(k>0?Cfg.mat("gui.crate.open-material","emerald")
        :Cfg.mat("gui.crate.open-disabled-material","red_stained_glass_pane"),1,
      k>0?Cfg.fill(Cfg.get("gui.crate.open-again-name","&a&lOpen Again"),pairs)
        :Cfg.fill(Cfg.get("gui.crate.no-keys-name","&c&lNo Crate Keys"),pairs),
      wrapAll(again).toArray(new String[0])));
    g.set(53,crateCloseItem());
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){tierGui(pl,t);return;}
      if(slot==40)open(pl,t,shift?10:1);});
    g.open(p);
    Gui.sound(p,won?"crate-win":"crate-plain");
    // Paper crate.auto-reopen: back to the tier page by itself.
    if(Cfg.bool("crate.auto-reopen",false)&&totalKeys(p,t)>0){
      long delay=Math.max(20,Math.min(1200,
        Cfg.lng("crate.auto-reopen-delay-ticks",60)));
      Lotus.later(delay,()->{if(!ANIMATING.contains(p.getUUID())
          &&!crateBlocked(p))tierGui(p,t);});}}
  static Tier tierById(String id){
    for(Tier t:TIERS)if(t.id().equals(id))return t;return null;}
  /** Pay a pending animated gamble exactly once. Returns net or null. */
  Long settleGamble(ServerPlayer p,boolean msg){
    Data d=data(p);String raw=d.get("chance.anim.gamble","");
    if(raw.isEmpty())return null;
    d.set("chance.anim.gamble","");
    String[] a=raw.split("\\|",-1);
    Game gm=gameById(a[0]);if(gm==null)return null;
    long bet=Long.parseLong(a[1]),payout=Long.parseLong(a[2]);
    boolean win=a[3].equals("1");String detail=a.length>4?a[4]:"";
    if(payout>0)d.give(payout);
    recordGamble(p,gm,bet,payout,payout>bet);
    long net=payout-bet;
    if(msg)Lotus.msg(p,(payout>bet?"&a✔ WIN ":payout>0?"&e↩ REFUNDED ":"&c✖ Lose ")
      +"&7"+Txt.strip(gm.name())+" "+detail+" &7· bet &6"+fmt(bet)
      +" &7· "+signed(net)+" Coins &7(bal "+fmt(d.coins())+")");
    return net;}
  static Game gameById(String id){
    for(Game gm:GAMES)if(gm.id().equals(id))return gm;return null;}
  void animateGamble(ServerPlayer p,Game gm,long bet,long payout,
      boolean win,String detail){
    ANIMATING.add(p.getUUID());
    Gui g=new Gui(6,gambleTitle(p,gm)).key("gamble-spin").label("Playing")
      .frame(gm.icon(),gameColor(gm)+"&l"+Txt.strip(gm.name()),
        "&7Bet: &6"+fmt(bet)+" Coins",
        "&7Esc/close still settles.")
      .back("Gamble",()->gambleHub(p));
    g.onClose(()->{ANIMATING.remove(p.getUUID());settleGamble(p,true);});
    g.set(22,It.make(gm.icon(),1,gameColor(gm)+"&l"
        +Txt.strip(gm.name()),"&7Rolling..."));
    g.open(p);
    int steps=animSteps("gamble"),period=animPeriod("gamble");
    String[] slotMats={"apple","golden_carrot","bell","allium"};
    String[] slotNames={"&c&lCherry","&e&lLemon","&6&lBell","&d&lLotus"};
    for(int step=1;step<=steps;step++){
      final int s=step;
      Lotus.later((long)s*period,()->{
        if(!ANIMATING.contains(p.getUUID()))return;
        if(s>=steps){gambleResult(p,gm,bet,payout,win,detail);return;}
        ThreadLocalRandom rnd=ThreadLocalRandom.current();
        switch(gm.id()){
          case "slots"->{
            int[] reels={11,13,15};
            for(int slot:reels){
              int sym=ChanceMath.slotSymbol(rnd.nextInt(ChanceMath.SLOT_STOPS));
              g.update(slot,It.make(slotMats[sym],1,slotNames[sym],
                "&7Rolling..."));}}
          case "dice"->{
            g.update(11,It.make("bone",1,"&f&l"+(1+rnd.nextInt(6)),"&7Rolling..."));
            g.update(15,It.make("bone",1,"&f&l"+(1+rnd.nextInt(6)),"&7Rolling..."));}
          case "coinflip"->g.update(22,rnd.nextBoolean()
            ?It.make("sunflower",1,"&e&lHeads","&7Flipping...")
            :It.make("iron_nugget",1,"&f&lTails","&7Flipping..."));
          case "roulette"->{int n=rnd.nextInt(37);
            g.update(22,It.make("redstone",1,"&c&l"+n,"&7Spinning..."));}
          default->g.update(22,It.make("beacon",1,
            "&6&lPool &6"+fmt(pool())+" Coins","&7Rolling..."));}
        Gui.sound(p,"click");
      });}}
  void gambleResult(ServerPlayer p,Game gm,long bet,long payout,
      boolean win,String detail){
    ANIMATING.remove(p.getUUID());
    settleGamble(p,false);
    Data d=data(p);long net=payout-bet;
    boolean won=payout>bet;
    boolean refunded=!won&&payout>0;
    List<String> head=new ArrayList<>();
    head.addAll(coinsLines("Balance",fmt(d.coins())));
    head.add(""); head.add(gameFooter(gm));
    Gui g=new Gui(6,gambleTitle(p,gm)).key("gamble-result").label("Result")
      .reopen(()->gameGui(p,gm))
      .frame(gm.icon(),gameColor(gm)+"&l"+Txt.strip(gm.name()),
        wrapAll(head).toArray(new String[0]))
      .back("Gamble",()->gambleHub(p));
    List<String> centre=new ArrayList<>();
    centre.add("&7"+Txt.strip(gm.name())+" "+detail);
    centre.addAll(coinsLines("Bet",fmt(bet)));
    centre.addAll(coinsLines("Payout",fmt(payout)));
    centre.addAll(coinsLines("Net",signedPlain(net),"&f"));
    centre.add(oddsLine(gm));
    centre.addAll(coinsLines("Session net",
      signedPlain(sessionNet(p)),"&f"));
    centre.addAll(coinsLines("Today net",
      signedPlain(todayNet(p)),"&f"));
    centre.add(""); centre.add(gameFooter(gm));
    g.set(22,It.make(won?"emerald_block":refunded?"gold_block"
        :"red_stained_glass_pane",1,
      won?"&a&lYOU WON":refunded?"&6&lREFUNDED":"&c&lYOU LOST",
      wrapAll(centre).toArray(new String[0])));
    g.set(40,It.make("lime_dye",1,"&a&lPlay Again","",
      "&e▶ Click to play again"));
    // Back 45 = Gamble Hub (no second hub button).
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){gambleHub(pl);return;}
      if(slot==40)gameGui(pl,gm);});
    g.open(p);
    // Profit only celebrates; refund/pool-not-profit is neutral.
    Gui.sound(p,won?"gamble-win":refunded?"click":"gamble-lose");}
  public void onQuit(ServerPlayer p){
    settleCrate(p,false);settleGamble(p,false);
    ANIMATING.remove(p.getUUID());SESSION.remove(p.getUUID());}
  // ---- admin (Paper /lotus chance admin ...) ----
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      chanceAdminNode(){
    var node=Commands.literal("admin").requires(Cmd.perm(Perm.CHANCE_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&d&l✦ Chance admin",
        "&e/lotus chance admin key give &7<player> [amount] [tier]",
        "&e/lotus chance admin gamble &7<game> <on|off>",
        "&e/lotus chance admin jackpot set &7<amount>",
        "&e/lotus chance admin crate reset &7<player>",
        "&e/lotus chance admin reset &7<player> [crate|gamble|all]",
        "&e/lotus chance admin reload"));
    node.then(Commands.literal("key").then(Commands.literal("give")
      .then(Cmd.player()
        .executes(c->adminKey(c.getSource(),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),1,"common"))
        .then(Commands.argument("amount",Cmd.longArg(1,64))
          .executes(c->adminKey(c.getSource(),
            com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
            com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"amount"),"common"))
          .then(Cmd.word("tier","common","rare","epic","legendary","mythic","divine")
            .executes(c->adminKey(c.getSource(),
              com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
              com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"amount"),
              com.mojang.brigadier.arguments.StringArgumentType.getString(c,"tier"))))))));
    node.then(Commands.literal("gamble")
      .then(Cmd.word("game","coinflip","dice","slots","roulette","jackpot")
        .then(Cmd.word("state","on","off").executes(c->{
          if(!Perm.require(c.getSource(),Perm.CHANCE_ADMIN+".gamble"))return 0;
          String game=com.mojang.brigadier.arguments.StringArgumentType
            .getString(c,"game").toLowerCase(Locale.ROOT);
          boolean on=com.mojang.brigadier.arguments.StringArgumentType
            .getString(c,"state").equalsIgnoreCase("on");
          if(gameById(game)==null){c.getSource().sendSystemMessage(
            Txt.c("&c✖ Unknown game &f"+game));return 0;}
          Cfg.set("gamble.games."+game+".enabled",Boolean.toString(on));
          c.getSource().sendSystemMessage(Txt.c("&a✔ &f"+game
            +" &7is now "+(on?"&aON":"&cOFF")));
          return 1;}))));
    node.then(Commands.literal("jackpot").then(Commands.literal("set")
      .then(Commands.argument("amount",Cmd.longArg(0)).executes(c->{
        if(!Perm.require(c.getSource(),Perm.CHANCE_ADMIN+".jackpot"))return 0;
        long amount=com.mojang.brigadier.arguments.LongArgumentType
          .getLong(c,"amount");
        global().setLong("chance.jackpot.pool",amount);
        c.getSource().sendSystemMessage(Txt.c("&a✔ Jackpot pool set to &6"
          +fmt(amount)+" Coins"));
        return 1;}))));
    node.then(Commands.literal("crate").then(Commands.literal("reset")
      .then(Cmd.player().executes(c->adminReset(c.getSource(),
        com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
        "crate")))));
    node.then(Commands.literal("reset").then(Cmd.player()
      .executes(c->adminReset(c.getSource(),
        com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
        "all"))
      .then(Cmd.word("what","crate","gamble","all")
        .executes(c->adminReset(c.getSource(),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"what")
            .toLowerCase(Locale.ROOT))))));
    node.then(Commands.literal("reload").executes(c->{
      if(!Perm.require(c.getSource(),Perm.CHANCE_ADMIN+".reload"))return 0;
      Cfg.reload();
      c.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
      return 1;}));
    return node;}
  int adminKey(CommandSourceStack src,String name,long amount,String tierId){
    if(!Perm.require(src,Perm.CHANCE_ADMIN+".key"))return 0;
    Tier t=tierById(tierId.toLowerCase(Locale.ROOT));
    if(t==null){src.sendSystemMessage(Txt.c("&c✖ Unknown tier &f"+tierId));return 0;}
    ServerPlayer target=Cmd.requirePlayer(src,name);if(target==null)return 0;
    addKeys(target,t,amount);
    src.sendSystemMessage(Txt.c("&a✔ Gave &d"+amount+"x "+Txt.strip(t.name())
      +" Key &7to &f"+name));
    Lotus.msg(target,"&d✦ You received &d"+amount+"x "+Txt.strip(t.name())+" Key");
    return 1;}
  int adminReset(CommandSourceStack src,String name,String what){
    if(!Perm.require(src,Perm.CHANCE_ADMIN+".reset"))return 0;
    ServerPlayer target=Cmd.requirePlayer(src,name);if(target==null)return 0;
    Data d=data(target);
    if(what.equals("all")||what.equals("crate")){
      settleCrate(target,false);
      for(Tier t:TIERS){d.setLong("chance.pity."+t.id(),0);
        d.setLong("chance.lastLoot."+t.id(),-1);}
      for(String k:new ArrayList<>(d.keys()))
        if(k.startsWith("chance.pending."))d.setLong(k,0);
      for(String k:new String[]{"chance.stats.crateOpens",
          "chance.stats.crateWagered","chance.stats.crateReturned",
          "chance.stats.cratePaidOpens","chance.stats.crateFreeOpens",
          "chance.stats.cratePaidReturned","chance.stats.crateFreeReturned",
          "chance.today.crateOpens","chance.today.crateKeyValue",
          "chance.today.crateReturned"})d.setLong(k,0);}
    if(what.equals("all")||what.equals("gamble")){
      settleGamble(target,false);
      for(Game gm:GAMES)for(String f:new String[]{"plays","wins","wagered","returned"})
        d.setLong("chance.stats."+gm.id()+"."+f,0);
      for(String k:new String[]{"chance.stats.gambleWagered",
          "chance.stats.gambleReturned","chance.today.gambleWagered",
          "chance.today.gambleReturned","chance.daily.wagered",
          "chance.daily.netLoss","chance.coinflip.lossStreak",
          "chance.coinflip.streakMinBet"})d.setLong(k,0);}
    SESSION.remove(target.getUUID());
    src.sendSystemMessage(Txt.c("&a✔ Reset &f"+what+" &7for &f"+name));
    return 1;}

}
