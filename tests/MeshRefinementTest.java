package com.sbr.avatar;
import java.io.IOException;
import java.util.Arrays;
public final class MeshRefinementTest {
 static void ok(boolean b){if(!b)throw new AssertionError();}
 interface Run{void run()throws Exception;}
 static void reject(Run r)throws Exception{try{r.run();}catch(IOException expected){return;}throw new AssertionError("Invalid refinement accepted");}
 static double sum(IndexedMesh m){double n=0;for(int i=0;i<m.triangles.length/3;i++)n+=MeshRefinement.area(m,i);return n;}
 public static void main(String[] args)throws Exception{
  for(int g=2;g<=11;g++){
   IndexedMesh m=IndexedMesh.regular(g);int face=g;MeshRefinement r=MeshRefinement.split(m,face);
   ok(r.mesh.uv.length==m.uv.length+2&&r.mesh.triangles.length==m.triangles.length+6);
   ok(Arrays.equals(m.uv,Arrays.copyOf(r.mesh.uv,m.uv.length)));
   for(int i=0;i<m.triangles.length;i++)if(i/3!=face)ok(r.mesh.triangles[i]==m.triangles[i]);
   ok(Math.abs(sum(m)-sum(r.mesh))<1e-7);
   double[] d=new double[m.uv.length];for(int i=0;i<d.length;i++)d[i]=(i%81)-40;
   double[] next=r.offsets(d);ok(Arrays.equals(d,Arrays.copyOf(next,d.length)));
   for(int k=0;k<2;k++)ok(Math.abs(next[d.length+k]-(r.wa*d[2*r.a+k]+r.wb*d[2*r.b+k]+r.wc*d[2*r.c+k]))<1e-10);
   double[] zero=r.offsets(new double[d.length]);for(double v:zero)ok(v==0);
   ok(MeshRefinement.pick(m,r.mesh.uv[d.length],r.mesh.uv[d.length+1])==face);
   ok(MeshRefinement.pick(m,-.01,.5)==-1);reject(()->r.offsets(new double[2]));
  }
  reject(()->MeshRefinement.split(IndexedMesh.regular(12),0));
  reject(()->MeshRefinement.split(IndexedMesh.regular(2),-1));
  reject(()->MeshRefinement.split(IndexedMesh.regular(2),8));
  IndexedMesh m=IndexedMesh.regular(2);for(int i=0;i<30;i++){double area=sum(m);int largest=0;for(int j=1;j<m.triangles.length/3;j++)if(MeshRefinement.area(m,j)>MeshRefinement.area(m,largest))largest=j;m=MeshRefinement.split(m,largest).mesh;ok(Math.abs(sum(m)-area)<1e-7);}
  System.out.println("Triangle split, boundary/area preservation, interpolation, repeated refinement and budgets passed");
 }
}
