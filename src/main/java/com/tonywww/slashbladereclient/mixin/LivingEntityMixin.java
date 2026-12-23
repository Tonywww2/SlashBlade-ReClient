package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Only runs for entities that are using an item. How long a blade was held is counted by the timeline. */
@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin {
    @Inject(method = "updateUsingItem", at = @At("HEAD"), cancellable = true)
    private void reclient$holdTicks(ItemStack stack, CallbackInfo ci) {
        if ((Object) this instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null && session.ownsHold()) {
                ci.cancel();
            }
        } else if ((Object) this instanceof Player player && player.isLocalPlayer() && ClientSession.get().ownsHold()) {
            ci.cancel();
        }
    }
}
