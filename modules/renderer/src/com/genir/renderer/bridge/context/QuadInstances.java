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
    static final boolean PRIMITIVES = ENABLED && !Boolean.getBoolean("fr.gpu.noPrimitives");
    static final boolean SPRITES = ENABLED && !Boolean.getBoolean("fr.gpu.noSprites");
    private static final boolean PARTICLES = ENABLED && !Boolean.getBoolean("fr.gpu.noParticles");
    private static final boolean CULL = Boolean.getBoolean("fr.gpu.cull");
    private static final boolean STATS = Boolean.getBoolean("fr.gpu.stats");
    private static final int MIN_SPRITES = Math.max(2, Integer.getInteger("fr.gpu.minSprites", 4));
    private static final int MIN_PARTICLES = Math.max(1, Integer.getInteger("fr.gpu.minParticles", 16));
    private static final int PARTICLE = 13, SPRITE = 15, PACKED = 20;
    private static final int MIN_PACKED = Math.max(2, Integer.getInteger("fr.atlas.minSprites", 3));
    private int atlasProgram, packed, atlasSprite, particleRect, particlePage;
    private boolean atlasFailed;
    private int program, vbo, sprites, particles;
    private boolean failed;
    private FloatBuffer data;
    private final Matrix local = new Matrix();
    private final Matrix clip = new Matrix();
    long culledSprites, culledParticles;
    private long compactDraws, compactSprites;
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
            #ifdef ATLAS
            layout(location=5) in vec4 rect;
            layout(location=6) in float page;
            uniform vec4 groupRect;
            uniform float groupPage;
            flat out vec4 region;
            flat out float layer;
            out vec2 localUV;
            out vec4 color;
            #endif
            uniform bool sprite;
            const vec2 corners[4] = vec2[4](vec2(0,0),vec2(0,1),vec2(1,1),vec2(1,0));
            void main() {
                vec2 corner = corners[gl_VertexID];
                // Conservative clip bound, including off-centre pivots and non-uniform scaling.
                // Reject the whole instance before evaluating the rotation and texture matrix.
                mat4 m = gl_ModelViewProjectionMatrix;
                vec4 origin = m * vec4(centerAngle.xy, 0.0, 1.0);
                vec2 halfSize = abs(extent) * 0.5;
                vec2 farCorner = sprite ? halfSize + abs(pivotOffset + extent * 0.5) : halfSize;
                float radius = length(farCorner);
                vec2 bound = radius * (abs(m[0].xy) + abs(m[1].xy));
                if (m[0].w == 0.0 && m[1].w == 0.0 && any(greaterThan(abs(origin.xy), vec2(origin.w) + bound + 0.0001))) {
                    gl_Position = vec4(2.0, 2.0, 0.0, 1.0);
                    gl_ClipVertex = gl_Position;
                    return;
                }
                vec2 p = corner * extent + (sprite ? pivotOffset : -0.5 * extent);
                float a = radians(centerAngle.z);
                float c = cos(a), s = sin(a);
                vec2 xy = centerAngle.xy + mat2(c, s, -s, c) * p;
                vec4 v = vec4(xy, 0.0, 1.0);
                gl_Position = gl_ModelViewProjectionMatrix * v;
                gl_ClipVertex = gl_ModelViewMatrix * v;
                vec4 mapped = gl_TextureMatrix[0] * vec4(uv.xy + corner * uv.zw, 0.0, 1.0);
                #ifdef ATLAS
                region = sprite ? rect : groupRect;
                layer = sprite ? page : groupPage;
                localUV = mapped.xy / mapped.w;
                color = tint;
                #else
                gl_FrontColor = gl_BackColor = tint;
                gl_TexCoord[0] = mapped;
                #endif
            }
            """;
    private static final String FRAGMENT = """
            #version 330 compatibility
            uniform sampler2DArray pages;
            flat in vec4 region;
            flat in float layer;
            in vec2 localUV;
            in vec4 color;
            void main() {
                vec2 coord = layer < 0.0 ? fract(localUV) : clamp(localUV, 0.0, 1.0);
                vec3 address = vec3(region.xy + coord * region.zw, abs(layer) - 1.0);
                vec2 grad = localUV * region.zw;
                gl_FragColor = textureGrad(pages, address, dFdx(grad), dFdy(grad)) * color;
            }
            """;
    private int spriteUniform;

    static int runLength(Sprite$render first, GLCommand[] commands, int from, int end) {
        int i = from + 1;
        while (i < end && commands[i] instanceof Sprite$render next &&
                !next.skipGlow && next.textureID == first.textureID && (first.bind || !next.bind) &&
                next.texClamp == first.texClamp && next.blendSrc == first.blendSrc &&
                next.blendDest == first.blendDest) i++;
        return i - from;
    }

    int sprites(Context ctx, Sprite$render first, GLCommand[] commands, int from, int end) {
        if (!ctx.isMain || failed || first.skipGlow || end - from < 2 || !(commands[from + 1] instanceof Sprite$render)) return 0;
        TextureAtlas atlas = ctx.textureManager.atlas;
        if (atlas != null && first.bind && !atlasFailed && end - from >= MIN_PACKED) {
            int n = 0, bound = first.textureID;
            while (from + n < end && commands[from + n] instanceof Sprite$render next && !next.skipGlow &&
                    (next.bind || next.textureID == bound) &&
                    next.texClamp == first.texClamp && next.blendSrc == first.blendSrc && next.blendDest == first.blendDest) {
                var region = atlas.lookup(next.textureID);
                if (region == null || next.texClamp && !region.clamp()) break;
                bound = next.textureID;
                n++;
            }
            if (n >= MIN_PACKED && ready(ctx) && atlasReady(atlas))
                return submit(ctx, first, commands, from, n, atlas);
        }
        if (end - from < MIN_SPRITES) return 0;
        int count = runLength(first, commands, from, end);
        if (count < MIN_SPRITES || !ready(ctx)) return 0;
        return submit(ctx, first, commands, from, count, null);
    }

    // The sum of the farthest local X and Y extents bounds both axes at every
    // rotation. Keep borderline instances and leave perspective to the shader.
    private boolean outside(float x, float y, float radius) {
        float cx = clip.m00 * x + clip.m01 * y + clip.m03;
        float cy = clip.m10 * x + clip.m11 * y + clip.m13;
        return Math.abs(cx) > 1.0001f + radius * (Math.abs(clip.m00) + Math.abs(clip.m01))
                || Math.abs(cy) > 1.0001f + radius * (Math.abs(clip.m10) + Math.abs(clip.m11));
    }

    private int submit(Context ctx, Sprite$render first, GLCommand[] commands, int from, int count, TextureAtlas atlas) {
        FloatBuffer dest = reserve(count * (atlas == null ? SPRITE : PACKED));
        boolean cull = CULL && ctx.matrixManager.clipTransform(clip, true);
        int visible = 0;
        int prev = first.textureID, switches = 0;
        for (int i = from; i < from + count; i++) {
            Sprite$render q = (Sprite$render) commands[i];
            boolean hasPivot = q.centerX != -1 && q.centerY != -1;
            float halfW = q.spriteWidth * .5f, halfH = q.spriteHeight * .5f;
            float dx = q.quadX - (hasPivot ? q.centerX : halfW);
            float dy = q.quadY - (hasPivot ? q.centerY : halfH);
            if (atlas != null) {
                if (prev != q.textureID) switches++;
                prev = q.textureID;
            }
            if (cull && outside(q.spriteX + halfW, q.spriteY + halfH,
                    Math.max(Math.abs(dx), Math.abs(dx + q.quadWidth))
                    + Math.max(Math.abs(dy), Math.abs(dy + q.quadHeight)))) continue;
            visible++;
            dest.put(q.r).put(q.g).put(q.b).put(q.a);
            dest.put(q.texX).put(q.texY).put(q.texWidth).put(q.texHeight);
            dest.put(q.spriteX + halfW).put(q.spriteY + halfH).put(q.angle);
            dest.put(q.quadWidth).put(q.quadHeight);
            dest.put(dx).put(dy);
            if (atlas != null) {
                var r = atlas.lookup(q.textureID);
                if (r == null) return 0; // Invalidated by a loader since the scan.
                dest.put(r.u()).put(r.v()).put(r.w()).put(r.h()).put(r.code());
            }
        }

        if (first.bind) glBindTexture(GL_TEXTURE_2D, prev);
        if (first.texClamp) wrap(GL12.GL_CLAMP_TO_EDGE);
        ctx.attribManager.glEnable(GL_TEXTURE_2D);
        ctx.attribManager.glEnable(GL_BLEND);
        ctx.attribManager.glBlendFunc(first.blendSrc, first.blendDest);
        ctx.attribManager.applyDrawAttribs();
        boolean cpu = ctx.matrixManager.setCPUMode(false);
        try {
            if (CULL) culledSprites += count - visible;
            if (visible > 0) {
                draw(true, visible, atlas, null);
                if (atlas != null) atlas.count(true, visible, switches);
            }
        } finally {
            ctx.matrixManager.setCPUMode(cpu);
            ctx.attribManager.glDisable(GL_BLEND);
            if (first.texClamp) {
                if (switches > 0) {
                    for (int i = from; i < from + count; i++) {
                        glBindTexture(GL_TEXTURE_2D, ((Sprite$render)commands[i]).textureID);
                        wrap(GL_REPEAT);
                    }
                } else wrap(GL_REPEAT);
            }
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

    // Runs too short to pay for a program switch still share a single array draw.
    // The scratch matrix never enters the GL stack. Positions and tints are always live.
    int shortSprites(Context ctx, Sprite$render first, GLCommand[] commands, int from, int end) {
        if (!ctx.isMain || first.skipGlow || !ctx.matrixManager.localModelView() || !ctx.attribManager.supportsQuads()) return 0;
        int n = runLength(first, commands, from, end);
        if (n >= MIN_SPRITES) return 0;
        if (first.bind) glBindTexture(GL_TEXTURE_2D, first.textureID);
        if (first.texClamp) wrap(GL12.GL_CLAMP_TO_EDGE);
        ctx.attribManager.glEnable(GL_TEXTURE_2D);
        ctx.attribManager.glEnable(GL_BLEND);
        ctx.attribManager.glBlendFunc(first.blendSrc, first.blendDest);
        var v = ctx.vertexInterceptor;
        v.glBegin(GL_QUADS);
        for (int i = from; i < from + n; i++) {
            Sprite$render q = (Sprite$render)commands[i];
            float hx = q.spriteWidth / 2, hy = q.spriteHeight / 2;
            boolean pivot = q.centerX != -1 && q.centerY != -1;
            local.set(ctx.matrixManager.getCPUModelView());
            local.glTranslatef(q.spriteX + hx, q.spriteY + hy, 0);
            if (q.angle != 0) local.glRotatef(q.angle, 0, 0, 1);
            local.glTranslatef(pivot ? -q.centerX : -hx, pivot ? -q.centerY : -hy, 0);
            v.glColor4f(q.r, q.g, q.b, q.a);
            float x = q.quadX, y = q.quadY, right = x + q.quadWidth, top = y + q.quadHeight;
            float s = q.texX, t = q.texY, u = s + q.texWidth, w = t + q.texHeight;
            v.corner(local, x, y, s, t);
            v.corner(local, x, top, s, w);
            v.corner(local, right, top, u, w);
            v.corner(local, right, y, u, t);
        }
        Sprite$render last = (Sprite$render) commands[from + n - 1];
        ctx.drawManager.glColor4f(last.r, last.g, last.b, last.a);
        v.glEnd();
        ctx.attribManager.glDisable(GL_BLEND);
        if (first.texClamp) wrap(GL_REPEAT);
        for (int i = from; i < from + n; i++) {
            Sprite$render q = (Sprite$render)commands[i];
            q.spritePool.put(q);
        }
        if (STATS) {
            compactSprites += n;
            if (++compactDraws % 100000 == 0)
                System.out.println("FR short sprites: sprites=" + compactSprites + " draws=" + compactDraws);
        }
        return n;
    }

    private static void wrap(int mode) {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, mode);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, mode);
    }

    public boolean particles(Context ctx, float[] snapshot, int count, Consumer<Context> before, Consumer<Context> after) {
        if (!PARTICLES || !ctx.isMain || count < MIN_PARTICLES || !ready(ctx)) return false;
        FloatBuffer dest = reserve(count * PARTICLE);
        if (CULL && ctx.matrixManager.clipTransform(clip, false)) {
            // Bulk-copy runs of survivors without modifying the pooled snapshot.
            int start = 0, end = count * PARTICLE;
            for (int i = 0; i < end; i += PARTICLE) {
                if (!outside(snapshot[i + 8], snapshot[i + 9],
                        .5f * (Math.abs(snapshot[i + 11]) + Math.abs(snapshot[i + 12])))) continue;
                if (start < i) dest.put(snapshot, start, i - start);
                start = i + PARTICLE;
            }
            if (start < end) dest.put(snapshot, start, end - start);
            int visible = dest.position() / PARTICLE;
            culledParticles += count - visible;
            count = visible;
        } else dest.put(snapshot, 0, count * PARTICLE);
        before.accept(ctx);
        try {
            if (count == 0) return true;
            // Like drawExternalArray, these positions already use the GL modelview.
            var atlas = ctx.textureManager.atlas;
            var r = atlas == null || atlasFailed ? null : atlas.lookup(glGetInteger(GL_TEXTURE_BINDING_2D));
            if (r != null && glIsEnabled(GL_TEXTURE_2D) && atlasReady(atlas)) {
                draw(false, count, atlas, r);
                atlas.count(false, count, 0);
            } else draw(false, count, null, null);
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

    private boolean atlasReady(TextureAtlas atlas) {
        if (atlas.texture() == 0 || glGetInteger(GL33.GL_SAMPLER_BINDING) != 0 ||
                glGetTexEnvi(GL_TEXTURE_ENV, GL_TEXTURE_ENV_MODE) != GL_MODULATE) return false;
        if (atlasProgram != 0) return true;
        int oldArray = glGetInteger(GL_VERTEX_ARRAY_BINDING), oldBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            atlasProgram = glCreateProgram();
            if (atlasProgram == 0) throw new IllegalStateException("Atlas program unavailable");
            compile(GL_VERTEX_SHADER, SOURCE.replace("#version 330 compatibility", "#version 330 compatibility\n#define ATLAS"));
            compile(GL_FRAGMENT_SHADER, FRAGMENT);
            glLinkProgram(atlasProgram);
            if (glGetProgrami(atlasProgram, GL_LINK_STATUS) == 0)
                throw new IllegalStateException(glGetProgramInfoLog(atlasProgram, 2048));
            atlasSprite = glGetUniformLocation(atlasProgram, "sprite");
            particleRect = glGetUniformLocation(atlasProgram, "groupRect");
            particlePage = glGetUniformLocation(atlasProgram, "groupPage");
            packed = glGenVertexArrays();
            if (packed == 0 || atlasSprite < 0 || particleRect < 0 || particlePage < 0)
                throw new IllegalStateException("Atlas layout unavailable");
            layout(packed, PACKED);
            return true;
        } catch (RuntimeException | LinkageError failure) {
            atlasFailed = true;
            System.err.println("FR atlas shader fallback: " + failure);
            return false;
        } finally {
            glBindVertexArray(oldArray);
            glBindBuffer(GL_ARRAY_BUFFER, oldBuffer);
        }
    }

    private void compile(int kind, String source) {
        int shader = glCreateShader(kind);
        if (shader == 0) throw new IllegalStateException("Atlas shader unavailable");
        try {
            glShaderSource(shader, source);
            glCompileShader(shader);
            if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0)
                throw new IllegalStateException(glGetShaderInfoLog(shader, 2048));
            glAttachShader(atlasProgram, shader);
        } finally {
            glDeleteShader(shader);
        }
    }

    private void layout(int vao, int stride) {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        int offset = 0;
        for (int slot = 0; offset < stride; slot++) {
            int size = switch (slot) {
                case 0, 1, 5 -> 4;
                case 2 -> 3;
                case 3, 4 -> 2;
                default -> 1;
            };
            glEnableVertexAttribArray(slot);
            glVertexAttribPointer(slot, size, GL_FLOAT, false, stride * Float.BYTES, (long) offset * Float.BYTES);
            GL33.glVertexAttribDivisor(slot, 1);
            offset += size;
        }
    }

    private void draw(boolean sprite, int count, TextureAtlas atlas, TextureAtlas.Region region) {
        int oldArray = glGetInteger(GL_VERTEX_ARRAY_BINDING), oldBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int saved = atlas == null ? 0 : glGetInteger(GL_TEXTURE_BINDING_2D_ARRAY);
        try {
            glBindVertexArray(sprite ? (atlas == null ? sprites : packed) : particles);
            glBindBuffer(GL_ARRAY_BUFFER, vbo);
            glBufferData(GL_ARRAY_BUFFER, data.flip(), GL_STREAM_DRAW);
            if (atlas == null) {
                glUseProgram(program);
                glUniform1i(spriteUniform, sprite ? 1 : 0);
            } else {
                glBindTexture(GL_TEXTURE_2D_ARRAY, atlas.texture());
                glUseProgram(atlasProgram);
                glUniform1i(atlasSprite, sprite ? 1 : 0);
                if (region != null) {
                    glUniform4f(particleRect, region.u(), region.v(), region.w(), region.h());
                    glUniform1f(particlePage, region.code());
                }
            }
            GL31.glDrawArraysInstanced(GL_TRIANGLE_FAN, 0, 4, count);
        } finally {
            glUseProgram(0);
            if (atlas != null) glBindTexture(GL_TEXTURE_2D_ARRAY, saved);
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
                + " particles=" + particleCount + " draws=" + (draws - spriteDraws)
                + (CULL ? " culledSprites=" + culledSprites + " culledParticles=" + culledParticles : ""));
    }

    void close() {
        if (STATS && draws != 0) report();
        if (packed != 0) glDeleteVertexArrays(packed);
        if (atlasProgram != 0) glDeleteProgram(atlasProgram);
        packed = atlasProgram = 0;
        if (sprites != 0) glDeleteVertexArrays(sprites);
        if (particles != 0) glDeleteVertexArrays(particles);
        if (vbo != 0) glDeleteBuffers(vbo);
        if (program != 0) glDeleteProgram(program);
        program = vbo = sprites = particles = 0;
    }
}
