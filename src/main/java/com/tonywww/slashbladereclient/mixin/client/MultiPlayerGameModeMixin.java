package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.net.InputMessage;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts the time of an input right in front of the vanilla packet that carries it. The packets themselves stay. */
@Mixin(MultiPlayerGameMode.class)
public abstract class MultiPlayerGameModeMixin {
    @ModifyArg(method = "startPrediction", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private Packet<?> reclient$beforeUse(Packet<?> packet) {
        ClientSession.get().beforePacket(packet);
        return packet;
    }

    @Inject(method = "startPrediction", at = @At("RETURN"))
    private void reclient$afterUse(CallbackInfo ci) {
        ClientSession.get().afterPacket();
    }

    @Inject(method = "releaseUsingItem", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void reclient$beforeRelease(CallbackInfo ci) {
        ClientSession.get().beforePacket(InputMessage.RELEASE);
    }

    @Inject(method = "releaseUsingItem", at = @At("RETURN"))
    private void reclient$afterRelease(CallbackInfo ci) {
        ClientSession.get().afterPacket();
    }

    @Inject(method = "attack", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;send(Lnet/minecraft/network/protocol/Packet;)V"))
    private void reclient$beforeAttack(CallbackInfo ci) {
        ClientSession.get().beforePacket(InputMessage.ATTACK);
    }

    @Inject(method = "attack", at = @At("RETURN"))
    private void reclient$afterAttack(CallbackInfo ci) {
        ClientSession.get().afterPacket();
    }
}
