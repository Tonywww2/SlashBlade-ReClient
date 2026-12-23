package com.tonywww.slashbladereclient;

import com.mojang.logging.LogUtils;
import com.tonywww.slashbladereclient.net.ReClientNetwork;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(SlashBladeReClient.MOD_ID)
public final class SlashBladeReClient {
    public static final String MOD_ID = "slashblade_reclient";
    public static final Logger LOGGER = LogUtils.getLogger();

    public SlashBladeReClient() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, ReClientConfig.SPEC);
        ReClientNetwork.register();
    }
}
