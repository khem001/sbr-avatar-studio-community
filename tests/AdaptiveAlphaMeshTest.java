package com.sbr.avatar;
import java.io.*;
import java.util.*;
public final class AdaptiveAlphaMeshTest {
 interface Pixel {int at(int x,int y);}
 static void ok(boolean b){if(!b)throw new AssertionError();}
 static AdaptiveAlphaMesh.Result verify(int w,int h,int cap,int max,Pixel p)throws Exception{
  AdaptiveAlphaMesh.Result r=AdaptiveAlphaMesh.build(w,h,cap,max,(y,row)->{for(int x=0;x<w;x++)row[x]=p.at(x,y);},()->false);
  ok(r.mesh.uv.length/2<=cap&&r.mesh.triangles.length/3<=288);
  ok(r.mesh.triangles.length==r.occupied*6&&r.grid<=max);
  // Verify all cell interiors intersecting expanded alpha footprints are covered.
  for(int y=0;y<h;y++)for(int x=0;x<w;x++)if((p.at(x,y)>>>24)!=0){
   for(int yy=Math.max(0,y-1);yy<Math.min(h,y+2);yy++)
    for(int xx=Math.max(0,x-1);xx<Math.min(w,x+2);xx++){
     double u=(xx+.5)/w,v=(yy+.5)/h;
     ok(MeshRefinement.pick(r.mesh,u,v)>=0);
    }
   // For exact conservative coverage also check the center of every intersecting grid cell.
   int g=r.grid,lo=Math.max(0,x-1)*g/w,hi=(Math.min(w,x+2)*g+w-1)/w-1;
   int top=Math.max(0,y-1)*g/h,bot=(Math.min(h,y+2)*g+h-1)/h-1;
   for(int cy=top;cy<=bot;cy++)for(int cx=lo;cx<=hi;cx++)ok(MeshRefinement.pick(r.mesh,(cx+.5)/g,(cy+.5)/g)>=0);
  }
  return r;
 }
 public static void main(String[] args)throws Exception{
  AdaptiveAlphaMesh.Result solid=verify(32,32,25,12,(x,y)->-1);
  ok(solid.grid==4&&solid.mesh.uv.length/2==25);
  AdaptiveAlphaMesh.Result ring=verify(48,48,169,12,(x,y)->x>=3&&x<45&&y>=3&&y<45&&!(x>=15&&x<33&&y>=15&&y<33)?-1:0);
  ok(MeshRefinement.pick(ring.mesh,.5,.5)<0&&ring.occupied<ring.grid*ring.grid);
  AdaptiveAlphaMesh.Result islands=verify(64,64,81,12,(x,y)->(x<8&&y<8)||(x>=56&&y>=56)?0x01ffffff:0);
  ok(MeshRefinement.pick(islands.mesh,.5,.5)<0);
  AdaptiveAlphaMesh.Result concave=verify(48,48,81,12,(x,y)->x<10||y>=38?-1:0);
  ok(MeshRefinement.pick(concave.mesh,.75,.25)<0);
  verify(1,83,9,12,(x,y)->y==42?0x01000000:0);
  verify(79,1,9,12,(x,y)->x==78?0x01000000:0);
  for(int seed=0;seed<5;seed++){final int s=seed;verify(37,29,25,12,(x,y)->(x*17+y*31+s*3)%79==0?0x01000000:0);}
  try{AdaptiveAlphaMesh.build(8,8,25,12,(y,row)->Arrays.fill(row,0),()->false);throw new AssertionError("empty accepted");}catch(IOException expected){}
  try{AdaptiveAlphaMesh.build(8,8,25,12,(y,row)->Arrays.fill(row,-1),()->true);throw new AssertionError("cancel accepted");}catch(InterruptedIOException expected){}
  try{AdaptiveAlphaMesh.build(8,8,8,12,(y,row)->Arrays.fill(row,-1),()->false);throw new AssertionError("bad cap accepted");}catch(IOException expected){}
  System.out.println("Adaptive alpha mesh: holes, islands, concavity, margin, grid budget and cancellation passed");
 }
}
