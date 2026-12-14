package com.sbr.avatar;
public class BodyHintMathTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  float[][] points={{140,110},{60,110},{148,150},{52,150},{150,185},{50,185},{125,190},{75,190}};
  float[] nose={100,60},chin={100,90};
  var h=BodyHintMath.analyze(points,nose,chin,200,220);
  ok(h!=null&&h.torso[0]==100&&h.torso[1]>110&&h.left[0][0]<60&&h.right[0][0]>140);
  points[4]=new float[]{100,185};h=BodyHintMath.analyze(points,nose,chin,200,220);
  ok(h!=null&&h.torso!=null&&h.left==null&&h.right==null);
  points[6]=null;ok(BodyHintMath.analyze(points,nose,chin,200,220)==null);
  points[4]=new float[]{150,185};h=BodyHintMath.analyze(points,nose,chin,200,220);
  ok(h!=null&&h.torso==null&&h.left!=null);
  points[4]=null;h=BodyHintMath.analyze(points,nose,chin,200,220);
  ok(h!=null&&h.left!=null&&h.right==null);
  points[4]=new float[]{150,185};
  ok(BodyHintMath.analyze(points,new float[]{10,60},chin,200,220)==null);
  points[0]=new float[]{Float.NaN,110};ok(BodyHintMath.analyze(points,nose,chin,200,220)==null);
  System.out.println("Pose-derived torso, hanging arms, ambiguity and finite-coordinate guards passed");
 }
}
