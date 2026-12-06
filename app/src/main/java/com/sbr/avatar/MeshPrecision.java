package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Authoring-only mesh tools. No runtime renderer or inference changes. */
final class MeshPrecision {
 static IndexedMesh mesh(JSONObject layer)throws Exception{return layer.has("mesh")?MeshPack.readIndexed(layer.getJSONObject("mesh")):IndexedMesh.regular(layer.getInt("grid"));}
 static double number(JSONObject obj,String key,double lo,double hi)throws Exception{
  Object o=obj.get(key);if(!(o instanceof Number))throw new IOException("Numeric field");double v=((Number)o).doubleValue();if(!Double.isFinite(v)||v<lo||v>hi)throw new IOException("Numeric range");return v;
 }
 static float[] neutral(JSONObject layer)throws Exception{IndexedMesh m=mesh(layer);return m.positions((float)layer.getDouble("x"),(float)layer.getDouble("y"),(float)layer.getDouble("w"),(float)layer.getDouble("h"),new float[m.uv.length]);}
 static void uv(JSONObject layer,JSONArray changes)throws Exception{
  IndexedMesh old=mesh(layer);float[] uv=old.uv.clone();int n=uv.length/2;if(changes.length()<1||changes.length()>n)throw new IOException("UV selection");
  Set<Integer> seen=new HashSet<>();for(int i=0;i<changes.length();i++){JSONObject p=changes.getJSONObject(i);HubLocalCommands.keys(p,"index","u","v");int index=(int)HubDraftCommands.integer(p,"index",0,n-1);if(!seen.add(index))throw new IOException("Duplicate vertex");uv[index*2]=(float)number(p,"u",0,1);uv[index*2+1]=(float)number(p,"v",0,1);}
  IndexedMesh checked=new IndexedMesh(uv,old.triangles);
  layer.put("mesh",MeshPack.indexedJson(checked));layer.remove("grid");
 }
 static int folded(IndexedMesh mesh,float[] vertices,double[] off){
  int bad=0;for(int i=0;i<mesh.triangles.length;i+=3){int a=2*mesh.triangles[i],b=2*mesh.triangles[i+1],c=2*mesh.triangles[i+2];double ax=vertices[a]+off[a],ay=vertices[a+1]+off[a+1],bx=vertices[b]+off[b],by=vertices[b+1]+off[b+1],cx=vertices[c]+off[c],cy=vertices[c+1]+off[c+1];if((bx-ax)*(cy-ay)-(by-ay)*(cx-ax)<=1e-6)bad++;}return bad;
 }
 static JSONObject inspect(JSONObject layer)throws Exception{
  IndexedMesh m=mesh(layer);float[] v=neutral(layer);JSONArray report=new JSONArray();int warnings=0;JSONArray channels=layer.optJSONArray("keyforms");if(channels!=null)for(int i=0;i<channels.length();i++){JSONObject channel=channels.getJSONObject(i);JSONArray keys=channel.getJSONArray("keys");for(int k=0;k<keys.length();k++){JSONObject key=keys.getJSONObject(k);JSONArray a=key.getJSONArray("offsets");double[] values=new double[v.length];for(int z=0;z<values.length;z++)values[z]=a.getDouble(z);int bad=folded(m,v,values);warnings+=bad;if(bad>0)report.put(new JSONObject().put("param",channel.getString("param")).put("at",key.getDouble("at")).put("folded_triangles",bad));}}
  return new JSONObject().put("vertex_count",v.length/2).put("triangle_count",m.triangles.length/3).put("folded_triangle_samples",warnings).put("warnings",report).put("scope","authored single-channel keys only; excludes combined poses, runtime deformation and physics");
 }
}
