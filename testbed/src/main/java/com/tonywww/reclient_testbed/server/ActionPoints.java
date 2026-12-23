package com.tonywww.reclient_testbed.server;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

/** SDBF lets moves cost the action points of an Umapyoi soul. By reflection, because only that pack has both mods. */
final class ActionPoints {
    private static final String UTILS = "net.tracen.umapyoi.utils.UmaSoulUtils";
    private static final String API = "net.tracen.umapyoi.api.UmapyoiAPI";

    private ActionPoints() {
    }

    /** Puts a soul with this many points into its Curios slot. False without the mod. */
    static boolean equip(ServerPlayer player, int amount) {
        if (!ModList.get().isLoaded("umapyoi")) {
            return false;
        }
        try {
            Registry<?> souls = (Registry<?>) Class.forName(API).getMethod("getUmaDataRegistry", Level.class).invoke(null, player.level());
            ResourceLocation name = souls.keySet().stream().sorted().findFirst().orElseThrow();
            ItemStack empty = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation("umapyoi", "uma_soul")));
            ItemStack soul = (ItemStack) Class.forName(UTILS).getMethod("initUmaSoul", ItemStack.class, ResourceLocation.class,
                            Class.forName("net.tracen.umapyoi.registry.umadata.UmaData"), HolderLookup.Provider.class)
                    .invoke(null, empty, name, souls.get(name), player.level().registryAccess());
            Class.forName(UTILS).getMethod("setMaxActionPoint", ItemStack.class, int.class).invoke(null, soul, amount);
            Object curios = ((LazyOptional<?>) Class.forName("top.theillusivec4.curios.api.CuriosApi")
                    .getMethod("getCuriosInventory", LivingEntity.class).invoke(null, player)).orElseThrow(IllegalStateException::new);
            Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler")
                    .getMethod("setEquippedCurio", String.class, int.class, ItemStack.class).invoke(curios, "uma_soul", 0, soul);
            set(player, amount);
            return true;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void set(ServerPlayer player, int amount) {
        try {
            ItemStack soul = (ItemStack) Class.forName(API).getMethod("getUmaSoul", LivingEntity.class).invoke(null, player);
            Class.forName(UTILS).getMethod("setActionPoint", ItemStack.class, int.class).invoke(null, soul, amount);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
