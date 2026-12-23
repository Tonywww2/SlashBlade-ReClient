package com.tonywww.reclient_testbed.client;

import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelPipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.network.Connection;

import java.util.ArrayDeque;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Network delay inside a single player game, where client and server talk through memory. Understands the same control
 * line as tools/NetemProxy.java and keeps the packets of each direction in order, like TCP does.
 */
final class LocalNet {
    private static volatile Model up = Model.NONE;
    private static volatile Model down = Model.NONE;

    private LocalNet() {
    }

    /** {@code <delay>[~<sd>][!<probability>,<ms>]}, all one way. */
    private record Model(double delay, double sd, double stallP, double stallMs) {
        static final Model NONE = new Model(0, 0, 0, 0);

        static Model parse(String s) {
            double p = 0;
            double ms = 0;
            int bang = s.indexOf('!');
            if (bang >= 0) {
                String[] stall = s.substring(bang + 1).split(",");
                p = Double.parseDouble(stall[0]);
                ms = Double.parseDouble(stall[1]);
                s = s.substring(0, bang);
            }
            String[] d = s.split("~");
            return new Model(Double.parseDouble(d[0]), d.length > 1 ? Double.parseDouble(d[1]) : 0, p, ms);
        }

        double sample(Random random) {
            double d = this.delay + this.sd * random.nextGaussian();
            if (this.stallP > 0 && random.nextDouble() < this.stallP) {
                d += this.stallMs * (0.5 + random.nextDouble());
            }
            return Math.max(this.delay * 0.3, d);
        }
    }

    /** {@code net <up> <down>} */
    static String command(String line) {
        String[] p = line.split(" ");
        if (!p[0].equals("net")) {
            throw new IllegalArgumentException(line);
        }
        up = Model.parse(p[1]);
        down = Model.parse(p[2]);
        return "ok";
    }

    /** Both ends of the running single player game. */
    static void install(Minecraft mc) {
        add(mc.player.connection.getConnection(), false);
        mc.getSingleplayerServer().getPlayerList().getPlayers().forEach(player -> add(player.connection.connection, true));
    }

    private static void add(Connection connection, boolean toServer) {
        ChannelPipeline pipeline = connection.channel().pipeline();
        if (pipeline.get("reclient_testbed") == null) {
            pipeline.addBefore("packet_handler", "reclient_testbed", new Delay(toServer));
        }
    }

    private static final class Delay extends ChannelInboundHandlerAdapter {
        private record Held(Object message, long at) {
        }

        private final boolean toServer;
        private final Random random;
        private final ArrayDeque<Held> held = new ArrayDeque<>();
        private long last;

        Delay(boolean toServer) {
            this.toServer = toServer;
            this.random = new Random(toServer ? 7 : 11);
        }

        @Override
        public void channelRead(ChannelHandlerContext context, Object message) {
            long now = System.nanoTime();
            Model model = this.toServer ? up : down;
            this.last = Math.max(this.last, now + (long) (model.sample(this.random) * 1.0e6));
            if (this.held.isEmpty() && this.last <= now) {
                context.fireChannelRead(message);
                return;
            }
            this.held.add(new Held(message, this.last));
            if (this.held.size() == 1) {
                wait(context);
            }
        }

        private void wait(ChannelHandlerContext context) {
            long left = Math.max(0, this.held.peek().at - System.nanoTime());
            context.executor().schedule(() -> release(context), left, TimeUnit.NANOSECONDS);
        }

        private void release(ChannelHandlerContext context) {
            while (!this.held.isEmpty() && this.held.peek().at <= System.nanoTime()) {
                context.fireChannelRead(this.held.poll().message);
            }
            if (!this.held.isEmpty()) {
                wait(context);
            }
        }
    }
}
