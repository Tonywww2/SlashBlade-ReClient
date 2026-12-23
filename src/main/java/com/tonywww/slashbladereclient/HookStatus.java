package com.tonywww.slashbladereclient;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Takes over only when every hook is in place. A hook another mod or an update has broken leaves its handler in the
 * class without a caller; that is found here while the class loads, and input then stays with SlashBlade.
 */
public final class HookStatus implements IMixinConfigPlugin {
    /** Without these only slashes and their sounds come from the server again, one round trip late. */
    private static final Set<String> SLASH_MIXINS = Set.of("SlashMixin", "SlashSoundMixin", "ClientLevelMixin",
            "TimeLineTickActionMixin");

    private static final Set<String> BROKEN = new TreeSet<>();
    private static final Set<String> BROKEN_SLASHES = new TreeSet<>();
    private static boolean reported;
    private static boolean slashesReported;

    public static boolean ok() {
        if (BROKEN.isEmpty()) {
            return true;
        }
        if (!reported) {
            reported = true;
            SlashBladeReClient.LOGGER.error("Input takeover is off, these hooks could not be applied: {}", BROKEN);
        }
        return false;
    }

    public static boolean slashes() {
        if (BROKEN_SLASHES.isEmpty()) {
            return true;
        }
        if (!slashesReported) {
            slashesReported = true;
            SlashBladeReClient.LOGGER.error("Slashes wait for the server, these hooks could not be applied: {}", BROKEN_SLASHES);
        }
        return false;
    }

    @Override
    public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {
        Set<String> handlers = new HashSet<>();
        for (MethodNode method : node.methods) {
            // Mixin renames injected handlers to <kind>$<id>$<original name>.
            if (method.name.contains("$reclient$") && !method.name.startsWith("reclient$")) {
                handlers.add(method.name);
            }
        }
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                if (insn instanceof MethodInsnNode call && call.getOpcode() != Opcodes.INVOKEINTERFACE) {
                    handlers.remove(call.name);
                }
            }
        }
        Set<String> broken = SLASH_MIXINS.contains(mixin.substring(mixin.lastIndexOf('.') + 1)) ? BROKEN_SLASHES : BROKEN;
        for (String handler : handlers) {
            broken.add(target + "." + handler.substring(handler.indexOf("$reclient$") + 1));
        }
    }

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {
    }
}
