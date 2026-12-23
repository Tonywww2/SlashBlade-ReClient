package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server echoes the "using item" flag back to its owner; record when that echo really changes the local state. */
@Mixin(ClientPacketListener.class)
public abstract class UseEchoMixin {
    @Unique
    private boolean testbed$using;

    @Inject(method = "handleSetEntityData", at = @At("HEAD"))
    private void testbed$before(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        this.testbed$using = player != null && player.isUsingItem();
    }

    @Inject(method = "handleSetEntityData", at = @At("RETURN"))
    private void testbed$after(ClientboundSetEntityDataPacket packet, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (ClientProbe.active() && player != null && player.isUsingItem() != this.testbed$using) {
            ClientProbe.log().log("cecho", "n", ClientProbe.clientTick(), "what", player.isUsingItem() ? "start" : "stop",
                    "down", Minecraft.getInstance().options.keyUse.isDown());
        }
    }
}
