package com.genir.renderer.overrides.render;

import com.genir.renderer.bridge.context.Context;
import com.genir.renderer.bridge.context.ContextManager;
import com.genir.renderer.bridge.context.MatrixStack;
import com.genir.renderer.bridge.interfaces.DebugString;
import com.genir.renderer.bridge.interfaces.GLCommand;
import com.genir.renderer.bridge.pool.Pool;
import org.lwjgl.opengl.GL11;

import java.awt.*;
import java.util.Arrays;

/**
 * Takes the place of OpenGL in the engine flame methods of the game. See FlameRedirector in the agent.
 * <p>
 * The game's own code still decides every flame. Its calls are appended to one float array per ship
 * instead of becoming around eighty separate commands for each engine. The rendering thread replays
 * the array with the same matrix operations and draws one batch per texture.
 * <p>
 * All flame draws are additive (GL_SRC_ALPHA, GL_ONE), so grouping them by texture within an
 * uninterrupted run of flames gives the same picture as the original order.
 */
public final class EngineFlames {
    private static final int PUSH = 0, POP = 1, TRANSLATE = 2, ROTATE = 3, SCALE = 4,
            BEGIN = 5, COLOR = 6, VERTEX = 7, BIND = 8, GLOW = 9;
    private static final int LARGEST_OP = 18;

    private static final Pool pool = new Pool(Draw.class);

    // Main thread recording state. Null outside the flame methods.
    private static Draw draw;
    private static Context context;
    private static float[] data;
    private static int size;
    private static int texture;
    private static float texS, texT;
    private static int rgb, alpha;

    private EngineFlames() {
    }

    //
    // Called by the game's flame methods in place of GL11.
    //

    /**
     * Always precedes the first flame and is called once per method.
     * The arguments are verified by FlameRedirector.
     */
    public static void glBlendFunc(int src, int dst) {
        if (draw == null) {
            draw = (Draw) pool.get();
            if (draw == null) draw = new Draw();
        }
        context = ContextManager.getThreadContext();
        data = draw.data;
        size = 0;
        texture = -1;
        rgb = -1;
    }

