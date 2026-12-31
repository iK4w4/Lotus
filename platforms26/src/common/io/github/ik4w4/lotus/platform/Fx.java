package io.github.ik4w4.lotus.platform;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
/** Shared effect pipeline for perks / skill buffs / enchants.
 *  Lives in the LotusCore jar so every sibling module sees the same
 *  claims, caps and XP watch. Loader hooks feed it; modules react
 *  through Lotus.Module callbacks in phase order (enchants 1,
 *  shop 2, skills 3, others 5). No telemetry, no caps on farming:
 *  the only hard caps are the shipped fall/damage-reduction 75%
 *  floors and the 20,000 XP/event ceiling. */
public final class Fx {
  private Fx(){}
  public static final Random RNG=new Random();

  // ---------- damage ----------
  /** Mutable damage event. amount is pre-armor (the value handed to
   *  hurtServer / LivingIncomingDamageEvent); modules scale it
   *  multiplicatively, Fx enforces the floors last. */
  public static final class Dmg {
    public final LivingEntity victim; public final DamageSource source;
    public final float original; public float amount;
    public boolean cancelled; public boolean critClaimed;
    Dmg(LivingEntity v,DamageSource s,float a){
      victim=v;source=s;original=a;amount=a;}
    public ServerPlayer attackerPlayer(){
      Entity e=source.getEntity();
      return e instanceof ServerPlayer sp?sp:null;}
    public boolean directPlayer(){
      return source.getDirectEntity() instanceof ServerPlayer;}
    public boolean is(String type){
      return source.typeHolder().unwrapKey()
        .map(k->k.identifier().getPath().equals(type)).orElse(false);}
    public boolean fall(){return source.is(DamageTypes.FALL);}
    public boolean poisonOrWither(){
      return source.is(DamageTypes.MAGIC)||source.is(DamageTypes.WITHER)
        ||"poison".equals(typePath());}
    public String typePath(){
      return source.typeHolder().unwrapKey()
        .map(k->k.identifier().getPath()).orElse("");}
    /** Causes Lotus reductions never touch (Paper damageCapExempt). */
    public boolean exempt(){
      String t=typePath();
      return t.equals("fell_out_of_world")||t.equals("generic_kill")
        ||t.equals("starve")||t.equals("magic")||t.equals("wither")
        ||t.equals("poison")||t.equals("outside_border")
        ||t.equals("bad_respawn_point");}
  }
  /** Re-entrancy guard: Fabric cancel+rehurt and thorns/thunder
   *  reflect must not re-enter the pipeline. */
  private static final ThreadLocal<Integer> GUARD=ThreadLocal.withInitial(()->0);
  public static boolean guarded(){return GUARD.get()>0;}
  public static void guard(Runnable r){
    GUARD.set(GUARD.get()+1);
    try{r.run();}finally{GUARD.set(GUARD.get()-1);}}
  /** Run modules over a hit; returns final amount, <=0 = cancelled. */
  public static float damage(LivingEntity victim,DamageSource source,float amount){
    if(amount<=0||guarded())return amount;
    // Claim/lobby: a player may not damage entities (incl. players,
    // pets, frames' living kin) where they may not modify. Owner/
    // trusted/op pass via WorldModule.canModify.
    ServerPlayer atk0=source.getEntity() instanceof ServerPlayer sp0?sp0:null;
    if(atk0!=null&&atk0!=victim&&!Lotus.canModify(atk0,victim.blockPosition(),
        victim instanceof ServerPlayer?"pvp":"mob-damage"))
      return 0;
    Dmg d=new Dmg(victim,source,amount);
    for(Lotus.Module m:Lotus.byPhase())
      try{m.onDamage(d);}catch(Throwable ignored){}
    if(d.cancelled||d.amount<=0)return 0;
    if(victim instanceof ServerPlayer sp&&!sp.isCreative()&&!sp.isSpectator()){
      if(d.fall()){
        // Hard cap: total Lotus fall reduction max 75% of the
        // incoming fall damage. Vanilla feather falling/resistance
        // stack after this and are corrected in afterDamage().
        float floor=d.original*0.25f;
        if(d.amount<floor)d.amount=floor;
        FALL_ORIGINAL.put(sp.getUUID(),d.original);
      }else if(!d.exempt()){
        // Non-fall Lotus reduction cap 75% of pre-Lotus damage.
        float floor=d.original*0.25f;
        if(d.amount<floor)d.amount=floor;
      }
    }
    return d.amount;
  }
  private static final Map<UUID,Float> FALL_ORIGINAL=new ConcurrentHashMap<>();
  /** Post-vanilla correction: if feather falling / resistance /
   *  armor pushed a fall below 25% of the original incoming fall
   *  damage, the missing part lands directly (absorption first).
   *  taken = health+absorption actually lost. */
  public static void afterDamage(LivingEntity victim,DamageSource source,
      float base,float taken,boolean blocked){
    for(Lotus.Module m:Lotus.byPhase())
      try{m.onAfterDamage(victim,source,base,taken,blocked);}
      catch(Throwable ignored){}
    if(!(victim instanceof ServerPlayer sp)||blocked)return;
    if(!source.is(DamageTypes.FALL)||sp.isCreative()||sp.isSpectator())return;
    Float orig=FALL_ORIGINAL.remove(sp.getUUID());
    if(orig==null||orig<=0||!sp.isAlive())return;
    float floor=orig*0.25f;
    if(taken>=floor-0.001f)return;
    float extra=floor-taken;
    float absorb=sp.getAbsorptionAmount();
    float soaked=Math.min(absorb,extra);
    if(soaked>0)sp.setAbsorptionAmount(absorb-soaked);
    extra-=soaked;
    if(extra>0){
      float hp=sp.getHealth()-extra;
      if(hp<=0){sp.setHealth(0.5f);
        float kill=extra+1; guard(()->sp.hurtServer((ServerLevel)sp.level(),source,kill));}
      else sp.setHealth(hp);
    }
  }

