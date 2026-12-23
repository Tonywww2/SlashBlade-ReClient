package com.tonywww.slashbladereclient.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface LivingEntityInvoker {
    @Invoker("updateUsingItem")
    void reclient$updateUsingItem(ItemStack stack);

    @Accessor("useItemRemaining")
    void reclient$setUseItemRemaining(int ticks);
}
