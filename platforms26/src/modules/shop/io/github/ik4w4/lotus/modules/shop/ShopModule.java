package io.github.ik4w4.lotus.modules.shop;
import com.mojang.brigadier.CommandDispatcher;
import io.github.ik4w4.lotus.platform.*;
import io.github.ik4w4.lotus.shop.*;
import net.minecraft.commands.*;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemLore;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
/** LotusShop common port (Fabric/NeoForge 26.3). Prices/perks/backpack
 *  are the Paper config defaults; pricing math reuses neutral ShopMath /
 *  SellPricing / PerkMath. Sell cap: floor(buy*0.80/1.35) coins/unit for
 *  shop-stocked items, applied after Coin Boost, so sell*1.35 < buy*0.80
 *  holds even at max discount+boost. Shop-bought stacks are tagged and
 *  never sell. */
public final class ShopModule implements Lotus.Module {
  public String id(){return "lotusshop";}
  // ---------- catalog (Paper config.yml shop.categories) ----------
  record Item(String mat,long price,boolean multi,String rarity,String desc,long xp,String name){}
  record Cat(String id,String name,String icon,List<Item> items){}
  static Item it(String m,long p,boolean multi,String r,String d){return new Item(m,p,multi,r,d,0,"");}
  static Item xpBottle(long p,String r,long xp,String name){return new Item("experience_bottle",p,true,r,"Right-click to gain experience.",xp,name);}
  static final List<Cat> CATS=List.of(
    new Cat("food","&6&lFood","cooked_beef",List.of(
      it("cooked_beef",19,true,"COMMON","A filling meal."),it("bread",7,true,"COMMON","Simple, filling food."),
      it("golden_carrot",47,true,"RARE","Fills hunger the longest."),it("golden_apple",680,true,"EPIC","Heals and adds bonus hearts."))),
    new Cat("blocks","&a&lBlocks","oak_log",List.of(
      it("oak_log",7,true,"COMMON","Wood for building."),it("cobblestone",2,true,"COMMON","Cheap building stone."),
      it("glass",5,true,"COMMON","Clear building block."),it("obsidian",36,true,"RARE","Resists explosions."),
      it("torch",3,true,"COMMON","Lights up dark areas."),it("purple_bed",300,false,"RARE","Sleep and set your spawn."))),
    new Cat("materials","&b&lMaterials","diamond",List.of(
      it("coal",8,true,"COMMON","Fuel for furnaces and torches."),it("iron_ingot",40,true,"COMMON","For tools, armor and more."),
      it("gold_ingot",94,true,"RARE","Shiny metal for golden gear."),it("diamond",560,true,"EPIC","For the strongest gear."),
      it("emerald",380,true,"EPIC","Trade with villagers."),it("redstone",13,true,"COMMON","Powers redstone machines."),
      it("ender_pearl",68,true,"RARE","Throw to teleport."),it("blaze_rod",90,true,"RARE","For brewing and End eyes."),
      it("experience_bottle",56,true,"RARE","Throws for a little experience."),
      xpBottle(750,"EPIC",500,"&5&lGrand XP Bottle"),
      xpBottle(3000,"LEGENDARY",2500,"&6&lTitanic XP Bottle"),
      xpBottle(6000,"MYTHIC",6000,"&d&lColossal XP Bottle"))),
    new Cat("tools","&e&lTools","iron_pickaxe",List.of(
      it("arrow",4,true,"COMMON","Ammunition for bows."),it("bow",900,false,"RARE","Shoot arrows from far away."),
      it("shield",680,false,"RARE","Block attacks while held."),it("fishing_rod",500,false,"RARE","Catch fish and treasure."),
      it("water_bucket",450,false,"RARE","Carry and place water."),it("lava_bucket",450,false,"RARE","Carry lava. Also furnace fuel."),
      it("name_tag",1100,false,"EPIC","Give any mob a name."),it("saddle",1500,false,"EPIC","Ride horses and pigs."),
      it("anvil",1200,false,"EPIC","Repair and rename gear."),it("enchanting_table",3800,false,"EPIC","Enchant your gear."),
      it("ender_chest",2200,false,"EPIC","Your items, anywhere."))),
    new Cat("rare","&d&lRare","netherite_ingot",List.of(
      it("shulker_shell",1500,true,"EPIC","Half of a shulker box."),it("beacon",6000,false,"LEGENDARY","Gives effects to nearby players."),
      it("netherite_ingot",11250,true,"LEGENDARY","Upgrades diamond gear."),it("totem_of_undying",11250,false,"LEGENDARY","Saves you from death once."),
      it("enchanted_golden_apple",28120,false,"MYTHIC","The strongest healing apple."),it("elytra",56250,false,"MYTHIC","Glide through the sky."))));
  static final Map<String,Long> BUY=new HashMap<>();
  static{for(Cat c:CATS)for(Item i:c.items())BUY.merge(i.mat().toUpperCase(Locale.ROOT),i.price(),Math::min);}
  /** Base price: config shop.prices.<material> override, else Paper default. */
  static long price(Item i){
    // Custom XP bottles key by XP so the vanilla bottle price
    // cannot flatten Grand/Titanic/Colossal (shipped defaults).
    String key=i.xp()>0?"shop.prices.xp_bottle_"+i.xp()
      :"shop.prices."+i.mat();
    return Math.max(1,Cfg.lng(key,i.price()));}
  static boolean worldBlocked(ServerPlayer p,String feature){
    boolean blocked=Cfg.worldBlocked(
      p.level().dimension().identifier().toString(),
      "world-blacklists."+feature);
    if(blocked){Lotus.msg(p,Cfg.msg("world-blocked"));Gui.sound(p,"error");}
    return blocked;}
  static long perkPrice(Perk k){return Math.max(1,Cfg.lng("perks."+k.id()+".price",k.t1()));}
  /** Paper sell.prices overrides (whole coins); else SellPricing table. */
  static final Map<String,Long> SELL_OVERRIDE=Map.ofEntries(
    Map.entry("ROTTEN_FLESH",2L),Map.entry("BONE",3L),Map.entry("STRING",3L),Map.entry("GUNPOWDER",8L),
    Map.entry("SPIDER_EYE",6L),Map.entry("SLIME_BALL",12L),Map.entry("MAGMA_CREAM",15L),Map.entry("GHAST_TEAR",40L),
    Map.entry("PRISMARINE_SHARD",10L),Map.entry("PRISMARINE_CRYSTALS",12L),Map.entry("BLAZE_POWDER",20L),
    Map.entry("NETHER_WART",4L),Map.entry("WHEAT",3L),Map.entry("CARROT",3L),Map.entry("POTATO",3L),
    Map.entry("SUGAR_CANE",3L),Map.entry("OAK_LOG",3L),Map.entry("COBBLESTONE",1L),Map.entry("GLASS",2L),
    Map.entry("TORCH",1L),Map.entry("BREAD",3L),Map.entry("COOKED_BEEF",9L),Map.entry("GOLDEN_CARROT",23L),
    Map.entry("GOLDEN_APPLE",340L),Map.entry("COAL",4L),Map.entry("IRON_INGOT",23L),Map.entry("GOLD_INGOT",47L),
    Map.entry("DIAMOND",280L),Map.entry("EMERALD",190L),Map.entry("REDSTONE",6L),Map.entry("OBSIDIAN",18L),
    Map.entry("ENDER_PEARL",34L),Map.entry("BLAZE_ROD",45L),Map.entry("SHULKER_SHELL",750L),
    Map.entry("NETHERITE_INGOT",5625L));
  /** Paper mob-money prices; cap 7000 coins / 20 min window. */
  static final Map<String,Long> MOB_PAY=Map.ofEntries(
    Map.entry("zombie",23L),Map.entry("husk",23L),Map.entry("drowned",27L),Map.entry("zombie_villager",27L),
    Map.entry("skeleton",23L),Map.entry("stray",27L),Map.entry("spider",23L),Map.entry("cave_spider",30L),
    Map.entry("creeper",45L),Map.entry("slime",15L),Map.entry("magma_cube",23L),Map.entry("silverfish",15L),
    Map.entry("endermite",22L),Map.entry("phantom",38L),Map.entry("witch",60L),Map.entry("pillager",45L),
    Map.entry("vindicator",68L),Map.entry("evoker",180L),Map.entry("vex",38L),Map.entry("ravager",375L),
    Map.entry("guardian",68L),Map.entry("elder_guardian",600L),Map.entry("shulker",90L),Map.entry("enderman",57L),
    Map.entry("blaze",57L),Map.entry("ghast",90L),Map.entry("wither_skeleton",90L),Map.entry("hoglin",45L),
    Map.entry("zoglin",53L),Map.entry("piglin_brute",120L),Map.entry("warden",3000L),Map.entry("wither",4500L),
    Map.entry("ender_dragon",6000L));
  // ---------- perks (Paper config: 24, tier prices = t1 x 1/3/8/16/32) ----------
  record Perk(String id,String cat,String name,String icon,long t1,double[] vals,String desc,
              Holder<MobEffect> effect,boolean ampByTier){}
  static Perk pk(String id,String cat,String name,String icon,long t1,String desc,double... v){
    return new Perk(id,cat,name,icon,t1,v,desc,null,false);}
  static Perk pe(String id,String cat,String name,String icon,long t1,String desc,
                 Holder<MobEffect> e,boolean amp,double... v){
    return new Perk(id,cat,name,icon,t1,v,desc,e,amp);}
  static final List<Perk> PERKS=List.of(
    pk("vampire","combat","&c&lVampire","redstone",5000,"Heal on every mob kill.",2,3,4,5,6),
    pk("armor","combat","&f&lArmor","iron_chestplate",8000,"Bonus hearts refill each minute.",1,2,3,4,5),
    pk("resistance","combat","&f&lResistance","shield",8000,"Less damage, except poison.",5,10,15,20,25),
    pk("second_wind","combat","&6&lSecond Wind","totem_of_undying",12000,"Cheat death, then it recharges.",25,50,75,85,95),
    pk("might","combat","&c&lMight","blaze_powder",9000,"Hit mobs harder.",2,4,6,8,10),
    pk("dodge","combat","&f&lDodge","ender_pearl",9000,"Sometimes a mob hit just misses.",1,2,3,4,5),
    pk("swift","movement","&b&lSwift","feather",4000,"Move faster, always on.",10,20,30,40,50),
    pe("leap","movement","&a&lLeap","rabbit_foot",3000,"Jump higher, always on.",MobEffects.JUMP_BOOST,true,1,2,3),
    pk("fall_guard","movement","&f&lFall Guard","slime_block",4000,"Softer landings. Total cap 75%.",15,30,45,60,75),
    pe("swim_soul","movement","&b&lSwim Soul","pufferfish",7000,"Dolphin's Grace and a swim push.",MobEffects.DOLPHINS_GRACE,false,10,20,30,40,50),
    pk("endurance","movement","&6&lEndurance","cooked_beef",4000,"Hunger drains slower.",10,20,30,40,50),
    pk("elytra_guard","movement","&d&lElytra Guard","elytra",6000,"Your elytra wears slower.",20,40,60,80,100),
    pe("night_eyes","survival","&b&lNight Eyes","ender_eye",3000,"See in the dark. Hostiles glow.",MobEffects.NIGHT_VISION,false,8,12,16,20,24),
    pk("regeneration","survival","&d&lRegeneration","golden_apple",9000,"Slowly heal, always on.",1,2,3,4,5),
    pe("water_breathing","survival","&b&lWater Breathing","tropical_fish",3000,"Breathe underwater, always on.",MobEffects.WATER_BREATHING,false,10,20,30,40,50),
    pe("fire_resistance","survival","&6&lFire Resistance","magma_cream",6000,"Fire and lava cannot hurt you.",MobEffects.FIRE_RESISTANCE,false,20,40,60,80,100),
    pk("keeper","survival","&d&lKeeper","enchanted_book",6000,"Death takes less from you.",50,75,100,100,100),
    pk("antidote","survival","&a&lAntidote","milk_bucket",5000,"Poison and wither bite less.",20,40,60,80,100),
    pe("haste","economy","&e&lHaste","golden_pickaxe",6000,"Mine faster, always on.",MobEffects.HASTE,true,1,2,3,4,5),
    pe("fortune_soul","economy","&6&lLoot Luck","golden_carrot",7000,"Luckier loot and fishing.",MobEffects.LUCK,true,1,2,3,4,5),
    pk("xp_boost","economy","&a&lXP Boost","experience_bottle",8000,"More experience from everything.",10,25,50,65,80),
    pk("coin_boost","economy","&6&lCoin Boost","gold_ingot",10000,"More Coins from Lotus income.",10,25,50,60,75),
    pk("shop_discount","economy","&b&lShop Discount","lodestone",5000,"Shop prices drop. Cap 20% total.",1,2,3,4,5),
    pk("durability_soul","economy","&f&lDurability Soul","anvil",8000,"Gear wears slower, not elytra.",10,20,30,40,50));
  static final String[] PERK_CATS={"combat","movement","survival","economy"};
  static final int[] INTERIOR=buildInterior();
  static int[] buildInterior(){List<Integer> l=new ArrayList<>();
    for(int r=1;r<=4;r++)for(int c=1;c<=7;c++)l.add(r*9+c);
    return l.stream().mapToInt(Integer::intValue).toArray();}
  static String fmt(long v){return String.format(Locale.US,"%,d",v);}
  static Data data(ServerPlayer p){return Data.of(p.getUUID());}
  static int tier(Data d,String id){return (int)Math.max(0,Math.min(5,d.getLong("shop.perk."+id+".tier",0)));}
  static boolean perkOn(Data d,String id){return tier(d,id)>0&&d.getLong("shop.perk."+id+".on",1)!=0;}
  static int maxTier(Perk k){return Math.min(5,k.vals().length);}
  static long[] perkPrices(Perk k){long[] law=PerkMath.lawPrices(perkPrice(k));
    return java.util.Arrays.copyOf(law,maxTier(k));}
  static double perkVal(Data d,String id){for(Perk k:PERKS)if(k.id().equals(id)){
    int t=Math.min(tier(d,id),maxTier(k));
    return perkOn(d,id)&&t>0?k.vals()[t-1]:0;}return 0;}
  /** Total shop discount: Level (cap 15) + Shop Discount perk, cap 20. */
  static double discount(ServerPlayer p){
    double lvl=Lotus.has("lotuscore")
      ?io.github.ik4w4.lotus.modules.core.CoreModule.discountOf(p):0;
    return Math.min(20.0,lvl+perkVal(data(p),"shop_discount"));}
  static String discText(ServerPlayer p){double d=discount(p);
    return d==Math.rint(d)?""+(long)d:String.format(Locale.ROOT,"%.2f",d)
      .replaceAll("0+$","").replaceAll("\\.$","");}
  static void legend(Gui g,String... lines){
    g.set(49,It.make("book",1,"&e&lLegend",lines));}
  static void backToMenu(ServerPlayer p){if(Lotus.has("lotuscore"))
    io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(p);else p.closeContainer();}
  static void give(ServerPlayer p,ItemStack st){
    if(st.isEmpty())return; ItemStack left=st.copy(); It.give(p,left);
    if(!left.isEmpty()){ItemEntity e=new ItemEntity(p.level(),p.getX(),p.getY()+0.5,p.getZ(),left);
      e.setDefaultPickUpDelay(); p.level().addFreshEntity(e);}}
  // ---------- commands ----------
  public void commands(CommandDispatcher<CommandSourceStack> d){
    d.register(Commands.literal("lotus")
      .then(Commands.literal("shop").executes(c->run(c,this::shopHub))
        .then(shopAdminNode()))
      .then(Commands.literal("sell").executes(c->run(c,this::sellGui))
        .then(Commands.literal("hand").executes(c->run(c,this::sellHand))))
      .then(Commands.literal("sellall").executes(c->run(c,this::sellAll)))
      .then(Commands.literal("worth").executes(c->run(c,this::worth)))
      .then(Commands.literal("perks").executes(c->run(c,this::perksHub)))
      .then(Commands.literal("backpack").executes(c->run(c,this::backpackGui)))
      .then(Commands.literal("xp").executes(c->run(c,this::useXpBottle))));
    if(!Cfg.shortAliases())return;
    d.register(Commands.literal("lotusshop").then(shopAdminNode()));
    d.register(Commands.literal("sell").executes(c->run(c,this::sellGui))
      .then(Commands.literal("hand").executes(c->run(c,this::sellHand))));
    d.register(Commands.literal("sellall").executes(c->run(c,this::sellAll)));
    d.register(Commands.literal("worth").executes(c->run(c,this::worth)));
    d.register(Commands.literal("shop").executes(c->run(c,this::shopHub)));
    d.register(Commands.literal("perks").executes(c->run(c,this::perksHub)));
    d.register(Commands.literal("backpack").executes(c->run(c,this::backpackGui)));
  }
  interface Act{void go(ServerPlayer p);}
  static int run(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c,Act a){
    ServerPlayer p=c.getSource().getPlayer(); if(p==null){c.getSource().sendSystemMessage(Txt.c("&cPlayer-only command."));return 0;} a.go(p); return 1;}
  // ---------- shop GUI ----------
  void shopHub(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("shop")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"shop"))return;
    Gui g=new Gui(6,Cfg.get("gui.titles.shop","&d&l✦ LOTUS SHOP ✦"))
      .key("shop").label("Shop")
      .reopen(()->shopHub(p)).frame("gold_ingot",
      Cfg.get("gui.titles.shop","&d&l✦ LOTUS SHOP ✦"),
      "&7Balance: &6"+fmt(data(p).coins())+" Coins",
      "&7Discount: &a"+discText(p)+"% &7off prices")
      .back("Menu",()->backToMenu(p));
    int[] catSlots=Gui.spaced(CATS.size());
    for(int i=0;i<CATS.size();i++){Cat cat=CATS.get(i);
      long cheap=cat.items().stream().mapToLong(ShopModule::price).min().orElse(0);
      g.set(catSlots[i],It.make(cat.icon(),1,cat.name(),
        "&7"+cat.items().size()+" items",
        "&7From &6"+fmt(cheap)+" Coins",
        "&e▶ Click to browse"));}
    g.set(38,It.make("hopper",1,"&a&lSell","&7Sell loot for Coins",
      "&7Sell All keeps your gear","&e▶ Click to open the Sell box"));
    long ownedPerks=PERKS.stream().filter(k->tier(data(p),k.id())>0).count();
    g.set(40,It.make("nether_star",1,"&d&lPerks","&7Owned: &f"+ownedPerks+"/"+PERKS.size()+" &7perks",
      "&7Permanent tiered upgrades","&e▶ Click to buy or toggle"));
    g.set(42,It.make("bundle",1,"&6&lBackpack",
      "&7"+bpCount(data(p))+"/"+bpSlots(data(p))+" slots used",
      "&e▶ Click to open storage"));
    legend(g,"&7Prices already include","&7your discount");
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){backToMenu(pl);return;}
      for(int i=0;i<CATS.size();i++)if(slot==catSlots[i]){category(pl,CATS.get(i));return;}
      switch(slot){case 38->sellGui(pl);case 40->perksHub(pl);case 42->backpackGui(pl);default->{}}});
    g.open(p);}
  void category(ServerPlayer p,Cat cat){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("shop")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"shop"))return;
    Gui g=new Gui(6,Cfg.fill(Cfg.get("gui.titles.category","{category}"),
      "category",Txt.strip(cat.name()))).key("shop-cat-"+cat.id())
      .label(Txt.strip(cat.name())).reopen(()->category(p,cat))
      .frame(cat.icon(),cat.name(),
      "&7"+cat.items().size()+" items",
      "&7Balance: &6"+fmt(data(p).coins())+" Coins"
        +(discText(p).equals("0")?"":" &f· &a"+discText(p)+"% &7off"))
      .back("Shop",()->shopHub(p));
    double disc=discount(p);
    int[] catSlots=centered(cat.items().size());
    for(int i=0;i<cat.items().size()&&i<catSlots.length;i++){Item item=cat.items().get(i);
      long unit=ShopMath.discountedPrice(Cfg.scaleShopPrice(price(item)),1,disc);
      long sellC=sellCents(item.mat().toUpperCase(Locale.ROOT));
      java.util.List<String> lore=new ArrayList<>(List.of(
        "&7"+item.desc(),
        "&7Price"+(item.multi()?" each":"")+": &6"+fmt(unit)+" Coins"
          +(disc>0?" &7(was "+fmt(Cfg.scaleShopPrice(price(item)))+")":""),
        item.xp()>0?"&7Experience: &a+"+fmt(item.xp())+" &f· &7never sells"
          :sellC>0?"&7Sells for about &6"+SellPricing.formatCents(sellC)+" Coins"
          :"&7Never sells"));
      if(item.multi()){lore.add("&e▶ Left-click: buy 1");
        lore.add("&e▶ Right-click: choose amount");}
      else lore.add("&e▶ Click to buy");
      lore.add("");lore.add(rarityFooter(item.rarity(),cat.name()));
      g.set(catSlots[i],It.make(item.mat(),1,
        item.name().isEmpty()?rarityColor(item.rarity())+"&l"+pretty(item.mat()):item.name(),
        lore.toArray(new String[0])));}
    legend(g,"&7Sell value is before","&7difficulty and Coin Boost");
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){shopHub(pl);return;}
      for(int i=0;i<cat.items().size()&&i<catSlots.length;i++)
        if(slot==catSlots[i]){Item it=cat.items().get(i);
          if(!it.multi()&&!right){buy(pl,cat,it,1);category(pl,cat);}
          else quantity(pl,cat,it);return;}});
    g.open(p);}
  void quantity(ServerPlayer p,Cat cat,Item item){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("shop")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"shop"))return;
    Gui g=new Gui(6,Cfg.fill(Cfg.get("gui.titles.quantity","&5&lBuy {item}"),
      "item",item.name().isEmpty()?pretty(item.mat()):Txt.strip(item.name())))
      .key("shop-buy-"+item.mat())
      .label(pretty(item.mat())).reopen(()->quantity(p,cat,item))
      .frame(item.mat(),item.name().isEmpty()?"&f&l"+pretty(item.mat()):item.name(),
      "&7"+item.desc(),
      "&7Price each: &6"+fmt(ShopMath.discountedPrice(Cfg.scaleShopPrice(price(item)),1,discount(p)))+" Coins",
      "",rarityFooter(item.rarity(),cat.name()))
      .back(Txt.strip(cat.name()),()->category(p,cat));
    int[] qtys=item.multi()?new int[]{1,8,16,32,64}:new int[]{1};
    int[] slots=qtys.length==1?new int[]{22}:new int[]{20,21,22,23,24}; double disc=discount(p);
    for(int i=0;i<qtys.length;i++){long total=ShopMath.discountedPrice(Cfg.scaleShopPrice(price(item)),qtys[i],disc);
      g.set(slots[i],It.make(item.mat(),qtys[i],rarityColor(item.rarity())+"&lBuy x"+qtys[i],
        "&7Total: &6"+fmt(total)+" Coins",
        "&e▶ Click to buy",
        data(p).coins()>=total?"&7Balance after: &6"+fmt(data(p).coins()-total)+" Coins"
          :"&c✖ Need "+fmt(total-data(p).coins())+" more Coins",
        "",rarityFooter(item.rarity(),cat.name())));}
    legend(g,"&7Balance after shows","&7exactly what is left");
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){category(pl,cat);return;}
      for(int i=0;i<qtys.length;i++)if(slot==slots[i])buy(pl,cat,item,qtys[i]);});
    g.open(p);}
  final java.util.Set<java.util.UUID> xpDrinkers=new java.util.HashSet<>();
  void useXpBottle(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    ItemStack hand=p.getMainHandItem();
    String v=It.tag(hand,"xp_bottle");
    long xp=0; try{xp=v==null?0:Long.parseLong(v);}catch(Exception ignored){}
    if(xp<=0){Lotus.msg(p,"&c✖ Hold a Lotus XP bottle, then &e/lotus xp");return;}
    if(!p.isCreative())hand.shrink(1);
    xpDrinkers.add(p.getUUID());
    try{p.giveExperiencePoints((int)Math.min(Integer.MAX_VALUE,xp));}
    finally{xpDrinkers.remove(p.getUUID());}
    Lotus.msg(p,"&a✔ +"+fmt(xp)+" XP &7· Level &b"+p.experienceLevel);}
  void buy(ServerPlayer p,Cat cat,Item item,int qty){
    if(worldBlocked(p,"shop"))return;
    Data d=data(p);
    int space=0; int maxStack=64;
    for(int i=0;i<36;i++){ItemStack s=p.getInventory().getItem(i);
      if(s.isEmpty())space+=maxStack;
      else if(matName(s).equals(item.mat().toUpperCase(Locale.ROOT))
        &&It.isTagged(s,"shop_bought","1")
        &&(item.xp()<=0||String.valueOf(item.xp()).equals(It.tag(s,"xp_bottle"))))
        space+=Math.max(0,s.getMaxStackSize()-s.getCount());}
    if(space<qty){Lotus.msg(p,"&c✖ Inventory full. Nothing charged.");return;}
    long total=ShopMath.discountedPrice(Cfg.scaleShopPrice(price(item)),qty,discount(p));
    if(!d.take(total)){Lotus.msg(p,"&c✖ Need &6"+fmt(total)+" Coins &7(bal "+fmt(d.coins())+")");return;}
    ItemStack st=item.xp()>0
      ?It.tag(It.tag(It.make(item.mat(),qty,item.name(),
          "&7Experience: &a+"+fmt(item.xp()),"&eRight-click to use",
          "",rarityFooter(item.rarity(),"XP Bottle")),
          "shop_bought","1"),"xp_bottle",String.valueOf(item.xp()))
      :It.tag(It.make(item.mat(),qty,null),"shop_bought","1");
    give(p,st);
    Lotus.msg(p,"&a✔ Bought &fx"+qty+" "+pretty(item.mat())+" &7for &6"+fmt(total)
      +" Coins &7(bal "+fmt(d.coins())+")");
    quantity(p,cat,item);}
  /** Centred interior slots for n cards (rows 2-3 spaced, then dense). */
  static int[] centered(int n){return Gui.grid(n);}
  static String rarityColor(String r){return PerkMath.rarityColor(r);}
  /** Lore-standard footer: bold rarity + category, rarity colour.
   *  Category may carry colour codes; label is plain uppercase. */
  static String rarityFooter(String r,String cat){
    String label=Txt.strip(cat==null?"":cat).toUpperCase(Locale.ROOT);
    return rarityColor(r)+"&l✦ "+r+(label.isEmpty()?"":" · "+label)+" ✦";}
  static String pretty(String mat){StringBuilder b=new StringBuilder();
    for(String w:mat.split("_")){if(b.length()>0)b.append(' ');
      b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));}return b.toString();}
  // ---------- sell ----------
  static String matName(ItemStack st){String id=It.idOf(st);
    int i=id.indexOf(':');return (i>=0?id.substring(i+1):id).toUpperCase(Locale.ROOT);}
  /** Base sell value cents/unit, -1 = never sells. */
  static long sellCents(String mat){
    // Paper sell.prices.<material> override (whole Coins); the
    // acquisition-cost cap in payout() still bounds the payout.
    long cfg=Cfg.lng("sell.prices."+mat.toLowerCase(Locale.ROOT),-1);
    if(cfg>=0)return cfg*100L;
    Long ov=SELL_OVERRIDE.get(mat); if(ov!=null)return ov*100L;
    return SellPricing.baseCents(mat);}
  /** Final payout for a stack; -1 unsellable. Cap keeps arbitrage closed. */
  long payout(ServerPlayer p,ItemStack st){
    if(st.isEmpty()||It.isTagged(st,"shop_bought","1"))return -1;
    if(st.get(DataComponents.CUSTOM_NAME)!=null)return -1; // skip-named-items
    if(st.get(DataComponents.CONTAINER)!=null||st.get(DataComponents.BUNDLE_CONTENTS)!=null)return -1;
    String mat=matName(st); long cents=sellCents(mat); if(cents<0)return -1;
    if(st.isDamageableItem()&&st.getDamageValue()>0)
      cents=SellPricing.durabilityCents(cents,st.getDamageValue(),st.getMaxDamage(),0.10);
    var ench=st.get(DataComponents.ENCHANTMENTS);
    if(ench!=null&&!ench.isEmpty()){
      int levels=0; for(var e:ench.entrySet())levels+=e.getValue();
      cents+=SellPricing.enchantBonusCents(cents,levels,5.0,100.0);}
    // Acquisition-cost cap for ALL items (stocked + crafted/enchanted):
    // cheapest buy/craft cost, worst case 20% discount + 35% market.
    Map<String,Long> buyCents=new HashMap<>();
    BUY.forEach((k,v)->buyCents.put(k,Cfg.scaleShopPrice(Math.max(1,Cfg.lng("shop.prices."+k.toLowerCase(Locale.ROOT),v)))*100L));
    long cost=SellPricing.acquisitionCostCents(mat,buyCents,new HashSet<>());
    long capCents=SellPricing.capCentsForCost(cost,35.0,20.0);
    // Paper order: floor(base x coins), then boost, then cap.
    return ShopMath.sellPayoutCents(cents*(long)st.getCount(),st.getCount(),
      Cfg.difficulty().coins,perkVal(data(p),"coin_boost"),capCents);}
  static boolean isGear(ItemStack st){String c=SellPricing.category(matName(st));
    return c.startsWith("tool-")||c.startsWith("armor-")||c.startsWith("sword-");}
  void sellGui(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("sellall")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"sellall"))return;
    Gui g=new Gui(6,Cfg.get("gui.titles.sell","&d&l✦ SELL ✦")).key("sell").label("Sell")
      .reopen(()->sellGui(p)).frame("hopper","&6&lSell Box",
      "&7Drop items in to sell",
      "&eShift-click or drag &7to move stacks",
      "&7Unsellable items come back")
      .back("Shop",()->shopHub(p));
    List<Integer> shown=new ArrayList<>();
    for(int i=0;i<36&&shown.size()<INTERIOR.length;i++){ItemStack st=p.getInventory().getItem(i);
      long pay=payout(p,st); if(pay<0)continue;
      int slot=INTERIOR[shown.size()]; shown.add(i);
      ItemStack icon=st.copy(); icon.set(DataComponents.CUSTOM_NAME,
        Txt.c("&f"+pretty(matName(st).toLowerCase(Locale.ROOT))+" x"+st.getCount()));
      icon.set(DataComponents.LORE,new ItemLore(List.of(
        Txt.c("&7Sell for &6&l+"+fmt(pay)+" Coins"),
        Txt.c("&e▶ Click to review the sale"))));
      g.set(slot,icon);}
    if(shown.isEmpty())g.set(22,It.make("paper",1,"&c✖ Nothing to sell",
      "&7Shop-bought and named items","&7never sell"));
    long allTotal=0;int allItems=0;
    for(int i=0;i<36;i++){ItemStack st=p.getInventory().getItem(i);
      if(st.isEmpty()||isGear(st))continue;long pay=payout(p,st);
      if(pay>0){allTotal+=pay;allItems+=st.getCount();}}
    legend(g,"&7Sell All keeps your gear",
      "&7Shop-bought and named items","&7never sell");
    g.set(51,It.make("gold_ingot",1,"&6&lSell All",
      "&7Sell &f"+allItems+" &7items for &6&l+"+fmt(allTotal)+" Coins",
      "&7Your gear is kept",
      "&e▶ Click to sell everything"));
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){shopHub(pl);return;}
      if(slot==51){sellAll(pl);return;}
      for(int i=0;i<shown.size();i++)if(slot==INTERIOR[i]){sellConfirm(pl,shown.get(i));return;}});
    g.open(p);}
  void sellConfirm(ServerPlayer p,int invSlot){
    ItemStack st=p.getInventory().getItem(invSlot); long pay=payout(p,st);
    if(pay<0){Lotus.msg(p,"&c✖ That stack cannot sell");sellGui(p);return;}
    Gui g=new Gui(6,Cfg.get("gui.titles.sell","&d&l✦ SELL ✦")).key("sell-confirm").label("Confirm")
      .reopen(()->sellConfirm(p,invSlot))
      .frame("hopper","&6&lSell Box").back("Sell",()->sellGui(p));
    g.set(22,It.make("lime_stained_glass_pane",1,"&a&lConfirm Sell",
      "&7Sell &f"+pretty(matName(st).toLowerCase(Locale.ROOT))+" x"+st.getCount(),
      "&7for &6&l+"+fmt(pay)+" Coins","&e▶ Click to confirm the sale"));
    legend(g,"&7Back returns to the Sell box",
      "&7Close returns everything");
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){sellGui(pl);return;}
      if(slot==22)sellSlot(pl,invSlot,true);});
    g.open(p);}
  /** Paper purse-cap refusal, exact: cap fixed 100T on mod
   *  (Data.MAX_COINS); message = Paper messages.yml purse-full.
   *  No partial pay, items kept, exact fit allowed (ShopMath). */
  boolean purseFull(ServerPlayer p){
    return ShopMath.purseFull(data(p).coins(),Data.MAX_COINS);}
  boolean purseCannotFit(ServerPlayer p,long payout){
    return ShopMath.purseCannotFit(data(p).coins(),payout,Data.MAX_COINS);}
  void purseFullMsg(ServerPlayer p){
    Lotus.msg(p,"&c✖ Purse full. Spend Coins first.");}
  void sellSlot(ServerPlayer p,int invSlot,boolean reopen){
    ItemStack st=p.getInventory().getItem(invSlot); long pay=payout(p,st);
    if(pay<0){Lotus.msg(p,"&c✖ That stack cannot sell");return;}
    if(purseCannotFit(p,pay)){purseFullMsg(p);
      // Paper sell-GUI confirm refusal returns items + closes;
      // stack was never removed here, so just close. Hand path
      // (reopen=false) keeps the stack in hand, no GUI to close.
      if(reopen)p.closeContainer(); return;}
    String name=pretty(matName(st).toLowerCase(Locale.ROOT)); int n=st.getCount();
    p.getInventory().setItem(invSlot,ItemStack.EMPTY);
    pay=Lotus.coins(p,pay,"sell");
    Lotus.msg(p,"&a✔ Sold &f"+name+" x"+n+" &7for &6"+fmt(pay)+" Coins &7(bal "+fmt(data(p).coins())+")");
    if(reopen)sellGui(p);}
  void sellHand(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("sellall")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"sellall"))return;
    if(purseFull(p)){purseFullMsg(p);return;} // Paper: before hold-item check
    int slot=p.getInventory().getSelectedSlot();
    if(payout(p,p.getInventory().getItem(slot))<0){
      Lotus.msg(p,"&c✖ Held item cannot sell (shop-bought/named/excluded)");return;}
    sellSlot(p,slot,false);}
  void sellAll(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("sellall")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"sellall"))return;
    if(purseFull(p)){purseFullMsg(p);return;} // Paper: before nothing-to-sell
    // Quote first, remove only after the purse-fit check:
    // refusal keeps every item, pays nothing (Paper sellAll).
    long total=0; int stacks=0,items=0;
    List<Integer> sellSlots=new ArrayList<>();
    for(int i=0;i<36;i++){ItemStack st=p.getInventory().getItem(i);
      if(st.isEmpty()||isGear(st))continue; long pay=payout(p,st); if(pay<=0)continue;
      total+=pay; stacks++; items+=st.getCount(); sellSlots.add(i);}
    if(stacks==0){Lotus.msg(p,"&c✖ Nothing to sell (gear is kept; use /lotus sell)");return;}
    if(purseCannotFit(p,total)){purseFullMsg(p);return;}
    for(int i:sellSlots)p.getInventory().setItem(i,ItemStack.EMPTY);
    total=Lotus.coins(p,total,"sell all");
    Lotus.msg(p,"&a✔ Sold &f"+items+" items &7· &6+"+fmt(total)
      +" Coins &7· bal &6"+fmt(data(p).coins()));}
  void worth(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("sellall")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"sellall"))return;
    ItemStack st=p.getInventory().getSelectedItem();
    if(st.isEmpty()){Lotus.msg(p,"&7Hold an item, then &f/lotus worth");return;}
    long pay=payout(p,st);
    if(pay<0){Lotus.msg(p,"&7"+pretty(matName(st).toLowerCase(Locale.ROOT))+" &c✖ cannot sell");return;}
    Lotus.msg(p,"&7"+pretty(matName(st).toLowerCase(Locale.ROOT))+" x"+st.getCount()
      +" &7sells for &6"+fmt(pay)+" Coins &7(sell value "
      +SellPricing.formatCents(sellCents(matName(st)))+" each)");}
  // ---------- perks GUI ----------
  void perksHub(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("perks")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"perks"))return;
    perksCat(p,"combat");}
  void perksCat(ServerPlayer p,String cat){
    Data d=data(p);
    Gui g=new Gui(6,Cfg.fill(Cfg.get("gui.titles.perks-category",
      "&d&l✦ PERKS ✦ &7{category}"),"category",pretty(cat)))
      .key("perks").label("Perks")
      .reopen(()->perksCat(p,cat)).frame("nether_star",
      "&6&lPurse",
      "&7Balance: &6"+fmt(d.coins())+" Coins",
      "&7Perks owned: &a"+PERKS.stream().filter(k->tier(d,k.id())>0).count()
        +"&7/&f"+PERKS.size()+" &f· &7Tiers: &a"
        +PERKS.stream().mapToInt(k->tier(d,k.id())).sum()+"&7/&f"
        +PERKS.stream().mapToInt(ShopModule::maxTier).sum(),
      "&7To max all: &6"+fmt(PERKS.stream().mapToLong(k->
        PerkMath.remainingCostScaled(perkPrices(k),tier(d,k.id()),
          Cfg.difficulty().shopPrice)).sum())+" Coins")
      .back("Shop",()->shopHub(p));
    int[] tabSlots={10,12,14,16};
    for(int i=0;i<PERK_CATS.length;i++){String c=PERK_CATS[i];
      java.util.List<Perk> inCat=PERKS.stream().filter(k->k.cat().equals(c)).toList();
      g.set(tabSlots[i],It.make(c.equals(cat)?"lime_stained_glass_pane":"gray_stained_glass_pane",1,
        (c.equals(cat)?"&a&l":"&7")+pretty(c),
        "&7Owned: &a"+inCat.stream().filter(k->tier(d,k.id())>0).count()
          +"&7/&f"+inCat.size()+" &f· &7Tiers: &a"
          +inCat.stream().mapToInt(k->tier(d,k.id())).sum()+"&7/&f"
          +inCat.stream().mapToInt(ShopModule::maxTier).sum(),
        c.equals(cat)?"&a▶ Selected":"&e▶ Click to view"));}
    List<Perk> list=PERKS.stream().filter(k->k.cat().equals(cat)).toList();
    int[] slots={20,22,24,29,31,33};
    for(int i=0;i<list.size()&&i<slots.length;i++){Perk k=list.get(i); int t=tier(d,k.id());
      long next=Cfg.scaleShopPrice(PerkMath.nextPrice(perkPrices(k),t));
      boolean on=perkOn(d,k.id());
      List<String> lore=new ArrayList<>(List.of("&7"+k.desc(),
        t==0?"&7Tier "+PerkMath.tierPips(0,maxTier(k))+" &cNot owned"
          :"&7Tier "+PerkMath.tierPips(t,maxTier(k))+" &a"+PerkMath.roman(t)
            +"&7/&f"+PerkMath.roman(maxTier(k))+" &f· "+(on?"&aON":"&cOFF")
            +(t>=maxTier(k)?" &6MAX":"")));
      if(t>0)lore.add("&7Now: &f"+perkTierText(k,t));
      if(next>0){lore.add("&7Next: &f"+perkTierText(k,t+1));
        long remain=PerkMath.remainingCostScaled(perkPrices(k),t,
          Cfg.difficulty().shopPrice);
        lore.add("&7Price: "+(d.coins()>=next?"&6":"&c")+fmt(next)+" Coins"
          +(remain>next?" &f· &7to max &6"+fmt(remain):""));
        lore.add("&e▶ Left-click: "+(t==0?"buy Tier I"
          :"upgrade to Tier "+PerkMath.roman(t+1)));}
      if(t>0)lore.add("&e▶ Right-click: turn "+(on?"off":"on"));
      lore.add("");
      lore.add(PerkMath.rarityColor(PerkMath.rarityForTier(t))
        +"&l✦ "+PerkMath.rarityForTier(t)+" · "
        +k.cat().toUpperCase(Locale.ROOT)+" PERK ✦");
      g.set(slots[i],It.make(k.icon(),1,
        PerkMath.rarityColor(PerkMath.rarityForTier(t))+"&l"
          +Txt.strip(k.name())+(t>0?" "+PerkMath.roman(t):""),
        lore.toArray(new String[0])));}
    legend(g,"&eLeft-click: &7buy or upgrade",
      "&eRight-click: &7turn on or off",
      "&7Prices scale with difficulty",
      "&7Same effect: highest level only");
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){shopHub(pl);return;}
      for(int i=0;i<PERK_CATS.length;i++)if(slot==tabSlots[i]){if(!PERK_CATS[i].equals(cat))perksCat(pl,PERK_CATS[i]);return;}
      for(int i=0;i<list.size()&&i<slots.length;i++)if(slot==slots[i]){
        perkClick(pl,list.get(i),right||shift); perksCat(pl,cat); return;}});
    g.open(p);}
  static String trimNum(double v){return v==Math.rint(v)?""+(long)v:""+v;}
  /** Exact per-tier effect text = Paper tier-desc, plain words,
   *  every line <=32 visible chars (docs/LORE-STANDARD.md). */
  static String perkTierText(Perk k,int tier){
    double v=k.vals()[Math.max(0,Math.min(4,tier-1))];
    String n=trimNum(v);
    return switch(k.id()){
      case "vampire"->"Heal "+trimNum(v/2.0)
        +(v==2?" heart":" hearts")
        +(tier%2==1?" per mob kill":" per kill");
      case "armor"->"+"+n+" bonus heart"+(tier>1?"s":"");
      case "resistance"->"Take "+n+"% less damage";
      case "second_wind"->n+"% health, back in "
        +new int[]{30,20,10,7,5}[Math.min(4,tier-1)]+" minutes";
      case "might"->"+"+n+"% damage to mobs";
      case "dodge"->n+"% chance a mob hit misses";
      case "swift"->"+"+n+"% movement speed";
      case "leap"->"Jump Boost "+PerkMath.roman(Math.min(tier,3));
      case "fall_guard"->n+"% less fall damage";
      case "swim_soul"->"Swim push +"
        +trimNum(PerkMath.swimVelocityPercentPerHalfSecond(v))
        +"% every half second";
      case "endurance"->n+"% chance to keep hunger";
      case "elytra_guard"->tier>=5?"Elytra never wears out"
        :n+"% chance of no elytra wear";
      case "night_eyes"->"Hostiles glow within "+n+" blocks";
      case "regeneration"->"Heal "+n+" heart"+(tier>1?"s":"")
        +" every minute";
      case "water_breathing"->n+"% less damage underwater";
      case "fire_resistance"->tier>=5?"All mob meat drops cooked"
        :n+"% of mob meat drops cooked";
      case "keeper"->tier>=5?"Keep inventory + 100% XP"
        :tier==4?"Keep hotbar + 100% XP on death"
        :"Keep "+n+"% XP on death";
      case "antidote"->tier>=5?"No poison or wither damage"
        :n+"% less poison/wither damage";
      case "haste"->"Haste "+PerkMath.roman(tier);
      case "fortune_soul"->"Luck "+PerkMath.roman(tier);
      case "xp_boost"->"+"+n+"% XP, bottles excluded";
      case "coin_boost"->"+"+n+"% Lotus income Coins";
      case "shop_discount"->"+"+n+"% shop discount";
      case "durability_soul"->n+"% chance gear takes no wear";
      default->n;
    };}

  void perkClick(ServerPlayer p,Perk k,boolean toggle){
    Data d=data(p); int t=tier(d,k.id());
    PerkMath.ClickAction act=PerkMath.clickAction(t,maxTier(k),toggle);
    if(act==PerkMath.ClickAction.TOGGLE&&t>0){
      boolean on=!perkOn(d,k.id()); d.setLong("shop.perk."+k.id()+".on",on?1:0);
      if(!on&&k.effect()!=null)p.removeEffect(k.effect());
      Lotus.msg(p,"&7"+Txt.strip(k.name())+" "+(on?"&aON":"&cOFF"));
      if(on)applyEffects(p); return;}
    if(act!=PerkMath.ClickAction.BUY){Lotus.msg(p,"&7"+Txt.strip(k.name())+" &6MAX tier");return;}
    long price=Cfg.scaleShopPrice(PerkMath.nextPrice(perkPrices(k),t));
    if(price<0||!d.take(price)){Lotus.msg(p,"&c✖ Need &6"+fmt(Math.max(0,price))
      +" Coins &7(bal "+fmt(d.coins())+")");return;}
    d.setLong("shop.perk."+k.id()+".tier",t+1); d.setLong("shop.perk."+k.id()+".on",1);
    Lotus.msg(p,"&a✔ "+Txt.strip(k.name())+" &f"+PerkMath.roman(t+1)
      +" &7for &6"+fmt(price)+" Coins &7(bal "+fmt(d.coins())+")");
    applyEffects(p);}
  void applyEffects(ServerPlayer p){
    Data d=data(p);
    Fx.attrPct(p,net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,
      "swift",perkVal(d,"swift"));
    for(Perk k:PERKS){if(k.effect()==null)continue;
      if(perkOn(d,k.id())){int amp=k.ampByTier()?PerkMath.capAmplifierFor(
          k.id().equals("leap")?"JUMP_BOOST":"",tier(d,k.id())-1):0;
        var cur=p.getEffect(k.effect());
        if(cur==null||cur.getAmplifier()<=amp)
          p.addEffect(new MobEffectInstance(k.effect(),1800,amp,false,false,true));}
      else{var cur=p.getEffect(k.effect());
        int amp=k.ampByTier()?PerkMath.capAmplifierFor(
            k.id().equals("leap")?"JUMP_BOOST":"",
            Math.max(0,tier(d,k.id())-1)):0;
        if(cur!=null&&cur.getAmplifier()<=amp&&cur.getDuration()<=1860)
          p.removeEffect(k.effect());}}}
  // ---------- backpack ----------
  // Real storage, identical to Paper: slots [0,slots) hold any item
  // (enchanted/named/damaged/filled shulker, full-stack serialized),
  // locked gray filler row [slots,45), unlock emerald at slots+4,
  // nav row black filler, Back 45 (real parent, direct = Menu),
  // Close 53. Click rules in Gui.storage, same as Paper.
  static final Map<Integer,Long> BP_UNLOCK=Map.of(18,5000L,27,10000L,36,20000L);
  /** Paper snap: round UP to a tier, never shrink stored size. */
  static int snapBp(long s){return s<=9?9:s<=18?18:s<=27?27:36;}
  static int bpStart(){return snapBp(Math.max(9,Math.min(36,
    Cfg.lng("backpack.start-slots",9))));}
  static long bpPrice(int next){long v=Cfg.lng("backpack.unlocks."+next,
    BP_UNLOCK.getOrDefault(next,0L));
    return Cfg.scaleShopPrice(v>=0?v:BP_UNLOCK.getOrDefault(next,0L));}
  int bpSlots(Data d){return snapBp(d.getLong("shop.backpack.slots",bpStart()));}
  /** Stored stacks by slot (new full-stack format). */
  Map<Integer,String> bpStored(Data d){Map<Integer,String> out=new TreeMap<>();
    String raw=d.get("shop.backpack.items2","");
    if(raw!=null&&!raw.isBlank())for(String part:raw.split(";")){
      int c=part.indexOf(':'); if(c<=0)continue;
      try{out.put(Integer.parseInt(part.substring(0,c)),
        part.substring(c+1));}catch(Exception ignored){}}
    return out;}
  /** Legacy deposit-held entries (id=count), migrated on open. */
  List<String[]> bpLegacy(Data d){List<String[]> out=new ArrayList<>();
    String raw=d.get("shop.backpack.items","");
    if(raw!=null&&!raw.isBlank())for(String part:raw.split(";")){
      String[] kv=part.split("=",2); if(kv.length==2)out.add(kv);}
    return out;}
  int bpCount(Data d){return bpStored(d).size()+bpLegacy(d).size();}
  void bpWrite(Data d,Map<Integer,String> items){StringBuilder b=new StringBuilder();
    for(var e:new TreeMap<>(items).entrySet()){
      if(b.length()>0)b.append(';');
      b.append(e.getKey()).append(':').append(e.getValue());}
    d.set("shop.backpack.items2",b.toString());}
  void backpackGui(ServerPlayer p){
    if(!Perm.require(p,Perm.SHOP_USE))return;
    if(!Cfg.feat("backpack")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(worldBlocked(p,"backpack"))return;
    Data d=data(p); int slots=bpSlots(d);
    int next=ShopMath.nextBackpackSlots(slots,BP_UNLOCK.keySet());
    Gui g=new Gui(6,Cfg.fill(Cfg.get("gui.titles.backpack",
      "&d&l✦ BACKPACK ✦ &7{slots} slots"),"slots",""+slots)).key("backpack")
      .label("Backpack").reopen(()->backpackGui(p))
      .back("Menu",()->backToMenu(p));
    Map<Integer,String> preserved=new HashMap<>();
    for(var e:bpStored(d).entrySet()){
      if(e.getKey()>=slots)continue; // beyond size: kept in data
      ItemStack st=It.decode(e.getValue());
      if(st!=null&&!st.isEmpty())g.set(e.getKey(),st);
      else preserved.put(e.getKey(),e.getValue());} // never lose raw
    // Legacy plain stacks move into the first empty storage slots;
    // overflow stays legacy until space exists (never deleted).
    List<String[]> legacy=bpLegacy(d); boolean migrated=false;
    if(!legacy.isEmpty()){
      List<String[]> left=new ArrayList<>();
      for(String[] kv:legacy){
        int free=-1;
        for(int i=0;i<slots;i++)
          if(g.slotItem(i).isEmpty()&&!preserved.containsKey(i)){free=i;break;}
        if(free<0){left.add(kv);continue;}
        try{g.set(free,It.make(kv[0],
          Math.max(1,Integer.parseInt(kv[1])),null));migrated=true;}
        catch(Exception ex){left.add(kv);}}
      if(migrated){StringBuilder b=new StringBuilder();
        for(String[] kv:left){if(b.length()>0)b.append(';');
          b.append(kv[0]).append('=').append(kv[1]);}
        d.set("shop.backpack.items",b.toString());}}
    // Locked filler below storage (Paper config locked name/lore;
    // maxed = blank gray row).
    for(int i=slots;i<45;i++)g.set(i,next<0
      ?It.make("gray_stained_glass_pane",1," ")
      :It.make("gray_stained_glass_pane",1,"&c✖ Locked",
        "&7Unlock &f"+next+" slots &7below"));
    for(int i=45;i<54;i++)g.set(i,It.make("black_stained_glass_pane",1," "));
    g.back("Menu",()->backToMenu(p)); // re-place Back 45 over filler
    g.set(53,It.make("barrier",1,"&c✖ Close","&e▶ Click to close"));
    if(next>0)g.set(slots+4,It.make("emerald",1,"&a&lUnlock "+next+" slots",
      "&7Price: &6"+fmt(bpPrice(next))+" Coins",
      "&e▶ Click to unlock"));
    g.storage(slots,()->bpSave(p,g,slots,preserved));
    g.onClick((pl,slot,shift,right)->{
      if(slot==45){backToMenu(pl);return;}
      if(next>0&&slot==slots+4){Data dd=data(pl);
        bpSave(pl,g,slots,preserved);
        if(dd.take(bpPrice(next))){dd.setLong("shop.backpack.slots",next);
          Lotus.msg(pl,"&a✔ Backpack now &f"+next+" slots");}
        else Lotus.msg(pl,"&c✖ Need &6"+fmt(bpPrice(next))+" Coins");
        backpackGui(pl);}});
    g.open(p);
    if(migrated)bpSave(p,g,slots,preserved);}
  /** Persist storage slots; entries beyond the open size and
   *  undecodable raw data are preserved verbatim (Paper rule). */
  void bpSave(ServerPlayer p,Gui g,int slots,Map<Integer,String> preserved){
    Data d=data(p); Map<Integer,String> existing=bpStored(d);
    Map<Integer,String> items=new TreeMap<>();
    for(var e:existing.entrySet())
      if(e.getKey()>=slots)items.put(e.getKey(),e.getValue());
    for(int i=0;i<slots;i++){
      ItemStack st=g.slotItem(i);
      if(st!=null&&!st.isEmpty()){
        String enc=It.encode(st);
        if(enc!=null)items.put(i,enc);
        else if(existing.containsKey(i))items.put(i,existing.get(i));}
      else if(preserved.containsKey(i))items.put(i,preserved.get(i));}
    bpWrite(d,items);}
  // ---------- hooks ----------
  long tick;
  final Map<UUID,Double> armorGrant=new HashMap<>();
  public void onJoin(ServerPlayer p){migrateLeap(p);applyEffects(p);}
  /** Leap IV/V -> III + exact refund, once (clamp stored first;
      full purse defers, Jump effect hard-capped III meanwhile). */
  void migrateLeap(ServerPlayer p){
    Data d=data(p); int owned=tier(d,"leap");
    if(owned<=PerkMath.LEAP_MAX_TIER)return;
    Perk leap=PERKS.stream().filter(k->k.id().equals("leap"))
      .findFirst().orElse(null);
    long refund=PerkMath.leapRefund(owned,
      leap==null?3000:perkPrice(leap));
    if(refund>0&&ShopMath.purseCannotFit(d.coins(),refund,
        Data.MAX_COINS))return;
    d.setLong("shop.perk.leap.tier",PerkMath.LEAP_MAX_TIER);
    if(refund>0)d.give(refund);
    Lotus.msg(p,"&a✔ Leap capped at Tier III: &6"+fmt(refund)
      +" Coins &arefunded");}
  public void onTick(MinecraftServer s){
    tick++;
    if(Lotus.server==null)return;
    for(ServerPlayer p:Lotus.server.getPlayerList().getPlayers()){
      enduranceTick(p); durabilityTick(p);
      swimTick(p); if(tick%10==0)nightEyesTick(p);
      if(tick%20!=0)continue;
      applyEffects(p); Data d=data(p);
      if(tick%1200==0){ // per minute: regeneration + armor refresh
        double regen=perkVal(d,"regeneration"); if(regen>0)p.heal((float)(regen*2));
        double armor=perkVal(d,"armor");
        Double prevArmor=armorGrant.put(p.getUUID(),armor*2);
        if(armor>0)p.setAbsorptionAmount(Math.max(p.getAbsorptionAmount(),(float)(armor*2)));
        else if(prevArmor!=null&&prevArmor>0
          &&p.getAbsorptionAmount()<=prevArmor)p.setAbsorptionAmount(0);}}}
  public void onKill(ServerPlayer p,String entityId){
    Data d=data(p); String id=entityId==null?"":entityId.toLowerCase(Locale.ROOT);
    int colon=id.indexOf(':'); if(colon>=0)id=id.substring(colon+1);
    double vamp=perkVal(d,"vampire"); if(vamp>0)p.heal((float)vamp);
    // mob money (window cap; Coin Boost pays above cap on the capped base)
    long cfgPrice=Cfg.lng("mob-money.prices."+id,-1);
    Long price=cfgPrice>=0?cfgPrice:MOB_PAY.get(id);
    if(price!=null&&Cfg.feat("mobmoney")
        &&Cfg.bool("mob-money.enabled",true)
        &&!Cfg.worldBlocked(p.level().dimension().identifier().toString(),
            "world-blacklists.mobmoney")){long now=System.currentTimeMillis();
      long windowMin=Math.max(1,Cfg.lng("mob-money.window-minutes",20));
      long cap=Math.max(0,Cfg.lng("mob-money.cap-coins",7000));
      long start=d.getLong("shop.mobmoney.windowStart",0);
      if(now-start>=windowMin*60000L){start=now;d.setLong("shop.mobmoney.windowStart",now);
        d.setLong("shop.mobmoney.paid",0);}
      long paid=d.getLong("shop.mobmoney.paid",0);
      long base=ShopMath.cappedMobPay(paid,price,cap);
      if(base>0){d.setLong("shop.mobmoney.paid",paid+base);
        long pay=PerkMath.boostedCoins(Cfg.scaleCoins(base),perkVal(d,"coin_boost"));
        pay=Lotus.coins(p,pay,"mob money");
        Lotus.msg(p,"&7+"+fmt(pay)+" Coins &8(mob)");}}
  }
  // ---------- perk enforcement (damage / death / tick watches) ----------
  public int phase(){return 0;} // dodge/might/resistance before enchant pool
  static boolean eligible(ServerPlayer p){return !p.isCreative()&&!p.isSpectator();}

  public void onDamage(Fx.Dmg d){
    // Might: +% damage to mobs (never players), projectile included.
    ServerPlayer atk=d.attackerPlayer();
    if(atk!=null&&!(d.victim instanceof ServerPlayer)&&eligible(atk)){
      double might=perkVal(data(atk),"might");
      if(might>0)d.amount=(float)PerkMath.boostedDamage(d.amount,might);
    }
    if(!(d.victim instanceof ServerPlayer p)||!eligible(p))return;
    Data dd=data(p);
    // Dodge: chance a mob hit misses (projectile owner counts).
    Entity srcEnt=d.source.getEntity();
    boolean mobHit=srcEnt!=null&&!(srcEnt instanceof ServerPlayer)
      &&srcEnt instanceof LivingEntity||srcEnt!=null
      &&!(srcEnt instanceof ServerPlayer)&&d.source.getDirectEntity()!=srcEnt;
    if(mobHit&&Fx.roll(perkVal(dd,"dodge"))){d.cancelled=true;return;}
    if(d.fall()){
      double red=PerkMath.combinedFallReduction(
        perkVal(dd,"fall_guard"),perkVal(dd,"resistance"));
      if(red>0)d.amount*=(float)(1.0-Math.min(75.0,red)/100.0);
      return;
    }
    if(d.poisonOrWither()){
      double anti=perkVal(dd,"antidote");
      if(anti>0){
        d.amount*=(float)(1.0-Math.min(100.0,anti)/100.0);
        if(d.amount<=0)d.cancelled=true;
      }
      return;
    }
    if(d.exempt())return;
    double water=p.isInWater()?perkVal(dd,"water_breathing"):0;
    double red=PerkMath.combinedDamageReduction(75.0,water,
      perkVal(dd,"resistance"));
    if(red>0)d.amount*=(float)(1.0-red/100.0);
  }

  static final long[] SECOND_WIND_CD_MIN={30,20,10,7,5};
  record KeeperSnap(int tier,double percent,long xpPoints,
      Map<Integer,ItemStack> items,Vec3 pos){}
  final Map<UUID,KeeperSnap> keeperSnaps=new HashMap<>();

  public boolean onDeathGate(ServerPlayer p,
      net.minecraft.world.damagesource.DamageSource source){
    if(!eligible(p))return true;
    Data d=data(p);
    String type=source.typeHolder().unwrapKey()
      .map(k->k.identifier().getPath()).orElse("");
    // Second Wind: survive lethal damage, then it recharges.
    int swTier=perkOn(d,"second_wind")?tier(d,"second_wind"):0;
    if(swTier>0&&!type.equals("fell_out_of_world")
        &&!type.equals("starve")&&!type.equals("generic_kill")){
      long cdMin=SECOND_WIND_CD_MIN[swTier-1];
      long last=d.getLong("shop.secondwind.last",0);
      if(PerkMath.secondWindReady(last,System.currentTimeMillis(),cdMin)){
        d.setLong("shop.secondwind.last",System.currentTimeMillis());
        double pct=perkVal(d,"second_wind");
        p.setHealth((float)Math.max(1.0,Math.min(p.getMaxHealth(),
          p.getMaxHealth()*pct/100.0)));
        p.clearFire(); p.fallDistance=0;
        p.addEffect(new MobEffectInstance(MobEffects.ABSORPTION,200,1,false,false,true));
        p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE,100,1,false,false,true));
        Lotus.msg(p,"&6✦ Second Wind &7· survived at &f"+(long)pct
          +"% &7health · recharges in &f"+cdMin+"m");
        return false;
      }
    }
    // Keeper snapshot (restore on respawn, orbs scaled down).
    int kTier=perkOn(d,"keeper")?tier(d,"keeper"):0;
    if(kTier>0){
      boolean keepInv=Boolean.TRUE.equals(
        p.level().getGameRules().get(GameRules.KEEP_INVENTORY));
      if(!keepInv){
        Map<Integer,ItemStack> items=new HashMap<>();
        if(kTier>=4){
          int max=kTier>=5?p.getInventory().getContainerSize():9;
          for(int i=0;i<max;i++){
            ItemStack st=p.getInventory().getItem(i);
            if(!st.isEmpty())items.put(i,st.copy());
          }
          if(kTier==4){
            ItemStack off=p.getOffhandItem();
            if(!off.isEmpty())items.put(40,off.copy());
          }
        }
        double percent=perkVal(d,"keeper");
        keeperSnaps.put(p.getUUID(),new KeeperSnap(kTier,percent,
          Fx.xpPoints(p),items,p.position()));
        Vec3 at=p.position();
        var level=(net.minecraft.server.level.ServerLevel)p.level();
        Map<Integer,ItemStack> kept=items;
        Lotus.later(2,()->{scaleDeathOrbs(level,at,percent);
          removeKeptDrops(level,at,kept);});
      }
    }
    return true;
  }
  /** Kept XP must not also drop: shrink death orbs by the kept %. */
  void scaleDeathOrbs(net.minecraft.server.level.ServerLevel level,Vec3 at,
      double percent){
    if(percent<=0)return;
    int total=0; List<ExperienceOrb> orbs=new ArrayList<>();
    for(Entity e:level.getEntities((Entity)null,
        new net.minecraft.world.phys.AABB(at.x-3,at.y-3,at.z-3,
          at.x+3,at.y+3,at.z+3),x->x instanceof ExperienceOrb&&x.isAlive())){
      orbs.add((ExperienceOrb)e); total+=((ExperienceOrb)e).getValue();
    }
    if(total<=0)return;
    orbs.forEach(Entity::discard);
    int kept=(int)Math.floor(total*(1.0-percent/100.0));
    if(kept>0)ExperienceOrb.award(level,at,kept);
  }
  /** Kept stacks must not also drop at death (no duplication). */
  void removeKeptDrops(net.minecraft.server.level.ServerLevel level,Vec3 at,
      Map<Integer,ItemStack> kept){
    if(kept.isEmpty())return;
    List<ItemStack> want=new ArrayList<>(kept.values());
    for(ItemEntity e:Fx.scanItems(level,at,3.0)){
      for(int i=0;i<want.size();i++){
        ItemStack w=want.get(i);
        if(e.getItem().getCount()==w.getCount()
            &&ItemStack.isSameItemSameComponents(e.getItem(),w)){
          e.discard(); want.remove(i); break;
        }
      }
      if(want.isEmpty())break;
    }
  }
  public void onRespawn(ServerPlayer p){
    KeeperSnap snap=keeperSnaps.remove(p.getUUID());
    if(snap!=null){
      long kept=PerkMath.keptXp(snap.xpPoints(),snap.percent());
      int lvl=PerkMath.levelForTotalXp(kept);
      long into=kept-PerkMath.totalXpForLevel(lvl);
      long need=PerkMath.xpToNextLevel(lvl);
      p.experienceLevel=lvl;
      p.experienceProgress=need>0?(float)into/(float)need:0;
      p.totalExperience=(int)Math.min(Integer.MAX_VALUE,kept);
      for(var e:snap.items().entrySet()){
        int slot=e.getKey();
        if(slot<p.getInventory().getContainerSize()
            &&p.getInventory().getItem(slot).isEmpty())
          p.getInventory().setItem(slot,e.getValue());
        else Fx.giveOrDrop(p,e.getValue());
      }
      Lotus.msg(p,"&d✦ Keeper &7· kept &f"+(long)snap.percent()+"% &7XP"
        +(snap.tier()>=5?" &7+ inventory":snap.tier()==4?" &7+ hotbar":""));
      Fx.resetXpWatch(p);
    }
    applyEffects(p);
  }
  public long onXpGain(ServerPlayer p,long amount){
    if(!eligible(p)||xpDrinkers.contains(p.getUUID()))return 0;
    return Fx.bonusPoints(amount,perkVal(data(p),"xp_boost"));
  }
  /** Fire Resistance bundle: mob meat drops come out cooked. */
  public void onKillDrops(ServerPlayer killer,LivingEntity victim,
      List<ItemEntity> drops){
    double chance=perkVal(data(killer),"fire_resistance");
    if(chance<=0)return;
    Map<String,String> cooked=Map.of("beef","cooked_beef",
      "porkchop","cooked_porkchop","chicken","cooked_chicken",
      "mutton","cooked_mutton","rabbit","cooked_rabbit",
      "cod","cooked_cod","salmon","cooked_salmon",
      "potato","baked_potato","kelp","dried_kelp");
    for(ItemEntity e:drops){
      if(!e.isAlive())continue;
      String id=It.idOf(e.getItem());
      String name=id.substring(id.indexOf(':')+1);
      String to=cooked.get(name);
      if(to!=null&&Fx.roll(chance)){
        ItemStack st=It.make(to,e.getItem().getCount(),null);
        e.setItem(st);
      }
    }
  }
  // Tick watches: endurance / durability / swim / night eyes.
  final Map<UUID,Integer> lastFood=new HashMap<>();
  void enduranceTick(ServerPlayer p){
    int food=p.getFoodData().getFoodLevel();
    Integer prev=lastFood.put(p.getUUID(),food);
    if(prev==null||food>=prev||!eligible(p))return;
    if(Fx.roll(perkVal(data(p),"endurance"))){
      p.getFoodData().setFoodLevel(prev);
      lastFood.put(p.getUUID(),prev);
    }
  }
  final Map<ItemStack,Integer> lastDamage=
    Collections.synchronizedMap(new IdentityHashMap<>());
  void durabilityTick(ServerPlayer p){
    if(!eligible(p))return;
    Data d=data(p);
    double gear=perkVal(d,"durability_soul");
    double elytra=perkVal(d,"elytra_guard");
    if(gear<=0&&elytra<=0)return;
    for(int i=0;i<p.getInventory().getContainerSize();i++){
      ItemStack st=p.getInventory().getItem(i);
      if(st.isEmpty()||!st.isDamageableItem())continue;
      int dmg=st.getDamageValue();
      Integer prev=lastDamage.put(st,dmg);
      if(prev==null||dmg<=prev)continue;
      boolean isElytra=It.idOf(st).endsWith(":elytra");
      double chance=isElytra?elytra:gear;
      if(chance>0&&Fx.roll(chance)){
        st.setDamageValue(prev);
        lastDamage.put(st,prev);
      }
    }
    if(lastDamage.size()>4096)lastDamage.clear();
  }
  void swimTick(ServerPlayer p){
    if(!p.isInWater()||p.isSpectator())return;
    double swim=perkVal(data(p),"swim_soul");
    if(swim<=0)return;
    Vec3 vel=p.getDeltaMovement();
    if(vel.lengthSqr()<=0.0001)return;
    // Smoothed per tick (Paper parity): 10th root, compounds to
    // exactly +swim/10% per 10t (0.5s), no burst correction.
    double f=PerkMath.swimVelocityFactorPerTick(swim);
    p.setDeltaMovement(vel.x*f,vel.y*f,vel.z*f);
    p.syncVelocity=true;
  }
  final Map<UUID,Set<LivingEntity>> glowing=new HashMap<>();
  void nightEyesTick(ServerPlayer p){
    double radius=perkVal(data(p),"night_eyes");
    Set<LivingEntity> now=new HashSet<>();
    if(radius>0&&eligible(p)){
      for(LivingEntity e:Fx.nearbyLiving(p,radius)){
        if(e instanceof Monster&&e.isAlive()){
          e.setGlowingTag(true); now.add(e);
        }
      }
    }
    Set<LivingEntity> prev=glowing.put(p.getUUID(),now);
    if(prev!=null)for(LivingEntity e:prev)
      if(!now.contains(e)&&e.isAlive())e.setGlowingTag(false);
  }

  // ---- admin (Paper /lotus shop admin ...) ----
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      shopAdminNode(){
    var node=Commands.literal("admin").requires(Cmd.perm(Perm.SHOP_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&d&l✦ Shop admin",
        "&e/lotus shop admin reset &7<player> [perks|backpack|all]",
        "&e/lotus shop admin reload"));
    node.then(Commands.literal("reset").then(Cmd.player()
      .executes(c->shopReset(c.getSource(),
        com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
        "all"))
      .then(Cmd.word("what","perks","backpack","all")
        .executes(c->shopReset(c.getSource(),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"),
          com.mojang.brigadier.arguments.StringArgumentType.getString(c,"what")
            .toLowerCase(Locale.ROOT))))));
    node.then(Commands.literal("reload").executes(c->{
      if(!Perm.require(c.getSource(),Perm.SHOP_ADMIN))return 0;
      Cfg.reload();
      c.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
      return 1;}));
    return node;}
  int shopReset(CommandSourceStack src,String name,String what){
    if(!Perm.require(src,Perm.SHOP_ADMIN))return 0;
    ServerPlayer target=Cmd.requirePlayer(src,name);if(target==null)return 0;
    Data d=data(target);
    if(what.equals("all")||what.equals("perks"))
      for(String k:new ArrayList<>(d.keys()))
        if(k.startsWith("shop.perk."))d.setLong(k,0);
    if(what.equals("all")||what.equals("backpack")){
      d.set("shop.backpack.items","");d.set("shop.backpack.items2","");d.setLong("shop.backpack.slots",bpStart());}
    src.sendSystemMessage(Txt.c("&a✔ Reset &f"+what+" &7for &f"+name));
    return 1;}

}
