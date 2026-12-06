package com.sbr.avatar;
public class RigEditorMathTest{
 static void check(boolean x){if(!x)throw new AssertionError();}
 public static void main(String[] args){
  float[] off=new float[18];off[8]=2;off[9]=-3;float[] p=RigEditorMath.vertex(2,4,10,20,100,80,off);check(p[0]==62&&p[1]==57);
  check(RigEditorMath.nearest(new float[]{0,0,10,10},9,10,3)==1);
  check(RigEditorMath.nearest(new float[]{0,0},9,10,3)==-1);
  float[] m=RigEditorMath.move(35,-35,10,-10);check(m[0]==40&&m[1]==-40);
  System.out.println("Rig editor geometry passed");
 }
}
