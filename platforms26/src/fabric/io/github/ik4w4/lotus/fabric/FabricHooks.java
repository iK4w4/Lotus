package io.github.ik4w4.lotus.fabric;
import io.github.ik4w4.lotus.platform.Fx;
import io.github.ik4w4.lotus.platform.Lotus;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import org.slf4j.*;
/** Core-only Fabric wiring; sibling modules just Lotus.register(). */
public final class FabricHooks {
  static final Logger LOG=LoggerFactory.getLogger("lotus");
  private FabricHooks(){}
  public static void register(){
    Lotus.init(FabricLoader.getInstance().getGameDir().resolve("lotus"),"Fabric "+net.minecraft.SharedConstants.getCurrentVersion().name());
    CommandRegistrationCallback.EVENT.register((d,reg,env)->
      Lotus.MODULES.forEach(m->{try{m.commands(d);}catch(Throwable t){LOG.error("commands "+m.id(),t);}}));
    ServerLifecycleEvents.SERVER_STARTED.register(s->{Lotus.start(s);
      LOG.info("Lotus modules on Fabric "+net.minecraft.SharedConstants.getCurrentVersion().name()+": "+Lotus.MODULES.stream().map(Lotus.Module::id).toList());});
    ServerLifecycleEvents.SERVER_STOPPING.register(s->Lotus.stop());
    ServerTickEvents.END_SERVER_TICK.register(Lotus::tickAll);
    ServerPlayConnectionEvents.JOIN.register((h,sender,s)->Lotus.join(h.player));
    ServerPlayConnectionEvents.DISCONNECT.register((h,s)->Lotus.quit(h.player));
    // Formatted chat / join / leave / death (LotusWorld presentation).
    ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((msg,sender,params)->
      !Lotus.chat(sender,msg.signedContent()));
    ServerMessageEvents.ALLOW_GAME_MESSAGE.register((s,msg,overlay)->
      Lotus.gameMessage(s,msg,overlay));
    // Damage: ALLOW_DAMAGE is boolean-only, so a scaled hit is
    // cancelled and re-dealt at the scaled amount under the Fx
    // guard; vanilla armor/absorption then apply to that amount.
    ServerLivingEntityEvents.ALLOW_DAMAGE.register((e,src,amount)->{
      if(Fx.guarded())return true;
      float scaled=Fx.damage(e,src,amount);
      if(scaled<=0)return false;
      if(Math.abs(scaled-amount)<0.001f)return true;
      Fx.guard(()->e.hurtServer((ServerLevel)e.level(),src,scaled));
      return false;
    });
    ServerLivingEntityEvents.AFTER_DAMAGE.register((e,src,base,taken,blocked)->
      Fx.afterDamage(e,src,base,taken,blocked));
    // Death gate: Second Wind cancels, Keeper snapshots (totem
    // protection runs before die(), so totem wins over Second Wind).
    ServerLivingEntityEvents.ALLOW_DEATH.register((e,src,amount)->{
      if(e instanceof ServerPlayer sp)return Lotus.deathGate(sp,src);
      return true;
    });
    ServerPlayerEvents.AFTER_RESPAWN.register((oldP,newP,alive)->{
      if(!alive)Lotus.respawn(newP);
    });
    // Block break: Telekinesis manual path first (cancel vanilla),
    // otherwise vanilla drops + scan pipeline.
    PlayerBlockBreakEvents.BEFORE.register((lvl,pl,pos,state,be)->{
      if(pl instanceof ServerPlayer sp){
        if(!Lotus.canModify(sp,pos,"break")){Fx.denyMsg(sp,pos);return false;}
        return !Fx.tryTelekinesisBreak(sp,state,pos.immutable(),be);}
      return true;
    });
    AttackBlockCallback.EVENT.register((pl,lvl,hand,pos,dir)->{
      if(pl instanceof ServerPlayer sp&&!lvl.isClientSide()
          &&!Lotus.canModify(sp,pos,"break")){Fx.denyMsg(sp,pos);
        return InteractionResult.FAIL;}
      return InteractionResult.PASS;});
    AttackEntityCallback.EVENT.register((pl,lvl,hand,e,hit)->{
      if(pl instanceof ServerPlayer sp&&!lvl.isClientSide()
          &&Fx.entityDenied(sp,e))return InteractionResult.FAIL;
      return InteractionResult.PASS;});
    UseEntityCallback.EVENT.register((pl,lvl,hand,e,hit)->{
      if(pl instanceof ServerPlayer sp&&!lvl.isClientSide()){
        if(Lotus.entityUse(sp,e))return InteractionResult.SUCCESS;
        if(Fx.entityDenied(sp,e))return InteractionResult.FAIL;}
      return InteractionResult.PASS;});
    PlayerBlockBreakEvents.AFTER.register((lvl,pl,pos,state,be)->{
      if(pl instanceof ServerPlayer sp)
        Fx.vanillaBreak(sp,state,pos.immutable());
    });
    // Building XP: no place event on Fabric; Skills watches the
    // use-block candidates and confirms placement next tick.
    UseBlockCallback.EVENT.register((pl,lvl,hand,hit)->{
      if(pl instanceof ServerPlayer sp&&!lvl.isClientSide()){
        if(Fx.useBlockDenied(sp,hit))return InteractionResult.FAIL;
        Lotus.blockUse(sp,hit);}
      return InteractionResult.PASS;
    });
    ServerLivingEntityEvents.AFTER_DEATH.register((e,src)->{
      if(e instanceof ServerPlayer sp)Lotus.death(sp);
      else Lotus.entityDeath(e,src);
      if(src.getEntity() instanceof ServerPlayer sp&&!(e instanceof ServerPlayer))
        Fx.kill(sp,e);
      else if(src.getEntity() instanceof ServerPlayer sp)
        Lotus.kill(sp,String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType())));
    });
  }
}
