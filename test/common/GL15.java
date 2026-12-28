package org.lwjgl.opengl;

import java.util.*;

public class GL15 {
  public static final Set<Integer> generated = new TreeSet<>(), bound = new TreeSet<>(), deleted = new TreeSet<>();
  public static boolean high;
  public static int active,water,fail;
  public static void reset(boolean policy){
    active=water=fail=0;high=policy;
    generated.clear();bound.clear();deleted.clear();
  }
  static void check(){
    if(!Thread.currentThread().getName().endsWith("-FR-Render"))
      throw new AssertionError(Thread.currentThread());
  }
  public static int glGenBuffers(){return allocate();}
  public static void glGenBuffers(java.nio.IntBuffer names){
    for(int i=names.position();i<names.limit();i++) names.put(i,allocate());
  }
  static int allocate(){
    check();int id=high?water+1:1;
    while(generated.contains(id)||bound.contains(id))id++;
    if(id==fail)throw new IllegalStateException("driverStub");
    generated.add(id);
    water=Math.max(id,water);return id;
  }
  public static void glBindBuffer(int target,int id) {
    check();
    if(target!=34962)throw new AssertionError(target);
    active=id;
    if(id!=0)bound.add(id);
    water=Math.max(id,water);
  }
  public static boolean glIsBuffer(int id){check();return bound.contains(id);}
  public static void glDeleteBuffers(int id){release(id);}
  public static void glDeleteBuffers(java.nio.IntBuffer names){
    for(int i=names.position();i<names.limit();i++) release(names.get(i));
  }
  static void release(int id) {
    Trace.push(1000+id);
    check();
    generated.remove(id);bound.remove(id);deleted.add(id);
    if(active==id)active=0;
  }
  public static int glGetBufferParameteri(int target,int param){
    check();if(!bound.contains(active))throw new AssertionError(active);
    return switch(param){case 34660->0;case 34661->35044;default->throw new AssertionError(param);};
  }
}
