package io.github.ik4w4.lotus.fabric.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Prediction;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Lobby item-drop toggle (Paper PlayerDropItemEvent): a live
 *  player may not toss items in the lobby. Death drops run
 *  while dead/dying and are never blocked (no item loss). */
@Mixin(ServerPlayer.class)
public abstract class DropMixin {
  @Inject(method="drop(Lnet/minecraft/world/item/ItemStack;ZLnet/minecraft/util/Prediction;)Lnet/minecraft/world/entity/item/ItemEntity;",
      at=@At("HEAD"),cancellable=true)
  private void lotus$drop(ItemStack stack,boolean randomly,
      Prediction prediction,CallbackInfoReturnable<ItemEntity> cir){
    ServerPlayer p=(ServerPlayer)(Object)this;
    if(!p.isDeadOrDying()&&Lotus.itemDropBlocked(p))
      cir.setReturnValue(null);
  }
}
