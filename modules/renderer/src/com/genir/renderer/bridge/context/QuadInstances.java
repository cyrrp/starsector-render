package com.genir.renderer.bridge.context;

import com.genir.renderer.BufferUtil;
import com.genir.renderer.bridge.interfaces.GLCommand;
import com.genir.renderer.overrides.render.Sprite.Sprite$render;
import org.lwjgl.opengl.*;

import java.nio.FloatBuffer;
import java.util.function.Consumer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** Render-thread only. No sorting, no deferred state changes, no shared GL objects. */
public final class QuadInstances {
    private static final boolean ENABLED = Boolean.getBoolean("fr.gpu");
    static final boolean SPRITES = ENABLED && !Boolean.getBoolean("fr.gpu.noSprites");
    private static final boolean PARTICLES = ENABLED && !Boolean.getBoolean("fr.gpu.noParticles");
    private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");
    private static final int MIN_SPRITES = Math.max(2, Integer.getInteger("fr.gpu.minSprites", 8));
    private static final int MIN_PARTICLES = Math.max(1, Integer.getInteger("fr.gpu.minParticles", 64));
    private static final int PARTICLE = 13, SPRITE = 15;
    private int program, vbo, sprites, particles;
    private boolean failed;
    private FloatBuffer data;
    private long draws, spriteCount, particleCount, spriteDraws;

    // The first 13 floats are exactly ParticleRenderer's snapshot format. Sprite
    // regions supply two extra floats for the offset from their rotation pivot.
    // Leave the compatibility fragment pipeline in charge of texture and alpha.
    private static final String SOURCE = """
            #version 330 compatibility
            layout(location=0) in vec4 tint;
            layout(location=1) in vec4 uv;
            layout(location=2) in vec3 centerAngle;
            layout(location=3) in vec2 extent;
            layout(location=4) in vec2 pivotOffset;
            uniform bool sprite;
            const vec2 corners[4] = vec2[4](vec2(0,0),vec2(0,1),vec2(1,1),vec2(1,0));
            void main() {
                vec2 corner = corners[gl_VertexID];
                vec2 p = corner * extent + (sprite ? pivotOffset : -0.5 * extent);
                float a = radians(centerAngle.z);
                float c = cos(a), s = sin(a);
                vec2 xy = centerAngle.xy + mat2(c, s, -s, c) * p;
                vec4 v = vec4(xy, 0.0, 1.0);
                gl_Position = gl_ModelViewProjectionMatrix * v;
                gl_ClipVertex = gl_ModelViewMatrix * v;
                gl_FrontColor = gl_BackColor = tint;
                gl_TexCoord[0] = gl_TextureMatrix[0] * vec4(uv.xy + corner * uv.zw, 0.0, 1.0);
            }
            """;
    private int spriteUniform;

    static int runLength(Sprite$render first, GLCommand[] commands, int from, int end) {
        int i = from + 1;
        while (i < end && commands[i] instanceof Sprite$render next &&
                next.textureID == first.textureID && next.bind == first.bind &&
                next.texClamp == first.texClamp && next.blendSrc == first.blendSrc &&
                next.blendDest == first.blendDest) i++;
        return i - from;
    }

    int sprites(Context ctx, Sprite$render first, GLCommand[] commands, int from, int end) {
        if (!ctx.isMain || failed || end - from < MIN_SPRITES || !(commands[from + 1] instanceof Sprite$render)) return 0;
        int count = runLength(first, commands, from, end);
        if (count < MIN_SPRITES || !ready(ctx)) return 0;

        FloatBuffer dest = reserve(count * SPRITE);
        for (int i = from; i < from + count; i++) {
            Sprite$render q = (Sprite$render) commands[i];
            boolean hasPivot = q.centerX != -1 && q.centerY != -1;
            float halfW = q.spriteWidth * .5f, halfH = q.spriteHeight * .5f;
            dest.put(q.r).put(q.g).put(q.b).put(q.a);
            dest.put(q.texX).put(q.texY).put(q.texWidth).put(q.texHeight);
            dest.put(q.spriteX + halfW).put(q.spriteY + halfH).put(q.angle);
            dest.put(q.quadWidth).put(q.quadHeight);
            dest.put(q.quadX - (hasPivot ? q.centerX : halfW)).put(q.quadY - (hasPivot ? q.centerY : halfH));
        }

        if (first.bind) glBindTexture(GL_TEXTURE_2D, first.textureID);
        if (first.texClamp) wrap(GL12.GL_CLAMP_TO_EDGE);
        ctx.attribManager.glEnable(GL_TEXTURE_2D);
        ctx.attribManager.glEnable(GL_BLEND);
        ctx.attribManager.glBlendFunc(first.blendSrc, first.blendDest);
        ctx.attribManager.applyDrawAttribs();
        boolean cpu = ctx.matrixManager.setCPUMode(false);
        try {
            draw(true, count);
        } finally {
            ctx.matrixManager.setCPUMode(cpu);
            ctx.attribManager.glDisable(GL_BLEND);
            if (first.texClamp) wrap(GL_REPEAT);
        }

        // Match the state left behind by the final Sprite$render.run.
        Sprite$render last = (Sprite$render) commands[from + count - 1];
        ctx.drawManager.glColor4f(last.r, last.g, last.b, last.a);
        ctx.vertexInterceptor.glColor4f(last.r, last.g, last.b, last.a);
        ctx.vertexInterceptor.glTexCoord4f(last.texX + last.texWidth, last.texY, 0, 1);
        for (int i = from; i < from + count; i++) {
            Sprite$render q = (Sprite$render) commands[i];
            q.spritePool.put(q);
        }
        return count;
    }

