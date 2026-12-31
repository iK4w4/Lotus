package io.github.ik4w4.lotus.neoforge.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Lobby fire toggle + claim fire protection (Paper ignite/
 *  burn/spread): checkBurnOut is the one vanilla path that
 *  ignites or burns a neighbour block, so cancelling it at a
 *  protected position stops spread-in and burn-away. Flint
 *  placement itself stays under the place/interact gate. */
@Mixin(FireBlock.class)
public abstract class FireMixin {
  @Inject(method="checkBurnOut",at=@At("HEAD"),cancellable=true)
  private void lotus$fire(Level level,BlockPos pos,int chance,
      RandomSource random,int age,Direction face,CallbackInfo ci){
    if(!level.isClientSide()&&Lotus.fireBlockedAt(level,pos))
      ci.cancel();
  }
}
