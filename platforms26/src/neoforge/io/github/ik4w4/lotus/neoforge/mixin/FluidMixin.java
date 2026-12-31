package io.github.ik4w4.lotus.neoforge.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Lobby fluid toggle + claim fluid protection (Paper
 *  BlockFromToEvent): fluid may not flow into the lobby/claim
 *  from outside. spreadTo destination is pos, source is the
 *  block behind direction. */
@Mixin(FlowingFluid.class)
public abstract class FluidMixin {
  @Inject(method="spreadTo",at=@At("HEAD"),cancellable=true)
  private void lotus$fluid(LevelAccessor level,BlockPos pos,
      BlockState state,Direction direction,FluidState fluidState,
      CallbackInfo ci){
    if(level instanceof Level lvl&&!lvl.isClientSide()
        &&Lotus.flowBlocked(lvl,pos.relative(direction.getOpposite()),
          pos,"fluid"))ci.cancel();
  }
}
