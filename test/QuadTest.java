package com.genir.renderer.bridge.context;

import com.genir.renderer.bridge.pool.Pool;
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

    public static void main(String[] args) throws Exception {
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
            ctx.exec.shutdown();
        } finally {
            Display.destroy();
        }
    }
}
