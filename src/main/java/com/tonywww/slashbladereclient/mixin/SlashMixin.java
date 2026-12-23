package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.slasharts.SakuraEnd;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.KnockBacks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every ordinary slash is made here, also those of addon blades. Both sides run this for the same tick of a motion, but
 * SlashBlade only lets the server make one.
 */
@Mixin(value = {AttackManager.class, SakuraEnd.class}, remap = false)
public abstract class SlashMixin {
    @Unique
    private static final String RECLIENT_SLASH = "doSlash(Lnet/minecraft/world/entity/LivingEntity;FILnet/minecraft/world/phys/Vec3;ZZD"
            + "Lmods/flammpfeil/slashblade/util/KnockBacks;)Lmods/flammpfeil/slashblade/entity/EntitySlashEffect;";

    @Inject(method = RECLIENT_SLASH, at = @At("HEAD"))
    private static void reclient$slash(LivingEntity user, float roll, int color, Vec3 offset, boolean mute, boolean critical,
                                       double ratio, KnockBacks knockback, CallbackInfoReturnable<EntitySlashEffect> cir) {
        if (user instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null) {
                session.beforeSlash();
            }
        } else if (user instanceof Player player && player.isLocalPlayer()) {
            ClientSession.get().slash(roll, color, offset, mute, critical);
        }
    }

    @ModifyArg(method = RECLIENT_SLASH, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z", remap = true))
    private static Entity reclient$made(Entity entity) {
        if (entity instanceof EntitySlashEffect slash && slash.getOwner() instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null) {
                session.onSlash(slash);
            }
        }
        return entity;
    }

    @Inject(method = RECLIENT_SLASH, at = @At("RETURN"))
    private static void reclient$slashDone(LivingEntity user, float roll, int color, Vec3 offset, boolean mute, boolean critical,
                                           double ratio, KnockBacks knockback, CallbackInfoReturnable<EntitySlashEffect> cir) {
        if (user instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null) {
                session.afterSlash();
            }
        }
    }
}
