package com.sbr.avatar;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.json.*;
/** Bounded, structured report for the existing local Creator scope. */
final class HubCreatorAssist {
 static boolean adaptiveAllowed(JSONObject layer,Iterable<JSONObject> layers){
  if(layer==null||layer.has("mesh")||layer.has("deformer")||layer.has("mask")||layer.has("physics")||layer.has("pairKeyform"))return false;
  JSONArray keys=layer.optJSONArray("keyforms");if(keys!=null&&keys.length()>0)return false;
  for(JSONObject a:layers)if(layer.optString("id").equals(a.optString("mask")))return false;
  return Arrays.asList("body","neck","accessory").contains(layer.optString("kind"));
 }
 static List<JSONObject> layers(JSONObject model)throws Exception{
  List<JSONObject> out=new ArrayList<>();JSONArray a=model.getJSONArray("layers");for(int i=0;i<a.length();i++)out.add(a.getJSONObject(i));return out;
 }
 static boolean locked(JSONObject meta,String id)throws Exception{
  JSONObject org=meta.optJSONObject("organization");JSONArray item=org==null?null:org.optJSONArray(id);return item!=null&&item.getBoolean(3);
 }
 static void warp(JSONObject model,JSONObject meta,JSONObject op)throws Exception{
  HubLocalCommands.keys(op,"type","id","size","index","dx","dy");String id=HubLocalCommands.string(op,"id",40);
  JSONArray graph=model.optJSONArray("deformers");if(graph==null)throw new IOException("Missing deformer");
  Map<String,JSONObject> byId=new HashMap<>();for(int i=0;i<graph.length();i++){JSONObject n=graph.getJSONObject(i);byId.put(n.getString("id"),n);}
  JSONObject node=byId.get(id);if(node==null)throw new IOException("Missing deformer");
  for(JSONObject l:layers(model))if(locked(meta,l.getString("id"))){
   String p=l.optString("deformer");for(int i=0;i<DeformerGraph.DEPTH&&!p.isEmpty();i++){if(p.equals(id))throw new IOException("Locked affected layer");JSONObject n=byId.get(p);p=n==null?"":n.optString("parent");}
  }
  int size=(int)HubDraftCommands.integer(op,"size",3,9);if(!WarpCage.supported(size))throw new IOException("Warp grid size");
  WarpCage old=node.has("warp")?MeshPack.readWarp(node.getJSONObject("warp")):new WarpCage(0,0,260,330,new double[18]);old=old.resample(size);
  int index=(int)HubDraftCommands.integer(op,"index",0,size*size-1);double[] values=old.offsets.clone();
  values[2*index]=number(op,"dx",-20,20);values[2*index+1]=number(op,"dy",-20,20);
  // Remote requests are exact: reject unsafe requested values, never silently clamp.
  node.put("warp",MeshPack.warpJson(new WarpCage(old.x,old.y,old.w,old.h,size,values)));
  model.put("version",Math.max(model.getInt("version"),size==3?7:14));
 }
 static JSONArray poseCases()throws Exception{
  return new JSONArray()
   .put(new JSONObject().put("name","neutral").put("pose",new JSONObject()))
   .put(new JSONObject().put("name","left_turn").put("pose",new JSONObject().put("yaw",-1).put("roll",-.5)))
   .put(new JSONObject().put("name","right_turn").put("pose",new JSONObject().put("yaw",1).put("roll",.5)))
   .put(new JSONObject().put("name","blink").put("pose",new JSONObject().put("blinkL",1).put("blinkR",1)))
   .put(new JSONObject().put("name","jaw").put("pose",new JSONObject().put("jaw",1)))
   .put(new JSONObject().put("name","combined").put("pose",new JSONObject().put("pitch",.5).put("yaw",.5).put("jaw",.7).put("smile",.5)));
 }
 static JSONObject plan(String mesh,JSONObject meta,BooleanSupplier permitted)throws Exception{
  JSONObject model=new JSONObject(MeshPack.validateDraft(mesh));List<JSONObject> layers=layers(model);
  JSONArray candidates=new JSONArray();int eligible=0,lockedCount=0,authored=0;
  for(JSONObject l:layers){if(!permitted.getAsBoolean())throw new IOException("Creator permission");String id=l.getString("id");boolean lock=locked(meta,id);if(lock)lockedCount++;
   if(l.has("deformer")||l.has("physics")||l.has("pairKeyform")||l.optJSONArray("keyforms")!=null&&l.getJSONArray("keyforms").length()>0)authored++;
   if(!lock&&adaptiveAllowed(l,layers)){eligible++;if(candidates.length()<24)candidates.put(id);}
  }
  JSONObject report=quality(mesh,0,permitted);boolean complete=report.getInt("blockers")==0;
  boolean finalValid=false;try{MeshPack.validate(mesh);finalValid=true;}catch(Exception ignored){}
  if(!permitted.getAsBoolean())throw new IOException("Creator permission");
  JSONArray graph=model.optJSONArray("deformers"),params=model.optJSONArray("parameters");
  boolean smart=finalValid&&model.getInt("version")>=10&&lockedCount==0&&authored==0&&(graph==null||graph.length()==0)&&(params==null||params.length()==0);
  return new JSONObject().put("quality",report).put("adaptive_candidates",candidates).put("adaptive_candidate_count",eligible).put("adaptive_list_truncated",eligible>candidates.length())
   .put("locked_layers",lockedCount).put("authored_layers",authored).put("required_kinds_present",complete).put("final_schema_valid",finalValid).put("smart_rig_preconditions",smart)
   .put("pose_cases",poseCases()).put("preview_batch_limit",3)
   .put("steps",new JSONArray().put("inspect source and fill missing parts").put("adaptive mesh eligible unrigged layers").put("smart rig only if eligible; otherwise preserve authored rig").put("dry-run explicit patch").put("apply against same revision and inspect again").put("render pose suite and review actual PNGs").put("device QA before separate publish"))
   .put("device_certified",false).put("auto_publish",false);
 }
 static void validateSuite(JSONArray cases)throws Exception{
  if(cases.length()<2||cases.length()>3)throw new IOException("Preview suite requires 2 or 3 poses");
  Set<String> names=new HashSet<>();for(int i=0;i<cases.length();i++){JSONObject c=cases.getJSONObject(i);HubLocalCommands.keys(c,"name","pose");String name=HubLocalCommands.string(c,"name",40);if(!name.matches("[A-Za-z][A-Za-z0-9_-]{0,39}")||!names.add(name))throw new IOException("Pose name");HubPreviewContract.validate(c.getJSONObject("pose"));}
 }
 static JSONObject suite(HubLocalCommands.Models models,String id,long revision,String mesh,JSONArray cases,boolean physics,BooleanSupplier permitted)throws Exception{
  // Preview is read-only; missing final body parts do not invalidate a working draft.
  validateSuite(cases);String clean=MeshPack.validateDraft(mesh);
  for(int i=0;i<cases.length();i++)HubPreviewContract.command(cases.getJSONObject(i).getJSONObject("pose"),clean);
  JSONArray receipts=new JSONArray();
  for(int i=0;i<cases.length();i++){
   if(!permitted.getAsBoolean())throw new IOException("Creator permission");JSONObject c=cases.getJSONObject(i);
   JSONObject receipt=models.preview(id,revision,clean,c.getJSONObject("pose"),physics,permitted);
   if(!id.equals(receipt.getString("project_id"))||revision!=receipt.getLong("revision")||!MeshRevision.validHash(receipt.getString("sha256"))||!"image/png".equals(receipt.getString("mime_type")))throw new IOException("Preview receipt binding");
   receipt=new JSONObject(receipt.toString());receipt.remove("base64");receipt.put("offset",0).put("next_offset",0).put("done",false).put("name",c.getString("name"));receipts.put(receipt);
  }
  if(!permitted.getAsBoolean())throw new IOException("Creator permission");
  return new JSONObject().put("project_id",id).put("revision",revision).put("normalized_sha256",MeshRevision.hash(clean)).put("physics",physics).put("rendered",true).put("visual_review_required",true).put("captures",receipts);
 }
 static double number(JSONObject o,String key,double lo,double hi)throws Exception{
  Object n=o.get(key);if(!(n instanceof Number))throw new IOException("Numeric field");double v=((Number)n).doubleValue();
  if(!Double.isFinite(v)||v<lo||v>hi)throw new IOException("Numeric range");return v;
 }
 static JSONObject quality(String mesh,int offset,BooleanSupplier permitted)throws Exception{
  ModelQualityInspector.Report r=ModelQualityInspector.inspect(mesh,permitted);
  if(offset<0||offset>r.issues.length())throw new IOException("Report offset");
  int end=Math.min(offset+12,r.issues.length());JSONArray issues=new JSONArray();
  for(int i=offset;i<end;i++){
   JSONObject q=new JSONObject(r.issues.getJSONObject(i).toString());String detail=q.getString("detail");
   if(detail.length()>1000)q.put("detail",detail.substring(0,1000)).put("detail_truncated",true);issues.put(q);
  }
  if(!permitted.getAsBoolean())throw new IOException("Creator permission");
  return new JSONObject().put("assist_contract",1).put("mesh_version",r.version).put("layers",r.layers).put("layer_limit",MeshLimits.layers(r.version))
   .put("vertices",r.vertices).put("triangles",r.triangles).put("texture_pixels",r.pixels).put("png_bytes",r.pngBytes).put("pack_bytes",r.packBytes)
   .put("keyform_scalars",r.offsets).put("masked",r.masked).put("deformers",r.deformers).put("physics_groups",r.physicsGroups).put("parameters",r.parameters)
   .put("rigged_layers",r.rigged).put("pose_layers",r.poseLayers).put("samples",r.samples).put("folded_triangle_samples",r.folds).put("compressed_triangle_samples",r.compressed)
   .put("fallback_layers",r.fallbackLayers).put("blockers",r.blockers).put("warnings",r.warnings).put("offset",offset).put("next_offset",end)
   .put("done",end==r.issues.length()).put("detail_count",r.issues.length()).put("details_omitted",r.blockers+r.warnings>r.issues.length()).put("issues",issues)
   .put("scope","structure_and_sampled_authored_keyforms_only").put("rendered",false);
 }
}
