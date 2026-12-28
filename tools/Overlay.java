import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Apply the tested startup changes to compiled FR classes before packaging. */
public final class Overlay {
    private static final String FR = "com/genir/renderer/", BR = FR + "bridge/", CTX = BR + "context/",
        EXEC = CTX + "Executor", FRAME = CTX + "Frame", CONTEXT = CTX + "Context", QUEUE = CTX + "LoadingQueue",
        GEN = CTX + "stall/ResourceGenerator", MIP = BR + "commands/Mipmap",
        LOADER = FR + "overrides/loading/ResourceLoaderState", SPRITE = "L" + FR + "overrides/render/Sprite;",
        MAP = "(Ljava/util/Map;)V", FUT = "Ljava/util/concurrent/Future;", SER = "Ljava/util/concurrent/ExecutorService;",
        CAL = "Ljava/util/concurrent/Callable;", IMAGE = "(IIIIIIIILjava/nio/ByteBuffer;",
        AGENT = FR + "agent/transformations/";

    private static void edit(Path files, String name, Consumer<ClassNode> mutate) throws IOException {
        var path = files.resolve(name + ".class");
        var reader = new ClassReader(Files.readAllBytes(path));
        var node = new ClassNode();
        reader.accept(node, 0);
        if (!name.equals(node.name)) throw new IllegalStateException(name);
        mutate.accept(node);
        var writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        Files.write(path, writer.toByteArray());
    }

    private static MethodNode method(ClassNode n, String name, String desc) {
        return n.methods.stream().filter(m -> m.name.equals(name) && m.desc.equals(desc)).findFirst().orElseThrow();
    }

    private static MethodInsnNode call(MethodNode m, String owner, String name, String desc) {
        var hits = Arrays.stream(m.instructions.toArray()).filter(MethodInsnNode.class::isInstance)
                .map(MethodInsnNode.class::cast).filter(c -> c.owner.equals(owner) && c.name.equals(name)
                && c.desc.equals(desc)).toList();
        if (hits.size() != 1) throw new IllegalStateException(m.name + " -> " + owner + "." + name);
        return hits.get(0);
    }

    private static MethodInsnNode hook(String owner, String name, String desc) {
        return new MethodInsnNode(INVOKESTATIC, owner, name, desc, false);
    }

    private static InsnList finish() {
        var code = new InsnList();
        code.add(hook(CTX + "DeferredDDS", "end", "()V"));
        code.add(hook(QUEUE, "end", "()V"));
        code.add(hook(MIP, "end", "()V"));
        return code;
    }

    private static void loader(ClassNode n) {
        method(n, "initFastRendering", "()V").instructions.insert(
                hook(FR + "overrides/loading/textures/NormalMaps", "resume", "()V"));
        var init = method(n, "init", MAP);
        var main = call(init, LOADER, "initMain", MAP);
        var ins = init.instructions;
        AbstractInsnNode handler = init.tryCatchBlocks.stream().filter(b -> "java/lang/Throwable".equals(b.type)
            && ins.indexOf(b.start) < ins.indexOf(main) && ins.indexOf(b.end) > ins.indexOf(main))
            .findFirst().orElseThrow().handler;
        while (handler.getOpcode() < 0) handler = handler.getNext();
        ins.insertBefore(handler, finish());
        ins.insertBefore(main, hook(MIP, "start", "()V"));
        ins.insert(main, finish());

        var load = method(n, "initMain", MAP);
        var reserve = call(load, GEN, "reserve", "(I)V");
        var tex = (FieldInsnNode)reserve.getPrevious().getPrevious();
        var context = (VarInsnNode)tex.getPrevious();
        if (!tex.owner.equals(CONTEXT) || !tex.name.equals("texGenerator") || context.getOpcode() != ALOAD)
            throw new IllegalStateException("Unexpected texture reservation");
        var code = new InsnList();
        code.add(new VarInsnNode(ALOAD, context.var));
        code.add(new FieldInsnNode(GETFIELD, CONTEXT, "bufferGenerator", tex.desc));
        code.add(new IntInsnNode(BIPUSH, 16));
        code.add(new MethodInsnNode(INVOKEVIRTUAL, GEN, "reserve", "(I)V", false));
        code.add(new VarInsnNode(ALOAD, context.var));
        code.add(new FieldInsnNode(GETFIELD, CONTEXT, "exec", "L" + EXEC + ";"));
        for (String field : List.of("barBg", "title", "bar")) {
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new FieldInsnNode(GETFIELD, LOADER, field, SPRITE));
        }
        // FR copies the override and rewrites all three sprite descriptors to com.fs.graphics.Sprite.
        code.add(hook(QUEUE, "begin", "(Ljava/lang/Object;" + SPRITE.repeat(3) + ")V"));
        load.instructions.insert(reserve, code);

