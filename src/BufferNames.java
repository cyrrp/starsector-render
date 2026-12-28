package com.genir.renderer.bridge.context.stall;

import java.util.Stack;
import org.lwjgl.opengl.GL15;

public final class BufferNames {
    // Main render thread before Display.destroy. The generator lock excludes consumers.
    // A name outside the cache can belong to a client even if glIsBuffer returns false.
    public static void releaseUnused(Stack<Integer> cache) {
        while (!cache.empty()) {
            int name = cache.pop();
            if (name != 0 && !GL15.glIsBuffer(name)) GL15.glDeleteBuffers(name);
        }
    }
}