  // ---------- claims (one crit / one extra-drop per event) ----------
  private static final Map<String,Long> EXTRA_CLAIMS=new ConcurrentHashMap<>();
  public static void clearExtraClaim(BlockPos pos){
    EXTRA_CLAIMS.remove(pos.getX()+","+pos.getY()+","+pos.getZ());}
  public static boolean claimExtraDrop(BlockPos pos){
    String key=pos.getX()+","+pos.getY()+","+pos.getZ();
    long now=Lotus.tick;
    Long prev=EXTRA_CLAIMS.get(key);
    if(prev!=null&&now-prev<10)return false;
    EXTRA_CLAIMS.put(key,now);
    if(EXTRA_CLAIMS.size()>512)EXTRA_CLAIMS.clear();
    return true;
  }

  // ---------- attribute modifiers ----------
  public static void attr(LivingEntity e,Holder<Attribute> attribute,
      String id,double amount,AttributeModifier.Operation op){
    AttributeInstance inst=e.getAttribute(attribute);
    if(inst==null)return;
    Identifier key=Identifier.fromNamespaceAndPath("lotus",id);
    AttributeModifier cur=inst.getModifier(key);
    if(Math.abs(amount)<1e-9){
      if(cur!=null)inst.removeModifier(key);
      return;
    }
    if(cur!=null&&Math.abs(cur.amount()-amount)<1e-9&&cur.operation()==op)return;
    inst.addOrReplacePermanentModifier(new AttributeModifier(key,amount,op));
  }
  public static void attrPct(LivingEntity e,Holder<Attribute> attribute,
      String id,double percent){
    attr(e,attribute,id,percent/100.0,
      AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);}

