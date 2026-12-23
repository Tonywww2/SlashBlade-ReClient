package com.tonywww.slashbladereclient.client;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.SwordType;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.slasharts.SlashArts;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** {@code ItemSlashBlade#releaseUsing} and {@code ISlashBladeState#doChargeAction}, decisions only. */
final class SlashArtRules {
    private SlashArtRules() {
    }

    static boolean available(Player player, ISlashBladeState state) {
        return !state.isBroken() && !state.isSealed()
                && SwordType.from(player.getMainHandItem()).contains(SwordType.ENCHANTED);
    }

    @Nullable
    static ResourceLocation choose(Player player, ISlashBladeState state, int heldTicks) {
        Map.Entry<Integer, ResourceLocation> at = state.resolvCurrentComboStateTicks(player);
        ResourceLocation none = ComboStateRegistry.NONE.getId();
        ComboState current = ComboStateRegistry.REGISTRY.get().getValue(at.getValue());
        if (current == null) {
            return null;
        }
        // The combo state refuses to be interrupted. SlashBlade compares the references on purpose.
        if (at.getValue() != none && current.getNext(player) == at.getValue()) {
            return null;
        }
        int full = state.getFullChargeTicks(player);
        SlashArts.ArtsType type = heldTicks < full ? SlashArts.ArtsType.Fail
                : heldTicks < full + SlashArts.getJustReceptionSpan(player) ? SlashArts.ArtsType.Jackpot
                : SlashArts.ArtsType.Success;
        if (type != SlashArts.ArtsType.Jackpot) {
            SlashArts.ArtsType quick = current.releaseAction(player, at.getKey());
            if (quick != SlashArts.ArtsType.Fail) {
                type = quick;
            }
        }
        if (type == SlashArts.ArtsType.Fail) {
            return null;
        }
        ResourceLocation art = state.getSlashArts().doArts(type, player);
        if (art == null || art.equals(none) || at.getValue().equals(art)) {
            return null;
        }
        ComboState combo = ComboStateRegistry.REGISTRY.get().getValue(art);
        return combo != null && current.getPriority() > combo.getPriority() ? art : null;
    }
}
