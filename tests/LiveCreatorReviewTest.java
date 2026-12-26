package com.sbr.avatar;
import org.json.*;
public final class LiveCreatorReviewTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static JSONObject result(String op,JSONObject body){return new JSONObject().put("status","ok").put("operation",op).put("result",body);}
 public static void main(String[] args){
  String id="12345678-1234-1234-1234-123456789abc";JSONObject a=new JSONObject().put("project_id",id).put("revision",2);
  JSONObject q=new JSONObject(a.toString()).put("blockers",1).put("warnings",2).put("issues",new JSONArray().put(new JSONObject().put("code","MISSING").put("detail","face")));
  LiveCreatorReview empty=LiveCreatorReview.empty(),r=LiveCreatorReview.accept(empty,"draft.quality_inspect",a,result("draft.quality_inspect",q));check(r.matches(id,2)&&r.quality.contains("Blockers: 1")&&r.quality.contains("MISSING"));
  JSONObject plan=new JSONObject(a.toString()).put("steps",new JSONArray().put("inspect")).put("quality",q);
  r=LiveCreatorReview.accept(r,"draft.creator_plan",a,result("draft.creator_plan",plan));check(r.plan.contains("inspect")&&r.quality.contains("MISSING"));
  JSONObject dry=new JSONObject(q.toString()).put("persisted",false);r=LiveCreatorReview.accept(r,"draft.patch_check",a,result("draft.patch_check",dry));check(r.dryRun.contains("ยังไม่ได้บันทึก"));
  check(LiveCreatorReview.accept(r,"draft.patch_check",a,result("draft.patch_check",new JSONObject(dry.toString()).put("persisted",true)))==r);
  check(LiveCreatorReview.accept(r,"draft.quality_inspect",new JSONObject(a.toString()).put("revision",3),result("draft.quality_inspect",q))==r);
  JSONObject cap=new JSONObject(a.toString()).put("mime_type","image/png").put("sha256","a".repeat(64)).put("width",320).put("height",480).put("total_bytes",200);
  r=LiveCreatorReview.accept(r,"draft.preview",a,result("draft.preview",cap));check(r.preview.contains("320 × 480")&&r.preview.contains("ยังไม่ได้ประเมิน"));
  JSONObject next=new JSONObject(q.toString()).put("revision",3);r=LiveCreatorReview.accept(r,"draft.quality_inspect",new JSONObject(a.toString()).put("revision",3),result("draft.quality_inspect",next));check(r.revision==3&&r.plan.isEmpty()&&r.preview.isEmpty()&&r.dryRun.isEmpty());
  String model="Avatar.iki",hash="b".repeat(64);JSONObject request=new JSONObject().put("model_id",model).put("sha256",hash);
  JSONObject inspection=new JSONObject(request.toString()).put("part_count",26).put("parameter_count",19).put("parts",new JSONArray());
  LiveCreatorReview nativeReview=LiveCreatorReview.acceptIki(empty,"iki.inspect",request,result("iki.inspect",inspection).put("source","android-local"));
  check(nativeReview.plan.contains("Parts: 26")&&nativeReview.heading(null).contains(model));
  JSONObject geometry=new JSONObject().put("protocol","sbr-agent-review/1").put("ok",true).put("visualReview","required").put("geometry","issues").put("testedPoses",243).put("issueCount",1).put("issues",new JSONArray().put("fold"));
  JSONObject rig=new JSONObject().put("model_id",model).put("model_sha256",hash).put("report",geometry);
  nativeReview=LiveCreatorReview.acceptIki(nativeReview,"iki.agent_review",request,result("iki.agent_review",rig).put("source","android-local"));
  check(nativeReview.plan.contains("26")&&nativeReview.quality.contains("243")&&nativeReview.quality.contains("fold"));
  check(LiveCreatorReview.acceptIki(nativeReview,"iki.agent_review",new JSONObject(request.toString()).put("sha256","c".repeat(64)),result("iki.agent_review",rig).put("source","android-local"))==nativeReview);
  check(LiveCreatorReview.acceptIki(nativeReview,"iki.agent_review",request,result("iki.agent_review",rig))==nativeReview);
  JSONObject frame=new JSONObject().put("project_id","d".repeat(64)).put("revision",1).put("mime_type","image/png").put("sha256","e".repeat(64)).put("width",320).put("height",480).put("total_bytes",200);
  JSONArray poses=new JSONArray().put(new JSONObject().put("name","neutral")).put(new JSONObject().put("name","smile"));
  JSONObject batchRequest=new JSONObject(request.toString()).put("poses",poses);
  JSONObject batchResult=new JSONObject().put("model_id",model).put("model_sha256",hash).put("total",2).put("captured",1).put("complete",false).put("poses",new JSONArray().put(new JSONObject().put("name","neutral").put("status","captured").put("preview",frame)).put(new JSONObject().put("name","smile").put("status","error")));
  nativeReview=LiveCreatorReview.acceptIki(nativeReview,"iki.preview_batch",batchRequest,result("iki.preview_batch",batchResult).put("source","android-local"));
  check(nativeReview.preview.contains("1/2")&&nativeReview.preview.contains("smile · error")&&nativeReview.quality.contains("243"));
  check(LiveCreatorReview.acceptIki(nativeReview,"iki.preview_batch",batchRequest,result("iki.preview_batch",new JSONObject(batchResult.toString()).put("complete",true)).put("source","android-local"))==nativeReview);
  JSONObject created=new JSONObject().put("model_id","New.iki").put("sha256","f".repeat(64)).put("editor","iki").put("render_ready",true).put("active_model_changed",false);
  nativeReview=LiveCreatorReview.acceptIki(nativeReview,"iki.create",new JSONObject(),result("iki.create",created).put("source","android-local"));
  check(nativeReview.heading(null).contains("New.iki")&&nativeReview.quality.isEmpty()&&nativeReview.preview.isEmpty());
  System.out.println("LiveCreatorReviewTest passed");
 }
}
