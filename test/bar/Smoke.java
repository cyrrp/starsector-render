import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import com.fs.graphics.Sprite;import com.fs.graphics.Texture;
import com.fs.starfarer.api.*;
import com.genir.renderer.bridge.context.*;
import com.genir.renderer.overrides.loading.textures.*;
import org.lwjgl.opengl.GL11;

public class Smoke {
 static Sprite sprite(int id){
    var t=new Texture(3553,id,"synthetic");t.setWidth(3);t.setHeight(5);t.setTextureWidth(3);t.setTextureHeight(5);
    GL11.tex.put(id,id*100);return new Sprite(t);
 }
 static void upload(Context ctx,int id,int color){
   var d=new TextureData(); d.width=3;d.height=5;d.buffer=ByteBuffer.allocateDirect(60).order(ByteOrder.nativeOrder());d.hasAlpha=true;
   d.buffer.putInt(0,color).putInt(44,id);TextureBuilder.uploadTexture("graphics/test.png",id,d);ctx.exec.swapFrames();
 }
 public static void main(String[] args)throws Exception{
    String version=args[0];
    if(!version.equals(System.getProperty("fr.version")))throw new AssertionError("fr.version");
    var gameVersion=Class.forName("com.fs.starfarer.Version");
    var label=gameVersion.getField("versionString").get(null);
    String shortVersion=version.startsWith("v1.")?"FR"+version.substring(3):version;
    String expected="Starsector "+gameVersion.getField("versionOnly").get(null)+" "+shortVersion;
    if(!expected.equals(label))throw new AssertionError("version label: "+label);
    System.out.println("PASS "+label+" / fr.version="+version);
    Loading.verify();
    GL11.stub();Class.forName("com.fs.starfarer.loading.ResourceLoaderState", false,Smoke.class.getClassLoader()).getDeclaredMethods();
    int count=0; for(var m:Class.forName("org.lwjgl.openal.AL10",false,Smoke.class.getClassLoader()).getDeclaredMethods())if(m.getName().equals("alGenBuffers") && java.lang.reflect.Modifier.isSynchronized(m.getModifiers()))count++;if(count!=2)throw new AssertionError("AL wrappers "+count);
    Global.setSettings((SettingsAPI)java.lang.reflect.Proxy.newProxyInstance(Smoke.class.getClassLoader(),new Class<?>[]{SettingsAPI.class},(p,m,a)-> {
      if(m.getName().equals("getScreenScaleMult"))return 1f;
      throw new AssertionError(m.getName());
    }));
    var ctx=ContextManager.createMainContext();
    try{
      var type=Class.forName("com.genir.renderer.overrides.loading.LoadingBar");
      var fill=sprite(3);var title=sprite(2);var bg=sprite(1);
      var bar=type.getConstructor(Sprite.class,Sprite.class,Sprite.class).newInstance(fill,title,bg);
      var f=type.getDeclaredField("barSegments");f.setAccessible(true);Arrays.fill((boolean[])f.get(bar),true);
      var render=type.getMethod("render",Context.class);
      for(boolean alias:new boolean[]{false,true})for(boolean advance:new boolean[]{false,true}){
        LoadingQueue.begin(ctx.exec,bg,title,fill);GL11.samples.clear();GL11.tex.put(1,100);
        var go=new CountDownLatch(1);
        ctx.exec.injectOutOfOrder(()->{go.await(3,TimeUnit.SECONDS);return null;});
        upload(ctx,4,54);upload(ctx,alias?1:7,99);
        Callable<Object> job=()->{render.invoke(bar,ctx);return null;};
        var draw=ctx.exec.injectOutOfOrder(advance?LoadingQueue.bar(job):job);go.countDown();draw.get(3,TimeUnit.SECONDS);
        ctx.exec.injectOutOfOrder(()->null).get(3,TimeUnit.SECONDS);
        LoadingQueue.end();
        if(GL11.shared||GL11.bound!=(alias?1:7))throw new AssertionError("context or binding");
        if(!GL11.samples.equals(List.of(alias ? 99 : 100,200,300)))throw new AssertionError(GL11.samples);
        System.out.println("PASS alias="+alias+" advance="+advance+" samples="+GL11.samples+" bound="+GL11.bound);
      }
    }finally{ctx.exec.shutdown();}
 }
}
