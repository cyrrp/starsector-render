package com.genir.renderer.overrides.render;

import com.genir.renderer.bridge.context.Context;
import com.genir.renderer.bridge.context.Matrix;
import org.lwjgl.opengl.GL11;

import java.util.Arrays;

/**
 * Collects textured quads with a colour for each corner and draws them in few calls.
 * Rendering thread only. Knows nothing about ships or effects, only about drawing state.
 * <p>
 * QuadInstances and ParticleRenderer are cheaper for quads with a single tint. This class is for
 * gradients, and for geometry that replaces glBegin/glEnd blocks.
 * <p>
 * Everything between begin and flush shares one blend mode. Additive quads are grouped by texture,
 * because their order does not change the picture. With any other blend mode, a new texture starts
 * a new draw, so the order is kept. The caller flushes before any other state changes.
 */
public final class QuadBatcher {
    private static final int VERTEX_SIZE = 9;
    private static final int QUAD_SIZE = VERTEX_SIZE * 4;

    private static final class Batch {
        int texture;
        int size;
        float[] data = new float[1024];
    }

    private Batch[] batches = {new Batch(), new Batch(), new Batch(), new Batch()};
    private int used;
    private int blendSrc, blendDst;
    private boolean anyOrder;
    private Batch batch;

    // State of the next corner, as in OpenGL.
    public float r, g, b, a, s, t;

    private final float[] edge = new float[VERTEX_SIZE * 2];
    private int stripVertices;

    public long draws, quads;

    public void begin(int blendSrc, int blendDst) {
        this.blendSrc = blendSrc;
        this.blendDst = blendDst;
        anyOrder = blendDst == GL11.GL_ONE;
        used = 0;
        batch = null;
    }

    public void texture(int id) {
        for (int i = anyOrder ? 0 : Math.max(0, used - 1); i < used; i++) {
            if (batches[i].texture == id) {
                batch = batches[i];
                return;
            }
        }
        if (used == batches.length) {
            batches = Arrays.copyOf(batches, used * 2);
            for (int i = used; i < batches.length; i++) batches[i] = new Batch();
        }
        batch = batches[used++];
        batch.texture = id;
        batch.size = 0;
    }

    /**
     * Axis-aligned in local space. Same corner order as Sprite.
     */
    public void quad(Matrix m, float width, float height, float left, float bottom, float right, float top) {
        float[] v = reserve();
        int o = batch.size;
        s = left;
        t = bottom;
        corner(m, v, o, 0, 0);
        t = top;
        corner(m, v, o + VERTEX_SIZE, 0, height);
        s = right;
        corner(m, v, o + VERTEX_SIZE * 2, width, height);
        t = bottom;
        corner(m, v, o + VERTEX_SIZE * 3, width, 0);
        batch.size += QUAD_SIZE;
    }

    public void beginStrip() {
        stripVertices = 0;
    }

    /**
     * GL_QUAD_STRIP. Each further pair of vertices closes a quad with the previous pair: 0 1 3 2, 2 3 5 4.
     */
    public void stripVertex(Matrix m, float x, float y) {
        int index = stripVertices++;
        int half = (index & 1) * VERTEX_SIZE;
        if (index >= 2 && half == 0) {
            // The previous pair is still in the edge buffer.
            System.arraycopy(edge, 0, reserve(), batch.size, VERTEX_SIZE * 2);
        }
        corner(m, edge, half, x, y);
        if (index >= 2 && half != 0) {
            System.arraycopy(edge, VERTEX_SIZE, batch.data, batch.size + VERTEX_SIZE * 2, VERTEX_SIZE);
            System.arraycopy(edge, 0, batch.data, batch.size + VERTEX_SIZE * 3, VERTEX_SIZE);
            batch.size += QUAD_SIZE;
        }
    }

    /**
     * Draws everything and returns the texture left bound, or -1.
     */
    public int flush(Context ctx) {
        ctx.attribManager.glEnable(GL11.GL_TEXTURE_2D);
        ctx.attribManager.glEnable(GL11.GL_BLEND);
        ctx.attribManager.glBlendFunc(blendSrc, blendDst);

        var out = ctx.vertexInterceptor;
        int bound = -1;
        for (int k = 0; k < used; k++) {
            Batch batch = batches[k];
            if (batch.size == 0) continue;
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, bound = batch.texture);
            float[] v = batch.data;
            out.glBegin(GL11.GL_QUADS);
            for (int o = 0; o < batch.size; o += VERTEX_SIZE) {
                out.glColor4f(v[o + 3], v[o + 4], v[o + 5], v[o + 6]);
                out.glTexCoord4f(v[o + 7], v[o + 8], 0, 1);
                out.gpuVertex(v[o], v[o + 1], v[o + 2]); // Already transformed.
            }
            out.glEnd();
            draws++;
            quads += batch.size / QUAD_SIZE;
        }
        used = 0;
        batch = null;
        return bound;
    }

    private float[] reserve() {
        if (batch.data.length < batch.size + QUAD_SIZE) {
            batch.data = Arrays.copyOf(batch.data, batch.data.length * 2);
        }
        return batch.data;
    }

    private void corner(Matrix m, float[] v, int o, float x, float y) {
        v[o] = x * m.m00 + y * m.m01 + m.m03;
        v[o + 1] = x * m.m10 + y * m.m11 + m.m13;
        v[o + 2] = x * m.m20 + y * m.m21 + m.m23;
        v[o + 3] = r;
        v[o + 4] = g;
        v[o + 5] = b;
        v[o + 6] = a;
        v[o + 7] = s;
        v[o + 8] = t;
    }
}
