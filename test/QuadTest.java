package com.genir.renderer.bridge.context;

import com.genir.renderer.bridge.pool.Pool;
import com.genir.renderer.bridge.interfaces.GLCommand;
import com.genir.renderer.overrides.loading.textures.TextureData;
import com.genir.renderer.overrides.GameState;
import java.nio.file.*;
import java.util.*;
import com.genir.renderer.overrides.render.Sprite.Sprite$render;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;
import java.nio.ByteBuffer;
import static org.lwjgl.opengl.GL11.*;

/** Run with -Dfr.gpu=true on a compatibility context. No game assets. */
public class QuadTest {
    static final int W = 128;
    static void check(boolean ok, String detail) {
        if (!ok) throw new AssertionError(detail);
    }

    static ByteBuffer pixels() {
        var buf = BufferUtils.createByteBuffer(W * W * 4);
        glReadPixels(0, 0, W, W, GL_RGBA, GL_UNSIGNED_BYTE, buf);
        check(glGetError() == GL_NO_ERROR, "GL error");
        return buf;
    }

    static void compare(ByteBuffer expected, String name) {
        ByteBuffer actual = pixels();
        int different = 0, lit = 0;
        for (int i=0; i<actual.capacity(); i+=4) {
            if (Math.abs((actual.get(i)&255)-(expected.get(i)&255)) > 1 ||
                    Math.abs((actual.get(i+1)&255)-(expected.get(i+1)&255)) > 1 ||
                    Math.abs((actual.get(i+2)&255)-(expected.get(i+2)&255)) > 1 ||
                    Math.abs((actual.get(i+3)&255)-(expected.get(i+3)&255)) > 1) different++;
            if (expected.get(i) != 0 || expected.get(i+1) != 0 || expected.get(i+2) != 0) lit++;
        }
        System.out.println(name + " lit=" + lit + " differing pixels=" + different);
        check(lit > 64 && different <= 3, name);
    }

    // Move rotated sprites and off-centre pivots in and out through all four
    // edges. Compare coverage with ordinary draws at every camera position.
    private static void edges(Context ctx, QuadInstances gpu, Sprite$render[] sprites) {
        long before = gpu.culledSprites;
        int covered = 0;
        for (int step = 0; step < 81; step++) {
            float offset = step * 4 - 104;
            for (int i = 0; i < sprites.length; i++) {
                var q = sprites[i];
                q.spriteX = i % 2 == 0 ? offset : 10 + 10*i;
                q.spriteY = i % 2 == 0 ? 10 + 10*i : W - offset;
                q.angle = 17*i + 3*step;
                q.centerX = i % 3 == 0 ? 38 : -1;
                q.centerY = i % 3 == 0 ? 16 : -1;
            }
            glClear(GL_COLOR_BUFFER_BIT);
            for (var q : sprites) q.run(ctx,null,0);
            var ref = pixels();
            glClear(GL_COLOR_BUFFER_BIT);
            check(gpu.sprites(ctx,sprites[0],sprites,0,sprites.length)==sprites.length, "edge batch");
            var actual = pixels();
            for (int i=0; i<ref.capacity(); i+=4) {
                boolean expected = (ref.get(i) | ref.get(i+1) | ref.get(i+2)) != 0;
                if (expected) covered++;
                boolean lit = (actual.get(i) | actual.get(i+1) | actual.get(i+2)) != 0;
                if (expected != lit) throw new AssertionError("edge coverage at step "+step+" pixel "+i/4);
            }
        }
        check(covered>0 && gpu.culledSprites>before, "expected both visible and culled sprites");
        System.out.println("PASS 81 moving edge frames, covered pixels=" + covered + ", culled=" + (gpu.culledSprites-before));
    }

    private static AtlasCache.Image sample(int kind, int value) {
        var data = ByteBuffer.allocate(40*40*3);
        data.put(1, (byte)value);
        return AtlasCache.Image.capture(kind, 40, 40, true, data, 3);
    }

