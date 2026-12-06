package com.sbr.avatar;
import java.io.IOException;
import java.util.*;

/** Neutral UV positions and positive-winding triangles; bounded per drawable. */
final class IndexedMesh {
 static final int MAX_VERTICES=169,MAX_TRIANGLES=288;
 final float[] uv; final short[] triangles;
 IndexedMesh(float[] uv,short[] indices)throws IOException{
  if(uv==null||uv.length<6||uv.length>338||uv.length%2!=0||indices==null||indices.length<3||indices.length>864||indices.length%3!=0)throw new IOException("Indexed mesh size");
  int n=uv.length/2;boolean[] used=new boolean[n];HashSet<Integer> faces=new HashSet<>();
  for(float v:uv)if(!Float.isFinite(v)||v<0||v>1)throw new IOException("Invalid UV");
  for(int i=0;i<indices.length;i+=3){int a=indices[i],b=indices[i+1],c=indices[i+2];
   if(a<0||a>=n||b<0||b>=n||c<0||c>=n||a==b||b==c||a==c)throw new IOException("Invalid triangle index");
   double area=(uv[2*b]-uv[2*a])*(double)(uv[2*c+1]-uv[2*a+1])-(uv[2*b+1]-uv[2*a+1])*(double)(uv[2*c]-uv[2*a]);
   if(area<=1e-7)throw new IOException("Degenerate or reversed triangle");
   int lo=Math.min(a,Math.min(b,c)),hi=Math.max(a,Math.max(b,c)),mid=a+b+c-lo-hi;
   if(!faces.add((lo*169+mid)*169+hi))throw new IOException("Duplicate triangle");
   used[a]=used[b]=used[c]=true;
  }
  for(boolean b:used)if(!b)throw new IOException("Unused vertex");
  this.uv=uv.clone();triangles=indices.clone();
 }
 /** Exact row-major conversion, matching mesh.js grid(). Keyform indices stay identical. */
 static IndexedMesh regular(int g)throws IOException{
  if(g<2||g>12)throw new IOException("Invalid grid");
  int stride=g+1;float[] uv=new float[2*stride*stride];short[] tri=new short[6*g*g];int i=0;
  for(int y=0;y<=g;y++)for(int x=0;x<=g;x++){uv[i++]=(float)x/g;uv[i++]=(float)y/g;}
  i=0;for(int y=0;y<g;y++)for(int x=0;x<g;x++){int a=y*stride+x,b=a+1,c=a+stride,d=c+1;for(int k:new int[]{a,b,c,b,d,c})tri[i++]=(short)k;}
  return new IndexedMesh(uv,tri);
 }
 float[] positions(float x,float y,float w,float h,float[] offsets){
  if(offsets.length!=uv.length)throw new IllegalArgumentException("Offset count");
  float[] out=new float[uv.length];for(int i=0;i<uv.length;i+=2){out[i]=x+uv[i]*w+offsets[i];out[i+1]=y+uv[i+1]*h+offsets[i+1];}return out;
 }
 /** Remove empty grid cells; caller includes one pixel sampling margin. */
 static IndexedMesh trim(int grid,boolean[] occupied)throws IOException{
  if(grid<2||grid>12||occupied==null||occupied.length!=grid*grid)throw new IOException("Invalid grid");
  int stride=grid+1;int[] map=new int[stride*stride];Arrays.fill(map,-1);
  float[] uv=new float[map.length*2];short[] tri=new short[grid*grid*6];int vertices=0,ni=0;
  for(int y=0;y<grid;y++)for(int x=0;x<grid;x++){
   if(!occupied[y*grid+x])continue;
   int a=y*stride+x,b=a+1,c=a+stride,d=c+1;
   for(int k:new int[]{a,b,c,d})if(map[k]<0){map[k]=vertices;uv[vertices*2]=(float)(k%stride)/grid;uv[vertices*2+1]=(float)(k/stride)/grid;vertices++;}
   for(int k:new int[]{a,b,c,b,d,c})tri[ni++]=(short)map[k];
  }
  return new IndexedMesh(Arrays.copyOf(uv,vertices*2),Arrays.copyOf(tri,ni));
 }
}
