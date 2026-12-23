package com.tonywww.reclient_testbed.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.tonywww.reclient_testbed.ControlSocket;
import com.tonywww.reclient_testbed.JsonLog;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.ForgeConfigSpec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;

/**
 * Walks the plan: for every condition set the network and the tick throttle, then replay every trial. The plan holds the
 * exact event times, so each condition receives the same physical input. A plan can name another one that follows in a
 * new world, for example without ReClient (single player only).
 */
public final class Conductor implements Runnable {
    /** Trials start at a random point of the tick; without this the server reset would lock every trial to one phase. */
    private static final Random PHASE = new Random(20261222L);
    private static final boolean SOLO = "solo".equals(System.getProperty("testbed.role"));

    private final Path planFile;

    public Conductor(Path planFile) {
        this.planFile = planFile;
    }

    @Override
    public void run() {
        Minecraft mc = Minecraft.getInstance();
        try (ControlSocket.Client server = new ControlSocket.Client(Integer.getInteger("testbed.serverPort", 25598));
             ControlSocket.Client proxy = SOLO ? null : new ControlSocket.Client(Integer.getInteger("testbed.proxyPort", 25599))) {
            Path file = this.planFile;
            JsonObject plan = read(file);
            Thread.sleep(3000);
            InputDriver.connect();
            runPlan(plan, server, proxy);
            while (plan.has("then")) {
                file = file.resolveSibling(plan.get("then").getAsString());
                plan = read(file);
                newWorld(mc, plan.get("reclient").getAsBoolean());
                runPlan(plan, server, proxy);
            }
            if (plan.has("stopServer") && plan.get("stopServer").getAsBoolean()) {
                server.request("stop");
            }
        } catch (Exception e) {
            ClientProbe.log().log("fatal", "error", e.toString());
            e.printStackTrace();
        } finally {
            ClientProbe.log().flush();
            switchReClient(true);
            mc.execute(mc::stop);
        }
    }

    /** Forge writes the value to the config file, so it has to be put back in the end. */
    static void switchReClient(boolean on) {
        try {
            ((ForgeConfigSpec.BooleanValue) Class.forName("com.tonywww.slashbladereclient.ReClientConfig").getField("ENABLED").get(null))
                    .set(on);
        } catch (ReflectiveOperationException ignored) {
            // Not installed.
        }
    }

    private static JsonObject read(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }

    /** ReClient looks at its config when the player joins, so switching it takes a new world. */
    private static void newWorld(Minecraft mc, boolean reclient) throws Exception {
        switchReClient(reclient);
        mc.submit(() -> {
            LocalNet.command("net 0 0");
            ClientProbe.nextWorld();
            HostBootstrap.restart(mc);
        }).join();
        while (!mc.submit(() -> mc.level != null && mc.player != null && mc.getOverlay() == null
                && mc.getSingleplayerServer() != null && mc.getSingleplayerServer().getPlayerCount() > 0).join()) {
            Thread.sleep(100);
        }
        mc.submit(() -> ClientProbe.prepare(mc)).join();
        Thread.sleep(3000);
    }

    private static void runPlan(JsonObject plan, ControlSocket.Client server, ControlSocket.Client proxy) throws Exception {
        JsonLog log = ClientProbe.log();
        String blade = plan.get("blade").getAsString();
        if (plan.has("setup")) {
            for (JsonElement command : plan.getAsJsonArray("setup")) {
                server.request(command.getAsString());
            }
        }
        server.request("blade " + blade);
        server.request("combos");
        for (JsonElement c : plan.getAsJsonArray("conditions")) {
            JsonObject condition = c.getAsJsonObject();
            String name = condition.get("name").getAsString();
            String net = "net " + condition.get("net").getAsString();
            if (SOLO) {
                LocalNet.command(net);
            } else {
                proxy.request(net);
            }
            server.request("tps " + condition.get("tps").getAsString());
            ClientProbe.setStall(condition.has("stall") ? condition.get("stall").getAsString() : "0");
            log.log("cond", "name", name);
            server.request("mark cond " + name);
            Thread.sleep(plan.get("settleMs").getAsLong());
            long rest = condition.get("restMs").getAsLong();
            for (JsonElement t : plan.getAsJsonArray("trials")) {
                JsonObject trial = t.getAsJsonObject();
                if (!trial.has("only") || trial.get("only").getAsString().equals(name)) {
                    runTrial(log, server, name, trial, rest);
                }
            }
            if (plan.has("tour") && plan.getAsJsonObject("tour").get("condition").getAsString().equals(name)) {
                JsonObject tour = plan.getAsJsonObject("tour");
                for (String each : server.request("blades " + tour.get("perMod").getAsInt()).split(",")) {
                    if (tour.has("only") && !each.startsWith(tour.get("only").getAsString())) {
                        continue;
                    }
                    try {
                        server.request("blade " + each + " 2");
                    } catch (IOException e) {
                        log.log("cskip", "blade", each, "error", e.toString());
                        continue;
                    }
                    JsonObject trial = tour.getAsJsonObject("trial").deepCopy();
                    trial.addProperty("id", "blade/" + each.replace('/', '.') + "/0");
                    runTrial(log, server, name, trial, rest);
                }
                server.request("blade " + blade);
            }
        }
        if (SOLO) {
            LocalNet.command("net 0 0");
        } else {
            proxy.request("net 0 0");
        }
        server.request("tps 20");
        log.log("end");
        log.flush();
        server.request("mark end");
        Thread.sleep(500);
    }

    private static void runTrial(JsonLog log, ControlSocket.Client server, String condition, JsonObject trial, long restMs)
            throws Exception {
        String id = trial.get("id").getAsString();
        if (trial.has("dummy")) {
            server.request("dummy " + trial.get("dummy").getAsDouble());
        }
        server.request("reset");
        if (trial.has("before")) {
            server.request(trial.get("before").getAsString());
        }
        Minecraft mc = Minecraft.getInstance();
        mc.submit(() -> ClientProbe.closeScreen(mc)).join();
        Thread.sleep(restMs);
        log.log("trial", "cond", condition, "id", id);
        server.request("mark trial " + condition + " " + id);
        double t0 = JsonLog.now() + 100 + 50 * PHASE.nextDouble();
        List<InputDriver.Event> events = new ArrayList<>();
        Deque<InputDriver.Event> commands = new ArrayDeque<>();
        double last = 0;
        JsonArray array = trial.getAsJsonArray("events");
        for (JsonElement e : array) {
            JsonArray ev = e.getAsJsonArray();
            double at = ev.get(0).getAsDouble();
            last = Math.max(last, at);
            String key = ev.get(1).getAsString();
            if (key.startsWith("@")) {
                // Something the server does by itself in the middle of the trial.
                commands.add(new InputDriver.Event(t0 + at, key.substring(1), true));
            } else {
                events.add(new InputDriver.Event(t0 + at, key, ev.get(2).getAsInt() == 1));
            }
        }
        InputDriver.schedule(events);
        double end = t0 + last + trial.get("tailMs").getAsDouble() + restMs;
        while (JsonLog.now() < end || !InputDriver.idle()) {
            if (!commands.isEmpty() && commands.peek().atMs() <= JsonLog.now()) {
                server.request(commands.poll().key());
            } else {
                Thread.sleep(2);
            }
        }
        ClientProbe.logState();
        // Answers after the server has logged its own final state.
        server.request("mark trial_end " + condition + " " + id);
        log.log("trial_end", "cond", condition, "id", id);
    }
}
