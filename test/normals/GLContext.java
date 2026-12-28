package org.lwjgl.opengl;

public final class GLContext {
    private static final ContextCapabilities caps = new ContextCapabilities();
    public static ContextCapabilities getCapabilities() { return caps; }
}
