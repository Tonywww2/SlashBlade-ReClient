package com.tonywww.slashbladereclient.mixin.client;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface MinecraftInvoker {
    @Invoker("startUseItem")
    void reclient$startUseItem();

    @Invoker("startAttack")
    boolean reclient$startAttack();
}
