package com.tonywww.slashbladereclient.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tonywww.slashbladereclient.SlashBladeReClient;
import net.minecraft.client.KeyMapping;
import net.minecraftforge.fml.ModList;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWKeyCallbackI;
import org.lwjgl.glfw.GLFWMouseButtonCallbackI;

import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * When a key really moved. The game asks for input once per frame, so normally that is the best known time. Ixeris
 * polls on a thread of its own and hands events over at the end of a frame; its callbacks know the time also when that
 * frame was slow.
 */
final class KeyTimes {
    private static final String IXERIS = "me.decce.ixeris.core.glfw.callback_dispatcher.";

    private record Moved(InputConstants.Type type, int code, boolean down, long nanos) {
    }

    private static final ConcurrentLinkedQueue<Moved> MOVED = new ConcurrentLinkedQueue<>();
    private static boolean listening;
    private static long lastFrame;

    private KeyTimes() {
    }

    /** Asks Ixeris to report key movements, if it is installed. */
    static void listen(long window) {
        if (!ModList.get().isLoaded("ixeris")) {
            return;
        }
        GLFWMouseButtonCallbackI mouse = (w, button, action, mods) -> moved(InputConstants.Type.MOUSE, button, action);
        GLFWKeyCallbackI keyboard = (w, key, scancode, action, mods) -> moved(InputConstants.Type.KEYSYM, key, action);
        try {
            register(window, "MouseButtonCallbackDispatcher", GLFWMouseButtonCallbackI.class, mouse);
            register(window, "KeyCallbackDispatcher", GLFWKeyCallbackI.class, keyboard);
            listening = true;
        } catch (ReflectiveOperationException | LinkageError e) {
            SlashBladeReClient.LOGGER.warn("Ixeris does not report key times, using frame times instead", e);
        }
    }

    private static <T> void register(long window, String dispatcher, Class<T> type, T callback) throws ReflectiveOperationException {
        Class<?> owner = Class.forName(IXERIS + dispatcher);
        owner.getMethod("registerMainThreadCallback", type).invoke(owner.getMethod("get", long.class).invoke(null, window), callback);
    }

    /** On the thread of Ixeris. */
    private static void moved(InputConstants.Type type, int code, int action) {
        if (action == GLFW.GLFW_REPEAT) {
            return;
        }
        for (KeyMapping key : ClientSession.keys()) {
            if (matches(key, type, code)) {
                MOVED.add(new Moved(type, code, action == GLFW.GLFW_PRESS, System.nanoTime()));
                return;
            }
        }
    }

    private static boolean matches(KeyMapping key, InputConstants.Type type, int code) {
        return key.getKey().getValue() == code && key.getKey().getType() == type;
    }

    /** Every frame hands over all events, so whatever is older than the last frame was meant for a screen. */
    static void frame() {
        if (!listening) {
            return;
        }
        long before = lastFrame;
        lastFrame = System.nanoTime();
        Moved oldest;
        while ((oldest = MOVED.peek()) != null && oldest.nanos < before) {
            MOVED.poll();
        }
    }

    /** The game hears about this movement now. Returns when it happened. */
    static long take(KeyMapping key, boolean down) {
        for (Iterator<Moved> it = MOVED.iterator(); it.hasNext(); ) {
            Moved moved = it.next();
            if (moved.down == down && matches(key, moved.type, moved.code)) {
                it.remove();
                return moved.nanos;
            }
        }
        return System.nanoTime();
    }

    /** Up to this moment every key movement has reached the game. */
    static long known() {
        Moved oldest = MOVED.peek();
        return oldest == null ? System.nanoTime() : oldest.nanos;
    }
}
