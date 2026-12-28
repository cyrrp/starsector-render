import java.nio.*;
import java.util.*;
import java.util.concurrent.*;
import com.genir.renderer.bridge.context.*;
import com.genir.renderer.overrides.loading.textures.*;
import com.genir.renderer.bridge.commands.GL15;

import org.lwjgl.opengl.Trace;

class QueueTest {
 static Context ctx;
 static void ok(boolean b,Object what){if(!b)throw new AssertionError(what);}
 static void uploads(int first,int last){
   for(int id=first;id<=last;id++){
     TextureData d=new TextureData(); d.width=3;d.height=5;d.buffer=ByteBuffer.allocateDirect(60).order(ByteOrder.nativeOrder());d.hasAlpha=true;
     d.buffer.putInt(44,id);TextureBuilder.uploadTexture("graphics/test.png",id,d);ctx.exec.swapFrames();
   }
 }
 static CountDownLatch block()throws Exception{
    Trace.order.clear();var ready=new CountDownLatch(1);var go=new CountDownLatch(1);
    ctx.exec.injectOutOfOrder(()->{ready.countDown();go.await(4,TimeUnit.SECONDS);return null;});
    ok(ready.await(2,TimeUnit.SECONDS),"worker");
    return go;
 }
 static void flush()throws Exception{ctx.exec.injectOutOfOrder(()->null).get(2,TimeUnit.SECONDS);}
 static void want(Integer...elements){ok(Trace.order.equals(List.of(elements)),Trace.order+" expected "+List.of(elements));}
 static Future<Object> bar(int n,boolean close){return ctx.exec.injectOutOfOrder(LoadingQueue.bar(()->{Trace.push(n);return close;}));}
 public static void main(String[] args)throws Exception {
   Class.forName("org.lwjgl.opengl.GL11").getMethod("stub");
   Class.forName("com.fs.starfarer.loading.ResourceLoaderState",false,QueueTest.class.getClassLoader()).getDeclaredMethods();
   com.fs.starfarer.api.Global.setSettings((com.fs.starfarer.api.SettingsAPI)java.lang.reflect.Proxy.newProxyInstance(QueueTest.class.getClassLoader(),new Class<?>[]{com.fs.starfarer.api.SettingsAPI.class},(p,m,a)->1f));
   ctx=ContextManager.createMainContext();
   try{
    ctx.bufferGenerator.reserve(16);
    LoadingQueue.begin(ctx.exec,Smoke.sprite(101),Smoke.sprite(102),Smoke.sprite(103));
    var go=block();
    uploads(1,4);
    for(int id=16;id>0;id--)ok(GL15.glGenBuffers()==id,id);
    GL15.glDeleteBuffers(16);
    uploads(5,8);
    var draw=bar(1001,true);
    go.countDown();
    ok((Boolean)draw.get(2,TimeUnit.SECONDS),"close");flush();
    want(1,2,3,4,1016,5,1001,6,7,8);
    System.out.println("PASS delete+upload "+Trace.order);
    var gate=block();
    var fence=new CompletableFuture<org.lwjgl.opengl.GLSync>();
    uploads(9,12);
    ctx.exec.executeFence((c,a,i)->Trace.push(1002),new com.genir.renderer.bridge.commands.GLSync(fence,ctx));
    ctx.exec.swapFrames();uploads(13,16);
    draw=bar(1003,false);gate.countDown();
    try {draw.get(40,TimeUnit.MILLISECONDS);throw new AssertionError("overtook fence");}catch(TimeoutException expected){}
    fence.complete(null);
    ok(!(Boolean)draw.get(2,TimeUnit.SECONDS),"close"); flush();
    want(9,10,11,12,1002,1003,13,14,15,16);
    System.out.println("PASS fence "+Trace.order);
    var actual=ctx.exec.getClass().getDeclaredField("execActual");actual.setAccessible(true);
    var raw=(ExecutorService)actual.get(ctx.exec);
    var wait=block();
    uploads(17,19);
    raw.submit(()->Trace.push(1004));
    uploads(20,21);
    draw=bar(1005,false);
    wait.countDown();
    draw.get(2,TimeUnit.SECONDS);flush();
    want(17,18,19,1004,1005,20,21);
    System.out.println("PASS foreign submission "+Trace.order);
    var stop=block();uploads(22,25);
    var failure=ctx.exec.injectOutOfOrder(LoadingQueue.bar(()->{Trace.push(1006);throw new IllegalArgumentException("draw");}));
    stop.countDown();
    try{failure.get(2,TimeUnit.SECONDS);throw new AssertionError();}
    catch(ExecutionException e){ok(e.getCause() instanceof IllegalArgumentException&&e.getCause().getMessage().equals("draw"),e);}
    flush();want(1006,22,23,24,25);
    System.out.println("PASS error "+Trace.order);
    var drain=block();uploads(26,30);
    var normal=ctx.exec.injectOutOfOrder(()->{Trace.push(1007);return true;});
    uploads(31,35);
    LoadingQueue.end();draw=bar(1008,true);
    ctx.exec.shutdown();drain.countDown();
    ok((Boolean)normal.get(2,TimeUnit.SECONDS)&&(Boolean)draw.get(2,TimeUnit.SECONDS),"shutdown");
    want(26,27,28,29,30,1007,31,32,33,34,35,1008);
    ok(raw.awaitTermination(2,TimeUnit.SECONDS),"termination");
    try{bar(1009,false);throw new AssertionError("shutdown");}catch(RejectedExecutionException expected){}
    System.out.println("PASS shutdown "+Trace.order);
   }finally{ctx.exec.shutdown();}
 }
}
