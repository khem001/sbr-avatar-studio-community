package com.sbr.avatar;
public final class ExpressionPresetsTest{
 public static void main(String[] args){
  if(ExpressionPresets.count()!=5||ExpressionPresets.LABELS.length!=5)throw new AssertionError();
  for(int i=0;i<ExpressionPresets.count();i++){double[] p=ExpressionPresets.normalized(i);if(p.length!=13)throw new AssertionError();for(double n:p)if(!Double.isFinite(n)||Math.abs(n)>1)throw new AssertionError();}
  double[] p=ExpressionPresets.units(4);p[0]=0;if(ExpressionPresets.units(4)[0]!=14||ExpressionPresets.javascript(0).contains("NaN"))throw new AssertionError();
  try{ExpressionPresets.units(5);throw new AssertionError();}catch(IllegalArgumentException expected){}
  System.out.println("ExpressionPresetsTest passed");
 }
}
