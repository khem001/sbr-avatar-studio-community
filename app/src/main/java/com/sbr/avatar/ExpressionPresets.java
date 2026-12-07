package com.sbr.avatar;
/** Shared pose test inputs, not expression recognition or generated art. */
final class ExpressionPresets {
 static final String[] LABELS={"ปกติ","หลับตา","พูด","ยิ้ม","หันหน้า"};
 private static final double[][] POSES={
 {0,0,0,0,0,0,0,0,0,0,0,0,0},
 {0,0,0,1,1,0,0,0,0,0,0,0,0},
 {0,0,0,0,0,.8,0,0,0,0,0,0,0},
 {0,0,0,0,0,.15,.9,0,0,0,0,0,0},
 {14,-4,7,0,0,.1,0,.3,-.2,0,0,0,0}
 };
 static int count(){return POSES.length;}
 static double[] units(int index){if(index<0||index>=count())throw new IllegalArgumentException("Pose index");return POSES[index].clone();}
 static double[] normalized(int index){double[] v=units(index);v[0]/=30;v[1]/=25;v[2]/=25;return v;}
 static String javascript(int index){StringBuilder b=new StringBuilder("window.setPose(");for(double n:units(index)){if(b.charAt(b.length()-1)!='(')b.append(',');b.append(n);}return b.append(')').toString();}
 private ExpressionPresets(){}
}