  // ---------- items ----------
  /** Give via It.give (never creative-deleting Inventory.add);
   *  leftover drops at the player. Returns leftover count. */
  public static int giveOrDrop(ServerPlayer p,ItemStack stack){
    if(stack==null||stack.isEmpty())return 0;
    ItemStack left=stack.copy();
    It.give(p,left);
    if(!left.isEmpty()){
      ItemEntity e=new ItemEntity(p.level(),p.getX(),p.getY()+0.5,p.getZ(),left);
      e.setDefaultPickUpDelay();
      p.level().addFreshEntity(e);
      return left.getCount();
    }
    return 0;
  }
  public static String idOf(ItemStack st){return It.idOf(st);}
  public static String blockId(BlockState state){
    Identifier k=BuiltInRegistries.BLOCK.getKey(state.getBlock());
    return k==null?"minecraft:air":k.toString();}
  public static String entityId(Entity e){
    Identifier k=BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
    return k==null?"minecraft:unknown":k.toString();}
  /** Plain clone-safe drop: no name/lore/tags/enchants/damage. */
  public static boolean duplicable(ItemStack st){
    if(st==null||st.isEmpty())return false;
    if(It.tag(st,"enchants")!=null||It.tag(st,"shop_bought")!=null
        ||It.tag(st,"crate_key")!=null)return false;
    if(st.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME)!=null)
      return false;
    var ench=st.get(net.minecraft.core.component.DataComponents.ENCHANTMENTS);
    if(ench!=null&&!ench.isEmpty())return false;
    if(st.isDamageableItem()&&st.getDamageValue()>0)return false;
    return true;
  }

  // ---------- claim/lobby interaction policy ----------
  private static final Map<UUID,Long> DENY_MSG=new ConcurrentHashMap<>();
  public static void denyMsg(ServerPlayer p,BlockPos pos){
    long now=System.currentTimeMillis();
    if(now-DENY_MSG.getOrDefault(p.getUUID(),0L)<1000)return;
    DENY_MSG.put(p.getUUID(),now);
    Lotus.msg(p,Lotus.denyText(p,pos));}
  /** Right-click block: denied in protected area for non-trusted,
   *  except eating/drinking (consumable in hand). Covers place
   *  (target+face), containers, doors, buttons, buckets, fire. */
  public static boolean useBlockDenied(ServerPlayer p,
      net.minecraft.world.phys.BlockHitResult hit){
    BlockPos pos=hit.getBlockPos();
    BlockPos place=pos.relative(hit.getDirection());
    boolean targetOk=Lotus.canModify(p,pos);
    boolean placeOk=Lotus.canModify(p,place);
    if(targetOk&&placeOk)return false;
    ItemStack held=p.getMainHandItem();
    // Eating/drinking while aiming at a protected block still works
    // when the block itself is not being opened/placed against.
    if(held.get(net.minecraft.core.component.DataComponents.CONSUMABLE)!=null
        &&!(held.getItem() instanceof net.minecraft.world.item.BlockItem))
      return false;
    // Placing from outside into a claim, or any use inside: denied.
    // A plain right-click on a non-interactive block with an empty
    // hand does nothing in vanilla, so let it pass silently.
    boolean interactable=((ServerLevel)p.level()).getBlockEntity(pos)!=null
      ||isInteractable(((ServerLevel)p.level()).getBlockState(pos));
    if(!targetOk&&(interactable||!held.isEmpty())){denyMsg(p,pos);return true;}
    if(!placeOk&&held.getItem() instanceof net.minecraft.world.item.BlockItem){
      denyMsg(p,place);return true;}
    if(!targetOk&&!held.isEmpty()){denyMsg(p,pos);return true;}
    return false;}
  static boolean isInteractable(BlockState state){
    String id=blockId(state);
    return id.contains("door")||id.contains("gate")||id.contains("button")
      ||id.contains("lever")||id.contains("bed")||id.contains("anvil")
      ||id.contains("table")||id.contains("furnace")||id.contains("chest")
      ||id.contains("barrel")||id.contains("shulker")||id.contains("hopper")
      ||id.contains("dispenser")||id.contains("dropper")||id.contains("brewing")
      ||id.contains("grindstone")||id.contains("stonecutter")||id.contains("loom")
      ||id.contains("cartography")||id.contains("smithing")||id.contains("enchanting")
      ||id.contains("beacon")||id.contains("note_block")||id.contains("jukebox")
      ||id.contains("cake")||id.contains("sign")||id.contains("trapdoor");}
  /** Attack/use entity in protected area: denied for non-trusted.
   *  Own pet always allowed. */
  public static boolean entityDenied(ServerPlayer p,Entity e){
    if(e==null||e==p)return false;
    if(e.entityTags().contains("lotus_owner_"+p.getUUID()))return false;
    if(Lotus.canModify(p,e.blockPosition()))return false;
    denyMsg(p,e.blockPosition());return true;}

  // ---------- block break pipeline ----------
  /** Telekinesis manual break. Returns true when handled (loader
   *  must cancel the vanilla break). Block-entity and multi-part
   *  blocks fall back to vanilla drops + magnet. */
  public static boolean tryTelekinesisBreak(ServerPlayer p,BlockState state,
      BlockPos pos,BlockEntity be){
    if(p.isCreative()||p.isSpectator()||be!=null)return false;
    if(!Lotus.canModify(p,pos))return false;
    boolean tele=false;
    for(Lotus.Module m:Lotus.MODULES)
      try{if(m.telekinesisOn(p)){tele=true;break;}}catch(Throwable ignored){}
    if(!tele)return false;
    for(var prop:state.getProperties()){
      String n=prop.getName();
      if(n.equals("half")||n.equals("part"))return false;
    }
    ServerLevel level=(ServerLevel)p.level();
    ItemStack tool=p.getMainHandItem();
    clearExtraClaim(pos);
    List<ItemStack> drops=new ArrayList<>(
      Block.getDrops(state,level,pos,null,p,tool));
    Lotus.blockDrops(p,state,pos.immutable(),drops,true);
    // Remove first so replenish/neighbors see the broken state.
    level.setBlock(pos,Blocks.AIR.defaultBlockState(),3);
    state.getBlock().destroy(level,pos,state);
    spawnAfterBreak(state,level,pos,tool);
    try{p.awardStat(net.minecraft.stats.Stats.BLOCK_MINED.get(state.getBlock()));}
    catch(Throwable ignored){}
    if(!tool.isEmpty()&&state.getDestroySpeed(level,pos)>0)
      tool.hurtAndBreak(1,p,EquipmentSlot.MAINHAND);
    for(ItemStack d:drops)giveOrDrop(p,d);
    Lotus.blockBreakEx(p,state,pos.immutable(),true);
    return true;
  }
  private static void spawnAfterBreak(BlockState state,ServerLevel level,
      BlockPos pos,ItemStack tool){
    // Vanilla ore XP (silk-touch aware) lives in protected
    // spawnAfterBreak; call it reflectively, both 26.3/26.4.1.
    try{
      Method m=state.getBlock().getClass().getDeclaredMethod(
        "spawnAfterBreak",BlockState.class,ServerLevel.class,BlockPos.class,
        ItemStack.class,boolean.class);
      m.setAccessible(true);
      m.invoke(state.getBlock(),state,level,pos,tool,true);
    }catch(Throwable ignored){}
  }
  /** Vanilla-path break: notify modules now, scan drops in 2 ticks
   *  (drops exist by then on both loaders; pickup delay is 10). */
  public static void vanillaBreak(ServerPlayer p,BlockState state,BlockPos pos){
    BlockPos at=pos.immutable();
    clearExtraClaim(at);
    Lotus.blockBreakEx(p,state,at,false);
    ServerLevel level=(ServerLevel)p.level();
    Lotus.later(2,()->{
      List<ItemEntity> found=scanItems(level,Vec3.atCenterOf(at),1.6);
      if(!found.isEmpty())Lotus.blockDropEntities(p,state,at,found);
    });
  }
  public static List<ItemEntity> scanItems(ServerLevel level,Vec3 center,double r){
    List<ItemEntity> out=new ArrayList<>();
    for(Entity e:level.getEntities((Entity)null,
        new AABB(center.x-r,center.y-r,center.z-r,center.x+r,center.y+r,center.z+r),
        x->x instanceof ItemEntity&&x.isAlive())){
      if(e.position().distanceToSqr(center)<=r*r)out.add((ItemEntity)e);
    }
    return out;
  }
  /** Kill pipeline: notify now, scan mob drops next tick. */
  public static void kill(ServerPlayer killer,LivingEntity victim){
    String id=entityId(victim);
    Lotus.kill(killer,id);
    Lotus.killEx(killer,victim);
    ServerLevel level=(ServerLevel)victim.level();
    Vec3 at=victim.position();
    Lotus.later(1,()->{
      List<ItemEntity> found=scanItems(level,at,2.6);
      if(!found.isEmpty())Lotus.killDrops(killer,victim,found);
    });
  }

  // ---------- vanilla XP watch ----------
  // No XP-gain event on Fabric: watch total points per player each
  // tick. Modules add bonus points by scope (all/kill/ore/catch);
  // self-grants are folded into the baseline so they never recurse.
  private static final Map<UUID,Long> XP_BASE=new ConcurrentHashMap<>();
  private static final Map<UUID,Map<String,Long>> XP_SCOPES=new ConcurrentHashMap<>();
  public static void markXpScope(ServerPlayer p,String scope,long ticks){
    XP_SCOPES.computeIfAbsent(p.getUUID(),k->new ConcurrentHashMap<>())
      .put(scope,Lotus.tick+ticks);
  }
  public static boolean xpScope(ServerPlayer p,String scope){
    Map<String,Long> m=XP_SCOPES.get(p.getUUID());
    if(m==null)return false;
    Long until=m.get(scope);
    return until!=null&&Lotus.tick<=until;
  }
  public static long xpPoints(ServerPlayer p){
    long total=0;int lvl=p.experienceLevel;
    // Vanilla curve (same as PerkMath.totalXpForLevel).
    if(lvl<=16)total=(long)lvl*lvl+6L*lvl;
    else if(lvl<=31)total=(long)(2.5*lvl*lvl-40.5*lvl+360);
    else total=(long)(4.5*lvl*lvl-162.5*lvl+2220);
    total+=Math.round(p.experienceProgress*p.getXpNeededForNextLevel());
    return total;
  }
  public static void resetXpWatch(ServerPlayer p){
    XP_BASE.put(p.getUUID(),xpPoints(p));}
  // Exact-grant suppression (enchant-remove XP refund): the refund
  // grant re-enters xpTick as a "gain" next tick, and every XP
  // booster (Shop xp_boost, Enchants Wisdom/Experience, Skills
  // Enchanting/Fishing/Mining buffs) would amplify it past the
  // exact amount the lore promised (buy/remove loop). Recorded
  // centrally here so the gain handed to ALL modules excludes the
  // refund points. Amount-based: real XP gained the same tick
  // still boosts. Entries expire after 3 ticks (gain folded into
  // the baseline, e.g. creative or a same-tick XP spend).
  private static final Map<UUID,long[]> XP_EXACT=new ConcurrentHashMap<>();
  /** Record exact XP points about to be granted; never boosted. */
  public static void suppressXpBoost(UUID id,long points){
    suppressXpBoost(XP_EXACT,id,points,Lotus.tick);}
  static void suppressXpBoost(Map<UUID,long[]> map,UUID id,
      long points,long nowTick){
    if(points<=0)return;
    map.compute(id,(k,a)->a==null||nowTick-a[1]>3
      ?new long[]{points,nowTick}
      :new long[]{a[0]+points,nowTick});}
  /** Boostable part of a gain, exact points removed; consumes entry. */
  static long boostableGain(Map<UUID,long[]> map,UUID id,
      long amount,long nowTick){
    long[] e=map.remove(id);
    if(e==null||nowTick-e[1]>3)return amount;
    return Math.max(0,amount-e[0]);}
  static void xpTick(MinecraftServer server){
    if(Lotus.tick%200==0)XP_EXACT.values()
      .removeIf(e->Lotus.tick-e[1]>3);
    for(ServerPlayer p:server.getPlayerList().getPlayers()){
      long now=xpPoints(p);
      Long base=XP_BASE.put(p.getUUID(),now);
      if(base==null||now<=base||p.isCreative()||p.isSpectator())continue;
      long gained=now-base;
      long boostable=boostableGain(XP_EXACT,p.getUUID(),gained,Lotus.tick);
      if(boostable<=0)continue;
      long running=boostable;
      for(Lotus.Module m:Lotus.byPhase()){
        try{
          long bonus=m.onXpGain(p,running);
          if(bonus>0)running+=bonus;
        }catch(Throwable ignored){}
      }
      long bonus=running-boostable;
      if(bonus>0){
        // Experience/Wisdom ceiling: 20,000 XP per event.
        if(running>20000)bonus=Math.max(0,20000-boostable);
        if(bonus>0){
          p.giveExperiencePoints((int)Math.min(Integer.MAX_VALUE,bonus));
          XP_BASE.put(p.getUUID(),xpPoints(p));
        }
      }
    }
  }
  static void tick(MinecraftServer server){xpTick(server);}
  public static void quit(ServerPlayer p){
    XP_BASE.remove(p.getUUID());XP_SCOPES.remove(p.getUUID());
    XP_EXACT.remove(p.getUUID());
    FALL_ORIGINAL.remove(p.getUUID());}
  /** Probabilistic rounding bonus: exact expected percent. */
  public static long bonusPoints(long amount,double percent){
    if(amount<=0||percent<=0)return 0;
    double exact=amount*percent/100.0;
    long whole=(long)Math.floor(exact);
    return whole+(RNG.nextDouble()<exact-whole?1:0);
  }
  public static boolean roll(double percent){
    return percent>0&&RNG.nextDouble()*100.0<percent;}
  public static List<LivingEntity> nearbyLiving(Entity center,double r){
    List<LivingEntity> out=new ArrayList<>();
    Vec3 at=center.position();
    for(Entity e:center.level().getEntities(center,
        new AABB(at.x-r,at.y-r,at.z-r,at.x+r,at.y+r,at.z+r),
        x->x instanceof LivingEntity&&x.isAlive())){
      if(e.position().distanceToSqr(at)<=r*r)out.add((LivingEntity)e);
    }
    return out;
  }
}
