package org.lwjgl.opengl;
public class GL11 {
 public static volatile String trace="";
 public static void glTexImage2D(int target,int level,int internal,int w,int h,int border,int layout,int type,java.nio.ByteBuffer b) {
  if(b.remaining()!=w*h*4||b.get(44)!=88||target!=3553||level!=0||internal!=6408||border!=0||layout!=6408||type!=5121)throw new AssertionError();
  trace+="B";
 }
 public static void glTexParameteri(int target,int key,int value){if(key==33169)trace+=value;}
 public static void glFlush(){}
 static int bound; public static void glBindTexture(int t,int id){bound=id;} public static int glGetInteger(int key){return bound;}
 public static void glPixelStorei(int p,int i){}
 public static int glGenTextures(){return 1;}
}
