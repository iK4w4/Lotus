package io.github.ik4w4.lotus.fabric.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.List;
/** Claim/lobby explosion protection (Fabric has no explosion event):
 *  protected blocks are removed from the exploded set. */
@Mixin(ServerExplosion.class)
public abstract class ExplosionMixin {
  @Shadow @Final private net.minecraft.server.level.ServerLevel level;
  @Inject(method="calculateExplodedPositions",at=@At("RETURN"),cancellable=true)
  private void lotus$protect(CallbackInfoReturnable<List<BlockPos>> cir){
    List<BlockPos> positions=cir.getReturnValue();
    if(positions==null||positions.isEmpty())return;
    List<BlockPos> kept=positions.stream()
        .filter(pos->!Lotus.isProtected(level,pos)).toList();
    if(kept.size()!=positions.size())cir.setReturnValue(kept);
  }
}
