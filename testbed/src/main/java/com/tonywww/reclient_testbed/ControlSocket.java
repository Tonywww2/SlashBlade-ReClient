package com.tonywww.reclient_testbed;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.Function;

/** Line based request/response control port on the loopback interface. */
public final class ControlSocket {
    private ControlSocket() {
    }

    public static void serve(int port, Function<String, String> handler) {
        Thread thread = new Thread(() -> {
            try (ServerSocket server = new ServerSocket(port, 4, InetAddress.getLoopbackAddress())) {
                while (true) {
                    Socket socket = server.accept();
                    Thread worker = new Thread(() -> session(socket, handler), "testbed-control-session");
                    worker.setDaemon(true);
                    worker.start();
                }
            } catch (IOException e) {
                throw new IllegalStateException("Testbed control port " + port + " failed", e);
            }
        }, "testbed-control");
        thread.setDaemon(true);
        thread.start();
    }

    private static void session(Socket socket, Function<String, String> handler) {
        try (socket;
             BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
             PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
            String line;
            while ((line = in.readLine()) != null) {
                String reply;
                try {
                    reply = handler.apply(line.trim());
                } catch (RuntimeException e) {
                    reply = "error " + e;
                }
                out.println(reply);
            }
        } catch (IOException ignored) {
        }
    }

    /** Client end of the same protocol. */
    public static final class Client implements AutoCloseable {
        private final Socket socket;
        private final BufferedReader in;
        private final PrintWriter out;

        public Client(int port) throws IOException {
            this.socket = new Socket(InetAddress.getLoopbackAddress(), port);
            this.in = new BufferedReader(new InputStreamReader(this.socket.getInputStream(), StandardCharsets.UTF_8));
            this.out = new PrintWriter(this.socket.getOutputStream(), true, StandardCharsets.UTF_8);
        }

        public synchronized String request(String line) throws IOException {
            this.out.println(line);
            String reply = this.in.readLine();
            if (reply == null || reply.startsWith("error")) {
                throw new IOException("Control request '" + line + "' failed: " + reply);
            }
            return reply;
        }

        @Override
        public void close() throws IOException {
            this.socket.close();
        }
    }
}
