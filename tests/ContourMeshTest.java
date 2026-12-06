package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class ContourMeshTest{
 interface Pixel{int at(int x,int y);}
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static IndexedMesh verify(int w,int h,int cap,Pixel pixel)throws Exception{
  IndexedMesh mesh=ContourMesh.build(w,h,cap,(y,row)->{for(int x=0;x<w;x++)row[x]=pixel.at(x,y);},()->false);
  ok(mesh.uv.length/2<=cap);
  for(int y=0;y<h;y++)for(int x=0;x<w;x++)if((pixel.at(x,y)>>>24)!=0){
   double l=(double)Math.max(0,x-1)/w,r=(double)Math.min(w,x+2)/w,t=(double)Math.max(0,y-1)/h,b=(double)Math.min(h,y+2)/h;
   ok(ContourMesh.contains(mesh,l,t)&&ContourMesh.contains(mesh,r,t)&&ContourMesh.contains(mesh,l,b)&&ContourMesh.contains(mesh,r,b));
  }
  return mesh;
 }
 public static void main(String[] args)throws Exception{
  IndexedMesh rect=verify(128,128,24,(x,y)->x>=30&&x<100&&y>=20&&y<80?0x01ffffff:0);
  ok(rect.uv.length==8&&rect.triangles.length==6);
  IndexedMesh diamond=verify(128,128,24,(x,y)->Math.abs(x-64)+Math.abs(y-64)<45?0xff8877aa:0);
  ok(diamond.uv.length/2>=4&&diamond.uv.length/2<=24);
  verify(257,129,4,(x,y)->Math.abs(x-100)+Math.abs(y-50)<40||x==255&&y==127?0xff000000:0);
  verify(1,2048,8,(x,y)->y==1500?0x01000000:0);
  verify(2048,1,8,(x,y)->x==1200?0xff000000:0);
  verify(257,257,12,(x,y)->((x-128)*(x-128)+(y-128)*(y-128)<10000&&(x-128)*(x-128)+(y-128)*(y-128)>2500)?0x77ffffff:0);
  for(int seed=0;seed<15;seed++){final int s=seed;verify(113,73,8,(x,y)->(x==1&&y==1)||((x*37+y*23+s*11)%97==0&&x>20&&x<90&&y>8&&y<60)?0x01000000:0);}
  try{ContourMesh.build(16,16,24,(y,row)->Arrays.fill(row,0),()->false);throw new AssertionError("empty accepted");}catch(IOException expected){}
  try{ContourMesh.build(16,16,24,(y,row)->Arrays.fill(row,-1),()->true);throw new AssertionError("cancel accepted");}catch(InterruptedIOException expected){}
  System.out.println("Contour alpha footprint, cap, sparse islands, holes, thin images, empty and cancellation passed");
 }
}
