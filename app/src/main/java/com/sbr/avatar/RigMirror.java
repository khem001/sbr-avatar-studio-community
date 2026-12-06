package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** Authoring-only horizontal UV reflection and barycentric transfer of explicit keys. */
final class RigMirror {
 static double endpoint(JSONObject o,String key)throws Exception{
  Object value=o.get(key);if(!(value instanceof Number))throw new IOException("Endpoint number");double v=((Number)value).doubleValue();if(!Double.isFinite(v)||v==0||Math.abs(v)>1)throw new IOException("Nonzero endpoint required");return v;
 }
 private static void checkEndpoint(String param,double at)throws IOException{
  if(!Double.isFinite(at)||at==0||Math.abs(at)>1||at<0&&!PairKeyform.signed(param))throw new IOException("Invalid key endpoint");
 }
 static JSONArray reflect(JSONObject source,JSONObject target,JSONArray values)throws Exception{
  IndexedMesh a=MeshPrecision.mesh(source),b=MeshPrecision.mesh(target);if(values.length()!=a.uv.length)throw new IOException("Source offset count");
  double[] v=new double[a.uv.length];for(int i=0;i<v.length;i++){v[i]=values.getDouble(i);if(!Double.isFinite(v[i])||Math.abs(v[i])>40)throw new IOException("Offset range");}
  JSONArray out=new JSONArray();
  for(int n=0;n<b.uv.length;n+=2){
   double u=1.0-b.uv[n],y=b.uv[n+1];int face=-1;double wa=0,wb=0,wc=0;
   for(int q=0;q<a.triangles.length;q+=3){
    int i=2*a.triangles[q],k=2*a.triangles[q+1],l=2*a.triangles[q+2];
    double den=MeshRefinement.cross(a.uv[i],a.uv[i+1],a.uv[k],a.uv[k+1],a.uv[l],a.uv[l+1]);
    double aa=MeshRefinement.cross(a.uv[k],a.uv[k+1],a.uv[l],a.uv[l+1],u,y)/den,bb=MeshRefinement.cross(a.uv[l],a.uv[l+1],a.uv[i],a.uv[i+1],u,y)/den,cc=1-aa-bb;
    if(aa>=-1e-6&&bb>=-1e-6&&cc>=-1e-6){face=q;wa=Math.max(0,aa);wb=Math.max(0,bb);wc=Math.max(0,cc);double sum=wa+wb+wc;wa/=sum;wb/=sum;wc/=sum;break;}
   }
   if(face<0)throw new IOException("Reflected target vertex "+(n/2)+" outside source mesh");
   int i=2*a.triangles[face],k=2*a.triangles[face+1],l=2*a.triangles[face+2];
   out.put(Math.max(-40,Math.min(40,-(wa*v[i]+wb*v[k]+wc*v[l]))));
   out.put(Math.max(-40,Math.min(40,wa*v[i+1]+wb*v[k+1]+wc*v[l+1])));
  }return out;
 }
 static void transfer(JSONObject source,JSONObject target,String from,double fromAt,String to,double toAt,boolean replace)throws Exception{
  checkEndpoint(from,fromAt);checkEndpoint(to,toAt);
  JSONArray src=RigKeyforms.channel(source,from,fromAt,false);if(src==null)throw new IOException("Source key not authored");
  if(RigKeyforms.channel(target,to,toAt,false)!=null&&!replace)throw new IOException("Target key exists; explicit replace required");
  JSONArray mirrored=reflect(source,target,src);
  JSONArray dest=RigKeyforms.channel(target,to,toAt,true);for(int i=0;i<mirrored.length();i++)dest.put(i,mirrored.getDouble(i));
 }
 static void transferPair(JSONObject source,JSONObject target,String a,String b,int x,int y,int tx,int ty,boolean replace)throws Exception{
  JSONObject src=source.optJSONObject("pairKeyform");if(src==null)throw new IOException("Source pair missing");
  JSONArray values=PairKeyform.corner(src,x,y);if(values==null)throw new IOException("Source corner missing");
  checkEndpoint(a,tx);checkEndpoint(b,ty);if(a.equals(b)||Math.abs(tx)!=1||Math.abs(ty)!=1)throw new IOException("Pair axes");
  JSONObject pair=target.optJSONObject("pairKeyform");if(pair==null)pair=new JSONObject().put("a",a).put("b",b).put("corners",new JSONArray());else pair=new JSONObject(pair.toString());
  if(!a.equals(pair.getString("a"))||!b.equals(pair.getString("b")))throw new IOException("Destination pair axes differ");
  JSONArray dest=PairKeyform.corner(pair,tx,ty);if(dest!=null&&!replace)throw new IOException("Target corner exists; explicit replace required");
  JSONArray out=reflect(source,target,values);if(dest==null)pair.getJSONArray("corners").put(new JSONObject().put("x",tx).put("y",ty).put("offsets",out));else for(int i=0;i<out.length();i++)dest.put(i,out.getDouble(i));
  target.put("pairKeyform",pair);
 }
}
