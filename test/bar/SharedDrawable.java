package org.lwjgl.opengl;
public class SharedDrawable implements Drawable {
 public SharedDrawable(Drawable d){}
 public synchronized void makeCurrent(){GL11.shared=true;}
 public void releaseContext(){GL11.shared=false;}
 public void destroy(){}
}
