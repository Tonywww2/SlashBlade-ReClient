package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.action.ActionClock;
import com.tonywww.slashbladereclient.action.ClockedState;
import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.capability.slashblade.SlashBladeState;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/**
 * Every combo window, timeline and charge check of SlashBlade and its addons asks this class how much time has passed.
 * The interface defaults below have no implementation in the class itself, so they are added, not replaced.
 */
@Mixin(value = SlashBladeState.class, remap = false)
public abstract class SlashBladeStateMixin implements ISlashBladeState, ClockedState {
    @Unique
    @Nullable
    private ActionClock reclient$clock;
    @Unique
    private boolean reclient$timingOut;

    @Override
    @Nullable
    public ActionClock reclient$getClock() {
        return this.reclient$clock;
    }

    @Override
    public void reclient$setClock(@Nullable ActionClock clock) {
        this.reclient$clock = clock;
    }

    @Override
    public long getElapsedTime(LivingEntity user) {
        ActionClock clock = this.reclient$clock;
        return clock == null ? ISlashBladeState.super.getElapsedTime(user) : clock.elapsed(user);
    }

    @Override
    public void updateComboSeq(LivingEntity entity, ResourceLocation loc) {
        ActionClock clock = this.reclient$clock;
        if (clock == null) {
            if (this.reclient$timingOut && reclient$isPutAway(entity)) {
                // SlashBlade announces this as a motion of the player, and that would overwrite the blade in the hand.
                this.setComboSeq(loc);
                this.setLastActionTime(entity.level().getGameTime());
                ComboState next = ComboStateRegistry.REGISTRY.get().getValue(loc);
                if (next != null) {
                    next.clickAction(entity);
                }
                return;
            }
            ISlashBladeState.super.updateComboSeq(entity, loc);
            return;
        }
        clock.beforeChange();
        ISlashBladeState.super.updateComboSeq(entity, loc);
        clock.afterChange();
    }

    /** A blade elsewhere in the inventory keeps running until its combo is over, while another one is being used. */
    @Unique
    private boolean reclient$isPutAway(LivingEntity user) {
        if (!(user instanceof Player player)) {
            return false;
        }
        boolean timed = player instanceof ServerPlayer onServer ? ServerSessions.get(onServer) != null
                : player.isLocalPlayer() && ClientSession.get().timing();
        ISlashBladeState held = timed ? ActionClock.heldBlade(player) : null;
        return held != null && held != this;
    }

    @Override
    public Map.Entry<Integer, ResourceLocation> resolvCurrentComboStateTicks(LivingEntity user) {
        boolean outer = this.reclient$timingOut;
        this.reclient$timingOut = true;
        try {
            return ISlashBladeState.super.resolvCurrentComboStateTicks(user);
        } finally {
            this.reclient$timingOut = outer;
        }
    }

    @Override
    public Map.Entry<Integer, ResourceLocation> peekCurrentComboStateTicks(LivingEntity user) {
        if (this.reclient$clock == null || !user.level().isClientSide()) {
            return ISlashBladeState.super.peekCurrentComboStateTicks(user);
        }
        ClientSession session = ClientSession.get();
        session.look(true);
        try {
            return ISlashBladeState.super.peekCurrentComboStateTicks(user);
        } finally {
            session.look(false);
        }
    }

    @Inject(method = "setLastActionTime", at = @At("TAIL"))
    private void reclient$comboStarted(long time, CallbackInfo ci) {
        if (this.reclient$clock != null) {
            this.reclient$clock.restart();
        }
    }
}