    private static void wrap(int mode) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, mode);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, mode);
    }

    public boolean particles(Context ctx, float[] snapshot, int count, Consumer<Context> before, Consumer<Context> after) {
        if (!PARTICLES || !ctx.isMain || count < MIN_PARTICLES || !ready(ctx)) return false;
        reserve(count * PARTICLE).put(snapshot, 0, count * PARTICLE);
        before.accept(ctx);
        try {
            // Like drawExternalArray, these positions already use the GL modelview.
            draw(false, count);
        } finally {
            after.accept(ctx);
        }
        return true;
    }

    private FloatBuffer reserve(int size) {
        if (data == null || data.capacity() < size) data = BufferUtil.createFloatBuffer(Math.max(4096, size * 2));
        return data.clear();
    }

    private boolean ready(Context ctx) {
        if (failed || !ctx.attribManager.supportsQuads()) return false;
        if (!GLContext.getCapabilities().OpenGL33) {
            failed = true;
            return false;
        }
        if (glGetInteger(GL_CURRENT_PROGRAM) != 0 || glIsEnabled(GL_FOG)
                || glIsEnabled(GL_TEXTURE_GEN_S) || glIsEnabled(GL_TEXTURE_GEN_T)) return false;
        if (program == 0) {
            try {
                init();
                System.out.println("FR GPU instancing ready");
            } catch (RuntimeException | LinkageError ex) {
                failed = true;
                close();
                System.err.println("FR GPU instancing disabled: " + ex);
                return false;
            }
        }
        return true;
    }

    private void init() {
        int shader = glCreateShader(GL_VERTEX_SHADER);
        if (shader == 0) throw new IllegalStateException("Vertex shader allocation failed");
        try {
            glShaderSource(shader, SOURCE);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(glGetShaderInfoLog(shader, 2048));
            program = glCreateProgram();
            if (program == 0) throw new IllegalStateException("Program allocation failed");
            glAttachShader(program, shader);
            glLinkProgram(program);
            if (glGetProgrami(program, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(glGetProgramInfoLog(program, 2048));
            spriteUniform = glGetUniformLocation(program, "sprite");
        } finally {
            glDeleteShader(shader);
        }
        int oldArray = glGetInteger(GL_VERTEX_ARRAY_BINDING), oldBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            vbo = glGenBuffers();
            particles = glGenVertexArrays();
            sprites = glGenVertexArrays();
            if (vbo == 0 || particles == 0 || sprites == 0 || spriteUniform < 0)
                throw new IllegalStateException("Instance layout unavailable");
            layout(particles, PARTICLE);
            layout(sprites, SPRITE);
        } finally {
            glBindVertexArray(oldArray);
            glBindBuffer(GL_ARRAY_BUFFER, oldBuffer);
        }
    }

    private void layout(int vao, int stride) {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        int offset = 0;
        for (int slot = 0; offset < stride; slot++) {
            int size = slot < 2 ? 4 : slot == 2 ? 3 : 2;
            glEnableVertexAttribArray(slot);
            glVertexAttribPointer(slot, size, GL_FLOAT, false, stride * Float.BYTES, (long) offset * Float.BYTES);
            GL33.glVertexAttribDivisor(slot, 1);
            offset += size;
        }
    }

    private void draw(boolean sprite, int count) {
        int oldArray = glGetInteger(GL_VERTEX_ARRAY_BINDING), oldBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            glBindVertexArray(sprite ? sprites : particles);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, data.flip(), GL_STREAM_DRAW);
            glUseProgram(program);
            glUniform1i(spriteUniform, sprite ? 1 : 0);
            GL31.glDrawArraysInstanced(GL_TRIANGLE_FAN, 0, 4, count);
        } finally {
            glUseProgram(0);
            glBindVertexArray(oldArray);
            glBindBuffer(GL_ARRAY_BUFFER, oldBuffer);
        }
        if (STATS) {
            if (sprite) { spriteCount += count; spriteDraws++; }
            else particleCount += count;
            if (++draws == 1 || draws % 1000 == 0) report();
        }
    }

    private void report() {
        System.out.println("FR GPU instances: sprites=" + spriteCount + " draws=" + spriteDraws
                + " particles=" + particleCount + " draws=" + (draws - spriteDraws));
    }

    void close() {
        if (STATS && draws != 0) report();
        if (sprites != 0) glDeleteVertexArrays(sprites);
        if (particles != 0) glDeleteVertexArrays(particles);
        if (vbo != 0) glDeleteBuffers(vbo);
        if (program != 0) glDeleteProgram(program);
        program = vbo = sprites = particles = 0;
    }
}
