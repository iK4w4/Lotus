package io.github.ik4w4.lotus.fabric.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Lobby mob-spawn toggle (Paper CreatureSpawnEvent, CUSTOM
 *  exempt): a Mob may not enter the lobby/claim-blocked area.
 *  Lotus-tagged custom entities (pets) are exempt, like Paper
 *  CUSTOM; NPC/hologram armor stands are not Mobs. Boss
 *  summoning into the lobby is already gated in WorldModule. */
@Mixin(ServerLevel.class)
public abstract class SpawnMixin {
  @Inject(method="addFreshEntity",at=@At("HEAD"),cancellable=true)
  private void lotus$spawn(Entity entity,
      CallbackInfoReturnable<Boolean> cir){
    if(!(entity instanceof Mob))return;
    for(String tag:entity.entityTags())
      if(tag.startsWith("lotus_"))return;
    ServerLevel lvl=(ServerLevel)(Object)this;
    if(Lotus.mobSpawnBlocked(lvl,entity.blockPosition()))
      cir.setReturnValue(false);
  }
}
