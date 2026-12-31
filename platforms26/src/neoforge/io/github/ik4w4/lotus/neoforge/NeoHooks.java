package io.github.ik4w4.lotus.neoforge;
import io.github.ik4w4.lotus.platform.Fx;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.*;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.*;
/** Core-only NeoForge wiring; sibling modules just Lotus.register(). */
public final class NeoHooks {
  static final Logger LOG=LoggerFactory.getLogger("lotus");
  private NeoHooks(){}
  public static void register(){
    Lotus.init(FMLPaths.GAMEDIR.get().resolve("lotus"),"NeoForge "+net.minecraft.SharedConstants.getCurrentVersion().name());
    IEventBus bus=NeoForge.EVENT_BUS;
    bus.addListener((RegisterCommandsEvent e)->
      Lotus.MODULES.forEach(m->{try{m.commands(e.getDispatcher());}catch(Throwable t){LOG.error("commands "+m.id(),t);}}));
    bus.addListener((ServerStartedEvent e)->{Lotus.start(e.getServer());
      LOG.info("Lotus modules on NeoForge "+net.minecraft.SharedConstants.getCurrentVersion().name()+": "+Lotus.MODULES.stream().map(Lotus.Module::id).toList());});
    bus.addListener((ServerStoppingEvent e)->Lotus.stop());
    bus.addListener((ServerTickEvent.Post e)->Lotus.tickAll(e.getServer()));
    bus.addListener((PlayerEvent.PlayerLoggedInEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp)Lotus.join(sp);});
    bus.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp)Lotus.quit(sp);});
    bus.addListener((ServerChatEvent e)->{
      if(Lotus.chat(e.getPlayer(),e.getRawText()))e.setCanceled(true);});
    // Damage pipeline: same Fx scaling as Fabric, native setAmount.
    bus.addListener((LivingIncomingDamageEvent e)->{
      if(Fx.guarded())return;
      float scaled=Fx.damage(e.getEntity(),e.getSource(),e.getAmount());
      if(scaled<=0)e.setCanceled(true);
      else e.setAmount(scaled);
    });
    bus.addListener((LivingDamageEvent.Post e)->
      Fx.afterDamage(e.getEntity(),e.getSource(),e.getOriginalDamage(),
        e.getInflictedDamage(),e.getBlockedDamage()>0));
    // Block break: Telekinesis manual path first (cancel vanilla),
    // otherwise vanilla drops + scan pipeline.
    bus.addListener((BreakBlockEvent e)->{
      if(e.getPlayer() instanceof ServerPlayer sp){
        if(!Lotus.canModify(sp,e.getPos(),"break")){
          Fx.denyMsg(sp,e.getPos()); e.setCanceled(true); return;}
        var be=sp.level().getBlockEntity(e.getPos());
        if(Fx.tryTelekinesisBreak(sp,e.getState(),e.getPos().immutable(),be))
          e.setCanceled(true);
        else Fx.vanillaBreak(sp,e.getState(),e.getPos().immutable());
      }
    });
    // Claim/lobby: place, interact, entity attack/use.
    bus.addListener((BlockEvent.EntityPlaceEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp
          &&!Lotus.canModify(sp,e.getPos(),"place")){
        Fx.denyMsg(sp,e.getPos()); e.setCanceled(true);}});
    bus.addListener((PlayerInteractEvent.RightClickBlock e)->{
      if(e.getEntity() instanceof ServerPlayer sp
          &&Fx.useBlockDenied(sp,e.getHitVec()))e.setCanceled(true);});
    bus.addListener((PlayerInteractEvent.LeftClickBlock e)->{
      if(e.getEntity() instanceof ServerPlayer sp
          &&!Lotus.canModify(sp,e.getPos(),"break")){
        Fx.denyMsg(sp,e.getPos()); e.setCanceled(true);}});
    bus.addListener((PlayerInteractEvent.EntityInteract e)->{
      if(e.getEntity() instanceof ServerPlayer sp
          &&(Lotus.entityUse(sp,e.getTarget())
            ||Fx.entityDenied(sp,e.getTarget())))e.setCanceled(true);});
    bus.addListener((AttackEntityEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp
          &&Fx.entityDenied(sp,e.getTarget()))e.setCanceled(true);});
    // Explosion: protected blocks survive. Piston: no boundary cross.
    bus.addListener((ExplosionEvent.Detonate e)->{
      e.getAffectedBlocks().removeIf(pos->
        Lotus.isProtected(e.getLevel(),pos));});
    bus.addListener((PistonEvent.Pre e)->{
      var level=(net.minecraft.world.level.Level)e.getLevel(); var pos=e.getPos(); var dir=e.getDirection();
      String here=Lotus.protectionKey(level,pos);
      for(int i=1;i<=13;i++){
        var at=pos.relative(dir,i);
        if(!java.util.Objects.equals(here,Lotus.protectionKey(level,at))
            &&(!level.getBlockState(at).isAir()||i==1)){
          e.setCanceled(true); return;}}});
    // Lobby toggles (Paper parity): mob-spawn / item-drop /
    // item-pickup native events; fluid/fire via mixins (no
    // NeoForge event). Lotus-tagged custom entities exempt
    // from mob-spawn, like Paper CUSTOM; disk-loaded entities
    // are never deleted by a toggle.
    bus.addListener((net.neoforged.neoforge.event.entity
        .EntityJoinLevelEvent e)->{
      if(e.loadedFromDisk())return;
      if(!(e.getEntity() instanceof net.minecraft.world.entity.Mob))return;
      for(String tag:e.getEntity().entityTags())
        if(tag.startsWith("lotus_"))return;
      if(Lotus.mobSpawnBlocked(e.getLevel(),
          e.getEntity().blockPosition()))e.setCanceled(true);});
    bus.addListener((net.neoforged.neoforge.event.entity.item
        .ItemTossEvent e)->{
      if(e.getPlayer() instanceof ServerPlayer sp
          &&!sp.isDeadOrDying()&&Lotus.itemDropBlocked(sp))
        e.setCanceled(true);});
    bus.addListener((net.neoforged.neoforge.event.entity.player
        .ItemEntityPickupEvent.Pre e)->{
      if(e.getPlayer() instanceof ServerPlayer sp
          &&Lotus.itemPickupBlocked(sp,
            e.getItemEntity().blockPosition()))
        e.setCanPickup(net.minecraft.util.TriState.FALSE);});
    // Building XP: direct place event.
    bus.addListener((BlockEvent.EntityPlaceEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp)
        Lotus.blockPlace(sp,e.getPlacedBlock(),e.getPos().immutable());
    });
    bus.addListener((PlayerEvent.PlayerRespawnEvent e)->{
      if(e.getEntity() instanceof ServerPlayer sp&&!e.isEndConquered())
        Lotus.respawn(sp);
    });
    bus.addListener((LivingDeathEvent e)->{
      // Death gate first: Second Wind cancels, Keeper snapshots.
      if(e.getEntity() instanceof ServerPlayer sp){
        if(!Lotus.deathGate(sp,e.getSource())){e.setCanceled(true);return;}
        Lotus.death(sp);
      }
      if(!(e.getEntity() instanceof ServerPlayer))
        Lotus.entityDeath(e.getEntity(),e.getSource());
      if(e.getSource().getEntity() instanceof ServerPlayer sp
          &&!(e.getEntity() instanceof ServerPlayer))
        Fx.kill(sp,e.getEntity());
      else if(e.getSource().getEntity() instanceof ServerPlayer sp)
        Lotus.kill(sp,String.valueOf(
          BuiltInRegistries.ENTITY_TYPE.getKey(e.getEntity().getType())));
    });
  }
}