        var draw = method(n, "renderLoadingBarAndSleep", "(J)V");
        draw.instructions.insertBefore(call(draw, EXEC, "injectOutOfOrder", "(" + CAL + ")" + FUT),
            hook(QUEUE, "bar", "(" + CAL + ")" + CAL));
    }

    private static void deferredTextures(Path files) throws IOException {
        String manager = CTX + "TextureManager", commit = manager + "$TextureManager$commitTexture";
        String dds = CTX + "DeferredDDS";
        edit(files, manager + "$TextureCallbacks", n -> {
            method(n, "texData", "()L" + FR + "overrides/loading/textures/TextureData;");
            n.interfaces.add(dds + "$Upload");
        });
        edit(files, manager, n -> {
            n.interfaces.add(dds + "$Registry");
            var lookup = n.visitMethod(ACC_PUBLIC | ACC_FINAL, "pendingDDS", "(ILjava/lang/Object;)Ljava/lang/Object;", null, null);
            lookup.visitVarInsn(ILOAD, 1);
            lookup.visitVarInsn(ALOAD, 2);
            lookup.visitVarInsn(ALOAD, 0);
            lookup.visitFieldInsn(GETFIELD, manager, "texturesState", "[L" + manager + "$TextureState;");
            lookup.visitVarInsn(ALOAD, 0);
            lookup.visitFieldInsn(GETFIELD, manager, "loadersCache", "Ljava/util/Map;");
            lookup.visitMethodInsn(INVOKESTATIC, dds, "lookup",
                "(ILjava/lang/Object;[Ljava/lang/Enum;Ljava/util/Map;)Ljava/lang/Object;", false);
            lookup.visitInsn(ARETURN);
            lookup.visitMaxs(4, 3);
            lookup.visitEnd();
            var remove = method(n, "doNotManageTexture", "(I)V");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new VarInsnNode(ILOAD, 1));
            code.add(hook(dds, "modified", "(L" + manager + ";I)V"));
            remove.instructions.insert(code);
        });
        edit(files, CTX + "TextureReadManager", n -> {
            var read = method(n, "glGetTexImage", "(L" + CONTEXT + ";IIIILjava/nio/FloatBuffer;)V");
            var binding = call(read, "org/lwjgl/opengl/GL11", "glGetInteger", "(I)I");
            var init = call(read, n.name, "init", "()V");
            var bound = (VarInsnNode) binding.getNext();
            if (bound.getOpcode() != ISTORE || bound.var != 7 || !((LdcInsnNode)binding.getPrevious()).cst.equals(32873))
                throw new IllegalStateException("FR readback binding");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 1));
            for (int slot : new int[]{7, 8, 9}) code.add(new VarInsnNode(ILOAD, slot));
            code.add(hook(dds, "readback", "(L" + CONTEXT + ";III)V"));
            read.instructions.insertBefore(init.getPrevious(), code);
        });
        edit(files, commit, n -> {
            var run = method(n, "run", "(L" + CONTEXT + ";[FI)V");
            var accept = call(run, "java/util/function/Consumer", "accept", "(Ljava/lang/Object;)V");
            var bytes = (VarInsnNode)accept.getPrevious();
            var fn = (FieldInsnNode)bytes.getPrevious();
            var loaders = (FieldInsnNode)fn.getPrevious();
            if (bytes.getOpcode() != ALOAD || !fn.name.equals("commitFn") || !loaders.name.equals("loaders")
                    || !loaders.owner.equals(commit) || !loaders.desc.equals("L" + manager + "$TextureCallbacks;"))
                throw new IllegalStateException("DDS commit");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new FieldInsnNode(GETFIELD, commit, loaders.name, loaders.desc));
            code.add(new VarInsnNode(ALOAD, bytes.var));
            code.add(hook(CTX + "DeferredDDS", "committed", "(Ljava/lang/Object;[B)V"));
            run.instructions.insert(accept, code);
        });
    }

    private static void normals(Path files) throws IOException {
        String tex = FR + "overrides/loading/textures/", api = tex + "NormalMaps";
        String data = tex + "TextureData", string = "Ljava/lang/String;";
        edit(files, tex + "TextureLoader", n -> {
            var read = method(n, "loadTextureData", "(" + string.repeat(2) + ")L" + data + ";");
            var input = call(read, "java/io/BufferedInputStream", "<init>", "(Ljava/io/InputStream;)V");
            var stream = (VarInsnNode)input.getPrevious();
            var make = (TypeInsnNode)stream.getPrevious().getPrevious();
            if (stream.getOpcode() != ALOAD || stream.var != 4 || make.getOpcode() != NEW
                    || !make.desc.equals(input.owner)) throw new IllegalStateException("FR PNG stream");
            var code = new InsnList();
            var original = new LabelNode();
            for (int slot : new int[]{1, 2, stream.var}) code.add(new VarInsnNode(ALOAD, slot));
            code.add(hook(api, "read", "(" + string.repeat(2) + "Ljava/io/InputStream;)L" + data + ";"));
            code.add(new InsnNode(DUP));
            code.add(new JumpInsnNode(IFNULL, original));
            code.add(new InsnNode(ARETURN));
            code.add(original);
            code.add(new FrameNode(F_SAME1, 0, null, 1, new Object[]{data}));
            code.add(new InsnNode(POP));
            read.instructions.insertBefore(make, code);
        });
        edit(files, CTX + "stall/TextureTracker", n -> {
            var read = method(n, "getTextureData", "(L" + CONTEXT + ";III)Ljava/lang/Integer;");
            var formats = Arrays.stream(read.instructions.toArray()).filter(i -> i instanceof FieldInsnNode f
                    && f.getOpcode() == GETFIELD && f.owner.equals(n.name + "$TexData")
                    && f.name.equals("internalformat") && f.desc.equals("I")).toList();
            if (formats.size() != 1 || !(formats.get(0).getNext() instanceof MethodInsnNode box)
                    || !box.owner.equals("java/lang/Integer") || !box.name.equals("valueOf")
                    || !box.desc.equals("(I)Ljava/lang/Integer;")) throw new IllegalStateException("FR format cache");
            read.instructions.set(box, hook(api, "format", box.desc));
        });
        edit(files, tex + "TextureBuilder", n -> {
            var upload = method(n, "uploadTexture", "(" + string + "IL" + data + ";)V");
            var code = new InsnList();
            var original = new LabelNode();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new VarInsnNode(ILOAD, 1));
            code.add(new VarInsnNode(ALOAD, 2));
            code.add(hook(api, "upload", "(" + string + "IL" + data + ";)Z"));
            code.add(new JumpInsnNode(IFEQ, original));
            code.add(new InsnNode(RETURN));
            code.add(original);
            code.add(new FrameNode(F_SAME, 0, null, 0, null));
            upload.instructions.insert(code);
        });
    }

    public static void main(String[] args) throws IOException {
        Path files = Path.of(args[0]);
        boolean linux = args[1].equals("linux");
        if (linux) edit(files, FR + "overrides/loading/textures/DDSIntegration", n -> {
            var m = method(n, "readDDSMetadata", "(Ljava/util/List;)Ljava/util/Map;");
            var parsed = call(m, "org/json/JSONArray", "<init>", "(Ljava/lang/String;)V");
            var file = (VarInsnNode)call(m, "java/io/File", "toPath", "()Ljava/nio/file/Path;").getPrevious();
            if (file.getOpcode() != ALOAD) throw new IllegalStateException("DDS metadata source");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, file.var));
            code.add(hook(FR + "overrides/loading/textures/LinuxDDSPaths", "prepare",
                    "(Lorg/json/JSONArray;Ljava/io/File;)Lorg/json/JSONArray;"));
            m.instructions.insert(parsed, code);
        });
        edit(files, LOADER, Overlay::loader);
        deferredTextures(files);
        normals(files);
        edit(files, FR + "async/ExecutorFactory", n -> {
            var m = method(n, "newExecutor", "(ILjava/lang/String;Ljava/lang/Thread$UncaughtExceptionHandler;)" + SER);
            var factory = call(m, "java/util/concurrent/Executors", "newFixedThreadPool",
                    "(ILjava/util/concurrent/ThreadFactory;)" + SER);
            m.instructions.insertBefore(factory, new VarInsnNode(ALOAD, 1));
            m.instructions.set(factory, hook(QUEUE, "create", "(ILjava/util/concurrent/ThreadFactory;Ljava/lang/String;)" + SER));
        });
        edit(files, EXEC, n -> {
            var swap = method(n, "swapFrames", "()V");
            var submit = call(swap, "java/util/concurrent/ExecutorService", "submit", "(Ljava/lang/Runnable;)" + FUT);
            swap.instructions.insertBefore(submit, new VarInsnNode(ALOAD, 0));
            swap.instructions.insertBefore(submit, new VarInsnNode(ALOAD, 1));
            swap.instructions.set(submit, hook(QUEUE, "frame",
                    "(" + SER + "Ljava/lang/Runnable;Ljava/lang/Object;L" + FRAME + ";)" + FUT));
            var run = method(n, "executeCommands", "(L" + FRAME + ";)V");
            var commands = call(run, FRAME, "getCommands", "()[L" + BR + "interfaces/GLCommand;");
            var code = new InsnList();
            code.add(new InsnNode(DUP));
            code.add(new VarInsnNode(ALOAD, 1));
            code.add(new MethodInsnNode(INVOKEVIRTUAL, FRAME, "getCommandsSize", "()I", false));
            code.add(hook(MIP, "frame", "([Ljava/lang/Object;I)V"));
            run.instructions.insert(commands, code);
        });
        edit(files, BR + "commands/GL11$1glTexImage2D", n -> {
            var m = method(n, "run", "(L" + CONTEXT + ";[FI)V");
            var image = call(m, "org/lwjgl/opengl/GL11", "glTexImage2D", IMAGE + ")V");
            m.instructions.insertBefore(image, new VarInsnNode(ALOAD, 0));
            m.instructions.set(image, hook(MIP, "upload", IMAGE + "Ljava/lang/Object;)V"));
        });
        edit(files, GEN, n -> {
            var release = n.visitMethod(ACC_PUBLIC | ACC_SYNCHRONIZED, "releaseUnusedBuffers", "()V", null, null);
            release.visitVarInsn(ALOAD, 0);
            release.visitFieldInsn(GETFIELD, GEN, "cache", "Ljava/util/Stack;");
            release.visitMethodInsn(INVOKESTATIC, CTX + "stall/BufferNames", "releaseUnused", "(Ljava/util/Stack;)V", false);
            release.visitInsn(RETURN);
            release.visitMaxs(1, 1);
            release.visitEnd();
        });
        edit(files, CONTEXT, n -> {
            var destroy = method(n, "destroy", "()V");
            var exit = call(destroy, "org/lwjgl/opengl/Display", "destroy", "()V");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 0));
            code.add(new FieldInsnNode(GETFIELD, CONTEXT, "bufferGenerator", "L" + GEN + ";"));
            code.add(new MethodInsnNode(INVOKEVIRTUAL, GEN, "releaseUnusedBuffers", "()V", false));
            destroy.instructions.insertBefore(exit, code);
        });
        edit(files, AGENT + "TransformerAdder", n -> {
            var m = method(n, "accept", "(Ljava/lang/Object;)V");
            var code = new InsnList();
            code.add(new VarInsnNode(ALOAD, 2));
            code.add(new TypeInsnNode(NEW, AGENT + "AudioAllocation"));
            code.add(new InsnNode(DUP));
            code.add(new MethodInsnNode(INVOKESPECIAL, AGENT + "AudioAllocation", "<init>", "()V", false));
            code.add(new InsnNode(ICONST_0));
            code.add(new MethodInsnNode(INVOKEINTERFACE, "java/lang/instrument/Instrumentation", "addTransformer",
                "(Ljava/lang/instrument/ClassFileTransformer;Z)V", true));
            var last = m.instructions.getLast();
            while (last.getOpcode() < 0) last = last.getPrevious();
            if (last.getOpcode() != RETURN) throw new IllegalStateException("Transformer registration");
            m.instructions.insertBefore(last, code);
        });
    }
}
