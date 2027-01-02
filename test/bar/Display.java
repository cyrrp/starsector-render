package org.lwjgl.opengl;
import java.util.Set;

public class Display {
 public static int stops;
 public static Set<Integer> deletedAtDestroy = Set.of();
 public static void destroy(){
    deletedAtDestroy = Set.copyOf(GL15.deleted);
    stops++;
 }
 public static Drawable getDrawable(){return null;}
 public static int getWidth(){return 1280;}
 public static int getHeight(){return 720;}
 public static void update(boolean now){}
 public static void makeCurrent(){GL11.shared=false;}
}
