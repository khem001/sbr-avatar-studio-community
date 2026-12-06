package com.sbr.avatar;
import java.io.IOException;
public final class WarpCageTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid cage accepted");}
 public static void main(String[] args)throws Exception{
  double[] d=new double[18];d[8]=10;d[9]=-5;WarpCage w=new WarpCage(0,0,100,100,d);
  double[] a=w.apply(50,50,1);ok(a[0]==60&&a[1]==45);
  a=w.apply(25,25,1);ok(a[0]==27.5&&a[1]==23.75);
  a=w.apply(50,50,-1);ok(a[0]==40&&a[1]==55);
  a=w.apply(25,25,0);ok(a[0]==25&&a[1]==25);
  a=w.apply(-10,50,1);ok(a[0]==-10&&a[1]==50);
  reject(()->new WarpCage(0,0,20,20,d));reject(()->new WarpCage(250,0,100,100,d));
  reject(()->new WarpCage(0,0,100,100,new double[16]));
  double[] bad=d.clone();bad[0]=Double.NaN;reject(()->new WarpCage(0,0,100,100,bad));
  for(int size:new int[]{5,7,9}){WarpCage dense=w.resample(size);ok(dense.size==size&&dense.offsets.length==size*size*2);for(int y=0;y<=100;y+=5)for(int x=0;x<=100;x+=5){double[] expected=w.apply(x,y,1),actual=dense.apply(x,y,1);ok(Math.abs(expected[0]-actual[0])<1e-9&&Math.abs(expected[1]-actual[1])<1e-9);}}
  reject(()->new WarpCage(0,0,100,100,4,new double[32]));reject(()->new WarpCage(0,0,100,100,9,new double[18]));double[] steep=new double[162];steep[2]=20;reject(()->new WarpCage(0,0,100,100,9,steep));
  System.out.println("Warp cage interpolation, neutral, bounds, slope and outside behavior passed");
 }
}
