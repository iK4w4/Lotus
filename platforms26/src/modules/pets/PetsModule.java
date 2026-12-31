package io.github.ik4w4.lotus.modules.pets;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.ik4w4.lotus.pets.PetMath;
import io.github.ik4w4.lotus.platform.*;
import net.minecraft.commands.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.scores.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
/** LotusPets common port. Catalogue/prices from lotus-pets config.yml
 *  pets.list; cosmetic: invulnerable, no target, no pickup, goals
 *  + brain behaviours removed but AI ON (setNoAi(false)) so
 *  animation/physics tick naturally, velocity-driven follow every
 *  tick (shared PetMath controller, Paper parity): anchor right
 *  1.65 + forward 1.65 (2.33 blocks, 45deg bearing, anchor yaw
 *  smoothed 6deg/tick), ground kinds gravity ON + step jump +
 *  sit after owner still, flyer/axolotl hover on a filtered Y,
 *  teleport only past 14 / world change / stuck 60 ticks far /
 *  recall / spawn, missing/removed pet auto-resummons in onTick,
 *  nametag always-on by default (pets.name.visible=true).
 *  A pet can never wander/flee/water-seek: Lotus moves it only.
 *  KV: pet.owned (comma ids), pet.active, pet.noise, pet.particles.
 *  Interaction guards = Paper PetListeners/PetService exactly, via
 *  shared PetMath decisions: no direct interaction at all (bucket,
 *  leash, name tag, feed/breed, milk/shear, ride, sit, allay shard),
 *  owner included; damage to/by a pet cancelled per
 *  pets.invulnerable (default true) / pets.friendly-fire (false);
 *  death drops + XP cleared. Control is GUI + commands only. */
public final class PetsModule implements Lotus.Module {
  public String id(){return "lotuspets";}
  /** Guards run before every other module: a hit on/by a pet must
   *  not proc enchants/perks/skills, and pet death drops must be
   *  cleared before looting/telekinesis can collect them. */
  public int phase(){return -1;}
  static boolean isPet(Entity e){
    return e!=null&&e.entityTags().contains("lotus_pet");}
  static boolean invulnerable(){return Cfg.bool("pets.invulnerable",true);}
  static boolean friendlyFire(){return Cfg.bool("pets.friendly-fire",false);}
  /** Right-click pet: always handled/cancelled, owner included.
   *  Fabric UseEntityCallback + NeoForge EntityInteract both route
   *  here before claim checks, so bucket/leash/name-tag/feed/ride/
   *  sit/allay-shard can never reach vanilla. */
  public boolean onEntityUse(ServerPlayer p,Entity e){
    if(!isPet(e))return false;
    // Cosmetic only: owner right-click = hearts, on cooldown.
    // Vanilla interaction stays cancelled for everyone.
    if(e.entityTags().contains("lotus_owner_"+p.getUUID())){
      long now=System.currentTimeMillis();
      long cd=Math.max(0,Cfg.lng("pets.interact-cooldown-ms",1500));
      if(now-lastInteract.getOrDefault(p.getUUID(),0L)>=cd){
        lastInteract.put(p.getUUID(),now);
        p.level().sendParticles(ParticleTypes.HEART,
          e.getX(),e.getY()+0.8,e.getZ(),5,0.3,0.3,0.3,0.0);}}
    return PetMath.interactCancelled(true)
      ||PetMath.leashCancelled(true);}
  /** Damage to/by a pet, Paper attribution: direct player, player
   *  projectile, player-primed TNT, ender crystal (any), tameable
   *  owned by a player. */
  public void onDamage(Fx.Dmg d){
    Entity direct=d.source.getDirectEntity();
    Entity responsible=d.source.getEntity();
    boolean shooterIsPet=direct
        instanceof net.minecraft.world.entity.projectile.Projectile pr
        &&isPet(pr.getOwner());
    if(PetMath.damageByPetCancelled(isPet(direct)||isPet(responsible),
        shooterIsPet)){d.cancelled=true;return;}
    if(!isPet(d.victim))return;
    boolean playerCaused=responsible instanceof ServerPlayer
      ||direct instanceof ServerPlayer
      ||(direct instanceof net.minecraft.world.entity.projectile.Projectile pr2
          &&pr2.getOwner() instanceof ServerPlayer)
      ||(responsible instanceof net.minecraft.world.entity.projectile.Projectile pr3
          &&pr3.getOwner() instanceof ServerPlayer)
      ||(direct instanceof net.minecraft.world.entity.item.PrimedTnt tnt
          &&tnt.getOwner() instanceof ServerPlayer)
      ||(responsible instanceof net.minecraft.world.entity.item.PrimedTnt tnt2
          &&tnt2.getOwner() instanceof ServerPlayer)
      ||direct instanceof net.minecraft.world.entity.boss.enderdragon.EndCrystal
      ||responsible instanceof net.minecraft.world.entity.boss.enderdragon.EndCrystal
      ||(direct instanceof TamableAnimal tame
          &&tame.getOwner() instanceof ServerPlayer)
      ||(responsible instanceof TamableAnimal tame2
          &&tame2.getOwner() instanceof ServerPlayer);
    if(PetMath.damageToPetCancelled(invulnerable(),friendlyFire(),
        playerCaused))d.cancelled=true;}
  /** Pet death: no drops, no XP (Paper EntityDeathEvent clear).
   *  Player-kill drops are cleared in onKillDrops (phase -1, before
   *  looting/telekinesis); this delayed scan covers mob/environment
   *  kills and XP orbs on both loaders (NeoForge death event fires
   *  before drops spawn, Fabric after). Only fresh entities
   *  (tickCount<=3) within the kill-scan radius are removed, so
   *  older bystander items/XP are untouched. */
  public void onEntityDeath(LivingEntity victim,
      net.minecraft.world.damagesource.DamageSource source){
    if(!isPet(victim))return;
    var lvl=(ServerLevel)victim.level(); var at=victim.position();
    Lotus.later(1,()->{
      for(Entity e:lvl.getEntities((Entity)null,
          new net.minecraft.world.phys.AABB(at.x-2.6,at.y-2.6,at.z-2.6,
            at.x+2.6,at.y+2.6,at.z+2.6),
          x->(x instanceof net.minecraft.world.entity.item.ItemEntity
              ||x instanceof ExperienceOrb)&&x.isAlive())){
        if(e.tickCount<=3&&e.position().distanceToSqr(at)<=2.6*2.6)
          e.discard();}});}
  public void onKillDrops(ServerPlayer killer,LivingEntity victim,
      List<net.minecraft.world.entity.item.ItemEntity> drops){
    if(!isPet(victim))return;
    for(var drop:drops)drop.discard();
    drops.clear();}
  record Pet(String id,String name,EntityType<?> type,long price,String icon,String desc){}
  static final List<Pet> PETS=List.of(
    new Pet("wolf","&f&lWolf",EntityTypes.WOLF,3000,"bone","Loyal companion."),
    new Pet("cat","&e&lCat",EntityTypes.CAT,3000,"cod","Scares creepers."),
    new Pet("parrot","&a&lParrot",EntityTypes.PARROT,4000,"cookie","Colourful companion."),
    new Pet("fox","&6&lFox",EntityTypes.FOX,4000,"sweet_berries","Cute and sneaky."),
    new Pet("axolotl","&d&lAxolotl",EntityTypes.AXOLOTL,5000,"tropical_fish","Water companion."),
    new Pet("allay","&b&lAllay",EntityTypes.ALLAY,8000,"amethyst_shard","Flying companion."));
  static Pet pet(String id){for(Pet p:PETS)if(p.id().equals(id))return p;return null;}
  /** Base price: config pets.<id>.price override, else Paper default. */
  static long price(Pet pet){return Cfg.scaleShopPrice(
    Math.max(0,Math.min(1000000000000L,
    Cfg.lng("pets."+pet.id()+".price",pet.price()))));}
  final Map<UUID,Entity> live=new ConcurrentHashMap<>();
  final Map<UUID,Long> lastInteract=new ConcurrentHashMap<>();
  final Map<UUID,Long> respawnAt=new ConcurrentHashMap<>();
  final Map<UUID,String> respawnPet=new ConcurrentHashMap<>();
  /** Per-owner follow state (Paper parity): commanded velocity,
   *  smoothed anchor yaw, filtered owner Y, owner-still ticks,
   *  stuck ticks, pet + owner last positions, sitting flag.
   *  Cleaned up on dismiss/death/resummon. */
  static final class Follow{
    double vx,vy,vz;
    double anchorYaw;
    double filteredY;
    long stillTicks;
    long stuckTicks;
    double[] lastPos;
    double[] lastOwnerPos;
    double[] lastAnchor;
    long airborneTicks;
    boolean sitting;}
  final Map<UUID,Follow> follow=new ConcurrentHashMap<>();
  long ticks;
  Follow state(ServerPlayer p){
    return follow.computeIfAbsent(p.getUUID(),k->{
      Follow st=new Follow();
      st.anchorYaw=p.getYRot();
      st.filteredY=p.getY();
      return st;});}

