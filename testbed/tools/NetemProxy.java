import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.locks.LockSupport;

/**
 * TCP proxy that delays each direction independently. Order is preserved, so one late chunk also holds back what
 * follows it, which is what a player sees when TCP retransmits.
 *
 * <p>Run: {@code java NetemProxy.java <listenPort> <targetPort> <controlPort>}
 *
 * <p>Control line: {@code net <up> <down>}, each {@code delay[~sd][!probability,spikeMs]} in milliseconds one way.
 * {@code net 60~20!0.02,250 60~20} means 60 ms with a standard deviation of 20 ms, plus a 2% chance per chunk of an
 * extra 250 ms on the way up.
 */
public final class NetemProxy {
    record Model(double delay, double sd, double spikeP, double spikeMs) {
        static Model parse(String s) {
            double spikeP = 0;
            double spikeMs = 0;
            int bang = s.indexOf('!');
            if (bang >= 0) {
                String[] p = s.substring(bang + 1).split(",");
                spikeP = Double.parseDouble(p[0]);
                spikeMs = Double.parseDouble(p[1]);
                s = s.substring(0, bang);
            }
            int tilde = s.indexOf('~');
            double sd = tilde >= 0 ? Double.parseDouble(s.substring(tilde + 1)) : 0;
            double delay = Double.parseDouble(tilde >= 0 ? s.substring(0, tilde) : s);
            return new Model(delay, sd, spikeP, spikeMs);
        }

        double sample(Random random) {
            double d = this.delay + this.sd * random.nextGaussian();
            if (this.spikeP > 0 && random.nextDouble() < this.spikeP) {
                d += this.spikeMs * (0.5 + random.nextDouble());
            }
            return Math.max(this.delay * 0.3, d);
        }
    }

    record Chunk(byte[] data, double releaseAt) {
    }

    private static volatile Model up = new Model(0, 0, 0, 0);
    private static volatile Model down = new Model(0, 0, 0, 0);
    private static volatile long upBytes;
    private static volatile long downBytes;

    static double now() {
        return System.nanoTime() / 1.0e6;
    }

    public static void main(String[] args) throws IOException {
        int listen = Integer.parseInt(args[0]);
        int target = Integer.parseInt(args[1]);
        int control = Integer.parseInt(args[2]);
        daemon("control", () -> serveControl(control));
        try (ServerSocket server = new ServerSocket(listen, 8, InetAddress.getLoopbackAddress())) {
            System.out.println("netem proxy " + listen + " -> " + target + ", control " + control);
            while (true) {
                Socket client = server.accept();
                Socket upstream = new Socket(InetAddress.getLoopbackAddress(), target);
                client.setTcpNoDelay(true);
                upstream.setTcpNoDelay(true);
                pipe(client, upstream, true);
                pipe(upstream, client, false);
            }
        }
    }

    private static void daemon(String name, Runnable body) {
        Thread t = new Thread(body, name);
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static void serveControl(int port) {
        try (ServerSocket server = new ServerSocket(port, 4, InetAddress.getLoopbackAddress())) {
            while (true) {
                Socket socket = server.accept();
                daemon("control-session", () -> {
                    try (socket;
                         BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                         PrintWriter out = new PrintWriter(socket.getOutputStream(), true, StandardCharsets.UTF_8)) {
                        String line;
                        while ((line = in.readLine()) != null) {
                            String[] p = line.trim().split(" ");
                            if (p[0].equals("net")) {
                                up = Model.parse(p[1]);
                                down = Model.parse(p[2]);
                                out.println("ok");
                            } else if (p[0].equals("bytes")) {
                                out.println(upBytes + " " + downBytes);
                            } else {
                                out.println("error unknown command");
                            }
                        }
                    } catch (IOException | RuntimeException e) {
                        System.err.println("control: " + e);
                    }
                });
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void pipe(Socket from, Socket to, boolean isUp) {
        LinkedBlockingQueue<Chunk> queue = new LinkedBlockingQueue<>();
        daemon(isUp ? "up-read" : "down-read", () -> {
            Random random = new Random(isUp ? 7 : 11);
            byte[] buffer = new byte[65536];
            double last = 0;
            try (InputStream in = from.getInputStream()) {
                int n;
                while ((n = in.read(buffer)) > 0) {
                    Model m = isUp ? up : down;
                    last = Math.max(last, now() + m.sample(random));
                    byte[] data = new byte[n];
                    System.arraycopy(buffer, 0, data, 0, n);
                    if (isUp) {
                        upBytes += n;
                    } else {
                        downBytes += n;
                    }
                    queue.add(new Chunk(data, last));
                }
            } catch (IOException ignored) {
            }
            queue.add(new Chunk(null, last));
        });
        daemon(isUp ? "up-write" : "down-write", () -> {
            try (OutputStream out = to.getOutputStream()) {
                while (true) {
                    Chunk chunk = queue.take();
                    double left;
                    while ((left = chunk.releaseAt() - now()) > 0) {
                        if (left > 2) {
                            LockSupport.parkNanos((long) ((left - 1.5) * 1.0e6));
                        } else {
                            Thread.onSpinWait();
                        }
                    }
                    if (chunk.data() == null) {
                        break;
                    }
                    out.write(chunk.data());
                    out.flush();
                }
            } catch (IOException | InterruptedException ignored) {
            } finally {
                try {
                    from.close();
                    to.close();
                } catch (IOException ignored) {
                }
            }
        });
    }
}
