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
}
