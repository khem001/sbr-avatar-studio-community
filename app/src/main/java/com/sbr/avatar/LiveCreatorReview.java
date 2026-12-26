package com.sbr.avatar;
import org.json.*;
/** Immutable, bounded summaries from successful local contract results. Not AI image judgments. */
final class LiveCreatorReview {
 final String project,plan,quality,preview,dryRun,modelName;final long revision;
 private LiveCreatorReview(String p,long r,String pl,String q,String v,String d){this(p,r,pl,q,v,d,"");}
 private LiveCreatorReview(String p,long r,String pl,String q,String v,String d,String model){project=p;revision=r;plan=pl;quality=q;preview=v;dryRun=d;modelName=model;}
 private static final LiveCreatorReview EMPTY=new LiveCreatorReview("",0,"","","","");
 static LiveCreatorReview empty(){return EMPTY;}
 static boolean supported(String op){return "draft.creator_plan".equals(op)||"draft.quality_inspect".equals(op)||"draft.patch_check".equals(op)||"draft.preview".equals(op)||"draft.preview_suite".equals(op);}
 boolean matches(String p,long r){return project.equals(p)&&revision==r;}
 static LiveCreatorReview accept(LiveCreatorReview old,String op,JSONObject args,JSONObject envelope){
  if(!supported(op)||!"ok".equals(envelope.optString("status"))||!op.equals(envelope.optString("operation")))return old;
  JSONObject body=envelope.optJSONObject("result");if(body==null)return old;
  String p=body.optString("project_id");long r=body.optLong("revision",0);
  if(!p.matches("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")||r<1||!p.equals(args.optString("project_id"))||r!=args.optLong("revision",0))return old;
  LiveCreatorReview b=old.matches(p,r)?old:new LiveCreatorReview(p,r,"","","","");
  String plan=b.plan,quality=b.quality,preview=b.preview,dry=b.dryRun;
  switch(op){
   case "draft.creator_plan":
    JSONArray steps=body.optJSONArray("steps");JSONObject report=body.optJSONObject("quality");if(steps==null||report==null||!report.has("blockers"))return old;
    StringBuilder s=new StringBuilder("แผนจาก Creator Assist · ยังไม่ใช่สถานะว่างานเสร็จ\n");
    for(int i=0;i<Math.min(steps.length(),12);i++)s.append(i+1).append(". ").append(clean(steps.optString(i),200)).append("\n");
    s.append("\nAdaptive candidates: ").append(body.optInt("adaptive_candidate_count")).append("\nLocked layers: ").append(body.optInt("locked_layers")).append("\nSmart rig eligible: ").append(body.optBoolean("smart_rig_preconditions")?"yes":"no").append("\nต้องตรวจบนอุปกรณ์ก่อนเผยแพร่");
    plan=s.toString();quality=quality(report);break;
   case "draft.quality_inspect":if(!body.has("blockers")||!body.has("warnings"))return old;quality=quality(body);break;
   case "draft.patch_check":if(!body.has("blockers")||!body.has("warnings")||body.optBoolean("persisted",true))return old;dry="ผล Dry-run · ยังไม่ได้บันทึก\n"+quality(body);break;
   case "draft.preview":
    if(!validCapture(body,p,r))return old;
    preview="เรนเดอร์ PNG จริงแล้ว\n"+capture(body,"Pose")+"\nยังไม่ได้ประเมินภาพโดย AI";break;
   case "draft.preview_suite":
    JSONArray captures=body.optJSONArray("captures");if(!body.optBoolean("rendered")||captures==null||captures.length()<2||captures.length()>3)return old;
    StringBuilder images=new StringBuilder("ผลทดสอบ Pose จริง · "+captures.length()+" ภาพ\n");
    for(int i=0;i<captures.length();i++){JSONObject item=captures.optJSONObject(i);if(item==null||!validCapture(item,p,r))return old;images.append(capture(item,item.optString("name","Pose"))).append("\n");}
    preview=images.append("ต้องตรวจภาพจริงต่อ · ยังไม่ได้ประเมินโดย AI").toString();break;
   default:return old;
  }
  return new LiveCreatorReview(p,r,plan,quality,preview,dry);
 }
 /** Project only bounded, actual native results. No model import, image copy,
  * additional queue request or independent renderer in the monitor. */
 static LiveCreatorReview acceptIki(LiveCreatorReview old,String op,JSONObject args,JSONObject envelope){
  if(!"ok".equals(envelope.optString("status"))||!"android-local".equals(envelope.optString("source"))||!op.equals(envelope.optString("operation")))return old;
  JSONObject body=envelope.optJSONObject("result");if(body==null)return old;
  boolean write="iki.create".equals(op)||"iki.edit".equals(op);
  boolean inspect="iki.inspect".equals(op),rig="iki.agent_review".equals(op)||"iki.integrated_review".equals(op);
  boolean motion="iki.motion_review".equals(op)||"iki.motion_preview".equals(op)||"iki.integrated_review".equals(op);
  boolean batch="iki.preview_batch".equals(op),single="iki.preview".equals(op)||"iki.motion_preview".equals(op);
  if(!write&&!inspect&&!rig&&!motion&&!batch&&!single)return old;
  String model=body.optString("model_id"),hash=body.optString(write||inspect?"sha256":"model_sha256");
  if(model.isEmpty()||model.length()>160||!model.equals(clean(model,160))||!hash.matches("[0-9a-f]{64}"))return old;
  if(!write&&(!model.equals(args.optString("model_id"))||!hash.equals(args.optString("sha256"))))return old;
  if(write){
   if(!"iki".equals(body.optString("editor"))||!body.optBoolean("render_ready")||body.optBoolean("active_model_changed",true))return old;
   return new LiveCreatorReview(hash,1,"บันทึกโมเดล Iki แล้ว · ยังไม่ได้ประเมินภาพ","","","",model);
  }
  LiveCreatorReview previous=old.project.equals(hash)&&old.modelName.equals(model)?old:new LiveCreatorReview(hash,1,"","","","",model);
  String plan=previous.plan,quality=previous.quality,preview=previous.preview,motionText=previous.dryRun;
  if(inspect){
   int parts=body.optInt("part_count",-1),parameters=body.optInt("parameter_count",-1);
   if(parts<0||parameters<0||body.optJSONArray("parts")==null)return old;
   plan="ข้อมูลโมเดล Iki จากการตรวจจริง\nParts: "+parts+" · Parameters: "+parameters;
  }
  if(rig){
   JSONObject report=body.optJSONObject("report");if(report==null||!"sbr-agent-review/1".equals(report.optString("protocol"))||!report.optBoolean("ok")||!"required".equals(report.optString("visualReview")))return old;
   int poses=report.optInt("testedPoses",-1),issues=report.optInt("issueCount",-1);
   String geometry=report.optString("geometry");
   if(poses<1||issues<0||!(issues==0?"passed":"issues").equals(geometry))return old;
   quality="Geometry: "+geometry+" · "+poses+" poses\nIssues: "+issues;
   JSONArray details=report.optJSONArray("issues");
   if(details!=null)for(int i=0;i<Math.min(12,details.length());i++)quality+="\n"+clean(details.optString(i),240);
   quality+="\nต้องตรวจภาพจริงเพิ่มเติม · ไม่ใช่การรับรองความสวยงาม";
  }
  if(motion){
   JSONObject evidence=body.optJSONObject("motion_evidence");if(evidence==null||!body.optBoolean("physics_simulated"))return old;
   int frames=evidence.optInt("frames",-1),poses=evidence.optInt("testedPoses",-1);
   String geometry=evidence.optString("geometry");
   // The motion preview frame has separate evidence; do not label it as a full review.
   if("iki.motion_preview".equals(op))motionText="ตัวอย่าง Motion ที่เรนเดอร์จริง · ไม่ใช่ผลตรวจทุกเฟรม";
   else{
    if(frames<1||poses<1||!("passed".equals(geometry)||"issues".equals(geometry)))return old;
    motionText="Motion: "+frames+" frames · "+poses+" poses\nGeometry: "+geometry+" · ต้องตรวจภาพจริง";
   }
  }
  if(single){
   String key=body.optString("project_id");
   if(!key.matches("[0-9a-f]{64}")||!validCapture(body,key,1))return old;
   preview="เรนเดอร์ PNG จริงแล้ว\n"+capture(body,"Preview")+"\nยังไม่ได้ประเมินภาพโดย AI";
  }
  if(batch){
   JSONArray rows=body.optJSONArray("poses"),requested=args.optJSONArray("poses");
   if(rows==null||requested==null||rows.length()<1||rows.length()>12||rows.length()!=requested.length()||body.optInt("total")!=rows.length())return old;
   int captured=0;StringBuilder summary=new StringBuilder();
   for(int i=0;i<rows.length();i++){
    JSONObject row=rows.optJSONObject(i),ask=requested.optJSONObject(i);if(row==null||ask==null||!row.optString("name").equals(ask.optString("name")))return old;
    String state=row.optString("status"),name=clean(row.optString("name"),64);
    if("captured".equals(state)){
     JSONObject png=row.optJSONObject("preview");if(png==null)return old;
     String key=png.optString("project_id");if(!key.matches("[0-9a-f]{64}")||!validCapture(png,key,1))return old;
     captured++;summary.append(capture(png,name));
    }else if("error".equals(state)||"not_run".equals(state))summary.append(name).append(" · ").append(state);
    else return old;
    summary.append("\n");
   }
   if(body.optInt("captured",-1)!=captured||!(body.opt("complete") instanceof Boolean)||body.optBoolean("complete")!=(captured==rows.length()))return old;
   preview="Batch Preview: "+captured+"/"+rows.length()+" ภาพ\n"+summary+"ยังไม่ได้ประเมินภาพโดย AI";
  }
  return new LiveCreatorReview(hash,1,plan,quality,preview,motionText,model);
 }
 private static boolean validCapture(JSONObject b,String p,long r){return p.equals(b.optString("project_id"))&&r==b.optLong("revision")&&"image/png".equals(b.optString("mime_type"))&&b.optString("sha256").matches("[0-9a-f]{64}")&&b.optInt("width")>0&&b.optInt("height")>0&&b.optInt("width")<=2048&&b.optInt("height")<=2048&&b.optInt("total_bytes")>0&&b.optInt("total_bytes")<=2*1024*1024;}
 private static String capture(JSONObject b,String name){return clean(name,40)+" · "+b.optInt("width")+" × "+b.optInt("height")+" px";}
 private static String clean(String s,int n){String t=s.replaceAll("[\\p{Cntrl}]", " ");return t.substring(0,Math.min(t.length(),n));}
 private static String quality(JSONObject q){
  StringBuilder s=new StringBuilder("ตรวจโครงสร้างและตัวอย่าง Keyform เท่านั้น\n");
  s.append("Blockers: ").append(q.optInt("blockers")).append(" · Warnings: ").append(q.optInt("warnings")).append("\nLayers: ").append(q.optInt("layers")).append(" / ").append(q.optInt("layer_limit")).append("\nVertices: ").append(q.optInt("vertices")).append(" · Triangles: ").append(q.optInt("triangles")).append("\nFolded samples: ").append(q.optInt("folded_triangle_samples")).append(" · Compressed: ").append(q.optInt("compressed_triangle_samples")).append("\n");
  JSONArray items=q.optJSONArray("issues");if(items!=null){s.append("\nรายละเอียดหน้า offset ").append(q.optInt("offset")).append("\n");for(int i=0;i<Math.min(items.length(),12);i++){JSONObject x=items.optJSONObject(i);if(x==null)continue;s.append(clean(x.optString("severity"),20)).append(" · ").append(clean(x.optString("code"),80)).append(" · ").append(clean(x.optString("layer"),40)).append("\n").append(clean(x.optString("detail"),300)).append("\n");}}
  if(!q.optBoolean("done",true)||q.optBoolean("details_omitted"))s.append("มีรายละเอียดเพิ่มเติมในรายงานต้นฉบับ\n");
  return s.append("ไม่ใช่การรับรองความสวยงามหรือประสิทธิภาพบนเครื่องจริง").toString();
 }
 String heading(LiveRevisionRef ref){if(!modelName.isEmpty())return "ผล Iki ล่าสุด · "+modelName+" · "+project.substring(0,12);if(revision==0)return "ยังไม่มีรายงาน";return "Revision "+revision+" · "+project.substring(0,8)+(ref!=null&&!matches(ref.project,ref.revision)?" · คนละ Revision กับ Canvas":"");}
}
