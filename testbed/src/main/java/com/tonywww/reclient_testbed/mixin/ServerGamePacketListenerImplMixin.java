package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.JsonLog;
import com.tonywww.reclient_testbed.server.ServerProbe;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Arrival on the network thread versus execution on the server thread. Observes only. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerImplMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleUseItem", at = @At("HEAD"))
    private void testbed$useArrives(ServerboundUseItemPacket packet, CallbackInfo ci) {
        testbed$arrival("use");
    }

    @Inject(method = "handlePlayerAction", at = @At("HEAD"))
    private void testbed$actionArrives(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        if (packet.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
            testbed$arrival("release");
        }
    }

    @Inject(method = "handlePlayerAction", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;releaseUsingItem()V"))
    private void testbed$release(ServerboundPlayerActionPacket packet, CallbackInfo ci) {
        JsonLog log = ServerProbe.log();
        if (log != null) {
            log.log("srel", "n", ServerProbe.tick(), "using", this.player.isUsingItem(), "held", this.player.getTicksUsingItem());
        }
    }

    private void testbed$arrival(String what) {
        JsonLog log = ServerProbe.log();
        if (log != null && !this.player.server.isSameThread()) {
            log.log("sarr", "what", what);
        }
    }
}
