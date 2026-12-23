package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every combo change dirties the blade NBT, so the server resends the stack; record when that rewinds the client. */
@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin {
    @Inject(method = "handleContainerSetSlot", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/tutorial/Tutorial;onGetItem(Lnet/minecraft/world/item/ItemStack;)V"))
    private void testbed$slotBefore(ClientboundContainerSetSlotPacket packet, CallbackInfo ci) {
        ClientProbe.beforeSlot();
    }
}
