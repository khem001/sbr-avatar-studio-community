package com.sbr.avatar;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Conservative convex alpha envelope. Row streaming, no full-image copy or AI. */
final class ContourMesh {
 interface Rows {void read(int y,int[] row)throws IOException;}
 private static final class P implements Comparable<P>{
  final int x,y;P(int x,int y){this.x=x;this.y=y;}
  public int compareTo(P p){int c=Integer.compare(x,p.x);return c==0?Integer.compare(y,p.y):c;}
 }
 private static long cross(P a,P b,P c){return (long)(b.x-a.x)*(c.y-a.y)-(long)(b.y-a.y)*(c.x-a.x);}
 private static ArrayList<P> hull(ArrayList<P> points){
  Collections.sort(points);ArrayList<P> unique=new ArrayList<>();for(P p:points)if(unique.isEmpty()||p.compareTo(unique.get(unique.size()-1))!=0)unique.add(p);
  ArrayList<P> a=new ArrayList<>(),b=new ArrayList<>();
  for(P p:unique){while(a.size()>=2&&cross(a.get(a.size()-2),a.get(a.size()-1),p)<=0)a.remove(a.size()-1);a.add(p);}
  for(int i=unique.size()-1;i>=0;i--){P p=unique.get(i);while(b.size()>=2&&cross(b.get(b.size()-2),b.get(b.size()-1),p)<=0)b.remove(b.size()-1);b.add(p);}
  if(a.size()>1)a.remove(a.size()-1);if(b.size()>1)b.remove(b.size()-1);a.addAll(b);return a;
 }
 private static int down(int x,int step){return x/step*step;}
 private static int up(int x,int step,int max){return Math.min(max,(x+step-1)/step*step);}
 private static void check(BooleanSupplier cancel)throws InterruptedIOException{if(cancel.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Cancelled");}
 static IndexedMesh build(int w,int h,int cap,Rows rows,BooleanSupplier cancel)throws IOException{
  if(w<1||h<1||w>2048||h>2048||cap<4||cap>169)throw new IOException("Contour size/budget");
  int[] left=new int[h],right=new int[h],row=new int[w];Arrays.fill(left,w);Arrays.fill(right,-1);
  int minX=w,minY=h,maxX=0,maxY=0;
  for(int y=0;y<h;y++){check(cancel);rows.read(y,row);int lo=w,hi=-1;for(int x=0;x<w;x++)if((row[x]>>>24)!=0){lo=Math.min(lo,x);hi=x;}
   if(hi<0)continue;
   // Pixel footprint plus one pixel of filtering margin on each side.
   left[y]=Math.max(0,lo-1);right[y]=Math.min(w,hi+2);
   minX=Math.min(minX,left[y]);maxX=Math.max(maxX,right[y]);minY=Math.min(minY,Math.max(0,y-1));maxY=Math.max(maxY,Math.min(h,y+2));
  }
  if(maxX<=minX||maxY<=minY)throw new IOException("Empty alpha");
  // Coarsening rounds outward, so never cuts occupied alpha. Use first fitting hull.
  for(int step=1;step<=4096;step*=2){
   check(cancel);ArrayList<P> points=new ArrayList<>(h*4);
   for(int y=0;y<h;y++){if(right[y]<0)continue;
    int x0=down(left[y],step),x1=up(right[y],step,w),y0=down(Math.max(0,y-1),step),y1=up(Math.min(h,y+2),step,h);
    points.add(new P(x0,y0));points.add(new P(x1,y0));points.add(new P(x1,y1));points.add(new P(x0,y1));
   }
   ArrayList<P> poly=hull(points);if(poly.size()<3||poly.size()>cap)continue;
   try{IndexedMesh m=triangulate(poly,w,h);if(covers(m,w,h,left,right,cancel))return m;}catch(InterruptedIOException e){throw e;}catch(IOException e){/* Tiny fan triangle: try wider envelope. */}
  }
  // Full image rectangle is always valid even for very small alpha islands.
  IndexedMesh full=triangulate(new ArrayList<>(Arrays.asList(new P(0,0),new P(w,0),new P(w,h),new P(0,h))),w,h);
  if(!covers(full,w,h,left,right,cancel))throw new IOException("Coverage failed");return full;
 }
 private static IndexedMesh triangulate(ArrayList<P> poly,int w,int h)throws IOException{
  float[] uv=new float[2*poly.size()];for(int i=0;i<poly.size();i++){uv[2*i]=(float)poly.get(i).x/w;uv[2*i+1]=(float)poly.get(i).y/h;}
  short[] tri=new short[3*(poly.size()-2)];for(int i=1;i<poly.size()-1;i++){int j=(i-1)*3;tri[j]=0;tri[j+1]=(short)i;tri[j+2]=(short)(i+1);}
  return new IndexedMesh(uv,tri);
 }
 static boolean contains(IndexedMesh mesh,double u,double v){
  // Generated convex polygon is ordered counterclockwise in numeric UV space.
  int n=mesh.uv.length/2;
  for(int i=0;i<n;i++){int j=(i+1)%n;double ax=mesh.uv[2*i],ay=mesh.uv[2*i+1],bx=mesh.uv[2*j],by=mesh.uv[2*j+1];if((bx-ax)*(v-ay)-(by-ay)*(u-ax)<-1e-8)return false;}
  return true;
 }
 private static boolean covers(IndexedMesh mesh,int w,int h,int[] left,int[] right,BooleanSupplier cancel)throws IOException{
  for(int y=0;y<h;y++){check(cancel);if(right[y]<0)continue;double x0=(double)left[y]/w,x1=(double)right[y]/w,y0=(double)Math.max(0,y-1)/h,y1=(double)Math.min(h,y+2)/h;
   if(!contains(mesh,x0,y0)||!contains(mesh,x1,y0)||!contains(mesh,x1,y1)||!contains(mesh,x0,y1))return false;
  }return true;
 }
}
