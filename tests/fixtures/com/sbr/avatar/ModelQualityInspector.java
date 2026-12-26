package com.sbr.avatar;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;

/** Read-only whole-model authoring report. Geometry samples are not rendered poses. */
final class ModelQualityInspector {
 static final int MAX_DETAILS=HubDraftCommands.QUALITY_DETAILS_LIMIT;
 static final class Report {
  final JSONArray issues=new JSONArray(); int warnings,blockers,version,layers,vertices,triangles,masked,rigged,poseLayers,fallbackLayers,deformers,physicsGroups,parameters,offsets;
  long pixels,pngBytes,packBytes,samples,folds,compressed;
  void issue(String severity,String code,String id,String detail)throws JSONException{
   if(severity.equals("blocker"))blockers++;else warnings++;
   if(issues.length()<MAX_DETAILS)issues.put(new JSONObject().put("severity",severity).put("code",code).put("layer",id).put("detail",detail));
  }
  String summary()throws Exception{
   StringBuilder b=new StringBuilder(String.format(Locale.US,
    "Mesh V%d · %d/%d layers\nVertex %,d · Triangle %,d\nTexture %,d / 8,000,000 pixels\nPNG %.2f / 3 MiB · Draft %.2f / 4 MiB\nKeyform scalars %,d / %,d\nMask %d · Deformer %d · Physics groups %d\nParameters %d · Authored rig layers %d\nChecked keyform layers %d · Sampled poses %,d\nFolded triangle samples %,d · Compressed samples %,d\nFallback sampling layers %d\nBlockers %d · Warnings %d",
    version,layers,MeshLimits.layers(version),vertices,triangles,pixels,pngBytes/1048576.0,packBytes/1048576.0,offsets,MeshLimits.offsets(version),masked,deformers,physicsGroups,parameters,rigged,poseLayers,samples,folds,compressed,fallbackLayers,blockers,warnings));
   if(version>=3)b.append(String.format(Locale.US,"\nVertex budget %,d / 8192",vertices));
   if(blockers+warnings>issues.length())b.append("\nSome details omitted (bounded report).");
   b.append("\n\nตรวจโครงสร้างและตัวอย่าง Keyform เท่านั้น ไม่รวมภาพจริง, Warp, การขยับอัตโนมัติหรือ Physics ขณะทำงาน");
   return b.toString();
  }
 }
 private static void check(BooleanSupplier permitted)throws InterruptedIOException{
  if(!permitted.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Inspection cancelled");
 }
 private static boolean head(JSONObject l){String k=l.optString("kind");return !k.equals("body")&&!k.equals("neck");}
 private static boolean overlap(JSONObject a,JSONObject b)throws Exception{
  return a.getDouble("x")<b.getDouble("x")+b.getDouble("w")&&b.getDouble("x")<a.getDouble("x")+a.getDouble("w")&&a.getDouble("y")<b.getDouble("y")+b.getDouble("h")&&b.getDouble("y")<a.getDouble("y")+a.getDouble("h");
 }
 private static void near(Report r,String name,long used,long limit)throws JSONException{
  if(used*10>=limit*9)r.issue("warning","RESOURCE_NEAR_LIMIT","",name+" "+used+" / "+limit);
 }
 // Tracking inputs for layers with >4 axes. Authored individual keys are checked separately.
 private static JSONArray fallbackPoses(JSONObject layer)throws Exception{
  JSONArray poses=new JSONArray().put(new JSONObject());
  for(int yaw:new int[]{-1,1})for(int pitch:new int[]{-1,1})for(int blink:new int[]{0,1})
   poses.put(new JSONObject().put("yaw",yaw).put("pitch",pitch).put("roll",yaw).put("blinkL",blink).put("blinkR",blink).put("jaw",1-blink));
  JSONObject pair=layer.optJSONObject("pairKeyform");
  if(pair!=null){JSONArray corners=pair.getJSONArray("corners");for(int j=0;j<corners.length();j++){
   JSONObject c=corners.getJSONObject(j);poses.put(new JSONObject().put(pair.getString("a"),c.getInt("x")).put(pair.getString("b"),c.getInt("y")));
  }}
  return poses;
 }
 static Report inspect(String raw,BooleanSupplier permitted)throws Exception{
  check(permitted);String clean=MeshPack.validateDraft(raw);JSONObject model=new JSONObject(clean);
  Report r=new Report();r.version=model.getInt("version");r.packBytes=clean.getBytes(StandardCharsets.UTF_8).length;
  JSONArray list=model.getJSONArray("layers"),nodes=model.optJSONArray("deformers"),custom=model.optJSONArray("parameters");
  r.layers=list.length();r.deformers=nodes==null?0:nodes.length();r.parameters=13+(custom==null?0:custom.length());
  Map<String,JSONObject> byId=new LinkedHashMap<>();Map<String,String> parents=new LinkedHashMap<>();
  Set<String> kinds=new HashSet<>(),visibleKinds=new HashSet<>(),groups=new HashSet<>(),usedNodes=new HashSet<>();
  if(nodes!=null)for(int i=0;i<nodes.length();i++){JSONObject n=nodes.getJSONObject(i);parents.put(n.getString("id"),n.getString("parent"));}
  for(int i=0;i<list.length();i++){JSONObject l=list.getJSONObject(i);byId.put(l.getString("id"),l);}
  for(int i=0;i<list.length();i++){
   check(permitted);JSONObject l=list.getJSONObject(i);String id=l.getString("id"),kind=l.getString("kind");kinds.add(kind);
   if(l.optDouble("opacity",1)>0)visibleKinds.add(kind);else r.issue("warning","ZERO_OPACITY",id,"Opacity is zero");
   IndexedMesh mesh=MeshPrecision.mesh(l);r.vertices+=mesh.uv.length/2;r.triangles+=mesh.triangles.length/3;
   byte[] png=Base64.getDecoder().decode(l.getString("png").substring(PngLayer.PREFIX.length()));
   r.pixels+=PngLayer.inspect(png);r.pngBytes+=png.length;
   String node=l.optString("deformer","");
   for(int depth=0;depth<DeformerGraph.DEPTH&&!node.isEmpty();depth++){usedNodes.add(node);node=parents.getOrDefault(node,"");}
   JSONObject ph=l.optJSONObject("physics");if(ph!=null&&ph.has("group"))groups.add(ph.getString("group"));
   if(l.has("mask")){
    r.masked++;JSONObject mask=byId.get(l.getString("mask"));
    if(head(l)!=head(mask))r.issue("warning","MASK_MOTION_GROUP",id,"Mask and layer use different built-in motion groups: "+mask.getString("id"));
    if(!overlap(l,mask)&&!l.optBoolean("reverseMask",false))r.issue("warning","MASK_NO_NEUTRAL_OVERLAP",id,"No neutral bounds overlap with mask "+mask.getString("id"));
    if(!l.optString("deformer","").equals(mask.optString("deformer","")))r.issue("warning","MASK_DEFORMER_MISMATCH",id,"Different deformer assignment from mask");
   }
   if(kind.startsWith("iris")){
    if(!l.has("mask"))r.issue("warning","IRIS_WITHOUT_MASK",id,"Iris has no eye mask");
    else if(!byId.get(l.getString("mask")).getString("kind").equals("eye"+kind.substring(4)))r.issue("warning","IRIS_MASK_KIND",id,"Mask is not the matching eye kind");
   }
   JSONArray channels=l.optJSONArray("keyforms");JSONObject pair=l.optJSONObject("pairKeyform");Set<String> axes=new LinkedHashSet<>();
   if(channels!=null)for(int j=0;j<channels.length();j++){
    JSONObject c=channels.getJSONObject(j);String axis=c.getString("param");axes.add(axis);JSONArray keys=c.getJSONArray("keys");
    for(int k=0;k<keys.length();k++){
     JSONObject key=keys.getJSONObject(k);r.offsets+=key.getJSONArray("offsets").length();
     if(!PairKeyform.signed(axis)&&key.getDouble("at")<0)r.issue("warning","UNREACHABLE_KEY",id,axis+" @ "+key.getDouble("at")+" is outside normal tracking range");
    }
   }
   if(pair!=null){axes.add(pair.getString("a"));axes.add(pair.getString("b"));JSONArray corners=pair.getJSONArray("corners");for(int j=0;j<corners.length();j++)r.offsets+=corners.getJSONObject(j).getJSONArray("offsets").length();}
   if(!axes.isEmpty()||l.has("deformer")||ph!=null)r.rigged++;
   if(axes.isEmpty())continue;
   r.poseLayers++;JSONObject individual=MeshPrecision.inspect(l);
   if(individual.getInt("folded_triangle_samples")>0)r.issue("warning","AUTHORED_KEY_FOLD",id,"Single-key folded triangle samples: "+individual.getInt("folded_triangle_samples")+" · "+individual.getJSONArray("warnings").toString());
   boolean fallback=axes.size()>4;if(fallback){r.fallbackLayers++;r.issue("warning","POSE_SAMPLE_LIMIT",id,"More than 4 axes: using bounded tracking and pair samples, not full Cartesian grid");}
   JSONObject pose=MeshPoseInspector.inspect(l,custom,fallback?fallbackPoses(l):null,permitted);
   int folds=pose.getInt("folded_triangle_samples"),compressed=pose.getInt("compressed_triangle_samples");
   r.samples+=pose.getInt("samples");r.folds+=folds;r.compressed+=compressed;
   if(folds+compressed>0){JSONObject worst=pose.getJSONObject("worst");r.issue("warning","COMBINED_POSE_GEOMETRY",id,"Folded "+folds+" · compressed "+compressed+" · worst pose "+worst.getJSONObject("pose")+" · folded triangle IDs "+worst.getJSONArray("folded_triangle_ids"));}
  }
  r.physicsGroups=groups.size();
  for(String required:AlignedRigSource.ORDER)if(AlignedRigSource.REQUIRED.contains(required)){
   if(!kinds.contains(required))r.issue("blocker","MISSING_KIND","","Missing "+required);
   else if(!visibleKinds.contains(required))r.issue("warning","INVISIBLE_REQUIRED_KIND","","All "+required+" layers have zero opacity");
  }
  for(String id:parents.keySet())if(!usedNodes.contains(id))r.issue("warning","UNUSED_DEFORMER","","Unused deformer "+id);
  near(r,"Layers",r.layers,MeshLimits.layers(r.version));if(r.version>=3)near(r,"Vertices",r.vertices,MeshLimits.V3_VERTICES);
  near(r,"Texture pixels",r.pixels,PngLayer.MAX_PIXELS);near(r,"PNG bytes",r.pngBytes,PngLayer.MAX_TOTAL_BYTES);near(r,"Draft bytes",r.packBytes,MeshPack.MAX);near(r,"Keyform scalars",r.offsets,MeshLimits.offsets(r.version));near(r,"Deformers",r.deformers,DeformerGraph.MAX);near(r,"Shared physics groups",r.physicsGroups,PhysicsGroups.MAX);
  check(permitted);return r;
 }
}
