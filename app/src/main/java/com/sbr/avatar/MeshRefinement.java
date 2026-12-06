package com.sbr.avatar;
import java.io.IOException;
import java.util.Arrays;

/** Insert a centroid in one triangle, preserving every old vertex and boundary edge. */
final class MeshRefinement {
 final IndexedMesh mesh;final int a,b,c,oldVertices;final double wa,wb,wc;
 private MeshRefinement(IndexedMesh mesh,int a,int b,int c,int n,double wa,double wb,double wc){
  this.mesh=mesh;this.a=a;this.b=b;this.c=c;oldVertices=n;this.wa=wa;this.wb=wb;this.wc=wc;
 }
 static double cross(double ax,double ay,double bx,double by,double cx,double cy){return (bx-ax)*(cy-ay)-(by-ay)*(cx-ax);}
 static double area(IndexedMesh m,int i){int j=3*i,a=2*m.triangles[j],b=2*m.triangles[j+1],c=2*m.triangles[j+2];return cross(m.uv[a],m.uv[a+1],m.uv[b],m.uv[b+1],m.uv[c],m.uv[c+1]);}
 static int pick(IndexedMesh m,double u,double v){
  if(!Double.isFinite(u)||!Double.isFinite(v)||u<0||u>1||v<0||v>1)return -1;
  for(int j=0;j<m.triangles.length;j+=3){
   int a=2*m.triangles[j],b=2*m.triangles[j+1],c=2*m.triangles[j+2];
   if(cross(m.uv[a],m.uv[a+1],m.uv[b],m.uv[b+1],u,v)>=-1e-9&&cross(m.uv[b],m.uv[b+1],m.uv[c],m.uv[c+1],u,v)>=-1e-9&&cross(m.uv[c],m.uv[c+1],m.uv[a],m.uv[a+1],u,v)>=-1e-9)return j/3;
  }return -1;
 }
 static MeshRefinement split(IndexedMesh old,int face)throws IOException{
  if(face<0||face>=old.triangles.length/3)throw new IOException("Invalid triangle");
  int j=3*face,a=2*old.triangles[j],b=2*old.triangles[j+1],c=2*old.triangles[j+2];return insert(old,face,((double)old.uv[a]+old.uv[b]+old.uv[c])/3,((double)old.uv[a+1]+old.uv[b+1]+old.uv[c+1])/3);
 }
 static MeshRefinement insert(IndexedMesh old,int face,double u,double v)throws IOException{
  if(face<0||face>=old.triangles.length/3||!Double.isFinite(u)||!Double.isFinite(v)||u<0||u>1||v<0||v>1)throw new IOException("Invalid insertion");
  int n=old.uv.length/2;if(n>=IndexedMesh.MAX_VERTICES||old.triangles.length/3+2>IndexedMesh.MAX_TRIANGLES)throw new IOException("Vertex/triangle budget reached");
  int j=3*face,a=old.triangles[j],b=old.triangles[j+1],c=old.triangles[j+2];
  float[] uv=Arrays.copyOf(old.uv,old.uv.length+2);
  uv[2*n]=(float)u;uv[2*n+1]=(float)v;
  double x=uv[2*n],y=uv[2*n+1],den=area(old,face);
  double wa=cross(uv[2*b],uv[2*b+1],uv[2*c],uv[2*c+1],x,y)/den;
  double wb=cross(uv[2*c],uv[2*c+1],uv[2*a],uv[2*a+1],x,y)/den,wc=1-wa-wb;
  if(wa<=0||wb<=0||wc<=0)throw new IOException("Insertion must be strictly inside triangle");
  short[] tri=Arrays.copyOf(old.triangles,old.triangles.length+6);
  // Replace one face in place, append the other two. No neighbour edge is split.
  tri[j]=(short)a;tri[j+1]=(short)b;tri[j+2]=(short)n;
  j=old.triangles.length;tri[j]=(short)b;tri[j+1]=(short)c;tri[j+2]=(short)n;
  tri[j+3]=(short)c;tri[j+4]=(short)a;tri[j+5]=(short)n;
  return new MeshRefinement(new IndexedMesh(uv,tri),a,b,c,n,wa,wb,wc);
 }
 double[] offsets(double[] old)throws IOException{
  if(old==null||old.length!=oldVertices*2)throw new IOException("Keyform offset count");
  for(double v:old)if(!Double.isFinite(v)||Math.abs(v)>40)throw new IOException("Keyform offset range");
  double[] out=Arrays.copyOf(old,old.length+2);
  for(int k=0;k<2;k++)out[old.length+k]=Math.max(-40,Math.min(40,wa*old[2*a+k]+wb*old[2*b+k]+wc*old[2*c+k]));
  return out;
 }
}
