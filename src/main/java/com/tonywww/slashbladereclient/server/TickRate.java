package com.tonywww.slashbladereclient.server;

import com.tonywww.slashbladereclient.ReClientConfig;
import com.tonywww.slashbladereclient.net.RateMessage;
import com.tonywww.slashbladereclient.net.ReClientNetwork;

/**
 * How fast action time runs. Always real time with {@code useRealTime = true}; otherwise the server's average speed of
 * the last two seconds, so that single hiccups do not move the windows but a slow server does.
 */
public final class TickRate {
    private static final int SAMPLES = 40;
    private static final long[] TIMES = new long[SAMPLES];
    private static int count;
    private static int percent = 100;
    private static int cooldown;

    private TickRate() {
    }

    public static int percent() {
        return percent;
    }

    static double factor() {
        return percent / 100.0;
    }

    static void reset() {
        count = 0;
        percent = 100;
    }

    static void onServerTick() {
        long now = System.nanoTime();
        long oldest = TIMES[count % SAMPLES];
        boolean full = count >= SAMPLES;
        TIMES[count++ % SAMPLES] = now;
        if (count == Integer.MAX_VALUE) {
            count = SAMPLES;
        }
        int target = 100;
        if (!ReClientConfig.REAL_TIME.get()) {
            if (!full) {
                return;
            }
            double average = (now - oldest) / 1.0e6 / SAMPLES;
            target = (int) Math.round(Math.max(5, Math.min(100, 5000.0 / average)));
            if (target >= 98) {
                target = 100;
            }
        }
        if (--cooldown > 0 || Math.abs(target - percent) < (target == 100 ? 1 : 3)) {
            return;
        }
        cooldown = 10;
        percent = target;
        RateMessage message = new RateMessage(percent);
        for (ServerSession session : ServerSessions.all().values()) {
            session.sendRate(message);
        }
    }
}
