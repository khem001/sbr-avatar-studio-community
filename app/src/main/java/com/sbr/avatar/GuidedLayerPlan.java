package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** A draft from observed landmarks plus a proposed body seed, not semantic segmentation. */
final class GuidedLayerPlan {
 private static JSONArray point(float[] p,int tag)throws JSONException{return new JSONArray().put(p[0]).put(p[1]).put(tag);}
 private static JSONObject layer(String role,float[] yes,float[]... no)throws JSONException{
  JSONArray points=new JSONArray().put(point(yes,1));for(float[] v:no)points.put(point(v,0));return new JSONObject().put("role",role).put("points",points);
 }
 private static float[] at(float[] xy,int k){return new float[]{xy[k*2],xy[k*2+1]};}
 static LayerPromptPlan create(JSONObject hints,int w,int h,String source,String bg,boolean characterLeftIsRight)throws Exception{return create(hints,w,h,source,bg,characterLeftIsRight,null);}
 static LayerPromptPlan create(JSONObject hints,int w,int h,String source,String bg,boolean characterLeftIsRight,float[][] pose)throws Exception{
  if(!"sbr-face-hints/1".equals(hints.getString("format"))||hints.getInt("width")!=w||hints.getInt("height")!=h||!source.equals(hints.getString("source_sha256")))throw new IOException("Face hints source mismatch");
  JSONArray list=hints.getJSONArray("landmarks");if(list.length()!=FaceHintMath.IDS.length)throw new IOException("Face hints count");float[] xy=new float[list.length()*2];
  for(int i=0;i<list.length();i++){JSONObject row=list.getJSONObject(i);if(row.getInt("id")!=FaceHintMath.IDS[i])throw new IOException("Landmark order");JSONArray v=row.getJSONArray("xy");if(v.length()!=2)throw new IOException("Landmark shape");xy[i*2]=(float)v.getDouble(0);xy[i*2+1]=(float)v.getDouble(1);}
  FaceHintMath.validate(xy,w,h);
  float[] a=FaceHintMath.center(xy,0,1),b=FaceHintMath.center(xy,4,5),mouth=FaceHintMath.center(xy,8,9),nose=at(xy,12),chin=at(xy,14),forehead=at(xy,13);
  if(a[0]>b[0]){float[] t=a;a=b;b=t;}
  float[] body={chin[0]+.45f*(chin[0]-forehead[0]),chin[1]+.45f*(chin[1]-forehead[1])};
  BodyHintMath.Hints observed=BodyHintMath.analyze(pose,nose,chin,w,h);
  if(observed!=null&&observed.torso!=null)body=observed.torso;
  // Reject cropped, strongly tilted and ambiguous faces rather than invent a body.
  if(chin[1]-forehead[1]<12||Math.abs(chin[0]-forehead[0])>(chin[1]-forehead[1])*.6||body[0]<0||body[0]>=w||body[1]<0||body[1]>=h||b[0]-a[0]<8)throw new IOException("Body seed unavailable; use manual/GPT plan");
  JSONArray layers=new JSONArray().put(layer("body",body,nose,mouth)).put(layer("face",nose,a,b,mouth,body))
   .put(layer(characterLeftIsRight?"eye_R":"eye_L",a,b,nose,mouth)).put(layer(characterLeftIsRight?"eye_L":"eye_R",b,a,nose,mouth))
   .put(layer("mouth",mouth,a,b,nose));
  if(observed!=null&&observed.left!=null&&(long)w*h*7<=32_000_000L){
   // Existing arm rigger expects one aligned hanging arm per role. A second
   // positive prompt supports the forearm; body/opposite-arm points exclude leakage.
   float[][] left=observed.left,right=observed.right;
   JSONObject torso=layers.getJSONObject(0);torso.getJSONArray("points").put(point(left[0],0)).put(point(right[0],0)).put(point(left[1],0)).put(point(right[1],0));
   JSONObject al=layer(characterLeftIsRight?"arm_R":"arm_L",left[0],body,nose,right[0],right[1]);
   al.getJSONArray("points").put(point(left[1],1));
   JSONObject ar=layer(characterLeftIsRight?"arm_L":"arm_R",right[0],body,nose,left[0],left[1]);
   ar.getJSONArray("points").put(point(right[1],1));
   layers.put(al).put(ar);
  }
  JSONObject plan=new JSONObject().put("format","sbr-layer-prompts/2").put("width",w).put("height",h).put("useBackground",bg!=null).put("source_sha256",source).put("background_sha256",bg==null?JSONObject.NULL:bg).put("parent_bundle_sha256",JSONObject.NULL).put("layers",layers);
  return LayerPromptPlan.read(new ByteArrayInputStream(plan.toString().getBytes(StandardCharsets.UTF_8)),w,h);
 }
}
