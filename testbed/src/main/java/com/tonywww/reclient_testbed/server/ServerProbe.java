package com.tonywww.reclient_testbed.server;

import com.tonywww.reclient_testbed.ControlSocket;
import com.tonywww.reclient_testbed.JsonLog;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.event.BladeMotionEvent;
import mods.flammpfeil.slashblade.event.SlashBladeEvent;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.slashblade.SlashBladeDefinition;
import mods.flammpfeil.slashblade.util.EnumSetConverter;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/** Server half: throttles the tick loop, resets the player between trials and records what the server decided. */
public final class ServerProbe {
    private static JsonLog log;
    private static MinecraftServer server;
    private static Husk dummy;
    /** Refuses every new move, like a mod whose resource has run out. */
    private static volatile boolean deny;
    /** Action points every trial starts with; negative where no mod has them. */
    private static int points = -1;
    private static int worlds;

    // Tick throttle -------------------------------------------------------
    private static volatile String tpsMode = "20";
    private static double fixedMs;
    private static double spikeEveryMs;
    private static double spikeMs;
    private static double nextSpikeAt;
    private static double noiseMean;
    private static double noiseSd;
    private static Random random = new Random(1);

    private ServerProbe() {
    }

    public static JsonLog log() {
        return log;
    }

    public static int tick() {
        return server == null ? -1 : server.getTickCount();
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        server = event.getServer();
        dummy = null;
        points = -1;
        log = new JsonLog(JsonLog.numbered(Path.of(System.getProperty("testbed.serverLog", "testbed-server.jsonl")), worlds));
        if (worlds++ == 0) {
            ControlSocket.serve(Integer.getInteger("testbed.serverPort", 25598), ServerProbe::command);
        }
        GameRules rules = server.getGameRules();
        rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        rules.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        rules.getRule(GameRules.RULE_ANNOUNCE_ADVANCEMENTS).set(false, server);
        rules.getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        rules.getRule(GameRules.RULE_DO_IMMEDIATE_RESPAWN).set(true, server);
    }

