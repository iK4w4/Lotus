package io.github.ik4w4.lotus.platform;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import java.nio.file.*; import java.util.*; import java.util.concurrent.*;
/** Common registry: modules register once, Fabric/NeoForge entrypoints drive it. */
public final class Lotus {
  private Lotus(){}
  public interface Module{
    String id();
    default void commands(CommandDispatcher<CommandSourceStack> d){}
    default void onStart(MinecraftServer s){}
    default void onTick(MinecraftServer s){}
    default void onJoin(ServerPlayer p){}
    default void onQuit(ServerPlayer p){}
    /** Return true if handled (vanilla chat suppressed). */
    default boolean onChat(ServerPlayer p,String message){return false;}
    /** Return false to suppress a vanilla system message (join/leave/death). */
    default boolean onGameMessage(MinecraftServer s,
        net.minecraft.network.chat.Component message,boolean overlay){return true;}
    default void onBlockBreak(ServerPlayer p,String blockId){}
    default void onKill(ServerPlayer p,String entityId){}
    default void onDeath(ServerPlayer p){}
    // --- effect pipeline (part 1: perks/buffs/enchants/tele/magnet) ---
    /** Dispatch order: shop 0, enchants 1, skills 3, others 5. */
    default int phase(){return 5;}
    default void onDamage(Fx.Dmg d){}
    default void onAfterDamage(LivingEntity victim,DamageSource source,
        float base,float taken,boolean blocked){}
    /** Return false to cancel death (Second Wind). Keeper snapshots here. */
    default boolean onDeathGate(ServerPlayer p,DamageSource source){return true;}
    default void onRespawn(ServerPlayer p){}
    /** After a break (manual telekinesis or vanilla). */
    default void onBlockBreakEx(ServerPlayer p,BlockState state,BlockPos pos,
        boolean telekinesis){}
    /** Telekinesis path: append extra stacks before giving. */
    default void onBlockDrops(ServerPlayer p,BlockState state,BlockPos pos,
        List<ItemStack> drops){}
    /** Vanilla path: drop entities found at the broken block. */
    default void onBlockDropEntities(ServerPlayer p,BlockState state,
        BlockPos pos,List<ItemEntity> drops){}
    default void onKillEx(ServerPlayer killer,LivingEntity victim){}
    /** Any non-player death, killer or not (boss reward tie). */
    default void onEntityDeath(LivingEntity victim,DamageSource source){}
    /** Mob drop entities near the victim, phase order matters:
     *  looting duplicate, cooked transform, telekinesis collect. */
    default void onKillDrops(ServerPlayer killer,LivingEntity victim,
        List<ItemEntity> drops){}
    default void onBlockPlace(ServerPlayer p,BlockState state,BlockPos pos){}
    default void onBlockUse(ServerPlayer p,BlockHitResult hit){}
    /** Right-click entity (lobby NPCs). True = handled, cancel vanilla. */
    default boolean onEntityUse(ServerPlayer p,
        net.minecraft.world.entity.Entity e){return false;}
    /** Bonus vanilla XP points for a gain of amount (running total). */
    default long onXpGain(ServerPlayer p,long amount){return 0;}
    default boolean telekinesisOn(ServerPlayer p){return false;}
    // --- claim/lobby protection (part 2) ---
    /** False = this player may not break/place/interact/attack here. */
    default boolean canModify(ServerPlayer p,String dim,BlockPos pos){return true;}
    /** Action-aware variant: break/place/interact/bucket/pvp/
     *  mob-damage. Default falls back to canModify. */
    default boolean canModify(ServerPlayer p,String dim,BlockPos pos,
        String action){return canModify(p,dim,pos);}
    /** True = protected from explosion/piston/hopper (no player). */
    default boolean isProtected(String dim,BlockPos pos){return false;}
    /** Protection identity: "lobby", "claim:<ownerUuid>" or null.
     *  Cross-boundary piston/hopper moves compare keys. */
    default String protectionKey(String dim,BlockPos pos){return null;}
    default String denyText(ServerPlayer p,BlockPos pos){return null;}
    // --- lobby/claim environment toggles (Paper WorldListeners) ---
    /** True = fluid/fire may not flow/spread from->to. */
    default boolean flowBlocked(net.minecraft.world.level.Level lvl,
        BlockPos from,BlockPos to,String kind){return false;}
    /** True = fire may not ignite/burn the block at pos. */
    default boolean fireBlockedAt(net.minecraft.world.level.Level lvl,
        BlockPos pos){return false;}
    /** True = a mob may not spawn at pos (Lotus-tagged custom
     *  entities are exempted by the caller, Paper CUSTOM). */
    default boolean mobSpawnBlocked(net.minecraft.world.level.Level lvl,
        BlockPos pos){return false;}
    /** True = player may not toss items here (lobby item-drop). */
    default boolean itemDropBlocked(ServerPlayer p){return false;}
    /** True = player may not pick up items at pos. */
    default boolean itemPickupBlocked(ServerPlayer p,BlockPos pos){
      return false;}
  }
  /** First module denial wins; op bypass is the module's call. */
  public static boolean canModify(ServerPlayer p,BlockPos pos){
    if(p==null||pos==null)return true;
    String dim=p.level().dimension().identifier().toString();
    for(Module m:MODULES)try{if(!m.canModify(p,dim,pos))return false;}
    catch(Throwable ignored){}
    return true;}
  public static boolean canModify(ServerPlayer p,BlockPos pos,String action){
    if(p==null||pos==null)return true;
    String dim=p.level().dimension().identifier().toString();
    for(Module m:MODULES)try{if(!m.canModify(p,dim,pos,action))return false;}
    catch(Throwable ignored){}
    return true;}
  /** NPC click dispatch: first module that handles it wins. */
  public static boolean entityUse(ServerPlayer p,
      net.minecraft.world.entity.Entity e){
    for(Module m:MODULES)try{if(m.onEntityUse(p,e))return true;}
    catch(Throwable ignored){}
    return false;}
  public static boolean isProtected(net.minecraft.world.level.Level lvl,BlockPos pos){
    return protectionKey(lvl,pos)!=null;}
  public static String protectionKey(net.minecraft.world.level.Level lvl,BlockPos pos){
    if(lvl==null||pos==null)return null;
    String dim=lvl.dimension().identifier().toString();
    for(Module m:MODULES)try{String k=m.protectionKey(dim,pos);
      if(k!=null)return k;}catch(Throwable ignored){}
    return null;}
  public static boolean flowBlocked(net.minecraft.world.level.Level lvl,
      BlockPos from,BlockPos to,String kind){
    if(lvl==null||from==null||to==null)return false;
    for(Module m:MODULES)try{if(m.flowBlocked(lvl,from,to,kind))return true;}
    catch(Throwable ignored){}
    return false;}
  public static boolean fireBlockedAt(net.minecraft.world.level.Level lvl,
      BlockPos pos){
    if(lvl==null||pos==null)return false;
    for(Module m:MODULES)try{if(m.fireBlockedAt(lvl,pos))return true;}
    catch(Throwable ignored){}
    return false;}
  public static boolean mobSpawnBlocked(net.minecraft.world.level.Level lvl,
      BlockPos pos){
    if(lvl==null||pos==null)return false;
    for(Module m:MODULES)try{if(m.mobSpawnBlocked(lvl,pos))return true;}
    catch(Throwable ignored){}
    return false;}
  public static boolean itemDropBlocked(ServerPlayer p){
    if(p==null)return false;
    for(Module m:MODULES)try{if(m.itemDropBlocked(p))return true;}
    catch(Throwable ignored){}
    return false;}
  public static boolean itemPickupBlocked(ServerPlayer p,BlockPos pos){
    if(p==null||pos==null)return false;
    for(Module m:MODULES)try{if(m.itemPickupBlocked(p,pos))return true;}
    catch(Throwable ignored){}
    return false;}
  public static String denyText(ServerPlayer p,BlockPos pos){
    for(Module m:MODULES)try{String t=m.denyText(p,pos);
      if(t!=null)return t;}catch(Throwable ignored){}
    return "&c✖ Protected area.";}
  /** Give coins with cap-clamp reporting. Returns applied amount. */
  public static long coins(ServerPlayer p,long amt,String label){
    if(p==null||amt<=0)return 0;
    long applied=Data.of(p.getUUID()).giveApplied(amt);
    if(applied<amt)msg(p,"&e⚠ Purse cap &6100T&e: &f"+label+" &epaid &6"
      +String.format(java.util.Locale.US,"%,d",applied)+"&e of &6"
      +String.format(java.util.Locale.US,"%,d",amt)+" Coins &7("
      +String.format(java.util.Locale.US,"%,d",amt-applied)+" clamped)");
    return applied;}
  public static final List<Module> MODULES=new CopyOnWriteArrayList<>();
  public static volatile MinecraftServer server;
  public static volatile String platform="unknown";
  static final Queue<Runnable> TASKS=new ConcurrentLinkedQueue<>();
  static final Map<Long,List<Runnable>> DELAYED=new ConcurrentHashMap<>();
  static volatile long tick;
  public static void register(Module m){MODULES.add(m);}
  public static boolean has(String id){return MODULES.stream().anyMatch(m->m.id().equals(id));}
  public static void init(Path dataDir,String plat){platform=plat;Cfg.init(dataDir);Data.init(dataDir.resolve("players"));}
  public static void start(MinecraftServer s){server=s;MODULES.forEach(m->m.onStart(s));}
  public static void stop(){Data.saveAll();}
  public static void tickAll(MinecraftServer s){server=s;tick++;
    Runnable r;while((r=TASKS.poll())!=null)try{r.run();}catch(Throwable ignored){}
    List<Runnable> d=DELAYED.remove(tick);if(d!=null)d.forEach(x->{try{x.run();}catch(Throwable ignored){}});
    try{Fx.tick(s);}catch(Throwable ignored){}
    for(Module m:MODULES)try{m.onTick(s);}catch(Throwable ignored){}}
  public static void later(long delayTicks,Runnable r){
    DELAYED.computeIfAbsent(tick+Math.max(1,delayTicks),k->new CopyOnWriteArrayList<>()).add(r);}
  static final Set<UUID> JOINED=ConcurrentHashMap.newKeySet();
  public static void join(ServerPlayer p){
    if(!JOINED.add(p.getUUID()))return; // JOIN can double-fire: welcome once
    MODULES.forEach(m->{try{m.onJoin(p);}catch(Throwable ignored){}});}
  public static void quit(ServerPlayer p){JOINED.remove(p.getUUID());
    Fx.quit(p);
    MODULES.forEach(m->{try{m.onQuit(p);}catch(Throwable ignored){}});}
  public static boolean chat(ServerPlayer p,String message){
    for(Module m:MODULES)try{if(m.onChat(p,message))return true;}catch(Throwable ignored){}
    return false;}
  public static boolean gameMessage(MinecraftServer s,
      net.minecraft.network.chat.Component message,boolean overlay){
    for(Module m:MODULES)try{if(!m.onGameMessage(s,message,overlay))return false;}
    catch(Throwable ignored){}
    return true;}
  public static void blockBreak(ServerPlayer p,String id){MODULES.forEach(m->{try{m.onBlockBreak(p,id);}catch(Throwable ignored){}});}
  public static void kill(ServerPlayer p,String id){MODULES.forEach(m->{try{m.onKill(p,id);}catch(Throwable ignored){}});}
  public static void death(ServerPlayer p){MODULES.forEach(m->{try{m.onDeath(p);}catch(Throwable ignored){}});}
  public static List<Module> byPhase(){
    List<Module> out=new ArrayList<>(MODULES);
    out.sort(Comparator.comparingInt(Module::phase));
    return out;}
  public static boolean deathGate(ServerPlayer p,DamageSource source){
    for(Module m:byPhase())try{if(!m.onDeathGate(p,source))return false;}
    catch(Throwable ignored){}
    return true;}
  public static void respawn(ServerPlayer p){
    Fx.resetXpWatch(p);
    MODULES.forEach(m->{try{m.onRespawn(p);}catch(Throwable ignored){}});}
  public static void blockBreakEx(ServerPlayer p,BlockState state,BlockPos pos,
      boolean telekinesis){
    blockBreak(p,Fx.blockId(state));
    for(Module m:byPhase())
      try{m.onBlockBreakEx(p,state,pos,telekinesis);}catch(Throwable ignored){}}
  public static void blockDrops(ServerPlayer p,BlockState state,BlockPos pos,
      List<ItemStack> drops,boolean telekinesis){
    for(Module m:byPhase())
      try{m.onBlockDrops(p,state,pos,drops);}catch(Throwable ignored){}}
  public static void blockDropEntities(ServerPlayer p,BlockState state,
      BlockPos pos,List<ItemEntity> drops){
    for(Module m:byPhase())
      try{m.onBlockDropEntities(p,state,pos,drops);}catch(Throwable ignored){}}
  public static void entityDeath(LivingEntity victim,DamageSource source){
    for(Module m:byPhase())
      try{m.onEntityDeath(victim,source);}catch(Throwable ignored){}}
  public static void killEx(ServerPlayer killer,LivingEntity victim){
    for(Module m:byPhase())
      try{m.onKillEx(killer,victim);}catch(Throwable ignored){}}
  public static void killDrops(ServerPlayer killer,LivingEntity victim,
      List<ItemEntity> drops){
    for(Module m:byPhase())
      try{m.onKillDrops(killer,victim,drops);}catch(Throwable ignored){}}
  public static void blockPlace(ServerPlayer p,BlockState state,BlockPos pos){
    for(Module m:byPhase())
      try{m.onBlockPlace(p,state,pos);}catch(Throwable ignored){}}
  public static void blockUse(ServerPlayer p,BlockHitResult hit){
    for(Module m:byPhase())
      try{m.onBlockUse(p,hit);}catch(Throwable ignored){}}
  public static void msg(ServerPlayer p,String s){p.sendSystemMessage(Txt.c(s));}
  public static void broadcast(String s){if(server!=null)
    server.getPlayerList().getPlayers().forEach(p->msg(p,s));}
  public static void broadcast(net.minecraft.network.chat.Component c){if(server!=null)
    server.getPlayerList().getPlayers().forEach(p->p.sendSystemMessage(c));}
  /** Case-insensitive player lookup. */
  public static ServerPlayer playerByName(String n){
    if(server==null||n==null)return null;
    for(ServerPlayer p:server.getPlayerList().getPlayers())
      if(p.getScoreboardName().equalsIgnoreCase(n))return p;
    return null;}
  public static boolean isOp(ServerPlayer p){return server!=null&&
    server.getPlayerList().isOp(p.nameAndId());}
}
