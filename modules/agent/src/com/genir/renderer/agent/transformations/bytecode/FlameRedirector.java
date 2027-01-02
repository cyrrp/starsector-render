package com.genir.renderer.agent.transformations.bytecode;

import com.genir.renderer.agent.transformations.symbols.Symbols;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

import java.util.Set;

/**
 * Points the OpenGL calls of the game's engine flame methods at EngineFlames.
 * The code that decides the shape, colour and size of each flame is not touched.
 * <p>
 * The class is found by its flame texture, so no obfuscated names are needed. A method with
 * any OpenGL call, constant or structure not listed here is left alone and keeps drawing as before.
 */
public final class FlameRedirector {
    public static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("fr.flames"));

    private static final String GL = "com/genir/renderer/bridge/opengl/GL11";
    private static final String FLAMES = "com/genir/renderer/overrides/render/EngineFlames";
    private static final String SPRITE = "com/fs/graphics/Sprite";
    private static final String TEXTURE_PATH = "graphics/fx/engineflame32.png";
    private static final Set<String> SUPPORTED = Set.of(
            "glEnable", "glBlendFunc", "glPushMatrix", "glPopMatrix", "glTranslatef", "glRotatef",
            "glScalef", "glBegin", "glEnd", "glTexCoord2f", "glVertex2f"
    );

    private FlameRedirector() {
    }

    /**
     * Returns the new class bytes, or null when this is not the flame class.
     */
    public static byte[] redirect(String className, byte[] bytes, Symbols symbols) {
        if (!ENABLED || !className.startsWith("com/fs/starfarer/combat/entities/")) {
            return null;
        }

        ClassReader reader = new ClassReader(bytes);
        if (!hasConstant(reader, TEXTURE_PATH)) {
            return null;
        }

        ClassNode node = new ClassNode();
        reader.accept(node, 0);

        int redirected = 0;
        for (MethodNode method : node.methods) {
            if (method.desc.equals("(F)V") && isFlameMethod(method, symbols)) {
                redirect(method, symbols);
                redirected++;
            }
        }
        System.out.println("FR engine flames: batching " + redirected + " methods");
        if (redirected == 0) {
            return null;
        }

        // Existing stack map frames stay valid. Only the operand stack can get deeper.
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean hasConstant(ClassReader reader, String value) {
        char[] buffer = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int offset = reader.getItem(i);
            // CONSTANT_String is 8. Item offsets point past the tag.
            if (offset > 0 && reader.readByte(offset - 1) == 8 && value.equals(reader.readUTF8(offset, buffer))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFlameMethod(MethodNode method, Symbols symbols) {
        int blends = 0, strips = 0, glows = 0;

        for (AbstractInsnNode instruction : method.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;

            if (call.owner.startsWith("com/genir/renderer/") || call.owner.startsWith("org/lwjgl/opengl/")) {
                if (!call.owner.equals(GL) || !SUPPORTED.contains(call.name)) return false;

                switch (call.name) {
                    case "glEnable" -> {
                        int cap = constant(previous(call));
                        if (cap != 3553 && cap != 3042) return false; // GL_TEXTURE_2D, GL_BLEND
                    }
                    case "glBegin" -> {
                        if (constant(previous(call)) != 8) return false; // GL_QUAD_STRIP
                        strips++;
                    }
                    case "glBlendFunc" -> {
                        AbstractInsnNode dst = previous(call);
                        if (constant(dst) != 1 || constant(previous(dst)) != 770) return false; // GL_ONE, GL_SRC_ALPHA
                        blends++;
                    }
                }
            } else if (call.owner.equals(SPRITE)) {
                switch (call.name) {
                    case "setColor", "setAlphaMult", "setSize" -> {
                    }
                    case "renderAtCenter" -> glows++;
                    default -> {
                        return false;
                    }
                }
            } else if (call.owner.equals(symbols.TextureHandler.name) && !call.desc.equals("()V")) {
                return false;
            }
        }

        return blends == 1 && strips > 0 && glows > 0;
    }

    private static void redirect(MethodNode method, Symbols symbols) {
        for (AbstractInsnNode instruction : method.instructions.toArray()) {
            if (instruction.getOpcode() == Opcodes.RETURN) {
                method.instructions.insertBefore(instruction, call(Opcodes.INVOKESTATIC, FLAMES, "end", "()V"));
            }
            if (!(instruction instanceof MethodInsnNode call)) continue;

            if (call.owner.equals(GL)) {
                call.owner = FLAMES;

            } else if (call.owner.equals(SPRITE) && call.name.equals("renderAtCenter")) {
                call.name = "renderEngineGlow";

            } else if (call.owner.equals(symbols.TextureHandler.name)) {
                // texture.bind(), including the load of a deferred texture.
                InsnList bind = new InsnList();
                if (symbols.TextureHandler.methods.stream().anyMatch(m -> m.name.equals("loadIfDeferred") && m.desc.equals("()V"))) {
                    bind.add(new InsnNode(Opcodes.DUP));
                    bind.add(call(Opcodes.INVOKEVIRTUAL, call.owner, "loadIfDeferred", "()V"));
                }
                bind.add(call(Opcodes.INVOKEVIRTUAL, call.owner, symbols.TextureHandler_getTextureID.name, "()I"));
                bind.add(call(Opcodes.INVOKESTATIC, FLAMES, "bind", "(I)V"));
                method.instructions.insertBefore(call, bind);
                method.instructions.remove(call);

            } else if (call.owner.startsWith("com/fs/graphics/util/") && call.desc.equals("(Ljava/awt/Color;I)V")) {
                // glColor4ub with the alpha given separately.
                call.owner = FLAMES;
                call.name = "color";
            }
        }
    }

    private static MethodInsnNode call(int opcode, String owner, String name, String desc) {
        return new MethodInsnNode(opcode, owner, name, desc, false);
    }

    private static AbstractInsnNode previous(AbstractInsnNode instruction) {
        AbstractInsnNode result = instruction.getPrevious();
        while (result != null && result.getOpcode() < 0) {
            result = result.getPrevious();
        }
        return result;
    }

    private static int constant(AbstractInsnNode instruction) {
        if (instruction instanceof IntInsnNode push) return push.operand;
        if (instruction != null && instruction.getOpcode() == Opcodes.ICONST_1) return 1;
        return -1;
    }
}