    /**
     * Inserted before every return of the flame methods.
     */
    public static void end() {
        if (draw == null) return;

        // Keep the state visible to the client the same as after the original calls.
        context.attribTracker.glEnable(GL11.GL_TEXTURE_2D);
        context.attribTracker.glEnable(GL11.GL_BLEND);
        context.attribTracker.glBlendFuncSeparate(GL11.GL_SRC_ALPHA, GL11.GL_ONE, GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        if (texture != -1 && context.textureTracker.glBindTexture(GL11.GL_TEXTURE_2D, texture)) {
            context.attribTracker.glBindTexture(GL11.GL_TEXTURE_2D, texture);
        }
        if (rgb != -1) {
            context.colorTracker.glColor4f((rgb >> 16 & 0xFF) / 255f, (rgb >> 8 & 0xFF) / 255f, (rgb & 0xFF) / 255f, alpha / 255f);
        }

        draw.data = data;
        draw.size = size;
        context.exec.execute(draw);
        draw = null;
        context = null;
        data = null;
    }

    private static float[] reserve() {
        float[] d = data;
        if (d.length < size + LARGEST_OP) {
            d = data = Arrays.copyOf(d, d.length * 2);
        }
        return d;
    }

    /**
     * Texturing and blending are enabled for the whole command.
     */
    public static void glEnable(int cap) {
    }

    public static void glPushMatrix() {
        reserve()[size++] = PUSH;
    }

    public static void glPopMatrix() {
        reserve()[size++] = POP;
    }

    public static void glTranslatef(float x, float y, float z) {
        operation(TRANSLATE, x, y, z);
    }

    public static void glScalef(float x, float y, float z) {
        operation(SCALE, x, y, z);
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        // Flames only rotate around the Z axis.
        float[] d = reserve();
        d[size] = ROTATE;
        d[size + 1] = angle;
        size += 2;
    }

    private static void operation(int op, float x, float y, float z) {
        float[] d = reserve();
        d[size] = op;
        d[size + 1] = x;
        d[size + 2] = y;
        d[size + 3] = z;
        size += 4;
    }

    /**
     * Always GL_QUAD_STRIP.
     */
    public static void glBegin(int mode) {
        reserve()[size++] = BEGIN;
    }

    public static void glEnd() {
    }

    public static void color(Color color, int a) {
        rgb = color.getRGB() & 0xFFFFFF;
        alpha = a & 0xFF;
        float[] d = reserve();
        d[size] = COLOR;
        d[size + 1] = rgb; // 24 bits are exact in a float.
        d[size + 2] = alpha;
        size += 3;
    }

    public static void glTexCoord2f(float s, float t) {
        texS = s;
        texT = t;
    }

    public static void glVertex2f(float x, float y) {
        float[] d = reserve();
        d[size] = VERTEX;
        d[size + 1] = x;
        d[size + 2] = y;
        d[size + 3] = texS;
        d[size + 4] = texT;
        size += 5;
    }

    public static void bind(int id) {
        // Lazy uploads must be queued before the flames.
        context.textureManager.glBindTexture(context, GL11.GL_TEXTURE_2D, id);
        texture = id;
        float[] d = reserve();
        d[size] = BIND;
        d[size + 1] = Float.intBitsToFloat(id);
        size += 2;
    }

    /**
     * The round glow on top of a flame. Called by Sprite, which the agent moves to com.fs.graphics.
     */
    public static void glow(
            int id, float x, float y, float angle, float pivotX, float pivotY, float width, float height,
            float s, float t, float texWidth, float texHeight,
            float r, float g, float b, float a, boolean skip
    ) {
        context.textureManager.glBindTexture(context, GL11.GL_TEXTURE_2D, id);
        texture = id;
        float[] d = reserve();
        int n = size;
        d[n] = GLOW;
        d[n + 1] = Float.intBitsToFloat(id);
        d[n + 2] = x;
        d[n + 3] = y;
        d[n + 4] = angle;
        d[n + 5] = pivotX;
        d[n + 6] = pivotY;
        d[n + 7] = width;
        d[n + 8] = height;
        d[n + 9] = s;
        d[n + 10] = t;
        d[n + 11] = texWidth;
        d[n + 12] = texHeight;
        d[n + 13] = r;
        d[n + 14] = g;
        d[n + 15] = b;
        d[n + 16] = a;
        d[n + 17] = skip ? 1 : 0;
        size = n + 18;
    }

    /**
     * All flames of one ship or missile.
     */
    public static final class Draw implements GLCommand, DebugString {
        private float[] data = new float[1024];
        private int size;

        @Override
        public void run(Context context, float[] args, int argsOffset) {
            context.exec.flames.run(context, new GLCommand[]{this}, 0, 1);
        }

        @Override
        public String debugString(Context context, float[] args, int argsOffset) {
            return "EngineFlames[size=" + size + "]";
        }
    }

    /**
     * Rendering thread only. One per executor.
     */
    public static final class Renderer {
        private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");

        private final QuadBatcher quads = new QuadBatcher();
        private final MatrixStack matrices = new MatrixStack();
        private int bound;
        private boolean colored, textured;
        private long statShips, statRuns;

        /**
         * Draws consecutive flame commands together. Returns the number of commands processed.
         */
        public int run(Context ctx, GLCommand[] commands, int from, int end) {
            bound = -1;
            colored = textured = false;
            matrices.glLoadMatrix(ctx.matrixManager.getCPUModelView());
            quads.begin(GL11.GL_SRC_ALPHA, GL11.GL_ONE);

            int i = from;
            while (i < end && commands[i] instanceof Draw next) {
                replay(next.data, next.size);
                pool.put(next);
                i++;
            }
            int current = quads.flush(ctx);

            // Leave the same state as the original calls.
            if (bound != -1 && bound != current) GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound);
            if (colored) {
                ctx.drawManager.glColor4f(quads.r, quads.g, quads.b, quads.a);
                ctx.vertexInterceptor.glColor4f(quads.r, quads.g, quads.b, quads.a);
            }
            if (textured) ctx.vertexInterceptor.glTexCoord4f(quads.s, quads.t, 0, 1);

            if (STATS) {
                statShips += i - from;
                if (++statRuns % 20000 == 0) {
                    System.out.println("FR engine flames: ships=" + statShips + " runs=" + statRuns
                            + " draws=" + quads.draws + " quads=" + quads.quads);
                }
            }
            return i - from;
        }

        private void replay(float[] d, int size) {
            for (int i = 0; i < size; ) {
                switch ((int) d[i]) {
                    case PUSH -> {
                        matrices.glPushMatrix();
                        i++;
                    }
                    case POP -> {
                        matrices.glPopMatrix();
                        i++;
                    }
                    case TRANSLATE -> {
                        matrices.glTranslatef(d[i + 1], d[i + 2], d[i + 3]);
                        i += 4;
                    }
                    case ROTATE -> {
                        matrices.glRotatef(d[i + 1], 0, 0, 1);
                        i += 2;
                    }
                    case SCALE -> {
                        matrices.glScalef(d[i + 1], d[i + 2], d[i + 3]);
                        i += 4;
                    }
                    case BEGIN -> {
                        quads.beginStrip();
                        i++;
                    }
                    case COLOR -> {
                        int packed = (int) d[i + 1];
                        quads.r = (packed >> 16 & 0xFF) / 255f;
                        quads.g = (packed >> 8 & 0xFF) / 255f;
                        quads.b = (packed & 0xFF) / 255f;
                        quads.a = d[i + 2] / 255f;
                        colored = true;
                        i += 3;
                    }
                    case VERTEX -> {
                        quads.s = d[i + 3];
                        quads.t = d[i + 4];
                        textured = true;
                        quads.stripVertex(matrices.getMatrix(), d[i + 1], d[i + 2]);
                        i += 5;
                    }
                    case BIND -> {
                        bound = Float.floatToRawIntBits(d[i + 1]);
                        quads.texture(bound);
                        i += 2;
                    }
                    case GLOW -> {
                        glow(d, i);
                        i += 18;
                    }
                    default -> throw new IllegalStateException("Flame operation " + d[i]);
                }
            }
        }

        /**
         * Same operations as Sprite$render.
         */
        private void glow(float[] d, int i) {
            bound = Float.floatToRawIntBits(d[i + 1]);
            float left = d[i + 9], bottom = d[i + 10];
            float right = left + d[i + 11], top = bottom + d[i + 12];
            quads.r = d[i + 13];
            quads.g = d[i + 14];
            quads.b = d[i + 15];
            quads.a = d[i + 16];
            colored = textured = true;

            if (d[i + 17] == 0) {
                quads.texture(bound);
                matrices.glPushMatrix();
                matrices.glTranslatef(d[i + 2], d[i + 3], 0);
                matrices.glRotatef(d[i + 4], 0, 0, 1);
                matrices.glTranslatef(-d[i + 5], -d[i + 6], 0);
                quads.quad(matrices.getMatrix(), d[i + 7], d[i + 8], left, bottom, right, top);
                matrices.glPopMatrix();
            }

            quads.s = right;
            quads.t = bottom;
        }
    }
}
