package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Offline authoring analysis of the additive keyform term in mesh.js, not a second renderer. */
final class MeshPoseInspector {
 static final int MAX_POSES=81, MAX_DETAILS=12;
 private static final class Channel {
  final String name;final double[] at;final double[][] offsets;
  Channel(JSONObject c,int count)throws Exception{
   name=c.getString("param");JSONArray keys=c.getJSONArray("keys");if(keys.length()<1||keys.length()>5)throw new IOException("Key count");
   at=new double[keys.length()];offsets=new double[keys.length()][count];
   for(int i=0;i<at.length;i++){JSONObject key=keys.getJSONObject(i);at[i]=key.getDouble("at");if(!Double.isFinite(at[i])||i>0&&at[i]<=at[i-1])throw new IOException("Key order");JSONArray v=key.getJSONArray("offsets");if(v.length()!=count)throw new IOException("Offset count");for(int k=0;k<count;k++){double n=v.getDouble(k);if(!Double.isFinite(n)||Math.abs(n)>40)throw new IOException("Offset range");offsets[i][k]=n;}}
  }
  void add(double value,double[] result){
   int hi=0;while(hi<at.length-1&&value>at[hi])hi++;
   int lo=hi==0||value>=at[hi]?hi:hi-1;
   double t=lo==hi?0:(value-at[lo])/(at[hi]-at[lo]);
   for(int k=0;k<result.length;k++)result[k]+=offsets[lo][k]+(offsets[hi][k]-offsets[lo][k])*t;
  }
 }
 private static Channel[] channels(JSONObject layer,int count)throws Exception{
  JSONArray a=layer.optJSONArray("keyforms");if(a==null)return new Channel[0];if(a.length()>4)throw new IOException("Channel budget");Channel[] out=new Channel[a.length()];for(int i=0;i<out.length;i++)out[i]=new Channel(a.getJSONObject(i),count);return out;
 }
 private static double cross(float[] base,double[] off,int a,int b,int c){double ax=base[a]+off[a],ay=base[a+1]+off[a+1],bx=base[b]+off[b],by=base[b+1]+off[b+1],cx=base[c]+off[c],cy=base[c+1]+off[c+1];return (bx-ax)*(cy-ay)-(by-ay)*(cx-ax);}
 static void validatePoses(JSONArray poses)throws Exception{
  if(poses.length()<1||poses.length()>32)throw new IOException("Pose count");for(int i=0;i<poses.length();i++)HubPreviewContract.validate(poses.getJSONObject(i));
 }
 private static Map<String,Double> effective(JSONObject pose,JSONArray custom)throws Exception{
  HubPreviewContract.validate(pose);Map<String,Double> result=new HashMap<>();
  for(String p:HubPreviewContract.BUILTIN)result.put(p,pose.optDouble(p,0));
  if(custom!=null)for(int i=0;i<custom.length();i++){JSONObject d=custom.getJSONObject(i);String id=d.getString("id"),source=d.getString("source");double value=pose.has(id)?pose.getDouble(id):result.getOrDefault(source,0.0)*d.getDouble("gain");result.put(id,Math.max(-1,Math.min(1,value)));}
  Iterator<String> keys=pose.keys();while(keys.hasNext())if(!result.containsKey(keys.next()))throw new IOException("Unknown pose parameter");return result;
 }
 static JSONObject inspect(JSONObject layer,JSONArray custom,JSONArray poses,BooleanSupplier permitted)throws Exception{
  IndexedMesh mesh=MeshPrecision.mesh(layer);float[] base=MeshPrecision.neutral(layer);Channel[] channels=channels(layer,base.length);
  JSONObject pair=layer.optJSONObject("pairKeyform");LinkedHashSet<String> axes=new LinkedHashSet<>();for(Channel c:channels)axes.add(c.name);if(pair!=null){axes.add(pair.getString("a"));axes.add(pair.getString("b"));}
  boolean automatic=poses==null;int samples=1;
  if(automatic){if(axes.size()>4)throw new IOException("More than four effective axes; supply explicit poses");for(String axis:axes)samples*=3;}else{validatePoses(poses);samples=poses.length();}
  if(samples>MAX_POSES)throw new IOException("Sample budget");
  int faces=mesh.triangles.length/3;double[] zero=new double[base.length],neutral=new double[faces];
  for(int i=0;i<faces;i++){int a=mesh.triangles[3*i]*2,b=mesh.triangles[3*i+1]*2,c=mesh.triangles[3*i+2]*2;neutral[i]=cross(base,zero,a,b,c);}
  int failed=0,folded=0,compressed=0;double minRatio=Double.POSITIVE_INFINITY;
  JSONArray details=new JSONArray();JSONObject worst=null;double worstRatio=Double.POSITIVE_INFINITY;
  for(int i=0;i<samples;i++){
   if(!permitted.getAsBoolean())throw new IOException("Inspection cancelled");
   JSONObject pose=automatic?new JSONObject():poses.getJSONObject(i);Map<String,Double> values;
   if(automatic){values=new HashMap<>();int code=i;for(String axis:axes){int digit=code%3;code/=3;int idx=Arrays.asList(HubPreviewContract.BUILTIN).indexOf(axis);double value=idx<0||HubPreviewContract.signed(idx)?digit-1:digit*.5;values.put(axis,value);pose.put(axis,value);}}
   else values=effective(pose,custom);
   double[] off=new double[base.length];for(Channel c:channels)c.add(values.getOrDefault(c.name,0.0),off);if(pair!=null)PairKeyform.add(pair,values.getOrDefault(pair.getString("a"),0.0),values.getOrDefault(pair.getString("b"),0.0),off);
   int bad=0,thin=0;double localMin=Double.POSITIVE_INFINITY;JSONArray ids=new JSONArray();
   for(int k=0;k<faces;k++){int a=mesh.triangles[3*k]*2,b=mesh.triangles[3*k+1]*2,c=mesh.triangles[3*k+2]*2;double ratio=cross(base,off,a,b,c)/neutral[k];localMin=Math.min(localMin,ratio);if(ratio<=0){bad++;if(ids.length()<16)ids.put(k);}else if(ratio<.1)thin++;}
   folded+=bad;compressed+=thin;minRatio=Math.min(minRatio,localMin);
   JSONObject report=new JSONObject().put("sample",i).put("pose",pose).put("folded_triangles",bad).put("compressed_triangles",thin).put("min_signed_area_ratio",localMin).put("folded_triangle_ids",ids);
   if(bad+thin>0){failed++;if(details.length()<MAX_DETAILS)details.put(report);}
   if(localMin<worstRatio){worstRatio=localMin;worst=report;}
  }
  return new JSONObject().put("mode",automatic?"effective_channel_grid":"tracking_pose_inputs").put("samples",samples).put("faces",faces).put("samples_with_warnings",failed).put("folded_triangle_samples",folded).put("compressed_triangle_samples",compressed).put("min_signed_area_ratio",minRatio).put("warnings",details).put("warnings_truncated",failed>details.length()).put("worst",worst).put("scope","authored additive and two-axis keyforms only; excludes procedural deformation, deformer graph, masks and physics; sampled not exhaustive");
 }
}
