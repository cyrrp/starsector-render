package org.lwjgl.opengl;

import java.nio.ByteBuffer;

public final class GL13 {
    public static volatile int calls;
    public static void glCompressedTexImage2D(int target, int level, int format, int w, int h, int border, ByteBuffer b) {
        if (target != 3553 || format != 0x8e8c || border != 0 || GL11.auto || !b.isDirect()
                || b.remaining() != 16*((w+3)/4)*((h+3)/4) || w != 8>>level || h != w) throw new AssertionError();
        calls++;
        GL11.format(format);
    }
}