    private static void cacheTest() throws Exception {
        var dir = Files.createTempDirectory(Path.of("."), "atlas-test-");
        var a = sample(0, 64);
        var b = sample(1, 90);
        var c = sample(1, 200);
        var store = new AtlasCache(64, 2, dir);
        var cold = store.build(List.of(a,b,c));
        check(cold.pages().size()==2 && cold.skipped()==1, "page overflow");
        var warm = new AtlasCache(64, 2, dir).build(List.of(c,b,a));
        check(warm.reused()==2 && warm.pages().stream().allMatch(AtlasCache.Page::hit), "disk reload");
        var original = warm.pages().get(1).tiles().get(0).image();
        var updated = original == b ? c : b;
        var changed = store.build(List.of(a,updated));
        check(changed.reused()==1 && changed.pages().get(0).hit() && !changed.pages().get(1).hit(), "selective update");
        Files.write(dir.resolve("layer-0.bin"),new byte[]{1,2,3});
        var fixed = store.build(List.of(a,updated));
        check(!fixed.pages().get(0).hit() && fixed.pages().get(1).hit(),"cache truncation");
        check(store.build(List.of(updated)).pages().size()==1,"removed image");
        check(new AtlasCache(64, 0, null).build(List.of(a)).skipped()==1,"budget");
        var padded = AtlasCache.Image.capture(0, 2, 1, false, ByteBuffer.wrap(new byte[]{10,0,0,20,0,0}),3);
        byte[] bytes = new AtlasCache(64,1,null).build(List.of(padded)).pages().get(0).bytes();
        check(bytes[0]==10 && bytes[4]==20 && bytes[padded.width()*padded.height()*4]==15,"repeat gutter and mip");
        System.out.println("PASS atlas growth, budget, cache reuse, changes, truncation, mipmaps");
    }

    private static TextureData source(ByteBuffer rgba) {
        TextureData d = new TextureData();
        d.width = d.height = 2;
        d.buffer = rgba;
        d.hasAlpha = true;
        return d;
    }

