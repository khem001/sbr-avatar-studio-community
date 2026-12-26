package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Editable existing keys and interpolated insertion, without changing runtime format. */
final class KeyformSheet {
 static boolean valid(String axis,double at){return Double.isFinite(at)&&at!=0&&at<=1&&at>=(PairKeyform.signed(axis)?-1:0);}
 static JSONArray keys(JSONObject layer,String axis)throws Exception{
  JSONArray channels=layer.optJSONArray("keyforms");
  if(channels!=null)for(int i=0;i<channels.length();i++){JSONObject c=channels.getJSONObject(i);if(axis.equals(c.getString("param")))return c.getJSONArray("keys");}
  return new JSONArray();
 }
 static String[] choices(JSONObject layer,String axis)throws Exception{
  TreeSet<Double> values=new TreeSet<>();values.add(1.0);if(PairKeyform.signed(axis))values.add(-1.0);
  if(layer!=null){JSONArray a=keys(layer,axis);for(int i=0;i<a.length();i++){double at=a.getJSONObject(i).getDouble("at");if(valid(axis,at))values.add(at);}}
  String[] out=new String[values.size()];int i=0;for(double v:values)out[i++]=Double.toString(v);return out;
 }
 static void insert(JSONObject candidate,String axis,double at)throws Exception{
  if(!valid(axis,at))throw new IOException("Invalid non-neutral key");
  JSONArray a=keys(candidate,axis);
  if(a.length()>=5)throw new IOException("Maximum 5 keys including neutral");
  JSONObject lo=null,hi=null;
  for(int i=0;i<a.length();i++){
   JSONObject k=a.getJSONObject(i);double v=k.getDouble("at");if(v==at)throw new IOException("Key already exists");
   if(v<at)lo=k;else if(hi==null)hi=k;
  }
  int count=2*RigKeyforms.vertexCount(candidate);float[] result=new float[count];
  if(lo!=null||hi!=null){
   if(lo==null)lo=hi;if(hi==null)hi=lo;
   double from=lo.getDouble("at"),to=hi.getDouble("at"),t=from==to?0:(at-from)/(to-from);
   JSONArray l=lo.getJSONArray("offsets"),h=hi.getJSONArray("offsets");
   if(l.length()!=count||h.length()!=count)throw new IOException("Invalid key size");
   for(int i=0;i<count;i++)result[i]=(float)(l.getDouble(i)+(h.getDouble(i)-l.getDouble(i))*t);
  }
  RigKeyforms.writeOffsets(candidate,axis,at,result);
 }
}
