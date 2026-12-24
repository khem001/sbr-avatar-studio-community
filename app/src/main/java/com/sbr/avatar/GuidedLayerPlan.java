package com.sbr.avatar;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;
/** A draft from observed landmarks plus a proposed body seed, not semantic segmentation. */
final class GuidedLayerPlan {
 static String rigHints(String hintJson,LayerPromptPlan plan,String image,String bg,String bundle)throws Exception{
  if(hintJson==null||plan==null||bundle==null||!bundle.matches("[a-f0-9]{64}")||plan.parentHash!=null)return null;
  JSONObject h=new JSONObject(hintJson);
  if(!image.equals(h.optString("source_sha256"))||!plan.boundJson(image,bg,null).equals(h.optString("guided_plan_json"))||!h.optBoolean("character_left_is_right",false))return null;
  JSONArray rows=h.optJSONArray("body_landmarks");if(rows==null||rows.length()>8)return null;
  Map<Integer,float[]> points=new HashMap<>();for(int i=0;i<rows.length();i++){JSONObject r=rows.getJSONObject(i);int id=r.getInt("id");JSONArray xy=r.getJSONArray("xy");if(xy.length()!=2)return null;float[] q={(float)xy.getDouble(0),(float)xy.getDouble(1)};if(!BodyHintMath.valid(q,plan.width,plan.height)||points.put(id,q)!=null)return null;}
  float[] s=points.get(11),t=points.get(12);if(s==null||t==null)return null;
  int left=s[0]>t[0]?11:12,right=left==11?12:11;
  JSONObject arms=new JSONObject();
  for(LayerPromptPlan.Layer l:plan.layers){if(!l.role.equals("arm_L")&&!l.role.equals("arm_R"))continue;
   int id=l.role.equals("arm_L")?left:right;float[] shoulder=points.get(id),elbow=points.get(id+2),wrist=points.get(id+4);
   if(shoulder==null||elbow==null||wrist==null)continue;
   arms.put(l.role,new JSONObject().put("shoulder",new JSONArray().put(shoulder[0]).put(shoulder[1])).put("elbow",new JSONArray().put(elbow[0]).put(elbow[1])).put("wrist",new JSONArray().put(wrist[0]).put(wrist[1])));
  }
  // Hip evidence is independent of whether both hanging arms were admitted.
  // Use paired observations only; never estimate a missing landmark.
  JSONObject hips=null;float[] h1=points.get(23),h2=points.get(24);
  if(h1!=null&&h2!=null){
   float[] first=h1[0]<h2[0]?h1:h2,second=first==h1?h2:h1;
   float span=Math.abs(s[0]-t[0]);
   if(span>=16&&Math.abs(s[1]-t[1])<=span*.35&&second[0]-first[0]>=span*.25&&second[0]-first[0]<=span*1.5&&Math.abs(first[1]-second[1])<=span*.25&&Math.min(first[1],second[1])>Math.max(s[1],t[1])+span*.4&&Math.abs((first[0]+second[0]-s[0]-t[0])*.5f)<=span*.5f)
    hips=new JSONObject().put("left_image",new JSONArray().put(first[0]).put(first[1])).put("right_image",new JSONArray().put(second[0]).put(second[1]));
  }
  if(arms.length()==0&&hips==null)return null;
  JSONObject result=new JSONObject().put("format","sbr-arm-hints/1").put("bundle_sha256",bundle).put("width",plan.width).put("height",plan.height).put("arms",arms);
  if(hips!=null)result.put("hips",hips);
  return result.toString();
 }
 private static JSONArray point(float[] p,int tag)throws JSONException{return new JSONArray().put(p[0]).put(p[1]).put(tag);}
 private static JSONObject layer(String role,float[] yes,float[]... no)throws JSONException{
  JSONArray points=new JSONArray().put(point(yes,1));for(float[] v:no)points.put(point(v,0));return new JSONObject().put("role",role).put("points",points);
 }
 private static float[] at(float[] xy,int k){return new float[]{xy[k*2],xy[k*2+1]};}
 static LayerPromptPlan create(JSONObject hints,int w,int h,String source,String bg,boolean characterLeftIsRight)throws Exception{return create(hints,w,h,source,bg,characterLeftIsRight,null);}
 static LayerPromptPlan create(JSONObject hints,int w,int h,String source,String bg,boolean characterLeftIsRight,float[][] pose)throws Exception{
  return create(hints,w,h,source,bg,characterLeftIsRight,pose,false);
 }
 static LayerPromptPlan create(JSONObject hints,int w,int h,String source,String bg,boolean characterLeftIsRight,float[][] pose,boolean original)throws Exception{
  double scale=FaceHintMath.minimumScale(w,h,original);
  if(!"sbr-face-hints/1".equals(hints.getString("format"))||hints.getInt("width")!=w||hints.getInt("height")!=h||!source.equals(hints.getString("source_sha256")))throw new IOException("Face hints source mismatch");
  JSONArray list=hints.getJSONArray("landmarks");if(list.length()!=FaceHintMath.IDS.length)throw new IOException("Face hints count");float[] xy=new float[list.length()*2];
  for(int i=0;i<list.length();i++){JSONObject row=list.getJSONObject(i);if(row.getInt("id")!=FaceHintMath.IDS[i])throw new IOException("Landmark order");JSONArray v=row.getJSONArray("xy");if(v.length()!=2)throw new IOException("Landmark shape");xy[i*2]=(float)v.getDouble(0);xy[i*2+1]=(float)v.getDouble(1);}
  FaceHintMath.validate(xy,w,h,original);
  float[] a=FaceHintMath.center(xy,0,1),b=FaceHintMath.center(xy,4,5),mouth=FaceHintMath.center(xy,8,9),nose=at(xy,12),chin=at(xy,14),forehead=at(xy,13);
  if(a[0]>b[0]){float[] t=a;a=b;b=t;}
  float[] body={chin[0]+.45f*(chin[0]-forehead[0]),chin[1]+.45f*(chin[1]-forehead[1])};
  BodyHintMath.Hints observed=BodyHintMath.analyze(pose,nose,chin,w,h,original);
  if(observed!=null&&observed.torso!=null)body=observed.torso;
  // Reject cropped, strongly tilted and ambiguous faces rather than invent a body.
  if(chin[1]-forehead[1]<12*scale||Math.abs(chin[0]-forehead[0])>(chin[1]-forehead[1])*.6||body[0]<0||body[0]>=w||body[1]<0||body[1]>=h||b[0]-a[0]<8*scale)throw new IOException("Body seed unavailable; use manual/GPT plan");
  JSONArray layers=new JSONArray().put(layer("body",body,nose,mouth)).put(layer("face",nose,a,b,mouth,body))
   .put(layer(characterLeftIsRight?"eye_R":"eye_L",a,b,nose,mouth)).put(layer(characterLeftIsRight?"eye_L":"eye_R",b,a,nose,mouth))
   .put(layer("mouth",mouth,a,b,nose));
  if(observed!=null){
   float[][][] arms={observed.left,observed.right};
   int count=(arms[0]==null?0:1)+(arms[1]==null?0:1);
   if((long)w*h*(5+count)<=(original?LayerPromptPlan.ORIGINAL_WORK_PIXELS:LayerPromptPlan.STANDARD_PIXELS)){
    for(int i=0;i<2;i++){
     float[][] own=arms[i],other=arms[1-i];if(own==null)continue;
     layers.getJSONObject(0).getJSONArray("points").put(point(own[0],0)).put(point(own[1],0));
     boolean screenRight=i==1;
     JSONObject arm=layer(screenRight==characterLeftIsRight?"arm_L":"arm_R",own[0],body,nose);
     JSONArray points=arm.getJSONArray("points");
     if(other!=null)points.put(point(other[0],0)).put(point(other[1],0));
     points.put(point(own[1],1));layers.put(arm);
    }
   }
  }
  JSONObject plan=new JSONObject().put("format","sbr-layer-prompts/2").put("width",w).put("height",h).put("useBackground",bg!=null).put("source_sha256",source).put("background_sha256",bg==null?JSONObject.NULL:bg).put("parent_bundle_sha256",JSONObject.NULL).put("layers",layers);
  return LayerPromptPlan.read(new ByteArrayInputStream(plan.toString().getBytes(StandardCharsets.UTF_8)),w,h,original);
 }
}