    public static void main(String[] args) throws Exception {
        cacheTest();
        Display.setDisplayMode(new DisplayMode(W,W));
        Display.setTitle("FR quad validation");
        Display.create();
        try {
            System.out.println(glGetString(GL_RENDERER));
            glMatrixMode(GL_MODELVIEW);
            glLoadIdentity();
            int texture = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, texture);
            var tex = BufferUtils.createByteBuffer(16);
            tex.putInt(0xffffffff).putInt(0x80ffffff).putInt(0xff80ffff).putInt(0xffff80ff).flip();
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,2,2,0,GL_RGBA,GL_UNSIGNED_BYTE,tex);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
            Context ctx = new Context();
            // Keep the simulated projection in sync with the reference GL context.
            glMatrixMode(GL_PROJECTION);
            ctx.matrixManager.glMatrixMode(GL_PROJECTION);
            ctx.matrixManager.glLoadIdentity();
            ctx.matrixManager.glOrtho(0,W,0,W,-1,1);
            glMatrixMode(GL_MODELVIEW);
            ctx.matrixManager.glMatrixMode(GL_MODELVIEW);
            QuadInstances gpu = ctx.exec.quads;
            Sprite$render[] q = new Sprite$render[10];
            var pool = new Pool(Sprite$render.class);
            for (int i=0; i<q.length; ++i) {
                var s = q[i] = new Sprite$render();
                s.spritePool = pool;
                s.spriteWidth=27; s.spriteHeight=21;
                s.texClamp=true; s.bind=true; s.textureID=texture;
                s.a=.75f; s.r=.1f*i; s.g=.8f; s.b=.4f;
                s.spriteX=10+17*(i%5); s.spriteY=15+40*(i/5);
                s.quadX=2; s.quadY=1; s.quadWidth=23; s.quadHeight=20;
                s.texX=.1f; s.texY=.1f; s.texWidth=.85f; s.texHeight=.75f;
                s.angle=i*17;
                s.centerX=s.centerY=i%2==0 ? 8 : -1;
                s.blendSrc=GL_SRC_ALPHA; s.blendDest=GL_ONE_MINUS_SRC_ALPHA;
            }
            q[5].bind=false;
            check(QuadInstances.runLength(q[0],q,0,q.length)==10, "reuse explicit binding");
            q[0].bind = false;
            check(QuadInstances.runLength(q[0],q,0,q.length)==1, "unconfirmed binding");
            q[0].bind = true;
            q[5].skipGlow = true;
            check(QuadInstances.runLength(q[0],q,0,q.length)==5, "detail boundary");
            q[5].skipGlow = false;
            q[5].bind=true; q[3].textureID++;
            check(QuadInstances.runLength(q[0],q,0,q.length)==3, "texture boundary");
            q[3].textureID--; q[6].blendDest=GL_ONE;
            check(QuadInstances.runLength(q[0],q,0,q.length)==6,"blend boundary");
            q[6].blendDest=GL_ONE_MINUS_SRC_ALPHA;
            check(gpu.sprites(ctx,q[0],q,0,1)==0,"short run");
            q[1].spriteX = -500;
            q[2].spriteX = -13; // straddles left edge
            q[3].spriteX = 500; q[3].centerX = 450; q[3].centerY = 4; q[3].angle = 0;
            q[9].spriteY = 800; // last binding must survive a rejected instance
            ctx.matrixManager.glTranslatef(4,6,0);
            glClear(GL_COLOR_BUFFER_BIT);
            for (var s:q) s.run(ctx,null,0);
            var ref = pixels();
            glClear(GL_COLOR_BUFFER_BIT);
            check(gpu.sprites(ctx,q[0],q,0,q.length)==q.length,"fallback");
            compare(ref, "sprites");
            check(gpu.culledSprites == (Boolean.getBoolean("fr.gpu.cull") ? 2 : 0), "sprite clipping");
            glClear(GL_COLOR_BUFFER_BIT);
            for (int i=0; i<q.length; i+=3) {
                int count = Math.min(3, q.length - i);
                check(gpu.shortSprites(ctx,q[i],q,i,i+count)==count,"small sprite group");
            }
            compare(ref, "short sprite batches");
            ctx.matrixManager.glLoadIdentity();
            if (TextureAtlas.ENABLED) {
                var atlas = ctx.textureManager.atlas;
                int second = glGenTextures();
                glBindTexture(GL_TEXTURE_2D, second);
                var blue = BufferUtils.createByteBuffer(16);
                for (int i=0;i<4;i++) blue.put(new byte[]{0,70,(byte)255,(byte)255});
                blue.flip();
                glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,2,2,0,GL_RGBA,GL_UNSIGNED_BYTE,blue);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
                atlas.capture("graphics/ships/test.png",texture,source(tex),true);
                atlas.capture("graphics/weapons/test.png",second,source(blue),true);
                GameState.assetLoadingFinished = true;
                GameState.firstFrameSubmitted = false;
                Thread.sleep(270);
                atlas.update();
                for (int i=0; i<20; i++) {
                    Thread.sleep(5);
                    atlas.update();
                    check(atlas.texture()==0 && atlas.lookup(second)==null, "no array during startup snapshot");
                }
                GameState.firstFrameSubmitted = true;
                for (int i=0; i<500 && atlas.lookup(second)==null; i++) {
                    atlas.update();
                    Thread.sleep(5);
                }
                check(atlas.lookup(texture).layer()!=atlas.lookup(second).layer(),"two atlas layers");
                for (int i=0;i<q.length;i++) q[i].textureID = i%2==0 ? texture : second;
                glClear(GL_COLOR_BUFFER_BIT);
                for (var s:q) s.run(ctx,null,0);
                ref = pixels();
                glClear(GL_COLOR_BUFFER_BIT);
                check(gpu.sprites(ctx,q[0],q,0,q.length)==q.length,"mixed layer batch");
                compare(ref, "mixed atlas layers");
                check(glGetInteger(GL_TEXTURE_BINDING_2D)==second && glGetInteger(GL30.GL_TEXTURE_BINDING_2D_ARRAY)==0, "texture restore");
                if (Boolean.getBoolean("fr.gpu.cull")) edges(ctx, gpu, q);
                ctx.textureManager.textureModified(second);
                check(atlas.lookup(second)==null && gpu.sprites(ctx,q[0],q,0,q.length)==0,"modified fallback");
                glBindTexture(GL_TEXTURE_2D,texture);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL12.GL_CLAMP_TO_EDGE);
                glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL12.GL_CLAMP_TO_EDGE);
            }
            float[] snapshot = new float[64*13];
            glClear(GL_COLOR_BUFFER_BIT);
            ctx.attribManager.applyDrawAttribs();
            glColor4f(1,1,1,1);
            for (int i=0; i<64; i++) {
                int x=8+16*(i%8), y=8+16*(i/8);
                if (i==0 || i==33 || i==63) x = -500;
                if (i==8) x = -1;
                float[] p = {1,1,1,1,0,0,1,1,x,y,90,10,6};
                System.arraycopy(p,0,snapshot,i*13,13);
                glBegin(GL_QUADS);
                glTexCoord2f(0,0); glVertex2f(x+3,y-5);
                glTexCoord2f(0,1); glVertex2f(x-3,y-5);
                glTexCoord2f(1,1); glVertex2f(x-3,y+5);
                glTexCoord2f(1,0); glVertex2f(x+3,y+5);
                glEnd();
            }
            ref = pixels();
            glClear(GL_COLOR_BUFFER_BIT);
            glEnable(GL_FOG);
            check(!gpu.particles(ctx,snapshot,64,c->{},c->{}),"fog fallback");
            glDisable(GL_FOG);
            check(gpu.particles(ctx,snapshot,64,c->{},c->{}),"particle draw");
            compare(ref, "particles");
            if (Boolean.getBoolean("fr.gpu.cull")) {
                check(gpu.culledParticles == 3, "particle clipping");
                int[] sideEffects = {0};
                for (int i=0; i<64; i++) snapshot[i*13+8] = 500;
                check(gpu.particles(ctx,snapshot,64,c->sideEffects[0]++,c->sideEffects[0]++), "empty batch");
                check(gpu.culledParticles==67 && sideEffects[0]==2, "preserve empty batch state");
                compare(ref, "fully clipped particles");
                ctx.matrixManager.glTranslatef(-450,0,0);
                ctx.matrixManager.setCPUMode(false);
                check(gpu.particles(ctx,snapshot,64,c->{},c->{}), "translated batch");
                check(gpu.culledParticles==67, "apply GPU modelview before clipping");
                ctx.matrixManager.setCPUMode(true);
                ctx.matrixManager.glLoadIdentity();
            }
            check(glGetInteger(GL20.GL_CURRENT_PROGRAM)==0 && glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==0
                    && glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==0,"state restore");
            primitives(ctx);
            flames(ctx, texture);
            ctx.destroy();
            check(!Display.isCreated(), "context shutdown");
        } finally {
            if (Display.isCreated()) Display.destroy();
        }
    }

    private static GLCommand op(String name) throws Exception {
        var field = com.genir.renderer.bridge.commands.GL11.class.getDeclaredField(name + "Command");
        field.setAccessible(true);
        return (GLCommand)field.get(null);
    }

    private static void primitives(Context ctx) throws Exception {
        Frame frame = new Frame();
        GLCommand begin = op("glBegin"), end = op("glEnd"), color = op("glColor4f"), vertex = op("glVertex3f");
        ctx.attribManager.glDisable(GL_TEXTURE_2D);
        ctx.matrixManager.glTranslatef(6, 10, 0);
        for (int x : new int[]{4, 50, 70}) {
            frame.add(begin,Float.intBitsToFloat(GL_QUADS),0,0,0);
            frame.add(color,x/100f,.6f,.9f,1);
            frame.add(vertex,x,4,0,0);
            frame.add(vertex,x,41,0,0);
            frame.add(vertex,x+33,41,0,0);
            frame.add(vertex,x+33,4,0,0);
            frame.add(end);
        }
        int size = frame.getCommandsSize();
        GLCommand[] commands = frame.getCommands();
        glClear(GL_COLOR_BUFFER_BIT);
        for (int i = 0; i < size; i++) commands[i].run(ctx, frame.getArgs(), i * 4);
        ByteBuffer ref = pixels();
        glClear(GL_COLOR_BUFFER_BIT);
        check(com.genir.renderer.bridge.commands.GL11.batch(ctx, commands, frame.getArgs(), 0, size) == size, "primitive merge");
        compare(ref, "joined quads");
        check(com.genir.renderer.bridge.commands.GL11.batch(ctx, commands, frame.getArgs(), 0, 13) == 0, "truncated quad");
        commands[8] = op("glTexCoord4f");
        check(com.genir.renderer.bridge.commands.GL11.batch(ctx, commands, frame.getArgs(), 0, size) == 0, "UV change");
        ctx.matrixManager.glLoadIdentity();
    }

    /** Commands recorded by the client since the previous call. */
    private static Frame recorded(Context ctx) throws Exception {
        var field = Executor.class.getDeclaredField("currentFrame");
        field.setAccessible(true);
        var frame = (Frame) field.get(ctx.exec);
        field.set(ctx.exec, new Frame());
        return frame;
    }

    private static com.genir.renderer.overrides.render.Sprite glowSprite(int texture) throws Exception {
        var type = com.genir.renderer.overrides.render.Sprite.class;
        var sprite = new com.genir.renderer.overrides.render.Sprite("");
        var handler = new com.fs.graphics.TextureHandler(GL_TEXTURE_2D, texture, "") {
            @Override public int TextureHandler_getTextureID() { return texture; }
        };
        for (var e : Map.<String,Object>of("texture", handler, "texX", .05f, "texY", .1f, "texWidth", .9f, "texHeight", .8f,
                "centerX", -1f, "centerY", -1f, "blendSrc", GL_SRC_ALPHA, "blendDest", GL_ONE).entrySet())
            set(sprite, e.getKey(), e.getValue());
        return sprite;
    }

    private static void set(com.genir.renderer.overrides.render.Sprite sprite, String name, Object value) throws Exception {
        var f = com.genir.renderer.overrides.render.Sprite.class.getDeclaredField(name);
        f.setAccessible(true);
        f.set(sprite, value);
    }

    /** One ship in the call order of the game, through the recorder or through single commands. */
    private static void ship(boolean fast, Random rnd, int[] tex, com.genir.renderer.overrides.render.Sprite glow) throws Exception {
        gl(fast, "glEnable", GL_TEXTURE_2D);
        gl(fast, "glEnable", GL_BLEND);
        gl(fast, "glBlendFunc", GL_SRC_ALPHA, GL_ONE);
        int slots = rnd.nextInt(4);
        for (int slot = 0; slot < slots; slot++) {
            var tint = new java.awt.Color(rnd.nextInt(256), rnd.nextInt(256), rnd.nextInt(256), 255);
            float length = 20 + rnd.nextInt(40), half = 3 + rnd.nextInt(8), cap = 4, scroll = rnd.nextFloat();
            gl(fast, "glPushMatrix");
            gl(fast, "glTranslatef", 20f + rnd.nextInt(88), 20f + rnd.nextInt(88), 0f);
            gl(fast, "glRotatef", rnd.nextInt(360) + .5f, 0f, 0f, 1f);
            bind(fast, tex[rnd.nextInt(2)]);
            for (int i = 0; i < 4; i++) {
                boolean core = i == 3;
                if (core) {
                    gl(fast, "glRotatef", 5f, 0f, 0f, 1f);
                    gl(fast, "glScalef", .9f, 1f, 1f);
                    bind(fast, tex[2]);
                }
                gl(fast, "glPushMatrix");
                gl(fast, "glRotatef", 3f * i, 0f, 0f, 1f);
                if (!core) {
                    gl(fast, "glTranslatef", (2 - i) * cap / 6, 0f, 0f);
                    gl(fast, "glScalef", .5f + .5f * (i + 1) / 3, (3f - i) / 3, 1f);
                }
                gl(fast, "glBegin", GL_QUAD_STRIP);
                float[] at = core ? new float[]{0, length} : new float[]{0, cap, length};
                for (int k = 0; k < at.length; k++) {
                    color(fast, tint, core ? 60 : k == 0 ? 5 * i : k == 1 ? 100 : 0);
                    for (int side = -1; side < 2; side += 2) {
                        gl(fast, "glTexCoord2f", scroll + at[k] / length, side < 0 ? .01f : .99f);
                        gl(fast, "glVertex2f", at[k], side * half);
                    }
                }
                gl(fast, "glEnd");
                gl(fast, "glPopMatrix");
            }
            for (int i = 0; i < 2; i++) {
                float extent = i == 0 ? 24 : 9;
                set(glow, "color", i == 0 ? tint : java.awt.Color.white);
                set(glow, "alphaMult", .4f);
                set(glow, "width", extent);
                set(glow, "height", extent);
                if (fast) glow.renderEngineGlow(0, 0);
                else glow.render(-extent / 2, -extent / 2);
            }
            gl(fast, "glEnable", GL_BLEND);
            gl(fast, "glPopMatrix");
        }
        if (fast) com.genir.renderer.overrides.render.EngineFlames.end();
    }

    private static void gl(boolean fast, String name, Object... args) throws Exception {
        var types = new Class<?>[args.length];
        for (int i = 0; i < args.length; i++) types[i] = args[i] instanceof Integer ? int.class : float.class;
        (fast ? com.genir.renderer.overrides.render.EngineFlames.class : com.genir.renderer.bridge.commands.GL11.class)
                .getMethod(name, types).invoke(null, args);
    }

    private static void bind(boolean fast, int id) {
        if (fast) com.genir.renderer.overrides.render.EngineFlames.bind(id);
        else com.genir.renderer.bridge.commands.GL11.glBindTexture(GL_TEXTURE_2D, id);
    }

    private static void color(boolean fast, java.awt.Color c, int alpha) {
        if (fast) com.genir.renderer.overrides.render.EngineFlames.color(c, alpha);
        else com.genir.renderer.bridge.commands.GL11.glColor4ub((byte)c.getRed(), (byte)c.getGreen(), (byte)c.getBlue(), (byte)alpha);
    }

    private static String state(Context ctx) throws Exception {
        var out = new StringBuilder("bound=" + glGetInteger(GL_TEXTURE_BINDING_2D));
        for (String name : new String[]{"red","green","blue","alpha","texS","texT"}) {
            var f = VertexInterceptor.class.getDeclaredField(name);
            f.setAccessible(true);
            out.append(' ').append(name).append('=').append(f.get(ctx.vertexInterceptor));
        }
        var tracked = ctx.colorTracker;
        out.append(" client=").append(tracked.r).append(',').append(tracked.g).append(',').append(tracked.b).append(',').append(tracked.a)
                .append(" texture=").append(ctx.attribTracker.getBoundTexture(GL_TEXTURE_2D))
                .append(" blend=").append(ctx.attribTracker.glIsEnabled(GL_BLEND));
        recorded(ctx); // Drop the assertion queued by the getter.
        return out.toString();
    }

    private static void flames(Context ctx, int texture) throws Exception {
        var main = ContextManager.class.getDeclaredField("mainContext");
        main.setAccessible(true);
        main.set(null, ctx);
        int[] tex = new int[4];
        for (int i = 0; i < 4; i++) {
            tex[i] = glGenTextures();
            glBindTexture(GL_TEXTURE_2D, tex[i]);
            var data = BufferUtils.createByteBuffer(64);
            for (int k = 0; k < 16; k++) data.put((byte)(k * 16 + 15)).put((byte)(255 - i * 40)).put((byte)(90 + i * 50)).put((byte)(255 - k * 9));
            data.flip();
            glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,4,4,0,GL_RGBA,GL_UNSIGNED_BYTE,data);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);
            glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
        }
        var glow = glowSprite(tex[3]);
        ctx.matrixManager.glTranslatef(3, -2, 0);
        ctx.matrixManager.glScalef(.9f, .95f, 1);
        recorded(ctx);
        int before = 0, after = 0;
        for (int seed = 0; seed < 24; seed++) {
            glBindTexture(GL_TEXTURE_2D, texture);
            var rnd = new Random(seed);
            for (int i = 0; i < 3; i++) ship(false, rnd, tex, glow);
            Frame plain = recorded(ctx);
            glClear(GL_COLOR_BUFFER_BIT);
            for (int i = 0; i < plain.getCommandsSize(); i++) plain.getCommands()[i].run(ctx, plain.getArgs(), i * 4);
            ByteBuffer ref = pixels();
            String expected = state(ctx);

            glBindTexture(GL_TEXTURE_2D, texture);
            rnd = new Random(seed);
            for (int i = 0; i < 3; i++) ship(true, rnd, tex, glow);
            Frame batched = recorded(ctx);
            check(batched.getCommandsSize() == 3, "one command per ship");
            glClear(GL_COLOR_BUFFER_BIT);
            check(ctx.exec.flames.run(ctx, batched.getCommands(), 0, 3) == 3, "flame run");
            compare(ref, "engine flames " + seed);
            check(expected.equals(state(ctx)), "flame state\n" + expected + "\n" + state(ctx));
            before += plain.getCommandsSize();
            after += batched.getCommandsSize();
        }
        System.out.println("PASS engine flames, commands " + before + " -> " + after);
        main.set(null, null);
        ctx.matrixManager.glLoadIdentity();
    }
}