    private static <T> T onServer(Supplier<T> action) {
        CompletableFuture<T> future = new CompletableFuture<>();
        server.execute(() -> {
            try {
                future.complete(action.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String command(String line) {
        String[] a = line.split(" ", 2);
        String arg = a.length > 1 ? a[1] : "";
        switch (a[0]) {
            case "ping":
                return "pong";
            case "mark":
                log.log("mark", "text", arg);
                if (arg.startsWith("trial_end")) {
                    logSessionStats();
                    onServer(() -> {
                        ServerPlayer player = player();
                        log.log("spos", "x", player.getX(), "y", player.getY(), "z", player.getZ());
                        log.log("sstate", "combo", player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                                .map(state -> state.getComboSeq()).orElse(null), "using", player.isUsingItem(),
                                "slot", player.getInventory().selected);
                        return "ok";
                    });
                }
                log.flush();
                return "ok";
            case "tps":
                return onServer(() -> setTps(arg));
            case "blade":
                return onServer(() -> giveBlade(arg));
            case "dummy":
                return onServer(() -> setDummy(Double.parseDouble(arg)));
            case "reset":
                return onServer(ServerProbe::reset);
            case "cmd":
                return onServer(() -> {
                    String command = arg.replace("%player%", player().getScoreboardName());
                    log.log("scommand", "command", command, "result",
                            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command));
                    return "ok";
                });
            case "blades":
                return onServer(() -> listBlades(Integer.parseInt(arg)));
            case "soul":
                return onServer(() -> giveSoul(Integer.parseInt(arg)));
            case "points":
                return onServer(() -> {
                    if (points >= 0) {
                        ActionPoints.set(player(), Integer.parseInt(arg));
                    }
                    return "ok";
                });
            case "cooldown":
                return onServer(() -> {
                    log.log("scooldown", "ticks", arg);
                    player().getCooldowns().addCooldown(player().getMainHandItem().getItem(), Integer.parseInt(arg));
                    return "ok";
                });
            case "set":
                return onServer(() -> setCombo(arg));
            case "deny":
                deny = arg.equals("on");
                return "ok";
            case "copy":
                return onServer(() -> {
                    ServerPlayer player = player();
                    log.log("scopy");
                    player.getInventory().setItem(player.getInventory().selected, player.getMainHandItem().copy());
                    return "ok";
                });
            case "stopuse":
                return onServer(() -> {
                    log.log("sstopuse", "using", player().isUsingItem());
                    player().stopUsingItem();
                    return "ok";
                });
            case "kill":
                return onServer(() -> {
                    log.log("skill");
                    player().kill();
                    return "ok";
                });
            case "dim":
                return onServer(() -> changeDimension(arg));
            case "combos":
                return onServer(ServerProbe::dumpCombos);
            case "stop":
                log.flush();
                if (server.isDedicatedServer()) {
                    server.halt(false);
                } else {
                    DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                            net.minecraft.client.Minecraft.getInstance().execute(net.minecraft.client.Minecraft.getInstance()::stop));
                }
                return "ok";
            default:
                throw new IllegalArgumentException("unknown command " + line);
        }
    }

    /**
     * {@code 20} no throttle; {@code fixed <ms>} every tick lasts at least ms; {@code spike <everyMs> <ms>} random
     * freezes; {@code noise <meanMs> <sdMs>} log-normal tick length.
     */
    private static String setTps(String mode) {
        tpsMode = mode;
        fixedMs = spikeEveryMs = spikeMs = noiseMean = noiseSd = 0;
        random = new Random(20261222L);
        String[] p = mode.split(" ");
        switch (p[0]) {
            case "20" -> {
            }
            case "fixed" -> fixedMs = Double.parseDouble(p[1]);
            case "spike" -> {
                spikeEveryMs = Double.parseDouble(p[1]);
                spikeMs = Double.parseDouble(p[2]);
                nextSpikeAt = JsonLog.now() + spikeEveryMs;
            }
            case "noise" -> {
                noiseMean = Double.parseDouble(p[1]);
                noiseSd = Double.parseDouble(p[2]);
            }
            default -> throw new IllegalArgumentException(mode);
        }
        log.log("tps", "mode", mode);
        return "ok";
    }

    /** Counters of the ReClient session under test, if that mod is installed. Read by name to stay independent of it. */
    private static void logSessionStats() {
        try {
            Map<?, ?> sessions = (Map<?, ?>) Class.forName("com.tonywww.slashbladereclient.server.ServerSessions")
                    .getMethod("all").invoke(null);
            for (Object session : sessions.values()) {
                Object stats = session.getClass().getField("stats").get(session);
                java.util.List<Object> values = new java.util.ArrayList<>();
                for (java.lang.reflect.Field field : stats.getClass().getFields()) {
                    values.add(field.getName());
                    values.add(field.get(stats));
                }
                log.log("reclient", values.toArray());
            }
        } catch (ClassNotFoundException ignored) {
        } catch (ReflectiveOperationException e) {
            log.log("reclient", "error", e.toString());
        }
    }

    private static void sleepUntil(double untilMs) {
        double left;
        while ((left = untilMs - JsonLog.now()) > 0) {
            LockSupport.parkNanos((long) (left * 1.0e6));
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (log == null || event.phase != TickEvent.Phase.START) {
            return;
        }
        double start = JsonLog.now();
        ServerLevel level = server.overworld();
        log.log("stick", "n", server.getTickCount(), "gt", level.getGameTime());
        if (fixedMs > 0) {
            sleepUntil(start + fixedMs);
        } else if (spikeMs > 0 && start >= nextSpikeAt) {
            sleepUntil(start + spikeMs * (0.7 + 0.6 * random.nextDouble()));
            nextSpikeAt = JsonLog.now() + spikeEveryMs * (0.5 + random.nextDouble());
        } else if (noiseMean > 0) {
            double s2 = Math.log(1 + noiseSd * noiseSd / (noiseMean * noiseMean));
            sleepUntil(start + Math.exp(Math.log(noiseMean) - s2 / 2 + Math.sqrt(s2) * random.nextGaussian()));
        }
    }

    // Player set-up -------------------------------------------------------

    private static ServerPlayer player() {
        String name = System.getProperty("testbed.player", "Tester");
        ServerPlayer player = server.getPlayerList().getPlayerByName(name);
        if (player == null && server.getPlayerList().getPlayerCount() == 1) {
            player = server.getPlayerList().getPlayers().get(0);
        }
        if (player == null) {
            throw new IllegalStateException("player " + name + " is not online");
        }
        return player;
    }

    /** The LAN host spectates in the same world and must not show up in the log. */
    private static boolean tested(LivingEntity entity) {
        return log != null && entity instanceof ServerPlayer player && !player.isSpectator();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (log != null) {
            log.log("login", "name", event.getEntity().getScoreboardName());
        }
    }

    /** {@code <named blade id>|item:<item id> [soulSpeedLevel]}; with a level it is enchanted, so Slash Arts are available. */
    private static String giveBlade(String spec) {
        String[] p = spec.split(" ");
        ServerPlayer player = player();
        ItemStack stack;
        if (p[0].startsWith("item:")) {
            stack = new ItemStack(ForgeRegistries.ITEMS.getValue(new ResourceLocation(p[0].substring(5))));
        } else {
            Registry<SlashBladeDefinition> registry = SlashBlade.getSlashBladeDefinitionRegistry(player.serverLevel());
            SlashBladeDefinition definition = registry.get(new ResourceLocation(p[0]));
            if (definition == null) {
                throw new IllegalArgumentException("no blade " + p[0]);
            }
            stack = definition.getBlade();
        }
        log.log("sblade", "blade", p[0], "item", ForgeRegistries.ITEMS.getKey(stack.getItem()), "art",
                stack.getCapability(ItemSlashBlade.BLADESTATE).map(state -> String.valueOf(state.getSlashArtsKey())).orElse("no blade state"));
        if (p.length > 1) {
            Map<net.minecraft.world.item.enchantment.Enchantment, Integer> ench = EnchantmentHelper.getEnchantments(stack);
            int level = Integer.parseInt(p[1]);
            ench.remove(Enchantments.SOUL_SPEED);
            if (level > 0) {
                ench.put(Enchantments.SOUL_SPEED, level);
            }
            ench.put(Enchantments.UNBREAKING, 3);
            EnchantmentHelper.setEnchantments(ench, stack);
        }
        player.getInventory().clearContent();
        player.getInventory().selected = 0;
        player.getInventory().setItem(0, stack);
        player.getInventory().setItem(1, stack.copy());
        player.getInventory().setItem(2, new ItemStack(Items.STICK));
        player.getInventory().setItem(3, new ItemStack(Items.SHIELD));
        player.containerMenu.broadcastChanges();
        return reset();
    }

    /** At most {@code perMod} named blades of every mod, spread over its list, and the blade items mods add. */
    private static String listBlades(int perMod) {
        Map<String, List<String>> byMod = new TreeMap<>();
        for (ResourceLocation id : SlashBlade.getSlashBladeDefinitionRegistry(player().serverLevel()).keySet()) {
            byMod.computeIfAbsent(id.getNamespace(), mod -> new ArrayList<>()).add(id.toString());
        }
        List<String> chosen = new ArrayList<>();
        byMod.forEach((mod, blades) -> {
            blades.sort(null);
            log.log("sblades", "mod", mod, "count", blades.size());
            int n = Math.min(perMod, blades.size());
            for (int i = 0; i < n; i++) {
                chosen.add(blades.get(i * blades.size() / n));
            }
        });
        ForgeRegistries.ITEMS.getEntries().forEach(entry -> {
            if (entry.getValue() instanceof ItemSlashBlade && !entry.getKey().location().getNamespace().equals(SlashBlade.MODID)) {
                chosen.add("item:" + entry.getKey().location());
            }
        });
        return String.join(",", chosen);
    }

    private static String giveSoul(int amount) {
        points = ActionPoints.equip(player(), amount) ? amount : -1;
        log.log("ssoul", "points", points);
        return "ok";
    }

    private static String setCombo(String combo) {
        ServerPlayer player = player();
        log.log("sset", "combo", combo);
        player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE)
                .ifPresent(state -> state.updateComboSeq(player, new ResourceLocation(combo)));
        return "ok";
    }

    private static String changeDimension(String id) {
        ServerPlayer player = player();
        ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, new ResourceLocation(id)));
        log.log("sdim", "to", id);
        player.teleportTo(level, 0.5, 130, 0.5, 0, 0);
        return "ok";
    }

    private static String setDummy(double distance) {
        if (dummy != null) {
            dummy.discard();
            dummy = null;
        }
        if (distance > 0) {
            ServerPlayer player = player();
            dummy = new Husk(EntityType.HUSK, player.serverLevel());
            dummy.setNoAi(true);
            dummy.setPersistenceRequired();
            dummy.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
            dummy.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            dummy.setHealth(1024);
            dummy.moveTo(0.5, player.getY(), 0.5 + distance, 180, 0);
            log.log("sdummy", "added", player.serverLevel().addFreshEntity(dummy), "y", dummy.getY(), "player", player.getY());
        }
        return "ok";
    }

    private static String reset() {
        ServerPlayer player = player();
        deny = false;
        if (player.serverLevel() != server.overworld()) {
            player.teleportTo(server.overworld(), 0.5, player.getY(), 0.5, 0, 0);
        }
        player.stopUsingItem();
        player.removeAllEffects();
        player.getCooldowns().removeCooldown(player.getMainHandItem().getItem());
        if (points >= 0) {
            ActionPoints.set(player, points);
        }
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(20);
        player.fallDistance = 0;
        int y = player.serverLevel().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, 0, 0);
        player.setDeltaMovement(0, 0, 0);
        player.connection.teleport(0.5, y, 0.5, 0, 0);
        player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(state -> state.getCommands().clear());
        player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            state.setDamage(0);
            state.setBroken(false);
            state.setProudSoulCount(5000);
            state.setTargetEntityId(-1);
            state.updateComboSeq(player, ComboStateRegistry.NONE.getId());
        });
        if (dummy != null) {
            dummy.setHealth(1024);
        }
        return "ok";
    }

    private static String dumpCombos() {
        ServerPlayer player = player();
        ComboStateRegistry.REGISTRY.get().getEntries().forEach(entry -> log.log("combo_def",
                "id", entry.getKey().location(), "timeoutMs", entry.getValue().getTimeoutMS(),
                "priority", entry.getValue().getPriority(), "aerial", entry.getValue().isAerial(),
                "nextOfTimeout", entry.getValue().getNextOfTimeout(player)));
        log.flush();
        return "ok";
    }

    // What the server decided ----------------------------------------------

    @SubscribeEvent
    public static void onRefuse(BladeMotionEvent event) {
        if (deny && tested(event.getEntity()) && !event.getCombo().equals(ComboStateRegistry.NONE.getId())) {
            log.log("sdeny", "combo", event.getCombo());
            event.setCombo(ComboStateRegistry.NONE.getId());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onInputCommand(InputCommandEvent event) {
        if (log == null) {
            return;
        }
        boolean rClick = event.getCurrent().contains(InputCommand.R_CLICK) && !event.getOld().contains(InputCommand.R_CLICK);
        boolean lClick = event.getCurrent().contains(InputCommand.L_CLICK) && !event.getOld().contains(InputCommand.L_CLICK);
        boolean pulseEnd = event.getOld().contains(InputCommand.R_CLICK) || event.getOld().contains(InputCommand.L_CLICK);
        if (rClick || lClick) {
            log.log("sclick", "btn", rClick ? "R" : "L", "n", tick(), "gt", event.getEntity().level().getGameTime(),
                    "cmd", EnumSetConverter.convertToInt(event.getCurrent()));
        } else if (!pulseEnd) {
            log.log("scmd", "n", tick(), "old", EnumSetConverter.convertToInt(event.getOld()),
                    "cur", EnumSetConverter.convertToInt(event.getCurrent()));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onNextCombo(SlashBladeEvent.NextComboEvent event) {
        if (tested(event.getUser())) {
            LivingEntity user = event.getUser();
            log.log("snext", "n", tick(), "from", event.getSlashBladeState().getComboSeq(), "next", event.getNextCombo(),
                    "el", event.getSlashBladeState().getElapsedTime(user));
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBladeMotion(BladeMotionEvent event) {
        if (tested(event.getEntity())) {
            log.log("scombo", "n", tick(), "gt", event.getEntity().level().getGameTime(), "combo", event.getCombo(),
                    "at", event.getActionTime());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlashArt(SlashBladeEvent.PerformSlashArtEvent event) {
        if (tested(event.getEntityLiving())) {
            log.log("ssa", "n", tick(), "type", event.getType(), "elapsed", event.getElapsed(),
                    "from", event.getSlashBladeState().getComboSeq(), "to", event.getComboState());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onSlash(SlashBladeEvent.DoSlashEvent event) {
        if (tested(event.getUser())) {
            log.log("sslash", "n", tick(), "combo", event.getSlashBladeState().getComboSeq(),
                    "el", event.getSlashBladeState().getElapsedTime(event.getUser()), "roll", event.getRoll());
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onHit(SlashBladeEvent.HitEvent event) {
        if (tested(event.getUser())) {
            log.log("shit", "n", tick());
        }
    }
}
