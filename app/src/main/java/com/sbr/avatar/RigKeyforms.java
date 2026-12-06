package com.sbr.avatar;
import java.io.IOException;
import org.json.*;
/** Shared editor and Connect keyform engine; deterministic, no AI inference. */
final class RigKeyforms {
 static int vertexCount(JSONObject l)throws Exception{return l.has("mesh")?MeshPack.readIndexed(l.getJSONObject("mesh")).uv.length/2:(l.getInt("grid")+1)*(l.getInt("grid")+1);}
 static JSONArray channel(JSONObject l,String name,double endpoint,boolean create)throws Exception{
  JSONArray channels=l.optJSONArray("keyforms");if(channels==null){if(!create)return null;channels=new JSONArray();l.put("keyforms",channels);}
  JSONObject channel=null;for(int n=0;n<channels.length();n++)if(name.equals(channels.getJSONObject(n).getString("param")))channel=channels.getJSONObject(n);
  int count=2*vertexCount(l);
  if(channel==null){if(!create)return null;if(channels.length()>=4)throw new IOException("สูงสุด 4 พารามิเตอร์ต่อชิ้น");channel=new JSONObject();channel.put("param",name);JSONArray keys=new JSONArray();keys.put(key(0,count));channel.put("keys",keys);channels.put(channel);}
  JSONArray keys=channel.getJSONArray("keys");for(int n=0;n<keys.length();n++){JSONObject k=keys.getJSONObject(n);if(k.getDouble("at")==endpoint)return k.getJSONArray("offsets");}
  if(!create)return null;if(keys.length()>=5)throw new IOException("Keyform เต็ม 5 ค่า");
  JSONObject fresh=key(endpoint,count);JSONArray ordered=new JSONArray();boolean added=false;for(int n=0;n<keys.length();n++){JSONObject k=keys.getJSONObject(n);if(!added&&k.getDouble("at")>endpoint){ordered.put(fresh);added=true;}ordered.put(k);}if(!added)ordered.put(fresh);channel.put("keys",ordered);return fresh.getJSONArray("offsets");
 }
 private static JSONObject key(double at,int count)throws Exception{JSONObject k=new JSONObject();k.put("at",at);JSONArray off=new JSONArray();for(int n=0;n<count;n++)off.put(0);k.put("offsets",off);return k;}

 static float[] readOffsets(JSONObject layer,String param,double at)throws Exception{float[] out=new float[2*vertexCount(layer)];JSONArray values=channel(layer,param,at,false);if(values!=null)for(int i=0;i<out.length;i++)out[i]=(float)values.getDouble(i);return out;}
 static float[] positions(JSONObject layer,float[] offsets)throws Exception{IndexedMesh m=layer.has("mesh")?MeshPack.readIndexed(layer.getJSONObject("mesh")):IndexedMesh.regular(layer.getInt("grid"));return m.positions((float)layer.getDouble("x"),(float)layer.getDouble("y"),(float)layer.getDouble("w"),(float)layer.getDouble("h"),offsets);}
 static void writeOffsets(JSONObject layer,String param,double at,float[] values)throws Exception{if(at==0||values.length!=2*vertexCount(layer))throw new IOException("Keyform bounds");for(float v:values)if(!Float.isFinite(v)||Math.abs(v)>40)throw new IOException("Offset bounds");JSONArray a=channel(layer,param,at,true);for(int i=0;i<values.length;i++)a.put(i,(double)values[i]);}
 static void indexed(JSONObject layer)throws Exception{
  if(layer.has("mesh"))return;IndexedMesh mesh=IndexedMesh.regular(layer.getInt("grid"));layer.put("mesh",MeshPack.indexedJson(mesh));layer.remove("grid");
 }
 static void refine(JSONObject candidate,MeshRefinement change)throws Exception{
  PairKeyform.refine(candidate,change);
  candidate.put("mesh",MeshPack.indexedJson(change.mesh));candidate.remove("grid");
  JSONArray channels=candidate.optJSONArray("keyforms");
  if(channels!=null)for(int k=0;k<channels.length();k++){
   JSONArray keys=channels.getJSONObject(k).getJSONArray("keys");
   for(int z=0;z<keys.length();z++){
    JSONObject key=keys.getJSONObject(z);JSONArray old=key.getJSONArray("offsets");double[] values=new double[old.length()];for(int j=0;j<values.length;j++)values[j]=old.getDouble(j);
    double[] next=change.offsets(values);JSONArray remapped=new JSONArray();for(double v:next)remapped.put(v);key.put("offsets",remapped);
   }
  }
 }
}
