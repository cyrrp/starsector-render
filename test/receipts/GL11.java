package org.lwjgl.opengl;

// Only the lazy commit's forceDraw and state save/restore.
public class GL11 {
    public static boolean missing;
    public static String glGetString(int n) { return missing ? null : "stub" + n; }
    public static void stub() {}
    public static void glFlush() {}
    public static int glGetError() { return 0; }
    public static int glGenTextures() { return 1; }
    public static int glGetInteger(int key) { return 0; }
    public static void glPushAttrib(int mask) {}
    public static void glPopAttrib() {}
    public static void glEnable(int what) {}
    public static void glBlendFunc(int a, int b) {}
    public static void glBegin(int mode) {}
    public static void glEnd() {}
    public static void glVertex2f(float x, float y) {}
    public static void glTexCoord2f(float s, float t) {}
    public static void glBindTexture(int target, int id) {}
}
