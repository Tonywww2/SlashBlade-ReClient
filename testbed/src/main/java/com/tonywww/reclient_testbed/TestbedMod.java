package com.tonywww.reclient_testbed;

import com.tonywww.reclient_testbed.client.ClientProbe;
import com.tonywww.reclient_testbed.server.ServerProbe;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;

@Mod(TestbedMod.MOD_ID)
public final class TestbedMod {
    public static final String MOD_ID = "reclient_testbed";

    public TestbedMod() {
        MinecraftForge.EVENT_BUS.register(ServerProbe.class);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> MinecraftForge.EVENT_BUS.register(ClientProbe.class));
    }
}
