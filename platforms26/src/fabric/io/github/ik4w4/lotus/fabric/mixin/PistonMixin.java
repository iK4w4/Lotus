package io.github.ik4w4.lotus.fabric.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.Objects;
/** Piston may move blocks inside one protection zone, never across
 *  a claim/lobby boundary (push out, pull in, or push in). */
@Mixin(PistonBaseBlock.class)
public abstract class PistonMixin {
  @Inject(method="moveBlocks",at=@At("HEAD"),cancellable=true)
  private void lotus$protect(Level level,BlockPos pos,Direction dir,
      boolean extending,CallbackInfoReturnable<Boolean> cir){
    if(level.isClientSide())return;
    String here=Lotus.protectionKey(level,pos);
    // Head + up to 12 pushed/pulled blocks along the facing line.
    for(int i=1;i<=13;i++){
      BlockPos at=pos.relative(dir,i);
      if(!Objects.equals(here,Lotus.protectionKey(level,at))){
        // Only block when a real block would cross: air past the
        // line end is fine, a solid block across the line is not.
        if(!level.getBlockState(at).isAir()
            ||i==1){cir.setReturnValue(false);return;}
      }
    }
  }
}