  static Set<String> owned(Data d){
    Set<String> s=new LinkedHashSet<>();
    for(String e:d.get("pet.owned","").split(","))if(!e.isBlank())s.add(e.trim());
    return s;}
  static boolean toggle(Data d,String key){return d.getLong(key,key.equals("pet.noise")?0:1)!=0;}

  void spawn(ServerPlayer p,Pet pet){
    // Never spawn an unowned pet (stale active record).
    if(!owned(Data.of(p.getUUID())).contains(pet.id()))return;
    dismissEntity(p,false);
    ServerLevel lvl=p.level();
    Entity e=pet.type().create(lvl,EntitySpawnReason.COMMAND);
    if(e==null){Lotus.msg(p,"&c✖ Pet unavailable here.");return;}
    int kind=kindOf(pet);
    Follow st=state(p);
    double[] anchor=anchor(p,kind,st);
    e.setPos(anchor[0],anchor[1],anchor[2]);
    double spawnYaw=PetMath.yawTowards(p.getX()-anchor[0],
      p.getZ()-anchor[2]);
    e.setYRot((float)spawnYaw); e.setXRot(0);
    if(e instanceof LivingEntity le0){
      le0.setYHeadRot((float)spawnYaw);
      le0.setYBodyRot((float)spawnYaw);}
    e.setDeltaMovement(0,0,0); e.fallDistance=0;
    // Short plate (Paper parity): pet floats beside its owner,
    // owner name in the tag made it huge up close.
    e.setCustomName(Txt.c(Cfg.fill(
      Cfg.get("pets.name.format","&d{pet}"),
      "player",p.getScoreboardName(),"pet",Txt.strip(pet.name()),
      "name",Txt.strip(pet.name()))));
    e.setCustomNameVisible(Cfg.bool("pets.name.visible",true));
    e.setPermanentlyInvulnerable(invulnerable());
    e.setSilent(!toggle(Data.of(p.getUUID()),"pet.noise"));
    e.addTag("lotus_pet"); e.addTag("lotus_owner_"+p.getUUID());
    // Ground kinds fall/step like vanilla; flyer + axolotl hover.
    e.setNoGravity(kind!=PetMath.KIND_GROUND);
    if(e instanceof Mob mob){
      mob.setPersistenceRequired(); mob.setCanPickUpLoot(false);
      mob.setTarget(null); mob.removeAllGoals(g->true);
      // AI ON so animation/physics tick; no goals = no wander/
      // flee/hunt/water-seek, ever. Brain kinds (allay/axolotl)
      // need behaviours + memories cleared too, goals alone
      // would leave their brain driving movement/pickup.
      mob.setNoAi(false);
      mob.getNavigation().stop();
      if(mob.isLeashed())mob.dropLeash();}
    if(e instanceof LivingEntity le1){
      try{le1.getBrain().removeAllBehaviors();
        le1.getBrain().clearMemories();}catch(Exception ignored){}}
    if(e instanceof net.minecraft.world.entity.animal.Animal animal){
      animal.resetLove(); animal.setInLoveTime(0);} // no breeding (Paper setBreed(false))
    if(e instanceof TamableAnimal tame){tame.tame(p);tame.setOrderedToSit(false);}
    if(e instanceof net.minecraft.world.entity.animal.fox.Fox fox)
      fox.setSitting(false);
    if(e instanceof LivingEntity le){
      // Recall is not a heal (Paper parity): restore stored health.
      long stored=Data.of(p.getUUID()).getLong("pet.health."+pet.id(),0);
      le.setHealth((float)PetMath.restoredHealth(
        stored/1000.0,le.getMaxHealth()));}
    lvl.addFreshEntity(e);
    noPush(e);
    live.put(p.getUUID(),e);
    st.lastAnchor=anchor.clone();
    cue(lvl,anchor[0],anchor[1],anchor[2]);
    Data.of(p.getUUID()).set("pet.active",pet.id());}
  /** Soft teleport/spawn/recall cue: portal particles + quiet
   *  enderman-teleport sound at the destination. */
  static void cue(ServerLevel lvl,double x,double y,double z){
    try{
      lvl.sendParticles(ParticleTypes.PORTAL,x,y+0.5,z,
        12,0.3,0.4,0.3,0.02);
      lvl.playSound(null,x,y,z,
        net.minecraft.sounds.SoundEvents.ENDERMAN_TELEPORT,
        net.minecraft.sounds.SoundSource.NEUTRAL,0.35f,1.3f);
    }catch(Exception ignored){}}
  /** Sit/stand pose: wolf/cat via TamableAnimal, fox via its own
   *  setSitting (Fox is not a TamableAnimal). */
  static void sit(Entity e,boolean sit){
    if(e instanceof TamableAnimal tame)tame.setOrderedToSit(sit);
    else if(e instanceof net.minecraft.world.entity.animal.fox.Fox fox)
      fox.setSitting(sit);}
  /** Desired velocity + anchor velocity, re-capped at maxSpeed
   *  (PetMath.desiredVelocity caller contract). */
  static double[] feedForward(double[] des,double avx,double avy,
      double avz,double maxSpeed){
    double vx=des[0]+avx,vy=des[1]+avy,vz=des[2]+avz;
    double sp=Math.sqrt(vx*vx+vy*vy+vz*vz);
    if(sp>maxSpeed&&sp>0){
      double f=maxSpeed/sp; vx*=f; vy*=f; vz*=f;}
    return new double[]{vx,vy,vz};}
  /** Anchor beside owner (shared PetMath, Paper parity):
   *  right 1.65 + forward 1.65 from the smoothed anchor yaw.
   *  Solid wall at the anchor = mirrored left side, both sides
   *  walled = behind the owner. Separation keeps the target at
   *  least 1.6 blocks from the owner. Y: ground = ground scan
   *  (owner in water = filteredY-0.2), flyer = filteredY + hover
   *  1.05 + bob, axolotl = filteredY + swim-hover 0.9 on land /
   *  +0.1 in water, + bob. Filtered Y means an owner jump never
   *  yanks the pet up. */
  double[] anchor(ServerPlayer p,int kind,Follow st){
    double right=Cfg.dbl("pets.follow.right",1.65);
    double forward=Cfg.dbl("pets.follow.forward",1.65);
    double dist=Math.sqrt(right*right+forward*forward);
    // Candidate offsets: front-right, mirrored front-left, behind.
    double[][] cand={PetMath.anchorOffset(st.anchorYaw,right,forward),
      PetMath.anchorOffset(st.anchorYaw,-right,forward),
      PetMath.anchorOffset(st.anchorYaw,0,-dist)};
    double[] chosen=null;
    for(int i=0;i<cand.length;i++){
      double ax=p.getX()+cand[i][0],az=p.getZ()+cand[i][1];
      double ay=anchorY(p,kind,st,ax,az);
      chosen=new double[]{ax,ay,az};
      if(i==cand.length-1||!wallAt(p,kind,ax,ay,az))break;}
    double[] sep=PetMath.separationTarget(p.getX(),p.getZ(),
      chosen[0],chosen[2],1.6);
    return new double[]{sep[0],chosen[1],sep[1]};}
  double anchorY(ServerPlayer p,int kind,Follow st,
      double ax,double az){
    boolean inWater=p.isInWater();
    if(kind==PetMath.KIND_GROUND)
      return inWater?st.filteredY-0.2
        :groundY(p.level(),ax,p.getY(),az);
    double hover;
    if(kind==PetMath.KIND_SWIMMER)
      hover=inWater?0.1:Cfg.dbl("pets.follow.swim-hover",0.9);
    else hover=Cfg.dbl("pets.follow.hover",1.05);
    return st.filteredY+hover+PetMath.bobOffset(ticks,kind,
      Cfg.dbl("pets.follow.bob-amplitude",0.05),
      Cfg.lng("pets.follow.bob-period-ticks",60));}
  static boolean solidAt(ServerLevel lvl,double x,double y,double z){
    var pos=new net.minecraft.core.BlockPos(
      (int)Math.floor(x),(int)Math.floor(y),(int)Math.floor(z));
    return !lvl.getBlockState(pos).getCollisionShape(lvl,pos).isEmpty();}
  /** Wall = pet body space blocked at the anchor. Ground: feet
   *  AND head solid at owner level (a 1-block step is not a
   *  wall, the step jump climbs it). Hover kinds: solid where
   *  the body would hover. */
  static boolean wallAt(ServerPlayer p,int kind,
      double ax,double ay,double az){
    ServerLevel lvl=p.level();
    if(kind==PetMath.KIND_GROUND)
      return solidAt(lvl,ax,p.getY()+0.1,az)
        &&solidAt(lvl,ax,p.getY()+1.1,az);
    return solidAt(lvl,ax,ay+0.25,az);}
  /** Ground top clamped near ownerY: scan floor(ownerY) down to
   *  floor(ownerY)-3 only, so the pet stays within sight
   *  ([ownerY-2, ownerY+1]); hazard or void = ownerY rescue. */
  static double groundY(ServerLevel lvl,double x,double ownerY,double z){
    int bx=(int)Math.floor(x),bz=(int)Math.floor(z);
    for(int y=(int)Math.floor(ownerY);y>=(int)Math.floor(ownerY)-3;y--){
      var pos=new net.minecraft.core.BlockPos(bx,y,bz);
      var state=lvl.getBlockState(pos);
      String id=net.minecraft.core.registries.BuiltInRegistries.BLOCK
        .getKey(state.getBlock()).getPath();
      if(id.equals("lava")||id.equals("fire")||id.equals("soul_fire")
          ||id.equals("magma_block")||id.equals("cactus"))
        return ownerY;
      if(!state.getCollisionShape(lvl,pos).isEmpty())return y+1.0;}
    return ownerY;}
  static int kindOf(Pet pet){
    return pet.id().equals("axolotl")?PetMath.KIND_SWIMMER
      :pet.id().equals("parrot")||pet.id().equals("allay")
        ?PetMath.KIND_FLYER:PetMath.KIND_GROUND;}
  /** Collision NEVER team: pet never pushes / is pushed. */
  static void noPush(Entity e){
    if(Lotus.server==null||e==null)return;
    try{
      Scoreboard sb=Lotus.server.getScoreboard();
      PlayerTeam t=sb.getPlayerTeam("zzlotuspets");
      if(t==null)t=sb.addPlayerTeam("zzlotuspets");
      t.setCollisionRule(Team.CollisionRule.NEVER);
      t.setAllowFriendlyFire(false);
      if(!t.getPlayers().contains(e.getScoreboardName()))
        sb.addPlayerToTeam(e.getScoreboardName(),t);
    }catch(Exception ignored){}}
  static void clearNoPush(Entity e){
    if(Lotus.server==null||e==null)return;
    try{
      Scoreboard sb=Lotus.server.getScoreboard();
      PlayerTeam t=sb.getPlayerTeam("zzlotuspets");
      if(t!=null)sb.removePlayerFromTeam(e.getScoreboardName(),t);
    }catch(Exception ignored){}}
  void dismissEntity(ServerPlayer p,boolean clearActive){
    follow.remove(p.getUUID());
    Entity e=live.remove(p.getUUID());
    if(e instanceof LivingEntity le&&le.getHealth()>0){
      String active=Data.of(p.getUUID()).get("pet.active",null);
      if(active!=null)Data.of(p.getUUID()).setLong(
        "pet.health."+active,Math.round(le.getHealth()*1000));}
    if(e!=null){clearNoPush(e);if(!e.isRemoved())e.discard();}
    if(clearActive)Data.of(p.getUUID()).set("pet.active",null);}
  void call(ServerPlayer p,Pet pet){
    if(!gate(p))return;
    Data d=Data.of(p.getUUID());
    if(!owned(d).contains(pet.id())){
      Lotus.msg(p,"&c✖ "+pet.name()+" &cnot owned &7· &6"+fmt(price(pet))
        +" Coins &7in &e/lotus pets");return;}
    long left=pet.id().equals(respawnPet.get(p.getUUID()))
      ?PetMath.cooldownRemainingMs(
      respawnAt.getOrDefault(p.getUUID(),0L),System.currentTimeMillis()):0;
    if(left>0){Lotus.msg(p,"&e"+pet.name()+" &erecovering &7· &f"
      +PetMath.cooldownRemainingSeconds(respawnAt.get(p.getUUID()),
        System.currentTimeMillis())+"s");return;}
    spawn(p,pet);
    if(live.containsKey(p.getUUID()))Gui.sound(p,"click");
    Lotus.msg(p,"&a✔ "+pet.name()+" &acalled");}
  /** Bring the active pet back into sight: teleport the live
   *  entity to the front-right anchor facing the owner, or
   *  resummon it if the entity is missing/removed. */
  void recall(ServerPlayer p){
    if(!gate(p))return;
    String active=Data.of(p.getUUID()).get("pet.active",null);
    Pet pet=active==null?null:pet(active);
    if(pet==null){Lotus.msg(p,"&eNo pet out.");return;}
    Entity e=live.get(p.getUUID());
    if(e!=null&&!e.isRemoved()&&e.isAlive()){
      Follow st=state(p);
      st.anchorYaw=p.getYRot(); st.filteredY=p.getY();
      st.vx=st.vy=st.vz=0; st.stuckTicks=0; st.sitting=false;
      sit(e,false);
      double[] a=anchor(p,kindOf(pet),st);
      double yaw=PetMath.yawTowards(p.getX()-a[0],p.getZ()-a[2]);
      e.teleportTo(p.level(),a[0],a[1],a[2],Set.of(),
        (float)yaw,0,false);
      e.setDeltaMovement(0,0,0); e.fallDistance=0;
      if(e instanceof LivingEntity le){
        le.setYHeadRot((float)yaw); le.setYBodyRot((float)yaw);}
      st.lastPos=new double[]{a[0],a[1],a[2]};
      st.lastAnchor=a.clone();
      cue(p.level(),a[0],a[1],a[2]);}
    else{
      // Missing entity: resummon, death cooldown still gates
      // (Paper recall -> callPet checks it; no bypass).
      long left=pet.id().equals(respawnPet.get(p.getUUID()))
        ?PetMath.cooldownRemainingMs(
        respawnAt.getOrDefault(p.getUUID(),0L),
        System.currentTimeMillis()):0;
      if(left>0){Lotus.msg(p,"&e"+pet.name()+" &erecovering &7· &f"
        +PetMath.cooldownRemainingSeconds(respawnAt.get(p.getUUID()),
          System.currentTimeMillis())+"s");return;}
      spawn(p,pet);}
    if(live.containsKey(p.getUUID())){Gui.sound(p,"click");
      Lotus.msg(p,"&a✔ "+pet.name()+" &arecalled");}}
  void buy(ServerPlayer p,Pet pet){
    if(!gate(p))return;
    Data d=Data.of(p.getUUID());
    if(owned(d).contains(pet.id())){call(p,pet);return;}
    if(price(pet)>0&&!d.take(price(pet))){Lotus.msg(p,"&c✖ Need &6"+fmt(price(pet))
      +" Coins&c, have &6"+fmt(d.coins()));return;}
    Set<String> o=owned(d); o.add(pet.id());
    d.set("pet.owned",String.join(",",o));
    Lotus.msg(p,"&a✔ "+pet.name()+" &7· &c-"+fmt(price(pet))+" Coins &7· Bal &6"+fmt(d.coins()));
    spawn(p,pet);
    if(live.containsKey(p.getUUID()))Gui.sound(p,"buy");}

