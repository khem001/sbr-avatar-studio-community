package com.sbr.avatar;

import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Deterministic starter rig for a complete, unrigged draft. Existing procedural motion stays active. */
final class SmartRigPlanner {
 static final String HEAD="auto_head_roll", HAIR_FRONT="auto_hair_front", HAIR_BACK="auto_hair_back";
 static final class Plan {
  final JSONObject model; final double pivotX,pivotY,tx,ty;
  final int headParts,hairParts,physicsGroups,accessories;
  Plan(JSONObject m,double x,double y,double tx,double ty,int head,int hair,int groups,int accessories){
   model=m;pivotX=x;pivotY=y;this.tx=tx;this.ty=ty;headParts=head;hairParts=hair;physicsGroups=groups;this.accessories=accessories;
  }
 }
 private static void check(BooleanSupplier stop)throws IOException{
  if(stop.getAsBoolean()||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("Cancelled");
 }
 private static boolean head(JSONObject l){String k=l.optString("kind");return !k.equals("body")&&!k.equals("neck");}
 private static double clamp(double v,double max){return Math.max(-max,Math.min(max,v));}
 static Plan plan(String raw,Set<String> locked,BooleanSupplier stop)throws Exception{
  check(stop);JSONObject source=new JSONObject(MeshPack.validate(raw));
  if(source.getInt("version")<10)throw new IOException("Upgrade a copy to Mesh V14 first");
  JSONArray nodes=source.getJSONArray("deformers"),layers=source.getJSONArray("layers");
  if(nodes.length()!=0||source.getJSONArray("parameters").length()!=0)throw new IOException("Existing deformer or custom parameters: use manual rig tools");
  double left=260,top=330,right=0,bottom=0;
  double neckX=0,neckY=0;int necks=0,faces=0,headCount=0,hairCount=0,accessories=0;
  Map<String,JSONObject> byId=new HashMap<>();
  for(int i=0;i<layers.length();i++){
   check(stop);JSONObject l=layers.getJSONObject(i);String id=l.getString("id"),kind=l.getString("kind");byId.put(id,l);
   if(locked.contains(id)||l.has("keyforms")||l.has("pairKeyform")||l.has("deformer")||l.has("physics"))throw new IOException("Existing rig or locked layer: "+id);
   double x=l.getDouble("x"),y=l.getDouble("y"),w=l.getDouble("w"),h=l.getDouble("h");
   if(kind.equals("face")){left=Math.min(left,x);top=Math.min(top,y);right=Math.max(right,x+w);bottom=Math.max(bottom,y+h);faces++;}
   if(kind.equals("neck")){neckX+=x+w*.5;neckY+=y;necks++;}
   if(head(l))headCount++;
   if(kind.equals("accessory"))accessories++;
  }
  if(faces==0)throw new IOException("Missing face");
  // Keep mask source and target in the same motion group; otherwise do not guess.
  for(int i=0;i<layers.length();i++){
   JSONObject l=layers.getJSONObject(i);if(l.has("mask")){
    JSONObject mask=byId.get(l.getString("mask"));
    if(mask==null||head(mask)!=head(l))throw new IOException("Mask crosses head/body motion groups: "+l.getString("id"));
   }
  }
  double px=(left+right)*.5,py=bottom;
  // Only use a neck anchor when it plausibly touches the face bounding box.
  if(necks==1&&neckX>=left&&neckX<=right&&Math.abs(neckY-bottom)<=Math.max(8,(bottom-top)*.35)){px=neckX;py=neckY;}
  // Built-in head rotation uses (130,155) and +/-25 degrees. Add a small
  // first-order translation correction, not a second rotation. Neutral is identity.
  double factor=Math.sin(Math.toRadians(25))*.35;
  double tx=clamp((py-155)*factor,12),ty=clamp((130-px)*factor,12);
  nodes.put(new JSONObject().put("id",HEAD).put("parent","").put("param","roll").put("x",px).put("y",py).put("tx",tx).put("ty",ty).put("angle",0).put("sx",0).put("sy",0));
  Set<String> groups=new HashSet<>();
  for(int i=0;i<layers.length();i++){
   check(stop);JSONObject l=layers.getJSONObject(i);String kind=l.getString("kind");
   if(head(l))l.put("deformer",HEAD);
   if(kind.equals("hairFront")||kind.equals("hairBack")){
    String group=kind.equals("hairFront")?HAIR_FRONT:HAIR_BACK;
    // Keep the renderer's default spring coefficients; only scale displacement
    // conservatively with the part's height relative to the face.
    double weight=Math.max(.65,Math.min(1,l.getDouble("h")/Math.max(1,bottom-top)));
    l.put("physics",new JSONObject().put("group",group).put("weight",weight).put("stiffness",85).put("damping",9));groups.add(group);hairCount++;
   }
  }
  check(stop);JSONObject clean=new JSONObject(MeshPack.validate(source.toString()));
  return new Plan(clean,px,py,tx,ty,headCount,hairCount,groups.size(),accessories);
 }

 // Local, explicit V15 starter. The legacy remote Smart Rig contract stays unchanged.
 // All transforms are authored in model coordinates; no fixed renderer pivot is used.
 private static JSONObject node(String id,String parent,String param,double x,double y,double tx,double ty,double angle)throws Exception{
  return new JSONObject().put("id",id).put("parent",parent).put("param",param).put("x",x).put("y",y).put("tx",tx).put("ty",ty).put("angle",angle).put("sx",0).put("sy",0);
 }
 private static JSONObject definition(String id,String source,double gain)throws Exception{return new JSONObject().put("id",id).put("source",source).put("gain",gain);}
 private static JSONObject unique(JSONArray list,String kind)throws Exception{
  JSONObject result=null;for(int i=0;i<list.length();i++){JSONObject l=list.getJSONObject(i);if(kind.equals(l.getString("kind"))){if(result!=null)throw new IOException("Lite Rig needs one "+kind+" layer");result=l;}}return result;
 }
 private static float[] uv(JSONObject l)throws Exception{return (l.has("mesh")?MeshPack.readIndexed(l.getJSONObject("mesh")):IndexedMesh.regular(l.getInt("grid"))).uv;}
 private interface Delta {double value(double u,double v,int axis);}
 private static JSONArray offsets(JSONObject l,Delta delta)throws Exception{
  float[] uv=uv(l);JSONArray out=new JSONArray();for(int i=0;i<uv.length;i+=2){out.put(clamp(delta.value(uv[i],uv[i+1],0),40));out.put(clamp(delta.value(uv[i],uv[i+1],1),40));}return out;
 }
 private static void channel(JSONObject l,String param,boolean signed,Delta d)throws Exception{
  JSONArray keys=new JSONArray();if(signed)keys.put(new JSONObject().put("at",-1).put("offsets",offsets(l,(u,v,a)->-d.value(u,v,a))));
  keys.put(new JSONObject().put("at",0).put("offsets",offsets(l,(u,v,a)->0)));
  keys.put(new JSONObject().put("at",1).put("offsets",offsets(l,d)));
  JSONArray channels=l.optJSONArray("keyforms");if(channels==null){channels=new JSONArray();l.put("keyforms",channels);}channels.put(new JSONObject().put("param",param).put("keys",keys));
 }
 static Plan planAuthored(String raw,Set<String> locked,BooleanSupplier stop)throws Exception{
  // Reuse the existing eligibility / mask / lock / anchor validation, without saving its output.
  Plan anchor=plan(raw,locked,stop);
  JSONObject source=new JSONObject(MeshPack.validate(raw));JSONArray layers=source.getJSONArray("layers");
  JSONObject face=unique(layers,"face"),left=unique(layers,"eyeL"),right=unique(layers,"eyeR"),mouth=unique(layers,"mouth"),body=unique(layers,"body");
  if(face==null||left==null||right==null||mouth==null||body==null)throw new IOException("Lite Rig requires body, face, both eyes and mouth");
  unique(layers,"irisL");unique(layers,"irisR");unique(layers,"browL");unique(layers,"browR");
  double px=anchor.pivotX,py=anchor.pivotY,fw=face.getDouble("w"),fh=face.getDouble("h");
  double bx=body.getDouble("x")+body.getDouble("w")*.5,by=body.getDouble("y")+body.getDouble("h")*.55;
  double tx=Math.min(6,fw*.085),ty=Math.min(5,fh*.075);
  JSONArray params=new JSONArray().put(definition("bodyRoll","roll",.18)).put(definition("headRoll","roll",.82))
   .put(definition("bodyYaw","yaw",.28)).put(definition("bodyPitch","pitch",.22));
  JSONArray graph=new JSONArray().put(node("lite_body","","bodyRoll",bx,by,0,0,22))
   .put(node("lite_head","lite_body","headRoll",px,py,0,0,22))
   .put(node("lite_yaw","lite_head","yaw",px,py,tx,0,0))
   .put(node("lite_pitch","lite_yaw","pitch",px,py,0,-ty,0));
  for(int i=0;i<layers.length();i++){
   check(stop);JSONObject l=layers.getJSONObject(i);String k=l.getString("kind");
   l.put("authoredMotion",true).put("deformer",head(l)?"lite_pitch":"lite_body");
   double w=l.getDouble("w"),h=l.getDouble("h"),y=l.getDouble("y");
   if(k.equals("body")||k.equals("neck")){
    channel(l,"bodyYaw",true,(u,v,a)->a==0?Math.min(5,fw*.1)*(k.equals("neck")?1:1-v):0);
    channel(l,"bodyPitch",true,(u,v,a)->a==1?-Math.min(4,fh*.08)*(k.equals("neck")?1:1-v):0);
   }else if(k.equals("face")){
    channel(l,"yaw",true,(u,v,a)->a==0?fw*.055*Math.sin(Math.PI*u)*Math.sin(Math.PI*v):0);
    channel(l,"pitch",true,(u,v,a)->a==1?-fh*.035*Math.sin(Math.PI*v):0);
    JSONArray corners=new JSONArray();for(int sx:new int[]{-1,1})for(int sy:new int[]{-1,1}){
     corners.put(new JSONObject().put("x",sx).put("y",sy).put("offsets",offsets(l,(u,v,a)->a==0?sx*sy*fw*.012*Math.sin(Math.PI*u)*Math.sin(Math.PI*v):0)));
    }l.put("pairKeyform",new JSONObject().put("a","yaw").put("b","pitch").put("corners",corners));
   }else if(k.equals("eyeL")||k.equals("eyeR")||k.equals("irisL")||k.equals("irisR")){
    boolean isLeft=k.endsWith("L");JSONObject eye=isLeft?left:right;double cy=eye.getDouble("y")+eye.getDouble("h")*.5;
    channel(l,isLeft?"blinkL":"blinkR",false,(u,v,a)->a==1?-.90*(y+v*h-cy):0);
    if(k.startsWith("iris")){
     if(!eye.getString("id").equals(l.optString("mask")))throw new IOException("Mask iris to matching eye before Lite Rig");
     channel(l,"gazeX",true,(u,v,a)->a==0?eye.optDouble("w")*.10:0);
     channel(l,"gazeY",true,(u,v,a)->a==1?eye.optDouble("h")*.08:0);
    }
   }else if(k.equals("mouth")){
    // This stretches existing mouth artwork; a painted open cavity is still required for convincing lip sync.
    channel(l,"jaw",false,(u,v,a)->a==1?(v-.5)*Math.min(h*1.25,fh*.12):0);
    channel(l,"smile",false,(u,v,a)->a==0?(u-.5)*w*.20:-h*.12*Math.abs(2*u-1));
   }else if(k.equals("browL")||k.equals("browR")){
    channel(l,k,true,(u,v,a)->a==1?-Math.min(3,fh*.045):0);
   }
  }
  source.put("version",15).put("parameters",params).put("deformers",graph);
  check(stop);JSONObject clean=new JSONObject(MeshPack.validate(source.toString()));
  return new Plan(clean,px,py,tx,ty,anchor.headParts,anchor.hairParts,0,anchor.accessories);
 }
}
