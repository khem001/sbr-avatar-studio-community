package com.sbr.avatar;
import java.io.*;
import java.util.function.BooleanSupplier;

/** Conservative alpha-cell mesh: shared vertices, no T-junctions, no runtime dependency. */
final class AdaptiveAlphaMesh {
 static final class Result {
  final IndexedMesh mesh; final int grid, occupied;
  Result(IndexedMesh m,int g,int n){mesh=m;grid=g;occupied=n;}
 }
 private static void check(BooleanSupplier stop)throws InterruptedIOException{
  if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");
 }
 static Result build(int w,int h,int cap,int maxGrid,ContourMesh.Rows rows,BooleanSupplier stop)throws IOException{
  if(w<1||h<1||w>2048||h>2048||cap<9||cap>169||maxGrid<2||maxGrid>12)throw new IOException("Adaptive mesh bounds");
  boolean[][] cells=new boolean[maxGrid+1][];
  for(int g=2;g<=maxGrid;g++)cells[g]=new boolean[g*g];
  int[] row=new int[w],prefix=new int[w+1];boolean any=false;
  // For each cell column, query alpha in the row with a one-pixel sampling margin.
  // For row y, mark every grid row intersecting its expanded footprint.
  for(int y=0;y<h;y++){
   check(stop);rows.read(y,row);prefix[0]=0;
   for(int x=0;x<w;x++)prefix[x+1]=prefix[x]+((row[x]>>>24)!=0?1:0);
   if(prefix[w]==0)continue;any=true;
   for(int g=2;g<=maxGrid;g++){
    int first=Math.max(0,y-1)*g/h;
    int last=(Math.min(h,y+2)*g+h-1)/h-1;
    for(int cx=0;cx<g;cx++){
     int lo=Math.max(0,cx*w/g-1),hi=Math.min(w,((cx+1)*w+g-1)/g+1);
     if(prefix[hi]==prefix[lo])continue;
     for(int cy=first;cy<=last;cy++)cells[g][cy*g+cx]=true;
    }
   }
  }
  if(!any)throw new IOException("Empty alpha");
  // Highest regular resolution whose occupied cells fit the existing vertex budget.
  // All faces share the same grid; no cracks caused by mixed-resolution neighbours.
  for(int g=maxGrid;g>=2;g--){
   check(stop);
   int count=0;for(boolean b:cells[g])if(b)count++;
   IndexedMesh m=IndexedMesh.trim(g,cells[g]);
   if(m.uv.length/2<=cap)return new Result(m,g,count);
  }
  throw new IOException("Adaptive vertex budget");
 }
}