  static String fmt(long v){return String.format(Locale.US,"%,d",v);}
  boolean gate(ServerPlayer p){
    if(!Perm.require(p,Perm.PETS_USE))return false;
    if(!Cfg.feat("pets")){Lotus.msg(p,Cfg.msg("feature-disabled"));return false;}
    return true;}
  void openGui(ServerPlayer p){
    if(!gate(p))return;
    Data d=Data.of(p.getUUID()); Set<String> o=owned(d);
    String active=d.get("pet.active","");
    Pet activePet=active.isEmpty()?null:pet(active);
    Gui gui=new Gui(6,"&d&l✦ PETS ✦").key("pets").label("Pets").reopen(()->openGui(p));
    gui.frame("bone","&d&l✦ PETS ✦",
      "&7Owned: &a"+o.size()+"&7/&f"+PETS.size()
        +" &f· &7Active: &f"
        +(activePet!=null?Txt.strip(activePet.name()):"none"));
    gui.back("Menu",()->{if(Lotus.has("lotuscore"))io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(p);else p.closeContainer();});
    int[] slots={20,22,24,29,31,33};
    Map<Integer,Pet> bySlot=new HashMap<>();
    for(int i=0;i<PETS.size()&&i<slots.length;i++){
      Pet pet=PETS.get(i); bySlot.put(slots[i],pet);
      boolean own=o.contains(pet.id()), act=pet.id().equals(active);
      String priceLine=own?(act?"&a✔ ACTIVE":"&a✔ OWNED")
        :"&7Price &6"+fmt(price(pet))+" Coins";
      String needLine=!own&&d.coins()<price(pet)
        ?"&cNeed &6"+fmt(price(pet)-d.coins())+" &cmore":null;
      gui.set(slots[i],It.make(pet.icon(),1,pet.name()+(act?" &a✔":""),
        needLine==null?new String[]{"&7"+pet.desc(),
          "&7Cosmetic pet · follows you",priceLine,
          act?"&e▶ Click to dismiss":own?"&e▶ Click to call":"&e▶ Click to buy"}
        :new String[]{"&7"+pet.desc(),
          "&7Cosmetic pet · follows you",priceLine,needLine,
          "&e▶ Click to buy"}));}
    java.util.OptionalLong nextPrice=PETS.stream()
      .filter(x->!o.contains(x.id())).mapToLong(x->price(x)).min();
    gui.set(49,It.make("book",1,"&e&lLegend",
      "&7One active pet at a time",
      "&7Owned value &6"+fmt(PETS.stream().filter(x->o.contains(x.id()))
        .mapToLong(x->price(x)).sum())+" Coins",
      nextPrice.isPresent()?"&7Next pet &6"+fmt(nextPrice.getAsLong())+" Coins"
        :"&a✔ Collection complete",
      "&eLeft: &7buy / call / dismiss",
      "&e/lotus pets recall &7brings back"));
    gui.set(47,It.make("note_block",1,
      "&d&lPet Noise: "+(toggle(d,"pet.noise")?"&aON":"&cOFF"),
      "&e▶ Click to turn "+(toggle(d,"pet.noise")?"off":"on")));
    gui.set(51,It.make("firework_rocket",1,
      "&d&lPet Particles: "+(toggle(d,"pet.particles")?"&aON":"&cOFF"),
      "&e▶ Click to turn "+(toggle(d,"pet.particles")?"off":"on")));
    gui.onClick((pl,slot,shift,right)->{
      if(shift||right)return; // lore promises left-click only
      if(!gate(pl))return;
      if(slot==45){if(Lotus.has("lotuscore"))
          io.github.ik4w4.lotus.modules.core.CoreModule.openMenu(pl);
        else pl.closeContainer();return;}
      if(slot==47){flip(pl,"pet.noise");openGui(pl);return;}
      if(slot==51){flip(pl,"pet.particles");openGui(pl);return;}
      Pet pet=bySlot.get(slot); if(pet==null)return;
      Data dd=Data.of(pl.getUUID());
      if(pet.id().equals(dd.get("pet.active",""))){
        dismissEntity(pl,true);
        Lotus.msg(pl,"&e✔ "+pet.name()+" &edismissed");}
      else if(owned(dd).contains(pet.id()))call(pl,pet);
      else buy(pl,pet);
      openGui(pl);});
    gui.open(p);}
  void flip(ServerPlayer p,String key){
    Data d=Data.of(p.getUUID());
    boolean on=!toggle(d,key); d.setLong(key,on?1:0);
    if(key.equals("pet.noise")){
      Entity e=live.get(p.getUUID()); if(e!=null)e.setSilent(!on);
      Lotus.msg(p,(on?"&a✔ Noise &aON":"&a✔ Noise &cOFF")
        +" &7· Particles "+(toggle(d,"pet.particles")?"&aON":"&cOFF"));}
    else Lotus.msg(p,"&a✔ Noise "+(toggle(d,"pet.noise")?"&aON":"&cOFF")
      +" &7· Particles "+(on?"&aON":"&cOFF"));}

