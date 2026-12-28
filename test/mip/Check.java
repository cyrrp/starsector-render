import java.nio.*;
import com.genir.renderer.bridge.context.*;
import com.genir.renderer.overrides.loading.textures.*;
import com.genir.renderer.bridge.commands.Mipmap;
public class Check {
    static void send(Context ctx, int w,int h,boolean manual)throws Exception{
        TextureData d=new TextureData(); d.width=w;d.height=h;d.buffer=ByteBuffer.allocateDirect(4*w*h).put(44,(byte)88);d.hasAlpha=true;
        if(manual)com.genir.renderer.bridge.commands.GL11.glTexImage2D(3553,0,6408,w,h,0,6408,5121,d.buffer);
        else TextureBuilder.uploadTexture("graphics/test.png",1,d);
        ctx.exec.swapFrames();ctx.exec.injectOutOfOrder(()->null).get();
    }
    public static void main(String[] args)throws Exception{
        var field=Class.forName("org.lwjgl.opengl.GL11").getField("trace");
        if(!"".equals(field.get(null)))throw new AssertionError("GL stubs required");
        Class.forName("com.fs.starfarer.loading.ResourceLoaderState",false,Check.class.getClassLoader()).getDeclaredMethods();
        Class.forName("com.fs.graphics.TextureLoader",false,Check.class.getClassLoader()).getDeclaredMethods();
        Context ctx=ContextManager.createMainContext();
        try {
            var mask=switch(args[0]){
                case "all","stock" -> "111111";
                case "none" -> "000000";
                case "even" -> "010111";
                case "four" -> "000110";
                case "eight" -> "000010";
                case "pot" -> "000011";
                default -> throw new AssertionError();
            };
            var expected=new StringBuilder();
            Mipmap.start();
            int i=0;
            for(var size:new int[][]{{3,5},{6,8},{8,3},{12,8},{8,8},{2,16}}){
                send(ctx,size[0],size[1],false);
                expected.append(mask.charAt(i++)=='1'?"10BG1":"1B");
            }
            send(ctx,8,8,true);
            Mipmap.end();
            send(ctx,8,8,false);
            expected.append("B1B");
            var trace=field.get(null);
            if(!expected.toString().equals(trace))throw new AssertionError("wanted="+expected+" got="+trace);
            System.out.println("PASS "+args[0]+" trace="+trace);
        }finally{ctx.exec.shutdown();}
    }
}
