package com.genir.renderer.bridge.commands;

import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

public final class Mipmap {
    private static final boolean ENABLED = Boolean.getBoolean("fr.generateMipmap");
    private static volatile boolean active;
    private static volatile Object candidate;

    public static void start() {
        candidate = null;
        active = ENABLED;
    }

    public static void end() {
        active = false;
        candidate = null;
    }

    // Executor holds execMutex. Frame capacity can exceed the number of commands.
    public static void frame(Object[] commands, int n) {
        if (!active) return;
        candidate = null;
        if (n < 3 || !commands[n - 1].getClass().getName().equals(
                "com.genir.renderer.bridge.commands.GL11$1glTexImage2D")) return;
        int pos = n - 2;
        if (commands[pos].getClass().getName().equals(
                "com.genir.renderer.bridge.context.stall.AttribTracker$1AttribTracker$assertTextureBinding")) pos--;
        if (pos >= 1 && commands[pos].getClass().getName().equals(
                "com.genir.renderer.bridge.commands.GL11$1glPixelStorei")
                && commands[pos - 1].getClass().getName().equals(
                "com.genir.renderer.overrides.loading.textures.TextureSetup$1TextureSetup$configure")) {
            candidate = commands[n - 1];
        }
    }

    public static void upload(int target, int level, int internal, int w, int h, int border, int format,
                              int type, ByteBuffer bytes, Object command) {
        if (!active || command != candidate || target != 3553 || level != 0 || internal != 6408
                || w <= 0 || h <= 0 || border != 0 || (format != 6407 && format != 6408)
                || type != 5121 || bytes == null) {
            GL11.glTexImage2D(target, level, internal, w, h, border, format, type, bytes);
            return;
        }
        candidate = null;
        GL11.glTexParameteri(target, 33169, 0);
        try {
            GL11.glTexImage2D(target, level, internal, w, h, border, format, type, bytes);
            GL30.glGenerateMipmap(target);
        } finally {
            GL11.glTexParameteri(target, 33169, 1);
        }
    }
}
