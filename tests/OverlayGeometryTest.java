package com.sbr.avatar;
public class OverlayGeometryTest{
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
 for(int[] s:new int[][]{{3200,2136},{2136,3200},{1080,2400}})for(int p:new int[]{20,30,40}){
  int[] old=OverlayGeometry.size(s[0],s[1],p,0);
  for(double a:new double[]{.45,.65,.8,1,1.5,2.4,Double.NaN}){
   int[] d=OverlayGeometry.size(s[0],s[1],p,a);check(d[0]>0&&d[1]>0);check((long)d[0]*d[1]<=(long)old[0]*old[1]);check(d[0]<=s[0]&&d[1]<=s[1]);int y=OverlayGeometry.bottomY(s[1],d[1],.85,64);check(y>=s[1]-d[1]);check(y<=OverlayGeometry.maxY(s[1],d[1],64));check(s[1]-y>=Math.min(d[1],64));
  }
 }
 check(OverlayGeometry.bottomY(1000,500,1,64)==500);check(OverlayGeometry.bottomY(1000,500,.9,64)==550);check(OverlayGeometry.restore(1,123)==123);
 // Carry normalized position across a viewport change without using the new size for the old coordinates.
 int[] old=OverlayGeometry.size(3200,2136,30,0),next=OverlayGeometry.size(2136,3200,30,0);
 float fx=OverlayGeometry.fraction(OverlayGeometry.maxX(3200,old[0])/3,OverlayGeometry.maxX(3200,old[0]));
 float fy=OverlayGeometry.fraction(OverlayGeometry.maxY(2136,old[1],64)/2,OverlayGeometry.maxY(2136,old[1],64));
 int[] moved=OverlayGeometry.reflow(2136,3200,next[0],next[1],64,fx,fy,false,.85);
 check(Math.abs(OverlayGeometry.fraction(moved[0],OverlayGeometry.maxX(2136,next[0]))-fx)<.001);
 check(Math.abs(OverlayGeometry.fraction(moved[1],OverlayGeometry.maxY(3200,next[1],64))-fy)<.001);
 int[] docked=OverlayGeometry.reflow(2136,3200,next[0],next[1],64,fx,fy,true,.85);
 check(docked[1]==OverlayGeometry.bottomY(3200,next[1],.85,64));
 int[] invalid=OverlayGeometry.reflow(100,100,500,500,64,Float.NaN,2,false,1);
 check(invalid[0]==0&&invalid[1]==0);
 System.out.println("Overlay geometry and normalized viewport reflow tests passed");
 }
}
