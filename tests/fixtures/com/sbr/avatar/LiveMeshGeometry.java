package com.sbr.avatar;
import org.json.*;
/** Bounded geometry derived from validated committed mesh, no raster or network work. */
final class LiveMeshGeometry {
 final float[] uv;final int[] triangles;final String deformer,physics;final int keyforms;
 private LiveMeshGeometry(float[] u,int[] t,String d,String p,int k){uv=u;triangles=t;deformer=d;physics=p;keyforms=k;}
 static LiveMeshGeometry read(JSONObject layer)throws Exception{
  float[] uv;int[] tri;
  JSONObject mesh=layer.optJSONObject("mesh");
  if(mesh!=null){
   JSONArray a=mesh.getJSONArray("uv"),b=mesh.getJSONArray("triangles");
   if(a.length()<6||a.length()>16384||a.length()%2!=0||b.length()<3||b.length()>49152||b.length()%3!=0)throw new java.io.IOException("Live mesh bounds");
   uv=new float[a.length()];tri=new int[b.length()];
   for(int i=0;i<uv.length;i++){double v=a.getDouble(i);if(!Double.isFinite(v)||v<0||v>1)throw new java.io.IOException("Live UV bounds");uv[i]=(float)v;}
   for(int i=0;i<tri.length;i++){int v=b.getInt(i);if(v<0||v>=uv.length/2)throw new java.io.IOException("Live triangle bounds");tri[i]=v;}
  }else{
   int g=layer.getInt("grid");if(g<2||g>12)throw new java.io.IOException("Live grid bounds");
   uv=new float[(g+1)*(g+1)*2];tri=new int[g*g*6];int t=0;
   for(int y=0;y<=g;y++)for(int x=0;x<=g;x++){int i=(y*(g+1)+x)*2;uv[i]=(float)x/g;uv[i+1]=(float)y/g;}
   for(int y=0;y<g;y++)for(int x=0;x<g;x++){int a=y*(g+1)+x,b=a+1,c=a+g+1,d=c+1;tri[t++]=a;tri[t++]=b;tri[t++]=c;tri[t++]=b;tri[t++]=d;tri[t++]=c;}
  }
  JSONObject ph=layer.optJSONObject("physics");String physics=ph==null?"ไม่มี":("weight "+ph.getDouble("weight")+" · stiffness "+ph.getDouble("stiffness")+" · damping "+ph.getDouble("damping"));
  JSONArray keys=layer.optJSONArray("keyforms");
  return new LiveMeshGeometry(uv,tri,layer.optString("deformer",""),physics,keys==null?0:keys.length());
 }
}
