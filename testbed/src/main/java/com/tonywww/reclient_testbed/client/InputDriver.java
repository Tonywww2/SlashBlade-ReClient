package com.tonywww.reclient_testbed.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.tonywww.reclient_testbed.JsonLog;
import com.tonywww.reclient_testbed.mixin.MouseHandlerInvoker;
import net.minecraft.client.Minecraft;
import org.lwjgl.glfw.GLFW;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;

/** Feeds scripted events into the same entry points GLFW calls, so everything above GLFW is the real code path. */
public final class InputDriver {
    /** {@code key} is R, L, M or a GLFW key name such as W, S, SHIFT, V. */
    public record Event(double atMs, String key, boolean press) {
    }

    /** Port of tools/real_input.py. When set, that program presses the keys and this class only passes the list on. */
    private static final int REAL = Integer.getInteger("testbed.realInputPort", 0);
    private static PrintWriter real;
    private static double realEnd;

    private static final PriorityQueue<Event> QUEUE = new PriorityQueue<>(Comparator.comparingDouble(Event::atMs));

    private InputDriver() {
    }

    public static void schedule(List<Event> events) {
        if (REAL != 0) {
            for (Event event : events) {
                real().println(String.format(Locale.ROOT, "%.3f %s %d", event.atMs(), event.key(), event.press() ? 1 : 0));
                realEnd = Math.max(realEnd, event.atMs());
            }
            return;
        }
        synchronized (QUEUE) {
            QUEUE.addAll(events);
        }
    }

    /** Connects to the program; from then on the game window has the focus. */
    private static PrintWriter real() {
        if (real == null) {
            try {
                Socket socket = new Socket(InetAddress.getLoopbackAddress(), REAL);
                real = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.US_ASCII);
                new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII)).readLine();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return real;
    }

    static void connect() throws InterruptedException {
        if (REAL != 0) {
            real();
            Thread.sleep(500);
            Minecraft.getInstance().execute(Minecraft.getInstance().mouseHandler::grabMouse);
        }
    }

    public static boolean idle() {
        if (REAL != 0) {
            return JsonLog.now() > realEnd;
        }
        synchronized (QUEUE) {
            return QUEUE.isEmpty();
        }
    }

    static void pump() {
        while (true) {
            Event event;
            synchronized (QUEUE) {
                event = QUEUE.peek();
                if (event == null || event.atMs() > JsonLog.now()) {
                    return;
                }
                QUEUE.poll();
            }
            dispatch(event);
        }
    }

    private static void dispatch(Event event) {
        Minecraft mc = Minecraft.getInstance();
        ClientProbe.log().log("phys", "key", event.key(), "down", event.press(), "sched", event.atMs(),
                "n", ClientProbe.clientTick(), "aim", mc.hitResult == null ? null : mc.hitResult.getType(),
                "view", mc.options.getCameraType());
        long window = mc.getWindow().getWindow();
        int action = event.press() ? InputConstants.PRESS : InputConstants.RELEASE;
        switch (event.key()) {
            case "L" -> ((MouseHandlerInvoker) mc.mouseHandler).testbed$onPress(window, GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0);
            case "R" -> ((MouseHandlerInvoker) mc.mouseHandler).testbed$onPress(window, GLFW.GLFW_MOUSE_BUTTON_RIGHT, action, 0);
            case "M" -> ((MouseHandlerInvoker) mc.mouseHandler).testbed$onPress(window, GLFW.GLFW_MOUSE_BUTTON_MIDDLE, action, 0);
            default -> mc.keyboardHandler.keyPress(window, keyCode(event.key()), 0, action, 0);
        }
    }

    private static int keyCode(String name) {
        return switch (name) {
            case "W" -> GLFW.GLFW_KEY_W;
            case "A" -> GLFW.GLFW_KEY_A;
            case "S" -> GLFW.GLFW_KEY_S;
            case "D" -> GLFW.GLFW_KEY_D;
            case "V" -> GLFW.GLFW_KEY_V;
            case "SHIFT" -> GLFW.GLFW_KEY_LEFT_SHIFT;
            case "SPACE" -> GLFW.GLFW_KEY_SPACE;
            case "T" -> GLFW.GLFW_KEY_T;
            case "ESC" -> GLFW.GLFW_KEY_ESCAPE;
            case "1" -> GLFW.GLFW_KEY_1;
            case "2" -> GLFW.GLFW_KEY_2;
            case "3" -> GLFW.GLFW_KEY_3;
            case "4" -> GLFW.GLFW_KEY_4;
            default -> throw new IllegalArgumentException(name);
        };
    }
}
