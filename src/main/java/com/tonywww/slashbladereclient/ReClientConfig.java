package com.tonywww.slashbladereclient;

import net.minecraftforge.common.ForgeConfigSpec;

/** {@code config/slashblade_reclient-common.toml}. The server half decides for everyone who plays on it. */
public final class ReClientConfig {
    public static final ForgeConfigSpec SPEC;

    public static final ForgeConfigSpec.BooleanValue ENABLED;
    public static final ForgeConfigSpec.BooleanValue PREDICT_SLASH_ARTS;
    public static final ForgeConfigSpec.BooleanValue PREDICT_SLASHES;

    public static final ForgeConfigSpec.BooleanValue ACCEPT_CLIENTS;
    public static final ForgeConfigSpec.BooleanValue REAL_TIME;
    public static final ForgeConfigSpec.IntValue INPUT_BUFFER_MS;
    public static final ForgeConfigSpec.IntValue PATIENCE_MS;
    public static final ForgeConfigSpec.IntValue TIME_CREDIT_MS;
    public static final ForgeConfigSpec.IntValue MIN_ART_HOLD_TICKS;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        b.push("client");
        ENABLED = b.comment("Take over SlashBlade input. Off: SlashBlade works as if this mod was not installed.")
                .define("enabled", true);
        PREDICT_SLASH_ARTS = b.comment("Start the Slash Art animation at once instead of waiting for the server.")
                .define("predictSlashArts", true);
        PREDICT_SLASHES = b.comment("Show slashes and play their sounds together with the blade instead of one round trip later.",
                        "Damage still comes from the server. A change counts from the next time you join.")
                .define("predictSlashes", true);
        b.pop();
        b.push("server");
        ACCEPT_CLIENTS = b.comment("Use the key times clients report. Off: clients only get the improved click handling.")
                .define("enabled", true);
        REAL_TIME = b.comment("true: combo windows and charge times are real time, also while the server is slow.",
                        "false: they slow down together with the server's TPS, like in SlashBlade.")
                .define("useRealTime", true);
        INPUT_BUFFER_MS = b.comment("A click that comes this much too early is played as soon as the combo accepts it. 0 switches it off.")
                .defineInRange("inputBufferMs", 0, 0, 500);
        PATIENCE_MS = b.comment("How long a running action waits for a silent client before the server moves it on by itself.")
                .defineInRange("patienceMs", 1500, 100, 5000);
        TIME_CREDIT_MS = b.comment("How far reported key times may run ahead of real time (network jitter allowance, speed hack limit).")
                .defineInRange("timeCreditMs", 2000, 200, 5000);
        MIN_ART_HOLD_TICKS = b.comment("Shortest hold, in 50 ms ticks, that can release a Slash Art. SlashBlade's own value is 3.")
                .defineInRange("minSlashArtHoldTicks", 3, 3, 20);
        b.pop();
        SPEC = b.build();
    }

    private ReClientConfig() {
    }
}
