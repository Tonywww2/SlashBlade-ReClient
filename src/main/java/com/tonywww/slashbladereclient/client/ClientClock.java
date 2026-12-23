package com.tonywww.slashbladereclient.client;

/**
 * Action time in milliseconds since the session began. Stands still while a single player game is paused, and runs
 * slower than real time only when the server asks for windows that follow its TPS. Render thread only.
 */
final class ClientClock {
    private static long origin = System.nanoTime();
    private static double base;
    private static double rate = 1;
    private static long lastFrame = origin;

    private ClientClock() {
    }

    static void frame(boolean paused) {
        long nanos = System.nanoTime();
        if (paused) {
            origin += nanos - lastFrame;
        }
        lastFrame = nanos;
    }

    /** Never past a key movement that the game has not heard about yet. */
    static long now() {
        return at(KeyTimes.known());
    }

    static long at(long nanos) {
        return Math.max(0, (long) (base + (nanos - origin) / 1.0e6 * rate));
    }

    static void setRate(double value) {
        long nanos = System.nanoTime();
        base += (nanos - origin) / 1.0e6 * rate;
        origin = nanos;
        rate = value;
    }

    static void reset() {
        origin = lastFrame = System.nanoTime();
        base = 0;
        rate = 1;
    }
}
