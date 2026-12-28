package org.lwjgl.opengl;
import java.util.*;
public class GL11{
 public static void stub(){}
 public static boolean shared;
 public static int bound,selected;
 public static Map<Integer,Integer> tex=new HashMap<>();
 public static List<Integer> samples=new ArrayList<>();
 public static void glTexImage2D(int target,int level,int internal,int w,int h,int border,int layout,int type,java.nio.ByteBuffer b) {
   if(shared || b.remaining()!=60||b.getInt(44)!=bound||target!=3553||level!=0||w!=3||h!=5)throw new AssertionError("pixels "+bound);
   Trace.push(bound);
   tex.put(bound,b.getInt(0));
 }
 public static void glTexParameteri(int target,int key,int value){}
 public static void glFlush(){} public static int glGetError(){return 0;}
 public static void glBindTexture(int t,int id){if(shared)selected=id;else bound=id;}
 public static int glGetInteger(int key){return bound;}
 public static void glPixelStorei(int p,int i){}
 public static int glGenTextures(){return 1;}
 public static void glBegin(int i){if(!shared)throw new AssertionError();samples.add(tex.get(selected));}
 public static void glEnd(){}
 public static void glBlendFunc(int a0, int a1){}
 public static void glColor3f(float a0, float a1, float a2){}
 public static void glColor4f(float a0, float a1, float a2, float a3){}
 public static void glDisable(int a0){}
 public static void glEnable(int a0){}
 public static void glFinish(){}
 public static void glLoadIdentity(){}
 public static void glMatrixMode(int a0){}
 public static void glOrtho(double a0, double a1, double a2, double a3, double a4, double a5){}
 public static void glPopMatrix(){}
 public static void glPushMatrix(){}
 public static void glRectf(float a0, float a1, float a2, float a3){}
 public static void glRotatef(float a0, float a1, float a2, float a3){}
 public static void glScalef(float a0, float a1, float a2){}
 public static void glTexCoord4f(float a0, float a1, float a2, float a3){}
 public static void glTranslatef(float a0, float a1, float a2){}
 public static void glVertex3f(float a0, float a1, float a2){}
 public static void glViewport(int a0, int a1, int a2, int a3){}
}
