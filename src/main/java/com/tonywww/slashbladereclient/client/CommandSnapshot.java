package com.tonywww.slashbladereclient.client;

import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.event.client.MoveInputEvent;
import mods.flammpfeil.slashblade.network.MoveCommandMessage;
import mods.flammpfeil.slashblade.network.NetworkManager;
import mods.flammpfeil.slashblade.util.EnumSetConverter;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;

/**
 * The direction and button state SlashBlade needs together with an input. SlashBlade reports it at the end of the
 * client tick, which is after the click it belongs to; here it goes out right before the click.
 */
final class CommandSnapshot {
    private static final InputCommand[] MOVES = {InputCommand.FORWARD, InputCommand.BACK, InputCommand.LEFT,
            InputCommand.RIGHT, InputCommand.SNEAK, InputCommand.JUMP};

    /** Key states as of the last client tick, the ones {@code player.input} was computed from. */
    private final boolean[] ticked = new boolean[MOVES.length];
    private TickEvent.ClientTickEvent lastTick = new TickEvent.ClientTickEvent(TickEvent.Phase.END);

    boolean useDown;
    boolean attackDown;
    boolean specialDown;
    boolean summonDown;
    /** The dodge key went down since the last client tick, perhaps only for a moment. */
    boolean specialPressed;
    /** What the server knows about the dodge key. */
    private boolean specialKnown;

    void reset() {
        this.useDown = this.attackDown = this.specialDown = this.summonDown = this.specialPressed = this.specialKnown = false;
    }

    /**
     * SlashBlade reports the keys right after this. The dodge key has to wait for it: the server moves the player for a
     * dodge, and a position the client sends before the server's next tick takes that back. After the position of a tick
     * there is time for that. Only a press that is already over has to be reported here, SlashBlade would not see it.
     */
    void onTickEnd(TickEvent.ClientTickEvent event, @Nullable LocalPlayer player) {
        this.lastTick = event;
        Options options = Minecraft.getInstance().options;
        for (int i = 0; i < MOVES.length; i++) {
            this.ticked[i] = key(options, i).isDown();
        }
        if (this.specialPressed && !this.specialDown && player != null) {
            this.specialKnown = true;
            flush(player);
        }
        this.specialKnown = this.specialDown;
        this.specialPressed = false;
    }

    private static KeyMapping key(Options options, int i) {
        return switch (i) {
            case 0 -> options.keyUp;
            case 1 -> options.keyDown;
            case 2 -> options.keyLeft;
            case 3 -> options.keyRight;
            case 4 -> options.keyShift;
            default -> options.keyJump;
        };
    }

    private static boolean input(LocalPlayer player, int i) {
        return switch (i) {
            case 0 -> player.input.up;
            case 1 -> player.input.down;
            case 2 -> player.input.left;
            case 3 -> player.input.right;
            case 4 -> player.input.shiftKeyDown;
            default -> player.input.jumping;
        };
    }

    private EnumSet<InputCommand> collect(LocalPlayer player) {
        EnumSet<InputCommand> commands = EnumSet.noneOf(InputCommand.class);
        Options options = Minecraft.getInstance().options;
        for (int i = 0; i < MOVES.length; i++) {
            boolean down = key(options, i).isDown();
            // player.input may have been changed by other mods; only a key that moved since then overrides it.
            if (down != this.ticked[i] ? down : input(player, i)) {
                commands.add(MOVES[i]);
            }
        }
        if (this.specialKnown) {
            commands.add(InputCommand.SPRINT);
        }
        if (this.useDown) {
            commands.add(InputCommand.R_DOWN);
        }
        if (this.attackDown) {
            commands.add(InputCommand.L_DOWN);
        }
        if (this.summonDown) {
            commands.add(InputCommand.M_DOWN);
        }
        return commands;
    }

    /** Same steps as SlashBlade's MoveInputHandler, at the moment of the input. Returns the state that is now known. */
    EnumSet<InputCommand> flush(LocalPlayer player) {
        EnumSet<InputCommand> collected = collect(player);
        MoveInputEvent event = new MoveInputEvent(player, collected, this.lastTick);
        MinecraftForge.EVENT_BUS.post(event);
        return player.getCapability(CapabilityInputState.INPUT_STATE).map(state -> {
            EnumSet<InputCommand> commands = event.getNewCommands();
            if (!event.isCanceled() && !state.getCommands().equals(commands)) {
                long time = player.level().getGameTime();
                for (InputCommand command : commands) {
                    if (!state.getCommands().contains(command)) {
                        state.getLastPressTimes().put(command, time);
                    }
                }
                state.getCommands().clear();
                state.getCommands().addAll(commands);
                MoveCommandMessage message = new MoveCommandMessage();
                message.command = EnumSetConverter.convertToInt(commands);
                NetworkManager.INSTANCE.sendToServer(message);
            }
            return state.getCommands().clone();
        }).orElse(collected);
    }
}
