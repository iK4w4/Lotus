package io.github.ik4w4.lotus.fabric.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Lobby item-pickup toggle + claim item ownership (Paper
 *  EntityPickupItemEvent). */
@Mixin(ItemEntity.class)
public abstract class PickupMixin {
  @Inject(method="playerTouch",at=@At("HEAD"),cancellable=true)
  private void lotus$pickup(Player player,CallbackInfo ci){
    ItemEntity item=(ItemEntity)(Object)this;
    if(player instanceof ServerPlayer sp
        &&Lotus.itemPickupBlocked(sp,item.blockPosition()))
      ci.cancel();
  }
}
