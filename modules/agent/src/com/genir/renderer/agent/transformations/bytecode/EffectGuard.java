package com.genir.renderer.agent.transformations.bytecode;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.Map;
import java.util.Set;

/**
 * Makes the game ask CombatDetail before it creates a cosmetic particle. A particle the preset leaves out
 * then costs one check, instead of being positioned, colored, created, moved and only skipped when drawn.
 * <p>
 * Code that is not listed here still asks when it adds a particle to its group.
 */
public final class EffectGuard {
    private static final String DETAIL = "com/genir/renderer/overrides/CombatDetail";
    private static final String GROUP = "com/fs/graphics/particle/DynamicParticleGroup";

    private record Guard(String check, Set<String> methods, String afterField) {
    }

    private static final Map<String, Guard> GUARDS = Map.of(
            "com/fs/starfarer/combat/entities/ContrailEmitter", new Guard("skipTrail", Set.of("emit"), null),
            // The emitter stops by its own clock, so that has to advance first.
            "com/fs/starfarer/renderers/fx/SmokeEmitter", new Guard("skipParticle", Set.of("emit"), "totalElapsed"),
            "com/fs/starfarer/renderers/damage/DebrisParticleSystem", new Guard("skipDebris", Set.of("spawnDebris"), null),
            "com/fs/starfarer/combat/CombatEngine", new Guard("skipParticle", Set.of("addSmoothParticle", "addSmokeParticle",
                    "addNebulaParticle", "addNebulaSmoothParticle", "addSwirlyNebulaParticle", "addNebulaSmokeParticle"), null)
    );

    private EffectGuard() {
    }

    public static boolean handles(String className) {
        return GUARDS.containsKey(className);
    }

    public static byte[] guard(String className, byte[] bytes) {
        Guard guard = GUARDS.get(className);
        ClassReader reader = new ClassReader(bytes);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);

        boolean changed = false;
        for (MethodNode method : node.methods) {
            if (guard.methods.contains(method.name) && method.desc.endsWith(")V")) changed |= guard(method, guard);
        }
        if (!changed) return bytes;

        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean guard(MethodNode method, Guard guard) {
        AbstractInsnNode field = null;
        boolean adds = false;
        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && isAdd(call)) adds = true;
            if (field == null && instruction.getOpcode() == Opcodes.PUTFIELD
                    && ((FieldInsnNode) instruction).name.equals(guard.afterField)) field = instruction;
        }
        // Overloads that only call another one are left alone, so each particle is decided once.
        if (!adds || guard.afterField != null && field == null) return false;

        for (AbstractInsnNode instruction : method.instructions) {
            if (instruction instanceof MethodInsnNode call && isAdd(call)) call.name = "addChosen";
        }

        LabelNode create = new LabelNode();
        InsnList check = new InsnList();
        check.add(new MethodInsnNode(Opcodes.INVOKESTATIC, DETAIL, guard.check, "()Z", false));
        check.add(new JumpInsnNode(Opcodes.IFEQ, create));
        check.add(new InsnNode(Opcodes.RETURN));
        check.add(create);
        check.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        if (field == null) method.instructions.insert(check);
        else method.instructions.insert(field, check);
        return true;
    }

    private static boolean isAdd(MethodInsnNode call) {
        return call.owner.equals(GROUP) && call.name.equals("add");
    }
}
