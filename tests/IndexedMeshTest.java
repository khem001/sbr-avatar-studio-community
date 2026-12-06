package com.sbr.avatar;
import java.io.IOException;
public final class IndexedMeshTest{
 static void ok(boolean v){if(!v)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("invalid indexed mesh accepted");}
 public static void main(String[] args)throws Exception{
  float[] quad={0,0,1,0,0,1,1,1};short[] faces={0,1,2,1,3,2};ok(new IndexedMesh(quad,faces).uv.length==8);
  reject(()->new IndexedMesh(quad,new short[]{0,2,1,1,3,2}));
  reject(()->new IndexedMesh(quad,new short[]{0,1,2,0,1,2}));
  reject(()->new IndexedMesh(quad,new short[]{0,1,4}));
  reject(()->new IndexedMesh(new float[]{0,0,0,0,1,1},new short[]{0,1,2}));
  boolean[] cells=new boolean[64];cells[0]=true;cells[1]=true;cells[8]=true;
  IndexedMesh m=IndexedMesh.trim(8,cells);ok(m.uv.length/2==8&&m.triangles.length==18);
  reject(()->IndexedMesh.trim(8,new boolean[64]));
  MeshLimits.count(4,64,false);reject(()->MeshLimits.count(4,65,false));
  for(int g=2;g<=12;g++){
   IndexedMesh exact=IndexedMesh.regular(g);int n=(g+1)*(g+1);ok(exact.uv.length==2*n&&exact.triangles.length==6*g*g);
   float[] off=new float[2*n];for(int i=0;i<off.length;i++)off[i]=(i%9)-4;
   float[] pos=exact.positions(12,20,98,143,off);
   for(int i=0;i<n;i++){float[] old=RigEditorMath.vertex(g,i,12,20,98,143,off);ok(Math.abs(old[0]-pos[2*i])<.0001&&Math.abs(old[1]-pos[2*i+1])<.0001);}
   int j=0;for(int y=0;y<g;y++)for(int x=0;x<g;x++){int a=y*(g+1)+x,b=a+1,c=a+g+1,d=c+1;for(int k:new int[]{a,b,c,b,d,c})ok(exact.triangles[j++]==k);}
  }
  System.out.println("Indexed mesh winding, indices, transparent cell pruning, exact grid conversion and V4 limits passed");
 }
}