  public void onJoin(ServerPlayer p){
    if(!Cfg.feat("pets"))return;
    String active=Data.of(p.getUUID()).get("pet.active",null);
    if(active!=null&&active.equals(respawnPet.get(p.getUUID()))
        &&PetMath.cooldownRemainingMs(respawnAt.getOrDefault(p.getUUID(),0L),
        System.currentTimeMillis())>0)return; // tick respawns at expiry
    Pet pet=active==null?null:pet(active);
    if(pet!=null)Lotus.later(20,()->{if(!p.hasDisconnected())spawn(p,pet);});}
  public void onDeath(ServerPlayer p){dismissEntity(p,false);} // respawn on tick
  public void onQuit(ServerPlayer p){dismissEntity(p,false);Gui.clearNav(p);}
  public void onTick(MinecraftServer s){
    ticks++;
    for(ServerPlayer p:s.getPlayerList().getPlayers()){
      if(!Cfg.feat("pets")){if(live.containsKey(p.getUUID()))
        dismissEntity(p,false);continue;}
      Data d=Data.of(p.getUUID());
      String active=d.get("pet.active",null);
      if(active==null)continue;
      Pet pet=pet(active); if(pet==null)continue;
      Entity e=live.get(p.getUUID());
      if(e==null||e.isRemoved()||!e.isAlive()){
        if(e!=null&&!e.isAlive()&&!e.isRemoved()){
          respawnAt.put(p.getUUID(),System.currentTimeMillis()+60_000);
          respawnPet.put(p.getUUID(),pet.id());
          d.setLong("pet.health."+pet.id(),0); // respawn = full
          live.remove(p.getUUID()); follow.remove(p.getUUID());
          clearNoPush(e);
          Lotus.msg(p,"&c✖ "+pet.name()+" &cdown &7· respawn &f60s");continue;}
        if((!pet.id().equals(respawnPet.get(p.getUUID()))
            ||PetMath.cooldownRemainingMs(respawnAt.getOrDefault(p.getUUID(),0L),
            System.currentTimeMillis())==0)&&ticks%20==0){
          respawnPet.remove(p.getUUID());respawnAt.remove(p.getUUID());
          spawn(p,pet);}
        continue;}
      if(ticks%20==0){noPush(e);
        e.setPermanentlyInvulnerable(invulnerable());
        if(e instanceof Mob mob){mob.setNoAi(false);
          mob.setTarget(null); mob.getNavigation().stop();
          if(mob.isLeashed())mob.dropLeash();}
        if(e instanceof LivingEntity le2){
          try{le2.getBrain().removeAllBehaviors();
            le2.getBrain().clearMemories();}catch(Exception ignored){}}}
      int kind=kindOf(pet);
      Follow st=state(p);
      boolean petInWater=e.isInWater();
      // Ground: gravity ON (off only while swimming). Flyer and
      // axolotl: gravity OFF, controller holds hover height.
      boolean noGrav=kind!=PetMath.KIND_GROUND||petInWater;
      if(e.isNoGravity()!=noGrav)e.setNoGravity(noGrav);
      e.fallDistance=0; // cosmetic: never fall-damage a pet
      if(!Cfg.bool("pets.follow.enabled",true)){
        double vy=kind==PetMath.KIND_GROUND&&!petInWater
          ?e.getDeltaMovement().y:0;
        e.setDeltaMovement(0,vy,0); st.vx=st.vz=0; st.vy=vy;
        continue;}
      // Owner-still tracking (sit timer + stand on move).
      double ownerSpeed=0;
      if(st.lastOwnerPos!=null&&e.level()==p.level()){
        double odx=p.getX()-st.lastOwnerPos[0],
          odz=p.getZ()-st.lastOwnerPos[2];
        ownerSpeed=Math.sqrt(odx*odx+odz*odz);}
      boolean ownerFlying=p.getAbilities().flying||p.isFallFlying();
      if(ownerSpeed>0.02||ownerFlying)st.stillTicks=0;
      else st.stillTicks++;
      st.lastOwnerPos=new double[]{p.getX(),p.getY(),p.getZ()};
      // Smoothed anchor yaw (max 6deg/tick) + filtered owner Y:
      // the anchor swings gently and an owner jump never yanks
      // the pet up. Filter rate doubles while flying/gliding.
      st.anchorYaw=PetMath.anchorYawStep(st.anchorYaw,p.getYRot(),
        Cfg.dbl("pets.follow.anchor-turn-speed",6.0));
      // Hold filtered Y through a brief owner jump arc so the
      // hover target barely moves; a long fall resumes it.
      if(!p.onGround()&&!ownerFlying&&!p.isInWater())
        st.airborneTicks++;
      else st.airborneTicks=0;
      if(st.airborneTicks==0||st.airborneTicks>20)
        st.filteredY=PetMath.filterY(st.filteredY,p.getY(),
          Cfg.dbl("pets.follow.y-filter",0.04),
          ownerFlying?0.06:0.03);
      double[] a=anchor(p,kind,st);
      // Anchor velocity feed-forward (PetMath contract): added
      // to desired velocity and re-capped, so a sprinting owner
      // leaves no steady-state speed/gain lag behind.
      double avx=0,avy=0,avz=0;
      if(st.lastAnchor!=null&&e.level()==p.level()){
        avx=a[0]-st.lastAnchor[0]; avy=a[1]-st.lastAnchor[1];
        avz=a[2]-st.lastAnchor[2];}
      st.lastAnchor=a.clone();
      double dx=a[0]-e.getX(),dy=a[1]-e.getY(),dz=a[2]-e.getZ();
      double horiz=Math.sqrt(dx*dx+dz*dz);
      double dist3=Math.sqrt(dx*dx+dy*dy+dz*dz);
      // Ground distance is horizontal: a flying owner high above
      // must not teleport-loop a ground pet into the sky.
      double dist=kind==PetMath.KIND_GROUND&&!petInWater
        ?horiz:dist3;
      double moved=Double.MAX_VALUE;
      if(st.lastPos!=null&&e.level()==p.level()){
        double mdx=e.getX()-st.lastPos[0],
          mdy=e.getY()-st.lastPos[1],mdz=e.getZ()-st.lastPos[2];
        moved=Math.sqrt(mdx*mdx+mdy*mdy+mdz*mdz);}
      if(dist>5&&moved<0.02)st.stuckTicks++;
      else st.stuckTicks=0;
      // Teleport ONLY far / world change / stuck 60 ticks far.
      if(e.level()!=p.level()||PetMath.teleportNeeded(dist,
            Cfg.dbl("pets.follow.teleport-distance",14.0))
          ||(st.stuckTicks>=60&&dist>5)){
        st.sitting=false; sit(e,false);
        st.anchorYaw=p.getYRot(); st.filteredY=p.getY();
        a=anchor(p,kind,st);
        double yaw=PetMath.yawTowards(p.getX()-a[0],p.getZ()-a[2]);
        e.teleportTo(p.level(),a[0],a[1],a[2],Set.of(),
          (float)yaw,0,false);
        e.setDeltaMovement(0,0,0); e.fallDistance=0;
        if(e instanceof LivingEntity le){
          le.setYHeadRot((float)yaw); le.setYBodyRot((float)yaw);}
        st.vx=st.vy=st.vz=0; st.stuckTicks=0;
        st.lastPos=new double[]{a[0],a[1],a[2]};
        st.lastAnchor=a.clone();
        cue(p.level(),a[0],a[1],a[2]);}
      else{
        double settle=Cfg.dbl("pets.follow.settle-radius",0.35);
        double vx,vy,vz;
        // Sit after owner still (ground only); stand the tick
        // the owner moves, or if the anchor swung away.
        if(kind==PetMath.KIND_GROUND&&!petInWater){
          double petSpeed=Math.sqrt(st.vx*st.vx+st.vz*st.vz);
          if(st.sitting&&(st.stillTicks==0||horiz>1.2)){
            st.sitting=false; sit(e,false);}
          else if(!st.sitting&&PetMath.shouldSit(
              (int)Math.min(st.stillTicks,Integer.MAX_VALUE),
              (int)(Cfg.lng("pets.follow.sit-after-seconds",20)*20),
              petSpeed,horiz)){
            st.sitting=true; sit(e,true);}}
        else if(st.sitting){st.sitting=false; sit(e,false);}
        if(st.sitting){
          vx=0; vz=0; vy=e.getDeltaMovement().y;}
        else if(kind==PetMath.KIND_GROUND&&!petInWater){
          // Horizontal controller only; vy is gravity/jump,
          // preserved untouched. Y never chases an owner jump.
          double maxSp=Cfg.dbl("pets.follow.max-speed",0.42);
          double[] des=feedForward(PetMath.desiredVelocity(
            e.getX(),e.getY(),e.getZ(),a[0],e.getY(),a[2],
            0.18,maxSp,settle),avx,0,avz,maxSp);
          double[] vel=PetMath.clampAccel(st.vx,0,st.vz,
            des[0],0,des[2],Cfg.dbl("pets.follow.accel",0.08));
          vx=vel[0]; vz=vel[2]; vy=e.getDeltaMovement().y;
          // Step jump: 1-block blockage ahead, space above free.
          double hs=Math.sqrt(vx*vx+vz*vz);
          if(e.onGround()&&hs>0.05){
            double bx=e.getX()+vx/hs*0.6,bz=e.getZ()+vz/hs*0.6;
            if(solidAt(p.level(),bx,e.getY()+0.1,bz)
                &&!solidAt(p.level(),bx,e.getY()+1.1,bz)
                &&!solidAt(p.level(),e.getX(),e.getY()+1.1,e.getZ()))
              vy=0.42;}}
        else if(kind==PetMath.KIND_GROUND){
          // Swimming ground pet: no gravity, vy eases toward
          // filtered owner Y - 0.2.
          double maxSp=Cfg.dbl("pets.follow.max-speed",0.42);
          double[] des=feedForward(PetMath.desiredVelocity(
            e.getX(),e.getY(),e.getZ(),a[0],st.filteredY-0.2,a[2],
            0.18,maxSp,settle),avx,0,avz,maxSp);
          double[] vel=PetMath.clampAccel(st.vx,st.vy,st.vz,
            des[0],des[1],des[2],
            Cfg.dbl("pets.follow.accel",0.08));
          vx=vel[0]; vy=vel[1]; vz=vel[2];}
        else{
          // Flyer + axolotl: full 3D controller to the hover
          // anchor (filtered Y + hover + bob, see anchorY).
          double maxSp=Cfg.dbl("pets.follow.flyer-speed",0.50);
          double[] des=feedForward(PetMath.desiredVelocity(
            e.getX(),e.getY(),e.getZ(),a[0],a[1],a[2],
            0.12,maxSp,settle),avx,avy,avz,maxSp);
          double[] vel=PetMath.clampAccel(st.vx,st.vy,st.vz,
            des[0],des[1],des[2],0.05);
          vx=vel[0]; vy=vel[1]; vz=vel[2];}
        st.vx=vx; st.vy=vy; st.vz=vz;
        e.setDeltaMovement(vx,vy,vz);
        // Parrot FlyingMoveControl(hoversInPlace=false) flips
        // setNoGravity(false) every tick in WAIT, before travel:
        // it would sink against the controller. Holding a
        // wanted position at its own feet keeps MOVE_TO, which
        // sets noGravity(true) and zero input at zero distance.
        if(kind==PetMath.KIND_FLYER&&e instanceof Mob mob)
          mob.getMoveControl().setWantedPosition(
            e.getX(),e.getY(),e.getZ(),1.0);
        // Yaw max 10deg/tick toward velocity, else toward owner.
        double hs=Math.sqrt(vx*vx+vz*vz);
        double targetYaw=hs>0.03?PetMath.yawTowards(vx,vz)
          :PetMath.yawTowards(p.getX()-e.getX(),p.getZ()-e.getZ());
        double yaw=PetMath.turnYaw(e.getYRot(),targetYaw,
          Cfg.dbl("pets.follow.turn-speed",10.0));
        e.setYRot((float)yaw);
        if(e instanceof LivingEntity le){
          le.setYHeadRot((float)yaw); le.setYBodyRot((float)yaw);}
        double targetPitch=kind==PetMath.KIND_GROUND?0
          :Math.max(-25,Math.min(25,-vy*40));
        e.setXRot((float)(e.getXRot()+Math.max(-5,
          Math.min(5,targetPitch-e.getXRot()))));
        st.lastPos=new double[]{e.getX(),e.getY(),e.getZ()};}
      if(ticks%20==0&&toggle(d,"pet.particles"))
        p.level().sendParticles(ParticleTypes.HEART,
          e.getX(),e.getY()+1,e.getZ(),3,0.3,0.3,0.3,0.0);}}
  int run(CommandContext<CommandSourceStack> c,Consumer<ServerPlayer> f){
    ServerPlayer p=c.getSource().getPlayer();
    if(p==null){c.getSource().sendSystemMessage(Txt.c("&cPlayer-only command."));return 0;}
    f.accept(p); return 1;}
  public void commands(CommandDispatcher<CommandSourceStack> d){
    d.register(Commands.literal("lotus").then(petsNode()));
    if(Cfg.shortAliases()){d.register(petsNode());
      d.register(Commands.literal("lotuspets").then(petsAdminNode()));}}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> petsNode(){
    return Commands.literal("pets")
      .executes(c->run(c,this::openGui))
      .then(Commands.literal("call")
        .then(Cmd.word("pet","wolf","cat","parrot","fox","axolotl","allay")
          .executes(c->run(c,p->{Pet pet=pet(StringArgumentType
            .getString(c,"pet").toLowerCase(Locale.ROOT));
            if(pet==null)Lotus.msg(p,"&c✖ Unknown pet: &f"
              +StringArgumentType.getString(c,"pet")); else call(p,pet);}))))
      .then(Commands.literal("buy")
        .then(Cmd.word("pet","wolf","cat","parrot","fox","axolotl","allay")
          .executes(c->run(c,p->{Pet pet=pet(StringArgumentType
            .getString(c,"pet").toLowerCase(Locale.ROOT));
            if(pet==null)Lotus.msg(p,"&c✖ Unknown pet"); else buy(p,pet);}))))
      .then(Commands.literal("recall").executes(c->run(c,this::recall)))
      .then(Commands.literal("dismiss").executes(c->run(c,p->{
        if(!Perm.require(p,Perm.PETS_USE))return;
        String active=Data.of(p.getUUID()).get("pet.active",null);
        if(active==null){Lotus.msg(p,"&eNo pet out.");return;}
        dismissEntity(p,true);
        Pet pet=pet(active);
        Lotus.msg(p,"&e✔ "+(pet==null?active:pet.name())+" &edismissed");})))
      .then(petsAdminNode())
      .then(Commands.literal("noise").executes(c->run(c,p->{if(gate(p))flip(p,"pet.noise");})))
      .then(Commands.literal("particles")
        .executes(c->run(c,p->{if(gate(p))flip(p,"pet.particles");})));}

  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      petsAdminNode(){
    var node=Commands.literal("admin").requires(Cmd.perm(Perm.PETS_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&d&l✦ Pets admin",
        "&e/lotus pets admin reset &7<player>",
        "&e/lotus pets admin reload"));
    node.then(Commands.literal("reset").then(Cmd.player().executes(c->{
      if(!Perm.require(c.getSource(),Perm.PETS_ADMIN))return 0;
      ServerPlayer t=Cmd.requirePlayer(c.getSource(),
        com.mojang.brigadier.arguments.StringArgumentType.getString(c,"player"));
      if(t==null)return 0;
      dismissEntity(t,true);
      respawnAt.remove(t.getUUID());respawnPet.remove(t.getUUID());
      Data d=Data.of(t.getUUID());
      d.set("pet.owned",null);d.set("pet.active",null);
      for(Pet pet:PETS)d.set("pet.health."+pet.id(),null);
      c.getSource().sendSystemMessage(Txt.c("&a✔ Pets reset for &f"
        +t.getScoreboardName()));
      return 1;})));
    node.then(Commands.literal("reload").executes(c->{
      if(!Perm.require(c.getSource(),Perm.PETS_ADMIN))return 0;
      Cfg.reload();
      c.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
      return 1;}));
    return node;}
}
