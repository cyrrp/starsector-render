package com.genir.renderer.bridge.context;

import com.genir.renderer.bridge.pool.Pool;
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
            glMatrixMode(GL_PROJECTION);
            glLoadIdentity();
            glOrtho(0,W,0,W,-1,1);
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
            check(QuadInstances.runLength(q[0],q,0,q.length)==5, "binding boundary");
            q[5].bind=true; q[3].textureID++;
            check(QuadInstances.runLength(q[0],q,0,q.length)==3, "texture boundary");
            q[3].textureID--; q[6].blendDest=GL_ONE;
            check(QuadInstances.runLength(q[0],q,0,q.length)==6,"blend boundary");
            q[6].blendDest=GL_ONE_MINUS_SRC_ALPHA;
            check(gpu.sprites(ctx,q[0],q,0,1)==0,"short run");
            ctx.matrixManager.glTranslatef(4,6,0);
            glClear(GL_COLOR_BUFFER_BIT);
            for (var s:q) s.run(ctx,null,0);
            var ref = pixels();
            glClear(GL_COLOR_BUFFER_BIT);
            check(gpu.sprites(ctx,q[0],q,0,q.length)==q.length,"fallback");
            compare(ref, "sprites");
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
            check(glGetInteger(GL20.GL_CURRENT_PROGRAM)==0 && glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING)==0
                    && glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING)==0,"state restore");
            gpu.close();
            ctx.textureManager.shutdown();
            ctx.exec.shutdown();
        } finally {
            Display.destroy();
        }
    }
}
