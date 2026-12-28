package org.lwjgl.opengl;

import java.nio.ByteBuffer;
import java.util.concurrent.ConcurrentHashMap;

public final class GL11 {
    public static volatile int error, png, bound;
    static boolean auto;
    private static final ConcurrentHashMap<Integer,Integer> formats = new ConcurrentHashMap<>();
    static void format(int format) { formats.put(bound, format); }
    public static void glTexImage2D(int target, int level, int internal, int w, int h, int border, int layout,
                                   int type, ByteBuffer b) {
        if (!auto || b.remaining()!=w*h*4 || target!=3553 || level!=0 || internal!=6408 || border!=0
                || layout!=6408 || type!=5121) throw new AssertionError();
        png++;
        format(internal);
    }
    public static void glTexParameteri(int target, int key, int value) {
        if (key == 33169) auto = value != 0;
    }
    public static int glGetTexLevelParameteri(int target, int level, int key) {
        if (target == 3553 && level == 0 && (key == 4096 || key == 4097)) return 8;
        if (target != 3553 || level != 0 || key != 4099) throw new AssertionError();
        return formats.get(bound);
    }
    public static int glGenTextures() { return 1; }
    public static void glDeleteTextures(int id) {}
    public static int glGetInteger(int key) { return bound; }
    public static void glFlush() {}
    public static void glBindTexture(int t, int id) { bound = id; }
    public static void glPixelStorei(int p, int i) {}
    public static int glGetError() { int e = error; error = 0; return e; }
}
