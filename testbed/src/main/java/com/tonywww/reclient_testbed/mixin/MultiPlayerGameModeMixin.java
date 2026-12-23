package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @Inject(method = "releaseUsingItem", at = @At("HEAD"))
    private void testbed$release(Player player, CallbackInfo ci) {
        if (ClientProbe.active()) {
            ClientProbe.log().log("crel", "n", ClientProbe.clientTick(), "held", player.getTicksUsingItem());
        }
    }
}
