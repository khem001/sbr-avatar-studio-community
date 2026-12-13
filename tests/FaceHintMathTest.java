package com.sbr.avatar;
import java.io.*;
public class FaceHintMathTest{
 public static void main(String[] args)throws Exception{
  float[] xy={20,30,32,30,26,28,26,32,80,30,68,30,74,28,74,32,40,65,60,65,50,63,50,67,50,50,50,10,50,85,10,50,90,50};
  FaceHintMath.validate(xy,100,100);float[] center=FaceHintMath.center(xy,0,1);if(center[0]!=26||center[1]!=30)throw new AssertionError();
  xy[0]=Float.NaN;try{FaceHintMath.validate(xy,100,100);throw new AssertionError();}catch(IOException expected){}
  xy[0]=32;try{FaceHintMath.validate(xy,100,100);throw new AssertionError();}catch(IOException expected){}
  System.out.println("Face hint geometry, finite coordinates and degenerate refusal passed");
 }
}
