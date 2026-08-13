package com.tonywww.slashbladereclient.client;

import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.client.SlashBladeKeyMappings;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.network.MoveCommandMessage;
import mods.flammpfeil.slashblade.network.NetworkManager;
import mods.flammpfeil.slashblade.util.EnumSetConverter;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.EnumSet;

public final class ClientInputController {
    private ClientInputController() {
    }

    public static void flushNow() {
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }

        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty() || !stack.getCapability(ItemSlashBlade.BLADESTATE).isPresent()) {
            return;
        }

        EnumSet<InputCommand> commands = capture(minecraft.options);
        player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(state -> {
            EnumSet<InputCommand> old = state.getCommands().clone();
            if (old.equals(commands)) {
                return;
            }

            long currentTime = player.level().getGameTime();
            commands.forEach(command -> {
                if (!old.contains(command)) {
                    state.getLastPressTimes().put(command, currentTime);
                }
            });
            state.getCommands().clear();
            state.getCommands().addAll(commands);

            MoveCommandMessage message = new MoveCommandMessage();
            message.command = EnumSetConverter.convertToInt(commands);
            NetworkManager.INSTANCE.sendToServer(message);
        });
    }

    private static EnumSet<InputCommand> capture(Options options) {
        EnumSet<InputCommand> commands = EnumSet.noneOf(InputCommand.class);
        addIfDown(commands, options.keyUp.isDown(), InputCommand.FORWARD);
        addIfDown(commands, options.keyDown.isDown(), InputCommand.BACK);
        addIfDown(commands, options.keyLeft.isDown(), InputCommand.LEFT);
        addIfDown(commands, options.keyRight.isDown(), InputCommand.RIGHT);
        addIfDown(commands, options.keyShift.isDown(), InputCommand.SNEAK);
        addIfDown(commands, options.keyJump.isDown(), InputCommand.JUMP);
        addIfDown(commands, SlashBladeKeyMappings.KEY_SPECIAL_MOVE.isDown(), InputCommand.SPRINT);
        addIfDown(commands, options.keyUse.isDown(), InputCommand.R_DOWN);
        addIfDown(commands, options.keyAttack.isDown(), InputCommand.L_DOWN);
        addIfDown(commands, SlashBladeKeyMappings.KEY_SUMMON_BLADE.isDown(), InputCommand.M_DOWN);
        return commands;
    }

    private static void addIfDown(EnumSet<InputCommand> commands, boolean isDown, InputCommand command) {
        if (isDown) {
            commands.add(command);
        }
    }
}