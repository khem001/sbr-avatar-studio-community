package com.sbr.avatar;
import java.io.IOException;
import java.util.Arrays;
public final class InpaintMathTest{
 interface Run{void run()throws Exception;}
 static void ok(boolean v){if(!v)throw new AssertionError();}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("invalid data accepted");}
 public static void main(String[] args)throws Exception{
  byte[] selection={0,127,(byte)128,(byte)255};byte[] h=InpaintMath.hole(selection,2,2,()->false);
  ok(Arrays.equals(h,new byte[]{0,0,-1,-1}));ok((InpaintMath.keep(h[0])&255)==255&&InpaintMath.keep(h[3])==0);ok(selection[1]==127);
  reject(()->InpaintMath.hole(new byte[4],2,2,()->false));
  reject(()->InpaintMath.hole(new byte[]{-1,-1,-1,0},2,2,()->false));
  reject(()->InpaintMath.hole(new byte[1],2,2,()->false));
  reject(()->InpaintMath.hole(selection,2,2,()->true));
  int original=0x80123456;ok(InpaintMath.composite(original,(byte)0,(byte)200,(byte)99,(byte)15)==original);
  ok(InpaintMath.composite(original,(byte)255,(byte)200,(byte)99,(byte)15)==0xffc8630f);
  byte[] rgb=new byte[6];InpaintMath.rgb(rgb,2,1,0x80ff8000);ok((rgb[1]&255)==128&&(rgb[3]&255)==64&&rgb[5]==0);
  ok(InpaintMath.shape(new long[]{1,3,-1,-1},1,3,512,1024));ok(!InpaintMath.shape(new long[]{1,1,-1,-1},1,3,512,1024));
  ok(InpaintMath.known("inpaint",InpaintMath.SHA)&&!InpaintMath.known("background",InpaintMath.SHA));
  System.out.println("MI-GAN mask polarity, bounds, compositing and RGB tests passed");
 }
}
