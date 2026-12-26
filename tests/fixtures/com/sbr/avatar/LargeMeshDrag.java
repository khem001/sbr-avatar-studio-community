package com.sbr.avatar;
import java.io.IOException;
/** Local authoring state, bounded moves and no change to caller's mesh until commit. */
final class LargeMeshDrag {
 final IndexedMesh mesh;final float width,height;final boolean rig;
 final float[] values,initial;
 LargeMeshDrag(IndexedMesh mesh,float width,float height,float[] offsets){
  if(mesh==null||!Float.isFinite(width)||!Float.isFinite(height)||width<1||height<1||width>260||height>330||offsets!=null&&offsets.length!=mesh.uv.length)throw new IllegalArgumentException("Mesh view");
  this.mesh=mesh;this.width=width;this.height=height;rig=offsets!=null;values=(rig?offsets:mesh.uv).clone();initial=values.clone();
  for(float v:values)if(!Float.isFinite(v)||rig&&Math.abs(v)>40)throw new IllegalArgumentException("Mesh values");
 }
 float x(int i){return rig?mesh.uv[2*i]*width+values[2*i]:values[2*i]*width;}
 float y(int i){return rig?mesh.uv[2*i+1]*height+values[2*i+1]:values[2*i+1]*height;}
 boolean move(int i,float x,float y){
  if(i<0||i>=values.length/2||!Float.isFinite(x)||!Float.isFinite(y))return false;
  float a=values[i*2],b=values[i*2+1];
  values[i*2]=rig?clamp(x-mesh.uv[i*2]*width,-40,40):clamp(x/width,0,1);
  values[i*2+1]=rig?clamp(y-mesh.uv[i*2+1]*height,-40,40):clamp(y/height,0,1);
  if(!rig)try{new IndexedMesh(values,mesh.triangles);}catch(IOException e){values[i*2]=a;values[i*2+1]=b;return false;}
  return true;
 }
 static float clamp(float v,float a,float b){return Math.max(a,Math.min(b,v));}
 boolean changed(){return !java.util.Arrays.equals(initial,values);}
 float[] result(){return values.clone();}
 void restore(float[] before){if(before.length!=values.length)throw new IllegalArgumentException();System.arraycopy(before,0,values,0,values.length);}
}
