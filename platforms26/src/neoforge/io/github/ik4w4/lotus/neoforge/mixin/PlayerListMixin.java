package io.github.ik4w4.lotus.neoforge.mixin;
import io.github.ik4w4.lotus.platform.Lotus;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Join/leave/death format parity: NeoForge has no game-message
 *  event, so vanilla system messages route through the same
 *  Lotus.gameMessage gate Fabric uses. */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {
  @Shadow @Final private MinecraftServer server;
  @Inject(method="broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V",
      at=@At("HEAD"),cancellable=true)
  private void lotus$gameMessage(Component message,boolean overlay,
      CallbackInfo ci){
    if(!Lotus.gameMessage(server,message,overlay))ci.cancel();
  }
}
