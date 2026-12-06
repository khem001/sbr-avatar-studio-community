package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import org.json.*;
/** One bounded two-axis residual surface per layer. Neutral axes have zero correction. */
final class PairKeyform {
 static int sign(Object value)throws IOException{if(!(value instanceof Number))throw new IOException("Corner sign");double v=((Number)value).doubleValue();if(v!=1&&v!=-1)throw new IOException("Corner sign");return (int)v;}
 static boolean signed(String id){return !CustomParameters.BUILTIN.contains(id)||Arrays.asList("yaw","pitch","roll","gazeX","gazeY","browL","browR").contains(id);}
 static JSONObject clean(JSONObject p,Set<String> allowed,int count)throws Exception{
  String a=p.getString("a"),b=p.getString("b");if(a.equals(b)||!allowed.contains(a)||!allowed.contains(b))throw new IOException("Pair axes");
  JSONArray source=p.getJSONArray("corners"),out=new JSONArray();if(source.length()<1||source.length()>4)throw new IOException("Pair corner count");Set<Integer> seen=new HashSet<>();
  for(int i=0;i<source.length();i++){JSONObject c=source.getJSONObject(i);int x=sign(c.get("x")),y=sign(c.get("y"));if(x<0&&!signed(a)||y<0&&!signed(b)||!seen.add((x+1)*3+y+1))throw new IOException("Pair corner");JSONArray v=c.getJSONArray("offsets"),values=new JSONArray();if(v.length()!=count)throw new IOException("Pair offset count");for(int z=0;z<count;z++){Object o=v.get(z);if(!(o instanceof Number))throw new IOException("Pair offset");double n=((Number)o).doubleValue();if(!Double.isFinite(n)||Math.abs(n)>40)throw new IOException("Pair offset range");values.put(n);}out.put(new JSONObject().put("x",x).put("y",y).put("offsets",values));}
  return new JSONObject().put("a",a).put("b",b).put("corners",out);
 }
 static JSONArray corner(JSONObject p,int x,int y)throws Exception{
  JSONArray corners=p.getJSONArray("corners");for(int i=0;i<corners.length();i++){JSONObject c=corners.getJSONObject(i);if(c.getInt("x")==x&&c.getInt("y")==y)return c.getJSONArray("offsets");}return null;
 }
 static void setVertex(JSONObject layer,String a,String b,int x,int y,int index,double dx,double dy)throws Exception{
  int count=layer.has("mesh")?MeshPack.readIndexed(layer.getJSONObject("mesh")).uv.length:2*(layer.getInt("grid")+1)*(layer.getInt("grid")+1);
  if(a.equals(b)||index<0||index>=count/2||!Double.isFinite(dx)||!Double.isFinite(dy)||Math.abs(dx)>40||Math.abs(dy)>40||Math.abs(x)!=1||Math.abs(y)!=1||x<0&&!signed(a)||y<0&&!signed(b))throw new IOException("Pair edit bounds");
  JSONObject p=layer.optJSONObject("pairKeyform");if(p==null)p=new JSONObject().put("a",a).put("b",b).put("corners",new JSONArray());else p=new JSONObject(p.toString());
  if(!a.equals(p.getString("a"))||!b.equals(p.getString("b")))throw new IOException("Clear existing pair before changing axes");
  JSONArray v=corner(p,x,y);if(v==null){v=new JSONArray();for(int i=0;i<count;i++)v.put(0);p.getJSONArray("corners").put(new JSONObject().put("x",x).put("y",y).put("offsets",v));}
  v.put(index*2,dx);v.put(index*2+1,dy);layer.put("pairKeyform",p);
 }
 static void add(JSONObject p,double a,double b,double[] out)throws Exception{if(p==null||a==0||b==0)return;JSONArray v=corner(p,a<0?-1:1,b<0?-1:1);if(v==null)return;double weight=Math.abs(a*b);for(int i=0;i<out.length;i++)out[i]+=weight*v.getDouble(i);}
 static void refine(JSONObject l,MeshRefinement change)throws Exception{JSONObject p=l.optJSONObject("pairKeyform");if(p==null)return;JSONArray cs=p.getJSONArray("corners");for(int i=0;i<cs.length();i++){JSONObject c=cs.getJSONObject(i);JSONArray v=c.getJSONArray("offsets");double[] old=new double[v.length()];for(int z=0;z<old.length;z++)old[z]=v.getDouble(z);JSONArray next=new JSONArray();for(double n:change.offsets(old))next.put(n);c.put("offsets",next);}}
 static void remove(JSONObject l,int index,int count)throws Exception{JSONObject p=l.optJSONObject("pairKeyform");if(p==null)return;JSONArray cs=p.getJSONArray("corners");for(int i=0;i<cs.length();i++){JSONObject c=cs.getJSONObject(i);JSONArray v=c.getJSONArray("offsets"),next=new JSONArray();if(v.length()!=count*2)throw new IOException("Pair offset count");for(int z=0;z<count;z++)if(z!=index){next.put(v.getDouble(z*2));next.put(v.getDouble(z*2+1));}c.put("offsets",next);}}
}
