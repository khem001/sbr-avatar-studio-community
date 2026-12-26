package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Conservative interior-star removal. Preserve boundary and all surviving authored offsets. */
final class MeshTopology {
 private static double cross(IndexedMesh m,int a,int b,int c){return MeshRefinement.cross(m.uv[a*2],m.uv[a*2+1],m.uv[b*2],m.uv[b*2+1],m.uv[c*2],m.uv[c*2+1]);}
 static void removeInterior(JSONObject layer,int removed)throws Exception{
  IndexedMesh old=MeshPrecision.mesh(layer);int n=old.uv.length/2;
  if(removed<0||removed>=n||n<=3)throw new IOException("Vertex removal bounds");
  Map<Integer,Integer> next=new HashMap<>();Set<Integer> incoming=new HashSet<>();ArrayList<Integer> faces=new ArrayList<>();
  int incident=0;
  for(int i=0;i<old.triangles.length;i+=3){
   int a=old.triangles[i],b=old.triangles[i+1],c=old.triangles[i+2];
   if(a!=removed&&b!=removed&&c!=removed){faces.add(a);faces.add(b);faces.add(c);continue;}
   int from=a==removed?b:b==removed?c:a,to=a==removed?c:b==removed?a:b;
   if(next.put(from,to)!=null||!incoming.add(to))throw new IOException("Non-manifold vertex");
   incident++;
  }
  if(incident<3||!next.keySet().equals(incoming))throw new IOException("Only closed interior vertex stars can be removed");
  ArrayList<Integer> ring=new ArrayList<>();int first=Collections.min(next.keySet()),current=first;
  do{if(ring.contains(current)||!next.containsKey(current))throw new IOException("Disconnected vertex star");ring.add(current);current=next.get(current);}while(current!=first);
  if(ring.size()!=incident)throw new IOException("Disconnected vertex star");
  // Restrict to strictly convex single-ring cavities; no guesses about concave holes.
  // Check every ring point against every oriented edge to reject self intersections.
  for(int i=0;i<ring.size();i++){
   int a=ring.get(i),b=ring.get((i+1)%ring.size());
   for(int c:ring)if(c!=a&&c!=b&&cross(old,a,b,c)<=1e-7)throw new IOException("Cavity not strictly convex");
  }
  for(int i=1;i<ring.size()-1;i++){faces.add(first);faces.add(ring.get(i));faces.add(ring.get(i+1));}
  float[] uv=new float[old.uv.length-2];System.arraycopy(old.uv,0,uv,0,removed*2);System.arraycopy(old.uv,removed*2+2,uv,removed*2,old.uv.length-removed*2-2);
  short[] tri=new short[faces.size()];for(int i=0;i<tri.length;i++){int id=faces.get(i);tri[i]=(short)(id>removed?id-1:id);}
  IndexedMesh checked=new IndexedMesh(uv,tri);
  // Prepare keyforms before mutating layer; removed index is dropped, other values unchanged.
  JSONArray channels=layer.optJSONArray("keyforms"),remapped=null;
  if(channels!=null){remapped=new JSONArray(channels.toString());for(int i=0;i<remapped.length();i++){
   JSONArray keys=remapped.getJSONObject(i).getJSONArray("keys");for(int k=0;k<keys.length();k++){
    JSONObject key=keys.getJSONObject(k);JSONArray before=key.getJSONArray("offsets"),after=new JSONArray();
    if(before.length()!=n*2)throw new IOException("Offset count");
    for(int z=0;z<n;z++)if(z!=removed){after.put(before.getDouble(z*2));after.put(before.getDouble(z*2+1));}key.put("offsets",after);
   }
  }}
  PairKeyform.remove(layer,removed,n);
  JSONObject encoded=MeshPack.indexedJson(checked);layer.put("mesh",encoded);layer.remove("grid");if(remapped!=null)layer.put("keyforms",remapped);
 }
}
