package com.genir.renderer.agent.transformations;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.Arrays;
import java.util.List;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Only AL10's two public allocation wrappers share a monitor. */
public final class AudioAllocation implements ClassFileTransformer {
    private static final String AL = "org/lwjgl/openal/AL10";

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                     ProtectionDomain domain, byte[] input) {
        if (!AL.equals(name)) return null;
        try {
            ClassReader reader = new ClassReader(input);
            ClassNode target = new ClassNode();
            reader.accept(target, 0);
            var methods = target.methods.stream().filter(m -> m.name.equals("alGenBuffers")).toList();
            if (!AL.equals(target.name) || methods.size() != 2 || methods.get(0).desc.equals(methods.get(1).desc)
                    || methods.stream().anyMatch(m -> !known(m))) throw new IllegalStateException("unknown wrappers");
            if (methods.stream().allMatch(m -> m.access == (ACC_PUBLIC | ACC_STATIC | ACC_SYNCHRONIZED))) return null;
            if (methods.stream().anyMatch(m -> m.access != (ACC_PUBLIC | ACC_STATIC)))
                throw new IllegalStateException("unexpected access");
            methods.forEach(m -> m.access |= ACC_SYNCHRONIZED);
            ClassWriter writer = new ClassWriter(reader, 0);
            target.accept(writer);
            byte[] output = writer.toByteArray();
            if (output.length != input.length) throw new IllegalStateException("length changed");
            int changes = 0;
            for (int i = 0; i < input.length; i++) {
                if (input[i] == output[i]) continue;
                if ((input[i] ^ output[i]) != ACC_SYNCHRONIZED) throw new IllegalStateException("extra edits");
                changes++;
            }
            if (changes != 2) throw new IllegalStateException("expected two flag edits");
            return output;
        } catch (RuntimeException e) {
            System.err.println("[FR] AL10 allocation synchronization skipped: " + e);
            return null;
        }
    }

    private static boolean known(MethodNode m) {
        var code = Arrays.stream(m.instructions.toArray()).filter(i -> i.getOpcode() >= 0).toList();
        var ops = code.stream().map(AbstractInsnNode::getOpcode).toList();
        var calls = code.stream().filter(MethodInsnNode.class::isInstance).map(MethodInsnNode.class::cast)
                .map(i -> i.owner + "." + i.name + i.desc).toList();
        if (code.stream().anyMatch(i -> i instanceof VarInsnNode v && v.var != 0)) return false;
        return switch (m.desc) {
            case "(Ljava/nio/IntBuffer;)V" ->
                ops.equals(List.of(ALOAD, INVOKESTATIC, ALOAD, INVOKEVIRTUAL, ALOAD, INVOKESTATIC, INVOKESTATIC, RETURN))
                && calls.equals(List.of("org/lwjgl/BufferChecks.checkDirect(Ljava/nio/IntBuffer;)V",
                    "java/nio/IntBuffer.remaining()I", "org/lwjgl/MemoryUtil.getAddress(Ljava/nio/IntBuffer;)J",
                    AL + ".nalGenBuffers(IJ)V"));
            case "()I" -> (ops.equals(List.of(ICONST_1, INVOKESTATIC, IRETURN)) ||
                    ops.equals(List.of(ICONST_1, INVOKESTATIC, ISTORE, ILOAD, IRETURN)))
                    && calls.equals(List.of(AL + ".nalGenBuffers2(I)I"));
            default -> false;
        };
    }
}
